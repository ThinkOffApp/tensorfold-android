package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Collections;
import java.util.Random;

/**
 * From the wish to the book on the shelf, one step after the other on one worker thread. What is finished on disk is never
 * made again, so the same run() starts a book and goes on with one. No Android in here; the phone's part is Phone.
 */
final class StoryMaker {
    /**
     * What only the phone can do. An IOException carries a text for people and ends the run. Each call returns after its
     * work has ended, and a media call after its process is dead. After stop() every call returns soon, also one that
     * starts only then.
     */
    interface Phone {
        /** Whether the models are here. {@code needsPlan}: the chat model is needed too. */
        void check(boolean needsPlan) throws IOException;
        /** Takes the engine, for the whole run. */
        void begin() throws IOException;
        /** {@code exact}: written by the whole model, about three times slower than in Fast Mode. */
        String chat(String system, String user, boolean exact) throws IOException;
        /** The chat model leaves the memory, or this throws. */
        void unload() throws IOException;
        /** Leaves the finished file in the draft, or nothing. Picture 0, the characters, comes first: it is the reference of all pages. */
        void picture(int page, String prompt, long seed, Listener steps) throws IOException;
        boolean hasSound();
        void sound(int page, String cue, long seed) throws IOException;
        /** The recorded voice is on this phone, and this phone can run it. */
        boolean hasVoice();
        /** Records text n of {@code reading} into its file, or leaves nothing. Its process says it once more when a check fails. */
        void voice(StoryVoice.Reading reading, int n, long seed, Listener steps) throws IOException;
        /** From any thread. */
        void stop();
        /** Gives the engine back. Called once when begin() was called, also when that failed. */
        void end();
    }

    interface Listener { void progress(String text, int done, int total); }

    /** With a book: ready, and perhaps a note. With an error: what to tell. With neither: stopped, and the note tells how far. */
    static final class Result {
        final String book, error, note;

        Result(String book, String error, String note) {
            this.book = book;
            this.error = error;
            this.note = note;
        }
    }

    private static final class Stopped extends Exception { }

    /** The longest answer that goes along with the second request: prompt, answer and new answer share 4096 tokens. */
    static final int ANSWER = 2900;
    private static final String FAILED = "Something went wrong. Everything finished is kept. Continue later.";

    /** Null when a finished book gets its voice. */
    private final StoryDraft draft;
    private final StoryVoice.Reading finished;
    private final Phone phone;
    private final Listener listener;
    private final Random random = new Random();
    private volatile boolean stopped;
    private boolean ended;
    /** A media process may still be alive, so no other one may start. */
    private boolean blocked;

    StoryMaker(StoryDraft draft, Phone phone, Listener listener) { this(draft, null, phone, listener); }

    /** Records the voice of a book that is on the shelf. Its result always has that book. */
    StoryMaker(StoryVoice.Reading finished, Phone phone, Listener listener) { this(null, finished, phone, listener); }

    private StoryMaker(StoryDraft draft, StoryVoice.Reading finished, Phone phone, Listener listener) {
        this.draft = draft;
        this.finished = finished;
        this.phone = phone;
        this.listener = listener;
    }

    /** From any thread. Pressed while the book is being saved, the book still gets ready. */
    void stop() {
        synchronized (this) {
            if (stopped || ended) return;
            stopped = true;
            listener.progress("Stopping…", 0, 0);
        }
        if (draft != null) draft.stopped();   // on the disk at once: the app may be closed before this step ends
        phone.stop();
    }

    private synchronized void progress(String text, int done, int total) {
        if (!stopped) listener.progress(text, done, total);
    }

    private void go() throws Stopped {
        if (stopped) throw new Stopped();
    }

    /** On the worker, once. The draft has its wish already. */
    Result run() { return draft == null ? readAloud() : make(); }

    private Result make() {
        boolean begun = false;
        try {
            draft.running(true);
            if (stopped) draft.stopped();   // pressed before this line, which has just taken it back
            String note = null;
            if (!draft.saving()) {
                StoryPlan plan = draft.plan();
                String refused = plan == null ? StoryRules.wish(draft.wish()) : null;
                if (refused != null) throw new IOException(refused);
                go();
                phone.check(plan == null);
                go();
                begun = true;
                phone.begin();
                go();
                if (plan == null) plan = write(draft.wish());
                go();
                phone.unload();   // also with a plan from the disk: a chat may have left its model open
                draw(plan);
                note = sounds(plan);
                go();
                String voice = narration();
                if (voice != null) note = (note == null ? "" : note + " ") + voice;
            }
            progress("Putting the book together…", 0, 0);
            return new Result(draft.save(), null, note);
        } catch (Stopped e) {
            return stoppedNote();
        } catch (IOException e) {
            return stopped ? stoppedNote() : new Result(null, e.getMessage(), null);
        } catch (RuntimeException | LinkageError e) {
            return stopped ? stoppedNote() : new Result(null, FAILED, null);
        } finally {
            synchronized (this) { ended = true; }
            try {
                if (begun) phone.end();
            } finally {
                rest();
            }
        }
    }

    /** The pages are already on the shelf, so an error or Stop costs only what is not recorded yet. */
    private Result readAloud() {
        boolean begun = false;
        String note = null;
        try {
            go();
            if (!phone.hasVoice()) throw new IOException("Download the story voice in Settings → Model → Story voice first.");
            begun = true;
            phone.begin();
            go();
            phone.unload();
            voices(finished);
            note = missing(finished);
        } catch (Stopped e) {
            note = "Stopped. The pages that were recorded keep their voice.";
        } catch (IOException e) {
            note = stopped ? "Stopped. The pages that were recorded keep their voice." : e.getMessage();
        } catch (RuntimeException | LinkageError e) {
            note = "Something went wrong. The pages that were recorded keep their voice.";
        } finally {
            synchronized (this) { ended = true; }
            try {
                if (begun) phone.end();
            } finally {
                try {
                    if (begun) finished.clean();
                } catch (IOException ignored) {
                    // The book was deleted meanwhile, or the next run cleans it.
                }
            }
        }
        return new Result(finished.book(), null, note);
    }

    /**
     * The voice of a new book. The pictures are ready, so from here on nothing keeps the book from the shelf, and there it
     * can get the rest of its voice at any time: Stop and every error end the voice only. Returns the note.
     */
    private String narration() {
        StoryVoice.Reading reading = null;
        try {
            if (blocked || (reading = draft.reading()) == null || !phone.hasVoice()) return null;
            if (!draft.silent()) {
                draft.speaking();
                voices(reading);
            }
        } catch (Stopped | IOException | RuntimeException | LinkageError e) {
            // The note tells what is missing.
        }
        try {
            String missing = reading == null ? null : missing(reading);
            return missing == null || !stopped ? missing : "Stopped. The book is ready. “Record a voice for this book” records the rest.";
        } catch (IOException e) {
            return null;
        }
    }

    /** What has no recording, in words for people, or null. Nothing else reads the title. */
    private static String missing(StoryVoice.Reading reading) throws IOException {
        int pages = 0;
        for (int n = 1; n <= reading.pages(); n++) if (missing(reading, n)) pages++;
        if (pages == reading.pages()) return "The voice couldn’t be recorded. The phone’s own voice reads this book.";
        return pages > 0 ? "Some pages are read by the phone’s own voice." : missing(reading, 0) ? "Only the title has no recording." : null;
    }

    private static boolean missing(StoryVoice.Reading reading, int n) throws IOException {
        File file = reading.file(n);
        return file != null && !StoryDraft.finished(file);
    }

    /**
     * The title and every page that has no recording yet, one process after the other. A page that fails is left to the
     * phone's own voice; two in a row, and the voice does not work here.
     */
    private void voices(StoryVoice.Reading reading) throws IOException, Stopped {
        reading.recorded();   // also what was finished when the app was killed, or when the storage was full
        int failed = 0;
        for (int n = 0; n <= reading.pages() && failed < 2 && !blocked; n++) {
            if (!missing(reading, n)) continue;
            File file = reading.file(n);
            go();
            reading.clean();
            String text = n == 0 ? "Recording the title" : "Voice " + n + " of " + reading.pages();
            progress(text, 0, 0);
            try {
                phone.voice(reading, n, random.nextInt(Integer.MAX_VALUE - 1), (ignored, done, total) -> progress(text, done, total));
            } catch (IOException | RuntimeException e) {
                blocked = true;
            }
            if (StoryDraft.finished(file)) {
                failed = 0;
                reading.recorded();
            } else failed++;
            go();
        }
    }

    private Result stoppedNote() {
        return new Result(null, null, "Stopped. " + draft.pictures() + " of " + StoryPlan.PAGES + " pictures are ready.");
    }

    private void rest() {
        if (!draft.exists()) return;
        draft.clean();
        try {
            draft.running(false);
        } catch (IOException ignored) {
            // It then goes on by itself the next time, which loses nothing.
        }
    }

    /** One request to the chat model and what to do with its answer. */
    private interface Reader<T> { T read(String answer) throws StoryPlan.Problem; }

    private interface Wants<T> { List<String> of(T result); }

    /**
     * The engine has no randomness: only a second request that names the mistake can give another answer. A result that
     * is only weaker than it could be is kept, in case the second one is no better.
     */
    private <T> T ask(String text, String system, String first, String form, Reader<T> reader, Wants<T> wants) throws IOException, Stopped {
        String user = first, word = null;
        T weaker = null;
        for (int i = 0; i < 2; i++) {
            go();
            progress(text, 0, 0);
            String answer = phone.chat(system, user, !StoryPrompt.LOOK_FORM.equals(form)), problem;
            go();
            try {
                T result = reader.read(answer);
                List<String> more = wants.of(result);
                if (more.isEmpty()) return result;
                if (weaker == null || more.size() < wants.of(weaker).size()) weaker = result;
                problem = String.join(" ", more);
            } catch (StoryPlan.Problem e) {
                problem = e.getMessage();
                word = e.word;
            }
            user = StoryPrompt.again(first, answer.length() > ANSWER ? null : answer, problem, form);
        }
        if (weaker != null) return weaker;
        throw new IOException(word == null ? "The story couldn’t be written. Try other words for your wish."
                : "The story couldn’t be written. A bedtime story here leaves out “" + word + "”, and this one came back to it. Try another wish.");
    }

    /** A second reading. Never worth another request: when its answer is no better or no story at all, the first one stays. */
    private StoryText mend(StoryText story, String wish, String language) throws IOException, Stopped {
        go();
        String answer = phone.chat(StoryPrompt.edit(), StoryPrompt.draft(wish, story), true);
        go();
        try {
            StoryText text = StoryText.parse(answer);
            text = story.with(text.title.isEmpty() ? story.title : text.title, text.pages);
            StoryPlan.check(text, wish, language);
            return text.wants(language).size() > story.wants(language).size() ? story : text;
        } catch (StoryPlan.Problem e) {
            return story;
        }
    }

    /**
     * The story first, by itself, and read once more; then its translation, because the model tells better stories in English; and the pictures
     * last, from the English one. They never share one answer: a model that fills in a form tells no story.
     */
    private StoryPlan write(String wish) throws IOException, Stopped {
        String language = StoryLanguage.wanted(wish), draftLanguage = language == null ? null : "en";
        boolean translate = language != null && !language.equals("en");
        String first = StoryPrompt.user(wish, StoryRules.bedtime(wish) ? StoryRules.scenes(wish, false) : Collections.emptyList())
                + StoryPrompt.names(wish, random) + (translate ? StoryPrompt.IN_ENGLISH : "");
        StoryText story = ask("Writing the story…", StoryPrompt.story(), first, StoryPrompt.STORY_FORM, answer -> {
            StoryText text = StoryText.parse(answer);
            StoryPlan.check(text, wish, draftLanguage);
            return text;
        }, text -> text.wants(draftLanguage));
        story = mend(story, wish, draftLanguage);
        StoryText english = story;
        StoryText told = !translate ? story : ask("Writing the story…", StoryPrompt.translate(StoryLanguage.name(language)), story.told(), StoryPrompt.TOLD_FORM, answer -> {
            StoryText text = StoryText.parse(answer);
            StoryPlan.check(text, wish, language);
            return text;
        }, text -> text.wants(language));
        StoryPlan plan = ask("Planning the pictures…", StoryPrompt.look(), StoryPrompt.notes(english), StoryPrompt.LOOK_FORM,
                answer -> StoryPlan.parse(StoryPlan.join(answer, told, language), wish), ignored -> Collections.emptyList());
        draft.plan(plan);
        return plan;
    }

    private void draw(StoryPlan plan) throws IOException, Stopped {
        for (int page = 0; page <= StoryPlan.PAGES; page++) {
            File file = draft.picture(page);
            String text = page == 0 ? "Drawing the characters" : "Picture " + page + " of " + StoryPlan.PAGES;
            long seed = random.nextInt(Integer.MAX_VALUE - 1);
            for (int i = 0; i < 2 && !StoryDraft.finished(file); i++) {
                go();
                draft.clean();
                progress(text, 0, 0);
                phone.picture(page, plan.picturePrompt(page), seed + i, (ignored, done, total) -> progress(text, done, total));
            }
            go();
            if (!StoryDraft.finished(file)) {
                throw new IOException((page == 0 ? "The characters" : "Picture " + page) + " couldn’t be drawn. Everything finished is kept. Continue later.");
            }
        }
    }

    /** One file for all pages with the same cue, tried once in a run. The book never waits for one. Returns the note. */
    private String sounds(StoryPlan plan) throws Stopped {
        int total = 0, made = 0, n = 0;
        for (int page = 1; page <= StoryPlan.PAGES; page++) {
            if (plan.soundPage(page) != page) continue;
            total++;
            if (StoryDraft.finished(draft.sound(page))) made++;
        }
        if (made == total) return null;
        if (!phone.hasSound()) {
            return made == 0 ? "Made without sounds: the sound model isn’t on this phone." : "Some pages have no sound.";
        }
        for (int page = 1; page <= StoryPlan.PAGES; page++) {
            if (plan.soundPage(page) != page) continue;
            n++;
            File file = draft.sound(page);
            if (StoryDraft.finished(file)) continue;
            go();
            draft.clean();
            progress("Sound " + n + " of " + total, 0, 0);
            try {
                phone.sound(page, plan.pages.get(page - 1).sound, random.nextInt(Integer.MAX_VALUE));
            } catch (IOException | RuntimeException e) {
                blocked = true;   // saving needs no model
                break;
            }
            if (!file.isFile()) continue;
            if (StorySound.good(file)) made++;
            else file.delete();
        }
        return made == total ? null : "Some pages have no sound.";
    }
}
