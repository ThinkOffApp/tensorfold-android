package com.thinkoff.tensorfold;

/**
 * Matches names used by MCP discovery filters.
 *
 * <p>Matching is whole-string and case-insensitive. Separate alternatives with {@code |}. Only {@code *} and {@code ?}
 * are wildcards. A leading {@code __} in a tool filter means any provider prefix.
 * The matcher deliberately does not interpret regular-expression syntax.</p>
 */
final class ToolGlob {
    private ToolGlob() {}

    /** Returns whether a filter selects a provider namespace or its display name. */
    static boolean provider(String pattern, String namespace, String project) {
        return matches(pattern, namespace) || matches(pattern, namespace + "__") || matches(pattern, project);
    }

    /** Returns whether a filter selects a qualified name, unqualified name, or provider. */
    static boolean tool(String pattern, String full, String bare, String namespace, String project) {
        if (pattern.contains("|")) {
            for (String part : pattern.split("[|]")) if (!part.isEmpty() && tool(part,full,bare,namespace,project)) return true;
            return false;
        }
        if (pattern.startsWith("__")) pattern = "*" + pattern;
        return matches(pattern, full) || matches(pattern, bare) || provider(pattern, namespace, project);
    }

    /** Applies the documented whole-string glob syntax to one value. */
    static boolean matches(String pattern, String value) {
        if (value == null) return false;
        if (pattern.contains("|")) {
            for (String part : pattern.split("[|]")) if (!part.isEmpty() && matches(part,value)) return true;
            return false;
        }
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
