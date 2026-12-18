package com.thinkoff.tensorfold;

import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.TimeZone;

/** The "Today" starter: the same all day, the next one the next day, round the 30 prompts (as the iPhone's tests). */
public final class StartersTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }

    private static Calendar day(int y, int m, int d, int hour) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.clear();
        c.set(y, m - 1, d, hour, 0);
        return c;
    }

    public static void main(String[] args) {
        check(Starters.pick(day(2026, 12, 14, 0)) == Starters.pick(day(2026, 12, 14, 23)), "same all day");
        check(Starters.pick(day(2026, 1, 1, 12)) == Starters.ALL.get(0), "1 Jan is the first");
        check(Starters.pick(day(2026, 1, 2, 12)) == Starters.ALL.get(1), "2 Jan is the second");
        int n = Starters.ALL.size();
        Calendar wrapped = day(2026, 1, 1, 12);
        wrapped.add(Calendar.DAY_OF_YEAR, n);
        check(Starters.pick(wrapped) == Starters.ALL.get(0), "wraps round the list");
        check(Starters.pick(day(2028, 12, 31, 12)) == Starters.ALL.get((366 - 1) % n), "day 366 of a leap year");

        List<Starters.Daily> two = List.of(new Starters.Daily("a", true), new Starters.Daily("b", false));
        check(Starters.pick(day(2026, 1, 3, 12), two).prompt.equals("a"), "short list wraps (a)");
        check(Starters.pick(day(2026, 1, 4, 12), two).prompt.equals("b"), "short list wraps (b)");

        check(n == 30, "30 prompts");
        int canvas = 0;
        HashSet<String> seen = new HashSet<>();
        for (Starters.Daily d : Starters.ALL) {
            if (d.canvas) canvas++;
            seen.add(d.prompt);
            check(d.prompt.length() <= 90, "short: " + d.prompt);
        }
        check(canvas == 15, "half are Canvas toys");
        check(seen.size() == 30, "no repeats");
        // The iPhone's list, spot-checked at both ends and in the middle.
        check(Starters.ALL.get(0).prompt.equals("A double pendulum that shows chaos, with a fading trail."), "first prompt");
        check(Starters.ALL.get(14).prompt.equals("The solar system with true orbital periods and a speed slider."), "15th prompt");
        check(Starters.ALL.get(29).prompt.equals("Write a bash one-liner for the 10 largest files in a folder, then explain it."), "last prompt");

        List<Starters.Starter> today = Starters.forDay(day(2026, 12, 14, 12));
        check(today.size() == 4, "four starters");
        check(today.get(0).label.equals("Build") && today.get(0).action == Starters.Action.CANVAS, "Build");
        check(today.get(1).label.equals("Simulate") && today.get(1).action == Starters.Action.CANVAS, "Simulate");
        check(today.get(2).label.equals("Ask privately") && today.get(2).action == Starters.Action.TEXT, "Ask privately");
        Starters.Daily d348 = Starters.ALL.get((348 - 1) % 30);   // 14 Dec 2026 is day 348
        check(today.get(3).label.equals("Today") && today.get(3).prompt.equals(d348.prompt), "Today");
        check(today.get(3).action == (d348.canvas ? Starters.Action.CANVAS : Starters.Action.TEXT), "Today's mode");
        System.out.println("StartersTest ok");
    }
}
