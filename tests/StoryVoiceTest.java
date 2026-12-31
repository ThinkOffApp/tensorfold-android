package com.thinkoff.tensorfold;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** The recorded voice: its words, the checks of a recording, a job with parts and seeds, and where a book keeps it. */
public final class StoryVoiceTest {
    private static final int RATE = 48000;
    private static int n;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        n++;
    }

    private static void says(String text, String spoken) {
        String now = StoryVoice.spoken(text);
        check(now.equals(spoken), "“" + text + "” became “" + now + "”");
    }

    public static void main(String[] args) throws Exception {
        words();
        parts();
        takes();
        jobs();
        books();
        System.out.println("StoryVoiceTest: " + n + " checks passed");
    }

    private static void words() {
        check(StoryVoice.speaks("en") && StoryVoice.speaks("en-GB") && !StoryVoice.speaks("fi") && !StoryVoice.speaks("und") && !StoryVoice.speaks(null), "English only");
        says("“Look!” said Mimi. The light’s warm.", "Look! said Mimi. The light's warm.");
        says("‘I hope so,’ said the dogs’ friend.", "I hope so, said the dogs friend.");
        says("Pip waited — and waited… Then it rained", "Pip waited, and waited... Then it rained.");
        says("A click-on lamp, well-known - and bright", "A click-on lamp, well-known, and bright.");
        says("The Rain’s Long Way Home", "The Rain's Long Way Home.");
        says("(softly) Good night <p:500> Pip", "softly, Good night Pip.");
        says("He had 3 hats, 21 socks and 1,250 stars.", "He had three hats, twenty-one socks and one thousand two hundred and fifty stars.");
        says("In 1999, at 7:30, on the 22nd of May 2026", "In nineteen ninety-nine, at seven thirty, on the twenty-second of May twenty twenty-six.");
        says("At 8:00 and 9:05, 3.5 miles, 100% dry", "At eight o'clock and nine oh five, three point five miles, one hundred percent dry.");
        says("1000 nights, 2005 and 1901, the 3rd, the 12th, the 20th", "one thousand nights, two thousand and five and nineteen oh one, the third, the twelfth, the twentieth.");
        says("Call 0401234567 or R2D2", "Call zero four zero one two three four five six seven or R2D2.");
        says("It was 7:30pm and 10am when she paid $5 for it.", "It was seven thirty PM and ten AM when she paid five dollars for it.");
        says("Bed at 8 p.m. Then 9:05 P.M., at 10:00 PM or 6 a.m.", "Bed at eight PM. Then nine oh five PM, at ten PM or six AM.");
        says("$1, $5.50, $0.05, $1,250, $1999, £2.01, 3€ and $2.5 million", "one dollar, five dollars and fifty cents, five cents, one thousand two hundred and fifty dollars, "
                + "one thousand nine hundred and ninety-nine dollars, two pounds and one penny, three euros and two point five million dollars.");
        says("20°C, 1 °F, -5° and 3.5°", "twenty degrees Celsius, one degree Fahrenheit, minus five degrees and three point five degrees.");
        says("The 1980s, the ’80s, 1900s, 2000s and 2010s. In her 20s", "The nineteen eighties, the eighties, nineteen hundreds, two thousands and twenty tens. In her twenties.");
        says("1/2 a cake, 1/2 and 3/4, 2 1/2 pies, 1½ and ⅔ of it, 24/7 or 12/31, and/or", "half a cake, one half and three quarters, two and a half pies, one and a half and two thirds of it, "
                + "twenty-four seven or twelve thirty-one, and or.");
        says("5km, 1 km, a 5-km walk at 30 km/h, 2.5 kg", "five kilometers, one kilometer, a five kilometer walk at thirty kilometers an hour, two point five kilos.");
        says("4K, 5 more, 3 miles, 6 apples, 7 girls, 10 ambers and “I am 5”", "4K, five more, three miles, six apples, seven girls, ten ambers and I am five.");
        says("Good night.", "Good night.");
        says("“Welcome home,”", "Welcome home.");
        says(" “…” ", "");
        check(!StoryVoice.spoken("(happy) (shouting) Hello").startsWith("("), "no directions for the voice out of the story");
    }

    private static void parts() {
        check(StoryVoice.parts("One. Two! “Three?” Four").equals(Collections.singletonList("One. Two! Three? Four.")), "short sentences are said in one go");
        String sentence = "The small grey cat walked slowly along the quiet lake and counted every single drop";
        StringBuilder page = new StringBuilder();
        for (int i = 0; i < 12; i++) page.append(sentence).append(". ");
        List<String> parts = StoryVoice.parts(page.toString());
        check(parts.size() == 12 && String.join(" ", parts).equals(page.toString().trim()), "whole sentences: " + parts);
        StringBuilder endless = new StringBuilder();
        for (int i = 0; i < 9; i++) endless.append(sentence).append(", ");
        String unbroken = String.join("", Collections.nCopies(700, "a"));
        for (String text : new String[]{page.toString(), endless.toString(), sentence.replace(' ', '-') + unbroken, endless.toString().replace(",", "")}) {
            parts = StoryVoice.parts(text);
            for (String part : parts) check(part.length() <= StoryVoice.PART && !part.isEmpty(), "short enough: " + part.length());
            check(String.join("", parts).replace(" ", "").equals(StoryVoice.spoken(text).replace(" ", "")), "nothing left out");
        }
        check(StoryVoice.parts(endless.toString()).get(0).endsWith(","), "cut at a comma");
        check(StoryVoice.parts("It rained. " + sentence + ". They all slept until noon.").equals(Arrays.asList("It rained. " + sentence + ".", "They all slept until noon.")), "short pieces");
        check(StoryVoice.parts("…").isEmpty(), "nothing to say");
    }

    /** Something like speech: syllables of a deep tone with a short dip after each, and a pause where {@code pause} says. */
    private static float[] speech(double seconds, float level, double pauseAt, double pause) {
        float[] s = new float[(int) (seconds * RATE)];
        for (int i = 0; i < s.length; i++) {
            double t = i / (double) RATE;
            if (t >= pauseAt && t < pauseAt + pause) continue;
            double syllable = Math.max(0, Math.sin(2 * Math.PI * 4 * t));
            s[i] = (float) (level * syllable * (Math.sin(2 * Math.PI * 190 * t) + .5 * Math.sin(2 * Math.PI * 1300 * t)) / 1.5);
        }
        return s;
    }

    private static AudioLoop.WavData mono(float[] s) { return new AudioLoop.WavData(RATE, 1, s); }

    /** Words of four letters. */
    private static String text(int words) { return String.join(" ", Collections.nCopies(words, "rain")); }

    private static void fault(String start, float[] s, int words) {
        String fault = VoiceTake.fault(mono(s), text(words));
        check(start == null ? fault == null : fault != null && fault.startsWith(start), "expected " + start + ", got " + fault);
    }

    private static void takes() {
        fault(null, speech(12, .3f, 5, 1.2), 30);
        fault(null, speech(4, .3f, 9, 0), 4);
        fault(null, speech(19.5, .3f, 9, 1.9), 35);
        fault("silence", new float[RATE * 5], 10);
        fault("silence", speech(5, .008f, 9, 0), 10);
        fault("too quiet", speech(5, .03f, 9, 0), 10);
        fault("too long", speech(22.7, .3f, 9, 0), 3);
        fault("too short", speech(3, .3f, 9, 0), 35);
        // Only its second half is missing. A pause does not count as speech, and longer words take longer.
        fault("too short", speech(6, .3f, 9, 0), 35);
        fault("too short", speech(8, .3f, 4, 2), 35);
        fault(null, speech(7, .3f, 9, 0), 35);
        check(VoiceTake.fault(mono(speech(7, .3f, 9, 0)), text(35).replace("rain", "raindrop")).startsWith("too short"), "the letters count");
        fault("a pause", speech(14, .3f, 5, 3), 35);
        fault("empty", new float[0], 3);
        float[] loud = speech(6, 1.2f, 9, 0);
        for (int i = 0; i < loud.length; i++) loud[i] = Math.max(-1, Math.min(1, loud[i] * 1.05f));
        fault("clipping", loud, 15);
        float[] constant = new float[RATE * 5];
        Arrays.fill(constant, -.96f);
        fault("constant", constant, 12);
        check("not mono".equals(VoiceTake.fault(new AudioLoop.WavData(RATE, 2, speech(6, .3f, 9, 0)), text(6))), "stereo");

        // The silence around it goes, the level of a quiet and of a loud take becomes the same, and no peak is too high.
        float[] padded = new float[RATE * 8];
        System.arraycopy(speech(6, .1f, 9, 0), 0, padded, RATE, RATE * 6);
        float[] quiet = VoiceTake.polish(mono(padded), "Once."), normal = VoiceTake.polish(mono(speech(6, .3f, 9, 0)), "Once.");
        check(Math.abs(quiet.length - 6.2 * RATE) < .3 * RATE, "without the silence around it: " + quiet.length / (double) RATE);
        check(Math.abs(AudioLoop.rms(quiet) / AudioLoop.rms(normal) - 1) < .1, "one level: " + AudioLoop.rms(quiet) + " " + AudioLoop.rms(normal));
        check(AudioLoop.peak(VoiceTake.polish(mono(speech(6, .9f, 9, 0)), "Once.")) <= .9f, "peak");
        // A breath after the last sentence goes; a short last sentence, and one said without a pause before it, stay.
        float[] tail = new float[RATE * 6];
        System.arraycopy(speech(4, .3f, 9, 0), 0, tail, 0, RATE * 4);
        System.arraycopy(speech(.4, .3f, 9, 0), 0, tail, RATE * 5, (int) (RATE * .4));
        double whole = 5.58, cut = 4.08;
        check(Math.abs(VoiceTake.polish(mono(tail), "She opened it. The batteries were flat and grey.").length / (double) RATE - cut) < .1, "a stray sound goes");
        check(Math.abs(VoiceTake.polish(mono(tail), "She opened the little door. Oh!").length / (double) RATE - whole) < .1, "a short last word stays");
        System.arraycopy(speech(.4, .3f, 9, 0), 0, tail, (int) (RATE * 4.3), (int) (RATE * .4));
        Arrays.fill(tail, (int) (RATE * 4.7), tail.length, 0);
        check(VoiceTake.polish(mono(tail), "She opened it. The batteries were flat and grey.").length / (double) RATE > 4.5, "after a short pause it is a word");
        check(Math.abs(quiet[0]) < .001 && Math.abs(quiet[quiet.length - 1]) < .001, "no click at its ends");
        AudioLoop.WavData two = VoiceTake.join(Arrays.asList(new float[]{1, 1}, new float[]{.5f}), 100);
        check(two.frames == 3 + 35 && two.samples[1] == 1 && two.samples[2] == 0 && two.samples[37] == .5f, "a pause between two parts");
    }

    private static void jobs() throws Exception {
        File dir = Files.createTempDirectory("story-voice").toFile(), out = new File(dir, "voice3.wav");
        String page = "Miso and Pip put up their little tent by the lake. The first raindrops tickled their ears.";
        List<String> said = new ArrayList<>();
        List<Integer> steps = new ArrayList<>();
        VoiceJob.Progress progress = (done, of) -> {
            check(of == 1000 && done >= 0 && done <= 1000 && (steps.isEmpty() || done >= steps.get(steps.size() - 1)), "progress " + done);
            steps.add(done);
            return true;
        };
        VoiceJob.Engine good = (text, seed, wav, p) -> {
            said.add(seed + " " + text);
            p.step(1, 2);
            write(wav, speech(VoiceTake.words(text) * .35, .3f, 99, 0));
            p.step(2, 2);
            return null;
        };
        check(VoiceJob.record(good, page, 11, out, progress) == null && said.equals(Collections.singletonList("11 " + page)), "one text, one take");
        AudioLoop.WavData made = AudioLoop.readWav(out);
        check(made.sampleRate == RATE && made.channels == 1 && steps.get(steps.size() - 1) == 1000 && dir.list().length == 1, "the file and nothing else");

        // A long page is said in short parts, with one progress.
        said.clear();
        steps.clear();
        String longer = String.join(" ", Collections.nCopies(6, page));
        check(VoiceJob.record(good, longer, 5, out, progress) == null && said.size() == 6 && steps.contains(500), "parts: " + said);
        double seconds = AudioLoop.readWav(out).frames / (double) RATE;
        check(Math.abs(seconds - 102 * .35 - 5 * .35) < 1.5, "all of them in the file: " + seconds);

        // One more seed when a check fails, for that part only; then an error.
        out.delete();
        for (int bad = 1; bad <= 2; bad++) {
            int[] broken = {bad};
            said.clear();
            String error = VoiceJob.record((text, seed, wav, p) -> {
                said.add(seed + "");
                write(wav, broken[0]-- > 0 ? new float[RATE * 6] : speech(6, .3f, 99, 0));
                return null;
            }, page, 11, out, (done, of) -> true);
            check(said.equals(Arrays.asList("11", "12")) && (bad == 1 ? error == null && out.isFile() : "silence".equals(error)), "seeds " + said + " " + error);
            check(dir.list().length == (bad == 1 ? 1 : 0), "nothing half done stays");
            out.delete();
        }
        said.clear();
        check("no memory".equals(VoiceJob.record((text, seed, wav, p) -> {
            said.add("");
            return "no memory";
        }, page, 1, out, (done, of) -> true)) && said.size() == 1 && !out.exists(), "an error of the engine is not tried again");
        check("no readable sound".equals(VoiceJob.record((text, seed, wav, p) -> null, page, 1, out, (done, of) -> true)), "an engine that writes nothing");
        check("nothing to say".equals(VoiceJob.record(good, "…", 1, out, progress)), "no words");

        for (String name : new String[]{"speaking-voice2.wav", "voice2.wav.tmp", "voice2.wav", "page1.png"}) new File(dir, name).createNewFile();
        VoiceJob.clean(dir);
        check(dir.list().length == 2 && new File(dir, "voice2.wav").exists(), "clean keeps the recordings");
        VoiceJob.clean(new File(dir, "gone"));
    }

    private static void write(File file, float[] s) {
        try {
            AudioLoop.writeWavAtomic(file, mono(s));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static void books() throws Exception {
        File root = Files.createTempDirectory("story-voice").toFile();
        String json = "{\"title\":\"Rain\",\"language\":\"en-GB\",\"mood\":\"calm\",\"pages\":["
                + "{\"narration\":\"One drop.\",\"image\":\"a.png\",\"sound\":\"rain.wav\"},"
                + "{\"narration\":\"Two drops.\",\"image\":\"b.png\",\"sound\":\"voice1.wav\"},"
                + "{\"narration\":\"Three.\",\"image\":\"c.png\",\"voice\":\"mine.ogg\"}]}";
        StoryBook.Source source = name -> new ByteArrayInputStream((name.equals("book.json") ? json : name).getBytes(StandardCharsets.UTF_8));
        String id = StoryBook.load(source).save(root, source);
        File dir = new File(root, "books/" + id);
        StoryBook book = StoryBook.load(StoryBook.source(root, id));
        check(book.recorded() == 1 && "mine.ogg".equals(book.voice(3)) && book.voice(0) == null && new File(dir, "mine.ogg").isFile(), "an imported recording");
        check(StoryVoice.wanted(book) && !StoryVoice.wanted(load(json.replace("en-GB", "fi"))), "only an English book is offered the voice");
        String full = String.join("", Collections.nCopies(3000, "x"));
        check(!StoryVoice.wanted(load(json.replace("One drop.", full).replace("Two drops.", full).replace("Three.", full).replace("]}",
                ",{\"narration\":\"" + full + "\",\"image\":\"a.png\"}]}"))), "not hours of work");

        StoryVoice.Reading reading = StoryVoice.saved(root, id);
        check(reading.pages() == 3 && reading.text(0).equals("Rain") && reading.text(2).equals("Two drops.") && reading.book().equals(id), "its texts");
        check(reading.file(1).equals(new File(dir, "voice1_2.wav")) && reading.file(3) == null && reading.file(0).equals(new File(dir, "voice0.wav")), "never over a file the book has");
        byte[] before = Files.readAllBytes(new File(dir, "book.json").toPath());
        reading.recorded();
        check(Arrays.equals(before, Files.readAllBytes(new File(dir, "book.json").toPath())), "nothing new, nothing written");
        Files.write(reading.file(2).toPath(), new byte[]{1});
        reading.file(0).createNewFile();
        reading.recorded();
        book = StoryBook.load(StoryBook.source(root, id));
        check("voice2.wav".equals(book.voice(2)) && book.voice(0) == null && book.voice(1) == null && "mine.ogg".equals(book.voice(3)), "a file without a byte is no recording");
        check(book.recorded() == 2 && book.recordedPages() == 2, "pages and title are counted apart");
        // The first page has a sound that is called voice1.wav, so its voice gets another name.
        Files.write(reading.file(1).toPath(), new byte[]{1});
        new File(dir, "voice1_2.wav.tmp").createNewFile();
        reading.clean();
        reading.recorded();
        book = StoryBook.load(StoryBook.source(root, id));
        check("voice1_2.wav".equals(book.voice(1)) && "voice1.wav".equals(book.pages.get(1).sound) && !new File(dir, "voice1_2.wav.tmp").exists(), "beside a sound of that name: " + book.voice(1));
        check(id.equals(book.id) && StoryBook.list(root).size() == 1 && "rain.wav".equals(book.pages.get(0).sound)
                && new String(Files.readAllBytes(new File(dir, "book.json").toPath()), StandardCharsets.UTF_8).contains("\"mood\":\"calm\""), "the rest of the book stays");
        StoryBook.delete(root, id);
        check(!dir.exists(), "its recordings go with the book");
        try {
            reading.recorded();
            throw new AssertionError("a book that was deleted");
        } catch (IOException expected) { n++; }
        for (String bad : new String[]{json.replace("mine.ogg", "../x.wav"), json.replace("mine.ogg", "x.png"), json.replace("\"mood\":\"calm\"", "\"titleVoice\":7")}) {
            try {
                load(bad);
                throw new AssertionError(bad);
            } catch (IOException expected) { n++; }
        }
    }

    private static StoryBook load(String json) throws IOException {
        return StoryBook.load(name -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }
}
