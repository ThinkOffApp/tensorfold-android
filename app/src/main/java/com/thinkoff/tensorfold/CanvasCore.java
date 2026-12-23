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
        int end = html.toLowerCase(java.util.Locale.ROOT).lastIndexOf("</body>");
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
            String lower = text.toLowerCase();
            int idx = lower.lastIndexOf("<!doctype html");
            if (idx < 0) idx = lower.lastIndexOf("<html");
            if (idx >= 0) {
                int end = lower.lastIndexOf("</html>");
                blocks.add(end > idx ? text.substring(idx, end + 7) : text.substring(idx));
            }
        }
        for (int i = blocks.size() - 1; i >= 0; i--) {
            String block = blocks.get(i), lower = block.toLowerCase();
            if (PLACEHOLDER.matcher(block).find()) continue;
            boolean whole = lower.contains("</html>") || lower.contains("</body>");
            // A cut-off page runs only if it got far into its script: a few lines draw nothing (S26, 14 Dec: the
            // page was cut three lines into its script after six repeated drafts).
            if (!whole && (!lower.contains("<script") || block.length() - lower.lastIndexOf("<script") < MIN_CUT_SCRIPT)) continue;
            return closeCutPage(block);
        }
        return null;
    }

    /** True when a reply has page code but no block worth running: only drafts, or a page cut off before its script. */
    static boolean onlyDrafts(String text) {
        if (text == null || pickPage(text) != null) return false;
        String lower = text.toLowerCase();
        return lower.contains("<!doctype html") || lower.contains("<html") || lower.contains("```html");
    }

    /**
     * A page cut off by the reply limit often has all of its code but not the closing tags, and a web view never runs
     * a script whose closing tag is missing: the canvas stayed black (S26, 13 Dec, a 1024-token page). Closes an open
     * script, body and html, so a page whose code is complete runs.
     */
    static String closeCutPage(String html) {
        String lower = html.toLowerCase();
        StringBuilder tail = new StringBuilder();
        if (lower.lastIndexOf("<script") > lower.lastIndexOf("</script>")) tail.append("\n</script>");
        if (lower.contains("<body") && !lower.contains("</body>")) tail.append("</body>");
        if (lower.contains("<html") && !lower.contains("</html>")) tail.append("</html>");
        return tail.length() == 0 ? html : html + tail;
    }
}
