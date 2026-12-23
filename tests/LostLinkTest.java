package com.thinkoff.tensorfold;

public final class LostLinkTest {
    private static int n;
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); n++; }
    private static byte[] b(String s) { return s.getBytes(java.nio.charset.StandardCharsets.UTF_8); }

    public static void main(String[] a) {
        LostLink l = new LostLink();
        check(!l.again(), "nothing yet");
        check(l.holds(b("HmxGemmFailed")) && l.again() && l.name().equals("HmxGemmFailed"), "lost before any words");
        l = new LostLink();
        check(!l.holds(b("The ")) && !l.holds(b("HmxGemmFailed")) && !l.again(), "lost after words: not again");
        l = new LostLink();
        check(!l.holds(b("ContextFull")) && !l.again(), "another error: shown");
        System.out.println("LostLinkTest: " + n + " checks passed");
    }
}
