package com.akshaykadam.pixelboard.extension.govorun;

import android.app.PendingIntent;
import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.view.inputmethod.InputConnection;
import android.widget.Toast;

import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runtime controller for optional offline voice dictation via Govorun Recognition API.
 * Hooked into Gboard's InputMethodService lifecycle via GboardGovorunVoicePatch.
 */
public final class GboardGovorunRuntime {
    private static final String TAG = "PixelBoardGovorun";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean RECORDING = new AtomicBoolean(false);

    private static volatile WeakReference<InputMethodService> activeImeRef =
            new WeakReference<InputMethodService>(null);
    private static volatile GovorunBinderClient activeClient;
    private static volatile String activeSessionId;
    private static volatile ParcelFileDescriptor activeWriteFd;
    private static volatile Thread audioThread;

    private GboardGovorunRuntime() {
    }

    /** Called by bytecode hook on InputMethodService.onStartInputView(EditorInfo, boolean). */
    public static void onStartInputView(Object imeInstance) {
        if (!(imeInstance instanceof InputMethodService)) {
            return;
        }
        InputMethodService service = (InputMethodService) imeInstance;
        activeImeRef = new WeakReference<InputMethodService>(service);
        // 29.63: Track per-field session sequence & SENSITIVE_BLOCK state on every input start
        OverlaySlotCoordinator.onStartInput(service, service.getCurrentInputEditorInfo());
        ReikoBackspace2dController.onEditorSessionChanged(service);
        GboardTrackpadRuntime.attachToService(service);
        if (GboardGovorunSettings.isEnabled(service)) {
            GboardGovorunAccessPointRuntime.syncAccessPoint(service, RECORDING.get());
        }
    }

    /** Called by bytecode hook on InputMethodService.onFinishInputView(boolean). */
    public static void onFinishInputView(Object imeInstance) {
        OverlaySlotCoordinator.onFinishInputView();
        ReikoBackspace2dController.onWindowHidden();
        if (RECORDING.get()) {
            stopDictation(imeInstance instanceof Context ? (Context) imeInstance : null, false);
        }
    }

    public static boolean isRecording() {
        return RECORDING.get();
    }

    public static void toggleDictation(Context context) {
        if (context == null) {
            return;
        }
        if (RECORDING.get()) {
            stopDictation(context, true);
            return;
        }
        startDictation(context);
    }

    public static void requestAuthorizationFromSettings(
            final Context context,
            final Runnable onComplete) {
        if (context == null) {
            return;
        }
        if (!GboardGovorunSettings.isGovorunInstalled(context)) {
            toast(context, "Говорун (com.govorun.lite) не установлен");
            if (onComplete != null) {
                MAIN.post(onComplete);
            }
            return;
        }
        final GovorunBinderClient client = new GovorunBinderClient(context);
        client.bind(new GovorunBinderClient.BindListener() {
            @Override
            public void onConnected(GovorunBinderClient connected) {
                try {
                    String pkg = context.getPackageName();
                    int status = connected.getAuthorizationStatus(pkg);
                    if (status == GovorunBinderClient.AUTH_GRANTED) {
                        toast(context, "Доступ в Говорун уже разрешён");
                    } else {
                        PendingIntent pi = connected.createAuthorizationRequest(pkg);
                        if (pi != null) {
                            pi.send();
                        } else {
                            toast(context, "Не удалось запросить доступ в Говорун");
                        }
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "Authorization check failed", t);
                    toast(context, "Ошибка связи с Говорун: " + t.getMessage());
                } finally {
                    connected.unbind();
                    if (onComplete != null) {
                        MAIN.post(onComplete);
                    }
                }
            }

            @Override
            public void onFailed(String reason) {
                toast(context, "Говорун недоступен: " + reason);
                if (onComplete != null) {
                    MAIN.post(onComplete);
                }
            }
        });
    }

    private static void startDictation(final Context context) {
        if (OverlaySlotCoordinator.isEnabled(context) && OverlaySlotCoordinator.isSensitiveField()) {
            toast(context, "Голосовой ввод заблокирован в поле пароля");
            return;
        }
        if (!GboardGovorunSettings.isGovorunInstalled(context)) {
            toast(context, "Установите приложение Говорун (com.govorun.lite)");
            return;
        }
        if (!RECORDING.compareAndSet(false, true)) {
            return;
        }
        GboardGovorunAccessPointRuntime.syncAccessPoint(context, true);

        final GovorunBinderClient client = new GovorunBinderClient(context);
        activeClient = client;
        client.bind(new GovorunBinderClient.BindListener() {
            @Override
            public void onConnected(final GovorunBinderClient connected) {
                if (!RECORDING.get()) {
                    connected.unbind();
                    return;
                }
                try {
                    final String pkg = context.getPackageName();
                    int auth = connected.getAuthorizationStatus(pkg);
                    if (auth != GovorunBinderClient.AUTH_GRANTED) {
                        PendingIntent pi = connected.createAuthorizationRequest(pkg);
                        stopDictation(context, false);
                        if (pi != null) {
                            toast(context, "Разрешите PixelBoard в окне Говоруна");
                            pi.send();
                        } else {
                            toast(context, "Нужно разрешение в приложении Говорун");
                        }
                        return;
                    }

                    final ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
                    final ParcelFileDescriptor readFd = pipe[0];
                    final ParcelFileDescriptor writeFd = pipe[1];
                    activeWriteFd = writeFd;

                    final String sessionId = "pb-" + UUID.randomUUID().toString();
                    activeSessionId = sessionId;

                    connected.recognizeContinuous(
                            pkg,
                            sessionId,
                            readFd,
                            new GovorunBinderClient.ContinuousListener() {
                                @Override
                                public void onReady(String sid) {
                                    toast(context, "Говорун слушает...");
                                }

                                @Override
                                public void onSpeechStateChanged(String sid, boolean active) {
                                }

                                @Override
                                public void onFinalResult(String sid, long seq, final String text) {
                                    if (text == null || text.trim().isEmpty()) {
                                        return;
                                    }
                                    MAIN.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            commitRecognizedText(text);
                                        }
                                    });
                                }

                                @Override
                                public void onStopped(String sid) {
                                    if (RECORDING.get()) {
                                        stopDictation(context, false);
                                    }
                                }

                                @Override
                                public void onError(String sid, int code, String safeMessage) {
                                    Log.w(TAG, "Govorun error " + code + ": " + safeMessage);
                                    toast(context, "Говорун: " + (safeMessage != null ? safeMessage : ("ошибка " + code)));
                                    stopDictation(context, false);
                                }
                            });

                    // Close our local copy of readFd after Binder duplicated it to Govorun
                    try {
                        readFd.close();
                    } catch (IOException ignored) {
                    }

                    startAudioCaptureThread(context, writeFd);
                } catch (Throwable t) {
                    Log.e(TAG, "Failed to start Govorun session", t);
                    toast(context, "Ошибка запуска Говоруна: " + t.getMessage());
                    stopDictation(context, false);
                }
            }

            @Override
            public void onFailed(String reason) {
                toast(context, "Не удалось подключиться к Говоруну");
                stopDictation(context, false);
            }
        });
    }

    private static void startAudioCaptureThread(
            final Context context,
            final ParcelFileDescriptor writeFd) {
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                int minBuf = AudioRecord.getMinBufferSize(
                        GovorunBinderClient.SAMPLE_RATE_HZ,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
                int bufferSize = Math.max(minBuf * 2, 4096);
                AudioRecord recorder = null;
                FileOutputStream out = null;
                try {
                    recorder = new AudioRecord(
                            MediaRecorder.AudioSource.VOICE_RECOGNITION,
                            GovorunBinderClient.SAMPLE_RATE_HZ,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            bufferSize);
                    if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                        toast(context, "Нет доступа к микрофону");
                        stopDictation(context, false);
                        return;
                    }
                    out = new FileOutputStream(writeFd.getFileDescriptor());
                    byte[] chunk = new byte[3200]; // 100 ms @ 16 kHz mono 16-bit
                    recorder.startRecording();
                    while (RECORDING.get()) {
                        int read = recorder.read(chunk, 0, chunk.length);
                        if (read > 0) {
                            out.write(chunk, 0, read);
                        } else if (read < 0) {
                            break;
                        }
                    }
                    out.flush();
                } catch (SecurityException se) {
                    toast(context, "Выдайте PixelBoard разрешение на микрофон");
                } catch (Throwable t) {
                    if (RECORDING.get()) {
                        Log.w(TAG, "Audio capture stopped: " + t.getMessage());
                    }
                } finally {
                    if (recorder != null) {
                        try {
                            recorder.stop();
                        } catch (Throwable ignored) {
                        }
                        try {
                            recorder.release();
                        } catch (Throwable ignored) {
                        }
                    }
                    if (out != null) {
                        try {
                            out.close();
                        } catch (IOException ignored) {
                        }
                    }
                    try {
                        writeFd.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        }, "PixelBoardGovorunAudio");
        audioThread = worker;
        worker.start();
    }

    public static void stopDictation(Context context, boolean showToast) {
        RECORDING.set(false);
        ParcelFileDescriptor wfd = activeWriteFd;
        activeWriteFd = null;
        if (wfd != null) {
            try {
                wfd.close();
            } catch (IOException ignored) {
            }
        }
        GovorunBinderClient client = activeClient;
        String sid = activeSessionId;
        activeClient = null;
        activeSessionId = null;
        if (client != null) {
            if (sid != null && context != null) {
                client.cancel(context.getPackageName(), sid);
            }
            client.unbind();
        }
        audioThread = null;
        if (context != null) {
            GboardGovorunAccessPointRuntime.syncAccessPoint(context, false);
            if (showToast) {
                toast(context, "Говорун остановлен");
            }
        }
    }

    private static void commitRecognizedText(String text) {
        InputMethodService ime = activeImeRef.get();
        if (ime == null) {
            Log.w(TAG, "No active InputMethodService to commit text");
            return;
        }
        InputConnection ic = ime.getCurrentInputConnection();
        if (ic == null) {
            Log.w(TAG, "No active InputConnection to commit text");
            return;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        boolean needsLeadingSpace = before != null && before.length() > 0
                && !Character.isWhitespace(before.charAt(0));
        ic.commitText(needsLeadingSpace ? (" " + trimmed) : trimmed, 1);
    }

    private static void toast(final Context context, final String message) {
        if (context == null || message == null) {
            return;
        }
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {
                }
            }
        });
    }
}
