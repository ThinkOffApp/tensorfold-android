package com.thinkoff.tensorfold;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/** Host checks for Dreamworld missing-model rows, live progress/pause/error states, and licence gating. */
public final class StoryDownloadsTest {
    private static int checks = 0;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        check(StoryDownloads.requiresTerms(AudioModels.SA3_SMALL_SFX),
                "SA3_SMALL_SFX must require licence terms before first download");
        check(StoryDownloads.requiresTerms(AudioModels.SA3_SMALL),
                "SA3_SMALL must require licence terms before first download");

        String terms = StoryDownloads.termsText(AudioModels.SA3_SMALL_SFX);
        check(terms.contains("Stability AI Community License"), "terms name Stability AI Community License");
        check(terms.contains("https://stability.ai/community-license"), "terms include Stability AI URL");
        check(terms.contains("Gemma Terms of Use"), "terms name Gemma Terms of Use");
        check(terms.contains("https://ai.google.dev/gemma/terms"), "terms include Gemma URL");
        check(terms.contains("use restrictions"), "terms note use restrictions");
        check(terms.contains(StoryDownloads.POWERED_BY_STABILITY), "terms include Powered by Stability AI");

        check(StoryDownloads.aboutSubtitle().contains("Powered by Stability AI"),
                "About subtitle displays Powered by Stability AI");

        long kleinTot = 5_100_000_000L;
        long soundTot = 1_187_457_197L;

        // 1. Both missing & idle -> 2 rows, Sounds requires terms prompt before first byte
        List<StoryDownloads.Row> both = StoryDownloads.missingRows(
                false, StoryDownloads.Snapshot.idle(kleinTot),
                false, StoryDownloads.Snapshot.idle(soundTot));
        check(both.size() == 2, "both missing produces 2 rows");
        check(both.get(0).summary().equals("FLUX.2 klein · 5.1\u00A0GB"), "idle klein summary");
        check(both.get(0).buttonLabel().equals("Download"), "idle klein button");
        check(!both.get(0).needsTermsPrompt(), "klein needs no useRestrictions gate");
        check(both.get(1).summary().equals("Sounds · 1.2\u00A0GB (optional)"), "idle sound summary");
        check(both.get(1).buttonLabel().equals("Download"), "idle sound button");
        check(both.get(1).needsTermsPrompt(), "sound requires terms before first byte");

        // 2. Active download shows progress + Pause
        StoryDownloads.Row active = StoryDownloads.missingRows(
                false, StoryDownloads.Snapshot.downloading(2_100_000_000L, kleinTot, "Downloading"),
                true, StoryDownloads.Snapshot.idle(soundTot)).get(0);
        check(active.summary().equals("FLUX.2 klein · 2.1 of 5.1\u00A0GB"), "downloading shows GB progress");
        check(active.buttonLabel().equals("Pause"), "downloading button says Pause");

        // 3. Waiting for network (WiFi off) shows reason + Pause
        StoryDownloads.Row waiting = StoryDownloads.missingRows(
                false, StoryDownloads.Snapshot.waiting(2_100_000_000L, kleinTot, "No internet connection."),
                true, StoryDownloads.Snapshot.idle(soundTot)).get(0);
        check(waiting.summary().equals("FLUX.2 klein · No internet connection."), "waiting shows network reason");
        check(waiting.buttonLabel().equals("Pause"), "waiting button says Pause");

        // 4. Paused shows "Paused · 2.1 of 5.1 GB" + "Continue"
        StoryDownloads.Row paused = StoryDownloads.missingRows(
                false, StoryDownloads.Snapshot.paused(2_100_000_000L, kleinTot),
                true, StoryDownloads.Snapshot.idle(soundTot)).get(0);
        check(paused.summary().equals("FLUX.2 klein · Paused · 2.1 of 5.1\u00A0GB"), "paused shows exact progress");
        check(paused.buttonLabel().equals("Continue"), "paused button says Continue");

        // 5. Reopening after app kill (not running, partial bytes on disk) resolves to PAUSED + Continue
        StoryDownloads.Snapshot reopened = StoryDownloads.resolve(null, false, 600_000_000L, soundTot);
        check(reopened.state == StoryDownloads.State.PAUSED, "partial bytes on disk resolve to PAUSED");
        StoryDownloads.Row reopenedRow = StoryDownloads.missingRows(true, StoryDownloads.Snapshot.idle(kleinTot),
                false, reopened).get(0);
        check(reopenedRow.summary().equals("Sounds · Paused · 0.6 of 1.2\u00A0GB"), "reopened sound shows Paused progress");
        check(reopenedRow.buttonLabel().equals("Continue"), "reopened sound button says Continue");
        check(!reopenedRow.needsTermsPrompt(), "continuing partial download does not re-prompt terms");

        // 6. Terminal error (storage full) with 0 bytes -> Retry; with partial bytes -> Continue
        StoryDownloads.Row errZero = StoryDownloads.missingRows(
                false, StoryDownloads.Snapshot.error(0L, kleinTot, "Not enough storage."),
                true, StoryDownloads.Snapshot.idle(soundTot)).get(0);
        check(errZero.summary().equals("FLUX.2 klein · Not enough storage."), "error shows terminal message");
        check(errZero.buttonLabel().equals("Retry"), "error with 0 bytes says Retry");

        StoryDownloads.Row errPartial = StoryDownloads.missingRows(
                false, StoryDownloads.Snapshot.error(500_000_000L, kleinTot, "Not enough storage."),
                true, StoryDownloads.Snapshot.idle(soundTot)).get(0);
        check(errPartial.buttonLabel().equals("Continue"), "error with partial bytes says Continue");

        // 6b. Race condition regression: ERROR/PAUSED callback fires while ModelDownloader.running is still true
        StoryDownloads.Snapshot raceErr = StoryDownloads.resolve(
                StoryDownloads.Snapshot.error(0L, kleinTot, "Not enough storage."), true, 0L, kleinTot);
        check(raceErr.state == StoryDownloads.State.ERROR, "ERROR survives transient running=true race");
        StoryDownloads.Snapshot racePause = StoryDownloads.resolve(
                StoryDownloads.Snapshot.paused(2_100_000_000L, kleinTot), true, 2_100_000_000L, kleinTot);
        check(racePause.state == StoryDownloads.State.PAUSED, "PAUSED survives transient running=true race");

        // 7. Both ready -> 0 rows
        check(StoryDownloads.missingRows(true, StoryDownloads.Snapshot.idle(kleinTot),
                true, StoryDownloads.Snapshot.idle(soundTot)).isEmpty(), "both ready produces 0 rows");

        // 7b. The story voice: the last row, optional, without a terms prompt, and only where it is offered
        long voiceTot = 1_368_378_909L;
        List<StoryDownloads.Row> voice = StoryDownloads.missingRows(true, StoryDownloads.Snapshot.idle(kleinTot),
                false, StoryDownloads.Snapshot.idle(soundTot), true, StoryDownloads.Snapshot.idle(voiceTot));
        check(voice.size() == 2 && voice.get(1).spec == VoiceModels.CARAMEL, "voice comes last");
        check(voice.get(1).summary().equals("Story voice, English · 1.4\u00A0GB (optional)"), "idle voice summary: " + voice.get(1).summary());
        check(!voice.get(1).needsTermsPrompt() && voice.get(1).buttonLabel().equals("Download"), "Apache needs no terms prompt");
        check(both.size() == 2, "no row where the voice is not offered");
        String text = StoryDownloads.voiceText(voiceTot, 0, false, false, "By its makers.");
        check(text.contains("1.4\u00A0GB · not on this phone") && text.contains("Apache License 2.0\nhttps://www.apache.org/licenses/LICENSE-2.0")
                && text.endsWith("By its makers.") && text.contains("English only"), "what the voice's page says: " + text);
        check(StoryDownloads.voiceText(voiceTot, voiceTot, true, false, "").contains("1.4\u00A0GB · on this phone"), "installed");
        check(StoryDownloads.voiceText(voiceTot, 700_000_000L, false, false, "").contains("paused, 0.7 of 1.4\u00A0GB"), "part of it is here");
        check(StoryDownloads.voiceText(voiceTot, 700_000_000L, false, true, "").contains("downloading, 0.7 of 1.4\u00A0GB"), "coming");

        // 7c. A book needs Qwen4 too, and that is said before anything is downloaded for it
        String qwen = StoryDownloads.chatModelNote(46_920_402_677L, false, false);
        check(qwen.equals("Qwen4 writes the story, and it is not on this phone yet. It is a separate download of about 47\u00A0GB, in Settings → Model."), qwen);
        check(StoryDownloads.chatModelNote(46_920_402_677L, true, false).contains("it is not complete on this phone yet"), "a part of it is here");
        check(StoryDownloads.chatModelNote(46_920_402_677L, false, true).startsWith(qwen + " This phone is probably too old for it"), "too old for Qwen4");

        // 8. bytesInDir counts nested model/part files and ignores tiny marker files
        File tmp = File.createTempFile("story-dl-test", "");
        tmp.delete();
        tmp.mkdirs();
        try {
            File sub = new File(tmp, "split_files/vae");
            sub.mkdirs();
            try (FileOutputStream os = new FileOutputStream(new File(sub, "vae.part"))) {
                os.write(new byte[4096]);
            }
            try (FileOutputStream os = new FileOutputStream(new File(tmp, ".verified"))) {
                os.write(new byte[32]);
            }
            check(StoryDownloads.bytesInDir(tmp) == 4096L, "bytesInDir counts nested part files and skips markers");
        } finally {
            new File(tmp, "split_files/vae/vae.part").delete();
            new File(tmp, "split_files/vae").delete();
            new File(tmp, "split_files").delete();
            new File(tmp, ".verified").delete();
            tmp.delete();
        }

        System.out.println("StoryDownloadsTest: " + checks + " checks passed");
    }
}
