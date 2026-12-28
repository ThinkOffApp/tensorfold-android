package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Settings > Hardware > Pendant camera: the pendant's live pictures, full screen. The camera runs only between Start
 * and Stop with this view on the screen. Pictures are in memory only: none is saved, sent, logged or given to the model.
 */
final class PendantCameraView implements PendantHIDBridge.CameraListener {
    private static final int BG = 0xFF08080C, SURFACE_RAISED = 0xFF1E1E2B, BORDER = 0x17FFFFFF, LAVENDER = 0xFFE6B8FF,
            DEEP_MAGENTA = 0xFFC71585, TEXT_SOFT = 0xFFD2D0DC, TEXT_MUTED = 0xFF9894A8;

    /** The view on screen, for ChatActivity to stop when it leaves the screen. */
    private static PendantCameraView current;

    private final Activity activity;
    private final Dialog dialog;
    private final ImageView picture;
    private final TextView line, rateLine, button;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread decoding = new HandlerThread("pendant-cam-picture");
    private final Handler decoder;
    private final boolean demo;
    private volatile boolean live;
    private volatile Thread demoThread;

    private final AtomicReference<byte[]> newest = new AtomicReference<>();
    /** Bitmaps nobody draws any more. The one on screen and the one before it (still in the last frame) are not here. */
    private final ConcurrentLinkedQueue<Bitmap> spare = new ConcurrentLinkedQueue<>();
    private Bitmap shown, before;
    private PendantCameraCore.Rate rate = new PendantCameraCore.Rate();

    static void open(Activity activity) { show(activity, false); }

    /** Debug builds only (ChatActivity.pendantCameraDemo): moving test pictures instead of a pendant. */
    static void openDemo(Activity activity) { show(activity, true); }

    private static void show(Activity activity, boolean demo) {
        close();
        current = new PendantCameraView(activity, demo);
        current.dialog.show();
        if (demo) current.start();
    }

    /** The activity is ending: a dialog must not outlive it. */
    static void close() {
        if (current != null) current.dialog.dismiss();
    }

    /** onPause ({@code gone} false) and onStop: the camera goes off. Android's pairing question is no leaving. */
    static void screenLeft(boolean gone) {
        PendantCameraView v = current;
        if (v != null && (gone || !PendantHIDBridge.get().isPairing())) v.stop();
    }

    private PendantCameraView(Activity activity, boolean demo) {
        this.activity = activity;
        this.demo = demo;
        decoding.start();
        decoder = new Handler(decoding.getLooper());

        dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(14), dp(12), dp(10));
        TextView back = text("‹", 28, LAVENDER);
        back.setPadding(dp(8), 0, dp(14), dp(4));
        back.setContentDescription("Close");
        back.setOnClickListener(v -> dialog.dismiss());
        bar.addView(back);
        TextView title = text(HardwareCore.ROW_PENDANT_CAMERA, 18, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        bar.addView(title);
        root.addView(bar);

        picture = new ImageView(activity);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setBackgroundColor(Color.BLACK);
        picture.setContentDescription("What the pendant's camera sees");
        root.addView(picture, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        line = text("", 15, TEXT_SOFT);
        line.setGravity(Gravity.CENTER);
        line.setPadding(dp(20), dp(14), dp(20), 0);
        line.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(line);
        rateLine = text("", 13, TEXT_MUTED);
        rateLine.setGravity(Gravity.CENTER);
        rateLine.setPadding(dp(20), dp(4), dp(20), dp(12));
        root.addView(rateLine);

        button = text("Start", 16, Color.WHITE);
        button.setTypeface(null, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(44), dp(14), dp(44), dp(14));
        button.setOnClickListener(v -> {
            if (running()) stop(); else start();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(20);
        root.addView(button, lp);

        // Android 15 draws windows edge to edge (as in RoomsScreen).
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        dialog.setContentView(root);
        dialog.setOnDismissListener(d -> {
            stop();
            PendantHIDBridge.get().cameraClosed(this);
            if (current == this) current = null;
            decoding.quitSafely();
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        }
        onCameraState();
    }

    private boolean running() { return demo ? demoThread != null : PendantHIDBridge.get().cameraRunning(); }

    private void start() {
        if (running()) return;
        if (demo) startDemo(); else PendantHIDBridge.get().startCamera(activity, this);
    }

    private void stop() {
        if (!running()) return;
        if (demo) {
            demoThread = null;
            onCameraState();
        } else {
            PendantHIDBridge.get().stopCamera();
        }
    }

    @Override
    public void onCameraState() {
        boolean on = running();
        boolean nowLive = demo ? on : PendantHIDBridge.get().cameraLive();
        line.setText(demo ? on ? PendantCameraCore.LIVE : "" : PendantHIDBridge.get().cameraLine());
        button.setText(on ? "Stop" : "Start");
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? SURFACE_RAISED : DEEP_MAGENTA);
        if (on) g.setStroke(dp(1), BORDER);
        g.setCornerRadius(dp(24));
        button.setBackground(g);
        if (nowLive == live) return;
        live = nowLive;
        Window w = dialog.getWindow();
        main.removeCallbacks(everySecond);
        if (live) {
            if (w != null) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            rate = new PendantCameraCore.Rate();
            everySecond.run();
        } else {
            if (w != null) w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            rateLine.setText("");
            // No old picture stays: it would look like a live one.
            picture.setImageDrawable(null);
            newest.set(null);
            spare.clear();
            shown = before = null;
        }
    }

    private final Runnable everySecond = new Runnable() {
        @Override
        public void run() {
            rateLine.setText(rate.text(SystemClock.elapsedRealtime()));
            main.postDelayed(this, 1000);
        }
    };

    /** Only the newest picture waits for the decoder: a slow phone skips pictures and never falls behind. */
    @Override
    public void onPicture(byte[] jpeg) {
        if (newest.getAndSet(jpeg) == null) decoder.post(this::decode);
    }

    private void decode() {
        byte[] jpeg = newest.getAndSet(null);
        if (jpeg == null || !live) return;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inMutable = true;
        o.inBitmap = spare.poll();
        Bitmap b;
        try {
            b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        } catch (IllegalArgumentException e) {   // the old bitmap is too small for this picture
            o.inBitmap = null;
            b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
        }
        if (b == null) return;
        Bitmap ready = b;
        main.post(() -> {
            if (!live) return;
            if (before != null) spare.offer(before);
            before = shown;
            shown = ready;
            picture.setImageBitmap(ready);
            rate.add(SystemClock.elapsedRealtime());
        });
    }

    /** Test pictures, cut into Bluetooth chunks and put together again by the same assembler as the pendant's. */
    private void startDemo() {
        Thread t = new Thread(() -> {
            PendantCameraCore.Assembler assembler = new PendantCameraCore.Assembler();
            Bitmap b = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            int seq = 0;
            for (int n = 0; demoThread == Thread.currentThread(); n++) {
                c.drawColor(0xFF15151E);
                p.setColor(DEEP_MAGENTA);
                c.drawCircle(320 + 220 * (float) Math.sin(n / 12.0), 240 + 140 * (float) Math.cos(n / 9.0), 60, p);
                p.setColor(LAVENDER);
                p.setTextSize(36);
                c.drawText("Test picture " + n, 24, 52, p);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.JPEG, 70, out);
                for (byte[] chunk : PendantCameraCore.split(out.toByteArray(), seq, SystemClock.uptimeMillis(), 509)) {
                    seq = (seq + 1) & 0xFFFF;
                    byte[] jpeg = assembler.add(chunk);
                    if (jpeg != null) onPicture(jpeg);
                }
                SystemClock.sleep(100);
            }
        }, "pendant-cam-demo");
        demoThread = t;
        onCameraState();
        t.start();
    }

    private TextView text(String s, float size, int color) {
        TextView t = new TextView(activity);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private int dp(int v) { return Math.round(v * activity.getResources().getDisplayMetrics().density); }
}
