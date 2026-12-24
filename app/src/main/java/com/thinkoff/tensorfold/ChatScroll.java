package com.thinkoff.tensorfold;

import java.util.Locale;

/**
 * "scroll up" said or typed in the chat itself: the chat scrolls, with no model turn and no new line in it. It used to
 * become a question to the model, since phone control leaves the chat's own screen alone (22 Dec 2026). The same
 * words as the iPhone app's ChatScroll.
 */
enum ChatScroll {
    UP, DOWN, TOP, BOTTOM;

    static ChatScroll command(String raw) {
        String l = raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        l = l.replaceFirst("^(?:(?:please|hey|ok|okay|now|can|could|you) )+", "").replaceFirst("(?: (?:please|now|thanks|again))+$", "");
        switch (l) {
            case "scroll up": case "scroll up a bit": case "scroll up a little": case "scroll up more": case "scroll back up":
                return UP;
            case "scroll": case "scroll down": case "scroll down a bit": case "scroll down a little": case "scroll down more":
            case "scroll back down":
                return DOWN;
            case "scroll to top": case "scroll to the top": case "scroll up to the top": case "scroll all the way up":
                return TOP;
            case "scroll to bottom": case "scroll to the bottom": case "scroll down to the bottom": case "scroll to the end":
            case "scroll all the way down":
                return BOTTOM;
            default:
                return null;
        }
    }

    /** Where the list goes: most of a screen, so the last lines read stay in view, and never past either end. */
    int target(int now, int screen, int end) {
        int step = Math.max(screen * 4 / 5, 1), last = Math.max(end, 0);
        switch (this) {
            case UP: return Math.min(Math.max(now - step, 0), last);
            case DOWN: return Math.min(Math.max(now + step, 0), last);
            case TOP: return 0;
            default: return last;
        }
    }
}
