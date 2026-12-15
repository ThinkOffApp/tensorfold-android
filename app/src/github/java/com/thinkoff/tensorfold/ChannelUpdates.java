package com.thinkoff.tensorfold;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * GitHub builds: when the model list names a newer GitHub release, "LocalFrontier X is out" with Update and Not now.
 * Update downloads the release APK into the app's cache, checks its size and SHA-256 and that it is this app at that
 * version, and hands it to the system installer, where the user confirms. Android itself refuses an APK not signed
 * like the installed app.
 */
final class ChannelUpdates {
    private ChannelUpdates() {}

    private static final AtomicBoolean downloading = new AtomicBoolean(false);

    static void start(ChatActivity a) {
        if (!AppUpdates.enabled(a) || AppUpdates.channel(AppUpdates.installer(a)) != AppUpdates.Channel.GITHUB) return;
        final AppUpdates.Release r = AppUpdates.release(ModelList.cachedBody(a), "github");
        final String v = r == null ? null : AppUpdates.offer(r.version, ModelList.appVersion(a), AppUpdates.notNow(a), true);
        if (v == null || !AppUpdates.apkUrlAllowed(r.apkUrl, ModelList.isTestAddress(a))) return;
        a.showUpdateBar("LocalFrontier " + v + " is out", "Update", () -> update(a, r), () -> AppUpdates.setNotNow(a, v));
    }

    static void onResume(ChatActivity a) {}

    static void onActivityResult(ChatActivity a, int requestCode, int resultCode) {}

    private static void update(ChatActivity a, AppUpdates.Release r) {
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(a, "Allow LocalFrontier to install apps, then come back and tap Update.", Toast.LENGTH_LONG).show();
            a.showUpdateBar("LocalFrontier " + r.version + " is out", "Update", () -> update(a, r), null);
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
            } catch (android.content.ActivityNotFoundException ignored) {
            }
            return;
        }
        if (!downloading.compareAndSet(false, true)) return;
        final File apk = new File(new File(a.getCacheDir(), "update"), "LocalFrontier-" + r.version + ".apk");
        a.showUpdateBar("Downloading LocalFrontier " + r.version + "…", null, null, null);
        new Thread(() -> {
            String problem = null;
            try {
                long[] shown = {-1};
                AppUpdates.download(r.apkUrl, r.apkSize, r.apkSha256, apk, new AtomicBoolean(false), (done, total) -> {
                    long pct = done * 100 / total;
                    if (pct == shown[0]) return;
                    shown[0] = pct;
                    a.runOnUiThread(() -> a.showUpdateBar(String.format(Locale.US, "Downloading LocalFrontier %s: %d %%",
                            r.version, pct), null, null, null));
                });
                PackageInfo info = a.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
                if (info == null || !a.getPackageName().equals(info.packageName) || !r.version.equals(info.versionName)) {
                    apk.delete();
                    throw new java.io.IOException("the file is not LocalFrontier " + r.version + " for this build");
                }
                install(a, apk);
            } catch (Exception e) {
                problem = e.getMessage();
            } finally {
                downloading.set(false);
            }
            final String why = problem;
            a.runOnUiThread(() -> {
                if (why == null) {
                    a.hideUpdateBar();
                } else {
                    a.showUpdateBar("Update not downloaded: " + why, "Try again", () -> update(a, r), () -> {});
                }
            });
        }, "tf-app-update").start();
    }

    /** One install session for the checked file; the system asks the user, UpdateInstallReceiver shows its dialog. */
    private static void install(ChatActivity a, File apk) throws Exception {
        PackageInstaller pi = a.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(a.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        int id = pi.createSession(params);
        try (PackageInstaller.Session session = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = session.openWrite("update.apk", 0, apk.length())) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                session.fsync(out);
            }
            Intent done = new Intent(a, UpdateInstallReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(a, id, done, flags).getIntentSender());
        }
        apk.delete();
    }
}
