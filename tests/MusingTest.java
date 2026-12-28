package com.thinkoff.tensorfold;

public final class MusingTest {
    private static int checks = 0;

    private static void check(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    public static void main(String[] a) {
        String s26 = "The user just said \"hello\" - a simple greeting. No tool needed, just a friendly response. Hi Markus! How can I help?";
        check(Musing.strip(s26, true).equals("Hi Markus! How can I help?"), "the S26 reply: " + Musing.strip(s26, true));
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
        // An answer that talks about a user or a person is an answer (24 Dec 2026).
        for (String answer : new String[]{"Markus is a legendary red wine from Pomerol. It is made from Merlot.", "Markus.", "User",
                "The user is authenticated with a password. Then a token is made. It ends.",
                "The person is responsible for the taxes.", "The person who invented it was Alexander Graham Bell.",
                "The user is asked for a password. The server checks it.",
                "The user's password is never stored. A hash is.", "The user needs an account. The user has one key.",
                "The user wants to log in. The server checks the password.", "The user is trying to log in. The server says no.",
                "The user's request goes to the server. It answers.", "The user is created. Hello World is printed.",
                "The user is authenticated. So the user has a token. It ends.", "User manual: press the button.",
                "Einstein said that God does not play dice. I must add that he was wrong.", "Markus wants pizza. He comes at 7.",
                "Markus said I should answer him. Call him at 7.", "Markus asked about dinner. I can give you a recipe: soup.",
                "It just works. No tool needed.", "Sure", "Berlin"})
            check(Musing.strip(answer, true).equals(answer), "whole: " + answer + " -> " + Musing.strip(answer, true));
        check(Musing.strip("The user's name is Markus. I should greet him. Hi Markus!", true).equals("Hi Markus!"), "thoughts in two sentences");
        // Thoughts in other words (24 Dec 2026): neither shown nor read aloud.
        for (String[] t : new String[][]{
                {"The user wants a joke about cats. ", "Why did the cat sit down? It was tired."},
                {"The user wants information about Rome. ", "Rome is old."},
                {"Okay, the user wants help with a poem. ", "Here it is: roses are red."},
                {"Hmm, the user is logged in. ", "Fine."}, {"So the user has a cat. ", "Nice!"},
                {"The user's message is a simple hello. ", "Hi there!"}, {"The user's question is about Rome. ", "Rome is old."},
                {"The user is trying to test me. ", "Yes, I can hear you."}, {"The user needs a short answer. ", "Paris."},
                {"The user needs help. ", "What is wrong?"}, {"The user would like a song. ", "La la."},
                {"The user is Markus and he wants a greeting. ", "Hello Markus!"}, {"The user is Markus. ", "Hello Markus!"},
                {"The user is in Berlin. ", "Hi! It is cold."},
                {"Markus just said hello. No tool needed, just a friendly response. ", "Hi Markus!"},
                {"Anna asks for the time. I should answer briefly. ", "It is 5."}}) {
            String all = t[0] + t[1];
            check(Musing.strip(all, true).equals(t[1]), "thoughts: " + all + " -> " + Musing.strip(all, true));
            for (int k = 0; k <= all.length(); k++)
                check(t[1].startsWith(Musing.strip(all.substring(0, k))), "shown at " + k + " of: " + all);
        }
        check(Musing.strip("Paris is t").equals("Paris is t"), "a name with another verb is not held back");
        // A room is stricter: everyone reads it.
        check(Musing.strip("The user is in Berlin. It is 5.", true, true).equals("It is 5."), "strict");
        check(Musing.strip("The user is asking for the time. The user is in Berlin. It is 5.", true).equals("It is 5."), "about the user, after a thought");
        // Grows only: every streamed prefix gives a prefix of the whole reply's result.
        for (String full : new String[]{s26, "Hello there, Markus. Nice to see you.", "The user asks for a joke. Why? Because.",
                "The user is authenticated with a password. Then a token is made.", "The user's name is Markus. I should greet him. Hi!",
                "Markus said he wants pizza. He comes at 7.", "So the user manual says. Yes.", "Okay, the user has it. Yes.",
                "The user is in Berlin. Hi! It is cold.", "Sure thing. Yes."}) {
            String whole = Musing.strip(full, true);
            for (int k = 0; k <= full.length(); k++) {
                String part = Musing.strip(full.substring(0, k));
                check(whole.startsWith(part), "grows only at " + k + " of: " + full + " -> [" + part + "]");
            }
        }
        check(Musing.orWhole("The user just said hello.").equals("The user just said hello."), "only thoughts: shown as written");
        check(Musing.orWhole("The user said hi. Hi!").equals("Hi!"), "orWhole strips");
        // Thinking about the app's tools, on the RedMagic, 24 Dec 2026.
        String[][] deep = {
                {"The user wants to save a note. The tool to use is save_note with the text parameter.", ""},
                {"The user wants to call \"TestPerson99\". Looking at the available tools, I see send_message which sends a message (the user taps Send), but there's no \"call\" tool available. The tools are: set_timer, set_alarm, add_event, send_message, save_note, search_notes.\n\nSince there's no calling tool available, I cannot make a phone call. I should let the user know this limitation. However, I could offer to send a message instead if that's what they need. But the request is specifically to \"call\" someone, so I should inform them that calling isn't supported with the available tools.\n\nActually, let me reconsider. The user said \"Call TestPerson99\" - this is a request to make a phone call. I don't have a calling tool. I should inform the user that I can't make calls but can send a message if they'd like.\n\nI cannot make a phone call with the available tools, but I can send a message to TestPerson99 if you'd like.", "I cannot make a phone call with the available tools, but I can send a message to TestPerson99 if you'd like."},
                {"The user wants the weather. I don't have a weather tool. I'm sorry, I can't look up the weather.", "I'm sorry, I can't look up the weather."},
                {"The user asks about the lights. There's no tool for that.\n\nI can't switch lights.", "I can't switch lights."}};
        for (String[] d : deep) {
            check(Musing.strip(d[0], true).equals(d[1]), "tools: " + Musing.strip(d[0], true));
            for (int k = 0; k <= d[0].length(); k++) check(d[1].startsWith(Musing.strip(d[0].substring(0, k))), "tools, shown at " + k + ": " + Musing.strip(d[0].substring(0, k)));
        }
        // After a thought the answer stays, whole; when only an apology or nothing is left, so does what the app cannot do (24 Dec 2026).
        for (String[] d : new String[][]{
                {"The user wants to know who invented the telephone. The person who invented the telephone was Alexander Graham Bell. He was born in 1847.", "The person who invented the telephone was Alexander Graham Bell. He was born in 1847."},
                {"The user is asking what I can do. I can answer questions, write texts and set timers. I can also make drawings.", "I can answer questions, write texts and set timers. I can also make drawings."},
                {"The user asks if I can speak Finnish. Yes, I can reply in Finnish.", "Yes, I can reply in Finnish."},
                {"The user asks for the time. I will answer briefly. It is 5.", "It is 5."},
                {"The user is asking for the weather. I'm sorry, but I don't have any tool to check the weather.", "I'm sorry, but I don't have any tool to check the weather."},
                {"The user asked about Dr. Smith. He is a dentist.", "He is a dentist."},
                {"The user wants the weather. I don't have a weather tool.", "I don't have a weather tool."},
                {"The user wants the weather. I don't have a weather tool. I'm sorry.", "I don't have a weather tool. I'm sorry."},
                {"The user wants the weather. The tool to use is web_search.", ""}}) {
            check(Musing.strip(d[0], true).equals(d[1]), "answer: " + d[0] + " -> " + Musing.strip(d[0], true));
            for (int k = 0; k <= d[0].length(); k++) check(d[1].startsWith(Musing.strip(d[0].substring(0, k))), "answer, shown at " + k + " of: " + d[0]);
        }
        for (String whole : new String[]{"The user wants to log in. The tool to use is ssh.", "I don't have a tool for that, sorry.",
                "There is no tool available for this. You can use the Clock app.", "The user is created with send_message(to, text). It returns 0."})
            check(Musing.strip(whole, true).equals(whole), "whole: " + Musing.strip(whole, true));
        // Quotations with more than one sentence, the app's usual orders, and abbreviations (24 Dec 2026).
        for (String[] t : new String[][]{
                {"The user just said \"Hi there! How are you?\" ", "I'm fine, thanks!"},
                {"The user said \"Moi! Mitä kuuluu?\" ", "Hyvää, kiitos!"},
                {"The user asked \"What time is it?\" ", "It is 5."},
                {"The user said “Moi! Mitä kuuluu?” ", "Hyvää, kiitos!"},
                {"The user said „Hallo! Wie geht es dir?“ ", "Gut, danke!"},
                {"The user said \"Hi! How are you? All well?\" I should reply. ", "All well, thanks!"},
                {"Markus just said \"Hi! How are you?\" I should reply. ", "Fine, thanks!"},
                {"The user wants a 24\" screen. ", "It costs 300 euros. Buy it."},
                {"The user wants to set a timer. ", "For how long?"},
                {"The user wants to send a message to Margit but gave no text. ", "What should I write to Margit?"},
                {"The user wants to write a message to Margit but didn't say what. ", "What should I write to Margit?"},
                {"The user wants to write an email. ", "Sure, who is it for?"},
                {"The user wants the U.S. population. ", "It is 340 million."},
                {"The user asked e.g. about dogs. ", "Dogs are loyal."},
                {"The user asks about the U.S. ", "It is big."}}) {
            String all = t[0] + t[1];
            check(Musing.strip(all, true).equals(t[1]), "thoughts: " + all + " -> " + Musing.strip(all, true));
            for (int k = 0; k <= all.length(); k++) check(t[1].startsWith(Musing.strip(all.substring(0, k))), "shown at " + k + " of: " + all);
        }
        for (String whole : new String[]{"The user wants to pay. The shop shows a form.",
                "The user wants to set a password. The server saves it.",
                "The user clicks \"Save. Close?\" The box closes. It ends."})
            check(Musing.strip(whole, true).equals(whole), "whole: " + Musing.strip(whole, true));
        check(Musing.strip("The user said \"hi. Hello! How are you?", true).equals("Hello! How are you?"), "a quotation that never ends");
        String quotedTools = "The user said \"Hi! How are you?\" I should not call send_message. I'm fine!";
        check(Musing.strip(quotedTools, true).equals("I'm fine!"), Musing.strip(quotedTools, true));
        System.out.println("MusingTest: " + checks + " checks passed");
    }
}
