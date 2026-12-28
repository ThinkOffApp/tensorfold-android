package com.thinkoff.tensorfold;

public final class VoiceResumeTest {
    static int bad;
    static void is(boolean want, boolean got, String what) { System.out.println((want == got ? "ok   " : "FAIL ") + what); if (want != got) bad++; }

    public static void main(String[] a) {
        long now = 1_798_400_000_000L, end = now + 300_000;
        for (int r : new int[] {2, 3, 9, 13}) is(true, VoiceResume.wanted(end, now, r, now - 2_000, 0), "the system ended it, reason " + r);
        for (int r : new int[] {-1, 0, 1, 4, 5, 6, 8, 10, 11, 12, 16}) is(false, VoiceResume.wanted(end, now, r, now - 2_000, 0), "stays off, reason " + r);
        is(false, VoiceResume.wanted(now - 1, now, 13, now - 2_000, 0), "the listening time was over");
        is(false, VoiceResume.wanted(0, now, 13, now - 2_000, 0), "it was not listening");
        is(false, VoiceResume.wanted(end, now, 13, now - 61_000, 0), "more than a minute ago");
        is(false, VoiceResume.wanted(end, now, 13, now + 5_000, 0), "the clock was changed");
        is(false, VoiceResume.wanted(end, now, 13, 0, 0), "no time known");
        is(true, VoiceResume.wanted(end, now, 13, now - 2_000, 2), "a third time");
        is(false, VoiceResume.wanted(end, now, 13, now - 2_000, 3), "not a fourth without a command between");
        System.out.println(bad == 0 ? "PASS" : "FAILED " + bad);
        System.exit(bad == 0 ? 0 : 1);
    }
}
