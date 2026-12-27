package com.thinkoff.tensorfold;

import android.animation.ValueAnimator;
import android.graphics.Color;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.widget.TextView;

/** A CRT trace. Only the latest portion excites the phosphor. Older glyphs keep their steady colour. */
final class PhosphorText {
    private static final int STEADY = 0xff80efa4;
    private static final int PEAK = 0xffdcffe1;
    private final TextView view;
    private final ValueAnimator sweep = ValueAnimator.ofFloat(0, 1);
    private String previous = "";
    private float phase;

    PhosphorText(TextView view) {
        this.view = view;
        view.setTypeface(android.graphics.Typeface.MONOSPACE);
        view.setTextColor(STEADY);
        sweep.setDuration(view.getResources().getInteger(android.R.integer.config_shortAnimTime));
        sweep.addUpdateListener(a -> {
            phase = (float) a.getAnimatedValue();
            view.invalidate();
        });
    }

    static int commonPrefix(String previous, String next) {
        int i = 0;
        while (i < previous.length() && i < next.length() && previous.charAt(i) == next.charAt(i)) i++;
        return i > 0 && Character.isHighSurrogate(next.charAt(i - 1)) ? i - 1 : i;
    }

    void show(CharSequence text) {
        String next = text.toString();
        if (previous.equals(next)) return;
        int start = commonPrefix(previous, next);
        previous = next;
        sweep.cancel();
        if (start == next.length() || !ValueAnimator.areAnimatorsEnabled() || !view.isShown()) {
            view.setText(text);
            return;
        }
        SpannableStringBuilder chars = new SpannableStringBuilder(text);
        chars.setSpan(new CharacterStyle() {
            @Override public void updateDrawState(TextPaint paint) {
                if (phase >= 1) return;
                float charge = Math.min(1, phase * 4);
                float glow = charge * (1 - phase);
                paint.setColor(android.graphics.Color.valueOf(
                        mix(Color.red(STEADY), Color.red(PEAK), glow),
                        mix(Color.green(STEADY), Color.green(PEAK), glow),
                        mix(Color.blue(STEADY), Color.blue(PEAK), glow),
                        .20f + .80f * charge).toArgb());
                paint.setShadowLayer(paint.getTextSize() * .32f * glow, 0, 0, 0xcc36ff72);
            }
        }, start, next.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        phase = 0;
        view.setText(chars);
        sweep.start();
    }

    private static float mix(int a, int b, float x) { return (a + (b - a) * x) / 255f; }
}
