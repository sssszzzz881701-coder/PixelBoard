package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.res.AssetManager;

import org.json.JSONObject;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Reflection wrapper around sherpa-onnx Silero VAD (com.k2fsa.sherpa.onnx.Vad).
 * Feeds audio strictly in 512-sample (32 ms at 16 kHz) windows as required by Silero VAD,
 * splits speech on natural silences >= 400 ms, and caps continuous speech at 20 s
 * (leaving 5-10 s headroom below GigaAM-v4's ~25-30 s offline limit).
 */
public final class ReikoSileroVad {
    public static final int SAMPLE_RATE = 16000;
    public static final int WINDOW_SIZE = 512; // 32 ms at 16 kHz

    private final Object vadObj;
    private final Method mAcceptWaveform;
    private final Method mEmpty;
    private final Method mFront;
    private final Method mPop;
    private final Method mFlush;
    private final Method mIsSpeechDetected;
    private final Method mRelease;

    private final float[] frameBuf = new float[WINDOW_SIZE];
    private int framePos = 0;
    // 29.3: 300 ms (4800 samples at 16 kHz) pre-roll ring buffer so initial consonants are never clipped
    private static final int PRE_ROLL_SAMPLES = 4800;
    private final float[] preRollRing = new float[PRE_ROLL_SAMPLES];
    private int preRollPos = 0;
    private int preRollFilled = 0;
    private boolean prevSpeechState = false;
    private float[] pendingPreRoll = null;
    private boolean released = false;

    private ReikoSileroVad(Object vadObj) throws Exception {
        this.vadObj = vadObj;
        Class<?> cls = vadObj.getClass();
        this.mAcceptWaveform = cls.getMethod("acceptWaveform", float[].class);
        this.mEmpty = cls.getMethod("empty");
        this.mFront = cls.getMethod("front");
        this.mPop = cls.getMethod("pop");
        this.mFlush = cls.getMethod("flush");
        this.mIsSpeechDetected = cls.getMethod("isSpeechDetected");
        this.mRelease = cls.getMethod("release");
    }

    /**
     * Attempts to instantiate Silero VAD from the downloaded silero_vad.onnx file.
     * Returns null cleanly if the model is not downloaded or reflection fails (caller falls back to RMS).
     */
    public static ReikoSileroVad create(Context ctx) {
        if (ctx == null || !ReikoGigaAmManager.isVadReady(ctx)) return null;
        File vadFile = ReikoGigaAmManager.getVadFile(ctx);
        try {
            Class<?> sileroCls = Class.forName("com.k2fsa.sherpa.onnx.SileroVadModelConfig");
            Object sileroCfg = sileroCls.getDeclaredConstructor().newInstance();
            setProp(sileroCls, sileroCfg, "setModel", String.class, vadFile.getAbsolutePath());
            // 29.3: Calibrated threshold + negThreshold hysteresis + 0.65s minSilence (no 13s stalls!)
            float thresh = com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.getVadThreshold(ctx);
            float negThresh = Math.max(0.10f, thresh - 0.15f);
            float minSilence = com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.getVadMinSilenceSec(ctx);
            setProp(sileroCls, sileroCfg, "setThreshold", float.class, thresh);
            trySetProp(sileroCls, sileroCfg, "setNegThreshold", float.class, negThresh);
            setProp(sileroCls, sileroCfg, "setMinSilenceDuration", float.class, minSilence);
            setProp(sileroCls, sileroCfg, "setMinSpeechDuration", float.class, 0.22f);
            setProp(sileroCls, sileroCfg, "setWindowSize", int.class, WINDOW_SIZE);
            setProp(sileroCls, sileroCfg, "setMaxSpeechDuration", float.class, 14.0f);

            Class<?> vadCfgCls = Class.forName("com.k2fsa.sherpa.onnx.VadModelConfig");
            Object vadCfg = vadCfgCls.getDeclaredConstructor().newInstance();
            if (!trySetProp(vadCfgCls, vadCfg, "setSileroVadModelConfig", sileroCls, sileroCfg)) {
                setProp(vadCfgCls, vadCfg, "setSileroVad", sileroCls, sileroCfg);
            }
            setProp(vadCfgCls, vadCfg, "setSampleRate", int.class, SAMPLE_RATE);
            setProp(vadCfgCls, vadCfg, "setNumThreads", int.class, 1);
            setProp(vadCfgCls, vadCfg, "setProvider", String.class, "cpu");
            setProp(vadCfgCls, vadCfg, "setDebug", boolean.class, false);

            Class<?> vadCls = Class.forName("com.k2fsa.sherpa.onnx.Vad");
            Object vadInstance = instantiateVad(vadCls, vadCfgCls, vadCfg);
            if (vadInstance == null) {
                ReikoVoiceLogger.log(ctx, "VAD", "silero_init_null_ctor");
                return null;
            }
            try {
                ReikoVoiceLogger.logEvent(ctx, "VAD", "silero_ready",
                        new JSONObject()
                                .put("file_bytes", vadFile.length())
                                .put("threshold", 0.32)
                                .put("min_silence_s", 0.9)
                                .put("max_speech_s", 18.0));
            } catch (Throwable ignored) {}
            try {
                return new ReikoSileroVad(vadInstance);
            } catch (Throwable ctorErr) {
                try { vadInstance.getClass().getMethod("release").invoke(vadInstance); } catch (Throwable ignored) {}
                throw ctorErr;
            }
        } catch (Throwable t) {
            try {
                ReikoVoiceLogger.log(ctx, "VAD", "silero_init_fail: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            } catch (Throwable ignored) {}
            return null;
        }
    }

    private static Object instantiateVad(Class<?> vadCls, Class<?> vadCfgCls, Object vadCfg) throws Exception {
        // Try (AssetManager, VadModelConfig) first, or (AssetManager, VadModelConfig, float) if present
        try {
            Constructor<?> c2 = vadCls.getConstructor(AssetManager.class, vadCfgCls);
            return c2.newInstance(null, vadCfg);
        } catch (NoSuchMethodException ignored) {}
        try {
            Constructor<?> c3 = vadCls.getConstructor(AssetManager.class, vadCfgCls, float.class);
            return c3.newInstance(null, vadCfg, 60.0f);
        } catch (NoSuchMethodException ignored) {}
        // Fallback scan across public constructors
        for (Constructor<?> c : vadCls.getConstructors()) {
            Class<?>[] pt = c.getParameterTypes();
            if (pt.length == 2 && pt[0] == AssetManager.class && pt[1].isAssignableFrom(vadCfgCls)) {
                return c.newInstance(null, vadCfg);
            }
            if (pt.length == 3 && pt[0] == AssetManager.class && pt[1].isAssignableFrom(vadCfgCls) && pt[2] == float.class) {
                return c.newInstance(null, vadCfg, 60.0f);
            }
        }
        return null;
    }

    public void acceptPcm16(byte[] pcm, int lenBytes) {
        if (released || pcm == null || lenBytes < 2) return;
        int samples = lenBytes / 2;
        for (int i = 0; i < samples; i++) {
            short s = (short) ((pcm[i * 2] & 0xff) | (pcm[i * 2 + 1] << 8));
            frameBuf[framePos++] = s / 32768.0f;
            if (framePos == WINDOW_SIZE) {
                feedFrame(frameBuf);
                framePos = 0;
            }
        }
    }

    private void feedFrame(float[] frame) {
        try {
            boolean wasSpeech = prevSpeechState;
            if (!wasSpeech) {
                for (int i = 0; i < frame.length; i++) {
                    preRollRing[preRollPos] = frame[i];
                    preRollPos = (preRollPos + 1) % PRE_ROLL_SAMPLES;
                    if (preRollFilled < PRE_ROLL_SAMPLES) preRollFilled++;
                }
            }
            mAcceptWaveform.invoke(vadObj, (Object) frame);
            boolean nowSpeech = Boolean.TRUE.equals(mIsSpeechDetected.invoke(vadObj));
            if (!wasSpeech && nowSpeech && preRollFilled > 0) {
                float[] snap = new float[preRollFilled];
                int start = (preRollPos - preRollFilled + PRE_ROLL_SAMPLES) % PRE_ROLL_SAMPLES;
                int firstPart = Math.min(preRollFilled, PRE_ROLL_SAMPLES - start);
                System.arraycopy(preRollRing, start, snap, 0, firstPart);
                if (firstPart < preRollFilled) {
                    System.arraycopy(preRollRing, 0, snap, firstPart, preRollFilled - firstPart);
                }
                pendingPreRoll = snap;
                preRollFilled = 0;
                preRollPos = 0;
            }
            prevSpeechState = nowSpeech;
        } catch (Throwable ignored) {}
    }

    public boolean isSpeechDetected() {
        if (released) return false;
        try {
            Object r = mIsSpeechDetected.invoke(vadObj);
            return Boolean.TRUE.equals(r);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public List<float[]> drainSegments() {
        List<float[]> out = new ArrayList<float[]>();
        if (released) return out;
        try {
            while (!Boolean.TRUE.equals(mEmpty.invoke(vadObj))) {
                Object seg = mFront.invoke(vadObj);
                mPop.invoke(vadObj);
                if (seg != null) {
                    Object samplesObj = seg.getClass().getMethod("getSamples").invoke(seg);
                    if (samplesObj instanceof float[]) {
                        float[] arr = (float[]) samplesObj;
                        if (arr.length >= 1600) { // >= 100 ms
                            if (pendingPreRoll != null && pendingPreRoll.length > 0) {
                                float[] merged = new float[pendingPreRoll.length + arr.length];
                                System.arraycopy(pendingPreRoll, 0, merged, 0, pendingPreRoll.length);
                                System.arraycopy(arr, 0, merged, pendingPreRoll.length, arr.length);
                                pendingPreRoll = null;
                                out.add(merged);
                            } else {
                                out.add(arr);
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public List<float[]> flushAndDrain() {
        if (released) return new ArrayList<float[]>();
        if (framePos > 0) {
            for (int i = framePos; i < WINDOW_SIZE; i++) {
                frameBuf[i] = 0.0f;
            }
            feedFrame(frameBuf);
            framePos = 0;
        }
        try {
            mFlush.invoke(vadObj);
        } catch (Throwable ignored) {}
        return drainSegments();
    }

    public void release() {
        if (released) return;
        released = true;
        try {
            mRelease.invoke(vadObj);
        } catch (Throwable ignored) {}
    }

    private static boolean trySetProp(Class<?> cls, Object target, String method, Class<?> argType, Object value) {
        try {
            cls.getMethod(method, argType).invoke(target, value);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void setProp(Class<?> cls, Object target, String method, Class<?> argType, Object value) throws Exception {
        cls.getMethod(method, argType).invoke(target, value);
    }
}
