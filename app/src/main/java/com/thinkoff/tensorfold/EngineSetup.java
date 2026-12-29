package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;
import android.system.Os;

/**
 * The engine's switches, set from the app's settings before a generation. Shared by the chat (ChatActivity) and
 * connected apps (ConnectServer), which can run in a process where the chat screen was never opened.
 */
final class EngineSetup {
    private EngineSetup() {}

    static final String MODE_KEY = "qwen4_decode_mode";
    static final String[] MODE_NAMES = {"Adaptive", "Performance", "Maximum fidelity"};
    static final String[] MODE_VALUES = {"adaptive", "performance", "fidelity"};

    static int modeIndex(String value, boolean previousBeta) {
        for (int i=0; i<MODE_VALUES.length; i++) if (MODE_VALUES[i].equals(value)) return i;
        return previousBeta ? 0 : 2;
    }

    static int mode(Context c) {
        SharedPreferences settings = prefs(c);
        return modeIndex(settings.getString(MODE_KEY,null), settings.getBoolean("beta_optimizations",true));
    }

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

    private static final String PROCESS_ID = java.util.UUID.randomUUID().toString();

    static boolean gpuChecked(Context c) {
        String key = gpuCheckKey(c);
        SharedPreferences p = prefs(c);
        return "ok".equals(p.getString(key, null)) || p.getBoolean(overrideFor(key), false);
    }

    // Bump when the test input, expected answer or validation algorithm changes.
    static String validationKey(String runtime, String firmware, String driver, String model,
                                boolean fast, boolean npu, int mode, String process) {
        boolean known = runtime.matches("[a-f0-9]{64}") && firmware != null && !firmware.trim().isEmpty()
                && !"unknown".equalsIgnoreCase(firmware) && driver != null
                && driver.contains(", OpenGL ES ") && !driver.contains("null");
        String identity = String.join("\n", runtime, firmware, driver, model, Boolean.toString(fast),
                Boolean.toString(npu), Integer.toString(mode), known ? "" : process);
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "gpu_check_v2@" + new java.math.BigInteger(1, hash).toString(16);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static String gpuCheckKey(Context c) {
        boolean fast = fastModeOn(c);
        return validationKey(BuildConfig.GPU_RUNTIME_ID, android.os.Build.FINGERPRINT, GpuInfo.describe(),
                ModelSpec.current(c).id, fast, fast && npuChipKnown(), mode(c), PROCESS_ID);
    }

    static String overrideFor(String key) {
        return key + "_override";
    }

    static String gpuOverrideKey(Context c) {
        return overrideFor(gpuCheckKey(c));
    }

    static String gpuGateMessage(Context c) {
        String result = prefs(c).getString(gpuCheckKey(c), null);
        if ("fail".equals(result) || "crash".equals(result))
            return "GPU validation failed for the selected model. Open LocalFrontier to review the result or select another model.";
        if (ServerMode.on(c))
            return "Open LocalFrontier and wait for automatic GPU validation. If interrupted, retry in chat.";
        return "GPU validation is required for this model and runtime. Ask one question in LocalFrontier first.";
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
    // Chat defaults stay on the old 4K session. Coder mode uses the full 64K session unless Settings override it.
    // The native Android entry point accepts reply limits up to this 16K room.
    static final int MAX_CTX = 65536, REPLY_ROOM = 16384, MAX_REPLY = 16384;
    /** The longest coder prompt the app sends, whatever the session has room for. */
    static final int PROMPT_CAP = ChatOptions.CODER_PROMPT;

    static final String DENSE_CONTEXT_PREF = "dense_context_tokens";
    static final int DEFAULT_DENSE_CONTEXT = 4096;
    static final int[] DENSE_CONTEXT_CHOICES = {DEFAULT_DENSE_CONTEXT};
    static final String[] DENSE_CONTEXT_LABELS = {"4K"};

    static int denseContextIndex(int tokens) {
        for (int i = 0; i < DENSE_CONTEXT_CHOICES.length; i++)
            if (DENSE_CONTEXT_CHOICES[i] == tokens) return i;
        return 0;
    }

    static int denseContextTokens(Context c) {
        int saved = prefs(c).getInt(DENSE_CONTEXT_PREF, DEFAULT_DENSE_CONTEXT);
        return DENSE_CONTEXT_CHOICES[denseContextIndex(saved)];
    }

    static boolean coderMode(Context c) {
        return ModelSpec.current(c).isQwen4() && prefs(c).getBoolean("coder_mode", false);
    }

    /** Qwen4's template defaults to high. Other models stay off until the user turns thinking on. */
    static String defaultEffort(Context c) {
        if (ModelSpec.current(c) == ModelSpec.INKLING2_EXL3) return "Off";
        return ModelSpec.current(c).isQwen4() ? "High" : "Off";
    }

    static String effort(Context c) {
        return effort(c, coderMode(c));
    }

    static String effort(Context c, boolean coder) {
        String fallback = defaultEffort(c);
        String key = "reasoning." + ModelSpec.current(c).id + (coder ? ".coder" : ".chat");
        String value = prefs(c).getString(key, fallback);
        if ("Off".equals(value) || "Low".equals(value) || "High".equals(value) || "XHigh".equals(value)
                || "On".equals(value)) return value;
        return fallback;
    }

    static int contextTokens(Context c) {
        if (ModelSpec.current(c).usesDenseContext()) return denseContextTokens(c);
        return ChatOptions.read(prefs(c), coderMode(c)).context;
    }

    /** Dense trials reserve one quarter of their selected context for the answer, capped by the normal reply limit. */
    static int replyLimit(Context c, int requested) {
        if (ModelSpec.current(c).usesDenseContext())
            return replyLimitFor(true, contextTokens(c), requested);
        return Math.max(1, Math.min(requested, ChatOptions.read(prefs(c), coderMode(c)).replyLimit()));
    }

    /** Canvas keeps the old 2K page room when chat reply is the short default. */
    static int canvasReplyLimit(Context c) {
        int configured = replyLimit(c, MAX_REPLY);
        if (coderMode(c) || ModelSpec.current(c).usesDenseContext()) return configured;
        return Math.max(configured, Math.min(2048, Math.max(1, contextTokens(c) - ChatOptions.CHAT_MARGIN)));
    }

    static int replyLimitFor(boolean dense, int context, int requested) {
        int ceiling = dense ? Math.min(MAX_REPLY, Math.max(256, context / 4)) : MAX_REPLY;
        return Math.max(1, Math.min(requested, ceiling));
    }

    /** Prompt tokens fit beside the reserved reply; keep 256 tokens for template expansion. */
    static int promptBudget(Context c, int replyTokens) {
        if (ModelSpec.current(c).usesDenseContext()) {
            int context = contextTokens(c);
            int replyRoom = Math.min(MAX_REPLY, Math.max(256, context / 4));
            return promptBudgetFor(context, replyTokens, replyRoom);
        }
        return ChatOptions.read(prefs(c), coderMode(c)).promptBudget(replyTokens);
    }

    static int promptBudgetFor(int context, int replyTokens, int replyRoom) {
        int requested = Math.max(1, Math.min(replyTokens, replyRoom));
        return Math.max(0, Math.min(PROMPT_CAP, context - requested) - ChatOptions.MARGIN);
    }

    static boolean npuChipKnown() {
        return android.os.Build.VERSION.SDK_INT >= 31 && ("SM8850".equals(android.os.Build.SOC_MODEL) || "SM8975".equals(android.os.Build.SOC_MODEL));
    }

    private static int automaticCache = -1;

    // Bound subsequent automatic allocations for this process only.
    static synchronized void reduceAutomaticCache() {
        automaticCache = automaticCache <= 0 ? 1024 : Math.max(512, automaticCache / 2);
    }

    /** Once per run: a changed value makes the engine load again. */
    private static synchronized int automaticCacheMb(Context c) {
        if (automaticCache < 0) {
            android.app.ActivityManager.MemoryInfo mem = new android.app.ActivityManager.MemoryInfo();
            ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mem);
            automaticCache = automaticCacheMb(android.os.Build.MANUFACTURER, mem.totalMem >> 20, mem.availMem >> 20);
            if (npuChipKnown() && automaticCache > 0) automaticCache = Math.min(1024, automaticCache);
            android.util.Log.i("LF-F2F", "expert cache " + automaticCache + " MB, free " + (mem.availMem >> 20) + " MB");
        }
        return automaticCache;
    }

    static final int HOT_MIB = 512;
    static int expertBudget(int setting, boolean sharedModel, int automatic) {
        if (setting != 0) return setting;
        return sharedModel ? HOT_MIB : automatic;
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

    static void apply(Context c, boolean fastMode, int maxTokens) {
        apply(c, fastMode, maxTokens, null);
    }

    static void apply(Context c, boolean fastMode, int maxTokens, ChatOptions profile) {
        // The NPU library is built for Hexagon v81 (Snapdragon 8 Elite Gen 5, SM8850), the only chip it was run on
        // (S26 Ultra, Fold8). Other Snapdragons read the prompt on the GPU. A Fold7 (SM8750, Hexagon v79) crashed
        // on its first message with 0.4.4 (report on X, 13 Dec 2026; cause not measured).
        boolean npu = fastMode && npuChipKnown();
        try {
            EngineBridge.diagnostics(c, prefs(c).getBoolean("diagnostics", false));
            Os.setenv("TF_LF_BETA", MODE_VALUES[mode(c)], true);
            Os.setenv("TF_VK_MAX_CTX", String.valueOf(profile == null ? contextTokens(c) : profile.context), true);
            ModelSpec current = ModelSpec.current(c);
            if (current.usesDenseContext())
                Os.setenv("TF_VK_DENSE_MAX_CTX", String.valueOf(denseContextTokens(c)), true);
            else
                Os.unsetenv("TF_VK_DENSE_MAX_CTX");
            Os.setenv("TF_VK_CHAT_MAX_TOKENS", String.valueOf(profile == null ? replyLimit(c, maxTokens) : Math.min(maxTokens, profile.replyLimit())), true);
            Os.setenv("TF_VK_EXP_Q2", fastMode ? "1" : "0", true);
            Os.setenv("TF_VK_HMX_PREFILL", npu ? "1" : "0", true);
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
            Os.setenv("TF_VK_PREFILL_CHUNK", npu ? "1024" : "0", true);
            Os.setenv("TF_VK_PREFILL_MOE_MB", fastMode ? "1" : "0", true);
            // The other batched prompt kernels (attention, GDN, HC) with the ping-pong overlap, Fast mode only. With
            // them and the NPU the S26 Ultra's bench read the 551-token prompt at 56.26 and 59.19 tok/s, the same 32
            // answer tokens as before (engine 9e9809a24, 13 Dec 2026; that bench also had packed experts on).
            Os.setenv("TF_VK_PREFILL_MB", fastMode ? "1" : "0", true);
            // Packed experts: the engine writes experts_q2.bin, 10.4 GB, into the model folder on first use, and
            // reads the model files as before when it cannot.
            if (fastMode && packOn(c)) Os.setenv("TF_VK_Q2_PACK", "1", true);
            else Os.unsetenv("TF_VK_Q2_PACK");
            // Expert cache size from Settings (0 = the engine picks from free memory). Changing it reloads the engine
            // on the next turn. From olekslev's PR #1.
            boolean sharedModel = npu && ModelSpec.current(c) == ModelSpec.QWEN4;
            boolean competing = sharedModel && !PhoneLab.active.get() &&
                    (ServerMode.on(c) || !ConnectGrants.packages(c).isEmpty());
            Os.setenv("TF_LF_SLICE", competing ? "1" : "0", true);
            Os.setenv("TF_LF_SHARED", sharedModel ? "on" : "single", true);
            int cacheMb = prefs(c).getInt("expert_cache_mb", 0);
            // Automatic leaves 1.2 GB: with the face on screen and speech running too, a 12 GB Fold8 ran out and Android
            // closed the app in the middle of a talk (16 Dec 2026, LOW_MEMORY).
            int automatic = cacheMb == 0 && !sharedModel ? automaticCacheMb(c) : 0;
            if (cacheMb == 0 && prefs(c).getBoolean("expert_cache_memory_saver", false) && automatic > 0)
                automatic = Math.max(512, automatic - 1024);
            cacheMb = expertBudget(cacheMb, sharedModel, automatic);
            if (cacheMb >= 256) Os.setenv("TF_VK_CACHE_MB", String.valueOf(cacheMb), true);
            else Os.unsetenv("TF_VK_CACHE_MB");
            // The NPU looks for its kernel library in the app's own native library folder first.
            Os.setenv("ADSP_LIBRARY_PATH", c.getApplicationInfo().nativeLibraryDir
                    + ";/vendor/lib/rfsa/dsp/sdk;/vendor/lib/rfsa/adsp", true);
        } catch (Exception ignored) {
            // A switch that cannot be set leaves the engine's default.
        }
    }
}
