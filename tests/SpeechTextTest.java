package com.thinkoff.tensorfold;

import java.util.List;

public final class SpeechTextTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
    public static void main(String[] args) {
        check(SpeechText.chunks("  ", 8).isEmpty());
        check(SpeechText.chunks(" hello ", 8).equals(List.of("hello")));
        check(SpeechText.chunks("12345678", 8).equals(List.of("12345678")));
        check(SpeechText.chunks("123456789", 8).equals(List.of("12345678", "9")));
        check(SpeechText.chunks("hello world again", 12).equals(List.of("hello world", "again")));
        String emoji = "a😀😀😀b";
        List<String> parts = SpeechText.chunks(emoji, 2);
        check(String.join("", parts).equals(emoji));
        for (String part : parts) {
            check(part.length() <= 2);
            check(!Character.isHighSurrogate(part.charAt(part.length() - 1)));
            check(!Character.isLowSurrogate(part.charAt(0)));
        }
        String longText = "word ".repeat(3000);
        List<String> longParts = SpeechText.chunks(longText, 3999);
        check(String.join(" ", longParts).equals(longText.trim()));
        check(longParts.stream().allMatch(s -> s.length() <= 3999));
        boolean rejected = false;
        try { SpeechText.chunks("test", 1); } catch (IllegalArgumentException e) { rejected = true; }
        check(rejected);
        SpeechText.Stream stream = new SpeechText.Stream();
        check(stream.update("One two three four five six", false).isEmpty());
        check(stream.update("One two three four five six seven", false).equals(List.of("One two three four five six")));
        check(stream.update("One two three four five six seven.", false).equals(List.of("seven.")));
        check(stream.update("One two three four five six seven.", true).isEmpty());
        stream = new SpeechText.Stream();
        check(stream.update("Hello, next", false).equals(List.of("Hello,")));
        check(stream.update("Hello, next words", true).equals(List.of("next words")));
        stream = new SpeechText.Stream();
        check(stream.update("first incomplete", false).isEmpty());
        check(stream.update("first incomplete", true).equals(List.of("first incomplete")));
        rejected = false;
        try { stream.update("revised", true); } catch (IllegalArgumentException e) { rejected = true; }
        check(rejected);
        // Code is not read out (MiniCPM's HTML page, 19 Dec 2026).
        String page = "```html\n<canvas id=\"c\"></canvas>\n<script>ctx.lineTo(20,10);</script>\n```";
        check(SpeechText.withoutCode(page).isEmpty());
        check(SpeechText.spokenAnswer(page).equals(SpeechText.CODE_NOTE));
        check(SpeechText.withoutCode("Here it is:\n```html\n<canvas").equals("Here it is:\n"));
        check(SpeechText.withoutCode("Here it is:\n``").equals("Here it is:\n"));
        check(SpeechText.withoutCode("Before. ```x=1``` After.").equals("Before.  After."));
        check(SpeechText.spokenAnswer("No code here.").equals("No code here."));
        check(SpeechText.spokenAnswer("Look:\n```js\nx()\n```").equals("Look:\n" + SpeechText.CODE_NOTE));
        // Grows only: every streamed prefix of the answer gives a prefix of the whole answer's spoken text.
        String full = "Sure, here is a page. ```html\n<b>x</b>\n``` That draws a square.";
        String whole = SpeechText.withoutCode(full);
        boolean grows = true;
        for (int k = 0; k <= full.length(); k++) grows &= whole.startsWith(SpeechText.withoutCode(full.substring(0, k)));
        check(grows);
        // A page written without a code block is not read out either (Fold8, 21 Dec 2026).
        String raw = "Your flight is added.\n<!DOCTYPE html><html><head><style>body{color:red}</style></head>"
                + "<body><div class=\"x\">Flight LF718</div></body></html>\nSave it there.";
        check(SpeechText.withoutCode(raw).equals("Your flight is added.\n\nSave it there."));
        check(SpeechText.spokenAnswer(raw).endsWith(SpeechText.CODE_NOTE));
        check(SpeechText.withoutCode("Hi <b>there</b>, <br>you.").equals("Hi there,  you."));
        check(SpeechText.withoutCode("<style>p{x:1}</style>Done.").equals("Done."));
        check(SpeechText.withoutCode("<script>alert(1)</script>Ok").equals("Ok"));
        // Ordinary words with "<" stay words.
        check(SpeechText.withoutCode("3 < 5 and x<y <3 <dog>").equals("3 < 5 and x<y <3 <dog>"));
        check(SpeechText.spokenAnswer("3 < 5 and x<y").equals("3 < 5 and x<y"));
        boolean growsRaw = true;
        String wholeRaw = SpeechText.withoutCode(raw);
        for (int k = 0; k <= raw.length(); k++) growsRaw &= wholeRaw.startsWith(SpeechText.withoutCode(raw.substring(0, k)));
        check(growsRaw);
        String mixed = "A <b>bold</b> word, x<y, <3 and <di";
        boolean growsMixed = true;
        String wholeMixed = SpeechText.withoutCode(mixed + "v>end</div>");
        for (int k = 0; k <= mixed.length() + 11; k++)
            growsMixed &= wholeMixed.startsWith(SpeechText.withoutCode((mixed + "v>end</div>").substring(0, k)));
        check(growsMixed);
        System.out.println("SpeechText: 34 checks passed (stream boundaries, no repeat, final flush, revision, Unicode, long TTS input, code and pages left out)");
    }
}
