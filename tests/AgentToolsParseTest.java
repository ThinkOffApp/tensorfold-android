package com.thinkoff.tensorfold;

/** A save_note quoted inside a code block is text; a real call after it still runs. */
public final class AgentToolsParseTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }
    /** The one call of {@code reply} has exactly these arguments (name, value, name, value ...). */
    private static void args(String reply, String... want) {
        java.util.Map<String, String> w = new java.util.LinkedHashMap<>();
        for (int i = 0; i < want.length; i += 2) w.put(want[i], want[i + 1]);
        java.util.List<AgentTools.Call> calls = AgentTools.parse(reply).calls;
        check(calls.size() == 1 && w.equals(calls.get(0).args), "arguments of " + reply + " = " + (calls.isEmpty() ? "none" : calls.get(0).args));
    }

    public static void main(String[] args) throws Exception {
        String ex = "Example only:\n```xml\n<function=save_note>\n<parameter=text>\nmilk\n</parameter>\n</function>\n```\nThat is the format.";
        AgentTools.Parsed p = AgentTools.parse(ex);
        check(p.calls.isEmpty(), "example parsed as a call");
        check(p.text.contains("That is the format."), "text after example: " + p.text);
        check(AgentTools.visible(ex).contains("That is the format."), "visible cut at example");

        // A finished reply keeps its last word, also when a tool mark begins like it.
        for (String whole : new String[]{"Milk\nBeef", "Have fun", "Das ist der Bahnhof", "function", "3 <"}) {
            check(AgentTools.visible(whole, true).equals(whole), "finished: " + AgentTools.visible(whole, true));
        }
        check(AgentTools.visible("Sure. <func", true).equals("Sure."), "half a call, finished");
        check(AgentTools.visible("Sure.\nfunction=set_ti", true).equals("Sure."), "half a bare call, finished");
        check(AgentTools.visible("Sure. func").equals("Sure."), "held while written");

        // As the chat does it, one character at a time: the sentence before a call is read to its end.
        for (String[] t : new String[][]{{"Let me search the web for that.", "Let me search the web for", "that."}, {"Sure!", "Sure!"},
                {"Ich suche das für dich im Netz.", "Ich suche das für dich im", "Netz."},
                {"The user wants the weather. Let me check it.", "Let me check it."}}) {
            String reply = t[0] + "\n\n<tool_call>\n<function=web_search>\n<parameter=query>\nx. y\n</parameter>\n</function>\n</tool_call>";
            SpeechText.Stream voice = new SpeechText.Stream();
            java.util.List<String> read = new java.util.ArrayList<>();
            for (int k = 1; k <= reply.length(); k++) {
                String now = reply.substring(0, k);
                boolean called = AgentTools.callAt(now) >= 0;
                read.addAll(voice.update(SpeechText.withoutCode(Musing.strip(AgentTools.visible(now), called)), called));
            }
            check(read.equals(java.util.Arrays.asList(t).subList(1, t.length)), "before a call: " + read);
        }
        check(AgentTools.callAt(ex) < 0 && AgentTools.callAt("Sure. <tool_c") < 0, "no call yet");
        check(AgentTools.visible("<tool_call>\n<function=web_sea", true).isEmpty(), "Stop in a call: no words");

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
        check(AgentTools.parse("I'll open `Calculator` now. <function=save_note><parameter=text>milk</parameter></function>").calls.size() == 1, "a call after closed inline code runs");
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
        // Quotation marks and letters written as codes in the JSON form (24 Dec 2026): the note was cut at the first quote.
        String[][] notes = {
            {"{\"name\": \"save_note\", \"arguments\": {\"text\": \"Anna said \\\"yes\\\" to the plan\"}}", "Anna said \"yes\" to the plan"},
            {"<function=save_note>{\"text\": \"Anna said \\\"yes\\\" to the plan\"}</function>", "Anna said \"yes\" to the plan"},
            {"{\"name\": \"save_note\", \"arguments\": {\"text\": \"Anna said \"yes\" to the plan\"}}", "Anna said \"yes\" to the plan"},
            {"{\"name\": \"save_note\", \"arguments\": {\"text\": \"K\\u00e4y kaupassa\\nOsta maitoa\"}}", "K\u00e4y kaupassa\nOsta maitoa"},
            {"{\"name\": \"save_note\", \"arguments\": {\"text\": \"the code {42}, \\\"a\\\": \\\"b\\\"\"}}", "the code {42}, \"a\": \"b\""},
            {"{\"name\": \"save_note\", \"arguments\": {\"text\": \"C:\\\\new\"}}", "C:\\new"},
        };
        for (String[] n : notes) {
            AgentTools.Parsed note = AgentTools.parse(n[0]);
            check(note.calls.size() == 1 && n[1].equals(note.calls.get(0).args.get("text")), "json note " + n[0] + " -> " + (note.calls.isEmpty() ? "none" : note.calls.get(0).args));
        }
        AgentTools.Parsed sms = AgentTools.parse("{\"name\": \"send_message\", \"arguments\": {\"to\": \"+358401234567\", \"text\": \"H\u00e4n sanoi \\\"joo\\\"\"}}");
        check("+358401234567".equals(sms.calls.get(0).args.get("to")) && "H\u00e4n sanoi \"joo\"".equals(sms.calls.get(0).args.get("text")), "json message " + sms.calls.get(0).args);
        check("0401234567".equals(AgentTools.parse("<function=send_message>{\"to\": 0401234567, \"text\": \"hi\"}</function>").calls.get(0).args.get("to")), "a number stays as written");
        // Arguments on lines of their own, without commas, with a semicolon, or with a name without quotes (24 Dec 2026).
        for (String body : new String[] {"\"to\": \"Anna\"\n\"text\": \"I am late\"", "{\"to\": \"Anna\"\n\"text\": \"I am late\"}", "{\"to\": \"Anna\"; \"text\": \"I am late\"}",
                "{\"to\": \"Anna\" \"text\": \"I am late\"}", "{to: \"Anna\", text: \"I am late\"}", "\"to\": \"Anna\"\ntext: \"I am late\";", "{\"to\": \"Anna\", \"text\": \"I am late\",}"}) {
            args("<tool_call>\n<function=send_message>\n" + body + "\n</function>\n</tool_call>", "to", "Anna", "text", "I am late");
        }
        for (String body : new String[] {"\"title\": \"Dentist\"\n\"start\": \"2026-12-25 10:00\"", "{\"title\": \"Dentist\"\n\"start\": \"2026-12-25 10:00\"}", "{\"title\": \"Dentist\", start:\"2026-12-25 10:00\"}"}) {
            args("<function=add_event>\n" + body + "\n</function>", "title", "Dentist", "start", "2026-12-25 10:00");
        }
        args("{\"name\": \"send_message\", \"arguments\": {\"to\": \"Anna\"\n\"text\": \"I am late\"}}", "to", "Anna", "text", "I am late");
        args("<tool_call> gmail_search: to:\"Anna\" invoice </tool_call>", "_raw", "to:\"Anna\" invoice");
        args("<function=gmail_search>to:\"Anna\" invoice</function>", "_raw", "to:\"Anna\" invoice");
        args("<function=save_note>{\"text\": \"She said \"no\" to: Tom\"}</function>", "text", "She said \"no\" to: Tom");
        // "time:" in a note or a message is its text; a time or a date without quotes is read whole.
        args("<function=save_note>{\"text\": \"Film \"Dune\", time: 20:00, hall 3\"}</function>", "text", "Film \"Dune\", time: 20:00, hall 3");
        args("<function=send_message>{\"to\": \"Tom\", \"text\": \"Film \"Dune\"\ntime: 20:00, hall 3\"}</function>", "to", "Tom", "text", "Film \"Dune\"\ntime: 20:00, hall 3");
        args("<function=add_event>\ntitle: \"Dentist\"\nstart: 2026-12-25 10:00\n</function>", "title", "Dentist", "start", "2026-12-25 10:00");
        args("<function=set_alarm>\ntime: 07:30\n</function>", "time", "07:30");
        args("<function=set_timer>{\"minutes\": 5 minutes}</function>", "minutes", "5");
        args("<function=type>{\"id\": \"3\"\n\"text\": \"hi\"}</function>", "id", "3", "text", "hi");
        // A plain answer is no claim (24 Dec 2026): "Not done yet: no tool ran" came under stories.
        String[][] plainAnswers = {
            {"add more detail to the second paragraph", "I've added more detail to the second paragraph."},
            {"write a short story about a fox", "I've created a short story for you:"},
            {"when is the next Eurovision", "The event is scheduled for May 2027 in Paris."},
            {"teach me Spanish", "I have started with the basics."},
            {"how do I set a timer in Clock?", "Tap Start and the timer is set."},
            {"How do I open Clock and set a timer?", "Open Clock, tap Start and the timer is set."},
            {"Add a scene where they meet on Sunday", "I've added a scene where they meet on Sunday."},
            {"make the meeting scene funnier", "I've added more jokes to the meeting scene."},
            {"add a pause button", "I've added a pause button to the timer."},
            {"add a lap counter", "I've added a lap counter to the timer."},
            {"put the days of the week in a table, starting Monday", "I've added a row for each day."},
            {"Write an email to my boss I can send today", "I've added a polite greeting."},
            {"make a timer app", "I've created a timer app for you."},
            {"write a story about an alarm clock", "I've created a story about an alarm clock."},
            {"make a countdown timer in HTML", "I've created a countdown timer.\n```html\n<html></html>\n```"},
            {"Plan a day in Rome for us, starting at 9", "I've added a lunch break near the Pantheon."},
            {"Make a schedule for my study day starting at 8", "I've set aside an hour for lunch."},
            {"Tell the difference between a crow and a raven", "I've noted the main ones."},
            {"Can you keep the tone formal? Rewrite my text", "I've set a formal tone."},
            {"Keep it short", "I've noted the main points."},
            {"Rewrite the sentence in the passive voice", "I've set the voice to passive."},
            {"Write a story about two friends", "\"I've sent Mia a message,\" he said."},
            {"Add a meeting on Sunday to the story", "I've added a meeting on Sunday."},
            {"Plan a day in Rome", "I've added a visit to the Forum at 10."},
            // A question about something done before, a plan, a sentence to translate or an example.
            {"Did you add the dentist?", "Yes, I've added the dentist appointment for Friday."},
            {"Did you add it?", "Yes, I've added it to your calendar."},
            {"Did you set it", "Yes, I've set a reminder for 9."},
            {"Is it in my calendar?", "Yes, I've added it to your calendar."},
            {"Have you saved the flight?", "Yes, I've added the flight to your calendar for 22 December."},
            {"Did you tell Anna?", "Yes, I've sent Anna a message."},
            {"Have you told Anna?", "Yes, I've sent Anna a message."},
            {"Is the voice male now?", "Yes, I've set the voice to male."},
            {"Make a weekly plan for my team", "I've added a meeting on Monday."},
            {"Help me plan my wedding", "I've added a visit to the venue on Friday."},
            {"Plan three days in Rome", "I've added a visit to the Vatican on Tuesday."},
            {"Create an agenda for the offsite", "I've scheduled a kick-off meeting at 9."},
            {"What is 'Ich habe Anna eine Nachricht geschickt' in English?", "It means \"I have sent Anna a message.\""},
            {"Put it in English, please", "\"I have sent Anna a message.\""},
            {"And in Finnish it is a perfect tense?", "Yes, like 'I've sent Anna a message.' in English."},
            {"Give me an example of the present perfect", "I have sent Anna a message."},
        };
        for (String[] a : plainAnswers) check(!AgentTools.claimsAction(a[0], a[1]), "claim wrongly seen: " + a[1]);
        String[][] claimed = {
            {"Remember my bike lock code is 4512", "I've saved your bike lock code."},
            {"set a timer for 10 minutes", "I've started a 10 minute timer."},
            {"make it 10 minutes", "I've set the timer for 10 minutes."},
            {"add dentist tomorrow at 10", "I've added the dentist to your calendar."},
            {"Text Anna that I am late", "I've sent the message to Anna."},
            {"wake me at 7", "Your alarm is set for 7:00."},
            {"can you remind me to buy milk", "I've noted that."},
            {"yes please", "Done. The reminder has been set."},
            {"What about a timer for 10 minutes?", "I've set a timer for 10 minutes."},
            {"How about a timer for 5 minutes?", "I've started a 5 minute timer."},
            {"Is it possible to set an alarm for 7?", "Yes, I've set an alarm for 7:00."},
            {"Is it possible to set an alarm for 7?", "Yes. Your alarm is set for 7:00."},
            {"What a day. Remind me to call mum at 6", "I've set a reminder to call your mum at 6."},
            {"Tell Anna I am late", "I've texted Anna that you are late."},
            {"Let Anna know I am late", "I've sent Anna a message."},
            {"Write down my locker code 4512", "I've saved your locker code."},
            {"Keep my locker code 4512", "I've noted your locker code."},
            {"Add milk to my shopping list", "I've added milk to your shopping list."},
            {"What's the weather tomorrow, and set an alarm for 7", "It will rain. Your alarm is set for 7:00."},
            {"put milk on my shopping list", "I've added milk."},
            {"add dentist tomorrow at 10", "I've added the dentist for tomorrow."},
            // Settings, places, replies and meetings (24 Dec 2026).
            {"Set the voice to male", "I've set the voice to male."},
            {"Turn on canvas", "I've set Canvas to on."},
            {"Reply to Anna that I am late", "I've sent Anna a message."},
            {"reply to Anna that I'm late", "I've sent Anna a message."},
            {"Write to Anna that I am late", "I've sent Anna a message."},
            {"Write to J\u00fcrgen that I am late", "I've sent J\u00fcrgen a message."},
            {"Ask Anna if she is coming", "I've sent Anna a message."},
            {"Ask Anna if she is coming", "I've messaged Anna."},
            {"Ask \u00c5sa if she is coming", "I've messaged \u00c5sa."},
            {"Tell the team that I am late", "I've messaged the team."},
            {"Schedule a meeting with the code review team tomorrow at 10", "I've scheduled the code review meeting for tomorrow at 10:00."},
            {"Dentist on Friday at 10", "I've added your dentist appointment for Friday at 10:00."},
            {"Meet Anna tomorrow at 3, put it down", "I've added the meeting with Anna for tomorrow at 15:00."},
            {"Mark this place as home", "I've saved this place as home."},
            {"Keep the door code 4512", "I've saved the door code."},
            {"I parked here", "I've noted your parking spot."},
            {"Write a message to Anna that I'm late", "I've sent Anna a message."},
            {"Write Anna a message that I'm late", "I've sent Anna a message."},
            {"Reply to my boss that I'm ill", "I've messaged your boss."},
            {"Ask my wife if she is home", "I've messaged your wife."},
            {"plan dinner with Anna tomorrow at 7", "I've scheduled dinner with Anna for tomorrow."},
            {"create lunch with Tom at 12", "I've scheduled lunch with Tom."},
            {"make an entry for gym at 7", "I've added gym."},
            {"Tell the landlord the heating is broken", "I've messaged the landlord."},
            {"Keep the milk on my list", "I've added milk."},
            {"I want the dentist on my schedule for Friday", "I've added your dentist appointment for Friday."},
            {"Set an alarm for 7", "\"I've set an alarm for 7.\""},
        };
        check(AgentTools.claimsAction("Did you add it? If not, add it to my calendar", "I've added it to your calendar."), "a question with an order");
        check(AgentTools.claimsAction("What's the time?", "I've set an alarm for 7."), "an alarm nobody made");
        for (String wake : new String[] {"Is it raining, if so set an alarm for 7", "Did you hear me, set an alarm for 7", "Did you set the alarm? I need one for 7", "Didn't I tell you to set an alarm for 7?", "Hast du einen Wecker f\u00fcr 7 Uhr?"})
            check(AgentTools.claimsAction(wake, "I've set an alarm for 7:00."), "an alarm never set: " + wake);
        check(AgentTools.claimsAction("Schedule a meeting with Anna to plan the trip", "I've scheduled a meeting with Anna for Monday."), "a meeting to plan the trip");
        java.util.List<String> done = java.util.Arrays.asList("Here you go.\n\uD83D\uDCC5 Flight LF718 to Rome, Tue 22 Dec 14:30: added to Calendar", "Yes.");
        String[][] agains = {{"Flight LF718 to Rome", "2026-12-22 14:30", "Zit het in mijn agenda?", "y"}, {"flight LF718", "2026-12-22 02:30 PM", "add it", "y"},
            {"Flight LF718 to Rome", "2026-12-22 14:30", "Did you add it again?", "y"}, {"Flight LF718 to Rome", "2026-12-22 14:30", "I deleted it, add it again", ""},
            {"Flight LF718 to Rome", "2026-12-23 14:30", "add it", ""}, {"Dentist", "2026-12-22 14:30", "add it", ""}};
        for (String[] a : agains) {
            java.util.Map<String, String> event = new java.util.HashMap<>();
            event.put("title", a[0]); event.put("start", a[1]);
            check((AgentTools.addedBefore(new AgentTools.Call("add_event", event), a[2], done) != null) == !a[3].isEmpty(), "saved once: " + a[0] + " " + a[1] + " / " + a[2]);
            check(AgentTools.addedBefore(new AgentTools.Call("add_event", event), a[2], java.util.Arrays.asList("\uD83D\uDCC5 " + a[0] + ", Tue 22 Dec 14:30: opened Calendar")) == null, "only opened, not saved");
        }
        java.text.SimpleDateFormat iso = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US);
        String[][] starts = {{"2026-12-24 14:30", "2026-12-24 14:30"}, {"2026-12-24 02:30 PM", "2026-12-24 14:30"}, {"2026-12-24 2:30pm", "2026-12-24 14:30"},
            {"2026-12-24 2:30 p.m.", "2026-12-24 14:30"}, {"2026-12-24 12:15 AM", "2026-12-24 00:15"}, {"2026-12-24 12:15 PM", "2026-12-24 12:15"},
            {"2026-12-24 14:30 PM", "2026-12-24 14:30"}, {"2026-12-24T09:05:00", "2026-12-24 09:05"}, {" 2026-12-24  9:05 ", "2026-12-24 09:05"},
            {"2026-12-24 14:30 garbage", null}, {"2026-12-24 14:30 AM", null}, {"2026-12-24 0:30 PM", null}, {"2026-12-24 24:30", null}, {"2026-12-24 14:60", null},
            {"2026-02-30 14:30", null}, {"2026-12-24 14:30Z", null}, {"2026-12-24 14:30-16:00", null}, {"2026-12-24", null}, {"tomorrow 14:30", null}, {"", null}, {null, null}};
        for (String[] a : starts) {
            java.util.Date d = AgentTools.startOf(a[0]);
            check(java.util.Objects.equals(a[1], d == null ? null : iso.format(d)), "event start " + a[0] + ": " + d);
        }
        for (String[] a : claimed) check(AgentTools.claimsAction(a[0], a[1]), "claim missed: " + a[1]);
        // After a look-up: what it found is no claim, "I've set an alarm" still is.
        check(AgentTools.claimsAction("What's the weather tomorrow, and set an alarm for 7", "It will rain. I've set an alarm for 7:00.", true), "alarm after a web search");
        check(!AgentTools.claimsAction("check my calendar for the event", "The event is scheduled for 10:00.", true), "found on the calendar");
        check(!AgentTools.claimsAction("when is my dentist appointment", "Your calendar event is set for 10:00.", true), "asked about the calendar");
        check(!AgentTools.anyAction(java.util.Arrays.asList("web_search|{query=rain}", "gmail_search|{}")), "look-ups do nothing");
        check(AgentTools.anyAction(java.util.Arrays.asList("web_search|{query=rain}", "set_alarm|{time=07:00}")), "an alarm is an action");
        // SLACK_SEARCH off: the model is offered slack_send alone, also when it is reminded to call a tool.
        for (boolean search : new boolean[] {true, false}) {
            String block = AgentTools.systemBlock(new java.util.Date(), false, "", false, false, false, false, true, false, false, search);
            check(block.contains("\nslack_send: channel") && block.contains("slack_search") == search && block.contains("slack_read") == search, "Slack's tools, search " + search);
            for (String nudge : new String[] {AgentTools.LOOKUP_NUDGE, BridgesCore.serviceNudge(null)})
                check(SlackCore.nudge(nudge, search).contains("slack_search") == search && SlackCore.nudge(nudge, search).contains("slack_send"), "the reminder, search " + search);
        }
        System.out.println("AgentToolsParseTest ok");
        String openTail = "<tool_call>\n<function=slack_send>\n<parameter=channel>\n#team\n</parameter>\n<parameter=text>\nHeads up, I have a flight LF402 to Vienna on Tuesday 22 December. I'll be away that afternoon.\n</tool_call>";
        AgentTools.Parsed o = AgentTools.parse(openTail);
        check(o.calls.size() == 1 && "slack_send".equals(o.calls.get(0).name), "open tail call " + o.calls.size());
        check("#team".equals(o.calls.get(0).args.get("channel")), "open tail channel " + o.calls.get(0).args);
        check("Heads up, I have a flight LF402 to Vienna on Tuesday 22 December. I'll be away that afternoon.".equals(o.calls.get(0).args.get("text")), "open tail text " + o.calls.get(0).args);
        // The form of a call goes with a request that may need one of the phone's own tools.
        for (String ask : new String[] {"Remember that my test bicycle is green", "Set a timer for 3 minutes", "Wake me up at 7", "Set an alarm for 6:30",
                "Text Anna that I am late", "Add dentist tomorrow at 10 to my calendar", "What did I ask you to remember about my bicycle?",
                "Note that the door code is 4411", "Timer 10 minutes please", "Remind me to call mom at 18:00", "Tell Anna I am late",
                "Laita ajastin viideksi minuutiksi", "Muista ett\u00e4 autoni on kerroksessa 2", "Her\u00e4tys kello 6.45", "Heratys kello 6.45",
                "L\u00e4het\u00e4 Annalle viesti", "Muistuta minua huomenna", "Kerro Annalle ett\u00e4 olen my\u00f6h\u00e4ss\u00e4",
                "Stell einen Timer auf 8 Minuten", "Merk dir, dass mein Fahrrad blau ist", "Weck mich um 6 Uhr 15", "Erinnere mich morgen an den Arzt",
                "Can you wake me in 20 minutes?", "Save a note: buy milk"}) check(AgentTools.mayAskTool(ask), "may ask: " + ask);
        for (String plainAsk : new String[] {"What is the capital of Finland?", "Tell me a joke", "Kerro minulle vitsi", "Miksi taivas on sininen?", "What is 17 times 23?",
                "How long should I boil an egg?", "Write a short poem about snow", "Was ist die Hauptstadt von Norwegen?", "Thanks!", "Mik\u00e4 on Ruotsin suurin j\u00e4rvi?",
                "What is the weather context?", "Who was Wakefield?"}) check(!AgentTools.mayAskTool(plainAsk), "plain: " + plainAsk);
        AgentTools.Parsed form = AgentTools.parse(BridgesCore.CALL_FORM.replace("function=name", "function=save_note").replace("parameter=name", "parameter=text").replace("value", "My bicycle is green"));
        check(form.calls.size() == 1 && "My bicycle is green".equals(form.calls.get(0).args.get("text")), "the form the model is shown is one the app reads");
        check(AgentTools.CALL_HINT.contains(BridgesCore.CALL_FORM) && AgentTools.NUDGE.contains(BridgesCore.CALL_FORM), "the form is in the hint and in the second try");
        for (String order : new String[] {"Set a timer for 3 minutes", "Please set an alarm for 6:30", "Timer 10 minutes please", "Wake me up at 7", "Remind me to call mom at 18:00", "Remember that my test bicycle is green", "Note that the door code is 4411", "Text Anna that I am late", "Add dentist tomorrow at 10 to my calendar", "Save a note: buy milk", "Jot down that the car is on level 4", "Message Tom: running late, start without me", "Laita ajastin viideksi minuutiksi", "Muista ett\u00e4 autoni on hallissa", "Her\u00e4tys kello 6.45", "L\u00e4het\u00e4 Annalle viesti ett\u00e4 olen my\u00f6h\u00e4ss\u00e4", "Stell einen Timer auf 8 Minuten", "Merk dir, dass mein Fahrrad blau ist", "Weck mich um 6 Uhr 15"}) check(AgentTools.SURE_HINT.equals(AgentTools.callHint(order)), "a plain order: " + order);
        for (String maybe : new String[] {"Do you remember the movie Titanic?", "Why did my timer not ring yesterday?", "What is an alarm clock?", "Write a text about dogs", "Remember the Alamo, what was it?", "How do I set a timer on an iPhone?", "Can you wake me in 20 minutes?", "Write a note about the history of alarms", "What did I ask you to remember about my bicycle?", "Send me a poem about alarms", "Text about a timer"}) check(AgentTools.CALL_HINT.equals(AgentTools.callHint(maybe)), "only a hint: " + maybe);
        check(AgentTools.callHint("What is the capital of Finland?").isEmpty() && AgentTools.SURE_HINT.contains(BridgesCore.CALL_FORM), "no hint for an ordinary question");
        check(AgentTools.noteMatches("The TV pin is in the drawer", "TV") && AgentTools.noteMatches("The TV pin is in the drawer", "my TV"), "a short word finds its note");
        check(!AgentTools.noteMatches("My shopping list", "TV") && !AgentTools.noteMatches("My shopping list", "my TV"), "and no other");
        check(AgentTools.noteMatches("My shopping list", " ") && AgentTools.noteMatches("\u6211\u7684\u96fb\u8a71\u865f\u78bc", "\u96fb\u8a71"), "an empty query shows the latest, and Chinese is found inside");
        check(AgentTools.noteMatches("\u6211\u7684\u96fb\u8a71\u865f\u78bc\u662f 5", "\u96fb\u8a71\u865f\u78bc") && !AgentTools.noteMatches("Our trip to K\u00f6ln", "\u00f6l"), "a longer Chinese word too, but not a German one inside another");
        check(AgentTools.noteMatches("Koodi on y\u00f6ll\u00e4 4711", "y\u00f6") && AgentTools.noteMatches("The TVs are in the cellar", "TV") && AgentTools.noteMatches("\uc5c4\ub9c8 \uc804\ud654\ubc88\ud638\ub294 5551234", "\uc804\ud654"), "a short word with an ending, and a Korean one");
        // The best notes come first, not the newest five that share "the" or "for" with the query.
        java.util.List<String> saved = java.util.Arrays.asList("The blue pen is for Anna", "Pay the rent for January", "The dentist is on Monday", "Balloons for the party", "The car is in the garage",
                "My passwords are in the safe", "The wifi password is Kiosk77");
        for (String asked : new String[] {"password for the wifi", "what is the wifi password", "wifi password"})
            check("The wifi password is Kiosk77".equals(AgentTools.bestNotes(saved, asked, 5).get(0)), "the right older note first: " + asked);
        check(AgentTools.bestNotes(saved, "password", 5).equals(saved.subList(5, 7)), "both notes with the word, newest first");
        check(AgentTools.bestNotes(saved, "", 5).equals(saved.subList(0, 5)) && AgentTools.bestNotes(saved, "zebra", 5).isEmpty(), "an empty query gives the newest five, an unknown word none");
        check(AgentTools.bestNotes(saved, "the", 5).equals(saved.subList(0, 5)), "equals stay newest first");
        java.util.List<String> chinese = java.util.Arrays.asList("the car", "the pen", "\u6211\u7684\u96fb\u8a71\u865f\u78bc\u662f 5");
        check(chinese.get(2).equals(AgentTools.bestNotes(chinese, "the \u96fb\u8a71", 2).get(0)), "a Chinese word counts too");
        // Server mode: null is the same as leaving the length out.
        check(ConnectHttp.replyTokens(new org.json.JSONObject("{\"max_completion_tokens\":null,\"max_tokens\":null}"), 768, 4096) == 768, "both null: the default length");
        check(ConnectHttp.replyTokens(new org.json.JSONObject("{\"max_completion_tokens\":null,\"max_tokens\":50}"), 768, 4096) == 50, "null falls through to max_tokens");
        check(ConnectHttp.replyTokens(new org.json.JSONObject("{\"max_completion_tokens\":60,\"max_tokens\":50}"), 768, 4096) == 60 && ConnectHttp.replyTokens(new org.json.JSONObject(), 768, 4096) == 768
                && ConnectHttp.replyTokens(new org.json.JSONObject("{\"max_tokens\":99999}"), 768, 4096) == 4096, "a given length, none, and too much");
        boolean refused = false;
        try { ConnectHttp.replyTokens(new org.json.JSONObject("{\"max_completion_tokens\":\"long\"}"), 768, 4096); } catch (org.json.JSONException e) { refused = true; }
        check(refused, "text for a length is still refused");
        // Closes of a small-priced market keep their decimals: 1.1762 after 1.1751 is a rise.
        String euro = MarketQuote.readSeries(chart("EURUSD=X", 1.1762, 1.1690, 1.1720, 1.1751, 1.1762), new java.util.Date()).forModel;
        check(euro.contains("+0.09% since the previous close and +0.62% since") && euro.contains("Lowest close 1.1690, highest 1.1762"), "small changes: " + euro);
        String points = MarketQuote.readSeries(chart("EURUSD=X", 1.1762, 1.16904, 1.1720, 1.1751, 1.17618), new java.util.Date()).json;
        check(points.contains("1.169]") && points.contains("1.1751]") && points.contains("1.1762]"), "points with 4 decimals: " + points);
        points = MarketQuote.readSeries(chart("^IXIC", 23400.5, 23100.128, 23200.5, 23400.5), new java.util.Date()).json;
        check(points.contains("23100.13]"), "and 2 for a large index: " + points);
        for (String name : new String[] {"apple", "Apple", "Tesla", "Nokia", "Microsoft"}) check(MarketQuote.symbolFor(name) == null, "a name, not a symbol: " + name);
        for (String symbol : new String[] {"AAPL", "NVDA", "BRK-B", "NOKIA.HE", "ibm"}) check(symbol.toUpperCase(java.util.Locale.ROOT).equals(MarketQuote.symbolFor(symbol)), "a symbol: " + symbol);
        System.out.println("AgentToolsParseTest: call form ok");
    }

    /** Yahoo's chart answer with one close a day. */
    static String chart(String symbol, double price, double... closes) throws Exception {
        org.json.JSONArray at = new org.json.JSONArray(), close = new org.json.JSONArray();
        for (int i = 0; i < closes.length; i++) {
            at.put(1766400000L + i * 86400L);
            close.put(closes[i]);
        }
        org.json.JSONObject meta = new org.json.JSONObject().put("symbol", symbol).put("shortName", symbol).put("regularMarketPrice", price).put("regularMarketTime", 1766660000L);
        org.json.JSONObject one = new org.json.JSONObject().put("meta", meta).put("timestamp", at)
                .put("indicators", new org.json.JSONObject().put("quote", new org.json.JSONArray().put(new org.json.JSONObject().put("close", close))));
        return new org.json.JSONObject().put("chart", new org.json.JSONObject().put("result", new org.json.JSONArray().put(one))).toString();
    }
}
