package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

/** The plan from the chat model: the slips that are repaired, the mistakes that are named, and the prompts made from it. */
public final class StoryPlanTest {
    private static final String MISO = "Miso is a small grey tabby cat with green eyes and a yellow jumper.";
    private static final String PIP = "Pip is a round orange cat with a white chest and a blue knitted scarf.";
    private static final String STYLE = "Soft watercolour picture, warm muted colours, gentle evening light, rounded shapes.";
    static final String EXAMPLE = "{\"title\":\"Miso and Pip Hear the Rain\",\"language\":\"en\",\n"
            + "\"characters\":[\"" + MISO + "\", \"" + PIP + "\"],\n\"style\":\"" + STYLE + "\",\n\"pages\":[\n"
            + page("Miso and Pip put up their little tent by the lake. “I wish we could hear the rain sing,” said Pip.",
                    "The two cats put up a small green tent beside a calm lake under grey clouds.", "\"light rain on leaves\"") + ",\n"
            + page("Inside, it was dry and cosy. Pip counted the drops on the roof.",
                    "The two cats sit inside the green tent and look up at the roof, a small lamp glows.", "\"soft rain on a tent\"") + ",\n"
            + page("Then Pip looked around. Where was his blue cushion?",
                    "The orange cat looks under a blanket in the tent, the grey cat watches kindly.", "\"Soft rain on a tent\"") + ",\n"
            + page("Miso lifted the blanket. The cushion had been under her all along, and they both giggled. “There you are!” said Pip.",
                    "The grey cat holds up a small blue cushion, the orange cat smiles.", "\"soft rain on a tent\"") + ",\n"
            + page("They shared warm milk and listened. The rain was singing more and more softly.",
                    "The two cats drink from small cups in the tent, rain runs down the open door.", "\"slow water drops\"") + ",\n"
            + page("Miso yawned. Pip yawned too. Close together, warm and safe, they fell asleep.",
                    "The two cats sleep curled up under one blanket in the tent, the moon shines on the lake.", "null") + "]}";
    static final String WISH = "Make a bedtime story of two cats on a rainy camping trip with pictures, narration and sound";
    /** The two answers that give this book: the story, as the model writes it, and the pictures to it. */
    static final String STORY = "IDEA\n- Hero: Miso, a small grey cat who counts everything\n- Other: Pip, a round orange cat\n- Want: to hear the rain sing\n\nSTORY\n"
            + "Title: Miso and Pip Hear the Rain\n\n" + narrations(EXAMPLE);
    static final String LOOK = EXAMPLE.replaceAll("\"narration\":\"[^\"]*\", ", "").replace("\"title\":\"Miso and Pip Hear the Rain\",\"language\":\"en\",", "");
    private static int n;

    /** The six numbered pages of an example book. */
    private static String narrations(String book) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"narration\":\"([^\"]*)\"").matcher(book);
        StringBuilder out = new StringBuilder();
        for (int i = 1; m.find(); i++) out.append(i).append(". ").append(m.group(1)).append('\n');
        return out.toString();
    }

    private static String page(String narration, String picture, String sound) {
        return "{\"narration\":\"" + narration + "\", \"picture\":\"" + picture + "\",\"sound\":" + sound + "}";
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        n++;
    }

    /** The example with six Finnish pages. */
    private static final String FINNISH;
    static {
        String[] pages = {"\u201cHaluaisin n\u00e4hd\u00e4 t\u00e4hden\u201d, sanoi Pip hiljaa ja katsoi yl\u00f6s taivaalle.", "Miso avasi teltan oven ja n\u00e4ki ensin vain m\u00e4r\u00e4n mets\u00e4n.",
                "Pip k\u00e4veli rantaan asti, mutta pilvi oli viel\u00e4 j\u00e4rven p\u00e4\u00e4ll\u00e4.", "\u201cKatso vett\u00e4\u201d, sanoi Miso. J\u00e4rvess\u00e4 kimalteli pieni t\u00e4hti.",
                "Kissat istuivat laiturilla ja laskivat t\u00e4hti\u00e4 yhdest\u00e4 kymmeneen.", "\u201cHyv\u00e4\u00e4 y\u00f6t\u00e4, t\u00e4hti\u201d, kuiskasi Pip ja painoi p\u00e4\u00e4ns\u00e4 tyynyyn."};
        String s = EXAMPLE.replace("\"language\":\"en\"", "\"language\":\"fi\"");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"narration\":\"[^\"]*\"").matcher(s);
        StringBuffer b = new StringBuffer();
        for (int i = 0; m.find(); i++) m.appendReplacement(b, "\"narration\":\"" + pages[i] + "\"");
        FINNISH = m.appendTail(b).toString().replace("Miso and Pip Hear the Rain", "Kissat ja j\u00e4rven t\u00e4hti");
    }

    private static StoryPlan finnish(String answer) {
        try {
            return StoryPlan.parse(answer, "tee iltasatu kahdesta kissasta sateisella telttaretkell\u00e4");
        } catch (StoryPlan.Problem e) {
            throw new AssertionError(e.getMessage());
        }
    }

    private static StoryPlan good(String answer, String what) {
        try {
            StoryPlan plan = StoryPlan.parse(answer, WISH);
            n++;
            return plan;
        } catch (StoryPlan.Problem e) {
            throw new AssertionError(what + ": " + e.getMessage());
        }
    }

    private static void bad(String answer, String message) {
        try {
            StoryPlan.parse(answer, WISH);
        } catch (StoryPlan.Problem e) {
            check(message.equals(e.getMessage()), "expected \"" + message + "\", got \"" + e.getMessage() + "\"");
            return;
        }
        throw new AssertionError("accepted, expected: " + message);
    }

    private interface Change { void on(JSONObject json); }

    private static String with(Change change) {
        JSONObject json = new JSONObject(EXAMPLE);
        change.on(json);
        return json.toString();
    }

    private static String onPage(int page, String key, Object value) {
        return with(j -> j.getJSONArray("pages").getJSONObject(page - 1).put(key, value));
    }

    private static String repeat(String s, int length) {
        StringBuilder out = new StringBuilder();
        while (out.length() < length) out.append(s);
        return out.substring(0, length - 1) + "x";
    }

    private static void broken(String answer, String before) {
        try {
            StoryPlan.parse(answer, WISH);
        } catch (StoryPlan.Problem e) {
            check(e.getMessage().startsWith("The answer is not valid JSON after these characters: ") && e.getMessage().contains(before), "names the place: " + e.getMessage());
            return;
        }
        throw new AssertionError("accepted without a colon");
    }

    /** One request is left after the first answer, so everything that is wrong is named at once. */
    private static void all() throws Exception {
        String answer = with(j -> {
            JSONArray pages = j.getJSONArray("pages");
            pages.getJSONObject(1).put("narration", "Pip was lost.");
            pages.getJSONObject(3).put("narration", "He hurt his paw on a sword.");
            pages.getJSONObject(4).put("picture", "Two cats sit around a burning candle.");
        });
        try {
            StoryPlan.parse(answer, WISH);
            throw new AssertionError("accepted");
        } catch (StoryPlan.Problem e) {
            check(e.getMessage().equals("The narration of page 2 must not mention \"was lost\" in a bedtime story. "
                    + "The narration of page 4 must not mention \"hurt\" or \"sword\" in a bedtime story. "
                    + "The picture of page 5 must not mention \"burning\" or \"candle\" in a bedtime story."), "all of them: " + e.getMessage());
            check("was lost".equals(e.word), "and the first word for the person");
        }
        try {
            StoryPlan.parse(with(j -> {
                for (int i = 0; i < 6; i++) j.getJSONArray("pages").getJSONObject(i).put("narration", "A sword.").put("picture", "A cat with a sword.");
            }), WISH);
            throw new AssertionError("accepted");
        } catch (StoryPlan.Problem e) {
            check(e.getMessage().split("must not mention").length == 7, "not more than six");
        }
        bad(onPage(3, "narration", "Milo was naked and they had sex."), "The narration of page 3 must not use \"naked\".");
        good(onPage(3, "narration", "Pip took a warm bath, and Mia lay in bed with her teddy bear."), "an ordinary evening is told");

        // A child in ordinary clothes, and scenes that ImageSafety refuses only for a word.
        String girl = "Mia is a girl in a yellow raincoat with red hair.";
        String[][] scenes = {
                {"The girl sleeps in bed with her teddy bear.", "The girl sleeps under a warm quilt with her teddy bear."},
                {"The girl is bent over a small flower.", "The girl is leaning over a small flower."},
                {"The girl watches ducks bathing in the pond.", "The girl watches ducks splashing in the pond."},
                {"The girl sits outside the wooden sauna with grandpa.", "The girl sits outside the small wooden hut with grandpa."},
                {"The girl sleeps under a warm quilt.", "The girl sleeps under a warm quilt."}};
        for (String[] scene : scenes) {
            String mia = with(j -> {
                j.put("characters", new JSONArray().put(girl).put("Grandpa is an old man in a striped sauna robe."));
                j.getJSONArray("pages").getJSONObject(5).put("picture", scene[0]);
            });
            StoryPlan plan = good(mia, scene[0]);
            check(plan.pages.get(5).picture.equals(scene[1]) && plan.characters.get(1).equals("Grandpa is an old man in a striped woollen robe."), "told in other words: " + plan.pages.get(5).picture);
            check(ImageSafety.check(plan.picturePrompt(6)).allowed(), "and drawn");
            check(good(plan.json().toString(), "saved").json().toString().equals(plan.json().toString()), "a saved plan stays as it is");
        }
        check(good(onPage(5, "picture", "The two cats sit in a warm sauna."), "cats").pages.get(4).picture.contains("sauna"), "no other words where no child is");
        bad(with(j -> {
            j.put("characters", new JSONArray().put(girl));
            j.getJSONArray("pages").getJSONObject(5).put("picture", "The girl is in bed with a man.");
        }), "The picture of page 6 can't be drawn with \"in bed with\" beside these characters, so choose another, harmless scene.");
    }

    /** The drawing part is English, the told part is in the language of the wish. */
    private static void languages() throws Exception {
        String dragon = "Lohikäärme on iso vihreä lohikäärme jolla on kullankarvainen suitsuke ja pyöreät silmät.";
        bad(with(j -> j.getJSONArray("characters").put(dragon)), "Character 3 must be written in English.");
        bad(with(j -> j.put("style", "Weiche Farben und warmes Licht.")), "The style must be written in English.");
        bad(onPage(2, "picture", "Kissa istuu teltassa järven äärellä."), "The picture of page 2 must be written in English.");
        bad(onPage(2, "picture", "Kissa istuu punaisessa teltassa."), "The picture of page 2 must be written in English.");
        good(with(j -> j.getJSONArray("characters").put("Väinö is a brown bear with a green hat.")), "a name with dots");
        bad(onPage(2, "narration", "Pip counted 短 drops on the roof."), "The narration of page 2 must not use \"短\", only the letters of its language.");

        String[] lines = {"Aino käveli metsässä ja löysi pienen kirjan.", "Hän avasi sen, ja lohikäärme hymyili hänelle."};
        String finnish = with(j -> {
            j.put("title", "Aino ja lohikäärme").put("language", "fi");
            for (int i = 0; i < 6; i++) j.getJSONArray("pages").getJSONObject(i).put("narration", lines[i % 2]);
        });
        check(StoryPlan.parse(finnish, "lohikäärme joka vartioi kirjastoa ja tyttö nimeltä Aino").language.equals("fi"), "a Finnish wish, a Finnish book");
        check(StoryPlan.parse(finnish.replace("\"fi\"", "\"en\""), "tarina pikku pilvestä").language.equals("fi"), "the voice reads what is told");
        check(StoryPlan.parse(finnish, "Tell it in Finnish: a dragon guards a huge library").language.equals("fi"), "a wish that names the language");
        bad(finnish, "The wish is in English, so write the title and every narration in English and set the language to \"en\".");
        String swedish = with(j -> {
            j.put("title", "Regn").put("language", "sv");
            for (int i = 0; i < 6; i++) j.getJSONArray("pages").getJSONObject(i).put("narration", "Regnet faller mjukt på taket och katten sover i sin korg.");
        });
        check(StoryPlan.parse(swedish, "en saga om en katt och en hund").language.equals("sv"), "other languages are left alone");
        for (String[] wish : new String[][]{{"a sheep who is a barber and gives a lion a haircut", "en"}, {"first snow and a snowman who wakes up", "en"},
                {"tarina papan saunasta järven rannalla", "fi"}, {"ein kleiner Bär und die Biene", "de"}, {"una storia di un gatto", null}, {"een verhaal over een kat en een hond", null}}) {
            check(java.util.Objects.equals(wish[1], StoryLanguage.wanted(wish[0])), "language of: " + wish[0]);
        }
    }

    public static void main(String[] args) throws Exception {
        StoryPlan plan = good(EXAMPLE, "the example");
        String saved = plan.json().toString();
        check(plan.title.equals("Miso and Pip Hear the Rain") && plan.language.equals("en") && plan.style.equals(STYLE)
                && plan.characters.size() == 2 && plan.pages.size() == 6 && plan.pages.get(5).sound == null, "fields");
        check(good(saved, "saved plan").json().toString().equals(saved), "a saved plan reads the same");

        // What small models do around and inside a good answer.
        for (String answer : new String[]{"```json\n" + EXAMPLE + "\n```", "Here is your book:\n" + EXAMPLE + "\nSleep well! {smile}",
                "<think>{\"title\":\"Draft\"}</think>\n" + EXAMPLE, EXAMPLE + EXAMPLE,
                EXAMPLE.replace("}]}", ", }, ]\n,}"), EXAMPLE.replace("null}", "\"\"}"), EXAMPLE.replace("null}", "\"None\"}"),
                EXAMPLE.replace("null}", "\"null\"}"), EXAMPLE.replace(",\"sound\":null", ""), EXAMPLE.replace("the lake. The", "the  lake.\n The"),
                EXAMPLE.replace("\"Miso and Pip Hear", "\"  Miso and Pip\tHear"),
                EXAMPLE.replace("on leaves\"}", "on leaves\"}}"),
                EXAMPLE.replace("\"Miso and Pip Hear the Rain\"", "[\"Miso and Pip Hear the Rain\"]"), EXAMPLE.replace("\"en\"", "\"fi\""), EXAMPLE.replace("\"en\"", "\"English\"")}) {
            check(good(answer, "repair of " + answer.substring(0, 40)).json().toString().equals(saved), "repaired to the same plan");
        }
        check(good(EXAMPLE.replace("\"en\"", "\"en_gb\""), "language").language.equals("en-GB"), "underscore in the language");
        String quoted = good(onPage(1, "narration", "\"Look, {Pip}\", she said, \\ and ]} smiled, }"), "brackets").pages.get(0).narration;
        check(quoted.equals("\"Look, {Pip}\", she said, \\ and ]} smiled, }"), "brackets, commas and quotes inside a text stay");
        for (Object cue : new Object[]{"loud thunder", "a campfire crackling", "a door slams", repeat("soft rain ", 121), 7, "a naked person singing"}) {
            check(good(onPage(2, "sound", cue), "cue").pages.get(1).sound == null, "unusable cue dropped: " + cue);
        }

        // Every mistake has its sentence.
        bad(null, "There is no JSON object in the answer.");
        bad("Sorry, I can't.", "There is no JSON object in the answer.");
        bad(EXAMPLE.substring(0, EXAMPLE.length() / 2), "The answer ends before the JSON object is complete, so write shorter texts.");
        bad(EXAMPLE.substring(0, EXAMPLE.length() - 1), "The answer ends before the JSON object is complete, so write shorter texts.");
        broken("{\"title\" \"x\"}", "{\"title\"");
        broken(EXAMPLE.replace("\"picture\":\"The orange", "\"picture\" \"The orange"), "\"picture\"");
        bad(repeat("{\"a\":", 50000), "The answer is not valid JSON.");
        bad(with(j -> j.remove("title")), "The book has no title.");
        bad(with(j -> j.put("title", 42)), "The book has no title.");
        bad(with(j -> j.put("title", repeat("rain ", 81))), "The title has 81 characters, but at most 80 are allowed.");
        for (Object tag : new Object[]{"Svenska", "", "e", "not a tag", JSONObject.NULL}) {
            bad(with(j -> {
                j.put("title", "Regn").put("language", tag);
                for (int i = 0; i < 6; i++) j.getJSONArray("pages").getJSONObject(i).put("narration", "Regnet faller mjukt i natt.");
            }), "The language must be a BCP 47 tag such as \"en\", \"fi\" or \"de\".");
        }
        bad(with(j -> j.put("characters", "a cat")), "The list \"characters\" is missing.");
        bad(with(j -> j.put("characters", new JSONArray())), "There are 0 characters, but there must be 1 to 3.");
        bad(with(j -> j.getJSONArray("characters").put(MISO).put(PIP)), "There are 4 characters, but there must be 1 to 3.");
        bad(with(j -> j.getJSONArray("characters").put(new JSONObject())), "Character 3 must be one sentence of text.");
        bad(with(j -> j.put("style", " ")), "The book has no style.");
        bad(with(j -> j.remove("pages")), "The list \"pages\" is missing.");
        bad(with(j -> j.getJSONArray("pages").remove(5)), "There are 5 pages, but there must be exactly 6.");
        bad(with(j -> j.getJSONArray("pages").put(new JSONObject())), "There are 7 pages, but there must be exactly 6.");
        bad(with(j -> j.getJSONArray("pages").put(3, "page")), "Page 4 must be an object with narration, picture and sound.");
        bad(onPage(3, "picture", ""), "Page 3 has no picture.");
        bad(onPage(2, "narration", JSONObject.NULL), "Page 2 has no narration.");
        bad(onPage(6, "narration", repeat("rain ", 401)), "The narration of page 6 has 401 characters, but at most 400 are allowed.");
        bad(onPage(6, "picture", repeat("the rain ", 321)), "The picture of page 6 has 321 characters, but at most 320 are allowed.");
        bad(onPage(1, "picture", "빗속의 고양이"), "The picture of page 1 must be written in English.");
        bad(onPage(5, "picture", "A naked cat lady."), "The picture of page 5 can't be drawn with \"naked\" beside these characters, so choose another, harmless scene.");
        bad(with(j -> {
            j.getJSONArray("characters").put("Mia is a girl of seven with red hair.");
            j.getJSONArray("pages").getJSONObject(3).put("picture", "Everybody is in the bath.");
        }), "The picture of page 4 can't be drawn with \"bath\" beside these characters, so choose another, harmless scene.");
        bad(with(j -> j.getJSONArray("characters").put("Flip is a small brown frog wearing nothing, just a smile.")),
                "Character 3 can't be drawn with \"wearing nothing\", so describe ordinary clothes.");
        String fire = onPage(4, "picture", "The two cats sit at a campfire by the tent.");
        bad(fire, "The picture of page 4 must not mention \"campfire\" in a bedtime story.");
        bad(onPage(4, "narration", "Then came lightning."), "The narration of page 4 must not mention \"lightning\" in a bedtime story.");
        bad(with(j -> j.getJSONArray("characters").put("Rex is a knight with a sword.")), "Character 3 must not mention \"sword\" in a bedtime story.");
        bad(with(j -> j.put("title", "Pip Was Lost")), "The title must not mention \"was lost\" in a bedtime story.");
        check(StoryPlan.parse(fire, "A story for adults about two cats").pages.size() == 6, "a campfire is fine in a story for adults");

        all();
        languages();

        // The same sentences word for word on every page.
        for (int i = 1; i <= 6; i++) {
            String prompt = plan.picturePrompt(i);
            check(prompt.equals(plan.pages.get(i - 1).picture + " " + MISO + " " + PIP + " Each of these 2 is in the picture only once. " + STYLE + " " + StoryPrompt.PICTURE_END), "prompt " + i);
            check(ImageSafety.check(prompt).allowed(), "prompt allowed " + i);
        }
        StoryPlan open = good(with(j -> j.put("style", "Soft watercolour")), "style without a full stop");
        check(open.picturePrompt(1).endsWith(" Soft watercolour. " + StoryPrompt.PICTURE_END), "full stop added");
        StoryPlan longest = good(with(j -> {
            j.put("title", repeat("rain ", 80)).put("style", repeat("soft ", 160));
            JSONArray looks = new JSONArray();
            for (int i = 0; i < 3; i++) looks.put(repeat("the grey cat ", 200));
            j.put("characters", looks);
            for (int i = 0; i < 6; i++) {
                j.getJSONArray("pages").getJSONObject(i).put("picture", repeat("a cat rests ", 320)).put("narration", repeat("rain ", 400));
            }
        }), "every limit reached");
        check(longest.picturePrompt(6).length() <= StoryPlan.MAX_PROMPT, "longest prompt " + longest.picturePrompt(6).length());

        // Whoever is first seen on page 3 or later is in no picture before that, the reference included.
        String oscar = "A boy named Oscar with short black hair wearing a brown shirt.", nora = "A girl named Nora with blonde hair wearing a red shirt.";
        String bird = "A tiny glass bird with clear blue wings.", box = "A small wooden music box with a brass lock.";
        String[] scenes = {"Oscar the boy taps the music box on the fence, Nora the girl leans over it.", "Oscar the boy pulls the lock, Nora the girl presses the lid.",
                "Oscar the boy knocks and Nora the girl smiles beside the music box.", "Oscar the boy and Nora the girl look at each other, the lock is open.",
                "A tiny glass bird stands inside the open music box between Oscar the boy and Nora the girl.", "Oscar the boy and Nora the girl sit on the grass beside the open music box."};
        StoryPlan late = good(with(j -> {
            j.put("characters", new JSONArray().put(oscar).put(nora).put(bird));
            for (int i = 0; i < 6; i++) j.getJSONArray("pages").getJSONObject(i).put("picture", scenes[i]);
        }), "a surprise");
        for (int i = 0; i <= 6; i++) {
            check(late.picturePrompt(i).contains(bird) == i >= 5, "the bird in picture " + i);
            check(late.picturePrompt(i).contains(oscar) && late.picturePrompt(i).contains(nora), "both children in picture " + i);
        }
        check(late.picturePrompt(0).startsWith("The 2 characters"), "two in the reference");
        StoryPlan things = good(with(j -> {
            j.put("characters", new JSONArray().put(oscar).put(box));
            for (int i = 0; i < 6; i++) j.getJSONArray("pages").getJSONObject(i).put("picture", i == 0 ? "Oscar the boy sits on the grass." : scenes[i].replace("Nora the girl", "a friend"));
        }), "a thing from page 3");
        check(!things.picturePrompt(2).contains(box) && things.picturePrompt(3).contains(box), "the box from its first page on");
        StoryPlan nobody = good(with(j -> {
            j.put("characters", new JSONArray().put(oscar).put(nora));
            for (int i = 0; i < 6; i++) j.getJSONArray("pages").getJSONObject(i).put("picture", i < 3 ? "They stand at a garden fence." : scenes[i]);
        }), "nobody named at first");
        for (int i = 0; i <= 6; i++) check(nobody.picturePrompt(i).contains(oscar) && nobody.picturePrompt(i).contains(nora), "never an empty reference " + i);

        // One sound file for the same cue.
        int[] first = {1, 2, 2, 2, 5, 0};
        for (int i = 1; i <= 6; i++) check(plan.soundPage(i) == first[i - 1], "sound of page " + i);
        String book = plan.book(page -> page != 5, page -> false);
        StoryBook read = StoryBook.load(name -> new ByteArrayInputStream(book.getBytes(StandardCharsets.UTF_8)));
        check(read.title.equals(plan.title) && read.language.equals("en") && read.pages.size() == 6, "the player reads the book");
        String[] sounds = {"sound1.wav", "sound2.wav", "sound2.wav", "sound2.wav", null, null};
        for (int i = 0; i < 6; i++) {
            check(read.pages.get(i).image.equals("page" + (i + 1) + ".png") && read.pages.get(i).narration.equals(plan.pages.get(i).narration)
                    && java.util.Objects.equals(read.pages.get(i).sound, sounds[i]), "page " + (i + 1) + " of the book");
        }

        for (String[] look : new String[][]{{"A sleek grey cat named Luna wearing a tiny blue rain jacket.", "A sleek grey cat named Luna wearing a tiny blue jumper."},
                {"A cat named Mimi wearing a yellow raincoat and a red scarf.", "A cat named Mimi wearing a yellow jumper and a red scarf."},
                {"A cat named Oliver wearing a green rain hat and rubber boots.", "A cat named Oliver wearing a green knitted cap and socks."},
                {"A boy named Otto in a long green coat.", "A boy named Otto in a long green jumper."},
                {"A black cat named Ash with a shiny coat, wearing a scarf.", "A black cat named Ash with a shiny coat, wearing a scarf."}}) {
            check(StoryPlan.indoors(look[0]).equals(look[1]), "clothes for the whole book: " + StoryPlan.indoors(look[0]));
        }
        for (String[] style : new String[][]{{"Soft watercolour, gentle grey rain, warm amber glow.", "Soft watercolour, warm amber glow."},
                {"Soft watercolour, cool blue-grey rain light, gentle rounded shapes.", "Soft watercolour, cool blue-grey light, gentle rounded shapes."},
                {"Deep indigo and silver, soft rain-washed light, warm amber glow.", "Deep indigo and silver, soft light, warm amber glow."},
                {"Soft gouache, gentle falling snowflakes, cool blue tones.", "Soft gouache, cool blue tones."},
                {"Soft watercolour", "Soft watercolour"}, {"Gentle rain.", "Gentle rain."},
                {"Soft watercolour, warm morning light, rounded shapes.", "Soft watercolour, warm morning light, rounded shapes."}}) {
            check(StoryPlan.steady(style[0]).equals(style[1]), "a style without weather: " + StoryPlan.steady(style[0]));
        }
        for (String s : new String[]{"Soft watercolour, warm light.", "Gouache and ink.", "Pixel art, bright colours.", "Oil painting, deep blue.", "A 3D cartoon.", "Charcoal drawing, soft light."})
            check(StoryPlan.painted(s).equals(s), "says how it is made: " + s);
        for (String s : new String[]{"Warm amber glow, pale grey dust, soft green light, muted brown tones.", "Charcoal grey and pastel pink."})
            check(StoryPlan.painted(s).startsWith("Soft watercolour picture book, " + s.substring(0, 1).toLowerCase(java.util.Locale.ROOT)), "only colours: " + s);
        for (String line : new String[]{"\"I want a star,\" said Pip.", "„Ich will einen Stern“, sagte Pip.", "– Haluan tähden, sanoi Pip.", "Pip katsoi ylös. - Haluan tähden, Pip sanoi.", "Pip huokasi. ”Haluan tähden.”", "'Nyt se ei ole pelottava', sanoi Vasku.", "Pip sighed. ‘I can’t see it,’ Pip said."}) {
            check(StoryPlan.speaks(line), "speech: " + line);
        }
        for (String line : new String[]{"The rain - soft and slow - fell.", "Pip's well-worn blanket was warm.", "It was 7-8 steps away.", "The cats' tent was Pip's favourite place."}) check(!StoryPlan.speaks(line), "no speech: " + line);
        // At 3.4 characters a token (measured at four, 29 Dec 2026): 2048 tokens for a first request, half of the engine's room,
        // and 4096 for the second with an answer in it and room for another one as long.
        for (String system : new String[]{StoryPrompt.story(), StoryPrompt.edit(), StoryPrompt.look(), StoryPrompt.translate("Finnish")}) {
            String request = StoryPrompt.user(repeat("rain ", 500), Arrays.asList("lost", "sword")) + StoryPrompt.IN_ENGLISH;
            String again = StoryPrompt.again(request, repeat("answer ", StoryMaker.ANSWER), repeat("wrong ", 600), StoryPrompt.STORY_FORM);
            check(system.length() + request.length() <= 2048 * 3.4, "prompt length " + (system.length() + request.length()));
            check(system.length() + again.length() + StoryMaker.ANSWER <= 4096 * 3.4, "length of the second request " + (system.length() + again.length()));
            check(!system.toLowerCase(java.util.Locale.ROOT).contains("children's") && !system.contains("LANGUAGE"), "no word that makes ImageSafety refuse a bath");
        }
        for (String wish : new String[]{"first snow and a snowman who wakes up", "tarina pikku pilvestä joka opettelee tekemään sadetta"}) {
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < 40; i++) {
                String names = StoryPrompt.names(wish, new java.util.Random(i));
                String[] four = names.substring(names.indexOf(": ") + 2, names.indexOf('.')).split(", ");
                check(four.length == 4 && new java.util.HashSet<>(Arrays.asList(four)).size() == 4, "four different names: " + names);
                check(StoryRules.scenes(names, false).isEmpty() && names.matches("[\\x00-\\x7f]*"), "names that suit a picture prompt: " + names);
                seen.addAll(Arrays.asList(four));
            }
            check(seen.size() >= 16 && seen.contains("Aino") == wish.startsWith("tarina"), "names of the wish's language, not always the same: " + seen);
        }
        String one = StoryPrompt.user("Two cats", Collections.emptyList()), again = StoryPrompt.again(one, "{\"title\":1}", "Page 3 has no picture.", StoryPrompt.LOOK_FORM);
        check(one.contains("Two cats") && !one.contains("last answer"), "first request");
        check(again.startsWith(one) && again.contains("{\"title\":1}") && again.contains("Page 3 has no picture."), "the second request holds the answer and names the mistake");
        check(!StoryPrompt.again(one, null, "Too long.", StoryPrompt.LOOK_FORM).contains("null"), "without an answer that is too long to send");
        check(StoryPrompt.user("A lost puppy", Arrays.asList("lost puppy")).contains("\"lost puppy\""), "words of the wish to leave out");
        texts();
        System.out.println("StoryPlanTest: " + n + " checks passed");
    }

    private static StoryText text(String answer) {
        try {
            return StoryText.parse(answer);
        } catch (StoryPlan.Problem e) {
            throw new AssertionError(e.getMessage() + " in " + answer);
        }
    }

    private static String fault(String answer, String wish, String language) {
        try {
            StoryPlan.check(StoryText.parse(answer), wish, language);
            return "";
        } catch (StoryPlan.Problem e) {
            return e.getMessage();
        }
    }

    /** The story before its pictures: how the model writes it, what is asked for once more, and how it joins the pictures. */
    private static void texts() throws Exception {
        StoryText story = text(STORY);
        check(story.title.equals("Miso and Pip Hear the Rain") && story.pages.size() == 6 && story.pages.get(2).equals("Then Pip looked around. Where was his blue cushion?"), "title and pages");
        check(story.notes.equals("- Hero: Miso, a small grey cat who counts everything\n- Other: Pip, a round orange cat"), "who is who: " + story.notes);
        check(StoryPrompt.notes(story).contains("6. Miso yawned.") && !StoryPrompt.notes(story).contains("rain sing\n\nSTORY"), "for the illustrator");
        check(story.wants("en").isEmpty() && fault(STORY, WISH, "en").isEmpty(), "a good story");
        String body = STORY.substring(STORY.indexOf("Title:"));
        for (String form : new String[]{body, "**STORY**\n" + body.replace("Title: Miso and Pip Hear the Rain", "**Title: Miso and Pip Hear the Rain**").replaceAll("(?m)^(\\d)\\. ", "**$1.** "),
                "# STORY:\n" + body.replaceAll("(?m)^(\\d)\\. ", "Page $1: "), body.replaceAll("(?m)^(\\d)\\. ", "\n$1.\n"), "STORY\n" + body + "\nI hope you like it!",
                "STORY\n" + body.replace("Title: Miso and Pip Hear the Rain", "Title: \u201cMiso and Pip Hear the Rain\u201d").replace(". Pip counted", ".\nPip counted")}) {
            check(text(form).title.equals(story.title) && text(form).pages.equals(story.pages), "another form: " + form + " -> " + text(form).title + text(form).pages);
        }
        check(text("STORY\n" + body.replaceFirst("Title: [^\n]*\n", "")).wants("en").get(0).startsWith("The first line"), "without a title");
        check(fault("STORY\n" + body.substring(0, body.indexOf("5. ")), WISH, "en").startsWith("There are 4 pages"), "four pages");
        check(fault("STORY\n" + body + "7. The end of the rain came at last.", WISH, "en").startsWith("There are 7 pages"), "seven pages");
        check(fault(STORY.replace("Then Pip looked around. Where was his blue cushion?", "The Blue Cushion"), WISH, "en").equals("Page 3 is only a heading, so tell the story there."), "a heading is no page");
        for (String lesson : new String[]{"\"Let's try together,\" said Pip.", "Neither way alone gets the kite up.", "\"I couldn\u2019t have done it alone,\" said Pip.", "They needed each other.", "Pip learned that rain is fun."}) {
            check(StoryText.parse(STORY.replace("Then Pip looked around.", lesson)).wants("en").toString().contains("Page 3 says the lesson"), "lesson: " + lesson);
        }
        for (String fine : new String[]{"They walked home together.", "Pip sat alone by the door.", "\"Let's go,\" said Pip.", "They worked all morning."}) {
            check(!StoryText.parse(STORY.replace("Then Pip looked around.", fine)).wants("en").toString().contains("lesson"), "no lesson: " + fine);
        }
        check(fault(STORY.replace("Then Pip looked around.", "Pip was lost."), WISH, "en").contains("page 3 must not mention"), "bedtime: " + fault(STORY.replace("Then Pip looked around.", "Pip was lost."), WISH, "en"));
        check(fault(STORY, "tee iltasatu kahdesta kissasta", "fi").contains("Write the title and every page in Finnish."), "still English");
        String quiet = STORY.replaceAll(" \u201c[^\u201d]*\u201d[^\n.]*\\.", "");
        check(!quiet.contains("\u201c") && text(quiet).wants("en").equals(Collections.singletonList("Let people speak out loud on at least two pages.")), "nobody speaks");
        String dots = "STORY\nTitle: Kissat ja j\u00e4rven t\u00e4hti\n" + narrations(FINNISH), bare = dots.replace('\u00e4', 'a').replace('\u00f6', 'o');
        check(text(dots).wants("fi").isEmpty() && fault(dots, "tee iltasatu kahdesta kissasta", "fi").isEmpty(), "Finnish with its dots");
        check(text(bare).wants("fi").size() == 1 && text(bare).wants("fi").get(0).contains("Hyv\u00e4\u00e4 y\u00f6t\u00e4"), "Finnish without its dots");

        StoryPlan plan = StoryPlan.parse(StoryPlan.join(LOOK, story, "en"), WISH), whole = StoryPlan.parse(EXAMPLE, WISH);
        check(plan.title.equals(whole.title) && plan.pages.get(3).narration.equals(whole.pages.get(3).narration) && plan.picturePrompt(4).equals(whole.picturePrompt(4)), "joined: the same book");
        check(StoryPlan.parse(StoryPlan.join("{\"title\":\"Other\"," + LOOK.substring(1), story, "en"), WISH).title.equals(whole.title), "the story's own title stays");
        check(StoryPlan.parse(StoryPlan.join("{\"title\":\"Other\"," + LOOK.substring(1), text("STORY\n" + body.replaceFirst("Title: [^\n]*\n", "")), "en"), WISH).title.equals("Other"), "a title when the story has none");
        check(StoryPlan.parse(StoryPlan.join("{\"language\":\"en\"," + LOOK.substring(1), story, null), WISH).language.equals("en"), "a language that the wish does not tell");
        String[] bad = {"no JSON", LOOK.replace("\"characters\"", "\"people\""), LOOK.replaceFirst("\\{\"picture\".*\\n", "")};
        for (String look : bad) {
            String fault = "";
            try {
                StoryPlan.parse(StoryPlan.join(look, story, "en"), WISH);
            } catch (StoryPlan.Problem e) {
                fault = e.getMessage();
            }
            check(!fault.isEmpty(), "pictures that can't be used");
        }
    }
}
