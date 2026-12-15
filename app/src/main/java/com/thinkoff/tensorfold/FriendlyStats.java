package com.thinkoff.tensorfold;

/**
 * The plain-words part of the stats line after a reply: reading speed from the measured decode speed, and how warm
 * the phone is. Nothing here is estimated beyond the fixed 0.75 words per token (the iPhone app's FriendlyStats).
 */
final class FriendlyStats {
    private FriendlyStats() {}

    /** English text runs at about 0.75 words per token. */
    static final double WORDS_PER_TOKEN = 0.75;

    /**
     * "about 7 words a second" from the measured decode tokens per second; null when there is no measurement (0,
     * negative or not a number).
     */
    static String wordsLine(double decodeTokPerSec) {
        if (!Double.isFinite(decodeTokPerSec) || decodeTokPerSec <= 0) return null;
        long words = Math.round(decodeTokPerSec * WORDS_PER_TOKEN);
        if (words < 1) return "less than 1 word a second";
        return words == 1 ? "about 1 word a second" : "about " + words + " words a second";
    }

    enum Heat {
        COOL("cool"), WARM("warm"), HOT("hot");

        final String label;

        Heat(String label) {
            this.label = label;
        }
    }

    /**
     * PowerManager's thermal status: 0 none is cool; 1 light, 2 moderate and 3 severe are warm; 4 critical (or above:
     * emergency, shutdown) is hot. The same steps as the iPhone's thermal states (nominal; fair and serious; critical).
     */
    static Heat heat(int thermalStatus) {
        if (thermalStatus < 1) return Heat.COOL;
        if (thermalStatus <= 3) return Heat.WARM;
        return Heat.HOT;
    }
}
