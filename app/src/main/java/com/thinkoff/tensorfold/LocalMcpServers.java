package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.security.SecureRandom;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Starts the existing local MCP servers inside NewTermux and saves their HTTP urls.
 * The servers themselves are upstream packages. This class only installs, starts,
 * and stops them after the user turns that switch on. Catalog availability is
 * separate from the runtime policy: socket providers may be kept running, while
 * in-process stdio providers launch only when opened by MCP.
 */
final class LocalMcpServers {
    static final int SOCKET_PORT = 8766, ADB_PORT = 8767, TERMUX_PORT = 8768, ZWORD_PORT = 8769;
    static final String SOCKET_URL = "http://127.0.0.1:" + SOCKET_PORT + "/mcp";
    static final String TERMUX_URL = "http://127.0.0.1:" + TERMUX_PORT + "/mcp";
    static final String ADB_URL = "http://127.0.0.1:" + ADB_PORT + "/mcp";
    static final String LEGACY_SOCKET_URL = "http://127.0.0.1:8000/mcp";
    static final String LEGACY_TERMUX_URL = "http://127.0.0.1:8081/mcp";
    static final String LEGACY_ADB_URL = "http://127.0.0.1:3331/mcp";
    static final String LEGACY_ZWORD_URL = "http://127.0.0.1:8765/mcp";
    static final String LEGACY_ZWORD_URL_2 = "http://127.0.0.1:8766/mcp";
    static final String ZWORD_URL = "http://127.0.0.1:" + ZWORD_PORT + "/mcp";
    static final String MCP_SOCKET_COMMIT = "219988634497fb682f4fcb41fa5c458e75c0cdee";
    static final String TERMUX_MCP_VERSION = "0.15.0";
    static final String ADBMCP_VERSION = "0.8.0";
    static final String ZWORD_COMMIT = "30b3688440c11e5562072f866a3b3aba4256ecd2";
    static final String ADBMCP_JS = "$PREFIX/lib/node_modules/@yhuangsh/adbmcp/dist/index.js";
    static final String PREF_ADB_TOKEN = "phone_mcp_adb_token";
    static final String PREF_TERMUX_TOKEN = "phone_mcp_termux_token";
    static final String PREF_ZWORD_TOKEN = "phone_mcp_zword_token";
    private static final int INSTALL_TIMEOUT_MS = 20 * 60 * 1000;
    private static final int ZWORD_TIMEOUT_MS = 60 * 60 * 1000;
    private static final int START_TIMEOUT_MS = 45000;

    private LocalMcpServers() {}

    static void ensureCatalog(Activity activity) {
        try {
            new McpSettings(activity).ensureSuiteCatalog();
        } catch (Exception ignored) {}
    }

    /** Saved bearer token from a prior start, without generating a new one. */
    static String optionalHttpToken(android.content.Context activity, String pref) {
        String saved = EngineSetup.prefs(activity).getString(pref, "");
        if (saved == null) return "";
        boolean valid = PREF_TERMUX_TOKEN.equals(pref) ? validTermuxToken(saved) : saved.matches("[0-9a-f]{64}");
        return valid ? saved : "";
    }

    static void show(Activity activity) {
        show(activity, null);
    }

    static void show(Activity activity, android.app.Dialog settingsOverlay) {
        NewTermuxBridge.attach(activity);
        ensureCatalog(activity);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(activity.getResources().getDimensionPixelSize(R.dimen.local_mcp_dialog_padding_horizontal),
                activity.getResources().getDimensionPixelSize(R.dimen.local_mcp_dialog_padding_top),
                activity.getResources().getDimensionPixelSize(R.dimen.local_mcp_dialog_padding_horizontal),
                activity.getResources().getDimensionPixelSize(R.dimen.local_mcp_dialog_padding_bottom));

        TextView status = cardText(activity, "Checking NewTermux access…", true);
        box.addView(status, sectionParams(activity, 0));

        addSection(box, activity, "Install providers", "Packages run inside NewTermux. Install them once, then start only the providers you need.");
        Button install = new Button(activity);
        install.setText("Install adb, mcp-socket, adbmcp, and termux-mcp");
        box.addView(install);

        Button installZword = new Button(activity);
        installZword.setText("Install zword");
        box.addView(installZword);

        Button getNewTermux = new Button(activity);
        getNewTermux.setText("Get NewTermux APK");
        getNewTermux.setOnClickListener(v -> guideNewTermuxInstall(activity));
        box.addView(getNewTermux);

        Button configureTermux = new Button(activity);
        configureTermux.setText("Configure NewTermux permissions");
        configureTermux.setOnClickListener(v -> NewTermuxSetup.show(activity, settingsOverlay));
        box.addView(configureTermux);

        Button installTermuxApi = new Button(activity);
        installTermuxApi.setText("Install Termux:API for NewTermux");
        installTermuxApi.setOnClickListener(v -> TermuxApiInstaller.start(activity));
        if ("github".equals(BuildConfig.FLAVOR)) box.addView(installTermuxApi);

        addSection(box, activity, "Socket providers", "Switch on to start and keep a NewTermux process running. Switch off to stop it. Catalog access is managed separately.");
        Switch socket = serviceCard(activity, box, "mcp-socket", "127.0.0.1:" + SOCKET_PORT,
                "TCP connections, including persistent sessions");
        Switch adb = serviceCard(activity, box, "adbmcp", "127.0.0.1:" + ADB_PORT,
                "Tools for devices connected through Android Debug Bridge");
        Button connectAdb = new Button(activity);
        connectAdb.setText("Pair this phone with adbmcp");
        connectAdb.setOnClickListener(v -> showAdbPair(activity, settingsOverlay));
        box.addView(connectAdb);
        Button adbHelp = new Button(activity);
        adbHelp.setText("Manual adbmcp connection help and last error");
        adbHelp.setOnClickListener(v -> showAdbHelp(activity, settingsOverlay, lastAdbError));
        box.addView(adbHelp);
        Switch termux = serviceCard(activity, box, "termux-mcp", "127.0.0.1:" + TERMUX_PORT,
                "Phone features exposed by Termux:API");
        Switch zword = serviceCard(activity, box, "zword", "127.0.0.1:" + ZWORD_PORT,
                "Documents and binaries in the LocalFrontier import folder");

        addSection(box, activity, "About this setup", "Connect API: 8765 · MCP: 8766–8769\n"
            + "Providers run on loopback inside NewTermux. adbmcp needs a paired ADB device. "
            + "Termux:API features need the matching companion app.");

        final boolean[] syncing = {false};
        Runnable paint = () -> {
            syncing[0] = true;
            String blocked = NewTermuxBridge.blockedReason(activity);
            status.setText(blocked == null
                ? "NewTermux commands are allowed."
                : blocked);
            syncing[0] = false;
        };
        paint.run();

        install.setOnClickListener(v -> runUserAction(activity, "Installing local MCP servers…", () -> {
            requireCommands(activity);
            JSONObject result = run(installScript(), INSTALL_TIMEOUT_MS);
            if (result.optInt("exitCode", -1) != 0) {
                throw new IllegalStateException(shortResult(result, "Install failed"));
            }
            return "Local MCP servers installed in NewTermux.";
        }, paint));

        installZword.setOnClickListener(v -> runUserAction(activity, "Installing zword in NewTermux…", () -> {
            requireCommands(activity);
            JSONObject result = run(installZwordScript(), ZWORD_TIMEOUT_MS);
            if (result.optInt("exitCode", -1) != 0) {
                throw new IllegalStateException(shortResult(result, "zword install failed"));
            }
            return "zword installed in NewTermux.";
        }, paint));

        bind(activity, status, socket, null, syncing, paint, () -> {
            requireCommands(activity);
            JSONObject result = run(startSocketScript(), START_TIMEOUT_MS);
            if (result.optInt("exitCode", -1) != 0) {
                throw new IllegalStateException(shortResult(result, "mcp-socket did not start"));
            }
            remember(activity, SOCKET_URL, "");
            return "mcp-socket started and added to MCP catalog.";
        }, () -> stop(activity, "mcp-socket"));

        bind(activity, status, adb, error -> {
            lastAdbError = error;
            if (!activity.isFinishing() && !activity.isDestroyed())
                showAdbHelp(activity, settingsOverlay, error);
        }, syncing, paint, () -> {
            requireCommands(activity);
            String token = savedToken(activity, PREF_ADB_TOKEN);
            JSONObject result = run(startAdbScript(token), START_TIMEOUT_MS);
            if (result.optInt("exitCode", -1) != 0) {
                throw new IllegalStateException(adbFailure(result, token));
            }
            remember(activity, ADB_URL, token);
            return "adbmcp started and added to MCP catalog.";
        }, () -> stop(activity, "adbmcp"));

        bind(activity, status, termux, null, syncing, paint, () -> {
            requireCommands(activity);
            JSONObject result = run(startTermuxScript(), START_TIMEOUT_MS);
            if (result.optInt("exitCode", -1) != 0) {
                throw new IllegalStateException(shortResult(result, "termux-mcp did not start"));
            }
            String token = parseToken(result.optString("stdout", ""));
            EngineSetup.prefs(activity).edit().putString(PREF_TERMUX_TOKEN, token).apply();
            remember(activity, TERMUX_URL, token);
            return "termux-mcp started and added to MCP catalog.";
        }, () -> stop(activity, "termux-mcp"));

        bind(activity, status, zword, null, syncing, paint, () -> {
            requireCommands(activity);
            String token = savedToken(activity, PREF_ZWORD_TOKEN);
            JSONObject result = run(startZwordScript(token), START_TIMEOUT_MS);
            if (result.optInt("exitCode", -1) != 0) {
                throw new IllegalStateException(shortResult(result, "zword did not start"));
            }
            remember(activity, ZWORD_URL, token);
            ServerMode.ensureStarted(activity);
            return "zword started and added to MCP catalog.";
        }, () -> stop(activity, "zword"));


        ScrollView scroll = new ScrollView(activity);
        NewTermuxSetup.stylePanel(box);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(activity)
            .setTitle("Local MCP servers")
            .setView(scroll)
            .setNegativeButton("Close", null)
            .create();
        McpSettings.attachOverlay(dialog, settingsOverlay);
        dialog.show();
        if (NewTermuxBridge.blockedReason(activity) == null)
            readProcesses(activity, dialog, status, syncing, socket, adb, termux, zword);
    }

    /** Check the actual NewTermux processes without registering providers or starting a server. */
    private static void readProcesses(Activity activity, AlertDialog dialog, TextView status,
                                      boolean[] syncing, Switch... toggles) {
        String[] names = {"mcp-socket", "adbmcp", "termux-mcp", "zword"};
        for (Switch toggle : toggles) toggle.setEnabled(false);
        status.setText("Checking local servers…");
        new Thread(() -> {
            boolean[] running = new boolean[names.length];
            String message = "Switches show running NewTermux processes; providers remain enabled in the MCP catalog.";
            try {
                StringBuilder script = new StringBuilder(env()).append(PROCESS_CHECK);
                for (String name : names)
                    script.append("if managed ").append(name).append("; then echo ").append(name).append("; fi\n");
                JSONObject result = run(script.toString(), START_TIMEOUT_MS);
                if (result.optInt("exitCode", -1) != 0)
                    throw new IllegalStateException(shortResult(result, "Process check failed"));
                java.util.List<String> lines = java.util.Arrays.asList(result.optString("stdout").split("\\R"));
                for (int i = 0; i < names.length; i++) running[i] = lines.contains(names[i]);
            } catch (Exception e) {
                message = "Could not check local servers: " + e.getMessage();
            }
            String summary = message;
            activity.runOnUiThread(() -> {
                if (!dialog.isShowing()) return;
                syncing[0] = true;
                for (int i = 0; i < toggles.length; i++) {
                    toggles[i].setChecked(running[i]);
                    toggles[i].setEnabled(true);
                }
                syncing[0] = false;
                status.setText(summary);
            });
        }, "local-mcp-status").start();
    }

    static void ensureApiCommands() throws Exception {
        JSONObject result = run(env() + "set -e\ncommand -v termux-download >/dev/null || pkg install -y termux-api\ncommand -v termux-download", INSTALL_TIMEOUT_MS);
        if (result.optInt("exitCode", -1) != 0)
            throw new IllegalStateException(shortResult(result, "Could not install termux-api"));
    }

    static String installScript() {
        return env()
            + "set -e\n"
            + "mkdir -p \"$HOME/LocalFrontier-mcp\"\n"
            + "pkg install -y nodejs-lts git android-tools python-cryptography python-rpds-py termux-api\n"
            + "command -v termux-download >/dev/null\n"
            + "python -m pip install --extra-index-url https://termux-user-repository.github.io/pypi/ 'mcp>=1.28.0,<2'\n"
            + "if [ ! -d \"$HOME/LocalFrontier-mcp/mcp-socket/.git\" ]; then\n"
            + "  git clone https://github.com/cinit/mcp-socket.git \"$HOME/LocalFrontier-mcp/mcp-socket\"\n"
            + "fi\n"
            + "git -C \"$HOME/LocalFrontier-mcp/mcp-socket\" fetch origin " + MCP_SOCKET_COMMIT + "\n"
            + "git -C \"$HOME/LocalFrontier-mcp/mcp-socket\" checkout --detach " + MCP_SOCKET_COMMIT + "\n"
            + "python -m pip install \"$HOME/LocalFrontier-mcp/mcp-socket\"\n"
            + "python -m pip install 'termux-mcp==" + TERMUX_MCP_VERSION + "'\n"
            + "npm install -g @yhuangsh/adbmcp@" + ADBMCP_VERSION + "\n"
            + "test -f \"" + ADBMCP_JS + "\"\n"
            + "node --check \"" + ADBMCP_JS + "\"\n";
    }

    static String installZwordScript() {
        return env()
            + "set -e\n"
            + "mkdir -p \"$HOME/LocalFrontier-mcp\"\n"
            + "if command -v zword-mcp >/dev/null 2>&1; then zword-mcp --version; exit 0; fi\n"
            + "pkg install -y rust clang git\n"
            + "if [ ! -d \"$HOME/LocalFrontier-mcp/zword/.git\" ]; then\n"
            + "  git clone https://github.com/brianreborn/zword.git \"$HOME/LocalFrontier-mcp/zword\"\n"
            + "fi\n"
            + "git -C \"$HOME/LocalFrontier-mcp/zword\" fetch origin " + ZWORD_COMMIT + "\n"
            + "git -C \"$HOME/LocalFrontier-mcp/zword\" checkout --detach " + ZWORD_COMMIT + "\n"
            + "cargo build --locked --release --bin zword-mcp --manifest-path \"$HOME/LocalFrontier-mcp/zword/Cargo.toml\"\n"
            + "install -m 700 \"$HOME/LocalFrontier-mcp/zword/target/release/zword-mcp\" \"$PREFIX/bin/zword-mcp\"\n"
            + "zword-mcp --version\n";
    }

    static String startSocketScript() {
        return env()
            + httpReadyHelpers()
            + "set -e\n"
            + "mkdir -p \"$HOME/LocalFrontier-mcp\"\n"
            + waitOrStartHttp(SOCKET_PORT, "mcp-socket", ""
            + "command -v mcp-socket >/dev/null\n"
            + "nohup mcp-socket --transport streamable-http --host 127.0.0.1 --port " + SOCKET_PORT + " --allow-private-network"
            + " >>\"$log\" 2>&1 &\n"
            + "echo $! >\"$pidfile\"\n");
    }

    static String startTermuxScript() {
        return env()
            + httpReadyHelpers()
            + "set -e\n"
            + "mkdir -p \"$HOME/LocalFrontier-mcp\"\n"
            + "export TERMUX_MCP_AUTH=on\n"
            + "export TERMUX_NATIVE_MCP_HOST=127.0.0.1\n"
            + "export TERMUX_NATIVE_MCP_PORT=" + TERMUX_PORT + "\n"
            + "log=\"$HOME/LocalFrontier-mcp/termux-mcp.log\"\n"
            + "pidfile=\"$HOME/LocalFrontier-mcp/termux-mcp.pid\"\n"
            + "if http_ready " + TERMUX_PORT + "; then termux-mcp token; exit 0; fi\n"
            + "stale_pid \"$pidfile\"\n"
            + "nohup termux-native-mcp >>\"$log\" 2>&1 &\n"
            + "echo $! >\"$pidfile\"\n"
            + "wait_http " + TERMUX_PORT + " \"$pidfile\" \"$log\"\n"
            + "termux-mcp token\n";
    }

    static String startAdbScript(String token) {
        return startAdbScript(token, null);
    }

    static String startAdbScript(String token, String targetSerial) {
        String safe = requireToken(token);
        String serial = targetSerial == null
            ? "serial=$(adb devices | awk 'NR>1 && $2==\"device\" {print $1; exit}')\n"
            : "serial='" + requireAdbSerial(targetSerial) + "'\n";
        return env()
            + httpReadyHelpers()
            + "set -e\n"
            + "mkdir -p \"$HOME/LocalFrontier-mcp\"\n"
            + serial
            + "if [ -z \"$serial\" ]; then echo 'NewTermux adb has no connected device. In NewTermux run: adb connect 127.0.0.1:<wireless-debug-port>'; adb devices; exit 2; fi\n"
            + "export ADB_PATH=\"$PREFIX/bin/adb\"\n"
            + "export ADBMCP_ALLOWED_DEVICES=\"$serial\"\n"
            + "export ADBMCP_HTTP_TOKEN='" + safe + "'\n"
            + "log=\"$HOME/LocalFrontier-mcp/adbmcp.log\"\n"
            + "pidfile=\"$HOME/LocalFrontier-mcp/adbmcp.pid\"\n"
            + waitOrStartHttp(ADB_PORT, "adbmcp", ""
            + "test -f \"" + ADBMCP_JS + "\"\n"
            + "nohup node \"" + ADBMCP_JS + "\" --http --host 127.0.0.1 --port " + ADB_PORT + " >>\"$log\" 2>&1 &\n"
            + "echo $! >\"$pidfile\"\n");
    }

    static String adbPairScript(String pairingPort, String pairingCode, String connectPort) {
        String pairing = requireAdbPort(pairingPort, "pairing port");
        String code = requirePairingCode(pairingCode);
        String serial = adbSerial(connectPort);
        return env()
            + "set -e\n"
            + "adb pair '127.0.0.1:" + pairing + "' '" + code + "'\n"
            + "adb connect '" + serial + "'\n"
            + "if ! adb devices | awk '$1==\"" + serial + "\" && $2==\"device\" {found=1} END {exit !found}'; then\n"
            + "  echo 'Wireless debugging paired, but adb did not list the phone as device.' >&2\n"
            + "  adb devices >&2\n"
            + "  exit 2\n"
            + "fi\n"
            + "echo 'Wireless debugging connection ready.'\n";
    }

    static String adbSerial(String connectPort) {
        return "127.0.0.1:" + requireAdbPort(connectPort, "wireless debugging port");
    }

    private static String requireAdbSerial(String serial) {
        if (serial == null || !serial.matches("127\\.0\\.0\\.1:[1-9][0-9]{0,4}"))
            throw new IllegalArgumentException("ADB device address is invalid");
        int port = Integer.parseInt(serial.substring(serial.lastIndexOf(':') + 1));
        if (port > 65535) throw new IllegalArgumentException("ADB device port is invalid");
        return serial;
    }

    private static String requireAdbPort(String raw, String label) {
        String port = raw == null ? "" : raw.trim();
        if (!port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535)
            throw new IllegalArgumentException("Enter a valid " + label + " (1–65535)");
        return port;
    }

    private static String requirePairingCode(String raw) {
        String code = raw == null ? "" : raw.replaceAll("\\s", "");
        if (!code.matches("[0-9]{6}")) throw new IllegalArgumentException("Enter the six-digit pairing code");
        return code;
    }

    private static EditText numberField(Activity activity, String hint, int maxLength, boolean secret) {
        EditText field = new EditText(activity);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | (secret ? android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD : 0));
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maxLength)});
        return field;
    }

    private static void labeledField(Activity activity, LinearLayout parent, String label, EditText field) {
        LinearLayout group = card(activity);
        TextView caption = cardText(activity, label, true);
        caption.setTextSize(14);
        group.addView(caption);
        group.addView(field, sectionParams(activity, 4));
        parent.addView(group, sectionParams(activity, 8));
    }

    private static void showAdbPair(Activity activity, android.app.Dialog overlay) {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        content.setPadding(pad, pad / 2, pad, pad / 2);
        TextView instructions = cardText(activity,
                "1  Open Wireless debugging and choose Pair device with pairing code.\n"
                + "2  Enter the pairing details and the separate debugging port.\n"
                + "3  Pair and start adbmcp on this phone.", false);
        instructions.setPadding(pad, pad, pad, pad);
        android.graphics.drawable.GradientDrawable guide = new android.graphics.drawable.GradientDrawable();
        guide.setColor(0xFF24212F);
        guide.setCornerRadius(dp(activity, 14));
        guide.setStroke(dp(activity, 1), 0xFF454052);
        instructions.setBackground(guide);
        content.addView(instructions, sectionParams(activity, 6));
        EditText pairingPort = numberField(activity, "Pairing port", 5, false);
        EditText pairingCode = numberField(activity, "Six-digit pairing code", 6, true);
        EditText connectPort = numberField(activity, "Wireless debugging port", 5, false);
        labeledField(activity, content, "Pairing port", pairingPort);
        labeledField(activity, content, "Six-digit pairing code", pairingCode);
        labeledField(activity, content, "Wireless debugging port", connectPort);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Connect this phone for adbmcp")
                .setView(content)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Open Developer options", null)
                .setPositiveButton("Pair and start", null)
                .create();
        McpSettings.attachOverlay(dialog, overlay);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            try {
                activity.startActivity(developerSettingsIntent());
            } catch (RuntimeException failure) {
                Toast.makeText(activity, "Could not open Developer options.", Toast.LENGTH_LONG).show();
            }
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            final String pairingPortValue = pairingPort.getText().toString().trim();
            final String pairingCodeValue = pairingCode.getText().toString().trim();
            final String connectPortValue = connectPort.getText().toString().trim();
            try {
                requireAdbPort(pairingPortValue, "pairing port");
                requirePairingCode(pairingCodeValue);
                requireAdbPort(connectPortValue, "wireless debugging port");
            } catch (IllegalArgumentException invalid) {
                Toast.makeText(activity, invalid.getMessage(), Toast.LENGTH_LONG).show();
                return;
            }
            dialog.dismiss();
            pairAndStartAdb(activity, pairingPortValue, pairingCodeValue, connectPortValue);
        });
    }

    static android.content.Intent developerSettingsIntent() {
        return new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(developerSettingsLaunchFlags());
    }

    static int developerSettingsLaunchFlags() {
        return android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                | android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT;
    }

    private static void pairAndStartAdb(Activity activity, String pairingPort, String pairingCode, String connectPort) {
        Toast.makeText(activity, "Pairing and starting adbmcp…", Toast.LENGTH_LONG).show();
        new Thread(() -> {
            String message;
            try {
                requireCommands(activity);
                JSONObject paired = run(adbPairScript(pairingPort, pairingCode, connectPort), START_TIMEOUT_MS);
                if (paired.optInt("exitCode", -1) != 0)
                    throw new IllegalStateException(redactPairingCode(shortResult(paired, "ADB pairing failed"), pairingCode));
                String serial = adbSerial(connectPort);
                String token = savedToken(activity, PREF_ADB_TOKEN);
                JSONObject started = run(startAdbScript(token, serial), START_TIMEOUT_MS);
                if (started.optInt("exitCode", -1) != 0)
                    throw new IllegalStateException(adbFailure(started, token));
                remember(activity, ADB_URL, token);
                lastAdbError = null;
                message = "Phone paired. adbmcp is running and available to new chats.";
            } catch (Exception failure) {
                String text = failure.getMessage() == null ? "Could not pair or start adbmcp." : failure.getMessage();
                message = redactPairingCode(text, pairingCode);
                lastAdbError = message;
            }
            String result = message;
            if (!activity.isFinishing() && !activity.isDestroyed())
                activity.runOnUiThread(() -> Toast.makeText(activity, result, Toast.LENGTH_LONG).show());
        }, "adbmcp-pair").start();
    }

    private static String redactPairingCode(String text, String pairingCode) {
        if (text == null || pairingCode == null || pairingCode.isEmpty()) return text;
        return text.replace(pairingCode, "[redacted]");
    }

    static String startZwordScript(String token) {
        String safe = requireToken(token);
        return env()
            + httpReadyHelpers()
            + "set -e\n"
            + "mkdir -p \"$HOME/LocalFrontier-mcp/zword-store\"\n"
            + "root=\"$HOME/storage/documents/LocalFrontier\"\n"
            + "if [ ! -d \"$root\" ]; then root=\"$HOME/LocalFrontier-mcp/zword-import\"; mkdir -p \"$root\"; fi\n"
            + "tokenfile=\"$HOME/LocalFrontier-mcp/zword.token\"\n"
            + "umask 077\n"
            + "printf '%s\\n' '" + safe + "' >\"$tokenfile\"\n"
            + "chmod 600 \"$tokenfile\"\n"
            + "log=\"$HOME/LocalFrontier-mcp/zword.log\"\n"
            + "pidfile=\"$HOME/LocalFrontier-mcp/zword.pid\"\n"
            // Older builds put zword on Connect's API port. A stale pid file may point at its replacement, so
            // identify the old listener by executable and exact bind address before starting the new instance.
            + "if [ -r \"$pidfile\" ]; then old_pid=$(cat \"$pidfile\"); case \"$old_pid\" in ''|*[!0-9]*) ;; *) "
            + "if [ -r \"/proc/$old_pid/cmdline\" ] && tr '\\000' ' ' <\"/proc/$old_pid/cmdline\" | grep -q 'zword-mcp'; then "
            + "kill \"$old_pid\" 2>/dev/null || true; sleep 1; fi ;; esac; fi\n"
            + "old_pids=$(ps -A -o pid=,comm=,args= | awk '$2 ~ /zword-mcp/ && $0 ~ /--listen 127[.]0[.]0[.]1:8765/ {print $1}')\n"
            + "for old_pid in $old_pids; do case \"$old_pid\" in ''|*[!0-9]*) continue ;; esac; "
            + "kill \"$old_pid\" 2>/dev/null || true; i=0; "
            + "while kill -0 \"$old_pid\" 2>/dev/null && [ \"$i\" -lt 10 ]; do sleep 0.2; i=$((i+1)); done; "
            + "if kill -0 \"$old_pid\" 2>/dev/null; then echo \"could not stop legacy zword PID $old_pid\" >&2; exit 1; fi; done\n"
            + waitOrStartHttp(ZWORD_PORT, "zword", ""
            + "command -v zword-mcp >/dev/null\n"
            + "export ZWORD_STATE_DIR=\"$HOME/LocalFrontier-mcp/zword-state\"\n"
            + "mkdir -p \"$ZWORD_STATE_DIR\"\n"
            + "nohup zword-mcp --listen 127.0.0.1:" + ZWORD_PORT + " --http-token-file \"$tokenfile\""
            + " --store \"$HOME/LocalFrontier-mcp/zword-store\" --import-root \"$root\" --no-local-session"
            + " >>\"$log\" 2>&1 &\n"
            + "echo $! >\"$pidfile\"\n");
    }

    /** Read-only NewTermux status for adb probes (does not start servers). */
    static String diagScript() {
        return env()
            + "set +e\n"
            + "echo bins:\n"
            + "command -v mcp-socket; command -v termux-native-mcp; command -v node; command -v zword-mcp\n"
            + "test -f \"" + ADBMCP_JS + "\" && echo adbmcp_js_ok || echo adbmcp_js_missing\n"
            + "echo adb_devices:\n"
            + "adb devices 2>&1\n"
            + "for f in mcp-socket adbmcp zword termux-mcp; do echo --- $f.log ---; tail -8 \"$HOME/LocalFrontier-mcp/$f.log\" 2>&1; done\n"
            + "for p in " + SOCKET_PORT + " " + ADB_PORT + " " + TERMUX_PORT + " " + ZWORD_PORT + "; do code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 http://127.0.0.1:$p/mcp 2>/dev/null); echo port_$p http_$code; done\n"
            + "code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 http://127.0.0.1:8765/health 2>/dev/null); echo connect_api_http_$code\n";
    }

    // A saved PID alone is unsafe after a service exits or the phone restarts.
    private static final String PROCESS_CHECK =
            "managed() {\n"
            + "  pidfile=\"$HOME/LocalFrontier-mcp/$1.pid\"\n"
            + "  [ -f \"$pidfile\" ] || return 1\n"
            + "  pid=$(cat \"$pidfile\") || return 1\n"
            + "  [[ $pid =~ ^[1-9][0-9]+$ ]] || return 1\n"
            + "  [ -r /proc/$pid/cmdline ] || return 1\n"
            + "  local -a argv=()\n"
            + "  mapfile -d '' -n 2 -t argv < /proc/$pid/cmdline || return 1\n"
            + "  case $1 in\n"
            + "    mcp-socket) [[ ${argv[1]} == \"$PREFIX/bin/mcp-socket\" ]] ;;\n"
            + "    termux-mcp) [[ ${argv[1]} == \"$PREFIX/bin/termux-native-mcp\" ]] ;;\n"
            + "    adbmcp) [[ ${argv[1]} == \"" + ADBMCP_JS + "\" ]] ;;\n"
            + "    zword) [[ ${argv[0]##*/} == zword-mcp && ${argv[1]} == --listen ]] ;;\n"
            + "    *) return 1 ;;\n"
            + "  esac\n"
            + "}\n";

    static String stopScript(String name) {
        if (!"mcp-socket".equals(name) && !"adbmcp".equals(name) && !"termux-mcp".equals(name) && !"zword".equals(name)) {
            throw new IllegalArgumentException("unknown local MCP server");
        }
        return env() + PROCESS_CHECK
            + "managed " + name + " || { echo 'Cannot confirm server process identity'; exit 1; }\n"
            + "kill \"$pid\" || exit 1\n"
            + "for i in {1..50}; do\n"
            + "  if ! kill -0 \"$pid\" 2>/dev/null; then\n"
            + "    if [ \"$(cat \"$pidfile\")\" = \"$pid\" ]; then rm -f \"$pidfile\"; fi\n"
            + "    exit 0\n"
            + "  fi\n"
            + "  sleep 0.2\n"
            + "done\necho 'Process did not exit'; exit 1\n";
    }

    static String parseToken(String stdout) {
        String found = "";
        if (stdout == null) throw new IllegalArgumentException("termux-mcp token was empty");
        for (String line : stdout.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            String candidate = trimmed;
            int space = trimmed.lastIndexOf(' ');
            if (space >= 0) candidate = trimmed.substring(space + 1).trim();
            if (validTermuxToken(candidate)) found = candidate;
        }
        if (found.isEmpty()) throw new IllegalArgumentException("termux-mcp token was empty");
        return found;
    }

    private static boolean validTermuxToken(String token) {
        return token.matches("[A-Za-z0-9._~+/=-]{8,200}");
    }

    private static Switch serverSwitch(Activity activity, String label) {
        Switch toggle = new Switch(activity);
        toggle.setText(label);
        toggle.setChecked(false);
        return toggle;
    }

    private static Switch serviceCard(Activity activity, LinearLayout parent, String name, String address, String detail) {
        LinearLayout card = card(activity);
        TextView title = cardText(activity, name, true);
        card.addView(title);
        TextView description = cardText(activity, address + "  ·  " + detail, false);
        card.addView(description, sectionParams(activity, 3));
        Switch toggle = serverSwitch(activity, "Running");
        toggle.setContentDescription("Start or stop " + name);
        card.addView(toggle, sectionParams(activity, 8));
        parent.addView(card, sectionParams(activity, 6));
        return toggle;
    }

    private static void addSection(LinearLayout parent, Activity activity, String title, String description) {
        TextView heading = cardText(activity, title, true);
        heading.setTextSize(18);
        parent.addView(heading, sectionParams(activity, 16));
        TextView supporting = cardText(activity, description, false);
        parent.addView(supporting, sectionParams(activity, 2));
    }

    private static LinearLayout card(Activity activity) {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 14);
        layout.setPadding(pad, pad, pad, pad);
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setColor(0xFF24212F);
        background.setCornerRadius(dp(activity, 14));
        background.setStroke(dp(activity, 1), 0xFF454052);
        layout.setBackground(background);
        return layout;
    }

    private static TextView cardText(Activity activity, String text, boolean strong) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextColor(strong ? 0xFFFFFFFF : 0xFFCAC5D5);
        view.setTextSize(strong ? 16 : 14);
        if (strong) view.setTypeface(null, android.graphics.Typeface.BOLD);
        return view;
    }

    private static LinearLayout.LayoutParams sectionParams(Activity activity, int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(activity, topDp);
        return params;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static void guideNewTermuxInstall(Activity activity) {
        android.content.Intent release = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(NewTermuxSetup.INSTALL_URL));
        android.content.pm.ResolveInfo resolved = activity.getPackageManager().resolveActivity(release, 0);
        String browserPackage = resolved == null || resolved.activityInfo == null
                ? null : resolved.activityInfo.packageName;
        String browser = resolved == null || resolved.loadLabel(activity.getPackageManager()) == null
                ? "the browser you choose" : resolved.loadLabel(activity.getPackageManager()).toString();
        String message = "The release page will open in " + browser + ". Download the arm64 APK there. "
                + "If Android blocks installation, allow " + browser + " to install unknown apps, then open the APK from Downloads.";
        AlertDialog.Builder guide = new AlertDialog.Builder(activity).setTitle("Install NewTermux")
                .setMessage(message).setNegativeButton("Cancel", null)
                .setPositiveButton("Open releases", (d, w) -> activity.startActivity(release));
        if (browserPackage != null && android.os.Build.VERSION.SDK_INT >= 26) {
            guide.setNeutralButton("Browser install setting", (d, w) -> {
                android.content.Intent settings = new android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        android.net.Uri.parse("package:" + browserPackage));
                activity.startActivity(settings);
            });
        }
        guide.show();
    }

    private static void bind(Activity activity, TextView status, Switch toggle,
            java.util.function.Consumer<String> startFailure, boolean[] syncing, Runnable paint,
            Action start, Action stop) {
        toggle.setOnCheckedChangeListener((button, on) -> {
            if (syncing[0]) return;
            toggle.setEnabled(false);
            String label = toggle.getText().toString();
            status.setText((on ? "Starting " : "Stopping ") + label + "… NewTermux is working; this may take a moment.");
            Toast.makeText(activity, (on ? "Starting " : "Stopping ") + label + "…", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                String message;
                boolean succeeded = true;
                try {
                    message = on ? start.run() : stop.run();
                } catch (Exception e) {
                    succeeded = false;
                    message = e.getMessage() == null ? "Local MCP server failed" : e.getMessage();
                    activity.runOnUiThread(() -> {
                        syncing[0] = true;
                        toggle.setChecked(!on);
                        syncing[0] = false;
                    });
                }
                String text = message;
                boolean ok = succeeded;
                activity.runOnUiThread(() -> {
                    boolean handled = !ok && on && startFailure != null;
                    if (handled) startFailure.accept(text);
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    toggle.setEnabled(true);
                    paint.run();
                    status.setText(ok ? text : "Could not change " + label + ": " + text);
                    if (ok) Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
                    else if (!handled) new AlertDialog.Builder(activity).setTitle("Could not change " + label)
                            .setMessage(text).setPositiveButton("Close", null).show();
                });
            }, "phone-mcp").start();
        });
    }

    private static void runUserAction(Activity activity, String pending, Action action, Runnable paint) {
        Toast.makeText(activity, pending, Toast.LENGTH_LONG).show();
        new Thread(() -> {
            String message;
            try {
                message = action.run();
            } catch (Exception e) {
                message = e.getMessage() == null ? "Local MCP install failed" : e.getMessage();
            }
            String text = message;
            activity.runOnUiThread(() -> {
                paint.run();
                Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
            });
        }, "phone-mcp-install").start();
    }

    private static String stop(Activity activity, String name) throws Exception {
        requireCommands(activity);
        JSONObject stopped = run(stopScript(name), START_TIMEOUT_MS);
        if (stopped.optInt("exitCode", -1) != 0)
            throw new IllegalStateException(shortResult(stopped, name + " did not stop"));
        return name + " stopped.";
    }

    private static void requireCommands(Activity activity) {
        String blocked = NewTermuxBridge.blockedReason(activity);
        if (blocked != null) throw new IllegalStateException(blocked);
    }

    private static JSONObject run(String script, int timeoutMs) throws Exception {
        JSONObject payload = new JSONObject();
        payload.put("command", "bash");
        payload.put("args", new JSONArray().put("--noprofile").put("--norc").put("-c").put(script));
        payload.put("background", true);
        payload.put("capture", true);
        payload.put("timeout_ms", timeoutMs);
        return new JSONObject(NewTermuxBridge.executeJson(payload.toString()));
    }

    private static void remember(Activity activity, String url, String token) throws Exception {
        McpSettings settings = new McpSettings(activity);
        File[] files = settings.dir.listFiles();
        if (files != null) {
            for (File file : files) {
                try {
                    if (url.equals(settings.load(file).getUrl())) file.delete();
                } catch (Exception ignored) {}
            }
        }
        settings.save(url, token == null ? "" : token);
        settings.refreshSuiteBlocking();
    }

    private static String savedToken(Activity activity, String pref) {
        String saved = EngineSetup.prefs(activity).getString(pref, "");
        if (saved != null && saved.matches("[0-9a-f]{64}")) return saved;
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        StringBuilder hex = new StringBuilder(64);
        for (byte b : raw) hex.append(String.format("%02x", b));
        String token = hex.toString();
        EngineSetup.prefs(activity).edit().putString(pref, token).apply();
        return token;
    }

    private static String requireToken(String token) {
        if (token == null || !token.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("local MCP token is invalid");
        }
        return token;
    }

    // Retain diagnostics across panel closes without writing shell output to preferences.
    private static String lastAdbError;
    static final String ADB_CONNECT = "read -p 'Wireless debugging port: ' port && adb connect \"127.0.0.1:$port\"";

    static String adbFailure(JSONObject result, String token) {
        StringBuilder message = new StringBuilder("adbmcp did not start");
        if (result.optBoolean("timedOut")) message.append(" (NewTermux timed out)");
        for (String key : new String[]{"errmsg", "stderr", "stdout"}) {
            String output = result.optString(key, "").trim();
            if (!output.isEmpty()) message.append("\n\n").append(output);
        }
        return message.toString().replace(token, "[redacted]");
    }

    static void showAdbHelp(Activity activity, android.app.Dialog overlay, String error) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        TextView detail = new TextView(builder.getContext());
        detail.setTextIsSelectable(true);
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        detail.setPadding(pad, pad, pad, pad);
        detail.setText("CONNECT COMMAND\n" + ADB_CONNECT
                + "\n\nPAIRING\nThe pairing port is separate from the Wireless debugging port above."
                + " Run adb devices and check that this phone appears with status “device”."
                + (error == null ? "" : "\n\nLAST STARTUP ERROR\n" + error));
        ScrollView scroll = new ScrollView(builder.getContext());
        scroll.addView(detail);
        AlertDialog dialog = builder.setTitle("adbmcp connection help").setView(scroll)
                .setPositiveButton("Close", null).setNeutralButton("Copy command", null).create();
        McpSettings.attachOverlay(dialog, overlay);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                activity.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                        android.content.ClipData.newPlainText("NewTermux adb connect", ADB_CONNECT)));
    }

    private static String shortResult(JSONObject result, String fallback) {
        String err = result.optString("errmsg", "");
        String stderr = result.optString("stderr", "").trim();
        String stdout = result.optString("stdout", "").trim();
        if (!err.isEmpty()) return err;
        if (!stderr.isEmpty()) return clip(stderr);
        if (!stdout.isEmpty()) return clip(stdout);
        if (result.optBoolean("timedOut")) return fallback + ". NewTermux did not finish in time.";
        return fallback;
    }

    private static String clip(String text) {
        return text.length() <= 300 ? text : text.substring(text.length() - 300);
    }

    private static String env() {
        return "export PREFIX=/data/data/com.termux/files/usr\n"
            + "export HOME=/data/data/com.termux/files/home\n"
            + "export TMPDIR=\"$PREFIX/tmp\"\n"
            + "export PATH=\"$PREFIX/bin:/system/bin\"\n";
    }

    /** Loopback MCP already answering (401 is fine: server wants a token). */
    private static String httpReadyHelpers() {
        return "http_ready() {\n"
            + "  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 \"http://127.0.0.1:$1/mcp\" 2>/dev/null || true)\n"
            + "  case \"$code\" in 200|401|405|406) return 0;; esac; return 1\n"
            + "}\n"
            + "stale_pid() {\n"
            + "  pf=\"$1\"\n"
            + "  [ -f \"$pf\" ] || return 0\n"
            + "  pid=$(cat \"$pf\" 2>/dev/null || true)\n"
            + "  [ -n \"$pid\" ] && kill -0 \"$pid\" 2>/dev/null && return 0\n"
            + "  rm -f \"$pf\"\n"
            + "}\n"
            + "wait_http() {\n"
            + "  port=\"$1\"; pf=\"$2\"; log=\"$3\"\n"
            + "  i=0\n"
            + "  while [ \"$i\" -lt 30 ]; do\n"
            + "    if http_ready \"$port\"; then return 0; fi\n"
            + "    if [ -f \"$pf\" ] && ! kill -0 \"$(cat \"$pf\")\" 2>/dev/null; then\n"
            + "      tail -20 \"$log\" 2>/dev/null || true\n"
            + "      rm -f \"$pf\"\n"
            + "      return 1\n"
            + "    fi\n"
            + "    i=$((i + 1)); sleep 1\n"
            + "  done\n"
            + "  tail -20 \"$log\" 2>/dev/null || true\n"
            + "  return 1\n"
            + "}\n";
    }

    private static String waitOrStartHttp(int port, String name, String startBody) {
        return "log=\"$HOME/LocalFrontier-mcp/" + name + ".log\"\n"
            + "pidfile=\"$HOME/LocalFrontier-mcp/" + name + ".pid\"\n"
            + "if http_ready " + port + "; then echo already; exit 0; fi\n"
            + "stale_pid \"$pidfile\"\n"
            + startBody
            + "wait_http " + port + " \"$pidfile\" \"$log\"\n";
    }

    private interface Action {
        String run() throws Exception;
    }
}
