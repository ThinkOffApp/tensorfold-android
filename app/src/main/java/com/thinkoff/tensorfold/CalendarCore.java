package com.thinkoff.tensorfold;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/**
 * Google Calendar, read-only (the calendar.readonly scope, a sensitive scope: Google's consent screen must list it,
 * no security assessment): the parts that need no Android, tested in tests/CalendarCoreTest.java. The same tool
 * names, arguments, limits and model-facing text as the iPhone's CalendarCore.swift, so both apps answer alike.
 * The calls are CalendarApi; the connection is per build (GoogleCalendar.java: Play signs in, other builds: none).
 */
final class CalendarCore {
    private CalendarCore() {}

    static final String SCOPE = "https://www.googleapis.com/auth/calendar.readonly";
    static final String TITLE = "Google Calendar";
    static final String ICON = "📅";
    static final String API = "https://www.googleapis.com/calendar/v3/calendars/primary";
    static final int MAX_EVENTS = 10;
    /** calendar_events without "to": this many days after "from" (today by default), that day included. */
    static final int DEFAULT_DAYS = 7;
    /** The longest range one call looks at, so a wrong year does not ask Google for a decade. */
    static final int MAX_DAYS = 366;
    static final int LONGEST_QUERY = 200;
    static final int MAX_DESCRIPTION_CHARS = 2400;

    /** The tool lines the model reads while Google Calendar is connected (as CalendarCore.toolLines on the iPhone). */
    static final String TOOL_LINES = "\ncalendar_events: from, to, q (all optional; dates YYYY-MM-DD, default today to 7 days ahead; "
            + "the user's Google Calendar, read-only)\n"
            + "calendar_read: id (one event's description, attendee count and link, by its id from calendar_events; read-only)";

    static boolean handles(String tool) {
        return "calendar_events".equals(tool) || "calendar_read".equals(tool);
    }

    /** A calendar_events call: the first and the last day (both included, YYYY-MM-DD) and the search words ("" = all). */
    static final class Request {
        final String from, to, query;

        Request(String from, String to, String query) {
            this.from = from;
            this.to = to;
            this.query = query;
        }

        @Override public boolean equals(Object o) {
            if (!(o instanceof Request)) return false;
            Request r = (Request) o;
            return from.equals(r.from) && to.equals(r.to) && query.equals(r.query);
        }

        @Override public int hashCode() { return (from + to + query).hashCode(); }
    }

    /** A Request, or why the arguments are not one. */
    static final class Parsed {
        final Request request;
        final String error;

        Parsed(Request request, String error) {
            this.request = request;
            this.error = error;
        }
    }

    /** The calendar_events arguments; today is the phone's date (YYYY-MM-DD, in its own time zone). */
    static Parsed request(String from, String to, String q, String today) {
        String f = from == null ? "" : from.trim(), t = to == null ? "" : to.trim();
        String first = f.isEmpty() ? today : day(f, today);
        if (first == null) return new Parsed(null, "the from date is not a date (use YYYY-MM-DD)");
        String last = t.isEmpty() ? addDays(first, DEFAULT_DAYS) : day(t, today);
        if (last == null) return new Parsed(null, "the to date is not a date (use YYYY-MM-DD)");
        if (last.compareTo(first) < 0) last = first;
        String longest = addDays(first, MAX_DAYS);
        if (last.compareTo(longest) > 0) last = longest;
        String words = q == null ? "" : q.trim();
        if (words.length() > LONGEST_QUERY) words = words.substring(0, LONGEST_QUERY);
        return new Parsed(new Request(first, last, words), null);
    }

    /** "q" is the argument; a model that writes "query", as for the other searches, is understood too. */
    static String words(java.util.Map<String, String> args) {
        String q = args.get("q");
        return q == null || q.trim().isEmpty() ? args.get("query") : q;
    }

    /** A date the model wrote: YYYY-MM-DD (a time after it is ignored), "today" or "tomorrow". Null if none. */
    static String day(String raw, String today) {
        String t = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (t.equals("today")) return today;
        if (t.equals("tomorrow")) return addDays(today, 1);
        if (t.length() < 10) return null;
        if (t.length() > 10 && t.charAt(10) != 't' && t.charAt(10) != ' ') return null;
        String head = t.substring(0, 10);
        return valid(head) ? head : null;
    }

    private static boolean valid(String day) {
        if (!day.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return false;
        try {
            LocalDate.parse(day);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** An event id from calendar_events: letters, digits, '_' and '-', at most 1024 as at Google. Null if none or longer:
     *  a cut id names no event (an invitation from Outlook has about 180). */
    static String eventId(String raw) {
        if (raw == null) return null;
        String t = raw.replaceAll("[^A-Za-z0-9_-]", "");
        if (t.isEmpty()) return null;
        return t.length() > 1024 ? null : t;
    }

    static String addDays(String day, int n) {
        try {
            return LocalDate.parse(day).plusDays(n).toString();
        } catch (RuntimeException e) {
            return day;
        }
    }

    /** "Mon".."Sun". */
    static String weekday(String day) {
        try {
            return LocalDate.parse(day).getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.US);
        } catch (RuntimeException e) {
            return "";
        }
    }

    static String today(ZoneId zone) {
        return LocalDate.now(zone).toString();
    }

    /** The start of the day in the zone, as RFC 3339 for timeMin/timeMax ("2026-12-19T00:00:00+01:00", "Z" for UTC). */
    static String timeBound(String day, ZoneId zone) {
        return LocalDate.parse(day).atStartOfDay(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US));
    }

    /** An event's start or end: its day, and its time of day ("10:00") unless it lasts all day (clock null). */
    static final class Moment {
        final String day, clock;

        Moment(String day, String clock) {
            this.day = day;
            this.clock = clock;
        }
    }

    /** Calendar's dateTime ("2026-12-19T10:00:00+01:00", already in the zone asked for) or all-day date. */
    static Moment moment(String dateTime, String date) {
        if (dateTime != null && dateTime.length() >= 16) {
            String d = dateTime.substring(0, 10);
            if (valid(d) && dateTime.charAt(10) == 'T' && dateTime.charAt(13) == ':') return new Moment(d, dateTime.substring(11, 16));
        }
        if (date != null && date.length() >= 10 && valid(date.substring(0, 10))) return new Moment(date.substring(0, 10), null);
        return null;
    }

    /** "Sat 2026-12-19 10:00-11:00", "Sat 2026-12-19, all day", "Sat 2026-12-19 to Mon 2026-12-21, all day". */
    static String when(Moment start, Moment end) {
        String first = weekday(start.day) + " " + start.day;
        if (start.clock == null) {
            // An all-day event's end is the day after its last.
            String last = end == null ? start.day : addDays(end.day, -1);
            return last.compareTo(start.day) > 0 ? first + " to " + weekday(last) + " " + last + ", all day" : first + ", all day";
        }
        if (end == null || end.clock == null) return first + " " + start.clock;
        if (end.day.equals(start.day)) return first + " " + start.clock + "-" + end.clock;
        return first + " " + start.clock + " to " + weekday(end.day) + " " + end.day + " " + end.clock;
    }

    static final class Event {
        final String id, title, location;
        final Moment start, end;

        Event(String id, String title, Moment start, Moment end, String location) {
            this.id = id;
            this.title = title;
            this.start = start;
            this.end = end;
            this.location = location;
        }
    }

    /** An event from Calendar's fields, or null without an id or a start. */
    static Event event(String id, String summary, String location, Moment start, Moment end) {
        if (id == null || id.isEmpty() || start == null) return null;
        String title = GmailCore.compact(summary, 120);
        return new Event(id, title.isEmpty() ? "(no title)" : title, start, end, GmailCore.compact(location, 100));
    }

    static final class Detail {
        final Event event;
        final String description, link;
        /** Counted only: the attendees' addresses never reach the model. */
        final int attendees;

        Detail(Event event, String description, int attendees, String link) {
            this.event = event;
            this.description = description;
            this.attendees = attendees;
            this.link = link == null ? "" : link;
        }
    }

    /** Calendar descriptions are often HTML (links, line breaks): as plain text, at most MAX_DESCRIPTION_CHARS. */
    static String descriptionText(String raw) {
        String r = raw == null ? "" : raw;
        boolean html = java.util.regex.Pattern.compile("<[a-zA-Z/][^>]*>").matcher(r).find();
        return GmailCore.compactMultiline(html ? GmailCore.stripHtml(r) : r, MAX_DESCRIPTION_CHARS);
    }

    static String formatEvents(Request r, List<Event> events) {
        String matching = r.query.isEmpty() ? "" : " matching \"" + r.query + "\"";
        String range = "from " + r.from + " to " + r.to;
        if (events.isEmpty()) return "No Google Calendar events" + matching + " " + range + ".";
        String count = events.size() >= MAX_EVENTS ? "first " + MAX_EVENTS + " events"
                : events.size() + (events.size() == 1 ? " event" : " events");
        StringBuilder b = new StringBuilder("Google Calendar events" + matching + " " + range + " (" + count + "):");
        int i = 1;
        for (Event e : events) {
            b.append('\n').append(i++).append(". [id=").append(e.id).append("] When: ").append(when(e.start, e.end))
                    .append(" | Title: ").append(e.title);
            if (!e.location.isEmpty()) b.append(" | Where: ").append(e.location);
        }
        return b.append("\nCall calendar_read with an id for the description, attendee count and link.").toString();
    }

    static String formatDetail(Detail d) {
        StringBuilder b = new StringBuilder("Event [id=" + d.event.id + "]\nTitle: " + d.event.title + "\nWhen: " + when(d.event.start, d.event.end));
        if (!d.event.location.isEmpty()) b.append("\nWhere: ").append(d.event.location);
        b.append("\nAttendees: ").append(d.attendees);
        if (!d.link.isEmpty()) b.append("\nLink: ").append(d.link);
        return b.append("\n\n").append(d.description.isEmpty() ? "(no description)" : d.description).toString();
    }

    /** The line under the reply in chat. */
    static String shownEvents(int count, String query) {
        return ICON + " Calendar: " + count + (count == 1 ? " event" : " events")
                + (query.isEmpty() ? "" : " for \"" + GmailCore.compact(query, 60) + "\"");
    }

    static String shownRead(String title) {
        return ICON + " Read event: " + GmailCore.compact(title, 80);
    }
}
