package com.thinkoff.tensorfold;

/** Which lines ask for a picture, and what it is to show. */
public final class ImagePromptTest {
    private static int checks = 0, failed = 0;

    private static void is(String line, String language, String want) {
        checks++;
        ImagePrompt p = ImagePrompt.parse(line);
        String got = p == null ? null : p.language + ":" + p.description;
        String expected = want == null ? null : language + ":" + want;
        if (java.util.Objects.equals(got, expected)) return;
        failed++;
        System.err.println("\"" + line + "\": " + got + ", not " + expected);
    }

    private static void en(String line, String want) { is(line, "en", want); }
    private static void fi(String line, String want) { is(line, "fi", want); }
    private static void de(String line, String want) { is(line, "de", want); }
    private static void no(String... lines) { for (String l : lines) is(l, null, null); }

    public static void main(String[] args) {
        en("draw a cat", "a cat");
        en("Draw a cat.", "a cat");
        en("Drawa whale", "a whale");
        en("draw me a cat, please!", "a cat");
        en("Please draw a red fox in the snow", "a red fox in the snow");
        en("Can you draw a cat?", "a cat");
        en("could you please paint a lighthouse at dusk?", "a lighthouse at dusk");
        en("I want you to draw a dragon", "a dragon");
        en("I\u2019d like you to paint an old harbour", "an old harbour");
        en("paint the northern lights over a lake", "the northern lights over a lake");
        en("paint a ship, oil on canvas", "a ship, oil on canvas");
        en("sketch a bicycle", "a bicycle");
        en("illustrate a story of two bears", "a story of two bears");
        en("make a picture of a cat", "a cat");
        en("Make me a picture of a cat in a hat", "a cat in a hat");
        en("generate an image of a red barn", "a red barn");
        en("Generate an image: a red barn at dawn", "a red barn at dawn");
        en("create a high quality image of a teapot", "a teapot");
        en("create a black and white photo of a train", "a black and white photo of a train");
        en("create a watercolor painting of a garden", "a watercolor painting of a garden");
        en("generate a photo of a mountain", "a photo of a mountain");
        en("design a logo for a bakery", "a logo for a bakery");
        en("I want a picture of a castle", "a castle");
        en("draw a picture of a horse", "a horse");
        en("make a picture with a dog and a ball", "a dog and a ball");
        en("generate a cat picture", "cat picture");
        en("make a sunset wallpaper", "sunset wallpaper");
        // Words that are code or data elsewhere, but things here.
        en("draw a python in a tree", "a python in a tree");
        en("draw a wizard with a star chart", "a wizard with a star chart");
        en("draw a cup of coffee on a table", "a cup of coffee on a table");
        en("draw a table with fruit on it", "a table with fruit on it");
        en("draw water lilies", "water lilies");
        en("draw one cat and two dogs", "one cat and two dogs");
        en("draw a line of ducks", null);
        en("draw an artist in front of a canvas", "an artist in front of a canvas");
        en("draw an app icon with a fox", "an app icon with a fox");
        en("draw a house plant", "a house plant");
        en("paint a room full of flowers", "a room full of flowers");

        en("draw a swift bird in rust tones", "a swift bird in rust tones");
        en("draw a data center at night", "a data center at night");
        en("draw a concept car", "a concept car");
        // A second task: the picture alone would leave it undone.
        no("draw a cat and post it to Instagram", "draw a house and write a story about it", "draw a cat and then explain it");

        // Code, Canvas and data.
        no("draw a circle with canvas", "draw a circle in Canvas", "draw a circle on a canvas", "draw a circle on the canvas",
                "make a drawing app", "make me a painting app", "create a drawing game in HTML", "draw a chart of this data in HTML", "draw a chart of this data",
                "draw a bar chart of sales per month", "draw a simple line graph", "draw a flowchart of the login", "Draw a table of the planets", "draw a cat in SVG",
                "draw a cat using python", "draw a cat with javascript", "draw a cat in ASCII", "draw a cat as ascii art", "write code to draw a cat",
                "write a function that draws a cat", "make an image gallery", "make a page with a picture of a cat", "create a website with an image of a cat",
                "draw a clock with CSS", "make a picture viewer", "draw(ctx); ctx.fill();", "draw this: ```\nfoo\n```", "draw an app", "sketch a web page for a bakery",
                "create a docker image of my app", "create an image of the disk", "make a bootable USB image", "create a mermaid diagram of the flow", "draw a diagram of these numbers");
        // Figures of speech and other work.
        no("draw a conclusion", "draw conclusions from this", "draw a card", "draw a card from the deck", "draw up a plan", "draw attention to the title", "draw a comparison between cats and dogs",
                "draw a line under it", "draw inspiration from nature", "draw blood", "sketch out a plan", "sketch an outline", "illustrate how a pump works", "illustrate your answer with an example",
                "paint the wall white", "paint my nails red", "draw it again", "draw this", "draw it in blue", "draw", "draw something", "draw me", "draw a picture", "make an image", "generate a new image", "imagine a world of peace",
                "make a list of cats", "make a plan for a picture", "generate an image caption", "make a profile picture");
        // Questions and talk about pictures; photos are the camera's, and a search shows what exists.
        no("how do I draw a cat?", "What is in this picture?", "can you draw?", "can you make pictures?", "did you draw a cat?", "who painted the Mona Lisa?", "is it hard to draw a horse?",
                "I like to draw cats", "why did you draw a dog", "describe the picture of a cat", "what does this image of a cat show", "take a picture of my dog", "take a photo", "show me a picture of a cat",
                "find an image of a barn", "tell me how to paint a wall", "the picture of a cat is nice", "don't draw a cat", "edit the picture of the cat", "send a picture of a cat to Alex", "", "   ", null);

        fi("piirrä kissa", "kissa");
        fi("Piirrä minulle punainen talo järven rannalla.", "punainen talo järven rannalla");
        fi("PIIRRÄ KISSA", "KISSA");
        fi("voitko piirtää kissan?", "kissan");
        fi("maalaa auringonlasku", "auringonlasku");
        fi("tee kuva kissasta", "kuva kissasta");
        fi("Tee minulle kuva punaisesta talosta, kiitos", "kuva punaisesta talosta");
        fi("tee kuva, jossa kissa nukkuu sohvalla", "kissa nukkuu sohvalla");
        fi("luo kuva: vanha majakka", "vanha majakka");
        fi("voitko tehdä kuvan hevosesta", "kuvan hevosesta");
        fi("generoi kuva metsästä", "kuva metsästä");
        fi("tee mulle siisti kuva autosta", "kuva autosta");
        fi("tee kissasta kuva", "kissasta kuva");
        no("piirrä kaavio näistä luvuista", "piirrä pylväskaavio", "piirrä ympyrä canvasilla", "piirrä kissa html:llä", "piirrä kissa koodilla", "tee piirustussovellus", "tee kuvagalleria",
                "miten piirrän kissan?", "mitä kuvassa on?", "ota kuva kissasta", "piirrä se uudestaan", "piirrä viiva", "tee kuva", "piirrä", "osaatko piirtää?", "tee ruokalista", "maalaa seinä");

        de("zeichne eine Katze", "eine Katze");
        de("Zeichne mir bitte einen Hund im Schnee!", "einen Hund im Schnee");
        de("mal mir ein Haus", "ein Haus");
        de("Male einen Leuchtturm", "einen Leuchtturm");
        de("Kannst du mir eine Katze zeichnen?", "eine Katze");
        de("Kannst du bitte ein Schiff malen", "ein Schiff");
        de("erstelle ein Bild von einer Katze", "Bild von einer Katze");
        de("Erstelle mir ein schönes Bild von einem Schloss, bitte", "schönes Bild von einem Schloss");
        de("mach mir ein Bild von einem Baum", "Bild von einem Baum");
        de("generiere ein Bild: ein roter Fuchs", "Bild: ein roter Fuchs");
        de("Kannst du ein Bild von einem Pferd erstellen?", "Bild von einem Pferd");
        no("zeichne ein Diagramm", "zeichne ein Balkendiagramm dieser Zahlen", "zeichne einen Kreis mit Canvas", "zeichne eine Katze in HTML", "mal sehen", "mal eine Frage", "mal was anderes", "mal ehrlich",
                "mach dir ein Bild von der Lage", "wie zeichnet man eine Katze?", "was ist auf dem Bild?", "mach ein Foto von meinem Hund", "kannst du ein Foto von mir machen", "erstelle eine Zeichen-App", "zeichne das Gespräch auf",
                "zeichne es nochmal", "erstelle ein Bild", "erstelle eine Liste", "kannst du zeichnen?", "erstelle eine Webseite mit einem Bild von einer Katze");

        StringBuilder longLine = new StringBuilder("draw a cat");
        while (longLine.length() <= ImagePrompt.MAX_LENGTH) longLine.append(" and a dog");
        long before = System.nanoTime();
        no(longLine.toString());
        String nearly = longLine.substring(0, ImagePrompt.MAX_LENGTH - 9);
        checks++;
        if (ImagePrompt.parse(nearly) == null) { failed++; System.err.println("a long description is refused"); }
        ImagePrompt.parse("make a " + new String(new char[450]).replace("\0", "a "));
        ImagePrompt.parse("tee " + new String(new char[450]).replace("\0", "a "));
        ImagePrompt.parse("erstelle " + new String(new char[450]).replace("\0", "a "));
        checks++;
        if (System.nanoTime() - before > 2_000_000_000L) { failed++; System.err.println("too slow on a long line"); }
        if (failed > 0) throw new AssertionError(failed + " of " + checks + " checks failed");
        System.out.println("ImagePromptTest: " + checks + " checks passed");
    }
}
