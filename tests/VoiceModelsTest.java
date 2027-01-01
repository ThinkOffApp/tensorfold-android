package com.thinkoff.tensorfold;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;

/** The story voice: its bundled file list, which phones are offered it, and that no other list holds it. */
public final class VoiceModelsTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        ModelSpec voice = VoiceModels.CARAMEL;
        String json = new String(Files.readAllBytes(Paths.get("app/src/main/assets", voice.manifestAsset)), StandardCharsets.UTF_8);
        JSONObject raw = new JSONObject(json);
        ModelList.checkManifest(raw, voice.id);
        check(raw.getString("family").equals(voice.id) && raw.getString("name").equals(voice.label), "name");
        check(raw.getJSONObject("license").getString("name").equals(VoiceModels.LICENSE)
                && raw.getJSONObject("license").getString("url").equals(VoiceModels.LICENSE_URL), "licence");
        ModelDownloader.Manifest manifest = ModelDownloader.parseManifest(json);
        Set<String> paths = new HashSet<>();
        for (ModelDownloader.ManifestFile f : manifest.files) {
            paths.add(f.path);
            check(manifest.fileUrl(f).matches("https://huggingface\\.co/[\\w.-]+/[\\w.-]+/resolve/[0-9a-f]{40}/.+"), manifest.fileUrl(f));
        }
        check(paths.contains("LICENSE") && paths.contains("NOTICE") && !manifest.attribution.isEmpty(), "licence and notice come with it");

        check(ModelSpec.byId(voice.id) == voice, "the downloader finds it by its id");
        check(ModelSpec.byId("no such") == null && ModelSpec.byId(null) == null, "unknown id");
        check(!ModelSpec.all().contains(voice), "no chat model");
        Set<String> others = new HashSet<>();
        for (ModelSpec s : ModelSpec.all()) { others.add(s.id); others.add(s.dirName); }
        for (ImageModels.Model m : ImageModels.all()) { others.add(m.id); others.add(m.spec.dirName); }
        for (AudioModels.Model m : AudioModels.all()) { others.add(m.id); others.add(m.spec.dirName); }
        check(!others.contains(voice.id) && !others.contains(voice.dirName), "a folder of its own");

        long gib = 1L << 30;
        check(VoiceModels.fits(72 * gib / 10, 29) && VoiceModels.fits(11 * gib, 36), "8 GB and more");
        check(!VoiceModels.fits(11 * gib, 28), "never on Android 9");
        check(!VoiceModels.fits(55 * gib / 10, 36) && !VoiceModels.fits(0, 36), "not with 6 GB, and not when the phone does not say");
        check(VoiceModels.threads(8) == 6 && VoiceModels.threads(6) == 5 && VoiceModels.threads(1) == 1 && VoiceModels.threads(12) == 6, "threads");
        File libraries = Files.createTempDirectory("voice-libraries").toFile();
        for (String name : new String[]{"jni", "base", "dot", "i8mm"}) {
            check(!VoiceModels.built(libraries), "not offered before " + name);
            new File(libraries, "libcaramel_" + name + ".so").createNewFile();
        }
        check(VoiceModels.built(libraries), "all four parts of the engine");
        System.out.println("VoiceModelsTest: " + checks + " checks passed");
    }
}
