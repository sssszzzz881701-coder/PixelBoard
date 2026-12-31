package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight UI tap & main-thread freeze/jank telemetry.
 * Privacy: NEVER logs typed characters, text labels, passwords, or clipboard contents.
 * Logs ONLY resource entry names (e.g. key_pos_header_clipboard), view class, press duration,
 * slow synchronous touch dispatch (>= 25 ms), and main-thread freeze stack traces (>= 120 ms).
 */
public final class ReikoUiTelemetry {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Thread MAIN_THREAD = Looper.getMainLooper().getThread();
    private static final ExecutorService CLIP_LOG_EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "ReikoClipTelemetry");
            t.setDaemon(true);
            return t;
        }
    });
    private static final long FREEZE_THRESHOLD_MS = 120L;
    private static final long SLOW_TOUCH_MS = 25L;

    private static volatile long lastDownUpTimeMs = 0L;
    private static volatile long lastClipTapMs = 0L;
    private static volatile String lastDownTarget = "unknown";
    private static volatile int lastDownX = 0;
    private static volatile int lastDownY = 0;

    private static final AtomicLong WATCHDOG_SEQ = new AtomicLong(0L);
    private static volatile long activeWatchdogSeq = 0L;
    private static volatile long activeWatchdogStartMs = 0L;
    private static volatile String activeWatchdogLabel = "";
    private static volatile Context activeWatchdogCtx;
    private static final AtomicBoolean WATCHDOG_ACK = new AtomicBoolean(true);
    private static final AtomicBoolean WATCHDOG_RUNNING = new AtomicBoolean(false);

    private static final Runnable WATCHDOG_PING = new Runnable() {
        @Override
        public void run() {
            WATCHDOG_ACK.set(true);
        }
    };

    private ReikoUiTelemetry() {}

    public static void onWindowTouchDown(Context ctx, View decor, MotionEvent event) {
        if (ctx == null || event == null) return;
        lastDownUpTimeMs = SystemClock.uptimeMillis();
        lastDownX = Math.round(event.getRawX());
        lastDownY = Math.round(event.getRawY());

        String target = describeHitView(decor, event.getX(), event.getY());
        lastDownTarget = target;
        ReikoVoiceLogger.incUiTap();
        if (target != null && target.toLowerCase().contains("clipboard")) {
            recordClipTap(ctx);
        }
        try {
            JSONObject d = new JSONObject()
                    .put("target", target)
                    .put("x", lastDownX)
                    .put("y", lastDownY);
            ReikoVoiceLogger.logEvent(ctx, "UI_TAP", "down", d);
        } catch (Throwable ignored) {}
    }

    public static void onWindowTouchUp(Context ctx, View decor, MotionEvent event, boolean cancelled) {
        if (ctx == null || event == null) return;
        long now = SystemClock.uptimeMillis();
        long pressMs = lastDownUpTimeMs > 0L ? Math.max(0L, now - lastDownUpTimeMs) : 0L;
        String target = lastDownTarget;
        try {
            JSONObject d = new JSONObject()
                    .put("target", target)
                    .put("press_ms", pressMs)
                    .put("cancel", cancelled);
            ReikoVoiceLogger.logEvent(ctx, "UI_TAP", cancelled ? "cancel" : "up", d);
        } catch (Throwable ignored) {}

        if (target != null && target.toLowerCase().contains("clipboard")) {
            recordClipOpen(ctx);
        }
        // Arm main-thread freeze watchdog after button release (catches clipboard / panel opening freezes!)
        armWatchdog(ctx.getApplicationContext(), target);
    }

    public static void recordTouchDispatchTime(Context ctx, int action, long elapsedMs) {
        if (ctx == null || elapsedMs < SLOW_TOUCH_MS || elapsedMs > 60_000L) return;
        ReikoVoiceLogger.incUiSlow();
        try {
            JSONObject d = new JSONObject()
                    .put("action", action)
                    .put("elapsed_ms", elapsedMs)
                    .put("target", lastDownTarget);
            ReikoVoiceLogger.logEvent(ctx, "UI_SLOW_TOUCH", "slow_dispatch", d);
        } catch (Throwable ignored) {}
    }

    public static void armWatchdog(final Context appCtx, final String label) {
        if (appCtx == null) return;
        final long seq = WATCHDOG_SEQ.incrementAndGet();
        activeWatchdogSeq = seq;
        activeWatchdogStartMs = SystemClock.uptimeMillis();
        activeWatchdogLabel = label == null ? "unknown" : label;
        activeWatchdogCtx = appCtx;
        WATCHDOG_ACK.set(false);
        MAIN.removeCallbacks(WATCHDOG_PING);
        MAIN.post(WATCHDOG_PING);

        if (WATCHDOG_RUNNING.compareAndSet(false, true)) {
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        while (true) {
                            Thread.sleep(FREEZE_THRESHOLD_MS);
                            if (WATCHDOG_ACK.get()) {
                                break;
                            }
                            long mySeq = activeWatchdogSeq;
                            long stalledMs = SystemClock.uptimeMillis() - activeWatchdogStartMs;
                            String myLabel = activeWatchdogLabel;
                            Context c = activeWatchdogCtx;
                            if (c != null && stalledMs >= FREEZE_THRESHOLD_MS) {
                                ReikoVoiceLogger.incUiFreeze();
                                JSONObject d = new JSONObject();
                                d.put("target", myLabel);
                                d.put("stalled_ms", stalledMs);
                                JSONArray frames = new JSONArray();
                                try {
                                    StackTraceElement[] st = MAIN_THREAD.getStackTrace();
                                    int limit = Math.min(st.length, 14);
                                    for (int i = 0; i < limit; i++) {
                                        frames.put(st[i].getClassName() + "." + st[i].getMethodName() + ":" + st[i].getLineNumber());
                                    }
                                } catch (Throwable ignored) {}
                                d.put("stack", frames);
                                ReikoVoiceLogger.logEvent(c, "UI_FREEZE", "main_thread_stall", d);
                            }
                            // Wait until either ack arrives or up to 1.5s extra to avoid spamming
                            long waited = 0L;
                            while (!WATCHDOG_ACK.get() && activeWatchdogSeq == mySeq && waited < 1500L) {
                                Thread.sleep(100L);
                                waited += 100L;
                            }
                            if (WATCHDOG_ACK.get()) {
                                long totalMs = SystemClock.uptimeMillis() - activeWatchdogStartMs;
                                if (c != null && totalMs >= FREEZE_THRESHOLD_MS) {
                                    JSONObject r = new JSONObject()
                                            .put("target", myLabel)
                                            .put("total_stall_ms", totalMs);
                                    ReikoVoiceLogger.logEvent(c, "UI_FREEZE", "recovered", r);
                                    ReikoScreenDebugStore.captureNow(c, "freeze");
                                }
                                break;
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        WATCHDOG_RUNNING.set(false);
                    }
                }
            }, "ReikoUiWatchdog");
            t.setDaemon(true);
            t.start();
        }
    }

    private static String describeHitView(View decor, float x, float y) {
        if (decor == null) return "no_decor";
        int[] dLoc = new int[2];
        decor.getLocationInWindow(dLoc);
        View best = findDeepestHit(decor, dLoc, x, y);
        if (best == null) return "none";

        // Walk up a couple of parents to find a meaningful resource ID if the leaf has none
        View named = best;
        String resName = null;
        for (int depth = 0; depth < 4 && named != null; depth++) {
            int id = named.getId();
            if (id != View.NO_ID) {
                try {
                    String candidate = named.getResources().getResourceEntryName(id);
                    if (candidate != null && !candidate.isEmpty()) {
                        resName = candidate;
                        break;
                    }
                } catch (Throwable ignored) {}
            }
            if (named.getParent() instanceof View) {
                named = (View) named.getParent();
            } else {
                break;
            }
        }
        String cls = best.getClass().getSimpleName();
        return (resName != null ? resName : "no_id") + "(" + cls + ")";
    }

    private static View findDeepestHit(View v, int[] dLoc, float x, float y) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getWidth() <= 0 || v.getHeight() <= 0) {
            return null;
        }
        int[] loc = new int[2];
        v.getLocationInWindow(loc);
        float left = loc[0] - dLoc[0];
        float top = loc[1] - dLoc[1];
        if (x < left || x > left + v.getWidth() || y < top || y > top + v.getHeight()) {
            return null;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                View hit = findDeepestHit(vg.getChildAt(i), dLoc, x, y);
                if (hit != null) return hit;
            }
        }
        return v;
    }

    private static void recordClipTap(Context ctx) {
        lastClipTapMs = SystemClock.uptimeMillis();
        final Context appCtx = ctx.getApplicationContext();
        CLIP_LOG_EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String clipKind = detectClipKind(appCtx);
                    ReikoVoiceLogger.logEvent(appCtx, "CLIP", "CLIP_TAP",
                            new JSONObject().put("clip_kind", clipKind));
                } catch (Throwable ignored) {}
            }
        });
    }

    private static void recordClipOpen(Context ctx) {
        final long dt = lastClipTapMs > 0L ? Math.max(0L, SystemClock.uptimeMillis() - lastClipTapMs) : -1L;
        final Context appCtx = ctx.getApplicationContext();
        CLIP_LOG_EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String clipKind = detectClipKind(appCtx);
                    ReikoVoiceLogger.logEvent(appCtx, "CLIP", "CLIP_OPEN",
                            new JSONObject().put("dt_ms", dt).put("clip_kind", clipKind));
                } catch (Throwable ignored) {}
            }
        });
    }

    private static String detectClipKind(Context ctx) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return "empty";
            android.content.ClipDescription desc = cm.getPrimaryClipDescription();
            if (desc == null) return "empty";
            if (desc.hasMimeType("image/*")) return "image";
            if (desc.hasMimeType("text/plain") || desc.hasMimeType("text/html")) return "text";
            return "other";
        } catch (Throwable t) {
            return "unknown";
        }
    }
}
