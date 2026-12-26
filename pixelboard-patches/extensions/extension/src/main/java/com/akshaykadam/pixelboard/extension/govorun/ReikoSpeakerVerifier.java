package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.res.AssetManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Offline multi-profile Speaker Verification powered by sherpa-onnx (v2.0.4+).
 * Uses reflection so it compiles cleanly even when sherpa-onnx classes are injected at CI time.
 * Stores up to MAX_PROFILES L2-normalized voice embeddings under different conditions
 * (quiet phone mic, evening whisper, headset, background TV) and checks max cosine similarity.
 */
public final class ReikoSpeakerVerifier {
    public static final String MODEL_DIR_NAME = "models/speaker-sv";
    public static final String MODEL_FILE_NAME = "3dspeaker_speech_eres2net_sv_en_voxceleb_16k.onnx";
    public static final String MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/"
                    + MODEL_FILE_NAME;
    public static final String PROFILES_FILE_NAME = "voice_profiles.json";
    public static final String VOXLOCK_SAMPLE_WAV = "voxlock_voice_sample.wav";
    public static final int MAX_PROFILES = 8;
    private static final int SAMPLE_RATE = 16000;
    private static final int ENROLL_SECONDS = 4;

    private static final Object LOCK = new Object();
    private static volatile Object cachedExtractor;
    private static volatile String cachedModelPath;
    private static volatile List<ProfileEntry> cachedProfiles;

    public static final class ProfileEntry {
        public final String label;
        public final long ts;
        public final float[] vec;

        ProfileEntry(String label, long ts, float[] vec) {
            this.label = label;
            this.ts = ts;
            this.vec = vec;
        }
    }

    public static final class VerifyResult {
        public final boolean passed;
        public final boolean skipped;
        public final float score;
        public final float threshold;
        public final String matchedLabel;
        public final long computeMs;

        VerifyResult(boolean passed, boolean skipped, float score, float threshold, String matchedLabel, long computeMs) {
            this.passed = passed;
            this.skipped = skipped;
            this.score = score;
            this.threshold = threshold;
            this.matchedLabel = matchedLabel;
            this.computeMs = computeMs;
        }
    }

    public interface ModelListener {
        void onProgress(int percent, long done, long total);
        void onComplete(File modelFile);
        void onError(String message);
    }

    public interface EnrollListener {
        void onSuccess(int totalProfiles, String label, int rmsAvg);
        void onError(String message);
    }

    private ReikoSpeakerVerifier() {}

    public static File getModelDir(Context ctx) {
        return new File(ctx.getFilesDir(), MODEL_DIR_NAME);
    }

    public static File getModelFile(Context ctx) {
        return new File(getModelDir(ctx), MODEL_FILE_NAME);
    }

    private static File getProfilesFile(Context ctx) {
        return new File(getModelDir(ctx), PROFILES_FILE_NAME);
    }

    public static File getVoxLockVoiceSampleFile(Context ctx) {
        if (ctx == null) return null;
        return new File(getModelDir(ctx), VOXLOCK_SAMPLE_WAV);
    }

    public static boolean hasVoxLockVoiceSample(Context ctx) {
        File f = getVoxLockVoiceSampleFile(ctx);
        return f != null && f.exists() && f.length() > 16000L;
    }

    private static void saveVoxLockWavSample(Context ctx, byte[] pcm16) {
        if (ctx == null || pcm16 == null || pcm16.length < SAMPLE_RATE * 2) return;
        File dir = getModelDir(ctx);
        if (!dir.exists()) dir.mkdirs();
        File outFile = new File(dir, VOXLOCK_SAMPLE_WAV);
        File tmp = new File(dir, VOXLOCK_SAMPLE_WAV + ".tmp");
        FileOutputStream fos = null;
        try {
            int dataLen = pcm16.length;
            int totalDataLen = dataLen + 36;
            int byteRate = SAMPLE_RATE * 2;
            byte[] hdr = new byte[44];
            hdr[0] = 'R'; hdr[1] = 'I'; hdr[2] = 'F'; hdr[3] = 'F';
            hdr[4] = (byte) (totalDataLen & 0xff);
            hdr[5] = (byte) ((totalDataLen >> 8) & 0xff);
            hdr[6] = (byte) ((totalDataLen >> 16) & 0xff);
            hdr[7] = (byte) ((totalDataLen >> 24) & 0xff);
            hdr[8] = 'W'; hdr[9] = 'A'; hdr[10] = 'V'; hdr[11] = 'E';
            hdr[12] = 'f'; hdr[13] = 'm'; hdr[14] = 't'; hdr[15] = ' ';
            hdr[16] = 16; hdr[17] = 0; hdr[18] = 0; hdr[19] = 0;
            hdr[20] = 1; hdr[21] = 0; // PCM
            hdr[22] = 1; hdr[23] = 0; // mono
            hdr[24] = (byte) (SAMPLE_RATE & 0xff);
            hdr[25] = (byte) ((SAMPLE_RATE >> 8) & 0xff);
            hdr[26] = (byte) ((SAMPLE_RATE >> 16) & 0xff);
            hdr[27] = (byte) ((SAMPLE_RATE >> 24) & 0xff);
            hdr[28] = (byte) (byteRate & 0xff);
            hdr[29] = (byte) ((byteRate >> 8) & 0xff);
            hdr[30] = (byte) ((byteRate >> 16) & 0xff);
            hdr[31] = (byte) ((byteRate >> 24) & 0xff);
            hdr[32] = 2; hdr[33] = 0; // block align
            hdr[34] = 16; hdr[35] = 0; // bits per sample
            hdr[36] = 'd'; hdr[37] = 'a'; hdr[38] = 't'; hdr[39] = 'a';
            hdr[40] = (byte) (dataLen & 0xff);
            hdr[41] = (byte) ((dataLen >> 8) & 0xff);
            hdr[42] = (byte) ((dataLen >> 16) & 0xff);
            hdr[43] = (byte) ((dataLen >> 24) & 0xff);
            fos = new FileOutputStream(tmp);
            fos.write(hdr);
            fos.write(pcm16);
            fos.flush();
            fos.close();
            fos = null;
            if (outFile.exists()) outFile.delete();
            tmp.renameTo(outFile);
        } catch (Throwable ignored) {
            if (tmp.exists()) tmp.delete();
        } finally {
            try { if (fos != null) fos.close(); } catch (Throwable ignored) {}
        }
    }

    public static boolean isRuntimeAvailable() {
        try {
            Class.forName("com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isModelReady(Context ctx) {
        if (ctx == null) return false;
        File f = getModelFile(ctx);
        return f.exists() && f.length() > 1024L * 1024L;
    }

    public static int getProfileCount(Context ctx) {
        if (ctx == null) return 0;
        return loadProfiles(ctx).size();
    }

    public static boolean isReadyForVerify(Context ctx) {
        return ctx != null
                && GboardVoiceSelectorSettings.isSpeakerVerifyEnabled(ctx)
                && isRuntimeAvailable()
                && isModelReady(ctx)
                && getProfileCount(ctx) > 0;
    }

    public static String getStatusSummary(Context ctx) {
        if (ctx == null) return "нет контекста";
        if (!isRuntimeAvailable()) return "sherpa-onnx недоступен";
        if (!isModelReady(ctx)) return "модель не загружена";
        int cnt = getProfileCount(ctx);
        if (cnt == 0) return "модель готова, образцов: 0";
        return "образцов: " + cnt + " / " + MAX_PROFILES;
    }

    public static void downloadModelAsync(final Context ctx, final ModelListener listener) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                File dir = getModelDir(ctx);
                if (!dir.exists() && !dir.mkdirs()) {
                    postModelError(main, listener, "Не удалось создать папку для модели отпечатка голоса");
                    return;
                }
                File target = getModelFile(ctx);
                if (target.exists() && target.length() > 1024L * 1024L) {
                    final File f = target;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (listener != null) listener.onComplete(f);
                        }
                    });
                    return;
                }
                File part = new File(dir, MODEL_FILE_NAME + ".part");
                HttpURLConnection conn = null;
                InputStream in = null;
                FileOutputStream out = null;
                try {
                    URL url = new URL(MODEL_URL);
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
                        if (pct != lastPct && (pct % 10 == 0 || pct == 100)) {
                            lastPct = pct;
                            final int fPct = pct;
                            final long fDone = done;
                            main.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (listener != null) listener.onProgress(fPct, fDone, total);
                                }
                            });
                        }
                    }
                    out.flush();
                    out.close();
                    out = null;
                    if (!part.renameTo(target)) {
                        throw new IllegalStateException("Не удалось сохранить модель");
                    }
                    final File f = target;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (listener != null) listener.onComplete(f);
                        }
                    });
                } catch (Throwable t) {
                    if (part.exists()) part.delete();
                    postModelError(main, listener, "Ошибка загрузки модели SV: " + t.getMessage());
                } finally {
                    try { if (in != null) in.close(); } catch (Throwable ignored) {}
                    try { if (out != null) out.close(); } catch (Throwable ignored) {}
                    if (conn != null) conn.disconnect();
                }
            }
        }, "ReikoSvDl").start();
    }

    private static void postModelError(Handler h, final ModelListener l, final String msg) {
        h.post(new Runnable() {
            @Override
            public void run() {
                if (l != null) l.onError(msg);
            }
        });
    }

    public static void clearProfiles(Context ctx) {
        synchronized (LOCK) {
            cachedProfiles = new ArrayList<ProfileEntry>();
            try {
                File f = getProfilesFile(ctx);
                if (f.exists()) f.delete();
                File wav = getVoxLockVoiceSampleFile(ctx);
                if (wav != null && wav.exists()) wav.delete();
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Records ENROLL_SECONDS from the microphone and appends an L2-normalized embedding profile.
     */
    public static void enrollFromMicAsync(final Context ctx, final String label, final EnrollListener listener) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (!isRuntimeAvailable()) {
                    postEnrollError(main, listener, "sherpa-onnx недоступен в этой сборке");
                    return;
                }
                if (!isModelReady(ctx)) {
                    postEnrollError(main, listener, "Сначала скачайте модель отпечатка голоса");
                    return;
                }
                AudioRecord rec = null;
                ByteArrayOutputStream pcm = new ByteArrayOutputStream(SAMPLE_RATE * 2 * ENROLL_SECONDS);
                try {
                    int minBuf = AudioRecord.getMinBufferSize(
                            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    int bufSize = Math.max(minBuf, 4096);
                    rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                        rec.release();
                        rec = new AudioRecord(MediaRecorder.AudioSource.MIC,
                                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                    }
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                        postEnrollError(main, listener, "Не удалось открыть микрофон");
                        return;
                    }
                    byte[] chunk = new byte[1024];
                    int targetBytes = SAMPLE_RATE * 2 * ENROLL_SECONDS;
                    rec.startRecording();
                    long deadline = SystemClock.uptimeMillis() + (ENROLL_SECONDS * 1000L + 1200L);
                    while (pcm.size() < targetBytes && SystemClock.uptimeMillis() < deadline) {
                        int n = rec.read(chunk, 0, Math.min(chunk.length, targetBytes - pcm.size()));
                        if (n > 0) pcm.write(chunk, 0, n);
                        else if (n < 0) break;
                    }
                } catch (Throwable t) {
                    postEnrollError(main, listener, "Ошибка записи: " + t.getMessage());
                    return;
                } finally {
                    try { if (rec != null) { rec.stop(); rec.release(); } } catch (Throwable ignored) {}
                }

                byte[] bytes = pcm.toByteArray();
                if (bytes.length < SAMPLE_RATE * 2) {
                    postEnrollError(main, listener, "Запись слишком короткая (< 1 с)");
                    return;
                }
                int rms = computeRms(bytes, bytes.length);
                if (rms < 120) {
                    postEnrollError(main, listener, "Слишком тихо (rms=" + rms + ") — говорите ближе к микрофону");
                    return;
                }
                try {
                    float[] vec = extractEmbedding(ctx, bytes, bytes.length);
                    if (vec == null || vec.length == 0) {
                        postEnrollError(main, listener, "Не удалось извлечь голосовой отпечаток");
                        return;
                    }
                    String safeLabel = (label == null || label.trim().isEmpty()) ? "Мой голос" : label.trim();
                    int total = saveProfile(ctx, safeLabel, vec);
                    // Also export 16 kHz mono WAV sample for sherpa-onnx VoxLock voice locking
                    saveVoxLockWavSample(ctx, bytes);
                    final int fTotal = total;
                    final int fRms = rms;
                    final String fLabel = safeLabel;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (listener != null) listener.onSuccess(fTotal, fLabel, fRms);
                        }
                    });
                } catch (Throwable t) {
                    String detail = t.getClass().getSimpleName() + ": " + t.getMessage();
                    try {
                        ReikoVoiceLogger.logEvent(ctx, "SV", "ENROLL_ERR",
                                new JSONObject().put("error", detail));
                    } catch (Throwable ignored) {}
                    postEnrollError(main, listener, "Ошибка анализа голоса: " + detail);
                }
            }
        }, "ReikoSvEnroll").start();
    }

    private static void postEnrollError(Handler h, final EnrollListener l, final String msg) {
        h.post(new Runnable() {
            @Override
            public void run() {
                if (l != null) l.onError(msg);
            }
        });
    }

    /**
     * Checks PCM16 mono 16kHz audio against saved user voice profiles using max cosine similarity.
     * Fails open (passed=true, skipped=true) if disabled, unready, or audio < ~0.7 s.
     */
    public static VerifyResult verifyPcm16WithThreshold(Context ctx, byte[] pcmBytes, int lengthBytes, float thresholdOverride) {
        if (!isReadyForVerify(ctx) || pcmBytes == null || lengthBytes < SAMPLE_RATE * 2 * 7 / 10) {
            return new VerifyResult(true, true, 1.0f, thresholdOverride, "", 0L);
        }
        long t0 = SystemClock.uptimeMillis();
        try {
            float[] emb = extractEmbedding(ctx, pcmBytes, lengthBytes);
            if (emb == null || emb.length == 0) {
                return new VerifyResult(true, true, 1.0f, thresholdOverride, "", SystemClock.uptimeMillis() - t0);
            }
            List<ProfileEntry> profiles = loadProfiles(ctx);
            if (profiles.isEmpty()) {
                return new VerifyResult(true, true, 1.0f, thresholdOverride, "", SystemClock.uptimeMillis() - t0);
            }
            float best = -1.0f;
            String bestLabel = "";
            for (ProfileEntry p : profiles) {
                float sc = cosine(emb, p.vec);
                if (sc > best) {
                    best = sc;
                    bestLabel = p.label;
                }
            }
            long ms = SystemClock.uptimeMillis() - t0;
            boolean passed = best >= thresholdOverride;
            try {
                ReikoVoiceLogger.logEvent(ctx, "SV", passed ? "PASS_WIN" : "REJECT_WIN",
                        new JSONObject()
                                .put("score", Math.round(best * 1000f) / 1000f)
                                .put("threshold", Math.round(thresholdOverride * 1000f) / 1000f)
                                .put("label", bestLabel)
                                .put("profiles", profiles.size())
                                .put("ms", ms));
            } catch (Throwable ignored) {}
            return new VerifyResult(passed, false, best, thresholdOverride, bestLabel, ms);
        } catch (Throwable t) {
            try {
                ReikoVoiceLogger.log(ctx, "SV", "win_error: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            } catch (Throwable ignored) {}
            return new VerifyResult(true, true, 1.0f, thresholdOverride, "", SystemClock.uptimeMillis() - t0);
        }
    }

    public static VerifyResult verifyPcm16(Context ctx, byte[] pcmBytes, int lengthBytes) {
        float threshold = GboardVoiceSelectorSettings.getSpeakerVerifyThreshold(ctx);
        if (!isReadyForVerify(ctx) || pcmBytes == null || lengthBytes < SAMPLE_RATE * 2 * 7 / 10) {
            return new VerifyResult(true, true, 1.0f, threshold, "", 0L);
        }
        long t0 = SystemClock.uptimeMillis();
        try {
            float[] candidate = extractEmbedding(ctx, pcmBytes, lengthBytes);
            if (candidate == null || candidate.length == 0) {
                return new VerifyResult(true, true, 1.0f, threshold, "", SystemClock.uptimeMillis() - t0);
            }
            List<ProfileEntry> profiles = loadProfiles(ctx);
            if (profiles.isEmpty()) {
                return new VerifyResult(true, true, 1.0f, threshold, "", SystemClock.uptimeMillis() - t0);
            }
            float bestScore = -1.0f;
            String bestLabel = "";
            for (ProfileEntry pe : profiles) {
                float s = cosine(candidate, pe.vec);
                if (s > bestScore) {
                    bestScore = s;
                    bestLabel = pe.label;
                }
            }
            long ms = SystemClock.uptimeMillis() - t0;
            boolean passed = bestScore >= threshold;
            try {
                ReikoVoiceLogger.logEvent(ctx, "SV", passed ? "PASS" : "REJECT",
                        new JSONObject()
                                .put("score", Math.round(bestScore * 1000f) / 1000f)
                                .put("threshold", Math.round(threshold * 1000f) / 1000f)
                                .put("label", bestLabel)
                                .put("profiles", profiles.size())
                                .put("ms", ms));
            } catch (Throwable ignored) {}
            return new VerifyResult(passed, false, bestScore, threshold, bestLabel, ms);
        } catch (Throwable t) {
            try {
                ReikoVoiceLogger.log(ctx, "SV", "error: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            } catch (Throwable ignored) {}
            return new VerifyResult(true, true, 1.0f, threshold, "", SystemClock.uptimeMillis() - t0);
        }
    }

    private static float[] extractEmbedding(Context ctx, byte[] pcmBytes, int lengthBytes) throws Exception {
        Object extractor = getOrInitExtractor(ctx);
        Class<?> extCls = extractor.getClass();
        int n = lengthBytes / 2;
        float[] samples = new float[n];
        for (int i = 0; i < n; i++) {
            short s = (short) ((pcmBytes[i * 2] & 0xff) | (pcmBytes[i * 2 + 1] << 8));
            samples[i] = s / 32768.0f;
        }
        synchronized (LOCK) {
            Object stream = findAndInvokeNoArg(extCls, extractor, "createStream");
            try {
                Class<?> streamCls = stream.getClass();
                invokeAcceptWaveform(streamCls, stream, samples, SAMPLE_RATE);
                try {
                    findAndInvokeNoArg(streamCls, stream, "inputFinished");
                } catch (Throwable ignored) {}
                boolean ready = true;
                try {
                    Object r = invokeOneStreamArg(extCls, extractor, "isReady", stream);
                    if (r instanceof Boolean) ready = (Boolean) r;
                } catch (Throwable ignored) {}
                if (!ready) return null;
                Object embObj = invokeOneStreamArg(extCls, extractor, "compute", stream);
                if (!(embObj instanceof float[])) {
                    throw new IllegalStateException("compute() returned " + (embObj == null ? "null" : embObj.getClass().getName()));
                }
                return l2Normalize((float[]) embObj);
            } finally {
                try { findAndInvokeNoArg(stream.getClass(), stream, "release"); } catch (Throwable ignored) {}
            }
        }
    }

    private static Object getOrInitExtractor(Context ctx) throws Exception {
        File model = getModelFile(ctx);
        String path = model.getAbsolutePath();
        Object cur = cachedExtractor;
        if (cur != null && path.equals(cachedModelPath)) {
            return cur;
        }
        synchronized (LOCK) {
            if (cachedExtractor != null && path.equals(cachedModelPath)) {
                return cachedExtractor;
            }
            if (!model.exists()) {
                throw new IllegalStateException("Модель SV не найдена");
            }
            Class<?> cfgCls = Class.forName("com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig");
            Object cfg = buildConfig(ctx, cfgCls, path);
            Class<?> extCls = Class.forName("com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor");
            Object ext = null;
            Throwable lastErr = null;
            for (Constructor<?> ctor : extCls.getConstructors()) {
                Class<?>[] pt = ctor.getParameterTypes();
                try {
                    if (pt.length == 2 && pt[0] == AssetManager.class && pt[1].isAssignableFrom(cfgCls)) {
                        ext = ctor.newInstance(null, cfg);
                        break;
                    } else if (pt.length == 1 && pt[0].isAssignableFrom(cfgCls)) {
                        ext = ctor.newInstance(cfg);
                        break;
                    }
                } catch (Throwable e) {
                    lastErr = e;
                }
            }
            if (ext == null) {
                String msg = "No matching SpeakerEmbeddingExtractor ctor; methods=" + dumpClassApi(extCls);
                try { ReikoVoiceLogger.logEvent(ctx, "SV", "CTOR_ERR", new JSONObject().put("info", msg)); } catch (Throwable ignored) {}
                if (lastErr instanceof Exception) throw (Exception) lastErr;
                throw new NoSuchMethodException(msg);
            }
            cachedExtractor = ext;
            cachedModelPath = path;
            return ext;
        }
    }

    private static Object buildConfig(Context ctx, Class<?> cfgCls, String modelPath) throws Exception {
        // 1) Try no-arg constructor + setters (preferred in sherpa-onnx Kotlin data classes)
        try {
            Object cfg = cfgCls.getDeclaredConstructor().newInstance();
            if (!tryInvokeSetter(cfgCls, cfg, new String[]{"setModel", "setModelPath"}, String.class, modelPath)) {
                throw new NoSuchMethodException("setModel/setModelPath missing; api=" + dumpClassApi(cfgCls));
            }
            tryInvokeSetter(cfgCls, cfg, new String[]{"setNumThreads"}, int.class, 2);
            tryInvokeSetter(cfgCls, cfg, new String[]{"setDebug"}, boolean.class, false);
            tryInvokeSetter(cfgCls, cfg, new String[]{"setProvider"}, String.class, "cpu");
            return cfg;
        } catch (Throwable e) {
            // 2) Fallback: direct constructor (String model, int numThreads, boolean debug, String provider)
            for (Constructor<?> ctor : cfgCls.getConstructors()) {
                Class<?>[] pt = ctor.getParameterTypes();
                if (pt.length == 4 && pt[0] == String.class && pt[1] == int.class && pt[2] == boolean.class && pt[3] == String.class) {
                    return ctor.newInstance(modelPath, 2, false, "cpu");
                }
            }
            try {
                ReikoVoiceLogger.logEvent(ctx, "SV", "CFG_ERR", new JSONObject().put("api", dumpClassApi(cfgCls)));
            } catch (Throwable ignored) {}
            throw e;
        }
    }

    private static boolean tryInvokeSetter(Class<?> cls, Object target, String[] names, Class<?> argType, Object arg) {
        for (String name : names) {
            try {
                Method m = cls.getMethod(name, argType);
                m.invoke(target, arg);
                return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private static Object findAndInvokeNoArg(Class<?> cls, Object target, String name) throws Exception {
        Method m = cls.getMethod(name);
        return m.invoke(target);
    }

    private static void invokeAcceptWaveform(Class<?> streamCls, Object stream, float[] samples, int sampleRate) throws Exception {
        try {
            streamCls.getMethod("acceptWaveform", float[].class, int.class).invoke(stream, samples, sampleRate);
            return;
        } catch (Throwable ignored) {}
        streamCls.getMethod("acceptWaveform", int.class, float[].class).invoke(stream, sampleRate, samples);
    }

    private static Object invokeOneStreamArg(Class<?> cls, Object target, String name, Object stream) throws Exception {
        for (Method m : cls.getMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == 1
                    && m.getParameterTypes()[0].isAssignableFrom(stream.getClass())) {
                return m.invoke(target, stream);
            }
        }
        throw new NoSuchMethodException(cls.getName() + "." + name + "(" + stream.getClass().getName() + "); api=" + dumpClassApi(cls));
    }

    private static String dumpClassApi(Class<?> cls) {
        StringBuilder sb = new StringBuilder();
        for (Constructor<?> c : cls.getConstructors()) {
            sb.append("ctor(");
            for (Class<?> pt : c.getParameterTypes()) sb.append(pt.getSimpleName()).append(",");
            sb.append(") ");
        }
        for (Method m : cls.getDeclaredMethods()) {
            sb.append(m.getName()).append("(").append(m.getParameterTypes().length).append(") ");
        }
        String r = sb.toString();
        return r.length() > 300 ? r.substring(0, 300) : r;
    }

    private static int saveProfile(Context ctx, String label, float[] vec) throws Exception {
        synchronized (LOCK) {
            List<ProfileEntry> list = new ArrayList<ProfileEntry>(loadProfiles(ctx));
            if (list.size() >= MAX_PROFILES) {
                list.remove(0);
            }
            list.add(new ProfileEntry(label, System.currentTimeMillis(), vec));
            File dir = getModelDir(ctx);
            if (!dir.exists()) dir.mkdirs();
            JSONArray arr = new JSONArray();
            for (ProfileEntry pe : list) {
                JSONObject o = new JSONObject();
                o.put("label", pe.label);
                o.put("ts", pe.ts);
                JSONArray va = new JSONArray();
                for (float v : pe.vec) va.put(v);
                o.put("vec", va);
                arr.put(o);
            }
            FileOutputStream fos = new FileOutputStream(getProfilesFile(ctx), false);
            try {
                fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
                fos.flush();
            } finally {
                try { fos.close(); } catch (Throwable ignored) {}
            }
            cachedProfiles = list;
            return list.size();
        }
    }

    private static List<ProfileEntry> loadProfiles(Context ctx) {
        synchronized (LOCK) {
            if (cachedProfiles != null) return cachedProfiles;
            List<ProfileEntry> out = new ArrayList<ProfileEntry>();
            File f = getProfilesFile(ctx);
            if (!f.exists() || f.length() <= 0L) {
                cachedProfiles = out;
                return out;
            }
            FileInputStream fis = null;
            try {
                fis = new FileInputStream(f);
                java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                byte[] tmp = new byte[4096];
                int nRead;
                int totalRead = 0;
                while ((nRead = fis.read(tmp)) > 0 && totalRead < 1024 * 1024) {
                    baos.write(tmp, 0, nRead);
                    totalRead += nRead;
                }
                if (totalRead > 0) {
                    String json = new String(baos.toByteArray(), StandardCharsets.UTF_8);
                    JSONArray arr = new JSONArray(json);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        JSONArray va = o.optJSONArray("vec");
                        if (va == null || va.length() == 0) continue;
                        float[] vec = new float[va.length()];
                        for (int j = 0; j < va.length(); j++) {
                            vec[j] = (float) va.optDouble(j, 0.0);
                        }
                        out.add(new ProfileEntry(o.optString("label", "Мой голос"), o.optLong("ts", 0L), l2Normalize(vec)));
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                try { if (fis != null) fis.close(); } catch (Throwable ignored) {}
            }
            cachedProfiles = out;
            return out;
        }
    }

    private static float[] l2Normalize(float[] v) {
        double sum = 0.0;
        for (float x : v) sum += (double) x * x;
        float norm = (float) Math.sqrt(sum);
        if (norm < 1e-8f) return v;
        float[] out = new float[v.length];
        for (int i = 0; i < v.length; i++) out[i] = v[i] / norm;
        return out;
    }

    private static float cosine(float[] a, float[] b) {
        int n = Math.min(a.length, b.length);
        if (n == 0) return -1f;
        double dot = 0.0;
        for (int i = 0; i < n; i++) dot += (double) a[i] * b[i];
        return (float) dot;
    }

    private static int computeRms(byte[] pcmBytes, int len) {
        int n = len / 2;
        if (n <= 0) return 0;
        double sum = 0.0;
        for (int i = 0; i + 1 < len; i += 2) {
            short s = (short) ((pcmBytes[i] & 0xff) | (pcmBytes[i + 1] << 8));
            sum += (double) s * s;
        }
        return (int) Math.round(Math.sqrt(sum / n));
    }
}
