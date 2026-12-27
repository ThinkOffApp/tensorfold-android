package com.thinkoff.tensorfold;

/** Stops an overlong or repeating Qwen4 thought before it can consume a whole Connect request. */
final class ConnectThinkingGuard {
    final ChatOptions options;
    boolean cut;
    boolean limit;
    String stats = "";
    String excerpt = "";

    ConnectThinkingGuard(ChatOptions options) { this.options = options; }

    boolean observe(String full, int generatedPieces) {
        if (cut || full == null) return cut;
        Thoughts.Frame frame = new Thoughts.Frame(full, false);
        if (!frame.thinking) return false;
        int repeatedAt = options.repeatedSuffix(full);
        if (repeatedAt >= 0) {
            cut = true;
            int repeated = full.codePointCount(repeatedAt, full.length());
            int copies = options.guard == ChatOptions.Guard.STRICT ? 2 : 3;
            stats = "Thought loop stopped · " + repeated + " repeated characters · "
                    + generatedPieces + " generated tokens · " + copies + " matching copies";
            excerpt = full.substring(repeatedAt);
            return true;
        }
        int thoughtTokens = full.startsWith("<think>") ? generatedPieces : ChatContext.tokens(frame.thought);
        if (thoughtTokens >= options.thinkingLimit) {
            cut = true;
            limit = true;
            stats = "Thinking safety limit reached · about " + thoughtTokens + " thought tokens";
            excerpt = frame.thought.substring(Math.max(0, frame.thought.length() - 1600));
            return true;
        }
        return false;
    }
}
