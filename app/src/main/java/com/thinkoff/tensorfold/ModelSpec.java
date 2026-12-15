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
    final String label;
    final String dirName;
    final String manifestAsset;
    /** The native engine in this build runs it. A model without one is listed only for testing (see offered). */
    final boolean engineReady;
    /** One line for the start screen: size class, weight format. */
    final String summary;

    private ModelSpec(String id, String label, String summary, String dirName, String manifestAsset, boolean engineReady) {
        this.summary = summary;
        this.id = id;
        this.label = label;
        this.dirName = dirName;
        this.manifestAsset = manifestAsset;
        this.engineReady = engineReady;
    }

    static final ModelSpec QWEN4 = new ModelSpec("qwen4", "Qwen4-35B-A3B", "35B MoE · NVFP4", "model", "qwen4.manifest.json", true);
    /** Inkling 2 Mini in EXL3 3.1 bpw (turboderp's sc_3.10bpw): 11.1 GB. The Vulkan engine for it is being built. */
    static final ModelSpec INKLING2_EXL3 = new ModelSpec("inkling2-exl3", "Inkling 2 Mini (EXL3)",
            "Inkling 2 Mini MoE · EXL3 3.1 bits", "inkling2-exl3",
            "inkling2-exl3.manifest.json", false);

    private static final List<ModelSpec> ALL = Collections.unmodifiableList(Arrays.asList(QWEN4, INKLING2_EXL3));

    private static final String PREFS = "tf.model";
    private static final String PREF_SELECTED = "selected";
    /** Test switch (debug builds): list models whose engine is not in this build yet, to try downloads and the menu. */
    static final String PREF_SHOW_UNREADY = "show_unready";

    /** Every model this build knows, in menu order. */
    static List<ModelSpec> all() {
        return ALL;
    }

    /** The models the menu offers: those this build's engine runs, plus the rest when the test switch is on. */
    static List<ModelSpec> offered(Context c) {
        boolean all = (c.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                && c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_SHOW_UNREADY, false);
        java.util.ArrayList<ModelSpec> out = new java.util.ArrayList<>();
        for (ModelSpec s : ALL) if (s.engineReady || all) out.add(s);
        return out;
    }

    static ModelSpec byId(String id) {
        for (ModelSpec s : ALL) if (s.id.equals(id)) return s;
        return null;
    }

    /** The model chats run on. Falls back to Qwen4 when the saved one is not offered by this build. */
    static ModelSpec current(Context c) {
        String id = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_SELECTED, QWEN4.id);
        for (ModelSpec s : offered(c)) if (s.id.equals(id)) return s;
        return QWEN4;
    }

    /** Bytes of this model's files already in its folder (complete or not), for the menu. */
    long bytesOnPhone(Context c) {
        File d = dir(c);
        if (d == null || !d.isDirectory()) return 0;
        long n = 0;
        File[] files = d.listFiles();
        if (files != null) for (File f : files) if (f.isFile()) n += f.length();
        return n;
    }

    static void select(Context c, ModelSpec s) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PREF_SELECTED, s.id).apply();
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
