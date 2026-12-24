package com.thinkoff.tensorfold;

import java.util.List;

/** A shared Canvas page: its file name, its footer, and the question it is named after (as the iPhone's tests). */
public final class CanvasCoreTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        check(CanvasCore.shareFileName("Make fireworks I can launch by tapping.").equals("Make fireworks I can launch by.html"),
                CanvasCore.shareFileName("Make fireworks I can launch by tapping."));
        check(CanvasCore.shareFileName("A snow/globe: shake it!").equals("A snow globe shake it.html"), "punctuation");
        check(CanvasCore.shareFileName("  ?!  ").equals("Canvas page.html"), "nothing left");
        check(CanvasCore.shareFileName("x".repeat(90)).length() <= 45, "long name");
        check(CanvasCore.shareFileName("Piirrä äänitaulu 🎹 nyt").equals("Piirrä äänitaulu nyt.html"), "letters kept, emoji out");

        String shared = CanvasCore.shared("<html><body><canvas></canvas></BODY></html>");
        check(shared.contains("Made on my phone with LocalFrontier &middot; localfrontier.app</div></BODY></html>"), shared);
        check(shared.split("localfrontier.app</div>", -1).length == 2, "one footer");
        check(CanvasCore.shared("<canvas></canvas>").endsWith("localfrontier.app</div>\n"), "no body: at the end");
        check(CanvasCore.shared("<body>a</body><body>b</body>").endsWith("b" + "<div style=\"position:fixed;left:0;right:0;"
                + "bottom:4px;text-align:center;font:11px -apple-system,system-ui,sans-serif;color:rgba(255,255,255,.6);"
                + "text-shadow:0 1px 2px #000;pointer-events:none;z-index:2147483647\">Made on my phone with "
                + "LocalFrontier &middot; localfrontier.app</div></body>"), "before the last </body>");

        check(CanvasCore.isFollowUp("Make it a game"), "remix");
        check(CanvasCore.isFollowUp("Change colours"), "remix 2");
        check(CanvasCore.isFollowUp(ChatActivityFixPrompts.RUN), "Fix it (error)");
        check(CanvasCore.isFollowUp(ChatActivityFixPrompts.CHECK), "Fix it (check)");
        check(!CanvasCore.isFollowUp("Make fireworks I can launch by tapping."), "a question");

        check(CanvasCore.pagePrompt(List.of("Make fireworks I can launch by tapping.", "Add sound",
                ChatActivityFixPrompts.RUN)).equals("Make fireworks I can launch by tapping."), "past follow-ups");
        check(CanvasCore.pagePrompt(List.of("A snow globe", "Make fireworks")).equals("Make fireworks"), "newest question");
        check(CanvasCore.pagePrompt(List.of("Add sound", "Make it harder")).equals("Make it harder"), "only follow-ups");
        check(CanvasCore.pagePrompt(List.of()).isEmpty(), "none");
        // Picking the page: the last usable block wins; drafts with stand-ins and a cut block with no script do not.
        String draft = "```html\n<!DOCTYPE html><html><body><canvas></canvas><script>\n// ... logic for launch ...\n</script></body></html>\n```";
        String good = "```html\n<!DOCTYPE html><html><body><canvas></canvas><script>go()</script></body></html>\n```";
        String cutNoScript = "```html\n<!DOCTYPE html>\n<html>\n<head>\n<style>\nhtml, body { margin:";
        String cutWithScript = "```html\n<!DOCTYPE html><html><body><script>let a = 1; draw(a);" + "\nstep();".repeat(90);
        String cutEarly = "```html\n<!DOCTYPE html><html><body><canvas id=\"c\"></canvas><script>\nconst c = document.getElementById('c');\nlet width =";
        check(CanvasCore.pickPage(draft + "\n" + cutEarly) == null && CanvasCore.onlyDrafts(draft + "\n" + cutEarly), "cut three lines in");
        check(CanvasCore.pickPage("Thinking\n" + draft + "\nbetter\n" + draft + "\nFinal:\n" + cutNoScript) == null, "only drafts");
        check(CanvasCore.onlyDrafts("Thinking\n" + draft + "\nFinal:\n" + cutNoScript), "only drafts flagged");
        check(CanvasCore.pickPage(draft + "\n" + good + "\n" + cutNoScript).contains("go()"), "last good one");
        check(CanvasCore.pickPage(good + "\nnow better:\n" + good.replace("go()", "go2()")).contains("go2()"), "last wins");
        String cut = CanvasCore.pickPage(good + "\n" + cutWithScript);
        check(cut.contains("draw(a);") && cut.endsWith("\n</script></body></html>"), cut);
        check(CanvasCore.pickPage("<!DOCTYPE html><html><body><script>x()</script></body></html>").contains("x()"), "no fence");
        check(CanvasCore.pickPage("Just words, no page.") == null && !CanvasCore.onlyDrafts("Just words."), "no page");
        check(CanvasCore.pickPage("```python\nprint(1)\n```") == null, "python is not a page");
        // Remarks get words, not a page (MiniCPM, 19 Dec 2026).
        for (String r : new String[]{"That's a special cat", "Okay well that's a pretty special cat", "wow", "Nice!",
                "haha that is funny", "it is beautiful", "Thanks", "Okay that's wonderful please take a screenshot"})
            check(CanvasCore.isRemark(r), "remark: " + r);
        for (String q : new String[]{"Make a game", "draw a dog", "That's nice, now make it a game", "Show me a clock",
                "So can you add sound", "Build Tetris", "Simulate an ant farm", "", "it is a page about cats",
                "How does gravity work"})
            check(!CanvasCore.isRemark(q), "request: " + q);
        // Tetris on the RedMagic, 22 Dec 2026: the list of pieces again and again.
        String pieces = "const pieces=[\n[[1,1,1,1]],\n[[2,2],[2,2]],\n[[3,3,3],[0,0,0]],\n[[0,0,3,3],[3,3,0,0]],\n];\n";
        check(!CanvasCore.pageLoops("<script>\n" + pieces + pieces), "twice is no loop");
        check(CanvasCore.pageLoops("<script>\n" + pieces + pieces + pieces), "three times is");
        check(!CanvasCore.pageLoops("let board=[\n" + "[0,0,0,0,0,0,0,0,0,0],\n".repeat(20)), "an empty board");
        check(!CanvasCore.pageLoops("//" + "-".repeat(900)), "a line of dashes");
        check(!CanvasCore.pageLoops(""), "empty");
        // How a page is told in the chat while it is written and after (23 Dec 2026: "Coding just prints html").
        int w = CanvasCore.WRITING;
        String head = "Here is a ball.\n\n";
        check(CanvasCore.pageShown("Just words, a < b and `code`.", w) == null, "words stay");
        check(CanvasCore.pageShown("```python\nprint(1)\n```", w) == null, "python stays");
        check(CanvasCore.pageShown("```python\nprint(1)\n```", CanvasCore.UNFINISHED) == null, "python stays, done");
        for (String half : new String[]{"`", "``", "```", "```h", "```html", "<", "<!", "<!doc", "<!DOCTYPE", "<!DOCTYPE ht", "<ht", "<html"})
            check(head.trim().equals(CanvasCore.pageShown(head + half, w)), "half mark " + half + ": " + CanvasCore.pageShown(head + half, w));
        check(CanvasCore.pageShown("```html", w).isEmpty(), "nothing yet");
        check(CanvasCore.pageShown(head + "```html\n<!DOCTYPE html>\n<style>", w).equals(head
                + "🛠 Building your page: 2 lines so far\nFirst how it looks. This can take a few minutes."), "look");
        check(CanvasCore.pageShown(head + "```html\n<!DOCTYPE html>\n<style></style>\n<script>\nlet a", w).equals(head
                + "🛠 Building your page: 4 lines so far\nNow how it works."), "script");
        check(CanvasCore.pageShown(head + "<!DOCTYPE html>\n<html>", w).startsWith(head + "🛠 Building your page: 2 lines"), "no fence");
        check(CanvasCore.pageShown(head + "```\n<html>\n<canvas>", w).startsWith(head + "🛠 Building your page: 2 lines"), "fence without a name");
        String whole = head + "```html\n<html>\n<body></body>\n</html>\n```\nTap to bounce.";
        check(CanvasCore.pageShown(whole, CanvasCore.READY).equals(head + "✅ Your page is ready: 3 lines\n\nTap to bounce."), "ready");
        check(CanvasCore.pageShown(whole, w).equals(head + "🛠 Your page is written: 3 lines\n\nTap to bounce."), "written");
        check(CanvasCore.pageShown(head + "```html\n<html>", CanvasCore.UNFINISHED).equals(head + "⚠️ The page isn't finished: 1 line"), "cut");
        check(CanvasCore.pageShown("<html>\n<body>x</body></html>\nEnjoy", CanvasCore.READY).equals("✅ Your page is ready: 2 lines\n\nEnjoy"), "bare, words after");
        // Drafts before the page: only the last one counts, none of their code shows.
        String drafts = "Plan:\n```html\n<html>\n// ...\n</html>\n```\nBetter:\n```html\n<html>\n<script>\ngo()";
        check(CanvasCore.pageShown(drafts, w).startsWith("Plan:\n\nBetter:\n\n🛠 Building your page: 3 lines so far\nNow"), "drafts: " + CanvasCore.pageShown(drafts, w));
        // At no point of the writing does code reach the chat, with a fence, with a nameless one and without.
        for (String all : new String[]{whole, whole.replace("```html", "```"), head + "<!DOCTYPE html>\n<html>\n<body></body>\n</html>\nTap."})
            for (int i = 0; i <= all.length(); i++) {
                String part = all.substring(0, i), s = CanvasCore.pageShown(part, w), seen = s == null ? part : s;
                check(!seen.contains("<") && !seen.contains("`"), "code seen at " + i + ": " + seen);
            }
        // The review's cases, 23 Dec 2026; the same list as in the iPhone's CanvasCoreTests.
        int ok = CanvasCore.READY, no = CanvasCore.UNFINISHED;
        String page = "<!DOCTYPE html>\n<html>\n<body><script>\ngo()\n</script></body>\n</html>";
        String cutPage = "Here:\n```html\n<!DOCTYPE html>\n<html><body><script>\n" + "step();\n".repeat(90) + "function dr";
        check(CanvasCore.pickPage(cutPage) != null && CanvasCore.pageShown(cutPage, ok).equals("Here:\n\n⚠️ The page isn't finished: 93 lines"), "cut in its script: " + CanvasCore.pageShown(cutPage, ok));
        for (String fence : new String[]{"```html index.html\n", "```html:index.html\n", "```HTML\n", "```html\r\n"})
            check(CanvasCore.pageShown("Hi\n" + fence + page + "\n```", ok).equals("Hi\n\n✅ Your page is ready: 6 lines"), "fence " + fence);
        check(CanvasCore.pageShown("Hi\n```html\n" + page + "\n```\nTo change it, edit this:\n```html\n<b>x</b>\n```\nEnjoy.", ok)
                .equals("Hi\n\n✅ Your page is ready: 6 lines\n\nTo change it, edit this:\n```html\n<b>x</b>\n```\nEnjoy."), "a small example after the page");
        check(CanvasCore.pageShown("Use a button:\n```html\n<button>Go</button>\n```\nThat is all.", no) == null, "an example is an answer");
        check(CanvasCore.pageShown("The main tags are:\n<html> is the root.\n<head> holds the title.\n<body> is what you see.", no) == null, "tags in words");
        check(CanvasCore.pageShown("The main tags are:\n<html> is the root.\n<head>", w) == null, "tags in words, writing");
        check(CanvasCore.pageShown("<!DOCTYPE html> says it is HTML5.", no) == null, "doctype in words");
        check(CanvasCore.pageShown("Here it is:\n<!DOCTYPE html>\n<html><body>", no).equals("Here it is:\n\n⚠️ The page isn't finished: 2 lines"), "stopped early, no fence");
        check(CanvasCore.pageShown("Here it is:\n" + page + "\n```", ok).equals("Here it is:\n\n✅ Your page is ready: 6 lines"), "a stray fence");
        check(CanvasCore.pageShown("Here it is:\n" + page + "\n```css\na{}\n```", ok).equals("Here it is:\n\n✅ Your page is ready: 6 lines\n\n```css\na{}\n```"), "css behind it");
        check(CanvasCore.pageShown("```python\nx\n```\n" + page, ok).equals("```python\nx\n```\n\n✅ Your page is ready: 6 lines"), "python before it");
        check(CanvasCore.pageShown("A ball.\n```html\n" + page, ok).equals("A ball.\n\n✅ Your page is ready: 6 lines"), "whole, fence not closed");
        check(CanvasCore.pageShown("```html\n<canvas id=c></canvas>\n<script>go()</script>\n```", ok).equals("✅ Your page is ready: 2 lines"), "a page without html and body");
        String two = "First a draft.\n```html\n<html>\n<body>DRAFT</body>\n</html>\n```\nNow the real one:\n```html\n" + page + "\n```\nDone.";
        check(CanvasCore.pageShown(two, ok).equals("First a draft.\n\nNow the real one:\n\n✅ Your page is ready: 6 lines\n\nDone."), "draft, then page");
        for (int i = 0; i <= two.length(); i++) {
            String part = two.substring(0, i), t = CanvasCore.pageShown(part, w), seen = t == null ? part : t;
            check(!seen.contains("<") && !seen.contains("`"), "draft's code seen at " + i + ": " + seen);
        }
        String big = "```html\n<!DOCTYPE html>\n<html><body><script>\n" + "ctx.fillRect(x, y, 10, 10);\n".repeat(400);
        long t0 = System.nanoTime();
        for (int i = 0; i < 200; i++) CanvasCore.pageShown(big, w);
        check((System.nanoTime() - t0) / 200 < 20_000_000L, "slow");
        check(CanvasCore.pageNote("hello").isEmpty() && CanvasCore.pageNote(head + "```html\n<html>\n<body>").equals("Building your page: 2 lines"), "note");
        System.out.println("CanvasCoreTest ok");
    }

    /** The starts of ChatActivity.canvasFixPrompt's two kinds of message (that class needs Android to compile). */
    private static final class ChatActivityFixPrompts {
        static final String RUN = "The page does not run. The browser reports: Uncaught ReferenceError: x is not defined"
                + " at line 3. Fix this error, check the rest of the script for the same kind of mistake, and reply "
                + "with the full corrected page.";
        static final String CHECK = "The page runs without a script error but does not draw right. A check of the page "
                + "found: arc() is called with NaN as argument 2. Find where that value comes from and fix it.";

    }
}
