package com.akshaykadam.pixelboard.extension.govorun;

import android.app.Activity;
import android.app.ActivityOptions;
import android.os.Build;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;
import com.govorun.api.v1.IRecognitionService;

import java.io.File;

/**
 * Reiko v2.0.0-alpha.2 unified voice router:
 * - Direct AIDL v1 bind & authorization flow for Govorun 2 (com.govorun.lite).
 * - Direct download/status wiring for open-weight GigaAM-v4 RNN-T INT8 (Option A).
 * - Dynamic mic emblem lookup via ReikoMicBadgeFactory.
 */
public final class ReikoVoiceRouter {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ReikoVoiceRouter() {}

    public static Drawable getCurrentMicIcon(Context context, boolean active) {
        String engine = GboardVoiceSelectorSettings.getActiveEngine(context);
        return ReikoMicBadgeFactory.createMicIcon(context, engine, active);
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

    public static void requestGovorunAuthorization(final Context context, final Runnable onDone) {
        if (context == null) return;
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
                    if (proto != ReikoGovorunApiContract.PROTOCOL_VERSION) {
                        toast(appCtx, ReikoGovorunApiContract.formatError(
                                ReikoGovorunApiContract.ERROR_UNSUPPORTED_VERSION,
                                "v" + proto));
                        return;
                    }
                    String pkg = appCtx.getPackageName();
                    int auth = api.getAuthorizationStatus(pkg);
                    if (auth == ReikoGovorunApiContract.AUTHORIZATION_GRANTED) {
                        toast(appCtx, "Говорун 2 API v1: доступ уже разрешён ✓");
                    } else {
                        PendingIntent pi = api.createAuthorizationRequest(pkg);
                        if (pi != null) {
                            toast(appCtx, "Открываю запрос разрешения Говоруна…");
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
                            } catch (Throwable balErr) {
                                pi.send();
                            }
                        } else {
                            toast(appCtx, ReikoGovorunApiContract.formatError(
                                    ReikoGovorunApiContract.ERROR_UNAUTHORIZED,
                                    "пустой PendingIntent"));
                        }
                    }
                } catch (Throwable t) {
                    toast(appCtx, "Ошибка AIDL Говоруна: " + t.getMessage());
                } finally {
                    final ServiceConnection c = connHolder[0];
                    MAIN.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            safeUnbind(appCtx, c);
                        }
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
        try {
            ctx.unbindService(conn);
        } catch (Throwable ignored) {}
    }

    private static void toast(final Context ctx, final String msg) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
            }
        });
    }
}
