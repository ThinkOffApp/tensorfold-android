package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;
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
     * Whether Fast Mode uses packed experts (the engine's experts_q2.bin, 10.4 GB, see packDir). On unless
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
        if (new java.io.File(dir, PACK_FILE).exists()) return true;
        java.io.File inside = packDir(c, ModelSpec.current(c));
        if (new java.io.File(inside, PACK_FILE).exists()) return true;
        return c.getNoBackupFilesDir().getUsableSpace() >= PACK_FREE_BYTES;
    }

    static final String PACK_FILE = "experts_q2.bin";

    /**
     * Where a model's packed experts are kept: the app's internal storage. The model's own folder is on shared
     * storage, which goes through FUSE, and on the RedMagic NX819J direct reads return zeros there. The same two
     * questions ran at 20.4 and 16.5 tok/s with the file on internal storage against 17.2 and 14.4 (22 Dec 2026,
     * engine run over adb).
     */
    static java.io.File packDir(Context c, ModelSpec m) {
        return new java.io.File(new java.io.File(c.getNoBackupFilesDir(), "packs"), m.dirName);
    }

    /** Use internal storage, unless only the old place has the file and there is no room to make it again. */
    static boolean packInside(boolean insideHasIt, boolean oldPlaceHasIt, long freeBytes) {
        return insideHasIt || !oldPlaceHasIt || freeBytes >= PACK_FREE_BYTES;
    }

    /**
     * The folder the engine gets for the packed file. A file from an earlier version stays until a reply has come from
     * the one on internal storage ({@link #dropOldPack}).
     */
    private static java.io.File choosePackDir(Context c, ModelSpec m) {
        java.io.File inside = packDir(c, m), old = m.dir(c);
        boolean has = new java.io.File(inside, PACK_FILE).exists();
        java.io.File oldFile = old == null ? null : new java.io.File(old, PACK_FILE);
        if (has) return inside;
        inside.mkdirs();
        if (!inside.isDirectory()) return old;
        return packInside(false, oldFile != null && oldFile.exists(), inside.getUsableSpace()) ? inside : old;
    }

    /** True when the older packed file may go: the engine is reading the new one, and that is whole. */
    static boolean oldPackDone(boolean newInUse, long insideBytes, long oldBytes) {
        return newInUse && oldBytes > 0 && insideBytes == oldBytes;
    }

    /**
     * True when this process has the file open. The engine keeps the packed file open only after its size, header and
     * signature were right, or after it wrote the file again; without one it answers from the model's own files.
     */
    static boolean isOpen(java.io.File file) {
        java.io.File[] open = new java.io.File("/proc/self/fd").listFiles();
        if (open == null) return false;
        try {
            String wanted = file.getCanonicalPath();
            for (java.io.File fd : open) {
                try {
                    if (wanted.equals(fd.getCanonicalPath())) return true;
                } catch (java.io.IOException gone) {
                    // Closed since the list was made.
                }
            }
        } catch (java.io.IOException e) {
            return false;
        }
        return false;
    }

    /**
     * Called at the first word of a reply: the engine has then opened the packed file on internal storage or given it
     * up. Only when it is in use can the copy an earlier version left in the model folder go.
     */
    static void dropOldPack(Context c) {
        ModelSpec m = ModelSpec.current(c);
        java.io.File dir = m.dir(c);
        if (dir == null || !packDir(c, m).getAbsolutePath().equals(System.getenv("TF_VK_Q2_PACK_DIR"))) return;
        java.io.File old = new java.io.File(dir, PACK_FILE), inside = new java.io.File(packDir(c, m), PACK_FILE);
        if (!old.exists()) return;
        boolean done = oldPackDone(isOpen(inside), inside.length(), old.length());
        android.util.Log.i("TensorFold", done ? "the new packed file is in use: the old one goes" : "the new packed file is not in use: the old one stays");
        if (done && ModelDownloader.acquireStore()) {
            try {
                if (!ModelStore.referencedByVariant(c, old) && !isOpen(old)) old.delete();
            } catch (java.io.IOException unavailable) {
                android.util.Log.w("TensorFold", "Keeping legacy pack until model maps are readable");
            } finally {
                ModelDownloader.releaseStore();
            }
        }
    }

    /** Deletes a model's packed experts, in both places. */
    static void deletePack(Context c, ModelSpec m) {
        if (m.isQwen4()) return; // ModelStore previews and revalidates both locations.
        for (java.io.File d : new java.io.File[] {packDir(c, m), m.dir(c)}) {
            if (d == null) continue;
            new java.io.File(d, PACK_FILE).delete();
            new java.io.File(d, PACK_FILE + ".tmp").delete();
        }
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

    /**
     * Whether the engine reuses what it read after a stop in the middle of a reply. The bundled one does not with its draft
     * head: the head is one token ahead then, and the whole prompt is read again (about 740 tokens), which takes longer
     * than most notes to their end (22 to 260 tokens, 31 Dec 2026). True from engine 744024ab2 on: a note is then
     * stopped at its first sentence (ChatActivity.generate).
     */
    static final boolean STOP_KEEPS_PROMPT = false;

    static boolean npuChipKnown() {
        return android.os.Build.VERSION.SDK_INT >= 31 && ("SM8850".equals(android.os.Build.SOC_MODEL) || "SM8975".equals(android.os.Build.SOC_MODEL));
    }

    private static boolean gen3() {
        return android.os.Build.VERSION.SDK_INT >= 31 && "SM8650".equals(android.os.Build.SOC_MODEL);
    }

    private static final int[] automaticCache = {-1, -1};

    static synchronized void reduceAutomaticCache() {
        for (int i = 0; i < automaticCache.length; i++) {
            int mb = automaticCache[i];
            automaticCache[i] = mb <= 0 ? 1024 : Math.max(512, mb / 2);
        }
    }

    /**
     * Once per run, for both kinds (givesBack or not) from the same look at the free memory: a changed value makes the
     * engine load again, and measured later, with an engine loaded, the other kind got the smallest cache.
     */
    private static synchronized int automaticCacheMb(Context c, boolean givesBack) {
        int kind = givesBack ? 1 : 0;
        if (automaticCache[kind] < 0) {
            android.app.ActivityManager.MemoryInfo mem = new android.app.ActivityManager.MemoryInfo();
            ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mem);
            for (int k = 0; k < 2; k++) {
                if (automaticCache[k] >= 0) continue;
                automaticCache[k] = automaticCacheMb(android.os.Build.MANUFACTURER, mem.totalMem >> 20, mem.availMem >> 20, k == 1);
                if (npuChipKnown() && k == 0) automaticCache[k] = Math.min(1024, automaticCache[k]);
            }
            android.util.Log.i("LF-F2F", "expert cache " + automaticCache[kind] + " MB, free " + (mem.availMem >> 20) + " MB");
        }
        return automaticCache[kind];
    }

    static final int HOT_MIB = 512;
    static int expertBudget(int setting, boolean sharedModel, int automatic) {
        if (setting != 0) return setting;
        return sharedModel ? HOT_MIB : automatic;
    }

    /**
     * nubia (RedMagic) and ZTE: their system closes any app over 3,500 MB (3,584,000 KB) that has left the screen, whatever
     * is free and also when it is locked in the recent apps. With an engine that gives memory back (givesBack, see
     * FrontMemory) they get the same cache as other phones; without it a small one. Four of four runs with larger caches were closed on the RedMagic NX819J, 21
     * Dec 2026. The rest of the app takes 1,870 to 2,000 MB beside the cache: with 1536 MB the app had 3,530 MB and was
     * closed in the background, with 1280 MB it stayed at 3,148 to 3,208 MB (measured on the REDMAGIC 12 Pro, 25 Dec 2026).
     * 16 GB phones: 4608 MB, as in 0.7. The engine's own choice went up to 7680 MB, which left the RedMagic 730 MB.
     */
    static int automaticCacheMb(String maker, long totalMb, long availMb, boolean givesBack) {
        int cap = FrontMemory.needed(maker) && !givesBack ? 1280 : totalMb >= 13_500 ? 4608 : 3072;
        return (int) Math.max(512, Math.min(cap, availMb - 2200));
    }

    /** A size typed in Settings counts as typed, except where it could not be given back and the phone would close the app. */
    static int typedCacheMb(String maker, int typedMb, boolean givesBack) {
        return FrontMemory.needed(maker) && !givesBack ? Math.min(typedMb, 1280) : typedMb;
    }

    /** Only the Qwen4 engine in Fast Mode can give its cache back: Exact Mode and the other models stay small there. */
    static boolean givesBack(boolean works, boolean qwen4, boolean fastMode) { return works && qwen4 && fastMode; }

    /**
     * What the engine keeps of a prompt's start: 65 MB and 22 KB a token, and it keeps two (engine 79992f1dc). Two of
     * Connect's largest, about 1,700 tokens each, take 205 MB.
     */
    static final int SAVED_STARTS_MB = 205;
    /** What should stay free with all of it in use. */
    private static final int SAVED_STARTS_LEFT_MB = 928;
    private static boolean savingStarts;

    /**
     * Whether the engine may keep the start of a prompt as read. Asked before every run; "no" frees what is kept.
     * {@code before}: the last answer. What is kept is no longer free memory, so it needs less of that than a new start:
     * with one limit for both, a start could be freed because it had been saved, before it was ever used.
     * nubia and ZTE: never, behind another app the cache already takes the app close to where their system closes it.
     */
    static boolean savedStarts(String maker, long availMb, boolean lowMemory, boolean before) {
        return !FrontMemory.needed(maker) && !lowMemory && availMb >= SAVED_STARTS_LEFT_MB + (before ? 0 : SAVED_STARTS_MB);
    }

    private static boolean savedStarts(Context c) {
        if (!ModelSpec.current(c).isQwen4()) return savingStarts = false;
        android.app.ActivityManager.MemoryInfo mem = new android.app.ActivityManager.MemoryInfo();
        ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mem);
        return savingStarts = savedStarts(android.os.Build.MANUFACTURER, mem.availMem >> 20, mem.lowMemory, savingStarts);
    }

    static final String PREF_CONNECT_MAX_CTX = "connect_max_ctx";

    static int[] allowedConnectContexts(long totalMb, boolean isQwen4) {
        if (!isQwen4 || totalMb < 10_000) return new int[]{4096};
        if (totalMb < 14_000) return new int[]{4096, 8192};
        return new int[]{4096, 8192, 12288, 16384};
    }

    private static long totalRamMb(Context c) {
        android.app.ActivityManager.MemoryInfo mem = new android.app.ActivityManager.MemoryInfo();
        ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mem);
        return mem.totalMem >> 20;
    }

    static int[] allowedConnectContexts(Context c) {
        return allowedConnectContexts(totalRamMb(c), ModelSpec.current(c).isQwen4());
    }

    /** Connect Chat can opt into a RAM-sized window without changing local Chat or Coder. */
    static ChatOptions connectOptions(Context c, boolean coder) {
        ChatOptions options = ChatOptions.read(prefs(c), coder);
        if (coder || !ModelSpec.current(c).isQwen4()) return options;
        int saved = prefs(c).getInt(PREF_CONNECT_MAX_CTX, 0);
        if (saved != 0) options.applyServerWindow(saved, allowedConnectContexts(c));
        return options;
    }

    static void apply(Context c, boolean fastMode, int maxTokens) {
        apply(c, fastMode, maxTokens, null);
    }

    /** An explicit window for document reading; everything else uses the same configuration path. */
    static void apply(Context c, boolean fastMode, int maxTokens, int maxCtx) {
        apply(c, fastMode, maxTokens, null, Integer.valueOf(maxCtx));
    }

    static synchronized void apply(Context c, boolean fastMode, int maxTokens, ChatOptions profile) {
        apply(c, fastMode, maxTokens, profile, null);
    }

    private static synchronized void apply(Context c, boolean fastMode, int maxTokens, ChatOptions profile, Integer explicitContext) {
        android.content.Context app = c.getApplicationContext();
        if (app instanceof android.app.Application) FrontMemory.install((android.app.Application) app, true);
        boolean givesBack = givesBack(FrontMemory.works(), ModelSpec.current(c).isQwen4(), fastMode);
        // The NPU library is built for Hexagon v81 (Snapdragon 8 Elite Gen 5, SM8850), the only chip it was run on
        // (S26 Ultra, Fold8). Other Snapdragons read the prompt on the GPU. A Fold7 (SM8750, Hexagon v79) crashed
        // on its first message with 0.4.4 (report on X, 13 Dec 2026; cause not measured).
        boolean npu = fastMode && npuChipKnown();
        // Null: unset, which leaves the engine's default.
        Map<String, String> env = new LinkedHashMap<>();
        try {
            EngineBridge.diagnostics(c, prefs(c).getBoolean("diagnostics", false));
            env.put("TF_LF_BETA", MODE_VALUES[mode(c)]);
            env.put("TF_VK_MAX_CTX", String.valueOf(explicitContext != null ? explicitContext : profile == null ? contextTokens(c) : profile.context));
            ModelSpec current = ModelSpec.current(c);
            if (current.usesDenseContext())
                env.put("TF_VK_DENSE_MAX_CTX", String.valueOf(denseContextTokens(c)));
            else
                env.put("TF_VK_DENSE_MAX_CTX", null);
            env.put("TF_VK_CHAT_MAX_TOKENS", String.valueOf(explicitContext != null ? maxTokens : profile == null ? replyLimit(c, maxTokens) : Math.min(maxTokens, profile.replyLimit())));
            env.put("TF_VK_EXP_Q2", fastMode ? "1" : "0");
            env.put("TF_VK_HMX_PREFILL", npu ? "1" : "0");
            env.put("TF_VK_DEV_ZERO_PLE_NAN", BuildConfig.DEBUG && prefs(c).getBoolean("dev_zero_ple_nan", false) ? "1" : null);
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
            // Snapdragon 8 Gen 3 reads on the GPU in 256-token chunks: 103 s against 225 s to the first word of a
            // 541-token prompt (S24 Ultra, one run each, 26 Dec 2026). 1024 fails there (VkSubmitFailed); Exact is untried.
            env.put("TF_VK_PREFILL_CHUNK", npu ? "1024" : fastMode && gen3() ? "256" : "0");
            env.put("TF_VK_PREFILL_MOE_MB", fastMode ? "1" : "0");
            // The other batched prompt kernels (attention, GDN, HC) with the ping-pong overlap, Fast mode only. With
            // them and the NPU the S26 Ultra's bench read the 551-token prompt at 56.26 and 59.19 tok/s, the same 32
            // answer tokens as before (engine 9e9809a24, 13 Dec 2026; that bench also had packed experts on).
            env.put("TF_VK_PREFILL_MB", fastMode ? "1" : "0");
            // Packed experts: the engine writes experts_q2.bin, 10.4 GB, into this folder on first use, and reads the
            // model files as before when it cannot.
            java.io.File pack = fastMode && packOn(c) ? choosePackDir(c, ModelSpec.current(c)) : null;
            if (pack != null) {
                env.put("TF_VK_Q2_PACK_DIR", pack.getAbsolutePath());
                env.put("TF_VK_Q2_PACK", "1");
            } else {
                env.put("TF_VK_Q2_PACK", null);
                env.put("TF_VK_Q2_PACK_DIR", null);
            }
            // Poll for the GPU instead of sleeping until it is done. The same answers to the last bit (6 questions of 256
            // tokens on the RedMagic, 27 Dec 2026) and no warmer there: 45.2 C at the peak with and without, together with
            // the short word list below. Heat is not measured on other phones, so their release builds sleep as before.
            if (BuildConfig.DEBUG || FrontMemory.needed(android.os.Build.MANUFACTURER)) env.put("TF_VK_SPIN", "1");
            // The guesses search the word list with a short list first; every written word is still chosen from the full list.
            // On the RedMagic (28 Dec 2026, 6 questions of 256 tokens, on/off/off/on order): the same answers to the
            // last bit, 13.6 instead of 12.4 tok/s, no warmer. 1 would use the short list for the written words too, and
            // changed one word in 1,536.
            if (BuildConfig.DEBUG || FrontMemory.needed(android.os.Build.MANUFACTURER)) env.put("TF_VK_HEAD1B", "2");
            // Expert cache size from Settings (0 = the engine picks from free memory). Changing it reloads the engine
            // on the next turn. From olekslev's PR #1.
            boolean sharedModel = npu && ModelSpec.current(c).isQwen4();
            boolean competing = sharedModel && !PhoneLab.active.get() &&
                    (ServerMode.on(c) || !ConnectGrants.packages(c).isEmpty());
            Os.setenv("TF_LF_SLICE", competing ? "1" : "0", true);
            Os.setenv("TF_LF_SHARED", sharedModel ? "on" : "single", true);
            int cacheMb = prefs(c).getInt("expert_cache_mb", 0);
            // Automatic leaves 1.2 GB: with the face on screen and speech running too, a 12 GB Fold8 ran out and Android
            // closed the app in the middle of a talk (16 Dec 2026, LOW_MEMORY).
            int automatic = cacheMb == 0 && !sharedModel ? automaticCacheMb(c, givesBack) : 0;
            if (cacheMb == 0 && prefs(c).getBoolean("expert_cache_memory_saver", false) && automatic > 0)
                automatic = Math.max(512, automatic - 1024);
            cacheMb = expertBudget(cacheMb, sharedModel, automatic);
            cacheMb = typedCacheMb(android.os.Build.MANUFACTURER, cacheMb, givesBack);
            if (cacheMb >= 256) env.put("TF_VK_CACHE_MB", String.valueOf(cacheMb));
            else env.put("TF_VK_CACHE_MB", null);
            // The cache in four parts, so three can be given back. Only there: other phones keep the shaders they were tested with.
            if (givesBack) env.put("TF_VK_BG_BANKS", "1");
            else env.put("TF_VK_BG_BANKS", null);
            // Test builds only until its memory is measured in the app: the start of a prompt (Connect's list of functions,
            // the chat's own instructions) stays in memory as read, so the next question with the same start is read
            // much faster. Vernon Stinebaker proposed it for the engine (TensorFold PR #7).
            env.put("TF_VK_PREFIX_SAVE", BuildConfig.DEBUG && savedStarts(c) ? "1" : "0");
            if (BuildConfig.DEBUG)
                TrialSwitches.apply(env, trialSwitches(new java.io.File(c.getFilesDir(), "engine.env")), TRIED);
            for (Map.Entry<String, String> e : env.entrySet()) {
                if (e.getValue() == null) Os.unsetenv(e.getKey());
                else Os.setenv(e.getKey(), e.getValue(), true);
            }
            // The NPU looks for its kernel library in the app's own native library folder first.
            Os.setenv("ADSP_LIBRARY_PATH", c.getApplicationInfo().nativeLibraryDir
                    + ";/vendor/lib/rfsa/dsp/sdk;/vendor/lib/rfsa/adsp", true);
        } catch (Exception failure) {
            // A switch that cannot be set leaves the engine's default. Keep the cause visible when diagnosing a run.
            android.util.Log.e("TensorFold", "Could not apply native engine settings; engine defaults may be active", failure);
        }
    }

    /** The switches engine.env changed last time. */
    private static final Set<String> TRIED = new HashSet<>();

    /** Test builds only: engine switches to try, one TF_VK_NAME=value per line, in a file only this app can read. */
    private static Map<String, String> trialSwitches(java.io.File f) {
        Map<String, String> tried = new LinkedHashMap<>();
        if (!f.isFile()) return tried;
        java.util.List<String> leftOut = new java.util.ArrayList<>();
        try {
            if (f.length() > 8192) leftOut.add("the whole file: more than 8 KB");
            else tried = TrialSwitches.parse(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), leftOut);
        } catch (java.io.IOException | SecurityException e) {
            android.util.Log.w("TensorFold", "engine.env not read", e);
        }
        for (Map.Entry<String, String> e : tried.entrySet())
            android.util.Log.i("TensorFold", "trial switch " + e.getKey() + "=" + e.getValue());
        for (String line : leftOut) android.util.Log.w("TensorFold", "engine.env, left out: " + line);
        return tried;
    }
}
