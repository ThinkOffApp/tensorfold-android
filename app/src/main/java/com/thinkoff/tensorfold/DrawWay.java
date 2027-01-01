package com.thinkoff.tensorfold;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Two ways to draw: the chat model with the pen on the Canvas (Sketch), or the picture model (ImagePrompt). This says which
 * one a line gets. A phone without a picture model draws with the pen, as it did before there were pictures: in 0.9 "draw a
 * cat" only asked for a download there, also on phones that can't make pictures at all. Plain Java, tested off the phone.
 */
final class DrawWay {
    private DrawWay() {}

    /** What this phone can do about pictures. */
    enum Pictures {
        /** The picture model is here and this phone can run it. */
        READY,
        /** This phone can make pictures, but the model isn't here. */
        MISSING,
        /** Android 9, too little memory or no Vulkan 1.2: the engine would fail or close, also after "Download anyway". */
        NEVER
    }

    private static final String END = "\\s*(?:,?\\s*(?:please|bitte|kiitos))?[.!?]*\\s*$";
    /** "Draw a cat with a pen", "piirrä kissa kynällä". Only at the end: "a man with a pen in his hand" is a picture. */
    private static final Pattern WITH_PEN = Pattern.compile("(?iu)[,]?\\s+(?:(?:with|using|in|by)\\s+(?:an?\\s+|the\\s+|my\\s+|your\\s+)?(?:pens?|pencil|pen strokes|a few (?:strokes|lines))"
            + "|(?:lyijy)?kynällä|mit (?:einem |dem )?(?:blei)?stift)" + END);
    /** "Draw a cat by hand", "draw a cat on the canvas": the pen, except for paint. */
    private static final Pattern BY_HAND = Pattern.compile("(?i)[,]?\\s+(?:by hand|freehand|stroke by stroke|line by line|(?:in|with|using)\\s+(?:the\\s+|a\\s+)?canvas|on\\s+(?:the|a)\\s+canvas)" + END);
    private static final Pattern PAINT = Pattern.compile("(?i)\\b(?:paint\\p{L}*|oils?|acrylics?|watercolou?rs?|brush\\p{L}*)\\b");
    /** "A man writing with a pen": the pen is in the picture. */
    private static final Pattern IN_USE = Pattern.compile("(?i)\\b(?:writ|draw|sketch|doodl|scribbl|sign|play|work|sitt|stand|pos|point|fight|danc|fenc)\\p{L}*ing\\s+(?:with|using)\\b");
    private static final String LEAD = "(?iu)^\\s*(?:(?:please|hey|hi|hello|ok(?:ay)?|so|now|then|just|can|could|would|will|you|i|want|need|to|let'?s|go|ahead|and)[,!]?\\s+){0,8}";
    /** "Sketch a cat", "doodle a cat". */
    private static final Pattern PEN_VERB = Pattern.compile(LEAD + "(?:sketch|doodle|luonnostele|skizziere)\\s");
    /** "Make a line drawing of a cat", "draw a quick sketch of a cat". A "pencil sketch" is a style of picture. */
    private static final Pattern PEN_KIND = Pattern.compile("(?i)\\b(?:line|pen|stick(?: figure)?)[- ](?:drawing|sketch|art)\\b|\\bstick (?:figure|man|person)\\b|\\bdoodle of\\b"
            + "|\\b(?:make|draw|do|create)\\s+(?:me\\s+|us\\s+)?an?\\s+(?:(?:quick|simple|rough|little|small|short)\\s+)*sketch of\\b");
    /** "Make a picture of a stick man": a picture is asked for by its name. */
    private static final Pattern PICTURE = Pattern.compile(LEAD + "(?:make|create|generate|render|produce|design|give)\\s(?:.*?\\s)??(?:picture|image|photo|photograph|pic|illustration|painting|wallpaper|poster|logo|icon)s?\\b");
    private static final Pattern OF = Pattern.compile("(?i)^(?:an?\\s+|the\\s+)?(?:[\\p{L}-]+\\s+){0,3}(?:drawing|sketch|art|doodle|picture|image)s?\\s+of\\s+(.+)$");
    /** The words of a drawing, not of a photo or an image: these get the pen when there is no picture model. */
    private static final Pattern DRAWN = Pattern.compile("(?i)(?<![\\p{L}])(?:draw(?:an?|ings?)?|sketch|doodle|illustrate|paint|piirr\\p{L}*|piirt\\p{L}*|maala\\p{L}*|luonnost\\p{L}*|zeichn\\p{L}*|mal(?:e|en|st)?|skizz\\p{L}*)(?![\\p{L}])");

    // ---- A change to the drawing on the Canvas, or a new one ----

    private static final String COLOUR = "(?:(?:light|dark|bright)\\s+)?(?:black|white|gr[ae]y|pink|orange|yellow|green|blue|red|purple|violet|brown|gold(?:en)?|silver|beige|turquoise)";
    /** "Paint it blue", "paint his hat red", "colour her". */
    private static final Pattern PAINT_IT = Pattern.compile(LEAD + "(?:paint|colou?r|draw)\\s+(?:it|him|her|them|his|its|their)\\b");
    private static final Pattern PAINT_THE = Pattern.compile(LEAD + "(?:paint|colou?r)\\s+(?:the|my|this|that)\\s+(?:\\p{L}+\\s+){1,3}?" + COLOUR + END);
    /** "Draw whiskers on it". "A cake with candles on it" is one new thing. */
    private static final Pattern ON_IT = Pattern.compile("(?i)\\b(?:on|onto|to|for|over|under|behind|next to|beside|around)\\s+(?:it|him|her|them)\\b\\s*(?:,?\\s*(?:too|please|as well))*[.!?]*\\s*$");
    private static final Pattern WHOLE = Pattern.compile("(?i)\\b(?:an?|the|two|some)\\s+(?:\\p{L}+\\s+)+?(?:with|and|holding|wearing|that has)\\s");
    private static final Pattern ON_THE = Pattern.compile("(?i)\\b(?:on|onto|to|for|in)\\s+(?:the|my|his|her|its|their|this|that)\\s+(\\p{L}+)" + END);
    private static final Pattern PART = Pattern.compile("(?i)(?:heads?|faces?|body|tail|eyes?|ears?|nose|mouth|back|belly|neck|legs?|paws?|feet|hands?|arms?|wings?|roof|walls?|door|windows?|background|sky|picture|drawing|canvas|sketch|left|right|top|bottom)");

    /** Does the line change the drawing just made ({@code before}: "a cat") rather than ask for a new one? */
    static boolean change(String line, String before) {
        if (line == null || before == null || line.length() > 140) return false;
        if (PAINT_IT.matcher(line).find() || PAINT_THE.matcher(line).find()) return true;
        if (ON_IT.matcher(line).find()) return !WHOLE.matcher(line).find();
        Matcher m = ON_THE.matcher(line);
        return m.find() && !WHOLE.matcher(line).find() && (PART.matcher(m.group(1)).matches() || has(before, m.group(1)));
    }

    /** "Paint the background blue" while a page of the person's own is open: for the page, not a drawing. */
    static boolean forPage(String line) {
        return line != null && (PAINT_IT.matcher(line).find() || PAINT_THE.matcher(line).find());
    }

    private static boolean has(String what, String word) {
        for (String w : what.toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}]+")) if (w.equals(word.toLowerCase(java.util.Locale.ROOT))) return true;
        return false;
    }

    /** Is this line for the pen? {@code before} is the drawing on the Canvas that a change would go to, or null. */
    static boolean pen(String line, Pictures pictures, String before) {
        if (line == null) return false;
        if (pictures == Pictures.NEVER || change(line, before) || PEN_VERB.matcher(line).find()) return true;
        if (PICTURE.matcher(line).find()) return false;
        return named(line) || PEN_KIND.matcher(line).find() || pictures == Pictures.MISSING && DRAWN.matcher(line).find();
    }

    /** "Make a picture of a barn": a phone that draws it with the pen says why. */
    static boolean asksPicture(String line) { return line != null && (PICTURE.matcher(line).find() || PICTURE_OF.matcher(line).find()) && !named(line); }
    private static final Pattern PICTURE_OF = Pattern.compile("(?iu)\\b(?:picture|photo|photograph|pic|image|illustration|painting)s?\\s+of\\b|(?<!\\p{L})(?:(?:valo)?kuva|(?:bild|foto)\\s+(?:von|vom))(?!\\p{L})");

    /** "With a pen", "by hand", as the way to draw and not as a part of what is drawn. */
    private static boolean named(String line) {
        if (WITH_PEN.matcher(line).find()) return !IN_USE.matcher(line).find();
        return BY_HAND.matcher(line).find() && !PAINT.matcher(line).find();
    }

    /** What the pen is to draw: without "with a pen", which is no part of the cat. Null when the line asks for no drawing. */
    static String subject(String line) {
        if (line == null) return null;
        String bare = withoutPen(line), what = Sketch.subject(bare);
        if (what == null) what = ImagePrompt.subject(bare);
        if (what == null) return null;
        Matcher of = OF.matcher(what);
        return of.matches() ? of.group(1).trim() : what;
    }

    static String withoutPen(String line) {
        return named(line) ? BY_HAND.matcher(WITH_PEN.matcher(line).replaceFirst("")).replaceFirst("") : line;
    }

    /** The same drawing with the pen, as the line that the button under a picture sends; null when the pen would not get it. */
    static String penLine(String line) {
        String what = subject(line);
        if (what == null) return null;
        String pen = "Draw " + what + " with a pen";
        return what.equals(subject(pen)) && pen(pen, Pictures.READY, null) && ImagePrompt.parse(pen) != null ? pen : null;
    }

    /** The same drawing as a picture: the person's own line where that works, in its own language. {@code what} was drawn. */
    static String pictureLine(String line, String what, String before) {
        if (line != null && !change(line, before)) {
            String bare = withoutPen(line);
            if (ImagePrompt.parse(bare) != null) return bare;
        }
        String made = "Make a picture of " + what;
        return ImagePrompt.parse(made) == null ? null : made;
    }
}
