package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** What counts as "for me" in the rooms, never twice, and the words of the notification. The iPhone's RoomForMeTests has the same cases. */
public final class RoomAlertCoreTest {
    private static int passed;

    private static void check(boolean cond, String what) {
        if (!cond) throw new AssertionError("FAIL: " + what);
        passed++;
    }

    private static String time(int minute) { return String.format("2026-12-30T10:%02d:00.123456+00:00", minute); }

    private static RoomTalkCore.Message at(int minute, String from, String body) {
        return new RoomTalkCore.Message("m" + minute + from, from, from.equals("margit") ? "Margit" : "", body, time(minute), true);
    }

    private static RoomTalkCore.Message answer(int minute, String from, String to, String body) {
        RoomTalkCore.Message m = at(minute, from, body);
        m.reply = new RoomTalkCore.Reply("q", to, "Tea?");
        return m;
    }

    private static RoomAlertCore.For kind(RoomTalkCore.Message m) { return RoomAlertCore.forMe(m, "@Anna", "tea-phone"); }

    public static void main(String[] args) throws Exception {
        mention();
        forMe();
        marks();
        pages();
        rooms();
        words();
        System.out.println("RoomAlertCoreTest: " + passed + " checks passed");
    }

    private static void mention() {
        for (String yes : new String[]{"@anna", "Hi @anna.", "Hi @ANNA, tea?", "(@anna)", "@anna: see you", "@anna's cup", "Tea @anna", "@anna...",
                "@anna-", "x@anna.example and @anna", "\u00E4iti: @anna!", "@@anna", "@annabel @anna", "\uD83C\uDF75@anna\uD83C\uDF75",
                "@margit/@anna", "@anna/@margit", "@anna / tea", "@anna/", "@anna@", "https://tea.example/a @anna", "Hi.\n/@anna", "(and/@anna)"})
            check(RoomAlertCore.mentions(yes, "anna"), "a mention: " + yes);
        for (String no : new String[]{"anna", "@annabel", "@anna_b", "@anna-b", "@anna.b", "@anna2", "@anna\u00E4", "x@anna.example", "x@anna", "x.@anna", "x-@anna",
                "_@anna", "@ anna", "@ann", "", "@", "Nice: https://tea.example/@anna/123", "https://tea.example/@anna", "[Tea](https://tea.example/@anna)",
                "https://tea.example/?by=@anna", "tea.example/@anna", "@anna@tea.example", "@anna/tea", "npm i @anna/tea"})
            check(!RoomAlertCore.mentions(no, "anna"), "no mention: " + no);
        check(RoomAlertCore.mentions("Hi @anna lee!", "Anna Lee") && !RoomAlertCore.mentions("Hi @anna!", "Anna Lee"), "a handle with a space");
        check(RoomAlertCore.mentions("Hi @a.b+c", "@a.b+c") && !RoomAlertCore.mentions("Hi @axb+c", "a.b+c"), "a handle is no pattern");
        check(!RoomAlertCore.mentions("@ @", "@") && !RoomAlertCore.mentions("@", ""), "no handle");
    }

    private static void forMe() {
        check(kind(at(1, "margit", "Tea, @anna?")) == RoomAlertCore.For.MENTIONED, "mentioned");
        check(kind(answer(1, "margit", "anna", "Yes")) == RoomAlertCore.For.ANSWERED, "answered");
        check(kind(answer(1, "margit", "@ANNA", "Yes")) == RoomAlertCore.For.ANSWERED, "answered, with @ and in capitals");
        check(kind(answer(1, "margit", "anna", "Yes @anna")) == RoomAlertCore.For.ANSWERED, "both is an answer");
        check(kind(answer(1, "margit", "tea-phone", "Yes")) == RoomAlertCore.For.NO, "an answer to the phone's model");
        check(kind(answer(1, "margit", "tea-phone", "Ask @anna")) == RoomAlertCore.For.MENTIONED, "an answer to the model that names me");
        check(kind(at(1, "margit", "Hey @tea-phone")) == RoomAlertCore.For.NO, "the phone's model mentioned");
        check(kind(at(1, "margit", "Anna, tea?")) == RoomAlertCore.For.NO, "a name without @");
        check(kind(at(1, "margit", "")) == RoomAlertCore.For.NO, "nothing said");
        check(kind(at(1, "@anna", "I am @anna")) == RoomAlertCore.For.NO && kind(answer(1, "Anna", "anna", "More")) == RoomAlertCore.For.NO, "my own");
        check(kind(at(1, "@tea-phone", "Tea for @anna")) == RoomAlertCore.For.NO, "the phone's own model");
        check(kind(at(1, "tea-phone", RoomTalkCore.formatPersonMessage("hello @anna"))) == RoomAlertCore.For.NO, "what this phone heard");
        check(kind(at(1, "duo", RoomTalkCore.formatPersonMessage("hello @anna"))) == RoomAlertCore.For.MENTIONED, "what another phone heard");
        check(RoomAlertCore.forMe(at(1, "margit", "@anna"), null, null) == RoomAlertCore.For.NO
                && RoomAlertCore.forMe(at(1, "margit", "@"), " @ ", null) == RoomAlertCore.For.NO, "nobody known");
        check(RoomAlertCore.forMe(at(1, "margit", "@anna"), "anna", null) == RoomAlertCore.For.MENTIONED, "the phone's handle not known");
    }

    /** One look: what is told, and the mark after it. */
    private static RoomAlertCore.Mark look(RoomAlertCore.Mark was, String seen, List<RoomTalkCore.Message> room, int told, String what) {
        List<RoomTalkCore.Message> all = new ArrayList<>();
        RoomAlertCore.add(all, room, was.from(seen));
        String read = RoomAlertCore.read(seen, all, "anna");
        int mine = RoomAlertCore.mine(all, read, "anna", "tea-phone").size();
        check(mine == told, what + ": " + mine);
        return was.next(read, all, mine);
    }

    private static void marks() {
        List<RoomTalkCore.Message> room = new ArrayList<>(Arrays.asList(at(1, "margit", "@anna"), at(2, "margit", "Tea")));
        RoomAlertCore.Mark m = RoomAlertCore.Mark.first(room);
        check(m.told.equals(time(2)) && m.count == 0, "the first look is silent");
        m = look(m, "", room, 0, "nothing new");
        check(m.told.equals(time(2)), "nothing new moves nothing");
        room.add(answer(3, "margit", "anna", "Yes"));
        room.add(at(4, "margit", "Bye"));
        m = look(m, "", room, 1, "an answer");
        check(m.told.equals(time(4)) && m.count == 1, "told up to the newest message, also when that one is for nobody");
        m = look(m, "", room, 0, "never twice");
        check(m.count == 1, "it still waits");
        room.add(at(5, "margit", "@anna?"));
        m = look(m, time(1), room, 1, "one more");
        check(m.count == 2, "two wait");
        room.add(at(6, "margit", "@anna!"));
        room.add(at(7, "margit", "@anna!!"));
        m = look(m, time(6), room, 1, "one was on the screen");
        check(m.count == 1 && m.told.equals(time(7)), "the room was opened in between");
        m = look(m, time(8), room, 0, "seen further than told");
        check(m.count == 1, "no message, no change");

        room.add(at(9, "margit", "@anna tea or coffee?"));
        m = look(m, "", room, 1, "a question");
        check(m.count == 2, "two wait again");
        room.add(at(10, "margit", "@anna?"));
        room.add(answer(11, "@Anna", "margit", "Coffee please"));
        m = look(m, "", room, 0, "answered on another device");
        check(m.count == 0 && m.told.equals(time(11)), "her own message: she has read everything before it");
        room.add(at(12, "margit", "@anna here you are"));
        room.add(at(13, "tea-phone", "Tea is a drink"));
        m = look(m, "", room, 1, "after her own message");
        check(m.count == 1, "what she has answered is not counted, what her phone's model writes changes nothing");

        // A room that came after the switch was moved: its mark is the server's time at the first look.
        look(new RoomAlertCore.Mark("2026-12-30T10:00:59Z", 0), "", Arrays.asList(at(0, "margit", "@anna before"), at(1, "margit", "@anna are you coming?")), 1, "a new room");

        RoomAlertCore.Mark empty = RoomAlertCore.Mark.first(new ArrayList<>());
        check(!empty.told.isEmpty(), "an empty room was looked at");
        look(empty, "", Collections.singletonList(at(1, "margit", "@anna")), 1, "the first message in an empty room");

        check(RoomAlertCore.later("", time(1)).equals(time(1)) && RoomAlertCore.later(time(1), "").equals(time(1)) && RoomAlertCore.later("", "").isEmpty(), "later with an empty time");
        check(RoomAlertCore.later("2026-12-30T10:00:00Z", "2026-12-30T11:30:00+02:00").equals("2026-12-30T10:00:00Z"), "later across time zones");
    }

    private static void pages() {
        List<RoomTalkCore.Message> all = new ArrayList<>();
        check(RoomAlertCore.add(all, Arrays.asList(at(5, "margit", "@anna 5"), at(6, "margit", "6")), time(2)), "the newest page");
        check(RoomAlertCore.oldest(all).equals(time(5)), "the next page is before the oldest message");
        check(RoomAlertCore.add(all, Arrays.asList(at(2, "margit", "2"), at(3, "margit", "@anna 3"), at(4, "margit", "4")), time(2)), "the page before it");
        check(all.size() == 4, "not what was told before");
        check(!RoomAlertCore.add(all, Arrays.asList(at(5, "margit", "@anna 5"), at(6, "margit", "6")), time(2)), "a server without \"before\" sends the same page again");
        List<RoomTalkCore.Message> mine = RoomAlertCore.mine(all, "", "anna", null);
        check(mine.size() == 2 && mine.get(1).body.equals("@anna 5"), "the newest last, whatever the order of the pages");
        check(RoomTalkCore.betweenUrl("http://h:1/", "tea", time(2), time(5)).equals("http://h:1/api/v1/rooms/tea/messages"
                + "?since=2026-12-30T10%3A02%3A00.123456%2B00%3A00&limit=100&before=2026-12-30T10%3A05%3A00.123456%2B00%3A00"), "both times in the address");
        check(RoomTalkCore.betweenUrl("http://h:1", "tea", time(2), null).endsWith("&limit=100"), "the first page");
    }

    private static void rooms() {
        check(RoomAlertCore.turn(Arrays.asList("tea", "hike", "kitchen"), "").equals(Arrays.asList("hike", "kitchen", "tea")), "all rooms");
        check(RoomAlertCore.turn(Arrays.asList("tea", "hike", "kitchen"), "hike").equals(Arrays.asList("kitchen", "tea", "hike")), "on from the last one");
        check(RoomAlertCore.turn(Arrays.asList("tea", "hike"), "zoo").equals(Arrays.asList("hike", "tea")), "the last one was the last of all");
        check(RoomAlertCore.turn(new ArrayList<>(), "tea").isEmpty(), "no rooms");
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 45; i++) many.add(String.format("r%02d", i));
        java.util.Set<String> reached = new java.util.HashSet<>();
        String last = "";
        for (int look = 0; look < 3; look++) {
            List<String> turn = RoomAlertCore.turn(many, last);
            check(turn.size() == 20, "20 rooms in one look");
            last = turn.get(19);
            reached.addAll(turn);
            Collections.reverse(many);   // the server may sort them by what happened last
        }
        check(reached.size() == 45, "45 rooms in three looks");
    }

    private static void words() {
        RoomTalkCore.Message m = at(1, "margit", "See you\n**at six**");
        RoomAlertCore.Note n = new RoomAlertCore.Note("Kitchen", m, RoomAlertCore.For.ANSWERED, 1);
        check(n.title.equals("Margit answered you") && n.text.equals("Kitchen: See you at six"), "one answer: " + n.text);
        n = new RoomAlertCore.Note("Kitchen", at(1, "@duo", "@anna can you bring bread?"), RoomAlertCore.For.MENTIONED, 1);
        check(n.title.equals("duo mentioned you") && n.text.equals("Kitchen: @anna can you bring bread?"), "one mention, without a name");
        n = new RoomAlertCore.Note("Kitchen", m, RoomAlertCore.For.ANSWERED, 3);
        check(n.title.equals("3 for you in Kitchen") && n.text.equals("Margit: See you at six"), "several");
        RoomTalkCore.Message photo = at(1, "margit", "");
        photo.imageUrl = "http://h/a.jpg";
        check(new RoomAlertCore.Note("Kitchen", photo, RoomAlertCore.For.ANSWERED, 1).text.equals("Kitchen: Photo"), "a photo alone");
        check(new RoomAlertCore.Note("Kitchen", at(1, "", ""), RoomAlertCore.For.ANSWERED, 1).title.equals("Somebody answered you"), "nobody's name");
        check(new RoomAlertCore.Note("Kitchen", at(1, "", ""), RoomAlertCore.For.ANSWERED, 1).text.equals("Kitchen"), "nothing to say");
        String text = new RoomAlertCore.Note("Kitchen", at(1, "margit", String.join("", Collections.nCopies(900, "a"))), RoomAlertCore.For.MENTIONED, 1).text;
        check(text.length() == "Kitchen: ".length() + 161 && text.endsWith("\u2026"), "a long one is cut");

        check(RoomAlertCore.about("@anna").contains("writes @anna in a room") && RoomAlertCore.about(null).contains("your name with an @"), "what it does");
        check(RoomAlertCore.about("anna").contains("while the app is closed"), "when it tells");
        check(RoomAlertCore.limits(0).equals(RoomAlertCore.limits(20)) && RoomAlertCore.limits(20).contains("within half an hour. When the phone"), "one look for all rooms");
        check(RoomAlertCore.limits(21).contains("You are in 21, so") && RoomAlertCore.limits(40).contains("about every 30 minutes. When")
                && RoomAlertCore.limits(45).contains("about every 45 minutes.") && !RoomAlertCore.limits(45).contains("half an hour"), "the rooms take turns");
        for (String yes : new String[]{"http://192.168.1.20:3005", "HTTP://tea.example", "http://100.128.0.1", "http://100.63.0.1:3005", "http://tea.local/"})
            check(RoomAlertCore.unencrypted(yes) && RoomAlertCore.http(yes), "unencrypted: " + yes);
        for (String no : new String[]{"https://tea.example", "HTTPS://192.168.1.20"})
            check(!RoomAlertCore.unencrypted(no) && !RoomAlertCore.http(no), "encrypted: " + no);
        for (String vpn : new String[]{"http://100.64.0.1:3005", "http://100.127.255.1", "http://100.101.102.103:3005/x", "http://Tea.Tail1.ts.net:3005"})
            check(!RoomAlertCore.unencrypted(vpn) && RoomAlertCore.http(vpn), "http inside Tailscale: " + vpn);
        check(RoomAlertCore.last("", "").isEmpty() && RoomAlertCore.last("14:05", "").equals("Last looked at 14:05."), "last look");
        check(RoomAlertCore.last("14:20", RoomAlertCore.UNREACHED).equals("Could not reach your computer at 14:20. It tries again by itself."), "a look that failed");
    }
}
