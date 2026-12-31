package com.thinkoff.tensorfold;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

/** Every call of the community against a small server in this test, with the interface's own examples as answers. */
public final class HostedApiTest {
    private static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    static final String KEY = HostedCore.phoneKey(new java.security.SecureRandom()), APP = HostedApi.appHeader(85);

    /** The computer's Java knows no PATCH; Android's does. Only the tests need this. */
    static class Api extends HostedApi {
        Api(String base, String key) { super(base, key, APP); }
        @Override void method(HttpURLConnection c, String method) throws java.io.IOException {
            if (!method.equals("PATCH")) { super.method(c, method); return; }
            try {
                Field f = HttpURLConnection.class.getDeclaredField("method");
                f.setAccessible(true);
                f.set(c, method);
            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        }
    }

    // ── The server: one scripted answer for each request ──
    static byte[] next;
    static long holdMs;
    static volatile int asked;
    static volatile String line, body;
    static volatile Map<String, String> headers = new TreeMap<>();

    static void serve(ServerSocket server) {
        while (!server.isClosed()) {
            try {
                Socket s = server.accept();
                new Thread(() -> { try { one(s); } catch (Exception ignored) { } }).start();
            } catch (Exception e) { return; }
        }
    }

    static void one(Socket s) throws Exception {
        try (Socket at = s) {
            InputStream in = at.getInputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            while (!head.toString("UTF-8").endsWith("\r\n\r\n")) {
                int b = in.read();
                if (b < 0) return;
                head.write(b);
            }
            String[] lines = head.toString("UTF-8").split("\r\n");
            Map<String, String> h = new TreeMap<>();
            for (int i = 1; i < lines.length; i++) h.put(lines[i].substring(0, lines[i].indexOf(':')).toLowerCase(Locale.ROOT), lines[i].substring(lines[i].indexOf(':') + 1).trim());
            byte[] b = in.readNBytes(Integer.parseInt(h.getOrDefault("content-length", "0")));
            line = lines[0];
            headers = h;
            body = new String(b, StandardCharsets.UTF_8);
            asked++;
            if (holdMs > 0) Thread.sleep(holdMs);
            OutputStream out = at.getOutputStream();
            out.write(next);
            out.flush();
        }
    }

    static byte[] http(String status, String more, byte[] body) {
        byte[] head = ("HTTP/1.1 " + status + "\r\nConnection: close\r\n" + more + "\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] all = Arrays.copyOf(head, head.length + body.length);
        System.arraycopy(body, 0, all, head.length, body.length);
        return all;
    }

    static void json(int status, String text) {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        next = http(status + " X", "Content-Type: application/json\r\nContent-Length: " + b.length + "\r\n", b);
    }

    static byte[] gzip(String s) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(o)) { z.write(s.getBytes(StandardCharsets.UTF_8)); }
        return o.toByteArray();
    }

    interface Try { void run() throws HostedApi.Problem; }

    static HostedApi.Problem problem(Try t) {
        try { t.run(); } catch (HostedApi.Problem p) { return p; }
        throw new AssertionError("a refusal was expected: " + line);
    }

    static void sent(String want, String wantBody) {
        check(line.equals(want + " HTTP/1.1"), want + " / " + line);
        if (wantBody == null) check(body.isEmpty() || body.equals("{}"), want + " sends nothing: " + body);
        else check(new JSONObject(body).similar(new JSONObject(wantBody)), want + ": " + body);
        check(KEY.equals(headers.get("x-api-key")) && !line.contains(KEY) && !body.contains(KEY), want + ": the key is in its header and nowhere else");
        check(APP.equals(headers.get("x-lf-app")), want + ": says which app it is");
    }

    static final String YOU = "{\"links_at\":\"2027-01-11T18:04:05.123Z\",\"silenced_until\":null,\"notices\":2}";
    static final String ACCOUNT = "{\"name\":\"Anna\",\"handle\":\"@anna_k3f9\",\"terms\":\"2027-01\",\"terms_now\":\"2027-02\",\"suspended\":false,\"silenced_until\":null,\"notices\":1,"
            + "\"blocked\":[{\"id\":\"m1\",\"name\":\"Tobias\"}]}";
    static final String ANSWER = "{\"room\":\"r-abcdefgh2345\",\"room_name\":\"LocalFrontier community\",\"state\":\"open\",\"delete_at\":null,\"owner\":false,\"cursor\":214,\"more\":false,\"reset\":false,\"count\":1,"
            + "\"pinned\":\"p1\",\"you\":" + YOU + ",\"messages\":[{\"id\":\"u1\",\"seq\":213,\"from\":\"@margit_r223\",\"from_name\":\"Margit\",\"kind\":\"person\",\"isHuman\":true,\"mine\":false,"
            + "\"member\":\"m2\",\"body\":\"Hello \u00e4\ud83d\ude00\",\"created_at\":\"2027-01-10T18:04:05.123Z\",\"client_message_id\":null,\"deleted\":false,\"badge\":null,\"left\":true,\"hidden\":false,"
            + "\"to_me\":true,\"reply_to\":{\"id\":\"u0\",\"from\":\"@anna_k3f9\",\"from_name\":\"Anna\",\"body\":\"What did yours write?\"},\"reactions\":{\"new\":1}}]}";
    static final String PUBLIC = "{\"rooms\":[{\"slug\":\"r-abcdefgh2345\",\"name\":\"LocalFrontier community\",\"about\":\"One room.\",\"door\":\"open\",\"state\":\"open\"}],\"count\":1,\"terms_now\":\"2027-01\","
            + "\"min_age\":16,\"max_chars\":2000,\"links\":{\"rules\":\"https://x/rules\",\"terms\":\"https://x/terms\",\"privacy\":\"https://x/privacy\"}}";
    static final String NOTICE = "{\"id\":\"n1\",\"kind\":\"post_removed\",\"at\":\"2027-01-12T08:50:00.000Z\",\"read\":false,\"automatic\":false,\"rule\":2,\"reason\":\"It had a number.\","
            + "\"post\":{\"body\":\"Call Margit\",\"created_at\":\"2027-01-12T08:10:00.000Z\"},\"until\":null,\"receipt\":null,\"decision\":null,\"can_answer\":true,"
            + "\"answers\":[{\"from\":\"you\",\"body\":\"Sorry.\",\"at\":\"2027-01-12T08:55:00.000Z\"}]}";

    public static void main(String[] args) throws Exception {
        ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> serve(server));
        t.setDaemon(true);
        t.start();
        String base = "http://127.0.0.1:" + server.getLocalPort(), room = "r-abcdefgh2345";
        HostedApi api = new Api(base, KEY);
        check(APP.equals("android/85 community/1") && APP.matches("^(android|ios)/[0-9]{1,9} community/[0-9]{1,3}$"), "the header has the form the server wants");
        for (String wrong : new String[]{"", "lfr_key", "xfb_" + "0".repeat(64), KEY + "x"}) {
            boolean refused = false;
            try { new Api(base, wrong); } catch (IllegalArgumentException e) { refused = !e.getMessage().contains("xfb_"); }
            check(refused, "a key of another server cannot even be given to it");
        }

        // The list of public rooms: no key, though this phone has one.
        json(200, PUBLIC);
        HostedCore.PublicRooms all = api.publicRooms();
        check(line.equals("GET /api/v1/public HTTP/1.1") && !headers.containsKey("x-api-key") && APP.equals(headers.get("x-lf-app")), "the list is asked for without the key");
        check(all.rooms.size() == 1 && all.rooms.get(0).door.equals("open") && all.maxChars == 2000 && all.termsNow.equals("2027-01") && all.rules.endsWith("/rules"), "public rooms");

        json(201, "{\"room\":\"" + room + "\",\"member\":\"m9\",\"name\":\"Anna\",\"handle\":\"@anna_k3f9\",\"links_at\":\"2027-01-11T18:04:05.123Z\"}");
        check(api.joinPublic(room, "Anna", "2027-01", "code").handle.equals("@anna_k3f9"), "join");
        sent("POST /api/v1/public/" + room + "/join", "{\"platform\":\"android\",\"name\":\"Anna\",\"terms\":\"2027-01\",\"agreed\":true,\"rooms_code\":\"code\"}");
        check("LocalFrontier".equals(headers.get("user-agent")) && "gzip".equals(headers.get("accept-encoding")), "no phone model in the headers");
        api.joinPublic(room, null, null, null);
        sent("POST /api/v1/public/" + room + "/join", "{\"platform\":\"android\",\"agreed\":true}");

        json(200, ACCOUNT);
        HostedCore.Account me = api.account();
        check(me.blocked.get("m1").equals("Tobias") && me.notices == 1 && !me.suspended && me.silencedUntil.isEmpty(), "account");
        sent("GET /api/v1/account", null);
        api.acceptTerms("2027-02");
        sent("PATCH /api/v1/account", "{\"terms\":\"2027-02\"}");
        api.recover("abc");
        sent("POST /api/v1/account/recover", "{\"platform\":\"android\",\"code\":\"abc\"}");
        json(200, "{\"deleted\":true}");
        api.deleteAccount();
        sent("DELETE /api/v1/account", "{\"sure\":\"delete\"}");
        api.saveCode("abc", true);
        sent("PUT /api/v1/account/code", "{\"code\":\"abc\",\"only\":true}");
        api.deleteMessage(room, "u1");
        sent("DELETE /api/v1/rooms/" + room + "/messages/u1", null);

        json(200, "{\"rooms\":[{\"slug\":\"" + room + "\",\"name\":\"Community\",\"is_public\":true,\"role\":\"member\"},{\"slug\":\"r-b\",\"name\":\"Family\",\"is_public\":false}]}");
        check(api.rooms().size() == 2 && api.rooms().get(0).isPublic && !api.rooms().get(1).isPublic, "my rooms");
        sent("GET /api/v1/rooms", null);
        json(200, "{\"slug\":\"" + room + "\",\"name\":\"Community\",\"is_public\":true,\"door\":\"open\",\"you\":" + YOU + ",\"helper\":{\"member\":\"h1\",\"name\":\"Helper\",\"blocked\":true},\"pinned\":null}");
        HostedCore.Room one = api.room(room);
        check(one.helper.id.equals("h1") && one.helper.blocked && one.helper.ai() && one.helper.who().equals("Helper (AI)") && one.pinned == null && one.you.notices == 2, "one room");
        sent("GET /api/v1/rooms/" + room, null);

        json(200, ANSWER);
        HostedCore.Answer a = api.messages(room, -1, 25, null);
        HostedCore.Message m = a.messages.get(0);
        check(a.cursor == 214 && a.pinned.equals("p1") && a.you.notices == 2 && !a.paused() && m.body.equals("Hello \u00e4\ud83d\ude00") && m.clientId.isEmpty() && m.left && m.toMe && !m.hidden
                && m.badge.isEmpty() && m.reply.body.equals("What did yours write?") && m.reply.who(null).equals("Anna"), "posts");
        sent("GET /api/v1/rooms/" + room + "/messages?limit=30", null);
        api.messages(room, 214, 25, new HostedApi.Call());
        sent("GET /api/v1/rooms/" + room + "/messages?after=214&wait=25", null);
        api.messages(room, 214, 0, null);
        sent("GET /api/v1/rooms/" + room + "/messages?after=214&wait=0", null);
        api.newest(room);
        sent("GET /api/v1/rooms/" + room + "/messages?limit=1", null);
        api.older(room, "2027-01-10T18:04:05.123Z");
        sent("GET /api/v1/rooms/" + room + "/messages?before=2027-01-10T18%3A04%3A05.123Z&limit=30", null);

        json(201, "{\"id\":\"u9\",\"seq\":215,\"from\":\"@anna_k3f9\",\"from_name\":\"Anna\",\"body\":\"Hi\",\"client_message_id\":\"c\",\"reply_to\":null}");
        HostedCore.Message mine = api.post(room, "Hi", "c", null, "m9");
        check(mine.seq == 215 && mine.mine && mine.member.equals("m9") && mine.reply == null, "a post is this person's own, though the answer does not say it");
        sent("POST /api/v1/messages", "{\"room\":\"" + room + "\",\"body\":\"Hi\",\"client_message_id\":\"c\",\"as_owner\":true}");
        api.post(room, "Hi", "c", "u1", "m9");
        sent("POST /api/v1/messages", "{\"room\":\"" + room + "\",\"body\":\"Hi\",\"client_message_id\":\"c\",\"as_owner\":true,\"reply_to\":{\"id\":\"u1\"}}");
        json(200, "{\"filtered\":true,\"reason\":\"secret\"}");
        check(problem(() -> api.post(room, "x", "c", null, "m9")).is("filtered"), "a filtered message was not taken");

        json(200, "{\"members\":[{\"id\":\"m2\",\"name\":\"Margit\",\"handle\":\"@margit_r223\",\"kind\":\"person\",\"role\":\"member\",\"badge\":null,\"you\":false,\"blocked\":true,\"left\":false}],\"next\":\"n 1\"}");
        HostedCore.Members page = api.members(room, "");
        check(page.next.equals("n 1") && page.members.get(0).blocked && page.members.get(0).badge.isEmpty(), "members");
        sent("GET /api/v1/rooms/" + room + "/members?limit=50", null);
        api.members(room, page.next);
        sent("GET /api/v1/rooms/" + room + "/members?limit=50&after=n+1", null);
        json(200, "{\"id\":\"m2\",\"name\":\"Margit\",\"handle\":\"@margit_r223\",\"left\":true}");
        check(api.member(room, "m2").left, "one member");
        sent("GET /api/v1/rooms/" + room + "/members/m2", null);
        json(200, "{\"removed\":true}");
        api.leave(room);
        sent("DELETE /api/v1/rooms/" + room + "/members/me", null);
        api.block(room, "m2", true);
        sent("PUT /api/v1/rooms/" + room + "/blocks/m2", null);
        api.block(room, "m2", false);
        sent("DELETE /api/v1/rooms/" + room + "/blocks/m2", null);
        api.unblock("m2");
        sent("DELETE /api/v1/blocks/m2", null);

        json(201, "{\"receipt\":\"R-7KQ2M9AB\"}");
        check(api.report(room, "u1", "m2", "private", " ").equals("R-7KQ2M9AB"), "report");
        sent("POST /api/v1/reports", "{\"room\":\"" + room + "\",\"message\":\"u1\",\"reason\":\"private\"}");
        api.report(room, null, "m2", "other", "note ");
        sent("POST /api/v1/reports", "{\"room\":\"" + room + "\",\"member\":\"m2\",\"reason\":\"other\",\"note\":\"note\"}");
        json(200, "{\"reports\":[{\"receipt\":\"R-1\"}]}");
        check(api.reports().length() == 1, "own reports");

        json(200, "{\"now\":\"2027-01-12T09:00:00.000Z\",\"unread\":1,\"more\":true,\"suspended\":true,\"silenced_until\":null,\"notices\":[" + NOTICE + "]}");
        HostedCore.Notices got = api.notices("");
        HostedCore.Notice note = got.notices.get(0);
        check(got.unread == 1 && got.more && got.suspended && note.rule == 2 && note.post.equals("Call Margit") && note.canAnswer && note.answers.get(0)[1].equals("Sorry.") && note.decision.isEmpty(), "notices");
        sent("GET /api/v1/notices?limit=50", null);
        api.notices(note.at);
        sent("GET /api/v1/notices?limit=50&before=2027-01-12T08%3A50%3A00.000Z", null);
        json(200, "{\"unread\":0}");
        api.readNotices(got.now);
        sent("PUT /api/v1/notices/read", "{\"until\":\"2027-01-12T09:00:00.000Z\"}");
        json(201, NOTICE);
        api.answerNotice("n1", "Sorry", "o");
        sent("POST /api/v1/notices/n1/answers", "{\"body\":\"Sorry\",\"client_message_id\":\"o\"}");

        // Refusals: the server's own code, sentence and extra field.
        String[][] table = {{"403", "app_too_old"}, {"403", "not_here"}, {"403", "door_closed"}, {"409", "name_taken"}, {"409", "name_reserved"}, {"423", "paused"}, {"403", "silenced"}, {"403", "link_too_early"},
                {"422", "filtered"}, {"403", "no_ai_here"}, {"403", "team_stays"}, {"409", "answered"}, {"400", "invalid"}, {"401", "key"}, {"401", "signed_out"}, {"401", "code"}, {"403", "suspended"},
                {"404", "not_found"}, {"413", "too_long"}, {"428", "name_needed"}, {"428", "terms"}, {"429", "slow"}, {"503", "unavailable"}};
        for (String[] row : table) {
            json(Integer.parseInt(row[0]), "{\"error\":\"" + row[1] + "\",\"message\":\"Sentence.\",\"suggestion\":\"Anna K\",\"until\":null}");
            HostedApi.Problem p = problem(() -> api.post(room, "Hi", "c", null, ""));
            check(p.is(row[1]) && p.http == Integer.parseInt(row[0]) && p.getMessage().equals("Sentence.") && p.field("suggestion").equals("Anna K") && p.field("until").isEmpty(), row[1]);
            check(p.passing() == (row[1].equals("slow") || row[1].equals("unavailable")), row[1] + " may pass by itself or not");
        }
        next = http("429 X", "Retry-After: 17\r\nContent-Length: 33\r\n", "{\"error\":\"slow\",\"message\":\"Later\"}".substring(0, 33).getBytes(StandardCharsets.UTF_8));
        check(problem(api::rooms).retryAfter == 17, "Retry-After");
        next = http("404 X", "Content-Type: text/html\r\nContent-Length: 9\r\n", "not found".getBytes(StandardCharsets.UTF_8));
        HostedApi.Problem bare = problem(() -> api.messages(room, 1, 0, null));
        check(bare.is(HostedApi.Problem.ANSWER) && bare.passing(), "a proxy's 404 does not close the room");
        // The host in front of our server, when our server is not there: its "error" is an object, not one of our words.
        for (int status : new int[]{402, 404, 500, 503}) {
            json(status, "{\"error\": {\"code\": \"" + status + "\", \"message\": \"The deployment could not be found.\"}}");
            HostedApi.Problem host = problem(api::publicRooms);
            check(host.is(HostedApi.Problem.ANSWER) && host.http == status && host.passing() && CommunityText.nobodyThere(host), "the host's own " + status + " is no refusal of ours");
        }
        json(404, "{\"error\":\"not_found\",\"message\":\"No such room.\"}");
        check(problem(() -> api.messages(room, 1, 0, null)).is("not_found"), "our own 404 is one");
        json(200, "<html>");
        check(problem(api::rooms).is(HostedApi.Problem.ANSWER), "no JSON");
        json(200, "{\"messages\":[]}");
        check(problem(() -> api.messages(room, 1, 0, null)).is(HostedApi.Problem.ANSWER), "an answer without a cursor is none");
        int before = asked;
        next = http("302 X", "Location: " + base + "/elsewhere\r\nContent-Length: 0\r\n", new byte[0]);
        check(problem(api::rooms).is(HostedApi.Problem.ANSWER) && asked == before + 1, "a redirect is not followed, so the key goes nowhere else");

        // Whole answers only.
        byte[] z = gzip(ANSWER);
        next = http("200 X", "Content-Encoding: gzip\r\nContent-Length: " + z.length + "\r\n", z);
        check(api.messages(room, 1, 0, null).messages.size() == 1, "gzip");
        next = http("200 X", "Content-Encoding: gzip\r\nContent-Length: " + z.length + "\r\n", Arrays.copyOf(z, z.length - 20));
        check(problem(() -> api.messages(room, 1, 0, null)).is(HostedApi.Problem.OFFLINE), "gzip that breaks off");
        byte[] plain = ANSWER.getBytes(StandardCharsets.UTF_8);
        next = http("200 X", "Content-Length: " + (plain.length + 1) + "\r\n", plain);
        check(problem(() -> api.messages(room, 1, 0, null)).is(HostedApi.Problem.OFFLINE), "shorter than announced");
        StringBuilder big = new StringBuilder("{\"cursor\":1,\"messages\":[],\"x\":\"");
        for (int i = 0; i < 4_100_000; i++) big.append('a');
        z = gzip(big.append("\"}").toString());
        next = http("200 X", "Content-Encoding: gzip\r\nContent-Length: " + z.length + "\r\n", z);
        check(problem(() -> api.messages(room, 1, 0, null)).is(HostedApi.Problem.OFFLINE), "more than 4 MB is not read");

        // A waiting call ends when the room or the app leaves the screen.
        json(200, ANSWER);
        holdMs = 8000;
        HostedApi.Call call = new HostedApi.Call();
        new Thread(() -> { try { Thread.sleep(300); } catch (InterruptedException ignored) { } call.end(); }).start();
        long began = System.currentTimeMillis();
        check(problem(() -> api.messages(room, 1, 25, call)).is(HostedApi.Problem.OFFLINE) && System.currentTimeMillis() - began < 3000, "ended from outside");
        before = asked;
        check(problem(() -> api.messages(room, 1, 25, call)).is(HostedApi.Problem.OFFLINE) && asked == before, "and not begun again");
        server.close();
        check(problem(api::rooms).is(HostedApi.Problem.OFFLINE), "no server");
        System.out.println("HostedApiTest: " + n + " checks passed");
    }
}
