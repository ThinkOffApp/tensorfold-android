package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The story alone, as the chat model writes it before anybody thinks of pictures: some notes, a title and six numbered
 * pages. Asked for the whole book in one JSON object, the same model fills in a form; asked for a story, it tells one.
 */
final class StoryText {
    private static final Pattern START = Pattern.compile("(?m)^\\W*STORY\\W*$");
    private static final Pattern TITLE = Pattern.compile("(?i)\\W*(?:title|otsikko|nimi|titel)\\W*:\\W*?(\\S.*)");
    private static final Pattern PAGE = Pattern.compile("(?i)[\\s*#]*(?:page |sivu |seite )?(\\d{1,2})[.:)][\\s*]*(.*)");
    /** The lines of the notes that say who is who. The rest would make the illustrator draw what is not on the page. */
    private static final Pattern WHO = Pattern.compile("(?i)hero|other|second|who|companion|friend|and:");
    private static final int NOTES = 900;

    /** {@code notes}: who is in the story, for the illustrator. {@code title}: "" when the model forgot it. */
    final String title, notes;
    final List<String> pages;

    private StoryText(String title, List<String> pages, String notes) {
        this.title = title;
        this.pages = Collections.unmodifiableList(pages);
        this.notes = notes;
    }

    /** The same people with the words of another language, or with the title that another answer had. */
    StoryText with(String title, List<String> pages) { return new StoryText(title, pages, notes); }

    static StoryText parse(String answer) throws StoryPlan.Problem {
        String all = Thoughts.answer(answer, true), before = "", story = all;
        for (Matcher m = START.matcher(all); m.find(); ) {
            before = all.substring(0, m.start());
            story = all.substring(m.end());
        }
        String title = "";
        List<String> pages = new ArrayList<>();
        boolean open = false;
        for (String line : story.split("\n")) {
            Matcher page = PAGE.matcher(line), name = TITLE.matcher(line);
            if (page.matches() && Integer.parseInt(page.group(1)) == pages.size() + 1) {
                pages.add(page.group(2));
                open = true;
            } else if (pages.isEmpty() && title.isEmpty() && name.matches()) {
                title = plain(name.group(1)).replaceAll("^[\"\u201c\u201d\u201e]+|[\"\u201c\u201d]+$", "").trim();
            } else if (line.trim().isEmpty()) {
                open = open && pages.size() < StoryPlan.PAGES;   // what follows the last page is a remark, not the story
            } else if (open) {
                int last = pages.size() - 1;
                pages.set(last, pages.get(last) + " " + line);
            }
        }
        for (int i = 0; i < pages.size(); i++) pages.set(i, plain(pages.get(i)));
        if (pages.size() != StoryPlan.PAGES) {
            throw new StoryPlan.Problem("There are " + pages.size() + " pages, but there must be exactly " + StoryPlan.PAGES
                    + ", each on one line that starts with its number.");
        }
        StringBuilder notes = new StringBuilder();
        for (String line : before.split("\n")) {
            if (WHO.matcher(line.substring(0, Math.min(40, line.length()))).find()) notes.append(plain(line)).append('\n');
        }
        return new StoryText(title, pages, notes.length() > NOTES ? notes.substring(0, NOTES) : notes.toString().trim());
    }

    private static String plain(String s) { return s.replaceAll("[\\s\\p{Cc}\u00a0\uFFFD*]+", " ").trim(); }

    /** What the next request gets to read: the title and the numbered pages. */
    String told() {
        StringBuilder out = new StringBuilder(title.isEmpty() ? "" : "Title: " + title + "\n");
        for (int i = 0; i < pages.size(); i++) out.append(i + 1).append(". ").append(pages.get(i)).append('\n');
        return out.toString().trim();
    }

    /** The lesson, said in so many words. A reader wants to find it alone. */
    private static final Pattern LESSON = Pattern.compile("(?i)\\b(?:(?:let['\u2019]s|let us|we (?:can|could|should|must|need to|have to)) (?:\\w+ )?(?:try|work|do|build|make|join|fix|share)\\b[^.!?]{0,30}\\btogether"
            + "|neither (?:\\w+ ){0,2}alone|(?:could|would|can)(?: not|n['\u2019]t|not) [^.!?]{0,40}\\balone|(?:better|stronger|more) together|together(?:,)? (?:it['\u2019]s|it is|they are|we are|they were|they could|we can)"
            + "|need(?:ed|s)? each other|work(?:ed|s|ing)? (?:as a team|together)|(?:learned|learnt|realised|realized|understood|knew now) that|more alike|not so different)\\b");

    /** What makes a story weaker and is worth a second request, but never a reason to refuse a book. */
    List<String> wants(String language) {
        List<String> wants = new ArrayList<>();
        if (title.isEmpty()) wants.add("The first line of the story must be its title, like \"Title: The Blue Kettle\".");
        int speaks = 0, undotted = 0;
        for (String page : pages) {
            if (StoryPlan.speaks(page)) speaks++;
            if ("fi".equals(language) && page.length() > 50 && !page.matches(".*[\u00e4\u00f6\u00c4\u00d6].*")) undotted++;
        }
        if (speaks < 2) wants.add("Let people speak out loud on at least two pages.");
        for (int i = 0; i < pages.size(); i++) {
            Matcher lesson = LESSON.matcher(pages.get(i));
            if (lesson.find()) wants.add("Page " + (i + 1) + " says the lesson out loud (\"" + lesson.group() + "\"), so show there what somebody does or finds.");
        }
        // One Finnish page without a dot can happen, two are spelled wrong.
        if (undotted > 1) wants.add("The Finnish is spelled without its dots, so write every \u00e4 and \u00f6 (\"Hyv\u00e4\u00e4 y\u00f6t\u00e4\", never \"Hyvaa yota\").");
        return wants;
    }
}
