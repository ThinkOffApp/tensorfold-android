package com.thinkoff.tensorfold;

public final class MusingTest {
    private static int checks = 0;

    private static void check(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    public static void main(String[] a) {
        String s26 = "The user just said \"hello\" - a simple greeting. No tool needed, just a friendly response. Hi Sam! How can I help?";
        check(Musing.strip(s26, true).equals("Hi Sam! How can I help?"), "the S26 reply: " + Musing.strip(s26, true));
        check(Musing.strip("Hello! How are you?").equals("Hello! How are you?"), "a plain answer is whole");
        check(Musing.strip("The user manual says to hold the button.", true).equals("The user manual says to hold the button."),
                "\"the user manual\" is no thought");
        check(Musing.strip("The capital of Finland is Helsinki.").equals("The capital of Finland is Helsinki."), "The capital");
        check(Musing.strip("The us").isEmpty(), "held while it may become thoughts");
        check(Musing.strip("Okay, the user wants the weather. I should check it.\nIt is 5 degrees.", true).equals("It is 5 degrees."),
                "thoughts over lines");
        check(Musing.strip("The user asks for a joke. Why did the chicken cross the road? To get to the other side.", true)
                .equals("Why did the chicken cross the road? To get to the other side."), "thought then joke");
        check(Musing.strip("The user just said hello").isEmpty(), "an opening sentence still being written is held");
        check(Musing.strip("The user just said hello.", true).isEmpty(), "a reply that is only thoughts shows nothing");
        check(Musing.strip("Hi! I should mention it is late.", true).equals("Hi! I should mention it is late."), "no opener, whole");
        // Grows only: every streamed prefix gives a prefix of the whole reply's result.
        for (String full : new String[]{s26, "Hello there, Sam. Nice to see you.", "The user asks for a joke. Why? Because."}) {
            String whole = Musing.strip(full, true);
            for (int k = 0; k <= full.length(); k++) {
                String part = Musing.strip(full.substring(0, k));
                check(whole.startsWith(part), "grows only at " + k + " of: " + full + " -> [" + part + "]");
            }
        }
        check(Musing.orWhole("The user just said hello.").equals("The user just said hello."), "only thoughts: shown as written");
        check(Musing.orWhole("The user said hi. Hi!").equals("Hi!"), "orWhole strips");
        System.out.println("MusingTest: " + checks + " checks passed");
    }
}
