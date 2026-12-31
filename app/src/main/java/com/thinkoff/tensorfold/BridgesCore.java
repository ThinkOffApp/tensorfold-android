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
        final int end;     // where the written day ends
        Found(Date day, int offset, int end) { this.day = day; this.offset = offset; this.end = end; }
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
    private static final Pattern NUM_DAY = Pattern.compile("(?<![\\d./])(\\d{1,2})[./](\\d{1,2})[./](20\\d{2}|\\d{2})(?!\\d|[./]\\d)", CI);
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
                    // January, "departed 1 December" in an email of 15 December stays in the past (a reviewer's replay,
                    // 20 Dec 2026), "28 December" in a January email was last year's.
                    GregorianCalendar r = cal(tz);
                    r.setTime(reference);
                    int refYear = r.get(Calendar.YEAR);
                    Date same = make(refYear, m, d, tz);
                    if (same == null) {   // 29 February: only next year can have it
                        Date next = make(refYear + 1, m, d, tz);
                        if (next == null || next.getTime() - reference.getTime() > 183L * 86400 * 1000) return;
                        y = refYear + 1;
                    } else {
                        double gap = (same.getTime() - reference.getTime()) / 1000.0, half = 183.0 * 86400;
                        y = gap < -half ? refYear + 1 : (gap > half ? refYear - 1 : refYear);
                    }
                }
                Date date = make(y, m, d, tz);
                if (date == null) return;
                out.add(new Found(date, start, end));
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

    // "14:30", "14.30 Uhr", "klo 14.30", "2:30 PM", "7 p.m.", "19 Uhr": hour, mark, minutes, what follows. Phones and mails
    // write a narrow or no-break space before PM.
    private static final String GAP = "[\\s\\u00a0\\u202f]?";
    private static final Pattern TIME = Pattern.compile("\\b([01]?\\d|2[0-3])(?:([:.])([0-5]\\d))?(?!\\d)(?:" + GAP
        + "(uhr\\b(?!\\s\\d)|[ap]m\\b|[ap]\\.m\\b\\.?))?", CI);
    // Finnish "klo" makes the number after it a time, "19" and "9.10." too.
    private static final Pattern KLO = Pattern.compile("(?<!\\p{L})(?:klo|kello|kl|ore)\\.?\\s?$", CI);
    private static final Pattern TIME_WORD = Pattern.compile("(?<!\\p{L})(?:um|at|gegen|departs?|departing|\u00e0)\\s$", CI);
    // Prices, shares, weights: "12.50 euros", "3.15%"; and "22.12." is a day without its year.
    private static final Pattern PRICE_BEFORE = Pattern.compile("(?:\\d\\.|[\u20ac$\u00a3]\\s?|\\b(?:eur|euros?|usd|chf|gbp)\\s?)$", CI);
    private static final Pattern NO_TIME = Pattern.compile("^(?:\\.\\d|[a-gi-z]|\\s?(?:[%\u20ac$\u00a3]|euro|eur\\b|usd\\b|chf\\b|gbp\\b|dollar|kg\\b|km\\b))", CI);
    // The German "am": "um 12:30 am Dienstag" is no 12:30 AM.
    private static final Pattern GERMAN_AM = Pattern.compile("^\\s+(?:\\d{1,2}\\.|(?:(?:kommenden|n\u00e4chsten|selben|gleichen|letzten|ersten|zweiten)\\s+)?"
        + "(?:(?:mon|diens|donners|frei|sams|sonn)?tag|mittwoch|sonnabend|morgen|vormittag|nachmittag|abend)\\b)", CI);
    // "12:30 am Hauptbahnhof", but in English "leaves at 9 am Hauptbahnhof Munich, arriving 1 pm".
    private static final Pattern GERMAN_PLACE = Pattern.compile("^\\s+(?:bahnhof|hauptbahnhof|flughafen)\\b", CI);
    private static final Pattern GERMAN = Pattern.compile("\\b(?:uhr|um|ist|und|der|das|ihr|dein|nach|vom)\\b", CI);
    private static final Pattern ENGLISH = Pattern.compile("\\b(?:the|is|at|on|your|with|from|to|and|pm|p\\.m|january|february|march|may|june|july|october|december)\\b", CI);
    private static final Pattern UM_BEFORE = Pattern.compile("\\b(?:um|gegen|ab|von|bis)\\s$", CI);
    private static final Pattern MORE_WORDS = Pattern.compile("^\\s+[\\p{L}\\d]", CI);
    /**
     * "am" as it is written, with more words after it: only then can it be the German word. "Dr. van der Meer ... at 9 AM"
     * is an English text with a German name in it.
     */
    private static boolean isGermanAm(String mark, String before, String after, boolean allGerman, boolean english) {
        return mark.equals("am") && MORE_WORDS.matcher(after).find()
            && (allGerman || GERMAN_AM.matcher(after).find() || !english && GERMAN_PLACE.matcher(after).find() || UM_BEFORE.matcher(before).find());
    }

    // The rest of "7 to 9 PM", "2:00 to 3:30 PM", "19 bis 21 Uhr", "14-16 Uhr" after its first time.
    private static final Pattern RANGE_END = Pattern.compile("^(\\s?[-\u2013\u2014]\\s?|\\s(?:to|until|till|bis|and|und)\\s)([01]?\\d|2[0-3])(?:[:.]([0-5]\\d))?(?!\\d)(?:"
        + GAP + "(uhr\\b|[ap]m\\b|[ap]\\.m\\b\\.?))?", CI);
    // "Gate 7 - 2:30 PM": the number is no time. "a table for 2 - 7 PM" may be one.
    private static final Pattern NUMBERED = Pattern.compile("\\b(?:gate|terminal|platform|track|room|row|seats?|hall|stage|zone|door|floor|level|bus|line|gleis|saal|raum|reihe|platz|halle|no\\.?|nr\\.?)[:#]?\\s$", CI);
    // These only before a dash: "Studio 2 – 20:15", but "group 5 to 6 pm" is a range.
    private static final Pattern NUMBERED_DASH = Pattern.compile("\\b(?:flight|train|tram|block|coach|carriage|car|wagon|wagen|studio|part|pier|quay|lane|court|table|desk|booth|section|session|pavilion|group"
        + "|unit|suite|apartment|building|room\\s?no|exit|entrance|stop|screen|auditorium|theat(?:re|er)|day|week|round|chapter|episode|season|number"
        + "|zimmer|kino|teil|tisch|tag|portti|sali|laituri|raide|vaunu|paikka|huone)[:#]?\\s$", CI);
    // "Kino 3 – 20:15" or "Kino 18 – 20:30", "Day 2 – 9:30" or "Open day 10 – 16:00": from 7 on nobody can tell.
    private static final Pattern NUMBER_OR_RANGE = Pattern.compile("\\b(?:session|group|class|court|number|day|week|screen|studio|part|kino|teil|tag|table|tisch|sali)[:#]?\\s$", CI);
    // "LH 12 – 14:30": a flight and its time.
    private static final Pattern FLIGHT_BEFORE = Pattern.compile("\\b(?!(?:AM|PM|AT|UM|KL|ON|TO|AB)\\s)(?:[A-Z]{2}|[A-Z]\\d|\\d[A-Z]|ICE|TGV|RJX)\\s$", CS);
    private static final Pattern RANGE_BEGINS = Pattern.compile("(?:^|[,:;(\\n]|\\b(?:is|runs|lasts|opens?|(?:mon|tues|wednes|thurs|fri|satur|sun)day|today|tomorrow|meeting|lunch|dinner|breakfast|brunch"
        + "|appointment|class|course|concert|party|event|workshop|conference|visit|call|tour|interview|training|show|exam|konzert|termin|treffen))\\s?$", CI);
    // "open until 9 PM": an end, no start.
    private static final Pattern UNTIL = Pattern.compile("\\b(?:until|till|bis)\\s$", CI);
    private static final Pattern RANGE_LEAD = Pattern.compile("\\b(?:from|between|at|von|zwischen|um|klo|kl\\.?)\\s$", CI);

    /**
     * The times of day written in {@code text}, as {offset, hour, minute}. "7 to 9 PM" is one time, its start: 19:00
     * (the end was saved, 24 Dec 2026). Not the "22.12" of a day in {@code days}
     * (22.12.2026 was read as 22:12), nor a price; "2:30 PM" is 14:30.
     */
    static List<int[]> times(String text, List<Found> days) {
        List<int[]> sure = new ArrayList<>(), dotted = new ArrayList<>(), last = new ArrayList<>();
        boolean english = ENGLISH.matcher(text).find(), allGerman = GERMAN.matcher(text).find() && !english;
        Matcher m = TIME.matcher(text);
        int rangeEnd = 0;
        while (m.find()) {
            if (m.start() < rangeEnd || inDay(days, m.start(), m.end())) continue;
            String before = text.substring(Math.max(0, m.start() - 12), m.start()), after = text.substring(m.end());
            String mark = m.group(4) == null ? "" : m.group(4);
            if (isGermanAm(mark, before, after, allGerman, english)) mark = "";
            boolean klo = KLO.matcher(before).find(), dot = ".".equals(m.group(2));
            int hour = Integer.parseInt(m.group(1)), minute = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
            boolean start = false;
            Matcher r = RANGE_END.matcher(after);
            if (r.find() && !inDay(days, m.end() + r.start(2), m.end() + r.end())) {
                String rest = after.substring(r.end()), endMark = r.group(4) == null ? "" : r.group(4);
                String word = r.group(1).trim().toLowerCase(Locale.ROOT);
                if (isGermanAm(endMark, word + " ", rest, allGerman, english)) endMark = "";
                boolean bare = m.group(3) == null && mark.isEmpty() && !klo, dash = word.matches("[-\u2013\u2014]");
                int endHour = Integer.parseInt(r.group(2)), endMinute = r.group(3) == null ? 0 : Integer.parseInt(r.group(3));
                // "Kiosk 3 - 2:30 PM" is hardly from 3 in the night. But "6 - 12 PM" is a morning.
                boolean night = dash && endMark.matches("(?i)p.*") && hour < 7 && endHour != 12 && hour * 60 >= endHour * 60 + endMinute;
                boolean numbered = bare && (NUMBERED.matcher(before).find() || FLIGHT_BEFORE.matcher(before).find()
                    || dash && NUMBERED_DASH.matcher(before).find());
                if (numbered && dash && hour >= 7 && hour < endHour && NUMBER_OR_RANGE.matcher(before).find()) { rangeEnd = m.end() + r.end(); continue; }
                if ((!endMark.isEmpty() || r.group(3) != null) && !numbered) {
                    int restAt = m.end() + r.end();
                    if (endMark.isEmpty() && NO_TIME.matcher(rest).find()) { rangeEnd = restAt; continue; }   // "12.50 - 14.30 euros"
                    if (bare && !RANGE_LEAD.matcher(before).find()) {
                        // A number and a time, or a range? "9 to 10:30" and "9-16:30" are ranges, and "12 – 14:30" right after
                        // the day, a comma or the event's name. Else no time is certain ("Christmas market 11 - 20:00",
                        // "Dinner for 2 to 7 PM"): the end was saved as the start.
                        boolean and = word.equals("and") || word.equals("und");
                        int minutes = endHour * 60 + endMinute - hour * 60;
                        boolean clear = RANGE_BEGINS.matcher(before).find() || rightAfterDay(days, m.start())
                            || hour >= 6 && r.group(1).equals(word) || hour >= 7 && minutes > 0 && minutes <= 240;   // "Yoga 18 – 19:30"
                        if (and || before.matches("(?is).*\\bfor\\s")
                                || !clear && (night || endMark.isEmpty() && (dash || hour > endHour))) { rangeEnd = restAt; continue; }
                    }
                    rangeEnd = restAt;
                    start = true;
                    if (mark.isEmpty() && !endMark.isEmpty()) {
                        mark = endMark;
                        if (hour >= 1 && hour <= 12 && !endMark.equalsIgnoreCase("uhr")) {
                            // The start takes the end's half of the day, unless it would then come after it: "11 to 1 PM".
                            boolean pm = Character.toLowerCase(endMark.charAt(0)) == 'p';
                            int from = (hour % 12 + (pm ? 12 : 0)) * 60 + minute;
                            int to = (endHour % 12 + (pm ? 12 : 0)) * 60 + endMinute;
                            if (from >= to) mark = pm ? "am" : "pm";
                        } else mark = "uhr";
                    }
                }
            }
            if (m.group(3) == null && mark.isEmpty() && !klo && !start || UNTIL.matcher(before).find()) continue;
            if (dot && mark.isEmpty() && (NO_TIME.matcher(after).find() || PRICE_BEFORE.matcher(before).find())) continue;
            boolean named = klo || !mark.isEmpty() || TIME_WORD.matcher(before).find();
            List<int[]> to = dot && !named ? dotted : sure;
            if (to == dotted && after.matches("(?s)\\.(?:\\s.*)?") && hour >= 1 && minute >= 1 && minute <= 12) {
                // "22.12. um 14:30": a day and month. But "on 22 December 2026, 14.10." ends its sentence with a time.
                if (!after.matches("(?s)\\.(?:\\s*|\\s+\\p{Lu}.*)") || !besideDay(text, days, m.start())) continue;
                to = last;
            }
            if (hour <= 12 && !mark.isEmpty() && !mark.equalsIgnoreCase("uhr")) {
                hour = hour % 12 + (Character.toLowerCase(mark.charAt(0)) == 'p' ? 12 : 0);
            }
            to.add(new int[] {m.start(), hour, minute});
        }
        // A bare "3.15" counts only when no time is written more plainly.
        return !sure.isEmpty() ? sure : !dotted.isEmpty() ? dotted : last;
    }

    private static boolean inDay(List<Found> days, int start, int end) {
        for (Found f : days) if (start < f.end && end > f.offset) return true;
        return false;
    }

    private static boolean rightAfterDay(List<Found> days, int at) {
        for (Found f : days) if (f.end <= at && at - f.end <= 1) return true;
        return false;
    }

    /** Right after a day written with its year. */
    private static boolean besideDay(String text, List<Found> days, int at) {
        for (Found f : days) {
            if (f.end <= at && text.substring(f.offset, f.end).matches("(?s).*20\\d{2}") && text.substring(f.end, at).matches(",?\\s{0,2}")) return true;
        }
        return false;
    }

    private static final Pattern LEAVE = Pattern.compile("\\b(?:depart|departs|departing|departure|leave|leaves|leaving)\\b", CI);
    private static final Pattern FLIGHT_CODE = Pattern.compile("\\b[A-Z]{2}\\s?\\d{2,4}\\b", CS);
    private static final Pattern TO_PLACE = Pattern.compile("\\bto\\s+(\\p{Lu}\\p{Ll}+(?:\\s\\p{Lu}\\p{Ll}+)?)", CS);
    private static final Pattern FLIGHT = Pattern.compile("\\bflight\\b", CI);

    /**
     * The arguments for add_event taken from the chat's own words ("Your next flight is LF718 to Hangzhou on
     * Tuesday, 22 December 2026, departing at 14:30"), for when the model will not write the call itself. With
     * calendar access the app saves it at once, without asking, so a guess must not get this far (see chatEvent).
     * null without a day ahead and a time in the same text.
     */
    static Map<String, String> eventArgs(String text, Date now, TimeZone tz) {
        Date today = startOfDay(now, tz);
        Found first = null;
        List<Found> days = days(text, now, tz);
        for (Found f : days) if (!f.day.before(today)) { first = f; break; }
        if (first == null) return null;
        List<int[]> times = times(text, days); // start, hour, minute
        // The departure time: the first after "depart"/"leave", else the time nearest the day ("departs at 14:30 on 22
        // December, arriving at 08:45 on 23 December" took 08:45: a reviewer's replay).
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

    // "add a dinner reservation", "add Anna's flight": another event than the chat's.
    private static final Pattern ANOTHER_EVENT = Pattern.compile("\\b(?:add|put|save|store|schedule|book|create|make)\\s+(?:me\\s+)?"
        + "(?:(?:an?|another|one\\s+more|new)\\b|(?!(?:today|tonight)\\b)\\p{L}+['\u2019]s\\b)", CI);
    private static final Pattern MONTH_WORD = Pattern.compile("(?<!\\bwith\\s)\\b(?!may\\b)(" + MONTH_PATTERN + ")\\b|\\b(?:in|on|this|next|early|late)\\s+(may)\\b", CI);
    private static final Pattern ORDINAL = Pattern.compile("\\b(\\d{1,2})(?:st|nd|rd|th)\\b", CI);
    private static final Pattern WEEKDAY = Pattern.compile("\\b(sun|mon|tues|wednes|thurs|fri|satur)days?\\b", CI);
    private static final Pattern NEAR_DAY = Pattern.compile("\\b(today|tonight|tomorrow)\\b", CI);
    private static final Pattern PART_OF_DAY = Pattern.compile("\\b(morning|afternoon|evening|tonight|noon|midnight)\\b", CI);
    private static final Pattern LOOSE_DAY = Pattern.compile("\\b(?:week|weekend|month|year|yesterday)\\b", CI);
    private static final Pattern AT_HOUR = Pattern.compile("\\bat\\s+(\\d{1,2})(?![:.]?\\d)(?!\\s?[ap]\\.?m)", CI);

    /** What {@code re} names in {@code text}, in small letters: its last group that matched, of each place. */
    private static List<String> named(Pattern re, String text) {
        List<String> out = new ArrayList<>();
        Matcher m = re.matcher(text);
        while (m.find()) {
            for (int i = m.groupCount(); i >= 1; i--) {
                if (m.group(i) == null) continue;
                out.add(m.group(i).toLowerCase(Locale.ROOT));
                break;
            }
        }
        return out;
    }

    /**
     * The request's own day and time, where it has any, are those of {@code start}: "add my flight on Tuesday to my
     * calendar" is the chat's flight on a Tuesday, "put it on my calendar tomorrow at 10" is not.
     */
    private static boolean sameTime(String request, String start, Date now, TimeZone tz) {
        List<Found> event = days(start, now, tz);
        List<int[]> clock = times(start, event);
        if (event.isEmpty() || clock.isEmpty()) return false;
        Date day = event.get(0).day;
        int hour = clock.get(0)[1], minute = clock.get(0)[2];
        GregorianCalendar c = cal(tz);
        c.setTime(day);
        if (LOOSE_DAY.matcher(request).find()) return false;
        List<Found> own = days(request, now, tz);
        for (Found f : own) if (!f.day.equals(day)) return false;
        for (int[] t : times(request, own)) if (t[1] != hour || t[2] != minute) return false;
        for (String h : named(AT_HOUR, request)) if (asInt(h) == null || asInt(h) != hour && asInt(h) + 12 != hour) return false;
        for (String month : named(MONTH_WORD, request)) if (!Objects.equals(MONTH_NUMBERS.get(month), c.get(Calendar.MONTH) + 1)) return false;
        for (String d : named(ORDINAL, request)) if (!Objects.equals(asInt(d), c.get(Calendar.DAY_OF_MONTH))) return false;
        long away = Math.round((startOfDay(day, tz).getTime() - startOfDay(now, tz).getTime()) / 86400000.0);
        for (String near : named(NEAR_DAY, request)) if (away != (near.equals("tomorrow") ? 1 : 0)) return false;
        List<String> names = Arrays.asList("sun", "mon", "tues", "wednes", "thurs", "fri", "satur");
        int reach = has(request, "\\bnext\\s+\\p{L}+day", CI) ? 14 : 7;
        // With the date itself beside it, a weekday may be any week's.
        for (String w : named(WEEKDAY, request)) {
            if (names.indexOf(w) != c.get(Calendar.DAY_OF_WEEK) - 1 || own.isEmpty() && away > reach) return false;
        }
        for (String part : named(PART_OF_DAY, request)) {
            boolean other;
            switch (part) {
                case "morning": other = hour >= 12; break;
                case "afternoon": other = hour < 12 || hour >= 18; break;
                case "noon": other = hour != 12; break;
                case "midnight": other = hour != 0; break;
                default: other = hour < 17;
            }
            if (other) return false;
        }
        return true;
    }

    /** Kinds of event, and the words that say the same in the answer. "Event", "booking", "trip" and "ticket" may be any. */
    private static final Map<String, Set<String>> KINDS = new HashMap<>();
    static {
        String[][] same = {
            {"flight", "flight", "fly", "flie", "flying", "plane", "flug", "lento"}, {"train", "train", "rail", "zug", "juna"},
            {"hotel", "hotel", "hostel", "airbnb"}, {"meeting", "meeting", "meet"}, {"concert", "concert", "gig", "konzert", "konsertti"},
            {"appointment", "appointment", "visit", "checkup", "consultation", "dentist", "doctor", "haircut", "termin"},
            {"visit", "visit", "visiting"}, {"dinner", "dinner", "supper"}, {"class", "class", "lesson", "course"},
            {"movie", "movie", "film", "cinema"}, {"doctor", "doctor", "gp"},
        };
        for (String[] k : same) KINDS.put(k[0], new HashSet<>(Arrays.asList(k).subList(1, k.length)));
        for (String one : ("lunch breakfast brunch dentist birthday party wedding funeral interview workshop conference deadline exam bus ferry haircut "
                + "tour webinar delivery surgery call match game lesson course yoga gym pilates massage physio therapy opera museum exhibition film "
                + "theatre theater festival training barbecue picnic supper gig").split(" ")) KINDS.put(one, Collections.singleton(one));
    }
    private static Set<String> stems(String words) {
        Set<String> out = new HashSet<>();
        for (String w : words.split(" ")) out.add(stem(w));
        return out;
    }
    /** Words of a request that say nothing about which event it means. */
    private static final Set<String> PLAIN_WORDS = stems("it that this these those them the my our your a an and or of for from to on in at with into onto as is are "
        + "i we you me us can could would will may might please now too also just then so ok okay hey thank thanks next upcoming first last same above "
        + "trip booking reservation itinerary event date ticket detail info information invitation entry one thing journey travel airport airline "
        + "calendar kalenteri add put save store schedule book create make booked scheduled saved mentioned found told said showed gave have has had "
        + "starting departing leaving departure all both whole today tonight tomorrow morning afternoon evening noon midnight "
        + "sunday monday tuesday wednesday thursday friday saturday am pm st nd rd th");
    static { for (String month : MONTH_NUMBERS.keySet()) if (!month.equals("jan")) PLAIN_WORDS.addAll(wordSet(month)); }
    /** Said around "put it on my calendar", about no event. */
    private static final Set<String> SMALL_TALK = stems("great good perfect nice awesome cool excellent wonderful super amazing lovely fine right correct exactly "
        + "yes yeah yep sure alright well oh wow sorry actually again love like want need know think remember forget let sound look help hi hello "
        + "find check search see go do does did don not no been be was were if when what which where how but because important read tell show give get got "
        + "there here he she they him her any some more soon very really all right qwen cheers");
    /** A reason to take the chat's event: a word that points at it, or a name any event has. */
    private static final Pattern POINTS = Pattern.compile("\\b(?:it|that|this|these|those|them|both|all|the\\s+(?:\\p{L}+\\s+)?one|above|mentioned|found|told|said|showed|gave"
        + "|trips?|bookings?|reservations?|itinerary|events?|dates?|tickets?|details?|info|information|invitation|journey)\\b", CI);
    /** Alone these are no reason: "schedule time for work", "add my first day". */
    private static final Set<String> WEAK_WORDS = stems("work family personal shared day time new google apple outlook phone");
    /** Of a list: "add both flights", "the last one". */
    private static final Pattern OF_SEVERAL = Pattern.compile("\\b(?:last|first|both|all|them|these|those|flights|trains|meetings|appointments|events|bookings|reservations|trips|dates|tickets)\\b", CI);
    // Words without a meaning of their own: "my work calendar", "this new flight", "that works for me", "on time".
    private static String withoutPhrases(String text) {
        return text.replaceAll("(?i)\\b(?:work|family|personal|shared|google|apple|outlook|phone)(?:['\u2019]s)?\\s+(?=calendars?\\b)", "")
            .replaceAll("(?i)\\b(this|that|these|those)\\s+new\\b", "$1").replaceAll("(?i)\\b(?:this|that|the)\\s+(?:day|time)\\s+and\\s+(?=(?:the\\s+)?(?:date|day|time)\\b)", "")
            .replaceAll("(?i)\\b(?:this|that|the)\\s+(?:date|day|time)(?:\\s+and\\s+(?:the\\s+)?(?:date|day|time))?(?=\\s*(?:$|[,.!?]|works\\b|is\\b|suits\\b))", "this")
            .replaceAll("(?i)\\bworks\\b(?!\\s+(?:on|at)\\b)|\\b(?:on|in|this)\\s+time\\b|\\bon\\s+(?:my|the)\\s+phone\\b", " ");
    }
    private static String stem(String word) {
        return word.length() > 3 && word.endsWith("s") && !word.endsWith("ss") ? word.substring(0, word.length() - 1) : word;
    }
    /** "LF 718" as "LF718". */
    private static String joinedCodes(String text) {
        return text.replaceAll("\\b(?!(?:AM|PM|AT|ON|IN|TO|UM|KL|NO)\\s)([A-Z]{2})\\s(\\d{2,4})\\b", "$1$2");
    }
    private static final Pattern TRAIN_CODE = Pattern.compile("\\b(ICE|ECE|IC|EC|EN|NJ|RE|RB|IRE|IR|RJX|RJ|TGV|TER|AVE)\\s?(\\d{1,5})\\b", CS);
    /** "ICE 599", "RE 7" as "ice599", "re7". */
    private static Set<String> trainCodes(String text) {
        Set<String> out = new HashSet<>();
        Matcher m = TRAIN_CODE.matcher(text);
        while (m.find()) out.add((m.group(1) + m.group(2)).toLowerCase(Locale.ROOT));
        return out;
    }
    private static List<String> codes(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("\\b(?!(?:AM|PM)\\d)[A-Z]{2}\\d{2,4}\\b", CS).matcher(joinedCodes(text));
        while (m.find()) out.add(m.group().toLowerCase(Locale.ROOT));
        return out;
    }
    /** The words of a text as they are compared: small letters, no accents, no plural s. */
    private static Set<String> wordSet(String text) {
        String plain = java.text.Normalizer.normalize(joinedCodes(text), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT).replaceAll("['\u2019]s\\b", "");
        Set<String> out = new HashSet<>();
        for (String w : plain.split("[^\\p{L}\\p{N}]+")) if (!w.isEmpty()) out.add(stem(w));
        return out;
    }
    private static Set<String> kindsIn(Set<String> words) {
        Set<String> out = new HashSet<>();
        for (Map.Entry<String, Set<String>> k : KINDS.entrySet()) if (!Collections.disjoint(k.getValue(), words)) out.add(k.getKey());
        return out;
    }
    private static boolean names(String text, String word) {
        Set<String> same = KINDS.containsKey(word) ? KINDS.get(word) : Collections.singleton(word);
        Set<String> here = wordSet(text);
        return !Collections.disjoint(same, here) || word.equals("flight") && !codes(text).isEmpty()
            || word.equals("train") && !trainCodes(text).isEmpty() && !here.contains("flight") || trainCodes(text).contains(word);
    }
    private static boolean namesAll(String text, Set<String> words) {
        for (String w : words) if (!names(text, w)) return false;
        return true;
    }

    // "add <what> to my calendar", "add to my calendar <what>".
    private static final Pattern OBJECT = Pattern.compile("\\b(?:add|put|save|store|schedule|book)\\b((?:(?!\\b(?:add|put|save|store|schedule|book)\\b)(?:[^.?!]|\\.(?=\\S)|(?<=[ap]\\.m)\\.)){0,160}?)"
        + "\\b(?:to|on|in|into|onto)\\s+(?:(?:my|the|our|your)\\s+)?(?:(?!(?:to|on|in|into|onto)\\b)[\\p{L}]+\\s+){0,2}calendars?\\b([^.?!\\n]*)", CI);
    private static final Pattern WITH_NAME = Pattern.compile("\\bwith\\s+(\\p{Lu}\\p{L}+)", CS);

    private static Set<String> telling(String text) {
        Set<String> out = new HashSet<>();
        for (String w : wordSet(TRAIN_CODE.matcher(withoutPhrases(text)).replaceAll(" "))) if (!PLAIN_WORDS.contains(w) && !w.matches("\\d+(?:st|nd|rd|th|am|pm|h)?")) out.add(w);
        return out;
    }

    /** Which event a request means. */
    private static final class Meant {
        /** "the meeting with Anna" gives meeting and anna, "it" none: all of them must be in the answer. */
        final Set<String> words = new HashSet<>();
        /** What the request says around it, when it then only points: "Anna's coming over, put that on my calendar". */
        final Set<String> before = new HashSet<>();
        /** "Dentist! Add to my calendar": nothing points at the chat, so all of {@code before} must be in the answer. */
        boolean bare;
        /** The request has a reason to mean the chat's event at all; "add my first day at work" has none. */
        boolean reason;
        /** "both flights", "the last one": no single event of an answer that has several. */
        boolean several;
    }

    private static Meant meant(String request, boolean dated) {
        Meant out = new Meant();
        String what = request, around = "";
        boolean points = false;
        Matcher m = OBJECT.matcher(request);
        if (m.find()) {
            what = m.group(1);
            String after = request.substring(m.end());
            out.bare = wordSet(what).isEmpty();
            points = !out.bare;
            around = request.substring(0, m.start());
            // "Add to my calendar.\nDinner with Tom", "add this to my calendar\nBob's visit".
            if (out.bare || after.startsWith("\n") && has(what, "\\bthis\\b", CI)) around += "\n" + after;
            if (out.bare || m.group(2).trim().startsWith(":")) what += " " + m.group(2);
        }
        out.words.addAll(telling(what));
        if (out.bare) out.words.removeAll(SMALL_TALK);
        Set<String> strong = new HashSet<>(out.words);
        strong.removeAll(WEAK_WORDS);
        out.reason = !strong.isEmpty() || out.bare && out.words.isEmpty() || dated || POINTS.matcher(what).find();
        out.several = OF_SEVERAL.matcher(out.bare ? what + " " + around : what).find();
        // "The concert is great, put it on my calendar": what "it" is stands before.
        if (out.words.isEmpty() && (points || out.bare)) {
            out.words.addAll(wordSet(request));
            out.words.retainAll(KINDS.keySet());
            out.before.addAll(telling(around));
            out.before.removeAll(SMALL_TALK);
        }
        for (Pattern re : new Pattern[] {WITH_NAME, TO_PLACE}) {
            Matcher n = re.matcher(request);
            while (n.find()) out.words.addAll(telling(n.group(1)));
        }
        out.words.addAll(codes(request));
        out.words.addAll(trainCodes(request));
        out.reason |= !codes(request).isEmpty() || !trainCodes(request).isEmpty();
        return out;
    }

    private static final Pattern SENTENCE_BREAK = Pattern.compile("\\n+|(?<=[.!?])(?<!\\b(?:Dr|Mr|Ms|St|Nr|No)\\.)(?<!\\d\\.)\\s+(?=\\p{Lu})"
        + "|(?<=[:.]\\d{2}\\.|\\d{4}\\.)\\s+(?=\\p{Lu})|;\\s+|,?\\s+and\\s+(?=(?:your|the|you)\\s)", CS);
    private static final Pattern ARRIVES = Pattern.compile("\\b(?:arriv|land|reach|return)", CI);

    /** The text names a kind of event that is none of those asked for. */
    private static boolean others(String text, Set<String> asked) {
        for (String kind : kindsIn(wordSet(text))) {
            boolean same = false;
            for (String a : asked) same |= !Collections.disjoint(KINDS.get(a), KINDS.get(kind));
            if (!same) return true;
        }
        return false;
    }

    private static boolean severalDays(List<Found> days) {
        for (Found f : days) if (!f.day.equals(days.get(0).day)) return true;
        return false;
    }

    /** The answer tells of more than one event with a day and a time (those of another kind than asked for left out). */
    private static boolean severalEvents(String answer, Set<String> asked, Date now, TimeZone tz) {
        Set<String> starts = new HashSet<>(), codes = new HashSet<>();
        for (String piece : SENTENCE_BREAK.split(answer)) {
            if (!asked.isEmpty() && others(piece, asked)) continue;
            codes.addAll(codes(piece));
            codes.addAll(trainCodes(piece));
            Map<String, String> args = eventArgs(piece, now, tz);
            if (args == null || has(piece, "\\b(?:arriv|land|reach)", CI)) continue;
            List<Found> days = days(piece, now, tz);
            if (severalDays(days) && times(piece, days).size() > 1) return true;
            starts.add(args.get("start"));
        }
        return starts.size() > 1 || codes.size() > 1;
    }

    /** Two events in one sentence cannot be told apart, unless it is one that ends on another day. */
    private static boolean clear(String text, Set<String> asked, Set<String> other, Date now, TimeZone tz) {
        List<Found> days = days(text, now, tz);
        if (!severalDays(days)) return !others(text, asked) || times(text, days).size() < 2;
        if (others(text, asked)) return false;
        return ARRIVES.matcher(text).find() || namesAll(text.substring(0, days.get(0).offset), other);
    }

    /** The parts of an answer that can be the event {@code words} name, the likeliest first. An answer may tell of several. */
    private static List<String> parts(String answer, Set<String> words, boolean dated, Date now, TimeZone tz) {
        List<String> out = new ArrayList<>();
        String[] pieces = SENTENCE_BREAK.split(answer);
        if (words.isEmpty()) {
            out.add(answer);
            if (dated) out.addAll(Arrays.asList(pieces));
            return out;
        }
        Set<String> asked = new HashSet<>(words), other = new HashSet<>(words);
        asked.retainAll(KINDS.keySet());
        other.removeAll(asked);
        List<Integer> starts = new ArrayList<>();
        for (int i = 0; i < pieces.length; i++) {
            if (!namesAll(pieces[i], words)) continue;
            starts.add(i);
            if (clear(pieces[i], asked, other, now, tz)) out.add(pieces[i]);
        }
        for (int i = 0; i < pieces.length && starts.isEmpty(); i++) {
            for (String w : words) if (starts.isEmpty() && names(pieces[i], w)) starts.add(i);
        }
        for (int first : starts) {
            String text = pieces[first];
            for (int i = first + 1; i < pieces.length; i++) {
                String longer = text + "\n" + pieces[i];
                if (others(pieces[i], asked) || !Collections.disjoint(kindsIn(wordSet(pieces[i])), asked) && severalDays(days(longer, now, tz))) break;
                text = longer;
            }
            if (namesAll(text, words) && clear(text, asked, other, now, tz)) out.add(text);
        }
        if (other.isEmpty() && namesAll(answer, words) && !others(answer, asked) && !severalDays(days(answer, now, tz))) out.add(answer);
        return out;
    }

    /**
     * The event {@code request} means, from the chat's answers, the newest first: the newest that names a day and a time,
     * as add_event's arguments. "Put it on my calendar" is the event the chat just named; what the request says of its own
     * (a kind of event, a name, a place, a flight, a day, a time) must be in the answer too, so "add the meeting with Anna"
     * never saves the chat's flight. "Add work to my calendar" says nothing of the chat's event: none. Not an older one when a newer answer gives only other days ("Dinner is on 23
     * December"). null: none.
     */
    static Map<String, String> chatEvent(String request, List<String> answers, Date now, TimeZone tz) {
        if (ANOTHER_EVENT.matcher(request).find()) return null;
        boolean dated = !days(request, now, tz).isEmpty();
        for (Pattern p : new Pattern[] {MONTH_WORD, ORDINAL, WEEKDAY, AT_HOUR}) dated |= p.matcher(request).find();
        Meant meant = meant(request, dated);
        if (!meant.reason) return null;
        Set<String> words = meant.words, before = meant.before;
        Set<String> asked = new HashSet<>(words), other = new HashSet<>(words);
        asked.retainAll(KINDS.keySet());
        other.removeAll(asked);
        Date tomorrow = new Date(startOfDay(now, tz).getTime() + 86400L * 1000);
        Set<Date> newer = new HashSet<>();
        for (String answer : answers) {
            // It points at its own words: they must be in this answer.
            boolean pointed = before.isEmpty();
            for (String w : before) pointed |= names(answer, w);
            if (meant.bare) pointed = namesAll(answer, before);
            if (pointed) {
                for (String part : parts(answer, words, dated, now, tz)) {
                    Map<String, String> args = eventArgs(part, now, tz);
                    if (args == null || !sameTime(request, args.get("start"), now, tz)) continue;
                    if (meant.several && severalEvents(answer, asked, now, tz)) return null;
                    return newer.isEmpty() || newer.contains(days(args.get("start"), now, tz).get(0).day) ? args : null;
                }
                // Clearly about something else ("Dinner is on 23 December" for "add my flight"): it does not count.
                Set<String> found = kindsIn(wordSet(answer));
                if (!asked.isEmpty() && !found.isEmpty() && Collections.disjoint(found, asked)) continue;
                Matcher place = TO_PLACE.matcher(answer);
                if (!other.isEmpty() && place.find() && Collections.disjoint(wordSet(place.group(1)), words)) continue;
            }
            for (Found f : days(answer, now, tz)) if (!f.day.before(tomorrow)) newer.add(f.day);
        }
        return null;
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
        if (calendar) names.add("calendar");
        if (drive) names.addAll(Arrays.asList("google drive", "google docs?"));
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
        return gmail && asksMail(text) || drive && asksDrive(text);
    }

    // "Drive" and "mail" are plain English words too: "how long does it take to drive to Tampere" and "write a new email"
    // were answered with "Google Drive is not connected". So they count only where they are clearly the place.
    private static final Pattern DRIVE_PLACE = Pattern.compile("\\b(?:in|on|from)\\s+my\\s+drive\\b(?!\\s+(?:home|to|back|through|down|along)\\b)"
        + "|\\b(?:search|find|check|look|read|show|open|list|any|files?|documents?|sheets?|folders?)\\b[^.?!]{0,80}\\b(?:in\\s+(?:the\\s+)?|from\\s+)drive\\b(?!\\s+(?:home|to|back|through)\\b)"
        + "|\\b(?:search|find|check|look|read|show|open|list|get|files?|documents?|sheets?|folders?|presentation|slides)\\b[^.?!]{0,80}\\b(?:on|from)\\s+drive(?=\\s*(?:$|[.?!,])|\\s+(?:for|about|please)\\b)"
        + "|\\b(?:search|find|check|show|open|list|get|my|recent)\\b[^.?!]{0,40}(?<!\\b(?:hard|flash|usb|thumb|external|disk|test|the)\\s)\\bdrive\\s+(?:files?|documents?|docs?|folders?)\\b"
        + "|\\b(?:search|check|browse|look\\s+(?:in|through|on))\\s+(?:my\\s+|the\\s+)?drive\\s+(?:for|about)\\b"
        + "|\\b(?:search|check|browse|open|show|list|read)\\s+(?:me\\s+)?my\\s+drive\\b(?!\\s+(?:home|to|from|back|through)\\b)"
        + "|\\bmy\\s+drive\\s+(?:files?|documents?|docs?|folders?)\\b"
        + "|^\\s*(?:(?:please|ok|okay|now|then|and|can you|could you)[, ]+)*(?:check|search|open|browse|show(?:\\s+me)?|look\\s+(?:in|at|through|on))\\s+(?:my\\s+)?drive\\s*(?:please|now|again)?\\s*$"
        + "|\\b(?:search|check|browse|open|look\\s+(?:in|through|on))\\s+(?:my\\s+)?drive(?=\\s*[:,]|\\s+(?:and|then)\\s+(?:summari[sz]e|tell|show|read|give|list|open|find|look|see)\\b)", CI);
    private static final String DOC = "(?:files?|documents?|docs?|folders?|(?:spread)?sheets?|slides|presentations?|pdfs?|photos?|pictures?|scans?|leases?|contracts?|agreements?|invoices?|receipts?"
        + "|bills?|budgets?|plans?|lists?|schedules?|forms?|insurance|registration|papers?|tickets?|cv|resume|letters?|notes?|reports?|essay|thesis|draft|proposal|certificates?|manuals?|recipes?)";
    // "on Drive", also "on drive" where nothing but the end or the next request follows. With its capital letter it is the
    // service, unless a way follows.
    private static final String ON_DRIVE = "\\b(?:on|in|from|to)\\s+(?:drive(?=\\s*(?:$|[.?!,;:])|\\s+(?:for|about|please|now|then|"
        + "and\\s+(?:then\\s+)?(?:summari[sz]e|tell|show|read|send|give|put|make|list|open|find|write|translate|compare|explain|check))\\b)"
        + "|(?-i:Drive)\\b(?!\\s+(?:home|to|back|through|down|along|mode|[a-z]\\b)))";
    // "do I have a lease on Drive?", "what's on Drive", "search the lease on Drive and summarize it", "the lease on Drive".
    // "who was in Drive?" and "why is my car stuck in Drive" name no file and look nothing up.
    private static final Pattern DRIVE_LOOK = Pattern.compile("\\b(?:anything|something|what did \\p{L}+ (?:put|save|upload|share))\\b[^.?!]{0,60}" + ON_DRIVE
        + "|^\\s*(?:in|on)\\s+(?-i:Drive)\\s*,|" + "\\b(?:search|find|check|look|read|show|open|list|get|save|store|upload|summari[sz]e|compare|translate|do (?:i|we)(?: still| already)? have|did (?:i|we)|have (?:i|we))\\b"
            + "(?:(?!\\b(?:effects?|impact|influence|focus|depends?|based|have on|has on)\\b)[^.?!]){0,80}" + ON_DRIVE
        + "|\\bwhat(?:['\u2019]?s| is| are| do (?:i|we) have)\\s+(?:there\\s+)?" + ON_DRIVE
        + "|(?:\\b(?:what|which|where|how many|any)\\b|(?<=^|^and |^so |^ok |[, ]{2})(?:is|are)\\b)[^.?!]{0,60}\\b" + DOC + "\\b[^.?!]{0,40}" + ON_DRIVE
        + "|\\b" + DOC + "\\s+(?:(?!on\\b|in\\b|from\\b)\\p{L}+\\s+){0,3}(?:in|on|from)\\s+(?-i:Drive)\\b(?!\\s+(?:home|to|back|through|down|along|mode|[a-z]\\b))"
        + "|\\bmy\\s+(?:(?!(?:was|were|is|are|appears?|stars?|starred|went|got)\\b)[\\p{L}\\d-]+\\s+){1,3}(?:in|on|from)\\s+(?-i:Drive)\\b(?!\\s+(?:home|to|back|through|down|along|mode|[a-z]\\b))"
        + "|\\b(?:search|find|check|look|read|show|open|list|get|summari[sz]e|what(?:['\u2019]?s| is| are)\\s+(?:on|in))\\s+(?:[^.?!]{0,40}\\s)?(?:the|a|this|that)\\s+drive\\s+"
            + "(?:files?|documents?|docs?|folders?|sheets?|spreadsheets?|slides)\\b", CI);
    // The film Drive, a car in Drive, a folder on a USB stick. But "the car insurance on Drive" is a file.
    private static final Pattern OTHER_DRIVE = Pattern.compile("\\b(?:cars?|gears?|gearbox|park|reverse|brakes?|shift(?:er|ing)?|stuck|noises?|engine|vehicle|truck|transmission|pedal|clutch"
            + "|actors?|actress(?:es)?|films?|movies?|songs?|soundtrack|cast|scenes?|plays?|played|characters?|director|directed|gosling)\\b(?!\\s+" + DOC + "\\b)"
        + "|\\b(?:usb|disk|disc|stick|windows|partition|format|how\\s+(?:to|do|can))\\b"
        + "|^\\s*(?:please\\s+)?write\\b(?![^.?!]*\\b(?:the|my|our)\\s+(?:\\p{L}+\\s+){0,2}" + DOC + "\\s+(?:in|on|from)\\s+drive\\b)", CI);
    // The app only reads Drive: "save this answer to Drive" is no search.
    private static final Pattern SAVES_TO_DRIVE = Pattern.compile("^\\s*(?:(?:please|ok|okay|now|can you|could you)[, ]+)*(?:save|store|upload|put|copy|move|add)\\b[^.?!]*\\b(?:to|on|in|into)\\s+(?:my\\s+)?(?:google\\s+)?drive\\s*(?:please|now)?\\s*$", CI);
    private static boolean asksDrive(String text) {
        return !SAVES_TO_DRIVE.matcher(text).find() && (DRIVE_PLACE.matcher(text).find() || DRIVE_LOOK.matcher(text).find() && !OTHER_DRIVE.matcher(text).find());
    }

    // An email to write or to put right, and the things named after mail: none is a look into the inbox.
    private static final Pattern MAIL_THING = Pattern.compile(
        "\\b(?:write|writing|draft|drafting|compose|composing|create|send|sending|prepare|start)\\s+(?:(?:me|us|him|her|them|a|an|another|the|this|that|my|new"
            + "|short|long|quick|polite|formal|friendly|nice|good|better|professional)\\s+)*(?:e-?mails?|mail)\\b"
            + "(?:[^.?!]{0,60}\\b(?:in|on|with)\\s+(?:my\\s+)?gmail\\b)?"
        + "|\\b(?:this|these)\\s+(?:e-?mails?|mail)\\b"
        + "|\\b(?:gmail|inbox|e-?mails?|mail)\\s+(?:address(?:es)?|apps?|clients?|settings?|signatures?|templates?|subjects?|servers?|providers?|scams?|examples?|forwarding|marketing|etiquette|hosting|encryption|security)\\b"
        + "|\\b(?:an?|new|another|second)\\s+(?:gmail|e-?mail|mail)\\s+accounts?\\b"
        + "|\\b(?:check|review|improve)\\s+my\\s+e-?mail\\s+to\\s+(?:my|the|an?|him|her|them)\\b"
        + "|\\b(?:e-?mails?|mail)\\s+for\\s+(?:[a-z]+\\s+){0,2}(?:mistakes?|typos?|errors?|grammar|spelling|tone|wording)\\b"
        + "|\\b(?:mistakes?|typos?|errors?|grammar|spelling|tone|wording)\\s+(?:in|of)\\s+(?:my\\s+|the\\s+|this\\s+)?(?:e-?mails?|mail)\\b", CI);
    private static final Pattern MAIL_PLACE = Pattern.compile(
        "\\b(?:search|find|check|look|read|show|open|list)\\b[^.?!]{0,80}\\b(?:gmail|inbox)\\b"
        + "|\\b(?:in|on|from|to)\\s+(?:my\\s+|the\\s+)?(?:gmail|inbox)\\b"
        + "|\\b(?:unread|new|newest|latest|recent|last)\\s+(?:gmail|inbox|e-?mails?|mail)\\b"
        + "|\\b(?:in|on|from|through)\\s+my\\s+(?:[a-z]+\\s+)?(?:e-?mails?|mail)\\b"
        + "|\\b(?:search|find|look|check)\\b[^.?!]{0,80}\\b(?:in|from)\\s+(?:e-?mails?|mail)\\b"
        + "|\\b(?:search|check|read|show|open|list|find|get|look\\s+(?:in|through|at))\\s+(?:(?:me|my|the|all|of|any)\\s+){0,3}(?:e-?mails?|mails?)\\b"
        + "|\\b(?:search|check|read|show|open|list|find|get|look|any|there)\\b[^.?!]{0,60}\\b(?:e-?mails?|mail)\\s+(?:from|about|regarding)\\b"
        // "find the hotel confirmation email", "search my work email", "show me Anna's email"
        + "|\\b(?:search|check|read|show|open|find|get|look\\s+(?:for|in|through|at|up))\\s+(?:me\\s+|for\\s+)?(?:my|the|\\p{L}+['\u2019]s)\\s+"
            + "(?:(?!(?:best|right|perfect|sample|example|of|to|about|by|for|in|and)\\b)[\\p{L}\\d-]+\\s+){0,3}(?:e-?mails?|mail)\\b"
        // "search the web and my email", "find an email I sent", "check whether Anna sent an email"
        + "|\\b(?:search|find|look|check)\\b[^.?!]{0,60}\\b(?:and|or)\\s+my\\s+(?:e-?mails?|mail)\\b"
        + "|\\b(?:find|show|open|get)\\s+(?:me\\s+)?an?\\s+e-?mail\\s+(?:i|we|you|that|which|where|with)\\b"
        + "|\\b(?:check|see|look)\\s+(?:whether|if)\\b[^.?!]{0,40}\\b(?:sent|got|received|have|has|there)\\b[^.?!]{0,30}\\b(?:e-?mails?|mail)\\b", CI);
    // "is it bad to check email first thing?", "write a story about new mail": about mail, not in the inbox.
    private static final Pattern MAIL_GENERAL = Pattern.compile("^\\s*(?:is\\s+it\\s+(?:bad|good|ok|okay|safe|rude|normal|healthy|better|worth|polite|legal|necessary)\\b"
        + "|what(?:['\u2019]s|\\s+is|\\s+are)\\s+(?:some\\s+|the\\s+)?(?:best|good)\\s+(?:ways?|times?)\\b"
        + "|(?:please\\s+)?(?:can\\s+you\\s+|could\\s+you\\s+)?(?:write|create|make|tell)\\s+(?:me\\s+)?(?:an?\\s+|some\\s+)?(?:[a-z]+\\s+){0,2}"
            + "(?:story|poem|song|joke|essay|article|code|script|program|function)\\b(?!.*\\b(?:and|then)\\s+(?:search|check|find|look|read|open)\\b))", CI);
    private static boolean asksMail(String text) {
        if (MAIL_GENERAL.matcher(text).find()) return false;
        return MAIL_PLACE.matcher(MAIL_THING.matcher(text).replaceAll(" ")).find();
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
        return serviceTool(text, gmail, calendar, drive, slack, true);
    }

    /** Somebody or some channel: "#team", "@anna", "Anna", "my team", "everybody". */
    private static final String SOMEBODY = "(?:[#@]\\w|(?-i:\\p{Lu})|(?:my|the|our|this|that) (?!latest|news|newest|last)\\p{L}|every(?:one|body)\\b|them\\b|h(?:im|er)\\b)";
    /**
     * A line that begins with an order to send and says to whom: "send my list to #team", "tell Anna what we agreed".
     * "Tell me ...", "tell us what is new" and "write a summary of what is new on Slack" ask.
     */
    private static final Pattern STARTS_SENDING = Pattern.compile("(?im)^\\s*(?:(?:hey|ok|okay|please|then|and|now|also|(?:can|could|would|will) you"
        + "|i (?:want|need) you to|i['\u2019]d like you to)[,\\s]+)*(?:(?:message|tell|notify|ping)\\s+" + SOMEBODY
        + "|(?:message|send|post|write|reply)\\b[^.?!]{0,120}?\\bto\\s+" + SOMEBODY + ")");

    /**
     * slackSearch false: Slack only sends, so "Send my shopping list to #team on Slack" is no search because of its "list".
     */
    static String serviceTool(String text, boolean gmail, boolean calendar, boolean drive, boolean slack, boolean slackSearch) {
        // "How do I add an event to my calendar?" asks about the app, not for an event (a reviewer's replay).
        if (has(text, "^\\s*(?:how (?:do|can|would|should) (?:i|you|we)|how to|can you explain|what happens)\\b", CI)) return null;
        // "Check this for mistakes: ...": what follows is the text to work on, not a request. "Can you do this for me:
        // check my inbox" and "this is the invite:" are followed by the request itself.
        Matcher given = GIVEN_TEXT.matcher(text);
        if (given.find() && TEXT_WORK.matcher(given.group(1)).find()) text = given.group(1);
        // "Any new mail? Outlook please.": the service stands in another sentence than the request.
        boolean outlook = namesOutlook(text) && !has(text, "\\b(?:gmail|google|slack)\\b", CI);
        if (outlook) gmail = calendar = false;
        // Each sentence on its own: "Search Slack for my flight. Do not send anything." is a search.
        List<String> sentences = new ArrayList<>();
        for (String s : text.split("[.!?;]")) if (!s.isEmpty()) sentences.add(s);
        if (sentences.size() > 1) {
            for (String sentence : sentences) {
                String tool = serviceTool(sentence, gmail, calendar, drive, slack, slackSearch);
                if (tool != null) return tool;
            }
            return null;
        }
        // Outlook is not Gmail or Google Calendar (outlookTool names its tools); an event still goes to the phone's calendar.
        if (outlook) drive = slack = false;
        if (!asksService(text, gmail, calendar, drive, slack)) return null;
        // "Don't add this flight to my calendar", "do not send a message on Slack": no tool is named (a reviewer).
        if (has(text, "\\b(?:don['\u2019]t|dont|do not|never|without|no need to|(?<!\\bif )not)\\b", CI)) return null;
        // Looking something up comes first: "search Slack about my flight", "read the message on Slack".
        String looks = "\\b(?:search|find|check|look|read|show|open|list|what|when|any)\\b";
        if (slack && (slackSearch || !STARTS_SENDING.matcher(text).find()) && has(text, looks + "[^.?!]{0,80}\\bslack\\b", CI)) return "slack_search";
        if (calendar && has(text, looks + "[^.?!]{0,80}\\bcalendar\\b", CI)) return "calendar_events";
        if (ASKS_IF_ADDED.matcher(text).find()) return calendar ? "calendar_events" : null;
        if (has(text, "\\b(?:put|add|save|store|schedule|book)\\b[^.?!]{0,60}\\bcalendar\\b", CI)) return "add_event";
        if (slack && (has(text, "\\b(?:message|send|post|tell|write|reply|notify|ping)\\b[^.?!]{0,80}\\bslack\\b", CI)
                || has(text, "\\bslack\\b[^.?!]{0,40}\\b(?:message|about|that)\\b", CI))) return "slack_send";
        if (slack && has(text, "\\bslack\\b", CI)) return "slack_search";
        if (calendar && has(text, "\\bcalendar\\b", CI)) return "calendar_events";
        if (drive && (asksDrive(text) || has(text, "\\bgoogle\\s+(?:drive|docs?)\\b", CI) && !SAVES_TO_DRIVE.matcher(text).find())) return "drive_search";
        if (gmail && asksMail(text)) return "gmail_search";
        return null;
    }

    // "Did you add it to my calendar?", "So you put it on my calendar?": told to call add_event, the model saved the event a
    // second time. "Did you see the invite, put it on my calendar" is still an order.
    private static final Pattern ASKS_IF_ADDED = Pattern.compile("(?:^|,)\\s*(?:(?:so|and|ok|okay|but|oh|wait|sorry|hmm|yes|no|great|thanks|thank you|perfect)\\s+)*(?:(?:did|have|had) you\\s+(?:\\p{L}+\\s+){0,2}"
        + "|(?:did|has|have|was|were)\\s+(?:it|that|this|they|the \\p{L}+|my \\p{L}+)\\s+(?:\\p{L}+\\s+){0,2}|you(?:['\u2019]ve| have)?\\s+(?:already\\s+)?)"
        + "(?:add(?:ed)?|put|saved?|stored?|scheduled?|book(?:ed)?)\\b[^,.?!;]*[.?!\\s]*$", CI);

    private static final Pattern GIVEN_TEXT = Pattern.compile("^([^.!?;:\\n]{0,80}\\b(?:this|these|following|below)\\b[^.!?;:\\n]{0,60})(?::\\s|\\n)", CI);

    private static final Pattern TEXT_WORK = Pattern.compile("\\b(?:check|fix|proof-?read|correct|translate|summari[sz]e|rewrite|rephrase|reword|improve|shorten|edit|review"
        + "|explain|(?:reply|respond|answer)\\s+to|mistakes?|typos?|grammar|spelling)\\b", CI);

    // Outlook the service, not "the weather outlook for Berlin": in Outlook, my Outlook, Outlook mail, "search Outlook for ...".
    private static final Pattern OUTLOOK_PLACE = Pattern.compile("\\bmy\\s+(?:(?:work|office|company|school|personal)\\s+)?outlook\\b(?!\\s+on\\b)"
        + "|\\b(?:in|on|from|through|via|with|using|use)\\s+outlook\\b(?!\\s+(?:for|on|of)\\b)"
        + "|\\b(?:search|check|look|find)\\b[^.?!]{0,60}(?<!\\bchanges?\\s)\\b(?:in|on|through)\\s+outlook\\b"
        + "|\\boutlook\\s+(?:e-?mails?|mail|inbox|calendar|accounts?|messages?|meetings?|events?|app|settings?)\\b"
        + "|\\b(?:search|check|open|browse|read|show(?:\\s+me)?)\\s+outlook(?=\\s*(?:$|[.?!,])|\\s+(?:for|about|and|please)\\b)", CI);
    // "Any new mail? Outlook please.", "does Outlook have any new mail?", "show Outlook's inbox": Outlook on its own, in a
    // request that also has a mail or calendar word.
    private static final Pattern OUTLOOK_ALONE = Pattern.compile("(?:^|[,:;.!?\\n(-]\\s*|\\b(?:show|show me|check|open|read|search|see|use|and|or|hey|ok|okay|please|mail|emails?|inbox|calendar|messages?)\\s+)"
        + "outlook(?:['\u2019]s)?\\b(?!\\s+(?:for|on|of|is|looks?|was|remains|seems)\\b|\\s+(?!365\\b)\\d)"
        // "Does Outlook have any new mail?", "can Outlook find my flight?", but "does Outlook support IMAP email?" is about the app.
        + "|(?<!\\b(?:why|how|when|where)\\s)\\b(?:does|did|has|is|can)\\s+outlook\\s+(?:(?:have|got|show|showing|find|contain|list|see)\\s+(?:me\\s+)?)?"
            + "(?:any|new|unread|my|the|e-?mails?(?=\\s+(?:from|about)\\b|\\W*$)|mail|messages?)\\b", CI);
    private static final Pattern OUTLOOK_THING = Pattern.compile("\\b(?:e-?mails?|mails?|inbox|calendar|messages?|meetings?|appointments?|flights?|bookings?|reservations?|tickets?|itinerary|invoices?|receipts?|orders?|delivery|package|parcel|hotel|train|trip|refund|bill)\\b", CI);
    private static final Pattern NOT_OUTLOOK = Pattern.compile("\\b(?:not|don['\u2019]?t|never|without|except|instead of)\\s+(?:\\p{L}+\\s+){0,3}outlook\\b", CI);
    private static boolean namesOutlook(String text) {
        return !NOT_OUTLOOK.matcher(text).find()
            && (OUTLOOK_PLACE.matcher(text).find() || OUTLOOK_ALONE.matcher(text).find() && OUTLOOK_THING.matcher(text).find());
    }

    /**
     * The Outlook tool a request needs: it names Outlook ("check my Outlook inbox"), or it asks for mail or the calendar
     * and Google's is not {@code gmail} / {@code calendar} usable here. null: no Outlook request.
     */
    static String outlookTool(String text, boolean gmail, boolean calendar) {
        boolean named = namesOutlook(text);
        // Gmail or Google Calendar asked for by name: Outlook does not stand in for it.
        if (!named && has(text, "\\b(?:gmail|google)\\b", CI)) return null;
        // Read as if it said Gmail: "find my flight in Outlook", "my Outlook calendar" is "my calendar".
        String t = named ? text.replaceAll("(?i)\\boutlook\\s+(?=(?:calendar|inbox|e-?mails?|mail)\\b)", "")
            .replaceAll("(?i)^\\s*(?:hey\\s+)?outlook\\s*[,:]\\s*", "").replaceAll("(?i)\\boutlook\\b", "gmail") : text;
        String service = named ? null : serviceAsked(text);
        if (!named && !("Gmail".equals(service) && !gmail) && !("Calendar".equals(service) && !calendar)) return null;
        String tool = serviceTool(t, true, true, false, false);
        if (tool == null && gmailAsk(t) != null) tool = "gmail_search";
        if (tool == null || tool.equals("add_event")) return tool;
        boolean days = tool.equals("calendar_events") || has(t, "\\b(?:meetings?|appointments?)\\b", CI) && !has(t, "\\b(?:e-?mails?|mail|inbox)\\b", CI);
        return days ? "outlook_calendar" : "outlook_search";
    }

    private static String toolArgs(String tool) {
        switch (tool) {
            case "add_event": return "title, start as YYYY-MM-DD HH:MM";
            case "slack_send": return "channel, text";
            case "calendar_events": return "the days asked about";
            case "outlook_calendar": return "days: how many days ahead";
            case "outlook_search": return "query: one or two key words, left out for the newest mail";
            default: return "one or two key words";
        }
    }

    /** The one way to write a call. Shown next to a request, or the model writes it in a new way each time. */
    static final String CALL_FORM = "<tool_call>\n<function=name>\n<parameter=name>\nvalue\n</parameter>\n</function>\n</tool_call>";

    // The days a request names, in English, Finnish and German. A part of the day may be joined on ("Freitagabend",
    // "perjantai-iltana"). "sat" and "ma" are words of their own, so no short forms.
    private static final String FI_ENDS = "(?:na|ksi|n|ta|sta|hin|lle|lta|-?(?:aamu|ilta|illa)\\p{L}*)?";
    private static final String DE_ENDS = "(?:morgen|vormittag|mittag|nachmittag|abend|nacht)?";
    private static final String[] WEEKDAY_WORDS = {
        "sunday|sonntag" + DE_ENDS + "|sunnuntai" + FI_ENDS, "monday|montag" + DE_ENDS + "|maanantai" + FI_ENDS,
        "tuesday|dienstag" + DE_ENDS + "|tiistai" + FI_ENDS,
        "wednesday|mittwoch" + DE_ENDS + "|keskiviik(?:ko(?:na|a|on|-?(?:aamu|ilta|illa)\\p{L}*)?|o(?:ksi|n|sta|lle|lta))",
        "thursday|donnerstag" + DE_ENDS + "|torstai" + FI_ENDS, "friday|freitag" + DE_ENDS + "|perjantai" + FI_ENDS,
        "saturday|(?:samstag|sonnabend)" + DE_ENDS + "|lauantai" + FI_ENDS,
    };
    // "Friday last week", "Monday to Friday last week", "last week on Friday": not the next one, so these get no date.
    // Only where the two stand together: "add what we missed last week on my calendar for Friday" means the next Friday.
    private static final String ANY_WEEKDAY = "(?:" + String.join("|", WEEKDAY_WORDS) + ")";
    private static final String LAST_WEEK = "(?:last\\s+week(?:end)?(?:['\u2019]s)?|viime\\s+viiko\\p{L}+|letzte[nrs]?\\s+woche(?:nende)?)";
    private static final String LAST_WEEK_DAYS = "(?:" + ANY_WEEKDAY + "(?:(?:\\s*[,-]\\s*|\\s+(?:and|or|to|ja|tai|und|oder|bis)\\s+)(?:(?:on|am)\\s+)?" + ANY_WEEKDAY + ")*"
        + "(?:\\s+(?:morning|afternoon|evening|night|morgen|abend))?\\s+(?:(?:of|in|from)\\s+(?:the\\s+)?|(?:in\\s+)?der\\s+)?" + LAST_WEEK
        + "|" + LAST_WEEK + "\\s+(?:(?:on|am)\\s+)?" + ANY_WEEKDAY + "(?:\\s+(?:and|or|ja|tai|und|oder)\\s+" + ANY_WEEKDAY + ")*)";
    // Groups: 1 the day after tomorrow, 2 tomorrow, 3 yesterday, 4 last, 5 next, 6 to 12 Sunday to Saturday; none for LAST_WEEK_DAYS.
    private static final Pattern NAMED_DAY = Pattern.compile("(?<![\\p{L}\\p{N}_])(?:" + LAST_WEEK_DAYS + "(?![\\p{L}\\p{N}_])|(?:"
        + "(day\\s+after\\s+tomorrow|ylihuomenna|ylihuomi(?:nen|sen|sta|seksi|selle|sesta)|(?:\u00fc|ue?\u0308?)bermorgen)"
        // "am Morgen", "heute Morgen", "Montag Morgen" are the morning; "morgen fr\u00fch" is tomorrow.
        + "|(tomorrow|huomenna|huomi(?:nen|sen|sta|seksi|selle|sesta)|(?<!\\b(?:am|zum|vom|gegen|der|den|dem|diesen|jeden|jedem|guten|fr\u00fchen|n\u00e4chsten"
            + "|heute|gestern|(?:mon|diens|donners|frei|sams|sonn)tag|mittwoch|sonnabend)\\s)morgen)"
        + "|(yesterday|eilen|eili(?:nen|sen|sta|seksi|selle|sesta|selt\u00e4)|gestern)"
        + "|(?:(last|viime|letzte[nrm]?)\\s+|(next|ensi|n\u00e4chste[nrm]?)\\s+)?(?:(" + String.join(")|(", WEEKDAY_WORDS) + ")))(?![\\p{L}\\p{N}_])"
        // With its date beside it ("Friday 15 January", "Freitag, den 15.1.", "first Friday of March") a weekday may be any week's.
        + "(?![,\\s(]+(?:(?:the|den|on)\\s+)?(?:20\\d{2}-|\\d{1,2}(?:st|nd|rd|th)\\b|\\d{1,2}/\\d|\\d{1,2}\\.(?:0?[1-9]|1[0-2])\\."
            + "|\\d{1,2}\\.?\\s+(?:of\\s+)?(?:" + MONTH_PATTERN + ")\\b|(?:" + MONTH_PATTERN + ")\\.?\\s+\\d)"
            + "|\\s+(?:of|in)\\s+(?:the\\s+month|" + MONTH_PATTERN + ")\\b))", CI);
    private static final Pattern NEXT_WEEK = Pattern.compile("\\b(?:next\\s+week|ensi\\s+viiko|n\u00e4chste[rn]?\\s+woche)", CI);

    private static final Pattern PAST = Pattern.compile("(?<!\\p{L})(?:(?:what|when|where|who|how|which)\\s+was|was\\s+(?:i|it|there|the|my|on|anything)|were|did|had|oli(?:ko|vat)?|war(?:en)?|hatten?)(?!\\p{L})", CI);

    /** "Friday 2027-01-01": {@code days} calendar days from now. */
    private static String dayText(Date now, int days, TimeZone tz) {
        GregorianCalendar c = new GregorianCalendar(tz, Locale.US);
        c.setTime(now);
        c.set(Calendar.HOUR_OF_DAY, 12);   // no clock change at noon
        c.add(Calendar.DAY_OF_MONTH, days);
        SimpleDateFormat f = new SimpleDateFormat("EEEE yyyy-MM-dd", Locale.US);
        f.setCalendar(new GregorianCalendar(tz, Locale.US));
        f.setTimeZone(tz);
        return f.format(c.getTime());
    }

    /**
     * The days the user's own words name, with their dates: ", tomorrow is Friday 2027-01-01, Saturday is 2027-01-02",
     * at most four, else "". The model counted them itself and was a day off in 4 of 14 calendar requests. A weekday is
     * the next one; where it can be two days ("next Friday" on a Thursday, today's own weekday) both are given.
     */
    static String namedDays(String text, Date now, TimeZone tz) {
        GregorianCalendar c = cal(tz);
        c.setTime(now);
        int today = c.get(Calendar.DAY_OF_WEEK) - 1;
        boolean nextWeek = NEXT_WEEK.matcher(text).find();
        Map<String, String> items = new LinkedHashMap<>();
        Matcher m = NAMED_DAY.matcher(text);
        while (items.size() < 4 && m.find()) {
            if (m.group(1) != null) items.put("+2", ", the day after tomorrow is " + dayText(now, 2, tz));
            else if (m.group(2) != null) items.put("+1", ", tomorrow is " + dayText(now, 1, tz));
            else if (m.group(3) != null) items.put("-1", ", yesterday is " + dayText(now, -1, tz));
            else {
                int day = 0;
                while (day < 7 && m.group(6 + day) == null) day++;
                if (day == 7) continue;   // "Friday last week"
                int away = (day - today + 7) % 7;
                if (m.group(4) != null) {
                    items.put("last " + day, ", last " + dayText(now, away == 0 ? -7 : away - 7, tz).replace(" ", " is "));
                    continue;
                }
                // "Friday next week" on a Monday is not this week's Friday (a week ends on Sunday).
                boolean both = away == 0 || m.group(5) != null && away <= 2 || nextWeek && away <= (7 - today) % 7;
                String is = dayText(now, away, tz).replace(" ", " is ");
                // "What was on my calendar on Monday?" may mean the one before today; "I was ill, dentist on Friday" not.
                boolean past = m.group(5) == null && !nextWeek && PAST.matcher(text.substring(0, m.end()).replaceFirst("(?s)^.*[,.;:!?\\n](?=.*\\p{L})", "")).find();
                if (past) is += ", last " + dayText(now, away - 7, tz).replace(" ", " is ");
                else if (both) is += ", the " + dayText(now, away + 7, tz).replace(" ", " after is ");
                if (both || !items.containsKey("" + day)) items.put("" + day, ", " + is);
            }
        }
        return String.join("", items.values());
    }

    /** Goes after the user's words, unseen: names the one tool this request needs. {@code asked}: those words alone. */
    static String toolHint(String tool, String asked, Date now, TimeZone tz) {
        // Today's weekday and date: Slack drafts called Tuesday "tomorrow" on a Sunday (a reviewer's Mac runs, 20 Dec 2026).
        return "\n\n[App: today is " + dayText(now, 0, tz) + namedDays(asked, now, tz) + ". This needs the " + tool + " tool. Reply with only the " + tool
            + " tool call (" + toolArgs(tool) + "), filled in from this conversation. Name days by weekday and date, never \"tomorrow\" or \"today\". No words before it.]";
    }

    /**
     * Goes before the user's words, unseen, from a chat's second question on. The chat's first message says what day it
     * was then: in a chat opened again the next day "tomorrow" was saved for the wrong day.
     */
    static String nowLine(Date now, TimeZone tz) {
        SimpleDateFormat f = new SimpleDateFormat("EEEE yyyy-MM-dd HH:mm", Locale.US);
        f.setCalendar(new GregorianCalendar(tz, Locale.US));
        f.setTimeZone(tz);
        return "[App: it is now " + f.format(now) + "]\n";
    }

    static String toolHint(String tool) { return toolHint(tool, "", new Date(), TimeZone.getDefault()); }

    static final String serviceNudge = "[App] No tool was called, so nothing was searched, sent or saved, and what you wrote was not shown to the user. Do not answer from memory. Reply only with the tool call for the user's last request: gmail_search, slack_search, calendar_events or drive_search with one or two key words to find something; slack_send to send a Slack message; add_event to add a calendar event.";

    /**
     * A reply as plain words for the chat, when the model wrote HTML instead of the call (a tester, Fold8, 21 Dec 2026:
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
     * left out with the pages, or the model copies it again (a reviewer, 21 Dec 2026).
     */
    /**
     * A reply that is a web page (HTML), not any code: a Python answer in a plain chat stays in what is sent, so
     * "explain that code" still has it (a reviewer, 21 Dec 2026).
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

    // Which Slack channel. The model reads the request, the app only checks it with one loose list of names. The same
    // rules as the iPhone's SlackCore.
    private static final String SLACK_NAME = "([a-z0-9](?:[a-z0-9._-]*[a-z0-9_-])?)(?![\\p{L}\\p{N}_-])";
    /**
     * Anything that looks like a channel, in groups 2 to 4: "#team" without the full stop after it, "the general channel",
     * "my team". Group 1: the message begins with it ("that #dev is down").
     */
    private static final Pattern SLACK_CHANNEL = Pattern.compile("(?i)((?:\\b(?:that|saying|says)\\s|:)\\s*)?(?:(?<![\\p{L}\\p{N}/&])#" + SLACK_NAME
            + "|\\b(?:the|my|our|an?|to|in|on|tell|message|ping|notify)\\s+(?!(?:the|my|our|your|their|an?|this|that|slack|same|other|another|different|new|right|wrong|whole|any|every|each|which|what)\\s)"
            + SLACK_NAME + "\\s+channel\\b|\\b(?:my|our|the|to|tell|message)\\s+(team)(?![\\p{L}\\p{N}_-]))");
    private static final Pattern SLACK_QUOTED = Pattern.compile("[\"“]([^\"”]*)[\"”]|(?<![a-zA-Z0-9])['‘]([^'’]*)['’](?![a-zA-Z0-9])");
    private static final Pattern SLACK_TEXT = Pattern.compile("(?is)(?:\\b(?:that|saying|says)\\b|:(?!\\d))\\s*[\"“]?(.+?)[\"”]?\\s*[.!]?\\s*$");
    private static final String SLACK_SEND = "(?:tell|message|ping|notify|text|send|post|write|reply|say|share|let)\\b(?!\\s+me\\b)";
    private static final Pattern SLACK_ORDER = Pattern.compile("(?i)\\b" + SLACK_SEND);
    /** A second thing to send, or not to send, after the message has begun: "and tell", ". Post", "but don't send". */
    private static final Pattern SLACK_SECOND = Pattern.compile("(?i)(?:\\b(?:and|then|also|but|don['’]?t|not|never)|[.,;!?])\\s+(?:(?:please|then|also)\\s+)?" + SLACK_SEND + "|\\bsaying\\b");
    private static final Pattern SLACK_NOT = Pattern.compile("(?i)\\b(?:don['’]?t|not|never|without|no need to)\\b");

    /** One channel-like name in a request. quoted: in a text in quotes. first: the message begins with it. */
    private static final class SlackName {
        String name;
        int start, end;
        boolean quoted, first;
        boolean number() { return name.matches("#[0-9]+"); }
    }

    /** The texts in quotes, as {start, end}; a channel alone in quotes is a name, not a text. */
    private static List<int[]> slackQuotes(String prompt) {
        List<int[]> quotes = new ArrayList<>();
        Matcher q = SLACK_QUOTED.matcher(prompt);
        while (q.find()) if (!q.group().matches("(?s).#\\S*.")) quotes.add(new int[] {q.start(), q.end()});
        return quotes;
    }

    private static List<SlackName> slackNames(String prompt) {
        List<SlackName> names = new ArrayList<>();
        if (prompt == null) return names;
        List<int[]> quotes = slackQuotes(prompt);
        Matcher m = SLACK_CHANNEL.matcher(prompt);
        while (m.find()) {
            SlackName n = new SlackName();
            int group = m.group(2) != null ? 2 : m.group(3) != null ? 3 : 4;
            n.name = SlackCore.channel("#" + m.group(group));
            n.start = m.start(group);
            n.end = m.end();
            n.first = m.group(1) != null;
            for (int[] q : quotes) n.quoted |= n.start > q[0] && n.start < q[1];
            if (n.name != null) names.add(n);
        }
        return names;
    }

    private static List<String> slackDistinct(List<SlackName> names) {
        Set<String> all = new java.util.LinkedHashSet<>();
        for (SlackName n : names) all.add(n.name);
        return new ArrayList<>(all);
    }

    /** Every channel-like name in the request, the message included, each once, in order. */
    static List<String> slackChannelsNamed(String prompt) { return slackDistinct(slackNames(prompt)); }

    /** The channels to ask about: no names from a text in quotes and no plain numbers (PR #42), unless there are no others. */
    static List<String> slackChoices(String prompt) {
        List<SlackName> names = slackNames(prompt), likely = new ArrayList<>();
        for (SlackName n : names) if (!n.quoted && !n.number()) likely.add(n);
        return slackDistinct(likely.isEmpty() ? names : likely);
    }

    /**
     * The channel is written without its #: anywhere before the message begins ("let general know", "Slack general"),
     * after "channel", or after a word such as "to" ("product updates" for #product-updates).
     */
    private static boolean slackSpoken(String prompt, String channel) {
        String name = channel.replace("#", "").toLowerCase(Locale.ROOT);
        if (name.equals("slack")) return false;   // "on Slack" is the app
        name = name.replace(".", "\\.").replaceAll("[-_]", "[-_\\\\s]");
        String word = "(?<![\\p{L}\\p{N}_.#-])" + name + "(?!\\.?[\\p{L}\\p{N}_]|-(?!kanava))";
        Matcher begins = Pattern.compile("(?i)\\b(?:that|saying|says)\\b|:(?!\\d)").matcher(prompt);
        if (has(begins.find() ? prompt.substring(0, begins.start()) : prompt, word, CI)
                || has(prompt, "\\bchannel(?:\\s+(?:called|named)|:)?\\s+[\"“'‘]?" + word, CI)) return true;
        return has(prompt, "\\b(?:to|in|into|on|and|tell|message|ping|notify)\\s+(?:(?:the|my|our|an?)\\s+)?[\"“'‘]?" + name + "(?!\\.?[\\p{L}\\p{N}_-])"
                + "|(?<![\\p{L}\\p{N}_.-])" + name + "\\s+channel\\b", CI);
    }

    /**
     * The channel for the Send card. The model's stays when the user wrote it anywhere, with or without #. It gives way
     * only to the one channel-like name in the whole request, when that is not in a quote, not a number and not what the
     * message begins with. Several names and none of them the model's: null, the user is asked (slackChoices), unless only one of them can be meant
     * ("tell #team that PR #42 is merged").
     */
    static String slackTarget(String prompt, String picked) {
        List<SlackName> names = slackNames(prompt);
        List<String> named = slackDistinct(names);
        if (named.isEmpty() || picked != null && (named.contains(picked) || slackSpoken(prompt, picked))) return picked;
        List<String> choices = slackChoices(prompt);
        if (named.size() > 1 && choices.size() > 1) return null;
        for (SlackName n : names) if (!n.quoted && !n.first && !n.number()) return n.name;
        return picked;
    }

    /**
     * A Slack send the user's own words spell out, for when the model misses the call: {channel, text}, else null.
     * "Tell #team in Slack that I am late" gives #team and "I am late". Exactly one channel stands outside the message, and
     * the message names no other one but as its first word (#dev is down) or as a number (PR #42), and holds no second
     * order. In doubt null: the model or a question handles it. Only the card sends, after the user taps Send.
     */
    static String[] slackArgs(String prompt) {
        List<SlackName> names = slackNames(prompt);
        SlackName to = null;
        for (SlackName n : names) if (!n.quoted && to == null) to = n;
        if (to == null || !SLACK_ORDER.matcher(prompt.substring(0, to.end)).find()) return null;
        // The message: what follows "that", "saying" or a colon, or the one text in double quotes.
        Matcher words = SLACK_TEXT.matcher(prompt);
        int begins = words.find(to.end) ? words.start() : prompt.length(), from = begins, end = prompt.length();
        String text = from < end ? words.group(1) : null;
        boolean quoted = false;
        for (int[] q : slackQuotes(prompt)) {
            if (q[0] >= begins || "\"“".indexOf(prompt.charAt(q[0])) < 0) continue;
            if (quoted) return null;
            from = q[0];
            end = q[1];
            text = prompt.substring(from + 1, end - 1);
            quoted = true;
        }
        if (text == null || SLACK_NOT.matcher(prompt.substring(0, from) + " " + prompt.substring(end)).find()
                || SLACK_SECOND.matcher(quoted ? prompt.substring(end) : text).find()) return null;
        for (SlackName n : names) {
            boolean inside = n.start >= from && n.start < end;
            if (!n.name.equals(to.name) && !(inside && (quoted || n.first || n.number()))) return null;
        }
        text = SlackCore.sendText(text);
        return text == null ? null : new String[] {to.name, text};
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
     * words (a tester, Fold8, 21 Dec 2026: "it is still speaking code"); anything else is shown as written.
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
        if (has(trimmed, "\\b(?:without|don'?t|don\u2019t|do not|not|never|no(?! (?:rush|hurry|worries|problem|stress)\\b))\\b", CI)) return null;
        // Outlook is another place (outlookTool), and "check the email for mistakes" is about a text.
        if (namesOutlook(trimmed) && !has(trimmed, "\\bgmail\\b", CI) || MAIL_THING.matcher(trimmed).find() && !asksMail(trimmed)) return null;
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
     * Gmail, so a test on "is Gmail usable" sent "search for my flight" to the page model there (a reviewer, 21 Dec).
     */
    static String serviceAsked(String text) {
        // Outlook first: "check my Outlook inbox" is not Gmail.
        if (namesOutlook(text)) {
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
     * in words: a follow-up such as "what terminal is it?" after a flight search stays in words (a reviewer).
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

    /** The same place, when the service is connected but the free day of the bridges is over (Premium opens beside it). */
    static String dayOverHint(String service) {
        return "\n\n[App: the free day of " + service + " in this app is over, so you cannot read it now. Say in one short"
            + " sentence that it works again with Premium. Do not make up any " + service + " results. Answer in words, not a web page.]";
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
        // A number is more than a yes ("send 2" lost its digit and became "send": a reviewer's replay).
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

    /** What the chat adds under an answer that was stopped here. */
    static final String REPEAT_NOTE = "⚠️ The answer started to repeat itself, so it was stopped.";

    /**
     * Where the repetition starts (a code point index), when the end of {@code text} is the same block of 2 to 240
     * characters again and again (see copies). The text up to the returned index keeps one copy of the block.
     * -1: no repetition (Swift: nil), or the end is inside a code block that is still open: a page or a program
     * repeats a line for good reasons (the nine cells of a board, a grid of zeros), and the reply limit ends a real
     * loop there.
     */
    static int repeatStart(String text) { return repeatStart(text, false, null); }

    /**
     * {@code asked}: what the user wrote (see askedIn). One whole sentence of prose is then a loop after 6 copies, unless a
     * message may want it repeated (mayWantRepeats). null: not known, the numbers of copies stay.
     */
    static int repeatStart(String text, List<String> asked) { return repeatStart(text, false, asked); }

    /**
     * {@code atLimit}: a short reply (a room's, or in Group mode) ran into its token limit before the loop was long
     * enough. Then 8 copies of a block under 12 characters or 3 of a longer one are a loop. Never for a reply that ended
     * by itself: three equal rows or lines are an answer.
     */
    static int repeatStart(String text, boolean atLimit) { return repeatStart(text, atLimit, null); }

    private static int repeatStart(String text, boolean atLimit, List<String> asked) {
        int[] all = text.codePoints().toArray();
        int n = all.length, least = atLimit ? 3 : 4, unit = 241, unitFrom = -1;
        for (int p = 2; p <= 240; p++) {
            // The space after the last sentence is not there when the reply is over.
            int open = atLimit && p >= 12 ? 1 : 0;
            if (least * p > n + open) return -1;
            int from = repeatedFrom(all, p), length = n - from + open;
            // The same repeat in blocks of two or three copies: its single copies are counted.
            if (length < least * p || p % unit == 0 && from == unitFrom) continue;
            if (length >= p * copies(all, p, atLimit)) return codeIsOpen(text) ? -1 : copyEnd(all, from, p);
            int[] copy = !atLimit && asked != null && length >= 6 * p ? sentence(all, p) : null;
            // The first whole copy stays.
            if (copy != null && !mayWantRepeats(asked, new String(all, copy[0], copy[1])))
                return codeIsOpen(text) ? -1 : from + (copy[0] - from) % p + copy[1];
            unit = p;
            unitFrom = from;
        }
        return -1;
    }

    /** The end of {@code text} repeats, but it may be what the user asked for: the voice waits for how it goes on. */
    static boolean repeating(String text) {
        int[] all = text.codePoints().toArray();
        for (int p = 2; p <= 240 && 3 * p <= all.length; p++) {
            if (all.length - repeatedFrom(all, p) >= p * (p < 12 ? 8 : 3)) return true;
        }
        return false;
    }

    /** From where on {@code all} is one block of p characters again and again; its length when it is not. */
    private static int repeatedFrom(int[] all, int p) {
        int n = all.length, from = n - p;
        // A run of one character (a line of dashes, spaces) is not a loop of words.
        boolean mixed = false;
        for (int i = from; i < n && !mixed; i++) mixed = all[i] != all[from];
        if (!mixed) return n;
        while (from > 0 && all[from - 1] == all[from - 1 + p]) from--;
        return from;
    }

    /**
     * How many equal blocks of p characters in a row are a loop. With three, ten equal lines the user asked for, the
     * line under a table's header and the rows of a board were cut (review, 25 Dec 2026). Now a sentence stops within
     * about 500 to 1000 characters, blocks without words (zeros, empty rows of a board) later, table lines and small
     * cells last: a habit table has a box or a short word ("No", "Not done") for each of the 31 days of a month in one row.
     */
    private static int copies(int[] all, int p, boolean atLimit) {
        boolean table = true, cell = false, box = false, line = false, words = false;
        for (int i = all.length - p; i < all.length; i++) {
            table &= "|-:+= \t\r\n".indexOf(all[i]) >= 0;
            cell |= all[i] == '|';
            box |= all[i] == '[';
            line |= all[i] == '\n';
            words |= Character.isLetter(all[i]) && Character.isLetter(all[i - 1]);
        }
        if (table || cell && p < (line ? 12 : 20) || box && p < 12 && !words) return 60;
        if (atLimit) return p < 12 ? 8 : 3;
        if (p < 12) return Math.max(24, over(120, p));
        if (!words) return Math.min(24, over(1440, p));
        return Math.max(Math.min(24, over(540, p)), Math.min(12, over(960, p)));
    }

    /**
     * Where a whole copy of the sentence begins and its length, without the space after it, when the block of p characters is
     * one whole sentence of prose: words on one line, 20 characters or more, one end, and none of the marks of a table, a
     * list or code. null: anything else, or not sure.
     */
    private static int[] sentence(int[] all, int p) {
        // The last block but one: what follows it is there too.
        int from = all.length - 2 * p, sure = 0, sureEnd = -1, days = 0, dayEnd = -1;
        boolean words = false;
        for (int i = from; i < from + p; i++) {
            if ("\n\r\t\u2028\u2029|`[]{}<>=\u2610\u2611\u2612".indexOf(all[i]) >= 0) return null;
            words |= Character.isLetter(all[i]) && Character.isLetter(all[i + 1]);
            if (FULL_STOPS.indexOf(all[i]) >= 0 && FULL_STOPS.indexOf(all[i + 1]) < 0) {
                sure++;
                sureEnd = i + 1;
            }
            if (".!?".indexOf(all[i]) < 0 || !isWhitespace(all[i + 1])) continue;
            int next = wordAt(all, i + 1);
            // "25. joulukuuta", "e.g. this": the sentence goes on.
            if (next == all.length || Character.isLowerCase(all[next])) continue;
            // "25. Dezember" may go on too.
            int digits = i;
            while (digits > 0 && i - digits < 3 && Character.isDigit(all[digits - 1])) digits--;
            if (all[i] == '.' && i - digits >= 1 && i - digits <= 2 && digits > 0 && isWhitespace(all[digits - 1])) {
                days++;
                dayEnd = i + 1;
            } else {
                sure++;
                sureEnd = i + 1;
            }
        }
        int end = sure == 0 ? dayEnd : sureEnd;
        if (!words || (sure == 0 ? days : sure) != 1) return null;
        int first = wordAt(all, end), size = end + p - first;
        return size >= 20 && (Character.isLetter(all[first]) || "\u00BF\u00A1".indexOf(all[first]) >= 0) ? new int[] {first, size} : null;
    }

    /** The first character from {@code i} on that is no space. */
    private static int wordAt(int[] all, int i) {
        while (i < all.length && isWhitespace(all[i])) i++;
        return i;
    }

    private static final String FULL_STOPS = "\u3002\uFF01\uFF1F";

    /**
     * The user's messages that count for repeatStart, the newest first: the last one and the one before, which it may lean on
     * ("now the same in German"), and older ones whose answer holds a repeat. {@code bubbles}: the chat as shown, {role, text},
     * the oldest first; its newest 40 are read.
     */
    static List<String> askedIn(org.json.JSONArray bubbles) {
        List<String> asked = new ArrayList<>();
        boolean held = false;
        for (int i = bubbles.length() - 1; i >= 0 && i >= bubbles.length() - 40; i--) {
            org.json.JSONObject bubble = bubbles.optJSONObject(i);
            if (bubble == null) continue;
            String text = bubble.optString("text");
            if (!"user".equals(bubble.optString("role"))) {
                held = held || saysAgain(text, 20);
            } else {
                if (asked.size() < 2 || held) asked.add(text);
                held = false;
            }
        }
        return asked;
    }

    /**
     * A message may want {@code sentence} again and again: it has a number, a word for "repeat", the sentence itself, or a
     * repeat of its own (a text to translate). Also when that is not sure: one or two words ("more", "yes please") lean on
     * what was said before, and in other scripts than the Latin one the words are not known here.
     */
    static boolean mayWantRepeats(List<String> asked, String sentence) {
        if (asked.isEmpty() || plain(asked.get(0)).trim().split(" ").length < 3) return true;
        String line = plain(sentence);
        for (String message : asked) {
            String words = plain(message);
            if (words.contains(line) || WANTS_REPEATS.matcher(words).find() || saysAgain(message, 1)) return true;
        }
        return false;
    }

    /**
     * The same words, up to 40 and {@code least} characters or more, stand three times one after another somewhere in
     * {@code text}. The numbers of a list do not count.
     */
    private static boolean saysAgain(String text, int least) {
        List<String> words = new ArrayList<>();
        for (String word : plain(text).trim().split(" ")) if (word.codePoints().anyMatch(Character::isLetter)) words.add(word);
        for (int p = 1; p <= 40 && 3 * p <= words.size(); p++) {
            int same = 0;
            for (int i = p; i < words.size(); i++) {
                same = words.get(i).equals(words.get(i - p)) ? same + 1 : 0;
                if (same < 2 * p) continue;
                String block = String.join(" ", words.subList(i - p + 1, i + 1));
                if (block.codePointCount(0, block.length()) >= least) return true;
            }
        }
        return false;
    }

    /** The words in small letters with one space around each, without any marks. */
    private static String plain(String text) {
        StringBuilder out = new StringBuilder(" ");
        java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT).codePoints().forEach(c -> {
            if (isAlphanumeric(c)) out.appendCodePoint(c);
            else if (out.charAt(out.length() - 1) != ' ') out.append(' ');
        });
        if (out.charAt(out.length() - 1) != ' ') out.append(' ');
        return out.toString();
    }

    /**
     * Numbers from two on, "times", "repeat", "again", "go on". Left out: words that are common in another language ("to",
     * "on", "ni", "sei", "bin", "once", "mal"). The same rows as the iPhone's LoopGuard.
     */
    private static final Pattern WANTS_REPEATS = Pattern.compile("\\p{N}|(?!\\p{script=Latin})\\p{L}| (?:"
            + "two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|(?:thir|four|fif|six|seven|eigh|nine)teen|(?:twen|thir|for|fif|six|seven|eigh|nine)ty"
            + "|hundreds?|thousands?|million|dozens?|several|twice|thrice|times|repeat\\p{L}*|repetit\\p{L}*|again|once more|one more|over and over|loop"
            + "|keep (?:on )?\\p{L}+ing|continue|go on|endless\\p{L}*|forever|mantras?|affirmations?"
            // Finnish, with and without the dots
            + "|kaksi|kahta|kahde\\p{L}*|kolm\\p{L}*|nelj\\p{L}*|viisi|viide\\p{L}*|viitt[äa]|kuusi|kuude\\p{L}*|kuutta|seitsem\\p{L}*|yhdeks\\p{L}*|kymmen\\p{L}*"
            + "|sata|sataa|sadan|tuhat|tuhatta|tuhan\\p{L}*|kertaa\\p{L}*|kertoja|viel[äa] kerran|toist[aeou]\\p{L}*|uudelleen|uudestaan|taas|j[äa]lleen|jatka\\p{L}*"
            // German
            + "|zwei|drei|vier|f(?:ü|ue|u)nf|sechs|sieben|acht|neun|zehn|elf|zw(?:ö|oe|o)lf|\\p{L}+zehn|\\p{L}*(?:zwan|vier|f(?:ü|ue|u)nf|sech|sieb|acht|neun)zig|\\p{L}*drei(?:ß|ss)ig"
            + "|\\p{L}*hundert\\p{L}*|\\p{L}*tausend\\p{L}*|\\p{L}*(?:zwei|drei|vier|f(?:ü|ue|u)nf|sechs|sieben|acht|neun|zehn|elf|zw(?:ö|oe|o)lf|zig|ßig|viel|mehr)mals?|(?:paar|viele) male?"
            + "|noch ?(?:ein)?mal\\p{L}*|wieder|wiederhol\\p{L}*|erneut|weiter"
            // Swedish, Danish, Norwegian
            + "|tv[åa]|tre|fyra|fem|sju|syv|[åa]tta|[åa]tte|otte|nio|tio|tolv|tjugo|tyve|tjue|hundra|hundre\\p{L}*|tusen|g[åa]nger|gange|en g[åa]ng till|en gang til"
            + "|upprepa\\p{L}*|gjenta\\p{L}*|gentag\\p{L}*|igen|igjen|forts[äæe]tt?\\p{L}*"
            // French
            + "|deux|trois|quatre|cinq|sept|huit|neuf|dix|onze|douze|quinze|vingt\\p{L}*|trente|quarante|cinquante|cents?|mille|fois|plusieurs|r[ée]p[éèe]t\\p{L}*|encore|nouveau"
            // Spanish, Portuguese, Italian
            + "|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|doce|veinte|treinta|cincuenta|cien\\p{L}*|mil|veces|otra vez|una vez m[áa]s|rep[ei]t\\p{L}*|de nuevo|nuevamente"
            + "|dois|duas|tr[êe]s|quatro|sete|oito|nove|dez|vinte|trinta|cem|vezes|outra vez|de novo|novamente|contin[uú]\\p{L}*"
            + "|due|quattro|cinque|sette|otto|dieci|venti|trenta|cento|volte|una volta|ripet\\p{L}*|ancora|di nuovo|nuovamente"
            // Dutch, Polish, Turkish
            + "|twee|drie|vijf|zes|zeven|negen|tien|twintig|dertig|honderd|duizend|\\p{L}*keer|\\p{L}*maal|herhaa?l\\p{L}*|opnieuw|nogmaals|weer|ga door"
            + "|dwa|dwie|trzy|cztery|pi[ęe][ćc]|sze[śs][ćc]|siedem|osiem|dziewi[ęe][ćc]|dziesi[ęe][ćc]|sto|tysi[ąa]c|razy|jeszcze raz|powt[óo]rz\\p{L}*|powtarza\\p{L}*|znowu|ponownie"
            + "|i\u0307?ki|üç|dört|beş|altı|yedi|sekiz|dokuz|yirmi|yüz|kez|kere|defa|tekrar\\p{L}*|yine|yeniden|devam"
            // The sentence itself, and words for many times or without an end: the languages in the same order
            + "|sentences?|phrases?|as often as|non ?stop|(?:don t|never|without) stop\\p{L}*|in a row|copies|fill"
            + "|lause\\p{L}*|virke\\p{L}*|virkkee\\p{L}*|useasti|monesti|per[äa]kk[äa]in|putkeen|loputtom\\p{L}*|tauotta|niin (?:usein|monta) kuin"
            + "|satz(?:es)?|s(?:ä|ae|a)tze\\p{L}*|dutzend\\p{L}*|mehrere male|mehrfach\\p{L}*|hintereinander|nacheinander|so oft|endlos\\p{L}*|ununterbrochen|pausenlos|ohne (?:pause|ende)"
            + "|mening(?:en|ar\\p{L}*)|s(?:æ|ae|e)tning\\p{L}*|dussin\\p{L}*|dusin\\p{L}*|(?:i|p[åa]) rad|om (?:och|og) om|s[åa] oft[ae]|oavbrutet|ut[ae]n (?:stopp?|uppeh[åa]ll|pause?)"
            + "|douzaine\\p{L}*|en boucle|sans (?:arr[êe]t\\p{L}*|cesse|fin)|aussi souvent|autant de fois|d affil[ée]e"
            + "|fras[ei]s?|oraci[óo]n(?:es)?|docenas?|sin (?:parar|cesar|fin)|en bucle|sigue \\p{L}+ndo|d[úu]zias?|sem (?:parar|fim)|dozzin[ae]|senza (?:sosta|fine|fermarti|smettere)|di fila"
            + "|zin|zinnen|dozijn\\p{L}*|keren|achter elkaar|zo vaak|zonder (?:te )?stoppen|zdani[ae]\\p{L}*|zda[ńn]|tuzin\\p{L}*|w k[óo][łl]ko|wielokrotnie|bez (?:przerwy|ko[ńn]ca)"
            + "|c[üu]mle\\p{L}*|d[üu]zine\\p{L}*|s[üu]rekli|durmadan|defalarca"
            + ") ");

    /** How many blocks of p characters make at least {@code chars}. */
    private static int over(int chars, int p) { return (chars + p - 1) / p; }

    /** Where the first copy ends: at the end of its line or sentence when it has one, however the text came in. */
    private static int copyEnd(int[] all, int from, int p) {
        for (int e = from + p; e < Math.min(from + 2 * p, all.length); e++) {
            if (all[e] == '\n' || all[e - 1] == '\n') return e;
            int last = e;
            while (last > 0 && isWhitespace(all[last - 1])) last--;
            if (last > 0 && (last < e || isWhitespace(all[e])) && ".!?\u2026".indexOf(all[last - 1]) >= 0
                    || "\u3002\uFF01\uFF1F".indexOf(all[e - 1]) >= 0) return e;
        }
        return from + p;
    }

    /**
     * The end of {@code text} is inside a code block. A ``` counts when it starts a line, or ends one with at most the
     * language after it; one named in a sentence does not. A page is over at its </html>, also without its fence.
     */
    static boolean codeIsOpen(String text) {
        boolean open = false, ended = false;
        for (String line : text.split("[\\r\\n]+")) {
            String[] parts = line.split("```", -1);
            if (parts.length % 2 == 0 && (parts[0].codePoints().allMatch(BridgesCore::isWhitespace)
                    || parts[parts.length - 1].codePoints().allMatch(c -> Character.isLetterOrDigit(c) || "+#-_".indexOf(c) >= 0))) {
                open = !open;
                ended = false;
            } else if (open && line.toLowerCase(Locale.ROOT).contains("</html>")) {
                ended = true;
            }
        }
        return open && !ended;
    }

    /** {@code text} without the repeated copies at its end; unchanged when nothing repeats. */
    static String trimmed(String text) { return trimmed(text, false, null); }

    static String trimmed(String text, List<String> asked) { return trimmed(text, false, asked); }

    static String trimmed(String text, boolean atLimit) { return trimmed(text, atLimit, null); }

    private static String trimmed(String text, boolean atLimit, List<String> asked) {
        int start = repeatStart(text, atLimit, asked);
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
