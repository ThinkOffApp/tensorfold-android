package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.system.Os;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The engine's switches, set from the app's settings before a generation. Shared by the chat (ChatActivity) and
 * connected apps (ConnectServer), which can run in a process where the chat screen was never opened.
 */
final class EngineSetup {
    private EngineSetup() {}

    private static final String CHAT_PREFS = "ChatActivity", MERGED = "merged_chat_prefs";

    /**
     * The chat screen's preferences, one file for the chat, Connect and the engine (ChatActivity.getPreferences
     * returns this too). Until 0.5 the chat used Activity.getPreferences, which names its file after the class: that
     * is "ChatActivity" only when the app id is also the class's package. In the Play app it isn't, so Connect never
     * saw the GPU check and Fast Mode off did nothing. What the chat saved there is taken over once, and wins.
     */
    static synchronized SharedPreferences prefs(Context c) {
        SharedPreferences p = c.getSharedPreferences(CHAT_PREFS, Context.MODE_PRIVATE);
        String cls = ChatActivity.class.getName();
        if (cls.startsWith(c.getPackageName() + ".") || p.getBoolean(MERGED, false)) return p;
        SharedPreferences.Editor e = p.edit();
        for (java.util.Map.Entry<String, ?> old : c.getSharedPreferences(cls, Context.MODE_PRIVATE).getAll().entrySet()) {
            String k = old.getKey();
            Object v = old.getValue();
            if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) e.putInt(k, (Integer) v);
            else if (v instanceof Long) e.putLong(k, (Long) v);
            else if (v instanceof Float) e.putFloat(k, (Float) v);
            else if (v instanceof String) e.putString(k, (String) v);
        }
        e.putBoolean(MERGED, true).commit();
        return p;
    }

    static boolean fastModeOn(Context c) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("fast_default_1212", false)) {
            p.edit().putBoolean("fast_mode_q2", true).putBoolean("fast_default_1212", true).apply();
            return true;
        }
        return p.getBoolean("fast_mode_q2", true);
    }

    /** True when this install passed the chat's GPU check (or the user chose Try anyway in the chat). */
    static boolean gpuChecked(Context c) {
        SharedPreferences p = prefs(c);
        return "ok".equals(p.getString(gpuCheckKey(c), null)) || p.getBoolean(gpuOverrideKey(c), false);
    }

    /** Where this install's GPU verdict for the current model is kept. */
    static String gpuCheckKey(Context c) {
        long installed = 0;
        try {
            installed = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime;
        } catch (Exception ignored) {
            // 0: one verdict for an install whose time cannot be read.
        }
        return "gpu_check@" + installed + checkedEngine(c);
    }

    /** "Try anyway", for the current model. */
    static String gpuOverrideKey(Context c) {
        return "gpu_check_override" + checkedEngine(c);
    }

    /** The small models run other GPU code than Qwen4, so each of them has a verdict of its own. */
    private static String checkedEngine(Context c) {
        ModelSpec m = ModelSpec.current(c);
        return m.isQwen4() ? "" : "@" + m.id;
    }

    static String modelPath(Context c) {
        return ModelSpec.current(c).path(c);
    }

    /** Free storage the packed experts file needs before it is built: its 10.4 GB and room left for the phone. */
    static final long PACK_FREE_BYTES = 12L * 1024 * 1024 * 1024;

    /**
     * Whether Fast Mode uses packed experts (the engine's experts_q2.bin, 10.4 GB next to the model). On unless
     * Settings says otherwise (13 Dec 2026): when the file is already there, or when the phone has room to
     * build it. A phone without the room keeps reading the model files, and is asked again on the next start.
     */
    static boolean packOn(Context c) {
        // The packed 2-bit experts file is made from Qwen4's NVFP4 experts only.
        if (!ModelSpec.current(c).isQwen4()) return false;
        SharedPreferences p = prefs(c);
        if (p.contains("q2_pack")) return p.getBoolean("q2_pack", false);
        String dir = modelPath(c);
        if (dir == null) return false;
        if (new java.io.File(dir, "experts_q2.bin").exists()) return true;
        return new java.io.File(dir).getUsableSpace() >= PACK_FREE_BYTES;
    }

    /**
     * The engine's session holds MAX_CTX tokens, prompt and reply together. Since engine bb382e568 a reply may ask
     * for up to MAX_CTX tokens and the engine writes at most what is left after the prompt (ctx_room in
     * vk_android_chat.zig); before it the cap was 2048, and a Canvas page that thought out loud was cut off at 2048
     * (S26, 14 Dec 2026). The prompt still gets room as if the reply were REPLY_ROOM, so a long chat is trimmed the
     * same as before and a short prompt leaves the reply more room. On the S26 Ultra the bench's peak PSS was
     * 5,415,595 KB with a 4096-token session against 5,488,030 KB with 2048 (13 Dec 2026, logs read). Speed with the
     * larger session is not measured yet.
     */
    // The engine refuses a reply limit over 2048 (VK_CHAT_ERROR InvalidSteps), so Canvas asks for 2048: with 4096 every
    // Canvas message failed with "Engine error" on the Fold8 (16 Dec 2026, CLI run with the same settings).
    // Since then the engine takes any limit up to the session (vk_android_chat.zig) and stops when the session is full.
    // 3072: Qwen4's Tetris in Exact mode was cut at 2048 inside its last touch handler (RedMagic, 22 Dec 2026).
    static final int MAX_CTX = 4096, REPLY_ROOM = 2048, MAX_REPLY = 3072;
    /** The longest prompt the app sends, whatever the session has room for: a longer one only makes the wait longer. */
    private static final int PROMPT_CAP = 1792;

    /** Prompt tokens that fit next to a reply of this length (at most REPLY_ROOM counted); 64 spare for the template. */
    static int promptBudget(int replyTokens) {
        return Math.min(PROMPT_CAP, MAX_CTX - Math.min(replyTokens, REPLY_ROOM)) - 64;
    }

    static boolean npuChipKnown() {
        return android.os.Build.VERSION.SDK_INT >= 31 && ("SM8850".equals(android.os.Build.SOC_MODEL) || "SM8975".equals(android.os.Build.SOC_MODEL));
    }

    private static int automaticCache = -1;

    /** Once per run: a changed value makes the engine load again. */
    private static synchronized int automaticCacheMb(Context c) {
        if (automaticCache < 0) {
            android.app.ActivityManager.MemoryInfo mem = new android.app.ActivityManager.MemoryInfo();
            ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mem);
            automaticCache = automaticCacheMb(android.os.Build.MANUFACTURER, mem.totalMem >> 20, mem.availMem >> 20);
            android.util.Log.i("LF-F2F", "expert cache " + automaticCache + " MB, free " + (mem.availMem >> 20) + " MB");
        }
        return automaticCache;
    }

    /**
     * nubia (RedMagic) and ZTE: their system closes any app over 3,500 MB (3,584,000 KB), whatever is free, unless the
     * person locks it in the recent apps. Four of four runs with larger caches were closed on the RedMagic NX819J, 21
     * Dec 2026. The rest of the app takes about 1,800 MB beside the cache.
     * 16 GB phones: 4608 MB, as in 0.7. The engine's own choice went up to 7680 MB, which left the RedMagic 730 MB.
     */
    static int automaticCacheMb(String maker, long totalMb, long availMb) {
        int cap = "nubia".equalsIgnoreCase(maker) || "ZTE".equalsIgnoreCase(maker) ? 1536 : totalMb >= 13_500 ? 4608 : 3072;
        return (int) Math.max(512, Math.min(cap, availMb - 2200));
    }

    /**
     * The most the engine may use for a prompt's start. With the draft head, which this app builds, Qwen4 needs 123 MB
     * whatever the length, plus 22 KB a token: 160 MB holds some 1,700 tokens, and below 124 MB nothing is ever saved.
     */
    static final int SAVED_START_MB = 160;
    /** What should stay free with all of it in use. */
    private static final int SAVED_START_LEFT_MB = 928;
    /** The last answer of savedStartMb. */
    private static int savedStart;

    /**
     * How much memory the engine may use to keep the start of a prompt as read (its system messages, with a tool list in
     * them) for the next question that starts the same; 0 keeps nothing and frees what is kept. Asked before every run.
     * {@code before}: the last answer. What is kept is no longer free memory, so it needs less of that than a new start:
     * with one limit for both, a start could be freed because it had been saved, before it was ever used. (When there was
     * nothing to save until now, one run may go below what should stay free. The next one then frees it.)
     * nubia and ZTE: nothing, the expert cache already takes the app close to where their system closes it.
     */
    static int savedStartMb(String maker, long availMb, boolean lowMemory, int before) {
        boolean tight = "nubia".equalsIgnoreCase(maker) || "ZTE".equalsIgnoreCase(maker);
        long needed = SAVED_START_LEFT_MB + (before > 0 ? 0 : SAVED_START_MB);
        return tight || lowMemory || availMb < needed ? 0 : SAVED_START_MB;
    }

    private static synchronized int savedStartMb(Context c) {
        if (!ModelSpec.current(c).isQwen4()) return savedStart = 0;
        android.app.ActivityManager.MemoryInfo mem = new android.app.ActivityManager.MemoryInfo();
        ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mem);
        return savedStart = savedStartMb(android.os.Build.MANUFACTURER, mem.availMem >> 20, mem.lowMemory, savedStart);
    }

    static synchronized void apply(Context c, boolean fastMode, int maxTokens) {
        // The NPU library is built for Hexagon v81 (Snapdragon 8 Elite Gen 5, SM8850), the only chip it was run on
        // (S26 Ultra, Fold8). Other Snapdragons read the prompt on the GPU. A Fold7 (SM8750, Hexagon v79) crashed
        // on its first message with 0.4.4 (report on X, 13 Dec 2026; cause not measured).
        boolean npu = fastMode && npuChipKnown();
        // Null: unset, which leaves the engine's default.
        Map<String, String> env = new LinkedHashMap<>();
        try {
            env.put("TF_VK_MAX_CTX", String.valueOf(MAX_CTX));
            env.put("TF_VK_CHAT_MAX_TOKENS", String.valueOf(maxTokens));
            env.put("TF_VK_EXP_Q2", fastMode ? "1" : "0");
            env.put("TF_VK_HMX_PREFILL", npu ? "1" : "0");
            // 512-token chunks (the engine's cap). S26 Ultra bench, engine 9e9809a24, 551-token prompt, three
            // alternating pairs on 13 Dec 2026: 61.74, 63.22, 63.52 tok/s against 54.74, 59.15, 57.95 with 256-token
            // chunks, the same tokens, the same peak memory (5.24 to 5.33 GB); writing after it 13.71 against 11.27
            // (128 tokens, one pair). Those runs had packed experts on. The Fold8 was only measured at 256 (28.9
            // tok/s against 21.1 at 128, 12 Dec 2026).
            // 1024-token chunks (the engine's cap since 0473022a4), and from engine 64e7633a9 the NPU and the GPU work
            // on neighbouring 128-token stripes at the same time (on in the engine by default). S26 Ultra bench,
            // 551-token prompt, three alternating pairs on 13 Dec 2026: 100.86, 99.42, 99.67 tok/s against 77.66,
            // 78.68, 76.24 with 512-token chunks on c9848cccc, the same 32 answer tokens; peak memory 5.69 to 5.81 GB
            // against 5.54 to 5.72 GB. Not measured on the Fold8.
            env.put("TF_VK_PREFILL_CHUNK", npu ? "1024" : "0");
            env.put("TF_VK_PREFILL_MOE_MB", fastMode ? "1" : "0");
            // The other batched prompt kernels (attention, GDN, HC) with the ping-pong overlap, Fast mode only. With
            // them and the NPU the S26 Ultra's bench read the 551-token prompt at 56.26 and 59.19 tok/s, the same 32
            // answer tokens as before (engine 9e9809a24, 13 Dec 2026; that bench also had packed experts on).
            env.put("TF_VK_PREFILL_MB", fastMode ? "1" : "0");
            // Packed experts: the engine writes experts_q2.bin, 10.4 GB, into the model folder on first use, and
            // reads the model files as before when it cannot.
            if (fastMode && packOn(c)) env.put("TF_VK_Q2_PACK", "1");
            else env.put("TF_VK_Q2_PACK", null);
            // Expert cache size from Settings (0 = the engine picks from free memory). Changing it reloads the engine
            // on the next turn. From olekslev's PR #1.
            int cacheMb = prefs(c).getInt("expert_cache_mb", 0);
            // Automatic leaves 1.2 GB: with the face on screen and speech running too, a 12 GB Fold8 ran out and Android
            // closed the app in the middle of a talk (16 Dec 2026, LOW_MEMORY).
            if (cacheMb == 0) cacheMb = automaticCacheMb(c);
            if (cacheMb >= 256) env.put("TF_VK_CACHE_MB", String.valueOf(cacheMb));
            else env.put("TF_VK_CACHE_MB", null);
            // The saved prompt start is Vernon Stinebaker's (TensorFold PR #7). Changing the size does not reload the
            // engine. An engine without the switch ignores it, and with it the engine saves only while it reads prompts
            // in chunks (TF_VK_PREFILL_CHUNK above).
            env.put("TF_VK_PREFIX_CACHE_MB", String.valueOf(savedStartMb(c)));
            if ((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0)
                TrialSwitches.apply(env, trialSwitches(new java.io.File(c.getFilesDir(), "engine.env")), TRIED);
            for (Map.Entry<String, String> e : env.entrySet()) {
                if (e.getValue() == null) Os.unsetenv(e.getKey());
                else Os.setenv(e.getKey(), e.getValue(), true);
            }
            // The NPU looks for its kernel library in the app's own native library folder first.
            Os.setenv("ADSP_LIBRARY_PATH", c.getApplicationInfo().nativeLibraryDir
                    + ";/vendor/lib/rfsa/dsp/sdk;/vendor/lib/rfsa/adsp", true);
        } catch (Exception ignored) {
            // A switch that cannot be set leaves the engine's default.
        }
    }

    /** The switches engine.env changed last time. */
    private static final Set<String> TRIED = new HashSet<>();

    /** Debuggable builds only: engine switches a tester wants to try, from a file in the app's private folder. */
    private static Map<String, String> trialSwitches(java.io.File f) {
        Map<String, String> tried = new LinkedHashMap<>();
        if (!f.isFile() || f.length() > 8192) return tried;
        try {
            tried = TrialSwitches.parse(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (java.io.IOException | SecurityException e) {
            android.util.Log.w("TensorFold", "engine.env not read: " + e);
        }
        for (Map.Entry<String, String> e : tried.entrySet())
            android.util.Log.i("TensorFold", "engine.env: " + e.getKey() + "=" + e.getValue());
        return tried;
    }

    /**
     * The engine has room for one saved start. While this is on it neither saves nor uses one, and the one it has stays.
     * Only for the holder of the engine (EngineBridge), who turns it off again. The app has no other use for the switch.
     */
    static void leaveSavedStart(boolean on) {
        try {
            if (on) Os.setenv("TF_VK_DISABLE_PREFIX_REUSE", "1", true);
            else Os.unsetenv("TF_VK_DISABLE_PREFIX_REUSE");
        } catch (Exception ignored) {
            // The list is read again next time.
        }
    }
}
