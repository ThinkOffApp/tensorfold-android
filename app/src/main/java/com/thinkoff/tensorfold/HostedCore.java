package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URL;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The rooms on our server without anything of Android: the secrets this phone makes, the server's answers, the open
 * room's list of posts and waiting times. Pure, tested. What a person reads is in CommunityText.
 */
final class HostedCore {
    private HostedCore() {}

    static final String LIVE = "https://rooms.localfrontier.app";
    static final int MIN_NAME = 2, MAX_NAME = 30, MAX_NOTE = 1000, CODE_CHARS = 20, PAGE = 30;
    private static final String ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final Pattern PHONE_KEY = Pattern.compile("lfr_[A-Za-z0-9_-]{43}");

    // ── Two servers, never mixed ───────────────────────────────────────

    /**
     * {@code address} is on our server. {@code base}: the one build setting; without it there is no server of ours. The name of
     * the computer decides, whatever the scheme and the port: a wrong one must not lead a key there either. Only a test server
     * on this computer shares its name with others, so there the port counts too.
     */
    static boolean ours(String address, String base) {
        if (address == null || base == null || base.isEmpty()) return false;
        String at = host(address), own = host(base);
        if (at.isEmpty()) return false;
        return at.equals(host(LIVE)) || at.equals(own) && (!TEST_HOSTS.contains(own) || port(address) == port(base));
    }

    private static final Set<String> TEST_HOSTS = new HashSet<>(java.util.Arrays.asList("10.0.2.2", "127.0.0.1", "localhost"));

    /** The computer an address leads to, read by the class that opens the connection, and in one form. Empty: nobody can say. */
    private static String host(String address) {
        try {
            String h = new URL(address.trim()).getHost().toLowerCase(Locale.ROOT);
            if (h.startsWith("[")) return h;   // a number, never the name of our server
            // Android's connection takes %2E and wide letters for what they stand for.
            h = java.net.IDN.toASCII(undotted(java.net.URLDecoder.decode(h, "UTF-8")), java.net.IDN.ALLOW_UNASSIGNED);
            h = undotted(h.toLowerCase(Locale.ROOT));
            return h.matches("[a-z0-9._-]+") ? h : "";
        } catch (java.io.IOException | IllegalArgumentException e) { return ""; }
    }

    private static String undotted(String host) {
        int end = host.length();
        while (end > 0 && host.charAt(end - 1) == '.') end--;
        return host.substring(0, end);
    }

    private static int port(String address) {
        try {
            URL u = new URL(address.trim());
            return u.getPort() >= 0 ? u.getPort() : u.getDefaultPort();
        } catch (java.net.MalformedURLException e) { return -1; }
    }

    static boolean isPhoneKey(String key) { return key != null && PHONE_KEY.matcher(key).matches(); }

    /**
     * Asked before every request to the person's own Rooms: never our server's address, never one that cannot be read, and
     * never a key of ours. The other direction is in HostedApi, which takes no other key than its own.
     */
    static void homeOnly(String url, String key, String base) throws java.io.IOException {
        if (key != null && key.startsWith("lfr_")) throw new java.io.IOException("this key belongs to the community");
        if (ours(url, base)) throw new java.io.IOException("this is the address of the community");
        if (base != null && !base.isEmpty() && (url == null || host(url).isEmpty())) throw new java.io.IOException("this address cannot be read");
    }

    // ── Secrets ────────────────────────────────────────────────────────

    static String phoneKey(SecureRandom r) {
        byte[] b = new byte[32];
        r.nextBytes(b);
        return "lfr_" + Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String returnCode(SecureRandom r) {
        StringBuilder out = new StringBuilder(CODE_CHARS);
        for (int i = 0; i < CODE_CHARS; i++) out.append(ALPHABET.charAt(r.nextInt(ALPHABET.length())));
        return out.toString();
    }

    /** "abcdefgh..." as it is shown: ABCD-EFGH-JKMN-PQRS-TUVW. */
    static String shown(String code) {
        String c = cleanCode(code).toUpperCase(Locale.ROOT);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < c.length(); i++) {
            if (i > 0 && i % 4 == 0) out.append('-');
            out.append(c.charAt(i));
        }
        return out.toString();
    }

    /** What was typed, in lower case and without everything that cannot be in a code. */
    static String cleanCode(String typed) {
        StringBuilder out = new StringBuilder();
        String t = typed == null ? "" : typed.toLowerCase(Locale.ROOT);
        for (int i = 0; i < t.length(); i++) if (ALPHABET.indexOf(t.charAt(i)) >= 0) out.append(t.charAt(i));
        return out.toString();
    }

    static boolean isCode(String clean) { return clean != null && clean.length() == CODE_CHARS && cleanCode(clean).equals(clean); }

    // ── Names ──────────────────────────────────────────────────────────

    /** The name as the server keeps it: one form for every letter, one space between words. */
    static String cleanName(String name) {
        String n = java.text.Normalizer.normalize(name == null ? "" : name, java.text.Normalizer.Form.NFKC);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.getType(c) != Character.SPACE_SEPARATOR) out.append(c);
            else if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') out.append(' ');
        }
        return out.toString().trim();
    }

    static int letters(String name) {
        String n = cleanName(name);
        return n.codePointCount(0, n.length());
    }

    /** Signs no name can have. What this lets through the server may still refuse. */
    static boolean goodName(String name) {
        String n = cleanName(name);
        for (int i = 0, c; i < n.length(); i += Character.charCount(c)) {
            c = n.codePointAt(i);
            if (c == '@' || c == '<' || c == '>') return false;
            int t = Character.getType(c);
            // The joiners inside a family emoji or an Arabic word are fine; the server looks at where they stand.
            if (t == Character.CONTROL || t == Character.FORMAT && c != 0x200C && c != 0x200D || t == Character.PRIVATE_USE || t == Character.SURROGATE
                    || t == Character.LINE_SEPARATOR || t == Character.PARAGRAPH_SEPARATOR) return false;
        }
        return !n.isEmpty();
    }

    // ── Answers ────────────────────────────────────────────────────────

    /** A field's text; empty for a missing one and for JSON's null, which Android's optString turns into "null". */
    static String text(JSONObject o, String key) { return o.isNull(key) ? "" : o.optString(key, ""); }

    /** The post another one answers, as this person may see it. */
    static final class Reply {
        final String id, from, fromName, body, kind;

        Reply(JSONObject o) {
            id = text(o, "id");
            kind = text(o, "kind");
            from = text(o, "from");
            fromName = text(o, "from_name");
            body = text(o, "body");
        }

        /**
         * With the AI label. The server does not send {@code kind} yet, so {@code helper}, the room's AI, is known by its name:
         * no person can have that one. Null while the room was not asked.
         */
        String who(Member helper) { return CommunityText.name(fromName.isEmpty() ? from : fromName, kind.equals("agent") || kind.equals("qwen") || helper != null && !fromName.isEmpty() && fromName.equals(helper.name)); }

        private boolean same(Reply r) { return r != null && id.equals(r.id) && fromName.equals(r.fromName) && body.equals(r.body); }
    }

    static final class Message {
        final String id, from, fromName, kind, member, body, createdAt, clientId, badge;
        /** "iPhone", "Android" or empty: where this post was written. */
        final String phone;
        final long seq;
        /** {@code left}: the writer had left. {@code hidden}: only its writer still sees it. {@code toMe}: an answer to this person, or their handle is in it. */
        final boolean mine, deleted, left, hidden, toMe;
        final Reply reply;

        Message(JSONObject m) { this(m, null); }

        private Message(JSONObject m, Message without) {
            if (without != null) {
                id = without.id; from = without.from; fromName = without.fromName; kind = without.kind; member = without.member; body = without.body;
                createdAt = without.createdAt; clientId = without.clientId; badge = without.badge; phone = without.phone; seq = without.seq; mine = without.mine;
                deleted = without.deleted; left = without.left; hidden = without.hidden; toMe = without.toMe; reply = null;
                return;
            }
            id = text(m, "id");
            seq = m.optLong("seq", 0);
            from = text(m, "from");
            fromName = text(m, "from_name");
            kind = text(m, "kind");
            member = text(m, "member");
            body = text(m, "body");
            createdAt = text(m, "created_at");
            clientId = text(m, "client_message_id");
            badge = text(m, "badge");
            phone = CommunityText.phone(text(m, "phone"));
            mine = m.optBoolean("mine", false);
            deleted = m.optBoolean("deleted", false);
            left = m.optBoolean("left", false);
            hidden = m.optBoolean("hidden", false);
            toMe = m.optBoolean("to_me", false);
            JSONObject r = m.optJSONObject("reply_to");
            reply = r == null || text(r, "id").isEmpty() ? null : new Reply(r);
        }

        /** What this phone just sent: the server's answer has no {@code mine} and no {@code member}. */
        static Message sent(JSONObject answer, String member) throws JSONException {
            return new Message(new JSONObject(answer.toString()).put("mine", true).put("member", member));
        }

        Message withoutReply() { return reply == null ? this : new Message(null, this); }

        /** Written by a model. The app says so itself, whatever the name is. */
        boolean ai() { return kind.equals("agent") || kind.equals("qwen"); }

        boolean team() { return badge.equals("team"); }

        String who() { return CommunityText.name(fromName.isEmpty() ? from : fromName, ai()); }

        private boolean looks(Message m) {
            return body.equals(m.body) && fromName.equals(m.fromName) && badge.equals(m.badge) && phone.equals(m.phone) && kind.equals(m.kind) && left == m.left && hidden == m.hidden
                    && mine == m.mine && createdAt.equals(m.createdAt) && (reply == null ? m.reply == null : reply.same(m.reply));
        }
    }

    /** What the server says about this person in this room. */
    static final class You {
        final String member, name, handle, linksAt, silencedUntil;
        final int notices;

        You(JSONObject o) {
            JSONObject y = o == null ? new JSONObject() : o;
            member = text(y, "member");
            name = text(y, "name");
            handle = text(y, "handle");
            linksAt = text(y, "links_at");
            silencedUntil = text(y, "silenced_until");
            notices = y.optInt("notices", 0);
        }
    }

    static final class Answer {
        final String roomName, state, pinned;
        final boolean more, reset;
        final long cursor;
        final You you;
        final List<Message> messages = new ArrayList<>();

        Answer(JSONObject o) throws JSONException {
            JSONArray list = o.getJSONArray("messages");
            cursor = o.getLong("cursor");
            roomName = text(o, "room_name");
            state = text(o, "state");
            pinned = text(o, "pinned");
            more = o.optBoolean("more", false);
            reset = o.optBoolean("reset", false);
            you = new You(o.optJSONObject("you"));
            for (int i = 0; i < list.length(); i++) {
                Message m = new Message(list.getJSONObject(i));
                if (!m.id.isEmpty()) messages.add(m);
            }
        }

        boolean paused() { return state.equals("paused"); }
    }

    static final class Room {
        final String slug, name, role, state;
        final boolean isPublic;
        final You you;
        /** Null when the room has no helper, or no pinned post. */
        final Member helper;
        final Message pinned;

        Room(JSONObject o) throws JSONException {
            slug = o.getString("slug");
            String n = text(o, "name");
            name = n.isEmpty() ? slug : n;
            role = text(o, "role");
            state = text(o, "state");
            isPublic = o.optBoolean("is_public", false);
            you = new You(o.optJSONObject("you"));
            JSONObject h = o.optJSONObject("helper"), p = o.optJSONObject("pinned");
            helper = h == null || text(h, "member").isEmpty() ? null : new Member(h.put("id", text(h, "member")).put("kind", "agent").put("badge", "helper"));
            pinned = p == null || text(p, "id").isEmpty() || p.optBoolean("deleted", false) ? null : new Message(p);
        }
    }

    static final class Member {
        final String id, name, handle, kind, badge;
        final boolean you, blocked, left;

        Member(JSONObject o) {
            id = text(o, "id");
            name = text(o, "name");
            handle = text(o, "handle");
            kind = text(o, "kind");
            badge = text(o, "badge");
            you = o.optBoolean("you", false);
            blocked = o.optBoolean("blocked", false);
            left = o.optBoolean("left", false);
        }

        /** The writer of a post: everything that a person's page needs is in it. */
        Member(Message m) {
            id = m.member;
            name = m.fromName;
            handle = m.from;
            kind = m.kind;
            badge = m.badge;
            you = m.mine;
            left = m.left;
            blocked = false;
        }

        boolean ai() { return kind.equals("agent") || kind.equals("qwen"); }

        boolean team() { return badge.equals("team"); }

        String who() { return CommunityText.name(name.isEmpty() ? handle : name, ai()); }
    }

    static final class Members {
        final List<Member> members = new ArrayList<>();
        /** Empty at the end; otherwise it goes back unchanged. */
        final String next;

        Members(JSONObject o) throws JSONException {
            JSONArray in = o.getJSONArray("members");
            for (int i = 0; i < in.length(); i++) members.add(new Member(in.getJSONObject(i)));
            next = text(o, "next");
        }
    }

    /** One entry in the list of public rooms. */
    static final class PublicRoom {
        final String slug, name, about, door, state;

        /** A room this phone knows already. */
        PublicRoom(String slug, String name) {
            this.slug = slug;
            this.name = name;
            about = door = state = "";
        }

        PublicRoom(JSONObject o) throws JSONException {
            slug = o.getString("slug");
            String n = text(o, "name");
            name = n.isEmpty() ? slug : n;
            about = text(o, "about");
            door = text(o, "door");
            state = text(o, "state");
        }
    }

    static final class PublicRooms {
        final List<PublicRoom> rooms = new ArrayList<>();
        final String termsNow, rules, terms, privacy;
        final int maxChars;

        PublicRooms(JSONObject o) throws JSONException {
            JSONArray in = o.getJSONArray("rooms");
            for (int i = 0; i < in.length(); i++) rooms.add(new PublicRoom(in.getJSONObject(i)));
            termsNow = text(o, "terms_now");
            maxChars = o.optInt("max_chars", 2000);
            JSONObject l = o.optJSONObject("links");
            rules = l == null ? "" : text(l, "rules");
            terms = l == null ? "" : text(l, "terms");
            privacy = l == null ? "" : text(l, "privacy");
        }
    }

    /** The answer to a join. */
    static final class Joined {
        final String room, member, name, handle, linksAt;

        Joined(JSONObject o) throws JSONException {
            room = o.getString("room");
            member = text(o, "member");
            name = text(o, "name");
            handle = text(o, "handle");
            linksAt = text(o, "links_at");
        }
    }

    static final class Account {
        final String name, handle, terms, termsNow, silencedUntil;
        final boolean suspended;
        final int notices;
        /** Member id and name of everyone this person has blocked. */
        final Map<String, String> blocked = new LinkedHashMap<>();

        Account(JSONObject o) throws JSONException {
            name = text(o, "name");
            handle = text(o, "handle");
            terms = text(o, "terms");
            termsNow = text(o, "terms_now");
            silencedUntil = text(o, "silenced_until");
            suspended = o.optBoolean("suspended", false);
            notices = o.optInt("notices", 0);
            JSONArray b = o.optJSONArray("blocked");
            for (int i = 0; b != null && i < b.length(); i++) blocked.put(text(b.getJSONObject(i), "id"), text(b.getJSONObject(i), "name"));
        }
    }

    /** Something the team, or its filter, told this person. */
    static final class Notice {
        final String id, kind, at, reason, post, until, receipt, decision;
        final boolean read, automatic, canAnswer;
        final int rule;
        /** {from, words, time}; from is "you" or the team. */
        final List<String[]> answers = new ArrayList<>();

        Notice(JSONObject o) throws JSONException {
            id = text(o, "id");
            kind = text(o, "kind");
            at = text(o, "at");
            reason = text(o, "reason");
            JSONObject p = o.optJSONObject("post");
            post = p == null ? "" : text(p, "body");
            until = text(o, "until");
            receipt = text(o, "receipt");
            decision = text(o, "decision");
            read = o.optBoolean("read", false);
            automatic = o.optBoolean("automatic", false);
            canAnswer = o.optBoolean("can_answer", false);
            rule = o.optInt("rule", 0);
            JSONArray a = o.optJSONArray("answers");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject x = a.getJSONObject(i);
                answers.add(new String[]{text(x, "from"), text(x, "body"), text(x, "at")});
            }
        }
    }

    static final class Notices {
        final String now, silencedUntil;
        final int unread;
        final boolean more, suspended;
        final List<Notice> notices = new ArrayList<>();

        Notices(JSONObject o) throws JSONException {
            JSONArray in = o.getJSONArray("notices");
            for (int i = 0; i < in.length(); i++) notices.add(new Notice(in.getJSONObject(i)));
            now = text(o, "now");
            silencedUntil = text(o, "silenced_until");
            unread = o.optInt("unread", 0);
            more = o.optBoolean("more", false);
            suspended = o.optBoolean("suspended", false);
        }
    }

    // ── The open room ──────────────────────────────────────────────────

    /** One line on the screen. {@code view} is the screen's own, kept here so a deletion takes away exactly this one. */
    static final class Item {
        Message message;
        Object view;

        Item(Message message) { this.message = message; }
    }

    static final class Op {
        static final int ADD = 0, CHANGE = 1, REMOVE = 2;
        final int kind;
        final Item item;
        /** ADD: the line it goes in front of; null: at the end. */
        final Item next;
        /** ADD: new since the room was opened, and by somebody else. */
        final boolean fresh;

        Op(int kind, Item item, Item next, boolean fresh) {
            this.kind = kind;
            this.item = item;
            this.next = next;
            this.fresh = fresh;
        }
    }

    /**
     * The open room's posts in the server's order ({@code seq}). It turns each answer into the changes the screen makes
     * one after another. Used on the main thread only.
     */
    static final class Reader {
        private final List<Item> items = new ArrayList<>();
        /** Deleted by this person on this phone: these never come back. */
        private final Set<String> gone = new HashSet<>();
        /** Taken away by the server. A post that was only hidden can come back. */
        private final Set<String> removed = new HashSet<>();
        /** People blocked on this phone, by member and by handle: an answer that was on its way may still have them. */
        private final Set<String> blocked = new HashSet<>();
        private boolean loaded, all;
        private long cursor = -1, oldestSeq = Long.MAX_VALUE;
        private String oldestAt = "";

        /** What to ask next; below zero: the newest posts. Only the first and the waiting call move it. */
        long cursor() { return cursor; }

        boolean loaded() { return loaded; }

        List<Item> items() { return Collections.unmodifiableList(items); }

        /** There may be posts from before the oldest one here. */
        boolean older() { return loaded && !all && !oldestAt.isEmpty(); }

        /** What to ask for older posts with. */
        String before() { return oldestAt; }

        /** The highest number on the screen; 0 for an empty room. */
        long newest() { return items.isEmpty() ? 0 : items.get(items.size() - 1).message.seq; }

        /** The answer to the first or to the waiting call. */
        List<Op> apply(Answer a) {
            List<Op> ops = new ArrayList<>();
            boolean first = !loaded || a.reset;
            if (a.reset) {
                for (Item i : new ArrayList<>(items)) remove(i, ops);
                gone.clear();
                removed.clear();
                oldestSeq = Long.MAX_VALUE;
                oldestAt = "";
            }
            loaded = true;
            cursor = a.cursor;
            if (first) all = a.messages.size() < PAGE && !a.more;
            for (Message m : a.messages) {
                if (m.deleted) {
                    removed.add(m.id);
                    Item known = byId(m.id);
                    if (known != null) remove(known, ops);
                    unquote(m.id, null, ops);
                    continue;
                }
                removed.remove(m.id);
                // From before the oldest one here: it comes with its neighbours, when somebody scrolls up to it. Shown
                // now it would hide that posts between the two are missing.
                if (!first && !all && m.seq < oldestSeq) continue;
                if (first) reach(m);
                show(m, !first && !m.mine, ops);
            }
            return ops;
        }

        /** The answer to {@link #before()}. Its cursor is not used: changes would get lost. */
        List<Op> older(Answer a) {
            List<Op> ops = new ArrayList<>();
            all = a.messages.size() < PAGE && !a.more;
            for (Message m : a.messages) {
                reach(m);
                // It was read before the server took this one away.
                if (!m.deleted && !removed.contains(m.id)) show(m, false, ops);
            }
            return ops;
        }

        private void reach(Message m) {
            if (m.seq >= oldestSeq) return;
            oldestSeq = m.seq;
            oldestAt = m.createdAt;
        }

        private void show(Message m, boolean fresh, List<Op> ops) {
            if (gone.contains(m.id) || blocked.contains(m.member)) return;
            if (m.reply != null && (gone.contains(m.reply.id) || blocked.contains(m.reply.from))) m = m.withoutReply();
            Item known = byId(m.id);
            if (known != null) {
                boolean same = known.message.looks(m);
                known.message = m;
                if (!same) ops.add(new Op(Op.CHANGE, known, null, false));
                return;
            }
            int at = items.size();
            while (at > 0 && items.get(at - 1).message.seq > m.seq) at--;
            Item item = new Item(m), next = at < items.size() ? items.get(at) : null;
            items.add(at, item);
            ops.add(new Op(Op.ADD, item, next, fresh));
        }

        /** The server has this phone's own post. The waiting call may have brought it, or its deletion, before this. */
        List<Op> sent(Message m) {
            List<Op> ops = new ArrayList<>();
            if (byId(m.id) == null && !removed.contains(m.id)) show(m, false, ops);
            return ops;
        }

        /** Deleted from this phone: it goes at once, not only with the server's next answer. */
        List<Op> deleted(String id) {
            List<Op> ops = new ArrayList<>();
            gone.add(id);
            Item i = byId(id);
            if (i != null) remove(i, ops);
            unquote(id, null, ops);
            return ops;
        }

        /** Someone was blocked: the server leaves them out from now on; what is on the screen goes, also where it is quoted. */
        List<Op> hide(String member, String handle) {
            List<Op> ops = new ArrayList<>();
            if (member == null || member.isEmpty()) return ops;
            blocked.add(member);
            if (handle != null && !handle.isEmpty()) blocked.add(handle);
            for (Item i : new ArrayList<>(items)) if (member.equals(i.message.member)) remove(i, ops);
            if (handle != null && !handle.isEmpty()) unquote(null, handle, ops);
            return ops;
        }

        /** After many hours open: the oldest lines go, and come back when somebody scrolls up. */
        List<Op> trim(int most) {
            List<Op> ops = new ArrayList<>();
            if (items.size() <= most) return ops;
            while (items.size() > most) remove(items.get(0), ops);
            oldestSeq = items.get(0).message.seq;
            oldestAt = items.get(0).message.createdAt;
            all = false;
            return ops;
        }

        private void unquote(String id, String handle, List<Op> ops) {
            for (Item i : items) {
                Reply r = i.message.reply;
                if (r == null || !Objects.equals(r.id, id) && (handle == null || !handle.equals(r.from))) continue;
                i.message = i.message.withoutReply();
                ops.add(new Op(Op.CHANGE, i, null, false));
            }
        }

        private void remove(Item i, List<Op> ops) {
            items.remove(i);
            ops.add(new Op(Op.REMOVE, i, null, false));
        }

        Item byId(String id) {
            for (int i = items.size() - 1; i >= 0; i--) if (items.get(i).message.id.equals(id)) return items.get(i);
            return null;
        }
    }

    // ── Words on their way ─────────────────────────────────────────────

    /**
     * What is in the message box. The same words, sent again after no answer, keep their mark, so the server stores them
     * once. Changed words get a new one, or the old words would come back.
     */
    static final class Draft {
        String words = "";
        Message reply;
        private String sentWords, sentReply, once;

        /** The mark for these words. */
        String once() {
            String to = reply == null ? "" : reply.id;
            if (once == null || !words.equals(sentWords) || !to.equals(sentReply)) {
                once = java.util.UUID.randomUUID().toString();
                sentWords = words;
                sentReply = to;
            }
            return once;
        }

        /** This post is what was in the box when it was sent last. */
        boolean is(Message m) { return once != null && m.mine && once.equals(m.clientId); }

        /** It is in the room. What was typed since stays. True when the box is empty now. */
        boolean arrived() {
            boolean same = words.equals(sentWords);
            once = null;
            if (same) words = "";
            reply = null;
            return same;
        }
    }

    // ── Notifications ──────────────────────────────────────────────────

    /**
     * What a look in the background found: the newest post that is for this person and how many there are, with the marks
     * for the next look. Only the server says what is for them ({@code to_me}).
     */
    static final class Look {
        long cursor, told;
        Message newest;
        int count;
        /** The post of the last notification is not there any more. */
        boolean takenBack;

        /** {@code seen}: the last number that was on the screen. {@code shown}: the post in the last notification. */
        Look(long cursor, long told, long seen, String shown, List<Answer> answers) {
            this.cursor = cursor;
            this.told = told;
            long from = Math.max(told, seen);
            Map<String, Message> mine = new LinkedHashMap<>();
            for (Answer a : answers) {
                this.cursor = a.cursor;
                for (Message m : a.messages) {
                    this.told = Math.max(this.told, m.seq);
                    mine.remove(m.id);
                    if (m.deleted) takenBack |= m.id.equals(shown);
                    else if (!m.mine && m.toMe && m.seq > from) mine.put(m.id, m);
                }
            }
            count = mine.size();
            for (Message m : mine.values()) if (newest == null || m.seq > newest.seq) newest = m;
        }
    }

    // ── Waiting and times ──────────────────────────────────────────────

    /** How long to wait after {@code failures} failed tries in a row, or as long as the server asks. */
    static long pauseMs(int failures, int retryAfterSeconds) {
        long own = failures <= 1 ? 4 : failures == 2 ? 8 : failures == 3 ? 16 : 30;
        return Math.max(own, Math.min(600, Math.max(0, retryAfterSeconds))) * 1000;
    }

    /** Beside a name: "10:05" today, else "26 Dec, 10:05". */
    static String when(String time, Instant now, ZoneId zone) {
        try {
            java.time.ZonedDateTime t = Instant.parse(time).atZone(zone);
            boolean today = t.toLocalDate().equals(now.atZone(zone).toLocalDate());
            return DateTimeFormatter.ofPattern(today ? "HH:mm" : "d MMM, HH:mm", Locale.ENGLISH).format(t);
        } catch (java.time.DateTimeException | NullPointerException e) {
            return "";
        }
    }

    /** "12 January at 09:00"; empty when it is not a time. */
    static String until(String time, ZoneId zone) {
        try {
            return DateTimeFormatter.ofPattern("d MMMM 'at' HH:mm", Locale.ENGLISH).format(Instant.parse(time).atZone(zone));
        } catch (java.time.DateTimeException | NullPointerException e) {
            return "";
        }
    }

    static long millis(String time) {
        try {
            return Instant.parse(time).toEpochMilli();
        } catch (java.time.DateTimeException | NullPointerException e) {
            return 0;
        }
    }

    static boolean unread(long lastSeq, long seen) { return lastSeq > seen; }
}
