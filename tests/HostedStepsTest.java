package com.thinkoff.tensorfold;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** The steps of a person in the community, from the first tap to deleting everything, against the pretend server. */
public final class HostedStepsTest {
    private static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    static final class Codes implements HostedSteps.Codes {
        String next, own;
        boolean known;

        Codes(String own) { this.own = own; }

        @Override public String next() { return next; }
        @Override public String own() { return own; }
        @Override public boolean known() { return known; }
        @Override public String fresh() { own = HostedCore.returnCode(new SecureRandom()); known = false; return own; }
        @Override public void works(String code) { own = code; known = true; next = null; }
    }

    interface Try { void run() throws HostedApi.Problem; }

    static HostedApi.Problem no(Try t, String code) {
        try { t.run(); } catch (HostedApi.Problem p) { check(p.is(code), code + " / " + p.code + " " + p.getMessage()); return p; }
        throw new AssertionError(code + " was expected");
    }

    public static void main(String[] args) throws Exception {
        int[] reads = {HostedSteps.FAILED, HostedSteps.READ};
        AtomicInteger i = new AtomicInteger();
        check(HostedSteps.key(() -> reads[i.getAndIncrement()], false) == HostedSteps.KEEP, "one failed read does not cost the account");
        check(HostedSteps.key(() -> HostedSteps.FAILED, false) == HostedSteps.STOP && HostedSteps.key(() -> HostedSteps.FAILED, true) == HostedSteps.MAKE && HostedSteps.key(() -> HostedSteps.LOST, false) == HostedSteps.MAKE
                && HostedSteps.key(() -> HostedSteps.MISSING, false) == HostedSteps.MAKE, "keys");

        PretendCommunity c = new PretendCommunity(0);
        c.scene();
        SecureRandom r = new SecureRandom();
        String room = PretendCommunity.ROOM, code = HostedCore.returnCode(r);
        HostedApi anna = new HostedApiTest.Api(c.base, HostedCore.phoneKey(r));
        no(() -> anna.account(), "key");
        no(() -> anna.joinPublic(room, "Team", "2027-02", code), "name_reserved");
        check(no(() -> anna.joinPublic(room, "margit!", "2027-02", code), "name_taken").field("suggestion").equals("margit! K"), "a suggestion");
        c.lose = 1;
        no(() -> anna.joinPublic(room, "Anna", "2027-02", code), "offline");
        HostedCore.Joined j = anna.joinPublic(room, "Anna", "2027-02", code);
        check(j.name.equals("Anna") && j.handle.startsWith("@anna_") && c.people.stream().filter(p -> p.name.equals("Anna")).count() == 1, "a lost answer: joined once");
        check(HostedSteps.publicOnes(anna.rooms()).size() == 1, "in the room");

        // Reading, writing, answering, and the waiting call.
        HostedCore.Reader reader = new HostedCore.Reader();
        reader.apply(anna.messages(room, -1, 0, null));
        check(reader.items().size() == 30 && reader.older(), "the newest page");
        while (reader.older()) reader.older(anna.older(room, reader.before()));
        check(reader.items().size() == 46, "to the beginning: " + reader.items().size());
        HostedCore.Draft d = new HostedCore.Draft();
        d.words = "Hello everybody";
        c.lose = 1;
        no(() -> anna.post(room, d.words, d.once(), null, j.member), "offline");
        HostedCore.Answer a = anna.messages(room, reader.cursor(), 0, null);
        check(a.messages.size() == 1 && d.is(a.messages.get(0)), "the words are in the room, though the answer was lost");
        check(anna.post(room, d.words, d.once(), null, j.member).id.equals(a.messages.get(0).id), "a second try is the same post");
        reader.apply(a);
        new Thread(() -> {
            try { Thread.sleep(300); c.post(c.rooms.get(room), c.called("Margit"), "Welcome!", c.rooms.get(room).posts.get(46), Instant.now()); } catch (Exception e) { throw new IllegalStateException(e); }
        }).start();
        a = anna.messages(room, reader.cursor(), 20, null);
        check(a.messages.size() == 1 && a.messages.get(0).toMe && a.messages.get(0).reply.who(null).equals("Anna"), "an answer to this person wakes the waiting call");
        reader.apply(a);
        HostedCore.Look look = new HostedCore.Look(0, 0, 47, "", List.of(a));
        check(look.count == 1 && CommunityText.alertText(look.newest).equals("Margit: Welcome!"), "and is what a notification says");

        // Block, unblock, team, helper.
        HostedCore.Message helper = null, team = null;
        for (HostedCore.Item x : reader.items()) if (x.message.ai()) helper = x.message; else if (x.message.team()) team = x.message;
        check(helper.who().equals("Helper (AI)") && helper.badge.equals("helper"), "the helper is marked as AI");
        final String teamId = team.member, helperId = helper.member, margit = a.messages.get(0).member;
        no(() -> anna.block(room, teamId, true), "team_stays");
        anna.block(room, helperId, true);
        anna.block(room, margit, true);
        check(anna.account().blocked.size() == 2 && anna.room(room).helper.blocked, "blocked");
        anna.unblock(margit);
        check(anna.member(room, helperId).blocked && !anna.member(room, margit).blocked, "unblocked");
        check(anna.members(room, "").members.get(0).team() && anna.members(room, "").members.get(1).ai(), "the team and the helper come first");

        // Delete, report.
        String own = reader.byId(a.messages.get(0).reply.id).message.id;
        HostedSteps.deletePost(anna, room, own);
        HostedSteps.deletePost(anna, room, own);
        HostedSteps.deletePost(anna, room, "not-there");
        check(anna.report(room, null, margit, "private", "").startsWith("R-") && anna.reports().length() == 1, "reported");
        no(() -> anna.post(room, "Call 0049 170 1234567", "x1", null, ""), "filtered");
        no(() -> anna.post(room, "See example.com", "x2", null, ""), "link_too_early");
        anna.post(room, "This is mine", "x3", null, "");

        // What the team does.
        c.test(new org.json.JSONObject("{\"do\":\"hide\",\"as\":\"Anna\",\"automatic\":true}"));
        a = anna.messages(room, a.cursor, 0, null);
        HostedCore.Message last = a.messages.get(a.messages.size() - 1);
        check(last.hidden && a.you.notices == 1, "hidden, and only its writer sees it");
        HostedCore.Notices got = anna.notices("");
        check(got.unread == 1 && got.notices.get(0).automatic && got.notices.get(0).post.equals("This is mine"), "told");
        anna.readNotices(got.now);
        check(anna.notices("").unread == 0 && anna.account().notices == 0, "read");
        check(!anna.answerNotice(got.notices.get(0).id, "Why?", "a1").canAnswer, "answered");
        no(() -> anna.answerNotice(got.notices.get(0).id, "And?", "a2"), "answered");
        c.test(new org.json.JSONObject("{\"do\":\"silence\",\"as\":\"Anna\"}"));
        check(CommunityText.says(no(() -> anna.post(room, "Hi", "x4", null, ""), "silenced"), true, java.time.ZoneId.of("UTC")).startsWith("You can write again on "), "silenced");
        c.test(new org.json.JSONObject("{\"do\":\"speak\",\"as\":\"Anna\"}"));
        c.test(new org.json.JSONObject("{\"do\":\"pause\"}"));
        check(anna.messages(room, a.cursor, 0, null).paused(), "paused");
        no(() -> anna.post(room, "Hi", "x5", null, ""), "paused");
        c.test(new org.json.JSONObject("{\"do\":\"go\"}"));
        c.test(new org.json.JSONObject("{\"do\":\"terms\",\"now\":\"2027-03\"}"));
        no(() -> anna.post(room, "Hi", "x6", null, ""), "terms");
        anna.acceptTerms(anna.account().termsNow);
        anna.post(room, "Hi", "x6", null, "");

        // The code: shown only when it works; a new one ends the old one.
        Codes codes = new Codes(code);
        codes.known = true;
        check(HostedSteps.code(anna, codes).code.equals(code), "the code of the first day");
        codes.next = HostedCore.returnCode(r);
        String second = codes.next;
        check(HostedSteps.code(anna, codes).code.equals(second) && codes.next == null, "a new one");
        HostedApi phone2 = new HostedApiTest.Api(c.base, HostedCore.phoneKey(r));
        no(() -> phone2.recover(code), "code");
        HostedSteps.leave(anna, room);
        HostedSteps.leave(anna, room);
        no(() -> anna.messages(room, -1, 0, null), "not_found");
        check(phone2.recover(second).name.equals("Anna") && HostedSteps.back(phone2, room).size() == 1, "back on another phone, and into the room again");
        check(phone2.messages(room, -1, 0, null).messages.get(0).mine, "with the same posts");
        Codes lost = new Codes(code);
        lost.known = true;
        HostedSteps.Code fresh = HostedSteps.code(anna, lost);
        check(fresh.replaced && !fresh.code.equals(code), "a code that another phone ended is replaced, and the person is told");

        // Suspended: only the page of the team, and deleting.
        c.test(new org.json.JSONObject("{\"do\":\"suspend\",\"as\":\"Anna\",\"reason\":\"Threats.\"}"));
        no(() -> anna.messages(room, -1, 0, null), "suspended");
        check(anna.notices("").suspended && anna.notices("").notices.get(0).reason.equals("Threats.") && anna.recover(fresh.code).suspended, "can read why, also with the code on a new phone");
        check(anna.rooms().isEmpty() && HostedSteps.keepsKey(anna.account()), "a closed access: no public room, and the phone keeps its key");
        c.lose = 1;
        no(() -> HostedSteps.delete(anna, false), "offline");
        HostedSteps.delete(anna, true);
        HostedApi.Problem shut = no(() -> anna.joinPublic(room, "Anna", c.termsNow, code), "door_closed");
        check(!shut.field("until").isEmpty() && CommunityText.says(shut, true, java.time.ZoneOffset.UTC).contains("K-12AB34CD"), "the same phone does not come straight back, and reads the server's words");
        no(() -> HostedSteps.delete(anna, false), "key");
        no(() -> phone2.recover(second), "code");
        HostedApi stranger = new HostedApiTest.Api(c.base, HostedCore.phoneKey(r));
        c.test(new org.json.JSONObject("{\"do\":\"terms\",\"now\":\"2027-02\"}"));
        stranger.joinPublic(room, "Anna", "2027-02", code);
        check(!HostedSteps.keepsKey(stranger.account()), "everybody else gets a new key after deleting");
        c.test(new org.json.JSONObject("{\"do\":\"silence\",\"as\":\"Anna\",\"hours\":24,\"reason\":\"A break.\"}"));
        check(HostedSteps.keepsKey(stranger.account()), "somebody who cannot write keeps the key");
        for (HostedCore.Message m : stranger.messages(room, -1, 0, null).messages) check(!m.fromName.equals("Anna"), "nothing of the deleted account is left");

        // Not open in this country: nobody new, but whoever was here comes back, uses the code and can delete everything.
        HostedCore.Joined first = stranger.joinPublic(room, null, null, null);
        c.test(new org.json.JSONObject("{\"do\":\"speak\",\"as\":\"Anna\"}"));
        stranger.post(room, "From my balcony", "z1", null, "");
        HostedSteps.leave(stranger, room);
        c.test(new org.json.JSONObject("{\"do\":\"door\",\"is\":\"not_here\"}"));
        check(stranger.publicRooms().rooms.get(0).door.equals("not_here"), "the list says it");
        HostedApi nobody = new HostedApiTest.Api(c.base, HostedCore.phoneKey(r));
        no(() -> nobody.joinPublic(room, "Greta", "2027-02", HostedCore.returnCode(r)), "not_here");
        check(HostedSteps.again(stranger, room).member.equals(first.member), "back from another country, as the same person");
        HostedSteps.leave(stranger, room);
        HostedApi journey = new HostedApiTest.Api(c.base, HostedCore.phoneKey(r));
        check(journey.recover(code).name.equals("Anna") && HostedSteps.back(journey, room).size() == 1, "and with the code on another phone");
        HostedSteps.leave(journey, room);
        HostedSteps.delete(stranger, false);
        check(c.rooms.get(room).posts.stream().noneMatch(p -> !p.gone && p.body.equals("From my balcony")), "deleted from there, too");
        no(() -> HostedSteps.again(stranger, room), "key");
        c.test(new org.json.JSONObject("{\"do\":\"door\",\"is\":\"open\"}"));

        // Left without a post: after 30 days the account is gone, and the way back says so instead of asking for new terms.
        String gretas = HostedCore.returnCode(r);
        HostedApi greta = new HostedApiTest.Api(c.base, HostedCore.phoneKey(r));
        greta.joinPublic(room, "Greta", "2027-02", gretas);
        HostedSteps.leave(greta, room);
        HostedSteps.again(greta, room);
        HostedSteps.leave(greta, room);
        c.test(new org.json.JSONObject("{\"do\":\"expire\",\"as\":\"Greta\"}"));
        no(() -> greta.joinPublic(room, null, null, null), "terms");
        no(() -> HostedSteps.again(greta, room), "key");
        for (String door : new String[]{"closed", "not_here"}) {
            c.test(new org.json.JSONObject("{\"do\":\"door\",\"is\":\"" + door + "\"}"));
            no(() -> HostedSteps.again(greta, room), "key");
        }
        c.test(new org.json.JSONObject("{\"do\":\"door\",\"is\":\"open\"}"));
        String newCode = HostedCore.returnCode(r);
        check(greta.joinPublic(room, "Greta", "2027-02", newCode).name.equals("Greta"), "with the same phone and the old name as somebody new");

        // The old code, entered on a phone with an account of its own: the two become one.
        HostedApi second2 = new HostedApiTest.Api(c.base, HostedCore.phoneKey(r));
        second2.joinPublic(room, "Greta K", "2027-02", HostedCore.returnCode(r));
        second2.post(room, "From the new phone", "z2", null, "");
        check(second2.recover(newCode).name.equals("Greta") && HostedSteps.back(second2, room).size() == 1 && c.called("Greta K") == null, "the name of the code");
        HostedCore.Message moved = second2.messages(room, -1, 0, null).messages.get(0);
        check(moved.body.equals("From the new phone") && moved.mine && moved.fromName.equals("Greta"), "and the posts of both");

        HostedApi old = new HostedApi(c.base, HostedCore.phoneKey(r), HostedApi.appHeader(83));
        no(old::publicRooms, "app_too_old");
        c.stop();
        System.out.println("HostedStepsTest: " + n + " checks passed");
    }
}
