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
            if (cachedModelPtr != 0L) {
                ReikoTinyAsrNative.nativeFreeModel(cachedModelPtr);
                cachedModelPtr = 0L;
                cachedKey = null;
            }
        }
    }

    public static final class Session {
        private long ptr;
        private final StringBuilder committed = new StringBuilder();
        private String lastOpen = "";
        private String lastTail = "";

        private Session(long ptr) {
            this.ptr = ptr;
        }

        public static Session open(Context ctx, String langCode) {
            long model = getOrInitModel(ctx);
            if (model == 0L) return null;
            // beam = 0 uses default beam=4 for high-accuracy full-context second pass
            long sPtr = ReikoTinyAsrNative.nativeSessionNew(model, langCode, 0, false);
            if (sPtr == 0L) {
                ReikoVoiceLogger.log(ctx, "ERR", "tinyasr_session: " + ReikoTinyAsrNative.nativeLastError());
                return null;
            }
            String hw = GboardVoiceSelectorSettings.getGigaAmHotwords(ctx);
            if (hw != null && !hw.trim().isEmpty()) {
                StringBuilder cleanHw = new StringBuilder();
                for (String rawLine : hw.split("\r?\n")) {
                    String line = rawLine.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    int eq = line.indexOf('=');
                    String term = (eq >= 0) ? line.substring(eq + 1).trim() : line;
                    term = term.replace(';', ' ').trim();
                    if (!term.isEmpty()) {
                        if (cleanHw.length() > 0) cleanHw.append(' ');
                        cleanHw.append(term);
                    }
                }
                if (cleanHw.length() > 0) {
                    ReikoTinyAsrNative.nativeSessionSetContext(sPtr, cleanHw.toString(), null, null, 1.5f);
                }
            }
            return new Session(sPtr);
        }

        public void pushPcm16(byte[] pcm, int byteLen, LiveListener listener) {
            if (ptr == 0L || pcm == null || byteLen < 2) return;
            int n = byteLen / 2;
            float[] f = new float[n];
            for (int i = 0; i < n; i++) {
                short s = (short) ((pcm[i * 2] & 0xFF) | (pcm[i * 2 + 1] << 8));
                f[i] = s / 32768.0f;
            }
            String json = ReikoTinyAsrNative.nativeSessionPush(ptr, f, n);
            if (json != null && !json.isEmpty()) {
                applyEventsJson(json, listener);
            }
        }

        public String finishAndClose() {
            if (ptr == 0L) return committed.toString().trim();
            try {
                String json = ReikoTinyAsrNative.nativeSessionFinish(ptr);
                if (json != null && !json.isEmpty()) {
                    applyEventsJson(json, null);
                }
            } finally {
                ReikoTinyAsrNative.nativeSessionFree(ptr);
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

        public void closeQuietly() {
            if (ptr != 0L) {
                ReikoTinyAsrNative.nativeSessionFree(ptr);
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
                String t = w.optString("text", "").trim();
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
