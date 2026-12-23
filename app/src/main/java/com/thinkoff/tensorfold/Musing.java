package com.thinkoff.tensorfold;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Qwen4 with the tools wrote its thoughts in front of the answer, as plain text: "The user just said "hello" - a
 * simple greeting. No tool needed, just a friendly response." and the voice read them out (a tester on the S26,
 * 19 Dec 2026). This finds such an opening and leaves it out of what is shown and spoken.
 *
 * It works on a reply still being written and only ever grows: while the opening may still be thoughts nothing is
 * given, and once a sentence is plainly the answer everything from it on is given. A reply that does not open like
 * thoughts is given whole.
 */
final class Musing {
    /** How thoughts open: someone is talked about, not talked to. */
    private static final Pattern OPENER = Pattern.compile("(?i)^\\s*(?:(?:ok(?:ay)?|alright|so|hmm+|well)[,.]?\\s+)?"
            + "(?:the\\s+user|user|the\\s+person)(?:'s|\\s+(?:just|has|had|is|was|wants|wanted|asked|asks|said|says|"
            + "greet\\w*|sent|wrote|writes|typed|request\\w*|seems|might|would|needs|mentioned|is\\s+asking))\\b");
    /** A sentence that is still thinking about the reply rather than the reply. */
    private static final Pattern THOUGHT = Pattern.compile("(?i)^\\s*(?:(?:ok(?:ay)?|alright|so|hmm+|well)[,.]?\\s+)?(?:"
            + "(?:the\\s+user|user|the\\s+person)\\b.*"
            + "|.*\\b(?:no\\s+tools?\\s+(?:is\\s+|are\\s+)?(?:needed|required|necessary)|(?:don't|do\\s+not|doesn't)\\s+need\\s+(?:a\\s+|any\\s+)?tools?"
            + "|i\\s+(?:should|need\\s+to|must)\\b"
            + "|i\\s+(?:will|'ll|can)\\s+(?:just\\s+)?(?:respond|reply|answer|greet|say|keep|give|be)"
            + "|let\\s+me\\s+(?:respond|reply|answer|greet|think)|just\\s+(?:a\\s+)?(?:friendly|simple|short|brief|quick)\\s+(?:response|reply|answer|greeting)"
            + "|(?:a|the)\\s+(?:simple|friendly|casual)\\s+greeting|keep\\s+it\\s+(?:short|brief|friendly))\\b.*)$",
            Pattern.DOTALL);
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?](?=\\s)|\\n");

    private Musing() {
    }

    /** A reply still being written: a sentence counts as ended only when something follows its stop. */
    static String strip(String partial) {
        return strip(partial, false);
    }

    /** The finished reply without its thoughts; the reply as written when it was nothing but thoughts. */
    static String orWhole(String reply) {
        String s = strip(reply, true);
        return s.trim().isEmpty() ? (reply == null ? "" : reply) : s;
    }

    /** {@code finished}: the whole reply, so its end ends the last sentence too. */
    static String strip(String partial, boolean finished) {
        if (partial == null || partial.isEmpty()) return partial == null ? "" : partial;
        String lead = partial.replaceFirst("^\\s+", "");
        if (!OPENER.matcher(lead).find()) {
            // Too short to tell yet: "The us" may become "The user just said", and is held back until it can be told.
            return !finished && mayStillOpen(lead) ? "" : partial;
        }
        int start = partial.length() - lead.length();
        Matcher end = SENTENCE_END.matcher(partial);
        int from = start;
        while (from < partial.length()) {
            int stop;
            if (end.find(from)) stop = end.end();
            else if (finished) stop = partial.length();
            else break;
            String sentence = partial.substring(from, stop);
            if (!THOUGHT.matcher(sentence.trim()).matches() && !sentence.trim().isEmpty()) {
                return partial.substring(from).replaceFirst("^\\s+", "");
            }
            from = stop;
        }
        // Every whole sentence so far was thoughts; the one being written is held back until it ends.
        return "";
    }

    /**
     * Whether the start of a reply could still grow into a thoughts opening: it is the start of "the user" (or the
     * like), or it begins with one and its first sentence has not ended yet ("The user manual says..." is let through
     * at its first stop).
     */
    private static boolean mayStillOpen(String lead) {
        if (lead.length() > 80) return false;
        String l = lead.toLowerCase(java.util.Locale.ROOT);
        for (String o : new String[]{"the user", "user", "the person", "okay, the user", "ok, the user",
                "alright, the user", "so the user", "so, the user", "hmm, the user", "well, the user", "okay the user",
                "okay, user"}) {
            if (o.startsWith(l)) return true;
            if (l.startsWith(o) && !SENTENCE_END.matcher(l).find()) return true;
        }
        return false;
    }
}
