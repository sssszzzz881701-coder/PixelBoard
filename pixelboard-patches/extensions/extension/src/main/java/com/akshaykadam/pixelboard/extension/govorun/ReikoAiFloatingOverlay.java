package com.akshaykadam.pixelboard.extension.govorun;

import android.view.HapticFeedbackConstants;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.animation.LinearInterpolator;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

/**
 * Floating AI button (И✨) lifted above app formatting toolbars via PopupWindow,
 * 1-tap Undo (↺), compact 4-mode menu, and dictation gesture overlays
 * (soft smoky purple swipe-left cancel with red × & circular smoky purple swipe-up И✨).
 * Zero extra permissions (uses IME window token TYPE_APPLICATION_PANEL).
 */
public final class ReikoAiFloatingOverlay {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String TAG_SWIPE_LEFT = "reiko_swipe_left_cancel_0925_24";
    private static final String TAG_TOOLBAR_SEL_AI = "reiko_toolbar_sel_ai_2918";
    private static final long UNDO_TTL_MS = 20000L;

    private static ViewGroup currentHost;

    private static final String PREF_AI_OVERLAY = "reiko_ai_overlay_prefs";
    private static final String KEY_SWIPE_UP_MODE = "swipe_up_mode";

    // PopupWindow-backed floating cluster (↺ + circular И✦), mic link, status pill & 4-mode menu
    private static PopupWindow aiClusterPopup;
    private static PopupWindow micLinkPopup;
    private static LinearLayout aiCluster;
    private static FrameLayout undoBtn;
    private static FrameLayout aiBtn;
    private static PopupWindow aiMenuPopup;
    private static PopupWindow activeStyleSheetPopup;
    // 29.70: Compact 48dp right-edge vertical floating OLED glass rail
    private static PopupWindow verticalRailPopup;
    private static LinearLayout verticalRailRoot;
    private static GradientDrawable verticalRailBg;
    private static View verticalRailLockIcon;
    private static boolean externalRailUndoActive = false;
    private static boolean externalRailRedoAvailable = false;
    private static boolean verticalRailExpanded = false;
    private static int verticalRailState = 0; // 0=IDLE, 1=SELECTION, 2=UNDO, 3=AI_REVIEW
    private static String reviewOriginalText = null;
    private static String reviewProposedText = null;
    private static boolean reviewNeedDeleteBefore = false;
    private static String redoOriginalText = null;
    private static String redoReplacedText = null;
    private static boolean redoAvailable = false;
    private static final int RAIL_IDLE = 0;
    private static final int RAIL_SELECTION = 1;
    private static final int RAIL_UNDO = 2;
    private static final int RAIL_AI_REVIEW = 3;
    private static PopupWindow statusPillPopup;
    private static ValueAnimator aiProcessingAnim;
    // 29.33: Prevent rapid-fire queued LLM calls & stale duplicate inserts
    private static volatile boolean llmRequestInFlight = false;
    private static long llmRequestSeq = 0L;
    private static final Runnable RESET_LLM_IN_FLIGHT = new Runnable() {
        @Override
        public void run() {
            llmRequestInFlight = false;
            stopAiProcessingPulse();
        }
    };

    // Unclipped wide neon pulse rings centered on mic button during active recording
    private static PopupWindow micPulsePopup;
    private static MicPulseRingsView micPulseRingsView;

    // 29.18: Toolbar-docked selection AI overlay (slots 2..6, leaving leftmost 4-grid untouched)
    private static FrameLayout toolbarSelBar;
    private static TextView toolbarSelUndoBtn;

    // Swipe-left cancel overlay (soft smoky purple enveloping mic + red × on left)
    private static FrameLayout swipeLeftBar;
    private static SoftSwipeSmokeBgView swipeLeftBg;
    private static TextView swipeLeftX;
    private static TextView swipeLeftHint;

    // PopupWindow-backed swipe-up target (circular smoky purple И✨ lifted above Notes bar)
    private static PopupWindow swipeUpPopup;
    private static LinearLayout swipeUpTarget;
    private static FrameLayout swipeUpCircleHost;
    private static SoftPurpleCircleBgView swipeUpCircleBg;
    private static TextView swipeUpLabel;
    private static TextView swipeUpIconText;
    private static volatile int micPulseWarningLevel = 0;

    private static String currentSelectedText;
    private static String undoOriginalText;
    private static String undoReplacedText;
    private static boolean undoAvailable;

    private static final Runnable HIDE_UNDO_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            undoAvailable = false;
            undoOriginalText = null;
            undoReplacedText = null;
            if (undoBtn != null) {
                undoBtn.setVisibility(View.GONE);
            }
            if (toolbarSelUndoBtn != null) {
                toolbarSelUndoBtn.setVisibility(View.GONE);
            }
            externalRailUndoActive = false;
            externalRailRedoAvailable = false;
            if (currentSelectedText == null || currentSelectedText.isEmpty()) {
                removeClusterAndMenu();
            }
        }
    };

    private ReikoAiFloatingOverlay() {}

    public static boolean isTouchInsideOverlay(View decor, MotionEvent event) {
        if (toolbarSelBar != null && toolbarSelBar.isAttachedToWindow() && toolbarSelBar.isShown() && event != null) {
            int[] loc = new int[2];
            toolbarSelBar.getLocationOnScreen(loc);
            float rx = event.getRawX();
            float ry = event.getRawY();
            if (rx >= loc[0] && rx <= loc[0] + toolbarSelBar.getWidth()
                    && ry >= loc[1] && ry <= loc[1] + toolbarSelBar.getHeight()) {
                return true;
            }
        }
        return false;
    }

    public static void showSelectionBadge(final InputMethodService ime, final String selectedText) {
        if (ime == null || selectedText == null || selectedText.trim().isEmpty()) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (ReikoVoiceRouter.isGovorunListening()) return;
                currentSelectedText = selectedText;
                String uiMode = GboardVoiceSelectorSettings.getAiSelectionUiMode(ime);
                if (GboardVoiceSelectorSettings.AI_SEL_UI_VERTICAL_RAIL.equals(uiMode)) {
                    removeFloatingClusterOnly();
                    removeToolbarSelOnly();
                    ensureVerticalRailAttached(ime, (verticalRailState == RAIL_AI_REVIEW) ? RAIL_AI_REVIEW : RAIL_SELECTION);
                } else if (GboardVoiceSelectorSettings.AI_SEL_UI_BIRD.equals(uiMode)) {
                    removeVerticalRailOnly();
                    removeToolbarSelOnly();
                    ensureClusterAttached(ime, true, undoAvailable);
                } else {
                    removeVerticalRailOnly();
                    removeFloatingClusterOnly();
                    ensureToolbarSelectionOverlayAttached(ime, undoAvailable);
                }
            }
        });
    }

    public static int getSwipeUpDefaultMode(Context ctx) {
        if (ctx == null) return ReikoTextCorrector.MODE_FIX;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF_AI_OVERLAY, Context.MODE_PRIVATE);
            int m = sp.getInt(KEY_SWIPE_UP_MODE, ReikoTextCorrector.MODE_FIX);
            if (m < ReikoTextCorrector.MODE_FIX || m > ReikoTextCorrector.MODE_SHORTER) {
                return ReikoTextCorrector.MODE_FIX;
            }
            return m;
        } catch (Throwable ignored) {
            return ReikoTextCorrector.MODE_FIX;
        }
    }

    public static void setSwipeUpDefaultMode(Context ctx, int mode) {
        if (ctx == null) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF_AI_OVERLAY, Context.MODE_PRIVATE);
            sp.edit().putInt(KEY_SWIPE_UP_MODE, mode).apply();
        } catch (Throwable ignored) {}
    }

    public static void showProcessingStatus(final InputMethodService ime, final int mode) {
        if (ime == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (aiBtn != null) {
                    startAiProcessingPulse();
                }
                showStatusPill(ime, "✨ Обрабатываю: " + ReikoTextCorrector.getShortModeLabel(mode) + "…", false, 8000L);
            }
        });
    }

    /**
     * 29.42: Escalating mic pulse/blink warning near 2-min hold limit (0=normal, 1=<=20s, 2=<=8s urgent).
     */
    public static void setMicPulseWarningLevel(final int level) {
        final int clamped = Math.max(0, Math.min(2, level));
        micPulseWarningLevel = clamped;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (micPulseRingsView != null) {
                    micPulseRingsView.setWarningLevel(clamped);
                }
            }
        });
    }

    public static void setMicPulseOverlayVisible(final InputMethodService ime, final boolean visible) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (!visible || ime == null) {
                    removeMicPulseOnly();
                    return;
                }
                ViewGroup decor = getDecorView(ime);
                if (decor == null || !decor.isAttachedToWindow() || decor.getWindowToken() == null) return;
                float d = ime.getResources().getDisplayMetrics().density;
                int sz = Math.round(82f * d);
                int[] micScreen = resolveMicAnchorOnScreen(ime, decor, -1f, -1f);
                int leftPx = micScreen[0] - sz / 2;
                int topPx = micScreen[1] - sz / 2;
                if (micPulsePopup == null || !micPulsePopup.isShowing() || micPulseRingsView == null) {
                    removeMicPulseOnly();
                    MicPulseRingsView view = new MicPulseRingsView(ime);
                    PopupWindow popup = new PopupWindow(view, sz, sz, false);
                    configurePanelPopup(popup, false, false);
                    try {
                        popup.showAtLocation(decor, Gravity.TOP | Gravity.START, leftPx, topPx);
                        micPulsePopup = popup;
                        micPulseRingsView = view;
                        view.setWarningLevel(micPulseWarningLevel);
                        view.startPulse();
                    } catch (Throwable ignored) {}
                } else {
                    try {
                        micPulsePopup.update(leftPx, topPx, sz, sz);
                    } catch (Throwable ignored) {}
                }
            }
        });
    }

    public static void showUndoAfterVoiceImprove(
            final InputMethodService ime, final String rawText, final String improvedText) {
        showUndoAfterVoiceImprove(ime, rawText, improvedText, ReikoTextCorrector.MODE_FIX);
    }

    public static void showUndoAfterVoiceImprove(
            final InputMethodService ime, final String rawText, final String improvedText, final int mode) {
        if (ime == null || rawText == null || improvedText == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                // 29.19_fortest: No floating undo button or flying status island after dictation; keep screen clean.
                stopAiProcessingPulse();
                undoOriginalText = null;
                undoReplacedText = null;
                currentSelectedText = null;
                undoAvailable = false;
                MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                removeClusterAndMenu();
                removeStatusPillOnly();
            }
        });
    }

    public static void onSelectionCleared() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                currentSelectedText = null;
                removeMenuOnly();
                if (!undoAvailable && verticalRailState != RAIL_AI_REVIEW && verticalRailState != RAIL_UNDO) {
                    removeClusterAndMenu();
                }
            }
        });
    }

    public static void hideAll() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                MAIN.removeCallbacks(RESET_LLM_IN_FLIGHT);
                llmRequestInFlight = false;
                llmRequestSeq++;
                stopAiProcessingPulse();
                currentSelectedText = null;
                undoAvailable = false;
                undoOriginalText = null;
                undoReplacedText = null;
                removeClusterAndMenu();
                removeGestureOverlaysInternal();
                removeMicPulseOnly();
                removeStatusPillOnly();
            }
        });
    }

    /**
     * 29.17: Hides floating И✦/undo/gestures when dictation cloud opens,
     * intentionally preserving the purple mic pulse overlay for tap-to-toggle mode.
     */
    public static void hideClusterAndGestures() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                MAIN.removeCallbacks(RESET_LLM_IN_FLIGHT);
                llmRequestInFlight = false;
                llmRequestSeq++;
                stopAiProcessingPulse();
                currentSelectedText = null;
                undoAvailable = false;
                undoOriginalText = null;
                undoReplacedText = null;
                removeClusterAndMenu();
                removeGestureOverlaysInternal();
                removeStatusPillOnly();
            }
        });
    }

    public static void hideGestureOverlays() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                removeGestureOverlaysInternal();
            }
        });
    }

    public static void updateSwipeLeftCancel(
            final InputMethodService ime,
            final float micDownX,
            final float micDownY,
            final float progress,
            final boolean armed) {
        if (ime == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                ViewGroup decor = getDecorView(ime);
                if (decor == null) return;
                removeSwipeUpOnly();
                float d = ime.getResources().getDisplayMetrics().density;
                if (swipeLeftBar == null || swipeLeftBar.getParent() != decor) {
                    removeSwipeLeftOnly();
                    int[] micAnchor = resolveMicAnchorInDecor(ime, decor, micDownX, micDownY);
                    int decorW = Math.max(decor.getWidth(), ime.getResources().getDisplayMetrics().widthPixels);
                    int barW = decorW;
                    int barH = Math.round(48f * d);
                    int toolbarBgColor = resolveToolbarBackgroundColor(ime, decor);
                    boolean lightToolbar = isLightColor(toolbarBgColor);

                    FrameLayout bar = new FrameLayout(ime);
                    bar.setTag(TAG_SWIPE_LEFT);
                    bar.setClipChildren(false);
                    bar.setClipToPadding(false);

                    SoftSwipeSmokeBgView bgView = new SoftSwipeSmokeBgView(ime, toolbarBgColor);
                    bar.addView(bgView, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    LinearLayout row = new LinearLayout(ime);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setClipChildren(false);
                    row.setClipToPadding(false);
                    row.setPadding(Math.round(14f * d), 0, Math.round(18f * d), 0);

                    TextView xCircle = new TextView(ime);
                    int sz = Math.round(32f * d);
                    LinearLayout.LayoutParams xLp = new LinearLayout.LayoutParams(sz, sz);
                    xCircle.setLayoutParams(xLp);
                    xCircle.setGravity(Gravity.CENTER);
                    xCircle.setText("×");
                    xCircle.setTextColor(Color.WHITE);
                    xCircle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
                    xCircle.setTypeface(Typeface.DEFAULT_BOLD);
                    GradientDrawable xBg = new GradientDrawable();
                    xBg.setShape(GradientDrawable.OVAL);
                    xBg.setColor(Color.parseColor("#B91C1C"));
                    xCircle.setBackground(xBg);
                    row.addView(xCircle);

                    TextView hint = new TextView(ime);
                    LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    hLp.leftMargin = Math.round(12f * d);
                    hint.setLayoutParams(hLp);
                    hint.setText("‹ Влево — отмена");
                    hint.setTextColor(lightToolbar ? Color.parseColor("#374151") : Color.parseColor("#E5E7EB"));
                    hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                    hint.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                    row.addView(hint);

                    bar.addView(row, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    int topPx = Math.max(0, micAnchor[1] - barH / 2);
                    FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                            barW, barH, Gravity.TOP | Gravity.START);
                    flp.leftMargin = 0;
                    flp.topMargin = topPx;
                    decor.addView(bar, flp);
                    currentHost = decor;
                    swipeLeftBar = bar;
                    swipeLeftBg = bgView;
                    swipeLeftX = xCircle;
                    swipeLeftHint = hint;
                }
                if (swipeLeftBg != null) {
                    swipeLeftBg.setProgressAndArmed(progress, armed);
                }
                if (swipeLeftX != null) {
                    float scale = armed ? 1.18f : (0.96f + 0.14f * progress);
                    swipeLeftX.setScaleX(scale);
                    swipeLeftX.setScaleY(scale);
                    GradientDrawable xBg = new GradientDrawable();
                    xBg.setShape(GradientDrawable.OVAL);
                    xBg.setColor(armed ? Color.parseColor("#EF4444") : Color.parseColor("#B91C1C"));
                    swipeLeftX.setBackground(xBg);
                }
                if (swipeLeftHint != null) {
                    boolean lightBg = swipeLeftBg != null && isLightColor(swipeLeftBg.baseColor);
                    swipeLeftHint.setText(armed ? "Отпустите для отмены" : "‹ Влево — отмена");
                    if (armed) {
                        swipeLeftHint.setTextColor(lightBg ? Color.parseColor("#DC2626") : Color.parseColor("#FCA5A5"));
                    } else {
                        swipeLeftHint.setTextColor(lightBg ? Color.parseColor("#374151") : Color.parseColor("#E5E7EB"));
                    }
                }
            }
        });
    }

    public static void updateSwipeUpImprove(
            final InputMethodService ime,
            final float micDownX,
            final float micDownY,
            final float progress,
            final boolean armed) {
        if (ime == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                ViewGroup decor = getDecorView(ime);
                if (decor == null || !decor.isAttachedToWindow() || decor.getWindowToken() == null) return;
                removeSwipeLeftOnly();
                float d = ime.getResources().getDisplayMetrics().density;
                int boxW = Math.round(88f * d);
                int boxH = Math.round(76f * d);

                if (swipeUpPopup == null || !swipeUpPopup.isShowing() || swipeUpTarget == null) {
                    removeSwipeUpOnly();
                    LinearLayout box = new LinearLayout(ime);
                    box.setOrientation(LinearLayout.VERTICAL);
                    box.setGravity(Gravity.CENTER_HORIZONTAL);
                    box.setClipChildren(false);
                    box.setClipToPadding(false);

                    TextView label = new TextView(ime);
                    label.setText("Вверх — И✦");
                    label.setTextColor(Color.parseColor("#F5F3FF"));
                    label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                    label.setTypeface(Typeface.DEFAULT_BOLD);
                    label.setShadowLayer(4f * d, 0f, 1f * d, Color.argb(215, 10, 6, 20));
                    LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lLp.bottomMargin = Math.round(4f * d);
                    box.addView(label, lLp);

                    int circlePx = Math.round(42f * d);
                    FrameLayout circleHost = new FrameLayout(ime);
                    circleHost.setLayoutParams(new LinearLayout.LayoutParams(circlePx, circlePx));
                    circleHost.setClipChildren(false);
                    circleHost.setClipToPadding(false);

                    SoftPurpleCircleBgView circleBg = new SoftPurpleCircleBgView(ime, false);
                    circleHost.addView(circleBg, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    TextView txt = new TextView(ime);
                    txt.setGravity(Gravity.CENTER);
                    txt.setText("И✦");
                    txt.setTextColor(Color.WHITE);
                    txt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                    txt.setTypeface(Typeface.DEFAULT_BOLD);
                    txt.setShadowLayer(4f * d, 0f, 1f * d, Color.argb(200, 12, 6, 28));
                    circleHost.addView(txt, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    box.addView(circleHost);

                    PopupWindow popup = new PopupWindow(box, boxW, boxH, false);
                    configurePanelPopup(popup, false, false);

                    int[] micScreen = resolveMicAnchorOnScreen(ime, decor, micDownX, micDownY);
                    int screenW = ime.getResources().getDisplayMetrics().widthPixels;
                    int leftPx = Math.max(Math.round(8f * d),
                            Math.min(micScreen[0] - boxW / 2, screenW - boxW - Math.round(8f * d)));
                    // Lifted ~70dp above mic top edge so it clears Notes formatting toolbar!
                    int topPx = Math.max(Math.round(24f * d), micScreen[2] - boxH - Math.round(28f * d));
                    try {
                        popup.showAtLocation(decor, Gravity.TOP | Gravity.START, leftPx, topPx);
                        swipeUpPopup = popup;
                        swipeUpTarget = box;
                        swipeUpCircleHost = circleHost;
                        swipeUpCircleBg = circleBg;
                        swipeUpLabel = label;
                        swipeUpIconText = txt;
                    } catch (Throwable ignored) {}
                }
                if (swipeUpIconText != null) {
                    swipeUpIconText.setText("И✦");
                }
                if (swipeUpCircleHost != null) {
                    float scale = armed ? 1.18f : (0.94f + 0.16f * progress);
                    swipeUpCircleHost.setScaleX(scale);
                    swipeUpCircleHost.setScaleY(scale);
                }
                if (swipeUpCircleBg != null) {
                    swipeUpCircleBg.setArmed(armed);
                }
                if (swipeUpLabel != null) {
                    String shortMode = ReikoTextCorrector.getShortModeLabel(getSwipeUpDefaultMode(ime));
                    swipeUpLabel.setText(armed ? ("↑ Отпустите: " + shortMode) : ("↑ " + shortMode));
                    swipeUpLabel.setTextColor(armed ? Color.WHITE : Color.parseColor("#E9D5FF"));
                }
            }
        });
    }

    /**
     * 29.42: Telegram-style swipe-up lock capsule above the mic button during Hold-to-GigaAM.
     */
    public static void updateSwipeUpHoldLock(
            final InputMethodService ime,
            final float micDownX,
            final float micDownY,
            final float progress,
            final boolean armed) {
        if (ime == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                ViewGroup decor = getDecorView(ime);
                if (decor == null || !decor.isAttachedToWindow() || decor.getWindowToken() == null) return;
                removeSwipeLeftOnly();
                float d = ime.getResources().getDisplayMetrics().density;
                int boxW = Math.round(98f * d);
                int boxH = Math.round(78f * d);

                if (swipeUpPopup == null || !swipeUpPopup.isShowing() || swipeUpTarget == null) {
                    removeSwipeUpOnly();
                    LinearLayout box = new LinearLayout(ime);
                    box.setOrientation(LinearLayout.VERTICAL);
                    box.setGravity(Gravity.CENTER_HORIZONTAL);
                    box.setClipChildren(false);
                    box.setClipToPadding(false);

                    TextView label = new TextView(ime);
                    label.setText("↑ Замочек");
                    label.setTextColor(Color.parseColor("#F5F3FF"));
                    label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                    label.setTypeface(Typeface.DEFAULT_BOLD);
                    label.setShadowLayer(4f * d, 0f, 1f * d, Color.argb(215, 10, 6, 20));
                    LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lLp.bottomMargin = Math.round(4f * d);
                    box.addView(label, lLp);

                    int circlePx = Math.round(44f * d);
                    FrameLayout circleHost = new FrameLayout(ime);
                    circleHost.setLayoutParams(new LinearLayout.LayoutParams(circlePx, circlePx));
                    circleHost.setClipChildren(false);
                    circleHost.setClipToPadding(false);

                    SoftPurpleCircleBgView circleBg = new SoftPurpleCircleBgView(ime, false);
                    circleHost.addView(circleBg, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    TextView txt = new TextView(ime);
                    txt.setGravity(Gravity.CENTER);
                    txt.setText("🔓");
                    txt.setTextColor(Color.WHITE);
                    txt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
                    circleHost.addView(txt, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                    box.addView(circleHost);

                    PopupWindow popup = new PopupWindow(box, boxW, boxH, false);
                    configurePanelPopup(popup, false, false);

                    int[] micScreen = resolveMicAnchorOnScreen(ime, decor, micDownX, micDownY);
                    int screenW = ime.getResources().getDisplayMetrics().widthPixels;
                    int leftPx = Math.max(Math.round(8f * d),
                            Math.min(micScreen[0] - boxW / 2, screenW - boxW - Math.round(8f * d)));
                    int topPx = Math.max(Math.round(24f * d), micScreen[2] - boxH - Math.round(26f * d));
                    try {
                        popup.showAtLocation(decor, Gravity.TOP | Gravity.START, leftPx, topPx);
                        swipeUpPopup = popup;
                        swipeUpTarget = box;
                        swipeUpCircleHost = circleHost;
                        swipeUpCircleBg = circleBg;
                        swipeUpLabel = label;
                        swipeUpIconText = txt;
                    } catch (Throwable ignored) {}
                }
                if (swipeUpCircleHost != null) {
                    float scale = armed ? 1.18f : (0.92f + 0.18f * progress);
                    swipeUpCircleHost.setScaleX(scale);
                    swipeUpCircleHost.setScaleY(scale);
                }
                if (swipeUpCircleBg != null) {
                    swipeUpCircleBg.setArmed(armed);
                }
                if (swipeUpIconText != null) {
                    swipeUpIconText.setText(armed ? "🔒" : "🔓");
                }
                if (swipeUpLabel != null) {
                    swipeUpLabel.setText(armed ? "🔒 Зафиксировано!" : "↑ Замочек");
                    swipeUpLabel.setTextColor(armed ? Color.WHITE : Color.parseColor("#E9D5FF"));
                }
            }
        });
    }

    private static void ensureClusterAttached(
            final InputMethodService ime, boolean showAi, boolean showUndo) {
        final ViewGroup decor = getDecorView(ime);
        if (decor == null || !decor.isAttachedToWindow() || decor.getWindowToken() == null) return;
        final float d = ime.getResources().getDisplayMetrics().density;

        // 29.70: Guard floating bird cluster with OverlaySlotCoordinator (password/PIN/OTP + undo mutual exclusion).
        if (OverlaySlotCoordinator.isEnabled(ime)) {
            if (OverlaySlotCoordinator.isSensitiveField()) {
                removeClusterAndMenu();
                return;
            }
            if (OverlaySlotCoordinator.getActiveSlot() >= OverlaySlotCoordinator.SLOT_ACTION_UNDO) {
                removeClusterAndMenu();
                return;
            }
            OverlaySlotCoordinator.acquireSlot(OverlaySlotCoordinator.SLOT_AI_SELECTION);
        }
        int aiSz = Math.round(40f * d);
        int undoSz = Math.round(40f * d);
        int gapPx = Math.round(8f * d);
        int clusterW = (showUndo ? (undoSz + gapPx) : 0) + (showAi ? aiSz : 0);
        int clusterH = aiSz;

        if (aiClusterPopup == null || !aiClusterPopup.isShowing() || aiCluster == null) {
            removeClusterAndMenu();
            LinearLayout cluster = new LinearLayout(ime);
            cluster.setOrientation(LinearLayout.HORIZONTAL);
            cluster.setGravity(Gravity.CENTER_VERTICAL);
            cluster.setClipChildren(false);
            cluster.setClipToPadding(false);

            FrameLayout undo = new FrameLayout(ime);
            LinearLayout.LayoutParams undoLp = new LinearLayout.LayoutParams(undoSz, undoSz);
            undoLp.rightMargin = gapPx;
            undo.setLayoutParams(undoLp);
            SoftPurpleCircleBgView undoBg = new SoftPurpleCircleBgView(ime, true);
            undo.addView(undoBg, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            TextView undoTxt = new TextView(ime);
            undoTxt.setGravity(Gravity.CENTER);
            undoTxt.setText("↺");
            undoTxt.setTextColor(Color.parseColor("#F5F3FF"));
            undoTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
            undoTxt.setTypeface(Typeface.DEFAULT_BOLD);
            undoTxt.setShadowLayer(3f * d, 0f, 1f * d, Color.argb(190, 10, 6, 24));
            undo.addView(undoTxt, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            undo.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    performUndo(ime);
                }
            });
            cluster.addView(undo);

            FrameLayout ai = new FrameLayout(ime);
            ai.setLayoutParams(new LinearLayout.LayoutParams(aiSz, aiSz));
            SoftPurpleCircleBgView aiBg = new SoftPurpleCircleBgView(ime, false);
            ai.addView(aiBg, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            TextView aiTxt = new TextView(ime);
            aiTxt.setGravity(Gravity.CENTER);
            aiTxt.setText("И✦");
            aiTxt.setTextColor(Color.WHITE);
            aiTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.0f);
            aiTxt.setTypeface(Typeface.DEFAULT_BOLD);
            aiTxt.setShadowLayer(4f * d, 0f, 1f * d, Color.argb(200, 12, 6, 28));
            ai.addView(aiTxt, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            final int[] curPosHolder = new int[] { 0, 0 };
            final int finalClusterW = Math.max(aiSz, clusterW);
            final int finalClusterH = clusterH;
            ai.setOnTouchListener(new View.OnTouchListener() {
                float downRawX = 0f;
                float downRawY = 0f;
                int startWinX = 0;
                int startWinY = 0;
                boolean moved = false;
                boolean longPressed = false;
                final Runnable longPressTask = new Runnable() {
                    @Override
                    public void run() {
                        if (moved) return;
                        longPressed = true;
                        boolean nextLocked = !GboardVoiceSelectorSettings.isAiBirdLocked(ime);
                        GboardVoiceSelectorSettings.setAiBirdLocked(ime, nextLocked);
                        ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_START);
                        Toast.makeText(ime,
                                nextLocked ? "📌 Позиция И✦ зафиксирована" : "🔓 Позиция И✦ разблокирована",
                                Toast.LENGTH_SHORT).show();
                    }
                };

                @Override
                public boolean onTouch(View v, MotionEvent ev) {
                    int action = ev.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        downRawX = ev.getRawX();
                        downRawY = ev.getRawY();
                        startWinX = curPosHolder[0];
                        startWinY = curPosHolder[1];
                        moved = false;
                        longPressed = false;
                        MAIN.removeCallbacks(longPressTask);
                        MAIN.postDelayed(longPressTask, 560L);
                        return true;
                    } else if (action == MotionEvent.ACTION_MOVE) {
                        float dx = ev.getRawX() - downRawX;
                        float dy = ev.getRawY() - downRawY;
                        if (Math.hypot(dx, dy) > 8f * d) {
                            moved = true;
                            MAIN.removeCallbacks(longPressTask);
                            removeMenuOnly();
                            if (!GboardVoiceSelectorSettings.isAiBirdLocked(ime) && aiClusterPopup != null && aiClusterPopup.isShowing()) {
                                int[] micBounds = resolveMicAnchorOnScreen(ime, decor, -1f, -1f);
                                int sw = ime.getResources().getDisplayMetrics().widthPixels;
                                int sh = ime.getResources().getDisplayMetrics().heightPixels;
                                int maxY = Math.max(Math.round(64f * d), micBounds[2] - finalClusterH - Math.round(8f * d));
                                int nx = Math.max(Math.round(6f * d), Math.min(startWinX + Math.round(dx), sw - finalClusterW - Math.round(6f * d)));
                                int ny = Math.max(Math.round(56f * d), Math.min(startWinY + Math.round(dy), maxY));
                                curPosHolder[0] = nx;
                                curPosHolder[1] = ny;
                                try {
                                    aiClusterPopup.update(nx, ny, -1, -1);
                                } catch (Throwable ignored) {}
                            }
                        }
                        return true;
                    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        MAIN.removeCallbacks(longPressTask);
                        if (moved && !GboardVoiceSelectorSettings.isAiBirdLocked(ime)) {
                            int sw = Math.max(1, ime.getResources().getDisplayMetrics().widthPixels);
                            int sh = Math.max(1, ime.getResources().getDisplayMetrics().heightPixels);
                            float cxPct = (curPosHolder[0] + finalClusterW * 0.5f) / (float) sw;
                            float cyPct = (curPosHolder[1] + finalClusterH * 0.5f) / (float) sh;
                            GboardVoiceSelectorSettings.setAiBirdPosPct(ime, cxPct, cyPct);
                        } else if (!moved && !longPressed && action == MotionEvent.ACTION_UP) {
                            toggleAiMenu(ime);
                        }
                        return true;
                    }
                    return false;
                }
            });
            cluster.addView(ai);

            undo.setVisibility(showUndo ? View.VISIBLE : View.GONE);
            ai.setVisibility(showAi ? View.VISIBLE : View.GONE);

            PopupWindow popup = new PopupWindow(cluster, finalClusterW, finalClusterH, false);
            configurePanelPopup(popup, true, false);

            int[] pos = computeClusterScreenPos(ime, decor, showAi, showUndo, aiSz, undoSz, gapPx, d);
            curPosHolder[0] = pos[0];
            curPosHolder[1] = pos[1];
            try {
                popup.showAtLocation(decor, Gravity.TOP | Gravity.START, pos[0], pos[1]);
                cluster.setAlpha(0f);
                cluster.setTranslationY(6f * d);
                cluster.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(150L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
                currentHost = decor;
                aiClusterPopup = popup;
                aiCluster = cluster;
                undoBtn = undo;
                aiBtn = ai;
            } catch (Throwable ignored) {}
            return;
        }

        if (undoBtn != null) {
            undoBtn.setVisibility(showUndo ? View.VISIBLE : View.GONE);
        }
        if (aiBtn != null) {
            aiBtn.setVisibility(showAi ? View.VISIBLE : View.GONE);
        }
        try {
            int[] pos = computeClusterScreenPos(ime, decor, showAi, showUndo, aiSz, undoSz, gapPx, d);
            aiClusterPopup.update(pos[0], pos[1], Math.max(aiSz, clusterW), clusterH);
        } catch (Throwable ignored) {}
    }

    private static void ensureToolbarSelectionOverlayAttached(
            final InputMethodService ime, final boolean showUndo) {
        final ViewGroup decor = getDecorView(ime);
        if (decor == null || !decor.isAttachedToWindow()) return;
        // 29.70: Strict SENSITIVE_BLOCK & mutual exclusion with ACTION_UNDO
        if (OverlaySlotCoordinator.isEnabled(ime)) {
            if (OverlaySlotCoordinator.isSensitiveField()) {
                removeToolbarSelOnly();
                return;
            }
            if (OverlaySlotCoordinator.getActiveSlot() >= OverlaySlotCoordinator.SLOT_ACTION_UNDO) {
                removeToolbarSelOnly();
                return;
            }
            OverlaySlotCoordinator.acquireSlot(OverlaySlotCoordinator.SLOT_AI_SELECTION);
        }
        final float d = ime.getResources().getDisplayMetrics().density;

        if (toolbarSelBar != null && toolbarSelBar.getParent() == decor) {
            return;
        }
        removeToolbarSelOnly();

        int[] micAnchor = resolveMicAnchorInDecor(ime, decor, -1f, -1f);
        int decorW = Math.max(decor.getWidth(), ime.getResources().getDisplayMetrics().widthPixels);
        int chipW = Math.round(48f * d);
        int chipH = Math.round(38f * d);
        int gapMic = Math.round(6f * d);
        int leftPx = micAnchor[0] - Math.round(21f * d) - gapMic - chipW;
        int minLeft = Math.round(6f * d);
        int maxLeft = Math.max(minLeft, decorW - chipW - Math.round(52f * d));
        if (leftPx < minLeft) leftPx = minLeft;
        if (leftPx > maxLeft) leftPx = maxLeft;
        int topPx = Math.max(0, micAnchor[1] - chipH / 2);

        // 29.70: OLED Glass Pill (48x38 dp, radius 19 dp, #CC121018, 1.5 dp #99FF7EB6)
        FrameLayout bar = new FrameLayout(ime);
        bar.setTag(TAG_TOOLBAR_SEL_AI);
        bar.setClickable(true);
        bar.setFocusable(false);

        GradientDrawable capsuleBg = new GradientDrawable();
        capsuleBg.setCornerRadius(19f * d);
        capsuleBg.setColor(0xCC121018);
        capsuleBg.setStroke(Math.max(1, Math.round(1.5f * d)), 0x99FF7EB6);
        bar.setBackground(capsuleBg);
        bar.setElevation(4f * d);

        TextView iBadge = new TextView(ime);
        iBadge.setGravity(Gravity.CENTER);
        iBadge.setText("И✨");
        iBadge.setTextColor(0xFFF3E8FF);
        iBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        iBadge.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(iBadge, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        toolbarSelUndoBtn = null;
        final int sheetAnchorLeft = leftPx;
        final int sheetAnchorTop = topPx;
        bar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMicroDockStyleSheet(ime, decor, sheetAnchorLeft, sheetAnchorTop, d);
            }
        });

        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                chipW, chipH, Gravity.TOP | Gravity.START);
        flp.leftMargin = leftPx;
        flp.topMargin = topPx;
        try {
            decor.addView(bar, flp);
            bar.setAlpha(0f);
            bar.setScaleX(0.92f);
            bar.setScaleY(0.92f);
            bar.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(130L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            currentHost = decor;
            toolbarSelBar = bar;
        } catch (Throwable ignored) {}
    }

    /** 29.70: 204 dp Floating Style Sheet: 2×2 (Исправить, Связный, Короче, Деловой) + Выделить всё / Копировать / Вставить. */
    private static void showMicroDockStyleSheet(
            final InputMethodService ime,
            final ViewGroup decor,
            int anchorLeftPx,
            int anchorTopPx,
            float d) {
        if (ime == null || decor == null || !decor.isAttachedToWindow()) return;
        int sheetW = Math.round(204f * d);
        int pad = Math.round(8f * d);
        int gap = Math.round(6f * d);

        LinearLayout sheet = new LinearLayout(ime);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(pad, pad, pad, pad);
        GradientDrawable sBg = new GradientDrawable();
        sBg.setColor(0xE8120E1C);
        sBg.setCornerRadius(16f * d);
        sBg.setStroke(Math.max(1, Math.round(1f * d)), 0x66B37EFF);
        sheet.setBackground(sBg);

        final PopupWindow[] holder = new PopupWindow[1];
        Runnable dismissSheet = new Runnable() {
            @Override
            public void run() {
                if (holder[0] != null) {
                    try { holder[0].dismiss(); } catch (Throwable ignored) {}
                    holder[0] = null;
                }
            }
        };

        LinearLayout row1 = new LinearLayout(ime);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.addView(makeSheetBtn(ime, "Исправить", d, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dismissSheet.run();
                applyCorrectionToSelection(ime, ReikoTextCorrector.MODE_FIX);
            }
        }), new LinearLayout.LayoutParams(0, Math.round(34f * d), 1f));
        View sp1 = new View(ime);
        row1.addView(sp1, new LinearLayout.LayoutParams(gap, 1));
        row1.addView(makeSheetBtn(ime, "Связный", d, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dismissSheet.run();
                applyCorrectionToSelection(ime, ReikoTextCorrector.MODE_SMOOTH);
            }
        }), new LinearLayout.LayoutParams(0, Math.round(34f * d), 1f));
        sheet.addView(row1);

        LinearLayout row2 = new LinearLayout(ime);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = gap;
        row2.addView(makeSheetBtn(ime, "Короче", d, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dismissSheet.run();
                applyCorrectionToSelection(ime, ReikoTextCorrector.MODE_SHORTER);
            }
        }), new LinearLayout.LayoutParams(0, Math.round(34f * d), 1f));
        View sp2 = new View(ime);
        row2.addView(sp2, new LinearLayout.LayoutParams(gap, 1));
        row2.addView(makeSheetBtn(ime, "Стиль", d, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dismissSheet.run();
                applyCorrectionToSelection(ime, ReikoTextCorrector.MODE_STYLE);
            }
        }), new LinearLayout.LayoutParams(0, Math.round(34f * d), 1f));
        sheet.addView(row2, r2Lp);

        LinearLayout row3 = new LinearLayout(ime);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3Lp.topMargin = gap;
        row3.addView(makeSheetActionBtn(ime, "Всё", d, android.R.id.selectAll, dismissSheet),
                new LinearLayout.LayoutParams(0, Math.round(30f * d), 1f));
        View sp3 = new View(ime);
        row3.addView(sp3, new LinearLayout.LayoutParams(gap, 1));
        row3.addView(makeSheetActionBtn(ime, "Копир.", d, android.R.id.copy, dismissSheet),
                new LinearLayout.LayoutParams(0, Math.round(30f * d), 1f));
        View sp4 = new View(ime);
        row3.addView(sp4, new LinearLayout.LayoutParams(gap, 1));
        row3.addView(makeSheetActionBtn(ime, "Вставить", d, android.R.id.paste, dismissSheet),
                new LinearLayout.LayoutParams(0, Math.round(30f * d), 1f));
        sheet.addView(row3, r3Lp);

        sheet.measure(
                View.MeasureSpec.makeMeasureSpec(sheetW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int sheetH = sheet.getMeasuredHeight();
        int screenW = ime.getResources().getDisplayMetrics().widthPixels;
        int leftPx = Math.max(Math.round(8f * d), Math.min(anchorLeftPx + Math.round(48f * d) - sheetW, screenW - sheetW - Math.round(8f * d)));
        int topPx = Math.max(Math.round(24f * d), anchorTopPx - sheetH - Math.round(8f * d));

        try {
            if (activeStyleSheetPopup != null) {
                activeStyleSheetPopup.dismiss();
                activeStyleSheetPopup = null;
            }
        } catch (Throwable ignored) {}
        PopupWindow pw = new PopupWindow(sheet, sheetW, sheetH, false);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        configurePanelPopup(pw, true, true);
        try { pw.setElevation(8f * d); } catch (Throwable ignored) {}
        holder[0] = pw;
        activeStyleSheetPopup = pw;
        try {
            pw.showAtLocation(decor, Gravity.TOP | Gravity.START, leftPx, topPx);
            sheet.setAlpha(0f);
            sheet.setScaleY(0.92f);
            sheet.animate().alpha(1f).scaleY(1f).setDuration(140L).setInterpolator(new DecelerateInterpolator()).start();
        } catch (Throwable ignored) {}
    }

    private static TextView makeSheetBtn(Context ctx, String label, float d, View.OnClickListener l) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(0xFFF3E8FF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x33B37EFF);
        bg.setCornerRadius(10f * d);
        tv.setBackground(bg);
        tv.setOnClickListener(l);
        return tv;
    }

    private static TextView makeSheetActionBtn(
            final InputMethodService ime, String label, float d, final int ctxActionId, final Runnable dismiss) {
        TextView tv = new TextView(ime);
        tv.setText(label);
        tv.setTextColor(0xFFC4B5FD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x22FFFFFF);
        bg.setCornerRadius(8f * d);
        tv.setBackground(bg);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dismiss.run();
                try {
                    android.view.inputmethod.InputConnection ic = GboardTrackpadRuntime.getCurrentInputConnection();
                    if (ic != null) ic.performContextMenuAction(ctxActionId);
                } catch (Throwable ignored) {}
            }
        });
        return tv;
    }

    private static TextView makeToolbarPictoButton(
            Context ctx, String symbol, int textColor, float d, View.OnClickListener listener) {
        TextView tv = new TextView(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        tv.setLayoutParams(lp);
        tv.setGravity(Gravity.CENTER);
        tv.setText(symbol);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setOnClickListener(listener);
        return tv;
    }

    private static int resolveDefaultStyleMode(Context ctx) {
        String st = GboardVoiceSelectorSettings.getLlmDefaultStyle(ctx);
        if (GboardVoiceSelectorSettings.LLM_STYLE_LIGHT.equals(st)) return ReikoTextCorrector.MODE_LIGHT;
        if (GboardVoiceSelectorSettings.LLM_STYLE_SHORTER.equals(st)) return ReikoTextCorrector.MODE_SHORTER;
        return ReikoTextCorrector.MODE_SMOOTH;
    }

    private static int[] computeClusterScreenPos(
            InputMethodService ime, ViewGroup decor, boolean showAi, boolean hasUndo,
            int aiSz, int undoSz, int gapPx, float d) {
        int[] micScreen = resolveMicAnchorOnScreen(ime, decor, -1f, -1f);
        int undoExtra = hasUndo ? (undoSz + gapPx) : 0;
        int clusterW = (showAi ? aiSz : 0) + undoExtra;
        int screenW = ime.getResources().getDisplayMetrics().widthPixels;
        int screenH = ime.getResources().getDisplayMetrics().heightPixels;
        if (showAi && GboardVoiceSelectorSettings.AI_SEL_UI_BIRD.equals(GboardVoiceSelectorSettings.getAiSelectionUiMode(ime))) {
            int cx = Math.round(screenW * GboardVoiceSelectorSettings.getAiBirdPosXPct(ime));
            int cy = Math.round(screenH * GboardVoiceSelectorSettings.getAiBirdPosYPct(ime));
            int left = Math.max(Math.round(6f * d), Math.min(cx - clusterW / 2, screenW - clusterW - Math.round(6f * d)));
            int maxTop = Math.max(Math.round(64f * d), micScreen[2] - aiSz - Math.round(8f * d));
            int top = Math.max(Math.round(56f * d), Math.min(cy - aiSz / 2, maxTop));
            return new int[] { left, top };
        }
        int aiLeft = micScreen[0] - aiSz / 2;
        int clusterLeft = aiLeft - undoExtra;
        clusterLeft = Math.max(Math.round(8f * d), Math.min(clusterLeft, screenW - clusterW - Math.round(8f * d)));
        int shiftedLeft = hasUndo ? Math.max(Math.round(8f * d), clusterLeft - Math.round(22f * d)) : clusterLeft;
        int topPx = Math.max(Math.round(16f * d), micScreen[2] - aiSz - Math.round(10f * d));
        return new int[] { shiftedLeft, topPx };
    }

    private static void toggleAiMenu(final InputMethodService ime) {
        if (aiMenuPopup != null && aiMenuPopup.isShowing()) {
            removeMenuOnly();
            return;
        }
        final ViewGroup decor = getDecorView(ime);
        if (decor == null || !decor.isAttachedToWindow() || decor.getWindowToken() == null) return;

        // Refresh selected text right when user taps И✨
        InputConnection ic = ime.getCurrentInputConnection();
        if (ic != null) {
            try {
                CharSequence sel = ic.getSelectedText(0);
                if (sel != null && sel.toString().trim().length() > 0) {
                    currentSelectedText = sel.toString();
                }
            } catch (Throwable ignored) {}
        }
        if (currentSelectedText == null || currentSelectedText.trim().isEmpty()) {
            Toast.makeText(ime, "Выделите текст для коррекции", Toast.LENGTH_SHORT).show();
            return;
        }

        final float d = ime.getResources().getDisplayMetrics().density;
        LinearLayout menu = new LinearLayout(ime);
        menu.setOrientation(LinearLayout.VERTICAL);
        int padH = Math.round(10f * d);
        int padV = Math.round(10f * d);
        menu.setPadding(padH, padV, padH, padV);

        // 29.17: Apply compact rounded glass background directly on LinearLayout (never stretches over keyboard)
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(16f * d);
        cardBg.setColor(Color.argb(242, 22, 18, 34));
        cardBg.setStroke(Math.max(1, Math.round(1f * d)), Color.argb(95, 168, 85, 247));
        menu.setBackground(cardBg);

        final int[] modes = new int[] {
                ReikoTextCorrector.MODE_FIX,
                ReikoTextCorrector.MODE_SMOOTH,
                ReikoTextCorrector.MODE_LIGHT,
                ReikoTextCorrector.MODE_SHORTER,
                ReikoTextCorrector.MODE_STYLE
        };
        int activeDefault = getSwipeUpDefaultMode(ime);
        for (int i = 0; i < modes.length; i++) {
            final int mode = modes[i];
            LinearLayout row = new LinearLayout(ime);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(Math.round(12f * d), Math.round(8f * d), Math.round(12f * d), Math.round(8f * d));

            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setCornerRadius(11f * d);
            rowBg.setColor(mode == activeDefault
                    ? Color.parseColor("#44A855F7")
                    : Color.parseColor("#18FFFFFF"));
            row.setBackground(rowBg);

            TextView title = new TextView(ime);
            title.setText(ReikoTextCorrector.getModeLabel(mode));
            title.setTextColor(Color.parseColor("#FAF5FF"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            row.addView(title);

            TextView desc = new TextView(ime);
            desc.setText(ReikoTextCorrector.getModeDescription(mode));
            desc.setTextColor(Color.argb(185, 226, 232, 240));
            desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            desc.setSingleLine(true);
            desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(desc);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setSwipeUpDefaultMode(ime, mode);
                    applyCorrectionToSelection(ime, mode);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < modes.length - 1) {
                lp.bottomMargin = Math.round(5f * d);
            }
            menu.addView(row, lp);
        }

        int menuW = Math.round(258f * d);
        menu.measure(
                View.MeasureSpec.makeMeasureSpec(menuW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int measuredH = menu.getMeasuredHeight();
        int[] micScreen = resolveMicAnchorOnScreen(ime, decor, -1f, -1f);
        int screenW = ime.getResources().getDisplayMetrics().widthPixels;
        int leftPx = Math.max(Math.round(8f * d),
                Math.min(micScreen[0] - menuW + Math.round(26f * d), screenW - menuW - Math.round(8f * d)));
        // Strictly anchor ABOVE keyboard toolbar (never overlaps keys below)
        int topPx = Math.max(Math.round(20f * d), micScreen[2] - measuredH - Math.round(12f * d));

        PopupWindow popup = new PopupWindow(menu, menuW, measuredH, true);
        configureMenuPopup(popup, d);
        popup.setOnDismissListener(new PopupWindow.OnDismissListener() {
            @Override
            public void onDismiss() {
                aiMenuPopup = null;
            }
        });
        try {
            popup.showAtLocation(decor, Gravity.TOP | Gravity.START, leftPx, topPx);
            menu.setAlpha(0f);
            menu.setTranslationY(8f * d);
            menu.animate().alpha(1f).translationY(0f).setDuration(140L).start();
            aiMenuPopup = popup;
        } catch (Throwable ignored) {}
    }

    private static void applyCorrectionToSelection(final InputMethodService ime, final int mode) {
        removeMenuOnly();
        InputConnection ic = ime.getCurrentInputConnection();
        if (ic == null) return;
        String src = currentSelectedText;
        try {
            CharSequence liveSel = ic.getSelectedText(0);
            if (liveSel != null && liveSel.length() > 0) {
                src = liveSel.toString();
            }
        } catch (Throwable ignored) {}
        if (src == null || src.trim().isEmpty()) return;
        final String finalSrc = src;

        if (ReikoLocalLlmEngine.isReadyForInference(ime)) {
            if (llmRequestInFlight) {
                showStatusPill(ime, "⏳ Подожди, LLM ещё отвечает…", false, 1500L);
                return;
            }
            llmRequestInFlight = true;
            final long mySeq = ++llmRequestSeq;
            MAIN.removeCallbacks(RESET_LLM_IN_FLIGHT);
            MAIN.postDelayed(RESET_LLM_IN_FLIGHT, 15000L);
            startAiProcessingPulse();
            showStatusPill(ime, "✨ LLM: " + ReikoTextCorrector.getShortModeLabel(mode) + "…", false, 12000L);
            try {
                ReikoLocalLlmEngine.rewriteAsync(ime, finalSrc, mode, new ReikoLocalLlmEngine.RewriteCallback() {
                    @Override
                    public void onResult(String rewritten, boolean usedLlm, long elapsedMs) {
                        MAIN.removeCallbacks(RESET_LLM_IN_FLIGHT);
                        if (mySeq == llmRequestSeq) llmRequestInFlight = false;
                        stopAiProcessingPulse();
                        if (mySeq != llmRequestSeq) return;
                        String out = ReikoTextCorrector.applyPunctuationMode(ime, rewritten);
                        commitCorrectedSelection(ime, finalSrc, out, mode, usedLlm);
                    }
                });
            } catch (Throwable ignored) {
                MAIN.removeCallbacks(RESET_LLM_IN_FLIGHT);
                if (mySeq == llmRequestSeq) llmRequestInFlight = false;
                stopAiProcessingPulse();
            }
            return;
        }

        String improved = ReikoTextCorrector.applyPunctuationMode(ime, ReikoTextCorrector.correct(finalSrc, mode));
        commitCorrectedSelection(ime, finalSrc, improved, mode, false);
    }

    private static void commitCorrectedSelection(
            InputMethodService ime, String src, String improved, int mode, boolean usedLlm) {
        if (ime == null || improved == null || improved.isEmpty()) return;
        InputConnection ic = ime.getCurrentInputConnection();
        if (ic == null) return;
        try {
            boolean canReplace = false;
            boolean needDeleteBefore = false;
            CharSequence liveCheck = ic.getSelectedText(0);
            if (liveCheck != null && liveCheck.length() > 0 && liveCheck.toString().equals(src)) {
                canReplace = true;
            } else {
                CharSequence before = ic.getTextBeforeCursor(src.length() + 4, 0);
                if (before != null && before.toString().endsWith(src)) {
                    canReplace = true;
                    needDeleteBefore = true;
                }
            }
            if (!canReplace) {
                ReikoVoiceLogger.log(ime, "AI_SKIP", "stale_src len=" + src.length());
                return;
            }
            ic.finishComposingText();
            ic.beginBatchEdit();
            try {
                if (needDeleteBefore) ic.deleteSurroundingText(src.length(), 0);
                ic.commitText(improved, 1);
            } finally {
                ic.endBatchEdit();
            }
            ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_DONE);
            ReikoVoiceLogger.log(ime, usedLlm ? "AI_LLM" : "AI_FIX",
                    "mode=" + mode + " in=" + src.length() + " out=" + improved.length());
            undoOriginalText = src;
            undoReplacedText = improved;
            undoAvailable = true;
            currentSelectedText = improved;
            MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
            MAIN.postDelayed(HIDE_UNDO_RUNNABLE, UNDO_TTL_MS);
            String postAiUi = GboardVoiceSelectorSettings.getAiSelectionUiMode(ime);
            if (GboardVoiceSelectorSettings.AI_SEL_UI_VERTICAL_RAIL.equals(postAiUi)) {
                MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                reviewOriginalText = src;
                reviewProposedText = improved;
                reviewNeedDeleteBefore = needDeleteBefore;
                redoOriginalText = null;
                redoReplacedText = null;
                redoAvailable = false;
                removeStatusPillOnly();
                removeFloatingClusterOnly();
                removeToolbarSelOnly();
                ensureVerticalRailAttached(ime, RAIL_AI_REVIEW);
                MAIN.postDelayed(HIDE_UNDO_RUNNABLE, 12000L);
            } else if (GboardVoiceSelectorSettings.AI_SEL_UI_BIRD.equals(postAiUi)) {
                removeVerticalRailOnly();
                removeToolbarSelOnly();
                ensureClusterAttached(ime, true, true);
                String badge = (usedLlm ? "✓ LLM · " : "✓ ") + ReikoTextCorrector.getShortModeLabel(mode);
                showStatusPill(ime, badge, true, 2000L);
            } else {
                removeVerticalRailOnly();
                removeFloatingClusterOnly();
                ensureToolbarSelectionOverlayAttached(ime, true);
                String badge = (usedLlm ? "✓ LLM · " : "✓ ") + ReikoTextCorrector.getShortModeLabel(mode);
                showStatusPill(ime, badge, true, 2000L);
            }
        } catch (Throwable ignored) {}
    }

    private static void performUndo(InputMethodService ime) {
        if (!undoAvailable || undoOriginalText == null || undoReplacedText == null) return;
        InputConnection ic = ime.getCurrentInputConnection();
        if (ic == null) return;
        try {
            boolean restored = false;
            ic.finishComposingText();
            ic.beginBatchEdit();
            try {
                CharSequence sel = ic.getSelectedText(0);
                if (sel != null && sel.toString().equals(undoReplacedText)) {
                    restored = ic.commitText(undoOriginalText, 1);
                } else {
                    int len = undoReplacedText.length();
                    CharSequence before = ic.getTextBeforeCursor(len + 4, 0);
                    if (before != null) {
                        String bStr = before.toString();
                        if (bStr.endsWith(undoReplacedText)) {
                            ic.deleteSurroundingText(len, 0);
                            restored = ic.commitText(undoOriginalText, 1);
                        }
                    }
                }
            } finally {
                ic.endBatchEdit();
            }
            if (restored) {
                ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_STOP);
                ReikoVoiceLogger.log(ime, "AI_UNDO", "restored len=" + undoOriginalText.length());
            }
        } catch (Throwable ignored) {}
        MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
        MAIN.removeCallbacks(RESET_LLM_IN_FLIGHT);
        llmRequestInFlight = false;
        llmRequestSeq++;
        stopAiProcessingPulse();
        undoAvailable = false;
        undoOriginalText = null;
        undoReplacedText = null;
        if (undoBtn != null) {
            undoBtn.setVisibility(View.GONE);
        }
        if (toolbarSelUndoBtn != null) {
            toolbarSelUndoBtn.setVisibility(View.GONE);
        }
        if (currentSelectedText == null || currentSelectedText.isEmpty()) {
            removeClusterAndMenu();
        }
    }

    private static void configurePanelPopup(PopupWindow popup, boolean touchable, boolean outsideTouchable) {
        popup.setFocusable(false);
        popup.setTouchable(touchable);
        popup.setOutsideTouchable(outsideTouchable);
        popup.setClippingEnabled(false);
        popup.setBackgroundDrawable(outsideTouchable ? new ColorDrawable(Color.TRANSPARENT) : null);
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
    }

    /**
     * Returns [centerX, centerY, topY] of the toolbar mic button in SCREEN coordinates.
     */
    private static int[] resolveMicAnchorOnScreen(
            InputMethodService ime, ViewGroup decor, float fallbackX, float fallbackY) {
        float d = ime.getResources().getDisplayMetrics().density;
        View mic = GboardTrackpadRuntime.getLiveMicView();
        if (mic != null && mic.isAttachedToWindow() && mic.isShown() && mic.getWidth() > 0 && mic.getHeight() > 0) {
            int[] mLoc = new int[2];
            mic.getLocationOnScreen(mLoc);
            return new int[] { mLoc[0] + mic.getWidth() / 2, mLoc[1] + mic.getHeight() / 2, mLoc[1] };
        }
        int[] dScreen = new int[2];
        decor.getLocationOnScreen(dScreen);
        if (fallbackX >= 0f && fallbackY >= 0f) {
            int cx = dScreen[0] + Math.round(fallbackX);
            int cy = dScreen[1] + Math.round(fallbackY);
            return new int[] { cx, cy, cy - Math.round(20f * d) };
        }
        View inputArea = decor.findViewById(android.R.id.inputArea);
        if (inputArea != null && inputArea.isShown() && inputArea.getHeight() > 0) {
            int[] aLoc = new int[2];
            inputArea.getLocationOnScreen(aLoc);
            int cx = Math.max(Math.round(32f * d), aLoc[0] + inputArea.getWidth() - Math.round(32f * d));
            return new int[] { cx, aLoc[1] + Math.round(22f * d), aLoc[1] };
        }
        int screenW = ime.getResources().getDisplayMetrics().widthPixels;
        int screenH = ime.getResources().getDisplayMetrics().heightPixels;
        int cx = Math.max(Math.round(32f * d), screenW - Math.round(32f * d));
        int top = Math.max(Math.round(120f * d), screenH - Math.round(320f * d));
        return new int[] { cx, top + Math.round(22f * d), top };
    }

    /**
     * Returns [centerX, centerY, topY] of the toolbar mic button in decorView coordinates.
     */
    private static int[] resolveMicAnchorInDecor(
            InputMethodService ime, ViewGroup decor, float fallbackX, float fallbackY) {
        float d = ime.getResources().getDisplayMetrics().density;
        int[] dLoc = new int[2];
        decor.getLocationInWindow(dLoc);
        View mic = GboardTrackpadRuntime.getLiveMicView();
        if (mic != null && mic.isAttachedToWindow() && mic.isShown() && mic.getWidth() > 0 && mic.getHeight() > 0) {
            int[] mLoc = new int[2];
            mic.getLocationInWindow(mLoc);
            int left = mLoc[0] - dLoc[0];
            int top = mLoc[1] - dLoc[1];
            return new int[] { left + mic.getWidth() / 2, top + mic.getHeight() / 2, top };
        }
        if (fallbackX >= 0f && fallbackY >= 0f) {
            int cx = Math.round(fallbackX);
            int cy = Math.round(fallbackY);
            return new int[] { cx, cy, cy - Math.round(20f * d) };
        }
        View inputArea = decor.findViewById(android.R.id.inputArea);
        if (inputArea != null && inputArea.isShown() && inputArea.getHeight() > 0) {
            int[] aLoc = new int[2];
            inputArea.getLocationInWindow(aLoc);
            int top = aLoc[1] - dLoc[1];
            int cx = Math.max(Math.round(32f * d), decor.getWidth() - Math.round(32f * d));
            return new int[] { cx, top + Math.round(22f * d), top };
        }
        int cx = Math.max(Math.round(32f * d), decor.getWidth() - Math.round(32f * d));
        int top = Math.max(Math.round(48f * d), decor.getHeight() - Math.round(300f * d));
        return new int[] { cx, top + Math.round(22f * d), top };
    }

    private static ViewGroup getDecorView(InputMethodService ime) {
        if (ime == null || ime.getWindow() == null) return null;
        Window w = ime.getWindow().getWindow();
        if (w == null) return null;
        View v = w.getDecorView();
        return (v instanceof ViewGroup) ? (ViewGroup) v : null;
    }

    private static void removeMenuOnly() {
        try {
            if (aiMenuPopup != null && aiMenuPopup.isShowing()) {
                aiMenuPopup.dismiss();
            }
        } catch (Throwable ignored) {}
        aiMenuPopup = null;
    }

    private static void configureMenuPopup(PopupWindow popup, float d) {
        popup.setFocusable(true);
        popup.setTouchable(true);
        popup.setOutsideTouchable(true);
        popup.setClippingEnabled(false);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                popup.setElevation(24f * d);
            } catch (Throwable ignored) {}
        }
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                popup.setWindowLayoutType(WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL);
            } catch (Throwable ignored) {
                try {
                    popup.setWindowLayoutType(WindowManager.LayoutParams.TYPE_APPLICATION_PANEL);
                } catch (Throwable ignored2) {}
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                popup.setIsLaidOutInScreen(true);
            } catch (Throwable ignored) {}
        }
    }

    private static void ensureMicLinkAttached(
            InputMethodService ime, ViewGroup decor, int aiCenterX, int aiBottomY, float d) {
        int[] micScreen = resolveMicAnchorOnScreen(ime, decor, -1f, -1f);
        int linkTop = aiBottomY - Math.round(4f * d);
        int linkBottom = Math.max(linkTop + Math.round(14f * d), micScreen[2] + Math.round(4f * d));
        int linkW = Math.round(16f * d);
        int linkH = Math.min(Math.round(88f * d), Math.max(Math.round(16f * d), linkBottom - linkTop));
        int leftPx = aiCenterX - linkW / 2;
        if (micLinkPopup == null || !micLinkPopup.isShowing()) {
            removeMicLinkOnly();
            MicConnectorGlowView linkView = new MicConnectorGlowView(ime);
            PopupWindow popup = new PopupWindow(linkView, linkW, linkH, false);
            configurePanelPopup(popup, false, false);
            try {
                popup.showAtLocation(decor, Gravity.TOP | Gravity.START, leftPx, linkTop);
                micLinkPopup = popup;
            } catch (Throwable ignored) {}
        } else {
            try {
                micLinkPopup.update(leftPx, linkTop, linkW, linkH);
            } catch (Throwable ignored) {}
        }
    }

    private static final Runnable HIDE_STATUS_PILL_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            removeStatusPillOnly();
        }
    };

    private static void showStatusPill(
            InputMethodService ime, String text, boolean success, long ttlMs) {
        ViewGroup decor = getDecorView(ime);
        if (decor == null || !decor.isAttachedToWindow() || decor.getWindowToken() == null) return;
        removeStatusPillOnly();
        float d = ime.getResources().getDisplayMetrics().density;
        TextView tv = new TextView(ime);
        tv.setText(text);
        tv.setTextColor(success ? Color.parseColor("#BBF7D0") : Color.parseColor("#F3E8FF"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        tv.setSingleLine(true);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tv.setPadding(Math.round(13f * d), Math.round(6f * d), Math.round(13f * d), Math.round(6f * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(999f);
        bg.setColor(success ? Color.parseColor("#EB144030") : Color.parseColor("#EB2B1650"));
        tv.setBackground(bg);

        int[] micScreen = resolveMicAnchorOnScreen(ime, decor, -1f, -1f);
        int screenW = ime.getResources().getDisplayMetrics().widthPixels;
        int maxPillW = Math.max(Math.round(120f * d), micScreen[0] - Math.round(40f * d));
        tv.measure(View.MeasureSpec.makeMeasureSpec(Math.min(screenW, maxPillW), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(Math.round(48f * d), View.MeasureSpec.AT_MOST));
        int pillW = Math.max(Math.round(120f * d), tv.getMeasuredWidth());
        int pillH = Math.max(Math.round(30f * d), tv.getMeasuredHeight());
        // 29.30: Anchor status pill inside keyboard toolbar (below app input bar) with tap-to-dismiss
        int leftPx = Math.max(Math.round(10f * d), Math.min(micScreen[0] - pillW - Math.round(30f * d), screenW - pillW - Math.round(10f * d)));
        int topPx = Math.max(Math.round(8f * d), micScreen[1] - pillH / 2);

        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                removeStatusPillOnly();
            }
        });
        PopupWindow popup = new PopupWindow(tv, pillW, pillH, false);
        configurePanelPopup(popup, true, false);
        try {
            popup.showAtLocation(decor, Gravity.TOP | Gravity.START, leftPx, topPx);
            statusPillPopup = popup;
            MAIN.removeCallbacks(HIDE_STATUS_PILL_RUNNABLE);
            MAIN.postDelayed(HIDE_STATUS_PILL_RUNNABLE, ttlMs);
        } catch (Throwable ignored) {}
    }

    private static void startAiProcessingPulse() {
        stopAiProcessingPulse();
        if (aiBtn == null) return;
        ValueAnimator anim = ValueAnimator.ofFloat(0.95f, 1.13f);
        anim.setDuration(460L);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.REVERSE);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                if (aiBtn != null) {
                    float s = (Float) animation.getAnimatedValue();
                    aiBtn.setScaleX(s);
                    aiBtn.setScaleY(s);
                }
            }
        });
        anim.start();
        aiProcessingAnim = anim;
    }

    private static void stopAiProcessingPulse() {
        if (aiProcessingAnim != null) {
            try { aiProcessingAnim.cancel(); } catch (Throwable ignored) {}
            aiProcessingAnim = null;
        }
        if (aiBtn != null) {
            aiBtn.setScaleX(1f);
            aiBtn.setScaleY(1f);
        }
    }

    private static void removeMicLinkOnly() {
        try {
            if (micLinkPopup != null && micLinkPopup.isShowing()) {
                micLinkPopup.dismiss();
            }
        } catch (Throwable ignored) {}
        micLinkPopup = null;
    }

    public static void removeStatusPillOnly() {
        // 29.30 P0 fix: strictly marshal to MAIN looper before touching callbacks or popup
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    removeStatusPillOnly();
                }
            });
            return;
        }
        MAIN.removeCallbacks(HIDE_STATUS_PILL_RUNNABLE);
        try {
            if (statusPillPopup != null && statusPillPopup.isShowing()) {
                statusPillPopup.dismiss();
            }
        } catch (Throwable ignored) {}
        statusPillPopup = null;
    }

    private static void removeMicPulseOnly() {
        micPulseWarningLevel = 0;
        if (micPulseRingsView != null) {
            micPulseRingsView.stopPulse();
            micPulseRingsView = null;
        }
        try {
            if (micPulsePopup != null && micPulsePopup.isShowing()) {
                micPulsePopup.dismiss();
            }
        } catch (Throwable ignored) {}
        micPulsePopup = null;
    }

    private static void removeFloatingClusterOnly() {
        stopAiProcessingPulse();
        removeMenuOnly();
        removeMicLinkOnly();
        try {
            if (aiClusterPopup != null && aiClusterPopup.isShowing()) {
                aiClusterPopup.dismiss();
            }
        } catch (Throwable ignored) {}
        aiClusterPopup = null;
        aiCluster = null;
        undoBtn = null;
        aiBtn = null;
    }

    private static void removeToolbarSelOnly() {
        try {
            if (toolbarSelBar != null && toolbarSelBar.getParent() instanceof ViewGroup) {
                ((ViewGroup) toolbarSelBar.getParent()).removeView(toolbarSelBar);
            }
        } catch (Throwable ignored) {}
        if (currentHost != null) removeByTag(currentHost, TAG_TOOLBAR_SEL_AI);
        toolbarSelBar = null;
        OverlaySlotCoordinator.releaseSlot(OverlaySlotCoordinator.SLOT_AI_SELECTION);
        toolbarSelUndoBtn = null;
    }

    private static void removeClusterAndMenu() {
        try {
            if (activeStyleSheetPopup != null) {
                activeStyleSheetPopup.dismiss();
                activeStyleSheetPopup = null;
            }
        } catch (Throwable ignored) {}
        removeVerticalRailOnly();
        removeFloatingClusterOnly();
        removeToolbarSelOnly();
    }

    private static void removeSwipeLeftOnly() {
        try {
            if (swipeLeftBar != null && swipeLeftBar.getParent() instanceof ViewGroup) {
                ((ViewGroup) swipeLeftBar.getParent()).removeView(swipeLeftBar);
            }
        } catch (Throwable ignored) {}
        if (currentHost != null) removeByTag(currentHost, TAG_SWIPE_LEFT);
        swipeLeftBar = null;
        swipeLeftBg = null;
        swipeLeftX = null;
        swipeLeftHint = null;
    }

    private static void removeSwipeUpOnly() {
        try {
            if (swipeUpPopup != null && swipeUpPopup.isShowing()) {
                swipeUpPopup.dismiss();
            }
        } catch (Throwable ignored) {}
        swipeUpPopup = null;
        swipeUpTarget = null;
        swipeUpCircleHost = null;
        swipeUpCircleBg = null;
        swipeUpLabel = null;
        swipeUpIconText = null;
    }

    private static void removeGestureOverlaysInternal() {
        removeSwipeLeftOnly();
        removeSwipeUpOnly();
    }

    private static void removeByTag(ViewGroup host, String tag) {
        try {
            View v = host.findViewWithTag(tag);
            while (v != null) {
                host.removeView(v);
                v = host.findViewWithTag(tag);
            }
        } catch (Throwable ignored) {}
    }

    private static int resolveToolbarBackgroundColor(InputMethodService ime, ViewGroup decor) {
        View probe = GboardTrackpadRuntime.getLiveMicView();
        for (int depth = 0; depth < 8 && probe != null; depth++) {
            int c = extractOpaqueColor(probe.getBackground());
            if (c != 0) return c;
            android.view.ViewParent p = probe.getParent();
            probe = (p instanceof View) ? (View) p : null;
        }
        if (decor != null) {
            View inputArea = decor.findViewById(android.R.id.inputArea);
            if (inputArea != null) {
                int c = extractOpaqueColor(inputArea.getBackground());
                if (c != 0) return c;
            }
        }
        int night = ime.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return (night == Configuration.UI_MODE_NIGHT_YES)
                ? Color.parseColor("#FF1F1F23")
                : Color.parseColor("#FFECEFF4");
    }

    private static int extractOpaqueColor(android.graphics.drawable.Drawable bg) {
        if (bg instanceof ColorDrawable) {
            int col = ((ColorDrawable) bg).getColor();
            if (Color.alpha(col) >= 200) {
                return Color.rgb(Color.red(col), Color.green(col), Color.blue(col));
            }
        } else if (bg instanceof GradientDrawable && Build.VERSION.SDK_INT >= 24) {
            try {
                android.content.res.ColorStateList csl = ((GradientDrawable) bg).getColor();
                if (csl != null) {
                    int col = csl.getDefaultColor();
                    if (Color.alpha(col) >= 200) {
                        return Color.rgb(Color.red(col), Color.green(col), Color.blue(col));
                    }
                }
            } catch (Throwable ignored) {}
        }
        return 0;
    }

    private static boolean isLightColor(int color) {
        double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
        return lum > 0.55;
    }

    /**
     * 0925-27: Compact Gemini-palette gradient button (blue #4285F4 -> purple #9B72CB -> coral #D96570)
     * with soft feathered outer glow for И✦, and dark translucent circle for Undo (↺).
     */
    private static final class SoftPurpleCircleBgView extends View {
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean subtle;
        private boolean armed;
        private int lastW;
        private int lastH;
        private boolean lastArmed;

        SoftPurpleCircleBgView(Context context, boolean subtle) {
            super(context);
            this.subtle = subtle;
            this.glowPaint.setStyle(Paint.Style.FILL);
            this.corePaint.setStyle(Paint.Style.FILL);
        }

        void setArmed(boolean a) {
            if (this.armed != a) {
                this.armed = a;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.5f;
            if (w != lastW || h != lastH || armed != lastArmed || corePaint.getShader() == null) {
                lastW = w;
                lastH = h;
                lastArmed = armed;
                if (subtle) {
                    glowPaint.setShader(new RadialGradient(
                            cx, cy, Math.max(1f, r),
                            new int[] {
                                    Color.argb(150, 139, 92, 246),
                                    Color.argb(75, 124, 58, 237),
                                    Color.argb(0, 124, 58, 237)
                            },
                            new float[] { 0f, 0.74f, 1f },
                            Shader.TileMode.CLAMP));
                    corePaint.setShader(new LinearGradient(
                            cx - r * 0.7f, cy - r * 0.7f, cx + r * 0.7f, cy + r * 0.7f,
                            new int[] {
                                    Color.parseColor("#F03B2466"),
                                    Color.parseColor("#F01F1438")
                            },
                            new float[] { 0f, 1f },
                            Shader.TileMode.CLAMP));
                } else {
                    int glowAlpha = armed ? 180 : 125;
                    glowPaint.setShader(new RadialGradient(
                            cx, cy, Math.max(1f, r),
                            new int[] {
                                    Color.argb(glowAlpha, 155, 114, 203),
                                    Color.argb(Math.round(glowAlpha * 0.45f), 66, 133, 244),
                                    Color.argb(0, 217, 101, 112)
                            },
                            new float[] { 0f, 0.72f, 1f },
                            Shader.TileMode.CLAMP));
                    int alphaCore = armed ? 245 : 226;
                    // 29.70: Dark OLED Glass core (#CC121018) with dusty-rose / amber ring instead of legacy Gemini gradient.
                    corePaint.setShader(null);
                    corePaint.setColor(armed ? 0xE6221622 : 0xCC121018);
                }
            }
            canvas.drawCircle(cx, cy, r, glowPaint);
            float innerR = r * (subtle ? 0.84f : 0.88f);
            canvas.drawCircle(cx, cy, innerR, corePaint);
            Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(Math.max(1.5f, r * 0.08f));
            boolean lockedRing = false;
            try { lockedRing = GboardVoiceSelectorSettings.isAiBirdLocked(getContext()); } catch (Throwable ignored) {}
            ringPaint.setColor(lockedRing ? 0xAAFFBE5C : (subtle ? 0x9964B5F6 : 0xBBFF7EB6));
            canvas.drawCircle(cx, cy, innerR, ringPaint);
        }
    }

    /**
     * 0925-27: Opaque full-width toolbar-matched background for swipe-left cancel,
     * cleanly hiding underlying toolbar icons + crimson aura around far-left × when pulling/armed.
     */
    private static final class SoftSwipeSmokeBgView extends View {
        private final Paint solidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint redGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int baseColor;
        private float progress;
        private boolean armed;

        SoftSwipeSmokeBgView(Context context, int toolbarColor) {
            super(context);
            this.baseColor = toolbarColor | 0xFF000000;
            this.solidPaint.setStyle(Paint.Style.FILL);
            this.solidPaint.setColor(this.baseColor);
            this.redGlowPaint.setStyle(Paint.Style.FILL);
        }

        void setProgressAndArmed(float p, boolean a) {
            this.progress = Math.max(0f, Math.min(1f, p));
            this.armed = a;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;

            canvas.drawRect(0f, 0f, w, h, solidPaint);

            // Subtle crimson aura strictly around the far-left × circle when pulling/armed
            if (progress > 0.15f || armed) {
                float d = getResources().getDisplayMetrics().density;
                float xCx = 30f * d;
                float xCy = h * 0.50f;
                float xR = h * (armed ? 0.66f : 0.50f);
                int redA = armed ? 128 : Math.round(68 * progress);
                redGlowPaint.setShader(new RadialGradient(
                        xCx, xCy, Math.max(1f, xR),
                        new int[] {
                                Color.argb(redA, 239, 68, 68),
                                Color.argb(Math.round(redA * 0.38f), 220, 38, 38),
                                Color.argb(0, 220, 38, 38)
                        },
                        new float[] { 0f, 0.55f, 1f },
                        Shader.TileMode.CLAMP));
                canvas.drawCircle(xCx, xCy, xR, redGlowPaint);
            }
        }
    }

    /**
     * 0925-28: Soft vertical glowing connector linking И✦ visually to the microphone button below.
     */
    private static final class MicConnectorGlowView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lastW;
        private int lastH;

        MicConnectorGlowView(Context context) {
            super(context);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (w != lastW || h != lastH || paint.getShader() == null) {
                lastW = w;
                lastH = h;
                paint.setShader(new LinearGradient(
                        0f, 0f, 0f, h,
                        new int[] {
                                Color.argb(205, 192, 132, 252),
                                Color.argb(120, 236, 72, 153),
                                Color.argb(0, 236, 72, 153)
                        },
                        new float[] { 0f, 0.55f, 1f },
                        Shader.TileMode.CLAMP));
            }
            float cx = w * 0.5f;
            float beamW = Math.max(3f, w * 0.34f);
            android.graphics.RectF r = new android.graphics.RectF(cx - beamW * 0.5f, 0f, cx + beamW * 0.5f, h);
            canvas.drawRoundRect(r, beamW * 0.5f, beamW * 0.5f, paint);
        }
    }

    /**
     * 0925-28: Borderless semi-transparent frosted-glass cloud background for AI menu.
     */
    private static final class GlassCloudMenuBgView extends View {
        private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF rect = new android.graphics.RectF();
        private final float density;
        private int lastW;
        private int lastH;

        GlassCloudMenuBgView(Context context) {
            super(context);
            this.density = context.getResources().getDisplayMetrics().density;
            basePaint.setStyle(Paint.Style.FILL);
            glowPaint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (w != lastW || h != lastH || basePaint.getShader() == null) {
                lastW = w;
                lastH = h;
                basePaint.setShader(new LinearGradient(
                        0f, 0f, w, h,
                        new int[] {
                                Color.argb(226, 22, 16, 42),
                                Color.argb(232, 30, 18, 56)
                        },
                        new float[] { 0f, 1f },
                        Shader.TileMode.CLAMP));
                glowPaint.setShader(new RadialGradient(
                        w * 0.82f, h * 0.92f, Math.max(w, h) * 0.72f,
                        new int[] {
                                Color.argb(95, 168, 85, 247),
                                Color.argb(35, 236, 72, 153),
                                Color.argb(0, 22, 16, 42)
                        },
                        new float[] { 0f, 0.52f, 1f },
                        Shader.TileMode.CLAMP));
            }
            float rad = 22f * density;
            rect.set(0f, 0f, w, h);
            canvas.drawRoundRect(rect, rad, rad, basePaint);
            canvas.drawRoundRect(rect, rad, rad, glowPaint);
        }
    }

    /**
     * 0925-28: Unclipped wide neon purple-pink expanding pulse rings centered on the mic button.
     */
    private static final class MicPulseRingsView extends View {
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint flashFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;
        private ValueAnimator animator;
        private float phase = 0f;
        private int warningLevel = 0;

        MicPulseRingsView(Context context) {
            super(context);
            this.density = context.getResources().getDisplayMetrics().density;
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(2.4f * density);
            flashFillPaint.setStyle(Paint.Style.FILL);
        }

        void setWarningLevel(int level) {
            int clamped = Math.max(0, Math.min(2, level));
            if (warningLevel == clamped) return;
            warningLevel = clamped;
            ringPaint.setStrokeWidth((clamped == 2 ? 4.2f : (clamped == 1 ? 3.4f : 2.4f)) * density);
            if (animator != null) {
                startPulse();
            } else {
                invalidate();
            }
        }

        void startPulse() {
            stopPulse();
            ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
            va.setDuration(warningLevel == 2 ? 280L : (warningLevel == 1 ? 580L : 1300L));
            va.setRepeatCount(ValueAnimator.INFINITE);
            va.setInterpolator(new LinearInterpolator());
            va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    phase = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            va.start();
            animator = va;
        }

        void stopPulse() {
            if (animator != null) {
                try { animator.cancel(); } catch (Throwable ignored) {}
                animator = null;
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float minR = 17f * density;
            float maxR = Math.min(w, h) * 0.48f;
            // 29.42: Pulsing red core flash when approaching 2-min auto-stop
            if (warningLevel >= 1) {
                float blink = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2.0);
                int fillAlpha = warningLevel == 2
                        ? Math.round(45f + 135f * blink)
                        : Math.round(25f + 75f * blink);
                flashFillPaint.setColor(Color.argb(fillAlpha, 239, 68, 68));
                canvas.drawCircle(cx, cy, minR * (1.0f + 0.22f * blink), flashFillPaint);
            }
            float[] offsets = warningLevel >= 1
                    ? new float[] { 0f, 0.33f, 0.66f }
                    : new float[] { 0f, 0.5f };
            for (int i = 0; i < offsets.length; i++) {
                float p = (phase + offsets[i]) % 1.0f;
                float r = minR + (maxR - minR) * p;
                int maxA = warningLevel == 2 ? 255 : (warningLevel == 1 ? 240 : 225);
                int alpha = Math.round(maxA * (1f - p));
                if (alpha > 4) {
                    if (warningLevel == 2) {
                        ringPaint.setColor(i % 2 == 0
                                ? Color.argb(alpha, 239, 68, 68)
                                : Color.argb(alpha, 251, 146, 60));
                    } else if (warningLevel == 1) {
                        ringPaint.setColor(i % 2 == 0
                                ? Color.argb(alpha, 244, 63, 94)
                                : Color.argb(alpha, 239, 68, 68));
                    } else {
                        // 29.28: Pure pink (#F472B6) + red-pink (#F43F5E) ripple rings (no turquoise)
                        ringPaint.setColor(i == 0
                                ? Color.argb(alpha, 244, 114, 182)
                                : Color.argb(alpha, 244, 63, 94));
                    }
                    canvas.drawCircle(cx, cy, r, ringPaint);
                }
            }
        }
    }

    // =========================================================================
    // 29.70: Compact 48dp right-edge vertical floating OLED glass rail
    // =========================================================================

    public static void showExternalUndoInRail(final InputMethodService ime, final boolean canRedo, final long ttlMs) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (ime == null) return;
                externalRailUndoActive = true;
                externalRailRedoAvailable = canRedo;
                removeStatusPillOnly();
                removeFloatingClusterOnly();
                removeToolbarSelOnly();
                ensureVerticalRailAttached(ime, RAIL_UNDO);
                MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                MAIN.postDelayed(HIDE_UNDO_RUNNABLE, Math.max(1500L, ttlMs));
            }
        });
    }

    public static void hideExternalUndoInRail() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (verticalRailState == RAIL_UNDO && externalRailUndoActive) {
                    externalRailUndoActive = false;
                    externalRailRedoAvailable = false;
                    removeVerticalRailOnly();
                }
            }
        });
    }

    private static void removeVerticalRailOnly() {
        verticalRailState = RAIL_IDLE;
        verticalRailExpanded = false;
        try {
            if (verticalRailPopup != null) {
                verticalRailPopup.dismiss();
                verticalRailPopup = null;
            }
        } catch (Throwable ignored) {}
        verticalRailRoot = null;
        verticalRailBg = null;
        verticalRailLockIcon = null;
        OverlaySlotCoordinator.releaseSlot(OverlaySlotCoordinator.SLOT_AI_SELECTION);
        OverlaySlotCoordinator.releaseSlot(OverlaySlotCoordinator.SLOT_ACTION_UNDO);
    }

    private static boolean performContextAction(InputMethodService ime, int ctxActionId) {
        try {
            InputConnection ic = ime != null ? ime.getCurrentInputConnection() : null;
            if (ic == null) ic = GboardTrackpadRuntime.getCurrentInputConnection();
            if (ic != null) return ic.performContextMenuAction(ctxActionId);
        } catch (Throwable ignored) {}
        return false;
    }

    private static void updateVerticalRailChrome(Context ctx, float d) {
        if (verticalRailBg == null) return;
        boolean locked = GboardVoiceSelectorSettings.isAiRailLocked(ctx);
        verticalRailBg.setCornerRadius(22f * d);
        verticalRailBg.setColor(0x9E16141C);
        verticalRailBg.setStroke(Math.max(1, Math.round((locked ? 1.25f : 0.75f) * d)),
                locked ? 0x88D8C39E : 0x24FFFFFF);
        if (verticalRailLockIcon != null) {
            verticalRailLockIcon.setVisibility(locked ? View.VISIBLE : View.GONE);
        }
    }

    private static void ensureVerticalRailAttached(final InputMethodService ime, final int state) {
        final ViewGroup decor = getDecorView(ime);
        if (decor == null || !decor.isAttachedToWindow() || decor.getWindowToken() == null) return;
        if (OverlaySlotCoordinator.isEnabled(ime)) {
            if (OverlaySlotCoordinator.isSensitiveField()) {
                removeVerticalRailOnly();
                return;
            }
            if (OverlaySlotCoordinator.getActiveSlot() >= OverlaySlotCoordinator.SLOT_ACTION_UNDO && state == RAIL_SELECTION) {
                removeVerticalRailOnly();
                return;
            }
            int targetSlot = (state == RAIL_UNDO || state == RAIL_AI_REVIEW)
                    ? OverlaySlotCoordinator.SLOT_ACTION_UNDO
                    : OverlaySlotCoordinator.SLOT_AI_SELECTION;
            if (OverlaySlotCoordinator.acquireSlot(targetSlot) < 0 && state == RAIL_SELECTION) {
                removeVerticalRailOnly();
                return;
            }
        }
        if (state == RAIL_IDLE) {
            removeVerticalRailOnly();
            return;
        }
        final float d = ime.getResources().getDisplayMetrics().density;
        final int screenW = Math.max(decor.getWidth(), ime.getResources().getDisplayMetrics().widthPixels);
        final int screenH = Math.max(decor.getHeight(), ime.getResources().getDisplayMetrics().heightPixels);
        final int railW = Math.round(48f * d);

        LinearLayout root = new LinearLayout(ime);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(Math.round(4f * d), Math.round(6f * d), Math.round(4f * d), Math.round(8f * d));
        GradientDrawable bg = new GradientDrawable();
        root.setBackground(bg);
        verticalRailBg = bg;
        verticalRailRoot = root;
        verticalRailState = state;

        // Top grip bar (drag Y + tap/long-press lock)
        LinearLayout grip = new LinearLayout(ime);
        grip.setOrientation(LinearLayout.HORIZONTAL);
        grip.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams gripLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(18f * d));
        gripLp.bottomMargin = Math.round(4f * d);
        View handle = new View(ime);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setCornerRadius(2f * d);
        hBg.setColor(0x66FFFFFF);
        handle.setBackground(hBg);
        grip.addView(handle, new LinearLayout.LayoutParams(Math.round(18f * d), Math.round(3f * d)));

        View lockIcon = new RailVectorIconView(ime, 11, 0xFFFFBE5C);
        LinearLayout.LayoutParams lkLp = new LinearLayout.LayoutParams(Math.round(10f * d), Math.round(10f * d));
        lkLp.leftMargin = Math.round(2f * d);
        verticalRailLockIcon = lockIcon;
        grip.addView(lockIcon, lkLp);
        root.addView(grip, gripLp);
        updateVerticalRailChrome(ime, d);

        final int cBlue = 0xFF8BB8E0;
        final int cAmber = 0xFFD8C39E;
        final int cRose = 0xFFC7A6B8;
        final int cMint = 0xFF9BC4AE;
        final int cCoral = 0xFFD19AA3;
        final int cMuted = 0xFFB4B8C5;

        boolean allSelected = false;
        if (state == RAIL_SELECTION) {
            try {
                InputConnection ic = ime.getCurrentInputConnection();
                if (ic != null) {
                    CharSequence b = ic.getTextBeforeCursor(4, 0);
                    CharSequence a = ic.getTextAfterCursor(4, 0);
                    allSelected = (b == null || b.length() == 0) && (a == null || a.length() == 0);
                }
            } catch (Throwable ignored) {}
        }

        final float[] dragState = new float[]{0f, 0f, 0f, 0f, 0f}; // downX, downY, startX, startY, moved
        final PopupWindow[] pwHolder = new PopupWindow[1];
        final int[] boundsHolder = new int[]{0, 0, 0, 0, 0, 0}; // minX, maxX, minY, maxY, screenW, screenH

        final View.OnTouchListener dragHelper = new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                PopupWindow pw = pwHolder[0];
                if (pw == null) return false;
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    dragState[0] = ev.getRawX();
                    dragState[1] = ev.getRawY();
                    dragState[4] = 0f;
                    try {
                        int[] loc = new int[2];
                        root.getLocationOnScreen(loc);
                        dragState[2] = loc[0];
                        dragState[3] = loc[1];
                    } catch (Throwable ignored) {}
                    return true;
                } else if (act == MotionEvent.ACTION_MOVE) {
                    float dx = ev.getRawX() - dragState[0];
                    float dy = ev.getRawY() - dragState[1];
                    float slop = 6f * d;
                    if (!GboardVoiceSelectorSettings.isAiRailLocked(ime)
                            && (dragState[4] > 0.5f || Math.hypot(dx, dy) > slop)) {
                        if (dragState[4] < 0.5f) {
                            try { ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_STOP); } catch (Throwable ignored) {}
                        }
                        dragState[4] = 1f;
                        int nx = Math.max(boundsHolder[0], Math.min(boundsHolder[1], Math.round(dragState[2] + dx)));
                        int ny = Math.max(boundsHolder[2], Math.min(boundsHolder[3], Math.round(dragState[3] + dy)));
                        try { pw.update(nx, ny, -1, -1); } catch (Throwable ignored) {}
                    }
                    return true;
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    if (dragState[4] > 0.5f) {
                        int nx = Math.max(boundsHolder[0], Math.min(boundsHolder[1], Math.round(dragState[2] + (ev.getRawX() - dragState[0]))));
                        int ny = Math.max(boundsHolder[2], Math.min(boundsHolder[3], Math.round(dragState[3] + (ev.getRawY() - dragState[1]))));
                        if (boundsHolder[4] > 0) GboardVoiceSelectorSettings.setAiRailPosXPct(ime, nx / (float) boundsHolder[4]);
                        if (boundsHolder[5] > 0) GboardVoiceSelectorSettings.setAiRailPosYPct(ime, ny / (float) boundsHolder[5]);
                    } else if (act == MotionEvent.ACTION_UP) {
                        v.performClick();
                    }
                    return true;
                }
                return false;
            }
        };

        root.setOnTouchListener(dragHelper);
        grip.setOnTouchListener(dragHelper);
        grip.setOnLongClickListener(v -> {
            boolean newLock = !GboardVoiceSelectorSettings.isAiRailLocked(ime);
            GboardVoiceSelectorSettings.setAiRailLocked(ime, newLock);
            updateVerticalRailChrome(ime, d);
            try { ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_START); } catch (Throwable ignored) {}
            Toast.makeText(ime, newLock ? "Капсула зафиксирована" : "Капсула подвижная", Toast.LENGTH_SHORT).show();
            return true;
        });

        if (state == RAIL_SELECTION) {
            addRailBtn(root, ime, d, 2, cBlue, "Копир.", true, dragHelper, v -> {
                performContextAction(ime, android.R.id.copy);
                try { ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_DONE); } catch (Throwable ignored) {}
            });
            if (!allSelected) {
                addRailBtn(root, ime, d, 3, cBlue, "Всё", true, dragHelper, v -> {
                    performContextAction(ime, android.R.id.selectAll);
                });
            }
            if (verticalRailExpanded) {
                addRailBtn(root, ime, d, 1, cBlue, "Вырез.", true, dragHelper, v -> {
                    String cutSrc = currentSelectedText;
                    if (performContextAction(ime, android.R.id.cut)) {
                        undoOriginalText = cutSrc;
                        undoReplacedText = "";
                        undoAvailable = true;
                        redoAvailable = false;
                        externalRailUndoActive = false;
                        externalRailRedoAvailable = false;
                        verticalRailExpanded = false;
                        removeStatusPillOnly();
                        MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                        MAIN.postDelayed(HIDE_UNDO_RUNNABLE, UNDO_TTL_MS);
                        ensureVerticalRailAttached(ime, RAIL_UNDO);
                    }
                });
                addRailBtn(root, ime, d, 5, cRose, "Правка", true, dragHelper, v -> {
                    String src = currentSelectedText;
                    if (src != null && !src.trim().isEmpty()) {
                        applyCorrectionToSelection(ime, ReikoTextCorrector.MODE_FIX);
                    }
                });
            }
            addRailBtn(root, ime, d, verticalRailExpanded ? 11 : 4, cMuted, verticalRailExpanded ? "Свер." : "Ещё", true, dragHelper, v -> {
                verticalRailExpanded = !verticalRailExpanded;
                ensureVerticalRailAttached(ime, RAIL_SELECTION);
            });
        } else if (state == RAIL_UNDO) {
            addRailBtn(root, ime, d, 6, cAmber, "Вернуть", true, dragHelper, v -> {
                performRailUndo(ime);
            });
            if (verticalRailExpanded) {
                addRailBtn(root, ime, d, 7, cAmber, "Повтор", (externalRailUndoActive ? externalRailRedoAvailable : redoAvailable), dragHelper, v -> {
                    performRailRedo(ime);
                });
                addRailBtn(root, ime, d, 4, cBlue, "Встав.", true, dragHelper, v -> {
                    performContextAction(ime, android.R.id.paste);
                    removeVerticalRailOnly();
                });
            }
            addRailBtn(root, ime, d, verticalRailExpanded ? 11 : 4, cMuted, verticalRailExpanded ? "Свер." : "Ещё", true, dragHelper, v -> {
                verticalRailExpanded = !verticalRailExpanded;
                ensureVerticalRailAttached(ime, RAIL_UNDO);
            });
        } else if (state == RAIL_AI_REVIEW) {
            addRailBtn(root, ime, d, 8, cMint, "Принять", true, dragHelper, v -> {
                undoOriginalText = reviewOriginalText;
                undoReplacedText = reviewProposedText;
                reviewOriginalText = null;
                reviewProposedText = null;
                undoAvailable = true;
                redoAvailable = false;
                MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                MAIN.postDelayed(HIDE_UNDO_RUNNABLE, UNDO_TTL_MS);
                try { ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_DONE); } catch (Throwable ignored) {}
                removeStatusPillOnly();
                removeVerticalRailOnly();
            });
            addRailBtn(root, ime, d, 9, cCoral, "Отмена", true, dragHelper, v -> {
                llmRequestSeq++;
                performRailRevert(ime, true);
            });
            addRailBtn(root, ime, d, 10, cCoral, "Откат", true, dragHelper, v -> {
                performRailRevert(ime, false);
            });
        }

        root.measure(
                View.MeasureSpec.makeMeasureSpec(railW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        final int railH = root.getMeasuredHeight();
        final int minX = Math.round(6f * d);
        final int maxX = Math.max(minX, screenW - railW - Math.round(18f * d));
        final int minTop = Math.round(56f * d);
        int[] micScreen = resolveMicAnchorOnScreen(ime, decor, -1f, -1f);
        final int maxTop = Math.max(minTop, micScreen[2] - Math.round(6f * d) - railH);

        float savedXPct = GboardVoiceSelectorSettings.getAiRailPosXPct(ime);
        final int startPosX = savedXPct < 0f
                ? maxX
                : Math.max(minX, Math.min(maxX, Math.round(screenW * savedXPct)));
        int rawTop = Math.round(screenH * GboardVoiceSelectorSettings.getAiRailPosYPct(ime));
        final int startPosY = Math.max(minTop, Math.min(maxTop, rawTop));

        boundsHolder[0] = minX;
        boundsHolder[1] = maxX;
        boundsHolder[2] = minTop;
        boundsHolder[3] = maxTop;
        boundsHolder[4] = screenW;
        boundsHolder[5] = screenH;

        final PopupWindow pw = new PopupWindow(root, railW, railH, false);
        configurePanelPopup(pw, true, false);
        try { pw.setElevation(6f * d); } catch (Throwable ignored) {}
        pwHolder[0] = pw;

        try {
            if (verticalRailPopup != null) verticalRailPopup.dismiss();
        } catch (Throwable ignored) {}
        verticalRailPopup = pw;
        try {
            pw.showAtLocation(decor, Gravity.TOP | Gravity.START, startPosX, startPosY);
        } catch (Throwable ignored) {}
    }

    private static void addRailBtn(LinearLayout root, Context ctx, float d,
            int iconType, int ringColor, String label, boolean enabled,
            View.OnTouchListener dragHelper, View.OnClickListener l) {
        LinearLayout slot = new LinearLayout(ctx);
        slot.setOrientation(LinearLayout.VERTICAL);
        slot.setGravity(Gravity.CENTER_HORIZONTAL);
        slot.setAlpha(enabled ? 1f : 0.35f);
        slot.setEnabled(enabled);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Math.round(40f * d), ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = Math.round(5f * d);

        FrameLayout circle = new FrameLayout(ctx);
        GradientDrawable cBg = new GradientDrawable();
        cBg.setShape(GradientDrawable.OVAL);
        cBg.setColor((ringColor & 0x00FFFFFF) | 0x16000000);
        cBg.setStroke(Math.max(1, Math.round(1.1f * d)), ringColor);
        circle.setBackground(cBg);
        int cSz = Math.round(32f * d);
        View icon = new RailVectorIconView(ctx, iconType, ringColor);
        FrameLayout.LayoutParams icLp = new FrameLayout.LayoutParams(Math.round(17f * d), Math.round(17f * d), Gravity.CENTER);
        circle.addView(icon, icLp);
        slot.addView(circle, new LinearLayout.LayoutParams(cSz, cSz));

        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(0xFFDDE1E8);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.2f);
        tv.setSingleLine(true);
        tv.setIncludeFontPadding(false);
        tv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Math.round(2f * d);
        slot.addView(tv, tlp);

        if (dragHelper != null) slot.setOnTouchListener(dragHelper);
        if (enabled && l != null) {
            slot.setOnClickListener(v -> {
                try { ReikoVoicePillOverlay.haptic(ctx, ReikoVoicePillOverlay.HAPTIC_START); } catch (Throwable ignored) {}
                try { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING); } catch (Throwable ignored) {}
                l.onClick(v);
            });
        }
        root.addView(slot, slp);
    }

    private static void performRailUndo(InputMethodService ime) {
        if (externalRailUndoActive) {
            ReikoBackspace2dController.performUndoFromRail(ime);
            return;
        }
        if (undoOriginalText != null && undoReplacedText != null) {
            InputConnection ic = ime.getCurrentInputConnection();
            if (ic != null) {
                CharSequence before = ic.getTextBeforeCursor(Math.max(1, undoReplacedText.length() + 4), 0);
                if (undoReplacedText.isEmpty() || (before != null && before.toString().endsWith(undoReplacedText))) {
                    ic.beginBatchEdit();
                    try {
                        if (!undoReplacedText.isEmpty()) ic.deleteSurroundingText(undoReplacedText.length(), 0);
                        ic.commitText(undoOriginalText, 1);
                    } finally {
                        ic.endBatchEdit();
                    }
                    redoOriginalText = undoOriginalText;
                    redoReplacedText = undoReplacedText;
                    redoAvailable = true;
                    MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                    MAIN.postDelayed(HIDE_UNDO_RUNNABLE, UNDO_TTL_MS);
                    ensureVerticalRailAttached(ime, RAIL_UNDO);
                    return;
                }
            }
        }
        performContextAction(ime, android.R.id.undo);
    }

    private static void performRailRedo(InputMethodService ime) {
        if (externalRailUndoActive) {
            ReikoBackspace2dController.performRedoFromRail(ime);
            return;
        }
        if (redoAvailable && redoOriginalText != null && redoReplacedText != null) {
            InputConnection ic = ime.getCurrentInputConnection();
            if (ic != null) {
                CharSequence before = ic.getTextBeforeCursor(Math.max(1, redoOriginalText.length() + 4), 0);
                if (before != null && before.toString().endsWith(redoOriginalText)) {
                    ic.beginBatchEdit();
                    try {
                        ic.deleteSurroundingText(redoOriginalText.length(), 0);
                        if (!redoReplacedText.isEmpty()) ic.commitText(redoReplacedText, 1);
                    } finally {
                        ic.endBatchEdit();
                    }
                    redoAvailable = false;
                    MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                    MAIN.postDelayed(HIDE_UNDO_RUNNABLE, UNDO_TTL_MS);
                    ensureVerticalRailAttached(ime, RAIL_UNDO);
                    return;
                }
            }
        }
        performContextAction(ime, android.R.id.redo);
    }

    private static void performRailRevert(InputMethodService ime, boolean backToSelection) {
        String orig = reviewOriginalText;
        String prop = reviewProposedText;
        reviewOriginalText = null;
        reviewProposedText = null;
        if (orig != null && prop != null) {
            InputConnection ic = ime.getCurrentInputConnection();
            if (ic != null) {
                CharSequence sel = ic.getSelectedText(0);
                CharSequence before = ic.getTextBeforeCursor(Math.max(1, prop.length() + 4), 0);
                ic.beginBatchEdit();
                try {
                    if (sel != null && sel.toString().equals(prop)) {
                        ic.commitText(orig, 1);
                    } else if (before != null && before.toString().endsWith(prop)) {
                        ic.deleteSurroundingText(prop.length(), 0);
                        ic.commitText(orig, 1);
                    }
                } finally {
                    ic.endBatchEdit();
                }
                redoOriginalText = orig;
                redoReplacedText = prop;
                redoAvailable = true;
                currentSelectedText = orig;
            }
        }
        if (backToSelection) {
            ensureVerticalRailAttached(ime, RAIL_SELECTION);
        } else {
            ensureVerticalRailAttached(ime, RAIL_UNDO);
        }
    }

    // Canvas/Path vector icons (zero emoji dependency): 1=cut,2=copy,3=all,4=paste,5=ai,6=undo,7=redo,8=accept,9=cancel,10=revert,11=lock
    public static final class RailVectorIconView extends View {
        private final int type;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        RailVectorIconView(Context ctx, int type, int color) {
            super(ctx);
            this.type = type;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }
        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float s = Math.min(w, h) / 24f;
            paint.setStrokeWidth(Math.max(1.4f, 1.9f * s));
            path.reset();
            switch (type) {
                case 1: // Cut (scissors)
                    canvas.drawCircle(7f * s, 17f * s, 2.5f * s, paint);
                    canvas.drawCircle(17f * s, 17f * s, 2.5f * s, paint);
                    canvas.drawLine(8.8f * s, 15.2f * s, 16.5f * s, 6f * s, paint);
                    canvas.drawLine(15.2f * s, 15.2f * s, 7.5f * s, 6f * s, paint);
                    break;
                case 2: // Copy
                    canvas.drawRoundRect(9f * s, 9f * s, 19f * s, 20f * s, 2f * s, 2f * s, paint);
                    path.moveTo(15f * s, 9f * s); path.lineTo(15f * s, 6f * s);
                    path.lineTo(5f * s, 6f * s); path.lineTo(5f * s, 16f * s);
                    path.lineTo(9f * s, 16f * s);
                    canvas.drawPath(path, paint);
                    break;
                case 3: // Select All
                    canvas.drawRoundRect(5f * s, 5f * s, 19f * s, 19f * s, 2f * s, 2f * s, paint);
                    canvas.drawLine(8.5f * s, 9.5f * s, 15.5f * s, 9.5f * s, paint);
                    canvas.drawLine(8.5f * s, 12.5f * s, 15.5f * s, 12.5f * s, paint);
                    canvas.drawLine(8.5f * s, 15.5f * s, 13f * s, 15.5f * s, paint);
                    break;
                case 4: // Paste
                    canvas.drawRoundRect(6f * s, 6.5f * s, 18f * s, 20f * s, 2f * s, 2f * s, paint);
                    canvas.drawRoundRect(9f * s, 3.5f * s, 15f * s, 7.5f * s, 1.2f * s, 1.2f * s, paint);
                    break;
                case 5: // AI Sparkle
                    path.moveTo(12f * s, 4f * s); path.quadTo(12f * s, 12f * s, 20f * s, 12f * s);
                    path.quadTo(12f * s, 12f * s, 12f * s, 20f * s);
                    path.quadTo(12f * s, 12f * s, 4f * s, 12f * s);
                    path.quadTo(12f * s, 12f * s, 12f * s, 4f * s);
                    canvas.drawPath(path, paint);
                    break;
                case 6: // Undo
                    path.moveTo(8f * s, 9f * s); path.lineTo(4f * s, 12.5f * s); path.lineTo(8f * s, 16f * s);
                    path.moveTo(4f * s, 12.5f * s); path.lineTo(15f * s, 12.5f * s);
                    path.cubicTo(19f * s, 12.5f * s, 19f * s, 18f * s, 15f * s, 18f * s);
                    canvas.drawPath(path, paint);
                    break;
                case 7: // Redo
                    path.moveTo(16f * s, 9f * s); path.lineTo(20f * s, 12.5f * s); path.lineTo(16f * s, 16f * s);
                    path.moveTo(20f * s, 12.5f * s); path.lineTo(9f * s, 12.5f * s);
                    path.cubicTo(5f * s, 12.5f * s, 5f * s, 18f * s, 9f * s, 18f * s);
                    canvas.drawPath(path, paint);
                    break;
                case 8: // Accept (check)
                    path.moveTo(5f * s, 12.5f * s); path.lineTo(10f * s, 17.5f * s); path.lineTo(19f * s, 7f * s);
                    canvas.drawPath(path, paint);
                    break;
                case 9: // Cancel (X)
                    canvas.drawLine(7f * s, 7f * s, 17f * s, 17f * s, paint);
                    canvas.drawLine(17f * s, 7f * s, 7f * s, 17f * s, paint);
                    break;
                case 10: // Revert
                    path.moveTo(6f * s, 8f * s); path.lineTo(6f * s, 13f * s); path.lineTo(11f * s, 13f * s);
                    path.moveTo(6f * s, 13f * s);
                    path.cubicTo(9f * s, 5f * s, 19f * s, 6f * s, 19f * s, 14f * s);
                    path.cubicTo(19f * s, 18f * s, 15f * s, 20f * s, 11f * s, 19f * s);
                    canvas.drawPath(path, paint);
                    break;
                case 11: // Mini lock
                    canvas.drawRoundRect(6f * s, 11f * s, 18f * s, 20f * s, 2f * s, 2f * s, paint);
                    path.moveTo(8.5f * s, 11f * s);
                    path.cubicTo(8.5f * s, 5f * s, 15.5f * s, 5f * s, 15.5f * s, 11f * s);
                    canvas.drawPath(path, paint);
                    break;
            }
        }
    }
}
