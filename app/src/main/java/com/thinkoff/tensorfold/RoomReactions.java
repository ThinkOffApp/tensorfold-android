package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The reactions in the open room: what the server said last, with this person's own taps on top of it until the server
 * has answered them. One request at a time, so two quick taps end as the second one meant. No Android; one thread only.
 */
final class RoomReactions {
    /** The same six as on the Rooms web page. */
    static final String[] EMOJIS = {"\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDD25", "\uD83D\uDC40", "\uD83C\uDF89"};
    /** This person, in a reaction the server has not confirmed yet. */
    private static final String ME = "";

    /** One request to the server. */
    static final class Ask {
        final String id, emoji;
        final boolean add;
        /** Under the phone's own handle: what an older server stored there. */
        final boolean asPhone;
        private final List<String> before;

        Ask(String id, String emoji, boolean add, boolean asPhone, List<String> before) {
            this.id = id;
            this.emoji = emoji;
            this.add = add;
            this.asPhone = asPhone;
            this.before = before;
        }

        JSONObject body() throws org.json.JSONException {
            JSONObject o = new JSONObject().put("emoji", emoji);
            if (!add) o.put("remove", true);
            return asPhone ? o : o.put("as_owner", true);
        }
    }

    private static final class State {
        Map<String, List<String>> server = Collections.emptyMap();
        /** Tapped and not settled: true to have it, false to be without. */
        final Map<String, Boolean> wanted = new LinkedHashMap<>();
        String phoneToo;
        int answered;
    }

    private final Map<String, State> states = new LinkedHashMap<>();
    private final Set<String> mine = new HashSet<>();
    /** The phone's own handle as an older server's answers suggest it, or null. It can be wrong: answered checks it. */
    private String guess;
    private Ask sending;
    private int clock;

    /** The server's {"<emoji>": ["handle", ...]}; empty when it is missing. */
    static Map<String, List<String>> parse(JSONObject o) {
        Map<String, List<String>> all = new HashMap<>();
        if (o == null) return all;
        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
            String emoji = it.next();
            JSONArray a = o.optJSONArray(emoji);
            List<String> who = new ArrayList<>();
            for (int i = 0; a != null && i < a.length(); i++) if (!a.optString(i, "").isEmpty()) who.add(a.optString(i));
            if (!who.isEmpty()) all.put(emoji, who);
        }
        return all;
    }

    static String url(String base, String slug, String id) {
        return RoomTalkCore.normalizeBaseUrl(base) + "/api/v1/rooms/" + slug + "/messages/" + id + "/react";
    }

    /** Handles this person's reactions are stored under: the owner's, the phone's and what the server taught. */
    void me(Collection<String> handles) {
        for (String h : handles) if (h != null && !plain(h).isEmpty()) mine.add(plain(h));
    }

    void guess(String handle) { guess = handle; }

    String guess() { return guess; }

    boolean isMe(String handle) { return handle.equals(ME) || mine.contains(plain(handle)) || plain(handle).equals(guess); }

    private static String plain(String handle) { return handle.trim().replaceFirst("^@", "").toLowerCase(Locale.ROOT); }

    /** Taken before the room is read; see polled. */
    int clock() { return clock; }

    /** The room was read, beginning at `since`: older than an answer that came meanwhile, it says nothing new. */
    void polled(String id, Map<String, List<String>> reactions, int since) {
        State s = state(id);
        if (s.answered <= since) s.server = reactions;
    }

    private State state(String id) {
        State s = states.get(id);
        if (s == null) states.put(id, s = new State());
        return s;
    }

    /** What the message shows: the six first, always in the same order. */
    Map<String, List<String>> shown(String id) {
        State s = state(id);
        Map<String, List<String>> all = new TreeMap<>((a, b) -> place(a) != place(b) ? Integer.compare(place(a), place(b)) : a.compareTo(b));
        all.putAll(s.server);
        for (Map.Entry<String, Boolean> w : s.wanted.entrySet()) {
            List<String> who = new ArrayList<>(list(s.server, w.getKey()));
            if (!w.getValue()) who.removeIf(this::isMe);
            else if (who.stream().noneMatch(this::isMe)) who.add(ME);
            if (who.isEmpty()) all.remove(w.getKey());
            else all.put(w.getKey(), who);
        }
        return all;
    }

    private static int place(String emoji) {
        for (int i = 0; i < EMOJIS.length; i++) if (EMOJIS[i].equals(emoji)) return i;
        return EMOJIS.length;
    }

    private static List<String> list(Map<String, List<String>> all, String emoji) {
        List<String> l = all.get(emoji);
        return l == null ? Collections.<String>emptyList() : l;
    }

    boolean mine(String id, String emoji) { return list(shown(id), emoji).stream().anyMatch(this::isMe); }

    void tap(String id, String emoji) { state(id).wanted.put(emoji, !mine(id, emoji)); }

    /** The next request, or null: one is on its way or nothing is left. */
    Ask next() {
        if (sending != null) return null;
        for (Map.Entry<String, State> e : states.entrySet()) {
            State s = e.getValue();
            for (Map.Entry<String, Boolean> w : s.wanted.entrySet()) {
                boolean asPhone = !w.getValue() && w.getKey().equals(s.phoneToo);
                s.phoneToo = null;
                return sending = new Ask(e.getKey(), w.getKey(), w.getValue(), asPhone, list(s.server, w.getKey()));
            }
        }
        return null;
    }

    /**
     * The server took the request. {@code from} is the handle it used, empty from an older server: then it is the one
     * that is new for this emoji. That can be somebody who reacted in the same moment, so every later answer checks it:
     * what was done as the phone leaves the phone's handle there after adding and never after removing.
     * False when a reaction that was to go is still there.
     */
    boolean answered(Map<String, List<String>> reactions, String from) {
        Ask a = sending;
        sending = null;
        State s = state(a.id);
        s.server = reactions;
        s.answered = ++clock;
        List<String> now = list(reactions, a.emoji);
        if ((from.isEmpty() || a.asPhone) && now.stream().anyMatch(h -> plain(h).equals(guess)) != a.add) guess = null;
        if (!from.isEmpty()) me(Collections.singleton(from));
        else if (a.add && now.stream().noneMatch(this::isMe)) {
            List<String> fresh = new ArrayList<>(now);
            fresh.removeAll(a.before);
            if (fresh.isEmpty()) fresh = now;   // it was there already, from before this phone knew its handle
            if (fresh.size() == 1) guess = plain(fresh.get(0));
        }
        if (!Boolean.valueOf(a.add).equals(s.wanted.get(a.emoji))) return true;   // tapped again meanwhile: that goes next
        boolean stays = !a.add && now.stream().anyMatch(this::isMe);
        if (stays && !from.isEmpty() && !a.asPhone) {
            s.phoneToo = a.emoji;
            return true;
        }
        s.wanted.remove(a.emoji);
        return !stays;
    }

    /** The request failed: the old state is back, unless it was tapped again meanwhile. True when that has to be told. */
    boolean failed() {
        Ask a = sending;
        sending = null;
        State s = state(a.id);
        return s.wanted.remove(a.emoji, a.add);
    }

    /** The handles known for certain so far, to keep for the next time. */
    Set<String> handles() { return new HashSet<>(mine); }
}
