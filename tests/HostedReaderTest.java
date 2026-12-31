package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** The open room's posts: order, older pages, hidden posts that come back, quotes, blocks. A plain list stands for the screen. */
public final class HostedReaderTest {
    private static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    /** Does with a list what CommunityRoom.change does with its bubbles. */
    static final class Screen {
        final HostedCore.Reader reader = new HostedCore.Reader();
        final List<Object> views = new ArrayList<>();
        int fresh;

        void change(List<HostedCore.Op> ops) {
            for (HostedCore.Op op : ops) {
                Object v = op.item.view;
                if (op.kind == HostedCore.Op.REMOVE) { check(views.remove(v), "what is removed was there"); continue; }
                Object now = new StringBuilder(op.item.message.body + (op.item.message.reply == null ? "" : ">" + op.item.message.reply.body) + (op.item.message.hidden ? "?" : ""));
                op.item.view = now;
                if (op.kind == HostedCore.Op.CHANGE) {
                    int at = views.indexOf(v);
                    check(at >= 0, "what changes was there");
                    views.set(at, now);
                    continue;
                }
                int at = op.next == null ? views.size() : views.indexOf(op.next.view);
                check(at >= 0, "the next one is on the screen");
                views.add(at, now);
                if (op.fresh) fresh++;
            }
        }

        String shown() {
            StringBuilder b = new StringBuilder();
            for (Object v : views) b.append(b.length() == 0 ? "" : " ").append(v);
            return b.toString();
        }
    }

    static JSONObject post(int seq) throws Exception { return post(seq, "m" + seq % 3, null); }

    static JSONObject post(int seq, String member, JSONObject reply) throws Exception {
        return new JSONObject().put("id", "p" + seq).put("seq", seq).put("from", "@" + member).put("from_name", member).put("kind", "person").put("member", member).put("body", "b" + seq)
                .put("created_at", String.format("2027-01-10T18:%02d:%02d.%03dZ", seq / 60000, seq / 1000 % 60, seq % 1000)).put("reply_to", reply == null ? JSONObject.NULL : reply);
    }

    static JSONObject quote(int seq, String member) throws Exception { return new JSONObject().put("id", "p" + seq).put("from", "@" + member).put("from_name", member).put("body", "b" + seq); }

    static JSONObject gone(int seq) throws Exception { return new JSONObject().put("id", "p" + seq).put("seq", seq).put("deleted", true); }

    static HostedCore.Answer answer(long cursor, boolean more, boolean reset, JSONObject... posts) throws Exception {
        JSONArray a = new JSONArray();
        for (JSONObject p : posts) a.put(p);
        return new HostedCore.Answer(new JSONObject().put("cursor", cursor).put("more", more).put("reset", reset).put("messages", a));
    }

    static JSONObject[] page(int newest, int count) throws Exception {
        JSONObject[] all = new JSONObject[count];
        for (int i = 0; i < count; i++) all[i] = post(newest - i);
        return all;
    }

    public static void main(String[] args) throws Exception {
        Screen s = new Screen();
        check(s.reader.cursor() < 0 && !s.reader.loaded() && !s.reader.older(), "nothing yet");
        s.change(s.reader.apply(answer(9, false, false, post(3), post(2), post(1))));
        check(s.shown().equals("b1 b2 b3") && s.reader.cursor() == 9 && !s.reader.older() && s.fresh == 0, "newest first from the server, oldest first on the screen: " + s.shown());
        s.change(s.reader.apply(answer(11, false, false, post(5), post(4))));
        check(s.shown().equals("b1 b2 b3 b4 b5") && s.fresh == 2, "new ones");

        // Hidden and put back; seen by its writer with a mark.
        s.change(s.reader.apply(answer(12, false, false, gone(2))));
        check(s.shown().equals("b1 b3 b4 b5"), "hidden for the others");
        s.change(s.reader.apply(answer(13, false, false, post(2))));
        check(s.shown().equals("b1 b2 b3 b4 b5"), "a hidden post comes back to its place");
        s.change(s.reader.apply(answer(14, false, false, post(5).put("hidden", true))));
        check(s.shown().endsWith("b5?"), "and its own writer sees that it is hidden");
        int size = s.views.size();
        Object same = s.views.get(size - 1);
        s.change(s.reader.apply(answer(15, false, false, post(5).put("hidden", true))));
        check(s.views.get(size - 1) == same, "nothing changed: not drawn again");

        // Deleted by this person: never back, also not from an answer that was on its way.
        s.change(s.reader.apply(answer(16, false, false, post(6, "m0", quote(4, "m1")), post(7, "m1", quote(3, "m0")))));
        check(s.shown().endsWith("b6>b4 b7>b3"), "quotes: " + s.shown());
        s.change(s.reader.deleted("p4"));
        check(s.shown().equals("b1 b2 b3 b5? b6 b7>b3"), "its quote goes with it: " + s.shown());
        s.change(s.reader.apply(answer(17, false, false, post(4), post(6, "m0", quote(4, "m1")))));
        check(s.shown().equals("b1 b2 b3 b5? b6 b7>b3"), "and stays away");

        // Blocked: their posts and the quotes of them.
        s.change(s.reader.hide("m0", "@m0"));
        check(s.shown().equals("b1 b2 b5? b7"), "blocked: " + s.shown());
        s.change(s.reader.apply(answer(18, false, false, post(9), post(8, "m2", quote(3, "m0")))));
        check(s.shown().equals("b1 b2 b5? b7 b8"), "also in an answer that was on its way: " + s.shown());

        // Own post: the answer to it and the waiting call, in both orders.
        HostedCore.Message mine = HostedCore.Message.sent(post(10), "me");
        s.change(s.reader.sent(mine));
        s.change(s.reader.apply(answer(20, false, false, post(10, "me", null).put("mine", true))));
        check(s.shown().endsWith("b8 b10") && s.reader.byId("p10").message.mine, "once only");
        s.change(s.reader.apply(answer(21, false, false, gone(11))));
        s.change(s.reader.sent(HostedCore.Message.sent(post(11), "me")));
        check(!s.shown().contains("b11"), "removed before the answer came");

        s.change(s.reader.apply(answer(3, false, true, post(2), post(1))));
        check(s.shown().equals("b1 b2") && s.reader.cursor() == 3, "a reset begins again");

        // Older pages.
        s = new Screen();
        s.change(s.reader.apply(answer(500, false, false, page(100, 30))));
        check(s.reader.older() && s.reader.before().equals(post(71).getString("created_at")), "there may be older ones");
        s.change(s.reader.apply(answer(501, false, false, post(20).put("hidden", true))));
        check(s.views.size() == 30, "a change of a post far above is not put in without its neighbours");
        s.change(s.reader.older(answer(999, false, false, page(70, 30))));
        check(s.reader.cursor() == 501 && s.views.size() == 60 && s.reader.older() && s.shown().startsWith("b41 "), "an older page never moves the mark");
        s.change(s.reader.apply(answer(502, false, false, gone(35))));
        s.change(s.reader.older(answer(999, false, false, page(40, 30))));
        check(s.views.size() == 89 && !s.shown().contains("b35 "), "removed while the older page was on its way");
        s.change(s.reader.older(answer(999, false, false, page(10, 10))));
        check(!s.reader.older() && s.shown().startsWith("b1 b2 "), "the beginning");
        s.change(s.reader.trim(50));
        check(s.views.size() == 50 && s.reader.older() && s.shown().startsWith("b51 ") && s.reader.newest() == 100, "after many hours the oldest go");
        s.change(s.reader.older(answer(999, false, false, page(50, 30))));
        check(s.views.size() == 79 && s.shown().startsWith("b21 "), "and come back, without the removed one");

        // A thousand rooms by chance: the screen is always what the server has, from its oldest line on.
        Random r = new Random(7);
        for (int run = 0; run < 1000; run++) {
            s = new Screen();
            List<int[]> posts = new ArrayList<>();   // number, change, state: 0 there, 1 hidden, 2 gone
            int change = 0, seq = 0;
            for (int i = r.nextInt(90); i > 0; i--) posts.add(new int[]{++seq, ++change, 0});
            Set<String> blocked = new HashSet<>();
            boolean first = true;
            for (int step = 0; step < 12; step++) {
                for (int i = r.nextInt(4); i > 0; i--) {
                    if (posts.isEmpty() || r.nextInt(3) == 0) { posts.add(new int[]{++seq, ++change, 0}); continue; }
                    int[] p = posts.get(r.nextInt(posts.size()));
                    if (p[2] == 2) continue;
                    p[2] = r.nextInt(5) == 0 ? 2 : 1 - p[2];
                    p[1] = ++change;
                }
                if (first || r.nextInt(3) > 0) {
                    List<JSONObject> got = new ArrayList<>();
                    if (first) {
                        for (int i = posts.size() - 1; i >= 0 && got.size() < HostedCore.PAGE; i--) if (posts.get(i)[2] == 0) got.add(post(posts.get(i)[0]));
                    } else {
                        List<int[]> by = new ArrayList<>(posts);
                        by.sort((a, b) -> a[1] - b[1]);
                        for (int[] p : by) if (p[1] > s.reader.cursor()) got.add(p[2] == 0 ? post(p[0]) : gone(p[0]));
                    }
                    s.change(s.reader.apply(answer(change, false, false, got.toArray(new JSONObject[0]))));
                    first = false;
                } else if (s.reader.older()) {
                    List<JSONObject> got = new ArrayList<>();
                    for (int i = posts.size() - 1; i >= 0 && got.size() < HostedCore.PAGE; i--) if (posts.get(i)[2] == 0 && post(posts.get(i)[0]).getString("created_at").compareTo(s.reader.before()) < 0) got.add(post(posts.get(i)[0]));
                    s.change(s.reader.older(answer(change + 1000, false, false, got.toArray(new JSONObject[0]))));
                }
                if (r.nextInt(8) == 0) s.change(s.reader.trim(20));
                if (r.nextInt(12) == 0) { String who = "m" + r.nextInt(3); blocked.add(who); s.change(s.reader.hide(who, "@" + who)); }
            }
            // One more answer: everything the server has changed.
            List<int[]> by = new ArrayList<>(posts);
            by.sort((a, b) -> a[1] - b[1]);
            List<JSONObject> got = new ArrayList<>();
            for (int[] p : by) if (p[1] > s.reader.cursor()) got.add(p[2] == 0 ? post(p[0]) : gone(p[0]));
            s.change(s.reader.apply(answer(change, false, false, got.toArray(new JSONObject[0]))));
            for (int i = 0; s.reader.older() && i < 20; i++) {
                got = new ArrayList<>();
                for (int k = posts.size() - 1; k >= 0 && got.size() < HostedCore.PAGE; k--) if (posts.get(k)[2] == 0 && post(posts.get(k)[0]).getString("created_at").compareTo(s.reader.before()) < 0) got.add(post(posts.get(k)[0]));
                s.change(s.reader.older(answer(0, false, false, got.toArray(new JSONObject[0]))));
            }
            List<String> want = new ArrayList<>();
            for (int[] p : posts) if (p[2] == 0 && !blocked.contains("m" + p[0] % 3)) want.add("b" + p[0]);
            check(s.shown().equals(String.join(" ", want)), "run " + run + "\n" + s.shown() + "\n" + String.join(" ", want));
        }
        check(new HostedCore.Message(post(1).put("phone", "ios")).phone.equals("iPhone") && new HostedCore.Message(post(1).put("phone", "android")).phone.equals("Android"), "the writer's phone");
        check(new HostedCore.Message(post(1)).phone.isEmpty() && new HostedCore.Message(post(1).put("phone", JSONObject.NULL)).phone.isEmpty() && new HostedCore.Message(post(1).put("phone", "watch")).phone.isEmpty(), "an unknown phone shows nothing");
        check(new HostedCore.Message(post(2, "m2", quote(1, "m1")).put("phone", "ios")).withoutReply().phone.equals("iPhone"), "the phone stays when a quote goes");
        check(Collections.emptyList().equals(new HostedCore.Reader().trim(5)), "nothing to trim");
        System.out.println("HostedReaderTest: " + n + " checks passed");
    }
}
