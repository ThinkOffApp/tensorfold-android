package com.thinkoff.tensorfold;

public final class TextPacerTest {
    static int checks;
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); checks++; }

    public static void main(String[] a) {
        TextPacer p = new TextPacer();
        int last = 0, target = 0, min = 99, max = 0;
        for (int i = 0; i < 150; i++) {   // 12 characters every 100 ms, as a step of the engine brings them
            target = (i / 3 + 1) * 12;
            int n = p.step(target, 1 / 30.0, false);
            if (i == 0) check(n == 1, "the first character at once");
            if (i > 45) { min = Math.min(min, n - last); max = Math.max(max, n - last); check(target - n <= 48, "lag"); }
            check(n >= last && n <= target, "never back, never past the end");
            last = n;
        }
        check(min >= 2 && max <= 6, "even: " + min + " to " + max);
        int steps = 0;
        while (p.step(target, 1 / 30.0, true) < target) steps++;
        check(steps < 8, "the end comes quickly");
        check(p.step(5, 0.05, false) == 5 && p.step(5000, 0.05, false) == 5000 && p.step(0, 0.05, true) == 0, "replaced texts");
        check(TextPacer.cut("a😀b", 2).equals("a😀") && TextPacer.cut("ab", 5).equals("ab"), "emoji");
        System.out.println("TextPacerTest: " + checks + " checks passed");
    }
}
