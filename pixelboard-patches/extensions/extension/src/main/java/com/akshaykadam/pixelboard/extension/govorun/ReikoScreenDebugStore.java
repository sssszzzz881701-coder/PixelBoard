package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilenameFilter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;

/**
 * Opt-in, OBVIOUS visual debug snapshots of the keyboard's own Window decorView (JPEG).
 * - Zero extra permissions (captures ONLY the IME's own window, never the host app).
 * - OFF by default; controlled by a prominent Settings toggle.
 * - Shows a clear, unmistakable mini camera badge ("● REC SNAP") in the top-left corner
 *   for ~450 ms whenever a snapshot is captured, so capture is NEVER silent or hidden.
 * - Ring buffer capped at 12 lightweight JPEGs (72% quality, max ~720px wide).
 */
public final class ReikoScreenDebugStore {
    private static final String FLAG_FILE = "reiko_screen_debug_enabled.txt";
    private static final String DIR_NAME = "reiko_screen_debug";
    private static final String TAG_BADGE = "reiko_snap_badge";
    private static final int MAX_SHOTS = 12;
    private static final long MIN_INTERVAL_MS = 1200L;
    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile long lastShotUptimeMs = 0L;

    private ReikoScreenDebugStore() {}

    private static Context deCtx(Context ctx) {
        if (ctx == null) return null;
        Context app = ctx.getApplicationContext();
        Context base = app != null ? app : ctx;
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                Context de = base.createDeviceProtectedStorageContext();
                if (de != null) return de;
            } catch (Throwable ignored) {}
        }
        return base;
    }

    private static File flagFile(Context ctx) {
        Context de = deCtx(ctx);
        if (de == null || de.getFilesDir() == null) return null;
        return new File(de.getFilesDir(), FLAG_FILE);
    }

    public static File getDebugDir(Context ctx) {
        Context de = deCtx(ctx);
        if (de == null || de.getFilesDir() == null) return null;
        File d = new File(de.getFilesDir(), DIR_NAME);
        if (!d.exists()) {
            try { d.mkdirs(); } catch (Throwable ignored) {}
        }
        return d;
    }

    private static volatile Boolean sCachedEnabled = null;

    public static boolean isEnabled(Context ctx) {
        Boolean cached = sCachedEnabled;
        if (cached != null) return cached;
        boolean res = false;
        try {
            File f = flagFile(ctx);
            if (f != null && f.exists()) {
                byte[] buf = new byte[8];
                FileInputStream fis = new FileInputStream(f);
                try {
                    int n = fis.read(buf);
                    if (n > 0) {
                        res = "1".equals(new String(buf, 0, n, StandardCharsets.UTF_8).trim());
                    }
                } finally {
                    try { fis.close(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        sCachedEnabled = res;
        return res;
    }

    public static void setEnabled(Context ctx, boolean enabled) {
        sCachedEnabled = enabled;
        try {
            File f = flagFile(ctx);
            if (f == null) return;
            FileOutputStream fos = new FileOutputStream(f, false);
            try {
                fos.write((enabled ? "1" : "0").getBytes(StandardCharsets.UTF_8));
                fos.flush();
            } finally {
                try { fos.close(); } catch (Throwable ignored) {}
            }
            if (ctx != null) {
                ReikoVoiceLogger.log(ctx, "SNAP_DBG", "enabled=" + enabled);
            }
        } catch (Throwable ignored) {}
    }

    public static File[] listShots(Context ctx) {
        File d = getDebugDir(ctx);
        if (d == null || !d.exists()) return new File[0];
        File[] arr = d.listFiles(new FilenameFilter() {
            @Override
            public boolean accept(File dir, String name) {
                return name != null && name.endsWith(".jpg");
            }
        });
        return arr == null ? new File[0] : arr;
    }

    public static int getSavedCount(Context ctx) {
        synchronized (LOCK) {
            return listShots(ctx).length;
        }
    }

    public static void clear(Context ctx) {
        synchronized (LOCK) {
            File[] shots = listShots(ctx);
            for (File f : shots) {
                try { f.delete(); } catch (Throwable ignored) {}
            }
        }
    }

    public static void captureLater(final Context ctx, final String reason, long delayMs) {
        if (ctx == null || !isEnabled(ctx)) return;
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                captureNow(ctx, reason);
            }
        }, Math.max(0L, delayMs));
    }

    public static void captureNow(final Context ctx, final String reason) {
        if (ctx == null || !isEnabled(ctx)) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastShotUptimeMs < MIN_INTERVAL_MS) return;
        lastShotUptimeMs = now;

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                try {
                    InputMethodService ime = GboardTrackpadRuntime.getCurrentIme();
                    if (ime == null || ime.getWindow() == null) return;
                    Window w = ime.getWindow().getWindow();
                    if (w == null) return;
                    View decorRaw = w.peekDecorView();
                    if (!(decorRaw instanceof ViewGroup)) return;
                    final ViewGroup decor = (ViewGroup) decorRaw;
                    int dw = decor.getWidth();
                    int dh = decor.getHeight();
                    if (dw <= 0 || dh <= 0) return;

                    // Downscale to max width 720px for tiny JPEG footprint
                    float scale = dw > 720 ? (720f / (float) dw) : 1f;
                    int bw = Math.max(1, Math.round(dw * scale));
                    int bh = Math.max(1, Math.round(dh * scale));

                    Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.RGB_565);
                    Canvas canvas = new Canvas(bmp);
                    canvas.scale(scale, scale);
                    decor.draw(canvas);

                    // Save asynchronously off the main thread
                    final Bitmap toSave = bmp;
                    final String safeReason = (reason == null ? "snap" : reason.replaceAll("[^a-zA-Z0-9_]", "_"));
                    Thread saver = new Thread(new Runnable() {
                        @Override
                        public void run() {
                            saveBitmap(ctx, toSave, safeReason);
                        }
                    }, "ReikoSnapSaver");
                    saver.setDaemon(true);
                    saver.start();

                    // Show an OBVIOUS visual shutter badge so the user always sees when a shot is taken
                    showObviousBadge(decor);
                } catch (Throwable t) {
                    try {
                        ReikoVoiceLogger.log(ctx, "ERR", "snap_capture: " + t.getMessage());
                    } catch (Throwable ignored) {}
                }
            }
        });
    }

    private static void showObviousBadge(final ViewGroup decor) {
        try {
            View old = decor.findViewWithTag(TAG_BADGE);
            if (old != null) decor.removeView(old);

            Context c = decor.getContext();
            float d = c.getResources().getDisplayMetrics().density;
            final TextView badge = new TextView(c);
            badge.setTag(TAG_BADGE);
            badge.setText("\u25CF \u0421\u041D\u0418\u041C\u041E\u041A \u041E\u0422\u041B\u0410\u0414\u041A\u0418");
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(10.5f);
            badge.setPadding(Math.round(8f * d), Math.round(3f * d), Math.round(8f * d), Math.round(3f * d));
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(12f * d);
            bg.setColor(Color.parseColor("#CCDC2626"));
            badge.setBackground(bg);

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM | Gravity.START;
            lp.leftMargin = Math.round(8f * d);
            lp.bottomMargin = Math.round(8f * d);
            if (Build.VERSION.SDK_INT >= 21) badge.setElevation(24f * d);
            decor.addView(badge, lp);

            MAIN.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try { decor.removeView(badge); } catch (Throwable ignored) {}
                }
            }, 520L);
        } catch (Throwable ignored) {}
    }

    private static void saveBitmap(Context ctx, Bitmap bmp, String reason) {
        synchronized (LOCK) {
            try {
                File dir = getDebugDir(ctx);
                if (dir == null) return;
                String stamp = new SimpleDateFormat("HHmmss_SSS", Locale.US).format(new Date());
                File out = new File(dir, "shot_" + stamp + "_" + reason + ".jpg");
                FileOutputStream fos = new FileOutputStream(out, false);
                try {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 72, fos);
                    fos.flush();
                } finally {
                    try { fos.close(); } catch (Throwable ignored) {}
                }
                ReikoVoiceLogger.log(ctx, "SNAP_DBG", "saved=" + out.getName() + " bytes=" + out.length());

                // Rotate ring buffer
                File[] arr = listShots(ctx);
                if (arr.length > MAX_SHOTS) {
                    Arrays.sort(arr, new Comparator<File>() {
                        @Override
                        public int compare(File a, File b) {
                            return Long.compare(a.lastModified(), b.lastModified());
                        }
                    });
                    for (int i = 0; i < arr.length - MAX_SHOTS; i++) {
                        try { arr[i].delete(); } catch (Throwable ignored) {}
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                try { bmp.recycle(); } catch (Throwable ignored) {}
            }
        }
    }
}
