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
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-app offline GigaAM-v4 RNN-T INT8 inference engine backed by sherpa-onnx (v2.0.4+).
 * 0925-15:
 * - Strict process-wide singleton guard with pid + init_seq telemetry (diagnoses IME process restarts).
 * - Configurable CPU threads (4 vs 6) + built-in mic-free benchmark.
 * - Strict Noise Gate / VAD_DROP guard against phantom "Ohh." / cough / silence hallucinations.
 * - cpu_decode_ms logging for performance tracking.
 */
public final class ReikoGigaAmEngine {
    private static final Object INIT_LOCK = new Object();
    private static final Object DECODE_LOCK = new Object();
    private static final AtomicInteger INIT_COUNT = new AtomicInteger(0);
    private static volatile Object cachedRecognizer;
    private static volatile String cachedModelDirPath;
    private static volatile int cachedThreads = 4;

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
     */
    public static void prewarmAsync(final Context ctx) {
        if (ctx == null || cachedRecognizer != null) return;
        final Context appCtx = ctx.getApplicationContext();
        if (!isRuntimeAvailable() || !ReikoGigaAmManager.isModelReady(appCtx)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    getOrInitRecognizer(appCtx);
                } catch (Throwable ignored) {}
            }
        }, "ReikoGigaAmPrewarm").start();
    }

    private static Object createRecognizerInstance(File dir, int numThreads) throws Exception {
        String enc = new File(dir, "encoder.int8.onnx").getAbsolutePath();
        String dec = new File(dir, "decoder.onnx").getAbsolutePath();
        String join = new File(dir, "joiner.onnx").getAbsolutePath();
        String tokens = new File(dir, "tokens.txt").getAbsolutePath();

        Class<?> featCls = Class.forName("com.k2fsa.sherpa.onnx.FeatureConfig");
        Object feat = featCls.getDeclaredConstructor().newInstance();
        invokeSetter(featCls, feat, "setSampleRate", int.class, 16000);
        invokeSetter(featCls, feat, "setFeatureDim", int.class, 64);

        Class<?> transCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig");
        Object trans = transCls.getDeclaredConstructor().newInstance();
        invokeSetter(transCls, trans, "setEncoder", String.class, enc);
        invokeSetter(transCls, trans, "setDecoder", String.class, dec);
        invokeSetter(transCls, trans, "setJoiner", String.class, join);

        Class<?> modelCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineModelConfig");
        Object model = modelCls.getDeclaredConstructor().newInstance();
        invokeSetter(modelCls, model, "setTransducer", transCls, trans);
        invokeSetter(modelCls, model, "setTokens", String.class, tokens);
        invokeSetter(modelCls, model, "setNumThreads", int.class, numThreads);
        invokeSetter(modelCls, model, "setDebug", boolean.class, false);
        invokeSetter(modelCls, model, "setProvider", String.class, "cpu");
        invokeSetter(modelCls, model, "setModelType", String.class, "nemo_transducer");

        Class<?> cfgCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineRecognizerConfig");
        Object cfg = cfgCls.getDeclaredConstructor().newInstance();
        invokeSetter(cfgCls, cfg, "setFeatConfig", featCls, feat);
        invokeSetter(cfgCls, cfg, "setModelConfig", modelCls, model);
        invokeSetter(cfgCls, cfg, "setDecodingMethod", String.class, "greedy_search");

        Class<?> recCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineRecognizer");
        Constructor<?> ctor = recCls.getConstructor(AssetManager.class, cfgCls);
        return ctor.newInstance(null, cfg);
    }

    private static Object getOrInitRecognizer(Context ctx) throws Exception {
        File dir = ReikoGigaAmManager.getModelDir(ctx);
        String dirPath = dir.getAbsolutePath();
        int desiredThreads = GboardVoiceSelectorSettings.getGigaAmThreads(ctx);
        Object cur = cachedRecognizer;
        if (cur != null && dirPath.equals(cachedModelDirPath) && desiredThreads == cachedThreads) {
            return cur;
        }
        synchronized (INIT_LOCK) {
            if (cachedRecognizer != null && dirPath.equals(cachedModelDirPath) && desiredThreads == cachedThreads) {
                return cachedRecognizer;
            }
            if (!ReikoGigaAmManager.isModelReady(ctx)) {
                throw new IllegalStateException("Модель GigaAM-v4 не загружена");
            }
            long t0 = SystemClock.uptimeMillis();
            Object rec = createRecognizerInstance(dir, desiredThreads);
            cachedRecognizer = rec;
            cachedModelDirPath = dirPath;
            cachedThreads = desiredThreads;
            long loadMs = SystemClock.uptimeMillis() - t0;
            int seq = INIT_COUNT.incrementAndGet();
            try {
                ReikoVoiceLogger.logEvent(ctx, "GIGAAM", "model_loaded",
                        new JSONObject()
                                .put("load_ms", loadMs)
                                .put("pid", Process.myPid())
                                .put("init_seq", seq)
                                .put("threads", desiredThreads)
                                .put("dir", dirPath));
            } catch (Throwable ignored) {}
            return rec;
        }
    }

    /**
     * Built-in device benchmark (no microphone needed): compares CPU 4 vs 6 threads on a synthetic 3s buffer
     * and saves the faster setting into GboardVoiceSelectorSettings.
     */
    public static String runCpuBenchmark(Context ctx) {
        if (ctx == null) return "Ошибка: пустой контекст";
        if (!isRuntimeAvailable()) return "sherpa-onnx недоступен в этой сборке";
        if (!ReikoGigaAmManager.isModelReady(ctx)) return "Модель GigaAM-v4 не загружена";
        File dir = ReikoGigaAmManager.getModelDir(ctx);
        float[] testSamples = new float[16000 * 3];
        for (int i = 0; i < testSamples.length; i++) {
            testSamples[i] = (float) (0.04 * Math.sin(2.0 * Math.PI * 220.0 * i / 16000.0));
        }
        long t4 = -1L;
        long t6 = -1L;
        synchronized (DECODE_LOCK) {
            try {
                t4 = measureSingleBench(dir, testSamples, 4);
                t6 = measureSingleBench(dir, testSamples, 6);
            } catch (Throwable e) {
                return "Ошибка теста CPU: " + e.getClass().getSimpleName() + ": " + e.getMessage();
            }
        }
        int best = (t6 > 0L && (t4 <= 0L || t6 < t4)) ? 6 : 4;
        GboardVoiceSelectorSettings.setGigaAmThreads(ctx, best);
        String report = "Тест устройства (GigaAM-v4, 3 с аудио):\n"
                + "• 4 потока CPU: " + t4 + " мс\n"
                + "• 6 потоков CPU: " + t6 + " мс\n"
                + "Выбрано и сохранено: " + best + " потоков";
        try {
            ReikoVoiceLogger.logEvent(ctx, "BENCH", "cpu_threads",
                    new JSONObject()
                            .put("t4_ms", t4)
                            .put("t6_ms", t6)
                            .put("best_threads", best)
                            .put("pid", Process.myPid()));
        } catch (Throwable ignored) {}
        return report;
    }

    private static long measureSingleBench(File dir, float[] samples, int threads) throws Exception {
        Object rec = createRecognizerInstance(dir, threads);
        Class<?> recCls = rec.getClass();
        Object stream = recCls.getMethod("createStream").invoke(rec);
        long t0 = SystemClock.uptimeMillis();
        try {
            Class<?> streamCls = stream.getClass();
            streamCls.getMethod("acceptWaveform", float[].class, int.class).invoke(stream, samples, 16000);
            recCls.getMethod("decode", streamCls).invoke(rec, stream);
            return SystemClock.uptimeMillis() - t0;
        } finally {
            try { stream.getClass().getMethod("release").invoke(stream); } catch (Throwable ignored) {}
            try { recCls.getMethod("release").invoke(rec); } catch (Throwable ignored) {}
        }
    }

    public static String decodePartialPcm16(Context ctx, byte[] pcmBytes, int lengthBytes) {
        try {
            return decodeInternal(ctx, pcmBytes, lengthBytes, false);
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static String decodePcm16(Context ctx, byte[] pcmBytes, int lengthBytes) throws Exception {
        return decodeInternal(ctx, pcmBytes, lengthBytes, true);
    }

    private static String decodeInternal(Context ctx, byte[] pcmBytes, int lengthBytes, boolean isFinal) throws Exception {
        if (pcmBytes == null || lengthBytes < 3200) {
            return "";
        }
        Object rec = getOrInitRecognizer(ctx);
        Class<?> recCls = rec.getClass();

        int numSamples = lengthBytes / 2;
        long durMs = (numSamples * 1000L) / 16000L;
        long sumSq = 0L;
        int peakAbs = 0;
        int silentSamples = 0;
        float[] samples = new float[numSamples];
        for (int i = 0; i < numSamples; i++) {
            short s = (short) ((pcmBytes[i * 2] & 0xff) | (pcmBytes[i * 2 + 1] << 8));
            int a = Math.abs((int) s);
            if (a > peakAbs) peakAbs = a;
            if (a < 220) silentSamples++;
            sumSq += (long) s * (long) s;
            samples[i] = s / 32768.0f;
        }
        int rmsAvg = (int) Math.round(Math.sqrt(sumSq / (double) Math.max(1, numSamples)));
        double silentRatio = silentSamples / (double) Math.max(1, numSamples);
        boolean strictGate = GboardVoiceSelectorSettings.isVadNsEnabled(ctx);
        boolean dropMicro = (durMs < 500L && rmsAvg < (strictGate ? 120 : 80) && peakAbs < 500);
        boolean dropSilence = (rmsAvg < (strictGate ? 58 : 40) && peakAbs < (strictGate ? 240 : 180));
        boolean dropMostlySilent = (silentRatio > 0.98 && rmsAvg < (strictGate ? 110 : 75));
        if (isFinal && (dropMicro || dropSilence || dropMostlySilent)) {
            try {
                ReikoVoiceLogger.logEvent(ctx, "GIGAAM", "VAD_DROP",
                        new JSONObject()
                                .put("dur_ms", durMs)
                                .put("rms_avg", rmsAvg)
                                .put("peak_abs", peakAbs)
                                .put("silent_ratio", Math.round(silentRatio * 1000.0) / 1000.0)
                                .put("strict", strictGate));
            } catch (Throwable ignored) {}
            return "";
        }

        synchronized (DECODE_LOCK) {
            long t0 = SystemClock.uptimeMillis();
            Object stream = recCls.getMethod("createStream").invoke(rec);
            try {
                Class<?> streamCls = stream.getClass();
                Method accept = streamCls.getMethod("acceptWaveform", float[].class, int.class);
                accept.invoke(stream, samples, 16000);

                recCls.getMethod("decode", streamCls).invoke(rec, stream);
                Object result = recCls.getMethod("getResult", streamCls).invoke(rec, stream);
                String text = "";
                if (result != null) {
                    Object rawText = result.getClass().getMethod("getText").invoke(result);
                    if (rawText instanceof String) {
                        text = ((String) rawText).trim();
                    }
                }
                long decMs = SystemClock.uptimeMillis() - t0;
                double audioSec = numSamples / 16000.0;
                if (isFinal) {
                    try {
                        ReikoVoiceLogger.logEvent(ctx, "GIGAAM", "decoded",
                                new JSONObject()
                                        .put("cpu_decode_ms", decMs)
                                        .put("audio_s", Math.round(audioSec * 100.0) / 100.0)
                                        .put("threads", cachedThreads)
                                        .put("len", text.length()));
                    } catch (Throwable ignored) {}
                }
                return text;
            } finally {
                try { stream.getClass().getMethod("release").invoke(stream); } catch (Throwable ignored) {}
            }
        }
    }

    private static void invokeSetter(Class<?> cls, Object target, String method, Class<?> argType, Object value) {
        try {
            cls.getMethod(method, argType).invoke(target, value);
        } catch (Throwable ignored) {}
    }
}
