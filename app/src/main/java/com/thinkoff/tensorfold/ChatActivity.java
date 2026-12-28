package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ChatActivity extends Activity implements FaceStage {
    private static final int REQUEST_EXPORT_CHAT = 7411;
    private static final int REQUEST_IMPORT_CHAT = 7412;
    private String pendingArchiveExportId;
    /** Optional boolean for {@link Intent#ACTION_SEND}: call {@link #submit()} instead of leaving a draft. */
    public static final String EXTRA_DO_SUBMIT = "com.thinkoff.tensorfold.extra.DO_SUBMIT";

    /** The same file Connect and the engine read, in every edition of the app. */
    @Override
    public android.content.SharedPreferences getPreferences(int mode) {
        return EngineSetup.prefs(this);
    }

    // LocalFrontier / TensorFold dark theme (matching iPhone TFTheme)
    private static final int BG = 0xFF08080C;
    private static final int SURFACE = 0xFF15151E;
    private static final int SURFACE_RAISED = 0xFF1E1E2B;
    private static final int BORDER = 0x17FFFFFF;
    private static final int BORDER_STRONG = 0x29FFFFFF;
    private static final int MAGENTA = 0xFFFF00FF;
    private static final int HOTPINK = 0xFFFF69B4;
    private static final int LAVENDER = 0xFFE6B8FF;
    private static final int DEEP_MAGENTA = 0xFFC71585;
    private static final int PURPLE = 0xFF7C28B9;
    private static final int TEXT_SOFT = 0xFFD2D0DC;
    private static final int TEXT_MUTED = 0xFF9894A8;
    private static final int TEXT_DIM = 0xFF656178;
    private static final int DOT_READY = 0xFF4CD985;
    private static final int DOT_ERROR = 0xFFFF5252;

    private static final String CANVAS_SYSTEM =
            "Reply with one self-contained HTML page inside a single ```html code block using plain HTML5 canvas (sized to window.innerWidth x window.innerHeight) and vanilla JavaScript, with no external libraries or network calls, working with touch (a finger drag sends touch or pointer events, not mouse events). Keep the page compact: at most 100 lines, no comments, no explanation after the code block.";

    /** Shown in the empty Canvas pane: it is a web view, so only HTML and JavaScript run there. */
    private static final String CANVAS_HINT = "Live HTML / Canvas Preview\n\nAsk TensorFold to build an interactive "
            + "animation or page and it renders here automatically.\n\nCanvas runs HTML and JavaScript, not Python.";
    /**
     * Added to each message sent while Canvas is on, unless the chat began in Canvas mode (its system message
     * already asks for this): with Canvas turned on mid-chat the model otherwise keeps the chat's language, for
     * example Python turtle code, which the web view cannot run.
     */
    private static final String CANVAS_TURN = "\n\n(Canvas is on: answer with one self-contained HTML page in a single "
            + "```html code block, using HTML5 canvas and vanilla JavaScript, not Python, with no external libraries. "
            + "Size the canvas to window.innerWidth x window.innerHeight and make it work with touch. "
            + "Keep the page compact: at most 100 lines, no comments, no explanation after the code block.)";

    private boolean coderMode() {
        return EngineSetup.coderMode(this);
    }

    /** The user's own system instruction, or the default for the model in use (an older default may be saved as text). */
    private String systemInstruction() {
        java.util.ArrayList<String> labels = new java.util.ArrayList<>();
        for (ModelSpec m : ModelSpec.all()) labels.add(m.label);
        boolean coder = coderMode();
        return SystemText.resolve(getPreferences(0).getString("system_text", null), ModelSpec.current(this).label, labels,
                model -> defaultSystemInstruction(model, coder), model -> defaultSystemInstruction(model, !coder));
    }

    private String defaultSystemInstruction(String model) {
        return defaultSystemInstruction(model, coderMode());
    }

    private String defaultSystemInstruction(String model, boolean coder) {
        String name = null;
        try {
            name = android.provider.Settings.Global.getString(getContentResolver(), "device_name");
        } catch (Throwable ignored) {}
        if (name == null || name.trim().isEmpty()) {
            String mfg = android.os.Build.MANUFACTURER == null ? "" : android.os.Build.MANUFACTURER.trim();
            String mod = android.os.Build.MODEL == null ? "" : android.os.Build.MODEL.trim();
            name = mod.toLowerCase().startsWith(mfg.toLowerCase()) ? mod : (mfg + " " + mod).trim();
        }
        String dev = (name == null || name.trim().isEmpty()) ? "this phone" : ("this phone (" + name.trim() + ")");
        return SystemText.defaultInstruction(model, dev, coder);
    }

    private SpeechLoop voice;
    private RoomTalkClient roomTalk;
    private FaceToFaceClient faceToFace;
    private CoWorkOverlay coWorkOverlay;
    private ModelDownloader downloader;
    /** The quiet update bar above the status line (see showUpdateBar); hidden unless an update is offered. */
    private LinearLayout updateBar;
    private TextView updateText, updateAction, updateNotNow;
    private static final int NOTIFICATION_REQUEST = 7341;
    private volatile boolean stoppedByUser;
    private volatile CalloTurn.Signal chatSignal;
    private boolean canvasMode = false;
    private boolean modelLoadedOnce = false;
    private String lastCanvasHtml = null;

    /**
     * GPU self-check: one hidden question with a known answer, run once per install before the first reply.
     * The engine decodes greedily, so a working GPU gives the same answer every time; the reference is the
     * Fold8 (Adreno 840) run in vulkan_m1/gpu_reference_chats.json ("The capital of Finland is Helsinki.").
     * A GPU whose shaders compute wrong values (seen on Adreno 830) answers with garbage instead.
     */
    private static final String GPU_CHECK_MESSAGES =
            "[{\"role\":\"user\",\"content\":\"What is the capital of Finland? Answer in one short sentence.\"}]";
    private static final String GPU_CHECK_EXPECT = "Helsinki";
    /** The GPU check's saved verdict when the app closed during it (see markEngineStart). */
    private static final String GPU_CHECK_CRASH = "crash";
    private static final Object GPU_CHECK_LOCK = new Object();

    /**
     * What a tester can copy and send us when replies are garbage: app version, chip, GPU driver build, Android
     * version, phone model, mode and the self-check's answer to its fixed question. No chat text is included.
     */
    private String diagnostics() {
        String version = "?";
        try {
            android.content.pm.PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = info.versionName + " (" + info.getLongVersionCode() + ")";
        } catch (Exception ignored) {
        }
        String verdict = getPreferences(0).getString(gpuCheckKey(), "not run yet");
        String answer = getPreferences(0).getString(gpuCheckKey() + "_answer", "");
        return "LocalFrontier diagnostics\n"
                + "App: " + getPackageName() + " " + version + "\n"
                + "Phone: " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "\n"
                + "Android: " + android.os.Build.VERSION.RELEASE + " (SDK " + android.os.Build.VERSION.SDK_INT + ")\n"
                + "Chip: " + socName() + "\n"
                + "GPU: " + GpuInfo.describe() + "\n"
                + "Model: " + ModelSpec.current(this).label + "\n"
                + "Mode: " + (ModelSpec.current(this).isQwen4() ? fastModeOn() ? "Fast" : "Exact" : "8-bit") + "\n"
                + "GPU self-check: " + verdict
                + (getPreferences(0).getBoolean(EngineSetup.gpuOverrideKey(this), false) ? " (Try anyway on)" : "") + "\n"
                + "Self-check answer (expected to contain Helsinki): " + answer + "\n";
    }

    /** Settings > Server address and key: what another device on the same Wi-Fi needs. */
    private void showServerInfo() {
        String url = ServerMode.baseUrl(this);
        String key = ServerMode.key(this);
        String example = "curl " + (url == null ? "http://PHONE-ADDRESS:" + ConnectServer.PORT + "/v1" : url)
                + "/chat/completions -H \"Authorization: Bearer $KEY\" -H \"Content-Type: application/json\" "
                + "-d '{\"messages\":[{\"role\":\"user\",\"content\":\"Hello\"}]}'";
        String message = (ServerMode.on(this) ? "Server mode is on." : "Server mode is off: turn it on in Settings.")
                + "\n\nBase URL: " + (url == null ? "join a Wi-Fi network first" : url)
                + (ServerMode.tailscale(this) ? "\nOn Tailscale: " + (ServerMode.tailscaleUrl(this) == null
                        ? "turn Tailscale on first" : ServerMode.tailscaleUrl(this)) : "")
                + "\nModel: " + ConnectServer.modelId(this)
                + "\nKey: " + key
                + "\n\nOpenAI-compatible: GET /v1/models, POST /v1/chat/completions. One question at a time. "
                + (ServerMode.tailscale(this) ? "Only devices on this Wi-Fi or your Tailscale network are answered, never the mobile network or the internet. "
                        : "Only devices on this Wi-Fi are answered, never the mobile network or the internet. ")
                + "If the phone gets too hot it says busy until it cools down.\n\nTry it:\n" + example;
        android.content.ClipboardManager clip = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Server mode")
                .setMessage(message)
                .setPositiveButton("Copy key", (d, w) -> clip.setPrimaryClip(android.content.ClipData.newPlainText("key", key)))
                .setNeutralButton("New key", (d, w) -> {
                    ServerMode.newKey(this);
                    Toast.makeText(this, "New key made: devices using the old one are refused", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Copy example", (d, w) -> clip.setPrimaryClip(android.content.ClipData.newPlainText("example", example)))
                .show();
    }

    /** Settings > Connected apps: the apps given access through TensorFold Connect; tick one to remove its access. */
    private void showConnectedApps() {
        java.util.List<String> pkgs = ConnectGrants.packages(this);
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Connected apps");
        if (pkgs.isEmpty()) {
            b.setMessage("No app has asked for access yet. Apps that use TensorFold Connect ask here first, and "
                    + "you choose Allow or Don't allow.").setPositiveButton("OK", null).show();
            return;
        }
        String[] names = new String[pkgs.size()];
        boolean[] remove = new boolean[pkgs.size()];
        for (int i = 0; i < names.length; i++) names[i] = ConnectGrants.label(this, pkgs.get(i)) + "\n" + pkgs.get(i);
        b.setMultiChoiceItems(names, remove, (d, which, checked) -> remove[which] = checked)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove access", (d, w) -> {
                    int n = 0;
                    for (int i = 0; i < remove.length; i++) if (remove[i]) { ConnectGrants.revoke(this, pkgs.get(i)); n++; }
                    if (n > 0) Toast.makeText(this, "Access removed for " + n + (n == 1 ? " app" : " apps"), Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    /** "LocalFrontier 0.5 (10) · GitHub build" or "... · Google Play", from the install's package id. */
    private String versionText() {
        String version = "?";
        try {
            android.content.pm.PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = info.versionName + " (" + info.getLongVersionCode() + ")";
        } catch (Exception ignored) {
        }
        String channel = "com.thinkoff.tensorfold".equals(getPackageName()) ? "GitHub build" : "Google Play";
        return "LocalFrontier " + version + " · " + channel;
    }

    private void copyDiagnostics() {
        android.content.ClipboardManager clip = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clip.setPrimaryClip(android.content.ClipData.newPlainText("LocalFrontier diagnostics", diagnostics()));
        Toast.makeText(this, "Diagnostics copied. Paste them into your message to us.", Toast.LENGTH_LONG).show();
    }

    private String gpuCheckKey() {
        return EngineSetup.gpuCheckKey(this);
    }

    /**
     * Runs on the worker thread. Returns true when the GPU passed (now or on an earlier run), false when it
     * failed, and null when the user pressed stop or this screen closed during the check (nothing is saved then).
     */
    private Boolean gpuSelfCheck(String modelPath) {
        synchronized (GPU_CHECK_LOCK) {
            if (stoppedByUser || destroyed || !modelPath.equals(EngineSetup.modelPath(this))) return null;
            return checkCurrentGpu(modelPath, gpuCheckKey());
        }
    }

    private Boolean checkCurrentGpu(String modelPath, String key) {
        String verdict = getPreferences(0).getString(key, null);
        if (verdict == null) {
            onUi(() -> setStatus("Checking this phone's GPU (once)…", MAGENTA, true));
            final StringBuilder out = new StringBuilder();
            markEngineStart("GPU self-check " + key);
            try {
                EngineBridge.generate(modelPath, GPU_CHECK_MESSAGES, () -> {
                    if (!key.equals(gpuCheckKey())) throw new IllegalStateException("Model settings changed. Try again.");
                    applyEngineEnv(fastModeOn());
                }, delta -> {
                    out.setLength(0);
                    out.append(new String(delta, StandardCharsets.UTF_8));
                    if (out.indexOf(GPU_CHECK_EXPECT) >= 0 || out.length() > 120) EngineBridge.stop();
                });
            } finally {
                clearEngineStart();
            }
            if (stoppedByUser || destroyed || !key.equals(gpuCheckKey())) return null;
            if (out.toString().trim().isEmpty())
                throw new IllegalStateException("GPU validation returned no answer. Try again.");
            verdict = out.indexOf(GPU_CHECK_EXPECT) >= 0 ? "ok" : "fail";
            onUi(() -> setStatus("Thinking on device…", MAGENTA, true));
            getPreferences(0).edit().putString(key, verdict).putString(key + "_answer", out.toString()).remove(EngineSetup.overrideFor(key)).commit();
            android.util.Log.i("TensorFold", "GPU self-check " + verdict + " on " + socName() + " (" + GpuInfo.describe() + ", Android " + android.os.Build.VERSION.RELEASE + ", " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "): " + out);
        }
        return "ok".equals(verdict) || getPreferences(0).getBoolean(EngineSetup.overrideFor(key), false);
    }

    /**
     * In Server Mode, run the one-time GPU self-check automatically on launch (or when Server Mode is turned on)
     * so remote Connect requests work after an install/update without first sending a manual chat prompt.
     */
    private void maybeAutoGpuSelfCheck() {
        if (busy || destroyed || !ServerMode.on(this) || ServerMode.tooHot(this)) return;
        final String key = gpuCheckKey();
        if (getPreferences(0).contains(key) || EngineSetup.gpuChecked(this)) return;
        final String modelPath = EngineSetup.modelPath(this);
        busy = true;
        stoppedByUser = false;
        updateActionButton();
        updateVoiceButton(false);
        updateNewChatButton();
        worker.execute(() -> {
            Boolean verdict = null;
            String error = null;
            try {
                error = checkModelFiles();
                if (error == null && ServerMode.on(this) && key.equals(gpuCheckKey())) {
                    verdict = gpuSelfCheck(modelPath);
                }
            } catch (RuntimeException e) {
                android.util.Log.w("TensorFold", "Automatic GPU check interrupted", e);
                error = "GPU check interrupted. Try again.";
            }
            final Boolean result = verdict;
            final String problem = error;
            onUi(() -> {
                busy = false;
                if (stoppedByUser || !key.equals(gpuCheckKey())) {
                    setStatus("Stopped", DOT_READY, false);
                } else if (problem != null) {
                    setStatus(problem, DOT_ERROR, false);
                } else if (result == null) {
                    setStatus("Stopped", DOT_READY, false);
                } else if (!result) {
                    setStatus("GPU not supported yet", DOT_ERROR, false);
                } else {
                    modelLoadedOnce = true;
                    setStatus("Ready", DOT_READY, false);
                }
                updateActionButton();
                updateVoiceButton(voice.active());
                updateNewChatButton();
            });
        });
    }

    /**
     * Crash marker for the GPU engine's start (14 Dec 2026: on a Snapdragon 695 the app closed on every question,
     * because the native engine took the whole process down inside the self-check, which then ran again on the next
     * question). Written and synced before the engine starts on the GPU, deleted when the call returns; a marker
     * found at the next launch means the app died in there, and the GPU check is saved as "crash".
     */
    private File engineStartFile() {
        return new File(getFilesDir(), "engine-start-marker.txt");
    }

    /** Marked starts running in this process: while one runs, the marker is no sign of a crash. */
    private static final java.util.concurrent.atomic.AtomicInteger engineStarts = new java.util.concurrent.atomic.AtomicInteger();

    private void markEngineStart(String stage) {
        engineStarts.incrementAndGet();
        try (java.io.FileOutputStream f = new java.io.FileOutputStream(engineStartFile())) {
            f.write((diagnostics() + "Stage: " + stage + "\n").getBytes(StandardCharsets.UTF_8));
            f.getFD().sync();
        } catch (java.io.IOException e) {
            android.util.Log.w("TensorFold", "Engine start marker not saved: " + e.getMessage());
        }
    }

    private void clearEngineStart() {
        if (engineStarts.decrementAndGet() > 0) return;
        File f = engineStartFile();
        if (f.isFile() && !f.delete()) android.util.Log.w("TensorFold", "Engine start marker not removed");
    }

    /** At start: a marker left from the last run means the app closed while the engine started on the GPU. */
    private void showEngineStartCrash() {
        File f = engineStartFile();
        if (engineStarts.get() > 0 || !f.isFile()) return;   // the screen was recreated while the engine was still loading
        String text;
        try {
            text = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            text = "";
        }
        f.delete();
        android.util.Log.w("TensorFold", "App closed during engine start on " + socName() + " (" + GpuInfo.describe() + "): " + text);
        // Only the self-check marks the GPU: a first load on a phone that passed can also end when Android closes the
        // app for memory while it is in the background, which says nothing about the GPU.
        boolean inCheck = text.contains("Stage: GPU self-check");
        String key = gpuCheckKey();
        if (inCheck && text.endsWith("Stage: GPU self-check " + key + "\n"))
            getPreferences(0).edit().putString(key, GPU_CHECK_CRASH).remove(EngineSetup.overrideFor(key)).apply();
        final String details = text;
        new AlertDialog.Builder(this)
                .setTitle(inCheck ? "The model crashed on this phone" : "The app closed while loading the model")
                .setMessage(inCheck
                        ? "Last time, the app closed while the model was starting on this phone's GPU (chip "
                            + socName() + ", " + GpuInfo.describe() + "). This GPU is most likely not supported yet. "
                            + "LocalFrontier runs on Snapdragon 8 Gen 3 and 8 Elite class phones.\n\nTo help us, tap "
                            + "Copy details and send them (GitHub issue or support@localfrontier.app). You can delete "
                            + "the model in Settings to free its space."
                        : "Last time, the app closed while loading the model. If it happens again, keep the app open "
                            + "while it loads, or set a smaller expert cache in Settings. Copy details helps us if it "
                            + "keeps happening.")
                .setPositiveButton("OK", null)
                .setNeutralButton("Copy details", (d, w) -> {
                    android.content.ClipboardManager clip =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    clip.setPrimaryClip(android.content.ClipData.newPlainText("LocalFrontier crash details", details));
                    Toast.makeText(this, "Copied.", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    /**
     * Driver test, for phones whose self-check fails: the self-check question under several engine settings, one
     * engine load each, so a tester can tell us which part gives wrong answers on their GPU driver. Each setting
     * gets its own TF_VK_CACHE_MB, which makes the engine reload (the other switches are read only at load).
     * Values: null = the engine's default. Takes a few minutes; Stop ends it after the current setting.
     */
    private static final String[] DRIVER_TEST_KEYS = {"TF_VK_EXP_Q2", "TF_VK_HMX_PREFILL", "TF_VK_PREFILL_CHUNK",
            "TF_VK_PREFILL_MOE_MB", "TF_VK_Q4", "TF_VK_Q4_LM", "TF_VK_MTP", "TF_VK_PREFILL_MB"};
    private static final String[][] DRIVER_TEST_SETTINGS = {
            {"Fast (app default)", "1", "1", "1024", "1", null, null, null, "1"},
            {"Exact", "0", "0", "0", "0", null, null, null, null},
            {"Exact, dense 4-bit off", "0", "0", "0", "0", "0", null, null, null},
            {"Exact, 4-bit LM head off", "0", "0", "0", "0", null, "0", null, null},
            {"Exact, MTP off", "0", "0", "0", "0", null, null, "0", null},
            {"Exact, batched prefill off", "0", "0", "0", "0", null, null, null, "0"},
            {"Exact, all four off", "0", "0", "0", "0", "0", "0", "0", "0"},
    };

    private void runDriverTest() {
        if (busy) {
            Toast.makeText(this, "Wait for the current answer to finish first.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!ModelSpec.current(this).isQwen4()) {
            Toast.makeText(this, "The driver test is for Qwen4. Switch to it first.", Toast.LENGTH_LONG).show();
            return;
        }
        final String modelPath = ModelSpec.current(this).path(this);
        busy = true;
        stoppedByUser = false;
        updateActionButton();
        final StringBuilder report = new StringBuilder(diagnostics()).append("Driver test:\n");
        saveDriverReport(report.toString());
        // Every switch the test touches, as it was before, so normal chat goes on exactly as configured.
        final String[] saved = new String[DRIVER_TEST_KEYS.length + 1];
        for (int k = 0; k < DRIVER_TEST_KEYS.length; k++) saved[k] = Os.getenv(DRIVER_TEST_KEYS[k]);
        saved[DRIVER_TEST_KEYS.length] = Os.getenv("TF_VK_CACHE_MB");
        worker.execute(() -> {
            try {
                for (int i = 0; i < DRIVER_TEST_SETTINGS.length && !stoppedByUser; i++) {
                    String[] row = DRIVER_TEST_SETTINGS[i];
                    final String label = (i + 1) + "/" + DRIVER_TEST_SETTINGS.length + " " + row[0];
                    onUi(() -> setStatus("Driver test " + label + "…", MAGENTA, true));
                    try {
                        for (int k = 0; k < DRIVER_TEST_KEYS.length; k++) {
                            if (row[k + 1] == null) Os.unsetenv(DRIVER_TEST_KEYS[k]);
                            else Os.setenv(DRIVER_TEST_KEYS[k], row[k + 1], true);
                        }
                        Os.setenv("TF_VK_CACHE_MB", String.valueOf(1024 + 16 * i), true);
                    } catch (Exception e) {
                        report.append(label).append(": could not set the engine switches\n");
                        continue;
                    }
                    // Saved before the engine runs: if the GPU driver takes the app down, the next start shows
                    // the steps done so far and this one as the step that crashed.
                    saveDriverReport(report + label + ": the app closed during this step (crash)\n");
                    final StringBuilder out = new StringBuilder();
                    long t0 = System.nanoTime();
                    String error = null;
                    try {
                        EngineBridge.generate(modelPath, GPU_CHECK_MESSAGES, delta -> {
                            out.setLength(0);
                            out.append(new String(delta, StandardCharsets.UTF_8));
                            if (out.indexOf(GPU_CHECK_EXPECT) >= 0 || out.length() > 120) EngineBridge.stop();
                        });
                    } catch (RuntimeException e) {
                        error = e.getMessage();
                    }
                    long secs = (System.nanoTime() - t0) / 1_000_000_000L;
                    String verdict = error != null ? "error" : out.indexOf(GPU_CHECK_EXPECT) >= 0 ? "ok" : "fail";
                    String answer = (error != null ? error : out.toString()).replace('\n', ' ');
                    if (answer.length() > 80) answer = answer.substring(0, 80) + "…";
                    report.append(label).append(": ").append(verdict).append(" (").append(secs).append(" s) ")
                            .append(answer).append("\n");
                    android.util.Log.i("TensorFold", "Driver test " + label + ": " + verdict + " " + answer);
                    saveDriverReport(report.toString());
                }
                if (stoppedByUser) report.append("(stopped early)\n");
            } finally {
                onUi(() -> {
                    try {
                        for (int k = 0; k <= DRIVER_TEST_KEYS.length; k++) {
                            String key = k < DRIVER_TEST_KEYS.length ? DRIVER_TEST_KEYS[k] : "TF_VK_CACHE_MB";
                            if (saved[k] == null) Os.unsetenv(key);
                            else Os.setenv(key, saved[k], true);
                        }
                    } catch (Exception ignored) {
                    }
                    applyEngineEnv(fastModeOn());
                    busy = false;
                    updateActionButton();
                    updateVoiceButton(voice.active());
                    setStatus("Ready", TEXT_MUTED, false);
                    driverReportFile().delete();
                    showDriverReport("Driver test", report.toString());
                });
            }
        });
    }

    /** Settings is longer than a small screen or large text allows: let it scroll so its last rows stay reachable. */
    private ScrollView scrolling(View content) {
        ScrollView sv = new ScrollView(this);
        sv.addView(content);
        return sv;
    }

    private File driverReportFile() {
        return new File(getFilesDir(), "driver-test-report.txt");
    }

    /** Writes the report so far and syncs it to storage, so it survives the app being killed right after. */
    private void saveDriverReport(String text) {
        try (java.io.FileOutputStream f = new java.io.FileOutputStream(driverReportFile())) {
            f.write(text.getBytes(StandardCharsets.UTF_8));
            f.getFD().sync();
        } catch (java.io.IOException e) {
            android.util.Log.w("TensorFold", "Driver test report not saved: " + e.getMessage());
        }
    }

    /** At start: a report left by a driver test that never finished means the app closed during it. */
    private void showUnfinishedDriverTest() {
        File f = driverReportFile();
        if (!f.isFile()) return;
        String text;
        try {
            text = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            text = null;
        }
        f.delete();
        if (text == null || text.isEmpty()) return;
        showDriverReport("Driver test did not finish",
                "The app closed during the driver test. The steps up to that point:\n\n" + text);
    }

    private void showDriverReport(String title, String text) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton("Copy", (d, w) -> {
                    android.content.ClipboardManager clip =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    clip.setPrimaryClip(android.content.ClipData.newPlainText("LocalFrontier driver test", text));
                    Toast.makeText(this, "Copied. Paste it into your GitHub issue.", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    /**
     * Settings > Check installed model: the model files against the manifest bundled with this build, sizes first
     * (under a second), then every file's SHA-256 (minutes; Stop ends it). No network. A damaged or wrong-size file
     * can be deleted so the download fetches only that one again.
     */
    private void runModelCheck() {
        if (busy) {
            Toast.makeText(this, "Wait for the current answer to finish first.", Toast.LENGTH_SHORT).show();
            return;
        }
        final ModelDownloader.Manifest manifest;
        try {
            manifest = ModelDownloader.loadManifest(this);
        } catch (Exception e) {
            Toast.makeText(this, "The model list in this build could not be read: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        final File dir = ModelSpec.current(this).dir(this);
        final java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean(false);
        busy = true;
        updateActionButton();
        TextView progress = new TextView(this);
        progress.setTextColor(TEXT_SOFT);
        progress.setTextSize(13.5f);
        progress.setPadding(dp(20), dp(12), dp(20), dp(4));
        progress.setText("Checking file sizes...");
        AlertDialog running = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Check installed model")
                .setView(progress)
                .setCancelable(false)
                .setNegativeButton("Stop", (d, w) -> stop.set(true))
                .show();
        final long started = System.nanoTime();
        final long[] lastShown = {0};
        new Thread(() -> {
            ModelCheck.Report report;
            String failed = null;
            try {
                report = ModelCheck.run(dir, manifest.files, stop, (done, total, i, n, file) -> {
                    long now = System.nanoTime();
                    if (now - lastShown[0] < 250_000_000L && done < total) return;
                    lastShown[0] = now;
                    double secs = (now - started) / 1e9;
                    double mbs = secs > 0 ? done / 1e6 / secs : 0;
                    String left = mbs > 1 && secs > 3
                            ? String.format(java.util.Locale.US, ", about %d min left", Math.max(1, Math.round((total - done) / 1e6 / mbs / 60)))
                            : "";
                    String text = String.format(java.util.Locale.US, "Verifying SHA-256: %s of %s (%.0f MB/s%s)\nFile %d of %d: %s",
                            ModelDownloader.formatBytes(done), ModelDownloader.formatBytes(total), mbs, left, i, n, file);
                    onUi(() -> progress.setText(text));
                });
            } catch (Exception e) {
                report = null;
                failed = e.toString();
            }
            final ModelCheck.Report r = report;
            final String err = failed;
            onUi(() -> {
                running.dismiss();
                busy = false;
                updateActionButton();
                updateVoiceButton(voice.active());
                showModelCheckReport(r, err, dir);
            });
        }, "tf-model-check").start();
    }

    private void showModelCheckReport(ModelCheck.Report r, String err, File dir) {
        String text = r != null ? r.summary() : "The check failed: " + err;
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Check installed model")
                .setMessage(text)
                .setNegativeButton("Close", null)
                .setNeutralButton("Copy", (d, w) -> {
                    android.content.ClipboardManager clip =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    clip.setPrimaryClip(android.content.ClipData.newPlainText("LocalFrontier model check", text));
                    Toast.makeText(this, "Copied.", Toast.LENGTH_SHORT).show();
                });
        final java.util.List<String> again = r != null ? r.toFetchAgain() : new java.util.ArrayList<>();
        if (!again.isEmpty()) {
            b.setPositiveButton("Delete and download again", (d, w) -> {
                int gone = 0;
                for (String path : again) if (new File(dir, path).delete()) gone++;
                Toast.makeText(this, gone + " file(s) deleted. Download them again from the card, then restart the app.",
                        Toast.LENGTH_LONG).show();
                refreshModelCheck();
            });
        } else if (r != null && r.count(ModelCheck.State.MISSING) > 0) {
            b.setPositiveButton("Download", (d, w) -> refreshModelCheck());
        }
        b.show();
    }

    private static String socName() {
        String soc = android.os.Build.VERSION.SDK_INT >= 31 ? android.os.Build.SOC_MODEL : "";
        return (soc == null || soc.isEmpty() || "unknown".equalsIgnoreCase(soc)) ? android.os.Build.HARDWARE : soc;
    }

    /** Set once the user chose Download anyway on the device warning, so it is not asked again. */
    private static final String DEVICE_WARNING_OK = "device_warning_ok";

    /** The warning before the model download on a phone DeviceSupport doubts; Download anyway runs {@code go}. */
    private void showDeviceWarning(DeviceSupport.Verdict v, Runnable go) {
        boolean old = v.level == DeviceSupport.Level.TOO_OLD;
        String gb = "";
        try {
            gb = String.format(java.util.Locale.US, "%.0f GB", ModelDownloader.loadManifest(this).totalBytes / 1073741824.0);
        } catch (Exception ignored) {
            gb = "tens of GB";
        }
        new AlertDialog.Builder(this)
                .setTitle(old ? "This phone is probably too old" : "Not tested on this phone yet")
                .setMessage(v.reason + "\n\n"
                        + (old ? "The model would most likely not run here, so the download (" + gb + ") would be wasted."
                               : "It may work, or the app may give wrong answers or close. The download is " + gb + ".")
                        + "\n\nPhone: " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ", chip "
                        + socName() + ", " + GpuInfo.describe())
                .setPositiveButton("Cancel", null)
                .setNegativeButton("Download anyway", (d, w) -> {
                    getPreferences(0).edit().putBoolean(DEVICE_WARNING_OK, true).apply();
                    go.run();
                })
                .setNeutralButton("Copy details", (d, w) -> copyDiagnostics())
                .show();
    }

    private void showGpuUnsupported(AssistantBubble reply) {
        reply.body.setTextColor(DOT_ERROR);
        reply.body.setTypeface(null, Typeface.NORMAL);
        String key = gpuCheckKey();
        boolean crashed = GPU_CHECK_CRASH.equals(getPreferences(0).getString(key, null));
        reply.body.setText("This phone's GPU isn't supported yet (chip " + socName() + ", " + GpuInfo.describe()
                + "). " + (crashed ? "The model's start-up check closed the app here, so it can't run on this phone yet. "
                                   : "The model's start-up check gave a wrong answer, so its replies here would be garbage. ")
                + "LocalFrontier is tested on the Galaxy Z Fold8 and Galaxy S26 Ultra; another phone's GPU driver "
                + "can give different results even with the same chip. Support for more phones is coming. To help, tap "
                + "Copy details and send them to us (GitHub issue or support@localfrontier.app).");
        setStatus("GPU not supported yet", DOT_ERROR, false);
        new AlertDialog.Builder(this)
                .setTitle("GPU not supported yet")
                .setMessage(crashed
                        ? "The start-up check closed the app on this phone (" + socName() + "). You can try again, but "
                            + "it will most likely close again."
                        : "The start-up check failed on this phone (" + socName() + "), so answers would be "
                            + "wrong. You can still try, but expect garbage.")
                .setPositiveButton("OK", null)
                .setNeutralButton("Copy details", (d, w) -> copyDiagnostics())
                .setNegativeButton("Try anyway", (d, w) ->
                        getPreferences(0).edit().putBoolean(EngineSetup.overrideFor(key), true).apply())
                .show();
    }

    private LinearLayout splitRow;
    private LinearLayout chatPane;
    private View splitDivider;
    private LinearLayout canvasPane;
    private WebView canvasWebView;
    private CanvasStage stage;
    private FrameLayout stageLayer, canvasFrame;
    private TextView stageStop, stageMic, stageClose, stageFullBtn;
    private LinearLayout stageColors;
    private TextView stageTalk;
    private LinearLayout rootColumn;
    private View stageBody;
    private boolean stageGenerating;
    private String stageText = "", voiceState = "idle", faceState = "idle";
    private TextView canvasEmptyHint;

    private ScrollView scroll;
    private android.app.Dialog voiceSettingsSheet;
    private LinearLayout messages;
    private LinearLayout welcomeContainer;
    private View welcomeLogo, christmasGreeting;
    private LinearLayout errorCardContainer;

    private View statusDot;
    private TextView statusText;
    private ProgressBar statusSpinner;

    private LinearLayout composerBox;
    private CodingWorkspace project;
    private ProjectMenu projects;
    private CodingProvider coding;
    private McpSettings.Selected turnSuite;
    private View telemetryBar;
    private boolean keyboardCompactMode;
    private EditText input;
    private TextView newChatBtn;
    // LocalFrontier Rooms in this chat screen (19 Dec 2026): the same bubbles and message box; what is typed
    // goes to the room as the phone's owner, other people and agents show with their names.
    private TextView topTitle;
    private String roomSlug;
    private String roomName;
    private int roomEpoch;
    private final java.util.LinkedHashSet<String> roomShown = new java.util.LinkedHashSet<>();
    private TextView canvasToggleBtn;
    private TextView groupBtn;
    private TextView settingsBtn;
    private TextView voiceBtn;
    private TextView actionBtn, effortBtn, followBtn;
    /** Pulses ⏸/↓ while a reply streams so the control is findable without a scrollbar. */
    private android.animation.ObjectAnimator followThrob;

    private String effortKey() {
        return "reasoning." + ModelSpec.current(this).id + (coderMode() ? ".coder" : ".chat");
    }

    private String[] efforts() {
        return ModelSpec.current(this).isQwen4()
                ? new String[]{"Off", "Low", "High", "XHigh"} : new String[]{"Off", "On"};
    }

    private String selectedEffort() {
        String value = EngineSetup.effort(this);
        return java.util.Arrays.asList(efforts()).contains(value) ? value : EngineSetup.defaultEffort(this);
    }

    private void refreshEffort() {
        if (effortBtn == null) return;
        String label = selectedEffort();
        effortBtn.setText(label + " ▾");
        effortBtn.setContentDescription("Effort, " + label + ". Choose reasoning level");
    }

    private void showEffort() {
        String[] levels = efforts();
        int selected = java.util.Arrays.asList(levels).indexOf(selectedEffort());
        new AlertDialog.Builder(this).setTitle("Reasoning effort")
                .setSingleChoiceItems(levels, selected, (dialog, index) -> {
                    String level = levels[index];
                    if (!level.equals(selectedEffort())) {
                        getPreferences(0).edit().putString(effortKey(), level).apply();
                        refreshEffort();
                        if (!busy) setStatus(readyStatus(), DOT_READY, false);
                        if (busy) Toast.makeText(this, level + " applies to your next message", Toast.LENGTH_SHORT).show();
                    }
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show();
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private volatile boolean busy = false;
    /** Kept for the remainder of one agent turn after the reasoning guard requests a no-thinking recovery. */
    private boolean retryWithoutThinking;
    private String recoveryInstruction;
    private boolean scrollPending = false;
    private boolean userDraggingScroll = false;
    /** Whether streamed output is allowed to follow the newest message. User scrolling away disables it. */
    private boolean scrollAutoFollow = true;
    private volatile int epoch = 0;
    private boolean plainFirstTurn;
    private long genStartNano = 0;
    private long firstTokenNano = 0;
    private JSONArray history = new JSONArray();
    /** The bubbles as shown, {role, text} in order, so a saved chat can be drawn again; see ChatStore. */
    private JSONArray bubbles = new JSONArray();
    /** Exact message array passed to the last model request, for the chat's read-only context view. */
    private JSONArray lastRequestContext = new JSONArray();
    private int lastRequestBudget, lastRequestReplyLimit;
    private String lastRequestModel = "";
    private String lastRequestModelId = "";
    private ChatCheckpoint lastCheckpoint;
    private ChatCheckpoint pendingCheckpoint;
    private boolean contextOverrideEnabled;
    private int contextOverridePercent = 100;
    /** History and bubble counts before the current question, its text, and its settings. */
    private int turnHistoryMark = 0, turnBubbleMark = 0, turnViewMark = 0;
    private String turnPrompt = null;
    // Keep tool follow-ups and retries on the effort chosen at submission.
    private String turnEffort;
    /** "draw a whale": what is being drawn this turn (null in other turns), and how many strokes the Canvas shows. */
    private String sketchWhat = null;
    private String turnDrawRaw = null;
    /** The last drawing's strokes as the model wrote them, whole, for "draw it in my Instagram story". */
    private String lastDrawRaw = null;
    /** This drawing goes on into an Instagram story when it is done ("draw a cat in my Instagram story"). */
    private boolean copyAfter = false;
    private boolean drewThisTurn = false;
    private int sketchShown = 0;
    private boolean sketchLoopStopped;
    /** What the last turn drew ("a whale"), for "make it blue"; null when the last turn was no drawing. */
    private String lastSketch = null;
    // What the chat last drew, kept for this turn: the name for strokes the model sends unasked.
    private String turnSketchBefore = null;
    /** Canvas was opened for a drawing, not by the user: the chat goes on as a chat, not as HTML pages (Fold8,
     *  19 Dec 2026: "That's wonderful" after a whale got an HTML page read aloud). */
    private boolean sketchCanvas = false;
    /** Notes from memory for this turn's question (empty: none), and the history index of that question. */
    private String turnNotes = "";
    private int turnNotesAt = -1;
    /** The messages of the last run, as sent: where the next run first differs is where the engine reads again. */
    private static final java.util.List<String> lastSentMessages = new java.util.ArrayList<>();
    /** Where the trimmed chat began last run (ChatContext.keepFrom); 0 is untrimmed. */
    private int keptFrom = 0;
    /** Most tokens of notes in front of one question (ChatContext.tokens' estimate). */
    private static final int NOTES_CAP_TOKENS = 256;
    /** The GitHub build's package, the only one that shows the support link. */
    private static final String SUPPORT_PACKAGE = "com.thinkoff.tensorfold";
    private static final String SUPPORT_URL = "https://buymeacoffee.com/fkvwasecbs";
    private static final String ISSUES_URL = "https://github.com/ThinkOffApp/tensorfold-android/issues";
    /** The open chat's ID in ChatStore; null until its first save. */
    private String chatId = null;
    private TextView chatsBtn;
    /** The open chat was already told it is sent only in part. */
    private boolean contextTrimNoted = false;

    private final Runnable elapsedTicker = new Runnable() {
        @Override
        public void run() {
            if (!busy || firstTokenNano != 0) return;
            double secs = (System.nanoTime() - genStartNano) / 1e9;
            String label = modelLoadedOnce
                    ? String.format("Thinking on device… %.1fs", secs)
                    : String.format("Loading model & prefill… %.1fs", secs);
            statusText.setText(diagnosticsOn() ? label : "Thinking…");
            uiHandler.postDelayed(this, 300);
        }
    };

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private Drawable rounded(int fill, int radiusDp, int strokeColor, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokePx > 0) d.setStroke(strokePx, strokeColor);
        return d;
    }

    private Drawable userGradient(int radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{DEEP_MAGENTA, PURPLE});
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(1, 0x24FFFFFF);
        return d;
    }

    private Drawable circle(int fill, int strokeColor, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        if (strokePx > 0) d.setStroke(strokePx, strokeColor);
        return d;
    }

    private Drawable circleGradient() {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{DEEP_MAGENTA, PURPLE});
        d.setShape(GradientDrawable.OVAL);
        return d;
    }

    /**
     * Engine switches read from the environment. Exact mode: 4-bit experts on the GPU, bit-identical output.
     * Fast mode: 2-bit experts, and the prompt is read in chunks of 128 tokens with the dense layers on the
     * Snapdragon NPU (Hexagon HMX); without that NPU the engine reads the prompt on the GPU.
     */
    /** Fast Mode is the default since 12 Dec 2026 (a tester): an older install is switched to it once. */
    private boolean fastModeOn() {
        return EngineSetup.fastModeOn(this);
    }

    /** The welcome screen's mode line; rewritten when Settings changes the mode. */
    private TextView welcomeSpec;
    private volatile boolean destroyed;

    /**
     * runOnUiThread for this screen: the engine, the GPU check and the model check call back from their own threads,
     * and a callback that lands after the screen closed (rotation, back, system kill) must not touch its views.
     */
    private void onUi(Runnable r) {
        runOnUiThread(() -> {
            if (destroyed || isDestroyed()) return;
            r.run();
        });
    }

    private String welcomeSpecText() {
        ModelSpec m = ModelSpec.current(this);
        if (!m.isQwen4()) return m.summary + " · On-device Vulkan";
        return m.summary + " · On-device Vulkan\n" + (fastModeOn()
                ? "Fast mode is on: 2-bit experts, faster and a little less exact. Exact mode is in Settings."
                : "Exact mode is on. Fast mode (faster, a little less exact) is in Settings.");
    }

    private String modeLabel() {
        String mode = coderMode() ? "Coder" : "Chat";
        if (!ModelSpec.current(this).isQwen4()) return mode + " · 8-bit";
        if (fastModeOn()) mode += " · Fast";
        return mode;
    }

    private String readyStatus() {
        return "Ready · " + modeLabel();
    }

    /**
     * Longest reply in tokens: 768 in chat (the engine's own default of 256 cut answers short; a tester on an S25 Ultra
     * noticed, 11 Dec 2026), and in Canvas whatever the session has left after the prompt (EngineSetup.MAX_REPLY).
     * Canvas asks for a compact page, but 1024 was not enough: on the S26 Ultra (13 Dec 2026) four ribbon pages took
     * 678, 892, exactly 1024 and more than 1024 tokens, and a tap game on the Mac took 1446. 2048 was not enough
     * either when the model thought out loud first: a fireworks page was cut off at 2048 (S26, 14 Dec 2026).
     */
    static final int CHAT_REPLY_TOKENS = EngineSetup.MAX_REPLY, CANVAS_REPLY_TOKENS = EngineSetup.MAX_REPLY;

    private void applyEngineEnv(boolean fastMode) {
        EngineSetup.apply(this, fastMode, canvasMode ? EngineSetup.canvasReplyLimit(this) : CHAT_REPLY_TOKENS);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        android.app.ActivityManager.MemoryInfo m = new android.app.ActivityManager.MemoryInfo();
        getSystemService(android.app.ActivityManager.class).getMemoryInfo(m);
        // UI_HIDDEN alone is a lifecycle event. Check actual pressure as well.
        if (level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_MODERATE ||
                LabMemory.pressured(m.availMem >> 20, m.threshold >> 20, m.lowMemory)) {
            if (PhoneLab.active.get()) PhoneLab.trim.set(true);
            else EngineBridge.releaseUnderPressure(getSystemService(android.app.ActivityManager.class));
        }
    }

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        ServerMode.ensureStarted(this);
        Intent launch = getIntent();
        if (launch != null && LocalMcpProbe.ACTION.equals(launch.getAction())) {
            LocalMcpProbe.runProbe(this);
        } else if (launch != null && LocalMcpProbe.NEWTERMUX_ACTION.equals(launch.getAction())) {
            LocalMcpProbe.runNewTermuxProbe(this, launch.getBooleanExtra("coding", false));
        } else if (launch != null && LocalMcpProbe.SUITE_ACTION.equals(launch.getAction())) {
            LocalMcpProbe.runSuiteProbe(this);
        } else if (launch != null && LocalMcpProbe.PHONE_MCP_DIAG_ACTION.equals(launch.getAction())) {
            LocalMcpProbe.runLocalMcpDiag(this);
        }
        EngineBridge.redirectStderrForDebug(this);
        McpSettings.consumeBootstrap(this);

        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);

        applyEngineEnv(fastModeOn());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            boolean imeVisible;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                imeVisible = insets.isVisible(android.view.WindowInsets.Type.ime());
                android.graphics.Insets sys = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.ime()
                                | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            } else {
                imeVisible = insets.getSystemWindowInsetBottom()
                        > insets.getStableInsetBottom() + dp(80);
                v.setPadding(
                        insets.getSystemWindowInsetLeft(),
                        insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(),
                        insets.getSystemWindowInsetBottom());
            }
            applyKeyboardLayout(imeVisible);
            return insets;
        });
        setContentView(root);

        // 1. Top Navigation Bar
        root.addView(buildTopBar(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View topHairline = new View(this);
        topHairline.setBackgroundColor(BORDER);
        root.addView(topHairline, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));

        // 2. Main Body: Horizontal split (vertical divider) — Chat on left, Live Canvas on right
        splitRow = new LinearLayout(this);
        splitRow.setOrientation(LinearLayout.HORIZONTAL);
        FrameLayout body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        body.addView(splitRow, new FrameLayout.LayoutParams(-1, -1));
        stage = new CanvasStage(this);
        stageLayer = new FrameLayout(this);
        stageLayer.setVisibility(View.GONE);
        body.addView(stageLayer, new FrameLayout.LayoutParams(-1, -1));
        stageStop = new TextView(this);
        stageStop.setText("Stop");
        stageStop.setGravity(Gravity.CENTER);
        stageStop.setTextColor(Color.WHITE);
        stageStop.setBackground(rounded(SURFACE_RAISED, 19, BORDER_STRONG, 1));
        stageStop.setOnClickListener(v -> {
            if (stageGenerating) actionBtn.performClick();
            else voice.stop();
        });
        FrameLayout.LayoutParams stopLp = new FrameLayout.LayoutParams(dp(72), dp(44), Gravity.BOTTOM | Gravity.END);
        stopLp.setMargins(dp(10), dp(10), dp(10), dp(10));
        stageLayer.addView(stageStop, stopLp);
        stageTalk = new TextView(this);
        stageTalk.setGravity(Gravity.CENTER);
        stageTalk.setTextSize(15);
        stageTalk.setTextColor(Color.WHITE);
        stageTalk.setPadding(dp(22), 0, dp(22), 0);
        stageTalk.setVisibility(View.GONE);
        stageTalk.setOnClickListener(v -> {
            faceToFace.letPersonSpeak(true);
            updateVoiceButton(voice.active());
            updateTalkButton();
            uiHandler.postDelayed(this::updateTalkButton, FaceToFaceClient.FLOOR_MS + 200L);
        });
        FrameLayout.LayoutParams talkLp = new FrameLayout.LayoutParams(-2, dp(48), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        talkLp.setMargins(dp(14), dp(14), dp(14), dp(14));
        stageLayer.addView(stageTalk, talkLp);
        stageMic = new TextView(this);
        // It looked like a button and did nothing (16 Dec 2026: "there is no off button at all").
        stageMic.setOnClickListener(v -> toggleFaceToFaceMic());
        stageMic.setGravity(Gravity.CENTER);
        stageMic.setBackground(rounded(SURFACE_RAISED, 16, BORDER_STRONG, 1));
        FrameLayout.LayoutParams micLp = new FrameLayout.LayoutParams(dp(88), dp(34), Gravity.TOP | Gravity.START);
        micLp.setMargins(dp(10), dp(10), dp(10), dp(10));
        stageLayer.addView(stageMic, micLp);
        stageClose = new TextView(this);
        stageClose.setText("✕");
        stageClose.setTextSize(17);
        stageClose.setContentDescription("Close full screen");
        stageClose.setTextColor(Color.WHITE);
        stageClose.setGravity(Gravity.CENTER);
        stageClose.setBackground(rounded(0x30FFFFFF, 22, 0x00000000, 0));
        stageClose.setVisibility(View.GONE);
        stageClose.setOnClickListener(v -> setStageFull(false));
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP | Gravity.END);
        closeLp.setMargins(dp(20), dp(20), dp(20), dp(20));
        stageLayer.addView(stageClose, closeLp);
        // The face's colors, beside the close button (16 Dec 2026). They fade with it.
        stageColors = new LinearLayout(this);
        stageColors.setVisibility(View.GONE);
        for (int i = 0; i < CanvasStage.COLORS.length; i++) {
            final String value = CanvasStage.COLORS[i];
            View dot = new View(this);
            dot.setContentDescription(CanvasStage.LABELS[i]);
            dot.setOnClickListener(v -> {
                boolean lobster = "lobster".equals(getPreferences(0).getString(CanvasStage.AVATAR, "hal"));
                getPreferences(0).edit().putString(lobster ? CanvasStage.LOBSTER_COLOR : CanvasStage.COLOR, value).apply();
                markStageColor();
                stage.refresh();
            });
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(30), dp(30));
            dotLp.setMarginEnd(dp(10));
            stageColors.addView(dot, dotLp);
        }
        FrameLayout.LayoutParams colorsLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        colorsLp.setMargins(dp(24), dp(27), dp(20), dp(20));
        stageLayer.addView(stageColors, colorsLp);
        rootColumn = root;
        stageBody = body;

        // Left pane: Chat (Scroll + Telemetry + Composer)
        chatPane = new LinearLayout(this);
        chatPane.setOrientation(LinearLayout.VERTICAL);
        splitRow.addView(chatPane, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        scroll = new ScrollView(this) {
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
                int action = event.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN) userDraggingScroll = true;
                try {
                    return super.dispatchTouchEvent(event);
                } finally {
                    if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                        userDraggingScroll = false;
                        scrollToBottom();
                    }
                }
            }
        };
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            boolean atEnd = !scroll.canScrollVertically(1);
            if (scrollAutoFollow && y < oldY && !atEnd) setScrollAutoFollow(false);
            else if (!scrollAutoFollow && y > oldY && atEnd) setScrollAutoFollow(true);
        });

        LinearLayout scrollContent = new LinearLayout(this);
        scrollContent.setOrientation(LinearLayout.VERTICAL);
        scrollContent.addOnLayoutChangeListener((v, l, t, r, bottom, ol, ot, or, oldBottom) -> {
            if (busy && bottom > oldBottom) scrollToBottom();
        });
        scrollContent.setPadding(dp(14), dp(14), dp(14), dp(12));
        scroll.addView(scrollContent, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        welcomeContainer = new LinearLayout(this);
        welcomeContainer.setOrientation(LinearLayout.VERTICAL);
        welcomeContainer.setGravity(Gravity.CENTER_HORIZONTAL);
        scrollContent.addView(welcomeContainer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        scrollContent.addView(messages, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        chatPane.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        chatPane.addView(buildUpdateBar(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Telemetry bar
        telemetryBar = buildTelemetryBar();
        chatPane.addView(telemetryBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Composer bar
        chatPane.addView(buildComposerBar(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Vertical divider + Right pane: Live Canvas WebView (hidden until Canvas toggled ON)
        splitDivider = new View(this);
        splitDivider.setBackgroundColor(BORDER_STRONG);
        splitDivider.setVisibility(View.GONE);
        splitRow.addView(splitDivider, new LinearLayout.LayoutParams(
                dp(1), LinearLayout.LayoutParams.MATCH_PARENT));

        canvasPane = buildCanvasPane();
        canvasPane.setVisibility(View.GONE);
        splitRow.addView(canvasPane, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        layoutSplit();

        // Setup voice loop
        PhoneControl.attach(this::takePhoneLine);
        voice = new SpeechLoop(this, new SpeechLoop.Host() {
            public void transcript(String text) {
                if (slackCard != null && slackCard.isShowing() && heardOnCard(text)) return;
                input.setText(text);
                submit();
            }

            public void voiceStatus(String text) {
                setStatus(text, DOT_READY, false);
            }

            public void stageState(String state) {
                voiceState = state;
                updateStage();
            }

            public void selectVoice(android.speech.tts.TextToSpeech tts, android.speech.tts.Voice normal) {
                stageVoice(tts, normal);
            }

            public void voiceActive(boolean active) {
                if (!active) {
                    voiceState = "idle";
                    updateStage();
                }
                if (active) {
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } else {
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
                updateVoiceButton(active);
                updateActionButton();
            }
        });
        voice.silenceMillis(getPreferences(0).getInt("voice_silence_ms", 1500));
        roomTalk = new RoomTalkClient(this, status -> {
            if (status != null && !status.isEmpty()) setStatus(status, DOT_READY, false);
        });
        faceToFace = new FaceToFaceClient(this, new FaceToFaceClient.StatusSink() {
            @Override public void onFaceToFaceStatus(String status) {
                if (status == null || status.isEmpty() || status.startsWith("Group mode: allow")
                        || status.startsWith("Group mode: this phone has no")) faceStage("idle", "");
                if (status != null && !status.isEmpty()) setStatus(status, DOT_READY, false);
                if (input != null) input.setHint(composerHint());
                if (voiceBtn != null) updateVoiceButton(voice.active());
                updateGroupButton();
            }

            @Override public void onFaceToFacePage(String html) {
                if (!canvasMode) toggleCanvasMode();
                loadCanvasHtml(html);
            }

            @Override public void onFaceToFaceNote(String text) {
                addFaceToFaceReply(text);
            }

            @Override public void onFaceToFaceLine(String who, String text) {
                if (who != null) addUserBubble("\uD83D\uDDE8 " + who + ": " + text);
                else addFaceToFaceReply(text);
                stage.talkLine(who != null ? who : RoomTalkStore.load(ChatActivity.this).speakingName, text, who == null);
                updateNewChatButton();
            }
        });
        coWorkOverlay = new CoWorkOverlay(this, this::updateStage);
        faceToFace.setCoWorkOverlay(coWorkOverlay);
        roomTalk.refresh();
        faceToFace.refresh();

        buildWelcomeView();
        refreshModelCheck();
        fetchModelList();
        restoreChat();
        handleSharedTextIntent(getIntent());
        updateActionButton();
        updateNewChatButton();
        updateVoiceButton(false);
        showUnfinishedDriverTest();
        showEngineStartCrash();
        // A shared prompt posted above performs its own check. Give it the first turn.
        if (!getIntent().getBooleanExtra("tf_sim_game", false)) input.post(this::maybeAutoGpuSelfCheck);
        simulatorGame(getIntent());
        handleToolApprovalIntent(getIntent());
        roomsLink(getIntent());
        watchOffline();
        watchThermal();
        // The first-run sheet (a name, what to help with), once; not over the emulator's game check.
        if (!PersonalStartSheet.shown(this) && !getIntent().getBooleanExtra("tf_sim_game", false)) {
            PersonalStartSheet.open(this, null);
        } else if (!getIntent().getBooleanExtra("tf_sim_game", false)) {
            // Release notes on the first three opens of a new version; never on the first-run sheet's open.
            WhatsNew.maybeShow(this);
        }
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && LocalMcpProbe.ACTION.equals(intent.getAction())) {
            LocalMcpProbe.runProbe(this);
            return;
        }
        if (intent != null && LocalMcpProbe.NEWTERMUX_ACTION.equals(intent.getAction())) {
            LocalMcpProbe.runNewTermuxProbe(this, intent.getBooleanExtra("coding", false));
            return;
        }
        if (intent != null && LocalMcpProbe.SUITE_ACTION.equals(intent.getAction())) {
            LocalMcpProbe.runSuiteProbe(this);
            return;
        }
        if (intent != null && LocalMcpProbe.PHONE_MCP_DIAG_ACTION.equals(intent.getAction())) {
            LocalMcpProbe.runLocalMcpDiag(this);
            return;
        }
        if (handleToolApprovalIntent(intent)) return;
        if (Outlook.handleIntent(this, intent)) return;
        if (handleSharedTextIntent(intent)) return;
        roomsLink(intent);
    }

    /** Put Android's shared plain text in the composer as an editable draft; sending remains the user's action. */
    private boolean handleSharedTextIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction()) || input == null) return false;
        CharSequence shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (shared == null || shared.length() == 0) return false;
        boolean doSubmit = intent.getBooleanExtra(EXTRA_DO_SUBMIT,
                intent.getBooleanExtra("do_submit", intent.getBooleanExtra("thenSend", false)));
        input.setText(shared);
        input.setSelection(input.length());
        input.requestFocus();
        input.post(() -> {
            if (doSubmit) {
                submit();
                return;
            }
            android.view.inputmethod.InputMethodManager ime =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (ime != null) ime.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });
        return true;
    }

    /** The chat has a page reply, or a request with the page instructions on it, after its system message. */
    private static boolean hasPageTurn(JSONArray chat) {
        for (int i = 1; i < chat.length(); i++) {
            JSONObject m = chat.optJSONObject(i);
            if (m == null) continue;
            String content = m.optString("content");
            if ("assistant".equals(m.optString("role")) && (BridgesCore.isPage(content) || BridgesCore.isPageNote(content))) return true;
            if ("user".equals(m.optString("role")) && content.contains(CANVAS_TURN)) return true;
        }
        return false;
    }

    private boolean serviceUsable(String service) {
        switch (service) {
            case "Gmail": return GmailTools.usable(this);
            case "Calendar": return CalendarTools.usable(this);
            case "Google Drive": return DriveTools.usable(this);
            case "Slack": return SlackConnection.usable(this);
            case "Outlook": return OutlookTools.usable(this);
            default: return false;
        }
    }

    /** Where the user gets a service that is not connected: Gmail, Calendar and Drive are only in the Play version. */
    private static String serviceWhere(String service) {
        boolean google = service.equals("Gmail") || service.equals("Calendar") || service.equals("Google Drive");
        if (google && !Gmail.OFFERED) return service + " is in the Google Play version of LocalFrontier";
        return "connect it in Settings";
    }

    /** A scanned or tapped localfrontier-rooms:// link (the Add a phone QR code) opens Rooms, which asks first. */
    private void roomsLink(android.content.Intent intent) {
        if (intent == null || intent.getData() == null) return;
        if (!"localfrontier-rooms".equals(intent.getData().getScheme())) return;
        String link = intent.getDataString();
        intent.setData(null);
        RoomsScreen.openLink(this, link, this::enterRoom);
    }

    // ── LocalFrontier Rooms in the chat screen ─────────────────────────

    /** Shows a room in this screen: its messages as bubbles, the message box posting to it. */
    void enterRoom(String slug, String name) {
        if (busy) return;
        if (slug == null || slug.isEmpty()) {
            backToChat();
            return;
        }
        roomSlug = slug;
        roomName = name == null || name.isEmpty() ? slug : name;
        final int my = ++roomEpoch;
        roomShown.clear();
        messages.removeAllViews();
        remixRows.clear();
        welcomeContainer.setVisibility(View.GONE);
        if (topTitle != null) topTitle.setText(roomName);
        input.setHint("Message " + roomName);
        setStatus("Room \u00b7 " + roomName, DOT_READY, false);
        pollRoom(my);
    }

    /** "Chat with <model>" in the rooms list: the one-to-one chat as it was before the room opened. */
    private void backToChat() {
        if (roomSlug == null) return;
        exitRoom();
        messages.removeAllViews();
        remixRows.clear();
        boolean any = bubbles != null && bubbles.length() > 0;
        if (any) drawBubbles(canvasMode);
        welcomeContainer.setVisibility(any ? View.GONE : View.VISIBLE);
        refreshModelCheck();
        scrollToBottom();
    }

    /** Back to the model chat: called by + New and by opening a saved chat. */
    private void exitRoom() {
        if (roomSlug == null) return;
        roomSlug = null;
        roomName = null;
        roomEpoch++;
        roomShown.clear();
        if (topTitle != null) topTitle.setText(ModelSpec.current(this).label + " \u25BE");
        input.setHint(composerHint());
        setStatus("Ready", DOT_READY, false);
    }

    private void pollRoom(int my) {
        final String slug = roomSlug;
        new Thread(() -> {
            java.util.List<RoomTalkCore.Message> got = null;
            String problem = null;
            try { got = RoomsScreen.fetchMessages(this, slug); }
            catch (Exception e) { problem = RoomsScreen.describe(e); }
            final java.util.List<RoomTalkCore.Message> list = got;
            final String err = problem;
            onUi(() -> {
                if (my != roomEpoch) return;
                if (err != null) setStatus("Room: " + err + ". Trying again\u2026", DOT_READY, false);
                else setStatus("Room \u00b7 " + roomName, DOT_READY, false);
                if (list != null) {
                    boolean first = roomShown.isEmpty();
                    String me = RoomsScreen.ownerHandle(this);
                    for (RoomTalkCore.Message m : list) {
                        if (m.id == null || !roomShown.add(m.id)) continue;
                        boolean mine = me != null && me.equalsIgnoreCase(m.sender);
                        if (mine) addUserBubble(m.body == null ? "" : m.body);
                        else addRoomReply(m);
                    }
                    if (first) scrollToBottom();
                }
                uiHandler.postDelayed(() -> { if (my == roomEpoch && !destroyed) pollRoom(my); }, 4000);
            });
        }, "room-poll").start();
    }

    private void postToRoom(String text) {
        final String slug = roomSlug;
        final int my = roomEpoch;
        input.setText("");
        addUserBubble(text);
        new Thread(() -> {
            String problem = null;
            String id = null;
            try { id = RoomsScreen.postAsOwner(this, slug, text); }
            catch (Exception e) { problem = RoomsScreen.describe(e); }
            final String err = problem;
            final String postedId = id;
            onUi(() -> {
                if (my != roomEpoch) return;
                if (postedId != null) roomShown.add(postedId);
                if (err != null) setStatus("Not sent: " + err, DOT_READY, false);
            });
        }, "room-send").start();
    }

    /** Someone else in the room: their name and time above the words, on the left like the model's answers. */
    private void addRoomReply(RoomTalkCore.Message m) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(SURFACE, 18, BORDER, 1));
        box.setPadding(dp(14), dp(8), dp(14), dp(10));
        String who = m.fromName != null && !m.fromName.isEmpty() ? m.fromName : m.sender;
        String when = m.createdAt != null && m.createdAt.length() >= 16 ? "  " + m.createdAt.substring(11, 16) + " UTC" : "";
        TextView name = new TextView(this);
        name.setText((who == null ? "" : who) + when);
        name.setTextSize(12);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(m.isHuman ? LAVENDER : 0xFF9A9AB0);
        box.addView(name);
        TextView v = new TextView(this);
        v.setText(m.body == null ? "" : m.body);
        v.setTextSize(15.5f);
        v.setTextColor(Color.WHITE);
        v.setTextIsSelectable(true);
        box.addView(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(44);
        lp.bottomMargin = dp(10);
        messages.addView(box, lp);
        scrollToBottom();
    }

    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(0xEB08080C);
        bar.setPadding(dp(12), dp(6), dp(12), dp(4));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        // Far left: a small arrow that opens LocalFrontier Rooms (19 Dec 2026), or how to install them.
        TextView roomsBtn = new TextView(this);
        roomsBtn.setText("\u2039");
        roomsBtn.setTextSize(26);
        roomsBtn.setTextColor(LAVENDER);
        roomsBtn.setPadding(dp(4), 0, dp(10), dp(3));
        roomsBtn.setContentDescription("Rooms");
        roomsBtn.setOnClickListener(v -> RoomsScreen.open(this, this::enterRoom));
        actions.addView(roomsBtn);

        // Left: New chat pill
        newChatBtn = new TextView(this);
        newChatBtn.setText("+ New");
        newChatBtn.setContentDescription("New chat");
        newChatBtn.setTextSize(13);
        newChatBtn.setTypeface(null, Typeface.BOLD);
        newChatBtn.setTextColor(LAVENDER);
        newChatBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        newChatBtn.setBackground(rounded(SURFACE, 14, BORDER, 1));
        newChatBtn.setOnClickListener(v -> startNewChat());
        newChatBtn.setOnLongClickListener(v -> { choosePrompt(); return true; });
        actions.addView(newChatBtn);

        chatsBtn = new TextView(this);
        chatsBtn.setText("Chats");
        chatsBtn.setContentDescription("Chats");
        chatsBtn.setTextSize(13);
        chatsBtn.setTypeface(null, Typeface.BOLD);
        chatsBtn.setTextColor(LAVENDER);
        chatsBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        chatsBtn.setBackground(rounded(SURFACE, 14, BORDER, 1));
        chatsBtn.setOnClickListener(v -> showChats());
        LinearLayout.LayoutParams chatsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chatsLp.setMargins(dp(6), 0, 0, 0);
        actions.addView(chatsBtn, chatsLp);

        View spacer = new View(this);
        actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // Right: Canvas split toggle + chat menu
        canvasToggleBtn = new TextView(this);
        canvasToggleBtn.setText("Canvas");
        canvasToggleBtn.setContentDescription("Canvas");
        canvasToggleBtn.setTextSize(12);
        canvasToggleBtn.setTypeface(null, Typeface.BOLD);
        canvasToggleBtn.setTextColor(TEXT_MUTED);
        canvasToggleBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        canvasToggleBtn.setBackground(rounded(SURFACE, 14, BORDER, 1));
        canvasToggleBtn.setOnClickListener(v -> {
            toggleCanvasMode();
            saveChat();
        });
        LinearLayout.LayoutParams canvasLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        canvasLp.setMarginEnd(dp(6));
        actions.addView(canvasToggleBtn, canvasLp);

        // Group mode, beside Canvas (16 Dec 2026).
        groupBtn = new TextView(this);
        groupBtn.setText("\uD83D\uDC65");
        groupBtn.setTextSize(15);
        groupBtn.setGravity(Gravity.CENTER);
        groupBtn.setContentDescription("Group mode");
        groupBtn.setOnClickListener(v -> toggleGroupMode());
        LinearLayout.LayoutParams groupLp = new LinearLayout.LayoutParams(dp(34), dp(30));
        groupLp.setMarginEnd(dp(6));
        if (!FaceToFaceStore.OFFERED) groupBtn.setVisibility(View.GONE);
        actions.addView(groupBtn, groupLp);
        updateGroupButton();

        stageFullBtn = new TextView(this);
        stageFullBtn.setText("⛶");
        stageFullBtn.setTextSize(15);
        stageFullBtn.setContentDescription("Full screen");
        stageFullBtn.setTextColor(LAVENDER);
        stageFullBtn.setGravity(Gravity.CENTER);
        stageFullBtn.setBackground(rounded(SURFACE, 14, BORDER, 1));
        stageFullBtn.setVisibility(View.GONE);
        stageFullBtn.setOnClickListener(v -> setStageFull(true));
        LinearLayout.LayoutParams fullLp = new LinearLayout.LayoutParams(dp(34), dp(30));
        fullLp.setMarginEnd(dp(6));
        actions.addView(stageFullBtn, fullLp);

        settingsBtn = new TextView(this);
        settingsBtn.setText("···");
        settingsBtn.setContentDescription("Chat menu");
        settingsBtn.setTextSize(15);
        settingsBtn.setTypeface(null, Typeface.BOLD);
        settingsBtn.setTextColor(LAVENDER);
        settingsBtn.setGravity(Gravity.CENTER);
        settingsBtn.setBackground(rounded(SURFACE, 14, BORDER, 1));
        settingsBtn.setOnClickListener(v -> showChatMenu());
        actions.addView(settingsBtn, new LinearLayout.LayoutParams(dp(34), dp(30)));
        bar.addView(actions, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        topTitle = title;
        title.setText(ModelSpec.current(this).label + " \u25BE");
        title.setTextSize(15);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER);
        title.setMinHeight(dp(28));
        title.setContentDescription("Model: " + ModelSpec.current(this).label + ". Tap to choose another");
        title.setOnClickListener(v -> showModelSwitcher());
        bar.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView sub = new TextView(this);
        sub.setText("System prompt");
        sub.setContentDescription("View system prompt");
        sub.setOnClickListener(v -> showPrompt());
        sub.setTextSize(12f);
        sub.setTextColor(TEXT_MUTED);
        sub.setSingleLine(true);
        sub.setGravity(Gravity.CENTER);
        sub.setMinHeight(dp(36));
        sub.setPadding(dp(12), dp(4), dp(12), dp(4));
        bar.addView(sub, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        return bar;
    }

    private void showChatMenu() {
        new AlertDialog.Builder(this)
                .setItems(new String[]{"Go to top", "System prompt", "Settings"}, (dialog, which) -> {
                    if (which == 0) scroll.post(() -> scroll.fullScroll(View.FOCUS_UP));
                    else if (which == 1) showPrompt();
                    else showVoiceSettings();
                })
                .show();
    }

    private View buildTelemetryBar() {
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);

        View hairline = new View(this);
        hairline.setBackgroundColor(BORDER);
        wrapper.addView(hairline, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(0xD115151E);
        row.setPadding(dp(12), dp(6), dp(12), dp(6));

        statusDot = new View(this);
        statusDot.setBackground(circle(DOT_READY, 0, 0));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotLp.setMarginEnd(dp(8));
        row.addView(statusDot, dotLp);

        statusSpinner = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        statusSpinner.setIndeterminateTintList(ColorStateList.valueOf(HOTPINK));
        statusSpinner.setVisibility(View.GONE);
        LinearLayout.LayoutParams spinLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        spinLp.setMarginEnd(dp(7));
        row.addView(statusSpinner, spinLp);

        // After a reply: "about N words a second" and a heat dot above the technical numbers; a tap hides or shows them.
        LinearLayout statusCol = new LinearLayout(this);
        statusCol.setOrientation(LinearLayout.VERTICAL);
        friendlyRow = new LinearLayout(this);
        friendlyRow.setOrientation(LinearLayout.HORIZONTAL);
        friendlyRow.setGravity(Gravity.CENTER_VERTICAL);
        friendlyRow.setVisibility(View.GONE);
        friendlyWords = new TextView(this);
        friendlyWords.setTextSize(12);
        friendlyWords.setTypeface(null, Typeface.BOLD);
        friendlyWords.setTextColor(TEXT_SOFT);
        friendlyWords.setSingleLine(true);
        friendlyRow.addView(friendlyWords);
        heatDot = new View(this);
        LinearLayout.LayoutParams heatLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        heatLp.setMarginStart(dp(8));
        heatLp.setMarginEnd(dp(4));
        friendlyRow.addView(heatDot, heatLp);
        heatLabel = new TextView(this);
        heatLabel.setTextSize(11);
        heatLabel.setTextColor(TEXT_MUTED);
        heatLabel.setSingleLine(true);
        friendlyRow.addView(heatLabel);
        statusCol.addView(friendlyRow);

        statusText = new TextView(this);
        statusText.setTextSize(11);
        statusText.setTypeface(Typeface.MONOSPACE);
        statusText.setTextColor(TEXT_MUTED);
        statusText.setMaxLines(2);
        statusText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusCol.addView(statusText);
        statusCol.setOnClickListener(v -> {
            if (friendlyRow.getVisibility() != View.VISIBLE) return;
            boolean show = !getPreferences(0).getBoolean("stats_technical", true);
            getPreferences(0).edit().putBoolean("stats_technical", show).apply();
            updateFriendlyStats();
        });
        row.addView(statusCol, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Compact A: ⏸ while following the live bottom; ↓ when the user scrolled away. Jump-to-top stays in the menu.
        followBtn = new TextView(this);
        followBtn.setTextSize(16);
        followBtn.setTextColor(LAVENDER);
        followBtn.setGravity(Gravity.CENTER);
        followBtn.setMinWidth(dp(28));
        followBtn.setMinHeight(dp(28));
        followBtn.setPadding(dp(4), 0, dp(4), 0);
        followBtn.setBackground(null);
        followBtn.setFocusable(false);
        followBtn.setFocusableInTouchMode(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) followBtn.setDefaultFocusHighlightEnabled(false);
        followBtn.setOnClickListener(v -> {
            if (!scrollAutoFollow) {
                // An explicit jump ends a selection pause and any fling away from the newest reply.
                View focused = scroll.findFocus();
                if (focused instanceof SelectableTextView) focused.clearFocus();
                scroll.fling(0);
                setScrollAutoFollow(true);
            } else setScrollAutoFollow(false);
        });
        refreshScrollFollow();
        row.addView(followBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Keep model effort beside the live status so it stays visible without consuming composer width.
        effortBtn = new TextView(this);
        effortBtn.setTextSize(11.5f);
        effortBtn.setTextColor(LAVENDER);
        effortBtn.setGravity(Gravity.CENTER);
        effortBtn.setMinWidth(dp(0));
        effortBtn.setMinHeight(dp(0));
        effortBtn.setPadding(dp(5), 0, dp(3), 0);
        effortBtn.setBackground(null);
        effortBtn.setOnClickListener(v -> showEffort());
        refreshEffort();
        row.addView(effortBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        offlineBadge = new TextView(this);
        offlineBadge.setText("✈️ No internet needed");
        offlineBadge.setTextSize(10.5f);
        offlineBadge.setTypeface(null, Typeface.BOLD);
        offlineBadge.setTextColor(LAVENDER);
        offlineBadge.setSingleLine(true);
        offlineBadge.setBackground(rounded(SURFACE_RAISED, 10, 0, 0));
        offlineBadge.setPadding(dp(7), dp(2), dp(7), dp(2));
        offlineBadge.setContentDescription("Offline: no internet needed");
        offlineBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        badgeLp.setMarginStart(dp(7));
        row.addView(offlineBadge, badgeLp);

        wrapper.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return wrapper;
    }

    /** The stats line's plain-words part: the last reply's words a second and the heat dot (FriendlyStats). */
    private LinearLayout friendlyRow;
    private TextView friendlyWords, heatLabel;
    private View heatDot;
    /** The last reply's measured decode speed in tokens a second; 0 when there is no measurement. */
    private double lastDecodeTokPerSec = 0;
    private Object thermalWatch;

    /** The phone's thermal status now (PowerManager), or -1 where Android cannot tell (before Android 10). */
    private int thermalStatus() {
        if (android.os.Build.VERSION.SDK_INT < 29) return -1;
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        return pm == null ? -1 : pm.getCurrentThermalStatus();
    }

    /**
     * Shows "about N words a second" and the heat dot after a reply with a measured speed, never while a reply is being
     * written, and the technical line under it unless a tap hid it.
     */
    private boolean diagnosticsOn() {
        return EngineSetup.prefs(this).getBoolean("diagnostics", false);
    }

    private void updateFriendlyStats() {
        if (!diagnosticsOn() && friendlyRow != null) {
            friendlyRow.setVisibility(View.GONE);
            statusText.setVisibility(View.VISIBLE);
            return;
        }
        if (friendlyRow == null) return;
        String words = busy ? null : FriendlyStats.wordsLine(lastDecodeTokPerSec);
        if (words == null) {
            friendlyRow.setVisibility(View.GONE);
            statusText.setVisibility(View.VISIBLE);
            return;
        }
        friendlyWords.setText(words);
        int t = thermalStatus();
        if (t < 0) {
            heatDot.setVisibility(View.GONE);
            heatLabel.setVisibility(View.GONE);
        } else {
            FriendlyStats.Heat heat = FriendlyStats.heat(t);
            int color = heat == FriendlyStats.Heat.COOL ? 0xFF4CD985 : heat == FriendlyStats.Heat.WARM ? 0xFFFFB833 : 0xFFFF3B30;
            heatDot.setBackground(circle(color, 0, 0));
            heatLabel.setText(heat.label);
            heatDot.setVisibility(View.VISIBLE);
            heatLabel.setVisibility(View.VISIBLE);
            friendlyRow.setContentDescription(words + ", phone is " + heat.label);
        }
        friendlyRow.setVisibility(View.VISIBLE);
        statusText.setVisibility(getPreferences(0).getBoolean("stats_technical", true) ? View.VISIBLE : View.GONE);
    }

    private int chatPromptBudget(int replyLimit) {
        int budget = EngineSetup.promptBudget(this, replyLimit);
        return contextOverrideEnabled ? Math.max(128, budget * contextOverridePercent / 100) : budget;
    }

    /** Keeps the heat dot current while the app is open (Android 10 and later). */
    // https://github.com/brianreborn/tensorfold-android/issues/4
    // Queue opt-in condition notices here for the next safe turn or tool boundary.
    private void watchThermal() {
        if (android.os.Build.VERSION.SDK_INT < 29) return;
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        if (pm == null) return;
        android.os.PowerManager.OnThermalStatusChangedListener l = status -> onUi(this::updateFriendlyStats);
        pm.addThermalStatusListener(getMainExecutor(), l);
        thermalWatch = l;
    }

    /** "No internet needed": shown while the phone has no network, since the model answers the same without one. */
    private TextView offlineBadge;
    private android.net.ConnectivityManager.NetworkCallback offlineWatch;

    /**
     * Watches whether the phone has a network (the default network's callbacks; read only, nothing is reached) to show
     * or hide the offline badge.
     */
    private void watchOffline() {
        android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
        if (cm == null) return;
        offlineBadge.setVisibility(cm.getActiveNetwork() == null ? View.VISIBLE : View.GONE);
        offlineWatch = new android.net.ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(android.net.Network network) {
                onUi(() -> offlineBadge.setVisibility(View.GONE));
            }

            @Override
            public void onLost(android.net.Network network) {
                onUi(() -> {
                    android.net.ConnectivityManager c = getSystemService(android.net.ConnectivityManager.class);
                    offlineBadge.setVisibility(c == null || c.getActiveNetwork() == null ? View.VISIBLE : View.GONE);
                });
            }
        };
        try {
            cm.registerDefaultNetworkCallback(offlineWatch);
        } catch (RuntimeException e) {
            offlineWatch = null;   // too many callbacks registered (should not happen): the badge just stays as it is
        }
    }

    private View buildComposerBar() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(0xF208080C);
        outer.setPadding(dp(12), dp(8), dp(12), dp(10));

        composerBox = new LinearLayout(this);
        composerBox.setOrientation(LinearLayout.HORIZONTAL);
        composerBox.setGravity(Gravity.BOTTOM);
        composerBox.setBaselineAligned(false);   // it pushed the buttons up, cut off at the top
        composerBox.setBackground(rounded(SURFACE, 22, BORDER, 1));
        composerBox.setPadding(dp(14), dp(4), dp(6), dp(4));

        input = new EditText(this);
        if ("github".equals(BuildConfig.FLAVOR)) {
            coding = new NewTermuxCoding(this);
            projects = new ProjectMenu(this, input, coding, () -> project, this::changeProject,
                    () -> !busy && !canvasMode && getPreferences(0).getBoolean(AgentTools.PREF, true));
            TextView plus = new TextView(this);
            plus.setText("+");
            plus.setContentDescription("Project and chat tools");
            plus.setGravity(Gravity.CENTER);
            plus.setTextColor(LAVENDER);
            plus.setTextSize(24);
            plus.setOnClickListener(v -> showProjects());
            composerBox.setPadding(dp(2), dp(4), dp(6), dp(4));
            composerBox.addView(plus, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        input.setHint(composerHint());
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(TEXT_DIM);
        input.setTextSize(15.5f);
        input.setBackground(null);
        input.setMinLines(1);
        input.setMaxLines(5);
        input.setPadding(0, dp(8), dp(6), dp(8));
        input.setOnFocusChangeListener((v, hasFocus) -> composerBox.setBackground(
                rounded(SURFACE, 22, hasFocus ? 0x8CFF69B4 : BORDER, 1)));
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { updateActionButton(); }
        });
        composerBox.addView(input, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        voiceBtn = new TextView(this);
        voiceBtn.setText("🎤");
        voiceBtn.setTextSize(16);
        voiceBtn.setTypeface(null, Typeface.BOLD);
        voiceBtn.setGravity(Gravity.CENTER);
        voiceBtn.setOnClickListener(v -> {
            if (!EngineBridge.ready()) return;
            boolean wasActive = voice.active();
            // Face to face already listens. The chat's own voice next to it answered the same question a second time,
            // over the other phone, and with Canvas on as a page of code (16 Dec 2026, asking about Nasdaq).
            if (!wasActive && FaceToFaceStore.load(this).enabled) {
                toggleFaceToFaceMic();
                return;
            }
            voice.toggle();
            if (wasActive) setStatus("Voice paused", DOT_READY, false);
        });
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        micLp.setMargins(dp(2), dp(3), dp(6), dp(3));
        composerBox.addView(voiceBtn, micLp);

        actionBtn = new TextView(this);
        actionBtn.setTextSize(16);
        actionBtn.setTypeface(null, Typeface.BOLD);
        actionBtn.setGravity(Gravity.CENTER);
        actionBtn.setOnClickListener(v -> {
            if (busy) {
                stoppedByUser = true;
                if (pendingToolApproval != null) {
                    Runnable deny = pendingToolApproval.deny;
                    dismissToolApprovalCard();
                    deny.run();
                    return;
                }
                Thread pending=mcpWorker;if(pending!=null)pending.interrupt();
                PhoneControl.stop();
                voice.stop();
                CalloTurn.Signal running=chatSignal;
                if(running!=null)running.cancel();
                setStatus("Stopping generation…", HOTPINK, true);
            } else if (groupStop) {
                faceToFace.letPersonSpeak(true);
                updateActionButton();
            } else {
                submit();
            }
        });
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        actLp.setMargins(0, dp(3), 0, dp(3));
        composerBox.addView(actionBtn, actLp);

        outer.addView(composerBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return outer;
    }

    /** Keep the composer and newest message visible when the keyboard takes most of a portrait screen. */
    private void applyKeyboardLayout(boolean visible) {
        if (keyboardCompactMode == visible) return;
        keyboardCompactMode = visible;
        // Keep the status/telemetry bar visible while the OSK is open. Hiding it made a
        // running coding turn look frozen because Thinking/Writing/Ready disappeared.
        if (telemetryBar != null) telemetryBar.setVisibility(View.VISIBLE);
        if (input != null) input.setMaxLines(visible ? 3 : 5);
        if (visible && scroll != null) scroll.post(() -> scrollToBottom());
    }

    private PromptTemplates oneShot;

    private PromptTemplates activePrompt() {
        return oneShot != null ? oneShot : PromptTemplates.current(getPreferences(0), coderMode(), systemInstruction());
    }

    private boolean promptRisk(boolean tools, McpSettings.Selected suite) {
        return ModelSpec.current(this) == ModelSpec.QWEN4_ADDED || tools && (
                (suite != null && !suite.bindings.isEmpty()) || PhoneControl.enabled(this)
                || WebSearch.key(this) != null || GmailTools.usable(this) || CalendarTools.usable(this)
                || DriveTools.usable(this) || OutlookTools.usable(this) || SlackConnection.usable(this));
    }

    private void choosePrompt() {
        if (busy) return;
        PromptTemplates.choose(this, systemInstruction(), t -> {
            if (busy) return;
            startNewChat();
            oneShot = t;
            Toast.makeText(this, "Custom instructions for this chat", Toast.LENGTH_SHORT).show();
        });
    }

    private void changeProject(CodingWorkspace next) {
        if (busy) return;
        projects.clear();
        project = next;
        keptFrom = 0;
        saveChat();
        Toast.makeText(this, next == null ? "Project closed" : next.cwd(), Toast.LENGTH_SHORT).show();
    }

    private McpSettings.Selected projectSuite(McpSettings.Selected base) throws Exception {
        base = ManagedProviders.attach(this, chatId, base);
        if (project == null || coding == null || canvasMode) return base;
        return CodingTools.attach(this, base, coding.catalog(), coderMode());
    }

    private void showProjects() {
        projects.clear();
        boolean tools = !canvasMode && getPreferences(0).getBoolean(AgentTools.PREF, true);
        if (tools && McpSettings.selected == null && !busy) {
            new Thread(() -> {
                ensureMcpSuiteForChat();
                onUi(() -> { if (!destroyed && !busy) showProjectMenu(); });
            }, "project-tools").start();
            return;
        }
        showProjectMenu();
    }

    private void showProjectMenu() {
        boolean tools = !canvasMode && getPreferences(0).getBoolean(AgentTools.PREF, true);
        try {
            McpSettings.Selected base = tools ? McpSettings.selected : null;
            McpSettings.Selected suite = projectSuite(base);
            int reply = EngineSetup.replyLimit(this, CHAT_REPLY_TOKENS);
            String config = ModelSpec.current(this).label + " · " + (coderMode() ? "Coder" : "Chat")
                    + " · " + selectedEffort() + "\nContext  " + EngineSetup.contextTokens(this)
                    + "\nInput  " + chatPromptBudget(reply) + "\nReply  " + reply
                    + "\nTool calls  " + ChatOptions.read(getPreferences(0), coderMode()).calls
                    + "\nMCP tools  " + (base == null ? 0 : base.bindings.size())
                    + "\nProject tools  " + (suite == base ? "Off" : coderMode() ? "Core and on demand" : "On demand")
                    + (project == null ? "" : "\nNewTermux  " + project.root + "\nWorking directory  " + project.cwd());
            projects.show(suite, this::showPrompt, config, this::showVoiceSettings);
        } catch (Exception e) {
            Toast.makeText(this, "Tool setup failed. " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String messageContent(JSONObject message) {
        if (message == null) return "";
        Object raw = message.opt("content");
        if (raw == null || raw == JSONObject.NULL) return "";
        if (raw instanceof String) return (String) raw;
        return raw instanceof JSONArray ? ChatDetails.pretty(raw.toString()) : String.valueOf(raw);
    }

    private ScrollView scrollableDialogText(String text) {
        TextView body = new TextView(this);
        body.setId(android.R.id.message);
        body.setText(text);
        body.setTextColor(TEXT_SOFT);
        body.setTextSize(14f);
        body.setLineSpacing(dp(2), 1f);
        body.setPadding(dp(20), dp(12), dp(20), dp(8));
        body.setTextIsSelectable(true);
        body.setSingleLine(false);
        body.setHorizontallyScrolling(false);
        body.setEllipsize(null);
        ScrollView scroll = scrolling(body);
        int maxH = Math.min((int) (getResources().getDisplayMetrics().heightPixels * 0.65f), dp(520));
        scroll.setLayoutParams(new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, maxH));
        return scroll;
    }

    private void showPrompt() {
        JSONObject first = (lastRequestContext.length() > 0 ? lastRequestContext : history).optJSONObject(0);
        boolean fresh = first == null;
        String text = fresh ? activePrompt().finish(activePrompt().body,
                promptRisk(getPreferences(0).getBoolean(AgentTools.PREF, true), McpSettings.selected))
                : "system".equals(first.optString("role")) ? messageContent(first) : "No system message";
        if (text == null || text.trim().isEmpty()) text = "(No system text recorded for this chat.)";
        if (project != null && !canvasMode && getPreferences(0).getBoolean(AgentTools.PREF, true)
                && !text.contains(project.instructions()))
            text += "\n\nNext request" + project.instructions();
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(fresh ? "Instructions before setup" : "Chat system prompt")
                .setView(scrollableDialogText(text))
                .setPositiveButton("Close", null)
                .setNeutralButton("New from template", (d, i) -> choosePrompt())
                .show();
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setEnabled(!busy);
    }

    private void startNewChat() {
        if (busy) return;
        clearChat();
        input.postDelayed(() -> {
            if (destroyed || chatId != null) return;
            input.requestFocus();
            android.view.inputmethod.InputMethodManager ime =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (ime != null) ime.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        }, 120);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        boolean handled = super.dispatchKeyEvent(event);
        if (event.getAction() == android.view.KeyEvent.ACTION_DOWN && event.isPrintingKey()
                && input != null && input.hasFocus()) {
            android.view.InputDevice device = event.getDevice();
            boolean hardware = device != null && !device.isVirtual()
                    && (device.getSources() & android.view.InputDevice.SOURCE_KEYBOARD) != 0;
            if (hardware) {
                getPreferences(0).edit().putBoolean("hardware_keyboard_detected", true).apply();
                if (keyboardCompactMode) {
                    android.view.inputmethod.InputMethodManager ime =
                            (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (ime != null) ime.hideSoftInputFromWindow(input.getWindowToken(), 0);
                }
            }
        }
        return handled;
    }

    private LinearLayout buildCanvasPane() {
        LinearLayout pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setBackgroundColor(0xFF07060D);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(SURFACE);
        header.setPadding(dp(12), dp(8), dp(10), dp(8));

        TextView label = new TextView(this);
        label.setText("Live Canvas");
        label.setTextSize(13);
        label.setTypeface(null, Typeface.BOLD);
        label.setTextColor(LAVENDER);
        header.addView(label, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView reload = new TextView(this);
        reload.setText("Reload");
        reload.setTextSize(11.5f);
        reload.setTextColor(TEXT_SOFT);
        reload.setPadding(dp(8), dp(4), dp(8), dp(4));
        reload.setBackground(rounded(SURFACE_RAISED, 10, BORDER, 1));
        reload.setOnClickListener(v -> {
            if (lastCanvasHtml != null) loadCanvasHtml(lastCanvasHtml);
        });
        header.addView(reload);

        TextView share = new TextView(this);
        share.setText("Share");
        share.setTextSize(11.5f);
        share.setTextColor(TEXT_SOFT);
        share.setPadding(dp(8), dp(4), dp(8), dp(4));
        share.setBackground(rounded(SURFACE_RAISED, 10, BORDER, 1));
        share.setContentDescription("Share page");
        share.setOnClickListener(v -> shareCanvasPage());
        LinearLayout.LayoutParams shareLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        shareLp.setMarginStart(dp(6));
        header.addView(share, shareLp);

        pane.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        FrameLayout frame = new FrameLayout(this);
        pane.addView(frame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        canvasFrame = frame;
        canvasWebView = new WebView(this);
        canvasWebView.setBackgroundColor(0xFF07060D);
        WebSettings ws = canvasWebView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setDomStorageEnabled(false);
        // Model-written pages stay on the phone: no network loads, no navigation away, and any request that is not
        // inline data gets an empty answer. The page's CSP (loadCanvasHtml) also covers fetch and WebSocket.
        ws.setBlockNetworkLoads(true);
        canvasWebView.setWebViewClient(new android.webkit.WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                return true;
            }

            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view,
                    android.webkit.WebResourceRequest request) {
                String scheme = request.getUrl().getScheme();
                if ("data".equals(scheme) || "blob".equals(scheme) || "about".equals(scheme)) return null;
                return new android.webkit.WebResourceResponse("text/plain", "utf-8",
                        new java.io.ByteArrayInputStream(new byte[0]));
            }
        });
        // A model-written page with one slip in its script draws nothing and says nothing (S26, 13 Dec: three of five
        // pages). The web view reports the slip as a console error; Canvas shows it and offers to send it back.
        canvasWebView.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                    showCanvasError(m.message(), m.lineNumber());
                }
                return true;
            }
        });
        watchCanvasSize();
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        frame.addView(canvasWebView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        canvasEmptyHint = new TextView(this);
        canvasEmptyHint.setText(CANVAS_HINT);
        canvasEmptyHint.setTextColor(TEXT_MUTED);
        canvasEmptyHint.setTextSize(13.5f);
        canvasEmptyHint.setGravity(Gravity.CENTER);
        canvasEmptyHint.setPadding(dp(24), dp(24), dp(24), dp(24));
        frame.addView(canvasEmptyHint, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        canvasErrorBar = new LinearLayout(this);
        canvasErrorBar.setOrientation(LinearLayout.HORIZONTAL);
        canvasErrorBar.setGravity(Gravity.CENTER_VERTICAL);
        canvasErrorBar.setBackgroundColor(0xF01A1420);
        canvasErrorBar.setPadding(dp(12), dp(8), dp(10), dp(8));
        canvasErrorBar.setVisibility(View.GONE);
        canvasErrorText = new TextView(this);
        canvasErrorText.setTextSize(12);
        canvasErrorText.setTextColor(TEXT_SOFT);
        canvasErrorText.setMaxLines(3);
        canvasErrorText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        canvasErrorBar.addView(canvasErrorText, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView fix = new TextView(this);
        fix.setText("Fix it");
        fix.setTextSize(12.5f);
        fix.setTypeface(null, Typeface.BOLD);
        fix.setTextColor(Color.WHITE);
        fix.setPadding(dp(12), dp(6), dp(12), dp(6));
        fix.setBackground(userGradient(12));
        fix.setOnClickListener(v -> fixCanvasError());
        LinearLayout.LayoutParams fixLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fixLp.setMarginStart(dp(10));
        canvasErrorBar.addView(fix, fixLp);
        frame.addView(canvasErrorBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        return pane;
    }

    /** The Christmas lobster in the logo's place. With Canvas on, the stage has a face already. */
    private void showGreeting() {
        if (welcomeLogo == null) return;
        boolean lobster = christmasGreeting != null && !canvasMode && getPreferences(0).getBoolean(CanvasStage.CHRISTMAS, true);
        if (christmasGreeting != null) christmasGreeting.setVisibility(lobster ? View.VISIBLE : View.GONE);
        welcomeLogo.setVisibility(lobster ? View.GONE : View.VISIBLE);
    }

    private void buildWelcomeView() {
        welcomeContainer.removeAllViews();

        // Logo badge
        FrameLayout logoBadge = new FrameLayout(this);
        logoBadge.setBackground(circle(SURFACE, 0x59FF69B4, dp(1)));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.tensorfold_logo);
        FrameLayout.LayoutParams logoLp = new FrameLayout.LayoutParams(dp(44), dp(44));
        logoLp.gravity = Gravity.CENTER;
        logoBadge.addView(logo, logoLp);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(66), dp(66));
        badgeLp.topMargin = dp(18);
        badgeLp.bottomMargin = dp(12);
        welcomeContainer.addView(logoBadge, badgeLp);
        welcomeLogo = logoBadge;
        christmasGreeting = null;
        if (CanvasStage.christmasSeason(java.util.Calendar.getInstance())) {
            LinearLayout greeting = new LinearLayout(this);
            greeting.setGravity(Gravity.CENTER);
            ImageView lobster = new ImageView(this);
            lobster.setImageResource(R.drawable.christmas_lobster);
            lobster.setContentDescription("Christmas greeting");
            greeting.addView(lobster, new LinearLayout.LayoutParams(dp(84), dp(96)));
            TextView merry = new TextView(this);
            merry.setText("Merry\nChristmas!");
            merry.setTextSize(22);
            merry.setTypeface(null, Typeface.BOLD);
            merry.setTextColor(0xFFFF69B4);
            merry.setPadding(dp(14), 0, 0, 0);
            greeting.addView(merry);
            LinearLayout.LayoutParams greetingLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            greetingLp.topMargin = dp(10);
            greetingLp.bottomMargin = dp(8);
            welcomeContainer.addView(greeting, greetingLp);
            christmasGreeting = greeting;
        }
        showGreeting();

        // Model Title
        TextView modelTitle = new TextView(this);
        modelTitle.setText(ModelSpec.current(this).label);
        modelTitle.setTextSize(22);
        modelTitle.setTypeface(null, Typeface.BOLD);
        modelTitle.setTextColor(Color.WHITE);
        modelTitle.setGravity(Gravity.CENTER);
        welcomeContainer.addView(modelTitle);

        // Powered by TensorFold pill
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(rounded(SURFACE_RAISED, 18, 0x52FF69B4, 1));
        pill.setPadding(dp(12), dp(5), dp(12), dp(5));

        ImageView pillLogo = new ImageView(this);
        pillLogo.setImageResource(R.drawable.tensorfold_logo);
        pill.addView(pillLogo, new LinearLayout.LayoutParams(dp(14), dp(14)));

        TextView pillText = new TextView(this);
        pillText.setText("  Powered by TensorFold, Android edition  ");
        pillText.setTextSize(12);
        pillText.setTypeface(null, Typeface.BOLD);
        pillText.setTextColor(LAVENDER);
        pill.addView(pillText);

        ImageView pillHeart = new ImageView(this);
        pillHeart.setImageResource(R.drawable.thinkoff_heart);
        pill.addView(pillHeart, new LinearLayout.LayoutParams(dp(12), dp(12)));

        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pillLp.topMargin = dp(8);
        welcomeContainer.addView(pill, pillLp);

        // Subtitle
        TextView spec = new TextView(this);
        spec.setText(welcomeSpecText());
        welcomeSpec = spec;
        spec.setGravity(Gravity.CENTER);
        spec.setTextSize(12);
        spec.setTextColor(TEXT_MUTED);
        LinearLayout.LayoutParams specLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        specLp.topMargin = dp(6);
        specLp.bottomMargin = dp(16);
        welcomeContainer.addView(spec, specLp);

        // Error card container (shown when model is missing / unreadable)
        errorCardContainer = new LinearLayout(this);
        errorCardContainer.setOrientation(LinearLayout.VERTICAL);
        welcomeContainer.addView(errorCardContainer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Starters (Make, Play, Ask privately, Today): filled again when the empty chat shows, so Today follows the date.
        startersBox = new LinearLayout(this);
        startersBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams startersLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        startersLp.topMargin = dp(4);
        welcomeContainer.addView(startersBox, startersLp);
        fillStarters();
    }

    /** The empty chat's starter cards. */
    private LinearLayout startersBox;

    private void fillStarters() {
        if (startersBox == null) return;
        startersBox.removeAllViews();
        for (Starters.Starter starter : Starters.forDay(java.util.Calendar.getInstance())) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(rounded(SURFACE, 14, BORDER, 1));
            card.setPadding(dp(14), dp(11), dp(14), dp(11));

            TextView icon = new TextView(this);
            icon.setText(starter.icon);
            icon.setTextSize(16);
            icon.setGravity(Gravity.CENTER);
            card.addView(icon, new LinearLayout.LayoutParams(dp(28), LinearLayout.LayoutParams.WRAP_CONTENT));

            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            words.setPadding(dp(8), 0, 0, 0);
            TextView label = new TextView(this);
            label.setText(starter.label);
            label.setTextSize(14);
            label.setTypeface(null, Typeface.BOLD);
            label.setTextColor(Color.WHITE);
            words.addView(label);
            TextView t = new TextView(this);
            t.setText(starter.prompt);
            t.setTextSize(13);
            t.setTextColor(TEXT_SOFT);
            words.addView(t);
            card.addView(words, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView arrow = new TextView(this);
            arrow.setText("↗");
            arrow.setTextSize(14);
            arrow.setTypeface(null, Typeface.BOLD);
            arrow.setTextColor(HOTPINK);
            arrow.setPadding(dp(10), 0, 0, 0);
            card.addView(arrow);

            card.setContentDescription(starter.label + ": " + starter.prompt);
            card.setOnClickListener(v -> runStarter(starter));

            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = dp(8);
            startersBox.addView(card, cardLp);
        }
    }

    /**
     * A starter: Canvas toys turn Canvas on, private questions turn it off (the answer comes as text), then the
     * prompt is sent as if typed (it stays in the composer when the model is not ready yet).
     */
    private void runStarter(Starters.Starter s) {
        if (busy) return;
        boolean wantCanvas = s.action == Starters.Action.CANVAS;
        if (canvasMode != wantCanvas) {
            toggleCanvasMode();
            saveChat();
        }
        input.setText(s.prompt);
        submit();
    }

    /** Switch the model chats run on; the chosen one is downloaded on the next screen if it is not here yet. */
    private void showModelSwitcher() {
        if (busy) {
            Toast.makeText(this, "Wait for the current answer to finish first.", Toast.LENGTH_SHORT).show();
            return;
        }
        final ModelSpec current = ModelSpec.current(this);
        final java.util.List<ModelSpec> removable = new java.util.ArrayList<>();
        for (ModelSpec m : ModelSpec.all()) if (m != current && m.bytesOnPhone(this) > 0) removable.add(m);
        ModelPicker.show(this, ModelSpec.offered(this), current, !removable.isEmpty(), new ModelPicker.Listener() {
            @Override public void chosen(ModelSpec m) {
                // Nothing is lost by switching: the chat is kept under Chats and the other model stays on the phone.
                // The new model starts a chat of its own: answers are shown under the name of the model in use.
                saveChat();
                clearChat();
                ModelSpec.select(ChatActivity.this, m);
                EngineBridge.reset();
                recreate();
            }

            @Override public void delete() {
                confirmDeleteModel(removable);
            }
        });
    }

    /** The address of a model list by someone else: its model is offered in Models, beside the app's own. */
    private void showModelListAddress(LinearLayout row) {
        String saved = ModelList.addedAddress(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(6), dp(22), 0);
        TextView info = new TextView(this);
        info.setText("Paste the address of a model list to get one more model beside the app's own. Whoever runs the list "
                + "chooses the model, so use one you trust. Files come from huggingface.co, and each one is checked against the list.");
        info.setTextSize(13.5f);
        info.setTextColor(TEXT_MUTED);
        box.addView(info);
        final EditText field = styleSettingsInput(new EditText(this));
        field.setHint("https://");
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        if (saved != null) field.setText(saved);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fp.topMargin = dp(12);
        box.addView(field, fp);
        final TextView result = new TextView(this);
        result.setTextSize(13.5f);
        result.setPadding(0, dp(10), 0, 0);
        result.setTextColor(LAVENDER);
        box.addView(result);
        final Runnable describe = () -> {
            ModelDownloader.Manifest m = ModelList.addedManifest(this);
            String words = ModelList.instructions(this, ModelSpec.QWEN4_ADDED);
            result.setTextColor(LAVENDER);
            result.setText(m == null ? "" : m.name + " is in Models.\nFrom huggingface.co/" + m.repo
                    + (words.isEmpty() ? "" : "\n\nWhat the list tells this model at the start of every chat:\n" + words));
            TextView badge = (TextView) row.getChildAt(1);
            badge.setText(ModelList.addedAddress(this) == null ? "None" : "Added");
        };
        describe.run();
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(box);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Model list address").setView(scroll)
                .setPositiveButton("Use this list", null).setNegativeButton("Close", null);
        if (saved != null) b.setNeutralButton("Remove", (d, w) -> {
            boolean inUse = ModelSpec.current(this) == ModelSpec.QWEN4_ADDED;
            ModelList.remove(this);
            describe.run();
            // Nothing of its model was on the phone, so it is gone with the list: back to the app's own.
            if (inUse && ModelSpec.current(this) != ModelSpec.QWEN4_ADDED) {
                EngineBridge.reset();
                recreate();
            }
        });
        final AlertDialog dialog = b.create();
        dialog.show();
        final android.widget.Button use = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        use.setOnClickListener(v -> {
            final String typed = field.getText().toString();
            use.setEnabled(false);
            result.setTextColor(LAVENDER);
            result.setText("Checking the list…");
            new Thread(() -> {
                String problem = null;
                try {
                    ModelList.add(getApplicationContext(), typed);
                } catch (java.io.IOException e) {
                    problem = e.getMessage();
                }
                final String why = problem;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    use.setEnabled(true);
                    if (why == null) {
                        field.setText(ModelList.addedAddress(this));
                        describe.run();
                    } else {
                        result.setTextColor(0xFFFF6B6B);
                        result.setText(why);
                    }
                });
            }, "tf-add-list").start();
        });
    }

    private void confirmDeleteModel(java.util.List<ModelSpec> removable) {
        String[] names = new String[removable.size()];
        for (int i = 0; i < names.length; i++) {
            ModelSpec m = removable.get(i);
            names[i] = m.label + String.format(java.util.Locale.US, " (%.1f GB)", m.bytesOnPhone(this) / 1e9);
        }
        new AlertDialog.Builder(this)
                .setTitle("Delete which model?")
                .setItems(names, (d, which) -> {
                    ModelSpec m = removable.get(which);
                    new AlertDialog.Builder(this)
                            .setTitle("Delete " + m.label + "?")
                            .setMessage("Its files leave this phone. You can download it again later.")
                            .setPositiveButton("Delete", (d2, w2) -> {
                                m.deleteFiles(this);
                                if (m == ModelSpec.QWEN4_ADDED) ModelList.applyAdded(this);
                                Toast.makeText(this, m.label + " deleted", Toast.LENGTH_SHORT).show();
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showModelStorageCleanup(ModelSpec keep) {
        StorageCleanupActivity.open(this, keep);
    }

    private String checkModelFiles() {
        if (!EngineBridge.ready()) {
            return "Native Vulkan engine library is not packaged in this build.";
        }
        File modelDir = ModelSpec.current(this).dir(this);
        if (!modelDir.exists()) {
            return "Model folder not found.\nCopy " + ModelSpec.current(this).label + " files to:\n" + modelDir.getAbsolutePath();
        }
        if (!modelDir.canRead() || !modelDir.canExecute()) {
            return "Model folder exists but cannot be read by the app (check folder permissions):\n" + modelDir.getAbsolutePath();
        }
        File cfg = new File(modelDir, "config.json");
        File tok = new File(modelDir, "tokenizer.json");
        // Each file at its size (the shard index too, where the model has one: LFM3-1.7B is a single
        // model.safetensors without an index) is checked against the manifest just below.
        if (!cfg.isFile() || !tok.isFile()) {
            return "Model files incomplete in:\n" + modelDir.getAbsolutePath();
        }
        // Every file this build expects, at its size: an empty or half-written file is not an installed model.
        try {
            ModelCheck.Report sizes = ModelCheck.sizes(modelDir, ModelDownloader.loadManifest(this).files);
            int bad = sizes.count(ModelCheck.State.MISSING) + sizes.count(ModelCheck.State.WRONG_SIZE);
            if (bad > 0) return bad + " model file(s) missing or of the wrong size in:\n" + modelDir.getAbsolutePath();
            ModelDownloader.Manifest m = ModelDownloader.loadManifest(this);
            if (!ModelDownloader.sourcedConfirmed(modelDir, m)) {
                return "This version updates part of the model (the draft head). Tap Download to check and fetch it.";
            }
        } catch (Exception e) {
            android.util.Log.w("TensorFold", "Model sizes not checked: " + e);
        }
        // The draft head is Qwen4's (multi-token prediction); other models have none.
        if (ModelSpec.current(this).isQwen4() && !DraftHeadBuilder.present(modelDir)) {
            return "Draft head not prepared yet (mtp_experts_nvfp4.safetensors).";
        }
        return null;
    }

    /**
     * The model list (ModelList), once per process and off the main thread. When it gives the model in use other
     * files (only possible while none of them is on the phone), the download card shows the new size. Then the
     * install channel's update check (ChannelUpdates, one per build flavor), which reads the same list.
     */
    private void fetchModelList() {
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            final java.util.List<ModelSpec> changed = ModelList.refresh(app);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!busy && changed.contains(ModelSpec.current(this))) {
                    if (downloader != null && !downloader.isRunning()) downloader = null;
                    refreshModelCheck();
                }
                // Lab builds use manual APK updates.
            });
        }, "tf-model-list").start();
    }

    private View buildUpdateBar() {
        updateBar = new LinearLayout(this);
        updateBar.setOrientation(LinearLayout.HORIZONTAL);
        updateBar.setGravity(Gravity.CENTER_VERTICAL);
        updateBar.setPadding(dp(12), dp(8), dp(8), dp(8));
        updateBar.setBackground(rounded(SURFACE, 14, BORDER, 1));
        updateText = new TextView(this);
        updateText.setTextColor(LAVENDER);
        updateText.setTextSize(13.5f);
        updateText.setTypeface(null, Typeface.BOLD);
        updateBar.addView(updateText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        updateNotNow = new TextView(this);
        updateNotNow.setText("Not now");
        updateNotNow.setTextColor(TEXT_MUTED);
        updateNotNow.setTextSize(13.5f);
        updateNotNow.setPadding(dp(10), dp(4), dp(10), dp(4));
        updateBar.addView(updateNotNow);
        updateAction = new TextView(this);
        updateAction.setTextColor(HOTPINK);
        updateAction.setTextSize(13.5f);
        updateAction.setTypeface(null, Typeface.BOLD);
        updateAction.setPadding(dp(10), dp(4), dp(6), dp(4));
        updateBar.addView(updateAction);
        updateBar.setVisibility(View.GONE);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(12), dp(6), dp(12), 0);
        wrap.addView(updateBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    /**
     * Shows the update bar: a line of text, one action, and Not now (left out when onNotNow is null). Not now and
     * the action hide it; the action may show it again with new words (download progress, Restart to update).
     */
    void showUpdateBar(String text, String action, Runnable onAction, Runnable onNotNow) {
        updateText.setText(text);
        updateAction.setVisibility(action == null ? View.GONE : View.VISIBLE);
        updateAction.setText(action);
        updateAction.setOnClickListener(v -> {
            updateBar.setVisibility(View.GONE);
            if (onAction != null) onAction.run();
        });
        updateNotNow.setVisibility(onNotNow == null ? View.GONE : View.VISIBLE);
        updateNotNow.setOnClickListener(v -> {
            updateBar.setVisibility(View.GONE);
            onNotNow.run();
        });
        updateBar.setVisibility(View.VISIBLE);
    }

    void hideUpdateBar() {
        if (updateBar != null) updateBar.setVisibility(View.GONE);
    }

    private boolean refreshModelCheck() {
        String err = checkModelFiles();
        errorCardContainer.removeAllViews();
        if (err != null) {
            boolean canDownload = EngineBridge.ready();
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setBackground(rounded(SURFACE, 16, canDownload ? 0x59FF00FF : 0x59FF5252, dp(1)));
            card.setPadding(dp(16), dp(14), dp(16), dp(14));

            TextView title = new TextView(this);
            String sizeGb = "";
            boolean update = false;
            try {
                ModelDownloader.Manifest m = ModelDownloader.loadManifest(this);
                File dir = ModelSpec.current(this).dir(this);
                ModelCheck.Report r = ModelCheck.sizes(dir, m.files);
                // Every file in place and only the updated draft-head shards unconfirmed: a top-up, not the model.
                update = r.count(ModelCheck.State.MISSING) + r.count(ModelCheck.State.WRONG_SIZE) == 0
                        && !ModelDownloader.sourcedConfirmed(dir, m);
                long bytes = update ? ModelDownloader.unconfirmedSourcedBytes(dir, m) : m.totalBytes;
                sizeGb = String.format(java.util.Locale.US, update ? " (up to %.1f GB)" : " (~%.1f GB)",
                        bytes / 1073741824.0);
            } catch (Exception ignored) {
            }
            title.setText(canDownload ? (update ? "Update Model" : "Download Model") + sizeGb : "Model Not Ready");
            title.setTextSize(15);
            title.setTypeface(null, Typeface.BOLD);
            title.setTextColor(canDownload ? LAVENDER : DOT_ERROR);
            card.addView(title);

            TextView msg = new TextView(this);
            msg.setTextSize(12.5f);
            msg.setTextColor(TEXT_SOFT);
            msg.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            msgLp.topMargin = dp(6);
            msgLp.bottomMargin = dp(10);
            card.addView(msg, msgLp);

            if (canDownload) {
                File modelDir = ModelSpec.current(this).dir(this);
                try {
                    if (downloader == null) downloader = ModelDownloader.get(this);
                    ModelDownloader.Manifest mf = downloader.getManifest();
                    long done = downloader.currentDownloadedBytes();
                    long avail = downloader.availableBytes();
                    String info = mf.name + " · " + ModelDownloader.formatBytes(mf.totalBytes)
                            + " · Free: " + ModelDownloader.formatBytes(avail)
                            + "\nResumable download from Hugging Face (" + mf.licenseName + "), SHA-256 verified."
                            + (ModelSpec.current(this).isQwen4() ? "\nMatching Qwen4 shards reuse the managed stored copy." : "");
                    msg.setText(info);

                    ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                    bar.setMax(1000);
                    int initPct = mf.totalBytes > 0 ? (int) ((done * 1000L) / mf.totalBytes) : 0;
                    bar.setProgress(initPct);
                    bar.setProgressTintList(ColorStateList.valueOf(HOTPINK));
                    bar.setProgressBackgroundTintList(ColorStateList.valueOf(SURFACE_RAISED));
                    LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(8));
                    barLp.bottomMargin = dp(8);
                    card.addView(bar, barLp);

                    TextView dlDetail = new TextView(this);
                    dlDetail.setTextSize(11.5f);
                    dlDetail.setTextColor(TEXT_MUTED);
                    dlDetail.setGravity(Gravity.CENTER);
                    dlDetail.setText(done > 0
                            ? String.format(java.util.Locale.US, "Downloaded %s / %s (%.1f%%)",
                                ModelDownloader.formatBytes(done), ModelDownloader.formatBytes(mf.totalBytes),
                                100.0 * done / Math.max(1L, mf.totalBytes))
                            : "Keeps going with the screen off · runs 100% offline once downloaded");
                    LinearLayout.LayoutParams detLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    detLp.bottomMargin = dp(10);
                    card.addView(dlDetail, detLp);

                    LinearLayout btnRow = new LinearLayout(this);
                    btnRow.setOrientation(LinearLayout.HORIZONTAL);
                    btnRow.setGravity(Gravity.CENTER);

                    TextView dlBtn = new TextView(this);
                    dlBtn.setText(done > 0 ? "Resume Download" : "Download Model");
                    dlBtn.setTextSize(13.5f);
                    dlBtn.setTypeface(null, Typeface.BOLD);
                    dlBtn.setTextColor(Color.WHITE);
                    dlBtn.setBackground(userGradient(20));
                    dlBtn.setPadding(dp(22), dp(9), dp(22), dp(9));
                    btnRow.addView(dlBtn);

                    TextView recheckBtn = new TextView(this);
                    recheckBtn.setText("Recheck");
                    recheckBtn.setTextSize(12.5f);
                    recheckBtn.setTextColor(TEXT_SOFT);
                    recheckBtn.setBackground(rounded(SURFACE_RAISED, 20, BORDER_STRONG, dp(1)));
                    recheckBtn.setPadding(dp(14), dp(9), dp(14), dp(9));
                    LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    rcLp.leftMargin = dp(8);
                    recheckBtn.setOnClickListener(v -> refreshModelCheck());
                    btnRow.addView(recheckBtn, rcLp);

                    card.addView(btnRow);

                    TextView cleanup = new TextView(this);
                    cleanup.setText("Clean up storage");
                    cleanup.setTextSize(12.5f);
                    cleanup.setTypeface(null, Typeface.BOLD);
                    cleanup.setTextColor(LAVENDER);
                    cleanup.setGravity(Gravity.CENTER);
                    cleanup.setPadding(dp(14), dp(10), dp(14), dp(10));
                    cleanup.setVisibility(View.GONE);
                    cleanup.setOnClickListener(v -> showModelStorageCleanup(ModelSpec.current(this)));
                    card.addView(cleanup);

                    // A first start need not mean the largest model: the selector has smaller ones.
                    TextView otherBtn = new TextView(this);
                    otherBtn.setText("Choose another model");
                    otherBtn.setTextSize(13.5f);
                    otherBtn.setTypeface(null, Typeface.BOLD);
                    otherBtn.setTextColor(LAVENDER);
                    otherBtn.setPadding(dp(18), dp(12), dp(18), dp(4));
                    otherBtn.setOnClickListener(v -> showModelSwitcher());
                    otherBtn.setVisibility(downloader.isRunning() ? View.GONE : View.VISIBLE);
                    LinearLayout.LayoutParams otherLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    otherLp.gravity = Gravity.CENTER_HORIZONTAL;
                    card.addView(otherBtn, otherLp);

                    // How to use the app, while the model downloads; its last step has the update sign-up and the game.
                    View guide = DownloadGuide.build(this, LAVENDER, TEXT_MUTED, this::openDownloadGame);
                    guide.setVisibility(downloader.isRunning() || simulatorGuide() ? View.VISIBLE : View.GONE);
                    LinearLayout.LayoutParams guideLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    guideLp.topMargin = dp(12);
                    card.addView(guide, guideLp);

                    android.widget.CheckBox mobile = new android.widget.CheckBox(this);
                    mobile.setText("Use mobile data (off: Wi-Fi only)");
                    mobile.setTextSize(11.5f);
                    mobile.setTextColor(TEXT_MUTED);
                    mobile.setButtonTintList(ColorStateList.valueOf(HOTPINK));
                    mobile.setChecked(ModelDownloader.mobileDataAllowed(this));
                    mobile.setOnCheckedChangeListener((cb, on) -> ModelDownloader.setMobileDataAllowed(this, on));
                    LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    mLp.topMargin = dp(6);
                    mLp.gravity = Gravity.CENTER_HORIZONTAL;
                    card.addView(mobile, mLp);

                    ModelDownloader.Listener uiListener = new ModelDownloader.Listener() {
                            @Override
                            public void onProgress(long d, long tot, int idx, int cnt, String file, double mbps, String phase) {
                                uiHandler.post(() -> {
                                    int p = tot > 0 ? (int) ((d * 1000L) / tot) : 0;
                                    bar.setProgress(p);
                                    double pct = tot > 0 ? (100.0 * d / tot) : 0.0;
                                    String spd = mbps > 0.05 ? String.format(java.util.Locale.US, " · %.1f MB/s", mbps) : "";
                                    dlDetail.setText(String.format(java.util.Locale.US,
                                            "%s (%d/%d): %s\n%s / %s (%.1f%%)%s",
                                            phase, idx, cnt, file,
                                            ModelDownloader.formatBytes(d), ModelDownloader.formatBytes(tot), pct, spd));
                                    setStatus(String.format(java.util.Locale.US, "Downloading %.1f%%%s", pct, spd), HOTPINK, true);
                                    if (game != null) game.progress(d, tot);
                                });
                            }
                            @Override
                            public void onComplete() {
                                uiHandler.post(() -> {
                                    Toast.makeText(ChatActivity.this, "Model downloaded and verified!", Toast.LENGTH_LONG).show();
                                    if (game != null) game.ready();
                                    refreshModelCheck();
                                    updateActionButton();
                                });
                            }
                            @Override
                            public void onPaused(long d, long tot) {
                                uiHandler.post(() -> {
                                    dlBtn.setEnabled(true);
                                    dlBtn.setText("Resume Download");
                                    guide.setVisibility(View.GONE);
                                    double pct = tot > 0 ? (100.0 * d / tot) : 0.0;
                                    dlDetail.setText(String.format(java.util.Locale.US,
                                            "Paused at %s / %s (%.1f%%)",
                                            ModelDownloader.formatBytes(d), ModelDownloader.formatBytes(tot), pct));
                                    setStatus("Download paused", TEXT_MUTED, false);
                                });
                            }
                            @Override
                            public void onError(String errMsg) {
                                uiHandler.post(() -> {
                                    dlBtn.setEnabled(true);
                                    dlBtn.setText("Retry / Resume");
                                    guide.setVisibility(View.GONE);
                                    dlDetail.setText("Error: " + errMsg);
                                    dlDetail.setTextColor(DOT_ERROR);
                                    cleanup.setVisibility(errMsg.toLowerCase(java.util.Locale.ROOT).contains("storage")
                                            ? View.VISIBLE : View.GONE);
                                    setStatus("Download error — tap Retry", DOT_ERROR, false);
                                });
                            }
                    };
                    DownloadService.ui = uiListener;
                    if (downloader.isRunning()) {
                        dlBtn.setText("Pause");
                        setStatus("Downloading model…", HOTPINK, true);
                    }

                    dlBtn.setOnClickListener(v -> {
                        if (downloader.isRunning()) {
                            DownloadService.pause(this);
                            dlBtn.setText("Pausing…");
                            dlBtn.setEnabled(false);
                            return;
                        }
                        // Before tens of GB: say so when this phone is unlikely to run the model (DeviceSupport).
                        DeviceSupport.Verdict device = DeviceSupport.check(this);
                        if (device.level != DeviceSupport.Level.LIKELY
                                && !getPreferences(0).getBoolean(DEVICE_WARNING_OK, false)) {
                            showDeviceWarning(device, dlBtn::performClick);
                            return;
                        }
                        String net = ModelDownloader.networkProblem(this);
                        if (net != null) {
                            dlDetail.setText(net);
                            dlDetail.setTextColor(DOT_ERROR);
                            return;
                        }
                        dlDetail.setTextColor(TEXT_MUTED);
                        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                                android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            // Only for the progress notification; the download runs either way.
                            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_REQUEST);
                        }
                        dlBtn.setText("Pause");
                        guide.setVisibility(View.VISIBLE);
                        setStatus("Downloading model…", HOTPINK, true);
                        DownloadService.ui = uiListener;
                        DownloadService.start(this);
                    });

                    TextView hint = new TextView(this);
                    hint.setText("Or copy files via PC to: " + modelDir.getAbsolutePath());
                    hint.setTextSize(10.5f);
                    hint.setTextColor(TEXT_DIM);
                    hint.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    hLp.topMargin = dp(8);
                    card.addView(hint, hLp);
                } catch (Throwable t) {
                    msg.setText(err);
                }
            } else {
                EngineBridge.reportLoadFailure();
                String loadError = EngineBridge.loadError();
                msg.setText("Native engine unavailable"
                        + (loadError == null ? "" : ":\n" + loadError)
                        + "\n\nModel check: " + err);
                TextView retry = new TextView(this);
                retry.setText("Retry Check");
                retry.setTextSize(13);
                retry.setTypeface(null, Typeface.BOLD);
                retry.setTextColor(Color.WHITE);
                retry.setBackground(userGradient(18));
                retry.setPadding(dp(20), dp(8), dp(20), dp(8));
                retry.setOnClickListener(v -> refreshModelCheck());
                card.addView(retry);
            }

            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = dp(12);
            errorCardContainer.addView(card, cardLp);

            String loadError = EngineBridge.loadError();
            setStatus(canDownload ? "Model not downloaded yet"
                    : (loadError == null ? "Engine library unavailable" : loadError),
                    canDownload ? HOTPINK : DOT_ERROR, false);
            return false;
        }
        setStatus(readyStatus(), DOT_READY, false);
        return true;
    }

    /** Spark Chain while it is open (null when closed): the download listener feeds it progress and the ready state. */
    private DownloadGame game;

    private void openDownloadGame() {
        if (game != null) return;
        game = DownloadGame.open(this, () -> game = null);
        if (downloader != null) {
            try {
                game.progress(downloader.currentDownloadedBytes(), downloader.getManifest().totalBytes);
            } catch (Throwable ignored) {}
        }
    }

    /** Debug builds only: "--ez tf_sim_guide true" shows the download card's guide without a download. */
    private boolean simulatorGuide() {
        return (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                && getIntent() != null && getIntent().getBooleanExtra("tf_sim_guide", false);
    }

    /**
     * Debug builds only, for the emulator (it has no room for the model): "--ez tf_sim_game true" opens the game at
     * launch, "--ef tf_sim_game_fraction 0.42" shows that progress and "--ez tf_sim_game_ready true" the ready state.
     */
    private void simulatorGame(android.content.Intent intent) {
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return;
        if (intent == null || !intent.getBooleanExtra("tf_sim_game", false)) return;
        openDownloadGame();
        float f = intent.getFloatExtra("tf_sim_game_fraction", -1f);
        if (f >= 0) game.progress(Math.round(f * 1_000_000), 1_000_000);
        if (intent.getBooleanExtra("tf_sim_game_ready", false)) game.ready();
    }

    private String statusBase = "";
    private int statusColor = DOT_READY;
    private boolean statusSpin;
    /** Finished/total while a tool group is still running. Shown on the live status bar, not on the tool row. */
    private String toolProgress;

    private void setStatus(String text, int dotColor, boolean spinning) {
        statusBase = text;
        statusColor = dotColor;
        statusSpin = spinning;
        applyStatus();
    }

    private void applyStatus() {
        String shown = toolProgress == null || toolProgress.isEmpty() ? statusBase
                : toolProgress + " · " + statusBase;
        if (statusColor == DOT_ERROR) shown = ChatDisclosure.errorAttention(shown, true);
        statusText.setText(shown);
        statusText.setContentDescription("Generation status: " + shown);
        if (statusColor == DOT_ERROR) statusText.setVisibility(View.VISIBLE);   // an error shows even with the numbers hidden
        statusDot.setBackground(circle(statusColor, 0, 0));
        statusSpinner.setVisibility(statusSpin ? View.VISIBLE : View.GONE);
    }

    /** Text only: the send button stops both phones while one of them writes and nothing is typed here. */
    private boolean groupStop;

    private void updateActionButton() {
        if (effortBtn != null) {
            refreshEffort();
            effortBtn.setVisibility(canvasMode || ModelSpec.current(this) == ModelSpec.INKLING2_EXL3
                    ? View.GONE : View.VISIBLE);
        }
        for (View row : remixRows) row.setVisibility(busy ? View.GONE : View.VISIBLE);
        refreshFollowThrob();
        if (busy) {
            actionBtn.setText("■");
            actionBtn.setContentDescription("Stop generation");
            actionBtn.setTextColor(Color.WHITE);
            actionBtn.setBackground(circle(DEEP_MAGENTA, 0x55FF00FF, 1));
            actionBtn.setEnabled(true);
            return;
        }
        boolean hasText = input != null && !input.getText().toString().trim().isEmpty();
        groupStop = !hasText && faceToFace != null && faceToFace.isTextOnly() && faceToFace.someoneIsBusy();
        if (groupStop) {
            actionBtn.setText("■");
            actionBtn.setContentDescription("Stop group generation");
            actionBtn.setTextColor(Color.WHITE);
            actionBtn.setBackground(circle(DEEP_MAGENTA, 0x55FF00FF, 1));
            actionBtn.setEnabled(true);
            return;
        }
        boolean canSend = EngineBridge.ready() && hasText;
        actionBtn.setText("↑");
        actionBtn.setContentDescription(canSend ? "Send message" : "Send message unavailable");
        actionBtn.setTextColor(canSend ? Color.WHITE : TEXT_MUTED);
        actionBtn.setBackground(canSend ? circleGradient() : circle(SURFACE_RAISED, BORDER, 1));
        actionBtn.setEnabled(canSend);
    }

    private String composerHint() {
        return faceToFace != null && faceToFace.isTextOnly() ? "Write to the group..." : "Message";
    }

    /** Group mode's microphone button: speaking and listening on or off, on both phones. Off, they write. */
    private void toggleFaceToFaceMic() {
        if (faceToFace == null || !faceToFace.isOn()) return;
        boolean soundOff = !faceToFace.isTextOnly();
        if (!soundOff) askForMicrophone();
        faceToFace.setTextOnly(soundOff, true);
        input.setHint(composerHint());
        updateVoiceButton(voice.active());
        Toast.makeText(this, soundOff ? "Sound and microphone off. Write to the group." : "Sound and microphone on", Toast.LENGTH_SHORT).show();
    }

    private static final int GROUP_MIC_REQUEST = 4712;

    private void askForMicrophone() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, GROUP_MIC_REQUEST);
    }

    /** The group button in the top bar. */
    private void toggleGroupMode() {
        FaceToFaceStore.Config c = FaceToFaceStore.load(this);
        if (!c.enabled && !c.textOnly) askForMicrophone();
        applyFaceToFaceNow(!c.enabled, String.valueOf(c.chirpId), c.phonesMap);
        updateGroupButton();
        updateVoiceButton(voice.active());
        updateTalkButton();
        input.setHint(composerHint());
        if (c.enabled) setStatus("Group mode off", DOT_READY, false);
    }

    private void updateGroupButton() {
        if (groupBtn == null) return;
        boolean on = FaceToFaceStore.load(this).enabled;
        groupBtn.setAlpha(on ? 1f : 0.5f);
        groupBtn.setBackground(on ? userGradient(14) : rounded(SURFACE, 14, BORDER, 1));
        groupBtn.setContentDescription(on ? "Group mode on" : "Group mode off");
    }

    /** There as long as face to face is on, in full screen only while the microphone is off. */
    private void updateStageMic() {
        if (stageMic == null) return;
        boolean on = faceToFace != null && faceToFace.isOn(), muted = on && faceToFace.isTextOnly();
        stageMic.setText(muted ? "Mic off" : "●  Mic on");
        stageMic.setTextColor(muted ? Color.WHITE : HOTPINK);
        stageMic.setContentDescription(muted ? "Sound and microphone off. Tap to switch on" : "Sound and microphone on. Tap to switch off");
        stageMic.setVisibility(on && (!stageFull || muted) ? View.VISIBLE : View.GONE);
    }

    private void updateVoiceButton(boolean active) {
        updateStageMic();
        boolean talkOn = faceToFace != null && faceToFace.isOn(), muted = talkOn && faceToFace.isTextOnly();
        boolean listening = talkOn && !muted || "listening".equals(faceState);
        voiceBtn.setContentDescription(muted ? "Group mode microphone off" : listening ? "Group mode microphone on" : active ? "Stop voice" : "Start voice");
        if (active || listening) {
            voiceBtn.setText("On");
            voiceBtn.setTextColor(Color.WHITE);
            voiceBtn.setBackground(circle(HOTPINK, 0x88FFFFFF, 1));
        } else {
            voiceBtn.setText(muted ? "Off" : "🎤");
            voiceBtn.setTextColor(EngineBridge.ready() && !busy ? LAVENDER : TEXT_DIM);
            voiceBtn.setBackground(circle(SURFACE_RAISED, BORDER, 1));
        }
        voiceBtn.setEnabled(EngineBridge.ready() && !busy);
    }

    private void updateNewChatButton() {
        boolean enabled = !busy && messages.getChildCount() > 0;
        newChatBtn.setEnabled(enabled);
        newChatBtn.setAlpha(enabled ? 1f : 0.45f);
        if (chatsBtn != null) {
            chatsBtn.setEnabled(!busy);
            chatsBtn.setAlpha(!busy ? 1f : 0.45f);
        }
    }

    /** Page on top and chat below: an upright phone. An open foldable or a tablet is wide enough for side by side. */
    private boolean stacked() {
        return isPortrait() && getResources().getConfiguration().smallestScreenWidthDp < 600;
    }

    private boolean isPortrait() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        return m.heightPixels > m.widthPixels;
    }

    /**
     * Canvas split: on an upright phone the page sits on top and the chat below (side by side was too narrow on the S26,
     * a tester 13 Dec); in landscape, and on an open foldable or a tablet, the chat is left and the page right. The activity handles rotation itself, so
     * this runs again from onConfigurationChanged. Re-adding the views keeps the web view's page.
     */
    private void layoutSplit() {
        if (splitRow == null || chatPane == null || canvasPane == null) return;
        // An open foldable or a tablet is wide enough for side by side even upright (Chris, Android tester, 14 Dec 2026).
        boolean portrait = stacked();
        splitRow.removeAllViews();
        if (portrait) {
            splitRow.setOrientation(LinearLayout.VERTICAL);
            splitRow.addView(canvasPane, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.46f));
            splitRow.addView(splitDivider, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
            splitRow.addView(chatPane, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.54f));
        } else {
            splitRow.setOrientation(LinearLayout.HORIZONTAL);
            splitRow.addView(chatPane, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 0.42f));
            splitRow.addView(splitDivider, new LinearLayout.LayoutParams(
                    dp(1), LinearLayout.LayoutParams.MATCH_PARENT));
            splitRow.addView(canvasPane, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 0.58f));
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        stage.refresh();
        reloadCanvasOnResize = lastCanvasHtml != null;   // the page sized itself for the old shape
        layoutSplit();
    }

    @Override public void stageLevels(int[] levels, int stepMs) {
        if (canvasMode) runOnUiThread(() -> { if (stage != null && !destroyed) stage.levels(levels, stepMs); });
    }

    @Override public void faceStage(String state, String text) {
        onUi(() -> {
            faceState = state;
            updateVoiceButton(voice.active());
            if (text != null && !stageGenerating) stageText = canvasMode ? text : "";
            updateStage();
        });
    }

    @Override public void stageVoice(android.speech.tts.TextToSpeech tts, android.speech.tts.Voice normal) {
        CanvasStage.selectVoice(tts, normal, canvasMode &&
                "hal".equals(getPreferences(0).getString(CanvasStage.AVATAR, "hal")));
    }

    private boolean stageFull;
    private String stageFullPage;
    private Object stageBack;
    private final Runnable fadeClose = () -> {
        for (View v : new View[]{stageClose, stageColors}) v.animate().alpha(0f).withEndAction(() -> v.setVisibility(View.GONE));
    };

    private final Runnable talkButtonTask = this::updateTalkButton;

    /** Talk, or Stop while a phone talks or thinks: stops both phones and listens to the person. Always there while face to face is on, also in full screen. */
    private void updateTalkButton() {
        if (stageTalk == null || destroyed) return;
        boolean on = FaceToFaceStore.load(this).enabled, yours = on && faceToFace != null && faceToFace.personHasFloor();
        boolean busyNow = on && faceToFace != null && faceToFace.someoneIsBusy();
        boolean textOnly = on && faceToFace != null && faceToFace.isTextOnly();
        stageTalk.setVisibility(on && (!textOnly || busyNow) ? View.VISIBLE : View.GONE);
        if (!busy && groupStop != (textOnly && busyNow && input.getText().toString().trim().isEmpty())) updateActionButton();
        uiHandler.removeCallbacks(talkButtonTask);
        if (on) uiHandler.postDelayed(talkButtonTask, 300L);
        String label = yours ? "Listening to you…" : busyNow ? "■  Stop" : "Talk";
        if (!label.contentEquals(stageTalk.getText())) {
            stageTalk.setText(label);
            stageTalk.setContentDescription(yours ? "Listening to you" : busyNow ? "Stop both phones" : "Talk: both phones listen to me");
            stageTalk.setBackground(rounded(yours ? HOTPINK : busyNow ? 0xFFD32F2F : 0xCC2A2A36, 24, 0x55FFFFFF, 1));
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) stageTalk.getLayoutParams();
        int gravity = Gravity.BOTTOM | (stageFull ? Gravity.CENTER_HORIZONTAL : Gravity.START);
        if (lp.gravity != gravity) {
            lp.gravity = gravity;
            stageTalk.setLayoutParams(lp);
        }
    }

    private void markStageColor() {
        boolean lobster = "lobster".equals(getPreferences(0).getString(CanvasStage.AVATAR, "hal"));
        String now = getPreferences(0).getString(lobster ? CanvasStage.LOBSTER_COLOR : CanvasStage.COLOR,
                lobster ? CanvasStage.LOBSTER_DEFAULT : CanvasStage.COLORS[0]);
        for (int i = 0; i < stageColors.getChildCount(); i++) {
            String c = CanvasStage.COLORS[i];
            stageColors.getChildAt(i).setBackground(rounded(Color.parseColor(c), 15, c.equals(now) ? Color.WHITE : 0x00000000, c.equals(now) ? 3 : 0));
        }
    }


    /** Only the face, over the whole screen, without the bars (16 Dec 2026). The iPhone's StageFullScreen. */
    private void setStageFull(boolean on) {
        if (stageFull == on) return;
        stageFull = on;
        stageFullPage = lastCanvasHtml;
        stage.faceOnly = on;
        for (int i = 0; i < rootColumn.getChildCount(); i++) {
            View v = rootColumn.getChildAt(i);
            if (v == stageBody) continue;
            if (on) {
                barsShown.put(v, v.getVisibility());
                v.setVisibility(View.GONE);
            } else if (barsShown.containsKey(v)) v.setVisibility(barsShown.remove(v));
        }
        if (android.os.Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
            android.view.WindowInsetsController c = getWindow().getInsetsController();
            c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            if (on) c.hide(android.view.WindowInsets.Type.systemBars()); else c.show(android.view.WindowInsets.Type.systemBars());
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            if (on) {
                android.window.OnBackInvokedCallback back = () -> setStageFull(false);
                stageBack = back;
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
            } else if (stageBack != null) {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) stageBack);
                stageBack = null;
            }
        }
        if (on) showStageClose();
        else {
            uiHandler.removeCallbacks(fadeClose);
            stageClose.setVisibility(View.GONE);
            stageColors.setVisibility(View.GONE);
        }
        updateStage();
        stage.refresh();
    }

    private final java.util.Map<View, Integer> barsShown = new java.util.HashMap<>();

    /** The close button fades after three seconds; a tap brings it back. */
    private void showStageClose() {
        uiHandler.removeCallbacks(fadeClose);
        markStageColor();
        for (View v : new View[]{stageClose, stageColors}) {
            v.animate().cancel();
            v.setAlpha(1f);
            v.setVisibility(View.VISIBLE);
        }
        uiHandler.postDelayed(fadeClose, 3000);
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (stageFull && e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) showStageClose();
        return super.dispatchTouchEvent(e);
    }

    private void updateStage() {
        if (stage == null || destroyed) return;
        // Canvas switched off, or a page is finished: that is what should be seen now.
        if (stageFull && (!canvasMode || (!stageGenerating && lastCanvasHtml != null && !lastCanvasHtml.equals(stageFullPage)))) {
            setStageFull(false);
            return;
        }
        stageFullBtn.setVisibility(canvasMode ? View.VISIBLE : View.GONE);
        String state = !"idle".equals(voiceState) ? voiceState
                : stageGenerating ? (stageText.isEmpty() ? "thinking" : "idle") : faceState;
        boolean coWorking = coWorkOverlay != null && coWorkOverlay.isActive();
        // A drawing stays in sight while voice listens and speaks: the stage covered the bicycle with its listening
        // ring (Duo-to-Fold8 test, 19 Dec 2026). The chat beside it still says "Listening…".
        boolean drawing = sketchCanvas || sketchWhat != null;
        // Avatar None: the Canvas stays as it is while the model thinks, talks or listens; the stage comes up only
        // when asked for (full screen) or for co-work (19 Dec 2026: "you should not switch views when avatar
        // is off").
        boolean noAvatar = "none".equals(getPreferences(0).getString(CanvasStage.AVATAR, "hal"));
        boolean full = canvasMode && (stageFull || coWorking
                || (!noAvatar && (stageGenerating || (!drawing && !"idle".equals(state)))));
        if (full && stageLayer.getVisibility() != View.VISIBLE) {
            input.clearFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
        splitRow.setImportantForAccessibility(full ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        boolean preview = canvasMode && !full && lastCanvasHtml == null && CANVAS_HINT.contentEquals(canvasEmptyHint.getText());
        updateTalkButton();
        updateStageMic();
        stageStop.setVisibility(stageGenerating || !"idle".equals(voiceState) ? View.VISIBLE : View.GONE);
        stageLayer.setVisibility(full ? View.VISIBLE : View.GONE);
        canvasWebView.setVisibility(preview ? View.GONE : View.VISIBLE);
        canvasEmptyHint.setVisibility(lastCanvasHtml == null && !preview ? View.VISIBLE : View.GONE);
        stage.note(stageGenerating && turnHtmlCanvas ? CanvasCore.pageNote(stageText) : "");
        stage.display(full ? stageLayer : preview ? canvasFrame : null, state, stageText);
        if (coWorkOverlay != null) coWorkOverlay.display(full ? stageLayer : preview ? canvasFrame : null);
    }

    private void chooseStage(boolean color) {
        // The color is the face's own: HAL's eye (red by default) or the lobster (orange by default).
        boolean lobster = "lobster".equals(getPreferences(0).getString(CanvasStage.AVATAR, "hal"));
        String pref = !color ? CanvasStage.AVATAR : lobster ? CanvasStage.LOBSTER_COLOR : CanvasStage.COLOR;
        String[] labels = color ? CanvasStage.LABELS : new String[]{"HAL", "Orange lobster", "None"};
        String[] values = color ? CanvasStage.COLORS : new String[]{"hal", "lobster", "none"};
        String selected = getPreferences(0).getString(pref, color && lobster ? CanvasStage.LOBSTER_DEFAULT : values[0]);
        int checked = java.util.Arrays.asList(values).indexOf(selected);
        new AlertDialog.Builder(this).setTitle(!color ? "Canvas avatar" : lobster ? "Lobster color" : "HAL color")
                .setSingleChoiceItems(labels, checked, (dialog, index) -> {
                    getPreferences(0).edit().putString(pref, values[index]).apply();
                    // refresh() alone draws nothing while the stage isn't on screen, and the next turn came too late:
                    // a tester saw "the fold settings dont work yet". updateStage() puts the stage back and redraws it now.
                    updateStage();
                    stage.refresh();
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show();
    }

    private void toggleCanvasMode() {
        if (busy) {
            Toast.makeText(this, "Wait for generation to finish first", Toast.LENGTH_SHORT).show();
            return;
        }
        canvasMode = !canvasMode;
        showGreeting();
        sketchCanvas = false;
        if (canvasMode) {
            canvasToggleBtn.setText("Canvas ✓");
            canvasToggleBtn.setContentDescription("Canvas on");
            canvasToggleBtn.setTextColor(Color.WHITE);
            canvasToggleBtn.setBackground(userGradient(14));
            splitDivider.setVisibility(View.VISIBLE);
            canvasPane.setVisibility(View.VISIBLE);
            try {
                Os.setenv("TF_VK_CHAT_MAX_TOKENS", String.valueOf(EngineSetup.canvasReplyLimit(this)), true);
            } catch (Exception ignored) {}
            setStatus(stacked() ? "Canvas on (page on top, chat below)" : "Canvas on (chat left, page right)", HOTPINK, false);
        } else {
            canvasToggleBtn.setText("Canvas");
            canvasToggleBtn.setContentDescription("Canvas");
            canvasToggleBtn.setTextColor(TEXT_MUTED);
            canvasToggleBtn.setBackground(rounded(SURFACE, 14, BORDER, 1));
            splitDivider.setVisibility(View.GONE);
            canvasPane.setVisibility(View.GONE);
            try {
                Os.setenv("TF_VK_CHAT_MAX_TOKENS", String.valueOf(EngineSetup.replyLimit(this, CHAT_REPLY_TOKENS)), true);
            } catch (Exception ignored) {}
            setStatus(readyStatus(), DOT_READY, false);
        }
        if (effortBtn != null) effortBtn.setVisibility(canvasMode || ModelSpec.current(this) == ModelSpec.INKLING2_EXL3
                ? View.GONE : View.VISIBLE);
        if (!canvasMode) stageText = "";
        getPreferences(0).edit().putBoolean(LAST_CANVAS, canvasMode).apply();
        updateStage();
    }

    private static final String LAST_CANVAS = "canvas_last_choice";

    private void addUserBubble(String text) {
        welcomeContainer.setVisibility(View.GONE);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.setContentDescription("User message");

        TextView v = new TextView(this);
        v.setText(text);
        ChatFonts.apply(v, this, ChatFonts.Role.USER);
        v.setBackground(userGradient(18));
        v.setPadding(dp(14), dp(10), dp(14), dp(10));
        v.setTextIsSelectable(true);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(44);
        row.addView(v, lp);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(10);
        messages.addView(row, rowLp);
        scrollToBottom();
    }

    /** What this phone said in face to face. Shown only: the talk is not part of the saved chat. */
    private void addFaceToFaceReply(String text) {
        welcomeContainer.setVisibility(View.GONE);
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(15.5f);
        v.setTextColor(Color.WHITE);
        v.setBackground(rounded(SURFACE, 18, BORDER, 1));
        v.setPadding(dp(14), dp(10), dp(14), dp(10));
        v.setTextIsSelectable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(44);
        lp.bottomMargin = dp(10);
        messages.addView(v, lp);
        scrollToBottom();
    }

    /** This turn in the model's memory: the person's words without the drawing rules, and a line for the answer. */
    private void forgetStrokes(String line) {
        try {
            for (int i = history.length() - 1; i >= 0; i--) {
                JSONObject m = history.optJSONObject(i);
                if (m == null) continue;
                if ("assistant".equals(m.optString("role")) && i == history.length() - 1) m.put("content", line);
                if ("user".equals(m.optString("role"))) {
                    String c = m.optString("content");
                    for (String rules : new String[]{Sketch.RULES, Sketch.SHAPE_RULES})
                        if (c.endsWith(rules)) m.put("content", c.substring(0, c.length() - rules.length()));
                    break;
                }
            }
        } catch (JSONException ignored) {
        }
    }

    private void refreshScrollFollow() {
        if (followBtn == null) return;
        followBtn.setText(scrollAutoFollow ? "\u23F8" : "\u2193");
        String tip = scrollAutoFollow
                ? "Keep at bottom: on. Tap to pause"
                : "Keep at bottom: off. Tap to resume following the newest reply";
        if (busy && !scrollAutoFollow)
            tip += ". New output is arriving above; tap to jump to the bottom";
        followBtn.setContentDescription(tip);
        followBtn.setSelected(scrollAutoFollow);
        refreshFollowThrob();
    }

    /** Soft pulse while generating so ⏸/↓ is noticeable when the chat has no scrollbar. Faster when paused. */
    private void refreshFollowThrob() {
        if (followBtn == null) return;
        if (!busy) {
            if (followThrob != null) {
                followThrob.cancel();
                followThrob = null;
            }
            followBtn.setAlpha(scrollAutoFollow ? 1f : 0.85f);
            return;
        }
        long period = scrollAutoFollow ? 900L : 520L;
        if (followThrob != null && followThrob.getDuration() != period) {
            followThrob.cancel();
            followThrob = null;
        }
        if (followThrob == null) {
            float dim = scrollAutoFollow ? 0.42f : 0.22f;
            followThrob = android.animation.ObjectAnimator.ofFloat(followBtn, View.ALPHA, 1f, dim);
            followThrob.setDuration(period);
            followThrob.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            followThrob.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            followThrob.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        }
        if (!followThrob.isStarted()) followThrob.start();
    }

    private void setScrollAutoFollow(boolean enabled) {
        scrollAutoFollow = enabled;
        refreshScrollFollow();
        if (enabled) scrollToBottom();
    }

    private void scrollToBottom() {
        if (userDraggingScroll) return;
        if (!scrollAutoFollow) return;
        View focused = scroll.findFocus();
        if (focused instanceof SelectableTextView && ((TextView) focused).hasSelection()) {
            setScrollAutoFollow(false);
            return;
        }
        if (scrollPending) return;
        scrollPending = true;
        scroll.post(() -> {
            scrollPending = false;
            if (userDraggingScroll) return;
            if (!scrollAutoFollow) return;
            View child = scroll.getChildAt(0);
            if (child == null) return;
            int target = Math.max(0, child.getBottom() - scroll.getHeight());
            scroll.scrollTo(0, target);
        });
    }

    // ── An answer that flows in evenly (TextPacer says why) ─────────────
    private TextPacer pacer;
    private AssistantBubble pacedReply;
    private String pacedText = "";
    private boolean pacedDone;
    private long pacedAt;
    private final Runnable paceTask = this::pace;

    private void paceText(AssistantBubble reply, String text) {
        if (reply.options.style != ChatOptions.Style.SMOOTH || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
            if (reply.phosphor != null) reply.phosphor.show(text);
            else reply.body.setText(styled(this, text));
            return;
        }
        if (pacedReply != reply) {
            settleText();
            pacer = new TextPacer();
            pacedReply = reply;
            pacedDone = false;
            pacedAt = System.nanoTime();
            pacedText = text;
            pace();
        }
        pacedText = text;
    }

    private void pace() {
        uiHandler.removeCallbacks(paceTask);
        if (pacedReply == null) return;
        long now = System.nanoTime();
        int n = pacer.step(pacedText.length(), (now - pacedAt) / 1e9, pacedDone);
        pacedAt = now;
        String cut = TextPacer.cut(pacedText, n);
        pacedReply.body.setText(styled(this, cut));
        scrollToBottom();
        if (pacedDone && cut.length() == pacedText.length()) { pacedReply = null; return; }
        uiHandler.postDelayed(paceTask, TextPacer.intervalMs(pacedText.length()));
    }

    /** The whole text now: something else is about to be written into this bubble. */
    private void settleText() {
        uiHandler.removeCallbacks(paceTask);
        if (pacedReply != null) pacedReply.body.setText(styled(this, pacedText));
        pacedReply = null;
    }

    /** Reply text with code blocks coloured by syntax, `inline code` and **bold**; see RichText. */
    static CharSequence styled(Context context, String text) {
        RichText r = RichText.parse(text);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(r.text);
        int flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        ChatFonts.Look codeLook = ChatFonts.look(context, ChatFonts.Role.CODE);
        for (RichText.Run run : r.runs) {
            if (run.end <= run.start) continue;
            switch (run.kind) {
                case CODE_BLOCK:
                    sb.setSpan(new android.text.style.TypefaceSpan(
                            codeLook.family == ChatFonts.Family.MONOSPACE ? "monospace" : "sans-serif"),
                            run.start, run.end, flags);
                    sb.setSpan(new android.text.style.RelativeSizeSpan(0.86f), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.BackgroundColorSpan(0xFF0C0C13), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.ForegroundColorSpan(codeLook.color), run.start, run.end, flags);
                    break;
                case CODE_INLINE:
                    sb.setSpan(new android.text.style.TypefaceSpan("monospace"), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.BackgroundColorSpan(0x26FFFFFF), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.ForegroundColorSpan(codeLook.color), run.start, run.end, flags);
                    break;
                case BOLD:
                    sb.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.ForegroundColorSpan(0xFFFFFFFF), run.start, run.end, flags);
                    break;
                case LABEL:
                    sb.setSpan(new android.text.style.TypefaceSpan("monospace"), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.RelativeSizeSpan(0.72f), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.ForegroundColorSpan(TEXT_MUTED), run.start, run.end, flags);
                    break;
                case COMMENT:
                    sb.setSpan(new android.text.style.StyleSpan(Typeface.ITALIC), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.ForegroundColorSpan(0xFF8C8C8C), run.start, run.end, flags);
                    break;
                default:
                    int color;
                    switch (run.kind) {
                        case KEYWORD: color = 0xFFE040FB; break;
                        case STRING: color = 0xFFB2FF59; break;
                        case NUMBER: color = 0xFFFF9800; break;
                        case TAG: color = 0xFFFF4F9A; break;
                        case ATTRIBUTE: color = 0xFFFFD740; break;
                        default: color = 0xFFFF80AB; break;   // FUNCTION
                    }
                    sb.setSpan(new android.text.style.ForegroundColorSpan(color), run.start, run.end, flags);
            }
        }
        return sb;
    }

    static CharSequence styledThought(Context context, String text) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(styled(context, text));
        ChatFonts.applyRoleSpan(sb, context, ChatFonts.Role.THINKING);
        return sb;
    }

    static CharSequence styledTool(Context context, String text) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        int pos = 0;
        while (pos < text.length()) {
            int jsonAt = -1;
            for (int j = pos; j < text.length(); j++) {
                char c = text.charAt(j);
                if (c == '{' || c == '[') {
                    jsonAt = j;
                    break;
                }
            }
            if (jsonAt < 0) {
                appendToolPlain(context, sb, text.substring(pos));
                break;
            }
            if (jsonAt > pos) appendToolPlain(context, sb, text.substring(pos, jsonAt));
            int end = RichText.jsonSpanEnd(text, jsonAt);
            appendToolJson(context, sb, text.substring(jsonAt, end));
            pos = end;
        }
        return sb;
    }

    private static void appendToolPlain(Context context, android.text.SpannableStringBuilder sb, String text) {
        if (text.isEmpty()) return;
        int start = sb.length();
        sb.append(text);
        ChatFonts.applyRoleSpan(sb, context, ChatFonts.Role.TOOL, start, sb.length());
    }

    private static void appendToolJson(Context context, android.text.SpannableStringBuilder sb, String json) {
        RichText r = RichText.parseJson(json);
        int base = sb.length();
        sb.append(r.text);
        int flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        ChatFonts.Look look = ChatFonts.look(context, ChatFonts.Role.TOOL);
        sb.setSpan(new android.text.style.TypefaceSpan(
                look.family == ChatFonts.Family.MONOSPACE ? "monospace" : "sans-serif"), base, sb.length(), flags);
        for (RichText.Run run : r.runs) {
            if (run.end <= run.start) continue;
            int color;
            switch (run.kind) {
                case JSON_KEY: color = ChatFonts.syntaxJsonKey(context); break;
                case JSON_LITERAL: color = ChatFonts.syntaxJsonLiteral(context); break;
                case STRING: color = ChatFonts.syntaxJsonString(context); break;
                case NUMBER: color = ChatFonts.syntaxJsonNumber(context); break;
                case JSON_LBRACE: color = ChatFonts.syntaxJsonLBrace(context); break;
                case JSON_RBRACE: color = ChatFonts.syntaxJsonRBrace(context); break;
                case JSON_LBRACKET: color = ChatFonts.syntaxJsonLBracket(context); break;
                case JSON_RBRACKET: color = ChatFonts.syntaxJsonRBracket(context); break;
                case JSON_COLON: color = ChatFonts.syntaxJsonColon(context); break;
                case JSON_COMMA: color = ChatFonts.syntaxJsonComma(context); break;
                default: color = look.color; break;
            }
            sb.setSpan(new android.text.style.ForegroundColorSpan(color), base + run.start, base + run.end, flags);
        }
    }

    private static final class AssistantBubble {
        final TextView body;
        final ProgressBar spinner;
        final LinearLayout card;

        final ChatOptions options;
        final PhosphorText phosphor;
        ChatDisclosure thought, tool;
        ToolGroup group;
        ManagedProviders.Change change;
        int toolIndex;

        ChatDetails toolDetails(String reasoning, String name, JSONObject arguments, String result, String state) {
            return new ChatDetails(reasoning, name, arguments, result)
                    .display(toolIndex + 1, group == null ? 1 : group.queued.size(), state);
        }
        String loopStats;
        String loopExcerpt;
        String stoppedThought;
        boolean recoveringAfterLoop;
        long recoveryBaseDurationMs;
        long thoughtStartedAt, thoughtDurationMs;

        AssistantBubble(TextView body, ProgressBar spinner, LinearLayout card, ChatOptions options) {
            this.body = body;
            this.spinner = spinner;
            this.card = card;
            this.options = options;
            phosphor = options.style == ChatOptions.Style.PHOSPHOR
                    ? new PhosphorText(body, body.getContext(), ChatFonts.Role.ASSISTANT) : null;
        }
    }

    private void showThought(AssistantBubble reply, String text, boolean live) {
        showThought(reply, text, live, false);
    }

    private void showThought(AssistantBubble reply, String text, boolean live, boolean restored) {
        if (text == null) text = "";
        if (reply.options.thinkingDisplay == ChatOptions.ThinkingDisplay.HIDDEN && reply.loopStats == null) {
            if (reply.thought != null) reply.thought.hideDetails();
            return;
        }
        if (text.isEmpty() && !live && reply.thought == null) return;
        if (reply.thought == null) {
            reply.thought = new ChatDisclosure(reply.card, reply.body,
                    reply.options.style == ChatOptions.Style.PHOSPHOR);
            placeDisclosure(reply, reply.thought);
            reply.thought.body.setPadding(0, dp(4), 0, dp(4));
            reply.spinner.setVisibility(View.GONE);
        } else if (live) {
            reply.spinner.setVisibility(View.GONE);
        }
        if (!restored && reply.thoughtStartedAt == 0 && genStartNano != 0)
            reply.thoughtStartedAt = System.currentTimeMillis();
        if (!restored && !live && genStartNano != 0
                && (reply.thoughtDurationMs == 0 || reply.recoveringAfterLoop)) {
            long pass = Math.max(0, (System.nanoTime() - genStartNano) / 1_000_000L);
            reply.thoughtDurationMs = reply.recoveringAfterLoop ? reply.recoveryBaseDurationMs + pass : pass;
        }
        String shown = text;
        if (reply.recoveringAfterLoop) {
            String prior = reply.stoppedThought == null ? "" : reply.stoppedThought;
            shown = prior + (prior.isEmpty() ? "" : "\n\n") + "Thinking-off recovery\n" + text;
        }
        reply.thought.thought(shown, live, reply.options.thinkingDisplay);
        reply.thought.thoughtInfo(reply.thoughtStartedAt, reply.thoughtDurationMs);
        if (reply.loopStats != null && !(reply.recoveringAfterLoop && live))
            reply.thought.loop(reply.loopStats, reply.recoveringAfterLoop ? shown : reply.stoppedThought, reply.loopExcerpt);
    }

    private final java.util.Set<ChatDisclosure> toolViews =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /** The first collapsed thought or tool shares the model line; later ones take their own full-width line. */
    private void placeDisclosure(AssistantBubble reply, ChatDisclosure disclosure) {
        LinearLayout header = (LinearLayout) reply.spinner.getParent();
        widenBubble(reply);
        header.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        boolean headerTaken = (reply.thought != null && reply.thought != disclosure && reply.thought.sharesModelLine())
                || (reply.tool != null && reply.tool != disclosure && reply.tool.sharesModelLine());
        if (headerTaken) disclosure.placeOwnLine();
        else disclosure.placeBesideModel(header);
        if (reply.thought != null && reply.tool != null) {
            int thoughtAt = reply.card.indexOfChild(reply.thought.panel);
            int toolAt = reply.card.indexOfChild(reply.tool.panel);
            if (thoughtAt >= 0 && toolAt >= 0 && thoughtAt > toolAt) {
                reply.card.removeView(reply.thought.panel);
                reply.card.addView(reply.thought.panel, reply.card.indexOfChild(reply.tool.panel));
            }
        }
    }

    private void showTool(AssistantBubble reply, ChatDetails details) {
        if (reply.tool == null) {
            reply.tool = new ChatDisclosure(reply.card, reply.body, false);
            toolViews.add(reply.tool);
            widenBubble(reply);
            placeDisclosure(reply, reply.tool);
        }
        reply.tool.tool(details, reply.options.expandTools, reply.options.rawTools);
        if (details.position == 1) reply.body.setVisibility(View.GONE);
        if (busy) {
            toolProgress = reply.tool.toolLive() ? reply.tool.progress() : null;
            applyStatus();
        }
    }

    private AssistantBubble addAssistantBubble() {
        welcomeContainer.setVisibility(View.GONE);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.START);
        row.setContentDescription("Assistant message from " + ModelSpec.current(this).label);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(SURFACE, 18, BORDER, 1));
        card.setPadding(dp(14), dp(11), dp(14), dp(12));

        // Header: logo + model name + spinning indicator
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.tensorfold_logo);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(15), dp(15));
        logoLp.setMarginEnd(dp(6));
        header.addView(logo, logoLp);

        TextView name = new TextView(this);
        name.setText(ModelSpec.current(this).label);
        name.setTextSize(11.5f);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(0xE6E6B8FF);
        header.addView(name);

        ProgressBar spinner = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(HOTPINK));
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        spLp.setMarginStart(dp(8));
        if (modelLoadedOnce) spinner.setVisibility(View.GONE);
        header.addView(spinner, spLp);

        card.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Body
        TextView body = new SelectableTextView(this);
        body.setText(modelLoadedOnce ? "Thinking…" : "Loading model & thinking…");
        body.setLineSpacing(dp(3), 1.0f);
        ChatFonts.apply(body, this, ChatFonts.Role.ASSISTANT);
        body.setTypeface(body.getTypeface(), Typeface.ITALIC);
        body.setTextIsSelectable(true);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(6);
        card.addView(body, bodyLp);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.rightMargin = dp(24);
        row.addView(card, cardLp);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(12);
        messages.addView(row, rowLp);
        scrollToBottom();

        return new AssistantBubble(body, spinner, card, ChatOptions.read(getPreferences(0)));
    }

    /**
     * A finished reply drawn the way generate() leaves it: no spinner, normal text, code and bold styled, and the remix
     * chips when it made a Canvas page.
     */
    /** A saved reply; one from before the "page" mark has a page when its chat was saved in Canvas mode. */
    private AssistantBubble addSavedReply(JSONObject b, boolean canvas, ChatDetails details) {
        String text = b.optString("text");
        // Old versions put the entire tagged reply in the display transcript.
        Thoughts.Frame old = new Thoughts.Frame(text, true);
        AssistantBubble reply = addFinishedAssistantBubble(old.answer,
                b.optBoolean("page", canvas && extractHtml(old.answer) != null), canvas);
        reply.loopStats = b.optString("loop_stats", null);
        reply.loopExcerpt = b.optString("loop_excerpt", null);
        reply.stoppedThought = b.optString("loop_thought", null);
        reply.thoughtStartedAt = b.optLong("thought_started_at", 0);
        reply.thoughtDurationMs = b.optLong("thought_duration_ms", 0);
        showThought(reply, reply.loopStats != null ? (reply.stoppedThought == null ? "" : reply.stoppedThought)
                : details == null ? old.thought : details.thought, false, true);
        if (details != null && details.arguments != null) showTool(reply, details);
        if ((b.has("attempt") && !"skipped".equals(b.optString("tool_state"))) || b.optBoolean("tool_prose")) reply.body.setVisibility(View.VISIBLE);
        return reply;
    }

    private void addFinishedAssistantBubble(String text, boolean page) {
        addFinishedAssistantBubble(text, page, false);
    }

    private AssistantBubble addFinishedAssistantBubble(String text, boolean page, boolean canvas) {
        AssistantBubble reply = addAssistantBubble();
        reply.spinner.setVisibility(View.GONE);
        ChatFonts.apply(reply.body, this, ChatFonts.Role.ASSISTANT);
        if (page || (canvas && CanvasCore.pageShown(text, CanvasCore.UNFINISHED) != null)) showPageReply(reply, text, page);
        else reply.body.setText(styled(this, text));
        return reply;
    }

    /**
     * A finished reply to a page question: how it went, in words, with the code behind "Show code". Without a page in it
     * the reply is shown as it is.
     */
    private void showPageReply(AssistantBubble reply, String text, boolean opened) {
        String words = CanvasCore.pageShown(text, opened ? CanvasCore.READY : CanvasCore.UNFINISHED);
        reply.body.setText(styled(this, words == null ? text : words));
        if (words == null && !opened) return;
        FlowRow row = opened ? addRemixChips(reply) : chipRow(reply);
        if (words == null) return;
        TextView code = chip("Show code");
        code.setOnClickListener(v -> {
            boolean show = "Show code".contentEquals(code.getText());
            reply.body.setText(styled(this, show ? text : words));
            code.setText(show ? "Hide code" : "Show code");
            code.setContentDescription(code.getText());
        });
        row.addView(code);
    }

    /** The remix chip rows on screen; hidden while a reply is being written. */
    private final java.util.List<View> remixRows = new java.util.ArrayList<>();

    /** Make it a game, Add sound, Make it harder, Change colours: under a reply that made a Canvas page. */
    private FlowRow addRemixChips(AssistantBubble reply) {
        FlowRow row = chipRow(reply);
        for (String label : CanvasCore.REMIXES) {
            TextView chip = chip(CanvasCore.remixIcon(label) + " " + label);
            chip.setContentDescription(label);
            chip.setOnClickListener(v -> remix(label));
            row.addView(chip);
        }
        return row;
    }

    private TextView chip(String text) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextSize(12);
        chip.setTypeface(null, Typeface.BOLD);
        chip.setTextColor(Color.WHITE);
        chip.setSingleLine(true);
        chip.setBackground(rounded(SURFACE_RAISED, 14, 0x66FF69B4, dp(1)));
        chip.setPadding(dp(10), dp(5), dp(10), dp(5));
        return chip;
    }

    /** An empty row for chips at the foot of a reply; hidden while a reply is being written. */
    private FlowRow chipRow(AssistantBubble reply) {
        FlowRow row = new FlowRow(this, dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        row.setVisibility(busy ? View.GONE : View.VISIBLE);
        reply.card.addView(row, lp);
        remixRows.add(row);
        return row;
    }

    /** A remix chip: sent as the next message in this chat, as if typed, with Canvas on. */
    private void remix(String text) {
        if (busy) return;
        if (!canvasMode) {
            toggleCanvasMode();
            saveChat();
        }
        input.setText(text);
        submit();
    }

    /** Saves the chat when no reply is streaming; a reply cut short by a kill is simply not kept. */
    private void saveChat() {
        if (busy) return;
        saveCompletedMessages();
    }

    private void saveCompletedMessages() {
        if (bubbles.length() == 0) return;
        if (chatId == null) chatId = ChatStore.newId();
        ChatStore.save(getFilesDir(), chatId, history, bubbles, canvasMode, lastCanvasHtml,
                lastRequestContext, lastRequestBudget, lastRequestReplyLimit, lastRequestModel, lastRequestModelId, project);
        ChatStore.setContextOverride(getFilesDir(), chatId, contextOverrideEnabled, contextOverridePercent);
    }

    /**
     * Draws the chat saved before Android killed the app in the background. The engine starts empty in a new
     * process and is sent the whole history each turn, so the next message reads the restored chat again.
     */
    private void restoreChat() {
        JSONObject saved = ChatStore.loadCurrent(getFilesDir());
        if (saved == null || saved.optJSONArray("bubbles").length() == 0) {
            // An empty chat keeps the last Canvas choice: with Canvas as the chat animation, a tester found it off
            // after every restart (16 Dec 2026). A saved chat still keeps its own.
            if (getPreferences(0).getBoolean(LAST_CANVAS, false) != canvasMode) toggleCanvasMode();
            return;
        }
        chatId = ChatStore.current(getFilesDir());
        drawChat(saved);
        queueArchivedCache(saved);
        restoreMcpSessionForChat();
        if (getPreferences(0).getBoolean("turn_active", false)) {
            getPreferences(0).edit().putBoolean("turn_active", false).apply();
            Toast.makeText(this, "The app was closed while it was answering. Your chat is restored: send the "
                    + "question again to get the answer.", Toast.LENGTH_LONG).show();
        }
    }

    /** Rebind live MCP tools when continuing a saved chat whose system message advertised the MCP catalog. */
    private void restoreMcpSessionForChat() {
        if (canvasMode || !"github".equals(BuildConfig.FLAVOR) || history == null || history.length() == 0) return;
        JSONObject system = history.optJSONObject(0);
        if (system == null) return;
        String prompt = system.optString("content");
        if (!prompt.contains("MCP servers and tools:") && !prompt.contains("### MCP servers")) return;
        ensureMcpSuiteForChat();
        McpSettings.Selected selected = McpSettings.selected;
        if (selected == null || selected.bindings.isEmpty()) return;
        enabledMcp = selected;
        mcpHistory = history;
        android.util.Log.i("TensorFold", "mcp: restored saved chat tool bindings (" + selected.bindings.size() + " tools)");
    }

    /** Puts a saved chat on screen and in the model's history (the whole history is sent each turn). */
    private void drawChat(JSONObject saved) {
        if (projects != null) projects.clear();
        project = projects == null ? null : CodingWorkspace.restore(saved.optJSONObject("workspace"));
        turnSuite = enabledMcp = null;
        mcpHistory = null;
        oneShot = null;
        history = saved.optJSONArray("history");
        bubbles = saved.optJSONArray("bubbles");
        lastRequestContext = saved.optJSONArray("request_context");
        if (lastRequestContext == null) lastRequestContext = new JSONArray();
        lastRequestBudget = saved.optInt("request_budget", 0);
        lastRequestReplyLimit = saved.optInt("reply_limit", 0);
        lastRequestModel = saved.optString("request_model", "");
        lastRequestModelId = saved.optString("request_model_id", "");
        contextOverrideEnabled = saved.optBoolean("context_override_enabled", false);
        contextOverridePercent = Math.max(10, Math.min(100, saved.optInt("context_override_percent", 100)));
        drawBubbles(saved.optBoolean("canvas"));
        if (saved.has("canvasHtml")) loadCanvasHtml(saved.optString("canvasHtml"));
        if (saved.optBoolean("canvas") != canvasMode) toggleCanvasMode();
        // The last answer was a drawing: a change ("add whiskers") draws it again with the change.
        // Remarks after it (answers that are neither a drawing nor a page, to a remark) keep it.
        lastSketch = null;
        turnService = false; // a service run belongs to its own chat (codexmb)
        for (int i = bubbles.length() - 1; i >= 0; i--) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b == null) continue;
            if (b.has("sketch")) { lastSketch = b.optString("sketch"); break; }
            if (b.optBoolean("page") || ("user".equals(b.optString("role")) && !CanvasCore.isRemark(b.optString("text")))) break;
        }
    }

    private void drawBubbles(boolean canvas) {
        java.util.Map<Integer, ChatDetails> details = ChatDetails.restore(history, bubbles);
        AssistantBubble current = null;
        for (int i = 0; i < bubbles.length(); i++) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b == null) continue;
            ChatDetails item = details.get(i), previous = details.get(i-1);
            if ("user".equals(b.optString("role"))) {
                addUserBubble(b.optString("text"));
                current = null;
            } else if (current != null && item != null && previous != null && item.position > 1
                    && item.position == previous.position + 1 && item.total == previous.total) {
                showTool(current, item);
            } else current = addSavedReply(b, canvas, item);
        }
    }

    /** The newest drawing's strokes saved in this chat (cut at 6000 characters), or null. */
    private String savedDrawRaw() {
        for (int i = bubbles.length() - 1; i >= 0; i--) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b != null && b.has("raw") && b.optBoolean("page")) return b.optString("raw");
        }
        return null;
    }

    private void loadCanvasHtml(String html) {
        if (destroyed) return;
        html = closeCutPage(html);   // also covers a page saved before the closing-tag fix
        lastCanvasHtml = html;
        updateStage();
        canvasEmptyHint.setVisibility(View.GONE);
        canvasError = null;
        if (canvasErrorBar != null) canvasErrorBar.setVisibility(View.GONE);
        String fitHead = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; "
                + "script-src 'unsafe-inline' 'unsafe-eval'; style-src 'unsafe-inline'; img-src data: blob:; "
                + "font-src data:; media-src data: blob:; connect-src 'none'; form-action 'none'\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                // A page taller than the screen scrolls (a landing page could not reach its end: Chris, Android tester,
                // 14 Dec 2026); a game's canvas still fits the screen by the rule below.
                + "<style>html,body{margin:0;padding:0;max-width:100vw;overflow-x:hidden;overflow-y:auto;-webkit-overflow-scrolling:touch;}"
                + "canvas{max-width:100vw!important;max-height:100vh!important;width:auto!important;height:auto!important;object-fit:contain!important;}</style>"
                + "<script>" + CanvasCore.PAGE_STORAGE + CANVAS_CHECKS + "</script>";
        String wrapped;
        int headIdx = html.toLowerCase().indexOf("<head>");
        if (headIdx >= 0) {
            wrapped = html.substring(0, headIdx + 6) + fitHead + html.substring(headIdx + 6);
        } else {
            wrapped = fitHead + html;
        }
        // A page that sizes its canvas once (window.innerWidth x innerHeight) draws nothing if it loads before the
        // web view has a size: a restored chat stayed black until Reload (S26, 13 Dec). So the load waits for a size.
        pendingCanvasPage = wrapped;
        if (canvasWebView.getWidth() > 0 && canvasWebView.getHeight() > 0) {
            canvasWebView.loadDataWithBaseURL("about:blank", wrapped, "text/html", "utf-8", null);
            pendingCanvasPage = null;
        }
    }

    /**
     * Runs before the page's own script, on the same line as its head so the page's line numbers stay. Two mistakes
     * a model-written page makes without any script error, both seen on the S26 on 13 Dec 2026 in one page that
     * stayed black: the canvas is never sized (it gets the window size here unless the page gives it one), and a
     * drawing call gets NaN or undefined (reported once as a console error "Canvas check: ... @line N", which the
     * error bar shows and Fix it sends).
     */
    private static final String CANVAS_CHECKS = ""
                + "(function(){function __cvsay(m,l){if(said)return;said=1;console.error('Canvas check: '+m+(l?' @line '+l:''));}var said=0;function __cvln(){try{var s=S"
                + "tring(new Error().stack).split(String.fromCharCode(10));for(var i=0;i<s.length;i++){if(s[i].indexOf('__cv')>=0)continue;var m=/:([0-9]+):[0-9]+[)]? *$"
                + "/.exec(s[i]);if(m)return +m[1];}}catch(e){}return 0;}function __cvsize(c){if(!c.hasAttribute('width')&&!c.hasAttribute('height')){c.width=innerWidth;c"
                + ".height=innerHeight;}}new MutationObserver(function(ms){for(var k=0;k<ms.length;k++){var a=ms[k].addedNodes;for(var i=0;i<a.length;i++){var e=a[i];if("
                + "e.tagName==='CANVAS')__cvsize(e);else if(e.querySelectorAll){var q=e.querySelectorAll('canvas');for(var j=0;j<q.length;j++)__cvsize(q[j]);}}}}).observ"
                + "e(document,{childList:true,subtree:true});var P=window.CanvasRenderingContext2D&&CanvasRenderingContext2D.prototype;if(P)['arc','moveTo','lineTo','fil"
                + "lRect','strokeRect','rect','ellipse','quadraticCurveTo','bezierCurveTo','translate'].forEach(function(n){var f=P[n];if(!f)return;P[n]=function __cvw()"
                + "{if(!said)for(var i=0;i<arguments.length;i++){var v=arguments[i];if(v===undefined||(typeof v==='number'&&!isFinite(v))){__cvsay(n+'() is called with '"
                + "+v+' as argument '+(i+1)+', so it draws nothing',__cvln());break;}}return f.apply(this,arguments);};});})();";

    /** The page waiting for the web view to get a size, and whether a rotation asked for the page to load again. */
    private String pendingCanvasPage = null;

    /** The first script error of the page now in Canvas (null: none seen), the line it was reported at, and its bar. */
    private String canvasError = null;
    private int canvasErrorLine = 0;
    private LinearLayout canvasErrorBar;
    private TextView canvasErrorText;
    private boolean reloadCanvasOnResize = false;

    private void watchCanvasSize() {
        canvasWebView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int w = r - l, h = b - t;
            if (w <= 0 || h <= 0) return;
            if (pendingCanvasPage != null) {
                String page = pendingCanvasPage;
                pendingCanvasPage = null;
                reloadCanvasOnResize = false;
                canvasWebView.loadDataWithBaseURL("about:blank", page, "text/html", "utf-8", null);
            } else if (reloadCanvasOnResize && (w != or - ol || h != ob - ot)) {
                reloadCanvasOnResize = false;
                if (lastCanvasHtml != null) loadCanvasHtml(lastCanvasHtml);
            }
        });
    }

    /**
     * The first uncaught script error of the page in Canvas: shown under the page with a Fix it button. Later errors
     * of the same page are dropped (a slip in the draw loop repeats every frame). The page's own console.error calls
     * and blocked network loads are not script errors and are left out.
     */
    private void showCanvasError(String message, int line) {
        if (canvasError != null || lastCanvasHtml == null || message == null) return;
        boolean check = message.startsWith(CANVAS_CHECK);
        if (!check && !message.startsWith("Uncaught")) return;
        if (check) {   // its own line is in the message: the console line is the check's, not the page's
            line = 0;
            int at = message.lastIndexOf(" @line ");
            if (at > 0) {
                try { line = Integer.parseInt(message.substring(at + 7).trim()); } catch (NumberFormatException e) { }
                message = message.substring(0, at);
            }
        }
        canvasError = message.length() > 200 ? message.substring(0, 200) : message;
        canvasErrorLine = line;
        canvasErrorText.setText((check ? "This page is not drawing right:\n" + canvasError.substring(CANVAS_CHECK.length())
                : "This page has an error, so it may not run:\n" + canvasError) + (line > 0 ? " (line " + line + ")" : ""));
        canvasErrorBar.setVisibility(View.VISIBLE);
    }

    /** The text Fix it sends: the browser's message, the line it names and the one before (when short), and what to do. */
    private static final String CANVAS_CHECK = "Canvas check: ";

    static String canvasFixPrompt(String html, String error, int line) {
        boolean check = error.startsWith(CANVAS_CHECK);
        StringBuilder b = new StringBuilder(check
                ? "The page runs without a script error but does not draw right. A check of the page found: "
                        + error.substring(CANVAS_CHECK.length())
                : "The page does not run. The browser reports: " + error);
        if (line > 0 && html != null) {
            String[] lines = html.split("\n", -1);
            b.append(" at line ").append(line);
            if (line <= lines.length) {
                String src = lines[line - 1].trim();
                if (!src.isEmpty() && src.length() <= 160) b.append(": `").append(src).append('`');
                // A syntax slip is often at the end of the line before the one the browser names.
                String before = line >= 2 ? lines[line - 2].trim() : "";
                if (!before.isEmpty() && before.length() <= 160) b.append(" (the line before it: `").append(before).append("`)");
            }
        }
        return b.append(check ? ". Find where that value comes from and fix it" : ". Fix this error")
                .append(", check the rest of the script for the same kind of mistake, and reply with the full "
                        + "corrected page.").toString();
    }

    /**
     * Share: the page in Canvas as an .html file named after the question that started it (past remix chips and Fix it
     * messages), with the LocalFrontier footer line in the shared file only, through the Android share sheet.
     */
    private void shareCanvasPage() {
        if (lastCanvasHtml == null) {
            Toast.makeText(this, "No page to share yet", Toast.LENGTH_SHORT).show();
            return;
        }
        File root = ShareProvider.folder(this);
        File[] old = root.listFiles();
        if (old != null) {   // files shared more than a day ago are no longer needed
            long cutoff = System.currentTimeMillis() - 24L * 3600 * 1000;
            for (File dir : old) {
                if (dir.lastModified() >= cutoff) continue;
                File[] inside = dir.listFiles();
                if (inside != null) for (File f : inside) f.delete();
                dir.delete();
            }
        }
        // A folder of its own per share, so two pages from the same question do not overwrite each other mid-share.
        File dir = new File(root, java.util.UUID.randomUUID().toString());
        File file = new File(dir, CanvasCore.shareFileName(canvasPagePrompt()));
        try {
            if (!dir.mkdirs()) throw new java.io.IOException("folder not made");
            java.nio.file.Files.write(file.toPath(), CanvasCore.shared(lastCanvasHtml).getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            android.util.Log.w("TensorFold", "canvas share failed: " + e);
            Toast.makeText(this, "The page could not be written for sharing", Toast.LENGTH_SHORT).show();
            return;
        }
        android.net.Uri uri = ShareProvider.uriFor(this, file);
        android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/html")
                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                .putExtra(android.content.Intent.EXTRA_TITLE, file.getName())
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(android.content.ClipData.newUri(getContentResolver(), file.getName(), uri));
        try {
            startActivity(android.content.Intent.createChooser(send, "Share page"));
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, "No app on this phone can take the page", Toast.LENGTH_SHORT).show();
        }
    }

    /** The question behind the page in Canvas: the user's messages before the reply that made it (CanvasCore.pagePrompt). */
    private String canvasPagePrompt() {
        int upTo = bubbles.length();
        for (int i = bubbles.length() - 1; i >= 0; i--) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b != null && "assistant".equals(b.optString("role"))
                    && lastCanvasHtml.equals(extractHtml(b.optString("text")))) {
                upTo = i;
                break;
            }
        }
        java.util.List<String> asked = new java.util.ArrayList<>();
        for (int i = 0; i < upTo; i++) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b != null && "user".equals(b.optString("role"))) asked.add(b.optString("text"));
        }
        return CanvasCore.pagePrompt(asked);
    }

    private void fixCanvasError() {
        if (canvasError == null) return;
        if (busy) { setStatus("Wait for the reply to finish, then tap Fix it", HOTPINK, false); return; }
        input.setText(canvasFixPrompt(lastCanvasHtml, canvasError, canvasErrorLine));
        submit();
    }

    private String extractHtml(String text) {
        return CanvasCore.pickPage(text);
    }

    static String closeCutPage(String html) {
        return CanvasCore.closeCutPage(html);
    }

    private void clearChat() {
        if (busy) return;
        oneShot = null;
        exitRoom();
        voice.stop();
        epoch++;
        SlackConnection.clearSearch();
        history = new JSONArray();
        lastRequestContext = new JSONArray();
        lastRequestBudget = 0;
        lastRequestReplyLimit = 0;
        lastRequestModel = "";
        lastRequestModelId = "";
        lastCheckpoint = pendingCheckpoint = null;
        contextOverrideEnabled = false;
        contextOverridePercent = 100;
        if (projects != null) projects.clear();
        project = null;
        turnSuite = enabledMcp = null;
        mcpHistory = null;
        keptFrom = 0;
        bubbles = new JSONArray();
        turnPrompt = null;
        contextTrimNoted = false;
        // The old chat stays saved in the list (Chats); the next save starts a new one.
        chatId = null;
        ChatStore.setCurrent(getFilesDir(), null);
        // The new chat starts with an empty Canvas: otherwise the old page stays on screen, the next save writes it
        // into the new chat's file, and the "no HTML page" hint never shows because a page seems to exist.
        lastCanvasHtml = null;
        lastSketch = null;
        turnService = false; // a service run belongs to its own chat (codexmb)
        if (sketchCanvas && canvasMode && !busy) toggleCanvasMode();
        canvasWebView.loadUrl("about:blank");
        canvasEmptyHint.setText(CANVAS_HINT);
        canvasEmptyHint.setVisibility(View.VISIBLE);
        stageText = "";
        stage.clearTalk();
        updateStage();
        messages.removeAllViews();
        remixRows.clear();
        fillStarters();
        welcomeContainer.setVisibility(View.VISIBLE);
        // Face to face uses the model too: it forgets its talk, and empties the model when its answer has ended.
        if (faceToFace != null && faceToFace.isOn()) faceToFace.newTalk();
        else EngineBridge.reset();
        refreshModelCheck();
        updateNewChatButton();
    }

    /** The next submit is for the model: phone control has tried the line, or it came in as a question. */
    private boolean skipDirect;
    /** The line being submitted came from phone control (said over another app). */
    private boolean phoneLine;
    /** This turn came from phone control: strokes it writes are the draw step's, for the other app, never our Canvas. */
    private boolean turnPhone;
    /**
     * Canvas on, and this turn asks for Gmail, Calendar, Drive or Slack: it has the tools and its answer is words in the
     * chat, not a page (Fold8, 21 Dec 2026: with Canvas on, "search gmail for my flight" came back as a page).
     */
    private boolean turnService;
    /** This turn asks for an HTML page (Canvas on, no drawing, no service): the page rules are its system message. */
    private boolean turnHtmlCanvas;

    /** Control edition: a line spoken over another app, for the model. False when the chat cannot take it now. */
    private boolean takePhoneLine(String line) {
        // A drawing is made on the Canvas and needs no tools, so it is taken with Canvas on or tools off as well.
        boolean drawing = Sketch.subject(line) != null;
        // Canvas on (left on after a drawing) no longer turns a line away: a line said over another app is a phone turn
        // with the tools, never a page (Fold8, 19 Dec 2026: "start a new story in create mode", nothing happened).
        if (busy || destroyed || roomSlug != null || (!drawing && !getPreferences(0).getBoolean(AgentTools.PREF, true))) return false;
        phoneLine = true;
        skipDirect = true;
        input.setText(line);
        submit();
        return busy;
    }

    /** Control edition: what a plain command did, as a chat turn of its own. The model's history does not get it. */
    private void directDone(String prompt, String did) {
        busy = false;
        updateActionButton();
        // The Mic was greyed out and dead after a typed phone command until something else redrew it (Fold8,
        // 18 Dec 2026: "mic button does not work" after "open Chrome").
        updateVoiceButton(voice.active());
        updateNewChatButton();
        if (did == null) {
            skipDirect = true;
            input.setText(prompt);
            submit();
            return;
        }
        addUserBubble(prompt);
        addFinishedAssistantBubble(did, false);
        try {
            bubbles.put(new JSONObject().put("role", "user").put("text", prompt));
            bubbles.put(new JSONObject().put("role", "assistant").put("text", did));
        } catch (JSONException ignored) {
        }
        saveChat();
        setStatus("Phone control ended", DOT_READY, false);
        if (voice.active()) voice.foreground();   // still in the chat: listen for the next line
    }

    private void submit() {
        String prompt = input.getText().toString().trim();
        if (busy || prompt.isEmpty()) return;
        // Starting a new user turn is an explicit request to follow the conversation again.
        setScrollAutoFollow(true);
        if (roomSlug != null) {
            // "Open Instagram" is for this phone, not for the room (S26, 24 Dec 2026: it was posted, nothing opened).
            // Only "open" and the exact name of an installed app: "show me the calendar" is a message for the room.
            String[] named = installedApp(BridgesCore.appsAsked(prompt));
            if (named != null && openLauncher(named)) {
                android.util.Log.i("TensorFold", "open app from a room: opened");
                input.setText("");
                setStatus("Opened " + named[0], DOT_READY, false);
                return;
            }
            postToRoom(prompt);
            return;
        }
        if (faceToFace != null && faceToFace.isTextOnly() && refreshModelCheck()) {
            skipDirect = false;
            input.setText("");
            addUserBubble(prompt);
            updateNewChatButton();
            faceToFace.typed(prompt);
            return;
        }
        boolean forModel = skipDirect;
        skipDirect = false;
        final boolean phoneTurn = phoneLine;
        phoneLine = false;
        turnPhone = phoneTurn;
        // "Scroll up" with the chat in front: the chat scrolls. No bubble is added, since a new one brings the end back.
        ChatScroll way = forModel || canvasPane.getVisibility() == View.VISIBLE ? null : ChatScroll.command(prompt);
        if (way != null) {
            input.setText("");
            View child = scroll.getChildAt(0);
            int end = child == null ? 0 : child.getBottom() - scroll.getHeight();
            scroll.smoothScrollTo(0, way.target(scroll.getScrollY(), scroll.getHeight(), end));
            if (voice.active()) voice.foreground();   // a spoken conversation listens on
            return;
        }
        if (!forModel && PhoneControl.direct(this, prompt, true, did -> onUi(() -> directDone(prompt, did)))) {
            busy = true;
            input.setText("");
            updateActionButton();
            setStatus("Working in other apps…", MAGENTA, true);
            return;
        }
        // "Open my calendar", "show me Slack": the app opens it; no model turn.
        String[] app = forModel ? null : BridgesCore.openApp(prompt);
        // Any other app by its name: Android lets the chat start it, no accessibility switch needed (24 Dec 2026: "open
        // instagram" on the S26 was answered with "I can't open apps").
        if (app == null && !forModel) app = installedApp(BridgesCore.appsAsked(prompt));
        if (app == null && !forModel && PhoneControl.needsSetup(this, prompt,
                name -> installedApp(java.util.Collections.singletonList(name)) != null)) {
            input.setText("");
            String need = "I can do that once Android's own switch for phone control is on. It is under Accessibility, "
                    + "Installed apps, LocalFrontier phone control.";
            addUserBubble(prompt);
            addFinishedAssistantBubble(need, false);
            try {
                bubbles.put(new JSONObject().put("role", "user").put("text", prompt));
                bubbles.put(new JSONObject().put("role", "assistant").put("text", need));
            } catch (JSONException ignored) {
            }
            saveChat();
            PhoneControl.askSwitch(this);
            if (voice.active()) voice.foreground();   // a spoken conversation listens on
            return;
        }
        if (app != null) {
            input.setText("");
            addUserBubble(prompt);
            boolean opened = app.length > 2 ? openLauncher(app) : openNamedApp(app[1]);
            android.util.Log.i("TensorFold", "open app: " + (opened ? " opened" : " not opened"));
            String said = opened ? "Opened " + app[0] + "." : app[0] + " could not be opened. Is it installed?";
            addFinishedAssistantBubble(said, false);
            try {
                bubbles.put(new JSONObject().put("role", "user").put("text", prompt));
                bubbles.put(new JSONObject().put("role", "assistant").put("text", said));
            } catch (JSONException ignored) {
            }
            saveChat();
            return;
        }

        // "draw it in my Instagram story" after a drawing: no model needed, the strokes are traced there.
        String bare = prompt.replaceFirst("(?is)^\\s*in [^,:]{1,40}[,:]\\s*", "");
        if (Sketch.toStory(prompt) && Sketch.thisOne(bare) && PhoneControl.ready(this)) {
            String raw = lastDrawRaw != null ? lastDrawRaw : savedDrawRaw();
            if (raw != null) {
                input.setText("");
                addUserBubble(prompt);
                boolean going = PhoneControl.copyToStory(this, raw, modelLoadedOnce);
                String said = going ? "✏️ Drawing it in a new Instagram story. Nothing is shared: tap Your story yourself."
                        : "⚠️ I can't open Instagram from here (is it installed, and phone control on?).";
                addFinishedAssistantBubble(said, false);
                try {
                    bubbles.put(new JSONObject().put("role", "user").put("text", prompt));
                    bubbles.put(new JSONObject().put("role", "assistant").put("text", said));
                } catch (JSONException ignored) {
                }
                saveChat();
                return;
            }
        }

        if (!refreshModelCheck()) {
            voice.stop();
            welcomeContainer.setVisibility(View.VISIBLE);
            scroll.post(() -> scroll.fullScroll(View.FOCUS_UP));
            return;
        }

        // "draw a whale": the model writes pen strokes and the Canvas draws them as they come (Sketch). Canvas opens
        // for it; the turn has no tools, so the strokes are the whole answer.
        turnSketchBefore = lastSketch;
        sketchWhat = Sketch.subject(prompt);
        // In another app ("in an Instagram story"): phone control draws there with its draw step.
        // "draw a cat in my Instagram story": drawn here first, then traced into a story with the model's memory
        // freed (StoryCopy). Other apps: phone control draws there with its draw step.
        drewThisTurn = false;
        copyAfter = sketchWhat != null && Sketch.toStory(prompt) && PhoneControl.ready(this);
        if (copyAfter) sketchWhat = Sketch.withoutPlace(sketchWhat);
        final boolean drawElsewhere = !copyAfter && sketchWhat != null && Sketch.inOtherApp(prompt) && PhoneControl.ready(this);
        if (drawElsewhere) sketchWhat = null;
        // "make it blue", "add a sun" right after a drawing: drawn again with the change.
        // Never for a line said over another app: "add a sticker" in Instagram is no change to our cat.
        if (sketchWhat == null && lastSketch != null && !phoneTurn && Sketch.isChange(prompt)) sketchWhat = lastSketch;
        // "draw whiskers on it": the cat again, with whiskers, not whiskers alone.
        if (sketchWhat != null && lastSketch != null && !drawElsewhere && Sketch.isPartOnto(prompt)) sketchWhat = lastSketch;
        // A remark in between ("that's a special cat") leaves the drawing on the Canvas, so "add whiskers" after it
        // still changes the drawing (MiniCPM5-15B wrote a page instead, 19 Dec 2026).
        if (sketchWhat != null || !CanvasCore.isRemark(prompt)) lastSketch = null;
        sketchShown = 0;
        sketchLoopStopped = false;
        if (sketchWhat != null && !canvasMode) {
            toggleCanvasMode();
            sketchCanvas = true;
            // Opened for this drawing only: the next start of the app does not open Canvas.
            getPreferences(0).edit().putBoolean(LAST_CANVAS, false).apply();
        }
        // Canvas asks for HTML pages only when the user turned it on; a drawing's Canvas leaves the chat as it was.
        // Canvas on, and a drawing asked for in another app: the turn has the phone tools, not the page.
        // A request for a service, connected here or not (the GitHub editions have no Gmail), and the follow-ups after
        // one until a page is asked for ("what terminal is it?" after a flight search): words, not a page (antigravity).
        final String serviceName = BridgesCore.serviceAsked(prompt);
        final boolean followsService = turnService && !BridgesCore.asksForPage(prompt);
        final boolean serviceTurn = canvasMode && sketchWhat == null && getPreferences(0).getBoolean(AgentTools.PREF, true)
                && (serviceName != null || followsService);
        turnService = serviceTurn;
        if (serviceTurn) android.util.Log.i("TensorFold", "Canvas on, the request is for a service: tools and words this turn");
        final boolean htmlCanvas = canvasMode && !sketchCanvas && !drawElsewhere && !phoneTurn && !serviceTurn;
        turnHtmlCanvas = htmlCanvas;

        input.setText("");
        turnViewMark = messages.getChildCount();
        addUserBubble(prompt);

        final boolean tools = sketchWhat == null && !htmlCanvas && getPreferences(0).getBoolean(AgentTools.PREF, true);
        final boolean environmentAsk = !tools && EnvironmentReader.isQuestion(prompt);
        SlackConnection.clearSearch();
        PhoneControl.beginTurn();
        turnHistoryMark = history.length();
        turnBubbleMark = bubbles.length();
        turnPrompt = prompt;
        turnEffort = selectedEffort();
        try {
            if (history.length() == 0) {
                String system = htmlCanvas && sketchWhat == null
                        ? CANVAS_SYSTEM
                        : activePrompt().body;
                // The first-run answers (name, what to help with): this chat only. Connected apps and Server mode
                // send their own messages and never get this line.
                boolean defaultPrompt = !canvasMode && system.equals(defaultSystemInstruction(ModelSpec.current(this).label).trim());
                String personal = PersonalStartSheet.systemLine(this);
                if (personal != null) system = system.isEmpty() ? personal : system + " " + personal;
                // What the user's own model list tells its model, shown where the list is added.
                String own = htmlCanvas ? "" : ModelList.instructions(this, ModelSpec.current(this));
                if (!own.isEmpty()) system = system.isEmpty() ? own : system + " " + own;
                plainFirstTurn = defaultPrompt && own.isEmpty();
                if (tools && !canvasMode) ensureMcpSuiteForChat();
                enabledMcp = tools && !canvasMode ? McpSettings.selected : null;
                mcpHistory = history;
                if (tools) system = withToolInstructions(system);
                if (!htmlCanvas && promptRisk(tools, enabledMcp)) {
                    PromptTemplates template = activePrompt();
                    system = template.finish(system, true);
                    plainFirstTurn = false;
                    Toast.makeText(this, template.omit ? "Security reminder omitted by template"
                            : "Operator approval reminder added. Tap System prompt to review.", Toast.LENGTH_LONG).show();
                }
                if (!system.isEmpty()) {
                    history.put(new JSONObject().put("role", "system").put("content", system));
                }
            }
            JSONObject first = history.optJSONObject(0);
            boolean canvasChat = first != null && first.optString("content").startsWith(CANVAS_SYSTEM);
            // Notes from memory (the save_note tool's notes.json): the ones that match this question go in front of
            // it when it is sent, quoted, under NOTES_CAP_TOKENS. The saved chat keeps the question alone.
            turnNotes = "";
            turnNotesAt = -1;
            if (tools) {
                java.util.List<NotesMemory.Note> notes = AgentTools.notesForLookup(this);
                if (!notes.isEmpty()) {
                    NotesMemory.Result found = NotesMemory.lookup(prompt, notes, NOTES_CAP_TOKENS, null,
                            ChatContext::tokens);
                    if (!found.ids.isEmpty()) {
                        turnNotes = found.block + "\n\n";
                        turnNotesAt = history.length();
                        android.util.Log.i("TensorFold", "notes: " + found.ids.size() + " of " + notes.size()
                                + " given, about " + found.tokens + " tok, " + found.candidates + " matched");
                    }
                }
            }
            // A request for a service names its tool (and today's date) to the model before its first reply. A plain
            // "search Gmail for ..." is run by the app itself, below.
            appRanTool = false;
            chainCalls.clear();
            // Canvas on too: a Gmail search is the app's own, and its answer is words, not a page (codexmb, 21 Dec 2026:
            // with Canvas on the request went to the page model and came back as HTML).
            gmailWords = sketchWhat == null && getPreferences(0).getBoolean(AgentTools.PREF, true) && GmailTools.usable(this)
                    ? BridgesCore.gmailAsk(prompt) : null;
            askedTool = tools && gmailWords == null ? BridgesCore.serviceTool(prompt, GmailTools.usable(this),
                    CalendarTools.usable(this), DriveTools.usable(this), SlackConnection.usable(this)) : null;
            turnHint = askedTool == null ? "" : BridgesCore.toolHint(askedTool, new java.util.Date(), java.util.TimeZone.getDefault());
            // Asked for a service this app has not got connected: the model says so rather than make up results.
            if (tools && askedTool == null && gmailWords == null && serviceName != null && !serviceUsable(serviceName)) {
                turnHint = BridgesCore.notConnectedHint(serviceName, serviceWhere(serviceName));
                // The hint goes out on the request message; without this mark it was never sent (codexmb).
                if (turnNotesAt < 0) turnNotesAt = history.length();
                android.util.Log.i("TensorFold", "the request is for " + serviceName + ", not connected here: the model is told");
            }
            if (askedTool != null) {
                android.util.Log.i("TensorFold", "the request needs " + askedTool + ": the model is told before its reply");
                if (turnNotesAt < 0) turnNotesAt = history.length();
            }
            history.put(new JSONObject().put("role", "user").put("content", sketchWhat != null ? prompt + Sketch.rulesFor(ModelSpec.current(this).id)
                    : htmlCanvas && !canvasChat && !environmentAsk && gmailWords == null && !CanvasCore.isRemark(prompt)
                    ? prompt + CANVAS_TURN : prompt));
            bubbles.put(new JSONObject().put("role", "user").put("text", prompt));
        } catch (JSONException e) {
            setStatus("Message could not be encoded", DOT_ERROR, false);
            return;
        }
        saveChat();   // the question is kept even if the app is closed while answering
        getPreferences(0).edit().putBoolean("turn_active", true).apply();
        final AssistantBubble bubble = addAssistantBubble();
        if (environmentAsk) {
            // Canvas (and tools off) has no where_am_i tool, so "how is your environment?" is answered as face to
            // face does it: the sensors are read first and the reading goes in front of the question, like notes.
            // The reading takes up to about 12 s (location fix), so it runs off the UI thread.
            final int at = history.length() - 1;
            final boolean online = WebSearch.key(this) != null;
            busy = true;
            setStatus("Reading the sensors…", MAGENTA, true);
            new Thread(() -> {
                String reading = EnvironmentReader.read(this, online);
                onUi(() -> {
                    turnNotes = reading + (canvasMode ? "\n(Answer this one in words, without a code block or a page.)" : "")
                            + "\n\n";
                    turnNotesAt = at;
                    generate(bubble, 0, false);
                });
            }).start();
            return;
        }
        if (gmailWords != null) {
            // Left to itself the phone's model often answers from memory instead of calling the tool (Duo, 20 Dec
            // 2026). "My next flight" reads the emails found and picks the one naming the nearest day ahead.
            final String words = gmailWords;
            final int at = history.length() - 1;
            final boolean nearest = BridgesCore.wantsNearest(prompt, words);
            android.util.Log.i("TensorFold", "the request names a Gmail search: the app runs it" + (nearest ? ", nearest date" : ""));
            busy = true;
            stoppedByUser = false;
            updateActionButton();
            setStatus("Reading Gmail…", MAGENTA, true);
            new Thread(() -> {
                java.util.Map<String, String> q = new java.util.LinkedHashMap<>();
                q.put("query", words);
                AgentTools.Result r = nearest ? GmailTools.next(this, words) : GmailTools.run(this, new AgentTools.Call("gmail_search", q));
                onUi(() -> {
                    if (destroyed) return;
                    if (stoppedByUser) {
                        // Stop was tapped while the search ran: its result is dropped.
                        busy = false;
                        bubble.spinner.setVisibility(View.GONE);
                        setStatus("Stopped", DOT_READY, false);
                        updateActionButton();
                        updateVoiceButton(voice.active());
                        updateNewChatButton();
                        return;
                    }
                    showAppSearch(bubble, r.shown);
                    appRanTool = true;
                    turnNotes = "[The app ran gmail_search for this request]\n" + r.forModel
                            + "\n[If no email is listed, say that nothing was found. Never invent an email.]"
                            + (canvasMode ? "\n(Answer this one in words, without a code block or a page.)" : "") + "\n\n";
                    turnNotesAt = at;
                    generate(addAssistantBubble(), 0, true);
                });
            }, "gmail-search").start();
            return;
        }
        generate(bubble, 0, tools);
    }

    /** The system message of a chat without Canvas, with the tools: what a service turn sends in a Canvas chat. */
    private String toolsSystem() {
        String system = activePrompt().body;
        String personal = PersonalStartSheet.systemLine(this);
        if (personal != null) system = system.isEmpty() ? personal : system + " " + personal;
        String own = ModelList.instructions(this, ModelSpec.current(this));
        if (!own.isEmpty()) system = system.isEmpty() ? own : system + " " + own;
        if (!getPreferences(0).getBoolean(AgentTools.PREF, true)) return activePrompt().finish(system, promptRisk(false, null));
        ensureMcpSuiteForChat();
        return activePrompt().finish(withToolInstructions(system), promptRisk(true, enabledMcp));
    }

    private String withToolInstructions(String system) {
        boolean mcpSuite = enabledMcp != null && enabledMcp == McpSettings.selected && !enabledMcp.bindings.isEmpty();
        String block = (system.isEmpty() ? "" : system + "\n");
        if (mcpSuite) {
            try { block += McpSettings.prompt(ManagedProviders.attach(this, chatId, enabledMcp)); }
            catch (Exception unavailable) { block += McpSettings.prompt(enabledMcp); }
        }
        block += agentToolsBlock(mcpSuite);
        return block;
    }

    /** Load all MCP server tools for new chats (default allow; user blocks in Settings). */
    private void ensureMcpSuiteForChat() {
        if (canvasMode || !"github".equals(BuildConfig.FLAVOR)) return;
        if (McpSettings.selected != null && !McpSettings.selected.bindings.isEmpty()) return;
        try {
            new McpSettings(this).refreshSuiteBlocking();
        } catch (Exception ignored) {}
    }

    /** Timers, connectors, and phone-access lines ({@link PhoneControl#toolLines}) — same compact block everywhere. */
    private String agentToolsBlock(boolean mcpLabTools) {
        ModelSpec spec = ModelSpec.current(this);
        String phone = PhoneControl.ready(this) && spec.worksPhone() ? PhoneControl.toolLines() : "";
        java.util.Date now = new java.util.Date();
        boolean web = WebSearch.key(this) != null;
        boolean gmail = GmailTools.usable(this);
        boolean cal = CalendarTools.usable(this);
        boolean drive = DriveTools.usable(this);
        boolean outlook = OutlookTools.usable(this);
        boolean slack = roomSlug == null && SlackConnection.usable(this);
        if (mcpLabTools) {
            return AgentTools.systemBlockOpenMcp(now, web, phone, gmail, cal, drive, outlook, slack);
        }
        return AgentTools.systemBlock(now, web, phone, gmail, cal, drive, outlook, slack);
    }

    /** A turn whose answer is words for the chat: no page, no drawing, and no code asked for. */
    private boolean wordsTurn(boolean tools) {
        return !coderMode() && (tools || appRanTool) && sketchWhat == null && !BridgesCore.asksForCode(turnPrompt);
    }

    /** What the app's own search found, as the line above the answer. */
    private void showAppSearch(AssistantBubble bubble, String shown) {
        bubble.spinner.setVisibility(View.GONE);
        bubble.body.setText(styled(this, shown));
        try {
            bubbles.put(new JSONObject().put("role", "assistant").put("text", shown));
        } catch (JSONException ignored) {
        }
    }

    /** The words of this turn's "search Gmail for ..." when the app runs the search itself. */
    private String gmailWords;

    private JSONObject historyAssistant(String reply, boolean thinking, boolean keep) throws JSONException {
        JSONObject message = new JSONObject().put("role", "assistant");
        String reasoning = thinking ? Thoughts.reasoning(reply) : "";
        message.put("content", thinking ? Thoughts.answerContent(reply) : reply);
        if (keep && !reasoning.isEmpty()) message.put("reasoning_content", reasoning);
        return message;
    }

    /**
     * One model pass. MCP results keep discovery and dispatch enabled for the next pass.
     * McpToolChain bounds calls per question independently of the built-in lookup nudges.
     */
    private void generate(final AssistantBubble reply, final int depth, final boolean tools) {
        if (depth == 0) { retryWithoutThinking = false; recoveryInstruction = null; toolProgress = null; }
        // The session holds the prompt and the reply together (EngineSetup.promptBudget): a long chat is sent as its
        // newest turns that fit, and the whole chat stays saved and on screen.
        int replyTokens = canvasMode ? EngineSetup.canvasReplyLimit(this) : EngineSetup.replyLimit(this, CHAT_REPLY_TOKENS);
        JSONArray withNotes = history;
        JSONObject asked = turnNotesAt >= 0 ? history.optJSONObject(turnNotesAt) : null;
        if (asked != null && (!turnNotes.isEmpty() || !turnHint.isEmpty())) {
            // The notes and the hint stay in the chat as they were sent: the engine reuses what it read only while each
            // run starts with exactly the last one, and a request sent with its notes and kept without them made it read
            // the whole chat again on the next turn (Fold8: 830 tokens, 22 s, 21 Dec 2026). The bubbles keep the
            // question alone. Sent once, so a run after a tool call does not add them twice.
            try {
                history.put(turnNotesAt, new JSONObject().put("role", asked.optString("role"))
                        .put("content", turnNotes + asked.optString("content") + turnHint));
                turnNotes = "";
                turnHint = "";
            } catch (JSONException ignored) {
            }
        }
        // A chat begun with Canvas on keeps the page rules as its system message. A turn that is not a page (Canvas
        // turned off since, or a Gmail/Calendar/Slack request) sends the tools instead, and the pages written before
        // go as one short line each: with them in its memory the model wrote pages again (a tester's Fold8 chat, 21 Dec
        // 2026: the page rules and four HTML replies, so Gmail, calendar and Slack all came back as HTML).
        JSONObject sys = withNotes.optJSONObject(0);
        // Also a chat begun in words with Canvas turned on later (codexmb's harness): its pages and their page
        // instructions come out too, and its own system message stays.
        boolean pageRulesFirst = sys != null && sys.optString("content").startsWith(CANVAS_SYSTEM);
        if (!turnHtmlCanvas && sketchWhat == null && sys != null && (pageRulesFirst || hasPageTurn(withNotes))) {
            try {
                JSONArray swapped = new JSONArray();
                swapped.put(pageRulesFirst ? new JSONObject().put("role", "system").put("content", toolsSystem()) : sys);
                withNotes = BridgesCore.withoutPages(withNotes, swapped, CANVAS_TURN,
                        t -> BridgesCore.isPage(t) || BridgesCore.isPageNote(t));
                android.util.Log.i("TensorFold", pageRulesFirst
                        ? "a Canvas chat, not a page this turn: the tools are sent instead of the page rules"
                        : "a chat with pages, not a page this turn: the pages are left out");
            } catch (JSONException ignored) {
            }
        }
        if (tools && !canvasMode && project != null && depth == 0) {
            ensureMcpSuiteForChat();
            enabledMcp = McpSettings.selected;
            mcpHistory = history;
        }
        turnSuite = null;
        final int promptBudget = chatPromptBudget(replyTokens);
        final boolean mcpTurn = tools && !canvasMode && enabledMcp != null
                && enabledMcp == McpSettings.selected && !enabledMcp.bindings.isEmpty()
                && mcpHistory == history;
        McpSettings.PromptPlan mcpPlan = null;
        int messageBudget = promptBudget;
        if (mcpTurn) {
            try {
                turnSuite = projectSuite(enabledMcp);
                if (project != null && coding != null && turnSuite != enabledMcp) withNotes = project.forRequest(withNotes);
                // Activate discovered schemas into lab_tools even on Qwen4. Skipping that
                // (stablePrefix) kept only discovery tools in the template, so the model
                // re-called search_tools and never reached action tools (#25/#22).
                mcpPlan = McpSettings.planLabTools(turnSuite, promptBudget, withNotes);
            } catch (Exception planFailed) {
                android.util.Log.w("TensorFold", "mcp prompt plan failed", planFailed);
            }
            if (mcpPlan == null) {
                reply.spinner.setVisibility(View.GONE);
                reply.body.setTextColor(DOT_ERROR);
                reply.body.setTypeface(null, Typeface.NORMAL);
                reply.body.setText("Could not prepare the MCP tools for this chat.");
                setStatus("MCP tool setup failed", DOT_ERROR, false);
                getPreferences(0).edit().putBoolean("turn_active", false).apply();
                updateActionButton();
                updateVoiceButton(voice.active());
                updateNewChatButton();
                return;
            }
            messageBudget = promptBudget - mcpPlan.tokenReserve;
            if (messageBudget < 128) messageBudget = 128;
        }
        // Reserve the correction before dropping old turns. Keep it out of saved history.
        if (recoveryInstruction != null) {
            try {
                JSONArray corrected = new JSONArray();
                for (int i = 0; i < withNotes.length(); i++) corrected.put(withNotes.get(i));
                withNotes = corrected.put(ChatContext.continuation(recoveryInstruction));
                recoveryInstruction = null;
            } catch (JSONException invalid) {
                throw new IllegalStateException("Invalid recovery request", invalid);
            }
        }
        keptFrom = ChatContext.keepFrom(withNotes, messageBudget, keptFrom);
        JSONArray sent = ChatContext.from(withNotes, keptFrom);
        if (sent.length() < withNotes.length() && !contextTrimNoted) {
            contextTrimNoted = true;
            Toast.makeText(this, "This chat is longer than the model's memory: it now remembers only the newest part. "
                    + "Start a new chat for a fresh topic.", Toast.LENGTH_LONG).show();
        }
        final boolean mcpActive = mcpTurn && sent.length() > 0;
        final String effort = turnEffort;
        try {
            sent = ChatContext.request(sent, mcpPlan == null ? null : mcpPlan.labTools, effort);
            if (retryWithoutThinking) sent = ChatContext.withThinking(sent, false);
            if (ModelSpec.current(this).isQwen4()) sent = ChatContext.withBudget(sent, promptBudget);
            lastRequestContext = new JSONArray(sent.toString());
            lastRequestBudget = promptBudget;
            lastRequestReplyLimit = replyTokens;
            lastRequestModel = ModelSpec.current(this).label;
            lastRequestModelId = ModelSpec.current(this).id;
        } catch (JSONException invalid) {
            throw new IllegalStateException("Invalid chat request", invalid);
        }
        final String formatted = sent.toString();
        final String modelIdForCache = lastRequestModelId;
        final String cacheChat = chatId;
        final ChatCheckpoint pending = pendingCheckpoint;
        pendingCheckpoint = null;
        lastCheckpoint = null;
        final String originalQuestion = turnPrompt;
        boolean liveEnabled = project == null && plainFirstTurn && !canvasMode && turnNotes.isEmpty()
                && ModelSpec.current(this).isQwen4() && getPreferences(0).getBoolean(CalloTurn.PREF,true);
        boolean quick = liveEnabled && depth == 0 && turnHistoryMark == 0
                && !mcpActive && enabledMcp == null && originalQuestion != null
                && sent.length()>0 && sent.optJSONObject(sent.length()-1)!=null
                && sent.optJSONObject(sent.length()-1).optString("content").equals(originalQuestion);
        // A completed MCP call can satisfy a narrow read-only extraction request.
        // Keep the full original result in history for every later turn.
        JSONObject latestMessage=sent.optJSONObject(sent.length()-1);
        String extracted=liveEnabled && depth==1 && enabledMcp!=null && enabledMcp==McpSettings.selected
                && mcpHistory==history && mcpActive && latestMessage!=null && "tool".equals(latestMessage.optString("role"))
                ? LiveAnswer.afterTool(originalQuestion,latestMessage.optString("content")):"";
        boolean pasted=liveEnabled && depth==0 && originalQuestion!=null && originalQuestion.contains("\n")
                && latestMessage!=null && originalQuestion.equals(latestMessage.optString("content"));
        int candidate=quick || pasted?LiveAnswer.policy(originalQuestion):CalloTurn.MAIN;
        final int quickPolicy=!extracted.isEmpty()?LiveAnswer.RESULT:
                quick || candidate==LiveAnswer.LOCAL || candidate==LiveAnswer.PATCH?candidate:CalloTurn.MAIN;
        final boolean literal=quickPolicy==LiveAnswer.LOCAL || quickPolicy==LiveAnswer.RESULT;

        // Where the time goes before the first word (21 Dec 2026: the Fold8 took 30 s where the Duo took 3).
        // The engine reuses what it read last run only up to the first message that differs, so the log names that
        // message and the size of what is read again. Counts only, never the words.
        int same = 0;
        while (same < sent.length() && same < lastSentMessages.size()
                && sent.optJSONObject(same).toString().equals(lastSentMessages.get(same))) same++;
        int totalTok = 0, againTok = 0;
        for (int i = 0; i < sent.length(); i++) {
            int t = ChatContext.tokens(sent.optJSONObject(i).optString("content"));
            totalTok += t;
            if (i >= same) againTok += t;
        }
        android.util.Log.i("TensorFold", "prompt: " + sent.length() + " messages, about " + totalTok + " tok; same as the last run for "
                + same + " messages, about " + againTok + " tok read again");
        lastSentMessages.clear();
        for (int i = 0; i < sent.length(); i++) lastSentMessages.add(sent.optJSONObject(i).toString());
        final StringBuilder answer = new StringBuilder();
        final int[] count = {0};
        final boolean[] success = {false};
        final boolean[] loopCut = {false};
        final boolean[] thoughtCapCut = {false};
        final int[] nextThoughtCheck = {512};

        busy = true;
        stoppedByUser = false;
        genStartNano = System.nanoTime();
        firstTokenNano = 0;

        voice.generationStarted();
        stageGenerating = canvasMode && !sketchCanvas && sketchWhat == null && !turnService;   // a drawing is watched as it comes, not behind the stage
        stageText = "";
        if (stageGenerating) updateStage();
        updateFriendlyStats();
        updateActionButton();
        updateVoiceButton(false);
        updateNewChatButton();

        final int turn = epoch;
        final CalloTurn.Signal signal=new CalloTurn.Signal();
        chatSignal=signal;
        setStatus(!diagnosticsOn() ? "Thinking…" : modelLoadedOnce ? "Thinking on device…" : "Loading model & prefill…", MAGENTA, true);
        uiHandler.removeCallbacks(elapsedTicker);
        uiHandler.postDelayed(elapsedTicker, 300);

        final String modelPath = ModelSpec.current(this).path(this);
        // Qwen4 coder mode deliberately shows its reasoning, but it must still be split from assistant content
        // before history is sent back. Otherwise the visible <think> trace becomes ordinary assistant prose.
        final boolean coder = coderMode() || !"Off".equals(effort);
        final boolean qwenFrames = ModelSpec.current(this).isQwen4();
        final boolean mayThink = !qwenFrames || coder;

        worker.execute(() -> {
            EngineBridge.bind(signal);
            try {
                if(signal.is_set())return;
                if (!literal && depth == 0) {
                    Boolean gpuOk = gpuSelfCheck(modelPath);
                    if (gpuOk == null) {
                        android.util.Log.i("TensorFold", "turn ended in the GPU self-check (stopped)");
                        // Stop during the check: the screen leaves its busy state, as after any stopped turn
                        // (Fold8, 21 Dec 2026: "stop button does not work").
                        onUi(() -> {
                            busy = false;
                            reply.spinner.setVisibility(View.GONE);
                            if (reply.body.getText().length() == 0) reply.body.setText("⏹ Stopped");
                            getPreferences(0).edit().putBoolean("turn_active", false).apply();
                            setStatus("Stopped", DOT_READY, false);
                            updateActionButton();
                            updateVoiceButton(voice.active());
                            updateNewChatButton();
                        });
                        return;
                    }
                    if (!gpuOk) {
                        onUi(() -> showGpuUnsupported(reply));
                        return;
                    }
                }
                // The first load of this process also starts the engine on the GPU: marked like the self-check.
                final boolean firstLoad = !literal && !modelLoadedOnce;
                if (firstLoad) markEngineStart("model load and first reply");
                try {
                EngineBridge.Stream showAnswer = delta -> onUi(() -> {
                    if (epoch != turn || signal.is_set() || loopCut[0]) return;
                    if (firstTokenNano == 0) {
                        firstTokenNano = System.nanoTime();
                        android.util.Log.i("TensorFold", String.format(java.util.Locale.ROOT, "first word after %.1f s",
                                (firstTokenNano - genStartNano) / 1e9));
                        if (!literal) modelLoadedOnce = true;
                        uiHandler.removeCallbacks(elapsedTicker);
                        reply.body.setTextColor(TEXT_SOFT);
                        reply.body.setTypeface(null, Typeface.NORMAL);
                    }
                    count[0]++;
                    String text = new String(delta, StandardCharsets.UTF_8);
                    answer.setLength(0);
                    answer.append(text);
                    // The same lines over and over until the reply limit (Qwen4 on the Duo, 20 Dec 2026, 500 tokens
                    // read aloud): stopped, and one copy kept.
                    int repeatAt = (tools || coder) && sketchWhat == null ? reply.options.repeatedSuffix(text) : -1;
                    if (repeatAt >= 0) {
                        loopCut[0] = true;
                        int repeated = text.codePointCount(repeatAt, text.length());
                        int unit = reply.options.guard == ChatOptions.Guard.STRICT ? 2 : 3;
                        reply.loopStats = "Thought loop stopped · " + repeated + " repeated characters · "
                                + count[0] + " generated tokens · " + unit + " matching copies";
                        reply.loopExcerpt = text.substring(repeatAt);
                        reply.stoppedThought = Thoughts.reasoning(text);
                        answer.setLength(repeatAt);
                        android.util.Log.i("TensorFold", "the reply repeats itself: stopped at " + count[0] + " tokens");
                        EngineBridge.stop();
                    }
                    if (turnHtmlCanvas && !loopCut[0] && CanvasCore.pageLoops(text)) {
                        loopCut[0] = true;
                        android.util.Log.i("TensorFold", "the page repeats itself: stopped at " + count[0] + " tokens");
                        EngineBridge.stop();
                    }
                    // Thoughts written in front of the answer ("The user just said hello...") are neither shown nor
                    // spoken (a tester on the S26, 19 Dec 2026).
                    Thoughts.Frame frame = coder || qwenFrames ? new Thoughts.Frame(text, false) : null;
                    if ((coder || qwenFrames) && (frame.thinking || reply.thought != null || !frame.thought.isEmpty())) {
                        if (!loopCut[0] && frame.thinking && frame.thought.length() >= nextThoughtCheck[0]) {
                            nextThoughtCheck[0] = frame.thought.length() + 512;
                            int thoughtTokens = text.startsWith("<think>") ? count[0] : ChatContext.tokens(frame.thought);
                            if (thoughtTokens >= reply.options.thinkingLimit) {
                                loopCut[0] = true;
                                thoughtCapCut[0] = true;
                                reply.loopStats = "Thinking safety limit reached · about " + thoughtTokens
                                        + " thought tokens";
                                reply.stoppedThought = frame.thought;
                                reply.loopExcerpt = null;
                                android.util.Log.w("TensorFold", "thinking safety limit reached at about "
                                        + thoughtTokens + " estimated thought tokens");
                                EngineBridge.stop();
                            }
                        }
                        showThought(reply, frame.thought, frame.thinking);
                        if (!frame.answer.isEmpty()) reply.body.setVisibility(View.VISIBLE);
                    }
                    String seen = coder ? frame.answer : mayThink ? Thoughts.answer(text, false) : text;
                    String shown = coder ? seen
                            : (tools || mcpActive) ? Musing.strip(AgentTools.visible(seen)) : seen;
                    // The model answered with strokes anyway: it is a drawing, drawn on the Canvas, never read out.
                    if (sketchWhat == null && !turnPhone && !coder && Sketch.looksLikeDrawing(text)) {
                        sketchWhat = turnSketchBefore != null ? turnSketchBefore : "the drawing";
                        if (!canvasMode) {
                            toggleCanvasMode();
                            sketchCanvas = true;
                        }
                    }
                    if (sketchWhat != null) {
                        java.util.List<int[]> raw = Sketch.parse(text), strokes = Sketch.tidy(raw);
                        if (strokes.size() > sketchShown) {
                            // The page is loaded once; later strokes are added to it, so the one being drawn is not
                            // cut off and the Canvas does not flash (antigravity's review, 19 Dec 2026).
                            if (sketchShown == 0) loadCanvasHtml(Sketch.page(strokes, 0));
                            else canvasWebView.evaluateJavascript(Sketch.addJs(strokes), null);
                            sketchShown = strokes.size();
                        }
                        // A model in a loop (the same line again and again, or a line that never ends) is stopped;
                        // the drawing so far is kept and shown as done.
                        // Or the drawing is whole (its list closed): what a model writes after it is chatter.
                        if (!sketchLoopStopped && (Sketch.looping(text, raw) || Sketch.noStrokes(count[0], strokes)
                                || (!strokes.isEmpty() && Sketch.finished(text)))) {
                            sketchLoopStopped = true;
                            android.util.Log.i("TensorFold", "sketch: stopped a loop at " + strokes.size() + " strokes");
                            EngineBridge.stop();
                        }
                        shown = Sketch.progress(sketchWhat, strokes.size());
                        reply.body.setText(shown);
                    } else if (shown.isEmpty()) {
                        if (coder && frame.thinking) reply.body.setVisibility(View.GONE);
                        else reply.body.setText(tools ? "…" : "");
                    }
                    else if (wordsTurn(tools)) {
                        // A chat answer is words: markup and code the user did not ask for are never on screen, also
                        // while the reply comes in (Fold8, 21 Dec 2026: Gmail, calendar and Slack showed HTML).
                        String words = SpeechText.withoutCode(shown);
                        if (words.trim().isEmpty()) reply.body.setText("…");
                        else paceText(reply, words);
                    } else {
                        // A page is told by how far it is, not by its code (23 Dec 2026).
                        String built = turnHtmlCanvas ? CanvasCore.pageShown(shown, CanvasCore.WRITING) : null;
                        paceText(reply, built == null ? shown : built.isEmpty() ? "…" : built);
                    }
                    if (stageGenerating) {
                        stageText = shown;
                        updateStage();
                    }
                    String told = shown;
                    if (mayThink && !coder) {
                        told = Thoughts.flow(text, false);
                        if (tools) told = Musing.strip(AgentTools.visible(told));
                    }
                    voice.generationText(sketchWhat != null ? "" : SpeechText.withoutCode(told));

                    double secs = (System.nanoTime() - firstTokenNano) / 1e9;
                    double tps = secs > 0.05 ? Math.max(0, count[0] - 1) / secs : 0;
                    setStatus(!diagnosticsOn() ? "Writing…" : String.format("Generating · %d tok · %.1f tok/s", count[0], tps), MAGENTA, true);
                    scrollToBottom();
                });
                Runnable setup = () -> applyEngineEnv(fastModeOn());
                if (quickPolicy == CalloTurn.MAIN) {
                    CalloTurn.Agent lease=null;
                    if(ModelSpec.current(this).isQwen4() && getPreferences(0).getBoolean(CalloTurn.PREF,true)){
                        try{lease=new CalloTurn.Agent(this,formatted);}
                        catch(RuntimeException | LinkageError unavailable){android.util.Log.w("LocalFrontier","Using engine lock only");}
                    }
                    try(CalloTurn.Agent held=lease){
                        if (!stoppedByUser && !destroyed && epoch == turn) {
                            String version = ChatArchive.modelRevision(this, modelIdForCache);
                            File restore = pending != null && pending.owns(pending, cacheChat, modelIdForCache, version)
                                    ? pending.restore : null;
                            ChatCheckpoint checkpoint = new ChatCheckpoint(cacheChat, modelIdForCache, version, restore);
                            EngineBridge.generate(modelPath, formatted, setup, showAnswer, checkpoint);
                            onUi(() -> {
                                if (epoch == turn && !stoppedByUser) lastCheckpoint = checkpoint;
                            });
                        }
                    }
                } else {
                    CalloTurn session = new CalloTurn(this, replyTokens,
                            (request,capture) -> EngineBridge.generate(modelPath,request,setup,capture),
                            () -> signal.is_set() || stoppedByUser || destroyed || epoch != turn);
                    session.allowInterrupt=ModelSpec.current(this)==ModelSpec.QWEN4 && fastModeOn();
                    try {
                        session.adaptive=getPreferences(0).getBoolean(CalloTurn.REASON,true);
                        session.execute(quickPolicy==LiveAnswer.RESULT?extracted:originalQuestion, formatted, quickPolicy, showAnswer, false);
                        if (session.path.equals("error_main")) onUi(() -> {
                            if (epoch==turn) Toast.makeText(this,"Callo unavailable. Used regular chat.",Toast.LENGTH_SHORT).show();
                        });
                    } catch (java.util.concurrent.CancellationException cancelled) {
                        return;
                    }
                }
                } finally {
                    if (firstLoad) clearEngineStart();
                }

                onUi(() -> {
                    if(signal.is_set())return;
                    success[0] = true;
                    double secs = firstTokenNano == 0 ? 0 : (System.nanoTime() - firstTokenNano) / 1e9;
                    double tps = secs > 0 ? Math.max(0, count[0] - 1) / secs : 0;
                    // The plain-words line uses this same measurement, and none when fewer than two tokens came.
                    lastDecodeTokPerSec = count[0] >= 2 ? tps : 0;
                    android.util.Log.i("TensorFold", String.format(java.util.Locale.ROOT, "reply: %d tokens at %.1f tok/s",
                            count[0], tps));
                    setStatus(!diagnosticsOn() ? "Ready" : String.format("%d tokens · %.2f tok/s decode · PSS %d MB",
                            count[0], tps, Debug.getPss() / 1024), DOT_READY, false);
                });
            } catch (Throwable e) {
                if(signal.is_set())return;
                android.util.Log.e("TensorFold", "generation failed", e);
                onUi(() -> {
                    if(signal.is_set())return;
                    settleText();
                    String detail = e.getMessage();
                    String shown = detail == null ? e.toString() : detail;
                    reply.body.setTextColor(DOT_ERROR);
                    reply.body.setTypeface(null, Typeface.NORMAL);
                    reply.body.setText(shown);
                    setStatus(shown, DOT_ERROR, false);
                });
            } finally {
                EngineBridge.bind(null);
                onUi(() -> {
                    if(chatSignal==signal)chatSignal=null;
                    uiHandler.removeCallbacks(elapsedTicker);
                    reply.spinner.setVisibility(View.GONE);
                    pacedDone = true;

                    if (coder) {
                        showThought(reply, loopCut[0] ? reply.stoppedThought : Thoughts.reasoning(answer.toString()), false);
                        reply.body.setVisibility(View.VISIBLE);
                    }
                    String spoken = (coder || qwenFrames) ? Thoughts.answerContent(answer.toString())
                            : mayThink ? Thoughts.flow(answer.toString(), true) : answer.toString();
                    boolean followUp = false;
                    boolean retryInSameBubble = false;
                    final java.util.List<AgentTools.Call> webCalls = new java.util.ArrayList<>();
                    final java.util.List<AgentTools.Call> phoneCalls = new java.util.ArrayList<>();
                    final String webKey = WebSearch.key(this);
                    if(signal.is_set()){
                        success[0]=false;
                        settleText();
                        reply.body.setText(spoken.isEmpty() ? "Stopped" : spoken + "\n\nStopped");
                        if(depth==0 && epoch==turn){
                            truncate(history,turnHistoryMark);
                            truncate(bubbles,turnBubbleMark);
                            if(input.length()==0 && turnPrompt!=null)input.setText(turnPrompt);
                        }
                        setStatus("Stopped",DOT_READY,false);
                    } else if (success[0]) {
                        String fullReply = answer.toString();
                        if (coder) {
                            boolean onlyThought = spoken.trim().isEmpty() && !Thoughts.reasoning(fullReply).trim().isEmpty();
                            android.util.Log.i("TensorFold", "closingThought=" + fullReply.contains("</think>")
                                    + " end=" + (loopCut[0] ? "loop guard" : "generation returned")
                                    + " reasoningOnly=" + onlyThought);
                            if (onlyThought && !loopCut[0] && !stoppedByUser && !retryWithoutThinking
                                    && epoch == turn) {
                                settleText();
                                reply.body.setText("No answer after thinking. Retrying without thinking…");
                                retryWithoutThinking = true;
                                busy = false;
                                generate(addAssistantBubble(), depth + 1, tools);
                                return;
                            }
                        }
                        // The chat keeps the reply as the model wrote it; the screen gets it without the thinking.
                        final String seen = (coder || qwenFrames) ? Thoughts.answerContent(fullReply)
                                : mayThink ? Thoughts.answer(fullReply, true) : fullReply;
                        AgentTools.Parsed parsed = (tools || mcpActive) && !stoppedByUser && !loopCut[0]
                                ? AgentTools.parse(fullReply.contains("<think>") ? Thoughts.answerContent(fullReply) : seen) : null;
                        boolean remoteCall = mcpActive && parsed != null && parsed.calls.stream()
                                .anyMatch(call -> McpSettings.matchesToolCall(turnSuite, call.name));
                        String display = coder ? seen
                                : tools ? Musing.orWhole(AgentTools.visible(seen)) : seen;
                        // What the voice has already begun to read, the thinking included.
                        final String told = mayThink && tools ? AgentTools.visible(spoken) : null;
                        if (loopCut[0] && !turnHtmlCanvas) {
                            String stopped = thoughtCapCut[0] ? "Stopped thinking at its safety limit."
                                    : "Stopped repeated output.";
                            display = display.trim().isEmpty() ? stopped + " No answer was produced yet."
                                    : display + "\n\n" + stopped;
                        }
                        else if (coder && display.trim().isEmpty()) display = "The model ended without an answer.";
                        else if (display.isEmpty() && tools) display = "…";
                        JSONObject assistantMessage = null;
                        try {
                            if (parsed != null && !parsed.calls.isEmpty() && remoteCall) {
                                handleMcp(reply, turn, depth, parsed, fullReply);
                                return;
                            }
                            if (parsed != null && !parsed.calls.isEmpty()) {
                                // Names only, never what they were called with.
                                StringBuilder names = new StringBuilder();
                                for (AgentTools.Call c : parsed.calls) names.append(names.length() > 0 ? ", " : "").append(c.name);
                                android.util.Log.i("TensorFold", "tool calls at depth " + depth + ": " + names);
                                // The reply goes into the chat as the model wrote it, tool call markup and all (the
                                // chat template writes past tool calls the same way). Its prompt plus this reply is what
                                // the engine has read, and it reuses that next run only if the chat starts with exactly
                                // those tokens; a call rebuilt from its parts did not match (Fold8, 21 Dec 2026).
                                assistantMessage = historyAssistant(fullReply, coder || qwenFrames,
                                        reply.options.thinkingDisplay != ChatOptions.ThinkingDisplay.HIDDEN);
                                history.put(assistantMessage);
                                StringBuilder lines = new StringBuilder(parsed.text);
                                StringBuilder said = new StringBuilder(told == null ? parsed.text : told);
                                boolean repeated = false, ranHere = false;
                                for (AgentTools.Call c : parsed.calls) {
                                    String key = c.name + "|" + new java.util.TreeMap<>(c.args);
                                    if (depth > 0 && chainCalls.contains(key)) {
                                        repeated = true;
                                        continue;
                                    }
                                    chainCalls.add(key);
                                    if (c.name.equals("slack_send")) {
                                        // Never sent here: a card shows the message, Slack gets it only on Send.
                                        ranHere = true;
                                        AgentTools.Call send = c;
                                        String named = BridgesCore.slackChannelNamed(turnPrompt);
                                        if (named != null && !named.equals(SlackCore.channel(c.args.get("channel")))) {
                                            java.util.Map<String, String> a = new java.util.HashMap<>(c.args);
                                            a.put("channel", named);
                                            send = new AgentTools.Call("slack_send", a);
                                            android.util.Log.i("TensorFold", "slack_send: the model picked another channel than the one the user named: the user's is used");
                                        }
                                        AgentTools.Result r = roomSlug == null && SlackConnection.usable(this) ? slackSend(send)
                                                : AgentTools.Result.refused("Slack needs a private chat, Premium and a connection.");
                                        history.put(new JSONObject().put("role", "tool").put("content", r.forModel));
                                        lines.append(lines.length() > 0 ? "\n" : "").append(r.shown);
                                        continue;
                                    }
                                    // Web search goes over the network: it runs on its own thread, below.
                                    if (((c.name.equals("web_search") || c.name.equals("market_quote")) && webKey != null
                                            || c.name.equals("where_am_i") || GmailCore.handles(c.name) && GmailTools.usable(this)
                                            || CalendarCore.handles(c.name) && CalendarTools.usable(this)
                                            || DriveCore.handles(c.name) && DriveTools.usable(this)
                                            || OutlookCore.handles(c.name) && OutlookTools.usable(this)
                                            || SlackCore.handles(c.name) && roomSlug == null && SlackConnection.usable(this)) && depth < 2) {
                                        webCalls.add(c);
                                        continue;
                                    }
                                    // Phone control (control edition): each call is one step in other apps, run on
                                    // its own thread below; the stub in the other builds handles nothing.
                                    if (PhoneControl.handles(c.name)) {
                                        phoneCalls.add(c);
                                        continue;
                                    }
                                    ranHere = true;
                                    AgentTools.Result r = AgentTools.run(this, c);
                                    history.put(new JSONObject().put("role", "tool").put("content", r.forModel));
                                    lines.append(lines.length() > 0 ? "\n" : "").append(r.shown);
                                    if (!r.answer) said.append(said.length() > 0 ? ". " : "").append(r.shown.replaceFirst("^\\S+\\s", ""));
                                    followUp |= r.answer;
                                }
                                if (repeated && !ranHere && webCalls.isEmpty() && phoneCalls.isEmpty()) {
                                    // The same call again after its result (Qwen4 on the Duo, 20 Dec 2026): a second
                                    // result can fill the context. Ask for the answer instead.
                                    android.util.Log.i("TensorFold", "tool call repeated after its result: told the model to answer");
                                    history.put(ChatContext.continuation(AgentTools.ANSWER_NOW));
                                    followUp = true;
                                }
                                followUp &= depth < 2;
                                display = lines.toString();
                                settleText();
                                reply.body.setText(styled(this, display));
                                spoken = said.toString();
                            } else {
                                assistantMessage = historyAssistant(fullReply, coder || qwenFrames,
                                        reply.options.thinkingDisplay != ChatOptions.ThinkingDisplay.HIDDEN);
                                history.put(assistantMessage);
                                if (tools) spoken = Musing.strip(told != null ? told : parsed == null ? AgentTools.visible(fullReply) : parsed.text, true);
                                if (parsed != null && depth < 2 && askedTool != null && chainCalls.isEmpty()) {
                                    android.util.Log.i("TensorFold", "reply without the " + askedTool + " call: " + BridgesCore.markupShape(fullReply));
                                    java.util.Map<String, String> direct = depth == 0 && "add_event".equals(askedTool) ? chatEventArgs() : null;
                                    String[] slackDirect = depth == 0 && direct == null && "slack_send".equals(askedTool)
                                            ? BridgesCore.slackArgs(turnPrompt) : null;
                                    if (slackDirect != null) {
                                        // The user's words name the channel and the message: the app puts them on the
                                        // Send card itself. Nothing goes to Slack until the user taps Send.
                                        android.util.Log.i("TensorFold", "the request needs slack_send, the reply had none and the words name it: the app made the card");
                                        java.util.Map<String, String> a = new java.util.HashMap<>();
                                        a.put("channel", slackDirect[0]);
                                        a.put("text", slackDirect[1]);
                                        AgentTools.Result r = slackSend(new AgentTools.Call("slack_send", a));
                                        display = r.shown;
                                        spoken = "The message is on a card. Say send, or tap Send.";
                                        settleText();
                                        reply.body.setText(styled(this, display));
                                    } else if (direct != null) {
                                        // The chat already names the event (the flight Gmail found): the app opens it in
                                        // the calendar now instead of asking the model again (Fold8, 21 Dec 2026: the model
                                        // wrote a web page twice instead of the call). The user saves it in Calendar.
                                        android.util.Log.i("TensorFold", "the request needs add_event, the reply had none and the chat names the event: the app made it");
                                        AgentTools.Result r = AgentTools.run(this, new AgentTools.Call("add_event", direct));
                                        display = r.shown;
                                        spoken = AgentTools.eventSpoken(r);
                                        settleText();
                                        reply.body.setText(styled(this, display));
                                    } else if (depth == 0) {
                                        android.util.Log.i("TensorFold", "the request needs a tool and the reply had none: told the model to call it");
                                        history.put(ChatContext.continuation(BridgesCore.serviceNudge(askedTool)));
                                        followUp = true;
                                        // That reply is not the answer (the model is told it was not shown): it leaves
                                        // the screen and is not read out. It was a web page on the Fold8, 21 Dec 2026.
                                        display = BridgesCore.workingLine(askedTool);
                                        spoken = "";
                                        settleText();
                                        reply.body.setText(styled(this, display));
                                    } else {
                                        // A calendar request the model would not write as a call: the app opens the
                                        // event from the chat's last answer that names a day and a time.
                                        java.util.Map<String, String> args = "add_event".equals(askedTool) ? chatEventArgs() : null;
                                        String line;
                                        if (args != null) {
                                            android.util.Log.i("TensorFold", "the request needs add_event and the model wrote none twice: the app made the event from the chat");
                                            AgentTools.Result r = AgentTools.run(this, new AgentTools.Call("add_event", args));
                                            line = r.shown;
                                            spoken = AgentTools.eventSpoken(r);
                                        } else {
                                            android.util.Log.i("TensorFold", "the request needs a tool and the second reply had none: said so");
                                            line = "⚠️ I could not do that this time. Please ask again.";
                                            spoken = "I could not do that this time. Please ask again.";
                                        }
                                        String words = BridgesCore.plainReply(parsed.text);
                                        display = (words.isEmpty() ? "" : words + "\n") + line;
                                        settleText();
                                        reply.body.setText(styled(this, display));
                                    }
                                } else if (parsed != null && depth < 2 && !appRanTool && AgentTools.claimsAction(parsed.text)) {
                                    // Said it did something, ran nothing: ask once more, out of the user's sight.
                                    history.put(ChatContext.continuation(AgentTools.NUDGE));
                                    display = BridgesCore.plainReply(parsed.text) + "\n⚠️ Not done yet: no tool ran. Asking the model to make the call…";
                                    settleText();
                                    reply.body.setText(styled(this, display));
                                    followUp = true;
                                } else if (parsed != null && depth < 2 && !appRanTool && chainCalls.isEmpty() && AgentTools.claimsLookup(parsed.text)
                                        && (GmailTools.usable(this) || CalendarTools.usable(this) || DriveTools.usable(this)
                                            || roomSlug == null && SlackConnection.usable(this))) {
                                    // It said what a search gave, and no search ran since the user's message.
                                    android.util.Log.i("TensorFold", "reply claimed a search result with no tool call: told the model to search");
                                    history.put(ChatContext.continuation(AgentTools.LOOKUP_NUDGE));
                                    display = BridgesCore.plainReply(parsed.text) + "\n⚠️ No search ran for that answer. Searching now…";
                                    settleText();
                                    reply.body.setText(styled(this, display));
                                    followUp = true;
                                }
                            }
                        } catch (JSONException e) {
                            history = new JSONArray();
                            keptFrom = 0;
                            followUp = false;
                            setStatus("Reply could not be saved", DOT_ERROR, false);
                        }
                        boolean page = false;
                        if (sketchWhat != null) {
                            java.util.List<int[]> strokes = Sketch.tidy(Sketch.parse(fullReply));
                            if (!strokes.isEmpty()) {
                                final int n = strokes.size();
                                if (sketchShown == 0) loadCanvasHtml(Sketch.page(strokes, 0));
                                else canvasWebView.evaluateJavascript(Sketch.addJs(strokes), v -> {
                                    // The page was still loading: it is shown whole instead.
                                    if (v == null || v.equals("null")) loadCanvasHtml(Sketch.page(strokes, n));
                                });
                                // Saved with the chat: the whole drawing, without the pen.
                                lastCanvasHtml = Sketch.page(strokes, n);
                            }
                            // Kept also when nothing could be drawn: "add whiskers" or "try again" then draws it anew.
                            lastSketch = sketchWhat;
                            turnDrawRaw = fullReply;
                            if (!strokes.isEmpty()) { lastDrawRaw = fullReply; drewThisTurn = true; }
                            page = !strokes.isEmpty();
                            display = stoppedByUser ? Sketch.stopped(sketchWhat, strokes.size()) : Sketch.done(sketchWhat, strokes.size());
                            spoken = page ? "Here is " + sketchWhat + "." : "I couldn't draw that. Ask again, maybe more simply.";
                            android.util.Log.i("TensorFold", "sketch: " + strokes.size() + " strokes, " + count[0] + " tokens");
                            // The model remembers a drawing as one plain line, not as the drawing rules and its strokes:
                            // with those in its memory the next ordinary message got code back (MiniCPM, a tester 19 Dec
                            // 2026). A change ("add whiskers") sends the rules again and the drawing is made anew.
                            forgetStrokes(Sketch.memory(sketchWhat, strokes.size()));
                            settleText();
                            reply.body.setText(styled(this, display));
                            sketchWhat = null;
                        } else if (!followUp && wordsTurn(tools) && SpeechText.hasCode(display)) {
                            String words = BridgesCore.plainReply(SpeechText.withoutCode(display)).trim();
                            android.util.Log.i("TensorFold", "reply had markup in a chat answer: shown as words (" + BridgesCore.markupShape(display) + ")");
                            display = words.isEmpty() ? BridgesCore.PAGE_NOTE : words;
                            settleText();
                            reply.body.setText(styled(this, display));
                        } else if (canvasMode && !sketchCanvas && !turnService) {
                            String html = loopCut[0] ? null : extractHtml(fullReply);
                            if (loopCut[0]) {
                                canvasEmptyHint.setText("The page started to repeat itself, so it was stopped before it "
                                        + "was finished. Ask again in other words, or for a simpler page.");
                                setStatus("The page repeated itself and was stopped", DOT_ERROR, false);
                            } else if (html != null) {
                                loadCanvasHtml(html);
                                page = true;
                            } else if (CanvasCore.onlyDrafts(fullReply)) {
                                canvasEmptyHint.setText("This reply has only unfinished drafts of a page (it may have "
                                        + "run out of room), so there is nothing to run. Ask again, or for a shorter page.");
                            } else if (lastCanvasHtml == null && fullReply.contains("```")) {
                                canvasEmptyHint.setText("This reply has no HTML page, so there is nothing to run "
                                        + "here. Canvas runs HTML and JavaScript, not Python: ask for it as an HTML page.");
                            }
                            // The words on screen; the saved chat keeps the whole reply, code included.
                            if (page || CanvasCore.pageShown(display, CanvasCore.UNFINISHED) != null) {
                                settleText();
                                showPageReply(reply, display, page);
                            } else if (turnHtmlCanvas && !followUp) {
                                // Stopped while the start of a page was held back: the reply as it is.
                                settleText();
                                reply.body.setText(styled(this, display));
                            }
                        } else if (!coder && !followUp && (!canvasMode || turnService)) {
                            // Canvas off and a web page came back that nobody asked for: plain words instead of code.
                            String plain = BridgesCore.chatReply(display, turnPrompt, false);
                            if (!plain.equals(display)) {
                                android.util.Log.i("TensorFold", "reply was a web page with Canvas off: shown as words");
                                display = plain;
                                settleText();
                                reply.body.setText(styled(this, display));
                            }
                        }
                        try {
                            if (coder && !followUp && !canvasMode && sketchWhat == null
                                    && !display.equals(pacedText)) {
                                settleText();
                                reply.body.setText(styled(this, display));
                            }
                            JSONObject saved = new JSONObject().put("role", "assistant").put("text", display);
                            if (coder && reply.thought != null) {
                                saved.put("thought_started_at", reply.thoughtStartedAt)
                                        .put("thought_duration_ms", reply.thoughtDurationMs);
                                if (reply.loopStats != null) {
                                    saved.put("loop_stats", reply.loopStats)
                                            .put("loop_thought", reply.stoppedThought == null ? "" : reply.stoppedThought);
                                    if (reply.loopExcerpt != null) saved.put("loop_excerpt", reply.loopExcerpt);
                                }
                            }
                            if (assistantMessage != null && assistantMessage.has("reasoning_content"))
                                ChatDetails.link(saved, assistantMessage);
                            if (page || turnHtmlCanvas) saved.put("page", page);
                            // What was drawn, so "add whiskers" still changes it after the app restarts.
                            if (lastSketch != null) saved.put("sketch", lastSketch);
                            // The model's own strokes, kept in the chat file on the phone, to see why a drawing failed.
                            if (turnDrawRaw != null)
                                saved.put("raw", turnDrawRaw.length() > 6000 ? turnDrawRaw.substring(0, 6000) : turnDrawRaw);
                            turnDrawRaw = null;
                            boolean recoverLoop = loopCut[0] && coder && reply.options.continueAfterLoop && !retryWithoutThinking;
                            if (!recoverLoop) bubbles.put(saved);
                            if (recoverLoop) {
                                String recovery = "Thinking is disabled for this recovery turn. Answer the original "
                                        + "request directly. Do not write analysis, planning, or another thought trace. "
                                        + "Do not repeat the stopped reasoning. If a tool is needed, make that tool call "
                                        + "now; otherwise give the requested answer concisely.";
                                retryWithoutThinking = true;
                                recoveryInstruction = recovery;
                                reply.recoveringAfterLoop = true;
                                reply.recoveryBaseDurationMs = reply.thoughtDurationMs;
                                reply.body.setVisibility(View.VISIBLE);
                                reply.body.setText("Recovering with thinking off…");
                                followUp = true;
                                retryInSameBubble = true;
                            }
                        } catch (JSONException ignored) {
                        }
                    } else if (epoch == turn) {
                        if (depth == 0) {
                            // Undo only this question; earlier turns (and tools that already ran) stay in memory.
                            truncate(history, turnHistoryMark);
                            truncate(bubbles, turnBubbleMark);
                            // The question leaves the screen too (it is back in the input), so what is shown matches
                            // what is saved; the error reply stays until the next message.
                            if (messages.getChildCount() > turnViewMark + 1) messages.removeViewAt(turnViewMark);
                            if (input.getText().length() == 0 && turnPrompt != null) input.setText(turnPrompt);
                        }
                    }

                    if (!phoneCalls.isEmpty() && epoch == turn) {
                        runPhoneSteps(reply, depth, turn, phoneCalls);
                        return;
                    }
                    if (!webCalls.isEmpty() && epoch == turn) {
                        // busy stays on while the search runs; the answer to it is the next turn.
                        boolean slack = webCalls.stream().anyMatch(c -> SlackCore.handles(c.name));
                        boolean gmailOnly = true, mailOnly = true, calendarOnly = true, driveOnly = true;
                        for (AgentTools.Call c : webCalls) {
                            gmailOnly &= GmailCore.handles(c.name);
                            mailOnly &= (GmailCore.handles(c.name) || OutlookCore.handles(c.name));
                            calendarOnly &= CalendarCore.handles(c.name);
                            driveOnly &= DriveCore.handles(c.name);
                        }
                        setStatus(slack ? "Reading Slack…" : gmailOnly ? "Reading Gmail…" : mailOnly ? "Reading mail & calendar…"
                                : calendarOnly ? "Reading Google Calendar…" : driveOnly ? "Reading Google Drive…" : "Searching the web…", MAGENTA, true);
                        new Thread(() -> {
                            java.util.List<AgentTools.Result> found = new java.util.ArrayList<>();
                            for (AgentTools.Call c : webCalls)
                                found.add(SlackCore.handles(c.name) ? SlackConnection.run(this,c)
                                        : GmailCore.handles(c.name) ? GmailTools.run(this, c)
                                        : CalendarCore.handles(c.name) ? CalendarTools.run(this, c)
                                        : DriveCore.handles(c.name) ? DriveTools.run(this, c)
                                        : OutlookCore.handles(c.name) ? OutlookTools.run(this, c)
                                        : c.name.equals("where_am_i")
                                        ? new AgentTools.Result(EnvironmentReader.read(this, webKey != null), "📍 Sensors read", true)
                                        : c.name.equals("market_quote") ? MarketQuote.run(c) : WebSearch.run(webKey, c));
                            onUi(() -> {
                                if (slack && (destroyed || epoch != turn || stoppedByUser || roomSlug != null
                                        || !SlackConnection.usable(this) || !getPreferences(0).getBoolean(AgentTools.PREF, true))) {
                                    SlackConnection.clearSearch();
                                    if (!destroyed && epoch == turn) {
                                        busy = false;
                                        setStatus("Slack request cancelled", MAGENTA, false);
                                        updateActionButton();
                                        updateVoiceButton(voice.active());
                                        updateNewChatButton();
                                    }
                                    return;
                                }
                                StringBuilder lines = new StringBuilder();
                                for (AgentTools.Result r : found) {
                                    try {
                                        history.put(new JSONObject().put("role", "tool").put("content", r.forModel));
                                    } catch (JSONException ignored) {
                                    }
                                    if (lines.length() > 0 || reply.body.length() > 0) lines.append('\n');
                                    lines.append(r.shown);
                                }
                                settleText();
                                reply.body.append(styled(this, lines.toString()));
                                // The saved chat shows the search lines too.
                                JSONObject last = bubbles.optJSONObject(bubbles.length() - 1);
                                if (last != null && "assistant".equals(last.optString("role"))) {
                                    try {
                                        last.put("text", reply.body.getText().toString());
                                    } catch (JSONException ignored) {
                                    }
                                }
                                busy = false;
                                if (epoch == turn) {
                                    generate(addAssistantBubble(), depth + 1, true);
                                } else {
                                    saveChat();
                                    updateActionButton();
                                    updateVoiceButton(voice.active());
                                    updateNewChatButton();
                                }
                            });
                        }, "web-search").start();
                        return;
                    }
                    busy = false;
                    if (followUp && epoch == turn) {
                        generate(retryInSameBubble ? reply : addAssistantBubble(), depth + 1, true);
                        return;
                    }
                    if (epoch == turn) saveChat();
                    // "draw a cat in my Instagram story": the drawing is done, now into the story.
                    if (copyAfter && epoch == turn && success[0] && !stoppedByUser && lastDrawRaw != null && drewThisTurn) {
                        copyAfter = false;
                        final String raw = lastDrawRaw;
                        uiHandler.postDelayed(() -> PhoneControl.copyToStory(this, raw, true), 1500);
                    }
                    copyAfter = false;
                    getPreferences(0).edit().putBoolean("turn_active", false).apply();
                    if (!success[0]) lastDecodeTokPerSec = 0;
                    updateFriendlyStats();
                    updateActionButton();
                    updateVoiceButton(voice.active());
                    updateNewChatButton();
                    stageGenerating = false;
                    sketchWhat = null;   // also after Stop or an error
                    voice.generationFinished(SpeechText.spokenAnswer(spoken), success[0] && !stoppedByUser);
                    updateStage();
                    PhoneControl.finishTurn(spoken);
                });
            }
        });
    }

    /**
     * Control edition: the model's phone tool calls, one step each, on their own thread (a step reads the window and
     * may wait for the user's tap on a confirm card). Each step shows as a short line ("▸ Tapping Battery") and the
     * model reads the new screen in the next turn. The run ends with an answer without a phone call, with Stop (here
     * or on the overlay), or after PhoneLoop.MAX_STEPS steps; then the model gets one last turn to answer.
     */
    private void runPhoneSteps(final AssistantBubble reply, final int depth, final int turn,
                               final java.util.List<AgentTools.Call> calls) {
        if (stoppedByUser || PhoneControl.over()) {
            // No more steps: each call still gets its tool message, and the turn ends here.
            String why = stoppedByUser ? "the user pressed Stop" : PhoneControl.why();
            for (int i = 0; i < calls.size(); i++) {
                try {
                    history.put(new JSONObject().put("role", "tool").put("content", "Not done: " + why + "."));
                } catch (JSONException ignored) {
                }
            }
            settleText();
            reply.body.append(styled(this, (reply.body.length() > 0 ? "\n" : "") + "⏹ Phone control stopped: " + why));
            finishPhoneTurn(reply, turn);
            return;
        }
        setStatus("Working in other apps…", MAGENTA, true);
        new Thread(() -> {
            java.util.List<AgentTools.Result> results = new java.util.ArrayList<>();
            for (AgentTools.Call c : calls) {
                if (PhoneControl.over()) {
                    results.add(AgentTools.Result.refused(PhoneControl.why()));
                    continue;
                }
                results.add(PhoneControl.run(this, c, line -> onUi(() -> {
                    if (epoch == turn) setStatus(line + "…", MAGENTA, true);
                })));
            }
            onUi(() -> {
                try {
                    // Only the newest screen stays whole: older ones keep their result line, so a run fits the session.
                    for (int i = Math.max(0, turnHistoryMark); i < history.length(); i++) {
                        JSONObject m = history.optJSONObject(i);
                        if (m != null && "tool".equals(m.optString("role"))) m.put("content", PhoneControl.older(m.optString("content")));
                    }
                } catch (JSONException ignored) {
                }
                StringBuilder lines = new StringBuilder();
                boolean last = PhoneControl.over();
                for (int k = 0; k < results.size(); k++) {
                    AgentTools.Result r = results.get(k);
                    String forModel = r.forModel;
                    if (last && k == results.size() - 1 && !PhoneControl.stopped()) {
                        forModel += "\n(That was the last phone step for this question: answer the user now.)";
                    }
                    try {
                        history.put(new JSONObject().put("role", "tool").put("content", forModel));
                    } catch (JSONException ignored) {
                    }
                    if (lines.length() > 0 || reply.body.length() > 0) lines.append('\n');
                    lines.append(r.shown);
                }
                settleText();
                reply.body.append(styled(this, lines.toString()));
                if (epoch == turn && !stoppedByUser && !PhoneControl.stopped()) {
                    JSONObject saved = bubbles.optJSONObject(bubbles.length() - 1);
                    if (saved != null && "assistant".equals(saved.optString("role"))) {
                        try {
                            saved.put("text", reply.body.getText().toString());
                        } catch (JSONException ignored) {
                        }
                    }
                    busy = false;
                    generate(addAssistantBubble(), depth + 1, true);
                    return;
                }
                settleText();
                if (PhoneControl.stopped()) reply.body.append(styled(this, "\n⏹ Phone control stopped"));
                finishPhoneTurn(reply, turn);
            });
        }, "phone-control").start();
    }

    private McpSettings.Selected enabledMcp;
    private JSONArray mcpHistory;
    private volatile Thread mcpWorker;

    private void handleMcp(AssistantBubble reply,int turn,int depth,AgentTools.Parsed parsed,String raw) {
        if(epoch!=turn)return;
        settleText();
        McpSettings.Selected dest=turnSuite;
        int limit = reply.options.calls;
        if (parsed.calls.size() > 1) {
            try {
                java.util.List<String> frames = ConnectTools.localFrames(raw, parsed, dest, history, limit);
                if (frames != null) {
                    ToolGroup group = new ToolGroup();
                    for (int i = 0; i < frames.size(); i++) {
                        AgentTools.Call call = parsed.calls.get(i);
                        McpSettings.Binding binding = McpSettings.resolveBinding(dest, call.name);
                        group.queued.add(new ChatDetails("", binding.callName,
                                ConnectTools.localArguments(frames.get(i), call.name, binding.operation.getSchema()),
                                "Waiting for earlier calls.").display(i + 1, frames.size(), "queued"));
                    }
                    reply.group = group;
                    reply.spinner.setVisibility(View.GONE);
                    for (ChatDetails queued : group.queued) showTool(reply, queued);
                    runToolStep(reply, turn, depth, parsed, raw, frames, 0);
                    return;
                }
            } catch (JSONException invalid) {
                android.util.Log.w("TensorFold", "Invalid tool group");
            }
        }
        handleMcpStep(reply, turn, depth, parsed, raw, raw, null);
    }

    private static final class ToolGroup {
        final java.util.List<ChatDetails> queued = new java.util.ArrayList<>();
        JSONObject assistant;
    }

    private void runToolStep(AssistantBubble reply, int turn, int depth, AgentTools.Parsed batch,
            String raw, java.util.List<String> frames, int index) {
        if (epoch != turn || destroyed || stoppedByUser) return;
        reply.spinner.setVisibility(View.GONE);
        reply.toolIndex = index;
        AgentTools.Parsed step = new AgentTools.Parsed(index == 0 ? batch.text : "",
                java.util.Collections.singletonList(batch.calls.get(index)));
        Runnable next = index + 1 == frames.size() ? null : () ->
                runToolStep(reply, turn, depth, batch, raw, frames, index + 1);
        handleMcpStep(reply, turn, depth, step, index == 0 ? raw : "", frames.get(index), next);
    }

    private void handleMcpStep(AssistantBubble reply, int turn, int depth, AgentTools.Parsed parsed,
            String raw, String frame, Runnable next) {
        McpSettings.Selected dest = turnSuite;
        AgentTools.Call c=parsed.calls.get(0);
        McpSettings.Binding binding = McpSettings.resolveBinding(dest, c.name);
        String name = binding == null ? c.name : binding.callName;
        String reasoning = (coderMode() || !"Off".equals(turnEffort)) && reply.options.thinkingDisplay != ChatOptions.ThinkingDisplay.HIDDEN
                ? Thoughts.reasoning(raw) : "";
        JSONObject validated = null;
        if (binding != null && binding.operation != null && parsed.calls.size() == 1) {
            try {
                validated = ConnectTools.localArguments(frame, c.name, binding.operation.getSchema());
            } catch (JSONException invalid) {
                android.util.Log.w("TensorFold", "Invalid MCP arguments or schema");
            }
        }
        final JSONObject arguments = validated == null ? new JSONObject(c.args) : validated;
        java.util.function.Consumer<String> end=msg->{
            if(epoch!=turn)return;
            ChatDetails stopped = reply.toolDetails(reasoning, name, arguments, msg, "stopped");
            showTool(reply, stopped);
            reply.body.setVisibility(View.VISIBLE);
            reply.body.setText(msg);
            try{
                // Attempts must remain inspectable even when no tool result may enter the prompt.
                JSONObject assistant = new JSONObject().put("role","assistant").put("content",msg);
                if (!reasoning.isEmpty()) assistant.put("reasoning_content", reasoning);
                JSONObject saved = new JSONObject().put("role","assistant").put("text",msg)
                        .put("attempt",new JSONObject().put("name",name).put("arguments",arguments));
                if (parsed.calls.size() > 1) {
                    org.json.JSONArray attempts = new org.json.JSONArray();
                    for (AgentTools.Call call : parsed.calls) {
                        McpSettings.Binding attemptedBinding = McpSettings.resolveBinding(dest, call.name);
                        String attemptedName = attemptedBinding == null ? call.name : attemptedBinding.callName;
                        attempts.put(new JSONObject().put("name", attemptedName)
                                .put("arguments", new JSONObject(call.args)));
                    }
                    saved.put("attempts", attempts);
                }
                stopped.saveDisplay(saved);
                ChatDetails.link(saved, assistant);
                history.put(assistant);
                bubbles.put(saved);
                ToolGroup group = reply.group;
                if (group != null) for (int i = reply.toolIndex + 1; i < group.queued.size(); i++) {
                    ChatDetails queued = group.queued.get(i);
                    ChatDetails skipped = new ChatDetails("", queued.name, queued.arguments,
                            "Skipped because an earlier call stopped.").display(i+1,group.queued.size(),"skipped");
                    showTool(reply, skipped);
                    JSONObject entry = new JSONObject().put("role","assistant").put("text",skipped.result)
                            .put("attempt",new JSONObject().put("name",queued.name).put("arguments",queued.arguments));
                    skipped.saveDisplay(entry);
                    bubbles.put(entry);
                }
            } catch (JSONException error) {
                android.util.Log.w("TensorFold", "Could not record the attempted tool call", error);
            }
            busy = false;
            saveChat();
            getPreferences(0).edit().putBoolean("turn_active", false).apply();
            updateFriendlyStats();
            updateActionButton();
            updateVoiceButton(voice.active());
            updateNewChatButton();
            setStatus("Tool call stopped", DOT_ERROR, false);
            voice.generationFinished("", false);
        };
        if (parsed.calls.size() > 1) {
            StringBuilder blocked = new StringBuilder("No calls ran. Use complete calls within the remaining limit. Keep discovery, directory changes and other actions separate. Retry one at a time. Blocked calls:");
            for (AgentTools.Call attempt : parsed.calls)
                blocked.append("\n• ").append(attempt.name).append(" ").append(new JSONObject(attempt.args));
            end.accept(blocked.toString());
            return;
        }
        if(dest==null||enabledMcp!=McpSettings.selected||dest.bindings.isEmpty()||mcpHistory!=history||parsed.calls.size()!=1){
            end.accept("MCP call blocked. Check the tool and start a new chat.");return;
        }
        if(binding==null||binding.operation==null){end.accept("MCP call blocked. Unknown tool "+c.name+".");return;}
        if (validated == null) {
            end.accept("MCP call blocked. Incomplete call or arguments do not match the tool.");
            return;
        }
        int limit = reply.options.calls;
        String stop = McpToolChain.stopReason(history, binding.callName, arguments, limit);
        if (stop != null) {
            // Discovery-only repeats: nudge once so the model calls the action tool (#25).
            if (McpSettings.isDiscoveryTool(binding) && stop.startsWith("Stopped a repeated")
                    && recoveryInstruction == null && depth + 1 < Math.max(limit, 2)) {
                android.util.Log.i("TensorFold", "discovery repeat: recovering toward action tool");
                ChatDetails skipped = reply.toolDetails(reasoning, name, arguments, stop, "stopped");
                showTool(reply, skipped);
                try {
                    JSONObject saved = new JSONObject().put("role", "assistant").put("text", stop)
                            .put("attempt", new JSONObject().put("name", name).put("arguments", arguments));
                    skipped.saveDisplay(saved);
                    bubbles.put(saved);
                } catch (JSONException ignored) {
                }
                recoveryInstruction = "Call the discovered action tool by its full_name with every "
                        + "required argument from input_schema. Do not call search_tools or list_tools again.";
                busy = false;
                saveCompletedMessages();
                generate(addAssistantBubble(), depth + 1, true);
                return;
            }
            end.accept(stop);
            return;
        }
        final String callArgs = arguments.toString();
        if (callArgs.length() > (binding.coding ? NewTermuxCoding.MAX_ARGS : 4096)) {end.accept("MCP call blocked. Arguments too large.");return;}
        final String serverUrl=binding.link.getUrl();
        final String toolName=binding.operation.getName();
        Runnable runApproved=()->runMcpInvoke(reply,turn,depth,parsed.text,binding,callArgs,reasoning,end,next,true);
        if(McpSettings.isToolDenied(this,serverUrl,toolName)){
            end.accept("MCP call denied by a saved tool permission rule.");
            return;
        }
        if (ManagedProviders.manages(binding)) {
            if (chatId == null) chatId = ChatStore.newId();
            try {
                ManagedProviders.Change change = new ManagedProviders.Change(ManagedProviders.read(this), chatId,
                        ManagedProviders.reserved(enabledMcp), toolName, arguments);
                showTool(reply, reply.toolDetails(reasoning, name, arguments, "Review required", "approval"));
                new AlertDialog.Builder(this).setTitle(toolName.replace('_',' '))
                        .setMessage(change.review()+"\n\nThis approval applies only to this change.")
                        .setPositiveButton("Approve once", (d,w) -> {
                            reply.change = change;
                            runApproved.run();
                        }).setNegativeButton("Deny", (d,w) -> end.accept("Provider change denied."))
                        .setOnCancelListener(d -> end.accept("Provider change cancelled.")).show();
            } catch (Exception invalid) { end.accept("Provider change blocked. " + invalid.getMessage()); }
            return;
        }
        boolean automatic = !binding.coding && McpSettings.isAutoApproved(this, serverUrl, toolName);
        showTool(reply, reply.toolDetails(reasoning, name, arguments, "Checking permissions…",
                automatic ? "running" : "approval"));
        if (binding.coding) {
            runMcpInvoke(reply,turn,depth,parsed.text,binding,callArgs,reasoning,end,next,false);
            return;
        }
        if (automatic) {
            runApproved.run();
            return;
        }
        showToolApprovalCard(reply,serverUrl,toolName,callArgs,runApproved,()->end.accept("MCP call denied."));
    }

    private static final class PendingToolApproval {
        final int token;
        final long shownAt;
        final ToolApproval.Prompt prompt;
        final Runnable allow;
        final Runnable deny;
        Runnable checkRules;
        View card;
        android.app.Dialog confirm;
        long confirmShownAt;
        long notifShownAt;
        PendingToolApproval(int token,long shownAt,ToolApproval.Prompt prompt,Runnable allow,Runnable deny){
            this.token=token;this.shownAt=shownAt;this.prompt=prompt;this.allow=allow;this.deny=deny;
        }
    }
    private PendingToolApproval pendingToolApproval;
    private int toolApprovalSeq;

    private void showToolApprovalCard(AssistantBubble reply,String server,String tool,String args,Runnable allow,Runnable deny){
        showToolApprovalCard(reply, server, tool, args, allow, deny, null);
    }

    private void showToolApprovalCard(AssistantBubble reply,String server,String tool,String args,
            Runnable allow,Runnable deny,Runnable checkRules) {
        dismissToolApprovalCard();
        final int token=++toolApprovalSeq;
        final long shownAt=android.os.SystemClock.elapsedRealtime();
        ToolApproval.Prompt prompt=new ToolApproval.Prompt(server,tool,args,checkRules!=null);
        pendingToolApproval=new PendingToolApproval(token,shownAt,prompt,allow,deny);
        pendingToolApproval.checkRules = checkRules;
        setStatus("Waiting for tool approval…",MAGENTA,true);
        View box=ToolApproval.card(this,prompt,null,(choice,clickAt)->chooseToolApproval(token,choice,clickAt,false));
        // The reply bubble wraps its text. A tool call leaves only "…", so a
        // match-parent approval card would collapse to that width and hide the actions.
        widenBubble(reply);
        LinearLayout.LayoutParams boxLp=new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT);
        boxLp.topMargin=dp(8);
        reply.card.addView(box,boxLp);
        pendingToolApproval.card=box;
        if (reply.group == null) scrollToBottom();
        else box.post(() -> {
            if (scrollAutoFollow && !userDraggingScroll && box.isAttachedToWindow())
                box.requestRectangleOnScreen(new android.graphics.Rect(0, 0, box.getWidth(), box.getHeight()));
        });
        if(!hasWindowFocus())showToolApprovalNotificationIfNeeded();
    }

    private void widenBubble(AssistantBubble reply){
        android.view.ViewGroup.LayoutParams cardLp=reply.card.getLayoutParams();
        if(cardLp!=null){
            cardLp.width=LinearLayout.LayoutParams.MATCH_PARENT;
            reply.card.setLayoutParams(cardLp);
        }
        android.view.ViewGroup.LayoutParams bodyLp=reply.body.getLayoutParams();
        if(bodyLp!=null){
            bodyLp.width=LinearLayout.LayoutParams.MATCH_PARENT;
            reply.body.setLayoutParams(bodyLp);
        }
    }

    private boolean handleToolApprovalIntent(Intent intent){
        if(intent==null||!ToolApproval.ACTION.equals(intent.getAction()))return false;
        int token=intent.getIntExtra(ToolApproval.EXTRA_TOKEN,-1);
        String choice=intent.getStringExtra(ToolApproval.EXTRA_CHOICE);
        intent.setAction(null);
        if(choice==null||pendingToolApproval==null||pendingToolApproval.token!=token)return true;
        if (pendingToolApproval.prompt.project && !ToolApproval.CHOICE_DENY.equals(choice)) return true;
        chooseToolApproval(token,choice,android.os.SystemClock.elapsedRealtime(),false,true);
        return true;
    }

    private void chooseToolApproval(int token,String choice,long clickAt,boolean fromConfirm){
        chooseToolApproval(token,choice,clickAt,fromConfirm,false);
    }

    private void chooseToolApproval(int token,String choice,long clickAt,boolean fromConfirm,boolean fromNotification){
        PendingToolApproval pending=pendingToolApproval;
        if(pending==null||pending.token!=token)return;
        long shown=fromConfirm?pending.confirmShownAt
            :fromNotification&&pending.notifShownAt!=0?pending.notifShownAt:pending.shownAt;
        if(ToolApproval.probablyAccidental(shown,clickAt)){
            if(fromConfirm)return; // same 500 ms cooldown: ignore the early confirm tap
            if(pending.confirm!=null&&pending.confirm.isShowing())return;
            pending.confirmShownAt=android.os.SystemClock.elapsedRealtime();
            pending.confirm=ToolApproval.confirm(this,pending.prompt,
                (next,at)->chooseToolApproval(token,next,at,true));
            return;
        }
        finishToolApproval(token,choice);
    }

    private void finishToolApproval(int token,String choice){
        PendingToolApproval pending=pendingToolApproval;
        if(pending==null||pending.token!=token)return;
        if (pending.prompt.project) {
            if (ToolApproval.CHOICE_DIRECTORY.equals(choice)) {
                if (pending.confirm != null) pending.confirm.dismiss();
                projects.grant(pending.prompt.tool, () -> pendingToolApproval == pending, () -> {
                    if (pendingToolApproval != pending) return;
                    dismissToolApprovalCard();
                    pending.checkRules.run();
                });
                return;
            }
            dismissToolApprovalCard();
            if (ToolApproval.CHOICE_ONCE.equals(choice)) pending.allow.run();
            else pending.deny.run();
            return;
        }
        pendingToolApproval=null;
        if(pending.confirm!=null)pending.confirm.dismiss();
        dismissToolApprovalCard(pending);
        ToolApproval.cancel(this);
        if(ToolApproval.CHOICE_DENY.equals(choice)){
            pending.deny.run();
            return;
        }
        if(ToolApproval.CHOICE_ALWAYS.equals(choice)||ToolApproval.CHOICE_ALWAYS_TOOL.equals(choice))
            McpSettings.grantAutoApprove(this,pending.prompt.server,pending.prompt.tool);
        else if(ToolApproval.CHOICE_ALWAYS_PROVIDER.equals(choice))
            McpSettings.grantProviderAutoApprove(this,pending.prompt.server);
        else if(ToolApproval.CHOICE_ALWAYS_ALL.equals(choice))
            McpSettings.grantAllAutoApprove(this);
        else if(ToolApproval.CHOICE_DENY_TOOL.equals(choice)){
            McpSettings.denyTool(this,pending.prompt.server,pending.prompt.tool);
            pending.deny.run();
            return;
        } else if(ToolApproval.CHOICE_DENY_PROVIDER.equals(choice)){
            McpSettings.denyProvider(this,pending.prompt.server);
            pending.deny.run();
            return;
        } else if(ToolApproval.CHOICE_DENY_ALL.equals(choice)){
            McpSettings.denyAll(this);
            pending.deny.run();
            return;
        }
        pending.allow.run();
    }

    private void showToolApprovalNotificationIfNeeded(){
        PendingToolApproval pending=pendingToolApproval;
        if(pending==null)return;
        if(ToolApproval.post(this,pending.token,pending.prompt))
            pending.notifShownAt=android.os.SystemClock.elapsedRealtime();
    }

    private void dismissToolApprovalCard(){
        if(pendingToolApproval!=null){
            if(pendingToolApproval.confirm!=null)pendingToolApproval.confirm.dismiss();
            dismissToolApprovalCard(pendingToolApproval);
        }
        pendingToolApproval=null;
        ToolApproval.cancel(this);
    }

    private void dismissToolApprovalCard(PendingToolApproval pending){
        if(pending!=null&&pending.card!=null&&pending.card.getParent() instanceof android.view.ViewGroup)
            ((android.view.ViewGroup)pending.card.getParent()).removeView(pending.card);
    }

    private void runMcpInvoke(AssistantBubble reply,int turn,int depth,String prose,McpSettings.Binding binding,
            String callArgs,String reasoning,java.util.function.Consumer<String> end,Runnable next,boolean approved){
        if(epoch!=turn||stoppedByUser||binding==null){end.accept("Cancelled");return;}
        final Remote.Operation op=binding.operation;
        final McpSettings.Selected suite = turnSuite;
        final CodingWorkspace workspace = project;
        if (enabledMcp == null || enabledMcp != McpSettings.selected || suite == null
                || !suite.bindings.contains(binding) || mcpHistory != history
                || !getPreferences(0).getBoolean(AgentTools.PREF, true)
                || McpSettings.isToolDenied(this, binding.link.getUrl(), op.getName())
                || (binding.coding && workspace == null)) {
            end.accept("Tool access changed. Review the current tools before retrying.");
            return;
        }
        final JSONArray rules = binding.coding && !approved ? workspace.rules(op.getName()) : null;
        Runnable ask = () -> {
            if (epoch != turn || destroyed || workspace != project) return;
            if (stoppedByUser) { end.accept("Cancelled"); return; }
            showToolApprovalCard(reply, "NewTermux · " + workspace.cwd(), op.getName(), callArgs,
                    () -> runMcpInvoke(reply,turn,depth,prose,binding,callArgs,reasoning,end,next,true),
                    () -> end.accept("Project request denied."),
                    () -> runMcpInvoke(reply,turn,depth,prose,binding,callArgs,reasoning,end,next,false));
        };
        if (rules != null && rules.length() == 0) { ask.run(); return; }
        int budget = chatPromptBudget(EngineSetup.replyLimit(this, CHAT_REPLY_TOKENS));
        try {
            showTool(reply, reply.toolDetails(reasoning, binding.callName, new JSONObject(callArgs), "Waiting for result…", "running"));
        } catch (JSONException invalid) {
            end.accept("Invalid tool arguments.");
            return;
        }
        setStatus("Waiting for tool…",MAGENTA,true);
        mcpWorker=new Thread(()->{
            try{
                String rawResult;
                if (ManagedProviders.manages(binding)) {
                    if (reply.change == null || epoch != turn || stoppedByUser) throw new IllegalStateException();
                    rawResult = ManagedProviders.apply(this, reply.change);
                } else if (binding.coding) {
                    JSONObject output;
                    try {
                        output = coding.call(workspace, op.getName(), new JSONObject(callArgs), rules, budget / 2);
                    } catch (InterruptedException cancelled) {
                        onUi(() -> end.accept("Cancelled. Check for partial changes."));
                        return;
                    } catch (Exception e) {
                        output = new JSONObject().put("ok", false).put("error", new JSONObject()
                                .put("code", "PROVIDER_ERROR").put("message", String.valueOf(e.getMessage()))
                                .put("hint", "Check NewTermux and verify any partial changes before retrying."));
                    }
                    JSONObject error = output.optJSONObject("error");
                    if (rules != null && error != null && "APPROVAL_REQUIRED".equals(error.optString("code"))) {
                        onUi(ask);
                        return;
                    }
                    rawResult = output.toString().replace("\\/", "/");
                } else if (McpSettings.isDiscoveryTool(binding) && suite != enabledMcp) {
                    rawResult = CodingTools.discover(suite, op.getName(), callArgs);
                } else rawResult=binding.link.invoke(op,callArgs);
                String result=McpSettings.isSchemaDiscovery(binding)
                        ? ToolDiscovery.forModel(rawResult, budget)
                        : binding.coding || ManagedProviders.manages(binding) ? rawResult
                        : ToolResult.forModel(rawResult, budget);
                onUi(()->{
                    if(epoch!=turn||destroyed)return;
                    if(stoppedByUser){end.accept("Result discarded.");return;}
                    try{
                        if (binding.coding) {
                            if (workspace != project) { end.accept("Project changed."); return; }
                            workspace.accept(op.getName(), new JSONObject(result));
                        }
                        ToolGroup group = reply.group;
                        JSONObject assistant = McpToolChain.appendResult(history, group == null ? null : group.assistant,
                                binding.callName, new JSONObject(callArgs), prose, reasoning, result);
                        if (group != null) group.assistant = assistant;
                        appRanTool = true;
                        boolean failed = result.startsWith("Tool error:") || ToolResult.oversizedResult(result) ||
                                (binding.coding && !new JSONObject(result).optBoolean("ok", true)) ||
                                (ManagedProviders.manages(binding) && new JSONObject(result).has("error"));
                        ChatDetails details = reply.toolDetails(reasoning, binding.callName, new JSONObject(callArgs),
                                result, failed ? "error" : "done");
                        JSONObject saved = new JSONObject().put("role","assistant")
                                .put("text", prose.isEmpty() ? details.label() : prose)
                                .put("tool_prose", !prose.isEmpty());
                        if (reply.thoughtStartedAt != 0 || reply.thoughtDurationMs != 0)
                            saved.put("thought_started_at", reply.thoughtStartedAt)
                                    .put("thought_duration_ms", reply.thoughtDurationMs);
                        details.saveDisplay(saved);
                        ChatDetails.link(saved, assistant);
                        bubbles.put(saved);
                        showTool(reply, details);
                        if (!prose.isEmpty()) {
                            reply.body.setText(styled(this, prose));
                            reply.body.setVisibility(View.VISIBLE);
                        }
                    } catch (JSONException e) {
                        end.accept("Could not record the MCP result.");
                        return;
                    }
                    saveCompletedMessages();
                    if (next != null) {
                        next.run();
                        return;
                    }
                    busy=false;
                    generate(addAssistantBubble(),depth+1,true);
                });
            } catch (Exception e) {
                String failure = e.getClass().getSimpleName();
                android.util.Log.w("TensorFold", "MCP " + binding.callName + " failed with " + failure);
                onUi(() -> end.accept(binding.callName + " failed (" + failure + "). Check the server before retrying."));
            }
            finally{if (mcpWorker == Thread.currentThread()) mcpWorker=null;}
        },"mcp-call");
        mcpWorker.start();
    }

    private void finishPhoneTurn(AssistantBubble reply, int turn) {
        // The saved chat shows the step lines too.
        JSONObject saved = bubbles.optJSONObject(bubbles.length() - 1);
        if (saved != null && "assistant".equals(saved.optString("role"))) {
            try {
                saved.put("text", reply.body.getText().toString());
            } catch (JSONException ignored) {
            }
        }
        busy = false;
        if (epoch == turn) saveChat();
        getPreferences(0).edit().putBoolean("turn_active", false).apply();
        updateFriendlyStats();
        updateActionButton();
        updateVoiceButton(voice.active());
        updateNewChatButton();
        setStatus("Phone control ended", DOT_READY, false);
        voice.generationFinished("", false);
        PhoneControl.finishTurn("");
    }

    /** The saved chats, newest first: tap one to open it, hold one to delete it. */
    private void showChats() {
        if (busy) return;
        final java.util.List<ChatStore.Summary> chats = ChatStore.list(getFilesDir());
        if (chats.isEmpty()) {
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Chats")
                    .setMessage("No saved chats yet. Import a compatible TensorFold chat archive to continue one.")
                    .setPositiveButton("Import ZIP", (d, which) -> chooseChatArchive())
                    .setNegativeButton("Close", null).show();
            return;
        }
        java.text.DateFormat when = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
        String[] rows = new String[chats.size()];
        for (int i = 0; i < rows.length; i++) {
            ChatStore.Summary c = chats.get(i);
            rows[i] = (c.id.equals(chatId) ? "● " : "") + c.title + "\n" + when.format(new java.util.Date(c.updated));
        }
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Chats")
                .setMessage("Tap to open · long-press for details, export or delete")
                .setItems(rows, (d, which) -> openChat(chats.get(which).id))
                .setNeutralButton("Import ZIP", (d, which) -> chooseChatArchive())
                .setNegativeButton("Close", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getListView().setOnItemLongClickListener((parent, view, pos, id) -> {
            ChatStore.Summary c = chats.get(pos);
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(c.title)
                    .setAdapter(new ActionMenu(new android.view.ContextThemeWrapper(this, android.R.style.Theme_Material_Dialog_Alert),
                            new String[]{"Chat details", "Delete chat"}, android.R.drawable.ic_menu_info_details,
                            android.R.drawable.ic_menu_delete), (d2, choice) -> {
                        if (choice == 0) showChatInfo(c);
                        else new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                                .setTitle("Delete this chat?")
                                .setMessage(c.title + "\n\nIt is removed from this phone and cannot be brought back.")
                                .setPositiveButton("Delete", (d3, w) -> {
                                    try { ManagedProviders.forget(this,c.id); }
                                    catch(Exception failed) { Toast.makeText(this,"Could not remove chat providers",Toast.LENGTH_LONG).show(); return; }
                                    ChatStore.delete(getFilesDir(), c.id);
                                    if (c.id.equals(chatId)) clearChat();
                                    dialog.dismiss();
                                    Toast.makeText(this, "Chat deleted", Toast.LENGTH_SHORT).show();
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }).setNegativeButton("Cancel", null).show();
            return true;
        }));
        dialog.show();
    }

    /** Read-only per-chat metadata and the exact last context window sent to the model. */
    private void showChatInfo(ChatStore.Summary summary) {
        JSONObject saved = ChatStore.load(getFilesDir(), summary.id);
        if (saved == null) {
            Toast.makeText(this, "Chat details could not be read", Toast.LENGTH_SHORT).show();
            return;
        }
        JSONArray request = saved.optJSONArray("request_context");
        if (request == null || request.length() == 0) request = saved.optJSONArray("history");
        if (request == null) request = new JSONArray();
        final JSONArray context = request;
        int requestTokens = 0, users = 0, assistants = 0, toolsInContext = 0;
        for (int i = 0; i < context.length(); i++) {
            JSONObject message = context.optJSONObject(i);
            if (message == null) continue;
            requestTokens += ChatContext.estimate(message);
            if ("user".equals(message.optString("role"))) users++;
            if ("assistant".equals(message.optString("role"))) assistants++;
            JSONArray advertised = message.optJSONArray("lab_tools");
            if (advertised != null) toolsInContext += advertised.length();
        }
        java.text.DateFormat date = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
        long created = saved.optLong("created", parseChatTime(summary.id));
        long updated = saved.optLong("updated", summary.updated);
        String model = saved.optString("request_model", "Model not recorded");
        int replyLimit = saved.optInt("reply_limit", 0);
        CodingWorkspace location = CodingWorkspace.restore(saved.optJSONObject("workspace"));
        String metadata = "Chat ID  " + summary.id
                + (location == null ? "" : "\nNewTermux  " + location.root + "\nWorking directory  " + location.cwd())
                + "\nCreated  " + date.format(new java.util.Date(created))
                + "\nUpdated  " + date.format(new java.util.Date(updated))
                + "\nModel  " + model
                + "\nMessages  " + users + " user · " + assistants + " assistant"
                + "\nCanvas  " + (saved.optBoolean("canvas") ? "On" : "Off")
                + "\nLast request  " + requestTokens + " estimated tokens · " + context.length() + " messages"
                + "\nReply limit  " + (replyLimit == 0 ? "not recorded" : String.format(java.util.Locale.getDefault(), "%,d tokens", replyLimit))
                + (toolsInContext == 0 ? "" : "\nAdvertised tools  " + toolsInContext);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(18), dp(8), dp(18), dp(4));
        ScrollView outer = new ScrollView(this);
        outer.setFillViewport(false);
        outer.setLayoutParams(new android.view.ViewGroup.LayoutParams(-1, dp(480)));
        outer.addView(page, new ScrollView.LayoutParams(-1, -2));
        TextView details = new TextView(this);
        details.setText(metadata);
        details.setTextSize(13);
        details.setTextColor(TEXT_SOFT);
        details.setLineSpacing(dp(3), 1f);
        page.addView(details);

        TextView contextTitle = new TextView(this);
        contextTitle.setText("OpenAI chat context · last request");
        contextTitle.setTextSize(14);
        contextTitle.setTypeface(null, Typeface.BOLD);
        contextTitle.setTextColor(LAVENDER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.topMargin = dp(14);
        page.addView(contextTitle, titleLp);

        android.widget.Switch override = new android.widget.Switch(this);
        override.setText("Override context window");
        override.setTextColor(TEXT_SOFT);
        override.setChecked(saved.optBoolean("context_override_enabled", false));
        page.addView(override);
        TextView budgetLabel = new TextView(this);
        budgetLabel.setTextSize(12);
        budgetLabel.setTextColor(TEXT_MUTED);
        page.addView(budgetLabel);
        android.widget.SeekBar budget = new android.widget.SeekBar(this);
        budget.setMax(90);
        int percent = Math.max(10, Math.min(100, saved.optInt("context_override_percent", 100)));
        budget.setProgress(percent - 10);
        budget.setEnabled(override.isChecked());
        page.addView(budget);
        int baseBudget = EngineSetup.promptBudget(this, replyLimit > 0 ? replyLimit : CHAT_REPLY_TOKENS);
        Runnable updateBudget = () -> {
            int p = budget.getProgress() + 10;
            int tokens = baseBudget * p / 100;
            budgetLabel.setText(override.isChecked()
                    ? String.format(java.util.Locale.getDefault(), "Next request: up to %,d input tokens (%d%% of %,d)", tokens, p, baseBudget)
                    : String.format(java.util.Locale.getDefault(), "Default window: up to %,d input tokens", baseBudget));
        };
        override.setOnCheckedChangeListener((button, checked) -> {
            budget.setEnabled(checked);
            updateBudget.run();
        });
        budget.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar seekBar, int value, boolean fromUser) { updateBudget.run(); }
            @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
        });
        updateBudget.run();

        TextView hint = new TextView(this);
        hint.setText("Messages are a read-only preview. Turn on the override to expand a message and choose the context budget for future requests.");
        hint.setTextSize(12);
        hint.setTextColor(TEXT_MUTED);
        page.addView(hint);
        for (int i = 0; i < context.length(); i++) {
            JSONObject message = context.optJSONObject(i);
            if (message == null) continue;
            String role = message.optString("role", "message");
            String content = message.optString("content");
            JSONArray calls = message.optJSONArray("tool_calls");
            if (calls != null) content += "\n\nTool calls\n" + ChatDetails.pretty(calls.toString());
            JSONArray advertised = message.optJSONArray("lab_tools");
            if (advertised != null) content += "\n\nAdvertised tools\n" + ChatDetails.pretty(advertised.toString());
            final String full = content.isEmpty() ? ChatDetails.pretty(message.toString()) : content;
            LinearLayout bubble = new LinearLayout(this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setPadding(dp(11), dp(7), dp(11), dp(8));
            bubble.setBackground(rounded("system".equals(role) ? 0x332f2740 : 0x221a1a24, 12, BORDER, 1));
            LinearLayout.LayoutParams bubbleLp = new LinearLayout.LayoutParams(-1, -2);
            bubbleLp.topMargin = dp(6);
            page.addView(bubble, bubbleLp);
            TextView who = new TextView(this);
            who.setText(role.toUpperCase(java.util.Locale.ROOT) + " · " + ChatContext.estimate(message) + " tokens est.");
            who.setTextSize(10);
            who.setTypeface(null, Typeface.BOLD);
            who.setTextColor(LAVENDER);
            bubble.addView(who);
            TextView text = new TextView(this);
            text.setText(full);
            text.setTextSize(12);
            text.setTextColor(TEXT_SOFT);
            text.setMaxLines(3);
            text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.setTextIsSelectable(false);
            bubble.addView(text);
            bubble.setContentDescription(role + " context message. Enable Override context window to expand.");
            bubble.setOnClickListener(v -> {
                if (!override.isChecked()) {
                    Toast.makeText(this, "Turn on Override context window to expand messages", Toast.LENGTH_SHORT).show();
                    return;
                }
                boolean expanded = text.getMaxLines() == 3;
                text.setMaxLines(expanded ? Integer.MAX_VALUE : 3);
                text.setEllipsize(expanded ? null : android.text.TextUtils.TruncateAt.END);
            });
        }
        AlertDialog info = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(summary.title).setView(outer)
                .setPositiveButton("Save", null).setNeutralButton("Export ZIP", null)
                .setNegativeButton("Close", null).create();
        Runnable saveOverride = () -> {
            boolean enabled = override.isChecked();
            int chosen = budget.getProgress() + 10;
            ChatStore.setContextOverride(getFilesDir(), summary.id, enabled, chosen);
            if (summary.id.equals(chatId)) {
                contextOverrideEnabled = enabled;
                contextOverridePercent = chosen;
            }
        };
        info.setOnShowListener(ignored -> {
            info.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                saveOverride.run();
                info.dismiss();
            });
            info.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                saveOverride.run();
                info.dismiss();
                chooseChatArchiveExport(summary.id);
            });
        });
        info.show();
    }

    private static long parseChatTime(String id) {
        try { return Long.parseLong(id); } catch (NumberFormatException ignored) { return 0; }
    }

    private void chooseChatArchiveExport(String id) {
        if (busy) return;
        pendingArchiveExportId = id;
        android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE)
                .setType("application/zip")
                .putExtra(android.content.Intent.EXTRA_TITLE, "TensorFold-chat-" + id + ".tfchat.zip");
        startActivityForResult(intent, REQUEST_EXPORT_CHAT);
    }

    private void chooseChatArchive() {
        android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(android.content.Intent.CATEGORY_OPENABLE)
                .setType("application/zip");
        startActivityForResult(intent, REQUEST_IMPORT_CHAT);
    }

    private void reviewImportedProviders(String id, JSONArray rows, int index) {
        if (destroyed || !id.equals(chatId) || index >= rows.length()) return;
        Runnable next = () -> reviewImportedProviders(id, rows, index + 1);
        try {
            JSONObject row = rows.getJSONObject(index);
            JSONObject args = new JSONObject().put("name",row.getString("name")).put("url",row.getString("url"));
            ManagedProviders.Change change = new ManagedProviders.Change(ManagedProviders.read(this),id,
                    ManagedProviders.reserved(McpSettings.selected),"register_tool_provider",args);
            new AlertDialog.Builder(this).setTitle("Import provider for this chat?")
                    .setMessage(change.review()).setPositiveButton("Import disabled", (d,w) -> {
                        try { if (id.equals(chatId)) ManagedProviders.apply(this,change); }
                        catch(Exception e) { Toast.makeText(this,"Provider import failed",Toast.LENGTH_LONG).show(); }
                        next.run();
                    }).setNegativeButton("Skip",(d,w) -> next.run()).setNeutralButton("Skip all",null).show();
        } catch (Exception invalid) {
            Toast.makeText(this,"Skipped invalid or conflicting provider",Toast.LENGTH_SHORT).show();
            input.post(next);
        }
    }

    private void exportChatArchive(android.net.Uri destination, String id) {
        final ChatCheckpoint expected = id.equals(chatId) ? lastCheckpoint : null;
        new Thread(() -> {
            File temporaryKv = null;
            try {
                JSONObject saved = ChatStore.load(getFilesDir(), id);
                if (saved == null) throw new java.io.IOException("Chat is no longer available");
                String modelId = saved.optString("request_model_id");
                String revision = ChatArchive.modelRevision(this, modelId);
                if (expected != null && !revision.isEmpty() && ModelSpec.current(this).id.equals(modelId)
                        && ModelSpec.current(this).isQwen4()) {
                    File dir = new File(getCacheDir(), "chat-archive");
                    if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("Archive cache folder unavailable");
                    temporaryKv = File.createTempFile("active-", ".kv", dir);
                    if (!EngineBridge.exportKv(temporaryKv, expected, id, modelId, revision)) {
                        temporaryKv.delete();
                        temporaryKv = null;
                    }
                }
                try (java.io.OutputStream out = getContentResolver().openOutputStream(destination, "w")) {
                    if (out == null) throw new java.io.IOException("Could not open the selected document");
                    saved.put(ManagedProviders.ARCHIVE, ManagedProviders.exportChat(this,id));
                    ChatArchive.write(out, saved, modelId, revision, temporaryKv);
                }
                final boolean includedKv = temporaryKv != null;
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    Toast.makeText(this, includedKv ? "Chat and active KV archived" : "Chat archived; active KV was unavailable",
                            Toast.LENGTH_LONG).show();
                    android.content.Intent share = new android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("application/zip")
                            .putExtra(android.content.Intent.EXTRA_STREAM, destination)
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    share.setClipData(android.content.ClipData.newRawUri("TensorFold chat archive", destination));
                    startActivity(android.content.Intent.createChooser(share, "Share chat archive"));
                });
            } catch (Exception failure) {
                android.util.Log.w("TensorFold", "Chat archive export failed", failure);
                runOnUiThread(() -> Toast.makeText(this, "Could not export chat: " + failure.getMessage(), Toast.LENGTH_LONG).show());
            } finally {
                if (temporaryKv != null) temporaryKv.delete();
            }
        }, "chat-archive-export").start();
    }

    private void importChatArchive(android.net.Uri source) {
        new Thread(() -> {
            File temporaryKv = null;
            try {
                ChatArchive.Imported imported;
                try (java.io.InputStream in = getContentResolver().openInputStream(source)) {
                    if (in == null) throw new java.io.IOException("Could not open the selected archive");
                    imported = ChatArchive.read(in, getCacheDir());
                }
                temporaryKv = imported.kv;
                boolean keepKv = temporaryKv != null && ChatArchive.kvCompatible(this, imported.chat,
                        imported.modelId, imported.modelRevision, imported.kvFormat);
                Object proposed = imported.chat.remove(ManagedProviders.ARCHIVE);
                String id = ChatStore.importChat(getFilesDir(), imported.chat, keepKv ? temporaryKv : null,
                        imported.modelId, imported.modelRevision, keepKv ? imported.kvFormat : 0);
                if (temporaryKv != null) temporaryKv.delete();
                temporaryKv = null;
                JSONObject saved = ChatStore.load(getFilesDir(), id);
                runOnUiThread(() -> {
                    if (isFinishing() || saved == null) return;
                    clearChat();
                    chatId = id;
                    ChatStore.setCurrent(getFilesDir(), id);
                    drawChat(saved);
                    queueArchivedCache(saved);
                    if (proposed instanceof JSONArray) reviewImportedProviders(id,(JSONArray) proposed,0);
                    updateNewChatButton();
                    scrollToBottom();
                    Toast.makeText(this, keepKv ? "Chat imported with compatible KV snapshot"
                            : "Chat imported; KV will be rebuilt from its messages", Toast.LENGTH_LONG).show();
                });
            } catch (Exception failure) {
                android.util.Log.w("TensorFold", "Chat archive import failed", failure);
                runOnUiThread(() -> Toast.makeText(this, "Could not import chat: " + failure.getMessage(), Toast.LENGTH_LONG).show());
            } finally {
                if (temporaryKv != null) temporaryKv.delete();
            }
        }, "chat-archive-import").start();
    }

    private void queueArchivedCache(JSONObject saved) {
        lastCheckpoint = pendingCheckpoint = null;
        String modelId = saved.optString("kv_model_id");
        if (modelId.isEmpty() || !modelId.equals(ModelSpec.current(this).id)) return;
        int format = saved.optInt("kv_format", 0);
        String revision = saved.optString("kv_model_revision");
        if (!ChatArchive.kvCompatible(this, saved, modelId, revision, format)) return;
        File snapshot = ChatStore.cacheFile(getFilesDir(), saved.optString("id"));
        if (snapshot.isFile())
            pendingCheckpoint = new ChatCheckpoint(saved.optString("id"), modelId, revision, snapshot);
    }

    private void openChat(String id) {
        if (busy || id.equals(chatId)) return;
        JSONObject saved = ChatStore.load(getFilesDir(), id);
        if (saved == null) {
            Toast.makeText(this, "That chat could not be read", Toast.LENGTH_SHORT).show();
            return;
        }
        clearChat();
        chatId = id;
        ChatStore.setCurrent(getFilesDir(), id);
        drawChat(saved);
        queueArchivedCache(saved);
        updateNewChatButton();
        scrollToBottom();
    }

    private static void truncate(JSONArray a, int length) {
        while (a.length() > Math.max(0, length)) a.remove(a.length() - 1);
    }

    private android.graphics.drawable.GradientDrawable settingsCardBg() {
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setColor(SURFACE);
        gd.setCornerRadius(dp(14));
        gd.setStroke(dp(1), BORDER);
        return gd;
    }

    private android.graphics.drawable.GradientDrawable settingsInputBg() {
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setColor(0xFF0E0E15);
        gd.setCornerRadius(dp(10));
        gd.setStroke(dp(1), BORDER_STRONG);
        return gd;
    }

    private View settingsDivider() {
        View d = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.setMargins(dp(16), 0, dp(16), 0);
        d.setLayoutParams(lp);
        d.setBackgroundColor(BORDER);
        return d;
    }

    private TextView settingsSectionHeader(String title, boolean first) {
        TextView tv = new TextView(this);
        tv.setText(title.toUpperCase(java.util.Locale.US));
        tv.setTextColor(TEXT_MUTED);
        tv.setTextSize(11.5f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setLetterSpacing(0.08f);
        tv.setPadding(dp(6), first ? dp(4) : dp(18), dp(6), dp(8));
        return tv;
    }

    private LinearLayout settingsCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(settingsCardBg());
        return card;
    }


    /** Saves Face to face at once and starts or stops it; Room talk is switched off while it runs. */
    private void applyFaceToFaceNow(boolean on, String idText, String phones) {
        int chirpId = FaceToFaceStore.DEFAULT_CHIRP_ID;
        try {
            chirpId = Integer.parseInt(idText.trim());
        } catch (NumberFormatException ignored) {
        }
        FaceToFaceStore.save(this, on, chirpId, phones);
        if (on) {
            RoomTalkStore.Config rt = RoomTalkStore.load(this);
            if (rt.talkEnabled) {
                RoomTalkStore.saveSettings(this, rt.serverUrl, rt.roomSlug, rt.speakingName, rt.otherPhonesCsv,
                        false, rt.listenEnabled);
                if (roomTalk != null) roomTalk.refresh();
            }
        }
        if (faceToFace != null) faceToFace.refresh();
    }

    /** A row with a title, subtitle and badge that shows or hides {@code body} below it (the iPhone opens a page). */
    private void addSettingsFoldRow(LinearLayout parent, String title, String subtitle, String badge, LinearLayout body) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15f);
        textCol.addView(t);
        TextView sub = new TextView(this);
        sub.setText(subtitle);
        sub.setTextColor(TEXT_MUTED);
        sub.setTextSize(12.5f);
        sub.setPadding(0, dp(2), 0, 0);
        textCol.addView(sub);
        row.addView(textCol);
        TextView b = new TextView(this);
        b.setText(badge);
        b.setTextColor(LAVENDER);
        b.setTextSize(13f);
        b.setPadding(dp(8), 0, dp(6), 0);
        row.addView(b);
        final TextView chevron = new TextView(this);
        chevron.setText("\u203A");
        chevron.setTextColor(TEXT_MUTED);
        chevron.setTextSize(18f);
        row.addView(chevron);
        body.setVisibility(View.GONE);
        row.setOnClickListener(v -> {
            boolean open = body.getVisibility() != View.VISIBLE;
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            chevron.setRotation(open ? 90f : 0f);
        });
        parent.addView(row);
    }

    private android.widget.Switch addSettingsSwitchRow(LinearLayout card, String title, String subtitle, boolean checked, boolean withDivider) {
        if (withDivider) card.addView(settingsDivider());
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(14), dp(12));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, dp(12), 0);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15f);
        textCol.addView(t);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(subtitle);
            s.setTextColor(TEXT_MUTED);
            s.setTextSize(12.5f);
            s.setPadding(0, dp(2), 0, 0);
            textCol.addView(s);
        }

        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(checked);
        android.content.res.ColorStateList thumbColors = new android.content.res.ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{LAVENDER, 0xFF9894A8});
        android.content.res.ColorStateList trackColors = new android.content.res.ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{PURPLE, 0xFF2B2838});
        sw.setThumbTintList(thumbColors);
        sw.setTrackTintList(trackColors);

        row.addView(textCol);
        row.addView(sw);
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        card.addView(row);
        return sw;
    }

    /** slack_send: shows the message on a card. Nothing goes to Slack until the user taps Send there. */
    private AgentTools.Result slackSend(AgentTools.Call c) {
        String channel = SlackCore.channel(c.args.get("channel"));
        if (channel == null) return AgentTools.Result.refused("Give the Slack channel name, e.g. #team.");
        String text = SlackCore.sendText(c.args.get("text"));
        if (text == null) return AgentTools.Result.refused("Give the text to send.");
        slackCard = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Send to " + channel + " in Slack?")
                .setMessage(text)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Send", (d, w) -> new Thread(() -> {
                    String why = SlackConnection.send(getApplicationContext(), channel, text);
                    onUi(() -> {
                        if (destroyed) return;
                        android.widget.Toast.makeText(this, why == null ? "Sent to " + channel + " in Slack"
                                : "Not sent to Slack: " + why, android.widget.Toast.LENGTH_LONG).show();
                    });
                }, "slack-send").start())
                .show();
        return new AgentTools.Result("NOT sent yet: the message to " + channel + " is on a card; it goes to Slack only if the "
                + "user taps Send. Do not say it was sent.", "💬 Slack message to " + channel + ": tap Send to post it", false);
    }

    /** The tool calls already run since the user's last message (name and arguments). */
    private final java.util.List<String> chainCalls = new java.util.ArrayList<>();
    /** The service tool this request needs ("add_event", "slack_send"...), named to the model before its reply. */
    private String askedTool;
    /** The app itself ran this turn's Gmail search: the reply that reports it is not a claim without a call. */
    private boolean appRanTool;
    /** The line after the user's message that names the tool and today's date (sent, never saved or shown). */
    private String turnHint = "";
    /** The Slack card on screen, so a spoken "send it" or "cancel" answers it. */
    private AlertDialog slackCard;

    /**
     * A spoken answer while the Slack card is up: yes sends, no cancels, a word or two the app does not understand
     * keeps the card and asks again ("add it" was heard as "edit" on the Duo, 20 Dec 2026). A longer line is a new
     * request: the card goes and the line is sent. Logs the answer's shape only, never its words.
     */
    private boolean heardOnCard(String heard) {
        BridgesCore.Answer a = BridgesCore.reading(heard, "Send");
        android.util.Log.i("TensorFold", "voice on the Slack card: " + a + " (" + BridgesCore.shape(heard) + ")");
        if (a == BridgesCore.Answer.YES) {
            slackCard.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            voice.say("Sending.");
            return true;
        }
        if (a == BridgesCore.Answer.NO) {
            slackCard.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            voice.say("Cancelled.");
            return true;
        }
        if (heard.trim().split("\\s+").length <= 2) {
            android.util.Log.i("TensorFold", "card kept, the answer was not understood");
            voice.say("Say yes, or cancel.");
            return true;
        }
        slackCard.dismiss();
        return false;
    }

    /** The installed app with the first of these names that fits, as {its name, its package, its screen}, or null. */
    private String[] installedApp(java.util.List<String> names) {
        if (names.isEmpty()) return null;
        java.util.Map<String, String[]> apps = new java.util.HashMap<>();
        try {
            for (android.content.pm.ResolveInfo r : getPackageManager().queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                if (r.activityInfo.packageName.equals(getPackageName())) continue;
                String label = String.valueOf(r.loadLabel(getPackageManager()));
                apps.putIfAbsent(BridgesCore.appKey(label), new String[] {label, r.activityInfo.packageName, r.activityInfo.name});
            }
        } catch (RuntimeException ignored) {
            return null;   // the list could not be read: the model has the line
        }
        for (String name : names) {
            String key = BridgesCore.appKey(name);
            if (!key.isEmpty() && apps.containsKey(key)) return apps.get(key);
        }
        return null;
    }

    /** Starts exactly the launcher screen installedApp found, as a tap on its icon does. */
    private boolean openLauncher(String[] app) {
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(new android.content.ComponentName(app[1], app[2]))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** "Open Slack", "open my calendar": opens that app. Calendar is the phone's own calendar app. */
    private boolean openNamedApp(String target) {
        try {
            Intent i = "calendar".equals(target)
                    ? Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
                    : getPackageManager().getLaunchIntentForPackage(target);
            if (i == null) return false;
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The newest answer in this chat that names a day and a time, as add_event's arguments, or null. */
    private java.util.Map<String, String> chatEventArgs() {
        for (int i = history.length() - 1; i >= 0; i--) {
            JSONObject m = history.optJSONObject(i);
            if (m == null || !"assistant".equals(m.optString("role"))) continue;
            java.util.Map<String, String> args = BridgesCore.eventArgs(BridgesCore.plainReply(m.optString("content")), new java.util.Date(),
                    java.util.TimeZone.getDefault());
            if (args != null) return args;
        }
        return null;
    }

    /** The Settings rows of Gmail, Google Calendar and Google Drive (one Google connection), for their badges. */
    private final LinearLayout[] googleRows = new LinearLayout[3];
    /** Settings' Slack row, so its badge follows a connection made while Settings was open. */
    private LinearLayout slackRow;
    private static final String[] GOOGLE_TITLES = {"Gmail", CalendarCore.TITLE, DriveCore.TITLE};
    /** What each lets the model do, for the Premium dialog. */
    private static final String[] GOOGLE_CAN = {
            "search your Gmail and read single emails when you ask",
            "look up your Google Calendar events when you ask",
            "find your Google Drive files and read Docs, Sheets and text files when you ask"};
    private static final String[] GOOGLE_NOUN = {"mail goes", "events go", "documents go"};
    private static final String[] GOOGLE_WHAT = {
            "The model can search your Gmail and read single emails when you ask, for example "
                    + "\u201cWhat did the airline send me?\u201d. Access is read-only: it can never send, change or delete mail.\n\n"
                    + "Your phone talks to Google directly. Searches and the mails you open go from Google to this phone only, "
                    + "and the model reads them here. Nothing goes to ThinkOff. Chats you keep can contain parts of emails.",
            "The model can look up your Google Calendar events and open single events when you ask, for example "
                    + "\u201cWhat do I have on Tuesday?\u201d. Access is read-only: it can never add, change or delete events.\n\n"
                    + "Your phone talks to Google directly. The events go from Google to this phone only, and the model reads them "
                    + "here. Nothing goes to ThinkOff. Chats you keep can contain parts of events.",
            "The model can find your Google Drive files and read Google Docs, Google Sheets and text files when you ask, "
                    + "for example \u201cWhat does my budget sheet say for March?\u201d. Access is read-only: it can never change, "
                    + "share or delete files.\n\n"
                    + "Your phone talks to Google directly. Searches and the files you open go from Google to this phone only, "
                    + "and the model reads them here. Nothing goes to ThinkOff. Chats you keep can contain parts of documents."};
    private static final String GOOGLE_ALL = "Google cannot take back one permission alone, so Disconnect disconnects LocalFrontier "
            + "from Google: Gmail, Google Calendar and Google Drive all disconnect.";

    private boolean googleConnected(int which) {
        return which == 0 ? Gmail.connected(this) : which == 1 ? GoogleCalendar.connected(this) : GoogleDrive.connected(this);
    }

    private String googleEmail(int which) {
        return which == 0 ? Gmail.email(this) : which == 1 ? GoogleCalendar.email(this) : GoogleDrive.email(this);
    }

    private void googleConnect(int which, java.util.function.Consumer<String> done) {
        if (which == 0) Gmail.connect(this, done);
        else if (which == 1) GoogleCalendar.connect(this, done);
        else GoogleDrive.connect(this, done);
    }

    /** Ends the whole Google connection (all three): Google cannot take back one scope alone. */
    private void googleDisconnect(int which, Runnable done) {
        if (which == 0) Gmail.disconnect(this, done);
        else if (which == 1) GoogleCalendar.disconnect(this, done);
        else GoogleDrive.disconnect(this, done);
    }

    private String googleBadge(int which) {
        boolean on = googleConnected(which);
        return on && BridgeAccess.open(this) ? "On" : BridgeAccess.open(this) || on ? "Off" : "Premium";
    }

    private String googleAllBadge() {
        boolean any = googleConnected(0) || googleConnected(1) || googleConnected(2);
        return any && BridgeAccess.open(this) ? "On" : BridgeAccess.open(this) || any ? "Off" : "Premium";
    }

    private void setGoogleBadges() {
        setRowBadge(googleRows[0], googleAllBadge());
        setRowBadge(slackRow, slackBadge());
    }

    private String slackBadge() {
        return SlackConnection.usable(this) ? "On" : BridgeAccess.open(this) ? "Off" : "Premium";
    }

    /** "On" in green, anything else in lavender (21 Dec 2026: "show on switched in green"). */
    private static int badgeColor(String badge) { return "On".equals(badge) ? ON_GREEN : LAVENDER; }
    private static final int ON_GREEN = 0xFF99DD00;   // thinkoff_green_light, as in the Canvas colours

    private void setRowBadge(LinearLayout row, String badge) {
        if (row == null || row.getChildCount() < 2 || !(row.getChildAt(1) instanceof TextView)) return;
        TextView b = (TextView) row.getChildAt(1);
        b.setText(badge);
        b.setTextColor(badgeColor(badge));
    }

    /**
     * The one Google row's sheet: Connect asks Google once for Gmail, Calendar and Drive (all read-only; Google's page
     * lets the user untick any); when connected, it says which are on and can connect the rest or disconnect all.
     */
    private void showGoogleAll() {
        if (!BridgeAccess.open(this)) { showGoogle(0); return; }
        java.util.List<String> on = new java.util.ArrayList<>(), missing = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) (googleConnected(i) ? on : missing).add(GOOGLE_TITLES[i]);
        String email = "";
        for (int i = 0; i < 3 && email.isEmpty(); i++) if (googleConnected(i)) email = googleEmail(i);
        String tools = getPreferences(0).getBoolean(AgentTools.PREF, true) ? ""
                : "\n\nPhone tools are off, so the model cannot use Google. Switch them on above.";
        String what = "The model can search your mail, look up your calendar events and find your documents when you ask. "
                + "Access is read-only: it can never send, change or delete anything. Your data goes from Google to this "
                + "phone only; nothing goes to ThinkOff.";
        java.util.function.Consumer<String> done = err -> {
            setGoogleBadges();
            String now = "";
            for (int i = 0; i < 3 && now.isEmpty(); i++) if (googleConnected(i)) now = googleEmail(i);
            Toast.makeText(this, err != null ? err : "Google connected" + (now.isEmpty() ? "" : ": " + now), Toast.LENGTH_LONG).show();
        };
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert);
        if (on.isEmpty()) {
            b.setTitle("Google (read-only)")
                    .setMessage(what + "\n\nConnect asks Google once for Gmail, Calendar and Drive. Google's page lets you untick any you don't want." + tools)
                    .setPositiveButton("Connect", (d, w) -> Gmail.connectAll(this, done))
                    .setNegativeButton("Not now", null);
        } else {
            b.setTitle("Google is on")
                    .setMessage("Connected" + (email.isEmpty() ? "" : " as " + email) + ": " + GoogleText.names(on) + ".\n\n" + what + tools)
                    .setPositiveButton("Close", null)
                    .setNegativeButton("Disconnect", (d, w) -> googleDisconnect(0, () -> {
                        setGoogleBadges();
                        Toast.makeText(this, "Google disconnected.", Toast.LENGTH_SHORT).show();
                    }));
            if (!missing.isEmpty()) b.setNeutralButton("Add " + GoogleText.names(missing), (d, w) -> Gmail.connectAll(this, done));
        }
        b.show();
    }

    /**
     * The Settings sheet of Gmail (0), Google Calendar (1) or Google Drive (2): what read-only access means, then
     * Connect (Google's own screen, only this one's permission, on the account already connected) or Disconnect.
     */
    private void showGoogle(int which) {
        String title = GOOGLE_TITLES[which];
        boolean on = googleConnected(which);
        int others = 0;
        for (int i = 0; i < 3; i++) if (i != which && googleConnected(i)) others++;
        final boolean all = others > 0;
        Runnable disconnect = () -> googleDisconnect(which, () -> {
            setGoogleBadges();
            Toast.makeText(this, all ? "Google disconnected: Gmail, Google Calendar and Google Drive." : title + " disconnected.",
                    Toast.LENGTH_SHORT).show();
        });
        if (!BridgeAccess.open(this)) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(title + " is part of Premium")
                    .setMessage("With Premium, the model can " + GOOGLE_CAN[which] + ". "
                            + "Access is read-only, and your " + GOOGLE_NOUN[which] + " from Google to this phone only."
                            + (on ? "\n\nYour " + title + " stays connected and works again once Premium is active." + (all ? "\n\n" + GOOGLE_ALL : "") : ""))
                    .setPositiveButton("See Premium", (d, w) -> Premium.show(this))
                    .setNegativeButton(on ? (all ? "Disconnect Google" : "Disconnect " + title) : "Not now", (d, w) -> {
                        if (on) disconnect.run();
                    })
                    .show();
            return;
        }
        String email = googleEmail(which);
        String head = on ? "Connected" + (email.isEmpty() ? "" : " as " + email) + ".\n\n"
                : all && !email.isEmpty() ? "Connect adds " + title + " to the Google account " + email + ".\n\n" : "";
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(on ? title + " is on" : title + " (read-only)")
                .setMessage(head + GOOGLE_WHAT[which] + (on && all ? "\n\n" + GOOGLE_ALL : "")
                        + (getPreferences(0).getBoolean(AgentTools.PREF, true) ? "" : "\n\nPhone tools are off, so the model cannot use " + title + ". Switch them on above."));
        if (on) {
            b.setPositiveButton("Close", null).setNegativeButton(all ? "Disconnect all" : "Disconnect", (d, w) -> disconnect.run());
        } else {
            java.util.List<String> missing = new java.util.ArrayList<>();
            for (int i = 0; i < 3; i++) if (!googleConnected(i)) missing.add(GOOGLE_TITLES[i]);
            java.util.function.Consumer<String> one = err -> {
                if (err == null) {
                    setGoogleBadges();
                    String now = googleEmail(which);
                    Toast.makeText(this, title + " connected" + (now.isEmpty() ? "" : ": " + now), Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                }
            };
            if (missing.size() > 1) {
                // One Google screen for all of them; Google's screen lets the user untick any.
                String names = GoogleText.names(missing);
                b.setMessage(head + GOOGLE_WHAT[which] + "\n\nConnect all asks Google once for " + names
                        + " (all read-only). Google's page lets you untick any you don't want."
                        + (getPreferences(0).getBoolean(AgentTools.PREF, true) ? "" : "\n\nPhone tools are off, so the model cannot use " + title + ". Switch them on above."));
                b.setPositiveButton("Connect all", (d, w) -> Gmail.connectAll(this, err -> {
                    setGoogleBadges();
                    String now = googleEmail(which);
                    Toast.makeText(this, err != null ? err : names + " connected" + (now.isEmpty() ? "" : ": " + now), Toast.LENGTH_LONG).show();
                })).setNeutralButton("Only " + title, (d, w) -> googleConnect(which, one)).setNegativeButton("Not now", null);
            } else {
                b.setPositiveButton("Connect " + title, (d, w) -> googleConnect(which, one)).setNegativeButton("Not now", null);
            }
        }
        b.show();
    }

    /** Outlook's Settings sheet: read-only mail & calendar via Microsoft Graph PKCE OAuth. */
    private void showOutlook(LinearLayout row) {
        if (!BridgeAccess.open(this)) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Outlook is part of Premium")
                    .setMessage("With Premium, the model can search your Outlook mail and read upcoming calendar events when you ask. "
                            + "Access is read-only, and your data goes from Microsoft to this phone only."
                            + (Outlook.connected(this) ? "\n\nYour Outlook stays connected and works again once Premium is active." : ""))
                    .setPositiveButton("See Premium", (d, w) -> Premium.show(this))
                    .setNegativeButton(Outlook.connected(this) ? "Disconnect Outlook" : "Not now", (d, w) -> {
                        if (Outlook.connected(this)) Outlook.disconnect(this, () -> Toast.makeText(this, "Outlook disconnected.", Toast.LENGTH_SHORT).show());
                    })
                    .show();
            return;
        }
        boolean on = Outlook.connected(this);
        String what = "The model can search your Outlook mail, read single messages, and check upcoming calendar events when you ask. "
                + "Access is read-only: it can never send, change or delete mail or events.\n\n"
                + "Your phone talks directly to Microsoft Graph. Tokens stay encrypted on this phone; nothing goes to ThinkOff.";
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(on ? "Outlook is on" : "Outlook (read-only)")
                .setMessage((on ? "Connected" + (Outlook.email(this).isEmpty() ? "" : " as " + Outlook.email(this)) + ".\n\n" : "") + what
                        + (getPreferences(0).getBoolean(AgentTools.PREF, true) ? "" : "\n\nPhone tools are off, so the model cannot use Outlook. Switch them on above."));
        java.util.function.Consumer<String> badge = text -> {
            if (row.getChildCount() > 1 && row.getChildAt(1) instanceof TextView) ((TextView) row.getChildAt(1)).setText(text);
        };
        if (on) {
            b.setPositiveButton("Close", null)
                    .setNeutralButton("Microsoft permissions", (d, w) -> {
                        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                                .setTitle("Microsoft app permissions")
                                .setItems(new String[]{"Personal Microsoft account", "Work or school account"}, (dd, which) -> {
                                    String url = which == 0 ? "https://account.live.com/consent/Manage" : "https://myapps.microsoft.com";
                                    try {
                                        startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)));
                                    } catch (Exception ignored) {}
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    })
                    .setNegativeButton("Disconnect", (d, w) ->
                            Outlook.disconnect(this, () -> {
                                badge.accept("Off");
                                Toast.makeText(this, "Outlook disconnected. You can also revoke consent in Microsoft app permissions.", Toast.LENGTH_LONG).show();
                            }));
        } else {
            EditText clientInput = null;
            if (!Outlook.builtInClientId(this)) {
                clientInput = new EditText(this);
                clientInput.setHint("Microsoft App (Client) ID");
                clientInput.setSingleLine(true);
                clientInput.setText(Outlook.clientId(this));
                b.setView(clientInput);
            }
            final EditText inputRef = clientInput;
            b.setPositiveButton("Connect Outlook", (d, w) -> {
                String cid = inputRef == null ? "" : inputRef.getText().toString().trim();
                Outlook.connect(this, cid, err -> {
                    if (err == null) {
                        badge.accept("On");
                        Toast.makeText(this, "Outlook connected" + (Outlook.email(this).isEmpty() ? "" : ": " + Outlook.email(this)), Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                    }
                });
            }).setNegativeButton("Not now", null);
        }
        b.show();
    }

    private LinearLayout expandableSettings(LinearLayout card, String title, String subtitle) {
        LinearLayout row = addSettingsActionRow(card, title, subtitle, null, Color.WHITE, true);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(View.GONE);
        card.addView(panel);
        row.setFocusable(true);
        row.setOnClickListener(v -> {
            boolean open = panel.getVisibility() != View.VISIBLE;
            panel.setVisibility(open ? View.VISIBLE : View.GONE);
            ((TextView) row.getChildAt(row.getChildCount() - 1)).setText(open ? "⌄" : "›");
        });
        return panel;
    }

    private void showFontsSettings() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(0, dp(4), 0, dp(8));
        for (ChatFonts.Role role : ChatFonts.Role.values()) {
            LinearLayout row = addSettingsActionRow(panel, role.title, role.help,
                    ChatFonts.summary(this, role), Color.WHITE, panel.getChildCount() > 0);
            row.setOnClickListener(v -> showFontRoleSettings(role));
        }
        panel.addView(settingsDivider());
        TextView phosphorHead = new TextView(this);
        phosphorHead.setText("Phosphor fade (streaming style)");
        phosphorHead.setTextColor(TEXT_SOFT);
        phosphorHead.setTextSize(13f);
        phosphorHead.setPadding(dp(16), dp(10), dp(16), dp(4));
        panel.addView(phosphorHead);
        TextView phosphorHelp = new TextView(this);
        phosphorHelp.setText("Uses your Assistant and Thinking colors. 100% matches xscreensaver's brightest and dimmest scale.");
        phosphorHelp.setTextColor(TEXT_MUTED);
        phosphorHelp.setTextSize(12f);
        phosphorHelp.setPadding(dp(16), 0, dp(16), dp(8));
        panel.addView(phosphorHelp);
        float[] scales = {PhosphorPalette.brightScale(this), PhosphorPalette.dimScale(this)};
        LinearLayout brightRow = addSettingsActionRow(panel, "Phosphor brightest",
                "Peak flare at each new character", PhosphorPalette.SCALE_LABELS[PhosphorPalette.scaleChoiceIndex(scales[0])],
                Color.WHITE, true);
        brightRow.setOnClickListener(v -> pickPhosphorScale("Phosphor brightest", scales[0], scale -> {
            PhosphorPalette.saveBrightScale(this, scale);
            scales[0] = scale;
            ((TextView) brightRow.getChildAt(1)).setText(PhosphorPalette.SCALE_LABELS[PhosphorPalette.scaleChoiceIndex(scale)]);
        }));
        LinearLayout dimRow = addSettingsActionRow(panel, "Phosphor dimmest",
                "How far the fade settles toward black", PhosphorPalette.SCALE_LABELS[PhosphorPalette.scaleChoiceIndex(scales[1])],
                Color.WHITE, true);
        dimRow.setOnClickListener(v -> pickPhosphorScale("Phosphor dimmest", scales[1], scale -> {
            PhosphorPalette.saveDimScale(this, scale);
            scales[1] = scale;
            ((TextView) dimRow.getChildAt(1)).setText(PhosphorPalette.SCALE_LABELS[PhosphorPalette.scaleChoiceIndex(scale)]);
        }));
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Fonts")
                .setView(scrolling(panel))
                .setPositiveButton("Done", null)
                .show();
    }

    private void pickPhosphorScale(String title, float current, java.util.function.Consumer<Float> save) {
        int selected = PhosphorPalette.scaleChoiceIndex(current);
        new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(PhosphorPalette.SCALE_LABELS, selected, (d, i) -> {
                    save.accept(PhosphorPalette.SCALE_CHOICES[i]);
                    d.dismiss();
                }).setNegativeButton("Cancel", null).show();
    }

    private void showFontRoleSettings(ChatFonts.Role role) {
        ChatFonts.Look look = ChatFonts.read(this, role);
        int colorIdx = ChatFonts.colorChoiceIndex(EngineSetup.prefs(this).getInt(
                "font_" + role.name().toLowerCase(java.util.Locale.ROOT) + "_color", 0));
        int sizeIdx = ChatFonts.sizeChoiceIndex(EngineSetup.prefs(this).getFloat(
                "font_" + role.name().toLowerCase(java.util.Locale.ROOT) + "_size_sp", 0f));
        int familyIdx = ChatFonts.familyChoiceIndex(EngineSetup.prefs(this).getInt(
                "font_" + role.name().toLowerCase(java.util.Locale.ROOT) + "_family", -1));
        boolean[] bold = {look.bold}, italic = {look.italic}, underline = {look.underline};
        String[] items = {
                "Color: " + ChatFonts.COLOR_LABELS[colorIdx],
                "Size: " + ChatFonts.SIZE_LABELS[sizeIdx],
                "Family: " + ChatFonts.FAMILY_LABELS[familyIdx],
                (bold[0] ? "✓ " : "") + "Bold",
                (italic[0] ? "✓ " : "") + "Italic",
                (underline[0] ? "✓ " : "") + "Underline",
                "Reset to default",
        };
        Runnable refresh = () -> showFontRoleSettings(role);
        new AlertDialog.Builder(this).setTitle(role.title).setItems(items, (d, which) -> {
            switch (which) {
                case 0:
                    new AlertDialog.Builder(this).setTitle("Color")
                            .setSingleChoiceItems(ChatFonts.COLOR_LABELS, colorIdx, (picker, i) -> {
                                ChatFonts.save(this, role, i, sizeIdx, familyIdx, bold[0], italic[0], underline[0]);
                                picker.dismiss();
                                refresh.run();
                            }).setNegativeButton("Cancel", null).show();
                    break;
                case 1:
                    new AlertDialog.Builder(this).setTitle("Size (sp)")
                            .setSingleChoiceItems(ChatFonts.SIZE_LABELS, sizeIdx, (picker, i) -> {
                                ChatFonts.save(this, role, colorIdx, i, familyIdx, bold[0], italic[0], underline[0]);
                                picker.dismiss();
                                refresh.run();
                            }).setNegativeButton("Cancel", null).show();
                    break;
                case 2:
                    new AlertDialog.Builder(this).setTitle("Family")
                            .setSingleChoiceItems(ChatFonts.FAMILY_LABELS, familyIdx, (picker, i) -> {
                                ChatFonts.save(this, role, colorIdx, sizeIdx, i, bold[0], italic[0], underline[0]);
                                picker.dismiss();
                                refresh.run();
                            }).setNegativeButton("Cancel", null).show();
                    break;
                case 3:
                    ChatFonts.save(this, role, colorIdx, sizeIdx, familyIdx, !bold[0], italic[0], underline[0]);
                    refresh.run();
                    break;
                case 4:
                    ChatFonts.save(this, role, colorIdx, sizeIdx, familyIdx, bold[0], !italic[0], underline[0]);
                    refresh.run();
                    break;
                case 5:
                    ChatFonts.save(this, role, colorIdx, sizeIdx, familyIdx, bold[0], italic[0], !underline[0]);
                    refresh.run();
                    break;
                case 6:
                    ChatFonts.reset(this, role);
                    refresh.run();
                    break;
                default: break;
            }
        }).setNegativeButton("Close", null).show();
    }

    private void addCalloOptions(LinearLayout card, ChatOptions options) {
        LinearLayout panel = expandableSettings(card, "Callo tuning", "Confidence thresholds and retry budgets");
        for (ChatOptions.Callo key : ChatOptions.Callo.values()) {
            String[] labels = new String[key.values.length];
            int selected = 0;
            for (int i = 0; i < labels.length; i++) {
                labels[i] = key.label(key.values[i]);
                if (key.values[i] == options.get(key)) selected = i;
            }
            optionRow(panel, key.title, key.help, labels, selected, i -> options.callo.put(key, key.values[i]));
        }
    }

    private void addChatOptions(LinearLayout card, ChatOptions options, android.widget.Switch coder, Runnable updateNotice,
            String[] pendingEffort) {
        LinearLayout panel = expandableSettings(card, "Chat & coding options",
                "Streaming style, tool calls, thinking and limits");
        optionRow(panel, "Streaming style", "Live shows new text immediately. Smooth evens out bursts. Phosphor (default) is the xscreensaver-style green terminal fade.",
                new String[]{"Live", "Smooth", "Phosphor"}, options.style.ordinal(),
                i -> options.style = ChatOptions.Style.values()[i]);
        optionRow(panel, "Tool display", "Raw shows compact arguments and the stored result without reformatting.",
                new String[]{"Formatted", "Raw"}, options.rawTools ? 1 : 0, i -> options.rawTools = i == 1);
        addSettingsSwitchRow(panel, "Expand tool calls", "Open new and restored calls with arguments and results visible.",
                options.expandTools, true).setOnCheckedChangeListener((v, checked) -> options.expandTools = checked);
        String[] effortLabels = efforts();
        int effortIndex = Math.max(0, java.util.Arrays.asList(effortLabels).indexOf(pendingEffort[0]));
        optionRow(panel, "Effort", "Default follows the model. Qwen4 starts at High. Off turns thinking off.",
                effortLabels, effortIndex, i -> pendingEffort[0] = effortLabels[i]);
        optionRow(panel, "Thinking trace", "Show, collapse, or hide Qwen4's separate reasoning trace.",
                new String[]{"Hidden", "Collapsed initially", "Expanded initially"},
                options.thinkingDisplay.ordinal(), i -> options.thinkingDisplay = ChatOptions.ThinkingDisplay.values()[i]);
        numberRow(panel, "Thinking safety limit", "Stop a thought that runs on too long, then retry once with thinking disabled.",
                ChatOptions.THINKING_LIMITS, options.thinkingLimit, true, n -> options.thinkingLimit = n);
        addSettingsSwitchRow(panel, "Continue after a thinking stop",
                "After stopping repeated or overlong reasoning, send one fresh turn with thinking disabled.",
                options.continueAfterLoop, true).setOnCheckedChangeListener((v, checked) -> options.continueAfterLoop = checked);
        optionRow(panel, "Repetition guard", "Standard stops three identical long blocks in thinking. Strict stops two. Tool permissions and call limits still apply.",
                new String[]{"Off", "Standard", "Strict"}, options.guard.ordinal(),
                i -> options.guard = ChatOptions.Guard.values()[i]);
        numberRow(panel, "Maximum repeated block", "Characters in one repeated block of thinking.",
                ChatOptions.PATTERNS, options.pattern, false, n -> options.pattern = n);
        numberRow(panel, "MCP calls per request", "Shared by chat and coder. Includes searches and tool lists.",
                ChatOptions.CALLS, options.calls, false, n -> options.calls = n);

        LinearLayout limits = new LinearLayout(this);
        limits.setOrientation(LinearLayout.VERTICAL);
        panel.addView(limits);
        fillLimitRows(limits, options);
        coder.setOnCheckedChangeListener((v, checked) -> {
            ChatOptions next = ChatOptions.read(getPreferences(0), checked);
            options.coder = next.coder;
            options.context = next.context;
            options.input = next.input;
            options.reply = next.reply;
            fillLimitRows(limits, options);
            String effortFallback = EngineSetup.defaultEffort(ChatActivity.this);
            pendingEffort[0] = getPreferences(0).getString(
                    "reasoning." + ModelSpec.current(ChatActivity.this).id + (checked ? ".coder" : ".chat"),
                    effortFallback);
            updateNotice.run();
        });
    }

    private void fillLimitRows(LinearLayout limits, ChatOptions options) {
        limits.removeAllViews();
        TextView preview = new TextView(this);
        preview.setTextColor(TEXT_SOFT);
        preview.setPadding(dp(16), dp(10), dp(16), dp(12));
        Runnable update = () -> preview.setText(String.format(java.util.Locale.getDefault(),
                "%s · %,d prompt tokens and %,d reply tokens. Context %,d.",
                options.coder ? "Coder" : "Chat",
                options.promptBudget(options.replyLimit()), options.replyLimit(), options.context));
        numberRow(limits, "Context window", "Shared by input and output. Larger windows use more memory. A change reloads the model on the next turn.",
                ChatOptions.contexts(options.coder), options.context, true, n -> { options.context = n; update.run(); });
        numberRow(limits, "Prompt limit", options.coder
                        ? "Auto uses the space left after reserving the reply. Older turns drop out first."
                        : "Auto keeps the old chat prompt cap of 1792 tokens. Raise it to remember more, at the cost of memory.",
                ChatOptions.inputs(options.coder), options.input, true, n -> { options.input = n; update.run(); });
        numberRow(limits, "Reply limit", options.coder
                        ? "Auto reserves a quarter of the context. At least 8K stays available for input and formatting."
                        : "Auto keeps the old chat reply of 768 tokens.",
                ChatOptions.replies(options.coder), options.reply, true, n -> { options.reply = n; update.run(); });
        limits.addView(preview);
        update.run();
    }

    private void numberRow(LinearLayout panel, String title, String description, int[] values,
            int value, boolean tokens, java.util.function.IntConsumer change) {
        String[] labels = new String[values.length];
        int selected = 0;
        for (int i = 0; i < values.length; i++) {
            int n = values[i];
            labels[i] = tokens ? ChatOptions.tokenLabel(n) : Integer.toString(n);
            if (n == value) selected = i;
        }
        optionRow(panel, title, description, labels, selected, i -> change.accept(values[i]));
    }

    private void optionRow(LinearLayout panel, String title, String description, String[] labels,
            int initial, java.util.function.IntConsumer change) {
        LinearLayout row = addSettingsActionRow(panel, title, description, labels[initial], Color.WHITE, true);
        TextView value = (TextView) row.getChildAt(1);
        row.setFocusable(true);
        row.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(labels, java.util.Arrays.asList(labels).indexOf(value.getText().toString()), (picker, i) -> {
                    change.accept(i);
                    value.setText(labels[i]);
                    picker.dismiss();
                }).setNegativeButton("Cancel", null).show());
    }

    private LinearLayout addSettingsActionRow(LinearLayout card, String title, String subtitle, String badge, int titleColor, boolean withDivider) {
        if (withDivider) card.addView(settingsDivider());
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(14), dp(12));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, dp(10), 0);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(titleColor);
        t.setTextSize(15f);
        textCol.addView(t);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(subtitle);
            s.setTextColor(TEXT_MUTED);
            s.setTextSize(12.5f);
            s.setPadding(0, dp(2), 0, 0);
            textCol.addView(s);
        }

        row.addView(textCol);

        if (badge != null && !badge.isEmpty()) {
            TextView b = new TextView(this);
            b.setText(badge);
            b.setTextColor(badgeColor(badge));
            b.setTextSize(13f);
            b.setPadding(0, 0, dp(6), 0);
            row.addView(b);
        }

        TextView chev = new TextView(this);
        chev.setText("›");
        chev.setTextColor(TEXT_DIM);
        chev.setTextSize(19f);
        row.addView(chev);

        card.addView(row);
        return row;
    }

    /** One accessibility node; every child still forwards taps to the same action. */
    private void wireSettingsActionRow(LinearLayout row, String label, View.OnClickListener listener) {
        row.setContentDescription(label);
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(listener);
        wireSettingsActionChildren(row, listener);
    }

    private void wireSettingsActionChildren(android.view.ViewGroup group, View.OnClickListener listener) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            child.setClickable(true);
            child.setFocusable(true);
            child.setOnClickListener(listener);
            androidx.core.view.ViewCompat.setImportantForAccessibility(
                    child, androidx.core.view.ViewCompat.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (child instanceof android.view.ViewGroup) {
                wireSettingsActionChildren((android.view.ViewGroup) child, listener);
            }
        }
    }

    private EditText styleSettingsInput(EditText et) {
        et.setTextColor(Color.WHITE);
        et.setHintTextColor(TEXT_DIM);
        et.setTextSize(14f);
        et.setBackground(settingsInputBg());
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        return et;
    }

    /** Instrumented tests: same entry point as the MCP servers settings row. */
    void openMcpServersFromSettingsSheet() {
        android.app.Dialog sheet = voiceSettingsSheet;
        if (sheet != null && sheet.isShowing()) new McpSettings(this).show(sheet);
    }

    private void showVoiceSettings() {
        if (busy) {
            Toast.makeText(this, "Wait for generation to finish before changing settings", Toast.LENGTH_SHORT).show();
            return;
        }
        voice.stop();

        final android.app.Dialog dialog = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar);
        voiceSettingsSheet = dialog;
        dialog.setOnDismissListener(d -> voiceSettingsSheet = null);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // Top bar: Cancel | Settings | Save
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(SURFACE);
        topBar.setPadding(dp(16), dp(14), dp(16), dp(14));

        TextView cancelBtn = new TextView(this);
        cancelBtn.setText("Cancel");
        cancelBtn.setTextColor(TEXT_MUTED);
        cancelBtn.setTextSize(15f);
        cancelBtn.setPadding(dp(4), dp(6), dp(12), dp(6));
        cancelBtn.setOnClickListener(v -> dialog.dismiss());

        TextView headerTitle = new TextView(this);
        headerTitle.setText("Settings");
        headerTitle.setContentDescription("Settings. Changes apply when you tap Save");
        headerTitle.setTextColor(Color.WHITE);
        headerTitle.setTextSize(17.5f);
        headerTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        headerTitle.setGravity(android.view.Gravity.CENTER);
        headerTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView saveBtn = new TextView(this);
        saveBtn.setText("Save");
        saveBtn.setContentDescription("Save settings");
        saveBtn.setTextColor(Color.WHITE);
        saveBtn.setTextSize(14.5f);
        saveBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        android.graphics.drawable.GradientDrawable saveBg = new android.graphics.drawable.GradientDrawable();
        saveBg.setColor(PURPLE);
        saveBg.setCornerRadius(dp(18));
        saveBtn.setBackground(saveBg);
        saveBtn.setPadding(dp(16), dp(7), dp(16), dp(7));

        topBar.addView(cancelBtn);
        topBar.addView(headerTitle);
        topBar.addView(saveBtn);
        topBar.setOnApplyWindowInsetsListener((v, insets) -> {
            int topInset = insets.getSystemWindowInsetTop();
            v.setPadding(dp(16), topInset + dp(12), dp(16), dp(12));
            return insets;
        });
        root.addView(topBar);

        View topDivider = new View(this);
        topDivider.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        topDivider.setBackgroundColor(BORDER);
        root.addView(topDivider);
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(16), dp(12), dp(16), dp(28));

        TextView saveHint = new TextView(this);
        saveHint.setText("Changes apply when you tap Save.");
        saveHint.setTextColor(TEXT_MUTED);
        saveHint.setTextSize(13f);
        saveHint.setPadding(dp(4), 0, dp(4), dp(10));
        fields.addView(saveHint);

        // ── SECTION 1: MODEL & PERFORMANCE ───────────────────────────────────
        fields.addView(settingsSectionHeader("Model & Performance", true));
        LinearLayout modelCard = settingsCard();
        LinearLayout tuning = settingsCard();
        final int initialMode = EngineSetup.mode(this);
        final int[] selectedMode = {initialMode};
        LinearLayout modeRow = addSettingsActionRow(tuning, "Qwen4 decoding",
                "Select how many experts to use per token. Changing modes starts a new chat.",
                EngineSetup.MODE_NAMES[initialMode], Color.WHITE, false);
        modeRow.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                .setTitle("Qwen4 decoding")
                .setSingleChoiceItems(new String[]{
                        "Adaptive · 4–8 experts (default)",
                        "Performance · 4 experts, may reduce accuracy",
                        "Maximum fidelity · all 8 experts"
                }, selectedMode[0], (picker, i) -> {
                    selectedMode[0] = i;
                    ((TextView) modeRow.getChildAt(1)).setText(EngineSetup.MODE_NAMES[i]);
                    picker.dismiss();
                }).setNegativeButton("Cancel", null).show());

        final android.widget.Switch calloBox = addSettingsSwitchRow(modelCard, "Callo quick answers",
                "Answer simple questions and read test results faster.",
                getPreferences(0).getBoolean(CalloTurn.PREF,true), true);
        final android.widget.Switch reasonBox = addSettingsSwitchRow(modelCard, "Callo reasoning",
                "Give uncertain quick answers a second look.",
                getPreferences(0).getBoolean(CalloTurn.REASON,true), true);
        TextView calloNotice = new TextView(this);
        calloNotice.setTextColor(0xffffd191);
        calloNotice.setPadding(dp(16), 0, dp(16), dp(12));
        calloNotice.setText("Unusual combination. Callo can answer simple requests directly, so some coding replies may skip Qwen4 thinking.");
        calloNotice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        modelCard.addView(calloNotice);
        LinearLayout modelRow = addSettingsActionRow(modelCard, "Model", "Switch, download, or delete models",
                ModelSpec.current(this).label, Color.WHITE, false);
        modelRow.setOnClickListener(v -> showModelSwitcher());

        final int initialDenseContext = EngineSetup.denseContextTokens(this);
        final int[] selectedDenseContext = {initialDenseContext};
        if (ModelSpec.current(this).usesDenseContext() && EngineSetup.DENSE_CONTEXT_CHOICES.length > 1) {
            LinearLayout denseContextRow = addSettingsActionRow(modelCard, "Dense model context",
                    "Longer context uses more memory. Available memory is checked before loading.",
                    EngineSetup.DENSE_CONTEXT_LABELS[EngineSetup.denseContextIndex(initialDenseContext)], Color.WHITE, true);
            denseContextRow.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                    .setTitle("Dense model context")
                    .setSingleChoiceItems(EngineSetup.DENSE_CONTEXT_LABELS,
                            EngineSetup.denseContextIndex(selectedDenseContext[0]), (picker, i) -> {
                                selectedDenseContext[0] = EngineSetup.DENSE_CONTEXT_CHOICES[i];
                                ((TextView) denseContextRow.getChildAt(1)).setText(EngineSetup.DENSE_CONTEXT_LABELS[i]);
                                picker.dismiss();
                            }).setNegativeButton("Cancel", null).show());
        }

        LinearLayout listRow = addSettingsActionRow(modelCard, "Model list address", "Add a model from someone else's list",
                ModelList.addedAddress(this) == null ? "None" : "Added", Color.WHITE, true);
        listRow.setOnClickListener(v -> showModelListAddress(listRow));

        final android.widget.Switch fastBox = addSettingsSwitchRow(modelCard,
                "Fast Mode",
                "Faster replies with a possible loss of accuracy.",
                fastModeOn(), true);

        final android.widget.Switch coderBox = addSettingsSwitchRow(modelCard,
                "Coder mode",
                ModelSpec.current(this).isQwen4() ? "Coding instructions, thinking on, and the large session unless you override the limits." : "Available with Qwen4. Your Qwen4 preference is saved.",
                getPreferences(0).getBoolean("coder_mode", false), true);
        coderBox.setEnabled(ModelSpec.current(this).isQwen4());
        Runnable updateNotice = () -> calloNotice.setVisibility(calloBox.isChecked() && coderBox.isChecked()
                ? View.VISIBLE : View.GONE);
        updateNotice.run();
        calloBox.setOnCheckedChangeListener((v, checked) -> updateNotice.run());
        ChatOptions options = ChatOptions.read(getPreferences(0), coderMode());
        int previousContext = options.context;
        final String[] pendingEffort = {selectedEffort()};
        addChatOptions(modelCard, options, coderBox, updateNotice, pendingEffort);

        final android.widget.Switch packBox = addSettingsSwitchRow(tuning,
                "Packed experts",
                "10.4 GB contiguous file for faster Fast Mode (needs 12 GB free; off deletes it)",
                EngineSetup.packOn(this), true);

        // Expert cache MB input inside the Model card
        tuning.addView(settingsDivider());
        LinearLayout cacheRow = new LinearLayout(this);
        cacheRow.setOrientation(LinearLayout.HORIZONTAL);
        cacheRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        cacheRow.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout cacheText = new LinearLayout(this);
        cacheText.setOrientation(LinearLayout.VERTICAL);
        cacheText.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        cacheText.setPadding(0, 0, dp(12), 0);
        TextView cacheTitle = new TextView(this);
        cacheTitle.setText("Expert cache (MiB)");
        cacheTitle.setTextColor(Color.WHITE);
        cacheTitle.setTextSize(15f);
        TextView cacheSub = new TextView(this);
        cacheSub.setText(EngineSetup.npuChipKnown() && ModelSpec.current(this)==ModelSpec.QWEN4
                ? "0 = automatic. Fast mode uses 512 MiB for experts and up to 512 MiB for shared prompts. Larger expert settings reduce prompt storage."
                : "0 = automatic · try 512–1280 on 8 GB phones");
        cacheSub.setTextColor(TEXT_MUTED);
        cacheSub.setTextSize(12.5f);
        cacheSub.setPadding(0, dp(2), 0, 0);
        cacheText.addView(cacheTitle);
        cacheText.addView(cacheSub);

        final EditText cacheEdit = styleSettingsInput(new EditText(this));
        cacheEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        cacheEdit.setGravity(android.view.Gravity.CENTER);
        cacheEdit.setText(String.valueOf(getPreferences(0).getInt("expert_cache_mb", 0)));
        cacheEdit.setLayoutParams(new LinearLayout.LayoutParams(dp(84), LinearLayout.LayoutParams.WRAP_CONTENT));
        cacheRow.addView(cacheText);
        cacheRow.addView(cacheEdit);
        tuning.addView(cacheRow);
        final android.widget.Switch memorySaverBox = addSettingsSwitchRow(tuning,
                "Memory Saver",
                "In Auto mode, keep about 1 GiB fewer experts cached (minimum 512 MiB).",
                getPreferences(0).getBoolean("expert_cache_memory_saver", false), true);
        fields.addView(modelCard);

        // ── SECTION 2: CAPABILITIES & CONNECT ────────────────────────────────
        fields.addView(settingsSectionHeader("Capabilities & Connect", false));
        LinearLayout capCard = settingsCard();

        LinearLayout mcpRow = addSettingsActionRow(capCard, "MCP servers",
                "Add a server or enable a tool for new chats. Works independently of Phone tools.",
                null, LAVENDER, false);
        mcpRow.setTag("mcp_settings_row");
        View.OnClickListener openMcp = v -> new McpSettings(this).show(dialog);
        wireSettingsActionRow(mcpRow, "MCP servers", openMcp);
        final android.widget.Switch toolsBox = addSettingsSwitchRow(capCard,
                "Phone tools",
                "Timer, alarm, calendar, messages, notes (confirmed in each app; ~140 prompt tokens)",
                getPreferences(0).getBoolean(AgentTools.PREF, true), false);

        // Control my phone (control edition only): off by default; the accessibility service is the user's to allow.
        final android.widget.Switch phoneBox = PhoneControl.EDITION ? addSettingsSwitchRow(capCard,
                "Control my phone",
                "The model reads the screen and taps in other apps. Asks before sending, calling, paying, deleting. Needs Phone tools on",
                PhoneControl.enabled(this), true) : null;
        if (PhoneControl.EDITION) {
            LinearLayout phoneRow = addSettingsActionRow(capCard, "Phone control: how it works",
                    PhoneControl.serviceOn() ? "Accessibility service is on" : "Accessibility service is off",
                    null, Color.WHITE, true);
            phoneRow.setOnClickListener(v -> PhoneControl.showSetup(this));
        }

        if (SlackConnection.OFFERED) {
            slackRow = addSettingsActionRow(capCard, "Slack",
                    "Search messages; send only after your tap. Requires Premium and Phone tools.",
                    slackBadge(), Color.WHITE, true);
            slackRow.setOnClickListener(v -> SlackConnection.settings(this));
        }

        // Gmail, Google Calendar and Google Drive, read-only (Play builds; one Google connection): the model can search
        // and read the user's mail, events and documents on request.
        // Gmail, Google Calendar and Google Drive, read-only, as one row: one Google connection, one Connect, one
        // Disconnect (21 Dec 2026: "make it one switch for all, the settings is getting large").
        java.util.Arrays.fill(googleRows, null);
        if (Gmail.OFFERED || GoogleCalendar.OFFERED || GoogleDrive.OFFERED) {
            googleRows[0] = addSettingsActionRow(capCard, "Google (read-only)",
                    "Gmail, Calendar and Drive: the model searches and reads them when you ask. Part of Premium; needs Phone tools on",
                    googleAllBadge(), Color.WHITE, true);
            googleRows[0].setOnClickListener(v -> showGoogleAll());
        }

        // Microsoft Outlook (mail & calendar, read-only): direct PKCE OAuth to Microsoft Graph, all builds.
        LinearLayout outlookRow = addSettingsActionRow(capCard, "Outlook (read-only)",
                "Search Outlook mail and read upcoming calendar events. Part of Premium; needs Phone tools on",
                OutlookTools.usable(this) ? "On" : BridgeAccess.open(this) || Outlook.connected(this) ? "Off" : "Premium", Color.WHITE, true);
        outlookRow.setOnClickListener(v -> showOutlook(outlookRow));

        // Web search with the user's own key, from Brave or Tavily; with both saved, the user picks one.
        capCard.addView(settingsDivider());
        final boolean hadWebKey = WebSearch.key(this) != null;
        final boolean bothWebKeys = WebSearch.key(this, WebSearch.BRAVE) != null && WebSearch.key(this, WebSearch.TAVILY) != null;
        LinearLayout webBlock = new LinearLayout(this);
        webBlock.setOrientation(LinearLayout.VERTICAL);
        webBlock.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout webHeader = new LinearLayout(this);
        webHeader.setOrientation(LinearLayout.HORIZONTAL);
        webHeader.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView webTitle = new TextView(this);
        webTitle.setText("Web search");
        webTitle.setTextColor(Color.WHITE);
        webTitle.setTextSize(15f);
        webTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        webHeader.addView(webTitle);
        if (hadWebKey) {
            TextView webBadge = new TextView(this);
            webBadge.setText("On: " + WebSearch.service(WebSearch.key(this)));
            webBadge.setTextColor(DOT_READY);
            webBadge.setTextSize(12.5f);
            webHeader.addView(webBadge);
        }
        webBlock.addView(webHeader);

        TextView webSub = new TextView(this);
        webSub.setText("Uses your own Brave or Tavily key. Needs Phone tools on. Only the search words leave the phone.");
        webSub.setTextColor(TEXT_MUTED);
        webSub.setTextSize(12.5f);
        webSub.setPadding(0, dp(2), 0, dp(8));
        webBlock.addView(webSub);

        for (String service : new String[]{WebSearch.BRAVE, WebSearch.TAVILY}) {
            if (WebSearch.key(this, service) != null) continue;
            TextView link = new TextView(this);
            link.setText(service.equals(WebSearch.BRAVE) ? "Brave key: about 1,000 free searches a month, needs a card ↗"
                    : "Tavily key: 1,000 free searches a month, no card ↗");
            link.setTextColor(HOTPINK);
            link.setTextSize(13f);
            link.setPadding(0, dp(6), 0, dp(6));
            link.setOnClickListener(v -> {
                try {
                    startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(WebSearch.signup(service))));
                } catch (android.content.ActivityNotFoundException ignored) {
                }
            });
            webBlock.addView(link);
        }

        final EditText webKeyField = styleSettingsInput(new EditText(this));
        webKeyField.setHint("Paste a Brave or Tavily key");
        webKeyField.setSingleLine(true);
        webKeyField.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        webBlock.addView(webKeyField);

        final android.widget.RadioGroup webPick = new android.widget.RadioGroup(this);
        webPick.setOrientation(LinearLayout.HORIZONTAL);
        webPick.setPadding(0, dp(6), 0, 0);
        final android.widget.RadioButton webBrave = new android.widget.RadioButton(this);
        final android.widget.RadioButton webTavily = new android.widget.RadioButton(this);
        webBrave.setText("Search with Brave");
        webTavily.setText("With Tavily");
        for (android.widget.RadioButton b : new android.widget.RadioButton[]{webBrave, webTavily}) {
            b.setId(android.view.View.generateViewId());
            b.setTextColor(TEXT_SOFT);
            b.setTextSize(13f);
            b.setPadding(0, 0, dp(14), 0);
            webPick.addView(b);
        }
        if (bothWebKeys) {
            webPick.check(WebSearch.service(WebSearch.key(this)).equals(WebSearch.BRAVE) ? webBrave.getId() : webTavily.getId());
            webBlock.addView(webPick);
        }

        final android.widget.CheckBox webRemove = new android.widget.CheckBox(this);
        webRemove.setText(bothWebKeys ? "Remove both keys (turn web search off)" : "Remove saved key (turn web search off)");
        webRemove.setTextColor(TEXT_SOFT);
        webRemove.setTextSize(13f);
        webRemove.setPadding(0, dp(6), 0, 0);
        if (hadWebKey) webBlock.addView(webRemove);
        capCard.addView(webBlock);

        final android.widget.Switch serverBox = addSettingsSwitchRow(capCard,
                "Server mode (LAN API)",
                "Let other devices on your Wi-Fi use this phone's model with a key",
                ServerMode.on(this), true);
        final android.widget.Switch tailscaleBox = addSettingsSwitchRow(capCard,
                "Allow Tailscale",
                "Also answer your devices on Tailscale, away from home. The key is still needed",
                ServerMode.tailscale(this), true);

        // Room talk (GroupMind voice rooms): hidden with Group mode, since it sends what people nearby say to a server
        if (FaceToFaceStore.OFFERED) capCard.addView(settingsDivider());
        final RoomTalkStore.Config rtCfg = RoomTalkStore.load(this);
        final boolean hadRoomKey = RoomTalkStore.hasKey(this);
        LinearLayout rtBlock = new LinearLayout(this);
        rtBlock.setOrientation(LinearLayout.VERTICAL);
        if (!FaceToFaceStore.OFFERED) rtBlock.setVisibility(View.GONE);
        rtBlock.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout rtHeader = new LinearLayout(this);
        rtHeader.setOrientation(LinearLayout.HORIZONTAL);
        rtHeader.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView rtTitle = new TextView(this);
        rtTitle.setText("Room talk");
        rtTitle.setTextColor(Color.WHITE);
        rtTitle.setTextSize(15f);
        rtTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView rtBadge = new TextView(this);
        rtBadge.setText(hadRoomKey ? "Key saved" : "Keystore");
        rtBadge.setTextColor(hadRoomKey ? DOT_READY : TEXT_MUTED);
        rtBadge.setTextSize(12.5f);
        rtHeader.addView(rtTitle);
        rtHeader.addView(rtBadge);
        rtBlock.addView(rtHeader);

        TextView rtSub = new TextView(this);
        rtSub.setText("Join a local room with other phones and speak replies aloud");
        rtSub.setTextColor(TEXT_MUTED);
        rtSub.setTextSize(12.5f);
        rtSub.setPadding(0, dp(2), 0, dp(8));
        rtBlock.addView(rtSub);

        final android.widget.Switch rtTalkBox = addSettingsSwitchRow(rtBlock,
                "Talk in room",
                rtCfg.talkEnabled ? "In room: " + rtCfg.roomSlug : "Join a room on your own computer by voice",
                rtCfg.talkEnabled, false);
        final android.widget.Switch rtListenBox = addSettingsSwitchRow(rtBlock,
                "Listen for people",
                "Post what people near this phone say",
                rtCfg.listenEnabled, false);

        // "Server, room and key": the fields fold away under one row, as on the iPhone's own page.
        LinearLayout rtServerBody = new LinearLayout(this);
        rtServerBody.setOrientation(LinearLayout.VERTICAL);
        addSettingsFoldRow(rtBlock, "Server, room and key",
                "Your computer's rooms address and this phone's agent key",
                hadRoomKey ? rtCfg.roomSlug : "Not set", rtServerBody);

        final EditText rtUrlField = styleSettingsInput(new EditText(this));
        rtUrlField.setHint("Server URL (e.g. http://100.x.y.z:8000)");
        rtUrlField.setText(rtCfg.serverUrl);
        rtUrlField.setSingleLine(true);
        rtServerBody.addView(rtUrlField);

        final EditText rtRoomField = styleSettingsInput(new EditText(this));
        rtRoomField.setHint("Room slug (phones)");
        rtRoomField.setText(rtCfg.roomSlug);
        rtRoomField.setSingleLine(true);
        rtServerBody.addView(rtRoomField);

        final EditText rtNameField = styleSettingsInput(new EditText(this));
        rtNameField.setHint("Speaking name (Fold8)");
        rtNameField.setText(rtCfg.speakingName);
        rtNameField.setSingleLine(true);
        rtServerBody.addView(rtNameField);

        final EditText rtPhonesField = styleSettingsInput(new EditText(this));
        rtPhonesField.setHint("Phones in this room (e.g. duo)");
        rtPhonesField.setText(rtCfg.otherPhonesCsv);
        rtPhonesField.setSingleLine(true);
        rtServerBody.addView(rtPhonesField);

        final EditText rtKeyField = styleSettingsInput(new EditText(this));
        rtKeyField.setHint(hadRoomKey ? "Paste new agent key to replace" : "Agent API key (saved in Keystore)");
        rtKeyField.setSingleLine(true);
        rtKeyField.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        rtServerBody.addView(rtKeyField);

        final android.widget.CheckBox rtKeyRemove = new android.widget.CheckBox(this);
        rtKeyRemove.setText("Remove saved Room talk key");
        rtKeyRemove.setTextColor(TEXT_SOFT);
        rtKeyRemove.setTextSize(13f);
        rtKeyRemove.setPadding(0, dp(6), 0, 0);
        if (hadRoomKey) rtServerBody.addView(rtKeyRemove);
        rtBlock.addView(rtServerBody);
        capCard.addView(rtBlock);

        // Face to face (offline LF-CHIRP v1 acoustic mode)
        if (FaceToFaceStore.OFFERED) capCard.addView(settingsDivider());
        final FaceToFaceStore.Config f2fCfg = FaceToFaceStore.load(this);
        LinearLayout f2fBlock = new LinearLayout(this);
        if (!FaceToFaceStore.OFFERED) f2fBlock.setVisibility(View.GONE);
        f2fBlock.setOrientation(LinearLayout.VERTICAL);
        f2fBlock.setPadding(dp(16), dp(12), dp(16), dp(12));

        final android.widget.Switch f2fBox = addSettingsSwitchRow(f2fBlock,
                "Group mode",
                f2fCfg.enabled ? "On, chirp id " + f2fCfg.chirpId + ", words over your Wi-Fi"
                        : "Phones on one table talk by voice and chirps",
                f2fCfg.enabled, false);

        LinearLayout f2fBody = new LinearLayout(this);
        f2fBody.setOrientation(LinearLayout.VERTICAL);
        addSettingsFoldRow(f2fBlock, "Chirp id and phones",
                "This phone's chirp id and the other phones' names", "id " + f2fCfg.chirpId, f2fBody);
        TextView f2fAbout = new TextView(this);
        f2fAbout.setText("Phones on one table talk with the people around it and with each other. Between paired phones on the same Wi-Fi the words also go over it, encrypted. "
                + "Speech carries the words; short chirps say which phone is speaking and when it starts and stops. "
                + "Keep the volume up.");
        f2fAbout.setTextColor(TEXT_MUTED);
        f2fAbout.setTextSize(12.5f);
        f2fAbout.setPadding(0, 0, 0, dp(8));
        f2fBody.addView(f2fAbout);

        final boolean[] inGroup = {FaceToFaceStore.groupKey(this) != null};
        LinearLayout pairRow = addSettingsActionRow(f2fBlock, "Pair a phone",
                inGroup[0] ? "Paired. Only paired phones can read along over the Wi-Fi" : "Needed once, before phones write to each other",
                null, Color.WHITE, false);
        LinearLayout leaveRow = addSettingsActionRow(f2fBlock, "Leave this group", "Forgets the paired phones", null, Color.WHITE, false);
        leaveRow.setVisibility(inGroup[0] ? View.VISIBLE : View.GONE);

        final EditText f2fIdField = styleSettingsInput(new EditText(this));
        f2fIdField.setHint("Chirp id (1-63, default 2)");
        f2fIdField.setText(String.valueOf(f2fCfg.chirpId));
        f2fIdField.setSingleLine(true);
        f2fIdField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        f2fBody.addView(f2fIdField);

        final EditText f2fPhonesField = styleSettingsInput(new EditText(this));
        f2fPhonesField.setHint("Phones (e.g. 1=Duo)");
        f2fPhonesField.setText(f2fCfg.phonesMap);
        f2fPhonesField.setSingleLine(true);
        f2fBody.addView(f2fPhonesField);
        final Runnable f2fFields = () -> {
            FaceToFaceStore.Config now = FaceToFaceStore.load(this);
            f2fIdField.setText(String.valueOf(now.chirpId));
            f2fPhonesField.setText(now.phonesMap);
            leaveRow.setVisibility(FaceToFaceStore.groupKey(this) != null ? View.VISIBLE : View.GONE);
        };
        pairRow.setOnClickListener(v -> PairingSheet.open(this, faceToFace, f2fFields));
        leaveRow.setOnClickListener(v -> {
            faceToFace.leaveGroup();
            f2fFields.run();
        });
        TextView f2fFooter = new TextView(this);
        f2fFooter.setText("Every phone needs its own chirp id (the iPhone 1, this phone 2 by default). Phones: the other "
                + "phones' ids and names, comma-separated, as in \"1=Duo\"; a phone not listed is \"Phone 1\". "
                + "The speaking name under Server, room and key is what people call this phone. Group mode and "
                + "Talk in room never run together. Pairing fills in the phones and their ids.");
        f2fFooter.setTextColor(TEXT_MUTED);
        f2fFooter.setTextSize(12f);
        f2fFooter.setPadding(0, dp(6), 0, 0);
        f2fBody.addView(f2fFooter);
        f2fBlock.addView(f2fBody);

        // Mutually exclusive toggles: Face to face <-> Room talk. Face to face starts or stops the moment it is
        // switched, as on the iPhone (it plays HELLO on start); the id and phones typed so far go with it.
        f2fBox.setOnCheckedChangeListener((btn, checked) -> {
            if (checked) rtTalkBox.setChecked(false);
            applyFaceToFaceNow(checked, f2fIdField.getText().toString(), f2fPhonesField.getText().toString());
        });
        // Talk in room and Listen for people also act at once, as on the iPhone, with the server fields typed so far.
        final Runnable applyRoomNow = () -> {
            String typedKey = rtKeyField.getText().toString().trim();
            if (!typedKey.isEmpty()) RoomTalkStore.saveKey(this, typedKey);
            RoomTalkStore.saveSettings(this, rtUrlField.getText().toString(), rtRoomField.getText().toString(),
                    rtNameField.getText().toString(), rtPhonesField.getText().toString(),
                    rtTalkBox.isChecked() && !f2fBox.isChecked(), rtListenBox.isChecked());
            if (roomTalk != null) roomTalk.refresh();
        };
        rtTalkBox.setOnCheckedChangeListener((btn, checked) -> {
            if (checked) f2fBox.setChecked(false);
            applyRoomNow.run();
        });
        rtListenBox.setOnCheckedChangeListener((btn, checked) -> applyRoomNow.run());
        capCard.addView(f2fBlock);

        LinearLayout serverRow = addSettingsActionRow(capCard, "Server address & key",
                "View local URL and API key", null, Color.WHITE, true);
        serverRow.setOnClickListener(v -> showServerInfo());

        int connected = ConnectGrants.packages(this).size();
        LinearLayout connectRow = addSettingsActionRow(capCard, "Connected apps",
                "Apps on this phone allowed to use the model", String.valueOf(connected), Color.WHITE, true);
        connectRow.setOnClickListener(v -> showConnectedApps());
        fields.addView(capCard);

        // ── SECTION 3: PERSONALIZATION & VOICE ───────────────────────────────
        fields.addView(settingsSectionHeader("Personalization & Voice", false));
        LinearLayout voiceCard = settingsCard();

        LinearLayout aboutRow = addSettingsActionRow(voiceCard, "About you",
                "Your name and what you'd like help with (on-device only)", null, Color.WHITE, false);
        aboutRow.setOnClickListener(v -> PersonalStartSheet.open(this, () -> {
            if (history.length() > 0) {
                Toast.makeText(this, "Saved. New chats will use it.", Toast.LENGTH_SHORT).show();
            }
        }));

        addSettingsActionRow(voiceCard, "Canvas avatar", "HAL, Orange lobster or None", null, Color.WHITE, true)
                .setOnClickListener(v -> chooseStage(false));
        addSettingsActionRow(voiceCard, "Avatar color", "HAL's eye or the lobster: red or a ThinkOff color", null, Color.WHITE, true)
                .setOnClickListener(v -> chooseStage(true));
        addSettingsActionRow(voiceCard, "Fonts",
                "Colors and type per message kind · phosphor brightest/dimmest",
                PhosphorPalette.scaleSummary(PhosphorPalette.brightScale(this), PhosphorPalette.dimScale(this)),
                Color.WHITE, true).setOnClickListener(v -> showFontsSettings());
        android.widget.Switch codeSwitch = addSettingsSwitchRow(voiceCard, "Code window on top",
                "Shows the code the model is writing over the chat animation",
                getPreferences(0).getBoolean(CanvasStage.SHOW_CODE, true), true);
        codeSwitch.setOnCheckedChangeListener((b, on) -> {
            getPreferences(0).edit().putBoolean(CanvasStage.SHOW_CODE, on).apply();
            updateStage();
            stage.refresh();
        });
        if (CanvasStage.christmasSeason(java.util.Calendar.getInstance())) {
            addSettingsSwitchRow(voiceCard, "Christmas edition", "The lobster wears an elf hat, with snow, until 30 December",
                    getPreferences(0).getBoolean(CanvasStage.CHRISTMAS, true), true).setOnCheckedChangeListener((b, on) -> {
                getPreferences(0).edit().putBoolean(CanvasStage.CHRISTMAS, on).apply();
                showGreeting();
                updateStage();
                stage.refresh();
            });
        }

        // Voice silence input
        voiceCard.addView(settingsDivider());
        LinearLayout silenceRow = new LinearLayout(this);
        silenceRow.setOrientation(LinearLayout.HORIZONTAL);
        silenceRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        silenceRow.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout silenceText = new LinearLayout(this);
        silenceText.setOrientation(LinearLayout.VERTICAL);
        silenceText.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        silenceText.setPadding(0, 0, dp(12), 0);
        TextView silTitle = new TextView(this);
        silTitle.setText("Voice silence timeout (s)");
        silTitle.setTextColor(Color.WHITE);
        silTitle.setTextSize(15f);
        TextView silSub = new TextView(this);
        silSub.setText("Pause before sending spoken input (0.5–5.0 s)");
        silSub.setTextColor(TEXT_MUTED);
        silSub.setTextSize(12.5f);
        silSub.setPadding(0, dp(2), 0, 0);
        silenceText.addView(silTitle);
        silenceText.addView(silSub);

        final EditText silence = styleSettingsInput(new EditText(this));
        silence.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        silence.setGravity(android.view.Gravity.CENTER);
        silence.setText(String.valueOf(getPreferences(0).getInt("voice_silence_ms", 1500) / 1000.0));
        silence.setLayoutParams(new LinearLayout.LayoutParams(dp(76), LinearLayout.LayoutParams.WRAP_CONTENT));
        silenceRow.addView(silenceText);
        silenceRow.addView(silence);
        voiceCard.addView(silenceRow);

        // System instruction
        voiceCard.addView(settingsDivider());
        LinearLayout sysBlock = new LinearLayout(this);
        sysBlock.setOrientation(LinearLayout.VERTICAL);
        sysBlock.setPadding(dp(16), dp(12), dp(16), dp(14));
        TextView sysTitle = new TextView(this);
        sysTitle.setText("System instruction");
        sysTitle.setTextColor(Color.WHITE);
        sysTitle.setTextSize(15f);
        TextView sysSub = new TextView(this);
        sysSub.setText("Changing this starts a new chat");
        sysSub.setTextColor(TEXT_MUTED);
        sysSub.setTextSize(12.5f);
        sysSub.setPadding(0, dp(2), 0, dp(8));
        final EditText system = styleSettingsInput(new EditText(this));
        system.setMinLines(2);
        system.setMaxLines(4);
        system.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        system.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)});
        system.setText(systemInstruction());
        sysBlock.addView(sysTitle);
        sysBlock.addView(sysSub);
        sysBlock.addView(system);
        voiceCard.addView(sysBlock);
        fields.addView(voiceCard);

        // ── SECTION 4: DIAGNOSTICS & ABOUT ───────────────────────────────────
        // Premium: shown once Google Play returned the product, or while it is on (Play builds only).
        if (Premium.available() || Premium.active(this)) {
            fields.addView(settingsSectionHeader("Premium", false));
            LinearLayout premiumCard = settingsCard();
            LinearLayout premiumRow = addSettingsActionRow(premiumCard, "LocalFrontier Premium",
                    "Agent tools, notes memory, new features first", Premium.active(this) ? "Active" : null, HOTPINK, false);
            premiumRow.setOnClickListener(v -> Premium.show(this));
            fields.addView(premiumCard);
        }

        fields.addView(settingsSectionHeader("About", false));
        LinearLayout diagCard = settingsCard();

        final android.widget.Switch updatesBox = addSettingsSwitchRow(diagCard,
                "Check for updates",
                "Quiet notice when a new LocalFrontier version is out",
                AppUpdates.enabled(this), false);

        LinearLayout modelCheckRow = addSettingsActionRow(diagCard, "Check installed model",
                "Verify file sizes and SHA-256 hashes", null, Color.WHITE, true);
        modelCheckRow.setOnClickListener(v -> runModelCheck());

        // Support link: GitHub builds only (no external payment links in Google Play builds).
        if (SUPPORT_PACKAGE.equals(getPackageName())) {
            LinearLayout supportRow = addSettingsActionRow(diagCard, "Support LocalFrontier",
                    "Help us buy more test phones (Pixel, Duo, …)", "♥", HOTPINK, true);
            supportRow.setOnClickListener(v -> {
                try {
                    startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(SUPPORT_URL)));
                } catch (android.content.ActivityNotFoundException e) {
                    android.widget.Toast.makeText(this, SUPPORT_URL, android.widget.Toast.LENGTH_LONG).show();
                }
            });
        }

        LinearLayout reportRow = addSettingsActionRow(diagCard, "Report a problem",
                "Open GitHub Issues (the app never sends telemetry)", null, Color.WHITE, true);
        reportRow.setOnClickListener(v -> {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(ISSUES_URL)));
            } catch (android.content.ActivityNotFoundException e) {
                android.widget.Toast.makeText(this, ISSUES_URL, android.widget.Toast.LENGTH_LONG).show();
            }
        });
        fields.addView(diagCard);

        LinearLayout advanced = settingsCard();
        advanced.setVisibility(View.GONE);
        LinearLayout expand = addSettingsActionRow(diagCard,"Advanced settings",
                "Model tuning and developer tools", null, Color.WHITE, true);
        expand.setOnClickListener(v -> advanced.setVisibility(
                advanced.getVisibility()==View.VISIBLE ? View.GONE : View.VISIBLE));
        fields.addView(advanced);
        advanced.addView(tuning);
        addCalloOptions(advanced, options);
        String overrideKey = EngineSetup.gpuOverrideKey(this);
        if (getPreferences(0).getBoolean(overrideKey, false)) {
            LinearLayout resetGpu = addSettingsActionRow(advanced, "Turn off Try anyway",
                    "Block " + ModelSpec.current(this).label + " after a failed GPU check", null, LAVENDER, true);
            resetGpu.setOnClickListener(v -> {
                getPreferences(0).edit().remove(overrideKey).apply();
                resetGpu.setVisibility(View.GONE);
                Toast.makeText(this, "GPU check enforced", Toast.LENGTH_SHORT).show();
            });
        }
        android.widget.Switch diagnostics = addSettingsSwitchRow(advanced, "Diagnostics",
                "Show benchmarks and save engine logs locally. Logs may contain private data.",
                EngineSetup.prefs(this).getBoolean("diagnostics", false), true);
        LinearLayout debug = new LinearLayout(this);
        debug.setOrientation(LinearLayout.VERTICAL);
        advanced.addView(debug);
        debug.setVisibility(diagnostics.isChecked() ? View.VISIBLE : View.GONE);
        diagnostics.setOnCheckedChangeListener((button, on) -> {
            EngineSetup.prefs(this).edit().putBoolean("diagnostics", on).apply();
            EngineBridge.diagnostics(this, on);
            if (!busy) setStatus("Ready", DOT_READY, false);
            updateFriendlyStats();
            debug.setVisibility(on ? View.VISIBLE : View.GONE);
        });
        addSettingsActionRow(debug, "Do the test", "Development lab · shell repairs, JavaScript and short answers",
                null, LAVENDER, true).setOnClickListener(v -> {
            if (busy) { Toast.makeText(this, "Wait for chat to finish", Toast.LENGTH_SHORT).show(); return; }
            new AlertDialog.Builder(this).setTitle("Development lab")
                    .setMessage("Compare three strategies on this phone. Keep the screen open during the run.\n\n"
                            + options.calloSummary() + "\n\nThis test uses the values shown. Save settings to keep them for chat.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Start test", (d, which) -> new PhoneLab(this, PhoneLab.CURRENT, options).start())
                    .show();
        });
        boolean offeredChart = false;
        for (String id : PhoneLab.reports(this)) {
            if (!offeredChart && PhoneLab.charts(this, id) != null) {
                addSettingsActionRow(debug, "Open performance charts", PhoneLab.label(id),
                        null, Color.WHITE, true).setOnClickListener(v -> PhoneLab.openCharts(this, id));
                offeredChart = true;
            }
            addSettingsActionRow(debug, "Share " + PhoneLab.label(id) + " results",
                    "Copy report or share ZIP", null, Color.WHITE, true)
                    .setOnClickListener(v -> PhoneLab.share(this, id));
        }
        LinearLayout copyDiagRow = addSettingsActionRow(debug, "Copy diagnostics",
                "Copy device, GPU, and engine info to clipboard", null, Color.WHITE, true);
        copyDiagRow.setOnClickListener(v -> copyDiagnostics());

        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            LinearLayout driverRow = addSettingsActionRow(debug, "Run GPU driver test",
                    "Debug check for phones whose GPU check fails", null, LAVENDER, true);
            driverRow.setOnClickListener(v -> runDriverTest());
        }

        // Version footer
        TextView versionLine = new TextView(this);
        versionLine.setText(versionText());
        versionLine.setTextColor(TEXT_DIM);
        versionLine.setTextSize(12f);
        versionLine.setGravity(android.view.Gravity.CENTER);
        versionLine.setPadding(0, dp(18), 0, dp(6));
        fields.addView(versionLine);

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        scroll.setClipToPadding(false);
        scroll.addView(fields);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int bottom = insets.getSystemWindowInsetBottom();
            fields.setPadding(dp(16), dp(12), dp(16), dp(36) + bottom);
            return insets;
        });
        root.addView(scroll);

        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT);
            dialog.getWindow().setStatusBarColor(SURFACE);
            dialog.getWindow().setNavigationBarColor(BG);
        }

        saveBtn.setOnClickListener(v -> {
            double seconds;
            try {
                seconds = Double.parseDouble(silence.getText().toString().replace(',', '.'));
            } catch (NumberFormatException e) {
                silence.setError("Enter 0.5 to 5.0 seconds");
                return;
            }
            if (!Double.isFinite(seconds) || seconds < 0.5 || seconds > 5) {
                silence.setError("Enter 0.5 to 5.0 seconds");
                return;
            }
            int cacheMb;
            try {
                cacheMb = Integer.parseInt(cacheEdit.getText().toString().trim());
            } catch (NumberFormatException e) {
                cacheEdit.setError("Enter 0 (auto) or 256 to 4608");
                return;
            }
            if (cacheMb != 0 && (cacheMb < 256 || cacheMb > 4608)) {
                cacheEdit.setError("Enter 0 (auto) or 256 to 4608");
                return;
            }
            int ms = (int) Math.round(seconds * 1000);
            boolean fastMode = fastBox.isChecked();
            boolean packWas = EngineSetup.packOn(this), pack = packBox.isChecked();
            String modelDir = EngineSetup.modelPath(this);
            if (pack && !packWas) {
                // 10.4 GB for the file, and room left over for the phone itself.
                long free = modelDir == null ? 0 : new java.io.File(modelDir).getUsableSpace();
                if (free < EngineSetup.PACK_FREE_BYTES) {
                    Toast.makeText(this, "Packed experts need 12 GB of free storage; this phone has "
                            + (free >> 30) + " GB free.", Toast.LENGTH_LONG).show();
                    return;
                }
            }
            // Only a change the model sees (instructions, mode, tools) starts a new chat; saving the dialog
            // unchanged or with only a new silence time keeps the conversation and its Canvas page.
            android.content.SharedPreferences prev = getPreferences(0);
            boolean denseContextChanged = selectedDenseContext[0] != initialDenseContext;
            boolean coderChanged = coderBox.isChecked() != prev.getBoolean("coder_mode", false);
            boolean chatChanged = selectedMode[0] != initialMode || !system.getText().toString().equals(systemInstruction())
                    || fastMode != prev.getBoolean("fast_mode_q2", true)
                    || toolsBox.isChecked() != prev.getBoolean(AgentTools.PREF, true)
                    || coderChanged
                    || (phoneBox != null && phoneBox.isChecked() != PhoneControl.enabled(this));
            String newWebKey = webKeyField.getText().toString().trim();
            if (webRemove.isChecked()) WebSearch.removeKeys(this);
            else if (!newWebKey.isEmpty()) WebSearch.saveKey(this, newWebKey);
            else if (bothWebKeys) WebSearch.choose(this, webBrave.isChecked() ? WebSearch.BRAVE : WebSearch.TAVILY);
            // The model's tool list names web_search only while a key is saved.
            chatChanged |= hadWebKey != (WebSearch.key(this) != null) && toolsBox.isChecked();
            boolean cacheChanged = cacheMb != prev.getInt("expert_cache_mb", 0);
            boolean memorySaverChanged = memorySaverBox.isChecked()
                    != prev.getBoolean("expert_cache_memory_saver", false);
            options.coder = coderBox.isChecked();
            options.save(getPreferences(0).edit())
                    .putBoolean(CalloTurn.PREF, calloBox.isChecked())
                    .putBoolean(CalloTurn.REASON, reasonBox.isChecked())
                    .putString(EngineSetup.MODE_KEY, EngineSetup.MODE_VALUES[selectedMode[0]])
                    .putString("system_text", system.getText().toString())
                    .putInt("voice_silence_ms", ms)
                    .putBoolean("fast_mode_q2", fastMode)
                    .putBoolean("coder_mode", coderBox.isChecked())
                    .putString("reasoning." + ModelSpec.current(this).id + (coderBox.isChecked() ? ".coder" : ".chat"),
                            pendingEffort[0])
                    .putInt(EngineSetup.DENSE_CONTEXT_PREF, selectedDenseContext[0])
                    .putInt("expert_cache_mb", cacheMb)
                    .putBoolean("expert_cache_memory_saver", memorySaverBox.isChecked())
                    .putBoolean(AgentTools.PREF, toolsBox.isChecked())
                    .apply();
            voice.silenceMillis(ms);
            if (phoneBox != null && phoneBox.isChecked() != PhoneControl.enabled(this)) {
                PhoneControl.setEnabled(this, phoneBox.isChecked());
                // Turned on: the one-screen explanation, with the button to Android's Accessibility settings.
                if (phoneBox.isChecked()) PhoneControl.showSetup(this);
            }
            if (updatesBox.isChecked() != AppUpdates.enabled(this)) {
                AppUpdates.setEnabled(this, updatesBox.isChecked());
                hideUpdateBar();
            }
            if (tailscaleBox.isChecked() != ServerMode.tailscale(this)) ServerMode.setTailscale(this, tailscaleBox.isChecked());
            if (serverBox.isChecked() != ServerMode.on(this)) {
                ServerMode.setOn(this, serverBox.isChecked());
                if (serverBox.isChecked()) {
                    // The running server shows a notification; without this permission (Android 13+) it runs unseen.
                    if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_REQUEST);
                    }
                    showServerInfo();
                    maybeAutoGpuSelfCheck();
                }
            }
            boolean f2fOn = f2fBox.isChecked();
            boolean rtOn = rtTalkBox.isChecked() && !f2fOn;
            int chirpId = FaceToFaceStore.DEFAULT_CHIRP_ID;
            try {
                chirpId = Integer.parseInt(f2fIdField.getText().toString().trim());
            } catch (NumberFormatException ignored) {
            }
            FaceToFaceStore.save(this, f2fOn, chirpId, f2fPhonesField.getText().toString());
            RoomTalkStore.saveSettings(
                    this,
                    rtUrlField.getText().toString(),
                    rtRoomField.getText().toString(),
                    rtNameField.getText().toString(),
                    rtPhonesField.getText().toString(),
                    rtOn,
                    rtListenBox.isChecked());
            String newRtKey = rtKeyField.getText().toString().trim();
            if (rtKeyRemove.isChecked()) {
                RoomTalkStore.saveKey(this, "");
            } else if (!newRtKey.isEmpty()) {
                RoomTalkStore.saveKey(this, newRtKey);
            }
            if (roomTalk != null) roomTalk.refresh();
            if (faceToFace != null) faceToFace.refresh();
            if (welcomeSpec != null) welcomeSpec.setText(welcomeSpecText());
            // A new cache size keeps the chat: the engine reloads with it on the next turn.
            if ((cacheChanged || memorySaverChanged || coderChanged || denseContextChanged
                    || previousContext != ChatOptions.read(getPreferences(0), coderBox.isChecked()).context) && !chatChanged)
                applyEngineEnv(fastMode);
            if (chatChanged) {
                applyEngineEnv(fastMode);
                clearChat();
            }
            for (ChatDisclosure tool : toolViews) tool.setRaw(options.rawTools);
            refreshEffort();
            setStatus(fastMode ? "Settings saved · Fast Mode" : "Settings saved · Exact Mode", DOT_READY, false);
            if (pack != packWas) {
                // Only a choice made here is stored; until then the app decides by free storage.
                getPreferences(0).edit().putBoolean("q2_pack", pack).apply();
                Toast.makeText(this, pack ? "Packed experts are built the next time LocalFrontier starts."
                        : "Packed experts will be off at restart. Use Clean up storage to remove the cache.", Toast.LENGTH_LONG).show();
            }
            dialog.dismiss();
        });
        dialog.show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_EXPORT_CHAT) {
            String id = pendingArchiveExportId;
            pendingArchiveExportId = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null && id != null)
                exportChatArchive(data.getData(), id);
            return;
        }
        if (requestCode == REQUEST_IMPORT_CHAT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null)
                importChatArchive(data.getData());
            return;
        }
        ChannelUpdates.onActivityResult(this, requestCode, resultCode);
        Gmail.onActivityResult(this, requestCode, resultCode, data);
        NewTermuxSetup.onActivityResult(this, requestCode, resultCode, data);
    }

    @Override
    protected void onStart() {
        super.onStart();
        stage.start();
    }

    @Override
    protected void onStop() {
        NewTermuxSetup.onStop(this);
        stage.stop();
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();
        setGoogleBadges();   // a connection made in the browser while Settings was open
        if (canvasWebView != null) canvasWebView.onResume();
        ChannelUpdates.onResume(this);
        // Premium (Play builds; a no-op elsewhere): the product and this account's subscription, from Play.
        Premium.start(this);
        PhoneControl.chatShown();
        if (voice != null) voice.foreground();
        if (pendingToolApproval != null) ToolApproval.cancel(this);
        NewTermuxSetup.onResume(this);
        StorageCleanupActivity.promptLegacyMigration(this);
        if (!busy && messages.getChildCount() == 0) {
            refreshModelCheck();
            fillStarters();   // Today's starter follows the date
        }
    }

    @Override
    public void onPause() {
        if (voice != null) voice.background();
        if (canvasWebView != null) canvasWebView.onPause();
        showToolApprovalNotificationIfNeeded();
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == GROUP_MIC_REQUEST && results.length > 0
                && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED && faceToFace != null) faceToFace.restart();
        if (code == SpeechLoop.MICROPHONE_REQUEST) {
            voice.permissionResult(results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED);
        }
        PairingSheet.onPermissionResult(code, results);
        NewTermuxSetup.onPermissionResult(this, code, results);
    }

    @Override
    public void onDestroy() {
        if (followThrob != null) {
            followThrob.cancel();
            followThrob = null;
        }
        if (projects != null) projects.clear();
        destroyed = true;
        dismissToolApprovalCard();
        Thread pendingTool = mcpWorker;
        if (pendingTool != null) pendingTool.interrupt();
        PhoneControl.attach(null);
        stage.destroy();
        uiHandler.removeCallbacks(elapsedTicker);
        // The download belongs to DownloadService and keeps going; only drop this screen's listener.
        DownloadService.ui = null;
        if (game != null) game.close();
        if (thermalWatch != null && android.os.Build.VERSION.SDK_INT >= 29) {
            android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
            if (pm != null) pm.removeThermalStatusListener((android.os.PowerManager.OnThermalStatusChangedListener) thermalWatch);
        }
        if (offlineWatch != null) {
            try {
                getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(offlineWatch);
            } catch (RuntimeException ignored) {}
        }
        if (faceToFace != null) faceToFace.destroy();
        if (roomTalk != null) roomTalk.destroy();
        voice.destroy();
        EngineBridge.cancel(chatSignal);
        worker.shutdown();
        if (canvasWebView != null) {
            canvasWebView.stopLoading();
            canvasWebView.setWebChromeClient(null);
            canvasWebView.setWebViewClient(null);
            android.view.ViewParent parent = canvasWebView.getParent();
            if (parent instanceof android.view.ViewGroup) ((android.view.ViewGroup) parent).removeView(canvasWebView);
            canvasWebView.destroy();
        }
        super.onDestroy();
    }
}
