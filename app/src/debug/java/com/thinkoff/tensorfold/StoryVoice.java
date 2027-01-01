package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the recorded voice says: which books it can read, and their words as it reads them best. No Android in here. */
final class StoryVoice {
    /**
     * Said in one go. Its makers measured 1.5 to 2.2% wrong words in short exchanges and 8.5% in long replies, and advise one
     * to three sentences.
     */
    static final int PART = 280;
    /**
     * Short sentences are said together up to this length. Whole pages in one go had a wrong or added word in about half
     * of 36 recordings; the same text in these pieces had an added one in 3 of 40.
     */
    static final int JOIN = 110;
    /** For a finished book: longer than this it would be hours of work and over 100 MB of sound. */
    static final int LONGEST_BOOK = 12_000;

    /** The texts of one book and the file of each recording. 0 is the title. */
    interface Reading {
        /** The id of a finished book, or null for the one in the making. */
        String book();
        int pages();
        String text(int n);
        /** Null when nothing is to be recorded there. */
        File file(int n) throws IOException;
        /** Takes away what a killed process left half done. */
        void clean() throws IOException;
        /** Puts every finished recording into the book. An IOException carries a text for people. */
        void recorded() throws IOException;
    }

    private StoryVoice() {}

    /** Caramel 2 has two voices, and both speak English only. */
    static boolean speaks(String language) { return language != null && "en".equals(Locale.forLanguageTag(language).getLanguage()); }

    /** A finished book this voice can read, with a page or a title that has no recording yet. */
    static boolean wanted(StoryBook book) {
        if (!speaks(book.language)) return false;
        int length = book.title.length();
        for (StoryBook.Page page : book.pages) length += page.narration.length();
        return length <= LONGEST_BOOK && book.recorded() <= book.pages.size();
    }

    /** A book on the shelf. Each recording goes into its folder and then into its book.json, so a kill loses only one. */
    static Reading saved(File filesDir, String id) throws IOException {
        StoryBook book = StoryBook.load(StoryBook.source(filesDir, id));
        return new Reading() {
            @Override public String book() { return id; }
            @Override public int pages() { return book.pages.size(); }
            @Override public String text(int n) { return n == 0 ? book.title : book.pages.get(n - 1).narration; }
            @Override public File file(int n) throws IOException { return book.voice(n) != null ? null : StoryBook.voiceFile(filesDir, id, n); }
            @Override public void clean() throws IOException { VoiceJob.clean(StoryBook.folder(filesDir, id)); }
            @Override public void recorded() throws IOException {
                try {
                    StoryBook.addVoices(filesDir, id);
                } catch (IOException e) {
                    throw new IOException(StoryBook.folder(filesDir, id).isDirectory()
                            ? "The voice couldn’t be added to the book. Check the free storage." : "Book no longer available.", e);
                }
            }
        };
    }

    /** The parts of a text, each said in one go: whole sentences, and only one that is too long by itself is cut at a comma. */
    static List<String> parts(String text) {
        List<String> parts = new ArrayList<>();
        StringBuilder part = new StringBuilder();
        for (String sentence : spoken(text).split("(?<=[.!?]) ")) {
            for (String piece : pieces(sentence)) {
                if (part.length() > 0 && part.length() + 1 + piece.length() > JOIN) {
                    parts.add(part.toString());
                    part.setLength(0);
                }
                if (part.length() > 0) part.append(' ');
                part.append(piece);
            }
        }
        if (part.length() > 0) parts.add(part.toString());
        return parts;
    }

    private static List<String> pieces(String sentence) {
        List<String> pieces = new ArrayList<>();
        while (sentence.length() > PART) {
            int cut = sentence.lastIndexOf(", ", PART - 1);
            if (cut < PART / 3) cut = sentence.lastIndexOf(' ', PART - 1);
            else cut++;
            if (cut <= 0) cut = PART;
            pieces.add(sentence.substring(0, cut).trim());
            sentence = sentence.substring(cut).trim();
        }
        if (!sentence.isEmpty()) pieces.add(sentence);
        return pieces;
    }

    private static final Pattern NUMBER = Pattern.compile("(?<![\\p{L}\\d])(\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.(\\d+)|:([0-5]\\d)|(st|nd|rd|th))?(?!\\p{L}|\\d)");

    /**
     * Words only: no quotation marks, no marks of its own ("<p:500>"), dashes as commas, and numbers written out, since it
     * gets one of ten wrong. It ends with a mark, or the voice may run on.
     */
    static String spoken(String text) {
        String s = text.replaceAll("<[^>]*>", " ").replace('’', '\'').replace('‘', '\'')
                .replaceAll("[\"“”„«»*_#<>\\[\\]{}|~^`]", " ").replace("…", "...")
                .replaceAll("[()]", ", ")   // at the start of a text they would hold directions for the voice
                .replaceAll("\\s*[—–]\\s*|\\s+-+\\s+", ", ").replace("&", " and ").replace("%", " percent");
        s = each(NUMBER, signs(s), m -> number(m.group(1), m.group(2), m.group(3), m.group(4)));
        s = s.replaceAll("(?<![\\p{L}])'|'(?![\\p{L}])", " ")   // single quotation marks; the apostrophe of a word stays
                .replaceAll("\\s+", " ").replaceAll(" (?=[,.!?;:])", "").replaceAll("([,;:])(?=[,.!?;:])", "").replaceAll("^[\\s,.;:!?]+", "").trim();
        s = s.replaceAll("[\\s,;:-]+$", "");
        return s.isEmpty() || s.matches("(?s).*[.!?]") ? s : s + ".";
    }

    private interface Words { String of(Matcher m); }

    private static String each(Pattern p, String s, Words words) {
        Matcher m = p.matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(words.of(m)));
        return m.appendTail(out).toString();
    }

    private static final String START = "(?<![\\p{L}\\d.,:/$€£-])", END = "(?![\\p{L}\\d])", N = "(\\d{1,3}(?:,\\d{3})+|\\d+)", PART_OF = "(?:\\.(\\d+))?";
    private static final Pattern CLOCK = Pattern.compile(START + "(\\d{1,2})(?::([0-5]\\d))? ?(?:([AaPp])[Mm]" + END + "|([AaPp])\\.[Mm]\\.(?!\\p{L})(?=( +\\p{Lu}| *$)?))"),
            MONEY = Pattern.compile("([$€£]) ?" + N + PART_OF + "(?: (hundred|thousand|million|billion)" + END + ")?" + END),
            MONEY_AFTER = Pattern.compile(START + N + PART_OF + " ?([€£])" + END),
            DEGREES = Pattern.compile("(?<![\\p{L}\\d.,:/])([-−]?)" + N + PART_OF + " ?[°º](?: ?([CF])" + END + ")?"),
            DECADE = Pattern.compile("(?<![\\p{L}\\d.,:/$€£-])'?(1[1-9]\\d0|20\\d0|[1-9]0)'?s" + END),
            FRACTION = Pattern.compile(START + "(?:(\\d{1,3}) )?([1-9]\\d?)/([1-9]\\d?)(?![\\p{L}\\d/])( (?:an?|the|of) )?"),
            UNIT = Pattern.compile(START + N + PART_OF + "([ -]?)(km/h|km|cm|mm|kg|mg|ml|mph|ft|lbs?|m|g|l)" + END);

    /** Numbers with a sign or letters on them, as the words around a number: "$5" is "5 dollars". The digits become words after this. */
    private static String signs(String s) {
        s = each(CLOCK, s, m -> {
            String half = m.group(3) == null ? m.group(4) : m.group(3), minutes = m.group(2);
            int hour = Integer.parseInt(m.group(1));
            return (minutes == null || minutes.equals("00") ? words(hour) : number(m.group(1), null, minutes, null))
                    + (half.equalsIgnoreCase("a") ? " AM" : " PM") + (m.group(5) == null ? "" : ".");   // the mark of "p.m." may end the sentence too
        });
        s = each(MONEY, s, m -> money(m.group(1), m.group(2), m.group(3), m.group(4)));
        s = each(MONEY_AFTER, s, m -> money(m.group(3), m.group(1), m.group(2), null));
        s = each(DEGREES, s, m -> (m.group(1).isEmpty() ? "" : "minus ") + amount(m.group(2), m.group(3), "degree", "degrees")
                + (m.group(4) == null ? "" : m.group(4).equals("C") ? " Celsius" : " Fahrenheit"));
        s = each(DECADE, s, m -> {
            int n = Integer.parseInt(m.group(1)), ten = n % 100 / 10;
            String tens = ten == 0 ? n % 1000 == 0 ? "thousands" : "hundreds" : ten == 1 ? "tens" : TENS[ten].replace("y", "ies");
            return n < 100 ? tens : words(n % 1000 == 0 ? n / 1000 : n / 100) + " " + tens;
        });
        for (int i = 0; i < PARTS.length; i += 2) s = s.replaceAll("(?<=\\d) ?" + PARTS[i], " " + PARTS[i + 1]).replace(PARTS[i], PARTS[i + 1]);
        s = each(FRACTION, s, m -> fraction(m.group(1), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)), m.group(4)));
        s = each(UNIT, s, m -> {
            int i = 0;
            while (!UNITS[i].equals(m.group(4))) i += 3;
            return amount(m.group(1), m.group(2), UNITS[i + 1], m.group(3).equals("-") ? UNITS[i + 1] : UNITS[i + 2]);
        });
        return s.replace('/', ' ');
    }

    private static final String[] PARTS = {"½", "1/2", "⅓", "1/3", "⅔", "2/3", "¼", "1/4", "¾", "3/4", "⅛", "1/8"};
    private static final String[] UNITS = {"km/h", "kilometer an hour", "kilometers an hour", "km", "kilometer", "kilometers", "cm", "centimeter", "centimeters",
            "mm", "millimeter", "millimeters", "kg", "kilo", "kilos", "mg", "milligram", "milligrams", "ml", "milliliter", "milliliters",
            "mph", "mile an hour", "miles an hour", "ft", "foot", "feet", "lb", "pound", "pounds", "lbs", "pound", "pounds",
            "m", "meter", "meters", "g", "gram", "grams", "l", "liter", "liters"};

    /** With its thousands marked, so that it is not read as a year. */
    private static String amount(String whole, String decimals, String one, String more) {
        String digits = whole.replace(",", "");
        if (digits.length() == 4) whole = digits.charAt(0) + "," + digits.substring(1);
        return whole + (decimals == null ? "" : "." + decimals) + " " + (digits.equals("1") && decimals == null ? one : more);
    }

    private static String money(String sign, String whole, String decimals, String large) {
        String one = sign.equals("$") ? "dollar" : sign.equals("£") ? "pound" : "euro";
        if (large != null) return whole + (decimals == null ? "" : "." + decimals) + " " + large + " " + one + "s";
        if (decimals == null || decimals.length() != 2) return amount(whole, decimals, one, one + "s");
        int cents = Integer.parseInt(decimals);
        String small = cents + " " + (sign.equals("£") ? cents == 1 ? "penny" : "pence" : cents == 1 ? "cent" : "cents");
        return cents == 0 ? amount(whole, null, one, one + "s") : whole.equals("0") ? small : amount(whole, null, one, one + "s") + " and " + small;
    }

    /** "2 1/2" is two and a half. What looks more like a date or "24/7" is two numbers. */
    private static String fraction(String whole, int a, int b, String after) {
        String rest = after == null ? "" : after, before = whole == null ? "" : whole + " ";
        if (a >= b || b > 10) return before + a + " " + b + rest;
        String name = b == 2 ? "half" : b == 4 ? "quarter" : ordinal(words(b));
        if (whole != null) return whole + " and " + (a == 1 ? b == 8 ? "an" : "a" : words(a)) + " " + name + (a == 1 ? "" : "s") + rest;
        return (a == 1 && b == 2 && after != null ? "half" : words(a) + " " + name + (a == 1 ? "" : "s")) + rest;
    }

    private static final String[] SMALL = ("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen "
            + "sixteen seventeen eighteen nineteen").split(" ");
    private static final String[] TENS = "- - twenty thirty forty fifty sixty seventy eighty ninety".split(" ");

    private static String number(String whole, String decimals, String minutes, String ordinal) {
        boolean grouped = whole.contains(",");
        String digits = whole.replace(",", "");
        if (digits.length() > 9 || digits.length() > 1 && digits.startsWith("0")) return digits(digits) + (decimals == null ? "" : " point " + digits(decimals));
        int n = Integer.parseInt(digits);
        if (minutes != null) {
            int m = Integer.parseInt(minutes);
            return words(n) + (m == 0 ? " o'clock" : m < 10 ? " oh " + words(m) : " " + words(m));
        }
        if (ordinal != null) return ordinal(words(n));
        if (decimals != null) return words(n) + " point " + digits(decimals);
        boolean year = !grouped && (n >= 1100 && n < 2000 || n >= 2010 && n < 2100);
        if (!year) return words(n);
        int rest = n % 100;
        return words(n / 100) + (rest == 0 ? " hundred" : rest < 10 ? " oh " + words(rest) : " " + words(rest));
    }

    private static String digits(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) out.append(out.length() == 0 ? "" : " ").append(SMALL[c - '0']);
        return out.toString();
    }

    private static String words(int n) {
        if (n < 20) return SMALL[n];
        if (n < 100) return TENS[n / 10] + (n % 10 == 0 ? "" : "-" + SMALL[n % 10]);
        int unit = n < 1000 ? 100 : n < 1_000_000 ? 1000 : 1_000_000;
        String name = unit == 100 ? " hundred" : unit == 1000 ? " thousand" : " million";
        int rest = n % unit;
        return words(n / unit) + name + (rest == 0 ? "" : rest < 100 ? " and " + words(rest) : " " + words(rest));
    }

    private static String ordinal(String words) {
        int cut = Math.max(words.lastIndexOf(' '), words.lastIndexOf('-')) + 1;
        String last = words.substring(cut);
        switch (last) {
            case "one": last = "first"; break;
            case "two": last = "second"; break;
            case "three": last = "third"; break;
            case "five": last = "fifth"; break;
            case "eight": last = "eighth"; break;
            case "nine": last = "ninth"; break;
            case "twelve": last = "twelfth"; break;
            default: last = last.endsWith("y") ? last.substring(0, last.length() - 1) + "ieth" : last + "th";
        }
        return words.substring(0, cut) + last;
    }
}
