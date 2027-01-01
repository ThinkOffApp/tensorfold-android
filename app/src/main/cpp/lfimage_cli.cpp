#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <sys/stat.h>

#include "stable-diffusion.h"

#define STB_IMAGE_IMPLEMENTATION
#include "stb_image.h"
#define STB_IMAGE_WRITE_IMPLEMENTATION
#include "stb_image_write.h"

namespace {

int file_exists(const char* path) {
    struct stat st;
    return stat(path, &st) == 0 && S_ISREG(st.st_mode);
}

int find_first(const char* dir, const char* const* rels, size_t n, char* out, size_t out_sz) {
    for (size_t i = 0; i < n; ++i) {
        int w = snprintf(out, out_sz, "%s/%s", dir, rels[i]);
        if (w > 0 && static_cast<size_t>(w) < out_sz && file_exists(out)) return 1;
    }
    out[0] = '\0';
    return 0;
}

void log_mem(const char* phase) {
    long rss_kb = -1, hwm_kb = -1;
    FILE* f = fopen("/proc/self/status", "r");
    if (f) {
        char line[256];
        while (fgets(line, sizeof(line), f)) {
            if (strncmp(line, "VmRSS:", 6) == 0) sscanf(line + 6, "%ld", &rss_kb);
            else if (strncmp(line, "VmHWM:", 6) == 0) sscanf(line + 6, "%ld", &hwm_kb);
        }
        fclose(f);
    }
    fprintf(stderr, "[lfimage-cli] mem[%s]: VmRSS=%.1f MB VmHWM=%.1f MB\n",
            phase, rss_kb >= 0 ? rss_kb / 1024.0 : -1.0, hwm_kb >= 0 ? hwm_kb / 1024.0 : -1.0);
}

struct prog_state_t {
    char last_stage[64];
};

void on_progress(const sd_generation_progress_t* p, void* data) {
    auto* s = static_cast<prog_state_t*>(data);
    if (!p || !s) return;
    if (p->stage && strcmp(p->stage, s->last_stage) != 0) {
        snprintf(s->last_stage, sizeof(s->last_stage), "%s", p->stage);
        log_mem(p->stage);
    }
    if (p->stage && strcmp(p->stage, "sampling") == 0) {
        fprintf(stderr, "[lfimage-cli] step %lld/%lld\n",
                static_cast<long long>(p->completed), static_cast<long long>(p->total));
    }
}

void on_log(enum sd_log_level_t level, const char* text, void* data) {
    (void)data;
    if (level >= SD_LOG_INFO && text) {
        fprintf(stderr, "[sd] %s", text);
    }
}

}  // namespace

int main(int argc, char** argv) {
    const char* kind = "sd15";
    const char* model_dir = nullptr;
    const char* prompt = "a friendly orange cat sitting on a wooden pier by a calm lake, sunlight";
    const char* out_png = "out.png";
    const char* ref_png = nullptr;
    const char* backend = "vulkan";
    const char* params_backend = nullptr;
    const char* max_vram = nullptr;
    const char* max_ram = nullptr;
    int mmap_override = -1;
    int no_prefetch = -1;
    int width = 512, height = 512, steps = 4, repeat = 1, threads = 6;
    int64_t seed = 42;

    for (int i = 1; i < argc; ++i) {
        if (strcmp(argv[i], "--kind") == 0 && i + 1 < argc) kind = argv[++i];
        else if (strcmp(argv[i], "--model-dir") == 0 && i + 1 < argc) model_dir = argv[++i];
        else if (strcmp(argv[i], "--prompt") == 0 && i + 1 < argc) prompt = argv[++i];
        else if (strcmp(argv[i], "--out") == 0 && i + 1 < argc) out_png = argv[++i];
        else if (strcmp(argv[i], "--ref") == 0 && i + 1 < argc) ref_png = argv[++i];
        else if (strcmp(argv[i], "--backend") == 0 && i + 1 < argc) backend = argv[++i];
        else if (strcmp(argv[i], "--params-backend") == 0 && i + 1 < argc) params_backend = argv[++i];
        else if (strcmp(argv[i], "--max-vram") == 0 && i + 1 < argc) max_vram = argv[++i];
        else if (strcmp(argv[i], "--max-ram") == 0 && i + 1 < argc) max_ram = argv[++i];
        else if (strcmp(argv[i], "--mmap") == 0) mmap_override = 1;
        else if (strcmp(argv[i], "--no-mmap") == 0) mmap_override = 0;
        else if (strcmp(argv[i], "--no-prefetch") == 0) no_prefetch = 1;
        else if (strcmp(argv[i], "--prefetch") == 0) no_prefetch = 0;
        else if (strcmp(argv[i], "--width") == 0 && i + 1 < argc) width = atoi(argv[++i]);
        else if (strcmp(argv[i], "--height") == 0 && i + 1 < argc) height = atoi(argv[++i]);
        else if (strcmp(argv[i], "--steps") == 0 && i + 1 < argc) steps = atoi(argv[++i]);
        else if (strcmp(argv[i], "--seed") == 0 && i + 1 < argc) seed = atoll(argv[++i]);
        else if (strcmp(argv[i], "--repeat") == 0 && i + 1 < argc) repeat = atoi(argv[++i]);
        else if (strcmp(argv[i], "--threads") == 0 && i + 1 < argc) threads = atoi(argv[++i]);
        else {
            fprintf(stderr, "Unknown or incomplete option: %s\n", argv[i]);
            return 2;
        }
    }

    if (!model_dir) {
        fprintf(stderr, "Usage: lfimage-cli --kind flux2-klein-4b|sd15|sd15-fine --model-dir DIR [--steps 4] [--out out.png] [--repeat 1]\n");
        return 2;
    }

    if (strcmp(backend, "cpu") != 0) {
        setenv("GGML_VK_DISABLE_COOPMAT", "1", 0);
        setenv("GGML_VK_DISABLE_COOPMAT2", "1", 0);
        setenv("GGML_VK_DISABLE_INTEGER_DOT_PRODUCT", "1", 0);
        setenv("GGML_VK_MAX_NODES_PER_SUBMIT", "8", 0);
    }

    sd_set_log_callback(on_log, nullptr, false);
    log_mem("start");

    bool is_klein = (strcmp(kind, "flux2-klein-4b") == 0 || strcmp(kind, "klein") == 0);
    bool is_fine  = (strcmp(kind, "sd15-fine") == 0);
    char lora_path[1024] = "";
    int has_lora = 0;

    sd_ctx_opt_t* copt = sd_ctx_opt_create();
    sd_status_t st = sd_opt_set_int(copt, "n_threads", threads);
    if (st == SD_STATUS_OK) st = sd_opt_set_bool(copt, "diffusion_flash_attn", true);
    if (st == SD_STATUS_OK) st = sd_opt_set_bool(copt, "run_once", is_klein);
    if (st == SD_STATUS_OK) st = sd_opt_set_string(copt, "lora_apply_mode", "auto");
    if (st == SD_STATUS_OK) st = sd_opt_set_string(copt, "backend", backend);
    if (is_klein) {
        bool use_mmap = (mmap_override >= 0) ? (mmap_override != 0) : false;
        bool dis_pref = (no_prefetch >= 0) ? (no_prefetch != 0) : true;
        if (st == SD_STATUS_OK) st = sd_opt_set_bool(copt, "enable_mmap", use_mmap);
        if (st == SD_STATUS_OK) st = sd_opt_set_bool(copt, "disable_prefetch", dis_pref);
        if (st == SD_STATUS_OK) st = sd_opt_set_string(copt, "params_backend", params_backend ? params_backend : "disk");
        if (st == SD_STATUS_OK) st = sd_opt_set_string(copt, "max_vram", max_vram ? max_vram : "2.8");
        if (st == SD_STATUS_OK) st = sd_opt_set_string(copt, "max_ram", max_ram ? max_ram : "2.8");
    } else {
        bool use_mmap = (mmap_override >= 0) ? (mmap_override != 0) : true;
        if (st == SD_STATUS_OK) st = sd_opt_set_bool(copt, "enable_mmap", use_mmap);
        if (params_backend && st == SD_STATUS_OK) st = sd_opt_set_string(copt, "params_backend", params_backend);
        if (max_vram && st == SD_STATUS_OK) st = sd_opt_set_string(copt, "max_vram", max_vram);
        if (max_ram && st == SD_STATUS_OK) st = sd_opt_set_string(copt, "max_ram", max_ram);
    }

    if (is_klein) {
        char diff_p[1024], llm_p[1024], vae_p[1024];
        const char* dc[] = { "flux-2-klein-4b-Q4_0.gguf" };
        const char* lc[] = { "Qwen3-4B-Q4_K_M.gguf" };
        const char* vc[] = { "split_files/vae/flux2-vae.safetensors", "flux2-klein-vae.safetensors", "vae/diffusion_pytorch_model.safetensors" };
        if (!find_first(model_dir, dc, 1, diff_p, sizeof(diff_p)) ||
            !find_first(model_dir, lc, 1, llm_p, sizeof(llm_p)) ||
            !find_first(model_dir, vc, 3, vae_p, sizeof(vae_p))) {
            fprintf(stderr, "Missing klein files in %s\n", model_dir);
            return 3;
        }
        if (st == SD_STATUS_OK) st = sd_opt_set_string(copt, "diffusion_model_path", diff_p);
        if (st == SD_STATUS_OK) st = sd_opt_set_string(copt, "llm_path", llm_p);
        if (st == SD_STATUS_OK) st = sd_opt_set_string(copt, "vae_path", vae_p);
    } else {
        char ckpt_p[1024];
        const char* cc[] = { "stable-diffusion-v1-5-pruned-emaonly-Q8_0.gguf", "sd-v1-5-pruned-emaonly-Q8_0.gguf" };
        const char* lc[] = { "pytorch_lora_weights.safetensors", "lcm-lora-sdv1-5.safetensors" };
        if (!find_first(model_dir, cc, 2, ckpt_p, sizeof(ckpt_p))) {
            fprintf(stderr, "Missing sd15 gguf in %s\n", model_dir);
            return 3;
        }
        has_lora = find_first(model_dir, lc, 2, lora_path, sizeof(lora_path));
        if (st == SD_STATUS_OK) st = sd_opt_set_string(copt, "model_path", ckpt_p);
    }

    auto t0 = std::chrono::steady_clock::now();
    sd_ctx_t* ctx = nullptr;
    if (st == SD_STATUS_OK) st = sd_ctx_create(copt, &ctx);
    sd_opt_free(copt);
    if (st != SD_STATUS_OK || !ctx) {
        fprintf(stderr, "sd_ctx_create failed (%d): %s\n", static_cast<int>(st), sd_get_last_error());
        return 4;
    }
    auto t_open = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    fprintf(stderr, "[lfimage-cli] ctx open: %.2fs (kind=%s backend=%s)\n", t_open, kind, backend);
    log_mem("after_open");

    prog_state_t pstate;
    memset(&pstate, 0, sizeof(pstate));
    sd_progress_options_t popt;
    memset(&popt, 0, sizeof(popt));
    popt.console_progress = false;
    sd_ctx_set_progress_callback(ctx, on_progress, &pstate, &popt);

    for (int r = 0; r < repeat; ++r) {
        sd_img_gen_opt_t* gopt = sd_img_gen_opt_create();
        st = sd_opt_set_string(gopt, "prompt", prompt);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(gopt, "width", width);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(gopt, "height", height);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(gopt, "sample.steps", steps);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(gopt, "seed", seed + r);
        if (st == SD_STATUS_OK) st = sd_opt_set_bool(gopt, "vae_tiling.enabled", true);

        if (is_klein) {
            if (st == SD_STATUS_OK) st = sd_opt_set_string(gopt, "sample.method", "euler");
            if (st == SD_STATUS_OK) st = sd_opt_set_float(gopt, "sample.guidance.txt_cfg", 1.0);
        } else if (!is_fine && steps <= 8 && has_lora) {
            sd_lora_t lora{false, 1.0f, lora_path};
            if (st == SD_STATUS_OK) st = sd_opt_set_loras(gopt, "loras", &lora, 1);
            if (st == SD_STATUS_OK) st = sd_opt_set_string(gopt, "sample.method", "lcm");
            if (st == SD_STATUS_OK) st = sd_opt_set_float(gopt, "sample.guidance.txt_cfg", 1.0);
        } else {
            if (st == SD_STATUS_OK) st = sd_opt_set_string(gopt, "sample.method", "euler_a");
            if (st == SD_STATUS_OK) st = sd_opt_set_float(gopt, "sample.guidance.txt_cfg", 7.0);
        }

        if (st == SD_STATUS_OK && ref_png) {
            int rw = 0, rh = 0, rc = 0;
            unsigned char* rdata = stbi_load(ref_png, &rw, &rh, &rc, 3);
            if (!rdata) {
                fprintf(stderr, "Failed to load ref image %s\n", ref_png);
                sd_opt_free(gopt);
                sd_ctx_free(ctx);
                return 7;
            }
            int64_t rshape[3] = {3, rw, rh};
            sd_tensor_t* rt = sd_tensor_create(SD_TENSOR_U8, 3, rshape, rdata,
                                               static_cast<size_t>(rw) * rh * 3);
            stbi_image_free(rdata);
            if (!rt) {
                fprintf(stderr, "sd_tensor_create failed for ref image\n");
                sd_opt_free(gopt);
                sd_ctx_free(ctx);
                return 7;
            }
            const sd_tensor_t* refs[1] = { rt };
            st = sd_opt_set_tensors(gopt, "ref_images", refs, 1);
            sd_tensor_free(rt);
        }

        auto tg0 = std::chrono::steady_clock::now();
        sd_result_t* res = nullptr;
        if (st == SD_STATUS_OK) st = sd_generate_image(ctx, gopt, &res);
        sd_opt_free(gopt);
        auto tg = std::chrono::duration<double>(std::chrono::steady_clock::now() - tg0).count();

        if (st != SD_STATUS_OK || !res || sd_result_get_image_count(res) == 0) {
            fprintf(stderr, "run %d failed (%d): %s\n", r + 1, static_cast<int>(st), sd_get_last_error());
            sd_result_free(res);
            sd_ctx_free(ctx);
            return 5;
        }
        fprintf(stderr, "[lfimage-cli] run %d/%d done in %.2fs (%dx%d, %d steps)\n",
                r + 1, repeat, tg, width, height, steps);
        log_mem("after_gen");

        if (r == repeat - 1) {
            const sd_tensor_t* img = sd_result_get_image(res, 0);
            int c = static_cast<int>(sd_tensor_dim(img, 0));
            int w = static_cast<int>(sd_tensor_dim(img, 1));
            int ht = static_cast<int>(sd_tensor_dim(img, 2));
            if (!stbi_write_png(out_png, w, ht, c, sd_tensor_data(img), w * c, nullptr)) {
                fprintf(stderr, "Failed to write %s\n", out_png);
                sd_result_free(res);
                sd_ctx_free(ctx);
                return 6;
            }
            fprintf(stderr, "[lfimage-cli] saved %s (%dx%d)\n", out_png, w, ht);
        }
        sd_result_free(res);
    }

    sd_ctx_free(ctx);
    log_mem("after_close");
    return 0;
}
