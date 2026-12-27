package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Per-request OpenAI function tools. Only the caller can execute a function. */
final class ConnectTools {
    private static final String NAME = "[a-zA-Z0-9_-]{1,64}";
    private final Map<String, JSONObject> functions = new LinkedHashMap<>();
    final boolean required;
    /**
     * tool_mode "select": the model reads only names, descriptions and parameter names and writes one name or "skip";
     * a function with parameters is then asked for alone, with its schema (Jensen Loke's experiment,
     * github.com/jensenloke/omp-mobile, 27 Dec 2026). A function that tool_choice names is asked for alone at once.
     */
    final boolean select;
    /** Select mode's second reply: the function is chosen, only its values are missing. */
    private final boolean fill;
    static final String SKIP = "skip";
    /** Enough for a name and a few short values. A longer text goes into the second reply. */
    static final int SELECT_TOKENS = 96;

    ConnectTools(JSONObject body) throws JSONException {
        JSONArray tools = body.isNull("tools") ? new JSONArray() : body.getJSONArray("tools");
        Object choice = body.isNull("tool_choice") ? "auto" : body.get("tool_choice");
        String forced = null;
        if (choice instanceof JSONObject) {
            forced = function((JSONObject) choice).getString("name");
        } else if (!"none".equals(choice) && !"auto".equals(choice) && !"required".equals(choice)) {
            throw new IllegalArgumentException("Unsupported tool_choice.");
        }
        required = forced != null || "required".equals(choice);
        Object mode = body.isNull("tool_mode") ? "call" : body.get("tool_mode");
        if (!"call".equals(mode) && !"select".equals(mode))
            throw new IllegalArgumentException("Unsupported tool_mode. Use \"call\" or \"select\".");
        fill = false;
        select = "select".equals(mode) && forced == null && !"none".equals(choice) && tools.length() > 0;
        if ("none".equals(choice)) return;
        for (int i = 0; i < tools.length(); i++) {
            JSONObject fn = function(tools.getJSONObject(i));
            String name = fn.getString("name");
            if (forced != null && !forced.equals(name)) continue;
            if (fn.optBoolean("strict")) throw new IllegalArgumentException("Strict tool schemas are not supported.");
            if (functions.put(name, fn) != null) throw new IllegalArgumentException("Duplicate tool name.");
            if (select && !required && SKIP.equalsIgnoreCase(name))
                throw new IllegalArgumentException("A tool cannot be named skip in tool_mode select.");
        }
        if (required && !enabled()) throw new IllegalArgumentException("tool_choice requires a matching tool.");
    }

    /** One function of these, which the model must call. */
    private ConnectTools(String name, JSONObject fn) {
        functions.put(name, fn);
        required = true;
        select = false;
        fill = true;
    }

    ConnectTools only(String name) { return new ConnectTools(name, functions.get(name)); }

    private static JSONObject function(JSONObject tool) throws JSONException {
        JSONObject fn = tool.getJSONObject("function");
        if (!"function".equals(tool.getString("type")) || !(fn.opt("name") instanceof String)
                || !fn.getString("name").matches(NAME))
            throw new IllegalArgumentException("Expected a named function tool.");
        return fn;
    }

    boolean enabled() { return !functions.isEmpty(); }

    boolean has(String name) { return functions.containsKey(name); }

    /** The native template takes an object for arguments, the wire format uses a JSON string. */
    static void history(JSONObject raw, JSONObject message, Set<String> pending) throws JSONException {
        String role = message.getString("role");
        if ("tool".equals(role)) {
            if (!(raw.opt("tool_call_id") instanceof String) || raw.isNull("content"))
                throw new IllegalArgumentException("Expected tool_call_id and content.");
            String id = raw.getString("tool_call_id");
            if (!pending.remove(id)) throw new IllegalArgumentException("Unmatched tool_call_id.");
            message.put("tool_call_id", id);
            return;
        }
        if (!pending.isEmpty()) throw new IllegalArgumentException("Missing tool results.");
        if (!"assistant".equals(role) || raw.isNull("tool_calls")) return;
        JSONArray calls = raw.getJSONArray("tool_calls");
        for (int i = 0; i < calls.length(); i++) {
            JSONObject call = calls.getJSONObject(i);
            if (!(call.opt("id") instanceof String)) throw new IllegalArgumentException("Expected a tool call ID.");
            String id = call.getString("id");
            if (id.isEmpty() || !pending.add(id)) throw new IllegalArgumentException("Missing or duplicate tool call ID.");
            JSONObject fn = function(call);
            if (fn.get("arguments") instanceof String) {
                JSONTokener tokens = new JSONTokener(fn.getString("arguments"));
                Object args = tokens.nextValue();
                if (!(args instanceof JSONObject) || tokens.nextClean() != 0)
                    throw new IllegalArgumentException("Expected function arguments to be a JSON object.");
                fn.put("arguments", args);
            } else if (!(fn.get("arguments") instanceof JSONObject)) {
                throw new IllegalArgumentException("Expected function arguments to be a JSON object.");
            }
        }
        if (calls.length() > 0) message.put("tool_calls", calls);
    }

    // The JNI entry point accepts messages only. Supply the function signatures in the system
    // message, using the same function/parameter format as Qwen's template and the in-app chat.
    JSONArray prepare(JSONArray messages, int budget) throws JSONException {
        if (!enabled()) return ChatContext.fit(messages, budget);
        StringBuilder prompt = new StringBuilder();
        if (select) {
            // Any function can be the chosen one: a request too large for its schema fails now, not after the choice.
            for (String name : functions.keySet()) if (hasParameters(name)) only(name).prepare(messages, budget);
            selection(prompt);
        } else if (fill) {
            String name = functions.keySet().iterator().next();
            prompt.append("The last request needs the function ").append(name).append(". Do not answer or explain. ")
                    .append("Reply only with its values as JSON, without optional ones you don't need, like this: {");
            JSONObject props = properties(name);
            String sep = "";
            if (props != null) for (Iterator<String> keys = props.keys(); keys.hasNext(); sep = ", ")
                prompt.append(sep).append(JSONObject.quote(keys.next())).append(": ").append(VALUE);
            prompt.append("}\n").append(functions.get(name)).append('\n');
        } else {
            prompt.append(required ? "Call one function." :
                    "Call one function only when needed. After a result, answer directly if possible.");
            prompt.append("\nTo call a function, reply only in this format, omitting parameters you don't need:\n")
                    .append("<tool_call>\n<function=NAME>\n<parameter=KEY>\nVALUE\n</parameter>\n</function>\n</tool_call>\n")
                    .append("Available functions:\n");
            for (JSONObject fn : functions.values()) prompt.append(fn).append('\n');
        }
        // A new list: select mode prepares the same messages twice.
        JSONObject first = messages.getJSONObject(0);
        boolean hasSystem = "system".equals(first.getString("role"));
        JSONArray withSystem = new JSONArray().put(new JSONObject().put("role", "system").put("content",
                hasSystem ? first.getString("content") + "\n" + prompt : prompt.toString()));
        for (int i = hasSystem ? 1 : 0; i < messages.length(); i++) withSystem.put(messages.get(i));
        messages = withSystem;
        // fit always retains the latest turn. Reject a request that still cannot fit rather
        // than dropping a result or sending an incomplete call to the model.
        JSONArray sent = ChatContext.fit(messages, budget);
        for (int i = 0; i < sent.length(); i++) {
            budget -= ChatContext.estimate(sent.getJSONObject(i));
            if (budget < 0) throw new IllegalArgumentException(
                    "System prompt, tools and latest turn exceed the prompt budget. Send fewer tools or shorter results.");
        }
        return sent;
    }

    /** The short list and what to write. The same for the same functions, so the engine can keep it as read. */
    private void selection(StringBuilder prompt) throws JSONException {
        String filled = null;
        for (String name : functions.keySet()) if (filled == null && listed(name)) filled = name;
        boolean values = filled != null;
        prompt.append("Choose the one function the last request needs. Do not answer or explain. Reply with one line: the function's name");
        if (values) prompt.append(", followed by its values as JSON if it has any");
        prompt.append(required ? ".\n" : ", or the word skip when none fits, the request was taken back, or a result already answers it.\n");
        prompt.append("Functions:\n");
        for (Map.Entry<String, JSONObject> e : functions.entrySet()) {
            prompt.append(e.getKey());
            String about = e.getValue().optString("description").replaceAll("\\s+", " ").trim();
            if (!about.isEmpty()) prompt.append(": ").append(about);
            JSONObject props = properties(e.getKey());
            if (props != null && props.length() > 0) {
                String sep = " (";
                boolean all = listed(e.getKey());
                for (Iterator<String> keys = props.keys(); keys.hasNext(); sep = ", ") {
                    String key = keys.next();
                    prompt.append(sep).append(key);
                    if (all) about(prompt, e.getKey(), key, props.getJSONObject(key));
                }
                prompt.append(')');
            }
            prompt.append('\n');
        }
        String first = null, last = null;
        for (String name : functions.keySet()) {
            if (first == null) first = name;
            last = name;
        }
        prompt.append("Examples:\n");
        if (values) {
            // One without values and one with them.
            String bare = null;
            for (String name : functions.keySet()) if (bare == null && !hasParameters(name)) bare = name;
            if (bare != null) prompt.append("For a request that ").append(bare).append(" can do, reply ").append(bare).append('\n');
            prompt.append("For a request that ").append(filled).append(" can do, reply ").append(filled).append(" {");
            String sep = "";
            for (Iterator<String> keys = properties(filled).keys(); keys.hasNext(); sep = ", ")
                prompt.append(sep).append(JSONObject.quote(keys.next())).append(": ").append(VALUE);
            prompt.append("}\n");
        } else {
            prompt.append("For a request that ").append(first).append(" can do, reply ").append(first).append('\n');
            if (!first.equals(last)) prompt.append("For a request that ").append(last).append(" can do, reply ").append(last).append('\n');
        }
        if (!required) prompt.append("For a request that ends with \"never mind\", reply skip\nFor a request no function can do, reply skip\n");
    }

    /** What may stand around the name in a short reply: spaces, quotes, backticks, stars, brackets, a full stop or colon. */
    private static final String EDGE = "[\\s\"'`*.:,<>()\\{\\}\\[\\]\u201c\u201d\u201e\u2018\u2019\u00ab\u00bb]+";

    private static final String VALUE = "VALUE";
    private static final List<String> PLAIN_TYPES = Arrays.asList("string", "integer", "number", "boolean");

    /**
     * Whether the short list can say all of this function's schema, so that values written beside its name can be used:
     * plain types with a description or a few allowed values. Anything else is filled in with the schema in view.
     */
    private boolean listed(String name) {
        JSONObject props = properties(name), schema = functions.get(name).optJSONObject("parameters");
        if (props == null || props.length() == 0) return false;
        for (Iterator<String> keys = schema.keys(); keys.hasNext();)
            if (!Arrays.asList("type", "properties", "required", "additionalProperties", "description").contains(keys.next())) return false;
        int length = 0;
        for (Iterator<String> keys = props.keys(); keys.hasNext();) {
            JSONObject p = props.optJSONObject(keys.next());
            if (p == null || !PLAIN_TYPES.contains(p.opt("type"))) return false;
            for (Iterator<String> words = p.keys(); words.hasNext();)
                if (!Arrays.asList("type", "description", "enum").contains(words.next())) return false;
            if (p.has("enum") && p.optJSONArray("enum") == null) return false;
            length += p.optString("description").length() + (p.has("enum") ? p.optJSONArray("enum").toString().length() : 0);
        }
        return length <= 300;
    }

    /** ": integer, Length in minutes" after a parameter's name; "optional" when it may be left out. */
    private void about(StringBuilder prompt, String name, String key, JSONObject p) throws JSONException {
        prompt.append(": ");
        if (!needs(name, key)) prompt.append("optional ");
        prompt.append(p.has("enum") ? "one of " + p.getJSONArray("enum") : p.getString("type"));
        String text = p.optString("description").replaceAll("\\s+", " ").trim();
        if (!text.isEmpty()) prompt.append(", ").append(text);
    }

    private boolean needs(String name, String key) throws JSONException {
        JSONArray needed = functions.get(name).getJSONObject("parameters").optJSONArray("required");
        if (needed != null) for (int i = 0; i < needed.length(); i++) if (key.equals(needed.opt(i))) return true;
        return false;
    }

    /** "set_timer {"minutes": 12}": a declared name and the start of its values. */
    private static final Pattern LINE = Pattern.compile("[\\s\"'`*]*(" + NAME + ")[\"'`*]*\\s*:?\\s*(\\{)");

    /** The name of a reply in that form with nothing but quotes or a full stop after the values, or null. */
    private String lineName(String reply) {
        Matcher m = LINE.matcher(reply);
        if (!m.lookingAt() || !functions.containsKey(m.group(1))) return null;
        int end = objectEnd(reply, m.start(2));
        return end >= 0 && reply.substring(end).matches("[\\s\"'`*.]*") ? m.group(1) : null;
    }

    /**
     * The last line alone, when Qwen4 explained first and then answered on a line of its own. Only if the words before it
     * name no other function and no skip, hold no markup or fence, and neither say no nor announce an example;
     * otherwise the reply as it is. After a no, skip still counts.
     */
    private String concluded(String reply) {
        String text = reply.trim();
        int cut = text.lastIndexOf('\n');
        if (cut < 0) return reply;
        String last = text.substring(cut + 1).trim(), before = text.substring(0, cut);
        String name = lineName(last), bare = last.replaceAll("\\A" + EDGE + "|" + EDGE + "\\z", "");
        if (name == null) name = functions.containsKey(bare) ? bare : !required && SKIP.equalsIgnoreCase(bare) ? SKIP : null;
        if (name == null || before.matches("(?s).*[<{`~].*") || !SKIP.equals(name) && doubtful(before)) return reply;
        for (String other : functions.keySet()) if (!other.equals(name) && mentions(before, other)) return reply;
        return !required && !SKIP.equals(name) && mentions(before.toLowerCase(java.util.Locale.ROOT), SKIP) ? reply : last;
    }

    /** Words that turn what follows them into something the model did not mean as its answer: a no, or an example. */
    private static final Pattern DOUBT = Pattern.compile("(?i)(?<![\\w-])(?:no(?! (?:parameters?|arguments?|other)\\b)|not|none|never|nothing"
            + "|cannot|[a-z]+n['\u2019]t|unable|impossible|examples?(?!\\.\\w)|for instance|e\\.g|like this)(?![\\w-])|\\b(?:such as|looks? like)\\W*\\z");

    /** Whether select mode must not take a name or values that follow these words. */
    private static boolean doubtful(String before) {
        String text = before.trim();
        return DOUBT.matcher(text).find() || HEADING.matcher(text.substring(text.lastIndexOf('\n') + 1)).matches();
    }

    private static final String GIVEN = "(?:given|specified|mentioned|provided|named|stated|set|needed|required|requested)";

    /**
     * {@code before} without the words that only say an optional value was not given ("The user did not give a label"),
     * which is no refusal. Any other no in it still counts, also one about a value that {@code args} has all the same.
     */
    private String withoutLeftOut(String before, JSONObject args) {
        JSONObject props = properties(functions.keySet().iterator().next());
        if (props != null) for (Iterator<String> keys = props.keys(); keys.hasNext();) {
            String key = keys.next(), said = "[\"'`*]*(?<![\\w-])" + Pattern.quote(key) + "(?![\\w-])[\"'`*]*";
            if (!args.has(key)) before = before.replaceAll("(?i)\\b(?:(?:did|does|has|have|do)(?: not|n['\u2019]t) (?:give|gave|specify|mention|provide|name|state|set"
                    + "|include|need|want|" + GIVEN + ") (?:(?:a|an|any|the) )?|no )" + said + "(?!,? (?:or|nor|and)\\b)"
                    + "|" + said + " (?:is|was)(?: not|n['\u2019]t) " + GIVEN + "\\b", "");
        }
        return before;
    }

    private static boolean mentions(String text, String name) {
        return Pattern.compile("(?<![a-zA-Z0-9_-])" + Pattern.quote(name) + "(?![a-zA-Z0-9_-])").matcher(text).find();
    }

    /** The finished call of select mode's one line, or null when its values are missing, wrong or not all listed. */
    JSONObject lineCall(String reply, boolean stream) {
        reply = concluded(reply);
        String name = lineName(reply);
        if (name == null || !listed(name)) return null;
        Matcher m = LINE.matcher(reply);
        try {
            if (!m.lookingAt()) return null;
            JSONObject args = values(name, new JSONObject(reply.substring(m.start(2), objectEnd(reply, m.start(2)))));
            if (args == null) return null;
            return message("", new JSONObject().put("name", name).put("arguments", args.toString()), stream);
        } catch (JSONException e) {
            return null;
        }
    }

    /** The arguments, if {@code given} has every required value and only declared ones of the right kind. */
    private JSONObject values(String name, JSONObject given) throws JSONException {
        JSONObject args = new JSONObject(), props = properties(name);
        for (Iterator<String> keys = given.keys(); keys.hasNext();) {
            String key = keys.next();
            if (VALUE.equals(given.get(key)) || !argument(name, key, given.get(key), args)) return null;
            JSONArray allowed = props.getJSONObject(key).optJSONArray("enum");
            boolean found = allowed == null;
            for (int i = 0; !found && i < allowed.length(); i++) found = allowed.get(i).equals(args.get(key));
            if (!found) return null;
        }
        JSONObject schema = functions.get(name).optJSONObject("parameters");
        JSONArray needed = schema == null ? null : schema.optJSONArray("required");
        if (needed != null) for (int i = 0; i < needed.length(); i++) if (!args.has(needed.getString(i))) return null;
        return args;
    }

    /**
     * The second reply's values: one JSON object with nothing after it but closing marks. Words may stand before it,
     * since the function is already chosen, but no other object, no refusal and no example. Null when it is not that.
     */
    private JSONObject filled(String reply, boolean stream) {
        int from = reply.indexOf('{'), end = from < 0 ? -1 : objectEnd(reply, from);
        if (end < 0 || !reply.substring(end).replaceAll("</[a-zA-Z_]+>", "").matches("[\\s\"'`*.]*")) return null;
        try {
            String name = functions.keySet().iterator().next();
            JSONObject args = values(name, new JSONObject(reply.substring(from, end)));
            if (args == null || lineName(reply) == null && doubtful(withoutLeftOut(reply.substring(0, from), args))) return null;
            return message("", new JSONObject().put("name", name).put("arguments", args.toString()), stream);
        } catch (JSONException e) {
            return null;
        }
    }

    /** What select mode's reply chose: a declared name, SKIP, or null when it is neither or not clear. */
    String choice(String reply) {
        reply = concluded(reply);
        String line = lineName(reply);
        if (line != null) return line;
        reply = withoutList(reply.replaceFirst("\\A\\s*(?:[-+*]|\\d{1,3}[.)])\\s+", ""));
        for (String said : new String[]{reply, reply.replaceAll("</?(?:tool_call|tool|function)>|<?function=", " ")}) {
            said = said.replaceAll("\\A" + EDGE + "|" + EDGE + "\\z", "");
            if (functions.containsKey(said)) return said;
            String found = null;
            for (String name : functions.keySet()) if (name.equalsIgnoreCase(said)) {
                if (found != null) return null;   // two names that differ only in case
                found = name;
            }
            if (found != null) return found;
            if (!required && SKIP.equalsIgnoreCase(said)) return SKIP;
        }
        // A whole call instead of the name. Its arguments are not used: the model saw no schema for them.
        reply = reply.trim();
        try {
            JSONObject call = markupStart(reply, false, true) == 0 ? call(reply, false) : null;
            return call == null ? null : call.getString("name");
        } catch (JSONException e) {
            return null;
        }
    }

    /** "find (path, limit)", as the short list has it: the name alone, if these are parameters of that function. */
    private String withoutList(String reply) {
        Matcher m = LISTED.matcher(reply);
        if (!m.matches()) return reply;
        JSONObject props = properties(m.group(1));
        if (props == null) return reply;
        for (String key : m.group(2).split(",")) if (!props.has(key.trim())) return reply;
        return m.group(1);
    }

    /**
     * The function of a call that select mode's short limit cut off, or null. Its arguments would not be used anyway.
     * The name must be complete and a parameter begun, and nothing may follow the call.
     */
    String cutChoice(String reply) {
        Matcher line = LINE.matcher(reply);
        if (line.lookingAt() && functions.containsKey(line.group(1)) && objectEnd(reply, line.start(2)) < 0) return line.group(1);
        Matcher m = CUT_CALL.matcher(reply);
        return m.matches() && functions.containsKey(m.group(1)) && !OTHER_CALL.matcher(m.group(2)).find() ? m.group(1) : null;
    }

    /** Whether there is anything to fill in, so that the chosen function needs a second answer. */
    boolean hasParameters(String name) {
        JSONObject props = properties(name), schema = functions.get(name).optJSONObject("parameters");
        JSONArray needed = schema == null ? null : schema.optJSONArray("required");
        return props != null && props.length() > 0 || needed != null && needed.length() > 0;
    }

    private static final Pattern LISTED = Pattern.compile("[\\s\"'`*]*(" + NAME + ")\\s*\\(([^()]+)\\)[\\s\"'`*.]*");
    private static final Pattern CUT_CALL = Pattern.compile(
            "\\s*(?:<tool_call>\\s*)?<function=(" + NAME + ")>\\s*<parameter=(.*)", Pattern.DOTALL);
    private static final Pattern OTHER_CALL = Pattern.compile("<tool_call>|function=|</function>");

    // TensorFold can strip the special tool_call tokens. Accept a sentence before a single
    // complete function, but never extract one from a code fence or a sequence of calls.
    // Qwen4 does not always write the form it is shown. The forms AgentTools reads for the in-app chat are read
    // here too, by the names this caller declared.
    private static final Pattern MARKUP = Pattern.compile("<tool_call>|<function=");
    /** "<tool_call>", also doubled or written as the function's name around the real one. */
    private static final Pattern OPEN = Pattern.compile("\\s*(?:<tool_call>|<?function=(tool_call|function)>)");
    private static final Pattern FUNCTION = Pattern.compile("<?function=(" + NAME + ")>");
    /** "I will call it.\n</tool_call>\n<tool_call>\n<function=...": a closing tag before the call (Qwen4 on the S24, 27 Dec 2026). */
    private static final Pattern STRAY = Pattern.compile("</tool_call>\\s*(?=<tool_call>|<function=)");
    /** "<tool_call> =find <parameter=...": "function" left out. */
    private static final Pattern EQUALS = Pattern.compile("=\\s*(" + NAME + ")(?![a-zA-Z0-9_-])\\s*>?");
    /** "<tool_call> find: report.pdf </tool_call>" */
    private static final Pattern PLAIN = Pattern.compile("(" + NAME + ")\\s*(?::([^<]*))?</tool(?:_call)?>");
    private static final Pattern TAG = Pattern.compile("<(" + NAME + ")>");
    private static final Pattern PARAM = Pattern.compile(
            "\\s*<parameter=(" + NAME + ")>(.*?)</parameter>", Pattern.DOTALL);
    private static final Pattern TAG_PARAM = Pattern.compile("\\s*<(" + NAME + ")>(.*?)</\\1>", Pattern.DOTALL);
    /** {"name": "find", "arguments": ...}, alone or in a json fence (see jsonStart). */
    private static final Pattern JSON = Pattern.compile("\\s*(?:```(?:json)?\\s*)?\\{\\s*\"name\"\\s*:\\s*\"(" + NAME
            + ")\"\\s*,\\s*\"(arguments|parameters)\"\\s*:\\s*(\\{)?");
    private static final Pattern FENCED = Pattern.compile("(```(?:json)?\\s*)?\\{");
    /** "<find><path>": a function's name as a tag, then one of its parameters. */
    private static final Pattern TAGS = Pattern.compile("<(" + NAME + ")>\\s*<(" + NAME + ")>");
    /** A line that only announces an example. */
    private static final Pattern HEADING = Pattern.compile("(?i)\\W*(?:for (?:example|instance)|(?:here is )?(?:an )?example"
            + "(?: call| usage)?(?: \\d+)?|(?:the |correct )*(?:format|syntax)(?: is)?)\\W*");
    /** Words before a form the model was not shown that make it an example too. */
    private static final Pattern LEAD = Pattern.compile(
            "(?i)\\b(?:examples?|format|syntax|usage|for instance|e\\.g|like this|such as|looks? like)\\b");
    /** A closing tag of the call itself, not one parameter's. */
    private static final Pattern CLOSED = Pattern.compile("</(?!parameter>)");
    private static final List<String> OWN = Arrays.asList("tool_call", "tool", "function", "parameter");
    /** One piece of markup that may be left over after a complete call. */
    private static final Pattern LEFT = Pattern.compile("\\s*(?:<(/?)(" + NAME + ")>|<?function=(" + NAME + ")?>)");

    // A call can start only outside inline code and fences. Inline code must close on its line,
    // otherwise its backtick is ordinary text. Everything after an unclosed fence stays text.
    private int markupStart(String text, boolean truncated, boolean closers) {
        if (jsonStart(text, truncated)) return 0;
        for (int i = 0; i < text.length();) {
            char c = text.charAt(i);
            if (c == '`' || c == '~') {
                int end = i + 1;
                while (end < text.length() && text.charAt(end) == c) end++;
                int run = end - i, line = text.indexOf('\n', end);
                int close = c == '`' ? close(text, end, line < 0 ? text.length() : line, c, run, false) : -1;
                boolean fence = close < 0 && run >= 3 && (c == '`' || lineStart(text, i) || afterListMarker(text, i));
                boolean quoted = close < 0 && c == '`' && (text.startsWith("<tool_call>", end) || text.startsWith("<function=", end));
                if (fence || quoted) {
                    close = close(text, end, text.length(), c, run, fence);
                    if (close < 0) return -1;
                }
                i = close < 0 ? end : close;
                continue;
            }
            if (c == '<') {
                if (text.startsWith("<tool_call>", i) || text.startsWith("<function=", i)
                        || closers && (text.startsWith("</tool_call>", i) || text.startsWith("</function>", i))) return i;
                if (truncated && text.length() - i < "<tool_call>".length()) {
                    String tail = text.substring(i);
                    if ("<tool_call>".startsWith(tail) || "<function=".startsWith(tail)) return i;
                }
                // A parameter whose function lost its opening. What is left of that is on the same line.
                if (text.startsWith("<parameter=", i)) return closers ? i : text.lastIndexOf('\n', i) + 1;
                if (truncated && "<parameter=".startsWith(text.substring(i))) return i;
                if (nameTag(text, i, truncated) && (parameterTag(text, i)
                        || text.substring(0, i).trim().isEmpty() && (closers || opensCall(text, i, truncated)))) return i;
            }
            if (c == 'f' && bareFunction(text, i, truncated)) return i;
            i++;
        }
        return -1;
    }

    /**
     * The reply is a call in Qwen's JSON form. After other words, or in a fence with words after it, it is an example. So is
     * any fence where the model may answer in words: "show me such a call" is asked with the functions there.
     */
    private boolean jsonStart(String text, boolean truncated) {
        if (!required && !select && text.trim().startsWith("`")) return false;
        Matcher m = JSON.matcher(text);
        boolean call = m.lookingAt() && jsonCall(m);
        if (!call && !(truncated && m.hitEnd() && text.indexOf('{') >= 0)) return false;
        int end = objectEnd(text, text.indexOf('{'));
        if (end < 0 || !text.trim().startsWith("`")) return true;
        String after = text.substring(end).replaceFirst("^\\s*```", "").trim();
        return leftover(after, m.group(1)) || markupStart(after, truncated, true) == 0;
    }

    /** Not every object with a name: "parameters" is also a word of function definitions. */
    private boolean jsonCall(Matcher m) {
        boolean declared = functions.containsKey(m.group(1)), object = m.group(3) != null;
        return m.group(2).equals("arguments") ? declared || object : declared && object;
    }

    /** After other words a name tag is often just a tag (<summary>), but not with the function's parameter in it. */
    private boolean parameterTag(String text, int i) {
        Matcher m = TAGS.matcher(text).region(i, text.length());
        if (!m.lookingAt()) return false;
        JSONObject props = properties(m.group(1));
        return props != null && props.has(m.group(2));
    }

    /**
     * Whether the name tag that starts a reply begins a broken call: nothing but closing tags, a parameter or a JSON
     * object follows it. With words or other tags in it (<summary>All good.</summary>) it is an ordinary answer.
     */
    private boolean opensCall(String text, int i, boolean truncated) {
        int end = text.indexOf('>', i);
        String rest = end < 0 ? "" : text.substring(end + 1).trim();
        return rest.startsWith("{") || rest.startsWith("<parameter=") || rest.matches("(?:</" + NAME + ">\\s*)*")
                || truncated && rest.startsWith("<") && rest.indexOf('>') < 0;
    }

    /** The name of a declared function as a tag. Any other tag, or this one inside a sentence, is text. */
    private boolean nameTag(String text, int i, boolean truncated) {
        if (!afterSentence(text, i)) return false;
        for (String name : functions.keySet()) {
            String tag = "<" + name + ">";
            if (text.startsWith(tag, i) || truncated && tag.startsWith(text.substring(i))) return true;
        }
        return false;
    }

    /** "function=NAME>" without its "<". */
    private boolean bareFunction(String text, int i, boolean truncated) {
        if (!text.startsWith("function=", i) || i > 0 && " \t\r\n>.!:".indexOf(text.charAt(i - 1)) < 0) return false;
        int from = i + "function=".length(), end = from;
        while (end < text.length() && nameChar(text.charAt(end))) end++;
        if (end == text.length()) return truncated || functions.containsKey(text.substring(from));
        return end > from && text.charAt(end) == '>';
    }

    private static boolean nameChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '-';
    }

    /** At the start of a line, or after a finished sentence on it. */
    private static boolean afterSentence(String text, int pos) {
        String line = text.substring(text.lastIndexOf('\n', pos - 1) + 1, pos).trim();
        return line.isEmpty() || ".!?\u2026\u3002\uff01\uff1f".indexOf(line.charAt(line.length() - 1)) >= 0;
    }

    /** The end of the closing run, or -1. */
    private static int close(String text, int from, int to, char c, int width, boolean fenced) {
        for (int i = from; i < to;) {
            if (text.charAt(i) != c) { i++; continue; }
            int end = i + 1;
            while (end < to && text.charAt(end) == c) end++;
            if (fenced ? end - i >= width && lineStart(text, i) && lineEnd(text, end) : end - i == width) return end;
            i = end;
        }
        return -1;
    }

    // A list marker may introduce a tilde fence, but must not close an existing one.
    private static boolean afterListMarker(String text, int pos) {
        int end = pos;
        while (end > 0 && (text.charAt(end - 1) == ' ' || text.charAt(end - 1) == '\t')) end--;
        if (end == pos || end == 0) return false;
        char marker = text.charAt(--end);
        if ("-*+".indexOf(marker) >= 0) return lineStart(text, end);
        if (marker != '.' && marker != ')') return false;
        int start = end;
        while (start > 0 && text.charAt(start - 1) >= '0' && text.charAt(start - 1) <= '9') start--;
        return start < end && end - start <= 9 && lineStart(text, start);
    }

    private static boolean lineStart(String text, int pos) {
        while (pos > 0 && " \t>".indexOf(text.charAt(pos - 1)) >= 0) pos--;
        return pos == 0 || text.charAt(pos - 1) == '\n';
    }

    private static boolean lineEnd(String text, int pos) {
        while (pos < text.length() && (text.charAt(pos) == ' ' || text.charAt(pos) == '\t')) pos++;
        return pos == text.length() || text.charAt(pos) == '\n' || text.charAt(pos) == '\r';
    }

    boolean hasMarkup(String reply) { return markupStart(reply, false, false) >= 0; }

    String truncatedContent(String reply) {
        int start = markupStart(reply, true, false);
        return start < 0 ? reply : reply.substring(0, start).trim();
    }

    /** Build the assistant message or SSE delta, keeping any introduction outside the call. */
    JSONObject parse(String reply, boolean stream) {
        JSONObject filled = fill ? filled(reply, stream) : null;
        if (filled != null) return filled;
        int start = markupStart(reply, false, true);
        if (start < 0) return null;
        String prefix = reply.substring(0, start).trim();
        Matcher stray = STRAY.matcher(reply).region(start, reply.length());
        if ((prefix.isEmpty() || afterSentence(prefix, prefix.length())) && stray.lookingAt()) start = stray.end();
        String body = reply.substring(start);
        if (!prefix.isEmpty() && explained(reply, start, prefix, body)) return null;
        // An earlier call in the JSON or tag form is a second call, unless it is an example in a fence.
        for (Matcher json = JSON.matcher(prefix); json.find();)
            if (jsonCall(json) && !AgentTools.insideFence(prefix, json.end())) return null;
        for (int i = prefix.indexOf('<'); i >= 0; i = prefix.indexOf('<', i + 1))
            if (nameTag(prefix, i, false) && !AgentTools.insideFence(prefix, i)) return null;
        try {
            JSONObject result = call(body.trim(), true);
            // Select mode checks the values in every form, also the allowed ones and VALUE.
            if (fill && result != null) {
                JSONObject args = values(result.getString("name"), new JSONObject(result.getString("arguments")));
                if (args == null || doubtful(withoutLeftOut(prefix, args))) return null;
            }
            return result == null ? null : message(prefix, result, stream);
        } catch (JSONException e) {
            return null;
        }
    }

    /** Whether the words before it make {@code body} an example. The form the model was shown is one only after a heading. */
    private static boolean explained(String reply, int start, String prefix, String body) {
        String line = prefix.substring(prefix.lastIndexOf('\n') + 1);
        if (HEADING.matcher(line).matches()) return true;
        boolean marked = MARKUP.matcher(body).lookingAt();
        if (marked && body.contains("</function>")) return false;
        // Without <tool_call>, a tag or an indented block after words may be part of the explanation.
        return !marked && (body.startsWith("<") || !afterSentence(reply, start)) || LEAD.matcher(line).find()
                || reply.substring(reply.lastIndexOf('\n', start) + 1, start).matches("(?: {4}|\\t)\\s*");
    }

    private static JSONObject message(String prefix, JSONObject function, boolean stream) throws JSONException {
        JSONObject call = new JSONObject().put("type", "function")
                .put("id", "call_" + UUID.randomUUID().toString().replace("-", "")).put("function", function);
        if (stream) call.put("index", 0);
        return new JSONObject().put("role", "assistant").put("content", prefix.isEmpty() ? JSONObject.NULL : prefix)
                .put("tool_calls", new JSONArray().put(call));
    }

    /** The call of a chosen function that has nothing to fill in. */
    static JSONObject plainCall(String name, boolean stream) throws JSONException {
        return message("", new JSONObject().put("name", name).put("arguments", "{}"), stream);
    }

    /**
     * The name and arguments of the one call that {@code body} is, or null. Without {@code checked} only the
     * form and the name count.
     */
    private JSONObject call(String body, boolean checked) throws JSONException {
        boolean opened = false, tags = false;
        Matcher m = OPEN.matcher(body);
        while (m.lookingAt() && !functions.containsKey(m.group(1))) {
            opened = true;
            body = body.substring(m.end());
            m = OPEN.matcher(body);
        }
        body = body.trim();
        JSONObject args = new JSONObject();
        String name, rest;
        if ((m = FUNCTION.matcher(body)).lookingAt() || opened && (m = EQUALS.matcher(body)).lookingAt()) {
            name = m.group(1);
            rest = parameters(PARAM, name, body.substring(m.end()), args, checked);
            tags = true;
        } else if ((m = TAG.matcher(body)).lookingAt()) {
            name = m.group(1);
            rest = body.substring(m.end());
            rest = parameters(PARAM.matcher(rest).lookingAt() ? PARAM : TAG_PARAM, name, rest, args, checked);
            tags = true;
        } else if ((m = FENCED.matcher(body)).lookingAt()) {
            int end = objectEnd(body, m.end() - 1);
            if (end < 0) return null;
            JSONObject json = new JSONObject(body.substring(m.end() - 1, end));
            JSONObject given = json.optJSONObject(json.has("arguments") ? "arguments" : "parameters");
            if (json.length() != 2 || given == null || !(json.opt("name") instanceof String)) return null;
            name = json.getString("name");
            rest = body.substring(end);
            if (m.group(1) != null) rest = rest.replaceFirst("^\\s*```", "");
            for (Iterator<String> keys = given.keys(); keys.hasNext();) {
                String key = keys.next();
                if (checked && !argument(name, key, given.get(key), args)) return null;
            }
        } else if (opened && (m = PLAIN.matcher(body)).lookingAt()) {
            name = m.group(1);
            rest = body.substring(m.end());
            String value = m.group(2) == null ? "" : m.group(2).trim();
            if (checked && !value.isEmpty() && !argument(name, onlyParameter(name, value), value, args)) return null;
        } else {
            return null;
        }
        JSONObject fn = functions.get(name);
        if (fn == null || rest == null || !leftover(rest, name)) return null;
        if (!checked) return new JSONObject().put("name", name);
        JSONObject schema = fn.optJSONObject("parameters");
        JSONArray needed = schema == null ? null : schema.optJSONArray("required");
        if (needed != null) for (int i = 0; i < needed.length(); i++)
            if (!args.has(needed.getString(i))) return null;
        // The engine also stops without a word when its context is full. Without any closing tag of the call, a
        // parameter that is not there may be missing for that reason.
        JSONObject props = properties(name);
        if (tags && props != null && args.length() < props.length() && !CLOSED.matcher(rest).find()) return null;
        return new JSONObject().put("name", name).put("arguments", args.toString());
    }

    /**
     * Reads closed parameters into {@code args} and returns what follows them, or null. A parameter without its closing
     * tag may be half a value, so it stays in what follows and leftover() refuses it.
     */
    private String parameters(Pattern form, String name, String body, JSONObject args, boolean checked)
            throws JSONException {
        int pos = 0;
        Matcher param = form.matcher(body);
        while (param.region(pos, body.length()).lookingAt()) {
            String key = param.group(1), value = param.group(2);
            // Only the template's framing newlines are disposable, including CRLF.
            value = value.replaceFirst("^\\r?\\n", "").replaceFirst("\\r?\\n\\z", "");
            if (MARKUP.matcher(value).find() || value.contains("<parameter=") || value.contains("</function>")
                    || value.contains("</tool_call>") || form == TAG_PARAM
                    && (Pattern.compile("<" + key + "[\\s/>]").matcher(value).find() || value.contains("</" + name + ">"))
                    || checked && !argument(name, key, value, args)) return null;
            pos = param.end();
        }
        return body.substring(pos);
    }

    /** Adds one argument if the schema of {@code name} has it with this type. */
    private boolean argument(String name, String key, Object value, JSONObject args) throws JSONException {
        JSONObject props = properties(name);
        if (key == null || args.has(key) || props == null || !props.has(key)) return false;
        Object declared = props.getJSONObject(key).opt("type");
        if (declared == null) declared = "string";
        if (value instanceof String && (!matches(declared, value)
                || "null".equals(value) && matches(declared, JSONObject.NULL))) {
            JSONTokener tokens = new JSONTokener((String) value);
            value = tokens.nextValue();
            if (tokens.nextClean() != 0) return false;
        }
        if (!matches(declared, value)) return false;
        args.put(key, value);
        return true;
    }

    private JSONObject properties(String name) {
        JSONObject fn = functions.get(name), schema = fn == null ? null : fn.optJSONObject("parameters");
        return schema == null ? null : schema.optJSONObject("properties");
    }

    /**
     * Which parameter a value without a name is for: the only one, or the only required one. Null when that is a
     * guess: the value is JSON or in brackets or quotes, names a parameter ("find: path: report.pdf"), or may be
     * several values of a function with several parameters.
     */
    private String onlyParameter(String name, String value) throws JSONException {
        JSONObject props = properties(name);
        if (props == null || "{[(\"".indexOf(value.charAt(0)) >= 0
                || props.length() > 1 && value.matches("(?s).*[,;\\n].*")) return null;
        StringBuilder words = new StringBuilder("arguments|parameters");
        for (Iterator<String> keys = props.keys(); keys.hasNext();) words.append('|').append(Pattern.quote(keys.next()));
        if (Pattern.compile("(?i)(?<![a-z0-9_])(?:" + words + ")[\"'`*\\s]*[:=]").matcher(value).find()) return null;
        JSONArray needed = functions.get(name).getJSONObject("parameters").optJSONArray("required");
        if (needed != null && needed.length() == 1) return needed.getString(0);
        return props.length() == 1 ? props.keys().next() : null;
    }

    /** The end of the JSON object that starts at {@code from}, or -1. */
    private static int objectEnd(String text, int from) {
        int depth = 0;
        boolean quoted = false;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '\\') i++;
                else if (c == '"') quoted = false;
            } else if (c == '"') quoted = true;
            else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i + 1;
        }
        return -1;
    }

    /**
     * After a complete call only broken or repeated markup may follow: its closing tags, and the same call opened
     * again with nothing in it. Words, a parameter or another function's name may be a different call.
     */
    private boolean leftover(String rest, String name) {
        Matcher m = LEFT.matcher(rest);
        int pos = 0;
        while (m.region(pos, rest.length()).lookingAt()) {
            String tag = m.group(2), opened = m.group(3);
            // Any other closing tag shows that the call stood in something (<pre>), or that a value was longer.
            if (tag != null && !tag.equals(name) && (!OWN.contains(tag)
                    || m.group(1).isEmpty() && functions.containsKey(tag))) return false;
            if (opened != null && !opened.equals(name)
                    && (!opened.matches("tool_call|function") || functions.containsKey(opened))) return false;
            pos = m.end();
        }
        String half = rest.substring(pos).trim();
        if (half.isEmpty()) return true;
        if (half.length() == 1) return false;
        for (String tag : OWN) if (("</" + tag + ">").startsWith(half)) return true;
        return ("</" + name + ">").startsWith(half) || "<tool_call>".startsWith(half) || ("<function=" + name + ">").startsWith(half);
    }

    private static boolean matches(Object declared, Object value) {
        if (declared instanceof JSONArray) {
            JSONArray types = (JSONArray) declared;
            for (int i = 0; i < types.length(); i++)
                if (matches(types.optString(i), value)) return true;
            return false;
        }
        if (!(declared instanceof String)) return false;
        String type = (String) declared;
        switch (type) {
            case "null": return value == JSONObject.NULL;
            case "string": return value instanceof String;
            case "boolean": return value instanceof Boolean;
            case "integer": return value instanceof Integer || value instanceof Long;
            case "number": return value instanceof Number;
            case "object": return value instanceof JSONObject;
            case "array": return value instanceof JSONArray;
            default: return false;
        }
    }
}
