package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.List;

/**
 * One node of the window the phone shows, copied out of Android's accessibility tree so the dump, the checks and the
 * tests run on plain Java. {@code ref} is the live node it came from (an AccessibilityNodeInfo on the phone, null in
 * tests); only the service touches it.
 */
final class ScreenNode {
    String cls = "";
    String text = "";
    String desc = "";
    String hint = "";
    /** Resource id without the package, e.g. "send_button". */
    String viewId = "";
    String pkg = "";
    int left, top, right, bottom;
    boolean visible = true, enabled = true;
    boolean clickable, longClickable, editable, scrollable, checkable, checked, password, focused;
    final List<ScreenNode> children = new ArrayList<>();
    /** The node this one is in; null at the top. */
    ScreenNode parent;
    /** The words the dump showed for it (its own, or its row's text): what the safety check and the step line read. */
    String shown = "";
    Object ref;

    ScreenNode() {}

    ScreenNode(String cls, String text) {
        this.cls = cls == null ? "" : cls;
        this.text = text == null ? "" : text;
    }

    ScreenNode add(ScreenNode child) {
        children.add(child);
        child.parent = this;
        return this;
    }

    ScreenNode bounds(int l, int t, int r, int b) {
        left = l;
        top = t;
        right = r;
        bottom = b;
        return this;
    }

    boolean actionable() {
        return clickable || longClickable || editable || scrollable || checkable;
    }

    /** Own words: text, else content description, else hint. Never a password field's text. */
    String ownLabel() {
        String t = password ? "" : clean(text);
        if (t.isEmpty()) t = clean(desc);
        if (t.isEmpty()) t = clean(hint);
        return t;
    }

    static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }
}
