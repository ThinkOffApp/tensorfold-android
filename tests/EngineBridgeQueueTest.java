package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class EngineBridgeQueueTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static boolean queued(String prompt, EngineRuns.PreRun before, EngineBridge.Stream stream, Runnable cleanup, EngineRuns.WaitPoll poll) {
        return queued(prompt, before, stream, cleanup, poll, new EngineRuns.Run());
    }

    private static boolean queued(String prompt, EngineRuns.PreRun before, EngineBridge.Stream stream, Runnable cleanup, EngineRuns.WaitPoll poll,
                                  EngineRuns.Run run) {
        return EngineBridge.generateQueued(new EngineRuns.Place(), false, run, prompt, before, stream, cleanup, poll);
    }

    public static void main(String[] args) throws Exception {
        testFifoAndChatPriority();
        testStopFreesWaitingChatWithoutStoppingConnect();
        testStopRunPreventsLostLinkRetry();
        testStopWhileStarting();
        testDisconnectedWaiterEvicted();
        testQueueFullRejected();
        testChatTurnOfSeveralSteps();
        testShortWait();
        testSwitchesPutBackBeforeTheNextRun();
        EngineBridge.hooks = null;
        System.out.println("EngineBridgeQueueTest OK");
    }

    private static void testFifoAndChatPriority() throws Exception {
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch holderStarted = new CountDownLatch(1);
        CountDownLatch releaseHolder = new CountDownLatch(1);

        EngineBridge.hooks = new EngineBridge.NativeHooks() {
            @Override public boolean ready() { return true; }
            @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                String tag = new String(messages, StandardCharsets.UTF_8);
                order.add(tag);
                if ("c0".equals(tag)) {
                    holderStarted.countDown();
                    try { releaseHolder.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                }
            }
            @Override public void stop() {}
        };

        Thread t0 = new Thread(() -> queued("c0", () -> "m", x -> {}, null, null));
        t0.start();
        check(holderStarted.await(2, TimeUnit.SECONDS), "holder started");

        Thread t1 = new Thread(() -> queued("c1", () -> "m", x -> {}, null, null));
        t1.start(); Thread.sleep(40);
        Thread t2 = new Thread(() -> queued("c2", () -> "m", x -> {}, null, null));
        t2.start(); Thread.sleep(40);
        Thread chat = new Thread(() -> EngineBridge.generate("m", "chat", null, x -> {}));
        chat.start(); Thread.sleep(40);
        Thread t3 = new Thread(() -> queued("c3", () -> "m", x -> {}, null, null));
        t3.start(); Thread.sleep(40);

        releaseHolder.countDown();
        for (Thread t : new Thread[]{t0, t1, t2, chat, t3}) t.join(5000);

        List<String> expected = Arrays.asList("c0", "chat", "c1", "c2", "c3");
        check(expected.equals(order), "expected " + expected + " got " + order);
    }

    private static void testStopFreesWaitingChatWithoutStoppingConnect() throws Exception {
        CountDownLatch connectStarted = new CountDownLatch(1);
        CountDownLatch releaseConnect = new CountDownLatch(1);
        AtomicInteger stopCalls = new AtomicInteger();
        AtomicBoolean chatRan = new AtomicBoolean();

        EngineBridge.hooks = new EngineBridge.NativeHooks() {
            @Override public boolean ready() { return true; }
            @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                String tag = new String(messages, StandardCharsets.UTF_8);
                if ("connect".equals(tag)) {
                    connectStarted.countDown();
                    try { releaseConnect.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                } else {
                    chatRan.set(true);
                }
            }
            @Override public void stop() { stopCalls.incrementAndGet(); }
        };

        Thread c = new Thread(() -> queued("connect", () -> "m", x -> {}, null, null));
        c.start();
        check(connectStarted.await(2, TimeUnit.SECONDS), "connect started");

        Thread chat = new Thread(() -> EngineBridge.generate("m", "chat", null, x -> {}));
        chat.start();
        Thread.sleep(60);

        long t0 = System.nanoTime();
        EngineBridge.stop();
        chat.join(1000);
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        check(!chat.isAlive(), "waiting chat should exit promptly after stop()");
        check(elapsedMs < 500, "waiting chat exited in " + elapsedMs + "ms");
        check(!chatRan.get(), "stopped chat must not run");
        check(stopCalls.get() == 0, "stop() must not stop active Connect run");

        releaseConnect.countDown();
        c.join(2000);
    }

    /** A run that lost the GPU before its first word is run once more, but not for a caller that has left. */
    private static void testStopRunPreventsLostLinkRetry() throws Exception {
        for (boolean leaves : new boolean[]{false, true}) {
            CountDownLatch started = new CountDownLatch(1), go = new CountDownLatch(1);
            AtomicInteger calls = new AtomicInteger();
            EngineRuns.Run connect = new EngineRuns.Run();
            List<String> words = Collections.synchronizedList(new ArrayList<>());

            EngineBridge.hooks = new EngineBridge.NativeHooks() {
                @Override public boolean ready() { return true; }
                @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                    if (calls.incrementAndGet() > 1) {
                        stream.token("hello".getBytes(StandardCharsets.UTF_8));
                        return;
                    }
                    started.countDown();
                    try { go.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                    // As the engine does it: the error's name as text, then the exception.
                    stream.token("HmxGemmFailed".getBytes(StandardCharsets.UTF_8));
                    throw new IllegalStateException("TensorFold generation failed");
                }
                @Override public void stop() {}
            };

            AtomicBoolean threw = new AtomicBoolean();
            Thread c = new Thread(() -> {
                try {
                    queued("connect", () -> "m", x -> words.add(new String(x, StandardCharsets.UTF_8)), null, null, connect);
                } catch (IllegalStateException expected) {
                    threw.set(true);
                }
            });
            c.start();
            check(started.await(2, TimeUnit.SECONDS), "run started");
            check(connect.writing(), "it has the engine");
            if (leaves) EngineBridge.cancel(connect);
            go.countDown();
            c.join(2000);
            check(threw.get() == leaves, "a stopped run ends with the error, another one goes on");
            check(calls.get() == (leaves ? 1 : 2), "runs: " + calls.get());
            check(words.equals(leaves ? Collections.emptyList() : Collections.singletonList("hello")), "the error's name is not shown: " + words);
        }
    }

    /** The engine clears its stop flag when it starts, so a stop before that must be remembered here. */
    private static void testStopWhileStarting() throws Exception {
        AtomicBoolean flag = new AtomicBoolean();
        AtomicInteger written = new AtomicInteger();
        Runnable[] starting = {null};
        EngineBridge.hooks = new EngineBridge.NativeHooks() {
            @Override public boolean ready() { return true; }
            @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                if (starting[0] != null) starting[0].run();
                flag.set(false);
                for (int i = 0; i < 10 && !flag.get(); i++) {
                    written.incrementAndGet();
                    stream.token("word".getBytes(StandardCharsets.UTF_8));
                }
            }
            @Override public void stop() { flag.set(true); }
        };
        EngineBridge.generate("m", "chat", EngineBridge::stop, x -> {});
        check(written.get() == 0, "Stop during the setup: nothing is written");
        EngineRuns.Run setup = new EngineRuns.Run(), start = new EngineRuns.Run();
        queued("c", () -> { EngineBridge.cancel(setup); return "m"; }, x -> {}, null, null, setup);
        check(written.get() == 0, "the same for a caller that leaves");
        starting[0] = EngineBridge::stop;
        EngineBridge.generate("m", "chat", null, x -> {});
        check(written.get() == 1, "Stop while the engine starts: it ends at the first word, wrote " + written.get());
        starting[0] = () -> EngineBridge.cancel(start);
        written.set(0);
        queued("c", () -> "m", x -> {}, null, null, start);
        check(written.get() == 1, "the same for a caller that leaves, wrote " + written.get());
        starting[0] = EngineBridge::stop;
        written.set(0);
        queued("c", () -> "m", x -> {}, null, null);
        check(written.get() == 10, "the app's Stop is not for a Connect run");
    }

    /** A chat turn with tools is several runs: nobody else gets one in between, but not forever. */
    private static void testChatTurnOfSeveralSteps() throws Exception {
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        EngineBridge.hooks = new EngineBridge.NativeHooks() {
            @Override public boolean ready() { return true; }
            @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                order.add(new String(messages, StandardCharsets.UTF_8));
            }
            @Override public void stop() {}
        };
        AtomicBoolean turn = new AtomicBoolean(true);
        EngineBridge.RUNS.chatTurn = turn::get;
        EngineBridge.generate("m", "step1", null, x -> {});
        Thread first = new Thread(() -> queued("c1", () -> "m", x -> {}, null, null));
        first.start(); Thread.sleep(40);
        Thread second = new Thread(() -> queued("c2", () -> "m", x -> {}, null, null));
        second.start(); Thread.sleep(300);
        EngineBridge.generate("m", "step2", null, x -> {});
        Thread.sleep(300);
        EngineBridge.generate("m", "step3", null, x -> {});
        Thread.sleep(150);
        check(Arrays.asList("step1", "step2", "step3").equals(order), "nothing between the steps: " + order);
        turn.set(false);
        first.join(2000);
        second.join(2000);
        check(Arrays.asList("step1", "step2", "step3", "c1", "c2").equals(order), "then the others in line: " + order);

        // A step that waits for a tap that never comes.
        long gap = EngineBridge.RUNS.stepGapMs;
        EngineBridge.RUNS.stepGapMs = 400;
        turn.set(true);
        order.clear();
        EngineBridge.generate("m", "step1", null, x -> {});
        long t0 = System.nanoTime();
        check(queued("c1", () -> "m", x -> {}, null, null), "Connect goes on");
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        check(ms > 250 && ms < 2000, "after the gap: " + ms + " ms");
        // A screen that is busy with something else holds nobody up.
        t0 = System.nanoTime();
        check(queued("c2", () -> "m", x -> {}, null, null)
                && System.nanoTime() - t0 < 80_000_000L, "no chat run, no waiting");
        EngineBridge.RUNS.stepGapMs = gap;
        EngineBridge.RUNS.chatTurn = null;
    }

    /** Group mode and Talk in room (tryGenerate) while other apps keep asking: they get their turn, but never delay the chat. */
    private static void testShortWait() throws Exception {
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        EngineBridge.hooks = new EngineBridge.NativeHooks() {
            @Override public boolean ready() { return true; }
            @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                order.add(new String(messages, StandardCharsets.UTF_8));
                try { Thread.sleep(10); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            @Override public void stop() {}
        };
        AtomicBoolean asking = new AtomicBoolean(true);
        Thread[] apps = new Thread[3];
        for (int i = 0; i < apps.length; i++) {
            apps[i] = new Thread(() -> { while (asking.get()) queued("app", () -> "m", x -> {}, null, null); });
            apps[i].start();
        }
        Thread.sleep(50);
        int got = 0;
        for (int i = 0; i < 20; i++) if (EngineBridge.tryGenerate("m", "group", null, x -> {})) got++;
        asking.set(false);
        for (Thread t : apps) t.join(2000);
        check(got == 20, "Group mode got " + got + " of 20 turns beside three busy apps");

        CountDownLatch[] go = {new CountDownLatch(1)};
        CountDownLatch[] began = {new CountDownLatch(1)};
        EngineBridge.hooks = new EngineBridge.NativeHooks() {
            @Override public boolean ready() { return true; }
            @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                String id = new String(messages, StandardCharsets.UTF_8);
                order.add(id);
                if (!id.startsWith("long")) return;
                began[0].countDown();
                try { go[0].await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            @Override public void stop() {}
        };
        // Not for ever.
        long usual = EngineBridge.RUNS.shortWaitMs;
        EngineBridge.RUNS.shortWaitMs = 100;
        Thread app = new Thread(() -> queued("long app", () -> "m", x -> {}, null, null));
        app.start();
        began[0].await();
        check(!EngineBridge.tryGenerate("m", "group", null, x -> {}), "an app's long answer: Group mode gives up");
        EngineBridge.RUNS.shortWaitMs = usual;
        // The person's Stop ends the wait; the app's own chat ends it too and goes first.
        for (boolean stop : new boolean[]{true, false}) {
            order.clear();
            AtomicReference<Boolean> ran = new AtomicReference<>();
            Thread group = new Thread(() -> ran.set(EngineBridge.tryGenerate("m", "group", null, x -> {})));
            group.start();
            Thread.sleep(50);
            check(ran.get() == null, "Group mode waits for the app's answer");
            Thread chat = new Thread(() -> EngineBridge.generate("m", "chat", null, x -> {}));
            if (stop) EngineBridge.stop(); else {
                chat.start();
                Thread.sleep(50);
                check(!EngineBridge.tryGenerate("m", "group2", null, x -> {}), "the chat waits: Group mode does not");
                go[0].countDown();
            }
            group.join(2000);
            chat.join(2000);
            check(Boolean.FALSE.equals(ran.get()), stop ? "Stop ends the wait" : "the chat goes, Group mode gives up");
            check(stop ? order.isEmpty() : order.equals(Arrays.asList("chat")), "nothing of Group mode ran: " + order);
        }
        app.join(2000);
        // Behind the chat it never waits.
        go[0] = new CountDownLatch(1);
        began[0] = new CountDownLatch(1);
        Thread chat = new Thread(() -> EngineBridge.generate("m", "long chat", null, x -> {}));
        chat.start();
        began[0].await();
        long t0 = System.nanoTime();
        check(!EngineBridge.tryGenerate("m", "group", null, x -> {}) && System.nanoTime() - t0 < 1_000_000_000L, "false at once behind the chat");
        go[0].countDown();
        chat.join(2000);
    }

    /** The driver test: its switches are gone when a waiting Connect caller gets the engine, also after an error. */
    private static void testSwitchesPutBackBeforeTheNextRun() throws Exception {
        for (boolean fails : new boolean[]{false, true}) {
            AtomicBoolean set = new AtomicBoolean(), seen = new AtomicBoolean(), tested = new AtomicBoolean();
            CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
            EngineBridge.hooks = new EngineBridge.NativeHooks() {
                @Override public boolean ready() { return true; }
                @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                    if (!"test".equals(new String(messages, StandardCharsets.UTF_8))) {
                        seen.set(set.get());
                        return;
                    }
                    tested.set(set.get());
                    started.countDown();
                    try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                    if (fails) throw new IllegalStateException("no");
                }
                @Override public void stop() {}
            };
            Thread test = new Thread(() -> {
                try {
                    EngineBridge.generate(new EngineRuns.Run(), "m", "test", () -> set.set(true), x -> {}, () -> set.set(false));
                } catch (IllegalStateException expected) {}
            });
            test.start();
            check(started.await(2, TimeUnit.SECONDS), "test started");
            Thread c = new Thread(() -> queued("c", () -> "m", x -> {}, null, null));
            c.start(); Thread.sleep(40);
            release.countDown();
            test.join(2000);
            c.join(2000);
            check(tested.get() && !seen.get(), "the test's switches are its own");
        }
    }

    private static void testDisconnectedWaiterEvicted() throws Exception {
        CountDownLatch holderStarted = new CountDownLatch(1);
        CountDownLatch releaseHolder = new CountDownLatch(1);
        AtomicBoolean deadRan = new AtomicBoolean();
        AtomicBoolean deadResult = new AtomicBoolean(true);

        EngineBridge.hooks = new EngineBridge.NativeHooks() {
            @Override public boolean ready() { return true; }
            @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                String tag = new String(messages, StandardCharsets.UTF_8);
                if ("holder".equals(tag)) {
                    holderStarted.countDown();
                    try { releaseHolder.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                } else if ("dead".equals(tag)) {
                    deadRan.set(true);
                }
            }
            @Override public void stop() {}
        };

        Thread holder = new Thread(() -> queued("holder", () -> "m", x -> {}, null, null));
        holder.start();
        check(holderStarted.await(2, TimeUnit.SECONDS), "holder started");

        Thread dead = new Thread(() -> deadResult.set(
                queued("dead", () -> "m", x -> {}, null, () -> false)));
        dead.start();
        dead.join(1500);
        check(!dead.isAlive(), "disconnected waiter should leave queue promptly");
        check(!deadResult.get(), "disconnected waiter should return false");

        releaseHolder.countDown();
        holder.join(2000);
        check(!deadRan.get(), "disconnected waiter must never execute");
    }

    private static void testQueueFullRejected() throws Exception {
        CountDownLatch holderStarted = new CountDownLatch(1);
        CountDownLatch releaseHolder = new CountDownLatch(1);

        EngineBridge.hooks = new EngineBridge.NativeHooks() {
            @Override public boolean ready() { return true; }
            @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                if ("holder".equals(new String(messages, StandardCharsets.UTF_8))) {
                    holderStarted.countDown();
                    try { releaseHolder.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                }
            }
            @Override public void stop() {}
        };

        Thread holder = new Thread(() -> queued("holder", () -> "m", x -> {}, null, null));
        holder.start();
        check(holderStarted.await(2, TimeUnit.SECONDS), "holder started");

        Thread[] waiters = new Thread[EngineRuns.MAX_QUEUE];
        for (int i = 0; i < waiters.length; i++) {
            final int idx = i;
            waiters[i] = new Thread(() -> queued("w" + idx, () -> "m", x -> {}, null, null));
            waiters[i].start();
        }
        Thread.sleep(80);
        boolean overflow = queued("overflow", () -> "m", x -> {}, null, null);
        check(!overflow, "queue overflow must return false immediately");

        releaseHolder.countDown();
        holder.join(2000);
        for (Thread w : waiters) w.join(5000);
    }
}
