package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.Executor;

/** Only an explicit Save or Share copies a picture or a sound outside its chat. */
final class ImageActions {
    private static final int SAVE = 15273;
    private final Activity screen;
    private final Executor io;
    private File saving;

    ImageActions(Activity screen, Executor io, Bundle state) {
        this.screen = screen;
        this.io = io;
        if (state == null) return;
        String chat = state.getString("savingChat"), name = state.getString("savingPicture");
        saving = ImageFiles.file(screen.getFilesDir(), chat, name);
        if (saving == null) saving = AudioFiles.file(screen.getFilesDir(), chat, name);
    }

    private static boolean sound(File file) { return file.getName().endsWith(".wav"); }
    private static String mime(File file) { return sound(file) ? "audio/x-wav" : "image/png"; }
    private static String title(File file) { return sound(file) ? "LocalFrontier.wav" : "LocalFrontier.png"; }
    private static String what(File file) { return sound(file) ? "sound" : "picture"; }

    void remember(Bundle state) {
        if (saving == null) return;
        state.putString("savingChat", saving.getParentFile().getName());
        state.putString("savingPicture", saving.getName());
    }

    void save(File file) {
        if (saving != null) return;
        saving = file;
        try {
            screen.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(mime(file))
                    .putExtra(Intent.EXTRA_TITLE, title(file)), SAVE);
        } catch (RuntimeException e) {
            saving = null;
            toast("Couldn’t open the file picker.");
        }
    }

    void result(int request, int result, Intent data) {
        if (request != SAVE) return;
        File file = saving;
        saving = null;
        Uri to = data == null ? null : data.getData();
        if (result != Activity.RESULT_OK || to == null || file == null) return;
        io.execute(() -> {
            try {
                try (OutputStream out = screen.getContentResolver().openOutputStream(to, "wt")) {
                    if (out == null) throw new IOException();
                    Files.copy(file.toPath(), out);
                }
                toast(sound(file) ? "Sound saved." : "Picture saved.");
            } catch (IOException | RuntimeException e) {
                toast("Couldn’t save the " + what(file) + ".");
            }
        });
    }

    void share(File file) {
        io.execute(() -> {
            try {
                File root = ShareProvider.folder(screen);
                ShareProvider.clearOld(root);
                File dir = new File(root, UUID.randomUUID().toString());
                File copy = new File(dir, title(file));
                if (!dir.mkdirs()) throw new IOException();
                Files.copy(file.toPath(), copy.toPath());
                Uri uri = ShareProvider.uriFor(screen, copy);
                Intent intent = new Intent(Intent.ACTION_SEND).setType(mime(file))
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri(copy.getName(), uri));
                screen.runOnUiThread(() -> open(Intent.createChooser(intent, "Share " + what(file)),
                        "No app could share the " + what(file) + "."));
            } catch (IOException | RuntimeException e) {
                toast("Couldn’t prepare the " + what(file) + " to share.");
            }
        });
    }

    void report(File file, String model) {
        String[] reasons = {"Sexual content", "Child safety", "Violence or hate", "Privacy", "Other"};
        new AlertDialog.Builder(screen).setTitle("Report this " + what(file))
                .setItems(reasons, (dialog, index) -> {
                    String body = "Reason: " + reasons[index] + "\nModel: " + model;
                    new AlertDialog.Builder(screen).setTitle("Review report")
                            .setMessage(body + "\n\nYour email app will open a draft to support@localfrontier.app. "
                                    + "The " + what(file) + " and your prompt stay here unless you add them. You decide whether to send.")
                            .setPositiveButton("Open draft", (d, w) -> open(new Intent(Intent.ACTION_SENDTO,
                                    Uri.parse("mailto:support@localfrontier.app?subject=" + (sound(file) ? "Sound" : "Picture") + "%20report&body=" + Uri.encode(body))),
                                    "No email app found. Write to support@localfrontier.app."))
                            .setNegativeButton("Cancel", null).show();
                }).setNegativeButton("Cancel", null).show();
    }

    private void open(Intent intent, String absent) {
        if (screen.isDestroyed() || screen.isFinishing()) return;
        try {
            screen.startActivity(intent);
        } catch (RuntimeException e) {
            toast(absent);
        }
    }

    private void toast(String message) {
        screen.runOnUiThread(() -> {
            if (!screen.isDestroyed()) Toast.makeText(screen, message, Toast.LENGTH_LONG).show();
        });
    }
}
