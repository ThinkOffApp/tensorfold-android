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

/** The picture models: their bundled manifests pass the model list's rules, and name every file the engine is given. */
public final class ImageModelsTest {
    private static int checks = 0;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static final Set<String> SAMPLERS = new HashSet<>(Arrays.asList("euler", "euler_a", "lcm"));

    public static void main(String[] args) throws Exception {
        for (ImageModels.Model m : ImageModels.all()) {
            String json = new String(Files.readAllBytes(Paths.get("app/src/main/assets", m.spec.manifestAsset)), StandardCharsets.UTF_8);
            JSONObject raw = new JSONObject(json);
            ModelList.checkManifest(raw, m.id);
            check(raw.getString("family").equals(m.id), m.id + ": family");
            check(raw.getString("name").equals(m.spec.label), m.id + ": name");
            check(raw.getJSONObject("license").getString("name").equals(m.licenses.get(0).name)
                    && raw.getJSONObject("license").getString("url").equals(m.licenses.get(0).url), m.id + ": licence");

            ModelDownloader.Manifest manifest = ModelDownloader.parseManifest(json);
            Set<String> paths = new HashSet<>(), used = new HashSet<>();
            for (ModelDownloader.ManifestFile f : manifest.files) {
                paths.add(f.path);
                check(manifest.fileUrl(f).matches("https://huggingface\\.co/[\\w.-]+/[\\w.-]+/resolve/[0-9a-f]{40}/.+"), manifest.fileUrl(f));
            }
            for (String p : new String[] {m.checkpoint, m.diffusion, m.textEncoder, m.vae, m.lora}) if (p != null) used.add(p);
            check(paths.equals(used), m.id + ": the files downloaded are " + paths + ", those used " + used);
            check((m.checkpoint != null) != (m.diffusion != null && m.textEncoder != null && m.vae != null), m.id + ": one file or three");

            Set<String> ids = new HashSet<>();
            for (ImageModels.Settings s : m.settings) {
                check(ids.add(s.id) && m.settings(s.id) == s, m.id + ": settings " + s.id);
                check(s.minSteps >= 1 && s.minSteps <= s.steps && s.steps <= s.maxSteps, m.id + ": steps");
                check(s.cfgScale >= 1f && SAMPLERS.contains(s.sampler), m.id + ": " + s.sampler);
                check(s.loraStrength == 0f || m.lora != null, m.id + ": a LoRA it does not have");
            }
            check(m.settings("no such") == m.defaults(), m.id + ": unknown settings");
            check(m.size % 64 == 0 && m.maxSize % 64 == 0 && m.size <= m.maxSize, m.id + ": size");
            for (ImageModels.License l : m.licenses) check(!l.part.isEmpty() && !l.name.isEmpty() && l.url.startsWith("https://"), l.part);

            // The downloader and its service find it by id; the model menu and the chats do not.
            check(ModelSpec.byId(m.id) == m.spec && ImageModels.byId(m.id) == m, m.id + ": by id");
            check(!ModelSpec.all().contains(m.spec), m.id + ": in the model menu");
            for (ModelSpec s : ModelSpec.all()) check(!s.dirName.equals(m.spec.dirName) && !s.id.equals(m.id), m.id + ": shares " + s.id);
        }
        check(ImageModels.byId("no such") == null && ModelSpec.byId("no such") == null && ModelSpec.byId(null) == null, "unknown id");
        check(ModelSpec.byId("qwen4") == ModelSpec.QWEN4, "chat models by id");
        check(ImageModels.Model.in(new File("/d"), null) == null, "no path");
        check(ImageModels.Model.in(new File("/d"), "a/b").endsWith("/d/a/b".replace('/', File.separatorChar)), "path");

        ready();
        System.out.println("ImageModelsTest: " + checks + " checks passed");
    }

    private static void put(File f, String text) throws Exception {
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Ready only with every file at its size, and the other repos' files marked as hashed. */
    private static void ready() throws Exception {
        String a = String.join("", Collections.nCopies(64, "a")), b = String.join("", Collections.nCopies(64, "b"));
        String rev = String.join("", Collections.nCopies(40, "1"));
        ModelDownloader.Manifest m = new ModelDownloader.Manifest("Demo", "owner/name", rev, "L", "", 5,
                Arrays.asList(new ModelDownloader.ManifestFile("one.gguf", 3, a),
                        new ModelDownloader.ManifestFile("sub/two.safetensors", 2, b, "other/name", rev)),
                Collections.<ModelDownloader.ManifestCopy>emptyList());
        File dir = Files.createTempDirectory("image-models").toFile();
        File one = new File(dir, "one.gguf"), two = new File(dir, "sub/two.safetensors"), mark = new File(dir, ModelDownloader.SOURCED_MARK);
        try {
            check(!ImageModels.ready(null, m) && !ImageModels.ready(dir, m), "ready with nothing");
            put(one, "123");
            put(new File(dir, "sub/two.safetensors.part"), "12");
            check(!ImageModels.ready(dir, m), "ready with a part");
            put(two, "12");
            check(!ImageModels.ready(dir, m), "ready before the check");
            put(mark, "sub/two.safetensors=" + b + "\ndraftHead=" + ModelDownloader.draftHeadKey(m) + "\n");
            check(ImageModels.ready(dir, m), "not ready with everything");
            put(one, "12");
            check(!ImageModels.ready(dir, m), "ready with a short file");
        } finally {
            for (File f : new File[] {one, two, new File(dir, "sub/two.safetensors.part"), mark, new File(dir, "sub"), dir}) f.delete();
        }
    }
}
