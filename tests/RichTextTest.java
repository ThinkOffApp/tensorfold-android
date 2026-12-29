package com.thinkoff.tensorfold;

public final class RichTextTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }
    private static boolean has(RichText r, RichText.Kind k, String piece) {
        for (RichText.Run run : r.runs) if (run.kind == k && r.text.substring(run.start, run.end).equals(piece)) return true;
        return false;
    }
    public static void main(String[] args) {
        RichText a = RichText.parse("Here is **bold** and `x`.\n```js\nconst n = 42; // hi\nfoo(\"s\");\n```\nDone.");
        check(a.text.equals("Here is bold and x.\njs\nconst n = 42; // hi\nfoo(\"s\");\nDone."), a.text);
        check(has(a, RichText.Kind.BOLD, "bold"), "bold");
        check(has(a, RichText.Kind.CODE_INLINE, "x"), "inline");
        check(has(a, RichText.Kind.LABEL, "js"), "label");
        check(has(a, RichText.Kind.KEYWORD, "const"), "keyword");
        check(has(a, RichText.Kind.NUMBER, "42"), "number");
        check(has(a, RichText.Kind.COMMENT, "// hi"), "comment");
        check(has(a, RichText.Kind.FUNCTION, "foo"), "function");
        check(has(a, RichText.Kind.STRING, "\"s\""), "string");

        RichText h = RichText.parse("```html\n<canvas id=\"c\"></canvas>\n<script>\nlet x = 1;\n</script>\n```");
        check(has(h, RichText.Kind.TAG, "<canvas"), "tag");
        check(has(h, RichText.Kind.ATTRIBUTE, "id"), "attr");
        check(has(h, RichText.Kind.STRING, "\"c\""), "attr value");
        check(has(h, RichText.Kind.KEYWORD, "let"), "script keyword");

        RichText s = RichText.parse("Start\n```html\n<div>");        // still streaming, no closing fence
        check(s.text.equals("Start\nhtml\n<div>"), s.text);
        check(has(s, RichText.Kind.TAG, "<div"), "streaming tag");
        check(RichText.parse("a ``` b").text.equals("a "), "open fence line hidden");
        check(RichText.parse("2 * 3 ** 4").text.equals("2 * 3 ** 4"), "lone stars kept");
        check(RichText.parse("").text.isEmpty(), "empty");
        for (RichText.Run r : a.runs) check(r.start >= 0 && r.end <= a.text.length() && r.start <= r.end, "range " + r);

        RichText j = RichText.parseJson("{\n  \"path\": \"/tmp\",\n  \"n\": 3,\n  \"ok\": true,\n  \"extra\": null\n}");
        check(has(j, RichText.Kind.JSON_KEY, "\"path\""), "json key");
        check(has(j, RichText.Kind.STRING, "\"/tmp\""), "json string");
        check(has(j, RichText.Kind.NUMBER, "3"), "json number");
        check(has(j, RichText.Kind.JSON_LITERAL, "true"), "json true");
        check(has(j, RichText.Kind.JSON_LITERAL, "null"), "json null");
        check(has(j, RichText.Kind.JSON_LBRACE, "{"), "brace");
        check(has(j, RichText.Kind.JSON_COLON, ":"), "colon");
        check(has(j, RichText.Kind.JSON_COMMA, ","), "comma");
        check(RichText.jsonSpanEnd("x {\"a\":1} y", 2) == 9, "json span");

        // Each Turkish İ moved the end of the script by one, past the end of the code (the app closed).
        String page = "```html\n<h1>" + "İ".repeat(14) + "</h1>\n<script>\nlet x = 1;\n</script>\n<p>y</p>\n```";
        for (int i = 0; i <= page.length(); i++) RichText.parse(page.substring(0, i));
        RichText t = RichText.parse(page);
        check(has(t, RichText.Kind.KEYWORD, "let") && has(t, RichText.Kind.TAG, "</script"), "script after İ");
        RichText n = RichText.parse("### Why **this**\nyes\n- one\n  * two\n+ **three**: x\n```sh\n# no\n- no\n```\n## End");
        check(n.text.equals("Why this\nyes\n•  one\n  •  two\n•  three: x\nsh\n# no\n- no\nEnd"), n.text);
        check(has(n, RichText.Kind.BOLD, "Why this") && has(n, RichText.Kind.BOLD, "three") && has(n, RichText.Kind.BOLD, "End"), "headings");
        for (String same : new String[]{"-5 degrees", "#1 of 3", "#hashtag", "- ", "---", "# ", "well-known", "C++ and C#", "a - b", "x # y"})
            check(RichText.parse(same).text.equals(same), same + " -> " + RichText.parse(same).text);
        RichText it = RichText.parse("but *busy* streets, (*a b*).\n- *One* and **two**");
        check(it.text.equals("but busy streets, (a b).\n•  One and two") && has(it, RichText.Kind.ITALIC, "busy") && has(it, RichText.Kind.ITALIC, "One"), it.text);
        for (String same : new String[]{"a*b*c", "*.txt and *.md", "*.txt,*.md", "5 * 3 *4", "*open", "x*2 or y*2", "*a\nb*"})
            check(RichText.parse(same).text.equals(same), same + " -> " + RichText.parse(same).text);
        System.out.println("RichTextTest ok");
    }
}
