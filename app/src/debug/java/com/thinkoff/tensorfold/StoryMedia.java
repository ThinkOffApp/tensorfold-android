package com.thinkoff.tensorfold;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.os.SystemClock;

import java.io.IOException;
import java.util.List;

/**
 * One job in a process of its own, for the maker's worker thread: bind, ask, wait for the end, unbind, and wait until the
 * process is gone with all its memory. Unbinding also ends a job early, since these services then end their process; a kill
 * leaves no file under its final name. Says nothing about success: the finished file does.
 */
final class StoryMedia {
    static final String IMAGE = ":imagegen", AUDIO = ":audiogen", VOICE = ":voicegen";
    private static final long BIND_MS = 15_000, KILL_MS = 3_000, GONE_MS = 10_000;

    private final Context app;
    private boolean stopped;

    StoryMedia(Context app) { this.app = app; }

    /** All these services answer with ImageService's STEP and FINISHED. All callbacks come on the main thread. */
    private final class Job implements ServiceConnection {
        private final int what;
        private final Bundle data;
        private final long limitMs, quietMs;
        private final StoryMaker.Listener steps;
        private long until = SystemClock.elapsedRealtime() + BIND_MS, last;
        private boolean sent, ended;

        Job(int what, Bundle data, long limitMs, long quietMs, StoryMaker.Listener steps) {
            this.what = what;
            this.data = data;
            this.limitMs = limitMs;
            this.quietMs = quietMs;
            this.steps = steps;
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            synchronized (StoryMedia.this) {
                if (sent || ended || stopped) return;   // Android starts a service again whose process has died
                sent = true;
                last = SystemClock.elapsedRealtime() + limitMs;
                alive();
                StoryMedia.this.notifyAll();
            }
            Message request = Message.obtain(null, what);
            request.setData(data);
            request.replyTo = new Messenger(new Handler(Looper.getMainLooper(), this::receive));
            try {
                new Messenger(binder).send(request);
            } catch (RemoteException e) {
                end();
            }
        }

        private boolean receive(Message message) {
            if (message.what == ImageService.FINISHED) end();
            else if (message.what == ImageService.STEP && !over()) {
                synchronized (StoryMedia.this) { alive(); }
                if (steps != null) steps.progress(null, message.arg1, message.arg2);
            }
            return true;
        }

        /** From now on it may be quiet for {@code quietMs}. Held by the lock. */
        private void alive() { until = Math.min(last, SystemClock.elapsedRealtime() + quietMs); }

        private boolean over() {
            synchronized (StoryMedia.this) { return ended; }
        }

        private void end() {
            synchronized (StoryMedia.this) {
                ended = true;
                StoryMedia.this.notifyAll();
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) { end(); }
        @Override public void onBindingDied(ComponentName name) { end(); }
        @Override public void onNullBinding(ComponentName name) { end(); }

        /** Until the job has ended, Stop, or the time is up. */
        private void await() throws InterruptedException {
            synchronized (StoryMedia.this) {
                while (!ended && !stopped) {
                    long left = until - SystemClock.elapsedRealtime();
                    if (left <= 0) break;
                    StoryMedia.this.wait(left);
                }
                ended = true;
            }
        }
    }

    void run(Class<?> service, String process, int what, Bundle data, long limitMs, StoryMaker.Listener steps) throws IOException {
        run(service, process, what, data, limitMs, limitMs, steps);
    }

    /** {@code quietMs}: a job that tells no step for so long hangs, and ends before its limit. */
    void run(Class<?> service, String process, int what, Bundle data, long limitMs, long quietMs, StoryMaker.Listener steps) throws IOException {
        synchronized (this) {
            if (stopped) return;
        }
        Job job = new Job(what, data, limitMs, quietMs, steps);
        try {
            if (app.bindService(new Intent(app, service), job, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT)) job.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            job.end();
            try {
                app.unbindService(job);   // also when bindService said no
            } catch (IllegalArgumentException ignored) {
                // It was never bound.
            }
        }
        gone(process);
    }

    /** From any thread. No job starts after it either. */
    synchronized void stop() {
        stopped = true;
        notifyAll();
    }

    /** All three. */
    void gone() throws IOException {
        gone(IMAGE);
        gone(AUDIO);
        gone(VOICE);
    }

    /**
     * Returns when that process is gone, or throws: the next model must not come into the memory beside it. A process that
     * does not end by itself is ended from here. It may also be one that a killed app has left.
     */
    void gone(String process) throws IOException {
        long start = SystemClock.elapsedRealtime();
        for (int pid; (pid = pid(process)) != 0;) {
            long waited = SystemClock.elapsedRealtime() - start;
            if (waited > GONE_MS) throw new IOException("The last step didn’t close. Restart the app, then continue.");
            if (waited > KILL_MS) android.os.Process.killProcess(pid);
            SystemClock.sleep(100);
        }
    }

    /** Android shows an app its own processes only. 0: there is none of that name. */
    private int pid(String process) {
        List<ActivityManager.RunningAppProcessInfo> all = app.getSystemService(ActivityManager.class).getRunningAppProcesses();
        if (all == null) return 0;
        for (ActivityManager.RunningAppProcessInfo p : all) if (p.processName.equals(app.getPackageName() + process)) return p.pid;
        return 0;
    }
}
