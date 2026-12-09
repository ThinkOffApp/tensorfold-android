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
        System.out.println("SpeechText: 8 cases passed (including Unicode and long TTS input)");
    }
}
