package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The open chat, kept in one small JSON file in the app's private files folder so it survives Android killing
 * the app in the background: the history sent to the engine, the bubbles as shown (role and text, in order),
 * Canvas on or off and the last Canvas page. Written whole to a temp file and renamed over the old one, so a
 * kill during the write leaves the previous chat, never half a file.
 */
final class ChatStore {
    private static final String NAME = "chat.json";

    private ChatStore() {}

    static void save(File dir, JSONArray history, JSONArray bubbles, boolean canvas, String canvasHtml) {
        try {
            JSONObject o = new JSONObject()
                    .put("version", 1)
                    .put("history", history)
                    .put("bubbles", bubbles)
                    .put("canvas", canvas);
            if (canvasHtml != null) o.put("canvasHtml", canvasHtml);
            File tmp = new File(dir, NAME + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(o.toString().getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            if (!tmp.renameTo(new File(dir, NAME))) {
                tmp.delete();
                android.util.Log.w("TensorFold", "Chat could not be saved (rename failed)");
            }
        } catch (IOException | JSONException e) {
            android.util.Log.w("TensorFold", "Chat could not be saved: " + e);
        }
    }

    /** The saved chat, or null when there is none or it cannot be read. */
    static JSONObject load(File dir) {
        File f = new File(dir, NAME);
        if (!f.isFile()) return null;
        try {
            JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            if (o.optJSONArray("history") == null || o.optJSONArray("bubbles") == null) return null;
            return o;
        } catch (IOException | JSONException e) {
            android.util.Log.w("TensorFold", "Saved chat could not be read: " + e);
            return null;
        }
    }

    static void clear(File dir) {
        new File(dir, NAME).delete();
        new File(dir, NAME + ".tmp").delete();
    }
}
