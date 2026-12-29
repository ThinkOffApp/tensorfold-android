package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import java.util.function.Consumer;

/**
 * Control edition: "Control my phone". The chat calls this for the phone tools (read_screen, open_app, tap,
 * long_press, type, scroll, back, home, wait) through the same AgentTools call path as the other tools; each call is
 * one step of a PhoneLoop (at most 15 per question, Stop ends it). A step is checked first (PhonePlan: the password
 * rule and the confirm gate), shown as a short line, done by PhoneControlService, and answered with the new screen.
 *
 * Off by default: the user turns it on in the app's Settings and then allows the service in Android's Accessibility
 * settings. The app never turns the accessibility service on itself. The Play build has a stub of this class
 * (src/nocontrol) and no service. The lab GitHub build and the control build share this implementation.
 */
final class PhoneControl {
    private PhoneControl() {}

    static final boolean EDITION = true;
    private static final String PREFS = "phone_control", ON = "on";
    /** Time for the screen to settle after an action before it is read again. */
    private static final long SETTLE_MS = 900;

    static final PhoneLoop loop = new PhoneLoop();
    /** The last refused call and how many times in a row it came back the same (a stuck model repeats it). */
    private static String lastRefused;
    private static int sameRefused;
    /** The screen the model last read: its [id]s are what tap, type and scroll name. */
    private static volatile ScreenDump last;

    static boolean enabled(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ON, false);
    }

    private static final String ANDROID_ON = "android_switch_seen_on";

    /** Android's switch just came on: that is the yes, a second switch in the app is not asked for (a tester, Fold8, 27 Dec
     *  2026: Android's was on, ours off, and nothing happened). Switched off here later, it stays off. */
    static void androidSwitchOn(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (p.getBoolean(ANDROID_ON, false)) return;
        p.edit().putBoolean(ANDROID_ON, true).putBoolean(ON, true).apply();
        android.util.Log.i("LF-CTL", "Android's switch came on, phone control is on");
    }

    /** Android's switch was turned off: the next time it comes on counts again. */
    static void androidSwitchOff(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(ANDROID_ON, false).apply();
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(ON, on).apply();
        if (!on) stop();
    }

    static boolean serviceOn() {
        return PhoneControlService.live != null;
    }

    /** The tools are offered to the model only while both the setting and the accessibility service are on. */
    static boolean ready(Context c) {
        return enabled(c) && serviceOn();
    }

    /** Appended to the tool list (AgentTools.systemBlock). About 150 tokens. */
    static String toolLines() {
        return "\nPhone control (acts in other apps; one action per reply; each result shows the screen with [id]s; "
                + "when the screen shows the answer, tell the user in one sentence of your own; never copy the screen lines. "
                + "When the user names an app, open it and read it; never answer from memory. id is the number in [ ]):\n"
                + "read_screen\n"
                + "open_app: name (app name, or battery settings, wifi settings)\n"
                + "tap: id\n"
                + "tap_visual: target (fallback only when read_screen is empty or has no label for the button/icon)\n"
                + "long_press: id\n"
                + "type: id, text (replaces what the field holds; on a calculator tap the keys)\n"
                + "scroll: id (or screen), direction (up, down, left, right)\n"
                + "back\n"
                + "home\n"
                + "wait: ms\n"
                + "draw: strokes (a line drawing [[c,w,x,y,x,y,...],...]: each row one finger stroke, x and y 5 to 95 on a square "
                + "in the middle of the screen. Open the app's pen or drawing tool first, e.g. an Instagram story: Create, then the pen. "
                + "Share or post only when the user asked for it; that tap is shown to them first)";
    }

    /** The one node of the screen whose resource id ends with this name or whose words are exactly it; else -1. */
    static int byName(ScreenDump d, String name) {
        String want = name.toLowerCase(java.util.Locale.ROOT).replaceAll("^(id:)|^\"|\"$", "");
        int hit = -1;
        for (int k = 0; k < d.ids.size(); k++) {
            ScreenNode n = d.ids.get(k);
            String vid = n.viewId.toLowerCase(java.util.Locale.ROOT);
            String words = (n.shown.isEmpty() ? n.ownLabel() : n.shown).toLowerCase(java.util.Locale.ROOT).trim();
            if (vid.equals(want) || vid.endsWith("/" + want) || vid.endsWith(":id/" + want) || words.equals(want)) {
                if (hit > 0) return -1;
                hit = k + 1;
            }
        }
        return hit;
    }

    /** The argument a bare value stands for, or null when the tool takes none or several. */
    static String mainArg(String tool) {
        switch (tool) {
            case "tap": case "long_press": return "id";
            case "open_app": return "name";
            case "wait": return "ms";
            case "tap_visual": return "target";
            case "draw": return "strokes";
            default: return null;
        }
    }

    private static String redacted(java.util.Map<String, String> args) {
        if (args == null || args.isEmpty()) return "{}";
        StringBuilder b = new StringBuilder("{");
        for (java.util.Map.Entry<String, String> e : args.entrySet()) {
            String v = e.getValue() == null ? "" : e.getValue();
            if (b.length() > 1) b.append(", ");
            b.append(e.getKey()).append('=').append(e.getKey().equals("id") || e.getKey().equals("direction") || e.getKey().equals("ms")
                    ? v : v.length() + " chars");
        }
        return b.append('}').toString();
    }

    static boolean handles(String tool) {
        return PhonePlan.isTool(tool);
    }

    /** A new question from the user. */
    static void beginTurn() {
        loop.begin();
        last = null;
        lastRefused = null;
        sameRefused = 0;
    }

    static boolean stopped() {
        return loop.stopped();
    }

    /** True when no further step may run in this question (Stop or the cap). */
    static boolean over() {
        return loop.stopped() || loop.capReached();
    }

    static String why() {
        return loop.why();
    }

    /** The chat's Stop: ends the run, answers a waiting confirm card No. */
    static volatile Runnable peerCaptureStop;

    static void stop() {
        Runnable peer = peerCaptureStop;
        if (peer != null) peer.run();
        loop.stop();
        PhoneControlService s = PhoneControlService.live;
        if (s != null) {
            s.refuseConfirm();
            s.hideStatus();
        }
    }

    /** The overlay's Stop, pressed while another app is in front: the model's reply in progress stops too. */
    static void stopFromOverlay() {
        PhoneControlService live = PhoneControlService.live;
        if (live != null && live.voice != null) live.voice.forgetWaiting();
        stop();
        EngineBridge.stop();
    }

    /** An earlier screen in the history keeps only its result line: one full screen at a time fits the session. */
    static String older(String toolContent) {
        int i = toolContent.indexOf("\nScreen: ");
        return i < 0 ? toolContent : toolContent.substring(0, i) + " (screen not kept)";
    }

    /**
     * One step. Blocks (reads the window, may wait for the confirm card): call it off the main thread.
     * {@code onLine} gets the step's short line before it runs.
     */
    static AgentTools.Result run(Context c, AgentTools.Call call, Consumer<String> onLine) {
        if (!enabled(c)) return AgentTools.Result.refused("Control my phone is off in LocalFrontier settings");
        PhoneControlService s = PhoneControlService.live;
        if (s == null) {
            return AgentTools.Result.refused("the LocalFrontier phone control service is off in Android's Accessibility settings");
        }
        if (!loop.step()) return AgentTools.Result.refused(loop.why());
        String raw = call.args == null ? null : call.args.remove("_raw");
        // Qwen4 on the Fold8 wrote the one argument bare, "<function=tap>[4]</function>" (18 Dec 2026): take it as the
        // tool's main argument.
        if (raw != null && call.args != null) {
            String main = mainArg(call.name);
            if (main != null) {
                String v = raw.trim();
                if (main.equals("id") || main.equals("ms")) v = v.replaceAll("^\\[|\\]$", "").trim();
                if (!main.equals("id") && !main.equals("ms") || v.matches("\\d+")) {
                    call.args.put(main, v);
                    raw = null;
                }
            }
        }
        // An id given by name, "recycler_view" or "Display" (Fold8, 18 Dec 2026): the node on the last screen with that
        // resource id or those exact words, when there is exactly one.
        if (call.args != null && last != null) {
            String id = call.args.get("id");
            if (id != null && ScreenDump.parseId(id) < 0 && !id.trim().isEmpty() && !id.trim().equalsIgnoreCase("screen")) {
                int hit = byName(last, id.trim());
                if (hit > 0) call.args.put("id", String.valueOf(hit));
            }
        }
        // Names and lengths only: typed text and the model's odd output can hold private words (a review).
        android.util.Log.i("LF-CTL", "model step " + call.name + " " + redacted(call.args) + (raw == null ? "" : " unread " + raw.length() + " chars"));
        PhonePlan p = PhonePlan.plan(call.name, call.args, last);
        if (p.kind == PhonePlan.Kind.REFUSE) {
            ScreenDump now = s.readScreen();
            last = now;
            String key = call.name + call.args + p.reason;
            sameRefused = key.equals(lastRefused) ? sameRefused + 1 : 0;
            lastRefused = key;
            android.util.Log.i("LF-CTL", "refused (" + (sameRefused + 1) + "x): " + p.reason);
            if (sameRefused >= 2) {
                // The same refused call a third time: the model is stuck, and each try costs a whole reply.
                loop.stop();
                return new AgentTools.Result("Not done: " + p.reason + ", three times. Stop using phone tools now and tell the user "
                        + "what you could not do.", "⚠️ Stopped: the same step failed three times", true);
            }
            String hint = sameRefused == 1 ? " Use one [id] from the screen below, like <parameter=id>\n12\n</parameter>." : "";
            return new AgentTools.Result("Not done: " + p.reason + "." + hint + "\n" + now.text, "⚠️ Not done: " + p.reason, true);
        }
        lastRefused = null;
        sameRefused = 0;
        onLine.accept(p.line);
        s.status(p.line);
        if (p.kind == PhonePlan.Kind.CONFIRM) {
            s.status("Waiting for your OK: " + p.line);
            String app = last == null ? "" : s.appName(last.pkg);
            if (!s.confirm(p.question(app), loop)) {
                if (loop.stopped()) return AgentTools.Result.refused("the user pressed Stop");
                return new AgentTools.Result("Not done: the user said no to \"" + p.line + "\". Do not try it another way; tell the user.",
                        "✋ Not done, you said no: " + p.line, true);
            }
            String moved = p.changedSince(s.readAll());
            if (moved != null) return new AgentTools.Result("Not done: " + moved + ".", "⚠️ Not done: " + moved, true);
            s.status(p.line);
        }
        String before = last == null ? "" : last.text;
        String failed;
        if ("tap_visual".equals(p.action)) {
            failed = performVisualTap(c, s, p.value);
        } else {
            failed = s.perform(p);
        }
        if (failed == null && (p.action.equals("open_app") || p.action.equals("home"))) {
            // A cold start can take seconds, and a fixed pause read LocalFrontier or a blank splash instead
            // (a review, 18 Dec 2026): wait until the chat is off the screen, as runDirect does.
            for (int i = 0; i < 25 && s.chatInFront() && !loop.stopped(); i++) PhoneControlService.sleep(100);
        }
        if (!p.action.equals("read_screen") && !p.action.equals("wait")) {
            PhoneControlService.sleep(SETTLE_MS / 3);
            settle(s, before);
        }
        ScreenDump now = s.readScreen();
        last = now;
        String head = failed == null ? (p.action.equals("read_screen") ? "" : "Done: " + p.line + ".")
                : "Failed: " + p.line + ": " + failed + ".";
        String visionHint = (VisionGroundingCore.shouldHintVision(now) && UiTarsBridge.isInstalled(c))
                ? "\n(Screen has few text labels; if the control is visible only as an icon or canvas, you may use tap_visual.)"
                : "";
        String forModel = (head.isEmpty() ? now.text : head + "\n" + now.text) + visionHint;
        android.util.Log.i("LF-CTL", "step result: " + (head.isEmpty() ? "screen read" : head) + " (" + now.pkg + ", "
                + now.ids.size() + " ids, " + now.text.length() + " chars)");
        String shown = failed == null ? "▸ " + p.line : "⚠️ " + p.line + ": " + failed;
        return new AgentTools.Result(forModel, shown, true);
    }

    /** Fallback visual tap: re-checks privacy, captures in-memory RGB, runs one-shot UI-TARS, wipes RGB,
     *  then checks Stop, screen unchanged, and hit-node SensitiveAction before tapping. */
    private static String performVisualTap(Context c, PhoneControlService s, String target) {
        // The whole window, not the model's shortened list: a Send button past the cut must still be seen under the
        // point (a review, 18 Dec 2026). readAll is null while the chat or a local approval is up.
        ScreenDump before = s.readAll();
        if (before == null) return "the screen can't be read now";
        last = s.readScreen();
        String blocked = VisionGroundingCore.screenshotRefusal(before);
        if (blocked != null) return blocked;
        PhoneControlService.RgbFrame frame = s.captureScreenshotInMemory();
        if (frame == null) return "could not capture screenshot in memory";
        UiTarsBridge.Outcome out;
        try {
            out = UiTarsBridge.ground(
                    c, frame.rgb, frame.imgW, frame.imgH, frame.screenW, frame.screenH, target);
        } finally {
            frame.wipe();
        }
        if (!out.ok()) return out.error;
        if (loop.stopped()) return "Stopped";
        ScreenDump after = s.readAll();
        VisionGroundingCore.TapCheck check = VisionGroundingCore.verifyPostInference(
                loop.stopped(), before, after, out.x, out.y, target);
        if (check.kind == VisionGroundingCore.TapCheck.Kind.REFUSE) return check.reason;
        if (check.kind == VisionGroundingCore.TapCheck.Kind.CONFIRM) {
            String hitLabel = check.hit != null ? PhonePlan.name(check.hit, 0) : target;
            String q = "Visually tapping " + hitLabel + "\nin " + s.appName(after.pkg)
                    + "\n\nAsking because " + check.reason + ".";
            s.status("Waiting for your OK: Tapping " + hitLabel);
            if (!s.confirm(q, loop)) {
                return loop.stopped() ? "Stopped" : "the user said no";
            }
            if (loop.stopped()) return "Stopped";
            // Re-verify screen didn't change while waiting on the confirm card.
            ScreenDump postConfirm = s.readAll();
            if (postConfirm == null || !after.pkg.equals(postConfirm.pkg) || !after.text.equals(postConfirm.text)) {
                return "the screen changed, read it again";
            }
        }
        if (loop.stopped()) return "Stopped";
        return s.tapAt(out.x, out.y);
    }

    /** The run ended with an answer: off the status line; outside the chat, the answer on a card. */
    static void finishTurn(String answer) {
        PhoneControlService s = PhoneControlService.live;
        boolean spoken = asked;
        asked = false;
        if (s == null) return;
        if (!loop.used() && !spoken) {
            s.hideStatus();
            return;
        }
        if (s.chatInFront()) {
            s.hideStatus();
            s.voice.close();
        } else {
            s.showAnswer(answer);
            s.voice.next("");
        }
    }

    // ── Direct commands: no model ────────────────────────────────────────

    /** The chat's way to take a line spoken over another app; it answers false when it cannot (busy, Canvas on). */
    private static volatile java.util.function.Function<String, Boolean> chat;
    private static volatile boolean asked;
    private static final long FIND_MS = 3000;
    private static final int MAX_SCROLLS = 6;

    /** "Draw it in my Instagram story": the drawing's strokes traced in a new story (StoryCopy). */
    static boolean copyToStory(android.content.Context c, String strokes, boolean modelLoaded) {
        return StoryCopy.start(c, strokes, modelLoaded);
    }

    static void attach(java.util.function.Function<String, Boolean> takesLine) {
        chat = takesLine;
        // A line said while the chat was closed (Android ends it in the background): taken once it is up again.
        String w = waiting;
        if (takesLine != null && w != null) {
            waiting = null;
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                java.util.function.Function<String, Boolean> f = chat;
                if (f == null || !f.apply(w)) android.util.Log.i("LF-CTL", "a waiting line was not taken");
            }, 1500);
        }
    }

    /** A line for the chat while it was not running; given to it when it attaches. */
    private static volatile String waiting;

    /** Back in the chat: its own microphone button listens there. */
    /** The recognizer's other guesses for the line being run (ControlVoice), newest line only. */
    static volatile java.util.List<String> heardAlso = java.util.Collections.emptyList();

    static void chatShown() {
        PhoneControlService s = PhoneControlService.live;
        if (s != null && s.voice != null) s.voice.close();
        // "go back" into the chat: the command's own end can come a moment after this and start the floating mic again,
        // which then holds the microphone so the chat's Mic does nothing (a tester, Fold8, 18 Dec 2026). Close it again.
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            PhoneControlService t = PhoneControlService.live;
            if (t != null && t.voice != null && t.chatInFront()) t.voice.close();
        }, 800);
    }

    /** A spoken line that is no direct command goes to the model, as if typed in the chat. */
    static boolean ask(String line) {
        java.util.function.Function<String, Boolean> f = chat;
        asked = true;
        // Said over another app: the model hears where. "Make a story" in Instagram is an Instagram story, not one to
        // write (a tester, Fold8, 18 Dec 2026). The app's name only, never what is on its screen.
        PhoneControlService s = PhoneControlService.live;
        String pkg = s == null ? "" : s.front();
        // "draw a whale" said over Chrome is drawn on our Canvas, so the chat comes to the front to show it, and the
        // line goes without the app's name (a reviewer's replay, 19 Dec 2026: "In Chrome: draw a whale" was no drawing).
        boolean drawing = Sketch.subject(line) != null;
        // Over an app with its own pen (an Instagram story), "draw a cat" is drawn there with the draw step, not on our
        // Canvas (a tester's Instagram demo, 19 Dec 2026).
        if (drawing && s != null && !pkg.isEmpty() && !pkg.equals(s.getPackageName())) {
            String app = s.appName(pkg);
            if (app != null && Sketch.inOtherApp("in " + app)) drawing = false;
        }
        if (drawing && s != null && !s.chatInFront()) {
            try {
                s.startActivity(new android.content.Intent(s, ChatActivity.class).addFlags(
                        android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            } catch (RuntimeException ignored) {
                // drawn all the same; it shows when the chat is opened
            }
        }
        if (!drawing && s != null && !pkg.isEmpty() && !pkg.equals(s.getPackageName()) && !line.matches("(?is)^in [^,:]{1,30}[,:].*")) {
            String app = s.appName(pkg);
            // "(open now)": Qwen4 opened Instagram again first, a step of about 25 s for nothing (19 Dec 2026).
            if (app != null && !app.isEmpty()) line = "In " + app + " (open now): " + line;
        }
        if (f != null && f.apply(line)) return true;
        // The chat is not running (Android ended it in the background, or the app was just updated): it is opened
        // with the line, and the model goes back to the app itself. Before, the line was lost without a word
        // (19 Dec 2026, the Instagram demo).
        if (f == null && s != null) {
            waiting = line.replace(" (open now): ", ": ");
            android.util.Log.i("LF-CTL", "chat not running: opening it for the line");
            try {
                s.startActivity(new android.content.Intent(s, ChatActivity.class).addFlags(
                        android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                return true;
            } catch (RuntimeException x) {
                waiting = null;
            }
        }
        asked = false;
        return false;
    }

    /**
     * Carries out a plain command ("open Settings and tap Battery") without the model. False at once when the line is
     * not one, or phone control is off. Otherwise {@code done} is called off the main thread with what was done, or with
     * null when nothing was done and the model should have the line.
     */
    static long settleMs(Context c, String partial) {
        if (!enabled(c) || !serviceOn()) return 0;
        // "open what" is "open WhatsApp" cut short: a line opening an app this phone does not have waits for the rest
        // (a tester, Fold8, 18 Dec 2026: "open whatsapp now gives open what").
        java.util.List<DirectCommand> steps = DirectCommand.parse(partial);
        PhoneControlService s = PhoneControlService.live;
        if (!steps.isEmpty() && steps.get(steps.size() - 1).action.equals("open_app") && s != null
                && !s.knowsApp(steps.get(steps.size() - 1).value)) return 0;
        return DirectCommand.settleMs(partial);
    }

    /** Tells the recognizer which commands may come, and asks for its next best guesses too. */
    static void expect(Context c, android.content.Intent i) {
        if (!enabled(c) || !serviceOn()) return;
        i.putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            i.putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_BIASING_STRINGS,
                    new java.util.ArrayList<>(java.util.Arrays.asList(DirectCommand.PHRASES)));
        }
    }

    /** The line that was said, out of the recognizer's guesses. */
    static String pick(Context c, java.util.List<String> guesses) {
        return enabled(c) && serviceOn() ? DirectCommand.pick(guesses) : guesses.get(0).trim();
    }

    /** A plain command while only Android's own switch is missing: the chat says so instead of asking the model. */
    static boolean needsSetup(Context c, String line, java.util.function.Predicate<String> installed) {
        if (!enabled(c) || serviceOn()) return false;
        java.util.List<DirectCommand> steps = DirectCommand.parse(line);
        if (steps.isEmpty()) return false;
        DirectCommand d = steps.get(0);
        return d.action.equals("home") || (d.action.equals("open_app") && installed.test(d.value))
                // "What time is it?", "what's 12 times 7?": the model answers those without the switch.
                || (d.action.equals("quick") && !d.value.startsWith("calc:") && !d.value.startsWith("read:"));
    }

    static boolean direct(Context c, String line, boolean chatInFront, Consumer<String> done) {
        java.util.List<DirectCommand> parsed = DirectCommand.parse(line);
        PhoneControlService s = PhoneControlService.live;
        if (s == null || !enabled(c)) return false;
        if (parsed.isEmpty() && !chatInFront && !line.trim().toLowerCase(java.util.Locale.ROOT).startsWith("type ")) {
            ScreenDump front = s.readAll();
            parsed = DirectCommand.heardAsTap(line, front);
            // "tap search" came as "top surge", with "top search" further down in the guesses: the one that is on the screen counts.
            for (String g : heardAlso) if (parsed.isEmpty() && g != null) parsed = DirectCommand.heardAsTap(g, front);
            if (parsed.isEmpty()) parsed = DirectCommand.makeOnScreen(line, front);
        }
        final java.util.List<DirectCommand> read = parsed;
        if (read.isEmpty()) return false;
        // "search the web for rain" typed in the chat is a question when the model can search, else it opens the browser.
        boolean browser = read.get(0).action.equals("web_search") && WebSearch.key(c) == null;
        if (chatInFront && !read.get(0).fromChat() && !browser) return false;
        beginTurn();
        new Thread(() -> {
            long began = android.os.SystemClock.elapsedRealtime();
            java.util.List<DirectCommand> again = DirectCommand.misheard(line);
            boolean second = !again.isEmpty() && read.get(0).action.equals("open_app") && !s.knowsApp(read.get(0).value)
                    && s.knowsApp(again.get(0).value);
            java.util.List<DirectCommand> steps = second ? again : read;
            String did = runDirect(s, steps);
            // What each step reported, with quoted words (names, what was typed) taken out: enough to see where a run
            // stopped without reading the user's apps (a tester's WhatsApp test, 18 Dec 2026).
            if (did != null) {
                for (String r : did.split("\n")) {
                    String kind = r.startsWith("▸") ? "done" : r.startsWith("⚠️") ? "problem" : r.startsWith("✋") ? "said no" : r.startsWith("⏹") ? "stopped" : "other";
                    String plain = r.replaceAll("\"[^\"]*\"", "\"…\"").replaceAll("(?i)(Searching for|Typing|Opening|Tapping|Pressing and holding) .*", "$1 …");
                    android.util.Log.i("LF-CTL", "direct result " + kind + ": " + (plain.length() > 60 ? plain.substring(0, 60) : plain));
                }
            }
            // The kinds of steps and the time only: never the words.
            StringBuilder kinds = new StringBuilder();
            for (DirectCommand d : steps) kinds.append(kinds.length() > 0 ? "," : "").append(d.action);
            // The app in front by package name, for a reviewer's routing check; never what is on its screen.
            android.util.Log.i("LF-CTL", "direct " + kinds + (second ? " (misheard)" : "") + (did == null ? " -> model" : "") + " in " + s.front() + ", "
                    + (android.os.SystemClock.elapsedRealtime() - began) + " ms");
            if (did == null) s.hideStatus();
            else if (s.chatInFront()) { s.hideStatus(); s.voice.close(); }
            else { s.hideStatus(); s.voice.next(did.contains("⚠️") || did.contains("✋") ? did.substring(did.lastIndexOf('\n') + 1) : ""); }
            done.accept(did);
        }, "phone-direct").start();
        return true;
    }

    /** What was done, a line each; null when the first step cannot be done directly. */
    /** "tap the shutter", as "take a photo" says it: a camera's shutter may ignore an accessibility click. */
    static boolean shutter(DirectCommand d) {
        return d.action.equals("tap") && d.value.equalsIgnoreCase("shutter");
    }

    /** A shutter without a name (DirectCommand.bareShutter), as find gives its matches. */
    private static java.util.List<Integer> bareShutter(PhoneControlService s, ScreenDump d) {
        int[] screen = s.screenSize();
        int id = DirectCommand.bareShutter(d, screen[0], screen[1]);
        return id == 0 ? java.util.Collections.<Integer>emptyList() : java.util.Collections.singletonList(id);
    }

    private static String runDirect(PhoneControlService s, java.util.List<DirectCommand> steps) {
        StringBuilder out = new StringBuilder();
        for (int k = 0; k < steps.size(); k++) {
            DirectCommand d = steps.get(k);
            String bad = null;
            java.util.Map<String, String> args = new java.util.HashMap<>();
            ScreenDump now = null;
            // "send it", "tap your story" with a story being made: to post it, its card as always. It searched Instagram
            // for "send" (28 Dec 2026).
            if (d.action.equals("tap") && d.value.matches("(?i)send|share|post|(?:your|my) story") && StoryShare.editing(s)) d = new DirectCommand("story", "post");
            if (d.action.equals("story")) {
                boolean shot = d.value.endsWith("screenshot"), post = d.value.startsWith("post");
                // "post it" with no story being made is not about Instagram: the line stays the model's.
                if (!shot && !StoryShare.editing(s)) return k == 0 ? null : line(out, "⚠️ There is no story open to post");
                if (!loop.step()) return line(out, "⏹ " + loop.why());
                if (shot && !(post && StoryShare.ready(s))) {
                    String no = StoryShare.open(s);
                    if (loop.stopped()) return line(out, "⏹ Stopped");
                    if (no != null) return line(out, "⚠️ " + no);
                    line(out, "▸ Your screenshot is in a new story");
                }
                if (post) {
                    String did = StoryShare.post(s);
                    line(out, did);
                    if (!did.startsWith("▸")) return out.toString();
                }
                continue;
            }
            if (d.action.equals("type")) {
                String wrote = StoryShare.type(s, d.value);
                if (loop.stopped()) return line(out, "⏹ Stopped");
                if (wrote != null) {
                    line(out, wrote.isEmpty() ? "▸ Wrote it on your story" : "⚠️ " + wrote);
                    if (!wrote.isEmpty()) return out.toString();
                    continue;
                }
            }
            switch (d.action) {
                case "open_app":
                    if (!s.knowsApp(d.value)) bad = "No app called \"" + d.value + "\" here";
                    args.put("name", d.value);
                    break;
                case "scroll":
                    args.put("direction", d.value);
                    break;
                case "tap": case "long_press": case "type": {
                    // After another step the next screen may still be opening: look for up to three seconds. Once the
                    // screen stays the same without the words on it, they may be further down: scroll, a few times.
                    long until = android.os.SystemClock.elapsedRealtime() + (k == 0 ? 0 : FIND_MS);
                    java.util.List<Integer> found;
                    String before = null;
                    int scrolls = 0;
                    for (int look = 0; ; look++) {
                        if (look > 0) s.forgetScreen();
                        now = s.readAll();
                        if (d.action.equals("type")) {
                            int f = DirectCommand.field(now);
                            found = f == 0 ? java.util.Collections.emptyList() : java.util.Collections.singletonList(f);
                        } else found = DirectCommand.find(now, d.value);
                        if (!found.isEmpty() || loop.stopped()) break;
                        boolean still = now != null && !now.ids.isEmpty() && now.text.equals(before);
                        before = now == null ? null : now.text;
                        // A camera shows its shutter only once it has started, and there is nothing to scroll to.
                        if (still && !d.action.equals("type") && !shutter(d)) {
                            if (scrolls == MAX_SCROLLS || !s.further()) break;
                            scrolls++;
                            s.status("Looking for " + (d.value.startsWith("#") ? "it" : d.value));
                            until = android.os.SystemClock.elapsedRealtime() + FIND_MS;
                        } else if (android.os.SystemClock.elapsedRealtime() >= until + (d.action.equals("type") ? 0 : FIND_MS)) {
                            break;   // a page that never stands still, or none at all
                        }
                        PhoneControlService.sleep(120);
                    }
                    // Speech's other guesses for the same line, tried against this screen: "tap ki heart" first, "tap Kim
                    // Hart" second (a review, 18 Dec 2026).
                    if (found.isEmpty() && (d.action.equals("tap") || d.action.equals("long_press")) && steps.size() == 1) {
                        for (String g : heardAlso) {
                            java.util.List<DirectCommand> other = DirectCommand.parse(g);
                            if (other.size() != 1 || !other.get(0).action.equals(d.action)) continue;
                            java.util.List<Integer> alt = DirectCommand.find(now, other.get(0).value);
                            if (alt.size() == 1) { found = alt; android.util.Log.i("LF-CTL", "tap found by another guess"); break; }
                        }
                    }
                    // In a messaging app the name is often not on this screen: WhatsApp reopens in the last chat, and a
                    // contact can be far down the list. Out of a chat to the list, search for the first name, then tap the
                    // name among the results (a tester, Fold8, 19 Dec 2026: "tap Kim" in WhatsApp found nothing).
                    if (found.isEmpty() && d.action.equals("tap") && steps.size() == 1 && now != null
                            && SensitiveAction.messagingPackage(now.pkg) && !d.value.startsWith("#")) {
                        ScreenDump via = findBySearch(s, now, d.value, out);
                        if (loop.stopped()) return line(out, "⏹ Stopped");
                        if (via != null) {
                            now = via;
                            found = DirectCommand.find(now, d.value);
                            android.util.Log.i("LF-CTL", "tap by search: " + found.size() + " found");
                        }
                    }
                    // REDMAGIC's camera gives its shutter no words: after "take a photo" has opened the camera, and only when no
                    // named shutter came, the button at the shutter's place is taken (25 Dec 2026).
                    boolean bare = false;
                    if (found.isEmpty() && shutter(d) && k > 0 && steps.get(k - 1).toString().equals("open_app:camera") && !loop.stopped()) {
                        found = bareShutter(s, now);
                        bare = !found.isEmpty();
                    }
                    // The camera's shutter: a press right as the camera opened was taken as done and saved no photo
                    // (a tester, Fold8, 19 Dec 2026). Wait until the button is enabled and has stayed in place for two
                    // readings, then it is pressed with a touch on its spot (below), as a finger would.
                    if (shutter(d) && found.size() == 1) {
                        int[] last = null;
                        int stable = 0;
                        long ready = android.os.SystemClock.elapsedRealtime() + 4000;
                        while (!loop.stopped() && stable < 2 && android.os.SystemClock.elapsedRealtime() < ready) {
                            PhoneControlService.sleep(400);
                            ScreenDump again = s.readAll();
                            java.util.List<Integer> f2 = DirectCommand.find(again, d.value);
                            if (bare && f2.isEmpty()) f2 = bareShutter(s, again);
                            if (f2.size() != 1) { stable = 0; last = null; continue; }
                            now = again;
                            found = f2;
                            ScreenNode n = now.node(found.get(0));
                            int[] at = n == null ? null : new int[]{n.left, n.top, n.right, n.bottom};
                            stable = n != null && n.enabled && java.util.Arrays.equals(at, last) ? stable + 1 : 0;
                            last = at;
                        }
                        if (loop.stopped()) return line(out, "⏹ Stopped");
                        ScreenNode n = now == null ? null : now.node(found.get(0));
                        // A camera's own button labels only ("Take picture"), never anything else on the screen.
                        if (n != null && now.pkg != null && now.pkg.contains("camera"))
                            android.util.Log.i("LF-CTL", "shutter: \"" + n.ownLabel() + "\" " + n.cls.replaceAll(".*\\.", "")
                                    + (n.enabled ? "" : " disabled") + (stable >= 2 ? ", steady" : ", not steady after 4 s"));
                        // Without a name only its place speaks for it, so that has to hold still.
                        if (bare && stable < 2) found = java.util.Collections.emptyList();
                    }
                    if (found.size() == 1) args.put("id", String.valueOf(found.get(0)));
                    else if (d.action.equals("type")) bad = "I can't tell which text field you mean. Tap it first";
                    else if (found.isEmpty() && now != null && SensitiveAction.messagingPackage(now.pkg) && DirectCommand.searchTarget(now) != 0)
                        bad = "I can't see \"" + d.value + "\" here. Say \"search for " + d.value.split(" ")[0] + "\"";
                    else if (found.isEmpty() && d.value.startsWith(DirectCommand.PICTURE)) bad = "I can't find a picture to tap here. Say \"open the first link\"";
                    else if (found.isEmpty() && d.value.startsWith(DirectCommand.RESULT)) bad = "I can't tell the results apart on this page. Say \"tap\" and words from the title";
                    else bad = found.isEmpty() ? "I can't see \"" + d.value + "\" on this screen"
                            : "There are " + found.size() + " of \"" + d.value + "\" on this screen";
                    if (bad != null && !d.action.equals("type")) android.util.Log.i("LF-CTL", "tap not found, " + DirectCommand.nearCounts(now, d.value) + ", " + found.size() + " found");
                    args.put("text", d.value);
                    break;
                }
                default:
                    break;
            }
            if (loop.stopped()) return line(out, "⏹ Stopped");
            if (d.action.equals("scroll") && d.value.matches("top|bottom")) {
                if (!loop.step()) return line(out, "⏹ " + loop.why());
                String dir = d.value.equals("top") ? "up" : "down";
                s.status("Scrolling to the " + d.value);
                String before = null;
                boolean there = false;
                for (int n = 0; n < 15 && !loop.stopped(); n++) {
                    ScreenDump seen = s.readAll();
                    String text = seen == null ? null : seen.text;
                    if (text != null && text.equals(before)) { there = true; break; }   // it no longer moves: there
                    before = text;
                    if (!s.scrollOnce(dir)) { there = true; break; }
                    PhoneControlService.sleep(250);
                }
                if (loop.stopped()) return line(out, "⏹ Stopped");
                // Said only when it got there: a long feed or a page with a clock on it never stands still.
                line(out, there ? "▸ Scrolled to the " + d.value : "▸ Scrolled " + dir + " 15 pages; the " + d.value + " is further still");
                if (k + 1 < steps.size()) settle(s, "");
                continue;
            }
            if (d.action.equals("quick")) {
                if (!loop.step()) return line(out, "⏹ " + loop.why());
                // Tier 1 of Chuteless: Android answers or flips it, the model never sees the line.
                String done;
                if (d.value.startsWith("calc:")) done = "▸ " + QuickAction.shown(d.value);
                else if (d.value.startsWith("read:")) done = "▸ " + s.answer(d.value.substring(5));
                else if (d.value.startsWith("switch:")) done = flip(s, d.value.substring(7));
                else if (d.value.equals("timer:stop")) done = stopTimer(s);
                else {
                    if (d.value.equals("screenshot")) {
                        // Our own line is off the screen first; the copy is for "post a story of the screenshot".
                        s.hideStatus();
                        s.micShown(false, 0);
                        PhoneControlService.sleep(350);
                        StoryShare.keep(s);
                        s.micShown(true, 1000);   // after Android's own screenshot below
                    }
                    String no = s.quick(d.value);
                    done = no == null ? "▸ " + QuickAction.shown(d.value) : "⚠️ " + no;
                }
                line(out, done);
                // "pause and go home": the steps after it run too; they were dropped (review, 19 Dec 2026).
                if (!done.startsWith("▸") || k + 1 >= steps.size()) return out.toString();
                PhoneControlService.sleep(300);
                continue;
            }
            if (d.action.equals("open_url")) {
                // Only from the user's own words: a page or a message must not be able to make the model open an address.
                if (!loop.step()) return line(out, "⏹ " + loop.why());
                String where = d.value.substring("https://".length()), shown = DirectCommand.shownUrl(d.value);
                s.status(shown);
                String no = s.openUrl(d.value, k > 0 && steps.get(k - 1).action.equals("open_app"));
                line(out, no == null ? "▸ " + shown : "⚠️ " + where + ": " + no);
                if (no != null) return out.toString();
                for (int i = 0; i < 25 && s.chatInFront() && !loop.stopped(); i++) PhoneControlService.sleep(100);
                if (k + 1 < steps.size()) settle(s, "");
                continue;
            }
            if (d.action.equals("search") || d.action.equals("web_search")) {
                // The user's own words again, never the model's: what is looked up leaves the phone.
                String url = "https://www.google.com/search?q=" + android.net.Uri.encode(d.value);
                ScreenDump at = d.action.equals("search") ? s.readAll() : null;
                if (at != null && PhoneControlService.GOOGLE.equals(at.pkg)) {
                    // The Google app takes a whole search; typed into its box, the words waited for Enter (28 Dec 2026).
                    if (!loop.step()) return line(out, "⏹ " + loop.why());
                    s.status("Searching for " + d.value);
                    if (s.googleSearch(d.value) == null) return line(out, "▸ Searching for " + d.value);
                }
                if (d.action.equals("search") && !s.opensHere(url)) {
                    // Not a browser: the app's own search, its search box and then the words.
                    String inApp = searchInApp(s, d.value, out);
                    if (inApp != null) return inApp;
                    return k == 0 ? null : line(out, "⚠️ I can't find a search box here. Say \"search the web for " + d.value + "\"");
                }
                if (!loop.step()) return line(out, "⏹ " + loop.why());
                s.status("Searching for " + d.value);
                String no = s.openUrl(url, true);
                return line(out, no == null ? "▸ Searching for " + d.value : "⚠️ " + no);
            }
            // "tap X" said plainly and X is not there: say so. The model turned such a line into a story (a reviewer's rule,
            // 18 Dec 2026): an explicit tap never becomes chat. "type" with no field still goes to the model.
            boolean explicit = d.action.equals("tap") || d.action.equals("long_press");
            if (bad != null) return k == 0 && !explicit ? null : line(out, "⚠️ " + bad);
            if (!loop.step()) return line(out, "⏹ " + loop.why());
            PhonePlan p = PhonePlan.plan(d.action, args, now);
            if (p.kind == PhonePlan.Kind.REFUSE) return line(out, "⚠️ Not done: " + p.reason);
            s.status(p.line);
            if (p.kind == PhonePlan.Kind.CONFIRM) {
                s.status("Waiting for your OK: " + p.line);
                if (!s.confirm(p.question(now == null ? "" : s.appName(now.pkg)), loop)) {
                    return line(out, loop.stopped() ? "⏹ Stopped" : "✋ Not done, you said no: " + p.line);
                }
                String moved = p.changedSince(s.readAll());
                if (moved != null) return line(out, "⚠️ Not done: " + moved);
            }
            if (loop.stopped()) return line(out, "⏹ Stopped");
            ScreenDump old = k + 1 < steps.size() ? s.readAll() : null;
            int[] spot = d.action.equals("tap") && now != null && p.node != null ? DirectCommand.spot(d.value, p.node) : null;
            // A button on a web page ("Reject all" on a recipe site's cookie question) ignored the accessibility click as well.
            // Not a wide row: its middle can be beside the words. A wide button ("Show more" on Google) takes a finger anywhere.
            if (spot == null && d.action.equals("tap") && now != null && p.node != null && ("com.android.chrome".equals(now.pkg) || PhoneControlService.GOOGLE.equals(now.pkg))
                    && (p.node.right - p.node.left < 900 || p.node.cls.endsWith("Button")) && p.node.bottom - p.node.top >= 20)
                spot = new int[] {(p.node.left + p.node.right) / 2, (p.node.top + p.node.bottom) / 2};
            if (spot != null) {
                // Our own status line and bubble must not be under the finger.
                s.hideStatus();
                s.micShown(false, 0);
                s.micShown(true, 700);
                PhoneControlService.sleep(250);
            }
            String failed = spot != null ? s.tapAt(spot[0], spot[1]) : shutter(d) ? s.touch(p) : s.perform(p);
            line(out, failed == null ? "▸ " + p.line : "⚠️ " + p.line + ": " + failed);
            if (failed != null) return out.toString();
            if (d.action.equals("open_app") || d.action.equals("home")) {
                // Until LocalFrontier is off the screen, so that the next step reads the new app.
                for (int i = 0; i < 25 && s.chatInFront() && !loop.stopped(); i++) PhoneControlService.sleep(100);
            }
            if (k + 1 < steps.size()) settle(s, old == null ? "" : old.text);
        }
        return out.toString();
    }

    /**
     * A name that is not on a messaging app's screen: leave the open chat (Back, at most twice, only while a message box
     * shows and never out of the app), search for the first name, and wait for it to show. The screen then, or null
     * when there was no way to search.
     */
    private static ScreenDump findBySearch(PhoneControlService s, ScreenDump now, String name, StringBuilder out) {
        String pkg = now.pkg;
        for (int b = 0; b < 2 && DirectCommand.searchTarget(now) == 0 && DirectCommand.field(now) != 0 && !loop.stopped(); b++) {
            if (!loop.step()) return null;
            s.status("Going to the chats list to find " + name);
            String no = planned(s, "back", new java.util.HashMap<String, String>(), now);
            if (no != null) return null;
            settle(s, now.text);
            now = s.readAll();
            if (now == null || !pkg.equals(now.pkg)) return null;
        }
        if (DirectCommand.searchTarget(now) == 0 || loop.stopped()) return null;
        String first = name.split(" ")[0];
        String said = searchInApp(s, first, new StringBuilder());
        if (said == null || !said.startsWith("▸")) return null;
        line(out, "▸ Searched for " + first);
        long until = android.os.SystemClock.elapsedRealtime() + FIND_MS;
        ScreenDump seen = s.readAll();
        while (!loop.stopped() && android.os.SystemClock.elapsedRealtime() < until
                && (seen == null || DirectCommand.find(seen, name).isEmpty())) {
            PhoneControlService.sleep(150);
            seen = s.readAll();
        }
        return seen;
    }

    /** Search inside the app in front: tap its search button if the box is not open, then type. Null when it has none. */
    private static String searchInApp(PhoneControlService s, String words, StringBuilder out) {
        ScreenDump now = s.readAll();
        int id = DirectCommand.searchTarget(now);
        if (id == 0) return null;
        if (!loop.step()) return line(out, "⏹ " + loop.why());
        s.status("Searching for " + words);
        if (!now.node(id).editable) {
            java.util.Map<String, String> tap = new java.util.HashMap<>();
            tap.put("id", String.valueOf(id));
            String no = planned(s, "tap", tap, now);
            if (no != null) return line(out, no);
            settle(s, now.text);
            now = s.readAll();
            id = DirectCommand.searchTarget(now);
            if (id == 0 || !now.node(id).editable) id = DirectCommand.field(now);
            if (id == 0) return line(out, "⚠️ I opened search but can't see where to type");
        }
        java.util.Map<String, String> type = new java.util.HashMap<>();
        type.put("id", String.valueOf(id));
        type.put("text", words);
        String no = planned(s, "type", type, now);
        return line(out, no != null ? no : "▸ Searching for " + words);
    }

    /** One step through PhonePlan, confirm card included. Null when done, else the line to show. */
    static String planned(PhoneControlService s, String action, java.util.Map<String, String> args, ScreenDump now) {
        PhonePlan p = PhonePlan.plan(action, args, now);
        if (p.kind == PhonePlan.Kind.REFUSE) return "⚠️ Not done: " + p.reason;
        if (p.kind == PhonePlan.Kind.CONFIRM) {
            s.status("Waiting for your OK: " + p.line);
            if (!s.confirm(p.question(s.appName(now.pkg)), loop)) return loop.stopped() ? "⏹ Stopped" : "✋ Not done, you said no: " + p.line;
            String moved = p.changedSince(s.readAll());
            if (moved != null) return "⚠️ Not done: " + moved;
        }
        if (loop.stopped()) return "⏹ Stopped";
        String failed = s.perform(p);
        return failed == null ? null : "⚠️ " + p.line + ": " + failed;
    }

    /**
     * "wifi:on": opens the switch's own Settings page, finds the switch by its name and taps it only when it is the
     * other way, then reads it again. The tap goes through PhonePlan like every other, confirm card included.
     */
    private static String flip(PhoneControlService s, String what) {
        String[] k = what.split(":");
        String kind = k[0], name = QuickAction.switchName(kind);
        boolean on = k[1].equals("on");
        s.status((on ? "Turning on " : "Turning off ") + name);
        // With Android's "Do Not Disturb access" no Settings page is needed; "off" goes on to the page when another app or the user turned it on.
        if (kind.equals("dnd") && s.dnd(on)) return "▸ " + name + " " + k[1];
        String no = s.openSwitchPage(kind);
        if (no != null) return "⚠️ " + name + ": " + no;
        for (int i = 0; i < 25 && s.chatInFront() && !loop.stopped(); i++) PhoneControlService.sleep(100);
        ScreenDump now = null;
        int id = 0;
        boolean radio = false;
        long until = android.os.SystemClock.elapsedRealtime() + 4000;
        while (!loop.stopped() && android.os.SystemClock.elapsedRealtime() < until) {
            now = s.readAll();
            id = DirectCommand.toggle(now, kind);
            if (id == 0 && kind.equals("dnd")) {
                // Android 15 and later: "Modes" lists Do Not Disturb as a row, and its own page has a button.
                if (DirectCommand.modeButton(now, true) > 0 || DirectCommand.modeButton(now, false) > 0 || DirectCommand.modeRow(now) > 0)
                    return mode(s, on, now, until);
            }
            if (id == 0 && kind.equals("dark")) {
                // Samsung: "Light" and "Dark" are two choices, not one switch.
                java.util.List<Integer> pick = DirectCommand.find(now, on ? "Dark" : "Light");
                if (pick.size() == 1) {
                    id = pick.get(0);
                    radio = true;
                }
            }
            if (id > 0 && kind.equals("dark") && !radio && "dark".equalsIgnoreCase(now.node(id).shown.trim())) {
                // Samsung's "Dark" is one of two choices: a chosen one cannot be tapped off, "Light" turns it off.
                radio = true;
                if (!on) {
                    Boolean dark = DirectCommand.state(now, id);
                    if (Boolean.FALSE.equals(dark)) return "▸ " + name + " is already off";
                    java.util.List<Integer> light = DirectCommand.find(now, "Light");
                    id = light.size() == 1 ? light.get(0) : 0;
                    if (id == 0) return "⚠️ I can't find the Light choice next to Dark";
                } else if (Boolean.TRUE.equals(DirectCommand.state(now, id))) {
                    return "▸ " + name + " is already on";
                }
            }
            if (id > 0) break;
            PhoneControlService.sleep(150);
        }
        if (loop.stopped()) return "⏹ Stopped";
        if (id == 0) {
            android.util.Log.i("LF-CTL", "switch " + kind + ": not found on " + (now == null ? "no screen" : now.pkg));
            return "⚠️ I opened the page but can't find the " + name + " switch on it";
        }
        Boolean was = DirectCommand.state(now, id);
        if (!radio && was != null && was == on) return "▸ " + name + " is already " + k[1];
        // A tap while the page is still sliding in is taken and does nothing: wait until it stands still, then read it again.
        settle(s, "");
        PhoneControlService.sleep(250);
        ScreenDump still = s.readAll();
        int there = pick(still, kind, on, radio);
        if (there > 0 && now.pkg.equals(still.pkg)) {
            now = still;
            id = there;
            was = DirectCommand.state(now, id);
        }
        java.util.Map<String, String> args = new java.util.HashMap<>();
        args.put("id", String.valueOf(id));
        PhonePlan p = PhonePlan.plan("tap", args, now);
        if (p.kind == PhonePlan.Kind.REFUSE) return "⚠️ Not done: " + p.reason;
        if (p.kind == PhonePlan.Kind.CONFIRM) {
            s.status("Waiting for your OK: " + p.line);
            if (!s.confirm(p.question(s.appName(now.pkg)), loop)) return loop.stopped() ? "⏹ Stopped" : "✋ Not done, you said no";
            ScreenDump current = s.readAll();
            if (current == null || !now.pkg.equals(current.pkg) || !now.text.equals(current.text)
                    || current.node(id) == null || !java.util.Objects.equals(was, DirectCommand.state(current, id)))
                return "⚠️ Not done: the settings screen changed after confirmation";
            String moved = p.changedSince(current);
            if (moved != null) return "⚠️ Not done: " + moved;
        }
        if (loop.stopped()) return "⏹ Stopped";
        String failed = s.perform(p);
        // A page that is still opening redraws its switch between the reading and the tap (Fold, 28 Dec 2026): read it again.
        for (int i = 0; i < 5 && failed != null && failed.endsWith("read the screen again") && !loop.stopped(); i++) {
            PhoneControlService.sleep(300);
            ScreenDump again = s.readAll();
            int same = pick(again, kind, on, radio);
            if (same == 0 || !now.pkg.equals(again.pkg)) continue;
            Boolean is = DirectCommand.state(again, same);
            if (!radio && is != null && is == on) return "▸ " + name + " " + k[1];
            args.put("id", String.valueOf(same));
            PhonePlan next = PhonePlan.plan("tap", args, again);
            if (next.kind == PhonePlan.Kind.REFUSE || next.kind == PhonePlan.Kind.CONFIRM) break;   // asked for above, never tapped without it
            now = again;
            failed = s.perform(next);
        }
        if (failed != null) return "⚠️ " + name + ": " + failed;
        settle(s, now.text);
        ScreenDump after = s.readAll();
        // Read once more after a moment, and tapped once more only if it is still the old way and needs no question.
        if (still(after, kind, !on) && DirectCommand.dndBox(after) == 0) {
            PhoneControlService.sleep(800);
            after = s.readAll();
            int same = still(after, kind, !on) && DirectCommand.dndBox(after) == 0 ? pick(after, kind, on, radio) : 0;
            if (same > 0 && !loop.stopped()) {
                args.put("id", String.valueOf(same));
                PhonePlan next = PhonePlan.plan("tap", args, after);
                if (next.kind != PhonePlan.Kind.REFUSE && next.kind != PhonePlan.Kind.CONFIRM) {
                    android.util.Log.i("LF-CTL", "switch " + kind + ": the tap did nothing, once more");
                    String old = after.text;
                    s.perform(next);
                    settle(s, old);
                    after = s.readAll();
                }
            }
        }
        if (kind.equals("dnd") && on && DirectCommand.dndBox(after) > 0) {
            // Samsung asks for how long; "Until I turn it off" is chosen already.
            String box = tapped(s, DirectCommand.dndBox(after), after);
            if (box != null) return box;
            settle(s, after.text);
            after = s.readAll();
        }
        int again = DirectCommand.toggle(after, kind);
        Boolean is = again == 0 ? null : DirectCommand.state(after, again);
        android.util.Log.i("LF-CTL", "switch " + kind + ": " + was + " -> " + is);
        if (is == null) return "▸ Tapped " + name + "; I can't read whether it is " + k[1] + " now";
        return is == on ? "▸ " + name + " " + k[1] : "⚠️ I tapped " + name + ", but it still shows " + (is ? "on" : "off");
    }

    /** The switch to tap: the one named after it, or Samsung's "Dark" or "Light". 0 when it is not there. */
    private static int pick(ScreenDump d, String kind, boolean on, boolean radio) {
        if (!radio) return DirectCommand.toggle(d, kind);
        java.util.List<Integer> two = DirectCommand.find(d, on ? "Dark" : "Light");
        return two.size() == 1 ? two.get(0) : 0;
    }

    /** True when the switch is on screen and shows {@code on}. */
    private static boolean still(ScreenDump d, String kind, boolean on) {
        int id = DirectCommand.toggle(d, kind);
        Boolean is = id == 0 ? null : DirectCommand.state(d, id);
        return is != null && is == on;
    }

    /** Do not disturb on the "Modes" page: its row, then "Turn on now" or "Turn off now", and the button is read again. */
    private static String mode(PhoneControlService s, boolean on, ScreenDump now, long until) {
        String name = QuickAction.switchName("dnd");
        if (DirectCommand.modeButton(now, true) == 0 && DirectCommand.modeButton(now, false) == 0) {
            String no = tapped(s, DirectCommand.modeRow(now), now);
            if (no != null) return no;
            while (!loop.stopped() && android.os.SystemClock.elapsedRealtime() < until + 2000) {
                PhoneControlService.sleep(150);
                now = s.readAll();
                if (DirectCommand.modeButton(now, true) > 0 || DirectCommand.modeButton(now, false) > 0) break;
            }
        }
        if (loop.stopped()) return "⏹ Stopped";
        int go = DirectCommand.modeButton(now, on), other = DirectCommand.modeButton(now, !on);
        if (go == 0) return other > 0 ? "▸ " + name + " is already " + (on ? "on" : "off") : "⚠️ I opened the page but can't find the " + name + " button on it";
        String no = tapped(s, go, now);
        if (no != null) return no;
        for (int i = 0; i < 14 && !loop.stopped(); i++) {
            PhoneControlService.sleep(150);
            ScreenDump seen = s.readAll();
            int box = on ? DirectCommand.dndBox(seen) : 0;
            if (box > 0) {
                String no2 = tapped(s, box, seen);
                if (no2 != null) return no2;
                continue;
            }
            if (seen != null && !seen.pkg.isEmpty() && !seen.pkg.equals(now.pkg) && !s.getPackageName().equals(seen.pkg)) {
                // RedMagic (Android 17, 28 Dec 2026): its own Settings app crashes on the "for how long" box.
                android.util.Log.i("LF-CTL", "switch dnd: the Settings page closed by itself");
                s.askDndAccess();
                return "⚠️ This phone's Settings closed by itself. Turn on LocalFrontier in this list once, then say it again";
            }
            if (DirectCommand.modeButton(seen, !on) > 0) {
                android.util.Log.i("LF-CTL", "switch dnd: button pressed, now " + (on ? "on" : "off"));
                return "▸ " + name + " " + (on ? "on" : "off");
            }
        }
        android.util.Log.i("LF-CTL", "switch dnd: button pressed, no change seen");
        return "⚠️ I tapped " + name + ", but can't read whether it is " + (on ? "on" : "off") + " now";
    }

    /** Ends a ringing timer, or taps the button that ends the running one on the clock app's own page, and reads the page again. */
    private static String stopTimer(PhoneControlService s) {
        s.status("Stopping the timer");
        s.quick("timer:stop");   // the ringing ones; Android leaves a running one alone, and some clock apps do not know it
        PhoneControlService.sleep(400);
        String no = s.quick("timer:show");
        if (no != null) return "⚠️ " + no;
        ScreenDump now = null;
        int id = 0;
        long until = android.os.SystemClock.elapsedRealtime() + 3000;
        boolean tip = false;
        while (id == 0 && !loop.stopped() && android.os.SystemClock.elapsedRealtime() < until) {
            PhoneControlService.sleep(200);
            now = s.readAll();
            id = DirectCommand.timerButton(now);
            int known = id == 0 && !tip ? DirectCommand.clockTip(now) : 0;
            if (known > 0) {
                tip = true;
                no = clockTap(s, known, now);
                if (no != null) return no;
                until = android.os.SystemClock.elapsedRealtime() + 3000;
            }
        }
        if (loop.stopped()) return "⏹ Stopped";
        if (id == 0) return "⚠️ I opened your timers, but can't find one timer to stop";
        no = clockTap(s, id, now);
        if (no != null) return no;
        settle(s, now.text);
        boolean gone = DirectCommand.timerButton(s.readAll()) == 0;
        android.util.Log.i("LF-CTL", "timer: button pressed, " + (gone ? "gone" : "still there"));
        return gone ? "▸ Timer stopped" : "⚠️ I tapped the button, but a timer still shows";
    }

    /**
     * The tip or the timer's own button in a clock app, after "cancel the timer". No card there: it asked about "reset", which
     * is what was just said, and about the tip's word "dial" (RedMagic, 28 Dec 2026). In any other app the card stays.
     */
    private static String clockTap(PhoneControlService s, int id, ScreenDump now) {
        if (!now.pkg.contains("clock")) return tapped(s, id, now);
        java.util.Map<String, String> args = new java.util.HashMap<>();
        args.put("id", String.valueOf(id));
        PhonePlan p = PhonePlan.plan("tap", args, now);
        if (p.kind == PhonePlan.Kind.REFUSE) return "⚠️ Not done: " + p.reason;
        String no = p.changedSince(s.readAll());
        if (no == null) no = s.perform(p);
        return no == null ? null : "⚠️ " + no;
    }

    /** One tap on a Settings page, through PhonePlan and its confirm card. Null when done. */
    private static String tapped(PhoneControlService s, int id, ScreenDump now) {
        java.util.Map<String, String> args = new java.util.HashMap<>();
        args.put("id", String.valueOf(id));
        return planned(s, "tap", args, now);
    }

    /** Until the screen has changed from {@code old} (0.8 s at most) and then stands still (2 s at most in all). */
    private static void settle(PhoneControlService s, String old) {
        long start = android.os.SystemClock.elapsedRealtime(), t = 0;
        String last = null;
        while (t < 2000 && !loop.stopped()) {
            PhoneControlService.sleep(100);
            ScreenDump d = s.readAll();
            String now = d == null || d.ids.isEmpty() ? null : d.text;
            t = android.os.SystemClock.elapsedRealtime() - start;
            if (now != null && now.equals(last) && (!now.equals(old) || t > 800)) return;
            last = now;
        }
    }

    private static String line(StringBuilder out, String s) {
        return out.append(out.length() > 0 ? "\n" : "").append(s).toString();
    }

    /** The one-screen explanation, with the button to Android's Accessibility settings. */
    /** Only the switch that is missing, after a command that needs it; showSetup has the whole story. */
    static void askSwitch(Activity a) {
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("One switch is missing")
                .setMessage("Android lets an app tap and scroll for you only after you allow it yourself:\n\n"
                        + "1. Tap Open settings.\n2. Tap Installed apps, then LocalFrontier phone control.\n3. Turn it on, "
                        + "come back and say it again.\n\nIs it grey, or does Android say \"Restricted setting\"? Tap App info, "
                        + "then the three dots at the top, then Allow restricted settings.")
                .setPositiveButton("Open settings", (d, w) -> openAccessibility(a))
                .setNeutralButton("App info", (d, w) -> {
                    try {
                        a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.fromParts("package", a.getPackageName(), null)));
                    } catch (ActivityNotFoundException e) {
                        a.startActivity(new Intent(Settings.ACTION_SETTINGS));
                    }
                })
                .setNegativeButton("Not now", null)
                .show();
    }

    private static void openAccessibility(Activity a) {
        try {
            a.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (ActivityNotFoundException e) {
            a.startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    static void showSetup(Activity a) {
        a.startActivity(new Intent(a, RemoteSetupActivity.class));
    }

    static String setupStatusSubtitle(Context c) {
        boolean mic = c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
        android.os.PowerManager pm = c.getSystemService(android.os.PowerManager.class);
        boolean bg = pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
        return RemoteSetupCore.settingsStatus(enabled(c), serviceOn(), mic, bg).subtitle;
    }

    static String setupStatusBadge(Context c) {
        boolean mic = c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
        android.os.PowerManager pm = c.getSystemService(android.os.PowerManager.class);
        boolean bg = pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
        return RemoteSetupCore.settingsStatus(enabled(c), serviceOn(), mic, bg).badge;
    }

    static void showAbout(Activity a) {
        String state = serviceOn() ? "The phone control service is ON in Android's Accessibility settings."
                : "The phone control service is OFF. Turn it on in Accessibility settings to use this. If Android says "
                + "\"Restricted setting\": Settings → Apps → LocalFrontier Control → the three dots → Allow restricted settings, "
                + "then turn it on.";
        String text = "The model on this phone can read what is on the screen and tap, type, scroll and open apps for "
                + "you. Try: \"What is my battery level?\"\n\n"
                + "• Everything stays on the phone: the screen text goes only to the model running here.\n"
                + "• When the words on a button look like sending, calling, paying, deleting, installing, allowing, "
                + "changing a security setting or submitting a form, a card shows the exact action and nothing happens "
                + "until you tap Do it.\n"
                + "• It goes by those words, so it can miss one, above all with swipes and pictures. Keep an eye on it.\n"
                + "• It never types into password fields.\n"
                + "• Bank apps may refuse to open while the accessibility service is on. Turn it off there, then open the bank again.\n"
                + "• At most 15 steps per question. A Stop button stays on screen while it works, and saying \"stop\" does the same.\n"
                + "• Plain commands work at once, without the model: open, tap, type, scroll, back, home, search the web, "
                + "timers and alarms, flashlight, volume, notifications, screenshot. After one, the "
                + "microphone button listens for the next for 12 seconds. × puts it away.\n\n"
                + "Android lets an app do this only through an accessibility service, which you turn on yourself: "
                + "Accessibility → Installed apps (or Downloaded apps) → LocalFrontier phone control. LocalFrontier "
                + "never turns it on, and you can turn it off there at any time. Start a new chat after turning it on.\n\n"
                + state;
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Control my phone")
                .setMessage(text)
                .setPositiveButton("Open Accessibility settings", (d, w) -> openAccessibility(a))
                .setNegativeButton("Close", null)
                .show();
    }
}
