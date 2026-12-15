package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Spark Chain, the game to play while the model downloads (assets/download-game.html, the iPhone app's file). The
 * page gets the download progress through lfDownload(fraction) in 0.1% steps and lfReady() once when the model is
 * installed; its "Start chatting" button posts "chat", which closes the game. Its only state is the best level, kept in
 * the page's own storage under a fixed origin that never resolves. It loads nothing from the network and cannot
 * navigate away from itself.
 */
final class DownloadGame {
    /** A fixed origin, so the page's localStorage (the best level) is the same every time the game opens. */
    private static final String ORIGIN = "https://spark-chain.invalid/";
    private static final int BG = 0xFF0B0A10;

    private final Activity activity;
    private final Dialog dialog;
    private final WebView web;
    private final Runnable onClosed;
    private boolean loaded, readySent, readyPending, closed;
    private int lastPermille = -1;
    private double pendingFraction = -1;

    private DownloadGame(Activity activity, Runnable onClosed) {
        this.activity = activity;
        this.onClosed = onClosed;
        dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setStatusBarColor(BG);
            w.setNavigationBarColor(BG);
        }

        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(BG);

        web = new WebView(activity);
        web.setBackgroundColor(BG);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);   // the best level
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setBlockNetworkLoads(true);
        ws.setMediaPlaybackRequiresUserGesture(false);   // the bell notes
        ws.setSupportMultipleWindows(false);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setWebViewClient(new WebViewClient() {
            /** Every navigation away from the game page (links, script redirects) is blocked. */
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }

            /** Nothing is fetched: any request that is not inline data gets an empty answer. */
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String scheme = request.getUrl().getScheme();
                if ("data".equals(scheme) || "blob".equals(scheme) || "about".equals(scheme)) return null;
                return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (loaded || closed) return;
                loaded = true;
                if (pendingFraction >= 0) push(pendingFraction);
                if (readyPending) ready();
            }
        });
        Handler main = new Handler(Looper.getMainLooper());
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void postMessage(String message) {
                if ("chat".equals(message)) main.post(DownloadGame.this::close);
            }
        }, "lfAndroid");
        root.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        TextView close = new TextView(activity);
        close.setText("✕");
        close.setTextSize(17);
        close.setTypeface(null, Typeface.BOLD);
        close.setTextColor(Color.WHITE);
        close.setGravity(Gravity.CENTER);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(0x1FFFFFFF);
        close.setBackground(ring);
        close.setContentDescription("Close the game");
        close.setOnClickListener(v -> close());
        int side = dp(40);
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(side, side, Gravity.BOTTOM | Gravity.END);
        closeLp.setMargins(0, 0, dp(18), dp(28));
        root.addView(close, closeLp);

        // The page sits between the status bar and the navigation bar, so its level line and the close button stay clear.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom, left, right;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                top = sys.top; bottom = sys.bottom; left = sys.left; right = sys.right;
            } else {
                top = insets.getSystemWindowInsetTop(); bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft(); right = insets.getSystemWindowInsetRight();
            }
            v.setPadding(left, top, right, bottom);
            return insets;
        });

        dialog.setContentView(root);
        dialog.setOnDismissListener(d -> finish());

        // The page places its sparks for the window size it starts with, so it loads once the view has its size
        // (loaded at once, all the sparks sat in a column at the left edge on the emulator).
        String html = readAsset(activity, "download-game.html");
        String page = html != null ? html : "<p style='color:white'>Game missing</p>";
        web.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l <= 0 || b - t <= 0) return;
                web.removeOnLayoutChangeListener(this);
                if (!closed) web.loadDataWithBaseURL(ORIGIN, page, "text/html", "utf-8", null);
            }
        });
    }

    /** Opens the game full screen; onClosed runs once when it closes (close button, back, "Start chatting"). */
    static DownloadGame open(Activity activity, Runnable onClosed) {
        DownloadGame g = new DownloadGame(activity, onClosed);
        g.dialog.show();
        return g;
    }

    /** The download's progress; the page hears of it only when it moved by at least 0.1%. */
    void progress(long done, long total) {
        if (closed || total <= 0) return;
        push(Math.max(0, Math.min(1, (double) done / total)));
    }

    private void push(double fraction) {
        if (!loaded) { pendingFraction = fraction; return; }
        int permille = (int) (fraction * 1000);
        if (permille == lastPermille || readySent) return;
        lastPermille = permille;
        web.evaluateJavascript(String.format(Locale.US, "window.lfDownload && lfDownload(%.4f)", fraction), null);
    }

    /** The model is installed: the page offers "Start chatting". Sent once. */
    void ready() {
        if (closed) return;
        if (!loaded) { readyPending = true; return; }
        if (readySent) return;
        readySent = true;
        web.evaluateJavascript("window.lfReady && lfReady()", null);
    }

    void close() {
        if (dialog.isShowing()) dialog.dismiss(); else finish();
    }

    private void finish() {
        if (closed) return;
        closed = true;
        web.removeJavascriptInterface("lfAndroid");
        web.stopLoading();
        web.destroy();
        if (onClosed != null) onClosed.run();
    }

    private int dp(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }

    private static String readAsset(Activity a, String name) {
        try (InputStream in = a.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            android.util.Log.w("TensorFold", "download game not read: " + e);
            return null;
        }
    }
}
