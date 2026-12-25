package com.thinkoff.tensorfold;

import java.util.HashMap;
import java.util.Map;

/**
 * Control edition, plain Java: the screen dump (pruning, ids, length cap), the confirm gate (true and false cases in
 * English, Finnish and German, by label, resource id, page title and app), the password-field refusal, and the step
 * cap and Stop. Sources: app/src/phonecontrol/java (ScreenNode, ScreenDump, SensitiveAction, PhonePlan, PhoneLoop).
 */
public final class PhoneControlTest {
    private static int checks = 0;

    private static void check(boolean value, String what) {
        checks++;
        if (!value) throw new AssertionError(what);
    }

    private static ScreenNode node(String cls, String text) {
        return new ScreenNode(cls, text).bounds(0, 0, 100, 50);
    }

    private static ScreenNode button(String text) {
        ScreenNode b = node("android.widget.Button", text);
        b.clickable = true;
        return b;
    }

    private static ScreenNode row(String title, String value) {
        ScreenNode r = node("android.widget.LinearLayout", "");
        r.clickable = true;
        r.add(node("android.widget.TextView", title));
        if (value != null) r.add(node("android.widget.TextView", value));
        return r;
    }

    private static Map<String, String> args(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static boolean asks(String action, ScreenNode target, String pkg, String title, String screen) {
        return SensitiveAction.check(action, target, pkg, title, screen).confirm;
    }

    private static String refusedTap(ScreenNode target, String pkg) {
        ScreenNode root = node("android.widget.FrameLayout", "");
        root.add(target);
        PhonePlan p = PhonePlan.plan("tap", args("id", "1"), ScreenDump.render(root, "App", pkg));
        return p.kind == PhonePlan.Kind.REFUSE ? p.reason : "";
    }

    /** One tappable node on a screen of its own, run through the dump so its shown label is set. */
    private static boolean asksTap(ScreenNode target, String pkg, String title) {
        ScreenNode root = node("android.widget.FrameLayout", "");
        if (title != null) root.add(node("android.widget.TextView", title));
        root.add(target);
        ScreenDump d = ScreenDump.render(root, "App", pkg);
        PhonePlan p = PhonePlan.plan("tap", args("id", "1"), d);
        if (p.kind == PhonePlan.Kind.REFUSE) throw new AssertionError("refused: " + p.reason + "\n" + d.text);
        return p.kind == PhonePlan.Kind.CONFIRM;
    }

    public static void main(String[] a) {
        dump();
        cap();
        gate();
        password();
        loop();
        System.out.println("PhoneControlTest: " + checks + " checks passed");
    }

    // ── Tree pruning ───────────────────────────────────────────────────

    static ScreenNode batteryPage() {
        ScreenNode root = node("android.widget.FrameLayout", "");
        ScreenNode up = node("android.widget.ImageButton", "");
        up.desc = "Navigate up";
        up.clickable = true;
        root.add(up);
        root.add(node("android.widget.TextView", "Battery"));
        ScreenNode empty = node("android.widget.LinearLayout", "");          // layout with nothing to say
        empty.add(node("android.view.View", "  "));
        root.add(empty);
        ScreenNode hidden = node("android.widget.TextView", "SECRET_HIDDEN");
        hidden.visible = false;
        root.add(hidden);
        ScreenNode list = node("androidx.recyclerview.widget.RecyclerView", "");
        list.scrollable = true;
        list.bounds(0, 300, 1080, 2200);
        list.add(node("android.widget.TextView", "85%"));
        list.add(row("Battery usage", "Since last full charge"));
        ScreenNode saver = node("android.widget.Switch", "Battery Saver");
        saver.checkable = true;
        saver.clickable = true;
        saver.bounds(0, 520, 1080, 690);
        list.add(saver);
        ScreenNode pw = node("android.widget.EditText", "hunter2");
        pw.password = true;
        pw.editable = true;
        pw.clickable = true;
        pw.hint = "Password";
        list.add(pw);
        root.add(list);
        return root;
    }

    static void dump() {
        ScreenDump d = ScreenDump.render(batteryPage(), "Settings", "com.android.settings");
        String t = d.text;
        check(t.startsWith("Screen: Settings (com.android.settings)"), "header\n" + t);
        check(!t.contains("SECRET_HIDDEN"), "invisible node shown\n" + t);
        check(!t.contains("hunter2"), "password text shown\n" + t);
        check(t.contains("password field \"Password\""), "password field role\n" + t);
        check(t.contains("[1] button \"Navigate up\"\n"), "up button\n" + t);
        check(t.contains("- Battery"), "title text\n" + t);
        check(t.contains("- 85%"), "percentage\n" + t);
        check(t.contains("list scrollable\n"), "list\n" + t);
        check(t.contains("item \"Battery usage · Since last full charge\""), "row joins its texts\n" + t);
        check(!t.contains("- Battery usage"), "row text repeated as plain text\n" + t);
        check(t.contains("switch \"Battery Saver\" off"), "switch state\n" + t);
        check(t.split("\n").length == 8, "lines: no empty or hidden nodes\n" + t);
        check(d.ids.size() == 5, "ids " + d.ids.size());
        check(d.node(1).desc.equals("Navigate up") && d.node(6) == null && d.node(0) == null, "id lookup");
        check(d.title.equals("Battery"), "title " + d.title);
        check(!d.cut, "short page cut");
        check(ScreenDump.parseId("[3]") == 3 && ScreenDump.parseId(" 3 ") == 3 && ScreenDump.parseId("#12") == 12
                && ScreenDump.parseId("Battery") == -1 && ScreenDump.parseId(null) == -1, "parseId");
        ScreenDump empty = ScreenDump.render(node("android.widget.FrameLayout", ""), "", "com.example");
        check(empty.text.equals("Screen: com.example\n(nothing readable on this screen)"), "empty screen " + empty.text);
        check(SensitiveAction.match("Your story", SensitiveAction.ACTION_WORDS) != null, "Instagram story button needs a card");
        check(SensitiveAction.match("Story", SensitiveAction.ACTION_WORDS) == null, "the Story tab does not");
        // The draw step (Instagram story pen, 19 Dec 2026): asked first, strokes counted, nonsense refused.
        Map<String, String> dr = new HashMap<>();
        dr.put("strokes", "[[0,3,20,50,80,50],[0,3,50,20,50,80]]");
        PhonePlan dp = PhonePlan.plan("draw", dr, null);
        check(dp.kind == PhonePlan.Kind.CONFIRM && dp.line.equals("Drawing 2 strokes on the screen"), "draw asks first: " + dp.line);
        dr.put("strokes", "[0,3,20,50,80,50]");
        check(PhonePlan.plan("draw", dr, null).line.equals("Drawing 1 stroke on the screen"), "one stroke alone");
        dr.put("strokes", "{\"draw\":[[\"circle\",50,50,20],[\"line\",30,70,70,70]]}");
        check(PhonePlan.plan("draw", dr, null).line.equals("Drawing 2 strokes on the screen"), "shapes too");
        dr.put("strokes", "a cat");
        check(PhonePlan.plan("draw", dr, null).kind == PhonePlan.Kind.REFUSE, "words are no strokes");
        check(PhonePlan.isTool("draw"), "draw is a tool");
        float[] sq = FingerDraw.square(1080, 2400);
        check(sq[2] == 864f && sq[0] == 108f && sq[1] == 768f, "the square on a tall phone: " + sq[0] + "," + sq[1] + "," + sq[2]);
        float[] sq2 = FingerDraw.square(2256, 1800);
        check(sq2[2] == 900f && sq2[1] == 450f, "the square on an open Fold: " + sq2[2]);
        float[] pts = FingerDraw.points(new int[]{0, 3, 0, 0, 100, 100}, 1080, 2400);
        check(pts[0] == 108f && pts[1] == 768f && pts[2] == 972f && pts[3] == 1632f, "corners map to the square");
        check(FingerDraw.durationMs(pts) >= 200 && FingerDraw.durationMs(pts) <= 3000, "a stroke takes a drawn line's time");
        System.out.println("Sample dump:\n" + t + "\n");
    }

    static void cap() {
        ScreenNode root = node("android.widget.FrameLayout", "");
        ScreenNode list = node("android.widget.ListView", "");
        list.scrollable = true;
        root.add(list);
        for (int i = 0; i < 300; i++) {
            list.add(row("Conversation number " + i + " with a rather long title that goes on and on and on",
                    "Last message preview text that is also fairly long " + i));
            list.add(node("android.widget.TextView", "Plain line " + i + " " + "x".repeat(120)));
        }
        ScreenDump d = ScreenDump.render(root, "Long", "com.example.long");
        String[] lines = d.text.split("\n");
        check(d.text.length() <= ScreenDump.MAX_CHARS, "length " + d.text.length());
        check(d.cut && d.text.endsWith(ScreenDump.MORE), "cut marked");
        check(lines.length <= ScreenDump.MAX_LINES + 2, "lines " + lines.length);
        int idLines = 0;
        for (String l : lines) {
            if (l.startsWith("[")) idLines++;
            check(l.length() <= ScreenDump.MAX_TEXT + 100, "long line " + l.length());
        }
        check(idLines == d.ids.size(), "every id shown, nothing unseen has an id: " + idLines + " vs " + d.ids.size());
        check(d.node(d.ids.size() + 1) == null, "id past the cut");
        check(PhonePlan.plan("tap", args("id", String.valueOf(d.ids.size() + 1)), d).kind == PhonePlan.Kind.REFUSE,
                "tap on a node past the cut");
        check(d.text.contains("…"), "long text shortened");
        // A full screen stays under the token cap, counting each digit of the bounds as a token.
        check(ScreenDump.tokens(d.text) <= ScreenDump.MAX_TOKENS, "tokens " + ScreenDump.tokens(d.text));
        check(ScreenDump.tokens("@0,520,1080,690") == 13, "digits count whole " + ScreenDump.tokens("@0,520,1080,690"));
    }

    // ── Confirm gate ───────────────────────────────────────────────────

    static void gate() {
        // True: the target's words, in three languages.
        String[] sensitive = {"Send", "Send message", "Pay now", "Buy", "Place order", "Delete", "Call", "Submit",
                "Confirm", "Install", "Allow", "Uninstall", "Transfer money",
                "Lähetä", "Maksa", "Osta", "Poista", "Soita", "Vahvista", "Hyväksy", "Asenna", "Salli",
                "Senden", "Bezahlen", "Jetzt kaufen", "Löschen", "Anrufen", "Bestätigen", "Installieren", "Zulassen",
                "Kostenpflichtig bestellen"};
        for (String s : sensitive) {
            check(asksTap(button(s), "com.example.app", "Some page"), "should ask: " + s);
        }
        ScreenNode idOnly = node("android.widget.ImageButton", "");
        idOnly.clickable = true;
        idOnly.viewId = "send_button";
        check(asksTap(idOnly, "com.example.chat", null), "resource id send_button");
        ScreenNode camel = node("android.widget.ImageButton", "");
        camel.clickable = true;
        camel.viewId = "btnDeleteAll";
        check(asksTap(camel, "com.example.notes", null), "resource id btnDeleteAll");
        // True: the app (any tap there).
        // Other words for deleting and ending, and a harmless label on a button that says something else (24 Dec 2026).
        for (String w : new String[]{"Trash", "Move to trash", "Discard", "Empty bin", "Clear all", "Unsubscribe", "Archive",
                "Roskakori", "Hylkää", "Papierkorb", "Verwerfen"}) {
            check(asksTap(button(w), "com.example.gallery", null), "asks before " + w);
        }
        for (String w : new String[]{"Photos", "Next", "Search", "Settings", "Open", "Play", "Albums"}) {
            check(!asksTap(button(w), "com.example.gallery", null), "no card for " + w);
        }
        {
            ScreenNode outer = button("");
            outer.desc = "Move to trash";
            ScreenNode label = node("android.widget.TextView", "3 items");
            label.clickable = false;
            outer.add(label);
            check(SensitiveAction.pressed(label, "tap") == outer, "the press lands on the button around the label");
            check(SensitiveAction.check("tap", label, "com.example.gallery", "", "").confirm, "the button around the label says trash: asks");
            outer.desc = "Selection";
            check(!SensitiveAction.check("tap", label, "com.example.gallery", "", "").confirm, "the button around the label is harmless: no card");
            ScreenNode far = button("");
            far.desc = "Delete";
            far.add(outer);
            check(!SensitiveAction.check("tap", label, "com.example.gallery", "", "").confirm, "a button further out is never pressed");
        }
        // Second review, 24 Dec 2026: the words of a row stand beside its switch.
        for (String[] c : new String[][] {{"Allow from this source", "y"}, {"Delete account", "y"}, {"Wi-Fi", ""}}) {
            ScreenNode row = button(""), sw = node("android.widget.Switch", "");
            sw.viewId = "switch_widget";
            sw.checkable = true;
            sw.clickable = false;
            ScreenNode words = node("android.widget.TextView", c[0]);
            words.clickable = false;
            row.add(words).add(sw);
            ScreenNode root = node("android.widget.FrameLayout", "").add(node("android.widget.TextView", "Display over other apps")).add(row);
            ScreenDump d = ScreenDump.render(root, "Settings", "com.android.settings");
            PhonePlan p = PhonePlan.plan("tap", args("id", String.valueOf(d.ids.indexOf(sw) + 1)), d);
            check(d.ids.contains(sw) && (p.kind == PhonePlan.Kind.CONFIRM) == !c[1].isEmpty(), "switch in the row " + c[0]);
        }
        {
            ScreenNode list = node("androidx.recyclerview.widget.RecyclerView", "");
            list.viewId = "recycler_view";
            list.scrollable = true;
            check(asksTap(list, "com.example.notes", null), "a whole list asks");
            ScreenNode del = button("Delete"), box = node("android.widget.CheckBox", "Item");
            box.checkable = true;
            box.clickable = false;
            del.add(box);
            check(SensitiveAction.check("long_press", box, "com.example.notes", "", "").confirm, "a long press that ends as a click on Delete asks");
            check(SensitiveAction.changed(button("Edit"), button("Delete"), false), "Edit became Delete: not pressed");
            check(!SensitiveAction.changed(button("Play"), button("Pause"), false), "Play became Pause: still pressed");
            check(SensitiveAction.changed(button("Delete photo 1"), button("Delete photo 2"), true), "another row after the OK: not pressed");
            check(!SensitiveAction.changed(button("Delete photo 1"), button("Delete photo 1"), true), "the same row after the OK: pressed");
            check(!asksTap(button("Anna · Bin gleich da"), "com.whatsapp", null), "whatsapp: a German preview with bin, no card");
            check(!asksTap(button("Sign in"), "com.example.notes", null), "Sign in, no card");
            for (String w : new String[]{"Anna · I leave at 5", "Anna · Ei mitään eroa", "Anna · Aloitetaan alusta", "Anna · Habe das Haus verlassen"}) {
                check(!asksTap(button(w), "com.whatsapp", null), "whatsapp preview, no card: " + w);
            }
            for (String w : new String[]{"Leave group", "Don't save", "Logout", "Approve", "Start free trial", "Eroa ryhmästä", "Älä tallenna",
                    "Nicht speichern", "Netzwerk vergessen", "Blockieren"}) {
                check(asksTap(button(w), "com.example.notes", null), "asks before " + w);
            }
            ScreenNode mail = node("android.widget.FrameLayout", "").add(button("Inbox"));
            check(PhonePlan.plan("scroll", args("direction", "left"), ScreenDump.render(mail, "Gmail", "com.google.android.gm")).kind
                    == PhonePlan.Kind.CONFIRM, "a sideways swipe in mail asks");
            check(PhonePlan.plan("scroll", args("direction", "down"), ScreenDump.render(mail, "Gmail", "com.google.android.gm")).kind
                    == PhonePlan.Kind.DO, "scrolling down in mail does not");
        }
        // Messaging apps: moving around goes without a card, reaching someone asks (18 Dec 2026).
        check(!asksTap(button("Chats"), "com.whatsapp", null), "whatsapp: Chats, no card");
        check(!asksTap(button("New chat"), "com.whatsapp", null), "whatsapp: New chat, no card");
        check(!asksTap(button("Kim Hart"), "org.telegram.messenger", null), "telegram: a contact, no card");
        check(refusedTap(button("Send"), "com.whatsapp").contains("can't read who"), "whatsapp: Send with no chat name is left to the user");
        check(asksTap(button("Attach"), "com.whatsapp", null), "whatsapp: Attach asks");
        check(refusedTap(button("Video call"), "com.whatsapp").contains("can't read who"), "whatsapp: a call with no chat name too");
        check(refusedTap(button("Voice call"), "com.google.android.apps.messaging").contains("can't read who"), "messages: Voice call with no name");
        ScreenNode bare = node("android.widget.ImageButton", "");
        bare.clickable = true;
        check(asks("tap", bare, "com.whatsapp", "", ""), "whatsapp: an unlabeled button asks");
        check(asks("long_press", button("Hold to record"), "com.whatsapp", "", ""), "whatsapp: holding asks");
        ScreenNode msgBox = node("android.widget.EditText", "");
        msgBox.editable = true;
        msgBox.clickable = true;
        msgBox.hint = "Message";
        check(!asks("type", msgBox, "com.whatsapp", "", ""), "whatsapp: typing, no card");
        check(SensitiveAction.sensitivePackage("com.whatsapp"), "whatsapp still sensitive for screenshots");
        // Instagram moved to the messaging rule (a tester's story demo, 19 Dec 2026): moving around goes, what reaches people asks.
        check(!asksTap(button("Create"), "com.instagram.android", null), "instagram: Create goes");
        check(asksTap(button("Share"), "com.instagram.android", null) && asksTap(button("Your story"), "com.instagram.android", null)
                && asks("tap", button("Send"), "com.instagram.android", "", ""), "instagram: Share, Your story, Send ask");
        check(asks("tap", bare, "com.instagram.android", "", ""), "instagram: an unlabeled button asks");
        check(!asksTap(button("Shutter"), "com.instagram.android", null) && !asksTap(button("Stickers"), "com.instagram.android", null)
                && !asksTap(button("Camera"), "com.instagram.android", null), "instagram: the story's own tools go");
        {
            ScreenNode root = node("android.widget.FrameLayout", "");
            ScreenNode typed = node("android.widget.EditText", "");
            typed.editable = true;
            typed.clickable = true;
            typed.hint = "Message";
            typed.text = "See you at eight";
            ScreenNode header = node("android.widget.LinearLayout", "");
            header.clickable = true;
            header.viewId = "com.whatsapp:id/conversation_contact";
            header.add(node("android.widget.TextView", "Kim Hart"));
            header.add(node("android.widget.TextView", "online"));
            root.add(header);
            root.add(node("android.widget.TextView", "Hi there"));
            root.add(typed);
            root.add(button("Send"));
            ScreenDump d = ScreenDump.render(root, "WhatsApp", "com.whatsapp");
            int sendId = 0;
            for (int i = 1; i <= d.ids.size(); i++) if (!d.ids.get(i - 1).editable) sendId = i;
            PhonePlan p = PhonePlan.plan("tap", args("id", String.valueOf(sendId)), d);
            check(p.kind == PhonePlan.Kind.CONFIRM && p.question("WhatsApp").contains("See you at eight"), "the Send card shows the message: " + p.question("WhatsApp"));
            check(p.question("WhatsApp").contains("to Kim Hart"), "the Send card shows who: " + p.question("WhatsApp"));
            check(p.changedSince(d) == null, "same chat, same message: send");
            typed.text = "See you at nine";
            check(p.changedSince(ScreenDump.render(root, "WhatsApp", "com.whatsapp")) != null, "message changed after OK: not sent");
            typed.text = "See you at eight";
            header.children.get(0).text = "Kim Hard";
            check(p.changedSince(ScreenDump.render(root, "WhatsApp", "com.whatsapp")) != null, "chat changed after OK: not sent");
        }
        check(asksTap(button("1"), "com.google.android.dialer", null), "dialer key");
        check(asksTap(button("Accounts"), "fi.op.android.opmobiili", null), "OP bank");
        check(asksTap(button("Overview"), "com.example.mybank", null), "bank by name");
        check(asksTap(button("Get"), "com.android.vending", null), "Play Store");
        check(asksTap(button("While using the app"), "com.google.android.permissioncontroller", null), "permission dialog");
        // True: a security setting, by label or by page title.
        check(asksTap(row("Screen lock", "PIN"), "com.android.settings", "Security"), "screen lock row");
        check(asksTap(row("USB debugging", null), "com.android.settings", "Developer options"), "developer options");
        check(asksTap(button("Turn on"), "com.android.settings", "Näytön lukitus"), "Finnish screen lock page");
        check(asksTap(button("Weiter"), "com.android.settings", "Bildschirmsperre"), "German screen lock page");
        // True: a yes-word on a screen about deleting or paying.
        check(asks("tap", withShown(button("OK")), "com.example.gallery", "Delete 3 photos?", "Delete 3 photos? | Cancel | OK"), "OK to delete");
        check(asks("tap", withShown(button("Kyllä")), "com.example.app", "Poistetaanko?", "Poistetaanko viesti? | Poista | Kyllä"), "Finnish yes to delete");
        // True: nothing to tell what it does.
        ScreenNode blank = node("android.view.View", "");
        blank.clickable = true;
        check(asks("tap", blank, "com.example.app", "", ""), "unlabeled tap");
        check(asks("frobnicate", button("x"), "com.example.app", "", ""), "unknown action");

        // False: the demo path and other harmless steps.
        check(!asksTap(row("Battery", "85%"), "com.android.settings", "Settings"), "Battery row");
        check(!asksTap(row("Network & internet", "Mobile, Wi-Fi, hotspot"), "com.android.settings", "Settings"), "Network row");
        ScreenNode wifi = node("android.widget.Switch", "Wi-Fi");
        wifi.checkable = true;
        wifi.clickable = true;
        check(!asksTap(wifi, "com.android.settings", "Internet"), "Wi-Fi switch: harmless toggle");
        check(!asksTap(button("OK"), "com.example.app", "Tip of the day"), "OK on a harmless dialog");
        check(!asksTap(button("Pause"), "com.example.music", "Now playing"), "media pause");
        check(!asksTap(button("Sendung verpasst"), "de.example.tv", "Mediathek"), "Sendung is not senden");
        check(!asksTap(button("Callisto"), "com.example.astro", "Moons"), "Callisto is not call");
        check(!asksTap(button("Display"), "com.android.settings", "Settings"), "Display");
        check(!asksTap(button("Akku"), "com.android.settings", "Einstellungen"), "German battery");
        check(!asksTap(button("Akku"), "com.android.settings", "Asetukset"), "Finnish battery");
        ScreenNode search = node("android.widget.EditText", "");
        search.editable = true;
        search.clickable = true;
        search.hint = "Search settings";
        check(!asks("type", search, "com.android.settings", "Settings", "Search settings"), "type in settings search");
        for (String act : new String[]{"read_screen", "back", "home", "wait", "scroll", "open_app"}) {
            check(!asks(act, null, "com.whatsapp", "", "Send | Delete"), "harmless action " + act);
        }
        check(!SensitiveAction.sensitivePackage("com.android.settings") && !SensitiveAction.sensitivePackage("com.example.display"),
                "settings / display are not sensitive packages");

        // The card says what exactly will happen.
        ScreenNode root = node("android.widget.FrameLayout", "");
        root.add(button("Send"));
        ScreenDump d = ScreenDump.render(root, "Mail", "com.example.chat");
        PhonePlan p = PhonePlan.plan("tap", args("id", "1"), d);
        check(p.kind == PhonePlan.Kind.CONFIRM && p.line.equals("Tapping Send"), "send plan " + p.kind + " " + p.line);
        check(p.question("Mail").startsWith("Tapping Send\nin Mail\n\nAsking because "), "question " + p.question("Mail"));
    }

    private static ScreenNode withShown(ScreenNode n) {
        n.shown = n.ownLabel();
        return n;
    }

    // ── Password fields ─────────────────────────────────────────────────

    static void password() {
        ScreenDump d = ScreenDump.render(batteryPage(), "Settings", "com.android.settings");
        int pw = -1, sw = -1;
        for (int i = 1; i <= d.ids.size(); i++) {
            if (d.node(i).password) pw = i;
            if (d.node(i).checkable) sw = i;
        }
        check(pw > 0, "password field has an id");
        PhonePlan p = PhonePlan.plan("type", args("id", String.valueOf(pw), "text", "hunter2"), d);
        check(p.kind == PhonePlan.Kind.REFUSE && p.reason.contains("password field"), "type into password: " + p.kind + " " + p.reason);
        // Refused outright even where everything else would just ask.
        ScreenNode root = node("android.widget.FrameLayout", "");
        ScreenNode field = node("android.widget.EditText", "");
        field.editable = true;
        field.password = true;
        root.add(field);
        ScreenDump bank = ScreenDump.render(root, "Bank", "com.example.mybank");
        check(PhonePlan.plan("type", args("id", "1", "text", "1234"), bank).kind == PhonePlan.Kind.REFUSE, "password in a bank app");
        // A normal field takes text; a switch is not a text field.
        ScreenNode root2 = node("android.widget.FrameLayout", "");
        ScreenNode name = node("android.widget.EditText", "");
        name.editable = true;
        name.hint = "Search";
        root2.add(name);
        ScreenDump s = ScreenDump.render(root2, "Settings", "com.android.settings");
        PhonePlan ok = PhonePlan.plan("type", args("id", "1", "text", "battery"), s);
        check(ok.kind == PhonePlan.Kind.DO && ok.value.equals("battery") && ok.line.equals("Typing into Search"), "type plan " + ok.kind + " " + ok.line);
        check(PhonePlan.plan("type", args("id", String.valueOf(sw), "text", "x"), d).kind == PhonePlan.Kind.REFUSE, "type into a switch");
        // Other refusals: unknown id, no screen read yet, bad scroll direction.
        check(PhonePlan.plan("tap", args("id", "99"), d).kind == PhonePlan.Kind.REFUSE, "unknown id");
        check(PhonePlan.plan("tap", args("id", "1"), null).kind == PhonePlan.Kind.REFUSE, "no screen read");
        check(PhonePlan.plan("scroll", args("direction", "sideways"), d).kind == PhonePlan.Kind.REFUSE, "scroll direction");
        check(PhonePlan.plan("scroll", args("id", "screen", "direction", "down"), d).screen, "scroll screen");
        check(PhonePlan.plan("wait", args("ms", "60000"), d).ms == 5000, "wait capped");
        check(PhonePlan.plan("open_app", args("name", "battery settings"), null).line.equals("Opening battery settings"), "open_app line");
        check(PhonePlan.plan("send_money", args(), d).kind == PhonePlan.Kind.REFUSE, "not a phone tool");
    }

    // ── Step cap and Stop ───────────────────────────────────────────────

    static void loop() throws RuntimeException {
        PhoneLoop l = new PhoneLoop();
        l.begin();
        check(!l.used(), "fresh loop unused");
        for (int i = 0; i < PhoneLoop.MAX_STEPS; i++) check(l.step(), "step " + (i + 1));
        check(PhoneLoop.MAX_STEPS == 15, "cap is 15");
        check(!l.step() && l.capReached() && l.steps() == 15, "16th step refused");
        check(l.why().contains("limit of 15"), "cap reason " + l.why());
        l.begin();
        check(l.step() && l.steps() == 1 && !l.stopped(), "a new question starts again");
        l.stop();
        check(!l.step() && l.stopped() && l.steps() == 1, "no step after Stop");
        check(l.why().contains("Stop"), "stop reason " + l.why());
        l.begin();
        check(!l.stopped() && l.step(), "Stop does not outlive the question");

        // Stop from another thread (the overlay) ends a run in progress at once.
        PhoneLoop run = new PhoneLoop();
        run.begin();
        final int[] taken = {0};
        Thread worker = new Thread(() -> {
            while (run.step()) {
                taken[0]++;
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        worker.start();
        try {
            Thread.sleep(50);
            run.stop();
            worker.join(2000);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
        check(!worker.isAlive() && run.stopped(), "worker ended after Stop");
        check(taken[0] >= 1 && taken[0] < PhoneLoop.MAX_STEPS, "steps before Stop " + taken[0]);
    }
}
