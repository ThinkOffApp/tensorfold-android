package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Per-request OpenAI-compatible function tools.
 *
 * <p>Parsing returns every complete call in one assistant turn when
 * {@code parallel_tool_calls} is enabled. Each call has a unique ID and a
 * streaming index. The server never executes these functions. The client owns
 * scheduling, permissions, execution, and the matching tool results.</p>
 */
final class ConnectTools {
    private static final String NAME = "[a-zA-Z0-9_-]{1,64}";
    private final Map<String, JSONObject> functions = new LinkedHashMap<>();
    final boolean required, parallel;
    final String forcedName;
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
        forcedName = forced;
        required = forced != null || "required".equals(choice);
        if (!body.isNull("parallel_tool_calls") && !(body.opt("parallel_tool_calls") instanceof Boolean))
            throw new IllegalArgumentException("parallel_tool_calls must be a boolean.");
        parallel = forced == null && body.optBoolean("parallel_tool_calls", true);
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
            resolveRoot(fn);
            if (functions.put(name, fn) != null) throw new IllegalArgumentException("Duplicate tool name.");
            if (select && !required && SKIP.equalsIgnoreCase(name))
                throw new IllegalArgumentException("A tool cannot be named skip in tool_mode select.");
        }
        if (required && !enabled()) throw new IllegalArgumentException("tool_choice requires a matching tool.");
    }

    /** Parameters that are only a reference, as some libraries write them, are replaced by what it points to. */
    private static void resolveRoot(JSONObject fn) throws JSONException {
        JSONObject schema = fn.optJSONObject("parameters");
        for (int i = 0; schema != null && schema.has("$ref"); i++) {
            JSONObject target = i < 8 ? resolveRef(schema.optString("$ref"), schema) : null;
            if (target == null) throw new IllegalArgumentException("The parameters of " + fn.getString("name") + " are a reference that is not in them.");
            target = new JSONObject(target.toString());
            for (String defs : new String[]{"$defs", "definitions"}) if (schema.has(defs)) target.put(defs, schema.get(defs));
            fn.put("parameters", schema = target);
        }
    }

    /** One function of these, which the model must call. */
    private ConnectTools(String name, JSONObject fn) {
        functions.put(name, fn);
        forcedName = name;
        required = true;
        select = false;
        fill = true;
        parallel = false;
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

    JSONArray definitions() throws JSONException {
        JSONArray out = new JSONArray();
        for (JSONObject fn : functions.values())
            out.put(new JSONObject().put("type", "function").put("function", fn));
        return out;
    }

    // Pass signatures once, through the pinned engine's native tool template.
    JSONArray prepare(JSONArray messages, int budget, JSONArray active, boolean thinking) throws JSONException {
        if (required || (enabled() && !parallel)) {
            JSONObject first = messages.getJSONObject(0);
            boolean system = "system".equals(first.getString("role"));
            String instruction = (system ? first.getString("content") + "\n" : "") + (parallel
                    ? "Call one or more functions. Use a separate <tool_call> block for each independent call."
                    : required ? "Call one function." : "Call at most one function in this response.");
            JSONArray copy = new JSONArray().put(new JSONObject().put("role", "system").put("content", instruction));
            for (int i = system ? 1 : 0; i < messages.length(); i++) copy.put(messages.get(i));
            messages = copy;
        }
        int reserve = active.length() == 0 ? 0 : ChatContext.tokens(active.toString());
        if (budget - reserve < 128) throw new IllegalArgumentException("No room for tools.");
        JSONArray sent = ChatContext.request(ChatContext.fit(messages, budget - reserve), active, thinking);
        if (active.length() > 0 || "tool".equals(messages.getJSONObject(messages.length()-1).optString("role"))) {
            for (int i = 0; i < sent.length(); i++) {
                budget -= ChatContext.estimate(sent.getJSONObject(i));
                if (budget < 0) throw new IllegalArgumentException(
                        "System prompt, tools and latest turn exceed the prompt budget. Send fewer tools or shorter results.");
            }
        }
        return sent;
    }

    // The JNI entry point accepts messages only, so the functions go into the system message. For a call they are listed
    // with a concrete XML example and a fixed parameter order. The compact form is used only when the detailed one would
    // not fit with the system message and the latest turn, so the list stays the same from one request to the next and a
    // start the engine saved can be used again. Select mode has texts of its own.
    JSONArray prepare(JSONArray messages, int budget) throws JSONException {
        if (!enabled()) return ChatContext.fit(messages, budget);
        // fit always retains the latest turn. Reject a request that still cannot fit rather
        // than dropping a result or sending an incomplete call to the model.
        JSONArray sent;
        if (select || fill) {
            // Any function can be the chosen one: a request too large for its schema fails now, not after the choice.
            if (select) for (String name : functions.keySet()) if (hasParameters(name)) only(name).prepare(messages, budget);
            StringBuilder prompt = new StringBuilder();
            if (select) selection(prompt);
            else values(prompt);
            sent = ChatContext.fit(withSystemPrompt(messages, "\n", prompt.toString()), budget);
        } else {
            if (functions.size() <= 16) {
                sent = ChatContext.fit(withSystemPrompt(messages, "\n\n", buildToolInstructions(false)), budget);
                if (exceedsBudget(sent, budget))
                    sent = ChatContext.fit(withSystemPrompt(messages, "\n\n", buildToolInstructions(true)), budget);
            } else {
                sent = ChatContext.fit(withSystemPrompt(messages, "\n\n", buildToolInstructions(true)), budget);
            }
        }
        if (exceedsBudget(sent, budget)) throw new IllegalArgumentException(
                "System prompt, tools and latest turn exceed the prompt budget. Send fewer tools or shorter results.");
        return sent;
    }

    /** A new list, since select mode prepares the same messages twice: the caller's own system text, then ours. */
    private static JSONArray withSystemPrompt(JSONArray messages, String between, String prompt) throws JSONException {
        JSONObject first = messages.getJSONObject(0);
        boolean hasSystem = "system".equals(first.getString("role"));
        String own = hasSystem ? first.getString("content") : "";
        JSONArray out = new JSONArray().put(new JSONObject().put("role", "system")
                .put("content", own.isEmpty() ? prompt : own + between + prompt));
        for (int i = hasSystem ? 1 : 0; i < messages.length(); i++) out.put(messages.getJSONObject(i));
        return out;
    }

    /** Select mode's second question: the values of the one function that was chosen. */
    private void values(StringBuilder prompt) {
        String name = functions.keySet().iterator().next();
        prompt.append("The last request needs the function ").append(name).append(". Do not answer or explain. ")
                .append("Reply only with its values as JSON, without optional ones you don't need, like this: {");
        JSONObject props = properties(name);
        String sep = "";
        if (props != null) for (Iterator<String> keys = props.keys(); keys.hasNext(); sep = ", ")
            prompt.append(sep).append(JSONObject.quote(keys.next())).append(": ").append(VALUE);
        prompt.append("}\n").append(functions.get(name)).append('\n');
    }

    private static boolean exceedsBudget(JSONArray sent, int budget) {
        int remaining = budget;
        for (int i = 0; i < sent.length(); i++) {
            remaining -= ChatContext.estimate(sent.optJSONObject(i));
            if (remaining < 0) return true;
        }
        return false;
    }

    private String buildToolInstructions(boolean compact) {
        String directive;
        if (forcedName != null) {
            directive = "You MUST call only the " + forcedName + " tool. Reply only with that tool call.";
        } else if (required) {
            directive = "You MUST call exactly one tool below. Reply only with that tool call.";
        } else {
            directive = "Call a tool only when needed; otherwise answer normally. "
                    + "After a result, answer directly if possible. "
                    + "When calling a tool, emit the <tool_call> immediately with no preamble.";
        }
        boolean hasParams = false;
        for (JSONObject fn : functions.values()) {
            JSONObject schema = fn.optJSONObject("parameters");
            JSONObject props = schema == null ? null : schema.optJSONObject("properties");
            if (props != null && props.length() > 0) {
                hasParams = true;
                break;
            }
        }
        StringBuilder out = new StringBuilder(directive);
        if (hasParams) {
            out.append("\nTo call a tool, reply in this XML format (example only; use only tools listed below):\n")
                    .append("<tool_call>\n<function=get_weather>\n<parameter=city>\nParis\n</parameter>\n</function>\n</tool_call>\n")
                    .append("Use exact tool and parameter names from Available tools")
                    .append(compact ? " (* = required)" : "")
                    .append(". Omit <parameter=...> tags for zero-argument tools. "
                            + "Pass JSON values for integer, number, boolean, array, and object parameters.\n")
                    .append("Available tools:");
        } else {
            out.append("\nTo call a tool, reply in this XML format (example only; use only tools listed below):\n")
                    .append("<tool_call>\n<function=check_status>\n</function>\n</tool_call>\n")
                    .append("Use only the exact tool name from Available tools.\n")
                    .append("Available tools:");
        }
        for (JSONObject fn : functions.values()) {
            String formatted = compact ? formatCompact(fn) : formatDetailed(fn);
            out.append('\n').append(formatted != null ? formatted : "- " + fn.optString("name") + ": " + fn);
        }
        return out.toString();
    }

    private static List<String> sortedParamNames(JSONObject props, Set<String> req) {
        List<String> names = new ArrayList<>();
        JSONArray arr = props.names();
        if (arr != null) for (int i = 0; i < arr.length(); i++) names.add(arr.optString(i));
        names.sort((a, b) -> {
            boolean ra = req.contains(a), rb = req.contains(b);
            return ra != rb ? (ra ? -1 : 1) : a.compareTo(b);
        });
        return names;
    }

    private static Set<String> requiredSet(JSONObject schema) {
        Set<String> req = new HashSet<>();
        JSONArray arr = schema == null ? null : schema.optJSONArray("required");
        if (arr != null) for (int i = 0; i < arr.length(); i++) req.add(arr.optString(i));
        return req;
    }

    private static String formatCompact(JSONObject fn) {
        String name = fn.optString("name");
        JSONObject schema = fn.optJSONObject("parameters");
        if (hasUnsupportedRootKeyword(schema)) return null;
        JSONObject props = schema == null ? null : schema.optJSONObject("properties");
        StringBuilder sig = new StringBuilder(name).append('(');
        if (props != null && props.length() > 0) {
            Set<String> req = requiredSet(schema);
            List<String> names = sortedParamNames(props, req);
            for (int i = 0; i < names.size(); i++) {
                if (i > 0) sig.append(", ");
                String k = names.get(i);
                JSONObject ps = props.optJSONObject(k);
                String t = compactType(ps, schema, 0);
                if (t == null) return null;
                sig.append(k).append(':').append(t);
                if (req.contains(k)) sig.append('*');
            }
        }
        sig.append(')');
        String desc = fn.optString("description", "").trim().replace('\n', ' ');
        if (!desc.isEmpty()) {
            if (desc.length() > 100) desc = desc.substring(0, 97) + "...";
            return "- " + sig + ": " + desc;
        }
        return "- " + sig;
    }

    private static String formatDetailed(JSONObject fn) {
        String name = fn.optString("name");
        String desc = fn.optString("description", "").trim();
        String header = desc.isEmpty() ? "- " + name : "- " + name + ": " + desc;
        JSONObject schema = fn.optJSONObject("parameters");
        if (!sayable(fn)) return null;
        JSONObject props = schema == null ? null : schema.optJSONObject("properties");
        if (props == null || props.length() == 0) return header + " (no parameters)";
        Set<String> req = requiredSet(schema);
        List<String> names = sortedParamNames(props, req);
        StringBuilder out = new StringBuilder(header);
        for (String k : names) {
            JSONObject ps = props.optJSONObject(k);
            String t = compactType(ps, schema, 0);
            if (t == null) return null;
            out.append("\n  - ").append(k).append(": ").append(t).append(req.contains(k) ? " (required" : " (optional");
            if (ps.has("default")) out.append(", default ").append(literal(ps.opt("default")));
            out.append(')');
            String pd = ps.optString("description", "").trim();
            if (!pd.isEmpty()) out.append(" — ").append(pd);
        }
        return out.toString();
    }

    /**
     * Whether the detailed form says everything the function's schema does. If not, the model gets the schema itself:
     * Connect does not check limits, formats or nested values, so a rule the model never saw would be broken unnoticed.
     */
    private static boolean sayable(JSONObject fn) {
        JSONObject schema = fn.optJSONObject("parameters");
        if (schema == null) return fn.isNull("parameters");
        for (Iterator<String> keys = schema.keys(); keys.hasNext();) {
            String key = keys.next();
            if (key.equals("description") ? !fn.optString("description").equals(schema.optString(key))
                    : key.equals("additionalProperties") ? !(schema.opt(key) instanceof Boolean)
                    : !Arrays.asList("type", "properties", "required", "title", "$schema", "$defs", "definitions").contains(key)) return false;
        }
        JSONObject props = schema.optJSONObject("properties");
        if (props == null || props.length() == 0) return requiredSet(schema).isEmpty();
        for (Iterator<String> keys = props.keys(); keys.hasNext();)
            if (!sayable(props.optJSONObject(keys.next()), schema, 0)) return false;
        return true;
    }

    /** The same for one parameter ({@code depth} 0) or a type inside it: only words that compactType writes out. */
    private static boolean sayable(JSONObject schema, JSONObject root, int depth) {
        if (schema == null || depth >= 8) return false;
        Set<String> words = new HashSet<>();
        for (Iterator<String> keys = schema.keys(); keys.hasNext();) words.add(keys.next());
        words.remove("title");
        if (depth == 0) {
            words.remove("description");
            if (words.remove("default") && literal(schema.opt("default")) == null) return false;
        }
        if (words.isEmpty()) return true;
        if (words.remove("$ref")) return words.isEmpty() && sayable(resolveRef(schema.optString("$ref"), root), root, depth + 1);
        for (String list : new String[]{"allOf", "anyOf", "oneOf"}) if (words.remove(list)) {
            JSONArray branches = schema.optJSONArray(list);
            if (branches == null || branches.length() == 0 || !words.isEmpty()) return false;
            for (int i = 0; i < branches.length(); i++) if (!sayable(branches.optJSONObject(i), root, depth + 1)) return false;
            return true;
        }
        Object type = schema.opt("type");
        words.remove("type");
        if (words.remove("const")) return words.isEmpty() && literal(schema.opt("const")) != null;
        if (words.remove("enum")) {
            JSONArray allowed = schema.optJSONArray("enum");
            if (allowed == null || allowed.length() == 0 || !words.isEmpty()) return false;
            boolean text = allowed.opt(0) instanceof String;
            // Written without quotes: every value must be plainly a word, or every one a number.
            for (int i = 0; i < allowed.length(); i++) {
                Object v = allowed.opt(i);
                if (text ? !(v instanceof String) || !((String) v).matches("(?!(?:true|false|null)\\z)[A-Za-z][^|\\[\\]\\r\\n]*")
                        : !(v instanceof Integer || v instanceof Long)) return false;
            }
            return true;
        }
        if (type instanceof JSONArray) return words.isEmpty();
        if ("array".equals(type) && words.remove("items")) return words.isEmpty() && sayable(schema.optJSONObject("items"), root, depth + 1);
        if ("object".equals(type) && schema.opt("additionalProperties") instanceof Boolean) words.remove("additionalProperties");
        return type instanceof String && words.isEmpty();
    }

    /** One plain value as JSON, or null. */
    private static String literal(Object value) {
        if (value instanceof String) return JSONObject.quote((String) value);
        return value == JSONObject.NULL || value instanceof Number || value instanceof Boolean ? String.valueOf(value) : null;
    }

    private static boolean hasUnsupportedRootKeyword(JSONObject schema) {
        if (schema == null) return false;
        return schema.has("not") || schema.has("if") || schema.has("then") || schema.has("else")
                || schema.has("allOf") || schema.has("anyOf") || schema.has("oneOf");
    }

    private static JSONObject resolveRef(String ref, JSONObject root) {
        if (root == null || ref == null || !ref.startsWith("#/")) return null;
        String[] parts = ref.substring(2).split("/");
        JSONObject cur = root;
        for (String part : parts) {
            String key = part.replace("~1", "/").replace("~0", "~");
            cur = cur.optJSONObject(key);
            if (cur == null) return null;
        }
        return cur;
    }

    /**
     * The type in a few characters, or null when it has none. Limits, formats and nested descriptions are not in it: the
     * detailed form is used only when there are none (sayable), the compact one leaves them out to fit at all.
     */
    private static String compactType(JSONObject schema, JSONObject root, int depth) {
        if (schema == null) return "any";
        if (depth >= 8) return null;
        if (schema.has("not") || schema.has("if") || schema.has("then") || schema.has("else")) return null;
        if (schema.has("$ref")) {
            JSONObject target = resolveRef(schema.optString("$ref", null), root);
            if (target == null) return null;
            return compactType(target, root, depth + 1);
        }
        if (schema.has("const")) {
            Object v = schema.opt("const");
            return v instanceof String ? JSONObject.quote((String) v) : String.valueOf(v);
        }
        JSONArray allOf = schema.optJSONArray("allOf");
        if (allOf != null) {
            if (allOf.length() == 0) return null;
            StringBuilder merged = new StringBuilder();
            for (int i = 0; i < allOf.length(); i++) {
                JSONObject br = allOf.optJSONObject(i);
                if (br == null) return null;
                String lbl = compactType(br, root, depth + 1);
                if (lbl == null) return null;
                if (merged.length() > 0) merged.append('&');
                merged.append(lbl);
            }
            return merged.toString();
        }
        JSONArray enums = schema.optJSONArray("enum");
        if (enums != null && enums.length() > 0) {
            StringBuilder b = new StringBuilder("enum[");
            for (int i = 0; i < enums.length(); i++) {
                if (i > 0) b.append('|');
                Object v = enums.opt(i);
                b.append(v instanceof String ? (String) v : String.valueOf(v));
            }
            return b.append(']').toString();
        }
        Object rawType = schema.opt("type");
        if (rawType instanceof String) {
            String t = (String) rawType;
            if ("array".equals(t)) {
                JSONObject items = schema.optJSONObject("items");
                if (items == null) return "array";
                String it = compactType(items, root, depth + 1);
                return it == null ? null : "array<" + it + ">";
            }
            if ("object".equals(t)) {
                JSONObject props = schema.optJSONObject("properties");
                if (props != null && props.length() > 0) {
                    if (depth >= 4) return null;
                    List<String> keys = new ArrayList<>();
                    JSONArray names = props.names();
                    if (names != null) for (int i = 0; i < names.length(); i++) keys.add(names.optString(i));
                    Collections.sort(keys);
                    StringBuilder b = new StringBuilder("object{");
                    for (int i = 0; i < keys.size(); i++) {
                        if (i > 0) b.append(", ");
                        String k = keys.get(i);
                        String kt = compactType(props.optJSONObject(k), root, depth + 1);
                        if (kt == null) return null;
                        b.append(k).append(':').append(kt);
                    }
                    return b.append('}').toString();
                }
                return "object";
            }
            return t;
        }
        if (rawType instanceof JSONArray) {
            JSONArray ts = (JSONArray) rawType;
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < ts.length(); i++) {
                if (ts.opt(i) instanceof String) {
                    if (b.length() > 0) b.append('|');
                    b.append(ts.optString(i));
                }
            }
            if (b.length() > 0) return b.toString();
        }
        for (String uk : new String[]{"anyOf", "oneOf"}) {
            JSONArray branches = schema.optJSONArray(uk);
            if (branches == null || branches.length() == 0) continue;
            Set<String> seen = new HashSet<>();
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < branches.length(); i++) {
                JSONObject br = branches.optJSONObject(i);
                if (br == null) return null;
                String lbl = compactType(br, root, depth + 1);
                if (lbl == null) return null;
                if (seen.add(lbl)) {
                    if (b.length() > 0) b.append('|');
                    b.append(lbl);
                }
            }
            if (b.length() > 0) return b.toString();
        }
        return "any";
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
            JSONObject schema = props.optJSONObject(key);
            JSONArray allowed = schema == null ? null : schema.optJSONArray("enum");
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
    /** "<function_inventory>\n</function_inventory>": underscore instead of '='. */
    private static final Pattern FUNCTION_UNDERSCORE = Pattern.compile("<function_(" + NAME + ")>");
    /** "<function>inventory</function>": zero-arg tool name inside <function>...</function>. */
    private static final Pattern FUNCTION_TAG_BODY = Pattern.compile("<function>\\s*(" + NAME + ")\\s*</function>");
    /** "<tool_call>\nfunction=inventory\n</tool_call>" or "<tool_call>\n<function=inventory<\n{}\n</tool>" inside <tool_call>. */
    private static final Pattern FUNCTION_BARE = Pattern.compile("<?function=(" + NAME + ")<?(?![a-zA-Z0-9_-])\\s*(?=\\{|</tool(?:_call)?>|</func(?:tion)?>|<parameter=|$)");
    /** "I will call it.\n</tool_call>\n<tool_call>\n<function=...": a closing tag before the call (Qwen4 on the S24, 27 Dec 2026). */
    private static final Pattern STRAY = Pattern.compile("</tool_call>\\s*(?=<tool_call>|<function=)");
    /** "<tool_call> =find <parameter=...": "function" left out. */
    private static final Pattern EQUALS = Pattern.compile("=\\s*(" + NAME + ")(?![a-zA-Z0-9_-])\\s*>?");
    /** "<tool_call> find: report.pdf </tool_call>", "<tool_call>\n[inventory]\n</tool_call>", or "<tool_call>\ninventory>\n\n</tool_call>" */
    private static final Pattern PLAIN = Pattern.compile("(?:\\[(" + NAME + ")\\]\\s*|(" + NAME + ")>?\\s*(?::([^<]*))?)</tool(?:_call)?>");
    /** "<tool_call>\npost_chat\n{\"text\": \"...\"}" (closing </tool_call> may be stripped as a special token). */
    private static final Pattern NAMED_JSON = Pattern.compile("(" + NAME + ")\\s*(?=\\{)");
    /** "<tool_call>\nget_sleep>\n<parameter=..." or "<tool_call>\nwebdav_write\n</parameter>\n<parameter=..." (dropped <function=). */
    private static final Pattern NAMED_PARAMS = Pattern.compile("(" + NAME + ")>?\\s*(?:</parameter>\\s*)?(?=<parameter=)");
    /** "<tool_call>\nimcp_maps_directions(destinationCoordinates={...}, transportType=\"walking\")". */
    private static final Pattern PYTHON_CALL = Pattern.compile("(" + NAME + ")\\s*\\(");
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
    private static final List<String> OWN = Arrays.asList("tool_call", "tool", "function", "func", "parameter");
    private static final Set<String> JSON_META_KEYS = Set.of(
            "name", "function_name", "function", "tool", "tool_name", "tool_call", "type", "id");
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
                if (text.startsWith("<function_", i)) {
                    Matcher mu = FUNCTION_UNDERSCORE.matcher(text).region(i, text.length());
                    if (mu.lookingAt() && functions.containsKey(mu.group(1))) return i;
                }
                if (text.startsWith("<function>", i)) {
                    Matcher mt = FUNCTION_TAG_BODY.matcher(text).region(i, text.length());
                    if (mt.lookingAt() && functions.containsKey(mt.group(1))) return i;
                }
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
        int brace = text.indexOf('{');
        if (brace >= 0 && text.substring(0, brace).matches("\\s*(?:```(?:json)?\\s*)?")) {
            int end = objectEnd(text, brace);
            if (end >= 0) {
                try {
                    JSONObject raw = new JSONObject(text.substring(brace, end));
                    JSONObject unwrapped = unwrapJsonCall(raw);
                    String name = unwrapped == null ? null : singleJsonName(unwrapped, "name", "function_name", "function", "tool", "tool_name", "tool_call");
                    int argKeys = unwrapped == null ? 0 : countJsonArgKeys(unwrapped);
                    Object rawArgs = unwrapped == null ? null : (unwrapped.has("arguments") ? unwrapped.opt("arguments")
                            : (unwrapped.has("parameters") ? unwrapped.opt("parameters") : unwrapped.opt("params")));
                    boolean validArgs = argKeys <= 1 && rawArgs instanceof JSONObject;
                    if (!validArgs && argKeys <= 1 && rawArgs instanceof String) {
                        JSONTokener t = new JSONTokener((String) rawArgs);
                        Object pa = t.nextValue();
                        validArgs = pa instanceof JSONObject && t.nextClean() == 0;
                    }
                    boolean onlyAllowed = unwrapped != null;
                    if (onlyAllowed) {
                        for (Iterator<String> keys = unwrapped.keys(); keys.hasNext();) {
                            String k = keys.next();
                            if (!JSON_META_KEYS.contains(k) && !"arguments".equals(k)
                                    && !"parameters".equals(k) && !"params".equals(k)) {
                                onlyAllowed = false;
                                break;
                            }
                        }
                    }
                    if (name != null && functions.containsKey(name) && validArgs && onlyAllowed) {
                        if (!text.trim().startsWith("`")) return true;
                        String after = text.substring(end).replaceFirst("^\\s*```", "").trim();
                        return leftover(after, name) || markupStart(after, truncated, true) == 0;
                    }
                } catch (JSONException ignored) {}
            }
        }
        Matcher m = JSON.matcher(text);
        boolean call = m.lookingAt() && jsonCall(m);
        if (!call && !(truncated && m.hitEnd() && brace >= 0)) return false;
        int end = objectEnd(text, brace);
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

    // With thinking off Qwen can echo the opening delimiter before the first function.
    // Only collapse an empty run at the very start. Leave examples, arguments and closes intact.
    private static final Pattern ECHOED_OPEN = Pattern.compile(
            "\\A\\s*(?:<tool_call>\\s*){2,}(?=<function=)");

    static String normalizeOpening(String answer) {
        String normalized = answer.replaceAll("<function\\s+name=\"(" + NAME + ")\"\\s*>", "<function=$1>")
                .replaceAll("<param\\s+name=\"(" + NAME + ")\"\\s*>", "<parameter=$1>")
                .replace("</param>", "</parameter>");
        return ECHOED_OPEN.matcher(normalized).replaceFirst("<tool_call>");
    }

    boolean hasMarkup(String reply) { return markupStart(reply, false, false) >= 0; }

    boolean shouldStopEarly(String reply) { return shouldStopEarly(reply, false); }

    /**
     * Whether the reply so far is a finished call, so that the model need not go on. Only a call that starts its line
     * outside thoughts, fences and inline code counts, and only with its outer closing tag: a bare {@code </function>} can
     * be part of a value. Where the model may answer in words, nothing may stand before the call either, because the
     * words after it can make it an example ("I have not run it"). Never in select mode: what follows the name or the
     * values there can still take them back.
     *
     * <p>{@code hidden}: the last token added nothing to the text. The engine leaves special tokens out, and in Qwen4's
     * vocabulary both outer tags are such tokens. Right after a complete function that token is the closing tag.
     */
    boolean shouldStopEarly(String reply, boolean hidden) {
        if (select || fill || reply == null || reply.isEmpty()) return false;
        int n = reply.length(), from = 0;
        boolean words = false;
        for (int i = 0; i < n;) {
            // Skip reasoning spans; unclosed reasoning means never stop early.
            if (reply.startsWith("<thinking>", i) || reply.startsWith("<think>", i)) {
                String close = reply.startsWith("<thinking>", i) ? "</thinking>" : "</think>";
                int end = reply.indexOf(close, i);
                if (end < 0) return false;
                words |= !reply.substring(from, i).trim().isEmpty();
                i = from = end + close.length();
                continue;
            }
            char c = reply.charAt(i);
            // Skip fenced code blocks and inline code spans; any unclosed backtick span suppresses early stop.
            if (c == '`' || c == '~') {
                int end = i + 1;
                while (end < n && reply.charAt(end) == c) end++;
                int run = end - i;
                boolean fence = run >= 3 && (c == '`' || lineStart(reply, i) || afterListMarker(reply, i));
                if (fence || c == '`') {
                    end = close(reply, end, n, c, run, fence);
                    if (end < 0) return false;
                }
                i = end;
                continue;
            }
            if (reply.startsWith("<tool_call>", i) || reply.startsWith("<function=", i)) {
                if (i > 0 && reply.charAt(i - 1) != '\n') return false;
                if (!required && (words || !reply.substring(from, i).trim().isEmpty())) return false;
                // Only the newest closing tag: the ones before it were looked at when they came. This runs for every token.
                int close = reply.lastIndexOf("</tool_call>"), closed = close + "</tool_call>".length();
                if (close > i && isOwnLine(reply, close) && lineEnd(reply, closed) && parse(reply.substring(0, closed), false) != null) return true;
                int tClose = reply.lastIndexOf("</tool>"), tClosed = tClose + "</tool>".length();
                if (tClose > i && isOwnLine(reply, tClose) && lineEnd(reply, tClosed) && parse(reply.substring(0, tClosed), false) != null) return true;
                String text = reply.replaceFirst("\\s+\\z", "");
                return hidden && text.endsWith("</function>") && isOwnLine(text, text.length() - "</function>".length())
                        && parse(text, false) != null;
            }
            i++;
        }
        return false;
    }

    private static boolean isOwnLine(String text, int pos) {
        int p = pos;
        while (p > 0 && (text.charAt(p - 1) == ' ' || text.charAt(p - 1) == '\t')) p--;
        return p == 0 || text.charAt(p - 1) == '\n';
    }

    /**
     * What may be shown of a reply that the token limit cut. In select mode's second reply that is nothing: it was asked
     * for values alone, so whatever it wrote is a part of the call, in any form or fence.
     */
    String truncatedContent(String reply) {
        if (fill) return "";
        int start = markupStart(reply, true, false);
        return start < 0 ? reply : reply.substring(0, start).trim();
    }

    // Split only a contiguous suffix. Never skip prose or a malformed member to salvage later calls.
    private static java.util.List<String> frames(String text, int start, boolean allowFinalCloseMissing) {
        java.util.List<String> frames = new java.util.ArrayList<>();
        while (start < text.length()) {
            boolean wrapped = text.startsWith("<tool_call>", start);
            if (!wrapped && !text.startsWith("<function=", start)) return null;
            int close = text.indexOf("</function>", start);
            if (close < 0) return null;
            int end = close + "</function>".length();
            if (wrapped) {
                while (end < text.length() && Character.isWhitespace(text.charAt(end))) end++;
                if (text.startsWith("</tool_call>", end)) end += "</tool_call>".length();
                else if (!allowFinalCloseMissing || end != text.length()) return null;
            }
            frames.add(text.substring(start, end));
            start = end;
            while (start < text.length() && Character.isWhitespace(text.charAt(start))) start++;
        }
        return frames;
    }

    /** Parses a complete group and keeps the call order used by the model. */
    JSONObject parseCalls(String reply, boolean stream) {
        reply = normalizeOpening(reply);
        // The second select-mode reply supplies values for one known function.
        if (fill) return parse(reply, stream);
        int start = markupStart(reply, false, true);
        if (start < 0) return null;
        // The single-call parser also understands JSON, keyword arguments and
        // dropped function tags. Never salvage one member of a damaged batch.
        if (reply.indexOf("<function=", start) < 0) {
            if (reply.indexOf("<tool_call>", start + 1) >= 0) return null;
            return parse(reply, stream);
        }
        java.util.List<String> blocks = frames(reply, start, true);
        // Native calls must be structurally complete. The template parser also accepts
        // informal answers, which cannot safely be used to recover a broken batch.
        if (blocks == null || blocks.isEmpty()) return null;
        if (blocks.size() == 1) return parse(reply, stream);
        if (!parallel || explained(reply, start, reply.substring(0, start).trim(), reply.substring(start))) return null;
        JSONArray calls = new JSONArray();
        try {
            for (String block : blocks) {
                JSONObject one = parse(block, false);
                if (one == null) return null;
                JSONObject call = one.getJSONArray("tool_calls").getJSONObject(0);
                if (stream) call.put("index", calls.length());
                calls.put(call);
            }
            String prefix = reply.substring(0, start).trim();
            return new JSONObject().put("role", "assistant").put("content", prefix.isEmpty() ? JSONObject.NULL : prefix)
                    .put("tool_calls", calls);
        } catch (JSONException invalid) {
            return null;
        }
    }

    static java.util.List<String> localFrames(String reply, AgentTools.Parsed parsed,
            McpSettings.Selected suite, JSONArray history, int limit) throws JSONException {
        if (parsed.calls.size() > limit) return null;
        String text = normalizeOpening(Thoughts.answerContent(reply).trim());
        ConnectTools parser = new ConnectTools(new JSONObject());
        int start = parser.markupStart(text, false, true);
        if (start < 0) return null;
        JSONArray pending = new JSONArray();
        for (int i = 0; i < history.length(); i++) pending.put(history.get(i));
        java.util.List<String> frames = frames(text, start, false);
        if (frames == null || frames.size() != parsed.calls.size()) return null;
        Boolean discovery = null;
        for (int i = 0; i < frames.size(); i++) {
            AgentTools.Call call = parsed.calls.get(i);
            McpSettings.Binding binding = McpSettings.resolveBinding(suite, call.name);
            if (binding == null || binding.operation == null) return null;
            if (ManagedProviders.manages(binding)) return null;
            boolean lookup = McpSettings.isDiscoveryTool(binding);
            if (discovery != null && discovery != lookup) return null;
            discovery = lookup;
            if (binding.coding && "set_working_directory".equals(binding.operation.getName())) return null;
            JSONObject args = localArguments(frames.get(i), call.name, binding.operation.getSchema());
            if (args == null || args.toString().length() > (binding.coding ? NewTermuxCoding.MAX_ARGS : 4096)
                    || McpToolChain.stopReason(pending, binding.callName, args, limit) != null) return null;
            McpToolChain.appendResult(pending, binding.callName, args, "", "");
        }
        return frames;
    }

    /** Local dispatch validates the original frame against the selected operation.
     * Display-parser guesses must never supply executable arguments. */
    static JSONObject localArguments(String reply, String name, String schema) throws JSONException {
        String text = normalizeOpening(Thoughts.answerContent(reply).trim());
        ConnectTools parser = new ConnectTools(new JSONObject());
        int start = parser.markupStart(text, false, true);
        if (start < 0) return null;
        java.util.List<String> blocks = frames(text, start, false);
        if (blocks == null || blocks.size() != 1) return null;
        parser.functions.put(name, new JSONObject().put("parameters", new JSONObject(schema)));
        JSONObject parsed = parser.parse(text, false);
        if (parsed == null) return null;
        return new JSONObject(parsed.getJSONArray("tool_calls").getJSONObject(0)
                .getJSONObject("function").getString("arguments"));
    }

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
        if (marked && (body.contains("</function>") || body.contains("</func>"))) return false;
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
        if ((m = FUNCTION.matcher(body)).lookingAt()
                || (m = FUNCTION_UNDERSCORE.matcher(body)).lookingAt()
                || opened && ((m = EQUALS.matcher(body)).lookingAt() || (m = FUNCTION_BARE.matcher(body)).lookingAt()
                || (m = NAMED_PARAMS.matcher(body)).lookingAt())) {
            name = m.group(1);
            String afterFn = body.substring(m.end());
            String afterTrim = afterFn.trim();
            if (afterTrim.startsWith("{")) {
                int brace = afterFn.indexOf('{');
                int end = objectEnd(afterFn, brace);
                if (end < 0) return null;
                JSONObject given = new JSONObject(afterFn.substring(brace, end));
                for (Iterator<String> keys = given.keys(); keys.hasNext();) {
                    String key = keys.next();
                    if (checked && !argument(name, key, given.get(key), args)) return null;
                }
                rest = afterFn.substring(end);
            } else {
                afterFn = afterFn.replaceFirst("^\\s*<\\s*\\r?\\n(?=\\s*<param(?:eter)?[=>])", "");
                afterTrim = afterFn.trim();
                boolean bareNamedParam = !PARAM.matcher(afterFn).lookingAt()
                        && (afterTrim.startsWith("<parameter>") || afterTrim.startsWith("<param>"));
                rest = parameters(bareNamedParam ? TAG_PARAM : PARAM, name, afterFn, args, checked);
                tags = true;
            }
        } else if ((m = FUNCTION_TAG_BODY.matcher(body)).lookingAt()) {
            name = m.group(1);
            rest = body.substring(m.end());
        } else if ((m = TAG.matcher(body)).lookingAt()) {
            name = m.group(1);
            rest = body.substring(m.end());
            rest = parameters(PARAM.matcher(rest).lookingAt() ? PARAM : TAG_PARAM, name, rest, args, checked);
            tags = true;
        } else if ((m = FENCED.matcher(body)).lookingAt()) {
            int end = objectEnd(body, m.end() - 1);
            if (end < 0) return null;
            JSONObject json = new JSONObject(body.substring(m.end() - 1, end));
            JSONObject callObj = unwrapJsonCall(json);
            if (callObj == null) return null;
            name = singleJsonName(callObj, "name", "function_name", "function", "tool", "tool_name", "tool_call");
            if (name == null) return null;
            int argKeys = countJsonArgKeys(callObj);
            if (argKeys > 1) return null;
            boolean hasArgs = argKeys == 1;
            if (!hasArgs) {
                for (Iterator<String> keys = callObj.keys(); keys.hasNext();) {
                    if (!JSON_META_KEYS.contains(keys.next())) return null;
                }
            } else {
                for (Iterator<String> keys = callObj.keys(); keys.hasNext();) {
                    String k = keys.next();
                    if (!JSON_META_KEYS.contains(k) && !"arguments".equals(k)
                            && !"parameters".equals(k) && !"params".equals(k)) return null;
                }
            }
            Object rawArgs = callObj.has("arguments") ? callObj.opt("arguments")
                    : (callObj.has("parameters") ? callObj.opt("parameters") : callObj.opt("params"));
            JSONObject given;
            if (rawArgs instanceof JSONObject) {
                given = (JSONObject) rawArgs;
            } else if (rawArgs instanceof String) {
                JSONTokener t = new JSONTokener((String) rawArgs);
                Object parsedArgs = t.nextValue();
                if (!(parsedArgs instanceof JSONObject) || t.nextClean() != 0) return null;
                given = (JSONObject) parsedArgs;
            } else if (rawArgs == null || rawArgs == JSONObject.NULL) {
                given = new JSONObject();
            } else {
                return null;
            }
            rest = body.substring(end);
            if (m.group(1) != null) rest = rest.replaceFirst("^\\s*```", "");
            for (Iterator<String> keys = given.keys(); keys.hasNext();) {
                String key = keys.next();
                if (checked && !argument(name, key, given.get(key), args)) return null;
            }
        } else if (opened && (m = NAMED_JSON.matcher(body)).lookingAt()) {
            name = m.group(1);
            int brace = m.end();
            int end = objectEnd(body, brace);
            if (end < 0) return null;
            JSONObject given = new JSONObject(body.substring(brace, end));
            for (Iterator<String> keys = given.keys(); keys.hasNext();) {
                String key = keys.next();
                if (checked && !argument(name, key, given.get(key), args)) return null;
            }
            rest = body.substring(end);
        } else if (opened && (m = PYTHON_CALL.matcher(body)).lookingAt()) {
            name = m.group(1);
            if (!functions.containsKey(name)) return null;
            rest = parseCallArgs(body, m.end() - 1, name, args, checked);
            if (rest == null) return null;
        } else if (opened && (m = PLAIN.matcher(body)).lookingAt()) {
            name = m.group(1) != null ? m.group(1) : m.group(2);
            rest = body.substring(m.end());
            String value = m.group(3) == null ? "" : m.group(3).trim();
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
            if ("parameter".equals(key) || "param".equals(key)) {
                String[] unwrapped = unwrapNamedParam(value);
                if (unwrapped != null) {
                    key = unwrapped[0];
                    value = unwrapped[1];
                }
            }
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
        // Without any known type the value stays as it was written: text in a tag, any value in JSON.
        Set<String> declared = types(props.optJSONObject(key), functions.get(name).optJSONObject("parameters"), new int[]{200});
        if (declared != null && value instanceof String && (!matches(declared, value)
                || "null".equals(value) && matches(declared, JSONObject.NULL))) {
            JSONTokener tokens = new JSONTokener((String) value);
            value = tokens.nextValue();
            if (tokens.nextClean() != 0) return false;
        }
        if (declared != null && !matches(declared, value)) return false;
        args.put(key, value);
        return true;
    }

    /**
     * The types a value may have, also where the schema says so only through a reference, its allowed values or branches
     * (an optional integer is often {@code anyOf} integer and null). Null when that can be any. {@code left} counts the
     * schemas still looked at, so that references in a circle end.
     */
    private static Set<String> types(JSONObject schema, JSONObject root, int[] left) {
        if (schema == null || --left[0] < 0) return null;
        Set<String> found = null;
        Object type = schema.opt("type");
        if (type != null) {
            found = new HashSet<>();
            JSONArray several = type instanceof JSONArray ? (JSONArray) type : new JSONArray().put(type);
            for (int i = 0; i < several.length(); i++) found.add(several.optString(i));
            if (found.contains("number")) found.add("integer");
            return found;
        }
        if (schema.has("$ref")) found = both(found, types(resolveRef(schema.optString("$ref"), root), root, left));
        if (schema.has("const")) found = both(found, new HashSet<>(kinds(schema.opt("const"))));
        JSONArray list = schema.optJSONArray("enum");
        if (list != null) {
            Set<String> any = new HashSet<>();
            for (int i = 0; i < list.length(); i++) any.addAll(kinds(list.opt(i)));
            found = both(found, any);
        }
        list = schema.optJSONArray("allOf");
        if (list != null) for (int i = 0; i < list.length(); i++) found = both(found, types(list.optJSONObject(i), root, left));
        for (String branches : new String[]{"anyOf", "oneOf"}) {
            list = schema.optJSONArray(branches);
            if (list == null) continue;
            Set<String> any = new HashSet<>();
            for (int i = 0; any != null && i < list.length(); i++) {
                Set<String> one = types(list.optJSONObject(i), root, left);
                if (one == null) any = null;
                else any.addAll(one);
            }
            found = both(found, any);
        }
        return found;
    }

    /** What both allow; null is no limit. */
    private static Set<String> both(Set<String> a, Set<String> b) {
        if (a == null || b == null) return a == null ? b : a;
        a.retainAll(b);
        return a;
    }

    private static List<String> kinds(Object value) {
        if (value instanceof String) return Arrays.asList("string");
        if (value instanceof Boolean) return Arrays.asList("boolean");
        if (value instanceof Number) return value instanceof Integer || value instanceof Long ? Arrays.asList("integer") : Arrays.asList("number", "integer");
        return Arrays.asList(value instanceof JSONObject ? "object" : value instanceof JSONArray ? "array" : "null");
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

    /** The end of the JSON array that starts at {@code from}, or -1. */
    private static int arrayEnd(String text, int from) {
        int depth = 0;
        boolean quoted = false;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '\\') i++;
                else if (c == '"') quoted = false;
            } else if (c == '"') quoted = true;
            else if (c == '[') depth++;
            else if (c == ']' && --depth == 0) return i + 1;
        }
        return -1;
    }

    /** The index just past the closing quote matching {@code text.charAt(from)}, or -1. */
    private static int quotedStringEnd(String text, int from, char quote) {
        for (int i = from + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                if (++i >= text.length()) return -1;
            } else if (c == quote) {
                return i + 1;
            }
        }
        return -1;
    }

    /** Decode a single-quoted Python-style string literal spanning {@code [from, end)}. */
    private static String parseSingleQuoted(String text, int from, int end) {
        StringBuilder sb = new StringBuilder(end - from);
        for (int i = from + 1; i < end - 1; i++) {
            char c = text.charAt(i);
            if (c != '\\') { sb.append(c); continue; }
            if (++i >= end - 1) return null;
            char esc = text.charAt(i);
            switch (esc) {
                case '\'': sb.append('\''); break;
                case '"': sb.append('"'); break;
                case '\\': sb.append('\\'); break;
                case 'n': sb.append('\n'); break;
                case 'r': sb.append('\r'); break;
                case 't': sb.append('\t'); break;
                case 'u':
                    if (i + 4 >= end - 1) return null;
                    try {
                        sb.append((char) Integer.parseInt(text.substring(i + 1, i + 5), 16));
                        i += 4;
                    } catch (NumberFormatException e) {
                        return null;
                    }
                    break;
                default: return null;
            }
        }
        return sb.toString();
    }

    private static final Pattern PY_NUMBER = Pattern.compile("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");

    /**
     * Parses strict keyword-only arguments from {@code openParen} ('(') through the matching ')'.
     * Returns the substring after ')', or null on any syntax or schema violation.
     */
    private String parseCallArgs(String body, int openParen, String name, JSONObject args, boolean checked)
            throws JSONException {
        int n = body.length();
        int i = openParen + 1;
        while (i < n && Character.isWhitespace(body.charAt(i))) i++;
        if (i < n && body.charAt(i) == ')') return body.substring(i + 1);
        while (i < n) {
            int keyStart = i;
            while (i < n && nameChar(body.charAt(i))) i++;
            if (i == keyStart) return null;
            String key = body.substring(keyStart, i);
            while (i < n && Character.isWhitespace(body.charAt(i))) i++;
            if (i >= n || body.charAt(i) != '=') return null;
            i++;
            while (i < n && Character.isWhitespace(body.charAt(i))) i++;
            if (i >= n) return null;
            Object val;
            char c = body.charAt(i);
            if (c == '{') {
                int end = objectEnd(body, i);
                if (end < 0) return null;
                val = new JSONObject(body.substring(i, end));
                i = end;
            } else if (c == '[') {
                int end = arrayEnd(body, i);
                if (end < 0) return null;
                val = new JSONArray(body.substring(i, end));
                i = end;
            } else if (c == '"') {
                int end = quotedStringEnd(body, i, '"');
                if (end < 0) return null;
                JSONTokener tok = new JSONTokener(body.substring(i, end));
                Object parsed = tok.nextValue();
                if (!(parsed instanceof String) || tok.nextClean() != 0) return null;
                val = parsed;
                i = end;
            } else if (c == '\'') {
                int end = quotedStringEnd(body, i, '\'');
                if (end < 0) return null;
                String parsed = parseSingleQuoted(body, i, end);
                if (parsed == null) return null;
                val = parsed;
                i = end;
            } else {
                int litStart = i;
                while (i < n) {
                    char lc = body.charAt(i);
                    if (Character.isLetterOrDigit(lc) || lc == '.' || lc == '_' || lc == '+' || lc == '-') i++;
                    else break;
                }
                if (i == litStart) return null;
                String lit = body.substring(litStart, i);
                if ("true".equals(lit) || "True".equals(lit)) val = Boolean.TRUE;
                else if ("false".equals(lit) || "False".equals(lit)) val = Boolean.FALSE;
                else if ("null".equals(lit) || "None".equals(lit)) val = JSONObject.NULL;
                else if (PY_NUMBER.matcher(lit).matches()) {
                    try {
                        // A numeric conditional would promote Long to Double before schema validation.
                        if (lit.indexOf('.') >= 0 || lit.indexOf('e') >= 0 || lit.indexOf('E') >= 0) {
                            double number = Double.parseDouble(lit);
                            if (!Double.isFinite(number)) return null;
                            val = number;
                        } else {
                            val = Long.valueOf(lit);
                        }
                    } catch (NumberFormatException e) {
                        return null;
                    }
                } else {
                    return null;
                }
            }
            if (checked && !argument(name, key, val, args)) return null;
            while (i < n && Character.isWhitespace(body.charAt(i))) i++;
            if (i >= n) return null;
            if (body.charAt(i) == ')') return body.substring(i + 1);
            if (body.charAt(i) == ',') {
                i++;
                while (i < n && Character.isWhitespace(body.charAt(i))) i++;
                if (i >= n || body.charAt(i) == ')') return null; // reject trailing comma
                continue;
            }
            return null;
        }
        return null;
    }

    /**
     * After a complete call only broken or repeated markup may follow: its closing tags, and the same call opened
     * again with nothing in it. Words, a parameter or another function's name may be a different call.
     */
    private static JSONObject unwrapJsonCall(JSONObject raw) {
        String listKey = raw.has("tool_calls") ? "tool_calls" : (raw.has("toolCalls") ? "toolCalls" : null);
        if (listKey != null) {
            JSONArray list = raw.optJSONArray(listKey);
            if (list == null || list.length() != 1) return null;
            JSONObject item = list.optJSONObject(0);
            if (item == null || raw.length() != 1) return null;
            return unwrapJsonCall(item);
        }
        if (raw.opt("tool_call") instanceof JSONObject) {
            return raw.length() == 1 ? unwrapJsonCall(raw.optJSONObject("tool_call")) : null;
        }
        if (raw.opt("function_call") instanceof JSONObject) {
            for (Iterator<String> keys = raw.keys(); keys.hasNext();) {
                String k = keys.next();
                if (!"function_call".equals(k) && !"type".equals(k) && !"id".equals(k)) return null;
            }
            return unwrapJsonCall(raw.optJSONObject("function_call"));
        }
        if (raw.opt("function") instanceof JSONObject) {
            for (Iterator<String> keys = raw.keys(); keys.hasNext();) {
                String k = keys.next();
                if (!"function".equals(k) && !"type".equals(k) && !"id".equals(k)) return null;
            }
            return raw.optJSONObject("function");
        }
        if (raw.opt("tool") instanceof JSONObject) {
            for (Iterator<String> keys = raw.keys(); keys.hasNext();) {
                String k = keys.next();
                if (!"tool".equals(k) && !"type".equals(k) && !"id".equals(k)) return null;
            }
            return raw.optJSONObject("tool");
        }
        return raw;
    }

    private static String singleJsonName(JSONObject raw, String... keys) {
        String found = null;
        for (String k : keys) {
            if (!raw.has(k)) continue;
            Object v = raw.opt(k);
            if (!(v instanceof String) || ((String) v).isEmpty()) return null;
            String s = (String) v;
            if (found != null && !found.equals(s)) return null;
            found = s;
        }
        return found;
    }

    private static int countJsonArgKeys(JSONObject raw) {
        return (raw.has("arguments") ? 1 : 0) + (raw.has("parameters") ? 1 : 0) + (raw.has("params") ? 1 : 0);
    }

    private static String[] unwrapNamedParam(String rawVal) {
        String s = rawVal.trim();
        if (!s.startsWith("<name>")) return null;
        int nameEnd = s.indexOf("</name>", 6);
        if (nameEnd < 0) return null;
        String innerName = s.substring(6, nameEnd).trim();
        if (innerName.isEmpty() || innerName.matches(".*\\s.*")) return null;
        int i = nameEnd + 7;
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        if (!s.startsWith("<value>", i)) return null;
        int valStart = i + 7;
        int valEnd = s.indexOf("</value>", valStart);
        if (valEnd < 0) return null;
        int afterVal = valEnd + 8;
        while (afterVal < s.length() && Character.isWhitespace(s.charAt(afterVal))) afterVal++;
        if (afterVal != s.length()) return null;
        return new String[]{innerName, s.substring(valStart, valEnd).replaceFirst("^\\r?\\n", "").replaceFirst("\\r?\\n\\z", "")};
    }

    private boolean leftover(String rest, String name) {
        Matcher m = LEFT.matcher(rest);
        int pos = 0;
        boolean closed = false;
        while (m.region(pos, rest.length()).lookingAt()) {
            String tag = m.group(2), opened = m.group(3);
            // Any other closing tag shows that the call stood in something (<pre>), or that a value was longer.
            if (tag != null && !tag.equals(name) && !tag.equals("function_" + name) && (!OWN.contains(tag)
                    || m.group(1).isEmpty() && functions.containsKey(tag))) return false;
            if (opened != null && !opened.equals(name)
                    && (!opened.matches("tool_call|function") || functions.containsKey(opened))) return false;
            if (tag != null && "/".equals(m.group(1))) closed = true;
            pos = m.end();
        }
        String half = rest.substring(pos).trim();
        if (half.isEmpty()) return true;
        if (half.length() == 1) return closed && "?".equals(half);
        for (String tag : OWN) if (("</" + tag + ">").startsWith(half)) return true;
        return ("</" + name + ">").startsWith(half) || "<tool_call>".startsWith(half) || ("<function=" + name + ">").startsWith(half);
    }

    private static boolean matches(Set<String> types, Object value) {
        for (String type : types) switch (type) {
            case "null": if (value == JSONObject.NULL) return true; break;
            case "string": if (value instanceof String) return true; break;
            case "boolean": if (value instanceof Boolean) return true; break;
            case "integer": if (value instanceof Integer || value instanceof Long) return true; break;
            case "number": if (value instanceof Number) return true; break;
            case "object": if (value instanceof JSONObject) return true; break;
            case "array": if (value instanceof JSONArray) return true; break;
            default: break;
        }
        return false;
    }
}
