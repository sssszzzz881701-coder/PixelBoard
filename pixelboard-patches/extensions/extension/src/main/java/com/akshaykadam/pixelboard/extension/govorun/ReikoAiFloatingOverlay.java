package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Color;
import android.graphics.Paint;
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
    private static final long UNDO_TTL_MS = 12000L;

    private static ViewGroup currentHost;

    // PopupWindow-backed floating cluster (↺ + circular И✨) & 4-mode menu
    private static PopupWindow aiClusterPopup;
    private static LinearLayout aiCluster;
    private static FrameLayout undoBtn;
    private static FrameLayout aiBtn;
    private static PopupWindow aiMenuPopup;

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
            if (currentSelectedText == null || currentSelectedText.isEmpty()) {
                removeClusterAndMenu();
            }
        }
    };

    private ReikoAiFloatingOverlay() {}

    public static boolean isTouchInsideOverlay(View decor, MotionEvent event) {
        // aiCluster & aiMenu live in their own PopupWindows and receive touches directly.
        return false;
    }

    public static void showSelectionBadge(final InputMethodService ime, final String selectedText) {
        if (ime == null || selectedText == null || selectedText.trim().isEmpty()) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (ReikoVoiceRouter.isGovorunListening()) return;
                currentSelectedText = selectedText;
                ensureClusterAttached(ime, true, undoAvailable);
            }
        });
    }

    public static void showUndoAfterVoiceImprove(
            final InputMethodService ime, final String rawText, final String improvedText) {
        if (ime == null || rawText == null || improvedText == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                undoOriginalText = rawText;
                undoReplacedText = improvedText;
                undoAvailable = true;
                MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                MAIN.postDelayed(HIDE_UNDO_RUNNABLE, UNDO_TTL_MS);
                ensureClusterAttached(ime, true, true);
            }
        });
    }

    public static void onSelectionCleared() {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                currentSelectedText = null;
                removeMenuOnly();
                if (!undoAvailable) {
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
                currentSelectedText = null;
                undoAvailable = false;
                undoOriginalText = null;
                undoReplacedText = null;
                removeClusterAndMenu();
                removeGestureOverlaysInternal();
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
                    } catch (Throwable ignored) {}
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
                    swipeUpLabel.setText(armed ? "Отпустите ✦" : "Вверх — И✦");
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

        int aiSz = Math.round(40f * d);
        int undoSz = Math.round(36f * d);
        int gapPx = Math.round(6f * d);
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
            undoTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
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
            aiTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            aiTxt.setTypeface(Typeface.DEFAULT_BOLD);
            aiTxt.setShadowLayer(4f * d, 0f, 1f * d, Color.argb(200, 12, 6, 28));
            ai.addView(aiTxt, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ai.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleAiMenu(ime);
                }
            });
            cluster.addView(ai);

            undo.setVisibility(showUndo ? View.VISIBLE : View.GONE);
            ai.setVisibility(showAi ? View.VISIBLE : View.GONE);

            PopupWindow popup = new PopupWindow(cluster, Math.max(aiSz, clusterW), clusterH, false);
            configurePanelPopup(popup, true, false);

            int[] pos = computeClusterScreenPos(ime, decor, showUndo, aiSz, undoSz, gapPx, d);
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
            int[] pos = computeClusterScreenPos(ime, decor, showUndo, aiSz, undoSz, gapPx, d);
            aiClusterPopup.update(pos[0], pos[1], Math.max(aiSz, clusterW), clusterH);
        } catch (Throwable ignored) {}
    }

    private static int[] computeClusterScreenPos(
            InputMethodService ime, ViewGroup decor, boolean hasUndo,
            int aiSz, int undoSz, int gapPx, float d) {
        int[] micScreen = resolveMicAnchorOnScreen(ime, decor, -1f, -1f);
        int undoExtra = hasUndo ? (undoSz + gapPx) : 0;
        int clusterW = aiSz + undoExtra;
        int screenW = ime.getResources().getDisplayMetrics().widthPixels;
        int aiLeft = micScreen[0] - aiSz / 2;
        int clusterLeft = aiLeft - undoExtra;
        clusterLeft = Math.max(Math.round(8f * d), Math.min(clusterLeft, screenW - clusterW - Math.round(8f * d)));
        // 0925-27: Compact И✦ positioned directly above the mic button (~28dp above mic top)
        int topPx = Math.max(Math.round(24f * d), micScreen[2] - aiSz - Math.round(28f * d));
        return new int[] { clusterLeft, topPx };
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
        int pad = Math.round(6f * d);
        menu.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(16f * d);
        bg.setColor(Color.parseColor("#EB1D1433"));
        bg.setStroke(Math.round(1.0f * d), Color.parseColor("#55C4B5FD"));
        menu.setBackground(bg);

        final int[] modes = new int[] {
                ReikoTextCorrector.MODE_FIX,
                ReikoTextCorrector.MODE_STYLE,
                ReikoTextCorrector.MODE_SMOOTH,
                ReikoTextCorrector.MODE_LIGHT
        };
        for (int i = 0; i < modes.length; i++) {
            final int mode = modes[i];
            TextView item = new TextView(ime);
            item.setText(ReikoTextCorrector.getModeLabel(mode));
            item.setTextColor(Color.parseColor("#F5F3FF"));
            item.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            item.setPadding(Math.round(12f * d), Math.round(9f * d), Math.round(12f * d), Math.round(9f * d));
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyCorrectionToSelection(ime, mode);
                }
            });
            menu.addView(item, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        int menuW = Math.round(218f * d);
        int menuEstH = Math.round(170f * d);
        int[] micScreen = resolveMicAnchorOnScreen(ime, decor, -1f, -1f);
        int screenW = ime.getResources().getDisplayMetrics().widthPixels;
        int leftPx = Math.max(Math.round(8f * d),
                Math.min(micScreen[0] - menuW + Math.round(24f * d), screenW - menuW - Math.round(8f * d)));
        int topPx = Math.max(Math.round(24f * d), micScreen[2] - Math.round(76f * d) - menuEstH);

        PopupWindow popup = new PopupWindow(menu, menuW, ViewGroup.LayoutParams.WRAP_CONTENT, false);
        configurePanelPopup(popup, true, true);
        try {
            popup.showAtLocation(decor, Gravity.TOP | Gravity.START, leftPx, topPx);
            aiMenuPopup = popup;
        } catch (Throwable ignored) {}
    }

    private static void applyCorrectionToSelection(InputMethodService ime, int mode) {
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

        String improved = ReikoTextCorrector.correct(src, mode);
        if (improved.isEmpty()) return;
        try {
            ic.commitText(improved, 1);
            ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_DONE);
            ReikoVoiceLogger.log(ime, "AI_FIX", "mode=" + mode + " in=" + src.length() + " out=" + improved.length());
            undoOriginalText = src;
            undoReplacedText = improved;
            undoAvailable = true;
            currentSelectedText = null;
            MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
            MAIN.postDelayed(HIDE_UNDO_RUNNABLE, UNDO_TTL_MS);
            ensureClusterAttached(ime, true, true);
        } catch (Throwable ignored) {}
    }

    private static void performUndo(InputMethodService ime) {
        if (!undoAvailable || undoOriginalText == null || undoReplacedText == null) return;
        InputConnection ic = ime.getCurrentInputConnection();
        if (ic == null) return;
        try {
            boolean restored = false;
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
            if (restored) {
                ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_STOP);
                ReikoVoiceLogger.log(ime, "AI_UNDO", "restored len=" + undoOriginalText.length());
            }
        } catch (Throwable ignored) {}
        MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
        undoAvailable = false;
        undoOriginalText = null;
        undoReplacedText = null;
        if (undoBtn != null) {
            undoBtn.setVisibility(View.GONE);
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

    private static void removeClusterAndMenu() {
        removeMenuOnly();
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
                                    Color.argb(210, 42, 34, 68),
                                    Color.argb(165, 42, 34, 68),
                                    Color.argb(0, 42, 34, 68)
                            },
                            new float[] { 0f, 0.72f, 1f },
                            Shader.TileMode.CLAMP));
                    corePaint.setShader(null);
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
                    corePaint.setShader(new LinearGradient(
                            cx - r * 0.75f, cy - r * 0.75f,
                            cx + r * 0.75f, cy + r * 0.75f,
                            new int[] {
                                    Color.argb(alphaCore, 66, 133, 244),   // Gemini Blue #4285F4
                                    Color.argb(alphaCore, 155, 114, 203),  // Gemini Purple #9B72CB
                                    Color.argb(alphaCore, 217, 101, 112)   // Gemini Coral #D96570
                            },
                            new float[] { 0f, 0.52f, 1f },
                            Shader.TileMode.CLAMP));
                }
            }
            canvas.drawCircle(cx, cy, r, glowPaint);
            if (!subtle) {
                canvas.drawCircle(cx, cy, r * 0.84f, corePaint);
            }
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
}
