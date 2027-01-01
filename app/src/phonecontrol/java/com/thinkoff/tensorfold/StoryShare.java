package com.thinkoff.tensorfold;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The last screenshot taken by voice, in an Instagram story: "take a screenshot", "open Instagram", "type ...",
 * "post a story of the screenshot" (28 Dec 2026). No model is used.
 *
 * The picture stays in the app's own cache and is handed to Instagram only, when a story is asked for. Sharing it
 * always waits for the user's OK on the card.
 */
final class StoryShare {
    private static final String TAG = "LF-CTL";
    private static final String INSTAGRAM = StoryCopy.INSTAGRAM;
    /** How long "the screenshot" still means the last one. */
    private static final long FRESH_MS = 10 * 60_000;
    private static volatile long takenAt, openedAt;

    private StoryShare() {
    }

    private static File file(PhoneControlService s) {
        return new File(new File(ShareProvider.folder(s), "shot"), "screenshot.jpg");
    }

    static boolean fresh(PhoneControlService s) {
        return takenAt > 0 && SystemClock.elapsedRealtime() - takenAt < FRESH_MS && file(s).isFile();
    }

    /** Keeps a copy of the screen, replacing the one before. False when Android would not give it (a protected screen). */
    static boolean keep(PhoneControlService s) {
        takenAt = 0;
        file(s).delete();
        if (android.os.Build.VERSION.SDK_INT < 30) return false;
        CountDownLatch latch = new CountDownLatch(1);
        Bitmap[] got = new Bitmap[1];
        try {
            s.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, s.getMainExecutor(), new android.accessibilityservice.AccessibilityService.TakeScreenshotCallback() {
                @Override
                public void onSuccess(android.accessibilityservice.AccessibilityService.ScreenshotResult r) {
                    try (android.hardware.HardwareBuffer hb = r.getHardwareBuffer()) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                        if (hw != null) {
                            got[0] = hw.copy(Bitmap.Config.ARGB_8888, false);
                            hw.recycle();
                        }
                    } catch (RuntimeException ignored) {
                        // no picture: said when a story is asked for
                    } finally {
                        latch.countDown();
                    }
                }

                @Override
                public void onFailure(int code) {
                    Log.i(TAG, "story: no copy of the screen, code " + code);
                    latch.countDown();
                }
            });
            latch.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            return false;
        }
        if (got[0] == null) return false;
        File f = file(s);
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            if (!got[0].compress(Bitmap.CompressFormat.JPEG, 94, out)) return false;
        } catch (java.io.IOException e) {
            return false;
        } finally {
            got[0].recycle();
        }
        takenAt = SystemClock.elapsedRealtime();
        return true;
    }

    /** Instagram's story editor is on the screen: its "Your story" button shows, or its text box. */
    private static boolean editor(List<ScreenNode> all) {
        return shareButton(all) != null;
    }

    private static ScreenNode shareButton(List<ScreenNode> all) {
        for (ScreenNode n : all) if (n.viewId != null && n.viewId.endsWith("your_story_share_shortcut_button")) return n;
        return null;
    }

    private static ScreenNode labelled(List<ScreenNode> all, String label) {
        for (ScreenNode n : all) if (label.equalsIgnoreCase(ScreenNode.clean(n.desc)) || label.equalsIgnoreCase(ScreenNode.clean(n.text))) return n;
        return null;
    }

    private static ScreenNode box(List<ScreenNode> all) {
        for (ScreenNode n : all) if (n.editable) return n;
        return null;
    }

    /** What is on Instagram's screen, or null when another app is in front. */
    private static List<ScreenNode> screen(PhoneControlService s) {
        ScreenNode tree = s.readTree();
        if (tree == null || !INSTAGRAM.equals(tree.pkg)) return null;
        List<ScreenNode> all = new ArrayList<>();
        flatten(tree, all);
        return all;
    }

    private static void flatten(ScreenNode n, List<ScreenNode> out) {
        if (!n.visible) return;
        out.add(n);
        for (ScreenNode c : n.children) flatten(c, out);
    }

    private interface Want { boolean in(List<ScreenNode> all); }

    private static List<ScreenNode> await(PhoneControlService s, long ms, Want w) {
        long until = SystemClock.elapsedRealtime() + ms;
        while (!PhoneControl.loop.stopped() && SystemClock.elapsedRealtime() < until) {
            List<ScreenNode> all = screen(s);
            if (all != null && w.in(all)) return all;
            PhoneControlService.sleep(250);
        }
        return null;
    }

    /** Opens the story editor with the last screenshot in it. Null when it is on the screen, else what went wrong. */
    static String open(PhoneControlService s) {
        if (!fresh(s)) return "I have no screenshot to use. Say \"take a screenshot\" first";
        Uri u = ShareProvider.uriFor(s, file(s));
        s.status("Opening a story with your screenshot");
        try {
            s.grantUriPermission(INSTAGRAM, u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            s.startActivity(new Intent("com.instagram.share.ADD_TO_STORY").setDataAndType(u, "image/jpeg").setPackage(INSTAGRAM)
                    .putExtra("source_application", s.getPackageName())
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            return "Instagram on this phone did not take the screenshot";
        }
        if (await(s, 12_000, StoryShare::editor) == null) return "Instagram did not open its story editor";
        openedAt = SystemClock.elapsedRealtime();
        PhoneControlService.sleep(500);
        return null;
    }

    /**
     * "type ..." said in Instagram where nothing takes text: in the story editor, or with a fresh screenshot, the words
     * go on the story. Null when this is not such a moment; "" when done; else what went wrong.
     */
    static String type(PhoneControlService s, String text) {
        List<ScreenNode> all = screen(s);
        // Right after a screenshot Samsung's toolbar for it is in front for some seconds, with Instagram still opening behind it.
        if (all == null && fresh(s) && s.front().endsWith(".smartcapture")) all = await(s, 6000, a -> true);
        if (all == null || box(all) != null) return null;
        // A story left open from an earlier screenshot is not the one meant.
        if (!editor(all) || fresh(s) && openedAt < takenAt) {
            if (!fresh(s)) return null;
            String no = open(s);
            if (no != null) return no;
            all = screen(s);
        }
        ScreenNode tool = all == null ? null : labelled(all, "Text");
        if (tool == null) return "I can't find Instagram's text tool";
        s.status("Writing on your story");
        if (!tapUntil(s, "Text", a -> box(a) != null)) return "Instagram's text box did not open";
        ScreenDump d = s.readAll();
        int id = DirectCommand.field(d);
        if (id == 0) return "Instagram's text box did not open";
        java.util.Map<String, String> args = new java.util.HashMap<>();
        args.put("id", String.valueOf(id));
        args.put("text", text.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + text.substring(1));
        String no = PhoneControl.planned(s, "type", args, d);
        if (no != null) return no.replaceFirst("^⚠️ ", "");
        PhoneControlService.sleep(300);
        // White words on a white page cannot be read: Instagram's own background behind them.
        s.hideStatus();
        // The tools ride up with the keyboard: tapped only once they stand still.
        ScreenNode back = null;
        for (int i = 0, still = 0, top = -1; i < 14 && still < 2 && !PhoneControl.loop.stopped(); i++) {
            PhoneControlService.sleep(200);
            all = screen(s);
            back = all == null ? null : labelled(all, "Text emphasis");
            still = back != null && back.top == top ? still + 1 : 0;
            top = back == null ? -1 : back.top;
        }
        if (back != null) {
            s.touch(back);
            PhoneControlService.sleep(400);
        }
        return tapUntil(s, "Done", StoryShare::editor) ? "" : "The text is there. Tap Done yourself";
    }

    /** Taps one of the editor's tools until its effect shows, three times at most. Our status line lies over them, so it goes first. */
    private static boolean tapUntil(PhoneControlService s, String label, Want w) {
        for (int i = 0; i < 3 && !PhoneControl.loop.stopped(); i++) {
            s.hideStatus();
            PhoneControlService.sleep(250);
            List<ScreenNode> all = screen(s);
            if (all != null && w.in(all)) return true;
            ScreenNode n = all == null ? null : labelled(all, label);
            if (n != null) s.touch(n);
            if (await(s, 2000, w) != null) return true;
        }
        return false;
    }

    /** True while the editor shows a story opened from the last screenshot. */
    static boolean ready(PhoneControlService s) {
        List<ScreenNode> all = screen(s);
        return openedAt > takenAt && all != null && editor(all);
    }

    static boolean editing(PhoneControlService s) {
        List<ScreenNode> all = screen(s);
        return all != null && editor(all);
    }

    /** Shares the story in the editor, after the user's OK on the card. The line to show. */
    static String post(PhoneControlService s) {
        s.status("Waiting for your OK: post this story");
        if (!s.confirm("Post this to your Instagram story", PhoneControl.loop, true)) return PhoneControl.loop.stopped() ? "⏹ Stopped" : "✋ Not posted, you said no";
        // The card lies over the button until Android has taken it away.
        PhoneControlService.sleep(700);
        List<ScreenNode> all = screen(s);
        ScreenNode b = all == null ? null : shareButton(all);
        if (b == null) return "⚠️ Not posted: the story editor is no longer on the screen";
        if (PhoneControl.loop.stopped()) return "⏹ Stopped";
        if (s.touch(b) != null) return "⚠️ Not posted: Instagram did not take the tap";
        long until = SystemClock.elapsedRealtime() + 6000;
        while (SystemClock.elapsedRealtime() < until) {
            PhoneControlService.sleep(300);
            if (!editing(s)) return "▸ Posting to your story";
        }
        return "⚠️ I tapped Your story, but the editor is still open. Check it";
    }
}
