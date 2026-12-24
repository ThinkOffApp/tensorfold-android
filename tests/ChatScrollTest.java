package com.thinkoff.tensorfold;

/** Which lines scroll the chat, and where to. */
public final class ChatScrollTest {
    private static int checks;

    private static void is(String line, ChatScroll want) {
        checks++;
        if (ChatScroll.command(line) != want) throw new AssertionError("\"" + line + "\": " + ChatScroll.command(line) + ", not " + want);
    }

    private static void to(ChatScroll way, int now, int screen, int end, int want) {
        checks++;
        int got = way.target(now, screen, end);
        if (got != want) throw new AssertionError(way + " from " + now + ": " + got + ", not " + want);
    }

    public static void main(String[] a) {
        for (String s : new String[]{"scroll up", "Scroll up.", "please scroll up", "Can you scroll up a bit?", "scroll up more", "scroll up again"}) is(s, ChatScroll.UP);
        is("Scroll down", ChatScroll.DOWN);
        is("scroll", ChatScroll.DOWN);
        is("scroll to the top", ChatScroll.TOP);
        is("scroll to the bottom, please", ChatScroll.BOTTOM);
        for (String s : new String[]{null, "", "up", "scroll up does not scroll up", "how do I scroll up in Chrome", "scroll left", "swipe up",
                "write a page that scrolls up", "what is a scroll"}) is(s, null);
        to(ChatScroll.UP, 2000, 500, 2000, 1600);
        to(ChatScroll.UP, 100, 500, 2000, 0);
        to(ChatScroll.DOWN, 1900, 500, 2000, 2000);
        to(ChatScroll.TOP, 900, 500, 2000, 0);
        to(ChatScroll.BOTTOM, 0, 500, 2000, 2000);
        to(ChatScroll.UP, 0, 500, -300, 0);
        System.out.println("ChatScrollTest: " + checks + " checks passed");
    }
}
