package com.thinkoff.tensorfold;

import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Update checks: channel from the installer, which version is offered, the app section read on its own, the APK
 * address rule, and the GitHub download with its size and SHA-256 checks against a local server.
 * Compile and run like ModelListTest (org.json, android.jar compile only), adding AppUpdates.java.
 * With a list URL argument (a debug test address), runs the GitHub path on it: read the list's github release,
 * download the APK it names, check it, and print where it is.
 */
public final class AppUpdatesTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    static String list(String app) {
        return ModelListTest.list(1, ModelListTest.entry("demo", "demo", "0.4.4", ModelListTest.demo())).replaceFirst("\\}$",
                ",\"app\":" + app + ",\"somethingNew\":{\"x\":1}}");
    }

    static void expectFailure(String url, long size, String sha, File dest, String what) {
        try {
            AppUpdates.download(url, size, sha, dest, new AtomicBoolean(false), (d, t) -> {});
            throw new AssertionError(what + ": no failure");
        } catch (java.io.IOException e) {
            check(!dest.exists(), what + ": nothing left behind");
        }
    }

    public static void main(String[] args) throws Exception {
        check(AppUpdates.channel("com.android.vending") == AppUpdates.Channel.PLAY, "Play");
        for (String other : new String[] {null, "", "com.google.android.packageinstaller", "com.android.chrome",
                "org.fdroid.fdroid", "com.sec.android.app.samsungapps", "com.android.shell"}) {
            check(AppUpdates.channel(other) == AppUpdates.Channel.GITHUB, "GitHub for " + other);
        }

        check("0.4.5".equals(AppUpdates.offer("0.4.5", "0.4.4", null, true)), "newer");
        check("0.5".equals(AppUpdates.offer("0.5", "0.4.10", null, true)), "0.5 > 0.4.10");
        check(AppUpdates.offer("0.4.4", "0.4.4", null, true) == null, "same");
        check(AppUpdates.offer("0.4.4", "0.4.4.0", null, true) == null, "same, written longer");
        check(AppUpdates.offer("0.4.3", "0.4.4", null, true) == null, "older");
        check(AppUpdates.offer(null, "0.4.4", null, true) == null, "no list");
        check(AppUpdates.offer("0.4.5", "dev", null, true) == null, "unreadable running version");
        check(AppUpdates.offer("0.4.5", "0.4.4", null, false) == null, "setting off");
        check(AppUpdates.offer("0.4.5", "0.4.4", "0.4.5", true) == null, "not now");
        check("0.4.6".equals(AppUpdates.offer("0.4.6", "0.4.4", "0.4.5", true)), "next version after not now");

        String sha = ModelListTest.HEX_A;
        String good = list("{\"ios\":{\"version\":\"0.5.0\",\"notes\":\"https://localfrontier.app/\"},"
                + "\"play\":{\"version\":\"0.5.1\",\"notes\":\"https://localfrontier.app/\"},"
                + "\"github\":{\"version\":\"0.5.1\",\"notes\":\"https://github.com/o/r/releases/tag/v0.5.1\","
                + "\"apk\":{\"url\":\"" + AppUpdates.APK_PREFIX + "v0.5.1/LocalFrontier-0.5.1.apk\",\"sha256\":\"" + sha + "\",\"size\":5}}}");
        check(ModelList.parse(good).size() == 1, "the model list ignores the app section and keys it does not know");
        AppUpdates.Release gh = AppUpdates.release(good, "github");
        check(gh != null && gh.version.equals("0.5.1") && gh.apkSize == 5 && gh.apkSha256.equals(sha), "github release");
        check(AppUpdates.release(good, "play").apkUrl == null, "play has no apk");
        String half = list("{\"play\":{\"version\":\"0.5.x\",\"notes\":\"https://a\"},\"github\":{\"version\":\"0.5.1\","
                + "\"notes\":\"https://b\",\"apk\":{\"url\":\"https://x/a.apk\",\"sha256\":\"" + sha.toUpperCase() + "\",\"size\":5}}}");
        check(AppUpdates.release(half, "play") == null, "bad play version: no play release");
        check(AppUpdates.release(half, "github") != null && AppUpdates.release(half, "github").apkUrl == null, "bad apk: no apk");
        check(AppUpdates.release(list("\"nonsense\""), "github") == null && ModelList.parse(list("\"nonsense\"")).size() == 1,
                "a broken app section costs only itself");
        check(AppUpdates.release(null, "github") == null, "no list");

        check(AppUpdates.apkUrlAllowed(AppUpdates.APK_PREFIX + "v0.5.1/LocalFrontier-0.5.1.apk", false), "release asset");
        check(!AppUpdates.apkUrlAllowed("https://example.com/LocalFrontier.apk", false), "other host");
        check(!AppUpdates.apkUrlAllowed("http://github.com/ThinkOffApp/tensorfold-android/releases/download/v1/a.apk", false), "plain http");
        check(!AppUpdates.apkUrlAllowed(AppUpdates.APK_PREFIX + "../../../evil/a.apk", false), "climbs out");
        check(!AppUpdates.apkUrlAllowed(AppUpdates.APK_PREFIX + "v0.5.1/notes.html", false), "not an apk");
        check(AppUpdates.apkUrlAllowed("http://127.0.0.1:9/a.apk", true) && !AppUpdates.apkUrlAllowed(null, true), "test list");

        // The download and its checks, against a local server.
        byte[] apk = new byte[300_000];
        for (int i = 0; i < apk.length; i++) apk[i] = (byte) (i * 7);
        String apkSha = ModelCheck.hex(MessageDigest.getInstance("SHA-256").digest(apk));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/a.apk", ex -> {
            ex.sendResponseHeaders(200, apk.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(apk);
            }
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/a.apk";
        File dir = Files.createTempDirectory("appupdates").toFile();
        File dest = new File(new File(dir, "update"), "LocalFrontier-0.5.1.apk");
        long[] last = {0};
        AppUpdates.download(url, apk.length, apkSha, dest, new AtomicBoolean(false), (d, t) -> {
            check(d >= last[0] && d <= t, "progress grows");
            last[0] = d;
        });
        check(dest.length() == apk.length && last[0] == apk.length, "downloaded whole");
        expectFailure(url, apk.length, sha, dest, "wrong sha256");
        expectFailure(url, apk.length - 1, apkSha, dest, "larger than the list says");
        expectFailure(url, apk.length + 1, apkSha, dest, "smaller than the list says");
        expectFailure(url.replace("a.apk", "missing.apk"), apk.length, apkSha, dest, "404");
        server.stop(0);

        if (args.length > 0) {
            String body = ModelList.fetch(args[0], ModelList.TIMEOUT_MS);
            check(body != null, "fetched " + args[0]);
            ModelList.parse(body);
            AppUpdates.Release r = AppUpdates.release(body, "github");
            String v = r == null ? null : AppUpdates.offer(r.version, "0.4.4", null, true);
            check(v != null, "the list offers a newer github version than 0.4.4");
            check(AppUpdates.apkUrlAllowed(r.apkUrl, true), "apk address allowed for a test list");
            File got = new File(new File(dir, "update"), "LocalFrontier-" + v + ".apk");
            long t0 = System.nanoTime();
            AppUpdates.download(r.apkUrl, r.apkSize, r.apkSha256, got, new AtomicBoolean(false), (d, t) -> {});
            System.out.println("github " + v + ": " + r.apkUrl + " -> " + got + " (" + got.length() + " bytes, SHA-256 checked, "
                    + (System.nanoTime() - t0) / 1_000_000 + " ms)");
        }
        System.out.println("AppUpdatesTest: all passed");
    }
}
