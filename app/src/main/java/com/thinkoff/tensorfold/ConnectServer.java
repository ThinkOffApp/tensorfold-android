package com.thinkoff.tensorfold;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.net.SocketTimeoutException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * TensorFold Connect's API: OpenAI-compatible, on 127.0.0.1 only (other apps on this phone, never the network).
 * GET /v1/models and POST /v1/chat/completions (streamed or not). Each request carries the key LocalFrontier gave
 * that app on Allow (ConnectAccessActivity). One generation at a time, shared with the chat: while the model is
 * answering, a request gets 503 "busy".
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
    /** Called after each answer (Server mode updates its notification). */
    volatile Runnable onServed;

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
            handle(c, req, out, remote ? c.getInetAddress().getHostAddress() : null);
            out.flush();
        } catch (IOException | RuntimeException e) {   // one bad call never closes the app
            Log.w(TAG, "call: " + e);
        }
    }

    /** remoteHost: the calling device's address when the call came over the network (Server mode), else null. */
    private void handle(Socket client, ConnectHttp.Request req, OutputStream out, String remoteHost) throws IOException {
        if (req.path.equals("/") || req.path.equals("/health")) {
            out.write(ConnectHttp.response(200, "{\"status\":\"ok\",\"service\":\"TensorFold Connect\"}"));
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
                    ? "Send the key from LocalFrontier > Settings > Server mode as Authorization: Bearer <key>."
                    : "Ask LocalFrontier for access first (action app.localfrontier.connect.REQUEST_ACCESS) and send the key as Authorization: Bearer <key>."));
            return;
        }
        long created = System.currentTimeMillis() / 1000;
        if (req.path.equals("/v1/models")) {
            if (!req.method.equals("GET")) { out.write(ConnectHttp.error(405, "invalid_request_error", "Method not allowed.")); return; }
            out.write(ConnectHttp.response(200, "{\"object\":\"list\",\"data\":[{\"id\":\"" + modelId(app)
                    + "\",\"object\":\"model\",\"created\":" + created + ",\"owned_by\":\"localfrontier\"}]}"));
            return;
        }
        if (req.path.equals("/v1/chat/completions")) {
            if (!req.method.equals("POST")) { out.write(ConnectHttp.error(405, "invalid_request_error", "Method not allowed.")); return; }
            chat(client, req, out, pkg, remoteHost, created);
            return;
        }
        out.write(ConnectHttp.error(404, "invalid_request_error", "Not found. TensorFold Connect has GET /v1/models and POST /v1/chat/completions."));
    }

    private String checkCaller(String bearer, String remoteHost) {
        if (ServerMode.on(app) && ServerMode.keyMatches(app, bearer)) {
            return "server " + (remoteHost == null ? "127.0.0.1" : remoteHost);
        }
        return remoteHost == null ? ConnectGrants.packageFor(app, bearer) : null;
    }

    private void chat(Socket client, ConnectHttp.Request req, OutputStream out, String pkg, String remoteHost, long created) throws IOException {
        JSONArray messages = new JSONArray();
        JSONArray sent;
        int maxTokens;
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
                throw new IllegalArgumentException("Expected a user message or a tool result.");
            int asked = body.has("max_completion_tokens") ? body.getInt("max_completion_tokens") : body.optInt("max_tokens", DEFAULT_REPLY_TOKENS);
            maxTokens = Math.max(1, Math.min(asked, MAX_REPLY_TOKENS));
            stream = body.optBoolean("stream", false);
            // The short-chat cap would discard much of the room needed for function schemas.
            // For tool requests reserve the requested reply and the usual 64 template tokens.
            int budget = tools.enabled() ? EngineSetup.MAX_CTX - maxTokens - 64 : EngineSetup.promptBudget(maxTokens);
            sent = tools.prepare(messages, budget);
        } catch (Exception e) {
            out.write(ConnectHttp.error(400, "invalid_request_error", e.getMessage() == null ? "Bad request body." : e.getMessage()));
            return;
        }
        String model = EngineSetup.modelPath(app);
        if (!EngineBridge.ready() || model == null || !new java.io.File(model).isDirectory()) {
            out.write(ConnectHttp.error(503, "server_error", "The model is not installed in LocalFrontier yet."));
            return;
        }
        if (ServerMode.tooHot(app)) {
            out.write(ConnectHttp.error(503, "server_error", "The phone is too hot. Try again when it has cooled down."));
            return;
        }
        if (!EngineSetup.gpuChecked(app)) {
            // With Server mode on, the chat screen checks the GPU by itself when it opens (maybeAutoGpuSelfCheck).
            out.write(ConnectHttp.error(503, "server_error", ServerMode.on(app)
                    ? "Open LocalFrontier once and wait for its GPU check to finish. If this message stays, ask one question there."
                    : "Open LocalFrontier and ask one question first, so it can check this phone's GPU."));
            return;
        }
        String id = "chatcmpl-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        StringBuilder text = new StringBuilder();
        int[] pieces = {0};
        long[] firstPieceNs = {0};
        AtomicBoolean gone = new AtomicBoolean(false);
        AtomicLong activeRunId = new AtomicLong(0);
        ConnectHttp.StreamReply events = stream ? new ConnectHttp.StreamReply(out) : null;
        Runnable disconnect = () -> {
            gone.set(true);
            EngineBridge.stopRun(activeRunId.get());
        };
        ConnectHttp.Heartbeat heartbeat = stream && tools.enabled() ? new ConnectHttp.Heartbeat(events, disconnect) : null;
        final byte[] waitingComment = ": waiting\n\n".getBytes(StandardCharsets.UTF_8);
        final long[] lastCommentNs = {0};
        EngineBridge.WaitPoll waitPoll = () -> {
            if (gone.get()) return false;
            if (stream) {
                long now = System.nanoTime();
                if (now - lastCommentNs[0] >= 1_000_000_000L) {
                    lastCommentNs[0] = now;
                    try {
                        events.comment(waitingComment);
                    } catch (IOException e) {
                        gone.set(true);
                        return false;
                    }
                }
                return true;
            }
            try {
                client.setSoTimeout(1);
                int b = client.getInputStream().read();
                if (b == -1) {
                    gone.set(true);
                    return false;
                }
                return true;
            } catch (SocketTimeoutException stillOpen) {
                return true;
            } catch (IOException e) {
                gone.set(true);
                return false;
            } finally {
                try { client.setSoTimeout(0); } catch (IOException ignored) { }
            }
        };
        Log.i(TAG, "request from " + pkg + ", " + sent.length() + " messages, max " + maxTokens + " tokens");
        final int replyTokens = maxTokens;
        final String bearer = req.bearer();
        final int[] refusalStatus = {503};
        final String[] refusalType = {"server_error"};
        final String[] refusalMessage = {null};
        final String[] activeModelId = {modelId(app)};
        boolean ran = false;
        String failed = null;
        try {
            ran = EngineBridge.generateQueued(sent.toString(),
                () -> {
                    // Re-check auth, thermal state, GPU verdict, and active model once our turn arrives.
                    if (checkCaller(bearer, remoteHost) == null) {
                        refusalStatus[0] = 401;
                        refusalType[0] = "authentication_error";
                        refusalMessage[0] = "Server mode was turned off or the key changed while waiting.";
                        return null;
                    }
                    String currentModel = EngineSetup.modelPath(app);
                    if (!EngineBridge.ready() || currentModel == null || !new java.io.File(currentModel).isDirectory()) {
                        refusalStatus[0] = 503;
                        refusalType[0] = "server_error";
                        refusalMessage[0] = "The model is not installed in LocalFrontier yet.";
                        return null;
                    }
                    if (ServerMode.tooHot(app)) {
                        refusalStatus[0] = 503;
                        refusalType[0] = "server_error";
                        refusalMessage[0] = "The phone is too hot. Try again when it has cooled down.";
                        return null;
                    }
                    if (!EngineSetup.gpuChecked(app)) {
                        refusalStatus[0] = 503;
                        refusalType[0] = "server_error";
                        refusalMessage[0] = ServerMode.on(app)
                                ? "Open LocalFrontier once and wait for its GPU check to finish. If this message stays, ask one question there."
                                : "Open LocalFrontier and ask one question first, so it can check this phone's GPU.";
                        return null;
                    }
                    activeModelId[0] = modelId(app);
                    EngineSetup.apply(app, EngineSetup.fastModeOn(app), replyTokens);
                    if (heartbeat != null) heartbeat.start();
                    return currentModel;
                }, delta -> {
                    if (gone.get()) return;
                    // The engine calls back with the whole answer so far (the chat screen replaces its text each time), so
                    // only the part after what was already sent is new.
                    String full = new String(delta, StandardCharsets.UTF_8);
                    String piece = full.startsWith(text.toString()) ? full.substring(text.length()) : "";
                    text.setLength(0);
                    text.append(full);
                    if (pieces[0]++ == 0) firstPieceNs[0] = System.nanoTime();
                    // A partial function block is not safe to dispatch or display. Hold tool-enabled
                    // replies until we know whether to emit content or a structured tool call.
                    if (stream && !tools.enabled() && !piece.isEmpty()) {
                        try {
                            events.start();
                            out.write(ConnectHttp.event(chunk(id, created, piece, null)));
                            out.flush();
                        } catch (IOException e) {
                            disconnect.run();
                        }
                    }
                }, heartbeat == null ? null : heartbeat::finish, waitPoll, gone, activeRunId);
        } catch (RuntimeException e) {
            // Not enough memory, or a model file missing or damaged: this call fails, the app stays open.
            Log.w(TAG, "engine: " + e.getMessage());
            failed = "LocalFrontier could not answer: the model did not run. Close other apps and try again, or open LocalFrontier to check the model.";
        }
        if (heartbeat != null) heartbeat.awaitWriter();
        if (gone.get()) return;
        if (!ran) {
            String message = refusalMessage[0] != null ? refusalMessage[0]
                    : (failed != null ? failed : "The server queue is full. Try again in a moment.");
            int status = refusalMessage[0] != null ? refusalStatus[0] : 503;
            String type = refusalMessage[0] != null ? refusalType[0] : "server_error";
            if (stream) events.fail(message);
            else out.write(ConnectHttp.error(status, type, message));
            return;
        }
        final String usedModelId = activeModelId[0];
        if (pieces[0] > 1) lastTokensPerSecond = (pieces[0] - 1) / ((System.nanoTime() - firstPieceNs[0]) / 1e9);
        served++;
        Runnable r = onServed;
        if (r != null) r.run();
        String finish = pieces[0] >= maxTokens ? "length" : "stop";
        String reply = text.toString();
        JSONObject call = tools.enabled() && finish.equals("stop") ? tools.parse(reply, stream) : null;
        if (call != null) finish = "tool_calls";
        // A length stop is recoverable even for required calls. Never dispatch a partial
        // block or expose it as text in either the JSON response or the buffered SSE delta.
        if (tools.enabled() && finish.equals("length")) {
            reply = ConnectTools.truncatedContent(reply);
        } else if (call == null && tools.enabled() && (tools.required || ConnectTools.hasMarkup(reply))) {
            String message = "The model did not produce a valid single function call.";
            if (stream) {
                events.start();
                events.fail(message);
            } else {
                out.write(ConnectHttp.error(500, "server_error", message));
            }
            return;
        }
        if (stream) {
            events.start();
            if (call != null) {
                out.write(ConnectHttp.event(event(id, created, call.toString(), null)));
            } else if (tools.enabled()) {
                out.write(ConnectHttp.event(chunk(id, created, reply, null)));
            }
            out.write(ConnectHttp.event(chunk(id, created, null, finish)));
            out.write(ConnectHttp.DONE);
        } else {
            String message = call != null ? call.toString()
                    : "{\"role\":\"assistant\",\"content\":" + ConnectHttp.quote(reply) + "}";
            String json = "{\"id\":\"" + id + "\",\"object\":\"chat.completion\",\"created\":" + created + ",\"model\":\"" + usedModelId
                    + "\",\"choices\":[{\"index\":0,\"message\":" + message + ",\"finish_reason\":\"" + finish
                    + "\"}],\"usage\":{\"completion_tokens\":" + pieces[0] + "}}";
            out.write(ConnectHttp.response(200, json));
        }
        Log.i(TAG, "answered " + pkg + ", " + pieces[0] + " pieces, " + finish);
    }

    private String chunk(String id, long created, String delta, String finish) {
        return event(id, created, delta == null ? "{}" : "{\"content\":" + ConnectHttp.quote(delta) + "}", finish);
    }

    private String event(String id, long created, String delta, String finish) {
        return "{\"id\":\"" + id + "\",\"object\":\"chat.completion.chunk\",\"created\":" + created + ",\"model\":\"" + modelId(app)
                + "\",\"choices\":[{\"index\":0,\"delta\":" + delta
                + ",\"finish_reason\":" + (finish == null ? "null" : "\"" + finish + "\"") + "}]}";
    }
}
