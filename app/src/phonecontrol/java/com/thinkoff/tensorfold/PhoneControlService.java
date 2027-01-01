package com.thinkoff.tensorfold;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The accessibility service of the control edition. It does nothing on its own: PhoneControl calls it from the
 * chat's action thread to read the window (readScreen) and to carry out one checked PhonePlan (perform). Its own
 * overlay (an accessibility overlay, no extra permission) shows the current step with a Stop button, the confirm
 * card, and the answer at the end. It never reads or acts on LocalFrontier's own windows.
 */
public final class PhoneControlService extends AccessibilityService {
    static volatile PhoneControlService live;
    static volatile Runnable onSetupConnected;
    final PeerConsentGate peerConsentGate = new PeerConsentGate();

    private static final int MAX_NODES = 600, MAX_DEPTH = 40;
    private static final long CONFIRM_TIMEOUT_MS = 120_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    ControlVoice voice;
    private View statusView, cardView;
    private TextView statusText;
    private volatile CountDownLatch confirmLatch;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        voice = new ControlVoice(this);
        live = this;
        StoryCopy.resume(this);
        PhoneControl.androidSwitchOn(this);
        voice.resume();
        Runnable cb = onSetupConnected;
        if (cb != null) main.post(cb);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    @Override
    public boolean onUnbind(Intent intent) {
        gone();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        gone();
        super.onDestroy();
    }

    private void gone() {
        // Unbound for an update or a restart is not switched off: only the list of Android's switches tells.
        String on = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null || !on.contains(getPackageName() + "/")) PhoneControl.androidSwitchOff(this);
        Runnable peerStop = PhoneControl.peerCaptureStop;
        if (peerStop != null) peerStop.run();
        if (live == this) live = null;
        if (voice != null) voice.close();
        refuseConfirm();
        main.post(() -> {
            removeView(statusView);
            removeView(cardView);
            statusView = cardView = null;
        });
    }

    // ── Reading ──────────────────────────────────────────────────────────

    /** The app's name for a package, or the package. */
    String appName(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return String.valueOf(pm.getApplicationLabel(ai));
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private AccessibilityNodeInfo activeRoot() {
        for (int i = 0; i < 5; i++) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            // Our own Stop, card or microphone button was touched last: the app under it is what counts.
            if (r != null && r.getPackageName() != null && getPackageName().contentEquals(r.getPackageName())) {
                AccessibilityNodeInfo under = appWindow();
                if (under != null) r = under;
            }
            if (r != null) return r;
            sleep(150);
        }
        return null;
    }

    /** The root of the app window in front, whatever overlay lies on it. */
    private AccessibilityNodeInfo appWindow() {
        AccessibilityNodeInfo first = null;
        for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
            if (w.getType() != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo r = w.getRoot();
            if (r == null) continue;
            if (w.isFocused()) return r;
            if (first == null) first = r;
        }
        return first;
    }

    /** Every control of the app in front, for a direct command; null in the chat itself or with no window. */
    /** The whole screen of the app in front, uncut (the dump for the model keeps only its first lines). */
    ScreenNode readTree() {
        if (peerConsentGate.held()) return null;
        AccessibilityNodeInfo root = activeRoot();
        if (root == null || root.getPackageName() == null || getPackageName().contentEquals(root.getPackageName())) return null;
        ScreenNode tree = copy(root, 0, new int[]{0});
        tree.pkg = root.getPackageName().toString();
        return tree;
    }

    /** A tap on a node read with readTree; a real touch for the apps that need one. */
    String touch(ScreenNode n) {
        return click(n == null ? null : (AccessibilityNodeInfo) n.ref, false);
    }

    ScreenDump readAll() {
        if (peerConsentGate.held()) return null;
        AccessibilityNodeInfo root = activeRoot();
        String pkg = root == null || root.getPackageName() == null ? "" : root.getPackageName().toString();
        if (root == null || pkg.equals(getPackageName())) return null;
        return ScreenDump.all(copy(root, 0, new int[]{0}), appName(pkg), pkg);
    }

    /**
     * Android keeps a copy of the nodes it has handed out. An app that is still loading can fill its list without that
     * copy hearing of it: Settings showed nine rows and read as three (emulator, 24 Dec 2026). The next read is new.
     */
    void forgetScreen() {
        if (android.os.Build.VERSION.SDK_INT >= 33) clearCache();
    }

    /** The whole screen's width and height as it is held now, bars included, like the nodes' bounds. */
    int[] screenSize() {
        DisplayMetrics dm = new DisplayMetrics();
        getSystemService(android.hardware.display.DisplayManager.class).getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealMetrics(dm);
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    /** The package of the app in front, or "". */
    String front() {
        AccessibilityNodeInfo r = activeRoot();
        return r == null || r.getPackageName() == null ? "" : r.getPackageName().toString();
    }

    /** The active window as the model reads it; LocalFrontier's own chat is never dumped. */
    ScreenDump readScreen() {
        if (peerConsentGate.held()) return ScreenDump.render(null, "Local approval in progress", "");
        AccessibilityNodeInfo root = activeRoot();
        if (root == null) return ScreenDump.render(null, "", "unknown (no window to read)");
        String pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
        if (pkg.equals(getPackageName())) {
            return ScreenDump.render(null, "LocalFrontier", pkg + "; this chat is in front. Use open_app to open the app you need");
        }
        int[] count = {0};
        ScreenNode tree = copy(root, 0, count);
        return ScreenDump.render(tree, appName(pkg), pkg);
    }

    private static ScreenNode copy(AccessibilityNodeInfo n, int depth, int[] count) {
        ScreenNode s = new ScreenNode();
        count[0]++;
        s.ref = n;
        s.cls = n.getClassName() == null ? "" : n.getClassName().toString();
        s.text = n.getText() == null ? "" : n.getText().toString();
        s.desc = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
        s.hint = n.getHintText() == null ? "" : n.getHintText().toString();
        String id = n.getViewIdResourceName();
        s.viewId = id == null ? "" : id.substring(id.indexOf('/') + 1);
        s.pkg = n.getPackageName() == null ? "" : n.getPackageName().toString();
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        s.bounds(r.left, r.top, r.right, r.bottom);
        s.visible = n.isVisibleToUser() && r.width() > 0 && r.height() > 0;
        s.enabled = n.isEnabled();
        s.clickable = n.isClickable();
        s.longClickable = n.isLongClickable();
        s.editable = n.isEditable();
        s.scrollable = n.isScrollable();
        s.checkable = n.isCheckable();
        s.checked = n.isChecked();
        s.password = n.isPassword();
        s.focused = n.isFocused();
        if (!s.visible || depth >= MAX_DEPTH) return s;
        for (int i = 0; i < n.getChildCount() && count[0] < MAX_NODES; i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) s.add(copy(c, depth + 1, count));
        }
        return s;
    }

    // ── Acting ───────────────────────────────────────────────────────────

    /** Carries out a plan that passed its checks (and its confirm card). Null when done, else what went wrong. */
    String perform(PhonePlan p) {
        if (!peerConsentGate.beginAction()) return "Phone control is paused for a local screenshot approval.";
        try {
        switch (p.action) {
            case "read_screen":
                return null;
            case "wait":
                // In slices, so that Stop ends a wait at once.
                for (long t = 0; t < p.ms && !PhoneControl.loop.stopped(); t += 100) sleep(Math.min(100, p.ms - t));
                return null;
            case "back":
                return performGlobalAction(GLOBAL_ACTION_BACK) ? null : "Android refused Back";
            case "home":
                return performGlobalAction(GLOBAL_ACTION_HOME) ? null : "Android refused Home";
            case "open_app":
                return openApp(p.value);
            case "scroll":
                return p.screen ? scrollScreen(p.value) : scrollNode(live(p), p.value);
            case "tap":
                return changed(p) ? CHANGED : click(live(p), false);
            case "long_press":
                return changed(p) ? CHANGED : click(live(p), true);
            case "type":
                return type(live(p), p.value);
            case "draw":
                return draw(p.value);
            default:
                return "unknown action " + p.action;
        }

        } finally { peerConsentGate.endAction(); }
    }

    /** In-memory RGB screenshot frame for UI-TARS visual fallback; never written to disk or gallery. */
    static final class RgbFrame {
        final byte[] rgb;
        final int imgW;
        final int imgH;
        final int screenW;
        final int screenH;

        RgbFrame(byte[] rgb, int imgW, int imgH, int screenW, int screenH) {
            this.rgb = rgb;
            this.imgW = imgW;
            this.imgH = imgH;
            this.screenW = screenW;
            this.screenH = screenH;
        }

        void wipe() {
            if (rgb != null) java.util.Arrays.fill(rgb, (byte) 0);
        }
    }

    /**
     * Captures the current display strictly in memory (API 30+), scales to <= 540 px wide RGB bytes,
     * and releases HardwareBuffer + Bitmap immediately. Never touches disk or gallery.
     */
    RgbFrame captureScreenshotInMemory() {
        if (android.os.Build.VERSION.SDK_INT < 30) return null;
        if (!peerConsentGate.beginAction()) return null;
        try {
            CountDownLatch latch = new CountDownLatch(1);
            final RgbFrame[] box = new RgbFrame[1];
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override
                public void onSuccess(ScreenshotResult res) {
                    android.hardware.HardwareBuffer hb = null;
                    android.graphics.Bitmap hw = null;
                    android.graphics.Bitmap sw = null;
                    android.graphics.Bitmap scaled = null;
                    try {
                        hb = res.getHardwareBuffer();
                        hw = android.graphics.Bitmap.wrapHardwareBuffer(hb, res.getColorSpace());
                        if (hw == null) return;
                        int screenW = hw.getWidth();
                        int screenH = hw.getHeight();
                        sw = hw.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
                        if (sw == null) return;
                        int targetW = Math.min(screenW, 540);
                        int targetH = Math.max(1, Math.round(screenH * (targetW / (float) screenW)));
                        android.graphics.Bitmap src = sw;
                        if (targetW != screenW || targetH != screenH) {
                            scaled = android.graphics.Bitmap.createScaledBitmap(sw, targetW, targetH, true);
                            src = scaled;
                        }
                        int w = src.getWidth(), h = src.getHeight();
                        int[] px = new int[w * h];
                        src.getPixels(px, 0, w, 0, 0, w, h);
                        byte[] rgb = new byte[w * h * 3];
                        int j = 0;
                        for (int p : px) {
                            rgb[j++] = (byte) ((p >> 16) & 0xFF);
                            rgb[j++] = (byte) ((p >> 8) & 0xFF);
                            rgb[j++] = (byte) (p & 0xFF);
                        }
                        java.util.Arrays.fill(px, 0);
                        box[0] = new RgbFrame(rgb, w, h, screenW, screenH);
                    } catch (RuntimeException ignored) {
                    } finally {
                        if (scaled != null && scaled != sw) scaled.recycle();
                        if (sw != null) sw.recycle();
                        if (hw != null) hw.recycle();
                        if (hb != null) hb.close();
                        latch.countDown();
                    }
                }

                @Override
                public void onFailure(int errorCode) {
                    latch.countDown();
                }
            });
            try {
                latch.await(3000, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return box[0];
        } finally {
            peerConsentGate.endAction();
        }
    }

    /** Taps exact screen pixel coordinates (used by UI-TARS visual fallback). */
    String tapAt(int x, int y) {
        if (!peerConsentGate.beginAction()) return "Phone control is paused for a local screenshot approval.";
        try {
            return gesture(x, y, x, y, 70) ? null : "Android refused the visual tap gesture";
        } finally {
            peerConsentGate.endAction();
        }
    }

    /**
     * The plan's node pressed with a touch on its centre, not an accessibility click: a camera's shutter took the click
     * as done and saved no photo (a tester, Fold8, 19 Dec 2026).
     */
    String touch(PhonePlan p) {
        if (!peerConsentGate.beginAction()) return "Phone control is paused for a local screenshot approval.";
        try {
            AccessibilityNodeInfo n = live(p);
            if (n == null) return "it is no longer on screen; read the screen again";
            if (changed(p)) return CHANGED;
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.isEmpty()) return "it has no place on the screen";
            return gesture(r.exactCenterX(), r.exactCenterY(), r.exactCenterX(), r.exactCenterY(), 70) ? null : "the tap did not go through";
        } finally {
            peerConsentGate.endAction();
        }
    }

    private static final String CHANGED = "it changed after it was read, so nothing was tapped; read the screen again";

    /** The button the plan will press, read again now and compared with what was checked (SensitiveAction.changed). */
    private static boolean changed(PhonePlan p) {
        if (p.node == null) return false;   // live() answers for that
        ScreenNode was = SensitiveAction.pressed(p.node, p.action);
        if (!(was.ref instanceof AccessibilityNodeInfo)) return false;
        AccessibilityNodeInfo n = (AccessibilityNodeInfo) was.ref;
        return !n.refresh() || SensitiveAction.changed(was, copy(n, 0, new int[]{0}), p.kind == PhonePlan.Kind.CONFIRM);
    }

    /** The plan's node, if it is still on screen. */
    private static AccessibilityNodeInfo live(PhonePlan p) {
        if (p.node == null || !(p.node.ref instanceof AccessibilityNodeInfo)) return null;
        AccessibilityNodeInfo n = (AccessibilityNodeInfo) p.node.ref;
        return n.refresh() ? n : null;
    }

    private static final java.util.Set<String> TOUCH_ONLY = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.instagram.android"));

    private String click(AccessibilityNodeInfo n, boolean longPress) {
        if (n == null) return "it is no longer on screen; read the screen again";
        int action = longPress ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK;
        // Apps that take an accessibility click as done and do nothing get a real touch on the node's centre:
        // Instagram's story camera (Create, the tools) answered "done" and stayed put (a tester's demo, 19 Dec 2026).
        boolean touchOnly = n.getPackageName() != null && TOUCH_ONLY.contains(n.getPackageName().toString());
        if (!touchOnly) for (AccessibilityNodeInfo t = n; t != null; t = t.getParent()) {
            if (!(longPress ? t.isLongClickable() : t.isClickable())) continue;
            if (t.performAction(action)) return null;
            break;   // only the button the check looked at (SensitiveAction.pressed), never one further out
        }
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return gesture(r.exactCenterX(), r.exactCenterY(), r.exactCenterX(), r.exactCenterY(), longPress ? 800 : 60)
                ? null : "the tap did not go through";
    }

    private String type(AccessibilityNodeInfo n, String text) {
        if (n == null) return "the field is no longer on screen; read the screen again";
        // Checked again on the live node: a field can turn into a password field between reading and typing.
        if (n.isPassword()) return "that is a password field, and phone control never types into password fields";
        if (!n.isEditable()) return "that is not a text field";
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        for (int i = 0; i < 4; i++) {
            if (n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) return null;
            sleep(250);   // a search page that is still opening
            if (!n.refresh()) return "the field is no longer on screen; read the screen again";
            if (n.isPassword()) return "that is a password field, and phone control never types into password fields";
        }
        return "the field did not take the text";
    }

    private static int scrollAction(String dir) {
        switch (dir) {
            case "up": return android.R.id.accessibilityActionScrollUp;
            case "left": return android.R.id.accessibilityActionScrollLeft;
            case "right": return android.R.id.accessibilityActionScrollRight;
            default: return android.R.id.accessibilityActionScrollDown;
        }
    }

    private String scrollNode(AccessibilityNodeInfo n, String dir) {
        if (n == null) return "it is no longer on screen; read the screen again";
        for (AccessibilityNodeInfo t = n; t != null; t = t.getParent()) {
            if (!t.isScrollable()) continue;
            if (t.performAction(scrollAction(dir))) return null;
            boolean forward = dir.equals("down") || dir.equals("right");
            if (t.performAction(forward ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return null;
            return "it cannot scroll " + dir + " any further";
        }
        return "that cannot scroll";
    }

    /** One page up or down for "scroll to the top" and "to the bottom". False when it would not move. */
    boolean scrollOnce(String dir) {
        return scrollScreen(dir) == null;
    }

    /** One page further down, for a direct command that names something not on the screen yet. False at the end. */
    boolean further() {
        return scrollScreen("down") == null;
    }

    /**
     * Scrolls whatever moves. A list can sit in an outer view that takes the scroll and moves nothing (Android's
     * Settings), so each is tried until the screen has changed, and then a swipe.
     */
    private String scrollScreen(String dir) {
        String before = words();
        List<AccessibilityNodeInfo> lists = new java.util.ArrayList<>();
        scrollables(activeRoot(), 0, lists);
        // The largest first, and of two as large the inner one: the outer one may only fold its title away.
        java.util.Collections.reverse(lists);
        lists.sort((x, y) -> Long.compare(area(y), area(x)));
        int[] tops = new int[lists.size()];
        for (int i = 0; i < tops.length; i++) tops[i] = top(lists.get(i));
        for (AccessibilityNodeInfo n : lists) {
            if (scrollNode(n, dir) != null || !moved(before)) continue;
            // A list that is now higher up: the scroll went into folding the page's title. Once more, for the list.
            sleep(250);
            for (int i = 0; i < tops.length; i++) {
                AccessibilityNodeInfo m = lists.get(i);
                if (m.refresh() && top(m) != tops[i]) {
                    scrollNode(m, dir);
                    break;
                }
            }
            return null;
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float cx = dm.widthPixels / 2f, cy = dm.heightPixels / 2f, dy = dm.heightPixels * 0.25f, dx = dm.widthPixels * 0.3f;
        boolean ok;
        switch (dir) {
            case "up": ok = gesture(cx, cy - dy, cx, cy + dy, 300); break;
            case "left": ok = gesture(cx - dx, cy, cx + dx, cy, 300); break;
            case "right": ok = gesture(cx + dx, cy, cx - dx, cy, 300); break;
            default: ok = gesture(cx, cy + dy, cx, cy - dy, 300); break;
        }
        if (!ok) return "the swipe did not go through";
        return before == null || moved(before) ? null : "it does not scroll " + dir + " any further";
    }

    private static int top(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return r.top;
    }

    private static long area(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return (long) r.width() * r.height();
    }

    private String words() {
        ScreenDump d = readAll();
        return d == null ? null : d.text;
    }

    /** The words or their places are no longer those of {@code before}; waits up to 0.6 s for it. */
    private boolean moved(String before) {
        if (before == null) return true;
        for (int i = 0; i < 6; i++) {
            sleep(100);
            String now = words();
            if (now != null && !now.equals(before)) return true;
        }
        return false;
    }

    private static void scrollables(AccessibilityNodeInfo n, int depth, List<AccessibilityNodeInfo> out) {
        if (n == null || depth > MAX_DEPTH || out.size() == 4) return;
        if (n.isScrollable() && n.isVisibleToUser()) out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) scrollables(n.getChild(i), depth + 1, out);
    }

    /** The draw step: each stroke one finger stroke, one after the other; Stop ends it between strokes. */
    String drawStrokes(String strokes) {
        return draw(strokes);
    }

    private String draw(String strokes) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        java.util.List<int[]> rows = FingerDraw.strokes(strokes);
        int done = 0;
        for (int[] r : rows) {
            if (PhoneControl.loop.stopped()) return "stopped after " + done + " strokes";
            float[] p = FingerDraw.points(r, dm.widthPixels, dm.heightPixels);
            Path path = new Path();
            path.moveTo(p[0], p[1]);
            for (int i = 2; i + 1 < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
            long ms = FingerDraw.durationMs(p);
            GestureDescription g = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0, ms)).build();
            if (!runGesture(g, ms)) return "Android stopped stroke " + (done + 1) + " of " + rows.size();
            done++;
            sleep(120);
        }
        android.util.Log.i("LF-CTL", "draw: " + done + " strokes");
        return null;
    }

    /** Real scroll gesture used by RemoteSetupActivity to verify Accessibility gestures live. */
    boolean performScrollGestureForSetup(float x, float startY, float endY) {
        return gesture(x, startY, x, endY, 320);
    }

    /** Real GLOBAL_ACTION_HOME followed by auto-return to RemoteSetupActivity so the user sees Home worked. */
    boolean goHomeAndReturnForSetup(android.content.ComponentName returnTo) {
        boolean ok = performGlobalAction(GLOBAL_ACTION_HOME);
        if (ok && returnTo != null) {
            main.postDelayed(() -> {
                try {
                    startActivity(new Intent().setComponent(returnTo)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                } catch (RuntimeException ignored) {
                }
            }, 1200);
        }
        return ok;
    }

    private boolean gesture(float x1, float y1, float x2, float y2, long ms) {
        Path path = new Path();
        path.moveTo(x1, y1);
        if (x1 != x2 || y1 != y2) path.lineTo(x2, y2);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, ms)).build();
        return runGesture(g, ms);
    }

    /** One touch at a time: two sent at the same moment crashed inside Android's own shared touch list (Fold, 28 Dec 2026). */
    private synchronized boolean runGesture(GestureDescription g, long ms) {
        CountDownLatch done = new CountDownLatch(1);
        AtomicBoolean ok = new AtomicBoolean(false);
        boolean sent = dispatchGesture(g, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription d) {
                ok.set(true);
                done.countDown();
            }

            @Override
            public void onCancelled(GestureDescription d) {
                done.countDown();
            }
        }, main);
        if (!sent) return false;
        try {
            done.await(ms + 2000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return ok.get();
    }

    /** "open LocalFrontier", "open local frontier", "open Chuteless": this app's own chat. */
    static boolean ownApp(String n) {
        String q = squash(n);
        return q.equals("localfrontier") || q.equals("chuteless") || q.equals("tensorfold");
    }

    /** "What's App" → "whatsapp". */
    static String squash(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** True when {@code name} is plainly an app here or a settings page: a direct command may open it without the model. */
    boolean knowsApp(String name) {
        String n = name.toLowerCase(Locale.ROOT).trim();
        if (n.matches("(settings|(battery|wi-?fi|bluetooth)( settings)?)")) return true;
        if (ownApp(n)) return true;
        PackageManager pm = getPackageManager();
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            String label = String.valueOf(r.loadLabel(pm)).toLowerCase(Locale.ROOT).trim();
            // "what's app" and "whats app" as speech writes WhatsApp: compared without spaces and apostrophes.
            boolean same = label.equals(n) || label.startsWith(n + " ") || (squash(n).length() >= 4 && squash(label).equals(squash(n)));
            if (same && !getPackageName().equals(r.activityInfo.packageName)) return true;
        }
        return kind(n) != null;
    }

    /** "email", "calendar", "camera": the app Android itself would open for that, or null. */
    private Intent kind(String n) {
        String category = null;
        if (n.matches("e-?mails?|mail")) category = Intent.CATEGORY_APP_EMAIL;
        else if (n.equals("calendar")) category = Intent.CATEGORY_APP_CALENDAR;
        else if (n.matches("photos|pictures|gallery")) category = Intent.CATEGORY_APP_GALLERY;
        else if (n.matches("(web )?browser")) category = Intent.CATEGORY_APP_BROWSER;
        else if (n.matches("messages|texts")) category = Intent.CATEGORY_APP_MESSAGING;
        else if (n.equals("contacts")) category = Intent.CATEGORY_APP_CONTACTS;
        else if (n.equals("music")) category = Intent.CATEGORY_APP_MUSIC;
        else if (n.equals("calculator")) category = Intent.CATEGORY_APP_CALCULATOR;
        else if (n.matches("maps?")) category = Intent.CATEGORY_APP_MAPS;
        Intent i = n.equals("camera") ? new Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                : n.equals("clock") ? new Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)
                : category == null ? null : Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category);
        return i != null && i.resolveActivity(getPackageManager()) != null ? i : null;
    }

    /** One of QuickAction's everyday steps. Null when done, else what went wrong. */
    String quick(String what) {
        if (!peerConsentGate.beginAction()) return "Phone control is paused for a local screenshot approval.";
        try {
        String[] p = what.split(":", 2);
        try {
            switch (p[0]) {
                case "timer":
                    if (p[1].equals("stop")) {
                        // Dismisses the timers that are ringing; with none ringing the clock app does nothing.
                        startActivity(new Intent(android.provider.AlarmClock.ACTION_DISMISS_TIMER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return null;
                    }
                    if (p[1].equals("show")) {
                        startActivity(new Intent(android.provider.AlarmClock.ACTION_SHOW_TIMERS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return null;
                    }
                    startActivity(new Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
                            .putExtra(android.provider.AlarmClock.EXTRA_LENGTH, Integer.parseInt(p[1]))
                            .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return null;
                case "alarm":
                    if (p[1].equals("show")) {
                        startActivity(new Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return null;
                    }
                    if (p[1].equals("stop")) {
                        startActivity(new Intent(android.provider.AlarmClock.ACTION_DISMISS_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return null;
                    }
                    if (p[1].equals("snooze")) {
                        startActivity(new Intent(android.provider.AlarmClock.ACTION_SNOOZE_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return null;
                    }
                    startActivity(new Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
                            .putExtra(android.provider.AlarmClock.EXTRA_HOUR, Integer.parseInt(p[1].substring(0, 2)))
                            .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, Integer.parseInt(p[1].substring(3)))
                            .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return null;
                case "torch": {
                    android.hardware.camera2.CameraManager cm = getSystemService(android.hardware.camera2.CameraManager.class);
                    for (String id : cm.getCameraIdList()) {
                        if (Boolean.TRUE.equals(cm.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE))) {
                            cm.setTorchMode(id, p[1].equals("on"));
                            return null;
                        }
                    }
                    return "This phone has no flashlight";
                }
                case "volume": {
                    android.media.AudioManager am = getSystemService(android.media.AudioManager.class);
                    if (p[1].matches("\\d+")) {
                        int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                        am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(max * Integer.parseInt(p[1]) / 100f),
                                android.media.AudioManager.FLAG_SHOW_UI);
                        return null;
                    }
                    int how = p[1].equals("up") ? android.media.AudioManager.ADJUST_RAISE : p[1].equals("down") ? android.media.AudioManager.ADJUST_LOWER
                            : p[1].equals("mute") ? android.media.AudioManager.ADJUST_MUTE : android.media.AudioManager.ADJUST_UNMUTE;
                    am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, how, android.media.AudioManager.FLAG_SHOW_UI);
                    return null;
                }
                case "media": {
                    // The media key, as a headset button sends it: the app that last played takes it.
                    android.media.AudioManager am = getSystemService(android.media.AudioManager.class);
                    int code = p[1].equals("pause") ? android.view.KeyEvent.KEYCODE_MEDIA_PAUSE : p[1].equals("play") ? android.view.KeyEvent.KEYCODE_MEDIA_PLAY
                            : p[1].equals("next") ? android.view.KeyEvent.KEYCODE_MEDIA_NEXT : android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS;
                    am.dispatchMediaKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code));
                    am.dispatchMediaKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code));
                    if (p[1].equals("play") || p[1].equals("pause")) {
                        // Said only when true: "Playing" with nothing playing was a lie.
                        sleep(1200);   // a player that starts cold, or fades out
                        boolean on = am.isMusicActive();
                        if (p[1].equals("play") && !on) return "Nothing started playing. Open the app with the music and say \"play\"";
                        if (p[1].equals("pause") && on) return "Something is still playing; the app did not take the pause";
                    }
                    return null;
                }
                case "lock":
                    return performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ? null : "Android refused to lock the screen";
                case "video":
                    // The camera in video mode; recording starts only when the user taps it or says so.
                    startActivity(new Intent(android.provider.MediaStore.INTENT_ACTION_VIDEO_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return null;
                case "brightness":
                    return brightness(p[1]);
                case "show":
                    if (p[1].equals("last app")) {
                        // Recents pressed twice switches to the app before this one.
                        if (!performGlobalAction(GLOBAL_ACTION_RECENTS)) return "Android refused that";
                        sleep(450);
                        return performGlobalAction(GLOBAL_ACTION_RECENTS) ? null : "Android refused that";
                    }
                    if (p[1].equals("nothing"))
                        return performGlobalAction(android.os.Build.VERSION.SDK_INT >= 31 ? GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE : GLOBAL_ACTION_BACK) ? null : "Android refused that";
                    return performGlobalAction(p[1].equals("notifications") ? GLOBAL_ACTION_NOTIFICATIONS
                            : p[1].equals("recents") ? GLOBAL_ACTION_RECENTS : GLOBAL_ACTION_QUICK_SETTINGS) ? null : "Android refused that";
                case "edit":
                    return editAction(p[1]);
                case "browser":
                    return browserAction(p[1]);
                default:
                    return performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) ? null : "Android refused the screenshot";
            }
        } catch (ActivityNotFoundException e) {
            return "No clock app on this phone took that";
        } catch (android.hardware.camera2.CameraAccessException | RuntimeException e) {
            return p[0].equals("torch") ? "The flashlight is in use by the camera" : "Android refused that";
        }

        } finally { peerConsentGate.endAction(); }
    }

    /**
     * Brightness by the slider in Quick Settings: no permission to write settings is needed, only this service. Opens the
     * panel, sets the slider by its range (a fifth up or down, or the end), closes the panel. Null when done.
     */
    private String brightness(String how) {
        if (!performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)) return "Android would not open Quick Settings";
        AccessibilityNodeInfo bar = null;
        for (int i = 0; i < 12 && bar == null; i++) {
            sleep(150);
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                bar = brightnessBar(w.getRoot(), 0);
                if (bar != null) break;
            }
        }
        try {
            if (bar == null) return "I can't find the brightness slider in Quick Settings";
            AccessibilityNodeInfo.RangeInfo r = bar.getRangeInfo();
            float lo = r.getMin(), hi = r.getMax(), now = r.getCurrent(), step = (hi - lo) / 5f;
            float to = how.equals("max") ? hi : how.equals("min") ? lo
                    : how.matches("\\d+") ? lo + (hi - lo) * (Math.max(0, Math.min(100, Integer.parseInt(how))) / 100f)
                    : how.equals("up") ? Math.min(hi, now + step) : Math.max(lo, now - step);
            Bundle b = new Bundle();
            b.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, to);
            boolean ok = bar.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), b);
            if (!ok) {
                // A slider that takes no value: scroll it, a step at a time.
                int act = to >= now ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
                for (int i = 0; i < (how.matches("max|min") ? 20 : 3); i++) ok |= bar.performAction(act);
            }
            android.util.Log.i("LF-CTL", "brightness " + how + ": " + Math.round(100 * (now - lo) / Math.max(1f, hi - lo)) + "% -> "
                    + Math.round(100 * (to - lo) / Math.max(1f, hi - lo)) + "%, " + (ok ? "set" : "refused"));
            return ok ? null : "the brightness slider did not move";
        } finally {
            sleep(400);
            performGlobalAction(GLOBAL_ACTION_BACK);   // the panel closes again
        }
    }

    /** A slider with a range whose label or resource name says brightness. */
    private static AccessibilityNodeInfo brightnessBar(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 30) return null;
        if (n.getRangeInfo() != null && n.isVisibleToUser()) {
            CharSequence label = n.getContentDescription() != null ? n.getContentDescription() : n.getText();
            String l = label == null ? "" : label.toString().toLowerCase(Locale.ROOT);
            String id = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName().toLowerCase(Locale.ROOT);
            if (l.contains("bright") || l.contains("helligkeit") || l.contains("kirkkaus") || id.contains("bright")) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = brightnessBar(n.getChild(i), depth + 1);
            if (f != null) return f;
        }
        return null;
    }

    /** Battery, next alarm, time or date, read from Android: the line the chat shows. No screen, no model. */
    String answer(String what) {
        if (what.equals("battery")) {
            android.os.BatteryManager bm = getSystemService(android.os.BatteryManager.class);
            int pct = bm == null ? -1 : bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
            if (pct < 0 || pct > 100) return "I can't read the battery on this phone";
            return "Battery " + pct + "%" + (bm.isCharging() ? ", charging" : "");
        }
        if (what.equals("timeout")) {
            int ms = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, -1);
            if (ms <= 0) return "I can't read the screen timeout on this phone";
            int sec = ms / 1000;
            return "Screen timeout: " + (sec < 60 ? sec + " seconds" : sec % 60 == 0 && sec < 3600 ? (sec / 60) + (sec == 60 ? " minute" : " minutes")
                    : sec % 3600 == 0 ? (sec / 3600) + (sec == 3600 ? " hour" : " hours") : sec + " seconds");
        }
        if (what.equals("time")) {
            return "It is " + android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date());
        }
        if (what.equals("date")) {
            return "Today is " + new java.text.SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(new java.util.Date());
        }
        android.app.AlarmManager am = getSystemService(android.app.AlarmManager.class);
        android.app.AlarmManager.AlarmClockInfo next = am == null ? null : am.getNextAlarmClock();
        if (next == null) return "No alarm is set";
        java.util.Date at = new java.util.Date(next.getTriggerTime());
        String time = android.text.format.DateFormat.getTimeFormat(this).format(at);
        long days = (next.getTriggerTime() - System.currentTimeMillis()) / 86_400_000L;
        String day = new java.text.SimpleDateFormat("EEEE", Locale.getDefault()).format(at);
        java.util.Calendar c = java.util.Calendar.getInstance(), t = java.util.Calendar.getInstance();
        t.setTime(at);
        boolean today = c.get(java.util.Calendar.DAY_OF_YEAR) == t.get(java.util.Calendar.DAY_OF_YEAR) && c.get(java.util.Calendar.YEAR) == t.get(java.util.Calendar.YEAR);
        c.add(java.util.Calendar.DAY_OF_YEAR, 1);
        boolean tomorrow = c.get(java.util.Calendar.DAY_OF_YEAR) == t.get(java.util.Calendar.DAY_OF_YEAR) && c.get(java.util.Calendar.YEAR) == t.get(java.util.Calendar.YEAR);
        return "Next alarm: " + (today ? "today" : tomorrow ? "tomorrow" : days < 7 ? day : java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(at)) + " " + time;
    }

    /** Select all, copy, paste, or on-screen undo via Accessibility (never on password fields). */
    private String editAction(String how) {
        AccessibilityNodeInfo root = activeRoot();
        if (root == null) return "No app window to edit";
        if ("undo".equals(how)) {
            ScreenDump d = readAll();
            List<Integer> hits = DirectCommand.find(d, "Undo");
            if (hits.size() == 1) {
                ScreenNode n = d.node(hits.get(0));
                if (n != null && n.ref instanceof AccessibilityNodeInfo) {
                    return click((AccessibilityNodeInfo) n.ref, false);
                }
            }
            return "No Undo button on this screen (Android Accessibility has no system Undo key)";
        }
        AccessibilityNodeInfo target = findEditableNode(root);
        if (target == null) return "No active text field on this screen";
        if (target.isPassword()) return "Refused: password field";
        if ("select_all".equals(how)) {
            CharSequence txt = target.getText();
            int len = txt == null ? 0 : txt.length();
            Bundle args = new Bundle();
            args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0);
            args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len);
            return target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args) ? null : "Could not select text";
        }
        if ("deselect".equals(how)) {
            CharSequence txt = target.getText();
            int len = txt == null ? 0 : txt.length();
            Bundle args = new Bundle();
            args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, len);
            args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len);
            return target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args) ? null : "Could not clear selection";
        }
        if ("copy".equals(how)) {
            return target.performAction(AccessibilityNodeInfo.ACTION_COPY) ? null : "Could not copy";
        }
        if ("cut".equals(how)) {
            return target.performAction(AccessibilityNodeInfo.ACTION_CUT) ? null : "Could not cut";
        }
        if ("paste".equals(how)) {
            return target.performAction(AccessibilityNodeInfo.ACTION_PASTE) ? null : "Could not paste";
        }
        if ("clear".equals(how)) {
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "");
            return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) ? null : "Could not clear text";
        }
        if ("delete_word".equals(how)) {
            String cur = target.getText() == null ? "" : target.getText().toString();
            String next = cur.replaceFirst("\\s*\\S+\\s*$", "");
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next);
            return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) ? null : "Could not delete word";
        }
        return "Unknown edit action";
    }

    private static AccessibilityNodeInfo findEditableNode(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused != null && focused.isEditable() && focused.isEnabled()) return focused;
        List<AccessibilityNodeInfo> all = new java.util.ArrayList<>();
        collectEditable(root, 0, all);
        return all.size() == 1 ? all.get(0) : null;
    }

    private static void collectEditable(AccessibilityNodeInfo n, int depth, List<AccessibilityNodeInfo> out) {
        if (n == null || depth > 25 || out.size() > 2) return;
        if (n.isVisibleToUser() && n.isEditable() && n.isEnabled()) out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) collectEditable(n.getChild(i), depth + 1, out);
    }

    /** Browser reload and tab switching (Chrome toolbar swipe) via Accessibility. */
    private String browserAction(String how) {
        ScreenDump d = readAll();
        if ("reload".equals(how)) {
            if (d != null) {
                for (String label : new String[]{"Refresh", "Reload"}) {
                    List<Integer> hits = DirectCommand.find(d, label);
                    if (hits.size() == 1) {
                        ScreenNode n = d.node(hits.get(0));
                        if (n != null && n.ref instanceof AccessibilityNodeInfo) {
                            return click((AccessibilityNodeInfo) n.ref, false);
                        }
                    }
                }
            }
            DisplayMetrics dm = getResources().getDisplayMetrics();
            float cx = dm.widthPixels / 2f;
            return gesture(cx, dm.heightPixels * 0.28f, cx, dm.heightPixels * 0.68f, 320) ? null : "Could not reload page";
        }
        if ("new_tab".equals(how)) {
            if (d != null) {
                List<Integer> hits = DirectCommand.find(d, "New tab");
                if (hits.size() == 1) {
                    ScreenNode n = d.node(hits.get(0));
                    if (n != null && n.ref instanceof AccessibilityNodeInfo) {
                        return click((AccessibilityNodeInfo) n.ref, false);
                    }
                }
            }
            return "No New tab button on this screen";
        }
        if ("close_tab".equals(how)) {
            if (d != null) {
                List<Integer> hits = DirectCommand.find(d, "Close tab");
                if (hits.size() == 1) {
                    ScreenNode n = d.node(hits.get(0));
                    if (n != null && n.ref instanceof AccessibilityNodeInfo) {
                        return click((AccessibilityNodeInfo) n.ref, false);
                    }
                }
            }
            return "No Close tab button on this screen";
        }
        // Next / previous tab: horizontal swipe across Chrome's top URL bar / toolbar.
        AccessibilityNodeInfo root = activeRoot();
        Rect bar = root == null ? null : findUrlBarBounds(root, 0);
        if (bar == null || bar.width() < 120) return "No browser address bar on screen to switch tabs";
        float y = (bar.top + bar.bottom) / 2f;
        float left = bar.left + bar.width() * 0.2f;
        float right = bar.right - bar.width() * 0.2f;
        boolean ok = "next_tab".equals(how) ? gesture(right, y, left, y, 240) : gesture(left, y, right, y, 240);
        return ok ? null : "Could not switch tab";
    }

    private static Rect findUrlBarBounds(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 20) return null;
        String id = n.getViewIdResourceName();
        if (id != null && n.isVisibleToUser()) {
            String low = id.toLowerCase(Locale.ROOT);
            if (low.endsWith(":id/url_bar") || low.endsWith(":id/location_bar") || low.endsWith(":id/toolbar")) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (r.width() > 120 && r.height() > 20) return r;
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            Rect r = findUrlBarBounds(n.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    /** Do not disturb through Android itself, when the user gave "Do Not Disturb access". True only when it is now as asked. */
    boolean dnd(boolean on) {
        android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
        if (nm == null || !nm.isNotificationPolicyAccessGranted() || !peerConsentGate.beginAction()) return false;
        try {
            int all = android.app.NotificationManager.INTERRUPTION_FILTER_ALL;
            nm.setInterruptionFilter(on ? android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY : all);
            for (int i = 0; i < 8; i++) {
                sleep(100);
                if ((nm.getCurrentInterruptionFilter() != all) == on) return true;
            }
            return false;
        } catch (RuntimeException e) {
            return false;
        } finally { peerConsentGate.endAction(); }
    }

    /** Android's list where the user lets an app switch Do not disturb. */
    void askDndAccess() {
        if (!peerConsentGate.beginAction()) return;
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException e) {
            android.util.Log.i("LF-CTL", "no Do Not Disturb access page");
        } finally { peerConsentGate.endAction(); }
    }

    /** The Settings page with the switch for Wi-Fi, Bluetooth, Dark mode, Power saving, Do not disturb, Airplane mode or Location. Null when it opened. */
    String openSwitchPage(String kind) {
        if (!peerConsentGate.beginAction()) return "Phone control is paused for a local screenshot approval.";
        try {
            String action = kind.equals("wifi") ? Settings.ACTION_WIFI_SETTINGS : kind.equals("bluetooth") ? Settings.ACTION_BLUETOOTH_SETTINGS
                    : kind.equals("dark") ? Settings.ACTION_DISPLAY_SETTINGS : kind.equals("dnd") ? "android.settings.ZEN_MODE_SETTINGS"
                    : kind.equals("airplane") ? Settings.ACTION_AIRPLANE_MODE_SETTINGS : kind.equals("location") ? Settings.ACTION_LOCATION_SOURCE_SETTINGS
                    : Settings.ACTION_BATTERY_SAVER_SETTINGS;
            Intent i = new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (kind.equals("dnd") && i.resolveActivity(getPackageManager()) == null) {
                i = new Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            if (i.resolveActivity(getPackageManager()) == null) return "this phone has no such Settings page";
            startActivity(i);
            return null;
        } catch (ActivityNotFoundException | SecurityException e) {
            return "Android would not open that Settings page";
        } finally { peerConsentGate.endAction(); }
    }

    /** True when the app in front takes this web address itself: a browser, for a search page. */
    boolean opensHere(String url) {
        ScreenDump d = readAll();
        if (d == null || d.pkg.isEmpty() || getPackageName().equals(d.pkg)) return false;
        return new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(d.pkg).resolveActivity(getPackageManager()) != null;
    }

    static final String GOOGLE = "com.google.android.googlequicksearchbox";

    /** The results for these words in the Google app. Null when it took them. */
    String googleSearch(String words) {
        if (!peerConsentGate.beginAction()) return "Phone control is paused for a local screenshot approval.";
        try {
            startActivity(new Intent(Intent.ACTION_WEB_SEARCH).setPackage(GOOGLE)
                    .putExtra(android.app.SearchManager.QUERY, words).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return null;
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            return "the Google app didn't take the search";
        } finally { peerConsentGate.endAction(); }
    }

    /** A web address in the browser; in the app in front when {@code inFront} and that app takes web addresses. */
    String openUrl(String url, boolean inFront) {
        if (!peerConsentGate.beginAction()) return "Phone control is paused for a local screenshot approval.";
        try {
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (inFront) {
            ScreenDump d = readAll();
            Intent there = new Intent(i).setPackage(d == null || d.pkg.isEmpty() ? null : d.pkg);
            if (there.getPackage() != null && !getPackageName().equals(there.getPackage())
                    && there.resolveActivity(getPackageManager()) != null) {
                // Named as the browser's own: Chrome then keeps it in its tab, and Back goes to the page before. Sent as
                // ours, Back closed the tab and returned to our chat, which ended listening (a tester, Fold8, 18 Dec 2026).
                i = there.putExtra(android.provider.Browser.EXTRA_APPLICATION_ID, there.getPackage());
            }
        }
        try {
            startActivity(i);
            return null;
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            return "no browser on this phone opened it";
        }

        } finally { peerConsentGate.endAction(); }
    }

    /** Settings pages by name, then a package name, then an app's label on the launcher. */
    private String openApp(String name) {
        String n = name.toLowerCase(Locale.ROOT).trim();
        Intent i = null;
        if (n.contains("battery") || n.contains("akku")) {
            i = new Intent(Intent.ACTION_POWER_USAGE_SUMMARY);
        } else if (n.contains("wi-fi") || n.contains("wifi") || n.contains("wlan")) {
            i = new Intent(Settings.ACTION_WIFI_SETTINGS);
        } else if (n.contains("bluetooth")) {
            i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
        } else if (n.equals("settings") || n.equals("asetukset") || n.equals("einstellungen")) {
            i = new Intent(Settings.ACTION_SETTINGS);
        }
        PackageManager pm = getPackageManager();
        if (i == null && ownApp(n)) i = pm.getLaunchIntentForPackage(getPackageName());
        if (i == null && n.matches("[a-z][a-z0-9_]*(\\.[a-z0-9_]+)+")) i = pm.getLaunchIntentForPackage(name.trim());
        if (i == null) {
            Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> apps = pm.queryIntentActivities(launcher, 0);
            ResolveInfo best = null;
            int bestRank = 9;
            for (ResolveInfo r : apps) {
                String label = String.valueOf(r.loadLabel(pm)).toLowerCase(Locale.ROOT).trim();
                int rank = label.equals(n) || (squash(n).length() >= 4 && squash(label).equals(squash(n))) ? 0
                        : label.startsWith(n) ? 1 : label.contains(n) ? 2 : 9;
                if (rank < bestRank && !getPackageName().equals(r.activityInfo.packageName)) {
                    best = r;
                    bestRank = rank;
                }
            }
            if (best != null) {
                i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(best.activityInfo.packageName, best.activityInfo.name);
            }
        }
        if (i == null) i = kind(n);
        if (i == null) return "no app called \"" + name + "\" on this phone";
        try {
            // Settings opens on its first page, not on the one left open last.
            boolean settings = i.getAction() != null && i.getComponent() == null && i.getPackage() == null;
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | (settings ? Intent.FLAG_ACTIVITY_CLEAR_TASK : 0)));
            return null;
        } catch (ActivityNotFoundException | SecurityException e) {
            if (n.contains("settings") || n.contains("battery") || n.contains("wi")) {
                try {
                    startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return null;
                } catch (ActivityNotFoundException ignored) {
                }
            }
            return "could not open " + name;
        }
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ── Overlay: status with Stop, confirm card, answer ─────────────────

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private WindowManager.LayoutParams overlayParams(int gravity, boolean touchable) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | (touchable ? 0 : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
                PixelFormat.TRANSLUCENT);
        lp.gravity = gravity;
        return lp;
    }

    private GradientDrawable bg(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private TextView button(String label, int color, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setBackground(bg(color, 18));
        b.setOnClickListener(l);
        return b;
    }

    private void removeView(View v) {
        if (v == null || wm == null) return;
        try {
            wm.removeView(v);
        } catch (RuntimeException ignored) {
        }
    }

    /** The step line at the top of the screen with Stop; the overlay's Stop ends the run at once. */
    void status(String line) {
        if (voice != null) voice.working();
        main.post(() -> {
            if (wm == null) return;
            if (statusView == null) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), dp(8), dp(8), dp(8));
                row.setBackground(bg(0xEE1A1726, 22));
                statusText = new TextView(this);
                statusText.setTextColor(Color.WHITE);
                statusText.setTextSize(14);
                statusText.setSingleLine(true);
                row.addView(statusText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(button("■ Stop", 0xFFC2185B, v -> PhoneControl.stopFromOverlay()));
                LinearLayout.LayoutParams margin = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                LinearLayout wrap = new LinearLayout(this);
                wrap.setPadding(dp(12), dp(36), dp(12), 0);
                wrap.addView(row, margin);
                statusView = wrap;
                try {
                    WindowManager.LayoutParams lp = overlayParams(Gravity.TOP, true);
                    wm.addView(statusView, lp);
                } catch (RuntimeException e) {
                    statusView = null;
                    return;
                }
            }
            statusText.setText("LocalFrontier · " + line);
        });
    }

    void hideStatus() {
        main.post(() -> {
            removeView(statusView);
            statusView = null;
        });
    }

    /**
     * Shows the exact action and waits for the user's tap. False on Don't, on Stop, after two minutes, and when the
     * card cannot be shown: nothing is done unless the user said yes.
     */
    boolean confirm(String question, PhoneLoop loop) {
        return confirm(question, loop, false);
    }

    /** The card that can be answered by voice, and its own yes. Only the story card so far (hands in the dough, a tester, 28 Dec 2026). */
    private volatile AtomicBoolean spokenYes;

    /** "do it" or "don't" said while such a card shows. True when it was an answer to it. */
    boolean answerCard(String line, java.util.List<String> also) {
        AtomicBoolean yes = spokenYes;
        CountDownLatch latch = confirmLatch;
        if (yes == null || latch == null || latch.getCount() == 0) return false;
        int a = DirectCommand.answer(line, also);
        if (a == 0) return false;
        android.util.Log.i("LF-CTL", "card answered by voice: " + (a > 0 ? "yes" : "no"));
        if (a > 0) yes.set(true);
        latch.countDown();
        return true;
    }

    boolean confirm(String question, PhoneLoop loop, boolean byVoice) {
        if (peerConsentGate.held()) return false;
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean yes = new AtomicBoolean(false);   // this card's own answer: two cards can wait at once
        confirmLatch = latch;
        spokenYes = null;
        AtomicBoolean shown = new AtomicBoolean(false);
        main.post(() -> {
            if (wm == null || peerConsentGate.held()) {
                latch.countDown();
                return;
            }
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(20), dp(18), dp(20), dp(16));
            card.setBackground(bg(0xF2221E30, 20));
            TextView head = new TextView(this);
            head.setText("LocalFrontier wants to:");
            head.setTextColor(0xFFB8B3CC);
            head.setTextSize(13);
            card.addView(head);
            TextView q = new TextView(this);
            q.setText(byVoice ? question + "\n\nSay \"do it\" or \"don't\"" : question);
            q.setTextColor(Color.WHITE);
            q.setTextSize(17);
            q.setPadding(0, dp(6), 0, dp(14));
            card.addView(q);
            LinearLayout buttons = new LinearLayout(this);
            buttons.setGravity(Gravity.END);
            // Each card answers only its own question: a late tap on an old card must not say yes to the next one.
            buttons.addView(button("Don't", 0xFF3A3550, v -> latch.countDown()));
            View gap = new View(this);
            buttons.addView(gap, new LinearLayout.LayoutParams(dp(12), 1));
            buttons.addView(button("Do it", 0xFF7B1FA2, v -> { if (latch.getCount() > 0) yes.set(true); latch.countDown(); }));
            card.addView(buttons);
            LinearLayout wrap = new LinearLayout(this);
            wrap.setPadding(dp(16), 0, dp(16), dp(48));
            wrap.addView(card, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            removeView(cardView);
            cardView = wrap;
            try {
                wm.addView(cardView, overlayParams(Gravity.BOTTOM, true));
                shown.set(true);
                if (byVoice && confirmLatch == latch) spokenYes = yes;
            } catch (RuntimeException e) {
                cardView = null;
                latch.countDown();
            }
        });
        long until = System.currentTimeMillis() + CONFIRM_TIMEOUT_MS;
        try {
            while (!latch.await(200, TimeUnit.MILLISECONDS)) {
                if (loop.stopped() || System.currentTimeMillis() > until) {
                    latch.countDown();
                    break;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            latch.countDown();
        }
        main.post(() -> {
            if (confirmLatch != latch) return;   // a newer card is on the screen
            removeView(cardView);
            cardView = null;
        });
        if (spokenYes == yes) spokenYes = null;
        return shown.get() && yes.get() && !loop.stopped();
    }

    /** Stop, or the screen is gone: the waiting card counts as No. */
    void refuseConfirm() {
        CountDownLatch l = confirmLatch;
        if (l != null) l.countDown();
    }

    /** At the end of a run in another app: the answer, with Open chat and Close; it goes away by itself. */
    void showAnswer(String answer) {
        main.post(() -> {
            removeView(statusView);
            statusView = null;
            if (wm == null || answer == null || answer.trim().isEmpty()) return;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(18), dp(14), dp(18), dp(12));
            card.setBackground(bg(0xF2221E30, 20));
            TextView a = new TextView(this);
            String t = answer.trim();
            a.setText(t.length() > 280 ? t.substring(0, 279) + "…" : t);
            a.setTextColor(Color.WHITE);
            a.setTextSize(16);
            a.setPadding(0, 0, 0, dp(10));
            card.addView(a);
            LinearLayout buttons = new LinearLayout(this);
            buttons.setGravity(Gravity.END);
            final View[] self = {null};
            buttons.addView(button("Close", 0xFF3A3550, v -> removeView(self[0])));
            View gap = new View(this);
            buttons.addView(gap, new LinearLayout.LayoutParams(dp(12), 1));
            buttons.addView(button("Open chat", 0xFF7B1FA2, v -> {
                removeView(self[0]);
                try {
                    startActivity(new Intent(this, ChatActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                } catch (RuntimeException ignored) {
                }
            }));
            card.addView(buttons);
            LinearLayout wrap = new LinearLayout(this);
            wrap.setPadding(dp(12), dp(36), dp(12), 0);
            wrap.addView(card, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            self[0] = wrap;
            try {
                wm.addView(wrap, overlayParams(Gravity.TOP, true));
                main.postDelayed(() -> removeView(wrap), 20_000);
            } catch (RuntimeException ignored) {
            }
        });
    }

    /** True while LocalFrontier's own window is the one in front. */
    boolean chatInFront() {
        return getPackageName().equals(front());
    }

    // ── The microphone button, for the next command ──────────────────────

    private View micView;
    private TextView micText;

    /** A small button at the bottom right: what it hears, a tap to talk, and × to put it away. */
    void mic(String line) {
        main.post(() -> {
            if (wm == null) return;
            if (micView == null) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                micText = button(line, 0xEE7B1FA2, v -> { if (voice != null) voice.tapped(); });
                micText.setMaxLines(4);
                micText.setMaxWidth(dp(260));
                row.addView(micText);
                View gap = new View(this);
                row.addView(gap, new LinearLayout.LayoutParams(dp(6), 1));
                TextView x = button("×", 0xEE3A3550, v -> { if (voice != null) voice.close(); });
                x.setContentDescription("Stop listening for phone commands");
                row.addView(x);
                row.setPadding(0, 0, dp(12), dp(72));
                WindowManager.LayoutParams lp = overlayParams(Gravity.BOTTOM | Gravity.END, true);
                lp.width = WindowManager.LayoutParams.WRAP_CONTENT;
                try {
                    wm.addView(row, lp);
                    micView = row;
                } catch (RuntimeException e) {
                    return;
                }
            }
            micText.setText(line);
            // Above the keyboard, not over its keys.
            int keyboard = 0;
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                Rect r = new Rect();
                w.getBoundsInScreen(r);
                keyboard = Math.max(keyboard, r.height());
            }
            WindowManager.LayoutParams at = (WindowManager.LayoutParams) micView.getLayoutParams();
            if (at.y != keyboard) {
                at.y = keyboard;
                wm.updateViewLayout(micView, at);
            }
        });
    }

    /** Off the screen for a moment and back, so that the listening bubble is not in a screenshot. */
    void micShown(boolean on, long afterMs) {
        main.postDelayed(() -> {
            if (micView != null) micView.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        }, afterMs);
    }

    void hideMic() {
        main.post(() -> {
            removeView(micView);
            micView = null;
        });
    }
}
