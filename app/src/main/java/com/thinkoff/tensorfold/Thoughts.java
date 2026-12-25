package com.thinkoff.tensorfold;

/**
 * A small model that thinks although thinking is off. LFM3-1.7B wrote an answer, then "&lt;/think&gt;", then the answer
 * again, and all of it was shown (OnePlus Ace 2 Pro, tensorfold-android#5, 23 Dec 2026). Liquid AI's model card says
 * that switching the thinking off "can be inconsistent". Used for the models other than Qwen4 only: a Qwen4 answer
 * that explains the tag stays whole. The same rules are in the iPhone app's Thoughts.swift.
 */
final class Thoughts {
    private static final String OPEN = "<think>", CLOSE = "</think>";

    private Thoughts() {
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

    /** Thinking body, kept separate from assistant content in persisted history. */
    static String reasoning(String reply) {
        if (reply == null) return "";
        int start = reply.indexOf(OPEN), end = start < 0 ? -1 : reply.indexOf(CLOSE, start + OPEN.length());
        return end < 0 ? "" : reply.substring(start + OPEN.length(), end);
    }

    /** Final assistant content without the separately stored reasoning block. */
    static String answerContent(String reply) {
        if (reply == null) return "";
        int start = reply.indexOf(OPEN), end = start < 0 ? -1 : reply.indexOf(CLOSE, start + OPEN.length());
        return end < 0 ? reply : reply.substring(0, start) + reply.substring(end + CLOSE.length());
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
