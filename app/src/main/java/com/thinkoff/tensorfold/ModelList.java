package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The model list the app fetches at start (https://models.localfrontier.app/models.json, the same list the iPhone
 * app reads): one entry per model with its full manifest inline, built by the models site's make_models_json.py
 * from the manifests bundled here. It can only point a model this build knows at other files; downloads still come
 * from Hugging Face with every SHA-256 checked, and a model already on the phone keeps its manifest (see choose).
 * Fetched once per process with short timeouts; a valid answer is kept on disk; without one the kept copy is used,
 * and without that the bundled manifests.
 */
final class ModelList {
    private ModelList() {}

    static final String URL = "https://models.localfrontier.app/models.json";
    static final int SCHEMA = 1;
    static final String PLATFORM = "android";
    static final int TIMEOUT_MS = 6_000;
    /** A list larger than this is not a model list. */
    static final int MAX_BYTES = 2 << 20;
    /** Debug builds only: a test server's list address, in the "tf.model" preferences (like show_unready). */
    static final String PREF_LIST_URL = "list_url";

    private static final Pattern HEX64 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern HEX40 = Pattern.compile("[0-9a-f]{40}");
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,6}(\\.[0-9]{1,6}){0,3}");
    private static final Pattern APP_VERSION = Pattern.compile("^([0-9]{1,6}(?:\\.[0-9]{1,6}){0,3})(?:[-+][A-Za-z0-9.-]+)?$");

    static final class Bad extends Exception {
        Bad(String why) {
            super("The model list is not valid: " + why);
        }
    }

    // ---- The list itself: no Android calls, so tests/ModelListTest.java runs it on the JVM. ----

    /** Checks the whole list; one bad entry refuses all of it. Returns the entries in order. */
    static List<JSONObject> parse(String body) throws Bad {
        if (body == null || body.length() > MAX_BYTES) throw new Bad("empty or too large");
        JSONObject root;
        JSONArray models;
        try {
            root = new JSONObject(body);
            models = root.getJSONArray("models");
        } catch (Exception e) {
            throw new Bad("it could not be read");
        }
        if (root.optInt("schema", -1) != SCHEMA) throw new Bad("unknown format " + root.opt("schema"));
        List<JSONObject> out = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < models.length(); i++) {
            JSONObject e = models.optJSONObject(i);
            if (e == null) throw new Bad("entry " + i + " is not an object");
            String id = e.optString("id", "");
            if (id.isEmpty() || !ids.add(id)) throw new Bad("entry id '" + id + "' is empty or used twice");
            if (e.optString("name", "").trim().isEmpty()) throw new Bad(id + " has no name");
            JSONObject mins = e.optJSONObject("minAppVersion");
            if (mins == null || mins.length() == 0) throw new Bad(id + " has no minAppVersion");
            JSONArray keys = mins.names();
            for (int k = 0; k < keys.length(); k++) {
                Object v = mins.opt(keys.optString(k));
                if (!(v instanceof String) || !VERSION.matcher((String) v).matches()) throw new Bad(id + " has a bad minAppVersion");
            }
            JSONObject m = e.optJSONObject("manifest");
            if (m == null) throw new Bad(id + " has no manifest");
            checkManifest(m, id);
            if (!m.optString("family").equals(e.optString("family"))) throw new Bad(id + " is not the family of its manifest");
            out.add(e);
        }
        return out;
    }

    /** The rules the iPhone app's ModelManifest.validate applies, plus: pinned revision and no empty file. */
    static void checkManifest(JSONObject m, String id) throws Bad {
        if (m.optInt("schema", -1) != SCHEMA) throw new Bad(id + ": unknown manifest format");
        for (String key : new String[] {"family", "name", "folder", "repo", "revision"}) {
            if (!(m.opt(key) instanceof String) || m.optString(key).isEmpty()) throw new Bad(id + ": no " + key);
        }
        String[] repo = m.optString("repo").split("/", -1);
        if (repo.length != 2 || !safeComponent(repo[0]) || !safeComponent(repo[1])) throw new Bad(id + ": bad repo");
        if (!HEX40.matcher(m.optString("revision")).matches()) throw new Bad(id + ": revision is not a pinned commit");
        if (!safeComponent(m.optString("folder"))) throw new Bad(id + ": bad folder");
        JSONObject lic = m.optJSONObject("license");
        if (lic == null || lic.optString("name").isEmpty() || !lic.optString("url").startsWith("https://")) {
            throw new Bad(id + ": no licence name and link");
        }
        JSONArray files = m.optJSONArray("files");
        if (files == null || files.length() == 0) throw new Bad(id + ": no files");
        Set<String> seen = new HashSet<>();
        long sum = 0;
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.optJSONObject(i);
            String path = f == null ? null : f.optString("path", null);
            if (!safePath(path)) throw new Bad(id + ": bad path " + path);
            if (!seen.add(path)) throw new Bad(id + ": " + path + " is listed twice");
            Object size = f.opt("size");
            if (!(size instanceof Integer || size instanceof Long) || ((Number) size).longValue() <= 0) {
                throw new Bad(id + ": bad size for " + path);
            }
            if (!HEX64.matcher(f.optString("sha256")).matches()) throw new Bad(id + ": bad sha256 for " + path);
            if (f.has("repo") || f.has("revision")) {
                String[] fr = f.optString("repo").split("/", -1);
                if (fr.length != 2 || !safeComponent(fr[0]) || !safeComponent(fr[1])
                        || !HEX40.matcher(f.optString("revision")).matches()) {
                    throw new Bad(id + ": bad source for " + path);
                }
            }
            sum += ((Number) size).longValue();
        }
        Object total = m.opt("totalBytes");
        if (!(total instanceof Integer || total instanceof Long) || ((Number) total).longValue() != sum) {
            throw new Bad(id + ": the sizes do not add up to the total");
        }
        if (m.optString("instructions").length() > MAX_INSTRUCTIONS) throw new Bad(id + ": the instructions are too long");
        JSONArray copies = m.optJSONArray("copies");
        for (int i = 0; copies != null && i < copies.length(); i++) {
            JSONObject c = copies.optJSONObject(i);
            String path = c == null ? null : c.optString("path", null);
            if (!safePath(path) || !seen.contains(c.optString("from")) || !seen.add(path)) {
                throw new Bad(id + ": bad copy " + path);
            }
        }
    }

    /** One path component that cannot leave its folder (same rule as the iPhone app). */
    static boolean safeComponent(String s) {
        if (s == null || s.isEmpty() || s.equals(".") || s.equals("..") || s.getBytes(StandardCharsets.UTF_8).length > 200) return false;
        if (s.startsWith(".tf-") || s.endsWith(".part")) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '/' || ch == '\\' || ch == ':' || ch < 32 || ch == 127) return false;
        }
        return true;
    }

    static boolean safePath(String s) {
        if (s == null) return false;
        String[] parts = s.split("/", -1);
        if (parts.length > 8) return false;
        for (String p : parts) if (!safeComponent(p)) return false;
        return true;
    }

    /** Family to manifest JSON: the first entry per family this app may use (its version, an engine it has). */
    static Map<String, String> usable(List<JSONObject> entries, String appVersion, Set<String> families) {
        appVersion = normalizeAppVersion(appVersion);
        Map<String, String> out = new LinkedHashMap<>();
        for (JSONObject e : entries) {
            String family = e.optString("family");
            if (out.containsKey(family) || !families.contains(family)) continue;
            JSONObject mins = e.optJSONObject("minAppVersion");
            String min = mins == null ? null : mins.optString(PLATFORM, null);
            Integer order = min == null ? null : compare(appVersion, min);
            if (order == null || order < 0) continue;
            out.put(family, e.optJSONObject("manifest").toString());
        }
        return out;
    }

    // ---- The user's own list (Settings, "Model list address") ----

    /** Most words a list may put in front of its model's chats. Same as the iPhone app. */
    static final int MAX_INSTRUCTIONS = 4000;

    /**
     * The Qwen4 this list offers as a second model beside the app's, as manifest JSON, or null: the first usable
     * entry that is not one of the app's own repos. Same rule as ModelList.listedModel on the iPhone.
     */
    static String addedModel(List<JSONObject> entries, String appVersion, Set<String> ownRepos) {
        appVersion = normalizeAppVersion(appVersion);
        for (JSONObject e : entries) {
            String family = e.optString("family");
            if (!family.equals("qwen4") && !family.equals("qwen4-listed")) continue;
            JSONObject mins = e.optJSONObject("minAppVersion");
            String min = mins == null ? null : mins.optString(PLATFORM, null);
            Integer order = min == null ? null : compare(appVersion, min);
            JSONObject m = e.optJSONObject("manifest");
            if (order == null || order < 0 || ownRepos.contains(m.optString("repo"))) continue;
            try {
                return new JSONObject(m.toString()).put("family", "qwen4-listed").put("name", e.optString("name")).toString();
            } catch (org.json.JSONException x) {
                return null;
            }
        }
        return null;
    }

    /** Match only the two pinned repository URLs. Never treat a repository page as a JSON list. */
    static ModelSpec pinnedAddress(String typed) {
        String address = typed.trim();
        if (address.endsWith("/")) address = address.substring(0, address.length() - 1);
        if (address.equalsIgnoreCase("https://huggingface.co/BrianReborn/Qwen4-35B-A3B-UD-v3.5-NVFP4"))
            return ModelSpec.QWEN4_V35;
        if (address.equalsIgnoreCase("https://huggingface.co/BrianReborn/Qwen4-35B-A3B-SC117-abliterated-v3.5-NVFP4"))
            return ModelSpec.QWEN4_SC117_V35;
        return null;
    }

    /** What the user typed as a list address: "https://" is added when missing, anything but https is refused. */
    static String checkAddress(String typed) throws IOException {
        String text = typed == null ? "" : typed.trim();
        if (!text.contains("://")) text = "https://" + text;
        java.net.URI u;
        try {
            u = new java.net.URI(text);
        } catch (java.net.URISyntaxException e) {
            throw new IOException("That does not look like a web address.");
        }
        String host = u.getHost();
        if (host == null || !host.contains(".") || host.startsWith(".") || host.endsWith(".") || u.getUserInfo() != null) {
            throw new IOException("That does not look like a web address.");
        }
        if (!"https".equalsIgnoreCase(u.getScheme())) throw new IOException("The address has to start with https://");
        return text;
    }

    /** Negative, zero or positive as a is below, equal to or above b; null when either is not a version. */
    static Integer compare(String a, String b) {
        if (a == null || b == null || !VERSION.matcher(a).matches() || !VERSION.matcher(b).matches()) return null;
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    /** App build labels may have beta suffixes; list minimum versions use only the numeric release. */
    static String normalizeAppVersion(String version) {
        if (version == null) return "0";
        java.util.regex.Matcher m = APP_VERSION.matcher(version.trim());
        return m.matches() ? m.group(1) : "0";
    }

    /**
     * The manifest one family is downloaded and checked with. With anything of the model on the phone (installed or
     * part downloaded), the first of the kept, bundled and listed manifests that matches it wins, and failing that
     * the kept one or the bundled one: a new list never strands a model or a half-finished download. With nothing
     * on the phone the list wins, then the bundled manifest. kept is the saved copy of the list's manifest chosen
     * last time.
     */
    static <M> M choose(M bundled, M kept, M listed, boolean onDisk, Predicate<M> matches) {
        if (!onDisk) return listed != null ? listed : bundled;
        for (M m : java.util.Arrays.asList(kept, bundled, listed)) if (m != null && matches.test(m)) return m;
        return kept != null ? kept : bundled != null ? bundled : listed;
    }

    /** GET the list; the body, or null on any failure. */
    static String fetch(String address, int timeoutMs) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(address).openConnection();
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("Accept", "application/json");
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                    if (bos.size() > MAX_BYTES) return null;
                }
                return bos.toString(StandardCharsets.UTF_8.name());
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---- The app's side ----

    private static final Map<String, ModelDownloader.Manifest> chosen = new HashMap<>();
    private static boolean fetched;
    /** Whether the added model was looked for in this process: most phones have none, and the screens ask often. */
    private static boolean addedKnown;

    private static final String PREF_ADDED = "added_list_address";
    /** Set when the user removed a list: the build's default list is then not added again. */
    private static final String PREF_ADDED_REMOVED = "added_list_removed";

    private static File addedFile(Context c) {
        return new File(folder(c), "added.json");
    }

    /** The address of the list the user added, or null. */
    static String addedAddress(Context c) {
        return c.getSharedPreferences("tf.model", Context.MODE_PRIVATE).getString(PREF_ADDED, null);
    }

    /** The manifest of the model from the user's list, or null when there is none. */
    static synchronized ModelDownloader.Manifest addedManifest(Context c) {
        if (!addedKnown) {
            addedKnown = true;
            setAdded(decideAdded(c));
        }
        return chosen.get(ModelSpec.QWEN4_ADDED.id);
    }

    /** Optional model-list text for Chat. Coder uses its own template. */
    static String instructions(Context c, ModelSpec spec) {
        if (spec != ModelSpec.QWEN4_ADDED) return "";
        ModelDownloader.Manifest m = addedManifest(c);
        try {
            return m == null ? "" : new JSONObject(m.json).optString("instructions").trim();
        } catch (org.json.JSONException e) {
            return "";
        }
    }

    private static void setAdded(ModelDownloader.Manifest m) {
        if (m == null) {
            chosen.remove(ModelSpec.QWEN4_ADDED.id);
        } else {
            chosen.put(ModelSpec.QWEN4_ADDED.id, m);
            ModelSpec.QWEN4_ADDED.label = m.name;
        }
    }

    private static ModelDownloader.Manifest decideAdded(Context c) {
        String listed = null;
        try {
            if (addedAddress(c) != null) listed = addedIn(c, parse(read(addedFile(c))));
        } catch (Bad ignored) {
        }
        try {
            return decide(c, ModelSpec.QWEN4_ADDED, listed);
        } catch (Exception e) {
            android.util.Log.w("TensorFold", "Added model: " + e);
            return null;
        }
    }

    private static String addedIn(Context c, List<JSONObject> entries) {
        Set<String> own = new HashSet<>();
        for (ModelSpec s : ModelSpec.own(c)) {
            try {
                own.add(ModelDownloader.bundledManifest(c, s).repo);
            } catch (Exception ignored) {
            }
        }
        return addedModel(entries, appVersion(c), own);
    }

    /**
     * Reads the list at what the user typed (call off the main thread) and keeps it when it has a model for this app.
     * Throws what to tell the user. Returns the model's name.
     */
    static String add(Context c, String typed) throws IOException {
        boolean debug = (c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        String address = debug && typed.trim().startsWith("http://127.0.0.1:") ? typed.trim() : checkAddress(typed);
        String body = fetch(address, TIMEOUT_MS);
        if (body == null) throw new IOException("Nothing could be read at that address. Check it and the connection.");
        List<JSONObject> entries;
        try {
            entries = parse(body);
        } catch (Bad e) {
            throw new IOException("There is no valid model list at that address.");
        }
        if (addedIn(c, entries) == null) throw new IOException("That list has no extra model this version of the app can run.");
        if (!write(addedFile(c), body)) throw new IOException("The list could not be saved. Free some storage and try again.");
        c.getSharedPreferences("tf.model", Context.MODE_PRIVATE).edit().putString(PREF_ADDED, address).apply();
        applyAdded(c);
        ModelDownloader.Manifest m = addedManifest(c);
        return m == null ? "The model" : m.name;
    }

    /** Forgets the list. Its model stays while any of it is on the phone. */
    static void remove(Context c) {
        c.getSharedPreferences("tf.model", Context.MODE_PRIVATE).edit().remove(PREF_ADDED).putBoolean(PREF_ADDED_REMOVED, true).apply();
        addedFile(c).delete();
        applyAdded(c);
    }

    /** Takes the added list as it is now. A download that is running keeps the manifest it started with. */
    static void applyAdded(Context c) {
        synchronized (ModelDownloader.class) {
            synchronized (ModelList.class) {
                addedKnown = true;
                if (ModelDownloader.dropIfIdle(ModelSpec.QWEN4_ADDED)) setAdded(decideAdded(c));
            }
        }
    }

    private static File folder(Context c) {
        return new File(c.getFilesDir(), "model-list");
    }

    private static File keptFile(Context c, ModelSpec spec) {
        return new File(new File(folder(c), "kept"), spec.id + ".manifest.json");
    }

    static String address(Context c) {
        boolean debug = (c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        String test = debug ? c.getSharedPreferences("tf.model", Context.MODE_PRIVATE).getString(PREF_LIST_URL, null) : null;
        return test != null && (test.startsWith("https://") || test.startsWith("http://")) ? test : URL;
    }

    /** True when the list comes from a debug build's test address rather than the real one. */
    static boolean isTestAddress(Context c) {
        return !URL.equals(address(c));
    }

    /** The last list that was fetched and passed the checks (its app section is read by AppUpdates), or null. */
    static String cachedBody(Context c) {
        return read(new File(folder(c), "models.json"));
    }

    static String appVersion(Context c) {
        try {
            return normalizeAppVersion(c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName);
        } catch (Exception e) {
            return "0";
        }
    }

    private static Set<String> families(Context c) {
        Set<String> out = new HashSet<>();
        for (ModelSpec s : ModelSpec.own(c)) out.add(s.id);
        return out;
    }

    private static String read(File f) {
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static boolean write(File f, String text) {
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            tmp.delete();
            return false;
        }
        if (tmp.renameTo(f)) return true;
        tmp.delete();
        return false;
    }

    /** The manifests the cached list offers this build, by family. */
    private static Map<String, String> listedFromCache(Context c) {
        try {
            return usable(parse(read(new File(folder(c), "models.json"))), appVersion(c), families(c));
        } catch (Bad e) {
            return new HashMap<>();
        }
    }

    /** Drops the manifest chosen for spec, so the next read decides again (the SC117 tier changed, #29). */
    static synchronized void forget(ModelSpec spec) {
        chosen.remove(spec.id);
    }

    /** The manifest in use for spec: chosen once per process from the cached list, kept copy and bundled asset. */
    static synchronized ModelDownloader.Manifest manifest(Context c, ModelSpec spec) throws Exception {
        ModelDownloader.Manifest m = chosen.get(spec.id);
        if (m != null) return m;
        if (spec == ModelSpec.QWEN4_SC117) {
            m = Qwen4Sc117.manifest(c);
            chosen.put(spec.id, m);
            return m;
        }
        if (spec == ModelSpec.QWEN4_ADDED) {
            m = addedManifest(c);
            if (m == null) throw new IOException("There is no model from an added list");
            return m;
        }
        m = decide(c, spec, listedFromCache(c).get(spec.id));
        chosen.put(spec.id, m);
        return m;
    }

    private static ModelDownloader.Manifest parseOrNull(String json) {
        try {
            return json == null ? null : ModelDownloader.parseManifest(json);
        } catch (Exception e) {
            return null;
        }
    }

    private static ModelDownloader.Manifest decide(Context c, ModelSpec spec, String listedJson) throws Exception {
        ModelDownloader.Manifest bundled = spec.manifestAsset == null ? null : ModelDownloader.bundledManifest(c, spec);
        if (spec.pinnedV35()) return bundled;
        File keptFile = keptFile(c, spec);
        ModelDownloader.Manifest kept = parseOrNull(read(keptFile));
        ModelDownloader.Manifest listed = parseOrNull(listedJson);
        // A manifest another one updates (the draft-head shards now from our repo, same sizes) is out: it would
        // match the old folder by size and keep it on the old shards for good (a reviewer, 15 Dec 2026).
        ModelDownloader.Manifest[] all = {kept, bundled, listed};
        for (ModelDownloader.Manifest a : all) {
            if (ModelDownloader.updatesSourced(a, kept)) kept = null;
            if (ModelDownloader.updatesSourced(a, bundled)) bundled = null;
            if (ModelDownloader.updatesSourced(a, listed)) listed = null;
        }
        if (kept == null) keptFile.delete();
        File dir = spec.dir(c);
        File[] present = dir == null ? null : dir.listFiles();
        boolean onDisk = present != null && present.length > 0;
        ModelDownloader.Manifest pick = choose(bundled, kept, listed, onDisk, m -> {
            ModelCheck.Report r = ModelCheck.sizes(dir, m.files);
            return r.count(ModelCheck.State.MISSING) + r.count(ModelCheck.State.WRONG_SIZE) == 0;
        });
        if (pick == null) {
            keptFile.delete();
            return null;
        }
        // The same files under new words (instructions): the list's words are the current ones.
        if (spec == ModelSpec.QWEN4_ADDED && listed != null && pick.sameAs(listed)) pick = listed;
        // Only a manifest from the list is kept. A new app version that bundles other files for a model still says
        // the installed copy is from another version, as it did before there was a list.
        if (bundled != null && pick.sameAs(bundled)) {
            if (kept != null) keptFile.delete();
        } else if (kept == null || !pick.json.equals(kept.json)) {
            write(keptFile, pick.json);
        }
        return pick;
    }

    /** The added model comes from the list this build starts with, not from one the user added. */
    static boolean isDefaultList(Context c) {
        return sameList(DefaultList.ADDRESS, addedAddress(c));
    }

    /** builtIn stands without https://, but add() saves an address with it. */
    static boolean sameList(String builtIn, String saved) {
        try {
            return builtIn != null && saved != null && checkAddress(builtIn).equals(checkAddress(saved));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Fetches the list once per process (call off the main thread). Returns the specs whose manifest changed: only
     * a model with nothing on the phone and no download running moves to the new list's manifest.
     */
    static List<ModelSpec> refresh(Context c) {
        List<ModelSpec> changed = new ArrayList<>();
        synchronized (ModelList.class) {
            if (fetched) return changed;
            fetched = true;
        }
        String added = addedAddress(c);
        // GitHub builds start with the abliterated Qwen4 list unless the user removed it; a failure stays quiet.
        if (added == null && DefaultList.ADDRESS != null
                && !c.getSharedPreferences("tf.model", Context.MODE_PRIVATE).getBoolean(PREF_ADDED_REMOVED, false)) {
            added = DefaultList.ADDRESS;
        }
        if (added != null) {
            try {
                add(c, added);
            } catch (IOException e) {
                android.util.Log.i("TensorFold", "Added model list not read: " + e.getMessage());
            }
        }
        String body = fetch(address(c), TIMEOUT_MS);
        List<JSONObject> entries;
        try {
            entries = parse(body);
        } catch (Bad e) {
            android.util.Log.i("TensorFold", "Model list not used: " + e.getMessage());
            return changed;
        }
        write(new File(folder(c), "models.json"), body);
        Map<String, String> listed = usable(entries, appVersion(c), families(c));
        for (ModelSpec spec : ModelSpec.all()) {
            if (spec == ModelSpec.QWEN4_ADDED || spec.pinnedV35()) continue;
            // Same lock order as ModelDownloader.get, which reads the manifest while holding its own lock.
            synchronized (ModelDownloader.class) {
                if (apply(c, spec, listed.get(spec.id))) changed.add(spec);
            }
        }
        return changed;
    }

    /** True when the model moved to another manifest (and its idle downloader was forgotten). */
    private static synchronized boolean apply(Context c, ModelSpec spec, String listedJson) {
        try {
            ModelDownloader.Manifest before = chosen.get(spec.id);
            ModelDownloader.Manifest now = decide(c, spec, listedJson);
            if (before != null && now.sameAs(before)) return false;
            // A download that is running keeps the manifest it started with.
            if (!ModelDownloader.dropIfIdle(spec)) return false;
            chosen.put(spec.id, now);
            return before != null;
        } catch (Exception e) {
            android.util.Log.w("TensorFold", "Model list: " + spec.id + ": " + e);
            return false;
        }
    }
}
