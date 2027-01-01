package com.thinkoff.tensorfold;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The one book in the making, in files/dream. A finished picture or sound file is the progress; nothing else counts pages.
 * Every file gets its name only when it is whole, so the app can be killed at any moment. Reads the disk each time: the
 * screen and the worker each have their own object. The worker is the only one that writes while it runs, but for stopped().
 */
final class StoryDraft {
    static final String FULL = "The book couldn’t be saved. Check the free storage.";
    private static final String STATE = "draft.json", BOOK = "book.json", STOPPED = "stopped";
    private static final int VERSION = 1;

    private final File files, dir;

    StoryDraft(File filesDir) {
        files = filesDir;
        dir = new File(filesDir, "dream");   // as in ImageFiles.story
    }

    /** Null when there is no draft, or none that can be read. */
    private JSONObject state() {
        try {
            JSONObject state = new JSONObject(new String(Files.readAllBytes(new File(dir, STATE).toPath()), StandardCharsets.UTF_8));
            return state.optInt("version") == VERSION && state.opt("wish") instanceof String ? state : null;
        } catch (IOException | JSONException e) {
            return null;
        }
    }

    private void write(String name, String text) throws IOException {
        File tmp = new File(dir, name + ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            if (!tmp.renameTo(new File(dir, name))) throw new IOException("rename");
        } catch (IOException e) {
            tmp.delete();
            throw new IOException(FULL, e);
        }
    }

    private void put(String key, Object value) throws IOException {
        JSONObject state = state();
        if (state == null) throw new IOException(FULL);
        try {
            state.put(key, value);
        } catch (JSONException impossible) {
            throw new AssertionError(impossible);
        }
        write(STATE, state.toString());
    }

    boolean exists() { return state() != null; }

    String wish() {
        JSONObject state = state();
        return state == null ? null : state.optString("wish");
    }

    /** Null until it is written, and when the rules of a newer app no longer accept it. */
    StoryPlan plan() {
        JSONObject state = state(), plan = state == null ? null : state.optJSONObject("plan");
        if (plan == null) return null;
        try {
            return StoryPlan.parse(plan.toString(), state.optString("wish"));
        } catch (StoryPlan.Problem e) {
            return null;
        }
    }

    /** True from the button until the book is ready, Stop or an error. True with nothing at work: the app was killed. */
    boolean running() {
        JSONObject state = state();
        return state != null && state.optBoolean("running") && !new File(dir, STOPPED).exists();
    }

    /**
     * Stop was pressed, from any thread. The worker writes running(false) only when its step has ended, and the app may be
     * closed before that. A file of its own, since two threads must not write the state.
     */
    void stopped() {
        try {
            new File(dir, STOPPED).createNewFile();
        } catch (IOException ignored) {
            // No folder: nothing to go on with.
        }
    }

    /**
     * Whether to go on without being asked after the app was killed. Not twice without anything new in between, or a step
     * that closes the app would close it each time it is opened. After such a no it counts as stopped, and only the person
     * lets it go on. Only the voice is left out instead: without it the book is ready.
     */
    boolean resume() {
        JSONObject state = state();
        if (!running()) return false;
        int made = (state.optJSONObject("plan") == null ? 0 : 1) + pictures() + (finished(picture(0)) ? 1 : 0) + (saving() ? 1 : 0);
        for (int i = 0; i <= StoryPlan.PAGES; i++) made += (i > 0 && finished(sound(i)) ? 1 : 0) + (finished(voice(i)) ? 1 : 0);
        try {
            if (state.optInt("resumed", -1) == made) {
                if (state.optBoolean("speaking") && !silent() && !saving()) {
                    put("silent", true);
                    return true;
                }
                running(false);
                return false;
            }
            put("resumed", made);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    void begin(String wish) throws IOException {
        delete();
        dir.mkdirs();
        try {
            write(STATE, new JSONObject().put("version", VERSION).put("wish", wish).put("running", true)
                    .put("plan", JSONObject.NULL).toString());
        } catch (JSONException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** Pictures of another plan show other characters, so they go first. */
    void plan(StoryPlan plan) throws IOException {
        clear(false);
        put("plan", plan.json());
    }

    void running(boolean on) throws IOException {
        JSONObject state = state();
        File mark = new File(dir, STOPPED);
        if (on) mark.delete();   // the person lets it go on
        if (state == null ? on : state.optBoolean("running") != on) put("running", on);
        if (!on) mark.delete();
    }

    /** The pictures and sounds are done, and the voice begins. */
    void speaking() throws IOException { put("speaking", true); }

    /** The app was closed twice at the same recording. This book gets no more of them while it is made. */
    boolean silent() {
        JSONObject state = state();
        return state != null && state.optBoolean("silent");
    }

    /** 0: the characters, which are no page of the book. */
    File picture(int page) { return new File(dir, StoryPlan.pictureName(page)); }

    File sound(int page) { return new File(dir, StoryPlan.soundName(page)); }

    /** The recorded narration; 0: the title. */
    File voice(int page) { return new File(dir, StoryBook.voiceName(page)); }

    /** What the recorded voice reads of this book, or null: no plan yet, or a language it does not speak. */
    StoryVoice.Reading reading() {
        StoryPlan plan = plan();
        if (plan == null || !StoryVoice.speaks(plan.language)) return null;
        return new StoryVoice.Reading() {
            @Override public String book() { return null; }
            @Override public int pages() { return StoryPlan.PAGES; }
            @Override public String text(int n) { return n == 0 ? plan.title : plan.pages.get(n - 1).narration; }
            @Override public File file(int n) { return voice(n); }
            @Override public void clean() { StoryDraft.this.clean(); }
            @Override public void recorded() {}
        };
    }

    static boolean finished(File file) { return file.isFile() && file.length() > 0; }

    /** How many pictures are finished. */
    int pictures() {
        int n = 0;
        for (int i = 1; i <= StoryPlan.PAGES; i++) if (finished(picture(i))) n++;
        return n;
    }

    /** What a killed media process left half done, and media without a byte in it after a crash of the whole phone. */
    void clean() {
        File[] all = dir.listFiles();
        if (all == null) return;
        for (File f : all) {
            if (f.getName().matches("(?:drawing-|rendering-|looping-|speaking-).*|.*\\.tmp")
                    || f.length() == 0 && f.getName().matches("(?:page|sound|voice)\\d\\..*")) f.delete();
        }
    }

    /** Saving had begun when the app was killed: nothing may be made any more, or the shelf gets the book twice. */
    boolean saving() { return finished(new File(dir, BOOK)); }

    /** Puts the book on the shelf and returns its id. The id comes from the bytes, so a second try gives the same book. */
    String save() throws IOException {
        File book = new File(dir, BOOK);
        String id;
        try {
            if (!saving()) write(BOOK, plan().book(page -> finished(sound(page)), page -> finished(voice(page))));
            StoryBook.Source source = name -> new FileInputStream(new File(dir, name));
            id = StoryBook.load(source).save(files, source);
        } catch (IOException | RuntimeException e) {
            book.delete();   // written again next time, with what is there then
            throw new IOException(FULL, e);
        }
        delete();
        return id;
    }

    void delete() { clear(true); }

    /** The state goes first: killed halfway, this must not look like a book with missing pages. */
    private void clear(boolean state) {
        if (state) new File(dir, STATE).delete();
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) if (!f.getName().equals(STATE) && (state || !f.getName().equals(STOPPED))) f.delete();
        if (state) dir.delete();
    }
}
