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
    // example and deterministic parameter ordering; switch to the compact form only when the
    // detailed form would exceed the prompt budget for the system message plus latest turn.
    JSONArray prepare(JSONArray messages, int budget) throws JSONException {
        if (!enabled()) return ChatContext.fit(messages, budget);
        JSONObject first = messages.getJSONObject(0);
        boolean hasSystem = "system".equals(first.getString("role"));
        String existingSystem = hasSystem ? first.getString("content") : null;
        String detailedPrompt = buildToolInstructions(false);
        JSONArray detailedMessages = withSystemPrompt(messages, hasSystem, existingSystem, detailedPrompt);
        JSONArray sent = ChatContext.fit(detailedMessages, budget);
        if (exceedsBudget(sent, budget)) {
            String compactPrompt = buildToolInstructions(true);
            JSONArray compactMessages = withSystemPrompt(messages, hasSystem, existingSystem, compactPrompt);
            sent = ChatContext.fit(compactMessages, budget);
            if (exceedsBudget(sent, budget)) throw new IllegalArgumentException(
                    "System prompt, tools and latest turn exceed the prompt budget. Send fewer tools or shorter results.");
        }
        return sent;
    }

    private static JSONArray withSystemPrompt(
            JSONArray messages, boolean hasSystem, String existingSystem, String prompt) throws JSONException {
        String combined = hasSystem
                ? (existingSystem.isEmpty() ? prompt : existingSystem + "\n\n" + prompt)
                : prompt;
        JSONArray out = new JSONArray().put(new JSONObject().put("role", "system").put("content", combined));
        for (int i = hasSystem ? 1 : 0; i < messages.length(); i++) {
            out.put(messages.getJSONObject(i));
        }
        return out;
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
        if (hasUnsupportedRootKeyword(schema)) return null;
        JSONObject props = schema == null ? null : schema.optJSONObject("properties");
        if (props == null || props.length() == 0) return header + " (no parameters)";
        Set<String> req = requiredSet(schema);
        List<String> names = sortedParamNames(props, req);
        StringBuilder out = new StringBuilder(header);
        for (String k : names) {
            JSONObject ps = props.optJSONObject(k);
            String t = compactType(ps, schema, 0);
            if (t == null) return null;
            out.append("\n  - ").append(k).append(": ").append(t)
                    .append(req.contains(k) ? " (required)" : " (optional)");
            String pd = ps == null ? "" : ps.optString("description", "").trim();
            if (!pd.isEmpty()) out.append(" — ").append(pd);
        }
        return out.toString();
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

    /** Returns null when the schema cannot be expressed losslessly in compact form. */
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
            return v instanceof String ? "\"" + v + "\"" : String.valueOf(v);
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
     * Returns true only when reply contains a complete valid tool call enclosed in line-start
     * {@code <tool_call>} and line-start {@code </tool_call>} tags outside thinking blocks,
     * fenced code blocks, and inline code spans (including unclosed ones). Never stops on bare
     * {@code </function>}, which can appear inside an argument value.
     */
    boolean shouldStopEarly(String reply) {
        if (reply == null || reply.isEmpty()) return false;
        int n = reply.length();
        int i = 0;
        while (i < n) {
            // Skip reasoning spans; unclosed reasoning means never stop early.
            if (reply.startsWith("<thinking>", i) || reply.startsWith("<think>", i)) {
                String open = reply.startsWith("<thinking>", i) ? "<thinking>" : "<think>";
                String close = open.equals("<thinking>") ? "</thinking>" : "</think>";
                int end = reply.indexOf(close, i + open.length());
                if (end < 0) return false;
                i = end + close.length();
                continue;
            }
            char c = reply.charAt(i);
            // Skip fenced code blocks and inline code spans; any unclosed backtick span suppresses early stop.
            if (c == '`' || c == '~') {
                int end = i + 1;
                while (end < n && reply.charAt(end) == c) end++;
                int run = end - i;
                boolean fence = run >= 3 && (c == '`' || lineStart(reply, i) || afterListMarker(reply, i));
                if (fence) {
                    int close = close(reply, end, n, c, run, true);
                    if (close < 0) return false;
                    i = close;
                    continue;
                }
                if (c == '`') {
                    int close = close(reply, end, n, c, run, false);
                    if (close < 0) return false;
                    i = close;
                    continue;
                }
                i = end;
                continue;
            }
            if (c == '<' && reply.startsWith("<tool_call>", i) && lineStart(reply, i)) {
                int searchFrom = i + "<tool_call>".length();
                int closeIdx = reply.indexOf("</tool_call>", searchFrom);
                while (closeIdx >= 0) {
                    int closeEnd = closeIdx + "</tool_call>".length();
                    if (isOwnLine(reply, closeIdx) && lineEnd(reply, closeEnd)) {
                        if (parse(reply.substring(0, closeEnd), false) != null) return true;
                    }
                    closeIdx = reply.indexOf("</tool_call>", closeEnd);
                }
                return false;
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
