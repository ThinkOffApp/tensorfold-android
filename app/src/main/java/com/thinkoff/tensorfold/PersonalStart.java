package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;

/**
 * The first-run answers (all optional): a name to use and what the user would like help with. They become one short
 * line added to the chat's system message on this phone (never to a connected app's or Server mode's requests, which
 * bring their own messages). Nothing here leaves the phone. The iPhone app's PersonalStart, word for word.
 */
final class PersonalStart {
    private PersonalStart() {}

    /** The choices offered for "What would you like help with?", in the order shown. */
    static final List<String> HELP_CHOICES = List.of("Ideas", "Learning", "Work", "Fun");
    /** Longest name kept, in characters. */
    static final int NAME_LIMIT = 40;

    /** The name as kept: one line, no control characters, no surrounding spaces, at most NAME_LIMIT characters. */
    static String cleanName(String raw) {
        if (raw == null) return "";
        String oneLine = raw.replaceAll("\\R", " ").replaceAll("\\p{Cntrl}", "");
        String squeezed = String.join(" ", oneLine.trim().split(" +"));
        if (squeezed.codePointCount(0, squeezed.length()) > NAME_LIMIT) {
            squeezed = squeezed.substring(0, squeezed.offsetByCodePoints(0, NAME_LIMIT));
        }
        return squeezed.trim();
    }

    /** The help choices as kept: only the offered ones, each once, in the offered order. */
    static List<String> cleanHelp(List<String> raw) {
        List<String> out = new ArrayList<>();
        for (String c : HELP_CHOICES) if (raw != null && raw.contains(c)) out.add(c);
        return out;
    }

    /** "The user's name is Ana; use it now and then. They would like help with ideas and learning." Null: nothing. */
    static String systemLine(String name, List<String> help) {
        String n = cleanName(name);
        List<String> h = new ArrayList<>();
        for (String c : cleanHelp(help)) h.add(c.toLowerCase(java.util.Locale.ROOT));
        StringBuilder b = new StringBuilder();
        if (!n.isEmpty()) b.append("The user's name is ").append(n).append("; use it now and then.");
        if (!h.isEmpty()) b.append(b.length() > 0 ? " " : "").append("They would like help with ").append(list(h)).append('.');
        return b.length() == 0 ? null : b.toString();
    }

    /** "a", "a and b", "a, b and c". */
    static String list(List<String> items) {
        if (items.size() <= 1) return items.isEmpty() ? "" : items.get(0);
        return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.get(items.size() - 1);
    }
}
