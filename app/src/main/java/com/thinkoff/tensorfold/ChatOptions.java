package com.thinkoff.tensorfold;

import android.content.SharedPreferences;

/** One set of Qwen4 coding limits for the activity, the server and the native session. Zero selects Auto. */
final class ChatOptions {
    static final int K = 1024;
    static final int[] CONTEXTS = {16*K, 32*K, 48*K, EngineSetup.MAX_CTX};
    static final int[] INPUTS = {0, 8*K, 12*K, 16*K, 24*K, 32*K, 40*K, 48*K, 56*K, 60*K};
    static final int[] REPLIES = {0, 2*K, 4*K, 8*K, 12*K, EngineSetup.MAX_REPLY};
    static final int[] THINKING_LIMITS = {2*K, 4*K, 8*K, 16*K};
    static final int[] CALLS = {2, 4, 8, 12, 16};
    static final int[] PATTERNS = {512, 1024, 2048, 4096, 8192};
    enum Guard { OFF, STANDARD, STRICT }
    enum ThinkingDisplay { HIDDEN, COLLAPSED, EXPANDED }
    Guard guard = Guard.STANDARD;
    int pattern = 4096;
    static final int MARGIN = 256;
    enum Style { LIVE, SMOOTH, PHOSPHOR }

    int context = EngineSetup.MAX_CTX, input, reply, calls = McpToolChain.CODER_LIMIT;
    boolean expandTools, continueAfterLoop = true;
    ThinkingDisplay thinkingDisplay = ThinkingDisplay.COLLAPSED;
    int thinkingLimit = 8*K;
    Style style = Style.PHOSPHOR;

    static ChatOptions read(SharedPreferences p) {
        ChatOptions o = new ChatOptions();
        o.context = valid(CONTEXTS, p.getInt("coder_context", o.context), o.context);
        o.input = valid(INPUTS, p.getInt("coder_input", 0), 0);
        o.reply = valid(REPLIES, p.getInt("coder_reply", 0), 0);
        o.calls = valid(CALLS, p.getInt("coder_calls", o.calls), o.calls);
        o.expandTools = p.getBoolean("expand_tool_calls", false);
        String thinking = p.getString("thinking_display", "");
        if (!thinking.isEmpty()) {
            for (ThinkingDisplay d : ThinkingDisplay.values()) if (d.name().equals(thinking)) o.thinkingDisplay = d;
        } else if (!p.getBoolean("keep_thinking", true)) {
            o.thinkingDisplay = ThinkingDisplay.HIDDEN;
        }
        o.thinkingLimit = valid(THINKING_LIMITS, p.getInt("thinking_limit", o.thinkingLimit), o.thinkingLimit);
        o.continueAfterLoop = p.getBoolean("continue_after_thought_loop", true);
        String name = p.getString("stream_style", "");
        for (Style s : Style.values()) if (s.name().equals(name)) o.style = s;
        o.pattern = valid(PATTERNS, p.getInt("repeat_pattern", o.pattern), o.pattern);
        for (Guard g : Guard.values()) if (g.name().equals(p.getString("repeat_guard", ""))) o.guard = g;
        return o;
    }

    SharedPreferences.Editor save(SharedPreferences.Editor e) {
        return e.putInt("coder_context", context).putInt("coder_input", input)
                .putInt("repeat_pattern", pattern).putString("repeat_guard", guard.name())
                .putInt("coder_reply", reply).putInt("coder_calls", calls)
                .putBoolean("expand_tool_calls", expandTools).putString("thinking_display", thinkingDisplay.name())
                .putInt("thinking_limit", thinkingLimit).remove("keep_thinking")
                .putBoolean("continue_after_thought_loop", continueAfterLoop)
                .putString("stream_style", style.name());
    }

    private static int valid(int[] choices, int saved, int fallback) {
        for (int value : choices) if (value == saved) return value;
        return fallback;
    }

    int replyLimit() {
        int desired = reply == 0 ? context / 4 : reply;
        return Math.min(context - INPUTS[1], Math.min(desired, EngineSetup.MAX_REPLY));
    }

    int promptBudget(int requested) {
        int room = context - Math.max(1, Math.min(requested, replyLimit()));
        return Math.min(input == 0 ? context : input, room) - MARGIN;
    }

    int repeatedSuffix(String text) {
        if (guard == Guard.OFF) return -1;
        int shortRepeat = BridgesCore.repeatStart(text);
        if (shortRepeat >= 0) return text.offsetByCodePoints(0, shortRepeat);
        // Only extend the detection window inside a still-open thought. Long repeated code can be intentional.
        if (!text.startsWith("<think>") || text.contains("</think>")) return -1;
        return Thoughts.repeatedBlock(text, pattern, guard == Guard.STRICT ? 2 : 3);
    }
}
