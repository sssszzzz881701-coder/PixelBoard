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
import android.graphics.RectF;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * ColorOS 17 Fluid Cloud / Android 16-17 Live Updates controller for Reiko voice recording.
 * - Uses Notification.Builder with android.requestPromotedOngoing=true (same proven pattern as StarForge Air).
 * - First ~5 seconds: expanded card with title, Chronometer timer, Stop & Cancel actions.
 * - After ~5 seconds: calm single update into compact ongoing capsule (no 900ms spam that flickers on ColorOS 17).
 * - Vivid purple-violet palette (#A855F7 / #C084FC / #9333EA).
 */
public final class ReikoFluidCloudController {
    private static final String CHANNEL_ID = "reiko_voice_fluid_v1";
    private static final int NOTIF_ID = 4925;

    private static final String ACTION_STOP = "com.rpixlboard.keyboard.action.FLUID_VOICE_STOP";
    private static final String ACTION_CANCEL = "com.rpixlboard.keyboard.action.FLUID_VOICE_CANCEL";

    private static final int COLOR_ACCENT = Color.parseColor("#A855F7");
    private static final int COLOR_STOP_BG = Color.parseColor("#9333EA");
    private static final int COLOR_BARS_LIGHT = Color.parseColor("#C084FC");
    private static final int COLOR_DECODING = Color.parseColor("#E879F9");

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static boolean receiverRegistered;
    private static Context registeredCtx;
    private static boolean active;
    private static boolean decodingActive;
    private static long startWallMs;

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

    private static final Runnable COLLAPSE_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            if (!active || registeredCtx == null) return;
            postNotification(registeredCtx, false, true);
        }
    };

    private ReikoFluidCloudController() {}

    public static boolean showListeningSync(Context ctx) {
        if (ctx == null) return false;
        final Context appCtx = ctx.getApplicationContext();
        try {
            ensureChannel(appCtx);
            ensureReceiver(appCtx);
            startWallMs = System.currentTimeMillis();
            boolean promotedAllowed = canPostPromoted(appCtx);
            boolean ok = postNotification(appCtx, false, false);
            active = ok;
            decodingActive = false;
            ReikoVoiceLogger.log(appCtx, "FLUID", "show_listening posted=" + ok + " promoted_allowed=" + promotedAllowed);
            MAIN.removeCallbacks(COLLAPSE_RUNNABLE);
            if (ok) {
                MAIN.postDelayed(COLLAPSE_RUNNABLE, 5000L);
            }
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

    public static void showDecoding(Context ctx) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!active || decodingActive) return;
                decodingActive = true;
                try {
                    MAIN.removeCallbacks(COLLAPSE_RUNNABLE);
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
                decodingActive = false;
                MAIN.removeCallbacks(COLLAPSE_RUNNABLE);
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
                "Голосовой ввод Рэйко (Fluid Cloud)",
                NotificationManager.IMPORTANCE_HIGH
        );
        ch.setDescription("Живой статус диктовки во Fluid Cloud");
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

        Icon smallIcon = buildPurpleWaveIcon(decoding, !compactPhase);
        Icon largeIcon = buildPurpleBadgeIcon(decoding);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(ctx, CHANNEL_ID);
        } else {
            b = new Notification.Builder(ctx);
        }

        String title = decoding ? "Распознаю речь…" : "Рэйко слушает";
        String text = decoding
                ? "GigaAM-v4 обрабатывает запись"
                : (compactPhase ? "Диктовка активна · нажми «Стоп»" : "Говори — запись идёт во Fluid Cloud");
        String chipText = decoding ? "Распозн." : "Запись";

        b.setSmallIcon(smallIcon)
                .setLargeIcon(largeIcon)
                .setColor(COLOR_ACCENT)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(compactPhase || decoding)
                .setShowWhen(true)
                .setWhen(startWallMs > 0L ? startWallMs : System.currentTimeMillis())
                .setUsesChronometer(!decoding)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setPriority(Notification.PRIORITY_MAX);

        if (Build.VERSION.SDK_INT >= 26) {
            b.setColorized(false);
        }

        Bundle extras = new Bundle();
        extras.putBoolean("android.requestPromotedOngoing", true);
        extras.putBoolean("reiko_fluid_compact", compactPhase);
        b.addExtras(extras);

        try {
            Method setPromoted = Notification.Builder.class.getMethod("setRequestPromotedOngoing", boolean.class);
            setPromoted.invoke(b, true);
        } catch (Throwable ignored) {}

        try {
            Method setShort = Notification.Builder.class.getMethod("setShortCriticalText", CharSequence.class);
            setShort.invoke(b, chipText);
        } catch (Throwable ignored) {}

        if (!decoding) {
            Notification.Action stopAct = new Notification.Action.Builder(null, "Стоп", stopPi).build();
            Notification.Action cancelAct = new Notification.Action.Builder(null, "Отмена", cancelPi).build();
            b.addAction(stopAct);
            b.addAction(cancelAct);
        }

        // Optional ProgressStyle for Android 16/17 promoted Live Update rendering on ColorOS 17
        if (!compactPhase && Build.VERSION.SDK_INT >= 35) {
            try {
                Class<?> styleCls = Class.forName("android.app.Notification$ProgressStyle");
                Class<?> segCls = Class.forName("android.app.Notification$ProgressStyle$Segment");
                Object styleObj = styleCls.getDeclaredConstructor().newInstance();
                Constructor<?> segCtor = segCls.getConstructor(int.class);
                Method setSegColor = segCls.getMethod("setColor", int.class);
                Object seg1 = segCtor.newInstance(100);
                setSegColor.invoke(seg1, decoding ? COLOR_DECODING : COLOR_ACCENT);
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

    private static Icon buildPurpleWaveIcon(boolean decoding, boolean tall) {
        int s = 64;
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setStyle(Paint.Style.FILL);
        float[] heights = decoding
                ? new float[]{0.35f, 0.55f, 0.42f, 0.60f, 0.35f}
                : (tall ? new float[]{0.32f, 0.66f, 0.90f, 0.62f, 0.36f} : new float[]{0.28f, 0.58f, 0.80f, 0.52f, 0.28f});
        float step = s / 5f;
        float barW = step * 0.55f;
        float cy = s / 2f;
        RectF r = new RectF();
        for (int i = 0; i < 5; i++) {
            float cx = i * step + step / 2f;
            float hh = (s * 0.42f) * heights[i];
            r.set(cx - barW / 2f, cy - hh, cx + barW / 2f, cy + hh);
            c.drawRoundRect(r, barW / 2f, barW / 2f, p);
        }
        return Icon.createWithBitmap(bmp);
    }

    private static Icon buildPurpleBadgeIcon(boolean decoding) {
        int s = 96;
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(decoding ? COLOR_DECODING : COLOR_STOP_BG);
        bg.setStyle(Paint.Style.FILL);
        c.drawCircle(s / 2f, s / 2f, s * 0.46f, bg);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setStyle(Paint.Style.FILL);
        float[] heights = decoding
                ? new float[]{0.30f, 0.58f, 0.42f, 0.58f, 0.30f}
                : new float[]{0.30f, 0.62f, 0.92f, 0.62f, 0.30f};
        float innerW = s * 0.54f;
        float startX = (s - innerW) / 2f;
        float step = innerW / 5f;
        float barW = step * 0.56f;
        float cy = s / 2f;
        RectF r = new RectF();
        for (int i = 0; i < 5; i++) {
            float cx = startX + i * step + step / 2f;
            float hh = (s * 0.28f) * heights[i];
            r.set(cx - barW / 2f, cy - hh, cx + barW / 2f, cy + hh);
            c.drawRoundRect(r, barW / 2f, barW / 2f, p);
        }
        return Icon.createWithBitmap(bmp);
    }
}
