package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import android.graphics.Typeface;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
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
    private final CommandRules commands;
    private final Supplier<CodingWorkspace> current;
    private final Consumer<CodingWorkspace> change;
    private final Supplier<Boolean> editable;
    private final ListPopupWindow matches;
    private final PathAdapter completionAdapter;
    private final java.util.List<String> matchPaths = new java.util.ArrayList<>();
    private int query;
    private Runnable pending;

    ProjectMenu(Activity activity, EditText input, CodingProvider provider, CommandRules commands,
                Supplier<CodingWorkspace> current, Consumer<CodingWorkspace> change, Supplier<Boolean> editable) {
        this.activity = activity;
        this.input = input;
        this.provider = provider;
        this.commands = commands;
        this.current = current;
        this.change = change;
        this.editable = editable;
        matches = new ListPopupWindow(activity);
        matches.setAnchorView(input);
        // A modal dropdown remains visible to accessibility automation while the keyboard is open.
        matches.setModal(true);
        matches.setWidth(ViewGroup.LayoutParams.MATCH_PARENT);
        matches.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        completionAdapter = new PathAdapter();
        matches.setAdapter(completionAdapter);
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

    private AlertDialog showWrappedItems(String title, String[] values,
                                         java.util.function.IntConsumer selected) {
        return showWrappedItems(title, values, selected, null);
    }

    private AlertDialog showWrappedItems(String title, String[] values, java.util.function.IntConsumer selected,
                                         McpSettings.Selected suite) {
        java.util.List<Integer> visible = new java.util.ArrayList<>();
        for (int i = 0; i < values.length; i++) visible.add(i);
        ListView list = new ListView(activity);
        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return visible.size(); }
            @Override public Object getItem(int position) { return values[visible.get(position)]; }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView row = recycled instanceof TextView ? (TextView) recycled : new TextView(activity);
                row.setText(values[visible.get(position)]);
                row.setTextSize(14);
                row.setTextColor(0xFFE6E2EF);
                row.setSingleLine(false);
                row.setHorizontallyScrolling(false);
                row.setMaxLines(Integer.MAX_VALUE);
                row.setEllipsize(null);
                int padding = dp(14);
                row.setPadding(padding, padding, padding, padding);
                row.setContentDescription(values[visible.get(position)]);
                return row;
            }
        });
        View content = list;
        if (suite != null) {
            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            EditText filter = field("Name, provider or description", "");
            column.addView(filter);
            TextView hint = new TextView(activity);
            hint.setPadding(dp(12), dp(4), dp(12), dp(4));
            column.addView(hint);
            column.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
            content = column;
            filter.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                public void afterTextChanged(Editable s) {}
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    String query = s.toString().trim();
                    String pattern = query.contains("*") || query.contains("?") || query.contains("|") ? query : "*" + query + "*";
                    visible.clear();
                    for (int i = 0; i < values.length; i++) {
                        McpSettings.Binding b = suite.bindings.get(i);
                        if (ToolGlob.tool(pattern, b.callName, b.operation.getName(), b.serverName, b.projectName)
                                || ToolGlob.matches(pattern, b.operation.getDescription())) visible.add(i);
                    }
                    hint.setText((visible.isEmpty() ? "No matches" : visible.size() == 1 ? "1 tool" : visible.size() + " tools")
                            + " · Try read_file, *read* or zword__*");
                    ((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
                }
            });
            filter.setText("");
        }
        AlertDialog result = dialog(title).setView(content).show();
        list.setOnItemClickListener((parent, view, position, id) -> {
            result.dismiss();
            selected.accept(visible.get(position));
        });
        result.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min((int) (activity.getResources().getDisplayMetrics().heightPixels * 0.65f), dp(480)));
        return result;
    }

    private void wrapMessage(AlertDialog alert) {
        TextView message = alert.findViewById(android.R.id.message);
        if (message != null) {
            message.setSingleLine(false);
            message.setHorizontallyScrolling(false);
            message.setEllipsize(null);
        }
    }

    void show(McpSettings.Selected suite, Runnable prompt, String configuration, Runnable settings) {
        CodingWorkspace ws = current.get();
        String[] items = {"Working directory", "Reference file…", "Search project files…",
                "Browse tools", "Project permissions", "System instructions", "Chat configuration", "Command environment"};
        AlertDialog.Builder menu = dialog(ws == null ? "Chat and tools" : ws.cwd());
        menu.setAdapter(new ActionMenu(menu.getContext(), items,
                R.drawable.ic_folder, R.drawable.ic_document,
                android.R.drawable.ic_menu_search, android.R.drawable.ic_menu_manage,
                android.R.drawable.ic_lock_lock, android.R.drawable.ic_menu_edit,
                android.R.drawable.ic_menu_preferences, android.R.drawable.ic_menu_manage), (d, i) -> {
            if (i == 3) { tools(suite); return; }
            if (i == 5) { prompt.run(); return; }
            if (i == 6) {
                AlertDialog view = dialog("Chat configuration").setMessage(configuration)
                        .setPositiveButton("Settings", (x, y) -> settings.run()).show();
                android.widget.TextView configText = view.findViewById(android.R.id.message);
                if (configText != null) {
                    configText.setSingleLine(false);
                    configText.setHorizontallyScrolling(false);
                    configText.setEllipsize(null);
                }
                view.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(editable.get());
                wrapMessage(view);
                return;
            }
            if (!editable.get()) { note("Finish the current turn and enable Tools in a chat first."); return; }
            if (i == 7) {
                CommandEnvironment.show(activity, commands::clearProject, () -> call(ws, "_install_wrapper", new JSONObject(),
                        result -> note("Wrapper installed. Enable it in Command environment.")));
                return;
            }
            if (i == 4) { permissions(ws); return; }
            if (i == 0 || ws == null) { directory(ws); return; }
            search(ws, i == 2);
        }).show();
    }

    private void tools(McpSettings.Selected suite) {
        if (suite == null || suite.bindings.isEmpty()) { note("No tools available"); return; }
        String[] names = new String[suite.bindings.size()];
        for (int i = 0; i < names.length; i++) {
            McpSettings.Binding tool = suite.bindings.get(i);
            names[i] = tool.callName + "\n" + ToolApproval.sanitize(tool.operation.getDescription(), 110, false).text;
        }
        showWrappedItems("Available tools", names, i -> {
            McpSettings.Binding b = suite.bindings.get(i);
            String name = b.operation.getName();
            Boolean decision = b.coding ? current.get().decision(name) : null;
            String approval = decision != null ? (decision ? "Allowed in this chat" : "Denied in this chat")
                    : (b.coding ? CodingWorkspace.SHELL.equals(name) : CommandRules.commandTool(name, "{}"))
                    ? "Command rules in + → Project permissions · ask otherwise"
                    : b.coding ? CodingWorkspace.grantable(name)
                    ? current.get().rules(name).length() + " directory rules · ask otherwise" : "Ask every time"
                    : McpSettings.isAutoApproved(activity, b.link.getUrl(), name) ? "Allowed" : "Ask";
            String schema = b.operation.getSchema();
            try { schema = new JSONObject(schema).toString(2); } catch (Exception ignored) {}
            String shortName = McpSettings.shortToolName(suite, b);
            String alias = shortName.equals(name) ? "Also callable as " + shortName : "Use the full name";
            AlertDialog details = dialog(b.callName).setMessage(b.projectName + "\n" + alias + "\n" + approval + "\n\n"
                    + b.operation.getDescription() + "\n\n" + schema)
                    .setPositiveButton("Back", (a, j) -> tools(suite)).show();
            android.widget.TextView message = details.findViewById(android.R.id.message);
            if (message != null) {
                message.setSingleLine(false);
                message.setHorizontallyScrolling(false);
                message.setEllipsize(null);
                message.setTextIsSelectable(true);
            }
        }, suite);
    }

    private void permissions(CodingWorkspace ws) {
        String[] project = ws == null ? new String[0] : ws.permissions();
        String[] grants = commands.labels();
        String[] labels = java.util.Arrays.copyOf(project, project.length + grants.length);
        System.arraycopy(grants, 0, labels, project.length, grants.length);
        if (labels.length == 0) { note("No saved permissions in this chat."); return; }
        showWrappedItems("Revoke a rule for this chat", labels, i -> {
            if (ws != current.get() || !editable.get()) return;
            if (i < project.length) ws.revoke(i);
            else commands.revoke(i - project.length);
        });
    }

    private EditText field(String hint, String value) {
        EditText edit = new EditText(activity);
        edit.setSingleLine(false);
        edit.setHorizontallyScrolling(false);
        edit.setMaxLines(3);
        edit.setHint(hint);
        edit.setContentDescription(hint);
        edit.setText(value);
        edit.setSelection(value.length());
        return edit;
    }

    private void directory(CodingWorkspace ws) {
        String blocked = NewTermuxBridge.blockedReason(activity);
        if (blocked != null && ws == null) {
            AlertDialog setup = dialog("Set up NewTermux").setMessage(blocked)
                    .setPositiveButton("Set up", (d, i) -> NewTermuxSetup.show(activity)).show();
            wrapMessage(setup);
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
        AlertDialog shown = box.show();
        wrapMessage(shown);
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
        AlertDialog approval = dialog("Allow " + tool + " in this chat").setView(fields)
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
        wrapMessage(approval);
    }

    private static JSONObject args(String key, String value) {
        try { return new JSONObject().put(key, value); }
        catch (Exception impossible) { throw new IllegalArgumentException(impossible); }
    }

    private void search(CodingWorkspace ws, boolean text) {
        EditText filter = field(text ? "Text to find" : "Filename or glob, e.g. *.kt", "");
        dialog(text ? "Search project files" : "Reference a file").setView(filter)
                .setPositiveButton("Search", (d, i) -> {
                    String value = filter.getText().toString();
                    boolean glob = value.contains("*") || value.contains("?") || value.contains("[");
                    JSONObject params = args(text ? "pattern" : glob ? "include" : "query", value);
                    try {
                        if (text) params.put("literal", true).put("files_only", true);
                        params.put("path", ws.root);
                    } catch (Exception invalid) { return; }
                    call(ws, text ? "grep_search" : "file_glob_search", params, result -> {
                        String[] paths = paths(result);
                        if (paths.length == 0) { note("No matching files"); return; }
                        pathPicker(ws, paths, result.optBoolean("truncated"));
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
            JSONObject params = args("query", word);
            try { params.put("limit", 6); } catch (Exception impossible) { return; }
            call(ws, "file_glob_search", params, result -> {
                if (query != id || input.getSelectionStart() != end || !input.hasFocus()) return;
                String[] values = paths(result);
                if (values.length == 0) return;
                matchPaths.clear();
                java.util.Collections.addAll(matchPaths, values);
                completionAdapter.notifyDataSetChanged();
                matches.setOnItemClickListener((list, item, pos, row) -> insert(ws, values[pos], at, end));
                matches.show();
            });
        };
        input.postDelayed(pending, 350);
    }

    private void pathPicker(CodingWorkspace ws, String[] paths, boolean truncated) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        AlertDialog picker = new AlertDialog.Builder(activity)
                .setTitle(truncated ? "First matches" : "Reference a file")
                .setView(scroll).setNegativeButton("Close", null).create();
        java.util.LinkedHashMap<String, java.util.List<String>> groups = new java.util.LinkedHashMap<>();
        for (String path : paths) {
            File file = new File(path);
            String parent = file.getParent();
            String directory = parent == null || parent.isEmpty() ? "." : parent;
            groups.computeIfAbsent(directory, unused -> new java.util.ArrayList<>()).add(path);
        }
        for (java.util.Map.Entry<String, java.util.List<String>> entry : groups.entrySet()) {
            TextView heading = new TextView(activity);
            String directory = entry.getKey();
            String fullDirectory = new File(ws.cwd(), directory).toPath().toAbsolutePath().normalize().toString();
            heading.setText(directory.equals(".") ? "Working directory · " + fullDirectory : fullDirectory);
            heading.setTextSize(12);
            heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            heading.setTextColor(Color.rgb(193, 161, 255));
            heading.setBackgroundColor(0xFF22202B);
            heading.setPadding(dp(16), dp(11), dp(16), dp(11));
            heading.setSingleLine(false);
            heading.setHorizontallyScrolling(false);
            heading.setContentDescription("Directory " + fullDirectory
                    + (directory.equals(".") ? ". Working directory" : ""));
            content.addView(heading, new LinearLayout.LayoutParams(-1, -2));
            for (String path : entry.getValue()) {
                TextView item = new TextView(activity);
                item.setText(new File(path).getName());
                item.setTextSize(14);
                item.setTypeface(Typeface.MONOSPACE);
                item.setTextColor(0xFFE6E2EF);
                item.setSingleLine(false);
                item.setHorizontallyScrolling(false);
                item.setEllipsize(null);
                item.setPadding(dp(16), dp(11), dp(16), dp(11));
                item.setContentDescription("File " + new File(ws.cwd(), path).toPath().toAbsolutePath()
                        .normalize() + " in " + fullDirectory);
                item.setOnClickListener(view -> {
                    int cursor = Math.max(0, input.getSelectionStart());
                    insert(ws, path, cursor, cursor);
                    picker.dismiss();
                });
                content.addView(item, new LinearLayout.LayoutParams(-1, -2));
            }
        }
        if (truncated) {
            TextView note = new TextView(activity);
            note.setText("Showing the first matches. Narrow the search for more specific results.");
            note.setPadding(dp(18), dp(12), dp(18), dp(12));
            note.setTextColor(0xFFB8B4C5);
            content.addView(note);
        }
        scroll.addView(content);
        int height = Math.min((int) (activity.getResources().getDisplayMetrics().heightPixels * 0.65f),
                Math.max(dp(260), paths.length * dp(70) + groups.size() * dp(48)));
        picker.show();
        picker.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, height);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private final class PathAdapter extends BaseAdapter {
        private final String[] paths;
        PathAdapter() { paths = null; }
        PathAdapter(String[] paths) { this.paths = paths; }
        @Override public int getCount() { return paths == null ? matchPaths.size() : paths.length; }
        @Override public Object getItem(int position) { return paths == null ? matchPaths.get(position) : paths[position]; }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            TextView row = recycled instanceof TextView ? (TextView) recycled : new TextView(activity);
            Object value = getItem(position);
            row.setText(String.valueOf(value));
            row.setTextSize(14);
            row.setTypeface(Typeface.MONOSPACE);
            row.setTextColor(0xFFE6E2EF);
            row.setSingleLine(false);
            row.setHorizontallyScrolling(false);
            row.setMaxLines(Integer.MAX_VALUE);
            row.setEllipsize(null);
            int pad = dp(14);
            row.setPadding(pad, pad, pad, pad);
            row.setContentDescription("File path " + value);
            row.setMinHeight(dp(48));
            return row;
        }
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
