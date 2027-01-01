package com.thinkoff.tensorfold;

/**
 * A small model that thinks although thinking is off. LFM3-1.7B wrote an answer, then "&lt;/think&gt;", then the answer
 * again, and all of it was shown (OnePlus Ace 2 Pro, tensorfold-android#5, 23 Dec 2026). Liquid AI's model card says
 * that switching the thinking off "can be inconsistent". That display fallback is separate from Qwen4's
 * explicit reasoning frame. Only the content after that frame may be parsed as a tool call.
 */
final class Thoughts {
    private static final String OPEN = "<think>", CLOSE = "</think>";

    private Thoughts() {
    }

    /** Check long repeated suffixes with a reversed Z array. Linear work bounded by the configured window.
     * Return a UTF-16 cut point that leaves one copy of the repeated block, even with supplementary characters. */
    static int repeatedBlock(String text, int maximum, int copies) {
        // The general output guard allows four or more repeats. Inside an open
        // thought enforce the configured copy count even for sentence-sized loops.
        int minimum = 12;
        if (text.length() < minimum * copies) return -1;
        int[] reversed = new int[Math.min(text.length(), maximum * copies)];
        int n = 0;
        for (int i = text.length(); i > 0 && n < reversed.length;) {
            int cp = text.codePointBefore(i);
            reversed[n++] = cp;
            i -= Character.charCount(cp);
        }
        int[] z = new int[n];
        int left = 0, right = 0;
        for (int p = 1; p <= n / copies; p++) {
            if (p < right) z[p] = Math.min(right - p, z[p - left]);
            while (p + z[p] < n && reversed[z[p]] == reversed[p + z[p]]) z[p]++;
            if (p + z[p] > right) {
                left = p;
                right = p + z[p];
            }
            if (p >= minimum && z[p] >= p * (copies - 1) && z[1] < p - 1)
                return text.offsetByCodePoints(text.length(), -p * (copies - 1));
        }
        return -1;
    }

    /** What the screen shows: only what comes after the thinking. All of it, without the tags, when nothing does. */
    static String answer(String reply, boolean finished) {
        String t = whole(reply, finished);
        int end = t.lastIndexOf(CLOSE);
        if (end >= 0) {
            String rest = t.substring(end + CLOSE.length()).replace(OPEN, "");
            if (!rest.trim().isEmpty()) return rest.replaceFirst("^\\s+", "");
        } else if (!finished && t.trim().startsWith(OPEN)) {
            return "";   // still thinking
        }
        return flow(t, true).trim();
    }

    /** The native stream is cumulative. Classify the prefix before drawing or sending any bytes. */
    static final class Frame {
        final String thought, answer;
        final boolean thinking;

        Frame(String text, boolean finished) {
            if (text == null) text = "";
            // Keep partial markers out of both streaming channels until they
            // resolve. A repair pass can emit a fresh thought even with effort Off.
            String body = whole(text, finished);
            int start = body.indexOf(OPEN);
            if (start < 0) {
                thought = "";
                answer = body;
                thinking = false;
                return;
            }
            StringBuilder hidden = new StringBuilder();
            StringBuilder visible = new StringBuilder();
            int depth = 0, at = 0;
            while (at < body.length()) {
                int tag = body.indexOf('<', at);
                if (tag < 0) tag = body.length();
                StringBuilder target = depth > 0 ? hidden : visible;
                target.append(body, at, tag);
                if (tag == body.length()) break;
                if (body.startsWith(OPEN, tag)) {
                    if (depth++ == 0 && hidden.length() > 0) hidden.append('\n');
                    at = tag + OPEN.length();
                } else if (depth > 0 && body.startsWith(CLOSE, tag)) {
                    depth--;
                    at = tag + CLOSE.length();
                } else {
                    target.append('<');
                    at = tag + 1;
                }
            }
            thought = hidden.toString();
            answer = visible.toString();
            thinking = depth > 0;
        }
    }

    static String reasoning(String reply) {
        return new Frame(reply, true).thought;
    }

    /** Final assistant content without the separately stored reasoning block. */
    static String answerContent(String reply) {
        return new Frame(reply, true).answer;
    }

    /**
     * What the voice reads: every word, never a tag. It only grows while the reply comes in, because the voice cannot
     * take back what it has said (after a shorter text it says no more until the answer is finished).
     */
    static String flow(String reply, boolean finished) {
        return whole(reply, finished).replace(OPEN, "").replace(CLOSE, "\n");
    }

    /** The reply without a tag that is only half written at its end. */
    private static String whole(String reply, boolean finished) {
        if (reply == null) return "";
        int at = reply.lastIndexOf('<');
        if (finished || at < 0) return reply;
        String tail = reply.substring(at);
        boolean half = tail.length() < CLOSE.length() && (OPEN.startsWith(tail) && !tail.equals(OPEN) || CLOSE.startsWith(tail));
        return half ? reply.substring(0, at) : reply;
    }
}
