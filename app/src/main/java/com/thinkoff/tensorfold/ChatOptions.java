package com.thinkoff.tensorfold;

import android.content.SharedPreferences;

/** Chat and coder limits for the activity, the server and the native session. Zero selects Auto. */
final class ChatOptions {
    static final int K = 1024;
    static final int CHAT_CONTEXT = 4096, CHAT_REPLY = 768, CHAT_PROMPT = 1792, CHAT_MARGIN = 64;
    static final int CODER_CONTEXT = EngineSetup.MAX_CTX, CODER_PROMPT = 49152;
    static final int DEFAULT_CALLS = 12;
    static final int[] CHAT_CONTEXTS = {CHAT_CONTEXT, 8*K, 16*K, 32*K, EngineSetup.MAX_CTX};
    static final int[] CODER_CONTEXTS = {16*K, 32*K, 48*K, EngineSetup.MAX_CTX};
    static final int[] CHAT_INPUTS = {0, CHAT_PROMPT, 4*K, 8*K, 12*K, 16*K, 24*K, 32*K, 40*K, 48*K};
    static final int[] CODER_INPUTS = {0, 8*K, 12*K, 16*K, 24*K, 32*K, 40*K, 48*K, 56*K, 60*K};
    static final int[] CHAT_REPLIES = {0, CHAT_REPLY, 2*K, 4*K, 8*K, 12*K, EngineSetup.MAX_REPLY};
    static final int[] CODER_REPLIES = {0, 2*K, 4*K, 8*K, 12*K, EngineSetup.MAX_REPLY};
    static final int[] THINKING_LIMITS = {2*K, 4*K, 8*K, 16*K};
    static final int[] CALLS = {2, 4, 8, 12, 16};
    static final int[] PATTERNS = {512, 1024, 2048, 4096, 8192};
    private static final int[] CONFIDENCE = {50, 55, 60, 65, 70, 75, 80, 85, 90, 95};
    private static final int[] BUDGETS = {4, 8, 16, 24, 32};
    enum Callo {
        ACCEPT("accept", "Answer confidence", "Minimum confidence to accept a general decision.", 75, CONFIDENCE),
        PATCH("patch_confidence", "Patch confidence", "Minimum confidence to choose a proposed code change.", 65, CONFIDENCE),
        MASS("mass", "Combined probability", "Minimum probability assigned to A, B and C together.", 50, CONFIDENCE),
        RETRY("confidence", "Retry below", "With adaptive reasoning, reconsider uncertain choices once. A rejected choice can also trigger a retry.", 90, CONFIDENCE),
        BUDGET("budget", "Selection retry tokens", "Reasoning budget for a calculation or code patch.", 8, BUDGETS),
        CHOICE("choice_budget", "Choice retry tokens", "Reasoning budget for a multiple-choice or yes/no reply.", 16, BUDGETS),
        LIMIT("retry_limit", "Selection input limit", "Skip the extra calculation or patch pass above this many input tokens.", 224, new int[]{96, 128, 160, 192, 224, 256, 320, 384});

        final String key, title, help;
        final int initial;
        final int[] values;
        Callo(String key, String title, String help, int initial, int[] values) {
            this.key = "callo_" + key;
            this.title = title;
            this.help = help;
            this.initial = initial;
            this.values = values;
        }
        String label(int n) { return n + (values == CONFIDENCE ? "%" : ""); }
    }
    final java.util.EnumMap<Callo, Integer> callo = new java.util.EnumMap<>(Callo.class);
    int get(Callo key) { return callo.getOrDefault(key, key.initial); }
    String calloSummary() {
        return "Answers " + get(Callo.ACCEPT) + "% · patches " + get(Callo.PATCH)
                + "% · mass " + get(Callo.MASS) + "% · retry below " + get(Callo.RETRY)
                + "%\nRetry tokens " + get(Callo.BUDGET) + " selection / " + get(Callo.CHOICE)
                + " choice · input limit " + get(Callo.LIMIT);
    }
    enum Guard { OFF, STANDARD, STRICT }
    enum ThinkingDisplay { HIDDEN, COLLAPSED, EXPANDED }
    Guard guard = Guard.STANDARD;
    int pattern = 4096;
    static final int MARGIN = 256;
    enum Style { LIVE, SMOOTH, PHOSPHOR }

    boolean coder;
    int context = CHAT_CONTEXT, input, reply, calls = DEFAULT_CALLS;
    boolean rawTools, expandTools, continueAfterLoop = true;
    boolean qwenThinkNewline;
    ThinkingDisplay thinkingDisplay = ThinkingDisplay.COLLAPSED;
    int thinkingLimit = 8*K;
    Style style = Style.PHOSPHOR;

    static ChatOptions read(SharedPreferences p) {
        return read(p, p.getBoolean("coder_mode", false));
    }

    static ChatOptions read(SharedPreferences p, boolean coder) {
        ChatOptions o = new ChatOptions();
        o.coder = coder;
        o.context = valid(contexts(coder), p.getInt(coder ? "coder_context" : "chat_context", defaultContext(coder)),
                defaultContext(coder));
        o.input = valid(inputs(coder), p.getInt(coder ? "coder_input" : "chat_input", 0), 0);
        o.reply = valid(replies(coder), p.getInt(coder ? "coder_reply" : "chat_reply", 0), 0);
        o.calls = valid(CALLS, p.getInt("coder_calls", DEFAULT_CALLS), DEFAULT_CALLS);
        o.rawTools = p.getBoolean("raw_tools", false);
        o.expandTools = p.getBoolean("expand_tool_calls", false);
        String thinking = p.getString("thinking_display", "");
        if (!thinking.isEmpty()) {
            for (ThinkingDisplay d : ThinkingDisplay.values()) if (d.name().equals(thinking)) o.thinkingDisplay = d;
        } else if (!p.getBoolean("keep_thinking", true)) {
            o.thinkingDisplay = ThinkingDisplay.HIDDEN;
        }
        o.thinkingLimit = valid(THINKING_LIMITS, p.getInt("thinking_limit", o.thinkingLimit), o.thinkingLimit);
        o.continueAfterLoop = p.getBoolean("continue_after_thought_loop", true);
        o.qwenThinkNewline = p.getBoolean((coder ? "coder" : "chat") + "_qwen4_think_newline", false);
        String name = p.getString("stream_style", "");
        for (Style s : Style.values()) if (s.name().equals(name)) o.style = s;
        o.pattern = valid(PATTERNS, p.getInt("repeat_pattern", o.pattern), o.pattern);
        for (Callo setting : Callo.values()) {
            o.callo.put(setting, valid(setting.values, p.getInt(setting.key, setting.initial), setting.initial));
        }
        for (Guard g : Guard.values()) if (g.name().equals(p.getString("repeat_guard", ""))) o.guard = g;
        return o;
    }

    SharedPreferences.Editor save(SharedPreferences.Editor e) {
        for (Callo setting : Callo.values()) e.putInt(setting.key, get(setting));
        String prefix = coder ? "coder_" : "chat_";
        return e.putInt(prefix + "context", context).putInt(prefix + "input", input)
                .putInt("repeat_pattern", pattern).putString("repeat_guard", guard.name())
                .putInt(prefix + "reply", reply).putInt("coder_calls", calls)
                .putBoolean("raw_tools", rawTools).putBoolean("expand_tool_calls", expandTools).putString("thinking_display", thinkingDisplay.name())
                .putInt("thinking_limit", thinkingLimit).remove("keep_thinking")
                .putBoolean("continue_after_thought_loop", continueAfterLoop)
                .putBoolean(prefix + "qwen4_think_newline", qwenThinkNewline)
                .putString("stream_style", style.name());
    }

    static int[] contexts(boolean coder) { return coder ? CODER_CONTEXTS : CHAT_CONTEXTS; }
    static int[] inputs(boolean coder) { return coder ? CODER_INPUTS : CHAT_INPUTS; }
    static int[] replies(boolean coder) { return coder ? CODER_REPLIES : CHAT_REPLIES; }
    static int defaultContext(boolean coder) { return coder ? CODER_CONTEXT : CHAT_CONTEXT; }

    static String tokenLabel(int n) {
        if (n == 0) return "Auto";
        return n % K == 0 ? n / K + "K" : Integer.toString(n);
    }

    private static int valid(int[] choices, int saved, int fallback) {
        for (int value : choices) if (value == saved) return value;
        return fallback;
    }

    void applyServerWindow(int requested, int[] allowed) {
        if (coder || requested == 0 || valid(allowed, requested, 0) == 0) return;
        context = requested;
        if (input == 0 && context > CHAT_CONTEXT) input = context;
    }

    void swapLimits(ChatOptions other) {
        boolean mode = coder;
        int window = context, cap = input, output = reply;
        boolean newline = qwenThinkNewline;
        coder = other.coder;
        context = other.context;
        input = other.input;
        reply = other.reply;
        qwenThinkNewline = other.qwenThinkNewline;
        other.coder = mode;
        other.context = window;
        other.input = cap;
        other.reply = output;
        other.qwenThinkNewline = newline;
    }

    int replyLimit() {
        if (!coder) {
            int desired = reply == 0 ? CHAT_REPLY : reply;
            return Math.max(1, Math.min(desired, Math.min(EngineSetup.MAX_REPLY, Math.max(1, context - CHAT_MARGIN))));
        }
        int desired = reply == 0 ? context / 4 : reply;
        int inputRoom = Math.min(CODER_INPUTS[1], Math.max(CHAT_MARGIN, context / 2));
        return Math.max(1, Math.min(context - inputRoom, Math.min(desired, EngineSetup.MAX_REPLY)));
    }

    int promptBudget(int requested) {
        int replyTokens = Math.max(1, Math.min(requested, replyLimit()));
        if (!coder) {
            int cap = input == 0 ? CHAT_PROMPT : input;
            return Math.max(0, Math.min(cap, context - replyTokens) - CHAT_MARGIN);
        }
        int room = context - replyTokens;
        return Math.min(input == 0 ? context : input, room) - MARGIN;
    }

    int promptCap() {
        return coder ? (input == 0 ? CODER_PROMPT : input) : (input == 0 ? CHAT_PROMPT : input);
    }

    int repeatedSuffix(String text) { return repeatedSuffix(text, null); }

    int repeatedSuffix(String text, java.util.List<String> asked) {
        if (guard == Guard.OFF) return -1;
        int shortRepeat = BridgesCore.repeatStart(text, asked);
        if (shortRepeat >= 0) return text.offsetByCodePoints(0, shortRepeat);
        // Only extend the detection window inside a still-open thought. Long repeated code can be intentional.
        if (!text.startsWith("<think>") || text.contains("</think>")) return -1;
        return Thoughts.repeatedBlock(text, pattern, guard == Guard.STRICT ? 2 : 3);
    }
}
