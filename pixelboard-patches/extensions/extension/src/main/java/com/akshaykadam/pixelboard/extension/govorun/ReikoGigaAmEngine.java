package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.SystemClock;

import org.json.JSONObject;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * In-app offline GigaAM-v4 RNN-T INT8 inference engine backed by sherpa-onnx (v2.0.4+).
 * Uses reflection so the extension compiles cleanly even without the AAR on compile classpath;
 * when CI bundles sherpa-onnx classes + arm64-v8a .so libs, runs fully offline on CPU.
 */
public final class ReikoGigaAmEngine {
    private static final Object INIT_LOCK = new Object();
    private static final Object DECODE_LOCK = new Object();
    private static volatile Object cachedRecognizer;
    private static volatile String cachedModelDirPath;

    private ReikoGigaAmEngine() {}

    public static boolean isRuntimeAvailable() {
        try {
            Class.forName("com.k2fsa.sherpa.onnx.OfflineRecognizer");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Object getOrInitRecognizer(Context ctx) throws Exception {
        File dir = ReikoGigaAmManager.getModelDir(ctx);
        String dirPath = dir.getAbsolutePath();
        Object cur = cachedRecognizer;
        if (cur != null && dirPath.equals(cachedModelDirPath)) {
            return cur;
        }
        synchronized (INIT_LOCK) {
            if (cachedRecognizer != null && dirPath.equals(cachedModelDirPath)) {
                return cachedRecognizer;
            }
            if (!ReikoGigaAmManager.isModelReady(ctx)) {
                throw new IllegalStateException("Модель GigaAM-v4 не загружена");
            }
            long t0 = SystemClock.uptimeMillis();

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
            invokeSetter(modelCls, model, "setNumThreads", int.class, 4);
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
            Object rec = ctor.newInstance(null, cfg);

            cachedRecognizer = rec;
            cachedModelDirPath = dirPath;
            long loadMs = SystemClock.uptimeMillis() - t0;
            try {
                ReikoVoiceLogger.logEvent(ctx, "GIGAAM", "model_loaded",
                        new JSONObject().put("load_ms", loadMs).put("dir", dirPath));
            } catch (Throwable ignored) {}
            return rec;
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
            if (a < 250) silentSamples++;
            sumSq += (long) s * (long) s;
            samples[i] = s / 32768.0f;
        }
        int rmsAvg = (int) Math.round(Math.sqrt(sumSq / (double) Math.max(1, numSamples)));
        double silentRatio = silentSamples / (double) Math.max(1, numSamples);
        boolean dropMicro = (durMs < 500L && rmsAvg < 120 && peakAbs < 500);
        boolean dropSilence = (rmsAvg < 60 && peakAbs < 350);
        boolean dropMostlySilent = (silentRatio > 0.97 && rmsAvg < 110);
        if (isFinal && (dropMicro || dropSilence || dropMostlySilent)) {
            try {
                ReikoVoiceLogger.logEvent(ctx, "GIGAAM", "noise_gate_drop",
                        new JSONObject()
                                .put("dur_ms", durMs)
                                .put("rms_avg", rmsAvg)
                                .put("peak_abs", peakAbs)
                                .put("silent_ratio", Math.round(silentRatio * 1000.0) / 1000.0));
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
                                    .put("dec_ms", decMs)
                                    .put("audio_s", Math.round(audioSec * 100.0) / 100.0)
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
        } catch (Throwable ignored) {
            // Optional setter may differ across sherpa-onnx versions
        }
    }
}
