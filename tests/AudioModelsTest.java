package com.thinkoff.tensorfold;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** The audio models: their bundled manifests pass the model list's rules, carry licences/notices, and match sa3.cpp files. */
public final class AudioModelsTest {
    private static int checks = 0;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        long prevBytes = -1;
        for (AudioModels.Model m : AudioModels.all()) {
            String json = new String(Files.readAllBytes(Paths.get("app/src/main/assets", m.spec.manifestAsset)), StandardCharsets.UTF_8);
            JSONObject raw = new JSONObject(json);
            ModelList.checkManifest(raw, m.id);
            check(raw.getString("family").equals(m.id), m.id + ": family");
            check(raw.getString("name").equals(m.spec.label), m.id + ": name");
            check(raw.getJSONObject("license").getString("name").equals(m.licenses.get(0).name)
                    && raw.getJSONObject("license").getString("url").equals(m.licenses.get(0).url), m.id + ": licence");

            ModelDownloader.Manifest manifest = ModelDownloader.parseManifest(json);
            check(manifest.totalBytes > prevBytes, m.id + ": smallest first");
            prevBytes = manifest.totalBytes;

            Set<String> paths = new HashSet<>(), used = new HashSet<>(m.files());
            for (ModelDownloader.ManifestFile f : manifest.files) {
                paths.add(f.path);
                check(manifest.fileUrl(f).matches("https://huggingface\\.co/[\\w.-]+/[\\w.-]+/resolve/[0-9a-f]{40}/.+"), manifest.fileUrl(f));
            }
            check(paths.equals(used), m.id + ": manifest files " + paths + " != AudioModels files " + used);
            check(paths.contains("LICENSE.md") && paths.contains("NOTICE"), m.id + ": licence and notice travel with download");
            check(m.textEncoder != null && m.vocab != null, m.id + ": shared text encoder");
            check(m.sfxVariant != null && m.sfxDit != null && m.sfxSame != null && m.sfxConditioner != null, m.id + ": sfx files");

            // Check Stability AI & Gemma attribution notices are present in manifest attribution.
            String attr = manifest.attribution;
            check(attr.contains("Powered by Stability AI"), m.id + ": Powered by Stability AI");
            check(attr.contains("Stability AI Community License"), m.id + ": Stability AI notice");
            check(attr.contains("ai.google.dev/gemma/terms"), m.id + ": Gemma notice");

            // Both licences carry use restrictions so the app shows terms before first download.
            check(m.licenses.size() == 2, m.id + ": 2 licences");
            for (AudioModels.License l : m.licenses) {
                check(!l.part.isEmpty() && !l.name.isEmpty() && l.url.startsWith("https://") && l.useRestrictions, l.part);
            }

            Set<String> ids = new HashSet<>();
            for (AudioModels.Settings s : m.settings) {
                check(ids.add(s.id) && m.settings(s.id) == s, m.id + ": settings " + s.id);
                check(s.minSeconds >= 2 && s.minSeconds <= s.defaultSeconds && s.defaultSeconds <= s.maxSeconds && s.maxSeconds <= 120, m.id + ": seconds");
                check(s.sampleRate == 44100 && s.channels == 2, m.id + ": audio format");
                check(s.clampSeconds(0) == s.defaultSeconds, m.id + ": clamp 0");
                check(s.clampSeconds(1) == s.minSeconds, m.id + ": clamp min");
                check(s.clampSeconds(500) == s.maxSeconds, m.id + ": clamp max");
                check(s.clampSeconds(15) == 15, m.id + ": clamp 15");
            }
            check(m.settings("no such") == m.defaults(), m.id + ": unknown settings");

            // Downloader resolves by id; chat menu does not list audio models; no dir/id collision with chat or image models.
            check(ModelSpec.byId(m.id) == m.spec && AudioModels.byId(m.id) == m, m.id + ": by id");
            check(!ModelSpec.all().contains(m.spec), m.id + ": in chat model menu");
            for (ModelSpec s : ModelSpec.all()) {
                check(!s.dirName.equals(m.spec.dirName) && !s.id.equals(m.id), m.id + ": collides with chat " + s.id);
            }
            for (ImageModels.Model img : ImageModels.all()) {
                check(!img.spec.dirName.equals(m.spec.dirName) && !img.id.equals(m.id), m.id + ": collides with image " + img.id);
            }
        }

        // Variant routing checks.
        check("small-sfx".equals(AudioModels.SA3_SMALL_SFX.variantFor("sfx")), "sfx-only sfx");
        check("small-sfx".equals(AudioModels.SA3_SMALL_SFX.variantFor("small-sfx")), "sfx-only small-sfx");
        check(!AudioModels.SA3_SMALL_SFX.supportsKind("music") && AudioModels.SA3_SMALL_SFX.variantFor("small-music") == null, "sfx-only no music");
        check("small-sfx".equals(AudioModels.SA3_SMALL.variantFor("sfx")), "combined sfx");
        check("small-music".equals(AudioModels.SA3_SMALL.variantFor("music")), "combined music");
        check("small-music".equals(AudioModels.SA3_SMALL.variantFor("small-music")), "combined small-music");
        check(AudioModels.SA3_SMALL.variantFor("voice") == null && AudioModels.SA3_SMALL.variantFor(null) == null, "unknown variant");

        check(AudioModels.byId("no such") == null && ModelSpec.byId("no such") == null && ModelSpec.byId(null) == null, "unknown id");
        check(ModelSpec.byId("flux2-klein-4b") == ImageModels.KLEIN.spec, "image models still resolve");
        check(AudioModels.Model.in(new File("/d"), null) == null, "no path");
        check(AudioModels.Model.in(new File("/d"), "a.gguf").endsWith("/d/a.gguf".replace('/', File.separatorChar)), "path");

        // Free memory: a short clip in 1,460 MB, two minutes in 2,260 MB, nothing when Android is short of memory already.
        check(AudioModels.fits(10, 1500, false) && AudioModels.fits(30, 1500, false) && !AudioModels.fits(10, 1400, false), "short clip");
        check(AudioModels.fits(120, 2300, false) && !AudioModels.fits(120, 2200, false), "long clip");
        check(!AudioModels.fits(10, 9000, true), "phone low on memory");
        check(AudioModels.SA3_SMALL_SFX.seconds("sfx", 0) == 10 && AudioModels.SA3_SMALL.seconds("music", 0) == 30
                && AudioModels.SA3_SMALL.seconds("music", 20) == 20 && AudioModels.SA3_SMALL.seconds("sfx", 500) == 120, "length of a clip");

        ready();
        System.out.println("AudioModelsTest: " + checks + " checks passed");
    }

    private static void put(File f, String text) throws Exception {
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Ready only when every file is present at exact size and cross-repo files are hash-marked. */
    private static void ready() throws Exception {
        String a = String.join("", Collections.nCopies(64, "a")), b = String.join("", Collections.nCopies(64, "b"));
        String rev = String.join("", Collections.nCopies(40, "2"));
        ModelDownloader.Manifest m = new ModelDownloader.Manifest("Demo Audio", "owner/sfx", rev, "L", "", 5,
                Arrays.asList(new ModelDownloader.ManifestFile("sfx.gguf", 3, a),
                        new ModelDownloader.ManifestFile("t5.gguf", 2, b, "owner/t5", rev)),
                Collections.<ModelDownloader.ManifestCopy>emptyList());
        File dir = Files.createTempDirectory("audio-models").toFile();
        File one = new File(dir, "sfx.gguf"), two = new File(dir, "t5.gguf"), mark = new File(dir, ModelDownloader.SOURCED_MARK);
        try {
            check(!AudioModels.ready(null, m) && !AudioModels.ready(dir, m), "ready with nothing");
            put(one, "123");
            put(two, "12");
            check(!AudioModels.ready(dir, m), "ready before sourced hash mark");
            put(mark, "t5.gguf=" + b + "\ndraftHead=" + ModelDownloader.draftHeadKey(m) + "\n");
            check(AudioModels.ready(dir, m), "not ready with everything");
            put(one, "12");
            check(!AudioModels.ready(dir, m), "ready with short file");
        } finally {
            for (File f : new File[] {one, two, mark, dir}) f.delete();
        }
    }
}
