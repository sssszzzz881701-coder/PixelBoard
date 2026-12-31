package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputConnection;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

import org.json.JSONObject;

/**
 * 29.55: 2D Backspace swipe-delete controller (left by words + up by lines).
 * Leaves native Backspace tap and long-press repeat 100% untouched;
 * engages only once the finger moves >= 14 dp left or up from the Backspace key.
 */
public final class ReikoBackspace2dController {
    public static final String PREF_BS2D_ENABLED = "pref_reiko_bs2d_enabled";
    public static final String PREF_BS2D_STEP = "pref_reiko_bs2d_step";

    public static final String STEP_FINE = "fine";
    public static final String STEP_MEDIUM = "medium";
    public static final String STEP_FAST = "fast";

    private static final float ACTIVATE_DP = 14f;
    private static final float ABORT_OTHER_DIR_DP = 18f;
    private static final float CANCEL_ZONE_DP = 10f;
    private static final long UNDO_PILL_TTL_MS = 4500L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile boolean tracking = false;
    private static volatile boolean gestureActive = false;
    private static int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private static float downX = 0f;
    private static float downY = 0f;
    private static int currentWordSteps = 0;
    private static int currentLineSteps = 0;
    private static boolean everSelected = false;

    private static PopupWindow undoPopup;
    private static String pendingUndoText;
    private static final Runnable HIDE_UNDO_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            hideUndoPopup();
        }
    };

    private ReikoBackspace2dController() {}

    public static boolean isEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        return prefs == null || prefs.getBoolean(PREF_BS2D_ENABLED, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) prefs.edit().putBoolean(PREF_BS2D_ENABLED, enabled).apply();
    }

    public static String getStepPreset(Context context) {
        if (context == null) return STEP_MEDIUM;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        String v = prefs != null ? prefs.getString(PREF_BS2D_STEP, STEP_MEDIUM) : STEP_MEDIUM;
        if (STEP_FINE.equals(v) || STEP_FAST.equals(v)) return v;
        return STEP_MEDIUM;
    }

    public static void setStepPreset(Context context, String preset) {
        if (context == null) return;
        String norm = (STEP_FINE.equals(preset) || STEP_FAST.equals(preset)) ? preset : STEP_MEDIUM;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) prefs.edit().putString(PREF_BS2D_STEP, norm).apply();
    }

    public static String describeStepPreset(String preset) {
        if (STEP_FINE.equals(preset)) return "Мелкий (точный)";
        if (STEP_FAST.equals(preset)) return "Крупный (быстрый)";
        return "Средний";
    }

    public static boolean isActive() {
        return gestureActive;
    }

    public static void onWindowHidden() {
        resetGestureState();
        hideUndoPopup();
    }

    public static boolean onTouchEvent(
            InputMethodService ime,
            View decor,
            Window.Callback delegate,
            MotionEvent event) {
        if (ime == null || decor == null || delegate == null || event == null) return false;
        if (!isEnabled(ime) || ReikoVoiceRouter.isGovorunListening()) {
            if (gestureActive) resetGestureState();
            return false;
        }

        final int action = event.getActionMasked();
        final float density = Math.max(1f, ime.getResources().getDisplayMetrics().density);

        if (action == MotionEvent.ACTION_DOWN) {
            // Any new typing hides the temporary undo pill if touch is outside it
            if (undoPopup != null && undoPopup.isShowing()) {
                hideUndoPopup();
            }
            resetGestureState();
            if (event.getPointerCount() == 1 && isTouchOnBackspace(decor, event.getX(), event.getY())) {
                tracking = true;
                gestureActive = false;
                activePointerId = event.getPointerId(0);
                downX = event.getX();
                downY = event.getY();
                currentWordSteps = 0;
                currentLineSteps = 0;
                everSelected = false;
            }
            // Never swallow ACTION_DOWN so native tap and long-press Backspace remain intact
            return false;
        }

        if (!tracking) return false;

        if (event.getPointerCount() > 1) {
            if (gestureActive) {
                clearSelectionQuietly(ime.getCurrentInputConnection());
                resetGestureState();
                return true;
            }
            resetGestureState();
            return false;
        }

        int idx = event.findPointerIndex(activePointerId);
        if (idx < 0) idx = 0;
        float x = event.getX(idx);
        float y = event.getY(idx);
        float dxDp = (x - downX) / density;
        float dyDp = (y - downY) / density;

        if (action == MotionEvent.ACTION_MOVE) {
            if (!gestureActive) {
                if (dxDp <= -ACTIVATE_DP || dyDp <= -ACTIVATE_DP) {
                    gestureActive = true;
                    // Cancel Gboard's own key press / repeat / horizontal delete
                    MotionEvent cancelEv = MotionEvent.obtain(event);
                    cancelEv.setAction(MotionEvent.ACTION_CANCEL);
                    try {
                        delegate.dispatchTouchEvent(cancelEv);
                    } finally {
                        cancelEv.recycle();
                    }
                    InputConnection ic = ime.getCurrentInputConnection();
                    if (ic != null) {
                        try { ic.finishComposingText(); } catch (Throwable ignored) {}
                    }
                    ReikoAiFloatingOverlay.onSelectionCleared();
                    try {
                        ReikoVoiceLogger.logEvent(ime, "BS2D", "bs2d_start",
                                new JSONObject().put("preset", getStepPreset(ime)));
                    } catch (Throwable ignored) {}
                } else if (dxDp > ABORT_OTHER_DIR_DP || dyDp > ABORT_OTHER_DIR_DP) {
                    resetGestureState();
                    return false;
                } else {
                    return false;
                }
            }

            // Active 2D selection update
            String preset = getStepPreset(ime);
            float stepX = STEP_FINE.equals(preset) ? 20f : (STEP_FAST.equals(preset) ? 38f : 28f);
            float stepY = STEP_FINE.equals(preset) ? 26f : (STEP_FAST.equals(preset) ? 44f : 34f);

            int targetWord = dxDp <= -ACTIVATE_DP ? (1 + (int) ((-dxDp - ACTIVATE_DP) / stepX)) : 0;
            int targetLine = dyDp <= -ACTIVATE_DP ? (1 + (int) ((-dyDp - ACTIVATE_DP) / stepY)) : 0;
            if (targetWord > 40) targetWord = 40;
            if (targetLine > 25) targetLine = 25;

            InputConnection ic = ime.getCurrentInputConnection();
            if (ic != null) {
                applySteps(ime, decor, ic, targetWord, targetLine, dxDp, dyDp);
            }
            return true;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (!gestureActive) {
                resetGestureState();
                return false;
            }
            InputConnection ic = ime.getCurrentInputConnection();
            boolean inCancelZone = (action == MotionEvent.ACTION_CANCEL)
                    || (currentWordSteps == 0 && currentLineSteps == 0 && dxDp > -CANCEL_ZONE_DP && dyDp > -CANCEL_ZONE_DP);

            if (ic != null) {
                if (inCancelZone) {
                    clearSelectionQuietly(ic);
                    try {
                        ReikoVoiceLogger.logEvent(ime, "BS2D", "bs2d_cancel",
                                new JSONObject().put("reason", action == MotionEvent.ACTION_CANCEL ? "cancel" : "return_zone"));
                    } catch (Throwable ignored) {}
                } else {
                    CharSequence sel = null;
                    try { sel = ic.getSelectedText(0); } catch (Throwable ignored) {}
                    if (sel != null && sel.length() > 0) {
                        final String deleted = sel.toString();
                        try {
                            ic.commitText("", 1);
                            ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_STOP);
                            showUndoPill(ime, decor, deleted);
                            ReikoVoiceLogger.logEvent(ime, "BS2D", "bs2d_delete",
                                    new JSONObject()
                                            .put("len", deleted.length())
                                            .put("words", currentWordSteps)
                                            .put("lines", currentLineSteps));
                        } catch (Throwable ignored) {}
                    }
                }
            }
            resetGestureState();
            return true;
        }

        return gestureActive;
    }

    private static void applySteps(
            InputMethodService ime,
            View decor,
            InputConnection ic,
            int targetWord,
            int targetLine,
            float dxDp,
            float dyDp) {
        // 1. Vertical lines first (up expands, down shrinks)
        while (currentLineSteps < targetLine) {
            sendMetaKey(ic, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_SHIFT_ON);
            currentLineSteps++;
            everSelected = true;
            hapticLine(ime, decor);
        }
        while (currentLineSteps > targetLine && currentLineSteps > 0) {
            sendMetaKey(ic, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON);
            currentLineSteps--;
            hapticWord(decor);
        }

        // 2. Horizontal words (left expands, right shrinks)
        while (currentWordSteps < targetWord) {
            sendMetaKey(ic, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.META_SHIFT_ON | KeyEvent.META_CTRL_ON);
            currentWordSteps++;
            everSelected = true;
            hapticWord(decor);
        }
        while (currentWordSteps > targetWord && currentWordSteps > 0) {
            sendMetaKey(ic, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.META_SHIFT_ON | KeyEvent.META_CTRL_ON);
            currentWordSteps--;
            hapticWord(decor);
        }

        // 3. If returned all the way back to Backspace, cleanly collapse any leftover selection
        if (everSelected && currentWordSteps == 0 && currentLineSteps == 0
                && dxDp > -CANCEL_ZONE_DP && dyDp > -CANCEL_ZONE_DP) {
            clearSelectionQuietly(ic);
            everSelected = false;
        }
    }

    private static void sendMetaKey(InputConnection ic, int keyCode, int metaState) {
        if (ic == null) return;
        long now = SystemClock.uptimeMillis();
        try {
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState));
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState));
        } catch (Throwable ignored) {}
    }

    private static void clearSelectionQuietly(InputConnection ic) {
        if (ic == null) return;
        try {
            CharSequence sel = ic.getSelectedText(0);
            if (sel != null && sel.length() > 0) {
                long now = SystemClock.uptimeMillis();
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0, 0));
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT, 0, 0));
            }
        } catch (Throwable ignored) {}
    }

    private static void hapticWord(View decor) {
        try {
            if (decor != null) {
                int flag = Build.VERSION.SDK_INT >= 27
                        ? HapticFeedbackConstants.TEXT_HANDLE_MOVE
                        : HapticFeedbackConstants.KEYBOARD_TAP;
                decor.performHapticFeedback(flag, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            }
        } catch (Throwable ignored) {}
    }

    private static void hapticLine(InputMethodService ime, View decor) {
        try {
            ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_START);
        } catch (Throwable t) {
            hapticWord(decor);
        }
    }

    private static void resetGestureState() {
        tracking = false;
        gestureActive = false;
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        currentWordSteps = 0;
        currentLineSteps = 0;
        everSelected = false;
    }

    private static boolean isTouchOnBackspace(View decor, float x, float y) {
        if (decor == null || decor.getWidth() <= 0 || decor.getHeight() <= 0) return false;
        View inputArea = decor.findViewById(android.R.id.inputArea);
        if (inputArea == null || !inputArea.isShown() || inputArea.getHeight() <= 0) return false;
        int[] dLoc = new int[2];
        decor.getLocationInWindow(dLoc);
        return matchBackspaceView(inputArea, dLoc, x, y);
    }

    private static boolean matchBackspaceView(View root, int[] dLoc, float x, float y) {
        if (root == null || !root.isShown() || root.getWidth() <= 0 || root.getHeight() <= 0) return false;
        int[] loc = new int[2];
        root.getLocationInWindow(loc);
        float left = loc[0] - dLoc[0];
        float top = loc[1] - dLoc[1];
        if (x < left || x > left + root.getWidth() || y < top || y > top + root.getHeight()) {
            return false;
        }
        int id = root.getId();
        if (id != View.NO_ID) {
            try {
                String name = root.getResources().getResourceEntryName(id);
                if (name != null) {
                    String lower = name.toLowerCase();
                    if (!lower.contains("clipboard")
                            && (lower.equals("key_pos_del")
                            || lower.equals("key_pos_delete")
                            || lower.equals("key_pos_backspace")
                            || lower.endsWith("_del")
                            || lower.contains("backspace"))) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {}
        }
        CharSequence desc = root.getContentDescription();
        if (desc != null) {
            String s = desc.toString().toLowerCase().trim();
            if (s.equals("delete") || s.equals("backspace")
                    || s.equals("удалить") || s.equals("стереть")
                    || s.equals("удалить символ") || s.equals("стереть символ")) {
                return true;
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                if (matchBackspaceView(vg.getChildAt(i), dLoc, x, y)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void showUndoPill(final InputMethodService ime, final View decor, final String deleted) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                hideUndoPopup();
                if (ime == null || decor == null || !decor.isAttachedToWindow() || decor.getWindowToken() == null) {
                    return;
                }
                pendingUndoText = deleted;
                float d = Math.max(1f, ime.getResources().getDisplayMetrics().density);
                TextView tv = new TextView(ime);
                tv.setText("↩ Вернуть (" + deleted.length() + ")");
                tv.setTextColor(0xFFF6EEFC);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                tv.setGravity(Gravity.CENTER);
                int padH = Math.round(14f * d);
                int padV = Math.round(8f * d);
                tv.setPadding(padH, padV, padH, padV);

                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xEE1A1526);
                bg.setCornerRadius(20f * d);
                bg.setStroke(Math.max(1, Math.round(1.2f * d)), 0x99D48CE8);
                tv.setBackground(bg);

                tv.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String restore = pendingUndoText;
                        hideUndoPopup();
                        if (restore != null && !restore.isEmpty()) {
                            InputConnection ic = GboardTrackpadRuntime.getCurrentInputConnection();
                            if (ic != null) {
                                try {
                                    ic.commitText(restore, 1);
                                    ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_START);
                                    ReikoVoiceLogger.logEvent(ime, "BS2D", "bs2d_undo",
                                            new JSONObject().put("len", restore.length()));
                                } catch (Throwable ignored) {}
                            }
                        }
                    }
                });

                tv.measure(
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                int w = tv.getMeasuredWidth();
                int h = tv.getMeasuredHeight();

                PopupWindow popup = new PopupWindow(tv, w, h, false);
                popup.setTouchable(true);
                popup.setOutsideTouchable(false);
                popup.setClippingEnabled(false);
                try {
                    popup.setWindowLayoutType(WindowManager.LayoutParams.TYPE_APPLICATION_PANEL);
                } catch (Throwable ignored) {}

                int[] dLoc = new int[2];
                decor.getLocationInWindow(dLoc);
                int leftPx = Math.max(Math.round(12f * d), decor.getWidth() - w - Math.round(16f * d));
                int topPx = Math.max(Math.round(8f * d), dLoc[1] - h - Math.round(12f * d));
                try {
                    popup.showAtLocation(decor, Gravity.TOP | Gravity.START, leftPx, topPx);
                    undoPopup = popup;
                    MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                    MAIN.postDelayed(HIDE_UNDO_RUNNABLE, UNDO_PILL_TTL_MS);
                } catch (Throwable ignored) {
                    pendingUndoText = null;
                }
            }
        });
    }

    private static void hideUndoPopup() {
        MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
        pendingUndoText = null;
        if (undoPopup != null) {
            try {
                if (undoPopup.isShowing()) undoPopup.dismiss();
            } catch (Throwable ignored) {}
            undoPopup = null;
        }
    }
}
