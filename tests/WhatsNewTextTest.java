package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** The release notes: one file for every edition, so they name nothing that only some of them have, and the same with Remote on top for the control edition. Run from the project folder. */
public final class WhatsNewTextTest {
    private static int checks;
    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError("FAIL: " + what);
    }
    private static String read(String file) throws Exception {
        return new String(Files.readAllBytes(Paths.get(file)), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        JSONArray remote = notes("app/src/control/assets/whats-new.json"), every = notes("app/src/main/assets/whats-new.json");
        check(remote.getJSONObject(0).getString("title").startsWith("Remote") && remote.length() == every.length() + 1, "the control edition adds Remote");
        for (int i = 0; i < every.length(); i++)
            check(remote.getJSONObject(i + 1).toString().equals(every.getJSONObject(i).toString()), "the rest is the same: " + i);
        check(!every.toString().toLowerCase(Locale.ROOT).contains("remote"), "only the control edition has Remote");
        System.out.println("WhatsNewTextTest: " + checks + " checks passed");
    }

    private static JSONArray notes(String file) throws Exception {
        JSONObject notes = new JSONObject(read(file));
        String version = notes.getString("version");
        check(read("app/build.gradle").contains("versionName '" + version + "'"), "the notes are for the version being built, not " + version);
        check(notes.getString("title").endsWith(" " + version), "the title names the version");
        JSONArray items = notes.getJSONArray("items");
        check(items.length() > 0, "there are notes");
        StringBuilder all = new StringBuilder(notes.getString("title"));
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            all.append('\n').append(item.getString("title")).append('\n').append(item.getString("text"));
        }
        String text = all.toString();
        check(text.indexOf('\u2014') < 0 && text.indexOf('\u2013') < 0, "no dashes");
        // Only in the Play edition: Slack and Google's services. Only in some test builds: Group mode. Nowhere yet: hosted Rooms.
        for (String name : new String[] {"slack", "gmail", "google", "drive", "calendar", "premium", "group mode", "hosted", "free"})
            check(!text.toLowerCase(Locale.ROOT).matches("(?s).*\\b" + name + "\\b.*"), "not in every edition, or not to be promised: " + name);
        return items;
    }
}
