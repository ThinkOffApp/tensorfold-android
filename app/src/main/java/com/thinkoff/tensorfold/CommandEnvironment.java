package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Local operator preferences for project shells. Never read configuration from a model call or chat. */
final class CommandEnvironment {
    private static final String DIRS = "command_path";
    private static final String WRAPPER = "command_wrapper";
    private static final String LOCATION = "~/.local/bin/localfrontier-command-wrapper";

    static JSONObject config(Context context) throws JSONException {
        SharedPreferences prefs = EngineSetup.prefs(context);
        JSONArray paths = new JSONArray();
        for (String path : prefs.getString(DIRS, "").split("\n"))
            if (!path.isEmpty()) paths.put(path);
        return new JSONObject().put("paths", paths).put("wrapper", prefs.getBoolean(WRAPPER, false));
    }

    static String summary(Context context) {
        SharedPreferences prefs = EngineSetup.prefs(context);
        String paths = prefs.getString(DIRS, "");
        return (paths.isEmpty() ? "" : " · Custom PATH")
                + (prefs.getBoolean(WRAPPER, false) ? " · " + LOCATION : "");
    }

    static void show(Activity activity, Runnable changed, Runnable install) {
        SharedPreferences prefs = EngineSetup.prefs(activity);
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        column.setPadding(padding, 0, padding, 0);
        TextView help = new TextView(activity);
        help.setText("Applies to approved shell commands in all projects on this device. "
                + "Add trusted directories before the existing PATH, one per line. Leave blank for the default.");
        column.addView(help);
        EditText dirs = new EditText(activity);
        dirs.setHint("~/.local/bin\n~/bin\n~/.cargo/bin");
        dirs.setContentDescription("Extra PATH directories");
        dirs.setSingleLine(false);
        dirs.setHorizontallyScrolling(false);
        dirs.setText(prefs.getString(DIRS, ""));
        column.addView(dirs);
        CheckBox wrapper = new CheckBox(activity);
        wrapper.setText("Run commands through " + LOCATION);
        wrapper.setChecked(prefs.getBoolean(WRAPPER, false));
        column.addView(wrapper);
        TextView info = new TextView(activity);
        info.setText("The optional wrapper runs with NewTermux access. The sample adds the three user bin "
                + "directories and forwards all arguments. Review it before enabling. Existing files are never replaced.");
        column.addView(info);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(column);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Command environment")
                .setView(scroll).setPositiveButton("Save", null).setNegativeButton("Cancel", null)
                .setNeutralButton("Install sample", null).show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> install.run());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            java.util.Set<String> paths = new java.util.LinkedHashSet<>();
            for (String line : dirs.getText().toString().split("\n")) {
                String path = line.trim();
                if (path.isEmpty()) continue;
                if (!(path.startsWith("/") || path.startsWith("~/")) || path.contains(":")
                        || path.matches(".*\\p{Cntrl}.*")) {
                    dirs.setError("Use an absolute directory or ~/directory on each line");
                    return;
                }
                paths.add(path);
            }
            String value = String.join("\n", paths);
            if (!value.equals(prefs.getString(DIRS, "")) || wrapper.isChecked() != prefs.getBoolean(WRAPPER, false))
                changed.run();
            prefs.edit().putString(DIRS, value)
                    .putBoolean(WRAPPER, wrapper.isChecked()).apply();
            dialog.dismiss();
        });
    }
}
