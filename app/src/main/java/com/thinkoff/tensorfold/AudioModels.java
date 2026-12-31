package com.thinkoff.tensorfold;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The models that generate sound effects and music on the phone, for sa3.cpp (liblfaudio.so): which files each pack
 * downloads, the clip lengths and format it writes, and its licences. Their files are listed in bundled manifests and
 * come with the same downloader: DownloadService.start(context, model.spec), or ModelDownloader.get(context, model.spec).
 *
 * Each has a ModelSpec, so its folder, download and removal work as for the others, but it is not in ModelSpec.all():
 * no chat runs on it, and it is not in the chat model menu. Both packs carry useRestrictions=true licences (Stability AI
 * Community License and Gemma Terms of Use), so the app must show their terms before the first download and display
 * "Powered by Stability AI" on the About / attribution view.
 */
final class AudioModels {
    private AudioModels() {}

    static final String KIND_SFX = "sfx";
    static final String KIND_MUSIC = "music";
    static final String VARIANT_SFX = "small-sfx";
    static final String VARIANT_MUSIC = "small-music";

    /** Clip generation defaults. Stable Audio 3 trains on whole seconds; fractional lengths are rounded up inside sa3.cpp. */
    static final class Settings {
        /** "default" (10 s loopable clip for Dreamworld & chat) or "long" (30 s music). */
        final String id;
        final int defaultSeconds;
        final int minSeconds;
        final int maxSeconds;
        final int sampleRate;
        final int channels;

        private Settings(String id, int defaultSeconds, int minSeconds, int maxSeconds, int sampleRate, int channels) {
            this.id = id;
            this.defaultSeconds = defaultSeconds;
            this.minSeconds = minSeconds;
            this.maxSeconds = maxSeconds;
            this.sampleRate = sampleRate;
            this.channels = channels;
        }

        /** Clamps a requested whole-second duration into [minSeconds, maxSeconds], or returns defaultSeconds when <= 0. */
        int clampSeconds(int requested) {
            if (requested <= 0) return defaultSeconds;
            if (requested < minSeconds) return minSeconds;
            return Math.min(requested, maxSeconds);
        }
    }

    /** A licence to name, link and show before the first download when useRestrictions is true. */
    static final class License {
        /** What it covers. */
        final String part;
        final String name;
        final String url;
        /** Its use restrictions have to be shown to the person, as terms they use the model under. */
        final boolean useRestrictions;

        private License(String part, String name, String url, boolean useRestrictions) {
            this.part = part;
            this.name = name;
            this.url = url;
            this.useRestrictions = useRestrictions;
        }
    }

    static final class Model {
        final String id;
        final ModelSpec spec;
        /** Shared T5Gemma text encoder + tokenizer files under the model folder. */
        final String textEncoder;
        final String vocab;
        /** Sound-effects variant files (null if this pack does not include SFX). */
        final String sfxVariant;
        final String sfxDit;
        final String sfxSame;
        final String sfxConditioner;
        /** Music variant files (null if this pack does not include music). */
        final String musicVariant;
        final String musicDit;
        final String musicSame;
        final String musicConditioner;
        /** Licence & notice files downloaded alongside the weights. */
        final String licenseFile;
        final String noticeFile;
        /** The first one is used unless the caller picks another. */
        final List<Settings> settings;
        final List<License> licenses;

        private Model(ModelSpec spec, String textEncoder, String vocab,
                      String sfxVariant, String sfxDit, String sfxSame, String sfxConditioner,
                      String musicVariant, String musicDit, String musicSame, String musicConditioner,
                      String licenseFile, String noticeFile,
                      List<Settings> settings, List<License> licenses) {
            this.id = spec.id;
            this.spec = spec;
            this.textEncoder = textEncoder;
            this.vocab = vocab;
            this.sfxVariant = sfxVariant;
            this.sfxDit = sfxDit;
            this.sfxSame = sfxSame;
            this.sfxConditioner = sfxConditioner;
            this.musicVariant = musicVariant;
            this.musicDit = musicDit;
            this.musicSame = musicSame;
            this.musicConditioner = musicConditioner;
            this.licenseFile = licenseFile;
            this.noticeFile = noticeFile;
            this.settings = Collections.unmodifiableList(settings);
            this.licenses = Collections.unmodifiableList(licenses);
        }

        Settings defaults() {
            return settings.get(0);
        }

        /** The settings of that id, or the default ones. */
        Settings settings(String id) {
            for (Settings s : settings) if (s.id.equals(id)) return s;
            return defaults();
        }

        /** Maps "sfx"/"small-sfx" or "music"/"small-music" to the sa3.cpp variant name supported by this pack, or null. */
        String variantFor(String kind) {
            if (kind == null) return null;
            if (KIND_SFX.equals(kind) || VARIANT_SFX.equals(kind)) return sfxVariant;
            if (KIND_MUSIC.equals(kind) || VARIANT_MUSIC.equals(kind)) return musicVariant;
            return null;
        }

        /** How long the clip will be: as asked for, or the usual length when {@code asked} is 0, which is longer for music. */
        int seconds(String kind, int asked) {
            return settings(KIND_MUSIC.equals(kind) ? "long" : "default").clampSeconds(asked);
        }

        boolean supportsKind(String kind) {
            return variantFor(kind) != null;
        }

        /** Every file path this pack expects inside its folder, matching its bundled manifest. */
        List<String> files() {
            List<String> out = new ArrayList<>();
            for (String p : new String[] {
                    sfxDit, sfxSame, sfxConditioner,
                    musicDit, musicSame, musicConditioner,
                    textEncoder, vocab, licenseFile, noticeFile
            }) {
                if (p != null) out.add(p);
            }
            return Collections.unmodifiableList(out);
        }

        /** Where one of the paths above is, for the engine; null stays null. */
        static String in(File dir, String path) {
            return path == null ? null : new File(dir, path).getAbsolutePath();
        }
    }

    private static final String STABILITY_LICENSE = "Stability AI Community License";
    private static final String STABILITY_URL = "https://stability.ai/community-license";
    private static final String GEMMA_LICENSE = "Gemma Terms of Use";
    private static final String GEMMA_URL = "https://ai.google.dev/gemma/terms";

    private static final String T5_ENCODER = "t5gemma-b-b-ul2-encoder-0.3B-v1.0-F16.gguf";
    private static final String T5_VOCAB = "t5gemma-b-b-ul2-v1.0-vocab.gguf";
    private static final String SFX_DIT = "stable-audio-3-small-sfx-dit-0.5B-v1.0-Q8_0.gguf";
    private static final String SFX_SAME = "stable-audio-3-small-sfx-same-s-v1.0-Q8_0.gguf";
    private static final String SFX_COND = "stable-audio-3-small-sfx-conditioner-v1.0-F32.gguf";
    private static final String MUSIC_DIT = "stable-audio-3-small-music-dit-0.5B-v1.0-Q8_0.gguf";
    private static final String MUSIC_SAME = "stable-audio-3-small-music-same-s-v1.0-Q8_0.gguf";
    private static final String MUSIC_COND = "stable-audio-3-small-music-conditioner-v1.0-F32.gguf";

    /** Stable Audio 3 Small (SFX only, Q8_0 + F16 T5Gemma): 1.19 GB. Ambient and foley sound effects. */
    static final Model SA3_SMALL_SFX = new Model(
            ModelSpec.audio("sa3-small-sfx", "Stable Audio 3 Small (Sounds)", "Sound effects · 8 bits",
                    "sa3-small-sfx", "sa3-small-sfx.manifest.json",
                    "Smaller download. Sound effects and ambient loops only, described in English."),
            T5_ENCODER, T5_VOCAB,
            VARIANT_SFX, SFX_DIT, SFX_SAME, SFX_COND,
            null, null, null, null,
            "LICENSE.md", "NOTICE",
            Collections.singletonList(new Settings("default", 10, 2, 120, 44100, 2)),
            Arrays.asList(
                    new License("Stable Audio 3 Small (SFX)", STABILITY_LICENSE, STABILITY_URL, true),
                    new License("T5Gemma B-B UL2 (text encoder)", GEMMA_LICENSE, GEMMA_URL, true)));

    /**
     * Stable Audio 3 Small (SFX + Music, Q8_0 + shared F16 T5Gemma): 1.81 GB. Shares the 577 MB text encoder in one
     * folder so Dreamworld and chat can render both ambient sounds and background music without downloading it twice.
     */
    static final Model SA3_SMALL = new Model(
            ModelSpec.audio("sa3-small", "Stable Audio 3 Small (Sounds & Music)", "Sounds & music · 8 bits",
                    "sa3-small", "sa3-small.manifest.json",
                    "Sound effects and music sharing one text encoder. Recommended for Dreamworld."),
            T5_ENCODER, T5_VOCAB,
            VARIANT_SFX, SFX_DIT, SFX_SAME, SFX_COND,
            VARIANT_MUSIC, MUSIC_DIT, MUSIC_SAME, MUSIC_COND,
            "LICENSE.md", "NOTICE",
            Arrays.asList(
                    new Settings("default", 10, 2, 120, 44100, 2),
                    new Settings("long", 30, 2, 120, 44100, 2)),
            Arrays.asList(
                    new License("Stable Audio 3 Small (SFX & Music)", STABILITY_LICENSE, STABILITY_URL, true),
                    new License("T5Gemma B-B UL2 (text encoder)", GEMMA_LICENSE, GEMMA_URL, true)));

    private static final List<Model> ALL = Collections.unmodifiableList(Arrays.asList(SA3_SMALL_SFX, SA3_SMALL));

    /** Smallest first. */
    static List<Model> all() {
        return ALL;
    }

    /**
     * What the engine takes at its peak, in MB: 1,060 up to 30 seconds, 1,230 for one minute, 1,795 for two (small-music,
     * measured on a computer's processor).
     */
    static int memoryMb(int seconds) { return 1060 + Math.max(0, seconds - 40) * 10; }

    /** Whether a clip of this length fits into the free memory and leaves the phone some. The chat model is closed by then. */
    static boolean fits(int seconds, long freeMb, boolean low) { return !low && freeMb >= memoryMb(seconds) + 400; }

    static Model byId(String id) {
        for (Model m : ALL) if (m.id.equals(id)) return m;
        return null;
    }

    /**
     * Every file is in the folder at its size and those from other repos passed their SHA-256 here; the downloader
     * gives a file its name only after that check.
     */
    static boolean ready(File dir, ModelDownloader.Manifest manifest) {
        if (dir == null || manifest == null) return false;
        for (ModelDownloader.ManifestFile f : manifest.files) {
            File have = new File(dir, f.path);
            if (!have.isFile() || have.length() != f.size) return false;
        }
        return ModelDownloader.sourcedConfirmed(dir, manifest);
    }
}
