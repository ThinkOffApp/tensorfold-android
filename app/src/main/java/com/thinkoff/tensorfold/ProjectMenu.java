package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.Toast;
import java.io.File;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONObject;

/** User-initiated project actions. No model calls or conversation messages are spent on navigation. */
final class ProjectMenu {
    private final Activity activity;
    private final EditText input;
    private final CodingProvider provider;
    private final Supplier<CodingWorkspace> current;
    private final Consumer<CodingWorkspace> change;
    private final Supplier<Boolean> editable;
    private final ListPopupWindow matches;
    private int query;
    private Runnable pending;

    ProjectMenu(Activity activity, EditText input, CodingProvider provider,
                Supplier<CodingWorkspace> current, Consumer<CodingWorkspace> change, Supplier<Boolean> editable) {
        this.activity = activity;
        this.input = input;
        this.provider = provider;
        this.current = current;
        this.change = change;
        this.editable = editable;
        matches = new ListPopupWindow(activity);
        matches.setAnchorView(input);
        matches.setModal(false);
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void afterTextChanged(Editable s) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                complete(s.toString(), start + count);
            }
        });
    }

    void clear() {
        query++;
        if (pending != null) input.removeCallbacks(pending);
        matches.dismiss();
    }

    private void note(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }

    private AlertDialog.Builder dialog(String title) {
        return new AlertDialog.Builder(activity).setTitle(title).setNegativeButton("Cancel", null);
    }

    void show(McpSettings.Selected suite, Runnable prompt, String configuration, Runnable settings) {
        CodingWorkspace ws = current.get();
        String[] items = {"Working directory", "Reference file…", "Search project files…",
                "Browse tools", "Directory rules", "System instructions", "Chat configuration"};
        dialog(ws == null ? "Chat and tools" : ws.cwd()).setItems(items, (d, i) -> {
            if (i == 3) { tools(suite); return; }
            if (i == 5) { prompt.run(); return; }
            if (i == 6) {
                AlertDialog view = dialog("Chat configuration").setMessage(configuration)
                        .setPositiveButton("Settings", (x, y) -> settings.run()).show();
                view.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(editable.get());
                return;
            }
            if (!editable.get()) { note("Finish the current turn and enable Tools in a chat first."); return; }
            if (i == 0 || ws == null) { directory(ws); return; }
            if (i == 4) { permissions(ws); return; }
            search(ws, i == 2);
        }).show();
    }

    private void tools(McpSettings.Selected suite) {
        if (suite == null || suite.bindings.isEmpty()) { note("No tools available"); return; }
        String[] names = new String[suite.bindings.size()];
        for (int i = 0; i < names.length; i++) names[i] = suite.bindings.get(i).callName;
        dialog("Available tools").setItems(names, (d, i) -> {
            McpSettings.Binding b = suite.bindings.get(i);
            String name = b.operation.getName();
            String approval = b.coding ? CodingWorkspace.grantable(name)
                    ? current.get().rules(name).length() + " directory rules · ask otherwise" : "Ask every time"
                    : McpSettings.isAutoApproved(activity, b.link.getUrl(), name) ? "Allowed" : "Ask";
            String schema = b.operation.getSchema();
            try { schema = new JSONObject(schema).toString(2); } catch (Exception ignored) {}
            dialog(b.callName).setMessage(b.projectName + "\n" + approval + "\n\n"
                    + b.operation.getDescription() + "\n\n" + schema)
                    .setPositiveButton("Back", (a, j) -> tools(suite)).show();
        }).show();
    }

    private void permissions(CodingWorkspace ws) {
        String[] labels = ws.permissions();
        if (labels.length == 0) { note("No directory rules. Create one when approving a project tool."); return; }
        dialog("Revoke a rule for this chat").setItems(labels, (d, i) -> {
            if (ws == current.get() && editable.get()) ws.revoke(i);
        }).show();
    }

    private EditText field(String hint, String value) {
        EditText edit = new EditText(activity);
        edit.setSingleLine();
        edit.setHint(hint);
        edit.setContentDescription(hint);
        edit.setText(value);
        edit.setSelection(value.length());
        return edit;
    }

    private void directory(CodingWorkspace ws) {
        String blocked = NewTermuxBridge.blockedReason(activity);
        if (blocked != null && ws == null) {
            dialog("Set up NewTermux").setMessage(blocked)
                    .setPositiveButton("Set up", (d, i) -> NewTermuxSetup.show(activity)).show();
            return;
        }
        EditText path = field("NewTermux directory", ws == null ? "~/projects" : ws.cwd());
        AlertDialog.Builder box = dialog("Working directory").setView(path);
        if (ws != null) {
            box.setMessage("Project root\n" + ws.root + "\n\nUse an existing directory under this root.")
                    .setPositiveButton("Change", (d, i) -> {
                        String name = path.getText().toString();
                        call(ws, "set_working_directory", args("path", name), result -> {
                            ws.accept("set_working_directory", result);
                            change.accept(ws);
                        });
                    }).setNeutralButton("Close project", (d, i) -> change.accept(null));
        } else {
            box.setMessage("Choose a project root. File tools stay inside it. Shell commands require separate "
                    + "approval and can access other NewTermux data. Requires NewTermux with Python.")
                    .setPositiveButton("Open", (d, i) -> open(path, false))
                    .setNeutralButton("Create and open", (d, i) -> open(path, true));
        }
        box.show();
    }

    private void open(EditText path, boolean create) {
        JSONObject args = args("path", path.getText().toString());
        try { args.put("create", create); } catch (Exception invalid) { return; }
        call(null, "_open", args, result -> {
            CodingWorkspace ws = CodingWorkspace.restore(result);
            if (ws == null) throw new IllegalStateException("Invalid project directory");
            change.accept(ws);
        });
    }

    void grant(String tool, java.util.function.BooleanSupplier active, Runnable retry) {
        CodingWorkspace ws = current.get();
        if (ws == null || !CodingWorkspace.grantable(tool)) return;
        EditText directory = field("Directory", ws.cwd());
        boolean recursive = CodingWorkspace.treeOperation(tool);
        EditText pattern = field("Relative file glob", "**");
        LinearLayout fields = new LinearLayout(activity);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.addView(directory);
        if (!recursive) fields.addView(pattern);
        dialog("Allow " + tool + " in this chat").setView(fields)
                .setMessage("Only this tool, under the selected directory. "
                        + (recursive ? "Includes all descendants." :
                        "Use ** for all files or a relative pattern like src/**/*.kt. A name alone matches at any depth.")
                        + " Rules expire when you leave the chat.")
                .setPositiveButton("Check and allow", (d, i) -> {
                    String glob = pattern.getText().toString();
                    try { CodingWorkspace.validatePattern(glob); }
                    catch (IllegalArgumentException e) { note(e.getMessage()); return; }
                    call(ws, "_grant", args("directory", directory.getText().toString()), result -> {
                        if (!active.getAsBoolean()) return;
                        if (!result.getString("directory").equals(directory.getText().toString())) {
                            note("Use the resolved directory " + result.getString("directory"));
                            return;
                        }
                        ws.grant(tool, result, glob);
                        retry.run();
                    });
                }).show();
    }

    private static JSONObject args(String key, String value) {
        try { return new JSONObject().put(key, value); }
        catch (Exception impossible) { throw new IllegalArgumentException(impossible); }
    }

    private void search(CodingWorkspace ws, boolean text) {
        EditText filter = field(text ? "Text to find" : "File glob", text ? "" : "**");
        dialog(text ? "Search project files" : "Reference a file").setView(filter)
                .setPositiveButton("Search", (d, i) -> {
                    String value = filter.getText().toString();
                    JSONObject params = args(text ? "pattern" : "include", value);
                    try {
                        if (text) params.put("literal", true).put("files_only", true);
                        params.put("path", ws.root);
                    } catch (Exception invalid) { return; }
                    call(ws, text ? "grep_search" : "file_glob_search", params, result -> {
                        String[] paths = paths(result);
                        if (paths.length == 0) { note("No matching files"); return; }
                        dialog(result.optBoolean("truncated") ? "First matches" : "Reference a file")
                                .setItems(paths, (x, n) -> {
                                    int cursor = Math.max(0, input.getSelectionStart());
                                    insert(ws, paths[n], cursor, cursor);
                                }).show();
                    });
                }).show();
    }

    private String[] paths(JSONObject result) throws Exception {
        JSONArray names = result.getJSONArray("matches");
        String[] paths = new String[names.length()];
        for (int i = 0; i < paths.length; i++) paths[i] = names.getString(i);
        return paths;
    }

    private void insert(CodingWorkspace ws, String path, int start, int end) {
        if (ws != current.get() || !editable.get()) return;
        String ref = CodingWorkspace.quotePath(new File(ws.cwd(), path).toPath().normalize().toString());
        input.getText().replace(start, end, "@" + ref + " ");
        input.setSelection(start + ref.length() + 2);
        input.requestFocus();
    }

    private void complete(String text, int end) {
        clear();
        CodingWorkspace ws = current.get();
        if (ws == null || !editable.get() || !input.hasFocus() || end <= 0) return;
        int at = text.lastIndexOf('@', end - 1);
        if (at < 0 || (at > 0 && !Character.isWhitespace(text.charAt(at - 1)))) return;
        String word = text.substring(at + 1, end);
        if (!word.matches("[\\p{L}\\p{N}_./-]*")) return;
        int id = query;
        pending = () -> {
            JSONObject params = args("include", word.contains("/") ? word + "*" : "*" + word + "*");
            try { params.put("limit", 6); } catch (Exception impossible) { return; }
            call(ws, "file_glob_search", params, result -> {
                if (query != id || input.getSelectionStart() != end || !input.hasFocus()) return;
                String[] values = paths(result);
                if (values.length == 0) return;
                matches.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, values));
                matches.setOnItemClickListener((list, item, pos, row) -> insert(ws, values[pos], at, end));
                matches.show();
            });
        };
        input.postDelayed(pending, 350);
    }

    private interface Result { void accept(JSONObject value) throws Exception; }

    private void call(CodingWorkspace ws, String name, JSONObject args, Result callback) {
        int id = query;
        new Thread(() -> {
            JSONObject result;
            try { result = provider.call(ws, name, args, null, NewTermuxCoding.MAX_RESULT); }
            catch (Exception e) {
                activity.runOnUiThread(() -> { if (id == query) note(e.getMessage()); });
                return;
            }
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed() || ws != current.get() || id != query
                        || (!"_grant".equals(name) && !editable.get())) return;
                try {
                    if (!result.getBoolean("ok")) { note(result.getJSONObject("error").getString("message")); return; }
                    callback.accept(result);
                } catch (Exception e) { note(e.getMessage()); }
            });
        }, "project-menu").start();
    }
}
