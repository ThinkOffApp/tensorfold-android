package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * "Draw it in my Instagram story": the drawing LocalFrontier just made, traced with a finger in Instagram's story pen.
 *
 * The model is not used here. With Qwen4 loaded, opening Instagram's camera ran the Fold8 (11 GB) out of memory and
 * Android closed LocalFrontier halfway (exit reason LOW_MEMORY, 19 Dec 2026), and the engine has no way to unload a
 * model. So when a model is loaded the strokes are saved, the process ends, and Android starts the phone control
 * service again in a new process without the model; that service finds the saved strokes and does the rest.
 *
 * Nothing is shared: the story stays in Instagram's editor and the user taps "Your story" or goes back.
 */
final class StoryCopy {
    private static final String TAG = "LF-CTL";
    private static final String FILE = "story-copy.txt";
    private static final long FRESH_MS = 120_000;
    static final String INSTAGRAM = "com.instagram.android";

    private StoryCopy() {
    }

    /** From the chat: copy these strokes (the model's drawing as written) into a new Instagram story. */
    static boolean start(Context c, String strokes, boolean modelLoaded) {
        if (strokes == null || FingerDraw.strokes(strokes).isEmpty() || PhoneControlService.live == null) return false;
        if (c.getPackageManager().getLaunchIntentForPackage(INSTAGRAM) == null) return false;
        if (!modelLoaded) {
            PhoneControlService s = PhoneControlService.live;
            new Thread(() -> run(s, strokes), "story-copy").start();
            return true;
        }
        try {
            java.nio.file.Files.write(new File(c.getFilesDir(), FILE).toPath(), strokes.getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            return false;
        }
        Log.i(TAG, "story copy: freeing the model's memory, phone control starts again without it");
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                () -> android.os.Process.killProcess(android.os.Process.myPid()), 600);
        return true;
    }

    /** From the service as it connects: strokes left by the process before, taken once. */
    static void resume(PhoneControlService s) {
        File f = new File(s.getFilesDir(), FILE);
        if (!f.isFile()) return;
        boolean fresh = System.currentTimeMillis() - f.lastModified() < FRESH_MS;
        String strokes;
        try {
            strokes = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            strokes = "";
        }
        f.delete();
        if (!fresh || strokes.isEmpty()) return;
        final String st = strokes;
        new Thread(() -> {
            sleep(1200);
            run(s, st);
        }, "story-copy").start();
    }

    private static void run(PhoneControlService s, String strokes) {
        int n = FingerDraw.strokes(strokes).size();
        PhoneControl.loop.begin();
        s.status("Opening an Instagram story");
        try {
            s.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("instagram://story-camera"))
                    .setPackage(INSTAGRAM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Intent open = s.getPackageManager().getLaunchIntentForPackage(INSTAGRAM);
            if (open == null) { end(s, "Instagram is not installed"); return; }
            s.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        String failed = toPen(s);
        if (failed != null) { end(s, failed); return; }
        s.status("Drawing " + n + (n == 1 ? " stroke" : " strokes") + " in your story");
        String drew = s.drawStrokes(strokes);
        if (drew != null) { end(s, "Drawing stopped: " + drew); return; }
        Log.i(TAG, "story copy: drawn, " + n + " strokes");
        end(s, "Drawn in your story. Tap Your story to share it");
    }

    /** From wherever Instagram opened to its story pen. Null when the pen is on. */
    private static String toPen(PhoneControlService s) {
        boolean drawTapped = false, openStory = false;
        int taps = 0;
        long until = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < until) {
            if (PhoneControl.loop.stopped()) return "Stopped";
            sleep(700);
            ScreenNode tree = s.readTree();
            if (tree == null || !INSTAGRAM.equals(tree.pkg)) continue;
            java.util.List<ScreenNode> all = new java.util.ArrayList<>();
            flatten(tree, all);
            java.util.List<String> labels = new java.util.ArrayList<>();
            for (ScreenNode n : all) {
                labels.add(ScreenNode.clean(n.text));
                labels.add(ScreenNode.clean(n.desc));
            }
            String next = StoryPath.next(labels, drawTapped);
            if (next == null) {
                // A story already being made (its pen, text or editor) that was not opened here: not ours to draw on.
                if (labels.contains("Done") || labels.contains("Your story")) openStory = true;
                continue;
            }
            if (next.equals(StoryPath.PEN_ON)) return null;
            if (++taps > 12) break;
            String why = tap(s, all, next);
            Log.i(TAG, "story copy: " + next + (why == null ? "" : " failed"));
            if (next.equals("Draw") && why == null) drawTapped = true;
        }
        if (openStory) {
            Log.i(TAG, "story copy: a story is already open in Instagram");
            return "A story is already open in Instagram. Post or discard it, then say it again";
        }
        return "I could not get to Instagram's story pen. Open the story camera, and say it again";
    }

    private static void flatten(ScreenNode n, java.util.List<ScreenNode> out) {
        if (!n.visible) return;
        out.add(n);
        for (ScreenNode c : n.children) flatten(c, out);
    }

    /** Only the labels of StoryPath, all fixed: never Your story, Share or Send. */
    private static String tap(PhoneControlService s, java.util.List<ScreenNode> all, String label) {
        ScreenNode best = null;
        for (ScreenNode n : all) {
            if (label.equalsIgnoreCase(ScreenNode.clean(n.desc))) { best = n; break; }
            if (best == null && label.equalsIgnoreCase(ScreenNode.clean(n.text))) best = n;
        }
        return best == null ? "not on screen" : s.touch(best);
    }

    /** The copy is over: the line, and voice control listening for commands again (not only for Stop). */
    private static void end(PhoneControlService s, String line) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            s.hideStatus();
            if (s.voice != null) s.voice.next(line);
        });
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
