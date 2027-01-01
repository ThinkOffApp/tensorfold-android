package com.thinkoff.tensorfold;

import java.util.Locale;
import java.util.Map;

/**
 * What one phone tool call will do, checked before anything happens: the arguments, the node it names on the last
 * screen, the password rule (never type into a password field), and the confirm gate (SensitiveAction). Plain Java,
 * so the rules are tested off the phone; PhoneControlService carries the plan out.
 */
final class PhonePlan {
    enum Kind { DO, CONFIRM, REFUSE }

    static final String[] TOOLS = {"read_screen", "open_app", "tap", "tap_visual", "long_press", "type", "scroll", "back", "home", "wait", "draw"};

    final Kind kind;
    final String action;
    final ScreenNode node;
    /** The short line in the chat and on the overlay: "Tapping Battery". */
    final String line;
    /** Why it asks, or why it is refused. */
    final String reason;
    /** type: the text; scroll: the direction; open_app: the app name. */
    final String value;
    /** wait: milliseconds. */
    final int ms;
    /** scroll: the whole screen rather than one list. */
    final boolean screen;

    private PhonePlan(Kind kind, String action, ScreenNode node, String line, String reason, String value, int ms, boolean screen) {
        this.kind = kind;
        this.action = action;
        this.node = node;
        this.line = line;
        this.reason = reason;
        this.value = value;
        this.ms = ms;
        this.screen = screen;
    }

    static boolean isTool(String name) {
        for (String t : TOOLS) if (t.equals(name)) return true;
        return false;
    }

    private static PhonePlan refuse(String action, String why) {
        return new PhonePlan(Kind.REFUSE, action, null, "", why, "", 0, false);
    }

    private static String arg(Map<String, String> args, String name) {
        String v = args == null ? null : args.get(name);
        return v == null ? "" : v.trim();
    }

    /** How a node is named in a step line: its words, else its resource id, else its number. */
    static String name(ScreenNode n, int id) {
        String s = n.shown.isEmpty() ? n.ownLabel() : n.shown;
        if (s.isEmpty() && !n.viewId.isEmpty()) s = n.viewId;
        if (s.isEmpty()) s = "[" + id + "]";
        int dot = s.indexOf(" · ");
        if (dot > 0) s = s.substring(0, dot);
        return s.length() > 40 ? s.substring(0, 39).trim() + "…" : s;
    }

    /**
     * @param last the screen the model last read (its ids); null before any read
     */
    static PhonePlan plan(String action, Map<String, String> args, ScreenDump last) {
        if (!isTool(action)) return refuse(action, "there is no phone tool " + action);
        switch (action) {
            case "read_screen":
                return done(action, null, "Reading the screen", "", 0, false, last);
            case "back":
                return done(action, null, "Going back", "", 0, false, last);
            case "home":
                return done(action, null, "Going to the home screen", "", 0, false, last);
            case "wait": {
                int ms = 1000;
                String v = arg(args, "ms");
                if (!v.isEmpty()) {
                    try {
                        ms = (int) Math.round(Double.parseDouble(v));
                    } catch (NumberFormatException e) {
                        return refuse(action, "wait needs ms as a number");
                    }
                }
                ms = Math.max(100, Math.min(5000, ms));
                return done(action, null, String.format(Locale.US, "Waiting %.1f s", ms / 1000.0), "", ms, false, last);
            }
            case "draw": {
                // Finger strokes across the middle of the screen. Always asked first: a stroke can land on a button of
                // whatever app is in front.
                String strokes = arg(args, "strokes");
                if (strokes.isEmpty()) strokes = arg(args, "drawing");
                int n = FingerDraw.strokes(strokes).size();
                if (n == 0) return refuse(action, "draw needs strokes like [[0,3,20,50,80,50],[0,3,50,20,50,80]]");
                return new PhonePlan(Kind.CONFIRM, action, null, "Drawing " + n + (n == 1 ? " stroke" : " strokes")
                        + " on the screen", "a drawing moves a finger across the screen and may touch the app's buttons",
                        strokes, 0, false);
            }
            case "open_app": {
                String name = arg(args, "name");
                if (name.isEmpty()) name = arg(args, "package");
                if (name.isEmpty()) return refuse(action, "open_app needs the app's name");
                return done(action, null, "Opening " + name, name, 0, false, last);
            }
            case "tap_visual": {
                String target = arg(args, "target");
                if (target.isEmpty()) target = arg(args, "label");
                if (target.isEmpty()) target = arg(args, "text");
                if (target.isEmpty()) return refuse(action, "tap_visual needs target (what to tap on screen)");
                String blocked = VisionGroundingCore.screenshotRefusal(last);
                if (blocked != null) return refuse(action, blocked);
                String hit = SensitiveAction.match(target, SensitiveAction.ACTION_WORDS);
                if (hit != null) {
                    return new PhonePlan(Kind.CONFIRM, action, null, "Visually tapping " + target,
                            "the target says \"" + hit + "\"", target, 0, false);
                }
                String sec = SensitiveAction.match(target, SensitiveAction.SECURITY_WORDS);
                if (sec != null) {
                    return new PhonePlan(Kind.CONFIRM, action, null, "Visually tapping " + target,
                            "a security setting (\"" + sec + "\")", target, 0, false);
                }
                return new PhonePlan(Kind.DO, action, null, "Visually tapping " + target, "", target, 0, false);
            }
            case "scroll": {
                String dir = arg(args, "direction").toLowerCase(Locale.ROOT);
                if (dir.isEmpty()) dir = "down";
                if (!dir.matches("up|down|left|right")) return refuse(action, "scroll direction is up, down, left or right");
                String target = arg(args, "id");
                if (target.isEmpty() || target.equalsIgnoreCase("screen")) {
                    // Where nothing scrolls sideways it becomes a swipe, and in a mail or chat list that archives or deletes.
                    if (dir.matches("left|right") && last != null && !"com.instagram.android".equals(last.pkg)
                            && (SensitiveAction.sensitivePackage(last.pkg) || SensitiveAction.messagingPackage(last.pkg))) {
                        return new PhonePlan(Kind.CONFIRM, action, null, "Scrolling " + dir,
                                "a sideways swipe can archive or delete in " + last.pkg, dir, 0, true);
                    }
                    return done(action, null, "Scrolling " + dir, dir, 0, true, last);
                }
                int id = ScreenDump.parseId(target);
                ScreenNode n = last == null ? null : last.node(id);
                if (n == null) return refuse(action, "there is no [" + target + "] on the last screen; call read_screen");
                return done(action, n, "Scrolling " + name(n, id) + " " + dir, dir, 0, false, last);
            }
            default:
                break;
        }
        // tap, long_press, type: one node of the last screen.
        String target = arg(args, "id");
        int id = ScreenDump.parseId(target);
        ScreenNode n = last == null ? null : last.node(id);
        if (n == null) {
            return refuse(action, target.isEmpty() ? action + " needs the id of something on the screen"
                    : "there is no [" + target + "] on the last screen; call read_screen");
        }
        if (!n.enabled) return refuse(action, "[" + id + "] is disabled");
        String nm = name(n, id);
        if (action.equals("type")) {
            // Never, confirm card or not: a password is not something the model should see or write.
            if (n.password) return refuse(action, "[" + id + "] is a password field, and phone control never types into password fields");
            if (!n.editable) return refuse(action, "[" + id + "] is not a text field");
            String text = args == null || args.get("text") == null ? "" : args.get("text");
            return done(action, n, "Typing into " + nm, text, 0, false, last);
        }
        return done(action, n, (action.equals("tap") ? "Tapping " : "Holding ") + nm, "", 0, false, last);
    }

    private static PhonePlan done(String action, ScreenNode n, String line, String value, int ms, boolean screen, ScreenDump last) {
        SensitiveAction.Verdict v = SensitiveAction.check(action, n,
                last == null ? "" : last.pkg, last == null ? "" : last.title, last == null ? "" : last.allText);
        // The Send card in a messaging app shows who and what: typing went without a card, and a contact can be picked
        // by a near spelling, so this is where both are seen (a reviewer, 18 Dec 2026).
        String guard = "";
        if (v.confirm && action.equals("tap") && last != null && SensitiveAction.messagingPackage(last.pkg)) {
            guard = guard(last);
            String who = chat(last), draft = draft(last);
            // Sending or calling with no readable name: left for the user's own hand (a review, 18 Dec 2026).
            String reach = SensitiveAction.match(n.text + " " + n.shown + " " + n.desc + " " + n.hint + " " + SensitiveAction.idWords(n.viewId),
                    new String[] {"send", "call", "video call", "voice call", "audio call"});
            if (who.isEmpty() && reach != null) {
                return refuse(action, "I can't read who this chat is with, so I won't " + (reach.equals("send") ? "send" : "call")
                        + " from here. Tap " + (reach.equals("send") ? "Send" : "it") + " yourself");
            }
            line = line + (who.isEmpty() ? " (I can't read the chat's name)" : " to " + who)
                    + (draft.isEmpty() ? "" : ": \"" + (draft.length() > 160 ? draft.substring(0, 159) + "…" : draft) + "\"");
        }
        PhonePlan made = new PhonePlan(v.confirm ? Kind.CONFIRM : Kind.DO, action, n, line, v.reason, value, ms, screen);
        made.guard = guard;
        return made;
    }

    /** Who and what, for a tap in a messaging app: compared again after the OK. "" elsewhere. */
    String guard = "";

    static String guard(ScreenDump d) {
        return d == null ? "" : chat(d) + "\n" + draft(d);
    }

    /**
     * The chat's name: the header a messaging app marks as the contact or the title (WhatsApp's conversation_contact).
     * Never a guess from the first text on screen, which in a chat can be a message: "" when there is no such header,
     * and the card then says it can't read the name.
     */
    static String chat(ScreenDump d) {
        String t = "";
        for (ScreenNode n : d.ids) {
            String id = " " + DirectCommand.norm(SensitiveAction.idWords(n.viewId)) + " ";
            if (!(id.contains(" contact ") || id.contains(" contact name ") || id.contains(" conversation title ")
                    || id.contains(" toolbar title ") || id.contains(" chat title "))) continue;
            t = (n.shown.isEmpty() ? n.ownLabel() : n.shown).trim();
            if (!t.isEmpty()) break;
        }
        int dot = t.indexOf(" · ");
        if (dot > 0) t = t.substring(0, dot);
        return t.length() > 60 ? t.substring(0, 59) + "…" : t;
    }

    /** The words in the message box (not a search box). */
    static String draft(ScreenDump d) {
        for (ScreenNode f : d.ids) {
            if (!f.editable || f.password || f.text == null || f.text.trim().isEmpty()) continue;
            if ((" " + DirectCommand.norm(f.hint + " " + f.desc) + " ").contains(" search ")) continue;
            return f.text.trim();
        }
        return "";
    }

    /**
     * After the OK: null when the chat and the message are what the card showed, else why not. A chat that changed in
     * between (a new message pushing the list, a wrong tap) is never sent to (a reviewer, 18 Dec 2026).
     */
    String changedSince(ScreenDump now) {
        if (guard.isEmpty()) return null;
        return guard.equals(guard(now)) ? null : "the chat or the message changed after your OK, so nothing was sent. Say it again";
    }

    /** The confirm card's question: the exact action, the app, and why it asks. */
    String question(String appName) {
        StringBuilder q = new StringBuilder(line);
        if (action.equals("type")) q.append(": \"").append(value.length() > 120 ? value.substring(0, 119) + "…" : value).append('"');
        if (appName != null && !appName.isEmpty()) q.append("\nin ").append(appName);
        q.append("\n\nAsking because ").append(reason).append('.');
        return q.toString();
    }
}
