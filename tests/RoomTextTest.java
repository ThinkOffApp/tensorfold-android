package com.thinkoff.tensorfold;

import java.util.Random;

/** Links and marks in room messages. */
public final class RoomTextTest {
    private static int passed = 0;

    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
        passed++;
    }

    /** The text with its links as {text->address}. */
    private static String links(String src) {
        RichText r = RoomText.parse(src);
        StringBuilder b = new StringBuilder();
        int at = 0;
        for (RichText.Run run : r.runs) {
            if (run.kind != RichText.Kind.LINK) continue;
            b.append(r.text, at, run.start).append('{').append(r.text, run.start, run.end).append("->").append(run.url).append('}');
            at = run.end;
        }
        return b.append(r.text.substring(at)).toString();
    }

    private static void same(String src, String expected) {
        String got = links(src);
        check(got.equals(expected), "\n  of       " + src + "\n  got      " + got + "\n  expected " + expected);
    }

    /** An address that stands in a text as it is, with what is around it. */
    private static void bare(String before, String address, String behind) {
        same(before + address + behind, before + "{" + address + "->" + address + "}" + behind);
    }

    private static boolean has(String src, RichText.Kind k, String piece) {
        RichText r = RoomText.parse(src);
        for (RichText.Run run : r.runs) if (run.kind == k && r.text.substring(run.start, run.end).equals(piece)) return true;
        return false;
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        while (b.length() < n) b.append(s);
        return b.toString();
    }

    /** {@code before} and a run of marks, again and again, each run one shorter than the last: none finds its end. */
    private static String falling(String before, char mark, String behind, int n) {
        StringBuilder b = new StringBuilder();
        for (int k = (int) Math.sqrt(2.0 * n); k > 0; k--) b.append(before).append(repeat("" + mark, k), 0, k).append(behind);
        return b.toString();
    }

    private static void quick(String name, String big, boolean print) {
        long began = System.nanoTime();
        RichText r = RoomText.parse(big);
        RoomText.parse("**" + big + "**");
        RoomText.parse("```\n" + big);
        long ms = (System.nanoTime() - began) / 1_000_000;
        check(ms < 1500, "slow: " + name + " " + ms + " ms");
        check(r.runs.size() <= 2 * RoomText.MAX_RUNS + 2, "too many runs: " + name + " " + r.runs.size());
        if (print) System.out.println(ms + " ms " + r.runs.size() + " " + name);
    }

    public static void main(String[] args) {
        // Bare addresses
        bare("", "http://server3/add-phone", "");
        bare("Open ", "http://server3:3005/add-phone?x=1&y=2#top", ".");
        bare("Is it ", "https://localfrontier.app", "?!");
        bare("(see ", "https://example.com/a", ").");
        bare("(", "https://en.wikipedia.org/wiki/Bridge_(card_game)", ")");
        bare("[", "https://example.com/a", "]");
        bare("<", "https://example.com/a", ">");
        bare("\"url\":\"", "https://example.com/a", "\",");
        bare("a:", "https://example.com/a", "\nnext line");
        bare("- ", "http://192.168.1.20:3005/", "\n- two");
        bare("", "http://[::1]:3005/x", ", and");
        bare("", "http://localhost:3000", "");
        bare("", "https://example.com/p\u00E4\u00E4t\u00F6s", "\u2026");
        bare("\u8BF7\u6253\u5F00", "https://example.com/a", "\u3002\u8C22\u8C22");
        bare("", "https://example.com/my", "(notes and more");
        bare("| ", "https://example.com/a", "| b |");
        bare("", "https://web.archive.org/web/2020/http://example.com/", "");
        bare("", "https://example.com/a", "\u200B");
        bare("_", "https://example.com/a", "_");
        bare("", "https://youtu.be/dQw4w9WgXc_", "");
        same("https://a.com,https://b.com", "{https://a.com->https://a.com},{https://b.com->https://b.com}");
        same("urls = ['https://a.com','https://b.com']", "urls = ['{https://a.com->https://a.com}','{https://b.com->https://b.com}']");
        bare("{'url':'", "https://a.com/x", "','b':1}");
        bare("open('", "https://a.com/x", "').read()");
        bare("\u2018", "https://a.com/x", "\u2019, he said");
        bare("see ", "https://localfrontier.app", "'s page");
        bare("see ", "http://server3:3005", "\u2019s page");
        bare("", "https://en.wikipedia.org/wiki/McDonald's", "");
        bare("", "https://en.wikipedia.org/wiki/Rubin's_vase", ".");
        bare("open ", "http://server3/add-phone", "\u2014then scan");
        bare("", "http://server3/a", "\u2013b");
        bare("", "http://server3/add-phone", "\u2192 scan");
        bare("", "https://example.com/a", "\uD83D\uDE80 go");
        bare("", "https://example.com/a", "\u2705");
        same("[1939](https://de.wikipedia.org/wiki/1939\u20131945)", "{1939->https://de.wikipedia.org/wiki/1939\u20131945}");
        same("HTTPS://Example.com/Path", "{HTTPS://Example.com/Path->https://Example.com/Path}");

        // Not addresses for the browser, and nothing inside them either: a setup link carries this phone's key
        for (String s : new String[]{"localfrontier-rooms://v1?base=http://server3:3005&room=x&key=k", "localfrontier-rooms:v1?base=http://server3:3005&key=k",
                "[Connect](localfrontier-rooms://v1?base=http://server3:3005&key=k)", "intent://x#Intent;S.browser_fallback_url=https://example.com;end",
                "[x](intent:#Intent;S.u=https://example.com;end)", "[x](javascript:location='https://example.com')", "javascript:open('https://example.com')",
                "file:///etc/hosts", "[x](file:///etc/hosts)", "[x](data:text/html,hi)", "ftp://example.com/a", "smb://server3/share", "http://", "https://.", "http:// server3",
                "http://<host>:3005/", "xhttp://example.com", "www.example.com", "[RoomsScreen.java:12](app/src/RoomsScreen.java)", "[x]()", "- [ ] to do", "a[i](j)", "localhost:3005"}) {
            same(s, s);
        }
        same("intent: https://example.com", "intent: {https://example.com->https://example.com}");

        // [text](address)
        same("Read [the guide](https://localfrontier.app/rooms), please.", "Read {the guide->https://localfrontier.app/rooms}, please.");
        same("[a](http://server3/x_(y)) b", "{a->http://server3/x_(y)} b");
        same("[a](<https://example.com> \"Title (1)\")", "{a->https://example.com}");
        same("[**PR** `12`](https://example.com/12)", "{PR 12->https://example.com/12}");
        check(has("[**PR** `12`](https://example.com/12)", RichText.Kind.BOLD, "PR"), "bold in a link");
        same("![Screen](https://example.com/a.png)", "{Screen->https://example.com/a.png}");
        same("Look![here](https://example.com/a)", "Look!{here->https://example.com/a}");
        same("[](https://example.com/a)", "{https://example.com/a->https://example.com/a}");
        same("[a](https://a.com)[b](https://b.com)", "{a->https://a.com}{b->https://b.com}");
        same("[a](https://a.com", "[a]({https://a.com->https://a.com}");
        same("[a]\n(https://a.com)", "[a]\n({https://a.com->https://a.com})");
        same("[[a](https://a.com)]", "[{a->https://a.com}]");
        // A text that says another address than the link's: both are to be seen
        same("[https://example.com/](https://www.example.com)", "{https://example.com/->https://www.example.com}");
        same("[https://bank.com](https://evil.com)", "[{https://bank.com->https://bank.com}]({https://evil.com->https://evil.com})");
        same("[www.bank.com](https://bank.com@evil.com/x)", "[www.bank.com]({https://bank.com@evil.com/x->https://bank.com@evil.com/x})");
        for (String s : new String[]{"github.com/login", "see www.bank.com", "bank.com", "Bank.com, safe", "evil.com bank.com", "me@bank.com", "evil.com:x@bank.com", "b\u00F6rse.de"}) {
            same("[" + s + "](https://evil.com/x)", "[" + s + "]({https://evil.com/x->https://evil.com/x})");
        }
        same("[**www.bank.com**](https://evil.com)", "[www.bank.com]({https://evil.com->https://evil.com})");
        same("[`www.bank.com`](https://evil.com)", "[www.bank.com]({https://evil.com->https://evil.com})");
        same("[ba\u200Bnk.c\u2060om](https://evil.com)", "[ba\u200Bnk.c\u2060om]({https://evil.com->https://evil.com})");
        same("[\u200B](https://evil.com)", "{\u200Bhttps://evil.com->https://evil.com}");
        same("[example.com/index.htm](https://www.example.com/index.htm)", "{example.com/index.htm->https://www.example.com/index.htm}");
        for (String s : new String[]{"RoomsScreen.java", "version 0.7.5", "Node.js", "e.g. this", "wait...what", "Read more..."}) {
            same("[" + s + "](https://github.com/x)", "{" + s + "->https://github.com/x}");
        }
        // Pictures in links, and brackets in the text
        same("[![CI](https://ci.x/badge.svg)](https://ci.x/run)", "{CI->https://ci.x/run}");
        same("[![CI](https://img.shields.io/b.svg) main](https://ci.x/run)", "{CI main->https://ci.x/run}");
        same("[![](https://img.shields.io/b.svg)](https://ci.x/run)", "{https://ci.x/run->https://ci.x/run}");
        same("[fix a[i] bug](https://x.com/1)", "{fix a[i] bug->https://x.com/1}");
        same("[[RFC] plan](https://x.com/1)", "{[RFC] plan->https://x.com/1}");
        same("(![Shot](https://x.com/a.png))", "({Shot->https://x.com/a.png})");
        same("[a [b](https://x.com/1)", "[a {b->https://x.com/1}");
        same("[a] b](https://x.com/1)", "[a] b]({https://x.com/1->https://x.com/1})");

        // Code and bold
        same("Run `http://server3/add-phone` now", "Run {http://server3/add-phone->http://server3/add-phone} now");
        check(has("`http://server3/a`", RichText.Kind.CODE_INLINE, "http://server3/a"), "an address in code still looks like code");
        same("`curl -s http://server3:3005/api`", "curl -s {http://server3:3005/api->http://server3:3005/api}");
        same("**https://example.com/a**", "{https://example.com/a->https://example.com/a}");
        same("**New: [guide](https://example.com/a)** and `**x**`", "New: {guide->https://example.com/a} and **x**");
        check(has("**New: [guide](https://example.com/a)**", RichText.Kind.BOLD, "New: guide"), "bold with a link");
        RichText order = RoomText.parse("**`https://example.com`**");
        check(order.runs.size() == 3 && order.runs.get(0).kind == RichText.Kind.BOLD && order.runs.get(1).kind == RichText.Kind.CODE_INLINE
                && order.runs.get(2).kind == RichText.Kind.LINK, "the link is drawn last: " + order.runs);
        check(RoomText.parse("***both*** and ``a ` b``").text.equals("both and a ` b"), "longer marks");
        for (String s : new String[]{"2 * 3 ** 4", "a ** b ** c", "**", "****", "`", "``", "**open", "`open", "**two\nlines**", "`two\nlines`",
                "* one\n* two\n  * three\n\n1. four", "******", "a ``` b", "```", "x\n```js", "Use ``` to fence\nand so on", "@anna: _x_ # y > z",
                "def f(**kwargs): return g(**kwargs)", "src/**/*.java and tests/**/*.java", "x**2 + y**2", "f(**a,**b)", "rm 'a/**' 'b/**'", "f(*a, **b) f(*a, **b)",
                "a ```b``", "``a`"}) {
            check(RoomText.parse(s).text.equals(s), "kept as written: " + s + " -> " + RoomText.parse(s).text);
        }
        check(has("**Rooms**in (**now**), **yes**/**no**: **a**.", RichText.Kind.BOLD, "Rooms") && RoomText.parse("**Rooms**in (**now**), **yes**/**no**: **a**.").text
                .equals("Roomsin (now), yes/no: a."), "bold at the edges of words");
        check(RoomText.parse("\u8BF7**\u6CE8\u610F\uFF1A**\u8FD9\u91CC").text.equals("\u8BF7\u6CE8\u610F\uFF1A\u8FD9\u91CC"), "bold in Chinese");
        check(has("**Use f(**kwargs)** now", RichText.Kind.BOLD, "Use f(**kwargs)"), "code in bold");

        // Code blocks
        String block = "Do:\n```sh\ncurl http://server3/x\n  **a** `b` [c](https://d.com)\n```\nDone `x`.";
        check(RoomText.parse(block).text.equals("Do:\nsh\ncurl http://server3/x\n  **a** `b` [c](https://d.com)\nDone x."), RoomText.parse(block).text);
        check(has(block, RichText.Kind.CODE_BLOCK, "curl http://server3/x\n  **a** `b` [c](https://d.com)") && has(block, RichText.Kind.LABEL, "sh")
                && has(block, RichText.Kind.LINK, "http://server3/x") && has(block, RichText.Kind.CODE_INLINE, "x"), "block");
        check(RoomText.parse("1. a\n   ```\n   b\n   ```\n2. c").text.equals("1. a\n   b\n2. c"), "block in a list");
        check(RoomText.parse("a ```b``` c\nd").text.equals("a b c\nd"), "one line, nothing lost");
        check(RoomText.parse("a\n```\nb\nc").text.equals("a\nb\nc"), "a block that never ends");
        check(RoomText.parse("````\n```\nx\n```\n````\ny").text.equals("```\nx\n```\ny"), "a block in a block");
        check(RoomText.parse("Use ``` to fence\n```js\nx\n```").text.equals("Use ``` to fence\njs\nx"), "three marks in a sentence");
        check(RoomText.parse("").text.isEmpty(), "empty");

        // Whatever comes in: runs inside the text, addresses only http and https, and no letter lost
        String[] bits = {"`", "``", "```", "**", "*", "[", "]", "(", ")", "](", "![", "http://", "https://a.b/c", "h", ":", "://", "intent:", "\n", " ", "x", "<", ">", "\"", ".", "\uD83D", "\u0130", "_", ",", "//"};
        Random random = new Random(7);
        for (int n = 0; n < 200_000; n++) {
            StringBuilder b = new StringBuilder();
            for (int k = random.nextInt(16); k >= 0; k--) b.append(bits[random.nextInt(bits.length)]);
            RichText r = RoomText.parse(b.toString());
            boolean named = false;   // its address is under the text
            for (RichText.Run run : r.runs) {
                named |= run.kind == RichText.Kind.LINK && !r.text.substring(run.start, run.end).equals(run.url);
                if (run.start < 0 || run.start >= run.end || run.end > r.text.length()) throw new AssertionError(run + " in " + b);
                if (run.kind == RichText.Kind.LINK ? !run.url.matches("https?://[^\\s]+") : run.url != null) throw new AssertionError(run.url + " in " + b);
            }
            if (!named && count(b, 'x') != count(r.text, 'x')) throw new AssertionError("lost: " + b + " -> " + r.text);
        }
        // Huge ones: a slow step would take minutes
        for (String s : new String[]{"`", "*", "**", "**a", "**a **", "[", "[a](", "[a](http://a", "[a](http://a \"", "(", "http://", "http://a(", "http://a", "http://a ", "http://a,", "https://a.b ", "intent:",
                "``` ", "```\n", "``` a\n", "a ``` a\n", "`a", "`\n", "**`** ", "`a``b```c", "![", "://", "h", ":", "<", "http://a[", "http://[", "(**", "**a(", "***a **b", "[b.com](https://a.com) ", "[a[", "]", "'http://a", "```a\nb``` ", "[a](x) ", "**a** `b` ", " ", "\n", "  \n"}) {
            quick(s.trim(), repeat(s, 400_000), args.length > 0);
        }
        for (char mark : new char[]{'`', '*', '[', '('}) for (String before : new String[]{"", "x ", "\n", "x\n"}) for (String behind : new String[]{"a", "a\n", "a b\n"}) {
            String big = falling(before, mark, behind, 400_000);
            quick("falling " + (before + mark + behind).replace("\n", "/"), big, args.length > 0);
            quick("twice falling " + (before + mark + behind).replace("\n", "/"), falling(before, mark, behind, 200_000) + "\n" + falling(before, mark, behind, 200_000), args.length > 0);
        }
        quick("a fence of 100,000", repeat("`", 100_000) + "\n" + repeat("`", 99_999) + "a" + repeat("`", 99_999) + "a" + repeat("`", 100_000), args.length > 0);
        quick("links in links", repeat("[", 200_000) + repeat("a.com](https://b.com)", 200_000), args.length > 0);
        quick("pictures in pictures", repeat("![", 200_000) + repeat("](https://b.com)", 200_000), args.length > 0);
        String address = "https://a.b/" + repeat("c", 5000);
        bare("", address, "");
        same("https://a.b/" + repeat("c", 9000), "https://a.b/" + repeat("c", 9000));
        System.out.println("RoomTextTest ok: " + passed);
    }

    private static int count(CharSequence s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++;
        return n;
    }
}
