package com.thinkoff.tensorfold;

import java.text.BreakIterator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure text logic shared with the iPhone app (MailDates, part of AgentToolsCore, VoiceConfirm, LoopGuard), ported
 * from the Swift sources so both phones read the same words the same way. No Android APIs; nothing here is logged.
 * Never Pattern.UNICODE_CHARACTER_CLASS: Android's regex throws "flag not supported", and since these patterns are
 * compiled when the class loads, every send crashed (Fold8, 21 Dec 2026; NotesMemory hit the same in 0.4.4). Android's
 * regex is ICU, whose \d, \s, \w and \b are Unicode already, as NSRegularExpression's are on the iPhone.
 */
final class BridgesCore {
    private BridgesCore() {}

    private static final int CI = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final int CS = 0;

    private static boolean has(String text, String pattern, int flags) {
        return Pattern.compile(pattern, flags).matcher(text).find();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // MailDates: the calendar days written in an email, so the app (not the model) can tell which of several emails
    // is about the nearest day still ahead ("my next flight"). The model picked the wrong email from the short
    // previews (Duo, 20 Dec 2026).

    static final class Found {
        final Date day;    // noon of that day
        final int offset;  // UTF-16 offset in the text
        Found(Date day, int offset) { this.day = day; this.offset = offset; }
        @Override public boolean equals(Object o) {
            return o instanceof Found && ((Found) o).offset == offset && ((Found) o).day.equals(day);
        }
        @Override public int hashCode() { return Objects.hash(day, offset); }
        @Override public String toString() { return "Found(" + day + ", " + offset + ")"; }
    }

    static final class Nearest {
        final int index;
        final Found found;
        final int withDates;
        Nearest(int index, Found found, int withDates) { this.index = index; this.found = found; this.withDates = withDates; }
    }

    private static final Map<String, Integer> MONTH_NUMBERS = new HashMap<>();
    private static final String MONTH_PATTERN;
    static {
        String[][] names = {
            {"january", "jan", "januar", "tammikuuta", "tammikuu"}, {"february", "feb", "februar", "helmikuuta", "helmikuu"},
            {"march", "mar", "m\u00e4rz", "maerz", "maaliskuuta", "maaliskuu"}, {"april", "apr", "huhtikuuta", "huhtikuu"},
            {"may", "mai", "toukokuuta", "toukokuu"}, {"june", "jun", "juni", "kes\u00e4kuuta", "kes\u00e4kuu"},
            {"july", "jul", "juli", "hein\u00e4kuuta", "hein\u00e4kuu"}, {"august", "aug", "elokuuta", "elokuu"},
            {"september", "sept", "sep", "syyskuuta", "syyskuu"}, {"october", "oct", "oktober", "okt", "lokakuuta", "lokakuu"},
            {"november", "nov", "marraskuuta", "marraskuu"}, {"december", "dec", "dezember", "dez", "joulukuuta", "joulukuu"},
        };
        for (int i = 0; i < names.length; i++) for (String n : names[i]) MONTH_NUMBERS.put(n, i + 1);
        List<String> keys = new ArrayList<>(MONTH_NUMBERS.keySet());
        // Longest first, so "juni" is not read as "jun".
        keys.sort(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        MONTH_PATTERN = String.join("|", keys);
    }

    private static final Pattern ISO_DAY = Pattern.compile("(?<![\\d-])(20\\d{2})-(\\d{1,2})-(\\d{1,2})(?![\\d-])", CI);
    private static final Pattern NUM_DAY = Pattern.compile("(?<![\\d./])(\\d{1,2})[./](\\d{1,2})[./](20\\d{2}|\\d{2})(?![\\d./])", CI);
    private static final Pattern DAY_MONTH = Pattern.compile(
        "(?<![\\d:])(\\d{1,2})(?:st|nd|rd|th)?\\.?\\s{0,2}(?:of\\s+)?(" + MONTH_PATTERN + ")\\b\\.?,?(?:\\s+(20\\d{2})(?!\\d))?", CI);
    private static final Pattern MONTH_DAY = Pattern.compile(
        "\\b(" + MONTH_PATTERN + ")\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?![\\d:])\\b,?(?:\\s+(20\\d{2})(?!\\d))?", CI);

    private static GregorianCalendar cal(TimeZone tz) {
        GregorianCalendar c = new GregorianCalendar(tz, Locale.ROOT);
        c.clear();
        return c;
    }

    private static Date startOfDay(Date d, TimeZone tz) {
        GregorianCalendar c = cal(tz);
        c.setTime(d);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTime();
    }

    /** Noon of that day, or null when it is not a real day (30 February) or out of range. */
    private static Date make(int y, int m, int d, TimeZone tz) {
        if (m < 1 || m > 12 || d < 1 || d > 31 || y < 2000 || y > 2100) return null;
        GregorianCalendar c = cal(tz);
        c.set(y, m - 1, d, 12, 0, 0);
        Date date = c.getTime();
        return c.get(Calendar.DAY_OF_MONTH) == d ? date : null;
    }

    /** Swift's Int(String): ASCII digits only, else null. */
    private static Integer asInt(String s) {
        if (s == null || s.isEmpty() || s.length() > 9) return null;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) < '0' || s.charAt(i) > '9') return null;
        return Integer.parseInt(s);
    }

    private interface MatchBody { void run(MatchResult m); }

    /**
     * The days written in {@code text}. A date without a year takes the year that puts it within half a year of
     * {@code reference} (the email's own date).
     */
    static List<Found> days(String text, Date reference, TimeZone tz) {
        List<Found> out = new ArrayList<>();
        List<int[]> taken = new ArrayList<>();

        class Adder {
            void add(Integer year, int m, int d, int start, int end) {
                Integer y = year;
                if (y != null && y < 100) y = 2000 + y;
                if (y == null) {
                    // The year that puts the day within half a year of the email: "9 Jan" in a December email is next
                    // January, "departed 1 December" in an email of 15 December stays in the past (codexmb's replay,
                    // 20 Dec 2026), "28 December" in a January email was last year's.
                    GregorianCalendar r = cal(tz);
                    r.setTime(reference);
                    int refYear = r.get(Calendar.YEAR);
                    Date same = make(refYear, m, d, tz);
                    if (same == null) return;
                    double gap = (same.getTime() - reference.getTime()) / 1000.0, half = 183.0 * 86400;
                    y = gap < -half ? refYear + 1 : (gap > half ? refYear - 1 : refYear);
                }
                Date date = make(y, m, d, tz);
                if (date == null) return;
                out.add(new Found(date, start));
                taken.add(new int[] {start, end});
            }
            void each(Pattern re, MatchBody body) {
                // All matches first, as NSRegularExpression.matches does; a day added on the way blocks later overlaps.
                List<MatchResult> all = new ArrayList<>();
                Matcher m = re.matcher(text);
                while (m.find()) all.add(m.toMatchResult());
                for (MatchResult one : all) {
                    boolean overlaps = false;
                    for (int[] t : taken) {
                        if (Math.min(t[1], one.end()) - Math.max(t[0], one.start()) > 0) { overlaps = true; break; }
                    }
                    if (!overlaps) body.run(one);
                }
            }
        }
        Adder a = new Adder();

        // 2026-12-22
        a.each(ISO_DAY, m -> {
            Integer y = asInt(m.group(1)), mo = asInt(m.group(2)), d = asInt(m.group(3));
            if (y != null && mo != null && d != null) a.add(y, mo, d, m.start(), m.end());
        });
        // 22.12.2026, 22/12/26: day first, unless only the other way round is a date.
        a.each(NUM_DAY, m -> {
            Integer x = asInt(m.group(1)), b = asInt(m.group(2)), y = asInt(m.group(3));
            if (x == null || b == null || y == null) return;
            if (b > 12 && x <= 12) a.add(y, x, b, m.start(), m.end()); else a.add(y, b, x, m.start(), m.end());
        });
        // 22 December 2026, 22. Dezember, 22nd of Dec, 22DEC
        a.each(DAY_MONTH, m -> {
            Integer d = asInt(m.group(1)), mo = MONTH_NUMBERS.get(m.group(2).toLowerCase(Locale.ROOT));
            if (d != null && mo != null) a.add(asInt(m.group(3)), mo, d, m.start(), m.end());
        });
        // December 22, 2026; Dec 22
        a.each(MONTH_DAY, m -> {
            Integer mo = MONTH_NUMBERS.get(m.group(1).toLowerCase(Locale.ROOT)), d = asInt(m.group(2));
            if (mo != null && d != null) a.add(asInt(m.group(3)), mo, d, m.start(), m.end());
        });
        out.sort(Comparator.comparingInt(f -> f.offset));
        return out;
    }

    /**
     * Of several emails, the one whose nearest day from today on (at most 400 days ahead) is the soonest, with that
     * day and where it is written. null: no email names a day ahead.
     */
    static Nearest nearestAhead(List<String> texts, List<Date> references, Date now, TimeZone tz) {
        Date from = startOfDay(now, tz), until = new Date(from.getTime() + 400L * 86400 * 1000);
        int bestIndex = -1;
        Found best = null;
        int withDates = 0;
        for (int i = 0; i < texts.size(); i++) {
            Found first = null;
            for (Found f : days(texts.get(i), i < references.size() ? references.get(i) : now, tz)) {
                if (f.day.before(from) || f.day.after(until)) continue;
                if (first == null || f.day.before(first.day)) first = f;
            }
            if (first == null) continue;
            withDates += 1;
            if (best == null || first.day.before(best.day)) { best = first; bestIndex = i; }
        }
        return best == null ? null : new Nearest(bestIndex, best, withDates);
    }

    /** The part of {@code text} around a UTF-16 offset: some before it, more after it. */
    static String excerpt(String text, int offset, int before, int after) {
        int len = text.length();
        if (len == 0) return "";
        int start = Math.max(0, Math.min(offset, len) - before), end = Math.min(len, offset + after);
        // Widen to whole characters (rangeOfComposedCharacterSequences).
        int from = start, to = Math.max(start, end);
        BreakIterator bi = BreakIterator.getCharacterInstance(Locale.ROOT);
        bi.setText(text);
        if (!bi.isBoundary(from)) from = bi.preceding(from);
        if (!bi.isBoundary(to)) to = bi.following(to);
        String piece = trimWhitespace(text.substring(from, to));
        return (start > 0 ? "\u2026" : "") + piece + (end < len ? "\u2026" : "");
    }

    static String excerpt(String text, int offset) { return excerpt(text, offset, 300, 900); }

    private static final Pattern TIME = Pattern.compile("\\b([01]?\\d|2[0-3])[:.]([0-5]\\d)\\b", CS);
    private static final Pattern LEAVE = Pattern.compile("\\b(?:depart|departs|departing|departure|leave|leaves|leaving)\\b", CI);
    private static final Pattern FLIGHT_CODE = Pattern.compile("\\b[A-Z]{2}\\s?\\d{2,4}\\b", CS);
    private static final Pattern TO_PLACE = Pattern.compile("\\bto\\s+([A-Z][a-z]+(?:\\s[A-Z][a-z]+)?)", CS);
    private static final Pattern FLIGHT = Pattern.compile("\\bflight\\b", CI);

    /**
     * The arguments for add_event taken from the chat's own words ("Your next flight is LF718 to Hangzhou on
     * Tuesday, 22 December 2026, departing at 14:30"), for when the model will not write the call itself: the app puts
     * the event on a card and the user confirms it there. null without a day ahead and a time in the same text.
     */
    static Map<String, String> eventArgs(String text, Date now, TimeZone tz) {
        Date today = startOfDay(now, tz);
        Found first = null;
        for (Found f : days(text, now, tz)) if (!f.day.before(today)) { first = f; break; }
        if (first == null) return null;
        List<int[]> times = new ArrayList<>(); // start, hour, minute
        Matcher tm = TIME.matcher(text);
        while (tm.find()) times.add(new int[] {tm.start(), Integer.parseInt(tm.group(1)), Integer.parseInt(tm.group(2))});
        // The departure time: the first after "depart"/"leave", else the time nearest the day ("departs at 14:30 on 22
        // December, arriving at 08:45 on 23 December" took 08:45: codexmb's replay).
        int[] time = null;
        Matcher lm = LEAVE.matcher(text);
        if (lm.find()) {
            for (int[] t : times) if (t[0] > lm.start()) { time = t; break; }
        }
        if (time == null) {
            for (int[] t : times) {
                if (time == null || Math.abs(t[0] - first.offset) < Math.abs(time[0] - first.offset)) time = t;
            }
        }
        if (time == null) return null;
        GregorianCalendar c = cal(tz);
        c.setTime(first.day);
        String start = String.format(Locale.ROOT, "%04d-%02d-%02d %02d:%02d",
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), time[1], time[2]);
        Matcher cm = FLIGHT_CODE.matcher(text);
        String code = cm.find() ? cm.group() : null;
        Matcher pm = TO_PLACE.matcher(text);
        String place = pm.find() ? pm.group().replace("to ", "") : null;
        String title = FLIGHT.matcher(text).find() ? "Flight" : "Event";
        if (code != null) title += " " + code;
        if (place != null) title += " to " + place;
        Map<String, String> out = new LinkedHashMap<>();
        out.put("title", title);
        out.put("start", start);
        return out;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // AgentToolsCore (part): which service a request needs, and the app's unseen pushes to the model.

    /**
     * The user's own words ask for something only a tool can give: their Gmail, Slack, calendar or Drive (of the ones
     * connected), to look something up or to send to Slack. Whatever the model writes before a tool ran can only be
     * invented (Duo, 20 Dec 2026: a 512-token made-up inbox read aloud), so the app goes by the request.
     */
    static boolean asksService(String text, boolean gmail, boolean calendar, boolean drive, boolean slack) {
        List<String> names = new ArrayList<>();
        if (gmail) names.addAll(Arrays.asList("gmail", "e-?mails?", "inbox", "mail"));
        if (calendar) names.add("calendar");
        if (drive) names.addAll(Arrays.asList("drive", "google docs?"));
        if (slack) names.add("slack");
        String service = "(?:" + String.join("|", names.isEmpty() ? Collections.singletonList("\\u0000") : names) + ")";
        List<String> patterns = new ArrayList<>(Arrays.asList(
            // "search gmail for …", "check my inbox", "find the invoice in my email"
            "\\b(?:search|find|check|look|read|show|open|list)\\b[^.?!]{0,80}\\b" + service + "\\b",
            // "any unread email?", "new mail from the bank"
            "\\b(?:unread|new|newest|latest|recent|last)\\s+" + service + "\\b",
            // "… in my Gmail", "on my calendar", "from Slack"
            "\\b(?:in|on|from|to)\\s+(?:my\\s+|the\\s+)?" + service + "\\b"));
        // Adding to the calendar needs no connection: add_event is the phone's own calendar.
        patterns.add("\\b(?:put|add|save|store|schedule|book)\\b[^.?!]{0,60}\\bcalendar\\b");
        if (slack) {
            patterns.add("\\b(?:message|send|post|tell|write|reply|notify|ping)\\b[^.?!]{0,80}\\bslack\\b");
            patterns.add("\\bslack\\b[^.?!]{0,40}\\b(?:message|about|that)\\b");
        }
        for (String p : patterns) if (has(text, p, CI)) return true;
        return false;
    }

    /**
     * The app a plain "open my calendar" / "show me Slack" asks for, as {name, launch target}, else null. The whole
     * request must be that; "open my calendar and add the flight" is a request for the model. On Android the target is
     * what the app launches ("calendar", or a package name), not an iOS URL.
     */
    static String[] openApp(String text) {
        String t = trimWhitespaceAndPunctuation(text.toLowerCase(Locale.ROOT));
        String lead = "^(?:(?:please|ok|okay|now|and|then|can you|could you)\\s+)*(?:open|show|show me|go to|switch to|launch|bring up)\\s+(?:up\\s+)?(?:the\\s+|my\\s+)?";
        String tail = "(?:\\s+app)?(?:\\s+(?:please|now))?$";
        if (has(t, lead + "(?:calendar|calendars)" + tail, CS)) return new String[] {"Calendar", "calendar"};
        if (has(t, lead + "slack" + tail, CS)) return new String[] {"Slack", "com.Slack"};
        if (has(t, lead + "(?:mail|gmail|email|inbox)" + tail, CS)) return new String[] {"Gmail", "com.google.android.gm"};
        return null;
    }

    /**
     * The names a plain "open Instagram" (or "avaa Instagram", "öffne Instagram") can mean, the fullest first: "my files
     * app", "files app", "my files", "files". Empty when the line is not that. The caller opens one only when an
     * installed app has exactly this name, so "open a bank account" still goes to the model.
     */
    static List<String> appsAsked(String text) {
        List<String> names = new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(?:(?:please|ok|okay|now|can you|could you)[, ]+)*"
                + "(?:open|launch|avaa|[öÖ]ffne)\\s+(.{1,60}?)[.!?]*$")
                .matcher(text.trim().replaceAll("\\s+", " "));
        if (!m.matches()) return names;
        String[] whole = {m.group(1), m.group(1).replaceFirst("(?i)[, ]+(?:please|now)$", "")};
        for (String w : whole) {
            for (String s : new String[] {w, w.replaceFirst("(?i)^up ", "")}) {
                for (String n : new String[] {s, s.replaceFirst("(?i) app$", ""), s.replaceFirst("(?i)^(?:the|my) ", ""),
                        s.replaceFirst("(?i)^(?:the|my) ", "").replaceFirst("(?i) app$", "")}) {
                    if (!n.isEmpty() && !names.contains(n)) names.add(n);
                }
            }
        }
        return names;
    }

    /** App names as compared: "whats app" and "WhatsApp" are the same. */
    static String appKey(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}+]", "");
    }

    /**
     * Which tool a request for a service needs ("put it on my calendar" gives add_event), else null. The model is told
     * before its first reply: left to itself it often answers in words (Duo, 20 Dec 2026).
     */
    static String serviceTool(String text, boolean gmail, boolean calendar, boolean drive, boolean slack) {
        // "How do I add an event to my calendar?" asks about the app, not for an event (codexmb's replay).
        if (has(text, "^\\s*(?:how (?:do|can|would|should) (?:i|you|we)|how to|can you explain|what happens)\\b", CI)) return null;
        // Each sentence on its own: "Search Slack for my flight. Do not send anything." is a search.
        List<String> sentences = new ArrayList<>();
        for (String s : text.split("[.!?;]")) if (!s.isEmpty()) sentences.add(s);
        if (sentences.size() > 1) {
            for (String sentence : sentences) {
                String tool = serviceTool(sentence, gmail, calendar, drive, slack);
                if (tool != null) return tool;
            }
            return null;
        }
        if (!asksService(text, gmail, calendar, drive, slack)) return null;
        // "Don't add this flight to my calendar", "do not send a message on Slack": no tool is named (codexmb).
        if (has(text, "\\b(?:don['\u2019]t|dont|do not|never|without|no need to|not)\\b", CI)) return null;
        // Looking something up comes first: "search Slack about my flight", "read the message on Slack".
        String looks = "\\b(?:search|find|check|look|read|show|open|list|what|when|any)\\b";
        if (slack && has(text, looks + "[^.?!]{0,80}\\bslack\\b", CI)) return "slack_search";
        if (calendar && has(text, looks + "[^.?!]{0,80}\\bcalendar\\b", CI)) return "calendar_events";
        if (has(text, "\\b(?:put|add|save|store|schedule|book)\\b[^.?!]{0,60}\\bcalendar\\b", CI)) return "add_event";
        if (slack && (has(text, "\\b(?:message|send|post|tell|write|reply|notify|ping)\\b[^.?!]{0,80}\\bslack\\b", CI)
                || has(text, "\\bslack\\b[^.?!]{0,40}\\b(?:message|about|that)\\b", CI))) return "slack_send";
        if (slack && has(text, "\\bslack\\b", CI)) return "slack_search";
        if (calendar && has(text, "\\bcalendar\\b", CI)) return "calendar_events";
        if (drive && has(text, "\\b(?:drive|google docs?)\\b", CI)) return "drive_search";
        if (gmail && has(text, "\\b(?:gmail|e-?mails?|inbox|mail)\\b", CI)) return "gmail_search";
        return null;
    }

    private static String toolArgs(String tool) {
        switch (tool) {
            case "add_event": return "title, start as YYYY-MM-DD HH:MM";
            case "slack_send": return "channel, text";
            case "calendar_events": return "the days asked about";
            default: return "one or two key words";
        }
    }

    /** Goes after the user's words, unseen: names the one tool this request needs. */
    static String toolHint(String tool, Date now, TimeZone tz) {
        // Today's weekday and date: Slack drafts called Tuesday "tomorrow" on a Sunday (codexmb's Mac runs, 20 Dec 2026).
        SimpleDateFormat f = new SimpleDateFormat("EEEE d MMMM yyyy", Locale.US);
        f.setCalendar(new GregorianCalendar(tz, Locale.US));
        f.setTimeZone(tz);
        return "\n\n[App: today is " + f.format(now) + ". This needs the " + tool + " tool. Reply with only the " + tool
            + " tool call (" + toolArgs(tool) + "), filled in from this conversation. Name days by weekday and date, never \"tomorrow\" or \"today\". No words before it.]";
    }

    static String toolHint(String tool) { return toolHint(tool, new Date(), TimeZone.getDefault()); }

    static final String serviceNudge = "[App] No tool was called, so nothing was searched, sent or saved, and what you wrote was not shown to the user. Do not answer from memory. Reply only with the tool call for the user's last request: gmail_search, slack_search, calendar_events or drive_search with one or two key words to find something; slack_send to send a Slack message; add_event to add a calendar event.";

    /**
     * A reply as plain words for the chat, when the model wrote HTML instead of the call (Fold8, 21 Dec 2026:
     * "add flight to calendar" showed HTML in the chat, with Canvas off). Code blocks go, a link keeps its words,
     * tags go, entities become text. Plain text comes back unchanged.
     */
    static String plainReply(String text) {
        if (text == null) return "";
        if (!text.matches("(?s).*(```|<[a-zA-Z!/][^>]*>).*")) return text;
        String t = text.replaceAll("(?s)```[a-zA-Z]*\\s*<.*?```", " ");
        t = t.replaceAll("(?s)<(script|style)[^>]*>.*?</\\1>", " ");
        t = t.replaceAll("(?i)<br\\s*/?>|</(p|div|li|h[1-6]|tr)>", "\n");
        t = t.replaceAll("<[a-zA-Z!/][^>]*>", "");
        t = t.replace("```", "");
        t = GmailCore.unescapeHtml(t);
        t = t.replaceAll("[ \t]+", " ").replaceAll(" *\n[ \n]*", "\n").trim();
        return t;
    }

    /** What the model remembers of a page it wrote, in a turn that is not a page. */
    static final String PAGE_MEMORY = "(I showed a web page here.)";

    /**
     * A saved reply that is only the page note, or the model's copy of it ("(I opened a web page.)", "web page)"):
     * left out with the pages, or the model copies it again (codexmb, 21 Dec 2026).
     */
    /**
     * A reply that is a web page (HTML), not any code: a Python answer in a plain chat stays in what is sent, so
     * "explain that code" still has it (codexmb, 21 Dec 2026).
     */
    static boolean isPage(String reply) {
        return reply != null && has(reply, "<!doctype\\s+html|<html[\\s>]|<body[\\s>]|```\\s*html\\b", CI);
    }

    static boolean isPageNote(String reply) {
        String t = reply == null ? "" : reply.trim();
        return t.length() < 80 && has(t, "\\b(?:showed|opened|made|shown|wrote)\\b[^.]{0,20}\\bweb ?page\\b|^[(]?\\s*(?:a\\s+)?web ?page\\s*[).]*$", CI);
    }

    /**
     * The chat after its system message (index 0), without the pages: each page reply goes out together with the
     * request that asked for it, and the page instructions come off the other requests. A note in place of each page
     * ("(I showed a web page here.)") was copied back as the whole answer on the Fold8 (21 Dec 2026).
     * {@code out} already holds the new system message; the chat is added to it and it is returned.
     */
    static org.json.JSONArray withoutPages(org.json.JSONArray chat, org.json.JSONArray out, String pageRules,
                                           java.util.function.Predicate<String> isPage) throws org.json.JSONException {
        List<org.json.JSONObject> kept = new ArrayList<>();
        for (int i = 1; i < chat.length(); i++) {
            org.json.JSONObject m = chat.getJSONObject(i);
            String role = m.optString("role"), content = m.optString("content");
            if ("assistant".equals(role) && isPage.test(content)) {
                // The request this page answered goes too, unless it is the turn being answered now.
                if (!kept.isEmpty() && "user".equals(kept.get(kept.size() - 1).optString("role"))) kept.remove(kept.size() - 1);
                continue;
            }
            if ("user".equals(role) && !pageRules.isEmpty() && content.contains(pageRules)) {
                m = new org.json.JSONObject(m.toString()).put("content", content.replace(pageRules, ""));
            }
            kept.add(m);
        }
        for (org.json.JSONObject m : kept) out.put(m);
        return out;
    }
    static final String PAGE_NOTE = "(The answer came as a web page. Turn Canvas on to see pages.)";
    private static final Pattern ASKS_CODE = Pattern.compile(
        "(?i)\\b(html|css|javascript|js|code|coding|script|python|java|kotlin|swift|svg|json|xml|sql|program|function|snippet|web ?page|website|koodi|ohjelma)\\b");
    private static final Pattern PAGE = Pattern.compile(
        "(?is).*(```\\s*html|<!doctype|<html|<head[\\s>]|<body[\\s>]|<style[\\s>]|<script[\\s>]|<div[\\s>]|<svg[\\s>]).*");

    private static final Pattern SLACK_CHANNEL = Pattern.compile("(?i)(?:#([a-z0-9][a-z0-9._-]{0,79})|\\b(?:to|in|on)\\s+(?:the\\s+)?([a-z0-9][a-z0-9._-]{0,79})\\s+channel\\b)");
    private static final Pattern SLACK_TEXT = Pattern.compile("(?is)(?:\\bthat\\b|\\bsaying\\b|\\bsays\\b|:)\\s*[\"“]?(.+?)[\"”]?\\s*[.!]?\\s*$");
    /**
     * A Slack send the user's own words spell out, for when the model misses the call: {channel, text}, else null.
     * "Tell #team in Slack that I am late" gives #team and "I am late". Only the card sends, after the user taps Send.
     */
    static String[] slackArgs(String prompt) {
        if (prompt == null) return null;
        Matcher ch = SLACK_CHANNEL.matcher(prompt);
        if (!ch.find()) return null;
        String channel = SlackCore.channel(ch.group(1) != null ? ch.group(1) : ch.group(2));
        Matcher tx = SLACK_TEXT.matcher(prompt.substring(ch.end()));
        String text = tx.find() ? SlackCore.sendText(tx.group(1)) : null;
        if (text == null) {
            // "Send 'I am late' to #team on Slack": the words before the channel, in quotes.
            Matcher q = Pattern.compile("[\"“]([^\"”]{1,3000})[\"”]").matcher(prompt);
            text = q.find() ? SlackCore.sendText(q.group(1)) : null;
        }
        return channel == null || text == null ? null : new String[] {channel, text};
    }

    private static final Pattern SLACK_TEAM = Pattern.compile(
            "(?i)\\b(?:tell|message|ping|notify|text|send)\\s+(?:to\\s+)?(?:(?:my|the|our)\\s+)?(team)\\b|\\b(?:to|in|on)\\s+(?:my|the|our)\\s+(team)\\b");
    /**
     * The Slack channel the user's own words name ("#team", "the general channel", "my team"), else null. When the
     * user names one, the card uses it, whatever channel the model picked: "message my team" once went to another channel.
     */
    static String slackChannelNamed(String prompt) {
        if (prompt == null) return null;
        Matcher ch = SLACK_CHANNEL.matcher(prompt);
        if (ch.find()) return SlackCore.channel(ch.group(1) != null ? ch.group(1) : ch.group(2));
        Matcher team = SLACK_TEAM.matcher(prompt);
        return team.find() ? "#team" : null;
    }

    private static final Pattern TAG_NAME = Pattern.compile("</?([A-Za-z_][A-Za-z0-9_=-]{0,24})");
    /**
     * The shape of a reply for the log: its length, whether it has a code fence, and the first tag names in it
     * ("tool_call", "html", "function=slack_send"). Tag names are the model's markup, never the user's words.
     */
    static String markupShape(String reply) {
        if (reply == null) return "empty";
        Set<String> tags = new java.util.LinkedHashSet<>();
        Matcher m = TAG_NAME.matcher(reply);
        while (m.find() && tags.size() < 8) tags.add(m.group(1).toLowerCase(Locale.ROOT));
        return reply.length() + " chars" + (reply.contains("```") ? ", fence" : "") + ", tags " + tags;
    }

    /**
     * Tool calls written with name attributes, as other models write them: <function name="slack_send"> or
     * <invoke name="..."> with <parameter name="channel">, become the <function=NAME> form the app reads.
     */
    static String callForm(String reply) {
        if (reply == null || !reply.contains("name=")) return reply;
        return reply.replaceAll("<(?:function|invoke)\\s+name\\s*=\\s*[\"']([A-Za-z_]+)[\"']\\s*>", "<function=$1>")
                .replace("</invoke>", "</function>")
                .replaceAll("<parameter\\s+name\\s*=\\s*[\"']([A-Za-z_]+)[\"']\\s*>", "<parameter=$1>");
    }

    /** What the chat shows while the model is asked again for the call the request needs. */
    static String workingLine(String tool) {
        if ("add_event".equals(tool)) return "Adding it to your calendar…";
        if ("slack_send".equals(tool)) return "Writing the Slack message…";
        return "Looking that up…";
    }

    /** The user asked for code, so code in the answer is what they wanted. */
    static boolean asksForCode(String prompt) {
        return prompt != null && ASKS_CODE.matcher(prompt).find();
    }

    /**
     * What the chat shows of a finished answer with Canvas off. A web page the user did not ask for becomes plain
     * words (Fold8, 21 Dec 2026: "it is still speaking code"); anything else is shown as written.
     */
    static String chatReply(String reply, String prompt, boolean canvas) {
        if (reply == null) return "";
        if (canvas || asksForCode(prompt) || !PAGE.matcher(reply).matches()) return reply;
        String words = plainReply(reply.replaceAll("(?is)<head[\\s>].*?</head>", " ").replaceAll("(?is)<svg[\\s>].*?</svg>", " "));
        words = words.trim();
        return words.isEmpty() ? PAGE_NOTE : words;
    }

    /** The push after a reply without the tool, naming that one tool; the generic push when none is known. */
    static String serviceNudge(String tool) {
        if (tool == null) return serviceNudge;
        return "[App] No tool was called, so nothing was done, and what you wrote was not shown to the user. Reply with only the " + tool
            + " tool call (" + toolArgs(tool) + "), filled in from this conversation.";
    }

    private static final Set<String> GMAIL_DROP = new HashSet<>(Arrays.asList(
        "my", "the", "a", "an", "next", "latest", "last", "newest", "recent", "upcoming", "new",
        "any", "all", "about", "for", "from", "of", "please", "email", "emails", "mail", "mails",
        "message", "messages", "me", "i", "to", "on", "in", "when", "is", "are", "what", "this",
        "that", "coming", "most", "soon", "and", "with", "some", "our", "your", "today", "tomorrow",
        "now", "week", "month", "year", "tonight", "again", "gmail", "inbox"));
    private static final Set<String> BY_MAIL = new HashSet<>(Arrays.asList(
        "flight", "flights", "booking", "bookings", "reservation", "reservations", "ticket", "tickets",
        "itinerary", "boarding", "invoice", "invoices", "receipt", "receipts", "order", "orders",
        "delivery", "package", "parcel", "shipment", "hotel", "train", "trip", "refund", "bill"));

    /** Words of a group, split at anything not a letter, mark or number, without the dropped words. */
    private static List<String> gmailWords(Matcher m) {
        List<String> out = new ArrayList<>();
        if (m.groupCount() < 1 || m.group(1) == null) return out;
        String s = m.group(1).toLowerCase(Locale.ROOT);
        StringBuilder w = new StringBuilder();
        for (int i = 0; i <= s.length(); ) {
            int cp = i < s.length() ? s.codePointAt(i) : -1;
            if (cp >= 0 && isAlphanumeric(cp)) {
                w.appendCodePoint(cp);
            } else {
                String word = w.toString();
                if (!word.isEmpty() && !GMAIL_DROP.contains(word)) out.add(word);
                w.setLength(0);
            }
            i += cp >= 0 ? Character.charCount(cp) : 1;
        }
        return out;
    }

    /**
     * The words to search Gmail for when the user plainly asks for a Gmail search ("search gmail for my next flight"
     * gives "flight"), else null. The model often answers such a request from memory instead of calling gmail_search
     * (Duo, 20 Dec 2026), so the app runs this search itself and the model only reads the result.
     */
    static String gmailAsk(String text) {
        String mail = "(?:gmail|e-?mails?|inbox|mail)";
        String trimmed = trimWhitespace(text);
        // "check my flight without using Gmail", "don't search my email": the user said no.
        if (has(trimmed, "\\b(?:without|don'?t|don\u2019t|do not|not|never|no)\\b", CI)) return null;
        // Gmail is named: the words after "for" or before "in my email".
        String[] named = {
            "^(?:please\\s+)?(?:can you\\s+|could you\\s+)?(?:search|check|look(?:\\s+(?:in|through|at))?)\\s+(?:in\\s+)?(?:my\\s+|the\\s+)?" + mail + "\\s+(?:for|about)\\s+(.+)$",
            "^(?:please\\s+)?(?:can you\\s+|could you\\s+)?(?:search|find|look)\\s+(?:for\\s+)?(.+?)\\s+(?:in|from|on)\\s+(?:my\\s+|the\\s+)?" + mail + "\\b.*$",
        };
        for (String form : named) {
            Matcher m = Pattern.compile(form, CI).matcher(trimmed);
            if (!m.find()) continue;
            List<String> found = gmailWords(m);
            return found.isEmpty() ? null : String.join(" ", found.subList(0, Math.min(3, found.size())));
        }
        // Gmail is not named ("search for my next flight", "find my hotel booking"): only for the user's own things
        // that arrive by email, and only those words are searched. Not when another place is named.
        if (has(trimmed, "\\b(?:calendar|slack|drive|notes?|web|internet|online|google|phone|photos?|files?|contacts?|settings?|chat|room)\\b", CI)) return null;
        String[] unnamed = {
            "^(?:please\\s+)?(?:can you\\s+|could you\\s+)?(?:search|look|find|check)\\s+(?:for\\s+|up\\s+)?(my\\s+.+)$",
            "^(?:when|what|where|which)(?:'s|\u2019s|\\s+is|\\s+are|\\s+was)\\s+(my\\s+(?:next|last|latest|upcoming|newest)\\s+.+)$",
        };
        for (String form : unnamed) {
            Matcher m = Pattern.compile(form, CI).matcher(trimmed);
            if (!m.find()) continue;
            List<String> found = new ArrayList<>();
            for (String w : gmailWords(m)) if (BY_MAIL.contains(w)) found.add(w);
            return found.isEmpty() ? null : String.join(" ", found.subList(0, Math.min(2, found.size())));
        }
        return null;
    }

    /**
     * Which service a request is for, connected in this app or not, else null: "Gmail", "Calendar", "Google Drive",
     * "Slack" or "Outlook". With Canvas on, such a request is answered in words: the GitHub editions have no
     * Gmail, so a test on "is Gmail usable" sent "search for my flight" to the page model there (antigravity, 21 Dec).
     */
    static String serviceAsked(String text) {
        // Outlook first: "check my Outlook inbox" is not Gmail.
        if (has(text, "\\boutlook\\b", CI)) {
            return has(text, "\\b(?:don['\u2019]t|dont|do not|never|without)\\b", CI) ? null : "Outlook";
        }
        if (gmailAsk(text) != null) return "Gmail";
        String tool = serviceTool(text, true, true, true, true);
        if (tool != null) {
            if (tool.startsWith("slack")) return "Slack";
            if (tool.startsWith("drive")) return "Google Drive";
            if (tool.startsWith("gmail")) return "Gmail";
            return "Calendar";
        }
        return null;
    }

    /**
     * The user asks Canvas for a page, a game or a design ("make a page about it"), which ends a run of service answers
     * in words: a follow-up such as "what terminal is it?" after a flight search stays in words (antigravity).
     */
    static boolean asksForPage(String text) {
        return has(text, "\\b(?:web ?pages?|pages?|website|html|game|dashboard|mock-?up|slide ?deck|poster)\\b", CI)
            || has(text, "^\\s*(?:please\\s+)?(?:make|create|build|design|draw)\\b", CI);
    }

    /**
     * Goes after the user's words, unseen, when the service asked for is not connected in this app, so the model says
     * so instead of inventing results. {@code where} says how to get it, e.g. "Connect it in Settings".
     */
    static String notConnectedHint(String service, String where) {
        return "\n\n[App: " + service + " is not connected in this app, so you cannot read it. Say that in one short"
            + " sentence (" + where + "). Do not make up any " + service + " results. Answer in words, not a web page.]";
    }

    /** The user asks for the next one of something ("my next flight", "the upcoming trip"). */
    static boolean asksNext(String text) {
        return has(text, "\\b(?:next|upcoming|coming|nearest|soonest)\\b", CI);
    }

    private static final Set<String> DATED = new HashSet<>(Arrays.asList(
        "flight", "flights", "booking", "bookings", "reservation", "reservations", "ticket", "tickets",
        "itinerary", "boarding", "hotel", "train", "trip", "appointment", "delivery"));

    /**
     * The found emails should be narrowed to the one with the nearest day ahead: the user asks for the next one, or
     * searches for something that happens on a day (a flight, a booking) without asking for a past one.
     */
    static boolean wantsNearest(String text, String query) {
        if (asksNext(text)) return true;
        if (has(text, "\\b(?:last|latest|previous|past|recent|newest|old|older|earlier|all)\\b", CI)) return false;
        for (String w : query.toLowerCase(Locale.ROOT).split(" ")) if (DATED.contains(w)) return true;
        return false;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // VoiceConfirm: what a short spoken reply means while a card asks whether to do something (send a Slack message,
    // store a calendar event). Only a whole utterance counts, so a sentence that merely contains "send" is a new request.

    enum Answer { YES, NO, OTHER }

    private static final Set<String> YES = new HashSet<>(Arrays.asList(
        "yes", "yep", "yeah", "ok", "okay", "sure", "confirm", "do it", "go ahead",
        "send", "send it", "send that", "send the message", "send message", "yes send", "yes send it", "post", "post it",
        "store", "store it", "store the event", "store event", "save", "save it", "save the event", "save event",
        "add", "add it", "add the event", "add event", "set it", "start it", "run it",
        "yes yes", "yes ok", "yes okay", "ok yes", "okay yes", "yeah sure", "yes sure", "sure yes", "yes do it", "yes do that",
        "do that", "please do", "yes it is", "that's right", "correct", "right", "yes that's right", "sounds good", "perfect",
        // What the recognizer makes of "save" and "send" often enough.
        "safe", "safe it", "sent", "sent it", "saved", "save that", "send this", "add that", "add this", "store that",
        // "Add it" heard as "edit" on the Duo (20 Dec 2026), and its near forms.
        "edit", "edit it", "added", "added it"));
    private static final Set<String> NO = new HashSet<>(Arrays.asList(
        "no", "nope", "cancel", "cancel it", "cancel that", "don't", "don't send", "don't send it", "do not send",
        "do not send it", "don't save", "don't save it", "don't store it", "stop", "never mind", "nevermind", "discard",
        "discard it", "no thanks", "no thank you", "drop it", "forget it"));
    private static final List<String> SENDS = Arrays.asList("send", "sent", "post");
    private static final List<String> SAVES = Arrays.asList("add", "save", "safe", "saved", "store", "put", "edit", "added");

    /**
     * The app's own spoken questions end in "Shall I?", which is in neither list, so the microphone catching the end
     * of the question is not taken for an answer. {@code button}: the card's own button ("Send", "Add"), or null. A yes
     * that names an action must name the card's: "send it" does not confirm a calendar card.
     */
    static Answer reading(String heard, String button) {
        String lowered = heard.toLowerCase(Locale.ROOT).replace('\u2019', '\'');
        StringBuilder kept = new StringBuilder();
        lowered.codePoints().filter(cp -> isLetterOrMark(cp) || cp == ' ' || cp == '\'').forEach(kept::appendCodePoint);
        List<String> words = new ArrayList<>();
        for (String w : kept.toString().split(" ")) if (!w.isEmpty()) words.add(w);
        while (!words.isEmpty() && Arrays.asList("please", "now", "thanks").contains(words.get(words.size() - 1))) {
            words.remove(words.size() - 1);
        }
        String said = String.join(" ", words);
        if (NO.contains(said)) return Answer.NO;
        // A number is more than a yes ("send 2" lost its digit and became "send": codexmb's replay).
        if (heard.codePoints().anyMatch(BridgesCore::isNumber)) return Answer.OTHER;
        if (button != null) {
            String b = button.toLowerCase(Locale.ROOT);
            boolean cardSends = false, cardSaves = false;
            for (String s : SENDS) if (b.contains(s)) cardSends = true;
            for (String s : SAVES) if (b.contains(s)) cardSaves = true;
            boolean saySends = false, saySaves = false;
            for (String w : words) { if (SENDS.contains(w)) saySends = true; if (SAVES.contains(w)) saySaves = true; }
            if (!cardSends && saySends) return Answer.OTHER;
            if (!cardSaves && saySaves && !words.contains("don't") && !words.contains("not")) return Answer.OTHER;
        }
        if (YES.contains(said)) return Answer.YES;
        // The same said in the user's own words, as the card itself puts it: "add to calendar" (Duo, 20 Dec 2026),
        // "send it to the team", "yes, save it to my calendar". Still the whole utterance, and the thing named is "it"
        // or "the/my …", so "send a message to Anna" or "add milk to my list" stays a new request.
        String lead = "(?:(?:yes|yep|yeah|ok|okay|sure|please|and|just|then|go ahead and)\\s+)*";
        // Only the card's own thing: any other noun or a word after it ("send that tomorrow", "send the invoice") is new.
        String thing = "(?:\\s+(?:it|that|this|them|message|event|(?:the|my)\\s+(?:message|event|flight|meeting|trip|reminder|timer|one)))?";
        String place = "(?:\\s+(?:to|on|in|into)\\s+(?:it|slack|(?:(?:the|my)\\s+)?(?:calendar|team|channel|slack)(?:\\s+(?:calendar|channel))?))?";
        if (whole(said, lead + "(?:add|save|store|send|post|put|confirm|do)" + thing + place)) return Answer.YES;
        if (whole(said, "(?:(?:no|nope|please)\\s+)*(?:cancel|stop|discard|drop|forget|don't|do not)(?:\\s+(?:add|save|store|send|post))?"
                + thing)) return Answer.NO;
        return Answer.OTHER;
    }

    static Answer reading(String heard) { return reading(heard, null); }

    private static boolean whole(String said, String pattern) {
        return Pattern.compile("^(?:" + pattern + ")$", CS).matcher(said).find();
    }

    /** For the log when an answer to a card was not understood: its shape, never its words. */
    static String shape(String heard) {
        List<String> words = new ArrayList<>();
        StringBuilder w = new StringBuilder();
        String s = heard.toLowerCase(Locale.ROOT);
        for (int i = 0; i <= s.length(); ) {
            int cp = i < s.length() ? s.codePointAt(i) : -1;
            if (cp >= 0 && (isLetterOrMark(cp) || cp == '\'')) {
                w.appendCodePoint(cp);
            } else {
                if (w.length() > 0) words.add(w.toString());
                w.setLength(0);
            }
            i += cp >= 0 ? Character.charCount(cp) : 1;
        }
        boolean sends = false, saves = false, agrees = false;
        for (String x : words) {
            if (SENDS.contains(x)) sends = true;
            if (Arrays.asList("add", "save", "safe", "store", "put").contains(x)) saves = true;
            if (Arrays.asList("yes", "yeah", "yep", "ok", "okay", "sure").contains(x)) agrees = true;
        }
        return words.size() + " words, a send word " + sends + ", a save word " + saves + ", a yes word " + agrees;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // LoopGuard: a reply that has started to repeat itself (the model sometimes writes the same lines over and over
    // until the reply limit: Duo, 20 Dec 2026, 500 tokens read aloud). Pure text check, no model involved.

    /**
     * Where the repetition starts (a code point index), when the end of {@code text} is the same block three times in
     * a row (a block of 12 to 240 characters), or a short block of 2 to 11 characters eight times in a row. The text
     * up to the returned index keeps one copy of the block. -1: no repetition (Swift: nil).
     */
    static int repeatStart(String text) {
        int[] all = text.codePoints().toArray();
        int n = all.length;
        if (n < 16) return -1;
        for (int p = 12; p <= 240; p++) if (repeats(all, p, 3)) return n - 2 * p;
        for (int p = 2; p <= 11; p++) if (repeats(all, p, 8)) return n - 7 * p;
        return -1;
    }

    private static boolean repeats(int[] all, int p, int times) {
        int n = all.length;
        if (p * times > n) return false;
        for (int k = 1; k < times; k++) {
            for (int i = 0; i < p; i++) if (all[n - p + i] != all[n - p - k * p + i]) return false;
        }
        // A run of one character (a line of dashes, spaces) is not a loop of words.
        Set<Integer> distinct = new HashSet<>();
        for (int i = n - p; i < n; i++) distinct.add(all[i]);
        return distinct.size() > 1 || p == 1;
    }

    /** {@code text} without the repeated copies at its end; unchanged when nothing repeats. */
    static String trimmed(String text) {
        int start = repeatStart(text);
        if (start < 0) return text;
        int[] all = text.codePoints().toArray();
        return trimWhitespace(new String(all, 0, start));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Foundation's character sets, by Unicode category.

    /** CharacterSet.whitespacesAndNewlines: Zs, tab, and the line breaks. */
    private static boolean isWhitespace(int cp) {
        return cp == '\t' || (cp >= 0x0A && cp <= 0x0D) || cp == 0x85 || cp == 0x2028 || cp == 0x2029
            || Character.getType(cp) == Character.SPACE_SEPARATOR;
    }

    /** CharacterSet.punctuationCharacters: the P* categories. */
    private static boolean isPunctuation(int cp) {
        switch (Character.getType(cp)) {
            case Character.CONNECTOR_PUNCTUATION: case Character.DASH_PUNCTUATION: case Character.START_PUNCTUATION:
            case Character.END_PUNCTUATION: case Character.INITIAL_QUOTE_PUNCTUATION: case Character.FINAL_QUOTE_PUNCTUATION:
            case Character.OTHER_PUNCTUATION:
                return true;
            default:
                return false;
        }
    }

    private static boolean isMark(int cp) {
        int t = Character.getType(cp);
        return t == Character.NON_SPACING_MARK || t == Character.ENCLOSING_MARK || t == Character.COMBINING_SPACING_MARK;
    }

    /** CharacterSet.letters: L* and M*. */
    private static boolean isLetterOrMark(int cp) { return Character.isLetter(cp) || isMark(cp); }

    /** N*: Nd, Nl, No. */
    private static boolean isNumber(int cp) {
        int t = Character.getType(cp);
        return t == Character.DECIMAL_DIGIT_NUMBER || t == Character.LETTER_NUMBER || t == Character.OTHER_NUMBER;
    }

    /** CharacterSet.alphanumerics: L*, M*, N*. */
    private static boolean isAlphanumeric(int cp) { return isLetterOrMark(cp) || isNumber(cp); }

    private static String trimWhere(String s, java.util.function.IntPredicate drop) {
        int start = 0, end = s.length();
        while (start < end) {
            int cp = s.codePointAt(start);
            if (!drop.test(cp)) break;
            start += Character.charCount(cp);
        }
        while (end > start) {
            int cp = s.codePointBefore(end);
            if (!drop.test(cp)) break;
            end -= Character.charCount(cp);
        }
        return s.substring(start, end);
    }

    private static String trimWhitespace(String s) { return trimWhere(s, BridgesCore::isWhitespace); }

    private static String trimWhitespaceAndPunctuation(String s) {
        return trimWhere(s, cp -> isWhitespace(cp) || isPunctuation(cp));
    }
}
