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
import java.util.concurrent.atomic.AtomicLong;

public final class EngineBridgeQueueTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        testFifoAndChatPriority();
        testStopFreesWaitingChatWithoutStoppingConnect();
        testStopRunPreventsLostLinkRetry();
        testDisconnectedWaiterEvicted();
        testQueueFullRejected();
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

        Thread t0 = new Thread(() -> EngineBridge.generateQueued("c0", () -> "m", x -> {}, null, null, null, null));
        t0.start();
        check(holderStarted.await(2, TimeUnit.SECONDS), "holder started");

        Thread t1 = new Thread(() -> EngineBridge.generateQueued("c1", () -> "m", x -> {}, null, null, null, null));
        t1.start(); Thread.sleep(40);
        Thread t2 = new Thread(() -> EngineBridge.generateQueued("c2", () -> "m", x -> {}, null, null, null, null));
        t2.start(); Thread.sleep(40);
        Thread chat = new Thread(() -> EngineBridge.generate("m", "chat", null, x -> {}));
        chat.start(); Thread.sleep(40);
        Thread t3 = new Thread(() -> EngineBridge.generateQueued("c3", () -> "m", x -> {}, null, null, null, null));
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

        Thread c = new Thread(() -> EngineBridge.generateQueued("connect", () -> "m", x -> {}, null, null, null, null));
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

    private static void testStopRunPreventsLostLinkRetry() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch stopSent = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        AtomicLong runId = new AtomicLong();

        EngineBridge.hooks = new EngineBridge.NativeHooks() {
            @Override public boolean ready() { return true; }
            @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
                calls.incrementAndGet();
                started.countDown();
                try { stopSent.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                throw new IllegalStateException("HmxGemmFailed");
            }
            @Override public void stop() {}
        };

        AtomicBoolean threw = new AtomicBoolean();
        Thread c = new Thread(() -> {
            try {
                EngineBridge.generateQueued("connect", () -> "m", x -> {}, null, null, null, runId);
            } catch (IllegalStateException expected) {
                threw.set(true);
            }
        });
        c.start();
        check(started.await(2, TimeUnit.SECONDS), "run started");
        check(runId.get() > 0, "runId assigned");
        EngineBridge.stopRun(runId.get());
        stopSent.countDown();
        c.join(2000);
        check(threw.get(), "stopped HmxGemmFailed should propagate");
        check(calls.get() == 1, "stopped run must not retry on LostLink, got " + calls.get());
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

        Thread holder = new Thread(() -> EngineBridge.generateQueued("holder", () -> "m", x -> {}, null, null, null, null));
        holder.start();
        check(holderStarted.await(2, TimeUnit.SECONDS), "holder started");

        Thread dead = new Thread(() -> deadResult.set(
                EngineBridge.generateQueued("dead", () -> "m", x -> {}, null, () -> false, null, null)));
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

        Thread holder = new Thread(() -> EngineBridge.generateQueued("holder", () -> "m", x -> {}, null, null, null, null));
        holder.start();
        check(holderStarted.await(2, TimeUnit.SECONDS), "holder started");

        Thread[] waiters = new Thread[EngineBridge.MAX_QUEUE];
        for (int i = 0; i < waiters.length; i++) {
            final int idx = i;
            waiters[i] = new Thread(() -> EngineBridge.generateQueued("w" + idx, () -> "m", x -> {}, null, null, null, null));
            waiters[i].start();
        }
        Thread.sleep(80);
        boolean overflow = EngineBridge.generateQueued("overflow", () -> "m", x -> {}, null, null, null, null);
        check(!overflow, "queue overflow must return false immediately");

        releaseHolder.countDown();
        holder.join(2000);
        for (Thread w : waiters) w.join(5000);
    }
}
