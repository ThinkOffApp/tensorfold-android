package com.thinkoff.tensorfold;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Engine switches a tester tries out in a debuggable build (files/engine.env). No Android in here, see TrialSwitchesTest. */
final class TrialSwitches {
    private TrialSwitches() {}

    /**
     * One TF_VK_NAME=value per line, # starts a comment. Other lines are left out. So are the reply limit and the size of
     * the context: each question brings its own limit, and Connect tells by the two whether a reply was cut.
     */
    static Map<String, String> parse(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String[] kv = line.split("#", 2)[0].trim().split("=", 2);
            if (kv.length == 2 && kv[0].matches("TF_VK_[A-Z0-9_]+") && kv[1].matches("[A-Za-z0-9._-]{1,64}")
                    && !kv[0].equals("TF_VK_CHAT_MAX_TOKENS") && !kv[0].equals("TF_VK_MAX_CTX")) out.put(kv[0], kv[1]);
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
