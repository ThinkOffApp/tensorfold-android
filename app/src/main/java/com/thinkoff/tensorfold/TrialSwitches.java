package com.thinkoff.tensorfold;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Engine switches a tester tries out in a debuggable build (files/engine.env). No Android in here, see TrialSwitchesTest. */
final class TrialSwitches {
    private TrialSwitches() {}

    /**
     * One TF_VK_NAME=value per line, # starts a comment; a value may be a path, for the engine's traces. Other lines are
     * left out. So are the reply limit and the size of the context: each question brings its own limit, and Connect tells
     * by the two whether a reply was cut. {@code leftOut} gets each such line and why, so a trial that changed nothing is seen.
     */
    static Map<String, String> parse(String text, List<String> leftOut) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String said = line.split("#", 2)[0].trim();
            if (said.isEmpty()) continue;
            String[] kv = said.split("=", 2);
            String why = kv.length != 2 || !kv[0].matches("TF_VK_[A-Z0-9_]+") ? "not TF_VK_NAME=value"
                    : kv[0].equals("TF_VK_CHAT_MAX_TOKENS") ? "each question sets its own reply limit"
                    : kv[0].equals("TF_VK_MAX_CTX") ? "the app counts with its own context size"
                    : !kv[1].matches("[A-Za-z0-9._,:/+-]{1,200}") ? "a character or a length that a value cannot have" : null;
            if (why == null) out.put(kv[0], kv[1]);
            else leftOut.add((said.length() > 80 ? said.substring(0, 80) + "\u2026" : said) + " (" + why + ")");
        }
        return out;
    }

    /**
     * Puts the tried switches over the app's own ({@code env}; a null value means unset). {@code before}: the names tried
     * last time, kept here from one call to the next. One that is no longer tried gets the app's value back, or is unset.
     */
    static void apply(Map<String, String> env, Map<String, String> tried, Set<String> before) {
        for (String name : before) if (!env.containsKey(name)) env.put(name, null);
        env.putAll(tried);
        before.clear();
        before.addAll(tried.keySet());
    }
}
