package com.thinkoff.tensorfold;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** "Report this answer": what is sent about one answer of the model, and the sending. Only after the user tapped Send. */
final class ReportAnswer {
    private ReportAnswer() {}

    static final String TITLE = "Report this answer";
    /** In the menu of a long press, where there is little room. */
    static final String SHORT = "Report";
    static final String PRIVACY = "Only this answer, the reason, your note, the app version, the name of the model and a random report number are sent. "
            + "Your question and the rest of the chat are not.";
    static final String THANKS = "Thank you. We'll read it.";
    /** On screen, and what the server calls them. */
    static final String[] REASONS = {"Offensive or harmful", "Wrong", "Something else"};
    private static final String[] NAMES = {"offensive", "wrong", "other"};
    /** The server takes no more than these. */
    static final int ANSWER_MAX = 8000, NOTE_MAX = 1000, VERSION_MAX = 40, MODEL_MAX = 60;
    private static final String ADDRESS = "https://localfrontier.app/api/report";
    /** The server's five storage calls may take 4 s each. */
    private static final int WAIT_MS = 25_000;
    private static final String MAYBE = "It may have been sent. You can send it again: it is kept only once.";

    /** An answer and the model that wrote it; "" for one saved before 30 Dec 2026, and for the app's own lines. */
    static final class Answer {
        final String text, model;

        Answer(String text, String model) {
            this.text = text;
            this.model = model;
        }
    }

    /** The newest answer of a chat as saved, or null. */
    static Answer last(JSONArray bubbles) {
        for (int i = bubbles.length() - 1; i >= 0; i--) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b == null || !"assistant".equals(b.optString("role"))) continue;
            String text = b.optString("text").trim();
            return text.isEmpty() ? null : new Answer(text, b.optString("model"));
        }
        return null;
    }

    /** What a report calls the model. The name in the user's own model list is theirs and is not sent. */
    static String model(String label, boolean ownList) {
        return ownList ? "own list" : label;
    }

    /** What goes with the answer, for the dialog. */
    static String sentWith(String version, String model) {
        return "App version: " + version + "\nModel: " + (model.isEmpty() ? "not known for this answer" : model);
    }

    /** reason: its place in REASONS. dialog: random, one for each time the dialog opens. The same report sent again has the same id, and the server keeps it once. */
    static String body(int reason, String answer, String note, String version, String model, String dialog) throws JSONException {
        JSONObject o = new JSONObject().put("reason", NAMES[reason]).put("answer", cut(answer, ANSWER_MAX)).put("note", cut(note, NOTE_MAX))
                .put("version", cut(version, VERSION_MAX)).put("model", cut(model, MODEL_MAX));
        return o.put("id", UUID.nameUUIDFromBytes((dialog + o).getBytes(StandardCharsets.UTF_8)).toString()).toString();
    }

    /** At most max characters, never half an emoji at the end. */
    static String cut(String text, int max) {
        String t = text == null ? "" : text.trim();
        if (t.length() <= max) return t;
        return t.substring(0, Character.isHighSurrogate(t.charAt(max - 1)) ? max - 1 : max);
    }

    /** Null when the server took it, else the line to show. Not on the UI thread. */
    static String send(String body) { return send(ADDRESS, body); }

    static String send(String address, String body) {
        HttpURLConnection c = null;
        boolean written = false;
        try {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            c = (HttpURLConnection) new URL(address).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(10_000);
            c.setReadTimeout(WAIT_MS);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(bytes.length);   // else it is only collected here and goes out later
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("User-Agent", "LocalFrontier");   // Android's own names the phone
            try (OutputStream out = c.getOutputStream()) {
                out.write(bytes);
            }
            written = true;
            return problem(c.getResponseCode());
        } catch (IOException | RuntimeException e) {
            return written ? "No answer from localfrontier.app. " + MAYBE
                    : "Not sent: no connection to localfrontier.app. Try again when the phone is online.";
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static String problem(int status) {
        return status == 200 ? null : status == 429 ? "Not sent: too many reports just now. Try again in an hour."
                : status >= 500 ? "Something went wrong at localfrontier.app. " + MAYBE   // it may have failed after storing it
                : "Not sent: localfrontier.app did not take it. Try again later.";
    }
}
