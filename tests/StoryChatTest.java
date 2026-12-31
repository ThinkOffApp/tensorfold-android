package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;

/** The story's run on the engine, with the app's own queue: the chat screen's Stop, engine errors and our Stop. */
public final class StoryChatTest {
    private static int n;

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        n++;
    }

    /** Writes three words. In the middle of the first {@code cuts} runs the chat screen's Stop is tapped. */
    private static final class Engine implements EngineRuns.Native {
        EngineRuns runs;
        int cuts, errors, times;
        Runnable half = () -> { };
        private boolean stop;

        @Override public void generate(String model, byte[] messages, EngineBridge.Stream stream) {
            times++;
            stop = false;
            StringBuilder text = new StringBuilder();
            for (String word : new String[]{"once", " upon", " a time"}) {
                if (stop) return;
                text.append(word);
                stream.token(text.toString().getBytes(StandardCharsets.UTF_8));
                if (word.equals(" upon")) half.run();
                if (word.equals(" upon") && errors > 0) {
                    errors--;
                    throw new IllegalStateException("engine");
                }
                if (word.equals(" upon") && cuts > 0) {
                    cuts--;
                    runs.stop();
                }
            }
        }

        @Override public void stop() { stop = true; }
    }

    private static Engine engine(int cuts, int errors) {
        Engine e = new Engine();
        e.runs = new EngineRuns(e);
        e.cuts = cuts;
        e.errors = errors;
        return e;
    }

    private static String write(Engine e, EngineRuns.Exclusive turn, boolean[] stopped) {
        return StoryChat.write(turn, "model", new byte[0], () -> { }, () -> stopped[0]);
    }

    public static void main(String[] args) {
        for (int cuts : new int[]{0, 1, 2, 5}) {
            Engine e = engine(cuts, 0);
            try (EngineRuns.Exclusive turn = e.runs.tryExclusive()) {
                check("once upon a time".equals(write(e, turn, new boolean[1])) && e.times == cuts + 1, "whole after " + cuts + " taps on the chat's Stop");
            }
        }
        Engine e = engine(1, 1);
        try (EngineRuns.Exclusive turn = e.runs.tryExclusive()) {
            check("once upon a time".equals(write(e, turn, new boolean[1])) && e.times == 3, "an error and a tap");
        }
        e = engine(0, 9);
        try (EngineRuns.Exclusive turn = e.runs.tryExclusive()) {
            check(write(e, turn, new boolean[1]) == null && e.times == 2, "two errors are enough");
        }
        e = engine(1000, 0);
        try (EngineRuns.Exclusive turn = e.runs.tryExclusive()) {
            check(write(e, turn, new boolean[1]) == null && e.times < 50, "it ends in any case");
        }
        Engine own = engine(0, 0);
        boolean[] stopped = {false};
        try (EngineRuns.Exclusive turn = own.runs.tryExclusive()) {
            own.half = () -> {
                stopped[0] = true;
                turn.abort();
            };
            check(write(own, turn, stopped) == null && own.times == 1, "our own Stop is the end");
            check(write(own, turn, stopped) == null && own.times == 1, "and nothing starts after it");
        }
        check(!own.runs.busy(), "the engine is given back");
        System.out.println("StoryChatTest: " + n + " checks passed");
    }
}
