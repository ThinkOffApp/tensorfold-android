package com.thinkoff.tensorfold;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import java.io.File;

/** A sound or a piece of music for the chat. AudioService makes it, which only debug builds have. */
final class SoundTurn extends MediaTurn {
    private final AudioRequest request;
    private final boolean music;
    private AudioModels.Model model;
    private boolean sampled;

    SoundTurn(Context context, String chat, AudioRequest request, Listener listener) {
        super(context, AudioFiles.file(context.getFilesDir(), chat, AudioFiles.name()), listener);
        this.request = request;
        music = AudioPrompt.KIND_MUSIC.equals(request.kind);
    }

    /** This build can make sounds. The test build (IMAGE_JNI off) makes a tone and needs no library. */
    static boolean available(Context c) {
        return BuildConfig.DEBUG && (!BuildConfig.IMAGE_JNI
                || new File(c.getApplicationInfo().nativeLibraryDir, "liblfaudio.so").isFile());
    }

    @Override String model() throws Exception {
        model = BuildConfig.IMAGE_JNI ? SoundModelPicker.installed(app, request.kind) : AudioModels.SA3_SMALL;
        missing = model == null;
        return missing ? SoundModelPicker.need(app, request.kind) : null;
    }

    @Override String toTranslate() { return BuildConfig.IMAGE_JNI && request.needsTranslation() ? request.description : null; }
    @Override String checkTranslation(String text) { return AudioRequest.checkTranslation(text, false); }

    @Override String room() {
        if (!BuildConfig.IMAGE_JNI) return null;
        ActivityManager.MemoryInfo free = new ActivityManager.MemoryInfo();
        app.getSystemService(ActivityManager.class).getMemoryInfo(free);
        if (AudioModels.fits(model.seconds(request.kind, request.seconds), free.availMem >> 20, free.lowMemory)) return null;
        return "Not enough free memory for this. Close other apps, or ask for a shorter one.";
    }

    @Override Intent service() { return new Intent().setClassName(app, "com.thinkoff.tensorfold.AudioService"); }

    @Override Bundle request() {
        Bundle data = new Bundle();
        data.putString("line", request.line);
        return data;
    }

    /** Longer clips take longer: two minutes took four times as long as ten seconds when measured on a computer. */
    @Override long limitMs() { return 5 * 60_000 + model.seconds(request.kind, request.seconds) * 2_000L; }

    @Override String kind() { return request.kind; }
    @Override String loading() { return BuildConfig.IMAGE_JNI ? "Loading " + model.spec.label + "…" : "Preparing a test sound…"; }

    /** Only the steps in the middle are counted: reading the words and writing the file are one step each. */
    @Override void step(int done, int total) {
        String what = music ? "Making the music" : "Making the sound";
        if (total > 1) {
            sampled = true;
            progress(what + " · " + done + " of " + total, done, total);
        } else {
            progress(sampled ? "Almost ready…" : what + "…", 0, 0);
        }
    }

    @Override String failed() { return music ? "The music couldn’t be made. Try again." : "The sound couldn’t be made. Try again."; }
    @Override String tooLong() { return "This took too long. Try again, or ask for a shorter one."; }
    @Override String stopped() { return "Stopped."; }
    @Override void clearPartial(File output) { AudioFiles.clearPartial(output); }
}
