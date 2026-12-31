package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Process;
import android.os.SystemClock;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import org.json.JSONObject;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-app offline GigaAM-v4 RNN-T INT8 inference engine backed by sherpa-onnx (v2.0.4+).
 * 0925-29:
 * - modified_beam_search (max_active_paths=4) + hotwords.txt + bpe.vocab with automatic fallback to greedy_search.
 * - Strict single-init guard (PREWARMING AtomicBoolean + config fingerprint + normalized appCtx + native release on config change).
 * - Direct float[] 16kHz decode path for Silero VAD SpeechSegments (zero PCM roundtrip).
 * - Configurable CPU threads (4 vs 6) + built-in mic-free benchmark.
 */
public final class ReikoGigaAmEngine {
    private static final Object INIT_LOCK = new Object();
    private static final java.util.concurrent.locks.ReentrantLock DECODE_LOCK =
            new java.util.concurrent.locks.ReentrantLock(true);

    private static final android.os.Handler IDLE_MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static volatile long lastDecodeUptimeMs = 0L;
    private static volatile Context lastEngineAppCtx = null;
    private static final Runnable GIGAAM_IDLE_UNLOAD = new Runnable() {
        @Override
        public void run() {
            final Context ctx = lastEngineAppCtx;
            final int mins = ctx != null ? GboardVoiceSelectorSettings.getModelIdleUnloadMin(ctx) : 5;
            if (mins <= 0) return;
            long limitMs = mins * 60_000L;
            if (android.os.SystemClock.uptimeMillis() - lastDecodeUptimeMs < limitMs - 1000L) return;
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    if (!DECODE_LOCK.tryLock()) return;
                    try {
                        if (cachedRecognizer != null) {
                            Object old = cachedRecognizer;
                            cachedRecognizer = null;
                            cachedConfigKey = null;
                            releaseQuietly(old);
                            try {
                                if (ctx != null) {
                                    ReikoVoiceLogger.log(ctx, "GIGAAM", "unloaded_ram idle_min=" + mins);
                                }
                            } catch (Throwable ignored) {}
                        }
                    } finally {
                        DECODE_LOCK.unlock();
                    }
                }
            }, "ReikoGigaAmUnload");
            t.setDaemon(true);
            t.start();
        }
    };

    public static void scheduleIdleUnload(Context ctx) {
        if (ctx != null) lastEngineAppCtx = ctx.getApplicationContext();
        lastDecodeUptimeMs = android.os.SystemClock.uptimeMillis();
        IDLE_MAIN.removeCallbacks(GIGAAM_IDLE_UNLOAD);
        int mins = lastEngineAppCtx != null ? GboardVoiceSelectorSettings.getModelIdleUnloadMin(lastEngineAppCtx) : 5;
        if (mins > 0) {
            IDLE_MAIN.postDelayed(GIGAAM_IDLE_UNLOAD, mins * 60_000L);
        }
    }

    public static boolean isDecodeBusy() {
        return DECODE_LOCK.isLocked();
    }

    public static boolean isLoaded() {
        return cachedRecognizer != null;
    }

    /** 29.28: Immediately free GigaAM-v4 (~740 MB) from RAM when user disables 2-Pass/Conveyor. */
    public static void unloadNow(final Context ctx) {
        IDLE_MAIN.removeCallbacks(GIGAAM_IDLE_UNLOAD);
        final Context app = ctx != null ? ctx.getApplicationContext() : lastEngineAppCtx;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                if (!DECODE_LOCK.tryLock()) return;
                try {
                    if (cachedRecognizer != null) {
                        Object old = cachedRecognizer;
                        cachedRecognizer = null;
                        cachedConfigKey = null;
                        releaseQuietly(old);
                        try {
                            if (app != null) {
                                ReikoVoiceLogger.log(app, "GIGAAM", "unloaded_ram manual_toggle");
                            }
                        } catch (Throwable ignored) {}
                    }
                } finally {
                    DECODE_LOCK.unlock();
                }
            }
        }, "ReikoGigaAmUnloadNow");
        t.setDaemon(true);
        t.start();
    }
    private static final AtomicInteger INIT_COUNT = new AtomicInteger(0);
    private static final AtomicBoolean PREWARMING = new AtomicBoolean(false);

    private static volatile Object cachedRecognizer;
    private static volatile String cachedConfigKey;
    private static volatile int cachedThreads = 4;
    private static volatile String cachedActiveDecodeMethod = "greedy_search";
    // 29.15: Removed permanent second OfflineRecognizer cache to avoid doubling native_heap (~740MB -> ~1.48GB).

    private ReikoGigaAmEngine() {}

    public static boolean isRuntimeAvailable() {
        try {
            Class.forName("com.k2fsa.sherpa.onnx.OfflineRecognizer");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Safely pre-warms the singleton recognizer once on a background thread.
     * Guarded by PREWARMING so rapid calls never spawn duplicate threads.
     */
    public static void prewarmAsync(final Context ctx) {
        if (ctx == null || cachedRecognizer != null) return;
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        if (!isRuntimeAvailable() || !ReikoGigaAmManager.isModelReady(appCtx)) return;
        if (!PREWARMING.compareAndSet(false, true)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    getOrInitRecognizer(appCtx);
                } catch (Throwable ignored) {
                } finally {
                    PREWARMING.set(false);
                }
            }
        }, "ReikoGigaAmPrewarm").start();
    }

    private static Object createRecognizerInstance(
            Context logCtx,
            File dir,
            int numThreads,
            String decodingMethod,
            File hotwordsFile,
            String provider) throws Exception {
        String enc = new File(dir, "encoder.int8.onnx").getAbsolutePath();
        String dec = new File(dir, "decoder.onnx").getAbsolutePath();
        String join = new File(dir, "joiner.onnx").getAbsolutePath();
        String tokens = new File(dir, "tokens.txt").getAbsolutePath();
        File bpeVocabFile = new File(dir, "bpe.vocab");
        boolean useMbs = GboardVoiceSelectorSettings.DECODE_MODIFIED_BEAM.equals(decodingMethod);

        Class<?> featCls = Class.forName("com.k2fsa.sherpa.onnx.FeatureConfig");
        Object feat = featCls.getDeclaredConstructor().newInstance();
        invokeSetter(logCtx, featCls, feat, "setSampleRate", int.class, 16000);
        invokeSetter(logCtx, featCls, feat, "setFeatureDim", int.class, 64);

        Class<?> transCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig");
        Object trans = transCls.getDeclaredConstructor().newInstance();
        invokeSetter(logCtx, transCls, trans, "setEncoder", String.class, enc);
        invokeSetter(logCtx, transCls, trans, "setDecoder", String.class, dec);
        invokeSetter(logCtx, transCls, trans, "setJoiner", String.class, join);

        Class<?> modelCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineModelConfig");
        Object model = modelCls.getDeclaredConstructor().newInstance();
        invokeSetter(logCtx, modelCls, model, "setTransducer", transCls, trans);
        invokeSetter(logCtx, modelCls, model, "setTokens", String.class, tokens);
        invokeSetter(logCtx, modelCls, model, "setNumThreads", int.class, numThreads);
        invokeSetter(logCtx, modelCls, model, "setDebug", boolean.class, false);
        String safeProvider = (provider != null && !provider.trim().isEmpty()) ? provider.trim() : "cpu";
        invokeSetter(logCtx, modelCls, model, "setProvider", String.class, safeProvider);
        invokeSetter(logCtx, modelCls, model, "setModelType", String.class, "nemo_transducer");

        boolean hasHotwords = useMbs && hotwordsFile != null && hotwordsFile.exists() && hotwordsFile.length() > 0L
                && bpeVocabFile.exists() && bpeVocabFile.length() > 0L;
        if (hasHotwords) {
            invokeSetter(logCtx, modelCls, model, "setModelingUnit", String.class, "bpe");
            invokeSetter(logCtx, modelCls, model, "setBpeVocab", String.class, bpeVocabFile.getAbsolutePath());
        }

        Class<?> cfgCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineRecognizerConfig");
        Object cfg = cfgCls.getDeclaredConstructor().newInstance();
        invokeSetter(logCtx, cfgCls, cfg, "setFeatConfig", featCls, feat);
        invokeSetter(logCtx, cfgCls, cfg, "setModelConfig", modelCls, model);
        boolean effectiveMbs = useMbs && hasHotwords;
        invokeSetter(logCtx, cfgCls, cfg, "setDecodingMethod", String.class,
                effectiveMbs ? "modified_beam_search" : "greedy_search");
        if (effectiveMbs) {
            // 29.46: Full 4-path beam + gentler hotwords_score (0.9f) so casual/soft speech is not overwritten
            invokeSetter(logCtx, cfgCls, cfg, "setMaxActivePaths", int.class, 4);
            invokeSetter(logCtx, cfgCls, cfg, "setHotwordsFile", String.class, hotwordsFile.getAbsolutePath());
            invokeSetter(logCtx, cfgCls, cfg, "setHotwordsScore", float.class, 0.9f);
        }

        Class<?> recCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineRecognizer");
        Constructor<?> ctor = recCls.getConstructor(AssetManager.class, cfgCls);
        return ctor.newInstance(null, cfg);
    }

    private static void releaseQuietly(Object rec) {
        if (rec == null) return;
        try {
            rec.getClass().getMethod("release").invoke(rec);
        } catch (Throwable ignored) {}
    }

    private static Object getOrInitRecognizer(Context ctx) throws Exception {
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        File dir = ReikoGigaAmManager.getModelDir(appCtx);
        String dirPath = dir.getAbsolutePath();
        int desiredThreads = GboardVoiceSelectorSettings.getGigaAmThreads(appCtx);
        String desiredDecode = GboardVoiceSelectorSettings.getGigaAmDecodingMethod(appCtx);
        String desiredProvider = GboardVoiceSelectorSettings.getGigaAmProvider(appCtx);
        String rawHotwords = GboardVoiceSelectorSettings.getGigaAmHotwords(appCtx);
        String desiredKey = dirPath + "|" + desiredThreads + "|" + desiredDecode + "|" + desiredProvider + "|" + rawHotwords.hashCode();

        Object cur = cachedRecognizer;
        if (cur != null && desiredKey.equals(cachedConfigKey)) {
            return cur;
        }
        synchronized (INIT_LOCK) {
            if (cachedRecognizer != null && desiredKey.equals(cachedConfigKey)) {
                return cachedRecognizer;
            }
            if (!ReikoGigaAmManager.isModelReady(appCtx)) {
                throw new IllegalStateException("Модель GigaAM-v4 не загружена");
            }
            String reason = (cachedRecognizer == null) ? "cold_start" : "config_changed";
            File hwFile = GboardVoiceSelectorSettings.DECODE_MODIFIED_BEAM.equals(desiredDecode)
                    ? ReikoGigaAmManager.syncHotwordsFile(appCtx, rawHotwords)
                    : null;

            long t0 = SystemClock.uptimeMillis();
            Object rec = null;
            String actualMethod = desiredDecode;
            String actualProvider = desiredProvider;
            boolean fellBack = false;
            try {
                rec = createRecognizerInstance(appCtx, dir, desiredThreads, desiredDecode, hwFile, actualProvider);
            } catch (Throwable initErr) {
                if (GboardVoiceSelectorSettings.GIGAAM_PROVIDER_XNNPACK.equals(actualProvider)) {
                    try {
                        ReikoVoiceLogger.log(appCtx, "GIGAAM", "xnnpack_fallback_cpu: " + initErr.getMessage());
                    } catch (Throwable ignored) {}
                    actualProvider = GboardVoiceSelectorSettings.GIGAAM_PROVIDER_CPU;
                    try {
                        rec = createRecognizerInstance(appCtx, dir, desiredThreads, desiredDecode, hwFile, actualProvider);
                    } catch (Throwable cpuErr) {
                        initErr = cpuErr;
                    }
                }
                if (rec == null) {
                    if (GboardVoiceSelectorSettings.DECODE_MODIFIED_BEAM.equals(desiredDecode)) {
                        fellBack = true;
                        actualMethod = GboardVoiceSelectorSettings.DECODE_GREEDY;
                        try {
                            ReikoVoiceLogger.log(appCtx, "GIGAAM", "mbs_fallback_greedy: " + initErr.getMessage());
                        } catch (Throwable ignored) {}
                        rec = createRecognizerInstance(appCtx, dir, desiredThreads, actualMethod, null, actualProvider);
                    } else {
                        throw (initErr instanceof Exception) ? (Exception) initErr : new RuntimeException(initErr);
                    }
                }
            }

            boolean actuallyUsedMbs = GboardVoiceSelectorSettings.DECODE_MODIFIED_BEAM.equals(actualMethod)
                    && hwFile != null && hwFile.exists() && hwFile.length() > 0;
            final Object oldRec = cachedRecognizer;
            cachedRecognizer = rec;
            cachedConfigKey = desiredKey;
            cachedThreads = desiredThreads;
            cachedActiveDecodeMethod = actuallyUsedMbs
                    ? GboardVoiceSelectorSettings.DECODE_MODIFIED_BEAM
                    : GboardVoiceSelectorSettings.DECODE_GREEDY;

            long loadMs = SystemClock.uptimeMillis() - t0;
            int seq = INIT_COUNT.incrementAndGet();
            try {
                ReikoVoiceLogger.logEvent(appCtx, "GIGAAM", "model_loaded",
                        new JSONObject()
                                .put("load_ms", loadMs)
                                .put("pid", Process.myPid())
                                .put("init_seq", seq)
                                .put("reason", reason)
                                .put("threads", desiredThreads)
                                .put("provider", actualProvider)
                                .put("decode_method", actualMethod)
                                .put("hotwords_active", !fellBack && hwFile != null)
                                .put("dir", dirPath));
            } catch (Throwable ignored) {}
            if (oldRec != null && oldRec != rec) {
                // 29.51: Release previous native recognizer asynchronously outside INIT_LOCK to prevent AB-BA lock inversion
                Thread rel = new Thread(() -> {
                    DECODE_LOCK.lock();
                    try {
                        releaseQuietly(oldRec);
                    } finally {
                        DECODE_LOCK.unlock();
                    }
                }, "ReikoGigaAmReleaseOld");
                rel.setDaemon(true);
                rel.start();
            }
            return rec;
        }
    }

    /**
     * Built-in device benchmark (no microphone needed): compares CPU 4 vs 6 threads on a synthetic 3s buffer
     * and saves the faster setting into GboardVoiceSelectorSettings.
     */
    public static String runCpuBenchmark(Context ctx) {
        if (ctx == null) return "Ошибка: пустой контекст";
        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        if (!isRuntimeAvailable()) return "sherpa-onnx недоступен в этой сборке";
        if (!ReikoGigaAmManager.isModelReady(appCtx)) return "Модель GigaAM-v4 не загружена";
        File dir = ReikoGigaAmManager.getModelDir(appCtx);
        float[] testSamples = new float[16000 * 3];
        for (int i = 0; i < testSamples.length; i++) {
            testSamples[i] = (float) (0.04 * Math.sin(2.0 * Math.PI * 220.0 * i / 16000.0));
        }
        long t4 = -1L;
        long t6 = -1L;
        DECODE_LOCK.lock();
        try {
            t4 = measureSingleBench(appCtx, dir, testSamples, 4);
            t6 = measureSingleBench(appCtx, dir, testSamples, 6);
        } catch (Throwable e) {
            return "Ошибка теста CPU: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            DECODE_LOCK.unlock();
        }
        int best = (t6 > 0L && (t4 <= 0L || t6 < t4)) ? 6 : 4;
        GboardVoiceSelectorSettings.setGigaAmThreads(appCtx, best);
        String report = "Тест устройства (GigaAM-v4, 3 с аудио):\n"
                + "• 4 потока CPU: " + t4 + " мс\n"
                + "• 6 потоков CPU: " + t6 + " мс\n"
                + "Выбрано и сохранено: " + best + " потоков";
        try {
            ReikoVoiceLogger.logEvent(appCtx, "BENCH", "cpu_threads",
                    new JSONObject()
                            .put("t4_ms", t4)
                            .put("t6_ms", t6)
                            .put("best_threads", best)
                            .put("pid", Process.myPid()));
        } catch (Throwable ignored) {}
        return report;
    }

    private static long measureSingleBench(Context logCtx, File dir, float[] samples, int threads) throws Exception {
        Object rec = createRecognizerInstance(logCtx, dir, threads, GboardVoiceSelectorSettings.DECODE_GREEDY, null, GboardVoiceSelectorSettings.GIGAAM_PROVIDER_CPU);
        Object stream = null;
        try {
            Class<?> recCls = rec.getClass();
            stream = recCls.getMethod("createStream").invoke(rec);
            long t0 = SystemClock.uptimeMillis();
            Class<?> streamCls = stream.getClass();
            streamCls.getMethod("acceptWaveform", float[].class, int.class).invoke(stream, samples, 16000);
            recCls.getMethod("decode", streamCls).invoke(rec, stream);
            return SystemClock.uptimeMillis() - t0;
        } finally {
            if (stream != null) {
                try { stream.getClass().getMethod("release").invoke(stream); } catch (Throwable ignored) {}
            }
            releaseQuietly(rec);
        }
    }

    public static String decodePartialPcm16(Context ctx, byte[] pcmBytes, int lengthBytes) {
        try {
            return decodeInternalPcm16(ctx, pcmBytes, lengthBytes, false);
        } catch (Throwable ignored) {
            return "";
        }
    }


    /**
     * 29.38: Smart silence-valley splitter for long PCM16 buffers (16 kHz mono, 32000 B/s).
     * Avoids cutting words in half at the 22s boundary by scanning a +-2.5s window in 40ms frames
     * for the lowest-RMS quiet valley.
     */
    public static int findQuietSplitOffset(byte[] pcm, int startOffset, int targetMaxBytes) {
        if (pcm == null) return 0;
        int remaining = pcm.length - startOffset;
        if (remaining <= targetMaxBytes) {
            return pcm.length;
        }
        int frameBytes = 1280; // 40 ms @ 16 kHz PCM16 mono
        int minOffset = Math.max(startOffset + 32000 * 12, startOffset + targetMaxBytes - 32000 * 2 - 16000); // target - 2.5s
        int maxOffset = Math.min(pcm.length - frameBytes, startOffset + targetMaxBytes + 16000); // target + 0.5s
        if (minOffset >= maxOffset) {
            int fallback = Math.min(pcm.length, startOffset + targetMaxBytes);
            return fallback & ~1;
        }
        int bestPos = (startOffset + targetMaxBytes) & ~1;
        double bestRms = Double.MAX_VALUE;
        for (int pos = (minOffset & ~1); pos <= maxOffset; pos += frameBytes) {
            int end = Math.min(pcm.length, pos + frameBytes);
            long sumSq = 0L;
            int cnt = 0;
            for (int i = pos; i + 1 < end; i += 2) {
                short s = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
                sumSq += (long) s * (long) s;
                cnt++;
            }
            if (cnt > 0) {
                double rms = Math.sqrt((double) sumSq / cnt);
                if (rms < bestRms) {
                    bestRms = rms;
                    bestPos = (pos + (end - pos) / 2) & ~1;
                }
            }
        }
        return Math.max(startOffset + 3200, Math.min(pcm.length, bestPos));
    }

    public static String decodePcm16(Context ctx, byte[] pcmBytes, int lengthBytes) throws Exception {
        return decodeInternalPcm16(ctx, pcmBytes, lengthBytes, true);
    }

    public static String decodeFloat16k(Context ctx, float[] samples, boolean isFinal) throws Exception {
        if (samples == null || samples.length < 1600) {
            return "";
        }
        return decodeSamplesInternal(ctx, samples, isFinal, true);
    }

    private static String decodeInternalPcm16(Context ctx, byte[] pcmBytes, int lengthBytes, boolean isFinal) throws Exception {
        if (pcmBytes == null || lengthBytes < 3200) {
            return "";
        }
        int numSamples = lengthBytes / 2;
        float[] samples = new float[numSamples];
        for (int i = 0; i < numSamples; i++) {
            short s = (short) ((pcmBytes[i * 2] & 0xff) | (pcmBytes[i * 2 + 1] << 8));
            samples[i] = s / 32768.0f;
        }
        return decodeSamplesInternal(ctx, samples, isFinal, false);
    }

    private static String decodeSamplesInternal(Context ctx, float[] samples, boolean isFinal, boolean fromSileroVad) throws Exception {
        if (samples == null) return "";
        samples = ReikoNeuralDenoiser.denoiseFloatSegmentIfEnabled(ctx, samples);
        int numSamples = samples.length;
        if (numSamples < 1600) return "";
        long durMs = (numSamples * 1000L) / 16000L;

        long sumSq = 0L;
        int peakAbs = 0;
        int silentSamples = 0;
        for (int i = 0; i < numSamples; i++) {
            int s = Math.round(samples[i] * 32768.0f);
            int a = Math.abs(s);
            if (a > peakAbs) peakAbs = a;
            if (a < 220) silentSamples++;
            sumSq += (long) s * (long) s;
        }
        int rmsAvg = (int) Math.round(Math.sqrt(sumSq / (double) Math.max(1, numSamples)));
        double silentRatio = silentSamples / (double) Math.max(1, numSamples);
        boolean strictGate = GboardVoiceSelectorSettings.isVadNsEnabled(ctx);

        // When Silero VAD already segmented speech, keep only a gentle floor so real quiet speech isn't dropped
        boolean dropMicro = (durMs < 400L && rmsAvg < (strictGate ? 100 : 70) && peakAbs < 420);
        boolean dropSilence = (rmsAvg < (strictGate ? 52 : 36) && peakAbs < (strictGate ? 220 : 160));
        boolean dropMostlySilent = (!fromSileroVad && silentRatio > 0.98 && rmsAvg < (strictGate ? 110 : 75));
        if (isFinal && (dropMicro || dropSilence || dropMostlySilent)) {
            try {
                ReikoVoiceLogger.logEvent(ctx, "GIGAAM", "VAD_DROP",
                        new JSONObject()
                                .put("dur_ms", durMs)
                                .put("rms_avg", rmsAvg)
                                .put("peak_abs", peakAbs)
                                .put("silent_ratio", Math.round(silentRatio * 1000.0) / 1000.0)
                                .put("silero", fromSileroVad)
                                .put("strict", strictGate));
            } catch (Throwable ignored) {}
            return "";
        }

        long tPrep0 = SystemClock.uptimeMillis();
        Object preRec = getOrInitRecognizer(ctx);
        long tLockWait0 = SystemClock.uptimeMillis();
        long prepMs = tLockWait0 - tPrep0;
        if (!isFinal) {
            // 29.2: Partials must NEVER block or queue behind final chunks
            if (!DECODE_LOCK.tryLock()) {
                return "";
            }
        } else {
            DECODE_LOCK.lock();
        }
        try {
            long lockWaitMs = SystemClock.uptimeMillis() - tLockWait0;
            // 29.22: Re-initialize safely if GIGAAM_IDLE_UNLOAD released cachedRecognizer before DECODE_LOCK was acquired
            Object rec = cachedRecognizer;
            if (rec == null) {
                rec = getOrInitRecognizer(ctx);
            }
            Class<?> recCls = rec.getClass();
            int snapThreads = cachedThreads;
            String snapMethod = cachedActiveDecodeMethod;
            long t0 = SystemClock.uptimeMillis();
            Object stream = recCls.getMethod("createStream").invoke(rec);
            try {
                Class<?> streamCls = stream.getClass();
                Method accept = streamCls.getMethod("acceptWaveform", float[].class, int.class);
                // 29.3: 200 ms tail silence padding in ONE single array (prevents clipped final syllables & sherpa v2.0.2 SIGABRT)
                float[] padded = new float[samples.length + 3200];
                System.arraycopy(samples, 0, padded, 0, samples.length);
                accept.invoke(stream, padded, 16000);

                recCls.getMethod("decode", streamCls).invoke(rec, stream);
                Object result = recCls.getMethod("getResult", streamCls).invoke(rec, stream);
                String text = "";
                if (result != null) {
                    Object rawText = result.getClass().getMethod("getText").invoke(result);
                    if (rawText instanceof String) {
                        text = ((String) rawText).trim();
                    }
                }
                double audioSec = numSamples / 16000.0;
                // 29.6: Rescue empty modified_beam_search result on >= 1.2s final chunks via greedy_search
                if (isFinal && text.isEmpty() && audioSec >= 1.2 && !"greedy_search".equals(snapMethod)) {
                    try {
                        File fbDir = ReikoGigaAmManager.getModelDir(ctx);
                        if (fbDir != null && fbDir.exists()) {
                            Object fbRec = createRecognizerInstance(ctx, fbDir, snapThreads, GboardVoiceSelectorSettings.DECODE_GREEDY, null, GboardVoiceSelectorSettings.GIGAAM_PROVIDER_CPU);
                            if (fbRec != null) {
                                try {
                                    Class<?> fbCls = fbRec.getClass();
                                    Object fbStream = fbCls.getMethod("createStream").invoke(fbRec);
                                    try {
                                        Class<?> fbStreamCls = fbStream.getClass();
                                        fbStreamCls.getMethod("acceptWaveform", float[].class, int.class).invoke(fbStream, padded, 16000);
                                        fbCls.getMethod("decode", fbStreamCls).invoke(fbRec, fbStream);
                                        Object fbRes = fbCls.getMethod("getResult", fbStreamCls).invoke(fbRec, fbStream);
                                        if (fbRes != null) {
                                            Object fbRaw = fbRes.getClass().getMethod("getText").invoke(fbRes);
                                            if (fbRaw instanceof String) {
                                                String fbText = ((String) fbRaw).trim();
                                                if (!fbText.isEmpty()) {
                                                    text = fbText;
                                                    snapMethod = "greedy_empty_rescue";
                                                }
                                            }
                                        }
                                    } finally {
                                        try { fbStream.getClass().getMethod("release").invoke(fbStream); } catch (Throwable ignored) {}
                                    }
                                } finally {
                                    try { fbRec.getClass().getMethod("release").invoke(fbRec); } catch (Throwable ignored) {}
                                }
                            }
                        }
                    } catch (Throwable fbErr) {
                        try { ReikoVoiceLogger.log(ctx, "GIGAAM", "empty_rescue_err: " + fbErr.getMessage()); } catch (Throwable ignored) {}
                    }
                }
                long decMs = SystemClock.uptimeMillis() - t0;
                try {
                    ReikoVoiceLogger.logEvent(ctx, "GIGAAM", isFinal ? "decoded" : "PARTIAL_DEC",
                            new JSONObject()
                                    .put("cpu_decode_ms", decMs)
                                    .put("lock_wait_ms", lockWaitMs)
                                    .put("prep_ms", prepMs)
                                    .put("audio_s", Math.round(audioSec * 100.0) / 100.0)
                                    .put("threads", snapThreads)
                                    .put("decode_method", snapMethod)
                                    .put("silero", fromSileroVad)
                                    .put("len", text.length()));
                } catch (Throwable ignored) {}
                return text;
            } finally {
                try { stream.getClass().getMethod("release").invoke(stream); } catch (Throwable ignored) {}
            }
        } finally {
            DECODE_LOCK.unlock();
            scheduleIdleUnload(ctx);
        }
    }

    private static void invokeSetter(Context logCtx, Class<?> cls, Object target, String method, Class<?> argType, Object value) {
        try {
            cls.getMethod(method, argType).invoke(target, value);
        } catch (Throwable t) {
            try {
                if (logCtx != null) {
                    ReikoVoiceLogger.log(logCtx, "GIGAAM", "setter_miss: " + cls.getSimpleName() + "." + method + ": " + t.getClass().getSimpleName());
                }
            } catch (Throwable ignored) {}
        }
    }
}
