package com.thinkoff.tensorfold;

import java.util.Arrays;
import java.util.Collections;

/** Run by scripts/test-voice-text.sh. */
public final class ModelStorageTest {
    static void eq(String want, String got) {
        if (want == null ? got != null : !want.equals(got)) throw new AssertionError("want: " + want + "\ngot:  " + got);
    }

    static ModelStorage.Item item(String name, long gb) { return new ModelStorage.Item(name, gb * 1_000_000_000L); }

    public static void main(String[] args) {
        eq(null, ModelStorage.question(Collections.emptyList()));
        eq("You also have Qwen4 (47.0 GB). Keep it, or delete what you no longer use?",
                ModelStorage.question(Collections.singletonList(item("Qwen4", 47))));
        eq("You also have Qwen4 (47.0 GB), Inkling (11.0 GB) and LFM3 (3.0 GB). Keep them, or delete what you no longer use?",
                ModelStorage.question(Arrays.asList(item("LFM3", 3), item("Qwen4", 47), item("Inkling", 11))));
        eq("No model is here yet.", ModelStorage.summary(Collections.emptyList(), -1));
        eq("One model takes 3.0 GB. 80.0 GB is free.", ModelStorage.summary(Collections.singletonList(item("a", 3)), 80_000_000_000L));
        eq("2 models take 50.0 GB. 80.0 GB is free.", ModelStorage.summary(Arrays.asList(item("a", 3), item("b", 47)), 80_000_000_000L));

        // A model that was used stays open in the engine: its space is not free before the app is closed.
        long gb = 1_000_000_000L;
        eq("LFM3 deleted", ModelStorage.deleted("LFM3", false));
        eq("Qwen4 deleted. Its space comes back when another model has answered or the app has closed.",
                ModelStorage.deleted("Qwen4", true));
        eq("A deleted model still takes 47.0 GB. Tap Close LocalFrontier to get it back, then open the app again.",
                ModelStorage.held(47 * gb));
        eq("The deleted model still takes its space. Tap Close LocalFrontier below, then open the app and download again.",
                ModelStorage.closeFirst(48 * gb, 20 * gb, 47 * gb));
        eq(null, ModelStorage.closeFirst(48 * gb, 20 * gb, 0));          // nothing was deleted
        eq(null, ModelStorage.closeFirst(48 * gb, 20 * gb, 5 * gb));     // closing would not be enough
        eq(null, ModelStorage.closeFirst(11 * gb, 20 * gb, 47 * gb));    // there is room
        System.out.println("ModelStorageTest OK");
    }
}
