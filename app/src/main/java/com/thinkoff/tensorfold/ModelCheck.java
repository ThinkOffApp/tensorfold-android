package com.thinkoff.tensorfold;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Checks the installed model against the manifest bundled with this build (no network). First every file's presence
 * and size, which takes under a second and finds an unfinished or older download; then, if those all match, each
 * file's SHA-256, one file at a time and in 1 MB pieces, so it can be stopped between pieces. Each file gets its own
 * result, so a damaged one is named and only that one needs downloading again.
 */
final class ModelCheck {
    private ModelCheck() {}

    enum State { OK, MISSING, WRONG_SIZE, DAMAGED, NOT_CHECKED }

    static final class FileResult {
        final String path;
        final State state;
        final long expectedSize, actualSize;
        final String detail;

        FileResult(String path, State state, long expectedSize, long actualSize) {
            this(path, state, expectedSize, actualSize, null);
        }

        FileResult(String path, State state, long expectedSize, long actualSize, String detail) {
            this.path = path;
            this.state = state;
            this.expectedSize = expectedSize;
            this.actualSize = actualSize;
            this.detail = detail;
        }
    }

    static final class Report {
        final List<FileResult> files;
        /** True when every file was hashed: only then can the model be called intact. */
        final boolean hashed;
        final boolean stopped;
        final int verified;

        Report(List<FileResult> files, boolean hashed, boolean stopped, int verified) {
            this.files = files;
            this.hashed = hashed;
            this.stopped = stopped;
            this.verified = verified;
        }

        int count(State s) {
            int n = 0;
            for (FileResult f : files) if (f.state == s) n++;
            return n;
        }

        boolean intact() {
            return hashed && !stopped && count(State.OK) == files.size();
        }

        /** Files to delete so the download fetches them again (damaged or of the wrong size). */
        List<String> toFetchAgain() {
            List<String> out = new ArrayList<>();
            for (FileResult f : files) if (f.state == State.DAMAGED || f.state == State.WRONG_SIZE) out.add(f.path);
            return out;
        }

        String summary() {
            StringBuilder sb = new StringBuilder();
            int n = files.size();
            if (count(State.MISSING) + count(State.WRONG_SIZE) > 0) {
                sb.append("The model is incomplete or from another version: ")
                        .append(count(State.OK) + count(State.NOT_CHECKED)).append(" of ").append(n)
                        .append(" files have the size this build expects.\n");
            } else if (stopped) {
                int bad = count(State.DAMAGED);
                sb.append("Stopped: ").append(verified).append(" of ").append(n).append(" files verified, ")
                        .append(bad == 0 ? "none damaged so far.\n" : bad + " damaged.\n");
            } else if (intact()) {
                sb.append("All ").append(n).append(" model files are intact (SHA-256 checked).\n");
            } else {
                sb.append(count(State.DAMAGED)).append(" of ").append(n).append(" files are damaged.\n");
            }
            for (FileResult f : files) {
                switch (f.state) {
                    case MISSING: sb.append("\nMissing: ").append(f.path); break;
                    case WRONG_SIZE:
                        sb.append("\nWrong size: ").append(f.path).append(" (")
                                .append(ModelDownloader.formatBytes(f.actualSize)).append(", expected ")
                                .append(ModelDownloader.formatBytes(f.expectedSize)).append(")");
                        break;
                    case DAMAGED: sb.append("\nDamaged: ").append(f.path); break;
                    default: break;
                }
                if (f.detail != null) sb.append("\nResolution error: ").append(f.path).append(" — ").append(f.detail);
            }
            return sb.toString();
        }
    }

    interface Progress {
        /** doneBytes of totalBytes hashed; file is the one being hashed (index from 1). */
        void update(long doneBytes, long totalBytes, int fileIndex, int fileCount, String file);
    }

    /** Presence and size of every file; no reading. */
    static Report sizes(File dir, List<ModelDownloader.ManifestFile> manifest) {
        List<FileResult> out = new ArrayList<>();
        for (ModelDownloader.ManifestFile m : manifest) {
            File f;
            try { f = ModelStore.resolveFile(dir, m); }
            catch (Exception failure) {
                out.add(new FileResult(m.path, State.MISSING, m.size, 0, failureDetail(failure)));
                continue;
            }
            if (!f.isFile()) out.add(new FileResult(m.path, State.MISSING, m.size, 0));
            else if (f.length() != m.size) out.add(new FileResult(m.path, State.WRONG_SIZE, m.size, f.length()));
            else out.add(new FileResult(m.path, State.NOT_CHECKED, m.size, m.size));
        }
        return new Report(out, false, false, 0);
    }

    private static String failureDetail(Throwable failure) {
        StringBuilder detail = new StringBuilder();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (detail.length() > 0) detail.append(" <- ");
            detail.append(current.getClass().getSimpleName());
            if (current.getMessage() != null && !current.getMessage().isEmpty()) detail.append(": ").append(current.getMessage());
        }
        return detail.toString();
    }

    /** Sizes first; when all match, every file's SHA-256. stop ends it between 1 MB pieces. */
    static Report run(File dir, List<ModelDownloader.ManifestFile> manifest, AtomicBoolean stop, Progress progress)
            throws Exception {
        Report pre = sizes(dir, manifest);
        if (pre.count(State.MISSING) + pre.count(State.WRONG_SIZE) > 0) return pre;
        long total = 0;
        for (ModelDownloader.ManifestFile m : manifest) total += m.size;
        List<FileResult> out = new ArrayList<>();
        long done = 0;
        byte[] buf = new byte[1024 * 1024];
        int verified = 0;
        for (int i = 0; i < manifest.size(); i++) {
            ModelDownloader.ManifestFile m = manifest.get(i);
            if (stop.get()) {
                for (int j = i; j < manifest.size(); j++) {
                    out.add(new FileResult(manifest.get(j).path, State.NOT_CHECKED, manifest.get(j).size, manifest.get(j).size));
                }
                return new Report(out, false, true, verified);
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            boolean cut = false;
            try (InputStream in = new FileInputStream(ModelStore.resolveFile(dir, m))) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    md.update(buf, 0, n);
                    done += n;
                    progress.update(done, total, i + 1, manifest.size(), m.path);
                    if (stop.get()) {
                        cut = true;
                        break;
                    }
                }
            }
            if (cut) {
                for (int j = i; j < manifest.size(); j++) {
                    out.add(new FileResult(manifest.get(j).path, State.NOT_CHECKED, manifest.get(j).size, manifest.get(j).size));
                }
                return new Report(out, false, true, verified);
            }
            String hex = hex(md.digest());
            out.add(new FileResult(m.path, hex.equals(m.sha256.toLowerCase(Locale.ROOT)) ? State.OK : State.DAMAGED, m.size, m.size));
            verified++;
        }
        return new Report(out, true, false, verified);
    }

    static String hex(byte[] d) {
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
