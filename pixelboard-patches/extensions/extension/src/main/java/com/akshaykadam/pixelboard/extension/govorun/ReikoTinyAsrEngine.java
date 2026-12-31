package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.os.SystemClock;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/**
 * 29.23: Streaming + Full-Context Second-Pass ASR engine powered by Telegram TinyASR (~46 MB RAM, INT4).
 */
public final class ReikoTinyAsrEngine {
    private static final Object MODEL_LOCK = new Object();
    private static final java.util.concurrent.atomic.AtomicInteger ACTIVE_SESSIONS =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private static volatile long cachedModelPtr = 0L;
    private static volatile String cachedKey = null;

    public interface LiveListener {
        void onLiveText(String settled, String liveTail);
    }

    private ReikoTinyAsrEngine() {}

    public static boolean isNativeAvailable() {
        return ReikoTinyAsrNative.isLoaded();
    }

    public static long getOrInitModel(Context ctx) {
        if (!ReikoTinyAsrNative.isLoaded() || !ReikoTinyAsrManager.isModelReady(ctx)) return 0L;
        File asr = ReikoTinyAsrManager.getAsrFile(ctx);
        File vad = ReikoTinyAsrManager.getVadFile(ctx);
        int threads = Math.max(2, GboardVoiceSelectorSettings.getGigaAmThreads(ctx));
        String key = asr.getAbsolutePath() + "|" + vad.getAbsolutePath() + "|" + threads;
        if (cachedModelPtr != 0L && key.equals(cachedKey)) {
            return cachedModelPtr;
        }
        synchronized (MODEL_LOCK) {
            if (cachedModelPtr != 0L && key.equals(cachedKey)) {
                return cachedModelPtr;
            }
            if (cachedModelPtr != 0L) {
                if (ACTIVE_SESSIONS.get() > 0) {
                    return cachedModelPtr;
                }
                ReikoTinyAsrNative.nativeFreeModel(cachedModelPtr);
                cachedModelPtr = 0L;
                cachedKey = null;
            }
            long t0 = SystemClock.uptimeMillis();
            long ptr = ReikoTinyAsrNative.nativeLoadFile(asr.getAbsolutePath(), vad.getAbsolutePath());
            if (ptr == 0L) {
                ReikoVoiceLogger.log(ctx, "ERR", "tinyasr_load: " + ReikoTinyAsrNative.nativeLastError());
                return 0L;
            }
            ReikoTinyAsrNative.nativeSetThreads(ptr, threads);
            cachedModelPtr = ptr;
            cachedKey = key;
            long ms = SystemClock.uptimeMillis() - t0;
            ReikoVoiceLogger.log(ctx, "TINYASR", "model_loaded ms=" + ms + " threads=" + threads + " api=" + ReikoTinyAsrNative.nativeVersion());
            return ptr;
        }
    }

    public static void release() {
        synchronized (MODEL_LOCK) {
            if (ACTIVE_SESSIONS.get() > 0) {
                return; // 29.41: Guard against native UAF while a dictation session is active
            }
            if (cachedModelPtr != 0L) {
                ReikoTinyAsrNative.nativeFreeModel(cachedModelPtr);
                cachedModelPtr = 0L;
                cachedKey = null;
            }
        }
    }

    public static final class Session {
        private long ptr;
        private final boolean agcEnabled;
        private float smoothedAgcGain = 1.0f;
        private float[] pcmFloatScratch = new float[640];
        private final StringBuilder committed = new StringBuilder();
        private String lastOpen = "";
        private String lastTail = "";

        private Session(long ptr, boolean agcEnabled) {
            this.ptr = ptr;
            this.agcEnabled = agcEnabled;
            ACTIVE_SESSIONS.incrementAndGet();
        }

        private static final String BASE_RU_TECH_HOTWORDS =
                "СНИЛС ИНН ОМС Госуслуги кэшбэк багфикс шортсы hotwords INT8 JSON WAV GigaAM TinyASR ReiPixelBoard StarForge";

        public static Session open(Context ctx, String langCode) {
            return open(ctx, langCode, 0, false);
        }

        /**
         * 29.38: Clean default TinyASR session (AGC OFF, user-only hotwords — no forced tech hotwords).
         * Pass beam=2 for snappy live 1st-pass preview when GigaAM-v4 2-Pass is active; beam=0 (default 4) for solo mode.
         */
        public static Session open(Context ctx, String langCode, int beam, boolean lowCpu) {
            float micGainDb = GboardVoiceSelectorSettings.getMicGainDb(ctx);
            // 29.46: Gentle context biasing (0.65f) + Soft-AGC fallback only when manual micGainDb < 4 dB
            return open(ctx, langCode, beam, lowCpu, 0.65f, micGainDb < 4.0f, false);
        }

        /**
         * 29.38: Sweepable TinyASR session for BENCH A/B calibration (beam, lowCpu, contextScore, agcEnabled).
         */
        public static Session open(Context ctx, String langCode, int beam, boolean lowCpu, float contextScore, boolean agcEnabled) {
            return open(ctx, langCode, beam, lowCpu, contextScore, agcEnabled, contextScore > 0.01f);
        }

        public static Session open(Context ctx, String langCode, int beam, boolean lowCpu, float contextScore, boolean agcEnabled, boolean includeBaseHotwords) {
            long model = getOrInitModel(ctx);
            if (model == 0L) return null;
            long sPtr = ReikoTinyAsrNative.nativeSessionNew(model, langCode, beam, lowCpu);
            if (sPtr == 0L) {
                ReikoVoiceLogger.log(ctx, "ERR", "tinyasr_session: " + ReikoTinyAsrNative.nativeLastError());
                return null;
            }
            if (contextScore > 0.01f) {
                StringBuilder cleanHw = new StringBuilder();
                if (includeBaseHotwords) {
                    cleanHw.append(BASE_RU_TECH_HOTWORDS);
                }
                String hw = GboardVoiceSelectorSettings.getGigaAmHotwords(ctx);
                if (hw != null && !hw.trim().isEmpty()) {
                    java.util.LinkedHashSet<String> seenTerms = new java.util.LinkedHashSet<>();
                    for (String rawLine : hw.split("\r?\n")) {
                        if (seenTerms.size() >= 40) break;
                        String line = rawLine.trim();
                        if (line.isEmpty() || line.startsWith("#")) continue;
                        int eq = line.indexOf('=');
                        // 29.46: Skip generic replacement rules (x=y) from acoustic biasing; keep explicit hotwords & rare terms (cap 40)
                        if (eq >= 0) continue;
                        String term = line.replace(';', ' ').trim();
                        if (term.length() >= 3 && seenTerms.add(term.toLowerCase(java.util.Locale.ROOT))) {
                            if (cleanHw.length() > 0) cleanHw.append(' ');
                            cleanHw.append(term);
                        }
                    }
                }
                if (cleanHw.length() > 0) {
                    ReikoTinyAsrNative.nativeSessionSetContext(sPtr, cleanHw.toString(), null, null, contextScore);
                }
            }
            return new Session(sPtr, agcEnabled);
        }

        public void pushPcm16(byte[] pcm, int byteLen, LiveListener listener) {
            if (ptr == 0L || pcm == null || byteLen < 2) return;
            int n = byteLen / 2;
            if (pcmFloatScratch.length < n) {
                pcmFloatScratch = new float[n];
            }
            float[] f = pcmFloatScratch;
            long sumSq = 0L;
            for (int i = 0; i < n; i++) {
                short s = (short) ((pcm[i * 2] & 0xFF) | (pcm[i * 2 + 1] << 8));
                sumSq += (long) s * (long) s;
                f[i] = s / 32768.0f;
            }
            // 29.38: Smooth VAD-gated Soft-AGC (rise <= 10 dB/s, smooth fall <= 24 dB/s, chunkSec-scaled silence decay, tanh soft-clip)
            if (agcEnabled && n > 0) {
                double rms = Math.sqrt((double) sumSq / n);
                double chunkSec = Math.max(0.005, n / 16000.0);
                float maxRiseRatio = (float) Math.pow(10.0, (10.0 * chunkSec) / 20.0);
                float maxFallRatio = (float) Math.pow(10.0, -(24.0 * chunkSec) / 20.0);
                float silenceDecay = (float) Math.pow(10.0, -(12.0 * chunkSec) / 20.0);
                if (rms >= 220.0) {
                    float desired = (rms < 1100.0) ? (float) Math.min(2.6, 1500.0 / rms) : 1.0f;
                    if (desired > smoothedAgcGain) {
                        smoothedAgcGain = Math.min(desired, smoothedAgcGain * maxRiseRatio);
                    } else {
                        smoothedAgcGain = Math.max(desired, smoothedAgcGain * maxFallRatio);
                    }
                } else {
                    smoothedAgcGain = Math.max(1.0f, smoothedAgcGain * silenceDecay);
                }
                if (smoothedAgcGain > 1.02f) {
                    for (int i = 0; i < n; i++) {
                        float v = f[i] * smoothedAgcGain;
                        if (Math.abs(v) > 0.85f) {
                            v = (float) Math.tanh(v);
                        }
                        f[i] = v;
                    }
                }
            }
            String json = ReikoTinyAsrNative.nativeSessionPush(ptr, f, n);
            if (json != null && !json.isEmpty()) {
                applyEventsJson(json, listener);
            }
        }

        public synchronized String finishAndClose() {
            if (ptr == 0L) return committed.toString().trim();
            try {
                String json = ReikoTinyAsrNative.nativeSessionFinish(ptr);
                if (json != null && !json.isEmpty()) {
                    applyEventsJson(json, null);
                }
            } finally {
                try { ReikoTinyAsrNative.nativeSessionFree(ptr); } finally { ACTIVE_SESSIONS.decrementAndGet(); }
                ptr = 0L;
            }
            String res = committed.toString().trim();
            String tailRem = joinWords(lastOpen, lastTail).trim();
            if (res.isEmpty()) {
                return tailRem;
            }
            if (!tailRem.isEmpty() && !res.endsWith(tailRem)) {
                res = res + " " + tailRem;
            }
            return res;
        }

        public synchronized void closeQuietly() {
            if (ptr != 0L) {
                try { ReikoTinyAsrNative.nativeSessionFree(ptr); } finally { ACTIVE_SESSIONS.decrementAndGet(); }
                ptr = 0L;
            }
        }

        private void applyEventsJson(String json, LiveListener listener) {
            try {
                JSONArray arr = new JSONArray(json);
                boolean changed = false;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject ev = arr.optJSONObject(i);
                    if (ev == null) continue;
                    String type = ev.optString("type", "");
                    if ("commit".equals(type)) {
                        String chunk = extractWordTexts(ev.optJSONArray("words"));
                        if (!chunk.isEmpty()) {
                            if (committed.length() > 0) committed.append(' ');
                            committed.append(chunk);
                        }
                        lastOpen = "";
                        lastTail = "";
                        changed = true;
                    } else if ("replace".equals(type)) {
                        String full = extractWordTexts(ev.optJSONArray("words"));
                        committed.setLength(0);
                        committed.append(full);
                        lastOpen = "";
                        lastTail = "";
                        changed = true;
                    } else if ("partial".equals(type)) {
                        lastOpen = extractWordTexts(ev.optJSONArray("open"));
                        lastTail = extractWordTexts(ev.optJSONArray("tail"));
                        changed = true;
                    }
                }
                if (changed && listener != null) {
                    // 29.29: Keep committed as settled white; treat open + tail as active live tail for glowing shimmer
                    String settled = committed.toString().trim();
                    String activeTail = joinWords(lastOpen, lastTail);
                    listener.onLiveText(settled, activeTail);
                }
            } catch (Throwable err) {
                android.util.Log.w("ReikoTinyAsr", "json_parse_err: " + err.getMessage());
            }
        }

        private static String extractWordTexts(JSONArray words) {
            if (words == null || words.length() == 0) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < words.length(); i++) {
                JSONObject w = words.optJSONObject(i);
                if (w == null) continue;
                String t = w.optString("text", "").replace("\uFFFD", "").trim();
                if (t.isEmpty()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(t);
            }
            return sb.toString();
        }

        private static String joinWords(String a, String b) {
            if (a == null || a.isEmpty()) return b == null ? "" : b;
            if (b == null || b.isEmpty()) return a;
            return a + " " + b;
        }
    }
}
