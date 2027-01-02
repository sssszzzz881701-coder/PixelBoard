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
import java.util.zip.GZIPInputStream;

/**
 * 29.50: Downloads and manages TinyASR-RU-IT (alesha-pro/TinyASR-RU-IT, Apache-2.0, ~31.8 MiB INT4)
 * with fallback to stock Telegram TinyASR + Silero VAD v5.
 */
public final class ReikoTinyAsrManager {
    public static final String MODEL_DIR_NAME = "models/tinyasr";
    public static final String ASR_FILENAME = "en-ru-uk.tzf";
    public static final String VAD_FILENAME = "silero_vad_v5.onnx";
    public static final String RU_IT_MARKER_FILENAME = "tinyasr_ru_it.marker";

    public static final String ASR_URL =
            "https://huggingface.co/alesha-pro/TinyASR-RU-IT/resolve/main/en-ru-uk.tzf.gz";
    public static final String ASR_FALLBACK_URL =
            "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/en-ru-uk.tzf.gz";
    public static final String VAD_URL =
            "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/silero_vad.onnx.gz";

    private static final long MIN_ASR_BYTES = 20L * 1024L * 1024L;
    private static final long MIN_VAD_BYTES = 1000L * 1024L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean DOWNLOADING = new AtomicBoolean(false);
    private static final AtomicBoolean CANCELLED = new AtomicBoolean(false);
    private static volatile int progressPct = 0;

    public interface DownloadCallback {
        void onProgress(int pct, String status);
        void onSuccess();
        void onError(String message);
    }

    private ReikoTinyAsrManager() {}

    public static File getModelDir(Context ctx) {
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        return new File(app.getFilesDir(), MODEL_DIR_NAME);
    }

    public static File getAsrFile(Context ctx) {
        return new File(getModelDir(ctx), ASR_FILENAME);
    }

    public static File getVadFile(Context ctx) {
        // 29.26: TinyASR strictly requires Silero VAD v5/v6 (~2.2 MB), never GigaAM's v4 (~629 KB).
        return new File(getModelDir(ctx), VAD_FILENAME);
    }

    public static File getRuItMarkerFile(Context ctx) {
        return new File(getModelDir(ctx), RU_IT_MARKER_FILENAME);
    }

    public static boolean isModelReady(Context ctx) {
        if (ctx == null) return false;
        File asr = getAsrFile(ctx);
        File vad = getVadFile(ctx);
        return asr.exists() && asr.length() >= MIN_ASR_BYTES
                && vad.exists() && vad.length() >= MIN_VAD_BYTES;
    }

    /** 29.50: True if the installed TinyASR weights come from alesha-pro/TinyASR-RU-IT. */
    public static boolean isRuItInstalled(Context ctx) {
        if (!isModelReady(ctx)) return false;
        File marker = getRuItMarkerFile(ctx);
        return marker.exists();
    }

    public static boolean isDownloading() {
        return DOWNLOADING.get();
    }

    public static int getProgressPct() {
        return progressPct;
    }

    public static long getInstalledBytes(Context ctx) {
        if (ctx == null) return 0L;
        File asr = getAsrFile(ctx);
        return asr.exists() ? asr.length() : 0L;
    }

    public static void cancelDownload() {
        CANCELLED.set(true);
    }

    public static void deleteModel(Context ctx) {
        if (ctx == null) return;
        ReikoTinyAsrEngine.release();
        File dir = getModelDir(ctx);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                try { f.delete(); } catch (Throwable ignored) {}
            }
        }
    }

    public static void downloadAsync(final Context ctx, final DownloadCallback cb) {
        downloadAsync(ctx, false, cb);
    }

    /**
     * 29.50: Downloads TinyASR-RU-IT (or upgrades an existing stock Telegram model when forceReplaceAsr is true).
     */
    public static void downloadAsync(final Context ctx, final boolean forceReplaceAsr, final DownloadCallback cb) {
        if (ctx == null) return;
        if (!DOWNLOADING.compareAndSet(false, true)) {
            if (cb != null) MAIN.post(() -> cb.onProgress(progressPct, "Загрузка TinyASR-RU-IT уже идёт…"));
            return;
        }
        CANCELLED.set(false);
        progressPct = 0;
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        Thread t = new Thread(() -> {
            try {
                File dir = getModelDir(app);
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IllegalStateException("Не удалось создать папку моделей TinyASR");
                }
                File ownVad = new File(dir, VAD_FILENAME);
                if (!ownVad.exists() || ownVad.length() < MIN_VAD_BYTES) {
                    notifyProgress(cb, 2, "Скачиваю Silero VAD…");
                    downloadAndGunzip(VAD_URL, ownVad, MIN_VAD_BYTES, 2, 10, cb);
                }
                File asr = getAsrFile(app);
                File marker = getRuItMarkerFile(app);
                boolean needAsr = !asr.exists() || asr.length() < MIN_ASR_BYTES
                        || (forceReplaceAsr && !marker.exists());
                if (needAsr) {
                    if (forceReplaceAsr) {
                        ReikoTinyAsrEngine.release();
                    }
                    notifyProgress(cb, 10, "Скачиваю TinyASR-RU-IT (32 МБ)…");
                    boolean usedRuIt = false;
                    try {
                        downloadAndGunzip(ASR_URL, asr, MIN_ASR_BYTES, 10, 99, cb);
                        usedRuIt = true;
                    } catch (Throwable primaryErr) {
                        if (forceReplaceAsr || CANCELLED.get()) {
                            throw primaryErr;
                        }
                        ReikoVoiceLogger.log(app, "TINYASR", "ru_it_fallback: " + primaryErr.getMessage());
                        notifyProgress(cb, 10, "Переключаюсь на зеркало TinyASR…");
                        downloadAndGunzip(ASR_FALLBACK_URL, asr, MIN_ASR_BYTES, 10, 99, cb);
                    }
                    if (usedRuIt) {
                        try (FileOutputStream mf = new FileOutputStream(marker)) {
                            mf.write("alesha-pro/TinyASR-RU-IT\n".getBytes("UTF-8"));
                        } catch (Throwable ignored) {}
                    }
                }
                progressPct = 100;
                ReikoVoiceLogger.log(app, "TINYASR", "model_downloaded variant="
                        + (marker.exists() ? "ru_it" : "stock") + " bytes=" + asr.length());
                if (cb != null) MAIN.post(cb::onSuccess);
            } catch (Throwable err) {
                String msg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                ReikoVoiceLogger.log(app, "ERR", "tinyasr_dl: " + msg);
                if (cb != null) MAIN.post(() -> cb.onError(msg));
            } finally {
                DOWNLOADING.set(false);
            }
        }, "ReikoTinyAsrDownload");
        t.setDaemon(true);
        t.start();
    }

    private static void notifyProgress(final DownloadCallback cb, final int pct, final String status) {
        progressPct = pct;
        if (cb != null) MAIN.post(() -> cb.onProgress(pct, status));
    }

    private static void downloadAndGunzip(
            String urlStr, File target, long minBytes, int pStart, int pEnd, DownloadCallback cb) throws Exception {
        File tmp = new File(target.getParentFile(), target.getName() + ".part");
        if (tmp.exists()) tmp.delete();
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(45000);
            conn.setRequestProperty("User-Agent", "ReiPixelBoard/29.70-prebeta");
            int code = conn.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                conn = (HttpURLConnection) new URL(loc).openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(45000);
                code = conn.getResponseCode();
            }
            if (code != 200) {
                throw new IllegalStateException("HTTP " + code + " при загрузке " + target.getName());
            }
            long totalComp = conn.getContentLengthLong();
            long estUncomp = totalComp > 0 ? (long) (totalComp * 1.15) : (38L * 1024L * 1024L);
            byte[] buf = new byte[32768];
            long written = 0L;
            int lastPct = pStart;
            try (InputStream raw = new BufferedInputStream(conn.getInputStream(), 32768);
                 GZIPInputStream gis = new GZIPInputStream(raw, 32768);
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                int n;
                while ((n = gis.read(buf)) > 0) {
                    if (CANCELLED.get()) {
                        throw new IllegalStateException("Загрузка отменена");
                    }
                    fos.write(buf, 0, n);
                    written += n;
                    int pct = pStart + (int) Math.min(pEnd - pStart, (written * (pEnd - pStart)) / Math.max(1L, estUncomp));
                    if (pct > lastPct) {
                        lastPct = pct;
                        notifyProgress(cb, pct, "TinyASR: " + pct + "% (" + (written / (1024 * 1024)) + " МБ)");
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
