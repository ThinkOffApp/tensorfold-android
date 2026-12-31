#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include "libsa3_v1.h"

namespace {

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
        return false;
    }
    const uint64_t total_frames = res.n_samples;
    const uint32_t ch = res.n_channels;
    const uint32_t data_bytes = static_cast<uint32_t>(total_frames * ch * sizeof(int16_t));
    const uint32_t riff_bytes = 36u + data_bytes;

    std::string tmp_path = std::string(out_path) + ".tmp";
    FILE* fp = fopen(tmp_path.c_str(), "wb");
    if (!fp) return false;

    uint8_t hdr[44];
    memcpy(hdr + 0, "RIFF", 4);
    write_le32(hdr + 4, riff_bytes);
    memcpy(hdr + 8, "WAVE", 4);
    memcpy(hdr + 12, "fmt ", 4);
    write_le32(hdr + 16, 16u);
    write_le16(hdr + 20, 1u);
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
        if (fwrite(buf.data(), sizeof(int16_t), count, fp) != count) ok = false;
    }
    if (fclose(fp) != 0) ok = false;
    if (!ok) {
        remove(tmp_path.c_str());
        return false;
    }
    if (rename(tmp_path.c_str(), out_path) != 0) {
        remove(tmp_path.c_str());
        return false;
    }
    return true;
}

void read_mem_mb(double* rss_mb, double* hwm_mb) {
    *rss_mb = -1.0;
    *hwm_mb = -1.0;
    FILE* f = fopen("/proc/self/status", "r");
    if (!f) return;
    char line[256];
    long rss_kb = -1, hwm_kb = -1;
    while (fgets(line, sizeof(line), f)) {
        if (strncmp(line, "VmRSS:", 6) == 0) sscanf(line + 6, "%ld", &rss_kb);
        else if (strncmp(line, "VmHWM:", 6) == 0) sscanf(line + 6, "%ld", &hwm_kb);
    }
    fclose(f);
    if (rss_kb >= 0) *rss_mb = rss_kb / 1024.0;
    if (hwm_kb >= 0) *hwm_mb = hwm_kb / 1024.0;
}

void SA3_CALL cli_progress(void*, const sa3_progress_v1* p) {
    if (!p) return;
    fprintf(stderr, "[lfaudio-cli] stage=%s step=%d/%d frac=%.2f\n",
            p->stage_name ? p->stage_name : "?", p->step, p->total, p->fraction);
}

void usage(const char* prog) {
    fprintf(stderr,
            "Usage: %s --model-dir DIR --kind sfx|music --prompt TEXT --out FILE.wav "
            "[--backend auto|vulkan|cpu] [--seconds 10] [--seed 42] [--threads 6]\n",
            prog);
}

}  // namespace

int main(int argc, char** argv) {
    std::string model_dir;
    std::string kind = "sfx";
    std::string backend = "auto";
    std::string prompt;
    std::string out_wav;
    double seconds = 10.0;
    int64_t seed = 42;
    int threads = 6;

    for (int i = 1; i < argc; ++i) {
        std::string a = argv[i];
        auto need = [&](const char* flag) -> const char* {
            if (i + 1 >= argc) {
                fprintf(stderr, "Missing value for %s\n", flag);
                exit(2);
            }
            return argv[++i];
        };
        if (a == "--model-dir") model_dir = need("--model-dir");
        else if (a == "--kind") kind = need("--kind");
        else if (a == "--backend") backend = need("--backend");
        else if (a == "--prompt") prompt = need("--prompt");
        else if (a == "--out") out_wav = need("--out");
        else if (a == "--seconds") seconds = atof(need("--seconds"));
        else if (a == "--seed") seed = atoll(need("--seed"));
        else if (a == "--threads") threads = atoi(need("--threads"));
        else {
            usage(argv[0]);
            return 2;
        }
    }

    if (model_dir.empty() || prompt.empty() || out_wav.empty() || !(seconds > 0.0)) {
        usage(argv[0]);
        return 2;
    }

    const char* variant = nullptr;
    if (kind == "sfx" || kind == "small-sfx") variant = "small-sfx";
    else if (kind == "music" || kind == "small-music") variant = "small-music";
    else {
        fprintf(stderr, "Unknown kind: %s (expected sfx or music)\n", kind.c_str());
        return 2;
    }

    std::vector<const char*> devices;
    if (backend == "auto") {
        // Default to CPU until Adreno Vulkan produces verified non-corrupted audio.
        devices.push_back("cpu");
    } else if (backend == "vulkan" || backend == "gpu") {
        devices.push_back("vulkan");
    } else if (backend == "cpu") {
        devices.push_back("cpu");
    } else {
        fprintf(stderr, "Unknown backend: %s (expected auto, vulkan, or cpu)\n", backend.c_str());
        return 2;
    }

#ifdef __ANDROID__
    setenv("GGML_VK_DISABLE_COOPMAT", "1", 0);
    setenv("GGML_VK_DISABLE_COOPMAT2", "1", 0);
    setenv("GGML_VK_DISABLE_INTEGER_DOT_PRODUCT", "1", 0);
    setenv("GGML_VK_MAX_NODES_PER_SUBMIT", "8", 0);
#endif

    const sa3_api_v1* api = sa3_get_api(SA3_ABI_VERSION_1);
    if (!api) {
        fprintf(stderr, "sa3_get_api(V1) returned null\n");
        return 1;
    }

    auto t0 = std::chrono::steady_clock::now();
    sa3_context* ctx = nullptr;
    sa3_error_v1 err{};
    const char* chosen = nullptr;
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
        cfg.cpu_threads = threads;

        err.size = sizeof(err);
        api->error_init(&err);
        sa3_status_v1 st = api->context_create(&cfg, &ctx, &err);
        if (st == SA3_STATUS_OK_V1 && ctx) {
            chosen = dev;
            break;
        }
        fprintf(stderr, "[lfaudio-cli] context_create(%s, %s) failed (%d): %s\n",
                variant, dev, st, err.message);
    }
    if (!ctx) {
        fprintf(stderr, "Failed to create sa3 context: %s\n", err.message);
        return 1;
    }
    auto t1 = std::chrono::steady_clock::now();

    sa3_request_v1 req{};
    req.size = sizeof(req);
    api->request_init(&req);
    req.operation = SA3_OPERATION_GENERATE_V1;
    req.prompt = prompt.c_str();
    req.duration_seconds = seconds;
    req.seed = seed;
    req.residency = SA3_RESIDENCY_FRUGAL_V1;
    req.on_progress = cli_progress;

    sa3_result_v1 res{};
    res.size = sizeof(res);
    api->result_init(&res);

    err.size = sizeof(err);
    api->error_init(&err);

    sa3_status_v1 st = api->generate(ctx, &req, &res, &err);
    auto t2 = std::chrono::steady_clock::now();
    if (st != SA3_STATUS_OK_V1) {
        fprintf(stderr, "generate failed (%d): %s\n", st, err.message);
        api->result_free(&res);
        api->context_destroy(ctx);
        return 1;
    }

    const bool wrote = write_pcm16_wav(out_wav.c_str(), res);
    api->result_free(&res);
    api->context_destroy(ctx);
    auto t3 = std::chrono::steady_clock::now();

    double rss_mb = -1.0, hwm_mb = -1.0;
    read_mem_mb(&rss_mb, &hwm_mb);
    double open_s = std::chrono::duration<double>(t1 - t0).count();
    double gen_s = std::chrono::duration<double>(t2 - t1).count();
    double total_s = std::chrono::duration<double>(t3 - t0).count();

    printf("RESULT variant=%s backend=%s threads=%d seconds=%.2f open_s=%.2f gen_s=%.2f total_s=%.2f "
           "VmRSS_MB=%.1f VmHWM_MB=%.1f out=%s\n",
           variant, chosen ? chosen : "?", threads, seconds, open_s, gen_s, total_s,
           rss_mb, hwm_mb, out_wav.c_str());
    return wrote ? 0 : 1;
}
