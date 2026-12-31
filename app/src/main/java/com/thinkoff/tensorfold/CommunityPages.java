package com.thinkoff.tensorfold;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The pages of the community around its room: joining, the return code, the menu, reports, blocks, leaving, and "From the team". */
final class CommunityPages {
    private CommunityPages() {}

    private static ZoneId zone() { return ZoneId.systemDefault(); }

    private static String when(String time) { return HostedCore.when(time, Instant.now(), zone()); }

    // ── Joining ────────────────────────────────────────────────────────

    /** The tap on the card: the first moment when the app contacts our server. */
    static void open(Activity a) { join(a, null); }

    /** {@code problem}: why this person has to join, or come back, again. */
    static void join(Activity a, String problem) { list(new HostedPage(a, "The community"), problem); }

    /** One public room opens directly; two or more are a list. */
    private static void list(HostedPage p, String problem) {
        Activity a = p.activity;
        p.begin("The community");
        p.run(api -> Community.stranger().publicRooms(), all -> {
            HostedStore.about(a, all);
            if (all.rooms.size() == 1) { room(p, all.rooms.get(0), problem, null); return; }
            if (all.rooms.isEmpty() && !HostedStore.opened(a)) { notYet(p, CommunityText.CLOSED_NOW, CommunityText.CLOSED_LOOK); return; }
            p.begin("Public rooms");
            if (problem != null) p.words(problem);
            if (all.rooms.isEmpty()) { p.words(CommunityText.DOOR_CLOSED); return; }
            p.words("Everybody who joins a room can read it.");
            for (HostedCore.PublicRoom r : all.rooms)
                p.row(r.name, r.about + (HostedStore.in(a, r.slug) ? "\nYou are in this room." : ""), () -> room(p, r, null, () -> list(p, null)));
        }, no -> {
            if (CommunityText.nobodyThere(no) && !HostedStore.opened(a)) { notYet(p, CommunityText.NOBODY, CommunityText.NOBODY_LOOK); return true; }
            p.words(CommunityText.says(no, true, zone()));
            p.button("Try again", () -> list(p, problem));
            return true;
        });
    }

    /** A closed door that this phone never saw open, or no answer at all. The app stays the same when the door opens: every tap asks again. */
    private static void notYet(HostedPage p, String title, String more) {
        p.big(title);
        p.words(more);
        p.button("Try again", () -> list(p, null));
    }

    /** {@code back}: the list, when there is one. */
    private static void room(HostedPage p, HostedCore.PublicRoom r, String problem, Runnable back) {
        Activity a = p.activity;
        if (HostedStore.in(a, r.slug)) { enter(p, r.slug, r.name); return; }
        String name = HostedStore.name(a);
        boolean here = !r.door.equals("not_here"), closed = !here || r.door.equals("closed");
        boolean notYet = here && closed && !HostedStore.opened(a);
        p.begin(back != null ? r.name : notYet ? "The community" : "Join the community");
        p.onBack = back;
        if (problem != null) p.words(problem).setTextColor(Color.WHITE);
        // The door is for new people. Whoever left can come back, or have everything deleted, from every country: the server decides.
        if (name != null) { again(p, r, name, back); return; }
        if (notYet) {
            notYet(p, CommunityText.CLOSED_NOW, CommunityText.CLOSED_LOOK);
        } else if (closed) {
            p.words(here ? CommunityText.DOOR_CLOSED : CommunityText.NOT_HERE).setTextColor(Color.WHITE);
        } else {
            stranger(p, r, HostedStore.lastName(a), null);
        }
        TextView code = p.link(CommunityText.CODE_LINK, () -> enterCode(p, r, "", () -> room(p, r, null, back)));
        code.setPadding(0, p.dp(6), 0, p.dp(6));
        TextView no = p.link(closed ? "Close" : "Not now", p::close);
        no.setTextColor(HostedPage.MUTED);
    }

    private static void stranger(HostedPage p, HostedCore.PublicRoom r, String suggested, String problem) {
        Activity a = p.activity;
        p.big("What shall we call you?");
        EditText field = p.field("Nickname", suggested, HostedCore.MAX_NAME * 2, false);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        p.lineHere();
        TextView small = p.words("It does not have to be your real name.");
        small.setTextSize(14);
        rulesInShort(p);
        p.words(CommunityText.AGREE);
        p.go("Agree and join", () -> {
            String n = HostedCore.cleanName(field.getText().toString());
            if (n.isEmpty()) { p.say(CommunityText.NICKNAME_FIRST); return; }
            if (!HostedCore.goodName(n)) { p.say(CommunityText.BAD_NAME); return; }
            if (HostedCore.letters(n) < HostedCore.MIN_NAME || HostedCore.letters(n) > HostedCore.MAX_NAME) { p.say(CommunityText.NAME_LENGTH); return; }
            if (!ready(p, false)) return;
            p.run(api -> {
                HostedCore.Joined j = api.joinPublic(r.slug, n, HostedStore.termsNow(a), HostedStore.code(a));
                HostedStore.joined(a, j, r.name);
                HostedStore.codeKnown(a, HostedStore.code(a));
                return j;
            }, j -> {
                Community.tell();
                welcome(p, r, j.name.isEmpty() ? n : j.name);
            }, no -> name(p, no, field));
        });
        if (problem != null) p.say(problem);
    }

    /** What the server says about a nickname: its suggestion goes into the field, one tap away from joining. */
    private static boolean name(HostedPage p, HostedApi.Problem no, EditText field) {
        if (no.is("invalid")) { p.say(CommunityText.BAD_NAME); return true; }
        if (no.is("name_needed")) { p.say(CommunityText.NICKNAME_FIRST); return true; }
        if (!no.is("name_taken")) return false;
        String free = no.field("suggestion");
        String taken = field.getText().toString().trim();
        if (!free.isEmpty()) {
            field.setText(free);
            field.setSelection(field.length());
        }
        String says = no.getMessage();
        p.say(says == null || says.isEmpty() ? "Somebody here is already called " + taken + ". Please choose another name." : says);
        return true;
    }

    /** Somebody who was here before, on this phone: the same person, without a new name. */
    private static void again(HostedPage p, HostedCore.PublicRoom r, String name, Runnable back) {
        Activity a = p.activity;
        p.big(CommunityText.welcomeBack(name));
        p.words("You are the same person as before, with the same posts.");
        rulesInShort(p);
        p.words(CommunityText.AGREE);
        p.lineHere();
        p.go("Agree and come back", () -> {
            if (!ready(p, false)) return;
            p.run(api -> {
                HostedCore.Joined j = HostedSteps.again(api, r.slug);
                HostedStore.joined(a, j, r.name);
                return j;
            }, j -> { Community.tell(); enter(p, r.slug, r.name); }, no -> {
                if (no.is("key") && !HostedStore.deleting(a)) {   // a year without a visit, or 30 days without a post
                    HostedStore.signedOut(a);
                    Community.tell();
                    room(p, r, CommunityText.ACCOUNT_GONE, back);
                    return true;
                }
                if (!no.is("name_taken") && !no.is("name_reserved") && !no.is("name_needed")) return false;
                newName(p, r, no, back);
                return true;
            });
        });
        p.link(CommunityText.OTHER_CODE_LINK, () -> enterCode(p, r, "", () -> room(p, r, null, back)));
        p.link("Not now", p::close).setTextColor(HostedPage.MUTED);
        // Whoever left and kept the posts can still have them deleted.
        p.head("Your posts");
        p.wide("Delete everything I wrote", () -> askDelete(p)).setTextColor(HostedPage.RED);
        p.words(CommunityText.DELETE_ALL);
    }

    /** The old name was given away while none of this person's posts were left. */
    private static void newName(HostedPage p, HostedCore.PublicRoom r, HostedApi.Problem why, Runnable back) {
        Activity a = p.activity;
        p.begin("Join the community");
        p.onBack = back;
        p.big("What shall we call you?");
        EditText field = p.field("Nickname", "", HostedCore.MAX_NAME * 2, false);
        p.lineHere();
        p.go("Come back", () -> {
            String n = HostedCore.cleanName(field.getText().toString());
            if (!HostedCore.goodName(n) || HostedCore.letters(n) < HostedCore.MIN_NAME || HostedCore.letters(n) > HostedCore.MAX_NAME) { p.say(n.isEmpty() ? CommunityText.NICKNAME_FIRST : CommunityText.NAME_LENGTH); return; }
            p.run(api -> {
                HostedCore.Joined j = api.joinPublic(r.slug, n, null, null);
                HostedStore.joined(a, j, r.name);
                return j;
            }, j -> { Community.tell(); enter(p, r.slug, r.name); }, no -> name(p, no, field));
        });
        name(p, why, field);
    }

    private static void rulesInShort(HostedPage p) {
        TextView t = p.words("");
        SpannableString s = new SpannableString(CommunityText.IN_SHORT);
        int bold = CommunityText.IN_SHORT.indexOf(':') + 1;
        s.setSpan(new StyleSpan(Typeface.BOLD), 0, bold, 0);
        s.setSpan(new ForegroundColorSpan(Color.WHITE), 0, bold, 0);
        t.setText(s);
        t.setPadding(0, p.dp(10), 0, p.dp(2));
        Activity a = p.activity;
        FlowRow links = new FlowRow(a, 0);   // with large letters they go on below
        for (Object[] l : new Object[][]{{"House rules", (Runnable) () -> rules(a)}, {"Terms", (Runnable) () -> terms(a)}, {"What we store", (Runnable) () -> stored(a)}}) {
            TextView w = HostedPage.text(a, (String) l[0], 15, HostedPage.LAVENDER, true);
            w.setMinHeight(p.dp(44));
            w.setGravity(Gravity.CENTER_VERTICAL);
            w.setPadding(0, p.dp(6), p.dp(20), p.dp(6));
            w.setOnClickListener(v -> ((Runnable) l[1]).run());
            links.addView(w);
        }
        p.addWide(links, 0);
    }

    private static boolean ready(HostedPage p, boolean again) {
        int got = HostedStore.prepare(p.activity, again);
        if (got == HostedStore.READY) return true;
        p.say(got == HostedStore.UNREAD ? CommunityText.KEY_UNREAD : CommunityText.KEY_NOT_STORED);
        return false;
    }

    private static void enter(HostedPage p, String slug, String name) {
        Activity a = p.activity;
        p.close();
        CommunityRoom.open(a, slug, name);
    }

    // ── The return code ────────────────────────────────────────────────

    private static void welcome(HostedPage p, HostedCore.PublicRoom r, String name) {
        Activity a = p.activity;
        p.begin("The community");
        p.secure(true);
        p.onBack = () -> enter(p, r.slug, r.name);   // joined already: Back leads into the room, and the code is in its menu
        p.big("Welcome, " + name + ".");
        p.words("This is your return code:");
        codeBox(p, HostedStore.code(a));
        p.words(CommunityText.KEEP_CODE);
        p.lineHere();
        copyOrShare(p, HostedStore.code(a));
        p.go("I have saved it", () -> enter(p, r.slug, r.name));
    }

    private static void codeBox(HostedPage p, String code) {
        TextView t = HostedPage.text(p.activity, HostedCore.shown(code), 17, Color.WHITE, true);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(p.dp(8), p.dp(18), p.dp(8), p.dp(18));
        t.setBackground(HostedPage.box(p.activity, HostedPage.SURFACE));
        t.setTextIsSelectable(true);
        if (android.os.Build.VERSION.SDK_INT >= 26) t.setAutoSizeTextTypeUniformWithConfiguration(11, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        t.setMaxLines(1);
        p.addWide(t, 10);
    }

    private static void copyOrShare(HostedPage p, String code) {
        p.wide("Copy", () -> HostedPage.copy(p.activity, "Return code", HostedCore.shown(code), true));
        p.wide("Save it in another app", () -> HostedPage.share(p.activity, "My return code for the LocalFrontier community: " + HostedCore.shown(code), "Save the return code"));
    }

    static void myCode(Activity a) { myCode(new HostedPage(a, "My return code")); }

    private static void myCode(HostedPage p) {
        Activity a = p.activity;
        p.begin("My return code");
        // Shown only when the server takes it now: a code that does nothing would be worse than none.
        p.run(api -> HostedSteps.code(api, HostedStore.codes(a)), got -> {
            p.begin("My return code");
            p.secure(true);
            if (got.replaced) p.words("The code you had here does not work any more. This is a new one.").setTextColor(Color.WHITE);
            codeBox(p, got.code);
            p.words(CommunityText.MY_CODE);
            p.lineHere();
            copyOrShare(p, got.code);
            p.link("Make a new return code", () -> HostedPage.ask(a, "Make a new return code?", "Your old code stops working. This phone stays in the community.", "Make a new code", () -> {
                if (HostedStore.nextCode(a)) myCode(p); else p.say("This phone could not store a new code.");
            }));
            List<HostedStore.Place> in = HostedStore.rooms(a);
            if (!in.isEmpty()) p.link(CommunityText.OTHER_CODE_LINK, () -> enterCode(p, new HostedCore.PublicRoom(in.get(0).slug, in.get(0).name), "", () -> myCode(p)));
        });
    }

    private static void enterCode(HostedPage p, HostedCore.PublicRoom r, String typed, Runnable back) {
        Activity a = p.activity;
        p.begin("Return code");
        p.onBack = back;
        p.big("Type your return code");
        p.words("You got it when you joined. You will be the same person again, with the same posts.");
        if (HostedStore.name(a) != null) p.words(CommunityText.twoBecomeOne(HostedStore.name(a))).setTextColor(Color.WHITE);
        EditText field = p.field("ABCD-EFGH-JKMN-PQRS-TUVW", typed, 60, false);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        p.lineHere();
        p.go("Come back", () -> {
            String code = HostedCore.cleanCode(field.getText().toString());
            if (!HostedCore.isCode(code)) { p.say(CommunityText.CODE_FORM); return; }
            if (!ready(p, true)) return;
            p.run(api -> {
                HostedCore.Account got = api.recover(code);
                HostedStore.account(a, got);
                HostedStore.codeKnown(a, code);
                if (got.suspended) return null;
                List<HostedStore.Place> in = new ArrayList<>();
                for (HostedCore.Room x : HostedSteps.back(api, r.slug)) in.add(new HostedStore.Place(x.slug, x.name));
                HostedStore.rooms(a, in);
                return in;
            }, in -> {
                Community.tell();
                if (in != null && in.isEmpty()) { list(p, null); return; }
                Community.closeRooms(a);   // this page, and a room that is still open as the person of before
                if (in == null) { team(a); return; }
                Toast.makeText(a, CommunityText.welcomeBack(HostedStore.name(a)), Toast.LENGTH_LONG).show();
                if (in.size() == 1) CommunityRoom.open(a, in.get(0).slug, in.get(0).name);
            }, no -> {
                if (no.is("invalid")) { p.say(CommunityText.CODE); return true; }
                if (no.is("suspended")) {   // the account of the code, not the one on this phone: two are not joined then
                    HostedStore.suspended(a, false);
                    p.say(CommunityText.CODE_CLOSED);
                    return true;
                }
                if (!no.is("name_taken") && !no.is("name_reserved") && !no.is("name_needed")) return false;
                newName(p, r, no, back);
                return true;
            });
        });
        p.words("By coming back you say that you are 16 or older and agree to the house rules and terms.").setTextSize(14);
    }

    // ── Texts ──────────────────────────────────────────────────────────

    /** The rules written in this app, or the server's page when the community has newer ones. */
    static void rules(Activity a) {
        String link = HostedStore.link(a, "rules");
        if (!HostedStore.termsNow(a).isEmpty() && !HostedStore.termsNow(a).equals(CommunityText.RULES_VERSION) && !link.isEmpty()) { HostedPage.web(a, link); return; }
        HostedPage p = new HostedPage(a, "House rules");
        for (int i = 0; i < CommunityText.RULES.length; i++) {
            String first = CommunityText.RULES[i][0], number = (i + 1) + ".  ";
            SpannableString s = new SpannableString(number + first + " " + CommunityText.RULES[i][1]);
            s.setSpan(new StyleSpan(Typeface.BOLD), 0, number.length() + first.length(), 0);
            s.setSpan(new ForegroundColorSpan(Color.WHITE), 0, number.length() + first.length(), 0);
            s.setSpan(new android.text.style.LeadingMarginSpan.Standard(0, p.dp(22)), 0, s.length(), 0);
            p.words("").setText(s);
        }
        p.mid("What we do when something goes wrong");
        for (String s : CommunityText.AFTER_RULES) p.words(s);
    }

    /** The terms are on the server only: there is one text of them, and no old copy in an app. */
    static void terms(Activity a) {
        String link = HostedStore.link(a, "terms");
        HostedPage.web(a, link.isEmpty() ? Community.BASE + "/terms" : link);
    }

    static void stored(Activity a) {
        String link = HostedStore.link(a, "privacy");
        if (!HostedStore.termsNow(a).isEmpty() && !HostedStore.termsNow(a).equals(CommunityText.RULES_VERSION) && !link.isEmpty()) { HostedPage.web(a, link); return; }
        HostedPage p = new HostedPage(a, "What we store");
        for (String[] s : CommunityText.STORED) {
            if (!s[0].isEmpty()) p.mid(s[0]);
            p.words(s[1]);
        }
        p.link("Open the full privacy page", () -> HostedPage.web(a, link.isEmpty() ? Community.BASE + "/privacy" : link));
    }

    // ── The menu of the room ───────────────────────────────────────────

    static void menu(Activity a, String slug, String roomName, int notices) { menu(new HostedPage(a, roomName), slug, roomName, notices); }

    private static void menu(HostedPage p, String slug, String roomName, int notices) {
        Activity a = p.activity;
        p.begin(roomName);
        Runnable back = () -> menu(p, slug, roomName, 0);
        p.head("You");
        String handle = HostedStore.handle(a);
        p.row(HostedStore.name(a) == null ? "You" : HostedStore.name(a), "Your nickname" + (handle.isEmpty() ? "" : ". To call you, people write " + handle), null);
        p.row("From the team", notices > 0 ? CommunityText.WROTE : "What the team decided about your posts and reports", () -> team(a));
        p.row("My return code", "To be the same person on another phone", () -> myCode(a));
        p.row("People I blocked", null, () -> blocked(a));
        p.row("My reports", null, () -> reports(a));
        p.head("Notifications");
        alerts(p);
        p.head("This room");
        p.row("People in this room", null, () -> people(p, slug, back));
        p.row("House rules", null, () -> rules(a));
        p.row("Terms", null, () -> terms(a));
        p.row("What we store", null, () -> stored(a));
        LinearLayout more = new LinearLayout(a);
        p.addWide(more, 0);
        p.head("Leaving");
        p.row("Leave the community", "You can also delete everything you wrote", () -> leave(p, slug, back));
        p.words("Questions: " + CommunityText.SUPPORT).setPadding(0, p.dp(18), 0, 0);
        // Another public room can come later. With one there is nothing to show.
        p.aside(api -> Community.stranger().publicRooms(), all -> {
            HostedStore.about(a, all);
            if (all.rooms.size() < 2) return;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = p.dp(8);
            more.addView(HostedPage.row(a, "Other public rooms", null, () -> { Community.closeRooms(a); open(a); }), lp);
        }, no -> true);
    }

    // ── Notifications ──────────────────────────────────────────────────

    static final int NOTIFY_REQUEST = 7361;
    private static Runnable alertsShown;

    private static void alerts(HostedPage p) {
        Activity a = p.activity;
        LinearLayout card = HostedPage.row(a, CommunityText.ALERTS, " ", null);
        TextView about = (TextView) card.getChildAt(1);
        View name = card.getChildAt(0);
        card.removeAllViews();
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(p.dp(44));
        line.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Switch on = new android.widget.Switch(a);
        int[][] states = {{android.R.attr.state_checked}, {}};
        on.setThumbTintList(new android.content.res.ColorStateList(states, new int[]{HostedPage.LAVENDER, 0xFF9894A8}));
        on.setTrackTintList(new android.content.res.ColorStateList(states, new int[]{0xFF9B5DE5, 0xFF2B2838}));
        on.setClickable(false);   // the whole row is the switch
        on.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        line.addView(on);
        card.addView(line);
        card.addView(about);
        card.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Switch");
                info.setCheckable(true);
                info.setChecked(on.isChecked());
            }
        });
        boolean[] refused = {false};
        Runnable show = alertsShown = () -> {
            boolean yes = HostedStore.alerts(a), allowed = CommunityAlerts.allowed(a);
            on.setChecked(yes && allowed);
            about.setText((yes || refused[0]) && !allowed ? CommunityText.ALERTS_REFUSED : yes ? CommunityText.ALERTS_ON : CommunityText.ALERTS_OFF);
        };
        card.setOnClickListener(v -> {
            boolean allowed = CommunityAlerts.allowed(a);
            if (HostedStore.alerts(a) && allowed) {
                CommunityAlerts.setOn(a, false);
            } else if (allowed) {
                CommunityAlerts.setOn(a, true);
            } else if (refused[0] || android.os.Build.VERSION.SDK_INT < 33) {
                refused[0] = true;
                a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, a.getPackageName()));
            } else {
                refused[0] = true;   // the row says so when the answer is no
                a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, NOTIFY_REQUEST);
                return;
            }
            show.run();
        });
        show.run();
        p.addWide(card, 8);
    }

    static void onPermissionResult(Activity a, int code, int[] results) {
        if (code != NOTIFY_REQUEST || results.length == 0) return;   // an empty answer: the question was cut off
        if (CommunityAlerts.allowed(a) && Community.joined(a)) CommunityAlerts.setOn(a, true);
        if (alertsShown != null) alertsShown.run();
    }

    // ── People ─────────────────────────────────────────────────────────

    private static void people(HostedPage p, String slug, Runnable back) {
        p.begin("People in this room");
        p.onBack = back;
        LinearLayout list = new LinearLayout(p.activity);
        list.setOrientation(LinearLayout.VERTICAL);
        p.addWide(list, 0);
        p.lineHere();
        TextView[] more = {null};
        more(p, slug, "", list, more);
    }

    private static void more(HostedPage p, String slug, String after, LinearLayout list, TextView[] more) {
        Activity a = p.activity;
        p.run(api -> api.members(slug, after), got -> {
            for (HostedCore.Member m : got.members) {
                String about = m.handle + (m.you ? ". This is you" : m.team() ? ". Team" : m.ai() ? ". " + CommunityText.NOT_A_PERSON : "") + (m.blocked ? ". You blocked them" : "");
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = p.dp(8);
                list.addView(HostedPage.row(a, m.who(), about, m.you ? null : () -> person(a, slug, m, null)), lp);
            }
            if (more[0] != null) more[0].setVisibility(View.GONE);
            if (!got.next.isEmpty()) more[0] = p.button("Show more", () -> more(p, slug, got.next, list, more));
        });
    }

    /** One person: the handle tells two people with nearly the same name apart. {@code post}: the one that was tapped, or null. */
    static void person(Activity a, String slug, HostedCore.Member m, HostedCore.Message post) {
        HostedPage p = new HostedPage(a, m.who());
        person(p, slug, m, post, m.blocked);
        if (!m.you && !m.team() && !m.blocked)   // a post does not say whether its writer is blocked in the list of another phone
            p.aside(api -> api.member(slug, m.id), now -> { if (now.blocked) person(p, slug, m, post, true); }, no -> true);
    }

    private static void person(HostedPage p, String slug, HostedCore.Member m, HostedCore.Message post, boolean blocked) {
        Activity a = p.activity;
        p.begin(m.who());
        p.big(m.who());
        p.words(m.handle + (m.left ? ", " + CommunityText.LEFT : ""));
        p.words(m.team() ? "This person is from the team. Only the team has this badge." : m.ai() ? "This is an AI helper of the team, not a person. It can be wrong." : m.you ? "This is you."
                : "The name with @ never changes and belongs to one person only.");
        p.lineHere();
        if (m.you) return;
        p.wide("Report " + (m.ai() ? m.who() : "this person"), () -> report(a, slug, null, m));
        if (m.team()) return;
        if (blocked) p.wide("Unblock " + m.who(), () -> unblock(p, m.id, () -> person(p, slug, m, post, false)));
        else p.wide("Block " + m.who(), () -> askBlock(a, slug, m, () -> person(p, slug, m, post, true)));
    }

    // ── Report, block, delete ──────────────────────────────────────────

    /** About {@code post} or, without one, about the person. */
    static void report(Activity a, String slug, HostedCore.Message post, HostedCore.Member who) {
        HostedPage p = new HostedPage(a, post != null ? "Report this message" : "Report " + who.who());
        if (post != null) {
            LinearLayout q = HostedPage.row(a, post.who(), post.body, null);
            TextView words = (TextView) q.getChildAt(1);
            ((TextView) q.getChildAt(0)).setTextSize(13);
            ((TextView) q.getChildAt(0)).setTextColor(HostedPage.LAVENDER);
            if (words != null) { words.setTextColor(HostedPage.SOFT); words.setMaxLines(4); words.setEllipsize(android.text.TextUtils.TruncateAt.END); }
            p.addWide(q, 4);
        }
        p.mid("What is wrong?");
        RadioGroup g = new RadioGroup(a);
        List<String[]> reasons = CommunityText.reasons(who.ai());
        for (String[] r : reasons) {
            RadioButton b = new RadioButton(a);
            b.setId(View.generateViewId());
            b.setText(r[1]);
            b.setTextSize(16);
            b.setTextColor(Color.WHITE);
            b.setMinHeight(p.dp(46));
            b.setPadding(p.dp(8), 0, 0, 0);
            b.setButtonTintList(android.content.res.ColorStateList.valueOf(HostedPage.LAVENDER));
            g.addView(b, new RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        p.addWide(g, 2);
        EditText note = p.field("Note, if you like", "", HostedCore.MAX_NOTE, true);
        note.setGravity(Gravity.TOP);
        p.lineHere();
        p.go("Send report", () -> {
            int at = g.indexOfChild(g.findViewById(g.getCheckedRadioButtonId()));
            if (at < 0) { p.say("Choose what is wrong first."); return; }
            p.run(api -> api.report(slug, post == null ? null : post.id, who.id, reasons.get(at)[0], note.getText().toString()), receipt -> {
                p.begin("Report");
                p.big(CommunityText.THANKS);
                p.words(CommunityText.receipt(receipt));
                p.lineHere();
                if (!who.team()) p.wide("Block " + who.who(), () -> askBlock(a, slug, who, p::close));
                p.wide("Back to the room", p::close);
            });
        });
    }

    static void askBlock(Activity a, String slug, HostedCore.Member m, Runnable then) {
        HostedPage.ask(a, "Block " + m.who() + "?", CommunityText.block(m.who()), "Block", () -> act(a, api -> { api.block(slug, m.id, true); return true; }, () -> {
            CommunityRoom.blocked(m);
            CommunityCard.stale();
            if (then != null) then.run();
        }));
    }

    private static void unblock(HostedPage p, String member, Runnable then) {
        p.run(api -> { api.unblock(member); return true; }, done -> {
            CommunityRoom.again();   // what they wrote comes back into the open room
            CommunityCard.stale();
            then.run();
        });
    }

    /** One call without a page of its own. After new terms were accepted it is made again. */
    static void act(Activity a, Community.Task<Boolean> task, Runnable done) {
        Community.run(a, task, ok -> done.run(), p -> Community.explain(a, p, false, () -> act(a, task, done), s -> Toast.makeText(a, s, Toast.LENGTH_LONG).show()));
    }

    static void blocked(Activity a) { blocked(new HostedPage(a, "People I blocked")); }

    private static void blocked(HostedPage p) {
        p.begin("People I blocked");
        p.run(HostedApi::account, me -> {
            p.begin("People I blocked");
            p.words(me.blocked.isEmpty() ? "You blocked nobody." : "You do not see what they write. They are not told.");
            p.lineHere();
            for (Map.Entry<String, String> b : me.blocked.entrySet()) p.row(b.getValue(), "Tap to unblock", () -> unblock(p, b.getKey(), () -> blocked(p)));
        });
    }

    private static void reports(Activity a) {
        HostedPage p = new HostedPage(a, "My reports");
        p.run(HostedApi::reports, (JSONArray all) -> {
            if (all.length() == 0) p.words("You have reported nothing.");
            for (int i = 0; i < all.length(); i++) {
                JSONObject r = all.optJSONObject(i);
                if (r != null) p.row(HostedCore.text(r, "receipt") + ", " + when(HostedCore.text(r, "created_at")), CommunityText.reason(HostedCore.text(r, "reason")) + ". " + CommunityText.decision(HostedCore.text(r, "decision")), null);
            }
        });
    }

    // ── Leaving ────────────────────────────────────────────────────────

    private static void leave(HostedPage p, String slug, Runnable back) {
        Activity a = p.activity;
        p.begin("Leave the community");
        p.onBack = back;
        p.words(CommunityText.LEAVE);
        p.lineHere();
        p.wide("Leave, and keep my posts", () -> p.run(api -> { HostedSteps.leave(api, slug); return true; }, done -> {
            Community.left(a, slug);
            Community.closeRooms(a);
            Toast.makeText(a, CommunityText.LEFT_IT, Toast.LENGTH_LONG).show();
        }));
        p.words(CommunityText.LEAVE_KEEP);
        p.wide("Leave, and delete everything I wrote", () -> askDelete(p)).setTextColor(HostedPage.RED);
        p.words(CommunityText.DELETE_ALL);
    }

    /** Asks the server first what else this would delete, and says it. */
    private static void askDelete(HostedPage p) {
        p.run(api -> {
            HostedStore.keepKey(p.activity, HostedSteps.keepsKey(api.account()));
            List<HostedCore.Room> all = api.rooms();
            return all.size() > HostedSteps.publicOnes(all).size();
        }, more -> askDelete(p, more), no -> {
            if (no.is("suspended")) { askDelete(p, false); return true; }   // only the account and its posts are left
            return false;
        });
    }

    private static void askDelete(HostedPage p, boolean otherRooms) {
        Activity a = p.activity;
        HostedPage.ask(a, "Delete everything you wrote?", CommunityText.DELETE_ALL_ASK + (otherRooms ? "\n\n" + CommunityText.DELETE_OTHER_ROOMS : ""), "Delete and leave", () -> {
            final boolean again = HostedStore.deleting(a);
            HostedStore.deleting(a, true);   // until it is answered: the answer can get lost
            p.run(api -> { HostedSteps.delete(api, again); return true; }, done -> Community.deleted(a), no -> {
                if (!no.passing()) HostedStore.deleting(a, false);
                return false;
            });
        });
    }

    // ── From the team ──────────────────────────────────────────────────

    private static HostedPage teamPage;

    /** The private way from the team to one person and back. It also opens for somebody whose access is closed. */
    static void team(Activity a) {
        if (teamPage != null && teamPage.alive() && teamPage.activity == a) return;
        team(teamPage = new HostedPage(a, "From the team"));
    }

    private static void team(HostedPage p) {
        Activity a = p.activity;
        p.begin("From the team");
        p.run(api -> api.notices(""), got -> {
            HostedStore.suspended(a, got.suspended);
            Community.tell();
            p.begin("From the team");
            if (got.suspended) p.words(CommunityText.SUSPENDED).setTextColor(Color.WHITE);
            else if (HostedCore.millis(got.silencedUntil) > System.currentTimeMillis()) p.words("You can write again on " + HostedCore.until(got.silencedUntil, zone()) + ".").setTextColor(Color.WHITE);
            if (got.notices.isEmpty() && !got.suspended) p.words(CommunityText.NO_NOTICES);
            LinearLayout list = new LinearLayout(a);
            list.setOrientation(LinearLayout.VERTICAL);
            p.addWide(list, 0);
            TextView[] more = {null};
            notices(p, got, list, more);
            p.lineHere();
            if (got.suspended) {
                p.words("Questions: " + CommunityText.SUPPORT);
                p.wide("Delete my account and my posts", () -> askDelete(p)).setTextColor(HostedPage.RED);
                p.words(CommunityText.DELETE_ALL);
            }
            if (got.unread > 0 && !got.now.isEmpty()) p.aside(api -> { api.readNotices(got.now); return true; }, done -> { CommunityCard.stale(); CommunityRoom.noticesRead(); Community.tell(); }, no -> true);
        }, no -> {
            if (!no.passing()) return false;
            p.words(CommunityText.says(no, false, zone()));
            p.button("Try again", () -> team(p));
            return true;
        });
    }

    private static void notices(HostedPage p, HostedCore.Notices got, LinearLayout list, TextView[] more) {
        for (HostedCore.Notice n : got.notices) {
            LinearLayout box = new LinearLayout(p.activity);
            box.setOrientation(LinearLayout.VERTICAL);
            list.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            notice(p, n, box);
        }
        if (more[0] != null) list.removeView(more[0]);
        if (!got.more || got.notices.isEmpty()) return;
        more[0] = p.pill("Show earlier ones", () -> p.run(api -> api.notices(got.notices.get(got.notices.size() - 1).at), old -> notices(p, old, list, more)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = p.dp(12);
        list.addView(more[0], lp);
    }

    private static void notice(HostedPage p, HostedCore.Notice n, LinearLayout into) {
        Activity a = p.activity;
        into.removeAllViews();
        LinearLayout box = HostedPage.row(a, CommunityText.notice(n, zone()), when(n.at), null);
        if (!n.read) ((TextView) box.getChildAt(0)).setTextColor(HostedPage.LAVENDER);
        if (!n.reason.isEmpty()) box.addView(HostedPage.text(a, n.reason, 15, Color.WHITE, false));
        if (n.automatic) box.addView(HostedPage.text(a, CommunityText.AUTOMATIC, 14, HostedPage.MUTED, false));
        if (!n.post.isEmpty()) {
            LinearLayout q = HostedPage.row(a, "Your post", n.post, null);
            ((TextView) q.getChildAt(0)).setTextSize(12);
            ((TextView) q.getChildAt(0)).setTextColor(HostedPage.LAVENDER);
            ((TextView) q.getChildAt(1)).setTextColor(HostedPage.SOFT);
            q.setBackground(HostedPage.box(a, 0xFF1E1E2B));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, p.dp(6), 0, p.dp(4));
            box.addView(q, lp);
        }
        for (String[] x : n.answers) box.addView(HostedPage.text(a, (x[0].equals("you") ? "You" : "Team") + ", " + when(x[2]) + ": " + x[1], 14, HostedPage.SOFT, false));
        if (n.canAnswer) {
            TextView answer = HostedPage.text(a, "Answer", 15, HostedPage.LAVENDER, true);
            answer.setMinHeight(p.dp(44));
            answer.setGravity(Gravity.CENTER_VERTICAL);
            answer.setOnClickListener(v -> answer(p, n));
            box.addView(answer);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = p.dp(10);
        into.addView(box, lp);
    }

    private static void answer(HostedPage p, HostedCore.Notice n) {
        p.begin("Your answer");
        p.onBack = () -> team(p);
        p.mid(CommunityText.notice(n, zone()));
        if (!n.reason.isEmpty()) p.words(n.reason);
        EditText field = p.field("Your answer to the team", "", HostedCore.MAX_NOTE, true);
        field.setGravity(Gravity.TOP);
        p.words("Only the people who look after the room read it.");
        p.lineHere();
        String[] sent = {"", ""};
        p.go("Send", () -> {
            String words = field.getText().toString().trim();
            if (words.isEmpty()) { p.say("Write your answer first."); return; }
            if (!words.equals(sent[0])) { sent[0] = words; sent[1] = UUID.randomUUID().toString(); }   // the same words again keep their mark
            p.run(api -> api.answerNotice(n.id, words, sent[1]), now -> team(p));
        });
    }
}
