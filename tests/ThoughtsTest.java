package com.thinkoff.tensorfold;

public final class ThoughtsTest {
    private static int checks = 0;

    private static void check(boolean v, String what) {
        checks++;
        if (!v) throw new AssertionError(what);
    }

    private static void same(String got, String want, String what) {
        check(want.equals(got), what + ": \"" + got + "\"");
    }

    public static void main(String[] a) {
        String sky = "Air scatters blue light more than red. So the sky looks blue.";
        String seen = sky + "\n</think>\n\n" + sky;
        same(Thoughts.answer(seen, true), sky, "the tester's reply shows the answer once");
        same(Thoughts.answer("Tallinn? No, Finland's capital is Helsinki.</think>Helsinki", true), "Helsinki", "a wrong first guess is gone");
        same(Thoughts.answer(sky, true), sky, "a plain answer is whole");
        same(Thoughts.answer(sky + "</think>", true), sky, "nothing after the tag: the words before it");
        same(Thoughts.answer(sky + "</think>\n ", false), sky, "nothing after the tag yet: the words stay");
        same(Thoughts.answer("<think>hm, blue", false), "", "an opened thought is held back");
        same(Thoughts.answer("<think>hm, blue", true), "hm, blue", "a reply that is only an opened thought is not empty");
        same(Thoughts.answer("<think>hm</think>Blue.", true), "Blue.", "both tags");
        same(Thoughts.answer("a</think>b</think>c", true), "c", "two closing tags: after the last");
        same(Thoughts.answer("a</think>b</think>", true), "a\nb", "nothing after two closing tags");
        same(Thoughts.answer(null, true), "", "no reply");
        String repeated = "<think>" + ("Earlier reasoning and a long copied block.\n".repeat(31));
        int cut = Thoughts.repeatedBlock(repeated, 4096, 3);
        check(cut > 7 && cut < repeated.length(), "long thought loop is detected");
        String retained = repeated.substring(0, cut);
        check(retained.endsWith("Earlier reasoning and a long copied block.\n"), "one repeated thought remains");
        check(Thoughts.repeatedBlock("<think>first explanation.\nsecond similar explanation.\n", 4096, 3) < 0,
                "similar but different thought is preserved");
        String unicodeBlock = "🙂 " + "A sufficiently long repeated reasoning block. ".repeat(7) + "\n";
        String unicodeLoop = "<think>" + unicodeBlock.repeat(3);
        int unicodeCut = Thoughts.repeatedBlock(unicodeLoop, 4096, 3);
        check(unicodeCut > 0 && !(Character.isHighSurrogate(unicodeLoop.charAt(unicodeCut - 1))
                && Character.isLowSurrogate(unicodeLoop.charAt(unicodeCut))), "loop cut keeps Unicode code points whole");
        same(Thoughts.answer("if a < b then", false), "if a < b then", "a less-than sign stays");
        same(Thoughts.answer("use <b>bold</b>", false), "use <b>bold</b>", "other tags stay");
        same(Thoughts.answer("The sky is blue.</thi", false), "The sky is blue.", "half a tag is held back");
        same(Thoughts.answer("The sky is blue.</thi", true), "The sky is blue.</thi", "a finished reply is not cut");
        same(Thoughts.flow(seen, true), sky + "\n\n\n\n" + sky, "the voice gets every word and no tag");
        // Letter by letter: the voice's text only grows and ends as the whole, and no tag is ever shown.
        for (String full : new String[]{seen, sky, "<think>hm</think>Blue.", "a < b</think>c <think>d</think>e", "x</think>"}) {
            String said = "";
            for (int k = 0; k <= full.length(); k++) {
                String part = Thoughts.flow(full.substring(0, k), false), shown = Thoughts.answer(full.substring(0, k), false);
                check(part.startsWith(said), "the voice's text was changed at " + k + " of " + full);
                check(!part.contains("think>") && !shown.contains("think>") && !part.contains("</") && !shown.contains("</"), "a tag at " + k + " of " + full);
                said = part;
            }
            check(Thoughts.flow(full, true).startsWith(said), "the voice's end was changed: " + full);
        }
        // Through the real read-aloud code, as ChatActivity calls it: a changed text would pause the voice.
        for (String full : new String[]{seen, "Tallinn? No, it is Helsinki. </think>Helsinki.", "<think>Hm.</think>Blue it is."}) {
            SpeechText.Stream voice = new SpeechText.Stream();
            StringBuilder heard = new StringBuilder();
            for (int k = 1; k <= full.length(); k++)
                for (String s : voice.update(SpeechText.withoutCode(Thoughts.flow(full.substring(0, k), false)), false)) heard.append(s).append(' ');
            for (String s : voice.update(SpeechText.withoutCode(Thoughts.flow(full, true)), true)) heard.append(s).append(' ');
            check(!heard.toString().contains("think") && heard.length() > 5, "heard: " + heard);
        }
        System.out.println("ThoughtsTest: " + checks + " checks passed");
    }
}
