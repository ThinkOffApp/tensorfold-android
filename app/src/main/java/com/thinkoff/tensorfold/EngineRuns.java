package com.thinkoff.tensorfold;

import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Whose turn it is on the one native engine, and what ends a run. The app's own runs (the chat, a room, Group mode) go
 * ahead of the callers of Connect, who wait in line, up to MAX_QUEUE of them. There are two ways to end a run: stop()
 * is the person's Stop and ends the app's own run that writes and every one that waits, never a Connect caller's;
 * cancel(run) ends that one run only, whether it writes or waits. A connected app that hung up used the first one, so a
 * chat message waiting for the engine ended without an answer (24 Dec 2026). No Android and no native code in here, see
 * EngineRunsTest and EngineBridgeQueueTest.
 */
final class EngineRuns {
    interface Native {
        void generate(String model, byte[] messages, EngineBridge.Stream stream);
        /** Ends what the engine is writing now. The engine forgets it when its next run begins. */
        void stop();
        default boolean unload() { return false; }
        default void linkLost(String name) { }
    }

    /** One answer of the engine, held by whoever asked for it. Used again only after it has ended. */
    static final class Run {
        private volatile boolean cancelled, writing, cut;
        /** A Connect caller's, which the person's Stop does not end. */
        private volatile boolean caller;

        /** Whoever started it wants no more of it. */
        boolean cancelled() { return cancelled; }
        /** It has the engine now; before that it waits for another run to end. */
        boolean writing() { return writing; }
        /** Its last run was ended early or never began: what it wrote is not a whole answer. */
        boolean cut() { return cut; }
    }

    interface PreRun {
        /** Runs once the engine is this caller's. The model to run, or null to give the turn back. */
        String prepare();
    }

    interface WaitPoll {
        /** Asked about twice a second while a caller waits in line, never under the lock. False: the caller has left. */
        boolean alive();
    }

    /**
     * One caller's place in line. A request that may write twice (tool_mode "select") keeps admission for its second
     * run even with a full queue. Waiting callers go first, then the continuation, then later arrivals.
     */
    static final class Place { }

    static final int MAX_QUEUE = 8;

    private final Native engine;
    /** Held only for a moment, never while the engine writes: {@code taken} says that a run has it. */
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition turn = lock.newCondition();
    private volatile boolean taken;
    private final ArrayDeque<Place> line = new ArrayDeque<>();
    /**
     * Whether the app's own chat is in the middle of a turn, set by the chat screen. A turn with tools or phone control is
     * several runs, and between them no Connect caller starts: its run would keep the person waiting and replace the
     * prompt the engine has read.
     */
    volatile java.util.function.BooleanSupplier chatTurn;
    /** Not longer than this after the turn's last run: a step may wait for a tap that never comes. */
    long stepGapMs = 30_000;
    private boolean ownRan;
    private long ownEndedNs;
    /** The app's own runs that wait, and those of them that wait only for a moment (Group mode, Talk in room). */
    private int ownWaiting, ownWaitingShort;
    /** How long those two wait for a Connect caller to finish. Longer, and their answer comes too late for the talk. */
    long shortWaitMs = 20_000;
    private volatile int stops;
    /** The run that has the engine. */
    private Run current;
    /** The model that ran last: the engine keeps its files open until another one runs. */
    private String open;
    private long held;

    EngineRuns(Native engine) { this.engine = engine; }

    boolean busy() { return taken; }

    /** An image or a document operation can hold a turn across several native calls. */
    final class Exclusive implements AutoCloseable {
        private final Run run = new Run();

        /** Generate without giving up the turn between setup, token counting and native execution. */
        synchronized boolean generate(String model, byte[] messages, EngineBridge.Stream out) {
            if (!run.writing || run.cancelled) return false;
            int asked = stops;
            write(run, asked, model, messages, out);
            return !ended(run, asked);
        }

        void abort() { cancel(run); }

        synchronized boolean prefill(String model, java.util.function.BooleanSupplier read) {
            if (!run.writing || run.cancelled) return false;
            opens(model);
            int asked = stops;
            return read.getAsBoolean() && !ended(run, asked);
        }

        /** Off the UI thread, before binding the picture service. */
        synchronized boolean unload() {
            if (!run.writing) return false;
            synchronized (EngineRuns.this) {
                if (open == null) return true;
            }
            if (!engine.unload()) return false;
            closed();
            return true;
        }

        @Override public synchronized void close() {
            if (run.writing) give(run, null);
        }
    }

    Exclusive tryExclusive() {
        lock.lock();
        try {
            if (taken || ownWaiting != 0 || !line.isEmpty()) return null;
            Exclusive picture = new Exclusive();
            take(picture.run);
            return picture;
        } finally {
            lock.unlock();
        }
    }

    /** How many Connect callers wait in line. */
    int inLine() {
        lock.lock();
        try { return line.size(); } finally { lock.unlock(); }
    }

    private synchronized void opens(String model) {
        if (model.equals(open)) return;
        open = model;
        held = 0;
    }

    /**
     * This model's files, {@code bytes} of them, are being deleted. True when the engine has them open: their space
     * then comes back only when another model runs or the app is closed fully. An image turn also closes the model.
     */
    synchronized boolean deletedWhileOpen(String model, long bytes) {
        if (!java.util.Objects.equals(model, open)) return false;
        if (held == 0) held = bytes;   // downloaded and deleted again: the engine still has the first files
        return true;
    }

    /** The engine closes every model when a run fails, so nothing of a deleted one is kept. */
    private synchronized void closed() {
        open = null;
        held = 0;
    }

    synchronized long heldBytes() { return held; }

    void stop() {
        lock.lock();
        try {
            stops++;
            // Still with the lock, or the engine could already be the next run's. It only sets a flag.
            if (current != null && !current.caller) engine.stop();
            turn.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** Never touches the next run: this one stays current until it has given the engine back. */
    void cancel(Run run) {
        if (run == null) return;
        lock.lock();
        try {
            run.cancelled = true;
            if (run == current) engine.stop();
            turn.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** With the lock held. */
    private final ThreadLocal<Run> local = new ThreadLocal<>();

    /** End only the current callback's generation. A GPU check can stop after
     * receiving its expected text without cancelling the user's next step. */
    void finishOutput() {
        Run run = local.get();
        if (run == null) return;
        lock.lock();
        try {
            if (current == run) engine.stop();
        } finally {
            lock.unlock();
        }
    }

    /** Model cleanup, memory pressure and KV snapshots share the generation gate. */
    final class Maintenance implements AutoCloseable {
        private final Run owner = new Run();
        private Maintenance() { take(owner); }
        void reset() { closed(); }
        public void close() {
            if (local.get() != owner) throw new IllegalStateException("Invalid engine owner");
            give(owner, null);
        }
    }

    Maintenance maintenance(boolean wait) {
        lock.lock();
        try {
            if (local.get() != null) throw new IllegalStateException("Nested engine access");
            while (taken) {
                if (!wait) return null;
                turn.awaitUninterruptibly();
            }
            return new Maintenance();
        } finally {
            lock.unlock();
        }
    }

    private void take(Run run) {
        local.set(run);
        taken = true;
        current = run;
        run.writing = true;
    }

    /** {@code kept}: a continuation that yields to waiting callers. */
    private void give(Run run, Place kept) {
        lock.lock();
        try {
            local.remove();
            current = null;
            run.writing = false;
            if (!run.caller) {
                ownRan = true;
                ownEndedNs = System.nanoTime();
            }
            if (kept != null) line.addLast(kept);
            taken = false;
            turn.signalAll();
        } finally {
            lock.unlock();
        }
    }

    boolean generate(Run run, boolean wait, String model, byte[] messages, Runnable setup, EngineBridge.Stream stream) {
        return generate(run, wait, model, messages, setup, stream, null);
    }

    /**
     * One of the app's own runs. Waits for the engine when {@code wait} is set. Without it, returns false at once while
     * another of the app's own runs has the engine or waits for it. Behind a Connect caller it does wait, ahead of the
     * line but not longer than shortWaitMs: the next in line takes the engine in the same moment, so a run that never
     * waits would hardly ever get it. {@code cleanup} runs after setup in any case, before anyone else can have the engine.
     */
    boolean generate(Run run, boolean wait, String model, byte[] messages, Runnable setup, EngineBridge.Stream stream, Runnable cleanup) {
        final int asked;
        lock.lock();
        try {
            // Stop pressed while this run waited: the engine clears its stop flag when a run begins, so that Stop would
            // be lost and the run would go ahead (a reviewer, 18 Dec 2026, a tester: "stop button does not work").
            asked = stops;
            if (taken && !wait && !callerOnly()) return false;
            run.cut = true;   // until it has ended by itself
            if (!wait && !waitShort(run, asked)) return false;
            ownWaiting++;
            try {
                while (taken && !run.cancelled && stops == asked) turn.awaitUninterruptibly();
            } finally {
                ownWaiting--;
            }
            if (run.cancelled || stops != asked) {
                turn.signalAll();
                return true;
            }
            take(run);
        } finally {
            lock.unlock();
        }
        Throwable generationFailure = null;
        try {
            if (setup != null) setup.run();
            write(run, asked, model, messages, stream);
            run.cut = ended(run, asked);
        } catch (RuntimeException | Error failure) {
            generationFailure = failure;
            throw failure;
        } finally {
            try {
                if (cleanup != null) {
                    try {
                        cleanup.run();
                    } catch (RuntimeException | Error cleanupFailure) {
                        if (generationFailure != null) generationFailure.addSuppressed(cleanupFailure);
                        else throw cleanupFailure;
                    }
                }
            } finally {
                give(run, null);
            }
        }
        return true;
    }

    /** With the lock held, and the engine taken: by a Connect caller, and no run of the app that may wait is waiting. */
    private boolean callerOnly() { return current.caller && ownWaiting == ownWaitingShort; }

    /** With the lock held. True: the engine is free. False: it was too long, the app's own chat came, or it was ended. */
    private boolean waitShort(Run run, int asked) {
        long left = shortWaitMs * 1_000_000L;
        ownWaiting++;
        ownWaitingShort++;
        try {
            while (!run.cancelled && stops == asked && ownWaiting == ownWaitingShort) {
                if (!taken) return true;
                if (left <= 0 || !current.caller) return false;
                left = turn.awaitNanos(left);
            }
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            ownWaiting--;
            ownWaitingShort--;
            turn.signalAll();
        }
    }

    /**
     * A Connect caller's run: waits in line behind the app's own. {@code before} runs only once the turn has come;
     * {@code keep}: after this run the place moves to the back of the line until the next run with it, or leave().
     * False when the line is full, the caller has left or {@code before} gave the turn back.
     */
    boolean generateQueued(Place place, boolean keep, Run run, byte[] messages, PreRun before, EngineBridge.Stream stream,
                           Runnable cleanup, WaitPoll poll) {
        run.caller = true;
        lock.lock();
        try {
            if (mustWait(null)) {
                if (!line.contains(place)) {
                    if (line.size() >= MAX_QUEUE) return false;
                    line.addLast(place);
                }
                try {
                    while (mustWait(place)) {
                        if (run.cancelled) return false;
                        try {
                            turn.await(taken ? 500 : 100, TimeUnit.MILLISECONDS);   // nobody signals the end of the chat's turn
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return false;
                        }
                        if (run.cancelled) return false;
                        if (poll != null && mustWait(place)) {
                            boolean here;
                            lock.unlock();
                            try {
                                here = poll.alive();
                            } finally {
                                lock.lock();
                            }
                            if (!here || run.cancelled) return false;
                        }
                    }
                } finally {
                    line.remove(place);
                    turn.signalAll();
                }
            }
            if (run.cancelled) {
                turn.signalAll();
                return false;
            }
            run.cut = true;
            take(run);
        } finally {
            lock.unlock();
        }
        try {
            String model = before.prepare();
            if (model == null) return false;
            write(run, 0, model, messages, stream);
            run.cut = ended(run, 0);
            return true;
        } finally {
            try {
                if (cleanup != null) cleanup.run();
            } finally {
                give(run, keep ? place : null);
            }
        }
    }

    /** Gives up a place that was kept. */
    void leave(Place place) {
        lock.lock();
        try {
            if (line.remove(place)) turn.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** With the lock held: a Connect caller cannot start now. {@code place}: its own in the line, null when it just came. */
    private boolean mustWait(Place place) {
        return taken || ownFirst() || line.peekFirst() != place;
    }

    /** With the lock held: one of the app's own runs waits, or the chat's turn has another step to come. */
    private boolean ownFirst() {
        if (ownWaiting > 0) return true;
        if (!ownRan) return false;
        java.util.function.BooleanSupplier turn = chatTurn;
        ownRan = System.nanoTime() - ownEndedNs < stepGapMs * 1_000_000L && turn != null && turn.getAsBoolean();
        return ownRan;
    }

    private boolean ended(Run run, int asked) { return run.cancelled || !run.caller && stops != asked; }

    /**
     * Android can cut the engine's link to the phone's AI chip or GPU while the app is in the background
     * (HmxGemmFailed with "Broken pipe", Fold8, 17 Dec 2026). The engine then drops everything and loads again on
     * the next run, so a run that lost the link before writing anything is run once more instead of shown as an error.
     */
    private void write(Run run, int asked, String model, byte[] messages, EngineBridge.Stream stream) {
        if (ended(run, asked)) return;   // while the switches were set
        LostLink lost = new LostLink();
        // The engine names an error as its last words. Without them it refused the messages before it touched a
        // model, or the error is the listener's own: the files stay open then.
        boolean[] said = {false};
        EngineBridge.Stream out = text -> {
            // Ended in the moment before the engine cleared its stop flag: told again with the first words.
            if (ended(run, asked)) engine.stop();
            said[0] = false;
            stream.token(text);
            said[0] = true;
        };
        opens(model);
        try {
            engine.generate(model, messages, text -> { if (!lost.holds(text)) out.token(text); });
        } catch (IllegalStateException e) {
            if (said[0] || lost.again()) closed();
            if (!lost.again() || ended(run, asked)) throw e;
            engine.linkLost(lost.name());
            opens(model);
            try {
                engine.generate(model, messages, out);
            } catch (IllegalStateException again) {
                if (said[0]) closed();
                throw again;
            }
        }
    }
}
