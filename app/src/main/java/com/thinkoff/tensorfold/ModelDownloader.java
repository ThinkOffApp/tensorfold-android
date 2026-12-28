package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.StatFs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Resumable, SHA-256-verified Hugging Face model downloader driven by
 * app/src/main/assets/qwen4.manifest.json (same pinned manifest as tensorfold-iphone).
 */
final class ModelDownloader {

    private static final String HF_BASE = "https://huggingface.co";
    private static final long SAFETY_MARGIN_BYTES = 1024L * 1024L * 1024L; // 1 GiB
    private static final int MAX_REDIRECTS = 8;
    private static final int CONNECT_TIMEOUT_MS = 30_000;
    private static final int READ_TIMEOUT_MS = 60_000;
    static final String PREFS = "tf.download";
    static final String PREF_ALLOW_MOBILE = "allowMobileData";

    static final class ManifestFile {
        final String path;
        final long size;
        final String sha256;
        /**
         * Where this one file comes from when it is not the manifest's repo, else null (both or neither). Qwen4's two
         * shards that hold the MTP draft head, with Qwen's 8 Dec 2026 MTP update patched in, come from our own repo.
         * They are exactly as long as RadixArk's, so for these a size never proves the file is the new one: see
         * {@link #SOURCED_MARK}.
         */
        final String repo;
        final String revision;
        ManifestFile(String path, long size, String sha256) {
            this(path, size, sha256, null, null);
        }
        ManifestFile(String path, long size, String sha256, String repo, String revision) {
            this.path = path;
            this.size = size;
            this.sha256 = sha256;
            this.repo = repo;
            this.revision = revision;
        }
        boolean sourced() { return repo != null; }
    }

    /**
     * Beside the model files: the SHA-256 of each own-source file, written once that file was hashed on this phone,
     * and "draftHead", the key of the sourced files the draft head was last built from. Without a matching line a
     * file of the right size is an older copy until hashed.
     */
    static final String SOURCED_MARK = ".tf-sourced.properties";
    private static final String DRAFT_HEAD_KEY = "draftHead";

    static java.util.Properties readMark(File dir) {
        java.util.Properties p = new java.util.Properties();
        File f = new File(dir, SOURCED_MARK);
        if (f.isFile()) {
            try (InputStream in = new FileInputStream(f)) { p.load(in); } catch (IOException ignored) { }
        }
        return p;
    }

    private static void writeMark(File dir, java.util.Properties p) throws IOException {
        File tmp = new File(dir, SOURCED_MARK + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) { p.store(out, null); }
        if (!tmp.renameTo(new File(dir, SOURCED_MARK))) throw new IOException("Could not save " + SOURCED_MARK);
    }

    /** The own-source files' hashes in manifest order; the draft head built from other shards is stale. */
    static String draftHeadKey(Manifest m) {
        StringBuilder k = new StringBuilder();
        for (ManifestFile f : m.files) if (f.sourced()) k.append(f.sha256.substring(0, 16));
        return k.toString();
    }

    /**
     * True when a is b from before some of b's files moved to their own source: every file of b is in a at the same
     * path and size, at least one b takes from its repo is sourced in a, none goes the other way, and any file a adds
     * is sourced. Two manifests that both source a file are not ordered by this, so neither drops the other
     * (a reviewer, 15 Dec 2026). Sizes cannot see such an update.
     */
    static boolean updatesSourced(Manifest a, Manifest b) {
        if (a == null || b == null || a == b) return false;
        java.util.Map<String, ManifestFile> mine = new java.util.HashMap<>();
        for (ManifestFile x : a.files) mine.put(x.path, x);
        boolean moved = false;
        java.util.Set<String> theirs = new java.util.HashSet<>();
        for (ManifestFile y : b.files) {
            theirs.add(y.path);
            ManifestFile x = mine.get(y.path);
            if (x == null || x.size != y.size) return false;
            if (x.sourced() && !y.sourced()) moved = true;
            else if (x.sourced() || y.sourced()) {
                if (!x.sha256.equals(y.sha256) || !java.util.Objects.equals(x.repo, y.repo)
                        || !java.util.Objects.equals(x.revision, y.revision)) return false;
            }
        }
        for (ManifestFile x : a.files) {
            if (theirs.contains(x.path)) continue;
            if (!x.sourced()) return false;
            moved = true;
        }
        return moved;
    }

    /** Bytes of own-source files not yet confirmed here: the most an update of an installed model downloads. */
    static long unconfirmedSourcedBytes(File dir, Manifest m) {
        java.util.Properties p = readMark(dir);
        long n = 0;
        for (ManifestFile f : m.files) if (f.sourced() && !f.sha256.equals(p.getProperty(f.path))) n += f.size;
        return n;
    }

    /** True when the manifest has no own-source files, or each was hashed here and the draft head is built from them. */
    static boolean sourcedConfirmed(File dir, Manifest m) {
        String key = draftHeadKey(m);
        if (key.isEmpty()) return true;
        java.util.Properties p = readMark(dir);
        for (ManifestFile f : m.files) {
            if (f.sourced() && !f.sha256.equals(p.getProperty(f.path))) return false;
        }
        return key.equals(p.getProperty(DRAFT_HEAD_KEY));
    }

    static final class ManifestCopy {
        final String path;
        final String from;
        ManifestCopy(String path, String from) {
            this.path = path;
            this.from = from;
        }
    }

    static final class Manifest {
        final String name;
        final String repo;
        final String revision;
        final String licenseName;
        final String attribution;
        final long totalBytes;
        final List<ManifestFile> files;
        final List<ManifestCopy> copies;
        /** The manifest as read, so ModelList can keep a copy of one that came from the model list. */
        String json;

        Manifest(String name, String repo, String revision, String licenseName,
                 String attribution, long totalBytes,
                 List<ManifestFile> files, List<ManifestCopy> copies) {
            this.name = name;
            this.repo = repo;
            this.revision = revision;
            this.licenseName = licenseName;
            this.attribution = attribution;
            this.totalBytes = totalBytes;
            this.files = files;
            this.copies = copies;
        }

        String fileUrl(ManifestFile f) {
            return HF_BASE + "/" + (f.sourced() ? f.repo : repo) + "/resolve/"
                    + (f.sourced() ? f.revision : revision) + "/" + f.path;
        }

        /** Same name, source and files (path, size, SHA-256) and copies. */
        boolean sameAs(Manifest o) {
            if (o == null || !name.equals(o.name) || !repo.equals(o.repo) || !revision.equals(o.revision)
                    || totalBytes != o.totalBytes || files.size() != o.files.size() || copies.size() != o.copies.size()) {
                return false;
            }
            for (int i = 0; i < files.size(); i++) {
                ManifestFile a = files.get(i), b = o.files.get(i);
                if (!a.path.equals(b.path) || a.size != b.size || !a.sha256.equals(b.sha256)
                        || !java.util.Objects.equals(a.repo, b.repo) || !java.util.Objects.equals(a.revision, b.revision)) {
                    return false;
                }
            }
            for (int i = 0; i < copies.size(); i++) {
                if (!copies.get(i).path.equals(o.copies.get(i).path) || !copies.get(i).from.equals(o.copies.get(i).from)) return false;
            }
            return true;
        }
    }

    interface Listener {
        void onProgress(long downloadedBytes, long totalBytes, int fileIndex, int fileCount,
                        String currentFile, double mbPerSec, String phase);
        void onComplete();
        void onPaused(long downloadedBytes, long totalBytes);
        /** True while it waits for the network, however long that takes. */
        default void onWaiting(boolean waiting) {}
        void onError(String message);
    }

    private final Manifest manifest;
    private final File destDir;
    private final Context appContext;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread worker;
    /** The connection being read, so pause() can close it instead of waiting out a blocked read (up to 60 s). */
    private volatile HttpURLConnection activeConn;

    private static final java.util.Map<String, ModelDownloader> instances = new java.util.HashMap<>();

    /** One downloader per model and process, shared by the activity (progress) and DownloadService (the work). */
    static synchronized ModelDownloader get(Context ctx) throws Exception {
        return get(ctx, ModelSpec.current(ctx));
    }

    static synchronized ModelDownloader get(Context ctx, ModelSpec spec) throws Exception {
        ModelDownloader d = instances.get(spec.id);
        if (d == null) {
            Context app = ctx.getApplicationContext();
            d = new ModelDownloader(app, spec);
            instances.put(spec.id, d);
        }
        return d;
    }

    static synchronized boolean isRunning(ModelSpec spec) {
        ModelDownloader d = instances.get(spec.id);
        return d != null && d.isRunning();
    }

    /** Every download that runs, whichever model is in use. */
    static synchronized void pauseAll() {
        for (ModelDownloader d : instances.values()) if (d.isRunning()) d.pause();
    }

    /**
     * For a new model list: forgets the model's downloader so the next get() uses the new manifest. False, and
     * nothing forgotten, while it is downloading.
     */
    static synchronized boolean dropIfIdle(ModelSpec spec) {
        ModelDownloader d = instances.get(spec.id);
        if (d != null && d.isRunning()) return false;
        instances.remove(spec.id);
        return true;
    }

    ModelDownloader(Context ctx, ModelSpec spec) throws Exception {
        this.appContext = ctx.getApplicationContext();
        this.manifest = loadManifest(ctx, spec);
        this.destDir = spec.dir(appContext);
        this.draftHead = spec.isQwen4();
    }

    /** Only Qwen4 has the draft head (built from its mtp.* experts); other models finish when their files are in. */
    private final boolean draftHead;

    File getDestDir() { return destDir; }

    static boolean mobileDataAllowed(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_ALLOW_MOBILE, false);
    }

    static void setMobileDataAllowed(Context ctx, boolean allowed) {
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        e.putBoolean(PREF_ALLOW_MOBILE, allowed).apply();
        networkChanged();
    }

    private static final String ON_MOBILE_DATA = "On mobile data. Connect to Wi-Fi, or turn on \"Use mobile data\" below.";
    /** What a download without a network waits on. */
    private static final Object NETWORK = new Object();

    private static void networkChanged() {
        synchronized (NETWORK) { NETWORK.notifyAll(); }
    }

    /** Null if downloading is fine on the current network, else the reason it is not. */
    static String networkProblem(Context ctx) {
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network n = cm == null ? null : cm.getActiveNetwork();
        NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return "No internet connection.";
        }
        boolean unmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        if (!unmetered && !mobileDataAllowed(ctx)) {
            return ON_MOBILE_DATA;
        }
        return null;
    }

    /** Android has reached the internet over the current network: a Wi-Fi whose line is down has not. */
    private static boolean online(Context ctx) {
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network n = cm == null ? null : cm.getActiveNetwork();
        NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    /** Returns when downloading is fine on the current network, or after pause(). Looks at least once a minute. */
    private void waitForNetwork(Listener listener, ManifestFile f, int fileIdx, int fileCount) {
        if (networkProblem(appContext) == null) return;
        ConnectivityManager cm = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        ConnectivityManager.NetworkCallback back = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                networkChanged();
            }
        };
        boolean registered = false;
        try {
            cm.registerDefaultNetworkCallback(back);
            registered = true;
        } catch (RuntimeException ignored) {
            // The look once a minute is enough.
        }
        listener.onWaiting(true);
        try {
            while (!cancelled.get()) {
                synchronized (NETWORK) {
                    String why = networkProblem(appContext);
                    if (why == null) break;
                    listener.onProgress(currentDownloadedBytes(), manifest.totalBytes, fileIdx, fileCount, f.path, 0.0,
                            why + " Waiting…");
                    NETWORK.wait(60_000);
                }
            }
        } catch (InterruptedException e) {
            // pause() interrupts; the caller looks at cancelled
        } finally {
            listener.onWaiting(false);
            if (registered) cm.unregisterNetworkCallback(back);
        }
    }

    Manifest getManifest() { return manifest; }
    boolean isRunning() { return running.get(); }

    static Manifest loadManifest(Context ctx) throws Exception {
        return loadManifest(ctx, ModelSpec.current(ctx));
    }

    /** The manifest in use for the model: from the model list, or the one bundled with this build (see ModelList). */
    static Manifest loadManifest(Context ctx, ModelSpec spec) throws Exception {
        return ModelList.manifest(ctx, spec);
    }

    static Manifest bundledManifest(Context ctx, ModelSpec spec) throws Exception {
        try (InputStream in = ctx.getAssets().open(spec.manifestAsset)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return parseManifest(bos.toString(StandardCharsets.UTF_8.name()));
        }
    }

    static Manifest parseManifest(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        String name = root.getString("name");
        String repo = root.getString("repo");
        String rev = root.getString("revision");
        String lic = root.optJSONObject("license") != null
                ? root.getJSONObject("license").optString("name", "Apache License 2.0")
                : "Apache License 2.0";
        StringBuilder attr = new StringBuilder();
        JSONArray attrArr = root.optJSONArray("attribution");
        if (attrArr != null) {
            for (int i = 0; i < attrArr.length(); i++) {
                if (i > 0) attr.append(" ");
                attr.append(attrArr.getString(i));
            }
        }
        long total = root.getLong("totalBytes");
        JSONArray filesArr = root.getJSONArray("files");
        List<ManifestFile> files = new ArrayList<>(filesArr.length());
        for (int i = 0; i < filesArr.length(); i++) {
            JSONObject fo = filesArr.getJSONObject(i);
            String p = fo.getString("path");
            validateRelativePath(p);
            String fRepo = fo.has("repo") ? fo.getString("repo") : null;
            String fRev = fo.has("revision") ? fo.getString("revision") : null;
            if ((fRepo == null) != (fRev == null)) throw new IOException(p + " needs both its repo and its revision");
            files.add(new ManifestFile(p, fo.getLong("size"), fo.getString("sha256").toLowerCase(Locale.US), fRepo, fRev));
        }
        List<ManifestCopy> copies = new ArrayList<>();
        JSONArray copiesArr = root.optJSONArray("copies");
        if (copiesArr != null) {
            for (int i = 0; i < copiesArr.length(); i++) {
                JSONObject co = copiesArr.getJSONObject(i);
                String p = co.getString("path");
                String f = co.getString("from");
                validateRelativePath(p);
                validateRelativePath(f);
                copies.add(new ManifestCopy(p, f));
            }
        }
        Manifest m = new Manifest(name, repo, rev, lic, attr.toString(), total, files, copies);
        m.json = json;
        return m;
    }

    private static void validateRelativePath(String p) throws IOException {
        if (p == null || p.isEmpty() || p.startsWith("/") || p.contains("..") || p.contains("\\")) {
            throw new IOException("Unsafe manifest path: " + p);
        }
    }

    /** Returns how many bytes of the manifest are already present on disk (finished + .part). */
    long currentDownloadedBytes() {
        long done = 0;
        for (ManifestFile f : manifest.files) {
            File target = new File(destDir, f.path);
            if (target.isFile() && target.length() == f.size) {
                done += f.size;
            } else {
                File part = new File(destDir, f.path + ".part");
                if (part.isFile()) {
                    done += Math.min(part.length(), f.size);
                }
            }
        }
        return done;
    }

    long availableBytes() {
        File probe = destDir.exists() ? destDir : destDir.getParentFile();
        if (probe == null || !probe.exists()) return -1;
        StatFs stat = new StatFs(probe.getAbsolutePath());
        return stat.getAvailableBytes();
    }

    long remainingBytes() {
        return Math.max(0L, manifest.totalBytes - currentDownloadedBytes());
    }

    void pause() {
        cancelled.set(true);
        Thread t = worker;
        if (t != null) t.interrupt();
        HttpURLConnection c = activeConn;
        if (c != null) new Thread(c::disconnect, "download-pause").start();
    }

    void start(Listener listener) {
        if (!running.compareAndSet(false, true)) return;
        cancelled.set(false);
        worker = new Thread(() -> {
            try {
                runDownload(listener);
            } finally {
                running.set(false);
            }
        }, "tf-model-dl");
        worker.start();
    }

    private void runDownload(Listener listener) {
        try {
            if (!destDir.exists() && !destDir.mkdirs()) {
                listener.onError("Could not create model directory: " + destDir.getAbsolutePath());
                return;
            }
            long rem = remainingBytes();
            if (draftHead && !DraftHeadBuilder.present(destDir)) rem += DraftHeadBuilder.expectedSize();
            long avail = availableBytes();
            if (avail >= 0 && rem + SAFETY_MARGIN_BYTES > avail) {
                String close = ModelStorage.closeFirst(rem + SAFETY_MARGIN_BYTES, avail, EngineBridge.heldBytes());
                listener.onError(close != null ? close : String.format(Locale.US,
                        "Not enough storage: need %s free (+1 GB margin), only %s available.",
                        formatBytes(rem), formatBytes(avail)));
                return;
            }

            long completedBeforeCurrent = 0;
            // Pre-sum already finished files
            for (ManifestFile f : manifest.files) {
                File target = new File(destDir, f.path);
                if (target.isFile() && target.length() == f.size) {
                    completedBeforeCurrent += f.size;
                }
            }

            java.util.Properties mark = readMark(destDir);
            int totalFiles = manifest.files.size();
            for (int i = 0; i < totalFiles; i++) {
                if (cancelled.get()) {
                    listener.onPaused(currentDownloadedBytes(), manifest.totalBytes);
                    return;
                }
                ManifestFile f = manifest.files.get(i);
                File target = new File(destDir, f.path);
                if (target.isFile() && target.length() == f.size) {
                    if (!f.sourced() || f.sha256.equals(mark.getProperty(f.path))) continue;
                    // Same name and size as the file it replaces: hash it once, keep it if it is the new one.
                    listener.onProgress(completedBeforeCurrent, manifest.totalBytes, i + 1, totalFiles, f.path, 0.0,
                            "Checking SHA-256");
                    String have = sha256File(target);
                    if (cancelled.get()) {
                        listener.onPaused(currentDownloadedBytes(), manifest.totalBytes);
                        return;
                    }
                    if (f.sha256.equals(have)) {
                        mark.setProperty(f.path, have);
                        writeMark(destDir, mark);
                        continue;
                    }
                    completedBeforeCurrent -= f.size;
                    if (!target.delete()) {
                        listener.onError("Could not replace the older copy of " + f.path);
                        return;
                    }
                }

                File parent = target.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    listener.onError("Could not create folder: " + parent.getAbsolutePath());
                    return;
                }

                File part = new File(destDir, f.path + ".part");
                if (part.isFile() && part.length() > f.size) {
                    part.delete();
                }

                boolean verified = false;
                int mismatches = 0;
                DownloadPolicy.Retries retries = null;
                while (!verified) {
                    try {
                        if (retries == null) {
                            copyFromOtherModel(f, part, completedBeforeCurrent, i + 1, totalFiles, listener);
                            retries = new DownloadPolicy.Retries(part.length());
                        }
                        if (part.length() != f.size) waitForNetwork(listener, f, i + 1, totalFiles);
                        if (cancelled.get()) {
                            listener.onPaused(currentDownloadedBytes(), manifest.totalBytes);
                            return;
                        }
                        downloadSingleFile(f, part, completedBeforeCurrent, i + 1, totalFiles, listener);
                        if (cancelled.get()) {
                            listener.onPaused(currentDownloadedBytes(), manifest.totalBytes);
                            return;
                        }
                        listener.onProgress(completedBeforeCurrent + f.size, manifest.totalBytes,
                                i + 1, totalFiles, f.path, 0.0, "Verifying SHA-256");
                        String actualSha = sha256File(part);
                        if (cancelled.get()) {
                            listener.onPaused(currentDownloadedBytes(), manifest.totalBytes);
                            return;
                        }
                        if (!f.sha256.equals(actualSha)) {
                            part.delete();
                            // The whole file comes again, so only once: a second mismatch means the source or the
                            // storage is at fault, and another multi-GB download would not help.
                            if (++mismatches >= 2) {
                                throw new ChecksumException("Checksum mismatch for " + f.path
                                        + " twice in a row. Check free space and storage, then try again.");
                            }
                            retries = new DownloadPolicy.Retries(0);
                            throw new IOException("Checksum mismatch for " + f.path);
                        }
                        verified = true;
                    } catch (IOException e) {
                        if (cancelled.get()) {
                            listener.onPaused(currentDownloadedBytes(), manifest.totalBytes);
                            return;
                        }
                        // The phone refusing to write (no permission, read-only, full) does not get better by waiting.
                        StorageException storage = StorageException.from(e, destDir);
                        if (storage != null) throw storage;
                        if (retries == null) retries = new DownloadPolicy.Retries(0);
                        // No network is no failure: it waits above, and goes on when the network is back.
                        if (!(e instanceof ChecksumException) && networkProblem(appContext) != null) continue;
                        int wait = e instanceof ChecksumException ? -1 : retries.failed(part.length(), online(appContext), e);
                        if (wait < 0) throw e;
                        for (int t = wait; t > 0; t--) {
                            String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                            listener.onProgress(currentDownloadedBytes(), manifest.totalBytes, i + 1, totalFiles,
                                    f.path, 0.0, String.format(Locale.US, "%s Retrying in %d s%s",
                                            why, t, retries.count()));
                            try {
                                Thread.sleep(1000);
                            } catch (InterruptedException ie) {
                                // pause() interrupts; the cancelled check below handles it
                            }
                            if (cancelled.get()) {
                                listener.onPaused(currentDownloadedBytes(), manifest.totalBytes);
                                return;
                            }
                        }
                    }
                }

                if (target.exists()) target.delete();
                if (!part.renameTo(target)) {
                    listener.onError("Could not finalize file: " + f.path);
                    return;
                }
                completedBeforeCurrent += f.size;
                if (f.sourced()) {
                    mark.setProperty(f.path, f.sha256);
                    writeMark(destDir, mark);
                }
            }

            // Materialize manifest copies (e.g. tokenizer-compat/tokenizer.json -> tokenizer.json)
            for (ManifestCopy c : manifest.copies) {
                File src = new File(destDir, c.from);
                File dst = new File(destDir, c.path);
                if (src.isFile() && (!dst.isFile() || dst.length() != src.length())) {
                    copyFile(src, dst);
                }
            }

            // The draft head (two tokens per pass) is not in the checkpoint as the engine needs it;
            // build it once from the downloaded weights (about 430 MB, a minute or two). Qwen4 only.
            // A draft head built from older shards would still be the right size: build it again.
            String headKey = draftHeadKey(manifest);
            if (draftHead && !headKey.isEmpty() && !headKey.equals(mark.getProperty(DRAFT_HEAD_KEY))) {
                File oldHead = new File(destDir, DraftHeadBuilder.FILE_NAME);
                if (oldHead.exists() && !oldHead.delete()) {
                    listener.onError("Could not replace the older " + DraftHeadBuilder.FILE_NAME);
                    return;
                }
            }
            if (draftHead && !DraftHeadBuilder.present(destDir)) {
                String src = manifest.repo.substring(manifest.repo.lastIndexOf('/') + 1);
                boolean built;
                try {
                    built = DraftHeadBuilder.build(destDir, src, (d, t) -> {
                    listener.onProgress(manifest.totalBytes, manifest.totalBytes, totalFiles, totalFiles,
                            DraftHeadBuilder.FILE_NAME, 0.0,
                            String.format(Locale.US, "Preparing draft head %d%%", (100 * d) / t));
                    return !cancelled.get();
                    });
                } catch (Exception e) {
                    throw new IOException("Preparing the draft head failed: " + e.getMessage(), e);
                }
                if (!built) {
                    listener.onPaused(currentDownloadedBytes(), manifest.totalBytes);
                    return;
                }
            }
            if (!headKey.isEmpty()) {
                mark.setProperty(DRAFT_HEAD_KEY, headKey);
                writeMark(destDir, mark);
            }

            listener.onProgress(manifest.totalBytes, manifest.totalBytes,
                    totalFiles, totalFiles, "Complete", 0.0, "Ready");
            listener.onComplete();
        } catch (Throwable t) {
            if (cancelled.get()) {
                listener.onPaused(currentDownloadedBytes(), manifest.totalBytes);
            } else {
                String msg = t.getMessage();
                listener.onError((msg == null || msg.isEmpty()) ? t.getClass().getSimpleName() : msg);
            }
        }
    }

    /** The same file (by SHA-256 and size) in another model on this phone, or null. */
    private File otherCopy(ManifestFile f) {
        for (ModelSpec s : ModelSpec.offered(appContext)) {
            File dir = s.dir(appContext);
            if (dir == null || dir.equals(destDir)) continue;
            try {
                java.util.Properties mark = readMark(dir);
                for (ManifestFile o : loadManifest(appContext, s).files) {
                    File have = new File(dir, o.path);
                    if (o.sha256.equals(f.sha256) && o.size == f.size && have.isFile() && have.length() == f.size
                            && (!o.sourced() || o.sha256.equals(mark.getProperty(o.path)))) return have;
                }
            } catch (Exception ignored) {
                // No manifest for that model: nothing to take from it.
            }
        }
        return null;
    }

    /** Bytes still to come that another model on this phone has: copied, not downloaded. */
    long copyableBytes() {
        long n = 0;
        for (ManifestFile f : manifest.files) {
            if (new File(destDir, f.path).length() != f.size && !new File(destDir, f.path + ".part").exists()
                    && otherCopy(f) != null) n += f.size;
        }
        return n;
    }

    /** Takes a file from another model on the phone when it has the same one. The SHA-256 check follows as for a download. */
    private void copyFromOtherModel(ManifestFile f, File part, long baseCompleted, int fileIdx, int fileCount,
                                    Listener listener) throws IOException {
        if (part.exists()) return;
        File from = otherCopy(f);
        if (from == null) return;
        long written = 0;
        long lastMs = System.currentTimeMillis();
        long lastBytes = 0;
        byte[] buf = new byte[1024 * 1024];
        boolean done = false;
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(part)) {
            int n;
            while ((n = in.read(buf)) != -1 && !cancelled.get()) {
                DownloadPolicy.checkChunk(f.size, written, n);
                out.write(buf, 0, n);
                written += n;
                long now = System.currentTimeMillis();
                if (now - lastMs >= 400) {
                    listener.onProgress(baseCompleted + written, manifest.totalBytes, fileIdx, fileCount, f.path,
                            ((written - lastBytes) / 1048576.0) / ((now - lastMs) / 1000.0), "Copying from this phone");
                    lastMs = now;
                    lastBytes = written;
                }
            }
            done = written == f.size;
        } finally {
            // Half a copy would be taken for half a download; it is quicker to copy again.
            if (!done) part.delete();
        }
    }

    /** One for the whole download, so the speed does not start over with every file. */
    private final DownloadRate rate = new DownloadRate();

    private void downloadSingleFile(ManifestFile f, File part, long baseCompleted,
                                    int fileIdx, int fileCount, Listener listener) throws IOException {
        long existing = part.isFile() ? part.length() : 0L;
        if (existing == f.size) return;
        if (existing > f.size) {
            if (!part.delete()) throw new IOException("Could not discard oversized partial download");
            existing = 0;
        }

        HttpURLConnection conn = openFollowingRedirects(manifest.fileUrl(f), existing);
        activeConn = conn;
        if (cancelled.get()) conn.disconnect();
        try {
            int code = conn.getResponseCode();
            boolean append;
            if (code == HttpURLConnection.HTTP_PARTIAL && existing > 0) {
                append = true;
            } else if (code == HttpURLConnection.HTTP_OK) {
                append = false;
                existing = 0;
            } else if (code == 416) { // Range Not Satisfiable
                part.delete();
                conn.disconnect();
                conn = openFollowingRedirects(manifest.fileUrl(f), 0);
                activeConn = conn;
                code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new DownloadPolicy.Refused("HTTP " + code + " for " + f.path);
                }
                append = false;
                existing = 0;
            } else {
                throw new DownloadPolicy.Refused("HTTP " + code + " for " + f.path);
            }

            long written = existing;
            long lastReportMs = System.nanoTime() / 1_000_000;
            long lastReportBytes = written;
            byte[] buf = new byte[256 * 1024];
            rate.begin(lastReportMs);

            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 256 * 1024);
                 OutputStream out = new FileOutputStream(part, append)) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelled.get()) return;
                    DownloadPolicy.checkChunk(f.size, written, n);
                    out.write(buf, 0, n);
                    written += n;
                    long now = System.nanoTime() / 1_000_000;
                    if (now - lastReportMs >= 400) {
                        // Mobile data was switched off for it, or the network became one that costs: not a byte more.
                        if (ON_MOBILE_DATA.equals(networkProblem(appContext))) throw new IOException(ON_MOBILE_DATA);
                        rate.add(written - lastReportBytes, now);
                        listener.onProgress(baseCompleted + written, manifest.totalBytes,
                                fileIdx, fileCount, f.path, rate.mbps(), "Downloading");
                        lastReportMs = now;
                        lastReportBytes = written;
                    }
                }
                out.flush();
            }

            if (!cancelled.get() && written != f.size) {
                throw new IOException("Truncated download for " + f.path
                        + " (" + formatBytes(written) + " / " + formatBytes(f.size) + ")");
            }
        } finally {
            activeConn = null;
            conn.disconnect();
        }
    }

    private HttpURLConnection openFollowingRedirects(String urlStr, long rangeStart) throws IOException {
        URL current = DownloadPolicy.https(null, urlStr);
        for (int hops = 0; hops < MAX_REDIRECTS; hops++) {
            HttpURLConnection conn = (HttpURLConnection) current.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "LocalFrontier-Android/0.3");
            if (rangeStart > 0) {
                conn.setRequestProperty("Range", "bytes=" + rangeStart + "-");
            }
            // Registered before the first network wait, so pause() can also close a connection that hangs on the
            // response headers.
            activeConn = conn;
            if (cancelled.get()) {
                conn.disconnect();
                throw new IOException("paused");
            }
            int code;
            try {
                code = conn.getResponseCode();
            } catch (IOException e) {
                conn.disconnect();
                activeConn = null;
                throw e;
            }
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                activeConn = null;
                if (loc == null || loc.isEmpty()) throw new DownloadPolicy.Refused("Redirect without Location");
                current = DownloadPolicy.https(current, loc);
                continue;
            }
            return conn;
        }
        throw new DownloadPolicy.Refused("Too many redirects");
    }

    private String sha256File(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[1024 * 1024];
        try (InputStream in = new FileInputStream(file)) {
            int n;
            while ((n = in.read(buf)) != -1) {
                if (cancelled.get()) return "";
                md.update(buf, 0, n);
            }
        }
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder(64);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static void copyFile(File src, File dst) throws IOException {
        File tmp = new File(dst.getParentFile(), dst.getName() + ".part");
        byte[] buf = new byte[256 * 1024];
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(tmp)) {
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
        if (dst.exists()) dst.delete();
        if (!tmp.renameTo(dst)) throw new IOException("Could not copy " + src.getName());
    }

    static String formatBytes(long bytes) {
        if (bytes < 0) return "unknown";
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        }
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
    }

    /** A file that failed its checksum twice: not retried again. */
    static final class ChecksumException extends IOException {
        ChecksumException(String msg) {
            super(msg);
        }
    }

    /** A write the phone refuses for good: shown at once instead of retried. */
    static final class StorageException extends IOException {
        StorageException(String msg) {
            super(msg);
        }

        static StorageException from(IOException e, File dir) {
            String m = e.getMessage() == null ? "" : e.getMessage();
            if (m.contains("EACCES") || m.contains("EPERM") || m.contains("EROFS")) {
                return new StorageException("This app is not allowed to write into " + dir.getAbsolutePath()
                        + ". If the model was copied there from a computer, copy all of its files the same way,"
                        + " or delete that folder and download again.");
            }
            if (m.contains("ENOSPC")) {
                return new StorageException("The phone is out of storage. Free some space, then tap Retry.");
            }
            return null;
        }
    }
}
