package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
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
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

/**
 * PixelBoard 1.4.2-voice-step4-eva15 integrated toolbar dictation pill:
 * - Anchors strictly inside the keyboard's top toolbar strip using live_mic coordinates
 *   (never floats at the top of the screen over the host app).
 * - Leaves the right-hand mic button completely uncovered and animates it in sync with voice RMS.
 * - Supports 3 switchable live-draft display modes from Settings:
 *   1) wave   : frameless/borderless small crisp text fading in/out directly over dimmed background wave.
 *   2) bubble : full-brightness wave in toolbar + translucent compact preview bubble right above toolbar.
 *   3) inline : full-brightness wave in toolbar (live draft is composed directly at cursor).
 */
public final class ReikoVoicePillOverlay {
    public static final int HAPTIC_START = 1;
    public static final int HAPTIC_STOP = 2;
    public static final int HAPTIC_CANCEL = 3;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String TAG_PILL = "reiko_voice_pill_eva15";
    private static final String TAG_BUBBLE = "reiko_voice_bubble_eva15";

    private static ViewGroup currentHost;
    private static LinearLayout currentPill;
    private static TextView currentBubble;
    private static MagicWaveTextView currentWaveView;
    private static TextView currentTimerView;
    private static View currentStopBtn;

    private static boolean showing;
    private static boolean decodingMode;
    private static long recordingStartMs;
    private static volatile int latestRms;
    private static String currentMode = GboardVoiceSelectorSettings.DRAFT_MODE_WAVE;
    private static String currentPartialText = "";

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
            if (currentWaveView != null) {
                currentWaveView.stepAndInvalidate(latestRms, decodingMode);
            }
            ReikoMicBadgeFactory.updateLivePulse(decodingMode ? 400 : latestRms);
            GboardTrackpadRuntime.invalidateLiveMic();
            MAIN.postDelayed(this, 45L);
        }
    };

    private ReikoVoicePillOverlay() {}

    public static boolean isShowing() {
        return showing && currentPill != null;
    }

    public static boolean isTouchOnPill(View decor, MotionEvent event) {
        View pill = currentPill;
        if (!showing || pill == null || !pill.isAttachedToWindow() || event == null) return false;
        int[] sLoc = new int[2];
        pill.getLocationOnScreen(sLoc);
        float rx = event.getRawX();
        float ry = event.getRawY();
        if (rx >= sLoc[0] && rx <= sLoc[0] + pill.getWidth()
                && ry >= sLoc[1] && ry <= sLoc[1] + pill.getHeight()) {
            return true;
        }
        if (decor != null) {
            int[] dLoc = new int[2];
            int[] pLoc = new int[2];
            decor.getLocationInWindow(dLoc);
            pill.getLocationInWindow(pLoc);
            float left = pLoc[0] - dLoc[0];
            float top = pLoc[1] - dLoc[1];
            float x = event.getX();
            float y = event.getY();
            return x >= left && x <= left + pill.getWidth()
                    && y >= top && y <= top + pill.getHeight();
        }
        return false;
    }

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

    public static void updatePartialText(final String text) {
        final String clean = text == null ? "" : text.trim();
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!showing) return;
                currentPartialText = clean;
                if (currentWaveView != null) {
                    currentWaveView.setOverlayText(clean);
                }
                if (currentBubble != null && GboardVoiceSelectorSettings.DRAFT_MODE_BUBBLE.equals(currentMode)) {
                    if (clean.isEmpty()) {
                        currentBubble.setVisibility(View.GONE);
                    } else {
                        currentBubble.setText(clean);
                        currentBubble.setVisibility(View.VISIBLE);
                    }
                }
            }
        });
    }

    public static void showListening(final Context fallbackCtx) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                haptic(fallbackCtx, HAPTIC_START);
                recordingStartMs = SystemClock.uptimeMillis();
                decodingMode = false;
                latestRms = 0;
                currentPartialText = "";
                currentMode = GboardVoiceSelectorSettings.getDraftDisplayMode(fallbackCtx);
                showing = true;
                attachAndStyle(fallbackCtx);
                if (currentTimerView != null) {
                    currentTimerView.setText("0:00");
                }
                if (currentStopBtn != null) {
                    currentStopBtn.setVisibility(View.VISIBLE);
                }
                GboardTrackpadRuntime.refreshLiveMicDrawable(fallbackCtx);
                MAIN.removeCallbacks(TICK_RUNNABLE);
                MAIN.post(TICK_RUNNABLE);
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
                decodingMode = true;
                latestRms = 0;
                if (currentTimerView != null) {
                    currentTimerView.setText("…");
                }
                if (currentWaveView != null) {
                    currentWaveView.setOverlayText("Распознаю…");
                }
                if (currentBubble != null && GboardVoiceSelectorSettings.DRAFT_MODE_BUBBLE.equals(currentMode)) {
                    currentBubble.setText(currentPartialText.isEmpty() ? "Распознаю…" : currentPartialText);
                    currentBubble.setVisibility(View.VISIBLE);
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
                currentPartialText = "";
                MAIN.removeCallbacks(TICK_RUNNABLE);
                ReikoMicBadgeFactory.resetLivePulse();
                removeCurrentViews();
                InputMethodService ime = GboardTrackpadRuntime.getCurrentIme();
                if (ime != null) {
                    GboardTrackpadRuntime.refreshLiveMicDrawable(ime);
                }
            }
        });
    }

    private static void removeCurrentViews() {
        try {
            if (currentHost != null && currentPill != null) {
                currentHost.removeView(currentPill);
            }
            if (currentHost != null && currentBubble != null) {
                currentHost.removeView(currentBubble);
            }
        } catch (Throwable ignored) {}
        try {
            if (currentHost != null) {
                View stray = currentHost.findViewWithTag(TAG_PILL);
                while (stray != null) {
                    currentHost.removeView(stray);
                    stray = currentHost.findViewWithTag(TAG_PILL);
                }
                View strayB = currentHost.findViewWithTag(TAG_BUBBLE);
                while (strayB != null) {
                    currentHost.removeView(strayB);
                    strayB = currentHost.findViewWithTag(TAG_BUBBLE);
                }
            }
        } catch (Throwable ignored) {}
        currentPill = null;
        currentBubble = null;
        currentWaveView = null;
        currentTimerView = null;
        currentStopBtn = null;
        currentHost = null;
    }

    private static final class ToolbarAnchor {
        int left;
        int top;
        int width;
        int height;
    }

    private static ToolbarAnchor computeToolbarAnchor(Window w, ViewGroup decor, float d) {
        ToolbarAnchor out = new ToolbarAnchor();
        int decorW = decor.getWidth();
        int decorH = decor.getHeight();
        if (decorW <= 0) {
            decorW = decor.getResources().getDisplayMetrics().widthPixels;
        }
        int padX = Math.round(6f * d);
        int defaultH = Math.round(38f * d);

        int[] dLoc = new int[2];
        decor.getLocationInWindow(dLoc);

        View mic = GboardTrackpadRuntime.getLiveMicView();
        if (mic == null || !mic.isAttachedToWindow() || mic.getHeight() <= 0) {
            mic = GboardTrackpadRuntime.findMicViewInDecor(decor);
        }

        if (mic != null && mic.isAttachedToWindow() && mic.getHeight() > 0 && mic.getWidth() > 0) {
            int[] mLoc = new int[2];
            mic.getLocationInWindow(mLoc);
            int micLeft = mLoc[0] - dLoc[0];
            int micTop = mLoc[1] - dLoc[1];
            int micH = mic.getHeight();

            out.left = padX;
            int rightEdge = micLeft - Math.round(6f * d);
            if (rightEdge < Math.round(180f * d)) {
                rightEdge = decorW - Math.round(52f * d);
            }
            out.width = Math.max(Math.round(160f * d), rightEdge - out.left);
            out.height = Math.max(Math.round(34f * d), Math.min(Math.round(44f * d), micH));
            out.top = Math.max(0, micTop + (micH - out.height) / 2);
            return out;
        }

        // Fallback if mic view isn't measured yet: locate actual keyboard body at bottom of window
        int fallbackTop = Math.max(0, decorH - Math.round(310f * d));
        View inputArea = w.findViewById(android.R.id.inputArea);
        if (inputArea != null && inputArea.getHeight() > 0 && inputArea.getHeight() < decorH - Math.round(80f * d)) {
            int[] aLoc = new int[2];
            inputArea.getLocationInWindow(aLoc);
            fallbackTop = Math.max(0, (aLoc[1] - dLoc[1]) + Math.round(4f * d));
        }
        out.left = padX;
        out.width = Math.max(Math.round(180f * d), decorW - Math.round(58f * d));
        out.height = defaultH;
        out.top = fallbackTop;
        return out;
    }

    private static void attachAndStyle(Context fallbackCtx) {
        InputMethodService ime = GboardTrackpadRuntime.getCurrentIme();
        if (ime == null || ime.getWindow() == null) return;
        Window w = ime.getWindow().getWindow();
        if (w == null) return;
        View decorRaw = w.getDecorView();
        if (!(decorRaw instanceof ViewGroup)) return;
        ViewGroup decor = (ViewGroup) decorRaw;

        removeCurrentViews();

        final Context ctx = ime;
        final float d = ctx.getResources().getDisplayMetrics().density;
        ToolbarAnchor anchor = computeToolbarAnchor(w, decor, d);

        LinearLayout pill = new LinearLayout(ctx);
        pill.setTag(TAG_PILL);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(Math.round(5f * d), Math.round(3f * d), Math.round(5f * d), Math.round(3f * d));
        if (Build.VERSION.SDK_INT >= 21) {
            pill.setElevation(10f * d);
        }

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(anchor.height / 2f);
        bg.setColor(Color.parseColor("#F2171B22"));
        bg.setStroke(Math.max(1, Math.round(1f * d)), Color.parseColor("#66C084FC"));
        pill.setBackground(bg);

        // Cancel button (x)
        int btnSize = Math.max(Math.round(26f * d), anchor.height - Math.round(8f * d));
        TextView cancelBtn = new TextView(ctx);
        cancelBtn.setLayoutParams(new LinearLayout.LayoutParams(btnSize, btnSize));
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setText("\u2715");
        cancelBtn.setTextColor(Color.parseColor("#FFE2E8F0"));
        cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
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

        // Center area: MagicWaveTextView (either dimmed wave + frameless text, or vivid full wave)
        boolean waveTextMode = GboardVoiceSelectorSettings.DRAFT_MODE_WAVE.equals(currentMode);
        MagicWaveTextView wave = new MagicWaveTextView(ctx, d, waveTextMode);
        LinearLayout.LayoutParams waveLp = new LinearLayout.LayoutParams(0, Math.round(28f * d), 1f);
        waveLp.leftMargin = Math.round(6f * d);
        waveLp.rightMargin = Math.round(6f * d);
        wave.setLayoutParams(waveLp);
        pill.addView(wave);

        // Compact timer
        TextView timer = new TextView(ctx);
        LinearLayout.LayoutParams timerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timerLp.rightMargin = Math.round(6f * d);
        timer.setLayoutParams(timerLp);
        timer.setText("0:00");
        timer.setTextColor(Color.parseColor("#FFD8B4FE"));
        timer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        timer.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pill.addView(timer);

        // Stop button (square)
        TextView stopBtn = new TextView(ctx);
        stopBtn.setLayoutParams(new LinearLayout.LayoutParams(btnSize, btnSize));
        stopBtn.setGravity(Gravity.CENTER);
        stopBtn.setText("\u25A0");
        stopBtn.setTextColor(Color.WHITE);
        stopBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        GradientDrawable stopBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[] { Color.parseColor("#FF9333EA"), Color.parseColor("#FFEC4899") });
        stopBg.setShape(GradientDrawable.OVAL);
        stopBtn.setBackground(stopBg);
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ReikoVoiceRouter.toggleGovorunDictation(ctx);
            }
        });
        pill.addView(stopBtn);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(anchor.width, anchor.height);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = anchor.left;
        lp.topMargin = anchor.top;

        decor.addView(pill, lp);
        currentHost = decor;
        currentPill = pill;
        currentWaveView = wave;
        currentTimerView = timer;
        currentStopBtn = stopBtn;

        // Optional compact translucent preview bubble right above toolbar (ONLY in bubble mode)
        if (GboardVoiceSelectorSettings.DRAFT_MODE_BUBBLE.equals(currentMode)) {
            TextView bubble = new TextView(ctx);
            bubble.setTag(TAG_BUBBLE);
            bubble.setTextColor(Color.parseColor("#FFF8FAFC"));
            bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            bubble.setMaxLines(2);
            bubble.setEllipsize(TextUtils.TruncateAt.START);
            bubble.setPadding(Math.round(12f * d), Math.round(6f * d), Math.round(12f * d), Math.round(6f * d));
            if (Build.VERSION.SDK_INT >= 21) {
                bubble.setElevation(10f * d);
            }
            GradientDrawable bBg = new GradientDrawable();
            bBg.setShape(GradientDrawable.RECTANGLE);
            bBg.setCornerRadius(14f * d);
            bBg.setColor(Color.parseColor("#EB1C2029"));
            bBg.setStroke(Math.max(1, Math.round(1f * d)), Color.parseColor("#66C084FC"));
            bubble.setBackground(bBg);
            bubble.setVisibility(View.GONE);

            int bubbleEstH = Math.round(34f * d);
            FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                    anchor.width, ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.gravity = Gravity.TOP | Gravity.START;
            bLp.leftMargin = anchor.left;
            bLp.topMargin = Math.max(Math.round(4f * d), anchor.top - bubbleEstH - Math.round(6f * d));
            decor.addView(bubble, bLp);
            currentBubble = bubble;
        }
    }

    private static final class MagicWaveTextView extends View {
        private static final int BAR_COUNT = 20;
        private final float[] bars = new float[BAR_COUNT];
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float density;
        private final boolean magicOverlayMode;
        private float phase = 0f;
        private String overlayText = "";
        private float textAlpha = 0f;
        private Shader barShader;
        private Shader textFadeShader;
        private int lastW = -1;
        private int lastH = -1;

        MagicWaveTextView(Context context, float density, boolean magicOverlayMode) {
            super(context);
            this.density = density;
            this.magicOverlayMode = magicOverlayMode;
            barPaint.setStyle(Paint.Style.FILL);
            textPaint.setTextSize(12.5f * density);
            textPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
            textPaint.setColor(Color.parseColor("#FFF5F3FF"));
            for (int i = 0; i < BAR_COUNT; i++) {
                bars[i] = 0.16f;
            }
        }

        void setOverlayText(String text) {
            String next = text == null ? "" : text.trim();
            if (!next.equals(overlayText)) {
                overlayText = next;
                textAlpha = Math.max(textAlpha, 0.35f);
                invalidate();
            }
        }

        void stepAndInvalidate(int rms, boolean decoding) {
            phase += decoding ? 0.30f : 0.24f;
            float norm = decoding
                    ? 0.26f
                    : Math.min(1f, Math.max(0.08f, (float) Math.sqrt(rms / 2400.0)));
            for (int i = 0; i < BAR_COUNT; i++) {
                float pos = (i - (BAR_COUNT - 1) / 2f) / ((BAR_COUNT - 1) / 2f);
                float envelope = 1f - 0.50f * pos * pos;
                float wave = decoding
                        ? (0.45f + 0.55f * (float) Math.sin(phase + i * 0.52f))
                        : (0.48f + 0.52f * (float) Math.abs(Math.sin(phase * 1.15f + i * 0.62f)));
                float target = Math.max(0.14f, Math.min(1f, norm * envelope * wave));
                bars[i] = bars[i] * 0.58f + target * 0.42f;
            }
            if (textAlpha < 1f) {
                textAlpha = Math.min(1f, textAlpha + 0.14f);
            }
            invalidate();
        }

        private void ensureShaders(int w, int h) {
            if (w == lastW && h == lastH && barShader != null && textFadeShader != null) return;
            lastW = w;
            lastH = h;
            if (magicOverlayMode) {
                // Soft dimmed background wave (~28% alpha) so frameless text floats cleanly above it
                barShader = new LinearGradient(
                        0f, 0f, w, 0f,
                        new int[] {
                                Color.parseColor("#18A855F7"),
                                Color.parseColor("#4AC084FC"),
                                Color.parseColor("#4AF472B6"),
                                Color.parseColor("#18EC4899")
                        },
                        new float[] { 0f, 0.22f, 0.78f, 1f },
                        Shader.TileMode.CLAMP);
            } else {
                // Full vivid violet-pink oscillogram for Bubble & Inline modes
                barShader = new LinearGradient(
                        0f, 0f, w, 0f,
                        new int[] {
                                Color.parseColor("#FF8B5CF6"),
                                Color.parseColor("#FFD946EF"),
                                Color.parseColor("#FFF472B6")
                        },
                        new float[] { 0f, 0.55f, 1f },
                        Shader.TileMode.CLAMP);
            }
            // Horizontal alpha fade shader for frameless magical floating text
            textFadeShader = new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[] {
                            Color.parseColor("#00F5F3FF"),
                            Color.parseColor("#FFF5F3FF"),
                            Color.parseColor("#FFF5F3FF"),
                            Color.parseColor("#00F5F3FF")
                    },
                    new float[] { 0f, 0.11f, 0.89f, 1f },
                    Shader.TileMode.CLAMP);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            ensureShaders(w, h);

            // 1. Draw oscillogram bars
            barPaint.setShader(barShader);
            float step = (float) w / BAR_COUNT;
            float barW = Math.max(2f * density, step * 0.44f);
            float r = barW / 2f;
            float cy = h / 2f;
            float maxBarH = h * (magicOverlayMode ? 0.78f : 0.86f);
            for (int i = 0; i < BAR_COUNT; i++) {
                float bh = Math.max(3f * density, maxBarH * bars[i]);
                float cx = step * (i + 0.5f);
                rect.set(cx - barW / 2f, cy - bh / 2f, cx + barW / 2f, cy + bh / 2f);
                canvas.drawRoundRect(rect, r, r, barPaint);
            }

            // 2. In magicOverlayMode, draw frameless crisp text directly over the dimmed wave
            if (magicOverlayMode) {
                String shown = overlayText;
                boolean isHint = shown.isEmpty();
                if (isHint) {
                    shown = "Слушаю…";
                }
                textPaint.setShader(textFadeShader);
                int baseAlpha = isHint
                        ? Math.round(135f + 55f * (float) Math.sin(phase * 0.6f))
                        : Math.round(255f * Math.max(0.4f, textAlpha));
                textPaint.setAlpha(Math.max(40, Math.min(255, baseAlpha)));

                Paint.FontMetrics fm = textPaint.getFontMetrics();
                float baseline = cy - (fm.ascent + fm.descent) / 2f;
                float textW = textPaint.measureText(shown);
                float pad = 10f * density;
                float availW = w - pad * 2f;
                float drawX;
                if (textW <= availW) {
                    // Centered when short
                    drawX = (w - textW) / 2f;
                } else {
                    // Right-aligned scrolling tail so latest recognized words appear cleanly on the right
                    // and older words dissolve softly into the left gradient edge
                    drawX = (w - pad) - textW;
                }
                canvas.drawText(shown, drawX, baseline, textPaint);
            }
        }
    }
}
