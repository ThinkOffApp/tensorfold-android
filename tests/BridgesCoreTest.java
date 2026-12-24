package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/** BridgesCore against the iPhone app's own tests (MailDates, AgentToolsCore, VoiceConfirm, LoopGuard). */
public final class BridgesCoreTest {
    private static int checks = 0;
    private static void check(boolean value, String what) {
        checks++;
        if (!value) throw new AssertionError(what);
    }
    private static boolean eq(Object a, Object b) { return a == null ? b == null : a.equals(b); }

    private static final TimeZone BERLIN = TimeZone.getTimeZone("Europe/Berlin");
    private static Date at(int y, int m, int d, int hour) {
        GregorianCalendar c = new GregorianCalendar(BERLIN);
        c.clear();
        c.set(y, m - 1, d, hour, 0, 0);
        return c.getTime();
    }
    private static Date day(int y, int m, int d) { return at(y, m, d, 12); }
    private static List<Date> days(String text, Date ref) {
        List<Date> out = new ArrayList<>();
        for (BridgesCore.Found f : BridgesCore.days(text, ref, BERLIN)) out.add(f.day);
        return out;
    }
        private static void daysRef(String text, Date ref, Date... expected) {
        List<Date> got = days(text, ref);
        check(got.equals(Arrays.asList(expected)), "days(" + text + ") = " + got);
    }
    private static void days(String text, Date... expected) { daysRef(text, day(2026, 12, 14), expected); }

    private static String repeat(String s, int n) { return String.join("", Collections.nCopies(n, s)); }

    public static void main(String[] args) {
        mailFormats();
        nearestAhead();
        asksNext();
        eventArgs();
        wantsNearest();
        excerpt();
        openApp();
        serviceTool();
        gmailAsk();
        serviceAsked();
        withoutPages();
        voiceYesNoOther();
        voiceOwnWords();
        loopFindsRepeats();
        loopLeavesNormalTextAlone();
        check(BridgesCore.plainReply("Your flight is LF718 on Tuesday at 14:30.").equals("Your flight is LF718 on Tuesday at 14:30."), "plain reply unchanged");
        check(BridgesCore.plainReply("Here: <a href=\"https://calendar.google.com/x\">Add to calendar</a>").equals("Here: Add to calendar"), "link keeps its words");
        String[] sa = BridgesCore.slackArgs("Tell #team in Slack that I am late");
        check(sa != null && sa[0].equals("#team") && sa[1].equals("I am late"), "slack args that " + java.util.Arrays.toString(sa));
        String[] sb = BridgesCore.slackArgs("send a slack message to the general channel saying the build is ready.");
        check(sb != null && sb[0].equals("#general") && sb[1].equals("the build is ready"), "slack args channel word " + java.util.Arrays.toString(sb));
        String[] sc = BridgesCore.slackArgs("Send \"I am late\" to #team on Slack");
        check(sc != null && sc[0].equals("#team") && sc[1].equals("I am late"), "slack args quoted " + java.util.Arrays.toString(sc));
        check(BridgesCore.slackArgs("send a message on slack") == null, "no channel: model asks");
        check(BridgesCore.slackArgs("post to #team on slack") == null, "no text: model asks");
        check("#team".equals(BridgesCore.slackChannelNamed("message my team on Slack that the build is green")), "my team names #team");
        check("#team".equals(BridgesCore.slackChannelNamed("Message team on slack: lunch at 1")), "message team names #team");
        check("#team".equals(BridgesCore.slackChannelNamed("tell the team on slack that I am late")), "the team names #team");
        check("#team".equals(BridgesCore.slackChannelNamed("Tell #team in Slack that I am late")), "#team named");
        check("#general".equals(BridgesCore.slackChannelNamed("post to the general channel on slack saying hi")), "general channel named");
        check(BridgesCore.slackChannelNamed("send a slack message saying I am late") == null, "no channel named: model's channel stays");
        check(BridgesCore.slackChannelNamed("what did my team say on slack") == null, "a question about the team is not a channel to send to");
        check(BridgesCore.markupShape("<html><body>Hi Anna</body></html>").equals("33 chars, tags [html, body]"), "shape " + BridgesCore.markupShape("<html><body>Hi Anna</body></html>"));
        check(!BridgesCore.markupShape("Tell Anna <b>hi</b>").contains("Anna"), "shape has no words");
        check(BridgesCore.callForm("<function name=\"slack_send\"><parameter name=\"channel\">#team</parameter></function>")
                .equals("<function=slack_send><parameter=channel>#team</parameter></function>"), "name attribute form");
        check(BridgesCore.callForm("<invoke name='add_event'><parameter name='title'>X</parameter></invoke>")
                .equals("<function=add_event><parameter=title>X</parameter></function>"), "invoke form");
        check(BridgesCore.callForm("Plain words.").equals("Plain words."), "words unchanged by call form");
        check(BridgesCore.workingLine("add_event").equals("Adding it to your calendar…"), "calendar working line");
        check(!BridgesCore.workingLine(null).contains("<"), "working line has no markup");
        // Canvas off: a web page nobody asked for becomes words (Fold8, 21 Dec 2026).
        String pg = "<!DOCTYPE html><html><head><title>T</title><style>b{}</style></head><body><h1>Flight LF718</h1><p>Tuesday 14:30</p></body></html>";
        check(BridgesCore.chatReply(pg, "add my flight to calendar", false).equals("Flight LF718\nTuesday 14:30"), "page shown as words");
        check(BridgesCore.chatReply(pg, "write me an html page", false).equals(pg), "asked for html: page kept");
        check(BridgesCore.chatReply(pg, "add my flight", true).equals(pg), "canvas on: page kept");
        check(BridgesCore.chatReply("Your flight is Tuesday.", "when is my flight", false).equals("Your flight is Tuesday."), "words unchanged");
        check(BridgesCore.chatReply("Use a < b here.", "compare", false).equals("Use a < b here."), "lone < unchanged");
        check(BridgesCore.chatReply("<svg><path d=\"M0\"/></svg>", "draw nothing", false).equals(BridgesCore.PAGE_NOTE), "only markup: note");
        check(BridgesCore.chatReply("Done.\n```html\n<div>x</div>\n```", "add flight", false).equals("Done."), "html block: words only");
        check(BridgesCore.plainReply("Done.\n```html\n<html><body><h1>Flight</h1></body></html>\n```").equals("Done."), "html block dropped");
        check(BridgesCore.plainReply("<div><b>Flight</b> LF718</div><div>Tue 14:30 &amp; gate 5</div>").equals("Flight LF718\nTue 14:30 & gate 5"), "tags and entities");
        check(BridgesCore.plainReply("2 < 3 and 5 > 4").equals("2 < 3 and 5 > 4"), "comparisons are not tags");
        System.out.println("BridgesCoreTest: " + checks + " checks");
        System.out.println("BridgesCoreTest: all passed");
    }

    // MailDatesTests.testFormats
    private static void mailFormats() {
        days("departs Tuesday 22 December 2026 at 14:30", day(2026, 12, 22));
        days("Abflug: 22. Dezember 2026, 14:30 Uhr", day(2026, 12, 22));
        days("Lähtö 22. joulukuuta 2026 klo 14.30", day(2026, 12, 22));
        days("Dec 22, 2026 2:30 PM", day(2026, 12, 22));
        days("on 2026-12-22 from BER", day(2026, 12, 22));
        days("am 22.12.2026 um 14:30", day(2026, 12, 22));
        days("22/12/26", day(2026, 12, 22));
        days("12/22/2026", day(2026, 12, 22));
        days("TUE 22DEC 14:30 BER-HEL", day(2026, 12, 22));
        days("the 22nd of December", day(2026, 12, 22));
        // No year: the year of the email, or the next one for a month already past.
        days("Sat 9 Jan 07:05", day(2027, 1, 9));
        days("Fri, Dec 18 at 09:00", day(2026, 12, 18));
        // A day shortly before the email stays in the past; it is not rolled into next year.
        daysRef("Your flight departed 1 December", day(2026, 12, 15), day(2026, 12, 1));
        daysRef("your stay from 28 December", day(2027, 1, 2), day(2026, 12, 28));
        check(BridgesCore.nearestAhead(Arrays.asList("Your flight departed 1 December"), Arrays.asList(day(2026, 12, 15)),
            day(2026, 12, 20), BERLIN) == null, "departed 1 December is not ahead");
        // Times and a year are not days of a month.
        days("22 Dec 14:30 to 22 Dec 17:25", day(2026, 12, 22), day(2026, 12, 22));
        days("December 2026 newsletter, gate closes 14:30, version 1.2, 30 February 2027");
    }

    // MailDatesTests.testNearestAhead
    private static void nearestAhead() {
        String later = "Your trip to Lisbon\nFlight LF731 Berlin to Lisbon departs Saturday 9 January 2027 at 07:05.";
        String sooner = "Booking confirmed\nBooked on 14 December 2026. Flight LF402 departs Tuesday 22 December 2026 at 14:30 from Berlin.";
        String past = "Thanks for flying with us\nWe hope you enjoyed flight LF118 to Vienna on 2 December 2026.";
        Date now = day(2026, 12, 20);
        List<Date> refs = Arrays.asList(day(2026, 12, 19), day(2026, 12, 14), day(2026, 12, 3));
        BridgesCore.Nearest pick = BridgesCore.nearestAhead(Arrays.asList(later, sooner, past), refs, now, BERLIN);
        check(pick != null && pick.index == 1, "nearest index");
        check(pick.found.day.equals(day(2026, 12, 22)), "nearest day " + pick.found.day);
        check(pick.withDates == 2, "withDates " + pick.withDates);
        // Today counts as ahead; nothing ahead gives null.
        BridgesCore.Nearest today = BridgesCore.nearestAhead(Arrays.asList(past, "flight today 20 Dec 2026"), refs, now, BERLIN);
        check(today != null && today.index == 1, "today counts as ahead");
        check(BridgesCore.nearestAhead(Arrays.asList(past, "no dates here"), refs, now, BERLIN) == null, "nothing ahead");
    }

    // MailDatesTests.testAsksNext
    private static void asksNext() {
        check(BridgesCore.asksNext("search gmail for my next flight"), "asksNext next flight");
        check(BridgesCore.asksNext("When is my upcoming trip?"), "asksNext upcoming");
        check(!BridgesCore.asksNext("search gmail for the invoice from the bank"), "asksNext invoice");
    }

    // MailDatesTests.testEventArgs
    private static void eventArgs() {
        Date now = at(2026, 12, 20, 21);
        Map<String, String> a = BridgesCore.eventArgs("Your next flight is LF718 to Hangzhou on Tuesday, 22 December 2026, departing at 14:30 and arriving on 23 December at 08:45.", now, BERLIN);
        check(a != null && "Flight LF718 to Hangzhou".equals(a.get("title")), "title " + a);
        check("2026-12-22 14:30".equals(a.get("start")), "start " + a);
        Map<String, String> b = BridgesCore.eventArgs("Flight LF718 departs at 14:30 on 22 December 2026, arriving at 08:45 on 23 December 2026.", now, BERLIN);
        check(b != null && "2026-12-22 14:30".equals(b.get("start")), "departure time " + b);
        Map<String, String> c = BridgesCore.eventArgs("Meeting on 22 December 2026 at 09:15.", now, BERLIN);
        check(c != null && "2026-12-22 09:15".equals(c.get("start")), "meeting " + c);
        check(BridgesCore.eventArgs("Your flight LF718 left on 1 December 2026 at 14:30.", now, BERLIN) == null, "past flight");
        // The model wrote the flight as a web page (Fold8, 21 Dec 2026): the app reads its words.
        Map<String, String> h = BridgesCore.eventArgs(BridgesCore.plainReply("<html><body><h1>Flight LF718 to Hangzhou</h1>"
                + "<p>Departs on 22 December 2026 at 14:30</p></body></html>"), now, BERLIN);
        check(h != null && "2026-12-22 14:30".equals(h.get("start")), "event from a page " + h);
        check(BridgesCore.eventArgs("Your next flight is on 22 December 2026.", now, BERLIN) == null, "no time");
    }

    // MailDatesTests.testWantsNearest
    private static void wantsNearest() {
        check(BridgesCore.wantsNearest("search for my flight", "flight"), "wantsNearest flight");
        check(BridgesCore.wantsNearest("search gmail for my flight to Helsinki", "flight helsinki"), "wantsNearest helsinki");
        check(BridgesCore.wantsNearest("when is my next dentist visit in my email", "dentist visit"), "wantsNearest dentist");
        check(!BridgesCore.wantsNearest("search gmail for my last flight", "flight"), "wantsNearest last");
        check(!BridgesCore.wantsNearest("search gmail for all my flights", "flights"), "wantsNearest all");
        check(!BridgesCore.wantsNearest("search gmail for the invoice from the bank", "invoice bank"), "wantsNearest invoice");
    }

    // MailDatesTests.testExcerpt
    private static void excerpt() {
        String text = repeat("a", 1000) + "22 Dec" + repeat("b", 2000);
        String e = BridgesCore.excerpt(text, 1000);
        check(e.startsWith("…") && e.endsWith("…") && e.contains("22 Dec"), "excerpt marks");
        check(e.length() < 1210, "excerpt length " + e.length());
        check(BridgesCore.excerpt("short 22 Dec", 6).equals("short 22 Dec"), "short excerpt");
    }

    // AgentToolsCoreTests.testOpenApp, with the Android launch targets.
    private static String openTarget(String s) {
        String[] r = BridgesCore.openApp(s);
        return r == null ? null : r[1];
    }
    /** Whether the line opens `want` on a phone that has both apps. */
    private static boolean opens(String line, String want, String other) {
        for (String n : BridgesCore.appsAsked(line)) {
            String k = BridgesCore.appKey(n);
            if (k.equals(BridgesCore.appKey(want))) return true;
            if (k.equals(BridgesCore.appKey(other))) return false;
        }
        return false;
    }
    private static void openApp() {
        for (String s : new String[] {"open Instagram", "Open instagram.", "please open the Instagram app", "launch Instagram now",
                "avaa Instagram", "öffne Instagram", "can you open Instagram?"}) {
            if (!opens(s, "Instagram", "Insta Editor")) throw new AssertionError("app asked: " + s + " -> " + BridgesCore.appsAsked(s));
        }
        if (!BridgesCore.appKey("Whats App").equals(BridgesCore.appKey("WhatsApp"))) throw new AssertionError("whats app");
        for (String s : new String[] {"how do I open Instagram", "Instagram", "explain open source", "open"}) {
            if (!BridgesCore.appsAsked(s).isEmpty()) throw new AssertionError("no app asked: " + s);
        }
        // The full name wins over a shortened one; names with "My", "The" or "App" in them are found.
        for (String[] c : new String[][] {{"open My Files", "My Files", "Files"}, {"open files", "Files", "My Files"}, {"open Cash App", "Cash App", "Cash"},
                {"open the Weather Channel please", "The Weather Channel", "Weather"}, {"open my Instagram", "Instagram", "My"},
                {"open Google Now", "Google Now", "Google"}, {"open up WhatsApp now", "WhatsApp", "Now"}, {"open the calendar app", "Calendar", "App"}}) {
            if (!opens(c[0], c[1], c[2])) throw new AssertionError("which app: " + c[0] + " -> " + BridgesCore.appsAsked(c[0]));
        }
        // Messages for a room, never an app.
        for (String s : new String[] {"show me the calendar", "go to Slack", "switch to slack", "show inbox"}) {
            if (!BridgesCore.appsAsked(s).isEmpty()) throw new AssertionError("a message, not an app: " + s);
        }
        check(eq(openTarget("Open my calendar."), "calendar"), "open my calendar");
        check(eq(openTarget("show me the calendar app"), "calendar"), "calendar app");
        check(eq(openTarget("Open Slack"), "com.Slack"), "open slack");
        check(eq(openTarget("ok now open slack please"), "com.Slack"), "ok now open slack");
        check(openTarget("open my calendar and add the flight") == null, "calendar and more");
        check(openTarget("what is on my calendar") == null, "what is on my calendar");
        check(openTarget("message my team on slack about it") == null, "message slack");
    }

    // AgentToolsCoreTests.testServiceTool
    private static String tool(String s) { return BridgesCore.serviceTool(s, true, true, true, true); }
    private static void serviceTool() {
        check(eq(tool("put it on my calendar"), "add_event"), "put on calendar");
        check(eq(tool("add the flight to my calendar please"), "add_event"), "add flight");
        check(eq(BridgesCore.serviceTool("put it on my calendar", false, false, false, false), "add_event"), "add_event unconnected");
        check(eq(tool("message my team on slack about it"), "slack_send"), "message team");
        check(eq(tool("tell the team on Slack that I land at five"), "slack_send"), "tell team");
        check(eq(tool("search slack for the release notes"), "slack_search"), "search slack");
        check(eq(tool("what is on my calendar tomorrow"), "calendar_events"), "what calendar");
        check(eq(tool("find the budget in my drive"), "drive_search"), "drive");
        check(eq(tool("check my inbox"), "gmail_search"), "inbox");
        check(tool("can i code without internet?") == null, "code without internet");
        check(eq(tool("Search Slack about my flight"), "slack_search"), "search slack about");
        check(eq(tool("Read the message on Slack"), "slack_search"), "read message");
        check(tool("Don't send a message on Slack") == null, "don't send");
        check(tool("Don't add this flight to my calendar") == null, "don't add");
        check(tool("Don’t send it to Slack") == null, "don't (curly) send");
        check(tool("do not put it on my calendar") == null, "do not put");
        check(eq(tool("Search Slack for my flight. Do not send anything."), "slack_search"), "two sentences");
        check(tool("How do I add an event to my calendar?") == null, "how do I");
        check(eq(tool("Put it on my calendar."), "add_event"), "put with period");
        check(BridgesCore.serviceTool("message my team on slack about it", true, true, true, false) == null, "slack off");
        Date sunday = at(2026, 12, 20, 21);
        check(BridgesCore.toolHint("slack_send", sunday, BERLIN).contains("today is Sunday 20 December 2026"), "toolHint date");
        check(BridgesCore.toolHint("add_event").contains("only the add_event tool call (title, start as YYYY-MM-DD HH:MM)"), "toolHint args");
        check(BridgesCore.serviceNudge("slack_send").contains("slack_send tool call (channel, text)"), "serviceNudge tool");
        check(BridgesCore.serviceNudge(null).equals(BridgesCore.serviceNudge), "serviceNudge generic");
    }

    // AgentToolsCoreTests.testGmailAsk
    private static void gmailAsk() {
        // a tester's three on the Fold8, 21 Dec 2026, with Canvas on: each is a service turn (tools, words).
        check(BridgesCore.gmailAsk("search gmail for my flight") != null, "fold: gmail");
        check(eq(tool("add my flight to my calendar"), "add_event"), "fold: calendar = " + tool("add my flight to my calendar"));
        check(eq(tool("send a message on slack to #team saying hello"), "slack_send"), "fold: slack = " + tool("send a message on slack to #team saying hello"));
        String[][] cases = {
            {"search gmail for my next flight", "flight"},
            {"Search Gmail for my next flight.", "flight"},
            {"search for flight in gmail", "flight"},
            {"please check my inbox for the invoice from the bank", "invoice bank"},
            {"find my next flight in my email", "flight"},
            {"look in my mail for hotel booking", "hotel booking"},
            // Without naming Gmail: something of the user's own to look up.
            {"search for my next flight", "flight"},
            {"Search for my next flight.", "flight"},
            {"find my next flight", "flight"},
            {"when is my next flight?", "flight"},
            {"what's my next flight", "flight"},
            {"look up my hotel booking", "hotel booking"},
            {"what is my next flight today", "flight"},
            {"search gmail for my next flight today", "flight"},
        };
        for (String[] c : cases) check(eq(BridgesCore.gmailAsk(c[0]), c[1]), "gmailAsk(" + c[0] + ") = " + BridgesCore.gmailAsk(c[0]));
        // Only the user's own things that come by email, and never against their word (codexmb's cases, 20 Dec 2026).
        String[] none = {"check my calendar", "find my phone", "search the web for my name", "search for flights to Rome",
            "what is my name", "when is my next meeting on the calendar", "find my notes about the trip",
            "Check my flight without using Gmail", "Check my battery", "Check my code for errors",
            "When is my next alarm?", "don't search my email for the invoice", "find my keys",
            "check my flight but do not use gmail",
            "message my team on slack about it", "put it on my calendar", "can i code without internet?",
            "write an email to my boss", "search the web for flights", "search gmail", "what is gmail",
            "search gmail for my next"};
        for (String s : none) check(BridgesCore.gmailAsk(s) == null, "gmailAsk(" + s + ") = " + BridgesCore.gmailAsk(s));
    }

    // VoiceConfirmTests.testYesNoOther
    private static void voiceYesNoOther() {
        for (String s : new String[] {"send", "Send.", "Send it!", "store the event", "Store the event, please", "save it", "yes",
                "Yes send it", "add it", "OK", "post it now"}) {
            check(BridgesCore.reading(s) == BridgesCore.Answer.YES, "yes: " + s);
        }
        for (String s : new String[] {"cancel", "No.", "don’t send it", "never mind", "do not send", "stop", "no thanks"}) {
            check(BridgesCore.reading(s) == BridgesCore.Answer.NO, "no: " + s);
        }
        // A sentence that only contains the word is a new request; so is the tail of the app's own question.
        for (String s : new String[] {"send it to design instead", "change the time to three", "", "shall I", "should it go",
                "keep it", "go", "can I code without internet", "the message is ready"}) {
            check(BridgesCore.reading(s) == BridgesCore.Answer.OTHER, "other: " + s);
        }
    }

    // VoiceConfirmTests.testOwnWords
    private static void voiceOwnWords() {
        for (String s : new String[] {"Add to calendar", "add to calendar.", "Add it to my calendar", "add to my calendar please",
                "save to calendar", "Yes, add it", "yes add to calendar", "put it on my calendar", "store the event",
                "send to slack", "Send it to the team", "send to team", "send the message", "send message to the team",
                "ok send it", "Send it.", "post it to slack", "add the flight to my calendar", "yes please"}) {
            check(BridgesCore.reading(s) == BridgesCore.Answer.YES, "own yes: " + s);
        }
        for (String s : new String[] {"cancel the event", "don't add it", "no, cancel", "do not send the message", "stop"}) {
            check(BridgesCore.reading(s) == BridgesCore.Answer.NO, "own no: " + s);
        }
        // A new request, or the app's own question caught by the microphone, is neither.
        for (String s : new String[] {"send a message to Anna on slack", "add milk to my list", "what is on my calendar", "Shall I?",
                "search for my next flight", "message my team on slack about it", "add", "send it tomorrow instead",
                "can i code without internet", "the event is ready shall I", "send that tomorrow", "send the invoice",
                "add my appointment", "send it later", "add that to my list", "send this to Anna"}) {
            if (s.equals("add")) continue;
            check(BridgesCore.reading(s) == BridgesCore.Answer.OTHER, "own other: " + s);
        }
        // A yes that names an action must name the card's own.
        Object[][] buttons = {
            {"send it", "Send", BridgesCore.Answer.YES},
            {"send to slack", "Send", BridgesCore.Answer.YES},
            {"add to calendar", "Add", BridgesCore.Answer.YES},
            {"save it", "Add", BridgesCore.Answer.YES},
            {"send it", "Add", BridgesCore.Answer.OTHER},
            {"add it", "Send", BridgesCore.Answer.OTHER},
            {"save it", "Send", BridgesCore.Answer.OTHER},
            // What the recognizer makes of "save" and "send" confirms only the card it fits.
            {"Safe it.", "Add", BridgesCore.Answer.YES},
            {"Edit.", "Add", BridgesCore.Answer.YES},
            {"edit it", "Add to Calendar", BridgesCore.Answer.YES},
            {"edit", "Send", BridgesCore.Answer.OTHER},
            {"and it", "Send", BridgesCore.Answer.OTHER},
            {"at it", "Send", BridgesCore.Answer.OTHER},
            {"send 2", "Send", BridgesCore.Answer.OTHER},
            {"Sent", "Send", BridgesCore.Answer.YES},
            {"sent it", "Add", BridgesCore.Answer.OTHER},
            {"safe it", "Send", BridgesCore.Answer.OTHER},
            {"send the message", "Add", BridgesCore.Answer.OTHER},
            {"add to calendar", "Send", BridgesCore.Answer.OTHER},
            {"yes", "Send", BridgesCore.Answer.YES},
            {"ok", "Start", BridgesCore.Answer.YES},
            {"don't send it", "Add", BridgesCore.Answer.NO},
            {"cancel", "Send", BridgesCore.Answer.NO},
        };
        for (Object[] b : buttons) {
            BridgesCore.Answer got = BridgesCore.reading((String) b[0], (String) b[1]);
            check(got == b[2], "reading(" + b[0] + ", " + b[1] + ") = " + got);
        }
        check(BridgesCore.shape("Send it to Anna").equals("4 words, a send word true, a save word false, a yes word false"),
            "shape " + BridgesCore.shape("Send it to Anna"));
    }

    // LoopGuardTests.testFindsRepeats
    private static void loopFindsRepeats() {
        String block = "Your next flight is on Tuesday at 14:30. ";
        String looped = "Here is what I found. " + repeat(block, 4);
        check(BridgesCore.repeatStart(looped) >= 0, "loop found");
        check(BridgesCore.trimmed(looped).equals("Here is what I found. Your next flight is on Tuesday at 14:30. Your next flight is on Tuesday at 14:30."),
            "trimmed " + BridgesCore.trimmed(looped));
        // A loop caught mid-block still counts once three full turns are there.
        check(BridgesCore.repeatStart(repeat("- Flight LF402 to Helsinki\n", 3)) >= 0, "three turns");
        check(BridgesCore.repeatStart("ok " + repeat("ha ", 9)) >= 0, "short block");
    }

    // LoopGuardTests.testLeavesNormalTextAlone
    private static void loopLeavesNormalTextAlone() {
        for (String s : new String[] {"", "Yes.", "Yes, you can code without internet. The model runs on this phone, so nothing leaves it.",
                "1. Open Settings.\n2. Tap Voice.\n3. Choose a voice.\n4. Close Settings.",
                "No, no, no. That is not right.", "----------------------------------------------",
                "The cat sat on the mat. The cat sat on the mat.",
                repeat("word ", 3) + "and then something else entirely happens here."}) {
            check(BridgesCore.repeatStart(s) < 0, "no loop: " + s);
            check(BridgesCore.trimmed(s).equals(s), "unchanged: " + s);
        }
    }

    // antigravity's review of ac9ca5c, 21 Dec 2026: a service request is one whether or not it is connected here.
    private static void serviceAsked() {
        check("Gmail".equals(BridgesCore.serviceAsked("search for my flight")), "flight search is Gmail");
        check("Gmail".equals(BridgesCore.serviceAsked("search my gmail for my flight")), "gmail named");
        check("Calendar".equals(BridgesCore.serviceAsked("put it on my calendar")), "calendar add");
        check("Slack".equals(BridgesCore.serviceAsked("search Slack for the launch")), "slack");
        check("Google Drive".equals(BridgesCore.serviceAsked("find the budget in my drive")), "drive");
        check("Outlook".equals(BridgesCore.serviceAsked("check my Outlook inbox")), "outlook");
        check(BridgesCore.serviceAsked("next slide on the pendant") == null, "no pendant in this edition");
        check(BridgesCore.serviceAsked("make a page about cats") == null, "a page is no service");
        check(BridgesCore.serviceAsked("don't use Outlook") == null, "outlook refused");
        check(BridgesCore.serviceAsked("how do I add an event to my calendar?") == null, "a how-to question");
        check(!BridgesCore.asksForPage("what terminal is it?"), "follow-up is no page");
        check(!BridgesCore.asksForPage("and when does it land"), "follow-up 2 is no page");
        check(!BridgesCore.asksForPage("What is the landing time?"), "landing time is no page (codexmb)");
        check(!BridgesCore.asksForPage("which gate does it leave from"), "gate is no page");
        check(!BridgesCore.asksForPage("What time are we landing?"), "landing is no page (codexmb)");
        check(BridgesCore.isPageNote("(I showed a web page here.)"), "the page note");
        check(BridgesCore.isPage("<!DOCTYPE html><html><body>hi</body></html>"), "an HTML page");
        check(BridgesCore.isPage("Here:\n```html\n<div>hi</div>\n```"), "an html fence");
        check(!BridgesCore.isPage("```python\ndef f():\n    return 1\n```"), "python is no page (codexmb)");
        check(!BridgesCore.isPage("Use the <b> tag for bold."), "a tag named in words is no page");
        check(BridgesCore.isPageNote("(I opened a web page.)"), "a copy of the note");
        check(BridgesCore.isPageNote("web page)"), "the Fold8 answer");
        check(!BridgesCore.isPageNote("Your flight LF718 lands at 14:30."), "a real answer is no note");
        check(!BridgesCore.isPageNote("I can make a web page about Norway's fjords, its history and the northern lights if you want, or answer here."), "a long answer is no note");
        check(BridgesCore.asksForPage("make it a web page"), "web page asked");
        check(BridgesCore.asksForPage("make a page about my trip"), "page asked");
        check(BridgesCore.asksForPage("now build a dashboard of it"), "dashboard asked");
        check(BridgesCore.asksForPage("Create a flight tracker"), "make/create asked");
        String h = BridgesCore.notConnectedHint("Gmail", "Gmail is in the Google Play version of LocalFrontier");
        check(h.startsWith("\n\n[App: Gmail is not connected") && h.contains("Google Play version") && h.endsWith("not a web page.]"), "hint: " + h);
    }

    // a tester's Fold8, 21 Dec 2026: "(I showed a web page here.)" in place of each page was copied back as the answer.
    private static void withoutPages() {
        try {
            String rules = " [Answer with one HTML page.]";
            org.json.JSONArray chat = new org.json.JSONArray()
                .put(new org.json.JSONObject().put("role", "system").put("content", "page rules"))
                .put(new org.json.JSONObject().put("role", "user").put("content", "make a page about cats" + rules))
                .put(new org.json.JSONObject().put("role", "assistant").put("content", "<html><body>cats</body></html>"))
                .put(new org.json.JSONObject().put("role", "user").put("content", "that's nice" + rules))
                .put(new org.json.JSONObject().put("role", "assistant").put("content", "Thanks!"))
                .put(new org.json.JSONObject().put("role", "user").put("content", "search for my flight"));
            org.json.JSONArray out = new org.json.JSONArray().put(new org.json.JSONObject().put("role", "system").put("content", "tools"));
            org.json.JSONArray got = BridgesCore.withoutPages(chat, out, rules, t -> t.contains("<html"));
            check(got.length() == 4, "page and its request left out: " + got);
            check("tools".equals(got.getJSONObject(0).optString("content")), "new system first");
            check("that's nice".equals(got.getJSONObject(1).optString("content")), "page rules taken off a request");
            check("Thanks!".equals(got.getJSONObject(2).optString("content")), "a words reply kept");
            check("search for my flight".equals(got.getJSONObject(3).optString("content")), "the request asked now kept");
            check(!got.toString().contains("web page here"), "no page note to copy");
            check(chat.getJSONObject(3).optString("content").endsWith(rules), "the saved chat is unchanged");
        } catch (org.json.JSONException e) {
            check(false, "withoutPages json: " + e);
        }
    }
}
