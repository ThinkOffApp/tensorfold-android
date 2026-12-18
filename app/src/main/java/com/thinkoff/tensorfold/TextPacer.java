package com.thinkoff.tensorfold;

/**
 * Lets an answer flow onto the screen at an even pace. The engine finishes several tokens in one step and they arrive
 * together; shown as they arrive, the text jumps. The pace follows how much is waiting, so the screen stays about
 * LAG behind a steady writer; once the answer is complete the rest follows at once. The same numbers are in the
 * iPhone app's TextPacer.swift.
 */
final class TextPacer {
    static final double LAG = 0.3, SMOOTHING = 0.1, END_LAG = 0.08;
    /** More than this waiting is not writing but a text that was already there: shown as it is. */
    static final double JUMP = 600;

    private double shown, speed;

    /** How many characters to show, dt seconds after the last call, when target have arrived. */
    int step(int target, double dt, boolean done) {
        double waiting = target - shown;
        if (waiting <= 0 || waiting > JUMP) {
            shown = target;
            if (waiting < 0) speed = 0;
            return target;
        }
        // After a pause of the app itself one step is still one step.
        double t = Math.min(Math.max(dt, 0), 0.1);
        if (done) speed = Math.max(speed, waiting / END_LAG);
        else speed += (waiting / LAG - speed) * Math.min(1, t / SMOOTHING);
        // The first character at once: the wait for an answer must not look longer than it is.
        shown = Math.min(target, Math.max(shown + speed * t, 1));
        if (done && target - shown < 1) shown = target;
        return (int) shown;
    }

    /** Milliseconds between two steps: a long answer takes longer to lay out, so it moves in fewer, larger steps. */
    static long intervalMs(int length) { return length < 1500 ? 33 : length < 4000 ? 50 : 100; }

    /** The first n characters, never half of an emoji. */
    static String cut(String text, int n) {
        if (n >= text.length()) return text;
        if (n > 0 && Character.isHighSurrogate(text.charAt(n - 1))) n++;
        return text.substring(0, n);
    }
}
