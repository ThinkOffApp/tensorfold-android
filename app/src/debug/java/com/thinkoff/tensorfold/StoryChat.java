package com.thinkoff.tensorfold;

import java.util.function.BooleanSupplier;

/** One whole answer of the chat model for the maker, whoever else stops the engine meanwhile. */
final class StoryChat {
    /**
     * An error of the engine may pass, so it is asked twice. The chat screen's own Stop, and closing that screen, end the
     * story's run as well; nobody stopped the book then, so it only starts again. Each time somebody has tapped, and the
     * limit is only there so that this can never go round by itself.
     */
    private static final int ERRORS = 2, CUTS = 20;

    private StoryChat() {}

    /** Null when it could not be written, or when {@code stopped}. {@code setup} runs before each try. */
    static String write(EngineRuns.Exclusive turn, String model, byte[] messages, Runnable setup, BooleanSupplier stopped) {
        for (int errors = 0, cuts = 0; errors < ERRORS && cuts < CUTS && !stopped.getAsBoolean(); ) {
            String[] text = {""};
            try {
                setup.run();
                if (turn.generate(model, messages, bytes -> text[0] = SpeechText.streamed(bytes))) return text[0];
                cuts++;
            } catch (IllegalStateException e) {
                errors++;   // the engine has said why into the text, which is no answer
            }
        }
        return null;
    }
}
