package com.thinkoff.tensorfold;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import java.io.FileOutputStream;
import java.io.IOException;

/** Debug-only fixture. Always draws a cat, with a different background for each seed. */
final class ImageNative {
    interface Progress { void step(int done, int total); }
    private static volatile boolean stopped;

    static long open(String dir, String kind) {
        stopped = false;
        return 1;
    }

    static void cancel(long handle) { stopped = true; }
    static void close(long handle) {}

    static int generate(long handle, String prompt, int w, int h, int steps, long seed, String file, String ref, Progress cb) {
        for (int i = 1; i <= steps; i++) {
            android.os.SystemClock.sleep(700);
            if (stopped) return 1;
            cb.step(i, steps);
        }
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try (FileOutputStream out = new FileOutputStream(file)) {
            Canvas c = new Canvas(b);
            c.scale(w / 512f, h / 512f);
            c.drawColor(android.graphics.Color.HSVToColor(new float[]{seed % 360, .30f, .97f}));
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xff302944);
            Path ears = new Path();
            ears.moveTo(112, 256);
            ears.lineTo(112, 82);
            ears.lineTo(256, 184);
            ears.lineTo(400, 82);
            ears.lineTo(400, 256);
            ears.close();
            c.drawPath(ears, p);
            c.drawOval(102, 144, 410, 395, p);
            for (int x : new int[]{194, 318}) {
                p.setColor(0xffffd681);
                c.drawCircle(x, 256, 31, p);
                p.setColor(0xff191627);
                c.drawOval(x - 9, 231, x + 9, 281, p);
                p.setColor(0xffffffff);
                c.drawCircle(x + 9, 244, 5, p);
            }
            p.setColor(0xffffb1c8);
            c.drawOval(243, 294, 269, 310, p);
            p.setColor(0xff302944);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(20);
            c.drawText("TEST PICTURE", 256, 462, p);
            return b.compress(Bitmap.CompressFormat.PNG, 100, out) ? 0 : -1;
        } catch (IOException e) {
            return -1;
        } finally {
            b.recycle();
        }
    }
}
