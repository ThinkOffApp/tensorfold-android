package com.thinkoff.tensorfold;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class StoryBookTest {
    private static int n;
    private static final String PAGE = "{\"narration\":\"Aamulla 🌧\",\"image\":\"a-1.png\",\"sound\":\"rain.wav\"}";

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        n++;
    }

    private interface Action { void run() throws IOException; }

    private static void reject(Action task, String what) {
        try {
            task.run();
            throw new AssertionError(what);
        } catch (IOException expected) { n++; }
    }

    private static String manifest(String pages) {
        return "{\"title\":\"Rain\",\"language\":\"fi-FI\",\"pages\":[" + pages + "]}";
    }

    private static InputStream bytes(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("storybook-test").toFile();
        String json = manifest(PAGE + "," + PAGE.replace("a-1.png", "b.jpg") + ","
                + "{\"narration\":\"Night\",\"image\":\"c.webp\"}");
        List<String> opened = new ArrayList<>();
        StoryBook.Source assets = name -> {
            opened.add(name);
            return bytes("book.json".equals(name) ? json : name);
        };
        StoryBook original = StoryBook.load(assets);
        check(original.id == null && "Rain".equals(original.title) && "fi-FI".equals(original.language), "book metadata");
        check(original.pages.size() == 3 && original.pages.get(2).sound == null, "sound optional");
        check("Aamulla 🌧".equals(original.pages.get(0).narration), "Unicode narration");
        check(opened.size() == 1, "loading a book reads only the manifest");
        check(StoryBook.list(root).isEmpty(), "empty shelf");

        String id = original.save(root, assets);
        check(Collections.frequency(opened, "rain.wav") == 1, "loop stored once");
        check(id.equals(original.save(root, assets)) && StoryBook.list(root).size() == 1, "repeat save");
        StoryBook.Source saved = StoryBook.source(root, id);
        StoryBook replay = StoryBook.load(saved);
        check(id.equals(replay.id) && id.equals(StoryBook.list(root).get(0).id), "reopen by ID");
        check(id.equals(replay.save(root, saved)), "replay has every original byte");
        String second = original.save(root, name -> bytes("rain.wav".equals(name) ? "different" : name));
        check(!id.equals(second) && StoryBook.list(root).size() == 2, "same title with different media");

        File shelf = new File(root, "books"), stage = new File(shelf, ".saving");
        check(stage.mkdir() && new File(stage, "stale").createNewFile(), "emulate interrupted save");
        check(StoryBook.list(root).size() == 2, "staging invisible");
        reject(() -> original.save(root, name -> {
            if ("rain.wav".equals(name)) throw new IOException("interrupted");
            return bytes(name);
        }), "save with missing sound");
        check(!stage.exists() && StoryBook.list(root).size() == 2, "failed save removed staging");
        reject(() -> original.save(root, name -> bytes("")), "empty media");
        check(id.equals(StoryBook.load(saved).id), "prior copy retained");

        for (String bad : new String[]{manifest(""), manifest(String.join(",", Collections.nCopies(25, PAGE))),
                manifest(PAGE.replace("\"Aamulla 🌧\"", "42")), json.replace("\"Rain\"", "null"),
                json.replace("fi-FI", "not a language"), json.replace("a-1.png", "../photo.png"),
                json.replace("a-1.png", "rain.wav"), json.replace("rain.wav", "https://x/clip.mp3"),
                json.replace("rain.wav", "bad.png"), json.replace("Rain", String.join("", Collections.nCopies(161, "x")))}) {
            reject(() -> StoryBook.load(name -> bytes(bad)), "invalid manifest");
        }
        reject(() -> StoryBook.load(name -> new ByteArrayInputStream(new byte[262145])), "oversized manifest");
        reject(() -> StoryBook.load(name -> new ByteArrayInputStream(new byte[]{(byte)0xff})), "invalid UTF-8");
        reject(() -> saved.open("../book.json"), "escaped saved path");
        reject(() -> StoryBook.source(root, ".."), "invalid source id");
        reject(() -> StoryBook.delete(root, "../other"), "invalid deletion id");

        File outside = new File(root, "keep");
        check(outside.createNewFile(), "test sentinel");
        Files.createSymbolicLink(new File(new File(shelf, id), "other.png").toPath(), outside.toPath());
        reject(() -> saved.open("other.png"), "symlink");
        StoryBook.delete(root, id);
        check(outside.isFile() && StoryBook.list(root).size() == 1, "delete only this book");
        reject(() -> StoryBook.source(root, id), "deleted source");
        StoryBook.delete(root, second);
        check(StoryBook.list(root).isEmpty(), "last book deleted");
        check(outside.delete() && shelf.delete() && root.delete(), "no files left behind");
        System.out.println("StoryBookTest: " + n + " checks passed");
    }
}
