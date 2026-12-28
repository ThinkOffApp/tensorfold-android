package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "draw a whale": the model answers with pen strokes as numbers and the Canvas draws them, stroke by stroke, as they
 * come. The stroke format, {"draw":[[colour, width, x,y, x,y, ...], ...]} on a 100 x 100 page, is the one Freedive
 * uses (github.com/LarryWg/freedive, MIT, v0.5.0); this code is our own. Pure Java, so the tests run without a phone.
 */
final class Sketch {
    private Sketch() {}

    static final int MAX_STROKES = 64, MAX_POINTS = 768;

    /** Added to the user's line for a drawing turn. Numbers cost tokens (one per digit), so the picture is kept small. */
    // a reviewer's rules, tested with Qwen4 on the Mac (19 Dec 2026): one stroke a row, short curves, a circle example,
    // under 85 points. 41% fewer tokens than the first rules, and the pictures look like what was asked.
    static final String RULES = "\n\n"
            + "Make a simple, recognizable line drawing of the requested subject. Return only {\"draw\":[[c,w,x,y,x,y,...],...]}. Each row is ONE continuous pen stroke: c, w, then its points as x,y pairs. Start a NEW row for every separate part, even two identical ones. Never put a second colour and width inside a row.\n"
            + "Square canvas with x left to right and y top to bottom, integers 5 to 95. c is ink (0 black, 1 pink, 2 orange, 3 yellow, 4 green, 5 blue, 6 red), w is 2 or 3. Use 6 to 14 strokes. Use exactly 2 points for each straight segment and 3 to 7 for a curve. Close a loop by repeating its start point.\n"
            + "Example, a fish: {\"draw\":[[0,3,15,50,35,30,65,30,80,50,65,70,35,70,15,50],[0,3,80,50,92,35,92,65,80,50],[0,3,32,44,36,44],[0,2,50,32,58,20,66,32],[0,2,45,50,55,55,45,60]]}. It shows the body, the tail, an eye, a fin and a gill, each a row of its own, and fills most of the canvas.\n"
            + "First think of the subject's parts (an animal: head, ears, eyes, nose, body, legs, tail) and where each one goes. Draw each part once; never repeat a stroke or copy it in steps across the canvas. Make the subject fill most of the canvas. No background, no hatching, no labels. Use fewer than 85 points. Output only the JSON.";

    /**
     * For the small models (LFM3-1.7B, MiniCPM5-2B, MiniCPM5-15B), which could not place pen points into a cat: the
     * model picks shapes and where they go, and the app traces them with the pen (19 Dec 2026: "try to get
     * all 3 models working"). Qwen4 keeps the free pen rules.
     */
    static final String SHAPE_RULES = "\n\n"
            + "Make a simple, recognizable drawing of the requested subject out of shapes. Return only {\"draw\":[...]} where each item is one shape:\n"
            + "[\"circle\",x,y,r] [\"oval\",x,y,rx,ry] [\"triangle\",x1,y1,x2,y2,x3,y3] [\"line\",x1,y1,x2,y2] [\"curve\",x1,y1,x2,y2,x3,y3] [\"rect\",x,y,width,height]\n"
            + "Square canvas with x left to right and y top to bottom, 5 to 95. A colour number may end a shape (0 black, 1 pink, 2 orange, 3 yellow, 4 green, 5 blue, 6 red).\n"
            + "Example, a fish: {\"draw\":[[\"oval\",45,50,30,18],[\"triangle\",75,50,92,35,92,65],[\"circle\",30,45,3],[\"curve\",40,33,50,22,60,33]]}\n"
            + "Use 5 to 14 shapes. Think of the subject's parts (an animal: head, ears, eyes, nose, whiskers, body, legs, tail), give each part its own shape, and place the parts so they touch where they join. Make the subject fill most of the canvas. Output only the JSON.";

    private static final Pattern SHAPE = Pattern.compile("(?i)\\[\\s*\"(circle|oval|ellipse|triangle|line|curve|rect|rectangle)\"\\s*((?:,\\s*-?\\d+(?:\\.\\d+)?\\s*)+)\\]");

    private static final Pattern OTHER_APP = Pattern.compile("(?i)\\b(?:in|on|into|inside|with)\\s+(?:an?\\s+|my\\s+|the\\s+)?"
            + "(?:instagram|insta|ig|snapchat|snap|tiktok|whatsapp|messenger|telegram|facebook|stor(?:y|ies)|reels?|"
            + "\\w+\\s+app)\\b");

    private static final Pattern STORY = Pattern.compile("(?i)\\b(?:instagram|insta|ig)\\b|\\bstor(?:y|ies)\\b");
    private static final Pattern THIS_ONE = Pattern.compile("(?is)^\\s*" + "(?:(?:ok(?:ay)?|now|and|then|please|so|can\\s+you|could\\s+you|"
            + "let'?s|i\\s+want\\s+to|i'?d\\s+like\\s+to)[,]?\\s+)*(?:draw|put|copy|paste|trace|move|bring|redraw|post|share|send|add|upload|publish|make)\\s+"
            + "(?:it|that|this|him|her|them|the\\s+\\w+|my\\s+\\w+)(?:\\s+again)?(?:\\s+(?:in|into|on|onto|to|as)\\b.*|\\s+(?:my|an?)\\s+(?:instagram|insta|ig)?\\s*stor(?:y|ies)\\b.*)");
    private static final Pattern PLACE_TAIL = Pattern.compile("(?i)\\s+(?:in|on|into|inside|to|onto)\\s+(?:an?\\s+|my\\s+|the\\s+)?"
            + "(?:new\\s+)?(?:instagram|insta|ig)(?:\\s+stor(?:y|ies))?\\b.*$|\\s+(?:in|on|into|to)\\s+(?:an?\\s+|my\\s+|the\\s+)?(?:new\\s+)?stor(?:y|ies)\\b.*$");

    /** "draw a cat in my Instagram story", "put it in my story": a drawing for an Instagram story. */
    static boolean toStory(String prompt) {
        return prompt != null && (inOtherApp(prompt) || TO_STORY.matcher(prompt).find()) && STORY.matcher(prompt).find();
    }

    /** "post it to Instagram", "share it as an Instagram story", "make it my story". */
    private static final Pattern TO_STORY = Pattern.compile("(?i)\\b(?:to|as|onto|for|into)\\s+(?:an?\\s+|my\\s+|the\\s+)?(?:new\\s+)?"
            + "(?:instagram|insta|ig|stor(?:y|ies))\\b|\\b(?:post|share|upload|publish)\\s+(?:it|that|this|the\\s+\\w+)?\\s*(?:on|in|to)?\\s*(?:my\\s+)?(?:instagram|insta|ig)\\b"
            + "|\\bmake\\s+(?:it|that|this)\\s+(?:my|an?)\\s+(?:(?:instagram|insta|ig)\\s+)?stor(?:y|ies)\\b");

    /** "draw it in my Instagram story", "put the cat in my story": the drawing already made, not a new one. */
    static boolean thisOne(String prompt) {
        return prompt != null && THIS_ONE.matcher(prompt).matches();
    }

    /** "a cat in my Instagram story" → "a cat". */
    static String withoutPlace(String what) {
        if (what == null) return null;
        what = AND_POST.matcher(what).replaceFirst("");
        what = PLACE_TAIL.matcher(what).replaceFirst("");
        return TO_PLACE.matcher(what).replaceFirst("").trim();
    }

    private static final Pattern AND_POST = Pattern.compile("(?i)[,]?\\s+(?:and|then)\\s+(?:then\\s+)?(?:post|share|put|add|send|upload|publish|make)\\b.*$");
    private static final Pattern TO_PLACE = Pattern.compile("(?i)\\s+(?:to|as|for|onto)\\s+(?:an?\\s+|my\\s+|the\\s+)?(?:new\\s+)?"
            + "(?:instagram|insta|ig|stor(?:y|ies))\\b.*$");

    /** "draw a cat in an Instagram story": a drawing in another app, for phone control, not on our Canvas. */
    static boolean inOtherApp(String prompt) {
        return prompt != null && OTHER_APP.matcher(prompt).find();
    }

    /** The rules for this model: shapes for the small ones, the pen for the rest. */
    static String rulesFor(String modelId) {
        String id = modelId == null ? "" : modelId.toLowerCase(java.util.Locale.ROOT);
        // Shapes for every model: Qwen4 with the pen drew a cat as two zigzag strokes, MiniCPM5-15B with shapes a face
        // with ears, eyes and whiskers (Fold8, 19 Dec 2026). The pen rules stay for a model that asks for them.
        return SHAPE_RULES;
    }

    /** Pen strokes traced around the shapes of an answer in the shapes form; empty when it has none. */
    static List<int[]> shapes(String reply) {
        List<int[]> rows = new ArrayList<>();
        if (reply == null) return rows;
        Matcher m = SHAPE.matcher(reply);
        int points = 0;
        while (m.find() && rows.size() < MAX_STROKES) {
            String kind = m.group(1).toLowerCase(java.util.Locale.ROOT);
            String[] parts = m.group(2).replaceFirst("^\\s*,", "").split(",");
            double[] v = new double[parts.length];
            try {
                for (int i = 0; i < parts.length; i++) v[i] = Double.parseDouble(parts[i].trim());
            } catch (NumberFormatException e) {
                continue;
            }
            List<Integer> row = new ArrayList<>();
            int need;
            switch (kind) {
                case "circle": need = 3; break;
                case "oval": case "ellipse": case "rect": case "rectangle": case "line": need = 4; break;
                default: need = 6;
            }
            if (v.length < need) continue;
            int colour = v.length > need ? (int) Math.round(v[need]) : 0;
            boolean thin = kind.equals("line") || kind.equals("curve");
            row.add(colour);
            row.add(thin ? 2 : 3);
            switch (kind) {
                case "circle": case "oval": case "ellipse": {
                    double rx = v[2], ry = need == 3 ? v[2] : v[3];
                    for (int k = 0; k <= 8; k++) {
                        double a = Math.PI * 2 * (k % 8) / 8;
                        row.add((int) Math.round(v[0] + rx * Math.cos(a)));
                        row.add((int) Math.round(v[1] + ry * Math.sin(a)));
                    }
                    break;
                }
                case "rect": case "rectangle": {
                    int x = (int) Math.round(v[0]), y = (int) Math.round(v[1]), w = (int) Math.round(v[2]), h = (int) Math.round(v[3]);
                    int[] p = {x, y, x + w, y, x + w, y + h, x, y + h, x, y};
                    for (int q : p) row.add(q);
                    break;
                }
                case "triangle":
                    for (int i = 0; i < 6; i++) row.add((int) Math.round(v[i]));
                    row.add((int) Math.round(v[0]));
                    row.add((int) Math.round(v[1]));
                    break;
                case "line":
                    for (int i = 0; i < 4; i++) row.add((int) Math.round(v[i]));
                    break;
                default: // curve: its points, as many pairs as given
                    for (int i = 0; i + 1 < v.length && i < 14; i += 2) {
                        row.add((int) Math.round(v[i]));
                        row.add((int) Math.round(v[i + 1]));
                    }
            }
            int[] r = clean(row);
            if (r != null && points + (r.length - 2) / 2 <= MAX_POINTS) {
                rows.add(r);
                points += (r.length - 2) / 2;
            }
        }
        return rows;
    }

    static final String[] COLOURS = {"#1b1230", "#ff3fc8", "#ff8a1f", "#f5c400", "#22b36b", "#2f6fd6", "#e4002b", "#ffffff"};

    private static final Pattern ASK = Pattern.compile("(?i)^\\s*(?:(?:please|hey|hi|hello|ok(?:ay)?|so)[,!]?\\s+)*"
            + "(?:(?:can|could|would|will)\\s+you\\s+(?:please\\s+)?|i\\s+want\\s+you\\s+to\\s+|let'?s\\s+)?"
            + "(?:draw|sketch|doodle|illustrate)\\s+(?:me\\s+|us\\s+)?(.+?)\\s*(?:,?\\s*please)?[.!?]*\\s*$");
    /** "draw up a plan", "draw a conclusion", "draw attention to": not pictures. */
    private static final Pattern NOT_A_PICTURE = Pattern.compile("(?i)^(?:up|out|on|from|near|closer|back|in|together|"
            + "a\\s+conclusion|conclusions?|attention|a\\s+line\\s+under|blood|lots|straws|the\\s+curtains|a\\s+blank|"
            + "a\\s+comparison|comparisons|money|water|a\\s+bath|cards?|a\\s+card)\\b");

    private static final Pattern IN_COLOUR = Pattern.compile("(?i)^in\\s+(black|pink|orange|yellow|green|blue|red|white|purple|"
            + "colou?rs?|full colou?r)\\s+(.+)$");

    /** What to draw ("a whale"), or null when the line does not ask for a picture. */
    static String subject(String prompt) {
        if (prompt == null || prompt.length() > 200) return null;
        // "In Chrome: draw a whale", as a line said over another app reaches the chat: the drawing is ours all the same.
        prompt = prompt.replaceFirst("(?is)^\\s*in [^,:]{1,30}[,:]\\s*", "");
        // The recognizer runs "draw a" together: "Drawa whale" (a tester, Fold8, 19 Dec 2026).
        prompt = prompt.replaceFirst("(?i)\\b(draw|sketch)(an?)\\s", "$1 $2 ");
        Matcher m = ASK.matcher(prompt);
        if (!m.matches()) return null;
        String what = m.group(1).trim();
        // "draw in blue a whale": the colour goes after the thing (a reviewer's replay, 19 Dec 2026).
        Matcher colour = IN_COLOUR.matcher(what);
        if (colour.matches()) what = colour.group(2).trim() + " in " + colour.group(1).toLowerCase(Locale.ROOT);
        // "draw please", "draw something": the model picks (before: "please" was the thing to draw).
        if (what.matches("(?i)please|something|anything|whatever|whatever you (?:want|like)|what you (?:want|like)")) return "something";
        if (what.isEmpty() || NOT_A_PICTURE.matcher(what).find()) return null;
        return what;
    }

    /**
     * The complete strokes in a reply so far: rows still being written are left out, so the page grows one whole
     * stroke at a time. Out-of-range numbers are clamped; a row with fewer than two points is skipped.
     */
    private static final Pattern DRAW_KEY = Pattern.compile("\"draw\"\\s*:\\s*\\[");

    static List<int[]> parse(String reply) {
        if (reply != null && SHAPE.matcher(reply).find()) return shapes(reply);
        List<int[]> rows = new ArrayList<>();
        scan(reply, rows);
        return rows;
    }

    /** Has the model closed its list of strokes? Then the drawing is whole and what it writes next is chatter. */
    static boolean finished(String reply) {
        return scan(reply, new ArrayList<>()) >= 0;
    }

    /**
     * Reads the strokes into rows; returns where the list of strokes closed, or -1 while it is still open (or there
     * is none). A stroke is any innermost list of numbers, however deep: LFM3-1.7B nested every stroke one list
     * deeper and wrote // comments after them (19 Dec 2026), and nothing was drawn.
     */
    private static int scan(String reply, List<int[]> rows) {
        if (reply == null) return -1;
        // The "draw" field, or a reply that is only the list of strokes; another field's lists ("points") are no
        // drawing (a reviewer's replay, 19 Dec 2026).
        // The key, its colon and the list's bracket together: {"action":"draw","points":[...]} is no drawing, and
        // {"draw":[],...} is an empty one (a reviewer's edge tests, 19 Dec 2026).
        Matcher key = DRAW_KEY.matcher(reply);
        int start;
        if (key.find()) start = outerList(reply, key.end() - 1) == key.end() - 1 ? key.end() - 1 : -1;
        else if (reply.contains("\"draw\"")) start = -1;
        else {
            String bare = reply.replaceFirst("(?s)^\\s*(?:```[a-zA-Z]*\\s*)?", "");
            start = bare.startsWith("[") && outerList(bare, 0) == 0 ? reply.length() - bare.length() : -1;
        }
        if (start < 0) return -1;
        int depth = 0, points = 0;
        List<Integer> row = null;
        StringBuilder num = new StringBuilder();
        for (int i = start; i < reply.length(); i++) {
            char c = reply.charAt(i);
            if (c == '/' && i + 1 < reply.length() && reply.charAt(i + 1) == '/') {
                // A // comment: skipped to the end of its line, numbers in it included.
                if (num.length() > 0 && row != null) addNumber(row, num);
                int nl = reply.indexOf('\n', i);
                if (nl < 0) return -1;
                i = nl;
                continue;
            }
            if (c == '-' || c == '.' || (c >= '0' && c <= '9')) {
                if (row != null) num.append(c);
                continue;
            }
            if (num.length() > 0 && row != null) addNumber(row, num);
            if (c == '[') {
                depth++;
                // Every list below the outer one may be a stroke; a list that holds lists is not one.
                row = depth >= 2 ? new ArrayList<>() : null;
            } else if (c == ']') {
                if (row != null) {
                    int[] r = clean(row);
                    if (r != null && rows.size() < MAX_STROKES && points + (r.length - 2) / 2 <= MAX_POINTS) {
                        rows.add(r);
                        points += (r.length - 2) / 2;
                    }
                    row = null;
                }
                depth--;
                if (depth <= 0) return i;
            }
        }
        return -1;
    }

    private static void addNumber(List<Integer> row, StringBuilder num) {
        try {
            row.add((int) Math.round(Double.parseDouble(num.toString())));
        } catch (NumberFormatException ignored) {
            // a stray "-" or "."
        }
        num.setLength(0);
    }

    /** Tokens a drawing may run without a single stroke before it is stopped (LFM3-1.7B, 19 Dec 2026: 1200 tokens,
     *  nothing drawn). A whole drawing of 6 to 14 strokes takes about 300. */
    static final int NO_STROKE_TOKENS = 600;

    static boolean noStrokes(int tokens, List<int[]> strokes) {
        return strokes.isEmpty() && tokens > NO_STROKE_TOKENS;
    }

    private static final Pattern BARE_START = Pattern.compile("^\\s*(?:```[a-zA-Z]*\\s*)?\\[\\s*\\[");

    /**
     * Is this answer a drawing even though nobody asked for one by name? ("add whiskers" after the app forgot the
     * cat, a tester 19 Dec 2026: the strokes were read out as code.) True for the "draw" field or a bare list of lists.
     */
    static boolean looksLikeDrawing(String reply) {
        if (reply == null) return false;
        return DRAW_KEY.matcher(reply).find() || BARE_START.matcher(reply).find();
    }

    private static final Pattern NUMBER = Pattern.compile("-?\\d+(?:\\.\\d+)?");
    /** Numbers one stroke may hold before it counts as runaway: colour, width and 64 points. */
    static final int MAX_STROKE_NUMBERS = 2 + 2 * 64;

    /**
     * Is the model stuck in a loop? (19 Dec 2026: MiniCPM kept drawing one line.) True when the drawing is
     * full, when the latest stroke has been drawn three times, or when the stroke being written never ends. The
     * answer is then stopped and the drawing kept as it is.
     */
    /** Five copies of one stroke, each moved by the same step: a model counting, not drawing. Whiskers are three. */
    static final int LADDER = 5;

    /** The step (dx, dy) that moves stroke a onto stroke b, or null when b is not a. moved copy of a. */
    private static int[] step(int[] a, int[] b) {
        if (a.length != b.length || a[0] != b[0] || a[1] != b[1]) return null;
        int dx = b[2] - a[2], dy = b[3] - a[3];
        for (int i = 2; i + 1 < a.length; i += 2) if (b[i] - a[i] != dx || b[i + 1] - a[i + 1] != dy) return null;
        return new int[]{dx, dy};
    }

    /**
     * The strokes worth drawing: no stroke twice, and no more than LADDER - 1 steps of a ladder. MiniCPM5-15B drew a
     * cat's head, then 30 tiny lines counting down the page and the last one five times (19 Dec 2026). Each
     * stroke is kept or dropped by the strokes before it alone, so the list only grows as the answer streams in.
     */
    static List<int[]> tidy(List<int[]> strokes) {
        List<int[]> kept = new ArrayList<>();
        int run = 1;
        int[] runStep = null;
        for (int i = 0; i < strokes.size(); i++) {
            int[] r = strokes.get(i);
            if (i > 0) {
                int[] st = step(strokes.get(i - 1), r);
                if (st != null && runStep != null && st[0] == runStep[0] && st[1] == runStep[1]) run++;
                else run = st != null ? 2 : 1;
                runStep = st;
            }
            if (run >= LADDER) continue;
            boolean seen = false;
            for (int[] k : kept) if (java.util.Arrays.equals(k, r)) { seen = true; break; }
            if (!seen) kept.add(r);
        }
        return kept;
    }

    static boolean looping(String reply, List<int[]> strokes) {
        if (strokes.size() >= MAX_STROKES) return true;
        if (strokes.size() >= LADDER) {
            int[] st = step(strokes.get(strokes.size() - 2), strokes.get(strokes.size() - 1));
            boolean ladder = st != null && (st[0] != 0 || st[1] != 0);
            for (int i = strokes.size() - 2; ladder && i > strokes.size() - LADDER; i--) {
                int[] s2 = step(strokes.get(i - 1), strokes.get(i));
                ladder = s2 != null && s2[0] == st[0] && s2[1] == st[1];
            }
            if (ladder) return true;
        }
        if (strokes.size() >= 3) {
            int[] last = strokes.get(strokes.size() - 1);
            int same = 0;
            for (int[] r : strokes) if (java.util.Arrays.equals(r, last)) same++;
            if (same >= 3) return true;
        }
        if (reply == null) return false;
        int open = reply.lastIndexOf('[');
        if (open < 0 || reply.indexOf(']', open) >= 0) return false;
        Matcher m = NUMBER.matcher(reply.substring(open));
        int n = 0;
        while (m.find()) if (++n > MAX_STROKE_NUMBERS) return true;
        return false;
    }

    /** Where the list of strokes opens: a "[" whose next non-space character is another "[". -1 when none. */
    private static int outerList(String s, int from) {
        for (int i = s.indexOf('[', from); i >= 0; i = s.indexOf('[', i + 1)) {
            int j = i + 1;
            while (j < s.length() && Character.isWhitespace(s.charAt(j))) j++;
            if (j < s.length() && s.charAt(j) == '[') return i;
        }
        return -1;
    }

    private static int[] clean(List<Integer> row) {
        int n = row.size() - (row.size() % 2);
        if (n < 6) return null;
        int[] r = new int[n];
        r[0] = clamp(row.get(0), 0, COLOURS.length - 1);
        r[1] = clamp(row.get(1), 1, 8);
        boolean moves = false;
        for (int i = 2; i < n; i++) {
            r[i] = clamp(row.get(i), 0, 100);
            if (i >= 4 && r[i] != r[i - 2]) moves = true;
        }
        // A stroke whose points are all one point draws nothing but a dot: LFM3-1.7B wrote three of them at the
        // top edge for a cat (19 Dec 2026).
        return moves ? r : null;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** One stroke as a smooth SVG path through its points (Catmull-Rom curves as cubics). */
    static String path(int[] r) {
        int n = (r.length - 2) / 2;
        float[] x = new float[n], y = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = r[2 + 2 * i];
            y[i] = r[3 + 2 * i];
        }
        boolean closed = n > 3 && x[0] == x[n - 1] && y[0] == y[n - 1];
        StringBuilder d = new StringBuilder("M").append(f(x[0])).append(' ').append(f(y[0]));
        for (int i = 0; i < n - 1; i++) {
            int b = i > 0 ? i - 1 : closed ? n - 2 : i;
            int a = i + 2 < n ? i + 2 : closed ? 1 : i + 1;
            d.append(" C").append(f(x[i] + (x[i + 1] - x[b]) / 6)).append(' ').append(f(y[i] + (y[i + 1] - y[b]) / 6))
                    .append(' ').append(f(x[i + 1] - (x[a] - x[i]) / 6)).append(' ').append(f(y[i + 1] - (y[a] - y[i]) / 6))
                    .append(' ').append(f(x[i + 1])).append(' ').append(f(y[i + 1]));
        }
        return d.toString();
    }

    private static String f(float v) {
        return String.format(Locale.ROOT, "%.1f", Math.max(0f, Math.min(100f, v)));
    }

    /**
     * The Canvas page: strokes before {@code drawn} stand as they are, the rest draw themselves one after the other
     * with a pen point at their tip. The page has no network and no text from the model.
     */
    static String page(List<int[]> rows, int drawn) {
        StringBuilder svg = new StringBuilder();
        for (int i = 0; i < rows.size(); i++) {
            int[] r = rows.get(i);
            svg.append("<path d=\"").append(path(r)).append("\" stroke=\"").append(COLOURS[r[0]])
                    .append("\" stroke-width=\"").append(String.format(Locale.ROOT, "%.2f", 0.45f + r[1] * 0.35f)).append('"')
                    .append(i >= drawn ? " class=\"new\"" : "").append("/>");
        }
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>Drawing</title><style>"
                + "html,body{margin:0;height:100%;background:#fdfbf7}"
                + "body{display:flex;align-items:center;justify-content:center}"
                + "svg{width:96vmin;height:96vmin}"
                + "path{fill:none;stroke-linecap:round;stroke-linejoin:round}"
                + "#pen{fill:#ff3fc8;opacity:0}"
                + "</style></head><body><svg viewBox=\"0 0 100 100\">" + svg
                + "<circle id=\"pen\" r=\"1.6\"/></svg><script>"
                + "const svg=document.querySelector('svg'),pen=document.getElementById('pen');"
                + "const still=matchMedia('(prefers-reduced-motion: reduce)').matches;"
                + "function prep(p){const l=p.getTotalLength();p.style.strokeDasharray=l;p.style.strokeDashoffset=still?0:l;}"
                + "const ps=[...document.querySelectorAll('path.new')];ps.forEach(prep);"
                + "let k=0,t0=0,on=false;function step(t){if(still||k>=ps.length){pen.style.opacity=0;on=false;return;}"
                + "const p=ps[k],l=p.getTotalLength(),ms=Math.min(1400,Math.max(350,l*9));if(!t0)t0=t;"
                + "const u=Math.min(1,(t-t0)/ms),q=p.getPointAtLength(l*u);p.style.strokeDashoffset=l*(1-u);"
                + "pen.setAttribute('cx',q.x);pen.setAttribute('cy',q.y);pen.style.opacity=1;"
                + "if(u>=1){k++;t0=0;}requestAnimationFrame(step);}"
                + "function go(){if(!on){on=true;requestAnimationFrame(step);}}"
                // Strokes written after the page was loaded: each one joins the queue after those still being drawn.
                + "window.sk=function(a){const have=svg.querySelectorAll('path').length;"
                + "for(let i=have;i<a.length;i++){const p=document.createElementNS('http://www.w3.org/2000/svg','path');"
                + "p.setAttribute('d',a[i][0]);p.setAttribute('stroke',a[i][1]);p.setAttribute('stroke-width',a[i][2]);"
                + "svg.insertBefore(p,pen);prep(p);ps.push(p);}go();return a.length;};go();"
                + "</script></body></html>";
    }

    /** Adds the strokes the page does not have yet; null comes back while the page is still loading. Only numbers and
     *  our own colours go into it, never the model's text. */
    static String addJs(List<int[]> rows) {
        StringBuilder a = new StringBuilder("window.sk?sk([");
        for (int i = 0; i < rows.size(); i++) {
            int[] r = rows.get(i);
            if (i > 0) a.append(',');
            a.append("[\"").append(path(r)).append("\",\"").append(COLOURS[r[0]]).append("\",\"")
                    .append(String.format(Locale.ROOT, "%.2f", 0.45f + r[1] * 0.35f)).append("\"]");
        }
        return a.append("]):null").toString();
    }

    // How a change is asked for: "add whiskers", "let's add whiskers", "cool, now add whiskers", "could you also add
    // whiskers", "give the cat whiskers", "it needs whiskers", "whiskers please" (a tester got a page for some of these,
    // 19 Dec 2026).
    private static final String LEAD = "(?:(?:ok(?:ay)?|alright|right|now|and|also|then|so|please|cool|nice|great|good|"
            + "thanks|thank\\s+you|thx|lovely|perfect|awesome|beautiful|"
            + "hey|wow|yes|yeah|let'?s|let\\s+us|can\\s+you|could\\s+you|would\\s+you|will\\s+you|i\\s+want\\s+(?:you\\s+)?to|"
            + "i'?d\\s+like\\s+(?:you\\s+)?to|try\\s+to|go\\s+ahead\\s+and|just)[,!.]?\\s+)*";
    private static final Pattern CHANGE = Pattern.compile("(?i)^\\s*" + LEAD
            + "(?:make\\s+(?:it|him|her|them|the\\s+\\w+)|add|give\\s+(?:it|him|her|them|the\\s+\\w+|my\\s+\\w+)|colou?r|paint|"
            + "change|remove|take\\s+away|erase|put|turn\\s+(?:it|him|her|them)|draw\\s+it\\s+again|try\\s+again|again|redraw|"
            + "bigger|smaller|fix|move|"
            + "(?:it|he|she|they|the\\s+\\w+|my\\s+\\w+)\\s+(?:needs?|should\\s+have|could\\s+use|wants?|has\\s+no|is\\s+missing|"
            + "doesn'?t\\s+have)|"
            + "(?:some\\s+|more\\s+)?\\w+(?:\\s+\\w+)?,?\\s+(?:please|too|as\\s+well)[.!]?$)\\b.{0,120}$");
    /** "and whiskers", "with a hat": a part alone, two words at most and no question. */
    private static final Pattern AND_PART = Pattern.compile("(?i)^\\s*(?:and|also|plus|with)\\s+(?:some\\s+|more\\s+|a\\s+|an\\s+)?"
            + "(?!(?:now|then|so|what|that|this|you|me|pleasure|why|how|when|where|who|is|are|do|does|can|could|tell|write)\\b)"
            + "\\w+(?:\\s+\\w+)?[.!]?\\s*$");
    /** "draw whiskers on it", "draw a hat on the cat": a part drawn onto the drawing just made. */
    private static final Pattern ONTO = Pattern.compile("(?i)\\b(?:on|onto|to|for|in)\\s+(?:it|him|her|them|the\\s+\\w+|my\\s+\\w+|this|that)\\b");

    /** "add milk to my shopping list", "put on some music", "change the subject": not about the drawing (a reviewer, 19 Dec
     *  2026). */
    private static final Pattern NOT_A_CHANGE = Pattern.compile("(?i)\\b(?:list|calendar|reminders?|notes?|music|songs?|"
            + "playlist|podcast|subject|topic|alarms?|timers?|contacts?|messages?|emails?|apps?|settings?|volume|brightness|"
            + "wifi|wi-fi|bluetooth|phone|screen|chat|language|password|on\\s+some|on\\s+hold|put\\s+on|to\\s+do)\\b");

    /** "make it blue", "add a sun": a change to the drawing just made. */
    static boolean isChange(String prompt) {
        if (prompt == null || prompt.length() > 140 || NOT_A_CHANGE.matcher(prompt).find() || PAGE_WORDS.matcher(prompt).find()) return false;
        if (CHANGE.matcher(prompt).matches() || AND_PART.matcher(prompt).matches()) return true;
        // "Thanks, that's great, can you add some whiskers please": the change after other words, in a short line
        // that is no question about something else (Qwen4 on the Fold8 answered it with words, 19 Dec 2026).
        return prompt.length() <= 100 && CHANGE_INSIDE.matcher(prompt).find() && !QUESTION.matcher(prompt).find()
                && !PAGE_WORDS.matcher(prompt).find();
    }

    private static final Pattern CHANGE_INSIDE = Pattern.compile("(?i)(?:^|[,.!]\\s*|\\b(?:you|please|now|and|also|then|just)\\s+)"
            + "(?:add|give\\s+(?:it|him|her|them|the\\s+\\w+)|colou?r|paint|remove|erase|put|make\\s+(?:it|him|her|them|the\\s+\\w+)|"
            + "redraw|draw\\s+(?:it|him|her|them)\\s+again|fix)\\b");
    private static final Pattern PAGE_WORDS = Pattern.compile("(?i)\\b(?:game|page|app|website|chart|plot|graph|code|html|"
            + "program|animation|simulation|button|list|calendar|reminder|alarm|timer|note)s?\\b");
    private static final Pattern QUESTION = Pattern.compile("(?i)^\\s*(?:what|why|how|when|where|who|which|is|are|do|does|did)\\b");

    /** "draw whiskers on it" right after a drawing: a change to that drawing, not a new drawing of whiskers. */
    static boolean isPartOnto(String prompt) {
        return prompt != null && prompt.length() <= 140 && subject(prompt) != null && ONTO.matcher(prompt).find()
                && !NOT_A_CHANGE.matcher(prompt).find();
    }

    /** What the model remembers of a drawing turn: a plain line, so it does not answer later messages in code. */
    static String memory(String what, int strokes) {
        return strokes > 0 ? "(I drew " + what + " on the Canvas, " + strokes + (strokes == 1 ? " line" : " lines") + ".)"
                : "(I could not draw " + what + ".)";
    }

    /** The chat line when Stop ended a drawing. */
    static String stopped(String what, int strokes) {
        return "⏹ Stopped drawing " + what + " (" + strokes + (strokes == 1 ? " stroke" : " strokes") + ").";
    }

    /** The chat line while it draws. */
    static String progress(String what, int strokes) {
        return "✏️ Drawing " + what + "…" + (strokes > 0 ? " " + strokes + (strokes == 1 ? " stroke" : " strokes") : "");
    }

    /** The chat line when it is done. */
    static String done(String what, int strokes) {
        return strokes == 0 ? "⚠️ The model's answer had no strokes I could draw. Ask again, maybe more simply."
                : "✏️ Drew " + what + " (" + strokes + (strokes == 1 ? " stroke" : " strokes") + "), on the Canvas.";
    }
}
