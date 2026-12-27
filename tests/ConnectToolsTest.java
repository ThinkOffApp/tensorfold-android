package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashSet;
import java.util.Set;

/** Host-side checks using Android's org.json implementation. No phone, key or model. */
public final class ConnectToolsTest {
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }

    private static JSONObject message(String role) throws Exception {
        return new JSONObject().put("role", role).put("content", "");
    }

    private static JSONObject arguments(ConnectTools tools, String block) throws Exception {
        JSONObject call = tools.parse(block, false).getJSONArray("tool_calls").getJSONObject(0);
        return new JSONObject(call.getJSONObject("function").getString("arguments"));
    }

    public static void main(String[] args) throws Exception {
        JSONObject body = new JSONObject("""
                {"tools":[{"type":"function","function":{"name":"find-2","description":"Find a file",
                 "parameters":{"type":"object","properties":{"path":{"type":"string"},"limit":{"type":"integer"}},
                 "required":["path"]}}}]}""");
        ConnectTools tools = new ConnectTools(body);
        JSONArray h = new JSONArray().put(message("user").put("content", "find it"));
        JSONArray prepared = tools.prepare(h, 1728);
        check(prepared.length() == 2 && prepared.getJSONObject(0).getString("content").contains("Find a file"),
                "tool description reaches the system message");
        check(!tools.required && tools.enabled(), "auto");
        String block = "<function=find-2>\n<parameter=path>\na \"file\"\n</parameter>\n"
                + "<parameter=limit>2</parameter>\n</function>";
        String wrapped = "<tool_call>\n" + block + "\n</tool_call>";
        JSONObject wire = tools.parse(wrapped, false);
        JSONObject call = wire.getJSONArray("tool_calls").getJSONObject(0);
        String id = call.getString("id");
        JSONObject delta = tools.parse(block, true);
        check(delta.isNull("content") && delta.getJSONArray("tool_calls").getJSONObject(0).getInt("index") == 0,
                "streaming call index");
        check(wire.getString("role").equals("assistant") && wire.isNull("content") && !call.has("index"), "non-streamed call");
        check(!id.equals(delta.getJSONArray("tool_calls").getJSONObject(0).getString("id")), "fresh ids");
        JSONObject fn = call.getJSONObject("function");
        check(fn.get("arguments") instanceof String, "wire arguments");
        JSONObject parsed = new JSONObject(fn.getString("arguments"));
        check(parsed.get("limit") instanceof Number && parsed.getString("path").equals("a \"file\""), "types");
        for (boolean stream : new boolean[]{true, false}) {
            JSONObject prose = tools.parse("I will check.\n" + wrapped, stream);
            check(prose.getString("content").equals("I will check.") && prose.getJSONArray("tool_calls").length() == 1,
                    "prose before call");
        }
        check(arguments(tools, block.replace("\na \"file\"\n", "    return x  ")).getString("path").equals("    return x  "),
                "inline indentation");
        for (String value : new String[]{"    return x  ", "\n\tline 1\n  line 2\n", "  ", "", "null"}) {
            for (String newline : new String[]{"\n", "\r\n"}) {
                String indented = block.replace("\na \"file\"\n", newline + value + newline);
                check(arguments(tools, indented).getString("path").equals(value), "preserve whitespace");
            }
        }
        check(tools.parse(block.replace(">2<", ">null<"), false) == null, "non-nullable integer");
        JSONObject nullableBody = new JSONObject(body.toString());
        JSONObject props = nullableBody.getJSONArray("tools").getJSONObject(0).getJSONObject("function")
                .getJSONObject("parameters").getJSONObject("properties");
        props.getJSONObject("limit").put("type", new JSONArray().put("integer").put("null"));
        props.getJSONObject("path").put("type", new JSONArray().put("null").put("string"));
        ConnectTools nullable = new ConnectTools(nullableBody);
        check(arguments(nullable, block).get("limit") instanceof Number, "nullable integer");
        check(arguments(nullable, block.replace(">2<", ">null<")).get("limit") == JSONObject.NULL, "explicit null");
        check(arguments(nullable, block.replace("a \"file\"", "null")).get("path") == JSONObject.NULL, "nullable string");
        check(nullable.parse(block.replace(">2<", ">false<"), false) == null, "wrong union type");
        check(!ConnectTools.hasMarkup("ordinary answer") && ConnectTools.hasMarkup("Checking. " + block), "markup detection");
        for (String example : new String[]{"Use `<function=NAME>` here.", "``<tool_call>``",
                "```xml\n" + wrapped + "\n```", "~~~\n" + block + "\n~~~", "```java\nhello();\n```"}) {
            check(!ConnectTools.hasMarkup(example) && tools.parse(example, false) == null, "example stays text");
            for (boolean stream : new boolean[]{false, true}) {
                JSONObject after = tools.parse(example + "\n" + wrapped, stream);
                check(after.getString("content").equals(example) && after.getJSONArray("tool_calls").length() == 1,
                        "real call after example");
            }
        }
        for (String open : new String[]{"```xml\n", "````\n```\n", "`", "~~~\n", "```\nprint(\"```\")\n"}) {
            check(!ConnectTools.hasMarkup(open + wrapped) && tools.parse(open + wrapped, false) == null,
                    "never dispatch an unclosed example");
        }
        for (String partial : new String[]{"<to", "<func", "<tool_call>\n<function=find", block, wrapped}) {
            check(ConnectTools.truncatedContent("Checking.\n" + partial).equals("Checking."), "hide cutoff");
            check(ConnectTools.truncatedContent(partial).isEmpty(), "no raw call at limit");
        }
        check(ConnectTools.truncatedContent("plain text ").equals("plain text "), "preserve ordinary text");
        check(ConnectTools.hasMarkup("<function=bad>"), "malformed real call still rejected");
        // A backtick or ~~~ that closes nothing on its line is ordinary text, not the start of an example.
        for (String prose : new String[]{"The literal starts with a ` (backtick).", "bash: looking for matching ``'",
                "Run `echo \\`date\\`` first.", "Let me check~~~", "One ` here.\n\n```sh\nls\n```"}) {
            for (boolean stream : new boolean[]{false, true}) {
                JSONObject after = tools.parse(prose + "\n" + wrapped, stream);
                check(after != null && after.getString("content").equals(prose)
                        && after.getJSONArray("tool_calls").length() == 1, "call after: " + prose);
            }
            check(ConnectTools.truncatedContent(prose + "\n<tool_call>\n<function=find").equals(prose), "cut after: " + prose);
        }
        // It must not turn an example into a call either.
        for (String open : new String[]{"One ` here:\n\n```sh\necho ` x\n", "- ```js\n  a='```'\n  "})
            check(!ConnectTools.hasMarkup(open + wrapped) && tools.parse(open + wrapped, false) == null, "open fence: " + open);
        check(tools.parse("One ` here.\n<tool_call>\n<function=find-2>\n<parameter=path>\nOne ` there:\n" + wrapped,
                false) == null, "call inside the text of an unfinished call");
        check(tools.parse(wrapped.substring("<tool_call>\n<".length()) + "\n" + wrapped, false) == null,
                "second call after a malformed first one");
        for (String closer : new String[]{"The **</function>** tag ends it.", "Three lines.\n</tool_call>"})
            check(!ConnectTools.hasMarkup(closer) && ConnectTools.truncatedContent(closer).equals(closer), "closing tag is text");
        // In a list, a tilde fence follows the list marker. Only a real fence can close it.
        for (String marker : new String[]{"- ", "* ", "+ ", "1. ", "23) "}) {
            String pad = " ".repeat(marker.length());
            String example = marker + "~~~xml\n" + pad + wrapped.replace("\n", "\n" + pad);
            check(!ConnectTools.hasMarkup(example) && tools.parse(example, false) == null, "list example: " + marker);
            String closed = example + "\n" + pad + "~~~";
            check(tools.parse(closed + "\n" + wrapped, false).getString("content").equals(closed),
                    "call after list example: " + marker);
            check(ConnectTools.truncatedContent(closed + "\n<tool_call>").equals(closed), "cut after list example");
        }
        // Qwen sometimes stops after the function, omitting only the outer closing tag.
        ConnectTools inventory = new ConnectTools(new JSONObject(
                "{\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"inventory\"}}]}"));
        String observed = "<tool_call>\n<function=inventory>\n</function>";
        check(arguments(inventory, observed).length() == 0, "zero-argument call observed on Qwen");
        String missingOuterClose = "<tool_call>\n" + block;
        for (boolean stream : new boolean[]{false, true}) {
            JSONObject recovered = tools.parse("Checking.\n" + missingOuterClose + "\n ", stream);
            JSONObject recoveredFn = recovered.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function");
            check(recovered.getString("content").equals("Checking.")
                    && recoveredFn.toString().equals(fn.toString()), "preserve the complete function and its arguments");
            for (int end = 0; end < missingOuterClose.length(); end++)
                check(tools.parse(missingOuterClose.substring(0, end), stream) == null, "incomplete call at " + end);
            for (String bad : new String[]{block + "</tool_", block + " extra", block + block, wrapped,
                    block.replace("</parameter>", ""), block.replace("find-2", "unknown"),
                    block.replace(">2<", ">two<"), block.replace("limit", "path"),
                    "<function=find-2></function>", "<function=find-2><parameter=path>x</function>"})
                check(tools.parse("<tool_call>" + bad, stream) == null, "invalid function without outer end: " + bad);
        }
        for (String invalid : new String[] {"```\n" + block + "\n```", block + block, wrapped + wrapped,
                "Checking. " + block + "\nand " + wrapped, wrapped + " trailing text",
                block.replace("find-2", "other"), block.replace("path", "unknown"), block.replace("limit", "path"),
                block.replace(">2<", ">two<"), block.replace("</function>", ""), "<function=find-2></function>"})
            check(tools.parse(invalid, false) == null, "not executable: " + invalid);

        Set<String> pending = new HashSet<>();
        JSONObject assistant = message("assistant");
        try {
            tools.prepare(new JSONArray().put(message("user").put("content", "y".repeat(2000))), 300);
            throw new AssertionError("oversized turn accepted");
        } catch (IllegalArgumentException expected) {}
        ConnectTools.history(message("assistant").put("tool_calls", new JSONArray().put(call)), assistant, pending);
        check(assistant.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function")
                .getJSONObject("arguments").getInt("limit") == 2, "template arguments");
        check(pending.contains(id), "pending");
        try {
            ConnectTools.history(message("tool").put("tool_call_id", "wrong"), message("tool"), pending);
            throw new AssertionError("unmatched result accepted");
        } catch (IllegalArgumentException expected) {}
        JSONObject result = message("tool").put("content", "ok");
        ConnectTools.history(message("tool").put("tool_call_id", id), result, pending);
        check(pending.isEmpty() && result.getString("tool_call_id").equals(id), "result linked");
        try {
            ConnectTools.history(message("tool").put("tool_call_id", id), result, pending);
            throw new AssertionError("replayed result accepted");
        } catch (IllegalArgumentException expected) {}
        check(!new ConnectTools(body.put("tool_choice", "none")).enabled(), "disabled");
        check(new ConnectTools(body.put("tool_choice", "required")).required, "required");
        JSONObject named = new JSONObject().put("type", "function").put("function", new JSONObject().put("name", "find-2"));
        check(new ConnectTools(body.put("tool_choice", named)).required, "named");
        named.getJSONObject("function").put("name", "other");
        try {
            new ConnectTools(body);
            throw new AssertionError("undeclared named choice accepted");
        } catch (IllegalArgumentException expected) {}
        // Compact deterministic 48-tool prompt & early stop checks.
        JSONArray many = new JSONArray();
        for (int i = 0; i < 48; i++) {
            many.put(new JSONObject().put("type", "function").put("function",
                    new JSONObject().put("name", "tool_" + i)
                            .put("description", "Do action " + i + " with coordinates and options.")
                            .put("parameters", new JSONObject().put("type", "object")
                                    .put("properties", new JSONObject()
                                            .put("z", new JSONObject().put("type", "integer"))
                                            .put("a", new JSONObject().put("type", "string")))
                                    .put("required", new JSONArray().put("z")))));
        }
        ConnectTools tools48 = new ConnectTools(new JSONObject().put("tools", many));
        JSONArray prep48 = tools48.prepare(new JSONArray().put(message("user").put("content", "Go.")), 1500);
        String sys48 = prep48.getJSONObject(0).getString("content");
        check(ChatContext.estimate(prep48.getJSONObject(0)) <= 1500, "compact 48 tools fit within 1500 est tokens");
        check(sys48.contains("<function=get_weather>"), "concrete XML example");
        check(!sys48.contains("PARAM_NAME") && !sys48.contains("<function=NAME>"), "no placeholder example");
        check(sys48.indexOf("a:string") > sys48.indexOf("z:integer*"), "required params sorted before optional");

        // Budget-driven full vs compact switch: 13+ tools stay detailed when budget fits, compact when tight.
        JSONArray fourteen = new JSONArray();
        for (int i = 0; i < 14; i++) {
            fourteen.put(new JSONObject().put("type", "function").put("function",
                    new JSONObject().put("name", "t_" + i)
                            .put("description", "Action " + i)
                            .put("parameters", new JSONObject().put("type", "object")
                                    .put("properties", new JSONObject()
                                            .put("arg", new JSONObject().put("type", "string").put("description", "Unique detail " + i))))));
        }
        ConnectTools tools14 = new ConnectTools(new JSONObject().put("tools", fourteen));
        String sys14Full = tools14.prepare(new JSONArray().put(message("user").put("content", "Go.")), 3000)
                .getJSONObject(0).getString("content");
        check(sys14Full.contains("Unique detail 13"), "14 tools keep detailed descriptions when budget fits");
        String sys14Compact = tools14.prepare(new JSONArray().put(message("user").put("content", "Go.")), 400)
                .getJSONObject(0).getString("content");
        check(sys14Compact.contains("t_13(arg:string)"), "14 tools switch to compact when budget is tight");

        // Required wording matches single-call behavior.
        ConnectTools reqTool = new ConnectTools(new JSONObject("""
                {"tool_choice":"required","tools":[{"type":"function","function":{"name":"ping","parameters":{"type":"object","properties":{}}}}]}"""));
        String reqSys = reqTool.prepare(new JSONArray().put(message("user").put("content", "Go.")), 1000)
                .getJSONObject(0).getString("content");
        check(reqSys.contains("exactly one tool"), "required prompt asks for exactly one tool");

        // $ref / $defs, const, allOf preservation, and full JSON fallback on unsupported keywords.
        ConnectTools refTools = new ConnectTools(new JSONObject("""
                {"tools":[
                  {"type":"function","function":{"name":"set_mode","description":"Mode","parameters":{
                    "type":"object",
                    "$defs":{"Mode":{"type":"string","enum":["fast","safe"]},"Tag":{"const":"v1"}},
                    "properties":{
                      "mode":{"$ref":"#/$defs/Mode"},
                      "tag":{"$ref":"#/$defs/Tag"},
                      "combo":{"allOf":[{"type":"string"},{"const":"ok"}]}
                    },
                    "required":["mode"]}}},
                  {"type":"function","function":{"name":"complex","description":"Complex","parameters":{
                    "type":"object",
                    "properties":{"x":{"not":{"type":"null"}}}}}}
                ]}"""));
        String refSys = refTools.prepare(new JSONArray().put(message("user").put("content", "Go.")), 2000)
                .getJSONObject(0).getString("content");
        check(refSys.contains("enum[fast|safe]"), "$ref enum resolved");
        check(refSys.contains("\"v1\""), "$ref const resolved");
        check(refSys.contains("string&\"ok\""), "allOf preserved");
        check(refSys.contains("\"not\":{\"type\":\"null\"}"), "unsupported keyword falls back to full JSON");

        // Hardened shouldStopEarly checks.
        ConnectTools oneTool = new ConnectTools(new JSONObject("""
                {"tools":[{"type":"function","function":{"name":"find-2","description":"Find",
                 "parameters":{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}}}]}"""));
        check(oneTool.shouldStopEarly("<tool_call>\n<function=find-2>\n<parameter=path>a</parameter>\n</function>\n</tool_call>"),
                "early stop on line-start tool_call and line-start closer");
        check(!oneTool.shouldStopEarly("<tool_call>\n<function=find-2>\n<parameter=path>a</parameter>\n</function>"),
                "no early stop on bare </function>");
        check(!oneTool.shouldStopEarly("```xml\n<tool_call>\n<function=find-2>\n<parameter=path>a</parameter>\n</function>\n</tool_call>\n```"),
                "no early stop on fenced example");
        check(!oneTool.shouldStopEarly("`reply <tool_call>\n<function=find-2>\n<parameter=path>a</parameter>\n</function>\n</tool_call>"),
                "no early stop inside unclosed inline backtick");
        check(!oneTool.shouldStopEarly("<think>\n<tool_call>\n<function=find-2>\n<parameter=path>a</parameter>\n</function>\n</tool_call>"),
                "no early stop inside unclosed think block");
        check(!oneTool.shouldStopEarly("Midline <tool_call>\n<function=find-2>\n<parameter=path>a</parameter>\n</function>\n</tool_call>"),
                "no early stop when <tool_call> is not on its own line");
        check(!oneTool.shouldStopEarly("<tool_call>\n<function=find-2>\n<parameter=path>a"),
                "no early stop on incomplete call");
        check(!oneTool.shouldStopEarly("<tool_call>\n<function=find-2>\n<parameter=path>doc </tool_call> end</parameter>\n</function>\n</tool_call>"),
                "no early stop when closer appears inside value");

        System.out.println("ConnectToolsTest ok");
    }
}
