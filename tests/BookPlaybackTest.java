package com.thinkoff.tensorfold;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;

/** Simulate the order of narration completions, taps, interruptions and replay without playing audio. */
public final class BookPlaybackTest {
    private static int n;
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        n++;
    }

    public static void main(String[] args) throws Exception {
        BookPlayback p = new BookPlayback(6, 0);
        check(!p.playing() && !p.ended() && p.index() == 0, "starts silently");
        p.previous();
        check(p.index() == 0, "no wrap before first page");
        p.play();
        long first = p.revision();
        p.next();
        check(p.index() == 1 && p.playing(), "tap during speech");
        check(!p.complete(first) && p.index() == 1, "stale speech or delayed timer cannot skip ahead");
        long second = p.revision();
        p.pause();
        check(!p.complete(second) && !p.playing(), "focus loss");
        p.play();
        check(!p.complete(second) && p.index() == 1, "old speech after resume");
        p.previous();
        for (int i = 0; i < p.count; i++) {
            check(p.index() == i && p.playing(), "automatic playback of page " + i);
            long id = p.revision();
            check(p.complete(id) && !p.complete(id), "exactly one advance");
        }
        check(!p.playing() && p.ended() && p.index() == 5, "stop at last picture");
        p.play();
        check(p.index() == 0 && p.playing(), "replay starts at first page");
        p.pause();
        p.next();
        check(!p.playing() && p.index() == 1, "silent tap");
        check(new BookPlayback(3, 5).index() == 2, "safe restored index");
        check(BookPlayback.readingMs("Hi") >= 4500 && BookPlayback.readingMs("word ".repeat(30)) > 12000,
                "time to read in silent mode");

        File dir = new File("app/src/debug/assets/dreamworld");
        StoryBook.Source source = name -> Files.newInputStream(new File(dir, name).toPath());
        StoryBook sample = StoryBook.load(source);
        check(sample.pages.size() == 6, "six-page sample");
        File root = Files.createTempDirectory("book-roundtrip").toFile();
        String id = sample.save(root, source);
        try {
            StoryBook.Source shelf = StoryBook.source(root, id);
            StoryBook copy = StoryBook.load(shelf);
            check(copy.title.equals(sample.title) && copy.language.equals(sample.language), "book details");
            for (StoryBook.Page page : copy.pages) {
                try (InputStream input = shelf.open(page.image)) {
                    check(Arrays.equals(input.readNBytes(8), new byte[]{(byte)137,80,78,71,13,10,26,10}), "PNG picture");
                }
                if (page.sound != null) {
                    try (InputStream input = shelf.open(page.sound)) {
                        check(Arrays.equals(input.readNBytes(4), new byte[]{82,73,70,70}), "looped WAV");
                    }
                }
            }
            check(copy.save(root, shelf).equals(id), "saved bytes replay identically");
        } finally {
            StoryBook.delete(root, id);
            new File(root, "books").delete();
            root.delete();
        }
        System.out.println("BookPlaybackTest: " + n + " checks passed");
    }
}
