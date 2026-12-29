package com.thinkoff.tensorfold;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Reactions in a room, against the server running today (no "from", the phone's own handle) and the new one. */
public final class RoomReactionsTest {
    private static final String UP = RoomReactions.EMOJIS[0], HEART = RoomReactions.EMOJIS[1], FIRE = RoomReactions.EMOJIS[3];
    private static int passed = 0;

    private static void check(boolean cond, String what) {
        if (!cond) throw new AssertionError("FAIL: " + what);
        passed++;
    }

    private static Map<String, List<String>> has(String json) throws Exception { return RoomReactions.parse(new JSONObject(json)); }

    private static int count(RoomReactions r, String emoji) { return r.shown("m").getOrDefault(emoji, Collections.emptyList()).size(); }

    private static RoomReactions with(String json, String... me) throws Exception {
        RoomReactions r = new RoomReactions();
        r.me(Arrays.asList(me));
        r.polled("m", has(json), r.clock());
        return r;
    }

    public static void main(String[] args) throws Exception {
        String anna = "{\"" + UP + "\":[\"anna\"]}", both = "{\"" + UP + "\":[\"anna\",\"@fold\"]}";

        // What goes to the server
        check(RoomReactions.parse(null).isEmpty() && has("{\"x\":[]}").isEmpty(), "missing and empty reactions");
        check(RoomReactions.url("http://h:3005/", "phones", "id-1").equals("http://h:3005/api/v1/rooms/phones/messages/id-1/react"), "url");
        RoomReactions r = with(anna, "markus");
        r.tap("m", UP);
        RoomReactions.Ask a = r.next();
        JSONObject body = a.body();
        check(a.id.equals("m") && a.add && body.getString("emoji").equals(UP) && body.getBoolean("as_owner") && !body.has("remove"), "add");
        check(count(r, UP) == 2 && r.mine("m", UP), "shown at once");
        check(r.next() == null, "one request at a time");

        // New server: "from"
        check(r.answered(has("{\"" + UP + "\":[\"anna\",\"markus_p\"]}"), "markus_p"), "taken");
        check(r.mine("m", UP) && count(r, UP) == 2 && r.handles().contains("markus_p") && r.next() == null, "handle learned from the answer");
        r.tap("m", UP);
        a = r.next();
        check(!a.add && a.body().getBoolean("remove") && a.body().getBoolean("as_owner"), "a second tap removes");
        check(count(r, UP) == 1 && !r.mine("m", UP), "gone at once");
        check(r.answered(has(anna), "markus_p") && count(r, UP) == 1, "removed");

        // Today's server: the one new handle is this phone's
        r = with(anna, "markus");
        r.tap("m", UP);
        r.next();
        r.answered(has(both), "");
        check(r.mine("m", UP) && r.isMe("Fold") && !r.isMe("anna"), "handle learned from what is new");
        r = with(anna, "markus");
        r.tap("m", UP);
        r.next();
        r.polled("m", has(both), r.clock());   // the room was read between the request and its answer
        r.answered(has(both), "");
        check(r.isMe("fold"), "learned against the state before the request");
        r = with("{}");
        r.tap("m", UP);
        r.next();
        r.answered(has(both), "");
        check(!r.isMe("anna") && !r.isMe("fold"), "two new handles: nobody is guessed");
        r = with("{\"" + UP + "\":[\"@fold\"]}");
        r.tap("m", UP);
        r.next();
        r.answered(has("{\"" + UP + "\":[\"@fold\"]}"), "");
        check(r.mine("m", UP), "it was there already and is the only one");
        r = with(anna, "markus");
        r.tap("m", UP);
        r.next();
        r.answered(has("{\"" + UP + "\":[\"anna\",\"bo\",\"markus\"]}"), "");
        check(!r.isMe("bo"), "a known handle is there: the other new one is somebody else");

        // Anna reacted in the same moment and the phone's own handle was there, unknown: a wrong guess does not last
        String fold = "{\"" + UP + "\":[\"@fold\"]}";
        for (boolean newServer : new boolean[]{false, true}) {
            r = with(fold, "markus");
            r.tap("m", UP);
            r.next();
            r.answered(has(both), "");
            check(r.isMe("anna") && !r.handles().contains("anna"), "taken for the phone, but only as a guess");
            RoomReactions later = with(anna, "markus");
            later.guess(r.guess());
            later.tap("m", UP);
            later.next();
            if (newServer) {
                check(later.answered(has(anna), "markus") && later.next().asPhone, "the owner has none: once more as the phone");
                check(later.answered(has(anna), "fold"), "nothing to tell");
            } else check(later.answered(has(anna), ""), "nothing to tell");
            check(!later.isMe("anna") && later.guess() == null && count(later, UP) == 1 && later.next() == null, "Anna's stays, and is hers");
            later.tap("m", UP);
            check(later.next().add, "the next tap adds");
            later.answered(has(newServer ? "{\"" + UP + "\":[\"anna\",\"markus\"]}" : both), newServer ? "markus" : "");
            check(later.mine("m", UP) && !later.isMe("anna"), "now it is this person's");
        }
        r = with("{}", "markus");
        r.guess("anna");
        r.tap("m", UP);
        r.next();
        r.answered(has(fold), "");
        check(r.isMe("fold") && !r.isMe("anna"), "added without the guessed handle: the guess is replaced");
        r.tap("m", UP);
        r.next();
        check(r.answered(has("{}"), "") && r.isMe("fold"), "a right guess stays after a removal");
        r.tap("m", UP);
        r.next();
        r.answered(has("{\"" + UP + "\":[\"markus\"]}"), "markus");
        check(r.isMe("fold"), "and on a newer server");

        // Made under the phone's handle before, removed on the new server: once more as the phone
        r = with(both, "markus", "fold");
        r.tap("m", UP);
        r.next();
        check(r.answered(has(both), "markus"), "not finished yet");
        a = r.next();
        check(a != null && !a.add && a.asPhone && !a.body().has("as_owner"), "again as the phone");
        check(count(r, UP) == 1, "still shown as gone");
        check(r.answered(has(anna), "fold") && r.next() == null && !r.mine("m", UP), "gone");
        // Made on the web page, today's server cannot remove it for the phone
        r = with("{\"" + UP + "\":[\"markus\"]}", "markus");
        r.tap("m", UP);
        r.next();
        check(!r.answered(has("{\"" + UP + "\":[\"markus\"]}"), ""), "it stays, which is told");
        check(r.mine("m", UP) && r.next() == null, "and shown");

        // Quick taps
        r = with(anna, "markus");
        r.tap("m", UP);
        r.next();
        r.tap("m", UP);
        check(count(r, UP) == 1, "two taps: without");
        r.answered(has("{\"" + UP + "\":[\"anna\",\"markus\"]}"), "markus");
        check(count(r, UP) == 1, "the first answer does not bring it back");
        a = r.next();
        check(a != null && !a.add, "then the removal goes");
        r.answered(has(anna), "markus");
        check(count(r, UP) == 1 && r.next() == null, "settled");
        r.tap("m", UP);
        r.next();
        r.tap("m", UP);
        r.tap("m", UP);
        r.answered(has("{\"" + UP + "\":[\"anna\",\"markus\"]}"), "markus");
        check(r.next() == null && r.mine("m", UP), "three taps are one");
        r = with("{}", "markus");
        r.tap("m", UP);
        r.tap("m", HEART);
        r.next();
        r.answered(has("{\"" + UP + "\":[\"markus\"]}"), "markus");
        check(r.mine("m", HEART) && r.next().emoji.equals(HEART), "two emojis one after the other");

        // Failure
        r = with(anna, "markus");
        r.tap("m", UP);
        r.next();
        check(r.failed() && count(r, UP) == 1 && !r.mine("m", UP) && r.next() == null, "a failure puts the old state back");
        r.tap("m", UP);
        r.next();
        r.tap("m", UP);
        check(!r.failed() && !r.next().add, "the server may have it: the removal still goes");

        // Reading the room
        r = with(anna, "markus");
        r.tap("m", UP);
        int before = r.clock();
        r.next();
        r.polled("m", has(anna), before);
        check(r.mine("m", UP), "an older reading does not hide a tap");
        r.answered(has("{\"" + UP + "\":[\"anna\",\"markus\"]}"), "markus");
        r.polled("m", has(anna), before);
        check(r.mine("m", UP), "nor its answer");
        r.polled("m", has("{\"" + FIRE + "\":[\"bo\"]}"), r.clock());
        check(count(r, UP) == 0 && count(r, FIRE) == 1, "a newer one counts");
        r = with("{\"\u2705\":[\"bo\"],\"" + FIRE + "\":[\"bo\"],\"" + UP + "\":[\"bo\"]}");
        check(r.shown("m").keySet().toString().equals("[" + UP + ", " + FIRE + ", \u2705]"), "always the same order");

        System.out.println("RoomReactionsTest: " + passed + "/" + passed + " checks passed");
    }
}
