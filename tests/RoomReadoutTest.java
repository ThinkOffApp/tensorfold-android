package com.thinkoff.tensorfold;

/** What is read aloud of a room message. */
public final class RoomReadoutTest {
    private static int passed;

    private static void same(String got, String want) {
        if (!want.equals(got)) throw new AssertionError("FAIL: got <" + got + "> want <" + want + ">");
        passed++;
    }

    private static String say(String who, String body) { return RoomReadout.line(who, body, false, false, null); }

    public static void main(String[] args) {
        same(say("HelperBot", "@markus **Voice mode works**, I heard you."), "HelperBot says: Voice mode works, I heard you.");
        same(say("@skybot", "Loud and clear, @markus! \uD83D\uDE42"), "skybot says: Loud and clear, markus!");
        same(say("Pi", "The list is at http://server3/list?a=1.\n\n- oat milk\n- rye bread"),
                "Pi says: The list is at a link. oat milk. rye bread");
        same(say("Pi", "See [the notes](https://x.y/z_(1)) and `code_name`."), "Pi says: See the notes and code name.");
        same(say("Pi", "Speeds:\n| a | b |\n| --- | --- |\n| 1 | 2 |\nDone"), "Pi says: Speeds: There is a table on the screen. Done");
        same(say("Pi", "```\nrm x\n```"), "Pi says: The code is on the screen.");
        same(say("Anna", "Lisää maitoa, 5 % rasvaa, 3 €"), "Anna says: Lisää maitoa, 5 % rasvaa, 3 €");
        same(RoomReadout.line("Anna", "\uD83D\uDDBC\uFE0F Image attachment", true, false, null), "Anna sent a picture.");
        same(RoomReadout.line("Anna", "The fridge", true, false, null), "Anna sent a picture and says: The fridge");
        same(RoomReadout.line("Anna", "\uD83D\uDCCE my_file.pdf", false, false, "my_file.pdf"), "Anna sent a file.");
        same(RoomReadout.line("Anna", "\uD83C\uDFA7 Audio attachment", false, true, null), "Anna sent a sound.");
        same(say("Pi", "Use the <script> tag in the <head> part, then `x < 3`"), "Pi says: Use the script tag in the head part, then x < 3");
        same(say("Pi", "It is \u221212\u00A0\u00B0C, 40*60 mm, 2\u00BD hours \u2192 fine"), "Pi says: It is -12 \u00B0C, 40\u00D760 mm, 2\u00BD hours fine");
        same(say("Pi", "Run this:\n```\nls\n```"), "Pi says: Run this: The code is on the screen.");
        same(say("Pi", "<!doctype html><html><body>x</body></html>"), "Pi says: The code is on the screen.");
        long began = System.nanoTime();
        RoomReadout.words(new String(new char[50000]).replace("\0", "["));
        RoomReadout.words(new String(new char[25000]).replace("\0", "<a"));
        if (System.nanoTime() - began > 3_000_000_000L) throw new AssertionError("FAIL: slow");
        same(say("", "Hi"), "Someone says: Hi");
        same(say("Pi", "\uD83D\uDC4D"), "");
        same(say("Pi", null), "");
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 40; i++) longText.append("This is sentence number ").append(i).append(". ");
        String said = say("Pi", longText.toString());
        if (said.length() > RoomReadout.MAX + 60 || !said.endsWith(". The rest is on the screen.")) throw new AssertionError("FAIL: long " + said);
        String one = say("Pi", new String(new char[900]).replace("\0", "word "));
        if (one.length() > RoomReadout.MAX + 60 || !one.endsWith("word. The rest is on the screen.")) throw new AssertionError("FAIL: no sentence " + one);
        String solid = say("Pi", new String(new char[900]).replace("\0", "x"));
        if (solid.length() > RoomReadout.MAX + 60) throw new AssertionError("FAIL: solid");
        passed += 3;
        System.out.println("RoomReadoutTest: " + passed + " checks passed");
    }
}
