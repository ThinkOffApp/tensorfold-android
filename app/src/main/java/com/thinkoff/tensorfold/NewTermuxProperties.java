package com.thinkoff.tensorfold;

/** Rewrites only the {@code allow-external-apps} line in NewTermux {@code termux.properties}. */
final class NewTermuxProperties {
    private NewTermuxProperties() {}

    static String rewriteAllowExternalApps(String text, boolean allow) {
        String src = text == null ? "" : text;
        String want = "allow-external-apps = " + (allow ? "true" : "false");
        String[] lines = src.split("\n", -1);
        StringBuilder out = new StringBuilder();
        boolean seen = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String bare = line.trim();
            if (bare.startsWith("#")) bare = bare.substring(1).trim();
            boolean match = bare.startsWith("allow-external-apps")
                && bare.substring("allow-external-apps".length()).trim().startsWith("=");
            if (match) {
                if (!seen) {
                    out.append(want);
                    seen = true;
                }
            } else {
                out.append(line);
            }
            if (i + 1 < lines.length) out.append('\n');
        }
        if (!seen) {
            if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
            out.append(want).append('\n');
        } else if (src.endsWith("\n") && (out.length() == 0 || out.charAt(out.length() - 1) != '\n')) {
            out.append('\n');
        }
        return out.toString();
    }
}
