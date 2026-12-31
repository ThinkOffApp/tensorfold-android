package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;

/** "Create" behind the + of a private chat: what it offers, and the words it puts into the message field. */
enum CreateMenu {
    PICTURE("Picture", "Draw "),
    SOUND("Sound", AudioPrompt.BEGIN_SOUND),
    MUSIC("Music", AudioPrompt.BEGIN_MUSIC),
    STORY("Story (Experimental)", null);

    final String label;
    /** The start of a line that asks for it, or null when it has a screen of its own. */
    final String begin;

    CreateMenu(String label, String begin) {
        this.label = label;
        this.begin = begin;
    }

    /** A story needs pictures; its sounds are optional. */
    static List<CreateMenu> offered(boolean pictures, boolean sounds) {
        List<CreateMenu> out = new ArrayList<>();
        for (CreateMenu item : values()) if (item == PICTURE || item == STORY ? pictures : sounds) out.add(item);
        return out;
    }

    /** What is typed already stays, after the new beginning; another item's beginning is replaced. */
    String line(String typed) {
        String rest = typed.replaceFirst("^\\s+", "");
        for (CreateMenu item : values()) {
            if (item.begin == null || !(rest + " ").regionMatches(true, 0, item.begin, 0, item.begin.length())) continue;
            rest = rest.substring(Math.min(rest.length(), item.begin.length()));
            break;
        }
        return begin + rest;
    }
}
