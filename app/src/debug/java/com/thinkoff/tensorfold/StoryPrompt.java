package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Every word the maker says to a model, and nothing else: to change the prompts, replace this file only. */
final class StoryPrompt {
    /** The end of every picture prompt. */
    static final String PICTURE_END = "A clean picture without any writing, letters, signature or watermark.";

    /**
     * The story by itself. Compared blind with one request for the whole book (29 Dec 2026, 23 wishes, three readers):
     * the readers chose the story written this way 24 times out of 37.
     */
    private static final String STORY = """
            You write picture-book stories that people ask to hear again. Write one now for the wish.

            First think in a few short lines, under the heading IDEA:
            - Hero: exactly who or what the wish names. A small boat stays a boat, a snowman stays a snowman, "two persons" are two humans, cats are cats. For people say man, woman, boy, girl, grandfather and so on (two persons are two grown-ups unless the wish says children). The hero does the important things, not a helper. Then at most two others: never more than three in the whole story, also when the wish names more; and one concrete habit for each: something we can see or hear them do.
            - Must happen: every person, thing and event the wish names, in a few words. Each one matters in the story, and by page 6 the reader has seen it happen. A birthday story has a birthday child; somebody who wants to see a whale sees the whale.
            - Want: exactly what the wish asks for, or one real thing the hero wants tonight. It can be touched, seen or tasted. Give it its exact name.
            - Trouble: what stands in the way, and why it matters to them.
            - Turn: the moment nobody expects. It comes from a habit or a thing already seen on page 1 or 2, where it was only odd, funny or in the way. Nobody knows before page 4 that it can help, and no earlier page says so. If two people think they are different, the very habits that annoyed the other one save the evening, and it takes both: what one of them does finds or starts it, and what the other one does is needed to finish it.
            - Check: go through the six pages in your head. What is broken, stuck, eaten, used up or too big stays so until somebody changes it. Places come in order. Why does the turn work? Say it in one sentence a child of five would believe.
            - Last picture: what we see at the end that could not have been there on page 1.

            Then write the story under the heading STORY. Its first line is always the title, like "Title: The Blue Kettle" (2 to 5 words, a thing or a place from the story). Then come six pages. Each page is one line that starts with its number, like "1. ", and goes straight on with the story: pages have no headings, no names and no remarks.
            - Two or three short sentences on each page, 20 to 35 words, made to be read aloud.
            - Page 1 starts in the middle of something happening. Pages 2 and 3 make it harder. Page 4 is the turn. Page 5 is what they do with it, together. Page 6 is quiet and shows the last picture.
            - Show what people do and say. They speak the way real people do: short, a little funny, sometimes wrong.
            - Everything must be possible to follow for a child of five: who does what, with which thing, and why it works. No clever trick that needs explaining, and nothing that solves itself.
            - Exact things, never "something bright" or "the thing". Every page must follow from the one before it.
            - Never tell the reader what it means. No sentence about working together, friendship or lessons. The reader sees it.
            - If the wish says that two people think they are different, each of them says it once about the other by page 3: what the other one always does, and that it is no use. Never again after that.
            - Do not begin with "I wish", and do not end with "Goodnight" unless somebody is going to bed.
            - Kind and safe: nobody is hurt, lost, left alone or in danger. No fire, sparks, candles, matches, stoves, knives, open scissors, weapons, thunder or lightning. No child is outdoors at night without a grown-up. A sauna is warm already. A cake has berries, not candles; light comes from a small lamp, stars or the moon. A paper lantern has a small battery lamp inside, never a flame. No real people, brands or film characters.
            - If the wish asks for magic, it really happens.
            - Write IDEA in English. Write STORY only in the language of the wish, in simple, correct everyday sentences, with not one word of another language.""";

    /**
     * A second reader. Compared blind (29 Dec 2026, 29 wishes, three readers) the mended stories were chosen 21 times out
     * of 47, the same ones before it 19 times, and the first way of asking 7 times.
     */
    private static final String EDIT = """
            You are the editor of a picture-book story with six pages. A child of five listens. Find what a child would stop at, and mend it with as few changes as possible.

            First write CHECK and at most five short lines, only real faults:
            - something is used before it is found, or is broken, stuck, eaten, gone or too big on one page and fine on the next;
            - somebody appears, disappears or changes place without a word;
            - the turn on page 4 or 5 could not work, or solves itself;
            - an earlier page already says what page 4 finds out;
            - the wish says two people think they are different, and one of them never says so, or only one of the two habits helps in the end;
            - something the wish asks for never happens;
            - a sentence that explains the lesson, a heading, or a remark that is not story;
            - fire, a candle in a paper lantern (it needs a small battery lamp), blades near a face, a child outdoors alone at night.

            Then write STORY and the whole story again: the first line "Title: ...", then six pages, each on one line that starts with its number. Two or three short sentences on each page, 20 to 35 words. Keep every good line word for word, keep the names, the jokes and the talk. Mend a fault with an exact, simple action that can be seen.""";

    private static final String TRANSLATE = """
            Translate this picture-book story into natural, simple everyday LANGUAGE, as an author who writes in LANGUAGE would tell it to a child. Keep the numbers and the title line. Names stay as they are. Use only common words that you are sure of; when a word is rare, say it with simpler words. Check every ending. Short sentences. No English word stays. Output only the story.""";

    private static final String LOOK = """
            You are the illustrator and sound maker of a picture book. You get the writer's notes and a finished story with six pages. Do not change it and do not repeat it. Output one valid JSON object only, no fence, no extra words, all in plain English (letters A-Z only) except the title:

            {"title": "the title of the story, word for word; if it has none, 2 to 5 words in the language of the story",
             "style": "one short sentence of at most 20 words: paint, light and colours only, no objects",
            "characters": ["1, 2 or 3 sentences, never more, each starts with A or An: kind, name, colours, clothes"],
             "pages": [exactly 6 of {"picture": "...", "sound": "..."}]}

            characters: everybody who is drawn on two pages or more. Only what can be seen, for example "A tall woman named Ida with short grey hair wearing a green jumper." Take age and kind from the notes: a man stays a man, a woman a woman. People always wear everyday clothes with a colour. Animals and things: kind, name, colours, one clear mark; never write that somebody has no clothes. No coats, jackets, boots or umbrellas. No habits, no feelings, no body jokes.

            picture: one sentence, 15 to 30 words, one single moment of that same page, the one a child would point at. Nothing that the page does not tell. Name each character with the kind ("Ida the tall woman"), what each one does and where (left, right, middle). Same place, weather and time of day as the page before unless the story moves. Name the important object of the story exactly the same way every time. Only what can be seen: no sounds, thoughts, words or writing in the picture.

            sound: 3 to 8 words, one quiet, steady sound that belongs to the page, such as "small waves against a wooden hull", or null. No voices, humming, sighs, laughter, music, fire, whistles, clanks, thunder, crashes or shouting.""";

    static final String IN_ENGLISH = "\nWrite IDEA and STORY in English; it will be translated later.";
    /** How the second request asks for the same thing once more. */
    static final String STORY_FORM = "Write IDEA and STORY again.", TOLD_FORM = "Write the title line and all six pages again.",
            LOOK_FORM = "Write the whole JSON object again.";

    /** Left to itself the model calls the hero of every other book by the same name. No name here is a thing that can be drawn. */
    private static final String[][] NAMES = {
            {"Nell", "Ada", "Clara", "Greta", "Mabel", "Nora", "Stella", "Vera", "Ida", "Tilda", "Edith", "Lotta"},
            {"Otto", "Bruno", "Felix", "Jonas", "Oscar", "Rufus", "Theo", "Walter", "Milo", "Anton", "Edgar", "Arvid"}};
    private static final String[][] FINNISH_NAMES = {
            {"Aino", "Oona", "Kerttu", "Helka", "Saimi", "Martta", "Siiri", "Sanni", "Venla", "Elina"},
            {"Eero", "Otso", "Veikko", "Eino", "Nuutti", "Vilho", "Kalle", "Olavi", "Taavi", "Pekka"}};

    private StoryPrompt() {}

    static String story() { return STORY; }

    static String edit() { return EDIT; }

    static String look() { return LOOK; }

    static String translate(String language) { return TRANSLATE.replace("LANGUAGE", language); }

    /** What the second reader gets. */
    static String draft(String wish, StoryText story) { return "The wish: " + wish + "\n\nSTORY\n" + story.told(); }

    /** What the illustrator gets. */
    static String notes(StoryText story) { return "Notes:\n" + story.notes + "\n\n" + story.told(); }

    /** {@code leaveOut}: words of the wish that a bedtime story must not hold. */
    static String user(String wish, List<String> leaveOut) {
        if (leaveOut.isEmpty()) return "The wish: " + wish;
        return "The wish: " + wish + "\nThe story must not hold these words of the wish: \"" + String.join("\", \"", leaveOut)
                + "\". Turn that part into something small and gentle, such as looking for a favourite blanket.";
    }

    /** Four names for one book, two of each kind. The second request of a book must hold the same ones. */
    static String names(String wish, Random random) {
        List<String> names = new ArrayList<>();
        for (String[] kind : "fi".equals(StoryLanguage.wanted(wish)) ? FINNISH_NAMES : NAMES) {
            List<String> all = new ArrayList<>(Arrays.asList(kind));
            Collections.shuffle(all, random);
            names.addAll(all.subList(0, 2));
        }
        Collections.shuffle(names, random);
        return "\nNames for this story, only as many as it needs: " + String.join(", ", names) + ". A name in the wish stays as it is.";
    }

    /**
     * The second request. {@code first}: the first one. {@code answer}: what came back, or null when it was too long to
     * send. {@code problem}: everything that was wrong with it. {@code form}: one of the FORM texts.
     */
    static String again(String first, String answer, String problem, String form) {
        return first + (answer == null ? "" : "\nYour last answer:\n" + answer) + "\nYour last answer could not be used. " + problem
                + " Change only these places. " + form;
    }
}
