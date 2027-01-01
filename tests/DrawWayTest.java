package com.thinkoff.tensorfold;

import com.thinkoff.tensorfold.DrawWay.Pictures;

/** The pen or the picture model. */
public final class DrawWayTest {
    private static int checks = 0, failed = 0;

    private static void same(Object got, Object want, String what) {
        checks++;
        if (java.util.Objects.equals(got, want)) return;
        failed++;
        System.err.println(what + ": " + got + ", not " + want);
    }

    private static void pen(String line, Pictures p, String before, boolean want) {
        same(DrawWay.pen(line, p, before), want, "\"" + line + "\" " + p + (before == null ? "" : " after " + before));
    }

    public static void main(String[] args) {
        // The picture model is here: plain words get a picture, as in 0.9.
        for (String l : new String[]{"draw a cat", "Draw a cat.", "Can you draw a cat?", "paint a lighthouse at dusk", "make a picture of a cat",
                "generate an image of a red barn", "draw a man with a pen in his hand", "make a pencil sketch of a horse", "piirrä kissa",
                "draw a cat on the moon", "paint an old harbour on canvas", "draw a pencil case", "draw a sketch artist at work", "illustrate a story of two bears",
                "paint a ship, oil on canvas", "make a watercolor of a pen"}) pen(l, Pictures.READY, null, false);
        // Asked for by name: the pen.
        for (String l : new String[]{"draw a cat with a pen", "draw a cat with pen", "Draw a cat with a pen, please.", "draw a cat with pen strokes",
                "draw a cat in pen", "draw a cat using a pencil", "draw a cat by hand", "sketch a cat", "can you sketch a cat?", "doodle a cat", "please doodle me a cat",
                "make a line drawing of a cat", "make a pen drawing of a cat", "draw a quick sketch of a cat", "draw a stick figure", "make a doodle of a cat",
                "draw a cat in canvas", "draw a cat on the canvas", "draw a cat with canvas"}) pen(l, Pictures.READY, null, true);
        // A part for the drawing on the Canvas; a new thing stays a new thing.
        pen("draw whiskers on it", Pictures.READY, "a cat", true);
        pen("draw a hat on it please", Pictures.READY, "a cat", true);
        pen("draw a friend next to her", Pictures.READY, "a cat", true);
        pen("draw whiskers on it", Pictures.READY, null, false);
        pen("draw a cat on the moon", Pictures.READY, "a dog", false);
        pen("paint a lighthouse", Pictures.READY, "a cat", false);
        // No picture model yet: a drawing is drawn, a photo needs the download.
        for (String l : new String[]{"draw a cat", "Drawa whale", "paint a lighthouse", "piirrä kissa", "voitko piirtää kissan", "zeichne ein Haus",
                "mal mir ein Haus", "draw a picture of a horse"}) pen(l, Pictures.MISSING, null, true);
        for (String l : new String[]{"make a picture of a cat", "generate a photo of a mountain", "tee kuva kissasta"}) pen(l, Pictures.MISSING, null, false);
        // Never a download that can't help.
        for (String l : new String[]{"draw a cat", "make a picture of a cat", "generate a photo of a mountain", "piirrä kissa"}) pen(l, Pictures.NEVER, null, true);

        String[][] what = {{"draw a cat with a pen", "a cat"}, {"Draw a cat with a pen, please.", "a cat"}, {"draw a cat", "a cat"}, {"draw a cat with canvas", "a cat"},
                {"sketch a bicycle", "a bicycle"}, {"make a line drawing of a cat", "a cat"}, {"draw a quick sketch of a cat", "a cat"}, {"make a picture of a cat", "a cat"},
                {"draw a man with a pen in his hand", "a man with a pen in his hand"}, {"draw a picture of a horse", "a horse"}, {"piirrä kissa", "kissa"},
                {"draw in blue a whale", "a whale in blue"}, {"draw a conclusion", null}, {"what is a pen", null}, {"draw a stick figure", "a stick figure"},
                {"generate a photo of a mountain", "a photo of a mountain"}};
        for (String[] w : what) same(DrawWay.subject(w[0]), w[1], "subject of \"" + w[0] + "\"");
        // The buttons lead to the other way, and back.
        for (String l : new String[]{"draw a cat", "Drawa whale", "make a picture of a red barn", "paint a ship", "draw a stick figure", "sketch a cat", "piirrä kissa",
                "draw a cake with candles on it", "draw a castle with a moat around it", "draw a robot in line art style", "draw a cat with a pen", "zeichne ein Haus mit einem Stift"}) {
            String pen = DrawWay.penLine(l), picture = DrawWay.pictureLine(l, DrawWay.subject(l), null);
            pen(pen, Pictures.READY, null, true);
            same(DrawWay.subject(pen), DrawWay.subject(l), pen);
            same(picture != null && ImagePrompt.parse(picture) != null, true, "picture line of \"" + l + "\": " + picture);
        }
        same(DrawWay.pictureLine("piirrä kissa kynällä", "kissa", null), "piirrä kissa", "the person's own language stays");
        same(DrawWay.pictureLine("draw whiskers on it", "a cat", "a cat"), "Make a picture of a cat", "a change has no line of its own");
        // A button that would send words to the chat is not there.
        for (String l : new String[]{"draw water", "draw money", "draw a card", "draw a bath", "draw cards on a table", "draw a conclusion"}) {
            String pen = DrawWay.penLine(l);
            same(pen == null || Sketch.subject(DrawWay.withoutPen(pen)) != null, true, "pen button of \"" + l + "\": " + pen);
        }
        // A picture asked for by its name stays a picture.
        for (String l : new String[]{"make a picture of a stick man", "generate an image of a robot in line art style", "make a picture of a cake with candles on it",
                "paint a sunset on a canvas", "paint a bowl of fruit by hand", "make an oil painting of a ship on a canvas", "draw a man writing with a pen"}) pen(l, Pictures.READY, null, false);
        for (String l : new String[]{"piirrä kissa kynällä", "luonnostele kissa", "zeichne ein Haus mit einem Stift", "skizziere ein Haus"}) pen(l, Pictures.READY, null, true);
        for (String l : new String[]{"make a drawing of a cat", "tee piirros kissasta"}) pen(l, Pictures.MISSING, null, true);
        // Changes, and new things that only look like one.
        for (String l : new String[]{"paint it blue", "paint his hat red", "paint the cat blue", "paint whiskers on it", "draw whiskers on the cat", "draw a hat on its head",
                "colour her ears pink", "paint the background blue", "draw a sun in the background"}) same(DrawWay.change(l, "a cat"), true, "change: " + l);
        for (String l : new String[]{"sketch a dog in the garden", "draw a dog on the beach with a pen", "draw a cake with candles on it", "draw a castle with a moat around it",
                "draw a cat on the moon", "paint a lighthouse", "draw a dog"}) same(DrawWay.change(l, "a cat"), false, "no change: " + l);
        same(DrawWay.change("paint it blue", null), false, "nothing to change");
        same(DrawWay.forPage("paint the background blue"), true, "page");
        same(DrawWay.forPage("paint a lighthouse"), false, "page");
        same(DrawWay.withoutPen("draw a man writing with a pen"), "draw a man writing with a pen", "kept");
        for (String l : new String[]{"make a picture of a red barn in the snow", "Can you create an image of a cat?", "generate a photo of a mountain", "I want a picture of a cat", "can I have a picture of a cat",
                "draw me an image of a cat", "tee kuva kissasta", "mach mir ein Bild von einer Katze"}) same(DrawWay.asksPicture(l), true, "asks for a picture: " + l);
        for (String l : new String[]{"draw a cat", "sketch a house", "make a picture of a cat with a pen", "paint it blue", null}) same(DrawWay.asksPicture(l), false, "no picture by its name: " + l);
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
