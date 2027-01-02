package com.thinkoff.tensorfold;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * TensorFold Connect's API: OpenAI-compatible, on 127.0.0.1 only (other apps on this phone, never the network).
 * GET /v1/models and POST /v1/chat/completions (streamed or not). Each request carries the key LocalFrontier gave
 * that app on Allow (ConnectAccessActivity). One generation at a time, shared with the chat, which goes first: up to
 * EngineRuns.MAX_QUEUE requests wait in line, one more gets 503.
 */
final class ConnectServer {
    static final int PORT = 8765;
    private static final String QWEN4_ID = "qwen4-35b-a3b";

    /** The model that answers, by the name other apps see. */
    static String modelId(Context c) {
        ModelSpec m = ModelSpec.current(c);
        return m == ModelSpec.QWEN4 ? QWEN4_ID : m.id;
    }
    /** A caller may ask for replies up to the engine's limit; the prompt is fitted next to it (EngineSetup). */
    static final int DEFAULT_REPLY_TOKENS = 768, MAX_REPLY_TOKENS = EngineSetup.REPLY_ROOM;
    private static final String TAG = "TFConnect";

    private final Context app;
    private ServerSocket socket;
    private Thread acceptor;
    private boolean onNetwork;

    /** Answers given and the speed of the last one, for Server mode's notification. */
    static volatile int served;
    static volatile double lastTokensPerSecond;
    static volatile boolean serving;
    static final ConnectHttp.Metrics METRICS = new ConnectHttp.Metrics();
    /** Called after each answer (Server mode updates its notification). */
    volatile Runnable onServed;
    /** Called whenever Connect starts or finishes an engine turn (ChatActivity status bar). */
    static volatile Runnable onServingChanged;

    private static void setServing(boolean active) {
        if (serving == active) return;
        serving = active;
        Runnable r = onServingChanged;
        if (r != null) r.run();
    }

    // Service lifecycle calls are serialized on the main thread. Both services share one port.
    private static ConnectServer instance;
    private static int owners;

    static ConnectServer acquire(Context c) {
        if (instance == null) instance = new ConnectServer(c);
        owners++;
        return instance;
    }

    static void release() {
        if (--owners == 0) {
            instance.stop();
            instance = null;
        }
    }

    private ConnectServer(Context c) { app = c.getApplicationContext(); }

    // Headroom for 1 active run + 8 queued Connect calls + health checks and idle sockets.
    private static final ThreadPoolExecutor CALLS = new ThreadPoolExecutor(
            0, 24, 30, TimeUnit.SECONDS, new SynchronousQueue<>(), r -> new Thread(r, "tf-connect-call"));

    synchronized boolean running() { return socket != null && !socket.isClosed(); }

    /** Listens on 127.0.0.1 only, or also on the phone's network addresses while Server mode is on. */
    synchronized void start(boolean network) throws IOException {
        if (running() && onNetwork == network) return;
        stop();
        onNetwork = network;
        ServerSocket s = new ServerSocket();
        try {
            s.setReuseAddress(true);
            s.bind(new java.net.InetSocketAddress(network ? InetAddress.getByName("0.0.0.0") : InetAddress.getByName("127.0.0.1"), PORT), 8);
        } catch (IOException e) {
            s.close();
            throw e;
        }
        socket = s;
        acceptor = new Thread(() -> {
            while (!s.isClosed()) {
                try {
                    Socket client = s.accept();
                    try {
                        CALLS.execute(() -> serve(client));
                    } catch (RejectedExecutionException full) {
                        try (Socket rejected = client) {
                            rejected.getOutputStream().write(ConnectHttp.error(503, "server_error", "Too many connections."));
                        }
                    }
                } catch (IOException e) {
                    if (!s.isClosed()) Log.w(TAG, "accept: " + e.getMessage());
                }
            }
        }, "tf-connect");
        acceptor.start();
        Log.i(TAG, "listening on " + (network ? "all local addresses" : "127.0.0.1") + ":" + PORT);
    }

    synchronized void stop() {
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) { }
        }
        socket = null;
    }

    private void serve(Socket client) {
        try (Socket c = client) {
            c.setSoTimeout(15000);
            boolean remote = !c.getInetAddress().isLoopbackAddress();
            // Another device: only while Server mode is on, only from this phone's own Wi-Fi or Ethernet network or,
            // with Allow Tailscale on, the user's Tailscale network; never from mobile data or the internet.
            boolean lan = ConnectHttp.isLocalNetwork(c.getInetAddress())
                    && ServerMode.arrivedOnLocalNetwork(app, c.getLocalAddress());
            boolean tailnet = ServerMode.arrivedOnTailscale(app, c.getInetAddress(), c.getLocalAddress());
            if (remote && !(onNetwork && ServerMode.on(app) && (lan || tailnet))) {
                Log.i(TAG, "refused " + c.getInetAddress().getHostAddress() + " on " + c.getLocalAddress().getHostAddress()
                        + ": not from this phone's Wi-Fi or Tailscale network, or Server mode is off");
                return;
            }
            OutputStream out = c.getOutputStream();
            ConnectHttp.Request req;
            try {
                req = ConnectHttp.read(c.getInputStream());
            } catch (ConnectHttp.BadRequest e) {
                out.write(ConnectHttp.error(e.status, "invalid_request_error", e.getMessage()));
                return;
            }
            c.setSoTimeout(0);
            handle(req, c, out, remote ? c.getInetAddress().getHostAddress() : null);
            out.flush();
        } catch (IOException | RuntimeException e) {   // one bad call never closes the app
            Log.w(TAG, "call: " + e);
        }
    }

    /** remoteHost: the calling device's address when the call came over the network (Server mode), else null. */
    private void handle(ConnectHttp.Request req, Socket client, OutputStream out, String remoteHost) throws IOException {
        if (req.path.equals("/") || req.path.equals("/health")) {
            out.write(ConnectHttp.response(200, "{\"status\":\"ok\",\"service\":\"TensorFold Connect\"}"));
            return;
        }
        if (req.path.equals("/metrics")) {
            out.write(ConnectHttp.metricsResponse(req.method, this::metricsSnapshot));
            return;
        }
        // Apps on this phone use their own key; other devices (and anything else) use Server mode's key.
        String pkg;
        if (ServerMode.on(app) && ServerMode.keyMatches(app, req.bearer())) {
            pkg = "server " + (remoteHost == null ? "127.0.0.1" : remoteHost);
        } else {
            pkg = remoteHost == null ? ConnectGrants.packageFor(app, req.bearer()) : null;
        }
        if (pkg == null) {
            out.write(ConnectHttp.error(401, "authentication_error", remoteHost != null
                    ? "Send the key from LocalFrontier > Settings > Hardware > Computers and other phones as Authorization: Bearer <key>."
                    : "Ask LocalFrontier for access first (action app.localfrontier.connect.REQUEST_ACCESS) and send the key as Authorization: Bearer <key>."));
            return;
        }
        long created = System.currentTimeMillis() / 1000;
        if (req.path.equals("/v1/models")) {
            if (!req.method.equals("GET")) { out.write(ConnectHttp.error(405, "invalid_request_error", "Method not allowed.")); return; }
            // Without functions a prompt is cut to less than the context leaves: Qwen4 reads a digit as a whole token, and the
            // engine refuses what is over its limit. promptBudget is the same for every reply Connect allows.
            int maxCtx = EngineSetup.connectMaxCtx(app), maxPrompt = EngineSetup.promptBudget(MAX_REPLY_TOKENS);
            out.write(ConnectHttp.response(200, "{\"object\":\"list\",\"data\":[{\"id\":\"" + modelId(app)
                    + "\",\"object\":\"model\",\"created\":" + created + ",\"owned_by\":\"localfrontier\""
                    + ",\"context_length\":" + maxCtx + ",\"max_model_len\":" + maxCtx
                    + ",\"capabilities\":{\"text_generation\":true,\"tools\":true,\"limits\":{\"context_window\":" + maxCtx
                    + ",\"max_prompt_tokens\":" + maxPrompt
                    + "}}}]}"));
            return;
        }
        if (req.path.equals("/v1/chat/completions")) {
            if (!req.method.equals("POST")) { out.write(ConnectHttp.error(405, "invalid_request_error", "Method not allowed.")); return; }
            chat(req, client, out, pkg, remoteHost, created);
            return;
        }
        out.write(ConnectHttp.error(404, "invalid_request_error", "Not found. TensorFold Connect has GET /v1/models and POST /v1/chat/completions."));
    }

    private ConnectHttp.MetricsSnapshot metricsSnapshot() {
        String model = EngineSetup.modelPath(app);
        boolean loaded = EngineBridge.ready() && model != null && new java.io.File(model).isDirectory()
                && EngineSetup.gpuChecked(app);
        return METRICS.snapshot(
                modelId(app),
                loaded,
                EngineBridge.busy() ? 1 : 0,
                EngineBridge.RUNS.inLine(),
                ServerMode.availableMemoryBytes(app),
                ServerMode.thermalStatus(app)
        );
    }

    /** Why nothing can be answered for this caller now, or null. Asked again when its turn comes: it may have waited long. */
    private static final class Refusal {
        final int status;
        final String type, message;
        Refusal(int status, String type, String message) { this.status = status; this.type = type; this.message = message; }
    }

    private Refusal refusal(String bearer, String remoteHost) {
        boolean known = ServerMode.on(app) && ServerMode.keyMatches(app, bearer)
                || remoteHost == null && ConnectGrants.packageFor(app, bearer) != null;
        if (!known) return new Refusal(401, "authentication_error", "Server mode was turned off or the key changed while waiting.");
        String model = EngineSetup.modelPath(app);
        if (!EngineBridge.ready() || model == null || !new java.io.File(model).isDirectory())
            return new Refusal(503, "server_error", "The model is not installed in LocalFrontier yet.");
        if (ServerMode.tooHot(app))
            return new Refusal(503, "server_error", "The phone is too hot. Try again when it has cooled down.");
        // With Server mode on, the chat screen checks the GPU by itself when it opens (maybeAutoGpuSelfCheck).
        if (!EngineSetup.gpuChecked(app)) return new Refusal(503, "server_error", ServerMode.on(app)
                ? "Open LocalFrontier once and wait for its GPU check to finish. If this message stays, ask one question there."
                : "Open LocalFrontier and ask one question first, so it can check this phone's GPU.");
        return null;
    }

    private void chat(ConnectHttp.Request req, Socket client, OutputStream out, String pkg, String remoteHost, long created) throws IOException {
        JSONArray messages = new JSONArray();
        JSONArray sent;
        int maxTokens, budget, maxCtx;
        boolean stream;
        ConnectTools tools;
        try {
            JSONObject body = new JSONObject(req.bodyText());
            tools = new ConnectTools(body);
            Set<String> pending = new HashSet<>();
            JSONArray raw = body.getJSONArray("messages");
            if (raw.length() == 0) throw new IllegalArgumentException("messages must be a non-empty array.");
            for (int i = 0; i < raw.length(); i++) {
                JSONObject m = raw.getJSONObject(i);
                String role = m.getString("role");
                if (role.equals("developer")) role = "system";
                if (!role.equals("system") && !role.equals("user") && !role.equals("assistant") && !role.equals("tool")) continue;
                Object content = m.opt("content");
                String text;
                if (content instanceof String) {
                    text = (String) content;
                } else if (content instanceof JSONArray) {
                    StringBuilder b = new StringBuilder();
                    JSONArray parts = (JSONArray) content;
                    for (int k = 0; k < parts.length(); k++) {
                        JSONObject p = parts.getJSONObject(k);
                        if ("text".equals(p.optString("type"))) b.append(p.optString("text"));
                        else if ("image_url".equals(p.optString("type")))
                            throw new IllegalArgumentException("Images are not supported by TensorFold Connect yet.");
                    }
                    text = b.toString();
                } else {
                    text = "";
                }
                JSONObject message = new JSONObject().put("role", role).put("content", text);
                ConnectTools.history(m, message, pending);
                messages.put(message);
            }
            String last = messages.length() == 0 ? "" : messages.getJSONObject(messages.length() - 1).getString("role");
            if (!pending.isEmpty()) throw new IllegalArgumentException("Missing tool results.");
            if (!"user".equals(last) && !"tool".equals(last))
                throw new IllegalArgumentException("The last message must be from the user or a tool result.");
            maxTokens = ConnectHttp.replyTokens(body, DEFAULT_REPLY_TOKENS, MAX_REPLY_TOKENS);
            stream = body.optBoolean("stream", false);
            // The short-chat cap would discard much of the room needed for function schemas.
            // For tool requests reserve the requested reply and the usual 64 template tokens.
            maxCtx = EngineSetup.connectMaxCtx(app);
            budget = tools.enabled() ? maxCtx - maxTokens - 64 : EngineSetup.promptBudget(maxTokens);
            sent = tools.prepare(messages, budget);
        } catch (Exception e) {
            out.write(ConnectHttp.error(400, "invalid_request_error", e.getMessage() == null ? "Bad request body." : e.getMessage()));
            return;
        }
        Refusal now = refusal(req.bearer(), remoteHost);
        if (now != null) {
            METRICS.recordError();
            out.write(ConnectHttp.error(now.status, now.type, now.message));
            return;
        }
        String id = "chatcmpl-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        AtomicBoolean gone = new AtomicBoolean(false);
        ConnectHttp.StreamReply events = stream ? new ConnectHttp.StreamReply(out) : null;
        final EngineRuns.Run run = new EngineRuns.Run();
        Runnable disconnect = () -> {
            gone.set(true);
            EngineBridge.cancel(run);   // this answer only: a chat message may be waiting for the engine
        };
        Log.i(TAG, "request from " + pkg + ", " + sent.length() + " messages, max " + maxTokens + " tokens");
        Thread watch = whenGone(client, disconnect);
        final byte[] waitingComment = ": waiting\n\n".getBytes(StandardCharsets.UTF_8);
        final long[] lastCommentNs = {0};
        final boolean[] waited = {false};
        EngineRuns.WaitPoll waitPoll = () -> {
            waited[0] = true;
            if (hungUp(watch, gone)) return false;
            long t = System.nanoTime();
            if (stream && (lastCommentNs[0] == 0 || t - lastCommentNs[0] >= 1_000_000_000L)) {
                lastCommentNs[0] = t;
                try {
                    events.comment(waitingComment);
                } catch (IOException e) {
                    gone.set(true);
                    return false;
                }
            }
            return true;
        };
        final Refusal[] refused = {null};
        final String[] answering = {modelId(app)};
        ConnectAnswer answer = null;
        boolean[] asked = {false}, roleSent = {false}, recorded = {false};
        EngineRuns.Place place = new EngineRuns.Place();
        try {
            try {
                // Select mode writes twice. The app's own chat may go in between, but no other caller.
                answer = ConnectAnswer.of(tools, messages, sent, budget, maxTokens, stream, (prompt, limit) -> {
                    boolean again = asked[0];
                    asked[0] = true;
                    StringBuilder text = new StringBuilder();
                    int[] pieces = {0}, read = {-1};
                    long[] firstPieceNs = {0};
                    AtomicBoolean earlyStopped = new AtomicBoolean(false);
                    // One for each run: it may stop the engine only while this request has it.
                    ConnectHttp.Heartbeat heartbeat = stream && tools.enabled() ? new ConnectHttp.Heartbeat(events, disconnect) : null;
                    boolean ran;
                    try {
                        ran = EngineBridge.generateQueued(place, tools.select && !again, run, prompt.toString(),
                            () -> {
                                // Nothing is generated for a caller that left in the last moment of its wait, or while the
                                // model chose the function.
                                if ((waited[0] || again) && !waitPoll.alive()) return null;
                                refused[0] = refusal(req.bearer(), remoteHost);
                                if (refused[0] != null) return null;
                                answering[0] = modelId(app);
                                EngineSetup.apply(app, EngineSetup.fastModeOn(app), limit, maxCtx);
                                setServing(true);
                                if (heartbeat != null) heartbeat.start();
                                return EngineSetup.modelPath(app);
                            }, delta -> {
                                if (gone.get() || earlyStopped.get()) return;
                                // The engine calls back with the whole answer so far (the chat screen replaces its text each time), so
                                // only the part after what was already sent is new.
                                // A half-written emoji at the end waits for its other bytes: sent now, the caller would keep the broken character.
                                String full = SpeechText.streamed(delta);
                                // A token that is not in the text, such as Qwen4's own </tool_call>.
                                boolean hidden = delta.length == read[0];
                                read[0] = delta.length;
                                String piece = full.startsWith(text.toString()) ? full.substring(text.length()) : "";
                                text.setLength(0);
                                text.append(full);
                                if (pieces[0]++ == 0) firstPieceNs[0] = System.nanoTime();
                                if (tools.enabled() && tools.shouldStopEarly(full, hidden)) {
                                    earlyStopped.set(true);
                                    EngineBridge.cancel(run);   // never in select mode, which may write once more
                                    return;
                                }
                                // A half-written function call is not safe to run or show: with tools the reply waits until it is whole.
                                if (stream && !tools.enabled() && !piece.isEmpty()) {
                                    try {
                                        events.start();
                                        boolean includeRole = !roleSent[0];
                                        roleSent[0] = true;
                                        out.write(ConnectHttp.event(chunk(id, created, piece, null, includeRole)));
                                        out.flush();
                                    } catch (IOException e) {
                                        disconnect.run();   // the caller closed the connection: stop answering
                                        return;
                                    }
                                }
                            }, () -> {
                                if (pieces[0] > 0) METRICS.addGenerationTokens(pieces[0]);
                                setServing(false);
                                if (heartbeat != null) heartbeat.finish();
                            }, waitPoll);
                    } finally {
                        if (heartbeat != null) awaitWriter(heartbeat);
                    }
                    if (!ran) return null;
                    // A chosen name is a word or two, too short to measure.
                    if (pieces[0] > 1 && (again || !tools.select)) {
                        long elapsedNs = System.nanoTime() - firstPieceNs[0];
                        if (elapsedNs > 0) {
                            double tps = (pieces[0] - 1) / (elapsedNs / 1e9);
                            if (Double.isFinite(tps) && tps > 0) {
                                lastTokensPerSecond = tps;
                                METRICS.recordDecodeTps(tps);
                            }
                        }
                    }
                    return new ConnectAnswer.Reply(text.toString(), pieces[0], !earlyStopped.get() && run.cut(), earlyStopped.get());
                });
            } catch (UncheckedIOException e) {
                throw e.getCause();
            } catch (Exception e) {   // also a JSONException, which is checked on Android only
                // Not enough memory, or a model file missing or damaged: this call fails, the app stays open.
                Log.w(TAG, "engine: " + e.getMessage());
            } finally {
                EngineBridge.leave(place);
            }
            if (gone.get()) {
                recorded[0] = true;
                METRICS.recordCancelled();
                return;
            }
            if (refused[0] != null) {
                recorded[0] = true;
                METRICS.recordError();
                if (stream) events.fail(refused[0].status, refused[0].type, refused[0].message);
                else out.write(ConnectHttp.error(refused[0].status, refused[0].type, refused[0].message));
                return;
            }
            if (answer == null || answer.status == 503) {
                recorded[0] = true;
                METRICS.recordError();
                String message = answer != null ? answer.error
                        : "LocalFrontier could not answer: the model did not run. Close other apps and try again, or open LocalFrontier to check the model.";
                if (stream) events.fail(message);
                else out.write(ConnectHttp.error(503, "server_error", message));
                return;
            }
            served++;
            Runnable r = onServed;
            if (r != null) r.run();
            if (answer.status != 200) {
                recorded[0] = true;
                METRICS.recordError();
                if (stream) {
                    events.start();
                    events.fail(answer.error);
                } else {
                    out.write(ConnectHttp.error(answer.status, "server_error", answer.error));
                }
                return;
            }
            recorded[0] = true;
            METRICS.recordOk();
        } finally {
            if (!recorded[0]) {
                if (gone.get()) METRICS.recordCancelled();
                else METRICS.recordError();
            }
        }
        JSONObject call = answer.call;
        String reply = answer.content, finish = answer.finish;
        // Not an OpenAI field: select mode's word that no function fits.
        String skipped = answer.skipped ? "\"tool_selection\":\"" + ConnectTools.SKIP + "\"," : "";
        if (stream) {
            events.start();
            if (call != null) {
                // call already carries "role":"assistant"; emit it once.
                out.write(ConnectHttp.event(event(id, created, call.toString(), null)));
            } else if (tools.enabled()) {
                boolean includeRole = !roleSent[0];
                roleSent[0] = true;
                out.write(ConnectHttp.event(chunk(id, created, reply, null, includeRole)));
            }
            String end = chunk(id, created, null, finish, false);
            out.write(ConnectHttp.event("{" + skipped + end.substring(1)));
            out.write(ConnectHttp.DONE);
        } else {
            String message = call != null ? call.toString()
                    : "{\"role\":\"assistant\",\"content\":" + ConnectHttp.quote(reply) + "}";
            String json = "{" + skipped + "\"id\":\"" + id + "\",\"object\":\"chat.completion\",\"created\":" + created + ",\"model\":\"" + answering[0]
                    + "\",\"choices\":[{\"index\":0,\"message\":" + message + ",\"finish_reason\":\"" + finish
                    + "\"}],\"usage\":{\"completion_tokens\":" + answer.tokens + "}}";
            out.write(ConnectHttp.response(200, json));
        }
        Log.i(TAG, "answered " + pkg + ", " + answer.tokens + " pieces, " + finish);
    }

    /**
     * Runs once the caller has closed the connection. A caller that wants the whole answer at once is written to only
     * at the end: without this the phone wrote the rest for nobody, and the chat waited for it (142 s, 24 Dec 2026).
     * The thread ends with the connection, which serve() closes after every call.
     */
    private static Thread whenGone(Socket client, Runnable stop) {
        Thread t = new Thread(() -> {
            byte[] rest = new byte[256];
            try {
                java.io.InputStream in = client.getInputStream();
                while (in.read(rest) >= 0) { }
            } catch (IOException ignored) {
            }
            stop.run();
        }, "connect-gone");
        t.setDaemon(true);
        t.start();
        return t;
    }

    /** A connection closed a moment ago has woken the watching thread already: it gets the time to say so. */
    private static boolean hungUp(Thread watch, AtomicBoolean gone) {
        try {
            if (!gone.get()) watch.join(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return gone.get();
    }

    /** Until the last waiting line is written, so that nothing else is written into the middle of it. */
    private static void awaitWriter(ConnectHttp.Heartbeat heartbeat) {
        try {
            heartbeat.awaitWriter();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String chunk(String id, long created, String delta, String finish, boolean includeRole) {
        if (delta == null) return event(id, created, "{}", finish);
        String body = includeRole
                ? "{\"role\":\"assistant\",\"content\":" + ConnectHttp.quote(delta) + "}"
                : "{\"content\":" + ConnectHttp.quote(delta) + "}";
        return event(id, created, body, finish);
    }

    private String event(String id, long created, String delta, String finish) {
        return "{\"id\":\"" + id + "\",\"object\":\"chat.completion.chunk\",\"created\":" + created + ",\"model\":\"" + modelId(app)
                + "\",\"choices\":[{\"index\":0,\"delta\":" + delta
                + ",\"finish_reason\":" + (finish == null ? "null" : "\"" + finish + "\"") + "}]}";
    }
}
