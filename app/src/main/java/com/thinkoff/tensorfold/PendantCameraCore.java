package com.thinkoff.tensorfold;

import java.util.Arrays;
import java.util.Locale;

/**
 * The pendant's camera, without Android: Bluetooth chunks put back together to whole JPEG pictures, pictures a second,
 * and the steps from Start to a live picture (the board restarts into its camera mode in between).
 */
final class PendantCameraCore {
    private PendantCameraCore() {}

    static final String LOOKING = "Looking for the pendant…";
    static final String SWITCHING = "The pendant is switching to its camera (a few seconds)…";
    static final String LIVE = "Live";
    static final String NEW_SOFTWARE = "The pendant's camera needs new software on the pendant";
    static final String NO_CAMERA = "No camera found on this pendant";
    static final String STOPPED = "The picture stopped. Tap Start to try again.";

    static final int MAX_PICTURE = 200_000;
    static final long KEEP_ALIVE_MS = 2_000;    // the board stops the pictures after 8 s without one
    static final long LIMIT_MS = 20_000;        // for finding the board, and again for its restart
    private static final long ASK_MS = 10_000;  // at least this long to ask, however late the board was found
    private static final long NO_PICTURE_MS = 8_000;

    private static final int START = 1, END = 2, IDR = 4, SOUND = 0x80;

    /** Chunks "[seq u16 LE][flags u8][payload]" to whole pictures. A broken picture is dropped, never shown. */
    static final class Assembler {
        private final byte[] buf = new byte[MAX_PICTURE];
        private int len = -1;      // -1: waiting for the next START
        private int next = -1;     // the seq that must come now; -1 before the first chunk
        private long boardMs;
        private int pictures, dropped, gaps;

        /** The whole JPEG when this chunk was its last one, else null. */
        byte[] add(byte[] chunk) {
            if (chunk == null || chunk.length < 3) return null;
            int flags = chunk[2] & 0xFF;
            if ((flags & SOUND) != 0) return null;   // the board's sound chunks count for themselves
            int seq = (chunk[0] & 0xFF) | (chunk[1] & 0xFF) << 8;
            if (next >= 0 && seq != next) {
                gaps++;
                drop();
            }
            next = (seq + 1) & 0xFFFF;
            int at = 3;
            if ((flags & START) != 0) {
                drop();   // a START before the END
                if (chunk.length < 7) return null;
                boardMs = (chunk[3] & 0xFFL) | (chunk[4] & 0xFFL) << 8 | (chunk[5] & 0xFFL) << 16 | (chunk[6] & 0xFFL) << 24;
                at = 7;
                len = 0;
            }
            if (len < 0) return null;
            int n = chunk.length - at;
            if (len + n > MAX_PICTURE) {
                drop();
                return null;
            }
            System.arraycopy(chunk, at, buf, len, n);
            len += n;
            if ((flags & END) == 0) return null;
            if (len < 4 || buf[0] != (byte) 0xFF || buf[1] != (byte) 0xD8
                    || buf[len - 2] != (byte) 0xFF || buf[len - 1] != (byte) 0xD9) {
                drop();
                return null;
            }
            byte[] jpeg = Arrays.copyOf(buf, len);
            len = -1;
            pictures++;
            return jpeg;
        }

        private void drop() {
            if (len >= 0) dropped++;
            len = -1;
        }

        long boardMs() { return boardMs; }
        int pictures() { return pictures; }
        int dropped() { return dropped; }
        int gaps() { return gaps; }
    }

    /** One picture as the board sends it, {@code payload} bytes a chunk: for the tests and the test pictures. */
    static java.util.List<byte[]> split(byte[] jpeg, int seq, long boardMs, int payload) {
        java.util.List<byte[]> out = new java.util.ArrayList<>();
        int at = 0;
        do {
            boolean first = at == 0;
            int n = Math.min(jpeg.length - at, first ? payload - 4 : payload);
            byte[] c = new byte[(first ? 7 : 3) + n];
            c[0] = (byte) seq;
            c[1] = (byte) (seq >> 8);
            c[2] = (byte) (IDR | (first ? START : 0) | (at + n == jpeg.length ? END : 0));
            if (first) for (int i = 0; i < 4; i++) c[3 + i] = (byte) (boardMs >> 8 * i);
            System.arraycopy(jpeg, at, c, c.length - n, n);
            out.add(c);
            at += n;
            seq++;
        } while (at < jpeg.length);
        return out;
    }

    /** Pictures a second over the last three seconds. */
    static final class Rate {
        private static final long OVER_MS = 3_000;
        private final java.util.ArrayDeque<Long> times = new java.util.ArrayDeque<>();
        private long since = -1;

        void add(long now) {
            if (since < 0) since = now;
            times.add(now);
        }

        float value(long now) {
            while (!times.isEmpty() && now - times.peek() >= OVER_MS) times.poll();
            if (since < 0) return 0;
            return times.size() * 1000f / Math.max(1000, Math.min(OVER_MS, now - since));
        }

        String text(long now) {
            return String.format(Locale.US, "%.1f pictures a second", value(now));
        }
    }

    enum Step { OFF, LOOKING, ASKING, SWITCHING, LIVE }

    /** What the bridge does next. */
    enum Do { NOTHING, CONNECT, CAM_ON, WATCH, END }

    /** From Start to live and to the end. Times are the caller's clock in ms; {@link #picture} may come from any thread. */
    static final class Session {
        private volatile Step step = Step.OFF;
        private volatile long lastPicture;
        private String line = "";
        private long until;
        private boolean asked;
        private boolean switched;   // the board itself said "restart"
        private boolean unsure;     // the link was lost before an answer: a restart into the camera mode, out of it, or none

        Step step() { return step; }
        String line() { return line; }
        boolean running() { return step != Step.OFF; }
        /** The board may be in its camera mode, or on the way there: it goes back by itself with another restart. */
        boolean mayRestart() { return asked || switched || unsure; }

        Do start(boolean linked, long now) {
            asked = switched = unsure = false;
            until = now + LIMIT_MS;
            line = LOOKING;
            step = Step.LOOKING;
            return linked ? linked(now) : Do.CONNECT;
        }

        Do linked(long now) {
            if (step != Step.LOOKING && step != Step.SWITCHING) return Do.NOTHING;
            step = Step.ASKING;
            until = Math.max(until, now + ASK_MS);
            asked = true;
            return Do.CAM_ON;
        }

        /** The link ended, or an attempt to connect did not work. */
        Do lost(long now) {
            switch (step) {
                case LIVE: return end(STOPPED);
                case ASKING:   // connect and ask again; the longer limit only once
                    if (switched || unsure) step = Step.SWITCHING; else switching(now);
                    unsure = true;
                    return Do.CONNECT;
                case LOOKING: case SWITCHING: return Do.CONNECT;
                default: return Do.NOTHING;
            }
        }

        /** The board's own answer to "cam on". */
        Do answered(boolean ok, String detail, long now) {
            if (step != Step.ASKING) return Do.NOTHING;
            String d = detail == null ? "" : detail.replace(" ", "").toLowerCase(Locale.US);
            if (!ok) {
                asked = false;
                return end(d.startsWith("nocamera") ? NO_CAMERA : NEW_SOFTWARE);
            }
            if (d.startsWith("restart")) {
                if (switched) return end(STOPPED);   // it was in the camera mode a moment ago: no restart after restart
                switched = true;
                switching(now);
                return Do.NOTHING;   // the link ends by itself
            }
            if (d.contains("\"cam\":\"none\"")) return end(NO_CAMERA);
            if (!d.contains("\"cam\":\"on\"")) return end(STOPPED);
            step = Step.LIVE;
            line = LIVE;
            lastPicture = now;
            return Do.WATCH;
        }

        /** "cam on" was not sent or not answered: asked again until the limit. */
        Do noAnswer() { return step == Step.ASKING ? Do.CAM_ON : Do.NOTHING; }

        void picture(long now) { lastPicture = now; }

        /** Pairing for the first time waits for the user: the limit starts after it. */
        void waitMore(long now) { until = now + LIMIT_MS; }

        Do tick(long now) {
            if (step == Step.OFF) return Do.NOTHING;
            if (step == Step.LIVE) return now - lastPicture > NO_PICTURE_MS ? end(STOPPED) : Do.NOTHING;
            return now > until ? end(step == Step.LOOKING ? PendantHIDCore.NOT_FOUND : STOPPED) : Do.NOTHING;
        }

        /** Ends with this line; null or empty when the user stopped it. */
        Do end(String why) {
            if (step == Step.OFF) return Do.NOTHING;
            step = Step.OFF;
            line = why == null ? "" : why;
            return Do.END;
        }

        /** The view was closed: an old ending is not shown in the next one. */
        void forget() {
            if (step == Step.OFF) line = "";
        }

        private void switching(long now) {
            step = Step.SWITCHING;
            line = SWITCHING;
            until = now + LIMIT_MS;
        }
    }
}
