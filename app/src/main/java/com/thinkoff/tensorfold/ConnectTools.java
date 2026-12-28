package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.LinkedHashMap;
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
        if (!body.isNull("parallel_tool_calls") && !(body.opt("parallel_tool_calls") instanceof Boolean))
            throw new IllegalArgumentException("parallel_tool_calls must be a boolean.");
        parallel = forced == null && body.optBoolean("parallel_tool_calls", true);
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

    // The engine can strip the outer tool_call tokens.
    private static final Pattern MARKUP = Pattern.compile("<tool_call>|<function=");
    private static final Pattern BLOCK = Pattern.compile(
            "<function=([a-zA-Z0-9_.-]{1,256})>(.*?)</function>", Pattern.DOTALL);
    private static final Pattern PARAM = Pattern.compile(
            "\\s*<parameter=(" + "[a-zA-Z0-9_.-]{1,256})>(.*?)</parameter>", Pattern.DOTALL);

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

    // With thinking off Qwen can echo the opening delimiter before the first function.
    // Only collapse an empty run at the very start. Leave examples, arguments and closes intact.
    private static final Pattern ECHOED_OPEN = Pattern.compile(
            "\\A\\s*(?:<tool_call>\\s*){2,}(?=<function=)");

    static String normalizeOpening(String answer) {
        return ECHOED_OPEN.matcher(answer).replaceFirst("<tool_call>");
    }

    static boolean hasMarkup(String reply) { return markupStart(reply, false, false) >= 0; }

    static String truncatedContent(String reply) {
        int start = markupStart(reply, true, false);
        return start < 0 ? reply : reply.substring(0, start).trim();
    }

    /** Validate the entire discovery batch before allowing the first lookup. */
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
        int start = markupStart(reply, false, true);
        if (start < 0) return null;
        java.util.List<String> blocks = frames(reply, start, true);
        if (blocks == null || blocks.isEmpty() || (!parallel && blocks.size() > 1)) return null;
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
        int start = markupStart(text, false, true);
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
        if (text.contains("<tool_call>") && !text.endsWith("</tool_call>")) return null;
        ConnectTools parser = new ConnectTools(new JSONObject());
        parser.functions.put(name, new JSONObject().put("parameters", new JSONObject(schema)));
        JSONObject parsed = parser.parse(text, false);
        if (parsed == null) return null;
        return new JSONObject(parsed.getJSONArray("tool_calls").getJSONObject(0)
                .getJSONObject("function").getString("arguments"));
    }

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
