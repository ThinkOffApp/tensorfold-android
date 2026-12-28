package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Canvas helpers shared with the iPhone app's CanvasCore: the remix chips under a reply with a page, and a page shared
 * as an .html file (its name and footer).
 */
final class CanvasCore {
    private static final java.util.regex.Pattern REMARK = java.util.regex.Pattern.compile("(?i)^\\W*(?:(?:ok(?:ay)?|well|so|oh|ah|hmm+|haha+|lol|wow|yes|yeah|no|nice|cool|great|thanks|thank you|love it|"
            + "i love|beautiful|cute|awesome|amazing|perfect|good|funny|that'?s|that is|it'?s|it is|this is|what a|so))\\b");
    private static final java.util.regex.Pattern MAKE = java.util.regex.Pattern.compile("(?i)\\b(?:make|build|create|draw|write|code|"
            + "show|simulate|animate|add|change|turn|put|give|game|page|app|chart|plot|graph|visuali[sz]e|generate|program|"
            + "explain)\\b");

    /**
     * A remark, not a request: "That's a special cat", "Okay well that's a pretty special cat". With Canvas on it is
     * answered in words, not with an HTML page (19 Dec 2026: MiniCPM answered a compliment with code). "please"
     * does not make it a request for a page: "that's wonderful please take a screenshot" got a page too.
     */
    static boolean isRemark(String prompt) {
        if (prompt == null) return false;
        String p = prompt.trim();
        if (p.isEmpty() || p.split("\\s+").length > 20) return false;
        return REMARK.matcher(p).find() && !MAKE.matcher(p).find();
    }

    private CanvasCore() {}

    /** One-tap changes offered under a reply with a page: each is sent as the next message, as if typed. */
    static final List<String> REMIXES = List.of("Make it a game", "Add sound", "Make it harder", "Change colours");

    /** The chip's small picture (the iPhone shows a symbol); the message sent is the label alone. */
    static String remixIcon(String label) {
        switch (label) {
            case "Make it a game": return "🎮";
            case "Add sound": return "🔊";
            case "Make it harder": return "🔥";
            default: return "🎨";
        }
    }

    /**
     * True for a message that changes the page before it (a remix chip, Fix it) rather than asking for a new one: a
     * shared page is named after the question that started it.
     */
    static boolean isFollowUp(String prompt) {
        return REMIXES.contains(prompt) || prompt.startsWith("The page does not run.")
                || prompt.startsWith("The page runs without a script error");
    }

    /**
     * The question behind a page, from the user's messages before the reply that made it (oldest first): the newest
     * that is not a follow-up, or the newest of all when every one is; empty when there are none.
     */
    static String pagePrompt(List<String> asked) {
        for (int i = asked.size() - 1; i >= 0; i--) if (!isFollowUp(asked.get(i))) return asked.get(i);
        return asked.isEmpty() ? "" : asked.get(asked.size() - 1);
    }

    /**
     * The text with A to Z in lower case and nothing else changed, to find tags in. A place found in it is the same place
     * in the text: toLowerCase() makes two characters of the Turkish İ, and the app closed on such a page.
     */
    static String lower(String text) {
        char[] c = text.toCharArray();
        for (int i = 0; i < c.length; i++) if (c[i] >= 'A' && c[i] <= 'Z') c[i] += 'a' - 'A';
        return new String(c);
    }

    /**
     * The shared file's name: the first words of the question ("Make fireworks I can launch by.html"), letters, digits
     * and spaces only, at most 6 words and 40 characters; "Canvas page.html" when nothing is left.
     */
    static String shareFileName(String prompt) {
        StringBuilder cleaned = new StringBuilder();
        prompt.codePoints().forEach(cp -> {
            if (Character.isLetterOrDigit(cp)) cleaned.appendCodePoint(cp); else cleaned.append(' ');
        });
        String[] words = cleaned.toString().trim().split(" +");
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < words.length && i < 6; i++) {
            if (words[i].isEmpty()) continue;
            if (name.length() > 0) name.append(' ');
            name.append(words[i]);
        }
        String n = name.toString();
        if (n.codePointCount(0, n.length()) > 40) n = n.substring(0, n.offsetByCodePoints(0, 40)).trim();
        return (n.isEmpty() ? "Canvas page" : n) + ".html";
    }

    /** The line a shared page carries at its foot. Only in the shared file; the page shown in the app has none. */
    static final String SHARE_FOOTER = "Made on my phone with LocalFrontier · localfrontier.app";

    /**
     * The page as shared: the footer line (the dot as an entity, since a page may name no character set), fixed to the
     * bottom of the screen and not taking taps, put before the last </body>, or at the end of a page without one.
     */
    static String shared(String html) {
        String footer = "<div style=\"position:fixed;left:0;right:0;bottom:4px;text-align:center;font:11px -apple-system,"
                + "system-ui,sans-serif;color:rgba(255,255,255,.6);text-shadow:0 1px 2px #000;pointer-events:none;"
                + "z-index:2147483647\">" + SHARE_FOOTER.replace("·", "&middot;") + "</div>";
        int end = lower(html).lastIndexOf("</body>");
        if (end >= 0) return html.substring(0, end) + footer + html.substring(end);
        return html + "\n" + footer + "\n";
    }

    private static final Pattern FENCE =
            Pattern.compile("```(?:html|htm)?[ \\t]*\\n?(.*?)(?:```|\\z)", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    /** A draft's stand-in for code still to write: "// ... logic for explosion and launch ...", "<!-- ... -->". */
    private static final Pattern PLACEHOLDER = Pattern.compile("(//|/\\*|<!--)\\s*(\\.\\.\\.|…)");

    /**
     * The page to run from a reply, or null. A model that thinks out loud writes drafts first and the page last, so
     * the last usable block wins (the first one used to, which ran a draft). Drafts with stand-in comments are
     * skipped, and so is a cut-off block with no script, which would only draw a black page (S26, 14 Dec: three
     * "// ..." drafts and a final page cut at the 2048-token limit).
     */
    /** Characters of script, counted from its tag, that a cut-off page needs before it is worth running. */
    static final int MIN_CUT_SCRIPT = 600;

    static String pickPage(String text) {
        if (text == null) return null;
        List<String> blocks = new ArrayList<>();
        Matcher m = FENCE.matcher(text);
        while (m.find()) {
            String block = m.group(1).trim();
            if (block.contains("<") && block.contains(">")) blocks.add(block);
        }
        if (blocks.isEmpty()) {
            String lower = lower(text);
            int idx = lower.lastIndexOf("<!doctype html");
            if (idx < 0) idx = lower.lastIndexOf("<html");
            if (idx >= 0) {
                int end = lower.lastIndexOf("</html>");
                blocks.add(end > idx ? text.substring(idx, end + 7) : text.substring(idx));
            }
        }
        for (int i = blocks.size() - 1; i >= 0; i--) {
            String block = blocks.get(i), lower = lower(block);
            if (PLACEHOLDER.matcher(block).find()) continue;
            boolean whole = lower.contains("</html>") || lower.contains("</body>");
            // A cut-off page runs only if it got far into its script: a few lines draw nothing (S26, 14 Dec: the
            // page was cut three lines into its script after six repeated drafts).
            if (!whole && (!lower.contains("<script") || block.length() - lower.lastIndexOf("<script") < MIN_CUT_SCRIPT)) continue;
            return closeCutPage(block);
        }
        return null;
    }

    /**
     * The web view has no storage (a page's data is never kept), so localStorage is null and a game that asks for its
     * high score stopped at its first line (Tetris, 22 Dec 2026). The page gets a storage in memory instead: it is
     * gone when the page is loaded again. On one line, so the page's own line numbers stay.
     */
    static final String PAGE_STORAGE = "(function(){['localStorage','sessionStorage'].forEach(function(n){"
            + "try{if(window[n])return;}catch(e){}var m={};var s={getItem:function(k){k=String(k);"
            + "return Object.prototype.hasOwnProperty.call(m,k)?m[k]:null;},setItem:function(k,v){m[String(k)]=String(v);},"
            + "removeItem:function(k){delete m[String(k)];},clear:function(){m={};},"
            + "key:function(i){var a=Object.keys(m);return i<a.length?a[i]:null;}};"
            + "Object.defineProperty(s,'length',{get:function(){return Object.keys(m).length;}});"
            + "try{Object.defineProperty(window,n,{value:s,configurable:true});}catch(e){}});})();";

    /**
     * A page that has started to repeat itself: the same block of 60 to 600 characters again and again at the end
     * (Qwen4 wrote Tetris' list of pieces until the reply limit, RedMagic, 22 Dec 2026). A good page repeats too: the
     * rows of a map, the cards of a memory game (review, 25 Dec 2026). So a loop is about 2400 characters of it, in at
     * least 6 copies, or 25 when the block is one line or whole HTML elements over several lines (the rows of a board, a
     * page of equal cards), or 90 when it is one line with an element: a sudoku has 81 equal inputs, a chess board 64
     * equal squares. A block made of a shorter repeat does not count, so the equal
     * rows of an empty board are fine.
     */
    static boolean pageLoops(String text) { return loopEnd(text) >= 0; }

    /** {@code text} with one copy of the block that loops at its end; unchanged when none does. */
    static String withoutLoop(String text) {
        int end = loopEnd(text);
        return end < 0 ? text : text.substring(0, end).trim();
    }

    /** Where the first copy of the looping block ends, with its last line whole; -1: no loop. */
    private static int loopEnd(String text) {
        int n = text.length();
        for (int p = 60; p <= 600 && 6 * p <= n; p++) {
            int from = n - p;
            while (from > 0 && text.charAt(from - 1) == text.charAt(from - 1 + p)) from--;
            if (n - from < 6 * p || n - from < 2400) continue;
            String block = text.substring(n - p);
            boolean oneLine = block.indexOf('\n') == block.lastIndexOf('\n'), element = isElement(block);
            int copies = oneLine && element ? 90 : oneLine || element ? 25 : 6;
            if (n - from < copies * p || (block + block).indexOf(block, 1) != p) continue;
            int line = text.indexOf('\n', from + p - 1);
            return line >= 0 && line < from + 2 * p ? line : from + p;
        }
        return -1;
    }

    /** The repeated block is whole HTML elements. It may begin anywhere in them, so it is read from the start of any line, or of a tag. */
    private static boolean isElement(String block) {
        char start = block.indexOf('\n') < 0 ? '<' : '\n';
        for (int i = block.indexOf(start); i >= 0; i = block.indexOf(start, i + 1)) {
            String whole = (block.substring(i) + block.substring(0, i)).trim();
            if (whole.startsWith("<") && whole.endsWith(">")) return true;
        }
        return false;
    }

    /** How a reply with a page is shown in the chat: while it is written, when it opened in Canvas, when it did not. */
    static final int WRITING = 0, READY = 1, UNFINISHED = 2;

    /** A page written without a code fence: its first tag starts a line, and no words follow that tag. */
    private static final Pattern BARE_PAGE = Pattern.compile("(?im)^[ \\t]*(?:<!doctype html[^>\\n]*>|<html(?:\\s[^>\\n]*)?>)(?=[ \\t]*(?:<|\\r?$))");
    /** The start of a code fence or of a page that is still being written: one line at the very end. */
    private static final Pattern HALF_MARK = Pattern.compile("(?i)(?:^|\\n)[ \\t]*(?:`{1,2}|```[^\\n`]*|<|<![a-z]*|<!doctype[^>\\n]*>?[ \\t]*|<h(?:t(?:ml?)?)?|<html(?:\\s[^>\\n]*)?>?[ \\t]*)\\z");
    private static final Pattern STRAY_FENCE = Pattern.compile("\\s*```[ \\t]*(?=\\r?\\n|\\z)");
    private static final Pattern PAGE_TAG = Pattern.compile("(?i)<(?:!doctype html|html|body|canvas|script|style|svg)[\\s>]");

    /** One page in a reply: the whole block, its code, and whether its fence (or its own end) was written. */
    private static final class Page {
        int start, bodyStart, bodyEnd, end;
        boolean closed;
    }

    /** The pages in a reply, in order; other code blocks are left out. */
    private static final class Pages {
        final List<Page> all = new ArrayList<>();
        /** Where a mark begins that may become a page, at the end of a reply still being written; else the reply's length. */
        int half;
    }

    private static Pages findPages(String reply, boolean writing) {
        Pages found = new Pages();
        found.half = reply.length();
        Matcher bare = BARE_PAGE.matcher(reply);
        String lower = lower(reply);
        int pos = 0;
        while (pos < reply.length()) {
            int fence = reply.indexOf("```", pos);
            Page page = new Page();
            if (bare.find(pos) && bare.start() < (fence < 0 ? reply.length() : fence)) {
                int close = lower.indexOf("</html>", bare.start());
                page.start = page.bodyStart = bare.start();
                page.closed = close >= 0;
                page.bodyEnd = page.end = pos = page.closed ? close + 7 : fence >= 0 ? fence : reply.length();
                // Finished, it must be a page and not a list of tags in words.
                String code = lower.substring(page.start, page.end);
                if (writing || page.closed || code.contains("</body>") || code.contains("<script") || code.contains("<style")
                        || code.replaceAll("\\s+", "").matches("(?s)<!doctypehtml[^>]*><html.*")) {
                    found.all.add(page);
                    // A closing fence without an opening one belongs to the page.
                    Matcher stray = STRAY_FENCE.matcher(reply).region(pos, reply.length());
                    if (stray.lookingAt()) page.end = pos = stray.end();
                }
                continue;
            }
            if (fence < 0) break;
            int line = reply.indexOf('\n', fence + 3);
            if (line < 0) break;   // the fence's own line is still being written
            String lang = lower.substring(fence + 3, line).trim().split("[^a-z0-9]", 2)[0];
            int close = reply.indexOf("```", line + 1);
            page.start = fence;
            page.bodyStart = line + 1;
            page.closed = close >= 0;
            page.bodyEnd = page.closed ? close : reply.length();
            page.end = pos = page.closed ? close + 3 : reply.length();
            boolean html = lang.equals("html") || lang.equals("htm");
            if (!html && !lang.isEmpty()) continue;
            boolean open = writing && !page.closed;
            boolean tagged = PAGE_TAG.matcher(reply).region(page.bodyStart, html ? page.bodyEnd : Math.min(page.bodyEnd, page.bodyStart + 400)).find();
            // A few lines of HTML that are no page are an answer, shown as code like any other.
            if (tagged || (html && open)) found.all.add(page);
            else if (open) {
                String begun = reply.substring(page.bodyStart, Math.min(page.bodyEnd, page.bodyStart + 80)).trim();
                if (begun.length() < 60 && (begun.isEmpty() || begun.startsWith("<"))) {
                    found.half = fence;   // a fence without a name: not known yet what it is
                    return found;
                }
            }
        }
        if (writing) {
            Matcher half = HALF_MARK.matcher(reply).region(Math.min(pos, reply.length()), reply.length());
            if (half.find()) found.half = half.start();
        }
        return found;
    }

    private static String lines(String code) {
        code = code.trim();
        int n = code.isEmpty() ? 1 : code.split("\n", -1).length;
        return n == 1 ? "1 line" : n + " lines";
    }

    /** The page has its own end, or is a closed block of a page that names no html or body. */
    private static boolean complete(String code, boolean closed) {
        String lower = lower(code);
        return lower.contains("</html>") || lower.contains("</body>") || (closed && !lower.contains("<html") && !lower.contains("<body"));
    }

    private static final Pattern NO_PAGE = Pattern.compile("(?i)```html?[ \\t]*\\r?\\n([^<]*?)\\s*(?:```|\\z)");

    /** With Canvas on, the model sometimes puts a plain answer in an html block ("html / Oslo"): shown as words. */
    static String unfenced(String reply) {
        return reply == null ? null : NO_PAGE.matcher(reply).replaceAll("$1").trim();
    }

    /**
     * The reply as the chat shows it: the page's code becomes a line or two that say how far it is, the words around it
     * stay. Null when there is no page in it (23 Dec 2026: "Nothing works. Coding just prints html", and five
     * minutes later "Ok it did work just took some time"). The same words as the iPhone's CanvasCore.shownText.
     * With READY a page that was cut off or stopped still says that it isn't finished.
     */
    static String pageShown(String reply, int state) {
        if (reply == null) return null;
        Pages pages = findPages(reply, state == WRITING);
        if (pages.all.isEmpty()) return pages.half < reply.length() ? reply.substring(0, pages.half).trim() : null;
        StringBuilder out = new StringBuilder();
        int from = 0;
        for (int i = 0; i < pages.all.size(); i++) {
            Page page = pages.all.get(i);
            add(out, reply.substring(from, page.start));
            from = page.end;
            if (i < pages.all.size() - 1) continue;   // a draft: only the last page counts
            String code = reply.substring(page.bodyStart, page.bodyEnd), count = lines(code);
            boolean complete = complete(code, page.closed);
            add(out, state == READY && complete ? "✅ Your page is ready: " + count
                    : state != WRITING ? "⚠️ The page isn't finished: " + count
                    : page.closed ? "🛠 Your page is written: " + count
                    : "🛠 Building your page: " + count + " so far\n" + (lower(code).contains("<script")
                        ? "Now how it works." : "First how it looks. This can take a few minutes."));
        }
        add(out, reply.substring(from, Math.max(from, pages.half)));
        return out.toString();
    }

    /**
     * The message for a request about a page the model no longer has in its memory: the whole page, then the request as
     * the user sent it. It may also ask for another page, so the model is told what to do in both cases.
     */
    static String changePrompt(String page, String request) {
        return "This is the page on the Canvas now:\n```html\n" + page + "\n```\n\n" + request
                + "\n\n(If this asks for a change, keep the rest of the page as it is and answer with the whole page.)";
    }

    private static void add(StringBuilder out, String words) {
        words = words.trim();
        if (!words.isEmpty()) out.append(out.length() > 0 ? "\n\n" : "").append(words);
    }

    /** The page being written, in a few words for under the face (stage.note), or "". */
    static String pageNote(String reply) {
        List<Page> all = reply == null ? new ArrayList<>() : findPages(reply, true).all;
        if (all.isEmpty()) return "";
        Page page = all.get(all.size() - 1);
        return "Building your page: " + lines(reply.substring(page.bodyStart, page.bodyEnd));
    }

    /** True when a reply has page code but no block worth running: only drafts, or a page cut off before its script. */
    static boolean onlyDrafts(String text) {
        if (text == null || pickPage(text) != null) return false;
        String lower = lower(text);
        return lower.contains("<!doctype html") || lower.contains("<html") || lower.contains("```html");
    }

    /**
     * A page cut off by the reply limit often has all of its code but not the closing tags, and a web view never runs
     * a script whose closing tag is missing: the canvas stayed black (S26, 13 Dec, a 1024-token page). Closes an open
     * script, body and html, so a page whose code is complete runs.
     */
    static String closeCutPage(String html) {
        String lower = lower(html);
        StringBuilder tail = new StringBuilder();
        if (lower.lastIndexOf("<script") > lower.lastIndexOf("</script>")) tail.append("\n</script>");
        if (lower.contains("<body") && !lower.contains("</body>")) tail.append("</body>");
        if (lower.contains("<html") && !lower.contains("</html>")) tail.append("</html>");
        return tail.length() == 0 ? html : html + tail;
    }
}
