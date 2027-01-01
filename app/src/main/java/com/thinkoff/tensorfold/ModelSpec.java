package com.thinkoff.tensorfold;

import android.content.Context;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A model the app can download and run: its name, its folder under the app's files, and the manifest asset that
 * lists its files. Everything that used to say "the model folder" asks the selected spec instead, so a second model
 * is one more entry here plus an engine that runs it.
 *
 * Qwen4 keeps the folder "model" that every installed copy already has, so an update moves no files.
 */
final class ModelSpec {
    /** The engine family that runs the model; the native engine is asked by this name. */
    final String id;
    volatile String label;
    final String dirName;
    final String manifestAsset;
    /** The native engine in this build runs it. A model without one is listed only for testing (see offered). */
    final boolean engineReady;
    /** One line for the start screen: size class, weight format. */
    final String summary;

    /** One line for the model selector: what to pick it for. */
    final String goodFor;

    private ModelSpec(String id, String label, String summary, String dirName, String manifestAsset, boolean engineReady, String goodFor) {
        this.goodFor = goodFor;
        this.summary = summary;
        this.id = id;
        this.label = label;
        this.dirName = dirName;
        this.manifestAsset = manifestAsset;
        this.engineReady = engineReady;
    }

    /** A model that draws pictures (ImageModels): downloaded and removed like the others, and in none of the lists here. */
    static ModelSpec image(String id, String label, String summary, String dirName, String manifestAsset, String goodFor) {
        return new ModelSpec(id, label, summary, dirName, manifestAsset, true, goodFor);
    }

    /** A model that generates sounds or music (AudioModels) or a voice (VoiceModels): downloaded and removed like the others, not in ModelSpec.all(). */
    static ModelSpec audio(String id, String label, String summary, String dirName, String manifestAsset, String goodFor) {
        return new ModelSpec(id, label, summary, dirName, manifestAsset, true, goodFor);
    }

    static final ModelSpec QWEN4 = new ModelSpec("qwen4", "Qwen4-35B-A3B", "35B MoE · NVFP4", "model", "qwen4.manifest.json", true,
            "Knows and reasons the most. For Canvas, code and hard questions.");
    /** Inkling 2 Mini in EXL3 3.1 bpw (turboderp's sc_3.10bpw): 11.1 GB, experts read from storage into a cache.
     * Not offered yet: on the S26 (17 Dec 2026) it reads 4 to 5 tokens a second and its replies came out empty. */
    static final ModelSpec INKLING2_EXL3 = new ModelSpec("inkling2-exl3", "Inkling 2 Mini (EXL3)",
            "Inkling 2 Mini MoE · EXL3 3.1 bits", "inkling2-exl3",
            "inkling2-exl3.manifest.json", false,
            "Another strong model, a much smaller download than Qwen4. Slower on this phone.");

    /**
     * A second Qwen4 from the model list in Settings, the build's own (DefaultList) or one the user added (ModelList.add),
     * so its texts say neither: the same engine, a folder of its own, no bundled manifest. It is offered only while that list, or the phone, has one; its label is the list's.
     */
    static final ModelSpec QWEN4_ADDED = new ModelSpec("qwen4-listed", "Qwen4 from your list",
            "35B MoE · NVFP4", "model-listed", null, true, "From a separate model list.");

    /**
     * SC117/Qwen4-35B-A3B-abliterated-UD-GGUF (#29): the abliterated Qwen4 UD-GGUF finetune. Its own folder, never
     * "model" (base Qwen4) or "model-listed" (the Qwen4 from an added model list). Offered once the user enters
     * its URL in Settings, or while its files are on the phone. See Qwen4Sc117.
     */
    static final ModelSpec QWEN4_SC117 = new ModelSpec("qwen4-sc117", "Qwen4 Abliterated UD-GGUF (UD-Q4_K_M)",
            "35B MoE · UD-GGUF · SC117 abliterated", "model-sc117-qwen4-abliterated-ud", "qwen4-sc117.manifest.json", true,
            "The SC117 abliterated Qwen4 in GGUF. Download only in this build: the phone engine reads NVFP4.");

    /**
     * MiniCPM5-2B (OpenBMB, Apache 2.0): a dense 2B model, published as LlamaForCausalLM in BF16 (5.0 GB). The Vulkan
     * engine keeps every weight on the GPU and quantizes it to 8 bits while loading (about 2.4 GB).
     */
    static final ModelSpec MINICPM5_2B = new ModelSpec("minicpm5-2b", "MiniCPM5-2B",
            "2B dense · 8-bit on the phone", "minicpm5-2b", "minicpm5-2b.manifest.json", true,
            "Small. For short questions and everyday text.");
    /**
     * LFM3-1.7B (Liquid AI, LFM Open License v1.0): a dense 1.7B hybrid of short convolutions and attention, BF16
     * (3.5 GB), every weight on the GPU in 8 bits like MiniCPM5-2B. Its licence travels with the download.
     */
    static final ModelSpec LFM3_1_7B = new ModelSpec("lfm3-1.7b", "LFM3-1.7B",
            "1.7B dense · 8-bit on the phone", "lfm3-1.7b", "lfm3-1.7b.manifest.json", true,
            "The smallest download. For short questions and quick drafts.");

    /**
     * MiniCPM5-15B-A2.5B (OpenBMB, Apache 2.0): a mixture of experts, 160 a layer with 16 in use, its experts in NVFP4
     * (10.5 GB). Experts are read from storage into a cache like Qwen4's; the other weights are kept in 8 bits.
     */
    static final ModelSpec MINICPM5_15B = new ModelSpec("minicpm5-15b", "MiniCPM5-15B",
            "15B MoE · NVFP4 experts", "minicpm5-15b", "minicpm5-15b.manifest.json", true,
            "In between: knows more than the small ones, a smaller download than Qwen4.");
    /** Its converted files are on Hugging Face since 17 Dec 2026. false: it shows only on a phone that has them. */
    private static final boolean MINICPM5_15B_PUBLISHED = true;

    static final ModelSpec QWEN4_V35 = new ModelSpec("qwen4-v35-nvfp4", "Qwen4 UD v3.5",
            "35B MoE · NVFP4 · experimental", "model-qwen4-v35-nvfp4", "qwen4-v35-nvfp4.manifest.json", true,
            "Unsloth Dynamic v3.5 base. Use this for comparison with SC117.");
    static final ModelSpec QWEN4_SC117_V35 = new ModelSpec("qwen4-sc117-v35-nvfp4", "Qwen4 SC117 Abliterated v3.5",
            "35B MoE · NVFP4 · experimental", "model-sc117-qwen4-v35-nvfp4", "qwen4-sc117-v35-nvfp4.manifest.json", true,
            "SC117 on the Unsloth Dynamic v3.5 base. Separate from your earlier model list.");

    static final List<ModelSpec> QWEN_VARIANTS = Collections.unmodifiableList(
            Arrays.asList(QWEN4, QWEN4_ADDED, QWEN4_V35, QWEN4_SC117_V35));

    private static final List<ModelSpec> ALL = Collections.unmodifiableList(
            Arrays.asList(LFM3_1_7B, MINICPM5_2B, MINICPM5_15B, INKLING2_EXL3, QWEN4, QWEN4_ADDED, QWEN4_V35, QWEN4_SC117, QWEN4_SC117_V35));

    /** Runs on the Qwen4 engine, with its modes, packed experts and draft head. */
    boolean isQwen4() {
        return QWEN_VARIANTS.contains(this);
    }

    boolean pinnedV35() { return this == QWEN4_V35 || this == QWEN4_SC117_V35; }

    /** The dense Vulkan runner owns a model-specific KV/RoPE context budget. */
    boolean usesDenseContext() {
        return this == MINICPM5_2B || this == LFM3_1_7B;
    }

    /**
     * Gets the phone control tools. Qwen4 only: in a test on the Mac (17 Dec 2026) MiniCPM5-2B set a timer when asked
     * for dark mode and MiniCPM5-15B said it can't. Direct commands ("open Settings") need no model and always work.
     */
    boolean worksPhone() {
        return isQwen4();
    }

    private static final String PREFS = "tf.model";
    private static final String PREF_SELECTED = "selected";
    /** Test switch (debug builds): list models whose engine is not in this build yet, to try downloads and the menu. */
    static final String PREF_SHOW_UNREADY = "show_unready";

    /** Every model this build knows, in menu order: smallest first. */
    static List<ModelSpec> all() {
        return ALL;
    }

    /** The models the menu offers: the app's own, plus the one from the user's list when there is one. */
    static List<ModelSpec> offered(Context c) {
        List<ModelSpec> out = own(c);
        if (ModelList.addedManifest(c) != null) out.add(QWEN4_ADDED);
        if (Qwen4Sc117.offered(c)) out.add(QWEN4_SC117);
        return out;
    }

    /** The app's own models: those this build's engine runs, plus the rest when the test switch is on. */
    static List<ModelSpec> own(Context c) {
        boolean all = (c.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                && c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_SHOW_UNREADY, false);
        java.util.ArrayList<ModelSpec> out = new java.util.ArrayList<>();
        for (ModelSpec s : ALL) {
            if (s == QWEN4_ADDED || s == QWEN4_SC117 || !(s.engineReady || all)) continue;
            if (s == MINICPM5_15B && !MINICPM5_15B_PUBLISHED && s.bytesOnPhone(c) == 0) continue;
            out.add(s);
        }
        return out;
    }

    static ModelSpec byId(String id) {
        for (ModelSpec s : ALL) if (s.id.equals(id)) return s;
        ImageModels.Model image = ImageModels.byId(id);
        if (image != null) return image.spec;
        AudioModels.Model audio = AudioModels.byId(id);
        if (audio != null) return audio.spec;
        return VoiceModels.CARAMEL.id.equals(id) ? VoiceModels.CARAMEL : null;
    }

    /** The model chats run on. Falls back to Qwen4 when the saved one is not offered by this build. */
    static ModelSpec current(Context c) {
        String id = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_SELECTED, QWEN4.id);
        for (ModelSpec s : offered(c)) if (s.id.equals(id)) return s;
        return QWEN4;
    }

    /** Physical files attributable to this installation, separate from logical readiness. */
    long bytesOnPhone(Context c) {
        File folder = dir(c);
        java.util.Set<String> seen = new java.util.HashSet<>();
        long bytes = ModelStore.diskBytes(folder, seen);
        if (folder != null && isQwen4()) {
            try {
                for (ModelStore.Mapping row : ModelStore.readMap(folder).values())
                    if (row.file.isFile()) bytes += ModelStore.diskBytes(row.file, seen);
            } catch (java.io.IOException ignored) { }
        }
        return bytes;
    }

    static void select(Context c, ModelSpec s) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PREF_SELECTED, s.id).apply();
    }

    /** Deletes the model's files, those in its subfolders too. */
    void deleteFiles(Context c) {
        if (isQwen4()) throw new IllegalStateException("Shared weights require ModelStore cleanup");
        File d = dir(c);
        if (d != null) deleteInside(d);
        EngineSetup.deletePack(c, this);
    }

    private static void deleteInside(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) deleteInside(f);
            f.delete();
        }
    }

    /** The model's folder, or null while external storage is unavailable. */
    File dir(Context c) {
        File base = c.getExternalFilesDir(null);
        return base == null ? null : new File(base, dirName);
    }

    String path(Context c) {
        File d = dir(c);
        return d == null ? null : d.getAbsolutePath();
    }
}
