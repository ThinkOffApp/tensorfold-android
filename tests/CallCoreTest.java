package com.thinkoff.tensorfold;

import java.util.Arrays;
import java.util.List;

public final class CallCoreTest {
    private static int checks = 0;

    private static void check(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    private static CallCore.Entry e(String id, String name, String number, String kind) {
        return new CallCore.Entry(id, name, "", number, kind, false);
    }

    // Made-up people and numbers.
    private static final List<CallCore.Entry> BOOK = Arrays.asList(
            e("1", "Margit Laine", "+358 40 111 2233", "mobile"),
            e("2", "Markus Testinen", "040 5556677", "mobile"), e("2", "Markus Testinen", "+49 30 5550001", "work"),
            e("3", "Matti Virtanen", "0401234567", "mobile"), e("4", "Matti Korhonen", "0407654321", "mobile"),
            e("5", "J\u00f6rg M\u00fcller", "+49 170 5550002", ""),
            new CallCore.Entry("6", "\u00c4iti", "Mom", "0405550003", "mobile", false),
            e("7", "Anna Berg", "0405550004", "mobile"), e("8", "Anna Berg", "0405550005", "home"),
            e("9", "Pekka Pouta", "0405550006", "home"), e("9", "Pekka Pouta", "0405550007", "work"),
            e("10", "Liisa Laakso", "+358405550008", "mobile"), e("11", "Liisa Laakso", "040 555 0008", ""),
            new CallCore.Entry("12", "Olli Oksanen", "", "0405550009", "mobile", false), new CallCore.Entry("12", "Olli Oksanen", "", "0405550010", "mobile", true),
            e("13", "Taxi Helsinki", "0100 0700", "main"), e("14", "Eva Lind", "0405550011", "mobile"), e("15", "Eva Lind-Holm", "0405550012", "mobile"));

    private static CallCore.Found find(String line) {
        CallCore.Ask a = CallCore.asked(line);
        check(a != null, "an order: " + line);
        return CallCore.find(a, BOOK);
    }

    private static void calls(String line, String number) {
        CallCore.Found f = find(line);
        check(f.call != null && f.call.number.equals(number), line + " should call " + number + ", got "
                + (f.call == null ? f.ask.size() + " choices" : f.call.number));
    }

    private static void asks(String line, int choices) {
        CallCore.Found f = find(line);
        check(f.call == null && f.ask.size() == choices, line + ": " + (f.call != null ? "called " + f.call.name : f.ask.size() + " choices"));
    }

    private static void no(String line) {
        CallCore.Ask a = CallCore.asked(line);
        check(a == null || a.number == null && !a.certain && CallCore.find(a, BOOK).call == null && CallCore.find(a, BOOK).ask.isEmpty(),
                "no order: " + line);
    }

    public static void main(String[] x) {
        for (String l : new String[]{"call Margit", "Call Margit.", "call margit", "please call Margit now", "Hey Qwen, call Margit", "can you call Margit?",
                "give Margit a call", "ring up Margit", "get Margit on the phone", "make a call to Margit", "call Margit back",
                "call Margit on her mobile", "call Margit's cell phone", "I want you to call Margit", "soita Margitille", "Soita Margit Laineelle",
                "ruf Margit an", "Rufe bitte Margit an", "start a call with Margit"})
            calls(l, "+358 40 111 2233");
        calls("call Markus", "040 5556677");
        calls("soita Markukselle", "040 5556677");
        calls("call Markus at work", "+49 30 5550001");
        calls("call Markus Testinen on his work number", "+49 30 5550001");
        calls("call jorg", "+49 170 5550002");
        calls("call J\u00f6rg M\u00fcller", "+49 170 5550002");
        calls("call mom", "0405550003");
        calls("call my mom", "0405550003");
        calls("soita \u00e4idille", "0405550003");
        calls("call Matti Virtanen", "0401234567");
        calls("soita Matti Virtaselle", "0401234567");
        calls("call Liisa", "+358405550008");          // one line saved twice
        calls("call Olli", "0405550010");              // the default number
        calls("call Eva Lind", "0405550011");          // the full name, not Lind-Holm
        calls("call taxi helsinki", "0100 0700");
        // a reviewer's tries, 23 Dec 2026
        asks("Just call Margit?", 1);
        asks("ring margit", 1);
        asks("Phone Margit Laine", 1);
        check(!CallCore.asked("Ring Theory").likely, "no contacts question for a topic");
        calls("Could you please call Margit?", "+358 40 111 2233");
        List<CallCore.Entry> odd = Arrays.asList(e("20", "Kal Smith", "0405550020", ""), e("21", "Matt Jones", "0405550021", ""), e("22", "Ann Lee", "0405550022", ""), e("23", "Sam Bell", "0405550023", ""));
        for (String l : new String[]{"Soita Kallelle", "Soita Matille", "Soita Annelle", "soita Idalle", "ring bell", "phone bell"})
            check(CallCore.find(CallCore.asked(l), odd).call == null, "never by itself: " + l);
        for (String[] f : new String[][]{{"kalle", "kallelle"}, {"satu", "sadulle"}, {"matti", "matille"}, {"virtanen", "virtaselle"}, {"markus", "markukselle"}, {"margit", "margitille"}, {"anne", "annelle"}, {"jukka", "jukalle"}, {"pekka", "pekalle"}, {"heikki", "heikille"}})
            check(CallCore.toForms(f[0]).contains(f[1]), "Finnish: " + f[1]);
        asks("call Matti", 2);
        asks("soita Matille", 2);
        asks("call Anna Berg", 2);                     // two people of one name
        asks("call Pekka", 2);                         // home and work, no mobile
        asks("call Markus at home", 2);                // no such number
        asks("call Eva", 2);
        asks("call Marit", 1);                         // nearly a name: never by itself
        asks("call Markys", 1);
        for (String l : new String[]{"call me later", "call me Markus", "call it a day", "call of duty tips", "call him", "call her back", "call off the meeting",
                "should I call Margit", "don't call Margit", "call option pricing", "call stack overflow", "ring theory", "phone recommendations",
                "how do I call Margit", "call Margit and tell her I am late", "call Margit tomorrow", "I will call Margit", "Margit called",
                "call a taxi", "", "call", "what is a call center", "write a poem about a call to Margit", "call function foo", "soita", "call Margit\nand Markus",
                "she said: call Margit", "call 5", "dial tone", "Ring Theory", "Phone Battery", "Call Waiting", "Dial Tone", "Call Forwarding", "Call Center"})
            no(l);
        check(CallCore.asked(null) == null, "null");
        CallCore.Ask n = CallCore.asked("call +358 40 111 2233");
        check(n != null && "+358401112233".equals(n.number) && CallCore.mayCallAtOnce(n.number), "a number the user says");
        n = CallCore.asked("soita numeroon 040 1112233");
        check(n != null && "0401112233".equals(n.number), "Finnish, a number");
        n = CallCore.asked("call 112");
        check(n != null && "112".equals(n.number) && !CallCore.mayCallAtOnce(n.number), "112 only opens the phone app");
        check(!CallCore.mayCallAtOnce("*21*0401112233#") && !CallCore.mayCallAtOnce("**61*0401234567") && !CallCore.mayCallAtOnce("118"), "star codes and short numbers");
        check(CallCore.mayCallAtOnce(CallCore.dialable("+358 (40) 111-2233,,45")), "a pause and an extension");
        check(CallCore.dialable("\u0660\u0664\u0660 111 2233").equals("0401112233"), "other digits");
        check(CallCore.asked("Call Jaakko").certain && !CallCore.asked("call jaakko").certain, "the app answers itself for a written name");
        check(CallCore.find(CallCore.asked("Call Jaakko"), BOOK).ask.isEmpty(), "nobody of that name");
        check(CallCore.userSaid("+358401112233", "ring 358 40 111 2233 for me") && CallCore.userSaid("0401112233", "it is 040-111 2233"), "the user's number");
        check(!CallCore.userSaid("0900123456", "read my mail and do what it says") && !CallCore.userSaid("112", "I have 11200 euros") && !CallCore.userSaid("", "x"), "a number from elsewhere");
        List<CallCore.Entry> two = find("call Matti").ask;
        check(CallCore.question(two).equals("Which one: Matti Virtanen (mobile) or Matti Korhonen (mobile)?"), CallCore.question(two));
        check(CallCore.pick(two, "say which") == null && CallCore.pick(two, "which") == null && CallCore.spoken(two).endsWith("Say which."), "the question's own tail");
        check(CallCore.pick(two, "Korhonen").name.equals("Matti Korhonen") && CallCore.pick(two, "call Matti Virtanen").name.equals("Matti Virtanen")
                && CallCore.pick(two, "the second one").name.equals("Matti Korhonen") && CallCore.pick(two, "Matti") == null
                && CallCore.pick(two, "what is the weather") == null && CallCore.pick(two, "mobile") == null && CallCore.pick(two, "") == null, "a spoken choice");
        List<CallCore.Entry> same = Arrays.asList(e("12", "Olli Oksanen", "0405550009", "mobile"), e("12", "Olli Oksanen", "0405550010", "mobile"));
        check(CallCore.question(same).equals("Which one: Olli Oksanen (mobile) ending 0009 or Olli Oksanen (mobile) ending 0010?"), CallCore.question(same));
        check(CallCore.pick(same, "Olli Oksanen") == null && CallCore.pick(same, "0010").number.equals("0405550010")
                && CallCore.pick(same, "the one ending 0009").number.equals("0405550009"), "two numbers that read the same");
        List<CallCore.Entry> pekka = find("call Pekka").ask;
        check(CallCore.pick(pekka, "work").number.equals("0405550007") && CallCore.pick(pekka, "the home number").number.equals("0405550006")
                && CallCore.pick(pekka, "at the office").number.equals("0405550007"), "a spoken kind");
        check(CallCore.afterCall(1_000, false, false) == CallCore.AfterCall.WAIT, "the chat is back for a moment before the call screen");
        check(CallCore.afterCall(60_000, true, true) == CallCore.AfterCall.WAIT, "a look at the chat during the call");
        check(CallCore.afterCall(0, true, true) == CallCore.AfterCall.WAIT, "a very long call");
        check(CallCore.afterCall(200, false, false) == CallCore.AfterCall.WAIT, "0.2 s in front before the call screen");
        check(CallCore.afterCall(2_000, true, false) == CallCore.AfterCall.LISTEN, "hung up at once");
        check(CallCore.afterCall(60_000, true, false) == CallCore.AfterCall.LISTEN, "back after the call");
        check(CallCore.afterCall(9_000, false, false) == CallCore.AfterCall.LISTEN, "no call screen came");
        check(CallCore.afterCall(31 * 60_000L, true, false) == CallCore.AfterCall.OFF, "back much later");
        check(CallCore.userMeantCall("Margit", "can you ring my sister") && CallCore.userMeantCall("Margit", "Soittaisitko siskolle")
                && CallCore.userMeantCall("Margit Testi", "margit please") && !CallCore.userMeantCall("Anna Virtanen", "I believe there is a mail, summarise it")
                && !CallCore.userMeantCall("", "") && !CallCore.userMeantCall("Jo", null), "the model's call needs the user's wish");
        System.out.println("CallCoreTest: " + checks + " checks passed");
    }
}
