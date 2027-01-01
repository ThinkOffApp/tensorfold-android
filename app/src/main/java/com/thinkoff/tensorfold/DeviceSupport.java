package com.thinkoff.tensorfold;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageManager;

import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether this phone is likely to run the model, judged before the big download from what the phone reports: the GPU
 * name, Vulkan version and RAM. It only warns; the user can always download anyway.
 *
 * Why (14 Dec 2026): a Redmi Note 11 Pro 5G (Snapdragon 695, Adreno 619, 8 GB) downloaded the 47 GB model, then the
 * app closed on every question. Phones that answer correctly so far are Snapdragon 8 Gen 3 and 8 Elite class
 * (Adreno 750 to 840); an Adreno 740 (OnePlus Ace 2 Pro, issue #5) gave garbage, and no Mali, Immortalis, Xclipse or
 * PowerVR phone has passed yet (issue #4).
 */
final class DeviceSupport {
    private DeviceSupport() {}

    enum Level { LIKELY, UNTESTED, TOO_OLD }

    static final class Verdict {
        final Level level;
        /** One sentence on what was found, for the warning. Empty for LIKELY. */
        final String reason;

        Verdict(Level level, String reason) {
            this.level = level;
            this.reason = reason;
        }
    }

    /** The oldest Adreno that has answered correctly so far. */
    static final int ADRENO_TESTED = 750;
    /** Below this an Adreno is a generation older than anything that ran (the 6xx series and before). */
    static final int ADRENO_TOO_OLD = 700;
    /** The newest Adreno that has answered correctly so far. An Adreno 850 (Snapdragon 8 Elite Gen 6) gave wrong output in
     *  a tester's report (nubia NX819J, Dec 2026), so newer chips get the untested warning before a download of tens of GB. */
    static final int ADRENO_NEWEST_TESTED = 850;
    /** totalMem of an 8 GB phone reads about 7.2 to 7.6 GiB; below this it is a 6 GB phone or smaller. */
    static final long MIN_RAM_BYTES = 6_500L * 1024 * 1024;
    /** Vulkan 1.2 (VK_API_VERSION_1_2): the engine asks for it when it starts (vk_layer0.c). The check said 1.1, so a 1.1 phone passed (Mi 9T Pro, Android 10, 18 Dec 2026). */
    static final int VULKAN_1_2 = 0x00402000;

    private static final Pattern ADRENO = Pattern.compile("Adreno[^0-9]*([0-9]{3})");

    static final String TOO_OLD_TITLE = "This phone is probably too old";

    static Verdict check(Context c) { return check(c, ModelSpec.current(c)); }

    static Verdict check(Context c, ModelSpec spec) {
        return spec.isQwen4() ? judge(GpuInfo.describe(), totalRam(c), hasVulkan12(c))
                : judgeSmall(GpuInfo.describe(), totalRam(c), hasVulkan12(c));
    }

    /** The first sentence of the model list: that they run on this phone only when that is known for each of them. */
    static String listLead(List<Level> models) {
        int old = Collections.frequency(models, Level.TOO_OLD), likely = Collections.frequency(models, Level.LIKELY);
        if (likely == models.size()) return "They all run on this phone, with no internet after the download.";
        String lead = "They need no internet after the download. ";
        if (old == models.size()) return lead + "This phone is probably too old for them.";
        return lead + (old > 0 ? "This phone is probably too old for some of them." : "Not all of them were tested on a phone like this one.");
    }

    /** MiniCPM5-2B and LFM3-1.7B: run only on a Fold8 and an S26 Ultra so far (Adreno 840, 12 GB; 16 Dec 2026). */
    static Verdict judgeSmall(String gpu, long ramBytes, boolean vulkan12) {
        if (!vulkan12) return new Verdict(Level.TOO_OLD, "This phone doesn't report Vulkan 1.2, which the model's GPU code needs.");
        Matcher m = ADRENO.matcher(gpu == null ? "" : gpu);
        if (m.find() && Integer.parseInt(m.group(1)) >= 840 && ramBytes >= 10_000L * 1024 * 1024) return new Verdict(Level.LIKELY, "");
        return new Verdict(Level.UNTESTED, "This small model has only been tested on phones with an Adreno 840 GPU and "
                + "12 GB of RAM so far. It may well run here too.");
    }

    /** The rules alone, kept apart from the phone so they can be read and tested on their own. */
    static Verdict judge(String gpu, long ramBytes, boolean vulkan12) {
        String g = gpu == null ? "" : gpu;
        if (!vulkan12) return new Verdict(Level.TOO_OLD, "This phone doesn't report Vulkan 1.2, which the model's GPU code needs.");
        if (ramBytes > 0 && ramBytes < MIN_RAM_BYTES) {
            return new Verdict(Level.TOO_OLD, String.format(java.util.Locale.US,
                    "This phone has about %.0f GB of RAM; the model needs 8 GB or more.", ramBytes / 1073741824.0));
        }
        Matcher m = ADRENO.matcher(g);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            if (n < ADRENO_TOO_OLD) {
                return new Verdict(Level.TOO_OLD, "Its GPU (Adreno " + n + ") is several generations older than the "
                        + "ones the model runs on (Adreno " + ADRENO_TESTED + " and newer).");
            }
            if (n < ADRENO_TESTED) {
                return new Verdict(Level.UNTESTED, "Its GPU (Adreno " + n + ") is older than the ones the model has "
                        + "run on so far (Adreno " + ADRENO_TESTED + " and newer).");
            }
            if (n > ADRENO_NEWEST_TESTED) {
                return new Verdict(Level.UNTESTED, "Its GPU (Adreno " + n + ") is newer than the ones the model has run on "
                        + "so far (Adreno " + ADRENO_TESTED + " to " + ADRENO_NEWEST_TESTED + "), and one report from a newer "
                        + "Adreno had wrong answers.");
            }
            return new Verdict(Level.LIKELY, "");
        }
        String name = g.isEmpty() ? "this phone's GPU" : g;
        return new Verdict(Level.UNTESTED, "The model hasn't run on " + name + " yet; so far it runs on Snapdragon "
                + "phones with an Adreno " + ADRENO_TESTED + " or newer.");
    }

    static long totalRam(Context c) {
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi.totalMem;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    static boolean hasVulkan12(Context c) {
        return c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_1_2);
    }
}
