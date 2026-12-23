package com.thinkoff.tensorfold;

import java.util.List;

/**
 * The way through Instagram to its story pen, read from what is on screen (the labels Instagram gave its controls on
 * the Fold8, 19 Dec 2026): the post screen's STORY tab, the camera's Create button, Create's shutter, "Show more
 * tools", and "Draw". Pure, so it is tested without a phone.
 */
final class StoryPath {
    static final String PEN_ON = "(pen on)";

    private StoryPath() {
    }

    /** The label to tap next, {@link #PEN_ON} when the pen is on, or null when the screen is not one of these. */
    static String next(List<String> labels, boolean drawTapped) {
        boolean showMore = has(labels, "Show more tools"), draw = has(labels, "Draw"), done = has(labels, "Done");
        if (drawTapped && done && !showMore && !draw) return PEN_ON;
        if (draw) return "Draw";
        if (showMore) return "Show more tools";
        if (has(labels, "Tap to type") && has(labels, "Shutter")) return "Shutter";
        if (has(labels, "Create Mode button")) return "Create Mode button";
        if (has(labels, "STORY") && has(labels, "POST")) return "STORY";
        return null;
    }

    private static boolean has(List<String> labels, String label) {
        for (String l : labels) if (label.equalsIgnoreCase(l)) return true;
        return false;
    }
}
