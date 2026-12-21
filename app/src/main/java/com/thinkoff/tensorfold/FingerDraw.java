package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;

/**
 * A drawing (Sketch strokes on a 0 to 100 square) as finger strokes on the phone's screen, for phone control's draw
 * step: the model opens a drawing tool in another app (an Instagram story's pen, a tester, 19 Dec 2026) and draws there.
 * Plain Java, so the mapping is checked on the host.
 */
final class FingerDraw {
    /** The square takes at most this share of the screen's width, and of its height. */
    static final float WIDTH_SHARE = 0.8f, HEIGHT_SHARE = 0.5f;

    private FingerDraw() {
    }

    /** The strokes of a draw step's argument: the Sketch forms (pen rows or shapes), repeats and ladders dropped. */
    static List<int[]> strokes(String arg) {
        if (arg == null) return new ArrayList<>();
        String a = arg.trim();
        // One stroke given alone, [0,3,20,50,80,50]: a list of one.
        if (a.replaceAll("\\s", "").matches("^\\[-?\\d.*")) a = "[" + a + "]";
        return Sketch.tidy(Sketch.parse(a));
    }

    /** Where the square sits: left, top and side in pixels, centred on the screen, clear of its top and bottom bars. */
    static float[] square(int screenW, int screenH) {
        float side = Math.min(screenW * WIDTH_SHARE, screenH * HEIGHT_SHARE);
        return new float[]{(screenW - side) / 2f, (screenH - side) / 2f, side};
    }

    /** One stroke's points in screen pixels: x, y, x, y. */
    static float[] points(int[] stroke, int screenW, int screenH) {
        float[] sq = square(screenW, screenH);
        int n = (stroke.length - 2) / 2;
        float[] p = new float[n * 2];
        for (int i = 0; i < n; i++) {
            p[2 * i] = sq[0] + sq[2] * clamp(stroke[2 + 2 * i]) / 100f;
            p[2 * i + 1] = sq[1] + sq[2] * clamp(stroke[3 + 2 * i]) / 100f;
        }
        return p;
    }

    /** How long the finger takes: about 1.5 ms a pixel, so apps see a drawn line, not a fling. */
    static long durationMs(float[] p) {
        double len = 0;
        for (int i = 2; i + 1 < p.length; i += 2) len += Math.hypot(p[i] - p[i - 2], p[i + 1] - p[i - 1]);
        return Math.max(200, Math.min(3000, Math.round(len * 1.5)));
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(100, v));
    }
}
