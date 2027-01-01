package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Turns a model reply into display text plus style runs: fenced code blocks lose their ``` lines and get
 * syntax colours (HTML, CSS, JavaScript and other C-like code), `inline code` loses its backticks, and
 * **bold** and *italic* lose their asterisks, "# headings" become bold and "- " points get a dot. Pure Java so it can be tested on the host; ChatActivity turns the runs into
 * Android spans. A code block that is still streaming (no closing ```) is styled as code up to the end.
 */
final class RichText {
    enum Kind {
        CODE_BLOCK, CODE_INLINE, BOLD, ITALIC, LINK, KEYWORD, STRING, COMMENT, NUMBER, TAG, ATTRIBUTE, FUNCTION, LABEL,
        JSON_KEY, JSON_LITERAL, JSON_LBRACE, JSON_RBRACE, JSON_LBRACKET, JSON_RBRACKET, JSON_COLON, JSON_COMMA
    }

    static final class Run {
        final int start, end;
        final Kind kind;
        /** Where a LINK goes (only RoomText makes these); null for the others. */
        final String url;
        Run(int start, int end, Kind kind) { this(start, end, kind, null); }
        Run(int start, int end, Kind kind, String url) { this.start = start; this.end = end; this.kind = kind; this.url = url; }
        @Override public String toString() { return kind + "[" + start + "," + end + ")"; }
    }

    final String text;
    final List<Run> runs;

    RichText(String text, List<Run> runs) { this.text = text; this.runs = runs; }

    private static final Set<String> KEYWORDS = Set.of(
            "function", "const", "let", "var", "return", "if", "else", "for", "while", "do", "switch", "case",
            "break", "continue", "new", "class", "extends", "this", "super", "import", "export", "from",
            "default", "try", "catch", "finally", "throw", "typeof", "instanceof", "in", "of", "async", "await",
            "yield", "true", "false", "null", "undefined", "void", "delete", "static", "public", "private",
            "protected", "def", "self", "None", "True", "False", "and", "or", "not", "elif", "lambda", "pass",
            "int", "float", "double", "char", "bool", "boolean", "String", "fn", "pub", "struct", "impl",
            "match", "mut", "use", "package", "interface", "enum", "with", "as", "is");

    static RichText parse(String src) {
        StringBuilder out = new StringBuilder(src.length());
        List<Run> runs = new ArrayList<>();
        int i = 0;
        while (i < src.length()) {
            int fence = src.indexOf("```", i);
            if (fence < 0) { prose(src.substring(i), out, runs); break; }
            prose(src.substring(i, fence), out, runs);
            int lineEnd = src.indexOf('\n', fence + 3);
            if (lineEnd < 0) break;                          // fence line still streaming: show nothing yet
            String lang = src.substring(fence + 3, lineEnd).trim();
            int close = src.indexOf("```", lineEnd + 1);
            String code = close < 0 ? src.substring(lineEnd + 1) : src.substring(lineEnd + 1, close);
            if (code.endsWith("\n")) code = code.substring(0, code.length() - 1);
            if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
            if (!lang.isEmpty()) {
                int ls = out.length();
                out.append(lang).append('\n');
                runs.add(new Run(ls, out.length() - 1, Kind.LABEL));
            }
            int cs = out.length();
            out.append(code);
            runs.add(new Run(cs, out.length(), Kind.CODE_BLOCK));
            highlight(code, cs, lang.toLowerCase(), runs);
            if (close < 0) break;
            i = close + 3;
            if (i < src.length() && src.charAt(i) == '\n') { out.append('\n'); i++; }
        }
        return new RichText(out.toString(), runs);
    }

    /** Plain text with `inline code` and **bold**; unmatched markers are kept as typed. */
    private static void prose(String s, StringBuilder out, List<Run> runs) {
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (i == 0 ? out.length() == 0 || out.charAt(out.length() - 1) == '\n' : s.charAt(i - 1) == '\n') {
                int b = i;
                while (b < s.length() && (s.charAt(b) == ' ' || s.charAt(b) == '\t')) b++;
                int m = b, end = s.indexOf('\n', b);
                if (end < 0) end = s.length();
                while (m < end && s.charAt(m) == '#') m++;
                if (m > b && m - b <= 6 && m < end && s.charAt(m) == ' ' && !s.substring(m, end).isBlank()) {
                    int st = out.length();
                    prose(s.substring(m, end).trim(), out, new ArrayList<>());
                    runs.add(new Run(st, out.length(), Kind.BOLD));
                    i = end;
                    continue;
                }
                if (b + 1 < end && "-*+".indexOf(s.charAt(b)) >= 0 && s.charAt(b + 1) == ' ' && !s.substring(b + 1, end).isBlank()) {
                    out.append(s, i, b).append("•  ");
                    i = b + 1;
                    while (s.charAt(i) == ' ') i++;
                    continue;
                }
            }
            if (c == '`') {
                int e = s.indexOf('`', i + 1);
                if (e > i + 1 && s.indexOf('\n', i) > e - 1 || e > i + 1 && s.indexOf('\n', i) < 0) {
                    int st = out.length();
                    out.append(s, i + 1, e);
                    runs.add(new Run(st, out.length(), Kind.CODE_INLINE));
                    i = e + 1;
                    continue;
                }
            } else if (c == '*' && s.startsWith("**", i)) {
                int e = s.indexOf("**", i + 2);
                if (e > i + 2 && !Character.isWhitespace(s.charAt(i + 2))
                        && !Character.isWhitespace(s.charAt(e - 1)) && s.substring(i + 2, e).indexOf('\n') < 0) {
                    int st = out.length();
                    out.append(s, i + 2, e);
                    runs.add(new Run(st, out.length(), Kind.BOLD));
                    i = e + 2;
                    continue;
                }
            } else if (c == '*' && word(s, i + 1) && !word(s, i - 1)) {   // around words only: "2*3*4" and "*.txt" keep theirs
                int e = s.indexOf('*', i + 1), nl = s.indexOf('\n', i);
                if (e > 0 && (nl < 0 || nl > e) && s.charAt(e - 1) != ' ' && !s.startsWith("**", e) && !word(s, e + 1)) {
                    int st = out.length();
                    out.append(s, i + 1, e);
                    runs.add(new Run(st, out.length(), Kind.ITALIC));
                    i = e + 1;
                    continue;
                }
            }
            out.append(c);
            i++;
        }
    }

    private static boolean word(String s, int i) { return i >= 0 && i < s.length() && Character.isLetterOrDigit(s.charAt(i)); }

    private static void highlight(String code, int base, String lang, List<Run> runs) {
        boolean markup = lang.equals("html") || lang.equals("htm") || lang.equals("xml") || lang.equals("svg")
                || (lang.isEmpty() && code.trim().startsWith("<"));
        if (!markup) { script(code, 0, code.length(), base, lang.equals("css"), runs); return; }
        int i = 0, n = code.length();
        while (i < n) {
            if (code.startsWith("<!--", i)) {
                int e = code.indexOf("-->", i + 4);
                e = e < 0 ? n : e + 3;
                runs.add(new Run(base + i, base + e, Kind.COMMENT));
                i = e;
            } else if (code.charAt(i) == '<' && i + 1 < n && (Character.isLetter(code.charAt(i + 1))
                    || code.charAt(i + 1) == '/' || code.charAt(i + 1) == '!')) {
                int j = i + 1;
                if (code.charAt(j) == '/' || code.charAt(j) == '!') j++;
                int ns = j;
                while (j < n && (Character.isLetterOrDigit(code.charAt(j)) || code.charAt(j) == '-')) j++;
                String tag = code.substring(ns, j).toLowerCase();
                runs.add(new Run(base + i, base + j, Kind.TAG));
                while (j < n && code.charAt(j) != '>') {          // attributes
                    char c = code.charAt(j);
                    if (c == '"' || c == '\'') {
                        int e = code.indexOf(c, j + 1);
                        e = e < 0 ? n : e + 1;
                        runs.add(new Run(base + j, base + e, Kind.STRING));
                        j = e;
                    } else if (Character.isLetter(c)) {
                        int s = j;
                        while (j < n && (Character.isLetterOrDigit(code.charAt(j)) || code.charAt(j) == '-')) j++;
                        runs.add(new Run(base + s, base + j, Kind.ATTRIBUTE));
                    } else j++;
                }
                if (j < n) { runs.add(new Run(base + j, base + j + 1, Kind.TAG)); j++; }
                i = j;
                if (tag.equals("script") || tag.equals("style")) {   // embedded JavaScript or CSS
                    int e = CanvasCore.lower(code).indexOf("</" + tag, i);
                    if (e < 0) e = n;
                    script(code, i, e, base, tag.equals("style"), runs);
                    i = e;
                }
            } else i++;
        }
    }

    /** JavaScript-like (or CSS) tokens in code[from, to). */
    private static void script(String code, int from, int to, int base, boolean css, List<Run> runs) {
        int i = from;
        while (i < to) {
            char c = code.charAt(i);
            if (c == '/' && i + 1 < to && code.charAt(i + 1) == '/' && !css) {
                int e = code.indexOf('\n', i);
                e = e < 0 || e > to ? to : e;
                runs.add(new Run(base + i, base + e, Kind.COMMENT));
                i = e;
            } else if (c == '#' && !css && (i == from || code.charAt(i - 1) == '\n' || code.charAt(i - 1) == ' ')
                    && (i + 1 >= to || code.charAt(i + 1) == ' ' || code.charAt(i + 1) == '!')) {
                int e = code.indexOf('\n', i);                  // Python / shell comment
                e = e < 0 || e > to ? to : e;
                runs.add(new Run(base + i, base + e, Kind.COMMENT));
                i = e;
            } else if (c == '/' && i + 1 < to && code.charAt(i + 1) == '*') {
                int e = code.indexOf("*/", i + 2);
                e = e < 0 || e + 2 > to ? to : e + 2;
                runs.add(new Run(base + i, base + e, Kind.COMMENT));
                i = e;
            } else if (c == '"' || c == '\'' || c == '`') {
                int j = i + 1;
                while (j < to && code.charAt(j) != c) {
                    if (code.charAt(j) == '\\') j++;
                    else if (code.charAt(j) == '\n' && c != '`') break;
                    j++;
                }
                int e = Math.min(to, j + 1);
                runs.add(new Run(base + i, base + e, Kind.STRING));
                i = e;
            } else if (Character.isDigit(c) && (i == from || !Character.isLetterOrDigit(code.charAt(i - 1))
                    && code.charAt(i - 1) != '_')) {
                int j = i;
                while (j < to && (Character.isLetterOrDigit(code.charAt(j)) || code.charAt(j) == '.')) j++;
                runs.add(new Run(base + i, base + j, Kind.NUMBER));
                i = j;
            } else if (Character.isLetter(c) || c == '_' || c == '$') {
                int j = i;
                while (j < to && (Character.isLetterOrDigit(code.charAt(j)) || code.charAt(j) == '_'
                        || code.charAt(j) == '$' || (css && code.charAt(j) == '-'))) j++;
                String word = code.substring(i, j);
                int k = j;
                while (k < to && code.charAt(k) == ' ') k++;
                if (css) {
                    if (k < to && code.charAt(k) == ':') runs.add(new Run(base + i, base + j, Kind.ATTRIBUTE));
                } else if (KEYWORDS.contains(word)) {
                    runs.add(new Run(base + i, base + j, Kind.KEYWORD));
                } else if (k < to && code.charAt(k) == '(') {
                    runs.add(new Run(base + i, base + j, Kind.FUNCTION));
                }
                i = j;
            } else i++;
        }
    }

    /** One-pass highlighting for pretty-printed JSON blocks in tool arguments and results. */
    static RichText parseJson(String src) {
        StringBuilder out = new StringBuilder(src.length());
        List<Run> runs = new ArrayList<>();
        int i = 0;
        while (i < src.length()) {
            char c = src.charAt(i);
            if (c == '"') {
                int start = out.length();
                out.append(c);
                i++;
                while (i < src.length()) {
                    char ch = src.charAt(i);
                    out.append(ch);
                    i++;
                    if (ch == '\\' && i < src.length()) {
                        out.append(src.charAt(i));
                        i++;
                    } else if (ch == '"') break;
                }
                int k = i;
                while (k < src.length() && Character.isWhitespace(src.charAt(k))) k++;
                runs.add(new Run(start, out.length(), k < src.length() && src.charAt(k) == ':' ? Kind.JSON_KEY : Kind.STRING));
            } else if ((c == 't' && src.startsWith("true", i)) || (c == 'f' && src.startsWith("false", i))
                    || (c == 'n' && src.startsWith("null", i))) {
                int len = c == 't' ? 4 : c == 'f' ? 5 : 4;
                int start = out.length();
                out.append(src, i, i + len);
                runs.add(new Run(start, out.length(), Kind.JSON_LITERAL));
                i += len;
            } else if (c == '{' || c == '}' || c == '[' || c == ']' || c == ':' || c == ',') {
                int start = out.length();
                out.append(c);
                Kind kind;
                switch (c) {
                    case '{': kind = Kind.JSON_LBRACE; break;
                    case '}': kind = Kind.JSON_RBRACE; break;
                    case '[': kind = Kind.JSON_LBRACKET; break;
                    case ']': kind = Kind.JSON_RBRACKET; break;
                    case ':': kind = Kind.JSON_COLON; break;
                    default: kind = Kind.JSON_COMMA; break;
                }
                runs.add(new Run(start, out.length(), kind));
                i++;
            } else if (Character.isDigit(c) || c == '-' && i + 1 < src.length() && Character.isDigit(src.charAt(i + 1))) {
                int start = out.length();
                out.append(c);
                i++;
                while (i < src.length()
                        && (Character.isDigit(src.charAt(i)) || src.charAt(i) == '.' || src.charAt(i) == 'e'
                                || src.charAt(i) == 'E' || src.charAt(i) == '+' || src.charAt(i) == '-')) {
                    out.append(src.charAt(i));
                    i++;
                }
                runs.add(new Run(start, out.length(), Kind.NUMBER));
            } else {
                out.append(c);
                i++;
            }
        }
        return new RichText(out.toString(), runs);
    }

    static int jsonSpanEnd(String src, int from) {
        if (from >= src.length()) return from;
        char open = src.charAt(from);
        if (open != '{' && open != '[') return from;
        char close = open == '{' ? '}' : ']';
        int depth = 0;
        boolean inString = false;
        for (int i = from; i < src.length(); i++) {
            char c = src.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                    continue;
                }
                if (c == '"') inString = false;
                continue;
            }
            if (c == '"') {
                inString = true;
                continue;
            }
            if (c == open) depth++;
            else if (c == close) {
                depth--;
                if (depth == 0) return i + 1;
            }
        }
        return src.length();
    }
}
