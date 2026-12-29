package com.thinkoff.tensorfold;

import java.util.Arrays;
import java.util.Collections;

public class GmailCoreTest {
    static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    public static void main(String[] a) {
        check(GmailCore.SCOPE.endsWith("/gmail.readonly"), "read-only scope only");
        check(GmailCore.handles("gmail_search") && GmailCore.handles("gmail_read") && !GmailCore.handles("web_search"), "handles");
        check(GmailCore.query("  ").equals("in:inbox") && GmailCore.query(null).equals("in:inbox"), "empty query is the inbox");
        check(GmailCore.query("x".repeat(300)).length() == 200, "query cut to 200");
        check("18c2f3a9b".equals(GmailCore.id(" 18c2f3a9b ")), "id trimmed");
        check("18c2f3".equals(GmailCore.id("18c2/../f3")), "id: letters and digits only");
        check(GmailCore.id("  ") == null && GmailCore.id(null) == null, "no id");
        check(GmailCore.decodeBody("SGVsbG8sIHfDtnJsZCE").equals("Hello, wörld!"), "base64url without padding");
        check(GmailCore.decodeBody("P_8-").length() > 0, "base64url - and _");
        check(GmailCore.decodeBody("!!!") == null, "bad base64");
        String html = "<html><head><style>p{}</style></head><body><p>Hi &amp; welcome</p><br>Line<script>x()</script></body></html>";
        String plain = GmailCore.compactMultiline(GmailCore.stripHtml(html), 100);
        check(plain.equals("Hi & welcome\n\nLine"), "html to text: " + plain);
        String pre = GmailCore.unescapeHtml("Your trip&nbsp;&#847;&zwnj;&nbsp;&#847;&zwnj; it&#8217;s &#x2013; &rsquo;ok&hellip; &amp;co &bogus;");
        check(GmailCore.compact(pre, 100).equals("Your trip it\u2019s \u2013 \u2019ok\u2026 &co &bogus;"), "entities and padding: " + pre);
        String letters = GmailCore.unescapeHtml("3. M&auml;rz &Auml;rger G&uuml;ltig &Ouml;l &szlig; kes&auml;kuuta &Aring;bo caf&eacute; &Agrave; &yuml; &ETH; &eth; Citro&euml;n &oelig;uvre &Scaron; 2&times;3");
        check(letters.equals("3. M\u00e4rz \u00c4rger G\u00fcltig \u00d6l \u00df kes\u00e4kuuta \u00c5bo caf\u00e9 \u00c0 \u00ff \u00d0 \u00f0 Citro\u00ebn \u0153uvre \u0160 2\u00d73"), "letters by name: " + letters);
        String head = GmailCore.compact(GmailCore.stripHtml("<!-- hidden --><head><title>T</title></head><b>Flight</b> AY123"), 100);
        check(head.equals("Flight AY123"), "comment, head and title dropped: " + head);
        check(GmailCore.looksLikeHtml("<!DOCTYPE html><html><body>x</body></html>"), "doctype is html");
        check(GmailCore.looksLikeHtml("<p>a</p><p>b</p><p>c</p>"), "six tags is html");
        check(!GmailCore.looksLikeHtml("Price < 5 and a > b, see <https://x.y>"), "plain text with angle brackets");
        check(GmailCore.compact("a  b\n c", 10).equals("a b c"), "compact");
        check(GmailCore.compact("abcdefghijk", 5).equals("abcd…"), "compact cut");
        check(GmailCore.compactMultiline("a\n\n\n\nb", 50).equals("a\n\nb"), "one blank line kept");
        check(GmailCore.formatSearch("x", Collections.emptyList()).equals("No Gmail messages matched \"x\"."), "no results");
        String s = GmailCore.formatSearch("is:unread", Arrays.asList(new GmailCore.Summary("abc", "Ann <a@b.c>", "Hi", "Fri", "snip")));
        check(s.startsWith("Gmail search \"is:unread\" (1 results):\n1. [id=abc] From: Ann <a@b.c> | Subject: Hi | Date: Fri\n   Snippet: snip"), "search text as iPhone");
        check(s.endsWith("Call gmail_read with an id to read the full email body."), "search tells how to read");
        String d = GmailCore.formatDetail(new GmailCore.Detail("abc", "Ann", "", "Hi", "Fri", "Body"));
        check(d.equals("Email [id=abc]\nFrom: Ann\nDate: Fri\nSubject: Hi\n\nBody"), "detail without To");
        check(GmailCore.TOOL_LINES.contains("gmail_search: query") && GmailCore.TOOL_LINES.contains("gmail_read: id"), "tool lines");
        // "My next flight": the email naming the nearest day ahead, not the newest email (as the iPhone test).
        java.util.TimeZone berlin = java.util.TimeZone.getTimeZone("Europe/Berlin");
        java.util.Calendar cal = java.util.Calendar.getInstance(berlin);
        cal.clear();
        cal.set(2026, java.util.Calendar.DECEMBER, 20, 12, 0);
        java.util.Date now = cal.getTime();
        java.util.List<GmailCore.Summary> found = java.util.Arrays.asList(
                new GmailCore.Summary("a3", "Example Air <air@example.invalid>", "Your trip to Lisbon", "Sat, 19 Dec 2026 09:12:00 +0100", "Thank you for booking."),
                new GmailCore.Summary("a2", "Example Air <air@example.invalid>", "Booking confirmed", "Mon, 14 Dec 2026 18:40:00 +0100", "Thank you for booking."));
        java.util.List<String> bodies = java.util.Arrays.asList(
                "Dear guest,\nFlight LF731 Berlin to Lisbon departs Saturday 9 January 2027 at 07:05.",
                "Dear guest,\nFlight LF402 departs Tuesday 22 December 2026 at 14:30 from Berlin and arrives 17:25 in Helsinki.");
        String next = GmailCore.formatNext("flight", found, bodies, now, berlin);
        check(next != null && next.contains("[id=a2]") && next.contains("LF402") && !next.contains("LF731"), "nearest email " + next);
        check(next.contains("today, Sunday 20 December 2026") && next.contains("It names Tuesday 22 December 2026."), "nearest days " + next);
        String german = GmailCore.formatNext("flight", found, java.util.Arrays.asList(
                GmailCore.stripHtml("<p>Ihr Flug LF402 geht am 3. M&auml;rz 2027.</p>"), GmailCore.stripHtml("<p>Ihr Flug LF731 geht am 20. April 2027.</p>")), now, berlin);
        check(german != null && german.contains("[id=a3]") && german.contains("3 March 2027") && german.contains("M\u00e4rz"), "a month written with a letter name " + german);
        check(GmailCore.formatNext("flight", found, java.util.Arrays.asList("", ""), now, berlin) == null, "no day ahead");
        check(GmailCore.headerDate("Mon, 14 Dec 2026 18:40:00 +0100 (CET)") != null, "header date");
        System.out.println("GmailCoreTest: " + n + " checks passed");
    }
}
