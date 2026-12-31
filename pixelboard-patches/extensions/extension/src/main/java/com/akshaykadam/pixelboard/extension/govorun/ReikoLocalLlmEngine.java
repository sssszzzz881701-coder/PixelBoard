package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.Collections;
import java.util.List;

/**
 * 29.41: Lightweight No-Op LLM facade for TINYASR_TEST and BENCH builds.
 * Local llama.cpp runtime, Jackson and GGUF downloads are completely stripped at build level
 * to keep APK slim, fast and free of RAM spikes / 4-9s inference stalls.
 */
public final class ReikoLocalLlmEngine {
    public static final String MODEL_DIR_NAME = "models/llm";

    public static final String MODEL_QWEN3_1_7B = "qwen3_1_7b";
    public static final String MODEL_QWEN35_2B = "qwen35_2b";
    public static final String MODEL_GEMMA3_1B = "gemma3_1b";
    public static final String MODEL_QWEN35_08B_UNIMERGE = "qwen35_08b_unimerge";

    public static final String QWEN3_FILE = "Qwen3-1.7B-Q4_0.gguf";
    public static final String QWEN3_URL = "";
    public static final String QWEN35_FILE = "Qwen_Qwen3.5-2B-Q4_0.gguf";
    public static final String QWEN35_URL = "";
    public static final String GEMMA3_FILE = "gemma-3-1b-it-Q4_K_M.gguf";
    public static final String GEMMA3_URL = "";
    public static final String QWEN35_08B_UNIMERGE_FILE = "Uni-Merge-Qwen3.5-0.8B-DomainMix-16in1-Q4_K_M.gguf";
    public static final String QWEN35_08B_UNIMERGE_URL = "";

    public static final long IDLE_UNLOAD_MS = 300_000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface DownloadListener {
        void onProgress(int percent, long doneMb, long totalMb);
        void onComplete(File modelFile);
        void onError(String message);
    }

    public interface RewriteCallback {
        void onResult(String rewritten, boolean usedLlm, long elapsedMs);
    }

    private ReikoLocalLlmEngine() {}

    public static boolean hasSelfCorrectionTrigger(String text) {
        return false;
    }

    public static File getModelDir(Context ctx) {
        Context app = ctx != null ? ctx.getApplicationContext() : null;
        return new File((app != null ? app : ctx).getFilesDir(), MODEL_DIR_NAME);
    }

    public static String getModelFileName(String modelId) {
        if (MODEL_QWEN35_08B_UNIMERGE.equals(modelId)) return QWEN35_08B_UNIMERGE_FILE;
        if (MODEL_QWEN35_2B.equals(modelId)) return QWEN35_FILE;
        if (MODEL_GEMMA3_1B.equals(modelId)) return GEMMA3_FILE;
        return QWEN3_FILE;
    }

    public static String getModelUrl(String modelId) {
        return "";
    }

    public static String describeModel(String modelId) {
        return "Отключено в сборке tiny (только правила 0 мс)";
    }

    public static File getActiveModelFile(Context ctx) {
        return new File(getModelDir(ctx), QWEN3_FILE);
    }

    public static boolean isModelDownloaded(Context ctx) {
        return false;
    }

    public static String getLastLlamaInitError() {
        return "LLM stripped in tiny build";
    }

    public static boolean isDownloading() {
        return false;
    }

    public static boolean isNativeLlamaRuntimeAvailable() {
        return false;
    }

    public static boolean isLoadedInRam() {
        return false;
    }

    public static boolean isLocalEndpointConfigured(Context ctx) {
        return false;
    }

    public static boolean isReadyForInference(Context ctx) {
        return false;
    }

    public static String getStatusSummary(Context ctx) {
        return "Отключена в сборке tiny (лёгкий режим без llama.cpp, словарь 0 мс)";
    }

    public static void prewarmPageCacheAsync(final Context ctx) {
        // No-op: local LLM stripped
    }

    public static void cancelDownload() {
        // No-op
    }

    public static File getModelFile(Context ctx, String modelId) {
        return new File(getModelDir(ctx), getModelFileName(modelId));
    }

    public static boolean isModelIdDownloaded(Context ctx, String modelId) {
        return false;
    }

    public static List<String> listDownloadedModelIds(Context ctx) {
        return Collections.emptyList();
    }

    public static boolean deleteModelById(Context ctx, String modelId) {
        return false;
    }

    public static boolean deleteActiveModel(Context ctx) {
        return false;
    }

    public static void downloadActiveModelAsync(final Context ctx, final DownloadListener listener) {
        if (listener != null) {
            MAIN.post(() -> listener.onError("Локальная LLM вырезана из этой сборки (tiny). Используй ветку LLM_TEST, если нужна LLM."));
        }
    }

    public static void unloadAsync(final String reason) {
        // No-op
    }

    public static void rewriteAsync(
            final Context ctx, final String input, final int mode, final RewriteCallback cb) {
        if (cb == null) return;
        final String ruleFallback = ReikoTextCorrector.correct(input, mode);
        MAIN.post(() -> cb.onResult(ruleFallback, false, 0L));
    }
}
