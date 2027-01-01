package com.thinkoff.tensorfold;

import android.app.Application;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import java.io.File;

/** One bound client, one sound: for the book in the making or for a chat. Only this process ever opens the sound library. */
public final class AudioService extends Service {
    static final int RENDER = ImageService.DRAW;
    private static final int SECONDS = 10;
    private final AudioJob job = new AudioJob(new Engine());
    private boolean started;

    /**
     * On the processor always: the graphics chip of the test phone reports success and leaves one constant level at full
     * strength. The raw clip is looked at here, before AudioLoop turns it down.
     */
    private static final class Engine implements AudioJob.Engine {
        @Override public long open(String dir, String variant, String backend) { return AudioNative.open(dir, variant, backend); }

        @Override public int generate(long handle, String prompt, float seconds, long seed, String out, AudioJob.Progress progress) {
            int code = AudioNative.generate(handle, prompt, seconds, seed, out, progress::step);
            return code == AudioNative.OK && !StorySound.good(new File(out)) ? AudioNative.ERR_WRITE_WAV : code;
        }

        @Override public void cancel(long handle) { AudioNative.cancel(handle); }

        @Override public void close(long handle) { AudioNative.close(handle); }
    }

    /** The sound model on this phone, or null when none is complete or this build has no sound engine. */
    static AudioModels.Model model(Context c) {
        if (!new File(c.getApplicationInfo().nativeLibraryDir, "liblfaudio.so").isFile()) return null;
        return SoundModelPicker.installed(c, AudioPrompt.KIND_SFX);
    }

    private boolean child() {
        return (getPackageName() + ":audiogen").equals(Application.getProcessName());
    }

    @Override public IBinder onBind(Intent intent) {
        if (!child()) return null;
        return new Messenger(new Handler(Looper.getMainLooper(), message -> {
            if (message.what == ImageService.STOP) {
                // The main looper stays free for the unbind that ends this process, as in ImageService.
                new Thread(job::stop, "sound-stop").start();
            } else if (message.what == RENDER && !started && message.replyTo != null) {
                started = true;
                Bundle data = message.getData();
                Messenger recipient = message.replyTo;
                new Thread(() -> render(data, recipient), "sound-render").start();
            }
            return true;
        })).getBinder();
    }

    private void render(Bundle data, Messenger recipient) {
        boolean ok = false;
        try {
            if (data.containsKey("line")) {
                ok = chat(data, recipient);
                return;
            }
            int page = data.getInt("page");
            StoryDraft draft = new StoryDraft(getFilesDir());
            boolean bedtime = StoryRules.bedtime(draft.wish());
            AudioRequest cue = AudioRequest.forStoryCue(data.getString("cue"), AudioPrompt.KIND_SFX, SECONDS, bedtime);
            AudioModels.Model model = model(this);
            if (page < 1 || page > StoryPlan.PAGES || cue == null || cue.refusal != null || model == null
                    || bedtime && !StoryRules.calm(cue.description)) return;
            ok = job.render(model.spec.dir(this).getAbsolutePath(), model.variantFor(cue.kind), "cpu",
                    cue.description, cue.seconds, data.getLong("seed"), AudioJob.LoopMode.BEDTIME, draft.sound(page),
                    (done, total) -> send(recipient, ImageService.STEP, done, total));
        } catch (RuntimeException | LinkageError | OutOfMemoryError ignored) {
            // No cues, paths or model exceptions in the log.
        } finally {
            send(recipient, ImageService.FINISHED, ok ? 1 : 0, 0);
        }
    }

    /** For a chat, as it was asked for: checked again here, not turned down and not made to repeat. */
    private boolean chat(Bundle data, Messenger recipient) {
        AudioRequest request = AudioRequest.parse(data.getString("line"));
        File out = AudioFiles.file(getFilesDir(), data.getString("chat"), data.getString("file"));
        if (request == null || request.refusal != null || out == null) return false;
        AudioModels.Model model = BuildConfig.IMAGE_JNI ? SoundModelPicker.installed(this, request.kind) : AudioModels.SA3_SMALL;
        if (model == null) return false;
        String description = request.description;
        if (BuildConfig.IMAGE_JNI && request.needsTranslation()) {
            description = data.getString("translation");
            if (AudioRequest.checkTranslation(description, false) != null) return false;
        }
        return job.render(model.spec.dir(this).getAbsolutePath(), model.variantFor(request.kind), "cpu", description,
                model.seconds(request.kind, request.seconds), data.getLong("seed"), AudioJob.LoopMode.NONE, out,
                (done, total) -> send(recipient, ImageService.STEP, done, total));
    }

    private static void send(Messenger to, int what, int a, int b) {
        try {
            to.send(Message.obtain(null, what, a, b));
        } catch (RemoteException ignored) {
            // The client is gone. Android drops its binding.
        }
    }

    @Override public boolean onUnbind(Intent intent) {
        // As in ImageService: the memory comes back only with the end of the process.
        if (child()) android.os.Process.killProcess(android.os.Process.myPid());
        return false;
    }
}
