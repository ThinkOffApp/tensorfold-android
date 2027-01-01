package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Every chat, one small JSON file each in the app's private files folder (chats/ID.json): the history sent to the
 * engine, the bubbles as shown (role and text, in order), Canvas on or off, the last Canvas page, a title and the
 * times. current.txt names the open chat, so it comes back after Android kills the app in the background. New chat
 * only starts a new ID, so the old chat stays in the list. Files are written whole to a temp file and renamed over
 * the old one, so a kill during the write leaves the previous version, never half a file.
 */
final class ChatStore {
    private static final String DIR = "chats";
    private static final String CURRENT = "current.txt";
    /** The single file of the app before 12 Dec 2026; moved into chats/ once. */
    private static final String LEGACY = "chat.json";

    private ChatStore() {}

    /** One row of the chat list. */
    static final class Summary {
        final String id;
        final String title;
        final long updated;

        Summary(String id, String title, long updated) {
            this.id = id;
            this.title = title;
            this.updated = updated;
        }
    }

    private static File chatsDir(File dir) {
        File d = new File(dir, DIR);
        if (!d.isDirectory() && !d.mkdirs()) android.util.Log.w("TensorFold", "Chats folder could not be made");
        return d;
    }

    private static boolean validId(String id) {
        return id != null && id.matches("[0-9]{1,19}");
    }

    static String newId() {
        return String.valueOf(System.currentTimeMillis());
    }

    /** The title shown in the list: the first question, on one line, at most 60 characters. */
    static String titleOf(JSONArray bubbles) {
        for (int i = 0; i < bubbles.length(); i++) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b != null && "user".equals(b.optString("role"))) {
                String t = b.optString("text").replaceAll("\\s+", " ").trim();
                if (!t.isEmpty()) return t.length() > 60 ? t.substring(0, 59) + "…" : t;
            }
        }
        return "Chat";
    }

    /** drawingOnly: Canvas is open for a drawing, not because the user turned it on. */
    static void save(File dir, String id, JSONArray history, JSONArray bubbles, boolean canvas, boolean drawingOnly,
                     String canvasHtml) {
        save(dir, id, history, bubbles, canvas, canvasHtml, null, 0, 0, "", "", null, drawingOnly);
    }

    static void save(File dir, String id, JSONArray history, JSONArray bubbles, boolean canvas, String canvasHtml,
            JSONArray requestContext, int requestBudget, int replyLimit, String requestModel, String requestModelId) {
        save(dir, id, history, bubbles, canvas, canvasHtml, requestContext, requestBudget,
                replyLimit, requestModel, requestModelId, null, false);
    }

    static void save(File dir, String id, JSONArray history, JSONArray bubbles, boolean canvas, String canvasHtml,
            JSONArray requestContext, int requestBudget, int replyLimit, String requestModel, String requestModelId,
            CodingWorkspace workspace) {
        save(dir, id, history, bubbles, canvas, canvasHtml, requestContext, requestBudget,
                replyLimit, requestModel, requestModelId, workspace, false);
    }

    static void save(File dir, String id, JSONArray history, JSONArray bubbles, boolean canvas, String canvasHtml,
            JSONArray requestContext, int requestBudget, int replyLimit, String requestModel, String requestModelId,
            CodingWorkspace workspace, boolean drawingOnly) {
        if (!validId(id)) return;
        try {
            File f = new File(chatsDir(dir), id + ".json");
            long created = Long.parseLong(id);
            JSONObject o = new JSONObject()
                    .put("version", 2)
                    .put("id", id)
                    .put("title", titleOf(bubbles))
                    .put("created", created)
                    .put("updated", System.currentTimeMillis())
                    .put("history", history)
                    .put("bubbles", bubbles)
                    .put("canvas", canvas)
                    .put("canvasDrawing", canvas && drawingOnly)
                    .put("request_context", requestContext == null ? new JSONArray() : requestContext)
                    .put("request_budget", requestBudget)
                    .put("reply_limit", replyLimit)
                    .put("request_model", requestModel == null ? "" : requestModel)
                    .put("request_model_id", requestModelId == null ? "" : requestModelId);
            if (workspace != null) o.put("workspace", workspace.location());
            JSONObject previous = read(f);
            if (previous != null) {
                for (String key : new String[]{"context_override_enabled", "context_override_percent", "kv_model_id",
                        "kv_model_revision", "kv_format", "imported_from"})
                    if (previous.has(key)) o.put(key, previous.get(key));
            }
            if (canvasHtml != null) o.put("canvasHtml", canvasHtml);
            writeWhole(f, o.toString());
            setCurrent(dir, id);
        } catch (IOException | JSONException | NumberFormatException e) {
            android.util.Log.w("TensorFold", "Chat could not be saved: " + e);
        }
    }

    /**
     * Whether a saved chat's Canvas was open for a drawing only. A chat saved before 24 Dec 2026 does not say: there it
     * is so when something was drawn, no page was made and the chat did not begin with the page rules.
     */
    static boolean drawingOnly(JSONObject saved, String pageRules) {
        if (!saved.optBoolean("canvas")) return false;
        if (saved.has("canvasDrawing")) return saved.optBoolean("canvasDrawing");
        JSONArray history = saved.optJSONArray("history"), bubbles = saved.optJSONArray("bubbles");
        JSONObject first = history == null ? null : history.optJSONObject(0);
        if (first != null && first.optString("content").startsWith(pageRules)) return false;
        boolean drew = false;
        for (int i = 0; bubbles != null && i < bubbles.length(); i++) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b == null) continue;
            if (b.has("page") && !b.has("sketch")) return false;
            drew |= b.has("sketch");
        }
        return drew;
    }

    /** The chat with this ID, or null when there is none or it cannot be read. */
    static JSONObject load(File dir, String id) {
        if (!validId(id)) return null;
        return read(new File(chatsDir(dir), id + ".json"));
    }

    /** The open chat (moving the old single-file chat into the list first), or null. */
    static JSONObject loadCurrent(File dir) {
        migrateLegacy(dir);
        return load(dir, current(dir));
    }

    static String current(File dir) {
        File f = new File(dir, CURRENT);
        if (!f.isFile()) return null;
        try {
            String id = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
            return validId(id) ? id : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** Names the open chat; null means a new, still empty one. */
    static void setCurrent(File dir, String id) {
        File f = new File(dir, CURRENT);
        if (id == null) {
            f.delete();
            return;
        }
        try {
            writeWhole(f, id);
        } catch (IOException e) {
            android.util.Log.w("TensorFold", "Open chat could not be noted: " + e);
        }
    }

    /** All saved chats, newest first. A file that cannot be read is left alone and not listed. */
    static List<Summary> list(File dir) {
        migrateLegacy(dir);
        List<Summary> out = new ArrayList<>();
        File[] files = chatsDir(dir).listFiles((d, name) -> name.endsWith(".json"));
        if (files == null) return out;
        for (File f : files) {
            String id = f.getName().substring(0, f.getName().length() - 5);
            if (!validId(id)) continue;
            JSONObject o = read(f);
            if (o == null || o.optJSONArray("bubbles").length() == 0) continue;
            out.add(new Summary(id, o.optString("title", titleOf(o.optJSONArray("bubbles"))),
                    o.optLong("updated", f.lastModified())));
        }
        Collections.sort(out, (a, b) -> Long.compare(b.updated, a.updated));
        return out;
    }

    static void delete(File dir, String id) {
        if (!validId(id)) return;
        new File(chatsDir(dir), id + ".json").delete();
        cacheFile(dir, id).delete();
        ImageFiles.delete(dir, id);
        AudioFiles.delete(dir, id);
        if (id.equals(current(dir))) setCurrent(dir, null);
    }

    static File cacheFile(File dir, String id) {
        return new File(chatsDir(dir), id + ".kv");
    }

    /** Imports a new independent thread ID and stores the optional raw KV checkpoint beside it. */
    static String importChat(File dir, JSONObject chat, File kv, String modelId, String revision, int kvFormat)
            throws IOException, JSONException {
        chat.remove("workspace"); // Imported chats cannot select a local project.
        String oldId = chat.optString("id", "");
        String id = newId();
        while (new File(chatsDir(dir), id + ".json").exists()) id = String.valueOf(Long.parseLong(id) + 1);
        long now = System.currentTimeMillis();
        chat.put("imported_from", oldId)
                .put("id", id)
                .put("title", titleOf(chat.optJSONArray("bubbles")))
                .put("created", now)
                .put("updated", now)
                .put("kv_model_id", modelId == null ? "" : modelId)
                .put("kv_model_revision", revision == null ? "" : revision)
                .put("kv_format", kvFormat);
        if (kv != null && kv.isFile()) {
            File target = cacheFile(dir, id);
            try (java.io.FileInputStream in = new java.io.FileInputStream(kv);
                 FileOutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[1024 * 1024];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                out.getFD().sync();
            }
        }
        File destination = new File(chatsDir(dir), id + ".json");
        writeWhole(destination, chat.toString());
        setCurrent(dir, id);
        return id;
    }

    /** Persist the per-chat context window choice without rewriting transcript contents. */
    static void setContextOverride(File dir, String id, boolean enabled, int percent) {
        JSONObject chat = load(dir, id);
        if (chat == null) return;
        try {
            chat.put("context_override_enabled", enabled)
                    .put("context_override_percent", Math.max(10, Math.min(100, percent)));
            writeWhole(new File(chatsDir(dir), id + ".json"), chat.toString());
        } catch (IOException | JSONException e) {
            android.util.Log.w("TensorFold", "Chat context window could not be saved: " + e);
        }
    }

    private static JSONObject read(File f) {
        if (!f.isFile()) return null;
        try {
            JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            if (o.optJSONArray("history") == null || o.optJSONArray("bubbles") == null) return null;
            return o;
        } catch (IOException | JSONException e) {
            android.util.Log.w("TensorFold", "Saved chat could not be read: " + f.getName() + " " + e);
            return null;
        }
    }

    private static void writeWhole(File f, String text) throws IOException {
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            tmp.delete();
            throw new IOException("rename failed");
        }
    }

    /** The app before 12 Dec 2026 kept one chat in chat.json: it becomes the open chat in the list. */
    private static void migrateLegacy(File dir) {
        File old = new File(dir, LEGACY);
        if (!old.isFile()) return;
        JSONObject o = read(old);
        if (o == null || o.optJSONArray("bubbles").length() == 0) {
            if (o != null) old.delete();   // an empty old chat; an unreadable one is left where it is
            return;
        }
        String id = String.valueOf(old.lastModified() > 0 ? old.lastModified() : System.currentTimeMillis());
        File to = new File(chatsDir(dir), id + ".json");
        try {
            o.put("version", 2).put("id", id).put("title", titleOf(o.optJSONArray("bubbles")))
                    .put("created", Long.parseLong(id)).put("updated", Long.parseLong(id));
            writeWhole(to, o.toString());
            setCurrent(dir, id);
            old.delete();
        } catch (IOException | JSONException e) {
            android.util.Log.w("TensorFold", "Old chat could not be moved: " + e);
        }
    }
}
