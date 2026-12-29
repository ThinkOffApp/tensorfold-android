package com.thinkoff.tensorfold;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Send a message to Margit", without what to write (a tester, RedMagic, 24 Dec 2026: the model made a text up instead of
 * asking). The app asks, and the next line is the text. Anything that already says what to write goes to the model.
 */
final class MessageCore {
    private MessageCore() {}

    private static final int F = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern LEAD = rx("^(?:(?:um+|uh+|hey|hi|please|ok|okay|now|and|then|just|qwen|can you|could you|would you|will you|"
            + "i want to|i wanna|i want you to|i need to|i need you to|i would like to|i['\u2019]d like to|let me|let['\u2019]s|bitte|kannst du|k[\u00f6o]nntest du|"
            + "ich m[\u00f6o]chte|ole hyv[\u00e4a]|voitko|voisitko|haluan|haluaisin)[\\s,]+)+");
    /** "Text Tom thanks": there "thanks" is the text, so it is only cut after a comma or "please". */
    private static final Pattern TAIL = rx("(?:[\\s,]+(?:please(?:,? thanks|,? thank you)?|pls|plz|now|right now|for me|bitte|jetzt|nyt|heti)|,\\s*(?:thanks|thank you|kiitos)|(?<=lle|lleni|viesti)\\s+kiitos)$");
    private static final Pattern ASKING = rx("\\b(?:can|could|would|will) you\\b|^\\W*(?:voitko|voisitko|kannst du|k[\u00f6o]nntest du)\\b");
    private static final String THING = "(?:text message|text|message|sms)", KIND = "(?:(?:new|quick|short) )?" + THING;
    private static final String FI_SEND = "(?:l[\u00e4a]het(?:[\u00e4a]|t[\u00e4a][\u00e4a])|laita|laittaa|kirjoita|kirjoittaa|pist[\u00e4a])";
    private static final String FI_THING = "(?:(?:teksti)?viesti(?:n|[\u00e4a])?|tekstarin?)", DE_THING = "eine? (?:nachricht|sms)";
    private static final String DE_FILL = "(?:(?:bitte|mal|doch|noch|jetzt|gerne?|schnell|kurz|einfach|auch) )*";
    private static final Pattern[] ORDERS = {
            rx("^(?:send|write|drop|make|compose|start|shoot) (?:an? |another )?" + KIND + " to (.+)$"),
            rx("^(?:send|write|drop|shoot) (?!an? |the (?:text|message|sms)\\b)(.+?) (?:an?|another) " + KIND + "$"),
            rx("^(?:text|message|sms) (.+)$"),
            rx("^" + FI_SEND + " " + FI_THING + " (\\S+(?: \\S+)?lle(?:ni)?(?: ja \\S+lle(?:ni)?)?)$"),
            rx("^" + FI_SEND + " (\\S+(?: \\S+)?lle(?:ni)?(?: ja \\S+lle(?:ni)?)?) " + FI_THING + "$"),
            rx("^(?:schicke?|sende|schreibe?) " + DE_FILL + DE_THING + " an (.+)$"),
            rx("^(?:schicke?|sende|schreibe?) " + DE_FILL + "(.+?) " + DE_FILL + DE_THING + "$"),
            rx("^" + DE_THING + " an (.+?) (?:schicken|senden|schreiben)$"),
            rx("^(?!eine? )" + DE_FILL + "(.+?) " + DE_FILL + DE_THING + " (?:schicken|senden|schreiben)$"),
    };
    /** After these a word in small letters is a name only when it is one of PEOPLE: "text adventure", "write a message to customers". */
    private static final Pattern LOOSE = rx("^(?:write|make|compose|start|text|message|sms|kirjoita|kirjoittaa|schreibe?)\\b|\\bschreiben$");
    private static final Pattern PEOPLE = rx("^(?:mum|mom|mummy|mommy|mama|mother|dad|daddy|papa|father|parents|wife|husband|partner|brother|sister|son|daughter|"
            + "grandma|grandpa|granny|aunt|uncle|cousin|boyfriend|girlfriend|(?:best )?friend|boss|neighbou?r|landlord|"
            + "(?:[\u00e4a]idille|is[\u00e4a]lle|vaimolle|miehelle|siskolle|veljelle|pojalle|tytt[\u00e4a]relle|mummolle|pomolle|yst[\u00e4a]v[\u00e4a]lle|kaverille)(?:ni)?|"
            + "mutter|vater|bruder|schwester|frau|mann|chef|chefin|freund|freundin)$");
    private static final Set<String> NOT_A_NAME = new HashSet<>(Arrays.asList("me", "us", "it", "this", "that", "these", "those", "him",
            "her", "them", "you", "everyone", "everybody", "someone", "somebody", "anyone", "a", "an", "the", "to", "for", "from", "of",
            "in", "on", "with", "about", "and", "or", "is", "not", "back", "again", "out", "size", "mode", "file", "files", "box", "field", "editor",
            "message", "messages", "text", "sms", "tone", "history", "received", "sent", "color", "colour", "style", "format", "recognition",
            "summary", "translation", "adventure", "queue", "generation", "generator", "analysis",
            "input", "output", "team", "group", "channel", "room", "slack", "whatsapp", "telegram", "signal", "email", "mail", "gmail",
            "instagram", "linkedin", "facebook", "twitter", "discord", "teams", "christmas", "easter", "work", "school", "home",
            "customers", "clients", "users", "members", "guests", "employees", "staff", "colleagues", "friends", "students", "people",
            "minulle", "mulle", "meille", "sille", "h\u00e4nelle", "sinulle", "teille", "heille", "kaikille", "tiimille", "ryhm\u00e4lle", "asiakkaille",
            "mir", "uns", "ihm", "ihr", "ihnen", "alle", "kunden", "kollegen", "der", "die", "das", "den", "dem",
            "mal", "doch", "noch", "jetzt", "gern", "gerne", "schnell", "kurz", "einfach", "auch", "nur", "bitte", "dann", "sp\u00e4ter", "heute", "morgen",
            "wieder", "lieber", "eigentlich", "vielleicht", "gleich", "sofort", "automatisch", "selbst", "zuerst", "erstmal", "eltern", "lehrer", "mitarbeiter", "nachbarn", "g\u00e4ste", "sch\u00fcler", "\u00e4\u00e4nett\u00f6m\u00e4lle", "\u00fcberhaupt", "damit", "wie", "dir", "dich", "mich", "euch", "jemandem", "allen", "denen",
            "just", "only", "as", "via", "off", "over", "along", "all", "both", "also", "now", "tomorrow", "myself", "yourself",
            "niille", "h\u00e4lle", "muille", "itselle", "itselleni", "jollekulle"));
    /** After a name these begin what to write, also in capitals: "Text Mum Happy Birthday". */
    private static final Set<String> TEXT_WORD = new HashSet<>(Arrays.asList("merry", "happy", "good", "ok", "okay", "yes", "yep", "no", "thanks",
            "thank", "hello", "hi", "hey", "love", "sorry", "congratulations", "congrats", "welcome", "see", "i", "i'm", "i\u2019m", "we", "are",
            "where", "when", "what", "how", "why", "call", "come", "running", "late", "later", "today", "tonight", "tomorrow", "hyv\u00e4\u00e4", "hyv\u00e4t", "onnea",
            "kiitos", "hei", "moi", "frohe", "alles", "hallo", "danke"));

    private static Pattern rx(String p) { return Pattern.compile(p, F); }

    /** Who the message is for when the request says nothing about its text; null for everything else, and for what is not clear. */
    static String bareTo(String raw) {
        if (raw == null || raw.indexOf('\n') >= 0 || raw.length() > 80) return null;
        if (raw.trim().endsWith("?") && !ASKING.matcher(raw).find()) return null;
        String t = raw.trim().replaceAll("[\\s.!?\u2026]+$", "").replaceAll("\\s+", " ");
        t = LEAD.matcher(t).replaceFirst("");
        for (Matcher m = TAIL.matcher(t); m.find(); m = TAIL.matcher(t)) t = t.substring(0, m.start());
        for (Pattern p : ORDERS) {
            Matcher m = p.matcher(t);
            if (!m.find()) continue;
            String who = MINE.matcher(m.group(1)).replaceFirst("").trim();
            return recipient(who, LOOSE.matcher(t).find()) ? who : null;
        }
        return null;
    }

    private static final Pattern MINE = rx("^(?:my|the|mun|minun|mein(?:e[rmn]?)?)\\s+");

    /** One name, or two that are both plainly people: "Margit and Tom", "mum and dad". */
    private static boolean recipient(String who, boolean loose) {
        String[] both = who.split("(?i) (?:and|und|ja) ", -1);
        if (both.length == 1) return name(who, loose);
        if (both.length > 2) return false;
        for (String x : both) if (!name(MINE.matcher(x).replaceFirst(""), true)) return false;
        return !TEXT_WORD.contains(both[1].split(" ")[0].toLowerCase(Locale.ROOT));
    }

    /** One word, or several that all begin with a capital letter: "Tom hello there" already says what to write. */
    private static boolean name(String who, boolean loose) {
        if (who.matches("\\+?[0-9][0-9 ()./-]{2,}")) return true;
        if (PEOPLE.matcher(who).find()) return true;
        if (!who.matches("[\\p{L}\\p{M}'\u2019. -]+")) return false;
        String[] w = who.split(" ");
        if (w.length > 4) return false;
        for (int i = 0; i < w.length; i++) {
            String x = java.text.Normalizer.normalize(w[i], java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
            if (NOT_A_NAME.contains(x) || i > 0 && TEXT_WORD.contains(x)) return false;
            if ((loose || w.length > 1) && !Character.isUpperCase(w[i].charAt(0))) return false;
        }
        return true;
    }

    /** Words between the verb and "email" that make it a text message about mail, or somebody's address. */
    private static final String MAIL = "(?:e-?)?mail", GAP = "(?:(?!(?:(?:my|meine?|\\S+['\u2019]s) " + MAIL + "|message|text|sms|about|that|if|whether|nachricht|dass|i|we|(?:got|check)(?= (?:your|my|the|his|her|our) )|deine?)\\b)\\S+ )";
    private static final Pattern EMAIL = rx("^(?:"
            + "(?:(?:send|write|compose|draft|shoot) " + GAP + "{0,4}?|(?:make|create) (?:an? )?(?:(?:new|quick|short) )?)?" + MAIL + "e?\\b(?![\\s-]+(?:address|app\\b|came\\b|is\\b|from\\b))"
            + "|(?:" + FI_SEND + " (?:(?!viesti|tekstari|ett[\u00e4a] )\\S+ ){0,2}?(?:s[\u00e4a]hk[\u00f6o]posti|meili)(?!osoi)|meilaa\\b)"
            + "|(?:schicke?|sende|schreibe?) " + GAP + "{0,3}?" + MAIL + "\\b(?![\\s-]*adress|[\\s-]+ist\\b)"
            + "|" + GAP + "{1,4}?" + MAIL + " (?:an \\S+ )?(?:schicken|senden|schreiben)\\b)");

    /** "Email Anna that ...": a mail, not a text message. */
    static boolean asksEmail(String request) {
        return request != null && EMAIL.matcher(LEAD.matcher(request.trim()).replaceFirst("")).find();
    }

    /** The word for a mail, never the one inside an address ("send anna@mail.com an email") or a longer word ("E-Mail-Adresse"). */
    private static final Pattern MAIL_WORD = rx("(?<![\\p{L}\\d@.+_-])" + MAIL + "e?(?![\\p{L}\\d@_]|[.-][\\p{L}\\d])");
    private static final Pattern MAIL_WORD_DE = rx("(?<=eine? )" + MAIL_WORD.pattern());
    private static final Pattern MAIL_WORD_FI = rx("(?<!\\p{L})(?:s[\u00e4a]hk[\u00f6o]posti(?:viesti)?|meili)(?=[na\u00e4]?(?!\\p{L}))");
    private static final Pattern ADDRESS = rx("[^\\s@,;:<>()]+@[^\\s@,;:<>()]+\\.\\p{L}{2,}");
    /** "E-Mail an Anna", with or without a verb after it. */
    private static final Pattern MAIL_AN = rx("^((?:bitte,? )?)message an (.+?)(?: (?:schicken|senden|schreiben))?[\\s.!]*$");
    /** "Email Template", "Email Marketing": a thing named after mail, not a person. "Write an email to Marketing" is still one to them. */
    private static final Pattern MAIL_THING = rx("^" + MAIL + " (?:marketing|newsletters?|templates?|signatures?|subject|etiquette|address(?:es)?|campaigns?|app|client|accounts?|"
            + "notifications?|settings?|inbox|search|attachments?|domain|server|provider|list|format|login|password|drafts?|spam|filters?|thread|verification"
            + "|vorlagen?|adressen?|signatur(?:en)?|passw[\u00f6o]rt(?:er)?|kont(?:o|en)|betreff|postfach|anh[\u00e4a]nge?|einstellungen|programme?|anbieter|verteiler|listen?|ordner"
            + "|entw[\u00fcu]rfe?|benachrichtigung(?:en)?|kampagnen?|absender|empf[\u00e4a]nger|suche|zugang|anmeldung|verlauf|werbung)(?!\\p{L})");
    /** Stands for an address while bareTo reads the line: a name has no "@". */
    private static final String SOMEONE = "Mailaddressee";

    /** The same line about a message: its first mail word becomes the message word of that language. */
    private static String asMessage(String line) {
        Matcher de = MAIL_WORD_DE.matcher(line), fi = MAIL_WORD_FI.matcher(line);
        if (de.find()) return de.replaceFirst("nachricht");
        return fi.find() ? fi.replaceFirst("viesti") : MAIL_WORD.matcher(line).replaceFirst("message");
    }

    /** "Email Anna", "send an email to Tom": who the mail is for when nothing says what to write; else null. An address stays as it is. */
    static String bareEmail(String raw) {
        if (!asksEmail(raw) || MAIL_THING.matcher(LEAD.matcher(raw.trim()).replaceFirst("")).find()) return null;
        Matcher at = ADDRESS.matcher(raw);
        String address = at.find() ? at.group() : null;
        String line = address == null ? raw : at.replaceFirst(SOMEONE), message = asMessage(line);
        if (message.equals(line)) return null;
        String who = bareTo(MAIL_AN.matcher(message.trim()).replaceFirst("$1schreibe eine nachricht an $2"));
        return who == null || address == null ? who : who.replace(SOMEONE, address);
    }

    /** The answer while a mail's text is asked for, for cancelled, otherOrder and text: "cancel the email" and "email her that ..." are read as said of a message.
     * Only where the mail word is in the order itself: in "write her thanks for the email" it is the user's own text and stays. */
    static String mailAnswer(String heard, String to) {
        String m = asMessage(heard), line = UM.matcher(m.trim()).replaceFirst("");
        if (cancelled(m) || asksEmail(heard) && otherOrder(m, to)) return m;
        Matcher order = instruction(to).matcher(line);
        return asksEmail(heard) && order.find() && heard.trim().endsWith(line.substring(order.end())) ? m : heard;
    }

    /** Only a whole line that calls it off. "Oh no!" and "Please don't" can be what to write. */
    private static final Pattern NO = rx("^(?:actually[\\s,]+)?i changed my mind[\\s.!]*$|^(?!oh,? no[\\s.!]*$)(?:(?:actually|oh|no|nope|ok|okay|well|wait|um+|uh+|ei|nein|cancel|never ?mind"
            + "|(?:please|sorry|nah|ah|hmm+|just|yes|yeah)(?=[\\s,.]+(?:(?:please|sorry|just|oh|no|ok|okay|actually|well|wait)[\\s,.]+)*(?:cancel|forget|never|do(?:n['\u2019]?t| not) (?:send|write|text|message))))[\\s,.]+)*"
            + "(?:no|nope|no wait|no thank(?:s| you)|nothing|no message|never ?mind|forget (?:it|that|about (?:it|that))|stop(?: it)?|don['\u2019]?t"
            + "|(?:cancel|stop|forget)(?: (?:it|that|this|(?:(?:the|this|that|my) )?" + THING + "(?: to (?:my |the )?\\S+)?))?"
            + "|(?:don['\u2019]?t|do not) (?:text|message) (?:her|him|them)|(?:don['\u2019]?t|do not) (?:send|write)(?: (?:her|him|them))?(?: (?:it|that|this|anything|(?:(?:an?|the|this|that|any) )?" + THING + "))?"
            + "|(?:peru|peruuta|unohda)(?: (?:se|viesti|koko juttu))?|antaa olla|ei(?: mit[\u00e4a][\u00e4a]n| kiitos| sittenk[\u00e4a][\u00e4a]n)?"
            + "|[\u00e4a]l[\u00e4a] (?:l[\u00e4a]het[\u00e4a]|kirjoita)(?: (?:sit[\u00e4a]|mit[\u00e4a][\u00e4a]n|viesti[\u00e4a]))?"
            + "|nein(?: danke)?|nichts|abbrechen|vergiss es|doch nicht(?: senden)?|stopp|keine nachricht|lass es|nicht (?:senden|schicken|schreiben))"
            + "(?:[\\s,]+(?:please|thanks|thank you|then|kiitos|danke|bitte))*[\\s.!]*$");

    static boolean cancelled(String heard) {
        return NO.matcher(heard.trim()).find();
    }

    private static final String OTHER_LEAD = "^(?:(?:please|ok|okay|hey|qwen|no|actually|um+|uh+|bitte)[,\\s]+)*";
    /** Timers, alarms, reminders and searches; and as a whole line only, a few things the phone does. */
    private static final Pattern OTHER = rx(OTHER_LEAD + "(?:"
            + "(?!put (?:the|my|an?|this|that) (?:timer|alarm)(?: clock)?(?: back)? in (?:the|my|an?) (?!morning|evening|afternoon|calendar))"
            + "(?:set|start|put|cancel|stop) (?:(?!(?:his|her|their|our|because|when|if|and|off|car|house|burglar|fire|smoke)\\b)[\\p{L}\\d:.-]+ ){0,5}(?:timer|alarm)s?\\b(?!,? (?:when|before|after|if|because|so|off|went|is|was|company|contract|system)\\b)"
            + "|(?:set|make|create|cancel) (?:an? |the |my |another )?reminder\\b|remind me (?:to|about|at|in)\\b|wake me(?: up)? (?:at|in)\\b"
            + "|(?:laita|aseta|k[\u00e4a]ynnist[\u00e4a]|pist[\u00e4a]|peru|peruuta|pys[\u00e4a]yt[\u00e4a]) (?:(?!ja )[\\p{L}\\d]+ ){0,2}(?:ajasti|her[\u00e4a]tys|h[\u00e4a]lytys|muistutus)"
            + "|(?:muistuta (?:minua|mua)|her[\u00e4a]t[\u00e4a] (?:minut|mut))(?!\\p{L}| kun )"
            + "|(?:stelle?|setze?|starte?|stoppe?|l[\u00f6o]sche?) (?:(?!dein|und )[\\p{L}\\d-]+ ){0,4}(?:[\\p{L}\\d-]+-)?(?:timer|wecker)\\b(?!,? (?:when|before|after|if|because|so|off|went|is|was|wenn|bevor)\\b)"
            + "|(?:erinnere?|wecke?) mich\\b(?!,? wenn\\b)"
            + "|search (?:(?:in |on )?(?:my |the )?(?:web|internet|net|google|gmail|e-?mails?|mail|inbox|calendar|drive|slack|outlook|notes|files) for|for(?! (?:my|our|it|them|me|him|her)\\b)) \\S"
            + "|google (?!(?:it|that|this|says?|said|is|was|has|maps?|docs?|drive|calendar|meet|photos|pay|play|translate|wants?|gave|sent|made|got|has|just|will|can|did|lost|found|told|took|knows?|thinks|suggests|keeps|does|doesn['\u2019]t|isn['\u2019]t|shows (?:the|it|us|me|that)|\\p{L}+ed"
            + "|(?:chrome|home|pixel|flights|assistant|sheets?|forms?|ads|search|earth|news) (?:is|are|was|isn['\u2019]t|has|keeps|won['\u2019]t|doesn['\u2019]t|says|crashed|stopped))\\b)\\S"
            + "|etsi (?:netist[\u00e4a]|googlesta|gmailista) \\S|googlaa (?!se\\b)\\S|suche? (?:im (?:internet|web|netz)|bei google|in gmail) nach \\S)"
            + "|^(?:(?:please|hey|qwen)[,\\s]+)*(?:take a screenshot|(?:turn|switch) (?:(?:on|off) (?:the )?(?:flashlight|torch)|(?:the )?(?:flashlight|torch) (?:on|off))"
            + "|(?<!please[ ,]{1,2})go home(?! please)|what time is it(?: now)?|what(?:['\u2019]s| is) the time"
            + "|ota kuvakaappaus|(?:laita|sytyt[\u00e4a]|sammuta) taskulamppu(?: p[\u00e4a][\u00e4a]lle| pois(?: p[\u00e4a][\u00e4a]lt[\u00e4a])?)?|(?:paljonko|mit[\u00e4a]) kello on"
            + "|mache? einen screenshot|(?:(?:mache?|schalte?) die )?taschenlampe (?:an|aus|ein)|wie sp[\u00e4a]t ist es|wie viel uhr ist es)(?:,? (?:please|kiitos|bitte))?[\\s.!?]*$");
    /** "Remind me to bring your keys" is said to a person. German and Finnish words only after their own verbs: "sun" is English too. */
    private static final Pattern TO_THEM = rx("(?<!thank )\\byou(?:r|rs)?\\b"
            + "|\\b(?:erinnere?|wecke?|stelle?|setze?|starte?|stoppe?|l[\u00f6o]sche?) (?:.*[ ,])?(?<!danke )(?:du|dir|dich|dein(?:e[mnrs]?)?|wenn wir)\\b"
            + "|\\b(?:(?:erinnere?|wecke?) mich|stelle? (?:bitte )?(?:den|die) \\S+(?: bitte)?) nicht\\b"
            + "|\\b(?:muistuta|her[\u00e4a]t[\u00e4a]|laita|aseta|k[\u00e4a]ynnist[\u00e4a]|pist[\u00e4a]|peru|peruuta|pys[\u00e4a]yt[\u00e4a]) (?:.*[ ,])?(?<!kiitos )(?:sun|sut|sulle|sinun|sinut|sinulle|sinua)\\b"
            + "|\\b(?:muistuta|her[\u00e4a]t[\u00e4a]|laita) .* ettet(?:te)?(?!\\p{L})|\\b(?:muistuta|her[\u00e4a]t[\u00e4a]|laita) .* (?:kun|kuin) (?:(?:s[\u00e4a]|sin[\u00e4a]|me|te) )?\\p{L}+(?:t|[\u00e4a][\u00e4a]n)(?!\\p{L})");
    /** A message order that says its text; "send Tom a message when you land" does not. */
    private static final Pattern OTHER_MESSAGE = rx(OTHER_LEAD + "(?:"
            + "(?:send|write) (?:(?:an? )?" + KIND + " to (?!(?:me|us|her|him|them)\\b)\\S+|(?!(?:me|us|her|him|them) )\\S+ an? " + KIND + ")[:,]? (?!(?:when|if|before|after|once|as|too)\\b)\\S"
            + "|" + FI_SEND + " (?:" + FI_THING + " (?!minulle|mulle|h[\u00e4a]nelle)\\S+lle|(?!minulle|mulle|h[\u00e4a]nelle)\\S+lle " + FI_THING + "),? ett[\u00e4a] "
            + "|(?:schicke?|sende|schreibe?) (?:" + DE_THING + " an (?!mich|uns|sie|ihn)\\S+|(?!mir|uns|ihr|ihm|ihnen)\\S+ " + DE_THING + "),? dass )");

    /** A new order for the app instead of the text. "Remember to buy milk" is the text. */
    static boolean otherOrder(String heard) { return otherOrder(heard, null); }

    /** With who the message is for: "send a message to Margit that I'm late" is no other order while Margit's text is asked for. */
    static boolean otherOrder(String heard, String to) {
        String t = heard.trim();
        return OTHER.matcher(t).find() && !TO_THEM.matcher(t).find() || OTHER_MESSAGE.matcher(t).find() && !instruction(to).matcher(t).find();
    }

    /** "Um" also begins German ("Um sieben bin ich da", "Um ehrlich zu sein"), so it goes only before a comma, a full stop or an English word. */
    private static final Pattern UM = rx("^(?:(?:um+(?=[,.\u2026]|\\s+(?:um+|uh+|i|tell|say|write|text|send|let|the|this|that|it|yes|yeah|yep|no|nope|not|ok|okay|sure|can|could|would|do|don|are|is|we|you|your|she|he|they|there|my"
            + "|please|just|sorry|hi|hello|hey|thanks|thank|what|when|where|why|how|if|maybe|actually|happy|merry|good|great|two|five|ten|fifteen|twenty|thirty|see|call|come|today|tomorrow|and|but|well|never)(?!\\p{L}))|uh+(?!\\s+(?:oh|huh)(?!\\p{L})))[,.\u2026\\s]+)+(?=\\S)");

    /** "Say that again", "write that letter": not the text after "that". */
    private static final String THAT_NOT = "(?:(?:down|again|out|is|was|once|slowly|first|later)\\b|(?:number|name|address|one|code) down\\b|(?:in|to) (?:my |his |her )?\\S+(?:,? please)?[\\s.!?]*$|please[\\s.!?]*$"
            + "|(?:e-?mail|mail|letter|list|report|text|note)\\b(?!(?: \\S+)? (?:is|are|was|has|had|will|would|can|came|comes|arrived|works|went|got)\\b))";
    /** After "write", what the app or the person is to write, not the text itself: "write her a nice message", "write it down". */
    private static final String WRITE_NOT = " (?:it|this)(?:[\\s.!?]*$| (?:down|in|again|for|to|on|out|up|with|as|now|by|like|please|properly|nicely|yourself|today|tomorrow|when|if|before|after)(?!\\p{L}))"
            + "| (?:more|often|clearly|neatly|slowly|something|anything|another|both)(?!\\p{L})| (?:now|today|tomorrow|please|first)[\\s.!?]*$| in (?:pen|pencil|capitals)(?!\\p{L})| (?:their|these|those|[^\\s'\u2019]+['\u2019]s) (?:\\S+ ){0,2}down(?!\\p{L})"
            + "| that (?!(?:is|was) )| (?:her|him|them)(?![\\p{L}'\u2019:,])"
            + "| (?:my|his|our) (?:names?|numbers?|address|cv|essay|report|paper|speech|homework|story|notes?|list|letter|book|song|poem)(?!\\p{L}| (?:is|are|was|has|will)\\b)"
            + "| some (?:code|text|notes?|lines|words|poetry|music|more|letters|e-?mails)(?!\\p{L})| everything(?! (?:is|was|went|will|works|worked)\\b)(?!\\p{L})"
            + "| (?:my )?(?!(?:got|have|had|need|want|is|was|send|buy|bring|get|there|i) )[^\\s'\u2019]+ an? (?:\\S+ ){0,4}?(?:message|text|sms|letter|note|card|poem|e-?mail|reply|apology|story|song|invitation)(?!\\p{L})";

    /** What stands in front of the text itself: "tell her that", "write to Margit:", "say". Never where the rest would be broken. */
    private static Pattern instruction(String to) {
        String name = to == null || to.trim().isEmpty() ? "" : "|(?:my |the )?" + Pattern.quote(to.trim());
        String who = "(?:her|him|them" + name + ")", fi = "(?:h[\u00e4a]nelle|h[\u00e4a]lle|sille|niille|heille" + name + (name.isEmpty() ? "" : "|" + Pattern.quote(to.trim()) + "\\p{L}{0,3}lle") + ")";
        String then = "(?! +(?:(?:back|again|too|now|later|soon|first|today|tonight|tomorrow|please|yourself|everything|instead|already)(?:,? (?:please|now))?|(?:the|my|your) \\p{L}+)[\\s.!?]*$|(?<=her) +(?:mother|mum|mom|father|dad|parents|brother|sister|son|daughter|husband|wife|boyfriend|girlfriend|friends?|boss|teacher|name|number|address)(?!\\p{L}| (?:is|are|was|has|will|says|said|called)\\b))(?:,? that[:,]? +|[:,]? +(?!(?:that|to|not to|about|if|whether|when|how|what|where|why|who|back|again|too|down|an?) ))(?=\\S)";
        String not = WRITE_NOT + (name.isEmpty() ? "" : "| (?:" + name.substring(1) + ")(?: an? |,? (?:back|again|now|later|soon|today|tomorrow|please)[\\s.!?]*$)");
        return rx("^(?:(?:(?:please|ok|okay|just|can you|could you|(?:yes|yeah|hey)(?=[,\\s]+(?:(?:please|just)[,\\s]+)?tell ))[,\\s]+)*(?:"
                + "(?:(?:tell|text|message|write) " + who + "|(?:say|write) to " + who + "|let " + who + " know"
                + "|(?:send|write) (?:(?:an? |the )?" + THING + " to " + who + "|" + who + " an? " + THING + ")(?: saying)?)" + then
                + "|(?:say|write) that +(?!" + THAT_NOT + ")(?=\\S))"
                + "|(?:(?:ok|okay|just)[,\\s]+)*(?:say(?!:? (?:if|whether|to) | that (?!(?:is|was) )| it (?:again|in|out|loud|louder|with|to|like|once|now|slowly|properly)(?!\\p{L})| (?:when|it|no more)[\\s.!?]*$| (?:something|anything|the word)(?!\\p{L})| (?:what|where|who|how) (?:you|he|she|they) )|write(?!" + not + "|:? (?:me|us|to|back|soon|down|about|your|the|an?|when|if|whether|before|as)(?!\\p{L})))[:,]? +(?=\\S)"
                + "|please[,\\s]+(?:say|write)[:,]? +(?=(?:i|we)(?:['\u2019]\\p{L}+)? )"
                + "|(?:(?:sano|kerro|kirjoita|laita)(?: " + fi + ")?,? (?:ett[\u00e4a]|et(?= ))|sano " + fi + "(?!,? (?:kun|jos|ett[\u00e4a]|ette[in]|ettet|huomenna|suoraan|jotain|heti|itse)(?!\\p{L})))[:,]? +(?=\\S)"
                + "|(?:sano|kirjoita): +(?=\\S)|kirjoita,? +(?!.* (?:kort(?:tiin|teihin)|oveen|lappuun|listaan))(?=(?:hyv[\u00e4a][\u00e4a]|onnea|olen|oon|tulen)(?!\\p{L}))"
                + "|(?:sage?|schreibe?)(?: einfach)?(?:: +(?=\\S)|,? +(?=(?:ich(?! (?:doch|ja|mal|dir|euch|ihr|ihm|ihnen|auch|nicht|nichts|nur|sp\u00e4ter|gleich|morgen|heute|noch|gerne?|so|immer|lieber|besser|auf|es|das|dem|den|allen)\\b)|wir|alles gute|frohe[sn]?)(?!\\p{L})))"
                + "|(?:sage?|schreibe?) (?:ihr|ihm|ihnen" + name + ")[:,]? +(?=(?:ich|wir) ))");
    }

    /** The answer to "What should I write to Margit?": "say I'm late" and "tell Margit I'm late" are the text "I'm late". */
    static String text(String heard, String to) {
        String t = instruction(to).matcher(UM.matcher(heard.trim()).replaceFirst("")).replaceFirst("");
        return t.isEmpty() ? "" : t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
    }

    static String text(String heard) { return text(heard, null); }
}
