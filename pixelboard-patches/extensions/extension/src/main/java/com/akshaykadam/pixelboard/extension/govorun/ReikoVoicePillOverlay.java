package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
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
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

/**
 * PixelBoard 1.4.2-voice-step4-eva14-0925-5 hybrid dictation overlay attached inside the IME Window decorView:
 * - Zero extra permissions (no SYSTEM_ALERT_WINDOW).
 * - Anchored low just above the keyboard toolbar (never covering top search bars in launcher / YouTube).
 * - Translucent glass dark-purple background (~68% opacity) so underlying text stays readable.
 * - 3-phase morphing when Fluid Cloud is active:
 *     1) Start (0..1.4s): wide translucent pill "Слушаю…"
 *     2) Active (>1.4s): smoothly collapses into compact glowing orb (48x48dp) driven by live RMS
 *     3) Decode: smoothly expands into "Распознаю…" then fades out cleanly on hide().
 * - Fallback mode (when Fluid Cloud / Live Updates are off): shows the full purple-violet floating bar.
 */
public final class ReikoVoicePillOverlay {
    public static final int HAPTIC_START = 1;
    public static final int HAPTIC_STOP = 2;
    public static final int HAPTIC_CANCEL = 3;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String TAG_PILL = "reiko_voice_pill_eva14";
    private static final long INTRO_EXPAND_MS = 1400L;
    private static final long TICK_INTERVAL_MS = 65L;

    private static ViewGroup currentHost;
    private static LinearLayout currentPill;
    private static WaveformView currentWaveform;
    private static TextView currentTimerView;
    private static View currentStopBtn;

    private static OrbPulseView currentOrbPulse;
    private static TextView currentOrbLabel;
    private static GradientDrawable orbListenBg;
    private static GradientDrawable orbDecodeBg;
    private static boolean orbMode;
    private static boolean orbCollapsed;

    private static boolean showing;
    private static boolean decodingMode;
    private static long recordingStartMs;
    private static volatile int latestRms;

    private static final Runnable COLLAPSE_TO_ORB_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            if (!showing || !orbMode || decodingMode || currentPill == null || orbCollapsed) return;
            collapsePillToOrb();
        }
    };

    private static final Runnable TICK_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            if (!showing || currentPill == null) return;
            if (orbMode) {
                if (currentOrbPulse != null) {
                    currentOrbPulse.stepAndInvalidate(latestRms, decodingMode);
                }
                if (orbCollapsed && !decodingMode) {
                    float norm = (float) Math.min(1.0, Math.sqrt(Math.max(0, latestRms) / 4800.0));
                    float breath = 0.014f * (float) Math.sin(SystemClock.uptimeMillis() / 280.0);
                    float scale = 1.0f + breath + norm * 0.09f;
                    currentPill.setScaleX(scale);
                    currentPill.setScaleY(scale);
                }
            } else {
                if (!decodingMode && currentTimerView != null) {
                    long sec = Math.max(0L, (SystemClock.uptimeMillis() - recordingStartMs) / 1000L);
                    long m = sec / 60L;
                    long s = sec % 60L;
                    currentTimerView.setText(m + ":" + (s < 10 ? "0" : "") + s);
                }
                if (currentWaveform != null) {
                    currentWaveform.stepAndInvalidate(latestRms, decodingMode);
                }
            }
            MAIN.postDelayed(this, TICK_INTERVAL_MS);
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
                long dur = kind == HAPTIC_START ? 38L : (kind == HAPTIC_CANCEL ? 42L : 30L);
                int amp = kind == HAPTIC_START ? 245 : (kind == HAPTIC_CANCEL ? 200 : 225);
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

    private static Drawable buildCloudyPurpleGlass(float radiusPx, float d, boolean decoding) {
        GradientDrawable base = new GradientDrawable();
        base.setShape(GradientDrawable.RECTANGLE);
        base.setCornerRadius(radiusPx);
        base.setOrientation(GradientDrawable.Orientation.TL_BR);
        base.setColors(decoding
                ? new int[] { Color.parseColor("#D12E1E54"), Color.parseColor("#CC1B1430"), Color.parseColor("#D4261948") }
                : new int[] { Color.parseColor("#BA2B1D50"), Color.parseColor("#B51A132F"), Color.parseColor("#BF3B236B") });

        GradientDrawable mistLeft = new GradientDrawable();
        mistLeft.setShape(GradientDrawable.RECTANGLE);
        mistLeft.setCornerRadius(radiusPx);
        mistLeft.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        mistLeft.setGradientCenter(0.24f, 0.28f);
        mistLeft.setGradientRadius(95f * d);
        mistLeft.setColors(new int[] { Color.parseColor("#55A855F7"), Color.parseColor("#00A855F7") });

        GradientDrawable mistRight = new GradientDrawable();
        mistRight.setShape(GradientDrawable.RECTANGLE);
        mistRight.setCornerRadius(radiusPx);
        mistRight.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        mistRight.setGradientCenter(0.76f, 0.72f);
        mistRight.setGradientRadius(105f * d);
        mistRight.setColors(new int[] { Color.parseColor("#447C3AED"), Color.parseColor("#007C3AED") });

        return new LayerDrawable(new Drawable[] { base, mistLeft, mistRight });
    }

    public static void updatePartialText(final String partial) {
        if (partial == null) return;
        final String clean = partial.trim();
        if (clean.isEmpty()) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!showing || decodingMode || currentOrbLabel == null) return;
                currentOrbLabel.setVisibility(View.VISIBLE);
                currentOrbLabel.setAlpha(1f);
                currentOrbLabel.setText(clean);
            }
        });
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
                orbCollapsed = false;
                latestRms = 0;
                showing = true;
                MAIN.removeCallbacks(COLLAPSE_TO_ORB_RUNNABLE);
                boolean fluidPosted = ReikoFluidCloudController.showListeningSync(fallbackCtx);
                if (fluidPosted) {
                    orbMode = true;
                    attachOrb(fallbackCtx);
                    MAIN.removeCallbacks(TICK_RUNNABLE);
                    MAIN.post(TICK_RUNNABLE);
                    MAIN.postDelayed(COLLAPSE_TO_ORB_RUNNABLE, INTRO_EXPAND_MS);
                    ReikoScreenDebugStore.captureLater(fallbackCtx, "fluid_orb", 350L);
                    return;
                }
                orbMode = false;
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
                MAIN.removeCallbacks(COLLAPSE_TO_ORB_RUNNABLE);
                ReikoFluidCloudController.showDecoding(fallbackCtx);
                if (currentPill == null) {
                    return;
                }
                decodingMode = true;
                latestRms = 0;
                if (orbMode) {
                    expandOrbToDecoding();
                    return;
                }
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
                orbMode = false;
                orbCollapsed = false;
                latestRms = 0;
                MAIN.removeCallbacks(COLLAPSE_TO_ORB_RUNNABLE);
                MAIN.removeCallbacks(TICK_RUNNABLE);
                ReikoFluidCloudController.hide(currentHost != null ? currentHost.getContext() : null);
                fadeOutAndRemoveCurrentPill();
            }
        });
    }

    private static void fadeOutAndRemoveCurrentPill() {
        final ViewGroup host = currentHost;
        final LinearLayout pill = currentPill;
        if (pill == null || host == null) {
            removeCurrentPill();
            return;
        }
        currentPill = null;
        currentWaveform = null;
        currentTimerView = null;
        currentStopBtn = null;
        currentOrbPulse = null;
        currentOrbLabel = null;
        currentHost = null;
        try {
            pill.animate().cancel();
            pill.animate()
                    .alpha(0f)
                    .scaleX(0.86f)
                    .scaleY(0.86f)
                    .setDuration(150L)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                host.removeView(pill);
                            } catch (Throwable ignored) {}
                        }
                    })
                    .start();
        } catch (Throwable t) {
            try {
                host.removeView(pill);
            } catch (Throwable ignored) {}
        }
    }

    private static void removeCurrentPill() {
        try {
            if (currentHost != null && currentPill != null) {
                currentPill.animate().cancel();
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
        currentOrbPulse = null;
        currentOrbLabel = null;
        currentHost = null;
    }

    private static void attachOrb(Context fallbackCtx) {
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

        String uiMode = GboardVoiceSelectorSettings.getVoiceUiMode(ctx);
        boolean isToolbarMode = GboardVoiceSelectorSettings.UI_MODE_TOOLBAR.equals(uiMode);
        boolean isFieldMode = GboardVoiceSelectorSettings.UI_MODE_FIELD.equals(uiMode);
        int pillHeightPx = Math.round((isToolbarMode ? 36f : 44f) * d);
        int topMarginPx = computeAnchorTopInDecor(w, decor, pillHeightPx, d, isToolbarMode);

        orbListenBg = new GradientDrawable();
        orbListenBg.setShape(GradientDrawable.RECTANGLE);
        orbListenBg.setCornerRadius(pillHeightPx / 2f);
        orbListenBg.setColor(Color.parseColor("#B81D1633"));

        orbDecodeBg = new GradientDrawable();
        orbDecodeBg.setShape(GradientDrawable.RECTANGLE);
        orbDecodeBg.setCornerRadius(pillHeightPx / 2f);
        orbDecodeBg.setColor(Color.parseColor("#CC1D1633"));

        LinearLayout container = new LinearLayout(ctx);
        container.setTag(TAG_PILL);
        container.setOrientation(LinearLayout.HORIZONTAL);
        container.setGravity(Gravity.CENTER);
        container.setPadding(Math.round(12f * d), 0, Math.round(16f * d), 0);
        container.setMinimumWidth(Math.round((isFieldMode ? 148f : (isToolbarMode ? 210f : 248f)) * d));
        if (Build.VERSION.SDK_INT >= 21) {
            container.setElevation(8f * d);
        }
        container.setBackground(buildCloudyPurpleGlass(pillHeightPx / 2f, d, false));

        OrbPulseView pulse = new OrbPulseView(ctx);
        LinearLayout.LayoutParams pulseLp = new LinearLayout.LayoutParams(
                Math.round(30f * d), Math.round(30f * d));
        pulse.setLayoutParams(pulseLp);
        container.addView(pulse);

        // Phase 1: starts as wide translucent capsule "Слушаю…"
        TextView label = new TextView(ctx);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.leftMargin = Math.round(8f * d);
        label.setLayoutParams(labelLp);
        label.setText("Слушаю…");
        label.setTextColor(Color.parseColor("#F5F3FF"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.START);
        label.setMaxWidth(Math.round((isFieldMode ? 140f : (isToolbarMode ? 196f : 230f)) * d));
        label.setVisibility(View.VISIBLE);
        container.addView(label);

        container.setOnClickListener(new View.OnClickListener() {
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

        decor.addView(container, flp);
        container.setAlpha(0f);
        container.setScaleX(0.84f);
        container.setScaleY(0.84f);
        container.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(150L)
                .setInterpolator(new DecelerateInterpolator())
                .start();

        currentHost = decor;
        currentPill = container;
        currentOrbPulse = pulse;
        currentOrbLabel = label;
    }

    private static void collapsePillToOrb() {
        // 0925-6: Keep fixed comfortable pill width (zero jumping/resizing!)
        if (currentPill == null) return;
        orbCollapsed = true;
    }

    private static void expandOrbToDecoding() {
        if (currentPill == null) return;
        orbCollapsed = false;
        final float d = currentPill.getContext().getResources().getDisplayMetrics().density;
        int pillHeightPx = Math.round(44f * d);
        currentPill.animate().cancel();
        currentPill.setScaleX(1f);
        currentPill.setScaleY(1f);
        currentPill.setPadding(Math.round(12f * d), 0, Math.round(16f * d), 0);
        currentPill.setMinimumWidth(Math.round(154f * d));
        if (orbDecodeBg != null) {
            orbDecodeBg.setCornerRadius(pillHeightPx / 2f);
            currentPill.setBackground(orbDecodeBg);
        }
        if (currentOrbLabel != null) {
            currentOrbLabel.animate().cancel();
            currentOrbLabel.setText("Распознаю…");
            currentOrbLabel.setVisibility(View.VISIBLE);
            currentOrbLabel.setAlpha(0f);
            currentOrbLabel.animate().alpha(1f).setDuration(120L).start();
        }
        ViewGroup.LayoutParams lp = currentPill.getLayoutParams();
        if (lp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) lp;
            flp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            flp.height = pillHeightPx;
            currentPill.setLayoutParams(flp);
        }
        currentPill.requestLayout();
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
        int topMarginPx = computeAnchorTopInDecor(w, decor, pillHeightPx, d, false);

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
        bg.setColor(Color.parseColor("#B51B1F24"));
        bg.setStroke(Math.max(1, Math.round(1.2f * d)), Color.parseColor("#77A855F7"));
        pill.setBackground(bg);

        // Cancel button (x)
        TextView cancelBtn = new TextView(ctx);
        int btnSize = Math.round(30f * d);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(btnSize, btnSize);
        cancelBtn.setLayoutParams(cancelLp);
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setText("✕");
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

        // Stop button (purple circle with white square)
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

        // Tapping the pill body also stops & transcribes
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

    /**
     * Anchor just above the visible keyboard toolbar, safely BELOW any top search bar.
     */
    private static int computeAnchorTopInDecor(Window w, ViewGroup decor, int pillHeightPx, float d, boolean toolbarMode) {
        int decorH = decor.getHeight();
        int[] dLoc = new int[2];
        decor.getLocationInWindow(dLoc);

        if (!toolbarMode) {
            // Target zone from 24915.jpg / 24913.jpg: right below top search bar (~13.5% from top, within 12-18%)
            int topZone = Math.round(decorH * 0.135f);
            int maxTop = Math.max(topZone, decorH - pillHeightPx - Math.round(16f * d));
            return Math.min(topZone, maxTop);
        }

        int gapPx = 0; // Flush directly against visible keyboard toolbar edge
        int minTopSafe = Math.round(decorH * 0.135f);

        try {
            View inputArea = w.findViewById(android.R.id.inputArea);
            if (inputArea != null && inputArea.getHeight() > 0 && inputArea.getHeight() < decorH * 0.72f) {
                int[] aLoc = new int[2];
                inputArea.getLocationInWindow(aLoc);
                int topInDecor = (aLoc[1] - dLoc[1]) - pillHeightPx - gapPx;
                if (topInDecor >= minTopSafe && topInDecor < decorH - pillHeightPx) {
                    return topInDecor;
                }
            }
        } catch (Throwable ignored) {}

        float fallbackFromBottom = 332f;
        int fallbackTop = decorH - Math.round(fallbackFromBottom * d) - pillHeightPx;
        return Math.max(minTopSafe, Math.min(fallbackTop, decorH - pillHeightPx - Math.round(16f * d)));
    }

    private static final class OrbPulseView extends View {
        private static final int BAR_COUNT = 5;
        private final float[] levels = new float[BAR_COUNT];
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float phase = 0f;
        private float energy = 0f;
        private int lastW;
        private int lastH;

        OrbPulseView(Context context) {
            super(context);
            barPaint.setColor(Color.parseColor("#C084FC"));
            barPaint.setStyle(Paint.Style.FILL);
            glowPaint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < BAR_COUNT; i++) {
                levels[i] = 0.25f;
            }
        }

        void stepAndInvalidate(int rms, boolean decoding) {
            phase += decoding ? 0.38f : 0.42f;
            if (decoding) {
                barPaint.setColor(Color.parseColor("#E879F9"));
                energy = energy * 0.7f + 0.35f * 0.3f;
                for (int i = 0; i < BAR_COUNT; i++) {
                    float target = 0.24f + 0.36f * (0.5f + 0.5f * (float) Math.sin(phase + i * 0.9f));
                    levels[i] = levels[i] * 0.62f + target * 0.38f;
                }
            } else {
                barPaint.setColor(Color.parseColor("#C084FC"));
                float norm = (float) Math.min(1.0, Math.sqrt(Math.max(0, rms) / 4200.0));
                energy = norm > energy ? (energy * 0.45f + norm * 0.55f) : (energy * 0.78f + norm * 0.22f);
                for (int i = 0; i < BAR_COUNT; i++) {
                    float centerWeight = 1.0f - 0.18f * Math.abs(i - 2);
                    float wave = 0.16f + 0.10f * (float) Math.sin(phase + i * 0.85f);
                    float target = Math.min(0.96f, (wave + energy * 0.85f) * centerWeight);
                    levels[i] = target > levels[i]
                            ? (levels[i] * 0.38f + target * 0.62f)
                            : (levels[i] * 0.72f + target * 0.28f);
                }
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;

            float cx = w / 2f;
            float cy = h / 2f;
            float glowR = Math.min(w, h) * 0.49f;
            if ((int) w != lastW || (int) h != lastH) {
                lastW = (int) w;
                lastH = (int) h;
                glowPaint.setShader(new RadialGradient(
                        cx, cy, glowR,
                        Color.parseColor("#44A855F7"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP));
            }
            glowPaint.setAlpha(Math.min(255, Math.round(120 + energy * 120)));
            canvas.drawCircle(cx, cy, glowR, glowPaint);

            float innerW = w * 0.68f;
            float startX = (w - innerW) / 2f;
            float step = innerW / BAR_COUNT;
            float barW = Math.max(2f, step * 0.56f);
            float maxHalf = h * 0.34f;
            float minHalf = Math.max(2f, h * 0.08f);
            float radius = barW / 2f;

            for (int i = 0; i < BAR_COUNT; i++) {
                float bx = startX + i * step + step / 2f;
                float half = Math.max(minHalf, maxHalf * levels[i]);
                rect.set(bx - barW / 2f, cy - half, bx + barW / 2f, cy + half);
                canvas.drawRoundRect(rect, radius, radius, barPaint);
            }
        }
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
