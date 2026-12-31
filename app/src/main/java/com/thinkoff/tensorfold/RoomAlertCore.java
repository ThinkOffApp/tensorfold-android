package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Which messages in the rooms are for this person, and what the phone says about them (RoomAlertJob looks). Pure Java,
 * the same rules and tests as RoomForMe on the iPhone.
 */
final class RoomAlertCore {
    private RoomAlertCore() {}

    /** In one look: rooms, pages of one room, messages in a page, requests, and the time for all of it. */
    static final int ROOMS = 20, PAGES = 3, PAGE = 100, REQUESTS = 40;
    static final long TIME_MS = 60_000;
    /** The server also refuses a good key while it is still starting, so one time says nothing yet. */
    static final int REFUSED = 3;
    static final int TEXT = 160;

    enum For { NO, MENTIONED, ANSWERED }

    /** Never what this person or this phone's model wrote, and never an answer to the model: only {@code owner} counts. */
    static For forMe(RoomTalkCore.Message m, String owner, String phone) {
        String me = owner == null ? "" : RoomTalkCore.stripAt(owner);
        if (me.isEmpty() || RoomTalkCore.is(m, owner) || RoomTalkCore.is(m, phone)) return For.NO;
        if (m.reply != null && RoomTalkCore.stripAt(m.reply.from).equalsIgnoreCase(me)) return For.ANSWERED;
        return mentions(m.body, me) ? For.MENTIONED : For.NO;
    }

    /** "@anna" as a name of its own: "@anna." at the end of a sentence is one, "@annabel", "@anna-b", "tea@anna.example", "@anna@tea.example", "@anna/tea" and a web link with it are not. */
    static boolean mentions(String body, String handle) {
        String name = "@" + RoomTalkCore.stripAt(handle);
        if (name.length() == 1) return false;
        for (int at = body.indexOf('@'); at >= 0; at = body.indexOf('@', at + 1)) {
            if (!body.regionMatches(true, at, name, 0, name.length())) continue;
            int end = at + name.length();
            int before = at == 0 ? ' ' : body.codePointBefore(at), after = codeAt(body, end);
            if (Character.isLetterOrDigit(before) || before == '_' || before == '.' || before == '-') continue;
            if (Character.isLetterOrDigit(after) || after == '_') continue;
            if ((after == '.' || after == '-' || after == '@' || after == '/') && Character.isLetterOrDigit(codeAt(body, end + 1))) continue;
            if (inLink(body, at)) continue;
            return true;
        }
        return false;
    }

    /** "https://tea.example/@anna", also without the "https://"; "@margit/@anna" is none. */
    private static boolean inLink(String body, int at) {
        int from = at;
        while (from > 0 && !Character.isWhitespace(body.charAt(from - 1))) from--;
        String before = body.substring(from, at);
        return before.contains("://") || before.endsWith("/") && before.indexOf('.') > 0;
    }

    private static int codeAt(String s, int i) { return i < s.length() ? s.codePointAt(i) : ' '; }

    /** The later of two times of the server; an empty one is before all others. */
    static String later(String a, String b) { return a.isEmpty() || !b.isEmpty() && RoomTalkCore.before(a, b) ? b : a; }

    /** Up to where the person was told about a room, and how many messages for them they have not looked at yet. */
    static final class Mark {
        final String told;
        final int count;

        Mark(String told, int count) {
            this.told = told;
            this.count = count;
        }

        /** For a room that was there when the switch was moved: nothing is said, only its newest message is remembered. */
        static Mark first(List<RoomTalkCore.Message> newest) { return new Mark(RoomTalkCore.seenTime(newest), 0); }

        /** Ask for the messages after this. What was on the screen is not told again. */
        String from(String seen) { return later(told, seen); }

        /** After a look that found {@code all} messages, {@code mine} of them for this person. */
        Mark next(String seen, List<RoomTalkCore.Message> all, int mine) {
            if (all.isEmpty()) return this;
            boolean looked = !seen.isEmpty() && RoomTalkCore.before(told, seen);
            return new Mark(later(from(seen), RoomTalkCore.seenTime(all)), (looked ? 0 : count) + mine);
        }
    }

    /** What to say about a room. */
    static final class Note {
        final String title, text;

        /** {@code newest}: the last message for this person; {@code count}: how many wait for them in this room. */
        Note(String room, RoomTalkCore.Message newest, For kind, int count) {
            String who = RoomTalkCore.who(newest), what = RoomTalkCore.what(newest, TEXT);
            if (who.isEmpty()) who = "Somebody";
            title = count > 1 ? count + " for you in " + room : who + (kind == For.ANSWERED ? " answered you" : " mentioned you");
            text = (count > 1 ? who : room) + (what.isEmpty() ? "" : ": " + what);
        }
    }

    /**
     * The rooms of this look: at most ROOMS, the ones after {@code last}, the last room of the look before. In the order
     * of their names, because the server's own order may change between two looks.
     */
    static List<String> turn(List<String> rooms, String last) {
        TreeSet<String> all = new TreeSet<>(rooms);
        List<String> out = new ArrayList<>(all.tailSet(last, false));
        out.addAll(all.headSet(last, true));
        return out.size() <= ROOMS ? out : new ArrayList<>(out.subList(0, ROOMS));
    }

    /** Adds what {@code page} has after {@code from} and {@code all} has not. False when it brought nothing: there is no use in asking on. */
    static boolean add(List<RoomTalkCore.Message> all, List<RoomTalkCore.Message> page, String from) {
        java.util.Set<String> known = new java.util.HashSet<>();
        for (RoomTalkCore.Message m : all) known.add(m.id);
        boolean any = false;
        for (RoomTalkCore.Message m : page) {
            if (m.createdAt.isEmpty() || !RoomTalkCore.before(from, m.createdAt) || !known.add(m.id)) continue;
            all.add(m);
            any = true;
        }
        return any;
    }

    /** The oldest of these messages' times: the next page is before it. */
    static String oldest(List<RoomTalkCore.Message> list) {
        String t = "";
        for (RoomTalkCore.Message m : list) if (!m.createdAt.isEmpty() && (t.isEmpty() || RoomTalkCore.before(m.createdAt, t))) t = m.createdAt;
        return t;
    }

    /**
     * Up to where the person has read a room: what was on this phone's screen, or before a message of their own, which they
     * may have written on another device.
     */
    static String read(String seen, List<RoomTalkCore.Message> all, String owner) {
        String read = seen;
        for (RoomTalkCore.Message m : all) if (RoomTalkCore.is(m, owner)) read = later(read, m.createdAt);
        return read;
    }

    /** Those for this person that they have not read, oldest first. */
    static List<RoomTalkCore.Message> mine(List<RoomTalkCore.Message> all, String read, String owner, String phone) {
        List<RoomTalkCore.Message> out = new ArrayList<>();
        for (RoomTalkCore.Message m : all) if (RoomTalkCore.before(read, m.createdAt) && forMe(m, owner, phone) != For.NO) out.add(m);
        Collections.sort(out, (a, b) -> RoomTalkCore.before(a.createdAt, b.createdAt) ? -1 : RoomTalkCore.before(b.createdAt, a.createdAt) ? 1 : 0);
        return out;
    }

    // ---- The words on the Rooms page ----

    /** {@code rooms}: how many the person is in. */
    static String limits(int rooms) {
        int looks = (rooms + ROOMS - 1) / ROOMS;
        return (looks < 2 ? "The app looks at your rooms about every 15 minutes. While you use the phone you usually hear within half an hour."
                : "The app looks about every 15 minutes, at " + ROOMS + " rooms each time. You are in " + rooms
                + ", so while you use the phone each room has its turn about every " + looks * 15 + " minutes.") + LIMITS;
    }

    private static final String LIMITS = " When the phone lies still, its battery is low, or you have not opened LocalFrontier for "
            + "a day or more, it can take hours. The phone must reach your computer: same Wi-Fi or Tailscale.";
    static final String PLAIN = "Your computer's address starts with http://, so this phone's key is sent unencrypted. The app looks "
            + "by itself only on networks with the same router settings as where this page worked. A strange Wi-Fi can have the "
            + "same settings; an address with https:// or in Tailscale is safer.";
    static final String COUNTS = "An answer counts when Reply was used on your message.";
    static final String NO_NAME = "Write one message in a room first, so this phone knows who you are.";
    static final String OFF = "Notifications are off for LocalFrontier. Allow them in Android's settings.";
    static final String KEY_TITLE = "Rooms cannot look for answers";
    static final String KEY = "Your computer does not take this phone's key. If it was just started, wait a little. "
            + "If this stays, open Add a phone there and scan a new code.";
    static final String MOVED = "Notifications for answers and mentions are off now, because your rooms have a new address.",
            // In the moment it happens; Android cuts a toast after two lines.
            MOVED_TOAST = "Rooms has a new address: switch its notifications on again.";

    static String about(String owner) {
        String me = owner == null ? "" : RoomTalkCore.stripAt(owner);
        return "Tells you when somebody answers you or writes " + (me.isEmpty() ? "your name with an @" : "@" + me)
                + " in a room while the app is closed. While it is open, look in Rooms for what is new.";
    }

    /** {@code when}: the time of the last look, empty before the first; {@code problem}: why it brought nothing, or empty. */
    static String last(String when, String problem) {
        if (when.isEmpty()) return "";
        return problem.isEmpty() ? "Last looked at " + when + "."
                : problem + " at " + when + ". It tries again by itself.";
    }

    /** The key goes unencrypted to this server: http, and not inside Tailscale, which encrypts everything. */
    static boolean unencrypted(String server) {
        if (!http(server)) return false;
        String host = server.substring(7).split("[:/]")[0].toLowerCase(java.util.Locale.ROOT);
        return !host.endsWith(".ts.net") && !host.matches("100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\.\\d+\\.\\d+");
    }

    /** Nothing proves which computer answers: RoomNetwork says where the key may go by itself. */
    static boolean http(String server) { return !server.regionMatches(true, 0, "https://", 0, 8); }

    static final String AWAY = "The phone was on another network";
    static final String UNREACHED = "Could not reach your computer", REFUSES = "Your computer did not take this phone's key";
}
