package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * New app versions, per install channel. The model list's "app" section names the latest version for each channel
 * (ios, play, github); it is read on its own, so a bad app section costs neither the model list nor the other
 * channels. A Play install updates through Google Play (the play flavor's ChannelUpdates); every other install is a
 * GitHub one, which downloads the release APK named in the list, checks its size and SHA-256 and hands it to the
 * system installer (the github flavor's ChannelUpdates). The setting "Check for updates" (on unless turned off)
 * covers all of it, and Not now hides a version until the next one. Nothing is fetched for this on its own: it
 * reads the list the app fetches for the models.
 */
final class AppUpdates {
    private AppUpdates() {}

    static final String PLAY_INSTALLER = "com.android.vending";
    /** Release APKs come only from here, unless the list itself came from a debug build's test address. */
    static final String APK_PREFIX = "https://github.com/ThinkOffApp/tensorfold-android/releases/download/";

    enum Channel { PLAY, GITHUB }

    /** com.android.vending installed it: Play. Anything else (a browser, adb, another store, unknown): GitHub. */
    static Channel channel(String installer) {
        return PLAY_INSTALLER.equals(installer) ? Channel.PLAY : Channel.GITHUB;
    }

    static final class Release {
        final String version, notes, apkUrl, apkSha256;
        final long apkSize;

        Release(String version, String notes, String apkUrl, String apkSha256, long apkSize) {
            this.version = version;
            this.notes = notes;
            this.apkUrl = apkUrl;
            this.apkSha256 = apkSha256;
            this.apkSize = apkSize;
        }
    }

    private static final Pattern VERSION = Pattern.compile("[0-9]{1,6}(\\.[0-9]{1,6}){0,3}");
    private static final Pattern HEX64 = Pattern.compile("[0-9a-f]{64}");

    /** One channel of a models.json's app section ("ios", "play" or "github"), or null when missing or malformed. */
    static Release release(String body, String channel) {
        try {
            JSONObject c = new JSONObject(body).getJSONObject("app").getJSONObject(channel);
            String version = c.getString("version"), notes = c.getString("notes");
            if (!VERSION.matcher(version).matches() || !notes.startsWith("https://")) return null;
            JSONObject apk = c.optJSONObject("apk");
            if (apk == null) return new Release(version, notes, null, null, 0);
            Object size = apk.opt("size");
            String sha = apk.optString("sha256"), url = apk.optString("url");
            if (!(size instanceof Integer || size instanceof Long) || ((Number) size).longValue() <= 0
                    || !HEX64.matcher(sha).matches() || !(url.startsWith("https://") || url.startsWith("http://"))) {
                return new Release(version, notes, null, null, 0);
            }
            return new Release(version, notes, url, sha, ((Number) size).longValue());
        } catch (Exception e) {
            return null;
        }
    }

    /** The version to tell about: newer than the running one, setting on, not one already put off with Not now. */
    static String offer(String latest, String running, String notNow, boolean enabled) {
        if (!enabled || latest == null) return null;
        Integer order = ModelList.compare(latest, running);
        if (order == null || order <= 0) return null;
        return latest.equals(notNow) ? null : latest;
    }

    /** A release APK from our GitHub releases over https; any address only for a list from a debug test address. */
    static boolean apkUrlAllowed(String url, boolean testList) {
        if (url == null) return false;
        if (testList) return url.startsWith("https://") || url.startsWith("http://");
        return url.startsWith(APK_PREFIX) && url.endsWith(".apk") && !url.contains("..");
    }

    interface Progress {
        void update(long done, long total);
    }

    /**
     * Downloads the APK to dest and checks it: exactly size bytes and the SHA-256 the list names. Anything else
     * deletes dest and throws, so only a checked file is ever left there.
     */
    static void download(String url, long size, String sha256, File dest, AtomicBoolean stop, Progress progress)
            throws IOException {
        File dir = dest.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder for the download");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        boolean ok = false;
        try {
            c.setConnectTimeout(30_000);
            c.setReadTimeout(60_000);
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("the download answered " + code);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long done = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (stop.get()) throw new IOException("stopped");
                    done += n;
                    if (done > size) throw new IOException("the file is larger than the list says");
                    md.update(buf, 0, n);
                    out.write(buf, 0, n);
                    progress.update(done, size);
                }
            }
            if (done != size) throw new IOException("the file is " + done + " bytes, the list says " + size);
            if (!ModelCheck.hex(md.digest()).equals(sha256)) throw new IOException("the file's SHA-256 is not the one the list names");
            ok = true;
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            c.disconnect();
            if (!ok) dest.delete();
        }
    }

    // ---- Settings and the installer ----

    static final String PREFS = "tf.update";
    static final String PREF_CHECK = "check";
    static final String PREF_NOT_NOW = "not_now";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return prefs(c).getBoolean(PREF_CHECK, true);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(PREF_CHECK, on).apply();
    }

    static String notNow(Context c) {
        return prefs(c).getString(PREF_NOT_NOW, null);
    }

    static void setNotNow(Context c, String version) {
        prefs(c).edit().putString(PREF_NOT_NOW, version).apply();
    }

    /** The package that installed this app, or null when the system does not say. */
    static String installer(Context c) {
        PackageManager pm = c.getPackageManager();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                return pm.getInstallSourceInfo(c.getPackageName()).getInstallingPackageName();
            }
            return pm.getInstallerPackageName(c.getPackageName());
        } catch (Exception e) {
            return null;
        }
    }
}
