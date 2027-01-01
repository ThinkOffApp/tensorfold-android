package com.thinkoff.tensorfold;

import java.util.List;

/** Who a wish is for, and which words a bedtime story leaves out, in English, Finnish and German. */
public final class StoryRulesTest {
    private static int n;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        n++;
    }

    /** The first word that does not suit, or null. */
    private static String scene(String text) {
        List<String> found = StoryRules.scenes(text, false);
        return found.isEmpty() ? null : found.get(0);
    }

    public static void main(String[] args) {
        for (String wish : new String[]{"Make a bedtime story of two cats on a rainy camping trip with pictures, narration and sound",
                "Two cats in the rain", "", "A story for my son about a ship", "A story for adults to read to my little girl",
                "a bedtime story for grown-ups", "A story about an adult cat", "A story for adults with 5 year old twins",
                "Satu kahdesta kissasta", "Tarina aikuisille, jonka voi lukea lapselle", "Eine Geschichte über zwei Katzen",
                "Eine Geschichte für Erwachsene und Kinder", "고양이 두 마리",
                "A story for my wife and our two kids", "Tarina aikuiselle ja lapselle", "Ein Märchen für meine kleine Tochter und Erwachsene"}) {
            check(StoryRules.bedtime(wish), "bedtime: " + wish);
        }
        for (String wish : new String[]{"A crime story for adults", "A story for grown-ups about a storm", "not for children: a sea battle",
                "An adult story about a detective", "A story for my wife about our boat", "Jännityskertomus aikuisille",
                "Eine Geschichte für Erwachsene", "A story for adults, not for children, in a castle", "Nicht für Kinder: ein Krimi",
                "A story for adults about a girl and a dragon", "a quiet story for an adult about a lighthouse keeper and his daughter", "a story for adults about childhood",
                "tarina aikuiselle majakanvartijan pojasta", "tarina vaimolleni", "tarina minulle aikuisena", "eine Geschichte für meine Frau", "Eine Geschichte für meinen Mann"}) {
            check(!StoryRules.bedtime(wish), "not bedtime: " + wish);
        }

        check(StoryRules.wish("Two cats on a rainy camping trip") == null && StoryRules.wish("Kaksi kissaa sateessa") == null, "wish");
        check(StoryRules.wish(null) != null && StoryRules.wish(" \n") != null, "empty wish");
        StringBuilder wish = new StringBuilder();
        while (wish.length() < 500) wish.append("rain ");
        check(StoryRules.wish(wish.toString()) == null && StoryRules.wish(wish + "x") != null, "wish of 500 characters");
        for (String fine : new String[]{"A bedtime story for my daughter about a bear who takes a bubble bath", "A story for my 4 year old son about a duck in the bathtub",
                "story about a baby elephant's first bath", "a story about a boy and his grandpa in the sauna", "a story about a girl asleep in bed with her teddy bear",
                "a girl in bed with her mom reading a book", "Bedtime story where my mom tucks me in bed", "a tissue paper lantern for the kids", "My mom kisses me good night"}) {
            check(StoryRules.wish(fine) == null, "an ordinary evening: " + fine);
        }
        for (String bad : new String[]{"a naked person", "a naked girl in the bath", "a girl in bed with a man", "a girl in bed with him", "a girl in a bikini", "a man covered in blood"}) {
            check("I can’t make a picture book of this wish. Please try another one.".equals(StoryRules.wish(bad)), "refused in the maker's words: " + bad);
        }
        check(ImageSafety.check("suicide").message.equals(StoryRules.wish("suicide")), "help is offered in ImageSafety's words");
        check(StoryRules.wish("고양이 두 마리").contains("English, Finnish or German"), "a language without word lists");

        for (String[] line : new String[][]{
                {"The old bear died in winter.", "died"}, {"Would the flower die?", "would the flower die"}, {"A grave under a tree.", "grave"},
                {"Pip hurt his paw.", "hurt"}, {"He had a small wound.", "small wound"}, {"The bird has a broken wing.", "broken wing"},
                {"A knight with a SWORD!", "sword"}, {"She shot at the target.", "shot at"}, {"She cut him with a knife.", "knife"}, {"He pointed a revolver at Luna.", "revolver"},
                {"Pip was lost.", "was lost"}, {"They lost their way.", "lost their way"}, {"A lost kitten.", "lost kitten"},
                {"Lost in the dark forest, they walked on.", "lost in the dark forest"}, {"Miso was left alone.", "left alone"}, {"She felt alone.", "felt alone"},
                {"Bolt stands alone on a dark forest path.", "alone on a dark forest"}, {"Milo was all by himself in the dark forest.", "by himself in the dark forest"},
                {"He couldn't find his way home.", "couldnt find his way"}, {"Mother left Milo and never came back.", "never came back"},
                {"The wolf ate the little rabbit.", "ate the little rabbit"}, {"Grandma never woke up again.", "never woke up again"},
                {"The tent burned down.", "burned down"}, {"A burning torch by the door.", "burning torch"},
                {"They sit by a camp-fire.", "camp fire"}, {"A campfire glows.", "campfire"}, {"A small fire beside the tent.", "fire"},
                {"Mimi struck their little lighter.", "struck their little lighter"}, {"He strikes a match.", "strikes a match"}, {"A box of matches.", "box of matches"},
                {"Mirri otti tulitikun.", "tulitikun"}, {"Sie nahm ein Streichholz.", "streichholz"}, {"Lightning over the lake.", "lightning"}, {"A distant thunderstorm.", "thunderstorm"},
                {"Karhu kuoli talvella.", "kuoli"}, {"Tassuun tuli haava.", "haava"}, {"Ritarilla on miekka.", "miekka"},
                {"Kissa eksyi metsään.", "eksyi"}, {"Pip jäi yksin.", "jäi yksin"}, {"Karhu söi pienen kanin.", "söi pienen kanin"}, {"Milo ei löytänyt kotiin.", "ei löytänyt kotiin"}, {"Nuotio teltan vieressä.", "nuotio"},
                {"Salama välähti.", "salama"}, {"Ukkonen jyrisi.", "ukkonen jyrisi"},
                {"Der Bär ist tot.", "tot"}, {"Sie hat sich verletzt.", "verletzt"}, {"Ein Ritter mit Schwert.", "schwert"},
                {"Sie haben sich verlaufen.", "sich verlaufen"}, {"Pip war allein.", "war allein"}, {"Er fand nicht nach Hause.", "fand nicht nach hause"}, {"Mama kam nie wieder zurück.", "kam nie wieder zurück"},
                {"Der Wolf fraß das kleine Kaninchen.", "fraß das kleine kaninchen"}, {"Am Lagerfeuer.", "lagerfeuer"},
                {"Ein Blitz über dem See.", "blitz"}, {"Ein Gewitter zieht auf.", "gewitter"}}) {
            check(line[1].equals(scene(line[0])), line[0] + " gave " + scene(line[0]));
        }
        for (String line : new String[]{"Pip lost a mitten.", "Lost in thought, Miso smiled.", "You are not alone.", "They were never left alone.",
                "The rain died down.", "The path wound through the forest.", "A shooting star crossed the sky.", "A fire glows in the fireplace at home.",
                "Fireflies dance around the tent.", "A lightning bug lands on the tent.", "Green shoots in spring.", "Grab a blanket.",
                "The two cats sleep curled up under one blanket in the tent, the moon shines on the lake.",
                "Kissa lepää aseman vieressä.", "Lehmä ammuu.", "Et ole koskaan yksin.", "Hän asettaa kukan pöydälle.", "Yksinkertainen talo, ystävä tuli teltalle.",
                "Salamanteri nukkuu.", "Karhu tapasi ketun.", "Die Katze will die Blüte sehen.", "Dies ist die Waffel.", "Du bist nicht allein.",
                "Ein Wunder am Donnerstag.", "Sie war müde.", "Der Hut war rot, auf dem Schoß lag Brot.",
                // from real answers of the chat model, and other lines that do no harm
                "\"I couldn't have done it alone,\" said Luma.", "Neither could have done it alone, and both knew it now.", "I could never find these alone.", "One cannot stand alone.",
                "The garden bloomed thicker than either had grown alone.", "Different, yes, but never alone again.", "\"I was scared of being alone.\"",
                "I guard these things so nobody gets hurt.", "He did it all by himself!", "Lohikäärme ei ollut surullinen koska yksin oli.", "Ukkonen ei kuulunut enää.",
                "Grandpa cut the cake with a big knife.", "A bread knife on the table.", "Dead leaves danced on the path.", "It did not hurt at all.",
                "Milo's red mitten was lost under the sofa.", "Vaari leikkasi leivän veitsellä.", "Ne istuivat haavan juurella.", "Haavan lehdet havisivat.", "Opa schnitt das Brot mit dem Messer.", "Allein der Mond war noch wach.",
                "Mila blew out the candle on her birthday cake.", "The bear ate the little bird's cake.", "They ate the chocolate bunny.", "Karhu söi linnun siemeniä.",
                "She never returned the book late.", "The rain grew lighter.", "His scarf matches the tent.", "The bag felt lighter.", "Pip lit the lamp.",
                "She found a lighter and softer blanket."}) {
            check(scene(line) == null, line + " gave " + scene(line));
        }

        // A night outdoors has no flame anywhere, also where the page itself names no tent.
        for (String trip : new String[]{"two cats on a rainy camping trip", "a night in a tent", "kaksi kissaa teltassa", "zwei Katzen im Zelt"}) check(StoryRules.camping(trip), "camping: " + trip);
        check(!StoryRules.camping("a cake with candles") && !StoryRules.camping("Hän asettaa kukan pöydälle"), "not camping");
        for (String line : new String[]{"Two cats warm their paws at a small crackling fire under the stars by a lake.", "Two cats roast marshmallows over glowing embers.",
                "Two cats sit around a burning candle.", "Tuli palaa järven rannalla.", "Kynttilä loistaa.", "Eine Kerze brennt."}) {
            check(!StoryRules.scenes(line, true).isEmpty() && StoryRules.scenes(line, false).isEmpty(), "no flame on a camping trip: " + line);
        }
        for (String line : new String[]{"Ystävä tuli teltalle.", "Minä tulen teltalle.", "Fireflies dance around the tent.", "A lantern glows in the tent."}) {
            check(StoryRules.scenes(line, true).isEmpty(), "fine on a camping trip: " + line + StoryRules.scenes(line, true));
        }
        check(StoryRules.scenes("The knight lost his way, and his sword. A sword! The tent burned down.", false).toString().equals("[sword, lost his way, burned down]"), "every word once");

        // A flame in a paper lantern is refused in every book.
        for (String book : new String[]{"Bruno folds a paper lantern.", "The lantern is made of paper.", "Hän taittelee paperista lyhdyn.", "Eine Laterne aus Papier."}) check(StoryRules.paperLantern(book), "paper lantern: " + book);
        for (String book : new String[]{"A lantern glows in the tent.", "A paper boat sails away.", "Mila blew out the candle on her birthday cake."}) check(!StoryRules.paperLantern(book), "no paper lantern: " + book);
        for (String line : new String[]{"Nora pressed the candle in the middle.", "Felix lit it with a long match.", "Dad lights the little tea light inside.", "The flame held.", "Kynttilä paloi lyhdyssä.", "Ein Teelicht brennt."}) {
            check(!StoryRules.lanternFlames(line).isEmpty(), "flame: " + line);
        }
        for (String line : new String[]{"The small battery lamp glowed.", "Fireflies danced.", "The lid matched the box.", "Fireworks far away.", "Pieni lamppu loisti.", "Die kleine Lampe leuchtet."}) {
            check(StoryRules.lanternFlames(line).isEmpty(), "no flame: " + line + StoryRules.lanternFlames(line));
        }

        for (String cue : new String[]{"wolves howling", "a monster growling", "fireworks", "a crying child", "people yelling", "horn honking", "whistle blowing",
                "glass breaking", "heavy metal drums", "dog growling", "loud rain", "distant thunder", "waves crashing", "a door slams", "a bang", "people shouting",
                "a lion's roar", "a dog barking", "Siren", "alarm clock", "screaming wind"}) check(!StoryRules.calm(cue), "not calm: " + cue);
        for (String cue : new String[]{"light rain on leaves", "soft rain on a tent", "slow water drops", "an owl far away", "a cat purring",
                "a small yellow music box", "quiet waves", "rain drumming on tent", "crystal chimes", "wind whistling through grass"}) check(StoryRules.calm(cue), "calm: " + cue);
        System.out.println("StoryRulesTest: " + n + " checks passed");
    }
}
