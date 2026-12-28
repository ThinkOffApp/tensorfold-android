package com.thinkoff.tensorfold;

/** Whole-string, case-insensitive matching. Only * and ? are special. */
final class ToolGlob {
    private ToolGlob() {}

    static boolean provider(String pattern, String namespace, String project) {
        return matches(pattern, namespace) || matches(pattern, namespace + "__") || matches(pattern, project);
    }

    static boolean tool(String pattern, String full, String bare, String namespace, String project) {
        if (pattern.startsWith("__")) pattern = "*" + pattern;
        return matches(pattern, full) || matches(pattern, bare) || provider(pattern, namespace, project);
    }

    static boolean matches(String pattern, String value) {
        if (value == null) return false;
        int p = 0, v = 0, star = -1, retry = 0;
        while (v < value.length()) {
            if (p < pattern.length() && pattern.charAt(p) == '*') {
                star = p++;
                retry = v;
            } else if (p < pattern.length() && (pattern.charAt(p) == '?' || pattern.regionMatches(true, p, value, v, 1))) {
                p++;
                v++;
            } else if (star >= 0) {
                p = star + 1;
                v = ++retry;
            } else return false;
        }
        while (p < pattern.length() && pattern.charAt(p) == '*') p++;
        return p == pattern.length();
    }
}
