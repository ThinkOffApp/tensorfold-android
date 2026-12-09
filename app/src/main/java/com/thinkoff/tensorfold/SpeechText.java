package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;

/** Pure text splitting, kept independent of Android for host checks. */
final class SpeechText {
    static final class Stream {
        private String previous = "";
        private int spoken;
        private boolean first = true;

        List<String> update(String cumulative, boolean finished) {
            if (!cumulative.startsWith(previous))
                throw new IllegalArgumentException("Reply prefix changed after streaming");
            previous = cumulative;
            List<String> result = new ArrayList<>();
            while (spoken < cumulative.length()) {
                int words = 0, end = -1;
                boolean inWord = false;
                for (int i = spoken; i < cumulative.length(); i++) {
                    char c = cumulative.charAt(i);
                    if (Character.isWhitespace(c)) {
                        if (inWord) words++;
                        inWord = false;
                        if (words >= (first ? 6 : 24)) { end = i + 1; break; }
                    } else inWord = true;
                    if (".!?;,:\n".indexOf(c) >= 0) { end = i + 1; break; }
                }
                if (end < 0 && finished) end = cumulative.length();
                if (end < 0) break;
                String part = cumulative.substring(spoken, end).trim();
                spoken = end;
                if (!part.isEmpty()) { result.add(part); first = false; }
            }
            return result;
        }
    }

    static List<String> chunks(String text, int limit) {
        if (limit < 2) throw new IllegalArgumentException("limit");
        List<String> parts = new ArrayList<>();
        text = text.trim();
        while (!text.isEmpty()) {
            int end = Math.min(limit, text.length());
            if (end < text.length()) {
                if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
                int space = text.lastIndexOf(' ', end - 1);
                if (space > end / 2) end = space;
            }
            parts.add(text.substring(0, end));
            text = text.substring(end).trim();
        }
        return parts;
    }
}
