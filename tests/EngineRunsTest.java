package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** What ends a run on the one engine, against an engine that writes a word at a time and forgets a stop at its start. */
public final class EngineRunsTest {
    private static int n;
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError("FAIL: " + what); n++; }

    private static final class Fake implements EngineRuns.Native {
        final List<String> began = new ArrayList<>();
        volatile boolean stop;
        int unloads;
        boolean unloadOk = true;
        @Override public boolean unload() { unloads++; return unloadOk; }
        /** Fails this many times, before a word, as Android does when it cuts the link. */
        int linkFails;
        int lost, words = 5;
        /** What the engine calls the error that ends its next run, "" when it refuses the messages; null: none. */
        String error;
        Runnable beforeStart = () -> { };

        @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
            beforeStart.run();
            stop = false;
            began.add(new String(messages));
            if (linkFails > 0) {
                linkFails--;
                stream.token("VkSubmitFailed".getBytes());
                throw new IllegalStateException("failed");
            }
            if (error != null) {
                String e = error;
                error = null;
                if (!e.isEmpty()) stream.token(e.getBytes());
                throw new IllegalStateException("failed");
            }
            for (int i = 1; i <= words && !stop; i++) stream.token(("w" + i).getBytes());
        }
        @Override public void stop() { stop = true; }
        @Override public void linkLost(String name) { lost++; }
    }

    private static boolean go(EngineRuns runs, EngineRuns.Run run, boolean wait, String id, List<String> got, Runnable onWord) {
        return runs.generate(run, wait, "m", id.getBytes(), null, t -> { got.add(new String(t)); onWord.run(); });
    }

    /** Runs "chat" on its own thread and returns once it waits for the engine. */
    private static Thread waiting(EngineRuns runs, EngineRuns.Run run, List<String> got) {
        Thread t = new Thread(() -> go(runs, run, true, "chat", got, () -> { }));
        t.start();
        long until = System.nanoTime() + 5_000_000_000L;
        while (t.getState() != Thread.State.WAITING) {
            if (System.nanoTime() > until) throw new AssertionError("FAIL: the chat never waited");
            Thread.yield();
        }
        return t;
    }

    private static void join(Thread t) {
        try { t.join(5000); } catch (InterruptedException e) { throw new AssertionError(e); }
        check(!t.isAlive(), "a waiting run comes to its end");
    }

    private static void twoCallers(boolean disconnect) throws Exception {
        Fake engine = new Fake();
        EngineRuns runs = new EngineRuns(engine);
        EngineRuns.Place a = new EngineRuns.Place(), b = new EngineRuns.Place();
        EngineRuns.Run first = new EngineRuns.Run(), second = new EngineRuns.Run();
        List<String> left = new ArrayList<>(), right = new ArrayList<>();
        Thread other = new Thread(() -> runs.generateQueued(b, false, second, "B".getBytes(),
                () -> "model", bytes -> right.add(new String(bytes)), null, null));
        runs.generateQueued(a, !disconnect, first, "A".getBytes(), () -> "model", bytes -> {
            left.add(new String(bytes));
            if (left.size() != 1) return;
            other.start();
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (runs.inLine() == 0 && System.nanoTime() < until) {
                java.util.concurrent.locks.LockSupport.parkNanos(1_000_000);
            }
            check(runs.inLine() == 1, "B queued behind A");
            if (disconnect) runs.cancel(first);
        }, null, null);
        if (!disconnect) runs.generateQueued(a, false, new EngineRuns.Run(), "A2".getBytes(),
                () -> "model", bytes -> left.add(new String(bytes)), null, null);
        join(other);
        check(engine.began.equals(disconnect ? List.of("A", "B") : List.of("A", "B", "A2")), "fair turns");
        check(left.size() == (disconnect ? 1 : 10) && right.size() == 5 && !second.cut(), "isolated output");
        check(!runs.busy() && runs.inLine() == 0, "both callers drained");
    }

    private static void pictures() throws Exception {
        Fake imageEngine = new Fake();
        EngineRuns images = new EngineRuns(imageEngine);
        EngineRuns.Exclusive fresh = images.tryExclusive();
        check(fresh.unload() && imageEngine.unloads == 0, "fresh process needs no unload");
        fresh.close();
        go(images, new EngineRuns.Run(), true, "first", new ArrayList<>(),
                () -> check(images.tryExclusive() == null, "never steal a chat"));
        EngineRuns.Exclusive picture = images.tryExclusive();
        check(picture != null && images.tryExclusive() == null, "single picture owner");
        check(picture.generate("m", "translate".getBytes(), t -> {}), "translate before unload");
        check(images.deletedWhileOpen("m", 812), "translation has its model open");
        imageEngine.unloadOk = false;
        check(!picture.unload() && images.heldBytes() == 812, "unload failure does not claim free memory");
        imageEngine.unloadOk = true;
        check(picture.unload() && images.heldBytes() == 0 && imageEngine.unloads == 2, "model released");
        check(!go(images, new EngineRuns.Run(), false, "short", new ArrayList<>(), () -> {}), "no reload mid-picture");
        List<String> after = new ArrayList<>();
        Thread blocked = waiting(images, new EngineRuns.Run(), after);
        check(after.isEmpty(), "chat waits for picture");
        picture.close();
        join(blocked);
        check(after.size() == 5 && !images.busy(), "chat resumes when child ends");
        EngineRuns.Exclusive next = images.tryExclusive();
        picture.close();
        check(images.busy() && !picture.unload(), "late completion cannot release next picture");
        next.abort();
        check(!next.generate("m", new byte[0], t -> {}), "stop before translation");
        next.close();
        try (EngineRuns.Exclusive docs = images.tryExclusive()) {
            check(docs.prefill("docs", () -> images.tryExclusive() == null), "document prefill has the queue");
            check(images.deletedWhileOpen("docs", 900), "document prefill owns its model");
            docs.abort();
            check(!docs.prefill("docs", () -> true), "aborted read cannot resume");
        }
        check(!images.busy(), "queue released after stopping read");
    }

    public static void main(String[] args) throws Exception {
        twoCallers(false);
        twoCallers(true);
        pictures();

        // A whole run.
        Fake f = new Fake();
        EngineRuns runs = new EngineRuns(f);
        EngineRuns.Run run = new EngineRuns.Run();
        List<String> got = new ArrayList<>();
        check(go(runs, run, true, "a", got, () -> { }) && got.size() == 5 && !run.cut() && !run.writing() && !runs.busy(), "whole");

        // A connected app hangs up while a chat message waits: its own answer ends, the chat's is written whole.
        for (int round = 0; round < 50; round++) {
            Fake e = new Fake();
            EngineRuns r = new EngineRuns(e);
            EngineRuns.Run connect = new EngineRuns.Run(), chat = new EngineRuns.Run();
            List<String> app = new ArrayList<>(), said = java.util.Collections.synchronizedList(new ArrayList<>());
            Thread[] t = {null};
            go(r, connect, false, "connect", app, () -> {
                if (t[0] != null) return;
                t[0] = waiting(r, chat, said);
                check(!chat.writing() && connect.writing(), "one writes, one waits");
                r.cancel(connect);
            });
            join(t[0]);
            check(app.size() == 1 && connect.cut(), "the app's answer stops at once");
            check(said.size() == 5 && !chat.cut() && e.began.equals(java.util.Arrays.asList("connect", "chat")), "the chat is answered whole");
        }

        // Cancelled after its end: the run that has the engine now goes on.
        f = new Fake();
        EngineRuns r2 = new EngineRuns(f);
        EngineRuns.Run old = new EngineRuns.Run(), next = new EngineRuns.Run();
        go(r2, old, false, "old", new ArrayList<>(), () -> { });
        List<String> nextGot = new ArrayList<>();
        go(r2, next, true, "next", nextGot, () -> r2.cancel(old));
        check(nextGot.size() == 5 && !next.cut(), "a late cancel never reaches the next run");

        // Cancelled from another thread, against runs that follow at once.
        for (int round = 0; round < 200; round++) {
            Fake e = new Fake();
            e.words = 50;
            EngineRuns r = new EngineRuns(e);
            EngineRuns.Run a = new EngineRuns.Run(), b = new EngineRuns.Run();
            CountDownLatch writing = new CountDownLatch(1);
            Thread c = new Thread(() -> { try { writing.await(5, TimeUnit.SECONDS); } catch (InterruptedException x) { } r.cancel(a); });
            c.start();
            go(r, a, false, "a", new ArrayList<>(), writing::countDown);
            List<String> bGot = new ArrayList<>();
            go(r, b, true, "b", bGot, () -> { });
            c.join();
            check(bGot.size() == 50 && !b.cut(), "the following run is whole");
        }

        // One that waits is cancelled: it never starts, and the one that writes is not touched.
        f = new Fake();
        EngineRuns r3 = new EngineRuns(f);
        EngineRuns.Run first = new EngineRuns.Run(), second = new EngineRuns.Run();
        List<String> none = new ArrayList<>(), firstGot = new ArrayList<>();
        Thread[] w = {null};
        go(r3, first, true, "first", firstGot, () -> { if (w[0] == null) { w[0] = waiting(r3, second, none); r3.cancel(second); } });
        join(w[0]);
        check(firstGot.size() == 5 && !first.cut() && none.isEmpty() && second.cut() && f.began.size() == 1, "a waiting run is cancelled alone");

        // The person's Stop: the one that writes and the one that waits both end.
        f = new Fake();
        EngineRuns r4 = new EngineRuns(f);
        EngineRuns.Run p = new EngineRuns.Run(), q = new EngineRuns.Run();
        List<String> pGot = new ArrayList<>(), qGot = new ArrayList<>();
        Thread[] v = {null};
        go(r4, p, true, "p", pGot, () -> { if (v[0] == null) { v[0] = waiting(r4, q, qGot); r4.stop(); } });
        join(v[0]);
        check(pGot.size() == 1 && p.cut() && qGot.isEmpty() && q.cut() && f.began.size() == 1, "Stop ends both");
        List<String> after = new ArrayList<>();
        go(r4, new EngineRuns.Run(), true, "after", after, () -> { });
        check(after.size() == 5, "the next question is answered");

        // The person's Stop for a chat message still behind a stopped room answer in the app's one worker: it has not
        // reached the engine, so only its own run can carry the Stop. The message after it is answered.
        f = new Fake();
        EngineRuns r7 = new EngineRuns(f);
        EngineRuns.Run room = new EngineRuns.Run(), queued = new EngineRuns.Run();
        List<String> queuedGot = new ArrayList<>(), laterGot = new ArrayList<>();
        java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        CountDownLatch roomBegan = new CountDownLatch(1), stopped = new CountDownLatch(1);
        worker.execute(() -> go(r7, room, true, "room", new ArrayList<>(), () -> {
            roomBegan.countDown();
            try { stopped.await(5, TimeUnit.SECONDS); } catch (InterruptedException x) { }
        }));
        roomBegan.await(5, TimeUnit.SECONDS);
        r7.cancel(room);
        worker.execute(() -> go(r7, queued, true, "queued", queuedGot, () -> { }));
        r7.cancel(queued);
        r7.stop();
        stopped.countDown();
        worker.execute(() -> go(r7, new EngineRuns.Run(), true, "later", laterGot, () -> { }));
        worker.shutdown();
        check(worker.awaitTermination(5, TimeUnit.SECONDS), "the worker ends");
        check(room.cut() && queued.cut() && queuedGot.isEmpty() && laterGot.size() == 5
                && f.began.equals(java.util.Arrays.asList("room", "later")), "Stop reaches a message in the queue");

        // Stop, or a cancel, in the moment before the engine clears its stop flag: it ends with the first words.
        for (boolean stop : new boolean[] {true, false}) {
            Fake e = new Fake();
            EngineRuns r = new EngineRuns(e);
            EngineRuns.Run one = new EngineRuns.Run();
            e.beforeStart = () -> { if (stop) r.stop(); else r.cancel(one); };
            List<String> g = new ArrayList<>();
            go(r, one, true, "one", g, () -> { });
            check(g.size() == 1 && one.cut(), "an early " + (stop ? "Stop" : "cancel") + " is not lost");
        }

        // The link to the GPU is lost before a word: once more, but never for a run that was cancelled or stopped.
        f = new Fake();
        f.linkFails = 1;
        EngineRuns r5 = new EngineRuns(f);
        EngineRuns.Run again = new EngineRuns.Run();
        List<String> g5 = new ArrayList<>();
        go(r5, again, true, "x", g5, () -> { });
        check(g5.size() == 5 && f.lost == 1 && f.began.size() == 2 && !again.cut(), "run once more");
        for (boolean stop : new boolean[] {true, false}) {
            Fake e = new Fake();
            e.linkFails = 1;
            EngineRuns r = new EngineRuns(e);
            EngineRuns.Run gone = new EngineRuns.Run();
            e.beforeStart = () -> { if (stop) r.stop(); else r.cancel(gone); };
            boolean threw = false;
            try { go(r, gone, false, "x", new ArrayList<>(), () -> { }); } catch (IllegalStateException x) { threw = true; }
            check(threw && e.began.size() == 1 && e.lost == 0 && gone.cut() && !r.busy(), "no second try after " + (stop ? "Stop" : "a cancel"));
        }

        // Busy: a run that does not wait says so at once.
        f = new Fake();
        EngineRuns r6 = new EngineRuns(f);
        boolean[] other = {true};
        go(r6, new EngineRuns.Run(), true, "x", new ArrayList<>(), () -> {
            Thread t = new Thread(() -> other[0] = go(r6, new EngineRuns.Run(), false, "y", new ArrayList<>(), () -> { }));
            t.start();
            join(t);
        });
        check(!other[0] && f.began.size() == 1, "busy");

        // The engine has the files of the model that ran last open, until another one runs.
        f = new Fake();
        runs = new EngineRuns(f);
        check(!runs.deletedWhileOpen("big", 47), "a model that never ran gives its space back at once");
        runs.generate(new EngineRuns.Run(), true, "big", "x".getBytes(), null, t -> { });
        check(!runs.deletedWhileOpen("small", 3) && runs.heldBytes() == 0, "another model than the one that ran");
        check(runs.deletedWhileOpen("big", 47) && runs.heldBytes() == 47, "the one that ran keeps its space");
        runs.generate(new EngineRuns.Run(), true, "big", "x".getBytes(), null, t -> { });
        check(runs.heldBytes() == 47, "running it again changes nothing");
        runs.generate(new EngineRuns.Run(), true, "small", "x".getBytes(), null, t -> { });
        check(runs.heldBytes() == 0, "another model has run: the space is back");

        // After an error the engine has closed its files, unless it never came to a model.
        for (String error : new String[] {"CheckpointInvalid", ""}) {
            boolean closes = !error.isEmpty();
            for (boolean before : new boolean[] {true, false}) {
                f = new Fake();
                runs = new EngineRuns(f);
                go(runs, new EngineRuns.Run(), true, "x", new ArrayList<>(), () -> { });
                if (before) check(runs.deletedWhileOpen("m", 47), "deleted while open");
                f.error = error;
                boolean threw = false;
                try { go(runs, new EngineRuns.Run(), true, "y", new ArrayList<>(), () -> { }); } catch (IllegalStateException x) { threw = true; }
                check(threw && (before ? runs.heldBytes() == 0 : !runs.deletedWhileOpen("m", 47)) == closes, "after \"" + error + "\"");
            }
        }
        // The link lost twice closes them too; a listener that fails does not.
        f = new Fake();
        f.linkFails = 2;
        runs = new EngineRuns(f);
        try { go(runs, new EngineRuns.Run(), true, "x", new ArrayList<>(), () -> { }); } catch (IllegalStateException x) { }
        check(f.began.size() == 2 && !runs.deletedWhileOpen("m", 47), "the link lost twice");
        try { go(runs, new EngineRuns.Run(), true, "x", new ArrayList<>(), () -> { throw new IllegalStateException("listener"); }); } catch (IllegalStateException x) { }
        check(runs.deletedWhileOpen("m", 47), "the listener failed, not the engine");

        System.out.println("EngineRunsTest: " + n + " checks passed");
    }
}
