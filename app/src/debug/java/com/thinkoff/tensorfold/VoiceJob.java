package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Records one text into one file, part by part. The file gets its name only when all of it is good. No Android in here. */
final class VoiceJob {
    interface Progress { boolean step(int done, int of); }

    /** CaramelNative.speak, or a test. Null: fine, otherwise the error. */
    interface Engine { String speak(String text, long seed, File out, Progress progress); }

    private static final String HALF = "speaking-";

    private VoiceJob() {}

    /** What a killed process leaves in a folder. */
    static void clean(File dir) {
        File[] half = dir.listFiles((d, name) -> name.startsWith(HALF) || name.matches("voice\\d+(?:_\\d+)?\\.wav\\.tmp"));
        if (half != null) for (File f : half) f.delete();
    }

    /**
     * Null when the file is there, otherwise why not. A part that fails its check is said once more with the next seed. An
     * error of the engine is not tried again: it would come again. {@code progress} counts to 1000 over all parts.
     */
    static String record(Engine engine, String text, long seed, File out, Progress progress) {
        List<String> parts = StoryVoice.parts(text);
        if (parts.isEmpty()) return "nothing to say";
        File raw = new File(out.getParentFile(), HALF + out.getName());
        List<float[]> takes = new ArrayList<>();
        int rate = 0;
        try {
            for (int i = 0; i < parts.size(); i++) {
                int part = i;
                String fault = null;
                for (int take = 0; take < 2 && takes.size() == i; take++) {
                    raw.delete();
                    String error = engine.speak(parts.get(i), seed + take, raw, (done, of) -> progress.step(
                            (1000 * part + (of <= 0 ? 0 : (int) (1000L * Math.max(0, Math.min(done, of)) / of))) / parts.size(), 1000));
                    if (error != null) return error;
                    AudioLoop.WavData sound = AudioLoop.readWav(raw);
                    fault = rate != 0 && sound.sampleRate != rate ? "another rate" : VoiceTake.fault(sound, parts.get(i));
                    if (fault != null) continue;
                    rate = sound.sampleRate;
                    takes.add(VoiceTake.polish(sound, parts.get(i)));
                }
                if (fault != null) return fault;
            }
            AudioLoop.writeWavAtomic(out, VoiceTake.join(takes, rate));
            return null;
        } catch (IOException e) {
            return "no readable sound";
        } finally {
            raw.delete();
        }
    }
}
