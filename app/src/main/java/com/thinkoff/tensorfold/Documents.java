package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Private collections opened from Chats. The picker grants access to the selected documents only. */
final class Documents {
    private static final int PICK = 15274;
    private static final String PENDING = "newCollection";
    private final Activity screen;
    private final Executor worker;
    private final Consumer<DocumentStore> ask;
    private String name;
    private DocumentEngine running;
    private AlertDialog progress;

    Documents(Activity screen, Executor worker, Consumer<DocumentStore> ask, Bundle state) {
        this.screen = screen;
        this.worker = worker;
        this.ask = ask;
        name = state == null ? null : state.getString(PENDING);
    }

    void save(Bundle state) { state.putString(PENDING, name); }

    void destroy() {
        if (running != null) running.stop();
        if (progress != null) progress.dismiss();
    }

    void show() {
        List<DocumentStore> all = DocumentStore.list(screen.getFilesDir());
        String[] labels = new String[all.size()];
        for (int i = 0; i < labels.length; i++) {
            DocumentStore c = all.get(i);
            labels[i] = c.name + "\n" + c.count + (c.count == 1 ? " file" : " files")
                    + (c.ready() ? " · Ready to ask" : " · Unread");
        }
        AlertDialog.Builder ui = new AlertDialog.Builder(screen).setTitle("Documents");
        if (all.isEmpty()) ui.setMessage("Collect text, Markdown or text PDFs on this phone. Read a collection once, then ask questions in chat.");
        else ui.setItems(labels, (d, i) -> details(all.get(i)));
        ui.setPositiveButton("Add files", (d, w) -> create()).setNegativeButton("Close", null).show();
    }

    private void create() {
        EditText title = new EditText(screen);
        title.setHint("Collection name");
        title.setSingleLine(true);
        title.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});
        new AlertDialog.Builder(screen).setTitle("New collection")
                .setMessage("Select one or more files together. Their text stays in the app until you delete the collection.")
                .setView(title).setPositiveButton("Choose files", (d, w) -> {
                    name = title.getText().toString().trim();
                    if (name.isEmpty()) name = "Documents " + (DocumentStore.list(screen.getFilesDir()).size() + 1);
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                            .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain", "text/markdown", "text/x-markdown", "application/pdf"});
                    try {
                        screen.startActivityForResult(pick, PICK);
                    } catch (android.content.ActivityNotFoundException e) {
                        toast("No file picker available.");
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    void result(int request, int code, Intent data) {
        if (request != PICK || name == null) return;
        String title = name;
        name = null;
        if (code != Activity.RESULT_OK || data == null) return;
        List<Uri> files = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                Uri uri = data.getClipData().getItemAt(i).getUri();
                if (uri != null && !files.contains(uri)) files.add(uri);
            }
        } else if (data.getData() != null) files.add(data.getData());
        progress = new AlertDialog.Builder(screen).setTitle(title).setCancelable(false).setMessage("Importing files…").show();
        worker.execute(() -> {
            try {
                DocumentStore collection = DocumentImport.read(screen, title, files);
                complete(() -> details(collection));
            } catch (IOException | RuntimeException e) {
                complete(() -> toast(e instanceof IOException && e.getMessage() != null
                        ? e.getMessage() : "Couldn’t open these files. Choose readable, unlocked documents."));
            }
        });
    }

    private void complete(Runnable action) {
        screen.runOnUiThread(() -> {
            if (screen.isDestroyed() || screen.isFinishing()) return;
            progress.dismiss();
            progress = null;
            running = null;
            action.run();
        });
    }

    private void details(DocumentStore c) {
        boolean saved = c.ready();
        String[] choices = saved ? new String[]{"Ask in chat", "Read again", "Delete collection"}
                : new String[]{"Read now", "Delete collection"};
        new AlertDialog.Builder(screen).setTitle(c.name).setItems(choices, (d, index) -> {
            if (index == choices.length - 1) {
                new AlertDialog.Builder(screen).setTitle("Delete “" + c.name + "”?")
                        .setMessage("This removes the imported text and saved reading from this phone. Original files and chat replies stay.")
                        .setPositiveButton("Delete", (confirm, which) -> { c.delete(); show(); })
                        .setNegativeButton("Cancel", null).show();
            } else if (saved && index == 0) ask.accept(c);
            else read(c);
        }).setNegativeButton("Back", (d, w) -> show()).show();
    }

    private void read(DocumentStore c) {
        LinearLayout box = new LinearLayout(screen);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(24 * screen.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        TextView status = new TextView(screen);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ProgressBar bar = new ProgressBar(screen, null, android.R.attr.progressBarStyleHorizontal);
        box.addView(status);
        box.addView(bar);
        progress = new AlertDialog.Builder(screen).setTitle(c.name).setView(box).setCancelable(false)
                .setNegativeButton("Stop", null).show();
        running = new DocumentEngine(screen, c, new DocumentEngine.Listener() {
            @Override public void update(String text, int done, int total) {
                status.setText(text);
                bar.setIndeterminate(total <= 0);
                if (total > 0) {
                    bar.setMax(total);
                    bar.setProgress(done);
                }
            }

            @Override public void finish(String answer, String error) {
                complete(() -> {
                    AlertDialog.Builder end = new AlertDialog.Builder(screen).setTitle(c.name)
                            .setMessage(error != null ? error : answer).setNegativeButton("Close", null);
                    if (error == null) end.setPositiveButton("Ask in chat", (d, w) -> ask.accept(c));
                    else end.setPositiveButton("Collections", (d, w) -> show());
                    end.show();
                });
            }
        });
        progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            running.stop();
            v.setEnabled(false);
            status.setText("Stopping…");
        });
        running.start(worker, null, null);
    }

    private void toast(String text) {
        Toast.makeText(screen, text, Toast.LENGTH_LONG).show();
    }
}
