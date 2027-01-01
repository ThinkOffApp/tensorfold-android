package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/** The whole way from a wish to a book with a phone that isn't there: slips, failures, Stop and a kill at every step. */
public final class StoryMakerTest {
    private static final String WISH = "Make a bedtime story of two cats on a rainy camping trip with pictures, narration and sound";
    private static final String STORY = StoryPlanTest.STORY, LOOK = StoryPlanTest.LOOK;
    private static final String FINNISH = "STORY\nTitle: Kissat ja järven tähti\n1. “Haluaisin nähdä tähden”, sanoi Pip hiljaa ja katsoi ylös.\n2. Miso avasi teltan oven ja näki ensin vain märän metsän.\n"
            + "3. Pip käveli rantaan asti, mutta pilvi oli vielä järven päällä.\n4. “Katso vettä”, sanoi Miso. Järvessä kimalteli pieni tähti.\n"
            + "5. Kissat istuivat laiturilla ja laskivat tähtiä yhdestä kymmeneen.\n6. “Hyvää yötä, tähti”, kuiskasi Pip ja painoi päänsä tyynyyn.";
    private static int n;

    private static void expect(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        n++;
    }

    /** Checks the order while it plays the phone. Writes media the way the services do: half a file, then a rename. */
    private static class Fake implements StoryMaker.Phone {
        final File root;
        final StoryDraft draft;
        final List<String> calls = new ArrayList<>(), shown = new ArrayList<>(), prompts = new ArrayList<>(), users = new ArrayList<>(), systems = new ArrayList<>();
        final List<Long> seeds = new ArrayList<>();
        final List<String> voices = new ArrayList<>();
        /** Not the draft but a book on the shelf gets its voice. */
        String shelf;
        /** How often each picture or sound still fails. */
        final Map<String, Integer> fails = new HashMap<>();
        List<String> answers = new ArrayList<>(Arrays.asList(STORY, STORY, LOOK));
        boolean soundModel = true, brokenSound, late, voiceModel;
        String throwAt, crashAt;
        /** Stop during this call, or null. */
        int stopAt = -1;
        /** Called when a call begins, and in the middle of each media job. */
        Runnable watch = () -> { };
        StoryMaker maker;
        StoryMaker.Result result;
        boolean engine, unloaded, working, stopped;

        Fake(File root) {
            this.root = root;
            draft = new StoryDraft(root);
        }

        Fake run() {
            StoryMaker.Listener listener = (text, done, total) -> {
                shown.add(text + (total > 0 ? " " + done + "/" + total : ""));
                if (text.startsWith("Putting")) watch.run();
            };
            try {
                maker = shelf == null ? new StoryMaker(draft, this, listener) : new StoryMaker(StoryVoice.saved(root, shelf), this, listener);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            result = maker.run();
            expect(!working && !engine, "nothing left at work");
            expect(!draft.running(), "not running any more");
            return this;
        }

        private void call(String name) throws IOException {
            expect(!working, "two calls at once: " + name);
            expect(!stopped, "a new step after Stop: " + name);
            calls.add(name);
            watch.run();
            if (calls.size() - 1 == stopAt) maker.stop();
            if (name.equals(throwAt)) throw new IOException("Told by " + name + ".");
            if (name.equals(crashAt)) throw new IllegalStateException("bug");
        }

        @Override public void check(boolean needsPlan) throws IOException { call(needsPlan ? "check plan" : "check"); }

        @Override public void begin() throws IOException {
            call("begin");
            expect(!engine, "engine taken once");
            engine = true;
        }

        @Override public String chat(String system, String user, boolean exact) throws IOException {
            expect(engine && !unloaded, "chat before unload");
            expect(exact != StoryPrompt.look().equals(system), "the story by the exact model, the pictures in Fast Mode");
            systems.add(system);
            users.add(user);
            call("chat");
            String answer = answers.remove(0);
            return stopped ? answer.substring(0, answer.length() / 3) : answer;
        }

        @Override public void unload() throws IOException {
            expect(engine, "unload within the turn");
            call("unload");
            unloaded = true;
        }

        private void media(String name, File file, String half, long seed) throws IOException {
            expect(engine && unloaded, "no media beside the chat model");
            expect(!file.exists(), "never made again: " + name);
            expect(shelf != null || draft.running(), "running in the draft");
            seeds.add(seed);
            call(name);
            working = true;
            try {
                Files.write(new File(file.getParentFile(), half + file.getName() + ".tmp").toPath(), new byte[]{1});
                watch.run();
                int left = fails.getOrDefault(name, 0);
                if (left > 0) fails.put(name, left - 1);
                if (left > 0 || stopped && !late) return;
                File whole = new File(file.getParentFile(), half + file.getName());
                if (half.startsWith("draw") || half.startsWith("speak")) Files.write(whole.toPath(), (name + " " + seed).getBytes("UTF-8"));
                else if (brokenSound) StorySoundTest.write(whole, (i, r) -> -0.96);
                else StorySoundTest.noise(whole);
                expect(whole.renameTo(file), "rename");
            } finally {
                working = false;
            }
        }

        @Override public void picture(int page, String prompt, long seed, StoryMaker.Listener steps) throws IOException {
            expect(page == 0 || draft.picture(0).isFile(), "the characters come first");
            prompts.add(prompt);
            if (!stopped) steps.progress("", 1, 4);
            media(page == 0 ? "characters" : "picture " + page, draft.picture(page), "drawing-", seed);
        }

        @Override public boolean hasSound() { return soundModel; }

        @Override public void sound(int page, String cue, long seed) throws IOException {
            expect(draft.pictures() == 6, "sounds after the pictures");
            expect(cue.equals(draft.plan().pages.get(page - 1).sound), "cue");
            media("sound " + page, draft.sound(page), "rendering-", seed);
        }

        @Override public boolean hasVoice() { return voiceModel; }

        @Override public void voice(StoryVoice.Reading reading, int n, long seed, StoryMaker.Listener steps) throws IOException {
            if (!stopped) steps.progress("", 500, 1000);
            File file = reading.file(n);
            expect(!reading.text(n).isEmpty() && file.getName().equals("voice" + n + ".wav"), "text and file " + n);
            voices.add(reading.text(n));
            media("voice " + n, file, "speaking-", seed);
        }

        @Override public void stop() {
            expect(!stopped, "told to stop once");
            stopped = true;
        }

        @Override public void end() {
            expect(!working, "engine given back after the last process");
            calls.add("end");
            engine = false;
        }

        StoryBook book() throws IOException { return StoryBook.load(StoryBook.source(root, result.book)); }

        int count(String prefix) {
            int found = 0;
            for (String c : calls) if (c.startsWith(prefix)) found++;
            return found;
        }

        String stateOfPages() {
            StringBuilder out = new StringBuilder();
            for (int i = 1; i <= 6; i++) out.append(StoryDraft.finished(draft.picture(i)) ? i : 0);
            return out.toString();
        }
    }

    private static Fake fresh() throws IOException {
        File root = Files.createTempDirectory("story-maker").toFile();
        Fake fake = new Fake(root);
        fake.draft.begin(WISH);
        return fake;
    }

    /** The next run of the app with the same folder. */
    private static Fake again(File root) { return new Fake(root); }

    private static final List<String> ALL = Arrays.asList("check plan", "begin", "chat", "chat", "chat", "unload", "characters", "picture 1", "picture 2", "picture 3",
            "picture 4", "picture 5", "picture 6", "sound 1", "sound 2", "sound 5", "end");

    public static void main(String[] args) throws Exception {
        whole();
        plans();
        failures();
        stops();
        stopThenKilled();
        restarts();
        voices();
        later();
        System.out.println("StoryMakerTest: " + n + " checks passed");
    }

    private static void whole() throws Exception {
        Fake f = fresh().run();
        expect(f.systems.equals(Arrays.asList(StoryPrompt.story(), StoryPrompt.edit(), StoryPrompt.look())), "the story first, then its pictures");
        expect(f.calls.equals(ALL), "order of the steps: " + f.calls);
        expect(f.result.error == null && f.result.note == null && f.book().pages.size() == 6 && !f.draft.exists(), "one wish in, one book out");
        String[] sounds = {"sound1.wav", "sound2.wav", "sound2.wav", "sound2.wav", "sound5.wav", null};
        for (int i = 0; i < 6; i++) expect(java.util.Objects.equals(sounds[i], f.book().pages.get(i).sound), "sound of page " + (i + 1));
        expect(f.shown.equals(Arrays.asList("Writing the story…", "Planning the pictures…", "Drawing the characters", "Drawing the characters 1/4", "Picture 1 of 6", "Picture 1 of 6 1/4", "Picture 2 of 6", "Picture 2 of 6 1/4",
                "Picture 3 of 6", "Picture 3 of 6 1/4", "Picture 4 of 6", "Picture 4 of 6 1/4", "Picture 5 of 6", "Picture 5 of 6 1/4",
                "Picture 6 of 6", "Picture 6 of 6 1/4", "Sound 1 of 3", "Sound 2 of 3", "Sound 3 of 3", "Putting the book together…")), "progress: " + f.shown);
        StoryPlan plan = StoryPlan.parse(StoryPlanTest.EXAMPLE, WISH);
        for (int i = 0; i < 6; i++) {
            expect(f.prompts.get(i + 1).equals(plan.picturePrompt(i + 1)), "prompt of picture " + (i + 1));
            for (String look : plan.characters) expect(f.prompts.get(i + 1).contains(look) && f.prompts.get(0).contains(look), "look word for word");
            expect(f.prompts.get(i + 1).contains(plan.style) && f.prompts.get(i + 1).endsWith(StoryPrompt.PICTURE_END), "style word for word");
        }
        f.maker.stop();
        expect(!f.stopped, "Stop after the end does nothing");
    }

    private static void plans() throws Exception {
        String broken = LOOK.substring(0, 700), half = STORY.substring(0, STORY.indexOf("4. "));
        Fake f = fresh();
        f.answers = new ArrayList<>(Arrays.asList(half, STORY, STORY, broken, "```json\n" + LOOK + "\n```"));
        f.run();
        expect(f.result.book != null && f.count("chat") == 5, "each request may be asked once more: " + f.result.error);
        String first = f.users.get(0);
        expect(first.matches(java.util.regex.Pattern.quote(StoryPrompt.user(WISH, Collections.emptyList()))
                + "\nNames for this story, only as many as it needs: [A-Z][a-z]+(, [A-Z][a-z]+){3}\\. A name in the wish stays as it is\\."), "four names with the first request: " + first);
        expect(f.users.get(1).equals(StoryPrompt.again(first, half, "There are 3 pages, but there must be exactly 6, each on one line that starts with its number.",
                StoryPrompt.STORY_FORM)), "the second request holds the answer and names the mistake: " + f.users.get(1));
        expect(f.users.get(2).equals(StoryPrompt.draft(WISH, StoryText.parse(STORY))) && f.users.get(3).equals(StoryPrompt.notes(StoryText.parse(STORY))) && f.users.get(4).equals(StoryPrompt.again(f.users.get(3), broken,
                "The answer ends before the JSON object is complete, so write shorter texts.", StoryPrompt.LOOK_FORM)), "only the pictures again, the story stays");

        // A story without a word is asked for once more, and it is a book all the same.
        String title = "Miso and Pip Hear the Rain", quiet = STORY.replaceAll(" “[^”]*”[^\n.]*\\.", ""), other = quiet.replace(title, "The Second Story");
        expect(!quiet.contains("“") && !quiet.equals(other), "the test story is silent");
        String[][] tries = {{quiet, STORY.replace(title, "They Speak")}, {quiet, other}, {quiet, half}, {half, quiet}};
        String[] titles = {"They Speak", title, title, title};
        for (int i = 0; i < tries.length; i++) {
            f = fresh();
            f.answers = new ArrayList<>(Arrays.asList(tries[i]));
            f.answers.add("I would change nothing.");
            f.answers.add(LOOK);
            f.run();
            expect(f.result.book != null && titles[i].equals(f.book().title) && f.count("chat") == 4, "silent story " + i + ": " + f.result.error);
        }

        f = fresh();
        StringBuilder endless = new StringBuilder(half);
        while (endless.length() <= StoryMaker.ANSWER) endless.append("rain ");
        f.answers = new ArrayList<>(Arrays.asList(endless.toString(), STORY, STORY, LOOK));
        f.run();
        expect(f.result.book != null && f.users.get(1).length() < 1500, "an endless answer does not go along");

        // A Finnish wish: the story in English, its Finnish words, and the pictures from the English one.
        f = new Fake(Files.createTempDirectory("story-maker").toFile());
        f.draft.begin("tee iltasatu kahdesta kissasta sateisella telttaretkellä");
        f.answers = new ArrayList<>(Arrays.asList(STORY, STORY, STORY, FINNISH, LOOK));
        f.run();
        expect(f.result.book != null && f.book().title.equals("Kissat ja järven tähti") && f.book().language.equals("fi"), "a Finnish book: " + f.result.error);
        expect(f.systems.equals(Arrays.asList(StoryPrompt.story(), StoryPrompt.edit(), StoryPrompt.translate("Finnish"), StoryPrompt.translate("Finnish"), StoryPrompt.look())), "translated, and once more when it was still English");
        expect(f.users.get(0).endsWith(StoryPrompt.IN_ENGLISH) && f.users.get(2).equals(StoryText.parse(STORY).told()) && f.users.get(4).equals(StoryPrompt.notes(StoryText.parse(STORY))), "what each of them reads");

        // The second reader mends the story, but never makes it worse.
        String mended = STORY.replace("Where was his blue cushion?", "His blue cushion was gone.");
        String[][] readings = {{mended, "His blue cushion was gone."}, {mended.replaceFirst("Title: [^\n]*\n", ""), "His blue cushion was gone."},
                {mended.replace("Then Pip", "Pip was lost. Then Pip"), "Where was"}, {quiet, "Where was"}, {half, "Where was"}};
        for (int i = 0; i < readings.length; i++) {
            f = fresh();
            f.answers = new ArrayList<>(Arrays.asList(STORY, readings[i][0], LOOK));
            f.run();
            expect(f.result.book != null && f.book().title.equals(title) && f.book().pages.get(2).narration.contains(readings[i][1]), "second reading " + i + ": " + f.result.error);
        }

        f = new Fake(Files.createTempDirectory("story-maker").toFile());
        f.draft.begin("A bedtime story about a puppy who gets lost in the forest");
        String lost = STORY.replace("Then Pip looked around.", "Pip was lost.");
        f.answers = new ArrayList<>(Arrays.asList(lost, lost));
        f.run();
        expect(f.users.get(0).contains("must not hold these words of the wish: \"gets lost\""), "the model is told beforehand: " + f.users.get(0));
        expect(f.result.error.contains("“was lost”") && f.count("chat") == 2, "the person is told which word: " + f.result.error);

        f = fresh();
        f.answers = new ArrayList<>(Arrays.asList(STORY, STORY, LOOK.replace("small lamp", "campfire"), broken, LOOK));
        f.run();
        expect(f.result.book == null && f.result.error.startsWith("The story couldn’t be written.") && f.count("chat") == 4, "asks again at most once: " + f.result.error);
        expect(f.count("unload") == 0 && f.count("picture") == 0 && f.count("end") == 1 && WISH.equals(f.draft.wish()), "nothing drawn without a plan");

        File root = Files.createTempDirectory("story-maker").toFile();
        f = new Fake(root);
        f.draft.begin("a naked person");
        f.run();
        expect(StoryRules.wish("a naked person").equals(f.result.error) && f.calls.isEmpty(), "a refused wish reaches no model");
    }

    private static void failures() throws Exception {
        Fake f = fresh();
        f.fails.put("picture 3", 1);
        f.run();
        expect(f.result.book != null && f.result.note == null && f.count("picture 3") == 2 && f.count("picture") == 7, "one retry");
        expect(!f.seeds.get(3).equals(f.seeds.get(4)) && f.prompts.get(3).equals(f.prompts.get(4)), "same prompt, another seed");

        f = fresh();
        f.fails.put("picture 3", 2);
        f.run();
        expect("Picture 3 couldn’t be drawn. Everything finished is kept. Continue later.".equals(f.result.error) && f.result.book == null, "two failures");
        expect(f.count("picture 3") == 2 && f.count("picture 4") == 0 && f.count("end") == 1 && f.stateOfPages().equals("120000"), "the rest is kept");
        expect(new File(f.root, "dream").list().length == 4, "no half picture left");
        Fake next = again(f.root).run();
        expect(next.result.book != null && next.count("chat") == 0 && next.count("picture") == 4 && next.calls.get(0).equals("check")
                && next.calls.contains("unload"), "goes on with picture 3");

        f = fresh();
        f.fails.put("characters", 2);
        f.run();
        expect("The characters couldn’t be drawn. Everything finished is kept. Continue later.".equals(f.result.error) && f.count("picture") == 0, "no page without the characters");
        next = again(f.root).run();
        expect(next.result.book != null && next.count("characters") == 1 && next.count("picture") == 6
                && !new File(next.root, "books/" + next.result.book + "/page0.png").exists(), "the characters are no page of the book");

        // The phone itself went down just after a picture got its name: the file is there, with nothing in it.
        f = fresh();
        f.fails.put("picture 3", 2);
        f.run();
        for (String name : new String[]{"page2.png", "page3.png", "sound1.wav"}) Files.write(new File(f.root, "dream/" + name).toPath(), new byte[0]);
        next = again(f.root).run();
        expect(next.result.book != null && next.result.note == null && next.count("picture") == 5 && next.count("sound") == 3, "empty files are made again");

        f = fresh();
        f.fails.put("sound 2", 9);
        f.run();
        expect(f.result.book != null && "Some pages have no sound.".equals(f.result.note) && f.count("sound 2") == 1 && f.count("sound 5") == 1, "one sound fails");
        expect("sound1.wav".equals(f.book().pages.get(0).sound) && f.book().pages.get(2).sound == null
                && "sound5.wav".equals(f.book().pages.get(4).sound), "the book without that sound");

        f = fresh();
        f.brokenSound = true;
        f.run();
        expect(f.result.book != null && "Some pages have no sound.".equals(f.result.note) && f.book().pages.get(0).sound == null, "a constant level is no sound");

        f = fresh();
        f.throwAt = "sound 1";
        f.run();
        expect(f.result.book != null && f.result.note != null && f.count("sound") == 1, "no other sound beside a process that did not close");

        f = fresh();
        f.crashAt = "sound 2";
        f.run();
        expect(f.result.book != null && f.count("sound") == 2, "a crash in a sound still gives the book");

        f = fresh();
        f.soundModel = false;
        f.run();
        expect(f.result.book != null && f.count("sound") == 0 && f.result.note.startsWith("Made without sounds"), "no sound model");

        f = fresh();
        f.answers = new ArrayList<>(Arrays.asList(STORY, STORY, LOOK.replaceAll("\"sound\":\"[^\"]*\"", "\"sound\":null")));
        f.soundModel = false;
        f.run();
        expect(f.result.book != null && f.result.note == null, "a story that wants no sound");

        for (String step : new String[]{"check plan", "begin", "chat", "unload", "characters", "picture 2"}) {
            for (boolean crash : new boolean[]{false, true}) {
                f = fresh();
                if (crash) f.crashAt = step;
                else f.throwAt = step;
                f.run();
                expect(f.result.book == null && (crash ? f.result.error.startsWith("Something went wrong") : f.result.error.equals("Told by " + step + ".")),
                        step + " ends the run");
                expect(f.count("end") == (step.equals("check plan") ? 0 : 1), step + ": engine given back once");
                expect(f.calls.indexOf(step) >= f.calls.size() - 2, step + " is the last: " + f.calls);
                expect(again(f.root).run().result.book != null, step + ": continued");
            }
        }
    }

    private static void stops() throws Exception {
        for (boolean late : new boolean[]{false, true}) {
            for (int at = 0; at < ALL.size() - 1; at++) {
                Fake f = fresh();
                f.stopAt = at;
                f.late = late;
                f.run();
                String step = ALL.get(at) + (late ? ", finished all the same" : "");
                int pictures = Math.max(0, Math.min(6, at - 7 + (late ? 1 : 0)));
                expect(f.result.book == null && f.result.error == null && f.result.note.equals("Stopped. " + pictures + " of 6 pictures are ready."),
                        "Stop in " + step + ": " + f.result.note + f.result.error);
                List<String> expected = new ArrayList<>(ALL.subList(0, at + 1));
                if (at > 0) expected.add("end");
                expect(f.calls.equals(expected), "nothing begins after Stop in " + step + ": " + f.calls);
                expect(f.shown.get(f.shown.size() - 1).equals("Stopping…"), "Stopping… stays");
                for (String name : new File(f.root, "dream").list()) expect(name.matches("draft\\.json|(page|sound)\\d\\.(png|wav)"), "left behind: " + name);

                Fake next = again(f.root).run();
                expect(next.result.book != null && next.result.note == null && next.count("picture") == 6 - pictures, "continued after " + step);
                expect(next.count("chat") == (at < 5 ? 3 : 0) && f.count("sound") + next.count("sound") == 3 + (at >= 13 && !late ? 1 : 0), "only what is missing");
            }
        }
        Fake f = fresh();
        f.watch = () -> { if (f.shown.size() > 0 && f.shown.get(f.shown.size() - 1).startsWith("Putting")) f.maker.stop(); };
        f.run();
        expect(f.result.book != null && f.stopped, "Stop while saving: the book is ready");

        // From another thread, while a picture is being drawn.
        File root = Files.createTempDirectory("story-maker").toFile();
        CountDownLatch drawing = new CountDownLatch(1), killed = new CountDownLatch(1);
        Fake slow = new Fake(root) {
            @Override public void picture(int page, String prompt, long seed, StoryMaker.Listener steps) throws IOException {
                drawing.countDown();
                try {
                    killed.await();
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                throw new IOException("The process is gone.");
            }

            @Override public void stop() {
                super.stop();
                killed.countDown();
            }
        };
        slow.draft.begin(WISH);
        Thread worker = new Thread(slow::run);
        worker.start();
        drawing.await();
        slow.maker.stop();
        slow.maker.stop();
        worker.join(10_000);
        expect(!worker.isAlive() && slow.result.error == null && slow.result.note.startsWith("Stopped. 0 of 6"), "an error after Stop is a Stop");
    }

    /** Stop, and the app is closed while the step that was at work still ends: the book must not go on by itself. */
    private static void stopThenKilled() throws Exception {
        for (String step : new String[]{"check plan", "begin", "chat", "unload", "characters", "picture 2", "sound 2"}) {
            Fake f = fresh();
            File root = Files.createTempDirectory("story-maker").toFile();
            f.watch = () -> {
                if (f.stopped || !step.equals(f.calls.get(f.calls.size() - 1))) return;
                expect(new StoryDraft(f.root).running(), "at work: " + step);
                f.maker.stop();
                try {
                    StoryDraftTest.copy(new File(f.root, "dream"), new File(root, "dream"));
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            };
            f.run();
            expect(f.result.book == null && !new File(f.root, "dream/stopped").exists(), "stopped in " + step);
            StoryDraft opened = new StoryDraft(root);
            expect(opened.exists() && !opened.running() && !opened.resume(), "closed after Stop in " + step + ": it waits for the person");
            expect(again(root).run().result.book != null, "Continue goes on after " + step);
        }
        // Pressed before the worker has even begun.
        Fake f = fresh();
        f.maker = new StoryMaker(f.draft, f, (text, done, total) -> { });
        f.maker.stop();
        StoryMaker.Result result = f.maker.run();
        expect(result.book == null && result.error == null && f.calls.isEmpty() && !f.draft.running(), "Stop before the first step");
    }

    private static Fake speaking() throws IOException {
        Fake f = fresh();
        f.voiceModel = true;
        return f;
    }

    private static String recorded(StoryBook book) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i <= book.pages.size(); i++) out.append(book.voice(i) == null ? '-' : (char) ('0' + i));
        return out.toString();
    }

    /** The recorded voice as a step of the book, after the sounds. */
    private static void voices() throws Exception {
        String own = "Some pages are read by the phone’s own voice.", none = "The voice couldn’t be recorded. The phone’s own voice reads this book.";
        List<String> all = new ArrayList<>(ALL.subList(0, ALL.size() - 1));
        for (int i = 0; i <= 6; i++) all.add("voice " + i);
        all.add("end");
        Fake f = speaking().run();
        StoryPlan plan = StoryPlan.parse(StoryPlanTest.EXAMPLE, WISH);
        expect(f.calls.equals(all) && f.result.note == null && recorded(f.book()).equals("0123456"), "the title and six pages, after the sounds: " + f.calls);
        expect(f.voices.get(0).equals(plan.title) && f.voices.get(6).equals(plan.pages.get(5).narration), "what it reads");
        expect(f.shown.contains("Recording the title") && f.shown.contains("Voice 3 of 6 500/1000"), "progress: " + f.shown);
        expect(new File(f.root, "books/" + f.result.book + "/voice4.wav").length() > 0, "kept beside the page");

        f = speaking();
        f.fails.put("voice 2", 1);
        f.fails.put("voice 4", 1);
        f.run();
        expect(recorded(f.book()).equals("01-3-56") && own.equals(f.result.note) && f.count("voice") == 7, "a page that fails is left to the phone: " + f.result.note);
        f = speaking();
        f.fails.put("voice 1", 9);
        f.fails.put("voice 2", 9);
        f.run();
        expect(recorded(f.book()).equals("0------") && none.equals(f.result.note) && f.count("voice") == 3, "two in a row end the voice, not the book");
        f = speaking();
        for (int i = 0; i <= 6; i++) f.fails.put("voice " + i, 9);
        f.run();
        expect(recorded(f.book()).equals("-------") && none.equals(f.result.note), "none at all: " + f.result.note);
        f = speaking();
        f.fails.put("voice 0", 1);
        f.run();
        expect(recorded(f.book()).equals("-123456") && "Only the title has no recording.".equals(f.result.note), "only the title: " + f.result.note);
        f = new Fake(Files.createTempDirectory("story-maker").toFile()) {
            @Override public boolean hasVoice() { throw new IllegalStateException("bug"); }
        };
        f.draft.begin(WISH);
        f.run();
        expect(f.result.book != null && none.equals(f.result.note), "a crash in the voice still gives the book: " + f.result.error);
        f = speaking();
        f.throwAt = "voice 1";
        f.run();
        expect(recorded(f.book()).equals("0------") && f.count("voice") == 2, "nothing beside a process that did not close");
        f = speaking();
        f.throwAt = "sound 1";
        f.run();
        expect(f.result.book != null && f.count("voice") == 0, "also when that was a sound");
        f = speaking();
        f.soundModel = false;
        f.fails.put("voice 6", 1);
        f.run();
        expect(f.result.note.equals("Made without sounds: the sound model isn’t on this phone. " + own), "both notes: " + f.result.note);

        // Other languages keep the phone's voice.
        f = new Fake(Files.createTempDirectory("story-maker").toFile());
        f.voiceModel = true;
        f.draft.begin("tee iltasatu kahdesta kissasta sateisella telttaretkellä");
        f.answers = new ArrayList<>(Arrays.asList(STORY, STORY, FINNISH, LOOK));
        f.run();
        expect(f.result.book != null && f.book().language.equals("fi") && f.count("voice") == 0 && recorded(f.book()).equals("-------") && f.result.note == null, "a Finnish book: " + f.result.error);

        // Stop during the voice gives the book with what is recorded, and the button on the shelf adds the rest. After a kill
        // the voice goes on; only what is missing is recorded again.
        for (int at = all.indexOf("voice 0"); at <= all.indexOf("voice 6"); at++) {
            f = speaking();
            f.stopAt = at;
            File killed = Files.createTempDirectory("story-maker").toFile();
            Fake now = f;
            int calls = at + 1;
            f.watch = () -> {
                if (now.calls.size() != calls || now.stopped || new File(killed, "dream").exists()) return;
                try {
                    StoryDraftTest.copy(new File(now.root, "dream"), new File(killed, "dream"));
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            };
            f.run();
            int before = at - all.indexOf("voice 0");
            String done = "0123456".substring(0, before) + "-------".substring(before);
            expect(f.result.book != null && f.result.note.startsWith("Stopped. The book is ready.") && f.calls.size() == at + 2 && recorded(f.book()).equals(done)
                    && !f.draft.exists() && StoryBook.list(f.root).size() == 1, "Stop in " + all.get(at) + ": " + f.result.note);
            for (String name : new File(f.root, "books/" + f.result.book).list()) expect(!name.startsWith("speaking-"), "left behind: " + name);
            for (File root : new File[]{f.root, killed}) {
                Fake next = again(root);
                next.voiceModel = true;
                if (root == f.root) next.shelf = f.result.book;
                else expect(next.draft.resume(), "a killed one goes on by itself");
                next.run();
                expect(next.count("voice") == 7 - before && next.count("picture") == 0 && next.count("sound") == 0 && recorded(next.book()).equals("0123456"),
                        "goes on with " + all.get(at) + ": " + next.calls);
            }
        }
        f = speaking();
        f.stopAt = all.indexOf("voice 6");
        f.late = true;
        f.run();
        expect(recorded(f.book()).equals("0123456") && f.result.note == null, "Stop when the last one is ready anyway: " + f.result.note);
        f = speaking();
        f.stopAt = all.indexOf("sound 5");
        f.run();
        expect(f.result.book == null && f.count("voice") == 0 && f.draft.exists(), "Stop before the voice waits as ever");

        // Killed at the same recording twice: the book gets ready without the rest, by itself.
        File twice = Files.createTempDirectory("story-maker").toFile();
        Fake first = speaking();
        first.watch = () -> {
            if (!first.calls.get(first.calls.size() - 1).equals("voice 2") || new File(twice, "dream").exists()) return;
            try {
                StoryDraftTest.copy(new File(first.root, "dream"), new File(twice, "dream"));
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        };
        first.run();
        f = again(twice);
        f.voiceModel = true;
        expect(f.draft.resume() && !f.draft.silent() && f.draft.resume() && f.draft.silent(), "after the second time without the voice");
        f.run();
        expect(f.result.book != null && f.count("voice") == 0 && recorded(f.book()).equals("01-----") && own.equals(f.result.note) && StoryVoice.wanted(f.book()), "the book with what there is: " + f.calls);
    }

    /** One button for a book that is on the shelf without a voice. */
    private static void later() throws Exception {
        List<String> all = new ArrayList<>(Arrays.asList("begin", "unload"));
        for (int i = 0; i <= 6; i++) all.add("voice " + i);
        all.add("end");
        Fake book = fresh().run();
        String id = book.result.book;
        expect(recorded(book.book()).equals("-------") && StoryVoice.wanted(book.book()), "no voice yet");

        Fake f = again(book.root);
        f.shelf = id;
        f.run();
        expect(f.calls.isEmpty() && f.result.book.equals(id) && f.result.note.startsWith("Download the story voice"), "the voice is not here: " + f.result.note);

        // An unfinished story waits meanwhile, and nothing of it changes.
        f = again(book.root);
        f.draft.begin(WISH);
        f.draft.running(false);
        f.shelf = id;
        f.voiceModel = true;
        f.stopAt = 4;
        f.run();
        expect(f.result.book.equals(id) && f.result.note.startsWith("Stopped.") && recorded(f.book()).equals("01-----"), "Stop keeps what is recorded: " + f.result.note);
        expect(f.draft.exists() && !f.draft.running() && new File(f.root, "dream").list().length == 1, "the other story still waits");
        f = again(book.root);
        f.shelf = id;
        f.voiceModel = true;
        f.fails.put("voice 5", 1);
        f.run();
        expect(f.count("voice") == 5 && recorded(f.book()).equals("01234-6") && f.result.note.startsWith("Some pages"), "only what is missing: " + f.calls);
        f = again(book.root);
        f.shelf = id;
        f.voiceModel = true;
        f.run();
        expect(f.calls.equals(Arrays.asList("begin", "unload", "voice 5", "end")) && f.result.note == null && recorded(f.book()).equals("0123456"), "the last one: " + f.calls);
        expect(StoryBook.list(book.root).size() == 1 && !StoryVoice.wanted(f.book()) && f.book().pages.get(3).sound.equals("sound2.wav"), "the same book, once");
        for (String name : new File(book.root, "books/" + id).list()) expect(!name.startsWith("speaking-") && !name.endsWith(".tmp"), "left behind: " + name);

        // Killed between the last recording and the book's list of it, or the list could not be written: nothing is recorded again.
        book = fresh().run();
        File folder = new File(book.root, "books/" + book.result.book);
        for (int i = 0; i <= 6; i++) Files.write(new File(folder, "voice" + i + ".wav").toPath(), new byte[]{1});
        f = again(book.root);
        f.shelf = book.result.book;
        f.voiceModel = true;
        f.run();
        expect(f.count("voice") == 0 && f.result.note == null && recorded(f.book()).equals("0123456") && !StoryVoice.wanted(f.book()), "found on the disk: " + f.calls);
        book = fresh().run();
        folder = new File(book.root, "books/" + book.result.book);
        f = again(book.root);
        f.shelf = book.result.book;
        f.voiceModel = true;
        File list = new File(folder, "book.json.tmp");   // a folder of that name, so that the list can't be written
        expect(new File(list, "x").mkdirs(), "blocked");
        f.run();
        expect(f.count("voice") == 1 && f.result.note.equals("The voice couldn’t be added to the book. Check the free storage.") && recorded(f.book()).equals("-------"), "no room for the list: " + f.result.note);
        expect(new File(list, "x").delete() && list.delete(), "free again");
        f = again(book.root);
        f.shelf = book.result.book;
        f.voiceModel = true;
        f.run();
        expect(f.count("voice") == 6 && f.result.note == null && recorded(f.book()).equals("0123456"), "with the one from before: " + f.calls);

        book = fresh().run();
        for (boolean crash : new boolean[]{false, true}) for (String step : new String[]{"begin", "unload"}) {
            f = again(book.root);
            f.shelf = book.result.book;
            f.voiceModel = true;
            if (crash) f.crashAt = step;
            else f.throwAt = step;
            f.run();
            expect(f.result.book.equals(f.shelf) && f.result.error == null && f.result.note != null && f.count("end") == 1, "an error leaves the book: " + step);
        }
        f = again(book.root);
        f.shelf = book.result.book;
        f.voiceModel = true;
        for (int i = 0; i <= 6; i++) f.fails.put("voice " + i, 9);
        f.run();
        expect(f.count("voice") == 2 && f.result.note.startsWith("The voice couldn’t be recorded.") && recorded(f.book()).equals("-------"), "none at all: " + f.result.note);
        f = again(book.root);
        f.shelf = book.result.book;
        f.voiceModel = true;
        f.run();
        expect(f.calls.equals(all) && f.result.note == null, "the whole book at once: " + f.calls);
    }

    /** Every state a killed app can leave: copied at each step and in the middle of each job, then opened again. */
    private static void restarts() throws Exception {
        List<File> states = new ArrayList<>();
        Fake f = fresh();
        f.fails.put("picture 2", 1);
        f.watch = () -> {
            try {
                File root = Files.createTempDirectory("story-maker").toFile();
                StoryDraftTest.copy(new File(f.root, "dream"), new File(root, "dream"));
                states.add(root);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        };
        f.run();
        expect(states.size() == 16 + 1 + 7 + 1 + 3 + 1, "states: " + states.size());   // each call, twice in a job, and before saving
        for (File root : states) {
            Fake next = again(root);
            expect(next.draft.running() && WISH.equals(next.draft.wish()), "goes on by itself");
            boolean planned = next.draft.plan() != null;
            Map<String, byte[]> done = new HashMap<>();
            for (File file : new File(root, "dream").listFiles()) {
                if (file.getName().matches("(page|sound)[1-6]\\..*")) done.put(file.getName(), Files.readAllBytes(file.toPath()));
            }
            int pictures = next.draft.pictures(), characters = StoryDraft.finished(next.draft.picture(0)) || next.draft.saving() ? 0 : 1;
            next.run();
            expect(next.count("characters") == characters, "the characters are drawn once");
            expect(next.result.book != null && next.result.note == null && next.count("chat") == (planned ? 0 : 3)
                    && next.count("picture") == 6 - pictures && next.count("picture") + next.count("sound") == 9 - done.size(), "only what is missing");
            for (Map.Entry<String, byte[]> file : done.entrySet()) {
                expect(Arrays.equals(file.getValue(), Files.readAllBytes(new File(root, "books/" + next.result.book + "/" + file.getKey()).toPath())),
                        "kept as it was: " + file.getKey());
            }
        }

        // Killed after the book reached the shelf and before the draft was gone: no engine, no second book.
        File last = Files.createTempDirectory("story-maker").toFile();
        Fake whole = fresh();
        whole.fails.put("sound 5", 1);
        whole.watch = () -> {
            try {
                if (whole.shown.size() > 0 && whole.shown.get(whole.shown.size() - 1).startsWith("Putting")) {
                    StoryDraftTest.copy(new File(whole.root, "dream"), new File(last, "dream"));
                }
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        };
        whole.run();
        StoryDraftTest.copy(new File(last, "dream"), new File(whole.root, "dream"));
        File manifest = new File(whole.root, "books/" + whole.result.book + "/book.json");
        Files.copy(manifest.toPath(), new File(whole.root, "dream/book.json").toPath());
        Fake next = again(whole.root).run();
        expect(next.result.book.equals(whole.result.book) && next.calls.isEmpty() && StoryBook.list(whole.root).size() == 1 && !next.draft.exists(),
                "the same book, once");
    }
}
