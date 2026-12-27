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
        int minimum = 241;  // BridgesCore already covers shorter patterns.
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
            if (!text.startsWith(OPEN)) {
                thought = "";
                answer = !finished && OPEN.startsWith(text) ? "" : text;
                thinking = false;
                return;
            }
            int end = text.indexOf(CLOSE, OPEN.length());
            thinking = end < 0;
            if (thinking) {
                int tail = text.lastIndexOf('<');
                boolean partialClose = tail >= OPEN.length() && CLOSE.startsWith(text.substring(tail));
                thought = text.substring(OPEN.length(), partialClose && !finished ? tail : text.length());
                answer = "";
            } else {
                thought = text.substring(OPEN.length(), end);
                answer = text.substring(end + CLOSE.length());
            }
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
     * take back what it has said (a shorter text pauses it).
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
