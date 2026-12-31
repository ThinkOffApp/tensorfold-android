package com.thinkoff.tensorfold;

import android.content.Context;

import java.io.File;

/**
 * Caramel 2, the voice that is recorded for a picture book while the book is made. Its files come with the same
 * downloader as the others, and it is in none of the lists of chat, picture and sound models. English only.
 */
final class VoiceModels {
    static final String VOICE = "female", TONE = "thinking";
    /** The iPhone talks with 7 steps, faster than it plays. A recording has the time for 32. */
    static final int STEPS = 32;
    static final String LICENSE = "Apache License 2.0", LICENSE_URL = "https://www.apache.org/licenses/LICENSE-2.0";

    static final ModelSpec CARAMEL = ModelSpec.audio("caramel-2", "Caramel 2 voice", "English voice · 8 bits", "caramel-2",
            "caramel-2.manifest.json", "Records your picture books in a natural voice while they are made. English only: books in "
                    + "other languages are read by the phone’s own voice.");

    /**
     * As much as the chat model of the books needs: about 7.2 GiB is what an 8 GB phone reports. The voice has the memory to
     * itself, and what it takes on an Android phone was not measured when this was written.
     */
    static final long MIN_RAM_BYTES = DeviceSupport.MIN_RAM_BYTES;
    /** Android 9 gets nothing of this. */
    static final int MIN_SDK = 29;

    private VoiceModels() {}

    /** Whether to offer it at all, from what the phone reports. */
    static boolean fits(long ramBytes, int sdk) { return sdk >= MIN_SDK && ramBytes >= MIN_RAM_BYTES; }

    /** This build has the engine. Looks for the files only: loading it is for the voice's own process. */
    static boolean built(Context c) { return built(new File(c.getApplicationInfo().nativeLibraryDir)); }

    /** The first one opens the one of the others that suits the processor. */
    static boolean built(File libraries) {
        for (String name : new String[]{"jni", "base", "dot", "i8mm"}) if (!new File(libraries, "libcaramel_" + name + ".so").isFile()) return false;
        return true;
    }

    static boolean offered(Context c) { return built(c) && fits(DeviceSupport.totalRam(c), android.os.Build.VERSION.SDK_INT); }

    /** Every file is here at its size. The engine looks inside them, in its own process, before it speaks. */
    static boolean ready(Context c) { return !ModelDownloader.isRunning(CARAMEL) && complete(c); }

    /** The same just after the last file came, while its download is still ending. */
    static boolean complete(Context c) {
        try {
            return AudioModels.ready(CARAMEL.dir(c), ModelDownloader.bundledManifest(c, CARAMEL));
        } catch (Exception e) {
            return false;
        }
    }

    /** One is left for the phone itself, so the screen stays smooth. */
    static int threads(int cores) { return Math.max(1, Math.min(6, cores - 1)); }
}
