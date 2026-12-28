package com.thinkoff.tensorfold;

import java.util.regex.Pattern;

/** What the phone says aloud of a room message, for someone who is driving and cannot look. Pure text, no Android. */
final class RoomReadout {
    /** About 25 seconds of speech; the rest stays on the screen. */
    static final int MAX = 420;
    private static final Pattern LINK = Pattern.compile("!?\\[([^\\[\\]\\n]*)\\]\\((?:[^()\\s]|\\([^()\\s]*\\))*\\)");
    private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?://|www\\.)[^\\s<>()]*[^\\s<>().,;:!?'\"]");
    private static final Pattern MENTIONS = Pattern.compile("^(?:\\s*@[\\p{L}\\p{N}_.-]+[,:]?)+\\s*");
    private static final Pattern BULLET = Pattern.compile("^\\s*(?:[-*+\\u2022]\\s+|#{1,6}\\s+|>\\s*)+");

    private RoomReadout() { }

    /** "a reviewer says: ..." or "Anna sent a picture."; empty when there is nothing to say. */
    static String line(String who, String body, boolean picture, boolean sound, String fileName) {
        String name = words(who == null ? "" : who.replace("@", " ").replace('_', ' ').replace('-', ' '));
        if (name.isEmpty()) name = "Someone";
        String said = words(body == null ? "" : body);
        String sent = picture ? "a picture" : sound ? "a sound" : fileName != null && !fileName.isEmpty() ? "a file" : null;
        // The server's own words for a message that is only an attachment.
        if (sent != null && said.matches("(?:Image|Audio|File) attachment[.]?") || sent != null && said.equals(words(fileName))) said = "";
        if (said.isEmpty()) return sent == null ? "" : name + " sent " + sent + ".";
        return name + (sent == null ? " says: " : " sent " + sent + " and says: ") + shortened(said);
    }

    /** Without markup, links, code, tables and emoji. */
    static String words(String text) {
        if (text == null) return "";
        String t = SpeechText.withoutCode(text, true);
        boolean code = text.contains("```") || t.trim().isEmpty() && !text.trim().isEmpty();
        t = MENTIONS.matcher(t).replaceFirst("");
        t = LINK.matcher(t).replaceAll("$1");
        t = URL.matcher(t).replaceAll("a link");
        StringBuilder out = new StringBuilder();
        boolean table = false;
        for (String raw : t.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.startsWith("|")) {
                if (!table) add(out, "There is a table on the screen.");
                table = true;
                continue;
            }
            table = false;
            s = plain(BULLET.matcher(s).replaceFirst(""));
            if (!s.isEmpty()) add(out, s);
        }
        if (code) add(out, SpeechText.CODE_NOTE);
        return out.toString();
    }

    /** One line after another, each ending as a sentence so the voice pauses. */
    private static void add(StringBuilder out, String s) {
        if (out.length() > 0) {
            if (".!?:;,".indexOf(out.charAt(out.length() - 1)) < 0) out.append('.');
            out.append(' ');
        }
        out.append(s);
    }

    /** Numbers must stay right: a real minus sign, "40*60" and "2½" are kept; what only decorates is dropped. */
    private static String plain(String s) {
        s = s.replace("~~", "").replace('\u2212', '-').replaceAll("(?<=\\d)\\*(?=\\d)", "\u00D7");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            int type = Character.getType(c);
            boolean keep = Character.isLetterOrDigit(c) || type == Character.NON_SPACING_MARK && c < 0xFE00
                    || type == Character.COMBINING_SPACING_MARK || type == Character.CURRENCY_SYMBOL
                    || type == Character.OTHER_NUMBER || type == Character.MATH_SYMBOL && c != '|' && !(c >= 0x2190 && c <= 0x21FF)
                    || ".,:;!?'\"()/%+=&$-\u2019\u2018\u201C\u201D\u2013\u00B0\u2026\u3001\u3002".indexOf(c) >= 0;
            if (keep) b.appendCodePoint(c);
            else if (c != '*' && c != '`' && type != Character.FORMAT && type != Character.NON_SPACING_MARK) b.append(' ');
        }
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    /** The first sentences that fit, then where the rest is. */
    static String shortened(String s) {
        if (s.length() <= MAX) return s;
        int cut = -1;
        for (int i = 0; i < MAX; i++) {
            if (".!?".indexOf(s.charAt(i)) >= 0 && Character.isWhitespace(s.charAt(i + 1))) cut = i + 1;
        }
        if (cut < MAX / 3) {
            int space = s.lastIndexOf(' ', MAX);
            cut = space > MAX / 3 ? space : Character.isHighSurrogate(s.charAt(MAX - 1)) ? MAX - 1 : MAX;
        }
        String head = s.substring(0, cut).trim();
        return head + (".!?".indexOf(head.charAt(head.length() - 1)) >= 0 ? " " : ". ") + "The rest is on the screen.";
    }
}
