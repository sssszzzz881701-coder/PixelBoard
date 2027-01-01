package com.akshaykadam.pixelboard.extension.govorun;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.text.Editable;
import android.widget.ScrollView;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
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
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.text.style.UpdateAppearance;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

/**
 * PixelBoard 1.4.2-voice-step4-eva14-0925-20 dictation overlay attached inside the IME Window decorView:
 * - Zero extra permissions (no SYSTEM_ALERT_WINDOW).
 * - Borderless translucent purple RadialGradient cloud (dense violet core fading to 0% transparent edge; no blur).
 * - Smooth GPU breathing (~60 FPS frame step) with asymmetric EMA (attack=0.32, release=0.10, amp=+16%).
 * - Scales ONLY the background cloud layer (bgView) via scaleX/scaleY/alpha (zero requestLayout during speech).
 * - Without live text: keeps "Слушаю…" + waveform UNTIL speech actually starts (notifySpeechStarted()),
 *   then smoothly collapses into compact waveform-only mini-cloud, and expands again with "Распознаю…" on Stop.
 * - With live text: starts with "Слушаю…", shifts waveform slightly left on first word, shows smooth marquee
 *   with soft fade-in/out and renders ONLY the last recognized word in BOLD.
 */
public final class ReikoVoicePillOverlay {
    public static final int HAPTIC_START = 1;
    public static final int HAPTIC_STOP = 2;
    public static final int HAPTIC_CANCEL = 3;
    public static final int HAPTIC_DONE = 4;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String TAG_PILL = "reiko_voice_pill_eva14";
    private static final float TARGET_REFRESH_HZ = 120f;

    private static final float EMA_ATTACK = 0.045f;
    private static final float EMA_RELEASE = 0.025f;
    private static final float BREATH_AMP = 0.08f;

    private static ViewGroup currentHost;
    private static FrameLayout currentRoot;
    private static CloudGlowBgView currentCloudBg;
    private static LinearLayout currentContent;
    private static WaveformView currentWaveform;
    private static TextView currentTimerView;
    private static View currentStopBtn;

    private static OrbPulseView currentOrbPulse;
    private static TextView currentOrbLabel;
    private static Dialog currentCloudDialog;
    private static int currentCloudPopupTopPx;
    private static int currentCloudPopupHeightPx;
    private static View currentOrbCancelAnchor;
    private static PopupWindow currentCancelPopup;
    private static CancelHoldButtonView currentOrbCancelBtn;
    private static FrameLayout currentMarqueeViewport;
    private static View currentLeftFade;
    private static float marqueeTargetTx = 0f;
    private static float marqueeCurrentTx = 0f;
    // 29.7: 2-Line Dissolve Typewriter (0 px horizontal jump, adaptive 14-34ms/char, 320ms dissolve)
    private static String twLastRaw = "";
    private static String twCommitted = "";
    private static int twDisplayedLen = 0;
    private static int twPageStart = 0;
    private static long twLastUpdateMs = 0L;
    private static float twCharAccumSec = 0f;
    private static boolean twDissolving = false;
    private static float twDissolveSec = 0f;
    private static final float TW_DISSOLVE_DURATION_SEC = 0.32f;
    private static final int TW_PAGE_SOFT_LIMIT = 46;
    private static boolean twoLineMode = false;
    private static boolean telegram3LineMode = true;
    private static int liveTailAccentColor = 0xFF5EB8FF;
    private static LiveRollerScrollView currentRollerScroll;
    private static VerticalFadeScrollContainer currentRollerFadeContainer;
    private static GigaAmAiBadgeView currentGigaBadge;
    private static float rollerCurrentY = 0f;
    private static float rollerTargetY = 0f;
    private static boolean rollerLerpActive = false;
    private static String lastRollerSettled = "";
    private static String lastRollerTail = "";
    private static LiveTailShimmerSpan liveTailSpan;
    private static float liveTailShimmerPhase = 0f;
    private static long lastShimmerInvalidateMs = 0L;
    private static boolean cloudExpandAnimActive = false;
    private static ValueAnimator cancelGlideAnimator;
    private static volatile boolean twoPassRefiningMode = false;
    private static volatile boolean conveyorBadgeActive = false;
    private static volatile boolean directGigaSessionActive = false;
    private static long lastFrameNanos = 0L;
    private static java.lang.reflect.Method cachedSetFrameRateMethod = null;
    private static String lastMistChunk = "";
    private static float prevPreferredRefreshRate = 0f;
    private static boolean refreshRateHintActive = false;
    private static boolean orbMode;
    private static boolean orbCollapsed;
    private static boolean speechStarted;
    private static boolean liveTextMode;
    private static boolean hasPartialText;

    private static boolean showing;
    private static boolean decodingMode;
    private static boolean holdSmartNoTextMode;
    private static volatile int holdLockWordCount = 0;
    private static long lastHoldLockTickSec = -1L;

    public static void updateHoldLockWordCount(int words) {
        holdLockWordCount = Math.max(0, words);
    }
    private static boolean warningFlickerMode;
    private static volatile int warningFlickerLevel = 0;
    private static long recordingStartMs;
    private static volatile int latestRms;
    private static float smoothedEnergy = 0f;

    // 29.15: 2-line smooth conveyor queue (adaptive word cadence, per-word fade-in, smooth line-1 eviction)
    private static final java.util.ArrayList<String> convWords = new java.util.ArrayList<String>();
    private static final java.util.ArrayList<Float> convWordAlphas = new java.util.ArrayList<Float>();
    private static final java.util.ArrayDeque<String> convQueue = new java.util.ArrayDeque<String>();
    private static final java.util.ArrayList<String> convTargetList = new java.util.ArrayList<String>();
    private static float convPaceAccumSec = 0f;
    private static boolean convEvictingTop = false;
    private static float convEvictProgress = 0f;
    private static int convEvictCount = 0;
    private static final java.util.concurrent.atomic.AtomicLong SESSION_GEN = new java.util.concurrent.atomic.AtomicLong(0L);
    private static long lastFrameRenderNanos = 0L;
    private static long convLastEvictMs = 0L;
    private static boolean convDirtyRender = false;
    private static final float CONV_WORD_FADE_SEC = 0.18f;
    private static final float CONV_EVICT_SEC = 0.24f;
    private static final long CONV_MIN_HOLD_MS = 480L;

    private static final Choreographer.FrameCallback FRAME_CALLBACK = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!showing || currentRoot == null) {
                lastFrameNanos = 0L;
                lastFrameRenderNanos = 0L;
                return;
            }
            // 29.41: Cap overlay redraw cadence to ~30 FPS (33 ms) instead of 120 Hz GPU/UI saturation
            if (lastFrameRenderNanos != 0L && (frameTimeNanos - lastFrameRenderNanos) < 30_000_000L) {
                try { Choreographer.getInstance().postFrameCallback(this); } catch (Throwable ignored) {}
                return;
            }
            lastFrameRenderNanos = frameTimeNanos;
            float dtSec;
            if (lastFrameNanos == 0L || frameTimeNanos <= lastFrameNanos) {
                dtSec = 1f / TARGET_REFRESH_HZ;
            } else {
                dtSec = Math.min(0.05f, (frameTimeNanos - lastFrameNanos) / 1_000_000_000f);
            }
            lastFrameNanos = frameTimeNanos;
            float dtNorm = dtSec * 60f; // normalize EMA gains so motion feels identical at 60/90/120/144 Hz

            float norm = (float) Math.min(1.0, Math.sqrt(Math.max(0, latestRms) / 4200.0));
            if (decodingMode) {
                float idlePulse = 0.28f + 0.10f * (float) Math.sin(SystemClock.uptimeMillis() / 220.0);
                smoothedEnergy += (idlePulse - smoothedEnergy) * (1f - (float) Math.pow(1f - 0.12f, dtNorm));
            } else {
                float baseAlpha = norm > smoothedEnergy ? EMA_ATTACK : EMA_RELEASE;
                float alpha = 1f - (float) Math.pow(1f - baseAlpha, dtNorm);
                smoothedEnergy += (norm - smoothedEnergy) * alpha;
            }

            if (orbMode) {
                if (currentOrbPulse != null) {
                    currentOrbPulse.stepAndInvalidate(smoothedEnergy, decodingMode);
                }
                if (currentGigaBadge != null && currentGigaBadge.getVisibility() == View.VISIBLE) {
                    currentGigaBadge.stepAndInvalidate(dtSec);
                }
                if (currentCloudBg != null) {
                    // 29.28: Keep borderless cloud steady during normal dictation (zero distracting breathing);
                    // keep warning red pulse strictly gated to near-limit warning.
                    long upMs = SystemClock.uptimeMillis();
                    if (warningFlickerMode && !decodingMode) {
                        boolean urgent = warningFlickerLevel >= 2;
                        float flash = 0.5f + 0.5f * (float) Math.sin(upMs * (urgent ? 0.026 : 0.012));
                        float scale = urgent ? (1.02f + flash * 0.07f) : (1.01f + flash * 0.04f);
                        currentCloudBg.setScaleX(scale);
                        currentCloudBg.setScaleY(scale);
                        currentCloudBg.setAlpha(urgent ? (0.58f + flash * 0.42f) : (0.76f + flash * 0.24f));
                        currentCloudBg.setWarningRed(true);
                    } else {
                        if (!cloudExpandAnimActive) {
                            if (currentCloudBg.getScaleX() != 1.0f) currentCloudBg.setScaleX(1.0f);
                            if (currentCloudBg.getScaleY() != 1.0f) currentCloudBg.setScaleY(1.0f);
                            if (currentCloudBg.getAlpha() != 1.0f) currentCloudBg.setAlpha(1.0f);
                        }
                        currentCloudBg.setWarningRed(false);
                    }
                    currentCloudBg.setDecoding(decodingMode);
                }
                if (hasPartialText && !decodingMode && currentOrbLabel != null && liveTailSpan != null) {
                    liveTailShimmerPhase = (liveTailShimmerPhase + dtSec * 0.62f) % 1.0f;
                    liveTailSpan.setShimmerPhase(liveTailShimmerPhase, currentOrbLabel.getWidth());
                    long nowMs = SystemClock.uptimeMillis();
                    if (nowMs - lastShimmerInvalidateMs >= 48L) {
                        lastShimmerInvalidateMs = nowMs;
                        currentOrbLabel.invalidate();
                    }
                }
                if (telegram3LineMode && currentRollerScroll != null && rollerLerpActive) {
                    float diff = rollerTargetY - rollerCurrentY;
                    if (Math.abs(diff) <= 0.6f) {
                        rollerCurrentY = rollerTargetY;
                        rollerLerpActive = false;
                    } else {
                        float lerpAlpha = 1f - (float) Math.pow(1f - 0.16f, dtNorm);
                        rollerCurrentY += diff * lerpAlpha;
                    }
                    int nextY = Math.max(0, Math.round(rollerCurrentY));
                    if (currentRollerScroll.getScrollY() != nextY) {
                        currentRollerScroll.scrollTo(0, nextY);
                    }
                }
                // 29.48 P0: Update holdSmartNoTextMode timer unconditionally (never trapped inside hasPartialText or shadowed by marquee)
                if (holdSmartNoTextMode && !decodingMode && currentOrbLabel != null) {
                    long sec = Math.max(0L, (SystemClock.uptimeMillis() - recordingStartMs) / 1000L);
                    if (sec != lastHoldLockTickSec || holdLockWordCount > 0) {
                        lastHoldLockTickSec = sec;
                        long m = sec / 60L;
                        long s = sec % 60L;
                        // 29.56: Remove duplicate G✦ prefix; when Fluid Cloud is active, keep center pill ultra-clean
                        String liveBadge;
                        if (ReikoFluidCloudController.isPromotedActive()) {
                            liveBadge = "";
                        } else {
                            String wc = holdLockWordCount > 0 ? (" · " + ReikoFluidCloudController.formatWordsRu(holdLockWordCount)) : "";
                            liveBadge = m + ":" + (s < 10 ? "0" : "") + s + wc;
                        }
                        if (!liveBadge.equals(currentOrbLabel.getText().toString())) {
                            currentOrbLabel.setText(liveBadge);
                        }
                    }
                } else if (hasPartialText && !decodingMode && currentOrbLabel != null) {
                    // 29.15: 120 Hz GPU teleprompter (default 1-line from 27/28) or optional 2-line smooth view
                    if (!twoLineMode && currentMarqueeViewport != null) {
                        int vpW = currentMarqueeViewport.getWidth();
                        int lblW = currentOrbLabel.getWidth();
                        if (vpW > 0 && lblW > vpW) {
                            marqueeTargetTx = vpW - lblW;
                            if (currentMarqueeViewport instanceof AlphaFadeViewport) {
                                ((AlphaFadeViewport) currentMarqueeViewport).setLeftFadeActive(true);
                            }
                        } else {
                            marqueeTargetTx = 0f;
                            if (currentMarqueeViewport instanceof AlphaFadeViewport) {
                                ((AlphaFadeViewport) currentMarqueeViewport).setLeftFadeActive(false);
                            }
                        }
                        float diff = marqueeTargetTx - marqueeCurrentTx;
                        if (Math.abs(diff) > 0.25f) {
                            float k = 1f - (float) Math.exp(-(diff < 0 ? 10.0 : 7.0) * dtSec);
                            marqueeCurrentTx += diff * k;
                            currentOrbLabel.setTranslationX(marqueeCurrentTx);
                        } else if (diff != 0f) {
                            currentOrbLabel.setTranslationX(marqueeCurrentTx = marqueeTargetTx);
                        }
                    } else if (!telegramLiveActive) {
                        stepDissolveTypewriter(dtSec);
                    }
                }
            } else {
                if (!decodingMode && currentTimerView != null) {
                    long sec = Math.max(0L, (SystemClock.uptimeMillis() - recordingStartMs) / 1000L);
                    long m = sec / 60L;
                    long s = sec % 60L;
                    if (holdSmartNoTextMode) {
                        String wc = holdLockWordCount > 0 ? (" · " + ReikoFluidCloudController.formatWordsRu(holdLockWordCount)) : "";
                        currentTimerView.setText(m + ":" + (s < 10 ? "0" : "") + s + wc);
                    } else {
                        currentTimerView.setText(m + ":" + (s < 10 ? "0" : "") + s);
                    }
                }
                if (currentWaveform != null) {
                    currentWaveform.stepAndInvalidate(latestRms, decodingMode);
                }
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private static void startFrameLoop() {
        stopFrameLoop();
        lastFrameNanos = 0L;
        Choreographer.getInstance().postFrameCallback(FRAME_CALLBACK);
    }

    private static void stopFrameLoop() {
        lastFrameNanos = 0L;
        try {
            Choreographer.getInstance().removeFrameCallback(FRAME_CALLBACK);
        } catch (Throwable ignored) {}
    }

    private static void applyHighRefreshRateHint(Window w, View root, boolean enable) {
        if (w != null) {
            try {
                WindowManager.LayoutParams lp = w.getAttributes();
                if (lp != null) {
                    if (enable) {
                        if (!refreshRateHintActive) {
                            prevPreferredRefreshRate = lp.preferredRefreshRate;
                            refreshRateHintActive = true;
                        }
                        lp.preferredRefreshRate = TARGET_REFRESH_HZ;
                        w.setAttributes(lp);
                    } else if (refreshRateHintActive) {
                        lp.preferredRefreshRate = prevPreferredRefreshRate;
                        refreshRateHintActive = false;
                        w.setAttributes(lp);
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (root != null) {
            try {
                // 29.15: API 35+ View.setRequestedFrameRate(float) (View.setFrameRate does not exist!)
                if (cachedSetFrameRateMethod == null) {
                    cachedSetFrameRateMethod = View.class.getMethod("setRequestedFrameRate", float.class);
                }
                cachedSetFrameRateMethod.invoke(root, enable ? TARGET_REFRESH_HZ : 0f);
            } catch (Throwable ignored) {}
        }
    }

    private ReikoVoicePillOverlay() {}

    private static volatile Vibrator sCachedVibrator = null;

    private static Vibrator getCachedVibrator(Context ctx) {
        Vibrator v = sCachedVibrator;
        if (v != null) return v;
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager vm = (VibratorManager) app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            if (vm != null) v = vm.getDefaultVibrator();
        } else {
            v = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
        }
        sCachedVibrator = v;
        return v;
    }

    public static void haptic(final Context ctx, final int kind) {
        if (ctx == null) return;
        if (!GboardVoiceSelectorSettings.isDictationVibrationEnabled(ctx)) return;
        try {
            Vibrator v = getCachedVibrator(ctx);
            if (v != null && v.hasVibrator()) {
                if (kind == HAPTIC_DONE) {
                    // Ultra-soft double tick for flagship linear motor (OnePlus 15)
                    long[] timings = new long[] { 0L, 10L, 36L, 12L };
                    int[] amps = new int[] { 0, 45, 0, 55 };
                    if (Build.VERSION.SDK_INT >= 26) {
                        v.vibrate(VibrationEffect.createWaveform(timings, amps, -1));
                    } else {
                        v.vibrate(timings, -1);
                    }
                    return;
                }
                // Ultra-soft subtle tactile ticks instead of harsh amp=255 buzz
                long dur = kind == HAPTIC_START ? 10L : (kind == HAPTIC_CANCEL ? 12L : 8L);
                int amp = kind == HAPTIC_START ? 45 : (kind == HAPTIC_CANCEL ? 55 : 35);
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createOneShot(dur, amp));
                } else {
                    v.vibrate(dur);
                }
                return;
            }
        } catch (Throwable ignored) {}
        try {
            View root = currentRoot;
            if (root != null) {
                root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Triggered when RMS/VAD confirms real speech started.
     * In non-live-text mode, collapses "Слушаю…" into compact waveform-only mini-cloud.
     */
    private static void dismissCancelPopup() {
        if (currentOrbCancelBtn != null) {
            currentOrbCancelBtn.cancelPendingHold();
        }
        try {
            if (currentCancelPopup != null && currentCancelPopup.isShowing()) {
                currentCancelPopup.dismiss();
            }
        } catch (Throwable ignored) {}
        currentCancelPopup = null;
        currentOrbCancelBtn = null;
    }

    private static void syncCancelPopupPosition(final boolean animateIn) {
        if (cancelGlideAnimator != null && cancelGlideAnimator.isRunning()) return;
        final View anchor = currentOrbCancelAnchor;
        final ViewGroup host = currentHost;
        if (decodingMode || !showing || anchor == null || host == null) return;
        if (!host.isAttachedToWindow() || host.getWindowToken() == null) return;
        anchor.post(new Runnable() {
            @Override
            public void run() {
                if (cancelGlideAnimator != null && cancelGlideAnimator.isRunning()) return;
                if (decodingMode || !showing || currentOrbCancelAnchor != anchor || currentHost != host) return;
                if (!anchor.isAttachedToWindow() || !host.isAttachedToWindow() || host.getWindowToken() == null) return;
                final Context ctx = anchor.getContext();
                final float d = ctx.getResources().getDisplayMetrics().density;
                if (anchor.getVisibility() == View.GONE) return;
                final int touchSz = Math.round(48f * d);
                int[] aLoc = new int[2];
                anchor.getLocationOnScreen(aLoc);
                int anchorW = anchor.getWidth() > 0 ? anchor.getWidth() : Math.round(26f * d);
                int anchorH = anchor.getHeight() > 0 ? anchor.getHeight() : Math.round(26f * d);
                int popX = aLoc[0] + (anchorW - touchSz) / 2;
                int popY = aLoc[1] + (anchorH - touchSz) / 2;

                if (currentCancelPopup != null && currentCancelPopup.isShowing()) {
                    try {
                        currentCancelPopup.update(popX, popY, touchSz, touchSz);
                    } catch (Throwable ignored) {}
                    return;
                }
                dismissCancelPopup();
                CancelHoldButtonView btn = new CancelHoldButtonView(ctx, d);
                btn.setContentDescription("Удерживайте для отмены диктовки");
                PopupWindow popup = new PopupWindow(btn, touchSz, touchSz, false);
                popup.setFocusable(false);
                popup.setTouchable(true);
                popup.setOutsideTouchable(false);
                popup.setClippingEnabled(false);
                popup.setBackgroundDrawable(null);
                if (Build.VERSION.SDK_INT >= 23) {
                    try {
                        popup.setWindowLayoutType(WindowManager.LayoutParams.TYPE_APPLICATION_PANEL);
                    } catch (Throwable ignored) {}
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    try {
                        popup.setIsLaidOutInScreen(true);
                    } catch (Throwable ignored) {}
                }
                try {
                    popup.showAtLocation(host, Gravity.TOP | Gravity.START, popX, popY);
                    currentCancelPopup = popup;
                    currentOrbCancelBtn = btn;
                    if (animateIn) {
                        btn.setAlpha(0f);
                        btn.setScaleX(0.72f);
                        btn.setScaleY(0.72f);
                        btn.animate()
                                .alpha(1f)
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(160L)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                    }
                } catch (Throwable ignored) {}
            }
        });
    }

    private static Interpolator createSilkEaseOut() {
        if (Build.VERSION.SDK_INT >= 21) {
            return new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f);
        }
        return new DecelerateInterpolator(2.2f);
    }

    private static void syncCancelPopupPositionWithGlide(final int fromRightEdgeX, final long durationMs) {
        final View anchor = currentOrbCancelAnchor;
        final ViewGroup host = currentHost;
        if (decodingMode || !showing || anchor == null || host == null) return;
        if (!host.isAttachedToWindow() || host.getWindowToken() == null) return;
        anchor.post(new Runnable() {
            @Override
            public void run() {
                if (decodingMode || !showing || currentOrbCancelAnchor != anchor || currentHost != host) return;
                if (!anchor.isAttachedToWindow() || !host.isAttachedToWindow() || host.getWindowToken() == null) return;
                if (anchor.getVisibility() == View.GONE) return;
                final Context ctx = anchor.getContext();
                final float d = ctx.getResources().getDisplayMetrics().density;
                final int touchSz = Math.round(48f * d);
                int[] aLoc = new int[2];
                anchor.getLocationOnScreen(aLoc);
                int anchorW = anchor.getWidth() > 0 ? anchor.getWidth() : Math.round(26f * d);
                int anchorH = anchor.getHeight() > 0 ? anchor.getHeight() : Math.round(26f * d);
                final int targetX = aLoc[0] + (anchorW - touchSz) / 2;
                final int targetY = aLoc[1] + (anchorH - touchSz) / 2;
                final int startX = (fromRightEdgeX > 0 && fromRightEdgeX < targetX)
                        ? Math.max(0, fromRightEdgeX - touchSz / 2)
                        : targetX;

                if (cancelGlideAnimator != null) {
                    try { cancelGlideAnimator.cancel(); } catch (Throwable ignored) {}
                    cancelGlideAnimator = null;
                }

                if (currentCancelPopup == null || !currentCancelPopup.isShowing()) {
                    dismissCancelPopup();
                    CancelHoldButtonView btn = new CancelHoldButtonView(ctx, d);
                    btn.setContentDescription("Удерживайте для отмены диктовки");
                    PopupWindow popup = new PopupWindow(btn, touchSz, touchSz, false);
                    popup.setFocusable(false);
                    popup.setTouchable(true);
                    popup.setOutsideTouchable(false);
                    popup.setClippingEnabled(false);
                    popup.setBackgroundDrawable(null);
                    if (Build.VERSION.SDK_INT >= 23) {
                        try { popup.setWindowLayoutType(WindowManager.LayoutParams.TYPE_APPLICATION_PANEL); } catch (Throwable ignored) {}
                    }
                    if (Build.VERSION.SDK_INT >= 29) {
                        try { popup.setIsLaidOutInScreen(true); } catch (Throwable ignored) {}
                    }
                    try {
                        popup.showAtLocation(host, Gravity.TOP | Gravity.START, startX, targetY);
                        currentCancelPopup = popup;
                        currentOrbCancelBtn = btn;
                        btn.setAlpha(0f);
                        btn.setScaleX(0.76f);
                        btn.setScaleY(0.76f);
                        btn.animate()
                                .alpha(1f)
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(Math.max(240L, durationMs - 80L))
                                .setInterpolator(createSilkEaseOut())
                                .start();
                    } catch (Throwable ignored) {
                        return;
                    }
                }

                if (Math.abs(targetX - startX) > 2 && currentCancelPopup != null && currentCancelPopup.isShowing()) {
                    final PopupWindow popupRef = currentCancelPopup;
                    ValueAnimator va = ValueAnimator.ofInt(startX, targetX);
                    va.setDuration(durationMs);
                    va.setInterpolator(createSilkEaseOut());
                    va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                        @Override
                        public void onAnimationUpdate(ValueAnimator anim) {
                            if (currentCancelPopup != popupRef || !popupRef.isShowing()) return;
                            int curX = ((Integer) anim.getAnimatedValue()).intValue();
                            try { popupRef.update(curX, targetY, touchSz, touchSz); } catch (Throwable ignored) {}
                        }
                    });
                    cancelGlideAnimator = va;
                    va.start();
                } else if (currentCancelPopup != null && currentCancelPopup.isShowing()) {
                    try { currentCancelPopup.update(targetX, targetY, touchSz, touchSz); } catch (Throwable ignored) {}
                }
            }
        });
    }

    private static void showOrbCancelButtonIfNeeded() {
        if (decodingMode || !showing || currentOrbCancelAnchor == null) return;
        if (currentOrbCancelAnchor.getVisibility() != View.INVISIBLE) {
            currentOrbCancelAnchor.setVisibility(View.INVISIBLE);
        }
        syncCancelPopupPosition(currentCancelPopup == null || !currentCancelPopup.isShowing());
    }

    public static void notifySpeechStarted() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!showing || decodingMode || speechStarted) return;
                speechStarted = true;
                // 0925-24: Do NOT show × during "Слушаю…" in liveTextMode; wait for first partial word!
                if (orbMode && !liveTextMode && !hasPartialText) {
                    collapsePillToCompactWaveform();
                    showOrbCancelButtonIfNeeded();
                }
            }
        });
    }

    private static volatile String lastPartialText = "";

    public static String getLastPartialText() {
        return lastPartialText == null ? "" : lastPartialText;
    }

    public static void updatePartialText(final String partial) {
        if (partial == null) return;
        final String clean = partial.trim();
        if (clean.isEmpty()) return;
        lastPartialText = clean;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!showing || decodingMode || holdSmartNoTextMode || currentOrbLabel == null) return;
                final float d = currentOrbLabel.getContext().getResources().getDisplayMetrics().density;
                if (!hasPartialText) {
                    hasPartialText = true;
                    speechStarted = true;
                    orbCollapsed = false;
                    marqueeCurrentTx = 0f;
                    marqueeTargetTx = 0f;
                    resetDissolveTypewriter();
                    currentOrbLabel.setTranslationX(0f);
                    // Switch cloud to fixed width ONCE on first word so waveform glides smoothly left & cancel glides right!
                    expandOrbForFirstWord();
                }
                // Mode and type metrics are fixed when attaching the cloud, not per hypothesis.
                if (clean.equals(twLastRaw)) return;
                if (twoLineMode) {
                    feedDissolveTypewriter(clean);
                } else {
                    // Rebase only off-screen history. Compensate the removed glyph advance before drawing.
                    int from = Math.min(marqueeStart, clean.length());
                    if (clean.length() - from > 512 || clean.length() - from < 96) {
                        int next = Math.max(0, clean.length() - 320);
                        int boundary = clean.lastIndexOf(' ', next);
                        if (boundary > 0 && next - boundary < 64) next = boundary + 1;
                        if (Character.isLowSurrogate(clean.charAt(next)) && next > 0) next--;
                        int a = Math.min(from, next), b = Math.max(from, next);
                        float advance = currentOrbLabel.getPaint().measureText(clean, a, b);
                        marqueeCurrentTx = Math.min(0f, marqueeCurrentTx + (next > from ? advance : -advance));
                        currentOrbLabel.setTranslationX(marqueeCurrentTx);
                        from = next;
                    }
                    marqueeStart = from;
                    twLastRaw = clean;
                    currentOrbLabel.setText(formatLastWordSoftAlpha(clean.substring(from)), TextView.BufferType.SPANNABLE);
                }
            }
        });
    }

    private static int marqueeStart;
    private static volatile boolean telegramLiveActive = false;

    private static void expandOrbForFirstWord() {
        final long expandMs = 180L;
        final Interpolator easeOut = createSilkEaseOut();
        int capturedPulseX = -1;
        int capturedContentRight = -1;
        int capturedContentW = 0;
        if (currentOrbPulse != null && currentOrbPulse.isAttachedToWindow()) {
            int[] pLoc = new int[2];
            currentOrbPulse.getLocationOnScreen(pLoc);
            capturedPulseX = pLoc[0];
        }
        if (currentContent != null && currentContent.isAttachedToWindow()) {
            int[] cLoc = new int[2];
            currentContent.getLocationOnScreen(cLoc);
            capturedContentW = currentContent.getWidth();
            capturedContentRight = cLoc[0] + capturedContentW;
        }
        final int oldPulseX = capturedPulseX;
        final int oldContentRight = capturedContentRight;
        final int oldContentW = capturedContentW;

        if (currentRoot != null && currentContent != null && currentMarqueeViewport != null) {
            int screenW = currentHost != null && currentHost.getWidth() > 0
                    ? currentHost.getWidth()
                    : currentRoot.getContext().getResources().getDisplayMetrics().widthPixels;
            int fixedW = Math.round(screenW * (GboardVoiceSelectorSettings.getCloudWidthPct(currentRoot.getContext()) / 100f));
            if (currentCloudDialog != null && currentCloudDialog.isShowing() && currentCloudDialog.getWindow() != null) {
                int popX = Math.max(0, (screenW - fixedW) / 2);
                try {
                    Window dw = currentCloudDialog.getWindow();
                    WindowManager.LayoutParams lp = dw.getAttributes();
                    lp.x = popX;
                    lp.y = currentCloudPopupTopPx;
                    lp.width = fixedW;
                    lp.height = currentCloudPopupHeightPx;
                    dw.setAttributes(lp);
                } catch (Throwable ignored) {}
            } else {
                ViewGroup.LayoutParams rlp = currentRoot.getLayoutParams();
                if (rlp != null) {
                    rlp.width = fixedW;
                    currentRoot.setLayoutParams(rlp);
                }
            }
            ViewGroup.LayoutParams clp = currentContent.getLayoutParams();
            if (clp != null) {
                clp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                currentContent.setLayoutParams(clp);
            }
            currentContent.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            LinearLayout.LayoutParams vlp = (LinearLayout.LayoutParams) currentMarqueeViewport.getLayoutParams();
            if (vlp != null) {
                vlp.width = 0;
                vlp.weight = 1f;
                currentMarqueeViewport.setLayoutParams(vlp);
            }

            final LinearLayout contentRef = currentContent;
            final OrbPulseView pulseRef = currentOrbPulse;
            final CloudGlowBgView bgRef = currentCloudBg;
            final TextView labelRef = currentOrbLabel;
            if (labelRef != null) {
                labelRef.setVisibility(View.VISIBLE);
                labelRef.animate().cancel();
                labelRef.setAlpha(1f);
            }
            cloudExpandAnimActive = true;
            contentRef.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (contentRef.getViewTreeObserver().isAlive()) {
                        contentRef.getViewTreeObserver().removeOnPreDrawListener(this);
                    }
                    if (pulseRef != null && oldPulseX >= 0) {
                        int[] newPLoc = new int[2];
                        pulseRef.getLocationOnScreen(newPLoc);
                        float dx = oldPulseX - newPLoc[0];
                        pulseRef.animate().cancel();
                        if (Math.abs(dx) > 2f) {
                            pulseRef.setTranslationX(dx);
                            pulseRef.animate()
                                    .translationX(0f)
                                    .setDuration(expandMs)
                                    .setInterpolator(easeOut)
                                    .start();
                        } else {
                            pulseRef.setTranslationX(0f);
                        }
                    }
                    if (bgRef != null && oldContentW > 0 && contentRef.getWidth() > oldContentW) {
                        float startScaleX = Math.max(0.45f, Math.min(0.95f, (float) oldContentW / (float) contentRef.getWidth()));
                        bgRef.animate().cancel();
                        bgRef.setScaleX(startScaleX);
                        bgRef.setScaleY(0.94f);
                        bgRef.animate()
                                .scaleX(1.0f)
                                .scaleY(1.0f)
                                .setDuration(expandMs)
                                .setInterpolator(easeOut)
                                .withEndAction(new Runnable() {
                                    @Override
                                    public void run() {
                                        cloudExpandAnimActive = false;
                                    }
                                })
                                .start();
                    } else {
                        cloudExpandAnimActive = false;
                    }
                    if (labelRef != null) {
                        labelRef.animate().cancel();
                        labelRef.setAlpha(1f);
                    }
                    return true;
                }
            });
        } else if (currentOrbLabel != null) {
            currentOrbLabel.setVisibility(View.VISIBLE);
            currentOrbLabel.setAlpha(0f);
            currentOrbLabel.animate().alpha(1f).setStartDelay(140L).setDuration(260L).setInterpolator(easeOut).start();
        }
        if (currentMarqueeViewport != null) {
            currentMarqueeViewport.setVisibility(View.VISIBLE);
        }
        if (currentLeftFade != null) {
            currentLeftFade.setVisibility(View.GONE);
        }
        if (currentOrbCancelAnchor != null && currentOrbCancelAnchor.getVisibility() != View.INVISIBLE) {
            currentOrbCancelAnchor.setVisibility(View.INVISIBLE);
        }
        syncCancelPopupPositionWithGlide(oldContentRight, expandMs);
    }

    /**
     * 29.24: Telegram-style split live update (settled crisp white + active stabilizing tail in accent color).
     * Properly expands the cloud on the first recognized word and disables typewriter clobbering.
     */
    private static void smoothScrollRollerToBottom() {
        final LiveRollerScrollView sv = currentRollerScroll;
        final TextView tv = currentOrbLabel;
        if (sv == null || tv == null) return;
        int contentH = tv.getHeight();
        int viewH = sv.getHeight();
        int targetY = Math.max(0, contentH - viewH);
        if (!rollerLerpActive) {
            rollerCurrentY = sv.getScrollY();
        }
        rollerTargetY = targetY;
        if (Math.abs(rollerTargetY - rollerCurrentY) > 0.6f) {
            rollerLerpActive = true;
        } else {
            rollerCurrentY = targetY;
            rollerLerpActive = false;
            sv.scrollTo(0, targetY);
        }
    }

    /** 29.29: Always select the active last 3-4 words so stabilizing speech glows with bold shimmer. */
    private static int computeLiveTailStart(String combined, int rawTailStart) {
        if (combined == null || combined.isEmpty()) return -1;
        int len = combined.length();
        int pos = len;
        while (pos > 0 && Character.isWhitespace(combined.charAt(pos - 1))) pos--;
        if (pos == 0) return -1;

        int wordsFound = 0;
        int start3 = 0;
        int start4 = 0;
        boolean sawShortWord = false;
        while (pos > 0 && wordsFound < 4) {
            int wordEnd = pos;
            while (pos > 0 && !Character.isWhitespace(combined.charAt(pos - 1))) pos--;
            int wordStart = pos;
            int wordLen = wordEnd - wordStart;
            wordsFound++;
            if (wordLen <= 3) sawShortWord = true;
            if (wordsFound == 3) start3 = wordStart;
            if (wordsFound == 4) start4 = wordStart;
            while (pos > 0 && Character.isWhitespace(combined.charAt(pos - 1))) pos--;
        }
        int targetStart = (wordsFound < 3) ? 0 : (sawShortWord && wordsFound == 4 ? start4 : start3);
        if (rawTailStart >= 0 && rawTailStart < len) {
            // If engine provided a 3-4 word tail, honor it; otherwise clamp to [start4, start3]
            if (wordsFound >= 4 && rawTailStart >= start4 && rawTailStart <= start3) {
                return rawTailStart;
            }
        }
        return targetStart;
    }

    public static void updateTelegramLiveText(final String settled, final String liveTail) {
        final String s = settled == null ? "" : settled.trim();
        final String t = liveTail == null ? "" : liveTail.trim();
        if (s.isEmpty() && t.isEmpty()) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!showing || decodingMode || holdSmartNoTextMode || currentOrbLabel == null) return;
                if (s.equals(lastRollerSettled) && t.equals(lastRollerTail)) return;
                lastRollerSettled = s;
                lastRollerTail = t;
                telegramLiveActive = true;
                if (!hasPartialText) {
                    hasPartialText = true;
                    speechStarted = true;
                    orbCollapsed = false;
                    marqueeCurrentTx = 0f;
                    marqueeTargetTx = 0f;
                    resetDissolveTypewriter();
                    currentOrbLabel.setTranslationX(0f);
                    expandOrbForFirstWord();
                }
                String combined;
                int tailStart = -1;
                if (!s.isEmpty() && !t.isEmpty()) {
                    combined = s + " " + t;
                    tailStart = s.length() + 1;
                } else if (!s.isEmpty()) {
                    combined = s;
                } else {
                    combined = t;
                    tailStart = 0;
                }
                // For non-roller legacy 2-line mode, keep bounded tail; in 3/4-line roller mode NEVER chop head!
                if (!telegram3LineMode && twoLineMode && combined.length() > 110) {
                    int cut = combined.length() - 96;
                    while (cut < combined.length() && !Character.isWhitespace(combined.charAt(cut))) cut++;
                    if (cut < combined.length() - 10) {
                        int delta = cut + 1;
                        combined = combined.substring(delta);
                        if (tailStart >= 0) tailStart = Math.max(0, tailStart - delta);
                    }
                }
                // 29.29: Always highlight active stabilizing tail (last 3-4 words) with bold + accent + glowing shimmer
                int effectiveTailStart = computeLiveTailStart(combined, tailStart);
                float lblDensity = currentOrbLabel.getResources().getDisplayMetrics().density;
                if (liveTailSpan == null || liveTailSpan.getBaseColor() != liveTailAccentColor) {
                    liveTailSpan = new LiveTailShimmerSpan(liveTailAccentColor, lblDensity);
                }
                liveTailSpan.setShimmerPhase(liveTailShimmerPhase, currentOrbLabel.getWidth());

                CharSequence curCs = currentOrbLabel.getText();
                if (curCs instanceof Editable) {
                    Editable ed = (Editable) curCs;
                    ed.removeSpan(liveTailSpan);
                    // 29.28: Common-prefix suffix diff prevents full-buffer reflow stutter on every token
                    int oldLen = ed.length();
                    int newLen = combined.length();
                    int common = 0;
                    int minLen = Math.min(oldLen, newLen);
                    while (common < minLen && ed.charAt(common) == combined.charAt(common)) {
                        common++;
                    }
                    if (common != oldLen || common != newLen) {
                        ed.replace(common, oldLen, combined.substring(common));
                    }
                    if (effectiveTailStart >= 0 && effectiveTailStart < ed.length()) {
                        ed.setSpan(liveTailSpan, effectiveTailStart, ed.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                } else {
                    SpannableStringBuilder ssb = new SpannableStringBuilder(combined);
                    if (effectiveTailStart >= 0 && effectiveTailStart < ssb.length()) {
                        ssb.setSpan(liveTailSpan, effectiveTailStart, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                    currentOrbLabel.setText(ssb, TextView.BufferType.EDITABLE);
                }
                if (telegram3LineMode && currentRollerScroll != null) {
                    currentRollerScroll.post(new Runnable() {
                        @Override
                        public void run() {
                            smoothScrollRollerToBottom();
                        }
                    });
                }
            }
        });
    }

    private static CharSequence formatLastWordSoftAlpha(String text) {
        SpannableStringBuilder ssb = new SpannableStringBuilder(text);
        int end = text.length();
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        // Highlight last 2-3 stabilizing words in Telegram accent color when in 3-line mode
        int wordsToHighlight = telegram3LineMode ? 3 : 1;
        int start = 0;
        int foundSpaces = 0;
        for (int i = end - 1; i >= 0; i--) {
            if (Character.isWhitespace(text.charAt(i))) {
                foundSpaces++;
                if (foundSpaces >= wordsToHighlight) {
                    start = i + 1;
                    break;
                }
            }
        }
        if (start < end) {
            if (telegram3LineMode) {
                int effStart = computeLiveTailStart(text, -1);
                if (effStart < 0) effStart = start;
                float d = currentOrbLabel != null ? currentOrbLabel.getResources().getDisplayMetrics().density : 3f;
                if (liveTailSpan == null || liveTailSpan.getBaseColor() != liveTailAccentColor) {
                    liveTailSpan = new LiveTailShimmerSpan(liveTailAccentColor, d);
                }
                ssb.setSpan(liveTailSpan, effStart, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                ssb.setSpan(new ForegroundColorSpan(0xDDF8FAFC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return ssb;
    }

    private static CharSequence formatLastWordBold(String text) {
        SpannableStringBuilder ssb = new SpannableStringBuilder(text);
        int end = text.length();
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        int spacesFound = 0;
        int boldStart = 0;
        for (int i = end - 1; i >= 0; i--) {
            if (Character.isWhitespace(text.charAt(i))) {
                spacesFound++;
                if (spacesFound == 2) {
                    boldStart = i + 1;
                    break;
                }
                // skip consecutive spaces
                while (i > 0 && Character.isWhitespace(text.charAt(i - 1))) {
                    i--;
                }
            }
        }
        if (boldStart < end) {
            ssb.setSpan(new StyleSpan(Typeface.BOLD), boldStart, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return ssb;
    }

    private static void resetDissolveTypewriter() {
        marqueeStart = 0;
        twLastRaw = "";
        twCommitted = "";
        twDisplayedLen = 0;
        twPageStart = 0;
        twLastUpdateMs = 0L;
        twCharAccumSec = 0f;
        twDissolving = false;
        twDissolveSec = 0f;
        convWords.clear();
        convWordAlphas.clear();
        convQueue.clear();
        convTargetList.clear();
        convPaceAccumSec = 0f;
        convEvictingTop = false;
        convEvictProgress = 0f;
        convEvictCount = 0;
        convLastEvictMs = 0L;
        convDirtyRender = false;
        if (currentOrbLabel != null) {
            currentOrbLabel.setTranslationX(0f);
            currentOrbLabel.setTranslationY(0f);
            currentOrbLabel.setAlpha(1f);
        }
    }

    private static String sanitizePreviewPunctuation(String s) {
        if (s == null || s.isEmpty()) return "";
        // Remove spurious dots/question marks glued between letters (preserve version numbers like 3.10.3)
        String out = s.replaceAll("(?<=\\p{L})[.?]+(?=\\p{L})", " ");
        // 29.17: Strip stray mid-sentence periods before lowercase words ("слово. слово" -> "слово слово")
        out = out.replaceAll("(?<=\\p{L})\\.\\s+(?=\\p{Ll})", " ");
        // Remove repeated dots (".." / "...") inside partial preview
        out = out.replaceAll("\\.{2,}", "");
        Context ctx = currentOrbLabel != null ? currentOrbLabel.getContext() : null;
        if (ctx != null && GboardVoiceSelectorSettings.isNoPeriodsPunctMode(ctx)) {
            out = out.replaceAll("(?<!\\d)\\.(?!\\d)", "");
        }
        return out.replaceAll("\\s+", " ").trim();
    }

    private static void appendNewWordsOnly(String candidate) {
        if (candidate == null || candidate.isEmpty()) return;
        String trimmed = candidate.trim();
        if (trimmed.isEmpty()) return;
        // 29.11: Update committed preview cleanly even when punctuation/word count adjusts
        if (trimmed.equals(twCommitted.trim())) return;
        int prevLen = twCommitted.length();
        twCommitted = trimmed + " ";
        // Clamp displayed cursor safely if punctuation cleanup shortened text slightly
        if (twDisplayedLen > twCommitted.length()) {
            twDisplayedLen = twCommitted.length();
        }
        if (twPageStart > twDisplayedLen) {
            twPageStart = 0;
        }
        // On brand-new first text, keep cursor near start so typing feels crisp and immediate
        if (prevLen == 0) {
            twPageStart = 0;
            twDisplayedLen = Math.min(twDisplayedLen, twCommitted.length());
        }
    }

    private static String normConvWord(String w) {
        if (w == null) return "";
        return w.toLowerCase(java.util.Locale.ROOT)
                .replace('ё', 'е')
                .replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$", "");
    }

    private static void feedDissolveTypewriter(String raw) {
        if (raw == null) return;
        String clean = sanitizePreviewPunctuation(raw);
        if (clean.isEmpty()) return;
        twLastRaw = clean;
        twLastUpdateMs = SystemClock.uptimeMillis();
        String[] parts = clean.split("\\s+");
        java.util.ArrayList<String> incoming = new java.util.ArrayList<String>(parts.length);
        for (String p : parts) {
            if (!p.isEmpty()) incoming.add(p);
        }
        if (incoming.isEmpty()) return;

        // Diff against convTargetList so already displayed/queued words are NEVER duplicated
        int common = 0;
        int minSz = Math.min(convTargetList.size(), incoming.size());
        while (common < minSz && (convTargetList.get(common).equals(incoming.get(common)) || normConvWord(convTargetList.get(common)).equals(normConvWord(incoming.get(common))))) {
            // 29.17: Update punctuation gently across the trailing 3 visible words if ASR removed a stray period
            int tailOffset = (convTargetList.size() - 1) - common;
            if (tailOffset >= 0 && tailOffset <= 2 && convQueue.isEmpty() && !convWords.isEmpty()) {
                int visIdx = convWords.size() - 1 - tailOffset;
                if (visIdx >= 0 && visIdx < convWords.size() && !convWords.get(visIdx).equals(incoming.get(common))) {
                    convWords.set(visIdx, incoming.get(common));
                    convTargetList.set(common, incoming.get(common));
                    convDirtyRender = true;
                }
            }
            common++;
        }

        // If incoming is strictly shorter than already-accepted target, ignore brief ASR shrinkage
        if (incoming.size() <= convTargetList.size() && common == incoming.size()) {
            return;
        }

        // Only replace un-emitted tail in convQueue if the very last 1-2 words changed before emission
        int prevTailUnemitted = convTargetList.size() - common;
        if (prevTailUnemitted > 0 && prevTailUnemitted <= convQueue.size()) {
            for (int r = 0; r < prevTailUnemitted; r++) {
                convQueue.pollLast();
            }
            while (convTargetList.size() > common) {
                convTargetList.remove(convTargetList.size() - 1);
            }
        } else if (prevTailUnemitted > 0 && convQueue.isEmpty() && prevTailUnemitted == 1 && !convWords.isEmpty()) {
            // Smooth in-place correction of the single most recent word (no flicker)
            convWords.set(convWords.size() - 1, incoming.get(common));
            convTargetList.set(common, incoming.get(common));
            convDirtyRender = true;
            common++;
        } else if (prevTailUnemitted > 0) {
            // Divergence deeper in history: never re-queue old words; only accept genuinely newer tail beyond target size
            common = convTargetList.size();
        }

        for (int i = common; i < incoming.size(); i++) {
            String w = incoming.get(i);
            convQueue.offerLast(w);
            convTargetList.add(w);
        }
        // Cap queue safety to prevent unbounded backlog on very long monologues
        while (convQueue.size() > 24) {
            convQueue.pollFirst();
        }
    }

    private static int measureFirstLineWordCount(android.text.TextPaint paint, float maxWidthPx, java.util.ArrayList<String> words) {
        if (words.isEmpty() || maxWidthPx <= 10f) return 0;
        // 29.17: Prefer Android's exact rendered TextView Layout line break over manual measureText() sum
        try {
            if (currentOrbLabel != null) {
                android.text.Layout lay = currentOrbLabel.getLayout();
                if (lay != null && lay.getLineCount() >= 2) {
                    int line0End = lay.getLineEnd(0);
                    int pos = 0;
                    int exactWords = 0;
                    for (int i = 0; i < words.size(); i++) {
                        int nextPos = pos + (i > 0 ? 1 : 0) + words.get(i).length();
                        if (nextPos <= line0End) {
                            exactWords++;
                            pos = nextPos;
                        } else {
                            break;
                        }
                    }
                    if (exactWords > 0 && exactWords < words.size()) {
                        return exactWords;
                    }
                }
            }
        } catch (Throwable ignored) {}
        float spaceW = paint.measureText(" ");
        float lineW = 0f;
        int count = 0;
        for (int i = 0; i < words.size(); i++) {
            float ww = paint.measureText(words.get(i));
            if (count == 0) {
                lineW = ww;
                count = 1;
            } else if (lineW + spaceW + ww <= maxWidthPx) {
                lineW += spaceW + ww;
                count++;
            } else {
                break;
            }
        }
        return count;
    }

    private static int countWrappedLines(android.text.TextPaint paint, float maxWidthPx, java.util.ArrayList<String> words) {
        if (words.isEmpty() || maxWidthPx <= 10f) return 0;
        float spaceW = paint.measureText(" ");
        int lines = 1;
        float lineW = 0f;
        for (int i = 0; i < words.size(); i++) {
            float ww = paint.measureText(words.get(i));
            if (lineW == 0f) {
                lineW = ww;
            } else if (lineW + spaceW + ww <= maxWidthPx) {
                lineW += spaceW + ww;
            } else {
                lines++;
                lineW = ww;
            }
        }
        return lines;
    }

    private static void stepDissolveTypewriter(float dtSec) {
        if (currentOrbLabel == null) return;
        float availW = 0f;
        if (currentMarqueeViewport != null && currentMarqueeViewport.getWidth() > 0) {
            availW = currentMarqueeViewport.getWidth() - currentOrbLabel.getPaddingLeft() - currentOrbLabel.getPaddingRight() - 4f;
        } else if (currentOrbLabel.getWidth() > 0) {
            availW = currentOrbLabel.getWidth() - currentOrbLabel.getPaddingLeft() - currentOrbLabel.getPaddingRight() - 4f;
        }

        // 1. Handle smooth top-line eviction when 3rd line is needed
        if (convEvictingTop) {
            convEvictProgress += dtSec / CONV_EVICT_SEC;
            convDirtyRender = true;
            float lineH = currentOrbLabel.getLineHeight() > 0 ? (float) currentOrbLabel.getLineHeight() : 28f;
            if (convEvictProgress >= 1f) {
                int toRemove = Math.min(convEvictCount, convWords.size());
                for (int r = 0; r < toRemove; r++) {
                    convWords.remove(0);
                    convWordAlphas.remove(0);
                }
                convEvictingTop = false;
                convEvictProgress = 0f;
                convEvictCount = 0;
                convLastEvictMs = SystemClock.uptimeMillis();
                currentOrbLabel.setTranslationY(0f);
            } else {
                float ease = 1f - (1f - convEvictProgress) * (1f - convEvictProgress);
                currentOrbLabel.setTranslationY(-ease * lineH);
            }
        }

        // 2. Adaptive conveyor pacing from queue -> visible words
        int qSize = convQueue.size();
        if (qSize > 0 && !convEvictingTop) {
            float cadenceSec;
            if (decodingMode || qSize >= 7) {
                cadenceSec = 0.045f;
            } else if (qSize >= 4) {
                cadenceSec = 0.065f;
            } else if (qSize >= 2) {
                cadenceSec = 0.08f;
            } else {
                // Short settling time for a single trailing word
                cadenceSec = convWords.isEmpty() ? 0.01f : 0.085f;
            }
            convPaceAccumSec += dtSec;
            if (convPaceAccumSec >= cadenceSec) {
                convPaceAccumSec = 0f;
                String nextW = convQueue.pollFirst();
                if (nextW != null) {
                    // Check if adding this word overflows 2 lines; if so, smoothly evict top line first
                    if (availW > 20f && !convWords.isEmpty()) {
                        convWords.add(nextW);
                        int lines = countWrappedLines(currentOrbLabel.getPaint(), availW, convWords);
                        convWords.remove(convWords.size() - 1);
                        if (lines > 2) {
                            long nowMs = SystemClock.uptimeMillis();
                            if (nowMs - convLastEvictMs >= CONV_MIN_HOLD_MS || qSize >= 5) {
                                int line1Words = measureFirstLineWordCount(currentOrbLabel.getPaint(), availW, convWords);
                                if (line1Words > 0 && line1Words < convWords.size()) {
                                    convQueue.offerFirst(nextW);
                                    convEvictingTop = true;
                                    convEvictCount = line1Words;
                                    convEvictProgress = 0f;
                                    convDirtyRender = true;
                                } else {
                                    convWords.add(nextW);
                                    convWordAlphas.add(0.06f);
                                    convDirtyRender = true;
                                }
                            } else {
                                // Hold briefly until min-hold window passes
                                convQueue.offerFirst(nextW);
                            }
                        } else {
                            convWords.add(nextW);
                            convWordAlphas.add(0.06f);
                            convDirtyRender = true;
                        }
                    } else {
                        convWords.add(nextW);
                        convWordAlphas.add(0.06f);
                        convDirtyRender = true;
                    }
                }
            }
        }

        // 3. Advance per-word smooth fade-in (180ms, zero flicker)
        for (int i = 0; i < convWordAlphas.size(); i++) {
            float a = convWordAlphas.get(i);
            if (a < 1f) {
                a = Math.min(1f, a + dtSec / CONV_WORD_FADE_SEC);
                convWordAlphas.set(i, a);
                convDirtyRender = true;
            }
        }

        if (!convDirtyRender) return;
        convDirtyRender = false;

        if (convWords.isEmpty()) {
            currentOrbLabel.setText("");
            return;
        }
        SpannableStringBuilder ssb = new SpannableStringBuilder();
        for (int i = 0; i < convWords.size(); i++) {
            if (i > 0) ssb.append(' ');
            int start = ssb.length();
            ssb.append(convWords.get(i));
            int end = ssb.length();
            float a = convWordAlphas.get(i);
            if (convEvictingTop && i < convEvictCount) {
                a *= Math.max(0f, 1f - convEvictProgress);
            }
            int alphaByte = Math.max(0, Math.min(255, Math.round(a * 255f)));
            ssb.setSpan(new ForegroundColorSpan(Color.argb(alphaByte, 248, 250, 252)),
                    start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        currentOrbLabel.setAlpha(1f);
        currentOrbLabel.setText(ssb, TextView.BufferType.SPANNABLE);
    }

    private static CharSequence formatLiquidInkText(String text) {
        SpannableStringBuilder ssb = new SpannableStringBuilder(text);
        int len = text.length();
        // Soft liquid-ink fade on the trailing 1-3 freshly typed characters
        int[] alphas = new int[] { 215, 165, 115 };
        for (int k = 0; k < alphas.length; k++) {
            int idx = len - 1 - k;
            if (idx >= 0) {
                int col = Color.argb(alphas[k], 248, 250, 252);
                ssb.setSpan(new ForegroundColorSpan(col), idx, idx + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return ssb;
    }


    public static void updateRms(int rms) {
        if (rms < 0) rms = 0;
        if (rms > 16000) rms = 16000;
        latestRms = rms;
    }

    public static void showListening(final Context fallbackCtx) {
        final long gen = SESSION_GEN.incrementAndGet();
        MAIN.removeCallbacks(DOWNLOAD_HIDE_RUNNABLE);
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (gen != SESSION_GEN.get()) return;
                MAIN.removeCallbacks(DOWNLOAD_HIDE_RUNNABLE);
                ReikoAiFloatingOverlay.hideClusterAndGestures();
                haptic(fallbackCtx, HAPTIC_START);
                recordingStartMs = SystemClock.uptimeMillis();
                decodingMode = false;
                holdSmartNoTextMode = false;
                warningFlickerMode = false;
                orbCollapsed = false;
                speechStarted = false;
                hasPartialText = false;
                lastPartialText = "";
                liveTextMode = fallbackCtx != null && GboardVoiceSelectorSettings.isLivePartialTextEnabled(fallbackCtx);
                latestRms = 0;
                smoothedEnergy = 0f;
                showing = true;
                telegramLiveActive = false;
                String curEng = GboardVoiceSelectorSettings.getActiveEngine(fallbackCtx);
                String activeModelLabel = GboardVoiceSelectorSettings.ENGINE_TINYASR.equals(curEng)
                        ? "TinyASR"
                        : (GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(curEng) ? "Говорун 2" : "GigaAM-v4");
                // 29.24: Cloud overlay is completely independent of Fluid Cloud / Promoted Notifications.
                try {
                    ReikoFluidCloudController.showListeningSync(fallbackCtx, false, 0L, activeModelLabel);
                } catch (Throwable ignored) {}
                orbMode = true;
                attachOrb(fallbackCtx);
                if (currentRoot != null) {
                    startFrameLoop();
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
                startFrameLoop();
                ReikoScreenDebugStore.captureLater(fallbackCtx, "pill", 350L);
            }
        });
    }

    public static void showHoldSmartListening(final Context fallbackCtx, final long countdownMs, final String modelLabel) {
        final long gen = SESSION_GEN.incrementAndGet();
        MAIN.removeCallbacks(DOWNLOAD_HIDE_RUNNABLE);
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (gen != SESSION_GEN.get()) return;
                MAIN.removeCallbacks(DOWNLOAD_HIDE_RUNNABLE);
                ReikoAiFloatingOverlay.hideAll();
                haptic(fallbackCtx, HAPTIC_START);
                recordingStartMs = SystemClock.uptimeMillis();
                decodingMode = false;
                holdSmartNoTextMode = true;
                holdLockWordCount = 0;
                lastHoldLockTickSec = -1L;
                boolean isGigaHold = modelLabel != null && modelLabel.contains("GigaAM");
                directGigaSessionActive = isGigaHold;
                if (isGigaHold) conveyorBadgeActive = true;
                warningFlickerMode = false;
                orbCollapsed = false;
                speechStarted = true;
                hasPartialText = false;
                lastPartialText = "";
                liveTextMode = false;
                latestRms = 0;
                smoothedEnergy = 0.18f;
                showing = true;
                telegramLiveActive = false;
                // 29.24: Cloud overlay is independent of Fluid Cloud / Promoted Notifications.
                try {
                    ReikoFluidCloudController.showListeningSync(fallbackCtx, true, countdownMs, modelLabel);
                } catch (Throwable ignored) {}
                orbMode = true;
                attachOrb(fallbackCtx);
                // 29.33: Restore GigaAM flags after removeCurrentPill() inside attachOrb()
                directGigaSessionActive = isGigaHold;
                if (isGigaHold) conveyorBadgeActive = true;
                if (currentGigaBadge != null) {
                    currentGigaBadge.setGigaMode(conveyorBadgeActive || twoPassRefiningMode || directGigaSessionActive);
                }
                if (currentRoot != null) {
                    if (currentOrbLabel != null) {
                        currentOrbLabel.setText(ReikoFluidCloudController.isPromotedActive() ? "" : "0:00");
                    }
                    startFrameLoop();
                    return;
                }
                orbMode = false;
                attachAndStyle(fallbackCtx);
                // 29.33: Restore GigaAM flags after removeCurrentPill() inside fallback attachAndStyle()
                directGigaSessionActive = isGigaHold;
                if (isGigaHold) conveyorBadgeActive = true;
                if (currentTimerView != null) {
                    currentTimerView.setText("0:00");
                }
                startFrameLoop();
            }
        });
    }

    public static void setWarningFlicker(final boolean active) {
        setWarningFlickerLevel(active ? 1 : 0);
    }

    public static void setWarningFlickerLevel(final int level) {
        final int clamped = Math.max(0, Math.min(2, level));
        warningFlickerLevel = clamped;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                warningFlickerMode = clamped > 0;
                if (currentCloudBg != null) {
                    currentCloudBg.setWarningRed(clamped > 0);
                }
            }
        });
    }

    public static void showDecoding(final Context fallbackCtx) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!showing && currentRoot == null) {
                    return;
                }
                try { ReikoFluidCloudController.showDecoding(fallbackCtx); } catch (Throwable ignored) {}
                if (currentRoot == null) {
                    return;
                }
                decodingMode = true;
                warningFlickerMode = false;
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

    /** 29.28: Quietly show/hide shimmering Gemini-style G✦ badge when background GigaAM conveyor is active. */
    public static void setConveyorBadgeVisible(final boolean visible) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                conveyorBadgeActive = visible;
                if (currentGigaBadge != null) {
                    currentGigaBadge.setGigaMode(visible);
                    currentGigaBadge.setVisibility(visible ? View.VISIBLE : View.GONE);
                }
            }
        });
    }

    /** 29.28: Visual indicator for GigaAM-v4 conveyor/2-Pass refining stage with shimmering G✦ badge. */
    public static void showTwoPassRefining(final Context fallbackCtx) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                MAIN.removeCallbacks(DOWNLOAD_HIDE_RUNNABLE);
                twoPassRefiningMode = true;
                conveyorBadgeActive = true;
                decodingMode = true;
                warningFlickerMode = false;
                latestRms = 0;
                if (!showing || currentRoot == null) {
                    showDownloadStatus(fallbackCtx, "GigaAM уточняет…");
                }
                dismissCancelPopup();
                if (currentGigaBadge != null) {
                    currentGigaBadge.setGigaMode(true);
                    currentGigaBadge.setVisibility(View.VISIBLE);
                }
                if (currentCloudBg != null) {
                    currentCloudBg.setDecoding(true);
                }
                if (currentMarqueeViewport != null) {
                    currentMarqueeViewport.setVisibility(View.VISIBLE);
                }
                if (currentOrbLabel != null) {
                    currentOrbLabel.setVisibility(View.VISIBLE);
                    currentOrbLabel.setTextColor(Color.parseColor("#E0F2FE"));
                    currentOrbLabel.setText("GigaAM уточняет…");
                    currentOrbLabel.setTranslationX(0f);
                }
                rollerCurrentY = 0f;
                rollerTargetY = 0f;
                rollerLerpActive = false;
                if (currentRollerScroll != null) {
                    currentRollerScroll.scrollTo(0, 0);
                }
            }
        });
    }

    /** 29.28: Brief non-blocking confirmation pill after GigaAM-v4 conveyor finishes. */
    public static void showTwoPassResult(final Context fallbackCtx, final String statusText, final long autoHideMs) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                twoPassRefiningMode = false;
                conveyorBadgeActive = true;
                showDownloadStatus(fallbackCtx, statusText);
                if (currentGigaBadge != null) {
                    currentGigaBadge.setGigaMode(true);
                    currentGigaBadge.setVisibility(View.VISIBLE);
                }
                if (currentOrbLabel != null) {
                    currentOrbLabel.setTextColor(Color.parseColor("#E0F2FE"));
                }
                rollerCurrentY = 0f;
                rollerTargetY = 0f;
                rollerLerpActive = false;
                if (currentRollerScroll != null) {
                    currentRollerScroll.scrollTo(0, 0);
                }
                hideDownloadStatusDelayed(autoHideMs);
            }
        });
    }

    private static final Runnable DOWNLOAD_HIDE_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            // 29.41: Never kill an active listening dictation if a new session started within 1.4s
            if (showing && !decodingMode) return;
            hide();
        }
    };

    /**
     * 29.1: Shows or updates GigaAM-v4 download progress inside the floating cloud pill.
     * Safe when keyboard is hidden (no-ops silently if IME window isn't attached).
     */
    public static void showDownloadStatus(final Context fallbackCtx, final String statusText) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                MAIN.removeCallbacks(DOWNLOAD_HIDE_RUNNABLE);
                if (!showing || currentRoot == null) {
                    ReikoAiFloatingOverlay.hideAll();
                    recordingStartMs = SystemClock.uptimeMillis();
                    decodingMode = true;
                    orbCollapsed = false;
                    speechStarted = false;
                    hasPartialText = false;
                    liveTextMode = true;
                    latestRms = 0;
                    smoothedEnergy = 0.25f;
                    showing = true;
                    orbMode = true;
                    attachOrb(fallbackCtx);
                    if (currentRoot != null) {
                        startFrameLoop();
                    } else {
                        showing = false;
                        return;
                    }
                }
                decodingMode = true;
                dismissCancelPopup();
                if (currentOrbLabel != null && statusText != null) {
                    currentOrbLabel.setVisibility(View.VISIBLE);
                    currentOrbLabel.setText(statusText);
                    currentOrbLabel.setTranslationX(0f);
                } else if (currentTimerView != null && statusText != null) {
                    currentTimerView.setText(statusText);
                }
            }
        });
    }

    public static void hideDownloadStatusDelayed(final long delayMs) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                MAIN.removeCallbacks(DOWNLOAD_HIDE_RUNNABLE);
                MAIN.postDelayed(DOWNLOAD_HIDE_RUNNABLE, Math.max(0L, delayMs));
            }
        });
    }

    public static void hide() {
        final long gen = SESSION_GEN.incrementAndGet();
        MAIN.removeCallbacks(DOWNLOAD_HIDE_RUNNABLE);
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (gen != SESSION_GEN.get()) return;
                MAIN.removeCallbacks(DOWNLOAD_HIDE_RUNNABLE);
                showing = false;
                decodingMode = false;
                twoPassRefiningMode = false;
                conveyorBadgeActive = false;
                directGigaSessionActive = false;
                holdSmartNoTextMode = false;
                warningFlickerMode = false;
                orbMode = false;
                orbCollapsed = false;
                speechStarted = false;
                hasPartialText = false;
                latestRms = 0;
                smoothedEnergy = 0f;
                stopFrameLoop();
                try { ReikoFluidCloudController.hide(currentHost != null ? currentHost.getContext() : null); } catch (Throwable ignored) {}
                try {
                    InputMethodService ime = GboardTrackpadRuntime.getCurrentIme();
                    Window w = (ime != null && ime.getWindow() != null) ? ime.getWindow().getWindow() : null;
                    applyHighRefreshRateHint(w, currentRoot, false);
                } catch (Throwable ignored) {}
                fadeOutAndRemoveCurrentPill();
            }
        });
    }

    private static void dismissCloudDialog(final Dialog dlg) {
        try {
            if (dlg != null && dlg.isShowing()) {
                dlg.dismiss();
            }
        } catch (Throwable ignored) {}
    }

    private static void fadeOutAndRemoveCurrentPill() {
        final ViewGroup host = currentHost;
        final FrameLayout root = currentRoot;
        final Dialog cloudDlg = currentCloudDialog;
        if (root == null || host == null) {
            removeCurrentPill();
            return;
        }
        currentCloudDialog = null;
        currentRoot = null;
        currentCloudBg = null;
        currentContent = null;
        currentWaveform = null;
        currentTimerView = null;
        currentStopBtn = null;
        dismissCancelPopup();
        currentOrbCancelAnchor = null;
        currentOrbPulse = null;
        currentOrbLabel = null;
        currentRollerScroll = null;
        currentRollerFadeContainer = null;
        currentGigaBadge = null;
        rollerCurrentY = 0f;
        rollerTargetY = 0f;
        rollerLerpActive = false;
        lastRollerSettled = "";
        lastRollerTail = "";
        liveTailSpan = null;
        liveTailShimmerPhase = 0f;
        lastShimmerInvalidateMs = 0L;
        cloudExpandAnimActive = false;
        if (cancelGlideAnimator != null) {
            try { cancelGlideAnimator.cancel(); } catch (Throwable ignored) {}
            cancelGlideAnimator = null;
        }
        twoPassRefiningMode = false;
        conveyorBadgeActive = false;
        directGigaSessionActive = false;
        currentGigaBadge = null;
        currentMarqueeViewport = null;
        currentLeftFade = null;
        marqueeTargetTx = 0f;
        marqueeCurrentTx = 0f;
        resetDissolveTypewriter();
        lastMistChunk = "";
        currentHost = null;
        try {
            root.animate().cancel();
            root.animate()
                    .alpha(0f)
                    .scaleX(0.90f)
                    .scaleY(0.90f)
                    .setDuration(90L)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            try { root.setKeepScreenOn(false); } catch (Throwable ignored) {}
                            dismissCloudDialog(cloudDlg);
                            try {
                                host.removeView(root);
                            } catch (Throwable ignored) {}
                        }
                    })
                    .start();
        } catch (Throwable t) {
            dismissCloudDialog(cloudDlg);
            try {
                host.removeView(root);
            } catch (Throwable ignored) {}
        }
    }

    private static void removeCurrentPill() {
        dismissCloudDialog(currentCloudDialog);
        currentCloudDialog = null;
        try {
            if (currentHost != null && currentRoot != null) {
                currentRoot.animate().cancel();
                currentHost.removeView(currentRoot);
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
        currentRoot = null;
        currentCloudBg = null;
        currentContent = null;
        currentWaveform = null;
        currentTimerView = null;
        currentStopBtn = null;
        dismissCancelPopup();
        currentOrbCancelAnchor = null;
        currentOrbPulse = null;
        currentOrbLabel = null;
        currentRollerScroll = null;
        currentRollerFadeContainer = null;
        currentGigaBadge = null;
        rollerCurrentY = 0f;
        rollerTargetY = 0f;
        rollerLerpActive = false;
        lastRollerSettled = "";
        lastRollerTail = "";
        liveTailSpan = null;
        liveTailShimmerPhase = 0f;
        lastShimmerInvalidateMs = 0L;
        cloudExpandAnimActive = false;
        if (cancelGlideAnimator != null) {
            try { cancelGlideAnimator.cancel(); } catch (Throwable ignored) {}
            cancelGlideAnimator = null;
        }
        twoPassRefiningMode = false;
        conveyorBadgeActive = false;
        directGigaSessionActive = false;
        currentGigaBadge = null;
        currentMarqueeViewport = null;
        currentLeftFade = null;
        marqueeTargetTx = 0f;
        marqueeCurrentTx = 0f;
        resetDissolveTypewriter();
        lastMistChunk = "";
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
        boolean isGovDirectMinimal = GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(
                GboardVoiceSelectorSettings.getActiveEngine(ctx))
                && !holdSmartNoTextMode
                && GboardVoiceSelectorSettings.GOVORUN_PREVIEW_DIRECT.equals(
                        GboardVoiceSelectorSettings.getGovorunPreviewMode(ctx));
        boolean isFieldMode = GboardVoiceSelectorSettings.UI_MODE_FIELD.equals(uiMode) || isGovDirectMinimal;
        int contentHeightPx = Math.round((isFieldMode ? 36f : (isToolbarMode ? 42f : 58f)) * d);
        // 0925-24: Shift waveform leftward (aligned under Notes ←) & cancel × rightward (aligned under Готово)
        int haloPadLeft = Math.round((isFieldMode ? 14f : (isToolbarMode ? 14f : 12f)) * d);
        int haloPadRight = Math.round((isFieldMode ? 14f : (isToolbarMode ? 14f : 10f)) * d);
        int haloPadY = Math.round(8f * d);
        int pillHeightPx = contentHeightPx + haloPadY * 2;
        int topMarginPx = computeAnchorTopInDecor(w, decor, pillHeightPx, d, isToolbarMode, isFieldMode);

        // Outer host so background elliptical RadialGradient fades cleanly to 0% before view bounds
        FrameLayout root = new FrameLayout(ctx);
        root.setTag(TAG_PILL);
        root.setKeepScreenOn(GboardVoiceSelectorSettings.isKeepScreenOnDictation(ctx));
        root.setClipChildren(false);
        root.setClipToPadding(false);

        int softness = GboardVoiceSelectorSettings.getCloudSoftness(ctx);
        CloudGlowBgView cloudBg = new CloudGlowBgView(ctx, softness);
        FrameLayout.LayoutParams bgLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(cloudBg, bgLp);

        LinearLayout content = new LinearLayout(ctx);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(haloPadLeft, haloPadY, haloPadRight, haloPadY);
        content.setMinimumWidth(Math.round((isFieldMode ? 68f : (isToolbarMode ? 168f : 192f)) * d));
        FrameLayout.LayoutParams contentLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, pillHeightPx, Gravity.CENTER);
        root.addView(content, contentLp);

        float waveScale = GboardVoiceSelectorSettings.getCloudWaveScale(ctx) / 100f;
        int rawPulsePx = Math.round(30f * waveScale * d);
        int pulsePx = Math.min(rawPulsePx, contentHeightPx);
        // 29.30 Variant A: Stack T✦/G✦ badge in bottom-right corner of OrbPulseView (0 dp text shift)
        FrameLayout orbSlot = new FrameLayout(ctx);
        orbSlot.setClipChildren(false);
        orbSlot.setClipToPadding(false);
        LinearLayout.LayoutParams orbSlotLp = new LinearLayout.LayoutParams(pulsePx, pulsePx);
        orbSlot.setLayoutParams(orbSlotLp);

        OrbPulseView pulse = new OrbPulseView(ctx);
        orbSlot.addView(pulse, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        GigaAmAiBadgeView gigaBadge = new GigaAmAiBadgeView(ctx, d);
        int badgePx = Math.round(17f * d);
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(badgePx, badgePx, Gravity.BOTTOM | Gravity.END);
        badgeLp.rightMargin = -Math.round(4f * d);
        badgeLp.bottomMargin = -Math.round(2f * d);
        gigaBadge.setLayoutParams(badgeLp);
        currentGigaBadge = gigaBadge;
        gigaBadge.setGigaMode(conveyorBadgeActive || twoPassRefiningMode || directGigaSessionActive);
        gigaBadge.setVisibility(View.VISIBLE);
        orbSlot.addView(gigaBadge);
        content.addView(orbSlot);

        float userSp = GboardVoiceSelectorSettings.getCloudTextSp(ctx);
        telegram3LineMode = GboardVoiceSelectorSettings.isCloudTelegram3LineMode(ctx);
        int rollerLines = GboardVoiceSelectorSettings.getCloudRollerLines(ctx);
        liveTailAccentColor = GboardVoiceSelectorSettings.ACCENT_NEON_PINK.equals(
                GboardVoiceSelectorSettings.getCloudLiveTailAccent(ctx)) ? 0xFFFF7AD9 : 0xFF5EB8FF;
        twoLineMode = telegram3LineMode || GboardVoiceSelectorSettings.isCloudTwoLineMode(ctx);

        TextView label = new TextView(ctx);
        label.setText("Слушаю…");
        label.setTextColor(Color.parseColor("#F8FAFC"));
        float rollerSp = rollerLines >= 4 ? Math.min(userSp, 13.5f) : Math.min(userSp, 14.0f);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, telegram3LineMode ? rollerSp : (twoLineMode ? Math.min(userSp, 16f) : userSp));
        label.setShadowLayer(5f * d, 0f, 1.5f * d, Color.argb(215, 6, 4, 16));
        if (Build.VERSION.SDK_INT >= 28) {
            label.setTypeface(Typeface.create(Typeface.SANS_SERIF, 400, false));
        } else {
            label.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        }
        label.setPadding(0, 0, Math.round(4f * d), 0);
        label.setIncludeFontPadding(false);
        // 29.29: Keep 'Слушаю…' and Line 1 dead-center on the oscillogram–cancel horizontal axis!
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setLineSpacing(0f, telegram3LineMode ? 1.14f : 1f);
        int lines = telegram3LineMode ? rollerLines : (twoLineMode ? 2 : 1);
        if (!telegram3LineMode && label.getLineHeight() * lines > contentHeightPx) {
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    label.getTextSize() * (contentHeightPx - 2f) / (lines * label.getLineHeight()));
        }
        if (Build.VERSION.SDK_INT >= 23) {
            label.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
            label.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        }
        label.setSingleLine(!twoLineMode);
        label.setEllipsize(null);
        label.setHorizontallyScrolling(!twoLineMode);

        FrameLayout viewport;
        LiveRollerScrollView rollerScroll = null;
        VerticalFadeScrollContainer rollerFade = null;
        int effectiveViewportH = contentHeightPx;
        if (telegram3LineMode && !isFieldMode) {
            label.setMaxLines(Integer.MAX_VALUE);
            int lineH = Math.max(Math.round(18f * d), label.getLineHeight());
            effectiveViewportH = Math.max(contentHeightPx, Math.round(lineH * rollerLines + 4f * d));
            rollerScroll = new LiveRollerScrollView(ctx);
            rollerScroll.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            label.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            rollerScroll.addView(label);
            rollerFade = new VerticalFadeScrollContainer(ctx, Math.round(18f * d));
            LinearLayout.LayoutParams rfLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, effectiveViewportH);
            rfLp.leftMargin = Math.round(11f * d);
            rollerFade.setLayoutParams(rfLp);
            rollerFade.setClipChildren(true);
            rollerFade.setClipToPadding(true);
            rollerFade.addView(rollerScroll);
            viewport = rollerFade;
        } else {
            label.setLines(lines);
            AlphaFadeViewport afv = new AlphaFadeViewport(ctx, Math.round(28f * d));
            LinearLayout.LayoutParams vpLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, contentHeightPx);
            vpLp.leftMargin = Math.round(11f * d);
            afv.setLayoutParams(vpLp);
            afv.setClipChildren(true);
            afv.setClipToPadding(true);
            afv.setVisibility(isFieldMode ? View.GONE : View.VISIBLE);
            afv.setAllowWrap(twoLineMode);
            FrameLayout.LayoutParams labelLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL | Gravity.START);
            label.setLayoutParams(labelLp);
            afv.addView(label);
            viewport = afv;
        }

        View leftFade = new View(ctx);
        leftFade.setVisibility(View.GONE);
        content.addView(viewport);

        // 29.19_fortest: Removed decorative "И" badge inside dictation cloud (clean waveform + text + ×).

        // Invisible layout anchor reserving exact right-side space; real clickable × lives in PopupWindow
        View cancelAnchor = new View(ctx);
        int cancelAnchorPx = Math.round(32f * d);
        LinearLayout.LayoutParams cancelAnchorLp = new LinearLayout.LayoutParams(cancelAnchorPx, cancelAnchorPx);
        cancelAnchorLp.leftMargin = Math.round(6f * d);
        cancelAnchor.setLayoutParams(cancelAnchorLp);
        cancelAnchor.setVisibility(View.GONE);
        content.addView(cancelAnchor);
        cancelAnchor.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (v == currentOrbCancelAnchor && v.getVisibility() == View.INVISIBLE) syncCancelPopupPosition(false);
        });

        root.setContentDescription("Завершить диктовку");
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!decodingMode) {
                    ReikoVoiceRouter.stopGovorunDictation("Распознаю…", false);
                }
            }
        });

        // 0925-27: Seamless borderless CloudGlowBgView directly in decor (zero frosted-glass capsule edges!)
        int initScreenW = decor.getWidth() > 0 ? decor.getWidth() : ctx.getResources().getDisplayMetrics().widthPixels;
        int targetCloudW = Math.round(initScreenW * (isFieldMode ? 0.62f : (GboardVoiceSelectorSettings.getCloudWidthPct(ctx) / 100f)));
        currentCloudDialog = null;
        int effectiveCloudH = (telegram3LineMode && !isFieldMode)
                ? Math.max(pillHeightPx, effectiveViewportH + haloPadY * 2)
                : pillHeightPx;
        contentLp.height = effectiveCloudH;
        content.setLayoutParams(contentLp);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                targetCloudW, effectiveCloudH, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        flp.topMargin = topMarginPx;
        decor.addView(root, flp);
        root.setAlpha(0f);
        root.setScaleX(0.86f);
        root.setScaleY(0.86f);
        root.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(180L)
                .setInterpolator(new DecelerateInterpolator())
                .start();

        currentHost = decor;
        currentRoot = root;
        currentCloudBg = cloudBg;
        currentContent = content;
        currentOrbPulse = pulse;
        currentGigaBadge = gigaBadge;
        currentOrbLabel = label;
        currentOrbCancelAnchor = cancelAnchor;
        currentOrbCancelBtn = null;
        currentCancelPopup = null;
        currentMarqueeViewport = viewport;
        currentRollerScroll = rollerScroll;
        currentRollerFadeContainer = rollerFade;
        lastRollerSettled = "";
        lastRollerTail = "";
        liveTailSpan = null;
        liveTailShimmerPhase = 0f;
        lastShimmerInvalidateMs = 0L;
        cloudExpandAnimActive = false;
        currentLeftFade = leftFade;
        marqueeTargetTx = 0f;
        marqueeCurrentTx = 0f;
        resetDissolveTypewriter();
        lastMistChunk = "";
        applyHighRefreshRateHint(w, root, true);
    }

    private static void collapsePillToCompactWaveform() {
        if (currentRoot == null || currentContent == null || orbCollapsed) return;
        orbCollapsed = true;
        final float d = currentRoot.getContext().getResources().getDisplayMetrics().density;
        if (currentOrbLabel != null) {
            currentOrbLabel.animate().cancel();
            currentOrbLabel.animate()
                    .alpha(0f)
                    .setDuration(160L)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            if (orbCollapsed && !decodingMode && !hasPartialText && currentOrbLabel != null) {
                                currentOrbLabel.setVisibility(View.GONE);
                                if (currentContent != null) {
                                    currentContent.setMinimumWidth(Math.round(112f * d));
                                    currentContent.setPadding(Math.round(18f * d), 0, Math.round(18f * d), 0);
                                }
                            }
                        }
                    })
                    .start();
        }
    }

    private static void expandOrbToDecoding() {
        if (currentRoot == null || currentContent == null) return;
        orbCollapsed = false;
        final float d = currentRoot.getContext().getResources().getDisplayMetrics().density;
        currentContent.setPadding(Math.round(18f * d), 0, Math.round(20f * d), 0);
        currentContent.setMinimumWidth(Math.round(156f * d));
        dismissCancelPopup();
        if (currentOrbCancelAnchor != null) {
            currentOrbCancelAnchor.setVisibility(View.GONE);
        }
        if (currentOrbPulse != null) {
            currentOrbPulse.animate().translationX(0f).setDuration(120L).start();
        }
        if (currentCloudBg != null) {
            currentCloudBg.setDecoding(true);
        }
        if (currentLeftFade != null) currentLeftFade.setVisibility(View.GONE);
        if (currentMarqueeViewport instanceof AlphaFadeViewport) {
            AlphaFadeViewport afv = (AlphaFadeViewport) currentMarqueeViewport;
            afv.setAllowWrap(false);
            afv.setLeftFadeActive(false);
            afv.setRightFadeActive(false);
        }
        marqueeTargetTx = 0f;
        marqueeCurrentTx = 0f;
        resetDissolveTypewriter();
        lastMistChunk = "";
        if (currentMarqueeViewport != null) {
            ViewGroup.LayoutParams vlp = currentMarqueeViewport.getLayoutParams();
            if (vlp instanceof LinearLayout.LayoutParams) {
                vlp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                ((LinearLayout.LayoutParams) vlp).weight = 0f;
                currentMarqueeViewport.setLayoutParams(vlp);
            }
            currentMarqueeViewport.setVisibility(View.VISIBLE);
        }
        if (currentRoot != null) {
            ViewGroup.LayoutParams rlp = currentRoot.getLayoutParams();
            if (rlp != null) {
                rlp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                currentRoot.setLayoutParams(rlp);
            }
        }
        if (currentContent != null) {
            ViewGroup.LayoutParams clp = currentContent.getLayoutParams();
            if (clp != null) {
                clp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                currentContent.setLayoutParams(clp);
            }
            currentContent.setGravity(Gravity.CENTER);
        }
        if (currentOrbLabel != null) {
            currentOrbLabel.animate().cancel();
            currentOrbLabel.setTranslationX(0f);
            currentOrbLabel.setLines(1);
            currentOrbLabel.setText("Распознаю…");
            currentOrbLabel.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            currentOrbLabel.setVisibility(View.VISIBLE);
            currentOrbLabel.setAlpha(0f);
            currentOrbLabel.animate().alpha(1f).setDuration(160L).start();
        }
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

        int pillHeightPx = Math.round(42f * d);
        int topMarginPx = computeAnchorTopInDecor(w, decor, pillHeightPx, d, false, false);

        FrameLayout root = new FrameLayout(ctx);
        root.setTag(TAG_PILL);
        root.setClipChildren(false);

        int softness = GboardVoiceSelectorSettings.getCloudSoftness(ctx);
        CloudGlowBgView cloudBg = new CloudGlowBgView(ctx, softness);
        root.addView(cloudBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(Math.round(12f * d), Math.round(4f * d), Math.round(12f * d), Math.round(4f * d));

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

        WaveformView wave = new WaveformView(ctx);
        LinearLayout.LayoutParams waveLp = new LinearLayout.LayoutParams(
                Math.round(78f * d), Math.round(24f * d));
        waveLp.leftMargin = Math.round(10f * d);
        waveLp.rightMargin = Math.round(8f * d);
        wave.setLayoutParams(waveLp);
        pill.addView(wave);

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

        root.addView(pill, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, pillHeightPx, Gravity.CENTER));

        root.setOnClickListener(new View.OnClickListener() {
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

        decor.addView(root, flp);
        currentHost = decor;
        currentRoot = root;
        currentCloudBg = cloudBg;
        currentContent = pill;
        currentWaveform = wave;
        currentTimerView = timer;
        currentStopBtn = stopBtn;
    }

    private static int computeAnchorTopInDecor(Window w, ViewGroup decor, int pillHeightPx, float d, boolean toolbarMode, boolean fieldMode) {
        int decorH = decor.getHeight();
        int[] dLoc = new int[2];
        decor.getLocationInWindow(dLoc);

        if (toolbarMode) {
            // Anchor INSIDE the top toolbar row of the keyboard instead of floating above Notes text
            try {
                View inputArea = w.findViewById(android.R.id.inputArea);
                if (inputArea != null && inputArea.getHeight() > 0 && inputArea.getHeight() < decorH * 0.72f) {
                    int[] aLoc = new int[2];
                    inputArea.getLocationInWindow(aLoc);
                    int insideTop = (aLoc[1] - dLoc[1]) + Math.round(2f * d);
                    return Math.max(0, Math.min(insideTop, decorH - pillHeightPx));
                }
            } catch (Throwable ignored) {}
            return Math.max(0, decorH - Math.round(310f * d) - pillHeightPx);
        }

        if (fieldMode) {
            // Compact non-blocking badge hovering right at keyboard top edge
            try {
                View inputArea = w.findViewById(android.R.id.inputArea);
                if (inputArea != null && inputArea.getHeight() > 0) {
                    int[] aLoc = new int[2];
                    inputArea.getLocationInWindow(aLoc);
                    int aboveKb = (aLoc[1] - dLoc[1]) - pillHeightPx - Math.round(4f * d);
                    return Math.max(0, Math.min(aboveKb, decorH - pillHeightPx));
                }
            } catch (Throwable ignored) {}
        }

        // 'oval' mode: user-adjustable top zone from settings (default 14%)
        int topPct = GboardVoiceSelectorSettings.getCloudTopPct(decor.getContext());
        int topZone = Math.round(decorH * (topPct / 100f));
        int maxTop = decorH - pillHeightPx - Math.round(16f * d);
        View area = w.findViewById(android.R.id.inputArea);
        if (area != null && area.getHeight() > 0) {
            int[] loc = new int[2];
            area.getLocationInWindow(loc);
            int edge = loc[1] - dLoc[1];
            if (edge >= pillHeightPx) maxTop = Math.min(maxTop, edge - pillHeightPx);
        }
        return Math.max(0, Math.min(topZone, maxTop));
    }

    /**
     * Reusable rounded capsule / glass-pill background shared by live overlay and settings preview.
     * Supports 3 styles: glass_pill (Капсула), frosted_bar (Плашка), neon_pill (Неон).
     */
    public static final class CloudGlowBgView extends View {
        private RadialGradient[] cachedLobeShaders;
        private RadialGradient cachedTextCoreShader;
        private final Paint frostedScrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edgeBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private LinearGradient cachedEdgeShader;
        private float cachedEdgeW = -1f;
        private float cachedEdgeH = -1f;
        private float cachedShaderW = -1f;
        private float cachedShaderH = -1f;
        private float cachedShaderOpacity = -1f;
        private float cachedShaderViolet = -1f;
        private boolean cachedShaderDecoding = false;
        private boolean cachedShaderWarn = false;
        private boolean warningRed = false;
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bodyRect = new RectF();
        private final RectF glowRect = new RectF();
        private final float density;
        private float softnessRatio;
        private float violetRatio;
        private float opacityRatio;
        private float organicRatio;
        private float lensBlurPx;
        private String styleMode;
        private boolean decoding;
        private int lastW;
        private int lastH;
        private boolean lastDecoding;
        private boolean dirty = true;

        public CloudGlowBgView(Context context, int softnessPct) {
            super(context);
            this.density = context.getResources().getDisplayMetrics().density;
            this.softnessRatio = Math.max(0.30f, Math.min(0.60f, softnessPct / 100f));
            this.violetRatio = GboardVoiceSelectorSettings.getCloudViolet(context) / 100f;
            this.opacityRatio = GboardVoiceSelectorSettings.getCloudOpacity(context) / 100f;
            this.organicRatio = GboardVoiceSelectorSettings.getCloudOrganic(context) / 100f;
            this.lensBlurPx = GboardVoiceSelectorSettings.getCloudLensBlur(context);
            this.styleMode = GboardVoiceSelectorSettings.getCloudStyle(context);
            this.glowPaint.setStyle(Paint.Style.FILL);
        }

        public void setPreviewParams(int violetPct, int opacityPct, int softnessPct, String style) {
            setPreviewParams(violetPct, opacityPct, softnessPct, style, Math.round(organicRatio * 100f), Math.round(lensBlurPx));
        }

        public void setPreviewParams(int violetPct, int opacityPct, int softnessPct, String style, int organicPct, int blurPx) {
            this.violetRatio = Math.max(0f, Math.min(1f, violetPct / 100f));
            this.opacityRatio = Math.max(0.10f, Math.min(0.96f, opacityPct / 100f));
            this.softnessRatio = Math.max(0.30f, Math.min(0.60f, softnessPct / 100f));
            this.organicRatio = Math.max(0f, Math.min(1f, organicPct / 100f));
            this.lensBlurPx = Math.max(0f, Math.min(22f, blurPx));
            if (GboardVoiceSelectorSettings.CLOUD_STYLE_FROSTED_BAR.equals(style)) {
                this.styleMode = GboardVoiceSelectorSettings.CLOUD_STYLE_FROSTED_BAR;
            } else if (GboardVoiceSelectorSettings.CLOUD_STYLE_NEON_PILL.equals(style)) {
                this.styleMode = GboardVoiceSelectorSettings.CLOUD_STYLE_NEON_PILL;
            } else {
                this.styleMode = GboardVoiceSelectorSettings.CLOUD_STYLE_GLASS_PILL;
            }
            this.dirty = true;
            invalidate();
        }

        void setDecoding(boolean dec) {
            if (this.decoding != dec) {
                this.decoding = dec;
                this.dirty = true;
                invalidate();
            }
        }

        void setWarningRed(boolean warn) {
            if (this.warningRed != warn) {
                this.warningRed = warn;
                this.dirty = true;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;

            boolean isBar = GboardVoiceSelectorSettings.CLOUD_STYLE_FROSTED_BAR.equals(styleMode);
            boolean isNeon = GboardVoiceSelectorSettings.CLOUD_STYLE_NEON_PILL.equals(styleMode);
            float padX = Math.round((isNeon ? 10f : 6f) * density);
            float padY = Math.round((isNeon ? 10f : 6f) * density);
            padX = Math.min(padX, w * 0.14f);
            padY = Math.min(padY, h * 0.24f);
            bodyRect.set(padX, padY, w - padX, h - padY);
            float bodyH = Math.max(1f, bodyRect.height());
            float radius = isBar ? Math.min(bodyH * 0.5f, 18f * density) : bodyH * 0.5f;

            if (dirty || (int) w != lastW || (int) h != lastH || decoding != lastDecoding) {
                lastW = (int) w;
                lastH = (int) h;
                lastDecoding = decoding;
                dirty = false;

                int topR = Math.round((isBar ? 36 : 44) + ((isBar ? 82 : 108) - (isBar ? 36 : 44)) * violetRatio);
                int topG = Math.round((isBar ? 40 : 48) + ((isBar ? 42 : 52) - (isBar ? 40 : 48)) * violetRatio);
                int topB = Math.round((isBar ? 54 : 68) + ((isBar ? 156 : 210) - (isBar ? 54 : 68)) * violetRatio);
                int botR = Math.round(28 + (68 - 28) * violetRatio);
                int botG = Math.round(32 + (30 - 32) * violetRatio);
                int botB = Math.round(46 + (136 - 46) * violetRatio);
                if (decoding) {
                    topR = Math.min(255, topR + 20);
                    topB = Math.min(255, topB + 26);
                }
                int baseAlpha = Math.max(210, Math.min(248, Math.round(255 * Math.max(0.93f, opacityRatio))));
                int botAlpha = Math.max(82, Math.min(242, Math.round(baseAlpha * 0.92f)));


            }

            // 0925-27: Seamless borderless cloud — denser dark-violet core right behind letters/waveform/×
            // so white text reads crisply even on pure white backgrounds, fading smoothly to 0% alpha at edges
            float effViolet = violetRatio * 0.64f;
            int coreR = Math.round(22 + (74 - 22) * effViolet);
            int coreG = Math.round(24 + (32 - 24) * effViolet);
            int coreB = Math.round(38 + (158 - 38) * effViolet);
            int mistR = Math.round(38 + (108 - 38) * effViolet);
            int mistG = Math.round(42 + (58 - 42) * effViolet);
            int mistB = Math.round(64 + (198 - 64) * effViolet);
            if (warningRed) {
                coreR = 165;
                coreG = 28;
                coreB = 42;
                mistR = 239;
                mistG = 68;
                mistB = 68;
            } else if (decoding) {
                coreR = Math.min(255, coreR + 20);
                coreB = Math.min(255, coreB + 26);
            }
            boolean isCompactOrb = (w / Math.max(1f, h)) < 2.0f;
            float[][] lobes = isCompactOrb
                    ? new float[][] {
                            { 0.50f, 0.50f, 0.44f, 0.44f, 0.88f, 0.0f },
                            { 0.38f, 0.46f, 0.34f, 0.36f, 0.45f, 1.4f },
                            { 0.62f, 0.54f, 0.34f, 0.36f, 0.45f, 2.7f }
                    }
                    : new float[][] {
                            { 0.50f, 0.50f, 0.34f, 0.36f, 0.72f, 0.0f },
                            { 0.31f, 0.51f, 0.25f, 0.32f, 0.58f, 1.1f },
                            { 0.69f, 0.49f, 0.25f, 0.32f, 0.58f, 2.2f },
                            { 0.18f, 0.48f, 0.19f, 0.27f, 0.36f, 3.3f },
                            { 0.82f, 0.52f, 0.19f, 0.27f, 0.36f, 4.1f },
                            { 0.41f, 0.41f, 0.22f, 0.25f, 0.28f, 5.0f },
                            { 0.59f, 0.59f, 0.22f, 0.25f, 0.28f, 0.7f }
                    };
            float phase = (SystemClock.uptimeMillis() % 60000L) * 0.0012f;
            float veilBoost = 1.0f + Math.min(0.18f, lensBlurPx * 0.012f);
            float midStop = Math.max(0.28f, Math.min(0.56f, softnessRatio));
            for (int li = 0; li < lobes.length; li++) {
                float[] lb = lobes[li];
                float driftX = (float) Math.sin(phase * 0.9f + lb[5]) * 0.024f * organicRatio;
                float driftY = (float) Math.cos(phase * 0.7f + lb[5]) * 0.045f * organicRatio;
                float pulse = 1.0f + (float) Math.sin(phase * 1.1f + lb[5]) * 0.06f * organicRatio;
                float cx = (lb[0] + driftX) * w;
                float cy = (lb[1] + driftY) * h;
                float rx = Math.max(1f, lb[2] * w * pulse);
                float ry = Math.max(1f, lb[3] * h * (1.0f + (organicRatio - 0.5f) * 0.18f));
                float aPeak = Math.min(0.90f, lb[4] * opacityRatio * 0.96f * veilBoost);
                int c0 = Color.argb(Math.round(255f * aPeak), coreR, coreG, coreB);
                int c1 = Color.argb(Math.round(255f * aPeak * 0.64f), coreR, coreG, coreB);
                int c2 = Color.argb(Math.round(255f * aPeak * 0.22f), mistR, mistG, mistB);
                int c3 = Color.argb(0, mistR, mistG, mistB);
                if (cachedLobeShaders == null || cachedLobeShaders.length != lobes.length
                        || cachedShaderW != w || cachedShaderH != h
                        || cachedShaderOpacity != opacityRatio || cachedShaderViolet != violetRatio
                        || cachedShaderDecoding != decoding || cachedShaderWarn != warningRed) {
                    cachedLobeShaders = new RadialGradient[lobes.length];
                    cachedTextCoreShader = null;
                    cachedShaderW = w;
                    cachedShaderH = h;
                    cachedShaderOpacity = opacityRatio;
                    cachedShaderViolet = violetRatio;
                    cachedShaderDecoding = decoding;
                    cachedShaderWarn = warningRed;
                }
                if (cachedLobeShaders[li] == null) {
                    cachedLobeShaders[li] = new RadialGradient(
                            0f, 0f, rx,
                            new int[] { c0, c1, c2, c3 },
                            new float[] { 0.0f, midStop, Math.min(0.86f, midStop + 0.30f), 1.0f },
                            Shader.TileMode.CLAMP);
                }
                glowPaint.setShader(cachedLobeShaders[li]);
                canvas.save();
                canvas.translate(cx, cy);
                canvas.scale(1.0f, Math.max(0.25f, ry / rx));
                canvas.drawCircle(0f, 0f, rx, glowPaint);
                canvas.restore();
            }

            // 29.28: Restored 29.26 borderless feathered elliptical OLED core (zero rectangular frame or 1px hairline!)
            if (!isCompactOrb) {
                float coreRx = Math.max(1f, w * 0.45f);
                float coreRy = Math.max(1f, h * 0.38f);
                if (cachedTextCoreShader == null) {
                    int baseA = Math.max(178, Math.min(242, Math.round(226f * Math.max(0.84f, opacityRatio))));
                    int darkR = warningRed ? 58 : 12;
                    int darkG = warningRed ? 11 : 13;
                    int darkB = warningRed ? 18 : 20;
                    cachedTextCoreShader = new RadialGradient(
                            0f, 0f, coreRx,
                            new int[] {
                                    Color.argb(baseA, darkR, darkG, darkB),
                                    Color.argb(Math.round(baseA * 0.74f), darkR, darkG, darkB),
                                    Color.argb(0, darkR, darkG, darkB)
                            },
                            new float[] { 0.0f, 0.58f, 1.0f },
                            Shader.TileMode.CLAMP);
                }
                glowPaint.setShader(cachedTextCoreShader);
                canvas.save();
                canvas.translate(w * 0.50f, h * 0.50f);
                canvas.scale(1.0f, Math.max(0.22f, coreRy / coreRx));
                canvas.drawCircle(0f, 0f, coreRx, glowPaint);
                canvas.restore();
            }
        }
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
        private boolean lastTwoPassMode;

        OrbPulseView(Context context) {
            super(context);
            barPaint.setColor(Color.parseColor("#FF8EC7"));
            barPaint.setStyle(Paint.Style.FILL);
            glowPaint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < BAR_COUNT; i++) {
                levels[i] = 0.25f;
            }
        }

        void stepAndInvalidate(float smoothed, boolean decoding) {
            phase += decoding ? 0.14f : 0.18f;
            energy = smoothed;
            if (decoding) {
                for (int i = 0; i < BAR_COUNT; i++) {
                    float target = 0.24f + 0.34f * (0.5f + 0.5f * (float) Math.sin(phase + i * 0.85f));
                    levels[i] = levels[i] * 0.80f + target * 0.20f;
                }
            } else {
                for (int i = 0; i < BAR_COUNT; i++) {
                    float centerWeight = 1.0f - 0.18f * Math.abs(i - 2);
                    float wave = 0.16f + 0.10f * (float) Math.sin(phase + i * 0.85f);
                    float target = Math.min(0.96f, (wave + energy * 0.88f) * centerWeight);
                    levels[i] = target > levels[i]
                            ? (levels[i] * 0.62f + target * 0.38f)
                            : (levels[i] * 0.86f + target * 0.14f);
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
            boolean refine = twoPassRefiningMode;
            if ((int) w != lastW || (int) h != lastH || refine != lastTwoPassMode) {
                lastW = (int) w;
                lastH = (int) h;
                lastTwoPassMode = refine;
                glowPaint.setShader(new RadialGradient(
                        cx, cy, glowR,
                        Color.parseColor(refine ? "#6667E8F9" : "#55FF8EC7"),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP));
                barPaint.setShader(new LinearGradient(
                        0f, 0f, w, 0f,
                        new int[] {
                                Color.parseColor(refine ? "#FFD166" : "#FF8EC7"),
                                Color.parseColor(refine ? "#67E8F9" : "#7CE8FF")
                        },
                        null, Shader.TileMode.CLAMP));
            }
            glowPaint.setAlpha(Math.min(255, Math.round(110 + energy * 140)));
            canvas.drawCircle(cx, cy, glowR, glowPaint);

            float innerW = w * 0.68f;
            float startX = (w - innerW) / 2f;
            float step = innerW / BAR_COUNT;
            float barW = Math.max(2f, step * 0.56f);
            float maxHalf = h * 0.42f;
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
            paint.setColor(Color.parseColor("#D8B4FE"));
            paint.setStyle(Paint.Style.FILL);
        }

        void stepAndInvalidate(int rms, boolean decoding) {
            phase += decoding ? 0.14f : 0.18f;
            if (decoding) {
                paint.setColor(Color.parseColor("#F0ABFC"));
                for (int i = 0; i < BAR_COUNT; i++) {
                    float target = 0.22f + 0.18f * (float) Math.sin(phase + i * 0.55f);
                    levels[i] = levels[i] * 0.80f + target * 0.20f;
                }
            } else {
                paint.setColor(Color.parseColor("#D8B4FE"));
                for (int i = 0; i < BAR_COUNT - 1; i++) {
                    levels[i] = levels[i] * 0.72f + levels[i + 1] * 0.28f;
                }
                float norm = (float) Math.min(1.0, Math.sqrt(Math.max(0, rms) / 4500.0));
                float waveFloor = 0.12f + 0.05f * (float) Math.sin(phase);
                float next = Math.max(waveFloor, norm);
                levels[BAR_COUNT - 1] = next > levels[BAR_COUNT - 1]
                        ? (levels[BAR_COUNT - 1] * 0.55f + next * 0.45f)
                        : (levels[BAR_COUNT - 1] * 0.85f + next * 0.15f);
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

    /**
     * FrameLayout that:
     * 1) Measures children horizontally with UNSPECIFIED spec so single-line TextView holds its TRUE full width.
     * 2) Applies a pure transparent DST_IN alpha gradient fade on the left edge (zero colored square box!).
     */
    private static final class AlphaFadeViewport extends FrameLayout {
        private final int fadeWidthPx;
        private final int rightFadePx;
        private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean allowWrap = false;
        private boolean leftFadeActive = false;
        private boolean rightFadeActive = false;
        private boolean lastLeftFade = false;
        private boolean lastRightFade = false;
        private int lastW = -1;

        AlphaFadeViewport(Context context, int fadeWidthPx) {
            super(context);
            this.fadeWidthPx = Math.max(8, fadeWidthPx);
            this.rightFadePx = Math.max(8, Math.round(fadeWidthPx * 0.85f));
            maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            setWillNotDraw(false);
        }

        void setLeftFadeActive(boolean active) {
            if (this.leftFadeActive != active) {
                this.leftFadeActive = active;
                invalidate();
            }
        }

        void setAllowWrap(boolean allow) {
            if (this.allowWrap != allow) {
                this.allowWrap = allow;
                requestLayout();
            }
        }

        void setRightFadeActive(boolean active) {
            if (this.rightFadeActive != active) {
                this.rightFadeActive = active;
                invalidate();
            }
        }

        @Override
        protected void measureChildWithMargins(View child, int parentWidthMeasureSpec, int widthUsed,
                                               int parentHeightMeasureSpec, int heightUsed) {
            final MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            final int childWidthSpec;
            if (allowWrap) {
                childWidthSpec = getChildMeasureSpec(
                        parentWidthMeasureSpec,
                        getPaddingLeft() + getPaddingRight() + lp.leftMargin + lp.rightMargin + widthUsed,
                        lp.width);
            } else {
                childWidthSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            }
            final int childHeightSpec = getChildMeasureSpec(
                    parentHeightMeasureSpec,
                    getPaddingTop() + getPaddingBottom() + lp.topMargin + lp.bottomMargin + heightUsed,
                    lp.height);
            child.measure(childWidthSpec, childHeightSpec);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if ((!leftFadeActive && !rightFadeActive) || w <= (fadeWidthPx + rightFadePx) || h <= 0) {
                super.dispatchDraw(canvas);
                return;
            }
            if (w != lastW || leftFadeActive != lastLeftFade || rightFadeActive != lastRightFade || maskPaint.getShader() == null) {
                lastW = w;
                lastLeftFade = leftFadeActive;
                lastRightFade = rightFadeActive;
                float leftStop = leftFadeActive ? Math.min(0.32f, fadeWidthPx / (float) w) : 0.001f;
                float rightStop = rightFadeActive ? Math.max(0.68f, 1f - rightFadePx / (float) w) : 0.999f;
                maskPaint.setShader(new LinearGradient(
                        0f, 0f, w, 0f,
                        new int[] {
                                leftFadeActive ? 0x00000000 : 0xFF000000,
                                0xFF000000,
                                0xFF000000,
                                rightFadeActive ? 0x00000000 : 0xFF000000
                        },
                        new float[] { 0f, leftStop, rightStop, 1f },
                        Shader.TileMode.CLAMP));
            }
            int save = canvas.saveLayer(0f, 0f, w, h, null);
            super.dispatchDraw(canvas);
            canvas.drawRect(0f, 0f, w, h, maskPaint);
            canvas.restoreToCount(save);
        }
    }

    /**
     * Mirrored right-side cancel button (×) inside the dictation cloud (0925-23).
     * Hidden during "Слушаю…", appears only after speech starts.
     * Fool-proof ~240 ms conscious hold with ring progress feedback: accidental taps/brushes (< 240 ms)
     * or finger sliding off are safely ignored and do not stop or cancel dictation.
     */
    /**
     * Soft smoky white circular cancel button (×) rendered in a dedicated PopupWindow
     * so touches on × work reliably while the dictation cloud itself stays 100% pass-through.
     * Zero harsh white border; soft feathered RadialGradient halo; 240 ms conscious hold.
     */
    private static final class CancelHoldButtonView extends View {
        private static final long HOLD_THRESHOLD_MS = 240L;
        private final float density;
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringProgressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint crossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF ringRect = new RectF();
        private boolean holding;
        private boolean fired;
        private long holdStartMs;
        private RadialGradient cachedIdleHalo;
        private RadialGradient cachedHoldingHalo;
        private int cachedHaloW;
        private int cachedHaloH;
        private ValueAnimator shimmerAnim;

        private final Runnable fireCancelRunnable = new Runnable() {
            @Override
            public void run() {
                if (!holding || fired || currentOrbCancelBtn != CancelHoldButtonView.this || !showing || decodingMode) return;
                fired = true;
                holding = false;
                animate().scaleX(1f).scaleY(1f).setDuration(90L).start();
                invalidate();
                ReikoVoiceRouter.cancelActiveDictation();
            }
        };

        CancelHoldButtonView(Context context, float density) {
            super(context);
            this.density = density;
            haloPaint.setStyle(Paint.Style.FILL);

            ringProgressPaint.setStyle(Paint.Style.STROKE);
            ringProgressPaint.setStrokeWidth(2.2f * density);
            ringProgressPaint.setStrokeCap(Paint.Cap.ROUND);
            ringProgressPaint.setColor(Color.parseColor("#FFFCA5A5"));

            crossPaint.setStyle(Paint.Style.STROKE);
            crossPaint.setStrokeWidth(1.85f * density);
            crossPaint.setStrokeCap(Paint.Cap.ROUND);
            crossPaint.setColor(Color.WHITE);
        }

        void cancelPendingHold() {
            holding = false;
            fired = false;
            removeCallbacks(fireCancelRunnable);
            animate().cancel();
            setScaleX(1f);
            setScaleY(1f);
            invalidate();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event == null || getVisibility() != View.VISIBLE) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                holding = true;
                fired = false;
                holdStartMs = SystemClock.uptimeMillis();
                removeCallbacks(fireCancelRunnable);
                postDelayed(fireCancelRunnable, HOLD_THRESHOLD_MS);
                animate().scaleX(1.12f).scaleY(1.12f).setDuration(110L).start();
                postInvalidateOnAnimation();
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (holding && !fired) {
                    float slop = 12f * density;
                    float x = event.getX();
                    float y = event.getY();
                    if (x < -slop || x > getWidth() + slop || y < -slop || y > getHeight() + slop) {
                        cancelPendingHold();
                    } else {
                        postInvalidateOnAnimation();
                    }
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (holding && !fired) {
                    cancelPendingHold();
                }
                return true;
            }
            return true;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (shimmerAnim != null) {
                try { shimmerAnim.cancel(); } catch (Throwable ignored) {}
            }
            ValueAnimator va = ValueAnimator.ofObject(
                    new ArgbEvaluator(),
                    Color.WHITE,
                    Color.parseColor("#C8F4FF"),
                    Color.parseColor("#FFD6EB"),
                    Color.WHITE);
            va.setDuration(4800L);
            va.setRepeatCount(ValueAnimator.INFINITE);
            va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    crossPaint.setColor((Integer) animation.getAnimatedValue());
                    invalidate();
                }
            });
            shimmerAnim = va;
            va.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (shimmerAnim != null) {
                try { shimmerAnim.cancel(); } catch (Throwable ignored) {}
                shimmerAnim = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float haloR = Math.min(Math.min(w, h) * 0.48f, 14f * density);

            if ((int) w != cachedHaloW || (int) h != cachedHaloH || cachedIdleHalo == null || cachedHoldingHalo == null) {
                cachedHaloW = (int) w;
                cachedHaloH = (int) h;
                cachedHoldingHalo = new RadialGradient(
                        cx, cy, Math.max(1f, haloR),
                        new int[] {
                                Color.argb(185, 239, 68, 68),
                                Color.argb(115, 220, 38, 38),
                                Color.argb(0, 220, 38, 38)
                        },
                        new float[] { 0f, 0.58f, 1f },
                        Shader.TileMode.CLAMP);
                cachedIdleHalo = new RadialGradient(
                        cx, cy, Math.max(1f, haloR),
                        new int[] {
                                Color.argb(88, 255, 255, 255),
                                Color.argb(46, 255, 255, 255),
                                Color.argb(0, 255, 255, 255)
                        },
                        new float[] { 0f, 0.56f, 1f },
                        Shader.TileMode.CLAMP);
            }
            haloPaint.setShader(holding ? cachedHoldingHalo : cachedIdleHalo);
            canvas.drawCircle(cx, cy, haloR, haloPaint);

            if (holding && !fired) {
                long elapsed = Math.max(0L, SystemClock.uptimeMillis() - holdStartMs);
                float progress = Math.min(1f, elapsed / (float) HOLD_THRESHOLD_MS);
                float arcR = haloR * 0.78f;
                ringRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR);
                canvas.drawArc(ringRect, -90f, 360f * progress, false, ringProgressPaint);
                if (progress < 1f) {
                    postInvalidateOnAnimation();
                }
            }

            float arm = haloR * 0.34f;
            canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, crossPaint);
            canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, crossPaint);
        }
    }

    /** 29.29: Bold + accent + glowing 120 Hz shimmer span for the active last 3-4 recognized words. */
    private static final class LiveTailShimmerSpan extends CharacterStyle implements UpdateAppearance {
        private final int baseColor;
        private final float density;
        private final Matrix shaderMatrix = new Matrix();
        private LinearGradient shimmerShader;
        private float shimmerPhase = 0f;
        private float spanWidthPx = 0f;
        private float lastShaderW = -1f;

        LiveTailShimmerSpan(int baseColor, float density) {
            this.baseColor = baseColor;
            this.density = density;
        }

        int getBaseColor() {
            return baseColor;
        }

        void setShimmerPhase(float phase, float widthPx) {
            this.shimmerPhase = phase;
            if (widthPx > 60f) {
                this.spanWidthPx = widthPx;
            }
        }

        @Override
        public void updateDrawState(TextPaint tp) {
            tp.setFakeBoldText(true);
            float w = Math.max(140f * density, spanWidthPx);
            if (shimmerShader == null || Math.abs(lastShaderW - w) > 24f) {
                lastShaderW = w;
                boolean isPink = (baseColor == 0xFFFF7AD9);
                int cBase = isPink ? 0xFFFF6EC7 : 0xFF4FB3FF;
                int cMid  = isPink ? 0xFFFFACE4 : 0xFF94D4FF;
                int cPeak = isPink ? 0xFFFFF4FC : 0xFFEFF9FF;
                shimmerShader = new LinearGradient(
                        0f, 0f, w, 0f,
                        new int[] { cBase, cMid, cPeak, cMid, cBase },
                        new float[] { 0.0f, 0.36f, 0.50f, 0.64f, 1.0f },
                        Shader.TileMode.REPEAT);
            }
            shaderMatrix.setTranslate(shimmerPhase * lastShaderW, 0f);
            shimmerShader.setLocalMatrix(shaderMatrix);
            tp.setColor(baseColor);
            tp.setShader(shimmerShader);
            int glow = (baseColor == 0xFFFF7AD9)
                    ? Color.argb(180, 255, 110, 199)
                    : Color.argb(180, 79, 179, 255);
            tp.setShadowLayer(7.5f * density, 0f, 0f, glow);
        }
    }

    /** 29.28: Pass-through vertical ScrollView with native GPU top-only fading edge (zero saveLayer pop). */
    private static final class LiveRollerScrollView extends ScrollView {
        LiveRollerScrollView(Context context) {
            super(context);
            float d = context.getResources().getDisplayMetrics().density;
            setVerticalScrollBarEnabled(false);
            setHorizontalScrollBarEnabled(false);
            setOverScrollMode(View.OVER_SCROLL_NEVER);
            setFillViewport(true);
            setVerticalFadingEdgeEnabled(true);
            setFadingEdgeLength(Math.round(18f * d));
        }

        @Override
        protected float getTopFadingEdgeStrength() {
            int sy = getScrollY();
            if (sy <= 2) return 0f;
            return Math.min(1f, sy / 24f);
        }

        @Override
        protected float getBottomFadingEdgeStrength() {
            return 0f;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            return false;
        }
    }

    /** 29.28: Lightweight wrapper (top fade is handled natively by LiveRollerScrollView with zero saveLayer). */
    private static final class VerticalFadeScrollContainer extends FrameLayout {
        VerticalFadeScrollContainer(Context context, int fadeHeightPx) {
            super(context);
        }

        void setTopFadeActive(boolean active) {
            // Handled smoothly via LiveRollerScrollView.getTopFadingEdgeStrength()
        }
    }

    /** 29.33: Floating Gemini-style shimmering ✦ (TinyASR) -> G✦ (GigaAM-v4) badge (no circle, dark contour). */
    private static final class GigaAmAiBadgeView extends View {
        private final float density;
        private final Paint letterOutlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint letterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sparkOutlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path sparkPath = new android.graphics.Path();
        private final android.graphics.Matrix shaderMatrix = new android.graphics.Matrix();
        private LinearGradient shimmerShader;
        private int lastW = -1;
        private float shimmerPhase = 0f;
        private boolean gigaMode = false;

        GigaAmAiBadgeView(Context context, float density) {
            super(context);
            this.density = density;
            Typeface bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
            letterOutlinePaint.setTypeface(bold);
            letterOutlinePaint.setTextAlign(Paint.Align.CENTER);
            letterOutlinePaint.setStyle(Paint.Style.STROKE);
            letterOutlinePaint.setStrokeJoin(Paint.Join.ROUND);
            letterOutlinePaint.setStrokeCap(Paint.Cap.ROUND);
            letterOutlinePaint.setColor(Color.parseColor("#FF0B0A14"));
            letterOutlinePaint.setStrokeWidth(Math.max(2.2f, 2.6f * density));

            letterPaint.setTypeface(bold);
            letterPaint.setTextAlign(Paint.Align.CENTER);
            letterPaint.setStyle(Paint.Style.FILL);

            sparkOutlinePaint.setStyle(Paint.Style.STROKE);
            sparkOutlinePaint.setStrokeJoin(Paint.Join.ROUND);
            sparkOutlinePaint.setStrokeCap(Paint.Cap.ROUND);
            sparkOutlinePaint.setColor(Color.parseColor("#FF0B0A14"));
            sparkOutlinePaint.setStrokeWidth(Math.max(2.0f, 2.4f * density));

            sparkPaint.setStyle(Paint.Style.FILL);
        }

        void setGigaMode(boolean giga) {
            if (this.gigaMode != giga) {
                this.gigaMode = giga;
                invalidate();
            }
        }

        void stepAndInvalidate(float dtSec) {
            shimmerPhase = (shimmerPhase + dtSec * 0.75f) % 1.0f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.50f;

            if (shimmerShader == null || lastW != w) {
                lastW = w;
                shimmerShader = new LinearGradient(
                        0f, 0f, w * 2f, h,
                        new int[] {
                                Color.parseColor("#FFD166"),
                                Color.parseColor("#FF7AD9"),
                                Color.parseColor("#A78BFA"),
                                Color.parseColor("#5EEAD4"),
                                Color.parseColor("#FFD166")
                        },
                        new float[] { 0f, 0.25f, 0.50f, 0.75f, 1f },
                        Shader.TileMode.REPEAT);
                letterPaint.setShader(shimmerShader);
                sparkPaint.setShader(shimmerShader);
            }
            shaderMatrix.setTranslate(-shimmerPhase * w * 2f, 0f);
            shimmerShader.setLocalMatrix(shaderMatrix);

            // 29.33: Clean tiny shimmering ✦ for TinyASR; crisp G✦ for GigaAM-v4 (zero T crossbar collision)
            if (gigaMode) {
                float textSize = r * 1.46f;
                letterOutlinePaint.setTextSize(textSize);
                letterPaint.setTextSize(textSize);
                Paint.FontMetrics fm = letterPaint.getFontMetrics();
                float textX = cx - r * 0.18f;
                float textY = cy - (fm.ascent + fm.descent) * 0.5f + r * 0.10f;
                canvas.drawText("G", textX, textY, letterOutlinePaint);
                canvas.drawText("G", textX, textY, letterPaint);

                float sx = cx + r * 0.44f;
                float sy = cy - r * 0.38f;
                float sr = r * 0.32f;
                float ir = sr * 0.28f;
                sparkPath.reset();
                sparkPath.moveTo(sx, sy - sr);
                sparkPath.quadTo(sx + ir * 0.3f, sy - ir * 0.3f, sx + sr, sy);
                sparkPath.quadTo(sx + ir * 0.3f, sy + ir * 0.3f, sx, sy + sr);
                sparkPath.quadTo(sx - ir * 0.3f, sy + ir * 0.3f, sx - sr, sy);
                sparkPath.quadTo(sx - ir * 0.3f, sy - ir * 0.3f, sx, sy - sr);
                sparkPath.close();
                canvas.drawPath(sparkPath, sparkOutlinePaint);
                canvas.drawPath(sparkPath, sparkPaint);
            } else {
                float sx = cx + r * 0.08f;
                float sy = cy + r * 0.08f;
                float sr = r * 0.56f; // ~9.5 dp clean shimmering sparkle
                float ir = sr * 0.28f;
                sparkPath.reset();
                sparkPath.moveTo(sx, sy - sr);
                sparkPath.quadTo(sx + ir * 0.3f, sy - ir * 0.3f, sx + sr, sy);
                sparkPath.quadTo(sx + ir * 0.3f, sy + ir * 0.3f, sx, sy + sr);
                sparkPath.quadTo(sx - ir * 0.3f, sy + ir * 0.3f, sx - sr, sy);
                sparkPath.quadTo(sx - ir * 0.3f, sy - ir * 0.3f, sx, sy - sr);
                sparkPath.close();
                canvas.drawPath(sparkPath, sparkOutlinePaint);
                canvas.drawPath(sparkPath, sparkPaint);
            }
        }
    }
}
