package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/**
 * Whether a model for pictures or sounds has a chance on this phone, judged before its download, as DeviceSupport does for
 * the chat models. It only warns, and only where a measurement or the code gives a reason: Download anyway always works.
 *
 * On a phone with Android 9 or 13, 2 GB of memory and Vulkan 1.1 these downloads (up to 5.1 GB) started without a word.
 * The story voice needs nothing here: VoiceModels.offered() leaves it out on phones that are too small for it.
 */
final class MediaSupport {
    private MediaSupport() {}

    /**
     * Both engines (libstable-diffusion.so, liblfaudio.so) are built for Android 10. Android 9 loads them, but it has no
     * thread-local variables of the kind they use, so the first call closes their process (seen on an Android 9 emulator).
     */
    static final int MIN_SDK = 29;
    /** What the engine takes at its peak for one picture with FLUX.2 klein (512 x 512, RedMagic, 29 Dec 2026: 2,763 MB). */
    static final int KLEIN_MB = 2763;
    /**
     * A 4 GB phone reports at most about 3,900 MB, so klein would leave Android about 1 GB. A 6 GB phone reports about
     * 5,500 MB: tight, not hopeless and not measured, so it gets no warning.
     */
    static final int KLEIN_MIN_MB = 4500;
    /**
     * A 2 GB phone reports at most about 1,950 MB. The app refuses to make a sound with less than 1,460 MB free
     * (AudioModels.fits), and the main file of Stable Diffusion 1.5 has 1,764 MB. A 3 GB phone reports about 2,800 MB: not
     * measured, so it gets no warning.
     */
    static final int SMALL_MIN_MB = 2500;

    /** One sentence on what is missing for this model, or null when nothing speaks against the download. 0 bytes of memory: unknown. */
    static String problem(ModelSpec spec, long ramBytes, boolean vulkan12, int sdk) {
        boolean picture = ImageModels.byId(spec.id) != null;
        if (!picture && AudioModels.byId(spec.id) == null) return null;
        if (sdk < MIN_SDK) {
            return (picture ? "Making pictures" : "Making sounds and music") + " needs Android 10 or newer, and this phone has an older version.";
        }
        boolean klein = spec == ImageModels.KLEIN.spec;
        long mb = ramBytes >> 20;
        if (ramBytes > 0 && mb < (klein ? KLEIN_MIN_MB : SMALL_MIN_MB)) {
            return String.format(Locale.US, "This phone has about %.0f GB of memory, and ", Math.max(1, ramBytes / 1073741824.0))
                    + (klein ? "a picture with this model takes 2.8 GB." : picture ? "this model alone takes 1.8 GB." : "a sound needs 1.5 GB of it free.");
        }
        // Sounds are made by the processor. Without Vulkan 1.2 the picture engine has only the processor too, and a picture
        // is stopped after five minutes (ImageTurn). How long an older processor takes was not measured.
        if (picture && !vulkan12) return "This phone doesn’t report Vulkan 1.2, which the picture engine needs for the graphics chip.";
        return null;
    }

    /** What the dialog says. */
    static String warning(String problem, long bytes) {
        String size = StoryDownloads.formatSize(bytes);
        return problem + "\n\nThe model would most likely not work here, so the download" + (size.isEmpty() ? "" : " (" + size + ")") + " would be wasted.";
    }

    /** Runs {@code download}, after a question when this phone will most likely not run the model. Asked once for each model. */
    static void before(Activity screen, ModelSpec spec, Runnable download) {
        String problem = problem(spec, DeviceSupport.totalRam(screen), DeviceSupport.hasVulkan12(screen), android.os.Build.VERSION.SDK_INT);
        SharedPreferences prefs = screen.getSharedPreferences("media_support", Context.MODE_PRIVATE);
        String key = "download_anyway_" + spec.id;
        if (problem == null || prefs.getBoolean(key, false)) {
            download.run();
            return;
        }
        long bytes = 0;
        try {
            bytes = ModelDownloader.bundledManifest(screen, spec).totalBytes;
        } catch (Exception ignored) {
            // The size is left out then.
        }
        new AlertDialog.Builder(screen)
                .setTitle(DeviceSupport.TOO_OLD_TITLE)
                .setMessage(warning(problem, bytes))
                .setPositiveButton("Cancel", null)
                .setNegativeButton("Download anyway", (d, w) -> {
                    prefs.edit().putBoolean(key, true).apply();
                    download.run();
                })
                .show();
    }
}
