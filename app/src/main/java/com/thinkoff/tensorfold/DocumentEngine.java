package com.thinkoff.tensorfold;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;

import java.io.File;
import java.util.concurrent.Executor;

/** Session-scoped model switches and prefix file. No other turn can inherit a document path. */
final class DocumentEngine {
    interface Listener {
        void update(String text, int done, int total);
        void finish(String answer, String error);
    }

    private static native boolean supported();

    /** Whether this build's engine can keep a collection it has read. The released engine cannot yet. */
    static boolean available() { return EngineBridge.ready() && supported(); }
    private static native int run(String model, byte[] messages, boolean prefix, String save);
    private static native int progress();
    private static native int source();
    private String used;
    String used() { return used; }
    private static native void use(String path);

    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final DocumentStore docs;
    private final Listener listener;
    private volatile EngineRuns.Exclusive turn;
    private volatile boolean stopped, finished, reading;
    private int total;
    private long started;

    DocumentEngine(Context context, DocumentStore docs, Listener listener) {
        this.app = context.getApplicationContext();
        this.docs = docs;
        this.listener = listener;
    }

    void stop() {
        stopped = true;
        EngineRuns.Exclusive active = turn;
        if (active != null) active.abort();
    }

    void start(Executor worker, JSONArray history, String question) {
        listener.update("Counting tokens…", 0, 0);
        worker.execute(() -> {
            String result = null, problem = null;
            try {
                if (!stopped) result = execute(history, question);
            } catch (IllegalStateException e) {
                problem = e.getMessage() == null ? "The model couldn’t finish." : e.getMessage();
            } catch (Exception | LinkageError e) {
                problem = "Couldn’t read this collection. Check the model and free storage.";
            } finally {
                if (question == null) {
                    docs.pending().delete();
                    new File(docs.pending().getPath() + ".tmp").delete();
                }
                String answer = result, error = problem;
                ui.post(() -> {
                    finished = true;
                    ui.removeCallbacksAndMessages(null);
                    listener.finish(answer, stopped ? "Stopped." : error);
                });
            }
        });
    }

    private String execute(JSONArray history, String question) throws Exception {
        if (!EngineBridge.ready() || !supported()) throw new IllegalStateException("This build needs the 16K document engine.");
        if (!ModelSpec.current(app).isQwen4() || !EngineSetup.gpuChecked(app)) {
            throw new IllegalStateException("Choose Qwen4 and send it a normal chat message first.");
        }
        String model = EngineSetup.modelPath(app);
        if (model == null) throw new IllegalStateException("Download Qwen4 first.");
        boolean prefix = question == null;
        byte[] messages = docs.messages(history, question);
        try (EngineRuns.Exclusive slot = EngineBridge.RUNS.tryExclusive()) {
            if (slot == null) throw new IllegalStateException("The model is busy. Try again when it’s finished.");
            turn = slot;
            if (stopped) return null;
            total = run(model, messages, prefix, null);
            String problem = DocumentStore.problem(total, prefix);
            if (problem != null) throw new IllegalStateException(problem);
            if (stopped) return null;
            boolean fast = EngineSetup.fastModeOn(app);
            File state = docs.state(ModelDownloader.loadManifest(app).json, fast);
            try {
                EngineSetup.apply(app, fast, DocumentStore.REPLY, DocumentStore.CONTEXT);
                if (prefix) {
                    if (!slot.unload()) throw new IllegalStateException("Couldn’t release the previous chat model.");
                    if (stopped) return null;
                    java.nio.file.Files.deleteIfExists(docs.pending().toPath());
                    started = SystemClock.elapsedRealtime();
                    reading = true;
                    ui.postDelayed(this::poll, 300);
                    if (!slot.prefill(model, () -> run(model, messages, true, docs.pending().getPath()) == 0)) {
                        throw new IllegalStateException("Couldn’t finish reading. Check free memory and storage.");
                    }
                    if (!stopped) docs.publish(state);
                    return total + " tokens read";
                }
                if (!state.isFile() || state.length() == 0) {
                    throw new IllegalStateException("Read this collection again for the current model and Fast Mode setting.");
                }
                use(state.getPath());
                String[] text = {""};
                if (!slot.generate(model, messages, bytes -> {
                    String full = SpeechText.streamed(bytes);
                    text[0] = full;
                    ui.post(() -> { if (!finished && !stopped) listener.update(full, 0, 0); });
                }) || text[0].isEmpty()) throw new IllegalStateException("The answer was interrupted.");
                int from = source();
                used = from == 2 ? "Loaded saved reading" : from == 1 ? "Reused in memory"
                        : from == 0 ? "Read again" : "Reading source unavailable";
                return text[0];
            } finally {
                reading = false;
                use(null);
                EngineSetup.apply(app, fast, DocumentStore.REPLY);
            }
        } finally {
            turn = null;
        }
    }

    private void poll() {
        if (!reading || finished || stopped) return;
        int n = Math.min(total, Math.max(0, progress()));
        listener.update(DocumentStore.progress(n, total, SystemClock.elapsedRealtime() - started), n, total);
        ui.postDelayed(this::poll, 500);
    }
}
