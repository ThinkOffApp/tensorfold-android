package com.thinkoff.tensorfold;

import java.util.List;

public final class SpeechTextTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
    /** The pieces of a text that comes in one character at a time. */
    private static void spoken(String text, String... pieces) {
        SpeechText.Stream s = new SpeechText.Stream();
        List<String> got = new java.util.ArrayList<>();
        for (int k = 1; k <= text.length(); k++) got.addAll(s.update(text.substring(0, k), false));
        got.addAll(s.finish(text));
        if (!got.equals(List.of(pieces))) throw new AssertionError(got.toString());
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
        check(stream.update("One two three four five six seven.", false).isEmpty());   // "seven.5" may still come
        check(stream.update("One two three four five six seven. Eight", false).equals(List.of("seven.")));
        check(stream.update("One two three four five six seven. Eight", true).equals(List.of("Eight")));
        check(stream.update("One two three four five six seven. Eight", true).isEmpty());
        stream = new SpeechText.Stream();
        check(stream.update("Hello, next", false).equals(List.of("Hello,")));
        check(stream.update("Hello, next words", true).equals(List.of("next words")));
        stream = new SpeechText.Stream();
        check(stream.update("first incomplete", false).isEmpty());
        check(stream.update("first incomplete", true).equals(List.of("first incomplete")));
        rejected = false;
        try { stream.update("revised", true); } catch (IllegalArgumentException e) { rejected = true; }
        check(rejected);
        // Signs that join the letter before them are read too, however the text comes in (Hindi, Thai, a skin tone).
        for (String signs : new String[] {"नमस्ते दुनिया, आप कैसे हैं?", "น้ำดื่มอยู่ที่นี่ ครับ", "Great job 👍🏽 and thanks 👩‍💻!"}) {
            int[] all = signs.codePoints().toArray();
            for (int step : new int[] {1, 2, 3, 7}) {
                SpeechText.Stream s = new SpeechText.Stream();
                List<String> said = new java.util.ArrayList<>();
                for (int k = step; k < all.length; k += step) said.addAll(s.update(new String(all, 0, k), false));
                said.addAll(s.finish(signs));
                if (!String.join("", said).replace(" ", "").equals(signs.replace(" ", ""))) throw new AssertionError(said.toString());
            }
        }
        // Prices, times, decimals and dates are read in one go, one character at a time as the model writes them.
        spoken("The price is $1,234.50 today. Bye.", "The price is $1,234.50 today.", "Bye.");
        spoken("Pi is 3.14159.", "Pi is 3.14159.");
        spoken("The 14:35 train, please", "The 14:35 train,", "please");
        spoken("Juna lähtee kello 18.30 ja maksaa 1.250,50 euroa.", "Juna lähtee kello 18.30 ja maksaa", "1.250,50 euroa.");
        spoken("Am 24. Dezember um 14:35 Uhr. Gut.", "Am 24. Dezember um 14:35 Uhr.", "Gut.");
        spoken("Well... See www.example.com now! \"Hi.\" (Yes?!) **Note:** end", "Well...", "See www.example.com now!",
                "\"Hi.\"", "(Yes?!)", "**Note:**", "end");
        spoken("1. Milk\n2. Bread\n", "1. Milk", "2. Bread");
        // Chinese and Japanese put no space after a stop, and an emoji begins the next piece.
        spoken("你好!我是Qwen,很高兴认识你!有什么可以帮你的?", "你好!", "我是Qwen,", "很高兴认识你!", "有什么可以帮你的?");
        spoken("价格是3.50元,时间14:35.好", "价格是3.50元,", "时间14:35.", "好");
        spoken("Hello!👋 How are you today?", "Hello!", "👋 How are you today?");
        // The last sentence before a tool call is read when the call starts, and only once.
        stream = new SpeechText.Stream();
        check(stream.update("Sure!", false).isEmpty());
        check(stream.update("Sure!", true).equals(List.of("Sure!")));
        check(stream.update("Sure!", true).isEmpty());
        check(stream.finish("Sure! Timer set.").equals(List.of("Timer set.")));
        // An emoji of two or three tokens arrives half written, and must not look like another text.
        byte[] wave = "Hello! 👋 How can I help?".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String last = "";
        for (int k = 0; k <= wave.length; k++) {
            String now = SpeechText.streamed(java.util.Arrays.copyOf(wave, k));
            check(now.startsWith(last) && now.indexOf('\uFFFD') < 0);
            last = now;
        }
        check(last.equals("Hello! 👋 How can I help?"));
        // The finished answer is another one than was streamed.
        stream = new SpeechText.Stream();
        check(stream.update("One. Two. One. Two. On", false).equals(List.of("One.", "Two.", "One.", "Two.")));
        check(stream.finish("One. Two.").isEmpty());                                      // the repeats were cut
        stream = new SpeechText.Stream();
        check(stream.update("I will send it. No", false).equals(List.of("I will send it.")));
        check(!stream.grows(""));
        check(stream.finish("The message is on a card. Say send, or tap Send.")           // the app's own sentence
                .equals(List.of("The message is on a card.", "Say send,", "or tap Send.")));
        stream = new SpeechText.Stream();
        check(stream.update("All good. And mo", false).equals(List.of("All good.")));
        check(stream.finish("All good. And then.").equals(List.of("And then.")));          // only what was not said yet
        // Code is not read out (MiniCPM's HTML page, 19 Dec 2026).
        String page = "```html\n<canvas id=\"c\"></canvas>\n<script>ctx.lineTo(20,10);</script>\n```";
        check(SpeechText.withoutCode(page).isEmpty());
        check(SpeechText.spokenAnswer(page).equals(SpeechText.CODE_NOTE));
        check(SpeechText.withoutCode("Here it is:\n```html\n<canvas").equals("Here it is:\n"));
        check(SpeechText.withoutCode("Here it is:\n``").equals("Here it is:\n"));
        check(SpeechText.withoutCode("Before. ```x=1``` After.").equals("Before.  After."));
        check(SpeechText.spokenAnswer("No code here.").equals("No code here."));
        String about = "The `<script>` tag runs JavaScript in a web page. Put it at the end of the body.";
        check(SpeechText.spokenAnswer(about).equals("The script tag runs JavaScript in a web page. Put it at the end of the body."));
        check(!SpeechText.hasCode(about) && !SpeechText.hasCode("The <head> tag holds the title."));
        check(SpeechText.spokenAnswer("Page:\n<style>\nbody { color: red }").endsWith(SpeechText.CODE_NOTE) && !SpeechText.spokenAnswer("Page:\n<style>\nbody { color: red }").contains("color"));
        for (String whole : new String[] {about, "Use `<b>` and <i> tags. Then `</p>` closes it.", "Use <b>bold</b> words. Then:\n```js\nx()\n``` Done."}) {
            String before = "";
            for (int n = 0; n <= whole.length(); n++) {
                String now = SpeechText.withoutCode(whole.substring(0, n));
                check(now.startsWith(before)); before = now;
            }
        }
        check(SpeechText.spokenAnswer("Look:\n```js\nx()\n```").equals("Look:\n" + SpeechText.CODE_NOTE));
        // Grows only: every streamed prefix of the answer gives a prefix of the whole answer's spoken text.
        String full = "Sure, here is a page. ```html\n<b>x</b>\n``` That draws a square.";
        String whole = SpeechText.withoutCode(full);
        boolean grows = true;
        for (int k = 0; k <= full.length(); k++) grows &= whole.startsWith(SpeechText.withoutCode(full.substring(0, k)));
        check(grows);
        // A page written without a code block is not read out either (a tester, Fold8, 21 Dec 2026).
        String raw = "Your flight is added.\n<!DOCTYPE html><html><head><style>body{color:red}</style></head>"
                + "<body><div class=\"x\">Flight LF718</div></body></html>\nSave it there.";
        check(SpeechText.withoutCode(raw).equals("Your flight is added.\n\nSave it there."));
        check(SpeechText.spokenAnswer(raw).endsWith(SpeechText.CODE_NOTE));
        check(SpeechText.withoutCode("Hi <b>there</b>, <br>you.").equals("Hi there,  you."));
        check(SpeechText.withoutCode("<style>p{x:1}</style>Done.").equals("Done."));
        check(SpeechText.withoutCode("<script>alert(1)</script>Ok").equals("Ok"));
        check(SpeechText.withoutCode("İİİİ <b>x</b> <script>a</script>").equals("İİİİ x "));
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
        System.out.println("SpeechText: checks passed (stream boundaries, numbers, no repeat, final flush, revision, Unicode, long TTS input, code and pages left out)");
    }
}
