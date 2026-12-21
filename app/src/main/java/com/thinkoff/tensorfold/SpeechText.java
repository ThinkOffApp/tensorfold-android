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
    static String withoutCode(String text) {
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
            if (close < 0) return out.toString();
            i = close + 3;
        }
        String said = withoutMarkup(out.toString());
        int end = said.length();
        while (end > 0 && said.charAt(end - 1) == '`') end--;
        return said.substring(0, end);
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
     * A web page written into a reply without a code block (Fold8, 21 Dec 2026: "it is still speaking code"):
     * a page, its head, styles, scripts and drawings are left out up to their closing tag, other tags are dropped and
     * their words kept. A tag not yet closed ends what may be said for now, so the result only ever grows as the
     * answer grows, like the code blocks above.
     */
    static String withoutMarkup(String text) {
        StringBuilder out = new StringBuilder();
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        int i = 0, n = text.length();
        while (i < n) {
            int lt = text.indexOf('<', i);
            if (lt < 0) { out.append(text, i, n); break; }
            out.append(text, i, lt);
            if (lt + 1 >= n) return out.toString();                    // a lone "<" at the end may start a tag
            char c = text.charAt(lt + 1);
            if (c == '!') {                                             // <!doctype ...> is a page, <!-- --> a note
                if (lower.startsWith("<!--", lt)) {
                    int close = text.indexOf("-->", lt + 4);
                    if (close < 0) return out.toString();
                    i = close + 3;
                    continue;
                }
                int close = lower.indexOf("</html>", lt);
                if (close < 0) return out.toString();
                i = close + 7;
                continue;
            }
            int start = lt + 1 + (c == '/' ? 1 : 0);
            int j = start;
            while (j < n && (Character.isLetterOrDigit(text.charAt(j)) || text.charAt(j) == '-')) j++;
            String name = lower.substring(start, j);
            if (j >= n) {                                               // the name may still be growing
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
            if (gt < 0) return out.toString();
            if (c != '/' && BLOCKS.contains(name) && text.charAt(gt - 1) != '/') {
                int close = lower.indexOf("</" + name, gt);
                if (close < 0) return out.toString();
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
        return text != null && (text.contains("```") || !withoutMarkup(text).equals(text));
    }

    /** The whole answer for the voice: without code, and a short note when code was left out. */
    static String spokenAnswer(String text) {
        String said = withoutCode(text);
        if (!hasCode(text)) return said;
        String trimmed = said.trim();
        if (trimmed.isEmpty()) return CODE_NOTE;
        return said + (said.endsWith("\n") || said.endsWith(" ") ? "" : " ") + CODE_NOTE;
    }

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
