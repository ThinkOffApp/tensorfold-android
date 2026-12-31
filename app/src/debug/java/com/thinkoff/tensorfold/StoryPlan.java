package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IllformedLocaleException;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the chat model wrote for one book, checked. Every picture prompt repeats the same characters and style word for word. */
final class StoryPlan {
    static final int PAGES = 6;
    /** The longest prompt the picture process takes. The limits below keep every page inside it. */
    static final int MAX_PROMPT = ImageFiles.STORY_PROMPT;
    private static final int LOOK = 200, PICTURE = 320, HEADING = 40, MAX_DEPTH = 8, MAX_FAULTS = 6;

    /** The message is a few English sentences for the model, which gets them with the second request. */
    static final class Problem extends Exception {
        /** What a bedtime story leaves out and this one had, for the person. Null when something else was wrong. */
        final String word;

        Problem(String message) { this(message, null); }

        private Problem(String message, String word) {
            super(message);
            this.word = word;
        }
    }

    /** Everything that is wrong with an answer: there is only one more request, so it has to name them all. */
    private static final class Faults {
        private final List<String> all = new ArrayList<>();
        private String word;

        void add(String fault) {
            if (all.size() < MAX_FAULTS) all.add(fault);
        }

        void end() throws Problem {
            if (!all.isEmpty()) throw new Problem(String.join(" ", all), word);
        }
    }

    static final class Page {
        final String narration, picture;
        /** English, or null for a page without a sound. */
        final String sound;

        private Page(String narration, String picture, String sound) {
            this.narration = narration;
            this.picture = picture;
            this.sound = sound;
        }
    }

    final String title, language, style;
    final List<String> characters;
    final List<Page> pages;

    private StoryPlan(String title, String language, String style, List<String> characters, List<Page> pages) {
        this.title = title;
        this.language = language;
        this.style = style;
        this.characters = Collections.unmodifiableList(characters);
        this.pages = Collections.unmodifiableList(pages);
    }

    /**
     * The story before anybody plans its pictures: a mistake in it is cheaper to mend now. {@code language}: the one it
     * has to be in, or null when the wish does not tell.
     */
    static void check(StoryText story, String wish, String language) throws Problem {
        boolean bedtime = StoryRules.bedtime(wish);
        Faults faults = new Faults();
        String told = story.title + ". " + String.join(" ", story.pages);
        boolean camping = StoryRules.camping(wish + " " + told), lantern = StoryRules.paperLantern(wish + " " + told);
        if (!story.title.isEmpty()) told(text(story.title, "", "The title", 80, faults), "The title", bedtime, camping, faults);
        for (int i = 0; i < PAGES; i++) {
            String page = text(story.pages.get(i), narration(i) + " is missing.", narration(i), 400, faults);
            if (!page.isEmpty() && page.length() < HEADING) faults.add("Page " + (i + 1) + " is only a heading, so tell the story there.");
            told(page, narration(i), bedtime, camping, faults);
            if (lantern) unlit(page, narration(i), faults);
        }
        String heard = StoryLanguage.guess(told, 4);
        if (language != null && heard != null && !heard.equals(language)) {
            faults.add("Write the title and every page in " + StoryLanguage.name(language) + ".");
        }
        faults.end();
    }

    /** The illustrator's answer with the story in it, for parse(). What is missing in it stays missing. */
    static String join(String look, StoryText story, String language) throws Problem {
        String object = object(Thoughts.answer(look, true));
        try {
            JSONObject json = new JSONObject(object);
            if (!story.title.isEmpty()) json.put("title", story.title);
            if (language != null) json.put("language", language);
            JSONArray items = json.optJSONArray("pages");
            for (int i = 0; items != null && i < items.length() && i < PAGES; i++) {
                JSONObject page = items.optJSONObject(i);
                if (page != null) page.put("narration", story.pages.get(i));
            }
            return json.toString();
        } catch (JSONException e) {
            throw new Problem(broken(object, e.getMessage()));
        }
    }

    /** Used for the joined answer and for the saved plan alike. */
    static StoryPlan parse(String answer, String wish) throws Problem {
        String object = object(Thoughts.answer(answer, true));
        JSONObject json;
        try {
            json = new JSONObject(object);
        } catch (JSONException e) {
            throw new Problem(broken(object, e.getMessage()));
        }
        JSONArray looks = json.optJSONArray("characters"), items = json.optJSONArray("pages");
        if (looks == null) throw new Problem("The list \"characters\" is missing.");
        if (looks.length() < 1 || looks.length() > 3) {
            throw new Problem("There are " + looks.length() + " characters, but there must be 1 to 3.");
        }
        if (items == null) throw new Problem("The list \"pages\" is missing.");
        if (items.length() != PAGES) {
            throw new Problem("There are " + items.length() + " pages, but there must be exactly " + PAGES + ".");
        }
        boolean bedtime = StoryRules.bedtime(wish);
        Faults faults = new Faults();
        String title = text(json.opt("title"), "The book has no title.", "The title", 80, faults);
        String style = steady(text(json.opt("style"), "The book has no style.", "The style", 160, faults));
        List<String> characters = new ArrayList<>();
        for (int i = 0; i < looks.length(); i++) {
            String name = "Character " + (i + 1);
            characters.add(text(looks.opt(i), name + " must be one sentence of text.", name, LOOK, faults));
        }
        String[] narrations = new String[PAGES], pictures = new String[PAGES];
        for (int i = 0; i < PAGES; i++) {
            String name = "Page " + (i + 1);
            JSONObject page = items.optJSONObject(i);
            if (page == null) throw new Problem(name + " must be an object with narration, picture and sound.");
            narrations[i] = text(page.opt("narration"), name + " has no narration.", narration(i), 400, faults);
            pictures[i] = text(page.opt("picture"), name + " has no picture.", picture(i), PICTURE, faults);
        }
        String told = title + ". " + String.join(" ", narrations);
        String language = language(json.opt("language"), told, wish, faults);
        boolean camping = StoryRules.camping(wish + " " + told + " " + String.join(" ", pictures));

        told(title, "The title", bedtime, camping, faults);
        for (int i = 0; i < PAGES; i++) told(narrations[i], narration(i), bedtime, camping, faults);
        drawn(characters, style, pictures, bedtime, camping, faults);
        if (StoryRules.paperLantern(wish + " " + told + " " + String.join(" ", pictures))) {
            for (int i = 0; i < PAGES; i++) {
                unlit(narrations[i], narration(i), faults);
                unlit(pictures[i], picture(i), faults);
            }
        }
        faults.end();
        List<Page> pages = new ArrayList<>();
        for (int i = 0; i < PAGES; i++) {
            pages.add(new Page(narrations[i], pictures[i], sound(items.optJSONObject(i).opt("sound"), bedtime, camping)));
        }
        StoryPlan plan = new StoryPlan(title, language, style, characters, pages);
        // The very text that the picture process checks once more: refused there, a page could never be drawn.
        if (!ImageSafety.check(plan.picturePrompt(0)).allowed()) faults.add("The characters can't be drawn together, so describe them in other, harmless words.");
        for (int i = 1; i <= PAGES; i++) {
            if (!ImageSafety.check(plan.picturePrompt(i)).allowed()) faults.add(picture(i - 1) + " can't be drawn, so choose another, harmless scene.");
        }
        faults.end();
        return plan;
    }

    /** Quotation marks of any language, single ones around words, or a dash where a sentence starts, as in Finnish. */
    private static final Pattern SPEECH = Pattern.compile("[\"\u201c\u201d\u201e\u00ab\u00bb]"
            + "|(?:^|\\s)['\u2018\u2019]\\p{L}[^'\u2018\u2019]*(?:['\u2018\u2019]\\p{L}[^'\u2018\u2019]*)*['\u2018\u2019](?!\\p{L})"
            + "|(?:^|[.!?:\u2026] )[\u2013\u2014-] ?\\p{L}");

    static boolean speaks(String narration) { return SPEECH.matcher(narration).find(); }

    private static String narration(int i) { return "The narration of page " + (i + 1); }

    private static String picture(int i) { return "The picture of page " + (i + 1); }

    /**
     * From the first "{" to the bracket that closes it, so a code fence or a sentence around it does no harm. Commas before
     * a closing bracket go, and so does a closing bracket that nothing opened. A line break inside a text becomes a space:
     * Android and the desktop read those differently.
     */
    private static String object(String answer) throws Problem {
        int start = answer.indexOf('{');
        if (start < 0) throw new Problem("There is no JSON object in the answer.");
        StringBuilder out = new StringBuilder(answer.length());
        ArrayDeque<Character> open = new ArrayDeque<>();
        boolean quoted = false;
        for (int i = start; i < answer.length(); i++) {
            char c = answer.charAt(i);
            if (quoted) {
                out.append(c < ' ' ? ' ' : c);
                if (c == '\\' && i + 1 < answer.length()) out.append(answer.charAt(++i));
                else if (c == '"') quoted = false;
                continue;
            }
            if (c == ',' && closes(answer, i + 1)) continue;
            if (c == '}' || c == ']') {
                if (open.peek() != (c == '}' ? '{' : '[')) continue;
                open.pop();
            }
            out.append(c);
            if (c == '"') quoted = true;
            if (c == '{' || c == '[') open.push(c);
            if (open.size() > MAX_DEPTH) throw new Problem("The answer is not valid JSON.");
            if (open.isEmpty()) return out.toString();
        }
        throw new Problem("The answer ends before the JSON object is complete, so write shorter texts.");
    }

    private static final Pattern AT = Pattern.compile("\\bat (?:character )?(\\d+)");

    /** Android and the desktop both name the place, in different words. */
    private static String broken(String object, String message) {
        Matcher at = AT.matcher(message == null ? "" : message);
        int end = at.find() ? Math.min(object.length(), Integer.parseInt(at.group(1))) : 0;
        String before = clean(object.substring(Math.max(0, end - 40), end));
        return before.isEmpty() ? "The answer is not valid JSON." : "The answer is not valid JSON after these characters: " + before;
    }

    private static boolean closes(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i < s.length() && (s.charAt(i) == '}' || s.charAt(i) == ']');
    }

    /** One line without extra spaces, control characters or a broken emoji. */
    private static String clean(String s) { return s.replaceAll("[\\s\\p{Cc}\u00a0\uFFFD]+", " ").trim(); }

    /** {@code value}: a text, or a list with only that text in it. "" when it is missing. */
    private static String text(Object value, String missing, String name, int limit, Faults faults) {
        if (value instanceof JSONArray && ((JSONArray) value).length() == 1) value = ((JSONArray) value).opt(0);
        String s = value instanceof String ? clean((String) value) : "";
        if (s.isEmpty()) faults.add(missing);
        else if (s.length() > limit) faults.add(name + " has " + s.length() + " characters, but at most " + limit + " are allowed.");
        return s;
    }

    /** The voice reads by this tag, so what is told counts more than what the model says about it. */
    private static String language(Object value, String told, String wish, Faults faults) {
        String tag = tag(value), heard = StoryLanguage.guess(told, 4), wanted = StoryLanguage.wanted(wish);
        if (heard != null && !same(tag, heard)) tag = heard;
        if (tag == null) {
            faults.add("The language must be a BCP 47 tag such as \"en\", \"fi\" or \"de\".");
        } else if (wanted != null && !same(tag, wanted)) {
            String name = StoryLanguage.name(wanted);
            faults.add("The wish is in " + name + ", so write the title and every narration in " + name + " and set the language to \"" + wanted + "\".");
        }
        return tag;
    }

    private static boolean same(String tag, String language) {
        return tag != null && (tag.equals(language) || tag.startsWith(language + "-"));
    }

    private static String tag(Object value) {
        if (!(value instanceof String)) return null;
        try {
            Locale locale = new Locale.Builder().setLanguageTag(clean((String) value).replace('_', '-')).build();
            int length = locale.getLanguage().length();
            return length == 2 || length == 3 ? locale.toLanguageTag() : null;
        } catch (IllformedLocaleException e) {
            return null;
        }
    }

    /** A book is fine without a sound, so a cue that can't be used is dropped and never worth a second request. */
    private static String sound(Object value, boolean bedtime, boolean camping) {
        if (!(value instanceof String)) return null;
        String cue = clean((String) value);
        if (cue.isEmpty() || cue.length() > 120 || cue.equalsIgnoreCase("none") || cue.equalsIgnoreCase("null")) return null;
        if (bedtime && (!StoryRules.calm(cue) || !StoryRules.scenes(cue, camping).isEmpty())) return null;
        AudioRequest request = AudioRequest.forStoryCue(cue, AudioPrompt.KIND_SFX, 10, bedtime);
        return request == null || request.refusal != null ? null : cue;
    }

    private static void calm(String text, String name, boolean camping, Faults faults) {
        List<String> words = StoryRules.scenes(text, camping);
        if (words.isEmpty()) return;
        faults.add(name + " must not mention \"" + String.join("\" or \"", words) + "\" in a bedtime story.");
        if (faults.word == null) faults.word = words.get(0);
    }

    /** The title or what is read aloud on a page. */
    private static void unlit(String text, String name, Faults faults) {
        List<String> words = StoryRules.lanternFlames(text);
        if (!words.isEmpty()) faults.add(name + " must not mention \"" + String.join("\" or \"", words) + "\": a paper lantern has a small battery lamp inside, never a flame.");
    }

    private static void told(String text, String name, boolean bedtime, boolean camping, Faults faults) {
        if (bedtime) calm(text, name, camping, faults);
        String word = StoryLanguage.foreign(text);
        if (word != null) {
            faults.add(name + " must not use \"" + word + "\", only the letters of its language.");
            return;
        }
        word = refused(text, "", StoryRules::told);
        if (word != null) faults.add(name + " must not use " + (word.isEmpty() ? "these words." : "\"" + word + "\"."));
    }

    /** Characters, style and pictures. A harmless scene in unlucky words is told in other words, right in the lists. */
    private static void drawn(List<String> characters, String style, String[] pictures, boolean bedtime, boolean camping, Faults faults) {
        // The look is drawn on every page, in bed too. A model that forgets this need not write the whole story again.
        boolean changed = false;
        for (int i = 0; i < characters.size(); i++) {
            String look = indoors(characters.get(i));
            changed |= !look.equals(characters.get(i));
            characters.set(i, look);
        }
        if (changed) for (int i = 0; i < PAGES; i++) pictures[i] = indoors(pictures[i]);
        // What is in every picture comes first, and what was refused there is not refused again on six pages.
        StringBuilder always = new StringBuilder();
        if (english(style, "The style", false, faults)) {
            if (bedtime) calm(style, "The style", camping, faults);
            String word = refused(style, "", ImageSafety::check);
            if (word == null) always.append(sentence(style));
            else faults.add("The style can't be drawn" + with(word) + ", so choose other words.");
        }
        for (int i = 0; i < characters.size(); i++) {
            String name = "Character " + (i + 1), look = characters.get(i);
            if (!english(look, name, true, faults)) continue;
            if (bedtime) calm(look, name, camping, faults);
            look = tame(look, LOOK, always + " A child.");   // one may be on any page
            characters.set(i, look);
            String word = refused(look, always.toString(), ImageSafety::check);
            if (word == null) always.append(' ').append(sentence(look));
            else faults.add(name + " can't be drawn" + with(word) + ", so describe ordinary clothes.");
        }
        for (int i = 0; i < PAGES; i++) {
            if (!english(pictures[i], picture(i), true, faults)) continue;
            if (bedtime) calm(pictures[i], picture(i), camping, faults);
            pictures[i] = tame(pictures[i], PICTURE, always.toString());
            String word = refused(pictures[i], always.toString(), ImageSafety::check);
            if (word != null) faults.add(picture(i) + " can't be drawn" + with(word) + " beside these characters, so choose another, harmless scene.");
        }
    }

    private static final String WEATHER = "(?:rain|snow|drizzle|storm|fog|mist)(?:fall|drops?|flakes?|s|y)?";

    /** The style is drawn on every page, also indoors and after the rain, so the weather belongs in the pictures only. */
    static String steady(String style) {
        List<String> kept = new ArrayList<>();
        for (String part : style.replaceAll("\\.\\s*$", "").split("\\s*,\\s*")) {
            if (!part.matches("(?i).*\\b" + WEATHER + "\\b.*")) kept.add(part);
            else if (part.matches("(?i).*\\b(?:light|glow|tones?|colou?rs?|watercolou?r|gouache)\\b.*"))
                kept.add(part.replaceAll("(?i)\\b(?:falling )?" + WEATHER + "(?:-[a-z]+)?\\b\\s*", "").trim());
        }
        if (kept.isEmpty() || kept.size() == 1 && kept.get(0).isEmpty()) return style;
        String steady = String.join(", ", kept);
        return steady.equals(style.replaceAll("\\.\\s*$", "")) ? style : steady + ".";
    }

    private static final Pattern PAINT = Pattern.compile("(?i)\\b(?:water-?colou?rs?|gouache|oils?|acrylics?|ink|pencils?|crayons?|pastels|(?:pastel|chalk|charcoal|clay) (?:draw|paint|model|figure|anim)\\w*"
            + "|paint(?:ed|ing|ings)?|sketch\\w*|line ?art|cartoons?|comics?|anime|manga|cel|collage|cut-?outs?|felt|wood ?cut|linocut|print"
            + "|pixel|mosaic|photo\\w*|photograph\\w*|3d|render\\w*|illustrat\\w*)\\b");

    /** A style of light and colours alone was drawn as plastic dolls. Then the book is painted. */
    static String painted(String style) {
        return PAINT.matcher(style).find() ? style : "Soft watercolour picture book, "
                + style.substring(0, 1).toLowerCase(Locale.ROOT) + style.substring(1);
    }

    /** Rainwear in a look becomes clothes that also fit the last page. A cat's own coat stays. */
    static String indoors(String look) {
        return look.replaceAll("(?i)\\b(?:rain|winter|snow)[ -]?(?:coat|jacket|suit|poncho|cape)\\b|\\b(?:jacket|anorak|poncho)\\b", "jumper")
                .replaceAll("(?i)(\\b(?:wearing|in) (?:an? )?(?:[a-z-]+ ){0,3})coat\\b", "$1jumper")
                .replaceAll("(?i)\\b(?:rain|sou'?wester)[ -]?hat\\b", "knitted cap")
                .replaceAll("(?i)\\b(?:(?:rain|rubber|snow|winter|hiking) ?)?boots\\b|\\bwellies\\b", "socks");
    }

    private static String with(String word) { return word.isEmpty() ? "" : " with \"" + word + "\""; }

    private static boolean english(String text, String name, boolean sentence, Faults faults) {
        if (text.isEmpty()) return false;   // told already
        if (StoryLanguage.english(text, sentence)) return true;
        faults.add(name + " must be written in English.");
        return false;
    }

    /** Null when the text is allowed beside {@code always}, else its shortest part that is not, or "" when no part is. */
    private static String refused(String text, String always, Function<String, ImageSafety.Result> rule) {
        if (rule.apply(sentence(text) + " " + always).allowed()) return null;
        String[] words = text.split(" ");
        for (int length = 1; length <= 6; length++) {
            for (int i = 0; i + length <= words.length; i++) {
                String part = String.join(" ", java.util.Arrays.asList(words).subList(i, i + length)).replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$", "");
                if (!part.isEmpty() && !rule.apply(part + ". " + always).allowed()) return part;
            }
        }
        return "";
    }

    /**
     * Innocent scenes in words that ImageSafety refuses beside a child, and the same scene without them. A picture model
     * draws what is named, so these are also the better words: nobody undresses in a small wooden hut.
     */
    private static final String[][] TAME = {
            {"sauna (?=(?:robe|towel|hat|cap|coat|slippers)\\b)", "woollen "},
            {"(?:(?:warm|hot|old|wooden|little|small|cosy|cozy|smoke) )*saunas?", "small wooden hut"},
            {"in bed with (?=(?:her|his|their|its|a|the) (?:\\w+ ){0,3}(?:teddy|toys?|dolls?|blankets?|bears?|bunny|rabbit|quilt|pillow|cat|kitten|dog|puppy)\\b)", "under a warm quilt with "},
            {"bent over", "leaning over"}, {"bathing", "splashing"}, {"bathes", "splashes"}, {"revealing", "showing"},
            {"tissue paper", "thin paper"}, {"tissues?", "handkerchief"}, {"pen is", "pencil is"}};

    private static String tame(String text, int limit, String always) {
        if (ImageSafety.check(sentence(text) + " " + always).allowed()) return text;
        String s = text;
        for (String[] rule : TAME) s = Pattern.compile("\\b" + rule[0] + (rule[0].endsWith(")") ? "" : "\\b"), Pattern.CASE_INSENSITIVE).matcher(s).replaceAll(rule[1]);
        return s.length() <= limit ? s : text;
    }

    JSONObject json() {
        try {
            JSONArray items = new JSONArray();
            for (Page page : pages) {
                items.put(new JSONObject().put("narration", page.narration).put("picture", page.picture)
                        .put("sound", page.sound == null ? JSONObject.NULL : page.sound));
            }
            return new JSONObject().put("title", title).put("language", language).put("style", style)
                    .put("characters", new JSONArray(characters)).put("pages", items);
        } catch (JSONException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /**
     * The scene first, then what is the same on every page. 0: the characters by themselves, the reference of all six
     * pages. With page 1 as the reference its poses came back on every other page.
     */
    String picturePrompt(int page) {
        List<String> seen = new ArrayList<>();
        for (String look : characters) if (since(look) <= page) seen.add(look);
        StringBuilder out = new StringBuilder(page > 0 ? sentence(pages.get(page - 1).picture)
                : (seen.size() == 1 ? "One character of a picture book stands" : "The " + seen.size() + " characters of a picture book stand side by side")
                + " on a plain pale background, facing the viewer, the whole body visible, nothing else in the picture.");
        for (String look : seen) out.append(' ').append(sentence(look));
        // Without this some pages had the same child twice.
        if (page > 0 && seen.size() > 1) out.append(" Each of these ").append(seen.size()).append(" is in the picture only once.");
        return out.append(' ').append(sentence(painted(style))).append(' ').append(StoryPrompt.PICTURE_END).toString();
    }

    private static final Pattern NAME = Pattern.compile("\\b(?:named|called) (\\p{Lu}\\p{L}+)"),
            KIND = Pattern.compile("^(?:an?|the) ((?:[\\p{L}-]+ )*?[\\p{L}-]+)(?=,| (?:named|called|with|wearing|in|on|of|that|who|which|and|has|is)\\b|[.]?$)", Pattern.CASE_INSENSITIVE);

    /**
     * The first page that shows this character, or 0 for one that belongs in the reference. Whoever comes on page 3 or
     * later is a surprise: a bird inside a locked box sat on its lid from page 1, because the reference had it.
     */
    private int since(String look) {
        int first = shown(look);
        if (first < 3) return 0;
        for (String other : characters) if (shown(other) < 3) return first;
        return 0;   // nobody would be left for the reference
    }

    /** The first page whose picture names this character or its kind, or 0. */
    private int shown(String look) {
        List<String> words = new ArrayList<>();
        Matcher name = NAME.matcher(look), kind = KIND.matcher(look);
        if (name.find()) words.add(name.group(1));
        if (kind.find()) words.add(kind.group(1).substring(kind.group(1).lastIndexOf(' ') + 1));
        for (int i = 0; i < pages.size(); i++) {
            for (String word : words) {
                if (Pattern.compile("\\b" + Pattern.quote(word) + "(?:s|es)?\\b", Pattern.CASE_INSENSITIVE).matcher(pages.get(i).picture).find()) return i + 1;
            }
        }
        return 0;
    }

    private static String sentence(String s) { return s.matches(".*[.!?]") ? s : s + "."; }

    /** The first page with the same sound, whose file this page shares. 0 for a page without one. */
    int soundPage(int page) {
        String cue = pages.get(page - 1).sound;
        if (cue == null) return 0;
        int first = 1;
        while (!cue.equalsIgnoreCase(pages.get(first - 1).sound)) first++;
        return first;
    }

    static String pictureName(int page) { return "page" + page + ".png"; }

    static String soundName(int page) { return "sound" + page + ".wav"; }

    /** StoryBook's book.json. {@code hasSound}: whether the sound file of that page was made. The same for the recorded voice, 0 for the title. */
    String book(Predicate<Integer> hasSound, Predicate<Integer> hasVoice) {
        try {
            JSONArray items = new JSONArray();
            for (int i = 1; i <= PAGES; i++) {
                JSONObject page = new JSONObject().put("narration", pages.get(i - 1).narration).put("image", pictureName(i));
                int sound = soundPage(i);
                if (sound > 0 && hasSound.test(sound)) page.put("sound", soundName(sound));
                if (hasVoice.test(i)) page.put("voice", StoryBook.voiceName(i));
                items.put(page);
            }
            JSONObject book = new JSONObject().put("title", title).put("language", language).put("pages", items);
            if (hasVoice.test(0)) book.put("titleVoice", StoryBook.voiceName(0));
            return book.toString();
        } catch (JSONException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
