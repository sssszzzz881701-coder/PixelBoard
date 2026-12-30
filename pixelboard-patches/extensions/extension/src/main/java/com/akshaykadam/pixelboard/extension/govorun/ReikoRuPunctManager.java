package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 29.39: Downloads and manages ekhodzitsky/rupunct-small-onnx (~29 MB INT8 ONNX, MIT)
 * for instant (~20-50 ms) Russian punctuation & capitalization restoration.
 */
public final class ReikoRuPunctManager {
    public static final String MODEL_DIR_NAME = "models/rupunct";
    public static final String ONNX_FILENAME = "rupunct_small_int8.onnx";
    public static final String TOKENIZER_FILENAME = "tokenizer.json";
    public static final String CONFIG_FILENAME = "config.json";

    private static final String BASE_URL =
            "https://huggingface.co/ekhodzitsky/rupunct-small-onnx/resolve/main/";
    public static final String ONNX_URL = BASE_URL + ONNX_FILENAME;
    public static final String TOKENIZER_URL = BASE_URL + TOKENIZER_FILENAME;
    public static final String CONFIG_URL = BASE_URL + CONFIG_FILENAME;

    private static final long MIN_ONNX_BYTES = 18L * 1024L * 1024L;
    private static final long MIN_TOKENIZER_BYTES = 200L * 1024L;
    private static final long MIN_CONFIG_BYTES = 200L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean DOWNLOADING = new AtomicBoolean(false);
    private static final AtomicBoolean CANCELLED = new AtomicBoolean(false);
    private static volatile int progressPct = 0;

    public interface DownloadCallback {
        void onProgress(int pct, String status);
        void onSuccess();
        void onError(String message);
    }

    private ReikoRuPunctManager() {}

    public static File getModelDir(Context ctx) {
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        return new File(app.getFilesDir(), MODEL_DIR_NAME);
    }

    public static File getOnnxFile(Context ctx) {
        return new File(getModelDir(ctx), ONNX_FILENAME);
    }

    public static File getTokenizerFile(Context ctx) {
        return new File(getModelDir(ctx), TOKENIZER_FILENAME);
    }

    public static File getConfigFile(Context ctx) {
        return new File(getModelDir(ctx), CONFIG_FILENAME);
    }

    public static boolean isModelReady(Context ctx) {
        if (ctx == null) return false;
        File onnx = getOnnxFile(ctx);
        File tok = getTokenizerFile(ctx);
        File cfg = getConfigFile(ctx);
        return onnx.exists() && onnx.length() >= MIN_ONNX_BYTES
                && tok.exists() && tok.length() >= MIN_TOKENIZER_BYTES
                && cfg.exists() && cfg.length() >= MIN_CONFIG_BYTES;
    }

    public static boolean isDownloading() {
        return DOWNLOADING.get();
    }

    public static int getProgressPct() {
        return progressPct;
    }

    public static long getInstalledBytes(Context ctx) {
        if (ctx == null) return 0L;
        long total = 0L;
        File onnx = getOnnxFile(ctx);
        File tok = getTokenizerFile(ctx);
        File cfg = getConfigFile(ctx);
        if (onnx.exists()) total += onnx.length();
        if (tok.exists()) total += tok.length();
        if (cfg.exists()) total += cfg.length();
        return total;
    }

    public static void cancelDownload() {
        CANCELLED.set(true);
    }

    public static void deleteModel(Context ctx) {
        if (ctx == null) return;
        ReikoRuPunctEngine.release();
        File dir = getModelDir(ctx);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                try { f.delete(); } catch (Throwable ignored) {}
            }
        }
    }

    public static void downloadAsync(final Context ctx, final DownloadCallback cb) {
        if (ctx == null) return;
        if (!DOWNLOADING.compareAndSet(false, true)) {
            if (cb != null) MAIN.post(() -> cb.onProgress(progressPct, "Загрузка RuPunct уже идёт…"));
            return;
        }
        CANCELLED.set(false);
        progressPct = 0;
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        Thread t = new Thread(() -> {
            try {
                File dir = getModelDir(app);
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IllegalStateException("Не удалось создать папку моделей RuPunct");
                }
                File cfg = getConfigFile(app);
                if (!cfg.exists() || cfg.length() < MIN_CONFIG_BYTES) {
                    notifyProgress(cb, 2, "Скачиваю config.json…");
                    downloadRaw(CONFIG_URL, cfg, MIN_CONFIG_BYTES, 2, 5, cb);
                }
                File tok = getTokenizerFile(app);
                if (!tok.exists() || tok.length() < MIN_TOKENIZER_BYTES) {
                    notifyProgress(cb, 6, "Скачиваю словарь WordPiece (tokenizer.json)…");
                    downloadRaw(TOKENIZER_URL, tok, MIN_TOKENIZER_BYTES, 6, 15, cb);
                }
                File onnx = getOnnxFile(app);
                if (!onnx.exists() || onnx.length() < MIN_ONNX_BYTES) {
                    notifyProgress(cb, 16, "Скачиваю RuPunct INT8 ONNX (~29 МБ)…");
                    downloadRaw(ONNX_URL, onnx, MIN_ONNX_BYTES, 16, 99, cb);
                }
                progressPct = 100;
                ReikoVoiceLogger.log(app, "RUPUNCT", "model_downloaded bytes=" + getInstalledBytes(app));
                if (cb != null) MAIN.post(cb::onSuccess);
            } catch (Throwable err) {
                String msg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                ReikoVoiceLogger.log(app, "ERR", "rupunct_dl: " + msg);
                if (cb != null) MAIN.post(() -> cb.onError(msg));
            } finally {
                DOWNLOADING.set(false);
            }
        }, "ReikoRuPunctDownload");
        t.setDaemon(true);
        t.start();
    }

    private static void notifyProgress(final DownloadCallback cb, final int pct, final String status) {
        progressPct = pct;
        if (cb != null) MAIN.post(() -> cb.onProgress(pct, status));
    }

    private static void downloadRaw(
            String urlStr, File target, long minBytes, int pStart, int pEnd, DownloadCallback cb) throws Exception {
        File tmp = new File(target.getParentFile(), target.getName() + ".part");
        if (tmp.exists()) tmp.delete();
        HttpURLConnection conn = null;
        try {
            String curUrl = urlStr;
            for (int hop = 0; hop < 5; hop++) {
                URL url = new URL(curUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(45000);
                conn.setRequestProperty("User-Agent", "ReiPixelBoard/29.39");
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (loc == null || loc.isEmpty()) throw new IllegalStateException("Empty redirect");
                    curUrl = loc;
                    continue;
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IllegalStateException("HTTP " + code + " для " + target.getName());
                }
                break;
            }
            long contentLen = conn.getContentLengthLong();
            long written = 0L;
            int lastReported = pStart;
            byte[] buf = new byte[32768];
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 FileOutputStream out = new FileOutputStream(tmp)) {
                int r;
                while ((r = in.read(buf)) != -1) {
                    if (CANCELLED.get()) {
                        throw new IllegalStateException("Загрузка отменена");
                    }
                    out.write(buf, 0, r);
                    written += r;
                    if (contentLen > 0) {
                        int pct = pStart + (int) (((pEnd - pStart) * written) / contentLen);
                        if (pct > lastReported && pct <= pEnd) {
                            lastReported = pct;
                            notifyProgress(cb, pct, "Скачиваю " + target.getName() + " (" + pct + "%)");
                        }
                    }
                }
                out.flush();
            }
            if (written < minBytes) {
                tmp.delete();
                throw new IllegalStateException("Файл " + target.getName() + " скачан не полностью (" + written + " Б)");
            }
            if (target.exists()) target.delete();
            if (!tmp.renameTo(target)) {
                throw new IllegalStateException("Не удалось сохранить " + target.getName());
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
