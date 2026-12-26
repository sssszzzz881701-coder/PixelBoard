package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Neural speech enhancement & target-speaker voice isolation powered by sherpa-onnx (v2.0.4+).
 * Uses pure Java reflection so it compiles cleanly without compile-time AAR coupling:
 * - GTCRN mode: gtcrn_simple.onnx (~523 KB) — ultra-fast street/car/TV noise removal.
 * - VoxLock mode: enroll.onnx + chunk_int8.onnx (~77 MB) + user's 4s voice sample WAV —
 *   locks strictly onto the user's voice and strips background voices & noise.
 */
public final class ReikoSpeechDenoiser {
    public static final String GTCRN_DIR_NAME = "models/denoiser";
    public static final String GTCRN_FILE_NAME = "gtcrn_simple.onnx";
    public static final String GTCRN_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/gtcrn_simple.onnx";

    public static final String VOXLOCK_DIR_NAME = "models/voxlock";
    public static final String VOXLOCK_ENROLL_FILE = "enroll.onnx";
    public static final String VOXLOCK_CHUNK_FILE = "chunk_int8.onnx";
    public static final String VOXLOCK_BASE_URL =
            "https://huggingface.co/arbazsiddiqui/voxlock/resolve/main/onnx/v2/";

    private static final Object INIT_LOCK = new Object();
    private static final Object RUN_LOCK = new Object();
    private static final AtomicBoolean GTCRN_DOWNLOADING = new AtomicBoolean(false);
    private static final AtomicBoolean VOXLOCK_DOWNLOADING = new AtomicBoolean(false);

    private static volatile Object cachedDenoiser;
    private static volatile String cachedConfigKey;

    public interface DownloadListener {
        void onProgress(String fileName, int percent, long done, long total);
        void onComplete();
        void onError(String message);
    }

    private ReikoSpeechDenoiser() {}

    private static File filesDir(Context ctx) {
        Context app = ctx.getApplicationContext();
        return (app != null ? app : ctx).getFilesDir();
    }

    public static File getGtcrnFile(Context ctx) {
        return new File(new File(filesDir(ctx), GTCRN_DIR_NAME), GTCRN_FILE_NAME);
    }

    public static File getVoxLockDir(Context ctx) {
        return new File(filesDir(ctx), VOXLOCK_DIR_NAME);
    }

    public static File getVoxLockEnrollFile(Context ctx) {
        return new File(getVoxLockDir(ctx), VOXLOCK_ENROLL_FILE);
    }

    public static File getVoxLockChunkFile(Context ctx) {
        return new File(getVoxLockDir(ctx), VOXLOCK_CHUNK_FILE);
    }

    public static boolean isRuntimeAvailable() {
        try {
            Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiser");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isGtcrnReady(Context ctx) {
        if (ctx == null) return false;
        File f = getGtcrnFile(ctx);
        return f.exists() && f.length() > 100_000L;
    }

    public static boolean isVoxLockReady(Context ctx) {
        if (ctx == null) return false;
        File e = getVoxLockEnrollFile(ctx);
        File c = getVoxLockChunkFile(ctx);
        return e.exists() && e.length() > 1_000_000L && c.exists() && c.length() > 5_000_000L;
    }

    public static String getStatusSummary(Context ctx) {
        if (ctx == null) return "выкл";
        String mode = GboardVoiceSelectorSettings.getDenoiserMode(ctx);
        if (GboardVoiceSelectorSettings.DENOISER_OFF.equals(mode)) {
            return "выкл";
        }
        if (!isRuntimeAvailable()) {
            return "sherpa-onnx недоступен";
        }
        if (GboardVoiceSelectorSettings.DENOISER_VOXLOCK.equals(mode)) {
            if (!isVoxLockReady(ctx)) return "VoxLock не скачан (~77 МБ)";
            boolean hasSample = ReikoSpeakerVerifier.hasVoxLockVoiceSample(ctx);
            return hasSample ? "VoxLock готов (образец голоса ✓)" : "VoxLock готов (автозахват 3 с)";
        }
        return isGtcrnReady(ctx) ? "GTCRN готов (523 КБ)" : "GTCRN скачается автоматически";
    }

    /**
     * Silently downloads gtcrn_simple.onnx (~523 KB) in the background when GTCRN is enabled.
     */
    public static void ensureGtcrnDownloadedAsync(final Context ctx) {
        if (ctx == null || isGtcrnReady(ctx)) return;
        if (!GTCRN_DOWNLOADING.compareAndSet(false, true)) return;
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File target = getGtcrnFile(app);
                    File dir = target.getParentFile();
                    if (dir != null && !dir.exists()) dir.mkdirs();
                    if (target.exists() && target.length() > 100_000L) return;
                    downloadFile(GTCRN_URL, target, GTCRN_FILE_NAME, null, null);
                    ReikoVoiceLogger.log(app, "DENOISE", "gtcrn_downloaded (" + target.length() + " B)");
                } catch (Throwable t) {
                    ReikoVoiceLogger.log(app, "DENOISE", "gtcrn_dl_skip: " + t.getMessage());
                } finally {
                    GTCRN_DOWNLOADING.set(false);
                }
            }
        }, "reiko-gtcrn-dl").start();
    }

    public static void downloadGtcrnAsync(final Context ctx, final DownloadListener listener) {
        final Handler main = new Handler(Looper.getMainLooper());
        if (ctx == null) {
            postError(main, listener, "Нет контекста");
            return;
        }
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        if (isGtcrnReady(app)) {
            main.post(new Runnable() {
                @Override public void run() { if (listener != null) listener.onComplete(); }
            });
            return;
        }
        if (!GTCRN_DOWNLOADING.compareAndSet(false, true)) {
            postError(main, listener, "Загрузка GTCRN уже идёт");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File target = getGtcrnFile(app);
                    File dir = target.getParentFile();
                    if (dir != null && !dir.exists() && !dir.mkdirs()) {
                        postError(main, listener, "Не удалось создать папку для GTCRN");
                        return;
                    }
                    downloadFile(GTCRN_URL, target, GTCRN_FILE_NAME, main, listener);
                    main.post(new Runnable() {
                        @Override public void run() { if (listener != null) listener.onComplete(); }
                    });
                } catch (Throwable t) {
                    postError(main, listener, "Ошибка загрузки GTCRN: " + t.getMessage());
                } finally {
                    GTCRN_DOWNLOADING.set(false);
                }
            }
        }, "reiko-gtcrn-dl-ui").start();
    }

    public static void downloadVoxLockAsync(final Context ctx, final DownloadListener listener) {
        final Handler main = new Handler(Looper.getMainLooper());
        if (ctx == null) {
            postError(main, listener, "Нет контекста");
            return;
        }
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        if (isVoxLockReady(app)) {
            main.post(new Runnable() {
                @Override public void run() { if (listener != null) listener.onComplete(); }
            });
            return;
        }
        if (!VOXLOCK_DOWNLOADING.compareAndSet(false, true)) {
            postError(main, listener, "Загрузка VoxLock уже идёт");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = getVoxLockDir(app);
                    if (!dir.exists() && !dir.mkdirs()) {
                        postError(main, listener, "Не удалось создать папку для VoxLock");
                        return;
                    }
                    File enroll = getVoxLockEnrollFile(app);
                    if (!enroll.exists() || enroll.length() <= 1_000_000L) {
                        downloadFile(VOXLOCK_BASE_URL + VOXLOCK_ENROLL_FILE, enroll, VOXLOCK_ENROLL_FILE, main, listener);
                    }
                    File chunk = getVoxLockChunkFile(app);
                    if (!chunk.exists() || chunk.length() <= 5_000_000L) {
                        downloadFile(VOXLOCK_BASE_URL + VOXLOCK_CHUNK_FILE, chunk, VOXLOCK_CHUNK_FILE, main, listener);
                    }
                    ReikoVoiceLogger.log(app, "DENOISE", "voxlock_downloaded");
                    main.post(new Runnable() {
                        @Override public void run() { if (listener != null) listener.onComplete(); }
                    });
                } catch (Throwable t) {
                    postError(main, listener, "Ошибка загрузки VoxLock: " + t.getMessage());
                } finally {
                    VOXLOCK_DOWNLOADING.set(false);
                }
            }
        }, "reiko-voxlock-dl").start();
    }

    public static void releaseCached() {
        synchronized (INIT_LOCK) {
            Object old = cachedDenoiser;
            cachedDenoiser = null;
            cachedConfigKey = null;
            if (old != null) {
                synchronized (RUN_LOCK) {
                    releaseQuietly(old);
                }
            }
        }
    }

    /**
     * Enhances a 16 kHz float[] audio chunk using the active denoiser mode (GTCRN or VoxLock).
     * Returns the original array untouched if denoiser is OFF, model isn't ready, or any error occurs.
     */
    public static float[] enhanceFloat16k(Context ctx, float[] samples) {
        if (ctx == null || samples == null || samples.length < 1600) return samples;
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        String mode = GboardVoiceSelectorSettings.getDenoiserMode(app);
        if (GboardVoiceSelectorSettings.DENOISER_OFF.equals(mode)) return samples;
        if (!isRuntimeAvailable()) return samples;

        if (GboardVoiceSelectorSettings.DENOISER_GTCRN.equals(mode)) {
            if (!isGtcrnReady(app)) {
                ensureGtcrnDownloadedAsync(app);
                return samples;
            }
        } else if (GboardVoiceSelectorSettings.DENOISER_VOXLOCK.equals(mode)) {
            if (!isVoxLockReady(app)) {
                return samples;
            }
        } else {
            return samples;
        }

        try {
            Object preDenoiser = getOrInitDenoiser(app, mode);
            if (preDenoiser == null) return samples;
            synchronized (RUN_LOCK) {
                Object denoiser = cachedDenoiser != null ? cachedDenoiser : preDenoiser;
                long t0 = SystemClock.uptimeMillis();
                Method runMethod = denoiser.getClass().getMethod("run", float[].class, int.class);
                Object denoisedObj = runMethod.invoke(denoiser, samples, 16000);
                if (denoisedObj != null) {
                    Object outObj = denoisedObj.getClass().getMethod("getSamples").invoke(denoisedObj);
                    if (outObj instanceof float[]) {
                        float[] out = (float[]) outObj;
                        long ms = SystemClock.uptimeMillis() - t0;
                        if (out.length >= 800) {
                            try {
                                ReikoVoiceLogger.logEvent(app, "DENOISE", "enhanced",
                                        new JSONObject()
                                                .put("mode", mode)
                                                .put("ms", ms)
                                                .put("in_n", samples.length)
                                                .put("out_n", out.length));
                            } catch (Throwable ignored) {}
                            return out;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            try {
                ReikoVoiceLogger.log(app, "DENOISE", "err=" + t.getClass().getSimpleName() + ": " + t.getMessage());
            } catch (Throwable ignored) {}
        }
        return samples;
    }

    private static Object getOrInitDenoiser(Context app, String mode) throws Exception {
        String samplePath = "";
        long sampleMtime = 0L;
        if (GboardVoiceSelectorSettings.DENOISER_VOXLOCK.equals(mode)) {
            File sf = ReikoSpeakerVerifier.getVoxLockVoiceSampleFile(app);
            if (sf != null && sf.exists() && sf.length() > 16000L) {
                samplePath = sf.getAbsolutePath();
                sampleMtime = sf.lastModified();
            }
        }
        String desiredKey = mode + "|" + samplePath + "|" + sampleMtime;
        Object cur = cachedDenoiser;
        if (cur != null && desiredKey.equals(cachedConfigKey)) {
            return cur;
        }
        synchronized (INIT_LOCK) {
            if (cachedDenoiser != null && desiredKey.equals(cachedConfigKey)) {
                return cachedDenoiser;
            }
            Object built = createDenoiserInstance(app, mode, samplePath);
            Object old = cachedDenoiser;
            cachedDenoiser = built;
            cachedConfigKey = desiredKey;
            if (old != null && old != built) {
                synchronized (RUN_LOCK) {
                    releaseQuietly(old);
                }
            }
            return built;
        }
    }

    private static Object createDenoiserInstance(Context app, String mode, String samplePath) throws Exception {
        Class<?> modelCfgCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig");
        Object modelCfg = modelCfgCls.getDeclaredConstructor().newInstance();

        if (GboardVoiceSelectorSettings.DENOISER_VOXLOCK.equals(mode)) {
            Class<?> vlCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserVoxLockModelConfig");
            Object vl = vlCls.getDeclaredConstructor().newInstance();
            vlCls.getMethod("setEnrollModel", String.class).invoke(vl, getVoxLockEnrollFile(app).getAbsolutePath());
            vlCls.getMethod("setChunkModel", String.class).invoke(vl, getVoxLockChunkFile(app).getAbsolutePath());
            if (samplePath != null && !samplePath.isEmpty()) {
                vlCls.getMethod("setVoiceSample", String.class).invoke(vl, samplePath);
            }
            modelCfgCls.getMethod("setVoxlock", vlCls).invoke(modelCfg, vl);
        } else {
            Class<?> gtcrnCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserGtcrnModelConfig");
            Object gtcrn = gtcrnCls.getDeclaredConstructor().newInstance();
            gtcrnCls.getMethod("setModel", String.class).invoke(gtcrn, getGtcrnFile(app).getAbsolutePath());
            modelCfgCls.getMethod("setGtcrn", gtcrnCls).invoke(modelCfg, gtcrn);
        }

        modelCfgCls.getMethod("setNumThreads", int.class).invoke(modelCfg, 2);
        modelCfgCls.getMethod("setDebug", boolean.class).invoke(modelCfg, false);
        modelCfgCls.getMethod("setProvider", String.class).invoke(modelCfg, "cpu");

        Class<?> cfgCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserConfig");
        Object cfg = cfgCls.getDeclaredConstructor().newInstance();
        cfgCls.getMethod("setModel", modelCfgCls).invoke(cfg, modelCfg);

        Class<?> denoiserCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiser");
        Constructor<?> ctor = denoiserCls.getConstructor(AssetManager.class, cfgCls);
        return ctor.newInstance(null, cfg);
    }

    private static void releaseQuietly(Object denoiser) {
        if (denoiser == null) return;
        try {
            denoiser.getClass().getMethod("release").invoke(denoiser);
        } catch (Throwable ignored) {}
    }

    private static void downloadFile(
            String urlStr, File target, final String label, final Handler main, final DownloadListener listener)
            throws Exception {
        File part = new File(target.getParentFile(), target.getName() + ".part");
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IllegalStateException("HTTP " + code);
            }
            final long total = conn.getContentLength();
            in = new BufferedInputStream(conn.getInputStream());
            out = new FileOutputStream(part);
            byte[] buf = new byte[16384];
            long done = 0L;
            int lastPct = -1;
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                done += n;
                int pct = total > 0 ? (int) Math.min(100L, (done * 100L) / total) : -1;
                if (main != null && listener != null && pct != lastPct && (pct % 15 == 0 || pct == 100)) {
                    lastPct = pct;
                    final int fPct = pct;
                    final long fDone = done;
                    main.post(new Runnable() {
                        @Override public void run() { listener.onProgress(label, fPct, fDone, total); }
                    });
                }
            }
            out.flush();
            out.close();
            out = null;
            if (target.exists()) target.delete();
            if (!part.renameTo(target)) {
                throw new IllegalStateException("Не удалось сохранить " + label);
            }
        } catch (Exception e) {
            if (part.exists()) part.delete();
            throw e;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (out != null) out.close(); } catch (Throwable ignored) {}
            if (conn != null) conn.disconnect();
        }
    }

    private static void postError(Handler h, final DownloadListener l, final String msg) {
        h.post(new Runnable() {
            @Override public void run() { if (l != null) l.onError(msg); }
        });
    }
}
