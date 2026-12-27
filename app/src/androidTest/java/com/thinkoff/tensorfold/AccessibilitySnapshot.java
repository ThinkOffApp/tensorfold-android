package com.thinkoff.tensorfold;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import android.app.UiAutomation;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;

/** A small reusable view of Android's accessibility tree. No pixels or screenshots are captured. */
final class AccessibilitySnapshot {
    final String xml;
    final Document document;

    private AccessibilitySnapshot(String xml, Document document) {
        this.xml = xml;
        this.document = document;
    }

    static AccessibilitySnapshot capture(UiAutomation automation) throws Exception {
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null) throw new IllegalStateException("Android returned no active accessibility window");
        StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><hierarchy>");
        appendNode(root, out);
        out.append("</hierarchy>");
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new InputSource(new ByteArrayInputStream(out.toString().getBytes(StandardCharsets.UTF_8))));
        return new AccessibilitySnapshot(out.toString(), doc);
    }

    private static void appendNode(AccessibilityNodeInfo node, StringBuilder out) {
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        out.append("<node");
        attr(out, "class", node.getClassName());
        attr(out, "package", node.getPackageName());
        attr(out, "resource-id", node.getViewIdResourceName());
        attr(out, "text", node.getText());
        attr(out, "content-desc", node.getContentDescription());
        attr(out, "hint", node.getHintText());
        attr(out, "bounds", "[" + bounds.left + "," + bounds.top + "][" + bounds.right + "," + bounds.bottom + "]");
        attr(out, "clickable", node.isClickable());
        attr(out, "enabled", node.isEnabled());
        attr(out, "focusable", node.isFocusable());
        attr(out, "focused", node.isFocused());
        attr(out, "selected", node.isSelected());
        attr(out, "scrollable", node.isScrollable());
        if (node.getChildCount() == 0) {
            out.append("/>");
            return;
        }
        out.append('>');
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) appendNode(child, out);
        }
        out.append("</node>");
    }

    private static void attr(StringBuilder out, String name, Object value) {
        out.append(' ').append(name).append("=\"");
        if (value != null) {
            String text = value.toString();
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '&') out.append("&amp;");
                else if (c == '<') out.append("&lt;");
                else if (c == '"') out.append("&quot;");
                else if (c == '\'') out.append("&apos;");
                else if (c == '\n') out.append("&#10;");
                else if (c == '\r') out.append("&#13;");
                else out.append(c);
            }
        }
        out.append('"');
    }

    List<Element> nodes() {
        List<Element> out = new ArrayList<>();
        NodeList all = document.getElementsByTagName("node");
        for (int i = 0; i < all.getLength(); i++) out.add((Element) all.item(i));
        return out;
    }

    List<Element> withDescriptionPrefix(String prefix) {
        List<Element> out = new ArrayList<>();
        for (Element node : nodes()) {
            if (node.getAttribute("content-desc").startsWith(prefix)) out.add(node);
        }
        return out;
    }

    String subtreeText(Element root) {
        StringBuilder out = new StringBuilder();
        appendText(root, out);
        return out.toString().trim();
    }

    private static void appendText(Node node, StringBuilder out) {
        if (node instanceof Element) {
            String value = ((Element) node).getAttribute("text");
            if (!value.isEmpty()) out.append(value).append(' ');
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) appendText(child, out);
    }

    List<String> unnamedClickableNodes() {
        List<String> out = new ArrayList<>();
        for (Element node : nodes()) {
            if ("true".equals(node.getAttribute("clickable")) && !semanticNameInSubtree(node)) {
                out.add(node.getAttribute("class") + " " + node.getAttribute("bounds"));
            }
        }
        return out;
    }

    private static boolean semanticNameInSubtree(Node node) {
        if (node instanceof Element) {
            Element e = (Element) node;
            if (!e.getAttribute("text").isEmpty() || !e.getAttribute("content-desc").isEmpty()
                    || !e.getAttribute("hint").isEmpty()) return true;
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (semanticNameInSubtree(child)) return true;
        }
        return false;
    }

    String describe() { return "Accessibility hierarchy:\n" + xml; }
}
