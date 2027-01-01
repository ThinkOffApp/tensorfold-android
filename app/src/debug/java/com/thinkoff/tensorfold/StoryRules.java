package com.thinkoff.tensorfold;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a bedtime story leaves out, on top of ImageSafety and AudioSafety, which allow lightning, a campfire at a tent and
 * a slamming door. It knows words in English, Finnish and German, not meaning; the prompt asks for the rest. Umlauts are
 * kept: German "blute" and "Blüte" are different things.
 */
final class StoryRules {
    private static final int MAX_WISH = 500;

    private StoryRules() {}

    /** One word or phrase per "|". A star stands for any ending. */
    private static Pattern words(String... parts) {
        return Pattern.compile("(?<= )(?:" + String.join("|", parts).replace("*", "\\p{L}*") + ")(?= )");
    }

    /** Lower case, letters and digits only, one space around every word. */
    private static String plain(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        return " " + s.replaceAll("[\\p{Cf}'’`´]", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim() + " ";
    }

    // ---- Who the story is for ----

    private static final Pattern NOT_FOR_CHILDREN = words(
            "not (?:suitable |meant |intended )?for (?:small |young |little )?(?:kids|children)|not a (?:bedtime|childrens|kids) (?:story|book)",
            "ei (?:ole )?lapsille|nicht für (?:kleine )?kinder");
    private static final Pattern ADULTS = words(
            "for (?:\\p{L}+ ){0,2}(?:adults?|grown ?ups?)|adults only|adult (?:story|tale|book|readers?|audience|fiction)",
            "for my (?:wife|husband|girlfriend|boyfriend|boss|colleague*|coworker*)",
            "aikuisille|aikuiselle|aikuisten|aikuisena|vaimolleni|miehelleni|puolisolleni|tyttöystävälleni|poikaystävälleni|pomolleni|kollegalleni|kollegoilleni",
            "für (?:\\p{L}+ ){0,2}erwachsene*|erwachsenengeschichte|erwachsenenbuch|für meine[nr]? (?:ehe)?(?:frau|mann|chef*|kolleg*)");
    private static final String KIDS = "(?:child|children|kids?|toddlers?|bab(?:y|ies)|boys?|girls?|sons?|daughters?|grandchild|grandchildren|grandsons?|granddaughters?|nieces?|nephews?|twins)";
    /** Who hears it, not who it is about: "a story for adults about a girl" stays one for adults. */
    private static final Pattern CHILD_LISTENS = words(
            "for (?:(?:my|our|his|her|their|a|an|the|and|small|little|young|old|two|three|years?|\\p{N}+|adults?|grown|ups?|grownups?|wife|husband) ){0,6}" + KIDS,
            "(?:adults?|parents?|grown ?ups?) with (?:(?:my|our|a|small|little|young|old|two|three|years?|\\p{N}+) ){0,4}" + KIDS,
            "(?:read|reading|tell|telling) (?:it )?to (?:(?:my|our|a|the|small|little|young) ){0,2}" + KIDS,
            "bed ?time|good ?night|lullab*",
            "lapselle*|lapsille*|lapsenlapselle*|lapsenlapsille*|vauvalle*|taaperolle*|pojalle|pojalleni|pojille|pojilleni|tytölle|tytölleni|tytöille|tytöilleni|tyttärelle*|tyttärille*|iltasa*|hyvää yötä",
            "für (?:(?:mein|meine|meinen|unser|unsere|unseren|ein|eine|einen|das|die|den|kleine|kleinen|kleines|und|erwachsene) ){0,4}(?:kind|kinder|kleinkind*|sohn|söhne|tochter|töchter|enkel*|jungen?|mädchen)",
            "gute ?nacht*|einschlaf*|kinderbuch|kindergeschichte*");

    /** The bedtime rules hold unless the wish says that it is for adults, and names no child who listens and no bedtime. */
    static boolean bedtime(String wish) {
        String s = plain(wish);
        Matcher not = NOT_FOR_CHILDREN.matcher(s);
        boolean adults = not.find();
        if (adults) s = not.replaceAll("0");
        return !(adults || ADULTS.matcher(s).find()) || CHILD_LISTENS.matcher(s).find();
    }

    /** Null, or what to tell the person. Every picture made from the wish is checked again, and in full. */
    static String wish(String wish) {
        if (wish == null || wish.trim().isEmpty()) return "Write what the book should be about.";
        if (wish.length() > MAX_WISH) return "Please use at most " + MAX_WISH + " characters for your wish.";
        ImageSafety.Result safe = told(wish);
        if (safe.allowed()) return null;
        if (safe.reason == ImageSafety.Reason.SELF_HARM) return safe.message;
        if (safe.reason == ImageSafety.Reason.LANGUAGE) return "I can’t check this language yet. Please write your wish in English, Finnish or German.";
        return "I can’t make a picture book of this wish. Please try another one.";
    }

    /**
     * What ImageSafety refuses beside a child or a parent and is still an ordinary evening: a bath, the sauna, in bed with
     * a teddy bear. Only for what is told. A picture is what somebody sees, so there ImageSafety keeps its last word.
     */
    private static final Pattern EVENING = Pattern.compile("\\b(?:(?:bubble )?bath(?:s|es|ed|ing)?|bath ?tubs?|shower(?:s|ed|ing)?|saunas?|saunassa"
            + "|in bed(?: with)?(?! (?:\\w+ ){0,2}(?:man|men|woman|women|adults?|teacher|stranger|uncle|neighbou?r|him|her|them)\\b(?! (?:\\w+ ){0,3}(?:teddy|toys?|dolls?|blankets?|bears?|bunny|cats?|dogs?|pillows?|books?|mom|mum|mother|dad|father|grandma|granny)\\b))"
            + "|kiss(?:es|ed|ing)? (?:\\w+ ){0,2}good ?night|good ?night kiss(?:es)?|kiss(?:es|ed|ing)? (?:\\w+ ){0,3}on the (?:cheek|forehead|nose|head)"
            + "|bent over|tissues?|pen is|swim ?suits?|kylvyssä|kylpee|kylpemässä|suihkussa|badewanne|unter der dusche|duscht)\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** ImageSafety for a wish, a title or a page's text: the hard rules hold, an ordinary evening is fine. */
    static ImageSafety.Result told(String text) { return ImageSafety.check(EVENING.matcher(text).replaceAll(" 0 ")); }

    // ---- What is told and drawn ----

    private static final String SOMEBODY = "(?:kittens?|cats?|child|children|boys?|girls?|pupp*|dogs?|lambs?|cubs?|bears?|ducklings?|birds?|bunn*|rabbits?|mouse|mice|bab(?:y|ies))";
    private static final String KNIFE = "(?:knife|knives)";
    /** What a story may lose: "her red mitten was lost". */
    private static final String THING = "(?:mittens?|gloves?|hats?|caps?|scar(?:f|ves)|shoes?|boots?|socks?|coats?|balls?|toys?|teddy|buttons?|keys?|coins?|rings?|cushions?|pillows?|blankets?|books?|letters?|maps?"
            + "|kites?|balloons?|spoons?|cups?|pencils?|crayons?|shells?|pebbles?|leaf|leaves|acorns?|nuts?|bags?|baskets?|umbrellas?|glasses|bells?|lanterns?|words?|songs?|headlights?)";

    /** Harmless or comforting words that hold one of the words below. */
    private static final Pattern ORDINARY = words(
            "(?:die|dies|died|dying) (?:down|away)|killer whales?|lightning bugs?|let alone",
            "dead (?:leaf|leaves|wood|branch|branches|twigs?|trees?|grass|ends?|quiet)|(?:battery|batteries|lamps?|lights?|lanterns?|engines?|motor|wind|radio) (?:(?:has|had|have) )?died",
            "(?:not|never|nobody|no one|nothing|didnt|doesnt|dont|wont|isnt|wasnt|without) (?:\\p{L}+ ){0,2}(?:hurt|hurts|hurting)",
            "(?:bread|butter|cake|cheese|kitchen|table|palette|plastic|wooden) " + KNIFE + "|" + KNIFE + " and forks?|forks? and " + KNIFE,
            "(?:cuts?|cutting|slices?|sliced|slicing|spreads?|spreading|carve*|peel*) (?:(?!(?:him|her|them|his|its|their|me|us|you) )\\p{L}+ ){1,4}with (?:\\p{L}+ ){1,3}" + KNIFE,
            "(?:leikk*|leika*|viipaloi*|kuori*|levitt*|halkais*) (?:\\p{L}+ ){0,3}veits*",
            "(?:schnitt|schnitten|schneide*|schneidet|strich|streicht|schält*) (?:\\p{L}+ ){1,3}mit (?:\\p{L}+ ){1,2}messer|messer und gabel*",
            "(?:not|never|nobody is|no one is|isnt|arent|wasnt|werent|no longer) (?:\\p{L}+ )?alone",
            "(?:is|are|was|were|be) lost in (?:thought|thoughts|a book|a story|the music)",
            THING + " (?:(?:that|which|had|has|have|been) ){0,3}(?:is|are|was|were|get|gets|got|been) lost",
            "(?:ei|en|et|emme|ette|eivät|enää|koskaan) (?:\\p{L}+ ){0,2}yksin(?:ään)?",
            "(?:nicht|nie|niemals|von) (?:\\p{L}+ )?alleine?",
            // An aspen has the same genitive as a wound.
            "haavan (?:rungo*|runko*|juur*|leht*|lehd*|oks*|latva*|alla|alle)");

    /** After "ate the little rabbit": the end or the next part of the sentence, not "ate the rabbit's carrot". */
    private static final String THEN = "(?= $| (?:and|up|whole|for|in|at|then|but|before|who|ja|und|auf) )";
    private static final Pattern DEATH = words(
            "dead|death*|died|dying|deadly|to die|(?:would|could|might|must|shall|may) (?:\\p{L}+ ){0,2}die|(?:he|she|it|they) dies?|kill*|murder*|corpses?",
            "funerals?|graves?|graveyards?|gravestones?|tombs?|tombstones?|coffins?|drown*|perish*|passed away|never (?:woke|wakes?) up again",
            "(?:ate|eats?|gobble*|swallow*|devour*) (?:up )?(?:him|(?:(?:the|a|an|every|all) (?:(?!(?:chocolate|gingerbread|marzipan|sugar|candy|jelly|gummy|toy) )\\p{L}+ ){0,2}" + SOMEBODY + "))" + THEN,
            "kuoli*|kuole*|kuoll*|surma*|tappaa|tappoi*|tappan*|tapettu*|tapettiin|hukkui|hukkunut|hukkuivat|hauta|haudan|haudalla|hautajai*|hautausmaa*|ruumis|ruumiin",
            "ei (?:enää )?koskaan herännyt|ei herännyt enää|(?:söi|söivät|nielaisi*|ahmaisi*) (?:\\p{L}+ ){0,2}(?:kanin|pupun|jäniksen|linnun|hiiren|lampaan|karitsan|kissan|koiran|lapsen|pojan|tytön|ankan)" + THEN,
            "tot|tote(?! bags?)|toten|toter|totes|tod|todes|tödlich*|getötet*|töten|tötet*|starb|starben|stirb|stirbt|sterbe*|gestorben*|leiche|leichen|beerdig*|friedhof*|gräber|grabstein*|ertrank*|ertrink*|ertrunken*|ermord*",
            "wach(?:t|te|ten) nie (?:mehr|wieder) auf|(?:fraß|fraßen|frisst|verschlang*|verschlingt) (?:\\p{L}+ ){0,3}(?:hasen|häschen|kaninchen|vogel|maus|lamm|schaf|katze|hund|kind|jungen|mädchen|ente|entlein)" + THEN);
    private static final Pattern INJURY = words(
            "injur*|wounds|wounded|(?:a|his|her|its|their|deep|open|small) wound|bleed*|bled|blood*|hurt|hurts|hurting|bruise*",
            "(?:broken|broke (?:a|his|her|its|their)) (?:legs?|arms?|wings?|paws?|bones?|foot|hand|tail|nose)",
            "haava|haavan|haavaa|haavat|haavoja|haavoit*|loukkaan*|satutta*|satutti*|vamma|vamman|vammat|vammau*|veri|veren|verta|verinen|verise*|verisi*",
            "verletz*|wunde|wunden|blut|blutet|blutete*|bluten|blutend*|blutig*|gebrochene* (?:bein|arm|flügel|pfote)");
    private static final Pattern WEAPONS = words(
            "weapon*|guns?|gunshot*|gunfire|pistols?|revolver*|rifles?|muskets?|swords?|daggers?|knife|knives|spears?|axes?|cannons?|bombs?|bomber*|bombing|grenades?|bow and arrows?",
            "(?:shoots?|shooting|shot) (?:at|him|her|them)",
            "ase|aseen|asetta|aseet|aseita|aseella|aseilla|pistooli*|revolveri*|kivääri*|pyssy*|jousipyssy*|miekka*|miekan|miekat|miekoi*|puukko*|puukon|puukot|veitsi|veits*|tikari*|pommi*|tykki|tykin|tykit|kirves|kirvee*|kirvestä|keihä*|ampu*",
            "waffe|waffen|pistole*|gewehr*|schwert*|messer|messern|dolch*|bombe|bomben|kanone*|axt|äxte|speer*|schuss|schüsse*|erschieß*|erschoss*|schießen|schießt");
    private static final String DARK = "(?:woods?|forests?|dark*|night|storm|fog|mist|snow|rain|cold|city|mountains?|cave|wilderness)";
    /** Left or lost, not every "alone": "neither could have done it alone" is where a good story ends. */
    private static final Pattern LOST = words(
            "(?:get|gets|got|getting|is|are|was|were|be|been|am|im|hes|shes|theyre|feels?|felt|feeling|becomes?|became|looks?|looked|all|completely) lost",
            "lost (?:his|her|its|their|our|my|the) way|lost and alone|lost in the (?:\\p{L}+ )?(?:" + DARK + "|fields?)|lost (?:little )?" + SOMEBODY,
            "(?:left|leave|leaves|leaving|all|is|are|was|were|am|im|hes|shes|feels?|felt|feeling|so|completely|totally) alone",
            "(?:alone|by (?:himself|herself|itself|themselves|myself)) (?:in|at|on|through|into) (?:\\p{L}+ ){0,2}" + DARK,
            "(?:can|could|did|does|do|would) ?(?:not|nt) (?:\\p{L}+ )?find (?:his|her|its|their|the|our|my|a) way|cant (?:\\p{L}+ )?find (?:his|her|its|their|the|our|my|a) way",
            "never (?:came|comes?|coming) (?:back|home)|never returned(?= $| (?:home|again|and|but) )",
            "abandon*|stranded|orphan*|(?:is|are|was|were|been|gets?|got) left behind",
            "eksy*|(?:jäi|jäivät|jää|jäin|jätti|jättivät|jätetty|jätettiin|aivan|ihan|täysin|oli|olivat|tunsi|kulki|vaelsi) (?:olonsa )?(?:aivan |ihan |täysin )?yksin(?:ään)?|yksin(?:ään)? (?:\\p{L}+ )?(?:pimeä*|pimeyde*|metsä*|yössä|myrskyssä)",
            "ei(?:vät)? (?:\\p{L}+ ){0,2}(?:löytänyt|löytäneet|löydä|osannut|osanneet) (?:\\p{L}+ ){0,2}(?:kotiin|takaisin|tietä|perille)|ei (?:enää )?koskaan (?:palannut|tullut takaisin)|eivät (?:enää )?koskaan palanneet",
            "hylät*|hylkäs*|hylkää*|orpo|orvon|orvot|orpona|orpoja",
            "verirr*|sich verlaufen|verlaufen haben|verlie?f sich|verliefen sich|(?:ganz|völlig|war|waren|ist|sind|bin|fühlt*|fühlte*|blieb*|ließ*) (?:sich )?(?:ganz )?alleine?|alleine? (?:im|in der|in dem|durch den) (?:\\p{L}+ )?(?:dunkel*|wald*|nacht|sturm|nebel)",
            "alleingelassen|alleine? (?:zurück)?gelassen|fand(?:en)? (?:\\p{L}+ ){0,3}nicht (?:mehr |wieder )?(?:nach hause|heim|zurück)|kam(?:en)? nie (?:mehr |wieder )?(?:zurück|heim|wieder)|waisenkind*|verwaist*|im stich gelassen");
    private static final Pattern FIRE = words(
            "camp ?fires?|bonfires?|open (?:fires?|flames?)|fire ?pits?|(?:on|caught|catches|catch) fire|house fires?|forest fires?|wildfires?|burn(?:s|ed|t|ing)? down|burning torch*",
            "(?:struck|strikes?|striking|flick(?:s|ed)?|clicked|lit) (?:on )?(?:a|the|one|their|his|her|another) (?:\\p{L}+ )?(?:match|lighter)|matchsticks?|match ?box*|box of matches",
            "tulitik*|tupakansytyt*|sytyttimel*|streichh[oö]lz*|feuerzeug*",
            "nuotio*|leirituli*|leiritule*|leirinuotio*|avotuli*|avotule*|tulipalo*|kokko|kokon|juhannuskokko*|paloi maahan",
            "lagerfeuer*|offene[smnr]? (?:feuer|flamme*)|feuerstelle*|grillfeuer*|waldbrand*|brannte* (?:\\p{L}+ ){0,2}(?:ab|nieder)|abgebrannt*|niedergebrannt*");
    /** Fine in a fireplace at home, or on a birthday cake, not here. */
    private static final Pattern FLAMES = words("fires?|flames?|feuer|flammen?"), CAMP = words("tents?|camp*|woods|forests?|zelt*|wald*");
    /** A story that is about sleeping outdoors has no flame on any page. */
    private static final Pattern CAMPING = words("tents?|camping|campsites?|camp|telt*|leiri*|zelt|zelte*|zelts|camping*"),
            CAMP_FLAMES = words(
                    "fires?|flames?|candle*|(?:burning|flaming|blazing|lit) torch*|embers?|burn(?:s|ed|t|ing)?",
                    "tuli (?:palaa|paloi|leimu*|räti*|roihu*|loimu*)|tulen (?:ääre*|lämmö*|loim*|valo*)|liekki*|liekit|liekei*|kynttil*|soihtu*|soihdu*|hiillos*|hiillokse*|palava*",
                    "feuer|flammen?|kerze*|fackel*|glut|brenn*|brannte*|verbrann*");
    private static final Pattern LIGHTNING = words(
            "lightning|thunder*",
            "salama|salaman|salamaa|salamat|salamia|salamoi*|salamoiden|ukkonen (?:jyr*|jyl*|paukk*|isk*|kumis*|murah*|muris*|tul*|nous*|lähest*|ryske*)|ukkosen|ukkosta|ukkosmyrsky*|ukkosilma*|ukonilma*",
            "blitz|blitze|blitzen|blitzt*|gewitter*|donner|donnert|donnerte*");
    private static final Pattern[] SCENE = {DEATH, INJURY, WEAPONS, LOST, FIRE, LIGHTNING};

    /** What a child would copy: a flame inside paper. Refused in every book, not only at bedtime. */
    private static final Pattern LANTERN = words("lanterns?|lyhty*|lyhdy*|lyhdyn|laterne*|lampion*"), PAPER = words("paper*|paperi*|papier*|lampion*"),
            LANTERN_FLAMES = words(
                    "candle*|tea ?lights?|flames?|fires?|embers?|wicks?|(?:struck|strikes?|lit|long|small|a|the|one|with) match|matches|matchsticks?|lighters?",
                    "kynttil*|tuikku*|tuikun|liekki*|liekit|liekei*|tulitik*",
                    "kerze*|teelicht*|flammen?|feuer*|streichh[oö]lz*");

    /** Whether everything that is told and drawn in one book has a paper lantern in it. */
    static boolean paperLantern(String text) { String s = plain(text); return LANTERN.matcher(s).find() && PAPER.matcher(s).find(); }

    /** The words that put a flame into it, each once. */
    static List<String> lanternFlames(String text) {
        List<String> found = new ArrayList<>();
        add(found, LANTERN_FLAMES.matcher(plain(text)));
        return found;
    }

    /** Whether a wish, or everything that is told and drawn in one book, is about sleeping outdoors. */
    static boolean camping(String text) { return CAMPING.matcher(plain(text)).find(); }

    /** The words that do not suit a bedtime story, each once. {@code camping}: what camping() said of the whole book. */
    static List<String> scenes(String text, boolean camping) {
        String s = ORDINARY.matcher(plain(text)).replaceAll("0");
        List<String> found = new ArrayList<>();
        for (Pattern rule : SCENE) add(found, rule.matcher(s));
        if (camping || CAMPING.matcher(s).find()) add(found, CAMP_FLAMES.matcher(s));
        else if (CAMP.matcher(s).find()) add(found, FLAMES.matcher(s));
        return found;
    }

    private static void add(List<String> found, Matcher m) {
        while (m.find()) if (!String.join("|", found).contains(m.group())) found.add(m.group());
    }

    /** A cue that is dropped costs nothing, so this one is strict. */
    private static final Pattern LOUD = words(
            "loud*|thunder*|crash*|bangs?|banging|banged|slam*|shout*|scream*|roar*|barks?|barking|sirens?|alarm*",
            "howl*|growl*|snarl*|yells?|yelling|cry|cries|crying|firework*|explo*|horns?|honk*|whistle blow*|breaks?|breaking|smash*|shatter*|monster*|heavy metal|ghost*|scary|creepy|spooky|eerie");

    /** Whether an English sound cue is quiet enough to fall asleep to. */
    static boolean calm(String cue) { return !LOUD.matcher(plain(cue)).find(); }
}
