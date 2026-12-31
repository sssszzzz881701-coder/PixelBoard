// ReiPixelBoard 29.52 — Thin native JNI bridge for llama.cpp (Adreno Vulkan GPU + CPU fallback)
// Compiled with Android NDK r27c (API 28+, arm64-v8a, -Wl,-z,max-page-size=16384).

#include <jni.h>
#include <android/log.h>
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

bool load_model_locked(const std::string &path, int requested_ngl) {
    if (g_model != nullptr && g_loaded_path == path && g_loaded_ngl == requested_ngl) {
        return true;
    }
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
    if (!m) {
        LOGE("llama_model_load_from_file failed for %s", path.c_str());
        return false;
    }
    g_model = m;
    g_loaded_path = path;
    g_loaded_ngl = ngl;
    g_last_used_gpu = (ngl > 0);
    LOGI("Loaded GGUF %s (n_gpu_layers=%d)", path.c_str(), ngl);
    return true;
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

    int reqNgl = (nGpuLayers > 0) ? static_cast<int>(nGpuLayers) : 0;
    if (!load_model_locked(path, reqNgl)) {
        return nullptr;
    }

    int safeCtx = (nCtx >= 512 && nCtx <= 4096) ? static_cast<int>(nCtx) : 1024;
    int safeThreads = (nThreads >= 1 && nThreads <= 8) ? static_cast<int>(nThreads) : 4;
    int safeMaxTok = (maxTokens >= 16 && maxTokens <= 512) ? static_cast<int>(maxTokens) : 256;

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
        if (!load_model_locked(path, 0)) {
            return nullptr;
        }
        ctx = create_ctx(g_model);
    }
    if (!ctx) {
        LOGE("llama_init_from_model failed");
        return nullptr;
    }

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    if (!vocab) {
        llama_free(ctx);
        return nullptr;
    }

    // Tokenize prompt (parse_special=true for Qwen3.5 <|im_start|>/<think> tags)
    int32_t n_prompt = -llama_tokenize(
            vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
            nullptr, 0, true, true);
    if (n_prompt <= 0 || n_prompt >= safeCtx - 16) {
        LOGW("Prompt tokenization failed or too long: n_prompt=%d n_ctx=%d", n_prompt, safeCtx);
        llama_free(ctx);
        return nullptr;
    }

    std::vector<llama_token> tokens(static_cast<size_t>(n_prompt));
    if (llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                       tokens.data(), n_prompt, true, true) < 0) {
        llama_free(ctx);
        return nullptr;
    }

    // Prefill in chunks <= 512
    const int32_t chunkSize = 512;
    for (int32_t off = 0; off < n_prompt; off += chunkSize) {
        int32_t cur = (n_prompt - off > chunkSize) ? chunkSize : (n_prompt - off);
        llama_batch batch = llama_batch_get_one(tokens.data() + off, cur);
        if (llama_decode(ctx, batch) != 0) {
            LOGE("llama_decode prefill failed at offset %d", off);
            llama_free(ctx);
            return nullptr;
        }
    }

    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    sparams.no_perf = true;
    llama_sampler *smpl = llama_sampler_chain_init(sparams);
    // Compatible with both 4-arg and 5-arg (leading n_vocab) llama_sampler_init_penalties
    // Note: generic lambda parameter `fn` makes `if constexpr` value-dependent in C++17.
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

    for (int i = 0; i < safeMaxTok; ++i) {
        llama_token tok = llama_sampler_sample(smpl, ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) {
            break;
        }
        int32_t n = llama_token_to_piece(vocab, tok, pieceBuf, sizeof(pieceBuf), 0, false);
        if (n > 0 && n < static_cast<int32_t>(sizeof(pieceBuf))) {
            output.append(pieceBuf, static_cast<size_t>(n));
        }
        if (n_prompt + i + 1 >= safeCtx) {
            break;
        }
        llama_batch nextBatch = llama_batch_get_one(&tok, 1);
        if (llama_decode(ctx, nextBatch) != 0) {
            LOGW("llama_decode step failed at token %d", i);
            break;
        }
    }

    llama_sampler_free(smpl);
    llama_free(ctx);

    std::string clean = sanitize_utf8(output);
    return env->NewStringUTF(clean.c_str());
}

} // extern "C"
