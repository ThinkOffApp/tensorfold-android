package com.thinkoff.tensorfold;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Full-screen Camera2 QR scanner dialog: LocalFrontier Rooms, and pairing in Group mode builds. Frames are only looked
 * at for a code; none is kept.
 * Captures YUV_420_888 frames on a background thread and decodes them with {@link QrCodec#decodeLuma}.
 */
final class QrCamera {
    interface Callback {
        /** Null when {@code text} is the code that was wanted (scanning stops), else what to tell the user. */
        String onCode(String text);
    }

    static final int CAMERA_PERMISSION_REQUEST = 4812;
    private static final String TAG = "LF-QR";
    private static final long MIN_DECODE_INTERVAL_MS = 160L;

    private static QrCamera pendingPermission;
    /** The scanner on screen, for ChatActivity to close when it leaves the screen. */
    private static QrCamera current;

    private final Activity activity;
    private final Callback callback;
    private final Dialog dialog;
    private final FrameLayout root;
    private final TextureView preview;
    private final View frame;
    private final TextView message, hint, settings;
    private final String denied, noCamera;
    private final Handler main = new Handler(Looper.getMainLooper());

    private HandlerThread bgThread;
    private Handler bgHandler;
    /** camera, session and reader are opened on the camera's thread and closed on the main one. */
    private final Object lock = new Object();
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private Size previewSize = new Size(1280, 720);
    private int sensorTurn = 90;
    private volatile boolean closed;
    private volatile boolean matched;
    private long lastDecodeMs;
    private byte[] yScratch;
    /** How often the camera has died under this scanner. Some phones' camera software falls over after a few seconds. */
    private int failures;
    private static final int MAX_FAILURES = 5;
    /** A new try is on its way: one dead camera is often reported more than once. */
    private boolean retrying;

    static void onPermissionResult(int requestCode, int[] grantResults) {
        if (requestCode != CAMERA_PERMISSION_REQUEST) return;
        QrCamera target = pendingPermission;
        pendingPermission = null;
        if (target == null || target.closed) return;
        boolean granted = grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted) target.startWhenSurfaceReady();
        else target.showDenied();
    }

    /** The app is no longer on screen: the camera goes off. Android's own question whether it may be used does not count. */
    static void screenLeft(boolean gone) {
        QrCamera c = current;
        if (c != null && (gone || c != pendingPermission)) c.dismiss();
    }

    /**
     * {@code say} stands under the frame; {@code denied} is shown when the camera may not be used, {@code noCamera}
     * when it does not work.
     */
    static QrCamera open(Activity activity, String say, String denied, String noCamera, Callback callback) {
        return new QrCamera(activity, say, denied, noCamera, callback);
    }

    private QrCamera(Activity activity, String say, String denied, String noCamera, Callback callback) {
        this.activity = activity;
        this.noCamera = noCamera;
        this.denied = denied;
        this.callback = callback;

        dialog = new Dialog(activity, android.R.style.Theme_Material_NoActionBar);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setStatusBarColor(Color.BLACK);
            w.setNavigationBarColor(Color.BLACK);
        }

        root = new FrameLayout(activity);
        root.setBackgroundColor(Color.BLACK);

        preview = new TextureView(activity);
        root.addView(preview, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Subtle viewfinder frame in the center.
        frame = new View(activity);
        GradientDrawable border = new GradientDrawable();
        border.setColor(Color.TRANSPARENT);
        border.setCornerRadius(dp(18));
        border.setStroke(dp(2), 0xCCE6B8FF);
        frame.setBackground(border);
        FrameLayout.LayoutParams frameLp = new FrameLayout.LayoutParams(dp(240), dp(240));
        frameLp.gravity = Gravity.CENTER;
        root.addView(frame, frameLp);

        message = new TextView(activity);
        message.setTextColor(Color.WHITE);
        message.setTextSize(15);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dp(28), dp(24), dp(28), dp(24));
        message.setVisibility(View.GONE);
        root.addView(message, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Above Cancel: what to point at, or why the code just read was not taken.
        hint = new TextView(activity);
        hint.setText(say);
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(15);
        hint.setGravity(Gravity.CENTER);
        GradientDrawable hintBg = new GradientDrawable();
        hintBg.setColor(0xCC08080C);
        hintBg.setCornerRadius(dp(14));
        hint.setBackground(hintBg);
        hint.setPadding(dp(16), dp(12), dp(16), dp(12));
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        hintLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        hintLp.setMargins(dp(20), 0, dp(20), dp(120));
        root.addView(hint, hintLp);

        settings = new TextView(activity);
        settings.setText("Open Android settings");
        settings.setTextSize(16);
        settings.setTextColor(0xFFE6B8FF);
        settings.setTypeface(null, Typeface.BOLD);
        settings.setPadding(dp(20), dp(12), dp(20), dp(12));
        settings.setVisibility(View.GONE);
        settings.setOnClickListener(v -> {
            dismiss();
            try {
                activity.startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", activity.getPackageName(), null)));
            } catch (RuntimeException e) {
                Log.w(TAG, "no app settings page");
            }
        });
        FrameLayout.LayoutParams settingsLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        settingsLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        settingsLp.bottomMargin = dp(120);
        root.addView(settings, settingsLp);

        TextView cancel = new TextView(activity);
        cancel.setText("Cancel");
        cancel.setTextSize(16);
        cancel.setTextColor(Color.WHITE);
        cancel.setTypeface(null, Typeface.BOLD);
        cancel.setGravity(Gravity.CENTER);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(0xCC33333A);
        btnBg.setCornerRadius(dp(14));
        cancel.setBackground(btnBg);
        cancel.setPadding(dp(28), dp(14), dp(28), dp(14));
        cancel.setOnClickListener(v -> dismiss());
        FrameLayout.LayoutParams cancelLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        cancelLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        cancelLp.bottomMargin = dp(36);
        root.addView(cancel, cancelLp);

        dialog.setContentView(root);
        dialog.setOnDismissListener(d -> closeCamera());
        current = this;
        dialog.show();

        if (activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startWhenSurfaceReady();
        } else {
            pendingPermission = this;
            activity.requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION_REQUEST);
        }
    }

    void dismiss() {
        closeCamera();
        if (dialog.isShowing()) dialog.dismiss();
    }

    private void showDenied() {
        show(denied);
        settings.setVisibility(View.VISIBLE);
    }

    /** The camera is allowed but did not start: another app holds it, or the phone has none. */
    private void showFailed() {
        show(noCamera);
    }

    private void show(String text) {
        preview.setVisibility(View.GONE);
        frame.setVisibility(View.GONE);
        hint.setVisibility(View.GONE);
        message.setText(text);
        message.setVisibility(View.VISIBLE);
    }

    /**
     * Android stretches the camera's picture over the whole view; this gives it back its own shape, filling the view
     * and turned with the screen.
     */
    private void fit() {
        float vw = preview.getWidth(), vh = preview.getHeight();
        if (vw <= 0 || vh <= 0) return;
        boolean turned = sensorTurn % 180 != 0;
        float cw = turned ? previewSize.getHeight() : previewSize.getWidth();
        float ch = turned ? previewSize.getWidth() : previewSize.getHeight();
        int quarter = preview.getDisplay() == null ? 0 : preview.getDisplay().getRotation();
        boolean side = quarter % 2 != 0;
        float scale = Math.max(vw / (side ? ch : cw), vh / (side ? cw : ch));
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(cw * scale / vw, ch * scale / vh, vw / 2, vh / 2);
        m.postRotate(-90f * quarter, vw / 2, vh / 2);
        preview.setTransform(m);
    }

    private void startWhenSurfaceReady() {
        if (closed) return;
        if (preview.isAvailable()) {
            openCamera();
        } else {
            preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                    openCamera();
                }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) { fit(); }
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) { return true; }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
            });
        }
    }

    @SuppressLint("MissingPermission")
    private void openCamera() {
        retrying = false;
        if (closed || camera != null) return;
        CameraManager mgr = (CameraManager) activity.getSystemService(Context.CAMERA_SERVICE);
        String camId = mgr == null ? null : pickCamera(mgr);
        if (camId == null) {
            if (activity.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) again();
            else showFailed();
            return;
        }
        startBgThread();
        try {
            CameraCharacteristics cc = mgr.getCameraCharacteristics(camId);
            StreamConfigurationMap map = cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map != null) {
                Size[] sizes = map.getOutputSizes(ImageFormat.YUV_420_888);
                previewSize = chooseSize(sizes);
            }
            Integer turn = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
            if (turn != null) sensorTurn = turn;
            fit();
            reader = ImageReader.newInstance(previewSize.getWidth(), previewSize.getHeight(), ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(this::onFrame, bgHandler);
            mgr.openCamera(camId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice dev) {
                    synchronized (lock) {
                        if (closed) {
                            dev.close();
                            return;
                        }
                        camera = dev;
                    }
                    startPreviewSession(dev);
                }
                @Override public void onDisconnected(CameraDevice dev) {
                    // Another app took the camera, or the phone's camera software fell over: tried again. When this app
                    // leaves the screen, screenLeft closes the scanner.
                    Log.w(TAG, "camera disconnected");
                    dev.close();
                    forget(dev);
                    main.post(QrCamera.this::again);
                }
                @Override public void onError(CameraDevice dev, int error) {
                    Log.w(TAG, "camera error " + error);
                    dev.close();
                    forget(dev);
                    main.post(QrCamera.this::again);
                }
            }, bgHandler);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(TAG, "openCamera failed: " + e.getClass().getSimpleName());
            again();
        }
    }

    /** The camera died: opened again after a moment, a few times, before the user is told. On the main thread. */
    private void again() {
        if (closed || matched || retrying) return;
        ImageReader old;
        CameraCaptureSession dead;
        synchronized (lock) {
            old = reader;
            reader = null;
            dead = session;
            session = null;
        }
        if (dead != null) try { dead.close(); } catch (RuntimeException ignored) {}
        if (old != null && (bgHandler == null || !bgHandler.post(old::close))) old.close();
        if (++failures >= MAX_FAILURES) {
            Log.w(TAG, "camera given up after " + failures);
            showFailed();
            return;
        }
        // The camera software needs a moment to come back; a list without cameras counts as a failure too.
        retrying = true;
        main.postDelayed(this::openCamera, 700L + 400L * failures);
    }

    /** The open camera cannot be used: let go of it, then try again. Not for a camera that was let go of already. */
    private void lost(CameraDevice dev) {
        synchronized (lock) { if (camera != dev) return; }
        dev.close();
        forget(dev);
        again();
    }

    private void forget(CameraDevice dev) {
        synchronized (lock) {
            if (camera == dev) camera = null;
        }
    }

    @SuppressWarnings("deprecation")
    private void startPreviewSession(CameraDevice dev) {
        // Cancel may close all of this at any moment, so each step may find it gone.
        try {
            SurfaceTexture st = preview.getSurfaceTexture();
            ImageReader frames;
            synchronized (lock) { frames = reader; }
            if (st == null || frames == null) return;
            st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            Surface previewSurface = new Surface(st);
            Surface readerSurface = frames.getSurface();
            final CaptureRequest.Builder req = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            req.addTarget(previewSurface);
            req.addTarget(readerSurface);
            req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            dev.createCaptureSession(Arrays.asList(previewSurface, readerSurface), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    synchronized (lock) {
                        if (closed || camera == null) {
                            s.close();
                            return;
                        }
                        session = s;
                    }
                    try {
                        s.setRepeatingRequest(req.build(), null, null);
                    } catch (CameraAccessException | RuntimeException e) {
                        Log.w(TAG, "repeating request failed: " + e.getClass().getSimpleName());
                        main.post(() -> lost(dev));
                    }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) {
                    Log.w(TAG, "camera session configure failed");
                    main.post(() -> lost(dev));
                }
            }, bgHandler);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(TAG, "createCaptureSession failed: " + e.getClass().getSimpleName());
            main.post(() -> lost(dev));
        }
    }

    private void onFrame(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null || closed || matched) return;
            long now = System.currentTimeMillis();
            if (now - lastDecodeMs < MIN_DECODE_INTERVAL_MS) return;
            lastDecodeMs = now;

            int w = img.getWidth();
            int h = img.getHeight();
            Image.Plane yPlane = img.getPlanes()[0];
            byte[] luma = extractLuma(yPlane, w, h);
            String text = QrCodec.decodeLuma(luma, w, h);
            if (text != null && !closed && !matched) {
                main.post(() -> {
                    if (closed || matched) return;
                    String wrong = callback.onCode(text);
                    if (wrong != null) {
                        hint.setText(wrong);
                        return;
                    }
                    matched = true;
                    dismiss();
                });
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "frame decode error", e);
        } finally {
            if (img != null) img.close();
        }
    }

    private byte[] extractLuma(Image.Plane plane, int width, int height) {
        int needed = width * height;
        if (yScratch == null || yScratch.length != needed) yScratch = new byte[needed];
        ByteBuffer buf = plane.getBuffer();
        int rowStride = plane.getRowStride();
        int pixelStride = plane.getPixelStride();
        if (pixelStride == 1 && rowStride == width) {
            buf.get(yScratch, 0, needed);
            return yScratch;
        }
        int dst = 0;
        for (int row = 0; row < height; row++) {
            int rowStart = row * rowStride;
            if (pixelStride == 1) {
                buf.position(rowStart);
                buf.get(yScratch, dst, width);
                dst += width;
            } else {
                for (int col = 0; col < width; col++) {
                    yScratch[dst++] = buf.get(rowStart + col * pixelStride);
                }
            }
        }
        return yScratch;
    }

    private static String pickCamera(CameraManager mgr) {
        try {
            String fallback = null;
            for (String id : mgr.getCameraIdList()) {
                if (fallback == null) fallback = id;
                Integer facing = mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) return id;
            }
            return fallback;
        } catch (CameraAccessException e) {
            return null;
        }
    }

    private static Size chooseSize(Size[] sizes) {
        if (sizes == null || sizes.length == 0) return new Size(1280, 720);
        Size best = sizes[0];
        int bestDiff = Integer.MAX_VALUE;
        for (Size s : sizes) {
            int w = s.getWidth(), h = s.getHeight();
            if (w < 480 || h < 360 || w > 1600 || h > 1200) continue;
            int diff = Math.abs(w - 1280) + Math.abs(h - 960);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = s;
            }
        }
        return best;
    }

    private void startBgThread() {
        if (bgThread != null) return;
        bgThread = new HandlerThread("lf-qr-cam");
        bgThread.start();
        bgHandler = new Handler(bgThread.getLooper());
    }

    private void closeCamera() {
        if (current == this) current = null;
        if (pendingPermission == this) pendingPermission = null;
        synchronized (lock) {
            if (closed) return;
            closed = true;
            if (session != null) {
                try { session.close(); } catch (RuntimeException ignored) {}
                session = null;
            }
            if (camera != null) {
                try { camera.close(); } catch (RuntimeException ignored) {}
                camera = null;
            }
            if (reader != null) {
                // On the frames' own thread: a frame being read there still needs its memory.
                final ImageReader r = reader;
                reader = null;
                if (bgHandler == null || !bgHandler.post(r::close)) r.close();
            }
        }
        if (bgThread != null) {
            bgThread.quitSafely();
            bgThread = null;
            bgHandler = null;
        }
    }

    private int dp(int v) { return Math.round(v * activity.getResources().getDisplayMetrics().density); }
}
