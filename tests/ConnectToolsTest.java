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

    private static ConnectTools function(String parameters) throws Exception {
        return new ConnectTools(new JSONObject().put("tools", new JSONArray().put(new JSONObject().put("type", "function")
                .put("function", new JSONObject().put("name", "f").put("description", "D").put("parameters", new JSONObject(parameters))))));
    }

    /** What the model reads about a function with these parameters. */
    private static String told(String parameters, int budget) throws Exception {
        String system = function(parameters).prepare(new JSONArray().put(message("user").put("content", "Go.")), budget).getJSONObject(0).getString("content");
        return system.substring(system.indexOf("Available tools:\n- ") + "Available tools:\n- ".length());
    }

    /** The value of parameter p, written as text in a call and, in select mode, as JSON. "-" is a refusal. */
    private static String[] written(String schema, String text, String json) throws Exception {
        ConnectTools tools = function("{\"type\":\"object\",\"$defs\":{\"Count\":{\"type\":\"integer\"},\"Mode\":{\"enum\":[\"fast\",\"safe\"]},"
                + "\"Loop\":{\"$ref\":\"#/$defs/Loop\"},\"Wide\":{\"allOf\":[" + "{\"$ref\":\"#/$defs/Wide\"},".repeat(40) + "{}]}},\"properties\":{\"p\":" + schema + "}}");
        String[] got = new String[2];
        for (int i = 0; i < 2; i++) {
            JSONObject a = i == 0 ? tools.parse("<tool_call>\n<function=f>\n<parameter=p>\n" + text + "\n</parameter>\n</function>\n</tool_call>", false)
                    : tools.only("f").parse("{\"p\": " + json + "}", false);
            got[i] = a == null ? "-" : new JSONObject(a.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).toString();
        }
        return got;
    }

    /** A schema can give the type through a reference, allowed values or branches. */
    private static void types() throws Exception {
        String optional = "{\"anyOf\":[{\"type\":\"integer\"},{\"type\":\"null\"}],\"default\":null,\"title\":\"P\"}";
        for (String[] c : new String[][]{   // schema, value, what both forms give
                {optional, "5", "{\"p\":5}"}, {optional, "null", "{\"p\":null}"}, {optional, "five", "-"}, {optional, "true", "-"}, {optional, "5.5", "-"},
                {optional.replace("anyOf", "oneOf"), "5", "{\"p\":5}"},
                {"{\"$ref\":\"#/$defs/Count\"}", "5", "{\"p\":5}"}, {"{\"$ref\":\"#/$defs/Count\",\"description\":\"How many\"}", "x", "-"},
                {"{\"anyOf\":[{\"$ref\":\"#/$defs/Count\"},{\"type\":\"null\"}]}", "5", "{\"p\":5}"}, {"{\"allOf\":[{\"$ref\":\"#/$defs/Count\"}],\"default\":1}", "5", "{\"p\":5}"},
                {"{\"allOf\":[{\"type\":\"number\"},{\"type\":\"integer\"}]}", "5", "{\"p\":5}"}, {"{\"allOf\":[{\"type\":\"number\"},{\"type\":\"integer\"}]}", "5.5", "-"},
                {"{\"enum\":[1,2]}", "2", "{\"p\":2}"}, {"{\"enum\":[1,2]}", "two", "-"}, {"{\"enum\":[1,null]}", "null", "{\"p\":null}"}, {"{\"const\":7}", "7", "{\"p\":7}"},
                {"{\"enum\":[\"fast\",\"safe\"]}", "fast", "{\"p\":\"fast\"}"}, {"{\"$ref\":\"#/$defs/Mode\"}", "fast", "{\"p\":\"fast\"}"}, {"{\"enum\":[\"1\",\"2\"]}", "1", "{\"p\":\"1\"}"},
                {"{\"anyOf\":[{\"type\":\"array\",\"items\":{\"type\":\"string\"}},{\"type\":\"null\"}]}", "[\"a\"]", "{\"p\":[\"a\"]}"},
                {"{\"type\":\"integer\"}", "5", "{\"p\":5}"}, {"{\"type\":\"integer\",\"anyOf\":[{\"minimum\":1}]}", "5", "{\"p\":5}"}}) {
            boolean word = c[1].matches("(?!true|null)[a-z].*") || c[0].contains("\"1\"");
            String[] got = written(c[0], c[1], word ? JSONObject.quote(c[1]) : c[1]);
            check(got[0].equals(c[2]), "text " + c[1] + " for " + c[0] + ": " + got[0]);
            check(got[1].equals(c[2]), "JSON " + c[1] + " for " + c[0] + ": " + got[1]);
        }
        // No type to be found, or one in a circle: text stays text, a JSON value stays what it is.
        for (String any : new String[]{"{}", "{\"description\":\"Anything\"}", "true", "{\"$ref\":\"#/$defs/None\"}", "{\"$ref\":\"other.json\"}", "{\"$ref\":\"#/$defs/Loop\"}",
                "{\"$ref\":\"#/$defs/Wide\"}", "{\"anyOf\":[{\"type\":\"integer\"},{}]}"}) for (String value : new String[]{"5", "null", "[1]", "{\"a\":true}"}) {
            String[] got = written(any, value, value);
            check(got[0].equals(new JSONObject().put("p", value).toString()) && got[1].equals("{\"p\":" + value + "}"), value + " for " + any + ": " + got[0] + " " + got[1]);
        }
    }

    public static void main(String[] args) throws Exception {
        JSONObject body = new JSONObject("""
                {"tools":[{"type":"function","function":{"name":"find-2","description":"Find a file",
                 "parameters":{"type":"object","properties":{"path":{"type":"string"},"limit":{"type":"integer"}},
                 "required":["path"]}}}]}""");
        ConnectTools tools = new ConnectTools(body);
        JSONArray h = new JSONArray().put(message("user").put("content", "find it"));
        JSONArray prepared = tools.prepare(h, 1728, tools.definitions(), false);
        check(prepared.length() == 1 && prepared.getJSONObject(0).getJSONArray("lab_tools").toString().contains("Find a file"),
                "tool description reaches the native template");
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
            tools.prepare(new JSONArray().put(message("user").put("content", "y".repeat(2000))), 300, tools.definitions(), false);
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

        // 48 tools always use compact format even with a large 12K budget (avoids 3.2x prompt bloat).
        JSONArray prep48Large = tools48.prepare(new JSONArray().put(message("user").put("content", "Go.")), 11712);
        String sys48Large = prep48Large.getJSONObject(0).getString("content");
        check(ChatContext.estimate(prep48Large.getJSONObject(0)) <= 2500, "48 tools stay compact at 12K budget");
        check(sys48Large.contains("tool_0(z:integer*, a:string)"), "48 tools use compact signature at 12K budget");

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

        // What the detailed form cannot say is sent as the function's own JSON, also when only one parameter has it.
        for (String kept : new String[]{
                "{\"type\":\"integer\",\"minimum\":1,\"maximum\":60}", "{\"type\":\"string\",\"format\":\"date\"}", "{\"type\":\"string\",\"pattern\":\"^a\"}",
                "{\"type\":\"array\",\"minItems\":2,\"items\":{\"type\":\"string\"}}", "{\"type\":\"array\",\"items\":{\"type\":\"integer\",\"maximum\":9}}",
                "{\"type\":\"array\",\"items\":{\"type\":\"string\",\"description\":\"A room\"}}",
                "{\"type\":\"object\",\"properties\":{\"start\":{\"type\":\"string\"},\"room\":{\"type\":\"string\"}},\"required\":[\"start\"]}",
                "{\"type\":\"object\",\"additionalProperties\":{\"type\":\"integer\"}}", "{\"type\":\"object\",\"oneOf\":[{\"type\":\"object\"}]}",
                "{\"type\":\"string\",\"allOf\":[{\"type\":\"string\"}]}", "{\"anyOf\":[{\"type\":\"integer\",\"minimum\":0},{\"type\":\"null\"}]}",
                "{\"$ref\":\"#/$defs/Text\"}", "{\"enum\":[\"1\",1]}", "{\"enum\":[\"a|b\",\"c\"]}", "{\"enum\":[\"on\",null]}", "{\"type\":\"array\",\"default\":[1]}"}) {
            String told = told("{\"type\":\"object\",\"$defs\":{\"Text\":{\"type\":\"string\",\"description\":\"ISO name\"}},\"properties\":{\"plain\":{\"type\":\"string\"},\"p\":" + kept + "}}", 3000);
            check(new JSONObject(told.substring(told.indexOf('{'))).getJSONObject("parameters").getJSONObject("properties").getJSONObject("p")
                    .similar(new JSONObject(kept)), "the schema itself for " + kept + ": " + told);
        }
        // What it can say stays short, with nothing left out.
        for (String[] said : new String[][]{
                {"{\"type\":\"string\",\"title\":\"P\"}", "p: string (optional)"}, {"{\"type\":[\"integer\",\"null\"]}", "p: integer|null (optional)"},
                {"{\"type\":\"integer\",\"default\":5,\"description\":\"Minutes\"}", "p: integer (optional, default 5) \u2014 Minutes"},
                {"{\"anyOf\":[{\"type\":\"string\"},{\"type\":\"null\"}],\"default\":null,\"title\":\"P\"}", "p: string|null (optional, default null)"},
                {"{\"type\":\"string\",\"enum\":[\"dark\",\"light\"],\"default\":\"dark\"}", "p: enum[dark|light] (optional, default \"dark\")"},
                {"{\"type\":\"array\",\"items\":{\"type\":\"string\"}}", "p: array<string> (optional)"}, {"{\"$ref\":\"#/$defs/Mode\",\"description\":\"How\"}", "p: enum[fast|safe] (optional) \u2014 How"}}) {
            String told = told("{\"type\":\"object\",\"additionalProperties\":false,\"$defs\":{\"Mode\":{\"type\":\"string\",\"title\":\"Mode\",\"enum\":[\"fast\",\"safe\"]}},\"properties\":{\"p\":" + said[0] + "}}", 3000);
            check(told.equals("f: D\n  - " + said[1]), "short: " + told);
        }
        check(told("{\"type\":\"object\",\"properties\":{\"p\":{\"type\":\"string\",\"format\":\"date\",\"description\":\"" + "long ".repeat(200) + "\"}}}", 300).equals("f(p:string): D"), "the compact form when nothing else fits");
        // Parameters that are only a reference: told and checked as what it points to.
        String root = "{\"$ref\":\"#/$defs/A\",\"$defs\":{\"A\":{\"type\":\"object\",\"properties\":{\"x\":{\"type\":\"integer\"}},\"required\":[\"x\"]}}}";
        check(told(root, 3000).equals("f: D\n  - x: integer (required)"), "a reference at the root: " + told(root, 3000));
        check(function(root).parse("<function=f>\n<parameter=x>\n4\n</parameter>\n</function>", false) != null
                && function(root).parse("<function=f>\n</function>", false) == null, "and checked");
        try {
            function("{\"$ref\":\"#/$defs/B\",\"$defs\":{}}");
            throw new AssertionError("a reference to nothing was accepted");
        } catch (IllegalArgumentException expected) {}

        types();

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
        // This runs for every token: a value that goes round in closing tags must not hold the engine.
        StringBuilder round = new StringBuilder("<tool_call>\n<function=find-2>\n<parameter=path>\n");
        long begun = System.nanoTime();
        for (int i = 0; i < 2048; i++) check(!oneTool.shouldStopEarly(round.append("</tool_call>\n").toString()), "closing tags in a value");
        check(System.nanoTime() - begun < 20_000_000_000L, "2048 closing tags in " + (System.nanoTime() - begun) / 1_000_000 + " ms");
        // Qwen4's own outer tags are special tokens, which the engine leaves out of the text: the closing one shows only as a
        // token that adds nothing.
        String inner = "<function=find-2>\n<parameter=path>\na\n</parameter>\n</function>";
        for (String reply : new String[]{inner, inner + "\n", "\n" + inner + "\n", "<think>\nI need it.\n</think>\n\n" + inner + "\n"})
            check(oneTool.shouldStopEarly(reply, true) && !oneTool.shouldStopEarly(reply, false), "stops at a hidden closing tag: " + reply);
        for (String reply : new String[]{"", "\n", "<function=find-2>", "<function=find-2>\n<parameter=path>\na", "<function=find-2>\n</function>\n", inner + "\nand",
                "```\n" + inner + "\n", "<think>\n" + inner + "\n", "    " + inner, "<function=other>\n</function>\n", inner + "\n" + inner + "\n",
                "<function=find-2>\n<parameter=path>\n</function>\n"})
            check(!oneTool.shouldStopEarly(reply, true), "a hidden token elsewhere: " + reply);
        // Where the model may answer in words, those after the call can take it back, so a call after words is read to its end.
        ConnectTools mustCall = new ConnectTools(new JSONObject("""
                {"tool_choice":"required","tools":[{"type":"function","function":{"name":"find-2","description":"Find",
                 "parameters":{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}}}]}"""));
        String outer = "<tool_call>\n" + inner + "\n</tool_call>";
        for (String words : new String[]{"The call would look like this:\n\n", "I will look.\n", "<!--\n", "<think>\nA file.\n</think>\nI will look.\n", "I will look.\n<think>\nA file.\n</think>\n"}) {
            check(!oneTool.shouldStopEarly(words + outer) && !oneTool.shouldStopEarly(words + inner + "\n", true), "words before a call: " + words);
            check(!oneTool.shouldStopEarly(words + "    " + outer) && !mustCall.shouldStopEarly(words + "    " + outer), "an indented call: " + words);
        }
        check(mustCall.shouldStopEarly("I will look.\n" + outer) && mustCall.shouldStopEarly("I will look.\n" + inner + "\n", true), "a required call after words");
        ConnectTools choosing = new ConnectTools(new JSONObject().put("tool_mode", "select").put("tools", new JSONArray().put(new JSONObject().put("type", "function").put("function",
                new JSONObject("{\"name\":\"find-2\",\"parameters\":{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"}},\"required\":[\"path\"]}}")))));
        for (ConnectTools step : new ConnectTools[]{choosing, choosing.only("find-2")})
            check(!step.shouldStopEarly(outer) && !step.shouldStopEarly(inner + "\n", true), "never in select mode");

        // Qwen4 format variants (PR 2b): JSON wrapper/alias keys, </func> closer, <parameter><name>...</name><value>...</value></parameter>
        ConnectTools vTools = new ConnectTools(new JSONObject("""
                {"tools":[
                  {"type":"function","function":{"name":"gather","description":"Gather blocks",
                   "parameters":{"type":"object","properties":{"block":{"type":"string"},"count":{"type":"integer"}}}}},
                  {"type":"function","function":{"name":"build_perimeter_wall","description":"Build wall",
                   "parameters":{"type":"object","properties":{"ring":{"type":"string"},"height":{"type":"integer"}}}}},
                  {"type":"function","function":{"name":"inspect_block","description":"Inspect block",
                   "parameters":{"type":"object","properties":{"x":{"type":"integer"},"parameter":{"type":"string"}}}}}
                ]}"""));
        JSONObject jFn = vTools.parse("<tool_call>\n{\"function\":\"build_perimeter_wall\",\"parameters\":{\"ring\":\"compound\",\"height\":2},\"id\":\"call_1\"}", false);
        check(jFn != null && "build_perimeter_wall".equals(jFn.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name")),
                "json function+parameters+id");
        JSONObject jTool = vTools.parse("{\"tool\":\"gather\",\"params\":{\"block\":\"oak_log\",\"count\":4}}", false);
        check(jTool != null && new JSONObject(jTool.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getInt("count") == 4,
                "json tool+params");
        JSONObject jNestedTool = vTools.parse("{\"tool_calls\":[{\"tool\":{\"name\":\"gather\",\"arguments\":{\"block\":\"oak_log\",\"count\":4}}}]}", false);
        check(jNestedTool != null && "gather".equals(jNestedTool.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name")),
                "json tool_calls nested tool");
        JSONObject jNestedFn = vTools.parse("{\"tool_calls\":[{\"type\":\"function\",\"function\":{\"name\":\"gather\",\"arguments\":{\"block\":\"oak_log\",\"count\":4}}}]}", false);
        check(jNestedFn != null && "gather".equals(jNestedFn.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name")),
                "json tool_calls nested function");
        JSONObject jWrap = vTools.parse("<tool_call>{\"tool_call\":{\"name\":\"gather\",\"arguments\":{\"block\":\"dirt\",\"count\":2}}}</tool_call>", false);
        check(jWrap != null && "gather".equals(jWrap.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name")),
                "json tool_call wrapper");
        JSONObject fAlt = vTools.parse("<tool_call>\n<gather>\n<parameter=block>\ndirt\n</parameter>\n<parameter=count>\n22\n</parameter>\n</func>", false);
        check(fAlt != null && new JSONObject(fAlt.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getInt("count") == 22,
                "truncated </func> closer");
        JSONObject unwrappedTag = vTools.parse("<tool_call>\n<function=inspect_block>\n<parameter>\n<name>\nx\n</name>\n<value>\n249\n</value>\n</parameter>\n</function>\n</tool_call>", false);
        check(unwrappedTag != null && new JSONObject(unwrappedTag.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getInt("x") == 249,
                "unwrap <parameter><name>x</name><value>249</value></parameter>");
        JSONObject unwrappedAttr = vTools.parse("<tool_call>\n<function=inspect_block>\n<parameter=parameter>\n<name>\nx\n</name>\n<value>\n249\n</value>\n</parameter>\n</function>\n</tool_call>", false);
        check(unwrappedAttr != null && new JSONObject(unwrappedAttr.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getInt("x") == 249,
                "unwrap <parameter=parameter><name>x</name><value>249</value></parameter>");
        // Negative cases
        check(vTools.parse("{\"tool_calls\":[{\"name\":\"gather\",\"arguments\":{\"count\":1}},{\"name\":\"gather\",\"arguments\":{\"count\":2}}]}", false) == null,
                "reject multi-item tool_calls array");
        check(vTools.parse("{\"name\":\"gather\",\"arguments\":{\"count\":1},\"extra\":true}", false) == null,
                "reject unknown extra top-level JSON key");
        check(vTools.parse("{\"name\":\"gather\",\"tool\":\"inspect_block\",\"arguments\":{\"block\":\"dirt\"}}", false) == null,
                "reject contradictory JSON name keys");
        check(vTools.parse("{\"name\":\"gather\",\"arguments\":{\"block\":\"dirt\"},\"parameters\":{\"block\":\"stone\"}}", false) == null,
                "reject multiple JSON argument keys (arguments + parameters)");
        check(vTools.parse("{\"name\":\"gather\",\"arguments\":{\"block\":\"dirt\"},\"params\":{\"block\":\"stone\"}}", false) == null,
                "reject multiple JSON argument keys (arguments + params)");
        check(vTools.parse("<tool_call>{\"block\":\"dirt\",\"count\":8}</tool_call>", false) == null,
                "reject nameless JSON");
        JSONObject literalParam = vTools.parse("<tool_call>\n<function=inspect_block>\n<parameter>plain text</parameter>\n</function>\n</tool_call>", false);
        check(literalParam != null && "plain text".equals(new JSONObject(literalParam.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getString("parameter")),
                "preserve literal <parameter>plain text</parameter>");

        // Missing '<' and '>' on function=NAME inside <tool_call>...</tool_call>
        ConnectTools bareTools = new ConnectTools(new JSONObject("""
                {"tools":[
                  {"type":"function","function":{"name":"inventory","description":"List inventory","parameters":{"type":"object","properties":{}}}},
                  {"type":"function","function":{"name":"find-2","description":"Find a file","parameters":{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}}}
                ]}"""));
        JSONObject bareInv = bareTools.parse("I'll help you check your inventory.\n\n<tool_call>\nfunction=inventory\n</tool_call>", false);
        check(bareInv != null
                && "inventory".equals(bareInv.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "{}".equals(bareInv.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")),
                "bare function=inventory inside <tool_call>");
        JSONObject bareFind = bareTools.parse("<tool_call>\nfunction=find-2\n<parameter=path>\na b\n</parameter>\n</tool_call>", false);
        check(bareFind != null
                && "find-2".equals(bareFind.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "{\"path\":\"a b\"}".equals(bareFind.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")),
                "bare function=find-2 with parameter inside <tool_call>");
        check(bareTools.parse("function=inventory", false) == null,
                "reject bare function=inventory without <tool_call>");
        check(bareTools.parse("Let me open the example:\n<tool_call>\nfunction=inventory\n</tool_call>", false) == null,
                "reject bare function=inventory after LEAD example phrase");

        // Additional v16 Qwen4 formats: <function=name<\n{}\n</tool>, [name], and name\n{json} inside <tool_call>
        ConnectTools v16Tools = new ConnectTools(new JSONObject("""
                {"tools":[
                  {"type":"function","function":{"name":"inventory","description":"List inventory","parameters":{"type":"object","properties":{}}}},
                  {"type":"function","function":{"name":"post_chat","description":"Post chat","parameters":{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}}}
                ]}"""));
        JSONObject typoJson = v16Tools.parse("<tool_call>\n<function=inventory<\n{}\n</tool>", false);
        check(typoJson != null
                && "inventory".equals(typoJson.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "{}".equals(typoJson.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")),
                "<function=inventory< {} </tool>");
        JSONObject bracketInv = v16Tools.parse("<tool_call>\n[inventory]\n</tool_call>", false);
        check(bracketInv != null
                && "inventory".equals(bracketInv.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "{}".equals(bracketInv.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")),
                "[inventory] inside <tool_call>");
        JSONObject namedJson = v16Tools.parse("<tool_call>\npost_chat\n{\"text\": \"CLAIM: perimeter_wall\"}", false);
        check(namedJson != null
                && "post_chat".equals(namedJson.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "CLAIM: perimeter_wall".equals(new JSONObject(namedJson.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getString("text")),
                "post_chat {json} inside <tool_call>");
        // Negative cases for v16 formats
        check(v16Tools.parse("[inventory]", false) == null, "reject [inventory] without <tool_call>");
        check(v16Tools.parse("post_chat\n{\"text\": \"hi\"}", false) == null, "reject post_chat {json} without <tool_call>");
        check(v16Tools.parse("<tool_call>\npost_chat\n{\"text\": \"hi\"}\nExtra prose after.", false) == null,
                "reject trailing prose after named JSON call");
        check(v16Tools.parse("Let me open the example:\n<tool_call>\n[inventory]\n</tool_call>", false) == null,
                "reject [inventory] after LEAD example phrase");

        // v17 Qwen4 quirks: trailing '<' after </tool>, stray '<' line before <parameter=...>, trailing '?' after </function>
        ConnectTools v17Tools = new ConnectTools(new JSONObject("""
                {"tools":[
                  {"type":"function","function":{"name":"smelt","description":"Smelt items",
                   "parameters":{"type":"object","properties":{"count":{"type":"integer"},"input":{"type":"string"},"fuel":{"type":"string"}},"required":["count","input","fuel"]}}},
                  {"type":"function","function":{"name":"wake","description":"Wake up",
                   "parameters":{"type":"object","properties":{"timeout_ms":{"type":"integer"}},"required":["timeout_ms"]}}},
                  {"type":"function","function":{"name":"stop_action","description":"Stop current action",
                   "parameters":{"type":"object","properties":{}}}}
                ]}"""));
        String smeltClosed = "<tool_call>\n<function=smelt>\n<parameter=count>\n3\n</parameter>\n<parameter=input>\nporkchop\n</parameter>\n<parameter=fuel>\ncoal\n</parameter>\n</tool>";
        check(v17Tools.shouldStopEarly(smeltClosed), "stop early at </tool> before trailing '<'");
        JSONObject smelt = v17Tools.parse(smeltClosed, false);
        check(smelt != null
                && "smelt".equals(smelt.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && new JSONObject(smelt.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getInt("count") == 3,
                "smelt closed by </tool>");
        check(v17Tools.parse(smeltClosed + "\n<", false) == null, "reject </tool> followed by trailing '<'");
        JSONObject wake = v17Tools.parse("<tool_call>\n<function=wake>\n<\n<parameter=timeout_ms>\n5000\n</parameter>\n</function>", false);
        check(wake != null
                && "wake".equals(wake.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && new JSONObject(wake.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getInt("timeout_ms") == 5000,
                "wake stray '<' line before <parameter=timeout_ms>");
        JSONObject stopAction = v17Tools.parse("<tool_call>\n<function=stop_action>\n</function>\n?", false);
        check(stopAction != null
                && "stop_action".equals(stopAction.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "{}".equals(stopAction.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")),
                "stop_action trailing '?' after </function>");
        // Adversarial negative cases for v17 quirks
        check(v17Tools.parse("<tool_call>\n<function=stop_action>\n</function>\na", false) == null,
                "reject trailing prose letter after </function>");
        check(v17Tools.parse("<tool_call>\n<function=stop_action>\n?", false) == null,
                "reject unclosed call with trailing '?'");
        check(v17Tools.parse("<tool_call>\n<function=wake>\n<\nnot_a_param\n</function>", false) == null,
                "reject stray '<' not followed by <parameter/<param");

        // Additional Qwen4 variants seen in long-context (4K-8K) runs
        ConnectTools bdTools = new ConnectTools(new JSONObject("""
                {"tools":[
                  {"type":"function","function":{"name":"inventory","description":"List inventory","parameters":{"type":"object","properties":{}}}},
                  {"type":"function","function":{"name":"return_home","description":"Return home","parameters":{"type":"object","properties":{}}}}
                ]}"""));
        JSONObject fnUnder = bdTools.parse("<function_inventory>\n\n</function_inventory>", false);
        check(fnUnder != null
                && "inventory".equals(fnUnder.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "{}".equals(fnUnder.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")),
                "<function_inventory>\\n\\n</function_inventory>");
        JSONObject fnBody = bdTools.parse("<function>inventory</function>", false);
        check(fnBody != null
                && "inventory".equals(fnBody.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "{}".equals(fnBody.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")),
                "<function>inventory</function>");
        JSONObject camelCalls = bdTools.parse("{\"toolCalls\": [{\"type\": \"toolCall\", \"id\": \"call_1\", \"name\": \"inventory\", \"arguments\": {}}]}", false);
        check(camelCalls != null
                && "inventory".equals(camelCalls.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "{}".equals(camelCalls.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")),
                "camelCase toolCalls wrapper");
        // Adversarial negative cases
        check(bdTools.parse("<function_unknown>\n</function_unknown>", false) == null, "reject undeclared <function_unknown>");
        check(bdTools.parse("<function>unknown</function>", false) == null, "reject undeclared <function>unknown</function>");
        check(bdTools.parse("{\"toolCalls\": [{\"name\": \"inventory\", \"arguments\": {}}, {\"name\": \"return_home\", \"arguments\": {}}]}", false) == null,
                "reject multi-item camelCase toolCalls array");
        check(bdTools.parse("{\"toolCalls\": [{\"name\": \"inventory\", \"tool\": \"return_home\", \"arguments\": {}}]}", false) == null,
                "reject contradictory names inside toolCalls");
        check(bdTools.parse("{\"tool_calls\": [{\"name\": \"inventory\", \"arguments\": {}}], \"toolCalls\": [{\"name\": \"return_home\", \"arguments\": {}}]}", false) == null,
                "reject both tool_calls and toolCalls keys");
        JSONObject trailingAngle = bdTools.parse("<tool_call>\ninventory>\n\n</tool_call>", false);
        check(trailingAngle != null
                && "inventory".equals(trailingAngle.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "{}".equals(trailingAngle.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")),
                "<tool_call>\\ninventory>\\n\\n</tool_call>");
        check(bdTools.parse("inventory>", false) == null, "reject bare inventory> without <tool_call>");
        check(bdTools.parse("Let me open the example:\n<tool_call>\ninventory>\n</tool_call>", false) == null,
                "reject inventory> after LEAD example phrase");

        // MCP suite parser gaps: dropped <function= before <parameter=, Python-style call inside <tool_call>, {"function_call":...}
        ConnectTools mcpTools = new ConnectTools(new JSONObject("""
                {"tools":[
                  {"type":"function","function":{"name":"get_sleep","description":"Get sleep",
                   "parameters":{"type":"object","properties":{"start":{"type":"string"},"end":{"type":"string"}},"required":["start","end"]}}},
                  {"type":"function","function":{"name":"webdav_write","description":"Write file",
                   "parameters":{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"},"create_parents":{"type":"boolean"}},"required":["path","content"]}}},
                  {"type":"function","function":{"name":"imcp_maps_directions","description":"Directions",
                   "parameters":{"type":"object","properties":{"destinationCoordinates":{"type":"object"},"originCoordinates":{"type":"object"},"transportType":{"type":"string"},"notes":{"type":["string","null"]},"tags":{"type":"array"}},"required":["destinationCoordinates","transportType"]}}},
                  {"type":"function","function":{"name":"imcp_maps_search","description":"Search maps",
                   "parameters":{"type":"object","properties":{"query":{"type":"string"},"limit":{"type":"integer"}},"required":["query"]}}},
                  {"type":"function","function":{"name":"ping","description":"Ping",
                   "parameters":{"type":"object","properties":{}}}}
                ]}"""));
        JSONObject droppedFn = mcpTools.parse("<tool_call>\nget_sleep>\n<parameter=end>\n2026-12-22\n</parameter>\n<parameter=start>\n2026-12-01\n</parameter>\n</function>", false);
        check(droppedFn != null
                && "get_sleep".equals(droppedFn.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && new JSONObject(droppedFn.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments"))
                        .similar(new JSONObject("{\"start\":\"2026-12-01\",\"end\":\"2026-12-22\"}")),
                "dropped <function= before <parameter=");
        JSONObject droppedFnStray = mcpTools.parse("<tool_call>\nwebdav_write\n</parameter>\n<parameter=content>\nhello\n</parameter>\n<parameter=path>\n/notes/a.md\n</parameter>\n<parameter=create_parents>\ntrue\n</parameter>\n</function>", false);
        check(droppedFnStray != null
                && "webdav_write".equals(droppedFnStray.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && new JSONObject(droppedFnStray.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getBoolean("create_parents"),
                "dropped <function= with stray </parameter> before <parameter=");
        JSONObject pyCall = mcpTools.parse("<tool_call>\nimcp_maps_directions(destinationCoordinates={\"latitude\": 37.7849}, transportType=\"walking\")", false);
        check(pyCall != null
                && "imcp_maps_directions".equals(pyCall.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "walking".equals(new JSONObject(pyCall.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getString("transportType")),
                "python-style call with JSON object and double quotes");
        JSONObject pyLiterals = mcpTools.parse("<tool_call>\nimcp_maps_directions(destinationCoordinates={\"latitude\": 1.0}, transportType='transit', notes=None, tags=[\"a\", \"b\"])\n</tool_call>", false);
        check(pyLiterals != null
                && "transit".equals(new JSONObject(pyLiterals.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getString("transportType"))
                && new JSONObject(pyLiterals.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).isNull("notes")
                && new JSONObject(pyLiterals.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getJSONArray("tags").length() == 2,
                "python-style call with single quotes, None, and array");
        JSONObject pyBool = mcpTools.parse("<tool_call>\nwebdav_write(path='/a', content='it\\'s ok', create_parents=True)", false);
        check(pyBool != null
                && "it's ok".equals(new JSONObject(pyBool.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getString("content"))
                && new JSONObject(pyBool.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getBoolean("create_parents"),
                "python-style call with escaped single quote and True");
        JSONObject pyZero = mcpTools.parse("<tool_call>\nping()\n</tool_call>", false);
        check(pyZero != null
                && "ping".equals(pyZero.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && "{}".equals(pyZero.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")),
                "python-style zero-arg call");
        JSONObject fnCallWrap = mcpTools.parse("{\"function_call\": {\"name\": \"imcp_maps_search\", \"arguments\": {\"query\": \"coffee\", \"limit\": 5}}}", false);
        check(fnCallWrap != null
                && "imcp_maps_search".equals(fnCallWrap.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
                && new JSONObject(fnCallWrap.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("arguments")).getInt("limit") == 5,
                "{\"function_call\": {...}} wrapper");
        String lookup = "<tool_call>\nimcp_maps_search(query='coffee', limit=";
        check(mcpTools.parse(lookup + "5)", false) != null, "keyword integer keeps its type");
        check(mcpTools.parse(lookup + "5.5)", false) == null, "reject fractional integer argument");
        check(mcpTools.parse(lookup + "1e500)", false) == null, "reject non-finite keyword argument");
        // Negative/adversarial cases for MCP parser additions
        check(mcpTools.parse("imcp_maps_search(query=\"coffee\")", false) == null, "reject python-style call without <tool_call>");
        check(mcpTools.parse("<tool_call>\nimcp_maps_search(\"coffee\")", false) == null, "reject positional argument");
        check(mcpTools.parse("<tool_call>\nimcp_maps_search(query=coffee)", false) == null, "reject unquoted string argument");
        check(mcpTools.parse("<tool_call>\nimcp_maps_search(query=\"coffee\", unknown=1)", false) == null, "reject unknown parameter");
        check(mcpTools.parse("<tool_call>\nimcp_maps_search(query=\"coffee\",)", false) == null, "reject trailing comma");
        check(mcpTools.parse("<tool_call>\nimcp_maps_search(query=\"coffee\") extra prose", false) == null, "reject trailing prose after )");
        check(mcpTools.parse("<tool_call>\nget_sleep>\n<parameter=end>\n2026-12-22\n</parameter>", false) == null, "reject dropped <function= missing required param");
        check(mcpTools.parse("{\"function_call\": {\"name\": \"imcp_maps_search\", \"arguments\": {\"query\": \"coffee\"}}, \"tool_call\": {\"name\": \"ping\", \"arguments\": {}}}", false) == null,
                "reject conflicting function_call and tool_call wrappers");
        check(mcpTools.parse("{\"function_call\": {\"name\": \"imcp_maps_search\", \"tool\": \"ping\", \"arguments\": {\"query\": \"coffee\"}}}", false) == null,
                "reject contradictory name keys inside function_call");

        System.out.println("ConnectToolsTest ok");
    }
}
