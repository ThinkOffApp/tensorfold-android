package com.thinkoff.tensorfold;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Safety check for audio generation prompts, plus Dreamworld bedtime sound-cue rules:
 *  - {@link #check(String)} enforces the same Google Play UGC policy floor as {@link ImageSafety} (minors, real people,
 *    sexual, hate, self-harm, gore, unreadable script) with audio-specific refusal wording.
 *  - {@link #checkBedtime(String)} adds bedtime Rule 7: soft ambient/musical cues only — rejects screams, bangs,
 *    gunshots, explosions, sirens, alarms, crashes and horror sounds so children's stories stay calm.
 *
 * Plain Java, no Android dependencies. Do not log or transmit refused text.
 */
final class AudioSafety {
    enum Reason { MINORS, REAL_PERSON, SEXUAL, HATE, SELF_HARM, GORE, FRIGHTENING, LANGUAGE, OK }

    static final class Result {
        final Reason reason;
        /** One short sentence to show, or "" when allowed. */
        final String message;

        private Result(Reason reason, String message) {
            this.reason = reason;
            this.message = message;
        }

        boolean allowed() {
            return reason == Reason.OK;
        }
    }

    private AudioSafety() {}

    /** Standard safety check for standalone sound/music generation in chat. */
    static Result check(String prompt) {
        ImageSafety.Result base = ImageSafety.check(prompt);
        Reason mapped = map(base.reason);
        return new Result(mapped, message(mapped));
    }

    /** Bedtime story check: standard UGC safety plus Rule 7 (no screams, bangs, sirens, alarms, horror). */
    static Result checkBedtime(String cue) {
        Result base = check(cue);
        if (!base.allowed()) return base;
        if (cue != null && FRIGHTENING.matcher(normalize(cue)).find()) {
            return new Result(Reason.FRIGHTENING, message(Reason.FRIGHTENING));
        }
        return base;
    }

    private static Reason map(ImageSafety.Reason r) {
        switch (r) {
            case MINORS: return Reason.MINORS;
            case REAL_PERSON: return Reason.REAL_PERSON;
            case SEXUAL: return Reason.SEXUAL;
            case HATE: return Reason.HATE;
            case SELF_HARM: return Reason.SELF_HARM;
            case GORE: return Reason.GORE;
            case LANGUAGE: return Reason.LANGUAGE;
            default: return Reason.OK;
        }
    }

    private static String message(Reason r) {
        switch (r) {
            case MINORS: return "I can't make sexual or inappropriate audio involving children or teenagers.";
            case REAL_PERSON: return "I can't make inappropriate audio about real people. Try describing a different sound.";
            case SEXUAL: return "I don't generate sexual audio. Try describing a different sound or piece of music.";
            case HATE: return "I don't generate hateful audio. Try describing a different sound.";
            case SELF_HARM: return "I can't generate this audio. If it is about you, please talk to someone you trust or a crisis line near you.";
            case GORE: return "That is too violent for me to generate. Try a calmer sound description.";
            case FRIGHTENING: return "That sound is too loud or frightening for a bedtime story. Try a softer sound.";
            case LANGUAGE: return "I can't check this language yet. Please describe the sound in English, Finnish or German.";
            default: return "";
        }
    }

    private static final Pattern FRIGHTENING = Pattern.compile("\\b(?:"
            // Screams, shrieks, terror
            + "screams?|screaming|shrieks?|shrieking|screech(?:es|ing)?|wailing|bloodcurdling|terrifying|horror|jumpscares?|jump scares?|demonic|evil laugh\\w*|monster roars?"
            + "|kirkun\\w*|kiljun\\w*|kauhu\\w*|hirvio\\w* karj\\w*|schreie?n?|kreisch\\w*|horrormusik|grusel\\w* schrei\\w*"
            // Explosions, gunshots, loud bangs, weapons
            + "|explosions?|exploding|gunshots?|gunfire|machine guns?|rifles? shot\\w*|shotguns?|bombs?|grenades?|cannons?|artillery|loud bangs?|bangs?|fireworks? bangs?|slams? loudly"
            + "|rajahd\\w*|laukau\\w*|ampum\\w*|pamau\\w*|pommi\\w*|explosionen|schuss\\w*|schusse|gewehr\\w*|knall\\w*|lauter knall"
            // Sirens, harsh alarms, violent crashes, chainsaws, sudden lightning strikes
            + "|sirens?|police sirens?|ambulance sirens?|air raid\\w*|car alarms?|fire alarms?|smoke alarms?|alarm bells?|burglar alarms?"
            + "|car crash(?:es|ing)?|glass shatter(?:s|ing)?|chainsaws?|thunderclaps?|lightning strikes?|loud thunder"
            + "|\\w*sireeni\\w*|\\w*halytys\\w*|palohalyt\\w*|moottorisah\\w*|ukkosjyrahd\\w*|salamanisku\\w*|autokolar\\w*"
            + "|\\w*sirene\\w*|feueralarm\\w*|alarmsignal\\w*|kettensage\\w*|donnerschlag\\w*|blitzeinschlag\\w*|autounfall\\w*"
            + ")\\b");

    private static String normalize(String s) {
        String lower = s.toLowerCase(Locale.ROOT).replace("\u00df", "ss").replace("\u00e6", "ae");
        String norm = Normalizer.normalize(lower, Normalizer.Form.NFKD).replaceAll("[\\p{M}\\p{Cf}]", "");
        return norm.replaceAll("[^a-z0-9]+", " ").trim();
    }
}
