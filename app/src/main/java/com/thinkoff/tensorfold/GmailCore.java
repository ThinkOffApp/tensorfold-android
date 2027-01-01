package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Gmail, read-only (the gmail.readonly scope): the parts that need no Android, tested in tests/GmailCoreTest.java.
 * The same tool names, limits and model-facing text as the iPhone's GmailCore.swift, so both apps answer alike.
 * The connection itself is per build: Gmail.java (Play: Google Play services sign-in; other builds: not offered).
 */
final class GmailCore {
    private GmailCore() {}

    static final String SCOPE = "https://www.googleapis.com/auth/gmail.readonly";
    static final String API = "https://gmail.googleapis.com/gmail/v1/users/me";
    static final String REVOKE = "https://oauth2.googleapis.com/revoke";
    static final int LONGEST_QUERY = 200;
    static final int MAX_RESULTS = 5;
    static final int MAX_BODY_CHARS = 2400;

    /** The tool lines the model reads while Gmail is connected (as AgentToolsCore.systemBlock on the iPhone). */
    static final String TOOL_LINES = "\ngmail_search: query (search the user's Gmail inbox, e.g. \"from:boss\", \"is:unread\", \"flight\"; read-only)\n"
            + "gmail_read: id (read one email's full text by its id from gmail_search; read-only)";

    static boolean handles(String tool) {
        return "gmail_search".equals(tool) || "gmail_read".equals(tool);
    }

    /** An empty query looks at the inbox; a long one is cut to LONGEST_QUERY. */
    static String query(String q) {
        String t = q == null ? "" : q.trim();
        if (t.isEmpty()) return "in:inbox";
        return t.length() > LONGEST_QUERY ? t.substring(0, LONGEST_QUERY) : t;
    }

    /** A message id from gmail_search: letters and digits only (Gmail's ids are hex), at most 64. Null if none. */
    static String id(String raw) {
        if (raw == null) return null;
        String t = raw.trim().replaceAll("[^A-Za-z0-9]", "");
        if (t.isEmpty()) return null;
        return t.length() > 64 ? t.substring(0, 64) : t;
    }

    static final class Summary {
        final String id, from, subject, date, snippet;

        Summary(String id, String from, String subject, String date, String snippet) {
            this.id = id;
            this.from = from;
            this.subject = subject;
            this.date = date;
            this.snippet = snippet;
        }
    }

    static final class Detail {
        final String id, from, to, subject, date, body;

        Detail(String id, String from, String to, String subject, String date, String body) {
            this.id = id;
            this.from = from;
            this.to = to;
            this.subject = subject;
            this.date = date;
            this.body = body;
        }
    }

    static String formatSearch(String query, List<Summary> results) {
        if (results.isEmpty()) return "No Gmail messages matched \"" + query + "\".";
        StringBuilder b = new StringBuilder("Gmail search \"" + query + "\" (" + results.size() + " results):");
        int i = 1;
        for (Summary m : results) {
            b.append('\n').append(i++).append(". [id=").append(m.id).append("] From: ").append(m.from)
                    .append(" | Subject: ").append(m.subject).append(" | Date: ").append(m.date)
                    .append("\n   Snippet: ").append(m.snippet);
        }
        return b.append("\nCall gmail_read with an id to read the full email body.").toString();
    }

    /** An email's Date header ("Tue, 15 Dec 2026 09:12:03 +0100 (CET)") as a time, or null. */
    static java.util.Date headerDate(String text) {
        String plain = text == null ? "" : text.replaceAll("\\s*\\(.*\\)\\s*$", "").trim();
        for (String format : new String[]{"EEE, d MMM yyyy HH:mm:ss Z", "d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm Z"}) {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(format, java.util.Locale.US);
            f.setLenient(false);
            try {
                return f.parse(plain);
            } catch (java.text.ParseException ignored) {
            }
        }
        return null;
    }

    /**
     * "My next flight": of the emails found, the one that names the nearest day still ahead, for the model to answer
     * from, with that day and an excerpt around it. Null when no email names a day ahead. As the iPhone app does
     * (20 Dec 2026: the model alone picked a past flight out of five).
     */
    static String formatNext(String query, List<Summary> results, List<String> bodies, java.util.Date now, java.util.TimeZone tz) {
        if (results.isEmpty() || bodies.size() != results.size()) return null;
        List<String> texts = new ArrayList<>();
        List<java.util.Date> refs = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            Summary m = results.get(i);
            texts.add(m.subject + "\n" + (bodies.get(i).isEmpty() ? m.snippet : bodies.get(i)));
            java.util.Date sent = headerDate(m.date);
            refs.add(sent != null ? sent : now);
        }
        BridgesCore.Nearest pick = BridgesCore.nearestAhead(texts, refs, now, tz);
        if (pick == null) return null;
        java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("EEEE d MMMM yyyy", java.util.Locale.US);
        day.setTimeZone(tz);
        Summary m = results.get(pick.index);
        int n = results.size();
        return String.join("\n",
                "Gmail search \"" + query + "\" found " + n + (n == 1 ? " email" : " emails") + ". The app read them and compared the days written in them with today, " + day.format(now) + ".",
                "The one that names the nearest day still ahead is this email. It names " + day.format(pick.found.day) + ".",
                "[id=" + m.id + "] From: " + m.from + " | Subject: " + m.subject + " | Date sent: " + m.date,
                "From the email:",
                BridgesCore.excerpt(texts.get(pick.index), pick.found.offset),
                "Answer from this email only, in one or two short sentences: what it is and when. Do not list other emails.");
    }

    static String formatDetail(Detail m) {
        List<String> lines = new ArrayList<>();
        lines.add("Email [id=" + m.id + "]");
        lines.add("From: " + m.from);
        if (!m.to.isEmpty()) lines.add("To: " + m.to);
        lines.add("Date: " + m.date);
        lines.add("Subject: " + m.subject);
        lines.add("");
        lines.add(m.body);
        return String.join("\n", lines);
    }

    /** Gmail's base64url body data as text, or null. */
    static String decodeBody(String b64url) {
        if (b64url == null || b64url.isEmpty()) return null;
        try {
            String s = b64url.replace('-', '+').replace('_', '/');
            while (s.length() % 4 != 0) s += "=";
            return new String(java.util.Base64.getDecoder().decode(s), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** An HTML mail as plain text: no style or script, tags become spaces, line breaks kept. */
    static String stripHtml(String html) {
        String t = html.replaceAll("(?s)<!--.*?-->", " ");
        t = t.replaceAll("(?is)<(style|script|head|title)[^>]*>.*?</\\1>", " ");
        t = t.replaceAll("(?i)<br\\s*/?>|</p>|</div>|</tr>|</li>|</h[1-6]>", "\n");
        t = t.replaceAll("(?s)<[^>]+>", " ");
        return unescapeHtml(t);
    }

    private static final String[][] NAMED = {
            {"nbsp", " "}, {"lt", "<"}, {"gt", ">"}, {"quot", "\""}, {"apos", "'"}, {"rsquo", "\u2019"}, {"lsquo", "\u2018"},
            {"rdquo", "\u201d"}, {"ldquo", "\u201c"}, {"ndash", "\u2013"}, {"mdash", "\u2014"}, {"hellip", "\u2026"},
            {"euro", "\u20ac"}, {"pound", "\u00a3"}, {"copy", "\u00a9"}, {"reg", "\u00ae"}, {"trade", "\u2122"},
            {"middot", "\u00b7"}, {"bull", "\u2022"}, {"zwnj", ""}, {"zwj", ""}, {"shy", ""}, {"amp", "&"},
            {"OElig", "\u0152"}, {"oelig", "\u0153"}, {"Scaron", "\u0160"}, {"scaron", "\u0161"}, {"Yuml", "\u0178"}};

    /** HTML's names for the letters from U+00C0 to U+00FF, in that order ("M&auml;rz"). Capitals have names of their own. */
    private static final java.util.List<String> LETTERS = java.util.Arrays.asList((
            "Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml "
            + "ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig "
            + "agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml "
            + "eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml").split(" "));

    /**
     * HTML entities as text: the common named ones, the Latin letters and every numeric one (&#8217; &#x2019;), then the invisible marks
     * marketing mails pad their preview text with (U+034F, zero-width spaces and joiners, soft hyphens) are removed.
     */
    static String unescapeHtml(String t) {
        if (t == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});").matcher(t);
        StringBuffer out = new StringBuffer();   // a Matcher takes a StringBuilder only from Android 14
        while (m.find()) {
            String e = m.group(1), r = null;
            if (e.startsWith("#")) {
                try {
                    int cp = e.length() > 1 && (e.charAt(1) == 'x' || e.charAt(1) == 'X')
                            ? Integer.parseInt(e.substring(2), 16) : Integer.parseInt(e.substring(1));
                    if (Character.isValidCodePoint(cp)) r = new String(Character.toChars(cp));
                } catch (NumberFormatException ignored) { }
            } else {
                for (String[] n : NAMED) if (n[0].equals(e)) { r = n[1]; break; }
                int letter = LETTERS.indexOf(e);
                if (letter >= 0) r = String.valueOf((char) (0xC0 + letter));
            }
            m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(r == null ? m.group() : r));
        }
        m.appendTail(out);
        return out.toString().replaceAll("[\u034f\u00ad\u200b\u200c\u200d\u2060\ufeff]", "").replace('\u00a0', ' ');
    }

    /** A text/plain body that is really HTML (some senders put the HTML there too). */
    static boolean looksLikeHtml(String t) {
        if (t == null) return false;
        String head = t.length() > 2000 ? t.substring(0, 2000) : t;
        if (head.matches("(?is).*<(!doctype|html|body|table|div)[\\s>].*")) return true;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("</?[a-zA-Z][a-zA-Z0-9]*[^<>]*>").matcher(head);
        int tags = 0;
        while (m.find() && tags < 6) tags++;
        return tags >= 6;
    }

    /** One line, spaces squeezed, at most limit characters (an ellipsis marks a cut). */
    static String compact(String text, int limit) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        return t.length() <= limit ? t : t.substring(0, limit - 1) + "…";
    }

    /** Lines kept, spaces squeezed within each, at most one blank line in a row, at most limit characters. */
    static String compactMultiline(String text, int limit) {
        StringBuilder out = new StringBuilder();
        boolean blank = false;
        for (String line : (text == null ? "" : text).split("\\r?\\n")) {
            String l = line.replaceAll("[ \\t\\u00a0]+", " ").trim();
            if (l.isEmpty()) {
                if (!blank && out.length() > 0) out.append('\n');
                blank = true;
            } else {
                out.append(l).append('\n');
                blank = false;
            }
        }
        String j = out.toString().trim();
        return j.length() <= limit ? j : j.substring(0, limit - 1) + "…";
    }
}
