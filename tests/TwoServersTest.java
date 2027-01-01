package com.thinkoff.tensorfold;

import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The person's own Rooms and the community at the same time: two servers on this computer, both used through the app's
 * own calls at once, and every request that arrives is looked at. No key ever reaches the other server, also not when a
 * wrong address or a wrong key is given on purpose.
 */
public final class TwoServersTest {
    private static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    interface Try { void run() throws Exception; }

    static void refused(Try t, String what) {
        try { t.run(); } catch (Exception e) { check(!String.valueOf(e.getMessage()).contains(HOME_KEY) && !String.valueOf(e.getMessage()).contains("lfr_"), "the refusal does not show a key"); return; }
        throw new AssertionError(what + " was possible");
    }

    static void guarded(Try t, String what) {
        try { t.run(); } catch (Exception e) { check("this is the address of the community".equals(e.getMessage()), what + ": " + e); return; }
        throw new AssertionError(what + " was possible");
    }

    static final String HOME_KEY = "xfb_" + "a1".repeat(32);

    public static void main(String[] args) throws Exception {
        // The person's own Rooms: answers everything, and once with a redirect to the community.
        List<String> home = Collections.synchronizedList(new ArrayList<>());
        boolean[] redirect = {false};
        HttpServer own = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 50);
        String ownBase = "http://127.0.0.1:" + own.getAddress().getPort();
        own.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> { Thread t = new Thread(r); t.setDaemon(true); return t; }));

        PretendCommunity c = new PretendCommunity(0);
        c.scene();
        System.setProperty("community", c.base);   // before BuildConfig is read for the first time
        check(BuildConfig.COMMUNITY_URL.equals(c.base), "the one setting");

        own.createContext("/", x -> {
            StringBuilder b = new StringBuilder(x.getRequestMethod() + " " + x.getRequestURI());
            x.getRequestHeaders().forEach((k, v) -> b.append("\n").append(k.toLowerCase(Locale.ROOT)).append(": ").append(v));
            b.append("\n\n").append(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            home.add(b.toString());
            byte[] out = "{\"rooms\":[],\"messages\":[],\"id\":\"m1\",\"from\":\"@anna\",\"url\":\"/f\"}".getBytes(StandardCharsets.UTF_8);
            if (redirect[0]) x.getResponseHeaders().set("Location", c.base + "/api/v1/rooms");
            x.sendResponseHeaders(redirect[0] ? 307 : 200, out.length);
            x.getResponseBody().write(out);
            x.close();
        });
        PretendCommunity.begin(own);

        String key = HostedCore.phoneKey(new SecureRandom()), room = PretendCommunity.ROOM;
        HostedApi api = new HostedApiTest.Api(BuildConfig.COMMUNITY_URL, key);
        String member = api.joinPublic(room, "Anna", "2027-01", HostedCore.returnCode(new SecureRandom())).member;
        File file = File.createTempFile("note", ".txt");
        Files.writeString(file.toPath(), "shopping list");

        // Both at once, for a while.
        List<Throwable> wrong = Collections.synchronizedList(new ArrayList<>());
        List<Thread> all = new ArrayList<>();
        for (int k = 0; k < 4; k++) {
            final int me = k;
            all.add(new Thread(() -> {
                try {
                    for (int i = 0; i < 40; i++) {
                        RoomsScreen.get(RoomTalkCore.messagesUrl(ownBase, "family"), HOME_KEY);
                        RoomsScreen.post(RoomTalkCore.postUrl(ownBase), HOME_KEY, "{\"room\":\"family\",\"body\":\"at home " + me + " " + i + "\"}");
                    }
                } catch (Throwable t) { wrong.add(t); }
            }));
            all.add(new Thread(() -> {
                try {
                    HostedApi mine = new HostedApiTest.Api(BuildConfig.COMMUNITY_URL, key);
                    for (int i = 0; i < 40; i++) {
                        mine.messages(room, 0, 0, null);
                        mine.post(room, "in the community " + (char) ('a' + me) + (char) ('a' + i % 26) + (i / 26), "o" + me + "-" + i, null, member);
                    }
                } catch (Throwable t) { wrong.add(t); }
            }));
        }
        for (Thread t : all) t.start();
        for (Thread t : all) t.join();
        check(wrong.isEmpty(), "both work at the same time: " + wrong);
        RoomAttach.upload(ownBase, HOME_KEY, item(file));
        api.publicRooms();
        api.account();
        api.rooms();
        api.notices("");
        api.report(room, null, member, "other", "");
        check(home.size() >= 321 && c.seen.size() >= 325, "both were used: " + home.size() + " and " + c.seen.size());

        // On purpose: the wrong address, the wrong key, a redirect.
        int homeBefore = home.size(), communityBefore = c.seen.size();
        refused(() -> RoomsScreen.get(c.base + "/api/v1/rooms", HOME_KEY), "the home key at our server");
        refused(() -> RoomsScreen.ask(c.base + "/api/v1/rooms", HOME_KEY), "the home key at our server");
        refused(() -> RoomsScreen.post(c.base + "/api/v1/messages", HOME_KEY, "{}"), "a post for home at our server");
        refused(() -> RoomsScreen.get(HostedCore.LIVE + "/api/v1/rooms", HOME_KEY), "the home key at our real server");
        refused(() -> RoomAttach.upload(c.base, HOME_KEY, item(file)), "a file for home at our server");
        // The same computer under every other way to write it. The words show that the guard refused, not the missing network.
        for (String at : new String[]{"http://rooms.localfrontier.app", "https://rooms.localfrontier.app:8443", "https://rooms.localfrontier.app/a b", "https://rooms.localfrontier.app."}) {
            guarded(() -> RoomsScreen.get(at + "/api/v1/rooms", HOME_KEY), "read " + at);
            guarded(() -> RoomsScreen.post(at + "/api/v1/messages", HOME_KEY, "{}"), "write " + at);
            guarded(() -> RoomAttach.upload(at, HOME_KEY, item(file)), "file " + at);
        }
        refused(() -> RoomsScreen.get(ownBase + "/api/v1/rooms", key), "our key at the home server");
        refused(() -> RoomsScreen.post(ownBase + "/api/v1/messages", key, "{}"), "our key at the home server");
        refused(() -> RoomAttach.upload(ownBase, key, item(file)), "our key with a file at the home server");
        refused(() -> new HostedApi(BuildConfig.COMMUNITY_URL, HOME_KEY, Object.class.getName()), "the home key for the community");
        check(home.size() == homeBefore && c.seen.size() == communityBefore, "nothing was sent in any of these");
        redirect[0] = true;
        refused(() -> RoomsScreen.get(ownBase + "/api/v1/rooms", HOME_KEY), "a redirect to our server");
        check(home.size() == homeBefore + 1 && c.seen.size() == communityBefore, "a redirect is not followed");

        for (String s : home) check(s.contains("x-api-key: [" + HOME_KEY + "]") && !s.contains("lfr_") && !s.contains(key) && !s.toLowerCase(Locale.ROOT).contains("x-lf-app") && !s.contains("in the community"), "nothing of the community at home");
        for (String s : c.seen) check(!s.contains("xfb_") && !s.contains(HOME_KEY) && s.contains("x-lf-app: android/85 community/1") && !s.contains("at home") && (s.contains("x-api-key: " + key) || s.startsWith("GET /api/v1/public\n")),
                "nothing of home in the community: " + s.split("\n")[0]);

        // In the code: neither side can read the other one's key.
        int files = 0;
        for (String dir : new String[]{"app/src/main/java", "app/src/group/java", "app/src/github/java", "app/src/play/java", "app/src/control/java"}) {
            File at = new File(dir + "/com/thinkoff/tensorfold");
            File[] list = at.listFiles((d, name) -> name.endsWith(".java"));
            if (list == null) continue;
            for (File f : list) {
                String s = Files.readString(f.toPath());
                files++;
                boolean community = f.getName().startsWith("Community") || f.getName().startsWith("Hosted");
                if (community) check(!s.contains("readKey") && !s.contains("agentKey") && !s.contains("RoomTalkStore.load") && !s.contains("RoomTalkStore.hasKey") && !s.contains("RoomTalkStore.server"), f.getName() + " does not touch the home key");
                else check(!s.contains("HostedStore.key") && !s.contains("HostedStore.code") && !s.contains("new HostedApi"), f.getName() + " does not touch the community's key");
                if (!community && s.contains("setRequestProperty(\"X-API-Key\"")) check(s.split("setRequestProperty\\(\"X-API-Key\"", -1).length <= s.split("HostedCore.homeOnly\\(", -1).length, f.getName() + ": every place that sends the home key asks homeOnly first");
            }
        }
        check(files > 100, "the code was looked at");
        file.delete();
        own.stop(0);
        c.stop();
        System.out.println("TwoServersTest: " + n + " checks passed");
    }

    private static RoomAttach.Item item(File f) {
        RoomAttach.Item i = new RoomAttach.Item();
        i.file = f;
        i.name = f.getName();
        i.mime = "text/plain";
        return i;
    }
}
