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
    private static final String PACKAGE = "com.termux.api";
    private static final int APK_BYTES = 8860469;
    private static final String APK_URL = "https://github.com/termux/termux-api/releases/download/v0.54.1/termux-api-app_v0.54.1%2Bgithub.debug.apk";
    private static final String SHA256 = "9e94ee452f9483ac80bfce2556b54645255a3809455ca044dc98221003be452e";

    private TermuxApiInstaller() {}

    static void start(Activity activity) {
        if (!NewTermuxSetup.installed(activity)) {
            Toast.makeText(activity, "Install NewTermux first.", Toast.LENGTH_LONG).show();
            NewTermuxSetup.show(activity);
            return;
        }
        String blocked = NewTermuxBridge.blockedReason(activity);
        if (blocked != null) {
            Toast.makeText(activity, blocked, Toast.LENGTH_LONG).show();
            NewTermuxSetup.show(activity);
            return;
        }
        android.content.pm.PackageManager pm = activity.getPackageManager();
        boolean installed = pm.checkSignatures(NewTermuxBridge.PACKAGE, PACKAGE)
                == android.content.pm.PackageManager.SIGNATURE_MATCH;
        if (!installed && !pm.canRequestPackageInstalls()) {
            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            try {
                activity.startActivity(settings);
            } catch (android.content.ActivityNotFoundException | SecurityException e) {
                Toast.makeText(activity, "Android could not open installation settings.", Toast.LENGTH_LONG).show();
                return;
            }
            Toast.makeText(activity, "Allow LocalFrontier to install the verified NewTermux companion, then tap Install Termux:API again.", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(activity, "Checking Termux:API setup…", Toast.LENGTH_LONG).show();
        new Thread(() -> {
            try {
                LocalMcpServers.ensureApiCommands();
                if (installed) {
                    activity.runOnUiThread(() -> Toast.makeText(activity,
                            "Termux:API companion and download command installed.", Toast.LENGTH_LONG).show());
                    return;
                }
                File dir = new File(ShareProvider.folder(activity), "installer");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("Could not create download folder.");
                File apk = download(dir);
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        apk.delete();
                        return;
                    }
                    Intent install = new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(ShareProvider.uriFor(activity, apk), "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        activity.startActivity(install);
                    } catch (android.content.ActivityNotFoundException | SecurityException e) {
                        apk.delete();
                        Toast.makeText(activity, "Android could not open its package installer.", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                activity.runOnUiThread(() -> Toast.makeText(activity, "Could not prepare Termux:API: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }, "termux-api-apk-download").start();
    }

    private static File download(File dir) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(APK_URL).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(30000);
        File apk = File.createTempFile("termux-api-", ".apk", dir);
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new java.io.IOException("Download returned HTTP " + status);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            int total = 0;
            try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(apk)) {
                byte[] buffer = new byte[32768];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    total += n;
                    if (total > APK_BYTES) throw new java.io.IOException("Unexpected APK size");
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                }
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            if (total != APK_BYTES || !SHA256.equals(hex.toString()))
                throw new SecurityException("Termux:API APK did not match the pinned release.");
            return apk;
        } catch (Exception e) {
            apk.delete();
            throw e;
        } finally {
            connection.disconnect();
        }
    }
}
