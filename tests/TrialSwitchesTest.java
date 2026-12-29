package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What a tester's engine.env may switch, and what is left of it when a line is taken out. */
public final class TrialSwitchesTest {
    private static int checks;

    private static void is(Object want, Object got) {
        checks++;
        if (!want.equals(got)) throw new AssertionError(got + ", expected " + want);
    }

    /** Every line that says something is either tried or named as left out. */
    private static Map<String, String> parse(String text) {
        List<String> leftOut = new ArrayList<>();
        Map<String, String> tried = TrialSwitches.parse(text, leftOut);
        is(List.of(), leftOut);
        return tried;
    }

    private static Map<String, String> env() {
        Map<String, String> env = new HashMap<>();
        env.put("TF_VK_PREFILL_CHUNK", "0");
        env.put("TF_VK_Q2_PACK", null);
        return env;
    }

    public static void main(String[] args) {
        is(Map.of(), parse(""));
        is(Map.of("TF_VK_PREFILL_CHUNK", "256"), parse("TF_VK_PREFILL_CHUNK=256"));
        is(Map.of("TF_VK_PREFILL_CHUNK", "256", "TF_VK_EVICT", "lru"),
                parse("# trial\r\n\r\n  TF_VK_PREFILL_CHUNK=256  # tokens\r\n#TF_VK_Q4=0\r\nTF_VK_EVICT=lru\r\n"));
        is(Map.of("TF_VK_Q4", "1"), parse("TF_VK_Q4=0\nTF_VK_Q4=1\n"));
        for (String bad : new String[] {"TF_VK_Q4", "TF_VK_Q4=", "TF_VK_Q4= 0", "TF_VK_Q4 =0", "TF_VK_=1", "tf_vk_q4=0", "PATH=x",
                "LD_PRELOAD=x.so", "XTF_VK_Q4=0", "export TF_VK_Q4=0", "TF_VK_Q4=a b", "TF_VK_Q4=$(id)", "TF_VK_Q4=\"0\"",
                "TF_VK_Q4=0=1", "TF_VK_Q4=" + "1".repeat(201), "TF_VK_CHAT_MAX_TOKENS=5", "TF_VK_MAX_CTX=1024", "\0\1\2=\uFFFD"}) {
            List<String> leftOut = new ArrayList<>();
            is(Map.of("TF_VK_MTP", "0"), TrialSwitches.parse(bad + "\nTF_VK_MTP=0", leftOut));
            is(1, leftOut.size());
        }
        List<String> why = new ArrayList<>();
        TrialSwitches.parse("TF_VK_MAX_CTX=8192 # longer", why);
        is(List.of("TF_VK_MAX_CTX=8192 (the app counts with its own context size)"), why);
        // The engine's traces take a path.
        is(Map.of("TF_VK_ROUTE_TRACE", "/data/user/0/com.thinkoff.tensorfold/cache/route.bin"),
                parse("TF_VK_ROUTE_TRACE=/data/user/0/com.thinkoff.tensorfold/cache/route.bin"));

        Set<String> before = new HashSet<>();
        Map<String, String> env = env();
        TrialSwitches.apply(env, Map.of(), before);
        is(env(), env);
        TrialSwitches.apply(env, parse("TF_VK_PREFILL_CHUNK=256\nTF_VK_Q2_PACK=1\nTF_VK_MTP=0"), before);
        is(Map.of("TF_VK_PREFILL_CHUNK", "256", "TF_VK_Q2_PACK", "1", "TF_VK_MTP", "0"), env);

        // Taken out: the app's own value again, and unset where the app sets nothing.
        env = env();
        TrialSwitches.apply(env, parse("TF_VK_PREFILL_CHUNK=128"), before);
        Map<String, String> want = env();
        want.put("TF_VK_PREFILL_CHUNK", "128");
        want.put("TF_VK_MTP", null);
        is(want, env);
        env = env();
        TrialSwitches.apply(env, Map.of(), before);
        is(env(), env);
        is(Set.of(), before);
        System.out.println("TrialSwitchesTest: " + checks + " checks passed");
    }
}
