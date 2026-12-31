package com.thinkoff.tensorfold;

import android.app.Application;
import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import java.io.File;

/** One bound client, one draw. Only the image process ever opens the image library. */
public final class ImageService extends Service {
    static final int DRAW = 1, STOP = 2, STEP = 3, FINISHED = 4;
    private final ImageJob job = new ImageJob();
    private boolean started;

    private boolean child() {
        return (getPackageName() + ":imagegen").equals(Application.getProcessName());
    }

    @Override public IBinder onBind(Intent intent) {
        if (!child() || !BuildConfig.DEBUG) return null;
        return new Messenger(new Handler(Looper.getMainLooper(), message -> {
            if (message.what == STOP) {
                // Leave the main looper free to handle unbind even if a driver hangs.
                new Thread(job::stop, "image-stop").start();
            } else if (message.what == DRAW && !started && message.replyTo != null) {
                started = true;
                Bundle data = message.getData();
                Messenger recipient = message.replyTo;
                new Thread(() -> draw(data, recipient), "image-draw").start();
            }
            return true;
        })).getBinder();
    }

    private void draw(Bundle data, Messenger recipient) {
        boolean ok = false;
        try {
            if (data.containsKey("page")) {
                ok = page(data, recipient);
                return;
            }
            ImageRequest request = ImageRequest.parse(data.getString("line"));
            ImageModels.Model model = ImageModels.byId(data.getString("kind"));
            File out = ImageFiles.file(getFilesDir(), data.getString("chat"), data.getString("file"));
            if (request == null || request.refusal != null || model == null || out == null) return;
            String description = request.description;
            if (request.translate(model.id)) {
                description = data.getString("translation");
                if (ImageRequest.checkTranslation(description) != null) return;
            }
            File folder = out.getParentFile();
            if (!folder.isDirectory() && !folder.mkdirs()) return;
            File dir = model.spec.dir(this);
            if (BuildConfig.IMAGE_JNI && !ImageModels.ready(dir, ModelDownloader.bundledManifest(this, model.spec))) return;
            ok = job.draw(dir == null ? "" : dir.getAbsolutePath(), model.id, description,
                    model.size, model.settings.get(0).steps, data.getLong("seed"), out,
                    (done, total) -> send(recipient, STEP, done, total), f -> valid(f, model.size));
        } catch (Exception | LinkageError | OutOfMemoryError ignored) {
            // No prompts, paths or model exceptions in the log.
        } finally {
            send(recipient, FINISHED, ok ? 1 : 0, 0);
        }
    }

    /**
     * A page of a picture book. Its prompt is no chat line, so it is checked here by itself. The client names no path,
     * and all pages need picture 0, whose characters they repeat.
     */
    private boolean page(Bundle data, Messenger recipient) throws Exception {
        int page = data.getInt("page");
        String scene = data.getString("scene");
        File out = ImageFiles.story(getFilesDir(), page);
        if (out == null || scene == null || scene.trim().isEmpty() || scene.length() > ImageFiles.STORY_PROMPT
                || !ImageSafety.check(scene).allowed()) return false;
        ImageModels.Model model = ImageModels.KLEIN;
        File dir = model.spec.dir(this);
        if (BuildConfig.IMAGE_JNI && !ImageModels.ready(dir, ModelDownloader.bundledManifest(this, model.spec))) return false;
        return job.draw(dir == null ? "" : dir.getAbsolutePath(), model.id, scene, model.size, model.defaults().steps,
                data.getLong("seed"), out, page == 0 ? null : ImageFiles.story(getFilesDir(), 0),
                (done, total) -> send(recipient, STEP, done, total), f -> valid(f, model.size));
    }

    private static boolean valid(File file, int size) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), opts);
        if (opts.outWidth != size || opts.outHeight != size || !"image/png".equals(opts.outMimeType)) return false;
        Bitmap decoded = BitmapFactory.decodeFile(file.getPath());
        if (decoded == null) return false;
        decoded.recycle();
        return true;
    }

    private static void send(Messenger to, int what, int a, int b) {
        try {
            to.send(Message.obtain(null, what, a, b));
        } catch (RemoteException ignored) {
            // The client is gone. Android drops its binding.
        }
    }

    @Override public boolean onUnbind(Intent intent) {
        // Android caches empty service processes. Reclaim even driver allocations and a stuck open().
        if (child()) android.os.Process.killProcess(android.os.Process.myPid());
        return false;
    }
}
