package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import java.io.File;

/** A picture for the chat. */
final class ImageTurn extends MediaTurn {
    private final ImageRequest request;
    private ImageModels.Model model;

    ImageTurn(Context context, String chat, ImageRequest request, Listener listener) {
        super(context, ImageFiles.file(context.getFilesDir(), chat, ImageFiles.name()), listener);
        this.request = request;
    }

    @Override String model() throws Exception {
        model = BuildConfig.IMAGE_JNI ? ImageModelPicker.selected(app) : ImageModels.KLEIN;
        missing = model == null;
        return missing ? "Download a picture model in Settings → Model → Pictures first." : null;
    }

    @Override String toTranslate() { return request.translate(model.id) ? request.description : null; }
    @Override String checkTranslation(String text) { return ImageRequest.checkTranslation(text); }
    @Override Intent service() { return new Intent(app, ImageService.class); }

    @Override Bundle request() {
        Bundle data = new Bundle();
        data.putString("line", request.line);
        data.putString("kind", model.id);
        return data;
    }

    @Override long limitMs() { return 5 * 60_000; }
    @Override String kind() { return BuildConfig.IMAGE_JNI && model != null ? model.id : "preview"; }
    @Override String loading() { return BuildConfig.IMAGE_JNI ? "Loading " + model.spec.label + "…" : "Preparing a test picture…"; }
    @Override void step(int done, int total) { progress("Drawing · " + done + " of " + total, done, total); }
    @Override String failed() { return "The picture couldn’t be made. Try again or choose a smaller model."; }
    @Override String tooLong() { return "Drawing took too long. Try again."; }
    @Override String stopped() { return "Drawing stopped."; }
    @Override void clearPartial(File output) { ImageFiles.clearPartial(output); }
}
