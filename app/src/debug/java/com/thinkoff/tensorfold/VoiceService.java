package com.thinkoff.tensorfold;

import android.app.Application;
import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.util.Locale;

/**
 * One bound client, one recording. Only this process ever loads the voice library, and it takes its text and its path from
 * the book itself, so the client names neither.
 */
public final class VoiceService extends Service {
    static final int RECORD = 1;
    private static final String LOG = "StoryVoice";
    private boolean started;

    private boolean child() { return (getPackageName() + StoryMedia.VOICE).equals(Application.getProcessName()); }

    @Override public IBinder onBind(Intent intent) {
        if (!child()) return null;
        return new Messenger(new Handler(Looper.getMainLooper(), message -> {
            if (message.what == RECORD && !started && message.replyTo != null) {
                started = true;
                Bundle data = message.getData();
                Messenger recipient = message.replyTo;
                new Thread(() -> record(data, recipient), "voice-record").start();
            }
            return true;
        })).getBinder();
    }

    private void record(Bundle data, Messenger recipient) {
        boolean ok = false;
        long start = SystemClock.elapsedRealtime();
        int n = data.getInt("page", -1);
        String error;
        try {
            String book = data.getString("book");
            StoryVoice.Reading reading = book == null ? new StoryDraft(getFilesDir()).reading() : StoryVoice.saved(getFilesDir(), book);
            File out = reading == null || n < 0 || n > reading.pages() ? null : reading.file(n);
            if (out == null || !VoiceModels.ready(this)) error = "nothing to record, or no voice on this phone";
            else {
                String dir = VoiceModels.CARAMEL.path(this);
                int threads = VoiceModels.threads(Runtime.getRuntime().availableProcessors());
                error = CaramelNative.check(dir);
                if (error == null) {
                    error = VoiceJob.record((text, seed, wav, progress) -> CaramelNative.speak(dir, text, VoiceModels.VOICE,
                            VoiceModels.TONE, seed, VoiceModels.STEPS, threads, wav.getAbsolutePath(), progress::step),
                            reading.text(n), data.getLong("seed"), out,
                            (done, of) -> send(recipient, ImageService.STEP, done, of));
                }
                if (error == null) {
                    Log.i(LOG, String.format(Locale.US, "text %d: %.1f s of voice in %.1f s, %d threads", n,
                            (out.length() - 44) / 96_000.0, (SystemClock.elapsedRealtime() - start) / 1000.0, threads));
                }
            }
            ok = error == null;
        } catch (Exception | LinkageError | OutOfMemoryError e) {
            error = e.getClass().getSimpleName();
        } finally {
            send(recipient, ImageService.FINISHED, ok ? 1 : 0, 0);
        }
        // Nothing of the story: the checks and the engine speak of lengths, levels and files only.
        if (error != null) Log.w(LOG, "text " + n + ": " + error);
    }

    /** False when the client is gone: the engine then stops, and Android ends this process with the binding. */
    private static boolean send(Messenger to, int what, int a, int b) {
        try {
            to.send(Message.obtain(null, what, a, b));
            return true;
        } catch (RemoteException e) {
            return false;
        }
    }

    @Override public boolean onUnbind(Intent intent) {
        // As in ImageService: the memory comes back only with the end of the process.
        if (child()) android.os.Process.killProcess(android.os.Process.myPid());
        return false;
    }
}
