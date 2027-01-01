package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** The release notes: one file for every edition, so they name nothing that only some of them have, and the same with Remote on top for the control edition. Run from the project folder. */
public final class WhatsNewTextTest {
    private static final String HOUR = "about half an hour";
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
        int voices = 0;
        for (int i = 0; i < every.length(); i++) {
            JSONObject item = every.getJSONObject(i);
            String with = WhatsNew.text(item, true), without = WhatsNew.text(item, false);
            check(with.equals(item.getString("text")), "a phone with the voice reads the note as it is");
            check(!without.toLowerCase(Locale.ROOT).contains("voice"), "a phone that is not offered the story voice reads nothing of it: " + without);
            if (with.contains("voice")) voices++;
            if (with.contains("book")) check(with.contains(HOUR) && without.contains(HOUR), "how long a book takes");
        }
        // Pictures, sounds and books can be made in the debug builds only, and the GitHub APK is one. A Play release says nothing of them.
        int here = 0;
        for (int i = 0; i < every.length(); i++) {
            JSONObject item = every.getJSONObject(i);
            check(WhatsNew.isHere(item, true), "a build that has everything shows every note");
            if (!WhatsNew.isHere(item, false)) continue;
            here++;
            check(!item.toString().toLowerCase(Locale.ROOT).matches("(?s).*(dreamworld|picture|sound|music|book|create).*"), "not in a release: " + item.getString("title"));
        }
        String screen = read("app/src/main/java/com/thinkoff/tensorfold/ChatActivity.java");
        check(here > 0 && here == every.length() - 3, "a release leaves out the three notes on making things and keeps the rest");
        check(screen.contains("WhatsNew.maybeShow(this, BuildConfig.DEBUG)") && screen.contains("boolean pictures = BuildConfig.DEBUG &&"), "the notes ask the same as the Create menu");
        check(voices == 1, "the voice is told where there is one");
        // The same time on the screen that makes the book.
        String story = read("app/src/debug/java/com/thinkoff/tensorfold/StoryActivity.java");
        check(story.split(HOUR, -1).length == 3 && !story.matches("(?s).*\\d+ minutes.*"), "New story says the same time, twice");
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
            all.append('\n').append(item.getString("title")).append('\n').append(item.getString("text")).append('\n').append(item.optString("textWithoutVoice"));
        }
        String text = all.toString();
        check(text.indexOf('\u2014') < 0 && text.indexOf('\u2013') < 0, "no dashes");
        // Only in the Play edition: Slack and Google's services. Only in some test builds: Group mode. Nowhere yet: hosted Rooms.
        for (String name : new String[] {"slack", "gmail", "google", "drive", "calendar", "premium", "group mode", "hosted", "free"})
            check(!text.toLowerCase(Locale.ROOT).matches("(?s).*\\b" + name + "\\b.*"), "not in every edition, or not to be promised: " + name);
        return items;
    }
}
