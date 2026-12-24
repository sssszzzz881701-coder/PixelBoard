package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * PixelBoard 1.4.2-voice-step4-eva14-0925-1 floating dictation pill attached directly inside the IME Window decorView:
 * - Zero extra permissions (no SYSTEM_ALERT_WINDOW).
 * - Guaranteed inside the keyboard touchable region so Cancel (x) and Stop buttons always work.
 * - Shows live RMS oscillogram, recording timer (0:00...), cancel (x) and stop buttons.
 * - Also provides crisp haptic feedback helpers for start / stop / cancel.
 */
public final class ReikoVoicePillOverlay {
    public static final int HAPTIC_START = 1;
    public static final int HAPTIC_STOP = 2;
    public static final int HAPTIC_CANCEL = 3;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String TAG_PILL = "reiko_voice_pill_eva14";

    private static ViewGroup currentHost;
    private static LinearLayout currentPill;
    private static WaveformView currentWaveform;
    private static TextView currentTimerView;
    private static View currentStopBtn;

    private static boolean showing;
    private static boolean decodingMode;
    private static long recordingStartMs;
    private static volatile int latestRms;

    private static final Runnable TICK_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            if (!showing || currentPill == null) return;
            if (!decodingMode && currentTimerView != null) {
                long sec = Math.max(0L, (SystemClock.uptimeMillis() - recordingStartMs) / 1000L);
                long m = sec / 60L;
                long s = sec % 60L;
                currentTimerView.setText(m + ":" + (s < 10 ? "0" : "") + s);
            }
            if (currentWaveform != null) {
                currentWaveform.stepAndInvalidate(latestRms, decodingMode);
            }
            MAIN.postDelayed(this, 45L);
        }
    };

    private ReikoVoicePillOverlay() {}

    public static void haptic(final Context ctx, final int kind) {
        if (ctx == null) return;
        try {
            Vibrator v = null;
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager vm = (VibratorManager) ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                if (vm != null) v = vm.getDefaultVibrator();
            } else {
                v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (v != null && v.hasVibrator()) {
                long dur = kind == HAPTIC_START ? 22L : (kind == HAPTIC_CANCEL ? 30L : 16L);
                int amp = kind == HAPTIC_START ? 190 : (kind == HAPTIC_CANCEL ? 150 : 140);
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createOneShot(dur, amp));
                } else {
                    v.vibrate(dur);
                }
                return;
            }
        } catch (Throwable ignored) {}
        try {
            View pill = currentPill;
            if (pill != null) {
                pill.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
        } catch (Throwable ignored) {}
    }

    public static void updateRms(int rms) {
        if (rms < 0) rms = 0;
        if (rms > 16000) rms = 16000;
        latestRms = rms;
    }

    public static void showListening(final Context fallbackCtx) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                haptic(fallbackCtx, HAPTIC_START);
                recordingStartMs = SystemClock.uptimeMillis();
                decodingMode = false;
                latestRms = 0;
                showing = true;
                boolean fluidPosted = ReikoFluidCloudController.showListeningSync(fallbackCtx);
                if (fluidPosted) {
                    removeCurrentPill();
                    MAIN.removeCallbacks(TICK_RUNNABLE);
                    ReikoScreenDebugStore.captureLater(fallbackCtx, "fluid_pill", 350L);
                    return;
                }
                attachAndStyle(fallbackCtx);
                if (currentTimerView != null) {
                    currentTimerView.setText("0:00");
                }
                if (currentStopBtn != null) {
                    currentStopBtn.setVisibility(View.VISIBLE);
                }
                MAIN.removeCallbacks(TICK_RUNNABLE);
                MAIN.post(TICK_RUNNABLE);
                ReikoScreenDebugStore.captureLater(fallbackCtx, "pill", 350L);
            }
        });
    }

    public static void showDecoding(final Context fallbackCtx) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!showing && currentPill == null) {
                    return;
                }
                ReikoFluidCloudController.showDecoding(fallbackCtx);
                if (currentPill == null) {
                    return;
                }
                decodingMode = true;
                latestRms = 0;
                if (currentTimerView != null) {
                    currentTimerView.setText("Распознаю…");
                }
                if (currentStopBtn != null) {
                    currentStopBtn.setVisibility(View.GONE);
                }
            }
        });
    }

    public static void hide() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                showing = false;
                decodingMode = false;
                latestRms = 0;
                MAIN.removeCallbacks(TICK_RUNNABLE);
                ReikoFluidCloudController.hide(currentHost != null ? currentHost.getContext() : null);
                removeCurrentPill();
            }
        });
    }

    private static void removeCurrentPill() {
        try {
            if (currentHost != null && currentPill != null) {
                currentHost.removeView(currentPill);
            }
        } catch (Throwable ignored) {}
        try {
            if (currentHost != null) {
                View stray = currentHost.findViewWithTag(TAG_PILL);
                while (stray != null) {
                    currentHost.removeView(stray);
                    stray = currentHost.findViewWithTag(TAG_PILL);
                }
            }
        } catch (Throwable ignored) {}
        currentPill = null;
        currentWaveform = null;
        currentTimerView = null;
        currentStopBtn = null;
        currentHost = null;
    }

    private static void attachAndStyle(Context fallbackCtx) {
        InputMethodService ime = GboardTrackpadRuntime.getCurrentIme();
        if (ime == null || ime.getWindow() == null) return;
        Window w = ime.getWindow().getWindow();
        if (w == null) return;
        View decorRaw = w.getDecorView();
        if (!(decorRaw instanceof ViewGroup)) return;
        ViewGroup decor = (ViewGroup) decorRaw;

        removeCurrentPill();

        final Context ctx = ime;
        final float d = ctx.getResources().getDisplayMetrics().density;

        int pillHeightPx = Math.round(40f * d);
        int topMarginPx = computeAnchorTopInDecor(w, decor, pillHeightPx, d);

        LinearLayout pill = new LinearLayout(ctx);
        pill.setTag(TAG_PILL);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(Math.round(6f * d), Math.round(4f * d), Math.round(6f * d), Math.round(4f * d));
        if (Build.VERSION.SDK_INT >= 21) {
            pill.setElevation(8f * d);
        }

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(pillHeightPx / 2f);
        bg.setColor(Color.parseColor("#EE1B1F24"));
        bg.setStroke(Math.max(1, Math.round(1f * d)), Color.parseColor("#55A855F7"));
        pill.setBackground(bg);

        // Cancel button (x)
        TextView cancelBtn = new TextView(ctx);
        int btnSize = Math.round(30f * d);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(btnSize, btnSize);
        cancelBtn.setLayoutParams(cancelLp);
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setText("\u2715");
        cancelBtn.setTextColor(Color.parseColor("#FFE5E7EB"));
        cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        GradientDrawable cancelBg = new GradientDrawable();
        cancelBg.setShape(GradientDrawable.OVAL);
        cancelBg.setColor(Color.parseColor("#28FFFFFF"));
        cancelBtn.setBackground(cancelBg);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ReikoVoiceRouter.cancelActiveDictation();
            }
        });
        pill.addView(cancelBtn);

        // Live RMS waveform
        WaveformView wave = new WaveformView(ctx);
        LinearLayout.LayoutParams waveLp = new LinearLayout.LayoutParams(
                Math.round(78f * d), Math.round(24f * d));
        waveLp.leftMargin = Math.round(10f * d);
        waveLp.rightMargin = Math.round(8f * d);
        wave.setLayoutParams(waveLp);
        pill.addView(wave);

        // Timer / status text
        TextView timer = new TextView(ctx);
        LinearLayout.LayoutParams timerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timerLp.rightMargin = Math.round(10f * d);
        timer.setLayoutParams(timerLp);
        timer.setText("0:00");
        timer.setTextColor(Color.WHITE);
        timer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        timer.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        timer.setMinWidth(Math.round(38f * d));
        timer.setGravity(Gravity.CENTER);
        pill.addView(timer);

        // Stop button (blue circle with white square)
        StopIconView stopBtn = new StopIconView(ctx);
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(btnSize, btnSize);
        stopBtn.setLayoutParams(stopLp);
        GradientDrawable stopBg = new GradientDrawable();
        stopBg.setShape(GradientDrawable.OVAL);
        stopBg.setColor(Color.parseColor("#9333EA"));
        stopBtn.setBackground(stopBg);
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ReikoVoiceRouter.stopGovorunDictation("Распознаю…", false);
            }
        });
        pill.addView(stopBtn);

        // Tapping the pill body (waveform/timer) also stops & transcribes
        pill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!decodingMode) {
                    ReikoVoiceRouter.stopGovorunDictation("Распознаю…", false);
                }
            }
        });

        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, pillHeightPx, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        flp.topMargin = topMarginPx;

        decor.addView(pill, flp);
        currentHost = decor;
        currentPill = pill;
        currentWaveform = wave;
        currentTimerView = timer;
        currentStopBtn = stopBtn;
    }

    private static int computeAnchorTopInDecor(Window w, ViewGroup decor, int pillHeightPx, float d) {
        int[] dLoc = new int[2];
        decor.getLocationInWindow(dLoc);
        try {
            View inputArea = w.findViewById(android.R.id.inputArea);
            if (inputArea != null && inputArea.getHeight() > 0) {
                int[] aLoc = new int[2];
                inputArea.getLocationInWindow(aLoc);
                int topInDecor = (aLoc[1] - dLoc[1]) + Math.round(3f * d);
                if (topInDecor >= 0 && topInDecor < decor.getHeight() - pillHeightPx) {
                    return topInDecor;
                }
            }
        } catch (Throwable ignored) {}
        return Math.max(0, decor.getHeight() - Math.round(280f * d));
    }

    private static final class StopIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        StopIconView(Context context) {
            super(context);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float side = Math.min(w, h) * 0.34f;
            float cx = w / 2f;
            float cy = h / 2f;
            float r = side * 0.22f;
            rect.set(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f);
            canvas.drawRoundRect(rect, r, r, paint);
        }
    }

    private static final class WaveformView extends View {
        private static final int BAR_COUNT = 13;
        private final float[] levels = new float[BAR_COUNT];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float phase = 0f;

        WaveformView(Context context) {
            super(context);
            paint.setColor(Color.parseColor("#C084FC"));
            paint.setStyle(Paint.Style.FILL);
        }

        void stepAndInvalidate(int rms, boolean decoding) {
            phase += decoding ? 0.35f : 0.45f;
            if (decoding) {
                paint.setColor(Color.parseColor("#E879F9"));
                for (int i = 0; i < BAR_COUNT; i++) {
                    float target = 0.22f + 0.18f * (float) Math.sin(phase + i * 0.55f);
                    levels[i] = levels[i] * 0.65f + target * 0.35f;
                }
            } else {
                paint.setColor(Color.parseColor("#C084FC"));
                // Shift history left for smooth scrolling oscillogram feel
                for (int i = 0; i < BAR_COUNT - 1; i++) {
                    levels[i] = levels[i] * 0.40f + levels[i + 1] * 0.60f;
                }
                float norm = (float) Math.min(1.0, Math.sqrt(Math.max(0, rms) / 4500.0));
                float waveFloor = 0.12f + 0.05f * (float) Math.sin(phase);
                float next = Math.max(waveFloor, norm);
                levels[BAR_COUNT - 1] = next > levels[BAR_COUNT - 1]
                        ? next
                        : (levels[BAR_COUNT - 1] * 0.55f + next * 0.45f);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float step = w / BAR_COUNT;
            float barW = Math.max(2f, step * 0.54f);
            float cy = h / 2f;
            float maxHalf = h * 0.46f;
            float minHalf = Math.max(2f, h * 0.09f);
            float radius = barW / 2f;

            for (int i = 0; i < BAR_COUNT; i++) {
                float cx = i * step + step / 2f;
                float half = Math.max(minHalf, maxHalf * levels[i]);
                rect.set(cx - barW / 2f, cy - half, cx + barW / 2f, cy + half);
                canvas.drawRoundRect(rect, radius, radius, paint);
            }
        }
    }
}
