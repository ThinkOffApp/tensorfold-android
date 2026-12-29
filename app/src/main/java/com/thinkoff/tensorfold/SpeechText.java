package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;

/** Pure text splitting, kept independent of Android for host checks. */
final class SpeechText {
    static final String CODE_NOTE = "The code is on the screen.";

    /**
     * What may be read aloud of an answer that is still growing: code blocks (```) are left out, closed or still
     * open, and so are backticks at the very end that may be a block starting. Only ever grows as the answer grows,
     * so the voice stream is never revised. (19 Dec 2026: MiniCPM's HTML page was read out.)
     */
    static String withoutCode(String text) { return withoutCode(text, false); }

    /** complete: the text will not grow, so a tag that never ends is only a word in it ("the <script> tag"). */
    static String withoutCode(String text, boolean complete) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            int open = text.indexOf("```", i);
            if (open < 0) {
                out.append(text, i, text.length());
                break;
            }
            out.append(text, i, open);
            int close = text.indexOf("```", open + 3);
            if (close < 0) break;
            i = close + 3;
        }
        String words = named(out.toString());
        if (!complete) words = HALF_NAMED.matcher(words).replaceFirst("");   // "`<p>" waits for its closing mark
        String said = withoutMarkup(words, complete);
        int end = said.length();
        while (end > 0 && said.charAt(end - 1) == '`') end--;
        return said.substring(0, end);
    }

    private static final java.util.regex.Pattern NAMED = java.util.regex.Pattern.compile(
        "`</?([A-Za-z][A-Za-z0-9]*)(?:\\s[^`<>]*)?/?>`|<((?i:html|head|style|script|svg))>(?= (?:tags?|elements?|parts?|and|or|is|goes)\\b)");

    private static final java.util.regex.Pattern HALF_NAMED = java.util.regex.Pattern.compile("`</?[A-Za-z][A-Za-z0-9]*(?:\\s[^`<>]*)?/?>\\z");

    /** A tag the answer only talks about ("The `<script>` tag runs JavaScript") is a word, not the start of code. */
    static String named(String text) {
        java.util.regex.Matcher m = NAMED.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, m.group(1) != null ? m.group(1) : m.group(2));
        return m.appendTail(out).toString();
    }

    // HTML tag names, so "x<y" or "<3" in ordinary words stay words.
    private static final java.util.Set<String> TAGS = new java.util.HashSet<>(java.util.Arrays.asList(
        "html", "head", "body", "div", "span", "p", "a", "br", "hr", "img", "ul", "ol", "li", "table", "thead",
        "tbody", "tr", "td", "th", "h1", "h2", "h3", "h4", "h5", "h6", "b", "i", "u", "em", "strong", "small",
        "code", "pre", "style", "script", "svg", "path", "circle", "rect", "g", "line", "polygon", "text",
        "button", "input", "form", "label", "section", "header", "footer", "nav", "main", "article", "aside",
        "canvas", "meta", "link", "title", "iframe", "textarea", "select", "option", "blockquote", "figure",
        "video", "audio", "source", "noscript", "center", "font"));
    // Whole blocks never read aloud: everything up to their closing tag is code.
    private static final java.util.Set<String> BLOCKS = new java.util.HashSet<>(java.util.Arrays.asList(
        "html", "head", "style", "script", "svg"));

    /**
     * A web page written into a reply without a code block (a tester, Fold8, 21 Dec 2026: "it is still speaking code"):
     * a page, its head, styles, scripts and drawings are left out up to their closing tag, other tags are dropped and
     * their words kept. A tag not yet closed ends what may be said for now, so the result only ever grows as the
     * answer grows, like the code blocks above.
     */
    static String withoutMarkup(String text) { return withoutMarkup(text, false); }

    static String withoutMarkup(String text, boolean complete) {
        StringBuilder out = new StringBuilder();
        String lower = CanvasCore.lower(text);
        int i = 0, n = text.length();
        while (i < n) {
            int lt = text.indexOf('<', i);
            if (lt < 0) { out.append(text, i, n); break; }
            out.append(text, i, lt);
            if (lt + 1 >= n) return (complete ? out.append('<') : out).toString();   // a lone "<" at the end may start a tag
            char c = text.charAt(lt + 1);
            if (c == '!') {                                             // <!doctype ...> is a page, <!-- --> a note
                if (lower.startsWith("<!--", lt)) {
                    int close = text.indexOf("-->", lt + 4);
                    if (close < 0 && !complete) return out.toString();
                    i = close < 0 ? lt + 4 : close + 3;
                    continue;
                }
                int close = lower.indexOf("</html>", lt);
                if (close < 0 && !complete) return out.toString();
                int only = text.indexOf('>', lt);
                i = close >= 0 ? close + 7 : only < 0 ? lt + 2 : only + 1;
                continue;
            }
            int start = lt + 1 + (c == '/' ? 1 : 0);
            int j = start;
            while (j < n && (Character.isLetterOrDigit(text.charAt(j)) || text.charAt(j) == '-')) j++;
            String name = lower.substring(start, j);
            if (j >= n) {                                               // the name may still be growing
                if (complete) { out.append(text, lt, n); break; }
                boolean maybe = name.isEmpty();
                for (String t : TAGS) if (t.startsWith(name)) { maybe = true; break; }
                if (maybe) return out.toString();
                out.append(text, lt, n);
                break;
            }
            char after = text.charAt(j);
            if (!TAGS.contains(name) || !(after == '>' || after == '/' || Character.isWhitespace(after))) {
                out.append('<');
                i = lt + 1;
                continue;
            }
            int gt = text.indexOf('>', j);
            if (gt < 0) {
                if (!complete) return out.toString();
                out.append('<');
                i = lt + 1;
                continue;
            }
            if (c != '/' && BLOCKS.contains(name) && text.charAt(gt - 1) != '/') {
                int close = lower.indexOf("</" + name, gt);
                if (close < 0) {
                    if (!complete) return out.toString();
                    i = gt + 1;
                    continue;
                }
                int end = text.indexOf('>', close);
                if (end < 0) return out.toString();
                i = end + 1;
                continue;
            }
            if (name.equals("br") || name.equals("p") || name.equals("li") || name.equals("div") || name.matches("h[1-6]"))
                out.append(' ');
            i = gt + 1;
        }
        return out.toString();
    }

    /** True when the reply carries code the voice leaves out: a code block, or a page or tags. */
    static boolean hasCode(String text) {
        return text != null && (text.contains("```") || !withoutMarkup(named(text)).equals(named(text)));
    }

    /** The whole answer for the voice: without code, and a short note when code was left out. */
    static String spokenAnswer(String text) {
        String said = withoutCode(text);
        if (!hasCode(text)) return said;
        String trimmed = said.trim();
        if (trimmed.isEmpty()) return CODE_NOTE;
        return said + (said.endsWith("\n") || said.endsWith(" ") ? "" : " ") + CODE_NOTE;
    }

    /** The streamed bytes as text. An emoji comes in two or three pieces: a half one at the end waits for the rest. */
    static String streamed(byte[] utf8) {
        String text = new String(utf8, java.nio.charset.StandardCharsets.UTF_8);
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '\uFFFD') end--;
        return text.substring(0, end);
    }

    /**
     * Where the piece ends that has a stop at i, or -1 when it goes on there: "3.14", "14:35", "1,234.50" and "am 24.
     * Dezember" are read in one go. At the end of a text still being written, only the next character can tell.
     */
    private static int pieceEnd(String text, int i, boolean finished) {
        char c = text.charAt(i);
        if (c == '\n') return i + 1;
        if (".!?;,:".indexOf(c) < 0) return -1;
        int end = i + 1;
        while (end < text.length() && "\"'”’“»«)]*_".indexOf(text.charAt(end)) >= 0) end++;
        if (end == text.length()) return finished ? end : -1;
        char next = text.charAt(end);
        if (next >= 0x2600) return end;   // Chinese and Japanese put no space after a stop, and an emoji begins anew
        if (!Character.isWhitespace(next)) return -1;
        int digits = i;
        while (digits > 0 && Character.isDigit(text.charAt(digits - 1))) digits--;
        return c == '.' && i > digits && i - digits <= 2 ? -1 : end;
    }

    static final class Stream {
        private String previous = "";
        private int spoken;
        private boolean first = true;

        /** Whether the text only grew since the last update. */
        boolean grows(String cumulative) { return cumulative.startsWith(previous); }

        /**
         * What is left to read of the finished answer, which may be another one than was streamed: its repeats cut off,
         * or the app's own sentence in its place (the Send card). What was said stays said.
         */
        List<String> finish(String answer) {
            String said = previous.substring(0, spoken);
            if (!answer.startsWith(said)) {
                if (said.startsWith(answer.trim())) return new ArrayList<>();
                spoken = 0;
            }
            previous = answer;
            return update(answer, true);
        }

        List<String> update(String cumulative, boolean finished) {
            if (!grows(cumulative))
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
                    end = pieceEnd(cumulative, i, finished);
                    if (end >= 0) break;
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
