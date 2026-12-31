package com.thinkoff.tensorfold;

/** Which lines ask for sound effects or music generation, in English, Finnish and German. */
public final class AudioPromptTest {
    private static int checks = 0, failed = 0;

    private static void is(String line, String language, String kind, int seconds, String want) {
        checks++;
        AudioPrompt p = AudioPrompt.parse(line);
        String got = p == null ? null : p.language + ":" + p.kind + ":" + p.seconds + ":" + p.description;
        String expected = want == null ? null : language + ":" + kind + ":" + seconds + ":" + want;
        if (java.util.Objects.equals(got, expected)) return;
        failed++;
        System.err.println("\"" + line + "\": " + got + ", not " + expected);
    }

    private static void sfxEn(String line, int secs, String want) { is(line, "en", "sfx", secs, want); }
    private static void musEn(String line, int secs, String want) { is(line, "en", "music", secs, want); }
    private static void sfxFi(String line, int secs, String want) { is(line, "fi", "sfx", secs, want); }
    private static void musFi(String line, int secs, String want) { is(line, "fi", "music", secs, want); }
    private static void sfxDe(String line, int secs, String want) { is(line, "de", "sfx", secs, want); }
    private static void musDe(String line, int secs, String want) { is(line, "de", "music", secs, want); }
    private static void no(String... lines) { for (String l : lines) is(l, null, null, 0, null); }

    public static void main(String[] args) {
        // English SFX
        sfxEn("make a sound of rain on a tent", 0, "rain on a tent");
        sfxEn("Make me a sound effect of an old wooden door creaking open.", 0, "an old wooden door creaking open");
        sfxEn("generate a 15 second sound of ocean waves", 15, "ocean waves");
        sfxEn("create 8s sound effect: footsteps on gravel", 8, "footsteps on gravel");
        sfxEn("can you generate a thunderstorm sound effect?", 0, "thunderstorm");
        sfxEn("make a crackling campfire sound", 0, "crackling campfire");
        sfxEn("generate audio of birds singing in a forest", 0, "birds singing in a forest");
        sfxEn("create ambient sound of a busy coffee shop", 0, "a busy coffee shop");
        sfxEn("make an owl hooting sound for 12 seconds", 12, "owl hooting");
        sfxEn("generate a 1 second rain sound", 2, "rain");
        sfxEn("generate a 3 minute ocean sound", 120, "ocean");
        sfxEn("generate a 2 minute forest ambience of wind in pines", 120, "forest ambience of wind in pines");

        sfxEn("make 10 seconds of rain sounds", 10, "rain");
        sfxEn("Make a sound of a cat purring for 15 seconds, please.", 15, "a cat purring");

        // After the words of the Create menu anything that can be heard is the sound, also words that mean code or a story elsewhere.
        sfxEn("Make a sound of a swift bird in a story book forest", 0, "a swift bird in a story book forest");
        sfxEn("Make a sound of a camera taking a photo", 0, "a camera taking a photo");
        sfxEn("make a sound of a music player starting", 0, "a music player starting");
        sfxEn("Make a sound of 20 seconds of waves", 20, "waves");
        musEn("Make music: calm piano", 0, "calm piano");
        musEn("make music: like an old video game, 30 seconds", 30, "like an old video game");
        musEn("Make music: a lullaby in the style of Brahms", 0, "a lullaby in the style of Brahms");
        no("Make a sound of ", "Make music: ", "Make a sound of something", "make a sound of rain in HTML",
                "make music: a beat using Web Audio", "make a sound of rain and send it to Alex");

        // English Music
        musEn("make 20 seconds of calm piano music", 20, "calm piano music");
        musEn("make music in the style of a western film", 0, "a western film");
        musEn("make calm piano music", 0, "calm piano music");
        musEn("generate music: upbeat funk with bass", 0, "upbeat funk with bass");
        musEn("create a 30 second lo-fi hip hop beat", 30, "lo-fi hip hop beat");
        musEn("compose a gentle lullaby melody", 0, "a gentle lullaby melody");
        musEn("generate an ambient synth track for 20 seconds", 20, "ambient synth track");
        musEn("can you make some jazz music for a rainy evening?", 0, "jazz music for a rainy evening");
        musEn("make me a short guitar tune", 0, "short guitar tune");
        musEn("create music of acoustic guitar and soft strings", 0, "acoustic guitar and soft strings");
        musEn("compose 1 minute soft violin lullaby", 60, "soft violin lullaby");

        // English rejections: playback, lyrics, Dreamworld multi-media stories, idioms, code, empty
        no("play music", "play some jazz", "play rain sounds", "turn up the sound", "mute audio", "stop the music",
                "record audio", "record a voice memo", "transcribe this audio", "convert this audio to mp3",
                "write a song about cats", "write lyrics for a rock song", "compose an email to Alex", "compose a reply",
                "make a playlist of calm piano music", "recommend some jazz music",
                "what does a fox sound like?", "how do you make music?", "explain how sound waves work",
                "describe the sound of rain", "did you make a sound?", "don't make a sound",
                "make a sound argument", "make a sound decision", "make a sound investment",
                "make it sound more polite", "make this email sound formal", "sounds good",
                "make a note of this", "create a note about rain",
                "make a train track", "make a race track", "make a running track",
                "make a music player app", "create a soundboard in HTML", "generate audio using Python",
                "make a synthesizer with Web Audio API", "create a drum machine in JavaScript",
                "make a bedtime story of two cats on a rainy camping trip with pictures, narration and sound",
                "make a sound of rain and write a poem about it",
                "make a sound", "generate music", "create audio", "make a clip", "", "   ", null);

        no("what is a minor chord", "What is a minor chord?", "which music is good for sleeping?", "tell me about piano music",
                "what sound does an owl make?", "how is rain sound made", "can you make music?", "do you like music?",
                "make a list of rain sounds", "make a table of music genres", "I like calm piano music", "play some calm piano music");

        // On a page of the person's own these belong to the page.
        for (String line : new String[]{"make a jump sound for the game", "make a laser sound when I shoot", "make some background music for it",
                "make a click sound on every tap", "make calm music for my quiz page", "make a click sound for each button", "make the jump sound", "tee hyppyääni peliin", "mach ein Geräusch fürs Spiel"}) {
            checks++;
            if (!AudioPrompt.forPage(line)) { failed++; System.err.println("not for the page: " + line); }
        }
        for (String line : new String[]{"make a sound of rain on a tent", "make calm piano music for sleeping", "Make music: like an old video game",
                "make the sound of rain", "make a sound of a door in the wind", null}) {
            checks++;
            if (AudioPrompt.forPage(line)) { failed++; System.err.println("for the page: " + line); }
        }

        // Finnish SFX & Music
        sfxFi("tee ääni sateesta teltalla", 0, "sateesta teltalla");
        sfxFi("luo äänitehoste narisevasta ovesta", 0, "narisevasta ovesta");
        sfxFi("generoi 15 sekunnin ääni meren aalloista", 15, "meren aalloista");
        sfxFi("tee ukkosen ääni", 0, "ukkosen");
        musFi("tee rauhallista pianomusiikkia", 0, "rauhallista pianomusiikkia");
        musFi("luo musiikkia: iloinen funk bassolla", 0, "iloinen funk bassolla");
        musFi("sävellä lempeä kehtolaulu", 0, "lempeä kehtolaulu");
        musFi("voitko tehdä 20 sekunnin jazzmusiikkia?", 20, "jazzmusiikkia");
        no("soita musiikkia", "laita ääni pois", "kirjoita laulu kissasta", "tee soittolista",
                "tee musiikkisoitin", "tee tarina kuvilla ja äänellä", "tee ääni", "tee musiikkia", "miten tehdään musiikkia?");

        // German SFX & Music
        sfxDe("mach ein Geräusch von Regen auf einem Zelt", 0, "Regen auf einem Zelt");
        sfxDe("erzeuge einen Soundeffekt: knarrende Holztür", 0, "knarrende Holztür");
        sfxDe("generiere 12 Sekunden Meeresrauschen-Geräusch", 12, "Meeresrauschen-Geräusch");
        musDe("mach mir ruhige Klaviermusik", 0, "ruhige Klaviermusik");
        musDe("komponiere eine sanfte Melodie", 0, "eine sanfte Melodie");
        musDe("kannst du 20 Sekunden Jazzmusik erstellen?", 20, "Jazzmusik");
        musDe("erstelle Musik: ruhiges Klavier", 0, "ruhiges Klavier");
        no("spiel Musik ab", "mach den Ton lauter", "schreibe ein Lied über Katzen", "erstelle eine Musik-App",
                "mach eine Geschichte mit Bildern und Ton", "mach ein Geräusch", "mach Musik", "wie macht man Musik?");

        // Other things that have sound, or are about it: the chat model makes them.
        no("make a snake game with sound", "make a memory game with sound effects", "make a snake game with music", "make a pomodoro timer with sound",
                "make an alarm clock with sound", "create a quiz about music", "Can you make a short summary of jazz music?", "make 10 questions about music",
                "generate names for my music", "make a haiku about the sound of rain", "make a sentence with the word sound", "make a game that has sound",
                "make a game featuring music", "create a snake game and some music", "make a comment on the sound", "make a list of animal sounds",
                "generate five words that sound like rain", "make a man playing music", "make me understand music", "make money with music",
                "create a high score", "make a credit score", "make a review of the new music", "generate audio for this text", "make a change in the music",
                "make a game with sound for kids", "make a quiz with music for a party", "make people like music", "make better music", "make less noise", "make the phone stop making noise", "make the sound of my phone louder");
        no("make it with sound", "make it play a sound", "make it play music", "make it without music", "make the button play a sound",
                "make the game have sound", "make a version with sound", "make the page play calm music", "make him play music");
        for (String line : new String[]{"make me a drawing of a girl listening to music", "make a painting of a man playing music",
                "make a sketch of people dancing to music", "make a poster for jazz music", "create a logo for my music",
                "mach ein Bild von einem Mädchen mit Musik", "tee piirros tytöstä joka kuuntelee musiikkia"}) {
            no(line);
            checks++;
            if (ImagePrompt.parse(line) == null) { failed++; System.err.println("no picture: " + line); }
        }
        no("compose a tweet about rain", "compose a speech for my wedding", "compose an answer to this review", "compose an apology to my neighbour",
                "compose a haiku about rain", "compose a paragraph about climate change", "compose a complaint to my landlord", "compose a tweet about jazz",
                "compose an apology to my piano teacher", "compose a text about the history of rock", "compose something funny for my boss",
                "sävellä runo", "sävellä puhe häihin", "komponiere ein Gedicht", "kannst du eine Rede komponieren?");
        no("ich möchte Musik hören", "ich möchte Musik lernen", "ich brauche Hilfe mit Musik", "mach die Musik lauter", "mach Musik an", "erstelle ein Spiel mit Musik",
                "erstelle ein Quiz über Musik", "erstelle ein Spiel mit Sound von Tieren", "kannst du die Musik leiser machen?", "erstelle einen roten Button",
                "ich möchte ruhige Musik", "erstelle eine Zusammenfassung der Musik",
                "haluan kuunnella musiikkia", "haluan oppia musiikkia", "haluaisin tietää musiikin historiasta", "tee esitelmä musiikin historiasta",
                "tee peli jossa on ääni", "haluan äänen pois", "tee musiikki kovemmaksi", "haluan rauhallista musiikkia", "haluan kuulla äänen", "tee lause sanasta ääni");

        // What describes the sound still does.
        sfxEn("make a rain on the roof sound", 0, "rain on the roof");
        sfxEn("make a wind and rain sound", 0, "wind and rain");
        sfxEn("make a drop of water sound", 0, "drop of water");
        sfxEn("make a power on sound", 0, "power on");
        sfxEn("make a text message sound", 0, "text message");
        sfxEn("make an arcade game sound effect", 0, "arcade game");
        sfxEn("make an alarm clock sound", 0, "alarm clock");
        sfxEn("make a drum sound", 0, "drum");
        sfxEn("make a play button sound", 0, "play button");
        musEn("make a sad piece of piano music", 0, "sad piece of piano music");
        musEn("make piano and violin music", 0, "piano and violin music");
        musEn("make a film score", 0, "film score");
        musEn("make a score for a western film", 0, "a western film");
        musEn("compose a calm piece for piano", 0, "a calm piece for piano");
        musEn("compose a love song about the sea", 0, "a love song about the sea");
        musEn("compose something sad with a cello", 0, "something sad with a cello");
        musFi("sävellä jotain rauhallista", 0, "jotain rauhallista");
        musFi("tee taustamusiikkia kahvilaan", 0, "kahvilaan");
        sfxFi("haluan äänen sateesta", 0, "sateesta");
        sfxDe("ich möchte ein Geräusch von Regen", 0, "Regen");
        sfxDe("mach das Geräusch von Regen", 0, "Regen");
        musDe("mach ein Stück ruhige Musik", 0, "Stück ruhige Musik");

        // "A sound like"
        sfxEn("make a sound like a dog barking", 0, "a dog barking");
        sfxEn("create a 10 second sound like thunder", 10, "thunder");
        sfxEn("make a noise like a ghost", 0, "a ghost");
        sfxEn("make a loud sound like an old engine", 0, "loud sound like an old engine");
        sfxEn("make sounds like a cat", 0, "a cat");
        no("make me sound like a pirate", "make dogs sound like cats", "make an essay sound like mine", "make it sound like rain", "that sounds like fun",
                "make the text sound like a human wrote it");

        // Lengths in words, as a recognizer may write them.
        sfxEn("Make a sound of rain for twenty seconds", 20, "rain");
        musEn("make thirty seconds of calm piano music", 30, "calm piano music");
        sfxEn("make a two minute rain sound", 120, "rain");
        sfxEn("make a sound of rain for twenty-five seconds", 25, "rain");
        sfxEn("make a ten-second sound of waves", 10, "waves");
        sfxEn("make a minute of rain sounds", 60, "rain");
        sfxEn("make a sound of rain for half a minute", 30, "rain");
        sfxEn("Make a sound of a minute hand ticking", 0, "a minute hand ticking");
        sfxEn("Make a sound of three owls", 0, "three owls");
        musEn("Make music: calm piano, forty five seconds", 45, "calm piano");
        sfxFi("tee kahdenkymmenen sekunnin ääni sateesta", 20, "sateesta");
        musFi("tee kaksikymmentäviisi sekuntia jazzmusiikkia", 25, "jazzmusiikkia");
        sfxDe("mach fünfzehn Sekunden Geräusch von Regen", 15, "Regen");
        musDe("kannst du fünfundzwanzig Sekunden Jazzmusik erstellen?", 25, "Jazzmusik");
        musDe("erstelle eine Minute Jazzmusik", 60, "Jazzmusik");

        // Length limit and ReDoS check
        StringBuilder longLine = new StringBuilder("make a sound of rain");
        while (longLine.length() <= AudioPrompt.MAX_LENGTH) longLine.append(" on a tent");
        long before = System.nanoTime();
        no(longLine.toString());
        String nearly = longLine.substring(0, AudioPrompt.MAX_LENGTH - 10);
        checks++;
        if (AudioPrompt.parse(nearly) == null) { failed++; System.err.println("long audio description refused"); }
        AudioPrompt.parse("make a " + new String(new char[450]).replace("\0", "a "));
        AudioPrompt.parse("tee " + new String(new char[450]).replace("\0", "a "));
        AudioPrompt.parse("erstelle " + new String(new char[450]).replace("\0", "a "));
        checks++;
        if (System.nanoTime() - before > 2_000_000_000L) { failed++; System.err.println("too slow on long line"); }

        if (failed > 0) throw new AssertionError(failed + " of " + checks + " checks failed");
        System.out.println("AudioPromptTest: " + checks + " checks passed");
    }
}
