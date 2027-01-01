#include <jni.h>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#ifdef __ANDROID__
#include <android/log.h>
#define LFA_LOGI(fmt, ...) do { \
    __android_log_print(ANDROID_LOG_INFO, "lfaudio", fmt, ##__VA_ARGS__); \
    fprintf(stderr, "[lfaudio] " fmt "\n", ##__VA_ARGS__); \
} while (0)
#define LFA_LOGE(fmt, ...) do { \
    __android_log_print(ANDROID_LOG_ERROR, "lfaudio", fmt, ##__VA_ARGS__); \
    fprintf(stderr, "[lfaudio ERROR] " fmt "\n", ##__VA_ARGS__); \
} while (0)
#else
#define LFA_LOGI(fmt, ...) fprintf(stderr, "[lfaudio] " fmt "\n", ##__VA_ARGS__)
#define LFA_LOGE(fmt, ...) fprintf(stderr, "[lfaudio ERROR] " fmt "\n", ##__VA_ARGS__)
#endif

#include "libsa3_v1.h"

namespace {

constexpr int kOk = 0;
constexpr int kCancelled = 10;
constexpr int kErrInvalidArg = -2;
constexpr int kErrWriteWav = -3;

struct LfAudioHandle {
    const sa3_api_v1* api = nullptr;
    sa3_context* ctx = nullptr;
    std::string variant;
    std::string backend;
    std::atomic<bool> cancelled{false};
};

thread_local char g_last_error[1024] = "";

void set_error(const char* msg) {
    if (!msg) {
        g_last_error[0] = '\0';
        return;
    }
    snprintf(g_last_error, sizeof(g_last_error), "%s", msg);
    LFA_LOGE("%s", g_last_error);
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
        LFA_LOGI("mem[%s]: VmRSS=%.1f MB VmHWM=%.1f MB",
                 phase, rss_kb / 1024.0, hwm_kb >= 0 ? hwm_kb / 1024.0 : -1.0);
    }
}

const char* normalize_variant(const char* kind) {
    if (!kind) return nullptr;
    if (strcmp(kind, "sfx") == 0 || strcmp(kind, "small-sfx") == 0) return "small-sfx";
    if (strcmp(kind, "music") == 0 || strcmp(kind, "small-music") == 0) return "small-music";
    return nullptr;
}

void apply_android_vulkan_workarounds() {
#ifdef __ANDROID__
    // Work around Adreno Vulkan driver bugs (CoopMatLayoutNode infinite recursion and
    // integer dot-product ErrorDeviceLost) without overriding explicit caller env vars.
    setenv("GGML_VK_DISABLE_COOPMAT", "1", 0);
    setenv("GGML_VK_DISABLE_COOPMAT2", "1", 0);
    setenv("GGML_VK_DISABLE_INTEGER_DOT_PRODUCT", "1", 0);
    setenv("GGML_VK_MAX_NODES_PER_SUBMIT", "8", 0);
#endif
}

void write_le16(uint8_t* dst, uint16_t v) {
    dst[0] = static_cast<uint8_t>(v & 0xFFu);
    dst[1] = static_cast<uint8_t>((v >> 8) & 0xFFu);
}

void write_le32(uint8_t* dst, uint32_t v) {
    dst[0] = static_cast<uint8_t>(v & 0xFFu);
    dst[1] = static_cast<uint8_t>((v >> 8) & 0xFFu);
    dst[2] = static_cast<uint8_t>((v >> 16) & 0xFFu);
    dst[3] = static_cast<uint8_t>((v >> 24) & 0xFFu);
}

bool write_pcm16_wav(const char* out_path, const sa3_result_v1& res) {
    if (!out_path || !out_path[0] || !res.samples || res.n_samples == 0 || res.n_channels == 0 ||
        res.sample_rate == 0) {
        set_error("invalid audio result for WAV export");
        return false;
    }
    const uint64_t total_frames = res.n_samples;
    const uint32_t ch = res.n_channels;
    const uint64_t data_bytes_64 = total_frames * ch * sizeof(int16_t);
    if (data_bytes_64 > 0x7FFFFFFFu) {
        set_error("WAV payload exceeds 2 GB");
        return false;
    }
    const uint32_t data_bytes = static_cast<uint32_t>(data_bytes_64);
    const uint32_t riff_bytes = 36u + data_bytes;

    std::string tmp_path = std::string(out_path) + ".tmp";
    FILE* fp = fopen(tmp_path.c_str(), "wb");
    if (!fp) {
        set_error("failed to open temporary WAV output file");
        return false;
    }

    uint8_t hdr[44];
    memcpy(hdr + 0, "RIFF", 4);
    write_le32(hdr + 4, riff_bytes);
    memcpy(hdr + 8, "WAVE", 4);
    memcpy(hdr + 12, "fmt ", 4);
    write_le32(hdr + 16, 16u);
    write_le16(hdr + 20, 1u);  // PCM
    write_le16(hdr + 22, static_cast<uint16_t>(ch));
    write_le32(hdr + 24, res.sample_rate);
    write_le32(hdr + 28, res.sample_rate * ch * 2u);
    write_le16(hdr + 32, static_cast<uint16_t>(ch * 2u));
    write_le16(hdr + 34, 16u);
    memcpy(hdr + 36, "data", 4);
    write_le32(hdr + 40, data_bytes);

    bool ok = (fwrite(hdr, 1, sizeof(hdr), fp) == sizeof(hdr));
    constexpr uint64_t kChunkFrames = 4096;
    std::vector<int16_t> buf(static_cast<size_t>(kChunkFrames * ch));

    for (uint64_t off = 0; ok && off < total_frames; off += kChunkFrames) {
        const uint64_t n = (total_frames - off < kChunkFrames) ? (total_frames - off) : kChunkFrames;
        for (uint64_t i = 0; i < n; ++i) {
            const uint64_t frame = off + i;
            for (uint32_t c = 0; c < ch; ++c) {
                float s = (res.layout == SA3_AUDIO_INTERLEAVED_V1)
                              ? res.samples[frame * ch + c]
                              : res.samples[c * total_frames + frame];
                if (!std::isfinite(s)) s = 0.0f;
                if (s > 1.0f) s = 1.0f;
                if (s < -1.0f) s = -1.0f;
                buf[static_cast<size_t>(i * ch + c)] = static_cast<int16_t>(std::lrintf(s * 32767.0f));
            }
        }
        const size_t count = static_cast<size_t>(n * ch);
        if (fwrite(buf.data(), sizeof(int16_t), count, fp) != count) {
            ok = false;
        }
    }

    if (fclose(fp) != 0) ok = false;
    if (!ok) {
        remove(tmp_path.c_str());
        set_error("failed writing WAV audio data");
        return false;
    }
    if (rename(tmp_path.c_str(), out_path) != 0) {
        remove(tmp_path.c_str());
        set_error("failed renaming temporary WAV file into place");
        return false;
    }
    return true;
}

struct CallbackBridge {
    JNIEnv* env = nullptr;
    jobject progress_obj = nullptr;
    jmethodID step_mid = nullptr;
    LfAudioHandle* handle = nullptr;
};

void SA3_CALL on_sa3_progress(void* user, const sa3_progress_v1* p) {
    auto* cb = static_cast<CallbackBridge*>(user);
    if (!cb || !cb->env || !cb->progress_obj || !cb->step_mid || !p) return;
    int done = p->step;
    int total = p->total;
    if (total <= 0) {
        total = 100;
        done = static_cast<int>(std::lround(p->fraction * 100.0f));
    }
    if (done < 0) done = 0;
    if (done > total) done = total;
    cb->env->CallVoidMethod(cb->progress_obj, cb->step_mid, static_cast<jint>(done), static_cast<jint>(total));
    if (cb->env->ExceptionCheck()) {
        cb->env->ExceptionClear();
    }
}

int32_t SA3_CALL on_sa3_cancel(void* user) {
    auto* cb = static_cast<CallbackBridge*>(user);
    if (!cb || !cb->handle) return 0;
    return cb->handle->cancelled.load(std::memory_order_relaxed) ? 1 : 0;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_thinkoff_tensorfold_AudioNative_openNative(JNIEnv* env, jclass,
                                                    jstring j_model_dir, jstring j_kind,
                                                    jstring j_backend) {
    set_error("");
    if (!j_model_dir || !j_kind) {
        set_error("modelDir and kind are required");
        return 0;
    }
    const char* model_dir_c = env->GetStringUTFChars(j_model_dir, nullptr);
    const char* kind_c = env->GetStringUTFChars(j_kind, nullptr);
    const char* backend_c = j_backend ? env->GetStringUTFChars(j_backend, nullptr) : nullptr;
    std::string model_dir = model_dir_c ? model_dir_c : "";
    std::string kind = kind_c ? kind_c : "";
    std::string req_backend = backend_c ? backend_c : "auto";
    if (model_dir_c) env->ReleaseStringUTFChars(j_model_dir, model_dir_c);
    if (kind_c) env->ReleaseStringUTFChars(j_kind, kind_c);
    if (backend_c) env->ReleaseStringUTFChars(j_backend, backend_c);

    const char* variant = normalize_variant(kind.c_str());
    if (!variant) {
        set_error("unsupported audio kind (expected sfx/small-sfx or music/small-music)");
        return 0;
    }

    if (req_backend.empty() || req_backend == "auto") {
        const char* env_b = getenv("LF_AUDIO_BACKEND");
        if (env_b && env_b[0]) req_backend = env_b;
    }

    std::vector<const char*> devices;
    if (req_backend.empty() || req_backend == "auto") {
        // Default to CPU until Adreno Vulkan produces verified non-corrupted audio.
        devices.push_back("cpu");
    } else if (req_backend == "vulkan" || req_backend == "gpu") {
        devices.push_back("vulkan");
    } else if (req_backend == "cpu") {
        devices.push_back("cpu");
    } else {
        set_error("unsupported audio backend (expected auto, vulkan, or cpu)");
        return 0;
    }

    apply_android_vulkan_workarounds();

    const sa3_api_v1* api = sa3_get_api(SA3_ABI_VERSION_1);
    if (!api) {
        set_error("sa3_get_api(V1) returned null");
        return 0;
    }

    log_memory("open_start");

    sa3_context* ctx = nullptr;
    sa3_error_v1 err{};
    err.size = sizeof(err);
    api->error_init(&err);

    const char* chosen_backend = nullptr;
    for (const char* dev : devices) {
        sa3_context_config_v1 cfg{};
        cfg.size = sizeof(cfg);
        api->context_config_init(&cfg);
        cfg.models_dir = model_dir.c_str();
        cfg.variant = variant;
        cfg.dit_encoding = "Q8_0";
        cfg.text_encoder_encoding = "F16";
        cfg.autoencoder_encoding = "Q8_0";
        cfg.device = dev;
        cfg.cpu_threads = 6;

        err.size = sizeof(err);
        api->error_init(&err);
        sa3_status_v1 st = api->context_create(&cfg, &ctx, &err);
        if (st == SA3_STATUS_OK_V1 && ctx) {
            chosen_backend = dev;
            break;
        }
        LFA_LOGI("context_create(%s, %s) failed (%d): %s", variant, dev, st, err.message);
    }

    if (!ctx) {
        set_error(err.message[0] ? err.message : "sa3 context_create failed");
        return 0;
    }

    auto* h = new LfAudioHandle();
    h->api = api;
    h->ctx = ctx;
    h->variant = variant;
    h->backend = chosen_backend ? chosen_backend : "cpu";
    LFA_LOGI("opened variant=%s backend=%s (requested=%s)",
             h->variant.c_str(), h->backend.c_str(), req_backend.c_str());
    log_memory("open_done");
    return reinterpret_cast<jlong>(h);
}

JNIEXPORT jstring JNICALL
Java_com_thinkoff_tensorfold_AudioNative_backendNative(JNIEnv* env, jclass, jlong handle_ptr) {
    auto* h = reinterpret_cast<LfAudioHandle*>(handle_ptr);
    if (!h) return env->NewStringUTF("");
    return env->NewStringUTF(h->backend.c_str());
}

JNIEXPORT jint JNICALL
Java_com_thinkoff_tensorfold_AudioNative_generateNative(JNIEnv* env, jclass,
                                                        jlong handle_ptr,
                                                        jbyteArray j_prompt_utf8,
                                                        jfloat seconds,
                                                        jlong seed,
                                                        jstring j_out_wav,
                                                        jobject j_progress) {
    set_error("");
    auto* h = reinterpret_cast<LfAudioHandle*>(handle_ptr);
    if (!h || !h->api || !h->ctx || !j_prompt_utf8 || !j_out_wav || !(seconds > 0.0f)) {
        set_error("invalid generate arguments");
        return kErrInvalidArg;
    }

    const jsize prompt_len = env->GetArrayLength(j_prompt_utf8);
    if (prompt_len <= 0) {
        set_error("empty prompt");
        return kErrInvalidArg;
    }
    std::string prompt(static_cast<size_t>(prompt_len), '\0');
    env->GetByteArrayRegion(j_prompt_utf8, 0, prompt_len, reinterpret_cast<jbyte*>(&prompt[0]));

    const char* out_wav_c = env->GetStringUTFChars(j_out_wav, nullptr);
    std::string out_wav = out_wav_c ? out_wav_c : "";
    if (out_wav_c) env->ReleaseStringUTFChars(j_out_wav, out_wav_c);
    if (out_wav.empty()) {
        set_error("empty outWav path");
        return kErrInvalidArg;
    }

    h->cancelled.store(false, std::memory_order_relaxed);

    CallbackBridge bridge;
    bridge.env = env;
    bridge.progress_obj = j_progress;
    bridge.handle = h;
    if (j_progress) {
        jclass cls = env->GetObjectClass(j_progress);
        if (cls) {
            bridge.step_mid = env->GetMethodID(cls, "step", "(II)V");
            env->DeleteLocalRef(cls);
        }
    }

    sa3_request_v1 req{};
    req.size = sizeof(req);
    h->api->request_init(&req);
    req.operation = SA3_OPERATION_GENERATE_V1;
    req.prompt = prompt.c_str();
    req.duration_seconds = static_cast<double>(seconds);
    req.seed = static_cast<int64_t>(seed);
    req.residency = SA3_RESIDENCY_FRUGAL_V1;
    req.on_progress = j_progress ? on_sa3_progress : nullptr;
    req.should_cancel = on_sa3_cancel;
    req.callback_user = &bridge;

    sa3_result_v1 res{};
    res.size = sizeof(res);
    h->api->result_init(&res);

    sa3_error_v1 err{};
    err.size = sizeof(err);
    h->api->error_init(&err);

    log_memory("gen_start");
    sa3_status_v1 st = h->api->generate(h->ctx, &req, &res, &err);
    log_memory("gen_done");

    if (st == SA3_STATUS_CANCELLED_V1) {
        h->api->result_free(&res);
        return kCancelled;
    }
    if (st != SA3_STATUS_OK_V1) {
        h->api->result_free(&res);
        set_error(err.message[0] ? err.message : "sa3 generate failed");
        return -static_cast<jint>(st);
    }

    const bool wrote = write_pcm16_wav(out_wav.c_str(), res);
    h->api->result_free(&res);
    return wrote ? kOk : kErrWriteWav;
}

JNIEXPORT void JNICALL
Java_com_thinkoff_tensorfold_AudioNative_cancelNative(JNIEnv*, jclass, jlong handle_ptr) {
    auto* h = reinterpret_cast<LfAudioHandle*>(handle_ptr);
    if (h) {
        h->cancelled.store(true, std::memory_order_relaxed);
    }
}

JNIEXPORT void JNICALL
Java_com_thinkoff_tensorfold_AudioNative_closeNative(JNIEnv*, jclass, jlong handle_ptr) {
    auto* h = reinterpret_cast<LfAudioHandle*>(handle_ptr);
    if (!h) return;
    if (h->api && h->ctx) {
        h->api->context_destroy(h->ctx);
        h->ctx = nullptr;
    }
    delete h;
    log_memory("close_done");
}

JNIEXPORT jstring JNICALL
Java_com_thinkoff_tensorfold_AudioNative_lastErrorNative(JNIEnv* env, jclass) {
    return env->NewStringUTF(g_last_error);
}

}  // extern "C"
