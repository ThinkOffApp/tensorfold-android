package com.thinkoff.tensorfold;

import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** CalendarCore and GoogleText: the same cases and texts as the iPhone's CalendarCoreTests and GoogleCoreTests. */
public class CalendarCoreTest {
    static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    static CalendarCore.Request req(String from, String to, String q, String today) {
        return CalendarCore.request(from, to, q, today).request;
    }

    static boolean is(CalendarCore.Request r, String from, String to, String q) {
        return r != null && r.equals(new CalendarCore.Request(from, to, q));
    }

    public static void main(String[] a) {
        String T = "2026-12-19";
        check(CalendarCore.SCOPE.equals("https://www.googleapis.com/auth/calendar.readonly"), "calendar read-only scope only");
        check(CalendarCore.handles("calendar_events") && CalendarCore.handles("calendar_read") && !CalendarCore.handles("gmail_read"), "handles");

        // Date defaults: today to seven days ahead; only from: seven days after it.
        check(is(req("", "", "", T), "2026-12-19", "2026-12-26", ""), "default range");
        check(is(req("2027-01-05", "", "", T), "2027-01-05", "2027-01-12", ""), "from only");
        check(req("", "", "", "2028-02-25").to.equals("2028-03-03"), "leap year");
        check(is(req("today", "tomorrow", null, T), "2026-12-19", "2026-12-20", ""), "today, tomorrow");
        check(req("2026-12-21T09:00:00+01:00", "2026-12-22 18:00", "", T).from.equals("2026-12-21")
                && req("2026-12-21T09:00:00+01:00", "2026-12-22 18:00", "", T).to.equals("2026-12-22"), "a time after the date");
        check(req("next week", "", "", T) == null && req("2026-02-30", "", "", T) == null && req("", "2026-13-01", "", T) == null
                && req("2026-12-1", "", "", T) == null && req("2026-12-19x", "", "", T) == null, "not dates");
        check("the from date is not a date (use YYYY-MM-DD)".equals(CalendarCore.request("soon", "", "", T).error), "from error text");
        check("the to date is not a date (use YYYY-MM-DD)".equals(CalendarCore.request("", "someday", "", T).error), "to error text");
        check(req("2026-12-20", "2026-12-01", "", T).to.equals("2026-12-20"), "end before start: that day");
        check(req("2026-12-19", "2036-01-01", "", T).to.equals("2027-12-20"), "at most 366 days");
        check(req("", "", "  dentist  ", T).query.equals("dentist"), "words trimmed");
        check(req("", "", "x".repeat(300), T).query.length() == 200, "words cut to 200");
        Map<String, String> alias = new HashMap<>();
        alias.put("query", "dentist");
        check("dentist".equals(CalendarCore.words(alias)), "query understood as q");

        check(CalendarCore.addDays("2026-12-31", 1).equals("2027-01-01") && CalendarCore.addDays("2026-03-01", -1).equals("2026-02-28"), "add days");
        check(CalendarCore.weekday("2026-12-19").equals("Sat") && CalendarCore.weekday("2026-12-21").equals("Mon"), "weekday");
        ZoneId berlin = ZoneId.of("Europe/Berlin");
        check(CalendarCore.timeBound("2026-12-19", berlin).equals("2026-12-19T00:00:00+01:00"), "time bound winter");
        check(CalendarCore.timeBound("2026-07-01", berlin).equals("2026-07-01T00:00:00+02:00"), "time bound summer");
        check(CalendarCore.timeBound("2026-12-19", ZoneId.of("UTC")).equals("2026-12-19T00:00:00Z"), "time bound UTC");

        check(CalendarCore.when(CalendarCore.moment("2026-12-19T10:00:00+01:00", null), CalendarCore.moment("2026-12-19T11:30:00+01:00", null))
                .equals("Sat 2026-12-19 10:00-11:30"), "when same day");
        check(CalendarCore.when(CalendarCore.moment("2026-12-19T22:00:00+01:00", null), CalendarCore.moment("2026-12-20T02:00:00+01:00", null))
                .equals("Sat 2026-12-19 22:00 to Sun 2026-12-20 02:00"), "when over midnight");
        check(CalendarCore.when(CalendarCore.moment(null, "2026-12-19"), CalendarCore.moment(null, "2026-12-20")).equals("Sat 2026-12-19, all day"), "all day");
        check(CalendarCore.when(CalendarCore.moment(null, "2026-12-19"), CalendarCore.moment(null, "2026-12-22"))
                .equals("Sat 2026-12-19 to Mon 2026-12-21, all day"), "all days");
        check(CalendarCore.moment("soon", null) == null, "no moment");

        CalendarCore.Event e1 = CalendarCore.event("ev1", "Dentist", "Main St 5", CalendarCore.moment("2026-12-19T10:00:00+01:00", null),
                CalendarCore.moment("2026-12-19T11:00:00+01:00", null));
        CalendarCore.Event e2 = CalendarCore.event("ev2_20261220", "", "", CalendarCore.moment(null, "2026-12-20"), CalendarCore.moment(null, "2026-12-21"));
        check(CalendarCore.event("", "x", "", CalendarCore.moment(null, "2026-12-20"), null) == null, "no id, left out");
        check(e2.title.equals("(no title)"), "no title");
        CalendarCore.Request r = new CalendarCore.Request("2026-12-19", "2026-12-26", "");
        String list = CalendarCore.formatEvents(r, Arrays.asList(e1, e2));
        check(list.equals("Google Calendar events from 2026-12-19 to 2026-12-26 (2 events):\n"
                + "1. [id=ev1] When: Sat 2026-12-19 10:00-11:00 | Title: Dentist | Where: Main St 5\n"
                + "2. [id=ev2_20261220] When: Sun 2026-12-20, all day | Title: (no title)\n"
                + "Call calendar_read with an id for the description, attendee count and link."), "events text as iPhone: " + list);
        check(CalendarCore.formatEvents(r, Collections.emptyList()).equals("No Google Calendar events from 2026-12-19 to 2026-12-26."), "no events");
        check(CalendarCore.formatEvents(new CalendarCore.Request("2026-12-19", "2026-12-26", "flight"), Collections.emptyList())
                .equals("No Google Calendar events matching \"flight\" from 2026-12-19 to 2026-12-26."), "no events matching");
        List<CalendarCore.Event> ten = Collections.nCopies(10, e1);
        check(CalendarCore.formatEvents(r, ten).startsWith("Google Calendar events from 2026-12-19 to 2026-12-26 (first 10 events):"), "first 10");
        check(CalendarCore.shownEvents(1, "").equals("📅 Calendar: 1 event")
                && CalendarCore.shownEvents(2, "flight").equals("📅 Calendar: 2 events for \"flight\""), "shown lines");

        String desc = CalendarCore.descriptionText("Agenda:<br>1. Budget &amp; plan<br><a href=\"https://x\">notes</a>");
        check(desc.equals("Agenda:\n1. Budget & plan\nnotes"), "html description: " + desc);
        check(CalendarCore.descriptionText("Plain & simple").equals("Plain & simple"), "plain description kept");
        check(CalendarCore.descriptionText("a".repeat(5000)).length() == CalendarCore.MAX_DESCRIPTION_CHARS, "description cap");
        CalendarCore.Event e3 = CalendarCore.event("ev1", "Planning", "", CalendarCore.moment("2026-12-21T09:00:00+01:00", null),
                CalendarCore.moment("2026-12-21T10:00:00+01:00", null));
        String detail = CalendarCore.formatDetail(new CalendarCore.Detail(e3, desc, 3, "https://www.google.com/calendar/event?eid=abc"));
        check(detail.equals("Event [id=ev1]\nTitle: Planning\nWhen: Mon 2026-12-21 09:00-10:00\nAttendees: 3\n"
                + "Link: https://www.google.com/calendar/event?eid=abc\n\nAgenda:\n1. Budget & plan\nnotes"), "detail as iPhone: " + detail);
        check(CalendarCore.formatDetail(new CalendarCore.Detail(e3, "", 0, null)).endsWith("Attendees: 0\n\n(no description)"), "bare detail");

        check("ev1_20261219T090000Z".equals(CalendarCore.eventId(" ev1_20261219T090000Z ")) && "abcd".equals(CalendarCore.eventId("ab/../c d"))
                && CalendarCore.eventId(" ") == null, "event ids");
        String invitation = "_" + new String(new char[180]).replace('\0', '6');
        check(invitation.equals(CalendarCore.eventId(invitation)), "an invitation's long id stays whole");
        check(CalendarCore.eventId(new String(new char[1025]).replace('\0', 'a')) == null, "never a cut id");
        check(CalendarCore.TOOL_LINES.startsWith("\ncalendar_events: from, to, q") && CalendarCore.TOOL_LINES.contains("\ncalendar_read: id"), "tool lines");

        // GoogleText: the iPhone's GoogleFailure words.
        check(GoogleText.forModel(GoogleText.notConnected(CalendarCore.TITLE))
                .equals("Not done: Google Calendar is not connected. Connect it in Settings first. Tell the user."), "not connected");
        check(GoogleText.premium(DriveCore.TITLE).equals("Google Drive is part of Premium. It works again once Premium is active"), "premium");
        check(GoogleText.kindFor(401) == GoogleText.UNAUTHORIZED && GoogleText.kindFor(403) == GoogleText.DENIED
                && GoogleText.kindFor(404) == GoogleText.NOT_FOUND && GoogleText.kindFor(200) == GoogleText.OK && GoogleText.kindFor(500) == GoogleText.BAD, "kinds");
        check(GoogleText.reason(GoogleText.NOT_FOUND, CalendarCore.TITLE).equals("no calendar event has that id"), "not found");
        check(GoogleText.shown(DriveCore.ICON, GoogleText.reason(GoogleText.NETWORK, DriveCore.TITLE)).equals("📄 Not done: could not reach Google Drive"), "shown failure");
        System.out.println("CalendarCoreTest: " + n + " checks passed");
    }
}
