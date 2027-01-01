package com.thinkoff.tensorfold;

import java.util.List;

/** A shared Canvas page: its file name, its footer, and the question it is named after (as the iPhone's tests). */
public final class CanvasCoreTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }

    /** Where the page is stopped when its text grows by so many characters at a time, or -1. */
    private static int loopAt(String text, int step) {
        for (int n = step; n < text.length() + step; n += step)
            if (CanvasCore.pageLoops(text.substring(0, Math.min(n, text.length())))) return Math.min(n, text.length());
        return -1;
    }

    public static void main(String[] args) {
        check(CanvasCore.shareFileName("Make fireworks I can launch by tapping.").equals("Make fireworks I can launch by.html"),
                CanvasCore.shareFileName("Make fireworks I can launch by tapping."));
        check(CanvasCore.shareFileName("A snow/globe: shake it!").equals("A snow globe shake it.html"), "punctuation");
        String plan = "Looking at the request, I need to build a round analog clock using HTML5 canvas with vanilla JavaScript, sized to the window, and working with touch events. The clock should show the current time.";
        check(CanvasCore.plansFirst(plan), "a plan instead of the page");
        check(!CanvasCore.plansFirst(plan.substring(0, 100)), "too early to tell");
        check(!CanvasCore.plansFirst(plan + "\n\n```html\n<!DOCTYPE html>"), "the page has begun");
        check(!CanvasCore.plansFirst("```html\n<!DOCTYPE html>\n<html lang=\"en\">" + " ".repeat(200)), "the page at once");
        check(CanvasCore.plansFirst("Let me think about how the ball should bounce. It needs a position, a speed and gravity, and the walls have to turn it round. Then the colours: a dark background."), "let me think");
        check(CanvasCore.plansFirst("Okay, I need to make the clock blue. The face is drawn with a gradient, so both of its colours have to change, and the hands should stay white so that they can be read."), "a plan for a change");
        check(!CanvasCore.plansFirst("The capital of Finland is Helsinki. It lies on the south coast, on the Gulf of Finland, and has about 680,000 inhabitants, which makes it the largest city of the country."), "an answer in words");
        check(!CanvasCore.plansFirst("Helsinki is lovely. I need to say that the summer is short there, but the light lasts almost all night, and people swim in the sea between the islands until late August."), "only the opening counts");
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
        plainTalk();
        // Tetris on the RedMagic, 22 Dec 2026: the list of pieces again and again.
        String pieces = "const pieces=[\n[[1,1,1,1]],\n[[2,2],[2,2]],\n[[3,3,3],[0,0,0]],\n[[0,0,3,3],[3,3,0,0]],\n];\n";
        for (int step : new int[] {1, 3, 7, 40}) {
            check(loopAt("<script>\n" + pieces.repeat(12), step) < 0, "twelve times is no loop");
            int at = loopAt("<script>\n" + pieces.repeat(60), step);
            check(at > 0 && at < 2600, "again and again is: " + at);
            check(CanvasCore.withoutLoop(("<script>\n" + pieces.repeat(60)).substring(0, at)).equals("<script>\n" + pieces.trim()), "one copy stays");
            at = loopAt("<script>\n" + "  ctx.fillRect(player.x, player.y, player.width, player.height);\n".repeat(90), step);
            check(at > 0 && at < 2600, "one line again and again is: " + at);
            // One element again and again stops too, later than other lines: a board has many equal squares.
            String input = "<input type=\"text\" maxlength=\"1\" class=\"cell\" inputmode=\"numeric\">\n";
            String square = "<div class=\"square\" onclick=\"handleSquareClick(this)\"></div>\n";
            at = loopAt("<div>\n" + square.repeat(200), step);
            check(at > 0 && at <= 6 + 90 * square.length() + 40, "one element again and again is: " + at);
            // Good pages that repeat themselves (review, 25 Dec 2026): a map, a board, the cards of a memory game.
            String row = "  [1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1],\n";
            String other = "  [1, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 1],\n";
            String button = "<button class=\"cell\" onclick=\"play(this)\" aria-label=\"empty\"></button>\n";
            String card = "<div class=\"card\" onclick=\"flip(this)\">\n  <div class=\"front\">?</div>\n  <div class=\"back\"></div>\n</div>\n";
            // Equal blocks of several lines (third review): the rows of a sudoku with a line for each cell, product cards.
            String cells = "<tr>\n" + "<td><input maxlength=\"1\"></td>\n".repeat(9) + "</tr>\n";
            String product = "<div class=\"card\">\n  <img src=\"photo.jpg\" alt=\"Product photo\">\n  <h3>Product name</h3>\n  <p>Short description of the "
                    + "product goes here, two lines long at most on a phone.</p>\n  <button onclick=\"buy()\">Buy now</button>\n</div>\n";
            String wide = "<tr>\n" + "<td class=\"cell\"></td>\n".repeat(20) + "</tr>\n";
            for (String part : new String[] {cells.repeat(9), product.repeat(12), product.repeat(16), product.repeat(24), wide.repeat(20)}) {
                String page = "```html\n<!DOCTYPE html><html><body>\n" + part + "</body></html>\n```";
                check(loopAt(page, step) < 0, "a good page of blocks: " + part.substring(0, 40) + " cut at " + loopAt(page, step));
                check(CanvasCore.withoutLoop(page).equals(page), "unchanged");
            }
            at = loopAt("<div>\n" + product.repeat(60), step);
            check(at > 0 && at <= 6 + 26 * product.length() && CanvasCore.withoutLoop(("<div>\n" + product.repeat(60)).substring(0, at)).equals("<div>\n" + product.trim()),
                    "endless cards stop, one copy stays: " + at);
            for (String part : new String[] {row.repeat(20), (row + other).repeat(10), button.repeat(9), button.repeat(25), card.repeat(12),
                    card.repeat(20), input.repeat(81), square.repeat(64), ("    " + square).repeat(64), input.trim().repeat(81), "<div class=\"square\"></div>\n".repeat(64)}) {
                String page = "```html\n<!DOCTYPE html><html><body>\n" + part + "</body></html>\n```";
                check(loopAt(page, step) < 0, "a good page: " + part.substring(0, 40));
                check(CanvasCore.withoutLoop(page).equals(page), "unchanged");
            }
        }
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
        check(CanvasCore.unfenced("```html\nOslo\n```").equals("Oslo"), "an answer in an html block");
        check(CanvasCore.unfenced("Sure:\n```HTML\nOslo\n\nNorway").equals("Sure:\nOslo\n\nNorway"), "cut, with words before");
        for (String same : new String[] {"Oslo", "```html\n<p>Oslo</p>\n```", "```html\n<!DOCTYPE html>", "```python\nprint(1)\n```", "```\nls\n```", "", "costs $1"})
            check(CanvasCore.unfenced(same).equals(same), "stays: " + same);
        check(CanvasCore.unfenced("```html\n$1 and \\2\n```").equals("$1 and \\2"), "signs stay");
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
        // The Turkish İ is two characters in lower case: pages were cut at the wrong place, or the app closed.
        String turkish = "<!DOCTYPE HTML>\n<HTML>\n<body><h1>İstanbul</h1></body>\n</HTML>";
        check(turkish.equals(CanvasCore.pickPage(turkish)) && turkish.equals(CanvasCore.pickPage("Here: " + turkish)), "İ, bare page");
        for (int i = 0; i <= turkish.length(); i++) CanvasCore.pageShown(turkish.substring(0, i), w);
        check(CanvasCore.pageShown(turkish + "\nEnjoy", ok).equals("✅ Your page is ready: 4 lines\n\nEnjoy"), "İ, words after");
        check(CanvasCore.shared(turkish).contains("</div></body>\n</HTML>"), "İ, footer before </body>");
        System.out.println("CanvasCoreTest ok");
    }

    /** With Canvas on: words for small talk and ordinary questions, a page for all that asks for one or may be about it. */
    private static void plainTalk() {
        String ball = "<!DOCTYPE html><html><body><canvas id=\"c\"></canvas><script>\nlet gravity = 0.4, score = 0;\n"
                + "function drawBall(x, y) { ctx.arc(x, y, 9, 0, 7); }\n</script></body></html>";
        // Small talk: words, also with a page on the screen.
        String[] talk = {"Hi", "Hello!", "Hey there", "Good morning", "Good night!", "I'm hungry", "I\u2019m so tired today", "I am bored.", "Never mind",
                "Never mind.", "How was your day?", "how are you", "How are you doing today?", "Hey Anna, how are you?", "Hi, how's it going?", "What's up?",
                "Thank you", "Thanks a lot!", "Thank you so much for your help", "ok thanks", "No thanks", "Sorry about that", "wow", "Nice!", "haha",
                "That's a special cat", "Okay well that's a pretty special cat", "That's really nice", "What a nice surprise", "Good job!", "I love it",
                "I love you", "See you tomorrow", "bye bye", "Who are you?", "What's your name?", "What can you do?", "Can you hear me?", "Do you speak Finnish?",
                "What time is it?", "What day is it today?", "Is it a good day?", "Is it raining?", "What's the weather like today?", "How is the weather in Helsinki?",
                "What is 17 times 23", "What's 17 * 23?", "12 + 30", "what is 15% of 80?", "How much is 3.5 times 2?", "Tell me a joke", "Tell me a short story, please",
                "I'm tired, good night", "Hello! I'm hungry. What time is it?", "\uD83D\uDE00 Hi",
                "Moi", "Hei!", "Hyvää huomenta", "Mitä kuuluu?", "Miten menee?", "Miten päiväsi meni?", "Minulla on nälkä", "Mulla on tylsää", "Olen väsynyt", "Kiitos paljon!",
                "Ei kiitos", "Unohda se", "Paljonko kello on?", "Mikä päivä tänään on?", "Kuka sinä olet?", "Onko tänään hyvä päivä?", "Kerro vitsi", "Mitä on 17 kertaa 23?", "Hyvää yötä",
                "Hallo", "Guten Morgen!", "Wie geht es dir?", "Wie geht's?", "Wie war dein Tag?", "Ich habe Hunger", "Ich bin müde", "Mir ist langweilig", "Danke schön", "Nein danke",
                "Schon gut", "Vergiss es", "Wie spät ist es?", "Wer bist du?", "Was ist 17 mal 23?", "Ist heute ein guter Tag?", "Erzähl mir einen Witz", "Gute Nacht"};
        // Ordinary questions: words, unless a page on the screen has something to do with them.
        String[] questions = {"What is the capital of France?", "what is the capital of france", "Who wrote Hamlet?", "Why is the sky blue?", "How far is the moon?",
                "How many legs does a spider have?", "When did the second world war end?", "Where is Paris?", "Which planet is the biggest?", "Do you like cats?",
                "Can dogs eat chocolate?", "Is there life on Mars?", "Does coffee keep you awake?", "Who was Napoleon?", "What does photosynthesis mean?", "How does gravity work",
                "ok, and what is the population of Finland?", "Should I bring an umbrella?", "What happens when water freezes?", "Does a penguin have knees?",
                "Mikä on Ranskan pääkaupunki?", "Kuka kirjoitti Kalevalan", "Miksi taivas on sininen?", "Missä Pariisi sijaitsee?", "Onko Marsissa elämää?",
                "Was ist die Hauptstadt von Frankreich?", "Wer schrieb Faust?", "Warum ist der Himmel blau?", "Wie hoch ist der Mount Everest?", "Gibt es Leben auf dem Mars?",
                "Mikä on maailman paras elokuva?", "Was ist ein Beispiel für ein Säugetier?", "Onko sinulla nälkä?"};
        for (String s : talk) {
            check(CanvasCore.isPlainTalk(s, null), "talk: " + s);
            check(CanvasCore.isPlainTalk(s, ball), "talk, page on screen: " + s);
        }
        for (String s : questions) check(CanvasCore.isPlainTalk(s, null), "question: " + s);
        for (String s : new String[]{"What is the capital of France?", "ok, and what is the population of Finland?", "Who wrote Hamlet?", "Do you like cats?",
                "Kuka kirjoitti Kalevalan", "Mikä on Ranskan pääkaupunki?", "Wer schrieb Faust?", "Was ist die Hauptstadt von Frankreich?"})
            check(CanvasCore.isPlainTalk(s, ball), "question, page on screen: " + s);
        // A page is asked for, or it is not plain: the page turn, with and without a page on the screen.
        String[] pages = {"Make a game", "make it blue", "Make it a game", "Add sound", "Make it harder", "Change colours", "add a score", "Add a high score, please", "Draw a cat", "draw a solar system",
                "Build Tetris", "Show me a clock", "Create a page about cats", "Animate a bouncing ball", "a bouncing ball", "Tetris", "ok tetris", "hey pong", "Hello world", "Snake with two players",
                "A chart of my sales: 3, 5, 9", "Pie chart of 30, 40 and 30", "Can you make a quiz?", "Can you do pong?", "Could you do a solar system", "How about a snake clone?", "What about pong?",
                "What if it was blue?", "Why not a dark background?", "I'm bored, make me a game", "I'm bored. Tetris!", "Hi, can you draw a dog", "How are you, can you do pong", "Thanks, now add sound",
                "That's nice, now make it a game", "That's nice but too slow", "it's too fast", "It's pretty dark", "no, blue", "bigger", "faster please", "again", "yes", "Yes please", "ok", "go on",
                "I want a timer", "I'd like a calculator", "Let's play chess", "Give me something fun to look at", "What does a black hole look like?", "Explain gravity", "Simulate an ant farm",
                "When I tap the screen a firework explodes", "where balls fall down and bounce", "What is gravity? Show it.", "What's pong? I need one.", "Is that a game?", "Is it possible to have a snake?", "Is there a way to have cats fall down?", "Do you have chess?", "Can birds fly across the screen?", "How do I make a page?",
                "The page does not run. The browser reports: x is not defined at line 3.", "fix it", "it does not work", "", "  ?!  ", "\uD83C\uDFAE", "what is <b>?", "https://example.com",
                "Tee peli", "Tee siitä sininen", "Piirrä kissa", "Lisää ääni", "Lisää pisteet", "Näytä kello", "Voitko tehdä pelin?", "Voisitko piirtää talon?", "Muuta väriä", "Entä sininen?", "Miten olisi matopeli?",
                "Haluan laskimen", "Moi, tee kello", "Mitä jos se olisi punainen?", "pomppiva pallo", "nopeammin",
                "Mach ein Spiel", "Mach es blau", "Zeichne eine Katze", "Füge Ton hinzu", "Zeig mir eine Uhr", "Kannst du Pong?", "Kannst du ein Spiel machen?", "Erstelle eine Seite über Katzen", "Wie wäre es mit Tetris?",
                "Ich möchte eine Uhr", "Hallo, bau ein Haus", "Ändere die Farbe", "wie ein Ball der springt", "was mit Dinos", "schneller", "ein springender Ball",
                // Requests in the form of a question, and the word for a game or a page at the end of a longer one.
                "Voiko pallo olla isompi?", "Voiko siihen saada ääntä?", "Voiko tausta olla musta?", "Voiko käärme liikkua nopeammin?", "Voiko vihollisia olla enemmän?", "Saako pallon punaiseksi?",
                "Saako matopelin?", "Saako tähän matopelin?", "Voiko matopelin saada?", "Onko sinulla muistipeliä?", "Onko sinulla ristinollaa?", "Onko tässä muistipeli?", "Onko mahdollista saada kello?", "Mikä on hyvä kotisivu?",
                "Was ist mit einem Kartenspiel?", "Ist ein Kartenspiel möglich?", "Gibt es ein Kartenspiel?", "Gibt es ein Memoryspiel?", "Gibt es eine Startseite?", "Was ist mit Schnee?", "Und was ist mit Dinos?", "Was ist mit Wänden?",
                "Was ist mit einem Sonnensystem?", "Wie sieht ein schwarzes Loch aus?", "Wie sehen Dinos aus?"};
        for (String s : pages) {
            check(!CanvasCore.isPlainTalk(s, null), "page: " + s);
            check(!CanvasCore.isPlainTalk(s, ball), "page, page on screen: " + s);
        }
        // Questions that may be about the page on the screen stay with it.
        for (String s : new String[]{"How do I win?", "What is the score?", "Why is it so fast?", "Why is nothing moving?", "How does it work?", "What are the controls?", "How does gravity work?",
                "Is red better?", "Where is the button?", "Do you like it?", "Can cats jump over the ball?", "Does this run on touch?", "What is the goal?", "Is there sound?", "Miksi se on nopea?", "Miten tämä toimii?",
                "Wie funktioniert das?", "Warum ist es so schnell?",
                "Can birds be added?", "Can enemies shoot?", "Can walls be brown?", "Can stars twinkle?", "Can clouds float past?", "Can balls collide?", "Can two people take turns?", "Can more birds fly?", "Can the snake be blue?",
                "Do you think walls would help?", "What's wrong?", "What is missing?", "Why are walls missing?", "How do you jump?", "How do you steer?", "How many lives are left?", "Why is jumping broken?",
                "Miten ohjataan?", "Miten voitan?", "Miksi pallo ei putoa?", "Missä käärme on?", "Miksi kaikki on mustaa?", "Onko seiniä?", "Tuleeko ääntä?", "Warum so langsam?", "Warum schwarz?", "Warum kein Schnee?", "Wie wird gelenkt?",
                "Who wrote this?", "Who wrote the text?", "Do you like blue?", "Do you like gravity?", "Do you like it better with walls?", "What is the capital of France and why are walls missing?", "Kuka keksi säännöt?", "Wer schrieb den Text?",
                // Not about the page, but no word says so: the page turn, as before.
                "Where is Paris?", "Can dogs eat chocolate?"})
            check(!CanvasCore.isPlainTalk(s, ball), "about the page: " + s);
        // Every starter for Canvas and every chip under a page makes a page.
        for (Starters.Daily d : Starters.ALL) if (d.canvas) check(!CanvasCore.isPlainTalk(d.prompt, null), "starter: " + d.prompt);
        for (Starters.Starter s : Starters.FIXED) if (s.action == Starters.Action.CANVAS) check(!CanvasCore.isPlainTalk(s.prompt, null), "starter: " + s.prompt);
        for (String s : CanvasCore.REMIXES) check(!CanvasCore.isPlainTalk(s, ball), "chip: " + s);
        // The longest message is read in no time, also one that nearly fits.
        long t0 = System.nanoTime();
        for (String s : new String[]{"so very really ".repeat(13), "what is the a b c d e ".repeat(9), "1 + ".repeat(49) + "x", "thanks so very much ".repeat(9) + "x", "ok, ".repeat(49)})
            CanvasCore.isPlainTalk(s, ball);
        check(System.nanoTime() - t0 < 1_000_000_000L, "slow");
        System.out.println("plain talk: " + talk.length + " small talk, " + questions.length + " questions, " + pages.length + " pages ok");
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
