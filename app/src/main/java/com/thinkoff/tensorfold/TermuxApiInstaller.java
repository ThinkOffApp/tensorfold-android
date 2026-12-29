package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** Downloads the pinned GitHub-signed Termux:API companion and opens Android's package installer. */
final class TermuxApiInstaller {
    private static final String APK_URL = "https://github.com/termux/termux-api/releases/download/v0.54.1/termux-api-app_v0.54.1%2Bgithub.debug.apk";
    private static final String SHA256 = "9e94ee452f9483ac80bfce2556b54645255a3809455ca044dc98221003be452e";

    private TermuxApiInstaller() {}

    static void start(Activity activity) {
        if (!NewTermuxSetup.installed(activity)) {
            Toast.makeText(activity, "Install NewTermux first.", Toast.LENGTH_LONG).show();
            NewTermuxSetup.show(activity);
            return;
        }
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(settings);
            Toast.makeText(activity, "Allow LocalFrontier to install the verified NewTermux companion, then tap Install Termux:API again.", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(activity, "Setting up Termux:API commands and downloading the companion…", Toast.LENGTH_LONG).show();
        new Thread(() -> {
            try {
                LocalMcpServers.ensureApiCommands();
                File dir = new File(ShareProvider.folder(activity), "installer");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("Could not create download folder.");
                File apk = File.createTempFile("termux-api-", ".apk", dir);
                HttpURLConnection connection = (HttpURLConnection) new URL(APK_URL).openConnection();
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(30000);
                connection.setInstanceFollowRedirects(true);
                connection.connect();
                if (connection.getResponseCode() != 200) throw new IllegalStateException("Download returned HTTP " + connection.getResponseCode());
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(apk)) {
                    byte[] buffer = new byte[32768];
                    int n;
                    while ((n = in.read(buffer)) != -1) { digest.update(buffer, 0, n); out.write(buffer, 0, n); }
                } finally { connection.disconnect(); }
                StringBuilder hex = new StringBuilder();
                for (byte b : digest.digest()) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
                if (!SHA256.equals(hex.toString())) throw new SecurityException("Termux:API APK checksum did not match the pinned release.");
                Uri uri = ShareProvider.uriFor(activity, apk);
                Intent install = new Intent(Intent.ACTION_VIEW);
                install.setDataAndType(uri, "application/vnd.android.package-archive");
                install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.runOnUiThread(() -> activity.startActivity(install));
            } catch (Exception e) {
                activity.runOnUiThread(() -> Toast.makeText(activity, "Could not prepare Termux:API: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }, "termux-api-apk-download").start();
    }
}
