package com.thinkoff.tensorfold;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Download rows, live progress/pause/error formatting, licence terms and attribution text for
 * Dreamworld's picture, sound and voice models. Pure Java so host tests verify all states without Android.
 */
final class StoryDownloads {
    static final String POWERED_BY_STABILITY = "Powered by Stability AI";
    static final ImageModels.Model PICTURE_MODEL = ImageModels.KLEIN;
    static final AudioModels.Model SOUND_MODEL = AudioModels.SA3_SMALL_SFX;

    private StoryDownloads() {}

    enum State {
        IDLE,
        DOWNLOADING,
        WAITING,
        PAUSED,
        ERROR
    }

    /** Live status snapshot for one model, driven by DownloadService.Observer + on-disk partial bytes. */
    static final class Snapshot {
        final State state;
        final long doneBytes;
        final long totalBytes;
        final String detail;

        Snapshot(State state, long doneBytes, long totalBytes, String detail) {
            this.state = state;
            this.doneBytes = Math.max(0L, doneBytes);
            this.totalBytes = Math.max(0L, totalBytes);
            this.detail = detail == null ? "" : detail.trim();
        }

        static Snapshot idle(long totalBytes) {
            return new Snapshot(State.IDLE, 0L, totalBytes, "");
        }

        static Snapshot downloading(long doneBytes, long totalBytes, String phase) {
            return new Snapshot(State.DOWNLOADING, doneBytes, totalBytes, phase);
        }

        static Snapshot waiting(long doneBytes, long totalBytes, String reason) {
            return new Snapshot(State.WAITING, doneBytes, totalBytes, reason);
        }

        static Snapshot paused(long doneBytes, long totalBytes) {
            return new Snapshot(State.PAUSED, doneBytes, totalBytes, "");
        }

        static Snapshot error(long doneBytes, long totalBytes, String message) {
            return new Snapshot(State.ERROR, doneBytes, totalBytes, message);
        }
    }

    static final class Row {
        final ModelSpec spec;
        final String label;
        final State state;
        final long doneBytes;
        final long totalBytes;
        final String detail;
        final boolean optional;
        final boolean requiresTerms;
        final AudioModels.Model audioModel;

        Row(ModelSpec spec, String label, Snapshot snap, boolean optional,
            boolean requiresTerms, AudioModels.Model audioModel) {
            this.spec = spec;
            this.label = label;
            this.state = snap.state;
            this.doneBytes = snap.doneBytes;
            this.totalBytes = snap.totalBytes;
            this.detail = snap.detail;
            this.optional = optional;
            this.requiresTerms = requiresTerms;
            this.audioModel = audioModel;
        }

        boolean isActive() {
            return state == State.DOWNLOADING || state == State.WAITING;
        }

        boolean hasPartialData() {
            return doneBytes > 0L;
        }

        /** True only before the first byte is downloaded on a use-restricted sound model. */
        boolean needsTermsPrompt() {
            return requiresTerms && !hasPartialData() && !isActive();
        }

        /** Single-line or compact summary shown next to the Download / Pause / Continue button in New story. */
        String summary() {
            switch (state) {
                case DOWNLOADING:
                    if (totalBytes > 0 && doneBytes > 0) {
                        return label + " · " + formatProgress(doneBytes, totalBytes);
                    }
                    return label + " · Downloading…";
                case WAITING:
                    String why = detail.isEmpty() ? "Waiting for internet…" : detail;
                    return label + " · " + why;
                case PAUSED:
                    if (totalBytes > 0) {
                        return label + " · Paused · " + formatProgress(doneBytes, totalBytes);
                    }
                    return label + " · Paused";
                case ERROR:
                    String err = detail.isEmpty() ? "Download stopped." : detail;
                    return label + " · " + err;
                case IDLE:
                default:
                    String size = formatSize(totalBytes);
                    String base = size.isEmpty() ? label : (label + " · " + size);
                    return optional ? base + " (optional)" : base;
            }
        }

        String buttonLabel() {
            switch (state) {
                case DOWNLOADING:
                case WAITING:
                    return "Pause";
                case PAUSED:
                    return "Continue";
                case ERROR:
                    return hasPartialData() ? "Continue" : "Retry";
                case IDLE:
                default:
                    return "Download";
            }
        }
    }

    static String formatSize(long bytes) {
        if (bytes <= 0) return "";
        if (bytes >= 100_000_000L) {
            return String.format(Locale.US, "%.1f\u00A0GB", bytes / 1e9);
        }
        if (bytes >= 1_000_000L) {
            return String.format(Locale.US, "%.1f\u00A0MB", bytes / 1e6);
        }
        return String.format(Locale.US, "%.0f\u00A0KB", Math.max(1.0, bytes / 1e3));
    }

    static String formatProgress(long doneBytes, long totalBytes) {
        long clamped = totalBytes > 0 ? Math.min(Math.max(0L, doneBytes), totalBytes) : Math.max(0L, doneBytes);
        if (totalBytes >= 100_000_000L) {
            return String.format(Locale.US, "%.1f of %.1f\u00A0GB", clamped / 1e9, totalBytes / 1e9);
        }
        if (totalBytes >= 1_000_000L) {
            return String.format(Locale.US, "%.1f of %.1f\u00A0MB", clamped / 1e6, totalBytes / 1e6);
        }
        if (totalBytes > 0) {
            int pct = (int) ((clamped * 100L) / totalBytes);
            return pct + "%";
        }
        return formatSize(clamped);
    }

    /** Sums regular model/part files recursively under dir (ignoring tiny <= 128 B marker files). */
    static long bytesInDir(File dir) {
        if (dir == null || !dir.isDirectory()) return 0L;
        long total = 0L;
        File[] children = dir.listFiles();
        if (children == null) return 0L;
        for (File f : children) {
            if (f.isDirectory()) {
                total += bytesInDir(f);
            } else if (f.isFile()) {
                long len = f.length();
                if (len > 128L) total += len;
            }
        }
        return total;
    }

    /**
     * Resolves the effective Snapshot for a missing model from live observer state, active running flag,
     * and on-disk partial bytes (so reopening the app after an interrupted download shows Paused · Continue).
     * Terminal observer events (ERROR, PAUSED) take precedence over a transient running=true race
     * because ModelDownloader clears its running flag in a finally block after notifying listeners.
     */
    static Snapshot resolve(Snapshot observed, boolean running, long diskBytes, long totalBytes) {
        if (observed != null && observed.state == State.ERROR) {
            long done = Math.max(observed.doneBytes, diskBytes);
            long tot = observed.totalBytes > 0 ? observed.totalBytes : totalBytes;
            return Snapshot.error(done, tot, observed.detail);
        }
        if (observed != null && observed.state == State.PAUSED) {
            long done = Math.max(observed.doneBytes, diskBytes);
            long tot = observed.totalBytes > 0 ? observed.totalBytes : totalBytes;
            return Snapshot.paused(done, tot);
        }
        if (running) {
            if (observed != null && (observed.state == State.DOWNLOADING || observed.state == State.WAITING)) {
                long done = Math.max(observed.doneBytes, diskBytes);
                long tot = observed.totalBytes > 0 ? observed.totalBytes : totalBytes;
                return new Snapshot(observed.state, done, tot, observed.detail);
            }
            return Snapshot.downloading(diskBytes, totalBytes, "");
        }
        if (diskBytes > 0L) {
            return Snapshot.paused(diskBytes, totalBytes);
        }
        return Snapshot.idle(totalBytes);
    }

    /** True when any licence on this audio pack carries use restrictions that must be shown before download. */
    static boolean requiresTerms(AudioModels.Model model) {
        if (model == null) return false;
        for (AudioModels.License l : model.licenses) {
            if (l.useRestrictions) return true;
        }
        return false;
    }

    /** Full licence text shown in the pre-download terms dialog and from Help and about. */
    static String termsText(AudioModels.Model model) {
        if (model == null) return POWERED_BY_STABILITY;
        StringBuilder sb = new StringBuilder();
        if (model.spec.goodFor != null && !model.spec.goodFor.isEmpty()) {
            sb.append(model.spec.goodFor);
        }
        for (AudioModels.License l : model.licenses) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(l.part).append(" · ").append(l.name).append("\n").append(l.url);
        }
        if (requiresTerms(model)) {
            sb.append("\n\nRead both licenses before continuing. Their use restrictions apply to this model.");
        }
        sb.append("\n\n").append(POWERED_BY_STABILITY);
        return sb.toString();
    }

    /** The story voice in Settings: what it is for, its size, how much of it is here, and its licence. */
    static String voiceText(long totalBytes, long hereBytes, boolean ready, boolean running, String attribution) {
        String state = ready ? "on this phone"
                : running ? "downloading, " + formatProgress(hereBytes, totalBytes)
                : hereBytes > 0 ? "paused, " + formatProgress(hereBytes, totalBytes) : "not on this phone";
        return VoiceModels.CARAMEL.goodFor + "\n\n" + formatSize(totalBytes) + " · " + state + "\n\n" + VoiceModels.LICENSE + "\n"
                + VoiceModels.LICENSE_URL + "\n\n" + attribution;
    }

    /** Subtitle shown on the Help and about page for Stable Audio 3 attribution. */
    static String aboutSubtitle() {
        return POWERED_BY_STABILITY + " · Stable Audio 3 Small & Gemma terms";
    }

    /**
     * What New story says above the downloads while Qwen4 is not complete here: without it no book is written, and it is by
     * far the largest part. {@code begun}: some of it is here. {@code tooOld}: DeviceSupport doubts that this phone runs it.
     */
    static String chatModelNote(long totalBytes, boolean begun, boolean tooOld) {
        return "Qwen4 writes the story, and it is " + (begun ? "not complete" : "not") + " on this phone yet. It is a separate download of about "
                + Math.round(totalBytes / 1e9) + "\u00A0GB, in Settings → Model."
                + (tooOld ? " This phone is probably too old for it, so a book would most likely not work here." : "");
    }

    /**
     * Missing-model rows to display in New story: at most one line for FLUX.2 klein and one line for the sound model.
     * Installed models are omitted. Books still work without the sound model.
     */
    static List<Row> missingRows(boolean kleinReady, Snapshot kleinSnap,
                                 boolean soundReady, Snapshot soundSnap) {
        return missingRows(kleinReady, kleinSnap, soundReady, soundSnap, false, null);
    }

    /** {@code voiceMissing}: this phone is offered the story voice and does not have it. Books work without it too. */
    static List<Row> missingRows(boolean kleinReady, Snapshot kleinSnap, boolean soundReady, Snapshot soundSnap,
                                 boolean voiceMissing, Snapshot voiceSnap) {
        List<Row> rows = new ArrayList<>(3);
        if (!kleinReady) {
            rows.add(new Row(PICTURE_MODEL.spec, "FLUX.2 klein", kleinSnap,
                    false, false, null));
        }
        if (!soundReady) {
            rows.add(new Row(SOUND_MODEL.spec, "Sounds", soundSnap,
                    true, requiresTerms(SOUND_MODEL), SOUND_MODEL));
        }
        if (voiceMissing) rows.add(new Row(VoiceModels.CARAMEL, "Story voice, English", voiceSnap, true, false, null));
        return Collections.unmodifiableList(rows);
    }
}
