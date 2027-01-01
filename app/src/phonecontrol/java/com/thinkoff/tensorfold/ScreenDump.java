package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The window as the model reads it: one line per thing it can act on, with a short id, a role, its words, its state
 * and its bounds, plus the plain text between them. Invisible nodes and nodes with nothing to say are left out, and
 * the whole is cut at MAX_CHARS so a screen stays a few hundred tokens of the 4096-token session.
 *
 * <pre>
 * Screen: Settings (com.android.settings)
 * [1] button "Navigate up" @0,96,147,243
 * - Battery
 * [2] switch "Battery Saver" off @0,520,1080,690
 * - 85%
 * </pre>
 */
final class ScreenDump {
    static final int MAX_CHARS = 1400;
    /**
     * The dump's size in tokens, estimated as ChatContext does (a third of a token per character) except that every
     * digit counts as a whole token: Qwen's tokenizer splits numbers into single digits, so bounds cost more than
     * their characters suggest. Estimated, not counted with the tokenizer.
     */
    static final int MAX_TOKENS = 450;
    static final int MAX_LINES = 50;
    static final int MAX_LABEL = 60;
    static final int MAX_TEXT = 80;
    static final String MORE = "(more on screen; scroll to see it)";

    final String text;
    /** ids[k] is the node shown as [k + 1]. */
    final List<ScreenNode> ids;
    /** The first plain text on screen (usually the page title), for the safety check. */
    final String title;
    /** Every visible word on screen, cut or not, for the safety check. */
    final String allText;
    final boolean cut;
    /** The app on screen. */
    final String pkg;
    /** The whole tree, also what has no words and so no id. */
    final ScreenNode root;

    private ScreenDump(ScreenNode root, String pkg, String text, List<ScreenNode> ids, String title, String allText, boolean cut) {
        this.root = root;
        this.pkg = pkg == null ? "" : pkg;
        this.text = text;
        this.ids = ids;
        this.title = title;
        this.allText = allText;
        this.cut = cut;
    }

    /** The node shown as [id], or null. */
    ScreenNode node(int id) {
        return id >= 1 && id <= ids.size() ? ids.get(id - 1) : null;
    }

    /** "3", "[3]", " 3 " and "#3" all name node 3; anything else is -1. */
    static int parseId(String s) {
        if (s == null) return -1;
        String t = s.trim().replaceAll("^[\\[#(]+|[\\])]+$", "").trim();
        try {
            return Integer.parseInt(t);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static ScreenDump render(ScreenNode root, String appName, String pkg) {
        return render(root, appName, pkg, new Builder());
    }

    /**
     * Every control on the screen, uncut: for the user's own direct commands (DirectCommand), which name something they
     * see. Never given to the model.
     */
    static ScreenDump all(ScreenNode root, String appName, String pkg) {
        Builder b = new Builder();
        b.maxLines = b.maxChars = b.maxTokens = 1_000_000;
        return render(root, appName, pkg, b);
    }

    private static ScreenDump render(ScreenNode root, String appName, String pkg, Builder b) {
        final String head = "Screen: " + (appName == null || appName.isEmpty() || appName.equals(pkg) ? pkg : appName + " (" + pkg + ")");
        b.out.append(head);
        b.tokens = tokens(head);
        if (root != null) b.walk(root, false);
        if (b.cut) b.out.append('\n').append(MORE);
        if (b.ids.isEmpty() && b.lines == 0) b.out.append("\n(nothing readable on this screen)");
        return new ScreenDump(root, pkg, b.out.toString(), b.ids, b.title, b.all.toString(), b.cut);
    }

    /** Estimated tokens: a third per character, a whole one per digit (see MAX_TOKENS). */
    static int tokens(String s) {
        int digits = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isDigit(s.charAt(i))) digits++;
        return (s.length() - digits + 2) / 3 + digits;
    }

    static String role(ScreenNode n) {
        String c = n.cls.toLowerCase(Locale.ROOT);
        String simple = c.substring(c.lastIndexOf('.') + 1);
        if (n.password) return "password field";
        if (n.editable || simple.contains("edittext")) return "text field";
        if (simple.contains("switch") || simple.contains("toggle")) return "switch";
        if (simple.contains("checkbox")) return "checkbox";
        if (simple.contains("radiobutton")) return "radio";
        if (simple.contains("seekbar") || simple.contains("slider")) return "slider";
        if (n.scrollable && !n.clickable) return "list";
        if (simple.contains("button")) return "button";
        if (n.checkable) return "switch";
        return "item";
    }

    private static String cap(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1).trim() + "…";
    }

    private static final class Builder {
        final StringBuilder out = new StringBuilder();
        final StringBuilder all = new StringBuilder();
        final List<ScreenNode> ids = new ArrayList<>();
        String title = "";
        boolean titleOwn = false;
        String lastText = "";
        int lines = 0, tokens;
        int maxLines = MAX_LINES, maxChars = MAX_CHARS, maxTokens = MAX_TOKENS;
        boolean cut = false;

        /** False once the dump is full: what is not written has no id, so nothing unseen can be acted on. */
        private boolean room(String line) {
            if (cut) return false;
            if (lines >= maxLines || out.length() + 1 + line.length() + 1 + MORE.length() > maxChars
                    || tokens + tokens(line) + tokens(MORE) + 2 > maxTokens) {
                cut = true;
                return false;
            }
            out.append('\n').append(line);
            tokens += tokens(line) + 1;
            lines++;
            return true;
        }

        private void remember(String words) {
            if (!words.isEmpty() && all.length() < 4000) all.append(all.length() > 0 ? " | " : "").append(words);
        }

        /** @param textTaken a parent action line already shows this subtree's plain text */
        void walk(ScreenNode n, boolean textTaken) {
            if (!n.visible) return;
            if (n.actionable()) {
                String role = role(n);
                boolean list = role.equals("list");
                String label = n.ownLabel();
                boolean takes = false;
                if (!list) {
                    String inner = childText(n);
                    if (label.isEmpty()) {
                        label = inner;
                        takes = !inner.isEmpty();
                    } else {
                        if (!inner.isEmpty() && !inner.equalsIgnoreCase(label)) label = label + " · " + inner;
                        takes = !inner.isEmpty();
                    }
                }
                n.shown = label;
                if (label.isEmpty() && !n.viewId.isEmpty()) label = "id:" + n.viewId;
                remember(label);
                if (!label.isEmpty() || list) {
                    StringBuilder line = new StringBuilder();
                    line.append('[').append(ids.size() + 1).append("] ").append(role);
                    if (!label.isEmpty()) line.append(" \"").append(cap(label, MAX_LABEL).replace("\"", "'")).append('"');
                    if (n.checkable) line.append(n.checked ? " on" : " off");
                    if (!n.enabled) line.append(" disabled");
                    if (list) line.append(" scrollable");
                    // No "@left,top,right,bottom": the model taps by [id], never by position, and each digit is a token. With
                    // them a Calculator showed 16 of its 24 keys and left out "=" (Fold8, 18 Dec 2026).
                    if (room(line.toString())) ids.add(n);
                    lastText = label;
                }
                for (ScreenNode c : n.children) walk(c, textTaken || takes);
                return;
            }
            String words = n.ownLabel();
            if (!words.isEmpty()) {
                remember(words);
                // The title: the first text standing on its own (a toolbar), else the first text at all.
                if (!textTaken && !titleOwn) {
                    title = words;
                    titleOwn = true;
                } else if (title.isEmpty()) {
                    title = words;
                }
                if (!textTaken && !words.equalsIgnoreCase(lastText)) {
                    room("- " + cap(words, MAX_TEXT));
                    lastText = words;
                }
            }
            for (ScreenNode c : n.children) walk(c, textTaken);
        }

        /** The plain words under an action node (not under its own action children), joined: a row's title and value. */
        static String childText(ScreenNode n) {
            List<String> parts = new ArrayList<>();
            collect(n, parts, true);
            StringBuilder sb = new StringBuilder();
            for (String p : parts) {
                if (sb.length() + p.length() > MAX_LABEL + 20) break;
                sb.append(sb.length() > 0 ? " · " : "").append(p);
            }
            return sb.toString();
        }

        private static void collect(ScreenNode n, List<String> parts, boolean top) {
            for (ScreenNode c : n.children) {
                if (!c.visible || c.actionable()) continue;
                String w = c.ownLabel();
                if (!w.isEmpty() && !parts.contains(w)) parts.add(w);
                collect(c, parts, false);
            }
        }
    }
}
