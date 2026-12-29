package com.thinkoff.tensorfold;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.TypedValue;
import android.view.View;

/** One row of a Fleet card: a label, a bar, the last hours as a small curve, and the number. Same scale in every card. */
final class FleetMeter extends View {
    /** ThinkOff green, yellow, light pink and bright pink: from plenty left to almost full. */
    static final int[] COLORS = {0xFF75E802, 0xFFFFDF34, 0xFFFF93F3, 0xFFFC43F5};
    private static final int TRACK = 0x24FFFFFF;

    private final FleetCore.Meter meter;
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG), value = new Paint(Paint.ANTI_ALIAS_FLAG),
            bar = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curve = new Path();

    FleetMeter(Context c, FleetCore.Meter meter, int muted) {
        super(c);
        this.meter = meter;
        int color = COLORS[meter.level];
        label.setTextSize(sp(12));
        label.setColor(muted);
        value.setTextSize(sp(12));
        value.setColor(color);
        value.setTextAlign(Paint.Align.RIGHT);
        line.setColor(color);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(dp(1.5f));
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeCap(Paint.Cap.ROUND);
        setContentDescription(meter.label + " " + meter.reading);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Math.round(Math.max(dp(24), sp(12) * 1.9f)));
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), mid = getHeight() / 2f, gap = dp(8);
        float text = mid - (label.ascent() + label.descent()) / 2;
        canvas.drawText(meter.label, 0, text, label);
        canvas.drawText(meter.reading, w, text, value);
        float left = label.measureText("Memory") + gap, right = w - value.measureText("888 of 888 GB") - gap, side = dp(56);
        // The curve needs room: with very large text the bar matters more.
        boolean curves = right - left > side * 2;
        if (curves) {
            float from = right - side, top = mid - dp(8), high = dp(16);
            int n = meter.past.size();
            if (n > 1) {
                curve.rewind();
                for (int i = 0; i < n; i++) {
                    float x = from + side * i / (n - 1), y = top + high * (1 - meter.past.get(i).floatValue());
                    if (i == 0) curve.moveTo(x, y); else curve.lineTo(x, y);
                }
                canvas.drawPath(curve, line);
            }
            right = from - gap;
        }
        if (right <= left) return;
        float r = dp(3);
        bar.setColor(TRACK);
        canvas.drawRoundRect(left, mid - r, right, mid + r, r, r, bar);
        if (meter.fill > 0) {
            bar.setColor(line.getColor());
            canvas.drawRoundRect(left, mid - r, left + Math.max(2 * r, (float) ((right - left) * meter.fill)), mid + r, r, r, bar);
        }
    }

    private float dp(float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
    private float sp(float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics()); }
}
