package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.SystemClock;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * 29.51: Reflection-safe wrapper over sherpa-onnx Speech Denoiser (GTCRN 0.5 MB / DPDFNet 8.8 MB).
 * - Prefers stateful OnlineSpeechDenoiser for real-time 20-32 ms streaming chunks (zero boundary artifacts).
 * - Falls back to OfflineSpeechDenoiser strictly on full audio segments (never statelessly on 20 ms frames).
 * - Guarantees 100% pass-through fallback on any missing class, unsupported model config, or runtime error.
 */
public final class ReikoNeuralDenoiser {
    private static final Object LOCK = new Object();

    private static volatile Object cachedOnlineDenoiser = null;
    private static volatile String cachedOnlineKey = null;
    private static volatile Method cachedOnlineRunMethod = null;

    private static volatile Object cachedOfflineDenoiser = null;
    private static volatile String cachedOfflineKey = null;
    private static volatile Method cachedOfflineRunMethod = null;

    private static volatile Method cachedGetSamplesMethod = null;
    private static volatile boolean onlineSessionFailed = false;
    private static volatile boolean offlineSessionFailed = false;

    private static volatile boolean runtimeChecked = false;
    private static volatile boolean onlineRuntimeAvailable = false;
    private static volatile boolean offlineRuntimeAvailable = false;

    private ReikoNeuralDenoiser() {}

    private static void ensureRuntimeChecked() {
        if (runtimeChecked) return;
        try {
            Class.forName("com.k2fsa.sherpa.onnx.OnlineSpeechDenoiser");
            onlineRuntimeAvailable = true;
        } catch (Throwable ignored) {
            onlineRuntimeAvailable = false;
        }
        try {
            Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiser");
            offlineRuntimeAvailable = true;
        } catch (Throwable ignored) {
            offlineRuntimeAvailable = false;
        }
        runtimeChecked = true;
    }

    public static boolean isRuntimeAvailable() {
        ensureRuntimeChecked();
        return onlineRuntimeAvailable || offlineRuntimeAvailable;
    }

    public static boolean isOnlineStreamingAvailable() {
        ensureRuntimeChecked();
        return onlineRuntimeAvailable && !onlineSessionFailed;
    }

    public static boolean isActiveAndReady(Context ctx) {
        if (ctx == null) return false;
        if (!GboardVoiceSelectorSettings.isNeuralDenoiserEnabled(ctx)) return false;
        if (!ReikoDenoiserManager.isActiveModelReady(ctx)) return false;
        ensureRuntimeChecked();
        boolean canOnline = onlineRuntimeAvailable && !onlineSessionFailed;
        boolean canOffline = offlineRuntimeAvailable && !offlineSessionFailed;
        return canOnline || canOffline;
    }

    public static void resetSessionFailure() {
        onlineSessionFailed = false;
        offlineSessionFailed = false;
    }

    public static void release() {
        synchronized (LOCK) {
            Object oldOn = cachedOnlineDenoiser;
            Object oldOff = cachedOfflineDenoiser;
            cachedOnlineDenoiser = null;
            cachedOnlineKey = null;
            cachedOnlineRunMethod = null;
            cachedOfflineDenoiser = null;
            cachedOfflineKey = null;
            cachedOfflineRunMethod = null;
            cachedGetSamplesMethod = null;
            releaseQuietly(oldOn);
            releaseQuietly(oldOff);
        }
    }

    private static void releaseQuietly(Object obj) {
        if (obj == null) return;
        try {
            obj.getClass().getMethod("release").invoke(obj);
        } catch (Throwable ignored) {}
    }

    /**
     * Real-time in-place 16 kHz mono PCM16 denoising for streaming 20-32 ms chunks.
     * Runs ONLY when stateful OnlineSpeechDenoiser is available (avoids STFT frame-boundary zipper noise).
     * When only OfflineSpeechDenoiser is available, passes chunks through untouched and defers to segment-level denoising.
     */
    public static void denoisePcm16InPlaceIfEnabled(Context ctx, byte[] pcm16, int validBytes) {
        if (ctx == null || pcm16 == null || validBytes < 2 || onlineSessionFailed) return;
        if (!GboardVoiceSelectorSettings.isNeuralDenoiserEnabled(ctx)) return;
        ensureRuntimeChecked();
        if (!onlineRuntimeAvailable) return;
        final String modelId = GboardVoiceSelectorSettings.getNeuralDenoiserModel(ctx);
        if (!ReikoDenoiserManager.isModelReady(ctx, modelId)) return;

        int samplesCount = Math.min(validBytes, pcm16.length) / 2;
        if (samplesCount <= 0) return;

        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        try {
            Object denoiser = getOrInitOnlineDenoiser(appCtx, modelId);
            if (denoiser == null || cachedOnlineRunMethod == null) return;

            float[] inFloats = pcm16ToFloats(pcm16, samplesCount);
            Object denoisedAudio;
            synchronized (LOCK) {
                if (cachedOnlineDenoiser != denoiser || cachedOnlineRunMethod == null) return;
                denoisedAudio = cachedOnlineRunMethod.invoke(denoiser, inFloats, 16000);
            }
            float[] outFloats = extractSamples(denoisedAudio);
            if (outFloats == null || outFloats.length == 0) return;
            floatsToPcm16(outFloats, pcm16, samplesCount);
        } catch (Throwable err) {
            onlineSessionFailed = true;
            synchronized (LOCK) {
                Object old = cachedOnlineDenoiser;
                cachedOnlineDenoiser = null;
                cachedOnlineKey = null;
                cachedOnlineRunMethod = null;
                releaseQuietly(old);
            }
            try {
                ReikoVoiceLogger.log(appCtx, "DENOISER", "online_pass_through_fallback model=" + modelId
                        + " err=" + (err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName()));
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Full-segment 16 kHz float[] denoising via OfflineSpeechDenoiser (used before GigaAM-v4 segment decode
     * when stateful OnlineSpeechDenoiser was not already applied during capture).
     * Guarantees 100% pass-through on any error or when disabled.
     */
    public static float[] denoiseFloatSegmentIfEnabled(Context ctx, float[] samples) {
        if (ctx == null || samples == null || samples.length < 320 || offlineSessionFailed) return samples;
        if (!GboardVoiceSelectorSettings.isNeuralDenoiserEnabled(ctx)) return samples;
        // Avoid double denoising if stateful OnlineSpeechDenoiser already processed the live capture stream
        if (isOnlineStreamingAvailable()) return samples;
        ensureRuntimeChecked();
        if (!offlineRuntimeAvailable) return samples;
        final String modelId = GboardVoiceSelectorSettings.getNeuralDenoiserModel(ctx);
        if (!ReikoDenoiserManager.isModelReady(ctx, modelId)) return samples;

        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        try {
            Object denoiser = getOrInitOfflineDenoiser(appCtx, modelId);
            if (denoiser == null || cachedOfflineRunMethod == null) return samples;
            Object denoisedAudio;
            synchronized (LOCK) {
                if (cachedOfflineDenoiser != denoiser || cachedOfflineRunMethod == null) return samples;
                denoisedAudio = cachedOfflineRunMethod.invoke(denoiser, samples, 16000);
            }
            float[] outFloats = extractSamples(denoisedAudio);
            if (outFloats == null || outFloats.length == 0) return samples;
            return outFloats;
        } catch (Throwable err) {
            offlineSessionFailed = true;
            synchronized (LOCK) {
                Object old = cachedOfflineDenoiser;
                cachedOfflineDenoiser = null;
                cachedOfflineKey = null;
                cachedOfflineRunMethod = null;
                releaseQuietly(old);
            }
            try {
                ReikoVoiceLogger.log(appCtx, "DENOISER", "offline_pass_through_fallback model=" + modelId
                        + " err=" + (err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName()));
            } catch (Throwable ignored) {}
            return samples;
        }
    }

    private static float[] pcm16ToFloats(byte[] pcm16, int samplesCount) {
        float[] out = new float[samplesCount];
        for (int i = 0; i < samplesCount; i++) {
            int lo = pcm16[i * 2] & 0xFF;
            int hi = pcm16[i * 2 + 1];
            short s = (short) ((hi << 8) | lo);
            out[i] = s / 32768.0f;
        }
        return out;
    }

    private static void floatsToPcm16(float[] inFloats, byte[] pcm16, int samplesCount) {
        int copyLen = Math.min(samplesCount, inFloats.length);
        for (int i = 0; i < copyLen; i++) {
            float f = inFloats[i];
            if (Float.isNaN(f) || Float.isInfinite(f)) continue;
            int clamped = Math.max(-32768, Math.min(32767, Math.round(f * 32768.0f)));
            pcm16[i * 2] = (byte) (clamped & 0xFF);
            pcm16[i * 2 + 1] = (byte) ((clamped >> 8) & 0xFF);
        }
    }

    private static float[] extractSamples(Object denoisedAudio) throws Exception {
        if (denoisedAudio == null) return null;
        Method getSamples = cachedGetSamplesMethod;
        if (getSamples == null) {
            getSamples = denoisedAudio.getClass().getMethod("getSamples");
            cachedGetSamplesMethod = getSamples;
        }
        return (float[]) getSamples.invoke(denoisedAudio);
    }

    private static Object getOrInitOnlineDenoiser(Context appCtx, String modelId) throws Exception {
        File modelFile = ReikoDenoiserManager.getModelFile(appCtx, modelId);
        String key = "online|" + modelId + "|" + modelFile.getAbsolutePath() + "|" + modelFile.length();
        Object cur = cachedOnlineDenoiser;
        if (cur != null && key.equals(cachedOnlineKey)) {
            return cur;
        }
        synchronized (LOCK) {
            if (cachedOnlineDenoiser != null && key.equals(cachedOnlineKey)) {
                return cachedOnlineDenoiser;
            }
            if (!modelFile.exists() || modelFile.length() < ReikoDenoiserManager.getMinBytes(modelId)) {
                return null;
            }
            long t0 = SystemClock.uptimeMillis();
            Object modelCfg = createModelConfig(modelId, modelFile.getAbsolutePath());
            Class<?> cfgCls = Class.forName("com.k2fsa.sherpa.onnx.OnlineSpeechDenoiserConfig");
            Object cfg = cfgCls.getDeclaredConstructor().newInstance();
            invokeSetter(cfgCls, cfg, "setModel", modelCfg.getClass(), modelCfg);
            Class<?> denoiserCls = Class.forName("com.k2fsa.sherpa.onnx.OnlineSpeechDenoiser");
            Constructor<?> ctor = denoiserCls.getConstructor(AssetManager.class, cfgCls);
            Object created = ctor.newInstance(null, cfg);
            Method runMethod = created.getClass().getMethod("run", float[].class, int.class);
            Object old = cachedOnlineDenoiser;
            cachedOnlineDenoiser = created;
            cachedOnlineKey = key;
            cachedOnlineRunMethod = runMethod;
            cachedGetSamplesMethod = null;
            if (old != null && old != created) {
                releaseQuietly(old);
            }
            long loadMs = SystemClock.uptimeMillis() - t0;
            try {
                ReikoVoiceLogger.log(appCtx, "DENOISER", "loaded_online model=" + modelId + " load_ms=" + loadMs);
            } catch (Throwable ignored) {}
            return created;
        }
    }

    private static Object getOrInitOfflineDenoiser(Context appCtx, String modelId) throws Exception {
        File modelFile = ReikoDenoiserManager.getModelFile(appCtx, modelId);
        String key = "offline|" + modelId + "|" + modelFile.getAbsolutePath() + "|" + modelFile.length();
        Object cur = cachedOfflineDenoiser;
        if (cur != null && key.equals(cachedOfflineKey)) {
            return cur;
        }
        synchronized (LOCK) {
            if (cachedOfflineDenoiser != null && key.equals(cachedOfflineKey)) {
                return cachedOfflineDenoiser;
            }
            if (!modelFile.exists() || modelFile.length() < ReikoDenoiserManager.getMinBytes(modelId)) {
                return null;
            }
            long t0 = SystemClock.uptimeMillis();
            Object modelCfg = createModelConfig(modelId, modelFile.getAbsolutePath());
            Class<?> cfgCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserConfig");
            Object cfg = cfgCls.getDeclaredConstructor().newInstance();
            invokeSetter(cfgCls, cfg, "setModel", modelCfg.getClass(), modelCfg);
            Class<?> denoiserCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiser");
            Constructor<?> ctor = denoiserCls.getConstructor(AssetManager.class, cfgCls);
            Object created = ctor.newInstance(null, cfg);
            Method runMethod = created.getClass().getMethod("run", float[].class, int.class);
            Object old = cachedOfflineDenoiser;
            cachedOfflineDenoiser = created;
            cachedOfflineKey = key;
            cachedOfflineRunMethod = runMethod;
            cachedGetSamplesMethod = null;
            if (old != null && old != created) {
                releaseQuietly(old);
            }
            long loadMs = SystemClock.uptimeMillis() - t0;
            try {
                ReikoVoiceLogger.log(appCtx, "DENOISER", "loaded_offline model=" + modelId + " load_ms=" + loadMs);
            } catch (Throwable ignored) {}
            return created;
        }
    }

    private static Object createModelConfig(String modelId, String modelPath) throws Exception {
        Class<?> modelCfgCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig");
        Object modelCfg = modelCfgCls.getDeclaredConstructor().newInstance();

        if (ReikoDenoiserManager.MODEL_DPDFNET.equals(modelId)) {
            // 29.51: Support both upstream casings (DpdfNet vs Dpdfnet) across sherpa-onnx bindings
            Class<?> dpdfCls = loadFirstClass(
                    "com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserDpdfNetModelConfig",
                    "com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserDpdfnetModelConfig");
            Object dpdfCfg = dpdfCls.getDeclaredConstructor().newInstance();
            invokeSetter(dpdfCls, dpdfCfg, "setModel", String.class, modelPath);
            invokeFirstSetter(modelCfgCls, modelCfg, dpdfCls, dpdfCfg, "setDpdfnet", "setDpdfNet");
        } else {
            Class<?> gtcrnCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserGtcrnModelConfig");
            Object gtcrnCfg = gtcrnCls.getDeclaredConstructor().newInstance();
            invokeSetter(gtcrnCls, gtcrnCfg, "setModel", String.class, modelPath);
            invokeSetter(modelCfgCls, modelCfg, "setGtcrn", gtcrnCls, gtcrnCfg);
        }

        invokeSetterOptional(modelCfgCls, modelCfg, "setNumThreads", int.class, 2);
        invokeSetterOptional(modelCfgCls, modelCfg, "setDebug", boolean.class, false);
        invokeSetterOptional(modelCfgCls, modelCfg, "setProvider", String.class, "cpu");
        return modelCfg;
    }

    private static Class<?> loadFirstClass(String... names) throws ClassNotFoundException {
        ClassNotFoundException last = null;
        for (String name : names) {
            try {
                return Class.forName(name);
            } catch (ClassNotFoundException e) {
                last = e;
            }
        }
        throw last != null ? last : new ClassNotFoundException("No matching class found");
    }

    private static void invokeFirstSetter(
            Class<?> cls, Object target, Class<?> paramType, Object val, String... methods) throws Exception {
        Exception last = null;
        for (String mName : methods) {
            try {
                Method m = cls.getMethod(mName, paramType);
                m.invoke(target, val);
                return;
            } catch (NoSuchMethodException e) {
                last = e;
            }
        }
        throw last != null ? last : new NoSuchMethodException("No matching setter found");
    }

    private static void invokeSetter(Class<?> cls, Object target, String method, Class<?> paramType, Object val)
            throws Exception {
        Method m = cls.getMethod(method, paramType);
        m.invoke(target, val);
    }

    private static void invokeSetterOptional(Class<?> cls, Object target, String method, Class<?> paramType, Object val) {
        try {
            Method m = cls.getMethod(method, paramType);
            m.invoke(target, val);
        } catch (Throwable ignored) {}
    }
}
