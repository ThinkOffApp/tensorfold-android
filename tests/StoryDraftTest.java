package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** The folder of the book in the making, as a killed app leaves it at each moment. */
public final class StoryDraftTest {
    private static final String WISH = "Two cats on a rainy camping trip";
    private static int n;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        n++;
    }

    static void copy(File from, File to) throws IOException {
        to.mkdirs();
        File[] all = from.listFiles();
        if (all != null) for (File f : all) Files.copy(f.toPath(), new File(to, f.getName()).toPath());
    }

    private static void write(File file, String text) throws IOException { Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8)); }

    private static StoryDraft ready(File root) throws Exception {
        StoryDraft draft = new StoryDraft(root);
        draft.begin(WISH);
        draft.plan(StoryPlan.parse(StoryPlanTest.EXAMPLE, WISH));
        for (int i = 1; i <= 6; i++) write(draft.picture(i), "picture " + i);
        write(draft.sound(2), "rain");
        return draft;
    }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("story-draft").toFile(), dir = new File(root, "dream"), state = new File(dir, "draft.json");
        StoryDraft draft = new StoryDraft(root);
        check(!draft.exists() && draft.wish() == null && draft.plan() == null && !draft.running() && draft.pictures() == 0, "nothing yet");
        draft.clean();
        draft.delete();
        draft.begin(WISH);
        StoryDraft other = new StoryDraft(root);
        check(other.exists() && WISH.equals(other.wish()) && other.plan() == null && other.running(), "killed before the plan");
        StoryPlan plan = StoryPlan.parse(StoryPlanTest.EXAMPLE, WISH);
        draft.plan(plan);
        check(other.plan().json().toString().equals(plan.json().toString()) && WISH.equals(other.wish()) && other.running(), "killed after the plan");
        draft.running(false);
        check(!other.running() && other.plan() != null, "stopped");
        draft.running(true);

        // Killed again and again: it goes on by itself only while that brings something new.
        check(draft.resume() && draft.running() && !other.resume() && draft.plan() != null, "not twice at the same point");
        check(!draft.running() && !new StoryDraft(root).running(), "then it no longer waits to go on, and the player opens as always");
        draft.running(true);
        check(!draft.resume() && !draft.running(), "Continue, and killed at the same point once more");
        draft.running(true);
        write(draft.picture(1), "one");
        check(draft.resume() && !draft.resume(), "again after a new picture");
        draft.running(true);
        write(draft.sound(1), "rain");
        check(draft.resume() && !draft.resume(), "and after a new sound");
        draft.running(false);
        Files.delete(draft.sound(1).toPath());
        check(!draft.resume(), "never after Stop");
        draft.begin(WISH);
        check(draft.resume() && !draft.resume(), "a new wish starts from nothing");
        draft.running(true);

        // Stop, and killed before the step that was at work has ended.
        draft.begin(WISH);
        other.stopped();
        check(!draft.running() && !new StoryDraft(root).resume() && WISH.equals(draft.wish()), "a stopped book does not start again");
        draft.plan(plan);
        check(!draft.running() && draft.plan() != null, "the plan that came after Stop does not take it back");
        draft.running(true);
        check(draft.running() && draft.resume(), "Continue does");
        draft.stopped();
        draft.running(false);
        check(!draft.running() && dir.list().length == 1, "nothing left of the mark at the end of the run");
        draft.stopped();
        draft.begin(WISH);
        check(draft.running(), "a new wish neither");
        draft.delete();
        draft.stopped();
        check(!draft.resume() && !dir.exists(), "no draft");
        draft.running(false);
        draft.begin(WISH);
        draft.plan(plan);
        for (int i = 0; i <= 6; i++) check(draft.picture(i).equals(ImageFiles.story(root, i)), "the picture process has the same path");

        write(draft.picture(1), "one");
        write(draft.picture(2), "");
        write(draft.sound(1), "rain");
        for (String part : new String[]{"drawing-page2.png", "drawing-page2.png.tmp", "rendering-sound2.wav", "looping-sound2.wav.tmp", "draft.json.tmp"}) {
            write(new File(dir, part), "half");
        }
        check(draft.pictures() == 1 && draft.exists(), "only whole pictures count");
        draft.clean();
        check(dir.list().length == 3 && !draft.picture(2).exists() && draft.picture(1).isFile() && draft.sound(1).isFile() && draft.plan() != null, "clean keeps what is finished, and an empty picture is not");
        draft.plan(plan);
        check(draft.pictures() == 0 && !draft.sound(1).exists() && draft.plan() != null, "another plan needs other pictures");

        byte[] good = Files.readAllBytes(state.toPath());
        for (String damaged : new String[]{"", "{\"version\":1,\"wish\":", "[]", "{\"version\":2,\"wish\":\"x\"}", "{\"version\":1}"}) {
            write(state, damaged);
            check(!draft.exists() && draft.wish() == null && draft.plan() == null && !draft.running(), "damaged: " + damaged);
        }
        write(state, new String(good, StandardCharsets.UTF_8).replace("cushion?", "sword?"));
        check(draft.exists() && draft.plan() == null, "a saved plan is checked again");
        write(state, "");
        write(draft.picture(3), "old");
        draft.begin("Another wish");
        check("Another wish".equals(draft.wish()) && draft.pictures() == 0, "a new wish leaves nothing of the last book");
        draft.delete();
        check(!dir.exists(), "deleted");

        // Saving, and a kill at each moment of it.
        root = Files.createTempDirectory("story-draft").toFile();
        dir = new File(root, "dream");
        File before = new File(root, "before");
        draft = ready(root);
        copy(dir, before);
        check(!draft.saving(), "not saving yet");
        String id = draft.save();
        StoryBook book = StoryBook.load(StoryBook.source(root, id));
        check(!dir.exists() && book.pages.size() == 6 && book.title.equals(plan.title), "saved, and the draft is gone");
        check(book.pages.get(0).sound == null && "sound2.wav".equals(book.pages.get(3).sound), "only sounds that were made");
        copy(before, dir);
        write(new File(dir, "book.json.tmp"), "{\"tit");
        check(!draft.saving() && id.equals(draft.save()), "killed while book.json was written");
        copy(before, dir);
        write(new File(dir, "book.json"), plan.book(page -> page == 2, page -> false));
        write(draft.sound(1), "came later");
        check(draft.saving() && id.equals(draft.save()) && StoryBook.list(root).size() == 1, "killed after the book was on the shelf: no second one");
        copy(before, dir);
        Files.delete(draft.picture(6).toPath());
        try {
            draft.save();
            throw new AssertionError("saved without a picture");
        } catch (IOException e) {
            check(StoryDraft.FULL.equals(e.getMessage()) && draft.exists() && !draft.saving() && draft.pictures() == 5, "a failed save keeps the draft");
        }
        try {
            File file = new File(root, "file");
            write(file, "in the way");
            new StoryDraft(file).begin(WISH);
            throw new AssertionError("began without a folder");
        } catch (IOException e) {
            check(StoryDraft.FULL.equals(e.getMessage()), "no room for the draft");
        }
        System.out.println("StoryDraftTest: " + n + " checks passed");
    }
}
