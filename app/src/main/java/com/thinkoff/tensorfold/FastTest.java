package com.thinkoff.tensorfold;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The Fast Mode test, for phones where Fast Mode writes loops and Exact Mode does not: the same questions with one part of
 * Fast Mode off at a time, so a tester's report names the part that goes wrong. No Android in here, see FastTestTest.
 */
final class FastTest {
    private FastTest() {}

    /** A name, whether Fast Mode is on, and what is changed on top of the app's own switches ("NAME=" unsets one). */
    static final class Row {
        final String name;
        final boolean fast;
        final Map<String, String> changed = new LinkedHashMap<>();

        Row(String name, boolean fast, String switches) {
            this.name = name;
            this.fast = fast;
            for (String one : switches.trim().split("\\s+")) {
                if (one.isEmpty()) continue;
                String[] kv = one.split("=", 2);
                changed.put("TF_VK_" + kv[0], kv[1].isEmpty() ? null : kv[1]);
            }
        }
    }

    private static final String NPU = " HMX_PREFILL=0", GROUPED = " PREFILL_MOE_MB=0", BATCHED = " PREFILL_MB=0",
            NO_BLOCKS = NPU + " PREFILL_CHUNK=0", PACK = " Q2_PACK= Q2_PACK_DIR=", GUESSES = " MTP=0",
            WAITING = " SPIN= HEAD1B=", BANKS = " BG_BANKS=";

    /**
     * The first two rows have the app's own cache: the cache in four parts exists only above 1365 places, which the small
     * cache of the others does not have. Each row's size is its own, which makes the engine load again.
     */
    static final Row[] ROWS = {
            new Row("Fast, as in the app", true, ""),
            new Row("Fast, cache in two parts", true, BANKS),
            new Row("Fast, small cache", true, ""),
            new Row("Fast, NPU off", true, NPU + " PREFILL_CHUNK=256"),
            new Row("Fast, grouped experts off", true, GROUPED),
            new Row("Fast, batched reading off", true, BATCHED),
            new Row("Fast, no blocks and no NPU", true, NO_BLOCKS),
            new Row("Fast, packed file off", true, PACK),
            new Row("Fast, guesses off", true, GUESSES),
            new Row("Fast, short list and waiting off", true, WAITING),
            new Row("Fast, all of these off", true, NO_BLOCKS + GROUPED + BATCHED + PACK + GUESSES + WAITING + BANKS),
            new Row("Exact", false, ""),
    };

    /** Switches a row may set that EngineSetup does not: unset again after each run. */
    static final String[] NOT_THE_APPS = {"TF_VK_MTP"};

    /** The two messages that broke on a REDMAGIC with an Adreno 840 (GitHub issue 3). */
    static final String[] QUESTIONS = {"おはようございます", "このアプリを日本語にできる？"};

    static final int REPLY_TOKENS = 300;

    /** {@code appMb}: what EngineSetup chose, 0 when it left it to the engine (then row 2 leaves it too). */
    static int cacheMb(int row, int appMb) {
        if (row == 0 || row == 1 && appMb == 0) return appMb;
        return row == 1 ? appMb + 16 : 1024 + 16 * row;
    }

    /**
     * {@code looped}: the answer was stopped because it repeated itself. Said by whoever stopped it, because the text
     * without its last line break can be just too short to count as a loop. "ended" says only that: read the answer.
     */
    static String verdict(boolean looped, String answer, int tokens) {
        String said = answer.trim();
        if (said.isEmpty()) return "EMPTY";
        if (looped || BridgesCore.repeatStart(said, tokens >= REPLY_TOKENS) >= 0) return "LOOP";
        return tokens >= REPLY_TOKENS ? "NO END" : "ended";
    }

    static String line(int question, String verdict, int tokens, long seconds, String answer) {
        String said = answer.trim().replaceAll("\\s+", " ");
        int[] cp = said.codePoints().toArray();
        if (cp.length > 130) said = new String(cp, 0, 80) + " \u2026 " + new String(cp, cp.length - 40, 40);
        return "  " + (question + 1) + ": " + verdict + ", " + tokens + " tokens, " + seconds + " s: " + said + "\n";
    }
}
