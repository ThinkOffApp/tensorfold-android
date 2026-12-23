package com.thinkoff.tensorfold;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

public final class ConnectionEpochTest {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static void await(CountDownLatch latch) {
        try { check(latch.await(2, TimeUnit.SECONDS)); }
        catch (InterruptedException e) { throw new AssertionError(e); }
    }
    public static void main(String[] args) throws Exception {
        ConnectionEpoch gate = new ConnectionEpoch();
        AtomicReference<String> token = new AtomicReference<>("old");
        long epoch = gate.current();
        CountDownLatch requested = new CountDownLatch(1), response = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<?> refresh = worker.submit(() -> {
                requested.countDown(); await(response);
                check(!gate.save(epoch, () -> token.set("late refresh")));
            });
            await(requested);
            gate.end(() -> token.set(null));
            response.countDown(); refresh.get(2, TimeUnit.SECONDS);
            check(token.get() == null);
            check(gate.save(gate.current(), () -> token.set("new connection")));
            check("new connection".equals(token.get()));
            CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
            long current = gate.current();
            Future<?> save = worker.submit(() -> check(gate.save(current, () -> {
                entered.countDown(); await(release); token.set("response");
            })));
            await(entered);
            Thread disconnect = new Thread(() -> gate.end(() -> token.set(null)));
            disconnect.start(); release.countDown(); save.get(2, TimeUnit.SECONDS);
            disconnect.join(2000); check(!disconnect.isAlive()); check(token.get() == null);
            System.out.println("ConnectionEpochTest: deferred refresh, reconnect and atomic clear passed");
        } finally { worker.shutdownNow(); }
    }
}
