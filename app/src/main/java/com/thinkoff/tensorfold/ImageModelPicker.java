package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** Picture models have a separate choice. Selecting one never changes the chat model. */
final class ImageModelPicker {
    private static final String KEY = "picture_model";

    private static boolean ready(Context ctx, ImageModels.Model m) throws Exception {
        return !ModelDownloader.isRunning(m.spec)
                && ImageModels.ready(m.spec.dir(ctx), ModelDownloader.bundledManifest(ctx, m.spec));
    }

    static ImageModels.Model selected(Context ctx) throws Exception {
        ImageModels.Model wanted = ImageModels.byId(EngineSetup.prefs(ctx).getString(KEY, null));
        if (wanted != null && ready(ctx, wanted)) return wanted;
        if (ready(ctx, ImageModels.KLEIN)) return ImageModels.KLEIN;
        return ready(ctx, ImageModels.SD15) ? ImageModels.SD15 : null;
    }

    static void choose(Activity screen) {
        try {
            ImageModels.Model current = selected(screen);
            String[] labels = new String[ImageModels.all().size()];
            for (int i = 0; i < labels.length; i++) {
                ImageModels.Model m = ImageModels.all().get(i);
                String state = m == current ? "Selected" : ready(screen, m) ? "On this phone"
                        : ModelDownloader.isRunning(m.spec) ? "Downloading" : "Download";
                double gb = ModelDownloader.bundledManifest(screen, m.spec).totalBytes / 1e9;
                labels[i] = m.spec.label + "\n" + state + String.format(Locale.getDefault(), " · %.1f GB", gb);
            }
            new AlertDialog.Builder(screen).setTitle("Picture model")
                    .setItems(labels, (d, index) -> details(screen, ImageModels.all().get(index)))
                    .setNegativeButton("Cancel", null).show();
        } catch (Exception e) {
            Toast.makeText(screen, "Couldn’t read the picture model list.", Toast.LENGTH_LONG).show();
        }
    }

    private static void details(Activity screen, ImageModels.Model m) {
        boolean installed;
        try {
            installed = ready(screen, m);
        } catch (Exception e) {
            Toast.makeText(screen, "Couldn’t check the model files.", Toast.LENGTH_LONG).show();
            return;
        }
        boolean running = ModelDownloader.isRunning(m.spec);
        boolean restricted = false;
        StringBuilder text = new StringBuilder(m.spec.goodFor);
        for (ImageModels.License license : m.licenses) {
            restricted |= license.useRestrictions;
            text.append("\n\n").append(license.part).append(" · ").append(license.name)
                    .append("\n").append(license.url);
        }
        if (restricted && !running) {
            text.append("\n\nRead both licenses before continuing. Their use restrictions apply to this model.");
        }
        TextView terms = new TextView(screen);
        int pad = Math.round(20 * screen.getResources().getDisplayMetrics().density);
        terms.setPadding(pad, pad, pad, pad);
        terms.setText(text);
        Linkify.addLinks(terms, Linkify.WEB_URLS);
        terms.setMovementMethod(LinkMovementMethod.getInstance());
        android.widget.ScrollView scroll = new android.widget.ScrollView(screen);
        scroll.addView(terms);
        String action = installed ? "Use model" : restricted ? "Agree and download" : "Download";
        new AlertDialog.Builder(screen).setTitle(m.spec.label).setView(scroll)
                .setPositiveButton(running ? "Pause" : action, (d, w) -> {
                    if (running) {
                        DownloadService.pause(screen, m.spec);
                        return;
                    }
                    if (installed) use(screen, m, true);
                    else MediaSupport.before(screen, m.spec, () -> use(screen, m, false));
                }).setNegativeButton("Cancel", null).show();
    }

    private static void use(Activity screen, ImageModels.Model m, boolean installed) {
        try {
            if (!installed) DownloadService.start(screen, m.spec);
            EngineSetup.prefs(screen).edit().putString(KEY, m.id).apply();
            Toast.makeText(screen, installed ? "Try “draw a cat” in chat."
                    : "Check notifications for download progress.", Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            Toast.makeText(screen, "Couldn’t start the download.", Toast.LENGTH_LONG).show();
        }
    }
}
