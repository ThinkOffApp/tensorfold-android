package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** The models for sounds and music. There is nothing to choose between them: the smallest that can do it is used. */
final class SoundModelPicker {
    private SoundModelPicker() {}

    private static boolean ready(Context c, AudioModels.Model m) {
        try {
            return !ModelDownloader.isRunning(m.spec) && AudioModels.ready(m.spec.dir(c), ModelDownloader.bundledManifest(c, m.spec));
        } catch (Exception e) {
            return false;
        }
    }

    /** The complete model on this phone for this kind (AudioPrompt), or null. */
    static AudioModels.Model installed(Context c, String kind) {
        for (AudioModels.Model m : AudioModels.all()) if (m.supportsKind(kind) && ready(c, m)) return m;
        return null;
    }

    private static String size(Context c, AudioModels.Model m) throws Exception {
        return StoryDownloads.formatSize(ModelDownloader.bundledManifest(c, m.spec).totalBytes);
    }

    /** What is missing for this kind, and how large it is. */
    static String need(Context c, String kind) throws Exception {
        for (AudioModels.Model m : AudioModels.all()) {
            if (m.supportsKind(kind) && ModelDownloader.isRunning(m.spec)) {
                return "The model for this is still downloading. Try again when it’s finished.";
            }
        }
        if (AudioPrompt.KIND_MUSIC.equals(kind)) {
            return "Music needs a model that is not on this phone yet. The download is " + size(c, AudioModels.SA3_SMALL) + ".";
        }
        return "Sounds need a model that is not on this phone yet. The download is " + size(c, AudioModels.SA3_SMALL_SFX)
                + " for sounds, or " + size(c, AudioModels.SA3_SMALL) + " for sounds and music.";
    }

    /** {@code kind}: only the models for it, or null for all. */
    static void choose(Activity screen, String kind) {
        java.util.List<AudioModels.Model> models = new java.util.ArrayList<>();
        for (AudioModels.Model m : AudioModels.all()) if (kind == null || m.supportsKind(kind)) models.add(m);
        try {
            String[] labels = new String[models.size()];
            for (int i = 0; i < labels.length; i++) {
                AudioModels.Model m = models.get(i);
                labels[i] = (m.supportsKind(AudioPrompt.KIND_MUSIC) ? "Sounds and music" : "Sounds only") + "\n"
                        + (ready(screen, m) ? "On this phone" : ModelDownloader.isRunning(m.spec) ? "Downloading" : "Download")
                        + " · " + size(screen, m);
            }
            new AlertDialog.Builder(screen).setTitle("Sound model")
                    .setItems(labels, (d, index) -> details(screen, models.get(index)))
                    .setNegativeButton("Cancel", null).show();
        } catch (Exception e) {
            Toast.makeText(screen, "Couldn’t read the sound model list.", Toast.LENGTH_LONG).show();
        }
    }

    private static void details(Activity screen, AudioModels.Model m) {
        TextView terms = new TextView(screen);
        int pad = Math.round(20 * screen.getResources().getDisplayMetrics().density);
        terms.setPadding(pad, pad, pad, pad);
        terms.setText(StoryDownloads.termsText(m));
        Linkify.addLinks(terms, Linkify.WEB_URLS);
        terms.setMovementMethod(LinkMovementMethod.getInstance());
        ScrollView scroll = new ScrollView(screen);
        scroll.addView(terms);
        AlertDialog.Builder dialog = new AlertDialog.Builder(screen).setTitle(m.spec.label).setView(scroll);
        if (ready(screen, m)) {
            dialog.setPositiveButton("OK", null).show();
            return;
        }
        boolean running = ModelDownloader.isRunning(m.spec);
        dialog.setPositiveButton(running ? "Pause" : "Agree and download", (d, w) -> {
            if (running) {
                DownloadService.pause(screen, m.spec);
                return;
            }
            MediaSupport.before(screen, m.spec, () -> download(screen, m.spec));
        }).setNegativeButton("Cancel", null).show();
    }

    private static void download(Activity screen, ModelSpec spec) {
        try {
            DownloadService.start(screen, spec);
            Toast.makeText(screen, "Check notifications for download progress.", Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            Toast.makeText(screen, "Couldn’t start the download.", Toast.LENGTH_LONG).show();
        }
    }
}
