package com.thinkoff.tensorfold;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The models that draw pictures on the phone, for stable-diffusion.cpp: which files each one is, the settings it draws
 * with, and its licences. Their files are listed in a bundled manifest like a chat model's and come with the same
 * downloader: DownloadService.start(context, model.spec), or ModelDownloader.get(context, model.spec).
 *
 * Each has a ModelSpec, so its folder, download and removal work as for the others, but it is not in ModelSpec.all():
 * no chat runs on it, and it is not in the model menu. Settings are those of the models' own pages and of
 * stable-diffusion.cpp's guides (docs/models/flux2.md, docs/models/lcm.md); none was measured on a phone yet.
 */
final class ImageModels {
    private ImageModels() {}

    /** One way to draw. The sampler has stable-diffusion.cpp's name; its scheduler is the one that goes with the model. */
    static final class Settings {
        /** "fast" or "fine", to keep the person's choice. */
        final String id;
        final int steps;
        final int minSteps;
        final int maxSteps;
        /** 1 means no guidance: a step costs half as much, and a negative prompt does nothing. */
        final float cfgScale;
        final String sampler;
        /** How strongly the model's LoRA is applied; 0 when it is not used (then it is not loaded either). */
        final float loraStrength;

        private Settings(String id, int steps, int minSteps, int maxSteps, float cfgScale, String sampler, float loraStrength) {
            this.id = id;
            this.steps = steps;
            this.minSteps = minSteps;
            this.maxSteps = maxSteps;
            this.cfgScale = cfgScale;
            this.sampler = sampler;
            this.loraStrength = loraStrength;
        }
    }

    /** A licence to name and link on the About page. */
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
        /** Paths under the model's folder, null for what the model does not have. */
        final String checkpoint;      // everything in one file: --model
        final String diffusion;       // --diffusion-model
        final String textEncoder;     // --llm
        final String vae;             // --vae
        final String lora;
        /** Width and height to draw at first, and the most the model was made for. */
        final int size;
        final int maxSize;
        /** The first one is used unless the person picks another. */
        final List<Settings> settings;
        final List<License> licenses;

        private Model(ModelSpec spec, String checkpoint, String diffusion, String textEncoder, String vae, String lora,
                      int size, int maxSize, List<Settings> settings, List<License> licenses) {
            this.id = spec.id;
            this.spec = spec;
            this.checkpoint = checkpoint;
            this.diffusion = diffusion;
            this.textEncoder = textEncoder;
            this.vae = vae;
            this.lora = lora;
            this.size = size;
            this.maxSize = maxSize;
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

        /** Where one of the paths above is, for the engine; null stays null. */
        static String in(File dir, String path) {
            return path == null ? null : new File(dir, path).getAbsolutePath();
        }
    }

    private static final String APACHE = "Apache License 2.0";

    /** FLUX.2 klein 4B (Black Forest Labs) in Q4_0, with Qwen3-4B as its text encoder: 5.3 GB. The better pictures. */
    static final Model KLEIN = new Model(
            ModelSpec.image("flux2-klein-4b", "FLUX.2 klein 4B", "4B pictures · 4 bits", "flux2-klein-4b",
                    "flux2-klein-4b.manifest.json", "The better pictures, and it follows longer descriptions. A large download."),
            null, "flux-2-klein-4b-Q4_0.gguf", "Qwen3-4B-Q4_K_M.gguf", "vae/diffusion_pytorch_model.safetensors", null,
            512, 1024,
            Collections.singletonList(new Settings("fast", 4, 4, 8, 1f, "euler", 0f)),
            Arrays.asList(
                    new License("FLUX.2 [klein] 4B and its VAE", APACHE, "https://huggingface.co/black-forest-labs/FLUX.2-klein-4B/blob/main/LICENSE.md", false),
                    new License("Qwen3-4B (text encoder)", APACHE, "https://huggingface.co/Qwen/Qwen3-4B/blob/main/LICENSE", false)));

    /**
     * Stable Diffusion 1.5 in Q8_0, one file with its text encoder and VAE, and the LCM-LoRA that draws in a few steps:
     * 1.9 GB. The LoRA is applied while drawing, since the weights are quantized (stable-diffusion.cpp's "auto").
     */
    static final Model SD15 = new Model(
            ModelSpec.image("sd15", "Stable Diffusion 1.5", "Small pictures · 8 bits", "sd15",
                    "sd15.manifest.json", "The smaller download. For simple pictures, described in English."),
            "stable-diffusion-v1-5-pruned-emaonly-Q8_0.gguf", null, null, null, "pytorch_lora_weights.safetensors",
            512, 768,
            Arrays.asList(
                    new Settings("fast", 4, 2, 8, 1f, "lcm", 1f),
                    new Settings("fine", 20, 10, 40, 7f, "euler_a", 0f)),
            Arrays.asList(
                    new License("Stable Diffusion 1.5", "CreativeML Open RAIL-M", "https://huggingface.co/spaces/CompVis/stable-diffusion-license", true),
                    new License("LCM-LoRA for SD 1.5", "CreativeML Open RAIL++-M", "https://huggingface.co/stabilityai/stable-diffusion-xl-base-1.0/blob/main/LICENSE.md", true)));

    private static final List<Model> ALL = Collections.unmodifiableList(Arrays.asList(SD15, KLEIN));

    /** Smallest first. */
    static List<Model> all() {
        return ALL;
    }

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
