package com.thinkoff.tensorfold;

/** A save_note quoted inside a code block is text; a real call after it still runs. */
public final class AgentToolsParseTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }
    public static void main(String[] args) {
        String ex = "Example only:\n```xml\n<function=save_note>\n<parameter=text>\nmilk\n</parameter>\n</function>\n```\nThat is the format.";
        AgentTools.Parsed p = AgentTools.parse(ex);
        check(p.calls.isEmpty(), "example parsed as a call");
        check(p.text.contains("That is the format."), "text after example: " + p.text);
        check(AgentTools.visible(ex).contains("That is the format."), "visible cut at example");

        String both = ex + "\n<function=save_note>\n<parameter=text>\neggs\n</parameter>\n</function>";
        AgentTools.Parsed q = AgentTools.parse(both);
        check(q.calls.size() == 1, "calls " + q.calls.size());
        check("eggs".equals(q.calls.get(0).args.get("text")), "arg " + q.calls.get(0).args);
        check(!AgentTools.visible(both).contains("eggs"), "real call shown");
        String tilde = "Example:\n~~~xml\n<function=save_note>\n<parameter=text>\nmilk\n</parameter>\n</function>\n~~~\nDone.";
        check(AgentTools.parse(tilde).calls.isEmpty(), "~~~ example parsed as a call");
        String plain = "The format looks like <function=save_note><parameter=text>milk</parameter></function> and that is all.";
        AgentTools.Parsed r = AgentTools.parse(plain);
        check(r.calls.isEmpty(), "unfenced example parsed as a call");
        check(r.text.contains("and that is all."), "unfenced text " + r.text);
        String real = "Sure.\n<function=set_timer>\n<parameter=minutes>\n10\n</parameter>\n</function>\n</tool_call>";
        AgentTools.Parsed t = AgentTools.parse(real);
        check(t.calls.size() == 1 && t.text.equals("Sure."), "real call " + t.calls.size() + " " + t.text);
        String nested = "<function=tool_call>\n<function=open_app>\n<parameter=name>\nSettings\n</parameter>\n</function>\n</tool_call>";
        AgentTools.Parsed w = AgentTools.parse(nested);
        check(w.calls.size() == 1 && w.calls.get(0).name.equals("open_app") && "Settings".equals(w.calls.get(0).args.get("name")), "wrapped call");
        String two = "Okay.\n<function=set_timer><parameter=minutes>5</parameter></function>\n<function=save_note><parameter=text>x</parameter></function>";
        check(AgentTools.parse(two).calls.size() == 2, "two trailing calls");
        String endInline = "To save one, write <function=save_note><parameter=text>milk</parameter></function>";
        check(AgentTools.parse(endInline).calls.isEmpty(), "inline example at the end parsed as a call");
        String endTick = "Write this:\n`<function=save_note><parameter=text>milk</parameter></function>`";
        check(AgentTools.parse(endTick).calls.isEmpty(), "inline-code example at the end parsed as a call");
        String endLead = "For example:\n<function=save_note>\n<parameter=text>\nmilk\n</parameter>\n</function>";
        AgentTools.Parsed u = AgentTools.parse(endLead);
        check(u.calls.isEmpty(), "example after a lead-in parsed as a call");
        check(u.text.contains("milk"), "example text kept " + u.text);
        String wrapped = "Saving it.\n\n<tool_call>\n<function=save_note>\n<parameter=text>\neggs\n</parameter>\n</function>\n</tool_call>";
        check(AgentTools.parse(wrapped).calls.size() == 1, "wrapped real call");
        check(AgentTools.parse("<function=save_note><parameter=text>x</parameter></function>").calls.size() == 1, "call alone");
        String colon = "The note command looks like this: <function=save_note><parameter=text>milk</parameter></function>";
        check(AgentTools.parse(colon).calls.isEmpty(), "example after a colon parsed as a call");
        AgentTools.Parsed sure = AgentTools.parse("Sure! function=set_alarm>\n<parameter=time>\n07:30\n</parameter>\n</function>");
        check(sure.calls.size() == 1 && sure.text.equals("Sure!"), "call after a finished sentence " + sure.calls.size());
        // Loose arguments (Fold8, 18 Dec 2026): no closing tag, JSON, or unreadable (kept as _raw).
        AgentTools.Parsed open = AgentTools.parse("<function=tap>\n<parameter=id>\n12\n</function>");
        check(open.calls.size() == 1 && "12".equals(open.calls.get(0).args.get("id")), "param without closing tag " + (open.calls.isEmpty() ? "none" : open.calls.get(0).args));
        AgentTools.Parsed js = AgentTools.parse("<function=tap>{\"id\": 7}</function>");
        check("7".equals(js.calls.get(0).args.get("id")), "json number " + js.calls.get(0).args);
        AgentTools.Parsed js2 = AgentTools.parse("<function=open_app>{\"name\": \"Clock\"}</function>");
        check("Clock".equals(js2.calls.get(0).args.get("name")), "json string " + js2.calls.get(0).args);
        AgentTools.Parsed odd = AgentTools.parse("<function=tap>\nthe Stopwatch tab\n</function>");
        check("the Stopwatch tab".equals(odd.calls.get(0).args.get("_raw")), "raw kept " + odd.calls.get(0).args);
        AgentTools.Parsed none = AgentTools.parse("<function=read_screen>\n</function>");
        check(none.calls.get(0).args.isEmpty(), "no args stays empty " + none.calls.get(0).args);
        AgentTools.Parsed strict = AgentTools.parse("<function=type>\n<parameter=id>\n3\n</parameter>\n<parameter=text>\na < b\n</parameter>\n</function>");
        check("a < b".equals(strict.calls.get(0).args.get("text")), "strict form unchanged " + strict.calls.get(0).args);
        AgentTools.Parsed noEnd = AgentTools.parse("<tool_call>\n<function=read_screen>\n</tool_call>");
        check(noEnd.calls.size() == 1 && noEnd.calls.get(0).name.equals("read_screen") && noEnd.calls.get(0).args.isEmpty(), "call without </function> " + noEnd.calls.size());
        AgentTools.Parsed cutOff = AgentTools.parse("<function=tap>\n<parameter=id>\n5\n</parameter>");
        check(cutOff.calls.size() == 1 && "5".equals(cutOff.calls.get(0).args.get("id")), "call cut at the end " + cutOff.calls.size());
        AgentTools.Parsed pair = AgentTools.parse("<function=read_screen>\n</function>\n<function=tap>\n[2]\n</tool_call>");
        check(pair.calls.size() == 2 && "[2]".equals(pair.calls.get(1).args.get("_raw")), "two calls, second without </function> " + pair.calls.size());
        AgentTools.Parsed nameValue = AgentTools.parse("I need to open the Calculator app first. <tool_call> open_app: Calculator </tool_call>");
        check(nameValue.calls.size() == 1 && nameValue.calls.get(0).name.equals("open_app") && "Calculator".equals(nameValue.calls.get(0).args.get("_raw"))
                && nameValue.text.equals("I need to open the Calculator app first."), "name: value call " + nameValue.calls.size() + " " + nameValue.text);
        AgentTools.Parsed plainNoArg = AgentTools.parse("<tool_call>\nread_screen\n</tool_call>");
        check(plainNoArg.calls.size() == 1 && plainNoArg.calls.get(0).args.isEmpty(), "bare name call " + plainNoArg.calls.size());
        AgentTools.Parsed mixed = AgentTools.parse("<tool_call>\n<function=tap>\n<parameter=id>\n3\n</parameter>\n</function>\n</tool_call>");
        check(mixed.calls.size() == 1 && "3".equals(mixed.calls.get(0).args.get("id")), "normal call not doubled " + mixed.calls.size());
        AgentTools.Parsed eqCall = AgentTools.parse("<tool_call> =open_app <parameter=name> Calculator </parameter> </function>");
        check(eqCall.calls.size() == 1 && eqCall.calls.get(0).name.equals("open_app") && "Calculator".equals(eqCall.calls.get(0).args.get("name")), "=name call " + eqCall.calls.size());
        // Qwen's JSON call form (the Duo's "code output", 20 Dec 2026).
        AgentTools.Parsed jc = AgentTools.parse("{\"name\": \"gmail_search\", \"arguments\": {\"query\": \"is:unread\"}}");
        check(jc.calls.size() == 1 && jc.calls.get(0).name.equals("gmail_search") && "is:unread".equals(jc.calls.get(0).args.get("query")) && jc.text.isEmpty(), "json call alone");
        AgentTools.Parsed jt = AgentTools.parse("Let me look.\n<tool_call>\n{\"name\": \"set_timer\", \"arguments\": {\"minutes\": 10}}\n</tool_call>");
        check(jt.calls.size() == 1 && "10".equals(jt.calls.get(0).args.get("minutes")) && jt.text.equals("Let me look."), "json call in tags " + jt.calls.size() + " " + jt.text);
        AgentTools.Parsed jf = AgentTools.parse("```json\n{\"name\": \"drive_search\", \"parameters\": {\"query\": \"budget\"}}\n```");
        check(jf.calls.size() == 1 && jf.calls.get(0).name.equals("drive_search"), "json call in a fence");
        check(AgentTools.parse("Here is the format: {\"name\": \"gmail_search\", \"arguments\": {}}").calls.isEmpty(), "json after prose is text");
        check(AgentTools.parse("{\"name\": \"Anna\", \"age\": 3}").calls.isEmpty(), "plain json answer is text");
        // The tool's name as a tag: exactly what the Duo showed as text on 20 Dec 2026.
        AgentTools.Parsed duo = AgentTools.parse("<gmail_search>\n<query>\nor seed\n</query>\n</tool>");
        check(duo.calls.size() == 1 && duo.calls.get(0).name.equals("gmail_search") && "or seed".equals(duo.calls.get(0).args.get("query")) && duo.text.isEmpty(), "name-tag call " + duo.calls.size());
        AgentTools.Parsed nt = AgentTools.parse("Looking.\n<tool_call>\n<calendar_read>\n<id>abc</id>\n</calendar_read>\n</tool_call>");
        check(nt.calls.size() == 1 && "abc".equals(nt.calls.get(0).args.get("id")) && nt.text.equals("Looking."), "name-tag call in tags " + nt.calls.size() + " " + nt.text);
        check(AgentTools.parse("<b>bold</b> and <query>x</query>").calls.isEmpty(), "other tags are text");
        check(AgentTools.parse("<gmail_search><query>x</query></gmail_search> is how I would search.").calls.isEmpty(), "name-tag with prose after is text");
        for (String claim : new String[]{"The search for flight in Gmail returned no results.", "The search for flight in Slack returned no results.",
                "I searched your inbox and found nothing about a flight.", "There are no messages about that in Slack.",
                "I couldn't find a flight in your Gmail.", "I found 3 emails about your flight."})
            if (!AgentTools.claimsLookup(claim)) throw new AssertionError("lookup claim missed: " + claim);
        for (String notClaim : new String[]{"I can search your Gmail for the flight. Should I?", "Your flight leaves at 9:40 from Berlin.",
                "Yes, you can code on the flight with no internet.", "Connect Slack in Settings first."})
            if (AgentTools.claimsLookup(notClaim)) throw new AssertionError("lookup claim wrongly seen: " + notClaim);
        System.out.println("AgentToolsParseTest ok");
        String openTail = "<tool_call>\n<function=slack_send>\n<parameter=channel>\n#team\n</parameter>\n<parameter=text>\nHeads up, I have a flight LF402 to Vienna on Tuesday 22 December. I'll be away that afternoon.\n</tool_call>";
        AgentTools.Parsed o = AgentTools.parse(openTail);
        check(o.calls.size() == 1 && "slack_send".equals(o.calls.get(0).name), "open tail call " + o.calls.size());
        check("#team".equals(o.calls.get(0).args.get("channel")), "open tail channel " + o.calls.get(0).args);
        check("Heads up, I have a flight LF402 to Vienna on Tuesday 22 December. I'll be away that afternoon.".equals(o.calls.get(0).args.get("text")), "open tail text " + o.calls.get(0).args);
    }
}
