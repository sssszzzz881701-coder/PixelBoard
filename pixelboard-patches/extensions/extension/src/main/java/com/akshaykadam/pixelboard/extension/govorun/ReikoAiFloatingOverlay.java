package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Floating AI button (И✨) directly ABOVE the toolbar mic, 1-tap Undo (↺), compact 4-mode menu,
 * and dictation gesture overlays (swipe-left red × cancel & swipe-up И✨ improve).
 * Attached inside the IME Window decorView (zero extra permissions).
 */
public final class ReikoAiFloatingOverlay {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String TAG_AI_CLUSTER = "reiko_ai_cluster_0925_23";
    private static final String TAG_AI_MENU = "reiko_ai_menu_0925_23";
    private static final String TAG_SWIPE_LEFT = "reiko_swipe_left_cancel_0925_23";
    private static final String TAG_SWIPE_UP = "reiko_swipe_up_ai_0925_23";
    private static final long UNDO_TTL_MS = 12000L;

    private static ViewGroup currentHost;
    private static LinearLayout aiCluster;
    private static TextView undoBtn;
    private static TextView aiBtn;
    private static LinearLayout aiMenu;

    private static LinearLayout swipeLeftBar;
    private static TextView swipeLeftX;
    private static TextView swipeLeftHint;

    private static LinearLayout swipeUpTarget;
    private static TextView swipeUpCircle;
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
        if (decor == null || event == null) return false;
        return hitTest(decor, aiCluster, event) || hitTest(decor, aiMenu, event);
    }

    private static boolean hitTest(View decor, View target, MotionEvent event) {
        if (target == null || !target.isShown() || target.getWidth() <= 0 || target.getHeight() <= 0) {
            return false;
        }
        int[] dLoc = new int[2];
        int[] tLoc = new int[2];
        decor.getLocationInWindow(dLoc);
        target.getLocationInWindow(tLoc);
        float left = tLoc[0] - dLoc[0];
        float top = tLoc[1] - dLoc[1];
        float x = event.getX();
        float y = event.getY();
        return x >= left && x <= left + target.getWidth() && y >= top && y <= top + target.getHeight();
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
                    LinearLayout bar = new LinearLayout(ime);
                    bar.setTag(TAG_SWIPE_LEFT);
                    bar.setOrientation(LinearLayout.HORIZONTAL);
                    bar.setGravity(Gravity.CENTER_VERTICAL);
                    int padH = Math.round(8f * d);
                    int padV = Math.round(5f * d);
                    bar.setPadding(padH, padV, Math.round(14f * d), padV);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setCornerRadius(22f * d);
                    bg.setColor(Color.parseColor("#E8261018"));
                    bg.setStroke(Math.round(1.2f * d), Color.parseColor("#AAEF4444"));
                    bar.setBackground(bg);
                    bar.setElevation(8f * d);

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
                    xBg.setColor(Color.parseColor("#DC2626"));
                    xCircle.setBackground(xBg);
                    bar.addView(xCircle);

                    TextView hint = new TextView(ime);
                    LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    hLp.leftMargin = Math.round(10f * d);
                    hint.setLayoutParams(hLp);
                    hint.setText("‹ Влево — отмена");
                    hint.setTextColor(Color.parseColor("#FECACA"));
                    hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    hint.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                    bar.addView(hint);

                    int barH = Math.round(42f * d);
                    int[] micAnchor = resolveMicAnchorInDecor(ime, decor, micDownX, micDownY);
                    int topPx = Math.max(Math.round(8f * d), micAnchor[1] - barH / 2);
                    int leftPx = Math.max(Math.round(16f * d), micAnchor[0] - Math.round(210f * d));
                    FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, barH, Gravity.TOP | Gravity.START);
                    flp.leftMargin = leftPx;
                    flp.topMargin = topPx;
                    decor.addView(bar, flp);
                    currentHost = decor;
                    swipeLeftBar = bar;
                    swipeLeftX = xCircle;
                    swipeLeftHint = hint;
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
                    swipeLeftHint.setText(armed ? "Отпустите для отмены" : "‹ Влево — отмена");
                    swipeLeftHint.setTextColor(armed ? Color.WHITE : Color.parseColor("#FECACA"));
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
                if (decor == null) return;
                removeSwipeLeftOnly();
                float d = ime.getResources().getDisplayMetrics().density;
                if (swipeUpTarget == null || swipeUpTarget.getParent() != decor) {
                    removeSwipeUpOnly();
                    LinearLayout box = new LinearLayout(ime);
                    box.setTag(TAG_SWIPE_UP);
                    box.setOrientation(LinearLayout.VERTICAL);
                    box.setGravity(Gravity.CENTER_HORIZONTAL);

                    TextView label = new TextView(ime);
                    label.setText("Улучшить");
                    label.setTextColor(Color.parseColor("#E9D5FF"));
                    label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                    label.setTypeface(Typeface.DEFAULT_BOLD);
                    label.setShadowLayer(4f * d, 0f, 1f * d, Color.argb(200, 10, 6, 20));
                    LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lLp.bottomMargin = Math.round(4f * d);
                    box.addView(label, lLp);

                    TextView circle = new TextView(ime);
                    int wPx = Math.round(52f * d);
                    int hPx = Math.round(40f * d);
                    circle.setLayoutParams(new LinearLayout.LayoutParams(wPx, hPx));
                    circle.setGravity(Gravity.CENTER);
                    circle.setText("И✨");
                    circle.setTextColor(Color.WHITE);
                    circle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                    circle.setTypeface(Typeface.DEFAULT_BOLD);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setCornerRadius(20f * d);
                    bg.setColor(Color.parseColor("#E66D28D9"));
                    bg.setStroke(Math.round(1.5f * d), Color.parseColor("#DDD6FE"));
                    circle.setBackground(bg);
                    circle.setElevation(10f * d);
                    box.addView(circle);

                    int[] micAnchor = resolveMicAnchorInDecor(ime, decor, micDownX, micDownY);
                    int boxW = Math.round(80f * d);
                    int boxH = Math.round(62f * d);
                    int decorW = decor.getWidth();
                    int leftPx = Math.max(Math.round(8f * d),
                            Math.min(micAnchor[0] - boxW / 2, decorW - boxW - Math.round(8f * d)));
                    int topPx = Math.max(Math.round(8f * d), micAnchor[2] - boxH - Math.round(14f * d));
                    FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                            boxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
                    flp.leftMargin = leftPx;
                    flp.topMargin = topPx;
                    decor.addView(box, flp);
                    currentHost = decor;
                    swipeUpTarget = box;
                    swipeUpCircle = circle;
                    swipeUpLabel = label;
                }
                if (swipeUpCircle != null) {
                    float scale = armed ? 1.18f : (0.94f + 0.16f * progress);
                    swipeUpCircle.setScaleX(scale);
                    swipeUpCircle.setScaleY(scale);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setCornerRadius(20f * d);
                    bg.setColor(armed ? Color.parseColor("#F59333EA") : Color.parseColor("#D85B21B6"));
                    bg.setStroke(Math.round((armed ? 2.2f : 1.3f) * d),
                            armed ? Color.WHITE : Color.parseColor("#C4B5FD"));
                    swipeUpCircle.setBackground(bg);
                }
                if (swipeUpLabel != null) {
                    swipeUpLabel.setText(armed ? "Отпустите ✨" : "Вверх — И✨");
                    swipeUpLabel.setTextColor(armed ? Color.WHITE : Color.parseColor("#E9D5FF"));
                }
            }
        });
    }

    private static void ensureClusterAttached(
            final InputMethodService ime, boolean showAi, boolean showUndo) {
        final ViewGroup decor = getDecorView(ime);
        if (decor == null) return;
        final float d = ime.getResources().getDisplayMetrics().density;

        if (aiCluster == null || aiCluster.getParent() != decor) {
            removeClusterAndMenu();
            LinearLayout cluster = new LinearLayout(ime);
            cluster.setTag(TAG_AI_CLUSTER);
            cluster.setOrientation(LinearLayout.HORIZONTAL);
            cluster.setGravity(Gravity.CENTER_VERTICAL);

            TextView undo = new TextView(ime);
            int undoSz = Math.round(34f * d);
            LinearLayout.LayoutParams undoLp = new LinearLayout.LayoutParams(undoSz, undoSz);
            undoLp.rightMargin = Math.round(6f * d);
            undo.setLayoutParams(undoLp);
            undo.setGravity(Gravity.CENTER);
            undo.setText("↺");
            undo.setTextColor(Color.parseColor("#E9D5FF"));
            undo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            undo.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable undoBg = new GradientDrawable();
            undoBg.setShape(GradientDrawable.OVAL);
            undoBg.setColor(Color.parseColor("#E61E1633"));
            undoBg.setStroke(Math.round(1.2f * d), Color.parseColor("#88A855F7"));
            undo.setBackground(undoBg);
            undo.setElevation(8f * d);
            undo.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    performUndo(ime);
                }
            });
            cluster.addView(undo);

            TextView ai = new TextView(ime);
            int aiW = Math.round(44f * d);
            int aiH = Math.round(34f * d);
            ai.setLayoutParams(new LinearLayout.LayoutParams(aiW, aiH));
            ai.setGravity(Gravity.CENTER);
            ai.setText("И✨");
            ai.setTextColor(Color.WHITE);
            ai.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            ai.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable aiBg = new GradientDrawable();
            aiBg.setCornerRadius(17f * d);
            aiBg.setColor(Color.parseColor("#EB6D28D9"));
            aiBg.setStroke(Math.round(1.2f * d), Color.parseColor("#CCDDD6FE"));
            ai.setBackground(aiBg);
            ai.setElevation(8f * d);
            ai.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleAiMenu(ime);
                }
            });
            cluster.addView(ai);

            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.START);
            positionClusterAboveMic(ime, decor, flp, showUndo, d);
            decor.addView(cluster, flp);

            cluster.setAlpha(0f);
            cluster.setTranslationY(6f * d);
            cluster.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(150L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();

            currentHost = decor;
            aiCluster = cluster;
            undoBtn = undo;
            aiBtn = ai;
        }

        if (undoBtn != null) {
            undoBtn.setVisibility(showUndo ? View.VISIBLE : View.GONE);
        }
        if (aiBtn != null) {
            aiBtn.setVisibility(showAi ? View.VISIBLE : View.GONE);
        }
        if (aiCluster != null && aiCluster.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) aiCluster.getLayoutParams();
            positionClusterAboveMic(ime, decor, flp, showUndo, d);
            aiCluster.setLayoutParams(flp);
        }
    }

    private static void positionClusterAboveMic(
            InputMethodService ime, ViewGroup decor, FrameLayout.LayoutParams flp, boolean hasUndo, float d) {
        int[] micAnchor = resolveMicAnchorInDecor(ime, decor, -1f, -1f);
        int aiW = Math.round(44f * d);
        int undoExtra = hasUndo ? Math.round(40f * d) : 0;
        int clusterW = aiW + undoExtra;
        int clusterH = Math.round(34f * d);
        int decorW = decor.getWidth();
        // Align И✨ directly above mic center; undo ↺ sits to the left of И✨
        int aiLeft = micAnchor[0] - aiW / 2;
        int clusterLeft = aiLeft - undoExtra;
        clusterLeft = Math.max(Math.round(8f * d), Math.min(clusterLeft, decorW - clusterW - Math.round(8f * d)));
        int topPx = Math.max(Math.round(8f * d), micAnchor[2] - clusterH - Math.round(8f * d));
        flp.leftMargin = clusterLeft;
        flp.topMargin = topPx;
    }

    private static void toggleAiMenu(final InputMethodService ime) {
        if (aiMenu != null && aiMenu.getParent() != null) {
            removeMenuOnly();
            return;
        }
        final ViewGroup decor = getDecorView(ime);
        if (decor == null) return;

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
        menu.setTag(TAG_AI_MENU);
        menu.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(6f * d);
        menu.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(16f * d);
        bg.setColor(Color.parseColor("#F51A132B"));
        bg.setStroke(Math.round(1.2f * d), Color.parseColor("#99A855F7"));
        menu.setBackground(bg);
        menu.setElevation(12f * d);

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

        int menuW = Math.round(214f * d);
        int menuEstH = Math.round(166f * d);
        int[] micAnchor = resolveMicAnchorInDecor(ime, decor, -1f, -1f);
        int decorW = decor.getWidth();
        int leftPx = Math.max(Math.round(8f * d),
                Math.min(micAnchor[0] - menuW + Math.round(22f * d), decorW - menuW - Math.round(8f * d)));
        int topPx = Math.max(Math.round(8f * d), micAnchor[2] - Math.round(48f * d) - menuEstH);

        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                menuW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        flp.leftMargin = leftPx;
        flp.topMargin = topPx;
        decor.addView(menu, flp);
        aiMenu = menu;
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
            if (aiMenu != null && aiMenu.getParent() instanceof ViewGroup) {
                ((ViewGroup) aiMenu.getParent()).removeView(aiMenu);
            }
        } catch (Throwable ignored) {}
        aiMenu = null;
    }

    private static void removeClusterAndMenu() {
        removeMenuOnly();
        try {
            if (aiCluster != null && aiCluster.getParent() instanceof ViewGroup) {
                ((ViewGroup) aiCluster.getParent()).removeView(aiCluster);
            }
        } catch (Throwable ignored) {}
        if (currentHost != null) {
            removeByTag(currentHost, TAG_AI_CLUSTER);
            removeByTag(currentHost, TAG_AI_MENU);
        }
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
        swipeLeftX = null;
        swipeLeftHint = null;
    }

    private static void removeSwipeUpOnly() {
        try {
            if (swipeUpTarget != null && swipeUpTarget.getParent() instanceof ViewGroup) {
                ((ViewGroup) swipeUpTarget.getParent()).removeView(swipeUpTarget);
            }
        } catch (Throwable ignored) {}
        if (currentHost != null) removeByTag(currentHost, TAG_SWIPE_UP);
        swipeUpTarget = null;
        swipeUpCircle = null;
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
}
