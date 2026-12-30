package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Opens prompt drafts in a real Android text editor and imports the saved file on return. */
final class PromptEditor {
    static final int REQUEST_EDIT = 7413;
    private static final String PREF_EDITOR = "prompt.editor.component";
    private static final String PREF_MODE = "prompt.editor.mode";
    private static final String PREF_CLI = "prompt.editor.cli";
    private static final String PENDING_KIND = "prompt.editor.pending.kind";
    private static final String PENDING_URI = "prompt.editor.pending.uri";
    private static final String PENDING_NAME = "prompt.editor.pending.name";
    private static final String PENDING_HASH = "prompt.editor.pending.hash";
    private static Pending pending;

    private PromptEditor() {}

    /** A recreated activity restores the persisted draft instead of using a stale dialog callback. */
    static void detach(Activity activity) {
        if (pending != null && pending.owner == activity) pending = null;
    }

    static String defaultLabel(Activity a) {
        if ("termux".equals(a.getPreferences(0).getString(PREF_MODE, "android")))
            return "Termux CLI: " + a.getPreferences(0).getString(PREF_CLI, "nano");
        ComponentName chosen = ComponentName.unflattenFromString(a.getPreferences(0).getString(PREF_EDITOR, ""));
        if (chosen == null) return "Android editor (choose app)";
        try { return a.getPackageManager().getActivityInfo(chosen, 0).loadLabel(a.getPackageManager()).toString(); }
        catch (Exception ignored) { return "Android editor (choose app)"; }
    }

    static void chooseDefault(Activity a, Runnable changed) {
        new AlertDialog.Builder(a).setTitle("Default prompt editor")
                .setItems(new String[]{"Choose installed Android editor…", "Get a free Android editor…",
                        "Install Vim in NewTermux", "Install Neovim in NewTermux",
                        "Install Nano in NewTermux", "Configure another CLI editor…"}, (d, which) -> {
                    if (which == 0) chooseAndroid(a, changed);
                    else if (which == 1) chooseFreeAndroidEditor(a);
                    else if (which == 2) installCliPackage(a, "vim", "vim", changed);
                    else if (which == 3) installCliPackage(a, "neovim", "nvim", changed);
                    else if (which == 4) installCliPackage(a, "nano", "nano", changed);
                    else chooseCli(a, changed);
                }).setNegativeButton("Cancel", null).show();
    }

    private static void chooseFreeAndroidEditor(Activity a) {
        new AlertDialog.Builder(a).setTitle("Free Android text editors")
                .setItems(new String[]{"Markor · Markdown and text", "Simple Text Editor · plain text",
                        "Xed-Editor · code and text"}, (d, which) -> {
                    if (which == 0) openFossEditorPage(a, "net.gsantner.markor", "Markor");
                    else if (which == 1) openFossEditorPage(a, "com.maxistar.textpad", "Simple Text Editor");
                    else openFossEditorPage(a, "com.rk.xededitor", "Xed-Editor");
                }).setNegativeButton("Cancel", null).show();
    }

    private static void openFossEditorPage(Activity a, String packageName, String label) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://f-droid.org/packages/" + packageName + "/")));
            Toast.makeText(a, "Install " + label + " from F-Droid, then return and choose it as the default editor.",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(a, "Could not open the F-Droid listing: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static void installCliPackage(Activity a, String packageName, String command, Runnable changed) {
        new AlertDialog.Builder(a).setTitle("Install " + packageName + " in NewTermux?")
                .setMessage("This runs `pkg install -y " + packageName + "` in NewTermux. "
                        + "It may download packages. After success, " + command + " becomes the default prompt editor.")
                .setNegativeButton("Cancel", null).setPositiveButton("Install", (d, w) -> {
                    NewTermuxBridge.attach(a);
                    String blocked = NewTermuxBridge.blockedReason(a);
                    if (blocked != null) {
                        new AlertDialog.Builder(a).setTitle("Set up NewTermux")
                                .setMessage(blocked)
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Set up NewTermux", (setup, ignored) -> NewTermuxSetup.show(a)).show();
                        return;
                    }
                    runCliInstall(a, packageName, command, changed);
                }).show();
    }

    private static void runCliInstall(Activity a, String packageName, String command, Runnable changed) {
        LinearLayout progressView = new LinearLayout(a);
        progressView.setOrientation(LinearLayout.HORIZONTAL);
        int pad = Math.round(20 * a.getResources().getDisplayMetrics().density);
        progressView.setPadding(pad, pad, pad, pad);
        ProgressBar spinner = new ProgressBar(a);
        progressView.addView(spinner);
        TextView message = new TextView(a);
        message.setText("Installing " + packageName + " in NewTermux…");
        message.setPadding(pad, 0, 0, 0);
        progressView.addView(message);
        AlertDialog progress = new AlertDialog.Builder(a).setTitle("Installing editor")
                .setView(progressView).setCancelable(false).create();
        progress.show();
        new Thread(() -> {
            String failure = null;
            try {
                JSONObject request = new JSONObject().put("command", "pkg")
                        .put("args", new JSONArray().put("install").put("-y").put(packageName))
                        .put("background", true).put("capture", true).put("timeout_ms", 180000);
                JSONObject response = new JSONObject(NewTermuxBridge.executeJson(request.toString()));
                if (response.optInt("exitCode", -1) != 0) {
                    String detail = response.optString("stderr", "");
                    if (detail.isEmpty()) detail = response.optString("errmsg", "");
                    if (detail.isEmpty()) detail = response.optBoolean("timedOut", false)
                            ? "NewTermux did not finish installing the package in three minutes."
                            : "NewTermux did not report a successful package install.";
                    throw new IllegalStateException(detail);
                }
            } catch (Exception e) { failure = e.getMessage(); }
            final String error = failure;
            a.runOnUiThread(() -> {
                progress.dismiss();
                if (error == null) {
                    a.getPreferences(0).edit().putString(PREF_MODE, "termux").putString(PREF_CLI, command).apply();
                    changed.run();
                    Toast.makeText(a, packageName + " installed. Default editor set to " + command + ".",
                            Toast.LENGTH_LONG).show();
                } else Toast.makeText(a, "Could not install " + packageName + ": " + error, Toast.LENGTH_LONG).show();
            });
        }, "prompt-editor-package-install").start();
    }

    private static void chooseAndroid(Activity a, Runnable changed) {
        Uri sample = Uri.parse("content://" + ShareProvider.authority(a) + "/prompt-edit/editor.txt");
        Intent probe = new Intent(Intent.ACTION_EDIT).setDataAndType(sample, "text/plain")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        ArrayList<ResolveInfo> handlers = new ArrayList<>(a.getPackageManager().queryIntentActivities(probe, 0));
        Collections.sort(handlers, Comparator.comparing(r -> r.loadLabel(a.getPackageManager()).toString(), String.CASE_INSENSITIVE_ORDER));
        ArrayList<String> labels = new ArrayList<>();
        labels.add("Ask Android each time");
        for (ResolveInfo r : handlers) labels.add(r.loadLabel(a.getPackageManager()).toString());
        new AlertDialog.Builder(a).setTitle("Default prompt editor")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    if (which == 0) a.getPreferences(0).edit().remove(PREF_EDITOR).putString(PREF_MODE, "android").apply();
                    else {
                        ResolveInfo r = handlers.get(which - 1);
                        a.getPreferences(0).edit().putString(PREF_EDITOR,
                                new ComponentName(r.activityInfo.packageName, r.activityInfo.name).flattenToString())
                                .putString(PREF_MODE, "android").apply();
                    }
                    changed.run();
                }).setNegativeButton("Cancel", null).show();
    }

    private static void chooseCli(Activity a, Runnable changed) {
        EditText command = new EditText(a);
        command.setSingleLine(true);
        command.setHint("nano, micro, vim, or an absolute path");
        command.setText(a.getPreferences(0).getString(PREF_CLI, "nano"));
        new AlertDialog.Builder(a).setTitle("Termux CLI editor").setMessage(
                "The editor runs in NewTermux and edits a temporary file in its home folder. "
                        + "Use a command name or absolute executable path; arguments are not accepted here.")
                .setView(command).setNegativeButton("Cancel", null).setPositiveButton("Use this editor", (d, w) -> {
                    String value = command.getText().toString().trim();
                    if (value.isEmpty() || value.indexOf('\0') >= 0 || value.contains(" ")) {
                        Toast.makeText(a, "Enter one executable name or path", Toast.LENGTH_LONG).show();
                        return;
                    }
                    a.getPreferences(0).edit().putString(PREF_MODE, "termux").putString(PREF_CLI, value).apply();
                    changed.run();
                }).show();
    }

    static void open(Activity a, String text, Consumer<String> result) {
        if (pending != null) {
            Toast.makeText(a, "A prompt edit is already open", Toast.LENGTH_SHORT).show();
            return;
        }
        if ("termux".equals(a.getPreferences(0).getString(PREF_MODE, "android"))) {
            openCli(a, text, result);
            return;
        }
        try {
            Uri uri = ShareProvider.createPromptDraft(a, text);
            Intent edit = androidIntent(a, uri);
            if (edit.resolveActivity(a.getPackageManager()) == null) {
                ShareProvider.deletePromptDraft(a, uri);
                Toast.makeText(a, "No Android text editor is installed. Choose a default editor after installing one.", Toast.LENGTH_LONG).show();
                return;
            }
            pending = new Pending(a, uri, null, hash(text), edit, result);
            persist(a, pending);
            a.startActivityForResult(edit, REQUEST_EDIT);
        } catch (Exception e) {
            if (pending != null && pending.uri != null) {
                a.revokeUriPermission(pending.uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                ShareProvider.deletePromptDraft(a, pending.uri);
            }
            pending = null;
            clearPersisted(a);
            Toast.makeText(a, "Could not open the prompt editor: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static void openCli(Activity a, String text, Consumer<String> result) {
        String blocked = NewTermuxBridge.blockedReason(a);
        if (blocked != null) {
            Toast.makeText(a, "Termux editor unavailable. " + blocked, Toast.LENGTH_LONG).show();
            return;
        }
        String command = a.getPreferences(0).getString(PREF_CLI, "nano");
        String name = "lf-prompt-" + java.util.UUID.randomUUID() + ".txt";
        final String path;
        try { path = NewTermuxSetup.writePromptDraft(a, name, text); }
        catch (Exception e) {
            Toast.makeText(a, "Could not prepare the Termux prompt draft: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        pending = new Pending(a, null, name, null, null, result);
        persist(a, pending);
        Toast.makeText(a, "Edit the prompt in NewTermux, then save and exit the editor.", Toast.LENGTH_LONG).show();
        new Thread(() -> {
            String error = null;
            String edited = null;
            try {
                JSONObject request = new JSONObject().put("command", command)
                        .put("args", new JSONArray().put(path)).put("background", false)
                        .put("capture", true).put("timeout_ms", 3600000);
                JSONObject response = new JSONObject(NewTermuxBridge.executeJson(request.toString()));
                if (response.optInt("exitCode", -1) != 0) {
                    String detail = response.optString("stderr", "");
                    if (detail.isEmpty()) detail = response.optString("errmsg", "");
                    if (detail.isEmpty()) detail = response.optBoolean("timedOut", false)
                            ? "Editor stayed open past the one-hour limit." : "Editor command failed or NewTermux returned no exit status.";
                    throw new IllegalStateException(detail);
                }
                edited = NewTermuxSetup.readPromptDraft(a, name);
            } catch (Exception e) {
                error = e.getMessage();
            }
            final String body = edited;
            final String failure = error;
            a.runOnUiThread(() -> {
                Pending p = pending;
                if (p == null || !name.equals(p.name)) return;
                if (failure != null) {
                    Toast.makeText(p.owner, "Termux editor failed: " + failure, Toast.LENGTH_LONG).show();
                    onResume(p.owner, p.result);
                    return;
                }
                pending = null;
                clearPersisted(p.owner);
                NewTermuxSetup.deletePromptDraft(p.owner, name);
                p.result.accept(PromptDocument.userText(body));
            });
        }, "prompt-termux-editor").start();
    }

    static boolean onActivityResult(Activity a, int request, int code, Consumer<String> recoveredDraft) {
        if (request != REQUEST_EDIT) return false;
        Pending p = pending;
        if (p == null) p = restore(a, recoveredDraft);
        if (p != null && p.uri == null) return true;
        if (p == null) return true;
        pending = p;
        try {
            File file = ShareProvider.promptFile(a, p.uri);
            String body = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            pending = null;
            clearPersisted(a);
            a.revokeUriPermission(p.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            ShareProvider.deletePromptDraft(a, p.uri);
            if (code == Activity.RESULT_OK || !hash(body).equals(p.initialHash))
                p.result.accept(PromptDocument.userText(body));
            else Toast.makeText(a, "Prompt editor closed without applying changes", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(a, "Could not read the saved prompt: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        return true;
    }

    /** Makes an unfinished handoff visible when the user returns without closing the editor. */
    static void onResume(Activity a, Consumer<String> recoveredDraft) {
        Pending p = pending;
        if (p == null) {
            p = restore(a, recoveredDraft);
            pending = p;
        }
        if (p == null || p.reminderShown) return;
        final Pending currentPending = p;
        p.reminderShown = true;
        boolean cli = p.uri == null;
        String editor = cli ? "NewTermux CLI editor" : defaultLabel(a);
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle("Prompt edit still open")
                .setMessage("The draft is still open in " + editor + ". Import reads what the editor has saved so far. "
                        + "Back or outside this dialog leaves the edit pending.")
                .setPositiveButton(cli ? "Open NewTermux" : "Return to editor", (d, w) -> {
                    if (pending != currentPending) return;
                    try {
                        if (currentPending.uri != null) a.startActivity(currentPending.intent);
                        else {
                            Intent launch = a.getPackageManager().getLaunchIntentForPackage(NewTermuxBridge.PACKAGE);
                            if (launch == null) throw new IllegalStateException("NewTermux is not installed");
                            a.startActivity(launch);
                        }
                    } catch (Exception e) {
                        Toast.makeText(a, "Could not return to the editor: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("Import saved draft", (d, w) -> {
                    if (pending != currentPending) return;
                    try {
                        String body;
                        if (currentPending.uri != null) {
                            File file = ShareProvider.promptFile(a, currentPending.uri);
                            body = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                            a.revokeUriPermission(currentPending.uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                            ShareProvider.deletePromptDraft(a, currentPending.uri);
                        } else {
                            body = NewTermuxSetup.readPromptDraft(a, currentPending.name);
                            NewTermuxSetup.deletePromptDraft(a, currentPending.name);
                        }
                        pending = null;
                        clearPersisted(a);
                        currentPending.result.accept(PromptDocument.userText(body));
                    } catch (Exception e) {
                        Toast.makeText(a, "Could not import the saved prompt: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Discard edit", (d, w) -> {
                    if (pending != currentPending) return;
                    if (currentPending.uri != null) {
                        a.revokeUriPermission(currentPending.uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                        ShareProvider.deletePromptDraft(a, currentPending.uri);
                    } else NewTermuxSetup.deletePromptDraft(a, currentPending.name);
                    pending = null;
                    clearPersisted(a);
                }).create();
        dialog.setOnDismissListener(d -> { if (pending == currentPending) currentPending.reminderShown = false; });
        dialog.show();
    }

    private static void persist(Activity a, Pending p) {
        android.content.SharedPreferences.Editor e = a.getPreferences(0).edit()
                .putString(PENDING_KIND, p.uri == null ? "termux" : "android")
                .putString(PENDING_HASH, p.initialHash == null ? "" : p.initialHash);
        if (p.uri == null) e.putString(PENDING_NAME, p.name).remove(PENDING_URI);
        else e.putString(PENDING_URI, p.uri.toString()).remove(PENDING_NAME);
        e.apply();
    }

    private static Pending restore(Activity a, Consumer<String> recoveredDraft) {
        android.content.SharedPreferences p = a.getPreferences(0);
        String kind = p.getString(PENDING_KIND, "");
        if (kind.isEmpty()) return null;
        Uri uri = "android".equals(kind) ? Uri.parse(p.getString(PENDING_URI, "")) : null;
        String name = "termux".equals(kind) ? p.getString(PENDING_NAME, "") : null;
        if (("android".equals(kind) && (uri == null || uri.getLastPathSegment() == null))
                || ("termux".equals(kind) && (name == null || name.isEmpty()))) {
            clearPersisted(a);
            return null;
        }
        Intent intent = uri == null ? null : androidIntent(a, uri);
        return new Pending(a, uri, name, p.getString(PENDING_HASH, ""), intent, recoveredDraft);
    }

    private static Intent androidIntent(Activity a, Uri uri) {
        Intent edit = new Intent(Intent.ACTION_EDIT).setDataAndType(uri, "text/plain")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                .putExtra(Intent.EXTRA_TITLE, "System prompt");
        ComponentName component = ComponentName.unflattenFromString(a.getPreferences(0).getString(PREF_EDITOR, ""));
        if (component != null) edit.setComponent(component);
        return edit;
    }

    private static void clearPersisted(Activity a) {
        a.getPreferences(0).edit().remove(PENDING_KIND).remove(PENDING_URI)
                .remove(PENDING_NAME).remove(PENDING_HASH).apply();
    }

    private static String hash(String text) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (byte b : digest) out.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
            return out.toString();
        } catch (Exception e) { return Integer.toHexString(text.hashCode()); }
    }

    private static final class Pending {
        final Uri uri;
        final String name;
        final String initialHash;
        final Intent intent;
        final Consumer<String> result;
        boolean reminderShown;
        final Activity owner;
        Pending(Activity activity, Uri uri, String name, String initialHash, Intent intent, Consumer<String> result) {
            this.owner = activity;
            this.uri = uri; this.name = name;
            this.initialHash = initialHash; this.intent = intent; this.result = result;
        }
    }
}
