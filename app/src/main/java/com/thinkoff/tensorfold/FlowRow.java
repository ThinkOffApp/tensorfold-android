package com.thinkoff.tensorfold;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Lays its children out left to right and starts a new line when the next one does not fit (the remix chips). */
final class FlowRow extends ViewGroup {
    private final int gap;

    FlowRow(Context context, int gapPx) {
        super(context);
        gap = gapPx;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int mode = MeasureSpec.getMode(widthSpec);
        int limit = mode == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE
                : MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        int x = 0, rowHeight = 0, height = 0, widest = 0;
        boolean rowEmpty = true;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            c.measure(MeasureSpec.makeMeasureSpec(Math.max(0, limit), mode == MeasureSpec.UNSPECIFIED
                    ? MeasureSpec.UNSPECIFIED : MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int w = c.getMeasuredWidth(), h = c.getMeasuredHeight();
            if (!rowEmpty && x + gap + w > limit) {
                height += rowHeight + gap;
                x = 0;
                rowHeight = 0;
                rowEmpty = true;
            }
            x = rowEmpty ? w : x + gap + w;
            rowEmpty = false;
            rowHeight = Math.max(rowHeight, h);
            widest = Math.max(widest, x);
        }
        height += rowHeight;
        setMeasuredDimension(resolveSize(widest + getPaddingLeft() + getPaddingRight(), widthSpec),
                resolveSize(height + getPaddingTop() + getPaddingBottom(), heightSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int limit = r - l - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, rowHeight = 0;
        boolean rowEmpty = true;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            int w = c.getMeasuredWidth(), h = c.getMeasuredHeight();
            if (!rowEmpty && x + gap + w > limit) {
                y += rowHeight + gap;
                x = 0;
                rowHeight = 0;
                rowEmpty = true;
            }
            int left = rowEmpty ? 0 : x + gap;
            c.layout(getPaddingLeft() + left, getPaddingTop() + y, getPaddingLeft() + left + w, getPaddingTop() + y + h);
            x = left + w;
            rowEmpty = false;
            rowHeight = Math.max(rowHeight, h);
        }
    }
}
