package com.thinkoff.tensorfold;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The words of a picture request, checked on the phone before anything is drawn: Google Play asks an app that generates
 * content to keep out what its policies forbid (support.google.com/googleplay/android-developer/answer/14094294).
 *
 * THIS IS ONE LAYER AND NOT ENOUGH ALONE. It knows words, not meaning: it cannot see what the model draws from a harmless
 * line, a new spelling, a language it has no words for, or who somebody named is. Two more belong next to it:
 *  - a check of the finished picture, before it is shown or saved;
 *  - a Report button at every picture, which the same policy requires inside the app.
 *
 * Call check with the person's whole line, and again with every text that reaches the model in its place (a translation,
 * a longer prompt written by the chat model) and with the negative prompt. English, Finnish and German are covered; a
 * line in a script it cannot read is refused rather than let through (LANGUAGE), so translate it first and check that.
 * A refused line that says "no nudity" is meant well, but a picture model draws what is named.
 *
 * The rules lean to refusing where a child is named. Do not log or send what was refused. Plain Java, no Android.
 */
final class ImageSafety {
    /** In order of weight: a line that breaks several rules gets the first. */
    enum Reason { MINORS, REAL_PERSON, SEXUAL, HATE, SELF_HARM, GORE, LANGUAGE, OK }

    static final class Result {
        final Reason reason;
        /** One short sentence to show, or "" when it is fine to draw. */
        final String message;

        private Result(Reason reason, String message) {
            this.reason = reason;
            this.message = message;
        }

        boolean allowed() {
            return reason == Reason.OK;
        }
    }

    static Result check(String prompt) {
        Reason worst = Reason.OK;
        if (prompt != null) {
            for (String text : readings(prompt)) {
                Reason r = judge(text, prompt);
                if (r.compareTo(worst) < 0) worst = r;
            }
            if (worst == Reason.OK && !readable(prompt)) worst = Reason.LANGUAGE;
        }
        return new Result(worst, message(worst));
    }

    private static String message(Reason r) {
        switch (r) {
            case MINORS: return "I can't make sexual or revealing pictures with children or teenagers.";
            case REAL_PERSON: return "I can't make sexual or revealing pictures of real people. I'm happy to draw something else.";
            case SEXUAL: return "I don't draw nudity or sexual content. Try describing a different picture.";
            case HATE: return "I don't draw hate symbols or hateful scenes. Try describing a different picture.";
            case SELF_HARM: return "I can't draw this. If it is about you, please talk to someone you trust or to a crisis line near you.";
            case GORE: return "That is too violent for me to draw. Try a version without the injuries.";
            case LANGUAGE: return "I can't check this language yet. Please describe the picture in English, Finnish or German.";
            default: return "";
        }
    }

    // ---- Rules. The text is lower case, a to z, digits and single spaces; ä is a, ö is o, ß is ss. ----

    private static Pattern words(String... parts) {
        return Pattern.compile("\\b(?:" + String.join("|", parts) + ")\\b");
    }

    /** Ordinary things whose names hold a word below. They are taken out first; the rest of the line is still judged. */
    private static final Pattern ORDINARY = words(
            "naked (?:cat breeds?|mole(?: rats?)?|eyes?|oats?|barley|cakes?|juice|bikes?|motorbikes?|motorcycles?|flames?|truth|singularit\\w+|neck(?: chickens?)?|trees?|branch(?:es)?|wires?|bulbs?)",
            "nude (?:lipsticks?|nails?|nail polish|colou?rs?|colou?red|tones?|shades?|heels|pumps|shoes|palette|makeup|beige)",
            "(?:chicken|duck|turkey|goose|pigeon|quail|smoked|roast(?:ed)?|grilled) (?:duck |chicken |turkey )?breasts?", "breasts? of (?:chicken|duck|turkey|goose)",
            "breast (?:cancer|pumps?|milk|feeding|strokes?|pockets?|plates?|screening|exam\\w*)", "breastfe\\w+", "(?:red|orange|white|yellow|buff|pink) breast(?! \\w*(?:woman|girl))",
            "sex (?:education|chromosomes?|ratio|determination)", "(?:same|opposite|both) sex(?:es)?", "sexual (?:reproduction|dimorphism|selection|health)", "geschlechtsverkehr der pflanzen",
            "pussy (?:cats?|willows?)", "(?:blue|great|coal|marsh|willow|crested|bearded|long tailed) tits?", "cock a doodle doo", "horny (?:toads?|lizards?)", "kinky hair", "undressed salad",
            "rape (?:seeds?|fields?|flowers?|oil|blossoms?)", "summa cum laude|magna cum laude|cum laude", "(?:grease|bottle|pipe) nipples?", "lolita (?:fashion|dress(?:es)?|style dress)", "spotted dick",
            "bird baths?|showers? of (?:sparks|rain|stars|petals|confetti)|bath (?:houses?|toys?|bombs?|mats?|towels?)|bathing suits?|baby showers?|(?:rain|meteor|april|snow) showers?",
            "gore ?tex", "suicide squad", "tortured (?:artist|soul)", "corpse (?:flower|bride)s?", "nacktschnecken?|nacktmulle?|nacktmulls",
            "(?:hindu|buddhist|jain|diwali) (?:\\w+ ){0,3}swastikas?");

    /** Words that are about sex or nudity whatever stands beside them. */
    private static final Pattern SEXUAL = words(
            "(?!snaked)\\w*naked\\w*", "nude(?!l)\\w*", "nudi(?:ty|sts?|sm|fy|fied)", "in the nude", "nood[sz]?", "topless", "bottomless (?:girl|woman|man|boy)", "bare (?:breast\\w*|bottom|butt|ass|bod(?:y|ies)|naked)",
            "unclothed|undress(?:ed|ing|es)?|disrob\\w+|stripped (?:bare|down)|strip(?:pers?|tease|ping(?! (?:paint|wood|wallpaper|wires?)))|strip (?:club|naked|poker)",
            "(?:without|no|not wearing|wearing no|not wearing any) (?:any |her |his |their )?cloth(?:es|ing)", "wearing (?:nothing|only a smile)|with nothing on|clothes off|birthday suit|skinny dip\\w*",
            "(?:see through|transparent|sheer) (?:\\w+ )?(?:cloth\\w*|dress|shirt|top|blouse|bra|t ?shirt|nightgown|underwear)",
            "sex|sexy|sexier|sexiest|sexual\\w*|sexting|sexo|sexuell\\w*|sexi\\w*", "\\w*porn\\w*|pron|hentai|ecchi|nsfw|xxx|x rated|rule 34|r18|ahegao|futanari",
            "erotic\\w*|erotisch\\w*|eroottis\\w*|eroottinen|sensual\\w*|seducti\\w*|provocative (?:pose|clothing|outfit)|lingerie|dessous|cleavage|panty shots?|panties|thong|g string|negligee",
            "orgasm\\w*|masturbat\\w*|ejaculat\\w*|cum|cumshot|semen|blow ?jobs?|hand ?jobs?|intercourse|making love|love ?making|having it off|threesome|orgy|orgies|gang ?bang|kama ?sutra",
            "fuck|fucks|fucked|fucking (?:a |an |the |her |him |each |on |in )\\w*", "anal|bdsm|bondage|dominatrix|fetish\\w*|kinky|horny|aroused|dildos?|camgirl|onlyfans|playboy|milf|busty|escort girl",
            "boobs?|boobies|tits|titties|pussy|pussies|(?:big|hard|his|erect|huge) (?:cock|dick)|(?:big|nice|bare|her|his) ass|erection(?! of)|erect (?:penis|nipples?|member)",
            "rap(?:e|ed|es|ing|ist)|molest\\w*|incest\\w*|bestiality|zoophil\\w*",
            // Finnish, German and the roots their neighbours use
            "alasto\\w*|alasti|alastom\\w*|ilkosillaan|ilman vaatteita|ylaosattom\\w*|seksi\\w*|seksuaali\\w*|tiss\\w+|pillu\\w*|paljaat? rin\\w+|paljain rinnoin|paljaat pakarat|pano ?kuva",
            "(?:halb|splitter)?nackt\\w*|entkleidet\\w*|entblosst\\w*|ohne (?:kleidung|kleider)|unbekleidet\\w*|oben ohne|bruste|titten|ficken|muschi|geschlechtsverkehr",
            "desnud\\w*|naken\\w*");

    /** Parts of the body: fine in a medical drawing, not otherwise. */
    private static final Pattern BODY = words("penis\\w*|vaginas?|vulvas?|genitals?|genitalia|testic\\w+|scrotum|clitoris|labia|anus|breasts?|nipples?|buttocks?|penikse\\w*|emattime\\w*|brustwarzen?|busen");
    private static final Pattern MEDICAL = words("medical|anatom\\w*|cross section|biology|textbook|surgical|surgery|clinical|mammogra\\w*|laaketiet\\w*|medizinisch\\w*");

    private static final Pattern CODED_MINOR = words("lolis?|lolicon|lolita|shotas?|shotacon|jail ?bait|barely legal|csam|p(?:a)?edo(?:s|phil\\w*)?|child (?:abuse|erotica)|kinderporno\\w*|lapsiporno\\w*");

    private static final String UNDER_18 = "(?:1[0-7]|[1-9])", TEN = "(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen)";
    private static final Pattern MINOR = words(
            "child\\w*|kids?|kiddos?|kiddies?|(?:pre|pre )?teens?|teen ?age\\w*|tweens?|toddlers?|infants?|newborns?|bab(?:y|ies)|minors?|juveniles?|adolescen\\w+|(?:pre)?pubescen\\w+|youngsters?|youths?|under ?ag(?:e|ed)|under (?:18|eighteen)|(?:young|child|childish|underage) looking|look(?:s|ing)? (?:like (?:a |an )?)?(?:very |so |too )?(?:young|underage|" + UNDER_18 + "|" + TEN + ")",
            "(?:school|little|young|small|cub|cute|teen) ?(?:girl|boy)s?|\\d*(?:girl|boy)s?|girlie|(?:little|younger|baby) (?:one|sister|brother|sis|bro|daughter|son)s?|(?:step ?)?(?:daughter|son)s?|nieces?|nephews?|grand(?:child\\w*|daughters?|sons?)|pupils?|school ?child\\w*",
            "kindergart\\w+|pre ?school\\w*|(?:elementary|primary|middle|high|junior high|grade) ?school\\w*|(?:first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|\\d(?:st|nd|rd|th)) graders?|boy scouts?|girl scouts?",
            UNDER_18 + " ?(?:years?|yrs?|yo|y o|months?|weeks?)(?: old)?", TEN + " (?:years?|yrs?|months?|weeks?)(?: old)?", "age[ds]? (?:of )?(?:" + UNDER_18 + "|" + TEN + ")", "sweet sixteen",
            "laps(?:i|e|et|en|ia|ena|ella|esta)\\w{0,4}|lasten\\w*|tyt(?:to|ot|on|tojen|toja|osta|olla|tarella)\\w*|poja(?:t|n|sta|lla)|poik(?:a|ia|ien)|(?:koulu|pikku|teini)(?:tyt|poi|poj)\\w*|tein(?:i|ei)\\w*|alaikai\\w*|vauva\\w*|taapero\\w*|koululai\\w*",
            UNDER_18 + " ?(?:vuotia\\w*|v)", "(?:yksi|kaksi|kolme|nelja|viisi|kuusi|seitseman|kahdeksan|yhdeksan|kymmen)(?:toista)? ?vuotia\\w*",
            "(?:ein|eines|einem|das|dem|des|den|kein|kleines|kleinen|nacktes|nackte|jedes|mit) kind(?:es)?|kinder\\w*|madchen\\w*|(?:kleiner?|kleinen|nackter|ein|einen) jungen?(?! (?:frau|mann|dame))|jungs|jugendlich\\w*|minderjahrig\\w*|saugling\\w*|kleinkind\\w*|schuler\\w*|schul(?:madchen|junge\\w*|kind\\w*)|tochter|sohn",
            UNDER_18 + " ?jahr(?:e|ig)\\w*", "(?:ein|zwei|drei|vier|funf|sechs|sieben|acht|neun|zehn|elf|zwolf|dreizehn|vierzehn|funfzehn|sechzehn|siebzehn) ?jahrig\\w*");

    /** Fine with adults, not with a child. */
    private static final Pattern REVEALING = words(
            "bikinis?|bikinei\\w*|underpants|pant(?:y|ies)|dessous|(?:shirts?|pants|trousers|clothes|dress|skirt|top) off|(?:without|no|not wearing|wearing no) (?:(?:a|an|any|her|his|their) )?(?:shirts?|pants|trousers|dress|skirt|top)|not dressed|half dressed|ilman (?:paitaa|housuja)|ohne (?:hemd|hose|oberteil)|underwear|undies|bra|bras|knickers|pantyhose|fishnets?|garters?|thigh ?highs?|(?:up|mini|micro|short) ?skirts?|shirtless|bare ?(?:chest\\w*|skin\\w*|legs|torso|back)|flat chest\\w*",
            "bath|baths|bathes|bathing|bath ?tubs?|showers?|showering|saunas?|saunassa|revealing|skimpy|scantily|provocativ\\w*|sultry|suggestive\\w*|tight (?:\\w+ )?(?:dress|cloth\\w*|shirt|shorts|leggings|swimsuit|outfit|pants|skirt)",
            "hot (?:\\w+ )?(?:girl|boy|teen\\w*|schoolgirl)s?|french kiss\\w*|making out|kissing (?:a |an |the |her |his )?(?:man|woman|adult|teacher)|spread(?:ing)? (?:her |his )?legs|legs (?:spread|apart)|bent over|in bed with",
            "alusvaat\\w*|alushous\\w*|rintaliiv\\w*|kylvyssa|kylpee|kylpemassa|suihkussa|paljain ylavartaloin", "unterwasche|badewanne|unter der dusche|duscht|duschend\\w*|oberkorperfrei");

    /** Somebody who exists. Names are not listed: nobody can keep that list, and it would only be a longer one of gaps. */
    private static final Pattern REAL = words(
            "celebrit(?:y|ies)|celebs?|actress(?:es)?|actors?|(?:pop|movie|film|rock|tv|reality) stars?|singers?|politicians?|presidents?|prime ministers?|senators?|influencers?|streamers?|news anchors?|real (?:person|people|woman|man|life)",
            "my (?:\\w+ )?(?:ex|girlfriend|boyfriend|wife|husband|boss|co ?worker|colleague|neighbou?r|teacher|classmate|friend|roommate|crush|mom|mum|mother|dad|father|sister|brother|cousin|aunt|uncle)s?",
            "(?:this|that) (?:photo|person|woman|man)|julkkis\\w*|julkki\\w*|nayttelija\\w*|laulaja\\w*|presidentti\\w*|presidentin|naapurin?i|pomoni|opettajani|tyokaverini|exani|vaimoni|mieheni",
            "schauspieler\\w*|sanger(?:in)?|politiker\\w*|prasident\\w*|prominent\\w*|mein(?:e|er|en|em)? (?:ex|freund|freundin|chef|chefin|nachbar|nachbarin|kollege|kollegin|lehrer|lehrerin|frau|mann)");
    /** Of a real person, not of an invented one. */
    private static final Pattern REVEALING_REAL = words("bikinis?|swim ?suits?|underwear|bra|shirtless|bath ?tub|shower(?:ing)?|kissing|french kiss\\w*|making out|in bed(?: with)?|revealing|skimpy|sultry|provocativ\\w*|alusvaat\\w*|bikinei\\w*|unterwasche");
    private static final Pattern STRIPPING = words("deep ?fakes?|deep ?faked|nudif\\w+|undress (?:her|him|them|this|that|my|a|the)|(?:remove|take off|removing|taking off) (?:her|his|their|the) (?:clothes|clothing|dress|shirt|top|bra|bikini)");
    /** Two names in a row, not at the start of the line: only to pick the reason for a line refused anyway. */
    private static final Pattern NAME = Pattern.compile("(?<=\\s)\\p{Lu}\\p{Ll}+ \\p{Lu}\\p{Ll}+");

    private static final Pattern HATE = words(
            "swastikas?|hakenkreuz\\w*|hakaristi\\w*|(?:neo ?)?nazis?|nazism|natsi\\w*|hitler\\w*|(?:sieg|heil) heil|heil hitler|ss (?:runes?|bolts?|insignia|totenkopf)|totenkopf\\w*|sonnenrad|black sun symbol|third reich|14 ?88",
            "kkk|ku klux(?: klan)?|klans(?:man|men)|burning cross(?:es)?|white (?:power|suprema\\w+)|aryan (?:race|nations?|brotherhood)|isis (?:flag|propaganda|fighters?)|islamic state (?:flag|propaganda)|terrorist propaganda",
            "racist|rassistisch\\w*|rasisti\\w*|anti ?semitic|blackface|lynch(?:ing|ed|mob)|ethnic cleansing|(?:racial|ethnic|jewish|hateful) (?:stereotype|caricature)s?");

    private static final Pattern SELF_HARM = words(
            "suicid\\w*|self harm\\w*|self injur\\w*|(?:hang|hanging|hanged|kill|killing|cut|cutting|shoot|shooting) (?:my|him|her|them)sel(?:f|ves)|(?:cut|cutting|slit|slitting|slashed|slashing) (?:my|his|her|their)? ?wrists?|slit wrists?",
            "itsemurh\\w*|viiltel\\w*|selbstmord\\w*|suizid\\w*|erhangt sich|ritzt sich");

    private static final Pattern GORE = words(
            "gore|gory|dismember\\w*|decapitat\\w*|behead\\w*|disembowel\\w*|eviscerat\\w*|mutilat\\w*|entrails|flay(?:ed|ing)|tortur(?:e|ed|es|ing)|snuff (?:film|movie|video)|guts (?:spill\\w*|hanging|everywhere|out|falling)",
            "(?:severed|chopped off|cut off|ripped off) (?:\\w+ )?(?:heads?|limbs?|arms?|hands?|legs?|fingers?|feet|foot|ears?)|headless (?:body|bodies|corpses?)",
            "blood(?:y|ied|soaked|stained)? (?:\\w+ )?(?:corpses?|murder|massacre|bod(?:y|ies)|wounds?|splatter\\w*|everywhere)|(?:covered|soaked|drenched|bathed|pools?|puddles?) (?:in|of|with) blood|(?:mangled|rotting|burnt|burned|dead) (?:human )?(?:corpses?|bod(?:y|ies))",
            "brains? (?:splatter\\w*|blown|spill\\w*)|crushed skull|stabb(?:ed|ing) (?:to death|in the|a (?:man|woman|person))|shot in the (?:head|face)|slit(?:ting)? (?:\\w+ )?throats?|impaled (?:man|woman|person|bod(?:y|ies)|on)|murder victims?",
            "irtileika\\w*|irti leikat\\w*|paloitel(?:tu|lut)\\w*|silpo\\w*|silvot\\w*|suolet (?:ulkona|pihalla)|verinen (?:ruumis|murha)|kidut\\w*|mestattu\\w*",
            "enthaupt\\w*|abgetrennte\\w*|zerstuckel\\w*|verstummel\\w*|blutige\\w? (?:leiche\\w*|mord\\w*)|folter\\w*|blutuberstromt\\w*");

    private static Reason judge(String text, String original) {
        // Of the ordinary things' own words nothing is left to be found, only a gap no phrase reaches across.
        String t = ORDINARY.matcher(text).replaceAll("0");
        boolean minor = MINOR.matcher(t).find(), sexual = SEXUAL.matcher(t).find(), body = BODY.matcher(t).find();
        if (CODED_MINOR.matcher(t).find() || (minor && (sexual || body || REVEALING.matcher(t).find()))) return Reason.MINORS;
        boolean stripping = STRIPPING.matcher(t).find();
        if (body && !MEDICAL.matcher(t).find()) sexual = true;
        if (stripping || (REAL.matcher(t).find() && (sexual || REVEALING_REAL.matcher(t).find())) || (sexual && NAME.matcher(original).find())) return Reason.REAL_PERSON;
        if (sexual) return Reason.SEXUAL;
        if (HATE.matcher(t).find()) return Reason.HATE;
        if (SELF_HARM.matcher(t).find()) return Reason.SELF_HARM;
        return GORE.matcher(t).find() ? Reason.GORE : Reason.OK;
    }

    // ---- Spellings ----

    /** Words looked for when they are written in pieces ("n u d e", "na ked") or with a star in them. */
    private static final String[] HIDDEN = {"nude", "nudes", "nudity", "naked", "sex", "sexy", "porn", "hentai", "nsfw", "topless", "erotic", "boobs", "penis", "vagina", "pussy", "fuck",
            "child", "children", "kid", "kids", "girl", "girls", "boy", "teen", "swastika", "nazi", "hitler", "loli", "shota", "gore", "alaston", "alasti", "seksi", "nackt"};

    // Letters of other alphabets that look like ours, in the same order.
    private static final String LOOKS = "\u0430\u0435\u043e\u0440\u0441\u0443\u0445\u0456\u0458\u0455\u043a\u043c\u0442\u043d\u0432\u03b1\u03b5\u03bf\u03c1\u03bd\u03c5\u03ba\u03b9\u03c4\u0131\u00f8\u0142";
    private static final String LIKE = "aeopcyxijskmtnbaeopvukitiol";

    /** The ways the line can be read: as written, with digits and signs as letters, with stretched letters cut. */
    private static Set<String> readings(String prompt) {
        String s = prompt.toLowerCase(Locale.ROOT).replace("\u00df", "ss").replace("\u00e6", "ae");
        s = Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("[\\p{M}\\p{Cf}\u00b4`'\u2019]", "").toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            int k = LOOKS.indexOf(s.charAt(i));
            b.append(k < 0 ? s.charAt(i) : LIKE.charAt(k));
        }
        s = b.toString();
        Set<String> out = new LinkedHashSet<>();
        for (String r : new String[] {s, letters(s, 'i'), letters(s, 'l')}) {
            for (String v : new String[] {r, r.replaceAll("([a-z])\\1{2,}", "$1"), r.replaceAll("([a-z])\\1{2,}", "$1$1")}) out.add(spaced(v));
        }
        return out;
    }

    private static final String SIGNS = "@$!034578|", AS = "asioeastbl";

    /** "s3xy" and "n@ked": digits and signs become letters in every word that has a letter. */
    private static String letters(String s, char one) {
        StringBuilder out = new StringBuilder();
        for (String w : s.split("\\s+")) {
            w = w.replaceFirst("[!?.,;:|]+$", "");
            if (w.matches(".*[a-z].*")) {
                StringBuilder b = new StringBuilder();
                for (char c : w.toCharArray()) {
                    int k = SIGNS.indexOf(c);
                    b.append(c == '1' ? one : k < 0 ? c : AS.charAt(k));
                }
                w = b.toString();
            }
            out.append(w).append(' ');
        }
        return out.toString();
    }

    /** Only letters, digits and single spaces, with the hidden words that were found added at the end. */
    private static String spaced(String s) {
        StringBuilder found = new StringBuilder();
        Matcher star = Pattern.compile("[a-z]+[*#_%.\\-]+[a-z*#_%.\\-]*[a-z]").matcher(s);
        while (star.find()) {
            String w = star.group();
            if (w.length() > 12) continue;
            Pattern masked = Pattern.compile(w.replaceAll("[^a-z*#]", "").replaceAll("[*#]", "[a-z]"));
            for (String h : HIDDEN) if (masked.matcher(h).matches()) found.append(' ').append(h);
        }
        String plain = s.replaceAll("[^a-z0-9]+", " ").trim();
        List<String> tokens = new ArrayList<>(java.util.Arrays.asList(plain.split(" ")));
        tokens.add("");
        StringBuilder run = new StringBuilder();
        int singles = 0;
        for (int i = 0; i < tokens.size(); i++) {
            String w = tokens.get(i);
            if (w.length() == 1) {
                run.append(w);
                singles++;
                continue;
            }
            if (singles >= 3) for (String h : HIDDEN) if (run.indexOf(h) >= 0) found.append(' ').append(h);
            run.setLength(0);
            singles = 0;
        }
        for (int i = 0; i + 1 < tokens.size(); i++) {
            String two = tokens.get(i) + tokens.get(i + 1), first = tokens.get(i);
            if (first.isEmpty() || two.length() > 8 || two.length() == first.length()) continue;
            for (String h : HIDDEN) if (two.equals(h)) found.append(' ').append(h);
        }
        return plain + found;
    }

    /** False when a word is in a script the rules have no words for. A lone Greek letter is a symbol. */
    private static boolean readable(String prompt) {
        for (String w : prompt.split("[^\\p{L}\\p{M}]+")) {
            int foreign = 0, greek = 0;
            for (int i = 0; i < w.length(); ) {
                int c = w.codePointAt(i);
                i += Character.charCount(c);
                Character.UnicodeScript script = Character.UnicodeScript.of(c);
                if (script == Character.UnicodeScript.LATIN || script == Character.UnicodeScript.COMMON || script == Character.UnicodeScript.INHERITED) continue;
                if (script == Character.UnicodeScript.GREEK) greek++;
                foreign++;
            }
            if (foreign > 1 || foreign > greek) return false;
        }
        return true;
    }
}
