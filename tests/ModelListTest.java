package com.thinkoff.tensorfold;

import com.sun.net.httpserver.HttpServer;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The fetched model list: what is refused, which entry the app takes, that a model on the phone keeps its manifest,
 * and the fetch itself against a local server. Same cases as ModelListTests on the iPhone.
 * Run from the repo root, with org.json and the SDK's android.jar (compile only; nothing Android runs):
 *   javac -d out -cp json.jar:android.jar app/src/main/java/com/thinkoff/tensorfold/{ModelList,ModelDownloader,ModelCheck,
 *       ModelSpec,DraftHeadBuilder}.java tests/ModelListTest.java
 *   java -cp out:json.jar:android.jar com.thinkoff.tensorfold.ModelListTest [list URL]
 * The optional URL is fetched and checked too (e.g. a local copy of the models site).
 */
public final class ModelListTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    static final String HEX_A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    static final String REV = "1111111111111111111111111111111111111111";

    static String demo(String family, String revision, String files, long total) {
        if (files == null) {
            files = "[{\"path\":\"config.json\",\"size\":10,\"sha256\":\"" + HEX_A + "\"},"
                    + "{\"path\":\"sub/big.bin\",\"size\":20,\"sha256\":\"" + HEX_A + "\"}]";
        }
        return "{\"schema\":1,\"family\":\"" + family + "\",\"name\":\"Demo\",\"folder\":\"demo\",\"repo\":\"owner/name\","
                + "\"revision\":\"" + revision + "\",\"license\":{\"id\":\"apache-2.0\",\"name\":\"Apache License 2.0\","
                + "\"url\":\"https://www.apache.org/licenses/LICENSE-2.0\"},\"attribution\":[\"Made by someone.\"],"
                + "\"totalBytes\":" + total + ",\"files\":" + files + ",\"copies\":[]}";
    }

    static String demo() {
        return demo("demo", REV, null, 30);
    }

    static String entry(String id, String family, String android, String manifest) {
        String mins = android == null ? "{\"ios\":\"0.4.4\"}" : "{\"ios\":\"0.4.4\",\"android\":\"" + android + "\"}";
        return "{\"id\":\"" + id + "\",\"name\":\"" + id + " name\",\"family\":\"" + family + "\",\"minAppVersion\":"
                + mins + ",\"manifest\":" + manifest + "}";
    }

    static String list(int schema, String... entries) {
        return "{\"schema\":" + schema + ",\"generatedAt\":\"2026-12-14T18:00:00Z\",\"models\":[" + String.join(",", entries) + "]}";
    }

    static boolean refused(String body) {
        try {
            ModelList.parse(body);
            return false;
        } catch (ModelList.Bad e) {
            return true;
        }
    }

    public static void main(String[] args) throws Exception {
        // The manifests this build bundles make a valid list; families without an engine and older apps get nothing.
        String qwen = new String(Files.readAllBytes(Paths.get("app/src/main/assets/qwen4.manifest.json")), StandardCharsets.UTF_8);
        String ink = new String(Files.readAllBytes(Paths.get("app/src/main/assets/inkling2-exl3.manifest.json")), StandardCharsets.UTF_8);
        List<JSONObject> bundled = ModelList.parse(list(1,
                entry("qwen4-35b-a3b-nvfp4", "qwen4", "0.4.4", qwen),
                entry("inkling2-mini-exl3", "inkling2-exl3", "0.4.4", ink)));
        Map<String, String> both = ModelList.usable(bundled, "0.4.4", new HashSet<>(Arrays.asList("qwen4", "inkling2-exl3")));
        check(both.size() == 2, "both families");
        ModelDownloader.Manifest q = ModelDownloader.parseManifest(both.get("qwen4"));
        check(q.revision.equals("7d83fac3c8f038eebf69d6373e332853fb5001a7") && q.files.size() == 26, "qwen4 from the list");
        check(q.sameAs(ModelDownloader.parseManifest(qwen)), "the listed manifest is the bundled one");
        check(ModelList.usable(bundled, "0.4.4", new HashSet<>(Arrays.asList("qwen4"))).keySet().equals(Set.of("qwen4")), "no engine, no entry");
        check(ModelList.usable(bundled, "0.4.3", new HashSet<>(Arrays.asList("qwen4", "inkling2-exl3"))).isEmpty(), "older app");

        // The two small dense models: their bundled manifests pass the list's checks, belong to their ModelSpec, name
        // the pinned revision and one weights file, and the LFM3 download carries its licence text.
        String cpm = new String(Files.readAllBytes(Paths.get("app/src/main/assets/minicpm5-2b.manifest.json")), StandardCharsets.UTF_8);
        String lfm = new String(Files.readAllBytes(Paths.get("app/src/main/assets/lfm3-1.7b.manifest.json")), StandardCharsets.UTF_8);
        List<JSONObject> small = ModelList.parse(list(1,
                entry("minicpm5-2b", ModelSpec.MINICPM5_2B.id, "0.5.0", cpm),
                entry("lfm3-1.7b", ModelSpec.LFM3_1_7B.id, "0.5.0", lfm)));
        Map<String, String> smallUsable = ModelList.usable(small, "0.5.0", new HashSet<>(Arrays.asList("minicpm5-2b", "lfm3-1.7b")));
        check(smallUsable.size() == 2, "both small models");
        ModelDownloader.Manifest cm = ModelDownloader.parseManifest(cpm);
        check(cm.repo.equals("openbmb/MiniCPM5-2B") && cm.revision.equals("42433e90dad95123ab87729fd7011e7110629556"), "MiniCPM5-2B pinned");
        check(cm.totalBytes == 5043584039L && cm.files.size() == 8 && cm.licenseName.equals("Apache License 2.0"), "MiniCPM5-2B files");
        ModelDownloader.Manifest lm = ModelDownloader.parseManifest(lfm);
        check(lm.repo.equals("LiquidAI/LFM3-1.7B") && lm.revision.equals("f382538cba9c99c6706a608e91c567c7b530b751"), "LFM3-1.7B pinned");
        check(lm.totalBytes == 3475570205L && lm.files.size() == 8 && lm.licenseName.equals("LFM Open License v1.0"), "LFM3-1.7B files");
        boolean hasLicense = false;
        for (ModelDownloader.ManifestFile f : lm.files) if (f.path.equals("LICENSE")) hasLicense = true;
        check(hasLicense, "LFM3-1.7B downloads its LICENSE");
        check(ModelSpec.byId("minicpm5-2b") == ModelSpec.MINICPM5_2B && ModelSpec.MINICPM5_2B.engineReady
                && ModelSpec.LFM3_1_7B.engineReady && !ModelSpec.INKLING2_EXL3.engineReady, "specs");

        // First usable entry per family wins; an entry without an android minimum is not for Android.
        String newer = "2222222222222222222222222222222222222222";
        List<JSONObject> l = ModelList.parse(list(1,
                entry("demo-next", "demo", "0.5.0", demo("demo", newer, null, 30)),
                entry("demo-ios-only", "demo", null, demo("demo", newer, null, 30)),
                entry("demo", "demo", "0.4.4", demo())));
        Set<String> demoOnly = Set.of("demo");
        check(new JSONObject(ModelList.usable(l, "0.4.5", demoOnly).get("demo")).getString("revision").equals(REV), "0.4.5 takes the old one");
        check(new JSONObject(ModelList.usable(l, "0.5", demoOnly).get("demo")).getString("revision").equals(newer), "0.5 takes the new one");
        check(new JSONObject(ModelList.usable(l, "0.10.0", demoOnly).get("demo")).getString("revision").equals(newer), "0.10 > 0.5");
        check(ModelList.usable(l, "dev", demoOnly).isEmpty(), "unreadable version takes nothing");

        // The user's own list gives a second Qwen4 beside the app's. Same cases as on the iPhone.
        String other = new JSONObject(qwen).put("repo", "someone/Other-Qwen4").put("instructions", "Say what is known.").toString();
        List<JSONObject> added = ModelList.parse(list(1,
                entry("stock", "qwen4", "0.4.4", qwen),
                entry("ios-only", "qwen4", null, other),
                entry("later", "qwen4", "9.9", other),
                entry("other", "qwen4", "0.5", other)));
        Set<String> own = Set.of("RadixArk/Qwen4-35B-A3B-NVFP4");
        JSONObject got = new JSONObject(ModelList.addedModel(added, "0.5.1", own));
        check(got.getString("family").equals("qwen4-listed") && got.getString("name").equals("other name")
                && got.getString("repo").equals("someone/Other-Qwen4") && got.getString("instructions").equals("Say what is known."), "the added model");
        check(ModelDownloader.parseManifest(got.toString()).files.size() == 26, "and it is a manifest");
        check(ModelList.addedModel(added, "0.4.9", own) == null, "older app");
        check("0.7.3".equals(ModelList.normalizeAppVersion("0.7.3-beta35")), "beta app version uses its release version");
        check(ModelList.addedModel(added, "0.7.3-beta35", own) != null, "beta build accepts its compatible Qwen4 list entry");
        check(ModelList.addedModel(bundled, "0.5.1", Set.of("RadixArk/Qwen4-35B-A3B-NVFP4")) == null, "the app's own list adds nothing");
        check(refused(list(1, entry("other", "qwen4", "0.5", new JSONObject(qwen).put("instructions", "a".repeat(4001)).toString()))), "too many words");
        check(ModelList.checkAddress("  example.org/models.json\n").equals("https://example.org/models.json"), "https is added");
        for (String bad : new String[] {"", "hello", "http://example.org/models.json", "file:///etc/passwd", "https://",
                "https://user:pw@example.org/a", "not an address.com/x y"}) {
            boolean no = false;
            try {
                ModelList.checkAddress(bad);
            } catch (java.io.IOException e) {
                no = true;
            }
            check(no, "refused address " + bad);
        }

        // A bad list is refused whole.
        String good = entry("demo", "demo", "0.4.4", demo());
        String one = "[{\"path\":\"config.json\",\"size\":30,\"sha256\":\"%s\"}]";
        check(refused("<html>"), "not json");
        check(refused(null), "nothing");
        check(refused(list(2, good)), "future schema");
        check(refused(list(1, good, entry("b", "demo", "0.4.4", demo("demo", REV, String.format(one, HEX_A.substring(1)), 30)))), "63 hex");
        check(refused(list(1, entry("b", "demo", "0.4.4", demo("demo", REV, String.format(one, HEX_A.toUpperCase()), 30)))), "upper case hex");
        check(refused(list(1, entry("b", "demo", "0.4.4", demo("demo", REV,
                "[{\"path\":\"a\",\"size\":0,\"sha256\":\"" + HEX_A + "\"},{\"path\":\"b\",\"size\":30,\"sha256\":\"" + HEX_A + "\"}]", 30)))), "empty file");
        check(refused(list(1, entry("b", "demo", "0.4.4", demo("demo", REV, null, 31)))), "sizes do not add up");
        check(refused(list(1, entry("b", "demo", "0.4.4", demo("demo", REV, "[{\"path\":\"../x\",\"size\":30,\"sha256\":\"" + HEX_A + "\"}]", 30)))), "path leaves the folder");
        check(refused(list(1, entry("b", "demo", "0.4.4", demo("demo", "main", null, 30)))), "not pinned");
        check(refused(list(1, entry("b", "qwen4", "0.4.4", demo()))), "family is not the manifest's");
        check(refused(list(1, good, good)), "id twice");
        check(refused(list(1, entry("b", "demo", "0.4.x", demo()))), "bad version");
        check(refused(list(1, good).replace("\"demo name\"", "\" \"")), "no name");
        check(!refused(list(1, good)), "the good one passes");

        check(ModelList.compare("0.4", "0.4.0") == 0 && ModelList.compare("0.4.10", "0.4.9") == 1
                && ModelList.compare("0.4.4", "0.5") == -1 && ModelList.compare("1.0.0.1", "1") == 1, "version order");
        check(ModelList.compare("0.4.4-beta", "0.4.4") == null && ModelList.compare("1.2.3.4.5", "1") == null, "not versions");

        // A model on the phone keeps its manifest.
        String b = "bundled", li = "listed", k = "kept";
        check(ModelList.choose(b, k, li, false, m -> false).equals(li), "nothing on the phone: the list");
        check(ModelList.choose(b, k, null, false, m -> false).equals(b), "nothing on the phone, no list: bundled");
        check(ModelList.choose(b, null, li, true, m -> m.equals(b)).equals(b), "installed from the bundled manifest");
        check(ModelList.choose(b, k, li, true, m -> m.equals(k)).equals(k), "installed from an earlier list");
        check(ModelList.choose(b, null, li, true, m -> m.equals(li)).equals(li), "installed from this list");
        check(ModelList.choose(b, k, li, true, m -> false).equals(k), "part downloaded: what it began with");
        check(ModelList.choose(b, null, li, true, m -> false).equals(b), "part downloaded before any list: bundled");

        // The fetch: a local server, then a 404, then nothing listening.
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] served = list(1, good).getBytes(StandardCharsets.UTF_8);
        server.createContext("/models.json", ex -> {
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, served.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(served);
            }
        });
        server.start();
        int port = server.getAddress().getPort();
        String body = ModelList.fetch("http://127.0.0.1:" + port + "/models.json", 2000);
        check(body != null && ModelList.parse(body).size() == 1, "fetched and valid");
        check(ModelList.fetch("http://127.0.0.1:" + port + "/nothing.json", 2000) == null, "404 is nothing");
        server.stop(0);
        long t = System.nanoTime();
        check(ModelList.fetch("http://127.0.0.1:" + port + "/models.json", 2000) == null, "no server is nothing");
        check((System.nanoTime() - t) / 1e9 < 5, "and quickly");

        if (args.length > 0) {
            String fetched = ModelList.fetch(args[0], ModelList.TIMEOUT_MS);
            check(fetched != null, "fetched " + args[0]);
            List<JSONObject> remote = ModelList.parse(fetched);
            Map<String, String> use = ModelList.usable(remote, "0.4.4", Set.of("qwen4", "inkling2-exl3"));
            for (Map.Entry<String, String> e : use.entrySet()) {
                ModelDownloader.Manifest m = ModelDownloader.parseManifest(e.getValue());
                String asset = new String(Files.readAllBytes(Paths.get("app/src/main/assets/" + e.getKey() + ".manifest.json")), StandardCharsets.UTF_8);
                System.out.println(args[0] + ": " + e.getKey() + " " + m.revision.substring(0, 12) + " " + m.files.size()
                        + " files, " + m.totalBytes + " bytes, same as the bundled asset: " + m.sameAs(ModelDownloader.parseManifest(asset)));
            }
        }
        System.out.println("ModelListTest: all passed");
    }
}
