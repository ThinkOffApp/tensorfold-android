package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** One request to Connect from the prompt to the answer, with a pretend model. */
public final class ConnectAnswerTest {
    private static int checks;

    private static void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }

    private static final String TOOLS = """
            [{"type":"function","function":{"name":"battery","description":"Charge,\\n  power and health"}},
             {"type":"function","function":{"name":"find-2","description":"Find a file","parameters":{"type":"object",
              "properties":{"path":{"type":"string","description":"PRIVATE-SCHEMA"}},"required":["path"]}}},
             {"type":"function","function":{"name":"photos","parameters":{"type":"object","properties":{"count":{"type":"integer"}}}}},
             {"type":"function","function":{"name":"Now","parameters":{"type":"object","properties":{}}}}]""";
    private static final String CALL = "<tool_call>\n<function=find-2>\n<parameter=path>\na b\n</parameter>\n</function>\n</tool_call>";

    private static JSONObject body(String mode, Object choice) throws Exception {
        JSONObject body = new JSONObject().put("tools", new JSONArray(TOOLS));
        if (mode != null) body.put("tool_mode", mode);
        if (choice != null) body.put("tool_choice", choice);
        return body;
    }

    private static Object named(String name) throws Exception {
        return new JSONObject().put("type", "function").put("function", new JSONObject().put("name", name));
    }

    private static JSONArray messages(String... contents) throws Exception {
        JSONArray out = new JSONArray();
        for (int i = 0; i < contents.length; i += 2) out.put(new JSONObject().put("role", contents[i]).put("content", contents[i + 1]));
        return out;
    }

    /** Says its replies in turn; null is "busy", "CUT" is Stop. A reply is as many tokens as it has words. */
    private static final class Model implements ConnectAnswer.Engine {
        final String[] replies;
        final List<String> prompts = new ArrayList<>();
        final List<Integer> limits = new ArrayList<>();

        Model(String... replies) { this.replies = replies; }

        @Override public ConnectAnswer.Reply write(JSONArray messages, int limit) {
            String reply = replies[prompts.size()];
            prompts.add(messages.toString());
            limits.add(limit);
            if (reply == null) return null;
            return new ConnectAnswer.Reply(reply, reply.trim().split("\\s+").length, reply.equals("CUT"));
        }
    }

    private static ConnectAnswer ask(ConnectTools tools, int maxTokens, boolean stream, Model model) throws Exception {
        JSONArray messages = messages("system", "Be brief.", "user", "Do it");
        String before = messages.toString();
        ConnectAnswer a = ConnectAnswer.of(tools, messages, tools.prepare(messages, 1700), 1700, maxTokens, stream, model);
        check(messages.toString().equals(before), "the request's messages stay as they are");
        check(model.prompts.size() == model.replies.length, "replies written: " + model.prompts.size());
        return a;
    }

    private static String called(ConnectAnswer a) throws Exception {
        check(a.status == 200 && a.finish.equals("tool_calls") && !a.skipped, "a call: " + a.status + " " + a.finish + " " + a.error);
        check(a.call.getJSONArray("tool_calls").length() == 1, "one call");
        JSONObject call = a.call.getJSONArray("tool_calls").getJSONObject(0), fn = call.getJSONObject("function");
        check(call.getString("id").startsWith("call_") && call.getString("type").equals("function"), "OpenAI's call");
        return fn.getString("name") + " " + fn.getString("arguments");
    }

    private static void refused(JSONObject body, String label) {
        try {
            new ConnectTools(body);
        } catch (Exception e) {
            check(e.getMessage() != null, label);
            return;
        }
        throw new AssertionError("accepted: " + label);
    }

    public static void main(String[] args) throws Exception {
        // The field.
        check(!new ConnectTools(body(null, null)).select && !new ConnectTools(body("call", null)).select, "call is the default");
        check(!new ConnectTools(body(null, null).put("tool_mode", JSONObject.NULL)).select, "null is left out");
        refused(body("Select", null), "unknown mode");
        refused(body("", null), "empty mode");
        refused(body(null, null).put("tool_mode", true), "mode of another type");
        refused(new JSONObject().put("tool_mode", "x"), "unknown mode without tools");
        check(!new ConnectTools(body("select", "none")).select && !new ConnectTools(new JSONObject().put("tool_mode", "select")).select, "nothing to select");
        JSONObject skip = new JSONObject("{\"tool_mode\":\"select\",\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"Skip\"}}]}");
        refused(skip, "a tool named skip");
        ConnectTools ownSkip = new ConnectTools(skip.put("tool_choice", "required"));
        check("Skip {}".equals(called(ask(ownSkip, 768, false, new Model("skip")))), "a tool named skip where skipping is not offered");

        // The prompt: after the caller's own words, short, and the same for the same tools.
        ConnectTools tools = new ConnectTools(body("select", null)), must = new ConnectTools(body("select", "required"));
        JSONArray sent = tools.prepare(messages("system", "Be brief.", "user", "One"), 1700);
        String system = sent.getJSONObject(0).getString("content");
        check(sent.length() == 2 && system.startsWith("Be brief.\n") && sent.getJSONObject(1).getString("content").equals("One"), "places");
        check(system.contains("\nbattery: Charge, power and health\nfind-2: Find a file (path: string, PRIVATE-SCHEMA)\nphotos (count: optional integer)\nNow\n"), "short list: " + system);
        check(!system.contains("properties") && !system.contains("tool_call"), "no schema");
        check(system.contains("skip") && !must.prepare(messages("user", "One"), 1700).getJSONObject(0).getString("content").contains("skip"), "skip only when offered");
        String later = new ConnectTools(body("select", null)).prepare(messages("system", "Be brief.", "user", "One", "assistant", "1", "user", "Two"), 1700)
                .getJSONObject(0).getString("content");
        check(later.equals(system), "the same start for another request");
        check(system.length() < new ConnectTools(body(null, null)).prepare(messages("system", "Be brief.", "user", "One"), 1700)
                .getJSONObject(0).getString("content").length() * 3 / 2, "no long prompt");
        JSONObject large = body("select", null);
        large.getJSONArray("tools").getJSONObject(1).getJSONObject("function").getJSONObject("parameters").put("title", "y".repeat(6000));
        try {
            new ConnectTools(large).prepare(messages("user", "One"), 1700);
            throw new AssertionError("a schema that cannot fit was accepted");
        } catch (IllegalArgumentException expected) { checks++; }

        // Reading the choice.
        for (String reply : new String[]{"find-2", " find-2\n", "Find-2.", "`find-2`", "\"find-2\"", "**find-2**", "[find-2]", "<find-2>", "find-2()", "find-2 (path)", "`find-2(path)`", "- find-2", "* **find-2**", "1. find-2", "find-2:", "find-2,", "\u201cfind-2\u201d",
                "<tool_call>\nfind-2\n</tool_call>", "<tool_call>find-2", "function=find-2>", "<function=find-2>\n</function>", CALL,
                "<function=find-2>\n<parameter=file>\nx\n</parameter>\n</function>", "<tool_call> find-2: a b </tool_call>",
                "{\"name\": \"find-2\", \"arguments\": {}}", "<find-2>\n<path>x</path>\n</find-2>"})
            check("find-2".equals(tools.choice(reply)) && "find-2".equals(must.choice(reply)), "chosen: " + reply);
        for (String reply : new String[]{"skip", "Skip.", "SKIP", "'skip'", "<tool_call>\n<function=skip>\n</function>\n</tool_call>"})
            check(ConnectTools.SKIP.equals(tools.choice(reply)) && must.choice(reply) == null, "skipped: " + reply);
        for (String reply : new String[]{"", " ", ".", "find", "find-22", "other", "find-2 battery", "find-2, photos", "battery or find-2", "find-2\nskip", "I would use find-2.",
                "find-2: Find a file", "find-2 (count)", "find-2 (path, photos)", "find-2 (a b)", "find-2 (path) photos (count)",
                "- find-2\n- photos", "1. find-2 2. photos", "The battery is at 40%.", "<function=other>\n</function>", CALL + "\n<function=battery>\n</function>", CALL + "\nis what I would use",
                "I will look.\n" + CALL, "```\n" + CALL + "\n```", "skip\n" + CALL,
                "{\"name\": \"find-2\", \"arguments\": {,}}", "{\"name\": \"find-2\", \"arguments\": {"})
            check(tools.choice(reply) == null, "not clear: " + reply);
        ConnectTools twins = new ConnectTools(new JSONObject("{\"tool_mode\":\"select\",\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"Read\"}},"
                + "{\"type\":\"function\",\"function\":{\"name\":\"read\"}}]}"));
        check("read".equals(twins.choice("read")) && "Read".equals(twins.choice("Read")) && twins.choice("READ") == null, "names that differ in case");

        for (boolean stream : new boolean[]{false, true}) {
            // No parameters: one short reply is enough.
            Model model = new Model("battery");
            ConnectAnswer a = ask(tools, 768, stream, model);
            check("battery {}".equals(called(a)) && a.tokens == 1 && model.limits.get(0) == ConnectTools.SELECT_TOKENS, "a function without parameters");
            check(a.call.isNull("content") && a.call.getJSONArray("tool_calls").getJSONObject(0).has("index") == stream, "message or delta");
            check("Now {}".equals(called(ask(tools, 768, stream, new Model("now")))), "empty properties");
            // Values beside the name: also one reply. When they are wrong, the second one is asked for.
            model = new Model("find-2 {\"path\": \"a b\"}");
            a = ask(tools, 768, stream, model);
            check("find-2 {\"path\":\"a b\"}".equals(called(a)) && a.finish.equals("tool_calls") && model.prompts.size() == 1, "values in the first reply");
            model = new Model("find-2 {\"path\": 5, \"x\": 1}", CALL);
            check("find-2 {\"path\":\"a b\"}".equals(called(ask(tools, 768, stream, model))) && model.prompts.size() == 2, "wrong values are asked for");
            model = new Model("find-2 {\"path\": \"" + "w ".repeat(ConnectTools.SELECT_TOKENS), CALL);
            check("find-2 {\"path\":\"a b\"}".equals(called(ask(tools, 768, stream, model))) && model.prompts.size() == 2, "a value cut by the short limit is asked for");
            // Parameters: a second reply with that function's schema only.
            model = new Model("find-2", CALL);
            a = ask(tools, 768, stream, model);
            check("find-2 {\"path\":\"a b\"}".equals(called(a)), "a function with parameters");
            check(a.tokens == 1 + CALL.split("\\s+").length && model.limits.get(1) == 767, "both replies counted, within the caller's limit");
            String second = model.prompts.get(1);
            check(second.contains("PRIVATE-SCHEMA") && second.contains("needs the function find-2") && !second.contains("photos") && !second.contains("skip")
                    && second.contains("Be brief.") && second.contains("Do it"), "the second prompt: " + second);
            // Qwen4 on the S24 answered in these forms too.
            for (String values : new String[]{"{\"path\": \"a b\"}", "<tool_call>\n{\"path\": \"a b\"}", "```json\n{\"path\": \"a b\"}\n```", "find-2 {\"path\": \"a b\"}</tool_call>", "The path is a b.\n{\"path\": \"a b\"}"})
                check("find-2 {\"path\":\"a b\"}".equals(called(ask(tools, 768, stream, new Model("find-2", values)))), "values alone: " + values);
            for (String values : new String[]{"{}", "{\"path\": VALUE}", "{\"path\": 5}", "{\"path\": \"a\", \"x\": 1}", "{\"path\": \"a\"} or {\"path\": \"b\"}", "{\"path\": \"a\"} is one", "{\"path\": \"a"})
                check(ask(tools, 768, stream, new Model("find-2", values)).status == 500, "values that are not clear: " + values);
            check("photos {}".equals(called(ask(tools, 768, stream, new Model("photos", "{}")))), "no optional value");
            check("photos {}".equals(called(ask(tools, 768, stream, new Model("photos", "<function=photos>\n</function>")))), "optional parameters are asked for");
            // A refusal or an example is no answer, in JSON or as a call.
            for (String no : new String[]{"I can't do that. Example: {\"path\":\"/tmp\"}", "I can\u2019t.\n{\"path\":\"/tmp\"}", "You gave no path.\n{\"path\":\"/tmp\"}",
                    "For example:\n{\"path\":\"/tmp\"}", "It would look like this: {\"path\":\"/tmp\"}", "I cannot do that.\n" + CALL, "I will not.\n<tool_call>{\"name\": \"find-2\", \"arguments\": {\"path\": \"a b\"}}"})
                check(ask(tools, 768, stream, new Model("find-2", no)).status == 500, "a refusal calls nothing: " + no);
            for (String values : new String[]{"Here are the values in JSON format:\n{\"path\": \"a b\"}", "The user wants to find a b.\n" + CALL})
                check("find-2 {\"path\":\"a b\"}".equals(called(ask(tools, 768, stream, new Model("find-2", values)))), "words before the values: " + values);
            // Saying that an optional value was left out is not a refusal.
            ConnectTools timer = new ConnectTools(new JSONObject("{\"tool_mode\":\"select\",\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"set_timer\",\"parameters\":"
                    + "{\"type\":\"object\",\"properties\":{\"minutes\":{\"type\":\"integer\"},\"label\":{\"type\":\"string\"}},\"required\":[\"minutes\"]}}}]}"));
            for (String form : new String[]{"\n{\"minutes\": 12}", "\n<tool_call>\n<function=set_timer>\n<parameter=minutes>\n12\n</parameter>\n</function>\n</tool_call>"}) {
                for (String words : new String[]{"The user did not give a label, so:", "The user didn\u2019t specify a `label`.", "No label was given.", "There is no label.", "The label was not given."})
                    check("set_timer {\"minutes\":12}".equals(called(ask(timer, 768, stream, new Model("set_timer", words + form)))), "left out: " + words + form);
                for (String no : new String[]{"The user did not give a label. I can't do that.", "The user did not give a label or minutes.", "You gave no minutes.",
                        "The user did not give minutes.", "There is no label. For example:", "I will not set a label or a timer.", "No."})
                    check(ask(timer, 768, stream, new Model("set_timer", no + form)).status == 500, "still a no: " + no + form);
            }
            check(ask(timer, 768, stream, new Model("set_timer", "The user did not give a label, so:\n{\"minutes\": 12, \"label\": \"Tea\"}")).status == 500, "a value it says was not given");
            // Allowed values are checked in every form of the second reply.
            ConnectTools modes = new ConnectTools(new JSONObject("{\"tool_mode\":\"select\",\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"set_mode\",\"parameters\":"
                    + "{\"type\":\"object\",\"properties\":{\"mode\":{\"type\":\"string\",\"enum\":[\"dark\",\"light\"]}},\"required\":[\"mode\"]}}}]}"));
            for (String form : new String[]{"{\"mode\": \"%s\"}", "<tool_call>\n<function=set_mode>\n<parameter=mode>\n%s\n</parameter>\n</function>\n</tool_call>",
                    "<set_mode>\n<mode>%s</mode>\n</set_mode>", "<tool_call> set_mode: %s </tool_call>", "{\"name\": \"set_mode\", \"arguments\": {\"mode\": \"%s\"}}"}) {
                check("set_mode {\"mode\":\"dark\"}".equals(called(ask(modes, 768, stream, new Model("set_mode {\"mode\":\"purple\"}", form.replace("%s", "dark"))))), "allowed: " + form);
                for (String wrong : new String[]{"purple", "VALUE"})
                    check(ask(modes, 768, stream, new Model("set_mode", form.replace("%s", wrong))).status == 500, wrong + " is not allowed: " + form);
            }
            // Skip.
            a = ask(tools, 768, stream, new Model("Skip."));
            check(a.status == 200 && a.skipped && a.call == null && a.content.isEmpty() && a.finish.equals("stop") && a.tokens == 1, "skip");
            // tool_choice names the function: no choosing.
            model = new Model(CALL);
            check("find-2 {\"path\":\"a b\"}".equals(called(ask(new ConnectTools(body("select", named("find-2"))), 768, stream, model)))
                    && model.limits.get(0) == 768 && model.prompts.get(0).contains("PRIVATE-SCHEMA"), "a named function goes to the second step");
            check(ask(must, 768, stream, new Model("skip")).status == 500, "skip where a call is required");
            // Failures.
            for (String unclear : new String[]{"battery photos", "It is at 40%.", ""}) {
                a = ask(tools, 768, stream, new Model(unclear));
                check(a.status == 500 && a.call == null && !a.skipped && a.error.contains("choose"), "unclear choice: " + unclear);
            }
            check(ask(tools, 768, stream, new Model("find-2", "I cannot.")).status == 500, "prose instead of the second call");
            check(ask(tools, 768, stream, new Model("find-2", CALL.replace("find-2", "photos"))).status == 500, "another function in the second reply");
            check(ask(tools, 768, stream, new Model("find-2", "<function=find-2>\n</function>")).status == 500, "a required parameter is missing");
            a = ask(tools, 768, stream, new Model((String) null));
            check(a.status == 503 && a.error.contains("another question"), "busy");
            a = ask(tools, 768, stream, new Model("find-2", null));
            check(a.status == 503 && a.call == null && a.error.contains("no turn"), "busy before the second reply");
            check(ask(tools, 768, stream, new Model("CUT")).status == 503 && ask(tools, 768, stream, new Model("find-2", "CUT")).status == 503, "Stop");
            // Limits: a reply that was cut there chooses nothing and calls nothing.
            a = ask(tools, 1, stream, new Model("find-2"));
            check(a.status == 200 && a.finish.equals("length") && a.call == null && a.content.isEmpty() && !a.skipped, "the caller's limit while choosing");
            a = ask(tools, 4, stream, new Model("find-2", CALL));
            check(a.status == 200 && a.finish.equals("length") && a.call == null && a.content.isEmpty(), "the caller's limit in the call");
            // Values cut there are half a call too, bare or fenced, also when nothing but the fence or some words are there yet.
            for (String values : new String[]{"{\"path\":\"/some/fi le", "{ \"path\": \"/some", "```json\n{\"path\": \"/some fi", "```\n{ \"path\": \"/some", "~~~json\n{ \"path\":\n\"/some",
                    "find-2 {\"path\": \"/some fi", "The path is this:\n{\"path\": \"/some", "```json\n{ \"path\":", "```json { \"path\"", "{\"path\": \"a b\"} \n"}) {
                model = new Model("find-2", values);
                a = ask(tools, 1 + values.trim().split("\\s+").length, stream, model);
                check(a.status == 200 && a.finish.equals("length") && a.call == null && !a.skipped && a.content.isEmpty(), "cut values are not shown: " + values + " -> " + a.content);
            }
            check(ask(tools, 3, stream, new Model("find-2", "```json {")).content.isEmpty(), "a cut fence is not shown");
            // A limit in any other reply still leaves the words before the call, and JSON that is the answer.
            for (ConnectTools other : new ConnectTools[]{new ConnectTools(body(null, null)), new ConnectTools(body("select", "none"))}) {
                a = ask(other, 3, stream, new Model("{\"path\": \"a b"));
                check(a.finish.equals("length") && a.content.equals("{\"path\": \"a b"), "JSON as an answer");
            }
            check(ask(tools, 768, stream, new Model("battery ".repeat(ConnectTools.SELECT_TOKENS))).status == 500, "that many tokens of anything are no choice");
            // A whole call instead of the name can be longer than that. Its name was complete, its arguments are not used.
            String words = "word ".repeat(ConnectTools.SELECT_TOKENS + 2), cut = "<tool_call>\n<function=find-2>\n<parameter=path>\n" + words;
            for (String begun : new String[]{cut, cut.substring(12), "<function=find-2>\n<parameter=path>\nx\n</parameter>\n<parameter=limit>\n" + words}) {
                model = new Model(begun, CALL);
                check("find-2 {\"path\":\"a b\"}".equals(called(ask(tools, 768, stream, model))) && !model.prompts.get(1).contains("word"), "a cut call chooses: " + begun);
            }
            for (String unclear : new String[]{cut.replace("find-2", "other"), "I will look.\n" + cut, cut + "<function=battery>", cut + "<tool_call>battery",
                    "<function=find-2> " + words, "<function=find-2>\n<parameter=path>\nx\n</parameter>\n</function>\n" + words, "find-2 " + words})
                check(ask(tools, 768, stream, new Model(unclear)).status == 500, "a cut reply that is not clear: " + unclear);
            a = ask(tools, 48, stream, new Model(cut));
            check(a.status == 200 && a.finish.equals("length") && a.call == null, "no room for the second reply");
        }

        // tool_mode "call" answers as before.
        ConnectTools call = new ConnectTools(body(null, null));
        Model model = new Model(CALL);
        check("find-2 {\"path\":\"a b\"}".equals(called(ask(call, 768, false, model))) && model.limits.get(0) == 768, "call mode");
        // The context can be full before the limit: the reply just ends.
        check(ask(call, 768, false, new Model("<tool_call>\n<function=find-2>\n<parameter=path>\na b")).status == 500, "stopped in a value");
        check(ask(call, 768, false, new Model("<tool_call>\n<function=photos>")).status == 500, "stopped before an optional parameter");
        check(ask(call, 768, false, new Model("```json\n{\"name\": \"get_weather\", \"parameters\": {}}\n```")).content.contains("get_weather"), "JSON about a function");
        // "Show me what such a call looks like" with the functions there: only a required call may stand in a fence.
        String shown = "```json\n{\"name\": \"battery\", \"arguments\": {}}\n```";
        ConnectAnswer example = ask(call, 768, false, new Model(shown));
        check(example.status == 200 && example.finish.equals("stop") && example.call == null && example.content.equals(shown), "an example in a fence");
        check("battery {}".equals(called(ask(new ConnectTools(body(null, "required")), 768, false, new Model(shown)))), "a required call in a fence");
        check("battery {}".equals(called(ask(new ConnectTools(body(null, named("battery"))), 768, false, new Model(shown)))), "a named call in a fence");
        check("battery {}".equals(called(ask(tools, 768, false, new Model(shown)))), "a choice in a fence");
        check("find-2 {\"path\":\"a b\"}".equals(called(ask(new ConnectTools(body(null, "required")), 768, false, new Model("I'll search like this:\n" + CALL)))), "a call after words");
        for (boolean stream : new boolean[]{false, true}) {
            for (Object choice : new Object[]{"required", named("find-2")}) {
                ConnectTools req = new ConnectTools(body(null, choice));
                ConnectAnswer prose = ask(req, 768, stream, new Model("I cannot check that right now."));
                check(prose.status == 200 && "stop".equals(prose.finish) && prose.call == null
                        && "I cannot check that right now.".equals(prose.content), "required plain prose: " + choice + " stream=" + stream);
                ConnectAnswer broken = ask(req, 768, stream, new Model("<tool_call>\n<function=find-2>\n</function>"));
                check(broken.status == 500 && broken.call == null, "required broken markup: " + choice + " stream=" + stream);
                ConnectAnswer ex = ask(req, 768, stream, new Model("It would look like this:\n\n" + CALL + "\n\nI have not run it."));
                check(ex.status == 500 && ex.call == null, "required example markup: " + choice + " stream=" + stream);
            }
        }
        check(ask(call, 768, false, new Model("battery")).content.equals("battery"), "a name alone is text in call mode");
        check(ask(call, 768, false, new Model("function=other>")).status == 500, "broken markup in call mode");
        // A function may be named like an ordinary tag. An answer in that tag is still an answer.
        ConnectTools html = new ConnectTools(new JSONObject("{\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"summary\"}},{\"type\":\"function\",\"function\":{\"name\":\"p\","
                + "\"parameters\":{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}},\"required\":[\"text\"]}}}]}"));
        for (String text : new String[]{"<summary>\nAll good.\n</summary>", "<p>Hello</p>", "<p><b>Hello</b></p>"}) {
            ConnectAnswer said = ask(html, 768, false, new Model(text));
            check(said.status == 200 && said.finish.equals("stop") && said.call == null && said.content.equals(text), "an answer in a tag: " + text);
            said = ask(html, 1, false, new Model(text.replaceAll("\\s", "")));
            check(said.finish.equals("length") && said.content.equals(text.replaceAll("\\s", "")), "the same at the limit: " + text);
        }
        for (String broken : new String[]{"<p></p>", "<p>", "<p>\n<text>Hel", "<p>\n{\"text\": \"Hello\"}\n</p>", "<p>\n<parameter=text>Hel"})
            check(ask(html, 768, false, new Model(broken)).status == 500, "a broken call in a tag: " + broken);
        ConnectAnswer plain = ask(new ConnectTools(new JSONObject()), 2, false, new Model("Hello there <function=x>"));
        check(plain.status == 200 && plain.finish.equals("length") && plain.content.equals("Hello there <function=x>"), "no tools: every word is shown");

        // After a result the choice is still only a choice.
        JSONArray history = messages("user", "Charge?", "assistant", "", "tool", "80%");
        model = new Model("skip");
        ConnectAnswer after = ConnectAnswer.of(tools, history, tools.prepare(history, 1700), 1700, 768, false, model);
        check(after.skipped && after.content.isEmpty() && model.prompts.get(0).contains("80%"), "after a result");
        engine(tools);
        System.out.println("ConnectAnswerTest: " + checks + " checks passed");
    }

    /** With the app's own turn-taking: the app's chat may go between the two replies, and one cancel ends both. */
    private static void engine(ConnectTools tools) throws Exception {
        for (String between : new String[]{"nothing", "hang up", "the chat"}) {
            int[] written = {0};
            List<String> order = new ArrayList<>();
            EngineRuns runs = new EngineRuns(new EngineRuns.Native() {
                @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                    order.add(messages.length == 0 ? "chat" : "connect");
                    if (messages.length > 0) stream.token((written[0]++ == 0 ? "find-2" : CALL).getBytes(StandardCharsets.UTF_8));
                }
                @Override public void stop() { }
            });
            EngineRuns.Run run = new EngineRuns.Run();
            EngineRuns.Place place = new EngineRuns.Place();
            Thread chat = new Thread(() -> runs.generate(new EngineRuns.Run(), true, "m", new byte[0], null, text -> { }));
            JSONArray messages = messages("user", "Do it");
            ConnectAnswer a = ConnectAnswer.of(tools, messages, tools.prepare(messages, 1700), 1700, 768, true, (prompt, limit) -> {
                String[] text = {""};
                boolean first = written[0] == 0;
                if (!runs.generateQueued(place, first, run, prompt.toString().getBytes(StandardCharsets.UTF_8), () -> {
                    if (first && between.equals("the chat")) {
                        chat.start();
                        while (chat.getState() != Thread.State.WAITING) Thread.yield();
                    }
                    return "m";
                }, t -> text[0] = new String(t, StandardCharsets.UTF_8), null, null)) return null;
                if (between.equals("hang up")) runs.cancel(run);
                return new ConnectAnswer.Reply(text[0], 1, run.cut());
            });
            runs.leave(place);
            if (between.equals("hang up")) check(a.status == 503 && a.call == null && written[0] == 1, "nothing is written for a caller that has gone");
            else check("find-2 {\"path\":\"a b\"}".equals(called(a)) && a.tokens == 2, between + ": two runs");
            chat.join();
            if (between.equals("the chat")) check(order.equals(java.util.Arrays.asList("connect", "chat", "connect")), "the chat goes first: " + order);
            check(!runs.busy() && runs.inLine() == 0, "the engine is given back");
        }
    }
}
