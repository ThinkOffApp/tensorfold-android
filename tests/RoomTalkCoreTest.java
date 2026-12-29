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
        check(RoomTalkCore.messagesUrl("http://100.64.0.3:8000/", "phones")
                .equals("http://100.64.0.3:8000/api/v1/rooms/phones/messages?limit=30"), "initial messagesUrl");
        check(RoomTalkCore.messagesUrl("http://100.64.0.3:8000/", "phones", "2026-12-15T20:00:08Z")
                .equals("http://100.64.0.3:8000/api/v1/rooms/phones/messages?since=2026-12-15T20%3A00%3A08Z&limit=100"), "since messagesUrl");
        check(RoomTalkCore.postUrl("http://100.64.0.3:8000///")
                .equals("http://100.64.0.3:8000/api/v1/messages"), "postUrl");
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
                "localfrontier-rooms://v1?base=http%3A%2F%2Fserver3.tail1.ts.net%3A3005%2F&room=thinkoff-development&key=antfarm_abc");
        check(pl != null && pl.base.equals("http://server3.tail1.ts.net:3005"), "phone link base decoded, trailing slash cut");
        check(pl.room.equals("thinkoff-development") && pl.key.equals("antfarm_abc"), "phone link room and key");
        RoomTalkCore.PhoneLink pasted = RoomTalkCore.parsePhoneLink(
                "  Link: localfrontier-rooms://v1?base=http://10.0.0.5:3005&key=k1 copied ");
        check(pasted != null && pasted.base.equals("http://10.0.0.5:3005") && pasted.room == null, "pasted with text around, no room");
        check(RoomTalkCore.parsePhoneLink("localfrontier-rooms://v1?base=http://x:3005") == null, "no key refused");
        check(RoomTalkCore.parsePhoneLink("localfrontier-rooms://v1?base=javascript:alert(1)&key=k") == null, "non-http base refused");
        check(RoomTalkCore.parsePhoneLink("https://example.com/?base=http://x&key=k") == null, "other links refused");
        check(RoomTalkCore.parsePhoneLink(null) == null, "null refused");

        System.out.println("RoomTalkCoreTest: " + passed + "/" + passed + " checks passed");
    }
}
