// ReiPixelBoard 29.54 — Thin native JNI bridge for llama.cpp (Adreno Vulkan GPU + CPU fallback)
// Compiled with Android NDK r27c (API 28+, arm64-v8a, -Wl,-z,max-page-size=16384).

#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <type_traits>
#include <vector>

#include "llama.h"
#include "ggml-backend.h"

#define LOG_TAG "ReikoLlamaJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN,  LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::mutex g_mtx;
llama_model *g_model = nullptr;
std::string g_loaded_path;
int g_loaded_ngl = -1;
bool g_last_used_gpu = false;
bool g_backend_initialized = false;
std::string g_last_metrics_json = "{}";

long long now_ms() {
    using namespace std::chrono;
    return duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count();
}

std::string json_escape(const std::string &s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (char c : s) {
        if (c == '"' || c == '\\') {
            out.push_back('\\');
            out.push_back(c);
        } else if (static_cast<unsigned char>(c) >= 0x20) {
            out.push_back(c);
        }
    }
    return out;
}

void ensure_backend_init_locked() {
    if (!g_backend_initialized) {
        // Guard against Adreno Vulkan cooperative-matrix pipeline crashes
        setenv("GGML_VK_DISABLE_COOPMAT", "1", 1);
        setenv("GGML_VK_DISABLE_COOPMAT2", "1", 1);
        llama_backend_init();
        g_backend_initialized = true;
    }
}

void unload_locked() {
    if (g_model != nullptr) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_loaded_path.clear();
    g_loaded_ngl = -1;
}

bool has_gpu_backend_locked() {
    ensure_backend_init_locked();
    size_t count = ggml_backend_dev_count();
    for (size_t i = 0; i < count; ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        if (!dev) continue;
        auto dtype = ::ggml_backend_dev_type(dev);
        if (dtype == GGML_BACKEND_DEVICE_TYPE_GPU || dtype == GGML_BACKEND_DEVICE_TYPE_IGPU) {
            return true;
        }
    }
    return false;
}

std::string get_backend_info_locked() {
    ensure_backend_init_locked();
    size_t count = ggml_backend_dev_count();
    for (size_t i = 0; i < count; ++i) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        if (!dev) continue;
        auto dtype = ::ggml_backend_dev_type(dev);
        if (dtype == GGML_BACKEND_DEVICE_TYPE_GPU || dtype == GGML_BACKEND_DEVICE_TYPE_IGPU) {
            const char *name = ggml_backend_dev_name(dev);
            const char *desc = ggml_backend_dev_description(dev);
            std::string out = name ? name : "Vulkan";
            if (desc && desc[0] != '\0') {
                out += ": ";
                out += desc;
            }
            return out;
        }
    }
    return "CPU";
}

// Sanitize UTF-8 so JNI NewStringUTF never aborts on truncated multi-byte sequences.
std::string sanitize_utf8(const std::string &in) {
    std::string out;
    out.reserve(in.size());
    const unsigned char *s = reinterpret_cast<const unsigned char *>(in.data());
    size_t i = 0, n = in.size();
    while (i < n) {
        unsigned char c = s[i];
        if (c < 0x80) {
            if (c != 0) out.push_back(static_cast<char>(c));
            ++i;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < n && (s[i + 1] & 0xC0) == 0x80) {
            out.append(reinterpret_cast<const char *>(s + i), 2);
            i += 2;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < n && (s[i + 1] & 0xC0) == 0x80 && (s[i + 2] & 0xC0) == 0x80) {
            out.append(reinterpret_cast<const char *>(s + i), 3);
            i += 3;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < n && (s[i + 1] & 0xC0) == 0x80 && (s[i + 2] & 0xC0) == 0x80 && (s[i + 3] & 0xC0) == 0x80) {
            // Note: Android Modified UTF-8 rejects 4-byte sequences in NewStringUTF; skip rare 4-byte emojis safely
            i += 4;
        } else {
            ++i;
        }
    }
    return out;
}

bool load_model_locked(const std::string &path, int requested_ngl, long long &out_load_ms) {
    if (g_model != nullptr && g_loaded_path == path && g_loaded_ngl == requested_ngl) {
        out_load_ms = 0;
        return true;
    }
    long long t0 = now_ms();
    unload_locked();
    ensure_backend_init_locked();

    int ngl = requested_ngl > 0 ? requested_ngl : 0;
    if (ngl > 0 && !has_gpu_backend_locked()) {
        LOGW("Vulkan GPU backend not detected; falling back to CPU (n_gpu_layers=0)");
        ngl = 0;
    }

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = ngl;
    // llama.cpp v1.0.0 defaults: mmap enabled, mlock disabled (fields removed from llama_model_params)

    llama_model *m = llama_model_load_from_file(path.c_str(), mp);
    if (!m && ngl > 0) {
        LOGW("Vulkan model load failed for %s; retrying on CPU (n_gpu_layers=0)", path.c_str());
        ngl = 0;
        mp.n_gpu_layers = 0;
        m = llama_model_load_from_file(path.c_str(), mp);
    }
    out_load_ms = now_ms() - t0;
    if (!m) {
        LOGE("llama_model_load_from_file failed for %s", path.c_str());
        return false;
    }
    g_model = m;
    g_loaded_path = path;
    g_loaded_ngl = ngl;
    g_last_used_gpu = (ngl > 0);
    LOGI("Loaded GGUF %s (n_gpu_layers=%d, load_ms=%lld)", path.c_str(), ngl, out_load_ms);
    return true;
}

void collect_stop_tokens(const llama_vocab *vocab, std::vector<llama_token> &stop_tokens) {
    static const char *kStopTags[] = {
        "<|im_end|>",
        "<|endoftext|>",
        "<end_of_turn>",
        "<|im_start|>",
        "<|eot_id|>"
    };
    llama_token buf[4];
    for (const char *tag : kStopTags) {
        int32_t n = llama_tokenize(vocab, tag, static_cast<int32_t>(std::strlen(tag)), buf, 4, false, true);
        if (n == 1) {
            if (std::find(stop_tokens.begin(), stop_tokens.end(), buf[0]) == stop_tokens.end()) {
                stop_tokens.push_back(buf[0]);
            }
        }
    }
}

bool check_and_trim_stop_string(std::string &output) {
    static const char *kStopStrings[] = {
        "<|im_end|>",
        "<|im_start|>",
        "<end_of_turn>",
        "<|endoftext|>",
        "<|eot_id|>",
        "</transcript>"
    };
    for (const char *s : kStopStrings) {
        size_t pos = output.find(s);
        if (pos != std::string::npos) {
            output.erase(pos);
            return true;
        }
    }
    return false;
}

} // namespace

extern "C" {

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM * /*vm*/, void * /*reserved*/) {
    setenv("GGML_VK_DISABLE_COOPMAT", "1", 1);
    setenv("GGML_VK_DISABLE_COOPMAT2", "1", 1);
    return JNI_VERSION_1_6;
}

JNIEXPORT jboolean JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoLlamaNative_nativeIsVulkanAvailable(
        JNIEnv * /*env*/, jclass /*clazz*/) {
    std::lock_guard<std::mutex> lock(g_mtx);
    return has_gpu_backend_locked() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoLlamaNative_nativeGetBackendInfo(
        JNIEnv *env, jclass /*clazz*/) {
    std::lock_guard<std::mutex> lock(g_mtx);
    std::string info = sanitize_utf8(get_backend_info_locked());
    return env->NewStringUTF(info.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoLlamaNative_nativeWasLastRunGpu(
        JNIEnv * /*env*/, jclass /*clazz*/) {
    std::lock_guard<std::mutex> lock(g_mtx);
    return g_last_used_gpu ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoLlamaNative_nativeGetLastMetrics(
        JNIEnv *env, jclass /*clazz*/) {
    std::lock_guard<std::mutex> lock(g_mtx);
    std::string clean = sanitize_utf8(g_last_metrics_json);
    return env->NewStringUTF(clean.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoLlamaNative_nativeIsModelLoaded(
        JNIEnv * /*env*/, jclass /*clazz*/) {
    std::lock_guard<std::mutex> lock(g_mtx);
    return (g_model != nullptr) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoLlamaNative_nativeUnload(
        JNIEnv * /*env*/, jclass /*clazz*/) {
    std::lock_guard<std::mutex> lock(g_mtx);
    unload_locked();
    LOGI("Unloaded local LLM from RAM/VRAM");
}

JNIEXPORT jstring JNICALL
Java_com_akshaykadam_pixelboard_extension_govorun_ReikoLlamaNative_nativeComplete(
        JNIEnv *env, jclass /*clazz*/,
        jstring jModelPath, jstring jPrompt,
        jint nGpuLayers, jint nCtx, jint nThreads, jint maxTokens) {
    if (!jModelPath || !jPrompt) return nullptr;

    const char *cPath = env->GetStringUTFChars(jModelPath, nullptr);
    const char *cPrompt = env->GetStringUTFChars(jPrompt, nullptr);
    if (!cPath || !cPrompt) {
        if (cPath) env->ReleaseStringUTFChars(jModelPath, cPath);
        if (cPrompt) env->ReleaseStringUTFChars(jPrompt, cPrompt);
        return nullptr;
    }
    std::string path(cPath);
    std::string prompt(cPrompt);
    env->ReleaseStringUTFChars(jModelPath, cPath);
    env->ReleaseStringUTFChars(jPrompt, cPrompt);

    std::lock_guard<std::mutex> lock(g_mtx);

    long long load_ms = 0;
    int reqNgl = (nGpuLayers > 0) ? static_cast<int>(nGpuLayers) : 0;
    if (!load_model_locked(path, reqNgl, load_ms)) {
        g_last_metrics_json = "{\"stop_reason\":\"load_failed\"}";
        return nullptr;
    }

    int safeCtx = (nCtx >= 512 && nCtx <= 4096) ? static_cast<int>(nCtx) : 1024;
    int safeThreads = (nThreads >= 1 && nThreads <= 8) ? static_cast<int>(nThreads) : 4;
    int safeMaxTok = (maxTokens >= 16 && maxTokens <= 512) ? static_cast<int>(maxTokens) : 128;

    auto create_ctx = [&](llama_model *m) -> llama_context * {
        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = static_cast<uint32_t>(safeCtx);
        cp.n_batch = 512;
        cp.n_threads = safeThreads;
        cp.n_threads_batch = safeThreads;
        cp.no_perf = true;
        return llama_init_from_model(m, cp);
    };

    llama_context *ctx = create_ctx(g_model);
    if (!ctx && g_loaded_ngl > 0) {
        LOGW("Vulkan context init failed; reloading model on CPU (n_gpu_layers=0)");
        long long reload_ms = 0;
        if (!load_model_locked(path, 0, reload_ms)) {
            g_last_metrics_json = "{\"stop_reason\":\"cpu_reload_failed\"}";
            return nullptr;
        }
        load_ms += reload_ms;
        ctx = create_ctx(g_model);
    }
    if (!ctx) {
        LOGE("llama_init_from_model failed");
        g_last_metrics_json = "{\"stop_reason\":\"ctx_init_failed\"}";
        return nullptr;
    }

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    if (!vocab) {
        llama_free(ctx);
        g_last_metrics_json = "{\"stop_reason\":\"no_vocab\"}";
        return nullptr;
    }

    // Collect explicit chat stop tokens (crucial for Uni-Merge-Qwen3.5-0.8B where <|im_end|> may not be EOG)
    std::vector<llama_token> stop_tokens;
    collect_stop_tokens(vocab, stop_tokens);

    // Tokenize prompt (parse_special=true for Qwen3.5 <|im_start|>/<think> tags)
    int32_t n_prompt = -llama_tokenize(
            vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
            nullptr, 0, true, true);
    if (n_prompt <= 0 || n_prompt >= safeCtx - 16) {
        LOGW("Prompt tokenization failed or too long: n_prompt=%d n_ctx=%d", n_prompt, safeCtx);
        llama_free(ctx);
        g_last_metrics_json = "{\"stop_reason\":\"prompt_too_long\"}";
        return nullptr;
    }

    std::vector<llama_token> tokens(static_cast<size_t>(n_prompt));
    if (llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                       tokens.data(), n_prompt, true, true) < 0) {
        llama_free(ctx);
        g_last_metrics_json = "{\"stop_reason\":\"tokenize_failed\"}";
        return nullptr;
    }

    // Prefill in chunks <= 512
    long long t_prefill0 = now_ms();
    const int32_t chunkSize = 512;
    for (int32_t off = 0; off < n_prompt; off += chunkSize) {
        int32_t cur = (n_prompt - off > chunkSize) ? chunkSize : (n_prompt - off);
        llama_batch batch = llama_batch_get_one(tokens.data() + off, cur);
        if (llama_decode(ctx, batch) != 0) {
            LOGE("llama_decode prefill failed at offset %d", off);
            llama_free(ctx);
            g_last_metrics_json = "{\"stop_reason\":\"prefill_failed\"}";
            return nullptr;
        }
    }
    long long prefill_ms = now_ms() - t_prefill0;

    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    sparams.no_perf = true;
    llama_sampler *smpl = llama_sampler_chain_init(sparams);
    auto make_penalties = [](auto fn, const llama_vocab *v) -> llama_sampler * {
        if constexpr (std::is_invocable_v<decltype(fn), int32_t, int32_t, float, float, float>) {
            return fn(llama_vocab_n_tokens(v), 64, 1.03f, 0.0f, 0.0f);
        } else {
            return fn(64, 1.03f, 0.0f, 0.0f);
        }
    };
    llama_sampler_chain_add(smpl, make_penalties(&llama_sampler_init_penalties, vocab));
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());

    std::string output;
    output.reserve(static_cast<size_t>(safeMaxTok) * 4);
    char pieceBuf[256];
    const char *stop_reason = "max_tokens";
    int n_gen = 0;
    long long t_gen0 = now_ms();
    const long long kGenTimeoutMs = 9000;

    for (int i = 0; i < safeMaxTok; ++i) {
        if (i > 0 && (now_ms() - t_gen0) >= kGenTimeoutMs) {
            stop_reason = "timeout";
            break;
        }
        llama_token tok = llama_sampler_sample(smpl, ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) {
            stop_reason = "eog";
            break;
        }
        if (std::find(stop_tokens.begin(), stop_tokens.end(), tok) != stop_tokens.end()) {
            stop_reason = "stop_token";
            break;
        }
        int32_t n = llama_token_to_piece(vocab, tok, pieceBuf, sizeof(pieceBuf), 0, false);
        if (n > 0 && n < static_cast<int32_t>(sizeof(pieceBuf))) {
            output.append(pieceBuf, static_cast<size_t>(n));
            if (check_and_trim_stop_string(output)) {
                stop_reason = "stop_str";
                break;
            }
        }
        n_gen++;
        if (n_prompt + i + 1 >= safeCtx) {
            stop_reason = "ctx_limit";
            break;
        }
        llama_batch nextBatch = llama_batch_get_one(&tok, 1);
        if (llama_decode(ctx, nextBatch) != 0) {
            LOGW("llama_decode step failed at token %d", i);
            stop_reason = "decode_err";
            break;
        }
    }
    long long gen_ms = now_ms() - t_gen0;

    llama_sampler_free(smpl);
    llama_free(ctx);

    double tok_s = (gen_ms > 0 && n_gen > 0) ? (static_cast<double>(n_gen) * 1000.0 / static_cast<double>(gen_ms)) : 0.0;
    std::string backend = g_last_used_gpu ? get_backend_info_locked() : "CPU";
    char mBuf[512];
    std::snprintf(mBuf, sizeof(mBuf),
            "{\"backend\":\"%s\",\"gpu\":%s,\"ngl\":%d,\"load_ms\":%lld,\"prefill_ms\":%lld,\"gen_ms\":%lld,\"n_prompt_tok\":%d,\"n_gen_tok\":%d,\"tok_s\":%.1f,\"stop_reason\":\"%s\"}",
            json_escape(backend).c_str(),
            g_last_used_gpu ? "true" : "false",
            g_loaded_ngl,
            load_ms,
            prefill_ms,
            gen_ms,
            static_cast<int>(n_prompt),
            n_gen,
            tok_s,
            stop_reason);
    g_last_metrics_json = mBuf;
    LOGI("Complete metrics: %s", mBuf);

    std::string clean = sanitize_utf8(output);
    return env->NewStringUTF(clean.c_str());
}

} // extern "C"
