package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * The empty chat's starters: each shows something a cloud chatbot can't (a live page made on the phone, a private
 * question answered on the phone) and opens the mode it needs. The same wording as the iPhone app; this app has no
 * file attach, so "Ask privately" is a private question in plain words instead of the iPhone's document question.
 * The fourth, "Today", is one of 30 prompts picked by the day of the year (the iPhone's DailyStarter list).
 */
final class Starters {
    private Starters() {}

    /** CANVAS turns Canvas on before sending; TEXT turns it off, so the answer comes as text. */
    enum Action { CANVAS, TEXT }

    static final class Starter {
        final String label, icon, prompt;
        final Action action;

        Starter(String label, String icon, String prompt, Action action) {
            this.label = label;
            this.icon = icon;
            this.prompt = prompt;
            this.action = action;
        }
    }

    static final List<Starter> FIXED = List.of(
            new Starter("Make", "📝",
                    "Build me a packing list for a weekend in Helsinki, with boxes I can tick.", Action.CANVAS),
            new Starter("Play", "🎆", "Make fireworks I can launch by tapping.", Action.CANVAS),
            new Starter("Ask privately", "🔒",
                    "Help me prepare questions for my doctor about a health worry.", Action.TEXT));

    /** One "Today" prompt: a Canvas toy (canvas true) or a question in plain words. */
    static final class Daily {
        final String prompt;
        final boolean canvas;

        Daily(String prompt, boolean canvas) {
            this.prompt = prompt;
            this.canvas = canvas;
        }
    }

    /** The iPhone's DailyStarter.all, word for word and in the same order. */
    static final List<Daily> ALL = List.of(
            new Daily("A snow globe I can shake by tapping.", true),
            new Daily("Help me plan a calm morning routine.", false),
            new Daily("A night sky where tapping makes shooting stars.", true),
            new Daily("Give me three easy dinners from what is usually in a fridge.", false),
            new Daily("A garden where flowers grow wherever I touch.", true),
            new Daily("Help me write a kind message to a friend I have not called in a while.", false),
            new Daily("Bubbles I can pop, with a score.", true),
            new Daily("Explain compound interest like I am twelve.", false),
            new Daily("A lava lamp that changes colour when I tap.", true),
            new Daily("Make me a 10-minute stretching plan for my desk.", false),
            new Daily("A tiny piano with eight keys I can play.", true),
            new Daily("Help me sort out my week: ask me what is on it first.", false),
            new Daily("A fish tank where fish follow my finger.", true),
            new Daily("Give me five questions to ask myself before a big decision.", false),
            new Daily("A paint pad that draws rainbow lines.", true),
            new Daily("Help me plan a cheap, fun weekend at home.", false),
            new Daily("A countdown timer that ends in confetti.", true),
            new Daily("Teach me one useful phrase in five languages.", false),
            new Daily("A bouncing ball game where I keep the ball up.", true),
            new Daily("Help me write a short thank-you note to a teacher.", false),
            new Daily("Raindrops on a window that I can wipe away.", true),
            new Daily("What is a simple way to start journaling?", false),
            new Daily("A dice roller for two dice that shakes when I tap.", true),
            new Daily("Plan a 20-minute walk that feels like an adventure.", false),
            new Daily("A starfield I can fly through by holding the screen.", true),
            new Daily("Help me say no politely to an extra task at work.", false),
            new Daily("A memory game with six pairs of cards.", true),
            new Daily("Give me a calming breathing exercise I can do now.", false),
            new Daily("A clock that shows the time as growing circles.", true),
            new Daily("Help me make a packing list for a day at the beach.", false));

    /** The prompt for the day of the year (1 to 366) of `day`, going round the list: the same all day. */
    static Daily pick(Calendar day, List<Daily> list) {
        if (list.isEmpty()) throw new IllegalArgumentException("empty list");
        int d = day.get(Calendar.DAY_OF_YEAR);
        return list.get((Math.max(1, d) - 1) % list.size());
    }

    static Daily pick(Calendar day) {
        return pick(day, ALL);
    }

    /** The three fixed starters and the day's own one. */
    static List<Starter> forDay(Calendar day) {
        Daily today = pick(day);
        List<Starter> out = new ArrayList<>(FIXED);
        out.add(new Starter("Today", "☀️", today.prompt, today.canvas ? Action.CANVAS : Action.TEXT));
        return out;
    }
}
