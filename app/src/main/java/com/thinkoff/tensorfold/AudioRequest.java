package com.thinkoff.tensorfold;

/**
 * Both processes parse and safety-check the same audio request. A refused line is never retained on the request.
 * Supports both standalone chat requests ("make a sound of rain") and Dreamworld story cues (with bedtime Rule 7).
 */
final class AudioRequest {
    final String line;
    final String description;
    final String kind;
    final int seconds;
    final String language;
    final String refusal;

    private AudioRequest(String line, String description, String kind, int seconds, String language, String refusal) {
        this.line = line;
        this.description = description;
        this.kind = kind;
        this.seconds = seconds;
        this.language = language;
        this.refusal = refusal;
    }

    static AudioRequest parse(String line) {
        AudioPrompt prompt = AudioPrompt.parse(line);
        if (prompt == null) return null;
        AudioSafety.Result result = AudioSafety.check(line);
        if (result.allowed()) result = AudioSafety.check(prompt.description);
        return result.allowed()
                ? new AudioRequest(line, prompt.description, prompt.kind, prompt.seconds, prompt.language, null)
                : new AudioRequest(null, null, null, 0, null, result.message);
    }

    /** Validates a Dreamworld story sound/music cue (already English) against standard or bedtime rules. */
    static AudioRequest forStoryCue(String cue, String kind, int seconds, boolean bedtime) {
        if (cue == null || cue.trim().isEmpty()) return null;
        String clean = cue.replaceAll("[\\s\u00a0]+", " ").trim();
        if (clean.length() > AudioPrompt.MAX_LENGTH) return null;
        String normKind;
        if (AudioPrompt.KIND_SFX.equals(kind) || "small-sfx".equals(kind)) {
            normKind = AudioPrompt.KIND_SFX;
        } else if (AudioPrompt.KIND_MUSIC.equals(kind) || "small-music".equals(kind)) {
            normKind = AudioPrompt.KIND_MUSIC;
        } else {
            return null;
        }
        AudioSafety.Result result = bedtime ? AudioSafety.checkBedtime(clean) : AudioSafety.check(clean);
        int clamped = seconds <= 0 ? 10 : Math.max(AudioPrompt.MIN_SECONDS, Math.min(seconds, AudioPrompt.MAX_SECONDS));
        return result.allowed()
                ? new AudioRequest(clean, clean, normKind, clamped, "en", null)
                : new AudioRequest(null, null, null, 0, null, result.message);
    }

    /** Stable Audio 3 Small reads English prompts best; translate Finnish/German before unloading chat. */
    boolean needsTranslation() {
        return refusal == null && !"en".equals(language);
    }

    /** Re-checks a translated English prompt produced by the chat model before handing it to sa3.cpp. */
    static String checkTranslation(String text, boolean bedtime) {
        if (text == null || text.trim().isEmpty() || text.length() > AudioPrompt.MAX_LENGTH
                || text.contains("\n") || text.contains("<") || text.contains("\uFFFD")) {
            return "Please describe the sound in English for Stable Audio 3 Small.";
        }
        AudioSafety.Result result = bedtime ? AudioSafety.checkBedtime(text) : AudioSafety.check(text);
        return result.allowed() ? null : result.message;
    }
}
