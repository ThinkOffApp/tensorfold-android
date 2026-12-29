package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A room message for the screen: web addresses and [text](address) to tap, `code`, ``` blocks and **bold** without
 * their marks (27 Dec 2026: links in the team room were dead). Other people and agents write these, so no word
 * is ever left out, only http and https become links, and there are no regular expressions: every step moves forward.
 * RichText is for the chat, where an answer is still growing. Pure Java; ChatActivity.styled draws the runs.
 */
final class RoomText {
    /** After this many the rest stays plain: a message made of marks must not hold up the screen. */
    static final int MAX_RUNS = 1000;
    private static final int MAX_ADDRESS = 8192, MAX_LABEL = 1000;
    /** Never part of an address: quotes, table lines, and the signs that Chinese and Japanese put without a space. */
    private static final String STOPS = "<>\"`|\\\u201C\u201D\u201E\u00AB\u00BB\u3001\u3002\uFF0C\uFF1B\uFF1A\uFF01\uFF1F\uFF08\uFF09\u300C\u300D\u300E\u300F\u3010\u3011\u300A\u300B";
    /** These end an address that stands in a sentence; a real one has them as %E2... */
    private static final String DASHES = "\u2013\u2014";
    private static final String APOSTROPHES = "'\u2018\u2019";
    /** At the end of an address these belong to the sentence. */
    private static final String AFTER = ".,;:!?'*~\u2019\u2026";
    /** The ends of file names that no computer's name has. */
    private static final String FILES = " java kt kts js jsx ts tsx json html htm php css txt xml yml yaml toml gradle swift cpp hpp csv log pdf png jpg jpeg gif svg webp apk aab ipa dmg jar exe ";
    /** Their addresses can come without "//" and carry a web address, or a key, inside. */
    private static final String[] NOT_WEB = {"localfrontier-rooms", "intent", "javascript"};

    private final String s;
    private final StringBuilder out;
    private final List<RichText.Run> runs = new ArrayList<>();
    private int left = MAX_RUNS;
    /** The first bracket that end() saw opened and not closed, or -1. */
    private int open;

    /** For the first of some ` the next equally long run on its line, for a [ its ]; 0 without one. */
    private final int[] pair;
    /** The longest run of ` from here on. */
    private final int[] ticks;
    /** Up to here no ** (2) or *** (3) can end. */
    private final int[] unbold = new int[4];

    /** Looks for all the pairs in one go: a search from every single mark would take minutes in a long message of them. */
    private RoomText(String s) {
        this.s = s;
        out = new StringBuilder(s.length());
        int n = s.length(), line = n, bracket = 0;
        pair = new int[n];
        ticks = new int[n + 1];
        int[] next = new int[n + 1];   // by length: where the nearest run behind this place begins
        for (int i = n - 1; i >= 0; i--) {
            char c = s.charAt(i);
            ticks[i] = ticks[i + 1];
            if (c == '\n') {
                line = i;
                bracket = 0;
            } else if (c == ']') {   // until its [ comes, it keeps the place of the ] behind it
                pair[i] = bracket;
                bracket = i;
            } else if (c == '[' && bracket > 0) {
                int close = bracket;
                bracket = pair[close];
                pair[i] = close;
            } else if (c == '`') {
                int e = i + 1;
                while (i > 0 && s.charAt(i - 1) == '`') ticks[--i] = ticks[e];
                pair[i] = next[e - i] < line ? next[e - i] : 0;
                next[e - i] = i;
                ticks[i] = Math.max(ticks[e], e - i);
            }
        }
    }

    static RichText parse(String body) {
        RoomText t = new RoomText(body);
        t.blocks();
        return new RichText(t.out.toString(), t.runs);
    }

    private void blocks() {
        int from = 0, at = 0, n = s.length();
        while (left > 0 && (at = s.indexOf("```", at)) >= 0) {
            int in = after('`', at, n), line = s.indexOf('\n', in);
            if (line < 0) break;
            if (s.substring(in, line).indexOf('`') >= 0) { at = line; continue; }   // ```on one line```
            String lang = s.substring(in, line).trim();
            int begins = at;
            while (begins > from && (s.charAt(begins - 1) == ' ' || s.charAt(begins - 1) == '\t')) begins--;
            boolean alone = begins == from || s.charAt(begins - 1) == '\n';
            int close = alone || lang.indexOf(' ') < 0 ? fence(line + 1, in - at) : -1;
            if (!alone && close < 0) { at = in; continue; }
            inline(from, alone ? begins : at, true, true);
            if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
            if (!lang.isEmpty()) {
                runs.add(new RichText.Run(out.length(), out.length() + lang.length(), RichText.Kind.LABEL));
                out.append(lang).append('\n');
            }
            int end = close < 0 ? n : close;
            while (end > line + 1 && (s.charAt(end - 1) == ' ' || s.charAt(end - 1) == '\t')) end--;
            if (end > line + 1 && s.charAt(end - 1) == '\n') end--;
            styled(line + 1, end, RichText.Kind.CODE_BLOCK, true);
            from = at = close < 0 ? n : after('`', close, n);
        }
        inline(from, n, true, true);
    }

    /** The next run of at least {@code length} `, or -1. */
    private int fence(int i, int length) {
        if (ticks[i] < length) return -1;
        while (true) {
            i = s.indexOf('`', i);
            int e = after('`', i, s.length());
            if (e - i >= length) return i;
            i = e;
        }
    }

    /** s[from, to) as shown. {@code marks}: bold, code and [text](address) too, not only addresses. */
    private void inline(int from, int to, boolean marks, boolean links) {
        int i = from;
        while (i < to) {
            char c = s.charAt(i);
            int next = left <= 0 ? 0
                    : marks && c == '`' ? code(i, to, links)
                    : marks && c == '*' ? bold(i, to, links)
                    : marks && (c == '!' || links && c == '[') ? named(i, from, to, links)
                    : links && (c == 'h' || c == 'H') ? address(i, from, to)
                    : links && c == ':' ? otherAddress(i, from, to) : 0;
            if (next > i) { i = next; continue; }
            out.append(c);
            i++;
        }
    }

    /** The run is put before the ones inside it, so a link in bold or in code still looks like a link. */
    private void styled(int from, int to, RichText.Kind kind, boolean links) {
        int at = runs.size(), start = out.length();
        left--;
        inline(from, to, kind == RichText.Kind.BOLD, links);
        if (out.length() > start) runs.add(at, new RichText.Run(start, out.length(), kind));
    }

    private int code(int i, int to, boolean links) {
        int in = after('`', i, to), e = pair[i];
        if (e == 0 || e + in - i > to) return plain(i, in);
        styled(in, e, RichText.Kind.CODE_INLINE, links);
        return e + in - i;
    }

    /** Only at the edges of words: "x**2", "src/**" and "f(**kwargs)" are code and stay as they are. */
    private int bold(int i, int to, boolean links) {
        int in = after('*', i, to), mark = in - i, e = in;
        if (mark < 2 || mark > 3 || in >= to || in < unbold[mark] || Character.isWhitespace(s.charAt(in)) || s.charAt(in) == '/'
                || i > 0 && word(s.charAt(i - 1))) return plain(i, in);
        while (true) {
            while (e < to && s.charAt(e) != '*' && s.charAt(e) != '\n') e++;
            if (e >= to || s.charAt(e) == '\n') {
                unbold[mark] = e;
                return plain(i, in);
            }
            int stars = after('*', e, to);
            if (stars - e >= mark && endsBold(e, e + mark, to)) break;
            e = stars;
        }
        styled(in, e, RichText.Kind.BOLD, links);
        return e + mark;
    }

    private boolean endsBold(int e, int behind, int to) {
        char c = s.charAt(e - 1);
        if (Character.isWhitespace(c) || "([{/=".indexOf(c) >= 0) return false;
        return Character.isLetterOrDigit(c) || c == '`' || behind >= to || !word(s.charAt(behind));
    }

    /**
     * [text](address), also of a picture, which is only a link here: nothing loads by itself. Inside the text of a link
     * ({@code links} false) a picture is only its words, and the address around it counts.
     */
    private int named(int i, int from, int to, boolean links) {
        int b = i;
        if (s.charAt(i) == '!') {
            if (i > from && Character.isLetterOrDigit(s.charAt(i - 1))) return 0;   // "Look![here](...)"
            b++;
        }
        if (b >= to || s.charAt(b) != '[') return 0;
        int q = pair[b];
        if (q == 0 || q + 1 >= to || s.charAt(q + 1) != '(' || q - b > MAX_LABEL) return 0;
        left--;
        int p = q + 2;
        boolean angled = p < to && s.charAt(p) == '<';
        if (angled) p++;
        int e = end(p, Math.min(to, p + MAX_ADDRESS), -1), close = angled ? e + 1 : e;
        if (e == p || open >= 0 || angled && (e >= to || s.charAt(e) != '>')) return 0;
        while (close < to && s.charAt(close) == ' ') close++;
        if (close < to && close > e && s.charAt(close) == '"') {   // (address "title")
            int t = s.indexOf('"', close + 1);
            if (t < 0 || t >= to || twoLines(close, t)) return 0;
            close = t + 1;
        }
        if (close >= to || s.charAt(close) != ')') return 0;
        int host = host(p, e);
        if (host < 0) return plain(i, close + 1);   // a file in the source, a setup link: as it was written
        int start = out.length(), before = runs.size();
        inline(b + 1, q, true, false);
        if (!links) return close + 1;
        String label = seen(out.substring(start));
        if (misleads(label, s.substring(host, e))) {
            out.setLength(start);
            runs.subList(before, runs.size()).clear();
            return 0;
        }
        if (label.isEmpty()) out.append(s, p, e);
        link(start, p, host, e);
        return close + 1;
    }

    /** A text without the signs that nobody can see. */
    private static String seen(String text) {
        StringBuilder b = new StringBuilder(text.length());
        for (int i = 0, c; i < text.length(); i += Character.charCount(c)) {
            c = text.codePointAt(i);
            int type = Character.getType(c);
            if (type != Character.FORMAT && type != Character.CONTROL && type != Character.NON_SPACING_MARK) b.appendCodePoint(c);
        }
        return b.toString().trim();
    }

    /** A text that names another computer than the link goes to: both are shown instead. */
    private static boolean misleads(String label, String address) {
        String there = computer(address);
        int n = label.length();
        for (int i = 0, e; i < n; i = e + 1) {
            e = i;
            while (e < n && (Character.isLetterOrDigit(label.charAt(e)) || "-._".indexOf(label.charAt(e)) >= 0)) e++;
            if (e == i) continue;
            String name = label.substring(i, e);
            while (name.endsWith(".")) name = name.substring(0, name.length() - 1);
            if (!label.startsWith("://", i - 3) && !computerName(name)) continue;
            if (!computer(name).equals(there)) return true;
            if (e < n && "/?#".indexOf(label.charAt(e)) >= 0) while (e < n && !Character.isWhitespace(label.charAt(e))) e++;   // its path
        }
        return false;
    }

    /** "bank.com", but not "RoomText.java" or "0.7.5". */
    private static boolean computerName(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 1 || name.length() - dot < 3 || name.contains("..")) return false;
        String last = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (FILES.contains(" " + last + " ")) return false;
        if (last.startsWith("xn--")) return true;
        for (int i = 0; i < last.length(); i++) if (!Character.isLetter(last.charAt(i))) return false;
        return true;
    }

    /** "user@www.Example.com:80/path" is on "example.com". */
    private static String computer(String address) {
        int e = 0;
        while (e < address.length() && "/?#*` ".indexOf(address.charAt(e)) < 0) e++;
        String c = address.substring(address.lastIndexOf('@', e - 1) + 1, e).toLowerCase(Locale.ROOT);
        int port = c.lastIndexOf(':');
        if (port > c.lastIndexOf(']')) c = c.substring(0, port);
        return c.startsWith("www.") ? c.substring(4) : c;
    }

    private int address(int i, int from, int to) {
        int host = host(i, to);
        if (host < 0 || i > from && asciiWord(s.charAt(i - 1))) return 0;
        left--;
        int quoted = host;   // 'http://a','http://b' and "http://a's page": a ' ends these, but not one in a path
        if (i > from && APOSTROPHES.indexOf(s.charAt(i - 1)) >= 0) quoted = to;
        else while (quoted < to && "/?# \n".indexOf(s.charAt(quoted)) < 0) quoted++;
        int stop = end(host, Math.min(to, host + MAX_ADDRESS), quoted), e = open >= 0 ? open : stop;
        if (stop - i > MAX_ADDRESS) return plain(i, stop);
        boolean slanted = i > from && s.charAt(i - 1) == '_';   // _https://..._
        while (e > host && (AFTER.indexOf(s.charAt(e - 1)) >= 0 || slanted && s.charAt(e - 1) == '_')) e--;
        if (e == host) return 0;
        int start = out.length();
        out.append(s, i, e);
        link(start, i, host, e);
        return e;
    }

    /** An address that is not for the browser stays plain to its end, with the web address it may carry. */
    private int otherAddress(int i, int from, int to) {
        boolean other = s.startsWith("://", i);
        for (String w : NOT_WEB) other |= i - w.length() >= from && s.regionMatches(true, i - w.length(), w, 0, w.length());
        return other ? plain(i, end(i + 1, to, -1)) : 0;
    }

    /** Android finds the browser only by a scheme in small letters. */
    private void link(int start, int from, int host, int to) {
        runs.add(new RichText.Run(start, out.length(), RichText.Kind.LINK,
                s.substring(from, host).toLowerCase(Locale.ROOT) + s.substring(host, to)));
    }

    /** Where the computer's name begins in the http or https address at i, or -1. */
    private int host(int i, int to) {
        int p = s.regionMatches(true, i, "http://", 0, 7) ? i + 7 : s.regionMatches(true, i, "https://", 0, 8) ? i + 8 : to;
        return p < to && (Character.isLetterOrDigit(s.charAt(p)) || s.charAt(p) == '[') ? p : -1;
    }

    /**
     * Where the address going on at i ends: "(see http://a/b_(c))" keeps only the brackets it opened itself.
     * {@code quoted}: where it stands in a sentence, and a ' before this place ends it; -1 inside [text](address).
     */
    private int end(int i, int to, int quoted) {
        int deep = 0;
        open = -1;
        for (; i < to; i++) {
            char c = s.charAt(i);
            if (asciiWord(c)) continue;   // most of them, so a long address costs little
            if (c <= ' ' || STOPS.indexOf(c) >= 0 || c > 126 && (Character.isSpaceChar(c) || Character.isISOControl(c)
                    || Character.getType(c) == Character.FORMAT)) break;
            if (quoted >= 0 && (c > 126 && (DASHES.indexOf(c) >= 0 || sign(i)) || i < quoted && APOSTROPHES.indexOf(c) >= 0)) break;
            if ((c == ',' || c == ';') && host(i + 1, to) >= 0) break;   // the next address of a list
            if ("([{".indexOf(c) >= 0) { if (deep++ == 0) open = i; }
            else if (")]}".indexOf(c) >= 0) {
                if (deep == 0) break;
                if (--deep == 0) open = -1;
            }
        }
        return i;
    }

    /** An arrow, a tick or an emoji. */
    private boolean sign(int i) {
        int c = s.codePointAt(i);
        return c >= 0x2190 && c < 0x2C00 || c >= 0x1F000 && c < 0x20000;
    }

    private int plain(int from, int to) {
        out.append(s, from, to);
        return to;
    }

    private int after(char mark, int i, int to) {
        while (i < to && s.charAt(i) == mark) i++;
        return i;
    }

    private boolean twoLines(int from, int to) {
        while (from < to) if (s.charAt(from++) == '\n') return true;
        return false;
    }

    /** Chinese and Japanese have no spaces between words, so their signs do not count. */
    private static boolean word(char c) { return c < 0x2E80 && Character.isLetterOrDigit(c); }

    private static boolean asciiWord(char c) { return c < 128 && Character.isLetterOrDigit(c); }
}
