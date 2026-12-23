package com.akshaykadam.pixelboard.extension.govorun;

import android.Manifest;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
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
import com.govorun.api.v1.IRecognitionService;

import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;
import org.json.JSONObject;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * PixelBoard 1.4.2-voice-step3 unified voice router:
 * - Real live Govorun 2 AIDL v1 continuous dictation (AudioRecord PCM 16kHz mono 16-bit -> Pipe -> InputConnection).
 * - BAL-safe authorization flow for Govorun 2 (com.govorun.lite).
 * - Download/status wiring for GigaAM-v4 (Option A).
 * - Dynamic mic emblem lookup via ReikoMicBadgeFactory.
 */
public final class ReikoVoiceRouter {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean LISTENING = new AtomicBoolean(false);
    private static volatile IRecognitionService activeService;
    private static volatile ServiceConnection activeConnection;
    private static volatile Context activeAppContext;
    private static volatile String activeSessionId;
    private static volatile Thread audioThread;
    private static volatile long lastToggleUptimeMs = 0L;

    private ReikoVoiceRouter() {}

    public static boolean isGovorunListening() {
        return LISTENING.get();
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
            ReikoVoiceLogger.log(context, "TOGGLE", "stop_requested");
            stopGovorunDictation("Остановлено");
            return;
        }
        String activeEngine = GboardVoiceSelectorSettings.getActiveEngine(context);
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
        if (!govInstalled) {
            ReikoVoiceLogger.incErr();
            ReikoVoiceLogger.log(context, "ERR", "govorun_not_installed");
            toast(context, isGigaAm
                    ? "GigaAM-v4 инференс ещё не подключён — установи Говорун (com.govorun.lite) или выбери Rambler/Google"
                    : "Говорун (com.govorun.lite) не установлен");
            return;
        }
        if (isGigaAm) {
            toast(context, "GigaAM-v4 (встроенный) ещё в работе → запускаю через Говорун 2");
        }
        if (!recAudioOk) {
            ReikoVoiceLogger.incErr();
            ReikoVoiceLogger.log(context, "ERR", "no_record_audio_permission");
            toast(context, "Нет разрешения на микрофон (RECORD_AUDIO)");
            return;
        }
        final Context appCtx = context.getApplicationContext();
        activeAppContext = appCtx;
        LISTENING.set(true);
        final long bindStartMs = SystemClock.uptimeMillis();
        toast(appCtx, "Говорун 2: слушаю… (нажми ещё раз для стопа)");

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
                        stopGovorunDictation("Не удалось подключить AIDL Говоруна");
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
                                ReikoGovorunApiContract.ERROR_UNSUPPORTED_VERSION, "v" + proto));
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
                        stopGovorunDictation("Требуется разрешение в Говоруне");
                        if (pi != null) {
                            launchAuthIntent(context, pi);
                        }
                        return;
                    }
                    startContinuousPipeSession(appCtx, api, pkg);
                } catch (Throwable t) {
                    ReikoVoiceLogger.incErr();
                    ReikoVoiceLogger.log(appCtx, "ERR", "onServiceConnected: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                    stopGovorunDictation("Ошибка старта Говоруна: " + t.getMessage());
                }
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                stopGovorunDictation(null);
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
            stopGovorunDictation("bindService к Говоруну не удался");
        }
    }

    private static void startContinuousPipeSession(final Context appCtx, final IRecognitionService api, final String pkg)
            throws Exception {
        final String sessionId = "pb-" + UUID.randomUUID().toString();
        activeSessionId = sessionId;
        final ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        final ParcelFileDescriptor readEnd = pipe[0];
        final ParcelFileDescriptor writeEnd = pipe[1];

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
                            .put("ic", GboardTrackpadRuntime.getCurrentInputConnection() != null);
                    ReikoVoiceLogger.logEvent(appCtx, "CB", "onFinalResult", d);
                } catch (Throwable ignored) {}
                if (text == null || text.trim().isEmpty()) return;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        InputConnection ic = GboardTrackpadRuntime.getCurrentInputConnection();
                        if (ic != null) {
                            String out = text.trim() + " ";
                            ic.commitText(out, 1);
                        } else {
                            toast(appCtx, "Говорун: " + text.trim());
                        }
                    }
                });
            }
            @Override
            public void onStopped(String sid) {
                stopGovorunDictation(null);
            }
            @Override
            public void onError(String sid, int code, String safeMessage) {
                ReikoVoiceLogger.incErr();
                try {
                    JSONObject d = new JSONObject().put("code", code).put("safe_msg", safeMessage);
                    ReikoVoiceLogger.logEvent(appCtx, "ERR", "aidl_onError", d);
                } catch (Throwable ignored) {}
                stopGovorunDictation(ReikoGovorunApiContract.formatError(code, safeMessage));
            }
            @Override
            public void onFinalResultTimed(String sid, long seq, String text, long[] s, long[] e, String[] w) {
                onFinalResult(sid, seq, text);
            }
            @Override public void onPrimaryDictation(String sid, boolean active, long elapsed) {}
        };

        int profile = 1 | (1 << 17);
        try {
            api.recognizeContinuousWithProfile(pkg, sessionId, readEnd, 16000, 1, 16, profile, cb);
        } finally {
            try { readEnd.close(); } catch (Throwable ignored) {}
        }

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                AudioRecord rec = null;
                FileOutputStream fos = null;
                try {
                    int minBuf = AudioRecord.getMinBufferSize(
                            16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    int bufSize = Math.max(minBuf, 4096);
                    rec = new AudioRecord(MediaRecorder.AudioSource.MIC,
                            16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                        stopGovorunDictation("Не удалось открыть микрофон (AudioRecord)");
                        return;
                    }
                    fos = new FileOutputStream(writeEnd.getFileDescriptor());
                    byte[] chunk = new byte[1024];
                    rec.startRecording();
                    ReikoVoiceLogger.incAudioStart();
                    long audioStartMs = SystemClock.uptimeMillis();
                    try {
                        ReikoVoiceLogger.logEvent(appCtx, "AUDIO", "started", new JSONObject().put("buf", bufSize));
                    } catch (Throwable ignored) {}
                    long totalBytes = 0L;
                    double sumSq = 0.0;
                    long sampleCount = 0L;
                    while (LISTENING.get() && sessionId.equals(activeSessionId)) {
                        int read = rec.read(chunk, 0, chunk.length);
                        if (read > 0) {
                            fos.write(chunk, 0, read);
                            totalBytes += read;
                            for (int i = 0; i + 1 < read; i += 2) {
                                short s = (short) ((chunk[i] & 0xff) | (chunk[i + 1] << 8));
                                sumSq += (double) s * (double) s;
                                sampleCount++;
                            }
                        } else if (read < 0) {
                            break;
                        }
                    }
                    try { fos.flush(); } catch (Throwable ignored) {}
                    int rms = sampleCount > 0L ? (int) Math.sqrt(sumSq / sampleCount) : 0;
                    try {
                        JSONObject d = new JSONObject()
                                .put("bytes", totalBytes)
                                .put("rms", rms)
                                .put("dur_ms", SystemClock.uptimeMillis() - audioStartMs);
                        ReikoVoiceLogger.logEvent(appCtx, "AUDIO", "finished", d);
                    } catch (Throwable ignored) {}
                } catch (Throwable err) {
                    ReikoVoiceLogger.incErr();
                    ReikoVoiceLogger.log(appCtx, "ERR", "audio_pipe: " + err.getClass().getSimpleName() + ": " + err.getMessage());
                    if (LISTENING.get()) {
                        stopGovorunDictation("Ошибка записи Говоруна: " + err.getMessage());
                    }
                } finally {
                    try { if (rec != null) { rec.stop(); rec.release(); } } catch (Throwable ignored) {}
                    try { if (fos != null) fos.close(); } catch (Throwable ignored) {}
                    try { writeEnd.close(); } catch (Throwable ignored) {}
                }
            }
        }, "GovorunAudioPipe");
        audioThread = t;
        t.start();
    }

    public static void stopGovorunDictation(final String statusMsg) {
        boolean wasListening = LISTENING.getAndSet(false);
        if (activeAppContext != null && statusMsg != null) {
            ReikoVoiceLogger.log(activeAppContext, "STOP", "wasListening=" + wasListening + " msg=" + statusMsg);
        }
        final IRecognitionService svc = activeService;
        final String sid = activeSessionId;
        final Context ctx = activeAppContext;
        final ServiceConnection conn = activeConnection;
        activeService = null;
        activeSessionId = null;
        activeConnection = null;
        if (svc != null && sid != null && ctx != null) {
            try { svc.cancel(ctx.getPackageName(), sid); } catch (RemoteException ignored) {}
        }
        if (conn != null && ctx != null) {
            MAIN.postDelayed(new Runnable() {
                @Override
                public void run() { safeUnbind(ctx, conn); }
            }, 300L);
        }
        if (statusMsg != null && (wasListening || statusMsg.contains("Ошибка") || statusMsg.contains("разрешен"))) {
            if (ctx != null) toast(ctx, statusMsg);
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

    public static void triggerGigaAmDownload(final Context context, final Runnable onRefresh) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        if (ReikoGigaAmManager.isModelReady(appCtx)) {
            long mb = Math.max(1L, ReikoGigaAmManager.getInstalledBytes(appCtx) / (1024L * 1024L));
            toast(appCtx, "GigaAM-v4 уже загружена (" + mb + " МБ)");
            if (onRefresh != null) MAIN.post(onRefresh);
            return;
        }
        toast(appCtx, "Начинаю загрузку GigaAM-v4 (~248 МБ)…");
        ReikoGigaAmManager.downloadModelAsync(appCtx, new ReikoGigaAmManager.DownloadListener() {
            private int lastShownPct = -1;
            @Override
            public void onProgress(String fileName, int percent, long bytesDone, long bytesTotal) {
                if (percent >= 0 && (percent == 100 || percent - lastShownPct >= 25)) {
                    lastShownPct = percent;
                    toast(appCtx, "GigaAM-v4: " + fileName + " — " + percent + "%");
                }
            }
            @Override
            public void onComplete(File modelDir) {
                toast(appCtx, "GigaAM-v4 загружена и готова офлайн ✓");
                if (onRefresh != null) MAIN.post(onRefresh);
            }
            @Override
            public void onError(String message) {
                toast(appCtx, message);
                if (onRefresh != null) MAIN.post(onRefresh);
            }
        });
    }

    private static void safeUnbind(Context ctx, ServiceConnection conn) {
        if (ctx == null || conn == null) return;
        try { ctx.unbindService(conn); } catch (Throwable ignored) {}
    }

    private static void toast(final Context ctx, final String msg) {
        MAIN.post(new Runnable() {
            @Override public void run() {
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
