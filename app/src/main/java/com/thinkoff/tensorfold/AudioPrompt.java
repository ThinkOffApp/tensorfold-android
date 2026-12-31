package com.thinkoff.tensorfold;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Does a line in the chat ask to generate a sound effect or music clip, and of what: "make a sound of rain on a tent",
 * "generate calm piano music", "tee ääni sateesta teltalla", "mach ruhige Klaviermusik". Only explicit audio-creation
 * forms count; playback commands ("play music"), lyrics ("write a song about"), code ("make a music player app"), other
 * things that have sound or are about it ("make a snake game with sound", "a quiz about music"), pictures (ImagePrompt),
 * multi-step story requests ("make a story with pictures and sound") and idioms ("make a sound argument") return null
 * and go to the chat model as before. Plain Java, tested off the phone.
 */
final class AudioPrompt {
    static final String KIND_SFX = "sfx";
    static final String KIND_MUSIC = "music";
    static final int MIN_SECONDS = 2;
    static final int MAX_SECONDS = 120;
    /** Longer than this is a text to work on, not an audio prompt. */
    static final int MAX_LENGTH = 1000;

    /** What the Create menu puts into the message field. Whatever follows is the sound itself, a "rainy app story" too. */
    static final String BEGIN_SOUND = "Make a sound of ", BEGIN_MUSIC = "Make music: ";

    /** What to generate, in the person's own words. */
    final String description;
    /** Either {@link #KIND_SFX} ("sfx") or {@link #KIND_MUSIC} ("music"). */
    final String kind;
    /** Requested whole-second duration clamped to [2, 120], or 0 when no duration was specified (use model default). */
    final int seconds;
    /** The language it was asked in, "en", "fi" or "de": Stable Audio 3 Small reads English prompts best. */
    final String language;

    private AudioPrompt(String description, String kind, int seconds, String language) {
        this.description = description;
        this.kind = kind;
        this.seconds = seconds;
        this.language = language;
    }

    private static Pattern re(String s) {
        return Pattern.compile(s, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL);
    }

    private static final String END = "(?![\\p{L}\\p{N}])";

    // ---- Exclusions: code, playback/recording controls, stories, lyrics, non-audio idioms ----

    private static final Pattern CODE = re("```|</?[a-z][^>]*>|[{};]\\s*$|\\bon[A-Z]\\w+\\("
            + "|(?<!\\p{L})(?:html5?|css|javascript|typescript|python|kotlin|java|swift|rust|c\\+\\+|web ?audio|tone\\.js|ffmpeg|sox|pydub|numpy|scipy|midi code|canvas|react|flutter|android app)" + END
            + "|\\b(?:in|with|using|via|as) (?:code|python|js|javascript|html|css|java|c\\+\\+|rust|swift|web audio)" + END
            + "|(?<!\\p{L})(?:koodilla|koodina|pythonilla|html:llä|mit code|in python|mit javascript)" + END);

    private static final Pattern APP_OR_TOOL = re("\\b(?:music|audio|sound|mp3|wav|podcast|radio|media) (?:player|app|application|website|web ?page|site|editor|recorder|converter|downloader|library|playlist|list|chart|board|visualizer|widget|plugin|bot)" + END
            + "|\\b(?:soundboard|synthesizer app|drum machine app|playlist|soittolista|musiikkisoitin|äänisoitin|äänisovellus|musik-?app|musikplayer|audioplayer|klangbrett|wiedergabeliste)" + END);

    /** Story / multi-media / multi-step requests belong to chat or Dreamworld, not a single sound clip. */
    private static final Pattern MULTI_TASK = re("\\b(?:bedtime |short |illustrated )?stor(?:y|ies)\\b|\\btarina\\p{L}*|\\bgeschichte\\b"
            + "|\\b(?:pictures?|images?|photos?|video|animation|narration|lyrics|poem|essay|script|kuv(?:a|ia|ien)|tarina|bilder|geschichte|liedtext)\\b"
            + "|\\band (?:then )?(?:write|explain|tell|describe|translate|post|send|share|email|draw|paint) (?:it|me|us|a|an|the|this|what|how|why)\\b"
            + "|^(?:(?:or|and|oder|und|tai|ja) )");

    /** After one of the two beginnings only these say that more than a sound is wanted. */
    private static final Pattern BEGUN = re("^(?:(make a sound of)|make music ?:) (.+)$");
    private static final Pattern BEGUN_MORE = re("```|</?[a-z][^>]*>|[{};]\\s*$"
            + "|\\b(?:in|with|using|via|as) (?:code|python|js|javascript|html|css|java|c\\+\\+|web audio)" + END
            + "|\\band (?:then )?(?:write|explain|tell|describe|translate|post|send|share|email|draw|paint) (?:it|me|us|a|an|the|this|what|how|why)\\b");

    /** The sound belongs to something on the page: "for the game", "when I tap". */
    private static final Pattern FOR_PAGE = re("\\b(?:for|in|into|to|on|onto) (?:the|my|this|our|that) (?:[\\p{L}-]+ )?(?:game|page|app|canvas|web ?site|site|animation|quiz|timer|clock|button|player|level|screen)" + END
            + "|\\b(?:when|whenever|every time|each time|if) (?:i|you|we|they|it|the|someone)" + END
            + "|\\b(?:for|to|in|into) (?:it|this|that)\\W*$|\\bon (?:every |each )?(?:tap|click|touch|hit|jump|win)" + END + "|\\bfor (?:each|every|all|both|when)" + END
            + "|^\\W*(?:please )?(?:make|create|generate) the (?!(?:sounds?|noises?|music)\\b)"
            + "|(?<!\\p{L})(?:peliin|sivulle|sovellukseen|kun (?:minä|sinä|se|painan|napautan)|f[üu]rs? (?:das |die |mein(?:e|en)? )?(?:spiel|seite|app)|wenn (?:ich|man|du|es|der|die|das))" + END);

    /** Playback, device controls, analysis, questions about sounds, lyrics. */
    private static final Pattern NOT_GEN = re("^(?:play|pause|stop|resume|skip|mute|unmute|turn (?:up|down)|increase|decrease|lower|raise|adjust|set|change|record|transcribe|convert|compress|trim|cut|split|edit|fix|clean|denoise|identify|recognize|find|search|download|share|send|explain|describe|how|what|why|when|where|who|which|did|does|do|is|are|was|were|write (?:a |the )?(?:song|lyrics)|recommend|suggest|list|don'?t|do not|never)" + END
            + "|^(?:soita|toista|pysäytä|nauhoita|äänitä|laita|säädä|kerro|selitä|kuvaile|miten|mikä|miksi|milloin|kuka|kirjoita (?:laulu|laulun|sanoitus)|suosittele|etsi|älä)" + END
            + "|^(?:spiel(?:e)?|stopp(?:e)?|pausier(?:e)?|nimm .* auf|aufnehmen|erklär(?:e)?|beschreib(?:e)?|wie|was|warum|wer|schreib(?:e)? (?:ein |einen )?(?:lied|song|liedtext)|empfiehl|suche|nicht)" + END);

    /** Idiomatic uses of "sound" as adjective ("a sound argument", "sound polite") or unrelated nouns. */
    private static final Pattern IDIOM = re("\\b(?:a |an |more |very |really |quite |pretty |so |too )?sound (?:argument|decision|investment|plan|advice|reason(?:ing)?|logic|judgment|judgement|mind|body|sleep|asleep|foundation|basis|policy|choice|principle|method|proof|case|business|strategy)" + END
            + "|\\bmake (?:it|this|that|me|us|them|my|our|the \\w+) sound\\b"
            + "|\\bsounds? (?:good|great|nice|fine|familiar|weird|strange|right|wrong|better|worse|interesting)" + END
            + "|\\bmake a (?:note|mental note|list|plan)\\b"
            + "|\\b(?:the|my|our) (?:sound|music|volume|audio|noise)\\b.*\\b(?:louder|quieter|softer|better|off|again|work(?:ing)?)\\W*$");

    // ---- What stands before "sound" or "music" has to describe it, and be nothing else that is wanted ----

    /** "A game WITH sound", "a quiz ABOUT music", "IT play music", "a game THAT HAS sound". */
    private static final Pattern OTHER_EN = re("\\b(?:with|without|about|for|from|to|into|onto|that|which|who|whose|where|when|while|because|if|by|using|via|as|than|not|but|plus"
            + "|include|includes|including|contain|contains|containing|featuring|having|adding|regarding|stop \\p{L}+ing|is|are|has|have|had|can|should|will"
            + "|i|you|he|she|we|they|it|them|him|me|us|this|these|those|my|your|our|his|her|their|its)\\b"
            + "|.\\b(?:plays?|makes?|uses?|emits?|produces?|gives?|adds?|needs?|wants?|triggers?)\\b");
    /** "Make people like music", "make me understand music", "a man playing music". */
    private static final Pattern OTHER_MUSIC_EN = re("\\b(?:plays?|playing|making|like|likes|love|loves|hate|enjoy|understand|learn|learning|hear|listen|appreciate|start|stop|turn|change|match|teach|teaching|studying)\\b"
            + "|\\b(?:off|out)$");
    /** "A summary OF jazz music", but not "a drop of water sound" or "a piece of calm music". */
    private static final Pattern OF_EN = re("(?<!\\b(?:drop|drops|herd|flock|pack|pair|bunch|group|crowd|piece|pieces|bit|kind|sort|type|clip|loop|track|gust|roll|burst|couple|bag|glass|sheet|pile|wave|stream|swarm|seconds|minutes|minute)) of\\b");
    /** "A comment ON music", "a cat making A sound"; "rain ON THE roof sound" stays. */
    private static final Pattern LOOSE_EN = re("(?<!\\b(?:power|switch|turn|light|log|sign|plug|fade))(?:^| )(?:in|on|at)$"
            + "|(?:^| )(?:a|an|the|some|any|no)$"
            + "|(?<!\\b(?:in|on|at|under|over|through|against|behind|near|inside|outside|down|across|around|of)) (?:a|an|the|some|any|no) ");
    private static final Pattern JOINED_EN = re("\\b(?:and|or|in|on|at)\\b");
    /** What the chat model writes or builds. A "text message sound" is a sound all the same. */
    private static final String THING_EN = "(?:games?|apps?|quiz(?:zes)?|timers?|clocks?|pages?|web ?sites?|sites?|programs?|scripts?|code|poems?|haikus?|tweets?|speech(?:es)?|answers?|apolog(?:y|ies)"
            + "|paragraphs?|complaints?|e-?mails?|letters?|messages?|repl(?:y|ies)|essays?|texts?|posts?|summar(?:y|ies)|articles?|reports?|reviews?|descriptions?|sentences?|questions?|notes?|captions?"
            + "|bios?|blogs?|responses?|invitations?|toasts?|verses?|limericks?|sonnets?|odes?|lists?|tables?|plans?|lessons?|courses?|presentations?|comments?|changes?|documents?|cvs?|resum[eé]s?"
            + "|jokes?|riddles?|recipes?|slogans?|headlines?|names?|words?|tales?|prayers?|eulog(?:y|ies)|statements?|requests?|obituar(?:y|ies)|dialogues?|quotes?|careers?)";
    private static final Pattern A_THING_EN = re("\\b" + THING_EN + "\\b"), LAST_THING_EN = re("\\b" + THING_EN + "$");

    /** "Compose" is said of texts too: the music has to be in what is composed, not in what it is about. */
    private static final Pattern MUSICAL_EN = re("\\b(?:music\\w*|melod\\w+|tunes?|songs?|lullab\\w+|beats?|jingles?|soundtracks?|scores?|themes?|symphon\\w+|sonatas?|concertos?|waltz\\w*|march|ballads?|tracks?|loops?|instrumentals?|anthems?"
            + "|fugues?|preludes?|nocturnes?|overtures?|etudes?|operas?|hymns?|riffs?|grooves?|pianos?|guitars?|violins?|cellos?|flutes?|harps?|strings|orchestra\\w*|choirs?|jazz\\w*|funk\\w*|rock|pop|techno|house|trance|ambient|classical|blues|folk"
            + "|metal|hip[ -]?hop|lo-?fi|edm|reggae|synth\\w*|drums?|bass|trumpets?|sax\\w*|organ)\\b");
    private static final Pattern A_PIECE_EN = re("^(?:something|anything|(?:(?:an?|the|one)\\s+)?(?:[\\p{L}-]+\\s+){0,3}piece)\\b.*");
    private static final Pattern ABOUT_EN = re("\\s(?:about|for|to|on|of|in|with|that|which|inspired|based|from|like)\\s.*$");

    private static final Pattern OTHER_FI = re("(?<!\\p{L})(?:jossa|joissa|joka|jotka|jonka|jolla|jolle|jota|on|kuunnella|kuulla|oppia|tietää|soittaa|opetella|opiskella|ymmärtää|ostaa|ladata|löytää"
            + "|peli|peliä|visa|visan|visaa|tietovisa\\p{L}*|sovellus|sovelluksen|ohjelma|ohjelman|esitelmä\\p{L}*|runo|runon|lause|lauseen|lista|listan|kysymyksiä|kysymykset|yhteenve\\p{L}+|tiivistelmä\\p{L}*|teksti|esitys|esityksen)" + END);
    private static final Pattern WRITTEN_FI = re("(?<!\\p{L})(?:runo|puhe|sähköposti|viesti|kirje|twiitti|teksti|haiku|loru|essee)n?" + END
            + "|(?<!\\p{L})(?:sanat|sanoituk\\p{L}*|sanoitus|vastaus|vastauksen|anteeksipyyn\\p{L}+|valitus|valituksen|hakemus|hakemuksen|postaus|postauksen)" + END);
    /** "Tee musiikki kovemmaksi", "haluan äänen pois". */
    private static final Pattern VOLUME_FI = re("(?<!\\p{L})(?:pois|päälle|takaisin|lisää|uudestaan|kovemma\\p{L}+|kovempaa|hiljaisemma\\p{L}+|hiljempaa|hiljemma\\p{L}+|paremma\\p{L}+)$");
    private static final Pattern WANT_FI = re("^\\s*(?:\\p{L}+[,!]?\\s+){0,3}?(?:haluan|haluaisin)" + END);

    private static final Pattern OTHER_DE = re("(?<!\\p{L})(?:mit|ohne|über|für|zu|zur|zum|aus|von|vom|im|in|am|an|auf|der|die|das|den|dem|des|mein\\p{L}*|dein\\p{L}*|unser\\p{L}*|dies\\p{L}*|wo|damit|hilfe)" + END);
    private static final Pattern WRITTEN_DE = re("(?<!\\p{L})(?:gedicht|rede|e-?mail|mail|brief|nachricht|antwort|tweet|entschuldigung|beschwerde|text|absatz|haiku|liedtext|post|beitrag|aufsatz|bewerbung|spruch|reim)" + END);
    private static final Pattern VOLUME_DE = re("\\s(?:lauter|leiser|aus|an|ab|weiter|wieder|stumm|schneller|langsamer|besser)$");
    private static final Pattern WANT_DE = re("^\\s*(?:\\p{L}+[,!]?\\s+){0,3}?ich (?:möchte|will|hätte|brauche)" + END);

    /** The words before "sound" or "music" say what it is like. */
    private static boolean describes(String before, boolean music) {
        return !OTHER_EN.matcher(before).find() && !OF_EN.matcher(before).find() && !LOOSE_EN.matcher(before).find()
                && !(music && OTHER_MUSIC_EN.matcher(before).find())
                && !(JOINED_EN.matcher(before).find() && A_THING_EN.matcher(before).find());
    }

    // ---- Lengths in words ----

    private static final java.util.Map<String, Integer> NUMBERS = numbers();
    private static final Pattern NUMBER = re("(?<![\\p{L}\\p{N}])((?:\\p{L}+[- ])?\\p{L}+)(?=[- ](?:seconds?|secs?|minutes?|mins?|sekun\\p{L}+|sek|minuut\\p{L}+|minuten?|min)" + END + ")");
    private static final Pattern A_MINUTE = re("\\ba minute(?=\\s+(?:of|long)\\b)|(?<=\\bfor )a minute(?=\\W*(?:please\\W*)?$)");

    private static java.util.Map<String, Integer> numbers() {
        java.util.Map<String, Integer> n = new java.util.HashMap<>();
        String[] en = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(" ");
        String[] enTens = "twenty thirty forty fifty sixty seventy eighty ninety".split(" ");
        String[] de = "eine zwei drei vier fünf sechs sieben acht neun zehn elf zwölf dreizehn vierzehn fünfzehn sechzehn siebzehn achtzehn neunzehn".split(" ");
        String[] deTens = "zwanzig dreißig vierzig fünfzig sechzig siebzig achtzig neunzig".split(" ");
        String[][] fi = {"yksi kaksi kolme neljä viisi kuusi seitsemän kahdeksan yhdeksän".split(" "),
                "yhden kahden kolmen neljän viiden kuuden seitsemän kahdeksan yhdeksän".split(" ")};
        for (int i = 0; i < 19; i++) {
            n.put(en[i], i + 1);
            n.put(de[i], i + 1);
        }
        for (int ten = 0; ten < 8; ten++) {
            n.put(enTens[ten], ten * 10 + 20);
            n.put(deTens[ten], ten * 10 + 20);
            for (int i = 0; i < 9; i++) {
                n.put(enTens[ten] + " " + en[i], ten * 10 + 21 + i);
                n.put((i == 0 ? "ein" : de[i]) + "und" + deTens[ten], ten * 10 + 21 + i);
            }
        }
        n.put("kymmenen", 10);
        for (String[] ones : fi) for (int i = 0; i < 9; i++) {
            n.put(ones[i], i + 1);
            n.put(ones[i] + "toista", i + 11);
            String ten = ones[i] + (ones == fi[0] ? "kymmentä" : "kymmenen");
            if (i > 0) n.put(ten, i * 10 + 10);
            for (int k = 0; i > 0 && k < 9; k++) n.put(ten + ones[k], i * 10 + 11 + k);
        }
        return n;
    }

    /** "Twenty seconds" as "20 seconds"; a recognizer writes either. */
    private static String digits(String t) {
        t = A_MINUTE.matcher(t).replaceAll("1 minute");
        t = t.replaceAll("(?iu)\\b(?:half a minute|(?:a )?half[- ]minute)\\b", "30 seconds")
                .replaceAll("(?iu)(?<!\\p{L})(?:puoli minuuttia|puolen minuutin)" + END, "30 sekunnin")
                .replaceAll("(?iu)(?<!\\p{L})(?:eine )?halben? minute" + END, "30 Sekunden");
        Matcher m = NUMBER.matcher(t);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String words = m.group(1).toLowerCase(Locale.ROOT).replace('-', ' ');
            Integer n = NUMBERS.get(words);
            String kept = "";
            if (n == null && words.indexOf(' ') > 0) {
                int last = words.indexOf(' ') + 1;
                n = NUMBERS.get(words.substring(last));
                kept = m.group(1).substring(0, last);
            }
            m.appendReplacement(out, Matcher.quoteReplacement(n == null ? m.group(1) : kept + n));
        }
        return m.appendTail(out).toString();
    }

    // ---- Duration extraction ----

    private static final Pattern DUR_MIN_EN = re("\\b(\\d{1,2})\\s*[- ]?(?:minutes?|mins?)" + END);
    private static final Pattern DUR_SEC_EN = re("\\b(\\d{1,3})\\s*[- ]?(?:seconds?|secs?|s)" + END);
    private static final Pattern DUR_MIN_FI = re("\\b(\\d{1,2})\\s*[- ]?(?:minuutin|minuuttia|minuutti|min)" + END);
    private static final Pattern DUR_SEC_FI = re("\\b(\\d{1,3})\\s*[- ]?(?:sekunnin|sekuntia|sekunti|sek|s)" + END);
    private static final Pattern DUR_MIN_DE = re("\\b(\\d{1,2})\\s*[- ]?(?:minuten|minute|min)" + END);
    private static final Pattern DUR_SEC_DE = re("\\b(\\d{1,3})\\s*[- ]?(?:sekunden|sekunde|sek|s)" + END);
    private static final Pattern DUR_TRAIL_EN = re("(?:,?\\s*(?:for|lasting|around|about)?\\s*\\b\\d{1,3}\\s*[- ]?(?:seconds?|secs?|s|minutes?|mins?)(?:\\s+long)?)+\\s*$");
    private static final Pattern DUR_LEAD_EN = re("^(?:(?:an?|the)\\s+)?\\d{1,3}\\s*[- ]?(?:seconds?|secs?|s|minutes?|mins?)(?:\\s+long)?\\s+(?:of\\s+)?");
    private static final Pattern DUR_TRAIL_FI = re("(?:,?\\s*\\b\\d{1,3}\\s*[- ]?(?:sekunnin|sekuntia|sekunti|sek|s|minuutin|minuuttia|minuutti|min)(?:\\s+pituinen|\\s+pitkä)?)+\\s*$");
    private static final Pattern DUR_LEAD_FI = re("^\\d{1,3}\\s*[- ]?(?:sekunnin|sekuntia|sekunti|sek|s|minuutin|minuuttia|minuutti|min)(?:\\s+pituinen|\\s+pituisen|\\s+pitkä)?\\s+");
    private static final Pattern DUR_TRAIL_DE = re("(?:,?\\s*(?:für|von|mit|lang)?\\s*\\b\\d{1,3}\\s*[- ]?(?:sekunden|sekunde|sek|s|minuten|minute|min)(?:\\s+lang)?)+\\s*$");
    private static final Pattern DUR_LEAD_DE = re("^(?:(?:ein(?:e[nrsm]?)?)\\s+)?\\d{1,3}\\s*[- ]?(?:sekunden|sekunde|sek|s|minuten|minute|min)(?:\\s+lang(?:e[nrsm]?)?)?\\s+");

    // ---- Language patterns ----

    private static final String TAIL = "\\s*(?:,?\\s*(?:please|for me|for us|kiitos|bitte|danke|thanks|thank you))*\\s*[.!?]*\\s*$";

    private static final String PLEASE_EN = "(?:(?:please|hey|hi|hello|ok(?:ay)?|so|now|then|just)[,!]?\\s+)*";
    private static final String ASK_EN = "^\\s*" + PLEASE_EN + "(?:(?:can|could|would|will)\\s+you\\s+(?:please\\s+|just\\s+)?"
            + "|i(?:\\s+want|\\s+need|'d\\s+like|\\s+would\\s+like)\\s+you\\s+to\\s+|let'?s\\s+|go\\s+ahead\\s+and\\s+)?" + PLEASE_EN;
    private static final String GEN_EN = "(?:make|create|generate|produce|render|synthesize|synthesise)";
    private static final String SFX_NOUN_EN = "(?:sound\\s+effects?|sfx|foley|audio\\s+clips?|audio|ambient\\s+sounds?|ambience|soundscape|noises?|sounds?)";
    /** Not a high score or a credit score. */
    private static final String SCORE = "(?:(?<=(?:film|movie|orchestral|orchestra|musical|music|cinematic|piano|string|epic|dramatic|ambient|western|horror) )score|score(?= for (?:an?|the|my|our) (?:[\\p{L}-]+ ){0,2}(?:film|movie|scene|trailer|western|play|musical|documentary)))";
    private static final String MUSIC_NOUN_EN = "(?:music(?:\\s+track|\\s+clip|\\s+loop)?|melod(?:y|ies)|tune|beat|jingle|soundtrack|" + SCORE + "|lullaby|background\\s+music|instrumental(?:\\s+track)?|synth\\s+track|backing\\s+track)";
    private static final String DUR_OPT_EN = "(?:\\d{1,3}\\s*[- ]?(?:seconds?|secs?|s|minutes?|mins?)\\s+(?:long\\s+)?(?:of\\s+)?)?";

    /** "compose a gentle lullaby melody" */
    private static final Pattern COMPOSE_EN = re(ASK_EN + "compose\\s+(?:(?:me|us)\\s+)?(.+?)" + TAIL);
    /** "make a [10 second] [ambient] sound [effect] of/: <desc>" */
    private static final Pattern SFX_OF_EN = re(ASK_EN + GEN_EN + "\\s+(?:(?:me|us)\\s+)?(?:(an?|the|some|one)\\s+)?"
            + DUR_OPT_EN + "((?:[\\p{L}\\d-]+\\s+){0,3}?)(" + SFX_NOUN_EN
            + ")\\s*(?:(of|like|for|with)\\s+|:\\s*)(.+?)" + TAIL);
    /** "make a [10s] crackling campfire sound [effect] [for 12 seconds]" */
    private static final Pattern SFX_BEFORE_EN = re(ASK_EN + GEN_EN + "\\s+(?:(?:me|us)\\s+)?(?:(?:an?|the|some|one)\\s+)?"
            + DUR_OPT_EN + "((?:[\\p{L}\\d'-]+\\s+){1,8}?)" + SFX_NOUN_EN + "(?:\\s+(?:for\\s+\\d{1,3}\\s*(?:seconds?|secs?|s|minutes?|mins?)))?" + TAIL);
    /** "make [10s] [calm piano] music of/for/: <desc>" */
    private static final Pattern MUSIC_OF_EN = re(ASK_EN + GEN_EN + "\\s+(?:(?:me|us)\\s+)?(?:(?:an?|the|some|one)\\s+)?"
            + DUR_OPT_EN + "((?:[\\p{L}\\d-]+\\s+){0,3}?)(" + MUSIC_NOUN_EN
            + ")\\s*(?:(of|with|like|for|in the style of)\\s+|:\\s*)(.+?)" + TAIL);
    /** "make [10s] calm piano music / lo-fi hip hop beat" */
    private static final Pattern MUSIC_BEFORE_EN = re(ASK_EN + GEN_EN + "\\s+(?:(?:me|us)\\s+)?(?:(?:an?|the|some|one)\\s+)?"
            + DUR_OPT_EN + "((?:[\\p{L}\\d'-]+\\s+){1,8}?)(" + MUSIC_NOUN_EN + ")(?:\\s+(?:for|of|in|with|like)\\s+.+?)?" + TAIL);

    private static final Pattern EMPTY_EN = re("^(?:(?:an?|the|some|new|another|more|less|better|louder|quieter|other|different|real|short|long|quick|nice|good|great|cool|simple|random|background|ambient|test|sample|audio|sound|music|clip|track|loop|effect|sfx|something|anything|whatever|it|this|that)\\s*)+$");

    // Finnish
    private static final String PLEASE_FI = "(?:(?:hei|hoi|moi|no|nyt|ole hyvä ja|okei|ok|jooko)[,!]?\\s+)*";
    private static final String TO_FI = "(?:(?:mulle|minulle|meille|nyt|vielä|joku|jokin)\\s+)*";
    private static final String MAKE_FI = "^\\s*" + PLEASE_FI + "(?:(?:tee|teepä|luo|luopa|generoi|tekisitkö|loisitko|generoisitko|haluan|haluaisin|teetkö)"
            + "|(?:voitko|voisitko|voitteko|osaatko)(?:\\s+(?:sinä|sä))?\\s+" + TO_FI + "(?:tehdä|luoda|generoida))\\s+" + TO_FI;
    private static final Pattern COMPOSE_FI = re("^\\s*" + PLEASE_FI + "(?:sävellä|sävelläpä|säveltäisitkö|(?:voitko|voisitko)\\s+" + TO_FI + "säveltää)\\s+" + TO_FI + "(.+?)" + TAIL);
    private static final String SFX_FI = "(?:ääni|äänen|ääntä|äänitehoste|äänitehosteen|äänitehostetta|äänimaisema|äänimaiseman|ääniklippi|ääniklipin)";
    private static final String MUSIC_FI = "(?:musiikki|musiikkia|musiikin|taustamusiikki|taustamusiikkia|sävelmä|sävelmän|melodia|melodian|biitti|biitin|kehtolaulu|kehtolaulun)";
    private static final Pattern SFX_OF_FI = re(MAKE_FI + "(?:\\d{1,3}\\s*(?:sekunnin|sekuntia|sek|s|minuutin|min)\\s+)?"
            + "(?:\\p{L}+\\s+){0,2}?" + SFX_FI + "\\s*(?::\\s*|\\s+)(.+?)" + TAIL);
    private static final Pattern SFX_BEFORE_FI = re(MAKE_FI + "(?:\\d{1,3}\\s*(?:sekunnin|sekuntia|sek|s|minuutin|min)\\s+)?"
            + "((?:[\\p{L}\\d-]+\\s+){1,6}?)" + SFX_FI + TAIL);
    // Not "musiikin historiasta": about the history of music.
    private static final Pattern MUSIC_OF_FI = re(MAKE_FI + "(?:\\d{1,3}\\s*(?:sekunnin|sekuntia|sek|s|minuutin|min)\\s+)?"
            + "(?:\\p{L}+\\s+){0,2}?(?!musiikin\\s+\\p{L}+(?:sta|stä|n|t))" + MUSIC_FI + "\\s*(?::\\s*|\\s+)(.+?)" + TAIL);
    private static final Pattern MUSIC_BEFORE_FI = re(MAKE_FI + "(?:\\d{1,3}\\s*(?:sekunnin|sekuntia|sek|s|minuutin|min)\\s+)?"
            + "((?:[\\p{L}\\d-]+\\s+){0,6}?\\p{L}*" + MUSIC_FI + "(?:\\s+.+?)?)" + TAIL);
    private static final Pattern EMPTY_FI = re("^(?:(?:joku|jokin|uusi|lyhyt|pitkä|hyvä|kiva|ääni|äänen|ääntä|äänitehoste|musiikki|musiikkia|jotain|jotakin|se|tämä)\\s*)+$");

    // German
    private static final String PLEASE_DE = "(?:(?:hey|hallo|hi|ok|okay|so|bitte|jetzt|dann|nun)[,!]?\\s+)*";
    private static final String TO_DE = "(?:(?:mir|uns|bitte|mal|doch|jetzt|schnell|einmal)\\s+)*";
    private static final String MAKE_DE = "^\\s*" + PLEASE_DE + "(?:erstelle?|mache?|generiere?|erzeuge?|kreiere|erstellst du|machst du|ich (?:möchte|will|hätte gerne?|brauche))\\s+" + TO_DE;
    private static final Pattern MAKE_LAST_DE = re("^\\s*" + PLEASE_DE + "(?:kannst du|könntest du|würdest du|können sie|könnten sie)\\s+" + TO_DE
            + "(.+?)\\s+(?:erstellen|machen|generieren|erzeugen|komponieren)" + TAIL);
    private static final Pattern COMPOSE_DE = re("^\\s*" + PLEASE_DE + "(?:komponiere?|komponierst du)\\s+" + TO_DE + "(.+?)" + TAIL);
    private static final String SFX_DE = "(?:geräusch(?:e|en|es)?|soundeffekt(?:e|en|es)?|sound(?:s)?|klang(?:kulisse|landschaft)?|audio(?:clip)?|ton)";
    private static final String MUSIC_DE = "(?:musik(?:stück|clip)?|hintergrundmusik|melodie|klangteppich|schlaflied|beat|jingle|soundtrack)";
    private static final Pattern SFX_OF_DE = re("^(?:(?:ein|eine|einen|das)\\s+)?(?:\\d{1,3}\\s*(?:sekunden|sekunde|sek|s|minuten|minute|min)\\s+)?"
            + "((?:[\\p{L}-]+\\s+){0,2}?)" + SFX_DE + "\\s*(?:(?:von|vom|wie|über|mit|aus)\\s+|:\\s*)(.+)$");
    private static final Pattern SFX_BEFORE_DE = re("^(?:(?:ein|eine|einen|das)\\s+)?(?:\\d{1,3}\\s*(?:sekunden|sekunde|sek|s|minuten|minute|min)\\s+)?"
            + "(((?:[\\p{L}\\d-]+\\s+){0,6}?)(?!(?:but|kar|be|plank|new)ton$)[\\p{L}\\d-]+(?:-?" + SFX_DE + "))$");
    private static final Pattern MUSIC_OF_DE = re("^(?:(?:ein|eine|einen|das)\\s+)?(?:\\d{1,3}\\s*(?:sekunden|sekunde|sek|s|minuten|minute|min)\\s+)?"
            + "((?:[\\p{L}-]+\\s+){0,2}?)" + MUSIC_DE + "\\s*(?:(?:von|mit|wie|für)\\s+|:\\s*)(.+)$");
    private static final Pattern MUSIC_BEFORE_DE = re("^(?:(?:ein|eine|einen|das)\\s+)?(?:\\d{1,3}\\s*(?:sekunden|sekunde|sek|s|minuten|minute|min)\\s+)?"
            + "(((?:[\\p{L}\\d-]+\\s+){0,6}?)\\p{L}*" + MUSIC_DE + "(?:\\s+.+)?)$");
    private static final Pattern EMPTY_DE = re("^(?:(?:ein|eine|einen|das|etwas|irgendwas|was|kurz\\p{L}*|lang\\p{L}*|neu\\p{L}*|geräusch|soundeffekt|sound|audio|ton|musik|melodie)\\s*)+$");

    /** What audio the line asks to generate, or null when it does not ask for audio generation. */
    static AudioPrompt parse(String line) {
        if (line == null) return null;
        String t = line.replace('\u2019', '\'').replaceAll("[\\s\u00a0]+", " ").trim();
        if (t.length() < 5 || t.length() > MAX_LENGTH || line.contains("```")) return null;
        t = digits(t);
        Matcher begun = BEGUN.matcher(t);
        if (begun.matches()) {
            if (BEGUN_MORE.matcher(t).find()) return null;
            String what = stripDuration(begun.group(2).replaceFirst("(?i)" + TAIL, ""), DUR_LEAD_EN, DUR_TRAIL_EN);
            return what.isEmpty() || EMPTY_EN.matcher(what).matches() ? null
                    : new AudioPrompt(what, begun.group(1) == null ? KIND_MUSIC : KIND_SFX, extractSeconds(t, DUR_MIN_EN, DUR_SEC_EN), "en");
        }
        if (CODE.matcher(t).find() || APP_OR_TOOL.matcher(t).find() || MULTI_TASK.matcher(t).find()
                || NOT_GEN.matcher(t).find() || IDIOM.matcher(t).find()
                || ImagePrompt.parse(line) != null) return null;

        AudioPrompt p = english(t);
        if (p != null) return p;
        p = finnish(t);
        if (p != null) return p;
        return german(t);
    }

    /** With a page of the person's own on the Canvas: does the line ask for a sound in that page? Then the page changes. */
    static boolean forPage(String line) {
        return line != null && FOR_PAGE.matcher(line).find();
    }

    private static int extractSeconds(String text, Pattern minPat, Pattern secPat) {
        Matcher m = minPat.matcher(text);
        if (m.find()) {
            int mins = parsePositiveInt(m.group(1));
            if (mins > 0) return clampSeconds(mins * 60);
        }
        m = secPat.matcher(text);
        if (m.find()) {
            int secs = parsePositiveInt(m.group(1));
            if (secs > 0) return clampSeconds(secs);
        }
        return 0;
    }

    private static int parsePositiveInt(String s) {
        try {
            int v = Integer.parseInt(s);
            return v > 0 ? v : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int clampSeconds(int s) {
        if (s < MIN_SECONDS) return MIN_SECONDS;
        return Math.min(s, MAX_SECONDS);
    }

    private static String stripDuration(String s, Pattern lead, Pattern trail) {
        String out = lead.matcher(s.trim()).replaceFirst("").trim();
        out = trail.matcher(out).replaceFirst("").trim();
        return out;
    }

    private static AudioPrompt english(String t) {
        int secs = extractSeconds(t, DUR_MIN_EN, DUR_SEC_EN);
        Matcher m = COMPOSE_EN.matcher(t);
        if (m.matches()) {
            String desc = stripDuration(m.group(1), DUR_LEAD_EN, DUR_TRAIL_EN);
            if (!desc.isEmpty() && !EMPTY_EN.matcher(desc).matches() && composed(desc)) {
                return new AudioPrompt(desc, KIND_MUSIC, secs, "en");
            }
            return null;
        }
        m = SFX_OF_EN.matcher(t);
        if (m.matches()) {
            String before = m.group(2).trim(), noun = m.group(3).trim(), prep = m.group(4), after = stripDuration(m.group(5), DUR_LEAD_EN, DUR_TRAIL_EN);
            if (!describes(before, false)) return null;
            if (!after.isEmpty() && !EMPTY_EN.matcher(after).matches()) {
                boolean bare = before.isEmpty() || EMPTY_EN.matcher(before).matches();
                // "Make dogs sound like cats", "make an essay sound like mine": there it is a verb.
                if (!bare && "like".equalsIgnoreCase(prep) && noun.equalsIgnoreCase("sound")
                        && (secs == 0 && (m.group(1) == null || m.group(1).equalsIgnoreCase("the")) || LAST_THING_EN.matcher(before).find())) return null;
                // Read aloud, that is, not a sound.
                if (noun.toLowerCase(Locale.ROOT).startsWith("audio") && A_THING_EN.matcher(after).find()) return null;
                String desc = bare ? after : before + " " + noun + (prep == null ? ": " : " " + prep + " ") + after;
                return new AudioPrompt(desc, KIND_SFX, secs, "en");
            }
            // If "for 12 seconds" emptied `after`, fall through to SFX_BEFORE_EN (e.g. "make an owl hooting sound for 12 seconds").
        }
        m = MUSIC_OF_EN.matcher(t);
        if (m.matches()) {
            String before = m.group(1).trim(), noun = m.group(2).trim(), prep = m.group(3), after = stripDuration(m.group(4), DUR_LEAD_EN, DUR_TRAIL_EN);
            if (!describes(before, true)) return null;
            if (!after.isEmpty() && !EMPTY_EN.matcher(after).matches()) {
                boolean bare = before.isEmpty() || EMPTY_EN.matcher(before).matches();
                String desc = bare ? after : before + " " + noun + (prep == null ? ": " : " " + prep + " ") + after;
                return new AudioPrompt(desc, KIND_MUSIC, secs, "en");
            }
            // If "for 20 seconds" emptied `after`, fall through to MUSIC_BEFORE_EN.
        }
        m = SFX_BEFORE_EN.matcher(t);
        if (m.matches()) {
            String desc = stripDuration(m.group(1), DUR_LEAD_EN, DUR_TRAIL_EN);
            if (!desc.isEmpty() && !EMPTY_EN.matcher(desc).matches() && describes(desc, false)
                    && !desc.matches("(?i).*\\b(?:music|jazz|funk|lullaby|melody|lo-?fi|hip ?hop|orchestra\\w*)\\b.*")) {
                return new AudioPrompt(desc, KIND_SFX, secs, "en");
            }
        }
        m = MUSIC_BEFORE_EN.matcher(t);
        if (m.matches()) {
            String raw = m.group(1).trim();
            String noun = m.group(2).trim();
            if (EMPTY_EN.matcher(raw).matches() && !noun.toLowerCase(Locale.ROOT).contains("synth") && !noun.toLowerCase(Locale.ROOT).contains("backing")) {
                return null;
            }
            if (!describes(raw, true)) return null;
            int start = m.start(1);
            String full = t.substring(start).replaceFirst(TAIL, "").trim();
            String desc = stripDuration(full, DUR_LEAD_EN, DUR_TRAIL_EN);
            if (!desc.isEmpty() && !EMPTY_EN.matcher(desc).matches()) return new AudioPrompt(desc, KIND_MUSIC, secs, "en");
        }
        return null;
    }

    private static boolean composed(String desc) {
        String what = ABOUT_EN.matcher(desc).replaceFirst("");
        return !A_THING_EN.matcher(what).find()
                && (MUSICAL_EN.matcher(what).find() || A_PIECE_EN.matcher(what).matches() && MUSICAL_EN.matcher(desc).find());
    }

    private static AudioPrompt finnish(String t) {
        int secs = extractSeconds(t, DUR_MIN_FI, DUR_SEC_FI);
        if (OTHER_FI.matcher(t.replaceFirst(":.*", "")).find() || VOLUME_FI.matcher(t.replaceFirst("(?i)" + TAIL, "")).find()) return null;
        boolean want = WANT_FI.matcher(t).find();
        Matcher m = COMPOSE_FI.matcher(t);
        if (m.matches()) {
            String desc = stripDuration(m.group(1), DUR_LEAD_FI, DUR_TRAIL_FI);
            if (!desc.isEmpty() && !EMPTY_FI.matcher(desc).matches() && !WRITTEN_FI.matcher(desc).find()) return new AudioPrompt(desc, KIND_MUSIC, secs, "fi");
            return null;
        }
        m = SFX_OF_FI.matcher(t);
        if (m.matches()) {
            String desc = stripDuration(m.group(1), DUR_LEAD_FI, DUR_TRAIL_FI);
            if (want && !t.contains(":") && !desc.matches("(?iu).*st[aä](?:[ ,].*)?")) return null;
            if (!desc.isEmpty() && !EMPTY_FI.matcher(desc).matches()) return new AudioPrompt(desc, KIND_SFX, secs, "fi");
            return null;
        }
        // "I want music" is said to a player as well; "I want the sound of rain" is not.
        if (want) return null;
        m = MUSIC_OF_FI.matcher(t);
        if (m.matches()) {
            String desc = stripDuration(m.group(1), DUR_LEAD_FI, DUR_TRAIL_FI);
            if (!desc.isEmpty() && !EMPTY_FI.matcher(desc).matches()) return new AudioPrompt(desc, KIND_MUSIC, secs, "fi");
            return null;
        }
        m = SFX_BEFORE_FI.matcher(t);
        if (m.matches()) {
            String desc = stripDuration(m.group(1), DUR_LEAD_FI, DUR_TRAIL_FI);
            if (!desc.isEmpty() && !EMPTY_FI.matcher(desc).matches()) return new AudioPrompt(desc, KIND_SFX, secs, "fi");
            return null;
        }
        m = MUSIC_BEFORE_FI.matcher(t);
        if (m.matches()) {
            String desc = stripDuration(m.group(1), DUR_LEAD_FI, DUR_TRAIL_FI);
            if (!desc.isEmpty() && !EMPTY_FI.matcher(desc).matches()) return new AudioPrompt(desc, KIND_MUSIC, secs, "fi");
            return null;
        }
        return null;
    }

    private static AudioPrompt german(String t) {
        int secs = extractSeconds(t, DUR_MIN_DE, DUR_SEC_DE);
        boolean want = WANT_DE.matcher(t).find();
        Matcher m = COMPOSE_DE.matcher(t);
        if (m.matches()) {
            String desc = stripDuration(m.group(1), DUR_LEAD_DE, DUR_TRAIL_DE);
            if (!desc.isEmpty() && !EMPTY_DE.matcher(desc).matches() && !WRITTEN_DE.matcher(desc).find()) return new AudioPrompt(desc, KIND_MUSIC, secs, "de");
            return null;
        }
        String obj = null;
        if ((m = MAKE_LAST_DE.matcher(t)).matches()) {
            obj = m.group(1).trim();
            if (t.toLowerCase(Locale.ROOT).endsWith("komponieren") || t.toLowerCase(Locale.ROOT).endsWith("komponieren?")) {
                String desc = stripDuration(obj, DUR_LEAD_DE, DUR_TRAIL_DE);
                if (!desc.isEmpty() && !EMPTY_DE.matcher(desc).matches() && !WRITTEN_DE.matcher(desc).find()) return new AudioPrompt(desc, KIND_MUSIC, secs, "de");
                return null;
            }
        } else {
            Matcher head = re(MAKE_DE + "(.+?)" + TAIL).matcher(t);
            if (head.matches()) obj = head.group(1).trim();
        }
        if (obj == null) return null;

        m = SFX_OF_DE.matcher(obj);
        if (m.matches()) {
            if (OTHER_DE.matcher(m.group(1)).find()) return null;
            String desc = stripDuration(m.group(2), DUR_LEAD_DE, DUR_TRAIL_DE);
            if (!desc.isEmpty() && !EMPTY_DE.matcher(desc).matches()) return new AudioPrompt(desc, KIND_SFX, secs, "de");
            return null;
        }
        // "I want music" is said to a player as well; "I want the sound of rain" is not.
        if (want) return null;
        m = MUSIC_OF_DE.matcher(obj);
        if (m.matches()) {
            if (OTHER_DE.matcher(m.group(1)).find()) return null;
            String desc = stripDuration(m.group(2), DUR_LEAD_DE, DUR_TRAIL_DE);
            if (!desc.isEmpty() && !EMPTY_DE.matcher(desc).matches()) return new AudioPrompt(desc, KIND_MUSIC, secs, "de");
            return null;
        }
        m = MUSIC_BEFORE_DE.matcher(obj);
        if (m.matches()) {
            if (OTHER_DE.matcher(m.group(2)).find()) return null;
            if (VOLUME_DE.matcher(obj).find()) return null;
            String desc = stripDuration(m.group(1), DUR_LEAD_DE, DUR_TRAIL_DE);
            if (!desc.isEmpty() && !EMPTY_DE.matcher(desc).matches()) return new AudioPrompt(desc, KIND_MUSIC, secs, "de");
            return null;
        }
        m = SFX_BEFORE_DE.matcher(obj);
        if (m.matches()) {
            if (OTHER_DE.matcher(m.group(2)).find()) return null;
            String desc = stripDuration(m.group(1), DUR_LEAD_DE, DUR_TRAIL_DE);
            if (!desc.isEmpty() && !EMPTY_DE.matcher(desc).matches()) return new AudioPrompt(desc, KIND_SFX, secs, "de");
            return null;
        }
        return null;
    }
}
