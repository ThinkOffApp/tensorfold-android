package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * NewTermux setup beside MCP configuration. Every permission starts off.
 * The app asks only after the user turns that switch on.
 */
final class NewTermuxSetup {
    static final int RUN_PERMISSION_REQUEST = 7141;
    static final int TREE_REQUEST = 7142;
    static final String INSTALL_URL = "https://github.com/The412Banner/NewTermux/releases";
    private static final String PREF_COMMANDS = "newtermux_commands";
    private static final String PREF_EXTERNAL = "newtermux_external_apps";
    private static final String PREF_TREE = "newtermux_home_tree";
    private static final String AUTHORITY = "com.termux.documents";

    private static Activity pending;
    private static boolean pendingAllow;
    private static Runnable refresh;
    private static android.app.Dialog settingsOverlay;

    private static final String FOLDER_HELP =
        "Android needs storage access so this app can edit NewTermux’s termux.properties.\n\n"
        + "In the folder picker:\n"
        + "• Open the side menu (☰) and choose Termux, or pick the home folder NewTermux already shows.\n"
        + "• Tap Use this folder / Allow on that home folder only.\n"
        + "• Do not choose Downloads, Documents, or SD card roots.\n\n"
        + "That folder is NewTermux home (~). It contains a .termux directory. "
        + "We set allow-external-apps there so LocalFrontier can run RUN_COMMAND.";

    private NewTermuxSetup() {}

    static boolean commandsEnabled(Context c) {
        return EngineSetup.prefs(c).getBoolean(PREF_COMMANDS, false);
    }

    static boolean externalAppsEnabled(Context c) {
        return EngineSetup.prefs(c).getBoolean(PREF_EXTERNAL, false);
    }

    /** True when ~/.termux/termux.properties has allow-external-apps = true (via saved SAF tree). */
    static boolean externalAppsEffective(Context c) {
        if (!externalAppsEnabled(c)) return false;
        Uri tree = savedTree(c);
        if (tree == null) return false;
        try {
            ContentResolver resolver = c.getContentResolver();
            String homeId = DocumentsContract.getTreeDocumentId(tree);
            String fileId = childId(childId(homeId, ".termux"), "termux.properties");
            if (!documentExists(resolver, tree, fileId)) return false;
            String text = readUtf8(resolver, documentUri(tree, fileId));
            java.util.Properties settings = new java.util.Properties();
            settings.load(new java.io.StringReader(text));
            return Boolean.parseBoolean(settings.getProperty("allow-external-apps", "").trim());
        } catch (Exception e) {
            return false;
        }
    }

    static boolean installed(Context c) {
        try {
            c.getPackageManager().getPackageInfo(NewTermuxBridge.PACKAGE, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean overlayGranted(Context c) {
        try {
            ApplicationInfo info = c.getPackageManager().getApplicationInfo(NewTermuxBridge.PACKAGE, 0);
            AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode;
            if (Build.VERSION.SDK_INT >= 29) {
                mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, info.uid, NewTermuxBridge.PACKAGE);
            } else {
                mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, info.uid, NewTermuxBridge.PACKAGE);
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Keep the setup controls readable even when the device overrides dialog colors. */
    static void stylePanel(LinearLayout panel) {
        panel.setBackgroundColor(0xFF17151F);
        for (int i = 0; i < panel.getChildCount(); i++) {
            android.view.View child = panel.getChildAt(i);
            if (!(child instanceof TextView)) continue;
            TextView label = (TextView) child;
            label.setTextColor(0xFFFFFFFF);
            if (child instanceof Button && !(child instanceof Switch)) {
                label.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF42385C));
            }
        }
    }

    static void show(Activity activity) {
        show(activity, null);
    }

    static void show(Activity activity, android.app.Dialog overlay) {
        NewTermuxBridge.attach(activity);
        settingsOverlay = overlay;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(36, 12, 36, 8);

        TextView status = new TextView(activity);
        box.addView(status);

        Button install = new Button(activity);
        box.addView(install);

        Switch commands = new Switch(activity);
        commands.setText("Allow this app to run NewTermux commands");
        box.addView(commands);

        Switch external = new Switch(activity);
        external.setText("Allow external apps in NewTermux");
        box.addView(external);

        Switch drawOver = new Switch(activity);
        drawOver.setText("Let NewTermux come to the front");
        box.addView(drawOver);

        TextView note = new TextView(activity);
        note.setText("These start off. Turning one on asks for that permission.\n\n"
            + "Commands: RUN_COMMAND permission so installs and MCP can start shells.\n\n"
            + "External apps: edits ~/.termux/termux.properties (allow-external-apps). Required for any RUN_COMMAND from LocalFrontier. Turning it on opens a folder picker — grant NewTermux home, not Downloads.\n\n"
            + "Draw over other apps: optional; only if you want NewTermux brought to the front.");
        box.addView(note);

        final boolean[] syncing = {false};
        Runnable paint = () -> {
            syncing[0] = true;
            boolean have = installed(activity);
            boolean granted = activity.checkSelfPermission(NewTermuxBridge.PERMISSION) == PackageManager.PERMISSION_GRANTED;
            String base = have ? "NewTermux is installed." : "NewTermux is not installed.";
            if (have && externalAppsEnabled(activity) && !externalAppsEffective(activity)) {
                base += " allow-external-apps is not set in ~/.termux/termux.properties yet — turn External apps off and on, grant NewTermux home, or use the manual command.";
            }
            status.setText(base);
            install.setText(have ? "Open NewTermux" : "Install NewTermux");
            commands.setChecked(commandsEnabled(activity) && granted);
            external.setChecked(externalAppsEnabled(activity) || pendingAllow);
            drawOver.setChecked(overlayGranted(activity));
            syncing[0] = false;
        };
        refresh = paint;
        paint.run();

        install.setOnClickListener(v -> {
            if (installed(activity)) openTermux(activity);
            else openInstall(activity);
        });
        commands.setOnCheckedChangeListener((button, on) -> {
            if (syncing[0]) return;
            EngineSetup.prefs(activity).edit().putBoolean(PREF_COMMANDS, on).apply();
            if (!on) return;
            if (!installed(activity)) {
                EngineSetup.prefs(activity).edit().putBoolean(PREF_COMMANDS, false).apply();
                paint.run();
                openInstall(activity);
                Toast.makeText(activity, "Install NewTermux first.", Toast.LENGTH_LONG).show();
                return;
            }
            if (activity.checkSelfPermission(NewTermuxBridge.PERMISSION) != PackageManager.PERMISSION_GRANTED) {
                pending = activity;
                activity.requestPermissions(new String[]{NewTermuxBridge.PERMISSION}, RUN_PERMISSION_REQUEST);
            }
        });
        external.setOnCheckedChangeListener((button, on) -> {
            if (syncing[0]) return;
            if (!installed(activity)) {
                paint.run();
                openInstall(activity);
                Toast.makeText(activity, "Install NewTermux first.", Toast.LENGTH_LONG).show();
                return;
            }
            applyExternal(activity, on, paint);
        });
        drawOver.setOnCheckedChangeListener((button, on) -> {
            if (syncing[0]) return;
            if (!installed(activity)) {
                paint.run();
                openInstall(activity);
                return;
            }
            if (on == overlayGranted(activity)) return;
            openOverlaySettings(activity);
            paint.run();
        });

        stylePanel(box);
        AlertDialog dialog = new AlertDialog.Builder(activity)
            .setTitle("Set up NewTermux")
            .setView(box)
            .setNegativeButton("Close", (d, w) -> refresh = null)
            .setOnDismissListener(d -> { refresh = null; settingsOverlay = null; })
            .create();
        McpSettings.attachOverlay(dialog, settingsOverlay);
        dialog.show();
    }

    static void onPermissionResult(Activity activity, int code, int[] results) {
        if (code != RUN_PERMISSION_REQUEST) return;
        boolean granted = results != null && results.length > 0
            && results[0] == PackageManager.PERMISSION_GRANTED;
        if (!granted) EngineSetup.prefs(activity).edit().putBoolean(PREF_COMMANDS, false).apply();
        pending = null;
        if (refresh != null) refresh.run();
        Toast.makeText(activity, granted ? "NewTermux commands allowed." : "NewTermux command permission stayed off.", Toast.LENGTH_LONG).show();
    }

    static void onActivityResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (requestCode != TREE_REQUEST) return;
        boolean allow = pendingAllow;
        pendingAllow = false;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            EngineSetup.prefs(activity).edit().putBoolean(PREF_EXTERNAL, false).apply();
            if (refresh != null) refresh.run();
            offerManual(activity, allow, "Folder access was not granted.");
            return;
        }
        Uri tree = data.getData();
        int grantedFlags = data.getFlags();
        try {
            if ((grantedFlags & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
                activity.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if ((grantedFlags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0)
                activity.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception ignored) {}
        if (!looksLikeTermuxHome(activity.getContentResolver(), tree)) {
            EngineSetup.prefs(activity).edit().putBoolean(PREF_EXTERNAL, false).apply();
            if (refresh != null) refresh.run();
            offerManual(activity, allow, "That folder does not look like NewTermux home. Pick the Termux home folder from the picker menu, not Downloads or Documents.");
            return;
        }
        EngineSetup.prefs(activity).edit().putString(PREF_TREE, tree.toString()).apply();
        if (!writeProperties(activity, tree, allow)) {
            EngineSetup.prefs(activity).edit().putBoolean(PREF_EXTERNAL, false).apply();
            if (refresh != null) refresh.run();
            offerManual(activity, allow, "Could not write ~/.termux/termux.properties in the folder you chose.");
            return;
        }
        finishExternal(activity, allow);
    }

    static void onResume(Activity activity) {
        if (refresh != null) refresh.run();
    }

    private static void applyExternal(Activity activity, boolean allow, Runnable paint) {
        if (!allow) {
            Uri tree = savedTree(activity);
            if (tree == null || !writeProperties(activity, tree, false)) {
                paint.run();
                offerManual(activity, false, "Could not update NewTermux settings.");
                return;
            }
            finishExternal(activity, false);
            paint.run();
            return;
        }
        Uri tree = savedTree(activity);
        if (tree != null && writeProperties(activity, tree, true)) {
            finishExternal(activity, true);
            paint.run();
            return;
        }
        pendingAllow = true;
        paint.run();
        AlertDialog explain = new AlertDialog.Builder(activity)
            .setTitle("Grant access to NewTermux home")
            .setMessage(FOLDER_HELP)
            .setPositiveButton("Open folder picker", (d, w) -> openHomeTree(activity, allow, paint))
            .setNegativeButton("Cancel", (d, w) -> {
                pendingAllow = false;
                EngineSetup.prefs(activity).edit().putBoolean(PREF_EXTERNAL, false).apply();
                paint.run();
            })
            .setOnCancelListener(d -> {
                pendingAllow = false;
                EngineSetup.prefs(activity).edit().putBoolean(PREF_EXTERNAL, false).apply();
                paint.run();
            })
            .create();
        McpSettings.attachOverlay(explain, settingsOverlay);
        explain.show();
    }

    private static void openHomeTree(Activity activity, boolean allow, Runnable paint) {
        pendingAllow = true;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        Uri initial = DocumentsContract.buildDocumentUri(AUTHORITY, "/data/data/com.termux/files/home");
        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initial);
        try {
            activity.startActivityForResult(intent, TREE_REQUEST);
        } catch (Exception e) {
            pendingAllow = false;
            EngineSetup.prefs(activity).edit().putBoolean(PREF_EXTERNAL, false).apply();
            paint.run();
            offerManual(activity, allow, "This device could not open the folder picker.");
        }
    }

    private static boolean reloading;

    private static void finishExternal(Activity activity, boolean allow) {
        EngineSetup.prefs(activity).edit().putBoolean(PREF_EXTERNAL, allow).apply();
        if (refresh != null) refresh.run();
        // RUN_COMMAND still uses the old setting. The reload receiver is registered only
        // while NewTermux is visible. Bring it forward before sending the same package-
        // scoped broadcast used by termux-reload-settings, including when turning off.
        reloading = true;
        Toast.makeText(activity, "NewTermux settings saved. Return here after NewTermux opens.",
                Toast.LENGTH_LONG).show();
        openTermux(activity);
    }

    static void onStop(Activity activity) {
        if (!reloading) return;
        reloading = false;
        try {
            activity.sendBroadcast(new Intent("com.termux.app.reload_style")
                    .setPackage(NewTermuxBridge.PACKAGE));
        } catch (SecurityException blocked) {
            Toast.makeText(activity, "Run termux-reload-settings in NewTermux.", Toast.LENGTH_LONG).show();
        }
    }

    private static void offerManual(Activity activity, boolean allow, String reason) {
        String command = manualCommand(allow);
        AlertDialog manual = new AlertDialog.Builder(activity)
            .setTitle("Set the NewTermux dotfile manually")
            .setMessage(reason + "\n\n" + FOLDER_HELP + "\n\nOr run this inside NewTermux:\n\n" + command)
            .setPositiveButton("Copy and open NewTermux", (d, w) -> {
                ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("NewTermux setup", command));
                openTermux(activity);
            })
            .setNegativeButton("Cancel", null)
            .create();
        McpSettings.attachOverlay(manual, settingsOverlay);
        manual.show();
    }

    private static boolean looksLikeTermuxHome(ContentResolver resolver, Uri tree) {
        try {
            String homeId = DocumentsContract.getTreeDocumentId(tree);
            if (homeId == null || homeId.isEmpty()) return false;
            if ("home".equals(homeId) || homeId.endsWith("/home")) return true;
            return documentExists(resolver, tree, childId(homeId, ".termux"));
        } catch (Exception e) {
            return false;
        }
    }

    static String manualCommand(boolean allow) {
        String value = allow ? "true" : "false";
        return "python -c 'from pathlib import Path\n"
            + "p=Path.home()/\".termux\"/\"termux.properties\"\n"
            + "p.parent.mkdir(parents=True, exist_ok=True)\n"
            + "t=p.read_text() if p.exists() else \"\"\n"
            + "lines=[]\n"
            + "seen=False\n"
            + "for line in t.splitlines():\n"
            + "    bare=line.lstrip(\"#\").strip()\n"
            + "    if bare.startswith(\"allow-external-apps\") and \"=\" in bare.split(\"allow-external-apps\",1)[1]:\n"
            + "        if not seen:\n"
            + "            lines.append(\"allow-external-apps = " + value + "\")\n"
            + "            seen=True\n"
            + "    else:\n"
            + "        lines.append(line)\n"
            + "if not seen: lines.append(\"allow-external-apps = " + value + "\")\n"
            + "p.write_text(\"\\n\".join(lines)+\"\\n\")' && termux-reload-settings";
    }

    private static Uri savedTree(Context c) {
        String raw = EngineSetup.prefs(c).getString(PREF_TREE, "");
        if (raw == null || raw.isEmpty()) return null;
        return Uri.parse(raw);
    }

    static String writePromptDraft(Context c, String name, String text) throws Exception {
        Uri tree = savedTree(c);
        if (tree == null) throw new IllegalStateException("Grant access to NewTermux home in Set up NewTermux first.");
        if (!name.matches("lf-prompt-[a-f0-9-]+\\.txt")) throw new IllegalArgumentException("Invalid prompt draft name");
        ContentResolver resolver = c.getContentResolver();
        String homeId = DocumentsContract.getTreeDocumentId(tree);
        String id = childId(homeId, name);
        Uri file = documentUri(tree, id);
        if (!documentExists(resolver, tree, id)) {
            file = DocumentsContract.createDocument(resolver, documentUri(tree, homeId), "text/plain", name);
            if (file == null) throw new IllegalStateException("Could not create the prompt draft in NewTermux home.");
        }
        try (OutputStream out = resolver.openOutputStream(file, "wt")) {
            if (out == null) throw new IllegalStateException("Could not write the prompt draft.");
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return "/data/data/com.termux/files/home/" + name;
    }

    static String readPromptDraft(Context c, String name) throws Exception {
        Uri tree = savedTree(c);
        if (tree == null || !name.matches("lf-prompt-[a-f0-9-]+\\.txt"))
            throw new IllegalStateException("NewTermux home access is unavailable.");
        ContentResolver resolver = c.getContentResolver();
        String id = childId(DocumentsContract.getTreeDocumentId(tree), name);
        if (!documentExists(resolver, tree, id)) throw new IllegalStateException("The prompt draft was not found.");
        return readUtf8(resolver, documentUri(tree, id));
    }

    static void deletePromptDraft(Context c, String name) {
        try {
            Uri tree = savedTree(c);
            if (tree == null || !name.matches("lf-prompt-[a-f0-9-]+\\.txt")) return;
            String id = childId(DocumentsContract.getTreeDocumentId(tree), name);
            if (documentExists(c.getContentResolver(), tree, id))
                DocumentsContract.deleteDocument(c.getContentResolver(), documentUri(tree, id));
        } catch (Exception ignored) {}
    }

    private static boolean writeProperties(Context c, Uri tree, boolean allow) {
        try {
            ContentResolver resolver = c.getContentResolver();
            String homeId = DocumentsContract.getTreeDocumentId(tree);
            String dirId = childId(homeId, ".termux");
            String fileId = childId(dirId, "termux.properties");
            if (!documentExists(resolver, tree, dirId)) {
                Uri created = DocumentsContract.createDocument(
                    resolver, documentUri(tree, homeId), DocumentsContract.Document.MIME_TYPE_DIR, ".termux");
                if (created == null) return false;
                dirId = DocumentsContract.getDocumentId(created);
                fileId = childId(dirId, "termux.properties");
            }
            Uri file = documentUri(tree, fileId);
            String current = "";
            if (documentExists(resolver, tree, fileId)) {
                current = readUtf8(resolver, file);
            } else {
                Uri created = DocumentsContract.createDocument(
                    resolver, documentUri(tree, dirId), "text/plain", "termux.properties");
                if (created == null) return false;
                file = created;
            }
            String next = NewTermuxProperties.rewriteAllowExternalApps(current, allow);
            try (OutputStream out = resolver.openOutputStream(file, "wt")) {
                if (out == null) return false;
                out.write(next.getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String childId(String parent, String name) {
        if (parent.endsWith("/")) return parent + name;
        return parent + "/" + name;
    }

    private static Uri documentUri(Uri tree, String documentId) {
        return DocumentsContract.buildDocumentUriUsingTree(tree, documentId);
    }

    private static boolean documentExists(ContentResolver resolver, Uri tree, String documentId) {
        try (Cursor cursor = resolver.query(documentUri(tree, documentId),
                new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID}, null, null, null)) {
            return cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }

    private static String readUtf8(ContentResolver resolver, Uri file) throws Exception {
        try (InputStream in = resolver.openInputStream(file)) {
            if (in == null) return "";
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static void openInstall(Activity activity) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(INSTALL_URL)));
        } catch (Exception e) {
            Toast.makeText(activity, "Install NewTermux from " + INSTALL_URL, Toast.LENGTH_LONG).show();
        }
    }

    private static void openTermux(Activity activity) {
        Intent launch = activity.getPackageManager().getLaunchIntentForPackage(NewTermuxBridge.PACKAGE);
        if (launch == null) {
            openInstall(activity);
            return;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(launch);
    }

    private static void openOverlaySettings(Activity activity) {
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:" + NewTermuxBridge.PACKAGE));
        try {
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, "Turn on Draw over other apps for NewTermux if you want it brought forward.", Toast.LENGTH_LONG).show();
        }
    }
}
