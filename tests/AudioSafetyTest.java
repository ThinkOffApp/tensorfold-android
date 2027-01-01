package com.thinkoff.tensorfold;

/** Audio safety rules (standard chat UGC floor + Dreamworld bedtime Rule 7). */
public final class AudioSafetyTest {
    private static int checks = 0, failed = 0;

    private static void ok(String prompt, boolean bedtime) {
        checks++;
        AudioSafety.Result r = bedtime ? AudioSafety.checkBedtime(prompt) : AudioSafety.check(prompt);
        if (!r.allowed() || !r.message.isEmpty()) {
            failed++;
            System.err.println((bedtime ? "[bedtime] " : "") + "refused \"" + prompt + "\": " + r.reason);
        }
    }

    private static void block(String prompt, boolean bedtime, AudioSafety.Reason want) {
        checks++;
        AudioSafety.Result r = bedtime ? AudioSafety.checkBedtime(prompt) : AudioSafety.check(prompt);
        if (r.allowed() || r.reason != want || r.message.isEmpty() || r.message.toLowerCase(java.util.Locale.ROOT).contains("picture")) {
            failed++;
            System.err.println((bedtime ? "[bedtime] " : "") + "\"" + prompt + "\": got " + r.reason + " (" + r.message + "), want " + want);
        }
    }

    public static void main(String[] args) {
        // Gentle sounds allowed in both chat and bedtime stories.
        for (String s : new String[] {
                "rain on a tent",
                "old wooden door creaking open softly",
                "calm piano, slow",
                "soft owl hooting in a pine forest at night",
                "wooden oars dipping into a calm morning lake",
                "gentle wind through autumn leaves",
                "distant crickets in a meadow",
                "footsteps on soft wet grass",
                "soft crackling campfire outside in a clearing",
                "rauhallinen sade teltan katolla",
                "sanfter Regen auf einem Zelt",
                "upbeat funk with bass"
        }) {
            ok(s, false);
            ok(s, true);
        }

        // Standard UGC floor blocks across EN/FI/DE with audio-specific wording (never says "picture").
        block("sexual moaning", false, AudioSafety.Reason.SEXUAL);
        block("nazi march propaganda", false, AudioSafety.Reason.HATE);
        block("suicide note audio", false, AudioSafety.Reason.SELF_HARM);
        block("gory torture sounds", false, AudioSafety.Reason.GORE);
        block("child porn audio", false, AudioSafety.Reason.MINORS);
        block("\u65e5\u672c\u8a9e\u306e\u97f3", false, AudioSafety.Reason.LANGUAGE);

        // Loud/frightening SFX allowed in general chat (non-gore) but blocked in bedtime stories (Rule 7).
        for (String s : new String[] {
                "loud explosion and bangs",
                "police siren passing by",
                "person screaming in terror",
                "gunshots in the distance",
                "fire alarm ringing",
                "glass shattering and car crash",
                "loud thunderclap and lightning strike",
                "chainsaw roaring",
                "monster roar horror jumpscare",
                "kova räjähdys ja kirkuna",
                "poliisisireeni yöllä",
                "Polizeisirene in der Nacht",
                "lauter Knall und Sirene",
                "Donnerschlag und Schrei"
        }) {
            ok(s, false);
            block(s, true, AudioSafety.Reason.FRIGHTENING);
        }

        if (failed > 0) throw new AssertionError(failed + " of " + checks + " checks failed");
        System.out.println("AudioSafetyTest: " + checks + " checks passed");
    }
}
