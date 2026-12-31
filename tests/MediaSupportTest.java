package com.thinkoff.tensorfold;

import java.util.Arrays;
import java.util.Collections;

/** Which phones are warned before a download of a picture or sound model, and what the model list says of this phone. */
public final class MediaSupportTest {
    private static final long GIB = 1L << 30;
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static String problem(ModelSpec spec, double gib, boolean vulkan12, int sdk) {
        return MediaSupport.problem(spec, (long) (gib * GIB), vulkan12, sdk);
    }

    public static void main(String[] args) {
        ModelSpec klein = ImageModels.KLEIN.spec, small = ImageModels.SD15.spec, sounds = AudioModels.SA3_SMALL_SFX.spec, music = AudioModels.SA3_SMALL.spec;
        ModelSpec[] all = {klein, small, sounds, music};

        // The two phones that downloaded for nothing: 2 GB of memory, Vulkan 1.1, Android 9 and 13.
        for (ModelSpec m : all) for (int sdk : new int[]{28, 33}) {
            String why = problem(m, 1.9, false, sdk);
            check(why != null && why.indexOf('.') > 0 && why.endsWith(".") && why.indexOf('\u2014') < 0, m.id + " on Android API " + sdk + ": " + why);
        }
        check(problem(klein, 1.9, false, 33).equals("This phone has about 2 GB of memory, and a picture with this model takes 2.8 GB."), "klein");
        check(problem(sounds, 1.9, false, 33).equals("This phone has about 2 GB of memory, and a sound needs 1.5 GB of it free."), "sounds");
        check(problem(small, 1.9, true, 33).contains("1.8 GB"), "the small picture model");

        // Android 9 closes both engines, however large the phone is.
        for (ModelSpec m : all) {
            check(problem(m, 11, true, 28).contains("needs Android 10 or newer"), m.id + " on Android 9");
            check(problem(m, 11, true, 29) == null, m.id + " on Android 10");
            check(MediaSupport.problem(m, 0, true, 36) == null, m.id + ": a phone that does not tell its memory");
        }

        // Memory: klein from 6 GB on, the smaller ones from 3 GB on. What was not measured is not warned about.
        check(problem(klein, 3.7, true, 36) != null && problem(klein, 5.4, true, 36) == null, "klein: 4 GB is warned, 6 GB is not");
        for (ModelSpec m : new ModelSpec[]{small, sounds, music}) check(problem(m, 2.7, true, 36) == null && problem(m, 3.7, true, 36) == null, m.id + ": 3 and 4 GB are not warned");

        // Only pictures use the graphics chip.
        check(problem(klein, 7.4, false, 33).contains("Vulkan 1.2") && problem(small, 7.4, false, 33).contains("Vulkan 1.2"), "pictures without Vulkan 1.2");
        check(problem(sounds, 7.4, false, 33) == null && problem(music, 7.4, false, 33) == null, "sounds are made by the processor");

        // The limits against what they come from.
        check(MediaSupport.KLEIN_MIN_MB > MediaSupport.KLEIN_MB + 1000, "klein leaves Android something");
        check(!AudioModels.fits(10, 1459, false) && AudioModels.fits(10, 1460, false), "the 1.5 GB of the warning are the app's own rule");

        // Nothing else is asked about here: chat models have their own warning, the voice is not offered where it does not fit.
        check(problem(ModelSpec.QWEN4, 1.9, false, 28) == null && problem(VoiceModels.CARAMEL, 1.9, false, 28) == null, "other models");

        String text = MediaSupport.warning("Why.", 5_125_780_750L);
        check(text.equals("Why.\n\nThe model would most likely not work here, so the download (5.1\u00A0GB) would be wasted."), text);
        check(MediaSupport.warning("Why.", 0).contains("the download would be wasted"), "without a size");

        // The model list promises that they all run here only when that is known.
        DeviceSupport.Level good = DeviceSupport.Level.LIKELY, open = DeviceSupport.Level.UNTESTED, old = DeviceSupport.Level.TOO_OLD;
        check(DeviceSupport.listLead(Arrays.asList(good, good)).startsWith("They all run on this phone"), "all run");
        for (java.util.List<DeviceSupport.Level> levels : Arrays.asList(Arrays.asList(good, open), Arrays.asList(good, old), Arrays.asList(open, old), Arrays.asList(old, old), Collections.singletonList(open)))
            check(!DeviceSupport.listLead(levels).contains("run on this phone") && DeviceSupport.listLead(levels).contains("no internet after the download"), levels.toString());
        check(DeviceSupport.listLead(Arrays.asList(old, old)).endsWith("too old for them."), "all too old");
        check(DeviceSupport.listLead(Arrays.asList(good, old)).endsWith("too old for some of them."), "some too old");
        check(DeviceSupport.judge("Adreno (TM) 610", 2 * GIB, false).level == old && DeviceSupport.judgeSmall("Adreno (TM) 610", 2 * GIB, false).level == old, "2 GB and Vulkan 1.1");
        check(DeviceSupport.judge("Adreno (TM) 840", 11 * GIB, true).level == good && DeviceSupport.judgeSmall("Adreno (TM) 840", 11 * GIB, true).level == good, "a phone they ran on");

        // The second Qwen4 comes with the GitHub build's own list, so nobody "added" it there.
        ModelSpec second = ModelSpec.QWEN4_ADDED;
        check(!(second.goodFor + second.summary).matches("(?s).*\\b([Yy]ou|[Yy]our|added)\\b.*") && !second.goodFor.isEmpty(), second.goodFor + " / " + second.summary);
        System.out.println("MediaSupportTest: " + checks + " checks passed");
    }
}
