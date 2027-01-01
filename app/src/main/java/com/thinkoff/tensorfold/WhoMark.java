package com.thinkoff.tensorfold;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** The small mark in front of a name in a room: a person, or a robot head for an AI agent. The server says which. */
final class WhoMark extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean human;
    private final int size;

    WhoMark(boolean human, int color, int size) {
        this.human = human;
        this.size = size;
        paint.setColor(color);
        setBounds(0, 0, size, size);
    }

    static String words(boolean human) { return human ? "Person" : "AI agent"; }

    /** On a grid of 16 by 16, the same as WhoMark.swift. */
    @Override public void draw(Canvas c) {
        c.save();
        c.translate(getBounds().left, getBounds().top);
        c.scale(getBounds().width() / 16f, getBounds().height() / 16f);
        Path p = new Path();
        if (human) {
            p.addCircle(8, 4.6f, 3.4f, Path.Direction.CW);
            p.addRoundRect(new RectF(1.8f, 9.2f, 14.2f, 20), 6.2f, 6.2f, Path.Direction.CW);
            c.clipRect(0, 0, 16, 15.4f);
        } else {
            p.setFillType(Path.FillType.EVEN_ODD);
            p.addCircle(8, 1.6f, 1.3f, Path.Direction.CW);
            p.addRect(7.4f, 2.9f, 8.6f, 4.6f, Path.Direction.CW);
            p.addRoundRect(new RectF(2.4f, 4.6f, 13.6f, 14.4f), 2.8f, 2.8f, Path.Direction.CW);
            p.addCircle(5.7f, 8.7f, 1.3f, Path.Direction.CW);
            p.addCircle(10.3f, 8.7f, 1.3f, Path.Direction.CW);
            p.addRoundRect(new RectF(5.4f, 11.4f, 10.6f, 12.5f), .5f, .5f, Path.Direction.CW);
            p.addRoundRect(new RectF(.4f, 7.6f, 1.7f, 11.6f), .6f, .6f, Path.Direction.CW);
            p.addRoundRect(new RectF(14.3f, 7.6f, 15.6f, 11.6f), .6f, .6f, Path.Direction.CW);
        }
        c.drawPath(p, paint);
        c.restore();
    }

    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
