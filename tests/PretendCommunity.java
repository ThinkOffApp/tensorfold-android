package com.thinkoff.tensorfold;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;

/**
 * A small community server for the tests and the emulator, after the interface file. In memory only, with made-up people,
 * and only on this computer. {@code main PORT} keeps it running; then {@code POST /test} lets a script play the others:
 * {"do":"post","as":"Margit","body":"..."}, hide, restore, remove, silence, suspend, open, pause, go, close, door, terms, message, expire.
 */
public final class PretendCommunity {
    static final String ROOM = "r-abcdefgh2345", TERMS = "2027-02";

    static final class Person {
        final String id = UUID.randomUUID().toString();
        String name, handle, code, kind = "person", badge, terms = TERMS;
        boolean suspended;
        Instant silenced, since = Instant.now();
        final Set<String> keys = new HashSet<>(), blocks = new HashSet<>(), rooms = new HashSet<>(), was = new HashSet<>();
        final List<JSONObject> notices = new ArrayList<>();
        final List<JSONObject> reports = new ArrayList<>();
    }

    /** Phones that deleted a closed account, or deleted while silenced: they wait. */
    final Map<String, Instant> keptOut = new HashMap<>();

    static final class Post {
        final String id = UUID.randomUUID().toString();
        long seq, change;
        Person by;
        String body, at, once, phone;
        Post reply;
        boolean hidden, gone;
    }

    static final class Room {
        String slug, name, about, door = "open", state = "open";
        boolean isPublic = true;
        Post pinned;
        long number;
        final List<Post> posts = new ArrayList<>();
        /** Counts what is not a post but must wake a waiting call: a pause, a pin, a silence, a notice. */
        long bell;
    }

    static final class No extends Exception {
        final int http;
        final String code;
        final JSONObject more = new JSONObject();
        int retry;

        No(int http, String code, String message) { super(message); this.http = http; this.code = code; }

        No with(String key, Object value) throws JSONException { more.put(key, value); return this; }
    }

    final HttpServer server;
    final String base;
    final Map<String, Room> rooms = new LinkedHashMap<>();
    final List<Person> people = new ArrayList<>();
    final Set<String> out = new HashSet<>();
    String termsNow = TERMS;
    int minBuild = 84;
    /** Every request as it came: its first line and its headers. For the test about the keys. */
    final List<String> seen = Collections.synchronizedList(new ArrayList<>());
    /** Loses this many answers after the work was done. */
    volatile int lose;

    PretendCommunity(int port) throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 50);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.setExecutor(Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "pretend"); t.setDaemon(true); return t; }));
        server.createContext("/", this::handle);
        room(ROOM, "LocalFrontier community", "One room for everybody who uses the app. The team is there too.");
        begin(server);
    }

    /** Its thread ends with the test, also when a check fails. */
    static void begin(HttpServer server) throws InterruptedException {
        Thread t = new Thread(server::start);
        t.setDaemon(true);
        t.start();
        t.join();
    }

    void stop() { server.stop(0); }

    synchronized Room room(String slug, String name, String about) {
        Room r = new Room();
        r.slug = slug;
        r.name = name;
        r.about = about;
        rooms.put(slug, r);
        return r;
    }

    synchronized Person person(String name, String kind, String badge) {
        Person p = new Person();
        p.name = name;
        p.handle = handle(name);
        p.kind = kind;
        p.badge = badge;
        p.since = Instant.now().minus(3, ChronoUnit.DAYS);
        p.rooms.add(ROOM);
        people.add(p);
        return p;
    }

    private static String handle(String name) {
        return "@" + name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "") + "_" + UUID.randomUUID().toString().substring(0, 4);
    }

    synchronized Person called(String name) {
        for (Person p : people) if (p.name.equals(name)) return p;
        return null;
    }

    synchronized Post post(Room r, Person by, String body, Post reply, Instant at) {
        Post p = new Post();
        p.by = by;
        p.body = body;
        p.reply = reply;
        Instant last = r.posts.isEmpty() ? Instant.EPOCH : Instant.parse(r.posts.get(r.posts.size() - 1).at);
        Instant t = (at == null ? Instant.now() : at).truncatedTo(ChronoUnit.MILLIS);
        if (!t.isAfter(last)) t = last.plusMillis(1);
        p.at = time(t);
        p.seq = p.change = ++r.number;
        r.posts.add(p);
        notifyAll();
        return p;
    }

    static String time(Instant t) { return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneOffset.UTC).format(t); }

    synchronized void touch(Room r, Post p) { p.change = ++r.number; notifyAll(); }

    synchronized JSONObject notice(Person p, String kind, String reason, Post post) throws JSONException {
        Instant t = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        if (!p.notices.isEmpty() && !t.isAfter(Instant.parse(p.notices.get(0).getString("at")))) t = Instant.parse(p.notices.get(0).getString("at")).plusMillis(1);
        JSONObject n = new JSONObject().put("id", UUID.randomUUID().toString()).put("kind", kind).put("at", time(t)).put("read", false).put("automatic", false)
                .put("rule", JSONObject.NULL).put("reason", reason == null ? JSONObject.NULL : reason).put("until", JSONObject.NULL).put("receipt", JSONObject.NULL)
                .put("decision", JSONObject.NULL).put("can_answer", true).put("answers", new JSONArray())
                .put("post", post == null ? JSONObject.NULL : new JSONObject().put("body", post.body).put("created_at", post.at));
        p.notices.add(0, n);
        ring();
        return n;
    }

    synchronized void ring() {
        for (Room r : rooms.values()) r.bell++;
        notifyAll();
    }

    private static long unread(Person p) { return p.notices.stream().filter(n -> !n.optBoolean("read")).count(); }

    // ── The connection ──

    private void handle(HttpExchange x) throws java.io.IOException {
        String path = x.getRequestURI().getRawPath(), query = x.getRequestURI().getRawQuery();
        StringBuilder heard = new StringBuilder(x.getRequestMethod() + " " + x.getRequestURI());
        for (Map.Entry<String, List<String>> h : x.getRequestHeaders().entrySet()) heard.append("\n").append(h.getKey().toLowerCase(Locale.ROOT)).append(": ").append(String.join(",", h.getValue()));
        String words;
        try (InputStream in = x.getRequestBody()) { words = new String(in.readAllBytes(), StandardCharsets.UTF_8); }
        seen.add(heard + "\n\n" + words);
        int status = 200;
        String answer;
        try {
            JSONObject body = words.isEmpty() ? new JSONObject() : new JSONObject(words);
            if (path.equals("/test")) answer = test(body).toString();
            else if (!path.startsWith("/api/v1/")) {
                answer = "<!doctype html><title>Community</title><h1>" + path + "</h1><p>A page of the pretend server.";
                x.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            } else {
                Map<String, String> q = new HashMap<>();
                if (query != null) for (String s : query.split("&")) q.put(s.substring(0, s.indexOf('=')), URLDecoder.decode(s.substring(s.indexOf('=') + 1), "UTF-8"));
                String[] p = path.substring(8).split("/");
                for (int i = 0; i < p.length; i++) p[i] = URLDecoder.decode(p[i], "UTF-8");
                int[] code = {200};
                answer = route(x, x.getRequestMethod(), p, q, body, code).toString();
                status = code[0];
            }
        } catch (No no) {
            status = no.http;
            if (no.retry > 0) x.getResponseHeaders().set("Retry-After", String.valueOf(no.retry));
            answer = no.more.toString();
            try { answer = no.more.put("error", no.code).put("message", no.getMessage()).toString(); } catch (JSONException ignored) { }
        } catch (Exception e) {
            e.printStackTrace();
            status = 400;
            answer = "{\"error\":\"invalid\",\"message\":\"Something is wrong with this request.\"}";
        }
        byte[] b = answer.getBytes(StandardCharsets.UTF_8);
        if (lose > 0) {   // half an answer: with none at all Java would ask again by itself
            lose--;
            x.sendResponseHeaders(status, b.length);
            x.getResponseBody().write(b, 0, b.length / 2);
            x.close();
            return;
        }
        if (x.getResponseHeaders().getFirst("Content-Type") == null) x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        try {
            x.sendResponseHeaders(status, b.length);
            x.getResponseBody().write(b);
        } catch (java.io.IOException ignored) {   // the phone has hung up
        }
        x.close();
    }

    private Person who(HttpExchange x, boolean always) throws No {
        String key = x.getRequestHeaders().getFirst("X-API-Key");
        if (key != null && out.contains(key)) throw new No(401, "signed_out", "This phone was signed out.");
        for (Person p : people) if (key != null && p.keys.contains(key)) {
            if (p.suspended && !always) throw new No(403, "suspended", "This account is suspended.");
            return p;
        }
        throw new No(401, "key", "This key is not known.");
    }

    private void app(HttpExchange x) throws No {
        String a = x.getRequestHeaders().getFirst("X-LF-App");
        if (a == null || !a.matches("(android|ios)/[0-9]{1,9} community/[0-9]{1,3}") || Integer.parseInt(a.substring(a.indexOf('/') + 1, a.indexOf(' '))) < minBuild)
            throw new No(403, "app_too_old", "Please update LocalFrontier. This version cannot report or block people in the community.");
    }

    private Room place(Person p, String slug) throws No {
        Room r = rooms.get(slug);
        if (r == null || !p.rooms.contains(slug)) throw new No(404, "not_found", "There is no such room here.");
        return r;
    }

    private void terms(Person p) throws No, JSONException {
        if (!termsNow.equals(p.terms)) throw new No(428, "terms", "Please accept the terms.").with("terms_now", termsNow);
    }

    private synchronized JSONObject route(HttpExchange x, String m, String[] p, Map<String, String> q, JSONObject in, int[] code) throws Exception {
        String at = m + " " + p[0] + (p.length > 2 ? "/*/" + p[2] : p.length > 1 && p[0].equals("account") ? "/" + p[1] : p.length > 1 && !p[0].equals("rooms") ? "/" + (p[1].equals("read") ? "read" : "*") : p.length > 1 ? "/*" : "");
        switch (at) {
            case "GET public": {
                app(x);
                JSONArray all = new JSONArray();
                for (Room r : rooms.values()) if (r.isPublic) all.put(new JSONObject().put("slug", r.slug).put("name", r.name).put("about", r.about).put("door", r.door).put("state", r.state));
                return new JSONObject().put("rooms", all).put("count", all.length()).put("terms_now", termsNow).put("min_age", 16).put("max_chars", 2000)
                        .put("links", new JSONObject().put("rules", base + "/rules").put("terms", base + "/terms").put("privacy", base + "/privacy"));
            }
            case "POST public/*/join": return join(x, p[1], in, code);
            case "GET account": return account(who(x, true));
            case "PATCH account": {
                Person me = who(x, true);
                if (!in.optString("terms").equals(termsNow)) throw new No(400, "invalid", "Not the terms of now.");
                me.terms = termsNow;
                return account(me);
            }
            case "DELETE account": {
                Person me = who(x, true);
                if (!in.optString("sure").equals("delete")) throw new No(400, "invalid", "Not sure.");
                for (Room r : rooms.values()) for (Post o : r.posts) if (o.by == me && !o.gone) { o.gone = true; touch(r, o); }
                if (me.suspended || me.silenced != null && me.silenced.isAfter(Instant.now()))
                    for (String k : me.keys) keptOut.put(k, me.suspended ? Instant.now().plus(90, ChronoUnit.DAYS) : me.silenced);
                people.remove(me);
                return new JSONObject().put("deleted", true);
            }
            case "PUT account/code": {
                Person me = who(x, true);
                me.code = in.getString("code");
                return new JSONObject().put("saved", true);
            }
            case "POST account/recover": {
                Person found = null;
                for (Person o : people) if (in.optString("code").equals(o.code)) found = o;
                if (found == null) throw new No(401, "code", "This code is not known.");
                String key = x.getRequestHeaders().getFirst("X-API-Key");
                if (key == null) throw new No(400, "invalid", "No key.");
                Person was = null;
                for (Person o : people) if (o != found && o.keys.remove(key)) was = o;
                if (was != null) { for (Room r : rooms.values()) for (Post o : r.posts) if (o.by == was) o.by = found; people.remove(was); }
                found.keys.add(key);
                return account(found);
            }
            case "GET rooms": {
                Person me = who(x, true);   // a closed access counts only for the public rooms
                JSONArray all = new JSONArray();
                if (!me.suspended) for (Room r : rooms.values()) if (me.rooms.contains(r.slug)) all.put(room(r, me));
                return new JSONObject().put("rooms", all).put("count", all.length());
            }
            case "GET rooms/*": {
                Person me = who(x, false);
                app(x);
                Room r = place(me, p[1]);
                JSONObject o = room(r, me).put("door", r.door).put("you", you(me)).put("pinned", r.pinned == null || r.pinned.gone ? JSONObject.NULL : view(r, r.pinned, me)).put("helper", JSONObject.NULL);
                for (Person h : people) if ("helper".equals(h.badge)) o.put("helper", new JSONObject().put("member", h.id).put("name", h.name).put("blocked", me.blocks.contains(h.id)));
                return o;
            }
            case "GET rooms/*/messages": return read(x, p[1], q);
            case "POST messages": return write(x, in, code);
            case "DELETE rooms/*/messages": {
                Person me = who(x, false);
                app(x);
                Room r = place(me, p[1]);
                for (Post o : r.posts) if (o.id.equals(p[3]) && o.by == me) {
                    if (!o.gone) { o.gone = true; touch(r, o); }
                    return new JSONObject().put("deleted", true);
                }
                throw new No(404, "not_found", "There is no such message.");
            }
            case "GET rooms/*/members": {
                Person me = who(x, false);
                app(x);
                place(me, p[1]);
                if (p.length > 3) {
                    for (Person o : people) if (o.id.equals(p[3])) return member(o, me, p[1]);
                    throw new No(404, "not_found", "There is no such member.");
                }
                List<Person> all = new ArrayList<>();
                for (Person o : people) if (o.rooms.contains(p[1])) all.add(o);
                all.sort((a, b) -> rank(a) != rank(b) ? rank(a) - rank(b) : a.name.compareTo(b.name));
                int from = q.containsKey("after") ? Integer.parseInt(q.get("after").substring(1)) : 0, to = Math.min(all.size(), from + Math.min(100, Integer.parseInt(q.getOrDefault("limit", "50"))));
                JSONArray page = new JSONArray();
                for (Person o : all.subList(from, to)) page.put(member(o, me, p[1]));
                return new JSONObject().put("members", page).put("next", to < all.size() ? "n" + to : JSONObject.NULL);
            }
            case "DELETE rooms/*/members": {
                Person me = who(x, false);
                app(x);
                place(me, p[1]);
                me.rooms.remove(p[1]);
                me.was.add(p[1]);
                return new JSONObject().put("removed", true);
            }
            case "PUT rooms/*/blocks": {
                Person me = who(x, false);
                app(x);
                place(me, p[1]);
                for (Person o : people) if (o.id.equals(p[3])) {
                    if ("team".equals(o.badge)) throw new No(403, "team_stays", "You cannot block the team. Important news comes from there.");
                    me.blocks.add(o.id);
                    return new JSONObject().put("blocked", true);
                }
                throw new No(404, "not_found", "There is no such member.");
            }
            case "DELETE rooms/*/blocks": case "DELETE blocks/*": {
                Person me = who(x, true);
                me.blocks.remove(p[p.length - 1]);
                return new JSONObject().put("blocked", false);
            }
            case "POST reports": {
                Person me = who(x, false);
                app(x);
                place(me, in.getString("room"));
                JSONObject r = new JSONObject().put("receipt", "R-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT)).put("reason", in.getString("reason"))
                        .put("created_at", time(Instant.now())).put("decision", JSONObject.NULL);
                if (in.has("message") == in.has("member")) throw new No(400, "invalid", "Say what you report.");
                me.reports.add(0, r);
                code[0] = 201;
                return new JSONObject().put("receipt", r.get("receipt"));
            }
            case "GET reports": return new JSONObject().put("reports", new JSONArray(who(x, false).reports));
            case "GET notices": {
                Person me = who(x, true);
                JSONArray all = new JSONArray();
                int limit = Integer.parseInt(q.getOrDefault("limit", "50"));
                boolean more = false;
                for (JSONObject n : me.notices) {
                    if (q.containsKey("before") && n.getString("at").compareTo(q.get("before")) >= 0) continue;
                    if (all.length() == limit) { more = true; break; }
                    all.put(n);
                }
                return new JSONObject().put("now", time(Instant.now().plusMillis(5))).put("unread", unread(me)).put("more", more).put("suspended", me.suspended).put("silenced_until", me.silenced == null ? JSONObject.NULL : time(me.silenced)).put("notices", all);
            }
            case "PUT notices/read": {
                Person me = who(x, true);
                for (JSONObject n : me.notices) if (n.getString("at").compareTo(in.getString("until")) <= 0) n.put("read", true);
                ring();
                return new JSONObject().put("unread", unread(me));
            }
            case "POST notices/*/answers": {
                Person me = who(x, true);
                for (JSONObject n : me.notices) if (n.getString("id").equals(p[1])) {
                    for (Object a : n.getJSONArray("answers")) if (in.getString("client_message_id").equals(((JSONObject) a).optString("once"))) return n;
                    if (!n.getBoolean("can_answer")) throw new No(409, "answered", "We have your answer. Please wait until somebody has read it.");
                    n.getJSONArray("answers").put(new JSONObject().put("from", "you").put("body", in.getString("body")).put("at", time(Instant.now())).put("once", in.getString("client_message_id")));
                    n.put("can_answer", false);
                    code[0] = 201;
                    return n;
                }
                throw new No(404, "not_found", "There is no such notice.");
            }
            default: throw new No(404, "not_found", "There is no such address here.");
        }
    }

    private static int rank(Person p) { return "team".equals(p.badge) ? 0 : "helper".equals(p.badge) ? 1 : 2; }

    private static JSONObject member(Person o, Person me, String slug) throws JSONException {
        return new JSONObject().put("id", o.id).put("name", o.name).put("handle", o.handle).put("kind", o.kind).put("role", "team".equals(o.badge) ? "team" : "member")
                .put("badge", o.badge == null ? JSONObject.NULL : o.badge).put("you", o == me).put("blocked", me.blocks.contains(o.id)).put("left", !o.rooms.contains(slug));
    }

    private JSONObject account(Person p) throws JSONException {
        JSONArray b = new JSONArray();
        for (Person o : people) if (p.blocks.contains(o.id)) b.put(new JSONObject().put("id", o.id).put("name", o.name));
        return new JSONObject().put("name", p.name).put("handle", p.handle).put("terms", p.terms).put("terms_now", termsNow).put("suspended", p.suspended)
                .put("silenced_until", p.silenced == null ? JSONObject.NULL : time(p.silenced)).put("notices", unread(p)).put("blocked", b);
    }

    private static JSONObject room(Room r, Person me) throws JSONException {
        return new JSONObject().put("slug", r.slug).put("name", r.name).put("is_public", r.isPublic).put("role", "team".equals(me.badge) ? "team" : "member").put("state", r.state);
    }

    private JSONObject you(Person me) throws JSONException {
        return new JSONObject().put("member", me.id).put("name", me.name).put("handle", me.handle).put("badge", me.badge == null ? JSONObject.NULL : me.badge)
                .put("links_at", time(me.since.plus(1, ChronoUnit.DAYS))).put("silenced_until", me.silenced == null || me.silenced.isBefore(Instant.now()) ? JSONObject.NULL : time(me.silenced)).put("notices", unread(me));
    }

    private static String plain(String name) { return name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", ""); }

    private void free(String name, Person but) throws No, JSONException {
        if (name.isEmpty()) throw new No(428, "name_needed", "Please choose a name.");
        String n = plain(name);
        for (String s : new String[]{"team", "official", "moderator", "admin", "support", "helper", "ai", "bot", "qwen", "localfrontier"})
            if (n.equals(s)) throw new No(409, "name_reserved", "This name could be taken for the team or an AI. Please choose another name.");
        for (Person o : people) if (o != but && plain(o.name).equals(n)) {
            String s = name + " K";
            throw new No(409, "name_taken", "Somebody here is already called " + o.name + ". Please choose another name, for example " + s + ".").with("suggestion", s);
        }
    }

    private JSONObject join(HttpExchange x, String slug, JSONObject in, int[] code) throws Exception {
        app(x);
        Room r = rooms.get(slug);
        if (r == null || !r.isPublic) throw new No(404, "not_found", "There is no such room here.");
        String key = x.getRequestHeaders().getFirst("X-API-Key");
        if (key == null || !HostedCore.isPhoneKey(key)) throw new No(400, "invalid", "No key.");
        Person me = null;
        try { me = who(x, false); } catch (No no) { if (!no.code.equals("key")) throw no; }
        boolean before = me != null && (me.rooms.contains(slug) || me.was.contains(slug));   // whoever was in may always come back
        if (r.door.equals("not_here") && !before) throw new No(403, "not_here", "The community is not open in your country yet. The app works as always.");
        if (!in.optBoolean("agreed")) throw new No(428, "terms", "Please accept the terms.").with("terms_now", termsNow);
        if (me == null) {
            Instant until = keptOut.get(key);
            if (until != null && until.isAfter(Instant.now())) throw new No(403, "door_closed", "The access of this phone was closed. It can join again after "
                    + java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH).format(until.atOffset(java.time.ZoneOffset.UTC)) + ". If you think this is a mistake, write to support@localfrontier.app and tell us this number: K-12AB34CD").with("until", time(until));
            if (r.door.equals("closed")) throw new No(403, "door_closed", "The room takes no new people right now. Please try again later.");
            if (!in.optString("terms").equals(termsNow)) throw new No(428, "terms", "Please accept the terms.").with("terms_now", termsNow);
            String name = in.optString("name");
            free(name, null);
            me = new Person();
            me.name = name;
            me.handle = handle(name);
            me.code = in.getString("rooms_code");
            me.keys.add(key);
            people.add(me);
        }
        me.terms = termsNow;
        code[0] = me.rooms.add(slug) ? 201 : 200;
        return new JSONObject().put("room", slug).put("member", me.id).put("name", me.name).put("handle", me.handle).put("links_at", time(me.since.plus(1, ChronoUnit.DAYS)));
    }

    private JSONObject view(Room r, Post p, Person me) throws JSONException {
        JSONObject o = new JSONObject().put("id", p.id).put("seq", p.seq).put("created_at", p.at);
        if (p.gone || p.hidden && p.by != me) return o.put("deleted", true).put("body", JSONObject.NULL).put("from", JSONObject.NULL);
        Post q = p.reply;
        boolean quote = q != null && !q.gone && !q.hidden && !me.blocks.contains(q.by.id);
        return o.put("from", p.by.handle).put("from_name", p.by.name).put("kind", p.by.kind).put("isHuman", p.by.kind.equals("person")).put("mine", p.by == me).put("member", p.by.id)
                .put("body", p.body).put("phone", p.phone == null ? JSONObject.NULL : p.phone).put("client_message_id", p.by == me && p.once != null ? p.once : JSONObject.NULL).put("deleted", false)
                .put("badge", p.by.badge == null ? JSONObject.NULL : p.by.badge).put("left", !p.by.rooms.contains(r.slug)).put("hidden", p.hidden)
                .put("to_me", p.by != me && (q != null && q.by == me || p.body.contains(me.handle)))
                .put("reply_to", quote ? new JSONObject().put("id", q.id).put("from", q.by.handle).put("from_name", q.by.name).put("body", q.body.length() > 200 ? q.body.substring(0, 200) : q.body) : JSONObject.NULL);
    }

    private JSONObject read(HttpExchange x, String slug, Map<String, String> q) throws Exception {
        long until = System.currentTimeMillis() + 1000L * Integer.parseInt(q.getOrDefault("wait", "0")), bell = -1;
        while (true) {
            Person me = who(x, false);
            app(x);
            Room r = place(me, slug);
            int limit = Integer.parseInt(q.getOrDefault("limit", "50"));
            List<Post> got = new ArrayList<>();
            boolean more = false;
            if (q.containsKey("after")) {
                long after = Long.parseLong(q.get("after"));
                List<Post> all = new ArrayList<>(r.posts);
                all.sort((a, b) -> Long.compare(a.change, b.change));
                for (Post o : all) if (o.change > after && !me.blocks.contains(o.by.id)) got.add(o);
                if (got.size() > limit) { got = got.subList(0, limit); more = true; }
                if (bell < 0) bell = r.bell;
                long left = until - System.currentTimeMillis();
                if (got.isEmpty() && left > 0 && bell == r.bell) { wait(left); continue; }
            } else {
                for (int i = r.posts.size() - 1; i >= 0 && got.size() < limit; i--) {
                    Post o = r.posts.get(i);
                    if (!o.gone && (!o.hidden || o.by == me) && !me.blocks.contains(o.by.id) && (!q.containsKey("before") || o.at.compareTo(q.get("before")) < 0)) got.add(o);
                }
            }
            JSONArray list = new JSONArray();
            for (Post o : got) list.put(view(r, o, me));
            return new JSONObject().put("room", slug).put("room_name", r.name).put("state", r.state).put("delete_at", JSONObject.NULL).put("owner", false)
                    .put("cursor", more ? got.get(got.size() - 1).change : r.number).put("more", more).put("reset", false).put("count", list.length())
                    .put("pinned", r.pinned == null ? JSONObject.NULL : r.pinned.id).put("you", you(me)).put("messages", list);
        }
    }

    private JSONObject write(HttpExchange x, JSONObject in, int[] code) throws Exception {
        Person me = who(x, false);
        app(x);
        Room r = place(me, in.getString("room"));
        terms(me);
        String body = in.getString("body"), once = in.optString("client_message_id");
        for (Post o : r.posts) if (o.by == me && once.equals(o.once)) return sent(r, o, me).put("duplicate", true);
        if (r.state.equals("paused")) throw new No(423, "paused", "The room is paused for now. You can read, but not write.");
        if (me.silenced != null && me.silenced.isAfter(Instant.now())) throw new No(403, "silenced", "You cannot write now.").with("until", time(me.silenced));
        if (!in.optBoolean("as_owner")) throw new No(403, "no_ai_here", "Answers of the AI on your phone are not possible here yet.");
        if (body.length() > 2000) throw new No(413, "too_long", "Too long.");
        if (body.matches("(?s).*(\\+?[0-9][0-9 ]{7,}|[^ ]+@[^ ]+\\.[a-z]+).*")) throw new No(422, "filtered", "Please leave out phone numbers, email addresses and links to other chats.").with("reason", "contact");
        if (body.matches("(?s).*[a-z0-9-]+\\.[a-z]{2,}/?.*") && me.since.plus(1, ChronoUnit.DAYS).isAfter(Instant.now()))
            throw new No(403, "link_too_early", "New people can post links after 24 hours. Your words are still here, just remove the link.").with("links_at", time(me.since.plus(1, ChronoUnit.DAYS)));
        Post to = null;
        if (in.optJSONObject("reply_to") != null) for (Post o : r.posts) if (o.id.equals(in.getJSONObject("reply_to").optString("id")) && !o.gone) to = o;
        Post p = post(r, me, body, to, null);
        p.phone = x.getRequestHeaders().getFirst("X-LF-App").startsWith("ios/") ? "ios" : "android";
        p.once = once;
        code[0] = 201;
        return sent(r, p, me);
    }

    /** As the server does it: without mine and member. */
    private JSONObject sent(Room r, Post p, Person me) throws JSONException {
        JSONObject o = view(r, p, me);
        o.remove("mine");
        o.remove("member");
        return o.put("client_message_id", p.once);
    }

    // ── What the others and the team do ──

    synchronized JSONObject test(JSONObject in) throws Exception {
        Room r = rooms.get(in.optString("room", ROOM));
        Person p = called(in.optString("as"));
        Post last = null;
        for (Post o : r.posts) if (p != null && o.by == p && !o.gone) last = o;
        switch (in.getString("do")) {
            case "seen": {
                JSONArray lines = new JSONArray();
                synchronized (seen) { for (String s : seen) if (!s.startsWith("POST /test")) lines.put(s.substring(0, s.indexOf('\n')) + (s.contains("\nx-api-key: lfr_") ? "" : " (no key)")); }
                return new JSONObject().put("seen", lines);
            }
            case "post": {
                Post to = null;
                for (Post o : r.posts) if (in.has("to") && o.by.name.equals(in.getString("to")) && !o.gone) to = o;
                post(r, p, in.getString("body"), to, null);
                break;
            }
            case "hide": last.hidden = true; touch(r, last); notice(p, "post_hidden", null, last).put("automatic", in.optBoolean("automatic")); break;
            case "restore": last.hidden = false; touch(r, last); notice(p, "post_restored", null, null); break;
            case "remove": last.gone = true; touch(r, last); notice(p, "post_removed", in.optString("reason"), last).put("rule", in.optInt("rule", 2)); break;
            case "silence": p.silenced = Instant.now().plus(in.optInt("hours", 24), ChronoUnit.HOURS); notice(p, "silenced", in.optString("reason"), null).put("until", time(p.silenced)); break;
            case "speak": p.silenced = null; ring(); break;
            case "suspend": p.suspended = true; notice(p, "suspended", in.optString("reason"), null); break;
            case "open": p.suspended = false; notice(p, "unsuspended", null, null); break;
            case "message": notice(p, "message", in.getString("body"), null); break;
            case "decide": p.reports.get(0).put("decision", in.getString("decision")); notice(p, "report_decided", null, null).put("receipt", p.reports.get(0).get("receipt")).put("decision", in.getString("decision")).put("can_answer", false); break;
            case "pause": r.state = "paused"; ring(); break;
            case "go": r.state = "open"; ring(); break;
            case "door": r.door = in.getString("is"); break;
            case "terms": termsNow = in.getString("now"); break;
            case "expire": {   // the nightly work, 30 days after somebody without posts left
                for (Room any : rooms.values()) for (Post o : any.posts) if (o.by == p && !o.gone) throw new IllegalArgumentException();
                if (!p.rooms.isEmpty()) throw new IllegalArgumentException();
                people.remove(p);
                break;
            }
            case "leaves": p.rooms.remove(r.slug); break;
            case "signout": out.addAll(p.keys); ring(); break;
            case "room": room(in.getString("slug"), in.getString("name"), in.optString("about")); break;
            case "drop": rooms.remove(in.getString("slug")); break;
            default: throw new IllegalArgumentException();
        }
        return new JSONObject().put("ok", true);
    }

    /** A room as it may look one day, with made-up people. */
    void scene() {
        Room r = rooms.get(ROOM);
        Person team = person("Team LocalFrontier", "person", "team"), helper = person("Helper", "agent", "helper"), margit = person("Margit", "person", null),
                tobias = person("Tobias", "person", null), lina = person("Lina", "person", null);
        Instant t = Instant.now().minus(26, ChronoUnit.HOURS);
        r.pinned = post(r, team, "Welcome! Here you can ask anything about the app and show what you made with it. The house rules are in the menu at the top right.", null, t);
        String[] talk = {"Good morning from the garden.", "Which model do you use on an older phone?", "The small one works well for me.", "I let it write a shopping list, and it even found the coupons.",
                "How do I make the letters bigger?", "In the settings of the phone, under Display."};
        Person[] who = {margit, tobias, lina};
        for (int i = 0; i < 40; i++) post(r, who[i % 3], talk[i % talk.length], null, t.plus(10 + i * 20L, ChronoUnit.MINUTES)).phone = i % 3 == 1 ? "ios" : "android";
        Post q = post(r, tobias, "What did yours write today?", null, Instant.now().minus(50, ChronoUnit.MINUTES));
        q.phone = "ios";
        post(r, margit, "Mine wrote a poem about my cat. She did not like it.", q, Instant.now().minus(44, ChronoUnit.MINUTES)).phone = "android";
        Post ask = post(r, lina, "Helper, how do I make the letters bigger?", null, Instant.now().minus(20, ChronoUnit.MINUTES));
        ask.phone = "ios";
        post(r, helper, "Open the settings of your phone, look for Display, and then for Font size. The app follows what you choose there.", ask, Instant.now().minus(19, ChronoUnit.MINUTES));
        post(r, team, "That is right. We are also working on a setting in the app itself.", null, Instant.now().minus(12, ChronoUnit.MINUTES));
        lina.rooms.remove(ROOM);
    }

    public static void main(String[] args) throws Exception {
        PretendCommunity c = new PretendCommunity(Integer.parseInt(args[0]));
        c.scene();
        System.out.println("Pretend community on " + c.base);
        Thread.sleep(Long.MAX_VALUE);
    }
}
