package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure JVM logic for LocalFrontier "Room talk" (GroupMind voice rooms), aligned 1:1 with iPhone e7e3a5e:
 * - GroupMind GET {messages:[{id, from, from_name, body, created_at, isHuman}]} (newest-first)
 * - POST 201 vs 200 {filtered:true}
 * - No double speech for listed peer phones ("Phones in this room", default "duo" on Android)
 * - Turn-taking: names win, first human line answered only by listenEnabled phone, then alternate, max 3 phone replies
 * - 6s person dedup via 1 - Levenshtein / maxLen over first 400 lowercase alphanumeric chars
 * - Mic mute words/2.6 + 1s
 * - Voice selection per author via FNV-1a 32-bit hash of lowercased handle
 */
final class RoomTalkCore {
    private RoomTalkCore() {}

    static final String DEFAULT_ROOM = "phones";
    static final String DEFAULT_NAME = "Fold8";
    static final String DEFAULT_OTHER_PHONES = "duo";
    /** U+1F5E3 speaking head without variation selector. */
    static final String PERSON_PREFIX = "\uD83D\uDDE3 person:";
    static final int POLL_INTERVAL_MS = 2000;
    static final int MAX_PHONE_STREAK = 3;
    static final long PERSON_DEDUP_WINDOW_MS = 6000L;
    static final int SIMILARITY_MAX_CHARS = 400;
    static final double SIMILARITY_THRESHOLD = 0.85;

    /** The phone's own time: "23:34" today, with the day before that. Empty when the server's time cannot be read. */
    static String when(String iso, java.time.ZonedDateTime now, boolean hours24) {
        try {
            java.time.ZonedDateTime t = java.time.OffsetDateTime.parse(iso).atZoneSameInstant(now.getZone());
            String time = hours24 ? "HH:mm" : "h:mm a";
            boolean today = t.toLocalDate().equals(now.toLocalDate());
            return t.format(java.time.format.DateTimeFormatter.ofPattern(today ? time : "d MMM " + time, java.util.Locale.ENGLISH));
        } catch (RuntimeException e) {
            return "";
        }
    }

    static final class Message {
        final String id;
        final String sender;
        final String fromName;
        final String body;
        final String createdAt;
        final boolean isHuman;
        /** What came with it, for the room on the screen; empty when nothing did. */
        String imageUrl = "", audioUrl = "", fileUrl = "", fileName = "";
        /** The sender's own mark on it, so a phone knows a message it has just sent. */
        String clientId = "";
        /** Emoji and who used it, and the message this one answers (null: none). */
        java.util.Map<String, List<String>> reactions = Collections.emptyMap();
        Reply reply;

        Message(String id, String sender, String fromName, String body, String createdAt, boolean isHuman) {
            this.id = id == null ? "" : id;
            this.sender = sender == null ? "" : sender.trim();
            this.fromName = fromName == null ? "" : fromName.trim();
            this.body = body == null ? "" : body.trim();
            this.createdAt = createdAt == null ? "" : createdAt;
            this.isHuman = isHuman;
        }
    }

    /** The message that another one answers, as the server keeps it. */
    static final class Reply {
        static final int MAX = 200;
        final String id, from, body;

        Reply(String id, String from, String body) {
            this.id = id;
            this.from = from;
            this.body = body;
        }

        /** A quote of this message; one without words is named by what came with it. */
        static Reply to(Message m) {
            String b = !m.body.isEmpty() ? m.body : !m.imageUrl.isEmpty() ? "Picture" : !m.audioUrl.isEmpty() ? "Sound"
                    : m.fileName.isEmpty() ? "File" : m.fileName;
            return new Reply(m.id, m.sender, cut(b, MAX));
        }

        static Reply parse(JSONObject o) {
            return o == null || text(o, "id").isEmpty() ? null : new Reply(text(o, "id"), text(o, "from"), text(o, "body"));
        }

        /** On one line and without the marks for bold and links, for the quote and the line above the message box. */
        String line() { return RoomText.parse(body).text.trim().replaceAll("\\s+", " "); }
    }

    private static String cut(String s, int most) {
        return s.length() <= most ? s : s.substring(0, Character.isHighSurrogate(s.charAt(most - 1)) ? most - 1 : most) + "\u2026";
    }

    /** Without the words the server writes for an attachment that came alone ("Image attachment"). */
    static String words(Message m) {
        boolean with = !m.imageUrl.isEmpty() || !m.fileUrl.isEmpty() || !m.audioUrl.isEmpty();
        String bare = m.body.replaceFirst("^[^\\p{L}\\p{N}]+", "");
        return with && (bare.matches("(?:Image|Audio|File) attachment") || !m.fileName.isEmpty() && bare.equals(m.fileName)) ? "" : m.body;
    }

    /** The server's time {@code a} is before {@code b}. One that cannot be read is compared as it is written. */
    static boolean before(String a, String b) {
        try {
            return java.time.OffsetDateTime.parse(a).toInstant().isBefore(java.time.OffsetDateTime.parse(b).toInstant());
        } catch (RuntimeException e) {
            return a.compareTo(b) < 0;
        }
    }

    /**
     * The way back to the older messages of the open room: what to ask for next and which messages of the answer to
     * show. They are only shown: what the phone answers or reads aloud comes from the newest messages, never from here.
     */
    static final class Earlier {
        static final int PAGE = 30;
        /** With more than this in one list the screen gets slow on an older phone. */
        static final int MOST = 400;
        private String oldest = "", newest = "";
        private int count;
        private boolean loading, failed, begins, over;

        /** The room's newest messages are on the screen. */
        void opened(List<Message> newest) {
            step(newest);
            count = newest.size();
            begins = newest.size() < PAGE;
            this.newest = seenTime(newest);
        }

        /**
         * More came since the last look than one page holds: between that look and this page are messages the screen
         * does not have, so its list starts again from this page and they come as earlier ones.
         */
        boolean skipped(List<Message> page) {
            String was = newest, from = "";
            for (Message m : page) if (!m.createdAt.isEmpty() && (from.isEmpty() || before(m.createdAt, from))) from = m.createdAt;
            if (from.isEmpty()) return false;
            if (was.isEmpty() || before(was, seenTime(page))) newest = seenTime(page);
            return !over && !was.isEmpty() && page.size() >= PAGE && before(was, from);
        }

        /** The time to ask before, or null when there is nothing to ask now. After a failure only a tap asks again. */
        String ask(boolean tapped) {
            if (oldest.isEmpty() || loading || begins || over || count >= MOST || failed && !tapped) return null;
            loading = true;
            failed = false;
            return oldest;
        }

        void failed() {
            loading = false;
            failed = true;
        }

        /** The messages of the answer that are older than the screen and not on it, oldest first. */
        List<Message> took(List<Message> page, java.util.function.Predicate<Message> known) {
            loading = false;
            List<Message> old = new ArrayList<>();
            boolean any = false;
            for (Message m : page) {
                if (!isOlder(m)) continue;
                any = true;
                if (!m.id.isEmpty() && !known.test(m)) old.add(m);
            }
            // A server that does not know "before" sends its newest ones again: then there is no way back.
            if (!page.isEmpty() && !any) over = true;
            else if (page.size() < PAGE) begins = true;
            step(page);
            count += old.size();
            return old;
        }

        /**
         * It belongs to a page that was not asked for yet. When a message is deleted, the server's newest ones reach one
         * further back: that one is not new.
         */
        boolean later(Message m) { return !begins && isOlder(m); }

        private boolean isOlder(Message m) { return !oldest.isEmpty() && !m.createdAt.isEmpty() && before(m.createdAt, oldest); }

        private void step(List<Message> list) {
            for (Message m : list) if (!m.createdAt.isEmpty() && (oldest.isEmpty() || before(m.createdAt, oldest))) oldest = m.createdAt;
        }

        /** There may be older messages than the ones on the screen. */
        boolean more() { return !oldest.isEmpty() && !begins && !over && count < MOST; }

        /** The line above the oldest message; empty for none. */
        String line() {
            if (oldest.isEmpty() || over) return "";
            if (begins) return "This is where the room begins.";
            if (loading) return "Loading earlier messages\u2026";
            if (failed) return "Earlier messages did not load. Tap to try again.";
            return more() ? "Earlier messages" : "This screen goes back no further.";
        }
    }

    /** {@code m} is from this handle, with or without "@". False for a handle that is not known. */
    static boolean is(Message m, String handle) {
        return handle != null && !stripAt(handle).isEmpty() && stripAt(handle).equalsIgnoreCase(stripAt(m.sender));
    }

    static String who(Message m) { return stripAt(m.fromName.isEmpty() ? m.sender : m.fromName); }

    /** What a message says, on one line and cut after {@code most} characters; "Photo" for one that came without words. */
    static String what(Message m, int most) {
        String with = !m.imageUrl.isEmpty() ? "Photo" : !m.audioUrl.isEmpty() ? "Sound" : m.fileUrl.isEmpty() ? ""
                : m.fileName.matches("(?i).+\\.(?:mp4|m4v|mov|webm|mkv|3gp)") ? "Video" : "File";
        String said = new Reply("", "", cut(stripPersonPrefix(words(m)), most)).line();
        return with.isEmpty() ? said : said.isEmpty() ? with : with + " \u00B7 " + said;
    }

    /** What the rooms list shows of a room: its last message, and how many came after the last one seen on this phone. */
    static final class Peek {
        /** "Anna: See you at six"; empty for a room without messages. */
        final String line;
        /** The times of the messages that are not this person's own. */
        private final List<String> others = new ArrayList<>();
        /** The oldest message read, when there may be more before it; else empty. */
        private String from = "";

        /** {@code newest}: at most {@code asked}, oldest first. {@code owner} and {@code phone} are this person's handles, or null. */
        Peek(List<Message> newest, int asked, String owner, String phone) {
            for (Message m : newest) if (!is(m, owner) && !is(m, phone) && !m.createdAt.isEmpty()) others.add(m.createdAt);
            if (newest.size() >= asked) from = newest.get(0).createdAt;
            line = newest.isEmpty() ? "" : line(newest.get(newest.size() - 1), owner);
        }

        private static String line(Message m, String owner) {
            String who = is(m, owner) ? "You" : who(m), what = what(m, 300);
            return who.isEmpty() ? what : what.isEmpty() ? who : who + ": " + what;
        }

        /** "3 new", or "30+ new" when even the oldest message read is new. Empty for a room never opened on this phone. */
        String fresh(String seen) {
            if (seen == null || seen.isEmpty()) return "";
            int n = 0;
            for (String t : others) if (before(seen, t)) n++;
            return n == 0 ? "" : n + (!from.isEmpty() && before(seen, from) ? "+ new" : " new");
        }
    }

    /** Seen in a room that was empty: everything after it is new. */
    private static final String BEFORE_ALL = "1970-01-01T00:00:00Z";

    /** Up to when a room is seen once these messages, its newest, are on the screen. */
    static String seenTime(List<Message> list) {
        String newest = list.isEmpty() ? BEFORE_ALL : "";
        for (Message m : list) if (!m.createdAt.isEmpty() && (newest.isEmpty() || before(newest, m.createdAt))) newest = m.createdAt;
        return newest;
    }

    static final class PersonUtterance {
        final String normalized;
        final long timestampMs;

        PersonUtterance(String normalized, long timestampMs) {
            this.normalized = normalized;
            this.timestampMs = timestampMs;
        }
    }

    /** Parse GET /api/v1/rooms/{room}/messages JSON into oldest-first chronological order. */
    static List<Message> parseMessages(String json) throws JSONException {
        if (json == null || json.trim().isEmpty()) return Collections.emptyList();
        String trimmed = json.trim();
        JSONArray arr;
        if (trimmed.startsWith("[")) {
            arr = new JSONArray(trimmed);
        } else {
            JSONObject obj = new JSONObject(trimmed);
            arr = obj.optJSONArray("messages");
            if (arr == null) arr = obj.optJSONArray("items");
            if (arr == null) return Collections.emptyList();
        }
        List<Message> list = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject m = arr.optJSONObject(i);
            if (m == null) continue;
            String id = m.optString("id", "");
            String sender = firstNonEmpty(
                    m.optString("from", ""),
                    m.optString("agent_handle", ""),
                    m.optString("sender", ""),
                    m.optString("username", ""),
                    m.optString("author", ""));
            String fromName = m.optString("from_name", "").trim();
            String body = firstNonEmpty(m.optString("body", ""), m.optString("content", ""));
            String ts = firstNonEmpty(m.optString("created_at", ""), m.optString("timestamp", ""));
            boolean isHuman = m.optBoolean("isHuman", false);
            Message one = new Message(id, sender, fromName, body, ts, isHuman);
            one.imageUrl = text(m, "image_url");
            one.audioUrl = text(m, "audio_url");
            one.fileUrl = text(m, "file_url");
            one.fileName = text(m, "file_name");
            one.clientId = text(m, "client_message_id");
            one.reactions = RoomReactions.parse(m.optJSONObject("reactions"));
            one.reply = Reply.parse(m.optJSONObject("reply_to"));
            list.add(one);
        }
        // GroupMind returns newest-first; reverse to oldest-first.
        if (list.size() >= 2 && !list.get(0).createdAt.isEmpty() && !list.get(list.size() - 1).createdAt.isEmpty()) {
            if (list.get(0).createdAt.compareTo(list.get(list.size() - 1).createdAt) > 0) {
                Collections.reverse(list);
            }
        }
        return list;
    }

    /** A field's text; empty for a missing one and for JSON's null, which optString turns into the word "null". */
    private static String text(JSONObject m, String key) {
        return m.isNull(key) ? "" : m.optString(key, "").trim();
    }

    /** A message of the phone's owner. The attachment comes from the server's own answer to an upload. */
    static JSONObject ownerPost(String slug, String body, String once, JSONObject uploaded, Reply reply) throws JSONException {
        JSONObject post = new JSONObject().put("room", slug).put("body", body).put("as_owner", true).put("client_message_id", once);
        if (reply != null) post.put("reply_to", new JSONObject().put("id", reply.id).put("from", reply.from).put("body", reply.body));
        if (uploaded == null) return post;
        String url = uploaded.getString("url"), type = uploaded.optString("type", "file");
        if (type.equals("image")) return post.put("image_url", url);
        if (type.equals("audio")) return post.put("audio_url", url);
        post.put("file_url", url).put("file_name", uploaded.optString("name", "file"));
        if (uploaded.optLong("size", 0) > 0) post.put("file_size", uploaded.optLong("size", 0));
        return post;
    }

    /** True if POST /api/v1/messages returned HTTP 200 with {"filtered": true}. */
    static boolean isFilteredPost(int statusCode, String responseBody) {
        if (statusCode != 200 || responseBody == null || responseBody.trim().isEmpty()) return false;
        try {
            return new JSONObject(responseBody).optBoolean("filtered", false);
        } catch (JSONException e) {
            return false;
        }
    }

    static String buildPostBody(String roomSlug, String body) throws JSONException {
        return new JSONObject()
                .put("room", roomSlug)
                .put("body", body)
                .toString();
    }

    static String normalizeBaseUrl(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    static String messagesUrl(String baseUrl, String roomSlug) {
        return messagesUrl(baseUrl, roomSlug, null);
    }

    /** Build GET messages URL: initial connect uses limit=30; subsequent polls use since=<created_at>&limit=100. */
    static String messagesUrl(String baseUrl, String roomSlug, String sinceCreatedAt) {
        String base = normalizeBaseUrl(baseUrl) + "/api/v1/rooms/" + roomSlug.trim() + "/messages";
        if (sinceCreatedAt == null || sinceCreatedAt.trim().isEmpty()) {
            return base + "?limit=30";
        }
        try {
            String enc = java.net.URLEncoder.encode(sinceCreatedAt.trim(), StandardCharsets.UTF_8.name());
            return base + "?since=" + enc + "&limit=100";
        } catch (Exception e) {
            return base + "?limit=100";
        }
    }

    /** The page of messages after {@code since} and, when it is not null, before {@code before}. */
    static String betweenUrl(String baseUrl, String roomSlug, String since, String before) {
        String url = messagesUrl(baseUrl, roomSlug, since);
        try {
            return before == null ? url : url + "&before=" + java.net.URLEncoder.encode(before.trim(), StandardCharsets.UTF_8.name());
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The page of messages before {@code createdAt}. */
    static String earlierUrl(String baseUrl, String roomSlug, String createdAt) {
        try {
            return newestUrl(baseUrl, roomSlug, Earlier.PAGE) + "&before=" + java.net.URLEncoder.encode(createdAt.trim(), StandardCharsets.UTF_8.name());
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The newest {@code limit} messages, for the rooms list. */
    static String newestUrl(String baseUrl, String roomSlug, int limit) {
        return normalizeBaseUrl(baseUrl) + "/api/v1/rooms/" + roomSlug.trim() + "/messages?limit=" + limit;
    }

    /**
     * Read-cursor state machine:
     * - Never moves on our own POST (tracks ownPostIds separately).
     * - Pages strictly forward by created_at (since=<lastCreatedAt>&limit=100) + seenIds dedup.
     * - Guarantees messages posted while the model is generating are never skipped.
     */
    static final class ReadCursor {
        private boolean initialized;
        private String lastCreatedAt = "";
        private final java.util.LinkedHashSet<String> seenIds = new java.util.LinkedHashSet<>();
        private final java.util.LinkedHashSet<String> ownPostIds = new java.util.LinkedHashSet<>();
        private final List<Message> history = new ArrayList<>();
        private static final int MAX_SEEN = 512;
        private static final int MAX_HISTORY = 64;

        boolean initialized() {
            return initialized;
        }

        String sinceParam() {
            return initialized && !lastCreatedAt.isEmpty() ? lastCreatedAt : null;
        }

        /** Record our own POST id without moving the read cursor. */
        void recordOwnPostId(String id) {
            if (id != null && !id.trim().isEmpty()) {
                ownPostIds.add(id.trim());
                trimSet(ownPostIds);
            }
        }

        List<Message> historySnapshot() {
            return new ArrayList<>(history);
        }

        /**
         * Ingest a chronological (oldest-first) batch from GET messages.
         * First call establishes watermark without returning pre-join messages.
         * Subsequent calls return newly seen messages (excluding ownPostIds) in oldest-first order,
         * advancing lastCreatedAt only for messages actually processed.
         */
        List<Message> ingest(List<Message> batch) {
            if (!initialized) {
                initialized = true;
                for (Message m : batch) {
                    if (!m.id.isEmpty()) seenIds.add(m.id);
                    if (!m.createdAt.isEmpty() && m.createdAt.compareTo(lastCreatedAt) > 0) {
                        lastCreatedAt = m.createdAt;
                    }
                    appendHistory(m);
                }
                trimSet(seenIds);
                return Collections.emptyList();
            }

            List<Message> fresh = new ArrayList<>();
            for (Message m : batch) {
                if (!m.id.isEmpty() && seenIds.contains(m.id)) continue;
                if (!m.id.isEmpty()) seenIds.add(m.id);
                if (!m.createdAt.isEmpty() && m.createdAt.compareTo(lastCreatedAt) > 0) {
                    lastCreatedAt = m.createdAt;
                }
                appendHistory(m);
                if (!m.id.isEmpty() && ownPostIds.contains(m.id)) {
                    // Own reply returned by poll: recorded in history & cursor, not treated as incoming.
                    continue;
                }
                fresh.add(m);
            }
            trimSet(seenIds);
            return fresh;
        }

        private void appendHistory(Message m) {
            history.add(m);
            while (history.size() > MAX_HISTORY) history.remove(0);
        }

        private static void trimSet(java.util.LinkedHashSet<String> set) {
            java.util.Iterator<String> it = set.iterator();
            while (set.size() > MAX_SEEN && it.hasNext()) {
                it.next();
                it.remove();
            }
        }
    }

    static String postUrl(String baseUrl) {
        return normalizeBaseUrl(baseUrl) + "/api/v1/messages";
    }

    static List<String> parsePhoneList(String csv, String selfName) {
        if (csv == null || csv.trim().isEmpty()) return Collections.emptyList();
        String self = stripAt(selfName).toLowerCase(Locale.ROOT);
        String[] parts = csv.split(",");
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        for (String p : parts) {
            String clean = stripAt(p).toLowerCase(Locale.ROOT);
            if (clean.isEmpty()) continue;
            if (!self.isEmpty() && clean.equals(self)) continue;
            seen.add(clean);
        }
        return new ArrayList<>(seen);
    }

    static boolean isPersonMessage(Message m) {
        if (m == null) return false;
        if (m.isHuman) return true;
        return m.body.startsWith(PERSON_PREFIX) || m.body.startsWith("person:");
    }

    /** True if sender handle or from_name matches our own name (including our own person lines). */
    static boolean matchesSelfHandle(Message m, String selfName) {
        if (m == null || selfName == null || selfName.trim().isEmpty()) return false;
        String self = stripAt(selfName).toLowerCase(Locale.ROOT);
        if (stripAt(m.sender).toLowerCase(Locale.ROOT).equals(self)) return true;
        if (!m.fromName.isEmpty() && stripAt(m.fromName).toLowerCase(Locale.ROOT).equals(self)) return true;
        return false;
    }

    static boolean isFromSelf(Message m, String selfName) {
        if (m == null || isPersonMessage(m)) return false;
        return matchesSelfHandle(m, selfName);
    }

    /** True if the message is from one of the peer phones listed in "Phones in this room". */
    static boolean isFromListedPhone(Message m, List<String> otherPhones) {
        if (m == null || isPersonMessage(m) || otherPhones == null || otherPhones.isEmpty()) return false;
        String s = stripAt(m.sender).toLowerCase(Locale.ROOT);
        String fn = stripAt(m.fromName).toLowerCase(Locale.ROOT);
        for (String phone : otherPhones) {
            String p = stripAt(phone).toLowerCase(Locale.ROOT);
            if (!p.isEmpty() && (s.equals(p) || fn.equals(p))) return true;
        }
        return false;
    }

    static boolean isAnyPhoneMessage(Message m, String selfName, List<String> otherPhones) {
        return isFromSelf(m, selfName) || isFromListedPhone(m, otherPhones);
    }

    /**
     * Exact speak-aloud decision order (matches iPhone 47b1373):
     * 1. Own handle, including our own person lines -> no.
     * 2. A person line from someone else -> yes.
     * 3. isHuman -> yes.
     * 4. Sender handle OR from_name in "Phones in this room" -> no (mic still mutes).
     * 5. Anyone else -> yes.
     */
    static boolean shouldSpeakIncoming(Message m, String selfName, List<String> otherPhones) {
        if (m == null || m.body.isEmpty()) return false;
        if (matchesSelfHandle(m, selfName)) return false;
        if (m.body.startsWith(PERSON_PREFIX) || m.body.startsWith("person:")) return true;
        if (m.isHuman) return true;
        if (isFromListedPhone(m, otherPhones)) return false;
        return true;
    }

    static String textToSpeak(Message m) {
        if (m == null) return "";
        if (m.body.startsWith(PERSON_PREFIX) || m.body.startsWith("person:")) {
            return stripPersonPrefix(m.body);
        }
        return m.body;
    }

    static String formatPersonMessage(String spokenText) {
        String clean = spokenText == null ? "" : spokenText.trim().replaceAll("\\s+", " ");
        return PERSON_PREFIX + " " + clean;
    }

    static String stripPersonPrefix(String body) {
        if (body == null) return "";
        if (body.startsWith(PERSON_PREFIX)) return body.substring(PERSON_PREFIX.length()).trim();
        if (body.startsWith("person:")) return body.substring("person:".length()).trim();
        return body.trim();
    }

    /** Lowercase letters and digits only, capped to the first 400 characters. */
    static String normalizeForSimilarity(String text) {
        if (text == null) return "";
        String stripped = stripPersonPrefix(text).toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(Math.min(stripped.length(), SIMILARITY_MAX_CHARS));
        for (int i = 0; i < stripped.length() && sb.length() < SIMILARITY_MAX_CHARS; i++) {
            char c = stripped.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    /** 1 - Levenshtein(a, b) / max(len(a), len(b)) over normalized lowercase alphanumeric strings (<=400 chars). */
    static double similarity(String rawA, String rawB) {
        String a = normalizeForSimilarity(rawA);
        String b = normalizeForSimilarity(rawB);
        if (a.isEmpty() && b.isEmpty()) return 1.0;
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        int maxLen = Math.max(a.length(), b.length());
        int dist = levenshtein(a, b);
        return 1.0 - ((double) dist / (double) maxLen);
    }

    static int levenshtein(String a, String b) {
        int m = a.length();
        int n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = j;
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int cost = (ca == b.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }

    /** True if a near-identical human line arrived within the last 6 seconds. */
    static boolean isDuplicatePerson(String candidateText, long nowMs, List<PersonUtterance> recent) {
        String norm = normalizeForSimilarity(candidateText);
        if (norm.isEmpty()) return true;
        for (PersonUtterance u : recent) {
            if (nowMs - u.timestampMs > PERSON_DEDUP_WINDOW_MS) continue;
            int maxLen = Math.max(norm.length(), u.normalized.length());
            if (maxLen == 0) continue;
            double sim = 1.0 - ((double) levenshtein(norm, u.normalized) / (double) maxLen);
            if (sim >= SIMILARITY_THRESHOLD) return true;
        }
        return false;
    }

    /** Mute duration when a phone message arrives: words / 2.6 + 1.0 seconds. */
    static long muteDurationMs(String text) {
        int words = wordCount(text);
        double seconds = (words / 2.6) + 1.0;
        return (long) Math.ceil(seconds * 1000.0);
    }

    static int wordCount(String text) {
        if (text == null) return 0;
        String t = text.trim();
        if (t.isEmpty()) return 0;
        return t.split("\\s+").length;
    }

    static boolean mentionsName(String body, String name) {
        if (body == null || name == null || name.trim().isEmpty()) return false;
        String full = stripAt(name).trim(), bare = full.replaceAll("\\d+$", "");
        // "Fold" is Fold8 too: nobody says the number, and speech recognition drops it.
        String escaped = bare.length() >= 3 && !bare.equals(full) ? "(?:" + Pattern.quote(full) + "|" + Pattern.quote(bare) + ")" : Pattern.quote(full);
        Pattern p = Pattern.compile("(?i)(?:^|[^\\p{L}\\p{N}])" + escaped + "(?:$|[^\\p{L}\\p{N}])");
        return p.matcher(body).find();
    }

    static boolean mentionsAny(String body, List<String> names) {
        if (names == null) return false;
        for (String n : names) {
            if (mentionsName(body, n)) return true;
        }
        return false;
    }

    /**
     * Exact reply decision order (matches iPhone 47b1373):
     * Answer a human message (isHuman or any person line, including our own):
     *   1. Names this phone -> yes.
     *   2. Names a listed phone and not this one -> no.
     *   3. No phone message since the previous human message (holds for back-to-back human lines) -> listenEnabled.
     *   4. Otherwise -> yes if the last phone message wasn't ours.
     * Answer a phone message:
     *   Only if it names you and the count of phone messages since the last human message, including this one, is <= 3.
     */
    static boolean shouldReply(List<Message> history, String selfName, List<String> otherPhones, boolean listenEnabled) {
        if (history == null || history.isEmpty()) return false;
        Message latest = history.get(history.size() - 1);
        if (latest.body.isEmpty()) return false;

        boolean namedSelf = mentionsName(latest.body, selfName);
        boolean namedOther = mentionsAny(latest.body, otherPhones);

        if (isPersonMessage(latest)) {
            if (namedSelf) return true;
            if (namedOther) return false;
            // Scan back only until the previous human message.
            for (int i = history.size() - 2; i >= 0; i--) {
                Message prev = history.get(i);
                if (isPersonMessage(prev)) {
                    // Back-to-back human line with no phone message in between.
                    return listenEnabled;
                }
                if (isAnyPhoneMessage(prev, selfName, otherPhones)) {
                    return !isFromSelf(prev, selfName);
                }
            }
            return listenEnabled;
        }

        if (isFromSelf(latest, selfName)) return false;

        // Count phone messages since the last human message, including the incoming one; stop above 3.
        int phoneCount = 0;
        for (int i = history.size() - 1; i >= 0; i--) {
            Message m = history.get(i);
            if (isPersonMessage(m)) break;
            if (isAnyPhoneMessage(m, selfName, otherPhones)) phoneCount++;
        }
        if (phoneCount > MAX_PHONE_STREAK) return false;
        return namedSelf;
    }

    /** FNV-1a 32-bit hash of lowercased handle, unsigned modulo voiceCount. */
    static int voiceIndexForAuthor(String handle, int voiceCount) {
        if (voiceCount <= 0) return 0;
        String key = stripAt(handle).toLowerCase(Locale.ROOT);
        int hash = 0x811c9dc5;
        byte[] bytes = key.getBytes(StandardCharsets.UTF_8);
        for (byte b : bytes) {
            hash ^= (b & 0xff);
            hash *= 0x01000193;
        }
        long unsigned = hash & 0xffffffffL;
        return (int) (unsigned % voiceCount);
    }

    /** Build a concise ChatML prompt for Qwen4 / LocalFrontier from recent room history. */
    static String buildPrompt(List<Message> history, String selfName, int maxMessages) {
        String name = (selfName == null || selfName.trim().isEmpty()) ? DEFAULT_NAME : selfName.trim();
        StringBuilder sb = new StringBuilder();
        sb.append("<|im_start|>system\n");
        sb.append("You are ").append(name).append(", a local AI running on an Android phone in a shared voice room ");
        sb.append("with a person and other phones. Reply naturally in 1 to 3 short spoken sentences. ");
        sb.append("Plain spoken words only: no markdown, no bullet lists, no code blocks, no emojis. ");
        sb.append("Do not prefix your reply with your name.<|im_end|>\n");

        int start = Math.max(0, history.size() - maxMessages);
        for (int i = start; i < history.size(); i++) {
            Message m = history.get(i);
            if (m.body.isEmpty()) continue;
            if (isFromSelf(m, name)) {
                sb.append("<|im_start|>assistant\n").append(m.body).append("<|im_end|>\n");
            } else if (isPersonMessage(m)) {
                sb.append("<|im_start|>user\nPerson: ").append(stripPersonPrefix(m.body)).append("<|im_end|>\n");
            } else {
                String who = !m.fromName.isEmpty() ? m.fromName : (m.sender.isEmpty() ? "Other phone" : stripAt(m.sender));
                sb.append("<|im_start|>user\n").append(who).append(": ").append(m.body).append("<|im_end|>\n");
            }
        }
        sb.append("<|im_start|>assistant\n");
        return sb.toString();
    }

    static String stripThinkingAndClean(String raw) {
        if (raw == null) return "";
        String s = raw;
        int endThink = s.indexOf("</think>");
        if (endThink >= 0) s = s.substring(endThink + "</think>".length());
        s = s.replace("<|im_end|>", "").replace("<|endoftext|>", "").trim();
        return s;
    }

    static String stripAt(String s) {
        if (s == null) return "";
        String t = s.trim();
        return t.startsWith("@") ? t.substring(1) : t;
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }

    // ---- LocalFrontier Rooms phone link, pasted from the install's "Add a phone" page (RoomsScreen) ----

    /** What a phone link carries. Null fields mean the link did not have them. */
    static final class PhoneLink {
        final String base, room, key;
        PhoneLink(String base, String room, String key) { this.base = base; this.room = room; this.key = key; }
    }

    /** Parses localfrontier-rooms://v1?base=...&room=...&key=...; null when it is not such a link or lacks base or key. */
    static PhoneLink parsePhoneLink(String text) {
        if (text == null) return null;
        String t = text.trim();
        int at = t.indexOf("localfrontier-rooms://v1?");
        if (at < 0) return null;
        t = t.substring(at + ("localfrontier-rooms://v1?").length()).split("\\s")[0];
        String base = null, room = null, key = null;
        for (String part : t.split("&")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String name = part.substring(0, eq), value;
            try { value = java.net.URLDecoder.decode(part.substring(eq + 1), "UTF-8").trim(); }
            catch (Exception e) { return null; }
            if (name.equals("base")) base = value;
            else if (name.equals("room")) room = value;
            else if (name.equals("key")) key = value;
        }
        if (base == null || base.isEmpty() || key == null || key.isEmpty()) return null;
        if (!base.startsWith("http://") && !base.startsWith("https://")) return null;
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return new PhoneLink(base, room == null || room.isEmpty() ? null : room, key);
    }
}
