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

    /** The one call in {@code reply}, as "name {arguments}", or null. */
    private static String called(ConnectTools tools, String reply) throws Exception {
        String seen = null;
        for (boolean stream : new boolean[]{false, true}) {
            JSONObject message = tools.parse(reply, stream);
            if (message == null) return null;
            check(message.getJSONArray("tool_calls").length() == 1, "one call: " + reply);
            JSONObject fn = message.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function");
            seen = fn.getString("name") + " " + fn.getString("arguments");
        }
        return seen;
    }

    /** The forms Qwen4 writes instead of the one it is shown (see AgentTools), and what must stay refused. */
    /** Select mode's one line: the name with its values. */
    private static void line() throws Exception {
        String num = "{\"type\":\"object\",\"properties\":{\"minutes\":{\"type\":\"integer\",\"description\":\"Length in minutes\"}},\"required\":[\"minutes\"]}";
        String mode = "{\"type\":\"object\",\"properties\":{\"mode\":{\"type\":\"string\",\"enum\":[\"dark\",\"light\"]},\"note\":{\"type\":\"string\"}},\"required\":[\"mode\"]}";
        String deep = "{\"type\":\"object\",\"properties\":{\"minutes\":{\"type\":\"integer\",\"minimum\":1}},\"required\":[\"minutes\"]}";
        StringBuilder all = new StringBuilder("{\"tool_mode\":\"select\",\"tools\":[");
        for (String[] t : new String[][]{{"battery", ""}, {"timer", num}, {"look", mode}, {"deep", deep}})
            all.append(all.charAt(all.length() - 1) == '[' ? "" : ",").append("{\"type\":\"function\",\"function\":{\"name\":\"").append(t[0])
                    .append(t[1].isEmpty() ? "\"}}" : "\",\"parameters\":" + t[1] + "}}");
        ConnectTools tools = new ConnectTools(new JSONObject(all + "]}"));
        String list = tools.prepare(new JSONArray().put(message("user").put("content", "x")), 3000).getJSONObject(0).getString("content");
        check(list.contains("timer (minutes: integer, Length in minutes)") && list.contains("mode: one of [\"dark\",\"light\"]")
                && list.contains("note: optional string") && list.contains("deep (minutes)"), "listed values: " + list);
        for (String reply : new String[]{"timer {\"minutes\": 12}", "timer {\"minutes\":\"12\"}", "`timer {\"minutes\": 12}`", "timer: {\"minutes\": 12}.", "timer\n{\"minutes\": 12}\n"}) {
            JSONObject got = tools.lineCall(reply, false);
            check(got != null && got.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments").equals("{\"minutes\":12}")
                    && "timer".equals(tools.choice(reply)), "line: " + reply);
        }
        check(tools.lineCall("look {\"mode\": \"dark\", \"note\": \"a } b\"}", true) != null, "two values, a bracket in one");
        // The function is clear, its values are not: they are asked for with the schema.
        for (String reply : new String[]{"timer {}", "timer {\"minutes\": VALUE}", "timer {\"minutes\": \"soon\"}", "timer {\"minutes\": 12, \"x\": 1}",
                "look {\"mode\": \"blue\"}", "look {\"mode\": VALUE}", "deep {\"minutes\": 12}", "battery {\"x\": 1}"})
            check(tools.lineCall(reply, false) == null && reply.startsWith(String.valueOf(tools.choice(reply))), "asked again: " + reply);
        for (String reply : new String[]{"timer {\"minutes\": 12} battery", "timer {\"minutes\": 12} or battery {}", "other {\"minutes\": 12}", "I use timer {\"minutes\": 12}"})
            check(tools.lineCall(reply, false) == null && tools.choice(reply) == null, "not one line: " + reply);
        // Explained first, then answered on a line of its own (Qwen4 on the S24).
        check("battery".equals(tools.choice("The function is battery.\n\nIt asks about the charge.\n\nbattery")) && "skip".equals(tools.choice("No function fits.\n\nskip"))
                && tools.lineCall("It wants a timer for 12 minutes.\ntimer {\"minutes\": 12}", false) != null, "explained first");
        // The last line may look like a one-line reply does.
        for (String last : new String[]{"battery.", "`battery`", "**battery**", "\"battery\"."})
            check("battery".equals(tools.choice("The function is battery.\n\n" + last)), "its last line: " + last);
        for (String last : new String[]{"skip.", "Skip.", "`skip`"})
            check("skip".equals(tools.choice("The user took it back.\n\n" + last)), "its last line: " + last);
        for (String words : new String[]{"It looks like a question about battery usage.", "It has no parameters.", "The user asks about example.pdf."})
            check("battery".equals(tools.choice(words + "\nbattery")), "explained: " + words);
        for (String reply : new String[]{"It could be timer.\nbattery", "battery or skip?\nbattery", "timer {\"minutes\": 1}\ntimer {\"minutes\": 2}", "- timer\n- battery",
                "No function fits, not even the closest one.\nbattery", "Never do this:\ntimer {\"minutes\": 12}", "I can't do that.\nbattery", "For example:\nbattery", "It could be timer.\nbattery.",
                "I can't do that.\nbattery.", "For example:\n`battery`", "The user wants to skip it.\nbattery."})
            check(tools.choice(reply) == null && tools.lineCall(reply, false) == null, "two answers: " + reply);
        check("look".equals(tools.cutChoice("look {\"mode\": \"dark\", \"note\": \"long")) && tools.cutChoice("timer {\"minutes\": 12} and then") == null, "cut line");
    }

    /** A closing tag before the call, as Qwen4 wrote it on the S24. */
    private static void stray() throws Exception {
        ConnectTools tools = new ConnectTools(new JSONObject("{\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"read_memory\"}},"
                + "{\"type\":\"function\",\"function\":{\"name\":\"read_storage\"}}]}"));
        String call = "<tool_call>\n<function=read_memory>\n</function>";
        String said = "I will call the `read_memory` function.";
        JSONObject got = tools.parse(said + "\n\n</tool_call>\n\n" + call, false);
        check(got != null && got.getString("content").equals(said), "stray closing tag after a sentence");
        check(tools.parse("</tool_call>\n" + call, false) != null, "stray closing tag first");
        check(tools.parse("read_storage\n</tool_call>\n" + call, false) == null, "another call that lost its opening");
        check(tools.parse(said + "\n</tool_call>\n" + call + "\n" + call.replace("memory", "storage"), false) == null, "still one call only");
        check(tools.parse(said + "\n</tool_call>\nThat is the form.", false) == null, "no call after it");
    }

    private static void forms() throws Exception {
        JSONObject request = new JSONObject("""
                {"tools":[
                 {"type":"function","function":{"name":"find-2","parameters":{"type":"object","properties":
                  {"path":{"type":"string"},"limit":{"type":"integer"}},"required":["path"]}}},
                 {"type":"function","function":{"name":"inventory"}},
                 {"type":"function","function":{"name":"send","parameters":{"type":"object","properties":
                  {"to":{"type":"string"},"text":{"type":"string"}},"required":["to","text"]}}},
                 {"type":"function","function":{"name":"timer","parameters":{"type":"object","properties":
                  {"minutes":{"type":"integer"}}}}}]}""");
        ConnectTools tools = new ConnectTools(request), must = new ConnectTools(new JSONObject(request.toString()).put("tool_choice", "required"));
        String path = "<parameter=path>\na b\n</parameter>", find = "find-2 {\"path\":\"a b\"}";
        String json = "{\"name\": \"find-2\", \"arguments\": {\"path\": \"a b\"}}";
        String[] accepted = {
            "<function=find-2>\n" + path + "\n</function>",
            "function=find-2>\n" + path + "\n</function>",
            "<tool_call>\nfunction=find-2>\n" + path + "\n</function>\n</tool_call>",
            "<tool_call>\n<function=find-2>\n" + path + "\n</tool_call>",
            "<tool_call>\n<function=find-2>\n" + path + "\n</tool>",
            "<function=tool_call>\n<function=find-2>\n" + path + "\n</function>\n</tool_call>",
            "function=tool_call>\nfunction=find-2>\n" + path + "\n</function>\n</function>",
            "<tool_call>\n<tool_call>\n<function=find-2>\n" + path + "\n</function>\n</tool_call>\n</tool_call>",
            "<tool_call> find-2: a b </tool_call>",
            "<tool_call>\nfind-2: a b\n</tool>",
            "<tool_call> =find-2 " + path + " </function>",
            "<tool_call> =find-2>\n" + path + "\n</tool_call>",
            "<tool_call>=find-2\n" + path + "\n</function>",
            "<find-2>\n<path>a b</path>\n</find-2>",
            "<find-2>\n<path>\na b\n</path>\n</tool>",
            "<tool_call>\n<find-2>\n" + path + "\n</find-2>\n</tool_call>",
            json,
            json.replace("arguments", "parameters"),
            "<tool_call>\n" + json + "\n</tool_call>",
            "<tool_call>\n" + json,
            "```json\n" + json + "\n```",
            "```\n" + json + "\n```\n",
            "<tool_call>\n```json\n" + json + "\n```\n</tool_call>",
            "{\n  \"name\": \"find-2\",\n  \"arguments\": {\n    \"path\": \"a b\"\n  }\n}",
        };
        for (String reply : accepted) {
            // Alone in a fence, JSON is a call only where the reply cannot be words.
            ConnectTools given = reply.startsWith("```") ? must : tools;
            check(find.equals(called(must, reply)), "form where a call is required: " + reply);
            if (given == must) check(called(tools, reply) == null && !tools.hasMarkup(reply) && tools.truncatedContent(reply).equals(reply), "fence is text: " + reply);
            check(find.equals(called(given, reply)), "form: " + reply + " -> " + called(given, reply));
            check(given.hasMarkup(reply) && given.truncatedContent(reply).isEmpty(), "markup: " + reply);
            // The same after a sentence. JSON needs the tag then: without it, it is an example.
            String after = "I will look.\n" + reply;
            if (reply.startsWith("{") || reply.startsWith("```")) {
                check(called(given, after) == null && !given.hasMarkup(after), "json after words: " + after);
            } else if (reply.startsWith("<find-2>")) {
                // So does the name as a tag, but with a parameter in it, it is never shown as an answer.
                check(called(given, after) == null && given.hasMarkup(after)
                        && given.truncatedContent(after).equals("I will look."), "tag after words: " + after);
            } else {
                check(find.equals(called(given, after)) && given.truncatedContent(after).equals("I will look."), "after words: " + after);
                check(given.parse(after, false).getString("content").equals("I will look."), "words kept: " + after);
            }
            // Quoted or explained, it is never a call.
            for (String quoted : new String[]{"```xml\n" + reply + "\n```\nThat is the form.", "Like so:\n~~~\n" + reply + "\n~~~",
                    "For example:\n" + reply, "The format is:\n\n" + reply, "**For example:**\n" + reply, "Hi.\n\n*Example*:\n" + reply,
                    "Example call:\n" + reply, "### Example 1\n" + reply, "Here is an example call:\n" + reply, "Example usage:\n" + reply,
                    "Format:\n" + reply, "Correct syntax:\n" + reply, "Paste this in the prompt.\n<pre>\n" + reply + "\n</pre>",
                    "<code>" + reply + "</code>", "<details>\n" + reply + "\n</details>", "Look:\n<pre><code>\n" + reply + "\n</code></pre>", "`" + reply.replace('\n', ' ') + "`",
                    reply + "\nThat is how it looks.", reply + "\nand then"})
                check(called(given, quoted) == null, "quoted: " + quoted);
            // Broken or repeated markup after the call is dropped, another call is not.
            for (String left : new String[]{"\n</tool_call>", "\n</function>\n</tool_call>\n</tool_call>", "\n<tool_call>", "\n<tool_call>\n</tool_call>",
                    "\n<tool_call>\n<function=find-2>", "\n<tool_call>\n<function=find-2>\n</function>\n</tool_call>", "\nfunction=find-2>",
                    "\n<function=>", "\n</tool_", "\n<func", "\n<tool_call>\n<function=fin"})
                check(find.equals(called(given, reply + left)), "left over: " + reply + left);
            for (String second : new String[]{"\n<tool_call>\n<function=inventory>", "\nfunction=inventory>\n</function>", "\n<function=inv",
                    "\n<inventory>", "\n<tool_call> inventory </tool_call>", "\n<tool_call>\n<function=find-2>\n<parameter=path>\nc\n</parameter>",
                    "\n<parameter=limit>", "\n<function=find-2>\n<param", "\n</path>", "\n</pre>", "\n</b", "\n<", "\n</inventory>", "\n" + json.replace("a b", "c"), "\n<function=other>"})
                check(called(given, reply + second) == null, "second call: " + reply + second);
        }
        // Where nothing closes the call, the engine may have stopped it before the optional parameter.
        String limit = "\n<parameter=limit>\n2\n</parameter>";
        for (String open : new String[]{"<tool_call>\n<function=find-2>\n", "<function=find-2>\n", "function=find-2>\n", "<tool_call> =find-2 ", "<find-2>\n"})
            for (String end : new String[]{"", "\n", "\n<tool_call>", "\n</parameter>"}) {
                check(called(tools, open + path + end) == null && tools.hasMarkup(open + path + end), "may be cut: " + open + path + end);
                String all = called(tools, open + path + limit + end);
                check(all != null && new JSONObject(all.substring(7)).similar(new JSONObject("{\"path\":\"a b\",\"limit\":2}")), "all there: " + open + end);
            }
        for (String half : new String[]{"\n</", "\n</func", "\n</tool_", "\n</find"})
            check(find.equals(called(tools, "function=find-2>\n" + path + half)), "its closing tag had begun: " + half);
        check(called(tools, "<function=timer>") == null && "timer {}".equals(called(tools, "<function=timer>\n</function>")), "only optional parameters");
        // The form the model was shown may follow any sentence that is not just a heading. The others may not.
        for (String lead : new String[]{"Let me open the example:", "I'll set it like this:", "Let me see what the file looks like:",
                "I will save the page. It will look like this:", "Let me read the example", "I will change the format."}) {
            for (String open : new String[]{"<tool_call>\n", ""})
                check(find.equals(called(tools, lead + "\n" + open + "<function=find-2>\n" + path + "\n</function>")), "shown form after: " + lead);
            check(called(tools, lead + "\nfunction=find-2>\n" + path + "\n</function>") == null
                    && called(tools, lead + "\n<tool_call> find-2: a b </tool_call>") == null, "other form after: " + lead);
        }
        check(called(tools, "Write this in your prompt.\n\n    function=find-2>\n    " + path + "\n    </function>") == null, "indented block");
        // A name tag after words is just a tag, but it is still a call that came first.
        for (String text : new String[]{"Write this in your prompt.\n\n    <inventory>\n    </inventory>", "To list it, write:\n<inventory></inventory>",
                "Here is the markup for the page.\n<pre>\n<inventory></inventory>\n</pre>"}) {
            check(called(tools, text) == null && !tools.hasMarkup(text), "tag is text: " + text);
            check(called(tools, text + "\n<tool_call>\n<function=find-2>\n" + path + "\n</function>") == null, "call after a tag: " + text);
        }
        // A value that has the parameter's own closing tag in it is not cut there.
        ConnectTools page = new ConnectTools(new JSONObject("""
                {"tools":[{"type":"function","function":{"name":"save_page","parameters":{"type":"object","properties":
                  {"html":{"type":"string"},"body":{"type":"string"},"title":{"type":"string"}}}}}]}"""));
        for (String value : new String[]{"<body><html><body class=\"x\">Hi</body></html></body>", "<html><html lang=\"en\"><p>Hi</p></html></html>",
                "<body>a</body></b></body>", "<body><body/>a</body>", "<body><body\n id=\"x\">a</body>", "<title>a</title></html>",
                "<parameter=body>a</parameter></b></parameter>"}) {
            String reply = "<save_page>\n" + value + "\n</save_page>";
            check(called(page, reply) == null && page.hasMarkup(reply), "half a page: " + value);
        }
        check(arguments(page, "<save_page>\n<body><p>Hi</p></body>\n</save_page>").getString("body").equals("<p>Hi</p>"), "tags in a value");
        // Without arguments.
        for (String reply : new String[]{"<function=inventory>", "function=inventory>", "<tool_call>\n<function=inventory>\n</tool_call>",
                "<tool_call> inventory </tool_call>", "<tool_call> inventory: </tool_call>", "<tool_call> =inventory", "<inventory>",
                "<inventory></inventory>", "{\"name\": \"inventory\", \"arguments\": {}}", "<tool_call>\n<function=inventory>\n<function=inventory>\n</function>"})
            check("inventory {}".equals(called(tools, reply)), "no arguments: " + reply);
        check("timer {\"minutes\":10}".equals(called(tools, "<tool_call> timer: 10 </tool_call>")), "value of the only parameter");
        check("timer {\"minutes\":10}".equals(called(tools, "<timer><minutes>10</minutes></timer>")), "typed tag");
        String text = "send {\"to\":\"Anna\",\"text\":\"She said \\\"yes\\\" {ok}\"}";
        String sent = called(tools, "{\"name\":\"send\",\"arguments\":{\"to\":\"Anna\",\"text\":\"She said \\\"yes\\\" {ok}\"}}");
        check(sent != null && new JSONObject(sent.substring(5)).similar(new JSONObject(text.substring(5))), "quotes and braces in JSON");

        // Markup, but no call: not the declared function, not its schema, or a value that may be half.
        String[] broken = {
            "function=other>\n" + path + "\n</function>", "<tool_call> other: a </tool_call>", "<tool_call> =other", "<tool_call>\n<other>\n</other>\n</tool_call>",
            json.replace("find-2", "other"), json.replace("path", "file"), json.replace("\"a b\"", "7"), json.replace("\"path\": \"a b\"", ""),
            json.substring(0, json.length() - 1), json + "\n" + json.replace("a b", "c"),
            "<tool_call>\n" + json + "\n" + json.replace("a b", "c") + "\n</tool_call>",
            "function=find-2>\n</function>", "<tool_call> find-2 </tool_call>", "<find-2>\n</find-2>", "<find-2>\n<path>a b</path>\n<limit>x</limit>\n</find-2>",
            "<tool_call> timer: ten </tool_call>", "<tool_call> inventory: all </tool_call>", "<tool_call> send: Anna </tool_call>",
            "<tool_call> find-2: path: a b </tool_call>", "<tool_call> find-2: a b, limit: 2 </tool_call>", "<tool_call> find-2: a b",
            // More than one plain value, or not a plain one.
            "<tool_call> find-2: { \"path\": \"a b\" } </tool_call>", "<tool_call> find-2: {\"file\": \"a b\"} </tool_call>",
            "<tool_call> find-2: (path=\"a b\") </tool_call>", "<tool_call> find-2: [\"a b\"] </tool_call>", "<tool_call> find-2: \"a b\" </tool_call>",
            "<tool_call> find-2: Path: a b </tool_call>", "<tool_call> find-2: a b limit: 2 </tool_call>", "<tool_call> find-2: a b LIMIT = 2 </tool_call>",
            "<tool_call> find-2: arguments: {\"path\": \"a b\"} </tool_call>", "<tool_call> find-2: arguments: {\"file\": \"a b\"} </tool_call>",
            "<tool_call> find-2: a b, 2 </tool_call>", "<tool_call> find-2: a b\n2 </tool_call>",
            // The opening is lost.
            "=find-2 " + path + "\n</function>", "find-2>\n" + path + "\n</function>\n</tool_call>", path + "\n</function>", "Sure.\n" + path,
            // The value has no end: nothing says that "a b" is all of it.
            "<function=find-2>\n<parameter=path>\na b", "<tool_call>\n<function=find-2>\n<parameter=path>\na b\n</tool_call>",
            "<function=find-2>\n" + path + "\n<parameter=limit>\n2", "<function=find-2>\n" + path + "\n<parameter=limit>\n2\n</function>",
            "<find-2>\n<path>a b", "<find-2>\n<path>a b</find-2>", "<tool_call> =find-2 <parameter=path> a b",
            "<tool_call>\n<function=find-2>\n" + path + "\n<parameter=li", "I will call function=find-2>\n" + path + "\n</function>",
        };
        for (String reply : broken) {
            check(called(tools, reply) == null, "refused: " + reply);
            check(tools.hasMarkup(reply), "never shown as an answer: " + reply);
        }
        String half = "```json\n" + json.substring(0, json.length() - 4);
        check(called(must, half) == null && must.hasMarkup(half) && called(tools, half) == null && !tools.hasMarkup(half), "half a fence");
        // An ordinary answer, also when it has a tool's name, tags or JSON in it.
        for (String answer : new String[]{"inventory", "find-2: a b", "Use <inventory> to list it.", "<b>Rome</b> is <i>big</i>.", "<path>a</path>",
                "<find-2>a b</find-2>", "<find-2>\n<file>a</file>\n</find-2>",
                "{\"name\": \"inventory\", \"age\": 3}", "{\"name\": \"Anna\"}", "```json\n{\"name\": \"Anna\", \"age\": 3}\n```",
                "Here is the format: " + json, "```json\n" + json + "\n```\nThis is a call.", "the function=x is linear", "myfunction=find-2> x",
                "https://a.example/?function=sum>1", "The functions", "a < b", "```"})
            check(called(tools, answer) == null && !tools.hasMarkup(answer) && tools.truncatedContent(answer).equals(answer), "text: " + answer);
        check("inventory {}".equals(called(tools, "```json\n" + json + "\n```\nThat is one. Now yours.\n<tool_call>\n<function=inventory>\n</tool_call>")), "call after a JSON example");
        check(called(tools, "Two things.\n" + json + "\n<tool_call>\n<function=inventory>\n</tool_call>") == null, "JSON call before another");

        // JSON about a function is not a call of one.
        for (String answer : new String[]{"```json\n{\"name\": \"get_weather\", \"parameters\": {\"type\": \"object\"}}\n```",
                "{\"name\": \"backup\", \"parameters\": [1,2]}", "{\"name\": \"find-2\", \"parameters\": [1,2]}", "{\"name\": \"Anna\", \"arguments\": 2}"}) {
            check(called(tools, answer) == null && !tools.hasMarkup(answer) && tools.truncatedContent(answer).equals(answer), "JSON is text: " + answer);
            check("inventory {}".equals(called(tools, answer + "\n<tool_call>\n<function=inventory>\n</function>")), "call after JSON: " + answer);
        }
        check(tools.hasMarkup(json.replace("{\"path\": \"a b\"}", "\"a b\"")), "arguments that are no object");
        check(tools.truncatedContent("Sure.\n=find-2 " + path).equals("Sure.") && tools.truncatedContent("Sure, a <par").equals("Sure, a"), "lost opening at the limit");

        // At the token limit every form is hidden from its first letters on.
        for (String[] cut : new String[][]{{"Sure.\n", "function=find-2>\n<parameter=path>\na", "function="}, {"", "<find-2>\n<path>a", "<"},
                {"Sure.\n", "<tool_call> =find-2 <par", "<"}, {"Sure.\n", "<tool_call> find-2: a", "<"}, {"", json, "{"}, {"", "```json\n" + json, "```json\n{"}})
            for (int end = cut[2].length(); end <= cut[1].length(); end++)
                check((cut[1].startsWith("`") ? must : tools).truncatedContent(cut[0] + cut[1].substring(0, end)).equals(cut[0].trim()), "cut: " + cut[1].substring(0, end));
        // Names that are also the markup's own words.
        ConnectTools odd = new ConnectTools(new JSONObject("{\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"function\"}},"
                + "{\"type\":\"function\",\"function\":{\"name\":\"tool_call\"}}]}"));
        check("function {}".equals(called(odd, "<tool_call>\n<function=function>\n</function>\n</tool_call>")), "a tool named function");
        check(called(odd, "<function=function>\n</function>\n<function=tool_call>\n</function>") == null, "two tools with odd names");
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
        check(!tools.hasMarkup("ordinary answer") && tools.hasMarkup("Checking. " + block), "markup detection");
        for (String example : new String[]{"Use `<function=NAME>` here.", "``<tool_call>``",
                "```xml\n" + wrapped + "\n```", "~~~\n" + block + "\n~~~", "```java\nhello();\n```"}) {
            check(!tools.hasMarkup(example) && tools.parse(example, false) == null, "example stays text");
            for (boolean stream : new boolean[]{false, true}) {
                JSONObject after = tools.parse(example + "\n" + wrapped, stream);
                check(after.getString("content").equals(example) && after.getJSONArray("tool_calls").length() == 1,
                        "real call after example");
            }
        }
        for (String open : new String[]{"```xml\n", "````\n```\n", "`", "~~~\n", "```\nprint(\"```\")\n"}) {
            check(!tools.hasMarkup(open + wrapped) && tools.parse(open + wrapped, false) == null,
                    "never dispatch an unclosed example");
        }
        for (String partial : new String[]{"<to", "<func", "<tool_call>\n<function=find", block, wrapped}) {
            check(tools.truncatedContent("Checking.\n" + partial).equals("Checking."), "hide cutoff");
            check(tools.truncatedContent(partial).isEmpty(), "no raw call at limit");
        }
        check(tools.truncatedContent("plain text ").equals("plain text "), "preserve ordinary text");
        check(tools.hasMarkup("<function=bad>"), "malformed real call still rejected");
        // A backtick or ~~~ that closes nothing on its line is ordinary text, not the start of an example.
        for (String prose : new String[]{"The literal starts with a ` (backtick).", "bash: looking for matching ``'",
                "Run `echo \\`date\\`` first.", "Let me check~~~", "One ` here.\n\n```sh\nls\n```"}) {
            for (boolean stream : new boolean[]{false, true}) {
                JSONObject after = tools.parse(prose + "\n" + wrapped, stream);
                check(after != null && after.getString("content").equals(prose)
                        && after.getJSONArray("tool_calls").length() == 1, "call after: " + prose);
            }
            check(tools.truncatedContent(prose + "\n<tool_call>\n<function=find").equals(prose), "cut after: " + prose);
        }
        // It must not turn an example into a call either.
        for (String open : new String[]{"One ` here:\n\n```sh\necho ` x\n", "- ```js\n  a='```'\n  "})
            check(!tools.hasMarkup(open + wrapped) && tools.parse(open + wrapped, false) == null, "open fence: " + open);
        check(tools.parse("One ` here.\n<tool_call>\n<function=find-2>\n<parameter=path>\nOne ` there:\n" + wrapped,
                false) == null, "call inside the text of an unfinished call");
        check(tools.parse(wrapped.substring("<tool_call>\n<".length()) + "\n" + wrapped.replace(">2<", ">3<"), false) == null,
                "second call after a malformed first one");
        for (String closer : new String[]{"The **</function>** tag ends it.", "Three lines.\n</tool_call>"})
            check(!tools.hasMarkup(closer) && tools.truncatedContent(closer).equals(closer), "closing tag is text");
        // In a list, a tilde fence follows the list marker. Only a real fence can close it.
        for (String marker : new String[]{"- ", "* ", "+ ", "1. ", "23) "}) {
            String pad = " ".repeat(marker.length());
            String example = marker + "~~~xml\n" + pad + wrapped.replace("\n", "\n" + pad);
            check(!tools.hasMarkup(example) && tools.parse(example, false) == null, "list example: " + marker);
            String closed = example + "\n" + pad + "~~~";
            check(tools.parse(closed + "\n" + wrapped, false).getString("content").equals(closed),
                    "call after list example: " + marker);
            check(tools.truncatedContent(closed + "\n<tool_call>").equals(closed), "cut after list example");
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
            // Wherever the model stops: no call, or the one with all parameters.
            int limitEnd = missingOuterClose.lastIndexOf("</parameter>") + "</parameter>".length();
            for (int end = 0; end < missingOuterClose.length(); end++) {
                JSONObject cut = tools.parse(missingOuterClose.substring(0, end), stream);
                boolean whole = end >= limitEnd && missingOuterClose.charAt(end - 1) != '<';
                check((cut != null) == whole, "stopped at " + end);
                if (whole) check(new JSONObject(cut.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function")
                        .getString("arguments")).length() == 2, "whole parameters at " + end);
            }
            for (String bad : new String[]{block + " extra", block + block, block + "\n" + wrapped,
                    block.replace("</parameter>", ""), block.replace("find-2", "unknown"),
                    block.replace(">2<", ">two<"), block.replace("limit", "path"),
                    "<function=find-2></function>", "<function=find-2><parameter=path>x</function>"})
                check(tools.parse("<tool_call>" + bad, stream) == null, "invalid function without outer end: " + bad);
        }
        for (String invalid : new String[] {"```\n" + block + "\n```", block + block, wrapped + wrapped,
                "Checking. " + block + "\nand " + wrapped, wrapped + " trailing text",
                block.replace("find-2", "other"), block.replace("path", "unknown"), block.replace("limit", "path"),
                block.replace(">2<", ">two<"), "<function=find-2></function>"})
            check(tools.parse(invalid, false) == null, "not executable: " + invalid);

        forms();
        stray();
        line();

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
        System.out.println("ConnectToolsTest ok");
    }
}
