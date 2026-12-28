package com.thinkoff.tensorfold;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.view.View;
import android.widget.TextView;

/**
 * Long-sustain phosphor like xscreensaver's {@code phosphor(6)}: each glyph flares when written,
 * then steps down a ramp toward the dimmest tone. Ramp endpoints come from the user's font color
 * for this role, scaled by brightest/dimmest settings.
 */
final class PhosphorText {
    static final int TICKS = 20;
    private static final long TICK_MS = 50L;

    private final TextView view;
    private final Context context;
    private final ChatFonts.Role role;
    private int[] palette = new int[TICKS];
    private int terminalBg = 0xFF050805;
    private String text = "";
    private int[] ages = new int[0];
    private boolean ticking;

    private final Runnable tickStep = new Runnable() {
        @Override public void run() {
            if (!view.isAttachedToWindow()) {
                ticking = false;
                return;
            }
            boolean live = false;
            for (int i = 0; i < ages.length; i++) {
                if (ages[i] < TICKS - 1) {
                    ages[i]++;
                    live = true;
                }
            }
            repaint();
            if (live) view.postDelayed(this, TICK_MS);
            else ticking = false;
        }
    };

    PhosphorText(TextView view, Context context, ChatFonts.Role role) {
        this.view = view;
        this.context = context.getApplicationContext();
        this.role = role;
        applyTypography();
        refreshPalette();
        float density = view.getResources().getDisplayMetrics().density;
        int pad = Math.round(4 * density);
        view.setBackgroundColor(terminalBg);
        view.setPadding(pad, pad, pad, pad);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { ensureTicking(); }
            @Override public void onViewDetachedFromWindow(View v) {
                view.removeCallbacks(tickStep);
                ticking = false;
            }
        });
    }

    static int commonPrefix(String previous, String next) {
        int i = 0;
        while (i < previous.length() && i < next.length() && previous.charAt(i) == next.charAt(i)) i++;
        return i > 0 && Character.isHighSurrogate(next.charAt(i - 1)) ? i - 1 : i;
    }

    void show(CharSequence chunk) {
        refreshPalette();
        String next = chunk == null ? "" : chunk.toString();
        if (text.equals(next)) return;
        int prefix = commonPrefix(text, next);
        int[] nextAges = new int[next.length()];
        for (int i = 0; i < prefix; i++) nextAges[i] = i < ages.length ? ages[i] : TICKS - 1;
        text = next;
        ages = nextAges;
        view.removeCallbacks(tickStep);
        if (!ValueAnimator.areAnimatorsEnabled() || !view.isShown()) {
            for (int i = prefix; i < ages.length; i++) ages[i] = TICKS - 1;
            repaint();
            ticking = false;
            return;
        }
        repaint();
        ensureTicking();
    }

    private void applyTypography() {
        ChatFonts.Look look = ChatFonts.look(context, role);
        Typeface face;
        switch (look.family) {
            case SANS: face = Typeface.SANS_SERIF; break;
            case SERIF: face = Typeface.SERIF; break;
            case MONOSPACE: face = Typeface.MONOSPACE; break;
            default: face = Typeface.MONOSPACE; break;
        }
        int style = Typeface.NORMAL;
        if (look.bold && look.italic) style = Typeface.BOLD_ITALIC;
        else if (look.bold) style = Typeface.BOLD;
        else if (look.italic) style = Typeface.ITALIC;
        view.setTypeface(face, style);
        view.setTextSize(look.sizeSp);
    }

    private void refreshPalette() {
        int base = PhosphorPalette.baseColor(context, role);
        palette = PhosphorPalette.ramp(context, role, TICKS);
        terminalBg = PhosphorPalette.terminalBackground(base);
        view.setBackgroundColor(terminalBg);
        view.setTextColor(palette[TICKS - 1]);
    }

    private void ensureTicking() {
        if (ticking || !view.isShown() || !view.isAttachedToWindow()) return;
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        for (int age : ages) {
            if (age < TICKS - 1) {
                ticking = true;
                view.postDelayed(tickStep, TICK_MS);
                return;
            }
        }
    }

    private void repaint() {
        if (text.isEmpty()) {
            view.setText("");
            return;
        }
        SpannableStringBuilder out = new SpannableStringBuilder(text);
        int i = 0;
        while (i < text.length()) {
            int age = i < ages.length ? ages[i] : TICKS - 1;
            int end = i + 1;
            while (end < text.length() && (end < ages.length ? ages[end] : TICKS - 1) == age) end++;
            out.setSpan(new Glyph(age, palette), i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            i = end;
        }
        view.setText(out);
    }

    private static final class Glyph extends CharacterStyle {
        private final int age;
        private final int[] palette;

        Glyph(int age, int[] palette) {
            this.age = age;
            this.palette = palette;
        }

        @Override public void updateDrawState(TextPaint paint) {
            int tick = Math.min(Math.max(age, 0), palette.length - 1);
            int color = palette[tick];
            paint.setColor(color);
            if (tick <= 2) {
                float flare = 1f - tick / 3f;
                float size = paint.getTextSize();
                paint.setShadowLayer(size * (0.12f + 0.55f * flare), 0, 0,
                        PhosphorPalette.flareShadow(palette[0], flare));
            } else paint.clearShadowLayer();
        }
    }
}