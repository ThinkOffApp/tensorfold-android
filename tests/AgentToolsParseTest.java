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
        System.out.println("AgentToolsParseTest ok");
    }
}
