package com.thinkoff.tensorfold;

import java.util.Arrays;

/** The Create menu of a private chat: what a build offers, and that its words make a picture, a sound or music. */
public final class CreateMenuTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    /** What submit() looks at before pictures and sounds takes none of these lines for itself. */
    private static void reaches(String line) {
        check(ChatScroll.command(line) == null && PendantHIDCore.direct(line) == null && CallCore.asked(line) == null
                && MessageCore.bareTo(line) == null && MessageCore.bareEmail(line) == null
                && !Sketch.inOtherApp(line) && !Sketch.toStory(line), "taken earlier: " + line);
    }

    public static void main(String[] args) {
        check(CreateMenu.offered(true, true).equals(Arrays.asList(CreateMenu.values())), "all four");
        check(CreateMenu.offered(false, false).isEmpty(), "nothing without the engines");
        check(CreateMenu.offered(false, true).equals(Arrays.asList(CreateMenu.SOUND, CreateMenu.MUSIC)), "sounds only");
        check(CreateMenu.offered(true, false).equals(Arrays.asList(CreateMenu.PICTURE, CreateMenu.STORY)), "pictures only");
        check(CreateMenu.STORY.label.contains("Experimental") && CreateMenu.STORY.begin == null, "story");

        for (String what : new String[]{"a cat on a roof", "two foxes in the snow", "a red barn at dawn", "my grandmother's garden"}) {
            String line = CreateMenu.PICTURE.line("") + what;
            reaches(line);
            check(ImageRequest.parse(line) != null && ImageRequest.parse(line).refusal == null && AudioPrompt.parse(line) == null, line);
        }
        for (String what : new String[]{"rain on a tent", "an old phone ringing", "a cat purring", "a text message arriving", "a photo camera",
                "20 seconds of waves", "a train, 15 seconds", "a small dog barking at the door"}) {
            String line = CreateMenu.SOUND.line("") + what;
            reaches(line);
            AudioRequest r = AudioRequest.parse(line);
            check(r != null && r.refusal == null && "sfx".equals(r.kind) && r.seconds == (what.contains("20") ? 20 : what.contains("15") ? 15 : 0), line);
        }
        for (String what : new String[]{"calm piano", "upbeat funk with bass", "a lullaby", "like an old video game", "sad strings for 40 seconds",
                "a song for a road trip", "jazz for my phone call hold line"}) {
            String line = CreateMenu.MUSIC.line("") + what;
            reaches(line);
            AudioRequest r = AudioRequest.parse(line);
            check(r != null && r.refusal == null && "music".equals(r.kind), line);
        }
        check(AudioRequest.parse(CreateMenu.SOUND.begin + "a naked woman moaning").refusal != null, "refused as before");

        // What is typed already is kept.
        check("Draw ".equals(CreateMenu.PICTURE.line("  ")), "empty field");
        check("Draw a cat".equals(CreateMenu.PICTURE.line("a cat")), "typed first");
        check("Make a sound of a cat".equals(CreateMenu.SOUND.line("Draw a cat")), "another choice");
        check("Make music: ".equals(CreateMenu.MUSIC.line("Make a sound of")), "another choice, nothing typed");
        check("Make music: ".equals(CreateMenu.MUSIC.line("Make music: ")), "the same twice");
        check("Draw drawing hands".equals(CreateMenu.PICTURE.line("drawing hands")), "a word that only begins the same");
        System.out.println("CreateMenuTest: " + checks + " checks passed");
    }
}
