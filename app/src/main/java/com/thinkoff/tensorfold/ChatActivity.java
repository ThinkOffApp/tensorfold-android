package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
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

    /** The user's own system instruction, or the default for the model in use (an older default may be saved as text). */
    private String systemInstruction() {
        java.util.ArrayList<String> labels = new java.util.ArrayList<>();
        for (ModelSpec m : ModelSpec.all()) labels.add(m.label);
        return SystemText.resolve(getPreferences(0).getString("system_text", null), ModelSpec.current(this).label, labels,
                this::defaultSystemInstruction);
    }

    private String defaultSystemInstruction(String model) {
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
        return systemInstructionOn(dev, model);
    }

    private static String systemInstructionOn(String dev, String model) {
        return "You are " + model + " running fully offline on " + dev
                + " on its own GPU with the TensorFold engine. No internet and no cloud are used. Keep replies to one or two short sentences.";
    }

    private SpeechLoop voice;
    private VoiceLanguage.Support finnishSttSupport = VoiceLanguage.Support.UNKNOWN;
    private RoomTalkClient roomTalk;
    private FaceToFaceClient faceToFace;
    private CoWorkOverlay coWorkOverlay;
    private ModelDownloader downloader;
    /** The quiet update bar above the status line (see showUpdateBar); hidden unless an update is offered. */
    private LinearLayout updateBar;
    private TextView updateText, updateAction, updateNotNow;
    private static final int NOTIFICATION_REQUEST = 7341;
    private volatile boolean stoppedByUser;
    /**
     * The private chat's answer. Made before it goes to the worker, where a stopped room answer may still be in front
     * of it: a Stop pressed before its turn counts too.
     */
    private EngineRuns.Run chatRun = new EngineRuns.Run();
    /** The GPU check that Server mode started by itself, while it runs. */
    private EngineRuns.Run autoCheck;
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
    private static final String GPU_CHECK_ANSWER = "gpu_check_answer";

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
        String answer = getPreferences(0).getString(GPU_CHECK_ANSWER, "");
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
        String problem = ServerMode.problem(this);
        String url = problem != null ? null : ServerMode.baseUrl(this);
        String key = ServerMode.key(this);
        String example = "curl " + (url == null ? "http://PHONE-ADDRESS:" + ConnectServer.PORT + "/v1" : url)
                + "/chat/completions -H \"Authorization: Bearer $KEY\" -H \"Content-Type: application/json\" "
                + "-d '{\"messages\":[{\"role\":\"user\",\"content\":\"Hello\"}]}'";
        String message = (problem != null ? "Server mode is not working. " + problem + ". Other devices cannot reach this phone now. "
                        + "LocalFrontier tries again each time you open it.\n"
                : (ServerMode.on(this) ? "Server mode is on." : "Server mode is off: turn it on in Settings.")
                + "\n\nBase URL: " + (url == null ? "join a Wi-Fi network first" : url)
                + (ServerMode.tailscale(this) ? "\nOn Tailscale: " + (ServerMode.tailscaleUrl(this) == null
                        ? "turn Tailscale on first" : ServerMode.tailscaleUrl(this)) : ""))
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
     * {@code run}: the answer the check comes before, in the private chat or in a room; its Stop ends the check too.
     */
    private Boolean gpuSelfCheck(String modelPath, EngineRuns.Run run) {
        String key = gpuCheckKey();
        String verdict = getPreferences(0).getString(key, null);
        if (verdict == null) {
            onUi(() -> setStatus("Checking this phone's GPU (once)…", MAGENTA, true));
            final StringBuilder out = new StringBuilder();
            markEngineStart("GPU self-check (first question)");
            try {
                EngineBridge.generate(run, modelPath, GPU_CHECK_MESSAGES, null, delta -> {
                    out.setLength(0);
                    out.append(new String(delta, StandardCharsets.UTF_8));
                    if (out.indexOf(GPU_CHECK_EXPECT) >= 0 || out.length() > 120) EngineBridge.stop();
                });
            } catch (RuntimeException e) {
                return true; // an engine error is reported by the real turn; the check judges only wrong answers
            } finally {
                clearEngineStart();
            }
            // onDestroy stops the engine too: half an answer from a closed screen says nothing about the GPU.
            if (run.cancelled() || destroyed) return null;
            // No answer at all is no wrong answer: the check was cut off (the Fold8 was unlocked while it ran and
            // it ended empty after 1.3 s, 19 Dec 2026), so nothing is saved and it runs again next time.
            if (out.toString().trim().isEmpty()) {
                android.util.Log.i("TensorFold", "GPU self-check gave no answer; not judged, runs again next time");
                return true;
            }
            verdict = out.indexOf(GPU_CHECK_EXPECT) >= 0 ? "ok" : "fail";
            onUi(() -> setStatus("Thinking on device…", MAGENTA, true));
            getPreferences(0).edit().putString(key, verdict).putString(GPU_CHECK_ANSWER, out.toString()).apply();
            android.util.Log.i("TensorFold", "GPU self-check " + verdict + " on " + socName() + " (" + GpuInfo.describe() + ", Android " + android.os.Build.VERSION.RELEASE + ", " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "): " + out);
        }
        return "ok".equals(verdict) || getPreferences(0).getBoolean(EngineSetup.gpuOverrideKey(this), false);
    }

    /**
     * In Server Mode, run the one-time GPU self-check automatically on launch (or when Server Mode is turned on)
     * so remote Connect requests work after an install/update without first sending a manual chat prompt.
     * Rooms go first: it does not start in one, opening one ends it (enterRoom), and it runs when the room closes.
     */
    private void maybeAutoGpuSelfCheck() { autoGpuSelfCheck(ServerMode.on(this)); }

    /** {@code wanted}: Server mode is on, or a picture book is about to be made. */
    private void autoGpuSelfCheck(boolean wanted) {
        if (destroyed || !wanted) return;
        boolean judged = getPreferences(0).getString(gpuCheckKey(), null) != null || EngineSetup.gpuChecked(this);
        if (!GpuCheckStart.now(true, busy, roomSlug != null, judged, () -> checkModelFiles() == null)) return;
        final String modelPath = ModelSpec.current(this).path(this);
        busy = true;
        stoppedByUser = false;
        final EngineRuns.Run run = autoCheck = chatRun = new EngineRuns.Run();
        updateActionButton();
        updateVoiceButton(false);
        updateNewChatButton();
        worker.execute(() -> {
            Boolean gpuOk = null;
            try {
                gpuOk = gpuSelfCheck(modelPath, run);
            } finally {
                final Boolean result = gpuOk;
                onUi(() -> {
                    if (autoCheck != run) return;   // endAutoCheck
                    autoCheck = null;
                    busy = false;
                    if (result == null) {
                        setStatus("Stopped", DOT_READY, false);
                    } else if (!result) {
                        setStatus("GPU not supported yet", DOT_ERROR, false);
                    } else {
                        if (EngineSetup.gpuChecked(this)) modelLoadedOnce = true;
                        setStatus("Ready", DOT_READY, false);
                    }
                    updateActionButton();
                    updateVoiceButton(voice.active());
                    updateNewChatButton();
                });
            }
        });
    }

    /** Ends the check that Server mode started, and nothing else: what the user does goes first. No verdict is saved. */
    private void endAutoCheck() {
        if (!busy || autoCheck == null) return;
        EngineBridge.cancel(autoCheck);
        autoCheck = null;
        busy = false;
        updateActionButton();
        updateVoiceButton(voice.active());
        updateNewChatButton();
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

    /** Marked starts running in this process: while one runs, the marker is no sign of a crash (a rebuilt screen looks). */
    private static final java.util.concurrent.atomic.AtomicInteger engineStarts = new java.util.concurrent.atomic.AtomicInteger();
    /** The GPU check whose marker was left behind last, where Android does not tell why the app ended. */
    private static final String GPU_CHECK_CUT = "gpu_check_cut";

    private void markEngineStart(String stage) {
        engineStarts.incrementAndGet();
        try (java.io.FileOutputStream f = new java.io.FileOutputStream(engineStartFile())) {
            f.write((diagnostics() + "Stage: " + stage + "\n" + StartCrash.line(android.os.Process.myPid())).getBytes(StandardCharsets.UTF_8));
            f.getFD().sync();
        } catch (java.io.IOException e) {
            android.util.Log.w("TensorFold", "Engine start marker not saved: " + e.getMessage());
        }
    }

    private void clearEngineStart() {
        if (engineStarts.decrementAndGet() > 0) return;
        File f = engineStartFile();
        if (f.isFile() && !f.delete()) android.util.Log.w("TensorFold", "Engine start marker not removed");
        if (getPreferences(0).contains(GPU_CHECK_CUT)) getPreferences(0).edit().remove(GPU_CHECK_CUT).apply();
    }

    private void reportInterruptedStart(String marker) {
        int reason = 0, status = 0, pid = StartCrash.pid(marker);
        if (android.os.Build.VERSION.SDK_INT >= 30 && pid > 0) {
            try {
                java.util.List<android.app.ApplicationExitInfo> ends = getSystemService(android.app.ActivityManager.class)
                        .getHistoricalProcessExitReasons(null, pid, 1);
                if (!ends.isEmpty()) {
                    reason = ends.get(0).getReason();
                    status = ends.get(0).getStatus();
                }
            } catch (RuntimeException e) {
                android.util.Log.w("TensorFold", "No reason for the last end of the app: " + e.getMessage());
            }
        }
        // Updating the APK or deliberately stopping the app (including instrumentation
        // startup) interrupts validation without providing any evidence about the GPU.
        if (reason == android.app.ApplicationExitInfo.REASON_USER_REQUESTED
                || reason == android.app.ApplicationExitInfo.REASON_PACKAGE_UPDATED) {
            getPreferences(0).edit().remove(GPU_CHECK_CUT).apply();
            android.util.Log.i("TensorFold", "Engine start interrupted, exit reason " + reason);
            return;
        }
        showInterruptedStart(marker, reason, status);
    }

    private boolean gpuCrashed(int reason, int status) {
        String key = gpuCheckKey();
        boolean crashed = StartCrash.gpu(reason, status, key.equals(getPreferences(0).getString(GPU_CHECK_CUT, null)));
        android.content.SharedPreferences.Editor e = getPreferences(0).edit();
        if (crashed) e.putString(key, GPU_CHECK_CRASH).remove(EngineSetup.gpuOverrideKey(this));
        if (!crashed && StartCrash.unknown(reason)) e.putString(GPU_CHECK_CUT, key); else e.remove(GPU_CHECK_CUT);
        e.apply();
        android.util.Log.w("TensorFold", "GPU self-check cut off, reason " + reason + ", status " + status + ", crash " + crashed);
        return crashed;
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
        reportInterruptedStart(text);
    }

    private void showInterruptedStart(String text, int reason, int status) {
        // Only the self-check marks the GPU: a first load on a phone that passed can also end when Android closes the
        // app for memory while it is in the background, which says nothing about the GPU.
        // The check loads the model too, so it is marked only when the app crashed in it.
        boolean inCheck = text.contains("Stage: GPU self-check") && gpuCrashed(reason, status);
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
                for (int i = 0; i < DRIVER_TEST_SETTINGS.length && !stoppedByUser && !destroyed; i++) {
                    final String[] row = DRIVER_TEST_SETTINGS[i];
                    final int stepIndex = i;
                    final String label = (i + 1) + "/" + DRIVER_TEST_SETTINGS.length + " " + row[0];
                    onUi(() -> setStatus("Driver test " + label + "…", MAGENTA, true));
                    final StringBuilder out = new StringBuilder();
                    final long[] t0 = {0};
                    String error = null;
                    try {
                        // The switches are set and put back while the test has the engine: a Connect caller that waits
                        // gets it next, and not all of them are in EngineSetup.
                        EngineBridge.generate(new EngineRuns.Run(), modelPath, GPU_CHECK_MESSAGES, () -> {
                            // Saved before the engine runs: if the GPU driver takes the app down, the next start shows
                            // the steps done so far and this one as the step that crashed.
                            saveDriverReport(report + label + ": the app closed during this step (crash)\n");
                            t0[0] = System.nanoTime();
                            try {
                                for (int k = 0; k < DRIVER_TEST_KEYS.length; k++) {
                                    if (row[k + 1] == null) Os.unsetenv(DRIVER_TEST_KEYS[k]);
                                    else Os.setenv(DRIVER_TEST_KEYS[k], row[k + 1], true);
                                }
                                Os.setenv("TF_VK_CACHE_MB", String.valueOf(1024 + 16 * stepIndex), true);
                            } catch (Exception e) {
                                throw new RuntimeException("could not set the engine switches", e);
                            }
                        }, delta -> {
                            out.setLength(0);
                            out.append(new String(delta, StandardCharsets.UTF_8));
                            if (out.indexOf(GPU_CHECK_EXPECT) >= 0 || out.length() > 120) EngineBridge.stop();
                        }, () -> {
                            try {
                                for (int k = 0; k <= DRIVER_TEST_KEYS.length; k++) {
                                    String key = k < DRIVER_TEST_KEYS.length ? DRIVER_TEST_KEYS[k] : "TF_VK_CACHE_MB";
                                    if (saved[k] == null) Os.unsetenv(key);
                                    else Os.setenv(key, saved[k], true);
                                }
                            } catch (Exception ignored) {
                            }
                        });
                    } catch (RuntimeException e) {
                        error = e.getMessage();
                    }
                    if (t0[0] == 0) {
                        if (error == null) break;   // Stop while the step waited for another caller's answer
                        t0[0] = System.nanoTime();
                    }
                    long secs = (System.nanoTime() - t0[0]) / 1_000_000_000L;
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
                // Here, not on the screen: the screen may be closed.
                driverReportFile().delete();
                onUi(() -> {
                    busy = false;
                    updateActionButton();
                    updateVoiceButton(voice.active());
                    setStatus("Ready", TEXT_MUTED, false);
                    showDriverReport("Driver test", report.toString());
                });
            }
        });
    }

    /**
     * The Fast Mode test: the same questions with one part of Fast Mode off at a time (see FastTest). The app's own
     * instructions and tools go with them, but no name, no own instruction and no connected account: the answers go into
     * a report that people post in public. Takes several minutes; Stop ends it.
     */
    private void runFastTest() {
        if (busy) {
            Toast.makeText(this, "Wait for the current answer to finish first.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!ModelSpec.current(this).isQwen4()) {
            Toast.makeText(this, "The Fast Mode test is for Qwen4. Switch to it first.", Toast.LENGTH_LONG).show();
            return;
        }
        final ModelSpec model = ModelSpec.current(this);
        final String modelPath = model.path(this), own = ModelList.instructions(this, model),
                system = systemInstructionOn("this phone (" + android.os.Build.MODEL + ")", model.label)
                        + (own.isEmpty() ? "" : " " + own) + "\n"
                        + AgentTools.systemBlock(new java.util.Date(), webSearchOn(), "", false, false, false, false, false);
        busy = true;
        stoppedByUser = false;
        lastSentMessages.clear();   // the engine reads the test last, not the private chat
        updateActionButton();
        // In the background Android may cut the engine off, and a good setting would look like a bad one.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final StringBuilder report = new StringBuilder(diagnostics()).append("Fast Mode test:\n");
        saveDriverReport(report.toString());
        worker.execute(() -> {
            try {
                for (int i = 0; i < FastTest.ROWS.length && !stoppedByUser && !destroyed; i++) {
                    final FastTest.Row row = FastTest.ROWS[i];
                    final int rowNo = i;
                    final String[] used = {null};
                    final String label = (i + 1) + "/" + FastTest.ROWS.length + " " + row.name;
                    for (int q = 0; q < FastTest.QUESTIONS.length && !stoppedByUser && !destroyed; q++) {
                        final String step = label + ", question " + (q + 1);
                        onUi(() -> setStatus("Fast Mode test " + step + "\u2026", MAGENTA, true));
                        final StringBuilder out = new StringBuilder();
                        final int[] tokens = {0};
                        final boolean[] looped = {false};
                        final long[] began = {0};
                        final EngineRuns.Run run = new EngineRuns.Run();
                        String error = null;
                        try {
                            String messages = new JSONArray()
                                    .put(new JSONObject().put("role", "system").put("content", system))
                                    .put(new JSONObject().put("role", "user").put("content", FastTest.QUESTIONS[q])).toString();
                            EngineBridge.generate(run, modelPath, messages, () -> {
                                began[0] = System.nanoTime();
                                EngineSetup.apply(this, row.fast, FastTest.REPLY_TOKENS);
                                try {
                                    for (java.util.Map.Entry<String, String> e : row.changed.entrySet()) {
                                        if (e.getValue() == null) Os.unsetenv(e.getKey());
                                        else Os.setenv(e.getKey(), e.getValue(), true);
                                    }
                                    // The app's own size once per row: it follows the free memory, and the engine
                                    // would load again for the second question.
                                    if (used[0] == null) {
                                        String chosen = Os.getenv("TF_VK_CACHE_MB");
                                        int mb = FastTest.cacheMb(rowNo, chosen == null ? 0 : Integer.parseInt(chosen));
                                        used[0] = mb > 0 ? String.valueOf(mb) : "";
                                        report.append(label).append(" (cache ").append(mb > 0 ? mb + " MB" : "automatic")
                                                .append(Os.getenv("TF_VK_Q2_PACK") == null ? ", no packed file" : ", packed file")
                                                .append(")\n");
                                    }
                                    if (!used[0].isEmpty()) Os.setenv("TF_VK_CACHE_MB", used[0], true);
                                } catch (Exception e) {
                                    throw new RuntimeException("could not set the engine switches", e);
                                }
                                // Saved first: if the phone closes the app, the next start shows how far it came.
                                saveDriverReport(report + "  the app closed during " + step + "\n");
                            }, delta -> {
                                out.setLength(0);
                                out.append(new String(delta, StandardCharsets.UTF_8));
                                tokens[0]++;
                                if (BridgesCore.repeatStart(out.toString()) >= 0) {
                                    looped[0] = true;
                                    EngineBridge.cancel(run);
                                }
                            }, () -> {
                                try {
                                    for (String name : FastTest.NOT_THE_APPS) Os.unsetenv(name);
                                } catch (Exception ignored) {
                                }
                                applyEngineEnv(fastModeOn());
                            });
                        } catch (Exception e) {
                            error = e.getMessage();
                        }
                        if (stoppedByUser || destroyed) break;   // half an answer says nothing
                        long secs = began[0] == 0 ? 0 : (System.nanoTime() - began[0]) / 1_000_000_000L;
                        String verdict = error != null ? "ERROR" : FastTest.verdict(looped[0], out.toString(), tokens[0]);
                        report.append(FastTest.line(q, verdict, tokens[0], secs,
                                error != null ? error + " " + out : out.toString()));
                        android.util.Log.i("TensorFold", "Fast Mode test " + step + ": " + verdict);
                        saveDriverReport(report.toString());
                    }
                }
                if (stoppedByUser) report.append("(stopped early)\n");
            } finally {
                // Here, not on the screen: the screen may be closed.
                driverReportFile().delete();
                onUi(() -> {
                    busy = false;
                    updateActionButton();
                    updateVoiceButton(voice.active());
                    setStatus("Ready", TEXT_MUTED, false);
                    if (!voice.active()) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    showDriverReport("Fast Mode test", report.toString());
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
                .setTitle(old ? DeviceSupport.TOO_OLD_TITLE : "Not tested on this phone yet")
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
        boolean crashed = GPU_CHECK_CRASH.equals(getPreferences(0).getString(gpuCheckKey(), null));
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
                        getPreferences(0).edit().putBoolean(EngineSetup.gpuOverrideKey(this), true).apply())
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
    private LinearLayout messages;
    private LinearLayout welcomeContainer;
    private View welcomeLogo, christmasGreeting;
    private LinearLayout errorCardContainer;

    private View statusDot;
    private TextView statusText;
    private ProgressBar statusSpinner;

    private LinearLayout composerBox;
    private EditText input;
    private TextView newChatBtn;
    // LocalFrontier Rooms in this chat screen (19 Dec 2026): the same bubbles and message box; what is typed
    // goes to the room as the phone's owner, other people and agents show with their names.
    private TextView topTitle;
    private String roomSlug;
    /** The server the open room is on: nothing written for it may go to another one. */
    private String roomServer;
    /** Photos and files for the room, and the button that adds them (only shown in a room). */
    private RoomAttach roomAttach;
    private TextView attachBtn;
    /** A post with attachments is on its way: the next one waits. */
    private boolean roomSending;
    /** "Not sent: ..." stays under the room until it is sent, removed or the room is left. */
    private String roomProblem;
    private long voiceSaidUntil;
    /** The "Not sent. Tap to send again." lines under messages that failed, by the mark they were sent with. */
    private final java.util.Map<String, View> roomUnsent = new java.util.HashMap<>();
    /** The room's first messages are on the screen: what comes after them is new and may be read aloud. */
    private boolean roomLoaded;
    /** This phone's own marks on what it sent, so its messages coming back are not shown or read again. */
    private final java.util.Set<String> roomSent = new java.util.HashSet<>();
    private String roomName;
    private volatile int roomEpoch;
    private RoomReactions roomReactions = new RoomReactions();
    /** What is under each message the server has (reactions, react, reply), by the message's id. */
    private final java.util.Map<String, RoomFoot> roomFeet = new java.util.HashMap<>();
    /** The same for what this phone just sent, by its mark, until the server's id for it is known. */
    private final java.util.Map<String, java.util.function.Consumer<RoomTalkCore.Message>> roomFootLater = new java.util.HashMap<>();
    /** The message being answered, and the line above the message box that says so. */
    private RoomTalkCore.Reply roomReply;
    private LinearLayout replyBar;
    private TextView replyText;
    /** The place being read is about to be put back; see keepPlace. */
    private boolean placePending;
    /** The older messages of the open room, and the line at the top that brings them. */
    private RoomTalkCore.Earlier earlier = new RoomTalkCore.Earlier();
    private TextView earlierLine;
    /** Pictures in older messages: this many load by themselves, the others on a tap, or the phone runs out of memory. */
    private static final int EARLIER_PICTURES = 20;
    private int earlierPictures;
    /** "Qwen, ...": what this phone sent that calls its model, by its mark, until the server has it. */
    private final java.util.Map<String, RoomCall> roomCalls = new java.util.HashMap<>();
    /** The answer being written or posted, and the newest call that came meanwhile. */
    private RoomAnswer roomAnswer;
    private RoomCall roomWaiting;
    /** The newest answer of this phone's own model in the open room, for a report about it; null when there is none. */
    private ReportAnswer.Answer roomLast;
    /** The line being submitted came from the microphone. */
    private boolean roomHeard;
    /** The action button stops Qwen in the room: nothing is typed, so there is nothing to send. */
    private boolean roomStop;
    private final java.util.LinkedHashSet<String> roomShown = new java.util.LinkedHashSet<>();
    private TextView canvasToggleBtn;
    private TextView groupBtn;
    private TextView settingsBtn;
    private TextView voiceBtn;
    private TextView actionBtn;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private volatile boolean busy = false;
    /** Connect's callers wait while this is true and the last run was a moment ago (EngineRuns.chatTurn). */
    private final java.util.function.BooleanSupplier inTurn = () -> busy && !this.destroyed;
    private boolean scrollPending = false;
    private int epoch = 0;
    private long genStartNano = 0;
    private long firstTokenNano = 0;
    private JSONArray history = new JSONArray();
    /** The bubbles as shown, {role, text} in order, so a saved chat can be drawn again; see ChatStore. */
    private JSONArray bubbles = new JSONArray();
    /** This turn's newest answer as saved: "Calling ..." may be added after it while its look-up still runs. */
    private JSONObject turnSaved;
    /** History and bubble counts before the current question, its text, and failed questions in a row. */
    private int turnHistoryMark = 0, turnBubbleMark = 0, turnViewMark = 0, failedTurns = 0;
    private String turnPrompt = null;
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
    /** The line that asks for this turn's drawing as a picture; and the same once it is drawn, until the reply is saved. */
    private String turnPicture = null;
    /** A picture was asked for by its name, and this phone cannot make any: the pen drew, and the answer says so. */
    private boolean turnForcedPen;
    private String turnDrew = null;
    // What the chat last drew, kept for this turn: the name for strokes the model sends unasked.
    private String turnSketchBefore = null;
    /** Canvas was opened for a drawing, not by the user: the chat goes on as a chat, not as HTML pages (a tester, Fold8,
     *  19 Dec 2026: "That's wonderful" after a whale got an HTML page read aloud). */
    private boolean sketchCanvas = false;
    /** Notes from memory for this turn's question (empty: none), and the history index of that question. */
    private String turnNotes = "";
    /** Today's date and time in front of this turn's question (BridgesCore.nowLine), from the second question on. */
    private String turnNow = "";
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
    /** "Report" in the menu of a long press on an answer. */
    private static final int REPORT_ITEM = 7361;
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
            String label = !chatRun.writing() && EngineBridge.busy()
                    ? String.format("Waiting: the model is answering elsewhere… %.0fs", secs)
                    : modelLoadedOnce
                    ? String.format("Thinking on device… %.1fs", secs)
                    : String.format("Loading model & prefill… %.1fs", secs);
            statusText.setText(label);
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
        if (!ModelSpec.current(this).isQwen4()) return "8-bit";
        return fastModeOn() ? "Fast mode" : "Exact mode";
    }

    /**
     * Longest reply in tokens: 768 in chat (the engine's own default of 256 cut answers short; a tester on an S25 Ultra
     * noticed, 11 Dec 2026), and in Canvas whatever the session has left after the prompt (EngineSetup.MAX_REPLY).
     * Canvas asks for a compact page, but 1024 was not enough: on the S26 Ultra (13 Dec 2026) four ribbon pages took
     * 678, 892, exactly 1024 and more than 1024 tokens, and a tap game on the Mac took 1446. 2048 was not enough
     * either when the model thought out loud first: a fireworks page was cut off at 2048 (S26, 14 Dec 2026).
     */
    static final int CHAT_REPLY_TOKENS = 768, CANVAS_REPLY_TOKENS = EngineSetup.MAX_REPLY;

    private void applyEngineEnv(boolean fastMode) {
        EngineSetup.apply(this, fastMode, canvasMode ? CANVAS_REPLY_TOKENS : CHAT_REPLY_TOKENS);
    }

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        pictureActions = new ImageActions(this, worker, b);
        documents = new Documents(this, worker, this::startDocumentChat, b);
        calls.restore(b);
        EngineBridge.redirectStderrForDebug(this);
        EngineBridge.RUNS.chatTurn = inTurn;
        FrontMemory.install(getApplication(), false);

        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);

        applyEngineEnv(fastModeOn());
        shown = new android.content.res.Configuration(getResources().getConfiguration());
        builtDensity = shown.densityDpi;
        builtFont = shown.fontScale;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.ime()
                                | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            } else {
                v.setPadding(
                        insets.getSystemWindowInsetLeft(),
                        insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(),
                        insets.getSystemWindowInsetBottom());
            }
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
            else if (roomWriting()) stopRoomAnswer();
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

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> { if (y < oldY && y < dp(80)) loadEarlier(false); });

        LinearLayout scrollContent = new LinearLayout(this);
        scrollContent.setOrientation(LinearLayout.VERTICAL);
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
        chatPane.addView(buildTelemetryBar(), new LinearLayout.LayoutParams(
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
                if (calls.heard(text)) return;
                // A half-typed message for the room is not replaced by what the microphone heard.
                String draft = roomSlug == null ? "" : input.getText().toString().trim();
                byUser = true;
                input.setText(text);
                roomHeard = true;
                submit();
                roomHeard = false;
                if (draft.isEmpty() || roomSlug == null) return;
                String left = input.getText().toString().trim();
                input.setText(left.isEmpty() ? draft : draft + " " + left);
                input.setSelection(input.length());
            }

            public void voiceStatus(String text) {
                // Why the voice stopped stays readable; the room's own line comes back every 4 seconds.
                voiceSaidUntil = voice != null && !voice.active() ? android.os.SystemClock.elapsedRealtime() + 15_000 : 0;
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
                    SoundPlayer.pauseAny();
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } else {
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
                updateVoiceButton(active);
                updateActionButton();
            }
        });
        voice.languageChoice(getPreferences(0).getString(VoiceLanguage.PREF, VoiceLanguage.SYSTEM));
        SpeechLoop.checkFinnishSupport(this, support -> {
            finnishSttSupport = support;
            String saved = getPreferences(0).getString(VoiceLanguage.PREF, VoiceLanguage.SYSTEM);
            voice.languageChoice(VoiceLanguage.effectiveChoice(saved, support));
        });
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
        updateActionButton();
        updateNewChatButton();
        updateVoiceButton(false);
        if (b != null) restoreScreen(b);
        showUnfinishedDriverTest();
        showEngineStartCrash();
        ConnectServer.onServingChanged = () -> onUi(this::updateConnectServingStatus);
        updateConnectServingStatus();
        simulatorGame(getIntent());
        // Android hands the link this task began with to every later start from the recent apps: it was answered then.
        boolean fresh = b == null && (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0;
        // A link to a room, or a sign-in's reply, comes first; the check then runs when that room closes or at the next start.
        boolean alert = fresh && (RoomAlertJob.tapped(getIntent()) || CommunityAlerts.tapped(getIntent())), linked = alert || fresh && getIntent().getData() != null;
        if (fresh) {
            Outlook.handleIntent(this, getIntent());   // the sign-in's reply, after Android had closed the app behind the browser
            roomsLink(getIntent());
            roomAlert(getIntent());
            communityAlert(getIntent());
        }
        RoomAlertJob.ensure(this);
        CommunityAlerts.ensure(this);
        if (!linked && !getIntent().getBooleanExtra("tf_sim_game", false)) maybeAutoGpuSelfCheck();
        watchOffline();
        watchThermal();
        if (pendantCameraDemo(getIntent())) return;
        // The first-run sheet (a name, what to help with), once; not over the emulator's game check.
        if (!PersonalStartSheet.shown(this) && !getIntent().getBooleanExtra("tf_sim_game", false)) {
            PersonalStartSheet.open(this, null);
        } else if (!alert && !getIntent().getBooleanExtra("tf_sim_game", false)) {
            // Release notes on the first three opens of a new version; never on the first-run sheet's open, nor in front
            // of the room that a notification was tapped for.
            WhatsNew.maybeShow(this, BuildConfig.DEBUG);
        }
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (Outlook.handleIntent(this, intent)) return;
        pendantCameraDemo(intent);
        roomsLink(intent);
        roomAlert(intent);
        communityAlert(intent);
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

    /** Connected, whether or not the bridges are open (after the free day they are not). */
    private boolean serviceConnected(String service) {
        switch (service) {
            case "Gmail": return Gmail.connected(this);
            case "Calendar": return GoogleCalendar.connected(this);
            case "Google Drive": return GoogleDrive.connected(this);
            case "Slack": return SlackConnection.connected(this);
            case "Outlook": return Outlook.connected(this);
            default: return false;
        }
    }

    /**
     * The bridges' free day, looked at when the app comes to the front: it starts for accounts that were connected
     * before there was one, and the app asks to subscribe once when it is over.
     */
    private void bridgeDay() {
        for (String s : new String[]{"Gmail", "Calendar", "Google Drive", "Slack", "Outlook"})
            if (serviceConnected(s) && (!s.equals("Outlook") || Outlook.builtInClientId(this))) { BridgeAccess.connected(this); break; }
        if (BridgeAccess.askNow(this)) Premium.show(this);
    }

    /** Google Play answered, or a purchase came through: the free day, the rows in an open Settings, and the question. */
    private void premiumChanged() {
        if (destroyed || isFinishing()) return;
        setGoogleBadges();
        if (dayRow != null) {
            String line = BridgeAccess.line(this);
            dayRow.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
            android.view.View words = dayRow.getChildAt(0);
            if (words instanceof LinearLayout && ((LinearLayout) words).getChildAt(1) instanceof TextView)
                ((TextView) ((LinearLayout) words).getChildAt(1)).setText(line);
        }
        setRowBadge(outlookRow, outlookBadge());
        if (premiumRow != null && premiumRow.getChildAt(1) instanceof TextView)
            ((TextView) premiumRow.getChildAt(1)).setText(Premium.active(this) ? "Active" : "Subscribe");
        if (inFront) bridgeDay();
    }

    private LinearLayout dayRow, premiumRow, outlookRow, phoneRow;
    private android.widget.Switch phoneSwitch;
    private boolean phoneShown;   // what the switch last showed by itself: anything else is the user's own change

    private void refreshPhoneControlRow() {
        if (!PhoneControl.EDITION) return;
        if (phoneSwitch != null && phoneSwitch.isChecked() == phoneShown) {
            phoneShown = PhoneControl.ready(this);
            phoneSwitch.setChecked(phoneShown);
        }
        if (phoneRow != null) {
            setRowSubtitle(phoneRow, PhoneControl.setupStatusSubtitle(this));
            setRowBadge(phoneRow, PhoneControl.setupStatusBadge(this));
        }
    }
    private final Runnable premiumWatch = this::premiumChanged;
    private boolean inFront;
    /**
     * Mail, events, documents or Slack messages were read for this answer. Their text could tell the model to put it
     * into a web search, so none runs after them; the user can ask for one in the next message.
     */
    private boolean turnReadPrivate;
    /** The Premium screen was opened for this question: once is enough, however often the model tries. */
    private boolean turnAskedPremium;
    /** Results of built-in web searches in this chat, and the note the saved chat keeps in place of each (saveChat). */
    private final java.util.Map<String, String> notSaved = new java.util.HashMap<>();

    /** The model can search the web in this chat: with the user's own key, or built in (Play builds, turned on). */
    private boolean webSearchOn() { return WebSearch.key(this) != null || BuiltInSearch.on(this); }

    private void askPremium() {
        if (turnAskedPremium || roomSlug != null || isFinishing()) return;
        turnAskedPremium = true;
        Premium.show(this);
    }

    /** The service of a tool call that is connected but waits for Premium now that the free day is over, else null. */
    private String lockedService(String tool) {
        String s = Accounts.service(tool);
        if (s == null || !serviceConnected(s)) return null;
        return (s.equals("Outlook") ? OutlookTools.open(this) : BridgeAccess.open(this)) ? null : s;
    }

    private static boolean readsPrivate(String tool) {
        return Accounts.service(tool) != null;
    }

    private String outlookBadge() {
        return OutlookTools.usable(this) ? "On" : OutlookTools.open(this) || Outlook.connected(this) ? "Off" : "Premium";
    }

    /** Where the user gets a service that is not connected: Gmail, Calendar and Drive are only in the Play version. */
    private static String serviceWhere(String service) {
        boolean google = service.equals("Gmail") || service.equals("Calendar") || service.equals("Google Drive");
        if (google && !Gmail.OFFERED) return service + " is in the Google Play version of LocalFrontier";
        return "connect it in Settings";
    }

    /** Where the Rooms page leads. Settings may be open under it: it stays, with its unsaved changes, until a room opens. */
    private final RoomsScreen.RoomOpener roomOpener = new RoomsScreen.RoomOpener() {
        @Override public boolean open(String slug, String name) {
            if (busy && autoCheck == null && slug != null) {   // enterRoom ends the GPU check
                Toast.makeText(ChatActivity.this, "Wait for the current answer to finish first.", Toast.LENGTH_SHORT).show();
                return false;
            }
            if (settingsDialog != null) settingsDialog.dismiss();
            enterRoom(slug, name);
            return true;
        }

        @Override public void connected() {
            // Settings with its own Rooms fields (Group mode builds) would save the older address over the new one.
            if (FaceToFaceStore.OFFERED && settingsDialog != null) settingsDialog.dismiss();
            if (roomTalk != null) roomTalk.refresh();
            if (settingsDialog != null) {
                setRowBadge(settingsRoomsRow, "Connected");
                setRowBadge(settingsRoomsMenuRow, "Connected");
            }
        }
    };

    /** A scanned or tapped localfrontier-rooms:// link (the Add a phone QR code) opens Rooms, which asks first. */
    private void roomsLink(android.content.Intent intent) {
        if (intent == null || intent.getData() == null) return;
        if (!"localfrontier-rooms".equals(intent.getData().getScheme())) return;
        String link = intent.getDataString();
        intent.setData(null);
        RoomsScreen.openLink(this, link, roomOpener);
    }

    /** A tapped notification about an answer or a mention opens its room; the rooms list when that install is not the connected one. */
    private void roomAlert(android.content.Intent intent) {
        if (!RoomAlertJob.tapped(intent)) return;
        String[] room = RoomAlertJob.take(this, intent);
        RoomsScreen.close(this);
        if (room == null) { RoomsScreen.open(this, roomOpener); return; }
        if (!room[0].equals(roomSlug)) { roomOpener.open(room[0], room[1]); return; }
        if (settingsDialog != null) settingsDialog.dismiss();   // the room is open already, with what was typed in it
        scrollToBottom(true);
    }

    /** A tapped notification of the community opens its room over the Rooms page. */
    private void communityAlert(android.content.Intent intent) {
        if (!CommunityAlerts.tapped(intent)) return;
        HostedStore.Place room = CommunityAlerts.take(this, intent);
        if (room != null && CommunityRoom.isOpen(this, room.slug)) { HostedPage.closeAll(this); return; }
        RoomsScreen.close(this);
        RoomsScreen.open(this, roomOpener);
        if (room != null) CommunityRoom.open(this, room.slug, room.name);
    }

    // ── LocalFrontier Rooms in the chat screen ─────────────────────────

    /** Shows a room in this screen: its messages as bubbles, the message box posting to it. */
    void enterRoom(String slug, String name) {
        if (slug != null && !slug.isEmpty()) endAutoCheck();
        if (busy) return;
        messageTo = null;   // the question was the private chat's
        messageByMail = false;
        if (slug == null || slug.isEmpty()) {
            backToChat();
            return;
        }
        dropRoomAnswer();
        slackNext.clear();
        roomSlug = slug;
        roomServer = RoomTalkStore.load(this).serverUrl;
        roomName = name == null || name.isEmpty() ? slug : name;
        final int my = ++roomEpoch;
        roomLast = null;
        roomShown.clear();
        roomSent.clear();
        roomUnsent.clear();
        roomReactions = new RoomReactions();
        clearFeet();
        noEarlier();
        roomLoaded = false;
        roomProblem = null;
        roomAttach.clear();
        updateAttachButton();
        voice.room(true);
        messages.removeAllViews();
        remixRows.clear();
        welcomeContainer.setVisibility(View.GONE);
        if (topTitle != null) topTitle.setText(roomName);
        input.setHint(composerHint());
        setStatus("Room \u00b7 " + roomName, DOT_READY, false);
        pollRoom(my);
    }

    /** "Chat with <model>" in the rooms list: the one-to-one chat as it was before the room opened. */
    private void backToChat() {
        if (roomSlug == null) return;
        exitRoom();
        messages.removeAllViews();
        remixRows.clear();
        boolean any = false;
        for (int i = 0; bubbles != null && i < bubbles.length(); i++) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b == null) continue;
            any = true;
            if ("user".equals(b.optString("role"))) addUserBubble(b.optString("text"));
            else addSavedReply(b, canvasMode);
        }
        welcomeContainer.setVisibility(any ? View.GONE : View.VISIBLE);
        refreshModelCheck();
        scrollToBottom(true);
    }

    /** Back to the model chat: called by + New and by opening a saved chat. */
    private void exitRoom() {
        if (roomSlug == null) return;
        dropRoomAnswer();
        roomSlug = null;
        roomName = null;
        roomEpoch++;
        clearFeet();
        noEarlier();
        roomShown.clear();
        roomAttach.clear();
        updateAttachButton();
        voice.room(false);
        if (topTitle != null) topTitle.setText(ModelSpec.current(this).label + " \u25BE");
        input.setHint(composerHint());
        setStatus("Ready", DOT_READY, false);
        // After whatever closed the room: a chat that is opened next must not find the screen busy.
        uiHandler.post(this::maybeAutoGpuSelfCheck);
    }

    /** The phone was connected to another Rooms server meanwhile: the room closes, and what was not sent is not sent there. */
    private boolean roomMoved() {
        if (roomSlug == null || RoomTalkStore.load(this).serverUrl.equals(roomServer)) return false;
        backToChat();
        Toast.makeText(this, "Rooms is connected to another server now. Open the room again.", Toast.LENGTH_LONG).show();
        return true;
    }

    /** The open room whose next look waits until the app is on the screen again (onStart). */
    private int roomHeld = -1;

    private void pollRoom(int my) {
        final String slug = roomSlug;
        final int asOf = roomReactions.clock();
        new Thread(() -> {
            java.util.List<RoomTalkCore.Message> got = null;
            String problem = null;
            try { got = RoomsScreen.fetchMessages(this, slug); }
            catch (Exception e) { problem = RoomsScreen.describe(e); }
            final java.util.List<RoomTalkCore.Message> list = got;
            final String err = problem;
            onUi(() -> {
                if (my != roomEpoch || roomMoved()) return;
                // With the voice on, this line says what it is doing (listening, speaking); while sending, how far it is.
                if (roomProblem != null && !roomAttach.any()) roomProblem = null;
                boolean quiet = !roomSending && roomAnswer == null && (!voice.active() || voice.resting())
                        && android.os.SystemClock.elapsedRealtime() >= voiceSaidUntil;
                if (roomProblem != null) { if (quiet) setStatus(roomProblem, DOT_READY, false); }
                else if (err != null && !roomSending && !roomWriting()) setStatus("Room: " + err + ". Trying again\u2026", DOT_READY, false);
                else if (quiet) setStatus(voice.resting() ? SpeechLoop.RESTING : "Room \u00b7 " + roomName, DOT_READY, false);
                if (list != null) {
                    boolean first = !roomLoaded;
                    roomLoaded = true;
                    String me = RoomsScreen.ownerHandle(this);
                    roomReactions.me(RoomsScreen.reactionHandles(this));
                    roomReactions.guess(RoomsScreen.guessedHandle(this));
                    boolean again = !first && earlier.skipped(list);
                    if (again) startAgain(list);
                    for (RoomTalkCore.Message m : list) {
                        if (m.id == null) continue;
                        roomReactions.polled(m.id, m.reactions, asOf);
                        RoomFoot foot = roomFeet.get(m.id);
                        if (foot != null) foot.message = m;
                        if (!m.clientId.isEmpty()) {   // stored although its answer was lost
                            View note = roomUnsent.remove(m.clientId);
                            if (note != null) messages.removeView(note);
                            if (!roomSending) roomAttach.arrived(m.clientId);
                            footNow(m.clientId, m);
                        }
                        if (!first && earlier.later(m) || !roomShown.add(m.id) || roomSent.contains(m.clientId)) continue;
                        boolean mine = me != null && me.equalsIgnoreCase(m.sender);
                        if (mine) addOwnRoomMessage(m, null, false);
                        else addRoomReply(m, false);
                        if (!first && !mine && voice.active() && !roomTalkHere()) {
                            voice.announce(RoomReadout.line(m.fromName.isEmpty() ? m.sender : m.fromName, m.body,
                                    !m.imageUrl.isEmpty(), !m.audioUrl.isEmpty(), m.fileName));
                        }
                    }
                    refreshFeet();
                    if (first) earlier.opened(list);
                    if (first || again) {
                        showEarlierLine();
                        scrollToBottom(true);
                    }
                    RoomsScreen.seen(this, roomServer, slug, list, hasWindowFocus());
                    // After the messages are on screen: Qwen's answer goes below its question.
                    for (RoomTalkCore.Message m : list) if (m.id != null && !m.clientId.isEmpty()) serverHas(m.clientId);
                }
                uiHandler.postDelayed(() -> {
                    if (my != roomEpoch || destroyed) return;
                    if (RoomAlertJob.onScreen) pollRoom(my); else roomHeld = my;
                }, 4000);
            });
        }, "room-poll").start();
    }

    /**
     * The phone slept while more than a page came: what is older than this page goes, and scrolling up brings it back
     * together with what was missed. What was not sent yet, or only just, stays.
     */
    private void startAgain(java.util.List<RoomTalkCore.Message> page) {
        if (earlierLine != null) messages.removeView(earlierLine);
        noEarlier();
        earlier.opened(page);
        for (RoomFoot foot : new java.util.ArrayList<>(roomFeet.values())) {
            RoomTalkCore.Message m = foot.message;
            if (!earlier.later(m)) continue;
            int from = messages.indexOfChild(foot.first), to = messages.indexOfChild(foot);
            if (from >= 0 && to >= from) messages.removeViews(from, to - from + 1);
            roomFeet.remove(m.id);
            roomShown.remove(m.id);
            roomSent.remove(m.clientId);
        }
    }

    private void noEarlier() {
        earlier = new RoomTalkCore.Earlier();
        earlierLine = null;
        earlierPictures = 0;
    }

    /** Brings the messages before the oldest one here. They are only shown: never answered by Qwen, never read aloud. */
    private void loadEarlier(boolean tapped) {
        if (roomSlug == null) return;
        final RoomTalkCore.Earlier way = earlier;
        final String before = way.ask(tapped);
        if (before == null || roomMoved()) return;
        showEarlierLine();
        final String slug = roomSlug;
        final int my = roomEpoch, asOf = roomReactions.clock();
        new Thread(() -> {
            java.util.List<RoomTalkCore.Message> got = null;
            try { got = RoomsScreen.fetchEarlier(this, slug, before); }
            catch (Exception e) { android.util.Log.i("TensorFold", "room: the earlier messages did not come"); }
            final java.util.List<RoomTalkCore.Message> page = got;
            onUi(() -> {
                if (my != roomEpoch || way != earlier || roomMoved()) return;
                if (page == null) way.failed();
                else addEarlier(way.took(page, m -> roomShown.contains(m.id) || roomSent.contains(m.clientId)), asOf);
                showEarlierLine();
            });
        }, "room-earlier").start();
    }

    /** Above the oldest message on the screen; what is being read stays where it is. */
    private void addEarlier(java.util.List<RoomTalkCore.Message> old, int asOf) {
        if (old.isEmpty()) return;
        String me = RoomsScreen.ownerHandle(this);
        holdPlace(() -> {
            LinearLayout list = messages, rows = new LinearLayout(this);
            ReportAnswer.Answer newest = roomLast;
            boolean place = placePending, end = scrollPending;
            // Drawn as every other message, into a list of their own; nothing scrolls for them.
            placePending = scrollPending = true;
            messages = rows;
            try {
                for (RoomTalkCore.Message m : old) {
                    roomShown.add(m.id);
                    roomReactions.polled(m.id, m.reactions, asOf);
                    boolean tap = !m.imageUrl.isEmpty() && ++earlierPictures > EARLIER_PICTURES;
                    if (me != null && me.equalsIgnoreCase(m.sender)) addOwnRoomMessage(m, null, tap);
                    else addRoomReply(m, tap);
                }
            } finally {
                messages = list;
                placePending = place;
                scrollPending = end;
                if (newest != null) roomLast = newest;
            }
            for (int at = earlierLine == null ? 0 : 1; rows.getChildCount() > 0; at++) {
                View row = rows.getChildAt(0);
                rows.removeViewAt(0);
                list.addView(row, at);
            }
        });
    }

    private void showEarlierLine() {
        String words = earlier.line();
        if (words.isEmpty()) {
            if (earlierLine != null) holdPlace(() -> messages.removeView(earlierLine));
            earlierLine = null;
            return;
        }
        if (earlierLine == null) {
            earlierLine = new TextView(this);
            earlierLine.setTextSize(13);
            earlierLine.setGravity(Gravity.CENTER);
            earlierLine.setMinHeight(dp(44));
            earlierLine.setPadding(dp(10), dp(4), dp(10), dp(10));
            earlierLine.setOnClickListener(v -> loadEarlier(true));
            messages.addView(earlierLine, 0, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        earlierLine.setText(words);
        earlierLine.setTextColor(earlier.more() ? LAVENDER : TEXT_MUTED);
        earlierLine.setClickable(earlier.more());
    }

    /**
     * As keepPlace, for a change above what is being read: the place is put right after the new layout and before it is
     * drawn, so nothing jumps, also when a finger has just thrown the list upwards.
     */
    private void holdPlace(Runnable change) {
        View found = null;
        int top = scroll.getScrollY() - messages.getTop();
        for (int i = 0; found == null && i < messages.getChildCount(); i++) {
            View child = messages.getChildAt(i);
            if (child != earlierLine && child.getBottom() > top) found = child;
        }
        if (found == null || placePending || scrollPending) {   // that one looks after this change too
            change.run();
            return;
        }
        final View stays = found;
        final int before = stays.getTop();
        change.run();
        placePending = true;
        scroll.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                placePending = false;
                int moved = stays.getTop() - before;
                if (moved == 0 || stays.getParent() != messages) return true;
                scroll.scrollBy(0, moved);
                scroll.fling(0);   // a throw still going on would bring the old place back
                return true;
            }
        });
        scroll.invalidate();
    }

    /** "Talk in room" (test builds only) speaks this room's messages by itself. */
    private boolean roomTalkHere() {
        if (!GroupEdition.OFFERED) return false;
        RoomTalkStore.Config c = RoomTalkStore.load(this);
        return c.ready() && c.roomSlug.equals(roomSlug);
    }

    /** A spoken conversation listens on after a post. */
    private void listenOn() { if (voice.active() && !roomTalkHere()) voice.listenOn(); }

    private void postToRoom(String text) {
        if (roomMoved()) return;
        boolean getting = roomAttach.copying();
        if (roomAttach.any() && !roomSending && !getting) {
            postAttachments(text);
            return;
        }
        // Words alone never wait for an upload. Typed words meant for a file that is still being fetched stay in the box.
        if (text.isEmpty() || getting && !voice.active()) {
            setStatus(getting ? "Getting the file. Try again in a moment." : "Still sending. Try again in a moment.", MAGENTA, true);
            listenOn();
            return;
        }
        postWords(text);
    }

    private void postWords(String text) {
        input.setText("");
        RoomTalkCore.Reply reply = takeReply();
        String once = java.util.UUID.randomUUID().toString();
        int at = messages.getChildCount();
        addOwnQuote(reply);
        roomLinks(addUserBubble(text), text, Color.WHITE);
        View bubble = messages.getChildAt(messages.getChildCount() - 1);
        View first = messages.getChildAt(at);
        roomFootLater.put(once, m -> addFoot(m, first, bubble, true));
        roomSent.add(once);
        if (callsQwen(text)) roomCalls.put(once, new RoomCall(RoomQwenCore.question(text, roomHeard), once, false));
        sendWords(text, once, reply, bubble, false, () -> { });
        listenOn();
    }

    /**
     * The same mark at every try, so a lost answer does not store the words twice. {@code qwen}: the words are the
     * model's and go out as the phone, not as its owner. {@code tried} runs after the try, sent or not, while the room is open.
     */
    private void sendWords(String text, String once, RoomTalkCore.Reply reply, View bubble, boolean qwen, Runnable tried) {
        final String slug = roomSlug, name = roomName;
        final int my = roomEpoch;
        final RoomTalkStore.Config cfg = RoomTalkStore.load(this);
        new Thread(() -> {
            String problem = null;
            String id = null;
            // The room was left, or the phone connected elsewhere, just now: Qwen's answer goes nowhere.
            if (qwen && (destroyed || my != roomEpoch || !RoomTalkStore.load(this).serverUrl.equals(cfg.serverUrl))) return;
            try { id = qwen ? RoomsScreen.postAsPhone(this, cfg, slug, text, once) : RoomsScreen.postAsOwner(this, cfg, slug, text, once, null, reply); }
            catch (Exception e) { problem = RoomsScreen.describe(e); }
            final String err = problem;
            final String postedId = id;
            onUi(() -> {
                if (my != roomEpoch) {
                    if (err != null) Toast.makeText(this, (qwen ? "Qwen's answer was not sent to " : "Not sent to ") + name + ": " + text, Toast.LENGTH_LONG).show();
                    return;
                }
                if (postedId != null) {
                    roomShown.add(postedId);
                    String from = qwen ? RoomsScreen.phoneHandle(this) : RoomsScreen.ownerHandle(this);
                    footNow(once, new RoomTalkCore.Message(postedId, from, qwen ? "Qwen" : "", text, "", !qwen));
                }
                if (err != null) notSent(text, once, reply, bubble, err, qwen);
                else serverHas(once);
                tried.run();
            });
        }, "room-send").start();
    }

    /** Under the message that failed, until it is sent. */
    private void notSent(String text, String once, RoomTalkCore.Reply reply, View bubble, String err, boolean qwen) {
        TextView note = new TextView(this);
        note.setText("Not sent: " + err + ". Tap to send again.");
        note.setTextSize(13);
        note.setTextColor(0xFFFF93F3);
        note.setGravity(qwen ? Gravity.START : Gravity.END);
        note.setPadding(dp(qwen ? 4 : 44), dp(6), dp(qwen ? 44 : 4), dp(14));
        note.setOnClickListener(v -> {
            if (roomMoved()) return;
            messages.removeView(note);
            roomUnsent.remove(once);
            sendWords(text, once, reply, bubble, qwen, () -> { });
        });
        roomUnsent.put(once, note);
        int at = messages.indexOfChild(bubble);
        messages.addView(note, at < 0 ? messages.getChildCount() : at + 1, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        if (at < 0 || at + 2 >= messages.getChildCount()) scrollToBottom(true);
        voice.announce(qwen ? "Qwen's answer was not sent to the room."
                : "Your message was not sent: " + RoomReadout.shortened(RoomReadout.words(text)));
    }

    // ── Reactions and replies in a room ("we dont have replies or reactions in localfrontier rooms", 27 Dec 2026) ──

    private final RoomFoot.Host footHost = new RoomFoot.Host() {
        @Override public void pick(RoomFoot foot) { openEmojis(foot, !foot.open()); }

        @Override public void react(RoomFoot foot, String emoji) {
            if (roomMoved()) return;
            if (foot.open()) openEmojis(foot, false);
            roomReactions.tap(foot.message.id, emoji);
            refreshFeet();
            sendReactions(roomReactions, roomSlug, RoomTalkStore.load(ChatActivity.this));
        }

        @Override public void reply(RoomFoot foot) {
            setReply(RoomTalkCore.Reply.to(foot.message));
            input.requestFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(input, 0);
            scrollToBottom(false);
        }
    };

    private void clearFeet() {
        roomFeet.clear();
        roomFootLater.clear();
        setReply(null);
    }

    /** The reactions and buttons under a message that goes from {@code first} to {@code last} in the list. */
    private void addFoot(RoomTalkCore.Message m, View first, View last, boolean own) {
        int at = messages.indexOfChild(last);
        if (m.id.isEmpty() || at < 0 || roomFeet.containsKey(m.id)) return;
        RoomFoot foot = new RoomFoot(this, m, first, own, roomReactions, footHost);
        roomFeet.put(m.id, foot);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(4);
        keepPlace(null, () -> {
            ((LinearLayout.LayoutParams) last.getLayoutParams()).bottomMargin = 0;
            messages.addView(foot, at + 1, lp);
        });
    }

    private void footNow(String once, RoomTalkCore.Message m) {
        java.util.function.Consumer<RoomTalkCore.Message> later = roomFootLater.remove(once);
        if (later != null) later.accept(m);
    }

    private void refreshFeet() {
        java.util.List<RoomFoot> stale = new java.util.ArrayList<>();
        for (RoomFoot f : roomFeet.values()) if (f.stale()) stale.add(f);
        if (!stale.isEmpty()) keepPlace(null, () -> { for (RoomFoot f : stale) f.refresh(); });
    }

    /** Only one message has its emojis open. */
    private void openEmojis(RoomFoot foot, boolean show) {
        keepPlace(foot, () -> { for (RoomFoot f : roomFeet.values()) f.open(show && f == foot); });
        if (show) foot.post(() -> foot.requestRectangleOnScreen(new android.graphics.Rect(0, 0, foot.getWidth(), foot.getHeight())));
    }

    /** Sends what was tapped, one after the other, also when the room is left meanwhile. */
    private void sendReactions(RoomReactions all, String slug, RoomTalkStore.Config cfg) {
        final RoomReactions.Ask ask = all.next();
        if (ask == null) return;
        new Thread(() -> {
            JSONObject got = null;
            String problem = null;
            try { got = RoomsScreen.react(cfg, slug, ask); }
            catch (Exception e) { problem = RoomsScreen.describe(e); }
            final JSONObject answer = got;
            final String err = problem;
            onUi(() -> {
                if (answer == null) {
                    if (all.failed()) Toast.makeText(this, "Reaction not sent: " + err + ".", Toast.LENGTH_LONG).show();
                } else {
                    boolean done = all.answered(RoomReactions.parse(answer.optJSONObject("reactions")), answer.isNull("from") ? "" : answer.optString("from"));
                    RoomsScreen.keepReactionHandles(this, cfg, all.handles(), all.guess());
                    if (!done) Toast.makeText(this, "This reaction can only be removed where it was made.", Toast.LENGTH_LONG).show();
                }
                if (all == roomReactions) refreshFeet();
                sendReactions(all, slug, cfg);
            });
        }, "room-react").start();
    }

    private void setReply(RoomTalkCore.Reply reply) {
        roomReply = reply;
        replyBar.setVisibility(reply == null ? View.GONE : View.VISIBLE);
        if (reply != null) replyText.setText("Replying to " + quotedName(reply) + ": " + reply.line());
    }

    /** The reply goes with the message being sent now. */
    private RoomTalkCore.Reply takeReply() {
        RoomTalkCore.Reply reply = roomReply;
        setReply(null);
        return reply;
    }

    private String quotedName(RoomTalkCore.Reply reply) {
        RoomFoot foot = roomFeet.get(reply.id);
        return foot != null ? foot.who() : RoomFoot.name(reply.from);
    }

    private View quoted(RoomTalkCore.Reply reply) {
        return RoomFoot.quote(this, quotedName(reply), reply, () -> {
            RoomFoot foot = roomFeet.get(reply.id);
            if (foot == null) {
                Toast.makeText(this, earlier.more() ? "That message is further back. Load earlier messages at the top."
                        : "That message is further back than this screen goes.", Toast.LENGTH_SHORT).show();
                return;
            }
            scroll.smoothScrollTo(0, Math.max(0, messages.getTop() + foot.first.getTop() - dp(12)));
            foot.first.setAlpha(0.3f);
            foot.first.animate().alpha(1f).setDuration(1200);
        });
    }

    /** Above the owner's own message: what it answers. */
    private void addOwnQuote(RoomTalkCore.Reply reply) {
        if (reply == null) return;
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.END);
        row.addView(quoted(reply));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(44);
        lp.bottomMargin = dp(3);
        messages.addView(row, lp);
    }

    private View buildReplyBar() {
        replyBar = new LinearLayout(this);
        replyBar.setGravity(Gravity.CENTER_VERTICAL);
        replyBar.setVisibility(View.GONE);
        replyText = RoomFoot.text(this, "", 13, TEXT_SOFT, 1);
        replyText.setPadding(dp(14), 0, dp(6), 0);
        replyBar.addView(replyText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = RoomFoot.text(this, "\u2715", 15, TEXT_SOFT, 1);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Do not reply");
        close.setOnClickListener(v -> setReply(null));
        replyBar.addView(close, new LinearLayout.LayoutParams(dp(40), dp(40)));
        return replyBar;
    }

    /**
     * Something in the list changes its height: {@code anchor} (null: what is read at the top of the screen) stays
     * where it is, and whoever was at the end stays at the end. Near the end is not enough: a finger may be on a pill.
     */
    private void keepPlace(View anchor, Runnable change) {
        boolean pending = placePending || scrollPending;   // that one looks after this change too
        if (pending || anchor == null && belowScreen() <= dp(3)) {
            change.run();
            if (!pending) scrollToBottom(false);
            return;
        }
        int top = scroll.getScrollY() - messages.getTop();
        for (int i = 0; anchor == null && i < messages.getChildCount(); i++) {
            if (messages.getChildAt(i).getBottom() > top) anchor = messages.getChildAt(i);
        }
        change.run();
        if (anchor == null) return;
        final View stays = anchor;
        final int before = anchor.getTop();
        placePending = true;
        scroll.post(() -> {
            placePending = false;
            if (stays.getTop() != before) scroll.scrollBy(0, stays.getTop() - before);
        });
    }

    // "Qwen, what should we do tonight?" in a room (24 Dec 2026): the model on this phone answers for everyone
    // to read. Only what the person writes or says here calls it, so phones in one room never answer each other.

    /** A message that calls the model, waiting until the server has it. */
    private static final class RoomCall {
        final String text, once;
        final boolean file;
        RoomCall(String text, String once, boolean file) { this.text = text; this.once = once; this.file = file; }
    }

    private static final class RoomAnswer {
        final RoomCall call;
        final String once = java.util.UUID.randomUUID().toString();
        final EngineRuns.Run run = new EngineRuns.Run();
        View box;
        TextView body;
        String raw = "", status = "", model = "";
        int pieces;
        /** It repeated itself and was ended for that; what came before is a whole answer. */
        boolean loops;
        /** Written, and on its way to the server: it can no longer be stopped. */
        boolean posting;
        RoomAnswer(RoomCall call) { this.call = call; }
    }

    /** "Talk in room" answers in its room by itself, so this stays silent there. */
    private boolean callsQwen(String text) { return !roomTalkHere() && RoomQwenCore.calls(text, roomHeard); }

    private boolean roomWriting() { return roomAnswer != null && !roomAnswer.posting; }

    /** The server has the message with this mark. When it called Qwen, that is answered now, once. */
    private void serverHas(String once) {
        RoomCall call = roomCalls.remove(once);
        if (call == null || roomSlug == null) return;
        if (roomAnswer != null) roomWaiting = call;
        else answerInRoom(call);
    }

    private void answerInRoom(RoomCall call) {
        if (roomTalkHere()) return;
        if (checkModelFiles() != null) {
            roomLine("Qwen isn't ready on this phone yet.");
            return;
        }
        final RoomAnswer a = new RoomAnswer(call);
        roomAnswer = a;
        addRoomReply(new RoomTalkCore.Message("", "", "Qwen", "\u2026", "", false), false);
        a.box = messages.getChildAt(messages.getChildCount() - 1);
        a.body = (TextView) ((LinearLayout) a.box).getChildAt(1);
        scrollToBottom(true);
        voice.generationStarted();
        updateActionButton();
        final String slug = roomSlug;
        new Thread(() -> {
            // Read again: the last poll may be from before the newest messages and Qwen's own last answer.
            java.util.List<RoomTalkCore.Message> got = new java.util.ArrayList<>();
            try { got = RoomsScreen.fetchMessages(this, slug); }
            catch (Exception e) { android.util.Log.i("TensorFold", "room answer: the room could not be read, only the question is used"); }
            final java.util.List<RoomTalkCore.Message> list = got;
            onUi(() -> { if (roomAnswer == a && !roomMoved()) writeInRoom(a, list); });
        }, "room-qwen").start();
        roomStatus(a);
    }

    /** Only the room goes to the model: nothing of the private chat, its notes or its tools. */
    private void writeInRoom(RoomAnswer a, java.util.List<RoomTalkCore.Message> list) {
        String owner = RoomsScreen.ownerHandle(this), phone = RoomsScreen.phoneHandle(this), asker = owner;
        java.util.List<RoomQwenCore.Line> before = new java.util.ArrayList<>();
        for (RoomTalkCore.Message m : list) {
            String who = m.fromName.isEmpty() ? m.sender : m.fromName;
            if (m.clientId.equals(a.call.once)) asker = who;
            else before.add(new RoomQwenCore.Line(phone != null && phone.equalsIgnoreCase(m.sender) ? "Qwen (you)" : who, m.body));
        }
        final String sent;
        try {
            sent = new JSONArray()
                    .put(new JSONObject().put("role", "system").put("content", RoomQwenCore.SYSTEM))
                    .put(new JSONObject().put("role", "user").put("content",
                            RoomQwenCore.prompt(before, asker, a.call.text, a.call.file, ChatContext::tokens))).toString();
        } catch (JSONException e) {
            roomAnswered(a, "Qwen could not answer.");
            return;
        }
        lastSentMessages.clear();   // the engine has read the room last, not the private chat
        a.model = modelForReport();
        final String modelPath = ModelSpec.current(this).path(this);
        android.util.Log.i("TensorFold", "room answer: begins, about " + ChatContext.tokens(sent) + " tok to read");
        worker.execute(() -> {
            String problem = null;
            try {
                Boolean gpuOk = a.run.cancelled() ? null : gpuSelfCheck(modelPath, a.run);
                if (gpuOk != null && !gpuOk) problem = "Qwen can't run on this phone's GPU yet.";
                else if (gpuOk != null) {
                    final boolean firstLoad = !modelLoadedOnce;
                    if (firstLoad) markEngineStart("model load and first reply");
                    try {
                        EngineBridge.generate(a.run, modelPath, sent,
                                () -> EngineSetup.apply(this, fastModeOn(), RoomQwenCore.REPLY_TOKENS),
                                text -> { String full = SpeechText.streamed(text); onUi(() -> roomText(a, full)); });
                    } finally {
                        if (firstLoad) clearEngineStart();
                    }
                }
            } catch (Throwable e) {
                android.util.Log.w("TensorFold", "room answer: " + e.getMessage());
                problem = "Qwen could not answer. Try again.";
            }
            final String why = problem;
            onUi(() -> roomAnswered(a, why));
        });
    }

    /** What the answer waits for, until its first words. */
    private void roomStatus(RoomAnswer a) {
        if (destroyed || roomAnswer != a || a.posting || a.pieces > 0) return;
        String line = !a.run.writing() && EngineBridge.busy() ? "The model is busy with another answer. Qwen is next\u2026"
                : modelLoadedOnce ? "Qwen is thinking\u2026" : "Loading the model\u2026";
        if (!line.equals(a.status)) setStatus(line, MAGENTA, true);
        a.status = line;
        uiHandler.postDelayed(() -> roomStatus(a), 500);
    }

    private void roomText(RoomAnswer a, String full) {
        if (roomAnswer != a || a.posting || a.loops) return;   // after a loop was found, what still arrives is left out
        if (a.pieces++ == 0) {
            modelLoadedOnce = true;
            setStatus("Qwen is writing\u2026", MAGENTA, true);
        }
        a.raw = full;
        String shown = RoomQwenCore.clean(full, false);
        a.body.setText(roomStyled(shown.isEmpty() ? "\u2026" : shown));
        scrollToBottom(false);
        if (BridgesCore.repeatStart(full) >= 0) {
            a.loops = true;
            EngineBridge.cancel(a.run);
        }
    }

    /** The engine is done: the whole answer goes to the room it was asked in, or nothing does. */
    private void roomAnswered(RoomAnswer a, String problem) {
        if (roomAnswer != a || roomMoved()) return;   // stopped, or the room was left
        boolean full = a.pieces >= RoomQwenCore.REPLY_TOKENS;   // it ran into its limit, maybe in a loop just begun
        String text = RoomQwenCore.clean(a.loops || full ? BridgesCore.trimmed(a.raw, full) : a.raw, true);
        if ((a.loops || full) && !text.isEmpty()) text = RoomQwenCore.toSentence(text);
        if (problem == null && a.run.cut() && !a.loops) problem = "Qwen was interrupted. Nothing was sent.";
        if (problem == null && text.isEmpty()) problem = "Qwen had no answer. Try again.";
        android.util.Log.i("TensorFold", "room answer: " + (problem == null ? "whole" : "none") + ", " + a.pieces + " tokens");
        if (problem != null) {
            messages.removeView(a.box);
            voice.generationDropped();
            roomLine(problem);
            nextInRoom();
            return;
        }
        a.posting = true;
        a.body.setText(roomStyled(text));
        roomReportable(a.body, text, a.model);
        scrollToBottom(false);
        setStatus("Room \u00b7 " + roomName, DOT_READY, false);
        updateActionButton();
        roomSent.add(a.once);   // the poll must not show or read it again
        roomFootLater.put(a.once, m -> addFoot(m, a.box, a.box, false));
        sendWords(text, a.once, null, a.box, true, () -> { if (roomAnswer == a) nextInRoom(); });
        voice.generationFinished(SpeechText.spokenAnswer(text), true);
    }

    /** This phone's own model wrote these words, the newest so far: they can be reported like an answer in the chat. */
    private void roomReportable(TextView v, String words, String model) {
        final ReportAnswer.Answer answer = roomLast = new ReportAnswer.Answer(words, model);
        reportable(v, () -> answer);
    }

    private void nextInRoom() {
        roomAnswer = null;
        RoomCall next = roomWaiting;
        roomWaiting = null;
        updateActionButton();
        if (next != null) answerInRoom(next);
    }

    /** One line of the app's own under the room, for a while, and aloud while the voice is on. */
    private void roomLine(String line) {
        voiceSaidUntil = android.os.SystemClock.elapsedRealtime() + 15_000;
        setStatus(line, DOT_READY, false);
        voice.announce(line);
    }

    private void stopRoomAnswer() {
        voice.stop();
        dropRoomAnswer();
        roomLine("Stopped. Nothing was sent.");
    }

    /** No more answers here: the room is left, or the person pressed Stop. One already on its way stays. */
    private void dropRoomAnswer() {
        roomCalls.clear();
        roomWaiting = null;
        RoomAnswer a = roomAnswer;
        if (a == null) return;
        roomAnswer = null;
        if (!a.posting) {
            EngineBridge.cancel(a.run);
            messages.removeView(a.box);
            voice.generationDropped();
        }
        updateActionButton();
    }

    /** Sends what was picked, one message each; the words go with the first. What fails goes back above the message box. */
    private void postAttachments(String text) {
        final String slug = roomSlug, name = roomName;
        final int my = roomEpoch;
        final java.util.List<RoomAttach.Item> all = roomAttach.take();
        // The words go with the first file not tried yet; one that failed before keeps the words it had.
        boolean placed = text.isEmpty();
        for (RoomAttach.Item i : all) {
            if (i.words != null) continue;
            i.words = placed ? "" : text;
            i.reply = takeReply();   // the first one only: then it is taken
            if (!placed && callsQwen(text)) roomCalls.put(i.once, new RoomCall(RoomQwenCore.question(text, roomHeard), i.once, true));
            placed = true;
        }
        if (!placed) postWords(text);
        final RoomTalkStore.Config cfg = RoomTalkStore.load(this);
        input.setText("");
        roomSending = true;
        roomProblem = null;
        updateActionButton();
        listenOn();
        new Thread(() -> {
            String problem = null;
            int sent = 0;
            for (; sent < all.size(); sent++) {
                final RoomAttach.Item item = all.get(sent);
                final int number = sent + 1;
                onUi(() -> {
                    if (my == roomEpoch) setStatus("Sending " + (all.size() == 1 ? item.name : number + " of " + all.size()) + "\u2026", MAGENTA, true);
                });
                try {
                    JSONObject up = RoomAttach.upload(cfg.serverUrl, cfg.agentKey, item);
                    final String words = item.words;
                    final String id = RoomsScreen.postAsOwner(this, cfg, slug, words, item.once, up, item.reply);
                    final RoomTalkCore.Message m = new RoomTalkCore.Message(id, RoomsScreen.ownerHandle(this), "", words, "", true);
                    m.clientId = item.once;
                    m.reply = item.reply;
                    String url = up.optString("url", ""), type = up.optString("type", "file");
                    if (type.equals("image")) m.imageUrl = url;
                    else if (type.equals("audio")) m.audioUrl = url;
                    else { m.fileUrl = url; m.fileName = item.name; }
                    onUi(() -> {
                        if (my != roomEpoch) return;
                        if (!roomSent.contains(item.once) && (m.id.isEmpty() || roomShown.add(m.id))) {
                            roomSent.add(item.once);
                            addOwnRoomMessage(m, item.thumb, false);
                        }
                        serverHas(item.once);   // Qwen's answer goes below the message
                    });
                } catch (Exception | OutOfMemoryError e) {
                    problem = e instanceof Exception ? RoomsScreen.describe((Exception) e) : "not enough memory";
                    break;
                }
                item.file.delete();
            }
            final int done = sent;
            final String err = problem;
            onUi(() -> {
                roomSending = false;
                java.util.List<RoomAttach.Item> left = new java.util.ArrayList<>(all.subList(done, all.size()));
                if (my == roomEpoch) {
                    if (err != null) {
                        roomAttach.putBack(left);
                        roomProblem = "Not sent: " + err + ". Tap \u2191 to try again.";
                        setStatus(roomProblem, DOT_READY, false);
                        voice.announce(left.size() == 1 ? "The file was not sent." : left.size() + " files were not sent.");
                    } else if (roomWriting()) {
                        // The line says again what Qwen does, not that a file is being sent.
                        if (roomAnswer.pieces > 0) setStatus("Qwen is writing\u2026", MAGENTA, true);
                        else roomAnswer.status = "";
                    } else if (!voice.active()) setStatus("Room \u00b7 " + roomName, DOT_READY, false);
                } else {
                    for (RoomAttach.Item i : left) i.file.delete();
                    if (err != null) Toast.makeText(this, "Not sent to " + name + ": " + (left.get(0).words.isEmpty() ? left.get(0).name : left.get(0).words)
                            + " (" + err + ")", Toast.LENGTH_LONG).show();
                }
                updateActionButton();
            });
        }, "room-attach").start();
    }

    /** The owner's message: the words as a bubble on the right, and what came with it below them. {@code tap}: see RoomAttach.shown. */
    private void addOwnRoomMessage(RoomTalkCore.Message m, android.graphics.Bitmap own, boolean tap) {
        View with = RoomAttach.shown(this, RoomTalkStore.load(this).serverUrl, m, own, tap, this::pictureLoaded);
        String words = RoomTalkCore.words(m);
        int at = messages.getChildCount();
        addOwnQuote(m.reply);
        if (!words.isEmpty() || with == null) roomLinks(addUserBubble(words), words, Color.WHITE);
        if (with != null) addOwnAttachment(with);
        View first = messages.getChildAt(at), last = messages.getChildAt(messages.getChildCount() - 1);
        if (m.id.isEmpty()) roomFootLater.put(m.clientId, got -> addFoot(got, first, last, true));
        else addFoot(m, first, last, true);
    }

    private void addOwnAttachment(View with) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.END);
        row.addView(with);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(44);
        lp.bottomMargin = dp(10);
        welcomeContainer.setVisibility(View.GONE);
        messages.addView(row, lp);
        scrollToBottom(true);
    }

    /** A picture came after its message and makes it taller: whoever was at the end stays there, others where they read. */
    private void pictureLoaded(Runnable change) {
        View child = scroll.getChildAt(0);
        if (child == null || child.getBottom() - scroll.getHeight() - scroll.getScrollY() >= dp(120)) {
            holdPlace(change);
            return;
        }
        change.run();
        scroll.post(() -> scrollToBottom(true));
    }

    /** The words of a room message with their links to tap; see RoomText. */
    private void roomLinks(TextView v, String words, int color) {
        v.setText(roomStyled(words));
        RoomLink.tappable(v, color);
    }

    private CharSequence roomStyled(String words) { return RoomLink.plainToCopy(styled(RoomText.parse(words))); }

    /** Someone else in the room: their name and time above the words, on the left like the model's answers. */
    private void addRoomReply(RoomTalkCore.Message m, boolean tap) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(SURFACE, 18, BORDER, 1));
        box.setPadding(dp(14), dp(8), dp(14), dp(10));
        String who = m.fromName != null && !m.fromName.isEmpty() ? m.fromName : m.sender;
        String when = RoomTalkCore.when(m.createdAt, java.time.ZonedDateTime.now(), android.text.format.DateFormat.is24HourFormat(this));
        if (!when.isEmpty()) when = "  " + when;
        TextView name = new TextView(this);
        name.setText((who == null ? "" : who) + when);
        name.setTextSize(12);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(m.isHuman ? LAVENDER : 0xFF9A9AB0);
        name.setCompoundDrawables(new WhoMark(m.isHuman, m.isHuman ? LAVENDER : 0xFF9A9AB0, dp(13)), null, null, null);
        name.setCompoundDrawablePadding(dp(5));
        name.setContentDescription(WhoMark.words(m.isHuman) + ", " + name.getText());
        box.addView(name);
        if (m.reply != null) {
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            qlp.setMargins(0, dp(4), 0, dp(4));
            box.addView(quoted(m.reply), qlp);
        }
        String words = RoomTalkCore.words(m);
        if (!words.isEmpty()) {
            TextView v = new TextView(this);
            v.setTextSize(15.5f);
            v.setTextColor(Color.WHITE);
            v.setTextIsSelectable(true);
            roomLinks(v, words, LAVENDER);
            String phone = RoomsScreen.phoneHandle(this);
            if (phone != null && phone.equalsIgnoreCase(m.sender)) roomReportable(v, words, "");   // the room does not say which model
            box.addView(v);
        }
        View with = RoomAttach.shown(this, RoomTalkStore.load(this).serverUrl, m, null, tap, this::pictureLoaded);
        if (with != null) {
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wlp.topMargin = dp(6);
            box.addView(with, wlp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(44);
        lp.bottomMargin = dp(10);
        messages.addView(box, lp);
        scrollToBottom(false);
        addFoot(m, box, box, false);
    }

    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xEB08080C);
        bar.setPadding(0, dp(6), dp(12), dp(4));

        // Far left: two speech bubbles, as on the iPhone. They open LocalFrontier Rooms, or how to install them.
        // The whole corner takes the tap, 48 dp wide and high.
        ImageView roomsBtn = new ImageView(this);
        roomsBtn.setImageResource(R.drawable.room_bubbles);
        roomsBtn.setColorFilter(LAVENDER);
        roomsBtn.setPadding(dp(12), dp(11), dp(10), dp(11));
        roomsBtn.setContentDescription("Rooms");
        roomsBtn.setOnClickListener(v -> RoomsScreen.open(this, roomOpener));
        bar.addView(roomsBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

        // Left: New chat pill
        newChatBtn = new TextView(this);
        newChatBtn.setText("+ New");
        newChatBtn.setTextSize(13);
        newChatBtn.setTypeface(null, Typeface.BOLD);
        newChatBtn.setTextColor(LAVENDER);
        newChatBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        newChatBtn.setBackground(rounded(SURFACE, 14, BORDER, 1));
        newChatBtn.setOnClickListener(v -> clearChat());
        bar.addView(newChatBtn);

        chatsBtn = new TextView(this);
        chatsBtn.setText("Chats");
        chatsBtn.setTextSize(13);
        chatsBtn.setTypeface(null, Typeface.BOLD);
        chatsBtn.setTextColor(LAVENDER);
        chatsBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        chatsBtn.setBackground(rounded(SURFACE, 14, BORDER, 1));
        chatsBtn.setOnClickListener(v -> showChats());
        LinearLayout.LayoutParams chatsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chatsLp.setMargins(dp(6), 0, 0, 0);
        bar.addView(chatsBtn, chatsLp);

        // Center: Model title + Powered by TensorFold · Android + heart
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams centerLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        centerLp.setMargins(dp(6), 0, dp(4), 0);

        TextView title = new TextView(this);
        topTitle = title;
        title.setText(ModelSpec.current(this).label + " \u25BE");
        title.setTextSize(15);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleCol.addView(title);
        titleCol.setContentDescription("Model: " + ModelSpec.current(this).label + ". Tap to choose another");
        titleCol.setOnClickListener(v -> showModelSwitcher());

        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView smallLogo = new ImageView(this);
        smallLogo.setImageResource(R.drawable.tensorfold_logo);
        subRow.addView(smallLogo, new LinearLayout.LayoutParams(dp(13), dp(13)));

        TextView sub = new TextView(this);
        sub.setText(" Powered by TensorFold ");
        sub.setTextSize(9f);
        sub.setTextColor(TEXT_MUTED);
        sub.setSingleLine(true);
        subRow.addView(sub);

        ImageView heart = new ImageView(this);
        heart.setImageResource(R.drawable.thinkoff_heart);
        subRow.addView(heart, new LinearLayout.LayoutParams(dp(11), dp(11)));

        titleCol.addView(subRow);
        bar.addView(titleCol, centerLp);

        // Right: Canvas split toggle + Settings
        canvasToggleBtn = new TextView(this);
        canvasToggleBtn.setText("Canvas");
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
        bar.addView(canvasToggleBtn, canvasLp);

        // Group mode, beside Canvas (16 Dec 2026).
        groupBtn = new TextView(this);
        groupBtn.setText("\uD83D\uDC65");
        groupBtn.setTextSize(15);
        groupBtn.setGravity(Gravity.CENTER);
        groupBtn.setOnClickListener(v -> toggleGroupMode());
        LinearLayout.LayoutParams groupLp = new LinearLayout.LayoutParams(dp(34), dp(30));
        groupLp.setMarginEnd(dp(6));
        if (!FaceToFaceStore.OFFERED) groupBtn.setVisibility(View.GONE);
        bar.addView(groupBtn, groupLp);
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
        bar.addView(stageFullBtn, fullLp);

        settingsBtn = new TextView(this);
        settingsBtn.setText("···");
        settingsBtn.setContentDescription("Settings");
        settingsBtn.setTextSize(15);
        settingsBtn.setTypeface(null, Typeface.BOLD);
        settingsBtn.setTextColor(LAVENDER);
        settingsBtn.setGravity(Gravity.CENTER);
        settingsBtn.setBackground(rounded(SURFACE, 14, BORDER, 1));
        settingsBtn.setOnClickListener(v -> showVoiceSettings());
        bar.addView(settingsBtn, new LinearLayout.LayoutParams(dp(34), dp(30)));

        return bar;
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
        statusCol.addView(statusText);
        statusCol.setOnClickListener(v -> {
            if (friendlyRow.getVisibility() != View.VISIBLE) return;
            boolean show = !getPreferences(0).getBoolean("stats_technical", true);
            getPreferences(0).edit().putBoolean("stats_technical", show).apply();
            updateFriendlyStats();
        });
        row.addView(statusCol, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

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
    private void updateFriendlyStats() {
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

    /** Keeps the heat dot current while the app is open (Android 10 and later). */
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

        attachBtn = new TextView(this);
        attachBtn.setText("+");
        attachBtn.setTextSize(20);
        attachBtn.setGravity(Gravity.CENTER);
        attachBtn.setTextColor(LAVENDER);
        attachBtn.setBackground(circle(SURFACE_RAISED, BORDER, 1));
        attachBtn.setOnClickListener(v -> {
            if (roomSlug != null) roomAttach.choose(); else showCreateMenu();
        });
        updateAttachButton();
        LinearLayout.LayoutParams plusLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        plusLp.setMargins(0, dp(3), dp(8), dp(3));
        composerBox.addView(attachBtn, plusLp);
        roomAttach = new RoomAttach(this, this::updateActionButton, line -> Toast.makeText(this, line, Toast.LENGTH_LONG).show(),
                item -> {
                    if (roomReply == null && item.reply != null) setReply(item.reply);
                    if (item.words.isEmpty()) return;
                    String now = input.getText().toString().trim();
                    input.setText(now.isEmpty() ? item.words : now + " " + item.words);
                    input.setSelection(input.length());
                });
        RoomAttach.sweep(this);
        outer.addView(roomAttach.strip());
        outer.addView(buildReplyBar());

        input = new EditText(this);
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
        voiceBtn.setText("Mic");
        voiceBtn.setTextSize(11.5f);
        voiceBtn.setTypeface(null, Typeface.BOLD);
        voiceBtn.setGravity(Gravity.CENTER);
        voiceBtn.setOnClickListener(v -> {
            if (!EngineBridge.ready()) return;
            boolean wasActive = voice.active();
            if (wasActive && roomWriting()) {
                stopRoomAnswer();
                return;
            }
            // Face to face already listens. The chat's own voice next to it answered the same question a second time,
            // over the other phone, and with Canvas on as a page of code (16 Dec 2026, asking about Nasdaq).
            if (!wasActive && FaceToFaceStore.load(this).enabled) {
                toggleFaceToFaceMic();
                return;
            }
            voice.toggle();
            if (wasActive && !voice.active()) setStatus("Voice paused", DOT_READY, false);
        });
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        micLp.setMargins(dp(2), dp(3), dp(6), dp(3));
        composerBox.addView(voiceBtn, micLp);

        actionBtn = new TextView(this);
        actionBtn.setTextSize(16);
        actionBtn.setTypeface(null, Typeface.BOLD);
        actionBtn.setGravity(Gravity.CENTER);
        actionBtn.setOnClickListener(v -> {
            if (making != null) { making.stop(); return; }
            if (answeringFiles != null) { answeringFiles.stop(); return; }
            if (busy) {
                stoppedByUser = true;
                PhoneControl.stop();
                voice.stop();
                EngineBridge.cancel(chatRun);
                EngineBridge.stop();
                setStatus("Stopping generation…", HOTPINK, true);
            } else if (roomStop) {
                stopRoomAnswer();
            } else if (groupStop) {
                faceToFace.letPersonSpeak(true);
                updateActionButton();
            } else {
                byUser = true;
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
            lobster.setContentDescription("The lobster in an elf hat");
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
        if (busy || roomWriting()) {
            Toast.makeText(this, "Wait for the current answer to finish first.", Toast.LENGTH_SHORT).show();
            return;
        }
        final ModelSpec current = ModelSpec.current(this);
        final java.util.List<ModelSpec> removable = modelsHere();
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

    /** The models on this phone that can be deleted: paused downloads too, but none that is downloading now. */
    private java.util.List<ModelSpec> modelsHere() {
        java.util.List<ModelSpec> out = new java.util.ArrayList<>();
        for (ModelSpec m : ModelSpec.all()) if (!ModelDownloader.isRunning(m) && m.bytesOnPhone(this) > 0) out.add(m);
        return out;
    }

    /** A download has finished while other models are on the phone: ask once whether they are still needed. */
    private void askAboutOldModels() {
        if (isFinishing() || isDestroyed()) return;
        java.util.List<ModelSpec> others = modelsHere();
        others.remove(ModelSpec.current(this));
        java.util.List<ModelStorage.Item> items = new java.util.ArrayList<>();
        for (ModelSpec m : others) items.add(new ModelStorage.Item(m.label, m.bytesOnPhone(this)));
        String question = ModelStorage.question(items);
        if (question == null) return;
        new AlertDialog.Builder(this)
                .setTitle(ModelSpec.current(this).label + " is ready")
                .setMessage(question)
                .setPositiveButton("Choose what to delete", (d, w) -> confirmDeleteModel(others))
                .setNegativeButton("Keep all", null)
                .show();
    }

    /** "Added" only for a list that a person added; the GitHub build starts with one of its own (DefaultList). */
    private String modelListState() {
        return ModelList.addedAddress(this) == null ? "None" : ModelList.isDefaultList(this) ? "Default" : "Added";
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
            badge.setText(modelListState());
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
            names[i] = m.label + String.format(java.util.Locale.US, " (%.1f GB)", m.bytesOnPhone(this) / 1e9)
                    + (m == ModelSpec.current(this) ? ", in use" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle("Delete which model?")
                .setItems(names, (d, which) -> {
                    ModelSpec m = removable.get(which);
                    new AlertDialog.Builder(this)
                            .setTitle("Delete " + m.label + "?")
                            .setMessage("Its files leave this phone. You can download it again later.")
                            .setPositiveButton("Delete", (d2, w2) -> {
                                if (ModelDownloader.isRunning(m)) {
                                    Toast.makeText(this, m.label + " is downloading. Pause it first.", Toast.LENGTH_LONG).show();
                                    return;
                                }
                                boolean inUse = m == ModelSpec.current(this);
                                // A room or a connected app may be waiting for its answer too.
                                if (inUse && (busy || roomWriting() || EngineBridge.busy())) {
                                    Toast.makeText(this, "Wait for the current answer to finish first.", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                boolean held = EngineBridge.deletedWhileOpen(m.path(this), m.bytesOnPhone(this));
                                String said = ModelStorage.deleted(m.label, held);
                                m.deleteFiles(this);
                                if (m == ModelSpec.QWEN4_ADDED) ModelList.applyAdded(this);
                                Toast.makeText(this, said, held ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
                                if (inUse) {
                                    // The start page has the download card; the chat stays under Chats.
                                    saveChat();
                                    clearChat();
                                    recreate();
                                } else if (errorCardContainer.getChildCount() > 0) {
                                    refreshModelCheck();   // the card says how much is free
                                }
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * Ends the app's process, which gives a deleted model's space back. Swiping the app away does not end it while
     * Server mode or Phone control is on; Android starts those two again by itself, without the old files.
     */
    private void closeApp() {
        if (busy || roomWriting() || EngineBridge.busy()) {
            Toast.makeText(this, "Wait for the current answer to finish first.", Toast.LENGTH_SHORT).show();
            return;
        }
        for (ModelSpec m : ModelSpec.all()) if (ModelDownloader.isRunning(m)) {
            Toast.makeText(this, m.label + " is downloading. Let it finish or pause it first.", Toast.LENGTH_LONG).show();
            return;
        }
        saveChat();
        moveTaskToBack(true);
        // Only after onStop: by then Android has the typed words and every setting is written.
        uiHandler.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 1000);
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
                if (!busy && changed.contains(ModelSpec.current(this))) refreshModelCheck();
                ChannelUpdates.start(this);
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
                    // Always the one in use now: the model list replaces a model's idle downloader.
                    downloader = ModelDownloader.get(this);
                    ModelDownloader.Manifest mf = downloader.getManifest();
                    long done = downloader.currentDownloadedBytes();
                    long avail = downloader.availableBytes();
                    String info = mf.name + " · " + ModelDownloader.formatBytes(mf.totalBytes)
                            + " · Free: " + ModelDownloader.formatBytes(avail)
                            + "\nResumable download from Hugging Face (" + mf.licenseName + "), SHA-256 verified.";
                    long copy = downloader.copyableBytes();
                    if (copy > 0) info += "\n" + ModelDownloader.formatBytes(copy) + " of it is copied from a model already on this phone.";
                    long held = EngineBridge.heldBytes();
                    if (held > 0) info += "\n" + ModelStorage.held(held);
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

                    if (held > 0) {
                        TextView closeBtn = new TextView(this);
                        closeBtn.setText(ModelStorage.CLOSE);
                        closeBtn.setTextSize(13.5f);
                        closeBtn.setTypeface(null, Typeface.BOLD);
                        closeBtn.setTextColor(HOTPINK);
                        closeBtn.setPadding(dp(18), dp(12), dp(18), dp(4));
                        closeBtn.setOnClickListener(v -> closeApp());
                        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                        closeLp.gravity = Gravity.CENTER_HORIZONTAL;
                        card.addView(closeBtn, closeLp);
                    }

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
                    View guide = DownloadGuide.build(this, LAVENDER, TEXT_MUTED, this::openDownloadGame, this::showVoiceSettings);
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
                                    boolean ready = refreshModelCheck();
                                    updateActionButton();
                                    if (ready) askAboutOldModels();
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
                                    setStatus("Download error — tap Retry", DOT_ERROR, false);
                                });
                            }
                    };
                    DownloadService.show(ModelSpec.current(this), uiListener);
                    if (downloader.isRunning()) {
                        dlBtn.setText("Pause");
                        setStatus("Downloading model…", HOTPINK, true);
                    }

                    dlBtn.setOnClickListener(v -> {
                        if (ModelDownloader.isRunning(ModelSpec.current(this))) {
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
                        DownloadService.show(ModelSpec.current(this), uiListener);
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
                msg.setText(err);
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

            setStatus(canDownload ? "Model not downloaded yet" : "Engine library unavailable", canDownload ? HOTPINK : DOT_ERROR, false);
            return false;
        }
        setStatus("Ready · " + modeLabel() + " · on-device", DOT_READY, false);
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

    private static final String CONNECT_SERVING_STATUS = "Answering a local API request…";

    private void updateConnectServingStatus() {
        if (destroyed || busy || roomSlug != null) return;
        if (ConnectServer.serving) {
            setStatus(CONNECT_SERVING_STATUS, MAGENTA, true);
        } else if (CONNECT_SERVING_STATUS.contentEquals(statusText.getText())) {
            setStatus("Ready", DOT_READY, false);
        }
    }

    private void setStatus(String text, int dotColor, boolean spinning) {
        statusText.setText(text);
        if (dotColor == DOT_ERROR) statusText.setVisibility(View.VISIBLE);   // an error shows even with the numbers hidden
        statusDot.setBackground(circle(dotColor, 0, 0));
        statusSpinner.setVisibility(spinning ? View.VISIBLE : View.GONE);
    }

    /** Text only: the send button stops both phones while one of them writes and nothing is typed here. */
    private boolean groupStop;

    private void updateActionButton() {
        actionBtn.setContentDescription(making instanceof ImageTurn ? "Stop drawing" : making != null ? "Stop" : answeringFiles != null ? "Stop answer" : busy ? "Stop generation" : null);
        boolean atEnd = scroll != null && isNearBottom(), grew = false;
        for (View row : remixRows) {
            if (!busy) {
                grew |= row.getVisibility() == View.GONE;
                row.setVisibility(View.VISIBLE);
            } else if (row.getVisibility() == View.VISIBLE) {
                row.setVisibility(View.INVISIBLE);   // keeps its place: nothing jumps when it comes back
            }
        }
        if (grew && atEnd) scroll.post(() -> scrollToBottom(true));   // after the new row has its height
        if (busy) {
            actionBtn.setText("■");
            actionBtn.setTextColor(Color.WHITE);
            actionBtn.setBackground(circle(DEEP_MAGENTA, 0x55FF00FF, 1));
            actionBtn.setEnabled(true);
            return;
        }
        boolean hasText = input != null && !input.getText().toString().trim().isEmpty();
        roomStop = !hasText && roomWriting() && !roomAttach.any();
        groupStop = !roomStop && !hasText && faceToFace != null && faceToFace.isTextOnly() && faceToFace.someoneIsBusy();
        if (roomStop || groupStop) {
            actionBtn.setContentDescription("Stop generation");
            actionBtn.setText("■");
            actionBtn.setTextColor(Color.WHITE);
            actionBtn.setBackground(circle(DEEP_MAGENTA, 0x55FF00FF, 1));
            actionBtn.setEnabled(true);
            return;
        }
        boolean draw = BuildConfig.DEBUG && hasText && !EngineBridge.ready() && (ImagePrompt.parse(input.getText().toString().trim()) != null && !penTakes(input.getText().toString().trim())
                || SoundTurn.available(this) && AudioPrompt.parse(input.getText().toString().trim()) != null);
        boolean canSend = (EngineBridge.ready() || roomSlug != null || draw) && (hasText || roomSlug != null && roomAttach.any() && !roomSending && !roomAttach.copying());
        actionBtn.setContentDescription(canSend ? "Send message" : "Send message unavailable");
        actionBtn.setText("↑");
        actionBtn.setTextColor(canSend ? Color.WHITE : TEXT_DIM);
        actionBtn.setBackground(canSend ? circleGradient() : circle(SURFACE_RAISED, BORDER, 1));
        actionBtn.setEnabled(canSend);
    }

    private String composerHint() {
        if (roomSlug != null) return roomTalkHere() ? "Message " + roomName : "Message, or \"Qwen, ...\"";
        if (collection != null) return "Ask about " + collection.name + "…";
        return faceToFace != null && faceToFace.isTextOnly() ? "Write to the group..." : "Message " + ModelSpec.current(this).label + "...";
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
        if (on && !muted) SoundPlayer.pauseAny();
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
            voiceBtn.setText(voice != null && voice.resting() ? "Mic" : "On");
            voiceBtn.setTextColor(Color.WHITE);
            voiceBtn.setBackground(circle(HOTPINK, 0x88FFFFFF, 1));
        } else {
            voiceBtn.setText(muted ? "Off" : "Mic");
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
        // An open foldable or a tablet is wide enough for side by side even upright (a tester, 14 Dec 2026).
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

    /** The screen's configuration now, and the zoom and text size its views were built with. */
    private android.content.res.Configuration shown;
    private int builtDensity;
    private float builtFont;

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        stage.refresh();
        int changed = shown.updateFrom(newConfig);
        // Dark mode, a keyboard and the like change no size: a running Canvas game and the message box stay as they are.
        if ((changed & (android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE | android.content.pm.ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
                | android.content.pm.ActivityInfo.CONFIG_ORIENTATION)) != 0) {
            reloadCanvasOnResize = lastCanvasHtml != null;   // the page sized itself for the old shape
            layoutSplit();
        }
        if ((changed & android.content.pm.ActivityInfo.CONFIG_LOCALE) != 0) voice.chooseVoiceAgain();
        rebuildWhenQuiet();
    }

    private final Runnable rebuildTask = this::rebuildWhenQuiet;

    /**
     * The views get their sizes once, so after a new text size or screen zoom the screen is built again; but only when
     * nothing is being answered, spoken or sent and no page is open over it, so that nothing is lost.
     */
    private void rebuildWhenQuiet() {
        uiHandler.removeCallbacks(rebuildTask);
        if (destroyed || shown.densityDpi == builtDensity && shown.fontScale == builtFont) return;
        if (!hasWindowFocus()) return;   // looked at again when this screen is in front
        // EngineBridge: Server mode or a connected app may be getting an answer, and onDestroy ends every one.
        if (busy || EngineBridge.busy() || voice.active() || roomAnswer != null || roomSending || roomAttach.any() || roomAttach.copying() || !roomUnsent.isEmpty()) {
            uiHandler.postDelayed(rebuildTask, 1000);
        } else {
            recreate();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) rebuildWhenQuiet();
    }

    private static final String DRAFT = "draft", ROOM = "room", ROOM_NAME = "room_name", ROOM_SERVER = "room_server", ROOM_REPLY = "room_reply";

    /** Typed words and the open room, for a screen that is built again and for an app that Android closed meanwhile. */
    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        calls.save(out);
        pictureActions.remember(out);
        documents.save(out);
        String draft = input.getText().toString();
        if (draft.length() < 100_000) out.putString(DRAFT, draft);   // Android closes an app that hands it much more
        if (messageTo != null) {
            out.putString("message_to", messageTo);
            out.putLong("message_asked", messageAsked);
            out.putBoolean("message_by_mail", messageByMail);
        }
        if (roomSlug == null) return;
        out.putString(ROOM, roomSlug);
        out.putString(ROOM_NAME, roomName);
        out.putString(ROOM_SERVER, roomServer);
        roomAttach.save(out);
        if (roomReply != null) out.putStringArray(ROOM_REPLY, new String[]{roomReply.id, roomReply.from, roomReply.body});
    }

    private void restoreScreen(Bundle b) {
        String room = b.getString(ROOM);
        if (room != null && RoomTalkStore.load(this).serverUrl.equals(b.getString(ROOM_SERVER))) enterRoom(room, b.getString(ROOM_NAME));
        roomAttach.restore(b, roomSlug != null);
        String[] reply = b.getStringArray(ROOM_REPLY);
        if (roomSlug != null && reply != null) setReply(new RoomTalkCore.Reply(reply[0], reply[1], reply[2]));
        input.setText(b.getString(DRAFT, ""));
        input.setSelection(input.length());
        if (roomSlug == null) {
            messageTo = b.getString("message_to");
            messageAsked = b.getLong("message_asked");
            messageByMail = b.getBoolean("message_by_mail");
        }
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
        switchCanvas();
    }

    /** Opens Canvas for a drawing only, also while the answer comes: the next start of the app does not open it. */
    private void openForDrawing() {
        if (!canvasMode) switchCanvas();
        sketchCanvas = true;
        getPreferences(0).edit().putBoolean(LAST_CANVAS, false).apply();
    }

    private void switchCanvas() {
        canvasMode = !canvasMode;
        watchCanvasMemory();
        showGreeting();
        sketchCanvas = false;
        if (canvasMode) {
            canvasToggleBtn.setText("Canvas ✓");
            canvasToggleBtn.setTextColor(Color.WHITE);
            canvasToggleBtn.setBackground(userGradient(14));
            splitDivider.setVisibility(View.VISIBLE);
            canvasPane.setVisibility(View.VISIBLE);
            try {
                Os.setenv("TF_VK_CHAT_MAX_TOKENS", String.valueOf(CANVAS_REPLY_TOKENS), true);
            } catch (Exception ignored) {}
            setStatus(stacked() ? "Canvas on (page on top, chat below)" : "Canvas on (chat left, page right)", HOTPINK, false);
        } else {
            canvasToggleBtn.setText("Canvas");
            canvasToggleBtn.setTextColor(TEXT_MUTED);
            canvasToggleBtn.setBackground(rounded(SURFACE, 14, BORDER, 1));
            splitDivider.setVisibility(View.GONE);
            canvasPane.setVisibility(View.GONE);
            try {
                Os.setenv("TF_VK_CHAT_MAX_TOKENS", String.valueOf(CHAT_REPLY_TOKENS), true);
            } catch (Exception ignored) {}
            setStatus("Ready · " + modeLabel() + " · on-device", DOT_READY, false);
        }
        if (!canvasMode) stageText = "";
        getPreferences(0).edit().putBoolean(LAST_CANVAS, canvasMode).apply();
        updateStage();
    }

    private static final String LAST_CANVAS = "canvas_last_choice";

    private TextView addUserBubble(String text) {
        welcomeContainer.setVisibility(View.GONE);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);

        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(15.5f);
        v.setTextColor(Color.WHITE);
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
        scrollToBottom(true);
        return v;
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
        scrollToBottom(true);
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

    private boolean isNearBottom() { return belowScreen() <= dp(72); }

    /** How much of the list is below what the screen shows, in pixels. */
    private int belowScreen() {
        View child = scroll.getChildAt(0);
        return child == null ? 0 : child.getBottom() - (scroll.getScrollY() + scroll.getHeight());
    }

    private void scrollToBottom(boolean force) {
        if (!force && !isNearBottom()) return;
        if (scrollPending) return;
        scrollPending = true;
        scroll.post(() -> {
            scrollPending = false;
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
        pacedReply.body.setText(styled(cut));
        scrollToBottom(false);
        if (pacedDone && cut.length() == pacedText.length()) { pacedReply = null; return; }
        uiHandler.postDelayed(paceTask, TextPacer.intervalMs(pacedText.length()));
    }

    /** The whole text now: something else is about to be written into this bubble. */
    private void settleText() {
        uiHandler.removeCallbacks(paceTask);
        if (pacedReply != null) pacedReply.body.setText(styled(pacedText));
        pacedReply = null;
    }

    /** The finished answer goes on at the pace it was written, or stands at once when nothing of it was shown yet. */
    private void finishText(AssistantBubble reply, String text) {
        if (pacedReply == reply) { pacedText = text; return; }
        settleText();
        reply.body.setText(styled(text));
    }

    private static final String STOPPED = "⏹ Stopped";

    /** Stop came before the first word: the bubble says so instead of "Thinking…". */
    private void showStopped(AssistantBubble reply) {
        settleText();
        reply.body.setTextColor(TEXT_SOFT);
        reply.body.setTypeface(null, Typeface.NORMAL);
        reply.body.setText(STOPPED);
        setStatus("Stopped", DOT_READY, false);
    }

    /** Reply text with code blocks coloured by syntax, `inline code` and **bold**; see RichText. */
    private CharSequence styled(String text) { return styled(RichText.parse(text)); }

    private android.text.Spanned styled(RichText r) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(r.text);
        int flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        for (RichText.Run run : r.runs) {
            if (run.end <= run.start) continue;
            switch (run.kind) {
                case CODE_BLOCK:
                    sb.setSpan(new android.text.style.TypefaceSpan("monospace"), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.RelativeSizeSpan(0.86f), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.BackgroundColorSpan(0xFF0C0C13), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.ForegroundColorSpan(0xFFECECEC), run.start, run.end, flags);
                    break;
                case CODE_INLINE:
                    sb.setSpan(new android.text.style.TypefaceSpan("monospace"), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.BackgroundColorSpan(0x26FFFFFF), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.ForegroundColorSpan(0xFFFFB3E6), run.start, run.end, flags);
                    break;
                case BOLD:
                    sb.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.ForegroundColorSpan(0xFFFFFFFF), run.start, run.end, flags);
                    break;
                case ITALIC:
                    sb.setSpan(new android.text.style.StyleSpan(Typeface.ITALIC), run.start, run.end, flags);
                    break;
                case LABEL:
                    sb.setSpan(new android.text.style.TypefaceSpan("monospace"), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.RelativeSizeSpan(0.72f), run.start, run.end, flags);
                    sb.setSpan(new android.text.style.ForegroundColorSpan(TEXT_MUTED), run.start, run.end, flags);
                    break;
                case LINK:
                    sb.setSpan(new RoomLink(this, run.url), run.start, run.end, flags);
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

    private static final class AssistantBubble {
        final TextView body;
        final ProgressBar spinner;
        final LinearLayout card;
        /** The whole reply, when the body shows a line about its page instead. */
        String page;
        /** The model that wrote it (ReportAnswer.model); "" when none did or it was not saved. */
        String model = "";

        AssistantBubble(TextView body, ProgressBar spinner, LinearLayout card) {
            this.body = body;
            this.spinner = spinner;
            this.card = card;
        }
    }

    private AssistantBubble addAssistantBubble() {
        return addAssistantBubble(ModelSpec.current(this).label);
    }

    private AssistantBubble addAssistantBubble(String title) {
        welcomeContainer.setVisibility(View.GONE);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.START);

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
        name.setText(title);
        name.setTextSize(11.5f);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(0xE6E6B8FF);
        header.addView(name);

        ProgressBar spinner = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(HOTPINK));
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        spLp.setMarginStart(dp(8));
        header.addView(spinner, spLp);

        card.addView(header);

        // Body
        TextView body = new TextView(this);
        body.setText(modelLoadedOnce ? "Thinking…" : "Loading model & thinking…");
        body.setTextSize(15.5f);
        body.setLineSpacing(dp(3), 1.0f);
        body.setTextColor(TEXT_MUTED);
        body.setTypeface(null, Typeface.ITALIC);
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
        scrollToBottom(true);

        final AssistantBubble reply = new AssistantBubble(body, spinner, card);
        reportable(body, () -> spinner.getVisibility() == View.VISIBLE ? null
                : new ReportAnswer.Answer(reply.page != null ? reply.page : body.getText().toString(), reply.model));
        return reply;
    }

    /** "Report" in the menu of a long press on an answer, next to what that menu has already. No answer yet: null. */
    private void reportable(TextView body, java.util.function.Supplier<ReportAnswer.Answer> answer) {
        final android.view.ActionMode.Callback other = body.getCustomSelectionActionModeCallback();
        body.setCustomSelectionActionModeCallback(new android.view.ActionMode.Callback() {
            @Override public boolean onCreateActionMode(android.view.ActionMode mode, android.view.Menu menu) {
                if (other != null) other.onCreateActionMode(mode, menu);
                // After Copy. Without "if room" Android hides it behind the three dots.
                if (answer.get() != null) menu.add(0, REPORT_ITEM, 6, ReportAnswer.SHORT).setContentDescription(ReportAnswer.TITLE)
                        .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM);
                return true;
            }
            @Override public boolean onPrepareActionMode(android.view.ActionMode mode, android.view.Menu menu) {
                return other != null && other.onPrepareActionMode(mode, menu);
            }
            @Override public boolean onActionItemClicked(android.view.ActionMode mode, android.view.MenuItem item) {
                if (item.getItemId() != REPORT_ITEM) return other != null && other.onActionItemClicked(mode, item);
                ReportAnswer.Answer a = answer.get();
                mode.finish();
                if (a != null) reportAnswer(a);
                return true;
            }
            @Override public void onDestroyActionMode(android.view.ActionMode mode) {
                if (other != null) other.onDestroyActionMode(mode);
            }
        });
    }

    private String modelForReport() {
        ModelSpec m = ModelSpec.current(this);
        return ReportAnswer.model(m.label, m == ModelSpec.QWEN4_ADDED && !ModelList.isDefaultList(this));
    }

    /** Asks why and shows the answer; Send sends it to the developer. Closes only when it was sent, or with Cancel. */
    private void reportAnswer(ReportAnswer.Answer answer) {
        final String version = BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")", once = java.util.UUID.randomUUID().toString();
        AlertDialog.Builder builder = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(ReportAnswer.TITLE);
        android.content.Context c = builder.getContext();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(12), dp(24), dp(8));

        final TextView state = new TextView(c);   // why it was not sent
        state.setTextColor(HOTPINK);
        state.setPadding(0, 0, 0, dp(8));
        state.setVisibility(View.GONE);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(state);

        final android.widget.RadioGroup reasons = new android.widget.RadioGroup(c);
        for (int i = 0; i < ReportAnswer.REASONS.length; i++) {
            android.widget.RadioButton b = new android.widget.RadioButton(c);
            b.setId(i + 1);   // 0 is no id
            b.setText(ReportAnswer.REASONS[i]);
            reasons.addView(b);
        }
        box.addView(reasons);

        final EditText note = new EditText(c);
        note.setHint("Note (optional)");
        note.setMaxLines(4);
        note.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ReportAnswer.NOTE_MAX)});
        box.addView(note);

        TextView privacy = new TextView(c);
        privacy.setText(ReportAnswer.PRIVACY + "\n\n" + ReportAnswer.sentWith(version, answer.model));
        privacy.setPadding(0, dp(8), 0, dp(12));
        box.addView(privacy);

        TextView words = new TextView(c);
        words.setText(answer.text);
        words.setTextColor(TEXT_SOFT);
        words.setBackground(rounded(SURFACE, 12, BORDER, 1));
        words.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(words);

        final ScrollView page = new ScrollView(c);
        page.addView(box);
        final AlertDialog dialog = builder.setView(page).setNegativeButton("Cancel", null).setPositiveButton("Send", null).create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
        final android.widget.Button send = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        send.setEnabled(false);   // until a reason is chosen
        final boolean[] sending = {false};
        // What is on its way can't be called back or changed, so nothing here pretends to.
        final java.util.function.Consumer<Boolean> lock = on -> {
            sending[0] = on;
            send.setEnabled(!on);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!on);
            dialog.setCancelable(!on);
            note.setEnabled(!on);
            for (int i = 0; i < reasons.getChildCount(); i++) reasons.getChildAt(i).setEnabled(!on);
        };
        reasons.setOnCheckedChangeListener((g, id) -> send.setEnabled(!sending[0]));
        send.setOnClickListener(v -> {
            if (sending[0]) return;
            final String body;
            try {
                body = ReportAnswer.body(reasons.getCheckedRadioButtonId() - 1, answer.text, note.getText().toString(), version, answer.model, once);
            } catch (JSONException e) {
                return;
            }
            lock.accept(true);
            state.setText("Sending…");
            state.setVisibility(View.VISIBLE);
            page.smoothScrollTo(0, 0);
            new Thread(() -> {
                final String problem = ReportAnswer.send(body);
                onUi(() -> {
                    if (problem == null) {
                        Toast.makeText(this, ReportAnswer.THANKS, Toast.LENGTH_LONG).show();
                        dialog.dismiss();
                        return;
                    }
                    state.setText(problem);
                    lock.accept(false);
                });
            }, "report-answer").start();
        });
    }

    /**
     * A finished reply drawn the way generate() leaves it: no spinner, normal text, code and bold styled, and the remix
     * chips when it made a Canvas page.
     */
    /** A saved reply; one from before the "page" mark has a page when its chat was saved in Canvas mode. */
    private void addSavedReply(JSONObject b, boolean canvas) {
        if (b.has("picture")) {
            showPicture(addAssistantBubble("Picture"), ImageFiles.file(getFilesDir(), chatId, b.optString("picture")),
                    b.optString("pictureModel"), b.optString("drawLine"));
            return;
        }
        if (b.has("sound")) {
            showSound(addAssistantBubble(soundLabel(b.optString("soundKind"))), AudioFiles.file(getFilesDir(), chatId, b.optString("sound")),
                    b.optString("soundKind"), b.optString("soundLine"));
            return;
        }
        String text = b.optString("text");
        AssistantBubble reply = addFinishedAssistantBubble(text, b.optBoolean("page", canvas && extractHtml(text) != null) && !b.has("raw"), canvas);   // "raw": a drawing, no page to play with
        reply.model = b.optString("model");
        if (b.has("drew")) addPictureButton(reply, b.optString("drew"));
    }

    private void addFinishedAssistantBubble(String text, boolean page) {
        addFinishedAssistantBubble(text, page, false);
    }

    private AssistantBubble addFinishedAssistantBubble(String text, boolean page, boolean canvas) {
        AssistantBubble reply = addAssistantBubble();
        reply.spinner.setVisibility(View.GONE);
        reply.body.setTextColor(TEXT_SOFT);
        reply.body.setTypeface(null, Typeface.NORMAL);
        if (page || (canvas && CanvasCore.pageShown(text, CanvasCore.UNFINISHED) != null)) showPageReply(reply, text, page);
        else reply.body.setText(styled(canvas ? CanvasCore.unfenced(text) : text));
        return reply;
    }

    /**
     * A finished reply to a page question: how it went, in words, with the code behind "Show code". Without a page in it
     * the reply is shown as it is.
     */
    private void showPageReply(AssistantBubble reply, String text, boolean opened) {
        String words = CanvasCore.pageShown(text, opened ? CanvasCore.READY : CanvasCore.UNFINISHED);
        reply.body.setText(styled(words == null ? text : words));
        reply.page = text;
        if (words == null && !opened) return;
        FlowRow row = opened ? addRemixChips(reply) : chipRow(reply);
        if (words == null) return;
        TextView code = chip("Show code");
        code.setOnClickListener(v -> {
            boolean show = "Show code".contentEquals(code.getText());
            reply.body.setText(styled(show ? text : words));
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

    /** Pictures belong to the visible chat, never to the model's text history or a room. */
    private Documents documents;
    private DocumentStore collection;
    private DocumentEngine answeringFiles;

    private void startDocumentChat(DocumentStore selected) {
        if (busy || (faceToFace != null && faceToFace.isOn())) {
            Toast.makeText(this, "Finish the current conversation first.", Toast.LENGTH_SHORT).show();
            return;
        }
        clearChat();
        collection = selected;
        updateAttachButton();
        input.setHint(composerHint());
        addFinishedAssistantBubble("Ask about “" + selected.name + "”. This chat uses only your files. Start a new chat to leave the collection.", false);
        updateNewChatButton();
        input.requestFocus();
    }

    private void askDocuments(String prompt) {
        DocumentStore selected = collection;
        input.setText("");
        voice.stop();
        slackNext.clear();
        messageTo = null;
        messageByMail = false;
        addUserBubble(prompt);
        AssistantBubble bubble = addAssistantBubble(selected.name);
        busy = true;
        answeringFiles = new DocumentEngine(this, selected, new DocumentEngine.Listener() {
            @Override public void update(String text, int done, int total) {
                if (destroyed) return;
                bubble.body.setText(text);
                if (total == 0) scrollToBottom(false);
            }

            @Override public void finish(String answer, String error) {
                if (destroyed) return;
                String source = answeringFiles.used();
                answeringFiles = null;
                busy = false;
                String shown = error == null ? answer : error;
                bubble.spinner.setVisibility(View.GONE);
                bubble.body.setTypeface(null, Typeface.NORMAL);
                bubble.body.setTextColor(TEXT_SOFT);
                bubble.body.setText(shown);
                if (source != null) {
                    TextView note = new TextView(ChatActivity.this);
                    note.setText(source);
                    note.setTextColor(TEXT_MUTED);
                    note.setTextSize(12);
                    bubble.card.addView(note);
                }
                try {
                    if (error == null) {
                        history.put(new JSONObject().put("role", "user").put("content", prompt));
                        history.put(new JSONObject().put("role", "assistant").put("content", answer));
                    }
                    bubbles.put(new JSONObject().put("role", "user").put("text", prompt).put("collection", selected.folder.getName()));
                    bubbles.put(new JSONObject().put("role", "assistant").put("text", shown));
                } catch (JSONException ignored) { }
                saveChat();
                updateActionButton();
                updateVoiceButton(false);
                updateNewChatButton();
                scrollToBottom(true);
            }
        });
        updateActionButton();
        updateVoiceButton(false);
        updateNewChatButton();
        answeringFiles.start(worker, history, prompt);
    }

    // Android may reclaim the app while Canvas is open between answers. Trim on the worker, at most once a second.
    private final Runnable canvasMemory = new Runnable() {
        @Override public void run() {
            if (!inFront || destroyed || !canvasMode) return;
            if (!busy && !EngineBridge.busy()) {
                worker.execute(() -> {
                    android.app.ActivityManager am = getSystemService(android.app.ActivityManager.class);
                    android.app.ActivityManager.MemoryInfo info = new android.app.ActivityManager.MemoryInfo();
                    am.getMemoryInfo(info);
                    if (info.availMem < 1200L * 1024 * 1024 && !busy && !destroyed) EngineBridge.trimIdle();
                    onUi(() -> watchCanvasMemory());
                });
            } else watchCanvasMemory();
        }
    };

    private void watchCanvasMemory() {
        uiHandler.removeCallbacks(canvasMemory);
        if (BuildConfig.DEBUG && canvasMode && inFront && !destroyed) uiHandler.postDelayed(canvasMemory, 1000);
    }

    /** The picture or the sound that is being made. */
    private MediaTurn making;
    private ImageActions pictureActions;

    /** Pictures and sounds are for the private chat, without Group mode, and one thing at a time. */
    private boolean mayMake(String line) {
        return BuildConfig.DEBUG && !busy && roomSlug == null && (faceToFace == null || !faceToFace.isOn())
                && !Sketch.inOtherApp(line) && !Sketch.toStory(line);
    }

    private void refuse(String why) {
        addFinishedAssistantBubble(why, false);
        if (voice.active()) voice.listenAgain();
    }

    /** What this phone can do about pictures now. */
    private DrawWay.Pictures pictures() {
        try {
            boolean able = false;
            for (ImageModels.Model m : ImageModels.all()) {
                able |= MediaSupport.problem(m.spec, DeviceSupport.totalRam(this), DeviceSupport.hasVulkan12(this), android.os.Build.VERSION.SDK_INT) == null;
            }
            // A model that somebody downloaded anyway counts, but not before Android 10: there the engine closes its process.
            if (android.os.Build.VERSION.SDK_INT >= MediaSupport.MIN_SDK && ImageModelPicker.selected(this) != null) return DrawWay.Pictures.READY;
            return able ? DrawWay.Pictures.MISSING : DrawWay.Pictures.NEVER;
        } catch (Exception e) {
            return DrawWay.Pictures.MISSING;
        }
    }

    /** Is a line that asks for a picture drawn with the pen? The pen needs the chat model; without one, a picture model that is here draws. */
    private boolean penTakes(String line) {
        DrawWay.Pictures pictures = pictures();
        if (ownPage() && DrawWay.forPage(line)) return true;   // and penSubject leaves it to the page
        return DrawWay.pen(line, pictures, lastSketch) && !(pictures == DrawWay.Pictures.READY && checkModelFiles() != null);
    }

    /** A page of the person's own is open on the Canvas, not a drawing. */
    private boolean ownPage() { return canvasMode && !sketchCanvas && lastCanvasHtml != null; }

    /** What the pen is to draw, or null. A line for the picture model that the pen takes over may be in other words or languages. */
    private String penSubject(String line) {
        String what = Sketch.subject(line);
        if (ownPage() && DrawWay.forPage(line)) return null;
        boolean chat = BuildConfig.DEBUG && roomSlug == null && (faceToFace == null || !faceToFace.isOn()) && !Sketch.inOtherApp(line) && !Sketch.toStory(line);
        return chat && ImagePrompt.parse(line) != null ? DrawWay.subject(line) : what;
    }

    /** The button under a picture or a drawing that makes it the other way, as if its line had been typed. */
    private void sendLine(String line) {
        if (busy || roomSlug != null || faceToFace != null && faceToFace.isOn()) return;
        String draft = input.getText().toString();
        messageTo = null;   // "What should I write to Anna?" waits for words, not for a button
        byUser = true;
        input.setText(line);
        submit();
        if (input.length() == 0 || line.contentEquals(input.getText())) input.setText(draft);
    }

    private void addPenButton(FlowRow row, String line) {
        String again = DrawWay.penLine(line);
        if (again != null) row.addView(pictureButton("Draw with pen", v -> sendLine(again)));
    }

    /** Under a drawing made with the pen, on a phone that can make pictures. {@code line} asks for the same as a picture. */
    private void addPictureButton(AssistantBubble reply, String line) {
        if (!BuildConfig.DEBUG || line == null || line.isEmpty() || pictures() == DrawWay.Pictures.NEVER) return;
        chipRow(reply).addView(pictureButton("Make a picture", v -> {
            if (busy) return;
            if (pictures() == DrawWay.Pictures.READY) drawPicture(line, true);
            else ImageModelPicker.choose(this);
        }));
    }

    /** {@code surely}: from the button under a picture, which stays a picture. */
    private boolean drawPicture(String line, boolean surely) {
        if (!mayMake(line)) return false;
        ImageRequest request = ImageRequest.parse(line);
        if (request == null) return false;
        if (request.refusal != null) {
            refuse(request.refusal);
            return true;
        }
        if (!surely && penTakes(line)) return false;   // submit() draws it on the Canvas
        Making bubble = new Making(line, BuildConfig.IMAGE_JNI ? "Picture" : "Test picture · preview only") {
            @Override void show(AssistantBubble reply, File file, String kind) { showPicture(reply, file, kind, line); }
            @Override void save(JSONObject answer, File file, String kind) throws JSONException {
                answer.put("text", pictureLabel(kind)).put("picture", file.getName()).put("pictureModel", kind).put("drawLine", line);
            }
            @Override void again() { drawPicture(line, true); }
            @Override void download() { ImageModelPicker.choose(ChatActivity.this); }
        };
        bubble.start(new ImageTurn(this, chatId, request, bubble), "Picture ready");
        return true;
    }

    /**
     * "Make a sound of rain on a tent", "make calm piano music". Asked for by voice, it is played once when it is ready.
     * Chosen in the Create menu or asked for again, it is never a change to an open page.
     */
    private boolean makeSound(String line, boolean chosen) {
        if (!mayMake(line) || !SoundTurn.available(this)) return false;
        AudioRequest request = AudioRequest.parse(line);
        if (request == null) return false;
        // With a page of the person's own open, "make a jump sound for the game" is a change to that page.
        if (!chosen && canvasMode && !sketchCanvas && lastCanvasHtml != null && AudioPrompt.forPage(line)) return false;
        if (request.refusal != null) {
            refuse(request.refusal);
            return true;
        }
        final boolean spoken = roomHeard;
        final String label = soundLabel(request.kind);
        Making bubble = new Making(line, BuildConfig.IMAGE_JNI ? label : "Test sound · preview only") {
            @Override void show(AssistantBubble reply, File file, String kind) {
                SoundPlayer player = showSound(reply, file, kind, line);
                if (spoken && inFront && player != null) player.play();
            }
            @Override void save(JSONObject answer, File file, String kind) throws JSONException {
                answer.put("text", label).put("sound", file.getName()).put("soundKind", kind).put("soundLine", line);
            }
            @Override void again() { makeSound(line, true); }
            @Override void download() { SoundModelPicker.choose(ChatActivity.this, request.kind); }
        };
        bubble.start(new SoundTurn(this, chatId, request, bubble), label + " ready");
        return true;
    }

    /** The reply while a picture or a sound is made: progress and Stop, then what came of it. */
    private abstract class Making implements MediaTurn.Listener {
        private final String asked;
        private final AssistantBubble reply;
        private final ProgressBar bar;
        private final TextView stop;
        private MediaTurn turn;
        private String ready;

        Making(String asked, String title) {
            this.asked = asked;
            voice.stop();
            slackNext.clear();
            lastSketch = null;
            busy = true;
            if (chatId == null) chatId = ChatStore.newId();
            addUserBubble(asked);
            reply = addAssistantBubble(title);
            reply.body.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            bar = new ProgressBar(ChatActivity.this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setProgressTintList(ColorStateList.valueOf(HOTPINK));
            reply.card.addView(bar, new LinearLayout.LayoutParams(dp(216), dp(12)));
            stop = pictureButton("Stop", v -> { if (making != null) making.stop(); });
            reply.card.addView(stop);
        }

        /** Shows the finished file in the reply. */
        abstract void show(AssistantBubble reply, File file, String kind);
        /** What the chat file has to keep to show it again. */
        abstract void save(JSONObject answer, File file, String kind) throws JSONException;
        /** The same line once more. */
        abstract void again();
        /** The models that can be downloaded for it. */
        abstract void download();

        void start(MediaTurn turn, String ready) {
            this.turn = turn;
            this.ready = ready;
            making = turn;
            // It can take minutes, and with the screen off Android may stop the work.
            getWindow().getDecorView().setKeepScreenOn(true);
            updateActionButton();
            updateVoiceButton(false);
            updateNewChatButton();
            turn.start();
        }

        @Override public void progress(String text, int done, int total) {
            if (destroyed) return;
            reply.body.setText(text);
            bar.setIndeterminate(total == 0);
            if (total > 0) {
                bar.setMax(total);
                bar.setProgress(done);
            }
            setStatus(text, HOTPINK, true);
        }

        @Override public void finished(File file, String kind, String error) {
            making = null;
            getWindow().getDecorView().setKeepScreenOn(false);
            if (destroyed) {
                if (file != null) file.delete();
                return;
            }
            busy = false;
            modelLoadedOnce = false;
            reply.card.removeView(bar);
            reply.card.removeView(stop);
            reply.spinner.setVisibility(View.GONE);
            if (file == null) {
                reply.body.setText(error);
                if (turn.missing) {
                    FlowRow row = chipRow(reply);
                    row.addView(pictureButton("Download", v -> download()));
                    row.addView(pictureButton("Try again", v -> again()));
                    if (turn instanceof ImageTurn) addPenButton(row, asked);
                }
            } else {
                show(reply, file, kind);
            }
            try {
                JSONObject answer = new JSONObject().put("role", "assistant").put("text", error);
                if (file != null) save(answer, file, kind);
                bubbles.put(new JSONObject().put("role", "user").put("text", asked));
                bubbles.put(answer);
            } catch (JSONException ignored) { }
            saveChat();
            updateActionButton();
            updateVoiceButton(voice.active());
            updateNewChatButton();
            setStatus(file == null ? error : ready, DOT_READY, false);
            scrollToBottom(true);
        }
    }

    private void updateAttachButton() {
        boolean create = roomSlug == null && collection == null && !createItems().isEmpty();
        attachBtn.setVisibility(roomSlug != null || create ? View.VISIBLE : View.GONE);
        attachBtn.setContentDescription(roomSlug != null ? "Attach a photo or file" : "Create");
    }

    private java.util.List<CreateMenu> createItems() {
        boolean pictures = BuildConfig.DEBUG && (!BuildConfig.IMAGE_JNI
                || new File(getApplicationInfo().nativeLibraryDir, "liblfimage.so").isFile());
        return CreateMenu.offered(pictures, SoundTurn.available(this));
    }

    /** The + of a private chat. A small menu at the button, so that a page on the Canvas stays in view. */
    private void showCreateMenu() {
        android.widget.PopupMenu menu = new android.widget.PopupMenu(this, attachBtn, Gravity.START);
        menu.getMenu().add(0, -1, 0, "Create").setEnabled(false);
        for (CreateMenu item : createItems()) menu.getMenu().add(0, item.ordinal(), 0, item.label);
        menu.setOnMenuItemClickListener(chosen -> {
            create(CreateMenu.values()[chosen.getItemId()]);
            return true;
        });
        menu.show();
    }

    /** The beginning from the Create menu, until a line is sent. */
    private String begun;

    private void create(CreateMenu item) {
        if (item == CreateMenu.STORY) {
            openDreamworld("com.thinkoff.tensorfold.StoryActivity");
            return;
        }
        if (faceToFace != null && faceToFace.isOn()) {
            Toast.makeText(this, "Leave Group mode before making something.", Toast.LENGTH_SHORT).show();
            return;
        }
        voice.stop();   // what it hears would replace the words
        begun = item.begin;
        input.setText(item.line(input.getText().toString()));
        input.setSelection(input.length());
        input.requestFocus();
        showKeyboard(20);
    }

    /** Android opens the keyboard only for the window in front, and the menu is just closing. */
    private void showKeyboard(int tries) {
        if (destroyed || tries == 0) return;
        if (hasWindowFocus() && getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(input, 0)) return;
        uiHandler.postDelayed(() -> showKeyboard(tries - 1), 50);
    }

    /** The books, or the screen for a new one. */
    private void openDreamworld(String screen) {
        if (busy) {
            Toast.makeText(this, "Wait for the current answer to finish first.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (faceToFace != null && faceToFace.isOn()) {
            Toast.makeText(this, "Leave Group mode before opening a book.", Toast.LENGTH_SHORT).show();
            return;
        }
        voice.stop();
        // A new install or update has no verdict yet. The story waits for it (StoryPhone.check).
        if (ModelSpec.current(this).isQwen4()) autoGpuSelfCheck(true);
        startActivity(new Intent().setClassName(this, screen));
    }

    private TextView pictureButton(String label, View.OnClickListener tap) {
        TextView button = chip(label);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setMinWidth(dp(56));
        button.setOnClickListener(tap);
        return button;
    }

    private static String pictureLabel(String kind) {
        ImageModels.Model m = ImageModels.byId(kind);
        return m == null ? "Test picture" : m.spec.label;
    }

    private void showPicture(AssistantBubble reply, File file, String kind, String line) {
        reply.spinner.setVisibility(View.GONE);
        reply.body.setTypeface(null, Typeface.NORMAL);
        reply.body.setText(pictureLabel(kind));
        reply.body.setTextSize(13);
        if (file == null || !file.isFile()) {
            reply.body.setText("This picture is no longer available.");
            return;
        }
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription("Picture for “" + line + "”");
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(280), dp(280));
        size.topMargin = dp(8);
        reply.card.addView(image, size);
        FlowRow actions = chipRow(reply);
        actions.addView(pictureButton("Save", v -> pictureActions.save(file)));
        actions.addView(pictureButton("Share", v -> pictureActions.share(file)));
        if (BuildConfig.DEBUG) actions.addView(pictureButton("Again", v -> drawPicture(line, true)));
        if (BuildConfig.DEBUG) addPenButton(actions, line);
        actions.addView(pictureButton("Report", v -> pictureActions.report(file, pictureLabel(kind))));
        int screen = epoch;
        worker.execute(() -> {
            android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
            options.inSampleSize = 2;
            android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeFile(file.getPath(), options);
            onUi(() -> {
                if (screen != epoch) return;
                if (bitmap == null) {
                    reply.body.setText("This picture couldn’t be opened.");
                    image.setVisibility(View.GONE);
                    reply.card.removeView(actions);
                    remixRows.remove(actions);
                } else image.setImageBitmap(bitmap);
            });
        });
    }

    /** An open microphone would hear the loudspeaker and send it as the person's own words. */
    private boolean quietForSound() {
        if (faceToFace != null && faceToFace.isOn() && !faceToFace.isTextOnly()) {
            Toast.makeText(this, "Turn the Group mode microphone off to play this.", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (voice.active()) voice.stop();
        return true;
    }

    private static String soundLabel(String kind) { return AudioPrompt.KIND_MUSIC.equals(kind) ? "Music" : "Sound"; }

    /** The finished sound with its player, or null when the file is gone. */
    private SoundPlayer showSound(AssistantBubble reply, File file, String kind, String line) {
        reply.spinner.setVisibility(View.GONE);
        reply.body.setTypeface(null, Typeface.NORMAL);
        reply.body.setTextSize(13);
        if (file == null || !file.isFile()) {
            reply.body.setText("This " + soundLabel(kind).toLowerCase(java.util.Locale.ROOT) + " is no longer available.");
            return null;
        }
        reply.body.setText(BuildConfig.IMAGE_JNI ? "Stable Audio 3 Small" : "Test sound");
        SoundPlayer player = new SoundPlayer(this, file, DEEP_MAGENTA, this::quietForSound);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(280), LinearLayout.LayoutParams.WRAP_CONTENT);
        size.topMargin = dp(8);
        reply.card.addView(player, size);
        FlowRow actions = chipRow(reply);
        actions.addView(pictureButton("Save", v -> pictureActions.save(file)));
        actions.addView(pictureButton("Share", v -> pictureActions.share(file)));
        if (SoundTurn.available(this)) actions.addView(pictureButton("Again", v -> makeSound(line, true)));
        actions.addView(pictureButton("Report", v -> pictureActions.report(file, "Stable Audio 3 Small")));
        return player;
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
        if (busy || bubbles.length() == 0) return;
        if (chatId == null) chatId = ChatStore.newId();
        try {
            ChatStore.save(getFilesDir(), chatId, BuiltInSearchCore.forDisk(history, notSaved), bubbles, canvasMode, sketchCanvas, lastCanvasHtml);
        } catch (JSONException e) {
            android.util.Log.w("TensorFold", "Chat could not be saved: " + e);
        }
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
        if (getPreferences(0).getBoolean("turn_active", false)) {
            getPreferences(0).edit().putBoolean("turn_active", false).apply();
            Toast.makeText(this, "The app was closed while it was answering. Your chat is restored: send the "
                    + "question again to get the answer.", Toast.LENGTH_LONG).show();
        }
    }

    /** Puts a saved chat on screen and in the model's history (the whole history is sent each turn). */
    private void drawChat(JSONObject saved) {
        history = saved.optJSONArray("history");
        bubbles = saved.optJSONArray("bubbles");
        if (BuildConfig.DEBUG && bubbles.optJSONObject(0) != null && bubbles.optJSONObject(0).has("collection")) {
            collection = DocumentStore.open(getFilesDir(), bubbles.optJSONObject(0).optString("collection"));
            updateAttachButton();
            input.setHint(composerHint());
            addFinishedAssistantBubble(collection == null ? "The collection for this chat was deleted."
                    : "Questions about “" + collection.name + "”", false);
        }
        for (int i = 0; i < bubbles.length(); i++) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b == null) continue;
            if ("user".equals(b.optString("role"))) {
                addUserBubble(b.optString("text"));
            } else {
                addSavedReply(b, saved.optBoolean("canvas"));
            }
        }
        if (saved.has("canvasHtml")) loadCanvasHtml(saved.optString("canvasHtml"));
        if (ChatStore.drawingOnly(saved, CANVAS_SYSTEM)) {
            // Opening a chat with a drawing says nothing about the user's own choice of Canvas: that stays.
            boolean chosen = getPreferences(0).getBoolean(LAST_CANVAS, false);
            openForDrawing();
            getPreferences(0).edit().putBoolean(LAST_CANVAS, chosen).apply();
        } else if (saved.optBoolean("canvas") != canvasMode) toggleCanvasMode();
        // The last answer was a drawing: a change ("add whiskers") draws it again with the change.
        // Remarks after it (answers that are neither a drawing nor a page, to a remark) keep it.
        lastSketch = null;
        turnService = false; // a service run belongs to its own chat (a reviewer)
        for (int i = bubbles.length() - 1; i >= 0; i--) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b == null) continue;
            if (b.has("sketch")) { lastSketch = b.optString("sketch"); break; }
            if (b.optBoolean("page") || ("user".equals(b.optString("role")) && !CanvasCore.isRemark(b.optString("text")))) break;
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
                // A page taller than the screen scrolls (a landing page could not reach its end: a tester,
                // 14 Dec 2026); a game's canvas still fits the screen by the rule below.
                + "<style>html,body{margin:0;padding:0;max-width:100vw;overflow-x:hidden;overflow-y:auto;-webkit-overflow-scrolling:touch;}"
                + "canvas{max-width:100vw!important;max-height:100vh!important;width:auto!important;height:auto!important;object-fit:contain!important;}</style>"
                + "<script>" + CanvasCore.PAGE_STORAGE + CANVAS_CHECKS + "</script>";
        String wrapped;
        int headIdx = CanvasCore.lower(html).indexOf("<head>");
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
        ShareProvider.clearOld(root);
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
        // The message box is the room's now, and the page is the private chat's.
        if (roomSlug != null) { roomLine("Go back to your chat first, then tap Fix it."); return; }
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
        messageTo = null;
        messageByMail = false;
        if (busy) return;
        slackNext.clear();
        exitRoom();
        voice.stop();
        epoch++;
        SlackConnection.clearSearch();
        history = new JSONArray();
        notSaved.clear();
        keptFrom = 0;
        bubbles = new JSONArray();
        failedTurns = 0;   // a failure in the old chat must not count toward the new chat's fresh start
        turnPrompt = null;
        contextTrimNoted = false;
        // The old chat stays saved in the list (Chats); the next save starts a new one.
        chatId = null;
        collection = null;
        updateAttachButton();
        input.setHint(composerHint());
        ChatStore.setCurrent(getFilesDir(), null);
        // The new chat starts with an empty Canvas: otherwise the old page stays on screen, the next save writes it
        // into the new chat's file, and the "no HTML page" hint never shows because a page seems to exist.
        lastCanvasHtml = null;
        pendingCanvasPage = null;
        canvasError = null;
        canvasErrorBar.setVisibility(View.GONE);
        lastSketch = null;
        turnService = false; // a service run belongs to its own chat (a reviewer)
        if (sketchCanvas && canvasMode && !getPreferences(0).getBoolean(LAST_CANVAS, false)) toggleCanvasMode();
        sketchCanvas = false;   // the user's own Canvas stays open, for pages again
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
     * chat, not a page (a tester, Fold8, 21 Dec 2026: with Canvas on, "search gmail for my flight" came back as a page).
     */
    private boolean turnService;
    /** This turn asks for an HTML page (Canvas on, no drawing, no service): the page rules are its system message. */
    private boolean turnHtmlCanvas;
    /**
     * Canvas on, and this turn is small talk or an ordinary question (CanvasCore.isPlainTalk): it has the tools and the
     * filter for the model's notes, and its answer is words. A page may follow in the next turn.
     */
    private boolean turnTalk;

    /** Control edition: a line spoken over another app, for the model. False when the chat cannot take it now. */
    private boolean takePhoneLine(String line) {
        // A drawing is made on the Canvas and needs no tools, so it is taken with Canvas on or tools off as well.
        boolean drawing = Sketch.subject(line) != null;
        // Canvas on (left on after a drawing) no longer turns a line away: a line said over another app is a phone turn
        // with the tools, never a page (a tester, Fold8, 19 Dec 2026: "start a new story in create mode", nothing happened).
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
        // The Mic was greyed out and dead after a typed phone command until something else redrew it (a tester, Fold8,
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
        if (voice.active()) voice.listenAgain();   // still in the chat: listen for the next line
    }

    /** What the assistant said before the user's last line, or "". */
    private String lineBefore() {
        boolean user = false;
        for (int i = bubbles.length() - 1; i >= 0; i--) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b == null) continue;
            if ("user".equals(b.optString("role"))) {
                if (user) return "";
                user = true;
            } else if (user && "assistant".equals(b.optString("role"))) return b.optString("text");
        }
        return "";
    }

    /** Phone calls by name: what happened is shown and said here; the call itself is PhoneCalls'. */
    private final PhoneCalls.Host callsHost = new PhoneCalls.Host() {
        public void callLine(String prompt, String shown, String spoken) {
            if (destroyed) return;
            if (prompt != null) addUserBubble(prompt);
            if (shown != null) addFinishedAssistantBubble(shown, false);
            try {
                if (prompt != null) bubbles.put(new JSONObject().put("role", "user").put("text", prompt));
                if (shown != null) bubbles.put(new JSONObject().put("role", "assistant").put("text", shown));
            } catch (JSONException ignored) {
            }
            if (prompt != null || shown != null) saveChat();
            updateNewChatButton();
            if (!spoken.isEmpty() && voice.active()) voice.say(spoken);
        }

        public void callForModel(String prompt) {
            if (destroyed || busy) return;
            skipDirect = true;
            input.setText(prompt);
            submit();
        }

        public void callVoiceCall(boolean started) {
            if (started) voice.callStarts();
            else voice.callFailed();
        }

        public void callVoiceHold(boolean on) {
            voice.hold(on);
        }
    };
    private final PhoneCalls calls = new PhoneCalls(this, callsHost);

    /** Who the message is for while "What should I write to Margit?" waits for its answer, and since when. */
    private String messageTo;
    private long messageAsked;
    /** That question is about an email, not a text message. */
    private boolean messageByMail;

    /**
     * "Send a message to Margit", "email Margit": asks what to write; the next line is the text. True: taken here, no
     * model turn. {@code waiting}: who the app has just asked about, or null; {@code byMail}: that was an email.
     */
    private boolean messageOrder(String prompt, String waiting, boolean byMail) {
        String to = MessageCore.bareTo(prompt), mailTo = to == null ? MessageCore.bareEmail(prompt) : null;
        if (mailTo != null) to = mailTo;
        if (to != null) {
            messageTo = to;
            messageByMail = mailTo != null;
            messageAsked = android.os.SystemClock.elapsedRealtime();
            String ask = "What should I write to " + to + "?";
            calls.closeQuestion();
            callsHost.callLine(prompt, ask, ask);
            return true;
        }
        // Another order instead of an answer ("set a timer", "open Slack", "search Gmail for my flight") is that order.
        // Naming a service is not enough: "I'll check my calendar and get back to you" is a text.
        String said = waiting != null && byMail ? MessageCore.mailAnswer(prompt, waiting) : prompt;
        if (waiting == null || MessageCore.otherOrder(said, waiting) || BridgesCore.openApp(prompt) != null
                || installedApp(BridgesCore.appsAsked(prompt)) != null) return false;
        if (MessageCore.cancelled(said)) {
            String no = byMail ? "OK, no email." : "OK, no message.";
            callsHost.callLine(prompt, no, no);
            return true;
        }
        java.util.Map<String, String> args = new java.util.HashMap<>();
        args.put("to", waiting);
        args.put("text", MessageCore.text(said, waiting));
        AgentTools.Call c = new AgentTools.Call("send_message", args);
        AgentTools.Result r;
        try { r = byMail ? AgentTools.email(this, c) : AgentTools.run(this, c); }
        catch (Exception e) { r = AgentTools.Result.refused(byMail ? "no mail app was found" : "no app for messages was found"); }
        callsHost.callLine(prompt, r.shown, "");
        return true;
    }

    /** Set by Send and by the microphone: only then may a line start a phone call. A starter or a remix never can. */
    private boolean byUser;

    private void submit() {
        boolean fromUser = byUser;
        byUser = false;
        String prompt = input.getText().toString().trim();
        if (busy || prompt.isEmpty() && (roomSlug == null || !roomAttach.any())) return;
        if (roomSlug != null) {
            // "Open Instagram" is for this phone, not for the room (S26, 24 Dec 2026: it was posted, nothing opened).
            // Only "open" and the exact name of an installed app: "show me the calendar" is a message for the room.
            String[] named = installedApp(BridgesCore.appsAsked(prompt));
            if (named != null && openLauncher(named)) {
                android.util.Log.i("TensorFold", "open app from a room: opened");
                input.setText("");
                setStatus("Opened " + named[0], DOT_READY, false);
                listenOn();   // in split screen the chat stays in front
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
        if (BuildConfig.DEBUG && collection != null && fromUser && !skipDirect && !phoneLine
                && (faceToFace == null || !faceToFace.isOn())) {
            askDocuments(prompt);
            return;
        }
        boolean forModel = skipDirect;
        skipDirect = false;
        final boolean phoneTurn = phoneLine;
        phoneLine = false;
        turnPhone = phoneTurn;
        // "Scroll up" with the chat in front: the chat scrolls. No bubble is added, since a new one brings the end back.
        // In split screen with the board connected, the board scrolls whatever is under its pointer.
        boolean board = !forModel && PendantHIDBridge.get().isConnected();
        ChatScroll way = forModel || canvasPane.getVisibility() == View.VISIBLE || board && isInMultiWindowMode() ? null
                : ChatScroll.command(prompt);
        if (way != null) {
            input.setText("");
            View child = scroll.getChildAt(0);
            int end = child == null ? 0 : child.getBottom() - scroll.getHeight();
            scroll.smoothScrollTo(0, way.target(scroll.getScrollY(), scroll.getHeight(), end));
            if (voice.active()) voice.listenAgain();   // a spoken conversation listens on
            return;
        }
        // "Click", "go home", "type hello" with the ESP32 board connected: straight to the board, no model turn.
        java.util.Map<String, String> onBoard = board ? PendantHIDCore.direct(prompt) : null;
        if (onBoard != null) {
            input.setText("");
            pendantDirect(new AgentTools.Call(PendantHIDCore.TOOL_NAME, onBoard));
            return;
        }
        // "What should I write to Margit?" waits for one line, whatever that line turns out to be: a call, a starter or a
        // model turn ends the question too, so no later line can become the text (24 Dec 2026).
        long asked = android.os.SystemClock.elapsedRealtime() - messageAsked;
        String waitingTo = fromUser && !forModel && asked >= 0 && asked < 180_000 ? messageTo : null;
        boolean waitingMail = messageByMail;
        messageTo = null;
        messageByMail = false;
        // "Call Margit": the app finds the number and calls; no model turn. While that question waits "Call Mum" may be
        // the text, so the app asks before it calls.
        // Not with Group mode on: its microphone and voice would go on during the call.
        if (fromUser && !forModel && (faceToFace == null || !faceToFace.isOn()) && calls.order(prompt, waitingTo != null)) {
            slackNext.clear();
            if (slackCard != null && slackCard.isShowing()) slackCard.dismiss();   // one question at a time
            input.setText("");
            return;
        }
        if (fromUser && !forModel && (faceToFace == null || !faceToFace.isOn()) && messageOrder(prompt, waitingTo, waitingMail)) {
            input.setText("");
            return;
        }
        boolean chosen = begun != null && prompt.startsWith(begun);
        begun = null;
        if (fromUser && !forModel && !phoneTurn && waitingTo == null && (makeSound(prompt, chosen)
                || drawPicture(prompt, chosen && pictures() == DrawWay.Pictures.MISSING && !DrawWay.pen(prompt, DrawWay.Pictures.READY, lastSketch)))) {
            input.setText("");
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
            if (voice.active()) voice.listenAgain();   // a spoken conversation listens on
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
            if (voice.active()) voice.listenAgain();   // not opened, or in split screen: the chat is still in front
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
                if (voice.active()) voice.listenAgain();   // a spoken conversation listens on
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
        final boolean redraw = !phoneTurn && DrawWay.change(prompt, lastSketch);   // "paint it blue"
        sketchWhat = redraw ? lastSketch : penSubject(prompt);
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
        if (sketchWhat != null && lastSketch != null && !drawElsewhere && redraw) sketchWhat = lastSketch;
        turnPicture = BuildConfig.DEBUG && sketchWhat != null ? DrawWay.pictureLine(prompt, sketchWhat, sketchWhat.equals(lastSketch) ? lastSketch : null) : null;
        turnForcedPen = sketchWhat != null && DrawWay.asksPicture(prompt) && pictures() == DrawWay.Pictures.NEVER;
        // A remark in between ("that's a special cat") leaves the drawing on the Canvas, so "add whiskers" after it
        // still changes the drawing (MiniCPM5-15B wrote a page instead, 19 Dec 2026).
        if (sketchWhat != null || !CanvasCore.isRemark(prompt)) lastSketch = null;
        sketchShown = 0;
        sketchLoopStopped = false;
        if (sketchWhat != null && !canvasMode) {
            openForDrawing();
        }
        // Canvas asks for HTML pages only when the user turned it on; a drawing's Canvas leaves the chat as it was.
        // Canvas on, and a drawing asked for in another app: the turn has the phone tools, not the page.
        // A request for a service, connected here or not (the GitHub editions have no Gmail), and the follow-ups after
        // one until a page is asked for ("what terminal is it?" after a flight search): words, not a page (a reviewer).
        final String serviceName = BridgesCore.serviceAsked(prompt);
        final boolean followsService = turnService && !BridgesCore.asksForPage(prompt);
        final boolean serviceTurn = canvasMode && sketchWhat == null && getPreferences(0).getBoolean(AgentTools.PREF, true)
                && (serviceName != null || followsService);
        turnService = serviceTurn;
        if (serviceTurn) android.util.Log.i("TensorFold", "Canvas on, the request is for a service: tools and words this turn");
        // Small talk and ordinary questions too; one about the surroundings keeps its own way below.
        turnTalk = canvasMode && !sketchCanvas && sketchWhat == null && !drawElsewhere && !phoneTurn && !serviceTurn
                && CanvasCore.isPlainTalk(prompt, lastCanvasHtml) && !EnvironmentReader.isQuestion(prompt);
        if (turnTalk) android.util.Log.i("TensorFold", "Canvas on, plain talk: tools and words this turn");
        final boolean htmlCanvas = canvasMode && !sketchCanvas && !drawElsewhere && !phoneTurn && !serviceTurn && !turnTalk;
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
        turnSaved = null;
        turnPrompt = prompt;
        askedAgain = false;
        pageAgain = false;
        turnReadPrivate = false;
        turnAskedPremium = false;
        final boolean talkFirst = turnTalk && history.length() == 0;
        try {
            if (history.length() == 0) {
                String system = htmlCanvas && sketchWhat == null
                        ? CANVAS_SYSTEM
                        : systemInstruction().trim();
                // The first-run answers (name, what to help with): this chat only. Connected apps and Server mode
                // send their own messages and never get this line.
                String personal = PersonalStartSheet.systemLine(this);
                if (personal != null) system = system.isEmpty() ? personal : system + " " + personal;
                // What the user's own model list tells its model, shown where the list is added.
                String own = htmlCanvas ? "" : ModelList.instructions(this, ModelSpec.current(this));
                if (!own.isEmpty()) system = system.isEmpty() ? own : system + " " + own;
                if (tools) {
                    system = (system.isEmpty() ? "" : system + "\n") + AgentTools.systemBlock(new java.util.Date(),
                            webSearchOn(), PhoneControl.ready(this) && ModelSpec.current(this).worksPhone() ? PhoneControl.toolLines() : "",
                            GmailTools.usable(this), CalendarTools.usable(this), DriveTools.usable(this), OutlookTools.usable(this),
                            roomSlug == null && SlackConnection.usable(this),
                            roomSlug == null && PendantHIDBridge.get().isConnected(), roomSlug == null && PhoneCalls.possible(this), SlackConnection.SEARCH);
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
            // Canvas on too: a Gmail search is the app's own, and its answer is words, not a page (a reviewer, 21 Dec 2026:
            // with Canvas on the request went to the page model and came back as HTML).
            gmailWords = sketchWhat == null && getPreferences(0).getBoolean(AgentTools.PREF, true) && GmailTools.usable(this)
                    ? BridgesCore.gmailAsk(prompt) : null;
            askedTool = tools && gmailWords == null ? BridgesCore.serviceTool(prompt, GmailTools.usable(this),
                    CalendarTools.usable(this), DriveTools.usable(this), SlackConnection.usable(this), SlackConnection.SEARCH) : null;
            // Outlook by name, or as the only mail or calendar connected.
            if (tools && askedTool == null && gmailWords == null && OutlookTools.usable(this)) {
                askedTool = BridgesCore.outlookTool(prompt, GmailTools.usable(this), CalendarTools.usable(this));
            }
            // A build that only sends to Slack says so instead of making up messages.
            final boolean noSearch = !SlackConnection.SEARCH && "slack_search".equals(askedTool);
            if (noSearch) {
                askedTool = null;
                if (turnNotesAt < 0) turnNotesAt = history.length();
            }
            turnHint = noSearch ? SlackCore.NO_SEARCH : askedTool == null ? "" : BridgesCore.toolHint(askedTool, prompt, new java.util.Date(), java.util.TimeZone.getDefault());
            // Asked for a service this app has not got connected: the model says so rather than make up results.
            if (tools && askedTool == null && gmailWords == null && serviceName != null && !serviceUsable(serviceName)) {
                final boolean locked = !(serviceName.equals("Outlook") ? OutlookTools.open(this) : BridgeAccess.open(this));
                // Outlook answered "my calendar" and "my mail" during the free day: it is what is locked now.
                final String mine = locked && !serviceConnected(serviceName) && Outlook.connected(this) && !OutlookTools.open(this)
                        && BridgesCore.outlookTool(prompt, false, false) != null ? "Outlook" : serviceName;
                final boolean dayOver = locked && serviceConnected(mine);
                turnHint = dayOver ? BridgesCore.dayOverHint(mine) : Accounts.hint(serviceName) != null ? Accounts.hint(serviceName)
                        : BridgesCore.notConnectedHint(serviceName, serviceWhere(serviceName));
                if (dayOver) messages.post(this::askPremium);
                // The hint goes out on the request message; without this mark it was never sent (a reviewer).
                if (turnNotesAt < 0) turnNotesAt = history.length();
                android.util.Log.i("TensorFold", "the request is for " + serviceName + ", not connected here: the model is told");
            }
            if (askedTool != null) {
                android.util.Log.i("TensorFold", "the request needs " + askedTool + ": the model is told before its reply");
                if (turnNotesAt < 0) turnNotesAt = history.length();
            }
            // The phone's own tools (timer, alarm, note, event, message): the form of a call goes with the request.
            if (tools && askedTool == null && gmailWords == null && turnHint.isEmpty() && AgentTools.mayAskTool(prompt)) {
                turnHint = AgentTools.callHint(prompt);
                if (turnNotesAt < 0) turnNotesAt = history.length();
                android.util.Log.i("TensorFold", "the request may need one of the phone's tools: the form of a call goes with it");
            }
            // The chat's first message holds the day and time it began; a chat opened again next day needs today's. Also a
            // question about the surroundings with Canvas on.
            turnNow = (tools || environmentAsk || gmailWords != null) && turnHistoryMark > 0
                    ? BridgesCore.nowLine(new java.util.Date(), java.util.TimeZone.getDefault()) : "";
            if (!turnNow.isEmpty() && turnNotesAt < 0) turnNotesAt = history.length();
            history.put(new JSONObject().put("role", "user").put("content", sketchWhat != null ? (BuildConfig.DEBUG && !redraw && !Sketch.isChange(prompt) ? DrawWay.withoutPen(prompt) : prompt) + Sketch.rulesFor(ModelSpec.current(this).id)
                    : htmlCanvas && !canvasChat && !environmentAsk && gmailWords == null && (!CanvasCore.isRemark(prompt) || beganInTalk())
                    ? prompt + CANVAS_TURN : prompt));
            JSONObject line = new JSONObject().put("role", "user").put("text", prompt);
            if (talkFirst) line.put("canvasTalk", true);
            bubbles.put(line);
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
            stoppedByUser = false;
            updateActionButton();
            setStatus("Reading the sensors…", MAGENTA, true);
            new Thread(() -> {
                String reading = EnvironmentReader.read(this, online);
                onUi(() -> {
                    if (stopPressed()) {
                        bubble.body.setText("");   // was "Thinking…"
                        lookupStopped(bubble);
                        return;
                    }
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
            turnReadPrivate = true;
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
                    if (stopPressed()) {
                        // Stop was tapped while the search ran: its result is dropped.
                        bubble.body.setText("");   // was "Thinking…"
                        lookupStopped(bubble);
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

    /**
     * The chat began with Canvas on and small talk, so its system message has no page rules: every page turn brings them,
     * also "it's too fast" and "ok tetris", which look like remarks.
     */
    private boolean beganInTalk() {
        for (int i = 0; i < bubbles.length(); i++) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b != null && b.optBoolean("canvasTalk")) return true;
        }
        return false;
    }

    /** The system message of a chat without Canvas, with the tools (if on): what a service turn or plain talk sends in a Canvas chat. */
    private String toolsSystem() {
        String system = systemInstruction().trim();
        String personal = PersonalStartSheet.systemLine(this);
        if (personal != null) system = system.isEmpty() ? personal : system + " " + personal;
        String own = ModelList.instructions(this, ModelSpec.current(this));
        if (!own.isEmpty()) system = system.isEmpty() ? own : system + " " + own;
        if (!getPreferences(0).getBoolean(AgentTools.PREF, true)) return system;
        return (system.isEmpty() ? "" : system + "\n") + AgentTools.systemBlock(new java.util.Date(),
                webSearchOn(), PhoneControl.ready(this) && ModelSpec.current(this).worksPhone() ? PhoneControl.toolLines() : "",
                GmailTools.usable(this), CalendarTools.usable(this), DriveTools.usable(this), OutlookTools.usable(this),
                roomSlug == null && SlackConnection.usable(this), false, false, SlackConnection.SEARCH);
    }

    /** A turn whose answer is words for the chat: no page, no drawing, and no code asked for. */
    private boolean wordsTurn(boolean tools) {
        return (tools || appRanTool || turnTalk) && sketchWhat == null && !BridgesCore.asksForCode(turnPrompt);
    }

    /** What the app's own search found, as the line above the answer. */
    private void showAppSearch(AssistantBubble bubble, String shown) {
        bubble.spinner.setVisibility(View.GONE);
        bubble.body.setText(styled(shown));
        try {
            bubbles.put(new JSONObject().put("role", "assistant").put("text", shown));
        } catch (JSONException ignored) {
        }
    }

    /** The words of this turn's "search Gmail for ..." when the app runs the search itself. */
    private String gmailWords;

    /**
     * One model turn on the history. With tools on, a reply that calls a tool runs it, and a lookup (the notes)
     * starts one more turn so the model can answer from the result; at most two such turns follow a question.
     */
    private void generate(final AssistantBubble reply, final int depth, final boolean tools) {
        reply.model = modelForReport();
        // The session holds the prompt and the reply together (EngineSetup.promptBudget): a long chat is sent as its
        // newest turns that fit, and the whole chat stays saved and on screen.
        int replyTokens = canvasMode ? CANVAS_REPLY_TOKENS : CHAT_REPLY_TOKENS;
        JSONArray withNotes = history;
        JSONObject asked = turnNotesAt >= 0 ? history.optJSONObject(turnNotesAt) : null;
        if (asked != null && (!turnNow.isEmpty() || !turnNotes.isEmpty() || !turnHint.isEmpty())) {
            // The notes and the hint stay in the chat as they were sent: the engine reuses what it read only while each
            // run starts with exactly the last one, and a request sent with its notes and kept without them made it read
            // the whole chat again on the next turn (Fold8: 830 tokens, 22 s, 21 Dec 2026). The bubbles keep the
            // question alone. Sent once, so a run after a tool call does not add them twice.
            try {
                history.put(turnNotesAt, new JSONObject().put("role", asked.optString("role"))
                        .put("content", turnNow + turnNotes + asked.optString("content") + turnHint));
                turnNow = "";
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
        // Also a chat begun in words with Canvas turned on later (a reviewer's harness): its pages and their page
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
        keptFrom = ChatContext.keepFrom(withNotes, EngineSetup.promptBudget(replyTokens), keptFrom);
        JSONArray sent = ChatContext.from(withNotes, keptFrom);
        // A change to a page whose code no longer fits next to the chat: the page goes with the request.
        String lostPage = turnHtmlCanvas && depth == 0 && sketchWhat == null && !appRanTool && !CanvasCore.isRemark(turnPrompt)
                && !EnvironmentReader.isQuestion(turnPrompt) ? ChatContext.lostPage(withNotes, keptFrom, lastCanvasHtml) : null;
        JSONArray pageTurn = lostPage == null ? null
                : ChatContext.withPage(withNotes, keptFrom, lostPage, EngineSetup.MAX_CTX - 64);
        if (pageTurn != null) {
            sent = pageTurn;
            android.util.Log.i("TensorFold", "Canvas: the page is sent again with the request, about "
                    + ChatContext.codeTokens(lostPage) + " tok");
        } else if (lostPage != null) {
            android.util.Log.i("TensorFold", "Canvas: the page is too long to be sent again");
            Toast.makeText(this, "This page is too long for the model to change. Ask for a simpler version.", Toast.LENGTH_LONG).show();
        } else if (sent.length() < withNotes.length() && !contextTrimNoted) {
            contextTrimNoted = true;
            Toast.makeText(this, "This chat is longer than the model's memory: it now remembers only the newest part. "
                    + "Start a new chat for a fresh topic.", Toast.LENGTH_LONG).show();
        }
        // The reply began with a plan in words: the same request once more, with a word on how to begin. Not kept in the chat.
        if (pageAgain && turnHtmlCanvas && sent.length() > 0) {
            try {
                JSONArray again = new JSONArray(sent.toString());
                JSONObject ask = again.getJSONObject(again.length() - 1);
                if ("user".equals(ask.optString("role"))) ask.put("content", ask.optString("content") + CanvasCore.START_WITH_PAGE);
                sent = again;
            } catch (JSONException ignored) {
            }
        }
        pageAgain = false;
        final String formatted = sent.toString();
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
        // A repeat the user may have asked for, now or in the message before, is left longer.
        final java.util.List<String> loopAsked = turnPrompt == null ? null : BridgesCore.askedIn(bubbles);
        // A note in front of the answer: the rest of the reply is not shown and the model is asked again, once. How long the
        // note may be for both to go with everything sent now, or -1 when this turn is not asked again.
        final int noteRoom = tools && mayAskAgain(loopAsked) ? EngineSetup.promptBudget(replyTokens) - totalTok
                - 8 * (sent.length() + 2) - ChatContext.tokens(Musing.ASK_AGAIN) : -1;
        // Writing a token takes about as long as reading four: past that a stop is quicker, whatever is read again.
        final int noteMost = EngineSetup.STOP_KEEPS_PROMPT ? 0 : Math.min(noteRoom, totalTok / 4);
        final boolean[] noted = {false};
        final boolean[] planned = {false};   // a page was asked for and a plan in words came (CanvasCore.plansFirst)

        busy = true;
        stoppedByUser = false;
        final EngineRuns.Run run = chatRun = new EngineRuns.Run();
        genStartNano = System.nanoTime();
        firstTokenNano = 0;

        voice.generationStarted();
        stageGenerating = (turnHtmlCanvas || turnTalk) && sketchWhat == null;   // a drawing is watched as it comes, not behind the stage
        stageText = "";
        if (stageGenerating) updateStage();
        updateFriendlyStats();
        updateActionButton();
        updateVoiceButton(false);
        updateNewChatButton();

        final int turn = epoch;
        setStatus(modelLoadedOnce ? "Thinking on device…" : "Loading model & prefill…", MAGENTA, true);
        uiHandler.removeCallbacks(elapsedTicker);
        uiHandler.postDelayed(elapsedTicker, 300);

        final String modelPath = ModelSpec.current(this).path(this);
        final boolean mayThink = !ModelSpec.current(this).isQwen4();   // see Thoughts

        worker.execute(() -> {
            try {
                if (depth == 0) {
                    Boolean gpuOk = gpuSelfCheck(modelPath, run);
                    if (gpuOk == null) {
                        android.util.Log.i("TensorFold", "turn ended in the GPU self-check (stopped)");
                        // Stop during the check: the screen leaves its busy state, as after any stopped turn
                        // (a tester, Fold8, 21 Dec 2026: "stop button does not work").
                        onUi(() -> {
                            busy = false;
                            reply.spinner.setVisibility(View.GONE);
                            showStopped(reply);
                            getPreferences(0).edit().putBoolean("turn_active", false).apply();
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
                final boolean firstLoad = !modelLoadedOnce;
                if (firstLoad) markEngineStart("model load and first reply");
                try {
                final EngineBridge.Stream show = delta -> onUi(() -> {
                    if (epoch != turn || loopCut[0] || planned[0]) return;   // words that arrive after a loop was cut are not shown
                    if (noted[0]) {
                        // Not shown either, but kept: the engine has read them.
                        count[0]++;
                        String text = SpeechText.streamed(delta);
                        answer.setLength(0);
                        answer.append(text);
                        if (run.cancelled()) return;
                        if (AgentTools.callAt(text) < 0) {
                            setStatus("Thinking on device…", MAGENTA, true);
                            if (ChatContext.tokens(text) > noteMost) EngineBridge.cancel(run);
                            return;
                        }
                        noted[0] = false;   // it calls its tool by itself: a reply as any other
                    }
                    if (firstTokenNano == 0) {
                        firstTokenNano = System.nanoTime();
                        android.util.Log.i("TensorFold", String.format(java.util.Locale.ROOT, "first word after %.1f s",
                                (firstTokenNano - genStartNano) / 1e9));
                        modelLoadedOnce = true;
                        new Thread(() -> EngineSetup.dropOldPack(this)).start();
                        uiHandler.removeCallbacks(elapsedTicker);
                        reply.body.setTextColor(TEXT_SOFT);
                        reply.body.setTypeface(null, Typeface.NORMAL);
                    }
                    count[0]++;
                    String text = SpeechText.streamed(delta);
                    answer.setLength(0);
                    answer.append(text);
                    // The same lines over and over until the reply limit (Qwen4 on the Duo, 20 Dec 2026, 500 tokens
                    // read aloud): stopped, and one copy kept.
                    // Also with Tools off (25 Dec 2026); a page has its own check below.
                    if (!turnHtmlCanvas && !loopCut[0] && sketchWhat == null && BridgesCore.repeatStart(text, loopAsked) >= 0) {
                        loopCut[0] = true;
                        android.util.Log.i("TensorFold", "the reply repeats itself: stopped at " + count[0] + " tokens");
                        EngineBridge.cancel(run);   // this reply only, never a Server mode answer that began since
                    }
                    if (turnHtmlCanvas && !askedAgain && sketchWhat == null && ModelSpec.current(this).isQwen4() && CanvasCore.plansFirst(text)) {
                        planned[0] = true;
                        reply.body.setText("…");
                        EngineBridge.cancel(run);
                        return;
                    }
                    if (turnHtmlCanvas && !loopCut[0] && CanvasCore.pageLoops(text)) {
                        loopCut[0] = true;
                        android.util.Log.i("TensorFold", "the page repeats itself: stopped at " + count[0] + " tokens");
                        EngineBridge.cancel(run);   // this reply only, never a Server mode answer that began since
                    }
                    // Thoughts written in front of the answer ("The user just said hello...") are neither shown nor
                    // spoken (a tester on the S26, 19 Dec 2026).
                    String seen = mayThink ? Thoughts.answer(text, false) : text;
                    // Before a tool call the words are complete: nothing of them is held back any more.
                    final boolean called = tools && AgentTools.callAt(seen) >= 0;
                    String shown = tools ? Musing.strip(AgentTools.visible(seen), called) : seen;
                    // The model answered with strokes anyway: it is a drawing, drawn on the Canvas, never read out.
                    if (sketchWhat == null && !turnPhone && Sketch.looksLikeDrawing(text)) {
                        sketchWhat = turnSketchBefore != null ? turnSketchBefore : "the drawing";
                        if (!canvasMode) openForDrawing();
                    }
                    if (shown.isEmpty() && !loopCut[0] && opensWithNote(text, false, noteRoom)) noted[0] = true;
                    if (sketchWhat != null) {
                        java.util.List<int[]> raw = Sketch.parse(text), strokes = Sketch.tidy(raw);
                        if (strokes.size() > sketchShown) {
                            // The page is loaded once; later strokes are added to it, so the one being drawn is not
                            // cut off and the Canvas does not flash (a review, 19 Dec 2026).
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
                            EngineBridge.cancel(run);   // this reply only, never a Server mode answer that began since
                        }
                        shown = Sketch.progress(sketchWhat, strokes.size());
                        reply.body.setText(shown);
                    } else if (shown.isEmpty()) reply.body.setText(tools ? "…" : "");
                    else if (wordsTurn(tools)) {
                        // A chat answer is words: markup and code the user did not ask for are never on screen, also
                        // while the reply comes in (a tester, Fold8, 21 Dec 2026: Gmail, calendar and Slack showed HTML).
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
                    if (mayThink) {
                        told = Thoughts.flow(text, false);
                        if (tools) told = Musing.strip(AgentTools.visible(told), called);
                    }
                    // Lines that repeat are read once it is clear that they are no loop.
                    if (sketchWhat != null || !BridgesCore.repeating(text))
                        voice.generationText(sketchWhat != null ? "" : SpeechText.withoutCode(told), called);

                    double secs = (System.nanoTime() - firstTokenNano) / 1e9;
                    double tps = secs > 0.05 ? Math.max(0, count[0] - 1) / secs : 0;
                    setStatus(String.format("Generating · %d tok · %.1f tok/s", count[0], tps), MAGENTA, true);
                    scrollToBottom(false);
                });
                final byte[][] last = {null};
                EngineBridge.generate(run, modelPath, formatted, () -> applyEngineEnv(fastModeOn()), delta -> {
                    last[0] = delta;
                    show.token(delta);
                });
                // The whole reply was a thought ("The user is saying hello to me. I should respond with a friendly
                // greeting.", RedMagic, 30 Dec 2026): asked once more, and only the answer is shown.
                final String thought = !tools || mayThink || turnHtmlCanvas || last[0] == null || run.cut() || run.cancelled()
                        ? null : Musing.onlyThought(SpeechText.streamed(last[0]));
                if (thought != null) {
                    android.util.Log.i("TensorFold", "the reply was only a thought: asked again");
                    final byte[] before = (thought + "\n\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    EngineBridge.generate(run, modelPath, Musing.askAgain(formatted, thought), () -> applyEngineEnv(fastModeOn()), delta -> {
                        byte[] both = java.util.Arrays.copyOf(before, before.length + delta.length);
                        System.arraycopy(delta, 0, both, before.length, delta.length);
                        show.token(both);
                    });
                }
                } finally {
                    if (firstLoad) clearEngineStart();
                }

                onUi(() -> {
                    success[0] = true;
                    // A note without an answer can end before it was seen to be one.
                    if (!loopCut[0] && opensWithNote(answer.toString(), true, noteRoom)) noted[0] = true;
                    if (noted[0] || planned[0]) return;   // the next reply is the one that is measured
                    double secs = firstTokenNano == 0 ? 0 : (System.nanoTime() - firstTokenNano) / 1e9;
                    double tps = secs > 0 ? Math.max(0, count[0] - 1) / secs : 0;
                    // The plain-words line uses this same measurement, and none when fewer than two tokens came.
                    lastDecodeTokPerSec = count[0] >= 2 ? tps : 0;
                    android.util.Log.i("TensorFold", String.format(java.util.Locale.ROOT, "reply: %d tokens at %.1f tok/s",
                            count[0], tps));
                    setStatus(String.format("%d tokens · %.2f tok/s decode · PSS %d MB",
                            count[0], tps, Debug.getPss() / 1024), DOT_READY, false);
                });
            } catch (Throwable e) {
                onUi(() -> {
                    settleText();
                    reply.body.setTextColor(DOT_ERROR);
                    reply.body.setTypeface(null, Typeface.NORMAL);
                    reply.body.setText("Engine error: " + e.getMessage());
                    setStatus("Engine error: " + e.getMessage(), DOT_ERROR, false);
                });
            } finally {
                onUi(() -> {
                    uiHandler.removeCallbacks(elapsedTicker);
                    if (stopPressed()) {
                        // Stop while a note was written and "…" shown: there was no answer yet.
                        if (noted[0] || noteRoom >= 0 && sketchWhat == null
                                && Musing.strip(AgentTools.visible(answer.toString(), true)).isEmpty()) answer.setLength(0);
                    } else if (planned[0] && epoch == turn) {
                        askedAgain = true;
                        pageAgain = true;
                        android.util.Log.i("TensorFold", "a plan instead of the page: asked again");
                        generate(reply, depth, tools);
                        return;
                    } else if (noted[0] && success[0] && epoch == turn) {
                        // Into the chat as the engine read it, so that it reuses it; without a call begun since.
                        String note = answer.toString();
                        int call = AgentTools.callAt(note);
                        try {
                            history.put(new JSONObject().put("role", "assistant").put("content", call < 0 ? note : note.substring(0, call)));
                            history.put(new JSONObject().put("role", "user").put("content", Musing.ASK_AGAIN));
                        } catch (JSONException ignored) {
                        }
                        askedAgain = true;
                        android.util.Log.i("TensorFold", "note in front of the answer: asked again");
                        // In the same bubble and at the same depth: a tool call now is what it would have been before.
                        generate(reply, depth, true);
                        return;
                    }
                    reply.spinner.setVisibility(View.GONE);
                    pacedDone = true;

                    if (loopCut[0]) {
                        String kept = turnHtmlCanvas ? CanvasCore.withoutLoop(answer.toString()) : BridgesCore.trimmed(answer.toString(), loopAsked);
                        answer.setLength(0);
                        answer.append(kept);
                    }
                    String spoken = mayThink ? Thoughts.flow(answer.toString(), true) : answer.toString();
                    boolean followUp = false;
                    final java.util.List<AgentTools.Call> webCalls = new java.util.ArrayList<>();
                    final java.util.List<AgentTools.Call> phoneCalls = new java.util.ArrayList<>();
                    final String webKey = WebSearch.key(this);
                    // The user's own key goes first; the built-in search is for this private chat only.
                    final boolean builtIn = webKey == null && roomSlug == null && BuiltInSearch.on(this);
                    // Built-in searches that are not sent, and the line each gets as its result.
                    final java.util.Map<AgentTools.Call, String> notRun = new java.util.IdentityHashMap<>();
                    if (success[0]) {
                        String fullReply = answer.toString();
                        // The chat keeps the reply as the model wrote it; the screen gets it without the thinking.
                        final String seen = mayThink ? Thoughts.answer(fullReply, true) : fullReply;
                        AgentTools.Parsed parsed = tools && !stopPressed() ? AgentTools.parse(seen) : null;
                        String display = tools ? Musing.orWhole(AgentTools.visible(seen, true)) : seen;
                        // Stop before the first word, or in a tool call before one: there is no answer to show or to remember.
                        final boolean nothing = stopPressed() && sketchWhat == null
                                && (tools ? AgentTools.visible(seen, true) : seen).trim().isEmpty();
                        // What the voice has already begun to read, the thinking included.
                        final String told = mayThink && tools ? AgentTools.visible(spoken, true) : null;
                        if (display.isEmpty() && tools) display = "…";
                        // What was held back while it was written ("The user is ...", a last "f") is shown now. A page
                        // and a drawing write their own words below.
                        if (sketchWhat == null && !turnHtmlCanvas) finishText(reply, display);
                        try {
                            if (depth == 0) chainCalls.clear();
                            if (parsed != null && !parsed.calls.isEmpty()) {
                                // Names only, never what they were called with.
                                StringBuilder names = new StringBuilder();
                                for (AgentTools.Call c : parsed.calls) names.append(names.length() > 0 ? ", " : "").append(c.name);
                                android.util.Log.i("TensorFold", "tool calls at depth " + depth + ": " + names);
                                // The reply goes into the chat as the model wrote it, tool call markup and all (the
                                // chat template writes past tool calls the same way). Its prompt plus this reply is what
                                // the engine has read, and it reuses that next run only if the chat starts with exactly
                                // those tokens; a call rebuilt from its parts did not match (Fold8, 21 Dec 2026).
                                history.put(new JSONObject().put("role", "assistant").put("content", fullReply));
                                StringBuilder lines = new StringBuilder(Musing.strip(parsed.text, true));   // a thought before the call is not shown either
                                StringBuilder said = new StringBuilder(Musing.strip(told == null ? parsed.text : told, true));
                                boolean repeated = false, ranHere = false;
                                if (builtIn) notRun.putAll(BuiltInSearchCore.notRun(parsed.calls, chainCalls));
                                for (AgentTools.Call c : parsed.calls) {
                                    String key = builtIn && c.name.equals("web_search") ? BuiltInSearchCore.key(c)
                                            : c.name + "|" + new java.util.TreeMap<>(c.args);
                                    if (notRun.containsKey(c)) {
                                        repeated = true;
                                        webCalls.add(c);   // not sent: its line goes in order with the other results
                                        continue;
                                    }
                                    if (depth > 0 && chainCalls.contains(key)) {
                                        repeated = true;
                                        continue;
                                    }
                                    chainCalls.add(key);
                                    String leftOut = Accounts.refusal(c.name);
                                    if (leftOut != null) {
                                        ranHere = true;
                                        AgentTools.Result r = AgentTools.Result.refused(leftOut);
                                        history.put(new JSONObject().put("role", "tool").put("content", r.forModel));
                                        lines.append(lines.length() > 0 ? "\n" : "").append(r.shown);
                                        said.append(said.length() > 0 ? " " : "").append(r.shown.replaceFirst("^\\S+\\s", ""));
                                        continue;
                                    }
                                    if (c.name.equals("slack_send")) {
                                        // Never sent here: a card shows the message, Slack gets it only on Send.
                                        ranHere = true;
                                        AgentTools.Call send = c;
                                        String picked = SlackCore.channel(c.args.get("channel"));
                                        String named = BridgesCore.slackTarget(turnPrompt, picked);
                                        if (named != null && !named.equals(picked)) {
                                            java.util.Map<String, String> a = new java.util.HashMap<>(c.args);
                                            a.put("channel", named);
                                            send = new AgentTools.Call("slack_send", a);
                                            android.util.Log.i("TensorFold", "slack_send: the model picked another channel than the one the user named: the user's is used");
                                        }
                                        String which = "Which Slack channel should it go to: "
                                                + String.join(" or ", BridgesCore.slackChoices(turnPrompt)) + "?";
                                        boolean usable = roomSlug == null && SlackConnection.usable(this);
                                        boolean ask = usable && named == null && !BridgesCore.slackChoices(turnPrompt).isEmpty();
                                        AgentTools.Result r = !usable ? AgentTools.Result.refused("Slack needs a private chat and a connection in Settings, with the free day or Premium.")
                                                : ask ? new AgentTools.Result("Not done: the user was asked: " + which, "💬 " + which, false)
                                                : slackSend(rightDays(send));
                                        history.put(new JSONObject().put("role", "tool").put("content", r.forModel));
                                        lines.append(lines.length() > 0 ? "\n" : "").append(r.shown);
                                        if (ask) said.append(said.length() > 0 ? " " : "").append(which);
                                        continue;
                                    }
                                    if (c.name.equals(CallCore.TOOL)) {
                                        // Only ever a card: nothing the model read may phone anyone.
                                        ranHere = true;
                                        String name = c.args.containsKey("name") ? c.args.get("name") : c.args.get("_raw");
                                        // One question at a time: a yes meant for the call must not send the Slack message.
                                        AgentTools.Result r = roomSlug != null || faceToFace != null && faceToFace.isOn()
                                                ? AgentTools.Result.refused("calls are made only from a private chat, with Group mode off")
                                                : turnPhone ? AgentTools.Result.refused("the user has to open LocalFrontier and say \"call\" and the name there")
                                                : slackCard != null && slackCard.isShowing() ? AgentTools.Result.refused("the Slack message on the card comes first; ask again after it")
                                                : calls.propose(name, turnPrompt, lineBefore());
                                        history.put(new JSONObject().put("role", "tool").put("content", r.forModel));
                                        lines.append(lines.length() > 0 ? "\n" : "").append(r.shown);
                                        if (!r.answer) said.append(said.length() > 0 ? " " : "").append(calls.question().isEmpty()
                                                ? r.shown.replaceFirst("^\\S+\\s", "") : calls.question());
                                        followUp |= r.answer;
                                        continue;
                                    }
                                    if (PendantHIDCore.handles(c.name)) {
                                        // Never runs silently: prompt-injected web/mail/Slack text could otherwise drive the phone.
                                        // Always show an on-screen Allow / Stop card before sending any HID command.
                                        ranHere = true;
                                        AgentTools.Result r = roomSlug == null && PendantHIDBridge.get().isConnected() ? pendantConfirm(c)
                                                : AgentTools.Result.refused("Pendant is not connected in this chat.");
                                        history.put(new JSONObject().put("role", "tool").put("content", r.forModel));
                                        lines.append(lines.length() > 0 ? "\n" : "").append(r.shown);
                                        continue;
                                    }
                                    if (turnReadPrivate && c.name.equals("web_search") && (webKey != null || builtIn)) {
                                        ranHere = true;
                                        AgentTools.Result r = AgentTools.Result.refused("no web search runs in the same answer as private mail, files or messages; "
                                                + "the user can ask for the search in the next message");
                                        history.put(new JSONObject().put("role", "tool").put("content", r.forModel));
                                        lines.append(lines.length() > 0 ? "\n" : "").append(r.shown);
                                        continue;
                                    }
                                    // Web search goes over the network: it runs on its own thread, below.
                                    if (((c.name.equals("web_search") || c.name.equals("market_quote")) && (webKey != null || builtIn)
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
                                    String locked = lockedService(c.name);
                                    AgentTools.Result r = locked != null ? AgentTools.Result.refused(GoogleText.premium(locked))
                                            : (c.name.equals("web_search") || c.name.equals("market_quote")) && webKey == null && BuiltInSearch.offered(this)
                                            ? AgentTools.Result.refused(BuiltInSearchCore.unavailable(c.name, BuiltInSearch.chosen(this)))
                                            : runOnce(c);
                                    if (locked != null) askPremium();
                                    history.put(new JSONObject().put("role", "tool").put("content", r.forModel));
                                    lines.append(lines.length() > 0 ? "\n" : "").append(r.shown);
                                    if (!r.answer) said.append(said.length() == 0 ? "" : said.toString().matches("(?s).*[.!?:]\\s*") ? " " : ". ").append(r.shown.replaceFirst("^\\S+\\s", ""));
                                    followUp |= r.answer;
                                }
                                if (notRun.keySet().containsAll(webCalls)) {
                                    // Nothing is left to look up: the lines go in now, without the search thread.
                                    for (AgentTools.Call c : webCalls)
                                        history.put(new JSONObject().put("role", "tool").put("content", notRun.get(c)));
                                    webCalls.clear();
                                }
                                if (repeated && !ranHere && webCalls.isEmpty() && phoneCalls.isEmpty()) {
                                    // The same call again after its result (Qwen4 on the Duo, 20 Dec 2026): a second
                                    // result can fill the context. Ask for the answer instead.
                                    android.util.Log.i("TensorFold", "tool call repeated after its result: told the model to answer");
                                    history.put(new JSONObject().put("role", "user").put("content", AgentTools.ANSWER_NOW));
                                    followUp = true;
                                }
                                followUp &= depth < 2;
                                display = lines.toString();
                                settleText();
                                reply.body.setText(styled(display));
                                spoken = said.toString();
                            } else {
                                if (!nothing) history.put(new JSONObject().put("role", "assistant").put("content", fullReply));
                                else if (depth == 0) truncate(history, turnHistoryMark);   // the question goes too
                                if (tools) {
                                    String written = told != null ? told : parsed == null ? AgentTools.visible(fullReply, true) : parsed.text;
                                    spoken = Musing.strip(written, true);
                                    // Nothing but thoughts, as far as the app can tell: the screen shows the reply as
                                    // written (orWhole), so the voice reads the same instead of saying nothing.
                                    if (spoken.trim().isEmpty() && !written.trim().isEmpty() && !display.equals("…")) spoken = display;
                                }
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
                                        // Refused while a call waits on its card: then no Slack card is there to send.
                                        spoken = r.forModel.startsWith("Not done") ? r.shown : "The message is on a card. Say send, or tap Send.";
                                        settleText();
                                        reply.body.setText(styled(display));
                                    } else if (direct != null) {
                                        // The chat already names the event (the flight Gmail found): the app opens it in
                                        // the calendar now instead of asking the model again (Fold8, 21 Dec 2026: the model
                                        // wrote a web page twice instead of the call). The user saves it in Calendar.
                                        android.util.Log.i("TensorFold", "the request needs add_event, the reply had none and the chat names the event: the app made it");
                                        AgentTools.Result r = runOnce(new AgentTools.Call("add_event", direct));
                                        display = r.shown;
                                        spoken = AgentTools.eventSpoken(r);
                                        settleText();
                                        reply.body.setText(styled(display));
                                    } else if (depth == 0) {
                                        android.util.Log.i("TensorFold", "the request needs a tool and the reply had none: told the model to call it");
                                        history.put(new JSONObject().put("role", "user").put("content", SlackCore.nudge(BridgesCore.serviceNudge(askedTool), SlackConnection.SEARCH)));
                                        followUp = true;
                                        // That reply is not the answer (the model is told it was not shown): it leaves
                                        // the screen and is not read out. It was a web page on the Fold8, 21 Dec 2026.
                                        display = BridgesCore.workingLine(askedTool);
                                        spoken = "";
                                        settleText();
                                        reply.body.setText(styled(display));
                                    } else {
                                        // A calendar request the model would not write as a call: the app opens the
                                        // event from the chat's last answer that names a day and a time.
                                        java.util.Map<String, String> args = "add_event".equals(askedTool) ? chatEventArgs() : null;
                                        String line;
                                        if (args != null) {
                                            android.util.Log.i("TensorFold", "the request needs add_event and the model wrote none twice: the app made the event from the chat");
                                            AgentTools.Result r = runOnce(new AgentTools.Call("add_event", args));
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
                                        reply.body.setText(styled(display));
                                    }
                                } else if (parsed != null && depth < 2 && !AgentTools.anyAction(chainCalls)
                                        && AgentTools.claimsAction(turnPrompt, parsed.text, appRanTool || !chainCalls.isEmpty())) {
                                    // Said it did something, ran nothing: ask once more, out of the user's sight.
                                    history.put(new JSONObject().put("role", "user").put("content", AgentTools.NUDGE));
                                    display = BridgesCore.plainReply(parsed.text) + "\n⚠️ Not done yet: no tool ran. Asking the model to make the call…";
                                    settleText();
                                    reply.body.setText(styled(display));
                                    followUp = true;
                                } else if (parsed != null && depth < 2 && !appRanTool && chainCalls.isEmpty() && AgentTools.claimsLookup(parsed.text)
                                        && (GmailTools.usable(this) || CalendarTools.usable(this) || DriveTools.usable(this)
                                            || roomSlug == null && SlackConnection.SEARCH && SlackConnection.usable(this))) {
                                    // It said what a search gave, and no search ran since the user's message.
                                    android.util.Log.i("TensorFold", "reply claimed a search result with no tool call: told the model to search");
                                    history.put(new JSONObject().put("role", "user").put("content", SlackCore.nudge(AgentTools.LOOKUP_NUDGE, SlackConnection.SEARCH)));
                                    display = BridgesCore.plainReply(parsed.text) + "\n⚠️ No search ran for that answer. Searching now…";
                                    settleText();
                                    reply.body.setText(styled(display));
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
                            if (page && turnForcedPen) display += " This phone can't make pictures, so I used the pen.";
                            settleText();
                            reply.body.setText(styled(display));
                            turnDrew = page ? turnPicture : null;
                            addPictureButton(reply, turnDrew);
                            sketchWhat = null;
                        } else if (nothing) {
                            showStopped(reply);
                            display = STOPPED;
                        } else if (!followUp && wordsTurn(tools) && SpeechText.hasCode(display)) {
                            String words = BridgesCore.plainReply(SpeechText.withoutCode(display)).trim();
                            android.util.Log.i("TensorFold", "reply had markup in a chat answer: shown as words (" + BridgesCore.markupShape(display) + ")");
                            display = words.isEmpty() ? BridgesCore.PAGE_NOTE : words;
                            settleText();
                            reply.body.setText(styled(display));
                        } else if (canvasMode && !sketchCanvas && !turnService && !turnTalk) {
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
                            } else if (lastCanvasHtml == null && CanvasCore.unfenced(fullReply).contains("```")) {
                                canvasEmptyHint.setText("This reply has no HTML page, so there is nothing to run "
                                        + "here. Canvas runs HTML and JavaScript, not Python: ask for it as an HTML page.");
                            }
                            // The words on screen; the saved chat keeps the whole reply, code included.
                            if (page || CanvasCore.pageShown(display, CanvasCore.UNFINISHED) != null) {
                                settleText();
                                showPageReply(reply, display, page);
                            } else if (!CanvasCore.unfenced(display).equals(display.trim())) {
                                display = CanvasCore.unfenced(display);
                                settleText();
                                reply.body.setText(styled(display));
                            } else if (turnHtmlCanvas && !followUp) {
                                // Stopped while the start of a page was held back: the reply as it is.
                                settleText();
                                reply.body.setText(styled(display));
                            }
                        } else if (!followUp && (!canvasMode || turnService || turnTalk)) {
                            // Canvas off and a web page came back that nobody asked for: plain words instead of code.
                            String plain = BridgesCore.chatReply(display, turnPrompt, false);
                            if (!plain.equals(display)) {
                                android.util.Log.i("TensorFold", "reply was a web page with Canvas off: shown as words");
                                display = plain;
                                settleText();
                                reply.body.setText(styled(display));
                            }
                        }
                        if (loopCut[0] && !turnHtmlCanvas && turnDrawRaw == null && !nothing && !followUp
                                && webCalls.isEmpty() && phoneCalls.isEmpty()) {
                            display += "\n\n" + BridgesCore.REPEAT_NOTE;
                            finishText(reply, display);
                        }
                        try {
                            JSONObject saved = new JSONObject().put("role", "assistant").put("text", display).put("model", reply.model);
                            if (page || turnHtmlCanvas) saved.put("page", page);
                            // What was drawn, so "add whiskers" still changes it after the app restarts.
                            if (lastSketch != null) saved.put("sketch", lastSketch);
                            // For its button "Make a picture"; "sketch" also stands on the remarks after a drawing.
                            if (turnDrew != null) saved.put("drew", turnDrew);
                            turnDrew = null;
                            // The model's own strokes, kept in the chat file on the phone, to see why a drawing failed.
                            if (turnDrawRaw != null)
                                saved.put("raw", turnDrawRaw.length() > 6000 ? turnDrawRaw.substring(0, 6000) : turnDrawRaw);
                            turnDrawRaw = null;
                            bubbles.put(saved);
                            turnSaved = saved;
                        } catch (JSONException ignored) {
                        }
                        failedTurns = 0;
                    } else if (epoch == turn) {
                        if (!stopPressed()) failedTurns++;   // Stop during the GPU check says nothing about the chat's length
                        if (failedTurns >= 2) {
                            // Twice in a row: most likely the chat no longer fits, so the model starts fresh.
                            history = new JSONArray();
                            keptFrom = 0;
                            failedTurns = 0;
                            settleText();
                            reply.body.append("\n\nThis chat may be too long for the model. It starts fresh from your "
                                    + "next message: the messages above stay here but are no longer in its memory.");
                        } else if (depth == 0) {
                            // Undo only this question; earlier turns (and tools that already ran) stay in memory.
                            truncate(history, turnHistoryMark);
                            truncate(bubbles, turnBubbleMark);
                            // The question leaves the screen too (it is back in the input), so what is shown matches
                            // what is saved; the error reply stays until the next message.
                            if (messages.getChildCount() > turnViewMark + 1) messages.removeViewAt(turnViewMark);
                            if (input.getText().length() == 0 && turnPrompt != null) input.setText(turnPrompt);
                        }
                    }

                    if (!phoneCalls.isEmpty() && webCalls.isEmpty() && epoch == turn) {
                        runPhoneSteps(reply, depth, turn, phoneCalls);
                        return;
                    }
                    if (!webCalls.isEmpty() && epoch == turn) {
                        // busy stays on while the search runs; the answer to it is the next turn. Phone steps from the
                        // same reply come after the search.
                        boolean slack = webCalls.stream().anyMatch(c -> SlackCore.handles(c.name));
                        boolean gmailOnly = true, mailOnly = true, calendarOnly = true, driveOnly = true;
                        for (AgentTools.Call c : webCalls) {
                            turnReadPrivate |= readsPrivate(c.name);
                            gmailOnly &= GmailCore.handles(c.name);
                            mailOnly &= (GmailCore.handles(c.name) || OutlookCore.handles(c.name));
                            calendarOnly &= CalendarCore.handles(c.name);
                            driveOnly &= DriveCore.handles(c.name);
                        }
                        setStatus(slack ? "Reading Slack…" : gmailOnly ? "Reading Gmail…" : mailOnly ? "Reading mail & calendar…"
                                : calendarOnly ? "Reading Google Calendar…" : driveOnly ? "Reading Google Drive…" : "Searching the web…", MAGENTA, true);
                        new Thread(() -> {
                            java.util.List<AgentTools.Result> found = new java.util.ArrayList<>();
                            for (AgentTools.Call c : webCalls) {
                                if (stopPressed()) break;
                                found.add(notRun.containsKey(c) ? new AgentTools.Result(notRun.get(c), "", true)
                                        : SlackCore.handles(c.name) ? SlackConnection.run(this,c)
                                        : GmailCore.handles(c.name) ? GmailTools.run(this, c)
                                        : CalendarCore.handles(c.name) ? CalendarTools.run(this, c)
                                        : DriveCore.handles(c.name) ? DriveTools.run(this, c)
                                        : OutlookCore.handles(c.name) ? OutlookTools.run(this, c)
                                        : c.name.equals("where_am_i")
                                        ? new AgentTools.Result(EnvironmentReader.read(this, webKey != null), "📍 Sensors read", true)
                                        : c.name.equals("market_quote") ? MarketQuote.run(c)
                                        : webKey != null ? WebSearch.run(webKey, c) : BuiltInSearch.run(this, c));
                            }
                            onUi(() -> {
                                boolean slackOff = slack && (destroyed || epoch != turn || roomSlug != null
                                        || !SlackConnection.usable(this) || !getPreferences(0).getBoolean(AgentTools.PREF, true));
                                boolean stopped = stopPressed();
                                if (slackOff || epoch == turn && stopped) {
                                    // Stop was tapped while it looked: the result is dropped and nothing more is written.
                                    if (slack) SlackConnection.clearSearch();
                                    if (destroyed || epoch != turn) return;
                                    // Each call still gets its tool message, so the chat keeps call and result together.
                                    for (int i = 0; i < webCalls.size() + phoneCalls.size(); i++) {
                                        try {
                                            history.put(new JSONObject().put("role", "tool").put("content", stopped
                                                    ? "Not done: the user pressed Stop." : "Not done: Slack is unavailable in this chat."));
                                        } catch (JSONException ignored) {
                                        }
                                    }
                                    settleText();
                                    lookupStopped(reply);
                                    if (!stopped) setStatus("Slack request cancelled", MAGENTA, false);
                                    return;
                                }
                                StringBuilder lines = new StringBuilder();
                                for (AgentTools.Result r : found) {
                                    if (r.kept != null) notSaved.put(r.forModel, r.kept);
                                    if (r.premium) askPremium();
                                    try {
                                        history.put(new JSONObject().put("role", "tool").put("content", r.forModel));
                                    } catch (JSONException ignored) {
                                    }
                                    if (r.shown.isEmpty()) continue;   // a search that was not sent
                                    if (lines.length() > 0 || reply.body.length() > 0) lines.append('\n');
                                    lines.append(r.shown);
                                }
                                settleText();
                                reply.body.append(styled(lines.toString()));
                                // The saved chat shows the search lines too.
                                JSONObject last = turnSaved;
                                if (last != null && "assistant".equals(last.optString("role"))) {
                                    try {
                                        last.put("text", reply.body.getText().toString());
                                    } catch (JSONException ignored) {
                                    }
                                }
                                if (epoch == turn && !phoneCalls.isEmpty()) {
                                    runPhoneSteps(reply, depth, turn, phoneCalls);
                                    return;
                                }
                                // busy stays on from step to step, so that the engine is kept for this turn.
                                if (epoch == turn) {
                                    generate(addAssistantBubble(), depth + 1, true);
                                } else {
                                    busy = false;
                                    saveChat();
                                    updateActionButton();
                                    updateVoiceButton(voice.active());
                                    updateNewChatButton();
                                }
                            });
                        }, "web-search").start();
                        return;
                    }
                    if (followUp && epoch == turn) {
                        generate(addAssistantBubble(), depth + 1, true);
                        return;
                    }
                    busy = false;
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
     * Whether a reply that opens with a note is asked for again: once for a question, never for a page or a
     * drawing, nor when the question is about a user (its answer may open the same way). Only Qwen4 writes such notes;
     * what other models think is read out (Thoughts).
     */
    private boolean mayAskAgain(java.util.List<String> asked) {
        return !askedAgain && !turnHtmlCanvas && sketchWhat == null && ModelSpec.current(this).isQwen4() && !Musing.aboutUsers(asked);
    }

    /** Nothing but a note so far, no tool call begun, and room to ask again. */
    private boolean opensWithNote(String text, boolean finished, int room) {
        if (room < 0 || sketchWhat != null || ChatContext.tokens(text) > room) return false;
        String words = AgentTools.visible(text, finished);
        return words.length() == text.trim().length() && Musing.noteOpening(words, finished) != null;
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
            reply.body.append(styled((reply.body.length() > 0 ? "\n" : "") + "⏹ Phone control stopped: " + why));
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
                reply.body.append(styled(lines.toString()));
                if (epoch == turn && !stoppedByUser && !PhoneControl.stopped()) {
                    JSONObject saved = turnSaved;
                    if (saved != null && "assistant".equals(saved.optString("role"))) {
                        try {
                            saved.put("text", reply.body.getText().toString());
                        } catch (JSONException ignored) {
                        }
                    }
                    generate(addAssistantBubble(), depth + 1, true);
                    return;
                }
                settleText();
                if (PhoneControl.stopped()) reply.body.append(styled("\n⏹ Phone control stopped"));
                finishPhoneTurn(reply, turn);
            });
        }, "phone-control").start();
    }

    /** The chat's Stop, or in the control edition the one over another app (tapped, or "stop" said). */
    private boolean stopPressed() { return stoppedByUser || PhoneControl.stopped(); }

    /** Stop during a look-up (web, mail, calendar, sensors...): the turn ends here, with no answer written. */
    private void lookupStopped(AssistantBubble reply) {
        reply.spinner.setVisibility(View.GONE);
        reply.body.append((reply.body.length() > 0 ? "\n" : "") + "⏹ Stopped");
        JSONObject saved = turnSaved;
        if (saved != null && "assistant".equals(saved.optString("role"))) {
            try {
                saved.put("text", reply.body.getText().toString());
            } catch (JSONException ignored) {
            }
        }
        busy = false;
        saveChat();
        getPreferences(0).edit().putBoolean("turn_active", false).apply();
        setStatus("Stopped", DOT_READY, false);
        updateFriendlyStats();
        updateActionButton();
        updateVoiceButton(voice.active());
        updateNewChatButton();
        stageGenerating = false;
        voice.generationFinished("", false);
        updateStage();
        PhoneControl.finishTurn("");
    }

    private void finishPhoneTurn(AssistantBubble reply, int turn) {
        // The saved chat shows the step lines too.
        JSONObject saved = turnSaved;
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
        stageGenerating = false;
        voice.generationFinished("", false);
        updateStage();
        PhoneControl.finishTurn("");
    }

    /** The saved chats, newest first: tap one to open it, hold one to delete it. */
    private void showChats() {
        if (busy) return;
        final java.util.List<ChatStore.Summary> chats = ChatStore.list(getFilesDir());
        if (chats.isEmpty() && !BuildConfig.DEBUG) {
            Toast.makeText(this, "No saved chats yet. Each chat is kept here when you start a new one.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        java.text.DateFormat when = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
        String[] rows = new String[chats.size()];
        for (int i = 0; i < rows.length; i++) {
            ChatStore.Summary c = chats.get(i);
            rows[i] = (c.id.equals(chatId) ? "● " : "") + c.title + "\n" + when.format(new java.util.Date(c.updated));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Chats")
                .setItems(rows, (d, which) -> openChat(chats.get(which).id))
                .setNegativeButton("Close", null);
        if (BuildConfig.DEBUG && DocumentEngine.available()) builder.setNeutralButton("Documents", (d, w) -> {
            if (busy) return;
            voice.stop();
            documents.show();
        });
        if (BuildConfig.DEBUG) builder.setPositiveButton("Dreamworld", (d, w) -> openDreamworld("com.thinkoff.tensorfold.BookActivity"));
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> dialog.getListView().setOnItemLongClickListener((parent, view, pos, id) -> {
            ChatStore.Summary c = chats.get(pos);
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Delete this chat?")
                    .setMessage(c.title + "\n\nIt is removed from this phone and cannot be brought back.")
                    .setPositiveButton("Delete", (d2, w) -> {
                        // The microphone may have started a turn in this chat meanwhile: its end would save the chat again.
                        if (busy && c.id.equals(chatId)) {
                            Toast.makeText(this, "Wait for the current answer to finish first.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        ChatStore.delete(getFilesDir(), c.id);
                        if (c.id.equals(chatId)) clearChat();
                        dialog.dismiss();
                        Toast.makeText(this, "Chat deleted", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return true;
        }));
        dialog.show();
    }

    private void openChat(String id) {
        if (busy) return;
        if (id.equals(chatId)) { backToChat(); return; }   // from a room; does nothing when the chat is already shown
        JSONObject saved = ChatStore.load(getFilesDir(), id);
        if (saved == null) {
            Toast.makeText(this, "That chat could not be read", Toast.LENGTH_SHORT).show();
            return;
        }
        clearChat();
        chatId = id;
        ChatStore.setCurrent(getFilesDir(), id);
        drawChat(saved);
        updateNewChatButton();
        scrollToBottom(false);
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
        d.setTag("line");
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

    /** A command the user gave the board in plain words. The result is in the status line: a new bubble would scroll the chat. */
    private void pendantDirect(AgentTools.Call c) {
        String action = c.args.get("action");
        setStatus("Sending to the board…", MAGENTA, true);
        new Thread(() -> {
            AgentTools.Result r = PendantHIDBridge.get().run(c);
            boolean ok = !r.failed();
            android.util.Log.i("TensorFold", "pendant direct: " + action + (ok ? " ok" : " failed"));
            onUi(() -> {
                setStatus(ok ? r.shown : "The board did not do it", ok ? DOT_READY : DOT_ERROR, false);
                if (!ok) Toast.makeText(this, r.shown, Toast.LENGTH_LONG).show();
                if (voice.active()) voice.listenAgain();   // a spoken conversation listens on
            });
        }, "pendant-direct").start();
    }

    /** phone_control: shows an on-screen Allow / Stop card before any HID input is sent to the pendant. */
    private AgentTools.Result pendantConfirm(AgentTools.Call c) {
        PendantHIDCore.Command cmd = PendantHIDCore.wireCommand(c.name, c.args);
        if (!cmd.isOk()) return AgentTools.Result.refused(cmd.error);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Allow pendant action?")
                .setMessage(cmd.summary + "\n\nCommand: " + cmd.wire)
                .setPositiveButton("Allow", (d, w) -> {
                    AlertDialog running = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                            .setTitle("Pendant moving…")
                            .setMessage(cmd.summary)
                            .setCancelable(false)
                            .setNegativeButton("Stop", (rd, rw) -> new Thread(() ->
                                    PendantHIDBridge.get().send("reset", 2000)).start())
                            .show();
                    new Thread(() -> {
                        AgentTools.Result res = PendantHIDBridge.get().run(c);
                        runOnUiThread(() -> {
                            try { running.dismiss(); } catch (Exception ignored) {}
                            Toast.makeText(this, res.shown, Toast.LENGTH_SHORT).show();
                        });
                    }).start();
                })
                .setNegativeButton("Stop", (d, w) -> Toast.makeText(this, "Pendant action cancelled.", Toast.LENGTH_SHORT).show())
                .show();
        return new AgentTools.Result("Asked the user to confirm pendant action: " + cmd.summary + ".",
                "🖱 " + cmd.summary + " (waiting for Allow)", false);
    }

    /** The model's Slack message with the weekdays that belong to its dates. */
    private AgentTools.Call rightDays(AgentTools.Call c) {
        String text = c.args.get("text"), right = SlackCore.rightWeekdays(text, turnPrompt, java.time.LocalDate.now());
        if (java.util.Objects.equals(text, right)) return c;
        android.util.Log.i("TensorFold", "slack_send: a weekday did not belong to its date and was put right");
        java.util.Map<String, String> a = new java.util.HashMap<>(c.args);
        a.put("text", right);
        return new AgentTools.Call(c.name, a);
    }

    /** slack_send: shows the message on a card. Nothing goes to Slack until the user taps Send there. */
    private AgentTools.Result slackSend(AgentTools.Call c) {
        String channel = SlackCore.channel(c.args.get("channel"));
        if (channel == null) return AgentTools.Result.refused("Give the Slack channel name, e.g. #team.");
        String text = SlackCore.sendText(c.args.get("text"));
        if (calls.asking()) return AgentTools.Result.refused("the call on the card comes first; ask again after it");
        if (text == null) return AgentTools.Result.refused("Give the text to send.");
        boolean waits = !slackNext.isEmpty() || slackCard != null && slackCard.isShowing();
        if (waits) slackNext.add(new String[] {channel, text});
        else showSlackCard(channel, text);
        return new AgentTools.Result("NOT sent yet: the message to " + channel + (waits ? " waits behind the card before it" : " is on a card")
                + "; it goes to Slack only if the user taps Send. Do not say it was sent.", "💬 Slack message to " + channel
                + (waits ? ": its card comes next" : ": tap Send to post it"), false);
    }

    /** One card at a time: the next message comes up when this card closes. */
    private void showSlackCard(String channel, String text) {
        slackCard = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Send to " + channel + " in Slack?")
                .setMessage(text)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Send", (d, w) -> new Thread(() -> {
                    String why = SlackConnection.send(getApplicationContext(), channel, text);
                    onUi(() -> {
                        if (destroyed) return;
                        android.widget.Toast.makeText(this, why == null ? "Sent to " + channel + " in Slack" : why, android.widget.Toast.LENGTH_LONG).show();
                    });
                }, "slack-send").start())
                .setOnDismissListener(d -> {
                    String[] next = destroyed ? null : slackNext.poll();
                    if (next != null) showSlackCard(next[0], next[1]);
                })
                .show();
    }

    /** The tool calls already run since the user's last message (name and arguments). */
    private final java.util.List<String> chainCalls = new java.util.ArrayList<>();
    /** The service tool this request needs ("add_event", "slack_send"...), named to the model before its reply. */
    private String askedTool;
    /** This question's reply opened with a note and the model was asked again (Musing.ASK_AGAIN): once for a question. */
    private boolean askedAgain;
    /** The next request is the same page again, after a plan in words. */
    private boolean pageAgain;
    /** The app itself ran this turn's Gmail search: the reply that reports it is not a claim without a call. */
    private boolean appRanTool;
    /** The line after the user's message that names the tool and today's date (sent, never saved or shown). */
    private String turnHint = "";
    /** The Slack card on screen, so a spoken "send it" or "cancel" answers it. */
    private AlertDialog slackCard;
    /** Slack messages {channel, text} whose card comes up when the one on screen closes. */
    private final java.util.ArrayDeque<String[]> slackNext = new java.util.ArrayDeque<>();

    /**
     * A spoken answer while the Slack card is up: yes sends, no cancels, a word or two the app does not understand
     * keeps the card and asks again ("add it" was heard as "edit" on the Duo, 20 Dec 2026). A longer line is a new
     * request: the card goes and the line is sent. Logs the answer's shape only, never its words.
     */
    private boolean heardOnCard(String heard) {
        BridgesCore.Answer a = BridgesCore.reading(heard, "Send");
        android.util.Log.i("TensorFold", "voice on the Slack card: " + a + " (" + BridgesCore.shape(heard) + ")");
        String next = slackNext.isEmpty() ? "" : " Next, the message to " + slackNext.peek()[0] + ". Say send, or cancel.";
        if (a == BridgesCore.Answer.YES) {
            slackCard.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            voice.say("Sending." + next);
            return true;
        }
        if (a == BridgesCore.Answer.NO) {
            slackCard.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            voice.say("Cancelled." + next);
            return true;
        }
        if (heard.trim().split("\\s+").length <= 2) {
            android.util.Log.i("TensorFold", "card kept, the answer was not understood");
            voice.say("Say yes, or cancel.");
            return true;
        }
        slackNext.clear();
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

    /** Runs a tool; an event this chat has already added is not added a second time. */
    private AgentTools.Result runOnce(AgentTools.Call c) {
        java.util.List<String> shown = new java.util.ArrayList<>();
        for (int i = 0; i < bubbles.length(); i++) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b != null && !"user".equals(b.optString("role"))) shown.add(b.optString("text"));
        }
        if (c.name.equals("send_message") && turnPrompt != null) {
            // Never a text the model made up, and never a message where a call was asked for (RedMagic, 24 Dec 2026).
            if (CallCore.asked(turnPrompt) != null) return AgentTools.Result.refused("the user asked for a phone call, not a message");
            if (MessageCore.bareTo(turnPrompt) != null || MessageCore.bareEmail(turnPrompt) != null)
                return AgentTools.Result.refused("the user has not said what to write; ask that first");
            if (MessageCore.asksEmail(turnPrompt)) return AgentTools.email(this, c);
        }
        AgentTools.Result before = AgentTools.addedBefore(c, turnPrompt, shown);
        return before != null ? before : AgentTools.run(this, c);
    }

    /** The newest answer in this chat that names a day and a time, as add_event's arguments; null also when the request
     *  is about another event ("add dentist on Friday at 10"). */
    private java.util.Map<String, String> chatEventArgs() {
        java.util.List<String> answers = new java.util.ArrayList<>();
        for (int i = history.length() - 1; i >= 0; i--) {
            JSONObject m = history.optJSONObject(i);
            if (m != null && "assistant".equals(m.optString("role"))) answers.add(BridgesCore.plainReply(m.optString("content")));
        }
        return BridgesCore.chatEvent(turnPrompt, answers, new java.util.Date(), java.util.TimeZone.getDefault());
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

    /** How long the bridges are free, on top of a connect sheet; empty with Premium. */
    private String dayNote() {
        String line = BridgeAccess.line(this);
        return line.isEmpty() ? "" : line + "\n\n";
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
                : "\n\nPhone tools are off, so the model cannot use Google. Switch them on in Settings > Phone tools.";
        String what = "The model can search your mail, look up your calendar events and find your documents when you ask. "
                + "Access is read-only: it can never send, change or delete anything. Your data goes from Google to this "
                + "phone only; nothing goes to ThinkOff.";
        java.util.function.Consumer<String> done = err -> {
            if (err == null) BridgeAccess.connected(this);
            setGoogleBadges();
            String now = "";
            for (int i = 0; i < 3 && now.isEmpty(); i++) if (googleConnected(i)) now = googleEmail(i);
            Toast.makeText(this, err != null ? err : "Google connected" + (now.isEmpty() ? "" : ": " + now), Toast.LENGTH_LONG).show();
        };
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert);
        if (on.isEmpty()) {
            b.setTitle("Google (read-only)")
                    .setMessage(dayNote() + what + "\n\nConnect asks Google once for Gmail, Calendar and Drive. Google's page lets you untick any you don't want." + tools)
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
        String head = dayNote() + (on ? "Connected" + (email.isEmpty() ? "" : " as " + email) + ".\n\n"
                : all && !email.isEmpty() ? "Connect adds " + title + " to the Google account " + email + ".\n\n" : "");
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(on ? title + " is on" : title + " (read-only)")
                .setMessage(head + GOOGLE_WHAT[which] + (on && all ? "\n\n" + GOOGLE_ALL : "")
                        + (getPreferences(0).getBoolean(AgentTools.PREF, true) ? "" : "\n\nPhone tools are off, so the model cannot use " + title + ". Switch them on in Settings > Phone tools."));
        if (on) {
            b.setPositiveButton("Close", null).setNegativeButton(all ? "Disconnect all" : "Disconnect", (d, w) -> disconnect.run());
        } else {
            java.util.List<String> missing = new java.util.ArrayList<>();
            for (int i = 0; i < 3; i++) if (!googleConnected(i)) missing.add(GOOGLE_TITLES[i]);
            java.util.function.Consumer<String> one = err -> {
                if (err == null) {
                    BridgeAccess.connected(this);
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
                        + (getPreferences(0).getBoolean(AgentTools.PREF, true) ? "" : "\n\nPhone tools are off, so the model cannot use " + title + ". Switch them on in Settings > Phone tools."));
                b.setPositiveButton("Connect all", (d, w) -> Gmail.connectAll(this, err -> {
                    if (err == null) BridgeAccess.connected(this);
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

    private static final int PENDANT_BT_REQUEST = 9042, PENDANT_CAMERA_BT_REQUEST = 9043;
    private static final String PENDANT_ON = "pendant_on";
    private String pendantSaid;

    /** The board was connected before: the app connects to it again by itself, quietly. */
    private void pendantReconnect() {
        if (!PendantHIDBridge.OFFERED || !getPreferences(0).getBoolean(PENDANT_ON, false)) return;
        if (android.os.Build.VERSION.SDK_INT >= 31 && (checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                != android.content.pm.PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN)
                != android.content.pm.PackageManager.PERMISSION_GRANTED)) return;
        PendantHIDBridge.get().connectPaired(this);
    }

    private String hardwareBadge() {
        return HardwareCore.badge(PhoneControl.EDITION && PhoneControl.ready(this), PendantHIDBridge.OFFERED, PendantHIDBridge.get().isConnected(),
                ServerMode.on(this) && ServerMode.problem(this) == null);
    }

    /** Brings the open Settings' Hardware rows and badges up to date; null while Settings is closed. */
    private Runnable refreshHardware;

    private void hardwareChanged() {
        if (refreshHardware != null) refreshHardware.run();
    }

    private void setRowSubtitle(LinearLayout row, String text) {
        android.view.View words = row == null ? null : row.getChildAt(0);
        if (words instanceof LinearLayout && ((LinearLayout) words).getChildAt(1) instanceof TextView) ((TextView) ((LinearLayout) words).getChildAt(1)).setText(text);
    }

    /** Settings > Hardware: Remote (control edition), Pendant or board, Projector or TV, Computers and other phones. The rows stay; only their texts change. */
    private void fillHardware(LinearLayout card, LinearLayout hardwareRow, android.app.Dialog settingsDialog, SettingsPages pages) {
        if (PhoneControl.EDITION) {
            // First, as on the iPhone: Settings > Hardware > Remote (27 Dec 2026).
            phoneRow = addSettingsActionRow(card, HardwareCore.ROW_REMOTE, PhoneControl.setupStatusSubtitle(this),
                    PhoneControl.setupStatusBadge(this), Color.WHITE, true);
            phoneRow.setOnClickListener(v -> PhoneControl.showSetup(this));
        }
        LinearLayout pendantRow = null;
        if (PendantHIDBridge.OFFERED) {
            pendantRow = addSettingsActionRow(card, HardwareCore.ROW_PENDANT, HardwareCore.pendantSubtitle(null), "Off", Color.WHITE, true);
            pendantRow.setOnClickListener(v -> showPendantRemote());
            addSettingsActionRow(card, HardwareCore.ROW_PENDANT_CAMERA, HardwareCore.PENDANT_CAMERA_HOW, null, Color.WHITE, true)
                    .setOnClickListener(v -> showPendantCamera());
        }
        addSettingsActionRow(card, HardwareCore.ROW_PROJECTOR, HardwareCore.PROJECTOR_HOW, null, Color.WHITE, true)
                .setOnClickListener(v -> showProjector(settingsDialog));
        LinearLayout computersRow = addSettingsActionRow(card, HardwareCore.ROW_COMPUTERS, HardwareCore.computersSubtitle(false, false, 0), "Off", Color.WHITE, true);
        computersRow.setOnClickListener(v -> pages.open(HardwareCore.ROW_COMPUTERS));
        if ("line".equals(card.getChildAt(0).getTag())) card.removeViewAt(0);
        final LinearLayout pendant = pendantRow;
        refreshHardware = () -> {
            setRowBadge(hardwareRow, hardwareBadge());
            refreshPhoneControlRow();
            if (pendant != null) {
                setRowSubtitle(pendant, HardwareCore.pendantSubtitle(PendantHIDBridge.get().stateLabel()));
                setRowBadge(pendant, PendantHIDBridge.get().isConnected() ? "On" : "Off");
            }
            boolean on = ServerMode.on(this), failed = ServerMode.problem(this) != null;
            setRowSubtitle(computersRow, HardwareCore.computersSubtitle(on, failed, ConnectGrants.packages(this).size()));
            setRowBadge(computersRow, on && !failed ? "On" : "Off");
        };
        refreshHardware.run();
    }

    /** Settings as a short list of groups with a page each. The pages are only shown and hidden: what was typed or switched stays until Save. */
    private final class SettingsPages {
        static final String MENU = "Settings";
        private final LinearLayout fields;
        private final TextView title, left;
        private final java.util.Map<String, LinearLayout> all = new java.util.HashMap<>();
        private final java.util.ArrayDeque<String> way = new java.util.ArrayDeque<>();
        private String now = MENU;
        private int menuAt;
        private ScrollView scroll;

        SettingsPages(LinearLayout fields, TextView title, TextView left) {
            this.fields = fields;
            this.title = title;
            this.left = left;
        }

        void add(String name, View... parts) {
            LinearLayout page = new LinearLayout(ChatActivity.this);
            page.setOrientation(LinearLayout.VERTICAL);
            page.setVisibility(View.GONE);
            for (View part : parts) {
                if (part instanceof LinearLayout) noFirstLine((LinearLayout) part);
                page.addView(part);
            }
            all.put(name, page);
            fields.addView(page);
        }

        /** A card whose first row brought its dividing line along: without it. */
        static void noFirstLine(LinearLayout card) {
            if (card.getChildCount() > 0 && "line".equals(card.getChildAt(0).getTag())) card.removeViewAt(0);
        }

        LinearLayout row(LinearLayout menu, String name, String subtitle, String badge) {
            LinearLayout row = addSettingsActionRow(menu, name, subtitle, badge, Color.WHITE, menu.getChildCount() > 0);
            row.setOnClickListener(v -> open(name));
            return row;
        }

        void start(ScrollView scroll) {
            this.scroll = scroll;
            show(MENU);
        }

        void open(String name) {
            if (name.equals(now) || !all.containsKey(name)) return;
            if (now.equals(MENU)) menuAt = scroll.getScrollY();
            way.push(now);
            show(name);
        }

        void openWith(View field) {
            for (java.util.Map.Entry<String, LinearLayout> e : all.entrySet()) {
                for (android.view.ViewParent p = field.getParent(); p != null; p = p.getParent()) if (p == e.getValue()) open(e.getKey());
            }
        }

        boolean back() {
            if (way.isEmpty()) return false;
            show(way.pop());
            return true;
        }

        private void show(String name) {
            View focus = fields.findFocus();
            if (focus != null) {
                focus.clearFocus();
                ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(), 0);
            }
            now = name;
            for (java.util.Map.Entry<String, LinearLayout> e : all.entrySet()) e.getValue().setVisibility(e.getKey().equals(name) ? View.VISIBLE : View.GONE);
            title.setText(name);
            left.setText(name.equals(MENU) ? "Cancel" : "‹ Back");
            int y = name.equals(MENU) ? menuAt : 0;
            scroll.post(() -> scroll.scrollTo(0, y));
        }
    }

    /** Hardware > Projector or TV: how to put a Canvas page on a big screen (no permissions needed, Play-safe). */
    private void showProjector(android.app.Dialog settingsDialog) {
        boolean inRoom = roomSlug != null;
        HardwareCore.ActionState state = HardwareCore.projectorActionState(inRoom, busy);
        AlertDialog dlg = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(HardwareCore.ROW_PROJECTOR)
                .setMessage(HardwareCore.projectorMessage(inRoom, busy))
                .setPositiveButton(HardwareCore.PROJECTOR_ACTION, (d, w) -> HardwareCore.runProjectorAction(
                        roomSlug != null, busy, new HardwareCore.ProjectorHost() {
                            @Override public void closeSettings() {
                                if (settingsDialog != null) settingsDialog.dismiss();
                            }
                            @Override public void ensureCanvasOn() {
                                if (!canvasMode) toggleCanvasMode();
                            }
                            @Override public String getDraft() {
                                return input == null ? "" : input.getText().toString();
                            }
                            @Override public void setDraft(String text) {
                                if (input == null) return;
                                input.setText(text);
                                input.setSelection(text.length());
                            }
                            @Override public void submitPrompt() {
                                if (input != null) submit();
                            }
                        }))
                .setNegativeButton("Close", null)
                .show();
        android.widget.Button pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        if (pos != null && !state.enabled) {
            pos.setEnabled(false);
            pos.setAlpha(0.45f);
        }
    }

    /** False when Android asks the user first; granted: onRequestPermissionsResult opens the same page again. */
    private boolean bluetoothAllowed(int request) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            if (checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] {
                        android.Manifest.permission.BLUETOOTH_CONNECT,
                        android.Manifest.permission.BLUETOOTH_SCAN
                }, request);
                return false;
            }
        }
        return true;
    }

    /** The pendant's live pictures; the camera starts when the user taps Start there. */
    private void showPendantCamera() {
        if (bluetoothAllowed(PENDANT_CAMERA_BT_REQUEST)) PendantCameraView.open(this);
    }

    /** Debug builds only: "--ez pendant_cam_demo true" opens the pendant's camera with moving test pictures. */
    private boolean pendantCameraDemo(android.content.Intent intent) {
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return false;
        if (!PendantHIDBridge.OFFERED || intent == null || !intent.getBooleanExtra("pendant_cam_demo", false)) return false;
        PendantCameraView.openDemo(this);
        return true;
    }

    /** The ESP32 board that is this phone's Bluetooth mouse and keyboard. */
    private void showPendantRemote() {
        if (!bluetoothAllowed(PENDANT_BT_REQUEST)) return;
        PendantHIDBridge bridge = PendantHIDBridge.get();
        boolean connected = bridge.isConnected();
        StringBuilder msg = new StringBuilder();
        msg.append("Status: ").append(bridge.stateLabel());
        if (!bridge.lastStatus().isEmpty()) msg.append("\nTelemetry: ").append(bridge.lastStatus());
        if (bridge.lastError() != null) msg.append("\nError: ").append(bridge.lastError());
        msg.append("\n\nFirst time: plug the board in and tap Connect within 3 minutes. The app finds the board and pairs with it. It works without internet.\n\nThen type or say “click”, “move right”, “go home” or “type hello”.");

        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Pendant Remote")
                .setMessage(msg.toString());
        if (connected) {
            b.setPositiveButton("Test Cursor Square", (d, w) -> new Thread(() -> {
                String res = bridge.testWiggle();
                runOnUiThread(() -> Toast.makeText(this, res, Toast.LENGTH_SHORT).show());
            }).start());
            b.setNeutralButton("Reset", (d, w) -> new Thread(() -> {
                PendantHIDCore.Reply r = bridge.send("reset", 3000);
                runOnUiThread(() -> Toast.makeText(this, r.ok ? "Reset ok" : r.detail, Toast.LENGTH_SHORT).show());
            }).start());
            b.setNegativeButton("Disconnect", (d, w) -> {
                getPreferences(0).edit().putBoolean(PENDANT_ON, false).apply();
                bridge.disconnect();
                hardwareChanged();
                Toast.makeText(this, "Pendant disconnected.", Toast.LENGTH_SHORT).show();
            });
        } else {
            b.setPositiveButton("Connect Pendant", (d, w) -> {
                bridge.setListener(() -> runOnUiThread(() -> {
                    // Each new state once: the board's own status comes every second.
                    String now = bridge.lastError() != null ? bridge.lastError() : bridge.stateLabel();
                    if (now.equals(pendantSaid)) return;
                    pendantSaid = now;
                    // Android cuts a toast after two lines: an error gets a window.
                    if (bridge.lastError() == null) Toast.makeText(this, now, Toast.LENGTH_SHORT).show();
                    else if (!isFinishing() && !destroyed) new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Pendant Remote").setMessage(now).setPositiveButton("OK", null).show();
                    if (bridge.isConnected()) getPreferences(0).edit().putBoolean(PENDANT_ON, true).apply();
                    hardwareChanged();
                }));
                pendantSaid = null;
                bridge.connect(this);
            });
            b.setNegativeButton("Close", null);
        }
        b.show();
    }

    /** Settings' row of a connection from an earlier version that this build does not use: a tap ends it, then the row goes. */
    private void keptRow(LinearLayout card, String name, String more, Runnable disconnect) {
        LinearLayout row = addSettingsActionRow(card, name, "Not in this version. Your connection is still saved", "Disconnect", Color.WHITE, true);
        row.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Disconnect " + name + "?")
                .setMessage("This version of LocalFrontier does not use " + name + ". The connection you made with an earlier version is still saved on this phone. "
                        + "Disconnect removes it. " + more)
                .setPositiveButton("Disconnect", (d, w) -> {
                    row.setVisibility(View.GONE);
                    disconnect.run();
                })
                .setNegativeButton("Keep", null)
                .show());
    }

    /** Outlook's Settings sheet: read-only mail & calendar via Microsoft Graph PKCE OAuth. */
    private void showOutlook(LinearLayout row) {
        if (!OutlookTools.open(this)) {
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
                .setMessage((Outlook.builtInClientId(this) ? dayNote() : "") + (on ? "Connected" + (Outlook.email(this).isEmpty() ? "" : " as " + Outlook.email(this)) + ".\n\n" : "") + what
                        + (getPreferences(0).getBoolean(AgentTools.PREF, true) ? "" : "\n\nPhone tools are off, so the model cannot use Outlook. Switch them on in Settings > Phone tools."));
        java.util.function.Consumer<String> badge = text -> setRowBadge(row, text);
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
                        if (Outlook.builtInClientId(this)) BridgeAccess.connected(this);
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

    private EditText styleSettingsInput(EditText et) {
        et.setTextColor(Color.WHITE);
        et.setHintTextColor(TEXT_DIM);
        et.setTextSize(14f);
        et.setBackground(settingsInputBg());
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        return et;
    }

    private android.app.Dialog settingsDialog;
    private LinearLayout settingsRoomsRow, settingsRoomsMenuRow;

    private void showVoiceSettings() {
        if (busy) {
            Toast.makeText(this, "Wait for generation to finish before changing settings", Toast.LENGTH_SHORT).show();
            return;
        }
        if (settingsDialog != null && settingsDialog.isShowing()) return;   // a double tap opens one Settings, not two
        voice.stop();

        final SettingsPages[] own = new SettingsPages[1];
        final android.app.Dialog dialog = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar) {
            @Override
            @SuppressWarnings("deprecation")
            public void onBackPressed() {
                if (own[0] == null || !own[0].back()) super.onBackPressed();
            }
        };
        settingsDialog = dialog;
        dialog.setOnDismissListener(d -> { if (settingsDialog == dialog) { settingsDialog = null; refreshHardware = null; phoneRow = null; } });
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
        cancelBtn.setOnClickListener(v -> { if (own[0] == null || !own[0].back()) dialog.dismiss(); });

        TextView headerTitle = new TextView(this);
        headerTitle.setText("Settings");
        headerTitle.setTextColor(Color.WHITE);
        headerTitle.setTextSize(17.5f);
        headerTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        headerTitle.setGravity(android.view.Gravity.CENTER);
        headerTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView saveBtn = new TextView(this);
        saveBtn.setText("Save");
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

        // A short list of groups, each with its own page (27 Dec 2026: "the menu is blowing up"). All pages are
        // built at once and only shown or hidden, so Save still sees every field.
        final SettingsPages pages = own[0] = new SettingsPages(fields, headerTitle, cancelBtn);

        // ── MODEL ────────────────────────────────────────────────────────────
        LinearLayout modelCard = settingsCard();

        LinearLayout modelRow = addSettingsActionRow(modelCard, "Model", "Switch, download, or delete models",
                ModelSpec.current(this).label, Color.WHITE, false);
        modelRow.setOnClickListener(v -> showModelSwitcher());
        if (BuildConfig.DEBUG && BuildConfig.IMAGE_JNI) {
            addSettingsActionRow(modelCard, "Pictures", "Choose or download a picture model", null, Color.WHITE, true)
                    .setOnClickListener(v -> {
                        if (!busy) ImageModelPicker.choose(this);
                        else Toast.makeText(this, "Wait for the current turn to finish.", Toast.LENGTH_SHORT).show();
                    });
        }
        if (BuildConfig.DEBUG && VoiceModelPicker.shown(this)) {
            addSettingsActionRow(modelCard, "Story voice", "Download or delete the voice that reads picture books", null, Color.WHITE, true)
                    .setOnClickListener(v -> VoiceModelPicker.show(this));
        }
        if (BuildConfig.IMAGE_JNI && SoundTurn.available(this)) {
            addSettingsActionRow(modelCard, "Sounds and music", "Download a sound model", null, Color.WHITE, true)
                    .setOnClickListener(v -> SoundModelPicker.choose(this, null));
        }

        LinearLayout listRow = addSettingsActionRow(modelCard, "Model list address", "Add a model from someone else's list",
                modelListState(), Color.WHITE, true);
        listRow.setOnClickListener(v -> showModelListAddress(listRow));

        final android.widget.Switch fastBox = addSettingsSwitchRow(modelCard,
                "Fast Mode",
                "2-bit experts (+ NPU prefill on Snapdragon 8 Elite Gen 5) · faster, slightly less exact",
                fastModeOn(), true);

        final android.widget.Switch packBox = addSettingsSwitchRow(modelCard,
                "Packed experts",
                "10.4 GB contiguous file for faster Fast Mode (needs 12 GB free; off deletes it)",
                EngineSetup.packOn(this), true);

        // Expert cache MB input inside the Model card
        modelCard.addView(settingsDivider());
        LinearLayout cacheRow = new LinearLayout(this);
        cacheRow.setOrientation(LinearLayout.HORIZONTAL);
        cacheRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        cacheRow.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout cacheText = new LinearLayout(this);
        cacheText.setOrientation(LinearLayout.VERTICAL);
        cacheText.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        cacheText.setPadding(0, 0, dp(12), 0);
        TextView cacheTitle = new TextView(this);
        cacheTitle.setText("Expert cache (MB)");
        cacheTitle.setTextColor(Color.WHITE);
        cacheTitle.setTextSize(15f);
        TextView cacheSub = new TextView(this);
        cacheSub.setText("0 = automatic · try 512–1280 on 8 GB phones");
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
        modelCard.addView(cacheRow);

        final int[] allowedConnectCtx = EngineSetup.allowedConnectContexts(this);
        final int[] pickedConnectCtx = {EngineSetup.connectMaxCtx(this)};
        if (allowedConnectCtx.length > 1) {
            final TextView ctxValue = new TextView(this);
            ctxValue.setText(EngineSetup.formatContextLabel(pickedConnectCtx[0]) + " ▸");
            ctxValue.setTextColor(LAVENDER);
            ctxValue.setTextSize(14f);
            LinearLayout ctxRow = new LinearLayout(this);
            ctxRow.setOrientation(LinearLayout.HORIZONTAL);
            ctxRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            ctxRow.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout ctxText = new LinearLayout(this);
            ctxText.setOrientation(LinearLayout.VERTICAL);
            ctxText.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView ctxTitle = new TextView(this);
            ctxTitle.setText("Server context window");
            ctxTitle.setTextColor(Color.WHITE);
            ctxTitle.setTextSize(15f);
            TextView ctxSub = new TextView(this);
            ctxSub.setText("Connect / Server mode · options sized to device RAM");
            ctxSub.setTextColor(TEXT_MUTED);
            ctxSub.setTextSize(12.5f);
            ctxSub.setPadding(0, dp(2), 0, 0);
            ctxText.addView(ctxTitle);
            ctxText.addView(ctxSub);
            ctxRow.addView(ctxText);
            ctxRow.addView(ctxValue);
            ctxRow.setOnClickListener(v -> {
                String[] labels = new String[allowedConnectCtx.length];
                int checked = 0;
                for (int i = 0; i < allowedConnectCtx.length; i++) {
                    labels[i] = EngineSetup.formatContextLabel(allowedConnectCtx[i])
                            + " (" + allowedConnectCtx[i] + " tokens)";
                    if (allowedConnectCtx[i] == pickedConnectCtx[0]) checked = i;
                }
                new android.app.AlertDialog.Builder(this)
                        .setTitle("Server context window")
                        .setSingleChoiceItems(labels, checked, (ctxDialog, which) -> {
                            pickedConnectCtx[0] = allowedConnectCtx[which];
                            ctxValue.setText(EngineSetup.formatContextLabel(pickedConnectCtx[0]) + " ▸");
                            ctxDialog.dismiss();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
            modelCard.addView(settingsDivider());
            modelCard.addView(ctxRow);
        }
        pages.add("Model", modelCard);

        // ── PHONE TOOLS, ACCOUNTS AND WEB, COMPUTERS, ROOMS AND GROUP MODE ───
        LinearLayout toolsCard = settingsCard(), linkCard = settingsCard(), computerCard = settingsCard(), groupCard = settingsCard();

        final android.widget.Switch toolsBox = addSettingsSwitchRow(toolsCard,
                "Phone tools",
                "Timer, alarm, calendar, messages, notes (confirmed in each app; ~140 prompt tokens)",
                getPreferences(0).getBoolean(AgentTools.PREF, true), false);

        // Control my phone (control edition only): shows ON only while the Accessibility service is really connected.
        phoneShown = PhoneControl.EDITION && PhoneControl.ready(this);
        final android.widget.Switch phoneBox = PhoneControl.EDITION ? addSettingsSwitchRow(toolsCard,
                "Control my phone",
                "The model reads the screen and taps in other apps. Asks before sending, calling, paying, deleting. Needs Phone tools on. Bank apps may refuse to open while its accessibility service is on",
                phoneShown, true) : null;
        phoneSwitch = phoneBox;
        phoneRow = null;   // the Remote row, while Hardware is open

        // The free day of the bridges and the built-in web search, or that it is over, above their rows (Play builds without Premium).
        dayRow = premiumRow = null;
        String dayLine = BridgeAccess.line(this);
        if (!dayLine.isEmpty()) {
            dayRow = addSettingsActionRow(linkCard, Accounts.ANY ? "Bridges and web search" : "Web search", dayLine,
                    "Subscribe", Color.WHITE, true);
            dayRow.setOnClickListener(v -> Premium.show(this));
        }

        if (SlackConnection.OFFERED) {
            slackRow = addSettingsActionRow(linkCard, "Slack",
                    SlackCore.row(SlackConnection.SEARCH),
                    slackBadge(), Color.WHITE, true);
            slackRow.setOnClickListener(v -> SlackConnection.settings(this));
        }

        // Gmail, Google Calendar and Google Drive, read-only (Play builds; one Google connection): the model can search
        // and read the user's mail, events and documents on request.
        // Gmail, Google Calendar and Google Drive, read-only, as one row: one Google connection, one Connect, one
        // Disconnect (21 Dec 2026: "make it one switch for all, the settings is getting large").
        java.util.Arrays.fill(googleRows, null);
        if (Gmail.OFFERED || GoogleCalendar.OFFERED || GoogleDrive.OFFERED) {
            googleRows[0] = addSettingsActionRow(linkCard, "Google (read-only)",
                    "Gmail, Calendar and Drive: the model searches and reads them when you ask. Needs Phone tools on",
                    googleAllBadge(), Color.WHITE, true);
            googleRows[0].setOnClickListener(v -> showGoogleAll());
        }

        // Microsoft Outlook (mail & calendar, read-only): direct PKCE OAuth to Microsoft Graph, all builds.
        outlookRow = null;
        if (Outlook.OFFERED) {
            outlookRow = addSettingsActionRow(linkCard, "Outlook (read-only)",
                    "Search Outlook mail and read upcoming calendar events. Needs Phone tools on",
                    outlookBadge(), Color.WHITE, true);
            outlookRow.setOnClickListener(v -> showOutlook(outlookRow));
        }

        // Connected with an earlier version, not offered by this build: only to end it.
        boolean kept = Gmail.kept(this) || SlackConnection.kept(this) || Outlook.kept(this);
        if (Gmail.kept(this)) keptRow(linkCard, "Google", "The app also asks Google to end its access.",
                () -> Gmail.disconnect(this, () -> Toast.makeText(this, "Google disconnected.", Toast.LENGTH_SHORT).show()));
        if (SlackConnection.kept(this)) keptRow(linkCard, "Slack", "The app also asks Slack to end its access.",
                () -> SlackConnection.disconnect(getApplicationContext()));
        if (Outlook.kept(this)) keptRow(linkCard, "Outlook", "The permission you gave at Microsoft stays until you remove it in your Microsoft account.",
                () -> Outlook.disconnect(this, () -> Toast.makeText(this, "Outlook disconnected.", Toast.LENGTH_SHORT).show()));

        // Web search with the user's own key, from Brave or Tavily; with both saved, the user picks one.
        linkCard.addView(settingsDivider());
        final boolean hadWebKey = WebSearch.key(this) != null, hadWeb = webSearchOn(), builtInWeb = BuiltInSearch.offered(this);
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
        if (hadWeb) {
            TextView webBadge = new TextView(this);
            webBadge.setText("On: " + (hadWebKey ? WebSearch.service(WebSearch.key(this)) : "built-in"));
            webBadge.setTextColor(DOT_READY);
            webBadge.setTextSize(12.5f);
            webHeader.addView(webBadge);
        }
        webBlock.addView(webHeader);

        TextView webSub = new TextView(this);
        webSub.setText(builtInWeb ? "Your own Brave or Tavily key is used first; without one, the built-in search below. Needs Phone tools on."
                : "Uses your own Brave or Tavily key. Needs Phone tools on. Only the search words leave the phone.");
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
        webRemove.setText((bothWebKeys ? "Remove both keys" : "Remove saved key") + (builtInWeb ? "" : " (turn web search off)"));
        webRemove.setTextColor(TEXT_SOFT);
        webRemove.setTextSize(13f);
        webRemove.setPadding(0, dp(6), 0, 0);
        if (hadWebKey) webBlock.addView(webRemove);
        linkCard.addView(webBlock);
        // Off until the user turns it on: the words go through our server.
        final android.widget.Switch builtInBox = builtInWeb ? addSettingsSwitchRow(linkCard, "Built-in web search",
                BuiltInSearch.settingsLine(this), BuiltInSearch.chosen(this), false) : null;

        final android.widget.Switch serverBox = addSettingsSwitchRow(computerCard,
                "Server mode (LAN API)",
                ServerMode.problem(this) != null ? "Not working: " + ServerMode.problem(this)
                        : "Let other devices on your Wi-Fi use this phone's model with a key",
                ServerMode.on(this), true);
        final android.widget.Switch tailscaleBox = addSettingsSwitchRow(computerCard,
                "Allow Tailscale",
                "Also answer your devices on Tailscale, away from home. The key is still needed",
                ServerMode.tailscale(this), true);

        // Room talk (GroupMind voice rooms): hidden with Group mode, since it sends what people nearby say to a server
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
        groupCard.addView(rtBlock);

        // Face to face (offline LF-CHIRP v1 acoustic mode)
        if (FaceToFaceStore.OFFERED) groupCard.addView(settingsDivider());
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
        groupCard.addView(f2fBlock);

        LinearLayout serverRow = addSettingsActionRow(computerCard, "Server address & key",
                "View local URL and API key", null, Color.WHITE, true);
        serverRow.setOnClickListener(v -> showServerInfo());

        int connected = ConnectGrants.packages(this).size();
        LinearLayout connectRow = addSettingsActionRow(computerCard, "Connected apps",
                "Apps on this phone allowed to use the model", String.valueOf(connected), Color.WHITE, true);
        connectRow.setOnClickListener(v -> showConnectedApps());
        pages.add("Phone tools", toolsCard);
        pages.add(Accounts.PAGE, linkCard);

        // Hardware: only devices that work today (mirrors the iPhone's Hardware page; no "coming soon" rows). Filled again
        // whenever the page or its window comes back, so its badges are never old.
        LinearLayout hardwareCard = settingsCard();
        TextView hardwareIntro = new TextView(this);
        hardwareIntro.setText(HardwareCore.INTRO);
        hardwareIntro.setTextColor(TEXT_MUTED);
        hardwareIntro.setTextSize(14f);
        hardwareIntro.setPadding(dp(6), dp(4), dp(6), dp(14));
        pages.add(HardwareCore.TITLE, hardwareIntro, hardwareCard);
        pages.add(HardwareCore.ROW_COMPUTERS, computerCard);

        // ── LOCALFRONTIER ROOMS: a tester looked for the scan here and found none (24 Dec 2026) ──
        LinearLayout roomsCard = settingsCard();
        addSettingsActionRow(roomsCard, "Scan QR code",
                "Connects this phone to your rooms. The code is on your computer, under Add a phone", null, Color.WHITE, false)
                .setOnClickListener(v -> RoomsScreen.scan(this, roomOpener));
        settingsRoomsRow = addSettingsActionRow(roomsCard, "Rooms", "Chat with your people, phones and agents on your own computer",
                RoomsScreen.installed(this) ? "Connected" : "Not connected", Color.WHITE, true);
        settingsRoomsRow.setOnClickListener(v -> RoomsScreen.open(this, roomOpener));
        if (FaceToFaceStore.OFFERED) pages.add("Rooms", roomsCard, settingsSectionHeader("Phones together", false), groupCard);
        else pages.add("Rooms", roomsCard);

        // ── PERSONAL ─────────────────────────────────────────────────────────
        LinearLayout voiceCard = settingsCard(), lookCard = settingsCard();

        LinearLayout aboutRow = addSettingsActionRow(voiceCard, "About you",
                "Your name and what you'd like help with (on-device only)", null, Color.WHITE, false);
        aboutRow.setOnClickListener(v -> PersonalStartSheet.open(this, () -> {
            if (history.length() > 0) {
                Toast.makeText(this, "Saved. New chats will use it.", Toast.LENGTH_SHORT).show();
            }
        }));

        addSettingsActionRow(lookCard, "Canvas avatar", "HAL, Orange lobster or None", null, Color.WHITE, true)
                .setOnClickListener(v -> chooseStage(false));
        addSettingsActionRow(lookCard, "Avatar color", "HAL's eye or the lobster: red or a ThinkOff color", null, Color.WHITE, true)
                .setOnClickListener(v -> chooseStage(true));
        android.widget.Switch codeSwitch = addSettingsSwitchRow(lookCard, "Code window on top",
                "Shows the code the model is writing over the chat animation",
                getPreferences(0).getBoolean(CanvasStage.SHOW_CODE, true), true);
        codeSwitch.setOnCheckedChangeListener((b, on) -> {
            getPreferences(0).edit().putBoolean(CanvasStage.SHOW_CODE, on).apply();
            updateStage();
            stage.refresh();
        });
        if (CanvasStage.christmasSeason(java.util.Calendar.getInstance())) {
            addSettingsSwitchRow(lookCard, "Christmas edition", "The lobster wears an elf hat, with snow, until 30 December",
                    getPreferences(0).getBoolean(CanvasStage.CHRISTMAS, true), true).setOnCheckedChangeListener((b, on) -> {
                getPreferences(0).edit().putBoolean(CanvasStage.CHRISTMAS, on).apply();
                showGreeting();
                updateStage();
                stage.refresh();
            });
        }

        // Voice language (Phone's language / English / Suomi when supported on-device)
        voiceCard.addView(settingsDivider());
        LinearLayout voiceLangBlock = new LinearLayout(this);
        voiceLangBlock.setOrientation(LinearLayout.VERTICAL);
        voiceLangBlock.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView voiceLangTitle = new TextView(this);
        voiceLangTitle.setText("Voice language");
        voiceLangTitle.setTextColor(Color.WHITE);
        voiceLangTitle.setTextSize(15f);
        TextView voiceLangSub = new TextView(this);
        voiceLangSub.setText("On-device speech recognition language");
        voiceLangSub.setTextColor(TEXT_MUTED);
        voiceLangSub.setTextSize(12.5f);
        voiceLangSub.setPadding(0, dp(2), 0, dp(6));
        voiceLangBlock.addView(voiceLangTitle);
        voiceLangBlock.addView(voiceLangSub);

        final android.widget.RadioGroup voiceLangGroup = new android.widget.RadioGroup(this);
        voiceLangGroup.setOrientation(LinearLayout.VERTICAL);
        final String savedVoiceLang = VoiceLanguage.normalize(
                getPreferences(0).getString(VoiceLanguage.PREF, VoiceLanguage.SYSTEM));
        final String[] pickedVoiceLang = { null };
        final boolean[] renderingVoiceLang = { false };
        final Runnable renderVoiceLang = () -> {
            renderingVoiceLang[0] = true;
            try {
                voiceLangGroup.removeAllViews();
                String displayChoice = pickedVoiceLang[0] != null
                        ? pickedVoiceLang[0]
                        : VoiceLanguage.effectiveChoice(savedVoiceLang, finnishSttSupport);
                for (final String code : VoiceLanguage.offeredChoices(finnishSttSupport)) {
                    android.widget.RadioButton rb = new android.widget.RadioButton(this);
                    rb.setId(android.view.View.generateViewId());
                    rb.setTag(code);
                    rb.setText(VoiceLanguage.label(code, finnishSttSupport));
                    rb.setTextColor(TEXT_SOFT);
                    rb.setTextSize(13.5f);
                    rb.setPadding(dp(4), dp(4), dp(8), dp(4));
                    voiceLangGroup.addView(rb);
                    if (code.equals(displayChoice)) {
                        voiceLangGroup.check(rb.getId());
                    }
                }
            } finally {
                renderingVoiceLang[0] = false;
            }
        };
        voiceLangGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (renderingVoiceLang[0]) return;
            View checked = group.findViewById(checkedId);
            if (checked != null && checked.getTag() instanceof String) {
                pickedVoiceLang[0] = (String) checked.getTag();
            }
        });
        renderVoiceLang.run();
        voiceLangBlock.addView(voiceLangGroup);
        voiceCard.addView(voiceLangBlock);
        SpeechLoop.checkFinnishSupport(this, support -> {
            if (support != finnishSttSupport) {
                finnishSttSupport = support;
                if (dialog.isShowing()) {
                    renderVoiceLang.run();
                }
            }
        });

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
        pages.add("Personal", voiceCard, settingsSectionHeader("Avatar and Canvas", false), lookCard);

        // ── PREMIUM, HELP AND ABOUT ──────────────────────────────────────────
        // Premium: shown once Google Play offered it here, or while it is on (Play builds only).
        // Not in a test build whose bridges are open anyway: a tester would pay for nothing.
        LinearLayout premiumCard = null;
        if (Premium.sold(this) && !BridgeAccess.FREE || Premium.active(this)) {
            premiumCard = settingsCard();
            premiumRow = addSettingsActionRow(premiumCard, "LocalFrontier Premium",
                    PremiumText.row(Accounts.GOOGLE, SlackConnection.SET_UP, Outlook.builtInClientId(this)), Premium.active(this) ? "Active" : "Subscribe", HOTPINK, false);
            premiumRow.setOnClickListener(v -> Premium.show(this));
        }

        LinearLayout diagCard = settingsCard();

        final android.widget.Switch updatesBox = addSettingsSwitchRow(diagCard,
                "Check for updates",
                "Quiet notice when a new LocalFrontier version is out",
                AppUpdates.enabled(this), false);

        LinearLayout modelCheckRow = addSettingsActionRow(diagCard, "Check installed model",
                "Verify file sizes and SHA-256 hashes", null, Color.WHITE, true);
        modelCheckRow.setOnClickListener(v -> runModelCheck());

        LinearLayout copyDiagRow = addSettingsActionRow(diagCard, "Copy diagnostics",
                "Copy device, GPU, and engine info to clipboard", null, Color.WHITE, true);
        copyDiagRow.setOnClickListener(v -> copyDiagnostics());

        // Google Play wants the policy inside the app too, now that it can read the contacts.
        LinearLayout privacyRow = addSettingsActionRow(diagCard, "Privacy policy",
                "Opens localfrontier.app/privacy in your browser", null, Color.WHITE, true);
        privacyRow.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://localfrontier.app/privacy")));
            } catch (RuntimeException e) {
                android.widget.Toast.makeText(this, "localfrontier.app/privacy", android.widget.Toast.LENGTH_LONG).show();
            }
        });

        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            LinearLayout driverRow = addSettingsActionRow(diagCard, "Run GPU driver test",
                    "Debug check for phones whose GPU check fails", null, LAVENDER, true);
            driverRow.setOnClickListener(v -> runDriverTest());
            LinearLayout fastRow = addSettingsActionRow(diagCard, "Run Fast Mode test",
                    "Finds the part of Fast Mode that repeats itself \u00b7 about 15 minutes, keep the app open", null, LAVENDER, true);
            fastRow.setOnClickListener(v -> runFastTest());
        }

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

        LinearLayout answerRow = addSettingsActionRow(diagCard, "Report the last answer",
                "Offensive or wrong? Tell us here in the app", null, Color.WHITE, true);
        answerRow.setOnClickListener(v -> {
            ReportAnswer.Answer answer = roomSlug != null ? roomLast : ReportAnswer.last(bubbles);
            if (answer == null) Toast.makeText(this, roomSlug != null ? "This phone's model has not answered in this room yet."
                    : "There is no answer in this chat yet.", Toast.LENGTH_SHORT).show();
            else reportAnswer(answer);
        });

        LinearLayout reportRow = addSettingsActionRow(diagCard, "Report a problem",
                "Open GitHub Issues (the app never sends telemetry)", null, Color.WHITE, true);
        reportRow.setOnClickListener(v -> {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(ISSUES_URL)));
            } catch (android.content.ActivityNotFoundException e) {
                android.widget.Toast.makeText(this, ISSUES_URL, android.widget.Toast.LENGTH_LONG).show();
            }
        });

        if (BuildConfig.DEBUG && new java.io.File(getApplicationInfo().nativeLibraryDir, "liblfaudio.so").isFile()) {
            LinearLayout audioCreditsRow = addSettingsActionRow(diagCard, "Sound generation",
                    StoryDownloads.aboutSubtitle(), null, Color.WHITE, true);
            audioCreditsRow.setOnClickListener(v -> {
                TextView terms = new TextView(this);
                int pad = dp(20);
                terms.setPadding(pad, pad, pad, pad);
                terms.setText(StoryDownloads.termsText(AudioModels.SA3_SMALL));
                android.text.util.Linkify.addLinks(terms, android.text.util.Linkify.WEB_URLS);
                terms.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
                ScrollView creditScroll = new ScrollView(this);
                creditScroll.addView(terms);
                new AlertDialog.Builder(this)
                        .setTitle(StoryDownloads.POWERED_BY_STABILITY)
                        .setView(creditScroll)
                        .setPositiveButton("OK", null)
                        .show();
            });
        }
        pages.add("Help and about", diagCard);

        // The list of groups itself.
        LinearLayout menu = settingsCard();
        pages.row(menu, "Model", "Which model answers, Fast Mode, memory", ModelSpec.current(this).label);
        pages.row(menu, "Phone tools", PhoneControl.EDITION ? "Timers, calendar, messages, notes, control of other apps" : "Timers, calendar, messages, notes", null);
        pages.row(menu, Accounts.PAGE, Accounts.pageLine(googleRows[0] != null, SlackConnection.OFFERED, builtInWeb) + (kept ? ". Your old connection" : ""), null);
        LinearLayout hardwareRow = pages.row(menu, HardwareCore.TITLE,
                HardwareCore.settingsSubtitle(PhoneControl.EDITION, PendantHIDBridge.OFFERED), hardwareBadge());
        settingsRoomsMenuRow = pages.row(menu, "Rooms", FaceToFaceStore.OFFERED ? "Chat with your people, phones and agents, and Group mode"
                : "Chat with your people, phones and agents", RoomsScreen.installed(this) ? "Connected" : "Not connected");
        pages.row(menu, "Personal", "About you, voice language, instructions, avatar", null);
        pages.row(menu, "Help and about", "Updates, privacy, report an answer or a problem", null);
        fillHardware(hardwareCard, hardwareRow, dialog, pages);
        root.getViewTreeObserver().addOnWindowFocusChangeListener(has -> {
            if (has && settingsDialog == dialog) hardwareChanged();
        });

        // Version footer
        TextView versionLine = new TextView(this);
        versionLine.setText(versionText());
        versionLine.setTextColor(TEXT_DIM);
        versionLine.setTextSize(12f);
        versionLine.setGravity(android.view.Gravity.CENTER);
        versionLine.setPadding(0, dp(18), 0, dp(6));
        if (premiumCard == null) pages.add(SettingsPages.MENU, menu, versionLine);
        else pages.add(SettingsPages.MENU, premiumCard, settingsSectionHeader("", false), menu, versionLine);

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        scroll.addView(fields);
        pages.start(scroll);
        root.addView(scroll);

        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT);
            dialog.getWindow().setStatusBarColor(SURFACE);
            dialog.getWindow().setNavigationBarColor(BG);
        }

        // The field may be far up the page: it scrolls there, and the toast says why Save did nothing.
        java.util.function.BiConsumer<EditText, String> wrong = (field, why) -> {
            pages.openWith(field);
            field.requestFocus();
            field.setError(why);
            // After the page has gone to its top: the field itself must be in view.
            field.post(() -> field.requestRectangleOnScreen(new android.graphics.Rect(0, 0, field.getWidth(), field.getHeight()), true));
            Toast.makeText(this, "Not saved. " + why, Toast.LENGTH_LONG).show();
        };
        saveBtn.setOnClickListener(v -> {
            int cacheMb;
            try {
                String typed = cacheEdit.getText().toString().trim();
                cacheMb = typed.isEmpty() ? 0 : Integer.parseInt(typed);
            } catch (NumberFormatException e) {
                wrong.accept(cacheEdit, "Expert cache: enter 0 (auto) or 256 to 4608");
                return;
            }
            if (cacheMb != 0 && (cacheMb < 256 || cacheMb > 4608)) {
                wrong.accept(cacheEdit, "Expert cache: enter 0 (auto) or 256 to 4608");
                return;
            }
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
            // unchanged keeps the conversation and its Canvas page.
            android.content.SharedPreferences prev = getPreferences(0);
            boolean chatChanged = !system.getText().toString().equals(systemInstruction())
                    || fastMode != prev.getBoolean("fast_mode_q2", true)
                    || toolsBox.isChecked() != prev.getBoolean(AgentTools.PREF, true)
                    || (phoneBox != null && phoneBox.isChecked() != phoneShown);
            String newWebKey = webKeyField.getText().toString().trim();
            if (webRemove.isChecked()) WebSearch.removeKeys(this);
            else if (!newWebKey.isEmpty()) WebSearch.saveKey(this, newWebKey);
            else if (bothWebKeys) WebSearch.choose(this, webBrave.isChecked() ? WebSearch.BRAVE : WebSearch.TAVILY);
            if (builtInBox != null) BuiltInSearch.choose(this, builtInBox.isChecked());
            // The model's tool list names web_search only while a key is saved or the built-in search is on.
            chatChanged |= hadWeb != webSearchOn() && toolsBox.isChecked();
            boolean cacheChanged = cacheMb != prev.getInt("expert_cache_mb", 0);
            android.content.SharedPreferences.Editor prefsEdit = getPreferences(0).edit()
                    .putString("system_text", system.getText().toString())
                    .putBoolean("fast_mode_q2", fastMode)
                    .putInt("expert_cache_mb", cacheMb)
                    .putBoolean(AgentTools.PREF, toolsBox.isChecked());
            if (pickedVoiceLang[0] != null) {
                prefsEdit.putString(VoiceLanguage.PREF, pickedVoiceLang[0]);
            }
            prefsEdit.apply();
            if (allowedConnectCtx.length > 1) {
                EngineSetup.setConnectMaxCtx(this, pickedConnectCtx[0]);
            }
            String activeVoiceLang = VoiceLanguage.effectiveChoice(
                    pickedVoiceLang[0] != null ? pickedVoiceLang[0] : savedVoiceLang, finnishSttSupport);
            voice.languageChoice(activeVoiceLang);
            if (pickedVoiceLang[0] != null
                    && VoiceLanguage.FINNISH.equals(pickedVoiceLang[0])
                    && finnishSttSupport == VoiceLanguage.Support.DOWNLOADABLE) {
                SpeechLoop.triggerLanguageDownload(this, VoiceLanguage.FINNISH);
                Toast.makeText(this, "Downloading offline Finnish speech pack…", Toast.LENGTH_SHORT).show();
            }
            if (phoneBox != null && phoneBox.isChecked() != phoneShown) {
                PhoneControl.setEnabled(this, phoneBox.isChecked());
                // Turned on: open the guided "Set up Remote" flow.
                if (phoneBox.isChecked()) PhoneControl.showSetup(this);
            }
            if (updatesBox.isChecked() != AppUpdates.enabled(this)) {
                AppUpdates.setEnabled(this, updatesBox.isChecked());
                if (updatesBox.isChecked()) ChannelUpdates.start(this);
                else hideUpdateBar();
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
                    // A moment later: by then the service has opened its port or knows why it could not.
                    uiHandler.postDelayed(() -> { if (!destroyed) showServerInfo(); }, 500);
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
            // Only where these fields are shown: hidden, they put the address from before a scan back over the new one.
            if (FaceToFaceStore.OFFERED) {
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
            }
            if (roomTalk != null) roomTalk.refresh();
            if (faceToFace != null) faceToFace.refresh();
            if (welcomeSpec != null) welcomeSpec.setText(welcomeSpecText());
            // A new cache size keeps the chat: the engine reloads with it on the next turn.
            if (cacheChanged && !chatChanged) applyEngineEnv(fastMode);
            if (chatChanged) {
                endAutoCheck();   // while it runs, clearChat would keep the old chat with its old instructions and tools
                applyEngineEnv(fastMode);
                clearChat();
            }
            setStatus(fastMode ? "Settings saved · Fast Mode" : "Settings saved · Exact Mode", DOT_READY, false);
            if (pack != packWas) {
                // Only a choice made here is stored; until then the app decides by free storage.
                getPreferences(0).edit().putBoolean("q2_pack", pack).apply();
                if (!pack && modelDir != null) {
                    // The engine keeps using the file it has open until the app restarts; the space comes back then.
                    EngineSetup.deletePack(this, ModelSpec.current(this));
                }
                Toast.makeText(this, pack ? "Packed experts are built the next time LocalFrontier starts."
                        : "Packed experts are off from the next time LocalFrontier starts.", Toast.LENGTH_LONG).show();
            }
            // Last: it makes the screen busy, and it must see the settings just saved.
            maybeAutoGpuSelfCheck();
            dialog.dismiss();
        });
        dialog.show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        pictureActions.result(requestCode, resultCode, data);
        documents.result(requestCode, resultCode, data);
        ChannelUpdates.onActivityResult(this, requestCode, resultCode);
        Gmail.onActivityResult(this, requestCode, resultCode, data);
        roomAttach.onActivityResult(requestCode, resultCode, data, roomSlug != null);
        if (requestCode == PhoneCalls.PICK_REQUEST) calls.picked(resultCode, data);
    }

    @Override
    protected void onStart() {
        super.onStart();
        RoomAlertJob.onScreen = true;
        if (roomHeld == roomEpoch && roomSlug != null) pollRoom(roomEpoch);
        roomHeld = -1;
        stage.start();
    }

    @Override
    protected void onStop() {
        inFront = false;
        RoomAlertJob.onScreen = false;
        watchCanvasMemory();
        stage.stop();
        SoundPlayer.pauseAny();
        QrCamera.screenLeft(false);
        PendantCameraView.screenLeft(true);
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();
        setGoogleBadges();   // a connection made in the browser while Settings was open
        refreshPhoneControlRow();
        if (canvasWebView != null) canvasWebView.onResume();
        ChannelUpdates.onResume(this);
        ServerMode.resume(this);
        ConnectServer.onServingChanged = () -> onUi(this::updateConnectServingStatus);
        updateConnectServingStatus();
        // Premium (Play builds; a no-op elsewhere): the product and this account's subscription, from Play.
        inFront = true;
        watchCanvasMemory();
        Premium.onChange(premiumWatch);
        Premium.start(this);
        bridgeDay();
        PhoneControl.chatShown();
        pendantReconnect();
        if (voice != null) voice.foreground();
        if (!busy && messages.getChildCount() == 0) {
            refreshModelCheck();
            fillStarters();   // Today's starter follows the date
        }
    }

    @Override
    public void onPause() {
        if (voice != null) voice.background();
        if (canvasWebView != null) canvasWebView.onPause();
        PendantCameraView.screenLeft(false);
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
        QrCamera.onPermissionResult(code, results);
        RoomsScreen.onPermissionResult(this, code, results);
        roomAttach.onPermissionResult(code, results, roomSlug != null);
        if ((code == PENDANT_BT_REQUEST || code == PENDANT_CAMERA_BT_REQUEST)
                && results.length > 1 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
                && results[1] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (code == PENDANT_CAMERA_BT_REQUEST) showPendantCamera(); else showPendantRemote();
        }
        PairingSheet.onPermissionResult(code, results);
        if (code == PhoneCalls.PERMISSION_REQUEST) calls.permissionResult();
        AgentTools.calendarAnswered(this, code);
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        RoomsScreen.close(this);
        uiHandler.removeCallbacks(canvasMemory);
        documents.destroy();
        if (answeringFiles != null) answeringFiles.stop();
        if (making != null) making.stop();
        ConnectServer.onServingChanged = null;
        if (EngineBridge.RUNS.chatTurn == inTurn) EngineBridge.RUNS.chatTurn = null;
        Premium.drop(premiumWatch);
        slackNext.clear();
        QrCamera.screenLeft(true);
        PendantCameraView.close();
        calls.destroy();
        PhoneControl.attach(null);
        stage.destroy();
        uiHandler.removeCallbacks(elapsedTicker);
        // The download belongs to DownloadService and keeps going; only drop this screen's listener.
        DownloadService.show(null, null);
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
        if (roomAnswer != null) EngineBridge.cancel(roomAnswer.run);
        EngineBridge.cancel(chatRun);
        EngineBridge.stop();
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
