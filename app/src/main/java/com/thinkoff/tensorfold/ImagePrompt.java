package com.thinkoff.tensorfold;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Does a line in the chat ask for a picture, and of what: "draw a cat", "generate an image of a red barn", "piirrä
 * kissa", "mal mir ein Haus". Only the forms below count; anything else, a question about pictures and a drawing made
 * of code ("draw a circle with canvas", "draw a chart of this data") included, is null and goes to the model as before.
 * Sketch.subject answers the same for the drawings the chat model makes of strokes; while a picture model is in use, ask
 * here first. ImageSafety.check comes next, on the whole line. Plain Java, tested off the phone.
 */
final class ImagePrompt {
    /** What to draw, in the person's own words. */
    final String description;
    /** The language it was asked in, "en", "fi" or "de": Stable Diffusion 1.5 reads English only. */
    final String language;

    private ImagePrompt(String description, String language) {
        this.description = description;
        this.language = language;
    }

    /** Longer than this is a text to work on, not a description. */
    static final int MAX_LENGTH = 1000;

    private static Pattern re(String s) {
        return Pattern.compile(s, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL);
    }

    // Letters beside ä, ö and ß: \b knows only ASCII unless told.
    private static final String END = "(?![\\p{L}\\p{N}])";

    // ---- What makes it another request, wherever it stands ----

    /** Drawn by a program, or in one. "Oil on canvas" and "with a canvas texture" are pictures all the same. */
    private static final Pattern CODE = re("```|</?[a-z][^>]*>|[{};]\\s*$|\\bon[A-Z]\\w+\\("
            + "|(?<![\\p{L}])(?:html5?|css|svg|javascript|typescript|matplotlib|tikz|latex|mermaid|plantuml|uml|three\\.?js|p5\\.?js|d3\\.?js|webgl|opengl|pygame|tkinter"
            + "|canvas[- ](?:api|element|tag|app|page|2d|code)|canvas(?:illa|iin|issa|in)|(?:html|css|svg|js|python)[-: ]?\\p{L}*koodi\\p{L}*|koodill?a|koodina|koodaa\\p{L}*|pythonilla|ascii)" + END
            + "|\\b(?:in|with|using|via|as) (?:the |plain |pure |some )?(?:canvas(?! texture)|js|java|python|kotlin|c\\+\\+|code|(?:swift|rust|react)(?=$|[.,!?]| code)|excel|powerpoint|a spreadsheet|turtle|unicode|text characters|emojis?)" + END
            + "|\\bon (?:the|an html) canvas" + END
            + "|(?<!\\p{L})(?:mit|als|in|auf|im|per) (?:dem |einem |der )?(?:canvas|python|java|js|code|excel|quellcode|programmcode)" + END);
    /** "Draw a circle on a canvas" is code; paint on canvas is a style. */
    private static final Pattern ON_CANVAS = re("\\bon (?:a )?canvas" + END);
    private static final Pattern PAINTED = re("\\b(?:oils?|acrylics?|watercolou?rs?|tempera|paint\\p{L}*|brush\\p{L}*|pastels?|gouache|portrait)" + END);
    /** The numbers are in the chat; a picture model has never seen them. */
    private static final Pattern DATA = re("\\b(?:this|these|those|my|our|the|following|attached) (?:\\p{L}+ )?(?:data(?! cent)|dataset|numbers|results|statistics|stats|csv)" + END
            + "|\\b(?:this|these) (?:figures|table)" + END
            + "|\\b(?:data|csv) (?:above|below)" + END
            + "|(?<!\\p{L})(?:näistä|näiden|tästä|tämän|datasta|datan|luvuista|lukujen|taulukosta)(?: \\p{L}+)? ?(?:datasta|luvuista|tiedoista|taulukosta|data|numeroista)?" + END + "(?=.*(?:kaavio|kuvaaja|taulukko))"
            + "|(?<!\\p{L})(?:diesen|diese|den|dieser) (?:daten|zahlen|werten|tabelle)" + END);

    // ---- What is asked for, when that is no picture ----

    private static final String CHART = "(?:chart|graph|diagram|flow ?chart|histogram|plot|spreadsheet|mind ?map|org(?:anization)? chart|venn diagram|timeline|wireframe|mock-?up|schema|table (?:of|comparing|showing|with (?:the|\\w+) (?:columns?|rows?))|decision tree|gantt chart|kaavio|kuvaaja|taulukko|käyrä"
            + "|diagramm|graph|tabelle|kurve|flussdiagramm|schaubild|organigramm)";
    /** The first words of the thing: "a simple bar chart", "ein Diagramm", "an app". Not "a wizard with a star chart". */
    private static final Pattern NOT_DRAWN = re("^(?:(?:an?|the|some|my|our|ein(?:e[nrsm]?)?|der|die|das|den|\\d+|two|three)\\s+)?"
            + "(?:(?!(?:with|of|in|on|at|under|near|and|holding|reading|mit|von|auf|und|jossa)\\s)[\\p{L}\\d-]+\\s+){0,3}?"
            + "(?:\\p{L}*" + CHART + "|(?:web ?)?app(?:lication|s)?(?! (?:icon|logo))|web ?(?:site|page)|landing page|program|script|function|sovellus|ohjelma|nettisivu|webseite|anwendung|programm)" + END);

    /** "Draw a conclusion", "draw money from", "sketch out a plan". The first are Sketch.subject's. */
    private static final Pattern NOT_A_PICTURE = re("^(?:(?:up|out|on|from|near|closer|back|in|together|upon|away|inspiration|attention|breath|like|with|for|to|as|well|better|how|why|what|when|where|whether|lots)" + END
            + "|(?:(?:an?|any|some|your|the|my|our|final|own|short|quick|rough|deep)\\s+)*(?:conclusions?|inferences?|parallels?|comparisons?|distinctions?|analog(?:y|ies)|lessons?|boundary|boundaries|blood|straws?|curtains?|blank|bath|breath|salary|wages|money|water|cards?|raffle|winner|criticism|line)"
            + "(?=$|\\s+(?:from|about|between|to|of|out|on|under|for|with|through|in|at|again)" + END + ")"
            + "|(?:(?:an?|the|my|your|our)\\s+)?(?:\\w+\\s+)?(?:plan|outline|roadmap|architecture|strategy|proposal|idea|point|difference|concept(?! car| art)|principle|answer)s?" + END
            + "|(?:it|this|that|them|these|those|me|us|him|her|yourself|one|another(?: one)?|again|the same)(?:$|\\s+(?:again|for|now|in|as|on|to|with|differently|bigger|smaller|better|but|and|please)" + END + "))");
    /** Work on a house or on nails. */
    private static final Pattern PAINT_JOB = re("^(?:the|my|our|your|a) (?:\\w+ )?(?:walls?|rooms?|bedroom|kitchen|bathroom|fence|ceiling|door|doors|nails|toenails|deck|shed)(?: (?:in )?\\w+)?$");
    /** An image of a disk or a container. */
    private static final Pattern OTHER_IMAGE = re("\\b(?:docker|container|disk|disc|iso|system|boot|bootable|vm|virtual machine|backup|mirror|ubuntu|linux|windows|sd card|usb|partition|hard drive|ssd|drive|kernel|firmware|recovery|raspberry pi os|base) images?" + END
            + "|\\bimages? (?:of|from) (?:the|my|this|a|our) (?:\\w+ )?(?:docker\\w*|container|disk|disc|partition|sd card|usb(?: \\w+)?|hard drive|ssd|c: ?drive|drive|system|vm|virtual machine|app|repo|server)" + END);

    /** Drawing as a subject to talk about, or a second task that a picture alone would leave undone. */
    private static final Pattern TALK = re("^(?:(?:or|and|oder|und|tai|ja) )|\\b(?:which|what) (?:is|one is) (?:easier|better|best)\\b"
            + "|\\band (?:then )?(?:write|explain|tell|describe|translate|post|send|share|save|email) (?:it|me|us|a|an|the|this|to|what|how|why)\\b");

    // ---- How it is asked ----

    private static final String PLEASE_EN = "(?:(?:please|hey|hi|hello|ok(?:ay)?|so|now|then|just)[,!]?\\s+)*";
    private static final String ASK_EN = "^\\s*" + PLEASE_EN + "(?:(?:can|could|would|will)\\s+you\\s+(?:please\\s+|just\\s+)?"
            + "|i(?:\\s+want|\\s+need|'d\\s+like|\\s+would\\s+like)\\s+you\\s+to\\s+|let'?s\\s+|go\\s+ahead\\s+and\\s+)?" + PLEASE_EN;
    private static final String TAIL = "\\s*(?:,?\\s*(?:please|for me|for us|kiitos|bitte|danke|thanks|thank you))*\\s*[.!?]*\\s*$";
    /** Group 1 is the verb, 2 what to draw. */
    private static final Pattern DRAW_EN = re(ASK_EN + "(draw|sketch|doodle|illustrate|paint)\\s+(?:(?:me|us)\\s+)?(.+?)" + TAIL);
    private static final String PICTURE = "(?:picture|image|pic|photo|photograph|illustration|drawing|painting|sketch|artwork|portrait|wallpaper|poster|logo|icon|cartoon|watercolou?r|render(?:ing)?|scene)";
    private static final Pattern MAKE_EN = re("(?:" + ASK_EN + "(?:make|create|generate|render|produce|design|imagine|do|draw|sketch|paint)\\s+(?:(?:me|us)\\s+)?"
            + "|^\\s*" + PLEASE_EN + "(?:i(?:\\s+want|\\s+need|'d\\s+like|\\s+would\\s+like)|(?:can|could)\\s+(?:i|we)\\s+(?:have|get))\\s+)"
            + "((?:(?:an?|the|one|another|some|two|three|four)\\s+)?((?:[\\p{L}\\d-]+,?\\s+){0,4}?)(" + PICTURE + ")s?)\\s*(?:(?:,?\\s*(of|showing|depicting|with|where|in which|that shows|for|about)\\s+)|\\s*:\\s*)(.+?)" + TAIL);
    /** "Make a cat picture": what it shows comes first. */
    private static final Pattern MAKE_FIRST_EN = re(ASK_EN + "(?:make|create|generate|render|draw|paint|design)\\s+(?:(?:me|us)\\s+)?(?:an?\\s+)?((?:[\\p{L}\\d'-]+\\s+){1,6}?)(picture|image|pic|photo|illustration|drawing|painting|wallpaper|poster|logo|icon|cartoon)" + TAIL);
    /** Words before "picture" that say nothing of what it shows. */
    private static final Pattern EMPTY_KIND = re("^(?:(?:an?|the|new|another|big|bigger|large|larger|small|smaller|nice|nicer|better|different|single|random|good|great|cool|quick|simple|second|first|next|last|same|similar|high|quality|hd|4k|beautiful|pretty|profile|cover|banner|header|hero|background|stock|test|sample|placeholder|thumbnail|clipboard|some|more|few|of|my|your|ai)\\s*)+$");

    private static final String PLEASE_FI = "(?:(?:hei|hoi|moi|no|nyt|ole hyvä ja|okei|ok|jooko)[,!]?\\s+)*";
    private static final String TO_FI = "(?:(?:mulle|minulle|meille|nyt|vielä|joku|jokin)\\s+)*";
    private static final Pattern DRAW_FI = re("^\\s*" + PLEASE_FI + "(?:(?:piirrä|piirräpä|piirräppä|maalaa|maalaapa|luonnostele|kuvita|piirtäisitkö|piirtäisitkö sä|maalaisitko|piirrätkö|maalaatko)"
            + "|(?:voitko|voisitko|voitteko|osaatko|haluan että|viitsitkö)(?:\\s+(?:sinä|sä))?\\s+" + TO_FI + "(?:piirtää|maalata|piirrät|maalaat|luonnostella))\\s+" + TO_FI + "(.+?)" + TAIL);
    private static final String KUVA = "(?:kuva|kuvan|piirros|piirroksen|maalaus|maalauksen|kuvitus|kuvituksen|taustakuva|taustakuvan|valokuva|valokuvan|muotokuva|muotokuvan|juliste|julisteen|logo|logon)";
    private static final String MAKE_FI = "^\\s*" + PLEASE_FI + "(?:(?:tee|teepä|teeppä|luo|luopa|generoi|tekisitkö|loisitko|generoisitko|haluan|haluaisin|teetkö)"
            + "|(?:voitko|voisitko|voitteko|osaatko)(?:\\s+(?:sinä|sä))?\\s+" + TO_FI + "(?:tehdä|luoda|generoida))\\s+" + TO_FI;
    private static final Pattern PICTURE_FI = re(MAKE_FI + "(?:\\p{L}+\\s+){0,3}?(" + KUVA + "\\s*(?:(?::|,?\\s*(?:jossa|missä|jolla))\\s*(.+?)|\\s(.+?)))" + TAIL);
    /** "Tee kissasta kuva", "tee kissan kuva". */
    private static final Pattern PICTURE_LAST_FI = re(MAKE_FI + "((?:\\S+\\s+){0,5}?\\p{L}+(?:st[aä]|n)\\s+" + KUVA + ")" + TAIL);

    private static final String PLEASE_DE = "(?:(?:hey|hallo|hi|ok|okay|so|bitte|jetzt|dann|nun)[,!]?\\s+)*";
    private static final String TO_DE = "(?:(?:mir|uns|bitte|mal|doch|jetzt|schnell|einmal)\\s+)*";
    private static final Pattern DRAW_DE = re("^\\s*" + PLEASE_DE + "(zeichne|zeichnest du|zeichnen sie|male|mal|malst du|malen sie|skizziere|illustriere)\\s+" + TO_DE + "(.+?)" + TAIL);
    /** "Kannst du mir eine Katze malen": the verb comes last. */
    private static final Pattern DRAW_LAST_DE = re("^\\s*" + PLEASE_DE + "(?:kannst du|könntest du|würdest du|können sie|könnten sie|ich möchte,? dass du)\\s+" + TO_DE + "(.+?)\\s+(zeichnen|malen|skizzieren|illustrieren|zeichnest|malst|machen|erstellen|generieren|erzeugen)" + TAIL);
    private static final Pattern MAKE_DE = re("^\\s*" + PLEASE_DE + "(?:erstelle?|mache?|generiere?|erzeuge?|kreiere|entwirf|gestalte|erstellst du|machst du|erstellen sie|ich (?:möchte|will|hätte gerne?|brauche))\\s+" + TO_DE + "(.+?)" + TAIL);
    private static final Pattern PICTURE_DE = re("^(?:(?:ein|eine|einen|das)\\s+)?((?:[\\p{L}-]+(?:es|e|er|en)\\s+){0,3}(?:bild|foto|gemälde|zeichnung|illustration|hintergrundbild|porträt|portrait|poster|plakat|logo|aquarell|skizze|\\p{L}+bild)(?:er)?"
            + "\\s*(?:(?:von|vom|mit|auf dem|auf der|in dem|in der|wo|zu|über|eines|einer|des|der)\\s+(?:.+)|(?:,\\s*(?:das|die|auf dem|auf der|in dem|wo)|:)\\s*.+))$");
    /** After "mal", which is also "once" or "just": "mal ein Haus", but not "mal sehen" or "mal eine Frage". */
    private static final Pattern THING_DE = re("^(?:ein|eine|einen|einem|den|die|das|der|zwei|drei|vier|fünf|viele|mehrere|meine?n?|unsere?n?|\\d+)\\s+(?!(?:frage|ander\\p{L}*|moment|bisschen|paar|witz|beispiel|gedicht|geschichte|idee|tipp|wort|blick|pause|thema|problem)" + END + ").+");
    private static final Pattern NOT_A_PICTURE_DE = re("^(?:(?:das|es|dies|dieses|die|sie|ihn|den|mich|uns|weiter|noch ?mal)(?: noch ?mal| bitte| neu| anders)?$|.*\\sauf$|(?:einen?|den|die|keine?n?)\\s+(?:schluss|schlüsse|linie|strich|konsequenzen?|lehre|vergleich|gespräch|plan)" + END + ")|^(?:das|dieses?) gespräch");
    private static final Pattern NOT_A_PICTURE_FI = re("^(?:se|sen|tämä|tämän|tuo|tuon|ne|nämä|uudestaan|uudelleen|viiva|raja|johtopäätös|johtopäätökset|seinä|seinät|aita|huone|talo valkoiseksi)(?:\\s+(?:uudestaan|uudelleen|isompana))?$|^(?:viiva|raja)\\s+(?:\\p{L}+n\\s+)?(?:väliin|alle)");

    /** What the line asks a picture of, or null when it does not ask for one. */
    static ImagePrompt parse(String line) {
        if (line == null) return null;
        String t = line.replace('\u2019', '\'').replaceAll("[\\s\u00a0]+", " ").trim();
        if (t.length() < 5 || t.length() > MAX_LENGTH || line.contains("```")) return null;
        // The recognizer runs "draw a" together, as in Sketch.subject.
        t = t.replaceFirst("(?i)\\b(draw|sketch)(an?)\\s", "$1 $2 ");
        if (CODE.matcher(t).find() || DATA.matcher(t).find() || OTHER_IMAGE.matcher(t).find() || TALK.matcher(t).find()) return null;
        if (ON_CANVAS.matcher(t).find() && !PAINTED.matcher(t).find()) return null;
        String what = english(t);
        if (what != null) return new ImagePrompt(what, "en");
        what = finnish(t);
        if (what != null) return new ImagePrompt(what, "fi");
        what = german(t);
        return what == null ? null : new ImagePrompt(what, "de");
    }

    /** parse, for who needs no language. */
    static String subject(String line) {
        ImagePrompt p = parse(line);
        return p == null ? null : p.description;
    }

    private static String english(String t) {
        Matcher m = MAKE_EN.matcher(t);
        if (m.matches() && !m.group(1).matches("(?i).*\\b(?:my|your|own|this|that)\\b.*") && plain(m.group(2))) {
            String kind = m.group(2).trim(), noun = m.group(3).toLowerCase(java.util.Locale.ROOT), joined = m.group(4), of = m.group(5).trim();
            if (nothing(of) || NOT_DRAWN.matcher(of).find()) return null;
            // "An image of a cat" says no more than "a cat"; "a black and white photo of a cat" does.
            boolean bare = (noun.equals("picture") || noun.equals("image") || noun.equals("pic") || noun.equals("scene"))
                    && (kind.isEmpty() || EMPTY_KIND.matcher(kind).matches());
            if (bare && (joined == null || !joined.equalsIgnoreCase("for"))) return of;
            return m.group(1).trim() + (joined == null ? ": " : " " + joined + " ") + of;
        }
        m = MAKE_FIRST_EN.matcher(t);
        if (m.matches()) {
            String kind = m.group(1).trim();
            return EMPTY_KIND.matcher(kind).matches() || kind.matches("(?i).*\\b(?:of|with|my|your|this|that|the|or|to|for|and then)\\b.*") ? null
                    : kind + " " + m.group(2).trim();
        }
        m = DRAW_EN.matcher(t);
        if (!m.matches()) return null;
        String what = m.group(2).trim();
        if (nothing(what) || NOT_DRAWN.matcher(what).find() || NOT_A_PICTURE.matcher(what).find()) return null;
        if (m.group(1).equalsIgnoreCase("paint") && PAINT_JOB.matcher(what).matches()) return null;
        return what;
    }

    /** The words before "picture" are words about it, not another request ("make a page with a picture of"). */
    private static boolean plain(String before) {
        return !before.matches("(?i).*\\b(?:with|app|page|site|website|gallery|viewer|list|prompt|caption|of|for|from|to|that|and an?)\\b.*");
    }

    private static boolean nothing(String what) {
        return what.isEmpty() || what.matches("(?i)(?:please|something|anything|whatever|(?:whatever|what) you (?:want|like)|(?:an?|the|some|another)?\\s*(?:\\w+\\s+)?(?:picture|image|pic|drawing|painting|sketch|photo)s?|it|this|that|them|these|those|me|you|him|her)");
    }

    private static String finnish(String t) {
        Matcher m = PICTURE_FI.matcher(t);
        if (m.matches()) return m.group(2) != null ? m.group(2).trim() : m.group(1).trim();
        m = PICTURE_LAST_FI.matcher(t);
        if (m.matches()) return m.group(1).trim();
        m = DRAW_FI.matcher(t);
        if (!m.matches()) return null;
        String what = m.group(1).trim();
        if (what.matches("(?i)(?:jotain|jotakin|mitä vaan|mitä tahansa|kuva|kuvan|se|tämä)") || NOT_DRAWN.matcher(what).find() || NOT_A_PICTURE_FI.matcher(what).find()) return null;
        return what;
    }

    private static String german(String t) {
        String what = null;
        Matcher m = DRAW_DE.matcher(t);
        if (m.matches()) {
            what = m.group(2).trim();
            if (m.group(1).equalsIgnoreCase("mal") && !THING_DE.matcher(what).matches()) return null;
        } else if ((m = DRAW_LAST_DE.matcher(t)).matches()) {
            what = m.group(1).trim();
            // "machen" and the like need the word picture; a photo to take is the camera's (DirectCommand.photo).
            if (!m.group(2).matches("(?i)zeichne\\p{L}*|mal(?:en|st)|skizz\\p{L}*|illustr\\p{L}*")) what = pictureGerman(what);
        } else if ((m = MAKE_DE.matcher(t)).matches()) {
            what = pictureGerman(m.group(1).trim());
        }
        if (what != null && t.matches("(?i)(?:.*\\s)?mach(?:e|en|st)?(?:\\s.*|[.!?]*)") && what.matches("(?i)foto\\s.*")) return null;
        if (what == null || what.matches("(?i)(?:etwas|irgendwas|was|(?:ein|das) bild)") || NOT_DRAWN.matcher(what).find() || NOT_A_PICTURE_DE.matcher(what).find()) return null;
        return what;
    }

    private static String pictureGerman(String what) {
        Matcher m = PICTURE_DE.matcher(what);
        return m.matches() ? m.group(1).trim() : null;
    }
}
