package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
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
    final String forcedName;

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
        if ("none".equals(choice)) return;
        for (int i = 0; i < tools.length(); i++) {
            JSONObject fn = function(tools.getJSONObject(i));
            String name = fn.getString("name");
            if (forced != null && !forced.equals(name)) continue;
            if (fn.optBoolean("strict")) throw new IllegalArgumentException("Strict tool schemas are not supported.");
            if (functions.put(name, fn) != null) throw new IllegalArgumentException("Duplicate tool name.");
        }
        if (required && !enabled()) throw new IllegalArgumentException("tool_choice requires a matching tool.");
    }

    private static JSONObject function(JSONObject tool) throws JSONException {
        JSONObject fn = tool.getJSONObject("function");
        if (!"function".equals(tool.getString("type")) || !(fn.opt("name") instanceof String)
                || !fn.getString("name").matches(NAME))
            throw new IllegalArgumentException("Expected a named function tool.");
        return fn;
    }

    boolean enabled() { return !functions.isEmpty(); }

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

    // The JNI entry point accepts messages only. Supply tool definitions using a concrete XML
    // example and compact deterministic schema lines (for prefix-cache stability across turns).
    JSONArray prepare(JSONArray messages, int budget) throws JSONException {
        if (!enabled()) return ChatContext.fit(messages, budget);
        String prompt = buildToolInstructions();
        JSONObject first = messages.getJSONObject(0);
        if ("system".equals(first.getString("role"))) {
            String existing = first.getString("content");
            first.put("content", existing.isEmpty() ? prompt : existing + "\n\n" + prompt);
        } else {
            JSONArray withSystem = new JSONArray().put(new JSONObject().put("role", "system").put("content", prompt));
            for (int i = 0; i < messages.length(); i++) withSystem.put(messages.get(i));
            messages = withSystem;
        }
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

    private String buildToolInstructions() {
        String directive;
        if (forcedName != null) {
            directive = "You MUST call only the " + forcedName + " tool. Reply only with that tool call.";
        } else if (required) {
            directive = "You MUST call at least one tool below. Reply only with tool call(s).";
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
        boolean compact = functions.size() > 12;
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
            out.append('\n').append(compact ? formatCompact(fn) : formatDetailed(fn));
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
        JSONObject props = schema == null ? null : schema.optJSONObject("properties");
        StringBuilder sig = new StringBuilder(name).append('(');
        if (props != null && props.length() > 0) {
            Set<String> req = requiredSet(schema);
            List<String> names = sortedParamNames(props, req);
            for (int i = 0; i < names.size(); i++) {
                if (i > 0) sig.append(", ");
                String k = names.get(i);
                JSONObject ps = props.optJSONObject(k);
                sig.append(k).append(':').append(compactType(ps, 0));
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
        JSONObject props = schema == null ? null : schema.optJSONObject("properties");
        if (props == null || props.length() == 0) return header + " (no parameters)";
        Set<String> req = requiredSet(schema);
        List<String> names = sortedParamNames(props, req);
        StringBuilder out = new StringBuilder(header);
        for (String k : names) {
            JSONObject ps = props.optJSONObject(k);
            out.append("\n  - ").append(k).append(": ").append(compactType(ps, 0))
                    .append(req.contains(k) ? " (required)" : " (optional)");
            String pd = ps == null ? "" : ps.optString("description", "").trim();
            if (!pd.isEmpty()) out.append(" — ").append(pd);
        }
        return out.toString();
    }

    private static String compactType(JSONObject schema, int depth) {
        if (schema == null) return "any";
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
                JSONObject items = depth < 2 ? schema.optJSONObject("items") : null;
                return items != null ? "array<" + compactType(items, depth + 1) + ">" : "array";
            }
            if ("object".equals(t)) {
                JSONObject props = depth < 2 ? schema.optJSONObject("properties") : null;
                if (props != null && props.length() > 0) {
                    List<String> keys = new ArrayList<>();
                    JSONArray names = props.names();
                    if (names != null) for (int i = 0; i < names.length(); i++) keys.add(names.optString(i));
                    Collections.sort(keys);
                    StringBuilder b = new StringBuilder("object{");
                    for (int i = 0; i < keys.size(); i++) {
                        if (i > 0) b.append(", ");
                        String k = keys.get(i);
                        b.append(k).append(':').append(compactType(props.optJSONObject(k), depth + 1));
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
                if (br == null) continue;
                String lbl = compactType(br, depth + 1);
                if (seen.add(lbl)) {
                    if (b.length() > 0) b.append('|');
                    b.append(lbl);
                }
            }
            if (b.length() > 0) return b.toString();
        }
        return "any";
    }

    // TensorFold can strip the special tool_call tokens. Accept a sentence before a single
    // complete function, but never extract one from a code fence or a sequence of calls.
    private static final Pattern MARKUP = Pattern.compile("<tool_call>|<function=");
    private static final Pattern BLOCK = Pattern.compile(
            "<function=(" + NAME + ")>(.*?)</function>", Pattern.DOTALL);
    private static final Pattern PARAM = Pattern.compile(
            "\\s*<parameter=(" + NAME + ")>(.*?)</parameter>", Pattern.DOTALL);

    // A call can start only outside inline code and fences. Inline code must close on its line,
    // otherwise its backtick is ordinary text. Everything after an unclosed fence stays text.
    private static int markupStart(String text, boolean truncated, boolean closers) {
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
            }
            i++;
        }
        return -1;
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

    static boolean hasMarkup(String reply) { return markupStart(reply, false, false) >= 0; }

    /**
     * Returns true once reply contains a complete valid tool call (outside code fences and inline code)
     * closed by {@code </tool_call>} or {@code </function>}, so generation can stop immediately instead
     * of emitting trailing prose or hallucinated {@code <tool_result>} blocks.
     */
    boolean shouldStopEarly(String reply) {
        if (reply == null || reply.isEmpty()) return false;
        int start = markupStart(reply, false, true);
        if (start < 0) return false;
        int closeEnd = reply.indexOf("</tool_call>", start);
        if (closeEnd >= 0) {
            return parse(reply.substring(0, closeEnd + "</tool_call>".length()), false) != null;
        }
        int fnClose = reply.indexOf("</function>", start);
        if (fnClose >= 0) {
            return parse(reply.substring(0, fnClose + "</function>".length()), false) != null;
        }
        return false;
    }

    static String truncatedContent(String reply) {
        int start = markupStart(reply, true, false);
        return start < 0 ? reply : reply.substring(0, start).trim();
    }

    /** Build the assistant message or SSE delta, keeping any introduction outside the call. */
    JSONObject parse(String reply, boolean stream) {
        int start = markupStart(reply, false, true);
        if (start < 0) return null;
        String prefix = reply.substring(0, start).trim();
        String body = reply.substring(start).trim();
        if (body.startsWith("<tool_call>")) {
            // Qwen can stop immediately after </function>. Only the outer closing tag
            // is optional. The entire remainder must still match one complete function.
            body = body.substring("<tool_call>".length()).trim();
            if (body.endsWith("</tool_call>"))
                body = body.substring(0, body.length() - "</tool_call>".length()).trim();
        }
        Matcher block = BLOCK.matcher(body);
        if (!block.matches() || MARKUP.matcher(block.group(2)).find()) return null;
        String name = block.group(1);
        JSONObject fn = functions.get(name);
        if (fn == null) return null;
        try {
            JSONObject schema = fn.optJSONObject("parameters");
            JSONObject props = schema == null ? null : schema.optJSONObject("properties");
            JSONObject args = new JSONObject();
            String contents = block.group(2).trim();
            Matcher param = PARAM.matcher(contents);
            int pos = 0;
            while (pos < contents.length()) {
                if (!param.region(pos, contents.length()).lookingAt()) return null;
                String key = param.group(1), value = param.group(2);
                // Only the template's framing newlines are disposable, including CRLF.
                value = value.replaceFirst("^\\r?\\n", "").replaceFirst("\\r?\\n\\z", "");
                if (args.has(key) || props == null || !props.has(key) || value.contains("<parameter=")
                        || value.contains("</function>") || value.contains("</tool_call>")) return null;
                Object declared = props.getJSONObject(key).opt("type");
                if (declared == null) declared = "string";
                Object arg = value;
                if (!matches(declared, value) || ("null".equals(value) && matches(declared, JSONObject.NULL))) {
                    JSONTokener tokens = new JSONTokener(value);
                    arg = tokens.nextValue();
                    if (tokens.nextClean() != 0 || !matches(declared, arg)) return null;
                }
                args.put(key, arg);
                pos = param.end();
            }
            JSONArray needed = schema == null ? null : schema.optJSONArray("required");
            if (needed != null) for (int i = 0; i < needed.length(); i++)
                if (!args.has(needed.getString(i))) return null;
            JSONObject result = new JSONObject().put("name", name).put("arguments", args.toString());
            JSONObject call = new JSONObject().put("type", "function")
                    .put("id", "call_" + UUID.randomUUID().toString().replace("-", "")).put("function", result);
            if (stream) call.put("index", 0);
            return new JSONObject().put("role", "assistant").put("content", prefix.isEmpty() ? JSONObject.NULL : prefix)
                    .put("tool_calls", new JSONArray().put(call));
        } catch (JSONException e) {
            return null;
        }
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
