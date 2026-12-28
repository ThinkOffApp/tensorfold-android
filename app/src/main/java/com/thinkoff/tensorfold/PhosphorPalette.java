package com.thinkoff.tensorfold;

import android.content.Context;
import android.graphics.Color;

/** xscreensaver-style phosphor ramp endpoints, scaled from the user's role text color. */
final class PhosphorPalette {
    static final float DEFAULT_BRIGHT = 1f;
    static final float DEFAULT_DIM = 1f;
    private static final float XS_PEAK_TOWARD_WHITE = 0.36f;
    private static final float XS_DIM_TOWARD_BLACK = 0.94f;

    static final float[] SCALE_CHOICES = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
    static final String[] SCALE_LABELS = {
            "50%", "75%", "100% (xscreensaver)", "125%", "150%", "200%",
    };

    private PhosphorPalette() {}

    static float brightScale(Context context) {
        return EngineSetup.prefs(context).getFloat("phosphor_bright_scale", DEFAULT_BRIGHT);
    }

    static float dimScale(Context context) {
        return EngineSetup.prefs(context).getFloat("phosphor_dim_scale", DEFAULT_DIM);
    }

    static void saveBrightScale(Context context, float scale) {
        EngineSetup.prefs(context).edit().putFloat("phosphor_bright_scale", scale).apply();
    }

    static void saveDimScale(Context context, float scale) {
        EngineSetup.prefs(context).edit().putFloat("phosphor_dim_scale", scale).apply();
    }

    static int scaleChoiceIndex(float value) {
        for (int i = 0; i < SCALE_CHOICES.length; i++) {
            if (Math.abs(SCALE_CHOICES[i] - value) < 0.01f) return i;
        }
        float nearest = SCALE_CHOICES[0];
        int idx = 0;
        for (int i = 1; i < SCALE_CHOICES.length; i++) {
            if (Math.abs(SCALE_CHOICES[i] - value) < Math.abs(nearest - value)) {
                nearest = SCALE_CHOICES[i];
                idx = i;
            }
        }
        return idx;
    }

    static String scaleSummary(float bright, float dim) {
        return SCALE_LABELS[scaleChoiceIndex(bright)] + " / " + SCALE_LABELS[scaleChoiceIndex(dim)];
    }

    static int baseColor(Context context, ChatFonts.Role role) {
        return ChatFonts.look(context, role).color;
    }

    static int terminalBackground(int baseArgb) {
        return blend(baseArgb, 0xFF000000, 0.93f);
    }

    static int[] ramp(Context context, ChatFonts.Role role, int ticks) {
        return ramp(baseColor(context, role), brightScale(context), dimScale(context), ticks);
    }

    static int[] ramp(int baseArgb, float brightScale, float dimScale, int ticks) {
        float peakMix = clamp(XS_PEAK_TOWARD_WHITE * brightScale, 0f, 1f);
        float dimMix = clamp(XS_DIM_TOWARD_BLACK * dimScale, 0f, 1f);
        if (brightScale > 1f) peakMix = clamp(peakMix + (brightScale - 1f) * 0.25f, 0f, 1f);
        if (dimScale < 1f) dimMix = clamp(dimMix * dimScale, 0f, 1f);
        int peak = blend(baseArgb, 0xFFFFFFFF, peakMix);
        int dim = blend(baseArgb, 0xFF000000, dimMix);
        int[] colors = new int[ticks];
        for (int t = 0; t < ticks; t++) {
            float b = 1f - (float) t / Math.max(1, ticks - 1);
            b *= b;
            colors[t] = blend(dim, peak, b);
        }
        return colors;
    }

    static int flareShadow(int peakArgb, float flare) {
        int r = Color.red(peakArgb);
        int g = Color.green(peakArgb);
        int b = Color.blue(peakArgb);
        return Color.argb(Math.round(200 * flare), r, g, b);
    }

    private static int blend(int from, int to, float t) {
        t = clamp(t, 0f, 1f);
        int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * t);
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * t);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * t);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
        return Color.argb(a, r, g, b);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}