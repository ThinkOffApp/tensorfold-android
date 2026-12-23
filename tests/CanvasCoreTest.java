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
