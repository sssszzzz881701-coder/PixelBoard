package com.akshaykadam.pixelboard.extension.govorun;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * ColorOS 17 Fluid Cloud / Android 16-17 Live Updates controller for Reiko voice recording (29.15).
 * - Expanded card: elapsed time, recognized word count, active ASR/AI model.
 * - Collapsed pill: configurable Timer (Chronometer) vs Words/Model (setShortCriticalText).
 * - Hold-to-talk smart dictation: custom monochrome И✨ icon + 60s countdown chronometer + red warning state in final 5s.
 */
public final class ReikoFluidCloudController {
    private static final String CHANNEL_ID = "reiko_voice_fluid_silent_v3";
    private static final int NOTIF_ID = 4925;

    private static final String ACTION_STOP = "com.rpixlboard.keyboard.prebeta.action.FLUID_VOICE_STOP";
    private static final String ACTION_CANCEL = "com.rpixlboard.keyboard.prebeta.action.FLUID_VOICE_CANCEL";

    private static final int COLOR_ACCENT = Color.parseColor("#A855F7");
    private static final int COLOR_GLOW = Color.parseColor("#7C3AED");
    private static final int COLOR_STOP_BG = Color.parseColor("#9333EA");
    private static final int COLOR_DECODING = Color.parseColor("#E879F9");
    private static final int COLOR_WARNING_RED = Color.parseColor("#EF4444");

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static boolean receiverRegistered;
    private static Context registeredCtx;
    private static boolean active;
    private static volatile boolean promotedLiveActive = false;
    private static boolean decodingActive;

    public static boolean isPromotedActive() {
        return active && promotedLiveActive;
    }

    public static String formatWordsRu(int count) {
        int n = Math.abs(count);
        int mod100 = n % 100;
        int mod10 = n % 10;
        if (mod100 >= 11 && mod100 <= 14) return count + " слов";
        if (mod10 == 1) return count + " слово";
        if (mod10 >= 2 && mod10 <= 4) return count + " слова";
        return count + " слов";
    }
    private static long startWallMs;
    private static volatile int currentWordCount = 0;
    private static volatile String currentModelLabel = "GigaAM-v4";
    private static volatile boolean holdSmartMode = false;
    private static volatile boolean holdLockedMode = false;
    private static volatile long holdDeadlineWallMs = 0L;
    private static volatile boolean warningRedMode = false;
    private static volatile long lastUpdatePostedMs = 0L;

    private static final BroadcastReceiver ACTION_RECEIVER = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String act = intent.getAction();
            if (ACTION_STOP.equals(act)) {
                ReikoVoiceLogger.log(context, "FLUID", "action_stop");
                ReikoVoiceRouter.stopGovorunDictation("Распознаю…", false);
            } else if (ACTION_CANCEL.equals(act)) {
                ReikoVoiceLogger.log(context, "FLUID", "action_cancel");
                ReikoVoiceRouter.cancelActiveDictation();
            }
        }
    };

    private ReikoFluidCloudController() {}

    public static boolean showListeningSync(Context ctx) {
        return showListeningSync(ctx, false, 0L, "GigaAM-v4");
    }

    public static boolean showListeningSync(Context ctx, boolean isHoldSmart, long countdownMs, String modelLabel) {
        if (ctx == null) return false;
        final Context appCtx = ctx.getApplicationContext();
        try {
            ensureChannel(appCtx);
            ensureReceiver(appCtx);
            startWallMs = System.currentTimeMillis();
            holdSmartMode = isHoldSmart;
            holdLockedMode = false;
            holdDeadlineWallMs = (isHoldSmart && countdownMs > 0L) ? (startWallMs + countdownMs) : 0L;
            warningRedMode = false;
            currentWordCount = 0;
            currentModelLabel = (modelLabel != null && !modelLabel.trim().isEmpty()) ? modelLabel.trim() : "GigaAM-v4";
            lastUpdatePostedMs = SystemClock.uptimeMillis();
            boolean promotedAllowed = canPostPromoted(appCtx);
            boolean ok = postNotification(appCtx, false, true);
            active = ok;
            promotedLiveActive = ok && promotedAllowed;
            decodingActive = false;
            ReikoVoiceLogger.log(appCtx, "FLUID", "show_listening posted=" + ok
                    + " promoted_allowed=" + promotedAllowed
                    + " hold_smart=" + isHoldSmart
                    + " model=" + currentModelLabel);
            return ok && promotedAllowed;
        } catch (Throwable t) {
            active = false;
            ReikoVoiceLogger.log(appCtx, "FLUID", "show_err=" + t.getClass().getSimpleName());
            return false;
        }
    }

    public static void showListening(Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                showListeningSync(appCtx);
            }
        });
    }

    public static void updateLiveStats(final Context ctx, final int wordCount, final String modelLabel) {
        if (ctx == null) return;
        final int safeWords = wordCount < 0 ? currentWordCount : wordCount;
        final String safeModel = (modelLabel != null && !modelLabel.trim().isEmpty()) ? modelLabel.trim() : currentModelLabel;
        final boolean modelChanged = !safeModel.equals(currentModelLabel);
        long now = SystemClock.uptimeMillis();
        if (safeWords == currentWordCount && !modelChanged) return;
        // 29.30: Immediate capsule flip when switching model (TinyASR -> Tiny+Giga)
        if (!modelChanged && (now - lastUpdatePostedMs < 420L)) return;
        lastUpdatePostedMs = now;
        currentWordCount = safeWords;
        currentModelLabel = safeModel;
        final Context appCtx = ctx.getApplicationContext();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!active || decodingActive) return;
                try {
                    postNotification(appCtx, false, true);
                } catch (Throwable ignored) {}
            }
        });
    }

    public static void setHoldLocked(final Context ctx, final boolean locked) {
        if (ctx == null) return;
        if (holdLockedMode == locked) return;
        holdLockedMode = locked;
        final Context appCtx = ctx.getApplicationContext();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!active || decodingActive) return;
                try {
                    postNotification(appCtx, false, true);
                    ReikoVoiceLogger.log(appCtx, "FLUID", "hold_locked=" + locked);
                } catch (Throwable ignored) {}
            }
        });
    }

    public static void setWarningRed(final Context ctx, final boolean red) {
        if (ctx == null) return;
        if (warningRedMode == red) return;
        warningRedMode = red;
        final Context appCtx = ctx.getApplicationContext();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!active || decodingActive) return;
                try {
                    postNotification(appCtx, false, true);
                    ReikoVoiceLogger.log(appCtx, "FLUID", "warning_red=" + red);
                } catch (Throwable ignored) {}
            }
        });
    }

    public static void showDecoding(Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!active || decodingActive) return;
                decodingActive = true;
                warningRedMode = false;
                try {
                    postNotification(appCtx, true, true);
                    ReikoVoiceLogger.log(appCtx, "FLUID", "show_decoding");
                } catch (Throwable t) {
                    ReikoVoiceLogger.log(appCtx, "FLUID", "decode_err=" + t.getClass().getSimpleName());
                }
            }
        });
    }

    public static void hide(Context ctx) {
        final Context target = ctx != null ? ctx.getApplicationContext() : registeredCtx;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                active = false;
                promotedLiveActive = false;
                decodingActive = false;
                holdSmartMode = false;
                holdLockedMode = false;
                warningRedMode = false;
                holdDeadlineWallMs = 0L;
                currentWordCount = 0;
                if (target != null) {
                    try {
                        NotificationManager nm = (NotificationManager) target.getSystemService(Context.NOTIFICATION_SERVICE);
                        if (nm != null) nm.cancel(NOTIF_ID);
                    } catch (Throwable ignored) {}
                }
            }
        });
    }

    private static boolean canPostPromoted(Context ctx) {
        if (ctx == null || Build.VERSION.SDK_INT < 36) return false;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return false;
            Method m = NotificationManager.class.getMethod("canPostPromotedNotifications");
            Object res = m.invoke(nm);
            return Boolean.TRUE.equals(res);
        } catch (Throwable t) {
            return false;
        }
    }

    private static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel existing = nm.getNotificationChannel(CHANNEL_ID);
        if (existing != null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Голосовой ввод Рэйко Пребета (Fluid Cloud)",
                NotificationManager.IMPORTANCE_DEFAULT
        );
        ch.setDescription("Живой фиолетовый индикатор диктовки во Fluid Cloud");
        ch.setShowBadge(false);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
    }

    private static void ensureReceiver(Context ctx) {
        if (receiverRegistered) return;
        try {
            IntentFilter f = new IntentFilter();
            f.addAction(ACTION_STOP);
            f.addAction(ACTION_CANCEL);
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(ACTION_RECEIVER, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                ctx.registerReceiver(ACTION_RECEIVER, f);
            }
            registeredCtx = ctx;
            receiverRegistered = true;
        } catch (Throwable t) {
            ReikoVoiceLogger.log(ctx, "FLUID", "rx_err=" + t.getClass().getSimpleName());
        }
    }

    private static boolean postNotification(Context ctx, boolean decoding, boolean compactPhase) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return false;
        if (Build.VERSION.SDK_INT >= 24 && !nm.areNotificationsEnabled()) {
            ReikoVoiceLogger.log(ctx, "FLUID", "notifications_disabled");
            return false;
        }

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;

        Intent stopIntent = new Intent(ACTION_STOP).setPackage(ctx.getPackageName());
        Intent cancelIntent = new Intent(ACTION_CANCEL).setPackage(ctx.getPackageName());
        PendingIntent stopPi = PendingIntent.getBroadcast(ctx, 11, stopIntent, flags);
        PendingIntent cancelPi = PendingIntent.getBroadcast(ctx, 12, cancelIntent, flags);

        Icon smallIcon = holdSmartMode ? buildAiSparkleSmallIcon() : buildPurpleWaveIcon(decoding);
        Icon largeIcon = holdSmartMode ? buildAiSparkleBadgeIcon(decoding, warningRedMode) : buildPurpleBadgeIcon(decoding);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(ctx, CHANNEL_ID);
        } else {
            b = new Notification.Builder(ctx);
        }

        String modelInfo = (currentModelLabel != null && !currentModelLabel.isEmpty()) ? currentModelLabel : "GigaAM-v4";
        int wc = currentWordCount;
        String wordsPart = wc > 0 ? formatWordsRu(wc) : "ожидание речи";

        String title;
        String text;
        String chipText = null;
        boolean useChrono;
        boolean countDown = false;
        long whenMs = startWallMs > 0L ? startWallMs : System.currentTimeMillis();
        int accentColor;

        if (holdSmartMode) {
            if (decoding) {
                title = "И✨ Улучшаю текст…";
                text = "Корректор · " + modelInfo;
                chipText = "И✨…";
                useChrono = false;
                accentColor = COLOR_DECODING;
            } else if (warningRedMode) {
                title = (holdLockedMode ? "🔒 " : "И✨ ") + "Скоро автостоп!";
                text = holdLockedMode
                        ? "Осталось ≤ 20 сек · тап по микрофону для вставки"
                        : "Осталось ≤ 20 сек · отпустите для вставки";
                useChrono = true;
                countDown = true;
                whenMs = holdDeadlineWallMs > 0L ? holdDeadlineWallMs : (System.currentTimeMillis() + 20000L);
                accentColor = COLOR_WARNING_RED;
            } else {
                title = (holdLockedMode ? "🔒 " : "И✨ ") + modelInfo + (wc > 0 ? (" · " + formatWordsRu(wc)) : "");
                text = holdLockedMode
                        ? "Зафиксировано · тап по микрофону для стопа"
                        : "Удерживайте или ↑ на замочек";
                useChrono = true;
                countDown = true;
                whenMs = holdDeadlineWallMs > 0L ? holdDeadlineWallMs : (System.currentTimeMillis() + 120000L);
                accentColor = COLOR_ACCENT;
            }
        } else {
            String pillMode = GboardVoiceSelectorSettings.getFluidPillMode(ctx);
            boolean wordsPill = GboardVoiceSelectorSettings.FLUID_PILL_WORDS_MODEL.equals(pillMode);
            if (decoding) {
                title = "Распознаю речь…";
                text = "Финализация · " + modelInfo;
                chipText = "Расп.";
                useChrono = false;
                accentColor = COLOR_DECODING;
            } else {
                title = "Рэйко β · " + wordsPart;
                text = "Модель: " + modelInfo;
                accentColor = COLOR_ACCENT;
                if (wordsPill) {
                    useChrono = false;
                    String shortTag = (modelInfo != null && modelInfo.contains("TinyASR")) ? "Tiny" : "GA-v4";
                    chipText = wc > 0 ? (wc + " сл") : shortTag;
                } else {
                    useChrono = true;
                    chipText = null;
                }
            }
        }

        b.setSmallIcon(smallIcon)
                .setLargeIcon(largeIcon)
                .setColor(accentColor)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(true)
                .setWhen(whenMs)
                .setUsesChronometer(useChrono)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setPriority(Notification.PRIORITY_HIGH);

        if (Build.VERSION.SDK_INT >= 24 && useChrono) {
            b.setChronometerCountDown(countDown);
        }

        if (Build.VERSION.SDK_INT >= 26) {
            b.setColorized(warningRedMode);
        }

        Bundle extras = new Bundle();
        extras.putBoolean("android.requestPromotedOngoing", true);
        extras.putBoolean("reiko_fluid_compact", compactPhase);
        b.addExtras(extras);

        try {
            Method setPromoted = Notification.Builder.class.getMethod("setRequestPromotedOngoing", boolean.class);
            setPromoted.invoke(b, true);
        } catch (Throwable ignored) {}

        if (chipText != null) {
            try {
                Method setShort = Notification.Builder.class.getMethod("setShortCriticalText", CharSequence.class);
                setShort.invoke(b, chipText);
            } catch (Throwable ignored) {}
        }

        if (!decoding) {
            Notification.Action stopAct = new Notification.Action.Builder(null, "Стоп", stopPi).build();
            Notification.Action cancelAct = new Notification.Action.Builder(null, "Отмена", cancelPi).build();
            b.addAction(stopAct);
            b.addAction(cancelAct);
        }

        if (!compactPhase && Build.VERSION.SDK_INT >= 35) {
            try {
                Class<?> styleCls = Class.forName("android.app.Notification$ProgressStyle");
                Class<?> segCls = Class.forName("android.app.Notification$ProgressStyle$Segment");
                Object styleObj = styleCls.getDeclaredConstructor().newInstance();
                Constructor<?> segCtor = segCls.getConstructor(int.class);
                Method setSegColor = segCls.getMethod("setColor", int.class);
                Object seg1 = segCtor.newInstance(100);
                setSegColor.invoke(seg1, accentColor);
                java.util.List<Object> segs = java.util.Collections.singletonList(seg1);
                styleCls.getMethod("setProgressSegments", java.util.List.class).invoke(styleObj, segs);
                styleCls.getMethod("setProgress", int.class).invoke(styleObj, decoding ? 90 : 35);
                styleCls.getMethod("setProgressIndeterminate", boolean.class).invoke(styleObj, decoding);
                styleCls.getMethod("setProgressTrackerIcon", Icon.class).invoke(styleObj, largeIcon);
                b.setStyle((Notification.Style) styleObj);
            } catch (Throwable ignored) {}
        }

        nm.notify(NOTIF_ID, b.build());
        return true;
    }

    private static Icon buildAiSparkleSmallIcon() {
        int s = 64;
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        p.setTextSize(s * 0.64f);
        p.setTextAlign(Paint.Align.LEFT);
        c.drawText("И", s * 0.08f, s * 0.76f, p);

        // Crisp 4-point sparkle on top-right
        drawSparkle(c, p, s * 0.76f, s * 0.30f, s * 0.20f);
        drawSparkle(c, p, s * 0.84f, s * 0.64f, s * 0.10f);
        return Icon.createWithBitmap(bmp);
    }

    private static void drawSparkle(Canvas c, Paint p, float cx, float cy, float r) {
        Path path = new Path();
        float in = r * 0.28f;
        path.moveTo(cx, cy - r);
        path.quadTo(cx + in * 0.35f, cy - in * 0.35f, cx + r, cy);
        path.quadTo(cx + in * 0.35f, cy + in * 0.35f, cx, cy + r);
        path.quadTo(cx - in * 0.35f, cy + in * 0.35f, cx - r, cy);
        path.quadTo(cx - in * 0.35f, cy - in * 0.35f, cx, cy - r);
        path.close();
        c.drawPath(path, p);
    }

    private static Icon buildAiSparkleBadgeIcon(boolean decoding, boolean warningRed) {
        int s = 96;
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        int bgCol = warningRed ? COLOR_WARNING_RED : (decoding ? COLOR_DECODING : COLOR_STOP_BG);
        int haloCol = warningRed ? Color.parseColor("#88EF4444")
                : (decoding ? Color.parseColor("#88E879F9") : Color.parseColor("#88A855F7"));

        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(s / 2f, s / 2f, s * 0.49f, haloCol, Color.TRANSPARENT, Shader.TileMode.CLAMP));
        c.drawCircle(s / 2f, s / 2f, s * 0.49f, glow);

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(bgCol);
        bg.setStyle(Paint.Style.FILL);
        c.drawCircle(s / 2f, s / 2f, s * 0.40f, bg);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        p.setTextSize(s * 0.44f);
        p.setTextAlign(Paint.Align.LEFT);
        c.drawText("И", s * 0.24f, s * 0.66f, p);
        drawSparkle(c, p, s * 0.66f, s * 0.36f, s * 0.14f);
        return Icon.createWithBitmap(bmp);
    }

    private static Icon buildPurpleWaveIcon(boolean decoding) {
        int s = 64;
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setStyle(Paint.Style.FILL);
        float cx = s / 2f;
        RectF cap = new RectF(cx - s * 0.16f, s * 0.12f, cx + s * 0.16f, s * 0.56f);
        c.drawRoundRect(cap, s * 0.16f, s * 0.16f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.085f);
        p.setStrokeCap(Paint.Cap.ROUND);
        RectF arc = new RectF(cx - s * 0.27f, s * 0.26f, cx + s * 0.27f, s * 0.68f);
        c.drawArc(arc, 0f, 180f, false, p);
        c.drawLine(cx, s * 0.68f, cx, s * 0.85f, p);
        c.drawLine(cx - s * 0.18f, s * 0.85f, cx + s * 0.18f, s * 0.85f, p);
        return Icon.createWithBitmap(bmp);
    }

    private static Icon buildPurpleBadgeIcon(boolean decoding) {
        int s = 96;
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(
                s / 2f, s / 2f, s * 0.49f,
                decoding ? Color.parseColor("#88E879F9") : Color.parseColor("#88A855F7"),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP));
        c.drawCircle(s / 2f, s / 2f, s * 0.49f, glow);

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(decoding ? COLOR_DECODING : COLOR_STOP_BG);
        bg.setStyle(Paint.Style.FILL);
        c.drawCircle(s / 2f, s / 2f, s * 0.40f, bg);

        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setColor(COLOR_GLOW);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(s * 0.03f);
        c.drawCircle(s / 2f, s / 2f, s * 0.40f, ring);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setStyle(Paint.Style.FILL);
        float cx = s / 2f;
        RectF cap = new RectF(cx - s * 0.10f, s * 0.24f, cx + s * 0.10f, s * 0.52f);
        c.drawRoundRect(cap, s * 0.10f, s * 0.10f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.055f);
        p.setStrokeCap(Paint.Cap.ROUND);
        RectF arc = new RectF(cx - s * 0.17f, s * 0.35f, cx + s * 0.17f, s * 0.62f);
        c.drawArc(arc, 0f, 180f, false, p);
        c.drawLine(cx, s * 0.62f, cx, s * 0.73f, p);
        c.drawLine(cx - s * 0.11f, s * 0.73f, cx + s * 0.11f, s * 0.73f, p);
        return Icon.createWithBitmap(bmp);
    }
}
