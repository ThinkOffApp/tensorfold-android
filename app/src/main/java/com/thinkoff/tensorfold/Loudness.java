package com.thinkoff.tensorfold;

/**
 * Makes a voice from across the room as loud as one close by: up to four times, less when it is loud already.
 * RedMagic and Fold8, the same twelve commands from about a metre: 8 heard as recorded, 12 at four times (27 Dec 2026).
 */
final class Loudness {
    static final double MOST = 4, TOP = 26_000;
    private double peak;

    void raise(byte[] b, int n) {
        double now = 0;
        for (int k = 0; k + 1 < n; k += 2) now = Math.max(now, Math.abs((b[k] & 255) | b[k + 1] << 8));
        double before = gain();
        peak = Math.max(now, peak * .9);   // a loud moment is forgotten in about two seconds
        double after = gain();
        if (after < before) before = after;   // down at once, so nothing is cut off; up smoothly
        for (int k = 0; k + 1 < n; k += 2) {
            int v = (int) Math.round(((b[k] & 255) | b[k + 1] << 8) * (before + (after - before) * k / n));
            v = Math.max(-32768, Math.min(32767, v));
            b[k] = (byte) v;
            b[k + 1] = (byte) (v >> 8);
        }
    }
    private double gain() { return peak * MOST <= TOP ? MOST : Math.max(1, TOP / peak); }
}
