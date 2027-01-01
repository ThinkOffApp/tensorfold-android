package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;

/** Secrets, names, times, the message box, the look in the background, and every sentence for a refusal. */
public final class HostedCoreTest {
    private static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    private static HostedCore.Answer answer(long cursor, Object... posts) throws Exception {
        return new HostedCore.Answer(new JSONObject().put("cursor", cursor).put("messages", new JSONArray(Arrays.asList(posts))));
    }

    private static JSONObject post(String id, long seq, boolean mine, boolean toMe) throws Exception {
        return new JSONObject().put("id", id).put("seq", seq).put("from", "@margit_r223").put("from_name", "Margit").put("kind", "person").put("mine", mine).put("to_me", toMe).put("body", "Hello " + id);
    }

    private static JSONObject gone(String id, long seq) throws Exception { return new JSONObject().put("id", id).put("seq", seq).put("deleted", true); }

    private static HostedApi.Problem no(String code, Object... more) throws Exception {
        JSONObject o = new JSONObject();
        for (int i = 0; i < more.length; i += 2) o.put((String) more[i], more[i + 1]);
        return new HostedApi.Problem(400, code, "Server's words.", o, 0);
    }

    /** What the guard of local Rooms says; empty when it lets the request go. */
    private static String refuses(String url, String base) {
        try { HostedCore.homeOnly(url, "xfb_x", base); return ""; } catch (java.io.IOException e) { return e.getMessage(); }
    }

    public static void main(String[] args) throws Exception {
        SecureRandom r = new SecureRandom();
        String key = HostedCore.phoneKey(r), code = HostedCore.returnCode(r);
        check(HostedCore.isPhoneKey(key) && key.length() == 47 && !key.equals(HostedCore.phoneKey(r)), "key");
        check(HostedCore.isCode(code) && !code.equals(HostedCore.returnCode(r)), "return code");
        check(HostedCore.shown("abcdefghjkmnpqrstuvw").equals("ABCD-EFGH-JKMN-PQRS-TUVW"), "as it is shown");
        check(HostedCore.cleanCode(" abcd-EFGH jkmn\npqrs.tuvw ").equals("abcdefghjkmnpqrstuvw") && HostedCore.cleanCode(HostedCore.shown(code)).equals(code), "as it is typed");
        check(!HostedCore.isCode("abc") && !HostedCore.isCode(null), "too short");

        // Our server, and nothing else.
        String base = "https://rooms.localfrontier.app";
        for (String yes : new String[]{base, base + "/", "HTTPS://Rooms.LocalFrontier.App:443/api/v1/rooms", "http://rooms.localfrontier.app:443", base + "/x?y=1", "http://rooms.localfrontier.app", "http://rooms.localfrontier.app/api/v1/rooms",
                base + ":8443", "http://rooms.localfrontier.app:80", base + "/a b", " " + base + " ", base + "/a|b", base + "/%", base + "./x", base + "..", "https://anna@rooms.localfrontier.app/", "https://rooms%2Elocalfrontier.app",
                "https://rooms\u3002localfrontier.app", "https://\uff32ooms.localfrontier.app"}) {
            check(HostedCore.ours(yes, base) && HostedCore.ours(yes, "http://10.0.2.2:8787"), "ours: " + yes);
            check(refuses(yes, base).equals("this is the address of the community"), "refused at home: " + yes);
        }
        for (String not : new String[]{"http://192.168.1.20:3000", "https://localfrontier.app", "https://rooms.localfrontier.app.example.com", "https://example.com/rooms.localfrontier.app", "", "nonsense", null})
            check(!HostedCore.ours(not, base), "not ours: " + not);
        for (String home : new String[]{"http://192.168.1.20:3000/api/v1/rooms", "http://localhost:3000", "http://macbook.local:3000", "http://my_pc:3000", "http://[fe80::1]:3000", "http://[fe80::1%wlan0]:3000", "https://m\u00fcller.example", "https://rooms.localfrontier.app@example.com",
                "http://10.0.0.5:3000/a b"})
            check(refuses(home, base).isEmpty(), "home stays possible: " + home);
        for (String bad : new String[]{null, "", "nonsense", "https://", "https:///x", "https://rooms.localfrontier.app\\x", "https://rooms.localfrontier.app\t/", "https://a@b@rooms.localfrontier.app", "https://rooms.localfrontier.app%00", "https://rooms.localfrontier.app%2Fx"})
            check(!refuses(bad, base).isEmpty(), "nobody can say where it leads: " + bad);
        check(refuses("http://192.168.1.20:3000", "").isEmpty() && refuses(base, "").isEmpty() && refuses("nonsense", "").isEmpty(), "without the setting nothing changes for local Rooms");
        check(HostedCore.ours("http://10.0.2.2:8787/api", "http://10.0.2.2:8787") && !HostedCore.ours("http://10.0.2.2:3000", "http://10.0.2.2:8787") && HostedCore.ours(base, "http://10.0.2.2:8787"), "a test server, and still the real one");
        check(!HostedCore.ours(base, ""), "without the setting there is no server of ours");

        check(HostedCore.cleanName("  Anna \u00a0 K ").equals("Anna K") && HostedCore.letters("Anna \ud83d\ude00") == 6, "names");
        for (String bad : new String[]{"@anna", "a<b", "a\u202eb", "", "a\nb"}) check(!HostedCore.goodName(bad), "not possible: " + bad);
        check(HostedCore.goodName("J\u00f6rg \ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67") && HostedCore.goodName("\u1820nna"), "possible");

        // The message box: the same words keep their mark, others get a new one.
        HostedCore.Draft d = new HostedCore.Draft();
        d.words = "Hello";
        String once = d.once();
        check(once.equals(d.once()), "a second try is the same post");
        d.words = "Hello you";
        String other = d.once();
        check(!other.equals(once), "changed words are another post");
        d.reply = new HostedCore.Message(post("a", 1, false, false));
        check(!other.equals(d.once()), "and so is the same as an answer to somebody");
        HostedCore.Message back = new HostedCore.Message(post("b", 2, true, false).put("client_message_id", d.once()));
        check(d.is(back) && !d.is(new HostedCore.Message(post("c", 3, false, false).put("client_message_id", d.once()))), "found in the room though the answer was lost");
        d.words = "Hello you, and";
        check(!d.arrived() && d.words.equals("Hello you, and") && d.reply == null, "what was typed meanwhile stays");
        d.once();
        check(d.arrived() && d.words.isEmpty(), "sent: the box is empty");

        // The look in the background.
        HostedCore.Look l = new HostedCore.Look(10, 5, 0, "", Arrays.asList(answer(12, post("a", 6, false, true), post("b", 7, false, false), post("c", 8, true, true)), answer(14, post("d", 9, false, true))));
        check(l.count == 2 && l.newest.id.equals("d") && l.cursor == 14 && l.told == 9, "two are for this person, and not their own");
        l = new HostedCore.Look(14, 9, 0, "d", Collections.singletonList(answer(16, post("d", 9, false, true), gone("a", 6))));
        check(l.count == 0 && !l.takenBack && l.cursor == 16, "an old post that only changed is not told again");
        l = new HostedCore.Look(16, 9, 0, "d", Collections.singletonList(answer(17, gone("d", 9))));
        check(l.takenBack && l.newest == null, "taken back: the notification goes");
        l = new HostedCore.Look(17, 9, 20, "", Collections.singletonList(answer(30, post("e", 19, false, true), post("f", 21, false, true))));
        check(l.count == 1 && l.newest.id.equals("f"), "what was on the screen is not told");
        l = new HostedCore.Look(17, 9, 0, "", Arrays.asList(answer(30, post("e", 19, false, true)), answer(31, gone("e", 19))));
        check(l.count == 0, "posted and removed before the look");

        check(HostedCore.pauseMs(1, 0) == 4000 && HostedCore.pauseMs(2, 0) == 8000 && HostedCore.pauseMs(3, 0) == 16000 && HostedCore.pauseMs(9, 0) == 30000 && HostedCore.pauseMs(1, 60) == 60000 && HostedCore.pauseMs(1, 9999) == 600000, "pauses");
        ZoneId z = ZoneId.of("Europe/Berlin");
        Instant now = Instant.parse("2027-01-10T18:00:00Z");
        check(HostedCore.when("2027-01-10T08:05:00.000Z", now, z).equals("09:05") && HostedCore.when("2027-01-09T08:05:00.000Z", now, z).equals("9 Jan, 09:05") && HostedCore.when("x", now, z).isEmpty(), "times");
        check(HostedCore.until("2027-01-12T08:00:00.000Z", z).equals("12 January at 09:00") && HostedCore.until("", z).isEmpty(), "until");
        check(HostedCore.unread(5, 4) && !HostedCore.unread(4, 4), "new or not");

        // What a person reads.
        check(CommunityText.name("Helper", true).equals("Helper (AI)") && CommunityText.name("Helper (AI)", true).equals("Helper (AI)") && CommunityText.name("Anna", false).equals("Anna")
                && CommunityText.name("@anna_k3f9", false).equals("anna_k3f9"), "the AI label is the app's own");
        HostedCore.Member helper = new HostedCore.Member(new JSONObject().put("id", "h").put("name", "Helper").put("kind", "agent"));
        JSONObject to = new JSONObject().put("id", "q").put("from", "@helper").put("from_name", "Helper").put("body", "In the settings.");
        check(new HostedCore.Reply(to).who(helper).equals("Helper (AI)") && new HostedCore.Reply(to.put("kind", "agent")).who(null).equals("Helper (AI)") && new HostedCore.Reply(to.put("kind", "person").put("from_name", "Anna")).who(helper).equals("Anna"),
                "a quote of the helper is marked as AI, also when its post is not on the screen");
        check(CommunityText.calls("Helper, how", "Helper") && CommunityText.calls("@helper how", "Helper") && !CommunityText.calls("Helpers are nice", "Helper") && !CommunityText.calls("Dear Helper", "Helper"), "calls the helper");
        String[] codes = {"offline", "answer", "unread", "unavailable", "invalid", "key", "signed_out", "code", "suspended", "not_found", "too_long", "name_needed", "terms", "slow", "silenced", "app_too_old", "not_here",
                "door_closed", "paused", "link_too_early", "filtered", "name_taken", "name_reserved", "no_ai_here", "team_stays", "answered", "not_owner", "something_new"};
        for (String c : codes) for (boolean room : new boolean[]{true, false}) {
            String s = CommunityText.says(no(c), room, z);
            check(s.length() > 10 && s.endsWith(".") && !s.contains("Hosted") && !s.contains("\u2014") && !s.contains(c + ":"), c + ": " + s);
        }
        check(CommunityText.says(no("silenced", "until", "2027-01-12T08:00:00.000Z"), true, z).startsWith("You can write again on 12 January at 09:00."), "silenced until");
        check(CommunityText.says(no("filtered", "reason", "contact"), true, z).contains("phone numbers") && CommunityText.says(no("filtered", "reason", "secret"), true, z).contains("secret key"), "filtered");
        check(!CommunityText.says(no("not_found"), true, z).equals(CommunityText.says(no("not_found"), false, z)), "a post that is gone is not the room");
        for (String c : codes) check(CommunityText.nobodyThere(no(c)) == Arrays.asList("offline", "answer", "unavailable", "not_found").contains(c), "\"may not be open yet\" only when nobody is there: " + c);
        check(!(CommunityText.NOBODY + CommunityText.NOBODY_LOOK).contains("soon"), "without an answer the app does not say that it opens soon: that stays in the app after the opening");
        check(CommunityText.CLOSED_NOW.contains("right now") && CommunityText.CLOSED_LOOK.contains("If it has not opened yet"), "a closed door is no promise of an opening: the team can close it later too");
        check(CommunityText.says(new HostedApi.Problem(429, "slow", "", null, 30), true, z).contains("in a moment") && CommunityText.says(new HostedApi.Problem(429, "slow", "", null, 9000), true, z).contains("later"), "slow");
        for (String kind : new String[]{"post_hidden", "post_restored", "post_removed", "silenced", "suspended", "unsuspended", "report_decided", "message", "something_new"}) {
            String s = CommunityText.notice(new HostedCore.Notice(new JSONObject().put("id", "1").put("kind", kind).put("rule", 2).put("until", "2027-01-12T08:00:00.000Z").put("receipt", "R-1").put("decision", "removed")), z);
            check(s.endsWith(".") && !s.contains("null"), kind + ": " + s);
        }
        check(CommunityText.REASONS.length == 8 && CommunityText.reason("private").equals("Shares or asks for private things"), "reasons");
        check(CommunityText.reasons(true).size() == 8 && CommunityText.reasons(false).size() == 7, "one reason is only for an AI");
        for (String[] one : CommunityText.reasons(false)) check(!one[1].contains("AI"), "no AI answer to report where a person wrote: " + one[1]);
        check(CommunityText.reason("ai_content").equals("Bad AI answer"), "an earlier report keeps its words");
        StringBuilder all = new StringBuilder();
        for (java.lang.reflect.Field f : CommunityText.class.getDeclaredFields()) {
            f.setAccessible(true);
            Object v = f.get(null);
            all.append(v instanceof Object[] ? Arrays.deepToString((Object[]) v) : v).append('\n');
        }
        check(!all.toString().contains("\u2014") && !all.toString().contains("\u2013") && !all.toString().contains("[ ") && !all.toString().contains("TODO"), "no dashes and no open places in the texts");
        String stored = Arrays.deepToString(CommunityText.STORED);
        for (String must : new String[]{"which country you are in. We do not store the country", "as long as we need them to handle reports", "have not been used for a long time", "only for a short time", "stored in the EU", "What it refuses is not stored"}) check(stored.contains(must), "What we store says: " + must);
        for (String page : new String[]{stored, Arrays.toString(CommunityText.AFTER_RULES), CommunityText.LEAVE_KEEP, CommunityText.DELETE_ALL, CommunityText.ACCOUNT_GONE})
            check(!page.matches("(?s).*(\\d+ (more )?days|\\d+ year|(a|one) year|uthorities).*"), "no exact time that we would have to keep: " + page);
        check(stored.contains("stopped from writing or closed out") && stored.contains("if you were stopped from writing"), "What we store names a silence and a closed access");
        for (String[] page : new String[][]{{"House rules", Arrays.toString(CommunityText.AFTER_RULES)}, {"What we store", stored}}) check(!page[1].contains("AI helper"), page[0] + ": no AI at the start, as the terms say");
        check(CommunityText.LEAVE_KEEP.contains("If you have no posts, your account is deleted after a while."), "and so does the page for leaving");
        System.out.println("HostedCoreTest: " + n + " checks passed");
    }
}
