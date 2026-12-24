#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

#include "llama.h"
#include "mtmd.h"
#include "mtmd-helper.h"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "LF-UITARS", __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "LF-UITARS", __VA_ARGS__)

namespace {

struct ScopedBackend {
    ScopedBackend() { llama_backend_init(); }
    ~ScopedBackend() { llama_backend_free(); }
};

std::string run_grounding_oneshot(
        const char * model_path,
        const char * mmproj_path,
        const uint8_t * rgb,
        int width,
        int height,
        const char * user_prompt,
        int max_tokens,
        int n_threads) {
    if (!model_path || !mmproj_path || !rgb || width <= 0 || height <= 0 || !user_prompt) {
        return "ERROR:invalid_args";
    }

    ScopedBackend backend;

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0; // CPU-only so Vulkan VRAM stays exclusively for Qwen4

    llama_model * model = llama_model_load_from_file(model_path, mparams);
    if (!model) {
        LOGW("failed to load model: %s", model_path);
        return "ERROR:load_model";
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = 2048;
    cparams.n_batch = 512;
    cparams.n_ubatch = 512;
    cparams.n_threads = std::max(1, n_threads);
    cparams.n_threads_batch = std::max(1, n_threads);
    cparams.no_perf = true;

    llama_context * lctx = llama_init_from_model(model, cparams);
    if (!lctx) {
        LOGW("failed to create llama_context");
        llama_model_free(model);
        return "ERROR:init_ctx";
    }

    mtmd_context_params mtmd_params = mtmd_context_params_default();
    mtmd_params.use_gpu = false;
    mtmd_params.n_threads = std::max(1, n_threads);
    mtmd_params.print_timings = false;
    mtmd_params.warmup = false;

    mtmd_context * mctx = mtmd_init_from_file(mmproj_path, model, mtmd_params);
    if (!mctx) {
        LOGW("failed to load mmproj: %s", mmproj_path);
        llama_free(lctx);
        llama_model_free(model);
        return "ERROR:load_mmproj";
    }

    std::string result;
    mtmd_bitmap * bitmap = mtmd_bitmap_init(static_cast<uint32_t>(width), static_cast<uint32_t>(height), rgb);
    mtmd_input_chunks * chunks = mtmd_input_chunks_init();

    if (!bitmap || !chunks) {
        result = "ERROR:alloc_bitmap";
    } else {
        std::string prompt = "<|im_start|>user\n";
        prompt += mtmd_default_marker();
        prompt += "\n";
        prompt += user_prompt;
        prompt += "<|im_end|>\n<|im_start|>assistant\n";

        mtmd_input_text text_in{};
        text_in.text = prompt.c_str();
        text_in.add_special = true;
        text_in.parse_special = true;

        const mtmd_bitmap * bitmaps[1] = { bitmap };
        int32_t tok_rc = mtmd_tokenize(mctx, chunks, &text_in, bitmaps, 1);
        if (tok_rc != 0) {
            LOGW("mtmd_tokenize failed rc=%d", tok_rc);
            result = "ERROR:tokenize";
        } else {
            llama_pos n_past = 0;
            int32_t eval_rc = mtmd_helper_eval_chunks(
                    mctx, lctx, chunks, 0, 0, cparams.n_batch, true, &n_past);
            if (eval_rc != 0) {
                LOGW("mtmd_helper_eval_chunks failed rc=%d", eval_rc);
                result = "ERROR:eval_image";
            } else {
                const llama_vocab * vocab = llama_model_get_vocab(model);
                llama_sampler * sampler = llama_sampler_init_greedy();
                int limit = std::max(1, std::min(max_tokens, 64));
                llama_batch batch = llama_batch_init(1, 0, 1);

                for (int step = 0; step < limit; step++) {
                    llama_token tok = llama_sampler_sample(sampler, lctx, -1);
                    if (llama_vocab_is_eog(vocab, tok)) break;

                    char buf[128];
                    int n = llama_token_to_piece(vocab, tok, buf, sizeof(buf), 0, true);
                    if (n > 0) result.append(buf, static_cast<size_t>(n));
                    if (result.find("<|box_end|>") != std::string::npos) break;

                    batch.n_tokens = 1;
                    batch.token[0] = tok;
                    batch.pos[0] = n_past++;
                    batch.n_seq_id[0] = 1;
                    batch.seq_id[0][0] = 0;
                    batch.logits[0] = 1;
                    if (llama_decode(lctx, batch) != 0) break;
                }

                llama_batch_free(batch);
                llama_sampler_free(sampler);
            }
        }
    }

    if (chunks) mtmd_input_chunks_free(chunks);
    if (bitmap) mtmd_bitmap_free(bitmap);
    mtmd_free(mctx);
    llama_free(lctx);
    llama_model_free(model);
    LOGI("UI-TARS one-shot freed (out=%zu chars)", result.size());
    return result;
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_thinkoff_tensorfold_UiTarsBridge_nativeGroundRgb(
        JNIEnv * env,
        jclass /* clazz */,
        jstring jModelPath,
        jstring jMmprojPath,
        jbyteArray jRgb,
        jint width,
        jint height,
        jstring jPrompt,
        jint maxTokens,
        jint threads) {
    if (!jModelPath || !jMmprojPath || !jRgb || !jPrompt) {
        return env->NewStringUTF("ERROR:null_arg");
    }
    jsize rgbLen = env->GetArrayLength(jRgb);
    if (width <= 0 || height <= 0 || static_cast<int64_t>(width) * height > rgbLen / 3) {
        return env->NewStringUTF("ERROR:bad_rgb");
    }

    const char * modelPath = env->GetStringUTFChars(jModelPath, nullptr);
    if (!modelPath) return nullptr;
    const char * mmprojPath = env->GetStringUTFChars(jMmprojPath, nullptr);
    if (!mmprojPath) {
        env->ReleaseStringUTFChars(jModelPath, modelPath);
        return nullptr;
    }
    const char * prompt = env->GetStringUTFChars(jPrompt, nullptr);
    jbyte * rgbBytes = prompt ? env->GetByteArrayElements(jRgb, nullptr) : nullptr;
    if (!rgbBytes) {
        if (prompt) env->ReleaseStringUTFChars(jPrompt, prompt);
        env->ReleaseStringUTFChars(jMmprojPath, mmprojPath);
        env->ReleaseStringUTFChars(jModelPath, modelPath);
        return nullptr;
    }

    std::string out = run_grounding_oneshot(
            modelPath, mmprojPath,
            reinterpret_cast<const uint8_t *>(rgbBytes),
            static_cast<int>(width), static_cast<int>(height),
            prompt, static_cast<int>(maxTokens), static_cast<int>(threads));

    env->ReleaseByteArrayElements(jRgb, rgbBytes, JNI_ABORT);
    env->ReleaseStringUTFChars(jPrompt, prompt);
    env->ReleaseStringUTFChars(jMmprojPath, mmprojPath);
    env->ReleaseStringUTFChars(jModelPath, modelPath);

    return env->NewStringUTF(out.c_str());
}
