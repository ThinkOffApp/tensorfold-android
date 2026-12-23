package com.thinkoff.tensorfold;

import java.util.List;

/** Sketch: which lines ask for a picture, and how a reply's strokes are read, partly written or not. */
public class SketchTest {
    static int checks = 0;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    static void ask(String line, String what) {
        String got = Sketch.subject(line);
        check(what == null ? got == null : what.equals(got), "\"" + line + "\" -> " + got + ", wanted " + what);
    }

    public static void main(String[] a) {
        ask("draw a whale", "a whale");
        ask("Draw a whale.", "a whale");
        ask("please draw me a cat", "a cat");
        ask("Can you sketch a house with a red roof?", "a house with a red roof");
        ask("could you please doodle a rocket", "a rocket");
        ask("draw my dog please", "my dog");
        ask("illustrate a sunset over the sea", "a sunset over the sea");
        ask("draw up a plan for Monday", null);
        ask("draw a conclusion from this", null);
        ask("draw attention to the risks", null);
        ask("what should I draw", null);
        ask("how do I draw a whale", null);
        ask("tell me about drawing", null);
        ask("In Chrome: draw a whale", "a whale");
        ask("In WhatsApp, sketch a cat", "a cat");
        ask("In Chrome: open the menu", null);
        ask("Hey, can you draw me a whale?", "a whale");
        ask("hi, please draw a cat", "a cat");
        ask("draw in blue a whale", "a whale in blue");
        ask("draw in Sketchbook", null);
        ask("Draw please", "something");
        ask("draw something", "something");
        ask("Drawa whale", "a whale");
        ask("Sketchan owl", "an owl");
        ask("draw", null);
        ask("", null);
        ask(null, null);

        List<int[]> r = Sketch.parse("{\"draw\":[[0,3,10,10,50,20,90,10],[1,2,20,80,50,90,80,80,20,80]]}");
        check(r.size() == 2, "two strokes: " + r.size());
        check(r.get(0)[0] == 0 && r.get(0)[1] == 3 && r.get(0).length == 8, "first stroke as written");
        check(r.get(1).length == 10, "second stroke: 4 points");

        // Partly written: only whole strokes count.
        check(Sketch.parse("{\"draw\":[[0,3,10,10,50,20,90,10],[1,2,20,8").size() == 1, "half a stroke is left out");
        check(Sketch.parse("{\"draw\":[[0,3,10,1").isEmpty(), "nothing whole yet");
        check(Sketch.parse("thinking...").isEmpty(), "no drawing at all");
        check(Sketch.parse(null).isEmpty(), "null reply");

        // Talk around the JSON, a code fence, spaces and line breaks.
        r = Sketch.parse("Here you go:\n```json\n{ \"draw\": [\n [4, 2, 5, 5, 95, 5],\n [5,1,5,95,95,95]\n] }\n```");
        check(r.size() == 2, "fenced, spaced: " + r.size());

        // Another field's lists are no drawing; a bare list of strokes is.
        check(Sketch.parse("{\"points\":[[0,3,10,10,50,20]]}").isEmpty(), "a points field is not drawn");
        check(Sketch.parse("[[0,3,10,10,50,20],[1,2,5,5,9,9]]").size() == 2, "a bare list of strokes");
        check(Sketch.parse("```json\n[[0,3,10,10,50,20]]\n```").size() == 1, "a bare list in a fence");
        check(Sketch.parse("The answer is [[1,2]] and [[0,3,10,10,50,20]]").isEmpty(), "lists inside talk are not drawn");

        // Out of range: clamped, not dropped. Decimals rounded.
        r = Sketch.parse("{\"draw\":[[9,12,-5,150,50.6,50.4]]}");
        check(r.size() == 1 && r.get(0)[0] == 7 && r.get(0)[1] == 8, "colour and width clamped");
        check(r.get(0)[2] == 0 && r.get(0)[3] == 100 && r.get(0)[4] == 51 && r.get(0)[5] == 50, "points clamped and rounded");

        // Too short or odd rows: a one-point row is skipped, an odd last number dropped.
        r = Sketch.parse("{\"draw\":[[0,2,10,10],[0,2,10,10,20,20,30]]}");
        check(r.size() == 1 && r.get(0).length == 6, "one-point row skipped, odd number dropped");

        // Limits: at most 64 strokes.
        StringBuilder many = new StringBuilder("{\"draw\":[");
        for (int i = 0; i < 80; i++) many.append(i > 0 ? "," : "").append("[0,1,1,1,2,2]");
        check(Sketch.parse(many + "]}").size() == Sketch.MAX_STROKES, "64 strokes at most");

        // The page: every stroke a path, new ones animated, no model text in it.
        r = Sketch.parse("{\"draw\":[[0,3,10,10,50,20,90,10],[1,2,20,80,50,90,80,80,20,80]]}");
        String page = Sketch.page(r, 1);
        check(page.split("<path ", -1).length - 1 == 2, "two paths");
        check(page.split("class=\"new\"", -1).length - 1 == 1, "one new stroke");
        check(page.contains("#ff3fc8") && page.contains("#1b1230"), "the strokes' colours");
        check(!page.replace("http://www.w3.org/2000/svg", "").contains("http"), "nothing from the network");
        check(Sketch.parse("{\"draw\":[],\"points\":[[0,2,10,10,30,30]]}").isEmpty(), "an empty draw field draws nothing");
        check(Sketch.parse("{\"action\":\"draw\",\"points\":[[0,2,10,10,30,30]]}").isEmpty(), "draw as a value is no drawing");
        check(Sketch.parse("{\"draw\" : [ [0,2,10,10,30,30] ]}").size() == 1, "spaces around the colon");
        String d = Sketch.path(r.get(1));
        check(d.startsWith("M20.0 80.0 C") && d.endsWith("20.0 80.0"), "closed stroke starts and ends at its first point: " + d);

        check(Sketch.done("a whale", 12).contains("12 strokes"), "done line");
        check(Sketch.done("a whale", 0).startsWith("⚠️"), "no strokes said plainly");
        check(Sketch.stopped("a whale", 3).contains("Stopped"), "stopped line");
        String js = Sketch.addJs(Sketch.parse("{\"draw\":[[5,3,10,10,50,20],[9,2,5,5,9,9]]}"));
        check(js.startsWith("window.sk?sk([[\"M") && js.endsWith("]):null") && js.contains("#2f6fd6") && !js.contains("<"), "strokes added by script: " + js);
        for (String c : new String[]{"make it blue", "add a sun", "Now make him bigger", "colour the roof red", "draw it again", "OK, give it a hat"})
            check(Sketch.isChange(c), "a change: " + c);
        for (String c : new String[]{"That's wonderful", "thanks", "what is a whale", "open Chrome", "make a game", "add milk to my shopping list", "put on some music",
                "change the subject", "remove the alarm", "make it louder please on my phone", "add a reminder for 5"})
            check(!Sketch.isChange(c), "no change: " + c);
        check(Sketch.progress("a whale", 1).endsWith("1 stroke"), "one stroke");

                // A model stuck in a loop is stopped (MiniCPM, 19 Dec 2026).
        String line = "[0,3,10,10,90,90]";
        String looped = "{\"draw\":[" + line + "," + line + "," + line;
        check(Sketch.looping(looped, Sketch.parse(looped + "]}")), "the same line three times is a loop");
        String fine = "{\"draw\":[[0,3,10,10,90,90],[1,2,20,20,30,30],[2,2,40,40,50,50]";
        check(!Sketch.looping(fine, Sketch.parse(fine + "]}")), "three different lines are no loop");
        StringBuilder endless = new StringBuilder("{\"draw\":[[0,3");
        for (int k = 0; k < 70; k++) endless.append(",10,10");
        check(Sketch.looping(endless.toString(), Sketch.parse(endless.toString())), "a line that never ends is a loop");
        StringBuilder longOk = new StringBuilder("{\"draw\":[[0,3");
        for (int k = 0; k < 20; k++) longOk.append(",").append(k + 10).append(",").append(k + 20);
        check(!Sketch.looping(longOk.toString(), Sketch.parse(longOk.toString())), "a long curve being written is no loop");
        StringBuilder full = new StringBuilder("{\"draw\":[");
        for (int k = 0; k < Sketch.MAX_STROKES; k++) full.append(k == 0 ? "" : ",").append("[0,2,").append(k % 90 + 5).append(",5,").append(k % 90 + 5).append(",95]");
        check(Sketch.looping(full.toString(), Sketch.parse(full + "]}")), "a full drawing stops");

        // Strokes the model sends unasked are a drawing, not words to read out.
        check(Sketch.looksLikeDrawing("{\"draw\":[[0,3,10"), "draw field");
        check(Sketch.looksLikeDrawing("```json\n[[0,3,10,10"), "bare list in a code block");
        check(Sketch.looksLikeDrawing("[ [0,3"), "bare list");
        check(!Sketch.looksLikeDrawing("Here are whiskers [1]"), "a footnote is no drawing");
        check(!Sketch.looksLikeDrawing("The cat has [2] whiskers"), "words are no drawing");
        check(!Sketch.looksLikeDrawing(null), "null");

        check(Sketch.noStrokes(601, new java.util.ArrayList<>()), "600 tokens and nothing drawn stops");
        check(!Sketch.noStrokes(300, new java.util.ArrayList<>()), "300 tokens without strokes goes on");
        check(!Sketch.noStrokes(5000, Sketch.parse("{\"draw\":[[0,3,10,10,90,90]]}")), "a drawing with strokes is not stopped by this");

        // LFM3-1.7B: strokes one list deeper, with // comments, then chatter.
        String lfm = "{\n  \"draw\": [\n    [\n      [0, 3, 25, 60, 25, 70],   // line 2 up\n      [1, 2, 25, 45, 40, 45]\n    ],\n"
                + "    [ [2, 2, 10, 10, 20, 20] ]\n  ]\n}\n\nWait, I need to actually draw a cat [1].";
        java.util.List<int[]> lr = Sketch.parse(lfm);
        check(lr.size() == 3, "nested strokes are read: " + lr.size());
        check(lr.get(0).length == 6 && lr.get(0)[2] == 25, "a comment's numbers are not part of the stroke");
        check(Sketch.finished(lfm), "the closed list is a finished drawing");
        check(!Sketch.finished("{\"draw\":[[0,3,10,10,90,90],"), "an open list is not finished");
        check(!Sketch.finished("{\"draw\":[[0,3,10,10,90,90]   // comment without its line end"), "an open comment is not finished");

        check(Sketch.memory("a cat", 7).equals("(I drew a cat on the Canvas, 7 lines.)"), "memory line");
        check(!Sketch.memory("a cat", 7).contains("["), "no strokes in the memory");
        check(Sketch.memory("a cat", 0).startsWith("(I could not draw"), "nothing drawn");

        // MiniCPM5-15B's ladder: a head, then tiny lines one step apart down the page, then the last one again.
        StringBuilder lad = new StringBuilder("{\"draw\":[[0,3,10,60,25,45,40,60,25,75,10,60],[0,2,20,55,20,65],[0,2,30,55,30,65]");
        for (int y = 47; y >= 1; y -= 2) lad.append(",[0,2,24,").append(y).append(",26,").append(y).append("]");
        for (int k = 0; k < 5; k++) lad.append(",[0,2,24,0,26,0]");
        java.util.List<int[]> ladRaw = Sketch.parse(lad + "]}"), ladT = Sketch.tidy(ladRaw);
        check(ladT.size() == 3 + Sketch.LADDER - 1 + 1, "ladder cut to four steps, the repeated line once: " + ladT.size());
        check(Sketch.looping(null, ladRaw.subList(0, 3 + Sketch.LADDER)), "a ladder of five stops the model");
        String whisk = "{\"draw\":[[0,2,10,50,30,52],[0,2,10,55,30,55],[0,2,10,60,30,58],[0,2,70,52,90,50],[0,2,70,55,90,55],[0,2,70,58,90,60]]}";
        check(Sketch.tidy(Sketch.parse(whisk)).size() == 6, "whiskers are kept");
        java.util.List<int[]> three = Sketch.parse("{\"draw\":[[0,2,10,50,30,50],[0,2,10,55,30,55],[0,2,10,60,30,60],[0,3,5,5,9,9]]}");
        check(Sketch.tidy(three).size() == 4 && !Sketch.looping(null, three), "three parallel lines are no ladder");
        java.util.List<int[]> grow = new java.util.ArrayList<>();
        boolean prefix = true;
        for (int[] lr2 : ladRaw) { java.util.List<int[]> before = Sketch.tidy(grow); grow.add(lr2); java.util.List<int[]> after = Sketch.tidy(grow);
            for (int k = 0; k < before.size(); k++) prefix &= after.get(k) == before.get(k); }
        check(prefix, "tidy only grows as strokes stream in");

        check(Sketch.parse("{\"draw\":[[0,1,25,0,25,0,25,0],[0,3,10,10,90,90]]}").size() == 1, "a stroke on one point is dropped");
        check(Sketch.RULES.contains("Example, a fish"), "the rules carry a worked example");

        // Shapes for the small models.
        String cat = "{\"draw\":[[\"circle\",50,40,20],[\"triangle\",35,28,38,10,46,22],[\"triangle\",54,22,62,10,65,28],"
                + "[\"circle\",43,38,3],[\"circle\",57,38,3,4],[\"line\",30,45,45,47],[\"curve\",45,50,50,54,55,50],"
                + "[\"oval\",50,75,22,15],[\"rect\",10,10,5,5],[\"circle\",50]]}";
        java.util.List<int[]> sh = Sketch.parse(cat);
        check(sh.size() == 9, "nine shapes traced, the broken one skipped: " + sh.size());
        check(sh.get(0).length == 2 + 18 && sh.get(0)[2] == 70 && sh.get(0)[3] == 40, "a circle is a closed ring of points");
        check(sh.get(1)[2] == 35 && sh.get(1)[sh.get(1).length - 2] == 35, "a triangle closes");
        check(sh.get(4)[0] == 4 && sh.get(5)[1] == 2, "colour at the end, thin lines");
        check(Sketch.finished(cat) && Sketch.looksLikeDrawing(cat), "a shapes answer is a finished drawing");
        check(Sketch.rulesFor("minicpm5-2b") == Sketch.SHAPE_RULES && Sketch.rulesFor("lfm3-1.7b") == Sketch.SHAPE_RULES
                && Sketch.rulesFor("qwen4-35b-a3b") == Sketch.SHAPE_RULES, "rules by model: shapes for all");
        check(Sketch.parse(Sketch.SHAPE_RULES).size() == 4, "the rules' own example traces");

        check(Sketch.inOtherApp("draw a cat in an Instagram story") && Sketch.inOtherApp("Draw a heart on my story")
                && Sketch.inOtherApp("draw a dog in the notes app"), "drawing in another app");
        check(!Sketch.inOtherApp("draw a cat") && !Sketch.inOtherApp("draw a cat in a hat") && !Sketch.inOtherApp("draw a fish in the sea"),
                "drawing here");

        // After a drawing, the ways a tester asked for whiskers and got a page instead (19 Dec 2026), and what stays words.
        check(Sketch.isChange("Add whiskers"), "a change: Add whiskers");
        check(Sketch.isChange("Let's add whiskers"), "a change: Let's add whiskers");
        check(Sketch.isChange("Give the cat whiskers"), "a change: Give the cat whiskers");
        check(Sketch.isChange("It needs whiskers"), "a change: It needs whiskers");
        check(Sketch.isChange("Add whiskers to my cat"), "a change: Add whiskers to my cat");
        check(Sketch.isChange("Could you also add whiskers"), "a change: Could you also add whiskers");
        check(Sketch.isChange("Cool, now add whiskers"), "a change: Cool, now add whiskers");
        check(Sketch.isChange("Whiskers please"), "a change: Whiskers please");
        check(Sketch.isChange("And whiskers"), "a change: And whiskers");
        check(Sketch.isChange("Can you put whiskers on the cat"), "a change: Can you put whiskers on the cat");
        check(!Sketch.isChange("What is the capital of France?"), "no change: What is the capital of France?");
        check(!Sketch.isChange("Make a snake game"), "no change: Make a snake game");
        check(!Sketch.isChange("add milk to my shopping list"), "no change: add milk to my shopping list");
        check(!Sketch.isChange("put on some music"), "no change: put on some music");
        check(!Sketch.isChange("change the subject"), "no change: change the subject");
        check(!Sketch.isChange("Tell me a joke"), "no change: Tell me a joke");
        check(!Sketch.isChange("Okay that's a pretty special cat"), "no change: Okay that's a pretty special cat");
        check(!Sketch.isChange("And now write me a poem"), "no change: And now write me a poem");
        check(!Sketch.isChange("Also what time is it?"), "no change: Also what time is it?");
        check(!Sketch.isChange("And then?"), "no change: And then?");
        check(!Sketch.isChange("With pleasure"), "no change: With pleasure");
        check(!Sketch.isChange("Let's play a game"), "no change: Let's play a game");
        check(Sketch.isPartOnto("Draw some whiskers on it") && !Sketch.isPartOnto("Draw whiskers") && !Sketch.isPartOnto("draw a dog"), "a part onto the drawing");

        // Instagram stories (a tester's demo, 19 Dec 2026): drawn here first, then traced into the story.
        check(Sketch.toStory("draw a cat in my Instagram story") && Sketch.toStory("put it in my story")
                && Sketch.toStory("Draw it in Instagram") && !Sketch.toStory("draw a cat") && !Sketch.toStory("draw a dog in the notes app"),
                "story or not");
        check(Sketch.thisOne("draw it in my Instagram story") && Sketch.thisOne("Put the cat in my story")
                && Sketch.thisOne("now draw that in Instagram") && !Sketch.thisOne("draw a cat in my Instagram story"), "this drawing");
        check("a cat".equals(Sketch.withoutPlace("a cat in my Instagram story")) && "a dog".equals(Sketch.withoutPlace("a dog on Insta"))
                && "a fish in the sea".equals(Sketch.withoutPlace("a fish in the sea")), "place left out: " + Sketch.withoutPlace("a cat in my Instagram story"));
        check("a cat".equals(Sketch.withoutPlace(Sketch.subject("draw a cat in my Instagram story"))), "subject: " + Sketch.subject("draw a cat in my Instagram story"));
        java.util.List<String> post = java.util.Arrays.asList("POST", "STORY", "REEL", "Next");
        java.util.List<String> cam = java.util.Arrays.asList("Create Mode button", "Shutter", "STORY", "POST");
        java.util.List<String> create = java.util.Arrays.asList("Create Mode button", "Tap to type", "Shutter", "STORY", "POST");
        java.util.List<String> editor = java.util.Arrays.asList("Show more tools", "Your story", "Close Friends");
        java.util.List<String> tools = java.util.Arrays.asList("Draw", "Text", "Stickers", "Show fewer tools");
        java.util.List<String> pen = java.util.Arrays.asList("Done", "");
        check("STORY".equals(StoryPath.next(post, false)) && "Create Mode button".equals(StoryPath.next(cam, false))
                && "Shutter".equals(StoryPath.next(create, false)) && "Show more tools".equals(StoryPath.next(editor, false))
                && "Draw".equals(StoryPath.next(tools, false)) && StoryPath.PEN_ON.equals(StoryPath.next(pen, true))
                && StoryPath.next(pen, false) == null && StoryPath.next(java.util.Arrays.asList("Home", "Search"), false) == null,
                "the way to the pen");

        // a tester's lines on the Fold8 (19 Dec 2026): a change after thanks, or inside a longer line.
        check(Sketch.isChange("Thanks can you add some whiskers please") && Sketch.isChange("Thank you! Now add whiskers")
                && Sketch.isChange("That's great, can you make it blue") && Sketch.isChange("Lovely, add a hat"), "changes after other words");
        check(!Sketch.isChange("Thanks, can you add a game") && !Sketch.isChange("what can you add to it?")
                && !Sketch.isChange("thanks") && !Sketch.isChange("There are"), "no change: " );
        check(Sketch.rulesFor("qwen4").equals(Sketch.rulesFor("minicpm5-15b")), "shapes for every model");

        // a tester filming (19 Dec 2026): "post" and "share" wording, after a drawing or with it.
        check(Sketch.toStory("Post it to my Instagram story") && Sketch.thisOne("Post it to my Instagram story")
                && Sketch.thisOne("share it on Instagram") && Sketch.thisOne("Post the cat as an Instagram story")
                && Sketch.thisOne("Make it my Instagram story") && Sketch.toStory("Make it my Instagram story")
                && Sketch.thisOne("I want to post it to Instagram"), "post wording after a drawing");
        check(Sketch.toStory("Draw a cat and post it to Instagram") && !Sketch.thisOne("Draw a cat and post it to Instagram")
                && "a cat".equals(Sketch.withoutPlace(Sketch.subject("Draw a cat and post it to Instagram")))
                && "a cat".equals(Sketch.withoutPlace(Sketch.subject("draw a cat for my Instagram story"))),
                "draw then post: " + Sketch.withoutPlace(Sketch.subject("Draw a cat and post it to Instagram")));
        check(!Sketch.toStory("post a photo") && !Sketch.thisOne("make it bigger") && !Sketch.thisOne("add whiskers to it"),
                "not a story");

        System.out.println("SketchTest: " + checks + " checks passed");
    }
}
