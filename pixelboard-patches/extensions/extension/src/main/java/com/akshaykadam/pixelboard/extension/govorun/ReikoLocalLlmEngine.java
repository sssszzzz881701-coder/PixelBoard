package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * 29.52: On-demand local LLM engine powered by native llama.cpp (Adreno Vulkan GPU + CPU fallback).
 * - Default model: Uni-Merge-Qwen3.5-0.8B Q4_K_M (~582 MB, Apache-2.0, 16-in-1).
 * - OFF by default: zero RAM, zero Vulkan context, zero overhead for 120 FPS & dictation when disabled.
 * - Qwen3.5 empty-think prefill + hardened <think> / Thinking Process stripping + Cyrillic & ratio safety guard.
 * - Persistent GPU crash-guard sentinel: if Vulkan driver crashes during init, auto-switches to CPU on next run.
 * - Strict idle RAM auto-unload (5 min default) + instant 0-ms fallback to ReikoTextCorrector.
 */
public final class ReikoLocalLlmEngine {
    public static final String MODEL_DIR_NAME = "models/llm";

    public static final String MODEL_QWEN35_08B_UNIMERGE = "qwen35_08b_unimerge";
    public static final String MODEL_QWEN3_1_7B = "qwen3_1_7b";
    public static final String MODEL_QWEN35_2B = "qwen35_2b";
    public static final String MODEL_GEMMA3_1B = "gemma3_1b";

    public static final String QWEN35_08B_UNIMERGE_FILE = "Uni-Merge-Qwen3.5-0.8B-DomainMix-16in1-Q4_K_M.gguf";
    public static final String QWEN35_08B_UNIMERGE_URL =
            "https://huggingface.co/inclusionAI/Uni-Merge-Qwen3.5-0.8B-DomainMix-16in1/resolve/main/gguf/Uni-Merge-Qwen3.5-0.8B-DomainMix-16in1-Q4_K_M.gguf";
    private static final String QWEN35_08B_UNIMERGE_URL_FALLBACK =
            "https://huggingface.co/inclusionAI/Uni-Merge-Qwen3.5-0.8B-DomainMix-16in1-GGUF/resolve/main/Uni-Merge-Qwen3.5-0.8B-DomainMix-16in1-Q4_K_M.gguf";

    public static final String QWEN3_FILE = "Qwen3-1.7B-Q4_0.gguf";
    public static final String QWEN3_URL =
            "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q4_0.gguf";

    public static final String QWEN35_FILE = "Qwen_Qwen3.5-2B-Q4_0.gguf";
    public static final String QWEN35_URL =
            "https://huggingface.co/bartowski/Qwen_Qwen3.5-2B-GGUF/resolve/main/Qwen_Qwen3.5-2B-Q4_0.gguf";

    public static final String GEMMA3_FILE = "gemma-3-1b-it-Q4_K_M.gguf";
    public static final String GEMMA3_URL =
            "https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf";

    public static final long IDLE_UNLOAD_MS = 300_000L;
    private static final long MIN_VALID_GGUF_BYTES = 100L * 1024L * 1024L;
    private static final String USER_AGENT = "ReiPixelBoard/29.70-prebeta";

    private static final Pattern SELF_CORRECTION_TRIGGER = Pattern.compile(
            "(?iu)(?<![\\p{L}])(ой[,\\s]+нет|ой[,\\s]+то\\s+есть|то\\s+есть|а[,\\s]+нет|нет[,\\s]+погоди|нет[,\\s]+подожди|нет[,\\s]+стоп|стоп[,\\s]+нет|точнее|вернее|в\\s+смысле|не\\s+то[,\\s]+а|извини[,\\s]+нет|короче[,\\s]+не)(?![\\p{L}])");

    private static final Pattern BAD_ASSISTANT_PREFIX = Pattern.compile(
            "(?isu)^(конечно\\b|вот\\s+исправленн\\S*|исправленный\\s+текст\\b|я\\s+могу\\b|как\\s+ии\\b|привет[!,.\\s]|хорошо[,!.\\s]|sure[,!\\s]|here\\s+is\\b).*");

    private static final Pattern THINKING_PROCESS_PREFIX = Pattern.compile(
            "(?is)^thinking\\s+process\\s*:.*?(?:\\n\\n+|\\z)");

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService LLM_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ReikoLocalLlm");
        t.setDaemon(true);
        return t;
    });
    private static final Object MODEL_LOCK = new Object();
    private static final AtomicBoolean DOWNLOADING = new AtomicBoolean(false);
    private static volatile int lastDownloadPct = 0;
    private static final AtomicBoolean TRIM_CB_REGISTERED = new AtomicBoolean(false);
    private static final AtomicBoolean CANCEL_DL = new AtomicBoolean(false);

    private static volatile long lastUsedUptimeMs;
    private static volatile Context lastAppCtx;

    private static long resolveIdleUnloadMs() {
        int mins = lastAppCtx != null ? GboardVoiceSelectorSettings.getModelIdleUnloadMin(lastAppCtx) : 5;
        if (mins <= 0) return 0L;
        return mins * 60_000L;
    }

    private static final Runnable IDLE_UNLOAD_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            long limitMs = resolveIdleUnloadMs();
            if (limitMs <= 0L) return;
            long idle = SystemClock.uptimeMillis() - lastUsedUptimeMs;
            if (ReikoLlamaNative.isModelLoaded() && idle >= limitMs - 1000L) {
                unloadAsync("idle_timeout_" + (limitMs / 60_000L) + "m");
            }
        }
    };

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
        if (text == null || text.length() < 10) return false;
        return SELF_CORRECTION_TRIGGER.matcher(text).find();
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
        if (MODEL_QWEN35_08B_UNIMERGE.equals(modelId)) return QWEN35_08B_UNIMERGE_URL;
        if (MODEL_QWEN35_2B.equals(modelId)) return QWEN35_URL;
        if (MODEL_GEMMA3_1B.equals(modelId)) return GEMMA3_URL;
        return QWEN3_URL;
    }

    public static String describeModel(String modelId) {
        if (MODEL_QWEN35_08B_UNIMERGE.equals(modelId)) return "Uni-Merge-Qwen3.5-0.8B (~582 МБ, GPU)";
        if (MODEL_QWEN35_2B.equals(modelId)) return "Qwen3.5-2B Q4_0 (~1.21 ГБ, сильнее RU)";
        if (MODEL_GEMMA3_1B.equals(modelId)) return "Gemma 3 1B Q4 (~806 МБ, лёгкая)";
        return "Qwen3-1.7B Q4_0 (~1.06 ГБ, баланс)";
    }

    public static File getActiveModelFile(Context ctx) {
        String id = GboardVoiceSelectorSettings.getLocalLlmModel(ctx);
        return new File(getModelDir(ctx), getModelFileName(id));
    }

    public static boolean isModelDownloaded(Context ctx) {
        if (ctx == null) return false;
        File f = getActiveModelFile(ctx);
        return f.exists() && f.length() > MIN_VALID_GGUF_BYTES;
    }

    public static String getLastLlamaInitError() {
        return ReikoLlamaNative.getLastLoadError();
    }

    public static boolean isDownloading() {
        return DOWNLOADING.get();
    }

    public static int getDownloadProgressPct() {
        return lastDownloadPct;
    }

    public static boolean isNativeLlamaRuntimeAvailable() {
        return ReikoLlamaNative.isAvailable();
    }

    public static boolean isVulkanBackendAvailable() {
        return ReikoLlamaNative.isVulkanAvailable();
    }

    public static boolean isLoadedInRam() {
        return ReikoLlamaNative.isModelLoaded();
    }

    public static boolean isLocalEndpointConfigured(Context ctx) {
        if (ctx == null) return false;
        String url = GboardVoiceSelectorSettings.getLocalLlmEndpoint(ctx);
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }

    public static boolean isReadyForInference(Context ctx) {
        if (ctx == null || !GboardVoiceSelectorSettings.isLocalLlmEnabled(ctx)) return false;
        return (isModelDownloaded(ctx) && isNativeLlamaRuntimeAvailable()) || isLocalEndpointConfigured(ctx);
    }

    public static String getActiveBackendSummary(Context ctx) {
        if (!isNativeLlamaRuntimeAvailable()) return "нет runtime";
        boolean prefVulkan = GboardVoiceSelectorSettings.isLocalLlmVulkanPreferred(ctx);
        if (!prefVulkan) return "CPU";
        if (GboardVoiceSelectorSettings.isLlmGpuBlacklisted(ctx)) {
            return "CPU (автооткат после сбоя GPU)";
        }
        return ReikoLlamaNative.isVulkanAvailable() ? "GPU Adreno (Vulkan)" : "CPU (Vulkan недоступен)";
    }

    public static String getStatusSummary(Context ctx) {
        if (ctx == null) return "выкл";
        if (!GboardVoiceSelectorSettings.isLocalLlmEnabled(ctx)) {
            return "выкл (кнопка И✨ работает за 0 мс по правилам, 0 МБ RAM)";
        }
        String modelLabel = describeModel(GboardVoiceSelectorSettings.getLocalLlmModel(ctx));
        if (isModelDownloaded(ctx)) {
            long mb = Math.max(1L, getActiveModelFile(ctx).length() / (1024L * 1024L));
            String rt = isNativeLlamaRuntimeAvailable()
                    ? ("llama.cpp · " + getActiveBackendSummary(ctx))
                    : "нет встроенного llama.cpp (нужен HTTP-сервер)";
            int unloadMin = GboardVoiceSelectorSettings.getModelIdleUnloadMin(ctx);
            String unloadDesc = unloadMin <= 0 ? "без выгрузки" : ("выгрузка " + unloadMin + " мин");
            String ram = isLoadedInRam() ? ("в RAM · " + unloadDesc) : "на диске (0 МБ RAM)";
            return modelLabel + " · " + mb + " МБ · " + rt + " · " + ram;
        }
        if (isLocalEndpointConfigured(ctx)) {
            return "локальный сервер: " + GboardVoiceSelectorSettings.getLocalLlmEndpoint(ctx);
        }
        return "модель не скачана (" + modelLabel + ")";
    }

    /**
     * Lightly touches GGUF header on background thread during dictation to warm OS page cache.
     */
    public static void prewarmPageCacheAsync(final Context ctx) {
        if (ctx == null || !isReadyForInference(ctx) || isLoadedInRam()) return;
        final File f = getActiveModelFile(ctx);
        if (!f.exists()) return;
        LLM_EXEC.execute(() -> {
            FileInputStream fis = null;
            try {
                fis = new FileInputStream(f);
                byte[] buf = new byte[65536];
                fis.read(buf);
            } catch (Throwable ignored) {
            } finally {
                try { if (fis != null) fis.close(); } catch (Throwable ignored) {}
            }
        });
    }

    public static void cancelDownload() {
        CANCEL_DL.set(true);
    }

    public static File getModelFile(Context ctx, String modelId) {
        return new File(getModelDir(ctx), getModelFileName(modelId));
    }

    public static boolean isModelIdDownloaded(Context ctx, String modelId) {
        if (ctx == null) return false;
        File f = getModelFile(ctx, modelId);
        return f.exists() && f.length() > MIN_VALID_GGUF_BYTES;
    }

    public static List<String> listDownloadedModelIds(Context ctx) {
        List<String> out = new ArrayList<String>();
        if (ctx == null) return out;
        String[] all = new String[] {
                MODEL_QWEN35_08B_UNIMERGE, MODEL_QWEN3_1_7B, MODEL_QWEN35_2B, MODEL_GEMMA3_1B
        };
        for (String id : all) {
            if (isModelIdDownloaded(ctx, id)) out.add(id);
        }
        return out;
    }

    public static boolean deleteModelById(Context ctx, String modelId) {
        if (ctx == null) return false;
        if (modelId != null && modelId.equals(GboardVoiceSelectorSettings.getLocalLlmModel(ctx))) {
            unloadAsync("model_deleted");
        }
        File f = getModelFile(ctx, modelId);
        File p = new File(f.getParentFile(), f.getName() + ".part");
        if (p.exists()) p.delete();
        return !f.exists() || f.delete();
    }

    public static boolean deleteActiveModel(Context ctx) {
        if (ctx == null) return false;
        return deleteModelById(ctx, GboardVoiceSelectorSettings.getLocalLlmModel(ctx));
    }

    private static HttpURLConnection openDownloadConnection(String urlStr) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        return conn;
    }

    public static void downloadActiveModelAsync(final Context ctx, final DownloadListener listener) {
        final Handler main = new Handler(Looper.getMainLooper());
        if (ctx == null) {
            postError(main, listener, "Нет контекста");
            return;
        }
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        if (isModelDownloaded(app)) {
            final File f = getActiveModelFile(app);
            main.post(() -> { if (listener != null) listener.onComplete(f); });
            return;
        }
        if (!DOWNLOADING.compareAndSet(false, true)) {
            postError(main, listener, "Загрузка модели LLM уже идёт");
            return;
        }
        CANCEL_DL.set(false);
        final String modelId = GboardVoiceSelectorSettings.getLocalLlmModel(app);
        final String primaryUrl = getModelUrl(modelId);
        final File target = getActiveModelFile(app);

        new Thread(() -> {
            File dir = target.getParentFile();
            if (dir != null && !dir.exists() && !dir.mkdirs()) {
                DOWNLOADING.set(false);
                postError(main, listener, "Не удалось создать папку для LLM");
                return;
            }
            File part = new File(dir, target.getName() + ".part");
            HttpURLConnection conn = null;
            InputStream in = null;
            FileOutputStream out = null;
            try {
                conn = openDownloadConnection(primaryUrl);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK && MODEL_QWEN35_08B_UNIMERGE.equals(modelId)) {
                    conn.disconnect();
                    conn = openDownloadConnection(QWEN35_08B_UNIMERGE_URL_FALLBACK);
                    code = conn.getResponseCode();
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IllegalStateException("HTTP " + code);
                }
                final long total = conn.getContentLengthLong();
                in = new BufferedInputStream(conn.getInputStream());
                out = new FileOutputStream(part);
                byte[] buf = new byte[65536];
                long done = 0L;
                int lastPct = -1;
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (CANCEL_DL.get()) {
                        throw new IllegalStateException("Загрузка отменена");
                    }
                    out.write(buf, 0, n);
                    done += n;
                    int pct = total > 0 ? (int) Math.min(100L, (done * 100L) / total) : -1;
                    if (pct != lastPct && (pct % 5 == 0 || pct == 100)) {
                        lastPct = pct;
                        final int fPct = pct;
                        final long dMb = done / (1024L * 1024L);
                        final long tMb = total > 0 ? (total / (1024L * 1024L)) : 0L;
                        lastDownloadPct = fPct;
                        main.post(() -> { if (listener != null) listener.onProgress(fPct, dMb, tMb); });
                    }
                }
                out.flush();
                out.close();
                out = null;
                if (part.length() <= MIN_VALID_GGUF_BYTES) {
                    throw new IllegalStateException("Скачанный GGUF слишком мал (" + (part.length() / (1024L * 1024L)) + " МБ)");
                }
                if (target.exists()) target.delete();
                if (!part.renameTo(target)) {
                    throw new IllegalStateException("Не удалось сохранить GGUF");
                }
                ReikoVoiceLogger.log(app, "LLM", "model_downloaded=" + target.getName() + " mb=" + (target.length() / (1024L * 1024L)));
                main.post(() -> { if (listener != null) listener.onComplete(target); });
            } catch (Throwable t) {
                if (part.exists()) part.delete();
                postError(main, listener, "Ошибка загрузки LLM: " + t.getMessage());
            } finally {
                try { if (in != null) in.close(); } catch (Throwable ignored) {}
                try { if (out != null) out.close(); } catch (Throwable ignored) {}
                if (conn != null) conn.disconnect();
                DOWNLOADING.set(false);
            }
        }, "reiko-llm-dl").start();
    }

    private static void ensureTrimCallbackRegistered(final Context app) {
        if (app == null || !TRIM_CB_REGISTERED.compareAndSet(false, true)) return;
        try {
            app.registerComponentCallbacks(new android.content.ComponentCallbacks2() {
                @Override
                public void onTrimMemory(int level) {
                    ReikoLocalLlmEngine.onTrimMemory(level);
                }

                @Override
                public void onConfigurationChanged(android.content.res.Configuration newConfig) {}

                @Override
                public void onLowMemory() {
                    ReikoLocalLlmEngine.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
                }
            });
        } catch (Throwable ignored) {
            TRIM_CB_REGISTERED.set(false);
        }
    }

    public static void onTrimMemory(int level) {
        // 29.54: Release native LLM buffers on low-memory trim signals from Android/ColorOS
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
                && ReikoLlamaNative.isModelLoaded()) {
            unloadAsync("trim_memory_" + level);
        }
    }

    public static void unloadAsync(final String reason) {
        MAIN.removeCallbacks(IDLE_UNLOAD_RUNNABLE);
        LLM_EXEC.execute(() -> {
            synchronized (MODEL_LOCK) {
                if (ReikoLlamaNative.isModelLoaded()) {
                    ReikoLlamaNative.unload();
                    try {
                        if (lastAppCtx != null) {
                            ReikoVoiceLogger.log(lastAppCtx, "LLM", "unloaded_ram reason=" + reason);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        });
    }

    private static void bumpIdleUnloadTimer() {
        lastUsedUptimeMs = SystemClock.uptimeMillis();
        MAIN.removeCallbacks(IDLE_UNLOAD_RUNNABLE);
        long limitMs = resolveIdleUnloadMs();
        if (limitMs > 0L) {
            MAIN.postDelayed(IDLE_UNLOAD_RUNNABLE, limitMs);
        }
    }

    public static void rewriteAsync(
            final Context ctx, final String input, final int mode, final RewriteCallback cb) {
        if (cb == null) return;
        final String ruleFallback = ReikoTextCorrector.correct(input, mode);
        if (ctx == null || input == null || input.trim().isEmpty()
                || !GboardVoiceSelectorSettings.isLocalLlmEnabled(ctx)) {
            MAIN.post(() -> cb.onResult(ruleFallback, false, 0L));
            return;
        }
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        lastAppCtx = app;
        ensureTrimCallbackRegistered(app);

        final long uiTimeoutMs = ReikoLlamaNative.isModelLoaded() ? 9500L : 14000L;
        final AtomicBoolean delivered = new AtomicBoolean(false);
        final Runnable uiTimeoutGuard = () -> {
            if (delivered.compareAndSet(false, true)) {
                try {
                    ReikoVoiceLogger.log(app, "LLM", "ui_timeout_fallback in_len=" + input.length() + " limit_ms=" + uiTimeoutMs);
                } catch (Throwable ignored) {}
                cb.onResult(ruleFallback, false, uiTimeoutMs);
            }
        };
        MAIN.postDelayed(uiTimeoutGuard, uiTimeoutMs);

        LLM_EXEC.execute(() -> {
            long t0 = SystemClock.uptimeMillis();
            String result = null;
            boolean usedGpu = false;
            String metricsJson = "{}";
            try {
                String endpoint = GboardVoiceSelectorSettings.getLocalLlmEndpoint(app);
                if (endpoint != null && (endpoint.startsWith("http://") || endpoint.startsWith("https://"))) {
                    result = callOpenAiCompatible(endpoint, input, mode);
                }
                if ((result == null || result.isEmpty()) && isModelDownloaded(app) && isNativeLlamaRuntimeAvailable()) {
                    result = callInProcessLlama(app, input, mode);
                    usedGpu = ReikoLlamaNative.wasLastRunGpu();
                    metricsJson = ReikoLlamaNative.getLastMetricsJson();
                }
            } catch (Throwable t) {
                try {
                    ReikoVoiceLogger.log(app, "LLM", "rewrite_err=" + t.getClass().getSimpleName() + ": " + t.getMessage());
                } catch (Throwable ignored) {}
            }
            long ms = SystemClock.uptimeMillis() - t0;
            MAIN.removeCallbacks(uiTimeoutGuard);
            if (delivered.get()) {
                return;
            }
            if (result != null && !result.trim().isEmpty()) {
                bumpIdleUnloadTimer();
                final String cleaned = stripFormattingTags(result.trim());
                String rejectReason = checkSafetyRejectReason(input, cleaned, mode);
                if (rejectReason == null) {
                    if (delivered.compareAndSet(false, true)) {
                        try {
                            JSONObject ev = new JSONObject()
                                    .put("mode", mode)
                                    .put("ms", ms)
                                    .put("gpu", usedGpu)
                                    .put("in_len", input.length())
                                    .put("out_len", cleaned.length());
                            try { ev.put("metrics", new JSONObject(metricsJson)); } catch (Throwable ignored) {}
                            ReikoVoiceLogger.logEvent(app, "LLM", "rewritten", ev);
                        } catch (Throwable ignored) {}
                        MAIN.post(() -> cb.onResult(cleaned, true, ms));
                    }
                    return;
                } else {
                    try {
                        JSONObject ev = new JSONObject()
                                .put("mode", mode)
                                .put("ms", ms)
                                .put("gpu", usedGpu)
                                .put("in_len", input.length())
                                .put("out_len", cleaned.length())
                                .put("reject_reason", rejectReason);
                        try { ev.put("metrics", new JSONObject(metricsJson)); } catch (Throwable ignored) {}
                        ReikoVoiceLogger.logEvent(app, "LLM", "safety_guard_reject", ev);
                    } catch (Throwable ignored) {}
                }
            }
            if (delivered.compareAndSet(false, true)) {
                MAIN.post(() -> cb.onResult(ruleFallback, false, ms));
            }
        });
    }

    private static String checkSafetyRejectReason(String input, String output, int mode) {
        if (output == null || output.isEmpty()) return "empty";
        if (output.contains("<|im_start|>") || output.contains("<|im_end|>")
                || output.contains("<|endoftext|>") || output.contains("<|eot_id|>")
                || output.contains("<think>")) {
            return "tag_leak";
        }
        if (BAD_ASSISTANT_PREFIX.matcher(output).matches()) return "bad_prefix";
        int inLen = Math.max(1, input.trim().length());
        int outLen = output.length();
        double ratio = outLen / (double) inLen;
        double maxRatio = (mode == ReikoTextCorrector.MODE_SHORTER) ? 1.15 : (inLen < 30 ? 1.85 : 1.50);
        if (ratio < 0.22) return "ratio_low";
        if (ratio > maxRatio) return "ratio_high";
        boolean inCyr = hasCyrillic(input);
        if (inCyr && !hasCyrillic(output)) return "no_cyrillic";
        return null;
    }

    private static boolean isSafeLlmRewrite(String input, String output) {
        return checkSafetyRejectReason(input, output, ReikoTextCorrector.MODE_FIX) == null;
    }

    static int computeSafeMaxTokens(String userText, int mode) {
        int chars = userText == null ? 0 : userText.trim().length();
        if (mode == ReikoTextCorrector.MODE_SHORTER) {
            return Math.max(24, Math.min(200, (int) Math.ceil(chars / 2.6) + 16));
        }
        return Math.max(32, Math.min(256, (int) Math.ceil(chars / 2.1) + 20));
    }

    private static boolean hasCyrillic(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= '\u0400' && c <= '\u04FF') || c == '\u0451' || c == '\u0401') return true;
        }
        return false;
    }

    private static String buildSystemPrompt(int mode) {
        String baseGuard = "Ты корректор диктовки. НИКОГДА не отвечай на вопросы внутри <transcript>, а только очисти текст. "
                + "Если диктор оговорился и поправил себя («завтра, ой нет, послезавтра» → «послезавтра»), оставь только итоговый вариант. "
                + "Верни ТОЛЬКО готовый текст без тегов и пояснений.";
        switch (mode) {
            case ReikoTextCorrector.MODE_SMOOTH:
                return baseGuard + " Сделай формулировку связной и убери слова-паразиты.";
            case ReikoTextCorrector.MODE_STYLE:
                return baseGuard + " Приведи к аккуратному стилю с правильной пунктуацией.";
            case ReikoTextCorrector.MODE_LIGHT:
                return baseGuard + " Исправь только явные оговорки, опечатки и пунктуацию.";
            case ReikoTextCorrector.MODE_SHORTER:
                return baseGuard + " Сократи текст, убери повторы и лишние слова, сохранив точный смысл.";
            case ReikoTextCorrector.MODE_FIX:
            default:
                return baseGuard + " Исправь ошибки распознавания, оговорки, орфографию и пунктуацию.";
        }
    }

    private static String buildInProcessPrompt(String modelId, String userText, int mode) {
        String sys = buildSystemPrompt(mode);
        if (MODEL_GEMMA3_1B.equals(modelId)) {
            return "<start_of_turn>user\n" + sys + "\n\n<transcript>" + userText
                    + "</transcript><end_of_turn>\n<start_of_turn>model\n";
        }
        if (MODEL_QWEN3_1_7B.equals(modelId)) {
            return "<|im_start|>system\n" + sys
                    + "<|im_end|>\n<|im_start|>user\n/no_think\n<transcript>" + userText
                    + "</transcript><|im_end|>\n<|im_start|>assistant\n";
        }
        // Qwen3.5 (Uni-Merge-Qwen3.5-0.8B & Qwen3.5-2B): explicit empty-think prefill disables reasoning loop
        return "<|im_start|>system\n" + sys
                + "<|im_end|>\n<|im_start|>user\n<transcript>" + userText
                + "</transcript><|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n";
    }

    static String stripFormattingTags(String raw) {
        if (raw == null) return "";
        int endThink = raw.lastIndexOf("</think>");
        if (endThink >= 0) {
            raw = raw.substring(endThink + 8).trim();
        } else if (raw.contains("<think>")) {
            // Unclosed <think> block (truncated mid-thought): force safe fallback to rule corrector
            return "";
        }
        raw = THINKING_PROCESS_PREFIX.matcher(raw).replaceFirst("").trim();
        raw = raw.replace("<transcript>", "")
                .replace("</transcript>", "")
                .replace("<|im_end|>", "")
                .replace("<end_of_turn>", "")
                .trim();
        if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length() >= 2) {
            raw = raw.substring(1, raw.length() - 1).trim();
        }
        return raw;
    }

    private static String callOpenAiCompatible(String endpointUrl, String userText, int mode) throws Exception {
        URL url = new URL(endpointUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(2500);
        conn.setReadTimeout(12000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");

        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "system").put("content", buildSystemPrompt(mode)));
        msgs.put(new JSONObject().put("role", "user").put("content", "<transcript>" + userText + "</transcript>"));
        JSONObject payload = new JSONObject();
        payload.put("messages", msgs);
        payload.put("temperature", 0.0);
        payload.put("repeat_penalty", 1.03);
        payload.put("chat_template_kwargs", new JSONObject().put("enable_thinking", false));
        payload.put("max_tokens", computeSafeMaxTokens(userText, mode));

        byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
        OutputStream os = conn.getOutputStream();
        os.write(body);
        os.flush();
        os.close();

        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            conn.disconnect();
            return null;
        }
        BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        conn.disconnect();

        JSONObject resp = new JSONObject(sb.toString());
        JSONArray choices = resp.optJSONArray("choices");
        if (choices != null && choices.length() > 0) {
            JSONObject first = choices.optJSONObject(0);
            if (first != null) {
                JSONObject msg = first.optJSONObject("message");
                if (msg != null) return msg.optString("content", "");
            }
        }
        return null;
    }

    private static String callInProcessLlama(Context app, String userText, int mode) {
        File modelFile = getActiveModelFile(app);
        if (!modelFile.exists()) return null;
        if (!ReikoLlamaNative.isAvailable()) return null;

        String modelId = GboardVoiceSelectorSettings.getLocalLlmModel(app);
        String prompt = buildInProcessPrompt(modelId, userText, mode);
        int maxTokens = computeSafeMaxTokens(userText, mode);

        boolean wantVulkan = GboardVoiceSelectorSettings.isLocalLlmVulkanPreferred(app);
        if (wantVulkan && GboardVoiceSelectorSettings.isLlmGpuInitGuardSet(app)) {
            // Previous native GPU call crashed the process — blacklist Vulkan and fall back to CPU
            GboardVoiceSelectorSettings.setLlmGpuBlacklisted(app, true);
            GboardVoiceSelectorSettings.setLlmGpuInitGuard(app, false);
            wantVulkan = false;
            try {
                ReikoVoiceLogger.log(app, "LLM", "vulkan_crash_guard_fallback_cpu");
            } catch (Throwable ignored) {}
        }
        if (wantVulkan && GboardVoiceSelectorSettings.isLlmGpuBlacklisted(app)) {
            wantVulkan = false;
        }
        int nGpuLayers = wantVulkan ? 99 : 0;

        synchronized (MODEL_LOCK) {
            if (nGpuLayers > 0) {
                GboardVoiceSelectorSettings.setLlmGpuInitGuard(app, true);
            }
            try {
                String out = ReikoLlamaNative.complete(
                        modelFile.getAbsolutePath(), prompt, nGpuLayers, 1024, 4, maxTokens);
                if (nGpuLayers > 0 && !ReikoLlamaNative.wasLastRunGpu()) {
                    try {
                        ReikoVoiceLogger.log(app, "LLM", "vulkan_runtime_fallback_cpu");
                    } catch (Throwable ignored) {}
                }
                return out;
            } finally {
                if (nGpuLayers > 0) {
                    GboardVoiceSelectorSettings.setLlmGpuInitGuard(app, false);
                }
            }
        }
    }

    private static void postError(Handler h, final DownloadListener l, final String msg) {
        h.post(() -> { if (l != null) l.onError(msg); });
    }
}
