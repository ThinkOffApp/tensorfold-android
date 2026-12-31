package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** The story voice on this phone: what it is, its size and licence, download, pause and delete. */
final class VoiceModelPicker {
    private VoiceModelPicker() {}

    /** Also on a phone that is not offered it but has its files, so they can be deleted. */
    static boolean shown(Activity screen) { return VoiceModels.offered(screen) || bytes(screen) > 0; }

    private static long bytes(Activity screen) { return StoryDownloads.bytesInDir(VoiceModels.CARAMEL.dir(screen)); }

    static void show(Activity screen) {
        ModelSpec voice = VoiceModels.CARAMEL;
        ModelDownloader.Manifest files;
        try {
            files = ModelDownloader.bundledManifest(screen, voice);
        } catch (Exception e) {
            Toast.makeText(screen, "Couldn’t read the voice’s file list.", Toast.LENGTH_LONG).show();
            return;
        }
        boolean running = ModelDownloader.isRunning(voice), ready = VoiceModels.ready(screen), offered = VoiceModels.offered(screen);
        long here = bytes(screen);
        TextView text = new TextView(screen);
        int pad = Math.round(20 * screen.getResources().getDisplayMetrics().density);
        text.setPadding(pad, pad, pad, pad);
        text.setText(StoryDownloads.voiceText(files.totalBytes, here, ready, running, files.attribution));
        Linkify.addLinks(text, Linkify.WEB_URLS);
        text.setMovementMethod(LinkMovementMethod.getInstance());
        ScrollView scroll = new ScrollView(screen);
        scroll.addView(text);
        AlertDialog.Builder dialog = new AlertDialog.Builder(screen).setTitle(voice.label).setView(scroll).setNegativeButton("Close", null);
        if (running) dialog.setPositiveButton("Pause", (d, w) -> DownloadService.pause(screen, voice));
        else if (!ready && offered) dialog.setPositiveButton(here > 0 ? "Continue" : "Download", (d, w) -> download(screen));
        if (here > 0 && !running) dialog.setNeutralButton("Delete", (d, w) -> confirm(screen));
        dialog.show();
    }

    private static void download(Activity screen) {
        try {
            DownloadService.start(screen, VoiceModels.CARAMEL);
            Toast.makeText(screen, "Check notifications for download progress.", Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            Toast.makeText(screen, "Couldn’t start the download.", Toast.LENGTH_LONG).show();
        }
    }

    private static void confirm(Activity screen) {
        ModelSpec voice = VoiceModels.CARAMEL;
        new AlertDialog.Builder(screen).setTitle("Delete " + voice.label + "?")
                .setMessage("Its files leave this phone. Books that were already recorded keep their voice. You can download it again later.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> {
                    // A book in the making holds the engine from its first step to its last.
                    if (EngineBridge.busy()) Toast.makeText(screen, "Wait until the current answer or book is finished.", Toast.LENGTH_LONG).show();
                    else if (ModelDownloader.isRunning(voice)) Toast.makeText(screen, voice.label + " is downloading. Pause it first.", Toast.LENGTH_LONG).show();
                    else {
                        voice.deleteFiles(screen);
                        Toast.makeText(screen, voice.label + " deleted.", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }
}
