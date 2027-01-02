package com.akshaykadam.pixelboard.extension.govorun;

import android.Manifest;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.media.audiofx.NoiseSuppressor;
import java.util.List;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.SystemClock;
import android.view.inputmethod.InputConnection;
import android.widget.Toast;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;
import com.govorun.api.v1.IContinuousRecognitionCallback;
import com.govorun.api.v1.IRecognitionCallback;
import com.govorun.api.v1.IRecognitionService;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * PixelBoard 1.4.2-voice-step4-eva11 unified voice router:
 * - Queries Govorun 2 capabilities & version before starting recognition.
 * - Uses plain recognizeContinuous (without experimental profile bitmask).
 * - Automatically falls back to one-shot file recognition (api.recognize) if continuous
 *   is unsupported or closes the pipe immediately (EPIPE at 0 bytes).
 * - Clean EOF-first stop so final results are never killed by premature cancel().
 */
public final class ReikoVoiceRouter {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final java.util.concurrent.ExecutorService PARTIAL_EXEC =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "ReikoPartialWorker");
                t.setDaemon(true);
                return t;
            });

    public interface CalibrationCallback {
        void onProgress(String status);
        void onDone(String report);
    }

    /**
     * 29.3: 15-second acoustic calibration (3s room silence + 12s normal speech).
     * Measures noise floor and speech p95 RMS, computes safe soft-gain (0..22 dB targeting -20 dBFS)
     * and optimal Silero VAD threshold without fine-tuning the neural model.
     */
    public static void calibrateMicrophone15sAsync(final Context ctx, final CalibrationCallback cb) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        new Thread(() -> {
            AudioRecord rec = null;
            try {
                int minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                int bufSize = Math.max(minBuf * 2, 16384);
                rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                    MAIN.post(() -> { if (cb != null) cb.onDone("Не удалось открыть микрофон (проверь права)."); });
                    return;
                }
                rec.startRecording();
                byte[] frame = new byte[1024]; // 32 ms
                java.util.ArrayList<Double> noiseFrames = new java.util.ArrayList<Double>();
                java.util.ArrayList<Double> speechFrames = new java.util.ArrayList<Double>();

                MAIN.post(() -> { if (cb != null) cb.onProgress("Шаг 1/2 (3 с): помолчи, замеряю тишину комнаты…"); });
                long t0 = SystemClock.uptimeMillis();
                while (SystemClock.uptimeMillis() - t0 < 3000L) {
                    int r = rec.read(frame, 0, frame.length);
                    if (r > 0) noiseFrames.add(computeFrameRms(frame, r));
                }

                MAIN.post(() -> { if (cb != null) cb.onProgress("Шаг 2/2 (12 с): спокойно прочитай 2–3 фразы обычным голосом…"); });
                long t1 = SystemClock.uptimeMillis();
                while (SystemClock.uptimeMillis() - t1 < 12000L) {
                    int r = rec.read(frame, 0, frame.length);
                    if (r > 0) speechFrames.add(computeFrameRms(frame, r));
                }

                java.util.Collections.sort(noiseFrames);
                java.util.Collections.sort(speechFrames);
                double noiseP50 = noiseFrames.isEmpty() ? 5.0 : noiseFrames.get(noiseFrames.size() / 2);
                double speechP95 = speechFrames.isEmpty() ? 500.0 : speechFrames.get((int) (speechFrames.size() * 0.95));
                if (speechP95 < 40.0) {
                    MAIN.post(() -> { if (cb != null) cb.onDone("Голос почти не слышен (RMS < 40). Попробуй ещё раз чуть ближе к микрофону."); });
                    return;
                }
                double noiseDbfs = 20.0 * Math.log10(Math.max(1.0, noiseP50) / 32768.0);
                double speechDbfs = 20.0 * Math.log10(Math.max(1.0, speechP95) / 32768.0);
                double snrDb = speechDbfs - noiseDbfs;
                // Target speech p95 around -16 dBFS (RMS ~ -20 dBFS), cap noise floor at -50 dBFS, max +22 dB
                double desiredGain = -16.0 - speechDbfs;
                double maxNoiseSafeGain = -50.0 - noiseDbfs;
                float finalGainDb = (float) Math.max(0.0, Math.min(22.0, Math.min(desiredGain, Math.max(6.0, maxNoiseSafeGain))));
                float vadThresh = snrDb >= 35.0 ? 0.18f : (snrDb >= 20.0 ? 0.22f : 0.28f);

                GboardVoiceSelectorSettings.setMicGainDb(app, finalGainDb);
                GboardVoiceSelectorSettings.setVadThreshold(app, vadThresh);
                String summary = String.format(java.util.Locale.US, "+%.1f дБ · шум %.0f дБ · речь %.0f дБ", finalGainDb, noiseDbfs, speechDbfs);
                GboardVoiceSelectorSettings.setMicCalibrationSummary(app, summary);

                final String report = "Калибровка завершена!\n"
                        + "• Шум комнаты: " + String.format(java.util.Locale.US, "%.1f dBFS", noiseDbfs) + "\n"
                        + "• Твой голос (p95): " + String.format(java.util.Locale.US, "%.1f dBFS", speechDbfs) + "\n"
                        + "• Соотношение сигнал/шум: " + String.format(java.util.Locale.US, "%.1f дБ", snrDb) + "\n"
                        + "• Сохранено усиление: +" + String.format(java.util.Locale.US, "%.1f дБ", finalGainDb) + "\n"
                        + "• Порог Silero VAD: " + String.format(java.util.Locale.US, "%.2f", vadThresh);
                try {
                    ReikoVoiceLogger.log(app, "CALIB", summary + " snr=" + Math.round(snrDb));
                } catch (Throwable ignored) {}
                MAIN.post(() -> { if (cb != null) cb.onDone(report); });
            } catch (Throwable t) {
                MAIN.post(() -> { if (cb != null) cb.onDone("Ошибка калибровки: " + t.getMessage()); });
            } finally {
                try { if (rec != null) { rec.stop(); rec.release(); } } catch (Throwable ignored) {}
            }
        }, "ReikoMicCalib").start();
    }

    private static double computeFrameRms(byte[] pcm, int len) {
        double sq = 0.0;
        int n = len / 2;
        for (int i = 0; i < n; i++) {
            short s = (short) ((pcm[i * 2] & 0xff) | (pcm[i * 2 + 1] << 8));
            sq += (double) s * (double) s;
        }
        return n > 0 ? Math.sqrt(sq / n) : 0.0;
    }

    /**
     * 29.3: LocalAgreement-2 stabilizer — locks common word prefix between two consecutive partial hypotheses.
     */
    private static String normalizeAgreementWord(String w) {
        if (w == null || w.isEmpty()) return "";
        return w.toLowerCase().replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$", "");
    }

    /**
     * 29.15: Sliding-window text stitcher for offline GigaAM-v4 simulated streaming.
     * Aligns each new 3.0-4.0s window against the FULL visible text (rolling prefix + live tail)
     * using suffix-prefix overlap (with maxSkip=2 for clipped left syllables and explicit punct ranks),
     * plus frozenBridgeTail to mask silero_vad final-decode pauses with zero text rollback or freeze.
     */
    private static final class SlidingWindowTextStitcher {
        private final java.util.List<String> rollingPrefix = new java.util.ArrayList<String>();
        private java.util.List<String> liveTail = new java.util.ArrayList<String>();
        private String frozenBridgeTail = "";
        private volatile String lastStitchMode = "first";
        private int segmentEpoch = 0;
        private final int maxAnchorScan = 28;

        synchronized void reset() {
            rollingPrefix.clear();
            liveTail.clear();
            frozenBridgeTail = "";
            lastStitchMode = "first";
            segmentEpoch = 0;
        }

        synchronized String getLastStitchMode() {
            return lastStitchMode;
        }

        synchronized boolean isBridgeActive() {
            return !frozenBridgeTail.isEmpty();
        }

        synchronized int getSegmentEpoch() {
            return segmentEpoch;
        }

        synchronized int onSegmentCut() {
            String segText = renderWords(rollingPrefix, liveTail);
            if (!segText.isEmpty()) {
                frozenBridgeTail = frozenBridgeTail.isEmpty() ? segText : (frozenBridgeTail + " " + segText);
            }
            rollingPrefix.clear();
            liveTail.clear();
            segmentEpoch++;
            lastStitchMode = "bridge_hold";
            return segmentEpoch;
        }

        synchronized void onFinalChunkCommitted() {
            frozenBridgeTail = "";
            lastStitchMode = "bridge_clear";
        }

        synchronized String updatePartial(String rawWindowText, int expectedEpoch) {
            if (expectedEpoch != segmentEpoch) {
                lastStitchMode = "stale_epoch";
                return renderFull(renderWords(rollingPrefix, liveTail));
            }
            java.util.List<String> curr = tokenize(rawWindowText);
            if (curr.isEmpty()) {
                return renderFull(renderWords(rollingPrefix, liveTail));
            }
            if (rollingPrefix.isEmpty() && liveTail.isEmpty()) {
                liveTail = new java.util.ArrayList<String>(curr);
                lastStitchMode = "first";
                return renderFull(renderWords(rollingPrefix, liveTail));
            }
            java.util.List<String> anchored = new java.util.ArrayList<String>(rollingPrefix.size() + liveTail.size());
            anchored.addAll(rollingPrefix);
            anchored.addAll(liveTail);

            int anchorFrom = Math.max(0, anchored.size() - maxAnchorScan);
            int bestLen = 0;
            int bestAnchorStart = -1;
            int bestSkip = 0;
            int maxSkip = Math.min(2, Math.max(0, curr.size() - 1));

            // Prefer exact skip=0 matches first, then allow skip=1..2 for clipped left-edge syllables.
            for (int skip = 0; skip <= maxSkip; skip++) {
                if (skip > 0 && bestLen >= 2) break;
                for (int a = anchorFrom; a < anchored.size(); a++) {
                    int len = 0;
                    while (a + len < anchored.size() && skip + len < curr.size()) {
                        if (wordsMatchFuzzy(anchored.get(a + len), curr.get(skip + len))) {
                            len++;
                        } else {
                            break;
                        }
                    }
                    if (len == 0) continue;
                    boolean acceptable = (len >= 2)
                            || (skip == 0 && a == anchored.size() - 1)
                            || (skip == 0 && a >= anchored.size() - 2 && normWord(curr.get(0)).length() >= 4);
                    if (acceptable && (len > bestLen || (len == bestLen && a > bestAnchorStart))) {
                        bestLen = len;
                        bestAnchorStart = a;
                        bestSkip = skip;
                    }
                }
            }

            if (bestLen > 0) {
                int matchEndAnchor = bestAnchorStart + bestLen;
                for (int k = 0; k < bestLen; k++) {
                    String merged = mergeWordPunct(anchored.get(bestAnchorStart + k), curr.get(bestSkip + k));
                    anchored.set(bestAnchorStart + k, merged);
                }
                int tailStartInCurr = bestSkip + bestLen;
                if (matchEndAnchor < anchored.size()) {
                    if (tailStartInCurr < curr.size()) {
                        if (anchored.size() - matchEndAnchor <= 2) {
                            rollingPrefix.clear();
                            rollingPrefix.addAll(anchored.subList(0, matchEndAnchor));
                            liveTail = new java.util.ArrayList<String>(curr.subList(bestSkip + bestLen, curr.size()));
                            lastStitchMode = bestSkip > 0 ? "skip_overlap" : "overlap";
                        } else {
                            // 29.15 FIX: Clear liveTail when holding interior so tail is NEVER doubled!
                            rollingPrefix.clear();
                            rollingPrefix.addAll(anchored);
                            liveTail.clear();
                            lastStitchMode = "hold_interior";
                        }
                    } else {
                        rollingPrefix.clear();
                        rollingPrefix.addAll(anchored);
                        liveTail.clear();
                        lastStitchMode = "hold_short";
                    }
                } else {
                    rollingPrefix.clear();
                    rollingPrefix.addAll(anchored.subList(0, bestAnchorStart));
                    liveTail = new java.util.ArrayList<String>(anchored.subList(bestAnchorStart, matchEndAnchor));
                    liveTail.addAll(curr.subList(tailStartInCurr, curr.size()));
                    lastStitchMode = bestSkip > 0 ? "skip_overlap" : "overlap";
                }
            } else {
                // 29.15 FIX: Never blindly append a re-decoded 4s window on punctuation/digit jitter!
                // Measure bag-of-words similarity with the trailing window of anchored.
                int tailCheckStart = Math.max(0, anchored.size() - Math.max(curr.size() + 2, 10));
                java.util.HashSet<String> tailSet = new java.util.HashSet<String>();
                for (int i = tailCheckStart; i < anchored.size(); i++) {
                    String nw = normWord(anchored.get(i));
                    if (nw.length() >= 2) tailSet.add(nw);
                }
                int shared = 0;
                int eligible = 0;
                for (String cw : curr) {
                    String nw = normWord(cw);
                    if (nw.length() >= 2) {
                        eligible++;
                        if (tailSet.contains(nw)) shared++;
                    }
                }
                float sim = eligible > 0 ? ((float) shared / (float) eligible) : 0f;
                if (sim >= 0.35f) {
                    // Same window re-decoded with slight variation -> replace tail only (zero doubling!)
                    int keepCount = Math.max(0, anchored.size() - Math.min(anchored.size(), curr.size()));
                    rollingPrefix.clear();
                    rollingPrefix.addAll(anchored.subList(0, keepCount));
                    liveTail = new java.util.ArrayList<String>(curr);
                    lastStitchMode = "fuzzy_tail_replace";
                } else {
                    rollingPrefix.clear();
                    rollingPrefix.addAll(anchored);
                    liveTail = new java.util.ArrayList<String>(curr);
                    lastStitchMode = "fallback_append";
                }
            }

            return renderFull(renderWords(rollingPrefix, liveTail));
        }

        private static boolean wordsMatchFuzzy(String a, String b) {
            String na = normWord(a);
            String nb = normWord(b);
            if (na.isEmpty() || nb.isEmpty()) return false;
            if (na.equals(nb)) return true;
            if (na.length() >= 4 && nb.length() >= 4) {
                int minL = Math.min(na.length(), nb.length());
                int maxL = Math.max(na.length(), nb.length());
                if (maxL - minL <= 2 && na.substring(0, Math.min(4, minL)).equals(nb.substring(0, Math.min(4, minL)))) {
                    int commonPref = 0;
                    while (commonPref < minL && na.charAt(commonPref) == nb.charAt(commonPref)) commonPref++;
                    if (commonPref >= maxL - 2) return true;
                }
            }
            return false;
        }

        private String renderFull(String segText) {
            if (frozenBridgeTail.isEmpty()) return segText;
            if (segText == null || segText.isEmpty()) return frozenBridgeTail;
            return frozenBridgeTail + " " + segText;
        }

        private static java.util.List<String> tokenize(String text) {
            java.util.List<String> out = new java.util.ArrayList<String>();
            if (text == null) return out;
            String trimmed = text.trim();
            if (trimmed.isEmpty()) return out;
            String[] parts = trimmed.split("\\s+");
            for (String p : parts) {
                if (!p.isEmpty()) out.add(p);
            }
            return out;
        }

        private static String normWord(String word) {
            int st = 0, en = word.length();
            while (st < en && isEdgePunct(word.charAt(st))) st++;
            while (en > st && isEdgePunct(word.charAt(en - 1))) en--;
            String s = word.substring(st, en).toLowerCase(java.util.Locale.ROOT).replace('ё', 'е').replace("-", "");
            if ("1".equals(s)) return "один";
            if ("2".equals(s)) return "два";
            if ("3".equals(s)) return "три";
            if ("4".equals(s)) return "четыре";
            if ("5".equals(s)) return "пять";
            if ("6".equals(s)) return "шесть";
            if ("7".equals(s)) return "семь";
            if ("8".equals(s)) return "восемь";
            if ("9".equals(s)) return "девять";
            if ("10".equals(s)) return "десять";
            return s;
        }

        private static boolean isEdgePunct(char c) {
            return ".,!?:;—–-\"'«»()[]{}".indexOf(c) >= 0;
        }

        private static int punctRank(String w) {
            if (w == null || w.isEmpty()) return 0;
            char last = w.charAt(w.length() - 1);
            if (last == '?' || last == '!') return 5;
            if (last == '.') return 4;
            if (last == ':') return 3;
            if (last == ';') return 2;
            if (last == ',') return 1;
            return 0;
        }

        private static String mergeWordPunct(String oldW, String newW) {
            if (!normWord(newW).equals(normWord(oldW))) return newW;
            int rOld = punctRank(oldW);
            int rNew = punctRank(newW);
            // 29.17: Never lock stray periods (rank 4) from short sliding windows —
            // allow newer partial ticks to drop '.' or replace it with ','.
            if (rOld == 4 && rNew < 4) return newW;
            return rOld > rNew ? oldW : newW;
        }

        private static String renderWords(java.util.List<String> a, java.util.List<String> b) {
            if (a.isEmpty() && b.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (String w : a) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(w);
            }
            for (String w : b) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(w);
            }
            return sb.toString();
        }
    }
    private static final AtomicBoolean LISTENING = new AtomicBoolean(false);
    private static final AtomicBoolean TAP_TOGGLE_MODE = new AtomicBoolean(false);
    private static volatile String lastCommittedVoiceText = "";
    private static final AtomicBoolean CANCELLED = new AtomicBoolean(false);
    private static final AtomicBoolean INLINE_COMPOSING = new AtomicBoolean(false);
    private static volatile IRecognitionService activeService;
    private static volatile ServiceConnection activeConnection;
    private static volatile Context activeAppContext;
    private static volatile String activeSessionId;
    private static volatile String activeOneShotSessionId;
    private static volatile Runnable activeOneShotWatchdog;
    private static volatile Thread audioThread;
    private static volatile boolean activeOneShotMode;
    private static volatile boolean activeInAppGigaAm;
    private static volatile long lastToggleUptimeMs = 0L;
    private static volatile AudioFocusRequest activeFocusRequest;
    private static volatile boolean activeCommDeviceSet;
    private static volatile boolean keyboardHiddenDuringSession;
    private static final AtomicBoolean IMPROVE_NEXT_COMMIT = new AtomicBoolean(false);
    private static final AtomicBoolean STOP_REQUESTED = new AtomicBoolean(false);
    private static final long HOLD_SMART_MAX_MS = 120000L;
    private static final AtomicBoolean HOLD_SMART_MODE = new AtomicBoolean(false);
    private static final AtomicBoolean HOLD_SMART_LOCKED = new AtomicBoolean(false);
    private static final AtomicBoolean SUPPRESS_NEXT_START_CUE = new AtomicBoolean(false);
    private static volatile long vibMuteUntilUptimeMs = 0L;
    private static final AtomicBoolean DOWNLOADING_MODEL = new AtomicBoolean(false);
    private static volatile long lastPermRequestUptimeMs = 0L;
    private static final AudioManager.OnAudioFocusChangeListener AUDIO_FOCUS_LISTENER =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int focusChange) {
                    // No-op listener required by Android whenever setWillPauseWhenDucked(true) is set.
                }
            };

    private ReikoVoiceRouter() {}

    public static void onKeyboardHidden(final Context context) {
        GboardTrackpadRuntime.stopSelectionWatcher();
        ReikoAiFloatingOverlay.hideAll();
        if (!LISTENING.get()) return;
        keyboardHiddenDuringSession = true;
        try {
            ReikoVoiceLogger.log(context != null ? context : activeAppContext, "AUTO_STOP", "keyboard_hidden");
        } catch (Throwable ignored) {}
        stopGovorunDictation("Вставляю…", false);
        if (!activeInAppGigaAm && !activeOneShotMode) releaseAudioRoutingAndFocus(context != null ? context : activeAppContext);
    }

    public static boolean isGovorunListening() {
        return LISTENING.get();
    }

    public static boolean isTapToggleListening() {
        return LISTENING.get() && TAP_TOGGLE_MODE.get();
    }

    public static String getLastCommittedVoiceText() {
        return lastCommittedVoiceText == null ? "" : lastCommittedVoiceText;
    }

    public static Drawable getCurrentMicIcon(Context context, boolean active) {
        String engine = GboardVoiceSelectorSettings.getActiveEngine(context);
        return ReikoMicBadgeFactory.createMicIcon(context, engine, active || LISTENING.get());
    }

    public static String describePostProcMode(String mode) {
        if (GboardVoiceSelectorSettings.POSTPROC_SAGE.equals(mode)) {
            return "SAGE-FRED-T5 95M (орфография и пунктуация, MIT)";
        } else if (GboardVoiceSelectorSettings.POSTPROC_QWEN.equals(mode)) {
            return "Qwen3.5-0.8B (LiteRT-LM, 0.49 ГБ, Apache-2.0)";
        } else if (GboardVoiceSelectorSettings.POSTPROC_GEMMA.equals(mode)) {
            return "Gemma 4 E2B (LiteRT-LM, 2.48 ГБ, Apache-2.0)";
        } else if (GboardVoiceSelectorSettings.POSTPROC_OPENAI.equals(mode)) {
            return "Свой OpenAI-совместимый сервер (GigaChat / Ollama)";
        }
        return "Встроенная e2e (GigaAM-v4, пунктуация и «ё» без LLM)";
    }

    public static void toggleGovorunDictation(final Context context) {
        if (context == null) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastToggleUptimeMs < 350L) {
            try {
                JSONObject d = new JSONObject().put("dt_debounce", now - lastToggleUptimeMs);
                ReikoVoiceLogger.logEvent(context, "TOGGLE", "skip_debounce", d);
            } catch (Throwable ignored) {}
            return;
        }
        lastToggleUptimeMs = now;
        ReikoVoiceLogger.incToggle();
        if (LISTENING.get()) {
            if (HOLD_SMART_MODE.get()) {
                stopHoldToTalkSmartDictation();
                return;
            }
            ReikoVoiceLogger.log(context, "TOGGLE", "stop_requested");
            stopGovorunDictation("Распознаю…", false);
            return;
        }
        IMPROVE_NEXT_COMMIT.set(false);
        TAP_TOGGLE_MODE.set(true);
        ReikoAiFloatingOverlay.setMicPulseOverlayVisible(GboardTrackpadRuntime.getCurrentIme(), true);
        String activeEngine = GboardVoiceSelectorSettings.getActiveEngine(context);
        boolean isTinyAsr = GboardVoiceSelectorSettings.ENGINE_TINYASR.equals(activeEngine);
        boolean isGigaAm = GboardVoiceSelectorSettings.ENGINE_GIGAAM.equals(activeEngine);
        boolean govInstalled = ReikoGovorunApiContract.isGovorunInstalled(context);
        boolean recAudioOk = Build.VERSION.SDK_INT < 23
                || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        try {
            JSONObject d = new JSONObject();
            d.put("engine", activeEngine);
            d.put("govorun_installed", govInstalled);
            d.put("record_audio", recAudioOk);
            d.put("ime", GboardTrackpadRuntime.getCurrentIme() != null);
            d.put("ic", GboardTrackpadRuntime.getCurrentInputConnection() != null);
            ReikoVoiceLogger.logEvent(context, "TOGGLE", "start", d);
        } catch (Throwable ignored) {}
        if (isTinyAsr) {
            if (!recAudioOk) {
                ReikoVoiceLogger.log(context, "PERM", "auto_request_record_audio");
                requestRecordAudioPermissionFromMic(context);
                return;
            }
            startInAppTinyAsrDictation(context, false);
            return;
        }
        if (isGigaAm) {
            if (!recAudioOk) {
                ReikoVoiceLogger.log(context, "PERM", "auto_request_record_audio");
                requestRecordAudioPermissionFromMic(context);
                return;
            }
            startInAppGigaAmDictation(context, false);
            return;
        }
        if (!govInstalled) {
            ReikoVoiceLogger.incErr();
            ReikoVoiceLogger.log(context, "ERR", "govorun_not_installed");
            toast(context, "Говорун (com.govorun.lite) не установлен");
            return;
        }
        if (!recAudioOk) {
            ReikoVoiceLogger.incErr();
            ReikoVoiceLogger.log(context, "ERR", "no_record_audio_permission");
            toast(context, "Нет разрешения на микрофон (RECORD_AUDIO)");
            return;
        }
        final Context appCtx = context.getApplicationContext();
        // 29.54: Cancel & clean any stale Govorun oneshot/connection/watchdog before starting a new session
        Runnable prevWd = activeOneShotWatchdog;
        if (prevWd != null) {
            MAIN.removeCallbacks(prevWd);
            activeOneShotWatchdog = null;
        }
        IRecognitionService prevSvc = activeService;
        String prevOsSid = activeOneShotSessionId;
        activeOneShotSessionId = null;
        activeService = null;
        activeSessionId = null;
        String prevContSid = activeSessionId;
        if (prevSvc != null && prevOsSid != null) {
            try { prevSvc.cancel(appCtx.getPackageName(), prevOsSid); } catch (Throwable ignored) {}
        }
        if (prevSvc != null && prevContSid != null) {
            try { prevSvc.cancel(appCtx.getPackageName(), prevContSid); } catch (Throwable ignored) {}
        }
        ServiceConnection prevConn = activeConnection;
        if (prevConn != null) {
            activeConnection = null;
            safeUnbind(appCtx, prevConn);
        }
        // 29.68 P0 fix: Reset sticky CANCELLED/STOP_REQUESTED flags before normal external Govorun start.
        CANCELLED.set(false);
        STOP_REQUESTED.set(false);
        activeAppContext = appCtx;
        activeOneShotMode = false;
        activeInAppGigaAm = false;
        LISTENING.set(true);
        final long bindStartMs = SystemClock.uptimeMillis();
        ReikoVoicePillOverlay.showListening(appCtx);

        final Intent bindIntent = ReikoGovorunApiContract.buildBindIntent();
        final ServiceConnection conn = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                if (!LISTENING.get()) {
                    safeUnbind(appCtx, this);
                    return;
                }
                try {
                    IRecognitionService api = IRecognitionService.Stub.asInterface(binder);
                    if (api == null) {
                        stopGovorunDictation("Не удалось подключить AIDL Говоруна", true);
                        return;
                    }
                    activeService = api;
                    int proto = api.getProtocolVersion();
                    try {
                        JSONObject d = new JSONObject().put("proto", proto).put("bind_ms", SystemClock.uptimeMillis() - bindStartMs);
                        ReikoVoiceLogger.logEvent(appCtx, "AIDL", "service_connected", d);
                    } catch (Throwable ignored) {}
                    if (proto != ReikoGovorunApiContract.PROTOCOL_VERSION) {
                        stopGovorunDictation(ReikoGovorunApiContract.formatError(
                                ReikoGovorunApiContract.ERROR_UNSUPPORTED_VERSION, "v" + proto), true);
                        return;
                    }
                    String pkg = appCtx.getPackageName();
                    int auth = api.getAuthorizationStatus(pkg);
                    try {
                        JSONObject d = new JSONObject().put("pkg", pkg).put("auth", auth);
                        ReikoVoiceLogger.logEvent(appCtx, "AIDL", "auth_status", d);
                    } catch (Throwable ignored) {}
                    if (auth != ReikoGovorunApiContract.AUTHORIZATION_GRANTED) {
                        PendingIntent pi = api.createAuthorizationRequest(pkg);
                        ReikoVoiceLogger.log(appCtx, "AIDL", "unauthorized_pi=" + (pi != null));
                        stopGovorunDictation("Требуется разрешение в Говоруне", true);
                        if (pi != null) {
                            launchAuthIntent(context, pi);
                        }
                        return;
                    }
                    int caps = -1;
                    boolean contSupported = false;
                    try { caps = api.getCapabilities(); } catch (Throwable ignored) {}
                    try { contSupported = api.supportsContinuousRecognition(); } catch (Throwable ignored) {}
                    String govVer = getGovorunVersion(appCtx);
                    try {
                        JSONObject d = new JSONObject()
                                .put("gov_ver", govVer)
                                .put("caps", caps)
                                .put("cont", contSupported);
                        ReikoVoiceLogger.logEvent(appCtx, "AIDL", "caps", d);
                    } catch (Throwable ignored) {}
                    startAdaptiveSession(appCtx, api, this, pkg, contSupported);
                } catch (Throwable t) {
                    ReikoVoiceLogger.incErr();
                    ReikoVoiceLogger.log(appCtx, "ERR", "onServiceConnected: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                    stopGovorunDictation("Ошибка старта Говоруна: " + t.getMessage(), true);
                }
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                if (this != activeConnection) {
                    return;
                }
                Runnable wd = activeOneShotWatchdog;
                if (wd != null) {
                    MAIN.removeCallbacks(wd);
                    activeOneShotWatchdog = null;
                }
                boolean wasActive = LISTENING.get() || activeOneShotMode;
                stopGovorunDictation(wasActive ? "Связь с Говоруном прервана" : null, true);
                ReikoVoicePillOverlay.hide();
            }
        };
        activeConnection = conn;
        boolean bound;
        try {
            bound = appCtx.bindService(bindIntent, conn, Context.BIND_AUTO_CREATE);
            if (bound) ReikoVoiceLogger.incBindOk(); else ReikoVoiceLogger.incBindFail();
            try {
                JSONObject d = new JSONObject().put("bound", bound);
                ReikoVoiceLogger.logEvent(appCtx, "BIND", "bindService", d);
            } catch (Throwable ignored) {}
        } catch (Throwable t) {
            bound = false;
            ReikoVoiceLogger.incBindFail();
            ReikoVoiceLogger.incErr();
            ReikoVoiceLogger.log(appCtx, "ERR", "bindService_ex: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        if (!bound) {
            stopGovorunDictation("bindService к Говоруну не удался", true);
        }
    }

    private static void playCueBeep(Context ctx, boolean isStart) {
        if (isStart && SUPPRESS_NEXT_START_CUE.getAndSet(false)) return;
        if (ctx == null || !GboardVoiceSelectorSettings.isBeepEnabled(ctx)) return;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null || am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
            final int tone = isStart ? ToneGenerator.TONE_PROP_BEEP : ToneGenerator.TONE_PROP_ACK;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    ToneGenerator tg = null;
                    try {
                        tg = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 42);
                        tg.startTone(tone, 65);
                        Thread.sleep(90L);
                    } catch (Throwable ignored) {
                    } finally {
                        try { if (tg != null) tg.release(); } catch (Throwable ignored) {}
                    }
                }
            }, "ReikoBeep").start();
        } catch (Throwable ignored) {}
    }

    private static void acquireAudioRoutingAndFocus(Context ctx) {
        if (ctx == null) return;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;

            // Modern communication device selection FIRST so smart 'auto' AudioFocus knows headset vs phone mic
            AudioDeviceInfo chosenHeadset = null;
            if (GboardVoiceSelectorSettings.isHeadsetLeEnabled(ctx) && Build.VERSION.SDK_INT >= 31) {
                List<AudioDeviceInfo> devices = am.getAvailableCommunicationDevices();
                AudioDeviceInfo ble = null;
                AudioDeviceInfo wiredUsb = null;
                AudioDeviceInfo sco = null;
                if (devices != null) {
                    for (AudioDeviceInfo info : devices) {
                        int type = info.getType();
                        if (type == AudioDeviceInfo.TYPE_BLE_HEADSET && ble == null) {
                            ble = info;
                        } else if ((type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_WIRED_HEADSET) && wiredUsb == null) {
                            wiredUsb = info;
                        } else if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && sco == null) {
                            sco = info;
                        }
                    }
                }
                chosenHeadset = ble != null ? ble : (wiredUsb != null ? wiredUsb : sco);
                if (chosenHeadset != null) {
                    try {
                        boolean ok = am.setCommunicationDevice(chosenHeadset);
                        activeCommDeviceSet = ok;
                        ReikoVoiceLogger.logEvent(ctx, "AUDIO", "comm_device_set",
                                new JSONObject().put("type", chosenHeadset.getType()).put("ok", ok));
                    } catch (Throwable commErr) {
                        activeCommDeviceSet = false;
                        try {
                            ReikoVoiceLogger.log(ctx, "AUDIO", "comm_device_err=" + commErr.getClass().getSimpleName() + ": " + commErr.getMessage());
                        } catch (Throwable ignored) {}
                    }
                }
            }

            // Smart AudioFocus (independent try/catch so headset error NEVER skips focus!):
            String focusMode = GboardVoiceSelectorSettings.getAudioFocusMode(ctx);
            if (!GboardVoiceSelectorSettings.AUDIO_FOCUS_NONE.equals(focusMode) && Build.VERSION.SDK_INT >= 26) {
                try {
                    boolean shouldPause = GboardVoiceSelectorSettings.AUDIO_FOCUS_PAUSE.equals(focusMode)
                            || (GboardVoiceSelectorSettings.AUDIO_FOCUS_AUTO.equals(focusMode) && chosenHeadset == null);
                    int gain = shouldPause
                            ? AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                            : AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK;
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build();
                    AudioFocusRequest req = new AudioFocusRequest.Builder(gain)
                            .setAudioAttributes(attrs)
                            .setOnAudioFocusChangeListener(AUDIO_FOCUS_LISTENER, MAIN)
                            .setWillPauseWhenDucked(shouldPause)
                            .setAcceptsDelayedFocusGain(false)
                            .build();
                    int res = am.requestAudioFocus(req);
                    if (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                        activeFocusRequest = req;
                    }
                    ReikoVoiceLogger.logEvent(ctx, "AUDIO", "focus_req",
                            new JSONObject().put("mode", focusMode)
                                    .put("headset", chosenHeadset != null)
                                    .put("pause", shouldPause)
                                    .put("granted", res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED));
                } catch (Throwable focusErr) {
                    try {
                        ReikoVoiceLogger.log(ctx, "AUDIO", "focus_err=" + focusErr.getClass().getSimpleName() + ": " + focusErr.getMessage());
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable t) {
            try { ReikoVoiceLogger.log(ctx, "AUDIO", "routing_err=" + t.getClass().getSimpleName() + ": " + t.getMessage()); } catch (Throwable ignored) {}
        }
    }

    /**
     * [MUST] Always clear communication device and abandon AudioFocus on every exit path.
     */
    private static void releaseAudioRoutingAndFocus(Context ctx) {
        if (ctx == null) ctx = activeAppContext;
        try {
            if (ctx != null) {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    if (Build.VERSION.SDK_INT >= 31 && activeCommDeviceSet) {
                        try {
                            am.clearCommunicationDevice();
                            ReikoVoiceLogger.log(ctx, "AUDIO", "comm_device_cleared");
                        } catch (Throwable ignored) {}
                    }
                    activeCommDeviceSet = false;
                    AudioFocusRequest req = activeFocusRequest;
                    activeFocusRequest = null;
                    if (req != null && Build.VERSION.SDK_INT >= 26) {
                        try { am.abandonAudioFocusRequest(req); } catch (Throwable ignored) {}
                    }
                }
            }
        } catch (Throwable ignored) {
            activeCommDeviceSet = false;
            activeFocusRequest = null;
        }
    }

    private static String filterInterjectionOnly(String text) {
        if (text == null) return "";
        String t = text.trim();
        if (t.isEmpty()) return "";
        String norm = t.toLowerCase(java.util.Locale.ROOT).replaceAll("[.,!?…—–-]", "").trim();
        if ("ohh".equals(norm) || "oh".equals(norm) || "uh".equals(norm) || "um".equals(norm)
                || "hmm".equals(norm) || "mmhmm".equals(norm) || "mhm".equals(norm)
                || "okay".equals(norm) || "ok".equals(norm) || "yes".equals(norm)
                || "угу".equals(norm) || "ага".equals(norm)
                || "аа".equals(norm) || "ээ".equals(norm) || "мм".equals(norm)) {
            return "";
        }
        return t;
    }

    // Lowest-energy 40 ms in the last 640 ms. Carry the remainder exactly once.
    private static int quietBoundary(byte[] pcm) {
        if (pcm.length < 64000) return pcm.length;
        long best = Long.MAX_VALUE;
        int split = pcm.length;
        for (int mid = pcm.length - 5120; mid >= pcm.length - 20480; mid -= 320) {
            long energy = 0;
            for (int j = mid - 640; j < mid + 640; j += 2) {
                int sample = (pcm[j] & 255) | (pcm[j + 1] << 8);
                energy += (long) sample * sample;
            }
            if (energy < best) { best = energy; split = mid; }
        }
        return split;
    }

    private static boolean opensGroup(char last) { return "«„“([{".indexOf(last) >= 0; }

    private static void appendWithSpace(StringBuilder sb, String chunk) {
        if (chunk == null) return;
        String clean = chunk.trim();
        if (clean.isEmpty()) return;
        if (sb.length() > 0 && !opensGroup(sb.charAt(sb.length()-1)) && !startsWithClosingPunct(clean)) {
            sb.append(' ');
        }
        sb.append(clean);
    }

    private static final class AudioSegment {
        final float[] floatSamples;
        final byte[] pcmBytes;
        final boolean isPoison;
        final String reason;
        final long enqueuedAtMs;

        AudioSegment(float[] floatSamples, byte[] pcmBytes, boolean isPoison, String reason) {
            this.floatSamples = floatSamples;
            this.pcmBytes = pcmBytes;
            this.isPoison = isPoison;
            this.reason = reason;
            this.enqueuedAtMs = SystemClock.uptimeMillis();
        }
    }

    private static byte[] floatToPcm16Tail(float[] samples, int maxSamples) {
        int len = Math.min(samples.length, maxSamples);
        int off = samples.length - len;
        byte[] out = new byte[len * 2];
        for (int i = 0; i < len; i++) {
            float v = samples[off + i];
            if (v > 1.0f) v = 1.0f;
            else if (v < -1.0f) v = -1.0f;
            short s = (short) Math.round(v * 32767.0f);
            out[i * 2] = (byte) (s & 0xff);
            out[i * 2 + 1] = (byte) ((s >> 8) & 0xff);
        }
        return out;
    }

    public static boolean isHoldSmartActive() {
        return LISTENING.get() && HOLD_SMART_MODE.get();
    }

    public static boolean isHoldSmartLocked() {
        return LISTENING.get() && HOLD_SMART_MODE.get() && HOLD_SMART_LOCKED.get();
    }

    public static void lockHoldSmartDictation() {
        if (!LISTENING.get() || !HOLD_SMART_MODE.get()) return;
        if (HOLD_SMART_LOCKED.compareAndSet(false, true)) {
            Context ctx = activeAppContext;
            if (ctx != null) {
                ReikoVoiceLogger.log(ctx, "TOGGLE", "hold_smart_locked");
                ReikoFluidCloudController.setHoldLocked(ctx, true);
            }
            ReikoAiFloatingOverlay.setMicPulseOverlayVisible(GboardTrackpadRuntime.getCurrentIme(), true);
        }
    }

    public static void startHoldToTalkSmartDictation(final Context context) {
        if (context == null) return;
        if (LISTENING.get()) return;
        final Context appCtx = context.getApplicationContext();
        boolean recAudioOk = Build.VERSION.SDK_INT < 23
                || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (!recAudioOk) {
            requestRecordAudioPermissionFromMic(context);
            return;
        }
        boolean holdAi = GboardVoiceSelectorSettings.HOLD_BEHAVIOR_AI.equals(
                GboardVoiceSelectorSettings.getLlmHoldBehavior(appCtx))
                && ReikoLocalLlmEngine.isReadyForInference(appCtx);
        IMPROVE_NEXT_COMMIT.set(holdAi);
        HOLD_SMART_MODE.set(true);
        HOLD_SMART_LOCKED.set(false);
        TAP_TOGGLE_MODE.set(false);
        ReikoAiFloatingOverlay.setMicPulseWarningLevel(0);
        ReikoAiFloatingOverlay.setMicPulseOverlayVisible(GboardTrackpadRuntime.getCurrentIme(), true);
        ReikoVoiceLogger.log(appCtx, "TOGGLE", "hold_smart_start");
        // 29.59: Configurable Hold/Lock engine (GigaAM-v4 / Govorun 2 / Hybrid TinyASR->Govorun)
        String holdEngine = GboardVoiceSelectorSettings.getHoldEngine(appCtx);
        if ((GboardVoiceSelectorSettings.HOLD_ENGINE_GOVORUN.equals(holdEngine)
                || GboardVoiceSelectorSettings.HOLD_ENGINE_HYBRID.equals(holdEngine))
                && ReikoGovorunApiContract.isGovorunInstalled(appCtx)) {
            FORCE_HYBRID_NEXT_GOVORUN.set(GboardVoiceSelectorSettings.HOLD_ENGINE_HYBRID.equals(holdEngine));
            startGovorunExternalFromHold(context);
            return;
        }
        FORCE_HYBRID_NEXT_GOVORUN.set(false);
        if (ReikoGigaAmEngine.isRuntimeAvailable() && ReikoGigaAmManager.isModelReady(appCtx)) {
            startInAppGigaAmDictation(context, true);
        } else {
            startInAppTinyAsrDictation(context, true);
        }
    }

    public static void stopHoldToTalkSmartDictation() {
        if (!LISTENING.get() || !HOLD_SMART_MODE.get()) return;
        HOLD_SMART_LOCKED.set(false);
        ReikoAiFloatingOverlay.setMicPulseWarningLevel(0);
        Context ctx = activeAppContext;
        boolean wantHoldAi = IMPROVE_NEXT_COMMIT.get();
        if (ctx != null) {
            ReikoVoiceLogger.log(ctx, "TOGGLE", wantHoldAi ? "hold_smart_release_improve" : "hold_smart_release_plain");
        }
        if (wantHoldAi) {
            stopGovorunDictationAndImprove();
        } else {
            stopGovorunDictation("Распознаю…", false);
        }
    }

    private static int countWords(String text) {
        if (text == null) return 0;
        String t = text.trim();
        if (t.isEmpty()) return 0;
        return t.split("\\s+").length;
    }

    /**
     * 29.47: Deduplicates 1..3 overlapping boundary words produced by 700ms chunk overlap.
     */
    private static void appendWithBoundaryDedup(StringBuilder joined, String nextPart) {
        if (nextPart == null || nextPart.isEmpty()) return;
        if (joined.length() == 0) {
            joined.append(nextPart);
            return;
        }
        String[] prevWords = joined.toString().trim().split("\\s+");
        String[] nextWords = nextPart.trim().split("\\s+");
        int maxOverlap = Math.min(3, Math.min(prevWords.length, nextWords.length));
        int overlap = 0;
        for (int k = maxOverlap; k >= 1; k--) {
            boolean match = true;
            for (int i = 0; i < k; i++) {
                String a = prevWords[prevWords.length - k + i].replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(java.util.Locale.ROOT);
                String b = nextWords[i].replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(java.util.Locale.ROOT);
                if (a.isEmpty() || !a.equals(b)) {
                    match = false;
                    break;
                }
            }
            if (match) {
                overlap = k;
                break;
            }
        }
        if (overlap > 0) {
            if (overlap >= nextWords.length) return;
            StringBuilder tail = new StringBuilder();
            for (int i = overlap; i < nextWords.length; i++) {
                if (tail.length() > 0) tail.append(' ');
                tail.append(nextWords[i]);
            }
            if (tail.length() > 0) {
                joined.append(' ').append(tail);
            }
        } else {
            joined.append(' ').append(nextPart);
        }
    }

    private static String resolveFluidModelLabel(Context ctx, boolean isHoldSmart, boolean usingSilero) {
        String base = usingSilero ? "GigaAM-v4 · VAD" : "GigaAM-v4";
        if (isHoldSmart && ReikoLocalLlmEngine.isReadyForInference(ctx)) return base + " + И✨";
        return base;
    }

    private static void fireLightWarningTick(Context ctx) {
        if (ctx == null) return;
        if (!GboardVoiceSelectorSettings.isDictationVibrationEnabled(ctx)) return;
        try {
            // 35ms PCM micro-mute window so the mic ignores the haptic motor click
            vibMuteUntilUptimeMs = SystemClock.uptimeMillis() + 35L;
            android.os.Vibrator v = null;
            if (Build.VERSION.SDK_INT >= 31) {
                android.os.VibratorManager vm = (android.os.VibratorManager) ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                if (vm != null) v = vm.getDefaultVibrator();
            } else {
                v = (android.os.Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (v != null && v.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(android.os.VibrationEffect.createOneShot(18L, 85));
                } else {
                    v.vibrate(18L);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void startInAppGigaAmDictation(final Context context, final boolean isHoldSmart) {
        final Context appCtx = context.getApplicationContext();
        activeAppContext = appCtx;
        if (!ReikoGigaAmManager.isModelReady(appCtx)) {
            ReikoVoiceLogger.log(appCtx, "GIGAAM", "auto_download_on_mic_tap");
            triggerGigaAmDownload(appCtx, null);
            return;
        }
        if (!ReikoGigaAmEngine.isRuntimeAvailable()) {
            ReikoVoiceLogger.incErr();
            ReikoVoiceLogger.log(appCtx, "ERR", "gigaam_sherpa_missing");
            toast(appCtx, "Не подключён sherpa-onnx в APK — проверь сборку GitHub Actions");
            return;
        }
        final String sessionId = "ga-" + UUID.randomUUID().toString();
        final AtomicBoolean sessionCancelled = new AtomicBoolean(false);
        activeSessionId = sessionId;
        activeInAppGigaAm = true;
        activeOneShotMode = false;
        keyboardHiddenDuringSession = false;
        CANCELLED.set(false);
        STOP_REQUESTED.set(false);
        HOLD_SMART_MODE.set(isHoldSmart);
        vibMuteUntilUptimeMs = 0L;
        LISTENING.set(true);
        playCueBeep(appCtx, true);
        if (isHoldSmart) {
            ReikoVoicePillOverlay.showHoldSmartListening(appCtx, HOLD_SMART_MAX_MS, resolveFluidModelLabel(appCtx, true, true));
        } else {
            ReikoVoicePillOverlay.showListening(appCtx);
        }

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                AudioRecord rec = null;
                NoiseSuppressor ns = null;
                ReikoSileroVad sileroVad = null;
                ByteArrayOutputStream activePcm = new ByteArrayOutputStream(64 * 1024);
                ByteArrayOutputStream fullDebugPcm = new ByteArrayOutputStream(64 * 1024);
                final StringBuilder committedChunks = new StringBuilder();
                final SlidingWindowTextStitcher stitcher = new SlidingWindowTextStitcher();
                final AtomicBoolean rejectedBySv = new AtomicBoolean(false);
                final LinkedBlockingQueue<AudioSegment> decodeQueue = new LinkedBlockingQueue<AudioSegment>();
                final java.util.concurrent.atomic.AtomicInteger pendingFinalDecodes = new java.util.concurrent.atomic.AtomicInteger(0);
                final boolean livePartialEnabled = GboardVoiceSelectorSettings.isLivePartialTextEnabled(appCtx);
                final boolean debugWavOn = ReikoAudioDebugStore.isEnabled(appCtx);

                long totalBytes = 0L;
                double sumSq = 0.0;
                long sampleCount = 0L;
                long startMs = SystemClock.uptimeMillis();
                long silenceStartMs = 0L;
                int speechFrames = 0;
                boolean speechNotified = false;
                Thread decoderThread = null;

                try {
                    // Prewarm GigaAM in parallel while recording so model_loaded never blocks after Stop!
                    ReikoGigaAmEngine.prewarmAsync(appCtx);
                    // Trigger background Silero VAD (~629 KB) download if not yet cached
                    ReikoGigaAmManager.ensureVadDownloadedAsync(appCtx);
                    acquireAudioRoutingAndFocus(appCtx);

                    int minBuf = AudioRecord.getMinBufferSize(
                            16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    // Generous 512 ms ring buffer so CPU bursts never overrun AudioRecord
                    int bufSize = Math.max(minBuf * 4, 16384);
                    String prefSrc = GboardVoiceSelectorSettings.getGigaAmAudioSource(appCtx);
                    int primarySource = GboardVoiceSelectorSettings.AUDIO_SOURCE_MIC.equals(prefSrc)
                            ? MediaRecorder.AudioSource.MIC
                            : MediaRecorder.AudioSource.VOICE_RECOGNITION;
                    int fallbackSource = (primarySource == MediaRecorder.AudioSource.MIC)
                            ? MediaRecorder.AudioSource.VOICE_RECOGNITION
                            : MediaRecorder.AudioSource.MIC;

                    rec = new AudioRecord(primarySource,
                            16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                    int usedSource = primarySource;
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                        rec.release();
                        rec = new AudioRecord(fallbackSource,
                                16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                        usedSource = fallbackSource;
                    }
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                        stopGovorunDictation("Не удалось открыть микрофон (AudioRecord)", true);
                        return;
                    }
                    // 29.2/29.51: Avoid double noise suppression — skip OEM NS when VOICE_RECOGNITION or neural denoiser is active
                    if (usedSource == MediaRecorder.AudioSource.MIC
                            && GboardVoiceSelectorSettings.isNoiseSuppressorEnabled(appCtx)
                            && !ReikoNeuralDenoiser.isActiveAndReady(appCtx)) {
                        try {
                            if (NoiseSuppressor.isAvailable()) {
                                ns = NoiseSuppressor.create(rec.getAudioSessionId());
                                if (ns != null) ns.setEnabled(true);
                            }
                        } catch (Throwable ignored) {}
                    }

                    // Initialize Silero VAD if downloaded (graceful fallback to async RMS pause-splitter)
                    sileroVad = ReikoSileroVad.create(appCtx);
                    final boolean usingSilero = (sileroVad != null);

                    // Async Consumer thread: decodes queued segments in strict FIFO order while AudioRecord keeps reading!
                    decoderThread = new Thread(new Runnable() {
                        @Override
                        public void run() {
                            while (true) {
                                AudioSegment seg;
                                try {
                                    seg = decodeQueue.take();
                                } catch (InterruptedException ie) {
                                    break;
                                }
                                if (seg.isPoison) break;
                                if (CANCELLED.get() || sessionCancelled.get() || !sessionId.equals(activeSessionId)) {
                                    pendingFinalDecodes.decrementAndGet();
                                    continue;
                                }
                                long tDec0 = SystemClock.uptimeMillis();
                                long queueWaitMs = Math.max(0L, tDec0 - seg.enqueuedAtMs);
                                try {
                                    byte[] svSlice;
                                    if (seg.floatSamples != null) {
                                        svSlice = floatToPcm16Tail(seg.floatSamples, 40000); // last 2.5s
                                    } else {
                                        int svOff = Math.max(0, seg.pcmBytes.length - 80000);
                                        svSlice = svOff > 0
                                                ? java.util.Arrays.copyOfRange(seg.pcmBytes, svOff, seg.pcmBytes.length)
                                                : seg.pcmBytes;
                                    }
                                    long tSv0 = SystemClock.uptimeMillis();
                                    ReikoSpeakerVerifier.VerifyResult svRes =
                                            ReikoSpeakerVerifier.verifyPcm16(appCtx, svSlice, svSlice.length);
                                    long svMs = SystemClock.uptimeMillis() - tSv0;
                                    long engineMs = 0L;
                                    long postMs = 0L;
                                    String cutText = "";
                                    if (svRes.passed) {
                                        long tEng0 = SystemClock.uptimeMillis();
                                        if (seg.floatSamples != null) {
                                            cutText = ReikoGigaAmEngine.decodeFloat16k(appCtx, seg.floatSamples, true);
                                        } else {
                                            cutText = ReikoGigaAmEngine.decodePcm16(appCtx, seg.pcmBytes, seg.pcmBytes.length);
                                        }
                                        engineMs = SystemClock.uptimeMillis() - tEng0;
                                        long tPost0 = SystemClock.uptimeMillis();
                                        if (seg.floatSamples == null) cutText = filterInterjectionOnly(cutText);
                                        // 29.54: Defer RuPunct & full post-filter until all chunks are merged
                                        // so BERT never injects false periods/capitals on Silero VAD chunk boundaries.
                                        cutText = cutText == null ? "" : cutText.trim();
                                        postMs = SystemClock.uptimeMillis() - tPost0;
                                        if (!cutText.isEmpty()) {
                                            String snapshot;
                                            synchronized (committedChunks) {
                                                appendWithSpace(committedChunks, cutText);
                                                snapshot = committedChunks.toString();
                                            }
                                            int wordsNow = countWords(snapshot);
                                            if (isHoldSmart) {
                                                ReikoVoicePillOverlay.updateHoldLockWordCount(wordsNow);
                                            }
                                            ReikoFluidCloudController.updateLiveStats(
                                                    appCtx, wordsNow, resolveFluidModelLabel(appCtx, isHoldSmart, usingSilero));
                                        }
                                    } else {
                                        rejectedBySv.set(true);
                                        toast(appCtx, "Чужой голос отклонён (" + String.format(java.util.Locale.US, "%.2f", svRes.score) + ")");
                                    }
                                    stitcher.onFinalChunkCommitted();
                                    long decMs = SystemClock.uptimeMillis() - tDec0;
                                    try {
                                        ReikoVoiceLogger.logEvent(appCtx, "GIGAAM", "ASYNC_CHUNK_DEC",
                                                new JSONObject()
                                                        .put("reason", seg.reason)
                                                        .put("dec_ms", decMs)
                                                        .put("queue_wait_ms", queueWaitMs)
                                                        .put("sv_ms", svMs)
                                                        .put("engine_ms", engineMs)
                                                        .put("post_ms", postMs)
                                                        .put("len", cutText == null ? 0 : cutText.length()));
                                    } catch (Throwable ignored) {}

                                    if (livePartialEnabled && LISTENING.get() && !CANCELLED.get()) {
                                        String fullSoFar;
                                        synchronized (committedChunks) {
                                            fullSoFar = committedChunks.toString();
                                        }
                                        if (!fullSoFar.isEmpty()
                                                && GboardVoiceSelectorSettings.UI_MODE_FIELD.equals(GboardVoiceSelectorSettings.getVoiceUiMode(appCtx))) {
                                            updateInlineComposing(fullSoFar);
                                        }
                                        // 29.5: In cloud teleprompter mode, do NOT overwrite live partial with shorter committedChunks
                                        // (prevents text disappearing & jumping back on every Silero pause cut!).
                                    }
                                } catch (Throwable e) {
                                    try {
                                        ReikoVoiceLogger.log(appCtx, "ERR", "async_chunk: " + e.getClass().getSimpleName() + ": " + e.getMessage());
                                    } catch (Throwable ignored) {}
                                } finally {
                                    pendingFinalDecodes.decrementAndGet();
                                }
                            }
                        }
                    }, "GigaAmChunkDecoder");
                    decoderThread.start();

                    byte[] chunk = new byte[1024]; // 512 samples = 32 ms at 16 kHz (matches Silero VAD window!)
                    rec.startRecording();
                    ReikoVoiceLogger.incAudioStart();
                    try {
                        ReikoVoiceLogger.logEvent(appCtx, "AUDIO", "started",
                                new JSONObject().put("buf", bufSize)
                                        .put("mode", "gigaam_local_async")
                                        .put("audio_src", usedSource == MediaRecorder.AudioSource.MIC ? "MIC" : "VOICE_RECOGNITION")
                                        .put("silero_vad", usingSilero)
                                        .put("ns_enabled", ns != null && ns.getEnabled()));
                    } catch (Throwable ignored) {}

                    // 29.3: Lightly warm LLM GGUF page cache while user speaks (no-op if disabled)
                    ReikoLocalLlmEngine.prewarmPageCacheAsync(appCtx);
                    final float micGainDb = GboardVoiceSelectorSettings.getMicGainDb(appCtx);
                    final float micGainLinear = (float) Math.pow(10.0, micGainDb / 20.0);
                    float hpfPrevX = 0f;
                    float hpfPrevY = 0f;
                    final float hpfAlpha = 0.9695f; // ~80 Hz 1st-order HPF at 16 kHz

                    long lastRmsPushMs = 0L;
                    long lastPartialMs = startMs;
                    int recentPeakRms = 0;
                    boolean sileroCutEmitted = false;
                    boolean vadActive = usingSilero;
                    final AtomicBoolean partialBusy = new AtomicBoolean(false);
                    long sileroSilenceStartMs = 0L;
                    int holdWarnStage = 0; // 0=none, 1=20s warn, 2=8s urgent, 3=3s vib, 4=2s vib, 5=1s vib
                    final boolean holdVibWarnOn = isHoldSmart && GboardVoiceSelectorSettings.isHoldSmartVibrateWarnEnabled(appCtx);
                    final String fluidModelLabel = resolveFluidModelLabel(appCtx, isHoldSmart, usingSilero);

                    while (LISTENING.get() && sessionId.equals(activeSessionId)) {
                        int read = rec.read(chunk, 0, chunk.length);
                        if (read > 0) {
                            long loopNowMs = SystemClock.uptimeMillis();
                            if (isHoldSmart) {
                                long elapsedMs = loopNowMs - startMs;
                                long remainMs = HOLD_SMART_MAX_MS - elapsedMs;
                                if (remainMs <= 20000L && holdWarnStage < 1) {
                                    holdWarnStage = 1;
                                    ReikoVoicePillOverlay.setWarningFlickerLevel(1);
                                    ReikoAiFloatingOverlay.setMicPulseWarningLevel(1);
                                    ReikoFluidCloudController.setWarningRed(appCtx, true);
                                }
                                if (remainMs <= 8000L && holdWarnStage < 2) {
                                    holdWarnStage = 2;
                                    ReikoVoicePillOverlay.setWarningFlickerLevel(2);
                                    ReikoAiFloatingOverlay.setMicPulseWarningLevel(2);
                                }
                                if (holdVibWarnOn && remainMs <= 3000L && holdWarnStage < 3) {
                                    holdWarnStage = 3;
                                    fireLightWarningTick(appCtx);
                                } else if (holdVibWarnOn && remainMs <= 2000L && holdWarnStage < 4) {
                                    holdWarnStage = 4;
                                    fireLightWarningTick(appCtx);
                                } else if (holdVibWarnOn && remainMs <= 1000L && holdWarnStage < 5) {
                                    holdWarnStage = 5;
                                    fireLightWarningTick(appCtx);
                                }
                                if (elapsedMs >= HOLD_SMART_MAX_MS) {
                                    ReikoVoiceLogger.log(appCtx, "HOLD_SMART", "auto_stop_120s");
                                    stopHoldToTalkSmartDictation();
                                    break;
                                }
                            }
                            // 29.15: 35ms PCM micro-mute during warning vibration so mic ignores motor buzz
                            if (loopNowMs < vibMuteUntilUptimeMs) {
                                java.util.Arrays.fill(chunk, 0, read, (byte) 0);
                            }
                            // 29.3: 80 Hz HPF + soft-gain with -1 dBFS limiter (applied when signal exceeds noise floor)
                            double rawSumSq = 0.0;
                            int rawN = read / 2;
                            for (int i = 0; i < rawN; i++) {
                                short sRaw = (short) ((chunk[i * 2] & 0xff) | (chunk[i * 2 + 1] << 8));
                                rawSumSq += (double) sRaw * (double) sRaw;
                            }
                            int rawRms = rawN > 0 ? (int) Math.sqrt(rawSumSq / rawN) : 0;
                            float effectiveGain = 1.0f;
                            if (micGainLinear > 1.05f && rawRms > 45) {
                                float gainAlpha = Math.min(1.0f, (rawRms - 45) / 135.0f);
                                effectiveGain = 1.0f + (micGainLinear - 1.0f) * gainAlpha;
                            }

                            double chunkSumSq = 0.0;
                            int chunkSamples = 0;
                            for (int i = 0; i + 1 < read; i += 2) {
                                short sRaw = (short) ((chunk[i] & 0xff) | (chunk[i + 1] << 8));
                                float x = (float) sRaw;
                                float y = hpfAlpha * (hpfPrevY + x - hpfPrevX);
                                hpfPrevX = x;
                                hpfPrevY = y;
                                float boosted = y * effectiveGain;
                                // 29.10: Smooth tanh soft limiter capped at ~30000 (-0.77 dBFS) to prevent loud short-word clipping
                                if (Math.abs(boosted) > 24000f) {
                                    float sign = boosted < 0f ? -1f : 1f;
                                    float excess = (Math.abs(boosted) - 24000f) / 6000f;
                                    boosted = sign * (24000f + 6000f * (float) Math.tanh(excess));
                                }
                                int clamped = Math.max(-30000, Math.min(30000, Math.round(boosted)));
                                chunk[i] = (byte) (clamped & 0xff);
                                chunk[i + 1] = (byte) ((clamped >> 8) & 0xff);
                                double ds = (double) clamped;
                                sumSq += ds * ds;
                                chunkSumSq += ds * ds;
                                sampleCount++;
                                chunkSamples++;
                            }
                            ReikoNeuralDenoiser.denoisePcm16InPlaceIfEnabled(appCtx, chunk, read);
                            activePcm.write(chunk, 0, read);
                            if (debugWavOn) fullDebugPcm.write(chunk, 0, read);
                            totalBytes += read;
                            long nowMs = SystemClock.uptimeMillis();
                            int chunkRms = chunkSamples > 0 ? (int) Math.sqrt(chunkSumSq / chunkSamples) : 0;
                            if (chunkRms > recentPeakRms) recentPeakRms = chunkRms;

                            // Trigger speech-start collapse strictly on sustained speech RMS
                            if (!speechNotified) {
                                if (chunkRms >= 220) {
                                    speechFrames++;
                                    if (speechFrames >= 3) {
                                        speechNotified = true;
                                        ReikoVoicePillOverlay.notifySpeechStarted();
                                    }
                                } else {
                                    speechFrames = 0;
                                }
                            }

                            if (chunkSamples > 0 && nowMs - lastRmsPushMs >= 32L) {
                                lastRmsPushMs = nowMs;
                                ReikoVoicePillOverlay.updateRms(chunkRms);
                            }

                            if (vadActive) {
                                sileroVad.acceptPcm16(chunk, read);
                                List<float[]> readySegs = sileroVad.drainSegments();
                                if (sileroVad.hasFailed()) {
                                    vadActive = false;
                                    ReikoVoiceLogger.log(appCtx, "GIGAAM", "vad_error_rms_fallback");
                                } else if (!readySegs.isEmpty()) {
                                    boolean firstCut = !sileroCutEmitted;
                                    sileroCutEmitted = true;
                                    byte[] rawSoFar = firstCut ? activePcm.toByteArray() : null;
                                    boolean rescuedQuietStart = false;
                                    if (firstCut && rawSoFar != null && rawSoFar.length >= 48000 && readySegs.size() == 1) {
                                        int rawSamples = rawSoFar.length / 2;
                                        int vadSamples = readySegs.get(0) != null ? readySegs.get(0).length : 0;
                                        // 29.5: Quiet-start guard — if Silero missed >= 45% of the opening speech, decode full rawSoFar!
                                        if (vadSamples < (int) (rawSamples * 0.55f) && rawSoFar.length <= 576000) {
                                            pendingFinalDecodes.incrementAndGet();
                                            decodeQueue.offer(new AudioSegment(null, rawSoFar, false, "quiet_start_rescue"));
                                            rescuedQuietStart = true;
                                        }
                                    }
                                    if (!rescuedQuietStart) {
                                        // 29.54: Apply 450 ms pre-roll from raw activePcm for segments 2+ (prevents clipped initial consonants like 'сборку -> горку')
                                        byte[] rawForPreRoll = !firstCut ? activePcm.toByteArray() : null;
                                        for (int si = 0; si < readySegs.size(); si++) {
                                            float[] segSamples = readySegs.get(si);
                                            if (si == 0 && rawForPreRoll != null && segSamples != null) {
                                                int rawSampleCount = rawForPreRoll.length / 2;
                                                int leadSamples = rawSampleCount - segSamples.length;
                                                if (leadSamples > 1600 && rawSampleCount <= 480000) {
                                                    int preRollSamples = Math.min(7200, leadSamples); // up to 450 ms @ 16 kHz
                                                    int startSample = leadSamples - preRollSamples;
                                                    float[] padded = new float[preRollSamples + segSamples.length];
                                                    for (int k = 0; k < preRollSamples; k++) {
                                                        int bi = (startSample + k) * 2;
                                                        short sv = (short) ((rawForPreRoll[bi] & 0xff) | (rawForPreRoll[bi + 1] << 8));
                                                        padded[k] = sv / 32768.0f;
                                                    }
                                                    System.arraycopy(segSamples, 0, padded, preRollSamples, segSamples.length);
                                                    segSamples = padded;
                                                }
                                            }
                                            pendingFinalDecodes.incrementAndGet();
                                            decodeQueue.offer(new AudioSegment(segSamples, null, false, "silero_vad"));
                                        }
                                    }
                                    activePcm.reset();
                                    sileroSilenceStartMs = 0L;
                                    stitcher.onSegmentCut();
                                }
                                if (!sileroVad.isSpeechDetected() && chunkRms < 140) {
                                    if (sileroSilenceStartMs == 0L) sileroSilenceStartMs = nowMs;
                                } else {
                                    sileroSilenceStartMs = 0L;
                                }
                            }
                            if (!vadActive) {
                                if (chunkRms < 140) {
                                    if (silenceStartMs == 0L) silenceStartMs = nowMs;
                                } else {
                                    silenceStartMs = 0L;
                                }
                                long chunkDurMs = activePcm.size() / 32L;
                                long silenceDurMs = silenceStartMs > 0L ? (nowMs - silenceStartMs) : 0L;
                                boolean shouldCut = (chunkDurMs >= 4000L && silenceDurMs >= 400L) || (chunkDurMs >= 10000L);
                                if (shouldCut && activePcm.size() >= 19200) {
                                    byte[] block = activePcm.toByteArray();
                                    int end = silenceDurMs >= 160L ? block.length : quietBoundary(block);
                                    byte[] cutBytes = end == block.length ? block : java.util.Arrays.copyOf(block, end);
                                    activePcm.reset();
                                    activePcm.write(block, end, block.length - end);
                                    silenceStartMs = 0L;
                                    stitcher.onSegmentCut();
                                    pendingFinalDecodes.incrementAndGet(); decodeQueue.offer(new AudioSegment(null, cutBytes, false, silenceDurMs >= 160L ? "rms_pause" : "rms_valley"));
                                    try {
                                        ReikoVoiceLogger.logEvent(appCtx, "GIGAAM", "VAD_CUT",
                                                new JSONObject().put("chunk_ms", chunkDurMs).put("silence_ms", silenceDurMs).put("bytes", cutBytes.length));
                                    } catch (Throwable ignored) {}
                                }
                            }

                            // 29.15: Sliding-window stitched partial + silence-gate (350 ms) to eliminate DECODE_LOCK starvation
                            boolean speechActiveForPartial = vadActive
                                    ? (sileroVad.isSpeechDetected() || recentPeakRms >= 140)
                                    : (recentPeakRms >= 140);
                            long curSilMs = vadActive
                                    ? (sileroSilenceStartMs > 0L ? (nowMs - sileroSilenceStartMs) : 0L)
                                    : (silenceStartMs > 0L ? (nowMs - silenceStartMs) : 0L);
                            boolean silenceGateBlocked = curSilMs >= 250L;
                            if (livePartialEnabled
                                    && !isHoldSmart
                                    && !STOP_REQUESTED.get()
                                    && decodeQueue.isEmpty()
                                    && pendingFinalDecodes.get() == 0
                                    && !ReikoGigaAmEngine.isDecodeBusy()
                                    && activePcm.size() >= 12800
                                    && speechActiveForPartial
                                    && !silenceGateBlocked
                                    && nowMs - lastPartialMs >= 620L
                                    && partialBusy.compareAndSet(false, true)) {
                                lastPartialMs = nowMs;
                                recentPeakRms = 0;
                                byte[] rawTail = activePcm.toByteArray();
                                final boolean longRun = (nowMs - startMs) >= 35000L;
                                final int maxPartialBytes = longRun ? 96000 : 128000;
                                final byte[] tailSnap = rawTail.length > maxPartialBytes
                                        ? java.util.Arrays.copyOfRange(rawTail, rawTail.length - maxPartialBytes, rawTail.length)
                                        : rawTail;
                                final String partialSession = sessionId;
                                final int capturedEpoch = stitcher.getSegmentEpoch();
                                PARTIAL_EXEC.execute(new Runnable() {
                                    @Override
                                    public void run() {
                                        String droppedReason = null;
                                        try {
                                            if (STOP_REQUESTED.get() || !LISTENING.get() || !partialSession.equals(activeSessionId)) {
                                                droppedReason = "stop_or_session_changed";
                                                return;
                                            }
                                            if (pendingFinalDecodes.get() > 0) {
                                                droppedReason = "pending_final";
                                                return;
                                            }
                                            if (ReikoGigaAmEngine.isDecodeBusy()) {
                                                droppedReason = "decode_busy";
                                                return;
                                            }
                                            String partialTail = ReikoGigaAmEngine.decodePartialPcm16(appCtx, tailSnap, tailSnap.length);
                                            partialTail = filterInterjectionOnly(partialTail);
                                            partialTail = ReikoTextCorrector.applyPostFilter(appCtx, partialTail);
                                            if (STOP_REQUESTED.get() || !LISTENING.get() || !partialSession.equals(activeSessionId)) {
                                                droppedReason = "stop_or_session_changed";
                                                return;
                                            }
                                            if (!partialTail.isEmpty()) {
                                                String stitched = stitcher.updatePartial(partialTail, capturedEpoch);
                                                if (capturedEpoch != stitcher.getSegmentEpoch() || pendingFinalDecodes.get() != 0) {
                                                    droppedReason = "stale_epoch";
                                                    return;
                                                }
                                                String prefix;
                                                synchronized (committedChunks) {
                                                    prefix = committedChunks.toString();
                                                }
                                                StringBuilder preview = new StringBuilder(prefix);
                                                appendWithSpace(preview, stitched);
                                                String combined = preview.toString();
                                                ReikoVoicePillOverlay.updatePartialText(combined);
                                                ReikoFluidCloudController.updateLiveStats(appCtx, countWords(combined), fluidModelLabel);
                                                try {
                                                    ReikoVoiceLogger.logEvent(appCtx, "GIGAAM", "PARTIAL_UI",
                                                            new JSONObject()
                                                                    .put("stitch_mode", stitcher.getLastStitchMode())
                                                                    .put("bridge_active", stitcher.isBridgeActive())
                                                                    .put("rendered_len", combined.length())
                                                                    .put("window_bytes", tailSnap.length));
                                                } catch (Throwable ignored) {}
                                            }
                                        } catch (Throwable ignored) {
                                        } finally {
                                            if (droppedReason != null) {
                                                try {
                                                    ReikoVoiceLogger.logEvent(appCtx, "GIGAAM", "PARTIAL_SKIP",
                                                            new JSONObject().put("dropped_reason", droppedReason));
                                                } catch (Throwable ignored) {}
                                            }
                                            partialBusy.set(false);
                                        }
                                    }
                                });
                            }
                        } else if (read < 0) {
                            break;
                        }
                    }

                    // Release audio hardware immediately on stop
                    try { if (ns != null) { ns.release(); ns = null; } } catch (Throwable ignored) {}
                    try { rec.stop(); rec.release(); rec = null; } catch (Throwable ignored) {}

                    int rms = sampleCount > 0L ? (int) Math.sqrt(sumSq / sampleCount) : 0;
                    long durMs = SystemClock.uptimeMillis() - startMs;
                    try {
                        ReikoVoiceLogger.logEvent(appCtx, "AUDIO", "finished",
                                new JSONObject().put("bytes", totalBytes).put("rms", rms)
                                        .put("dur_ms", durMs).put("mode", "gigaam_local_async")
                                        .put("silero_vad", usingSilero)
                                        .put("sys", ReikoVoiceLogger.sampleSystemMetrics(appCtx, false)));
                    } catch (Throwable ignored) {}

                    if (CANCELLED.get() || sessionCancelled.get() || !sessionId.equals(activeSessionId)) {
                        sessionCancelled.set(true);
                        decodeQueue.clear();
                        decodeQueue.offer(new AudioSegment(null, null, true, "cancel"));
                        try { decoderThread.join(2000L); } catch (Throwable ignored) {}
                        clearInlineComposing();
                        if (debugWavOn) {
                            byte[] rawCancel = fullDebugPcm.toByteArray();
                            ReikoAudioDebugStore.saveSample(appCtx, rawCancel, rawCancel.length, durMs, rms, "", true);
                        }
                        ReikoVoiceLogger.log(appCtx, "GIGAAM", "cancelled_skip_decode");
                    } else if (totalBytes >= 3200L) {
                        playCueBeep(appCtx, false);
                        ReikoVoicePillOverlay.showDecoding(appCtx);

                        // 29.4: For short/medium utterances with no mid-speech Silero cut, decode the clean whole activePcm
                        // directly so Silero VAD can never clip opening words ("Раз, два, три...").
                        byte[] tailRaw = activePcm.toByteArray();
                        if (!sileroCutEmitted && tailRaw.length >= 3200 && tailRaw.length <= 576000) {
                            pendingFinalDecodes.incrementAndGet();
                            decodeQueue.offer(new AudioSegment(null, tailRaw, false, "whole_pcm"));
                        } else if (vadActive) {
                            List<float[]> tailSegs = sileroVad.flushAndDrain();
                            if (sileroVad.hasFailed() && tailRaw.length >= 3200) {
                                tailSegs.clear();
                                pendingFinalDecodes.incrementAndGet();
                                decodeQueue.offer(new AudioSegment(null, tailRaw, false, "vad_flush_recovery"));
                            } else if (!tailSegs.isEmpty()) {
                                for (float[] segSamples : tailSegs) {
                                    pendingFinalDecodes.incrementAndGet();
                                    decodeQueue.offer(new AudioSegment(segSamples, null, false, "silero_flush"));
                                }
                            } else if (tailRaw.length >= 6400) {
                                // 29.21: Fast RMS check skips pure-silence tails in 0ms instead of a 2s idle decode.
                                long tSumSq = 0L;
                                int tSamples = tailRaw.length / 2;
                                for (int bi = 0; bi + 1 < tailRaw.length; bi += 2) {
                                    short sv = (short) ((tailRaw[bi] & 0xFF) | (tailRaw[bi + 1] << 8));
                                    tSumSq += (long) sv * (long) sv;
                                }
                                int tRms = tSamples > 0 ? (int) Math.sqrt((double) tSumSq / tSamples) : 0;
                                int tailRmsGate = Math.max(160, Math.min(300, (int) (110f * micGainLinear)));
                                if (tRms >= tailRmsGate) {
                                    pendingFinalDecodes.incrementAndGet();
                                    decodeQueue.offer(new AudioSegment(null, tailRaw, false, "vad_tail_rescue"));
                                }
                            }
                        } else if (tailRaw.length >= 3200) {
                            pendingFinalDecodes.incrementAndGet(); decodeQueue.offer(new AudioSegment(null, tailRaw, false, "rms_tail"));
                        }
                        decodeQueue.offer(new AudioSegment(null, null, true, "eof"));
                        try {
                            long deadline = SystemClock.uptimeMillis() + Math.min(90000L,
                                    15000L + 4500L * pendingFinalDecodes.get());
                            while (decoderThread.isAlive() && !sessionCancelled.get()
                                    && !CANCELLED.get() && sessionId.equals(activeSessionId)
                                    && SystemClock.uptimeMillis() < deadline) {
                                decoderThread.join(250L);
                            }
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                        if (decoderThread.isAlive() && sessionId.equals(activeSessionId)
                                && !CANCELLED.get() && !sessionCancelled.get()) {
                            sessionCancelled.set(true);
                            decodeQueue.clear();
                            decodeQueue.offer(new AudioSegment(null, null, true, "timeout"));
                            String draft;
                            synchronized (committedChunks) { draft = committedChunks.toString().trim(); }
                            if (!draft.isEmpty()) ReikoVoiceDraftStore.addDraft(appCtx, draft);
                            toast(appCtx, draft.isEmpty() ? "Время распознавания истекло" :
                                    "Время распознавания истекло. Часть текста сохранена в черновиках");
                            return;
                        }

                        String finalText;
                        synchronized (committedChunks) {
                            finalText = committedChunks.toString().trim();
                        }
                        // 29.54: Run stutter-dedup + RuPunct + dictionary ONCE on the complete merged utterance
                        if (!finalText.isEmpty()) {
                            finalText = ReikoTextCorrector.collapseStutters(finalText);
                            if (GboardVoiceSelectorSettings.isRuPunctEnabled(appCtx)
                                    && ReikoRuPunctManager.isModelReady(appCtx)) {
                                finalText = ReikoRuPunctEngine.restore(appCtx, finalText);
                            }
                            if (GboardVoiceSelectorSettings.isPostFilterEnabled(appCtx)) {
                                finalText = ReikoTextCorrector.applyPostFilter(appCtx, finalText);
                            }
                        }
                        if (debugWavOn) {
                            byte[] dbgRaw = fullDebugPcm.toByteArray();
                            ReikoAudioDebugStore.saveSample(appCtx, dbgRaw, dbgRaw.length, durMs, rms, finalText, CANCELLED.get());
                        }
                        if (CANCELLED.get() || sessionCancelled.get() || !sessionId.equals(activeSessionId)) {
                            if (!CANCELLED.get() && !sessionCancelled.get() && !finalText.isEmpty()) {
                                ReikoVoiceDraftStore.addDraft(appCtx, finalText);
                            }
                            ReikoVoiceLogger.log(appCtx, "GIGAAM", "cancelled_skip_commit");
                        } else if (!finalText.isEmpty()) {
                            ReikoVoiceLogger.incFinalResult();
                            commitTextOrToast(appCtx, finalText);
                        } else if (!rejectedBySv.get() && rms >= 300) {
                            String fallbackPartial = ReikoVoicePillOverlay.getLastPartialText();
                            if (fallbackPartial != null) {
                                fallbackPartial = fallbackPartial.replace("✦", "").trim();
                            }
                            if (fallbackPartial != null && fallbackPartial.length() >= 3) {
                                ReikoVoiceLogger.log(appCtx, "GIGAAM", "empty_final_fallback_partial len=" + fallbackPartial.length());
                                ReikoVoiceLogger.incFinalResult();
                                commitTextOrToast(appCtx, fallbackPartial);
                            } else {
                                toast(appCtx, "Речь не распознана (помехи/фон)");
                            }
                        }
                    } else {
                        decodeQueue.offer(new AudioSegment(null, null, true, "short"));
                        try { decoderThread.join(2000L); } catch (Throwable ignored) {}
                    }
                } catch (Throwable err) {
                    ReikoVoiceLogger.incErr();
                    ReikoVoiceLogger.log(appCtx, "ERR", "gigaam: " + err.getClass().getSimpleName() + ": " + err.getMessage());
                    toast(appCtx, "Ошибка GigaAM-v4: " + err.getMessage());
                } finally {
                    if (decoderThread != null && decoderThread.isAlive()) {
                        decodeQueue.offer(new AudioSegment(null, null, true, "finally"));
                        try { decoderThread.join(1500L); } catch (Throwable ignored) {}
                    }
                    // 29.33: Prevent RAM leak when Hold-to-Talk/tap is cancelled before any decode finishes
                    try {
                        if (ReikoGigaAmEngine.isLoaded()) {
                            ReikoGigaAmEngine.scheduleIdleUnload(appCtx);
                        }
                    } catch (Throwable ignored) {}
                    try { if (sileroVad != null) sileroVad.release(); } catch (Throwable ignored) {}
                    try { if (ns != null) ns.release(); } catch (Throwable ignored) {}
                    try { if (rec != null) { rec.stop(); rec.release(); } } catch (Throwable ignored) {}
                    if (sessionId.equals(activeSessionId)) {
                        releaseAudioRoutingAndFocus(appCtx);
                        clearInlineComposing();
                        activeInAppGigaAm = false;
                        activeSessionId = null;
                        CANCELLED.set(false);
                        LISTENING.set(false);
                        ReikoVoicePillOverlay.hide();
                    } else if (activeSessionId == null) {
                        // immediateCancel already cleared activeSessionId; still release audio focus & BT routing!
                        releaseAudioRoutingAndFocus(appCtx);
                    }
                }
            }
        }, "GigaAmLocalAudio");
        audioThread = t;
        t.start();
    }

    private static String getGovorunVersion(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ReikoGovorunApiContract.GOVORUN_PACKAGE, 0);
            long code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            return (pi.versionName != null ? pi.versionName : "?") + " (" + code + ")";
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private static boolean startsWithClosingPunct(String s) {
        if (s == null || s.isEmpty()) return false;
        char c = s.charAt(0);
        return c == '.' || c == ',' || c == '!' || c == '?' || c == ':' || c == ';' || c == ')' || c == ']' || c == '}' || c == '”' || c == '…' || c == '\u00BB';
    }

    private static void updateInlineComposing(final String partial) {
        if (partial == null || partial.trim().isEmpty()) return;
        final String trimmed = partial.trim();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!LISTENING.get() || CANCELLED.get()) return;
                InputConnection ic = GboardTrackpadRuntime.getCurrentInputConnection();
                if (ic == null) return;
                try {
                    String prefix = "";
                    if (INLINE_COMPOSING.get()) {
                        ic.setComposingText("", 1);
                    }
                    CharSequence before = ic.getTextBeforeCursor(4, 0);
                    if (before != null && before.length() > 0) {
                        char last = before.charAt(before.length() - 1);
                        if (!Character.isWhitespace(last) && !opensGroup(last) && !startsWithClosingPunct(trimmed)) {
                            prefix = " ";
                        }
                    }
                    ic.setComposingText(prefix + trimmed, 1);
                    INLINE_COMPOSING.set(true);
                } catch (Throwable ignored) {}
            }
        });
    }

    private static void clearInlineComposing() {
        if (!INLINE_COMPOSING.getAndSet(false)) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                InputConnection ic = GboardTrackpadRuntime.getCurrentInputConnection();
                if (ic == null) return;
                try {
                    ic.setComposingText("", 1);
                    ic.finishComposingText();
                } catch (Throwable ignored) {}
            }
        });
    }

    private static void commitTextOrToast(final Context appCtx, final String text) {
        if (text == null || text.trim().isEmpty()) {
            IMPROVE_NEXT_COMMIT.set(false);
            ReikoAiFloatingOverlay.removeStatusPillOnly();
            return;
        }
        final boolean shouldImprove = IMPROVE_NEXT_COMMIT.getAndSet(false);
        final String prefStyle = GboardVoiceSelectorSettings.getLlmDefaultStyle(appCtx);
        final int defaultStyleMode = GboardVoiceSelectorSettings.LLM_STYLE_LIGHT.equals(prefStyle)
                ? ReikoTextCorrector.MODE_LIGHT
                : (GboardVoiceSelectorSettings.LLM_STYLE_SHORTER.equals(prefStyle)
                        ? ReikoTextCorrector.MODE_SHORTER
                        : ReikoTextCorrector.MODE_SMOOTH);
        final int swipeMode = shouldImprove ? defaultStyleMode : ReikoAiFloatingOverlay.getSwipeUpDefaultMode(appCtx);
        final String origTrimmed = text.trim();
        final String rawTrimmed = ReikoTextCorrector.applyPunctuationMode(appCtx, origTrimmed);
        final boolean backupOnHideBefore = keyboardHiddenDuringSession;
        final InputConnection expectedIc = GboardTrackpadRuntime.getCurrentInputConnection();
        final boolean llmEnabled = GboardVoiceSelectorSettings.isLocalLlmEnabled(appCtx);
        final boolean autoImproveByLen = llmEnabled
                && GboardVoiceSelectorSettings.isLlmAutoImproveEnabled(appCtx)
                && origTrimmed.length() >= 60 && origTrimmed.length() <= 10000;
        final boolean wantImprove = shouldImprove || autoImproveByLen;
        final boolean autoSelfCorrect = llmEnabled
                && (shouldImprove || GboardVoiceSelectorSettings.isLlmAutoSelfCorrectEnabled(appCtx) || autoImproveByLen)
                && ReikoLocalLlmEngine.isReadyForInference(appCtx)
                && (wantImprove || ReikoLocalLlmEngine.hasSelfCorrectionTrigger(origTrimmed));
        if (autoSelfCorrect) {
            final int llmMode = wantImprove ? defaultStyleMode : ReikoTextCorrector.MODE_FIX;
            ReikoAiFloatingOverlay.showProcessingStatus(GboardTrackpadRuntime.getCurrentIme(), llmMode);
            ReikoLocalLlmEngine.rewriteAsync(appCtx, origTrimmed, llmMode, new ReikoLocalLlmEngine.RewriteCallback() {
                @Override
                public void onResult(String rewritten, boolean usedLlm, long elapsedMs) {
                    ReikoAiFloatingOverlay.removeStatusPillOnly();
                    String out = (rewritten != null && !rewritten.trim().isEmpty()) ? rewritten.trim() : rawTrimmed;
                    out = ReikoTextCorrector.applyPunctuationMode(appCtx, out);
                    boolean liveBackupOnHide = backupOnHideBefore || keyboardHiddenDuringSession;
                    InputConnection nowIc = GboardTrackpadRuntime.getCurrentInputConnection();
                    if (expectedIc != null && nowIc != expectedIc) {
                        copyMissedTextToClipboard(appCtx, out);
                        ReikoVoicePillOverlay.haptic(appCtx, ReikoVoicePillOverlay.HAPTIC_DONE);
                        return;
                    }
                    commitFinalTextToIc(appCtx, rawTrimmed, out, usedLlm || wantImprove, llmMode, liveBackupOnHide);
                }
            });
            return;
        }
        final String trimmed = ReikoTextCorrector.applyPunctuationMode(appCtx,
                wantImprove ? ReikoTextCorrector.correct(origTrimmed, defaultStyleMode) : rawTrimmed);
        commitFinalTextToIc(appCtx, rawTrimmed, trimmed, wantImprove, defaultStyleMode, backupOnHideBefore);
    }

    private static void commitFinalTextToIc(
            final Context appCtx,
            final String rawTrimmed,
            final String trimmed,
            final boolean shouldImprove,
            final int swipeMode,
            final boolean backupOnHide) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                ReikoVoicePillOverlay.haptic(appCtx, ReikoVoicePillOverlay.HAPTIC_DONE);
                InputConnection ic = GboardTrackpadRuntime.getCurrentInputConnection();
                if (ic != null) {
                    if (INLINE_COMPOSING.getAndSet(false)) {
                        try { ic.setComposingText("", 1); } catch (Throwable ignored) {}
                    }
                    String prefix = "";
                    try {
                        CharSequence before = ic.getTextBeforeCursor(4, 0);
                        if (before != null && before.length() > 0) {
                            char last = before.charAt(before.length() - 1);
                            if (!Character.isWhitespace(last) && !opensGroup(last) && !startsWithClosingPunct(trimmed)) {
                                prefix = " ";
                            }
                        }
                    } catch (Throwable ignored) {}
                    if (GboardVoiceSelectorSettings.isKeepLastVoiceInRam(appCtx)) {
                        lastCommittedVoiceText = trimmed;
                    }
                    String finalOut = trimmed;
                    String markMode = GboardVoiceSelectorSettings.getVoiceTextMarkMode(appCtx);
                    if (GboardVoiceSelectorSettings.VOICE_MARK_SHORT.equals(markMode)) {
                        // 29.22: Prepend 🎙 strictly once at the start of a genuinely empty field (fail-closed on null IPC).
                        boolean needMicMark = false;
                        try {
                            CharSequence prevCtx = ic.getTextBeforeCursor(200, 0);
                            CharSequence nextCtx = ic.getTextAfterCursor(32, 0);
                            if (prevCtx != null && prevCtx.toString().trim().isEmpty()) {
                                boolean afterEmpty = (nextCtx == null || nextCtx.toString().trim().isEmpty());
                                if (afterEmpty) {
                                    needMicMark = true;
                                }
                            }
                        } catch (Throwable ignored) {}
                        if (needMicMark) {
                            finalOut = "🎙 " + trimmed;
                        }
                    } else if (GboardVoiceSelectorSettings.VOICE_MARK_DETAILED.equals(markMode)) {
                        String engLabel = GboardVoiceSelectorSettings.ENGINE_TINYASR.equals(
                                GboardVoiceSelectorSettings.getActiveEngine(appCtx)) ? "TinyASR" : "GigaAM-v4";
                        finalOut = trimmed + "\n[🎙 Рэйко • " + engLabel + "]";
                    }
                    boolean committed = false;
                    try {
                        committed = ic.commitText(prefix + finalOut, 1);
                    } catch (Throwable ignored) {
                        committed = false;
                    }
                    if (!committed) {
                        ReikoVoiceDraftStore.addDraft(appCtx, trimmed);
                        boolean copied = copyMissedTextToClipboard(appCtx, trimmed);
                        try {
                            ReikoVoiceLogger.logEvent(appCtx, "DRAFT", "saved_commit_false",
                                    new JSONObject().put("len", trimmed.length()).put("clip", copied));
                        } catch (Throwable ignored) {}
                        toast(appCtx, copied
                                ? "Не успела в поле — скопировала в буфер и черновики"
                                : "Не успела в поле — сохранила в черновики голоса");
                    } else {
                        if (shouldImprove) {
                            ReikoAiFloatingOverlay.showUndoAfterVoiceImprove(
                                    GboardTrackpadRuntime.getCurrentIme(), rawTrimmed, trimmed, swipeMode);
                        }
                        if (backupOnHide) {
                            final String clipMode = GboardVoiceSelectorSettings.getClipboardBackupMode(appCtx);
                            if (GboardVoiceSelectorSettings.CLIP_BACKUP_ALWAYS_ON_HIDE.equals(clipMode)) {
                                ReikoVoiceDraftStore.addDraft(appCtx, trimmed);
                                boolean copied = copyMissedTextToClipboard(appCtx, trimmed);
                                try {
                                    ReikoVoiceLogger.logEvent(appCtx, "DRAFT", "saved_after_kb_hidden",
                                            new JSONObject().put("len", trimmed.length()).put("clip", copied).put("mode", clipMode));
                                } catch (Throwable ignored) {}
                            } else if (GboardVoiceSelectorSettings.CLIP_BACKUP_DRAFTS_ONLY.equals(clipMode)) {
                                ReikoVoiceDraftStore.addDraft(appCtx, trimmed);
                                try {
                                    ReikoVoiceLogger.logEvent(appCtx, "DRAFT", "saved_after_kb_hidden",
                                            new JSONObject().put("len", trimmed.length()).put("clip", false).put("mode", clipMode));
                                } catch (Throwable ignored) {}
                            } else {
                                // 29.62: Verify commit actually landed before touching clipboard (skip password fields).
                                boolean verified = true;
                                try {
                                    String tailNeedle = finalOut.length() > 16
                                            ? finalOut.substring(finalOut.length() - 16) : finalOut;
                                    CharSequence after = ic.getTextBeforeCursor(Math.min(finalOut.length() + 8, 80), 0);
                                    if (after != null && after.length() > 0 && !after.toString().contains(tailNeedle)) {
                                        verified = false;
                                    }
                                } catch (Throwable ignored) {}
                                if (!verified) {
                                    ReikoVoiceDraftStore.addDraft(appCtx, trimmed);
                                    boolean copied = copyMissedTextToClipboard(appCtx, trimmed);
                                    try {
                                        ReikoVoiceLogger.logEvent(appCtx, "DRAFT", "saved_verify_mismatch",
                                                new JSONObject().put("len", trimmed.length()).put("clip", copied).put("mode", clipMode));
                                    } catch (Throwable ignored) {}
                                } else {
                                    try {
                                        ReikoVoiceLogger.logEvent(appCtx, "DRAFT", "clip_skipped_verified",
                                                new JSONObject().put("len", trimmed.length()).put("clip", false).put("mode", clipMode));
                                    } catch (Throwable ignored) {}
                                }
                            }
                        }
                    }
                } else {
                    ReikoVoiceDraftStore.addDraft(appCtx, trimmed);
                    boolean copied = copyMissedTextToClipboard(appCtx, trimmed);
                    try {
                        ReikoVoiceLogger.logEvent(appCtx, "DRAFT", "saved_no_ic",
                                new JSONObject().put("len", trimmed.length()).put("clip", copied));
                    } catch (Throwable ignored) {}
                    toast(appCtx, copied
                            ? "Не успела в поле — скопировала в буфер и черновики"
                            : "Не успела в поле — сохранила в черновики голоса");
                }
            }
        });
    }

    private static boolean copyMissedTextToClipboard(Context appCtx, String text) {
        if (appCtx == null || text == null || text.isEmpty()) return false;
        try {
            if (!GboardVoiceSelectorSettings.isAutoCopyMissedToClipboard(appCtx)) {
                try {
                    ReikoVoiceLogger.logEvent(appCtx, "CLIP", "copy_skipped",
                            new JSONObject().put("reason", "pref_off").put("len", text.length()));
                } catch (Throwable ignored2) {}
                return false;
            }
            ClipboardManager cm = (ClipboardManager) appCtx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                try {
                    ReikoVoiceLogger.logEvent(appCtx, "CLIP", "copy_failed",
                            new JSONObject().put("reason", "cm_null").put("len", text.length()));
                } catch (Throwable ignored2) {}
                return false;
            }
            cm.setPrimaryClip(ClipData.newPlainText("Рэйко (голос)", text));
            return true;
        } catch (Throwable t) {
            try {
                ReikoVoiceLogger.logEvent(appCtx, "CLIP", "copy_failed",
                        new JSONObject().put("reason", t.getClass().getSimpleName())
                                .put("msg", String.valueOf(t.getMessage()))
                                .put("len", text.length()));
            } catch (Throwable ignored2) {}
            return false;
        }
    }

    private static void startAdaptiveSession(
            final Context appCtx,
            final IRecognitionService api,
            final ServiceConnection conn,
            final String pkg,
            final boolean tryContinuous) throws Exception {
        final String sessionId = "pb-" + UUID.randomUUID().toString();
        activeSessionId = sessionId;
        activeSessionEngineTag = "govorun";
        resetGovorunBuffer();
        final String govMode = FORCE_HYBRID_NEXT_GOVORUN.getAndSet(false)
                ? GboardVoiceSelectorSettings.GOVORUN_PREVIEW_HYBRID
                : GboardVoiceSelectorSettings.getGovorunPreviewMode(appCtx);
        final boolean isDirectGov = GboardVoiceSelectorSettings.GOVORUN_PREVIEW_DIRECT.equals(govMode);
        // 29.68 P0 fix: Strictly respect PREF_LIVE_PARTIAL_TEXT so disabled live preview never runs TinyASR.
        final boolean wantTinyPreview = GboardVoiceSelectorSettings.GOVORUN_PREVIEW_HYBRID.equals(govMode)
                && GboardVoiceSelectorSettings.isLivePartialTextEnabled(appCtx)
                && ReikoTinyAsrEngine.isNativeAvailable()
                && ReikoTinyAsrManager.isModelReady(appCtx);

        ParcelFileDescriptor readEndLocal = null;
        ParcelFileDescriptor writeEndLocal = null;
        boolean continuousStarted = false;

        if (tryContinuous) {
            final IContinuousRecognitionCallback.Stub cb = new IContinuousRecognitionCallback.Stub() {
                @Override public void onReady(String sid) {
                    ReikoVoiceLogger.log(appCtx, "CB", "onReady");
                }
                @Override public void onSpeechStateChanged(String sid, boolean active) {
                    try {
                        ReikoVoiceLogger.logEvent(appCtx, "CB", "speech", new JSONObject().put("active", active));
                    } catch (Throwable ignored) {}
                }
                @Override
                public void onFinalResult(String sid, long sequence, final String text) {
                    ReikoVoiceLogger.incFinalResult();
                    try {
                        JSONObject d = new JSONObject()
                                .put("seq_cb", sequence)
                                .put("len", text == null ? 0 : text.length())
                                .put("ic", GboardTrackpadRuntime.getCurrentInputConnection() != null)
                                .put("buffered", !isDirectGov && !CANCELLED.get())
                                .put("direct_commit", isDirectGov);
                        ReikoVoiceLogger.logEvent(appCtx, "CB", "onFinalResult", d);
                    } catch (Throwable ignored) {}
                    if (CANCELLED.get()) return;
                    if (sid != null && activeSessionId != null && !sid.equals(activeSessionId)) return;
                    if (isDirectGov) {
                        if (text != null && !text.trim().isEmpty()) {
                            String outText = text.trim();
                            if (GboardVoiceSelectorSettings.isPostFilterEnabled(appCtx)
                                    && GboardVoiceSelectorSettings.isPostFilterForGovorunEnabled(appCtx)) {
                                outText = ReikoTextCorrector.applyPostFilter(appCtx, outText);
                            }
                            if (!outText.isEmpty()) {
                                commitTextOrToast(appCtx, outText + " ");
                                int wc = countWordsSimple(outText);
                                ReikoFluidCloudController.updateLiveStats(appCtx, wc, "Говорун 2");
                            }
                        }
                        return;
                    }
                    String snapshot = appendGovorunChunk(text);
                    if (snapshot != null && !snapshot.isEmpty()) {
                        if (!wantTinyPreview) {
                            ReikoVoicePillOverlay.updatePartialText(snapshot);
                        }
                        int wc = countWordsSimple(snapshot);
                        ReikoFluidCloudController.updateLiveStats(appCtx, wc, wantTinyPreview ? "TinyASR → Говорун 2" : "Говорун 2");
                    }
                    // 29.60: Do not flush on the first post-stop chunk; wait for onStopped (or 2s watchdog) so multi-chunk tails are never lost.
                }
                @Override
                public void onStopped(String sid) {
                    if (sid != null && activeSessionId != null && !sid.equals(activeSessionId)) {
                        ReikoVoiceLogger.log(appCtx, "CB", "onStopped_stale_sid");
                        return;
                    }
                    ReikoVoiceLogger.log(appCtx, "CB", "onStopped");
                    if (!activeOneShotMode) {
                        flushGovorunBufferIfReady(appCtx, "onStopped");
                        stopGovorunDictation(null, false);
                    }
                }
                @Override
                public void onError(String sid, int code, String safeMessage) {
                    ReikoVoiceLogger.incErr();
                    try {
                        JSONObject d = new JSONObject().put("code", code).put("safe_msg", safeMessage);
                        ReikoVoiceLogger.logEvent(appCtx, "ERR", "aidl_onError", d);
                    } catch (Throwable ignored) {}
                    if (!activeOneShotMode) {
                        String errText;
                        if (code == ReikoGovorunApiContract.ERROR_PREEMPTED) {
                            errText = "Прервано птичкой Говоруна (код 9). Выключи оверлей в Говоруне.";
                        } else if (code == ReikoGovorunApiContract.ERROR_BUSY) {
                            errText = "Говорун занят (код 2). Проверь, не активна ли птичка Говоруна.";
                        } else {
                            errText = ReikoGovorunApiContract.formatError(code, safeMessage);
                        }
                        stopGovorunDictation(errText, true);
                    }
                }
                @Override
                public void onFinalResultTimed(String sid, long seq, String text, long[] s, long[] e, String[] w) {
                    onFinalResult(sid, seq, text);
                }
                @Override public void onPrimaryDictation(String sid, boolean active, long elapsed) {}
            };

            try {
                ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
                readEndLocal = pipe[0];
                writeEndLocal = pipe[1];
                api.recognizeContinuous(pkg, sessionId, readEndLocal, 16000, 1, 16, cb);
                continuousStarted = true;
                govorunContinuousActive = true;
                ReikoVoiceLogger.log(appCtx, "AIDL", "mode=continuous");
            } catch (Throwable t) {
                ReikoVoiceLogger.log(appCtx, "ERR", "continuous_start_fail: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                try { if (writeEndLocal != null) writeEndLocal.close(); } catch (Throwable ignored) {}
                writeEndLocal = null;
                continuousStarted = false;
            } finally {
                try { if (readEndLocal != null) readEndLocal.close(); } catch (Throwable ignored) {}
            }
        }

        final boolean initialContinuous = continuousStarted;
        final ParcelFileDescriptor pipeWriteEnd = writeEndLocal;
        if (!initialContinuous) {
            activeOneShotMode = true;
            ReikoVoiceLogger.log(appCtx, "AIDL", "mode=oneshot_file");
        }

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                AudioRecord rec = null;
                FileOutputStream pipeOut = null;
                FileOutputStream fileOut = null;
                File pcmFile = null;
                boolean usingFile = !initialContinuous;
                long totalBytes = 0L;
                double sumSq = 0.0;
                long sampleCount = 0L;
                long audioStartMs = 0L;
                final boolean debugWavOn = ReikoAudioDebugStore.isEnabled(appCtx);
                final ByteArrayOutputStream govWavBuf = debugWavOn ? new ByteArrayOutputStream(65536) : null;
                if (debugWavOn) {
                    synchronized (GOV_DBG_WAV_LOCK) { govDebugWavRaw = null; govDebugWavDurMs = 0L; govDebugWavRms = 0; }
                }
                final java.util.concurrent.LinkedBlockingQueue<byte[]> tinyPreviewQ =
                        wantTinyPreview ? new java.util.concurrent.LinkedBlockingQueue<byte[]>(128) : null;
                final java.util.concurrent.atomic.AtomicBoolean tinyPreviewAlive =
                        new java.util.concurrent.atomic.AtomicBoolean(wantTinyPreview);
                Thread tinyPreviewThread = null;
                if (wantTinyPreview && tinyPreviewQ != null) {
                    tinyPreviewThread = new Thread(new Runnable() {
                        @Override
                        public void run() {
                            ReikoTinyAsrEngine.Session tSess = null;
                            try {
                                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                                tSess = ReikoTinyAsrEngine.Session.open(appCtx, "ru", 0, true);
                                if (tSess == null) return;
                                final ReikoTinyAsrEngine.LiveListener previewListener = new ReikoTinyAsrEngine.LiveListener() {
                                    @Override
                                    public void onLiveText(String settled, String liveTail) {
                                        if (!LISTENING.get() || CANCELLED.get()) return;
                                        String s = settled != null ? settled.trim() : "";
                                        String lt = liveTail != null ? liveTail.trim() : "";
                                        String combined = (s.isEmpty() ? lt : (lt.isEmpty() ? s : (s + " " + lt))).trim();
                                        if (!combined.isEmpty()) {
                                            // 29.68: Clean punctuation-free rolling preview words (no ? ! , . noise).
                                            String clean = combined.replaceAll("[?!,.;:…—–\\-]", " ").replaceAll("\\s+", " ").trim();
                                            if (!clean.isEmpty()) {
                                                ReikoVoicePillOverlay.updatePartialText(clean);
                                            }
                                        }
                                    }
                                };
                                while (tinyPreviewAlive.get() && LISTENING.get() && sessionId.equals(activeSessionId)) {
                                    byte[] pcm = tinyPreviewQ.poll(120L, java.util.concurrent.TimeUnit.MILLISECONDS);
                                    if (pcm != null && pcm.length > 0) {
                                        tSess.pushPcm16(pcm, pcm.length, previewListener);
                                    }
                                }
                            } catch (Throwable ignored) {
                            } finally {
                                if (tSess != null) {
                                    try { tSess.closeQuietly(); } catch (Throwable ignored) {}
                                }
                            }
                        }
                    }, "ReikoGovTinyPreview");
                    tinyPreviewThread.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 2));
                    tinyPreviewThread.start();
                }
                try {
                    if (!LISTENING.get() || !sessionId.equals(activeSessionId)) return;
                    // 29.59: Fix AudioFocus (Auto/Duck/Pause) for Govorun 2!
                    acquireAudioRoutingAndFocus(appCtx);
                    int minBuf = AudioRecord.getMinBufferSize(
                            16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    int bufSize = Math.max(minBuf, 4096);
                    rec = new AudioRecord(MediaRecorder.AudioSource.MIC,
                            16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                        stopGovorunDictation("Не удалось открыть микрофон (AudioRecord)", true);
                        return;
                    }
                    if (!usingFile && pipeWriteEnd != null) {
                        pipeOut = new FileOutputStream(pipeWriteEnd.getFileDescriptor());
                    } else {
                        usingFile = true;
                        activeOneShotMode = true;
                        pcmFile = new File(appCtx.getCacheDir(), "reiko_pcm_" + sessionId + ".pcm");
                        fileOut = new FileOutputStream(pcmFile);
                    }
                    if (!LISTENING.get() || !sessionId.equals(activeSessionId)) return;
                    byte[] chunk = new byte[1024];
                    rec.startRecording();
                    ReikoVoiceLogger.incAudioStart();
                    audioStartMs = SystemClock.uptimeMillis();
                    try {
                        JSONObject d = new JSONObject()
                                .put("buf", bufSize)
                                .put("mode", usingFile ? "oneshot_file" : "continuous");
                        ReikoVoiceLogger.logEvent(appCtx, "AUDIO", "started", d);
                    } catch (Throwable ignored) {}

                    long govLastRmsMs = 0L;
                    boolean govSpeechNotified = false;
                    int govSpeechFrames = 0;
                    while (LISTENING.get() && sessionId.equals(activeSessionId)) {
                        int read = rec.read(chunk, 0, chunk.length);
                        if (read > 0) {
                            if (govWavBuf != null && govWavBuf.size() + read <= GOV_MAX_DEBUG_WAV_BYTES) {
                                govWavBuf.write(chunk, 0, read);
                            }
                            if (tinyPreviewQ != null && tinyPreviewAlive.get()) {
                                byte[] copy = new byte[read];
                                System.arraycopy(chunk, 0, copy, 0, read);
                                tinyPreviewQ.offer(copy);
                            }
                            if (!usingFile && pipeOut != null) {
                                try {
                                    pipeOut.write(chunk, 0, read);
                                } catch (IOException pipeErr) {
                                    if (totalBytes == 0L) {
                                        // Govorun closed continuous pipe before first write -> seamless one-shot fallback
                                        ReikoVoiceLogger.log(appCtx, "ERR", "continuous_epipe_fallback_oneshot: " + pipeErr.getMessage());
                                        try { pipeOut.close(); } catch (Throwable ignored) {}
                                        pipeOut = null;
                                        try { if (pipeWriteEnd != null) pipeWriteEnd.close(); } catch (Throwable ignored) {}
                                        usingFile = true;
                                        activeOneShotMode = true;
                                        pcmFile = new File(appCtx.getCacheDir(), "reiko_pcm_" + sessionId + ".pcm");
                                        fileOut = new FileOutputStream(pcmFile);
                                        fileOut.write(chunk, 0, read);
                                    } else {
                                        throw pipeErr;
                                    }
                                }
                            } else if (fileOut != null) {
                                fileOut.write(chunk, 0, read);
                            }
                            totalBytes += read;
                            double cSumSq = 0.0;
                            int cSamples = 0;
                            for (int i = 0; i + 1 < read; i += 2) {
                                short s = (short) ((chunk[i] & 0xff) | (chunk[i + 1] << 8));
                                sumSq += (double) s * (double) s;
                                cSumSq += (double) s * (double) s;
                                sampleCount++;
                                cSamples++;
                            }
                            if (cSamples > 0) {
                                int cRms = (int) Math.sqrt(cSumSq / cSamples);
                                long nowRmsMs = SystemClock.uptimeMillis();
                                if (!govSpeechNotified) {
                                    if (cRms >= 220) {
                                        govSpeechFrames++;
                                        if (govSpeechFrames >= 3) {
                                            govSpeechNotified = true;
                                            ReikoVoicePillOverlay.notifySpeechStarted();
                                        }
                                    } else {
                                        govSpeechFrames = 0;
                                    }
                                }
                                if (nowRmsMs - govLastRmsMs >= 32L) {
                                    govLastRmsMs = nowRmsMs;
                                    ReikoVoicePillOverlay.updateRms(cRms);
                                }
                            }
                        } else if (read < 0) {
                            break;
                        }
                    }

                    if (pipeOut != null) {
                        try { pipeOut.flush(); } catch (Throwable ignored) {}
                    }
                    if (fileOut != null) {
                        try { fileOut.flush(); } catch (Throwable ignored) {}
                        try { fileOut.close(); } catch (Throwable ignored) {}
                        fileOut = null;
                    }
                    int rms = sampleCount > 0L ? (int) Math.sqrt(sumSq / sampleCount) : 0;
                    long durMs = audioStartMs > 0L ? (SystemClock.uptimeMillis() - audioStartMs) : 0L;
                    if (govWavBuf != null && govWavBuf.size() > 0) {
                        byte[] captured = govWavBuf.toByteArray();
                        if (CANCELLED.get()) {
                            ReikoAudioDebugStore.saveSample(appCtx, captured, captured.length, durMs, rms, "", true);
                        } else {
                            synchronized (GOV_DBG_WAV_LOCK) {
                                govDebugWavRaw = captured;
                                govDebugWavDurMs = durMs;
                                govDebugWavRms = rms;
                            }
                        }
                    }
                    try {
                        JSONObject d = new JSONObject()
                                .put("bytes", totalBytes)
                                .put("rms", rms)
                                .put("dur_ms", durMs)
                                .put("mode", usingFile ? "oneshot_file" : "continuous");
                        ReikoVoiceLogger.logEvent(appCtx, "AUDIO", "finished", d);
                    } catch (Throwable ignored) {}

                    if (usingFile && pcmFile != null && pcmFile.exists()) {
                        if (totalBytes > 0L) {
                            submitOneShotFile(appCtx, api, conn, pkg, sessionId + "-os", pcmFile);
                        } else {
                            try { pcmFile.delete(); } catch (Throwable ignored) {}
                            cleanupOneShot(appCtx, conn, pcmFile);
                        }
                    }
                } catch (Throwable err) {
                    ReikoVoiceLogger.incErr();
                    ReikoVoiceLogger.log(appCtx, "ERR", "audio_pipe: " + err.getClass().getSimpleName() + ": " + err.getMessage());
                    if (pcmFile != null) {
                        try { pcmFile.delete(); } catch (Throwable ignored) {}
                    }
                    if (LISTENING.get()) {
                        stopGovorunDictation("Ошибка записи Говоруна: " + err.getMessage(), true);
                    }
                } finally {
                    tinyPreviewAlive.set(false);
                    if (tinyPreviewQ != null) tinyPreviewQ.clear();
                    try { if (rec != null) { rec.stop(); rec.release(); } } catch (Throwable ignored) {}
                    try { if (pipeOut != null) pipeOut.close(); } catch (Throwable ignored) {}
                    try { if (fileOut != null) fileOut.close(); } catch (Throwable ignored) {}
                    try { if (pipeWriteEnd != null) pipeWriteEnd.close(); } catch (Throwable ignored) {}
                    releaseAudioRoutingAndFocus(appCtx);
                }
            }
        }, "GovorunAudioPipe");
        audioThread = t;
        t.start();
    }

    private static void submitOneShotFile(
            final Context appCtx,
            final IRecognitionService api,
            final ServiceConnection conn,
            final String pkg,
            final String oneShotSessionId,
            final File pcmFile) {
        if (conn != activeConnection) {
            if (pcmFile != null) {
                try { pcmFile.delete(); } catch (Throwable ignored) {}
            }
            return;
        }
        ParcelFileDescriptor pfd = null;
        try {
            pfd = ParcelFileDescriptor.open(pcmFile, ParcelFileDescriptor.MODE_READ_ONLY);
            final IRecognitionCallback.Stub oneShotCb = new IRecognitionCallback.Stub() {
                @Override
                public void onFinalResult(String sid, final String text) {
                    if (!oneShotSessionId.equals(activeOneShotSessionId) && conn != activeConnection) {
                        if (pcmFile != null) {
                            try { pcmFile.delete(); } catch (Throwable ignored) {}
                        }
                        return;
                    }
                    ReikoVoiceLogger.incFinalResult();
                    try {
                        JSONObject d = new JSONObject()
                                .put("mode", "oneshot")
                                .put("len", text == null ? 0 : text.length())
                                .put("ic", GboardTrackpadRuntime.getCurrentInputConnection() != null);
                        ReikoVoiceLogger.logEvent(appCtx, "CB", "onFinalResult", d);
                    } catch (Throwable ignored) {}
                    commitTextOrToast(appCtx, text);
                    cleanupOneShot(appCtx, conn, pcmFile);
                }

                @Override
                public void onError(String sid, int code, String safeMessage) {
                    if (!oneShotSessionId.equals(activeOneShotSessionId) && conn != activeConnection) {
                        if (pcmFile != null) {
                            try { pcmFile.delete(); } catch (Throwable ignored) {}
                        }
                        return;
                    }
                    ReikoVoiceLogger.incErr();
                    try {
                        JSONObject d = new JSONObject()
                                .put("mode", "oneshot")
                                .put("code", code)
                                .put("safe_msg", safeMessage);
                        ReikoVoiceLogger.logEvent(appCtx, "ERR", "aidl_oneshot_onError", d);
                    } catch (Throwable ignored) {}
                    toast(appCtx, ReikoGovorunApiContract.formatError(code, safeMessage));
                    cleanupOneShot(appCtx, conn, pcmFile);
                }

                @Override
                public void onFinalResultTimed(String sid, String text, long[] s, long[] e, String[] w) {
                    onFinalResult(sid, text);
                }
            };
            activeOneShotSessionId = oneShotSessionId;
            final Runnable wd = new Runnable() {
                @Override
                public void run() {
                    if (oneShotSessionId.equals(activeOneShotSessionId)) {
                        ReikoVoiceLogger.incErr();
                        ReikoVoiceLogger.log(appCtx, "ERR", "aidl_oneshot_timeout sid=" + oneShotSessionId);
                        try { api.cancel(pkg, oneShotSessionId); } catch (Throwable ignored) {}
                        toast(appCtx, "Говорун не ответил вовремя (таймаут 25 с)");
                        cleanupOneShot(appCtx, conn, pcmFile);
                    }
                }
            };
            activeOneShotWatchdog = wd;
            MAIN.postDelayed(wd, 25000L);
            api.recognize(pkg, oneShotSessionId, pfd, 16000, 1, 16, oneShotCb);
            ReikoVoiceLogger.log(appCtx, "AIDL", "recognize_oneshot_sent len=" + pcmFile.length());
        } catch (Throwable t) {
            ReikoVoiceLogger.incErr();
            ReikoVoiceLogger.log(appCtx, "ERR", "oneshot_send: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            toast(appCtx, "Ошибка отправки аудио в Говорун: " + t.getMessage());
            cleanupOneShot(appCtx, conn, pcmFile);
        } finally {
            try { if (pfd != null) pfd.close(); } catch (Throwable ignored) {}
        }
    }

    private static void cleanupOneShot(final Context appCtx, final ServiceConnection conn, final File pcmFile) {
        if (conn == null || conn == activeConnection) {
            Runnable wd = activeOneShotWatchdog;
            if (wd != null) {
                MAIN.removeCallbacks(wd);
                activeOneShotWatchdog = null;
            }
            activeOneShotMode = false;
            activeOneShotSessionId = null;
            activeService = null;
            activeSessionId = null;
            activeConnection = null;
            ReikoVoicePillOverlay.hide();
        }
        if (pcmFile != null) {
            try { pcmFile.delete(); } catch (Throwable ignored) {}
        }
        if (conn != null && appCtx != null) {
            MAIN.postDelayed(new Runnable() {
                @Override
                public void run() { safeUnbind(appCtx, conn); }
            }, 300L);
        }
    }

    public static void stopGovorunDictation(final String statusMsg) {
        stopGovorunDictation(statusMsg, true);
    }

    public static void stopGovorunDictationAndImprove() {
        if (!LISTENING.get()) return;
        Context ctx = activeAppContext;
        if (ctx != null && !ReikoLocalLlmEngine.isReadyForInference(ctx)) {
            IMPROVE_NEXT_COMMIT.set(false);
            ReikoVoiceLogger.log(ctx, "TOGGLE", "stop_and_improve_suppressed_no_llm");
            stopGovorunDictation("Распознаю…", false);
            return;
        }
        IMPROVE_NEXT_COMMIT.set(true);
        int swipeMode = ReikoAiFloatingOverlay.getSwipeUpDefaultMode(ctx);
        if (ctx != null) {
            ReikoVoiceLogger.log(ctx, "TOGGLE", "stop_and_improve_requested mode=" + swipeMode);
        }
        ReikoAiFloatingOverlay.showProcessingStatus(GboardTrackpadRuntime.getCurrentIme(), swipeMode);
        stopGovorunDictation("Улучшаю…", false);
    }

    public static void cancelActiveDictation() {
        STOP_REQUESTED.set(true);
        HOLD_SMART_MODE.set(false);
        HOLD_SMART_LOCKED.set(false);
        TAP_TOGGLE_MODE.set(false);
        FORCE_HYBRID_NEXT_GOVORUN.set(false);
        IMPROVE_NEXT_COMMIT.set(false);
        CANCELLED.set(true);
        ReikoAiFloatingOverlay.removeStatusPillOnly();
        boolean wasListening = LISTENING.getAndSet(false);
        Context ctx = activeAppContext;
        if (ctx != null) {
            ReikoVoicePillOverlay.haptic(ctx, ReikoVoicePillOverlay.HAPTIC_CANCEL);
            ReikoVoiceLogger.log(ctx, "TOGGLE", "cancelled wasListening=" + wasListening);
        }
        resetGovorunBuffer();
        ReikoVoicePillOverlay.hide();
        stopGovorunDictation(null, true);
    }

    // 29.59: Hold-to-Talk external Govorun helper + hybrid preview override
    private static final java.util.concurrent.atomic.AtomicBoolean FORCE_HYBRID_NEXT_GOVORUN =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private static volatile String activeSessionEngineTag = "unknown";

    private static void startGovorunExternalFromHold(final Context context) {
        // 29.60 P0 fix: Keep HOLD_SMART_MODE=true and TAP_TOGGLE_MODE=false so releasing finger stops Govorun 2 / Hybrid Hold dictation and swipe-up lock works.
        CANCELLED.set(false);
        STOP_REQUESTED.set(false);
        HOLD_SMART_MODE.set(true);
        TAP_TOGGLE_MODE.set(false);
        final Context appCtx = context.getApplicationContext();
        // 29.68: Clean up previous watchdog/session/connection before hold Govorun start (prevents code=2 ERROR_BUSY).
        Runnable prevWd = activeOneShotWatchdog;
        if (prevWd != null) {
            MAIN.removeCallbacks(prevWd);
            activeOneShotWatchdog = null;
        }
        IRecognitionService prevSvc = activeService;
        String prevOsSid = activeOneShotSessionId;
        String prevContSid = activeSessionId;
        activeOneShotSessionId = null;
        activeSessionId = null;
        activeService = null;
        if (prevSvc != null && prevOsSid != null) {
            try { prevSvc.cancel(appCtx.getPackageName(), prevOsSid); } catch (Throwable ignored) {}
        }
        if (prevSvc != null && prevContSid != null) {
            try { prevSvc.cancel(appCtx.getPackageName(), prevContSid); } catch (Throwable ignored) {}
        }
        ServiceConnection prevConn = activeConnection;
        if (prevConn != null) {
            activeConnection = null;
            safeUnbind(appCtx, prevConn);
        }
        activeAppContext = appCtx;
        activeOneShotMode = false;
        activeInAppGigaAm = false;
        activeSessionEngineTag = "govorun";
        LISTENING.set(true);
        final long bindStartMs = SystemClock.uptimeMillis();
        ReikoVoicePillOverlay.showHoldSmartListening(appCtx, 0L, "Говорун 2");
        final Intent bindIntent = ReikoGovorunApiContract.buildBindIntent();
        final ServiceConnection conn = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                if (!LISTENING.get()) { safeUnbind(appCtx, this); return; }
                try {
                    IRecognitionService api = IRecognitionService.Stub.asInterface(binder);
                    if (api == null) { stopGovorunDictation("Не удалось подключить AIDL Говоруна", true); return; }
                    activeService = api;
                    String pkg = appCtx.getPackageName();
                    boolean contSupported = false;
                    try { contSupported = api.supportsContinuousRecognition(); } catch (Throwable ignored) {}
                    startAdaptiveSession(appCtx, api, this, pkg, contSupported);
                } catch (Throwable t) {
                    stopGovorunDictation("Ошибка старта Говоруна: " + t.getMessage(), true);
                }
            }
            @Override
            public void onServiceDisconnected(ComponentName name) {
                stopGovorunDictation("Связь с Говоруном прервана", true);
            }
        };
        activeConnection = conn;
        try {
            if (!appCtx.bindService(bindIntent, conn, Context.BIND_AUTO_CREATE)) {
                stopGovorunDictation("Не удалось подключиться к Говоруну", true);
            }
        } catch (Throwable t) {
            stopGovorunDictation("Ошибка подключения к Говоруну", true);
        }
    }

    // 29.56: Govorun 2 continuous cloud-preview buffer (Tap mode)
    private static final Object GOVORUN_BUF_LOCK = new Object();
    private static final StringBuilder GOVORUN_SESSION_BUF = new StringBuilder();
    private static final Object GOV_DBG_WAV_LOCK = new Object();
    private static byte[] govDebugWavRaw = null;
    private static long govDebugWavDurMs = 0L;
    private static int govDebugWavRms = 0;
    private static final int GOV_MAX_DEBUG_WAV_BYTES = 5760000; // 180s @ 16kHz PCM16 mono
    private static volatile boolean govorunPendingStop = false;
    private static volatile boolean govorunContinuousActive = false;
    private static Runnable govorunFlushTimeoutRunnable = null;

    private static void resetGovorunBuffer() {
        synchronized (GOVORUN_BUF_LOCK) {
            GOVORUN_SESSION_BUF.setLength(0);
            govorunPendingStop = false;
            if (govorunFlushTimeoutRunnable != null) {
                MAIN.removeCallbacks(govorunFlushTimeoutRunnable);
                govorunFlushTimeoutRunnable = null;
            }
        }
    }

    private static String appendGovorunChunk(String chunk) {
        if (chunk == null) return null;
        String clean = chunk.trim();
        if (clean.isEmpty()) return null;
        synchronized (GOVORUN_BUF_LOCK) {
            if (GOVORUN_SESSION_BUF.length() > 0) {
                char last = GOVORUN_SESSION_BUF.charAt(GOVORUN_SESSION_BUF.length() - 1);
                if (!Character.isWhitespace(last)) {
                    GOVORUN_SESSION_BUF.append(' ');
                }
            }
            GOVORUN_SESSION_BUF.append(clean);
            return GOVORUN_SESSION_BUF.toString();
        }
    }

    private static int countWordsSimple(String s) {
        if (s == null || s.trim().isEmpty()) return 0;
        return s.trim().split("\\s+").length;
    }

    private static void flushGovorunBufferIfReady(final Context appCtx, final String reason) {
        final String toCommit;
        synchronized (GOVORUN_BUF_LOCK) {
            if (govorunFlushTimeoutRunnable != null) {
                MAIN.removeCallbacks(govorunFlushTimeoutRunnable);
                govorunFlushTimeoutRunnable = null;
            }
            govorunPendingStop = false;
            govorunContinuousActive = false;
            toCommit = GOVORUN_SESSION_BUF.toString().trim();
            GOVORUN_SESSION_BUF.setLength(0);
        }
        ReikoVoicePillOverlay.hide();
        if (!CANCELLED.get() && !toCommit.isEmpty() && appCtx != null) {
            String finalCommit = toCommit;
            boolean postFiltered = false;
            if (GboardVoiceSelectorSettings.isPostFilterEnabled(appCtx)
                    && GboardVoiceSelectorSettings.isPostFilterForGovorunEnabled(appCtx)) {
                finalCommit = ReikoTextCorrector.applyPostFilter(appCtx, toCommit);
                postFiltered = true;
            }
            try {
                ReikoVoiceLogger.logEvent(appCtx, "CB", "govorun_buffer_commit",
                        new JSONObject()
                                .put("len", finalCommit.length())
                                .put("raw_len", toCommit.length())
                                .put("post_filter", postFiltered)
                                .put("reason", reason));
            } catch (Throwable ignored) {}
            final byte[] dbgRaw;
            final long dbgDur;
            final int dbgRms;
            synchronized (GOV_DBG_WAV_LOCK) {
                dbgRaw = govDebugWavRaw;
                dbgDur = govDebugWavDurMs;
                dbgRms = govDebugWavRms;
                govDebugWavRaw = null;
                govDebugWavDurMs = 0L;
                govDebugWavRms = 0;
            }
            if (dbgRaw != null && dbgRaw.length > 0 && ReikoAudioDebugStore.isEnabled(appCtx)) {
                ReikoAudioDebugStore.saveSample(appCtx, dbgRaw, dbgRaw.length, dbgDur, dbgRms, finalCommit, false);
            }
            if (!finalCommit.isEmpty()) {
                commitTextOrToast(appCtx, finalCommit);
            }
        }
    }

    public static void stopGovorunDictation(final String statusMsg, final boolean immediateCancel) {
        STOP_REQUESTED.set(true);
        HOLD_SMART_MODE.set(false);
        HOLD_SMART_LOCKED.set(false);
        TAP_TOGGLE_MODE.set(false);
        boolean isGovorunContinuousStop = !immediateCancel && !activeInAppGigaAm && !activeOneShotMode && govorunContinuousActive && !CANCELLED.get();
        if (isGovorunContinuousStop) {
            synchronized (GOVORUN_BUF_LOCK) { govorunPendingStop = true; }
        }
        boolean wasListening = LISTENING.getAndSet(false);
        final Context ctx = activeAppContext;
        if (wasListening && ctx != null && !CANCELLED.get()) {
            ReikoVoicePillOverlay.haptic(ctx, ReikoVoicePillOverlay.HAPTIC_STOP);
        }
        if (ctx != null && statusMsg != null) {
            String actualEng = activeInAppGigaAm ? "gigaam" : activeSessionEngineTag;
            ReikoVoiceLogger.log(ctx, "STOP",
                    "wasListening=" + wasListening + " cancel=" + immediateCancel + " oneshot=" + activeOneShotMode + " engine=" + actualEng + " gigaam=" + activeInAppGigaAm + " msg=" + statusMsg);
        }
        if (isGovorunContinuousStop && wasListening) {
            // 29.56: Keep cloud visible briefly while waiting for final Govorun chunk + onStopped (2s fail-safe)
            govorunPendingStop = true;
            ReikoVoicePillOverlay.showDecoding(ctx);
            synchronized (GOVORUN_BUF_LOCK) {
                if (govorunFlushTimeoutRunnable != null) {
                    MAIN.removeCallbacks(govorunFlushTimeoutRunnable);
                }
                govorunFlushTimeoutRunnable = new Runnable() {
                    @Override
                    public void run() {
                        flushGovorunBufferIfReady(ctx, "timeout_2s");
                    }
                };
                MAIN.postDelayed(govorunFlushTimeoutRunnable, 2000L);
            }
        } else if (immediateCancel || (!activeInAppGigaAm && !activeOneShotMode)) {
            if (immediateCancel) {
                resetGovorunBuffer();
                govorunContinuousActive = false;
            } else {
                flushGovorunBufferIfReady(ctx, "stop_direct");
            }
            ReikoVoicePillOverlay.hide();
        } else if (wasListening && (activeInAppGigaAm || activeOneShotMode) && !CANCELLED.get()) {
            ReikoVoicePillOverlay.showDecoding(ctx);
        }
        if (statusMsg != null && !activeInAppGigaAm && !activeOneShotMode && !isGovorunContinuousStop && (wasListening || statusMsg.contains("Ошибка") || statusMsg.contains("разрешен") || statusMsg.contains("прервана"))) {
            if (ctx != null) toast(ctx, statusMsg);
        }
        // In normal one-shot/GigaAM stop, keep session alive until audioThread finishes decoding
        if (!immediateCancel && (activeOneShotMode || activeInAppGigaAm)) {
            return;
        }
        Runnable wd = activeOneShotWatchdog;
        if (wd != null) {
            MAIN.removeCallbacks(wd);
            activeOneShotWatchdog = null;
        }
        final IRecognitionService svc = activeService;
        final String sid = activeOneShotSessionId != null ? activeOneShotSessionId : activeSessionId;
        final ServiceConnection conn = activeConnection;
        activeService = null;
        activeSessionId = null;
        activeOneShotSessionId = null;
        activeConnection = null;
        activeOneShotMode = false;
        activeInAppGigaAm = false;
        if (immediateCancel && svc != null && sid != null && ctx != null) {
            try { svc.cancel(ctx.getPackageName(), sid); } catch (RemoteException ignored) {}
        }
        if (conn != null && ctx != null) {
            long delayMs = immediateCancel ? 300L : 2000L;
            MAIN.postDelayed(new Runnable() {
                @Override
                public void run() { safeUnbind(ctx, conn); }
            }, delayMs);
        }
    }

    private static void launchAuthIntent(Context context, PendingIntent pi) {
        try {
            ActivityOptions opts = ActivityOptions.makeBasic();
            if (Build.VERSION.SDK_INT >= 36) {
                opts.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE);
            } else if (Build.VERSION.SDK_INT >= 34) {
                opts.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
            }
            pi.send(context, 0, null, null, null, null, opts.toBundle());
        } catch (Throwable t) {
            try { pi.send(); } catch (Throwable ignored) {}
        }
    }

    public static void requestGovorunAuthorization(final Context context, final Runnable onDone) {
        if (context == null) return;
        ReikoVoiceLogger.startTrace("auth");
        ReikoVoiceLogger.log(context, "AUTH_BTN", "clicked");
        final long bindStartMs = SystemClock.uptimeMillis();
        if (!ReikoGovorunApiContract.isGovorunInstalled(context)) {
            toast(context, "Говорун (com.govorun.lite) не установлен");
            return;
        }
        final Context appCtx = context.getApplicationContext();
        final Intent bindIntent = ReikoGovorunApiContract.buildBindIntent();
        final ServiceConnection[] connHolder = new ServiceConnection[1];
        connHolder[0] = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                try {
                    IRecognitionService api = IRecognitionService.Stub.asInterface(service);
                    if (api == null) {
                        toast(appCtx, "Не удалось получить интерфейс Говоруна");
                        return;
                    }
                    int proto = api.getProtocolVersion();
                    try {
                        JSONObject d = new JSONObject().put("proto", proto).put("bind_ms", SystemClock.uptimeMillis() - bindStartMs);
                        ReikoVoiceLogger.logEvent(appCtx, "AIDL", "service_connected", d);
                    } catch (Throwable ignored) {}
                    if (proto != ReikoGovorunApiContract.PROTOCOL_VERSION) {
                        toast(appCtx, ReikoGovorunApiContract.formatError(
                                ReikoGovorunApiContract.ERROR_UNSUPPORTED_VERSION, "v" + proto));
                        return;
                    }
                    String pkg = appCtx.getPackageName();
                    int auth = api.getAuthorizationStatus(pkg);
                    try {
                        ReikoVoiceLogger.logEvent(appCtx, "AUTH_BTN", "checked", new JSONObject().put("proto", proto).put("auth", auth).put("pkg", pkg));
                    } catch (Throwable ignored) {}
                    if (auth == ReikoGovorunApiContract.AUTHORIZATION_GRANTED) {
                        toast(appCtx, "Говорун 2 API v1: доступ уже разрешён ✓");
                    } else {
                        PendingIntent pi = api.createAuthorizationRequest(pkg);
                        if (pi != null) {
                            toast(appCtx, "Открываю запрос разрешения Говоруна…");
                            launchAuthIntent(context, pi);
                        } else {
                            toast(appCtx, ReikoGovorunApiContract.formatError(
                                    ReikoGovorunApiContract.ERROR_UNAUTHORIZED, "пустой PendingIntent"));
                        }
                    }
                } catch (Throwable t) {
                    toast(appCtx, "Ошибка AIDL Говоруна: " + t.getMessage());
                } finally {
                    final ServiceConnection c = connHolder[0];
                    MAIN.postDelayed(new Runnable() {
                        @Override public void run() { safeUnbind(appCtx, c); }
                    }, 1500L);
                    if (onDone != null) MAIN.post(onDone);
                }
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                safeUnbind(appCtx, connHolder[0]);
            }
        };
        boolean bound;
        try {
            bound = appCtx.bindService(bindIntent, connHolder[0], Context.BIND_AUTO_CREATE);
        } catch (Throwable t) {
            toast(appCtx, "Не удалось подключиться к сервису Говоруна: " + t.getMessage());
            return;
        }
        if (!bound) {
            safeUnbind(appCtx, connHolder[0]);
            toast(appCtx, "bindService вернул false — проверь разрешения Говоруна");
        }
    }

    private static void requestRecordAudioPermissionFromMic(final Context context) {
        if (context == null) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastPermRequestUptimeMs < 2000L) return;
        lastPermRequestUptimeMs = now;
        try {
            Intent intent = new Intent(context, com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettingsActivity.class);
            intent.putExtra(com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettingsActivity.EXTRA_REQUEST_AUDIO_PERMISSION, true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            context.startActivity(intent);
        } catch (Throwable t) {
            ReikoVoiceLogger.incErr();
            ReikoVoiceLogger.log(context, "ERR", "auto_perm_launch_fail: " + t.getClass().getSimpleName());
            toast(context, "Разреши микрофон в настройках приложения Рэйко");
        }
    }

    public static void onAudioPermissionResult(final Context context, final boolean granted) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        ReikoVoiceLogger.log(appCtx, "PERM", "record_audio_result=" + granted);
        if (!granted) {
            toast(appCtx, "Без доступа к микрофону голосовой ввод не сможет работать");
            return;
        }
        if (!ReikoGigaAmManager.isModelReady(appCtx)) {
            triggerGigaAmDownload(appCtx, null);
        } else {
            toast(appCtx, "Микрофон разрешён ✓ Нажми ещё раз для диктовки");
        }
    }

    public static void triggerGigaAmDownload(final Context context, final Runnable onRefresh) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        if (ReikoGigaAmManager.isModelReady(appCtx)) {
            long mb = Math.max(1L, ReikoGigaAmManager.getInstalledBytes(appCtx) / (1024L * 1024L));
            toast(appCtx, "GigaAM-v4 уже загружена (" + mb + " МБ)");
            if (onRefresh != null) MAIN.post(onRefresh);
            return;
        }
        if (!DOWNLOADING_MODEL.compareAndSet(false, true)) {
            ReikoVoicePillOverlay.showDownloadStatus(appCtx, "Загрузка GigaAM-v4 уже идёт…");
            toast(appCtx, "Загрузка GigaAM-v4 уже идёт…");
            return;
        }
        ReikoVoicePillOverlay.showDownloadStatus(appCtx, "Скачиваю GigaAM-v4 (~248 МБ)…");
        toast(appCtx, "Начинаю загрузку GigaAM-v4 (~248 МБ)…");
        ReikoGigaAmManager.downloadModelAsync(appCtx, new ReikoGigaAmManager.DownloadListener() {
            private int lastCloudPct = -1;
            private int lastToastPct = -1;
            @Override
            public void onProgress(String fileName, int percent, long bytesDone, long bytesTotal) {
                if (percent >= 0 && (percent == 100 || percent - lastCloudPct >= 2)) {
                    lastCloudPct = percent;
                    ReikoVoicePillOverlay.showDownloadStatus(appCtx, "Скачиваю GigaAM-v4: " + percent + "%");
                }
                if (percent >= 0 && (percent == 100 || percent - lastToastPct >= 25)) {
                    lastToastPct = percent;
                    toast(appCtx, "GigaAM-v4: " + fileName + " — " + percent + "%");
                }
            }
            @Override
            public void onComplete(File modelDir) {
                DOWNLOADING_MODEL.set(false);
                ReikoVoicePillOverlay.showDownloadStatus(appCtx, "GigaAM-v4 готова офлайн ✓");
                ReikoVoicePillOverlay.hideDownloadStatusDelayed(1800L);
                toast(appCtx, "GigaAM-v4 загружена и готова офлайн ✓");
                if (onRefresh != null) MAIN.post(onRefresh);
            }
            @Override
            public void onError(String message) {
                DOWNLOADING_MODEL.set(false);
                ReikoVoicePillOverlay.showDownloadStatus(appCtx, "Ошибка загрузки: проверь сеть");
                ReikoVoicePillOverlay.hideDownloadStatusDelayed(2400L);
                toast(appCtx, message);
                if (onRefresh != null) MAIN.post(onRefresh);
            }
        });
    }

    private static void safeUnbind(Context ctx, ServiceConnection conn) {
        if (ctx == null || conn == null) return;
        try { ctx.unbindService(conn); } catch (Throwable ignored) {}
    }

    public static void triggerTinyAsrDownload(final Context context, final Runnable onUiRefresh) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        final boolean ready = ReikoTinyAsrManager.isModelReady(appCtx);
        final boolean ruIt = ReikoTinyAsrManager.isRuItInstalled(appCtx);
        if (ready && ruIt) {
            GboardVoiceSelectorSettings.setActiveEngine(appCtx, GboardVoiceSelectorSettings.ENGINE_TINYASR);
            toast(appCtx, "TinyASR-RU-IT готова и выбрана ✓");
            if (onUiRefresh != null) MAIN.post(onUiRefresh);
            return;
        }
        final boolean isUpgrade = ready && !ruIt;
        toast(appCtx, isUpgrade
                ? "Обновляю TinyASR на TinyASR-RU-IT (32 МБ)…"
                : "Скачиваю TinyASR-RU-IT (32 МБ)…");
        ReikoTinyAsrManager.downloadAsync(appCtx, isUpgrade, new ReikoTinyAsrManager.DownloadCallback() {
            @Override public void onProgress(int pct, String status) {
                if (onUiRefresh != null) onUiRefresh.run();
            }
            @Override public void onSuccess() {
                GboardVoiceSelectorSettings.setActiveEngine(appCtx, GboardVoiceSelectorSettings.ENGINE_TINYASR);
                toast(appCtx, ReikoTinyAsrManager.isRuItInstalled(appCtx)
                        ? "TinyASR-RU-IT готова и выбрана ✓"
                        : "TinyASR готова и выбрана ✓");
                if (onUiRefresh != null) onUiRefresh.run();
            }
            @Override public void onError(String message) {
                toast(appCtx, "Ошибка загрузки TinyASR-RU-IT: " + message);
                if (onUiRefresh != null) onUiRefresh.run();
            }
        });
    }

    public static void triggerRuPunctDownload(final Context context, final Runnable onUiRefresh) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (ReikoRuPunctManager.isModelReady(appCtx)) {
            GboardVoiceSelectorSettings.setRuPunctEnabled(appCtx, true);
            toast(appCtx, "RuPunct ONNX (29 МБ) готова и включена ✓");
            if (onUiRefresh != null) MAIN.post(onUiRefresh);
            return;
        }
        toast(appCtx, "Скачиваю RuPunct ONNX (~29 МБ)…");
        ReikoRuPunctManager.downloadAsync(appCtx, new ReikoRuPunctManager.DownloadCallback() {
            @Override public void onProgress(int pct, String status) {
                if (onUiRefresh != null) onUiRefresh.run();
            }
            @Override public void onSuccess() {
                GboardVoiceSelectorSettings.setRuPunctEnabled(appCtx, true);
                toast(appCtx, "RuPunct ONNX готова и включена ✓");
                if (onUiRefresh != null) onUiRefresh.run();
            }
            @Override public void onError(String message) {
                toast(appCtx, "Ошибка загрузки RuPunct: " + message);
                if (onUiRefresh != null) onUiRefresh.run();
            }
        });
    }

    public static void triggerDenoiserDownload(
            final Context context, final String modelId, final Runnable onUiRefresh) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        final String safeId = ReikoDenoiserManager.normalizeModelId(modelId);
        if (ReikoDenoiserManager.isModelReady(appCtx, safeId)) {
            GboardVoiceSelectorSettings.setNeuralDenoiserModel(appCtx, safeId);
            GboardVoiceSelectorSettings.setNeuralDenoiserEnabled(appCtx, true);
            ReikoNeuralDenoiser.resetSessionFailure();
            toast(appCtx, "Нейро-шумодав " + ReikoDenoiserManager.getDisplayName(safeId) + " готов и включён ✓");
            if (onUiRefresh != null) MAIN.post(onUiRefresh);
            return;
        }
        toast(appCtx, "Скачиваю нейро-шумодав " + ReikoDenoiserManager.getDisplayName(safeId) + "…");
        ReikoDenoiserManager.downloadAsync(appCtx, safeId, new ReikoDenoiserManager.DownloadCallback() {
            @Override public void onProgress(int pct, String status) {
                if (onUiRefresh != null) onUiRefresh.run();
            }
            @Override public void onSuccess() {
                GboardVoiceSelectorSettings.setNeuralDenoiserModel(appCtx, safeId);
                GboardVoiceSelectorSettings.setNeuralDenoiserEnabled(appCtx, true);
                ReikoNeuralDenoiser.resetSessionFailure();
                toast(appCtx, "Нейро-шумодав " + ReikoDenoiserManager.getDisplayName(safeId) + " готов и включён ✓");
                if (onUiRefresh != null) onUiRefresh.run();
            }
            @Override public void onError(String message) {
                toast(appCtx, "Ошибка загрузки шумодава: " + message);
                if (onUiRefresh != null) onUiRefresh.run();
            }
        });
    }

    private static void startInAppTinyAsrDictation(final Context context, final boolean isHoldSmart) {
        final Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (!ReikoTinyAsrEngine.isNativeAvailable()) {
            toast(appCtx, "Модуль TinyASR не найден — переключаюсь на GigaAM-v4");
            startInAppGigaAmDictation(context, isHoldSmart);
            return;
        }
        if (!ReikoTinyAsrManager.isModelReady(appCtx)) {
            HOLD_SMART_MODE.set(false);
            TAP_TOGGLE_MODE.set(false);
            ReikoAiFloatingOverlay.setMicPulseOverlayVisible(GboardTrackpadRuntime.getCurrentIme(), false);
            triggerTinyAsrDownload(appCtx, null);
            return;
        }
        final String sessionId = "tinyasr-" + SystemClock.uptimeMillis();
        activeAppContext = appCtx;
        activeSessionId = sessionId;
        activeInAppGigaAm = true;
        activeOneShotMode = true;
        keyboardHiddenDuringSession = false;
        STOP_REQUESTED.set(false);
        CANCELLED.set(false);
        HOLD_SMART_MODE.set(isHoldSmart);
        LISTENING.set(true);
        // 29.28 Cold Conveyor: Only prewarm LLM page cache if user explicitly enabled auto-LLM during dictation
        if (GboardVoiceSelectorSettings.isLocalLlmEnabled(appCtx)
                && (GboardVoiceSelectorSettings.isLlmAutoSelfCorrectEnabled(appCtx)
                        || GboardVoiceSelectorSettings.isLlmAutoImproveEnabled(appCtx))) {
            ReikoLocalLlmEngine.prewarmPageCacheAsync(appCtx);
        }
        playCueBeep(appCtx, true);
        if (isHoldSmart) {
            String tinyHoldLabel = IMPROVE_NEXT_COMMIT.get() ? "TinyASR + И✨" : "TinyASR";
            ReikoVoicePillOverlay.showHoldSmartListening(appCtx, HOLD_SMART_MAX_MS, tinyHoldLabel);
        } else {
            ReikoVoicePillOverlay.showListening(appCtx);
        }

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                AudioRecord rec = null;
                NoiseSuppressor ns = null;
                ReikoTinyAsrEngine.Session session = null;
                java.util.concurrent.ExecutorService conveyorExec = null;
                final java.util.ArrayList<java.util.concurrent.Future<String>> conveyorFutures =
                        new java.util.ArrayList<java.util.concurrent.Future<String>>();
                boolean fallbackTriggered = false;
                boolean keptStatusPill = false;
                final boolean livePartialEnabled = GboardVoiceSelectorSettings.isLivePartialTextEnabled(appCtx);
                final boolean fieldInlineMode = GboardVoiceSelectorSettings.UI_MODE_FIELD.equals(
                        GboardVoiceSelectorSettings.getVoiceUiMode(appCtx));
                final boolean twoPassEnabled = GboardVoiceSelectorSettings.isTinyAsrTwoPassEnabled(appCtx);
                final int twoPassMinSec = GboardVoiceSelectorSettings.getTinyAsrTwoPassMinSec(appCtx);
                final boolean debugWavOn = ReikoAudioDebugStore.isEnabled(appCtx);
                final int maxDebugWavBytes = 5760000; // 180s @ 16kHz PCM16 mono (debug WAV only)
                final java.io.ByteArrayOutputStream debugWavCapture = debugWavOn
                        ? new java.io.ByteArrayOutputStream(65536) : null;
                final java.io.ByteArrayOutputStream conveyorPendingPcm = twoPassEnabled
                        ? new java.io.ByteArrayOutputStream(65536) : null;
                final java.util.concurrent.atomic.AtomicInteger conveyorDecodeErrors =
                        new java.util.concurrent.atomic.AtomicInteger(0);
                long conveyorSubmittedBytes = 0L;
                long conveyorUniqueBytes = 0L;
                int conveyorPendingOverlapBytes = 0;
                long conveyorDroppedBytes = 0L;
                long pcmBytesTotal = 0L;
                long totalSumSq = 0L;
                long totalSamples = 0L;
                boolean gigaPrewarmed = false;
                boolean conveyorActive = false;
                int quietFrames = 0;
                // 29.30: For 55s threshold -> quiet prewarm at 40s (15s headroom); for 45s -> 35s
                final int prewarmSec = (twoPassMinSec >= 55)
                        ? (twoPassMinSec - 15)
                        : (twoPassMinSec >= 45
                                ? (twoPassMinSec - 10)
                                : (twoPassMinSec > 0 ? Math.max(3, twoPassMinSec / 2) : 0));
                final boolean gigaAvail = twoPassEnabled
                        && ReikoGigaAmEngine.isRuntimeAvailable()
                        && ReikoGigaAmManager.isModelReady(appCtx);
                try {
                    session = ReikoTinyAsrEngine.Session.open(appCtx, "ru", 0, false);
                    if (session == null) {
                        fallbackTriggered = true;
                        toast(appCtx, "Не удалось запустить TinyASR — откат на GigaAM-v4");
                        if (sessionId.equals(activeSessionId)) {
                            LISTENING.set(false);
                            activeInAppGigaAm = false;
                            activeOneShotMode = false;
                            HOLD_SMART_MODE.set(false);
                            ReikoVoicePillOverlay.hide();
                        }
                        SUPPRESS_NEXT_START_CUE.set(true);
                        MAIN.post(() -> startInAppGigaAmDictation(appCtx, isHoldSmart));
                        return;
                    }
                    acquireAudioRoutingAndFocus(appCtx);
                    int minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    int bufBytes = Math.max(minBuf * 2, 16384);
                    String srcPref = GboardVoiceSelectorSettings.getGigaAmAudioSource(appCtx);
                    int usedSource = GboardVoiceSelectorSettings.AUDIO_SOURCE_MIC.equals(srcPref)
                            ? MediaRecorder.AudioSource.MIC
                            : MediaRecorder.AudioSource.VOICE_RECOGNITION;
                    rec = new AudioRecord(usedSource, 16000,
                            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufBytes);
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                        try { rec.release(); } catch (Throwable ignored) {}
                        usedSource = MediaRecorder.AudioSource.VOICE_RECOGNITION;
                        rec = new AudioRecord(usedSource, 16000,
                                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufBytes);
                    }
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                        throw new IllegalStateException("AudioRecord init failed");
                    }
                    if (usedSource == MediaRecorder.AudioSource.MIC
                            && GboardVoiceSelectorSettings.isNoiseSuppressorEnabled(appCtx)
                            && !ReikoNeuralDenoiser.isActiveAndReady(appCtx)) {
                        try {
                            if (NoiseSuppressor.isAvailable()) {
                                ns = NoiseSuppressor.create(rec.getAudioSessionId());
                                if (ns != null) ns.setEnabled(true);
                            }
                        } catch (Throwable ignored) {}
                    }
                    rec.startRecording();
                    ReikoVoiceLogger.incAudioStart();
                    // 29.41: Pre-warm RuPunct ONNX in background while user speaks so final commit is instant
                    if (GboardVoiceSelectorSettings.isRuPunctEnabled(appCtx)
                            && ReikoRuPunctManager.isModelReady(appCtx)
                            && !ReikoRuPunctEngine.isLoaded()) {
                        ReikoRuPunctEngine.prewarmAsync(appCtx);
                    }
                    final float tinyMicGainDb = GboardVoiceSelectorSettings.getMicGainDb(appCtx);
                    final float tinyMicGainLinear = (float) Math.pow(10.0, tinyMicGainDb / 20.0);
                    float tinyHpfPrevX = 0f;
                    float tinyHpfPrevY = 0f;
                    final float tinyHpfAlpha = 0.9695f; // ~80 Hz 1st-order HPF at 16 kHz
                    long lastRmsUiPostMs = 0L;
                    long tinyStartMs = SystemClock.uptimeMillis();
                    int tinyHoldWarnStage = 0;
                    final boolean tinyHoldVibWarnOn = isHoldSmart && GboardVoiceSelectorSettings.isHoldSmartVibrateWarnEnabled(appCtx);
                    // 29.28: 20 ms chunk (640 B @ 16kHz PCM16) for <100 ms stop/collapse response
                    byte[] chunk = new byte[640];
                    while (LISTENING.get() && !STOP_REQUESTED.get() && !CANCELLED.get() && sessionId.equals(activeSessionId)) {
                        int read = rec.read(chunk, 0, chunk.length);
                        if (read <= 0) continue;
                        // 29.46: Apply 80 Hz HPF + calibrated micGainDb + tanh soft-limiter to TinyASR (parity with GigaAM!)
                        double tinyRawSumSq = 0.0;
                        int tinyRawN = read / 2;
                        for (int ri = 0; ri < tinyRawN; ri++) {
                            short sRaw = (short) ((chunk[ri * 2] & 0xFF) | (chunk[ri * 2 + 1] << 8));
                            tinyRawSumSq += (double) sRaw * (double) sRaw;
                        }
                        int tinyRawRms = tinyRawN > 0 ? (int) Math.sqrt(tinyRawSumSq / tinyRawN) : 0;
                        float tinyEffGain = 1.0f;
                        if (tinyMicGainLinear > 1.05f && tinyRawRms > 35) {
                            float gainAlpha = Math.min(1.0f, (tinyRawRms - 35) / 115.0f);
                            tinyEffGain = 1.0f + (tinyMicGainLinear - 1.0f) * gainAlpha;
                        }
                        for (int ri = 0; ri + 1 < read; ri += 2) {
                            short sRaw = (short) ((chunk[ri] & 0xFF) | (chunk[ri + 1] << 8));
                            float x = (float) sRaw;
                            float y = tinyHpfAlpha * (tinyHpfPrevY + x - tinyHpfPrevX);
                            tinyHpfPrevX = x;
                            tinyHpfPrevY = y;
                            float boosted = y * tinyEffGain;
                            if (Math.abs(boosted) > 24000f) {
                                float sign = boosted < 0f ? -1f : 1f;
                                float excess = (Math.abs(boosted) - 24000f) / 6000f;
                                boosted = sign * (24000f + 6000f * (float) Math.tanh(excess));
                            }
                            int clamped = Math.max(-30000, Math.min(30000, Math.round(boosted)));
                            chunk[ri] = (byte) (clamped & 0xFF);
                            chunk[ri + 1] = (byte) ((clamped >> 8) & 0xFF);
                        }
                        if (isHoldSmart) {
                            long elapsedMs = SystemClock.uptimeMillis() - tinyStartMs;
                            long remainMs = HOLD_SMART_MAX_MS - elapsedMs;
                            if (remainMs <= 20000L && tinyHoldWarnStage < 1) {
                                tinyHoldWarnStage = 1;
                                ReikoVoicePillOverlay.setWarningFlickerLevel(1);
                                ReikoAiFloatingOverlay.setMicPulseWarningLevel(1);
                                ReikoFluidCloudController.setWarningRed(appCtx, true);
                            }
                            if (remainMs <= 8000L && tinyHoldWarnStage < 2) {
                                tinyHoldWarnStage = 2;
                                ReikoVoicePillOverlay.setWarningFlickerLevel(2);
                                ReikoAiFloatingOverlay.setMicPulseWarningLevel(2);
                            }
                            if (tinyHoldVibWarnOn && remainMs <= 3000L && tinyHoldWarnStage < 3) {
                                tinyHoldWarnStage = 3;
                                fireLightWarningTick(appCtx);
                            } else if (tinyHoldVibWarnOn && remainMs <= 2000L && tinyHoldWarnStage < 4) {
                                tinyHoldWarnStage = 4;
                                fireLightWarningTick(appCtx);
                            } else if (tinyHoldVibWarnOn && remainMs <= 1000L && tinyHoldWarnStage < 5) {
                                tinyHoldWarnStage = 5;
                                fireLightWarningTick(appCtx);
                            }
                            if (elapsedMs >= HOLD_SMART_MAX_MS) {
                                ReikoVoiceLogger.log(appCtx, "HOLD_SMART", "tiny_auto_stop_120s");
                                stopHoldToTalkSmartDictation();
                                break;
                            }
                        }
                        ReikoNeuralDenoiser.denoisePcm16InPlaceIfEnabled(appCtx, chunk, read);
                        pcmBytesTotal += read;
                        if (debugWavCapture != null && debugWavCapture.size() < maxDebugWavBytes) {
                            int toWrite = Math.min(read, maxDebugWavBytes - debugWavCapture.size());
                            if (toWrite > 0) debugWavCapture.write(chunk, 0, toWrite);
                        }
                        if (conveyorPendingPcm != null) {
                            // 29.33: No 180s truncation on live conveyor; guard against pathological >24s single-chunk leak
                            if (conveyorPendingPcm.size() < 1280000 || !conveyorActive) {
                                conveyorPendingPcm.write(chunk, 0, read);
                            } else {
                                conveyorDroppedBytes += read;
                            }
                        }
                        long sumSq = 0L;
                        int samples = read / 2;
                        for (int i = 0; i + 1 < read; i += 2) {
                            short s = (short) ((chunk[i] & 0xFF) | (chunk[i + 1] << 8));
                            sumSq += (long) s * (long) s;
                        }
                        totalSumSq += sumSq;
                        totalSamples += samples;
                        int rms = samples > 0 ? (int) Math.sqrt((double) sumSq / samples) : 0;
                        long nowRmsMs = SystemClock.uptimeMillis();
                        if (nowRmsMs - lastRmsUiPostMs >= 33L) {
                            lastRmsUiPostMs = nowRmsMs;
                            ReikoVoicePillOverlay.updateRms(rms);
                        }
                        if (rms < 240) {
                            quietFrames++;
                        } else {
                            quietFrames = 0;
                        }

                        // 29.28/29.33 Cold Conveyor: quietly prewarm GigaAM-v4 before threshold, then decode segments in background!
                        if (gigaAvail && conveyorPendingPcm != null) {
                            double elapsedSec = pcmBytesTotal / 32000.0;
                            if (!gigaPrewarmed && twoPassMinSec > 0 && elapsedSec >= prewarmSec) {
                                gigaPrewarmed = true;
                                ReikoGigaAmEngine.prewarmAsync(appCtx);
                                try {
                                    ReikoVoiceLogger.logEvent(appCtx, "CONVEYOR", "prewarm_started",
                                            new org.json.JSONObject().put("sec", Math.round(elapsedSec * 10.0) / 10.0));
                                } catch (Throwable ignored) {}
                            }
                            if (!conveyorActive && (twoPassMinSec <= 0 || elapsedSec >= twoPassMinSec)) {
                                conveyorActive = true;
                                ReikoVoicePillOverlay.setConveyorBadgeVisible(true);
                                ReikoFluidCloudController.updateLiveStats(appCtx, -1, "Tiny+Giga");
                                conveyorExec = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                                    Thread ct = new Thread(r, "ReikoGigaConveyor");
                                    ct.setDaemon(true);
                                    return ct;
                                });
                            }
                            if (conveyorActive && conveyorExec != null) {
                                int pendingBytes = conveyorPendingPcm.size();
                                boolean pauseCut = (pendingBytes >= 320000 && quietFrames >= 12); // >=10s + 240ms pause
                                boolean hardCut = (pendingBytes >= 736000); // >=23s triggers quiet-valley split near 21s
                                if (pauseCut || hardCut) {
                                    if (pendingBytes >= 3200) {
                                        final byte[] allPending = conveyorPendingPcm.toByteArray();
                                        conveyorPendingPcm.reset();
                                        quietFrames = 0;
                                        // 29.48 P0: Unified while-loop slicer (drains 1.92 MB burst at t=60s safely),
                                        // 700 ms overlap on BOTH hardCut and pauseCut, and exact conveyorUniqueBytes.
                                        final int overlapBytes = 22400; // 700 ms overlap @ 16kHz PCM16 mono
                                        final int maxSegBytes = 672000; // 21s max segment
                                        final int minStepBytes = 32000; // 1s minimum forward progress
                                        int off = 0;
                                        int coveredInPending = Math.min(conveyorPendingOverlapBytes, allPending.length);
                                        int newOverlapBytes = 0;
                                        while (off < allPending.length) {
                                            int remaining = allPending.length - off;
                                            if (!pauseCut && remaining <= maxSegBytes) {
                                                conveyorPendingPcm.write(allPending, off, remaining);
                                                newOverlapBytes = Math.max(0, coveredInPending - off);
                                                break;
                                            }
                                            int end;
                                            if (remaining <= maxSegBytes) {
                                                end = allPending.length;
                                            } else {
                                                end = ReikoGigaAmEngine.findQuietSplitOffset(allPending, off, maxSegBytes);
                                                if (end <= off + minStepBytes || end > allPending.length) {
                                                    end = Math.min(allPending.length, off + maxSegBytes);
                                                }
                                            }
                                            final byte[] segPcm = (off == 0 && end == allPending.length)
                                                    ? allPending
                                                    : java.util.Arrays.copyOfRange(allPending, off, end);
                                            int uniqueStart = Math.max(off, coveredInPending);
                                            if (end > uniqueStart) {
                                                conveyorUniqueBytes += (end - uniqueStart);
                                                coveredInPending = end;
                                            }
                                            conveyorSubmittedBytes += segPcm.length;
                                            conveyorFutures.add(conveyorExec.submit(() -> {
                                                try {
                                                    String dec = ReikoGigaAmEngine.decodePcm16(appCtx, segPcm, segPcm.length);
                                                    return dec == null ? "" : dec.trim();
                                                } catch (Throwable decErr) {
                                                    conveyorDecodeErrors.incrementAndGet();
                                                    return "";
                                                }
                                            }));
                                            if (end >= allPending.length) {
                                                int tailStart = Math.max(0, (allPending.length - overlapBytes) & ~1);
                                                if (tailStart < allPending.length) {
                                                    conveyorPendingPcm.write(allPending, tailStart, allPending.length - tailStart);
                                                    newOverlapBytes = allPending.length - tailStart;
                                                }
                                                break;
                                            }
                                            int nextOff = Math.max(off + minStepBytes, (end - overlapBytes) & ~1);
                                            if (nextOff <= off || nextOff >= allPending.length) {
                                                off = end;
                                            } else {
                                                off = nextOff;
                                            }
                                        }
                                        conveyorPendingOverlapBytes = Math.min(newOverlapBytes, conveyorPendingPcm.size());
                                    }
                                }
                            }
                        }

                        final boolean isConveyorNow = conveyorActive;
                        session.pushPcm16(chunk, read, new ReikoTinyAsrEngine.LiveListener() {
                            @Override
                            public void onLiveText(String settled, String liveTail) {
                                if (!STOP_REQUESTED.get() && !CANCELLED.get() && sessionId.equals(activeSessionId)) {
                                    String combined = (settled == null ? "" : settled.trim());
                                    if (liveTail != null && !liveTail.trim().isEmpty()) {
                                        combined = combined.isEmpty() ? liveTail.trim() : (combined + " " + liveTail.trim());
                                    }
                                    if (livePartialEnabled && !isHoldSmart) {
                                        ReikoVoicePillOverlay.updateTelegramLiveText(settled, liveTail);
                                        if (fieldInlineMode && !combined.isEmpty()) {
                                            updateInlineComposing(combined);
                                        }
                                    }
                                    if (!combined.isEmpty()) {
                                        ReikoFluidCloudController.updateLiveStats(appCtx, countWords(combined),
                                                isConveyorNow ? "Tiny+Giga" : "TinyASR");
                                    }
                                }
                            }
                        });
                    }
                    try { rec.stop(); } catch (Throwable ignored) {}
                    try { rec.release(); } catch (Throwable ignored) {}
                    rec = null;
                    releaseAudioRoutingAndFocus(appCtx);
                    double durSec = pcmBytesTotal / 32000.0;
                    long durMs = Math.round(durSec * 1000.0);
                    int avgRms = totalSamples > 0 ? (int) Math.sqrt((double) totalSumSq / totalSamples) : 0;
                    if (CANCELLED.get()) {
                        session.closeQuietly();
                        if (debugWavOn && debugWavCapture != null && debugWavCapture.size() > 0) {
                            byte[] rawCancel = debugWavCapture.toByteArray();
                            ReikoAudioDebugStore.saveSample(appCtx, rawCancel, rawCancel.length, durMs, avgRms, "", true);
                        }
                        IMPROVE_NEXT_COMMIT.set(false);
                        ReikoAiFloatingOverlay.removeStatusPillOnly();
                        return;
                    }
                    playCueBeep(appCtx, false);
                    String finalText = session.finishAndClose();
                    if (finalText == null) finalText = "";
                    if (!finalText.isEmpty()) {
                        if (twoPassEnabled && !keyboardHiddenDuringSession) {
                            boolean meetsDur = (twoPassMinSec <= 0 || durSec >= twoPassMinSec);
                            boolean hasPendingOrSubmitted = (conveyorPendingPcm != null && conveyorPendingPcm.size() > 3200) || conveyorSubmittedBytes > 0L;
                            if (meetsDur && gigaAvail && hasPendingOrSubmitted) {
                                ReikoVoicePillOverlay.showTwoPassRefining(appCtx);
                                long t0 = SystemClock.uptimeMillis();
                                try {
                                    String refined;
                                    int segCount = 0;
                                    if (!conveyorFutures.isEmpty() && conveyorExec != null) {
                                        int tailUniqueAvail = conveyorPendingPcm != null
                                                ? Math.max(0, conveyorPendingPcm.size() - conveyorPendingOverlapBytes)
                                                : 0;
                                        if (conveyorPendingPcm != null && tailUniqueAvail >= 3200) {
                                            final byte[] tailPcm = conveyorPendingPcm.toByteArray();
                                            conveyorPendingPcm.reset();
                                            conveyorUniqueBytes += Math.max(0, tailPcm.length - conveyorPendingOverlapBytes);
                                            conveyorPendingOverlapBytes = 0;
                                            conveyorSubmittedBytes += tailPcm.length;
                                            conveyorFutures.add(conveyorExec.submit(() -> {
                                                try {
                                                    String dec = ReikoGigaAmEngine.decodePcm16(appCtx, tailPcm, tailPcm.length);
                                                    return dec == null ? "" : dec.trim();
                                                } catch (Throwable decErr) {
                                                    conveyorDecodeErrors.incrementAndGet();
                                                    return "";
                                                }
                                            }));
                                        }
                                        // 29.33: Overall deadline timeout across all queued conveyor segments
                                        long deadlineMs = SystemClock.uptimeMillis() + Math.max(20000L, conveyorFutures.size() * 6000L);
                                        StringBuilder joined = new StringBuilder();
                                        for (java.util.concurrent.Future<String> fut : conveyorFutures) {
                                            long remainMs = Math.max(500L, deadlineMs - SystemClock.uptimeMillis());
                                            String part = fut.get(remainMs, java.util.concurrent.TimeUnit.MILLISECONDS);
                                            if (part != null && !part.trim().isEmpty()) {
                                                appendWithBoundaryDedup(joined, part.trim());
                                                segCount++;
                                            }
                                        }
                                        refined = joined.toString();
                                    } else {
                                        byte[] pcmSnap = conveyorPendingPcm != null ? conveyorPendingPcm.toByteArray() : new byte[0];
                                        if (conveyorPendingPcm != null) conveyorPendingPcm.reset();
                                        conveyorUniqueBytes += Math.max(0, pcmSnap.length - conveyorPendingOverlapBytes);
                                        conveyorPendingOverlapBytes = 0;
                                        conveyorSubmittedBytes += pcmSnap.length;
                                        refined = ReikoGigaAmEngine.decodePcm16(appCtx, pcmSnap, pcmSnap.length);
                                        segCount = 1;
                                    }
                                    long dtMs = Math.max(1L, SystemClock.uptimeMillis() - t0);
                                    String rTrim = refined == null ? "" : refined.trim();
                                    String tTrim = finalText.trim();
                                    // 29.48 P0: Only treat trailing "..." as truncation (GigaAM emits mid-sentence "..." on natural pauses)
                                    boolean midEllipsisCut = rTrim.endsWith("...") && !tTrim.endsWith("...");
                                    // 29.48 P0: Compare unique (non-overlap) bytes against pcmBytesTotal
                                    boolean guardBlocked = (conveyorDroppedBytes > 0L)
                                            || (conveyorDecodeErrors.get() > 0)
                                            || (conveyorUniqueBytes < pcmBytesTotal - 3200L)
                                            || midEllipsisCut
                                            || (tTrim.length() >= 60 && rTrim.length() < Math.round(tTrim.length() * 0.85));
                                    boolean changed = !guardBlocked && !rTrim.isEmpty() && !rTrim.equals(tTrim);
                                    if (changed) {
                                        finalText = rTrim;
                                    }
                                    try {
                                        String tLog = tTrim.length() > 6000 ? tTrim.substring(0, 6000) : tTrim;
                                        String gLog = rTrim.length() > 6000 ? rTrim.substring(0, 6000) : rTrim;
                                        org.json.JSONObject d2p = new org.json.JSONObject()
                                                .put("durSec", Math.round(durSec * 10.0) / 10.0)
                                                .put("minSec", twoPassMinSec)
                                                .put("ms", dtMs)
                                                .put("segments", segCount)
                                                .put("tinyLen", tTrim.length())
                                                .put("gigaLen", rTrim.length())
                                                .put("submittedBytes", conveyorSubmittedBytes)
                                                .put("uniqueBytes", conveyorUniqueBytes)
                                                .put("pcmBytesTotal", pcmBytesTotal)
                                                .put("droppedBytes", conveyorDroppedBytes)
                                                .put("decodeErrors", conveyorDecodeErrors.get())
                                                .put("guardBlocked", guardBlocked)
                                                .put("changed", changed)
                                                .put("tinyText", tLog)
                                                .put("gigaText", gLog);
                                        ReikoVoiceLogger.logEvent(appCtx, "2PASS", "done", d2p);
                                    } catch (Throwable ignored) {}
                                    ReikoVoicePillOverlay.showTwoPassResult(
                                            appCtx,
                                            changed ? ("GigaAM ✓ (" + dtMs + " мс)")
                                                    : ("TinyASR ✓ (" + dtMs + " мс)"),
                                            1400L);
                                    keptStatusPill = true;
                                } catch (Throwable gErr) {
                                    try {
                                        org.json.JSONObject dErr = new org.json.JSONObject()
                                                .put("reason", "decode_error")
                                                .put("err", gErr.getClass().getSimpleName());
                                        ReikoVoiceLogger.logEvent(appCtx, "2PASS", "skipped", dErr);
                                    } catch (Throwable ignored) {}
                                } finally {
                                    try { ReikoGigaAmEngine.scheduleIdleUnload(appCtx); } catch (Throwable ignored) {}
                                }
                            } else {
                                String reason = !meetsDur ? "too_short"
                                        : (!gigaAvail ? "gigaam_not_ready" : "empty_pcm");
                                try {
                                    org.json.JSONObject dSkip = new org.json.JSONObject()
                                            .put("reason", reason)
                                            .put("durSec", Math.round(durSec * 10.0) / 10.0)
                                            .put("minSec", twoPassMinSec);
                                    ReikoVoiceLogger.logEvent(appCtx, "2PASS", "skipped", dSkip);
                                } catch (Throwable ignored) {}
                            }
                        } else {
                            boolean reusedDoneChunks = false;
                            if (twoPassEnabled && keyboardHiddenDuringSession && !conveyorFutures.isEmpty()) {
                                boolean allDone = true;
                                for (java.util.concurrent.Future<String> fut : conveyorFutures) {
                                    if (!fut.isDone()) { allDone = false; break; }
                                }
                                int tailRem = conveyorPendingPcm != null ? Math.max(0, conveyorPendingPcm.size() - conveyorPendingOverlapBytes) : 0;
                                if (allDone && tailRem < 3200 && conveyorDroppedBytes == 0L && conveyorDecodeErrors.get() == 0) {
                                    try {
                                        StringBuilder joinedDone = new StringBuilder();
                                        for (java.util.concurrent.Future<String> fut : conveyorFutures) {
                                            String part = fut.get(50L, java.util.concurrent.TimeUnit.MILLISECONDS);
                                            if (part != null && !part.trim().isEmpty()) {
                                                appendWithBoundaryDedup(joinedDone, part.trim());
                                            }
                                        }
                                        String doneTrim = joinedDone.toString().trim();
                                        String tTrim = finalText.trim();
                                        boolean okLen = !(tTrim.length() >= 60 && doneTrim.length() < Math.round(tTrim.length() * 0.85));
                                        if (!doneTrim.isEmpty() && okLen && !(doneTrim.contains("...") && !tTrim.contains("..."))) {
                                            finalText = doneTrim;
                                            reusedDoneChunks = true;
                                        }
                                    } catch (Throwable ignored) {}
                                }
                            }
                            try {
                                org.json.JSONObject dOff = new org.json.JSONObject()
                                        .put("reason", reusedDoneChunks ? "keyboard_hidden_reused_giga"
                                                : (keyboardHiddenDuringSession ? "keyboard_hidden_fast_paste" : "disabled"))
                                        .put("durSec", Math.round(durSec * 10.0) / 10.0);
                                ReikoVoiceLogger.logEvent(appCtx, "2PASS", reusedDoneChunks ? "done" : "skipped", dOff);
                            } catch (Throwable ignored) {}
                        }
                    }
                    if (GboardVoiceSelectorSettings.isRuPunctEnabled(appCtx)
                            && ReikoRuPunctManager.isModelReady(appCtx)
                            && !finalText.isEmpty()) {
                        if (ReikoRuPunctEngine.isLoaded()) {
                            finalText = ReikoRuPunctEngine.restore(appCtx, finalText);
                        } else {
                            // 29.41: Never stall text commit on cold ONNX/tokenizer load; prewarm for next utterance
                            ReikoRuPunctEngine.prewarmAsync(appCtx);
                        }
                    }
                    if (GboardVoiceSelectorSettings.isPostFilterEnabled(appCtx)) {
                        finalText = ReikoTextCorrector.applyPostFilter(appCtx, finalText);
                    }
                    if (debugWavOn && debugWavCapture != null && debugWavCapture.size() > 0) {
                        byte[] rawFinal = debugWavCapture.toByteArray();
                        ReikoAudioDebugStore.saveSample(appCtx, rawFinal, rawFinal.length, durMs, avgRms, finalText, false);
                    }
                    if (!sessionId.equals(activeSessionId)) {
                        if (!finalText.isEmpty()) ReikoVoiceDraftStore.addDraft(appCtx, finalText);
                    } else if (!finalText.isEmpty()) {
                        ReikoVoiceLogger.incFinalResult();
                        commitTextOrToast(appCtx, finalText);
                    } else {
                        IMPROVE_NEXT_COMMIT.set(false);
                        ReikoAiFloatingOverlay.removeStatusPillOnly();
                    }
                } catch (Throwable err) {
                    ReikoVoiceLogger.incErr();
                    ReikoVoiceLogger.log(appCtx, "ERR", "tinyasr_run: " + err.getMessage());
                    toast(appCtx, "Ошибка TinyASR: " + err.getMessage());
                    IMPROVE_NEXT_COMMIT.set(false);
                    ReikoAiFloatingOverlay.removeStatusPillOnly();
                } finally {
                    if (conveyorExec != null) {
                        try { conveyorExec.shutdownNow(); } catch (Throwable ignored) {}
                    }
                    if (session != null) session.closeQuietly();
                    if (ns != null) {
                        try { ns.release(); } catch (Throwable ignored) {}
                    }
                    if (rec != null) {
                        try { rec.stop(); } catch (Throwable ignored) {}
                        try { rec.release(); } catch (Throwable ignored) {}
                    }
                    releaseAudioRoutingAndFocus(appCtx);
                    if (!fallbackTriggered && sessionId.equals(activeSessionId)) {
                        LISTENING.set(false);
                        activeInAppGigaAm = false;
                        activeOneShotMode = false;
                        HOLD_SMART_MODE.set(false);
                        CANCELLED.set(false);
                        if (!keptStatusPill) {
                            ReikoVoicePillOverlay.hide();
                        }
                        ReikoAiFloatingOverlay.setMicPulseOverlayVisible(GboardTrackpadRuntime.getCurrentIme(), false);
                    }
                }
            }
        }, "ReikoTinyAsrAudio");
        t.setDaemon(true);
        t.start();
    }

    private static void toast(final Context ctx, final String msg) {
        if (ctx == null || msg == null) return;
        MAIN.post(new Runnable() {
            @Override public void run() {
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
