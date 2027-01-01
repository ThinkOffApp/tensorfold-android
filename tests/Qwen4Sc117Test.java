package com.thinkoff.tensorfold;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * The SC117 abliterated Qwen4 UD-GGUF variant (#29): URL recognition, tier choice, manifests and folders.
 * Run from the repo root:
 *   javac -d out -cp json.jar:android.jar app/src/main/java/com/thinkoff/tensorfold/Qwen4Sc117.java tests/Qwen4Sc117Test.java
 *   java -cp out:json.jar:android.jar com.thinkoff.tensorfold.Qwen4Sc117Test
 */
public final class Qwen4Sc117Test {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static String tier(String url) throws Exception {
        return Qwen4Sc117.tierForUrl(url);
    }

    private static boolean refused(String url) {
        try {
            Qwen4Sc117.tierForUrl(url);
            return false;
        } catch (java.io.IOException e) {
            return true;
        }
    }

    /** Same repo, revision, tier, total and files (path, size, sha256). */
    private static boolean sameFiles(JSONObject a, JSONObject b) {
        for (String k : new String[] {"repo", "revision", "tier", "folder", "name"}) {
            if (!a.optString(k).equals(b.optString(k))) return false;
        }
        if (a.optLong("totalBytes") != b.optLong("totalBytes")) return false;
        org.json.JSONArray fa = a.optJSONArray("files"), fb = b.optJSONArray("files");
        if (fa == null || fb == null || fa.length() != fb.length()) return false;
        for (int i = 0; i < fa.length(); i++) {
            JSONObject x = fa.optJSONObject(i), y = fb.optJSONObject(i);
            if (!x.optString("path").equals(y.optString("path")) || x.optLong("size") != y.optLong("size")
                    || !x.optString("sha256").equals(y.optString("sha256"))) return false;
        }
        return true;
    }

    public static void main(String[] args) throws Exception {
        String repo = "https://huggingface.co/SC117/Qwen4-35B-A3B-abliterated-UD-GGUF";
        check(Qwen4Sc117.DEFAULT_TIER.equals(tier(repo)), "repo URL uses the recommended tier");
        check(Qwen4Sc117.DEFAULT_TIER.equals(tier(repo + "/")), "trailing slash");
        check(Qwen4Sc117.DEFAULT_TIER.equals(tier("huggingface.co/SC117/Qwen4-35B-A3B-abliterated-UD-GGUF")), "no scheme");
        check(Qwen4Sc117.DEFAULT_TIER.equals(tier("  " + repo + "  ")), "spaces around");
        check(Qwen4Sc117.DEFAULT_TIER.equals(tier(repo + "/tree/main")), "tree main");
        check(Qwen4Sc117.DEFAULT_TIER.equals(tier("https://hf.co/SC117/Qwen4-35B-A3B-abliterated-UD-GGUF")), "hf.co");
        check("UD-Q4_K_M".equals(tier(repo + "/tree/main/UD-Q4_K_M")), "tier folder");
        check("UD-Q2_K_XL".equals(tier(repo + "/tree/main/UD-Q2_K_XL/")), "tier folder slash");
        check("UD-IQ3_S".equals(tier(repo + "/resolve/main/UD-IQ3_S/Qwen4-35B-A3B-abliterated-UD-IQ3_S-00001-of-00002.gguf")), "shard 1");
        check("UD-Q6_K".equals(tier(repo + "/blob/main/UD-Q6_K/Qwen4-35B-A3B-abliterated-UD-Q6_K-00002-of-00002.gguf?download=true")), "shard 2 blob");
        check("UD-Q8_K_XL".equals(tier(repo + "/resolve/" + Qwen4Sc117.REVISION + "/UD-Q8_K_XL/Qwen4-35B-A3B-abliterated-UD-Q8_K_XL-00001-of-00002.gguf")), "pinned revision");
        check(refused(repo + "/blob/main/mmproj-BF16.gguf"), "projector is not a tier");
        check(refused(repo + "/tree/main/mtp_patch"), "mtp_patch is not a tier");
        check(refused(repo + "/tree/main/UD-Q4_K_M/README.md"), "other file in a tier");

        check(tier("https://models.localfrontier.app/free.json") == null, "a model list is not this model");
        check(tier("https://huggingface.co/RadixArk/Qwen4-35B-A3B-NVFP4") == null, "base Qwen4 is not this model");
        check(tier("https://huggingface.co/ThinkOff/Qwen4-35B-A3B-Abliterated-NVFP4") == null, "NVFP4 abliterated is not this model");
        check(tier("https://example.com/SC117/Qwen4-35B-A3B-abliterated-UD-GGUF") == null, "other host");
        check(tier("") == null, "empty");
        check(tier(null) == null, "null");

        // Manifests: the bundled default equals the generated UD-Q4_K_M, every tier passes the list rules,
        // and sizes and hashes match the tier table asset.
        String bundled = new String(Files.readAllBytes(Paths.get("app/src/main/assets/qwen4-sc117.manifest.json")), StandardCharsets.UTF_8);
        check(sameFiles(new JSONObject(bundled), new JSONObject(Qwen4Sc117.manifestJson("UD-Q4_K_M"))), "bundled manifest is UD-Q4_K_M");
        JSONObject tiers = new JSONObject(new String(Files.readAllBytes(Paths.get("app/src/main/assets/qwen4-sc117.tiers.json")), StandardCharsets.UTF_8)).getJSONObject("tiers");
        check(tiers.length() == Qwen4Sc117.TIERS.length && Qwen4Sc117.TIERS.length == 12, "12 tiers");
        java.util.Set<String> folders = new java.util.HashSet<>();
        for (Object[] row : Qwen4Sc117.TIERS) {
            String t = (String) row[0];
            JSONObject m = new JSONObject(Qwen4Sc117.manifestJson(t));
            ModelList.checkManifest(m, t);
            check(sameFiles(m, tiers.getJSONObject(t)), t + " matches the tier asset");
            check(Qwen4Sc117.REPO.equals(m.getString("repo")), t + " repo");
            check(Qwen4Sc117.REVISION.equals(m.getString("revision")), t + " revision");
            ModelDownloader.Manifest parsed = ModelDownloader.parseManifest(m.toString());
            check(parsed.files.size() == 2, t + " two shards");
            check(parsed.files.get(0).path.startsWith(t + "/") && parsed.files.get(1).path.endsWith("00002-of-00002.gguf"), t + " shard paths");
            check(parsed.fileUrl(parsed.files.get(1)).equals("https://huggingface.co/" + Qwen4Sc117.REPO + "/resolve/"
                    + Qwen4Sc117.REVISION + "/" + t + "/Qwen4-35B-A3B-abliterated-" + t + "-00002-of-00002.gguf"), t + " download URL");
            folders.add(parsed.files.get(0).path.substring(0, parsed.files.get(0).path.indexOf('/')));
        }
        check(folders.size() == 12, "each tier has its own subfolder");

        // Folders: the variants never share a local folder.
        check(!ModelSpec.QWEN4_SC117.dirName.equals(ModelSpec.QWEN4.dirName), "not the base folder");
        check(!ModelSpec.QWEN4_SC117.dirName.equals(ModelSpec.QWEN4_ADDED.dirName), "not the listed folder");
        check(Qwen4Sc117.DIR.equals(ModelSpec.QWEN4_SC117.dirName), "folder name");
        java.util.Set<String> dirs = new java.util.HashSet<>();
        for (ModelSpec s : ModelSpec.all()) check(dirs.add(s.dirName), "folder used twice: " + s.dirName);
        check(!ModelSpec.QWEN4_SC117.isQwen4(), "GGUF variant is not run as the NVFP4 Qwen4");

        JSONObject base = new JSONObject(new String(Files.readAllBytes(Paths.get("app/src/main/assets/qwen4.manifest.json")), StandardCharsets.UTF_8));
        check("RadixArk/Qwen4-35B-A3B-NVFP4".equals(base.getString("repo")), "base Qwen4 config unchanged");
        check("model".equals(ModelSpec.QWEN4.dirName), "base folder unchanged");
        System.out.println("Qwen4Sc117Test: all passed (" + checks + " checks)");
    }
}
