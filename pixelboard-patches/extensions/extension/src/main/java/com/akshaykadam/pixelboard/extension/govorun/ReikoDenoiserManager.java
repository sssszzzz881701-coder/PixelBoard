package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 29.51: Downloads and manages optional sherpa-onnx neural speech enhancement models (Apache-2.0):
 * - GTCRN (~0.5 MB, ultra-lightweight real-time speech denoiser)
 * - DPDFNet (~8.8 MB, deeper neural speech denoiser for heavy street/cafe noise)
 * Opt-in only (OFF by default).
 */
public final class ReikoDenoiserManager {
    public static final String MODEL_DIR_NAME = "models/denoiser";

    public static final String MODEL_GTCRN = GboardVoiceSelectorSettings.DENOISER_GTCRN;
    public static final String MODEL_DPDFNET = GboardVoiceSelectorSettings.DENOISER_DPDFNET;

    public static final String GTCRN_FILENAME = "gtcrn_simple.onnx";
    public static final String DPDFNET_FILENAME = "dpdfnet_baseline.onnx";

    public static final String GTCRN_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/gtcrn_simple.onnx";
    public static final String DPDFNET_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/dpdfnet_baseline.onnx";

    private static final long MIN_GTCRN_BYTES = 200L * 1024L;
    private static final long MIN_DPDFNET_BYTES = 4L * 1024L * 1024L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean DOWNLOADING = new AtomicBoolean(false);
    private static final AtomicBoolean CANCELLED = new AtomicBoolean(false);
    private static volatile String downloadingModelId = "";
    private static volatile int progressPct = 0;

    public interface DownloadCallback {
        void onProgress(int pct, String status);
        void onSuccess();
        void onError(String message);
    }

    private ReikoDenoiserManager() {}

    public static File getModelDir(Context ctx) {
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        return new File(app.getFilesDir(), MODEL_DIR_NAME);
    }

    public static String normalizeModelId(String modelId) {
        return MODEL_DPDFNET.equals(modelId) ? MODEL_DPDFNET : MODEL_GTCRN;
    }

    public static String getFileName(String modelId) {
        return MODEL_DPDFNET.equals(modelId) ? DPDFNET_FILENAME : GTCRN_FILENAME;
    }

    public static String getDownloadUrl(String modelId) {
        return MODEL_DPDFNET.equals(modelId) ? DPDFNET_URL : GTCRN_URL;
    }

    public static long getMinBytes(String modelId) {
        return MODEL_DPDFNET.equals(modelId) ? MIN_DPDFNET_BYTES : MIN_GTCRN_BYTES;
    }

    public static String getDisplayName(String modelId) {
        return MODEL_DPDFNET.equals(modelId) ? "DPDFNet (~8.8 МБ)" : "GTCRN (~0.5 МБ)";
    }

    public static File getModelFile(Context ctx, String modelId) {
        return new File(getModelDir(ctx), getFileName(modelId));
    }

    public static boolean isModelReady(Context ctx, String modelId) {
        if (ctx == null) return false;
        File f = getModelFile(ctx, modelId);
        return f.exists() && f.length() >= getMinBytes(modelId);
    }

    public static boolean isActiveModelReady(Context ctx) {
        if (ctx == null) return false;
        return isModelReady(ctx, GboardVoiceSelectorSettings.getNeuralDenoiserModel(ctx));
    }

    public static boolean isAnyModelReady(Context ctx) {
        return isModelReady(ctx, MODEL_GTCRN) || isModelReady(ctx, MODEL_DPDFNET);
    }

    public static long getInstalledBytes(Context ctx, String modelId) {
        if (ctx == null) return 0L;
        File f = getModelFile(ctx, modelId);
        return f.exists() ? f.length() : 0L;
    }

    public static long getTotalInstalledBytes(Context ctx) {
        if (ctx == null) return 0L;
        return getInstalledBytes(ctx, MODEL_GTCRN) + getInstalledBytes(ctx, MODEL_DPDFNET);
    }

    public static boolean isDownloading() {
        return DOWNLOADING.get();
    }

    public static String getDownloadingModelId() {
        return downloadingModelId;
    }

    public static int getProgressPct() {
        return progressPct;
    }

    public static void cancelDownload() {
        CANCELLED.set(true);
    }

    public static void deleteModel(Context ctx, String modelId) {
        if (ctx == null) return;
        ReikoNeuralDenoiser.release();
        ReikoNeuralDenoiser.resetSessionFailure();
        File f = getModelFile(ctx, modelId);
        if (f.exists()) {
            try { f.delete(); } catch (Throwable ignored) {}
        }
        if (!isAnyModelReady(ctx)) {
            GboardVoiceSelectorSettings.setNeuralDenoiserEnabled(ctx, false);
        }
    }

    public static void deleteAllModels(Context ctx) {
        if (ctx == null) return;
        ReikoNeuralDenoiser.release();
        ReikoNeuralDenoiser.resetSessionFailure();
        File dir = getModelDir(ctx);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                try { f.delete(); } catch (Throwable ignored) {}
            }
        }
        GboardVoiceSelectorSettings.setNeuralDenoiserEnabled(ctx, false);
    }

    public static void downloadAsync(final Context ctx, final String rawModelId, final DownloadCallback cb) {
        if (ctx == null) return;
        final String modelId = normalizeModelId(rawModelId);
        if (!DOWNLOADING.compareAndSet(false, true)) {
            if (cb != null) {
                MAIN.post(() -> cb.onProgress(progressPct, "Загрузка нейро-шумодава уже идёт…"));
            }
            return;
        }
        CANCELLED.set(false);
        downloadingModelId = modelId;
        progressPct = 0;
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        Thread t = new Thread(() -> {
            try {
                File dir = getModelDir(app);
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IllegalStateException("Не удалось создать папку моделей шумодава");
                }
                File target = getModelFile(app, modelId);
                notifyProgress(cb, 2, "Скачиваю " + getDisplayName(modelId) + "…");
                downloadFile(getDownloadUrl(modelId), target, getMinBytes(modelId), modelId, cb);
                ReikoNeuralDenoiser.resetSessionFailure();
                progressPct = 100;
                ReikoVoiceLogger.log(app, "DENOISER", "model_downloaded model=" + modelId + " bytes=" + target.length());
                if (cb != null) MAIN.post(cb::onSuccess);
            } catch (Throwable err) {
                String msg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                ReikoVoiceLogger.log(app, "ERR", "denoiser_dl model=" + modelId + " err=" + msg);
                if (cb != null) MAIN.post(() -> cb.onError(msg));
            } finally {
                downloadingModelId = "";
                DOWNLOADING.set(false);
            }
        }, "ReikoDenoiserDownload");
        t.setDaemon(true);
        t.start();
    }

    private static void notifyProgress(final DownloadCallback cb, final int pct, final String status) {
        progressPct = pct;
        if (cb != null) MAIN.post(() -> cb.onProgress(pct, status));
    }

    private static void downloadFile(
            String urlStr, File target, long minBytes, String modelId, DownloadCallback cb) throws Exception {
        File tmp = new File(target.getParentFile(), target.getName() + ".part");
        if (tmp.exists()) tmp.delete();
        HttpURLConnection conn = null;
        try {
            String curUrl = urlStr;
            int code = -1;
            for (int hop = 0; hop < 6; hop++) {
                if (conn != null) conn.disconnect();
                conn = (HttpURLConnection) new URL(curUrl).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(45000);
                conn.setRequestProperty("User-Agent", "ReiPixelBoard/29.70-prebeta");
                code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.trim().isEmpty()) break;
                    curUrl = loc;
                    continue;
                }
                break;
            }
            if (code != 200) {
                throw new IllegalStateException("HTTP " + code + " при загрузке " + target.getName());
            }
            long totalBytes = conn.getContentLengthLong();
            long estBytes = totalBytes > 0 ? totalBytes : (MODEL_DPDFNET.equals(modelId) ? 9_220_000L : 550_000L);
            byte[] buf = new byte[16384];
            long written = 0L;
            int lastPct = 2;
            try (InputStream raw = new BufferedInputStream(conn.getInputStream(), 16384);
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                int n;
                while ((n = raw.read(buf)) > 0) {
                    if (CANCELLED.get()) {
                        throw new IllegalStateException("Загрузка отменена");
                    }
                    fos.write(buf, 0, n);
                    written += n;
                    int pct = 2 + (int) Math.min(97L, (written * 97L) / Math.max(1L, estBytes));
                    if (pct > lastPct) {
                        lastPct = pct;
                        notifyProgress(cb, pct, getDisplayName(modelId) + ": " + pct + "%");
                    }
                }
                fos.flush();
            }
            if (written < minBytes) {
                throw new IllegalStateException("Файл " + target.getName() + " повреждён (" + written + " Б)");
            }
            if (target.exists()) target.delete();
            if (!tmp.renameTo(target)) {
                throw new IllegalStateException("Не удалось сохранить " + target.getName());
            }
        } catch (Exception e) {
            if (tmp.exists()) tmp.delete();
            throw e;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
