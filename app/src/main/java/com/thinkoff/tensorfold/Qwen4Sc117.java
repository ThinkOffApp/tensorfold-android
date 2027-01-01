package com.thinkoff.tensorfold;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * The SC117 abliterated Qwen4 UD-GGUF variant (#29): SC117/Qwen4-35B-A3B-abliterated-UD-GGUF at
 * bcecd41730a26cb047d276ed1597d60eeeff0214, a finetune of unsloth/Qwen4-35B-A3B-GGUF.
 *
 * It is a separate model beside the base Qwen4 (folder "model") and the Qwen4 from an added model list
 * (folder "model-listed"), with its own folder "model-sc117-qwen4-abliterated-ud". Each tier keeps its two
 * shards in its own tier subfolder, as in the repo.
 *
 * Settings > Model list address also takes the model URL. A repo, tree, blob or resolve link on
 * huggingface.co for this repo adds the variant and switches to it. A link that names a tier folder or a
 * shard picks that tier; otherwise the recommended UD-Q4_K_M is used.
 *
 * The files are GGUF. The phone engine in this build reads the NVFP4 safetensors Qwen4 checkpoint, so the
 * variant can be downloaded and checked, but not used for chat yet (see ChatActivity.checkModelFiles).
 */
final class Qwen4Sc117 {
    private Qwen4Sc117() {}

    static final String REPO = "SC117/Qwen4-35B-A3B-abliterated-UD-GGUF";
    static final String REVISION = "bcecd41730a26cb047d276ed1597d60eeeff0214";
    static final String DEFAULT_TIER = "UD-Q4_K_M";
    static final String DIR = "model-sc117-qwen4-abliterated-ud";

    private static final String PREFS = "tf.model";
    private static final String PREF_URL = "sc117_url";
    private static final String PREF_TIER = "sc117_tier";

    /** Tier, shard 1 size and SHA-256, shard 2 (PLE table) size and SHA-256. From the repo's SHA256SUMS.txt. */
    static final Object[][] TIERS = {
        {"UD-IQ2_XS", 12999819360L, "ada8fa5ac4ee0bd63a40026d8f85ca94ed90a6b63a195d634783d03918bc8f01", 11520258240L, "419b93856e79a6f2338160d98d3b6b75042c57786af92c3010405b7b808dc4b4"},
        {"UD-Q2_K_XL", 16161538144L, "e06c3110cdf164b0e6cb7149174133a2f79c99bec81fd9b334fa2bfe3d1e2951", 11520258240L, "419b93856e79a6f2338160d98d3b6b75042c57786af92c3010405b7b808dc4b4"},
        {"UD-IQ3_XXS", 17301864544L, "55d3ffd175c5bfa4518a0fe3ae424c355b2979b995b0c30f94a783a377be012d", 11520258240L, "419b93856e79a6f2338160d98d3b6b75042c57786af92c3010405b7b808dc4b4"},
        {"UD-IQ3_S", 18365120608L, "9b9e23f739b9f39aa04d3552e0e7d28eb6b7a422e299572fc2a81bd993af4029", 11520258240L, "419b93856e79a6f2338160d98d3b6b75042c57786af92c3010405b7b808dc4b4"},
        {"UD-Q3_K_XL", 19360743520L, "4cdd846b06aa886b2a4d587bd43be50c31bc0cbb4ba65e2d8b76e6a4cc6baa11", 11520258240L, "419b93856e79a6f2338160d98d3b6b75042c57786af92c3010405b7b808dc4b4"},
        {"UD-IQ4_XS", 20516282464L, "7cfc30e5159a67346061c2084cf4e65f068b2b0ad17c12f255903767acdf317f", 11520258240L, "419b93856e79a6f2338160d98d3b6b75042c57786af92c3010405b7b808dc4b4"},
        {"UD-Q4_K_M", 23664328800L, "93808e18f16e4b34ed3a40d016f1eaa4464e520ccc4b247cba1d842d71137f4a", 11520258240L, "419b93856e79a6f2338160d98d3b6b75042c57786af92c3010405b7b808dc4b4"},
        {"UD-Q4_K_XL", 25096552544L, "26828be3b0ad8be6681d51c2a79551b8adba0516a50fc72f536f30b07f96c5ba", 11520258240L, "419b93856e79a6f2338160d98d3b6b75042c57786af92c3010405b7b808dc4b4"},
        {"UD-Q5_K_XL", 27838636640L, "2b7f55d6115eb64d3fefa73ff98a590feb1f52ea37ca2d0fb2fd1c43028e91f5", 15360344256L, "936673997e4764f046df6db5b59875c26b2b7cd0dfeb4e369458b02bb9c2f25e"},
        {"UD-Q6_K", 29186981984L, "4e6dd4899a0a0910671c4699f995e6905da4f120a52f4d4bb06fd37ecd85ab00", 21760487616L, "537fac733dd303202d4d13e517fd27eb0726b4e6452a45ae6540fa5db067ba0e"},
        {"UD-Q6_K_XL", 30450999392L, "220d5281bcbc33e5efdd568163f38e7e36bae3bbd2cc59803ddc5b35bdef3f66", 21760487616L, "537fac733dd303202d4d13e517fd27eb0726b4e6452a45ae6540fa5db067ba0e"},
        {"UD-Q8_K_XL", 41651081312L, "c27c80351b90d075d6e355ad38cfcca69f019becc6e53c1612c00165a31d0ea1", 21760487616L, "537fac733dd303202d4d13e517fd27eb0726b4e6452a45ae6540fa5db067ba0e"},
    };

    static boolean knownTier(String tier) {
        for (Object[] t : TIERS) if (t[0].equals(tier)) return true;
        return false;
    }

    /**
     * The tier a typed model URL asks for, or null when it is not a URL of this model.
     * "" is never returned: a repo URL without a tier gives DEFAULT_TIER.
     * Throws when the URL is this repo but names a tier this build does not know, or another SC117 file.
     */
    static String tierForUrl(String typed) throws IOException {
        String text = typed == null ? "" : typed.trim();
        if (text.isEmpty()) return null;
        if (!text.contains("://")) text = "https://" + text;
        URI u;
        try {
            u = new URI(text);
        } catch (URISyntaxException e) {
            return null;
        }
        String host = u.getHost();
        if (host == null) return null;
        host = host.toLowerCase(Locale.ROOT);
        if (!host.equals("huggingface.co") && !host.equals("www.huggingface.co") && !host.equals("hf.co")) return null;
        if (u.getScheme() != null && !u.getScheme().equalsIgnoreCase("https") && !u.getScheme().equalsIgnoreCase("http")) return null;
        String path = u.getPath() == null ? "" : u.getPath();
        String[] parts = path.split("/");
        // "", owner, name, [tree|blob|resolve, rev, tier, file...]
        if (parts.length < 3) return null;
        String repo = parts[1] + "/" + parts[2];
        if (!repo.equalsIgnoreCase(REPO)) return null;
        if (parts.length == 3 || (parts.length == 4 && parts[3].isEmpty())) return DEFAULT_TIER;
        String kind = parts[3];
        if (!(kind.equals("tree") || kind.equals("blob") || kind.equals("resolve")) || parts.length < 5) {
            throw new IOException("That link is not a model page or file of " + REPO + ".");
        }
        if (parts.length == 5 || (parts.length == 6 && parts[5].isEmpty())) return DEFAULT_TIER;
        String tier = parts[5];
        if (knownTier(tier)) {
            if (parts.length == 6 || (parts.length == 7 && parts[6].isEmpty())) return tier;
            String file = parts[6];
            String prefix = "Qwen4-35B-A3B-abliterated-" + tier + "-0000";
            if (parts.length == 7 && file.startsWith(prefix) && file.endsWith("-of-00002.gguf")
                    && (file.equals(prefix + "1-of-00002.gguf") || file.equals(prefix + "2-of-00002.gguf"))) {
                return tier;
            }
        }
        throw new IOException("That link is in " + REPO + " but is not one of its tier folders or shards.");
    }

    /** The manifest JSON for one tier, in the same form as the bundled manifests. */
    static String manifestJson(String tier) {
        Object[] row = null;
        for (Object[] t : TIERS) if (t[0].equals(tier)) row = t;
        if (row == null) throw new IllegalArgumentException("unknown tier " + tier);
        String t = (String) row[0];
        long s1 = (Long) row[1], s2 = (Long) row[3];
        return "{\n"
            + "  \"schema\": 1,\n"
            + "  \"family\": \"qwen4-sc117\",\n"
            + "  \"variant\": \"sc117-abliterated-ud\",\n"
            + "  \"tier\": \"" + t + "\",\n"
            + "  \"name\": \"Qwen4 Abliterated UD-GGUF (" + t + ")\",\n"
            + "  \"folder\": \"Qwen4-35B-A3B-abliterated-UD-GGUF\",\n"
            + "  \"repo\": \"" + REPO + "\",\n"
            + "  \"revision\": \"" + REVISION + "\",\n"
            + "  \"license\": {\"id\": \"apache-2.0\", \"name\": \"Apache License 2.0\", \"url\": \"https://www.apache.org/licenses/LICENSE-2.0\"},\n"
            + "  \"totalBytes\": " + (s1 + s2) + ",\n"
            + "  \"files\": [\n"
            + "    {\"path\": \"" + t + "/Qwen4-35B-A3B-abliterated-" + t + "-00001-of-00002.gguf\", \"size\": " + s1 + ", \"sha256\": \"" + row[2] + "\"},\n"
            + "    {\"path\": \"" + t + "/Qwen4-35B-A3B-abliterated-" + t + "-00002-of-00002.gguf\", \"size\": " + s2 + ", \"sha256\": \"" + row[4] + "\"}\n"
            + "  ]\n"
            + "}\n";
    }

    /** True when the typed text is a URL of this model (a bad link inside the repo counts too). */
    static boolean tierForUrlSafe(String typed) {
        try {
            return tierForUrl(typed) != null;
        } catch (IOException e) {
            return true;
        }
    }

    static String savedUrl(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_URL, null);
    }

    static String tier(Context c) {
        String t = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PREF_TIER, DEFAULT_TIER);
        return knownTier(t) ? t : DEFAULT_TIER;
    }

    /** True while the user has entered the model URL, or while any of its files are on the phone. */
    static boolean offered(Context c) {
        if (savedUrl(c) != null) return true;
        File d = ModelSpec.QWEN4_SC117.dir(c);
        String[] names = d == null ? null : d.list();
        return names != null && names.length > 0;
    }

    /** Keeps the URL and tier, and makes the variant the selected model. */
    static void use(Context c, String url, String tier) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(PREF_URL, url).putString(PREF_TIER, tier).apply();
        ModelDownloader.dropIfIdle(ModelSpec.QWEN4_SC117);
        ModelList.forget(ModelSpec.QWEN4_SC117);
        ModelSpec.QWEN4_SC117.label = "Qwen4 Abliterated UD-GGUF (" + tier + ")";
        ModelSpec.select(c, ModelSpec.QWEN4_SC117);
    }

    /** Forgets the URL. The variant stays in Models while any of its files are on the phone. */
    static void remove(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(PREF_URL).apply();
        ModelList.forget(ModelSpec.QWEN4_SC117);
    }

    static ModelDownloader.Manifest manifest(Context c) throws Exception {
        ModelDownloader.Manifest m = ModelDownloader.parseManifest(manifestJson(tier(c)));
        ModelSpec.QWEN4_SC117.label = m.name;
        return m;
    }
}
