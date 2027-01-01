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
    static volatile boolean serving;
    static volatile Runnable onServingChanged;

    private static void setServing(boolean active) {
        if (serving == active) return;
        serving = active;
        Runnable r = onServingChanged;
        if (r != null) r.run();
    }

    static final int PORT = 8765;
    private static final String QWEN4_ID = "qwen4-35b-a3b";

    /** The model that answers, by the name other apps see. */
    private static boolean binaryThinking(ModelSpec spec) {
        return spec == ModelSpec.LFM3_1_7B || spec == ModelSpec.MINICPM5_15B;
    }

    static String modelId(Context c) {
        return ModelSpec.current(c).isQwen4() ? profileId(EngineSetup.coderMode(c)) : ModelSpec.current(c).id;
    }

    static String profileId(boolean coder) { return coder ? "qwen4-coder" : "qwen4-chat"; }

    static boolean selectCoder(String id, boolean enabled) {
        if (id.equals(profileId(false))) return false;
        if (id.equals(profileId(true)) && !enabled)
            throw new IllegalArgumentException("Enable Coder in LocalFrontier to use qwen4-coder.");
        if (id.isEmpty() || id.equals(profileId(true)) || id.equals(QWEN4_ID)
                || id.equals("qwen4") || id.equals("qwen4-listed")) return enabled;
        throw new IllegalArgumentException("Unknown model. Select a model from /v1/models.");
    }

    static JSONObject modelInfo(Context context) throws org.json.JSONException {
        return modelInfo(context, EngineSetup.coderMode(context));
    }

    private static JSONObject modelInfo(Context context, boolean coder) throws org.json.JSONException {
        boolean qwen = ModelSpec.current(context).isQwen4();
        ChatOptions options = EngineSetup.connectOptions(context, coder);
        int reply = qwen ? options.replyLimit() : EngineSetup.replyLimit(context, MAX_REPLY_TOKENS);
        JSONObject info = new JSONObject().put("id", qwen ? profileId(coder) : modelId(context))
                .put("context_length", qwen ? options.context : EngineSetup.contextTokens(context))
                .put("max_output_tokens", reply)
                .put("default_prompt_tokens", qwen ? options.promptBudget(reply) : EngineSetup.promptBudget(context, reply))
                .put("max_input_tokens", qwen ? options.promptBudget(1) : EngineSetup.promptBudget(context, 1))
                .put("profile", coder ? "coder" : "chat")
                .put("default_max_tokens", reply)
                .put("max_request_bytes", ConnectHttp.MAX_BODY)
                .put("max_header_bytes", ConnectHttp.MAX_HEAD)
                .put("supports_tools", true).put("supports_parallel_tool_calls", qwen);
        if (qwen && coder) info.put("default_system_prompt", "coder_if_missing");
        if (binaryThinking(ModelSpec.current(context)))
            info.put("supports_enable_thinking", true).put("default_enable_thinking", false);
        if (qwen) info.put("reasoning_efforts", new JSONArray(AgentRpc.EFFORTS))
                .put("default_reasoning_effort", defaultEffort(context, coder))
                .put("max_discovery_calls", DISCOVERY_LIMIT);
        int contextLength = info.getInt("context_length");
        info.put("max_model_len", contextLength).put("capabilities", new JSONObject()
                .put("text_generation", true).put("tools", true)
                .put("limits", new JSONObject().put("context_window", contextLength)
                        .put("max_prompt_tokens", info.getInt("default_prompt_tokens"))));
        return info;
    }

    private static String defaultEffort(Context context, boolean coder) {
        String effort = EngineSetup.effort(context, coder).toLowerCase(java.util.Locale.ROOT);
        return AgentRpc.EFFORTS.contains(effort) ? effort : "high";
    }

    /** A caller may ask for replies up to the engine's limit; the prompt is fitted next to it (EngineSetup). */
    static final int DEFAULT_REPLY_TOKENS = EngineSetup.MAX_REPLY, MAX_REPLY_TOKENS = EngineSetup.MAX_REPLY;
    private static final int DISCOVERY_LIMIT = 4;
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
                    if (!s.isClosed()) Log.w(TAG, "accept failed", e);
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
            Log.w(TAG, "Connect call failed", e);
        }
    }

    /** remoteHost: the calling device's address when the call came over the network (Server mode), else null. */
    private void handle(ConnectHttp.Request req, Socket client, OutputStream out, String remoteHost) throws IOException {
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
                    ? "Send the key from LocalFrontier > Settings > Hardware > Computers and other phones as Authorization: Bearer <key>."
                    : "Ask LocalFrontier for access first (action app.localfrontier.connect.REQUEST_ACCESS) and send the key as Authorization: Bearer <key>."));
            return;
        }
        long created = System.currentTimeMillis() / 1000;
        if (req.path.equals("/v1/models")) {
            if (!req.method.equals("GET")) { out.write(ConnectHttp.error(405, "invalid_request_error", "Method not allowed.")); return; }
            try {
                JSONArray models = new JSONArray();
                if (EngineSetup.coderMode(app)) models.put(modelInfo(app, true));
                models.put(modelInfo(app, false));
                for (int i = 0; i < models.length(); i++)
                    models.getJSONObject(i).put("object", "model").put("created", created)
                            .put("owned_by", "localfrontier");
                out.write(ConnectHttp.response(200, new JSONObject().put("object", "list")
                        .put("data", models).toString()));
            } catch (org.json.JSONException invalid) {
                throw new IOException(invalid);
            }
            return;
        }
        if (req.path.equals("/v1/systemone")) {
            if (!req.method.equals("POST")) { out.write(ConnectHttp.error(405,"invalid_request_error","POST required.")); return; }
            systemOne(req,out);
            return;
        }
        if (req.path.equals("/v1/chat/completions")) {
            if (!req.method.equals("POST")) { out.write(ConnectHttp.error(405, "invalid_request_error", "Method not allowed.")); return; }
            chat(req, client, out, pkg, remoteHost, created);
            return;
        }
        out.write(ConnectHttp.error(404, "invalid_request_error", "Not found. TensorFold Connect has GET /v1/models and POST /v1/chat/completions."));
    }

    private void systemOne(ConnectHttp.Request req,OutputStream out)throws IOException{
        String model=EngineSetup.modelPath(app);
        if (ServerMode.tooHot(app)) { out.write(ConnectHttp.thermalError()); return; }
        if(PhoneLab.active.get() || ModelSpec.current(app)!=ModelSpec.QWEN4 || model==null ||
                !new java.io.File(model).isDirectory() || !EngineSetup.gpuChecked(app)){
            out.write(ConnectHttp.error(503,"server_error","Qwen4 is unavailable or busy."));
            return;
        }
        String state,instructions,criteria;
        int budget;
        try{
            JSONObject body=new JSONObject(req.bodyText());
            JSONObject questions=body.getJSONObject("questions"),q=questions.getJSONObject("decision");
            JSONObject options=q.getJSONObject("criteria");
            state=body.getString("state");
            instructions=q.optString("instructions","");
            budget=body.optInt("think_budget",0);
            if(body.length()!=(body.has("think_budget")?3:2) || !(body.get("state") instanceof String)
                    || body.has("think_budget") && !(body.get("think_budget") instanceof Integer)
                    || budget<0 || budget>32 || questions.length()!=1 || !q.getString("type").equals("choice")
                    || q.length()!=(q.has("instructions")?3:2) || q.has("instructions") && !(q.get("instructions") instanceof String)
                    || options.length()!=3 || !(options.get("A") instanceof String) || !(options.get("B") instanceof String)
                    || !(options.get("C") instanceof String) || body.toString().length()>2048)throw new IllegalArgumentException();
            criteria=options.toString();
        }catch(Exception invalid){
            out.write(ConnectHttp.error(400,"invalid_request_error","Use state, one decision choice with A/B/C criteria and optional think_budget 0..32."));
            return;
        }
        String response;
        try{
            CalloTurn turn=new CalloTurn(app,96,(request,capture)->{
                if(!EngineBridge.tryGenerate(model,request,()->EngineSetup.apply(app,EngineSetup.fastModeOn(app),96),capture))
                    throw new IllegalStateException("busy");
            },PhoneLab.active::get);
            turn.budget=budget;
            turn.allowInterrupt=ModelSpec.current(app)==ModelSpec.QWEN4 && EngineSetup.fastModeOn(app);
            response=new JSONObject(turn.scorer.read(state,instructions,criteria)).getJSONObject("response").toString();
        }catch(Exception | LinkageError unavailable){
            out.write(ConnectHttp.error(503,"server_error","Decision unavailable. Check engine and prompt length."));
            return;
        }
        out.write(ConnectHttp.response(200,response));
    }

    /** Why nothing can be answered for this caller now, or null. Asked again when its turn comes: it may have waited long. */
    private static final class Refusal {
        final int status;
        final String type, message;
        final boolean thermal;
        Refusal(int status, String type, String message) { this(status, type, message, false); }
        Refusal(int status, String type, String message, boolean thermal) { this.status = status; this.type = type; this.message = message; this.thermal = thermal; }
    }

    private Refusal refusal(String bearer, String remoteHost) {
        boolean known = ServerMode.on(app) && ServerMode.keyMatches(app, bearer)
                || remoteHost == null && ConnectGrants.packageFor(app, bearer) != null;
        if (!known) return new Refusal(401, "authentication_error", "Server mode was turned off or the key changed while waiting.");
        String model = EngineSetup.modelPath(app);
        if (!EngineBridge.ready() || model == null || !new java.io.File(model).isDirectory())
            return new Refusal(503, "server_error", "The model is not installed in LocalFrontier yet.");
        if (ServerMode.tooHot(app))
            return new Refusal(503, "server_error", "The phone is too hot. Try again when it has cooled down.", true);
        // With Server mode on, the chat screen checks the GPU by itself when it opens (maybeAutoGpuSelfCheck).
        if (!EngineSetup.gpuChecked(app)) return new Refusal(503, "server_error", EngineSetup.gpuGateMessage(app));
        return null;
    }

    /** One socket owns a queue position and a succession of individually cancellable runs. */
    private final class RequestTurn implements AutoCloseable {
        final EngineRuns.Place place = new EngineRuns.Place();
        final AtomicBoolean gone = new AtomicBoolean();
        final ConnectHttp.StreamReply events;
        final String bearer, remoteHost, model;
        ConnectTranscript transcript;
        void progress(String full) {
            if (transcript != null) transcript.response = "Generating · " + full.length() + " characters";
        }
        void error(String message) {
            if (transcript != null) transcript.response = "Error · " + message;
        }
        final Thread watch;
        volatile EngineRuns.Run active;
        Refusal refused;
        long lastComment;

        RequestTurn(Socket socket, String bearer, String remoteHost, String model, ConnectHttp.StreamReply events) {
            this.bearer = bearer;
            this.remoteHost = remoteHost;
            this.model = model;
            this.events = events;
            watch = whenGone(socket, this::disconnect);
        }

        void disconnect() {
            gone.set(true);
            EngineBridge.cancel(active);
        }

        boolean waiting() {
            if (hungUp(watch, gone)) return false;
            long now = System.nanoTime();
            if (events != null && (lastComment == 0 || now - lastComment >= 1_000_000_000L)) {
                lastComment = now;
                try {
                    events.comment(": waiting\n\n".getBytes(StandardCharsets.UTF_8));
                } catch (IOException closed) {
                    disconnect();
                    return false;
                }
            }
            return true;
        }

        boolean generate(String input, Runnable setup, EngineBridge.Stream sink, boolean buffered, boolean keep)
                throws IOException {
            EngineRuns.Run run = new EngineRuns.Run();
            active = run;
            ConnectHttp.Heartbeat heartbeat = events != null && buffered
                    ? new ConnectHttp.Heartbeat(events, this::disconnect) : null;
            try {
                if (gone.get()) return false;
                return EngineBridge.generateQueued(place, keep, run, input, () -> {
                    if (hungUp(watch, gone)) return null;
                    refused = refusal(bearer, remoteHost);
                    if (refused == null && !model.equals(EngineSetup.modelPath(app)))
                        refused = new Refusal(503, "server_error", "The selected model changed while waiting. Retry.");
                    if (refused != null) return null;
                    setup.run();
                    setServing(true);
                    if (heartbeat != null) heartbeat.start();
                    return model;
                }, sink, () -> {
                    setServing(false);
                    if (heartbeat != null) heartbeat.finish();
                }, this::waiting);
            } finally {
                active = null;
                if (heartbeat != null) heartbeat.awaitWriter();
            }
        }

        boolean unavailable(OutputStream out) throws IOException {
            if (gone.get()) { error("Disconnected"); return true; }
            if (refused == null) return false;
            error(refused.message);
            if (events != null) {
                if (refused.thermal) events.failThermal();
                else events.fail(refused.status, refused.type, refused.message);
            } else out.write(refused.thermal ? ConnectHttp.thermalError() : ConnectHttp.error(refused.status, refused.type, refused.message));
            return true;
        }

        public void close() { EngineBridge.leave(place); }
    }

    private static void chatError(ConnectTranscript transcript, OutputStream out, int status, String type, String message) throws IOException {
        if (transcript != null) transcript.response = "Error · " + message;
        out.write(ConnectHttp.error(status, type, message));
    }

    private void chat(ConnectHttp.Request req, Socket client, OutputStream out, String pkg, String remoteHost, long created) throws IOException {
        AgentRpc rpc;
        ConnectTranscript transcript = null;
        final boolean qwen = ModelSpec.current(app).isQwen4();
        final ChatOptions options;
        final String responseModel;
        int maxTokens;
        boolean stream;
        try {
            JSONObject body = new JSONObject(req.bodyText());
            if (pkg.startsWith("server ") && ServerMode.on(app)) transcript = ConnectTranscript.begin(body);
            boolean coder = qwen && selectCoder(body.optString("model", ""), EngineSetup.coderMode(app));
            if (!qwen && (profileId(true).equals(body.optString("model")) || profileId(false).equals(body.optString("model"))))
                throw new IllegalArgumentException("Select Qwen4 in LocalFrontier first.");
            options = EngineSetup.connectOptions(app, coder);
            responseModel = qwen ? profileId(coder) : modelId(app);
            // Match the advertised single-call default on small engines while respecting an explicit opt-in.
            if (!qwen && body.isNull("parallel_tool_calls")) body.put("parallel_tool_calls", false);
            rpc = new AgentRpc(body, profileId(true).equals(body.optString("model")));
            int asked = ConnectHttp.replyTokens(body, DEFAULT_REPLY_TOKENS, MAX_REPLY_TOKENS);
            maxTokens = qwen ? Math.max(1, Math.min(asked, options.replyLimit())) : EngineSetup.replyLimit(app, asked);
            stream = body.optBoolean("stream", false);
        } catch (Exception e) {
            chatError(transcript, out, 400, "invalid_request_error", e.getMessage() == null ? "Bad request body." : e.getMessage());
            return;
        }
        String model = EngineSetup.modelPath(app);
        if (!EngineBridge.ready()) {
            chatError(transcript, out, 503, "server_error", "The native engine failed to load. Check the APK and native libraries.");
            return;
        }
        if (model == null || !new java.io.File(model).isDirectory()) {
            chatError(transcript, out, 503, "server_error", "The model is not installed in LocalFrontier yet.");
            return;
        }
        if (ServerMode.tooHot(app)) {
            if (transcript != null) transcript.response = "Error · The phone is too hot. Try again when it has cooled down.";
            out.write(ConnectHttp.thermalError());
            return;
        }
        if (!EngineSetup.gpuChecked(app)) {
            chatError(transcript, out, 503, "server_error", EngineSetup.gpuGateMessage(app));
            return;
        }
        String defaultLevel = qwen ? defaultEffort(app, options.coder) : "off";
        boolean thinking = !"off".equals(defaultLevel);
        if (!qwen && rpc.effort != null) {
            chatError(transcript, out, 400, "invalid_request_error", "reasoning_effort requires Qwen4.");
            return;
        }
        if (rpc.enableThinking != null && !qwen && !binaryThinking(ModelSpec.current(app))) {
            chatError(transcript, out, 400, "invalid_request_error", "Unsupported enable_thinking.");
            return;
        }
        boolean mayThink = rpc.enableThinking != null ? rpc.enableThinking
                : rpc.effort == null ? thinking : !"off".equals(rpc.effort);
        boolean buffered=rpc.tools.length()>0 || mayThink;
        int room = qwen ? options.promptBudget(maxTokens) : EngineSetup.promptBudget(app,maxTokens);
        ConnectHttp.StreamReply events = stream ? new ConnectHttp.StreamReply(out) : null;
        try (RequestTurn turn = new RequestTurn(client, req.bearer(), remoteHost, model, events)) {
            turn.transcript = transcript;
            if (rpc.client.select || (!qwen && (rpc.client.enabled() || rpc.history))) {
                templateChat(turn, rpc, out, created, maxTokens, room, responseModel, qwen ? options : null, mayThink);
                return;
            }
            nativeChat(turn, rpc, out, created, maxTokens, room, responseModel, options, qwen, mayThink,
                    buffered, defaultLevel, pkg);
        } catch (IOException | RuntimeException failure) {
            if (transcript != null) transcript.response = "Interrupted · " + failure.getClass().getSimpleName();
            throw failure;
        }
    }

    private void nativeChat(RequestTurn turn, AgentRpc rpc, OutputStream out, long created,
                            int maxTokens, int room, String responseModel, ChatOptions options, boolean qwen,
                            boolean mayThink, boolean buffered, String defaultLevel, String pkg) throws IOException {
        ConnectHttp.StreamReply events = turn.events;
        boolean stream = events != null;
        AtomicBoolean gone = turn.gone;
        JSONArray sent;
        try {
            sent = rpc.request(room, defaultLevel);
            if (qwen) sent = ChatContext.withBudget(ChatContext.withThinking(sent, mayThink), room);
        }
        catch (Exception invalid) {
            chatError(turn.transcript, out, 400, "invalid_request_error", "No room for tools.");
            return;
        }
        String id = "chatcmpl-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        StringBuilder text = new StringBuilder();
        int[] pieces = {0};
        int[] totalPieces = {0};
        int[] remainingTokens = {maxTokens};
        boolean[] retriedWithoutThinking = {false};
        ConnectThinkingGuard[] thoughtGuard = {new ConnectThinkingGuard(options)};
        long[] firstPieceNs = {0};
        Log.i(TAG, "request from " + pkg + ", " + sent.length() + " messages, max " + maxTokens + " tokens");
        final int replyTokens = maxTokens;
        boolean ran = false;
        String failed = null;
        ConnectReply reply = new ConnectReply();
        EngineBridge.Stream sink=delta -> {
            if (gone.get()) return;
            // The engine calls back with the whole answer so far (the chat screen replaces its text each time), so
            // only the part after what was already sent is new.
            String full = SpeechText.streamed(delta);
            text.setLength(0);
            text.append(full);
            turn.progress(full);
            if (pieces[0]++ == 0) firstPieceNs[0] = System.nanoTime();
            totalPieces[0]++;
            if (qwen && thoughtGuard[0].observe(full, pieces[0])) {
                EngineBridge.finishOutput();
                return;
            }
            if (stream && !buffered) {
                String piece = reply.delta(full, false);
                if (piece == null) return;
                try {
                    events.start();
                    out.write(ConnectHttp.event(chunk(responseModel, id, created, piece, null)));
                    out.flush();
                } catch (IOException e) {
                    gone.set(true);   // the caller closed the connection: stop answering
                    EngineBridge.finishOutput();
                    return;
                }
            }
        };
        try {
            int policy=qwen && mayThink ? CalloTurn.MAIN
                    : qwen && EngineSetup.prefs(app).getBoolean(CalloTurn.PREF,true) ? rpc.policy() : CalloTurn.MAIN;
            Runnable setup=()->EngineSetup.apply(app,EngineSetup.fastModeOn(app),remainingTokens[0], qwen ? options : null);
            if(policy!=CalloTurn.MAIN){
                CalloTurn t=new CalloTurn(app,replyTokens,(input,capture)->{
                    if(!turn.generate(input, setup, capture, buffered, false))throw new IllegalStateException("busy");
                },()->gone.get() || PhoneLab.active.get());
                t.allowInterrupt=EngineSetup.fastModeOn(app);
                t.adaptive=EngineSetup.prefs(app).getBoolean(CalloTurn.REASON,true);
                t.execute(policy==LiveAnswer.RESULT?rpc.literal:rpc.prompt,sent.toString(),policy,sink,false);
                ran=true;
            }else{
                try(CalloTurn.Agent lease=qwen?new CalloTurn.Agent(app,sent.toString()):null){
                    boolean corrected = false;
                    int remaining = DISCOVERY_LIMIT;
                    while (true) {
                        text.setLength(0);pieces[0]=0;firstPieceNs[0]=0;
                        thoughtGuard[0] = new ConnectThinkingGuard(options);
                        ran = turn.generate(sent.toString(), setup, sink, buffered, false);
                        if (!ran || gone.get()) break;
                        remainingTokens[0] -= pieces[0];
                        if (thoughtGuard[0].cut) {
                            if (!retriedWithoutThinking[0] && thoughtGuard[0].options.continueAfterLoop
                                    && remainingTokens[0] > 0) {
                                retriedWithoutThinking[0] = true;
                                String stoppedWhy = thoughtGuard[0].limit
                                        ? "reasoning reached a safety limit" : "reasoning entered a repetition loop";
                                rpc.messages.put(ChatContext.continuation("The previous response was stopped because its "
                                        + stoppedWhy + ". Continue the original request now with "
                                        + "thinking disabled. Do not repeat or discuss the stopped reasoning. "
                                        + "If a tool is needed, make that tool call now. Otherwise give the requested answer."));
                                sent = ChatContext.withBudget(ChatContext.withThinking(rpc.request(room, false), false), room);
                                continue;
                            }
                            String stoppedWhy = thoughtGuard[0].limit ? "Thinking reached its safety limit"
                                    : "Thinking repeated the same passage";
                            failed = remainingTokens[0] <= 0
                                    ? stoppedWhy + "; no completion tokens remain for recovery."
                                    : stoppedWhy + "; the thinking-off recovery did not complete.";
                            ran = false;
                            break;
                        }
                        if (remainingTokens[0] <= 0) break;
                        JSONArray generated=rpc.calls(text.toString(),false);
                        String visible = Thoughts.answerContent(text.toString());
                        if (buffered && generated == null && pieces[0] < maxTokens
                                && (rpc.client.required || rpc.client.hasMarkup(visible))) {
                            if (corrected) break;
                            corrected = true;
                            rpc.appendCorrection();
                            sent = ChatContext.withBudget(rpc.request(room, defaultLevel), room);
                            continue;
                        }
                        if(!rpc.internalDiscovery(generated))break;
                        JSONArray lookups = new JSONArray();
                        for (int i = 0; i < generated.length(); i++) {
                            JSONObject call = generated.getJSONObject(i);
                            JSONObject fn = call.getJSONObject("function");
                            if (!rpc.lookup(fn.getString("name"))) continue;
                            fn.put("arguments", new JSONObject(fn.getString("arguments")));
                            lookups.put(call);
                        }
                        if (lookups.length() > remaining) {
                            text.setLength(0);
                            text.append("Tool discovery limit reached. Please ask a narrower question.");
                            pieces[0] = 0;
                            break;
                        }
                        remaining -= lookups.length();
                        String reasoning=Thoughts.reasoning(text.toString());
                        // Wire calls use JSON strings. Qwen's template requires a JSON object.

                        JSONObject assistantTurn=new JSONObject().put("role","assistant").put("content","").put("tool_calls",lookups);
                        if(!reasoning.isEmpty())assistantTurn.put("reasoning_content",reasoning);
                        rpc.messages.put(assistantTurn);
                        for (int i = 0; i < lookups.length(); i++) {
                            JSONObject call = lookups.getJSONObject(i);
                            JSONObject fn = call.getJSONObject("function");
                            String result = rpc.runDiscovery(fn.getString("name"), fn.getJSONObject("arguments"), room);
                            rpc.messages.put(new JSONObject().put("role","tool")
                                    .put("tool_call_id",call.getString("id")).put("content",result));
                        }
                        sent = ChatContext.withBudget(rpc.request(room, defaultLevel), room);
                    }
                }
            }
        } catch (EngineBridge.PromptTooLong overflow) {
            turn.error(overflow.getMessage());
            if (stream && buffered) events.fail(overflow.getMessage());
            else out.write(ConnectHttp.error(400, "invalid_request_error", overflow.getMessage()));
            return;
        } catch (Exception | LinkageError e) {
            // Keep protocol failures actionable for the authenticated caller. Native failures retain the
            // existing stable message because their details are device-specific and often not recoverable.
            ran = false;
            Log.w(TAG, "engine: " + e.getClass().getSimpleName(), e);
            failed = toolFailureMessage(e);
        }
        if (turn.unavailable(out)) return;
        if (!ran) {
            String message = failed != null ? failed : "The queue is full. Try again in a moment.";
            turn.error(message);
            if (stream) events.fail(message);
            else out.write(ConnectHttp.error(503, "server_error", message));
            return;
        }
        if (pieces[0] > 1) lastTokensPerSecond = (pieces[0] - 1) / ((System.nanoTime() - firstPieceNs[0]) / 1e9);
        served++;
        Runnable r = onServed;
        if (r != null) r.run();
        String finish = remainingTokens[0] <= 0 || pieces[0] >= maxTokens ? "length" : "stop";
        String message;
        try {
            JSONObject result = rpc.response(text.toString(), stream, finish.equals("length"));
            if (result.has("tool_calls")) finish = "tool_calls";
            message = result.toString();
        } catch (org.json.JSONException | IllegalArgumentException invalid) {
            String reason = "The model did not produce valid tool calls for this request.";
            turn.error(reason);
            if (stream) {
                events.start();
                events.fail(reason);
            } else out.write(ConnectHttp.error(500, "server_error", reason));
            return;
        }
        if (stream) {
            events.start();
            String delta = buffered ? message : reply.delta(text.toString(), true);
            if (delta != null) out.write(ConnectHttp.event(chunk(responseModel, id, created, delta, null)));
            out.write(ConnectHttp.event(chunk(responseModel, id, created, null, finish)));
            out.write(ConnectHttp.DONE);
        } else {
            String json = "{\"id\":\"" + id + "\",\"object\":\"chat.completion\",\"created\":" + created + ",\"model\":\"" + responseModel
                    + "\",\"choices\":[{\"index\":0,\"message\":" + message
                    + ",\"finish_reason\":\"" + finish + "\"}],\"usage\":{\"completion_tokens\":" + totalPieces[0] + "}}";
            out.write(ConnectHttp.response(200, json));
        }
        if (turn.transcript != null) turn.transcript.finish(message, finish);
        Log.i(TAG, "answered " + pkg + ", " + pieces[0] + " pieces, " + finish);
    }

    static String toolFailureMessage(Throwable failure) {
        if (failure instanceof IllegalArgumentException || failure instanceof org.json.JSONException) {
            String detail = failure.getMessage();
            return "Tool request failed: " + (detail == null || detail.trim().isEmpty()
                    ? "the generated tool call was invalid." : detail);
        }
        return "LocalFrontier could not answer: the model did not run. Close other apps and try again, or open LocalFrontier to check the model.";
    }

    private String chunk(String responseModel, String id, long created, String delta, String finish) {
        return "{\"id\":\"" + id + "\",\"object\":\"chat.completion.chunk\",\"created\":" + created + ",\"model\":\"" + responseModel
                + "\",\"choices\":[{\"index\":0,\"delta\":" + (delta == null ? "{}" : delta)
                + ",\"finish_reason\":" + (finish == null ? "null" : "\"" + finish + "\"") + "}]}";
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


    /** Text instructions for smaller engines and opt-in two-pass function selection. */
    private void templateChat(RequestTurn turn, AgentRpc rpc, OutputStream out, long created, int limit,
                              int budget, String model, ChatOptions options, boolean mayThink) throws IOException {
        ConnectTools tools = rpc.client;
        ConnectHttp.StreamReply events = turn.events;
        boolean stream = events != null;
        String id = "chatcmpl-" + UUID.randomUUID();
        ConnectAnswer answer;
        boolean[] first = {true};
        try {
            JSONArray sent = tools.prepare(rpc.messages, budget);
            answer = ConnectAnswer.of(tools, rpc.messages, sent, budget, limit, stream, (messages, tokens) -> {
                StringBuilder text = new StringBuilder();
                int[] pieces = {0}, read = {-1};
                boolean[] whole = {false};
                boolean keep = first[0] && tools.select;
                first[0] = false;
                try {
                    JSONArray prepared = ChatContext.withThinking(messages, mayThink);
                    if ("low".equals(rpc.effort) || "xhigh".equals(rpc.effort))
                        prepared.getJSONObject(0).put("lab_reasoning_effort", rpc.effort);
                    boolean ran = turn.generate(prepared.toString(),
                            () -> EngineSetup.apply(app, EngineSetup.fastModeOn(app), tokens, options), delta -> {
                        if (turn.gone.get() || whole[0]) return;
                        String full = SpeechText.streamed(delta);
                        boolean hidden = read[0] == delta.length;
                        read[0] = delta.length;
                        text.setLength(0);
                        text.append(full);
                        turn.progress(full);
                        pieces[0]++;
                        if (tools.enabled() && !tools.parallel && tools.shouldStopEarly(full, hidden)) {
                            whole[0] = true;
                            EngineBridge.finishOutput();
                        }
                    }, true, keep);
                    return ran ? new ConnectAnswer.Reply(text.toString(), pieces[0], false, whole[0]) : null;
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (UncheckedIOException e) {
            throw e.getCause();
        } catch (org.json.JSONException | IllegalArgumentException bad) {
            turn.error(bad.getMessage());
            if (stream) events.fail(400, "invalid_request_error", bad.getMessage());
            else out.write(ConnectHttp.error(400, "invalid_request_error", bad.getMessage()));
            return;
        } catch (RuntimeException | LinkageError failure) {
            Log.w(TAG, "Connect engine operation failed", failure);
            turn.error(toolFailureMessage(failure));
            if (stream) events.fail(toolFailureMessage(failure));
            else out.write(ConnectHttp.error(503, "server_error", toolFailureMessage(failure)));
            return;
        }
        if (turn.unavailable(out)) return;
        if (answer.status != 200) {
            turn.error(answer.error);
            if (stream) events.fail(answer.status, "server_error", answer.error);
            else out.write(ConnectHttp.error(answer.status, "server_error", answer.error));
            return;
        }
        served++;
        Runnable listener = onServed;
        if (listener != null) listener.run();
        String skipped = answer.skipped ? "\"tool_selection\":\"skip\"," : "";
        String message = answer.call != null ? answer.call.toString()
                : "{\"role\":\"assistant\",\"content\":" + ConnectHttp.quote(answer.content) + "}";
        if (turn.transcript != null) turn.transcript.finish(message, answer.finish);
        if (stream) {
            events.start();
            out.write(ConnectHttp.event(chunk(model, id, created, message, null)));
            out.write(ConnectHttp.event("{" + skipped + chunk(model, id, created, null, answer.finish).substring(1)));
            out.write(ConnectHttp.DONE);
        } else {
            out.write(ConnectHttp.response(200, "{" + skipped + "\"id\":\"" + id
                    + "\",\"object\":\"chat.completion\",\"created\":" + created + ",\"model\":\"" + model
                    + "\",\"choices\":[{\"index\":0,\"message\":" + message + ",\"finish_reason\":\"" + answer.finish
                    + "\"}],\"usage\":{\"completion_tokens\":" + answer.tokens + "}}"));
        }
    }
}
