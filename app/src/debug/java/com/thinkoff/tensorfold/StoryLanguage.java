package com.thinkoff.tensorfold;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which of English, Finnish and German a text is in, told by its small words. Only for the maker's checks: it says nothing
 * when it is not sure, and it knows no fourth language.
 */
final class StoryLanguage {
    private static final String[] CODES = {"en", "fi", "de"}, NAMES = {"English", "Finnish", "German"};
    /** Words that the other two languages, and their neighbours, hardly use. */
    private static final Pattern[] SMALL = {
            words("the|and|of|with|are|who|that|were|his|they|it|you|from|there|about|this|story|stories|tale|bedtime|make|cannot|their|she"),
            words("ja|joka|jotka|jossa|jolla|jonka|jota|että|hän|hänen|oli|ovat|ei|eikä|tarina|satu|satua|kertomus|iltasatu|kun|mutta|niin|kuin|minun|mun|mä|kanssa|sen|sitten|myös|vielä|kahdesta|kaksi|tyttö|poika"
                    + "|\\p{L}+[äö]|\\p{L}{0,20}(?:ää|öö|yö|äy|öy)\\p{L}{0,20}"),
            words("und|ist|nicht|ein|eine|einen|einem|einer|das|dem|im|mit|sich|auf|zu|sie|ich|wie|über|für|von|wenn|geschichte|kleiner?|kleinen|\\p{L}{0,20}ß\\p{L}{0,20}")};
    /** Any of these makes a sentence English enough. German and Finnish have none of them. */
    private static final Pattern ENGLISH = words(
            "the|a|is|are|and|with|of|to|at|by|from|his|her|their|its|it|he|she|they|who|has|have|two|three|under|over|near|beside|behind|inside|into|while|through|along|above|around|between|wears|wearing|sits?|stands?|walks?|sleeps?|looks?");
    private static final Pattern FOREIGN = words("jolla|joka|jossa|ja|oli|eine[nmrs]?|ein|und|mit|ist|der|das|dem|auf|im|\\p{L}{0,20}[äöüß]\\p{L}{0,20}");
    /** "Tell it in Finnish": then the wish's own language does not count. */
    private static final Pattern NAMED = words(
            "english|finnish|german|swedish|norwegian|danish|dutch|french|spanish|italian|portuguese|estonian|polish|latin"
                    + "|suomeksi|englanniksi|saksaksi|ruotsiksi|viroksi|ranskaksi|espanjaksi|auf (?:deutsch|englisch|finnisch|schwedisch)");

    private StoryLanguage() {}

    private static Pattern words(String list) { return Pattern.compile("(?<= )(?:" + list + ")(?= )"); }

    private static String plain(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        return " " + s.replaceAll("[^\\p{L}]+", " ").trim() + " ";
    }

    private static int count(Pattern p, String s) {
        int n = 0;
        for (Matcher m = p.matcher(s); m.find(); ) n++;
        return n;
    }

    /** "en", "fi", "de", or null when fewer than {@code least} small words tell it, or two languages are as likely. */
    static String guess(String text, int least) {
        String s = plain(text);
        int words = s.trim().split(" ").length, best = 0, second = 0;
        String code = null;
        for (int i = 0; i < SMALL.length; i++) {
            int n = count(SMALL[i], s);
            if (n > best) {
                second = best;
                best = n;
                code = CODES[i];
            } else if (n > second) {
                second = n;
            }
        }
        return best >= least && best >= 3 * second && best * 10 >= words ? code : null;
    }

    /** The language that a wish asks for by being written in it. Null: not sure, or it names one itself. */
    static String wanted(String wish) { return NAMED.matcher(plain(wish)).find() ? null : guess(wish, 1); }

    static String name(String code) {
        for (int i = 0; i < CODES.length; i++) if (CODES[i].equals(code)) return NAMES[i];
        return code;
    }

    /** {@code sentence}: false for a list of words such as a style, which may hold no small word at all. */
    static boolean english(String text, boolean sentence) {
        if (foreign(text) != null) return false;
        String s = plain(text);
        int english = count(ENGLISH, s);
        return count(FOREIGN, s) <= english && (english > 0 || !sentence || s.trim().split(" ").length < 4);
    }

    /** The first letters that are not Latin, or null. A small model slips single Chinese words into a Finnish sentence. */
    static String foreign(String text) {
        for (int i = 0, c; i < text.length(); i += Character.charCount(c)) {
            c = text.codePointAt(i);
            if (!strange(c)) continue;
            int end = i;
            while (end < text.length() && strange(text.codePointAt(end))) end += Character.charCount(text.codePointAt(end));
            return text.substring(i, end);
        }
        return null;
    }

    private static boolean strange(int c) {
        return Character.isLetter(c) && Character.UnicodeScript.of(c) != Character.UnicodeScript.LATIN
                && Character.UnicodeScript.of(c) != Character.UnicodeScript.COMMON;
    }
}
