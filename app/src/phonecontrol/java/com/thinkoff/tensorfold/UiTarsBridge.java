package com.thinkoff.tensorfold;

import android.app.ActivityManager;
import android.content.Context;
import android.util.Log;

import java.io.File;

/**
 * JNI bridge for one-shot UI-TARS-2B-SFT visual grounding (Control edition only).
 * Loads the model only for a single visual step, frees all native memory immediately after,
 * defaults to Q8_0 mmproj (~1.68 GB total), and checks free RAM before loading.
 */
final class UiTarsBridge {
    private static final String TAG = "LF-CTL";
    static final String MODEL_DIR_NAME = "ui-tars-2b-sft";
    static final String LLM_FILE = "UI-TARS-2B-SFT-Q4_K_M.gguf";
    static final String MMPROJ_Q8 = "mmproj-model-q8_0.gguf";
    static final String MMPROJ_F16 = "mmproj-model-f16.gguf";

    private static volatile boolean loaded;
    private static volatile boolean loadFailed;

    private UiTarsBridge() {}

    static final class Files {
        final File llm;
        final File mmproj;
        final boolean isQ8;

        Files(File llm, File mmproj, boolean isQ8) {
            this.llm = llm;
            this.mmproj = mmproj;
            this.isQ8 = isQ8;
        }
    }

    static final class Outcome {
        final int x;
        final int y;
        final String raw;
        final String error;

        Outcome(int x, int y, String raw, String error) {
            this.x = x;
            this.y = y;
            this.raw = raw;
            this.error = error;
        }

        boolean ok() { return error == null; }
    }

    /** Looks for the external UI-TARS model files (never bundled in the APK). Prefers Q8_0 mmproj. */
    static Files findFiles(Context context) {
        Context app = context.getApplicationContext();
        File[] roots = new File[]{
                app.getExternalFilesDir(null),
                app.getFilesDir()
        };
        for (File root : roots) {
            if (root == null) continue;
            File dir = new File(new File(root, "models"), MODEL_DIR_NAME);
            File llm = new File(dir, LLM_FILE);
            if (!llm.isFile()) continue;
            File q8 = new File(dir, MMPROJ_Q8);
            if (q8.isFile()) return new Files(llm, q8, true);
            File f16 = new File(dir, MMPROJ_F16);
            if (f16.isFile()) return new Files(llm, f16, false);
        }
        return null;
    }

    static boolean isInstalled(Context context) {
        return findFiles(context) != null;
    }

    private static synchronized boolean ensureNative() {
        if (loaded) return true;
        if (loadFailed) return false;
        try {
            System.loadLibrary("ui_tars_jni");
            loaded = true;
            return true;
        } catch (UnsatisfiedLinkError e) {
            Log.w(TAG, "libui_tars_jni not available: " + e.getMessage());
            loadFailed = true;
            return false;
        }
    }

    static long availableMemoryMb(Context context) {
        try {
            ActivityManager am = (ActivityManager) context.getApplicationContext().getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return -1L;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi.availMem / (1024L * 1024L);
        } catch (RuntimeException e) {
            return -1L;
        }
    }

    /**
     * Runs one-shot UI-TARS grounding on an in-memory RGB screenshot and returns clamped screen pixel coordinates.
     * Frees UI-TARS completely inside native code before returning.
     */
    static synchronized Outcome ground(Context context, byte[] rgb, int imgW, int imgH, int screenW, int screenH, String target) {
        Files files = findFiles(context);
        if (files == null) {
            return new Outcome(-1, -1, "", "UI-TARS vision model is not installed on this phone yet (expected models/" + MODEL_DIR_NAME + ")");
        }
        long freeMb = availableMemoryMb(context);
        Log.i(TAG, "UI-TARS pre-load free memory: " + freeMb + " MB (mmproj=" + (files.isQ8 ? "Q8_0" : "F16") + ")");
        if (freeMb >= 0) {
            String memErr = VisionGroundingCore.memoryRefusal(freeMb, files.isQ8);
            if (memErr != null) {
                Log.w(TAG, "UI-TARS refused: " + memErr);
                return new Outcome(-1, -1, "", memErr);
            }
        }
        if (!ensureNative()) {
            return new Outcome(-1, -1, "", "UI-TARS native library is unavailable");
        }
        String prompt = VisionGroundingCore.buildGroundingPrompt(target);
        int threads = Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors() / 2));
        long t0 = System.currentTimeMillis();
        String raw = nativeGroundRgb(
                files.llm.getAbsolutePath(),
                files.mmproj.getAbsolutePath(),
                rgb,
                imgW,
                imgH,
                prompt,
                32,
                threads);
        long ms = System.currentTimeMillis() - t0;
        Log.i(TAG, "UI-TARS one-shot done in " + ms + " ms: " + raw);
        int[] pt = VisionGroundingCore.parsePoint(raw, screenW, screenH);
        if (pt == null) {
            return new Outcome(-1, -1, raw == null ? "" : raw, "UI-TARS could not locate \"" + target + "\"");
        }
        return new Outcome(pt[0], pt[1], raw, null);
    }

    private static native String nativeGroundRgb(
            String modelPath,
            String mmprojPath,
            byte[] rgb,
            int width,
            int height,
            String prompt,
            int maxTokens,
            int threads);
}
