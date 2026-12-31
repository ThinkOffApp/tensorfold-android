#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>

#ifdef __ANDROID__
#include <android/log.h>
#define LF_LOGI(fmt, ...) do { \
    __android_log_print(ANDROID_LOG_INFO, "lfimage", fmt, ##__VA_ARGS__); \
    fprintf(stderr, "[lfimage] " fmt "\n", ##__VA_ARGS__); \
} while (0)
#define LF_LOGE(fmt, ...) do { \
    __android_log_print(ANDROID_LOG_ERROR, "lfimage", fmt, ##__VA_ARGS__); \
    fprintf(stderr, "[lfimage ERROR] " fmt "\n", ##__VA_ARGS__); \
} while (0)
#else
#define LF_LOGI(fmt, ...) fprintf(stderr, "[lfimage] " fmt "\n", ##__VA_ARGS__)
#define LF_LOGE(fmt, ...) fprintf(stderr, "[lfimage ERROR] " fmt "\n", ##__VA_ARGS__)
#endif

#include "stable-diffusion.h"

#define STB_IMAGE_IMPLEMENTATION
#include "stb_image.h"
#define STB_IMAGE_WRITE_IMPLEMENTATION
#include "stb_image_write.h"

namespace {

enum lf_kind_t {
    KIND_KLEIN = 1,
    KIND_SD15 = 2,
    KIND_SD15_FINE = 3,
};

struct lf_image_handle_t {
    sd_ctx_t* ctx;
    lf_kind_t kind;
    char lora_path[1024];
    int has_lora;
    char backend[32];
};

thread_local char g_last_error[512] = "";

void set_error(const char* msg) {
    if (!msg) {
        g_last_error[0] = '\0';
        return;
    }
    snprintf(g_last_error, sizeof(g_last_error), "%s", msg);
    LF_LOGE("%s", g_last_error);
}

void log_memory(const char* phase) {
    long rss_kb = -1;
    long hwm_kb = -1;
    FILE* f = fopen("/proc/self/status", "r");
    if (f) {
        char line[256];
        while (fgets(line, sizeof(line), f)) {
            if (strncmp(line, "VmRSS:", 6) == 0) {
                sscanf(line + 6, "%ld", &rss_kb);
            } else if (strncmp(line, "VmHWM:", 6) == 0) {
                sscanf(line + 6, "%ld", &hwm_kb);
            }
        }
        fclose(f);
    }
    if (rss_kb >= 0) {
        LF_LOGI("mem[%s]: VmRSS=%.1f MB VmHWM=%.1f MB",
                phase, rss_kb / 1024.0, hwm_kb >= 0 ? hwm_kb / 1024.0 : -1.0);
    }
}

int file_exists(const char* path) {
    struct stat st;
    return stat(path, &st) == 0 && S_ISREG(st.st_mode);
}

int find_first(const char* dir, const char* const* rels, size_t n, char* out, size_t out_sz) {
    for (size_t i = 0; i < n; ++i) {
        int w = snprintf(out, out_sz, "%s/%s", dir, rels[i]);
        if (w > 0 && static_cast<size_t>(w) < out_sz && file_exists(out)) {
            return 1;
        }
    }
    out[0] = '\0';
    return 0;
}

int parse_kind(const char* kind_str, lf_kind_t* out) {
    if (!kind_str) return 0;
    if (strcmp(kind_str, "flux2-klein-4b") == 0 || strcmp(kind_str, "klein") == 0) {
        *out = KIND_KLEIN;
        return 1;
    }
    if (strcmp(kind_str, "sd15") == 0 || strcmp(kind_str, "sd15-fast") == 0) {
        *out = KIND_SD15;
        return 1;
    }
    if (strcmp(kind_str, "sd15-fine") == 0) {
        *out = KIND_SD15_FINE;
        return 1;
    }
    return 0;
}

void apply_adreno_vulkan_workarounds() {
    /* Adreno Vulkan driver crashes in CoopMatLayoutNode::getUseCommonMask and hangs on integer dot product. */
    setenv("GGML_VK_DISABLE_COOPMAT", "1", 0);
    setenv("GGML_VK_DISABLE_COOPMAT2", "1", 0);
    setenv("GGML_VK_DISABLE_INTEGER_DOT_PRODUCT", "1", 0);
    setenv("GGML_VK_MAX_NODES_PER_SUBMIT", "8", 0);
}

sd_status_t configure_common_ctx(sd_ctx_opt_t* opt, const char* backend, bool is_klein) {
    sd_status_t st;
    if ((st = sd_opt_set_int(opt, "n_threads", 6)) != SD_STATUS_OK) return st;
    if ((st = sd_opt_set_bool(opt, "diffusion_flash_attn", true)) != SD_STATUS_OK) return st;
    if ((st = sd_opt_set_bool(opt, "run_once", is_klein)) != SD_STATUS_OK) return st;
    if ((st = sd_opt_set_string(opt, "lora_apply_mode", "auto")) != SD_STATUS_OK) return st;
    if (backend && backend[0]) {
        if ((st = sd_opt_set_string(opt, "backend", backend)) != SD_STATUS_OK) return st;
    }
    if (is_klein) {
        /* Keep peak RSS under Android's foreground kill limit: stream weights from disk, avoid mmap double-counting. */
        const char* pb = getenv("LF_IMAGE_PARAMS_BACKEND");
        const char* mv = getenv("LF_IMAGE_MAX_VRAM");
        const char* mr = getenv("LF_IMAGE_MAX_RAM");
        const char* mm = getenv("LF_IMAGE_MMAP");
        bool use_mmap = (mm && mm[0] == '1');
        if ((st = sd_opt_set_bool(opt, "enable_mmap", use_mmap)) != SD_STATUS_OK) return st;
        if ((st = sd_opt_set_bool(opt, "disable_prefetch", true)) != SD_STATUS_OK) return st;
        if ((st = sd_opt_set_string(opt, "params_backend", (pb && pb[0]) ? pb : "disk")) != SD_STATUS_OK) return st;
        if ((st = sd_opt_set_string(opt, "max_vram", (mv && mv[0]) ? mv : "2.8")) != SD_STATUS_OK) return st;
        if ((st = sd_opt_set_string(opt, "max_ram", (mr && mr[0]) ? mr : "2.8")) != SD_STATUS_OK) return st;
    } else {
        if ((st = sd_opt_set_bool(opt, "enable_mmap", true)) != SD_STATUS_OK) return st;
    }
    return SD_STATUS_OK;
}

sd_ctx_t* create_sd_ctx(const char* model_dir, lf_kind_t kind, const char* backend,
                        char* lora_out, size_t lora_sz, int* has_lora) {
    sd_ctx_opt_t* opt = sd_ctx_opt_create();
    if (!opt) {
        set_error("sd_ctx_opt_create failed");
        return nullptr;
    }

    sd_status_t st = SD_STATUS_OK;
    if (kind == KIND_KLEIN) {
        char diff_path[1024], llm_path[1024], vae_path[1024];
        const char* diff_cands[] = { "flux-2-klein-4b-Q4_0.gguf" };
        const char* llm_cands[]  = { "Qwen3-4B-Q4_K_M.gguf" };
        const char* vae_cands[]  = {
            "split_files/vae/flux2-vae.safetensors",
            "flux2-klein-vae.safetensors",
            "vae/diffusion_pytorch_model.safetensors",
            "flux2-vae.safetensors",
        };
        if (!find_first(model_dir, diff_cands, 1, diff_path, sizeof(diff_path))) {
            set_error("Missing flux-2-klein-4b-Q4_0.gguf");
            sd_opt_free(opt);
            return nullptr;
        }
        if (!find_first(model_dir, llm_cands, 1, llm_path, sizeof(llm_path))) {
            set_error("Missing Qwen3-4B-Q4_K_M.gguf");
            sd_opt_free(opt);
            return nullptr;
        }
        if (!find_first(model_dir, vae_cands, 4, vae_path, sizeof(vae_path))) {
            set_error("Missing FLUX.2 klein VAE safetensors");
            sd_opt_free(opt);
            return nullptr;
        }
        /* run_once=true ensures Qwen3-4B text encoder is unloaded before Klein 4B DiT loads. */
        st = configure_common_ctx(opt, backend, true);
        if (st == SD_STATUS_OK) st = sd_opt_set_string(opt, "diffusion_model_path", diff_path);
        if (st == SD_STATUS_OK) st = sd_opt_set_string(opt, "llm_path", llm_path);
        if (st == SD_STATUS_OK) st = sd_opt_set_string(opt, "vae_path", vae_path);
    } else {
        char ckpt_path[1024];
        const char* ckpt_cands[] = {
            "stable-diffusion-v1-5-pruned-emaonly-Q8_0.gguf",
            "sd-v1-5-pruned-emaonly-Q8_0.gguf",
        };
        const char* lora_cands[] = {
            "pytorch_lora_weights.safetensors",
            "lcm-lora-sdv1-5.safetensors",
        };
        if (!find_first(model_dir, ckpt_cands, 2, ckpt_path, sizeof(ckpt_path))) {
            set_error("Missing stable-diffusion-v1-5-pruned-emaonly-Q8_0.gguf");
            sd_opt_free(opt);
            return nullptr;
        }
        *has_lora = find_first(model_dir, lora_cands, 2, lora_out, lora_sz);
        st = configure_common_ctx(opt, backend, false);
        if (st == SD_STATUS_OK) st = sd_opt_set_string(opt, "model_path", ckpt_path);
    }

    if (st != SD_STATUS_OK) {
        set_error(sd_get_last_error());
        sd_opt_free(opt);
        return nullptr;
    }

    sd_ctx_t* ctx = nullptr;
    st = sd_ctx_create(opt, &ctx);
    sd_opt_free(opt);
    if (st != SD_STATUS_OK || !ctx) {
        set_error(sd_get_last_error());
        return nullptr;
    }
    return ctx;
}

struct progress_bridge_t {
    JNIEnv* env;
    jobject cb;
    jmethodID step_method;
    char last_stage[64];
};

void on_progress(const sd_generation_progress_t* p, void* data) {
    auto* b = static_cast<progress_bridge_t*>(data);
    if (!p || !b) return;
    if (p->stage && strcmp(p->stage, b->last_stage) != 0) {
        snprintf(b->last_stage, sizeof(b->last_stage), "%s", p->stage);
        log_memory(p->stage);
    }
    if (!b->cb || !b->step_method || b->env->ExceptionCheck()) return;
    if (p->stage && strcmp(p->stage, "sampling") == 0) {
        b->env->CallVoidMethod(b->cb, b->step_method,
                               static_cast<jint>(p->completed),
                               static_cast<jint>(p->total));
    }
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_thinkoff_tensorfold_ImageNative_openNative(
        JNIEnv* env, jclass cls, jstring j_model_dir, jstring j_kind) {
    (void)cls;
    set_error(nullptr);
    const char* model_dir = env->GetStringUTFChars(j_model_dir, nullptr);
    const char* kind_str  = env->GetStringUTFChars(j_kind, nullptr);
    if (!model_dir || !kind_str) {
        if (model_dir) env->ReleaseStringUTFChars(j_model_dir, model_dir);
        if (kind_str)  env->ReleaseStringUTFChars(j_kind, kind_str);
        set_error("Null modelDir or kind");
        return 0;
    }

    lf_kind_t kind;
    if (!parse_kind(kind_str, &kind)) {
        set_error("Unsupported image model kind");
        env->ReleaseStringUTFChars(j_model_dir, model_dir);
        env->ReleaseStringUTFChars(j_kind, kind_str);
        return 0;
    }

    auto* h = static_cast<lf_image_handle_t*>(calloc(1, sizeof(lf_image_handle_t)));
    if (!h) {
        set_error("Out of memory allocating handle");
        env->ReleaseStringUTFChars(j_model_dir, model_dir);
        env->ReleaseStringUTFChars(j_kind, kind_str);
        return 0;
    }
    h->kind = kind;

    const char* force_cpu = getenv("LF_IMAGE_DISABLE_VULKAN");
    if (!force_cpu || force_cpu[0] != '1') {
        apply_adreno_vulkan_workarounds();
        h->ctx = create_sd_ctx(model_dir, kind, "vulkan", h->lora_path, sizeof(h->lora_path), &h->has_lora);
        if (h->ctx) snprintf(h->backend, sizeof(h->backend), "vulkan");
    }
    if (!h->ctx) {
        LF_LOGI("Vulkan ctx failed (%s); falling back to CPU", g_last_error);
        h->ctx = create_sd_ctx(model_dir, kind, "cpu", h->lora_path, sizeof(h->lora_path), &h->has_lora);
        if (h->ctx) snprintf(h->backend, sizeof(h->backend), "cpu");
    }

    env->ReleaseStringUTFChars(j_model_dir, model_dir);
    env->ReleaseStringUTFChars(j_kind, kind_str);

    if (!h->ctx) {
        free(h);
        return 0;
    }
    LF_LOGI("opened kind=%d backend=%s has_lora=%d", static_cast<int>(h->kind), h->backend, h->has_lora);
    log_memory("open");
    return static_cast<jlong>(reinterpret_cast<intptr_t>(h));
}

JNIEXPORT jint JNICALL Java_com_thinkoff_tensorfold_ImageNative_generateNative(
        JNIEnv* env, jclass cls, jlong handle_ptr, jbyteArray j_prompt_utf8,
        jint width, jint height, jint steps, jlong seed, jstring j_out_png,
        jstring j_ref_png, jobject j_progress) {
    (void)cls;
    set_error(nullptr);
    auto* h = reinterpret_cast<lf_image_handle_t*>(static_cast<intptr_t>(handle_ptr));
    if (!h || !h->ctx) {
        set_error("Invalid ImageNative handle");
        return -2;
    }

    if (!j_prompt_utf8 || !j_out_png) {
        set_error("Null prompt or outPng");
        return -2;
    }
    jsize prompt_len = env->GetArrayLength(j_prompt_utf8);
    char* prompt = static_cast<char*>(malloc(static_cast<size_t>(prompt_len) + 1));
    if (!prompt) {
        set_error("Out of memory copying prompt");
        return SD_STATUS_OUT_OF_MEMORY;
    }
    if (prompt_len > 0) {
        env->GetByteArrayRegion(j_prompt_utf8, 0, prompt_len, reinterpret_cast<jbyte*>(prompt));
    }
    prompt[prompt_len] = '\0';

    const char* out_png = env->GetStringUTFChars(j_out_png, nullptr);
    if (!out_png) {
        free(prompt);
        set_error("Null outPng");
        return -2;
    }
    const char* ref_png = j_ref_png ? env->GetStringUTFChars(j_ref_png, nullptr) : nullptr;

    progress_bridge_t bridge;
    memset(&bridge, 0, sizeof(bridge));
    bridge.env = env;
    bridge.cb = j_progress;
    jclass cb_cls = nullptr;
    if (j_progress) {
        cb_cls = env->GetObjectClass(j_progress);
        if (cb_cls) {
            bridge.step_method = env->GetMethodID(cb_cls, "step", "(II)V");
        }
    }

    sd_cancel_generation(h->ctx, SD_CANCEL_RESET);
    sd_progress_options_t prog_opt;
    memset(&prog_opt, 0, sizeof(prog_opt));
    prog_opt.console_progress = false;
    sd_ctx_set_progress_callback(h->ctx, on_progress, &bridge, &prog_opt);

    sd_img_gen_opt_t* opt = sd_img_gen_opt_create();
    sd_result_t* result = nullptr;
    int rc = 0;

    if (!opt) {
        set_error("sd_img_gen_opt_create failed");
        rc = SD_STATUS_OUT_OF_MEMORY;
        goto cleanup;
    }

    {
        int eff_steps = steps > 0 ? steps : (h->kind == KIND_SD15_FINE ? 20 : 4);
        sd_status_t st = sd_opt_set_string(opt, "prompt", prompt);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(opt, "width", width);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(opt, "height", height);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(opt, "sample.steps", eff_steps);
        if (st == SD_STATUS_OK) st = sd_opt_set_int(opt, "seed", static_cast<int64_t>(seed));
        if (st == SD_STATUS_OK) st = sd_opt_set_bool(opt, "vae_tiling.enabled", true);

        if (st == SD_STATUS_OK) {
            if (h->kind == KIND_KLEIN) {
                st = sd_opt_set_string(opt, "sample.method", "euler");
                if (st == SD_STATUS_OK) st = sd_opt_set_float(opt, "sample.guidance.txt_cfg", 1.0);
            } else if (h->kind == KIND_SD15 && eff_steps <= 8 && h->has_lora) {
                sd_lora_t lora;
                lora.is_high_noise = false;
                lora.multiplier = 1.0f;
                lora.path = h->lora_path;
                st = sd_opt_set_loras(opt, "loras", &lora, 1);
                if (st == SD_STATUS_OK) st = sd_opt_set_string(opt, "sample.method", "lcm");
                if (st == SD_STATUS_OK) st = sd_opt_set_float(opt, "sample.guidance.txt_cfg", 1.0);
            } else {
                st = sd_opt_set_string(opt, "sample.method", "euler_a");
                if (st == SD_STATUS_OK) st = sd_opt_set_float(opt, "sample.guidance.txt_cfg", 7.0);
            }
        }

        if (st == SD_STATUS_OK && ref_png && ref_png[0]) {
            int rw = 0, rh = 0, rch = 0;
            unsigned char* rdata = stbi_load(ref_png, &rw, &rh, &rch, 3);
            if (!rdata) {
                set_error("Failed to load reference image");
                rc = -2;
                goto cleanup;
            }
            int64_t rshape[3] = {3, rw, rh};
            sd_tensor_t* rt = sd_tensor_create(SD_TENSOR_U8, 3, rshape, rdata,
                                               static_cast<size_t>(rw) * rh * 3);
            stbi_image_free(rdata);
            if (!rt) {
                set_error("Out of memory creating reference tensor");
                rc = SD_STATUS_OUT_OF_MEMORY;
                goto cleanup;
            }
            const sd_tensor_t* refs[1] = { rt };
            st = sd_opt_set_tensors(opt, "ref_images", refs, 1);
            sd_tensor_free(rt);
        }

        if (st != SD_STATUS_OK) {
            set_error(sd_get_last_error());
            rc = static_cast<int>(st);
            goto cleanup;
        }

        log_memory("generate_start");
        st = sd_generate_image(h->ctx, opt, &result);
        log_memory("generate_end");

        if (st != SD_STATUS_OK || !result || sd_result_get_image_count(result) == 0) {
            if (st != SD_STATUS_CANCELLED) set_error(sd_get_last_error());
            rc = static_cast<int>(st != SD_STATUS_OK ? st : SD_STATUS_GENERATION_FAILED);
            goto cleanup;
        }

        const sd_tensor_t* img = sd_result_get_image(result, 0);
        if (!img || sd_tensor_type(img) != SD_TENSOR_U8 || sd_tensor_rank(img) != 3) {
            set_error("Unexpected image tensor layout");
            rc = -3;
            goto cleanup;
        }

        int c = static_cast<int>(sd_tensor_dim(img, 0));
        int w = static_cast<int>(sd_tensor_dim(img, 1));
        int ht = static_cast<int>(sd_tensor_dim(img, 2));
        const void* pixels = sd_tensor_data(img);

        char tmp_path[1100];
        snprintf(tmp_path, sizeof(tmp_path), "%s.tmp", out_png);
        if (!stbi_write_png(tmp_path, w, ht, c, pixels, w * c, nullptr)) {
            set_error("Failed to encode PNG output");
            rc = -3;
            goto cleanup;
        }
        if (rename(tmp_path, out_png) != 0) {
            remove(tmp_path);
            set_error("Failed to finalize PNG output");
            rc = -3;
            goto cleanup;
        }
        LF_LOGI("wrote %dx%d (%d ch) PNG to %s", w, ht, c, out_png);
        rc = 0;
    }

cleanup:
    sd_ctx_set_progress_callback(h->ctx, nullptr, nullptr, nullptr);
    sd_result_free(result);
    sd_opt_free(opt);
    if (cb_cls) env->DeleteLocalRef(cb_cls);
    free(prompt);
    if (ref_png) env->ReleaseStringUTFChars(j_ref_png, ref_png);
    env->ReleaseStringUTFChars(j_out_png, out_png);
    return rc;
}

JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_ImageNative_cancelNative(
        JNIEnv* env, jclass cls, jlong handle_ptr) {
    (void)env; (void)cls;
    auto* h = reinterpret_cast<lf_image_handle_t*>(static_cast<intptr_t>(handle_ptr));
    if (h && h->ctx) {
        sd_cancel_generation(h->ctx, SD_CANCEL_ALL);
    }
}

JNIEXPORT void JNICALL Java_com_thinkoff_tensorfold_ImageNative_closeNative(
        JNIEnv* env, jclass cls, jlong handle_ptr) {
    (void)env; (void)cls;
    auto* h = reinterpret_cast<lf_image_handle_t*>(static_cast<intptr_t>(handle_ptr));
    if (!h) return;
    if (h->ctx) {
        sd_ctx_free(h->ctx);
        h->ctx = nullptr;
    }
    free(h);
    log_memory("close");
}

JNIEXPORT jstring JNICALL Java_com_thinkoff_tensorfold_ImageNative_lastErrorNative(
        JNIEnv* env, jclass cls) {
    (void)cls;
    return env->NewStringUTF(g_last_error);
}

}  // extern "C"
