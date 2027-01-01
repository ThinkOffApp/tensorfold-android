package com.thinkoff.tensorfold;

/**
 * One question's run of phone actions: at most MAX_STEPS, and Stop ends it at once (the step running is the last;
 * a confirm card waiting is answered No). Thread-safe: the chat, the overlay's Stop and the action thread share it.
 */
final class PhoneLoop {
    static final int MAX_STEPS = 15;

    private final int max;
    private int steps;
    private boolean stopped;
    private boolean used;

    PhoneLoop() {
        this(MAX_STEPS);
    }

    PhoneLoop(int max) {
        this.max = max;
    }

    /** A new question: the count starts again and a Stop from before no longer holds. */
    synchronized void begin() {
        steps = 0;
        stopped = false;
        used = false;
    }

    /** Takes one step if the run may go on; false once stopped or at the cap. */
    synchronized boolean step() {
        if (stopped || steps >= max) return false;
        steps++;
        used = true;
        return true;
    }

    synchronized void stop() {
        stopped = true;
        notifyAll();
    }

    synchronized boolean stopped() {
        return stopped;
    }

    synchronized boolean capReached() {
        return steps >= max;
    }

    synchronized int steps() {
        return steps;
    }

    /** True once a step ran in this question. */
    synchronized boolean used() {
        return used;
    }

    /** Why a step was not taken, for the model and the chat. */
    synchronized String why() {
        if (stopped) return "the user pressed Stop";
        return "the limit of " + max + " phone steps for one question is reached";
    }
}
