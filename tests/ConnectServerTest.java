package com.thinkoff.tensorfold;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Connect from the socket to the answer: the real ConnectServer, ConnectAnswer, ConnectTools and EngineBridge with a
 * pretend engine. The app around them is in tests/host.
 */
public final class ConnectServerTest {
    private static int checks;
    private static ConnectServer server;
    private static Method serve;
    private static ServerSocket port;

    private static void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }

    /** One run as the engine saw it. */
    private static final class Run {
        final String messages, last;
        final int limit;
        volatile boolean stopped;
        volatile int written;

        Run(String messages) {
            this.messages = messages;
            JSONArray all = messages.startsWith("[") ? new JSONArray(messages) : null;
            last = all == null ? messages : all.getJSONObject(all.length() - 1).optString("content");
            limit = EngineSetup.limit;
        }

        String system() { return new JSONArray(messages).getJSONObject(0).getString("content"); }
    }

    /**
     * Writes what {@code replies} has for the last message and the step, one word (or special token) a callback, each time the
     * whole text so far. A closed gate holds the runs of that last message.
     */
    private static final class Engine implements EngineBridge.NativeHooks {
        final List<Run> runs = Collections.synchronizedList(new ArrayList<>());
        final java.util.Map<String, List<String>> replies = new java.util.concurrent.ConcurrentHashMap<>();
        final java.util.Map<String, CountDownLatch> gates = new java.util.concurrent.ConcurrentHashMap<>();
        private volatile boolean stop;
        private volatile Run now;

        Engine says(String to, String... said) {
            replies.put(to, new ArrayList<>(Arrays.asList(said)));
            return this;
        }

        @Override public boolean ready() { return true; }
        @Override public void stop() {
            stop = true;
            if (now != null) now.stopped = true;
        }

        @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
            check(now == null, "one run at a time");
            stop = false;
            Run run = now = new Run(new String(messages, StandardCharsets.UTF_8));
            runs.add(run);
            try {
                CountDownLatch gate = gates.get(run.last);
                if (gate != null) gate.await(20, TimeUnit.SECONDS);
                List<String> said = replies.get(run.last);
                String reply = said == null ? "ok" : said.size() > 1 ? said.remove(0) : said.get(0);
                StringBuilder text = new StringBuilder();
                for (String token : reply.split("(?<=\\s)|(?<=\u0001)|(?=\u0001)")) {
                    if (stop || run.written >= run.limit) break;
                    if (!token.equals("\u0001")) text.append(token);   // a special token: called back, not in the text
                    run.written++;
                    stream.token(text.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            } finally {
                now = null;
            }
        }

        String order() {
            StringBuilder b = new StringBuilder();
            for (Run r : runs) b.append(b.length() > 0 ? " " : "").append(r.last);
            return b.toString();
        }
    }

    private static Engine engine() {
        Engine e = new Engine();
        EngineBridge.hooks = e;
        ConnectGrants.allowed = true;
        ServerMode.hot = false;
        return e;
    }

    /** A call to the server on its own connection. */
    private static final class Call {
        final Socket socket;
        private final Thread serving;

        Call(JSONObject body) throws Exception { this("POST /v1/chat/completions", body.toString()); }

        Call(String what, String body) throws Exception { this(what, "Authorization: Bearer test\r\n", body); }

        Call(String what, String headers, String body) throws Exception {
            socket = new Socket(InetAddress.getLoopbackAddress(), port.getLocalPort());
            Socket accepted = port.accept();
            serving = new Thread(() -> {
                try {
                    serve.invoke(server, accepted);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            serving.start();
            byte[] json = body.getBytes(StandardCharsets.UTF_8);
            socket.getOutputStream().write((what + " HTTP/1.1\r\n" + headers + "Content-Length: "
                    + json.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().write(json);
        }

        String all() throws Exception {
            socket.setSoTimeout(15000);
            String text = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            serving.join(5000);
            check(!serving.isAlive(), "the call has ended");
            return text;
        }

        boolean ended() throws Exception {
            serving.join(4000);
            return !serving.isAlive();
        }

        Answer answer() throws Exception { return new Answer(all()); }
    }

    /** The assistant's message, also put together from a stream as a client does. */
    private static final class Answer {
        final int status;
        final String raw;
        String role = "", content, name, arguments, finish, error, type, selection;

        Answer(String http) {
            raw = http;
            status = Integer.parseInt(http.split(" ")[1]);
            String body = http.substring(http.indexOf("\r\n\r\n") + 4);
            if (!http.contains("text/event-stream")) {
                take(new JSONObject(body), "message");
                return;
            }
            check(body.endsWith("data: [DONE]\n\n"), "the stream ends: " + body);
            for (String event : body.split("\n\n"))
                if (event.startsWith("data: {")) take(new JSONObject(event.substring(6)), "delta");
                else check(event.equals(": waiting") || event.equals("data: [DONE]"), "an event: " + event);
        }

        private void take(JSONObject o, String part) {
            if (o.has("error")) {
                error = o.getJSONObject("error").getString("message");
                type = o.getJSONObject("error").getString("type");
            }
            if (o.has("tool_selection")) selection = o.getString("tool_selection");
            if (!o.has("choices")) return;
            JSONObject choice = o.getJSONArray("choices").getJSONObject(0), m = choice.getJSONObject(part);
            role += m.optString("role");
            if (!m.isNull("content")) content = (content == null ? "" : content) + m.getString("content");
            if (m.has("tool_calls")) {
                JSONObject fn = m.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function");
                name = fn.getString("name");
                arguments = fn.getString("arguments");
            }
            if (!choice.isNull("finish_reason")) finish = choice.getString("finish_reason");
        }
    }

    private static final String TOOLS = """
            [{"type":"function","function":{"name":"battery","description":"Charge"}},
             {"type":"function","function":{"name":"find","description":"Find a file","parameters":{"type":"object",
              "properties":{"path":{"type":"string","description":"A path"}},"required":["path"]}}}]""";
    private static final String CALL = "<tool_call>\n<function=find>\n<parameter=path>\na b\n</parameter>\n</function>\n</tool_call>";

    private static JSONObject body(String last, boolean stream) {
        return new JSONObject().put("stream", stream).put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", last)));
    }

    private static JSONObject tools(String last, boolean stream) { return body(last, stream).put("tools", new JSONArray(TOOLS)); }

    private static JSONObject select(String last, boolean stream) { return tools(last, stream).put("tool_mode", "select"); }

    private static void until(java.util.function.BooleanSupplier what, String label) throws Exception {
        for (int i = 0; i < 1000 && !what.getAsBoolean(); i++) Thread.sleep(5);
        check(what.getAsBoolean(), label);
    }

    private static int waiting() { return EngineBridge.RUNS.inLine(); }

    public static void main(String[] args) throws Exception {
        server = ConnectServer.acquire(new Context());
        serve = ConnectServer.class.getDeclaredMethod("serve", Socket.class);
        serve.setAccessible(true);
        port = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        for (boolean stream : new boolean[]{false, true}) {
            words(stream);
            calls(stream);
            selecting(stream);
            types(stream);
            cutValues(stream);
            turns(stream);
            changedWhileWaiting(stream);
            hungUp(stream);
        }
        sameList();
        longChat();
        metricsEndpoint();
        EngineBridge.hooks = null;
        System.out.println("ConnectServerTest: " + checks + " checks passed");
        System.exit(0);
    }

    private static void words(boolean stream) throws Exception {
        engine().says("hi", "Hello there you");
        Answer a = new Call(body("hi", stream)).answer();
        check(a.status == 200 && "Hello there you".equals(a.content) && "stop".equals(a.finish) && a.role.equals("assistant"), "words, the role once: " + a.raw);
        engine().says("hi", "Hello there you");
        a = new Call(tools("hi", stream)).answer();
        check("Hello there you".equals(a.content) && "stop".equals(a.finish) && a.role.equals("assistant") && a.name == null, "words with functions there: " + a.raw);
    }

    private static void calls(boolean stream) throws Exception {
        Engine e = engine().says("find it", CALL + "\n" + CALL);
        Answer a = new Call(tools("find it", stream)).answer();
        check("find".equals(a.name) && a.arguments.equals("{\"path\":\"a b\"}") && "tool_calls".equals(a.finish) && a.role.equals("assistant"), "a call: " + a.raw);
        check(e.runs.size() == 1 && e.runs.get(0).stopped, "the engine is stopped after a whole call");
        // The same when the outer tags are special tokens, which are not in the text.
        String hidden = "\u0001" + CALL.replace("<tool_call>", "").replace("</tool_call>", "") + "\u0001\nMore words";
        e = engine().says("find it", hidden);
        a = new Call(tools("find it", stream)).answer();
        check("find".equals(a.name) && "tool_calls".equals(a.finish) && a.content == null && e.runs.get(0).stopped, "a call with hidden tags: " + a.raw);
        // With words before it, the words after it count.
        e = engine().says("find it", "It would look like this:\n\n" + CALL + "\n\nI have not run it.");
        a = new Call(tools("find it", stream)).answer();
        check(a.name == null && a.error != null && !e.runs.get(0).stopped, "an example is no call: " + a.raw);
        // The last token it may write is the call's last one: a whole call, not one that was cut.
        e = engine().says("find it", CALL + "\n" + CALL);
        a = new Call(tools("find it", stream).put("max_tokens", CALL.split("(?<=\\s)").length)).answer();
        check("find".equals(a.name) && "tool_calls".equals(a.finish), "a whole call at the limit: " + a.raw);
        // tool_choice "required": plain prose with no tool markup returns 200 stop (JSON and SSE); broken markup stays 500.
        e = engine().says("find it", "I do not have that file.");
        a = new Call(tools("find it", stream).put("tool_choice", "required")).answer();
        check(a.status == 200 && "I do not have that file.".equals(a.content) && "stop".equals(a.finish)
                && "assistant".equals(a.role) && a.name == null && a.error == null, "required plain prose: " + a.raw);
        e = engine().says("find it", "<tool_call>\n<function=find>\n</function>");
        a = new Call(tools("find it", stream).put("tool_choice", "required")).answer();
        check(a.name == null && a.error != null && (stream || a.status == 500), "required broken markup: " + a.raw);
    }

    private static void selecting(boolean stream) throws Exception {
        Engine e = engine().says("how full", "battery");
        Answer a = new Call(select("how full", stream)).answer();
        check("battery".equals(a.name) && a.arguments.equals("{}") && e.runs.size() == 1, "one reply: " + a.raw);
        e = engine().says("never mind", "skip");
        a = new Call(select("never mind", stream)).answer();
        check("skip".equals(a.selection) && "stop".equals(a.finish) && "".equals(a.content) && a.role.equals("assistant"), "skip: " + a.raw);
        e = engine().says("find it", "find", "{\"path\": \"a b\"}");
        a = new Call(select("find it", stream)).answer();
        check("find".equals(a.name) && a.arguments.equals("{\"path\":\"a b\"}") && "tool_calls".equals(a.finish), "two replies: " + a.raw);
        check(e.runs.size() == 2, "two runs");
        check(e.runs.get(0).limit == ConnectTools.SELECT_TOKENS && e.runs.get(1).limit == 767, "both limits");
        // A whole call where a name or values were asked for: read to its end, since what follows can take it back.
        e = engine().says("find it", CALL, CALL);
        a = new Call(select("find it", stream)).answer();
        check("find".equals(a.name) && e.runs.size() == 2 && !e.runs.get(0).stopped && !e.runs.get(1).stopped, "select mode is not stopped early: " + a.raw);
        e = engine().says("find it", CALL + "\n<function=battery>\n</function>");
        a = new Call(select("find it", stream)).answer();
        check(a.error != null && a.name == null && e.runs.size() == 1, "two functions are no choice: " + a.raw);
        e = engine().says("find it", "find", CALL + "\nBut I can't do that.");
        a = new Call(select("find it", stream)).answer();
        check(a.error != null && a.name == null && e.runs.size() == 2, "values that are taken back: " + a.raw);
    }

    /** Types as Pydantic writes them, for Optional[int], a type of its own and Literal[1, 2]: both modes give numbers. */
    private static void types(boolean stream) throws Exception {
        String limit = "{\"anyOf\":[{\"type\":\"integer\"},{\"type\":\"null\"}],\"default\":null}";
        for (String schema : new String[]{limit, "{\"$ref\":\"#/$defs/C\"}", "{\"enum\":[1,5]}"}) {
            JSONArray list = new JSONArray("[{\"type\":\"function\",\"function\":{\"name\":\"list\",\"parameters\":{\"type\":\"object\",\"$defs\":{\"C\":{\"type\":\"integer\"}},"
                    + "\"properties\":{\"limit\":" + schema + "}}}}]");
            engine().says("ten", "<tool_call>\n<function=list>\n<parameter=limit>\n5\n</parameter>\n</function>\n</tool_call>");
            Answer a = new Call(body("ten", stream).put("tools", list)).answer();
            check("list".equals(a.name) && a.arguments.equals("{\"limit\":5}"), "a call with " + schema + ": " + a.raw);
            engine().says("ten", "list", "{\"limit\": 5}");
            a = new Call(body("ten", stream).put("tools", list).put("tool_mode", "select")).answer();
            check("list".equals(a.name) && a.arguments.equals("{\"limit\":5}"), "select mode with " + schema + ": " + a.raw);
        }
    }

    /** The second reply's values cut by the token limit are half a call: never shown. */
    private static void cutValues(boolean stream) throws Exception {
        for (String values : new String[]{"{\"path\": \"/some file with a long name", "```json\n{\"path\": \"/some file with a long name", "Here:\n{\"path\": \"/some file with a long name"}) {
            engine().says("find it", "find", values);
            Answer a = new Call(select("find it", stream).put("max_tokens", 5)).answer();
            check(a.status == 200 && "length".equals(a.finish) && "".equals(a.content) && a.name == null && !a.raw.contains("/some"), "cut values: " + a.raw);
        }
    }

    /** Between the two replies the app's chat can go first, other callers can't, and a full queue is no refusal. */
    private static void turns(boolean stream) throws Exception {
        for (boolean chatting : new boolean[]{false, true}) {
            Engine e = engine().says("find it", "find", "{\"path\": \"a b\"}");
            CountDownLatch gate = new CountDownLatch(1);
            e.gates.put("find it", gate);
            Call choosing = new Call(select("find it", stream));
            until(() -> e.runs.size() == 1, "the choice runs");
            List<Call> others = new ArrayList<>();
            StringBuilder expected = new StringBuilder("find it").append(chatting ? " chat" : "").append(" find it");
            for (int i = 0; i < EngineRuns.MAX_QUEUE; i++) {
                others.add(new Call(body("other" + i, stream)));
                int now = i + 1;
                until(() -> waiting() == now, "in line");
                expected.append(" other").append(i);
            }
            Answer full = new Call(body("late", false)).answer();
            check(full.status == 503 && full.error.contains("queue is full"), "the queue is full: " + full.raw);
            Thread chat = new Thread(() -> EngineBridge.generate("m", "chat", null, x -> { }));
            if (chatting) {
                chat.start();
                until(() -> chat.getState() == Thread.State.WAITING, "the chat waits");
            }
            gate.countDown();
            Answer a = choosing.answer();
            check("find".equals(a.name) && a.arguments.equals("{\"path\":\"a b\"}"), "the choice's values: " + a.raw);
            for (Call other : others) check("ok".equals(other.answer().content), "the others are answered");
            check(e.order().equals(expected.toString()), "order: " + e.order());
            check(waiting() == 0, "nobody left in the queue");
        }
    }

    private static void changedWhileWaiting(boolean stream) throws Exception {
        for (boolean hot : new boolean[]{false, true}) {
            Engine e = engine();
            CountDownLatch gate = new CountDownLatch(1);
            e.gates.put("first", gate);
            Call first = new Call(body("first", false));
            until(() -> e.runs.size() == 1, "the first runs");
            Call second = new Call(select("second", stream));
            until(() -> waiting() == 1, "the second waits");
            if (hot) ServerMode.hot = true;
            else ConnectGrants.allowed = false;
            Thread.sleep(700);   // a stream has had its first comment by then
            gate.countDown();
            check(first.answer().status == 200, "the first is answered");
            Answer a = second.answer();
            check(a.status == (stream ? 200 : hot ? 503 : 401) && a.error != null && a.error.contains(hot ? "too hot" : "key changed")
                    && a.type.equals(hot ? "server_error" : "authentication_error") && e.runs.size() == 1, "refused after waiting: " + a.raw);
        }
    }

    private static void hungUp(boolean stream) throws Exception {
        Engine e = engine();
        CountDownLatch gate = new CountDownLatch(1);
        e.gates.put("first", gate);
        Call first = new Call(body("first", false));
        until(() -> e.runs.size() == 1, "the first runs");
        Call leaving = new Call(select("leaving", stream));
        until(() -> waiting() == 1, "it waits");
        leaving.socket.setSoLinger(true, 0);
        leaving.socket.close();
        check(leaving.ended() && waiting() == 0, "a caller that hung up leaves the queue");
        gate.countDown();
        first.answer();
        check(e.runs.size() == 1, "and is never answered");

        // One that leaves just before its turn: the queue has not looked since.
        Engine quick = engine();
        CountDownLatch open = new CountDownLatch(1);
        quick.gates.put("first", open);
        first = new Call(body("first", false));
        until(() -> quick.runs.size() == 1, "the first runs");
        leaving = new Call(body("leaving", stream));
        Thread.sleep(650);   // it was asked once, after half a second
        leaving.socket.close();
        open.countDown();
        first.answer();
        check(leaving.ended() && quick.runs.size() == 1, "nothing is generated for it");

        // One that never waited and leaves while the model chooses: no second reply, and the next caller is answered.
        for (boolean abrupt : new boolean[]{false, true}) {
            Engine choosing = engine().says("leaving", "find", "{\"path\": \"a b\"}");
            CountDownLatch chosen = new CountDownLatch(1);
            choosing.gates.put("leaving", chosen);
            leaving = new Call(select("leaving", stream));
            until(() -> choosing.runs.size() == 1, "the choice runs");
            if (abrupt) leaving.socket.setSoLinger(true, 0);
            leaving.socket.close();
            chosen.countDown();
            check(leaving.ended() && choosing.runs.size() == 1, "no second reply for a caller that left: " + choosing.order());
            check(waiting() == 0 && "ok".equals(new Call(body("next", stream)).answer().content), "the next one is answered");
        }
    }

    /** The engine can use a saved start only when the system message is the same to the last letter. */
    private static void sameList() throws Exception {
        for (boolean select : new boolean[]{false, true}) {
            Engine e = engine().says("one", "ok").says("two", "ok");
            for (String last : new String[]{"one", "two"}) {
                JSONObject b = select ? select(last, false) : tools(last, false);
                new Call(b.put("max_tokens", last.equals("one") ? 100 : 900)).answer();
            }
            check(e.runs.size() == 2 && e.runs.get(0).system().equals(e.runs.get(1).system()), "the same list");
        }
    }

    /** A long chat full of numbers without functions is cut to what fits: Qwen4 reads a digit as a token. */
    private static void longChat() throws Exception {
        engine();
        String models = new Call("GET /v1/models", "").all();
        JSONObject model = new JSONObject(models.substring(models.indexOf("\r\n\r\n") + 4)).getJSONArray("data").getJSONObject(0);
        int promised = model.getJSONObject("capabilities").getJSONObject("limits").getInt("max_prompt_tokens");
        check(model.getInt("context_length") == 4096 && model.getJSONObject("capabilities").getBoolean("tools") && promised == 1728, "the model's limits: " + models);
        for (int max : new int[]{256, 768, 2048}) {
            Engine e = engine();
            JSONObject b = body("start", false).put("max_tokens", max);
            for (int i = 0; i < 60; i++)
                b.getJSONArray("messages").put(new JSONObject().put("role", i % 2 == 0 ? "assistant" : "user")
                        .put("content", "On 2026-12-" + (10 + i % 20) + " item " + (1000 + i) + " cost 1249.90 euros, order 4711-2288-" + i + ", 17:45."));
            check(b.getJSONArray("messages").length() == 61, "the chat");
            check(new Call(b).answer().status == 200, "answered");
            int tokens = 0, estimated = 0;
            for (Object m : new JSONArray(e.runs.get(0).messages)) {
                String text = ((JSONObject) m).getString("content");
                int digits = text.replaceAll("[^0-9]", "").length();
                estimated += ChatContext.estimate((JSONObject) m);
                tokens += digits + (text.length() - digits + 2) / 3 + 8;
            }
            check(estimated <= promised && estimated > promised * 9 / 10, "what /v1/models says: " + estimated);
            check(tokens < 4096 - 256, "room in the engine's prompt at " + max + ": " + tokens);
        }
    }

    private static long promLong(String body, String metric) {
        for (String line : body.split("\n")) {
            if (line.startsWith(metric + " ")) return Long.parseLong(line.substring(metric.length() + 1).trim());
        }
        throw new AssertionError("missing metric " + metric + " in:\n" + body);
    }

    /** Read-only /metrics: requires Bearer key, non-blocking during generation, monotonic & privacy-clean. */
    private static void metricsEndpoint() throws Exception {
        Engine e = engine().says("secret-prompt-xyz", "one two three");
        ServerMode.thermal = 1;
        ServerMode.availMem = 1_234_567_890L;

        String unauthGet = new Call("GET /metrics", "", "").all();
        check(unauthGet.startsWith("HTTP/1.1 401 Unauthorized\r\n"), "unauth GET /metrics -> 401: " + unauthGet);
        String unauthPost = new Call("POST /metrics", "", "").all();
        check(unauthPost.startsWith("HTTP/1.1 401 Unauthorized\r\n"), "unauth POST /metrics -> 401: " + unauthPost);

        String beforeRaw = new Call("GET /metrics?foo=1", "").all();
        check(beforeRaw.startsWith("HTTP/1.1 200 OK\r\n")
                && beforeRaw.contains("Content-Type: text/plain; version=0.0.4; charset=utf-8\r\n"), "auth GET /metrics: " + beforeRaw);
        String before = beforeRaw.substring(beforeRaw.indexOf("\r\n\r\n") + 4);
        long ok0 = promLong(before, "tensorfold:requests_total{outcome=\"ok\"}");
        long err0 = promLong(before, "tensorfold:requests_total{outcome=\"error\"}");
        long can0 = promLong(before, "tensorfold:requests_total{outcome=\"cancelled\"}");
        long tok0 = promLong(before, "tensorfold:generation_tokens_total");
        check(promLong(before, "tensorfold:thermal_state") == 1, "thermal state exposed");
        check(promLong(before, "tensorfold:memory_available_bytes") == 1_234_567_890L, "available memory exposed");
        check(!before.contains("prompt_tokens_total"), "no fabricated prompt tokens");

        String postRaw = new Call("POST /metrics", "").all();
        check(postRaw.startsWith("HTTP/1.1 405 Method Not Allowed\r\n") && postRaw.contains("Allow: GET\r\n"), "POST /metrics -> 405");
        String badUnauth = new Call("GET /metrics/", "", "").all();
        check(badUnauth.startsWith("HTTP/1.1 401 Unauthorized\r\n"), "GET /metrics/ unauth -> 401");
        String badAuth = new Call("GET /metrics/", "").all();
        check(badAuth.startsWith("HTTP/1.1 404 Not Found\r\n"), "GET /metrics/ auth -> 404");

        // Scrape non-blockingly while one request runs and one waits in the queue.
        CountDownLatch gate = new CountDownLatch(1);
        e.gates.put("secret-prompt-xyz", gate);
        Call running = new Call(body("secret-prompt-xyz", false));
        until(() -> e.runs.size() == 1, "request is running");
        Call queued = new Call(body("queued-secret-abc", false));
        until(() -> waiting() == 1, "request is waiting");

        String liveRaw = new Call("GET /metrics", "").all();
        String live = liveRaw.substring(liveRaw.indexOf("\r\n\r\n") + 4);
        check(promLong(live, "tensorfold:requests_running") == 1, "live running=1: " + live);
        check(promLong(live, "tensorfold:requests_waiting") == 1, "live waiting=1: " + live);
        check(!live.contains("secret-prompt-xyz") && !live.contains("queued-secret-abc") && !live.contains("Bearer")
                && !live.contains("127.0.0.1"), "no prompts, keys, or caller IPs in /metrics");

        queued.socket.setSoLinger(true, 0);
        queued.socket.close();
        check(queued.ended() && waiting() == 0, "queued caller cancelled");
        gate.countDown();
        check(running.answer().status == 200, "running caller completed");

        ServerMode.hot = true;
        check(new Call(body("hot-call", false)).answer().status == 503, "too hot refused");
        ServerMode.hot = false;

        String afterRaw = new Call("GET /metrics", "").all();
        String after = afterRaw.substring(afterRaw.indexOf("\r\n\r\n") + 4);
        check(promLong(after, "tensorfold:requests_running") == 0, "after running=0");
        check(promLong(after, "tensorfold:requests_waiting") == 0, "after waiting=0");
        check(promLong(after, "tensorfold:requests_total{outcome=\"ok\"}") == ok0 + 1, "ok incremented");
        check(promLong(after, "tensorfold:requests_total{outcome=\"cancelled\"}") == can0 + 1, "cancelled incremented");
        check(promLong(after, "tensorfold:requests_total{outcome=\"error\"}") == err0 + 1, "error incremented");
        check(promLong(after, "tensorfold:generation_tokens_total") >= tok0 + 3, "generation tokens incremented: " + after);
        check(!after.contains("NaN") && !after.contains("Inf"), "finite numeric values only");
        ServerMode.thermal = -1;
        ServerMode.availMem = -1L;
    }
}
