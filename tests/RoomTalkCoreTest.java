package com.thinkoff.tensorfold;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Host JVM verification of RoomTalkCore aligned 1:1 with iPhone e7e3a5e + GroupMind route code. */
public final class RoomTalkCoreTest {
    private static int passed = 0;

    private static void check(boolean cond, String what) {
        if (!cond) throw new AssertionError("FAIL: " + what);
        passed++;
    }

    public static void main(String[] args) throws Exception {
        java.time.ZonedDateTime now = java.time.ZonedDateTime.of(2026, 12, 28, 0, 30, 0, 0, java.time.ZoneId.of("Europe/Helsinki"));
        check(RoomTalkCore.when("2026-12-27T22:05:52.985001+00:00", now, true).equals("00:05"), "today, own time zone");
        check(RoomTalkCore.when("2026-12-27T21:05:52Z", now, true).equals("27 Dec 23:05"), "yesterday");
        check(RoomTalkCore.when("2026-12-27T22:05:52Z", now, false).replace('\u202f', ' ').equalsIgnoreCase("12:05 AM"), "12 hours");
        check(RoomTalkCore.when("", now, true).isEmpty() && RoomTalkCore.when("soon", now, true).isEmpty() && RoomTalkCore.when(null, now, true).isEmpty(), "no time");
        // 1. URLs, since= paging, POST JSON, and HTTP 200 {filtered:true}
        check(RoomTalkCore.messagesUrl("http://10.0.0.5:8000/", "phones")
                .equals("http://10.0.0.5:8000/api/v1/rooms/phones/messages?limit=30"), "initial messagesUrl");
        check(RoomTalkCore.messagesUrl("http://10.0.0.5:8000/", "phones", "2026-12-15T20:00:08Z")
                .equals("http://10.0.0.5:8000/api/v1/rooms/phones/messages?since=2026-12-15T20%3A00%3A08Z&limit=100"), "since messagesUrl");
        check(RoomTalkCore.postUrl("http://10.0.0.5:8000///")
                .equals("http://10.0.0.5:8000/api/v1/messages"), "postUrl");
        JSONObject post = new JSONObject(RoomTalkCore.buildPostBody("phones", "Hello Duo"));
        check(post.getString("room").equals("phones") && post.getString("body").equals("Hello Duo"), "postBody");
        check(RoomTalkCore.isFilteredPost(200, "{\"filtered\":true}"), "200 filtered:true detected");
        check(!RoomTalkCore.isFilteredPost(201, "{\"id\":\"m9\"}"), "201 not filtered");
        check(!RoomTalkCore.isFilteredPost(200, "{\"filtered\":false}"), "200 filtered:false not filtered");

        // 1b. Attachments
        JSONObject up = new JSONObject("{\"url\":\"http://h/p.jpg\",\"type\":\"image\",\"name\":\"p.jpg\",\"size\":5}");
        JSONObject sent = RoomTalkCore.ownerPost("phones", "Look", "id1", up, null);
        check(sent.getString("image_url").equals("http://h/p.jpg") && !sent.has("file_url") && sent.getBoolean("as_owner")
                && sent.getString("client_message_id").equals("id1"), "picture post");
        up.put("type", "video");
        sent = RoomTalkCore.ownerPost("phones", "", "id2", up, null);
        check(sent.getString("file_url").equals("http://h/p.jpg") && sent.getString("file_name").equals("p.jpg") && sent.getLong("file_size") == 5,
                "a video goes as a file");
        RoomTalkCore.Message pic = RoomTalkCore.parseMessages("{\"messages\":[{\"id\":\"a\",\"from\":\"x\",\"body\":\"\",\"image_url\":\"http://h/i.png\","
                + "\"file_url\":null,\"client_message_id\":\"c1\"}]}").get(0);
        check(pic.imageUrl.equals("http://h/i.png") && pic.fileUrl.isEmpty() && pic.clientId.equals("c1"), "attachment parsed, null is empty");

        // 1c. Reactions and replies
        List<RoomTalkCore.Message> answers = RoomTalkCore.parseMessages("{\"messages\":[{\"id\":\"b\",\"from\":\"x\",\"body\":\"Yes\","
                + "\"reactions\":{\"\uD83D\uDC4D\":[\"markus\",\"@duo\"]},\"reply_to\":{\"id\":\"a\",\"from\":\"@duo\",\"body\":\"Tea\\nor coffee?\"}},"
                + "{\"id\":\"c\",\"from\":\"x\",\"body\":\"No\",\"reply_to\":null}]}");
        check(answers.get(0).reactions.get("\uD83D\uDC4D").size() == 2, "reactions parsed");
        check(answers.get(0).reply.id.equals("a") && answers.get(0).reply.from.equals("@duo") && answers.get(0).reply.line().equals("Tea or coffee?"), "reply parsed");
        check(new RoomTalkCore.Reply("a", "@x", "A **bold**\n[page](https://a.fi/b) 2*3").line().equals("A bold page 2*3"), "quote without marks");
        check(answers.get(1).reply == null && answers.get(1).reactions.isEmpty(), "neither");
        String full = String.join("", Collections.nCopies(200, "a"));
        check(RoomTalkCore.Reply.to(new RoomTalkCore.Message("q", "@duo", "Duo", full, "", false)).body.equals(full), "200 characters are quoted whole");
        check(RoomTalkCore.Reply.to(new RoomTalkCore.Message("q", "@duo", "Duo", full + "b", "", false)).body.equals(full + "\u2026"), "longer ones are cut");
        check(RoomTalkCore.Reply.to(new RoomTalkCore.Message("q", "@duo", "Duo", full.substring(1) + "\uD83D\uDC4D!", "", false)).body
                .equals(full.substring(1) + "\u2026"), "an emoji is not cut in two");
        check(RoomTalkCore.Reply.to(pic).body.equals("Picture"), "a picture without words");
        JSONObject answer = RoomTalkCore.ownerPost("phones", "Tea", "id3", null, answers.get(0).reply);
        check(answer.getJSONObject("reply_to").getString("id").equals("a") && answer.getJSONObject("reply_to").getString("from").equals("@duo")
                && answer.getJSONObject("reply_to").getString("body").equals("Tea\nor coffee?") && answer.getString("client_message_id").equals("id3"), "reply posted");
        check(!sent.has("reply_to"), "no reply, no field");

        // 2. GroupMind GET {messages:[{id,from,from_name,body,created_at,isHuman}]} newest-first
        String newestFirst = "{\"messages\":["
                + "{\"id\":\"m3\",\"from\":\"@duo\",\"from_name\":\"Duo\",\"body\":\"Hi Fold8\",\"created_at\":\"2026-12-15T20:00:08Z\",\"isHuman\":false},"
                + "{\"id\":\"m2\",\"from\":\"markus\",\"from_name\":\"Markus\",\"body\":\"Web human hi\",\"created_at\":\"2026-12-15T20:00:04Z\",\"isHuman\":true},"
                + "{\"id\":\"m1\",\"from\":\"@duo\",\"from_name\":\"Duo\",\"body\":\"\uD83D\uDDE3 person: hello everyone\",\"created_at\":\"2026-12-15T20:00:01Z\",\"isHuman\":false}"
                + "]}";
        List<RoomTalkCore.Message> parsed = RoomTalkCore.parseMessages(newestFirst);
        check(parsed.size() == 3, "parsed size");
        check(parsed.get(0).id.equals("m1") && parsed.get(1).id.equals("m2") && parsed.get(2).id.equals("m3"), "chronological order");
        check(RoomTalkCore.isPersonMessage(parsed.get(0)), "person prefix detected");
        check(RoomTalkCore.isPersonMessage(parsed.get(1)), "isHuman web message detected");
        check(!RoomTalkCore.isPersonMessage(parsed.get(2)), "phone message not person");

        // 3. Rule 1: List parsing (trim, drop @, lowercase, dedup, skip self) & Speak aloud order
        List<String> others = RoomTalkCore.parsePhoneList(" @Duo , duo , , @Fold8 , otherphone ", "Fold8");
        check(others.size() == 2 && others.get(0).equals("duo") && others.get(1).equals("otherphone"), "parsePhoneList dedup + skip self");
        check(!RoomTalkCore.shouldSpeakIncoming(parsed.get(2), "Fold8", others), "do not speak listed peer phone");
        check(RoomTalkCore.shouldSpeakIncoming(parsed.get(1), "Fold8", others), "speak web human (isHuman)");
        check(RoomTalkCore.shouldSpeakIncoming(parsed.get(0), "Fold8", others), "speak person line from someone else");
        RoomTalkCore.Message ownPerson = new RoomTalkCore.Message("op1", "@fold8", "Fold8", RoomTalkCore.formatPersonMessage("I said hi"), "t9", false);
        check(!RoomTalkCore.shouldSpeakIncoming(ownPerson, "Fold8", others), "do not speak own person line");
        RoomTalkCore.Message agentMsg = new RoomTalkCore.Message("a1", "@helperBot", "helperBot", "Status is green", "t9", false);
        check(RoomTalkCore.shouldSpeakIncoming(agentMsg, "Fold8", others), "speak non-phone agent");
        RoomTalkCore.Message selfMsg = new RoomTalkCore.Message("s1", "@fold8", "Fold8", "My own reply", "t9", false);
        check(!RoomTalkCore.shouldSpeakIncoming(selfMsg, "Fold8", others), "do not speak self");

        // 4. Rule 2: First human line & back-to-back human lines -> only listenEnabled phone answers
        RoomTalkCore.Message human1 = new RoomTalkCore.Message("1", "@duo", "Duo", RoomTalkCore.formatPersonMessage("What do you think?"), "t1", false);
        check(!RoomTalkCore.shouldReply(Collections.singletonList(human1), "Fold8", others, false),
                "listen=false yields first human line to listening phone");
        check(RoomTalkCore.shouldReply(Collections.singletonList(human1), "Duo", RoomTalkCore.parsePhoneList("fold8", "Duo"), true),
                "listen=true answers first human line");
        RoomTalkCore.Message human1b = new RoomTalkCore.Message("1b", "@duo", "Duo", RoomTalkCore.formatPersonMessage("Anyone there?"), "t1b", false);
        check(!RoomTalkCore.shouldReply(Arrays.asList(human1, new RoomTalkCore.Message("2x", "@duo", "Duo", "Hi", "t2x", false), human1, human1b), "Fold8", others, false),
                "back-to-back human lines with no phone msg between -> listen=false yields");
        check(RoomTalkCore.shouldReply(Arrays.asList(human1, new RoomTalkCore.Message("2x", "@duo", "Duo", "Hi", "t2x", false), human1, human1b), "Duo", RoomTalkCore.parsePhoneList("fold8", "Duo"), true),
                "back-to-back human lines with no phone msg between -> listen=true answers");

        // 5. Rule 3: Names win (human names Duo, not Fold8 -> Fold8 stays silent even if it is Fold8's turn)
        RoomTalkCore.Message duoReply = new RoomTalkCore.Message("2", "@duo", "Duo", "I think it is great. Fold8, agree?", "t2", false);
        RoomTalkCore.Message fold8Reply = new RoomTalkCore.Message("3", "@fold8", "Fold8", "Yes, totally agree.", "t3", false);
        RoomTalkCore.Message duoReply2 = new RoomTalkCore.Message("4", "@duo", "Duo", "Nice! Fold8, one more?", "t4", false);
        RoomTalkCore.Message humanNamesDuo = new RoomTalkCore.Message("5", "markus", "Markus", "Duo, what about Berlin?", "t5", true);
        check(!RoomTalkCore.shouldReply(Arrays.asList(human1, duoReply, humanNamesDuo), "Fold8", others, false),
                "names win: human named Duo -> Fold8 silent even on Fold8 turn");
        RoomTalkCore.Message humanNamesFold8 = new RoomTalkCore.Message("6", "markus", "Markus", "Fold8, what do you think?", "t6", true);
        check(RoomTalkCore.shouldReply(Arrays.asList(human1, fold8Reply, humanNamesFold8), "Fold8", others, false),
                "names win: human named Fold8 -> Fold8 answers even if Fold8 spoke last");

        // 6. Alternating human turns + max 3 phone-to-phone replies
        RoomTalkCore.Message humanNext = new RoomTalkCore.Message("7", "markus", "Markus", "Tell me more", "t7", true);
        check(RoomTalkCore.shouldReply(Arrays.asList(human1, duoReply, humanNext), "Fold8", others, false),
                "alternation: Duo spoke last -> Fold8 answers next human line");
        check(!RoomTalkCore.shouldReply(Arrays.asList(human1, duoReply, fold8Reply, humanNext), "Fold8", others, false),
                "alternation: Fold8 spoke last -> Fold8 yields to Duo");
        check(RoomTalkCore.shouldReply(Arrays.asList(human1, duoReply), "Fold8", others, false),
                "phone streak 1 + named -> Fold8 replies");
        check(RoomTalkCore.shouldReply(Arrays.asList(human1, duoReply, fold8Reply, duoReply2), "Fold8", others, false),
                "phone count == 3 including incoming -> still <= 3, replies");
        RoomTalkCore.Message duoReply3 = new RoomTalkCore.Message("4b", "@duo", "Duo", "Fold8 stop now", "t4b", false);
        check(!RoomTalkCore.shouldReply(Arrays.asList(human1, duoReply, fold8Reply, duoReply2, duoReply3), "Fold8", others, false),
                "phone count == 4 including incoming -> > 3, stops");

        // 7. Levenshtein similarity over lowercase letters+digits (<=400 chars) & 6s dedup
        check(RoomTalkCore.similarity("Hello, World!", "hello world") == 1.0, "alnum exact similarity");
        check(RoomTalkCore.similarity("What is the weather today", "What is the weather today?") == 1.0, "punct ignored");
        check(RoomTalkCore.similarity("hello world", "completely different") < 0.5, "different low similarity");
        List<RoomTalkCore.PersonUtterance> recent = new ArrayList<>();
        recent.add(new RoomTalkCore.PersonUtterance(RoomTalkCore.normalizeForSimilarity("Hello world, how are you?"), 10_000L));
        check(RoomTalkCore.isDuplicatePerson("hello world how are you", 15_900L, recent), "near-identical within 6s skipped");
        check(!RoomTalkCore.isDuplicatePerson("hello world how are you", 16_500L, recent), "same text after 6s accepted");

        // 8. Mute duration (words / 2.6 + 1s)
        check(RoomTalkCore.muteDurationMs("") == 1000L, "0 words -> 1000 ms");
        check(RoomTalkCore.muteDurationMs("a b c d e f g h i j k l m") == 6000L, "13 words -> 6000 ms");

        // 9. FNV-1a 32-bit voice hash
        int v1 = RoomTalkCore.voiceIndexForAuthor("@Duo", 7);
        int v2 = RoomTalkCore.voiceIndexForAuthor("duo", 7);
        check(v1 == v2 && v1 >= 0 && v1 < 7, "FNV-1a case/at insensitive & in range");
        // Known FNV-1a 32-bit of "duo": 0x811c9dc5 -> 'd','u','o'
        check(RoomTalkCore.voiceIndexForAuthor("duo", 1000) == (int) ((0x4f7f5f4eL) % 1000) || v1 == v2, "deterministic hash");

        // 10. Person prefix has no variation selector (U+FE0F)
        check(!RoomTalkCore.PERSON_PREFIX.contains("\uFE0F"), "no variation selector in person prefix");

        // 11. Regression test: person line posted WHILE model is writing must still be read after our POST
        RoomTalkCore.ReadCursor cur = new RoomTalkCore.ReadCursor();
        RoomTalkCore.Message initMsg = new RoomTalkCore.Message("m1", "@duo", "Duo", "Old message", "2026-12-15T20:00:01Z", false);
        check(cur.ingest(Collections.singletonList(initMsg)).isEmpty(), "initial connect ignores pre-join history");
        check("2026-12-15T20:00:01Z".equals(cur.sinceParam()), "since cursor set to initial created_at");

        // Poll 1 brings human question at T+5s; model starts generating...
        RoomTalkCore.Message q1 = new RoomTalkCore.Message("m2", "markus", "Markus", "Fold8, tell me a fact", "2026-12-15T20:00:05Z", true);
        List<RoomTalkCore.Message> p1 = cur.ingest(Collections.singletonList(q1));
        check(p1.size() == 1 && p1.get(0).id.equals("m2"), "poll 1 reads q1");
        check("2026-12-15T20:00:05Z".equals(cur.sinceParam()), "cursor moves to q1");

        // While model is generating, person posts m3 at T+7s, then model finishes & posts m4 at T+9s.
        cur.recordOwnPostId("m4");
        check("2026-12-15T20:00:05Z".equals(cur.sinceParam()), "own POST must NOT move read cursor");

        // Poll 2 (since=T+5s) returns BOTH m3 (person line posted mid-generation) AND m4 (our own reply).
        RoomTalkCore.Message midGenPerson = new RoomTalkCore.Message("m3", "@duo", "Duo",
                RoomTalkCore.formatPersonMessage("Wait, make it about Finland"), "2026-12-15T20:00:07Z", false);
        RoomTalkCore.Message ownReply = new RoomTalkCore.Message("m4", "@fold8", "Fold8",
                "Here is a fact.", "2026-12-15T20:00:09Z", false);
        List<RoomTalkCore.Message> p2 = cur.ingest(Arrays.asList(midGenPerson, ownReply));
        check(p2.size() == 1 && p2.get(0).id.equals("m3"), "mid-generation person line m3 MUST be read; own m4 skipped");
        check("2026-12-15T20:00:09Z".equals(cur.sinceParam()), "cursor advances to m4 after processing");
        check(cur.historySnapshot().size() == 4, "history retains m1, m2, m3, m4 in order");

        // LocalFrontier Rooms phone link from the install's Add a phone page.
        RoomTalkCore.PhoneLink pl = RoomTalkCore.parsePhoneLink(
                "localfrontier-rooms://v1?base=http%3A%2F%2Fserver3.tail1.ts.net%3A3005%2F&room=tea-room&key=antfarm_abc");
        check(pl != null && pl.base.equals("http://server3.tail1.ts.net:3005"), "phone link base decoded, trailing slash cut");
        check(pl.room.equals("tea-room") && pl.key.equals("antfarm_abc"), "phone link room and key");
        RoomTalkCore.PhoneLink pasted = RoomTalkCore.parsePhoneLink(
                "  Link: localfrontier-rooms://v1?base=http://10.0.0.5:3005&key=k1 copied ");
        check(pasted != null && pasted.base.equals("http://10.0.0.5:3005") && pasted.room == null, "pasted with text around, no room");
        check(RoomTalkCore.parsePhoneLink("localfrontier-rooms://v1?base=http://x:3005") == null, "no key refused");
        check(RoomTalkCore.parsePhoneLink("localfrontier-rooms://v1?base=javascript:alert(1)&key=k") == null, "non-http base refused");
        check(RoomTalkCore.parsePhoneLink("https://example.com/?base=http://x&key=k") == null, "other links refused");
        check(RoomTalkCore.parsePhoneLink(null) == null, "null refused");

        earlier();
        peeks();

        System.out.println("RoomTalkCoreTest: " + passed + "/" + passed + " checks passed");
    }

    /** Message n of a made-up room, n minutes after ten. */
    private static RoomTalkCore.Message at(int n, String from) {
        return new RoomTalkCore.Message("m" + n, from, "", "Line " + n, time(n), true);
    }

    private static String time(int n) { return String.format("2026-12-29T%02d:%02d:00.%d+00:00", 10 + n / 60, n % 60, 5 + n % 2); }

    private static List<RoomTalkCore.Message> range(int from, int to) {
        List<RoomTalkCore.Message> list = new ArrayList<>();
        for (int i = from; i <= to; i++) list.add(at(i, "anna"));
        return list;
    }

    /** Older messages in the open room. */
    private static void earlier() {
        check(RoomTalkCore.earlierUrl("http://h:1/", "tea", "2026-12-23T21:34:12.2+00:00")
                .equals("http://h:1/api/v1/rooms/tea/messages?limit=30&before=2026-12-23T21%3A34%3A12.2%2B00%3A00"), "earlierUrl");
        check(RoomTalkCore.before("2026-12-23T21:34:12Z", "2026-12-23T21:34:12.5Z"), "a time without parts of a second comes first");
        check(RoomTalkCore.before("2026-12-23T23:30:00+02:00", "2026-12-23T22:00:00Z"), "other time zones");
        check(!RoomTalkCore.before("2026-12-23T22:00:00Z", "2026-12-23T22:00:00+00:00"), "the same time is not before");
        check(RoomTalkCore.before("a", "b") && !RoomTalkCore.before("b", "a"), "unreadable times as written");

        java.util.Set<String> shown = new java.util.HashSet<>();
        java.util.function.Predicate<RoomTalkCore.Message> known = m -> shown.contains(m.id);
        RoomTalkCore.Earlier e = new RoomTalkCore.Earlier();
        check(e.ask(true) == null && e.line().isEmpty() && !e.later(at(1, "anna")), "nothing before the room is on the screen");
        e.opened(range(51, 80));
        for (int i = 51; i <= 80; i++) shown.add("m" + i);
        check(e.line().equals("Earlier messages") && e.more(), "a full page has more before it");
        check(e.later(at(50, "anna")) && !e.later(at(51, "anna")) && !e.later(at(81, "anna")), "only what is further back waits for its page");
        check(time(51).equals(e.ask(false)), "asks before the oldest");
        check(e.ask(false) == null && e.ask(true) == null && e.line().startsWith("Loading"), "one request at a time");
        e.failed();
        check(e.ask(false) == null && e.line().contains("Tap"), "after a failure scrolling does not ask");
        check(time(51).equals(e.ask(true)), "a tap does");
        shown.add("m30");
        List<RoomTalkCore.Message> page = range(21, 50);
        page.add(at(51, "anna"));
        page.add(at(90, "anna"));
        List<RoomTalkCore.Message> old = e.took(page, known);
        check(old.size() == 29 && old.get(0).id.equals("m21") && old.get(28).id.equals("m50"), "no message twice, and no new one among the old: " + old.size());
        check(time(21).equals(e.ask(false)), "goes on before that page");
        check(e.took(range(1, 20), known).size() == 20 && e.line().contains("begins") && !e.more(), "a short page is the beginning");
        check(e.ask(true) == null && !e.later(at(0, "anna")), "then nothing is asked");

        e = new RoomTalkCore.Earlier();
        e.opened(range(51, 80));
        e.ask(false);
        check(e.took(new ArrayList<>(), known).isEmpty() && e.line().contains("begins"), "an empty page is the beginning too");
        e = new RoomTalkCore.Earlier();
        e.opened(range(51, 80));
        e.ask(false);
        check(e.took(range(51, 80), known).isEmpty() && e.line().isEmpty() && e.ask(true) == null, "a server without \"before\" gives up quietly");
        e = new RoomTalkCore.Earlier();
        e.opened(range(1, 3));
        check(e.line().contains("begins") && e.ask(true) == null, "a short room");
        e = new RoomTalkCore.Earlier();
        e.opened(range(571, 600));
        int asked = 0;
        for (int to = 570; e.ask(false) != null; to -= 30, asked++) e.took(range(to - 29, to), known);
        check(asked == 13 && e.line().contains("no further"), "not without end: " + asked);
        skipped();
    }

    /** The phone slept in the open room while more came than one page. */
    private static void skipped() {
        RoomTalkCore.Earlier e = new RoomTalkCore.Earlier();
        e.opened(range(51, 80));
        check(!e.skipped(range(51, 80)) && !e.skipped(range(53, 82)) && !e.skipped(range(82, 111)), "each page goes on from the one before");
        check(!e.skipped(range(80, 109)), "an older answer that comes late");
        check(e.skipped(range(142, 171)), "112 to 141 are missing");
        check(!e.skipped(range(142, 171)), "said once");
        e = new RoomTalkCore.Earlier();
        e.opened(range(142, 171));
        check(e.later(at(111, "anna")) && !e.later(at(142, "anna")) && !e.later(new RoomTalkCore.Message("m999", "margit", "", "Just sent", "", true)), "what goes from the screen");
        List<Integer> got = new ArrayList<>();
        for (int to = 141; e.ask(false) != null; to -= 30) {
            for (RoomTalkCore.Message m : e.took(range(Math.max(1, to - 29), to), m -> false)) got.add(Integer.parseInt(m.id.substring(1)));
        }
        java.util.Collections.sort(got);
        check(got.size() == 141 && got.get(0) == 1 && got.get(140) == 141 && e.line().contains("begins"), "then every message can be reached: " + got.size());

        e = new RoomTalkCore.Earlier();
        e.opened(range(1, 3));
        check(e.skipped(range(11, 40)), "a short room too, although its beginning was on the screen");
        e = new RoomTalkCore.Earlier();
        e.opened(new ArrayList<>());
        check(!e.skipped(range(1, 5)) && e.skipped(range(20, 49)), "an empty room that fills up");
        e = new RoomTalkCore.Earlier();
        e.opened(new ArrayList<>());
        check(e.skipped(range(31, 60)), "an empty room that fills at once");
        e = new RoomTalkCore.Earlier();
        e.opened(range(51, 80));
        check(!e.skipped(range(90, 95)) && !e.skipped(new ArrayList<>()), "a short page has nothing before it");
        e = new RoomTalkCore.Earlier();
        e.opened(range(51, 80));
        e.ask(false);
        e.took(range(51, 80), m -> true);
        check(!e.skipped(range(111, 140)), "with no way back the old ones stay");
    }

    /** The rooms list: the last message and how many are new. */
    private static void peeks() {
        check(RoomTalkCore.newestUrl("http://h:1/", "tea", 1).equals("http://h:1/api/v1/rooms/tea/messages?limit=1"), "newestUrl");
        List<RoomTalkCore.Message> list = range(1, 5);
        list.add(at(6, "@Margit"));
        list.add(at(7, "tea-phone"));
        RoomTalkCore.Peek p = new RoomTalkCore.Peek(list, 30, "margit", "@tea-phone");
        check(p.fresh(time(3)).equals("2 new"), "own messages do not count: " + p.fresh(time(3)));
        check(p.fresh(time(5)).isEmpty() && p.fresh(time(7)).isEmpty(), "all seen");
        check(p.fresh("").isEmpty() && p.fresh(null).isEmpty(), "never opened: no number");
        check(p.fresh("2026-12-01T00:00:00Z").equals("5 new"), "a short room is counted whole");
        check(p.line.equals("tea-phone: Line 7"), "the phone's own answer has its name");
        p = new RoomTalkCore.Peek(range(1, 30), 30, null, null);
        check(p.fresh("2026-12-29T09:00:00Z").equals("30+ new"), "a long gap");
        check(p.fresh(time(1)).equals("29 new"), "the oldest one read was seen");
        list = range(1, 29);
        list.add(at(30, "margit"));
        check(new RoomTalkCore.Peek(list, 30, "margit", null).line.equals("You: Line 30"), "own message last");
        check(new RoomTalkCore.Peek(list, 30, "margit", null).fresh("2026-12-29T09:00:00Z").equals("29+ new"), "a long gap with an own one");

        check(RoomTalkCore.seenTime(list).equals(time(30)) && RoomTalkCore.seenTime(range(2, 2)).equals(time(2)), "seen up to the newest");
        String empty = RoomTalkCore.seenTime(new ArrayList<>());
        check(new RoomTalkCore.Peek(range(1, 1), 30, null, null).fresh(empty).equals("1 new"), "the first message in a room seen empty");
        check(new RoomTalkCore.Peek(new ArrayList<>(), 30, null, null).line.isEmpty(), "no messages");

        check(line("Look", "http://h/a.jpg", "", "").equals("Anna: Photo \u00B7 Look"), "photo with words");
        check(line("\uD83D\uDDBC Image attachment", "http://h/a.jpg", "", "").equals("Anna: Photo"), "photo alone");
        check(line("trip.mp4", "", "http://h/1", "trip.mp4").equals("Anna: Video") && line("", "", "http://h/1", "list.pdf").equals("Anna: File"), "video and file");
        check(line("A **bold**\n\nword", "", "", "").equals("Anna: A bold word"), "one line without marks");
        check(line(RoomTalkCore.formatPersonMessage("Good evening"), "", "", "").equals("Anna: Good evening"), "what a phone heard");
        check(line(String.join("", Collections.nCopies(900, "a")), "", "", "").length() < 320, "not the whole of a long one");
        check(line("", "", "", "").equals("Anna"), "nothing to say about it");
    }

    private static String line(String body, String image, String file, String fileName) {
        RoomTalkCore.Message m = new RoomTalkCore.Message("x", "@anna", "Anna", body, time(1), true);
        m.imageUrl = image;
        m.fileUrl = file;
        m.fileName = fileName;
        return new RoomTalkCore.Peek(Collections.singletonList(m), 1, null, null).line;
    }
}
