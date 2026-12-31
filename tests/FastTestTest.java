package com.thinkoff.tensorfold;

import java.util.HashSet;
import java.util.Set;

/** What the Fast Mode test switches, and how it judges an answer. */
public final class FastTestTest {
    private static int checks;

    private static void is(Object want, Object got) {
        checks++;
        if (want == null ? got != null : !want.equals(got)) throw new AssertionError(got + ", expected " + want);
    }

    public static void main(String[] args) {
        is(12, FastTest.ROWS.length);
        is(0, FastTest.ROWS[0].changed.size());
        is(3000, FastTest.cacheMb(0, 3000));
        is(3016, FastTest.cacheMb(1, 3000));
        is(0, FastTest.cacheMb(1, 0));
        Set<Integer> sizes = new HashSet<>();
        for (int i = 0; i < FastTest.ROWS.length; i++) is(true, sizes.add(FastTest.cacheMb(i, 3000)));
        FastTest.Row pack = FastTest.ROWS[7], all = FastTest.ROWS[10], exact = FastTest.ROWS[11];
        is("{TF_VK_HMX_PREFILL=0, TF_VK_PREFILL_CHUNK=256}", FastTest.ROWS[3].changed.toString());
        is(true, pack.changed.containsKey("TF_VK_Q2_PACK"));
        is(null, pack.changed.get("TF_VK_Q2_PACK"));
        // No two rows are the same test, and "all" is every single part and nothing else.
        Set<String> parts = new HashSet<>(), seen = new HashSet<>();
        for (int i = 0; i < 11; i++) {
            is(true, FastTest.ROWS[i].fast);
            is(true, seen.add(FastTest.ROWS[i].changed + (FastTest.cacheMb(i, 3000) < 1366 ? " small" : "")));
            if (i < 10) parts.addAll(FastTest.ROWS[i].changed.keySet());
        }
        is(parts, all.changed.keySet());
        is(false, exact.fast);
        is(0, exact.changed.size());

        is("ended", FastTest.verdict(false, "おはようございます！今日も良い一日を。", 11));
        // Stopped at a line break: the text without it is too short to be found a second time.
        String loop = "おはようございます！\n".repeat(8);
        is(true, BridgesCore.repeatStart(loop.trim()) < 0);
        is("LOOP", FastTest.verdict(true, loop, 96));
        is("LOOP", FastTest.verdict(false, "heya " + "hei ".repeat(40), 80));
        is("LOOP", FastTest.verdict(false, "おはようございます！今日も一日".repeat(3), FastTest.REPLY_TOKENS));
        is("EMPTY", FastTest.verdict(false, " \n", 1));
        StringBuilder on = new StringBuilder();
        for (int i = 0; i < 300; i++) on.append(i * 7919 % 1000).append(' ');
        is("NO END", FastTest.verdict(false, on.toString(), FastTest.REPLY_TOKENS));
        String line = FastTest.line(1, "LOOP", 80, 4, "hei\nhei " + "日".repeat(150) + "おわり");
        is(true, line.startsWith("  2: LOOP, 80 tokens, 4 s: hei hei 日"));
        is(true, line.endsWith("日おわり\n"));
        System.out.println("FastTestTest: " + checks + " checks passed");
    }
}
