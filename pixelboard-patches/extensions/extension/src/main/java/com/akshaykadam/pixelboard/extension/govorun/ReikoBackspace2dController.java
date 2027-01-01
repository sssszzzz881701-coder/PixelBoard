package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

import org.json.JSONObject;

/**
 * 29.56: Universal 2D Backspace swipe-delete controller (left by words + up by lines).
 * - Primary engine: deterministic InputConnection.setSelection(selStart, anchorPos) over
 *   ExtractedText snapshot (works identically in Jetpack Compose BasicTextField / Gemini,
 *   standard EditText / Notes, and browsers, with 100% symmetric return-down deselection).
 * - Fallback engine: normalized SHIFT/CTRL+DPAD KeyEvents when editor omits ExtractedText.
 * - Undo pill ("↩ Вернуть (N)") docked directly on the keyboard toolbar strip under thumb.
 */
public final class ReikoBackspace2dController {
    public static final String PREF_BS2D_ENABLED = "pref_reiko_bs2d_enabled";
    public static final String PREF_BS2D_STEP = "pref_reiko_bs2d_step";

    public static final String STEP_FINE = "fine";
    public static final String STEP_MEDIUM = "medium";
    public static final String STEP_FAST = "fast";

    private static final float ACTIVATE_DP = 10f;
    private static final float ABORT_OTHER_DIR_DP = 18f;
    private static final long UNDO_PILL_TTL_MS = 6500L;
    private static final int CHARS_PER_VISUAL_LINE = 38;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile boolean tracking = false;
    private static volatile boolean gestureActive = false;
    private static int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private static float downX = 0f;
    private static float downY = 0f;
    private static int currentWordSteps = 0;
    private static int currentLineSteps = 0;
    private static boolean everSelected = false;

    // 29.56: Snapshot state for deterministic InputConnection.setSelection()
    private static boolean useIcSelection = false;
    private static String snapshotText = null;
    private static int anchorPos = -1;
    private static int lastSelStart = -1;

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
                        captureSnapshot(ic);
                    }
                    ReikoAiFloatingOverlay.onSelectionCleared();
                    try {
                        ReikoVoiceLogger.logEvent(ime, "BS2D", "bs2d_start",
                                new JSONObject()
                                        .put("preset", getStepPreset(ime))
                                        .put("mode", useIcSelection ? "ic_sel" : "dp_fallback"));
                    } catch (Throwable ignored) {}
                } else if (dxDp > ABORT_OTHER_DIR_DP || dyDp > ABORT_OTHER_DIR_DP) {
                    resetGestureState();
                    return false;
                } else {
                    return false;
                }
            }

            String preset = getStepPreset(ime);
            float stepX = STEP_FINE.equals(preset) ? 20f : (STEP_FAST.equals(preset) ? 38f : 28f);
            float stepY = STEP_FINE.equals(preset) ? 26f : (STEP_FAST.equals(preset) ? 44f : 34f);

            int targetWord = dxDp <= -ACTIVATE_DP ? (1 + (int) ((-dxDp - ACTIVATE_DP) / stepX)) : 0;
            int targetLine = dyDp <= -ACTIVATE_DP ? (1 + (int) ((-dyDp - ACTIVATE_DP) / stepY)) : 0;
            if (targetWord > 40) targetWord = 40;
            if (targetLine > 25) targetLine = 25;

            InputConnection ic = ime.getCurrentInputConnection();
            if (ic != null) {
                if (useIcSelection) {
                    applyStepsViaIcSelection(ime, decor, ic, targetWord, targetLine);
                } else {
                    applyStepsFallback(ime, decor, ic, targetWord, targetLine);
                }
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
                    || (currentWordSteps == 0 && currentLineSteps == 0);

            if (ic != null) {
                if (inCancelZone) {
                    clearSelectionQuietly(ic);
                    try {
                        ReikoVoiceLogger.logEvent(ime, "BS2D", "bs2d_cancel",
                                new JSONObject()
                                        .put("reason", action == MotionEvent.ACTION_CANCEL ? "cancel" : "return_zone")
                                        .put("mode", useIcSelection ? "ic_sel" : "dp_fallback"));
                    } catch (Throwable ignored) {}
                } else if (useIcSelection && snapshotText != null && lastSelStart >= 0 && lastSelStart < anchorPos) {
                    String deleted = null;
                    try {
                        CharSequence liveSel = ic.getSelectedText(0);
                        if (liveSel != null && liveSel.length() > 0) {
                            deleted = liveSel.toString();
                        }
                    } catch (Throwable ignored) {}
                    if (deleted == null || deleted.isEmpty()) {
                        int safeStart = Math.max(0, Math.min(lastSelStart, snapshotText.length()));
                        int safeEnd = Math.max(safeStart, Math.min(anchorPos, snapshotText.length()));
                        deleted = snapshotText.substring(safeStart, safeEnd);
                    }
                    if (!deleted.isEmpty()) {
                        try {
                            ic.beginBatchEdit();
                            ic.setSelection(lastSelStart, anchorPos);
                            ic.commitText("", 1);
                            ic.endBatchEdit();
                            ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_STOP);
                            showUndoPill(ime, decor, deleted);
                            ReikoVoiceLogger.logEvent(ime, "BS2D", "bs2d_delete",
                                    new JSONObject()
                                            .put("len", deleted.length())
                                            .put("words", currentWordSteps)
                                            .put("lines", currentLineSteps)
                                            .put("mode", "ic_sel"));
                        } catch (Throwable ignored) {}
                    } else {
                        logNoop(ime);
                    }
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
                                            .put("lines", currentLineSteps)
                                            .put("mode", "dp_fallback"));
                        } catch (Throwable ignored) {}
                    } else {
                        logNoop(ime);
                    }
                }
            }
            resetGestureState();
            return true;
        }

        return gestureActive;
    }

    private static void logNoop(InputMethodService ime) {
        try {
            ReikoVoiceLogger.logEvent(ime, "BS2D", "bs2d_noop",
                    new JSONObject()
                            .put("words", currentWordSteps)
                            .put("lines", currentLineSteps)
                            .put("mode", useIcSelection ? "ic_sel" : "dp_fallback"));
        } catch (Throwable ignored) {}
    }

    private static void captureSnapshot(InputConnection ic) {
        useIcSelection = false;
        snapshotText = null;
        anchorPos = -1;
        lastSelStart = -1;
        if (ic == null) return;
        try {
            ExtractedTextRequest req = new ExtractedTextRequest();
            req.flags = 0;
            ExtractedText et = ic.getExtractedText(req, 0);
            if (et != null && et.text != null) {
                String txt = et.text.toString();
                int end = Math.max(et.selectionStart, et.selectionEnd);
                if (end < 0) end = txt.length();
                if (end > txt.length()) end = txt.length();
                snapshotText = txt;
                anchorPos = end;
                lastSelStart = end;
                useIcSelection = true;
            }
        } catch (Throwable ignored) {
            useIcSelection = false;
        }
    }

    private static void applyStepsViaIcSelection(
            InputMethodService ime,
            View decor,
            InputConnection ic,
            int targetWord,
            int targetLine) {
        if (snapshotText == null || anchorPos < 0) return;
        if (targetWord == currentWordSteps && targetLine == currentLineSteps) return;

        boolean lineChanged = targetLine != currentLineSteps;
        boolean lineExpanded = targetLine > currentLineSteps;

        currentWordSteps = targetWord;
        currentLineSteps = targetLine;

        int selStart = computeSelStart(snapshotText, anchorPos, targetWord, targetLine);
        if (selStart == lastSelStart) return;
        lastSelStart = selStart;

        try {
            if (selStart >= anchorPos) {
                ic.setSelection(anchorPos, anchorPos);
                everSelected = false;
                hapticWord(decor);
            } else {
                ic.setSelection(selStart, anchorPos);
                everSelected = true;
                if (lineChanged && lineExpanded) {
                    hapticLine(ime, decor);
                } else {
                    hapticWord(decor);
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Deterministic mapping from (targetWord, targetLine) to exact start index in snapshotText.
     * Stepping up handles both explicit newlines ('\n') and soft-wrapped paragraphs (~38 chars/line
     * snapped cleanly to word boundaries), so pulling back down is 100% symmetric and instantaneous.
     */
    private static int computeSelStart(String text, int anchor, int targetWord, int targetLine) {
        if (text == null || anchor <= 0) return 0;
        int pos = Math.min(anchor, text.length());
        if (targetWord == 0 && targetLine == 0) return pos;

        // 1. Step up by lines (explicit '\n' or visual wrap boundary)
        for (int l = 0; l < targetLine && pos > 0; l++) {
            pos = stepBackOneVisualLine(text, pos);
        }

        // 2. Step left by words
        for (int w = 0; w < targetWord && pos > 0; w++) {
            pos = stepBackOneWord(text, pos);
        }
        return Math.max(0, pos);
    }

    private static int stepBackOneVisualLine(String text, int pos) {
        if (pos <= 0) return 0;
        int cur = pos;
        // If sitting right after a newline, step over it first so we select the line above
        if (cur > 0 && text.charAt(cur - 1) == '\n') {
            cur--;
        }
        if (cur <= 0) return 0;

        int minScan = Math.max(0, cur - CHARS_PER_VISUAL_LINE);
        // Check if there is an explicit newline within one visual line
        for (int i = cur - 1; i >= minScan; i--) {
            if (text.charAt(i) == '\n') {
                return i + 1 < cur ? (i + 1) : i;
            }
        }
        if (minScan == 0) return 0;

        // Soft-wrapped paragraph: snap minScan cleanly to nearest whitespace/word start
        int snap = minScan;
        while (snap > 0 && !Character.isWhitespace(text.charAt(snap - 1))) {
            snap--;
        }
        // Avoid overshooting too far if there's one giant URL/token
        if (cur - snap > CHARS_PER_VISUAL_LINE + 16) {
            return minScan;
        }
        return snap;
    }

    private static int stepBackOneWord(String text, int pos) {
        int cur = pos;
        // Skip trailing spaces / punctuation
        while (cur > 0 && !Character.isLetterOrDigit(text.charAt(cur - 1))) {
            if (text.charAt(cur - 1) == '\n' && cur < pos) break;
            cur--;
        }
        // Skip word letters/digits
        while (cur > 0 && Character.isLetterOrDigit(text.charAt(cur - 1))) {
            cur--;
        }
        return cur;
    }

    private static void applyStepsFallback(
            InputMethodService ime,
            View decor,
            InputConnection ic,
            int targetWord,
            int targetLine) {
        int shiftMeta = KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON;
        int ctrlShiftMeta = shiftMeta | KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON;

        while (currentLineSteps < targetLine) {
            sendMetaKey(ic, KeyEvent.KEYCODE_DPAD_UP, shiftMeta);
            currentLineSteps++;
            everSelected = true;
            hapticLine(ime, decor);
        }
        while (currentLineSteps > targetLine && currentLineSteps > 0) {
            sendMetaKey(ic, KeyEvent.KEYCODE_DPAD_DOWN, shiftMeta);
            currentLineSteps--;
            hapticWord(decor);
        }

        while (currentWordSteps < targetWord) {
            sendMetaKey(ic, KeyEvent.KEYCODE_DPAD_LEFT, ctrlShiftMeta);
            currentWordSteps++;
            everSelected = true;
            hapticWord(decor);
        }
        while (currentWordSteps > targetWord && currentWordSteps > 0) {
            sendMetaKey(ic, KeyEvent.KEYCODE_DPAD_RIGHT, ctrlShiftMeta);
            currentWordSteps--;
            hapticWord(decor);
        }

        if (everSelected && currentWordSteps == 0 && currentLineSteps == 0) {
            clearSelectionQuietly(ic);
            everSelected = false;
        }
    }

    private static void sendMetaKey(InputConnection ic, int keyCode, int metaState) {
        if (ic == null) return;
        long now = SystemClock.uptimeMillis();
        boolean withShift = (metaState & KeyEvent.META_SHIFT_ON) != 0;
        boolean withCtrl = (metaState & KeyEvent.META_CTRL_ON) != 0;
        try {
            if (withShift) {
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT,
                        0, KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON,
                        KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
            }
            if (withCtrl) {
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT,
                        0, metaState,
                        KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
            }
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode,
                    0, metaState, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode,
                    0, metaState, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
            if (withCtrl) {
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT,
                        0, withShift ? (KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON) : 0,
                        KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
            }
            if (withShift) {
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT,
                        0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
            }
        } catch (Throwable ignored) {}
    }

    private static void clearSelectionQuietly(InputConnection ic) {
        if (ic == null) return;
        try {
            if (useIcSelection && anchorPos >= 0) {
                ic.setSelection(anchorPos, anchorPos);
                lastSelStart = anchorPos;
                return;
            }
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
        useIcSelection = false;
        snapshotText = null;
        anchorPos = -1;
        lastSelStart = -1;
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
                String undoPos = com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.getUndoPosition(ime);
                String undoStyle = com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.getUndoStyle(ime);
                boolean isCloudStyle = com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.UNDO_STYLE_CLOUD.equals(undoStyle);
                boolean isStrip = com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.UNDO_POS_TB_STRIP.equals(undoPos);
                boolean isTopFloat = com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.UNDO_POS_TOP_FLOAT.equals(undoPos);

                android.widget.FrameLayout host = new android.widget.FrameLayout(ime);
                host.setClipChildren(false);
                host.setClipToPadding(false);

                TextView tv = new TextView(ime);
                tv.setText("↩ Вернуть (" + deleted.length() + ")");
                tv.setTextColor(0xFFF9F3FF);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                tv.setGravity(Gravity.CENTER);

                if (isCloudStyle) {
                    // 29.60: Dense dark OLED scrim under cloud glow so suggestion words never bleed through
                    GradientDrawable scrim = new GradientDrawable();
                    scrim.setColor(0xEB130F1D);
                    scrim.setCornerRadius(22f * d);
                    scrim.setStroke(Math.max(1, Math.round(1f * d)), 0x66D48CE8);
                    host.setBackground(scrim);
                    int softness = com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.getCloudSoftness(ime);
                    ReikoVoicePillOverlay.CloudGlowBgView cloudBg = new ReikoVoicePillOverlay.CloudGlowBgView(ime, softness);
                    host.addView(cloudBg, new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT));
                    int padH = Math.round(22f * d);
                    int padV = Math.round(10f * d);
                    tv.setPadding(padH, padV, padH, padV);
                    tv.setShadowLayer(4f * d, 0f, 1.5f * d, android.graphics.Color.argb(235, 6, 4, 16));
                    host.addView(tv, new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.CENTER));
                } else {
                    int padH = Math.round(16f * d);
                    int padV = Math.round(8f * d);
                    tv.setPadding(padH, padV, padH, padV);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(0xFF1A1526);
                    bg.setCornerRadius(18f * d);
                    bg.setStroke(Math.max(1, Math.round(1.3f * d)), 0xCCD48CE8);
                    tv.setBackground(bg);
                    host.addView(tv, new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.CENTER));
                }

                host.setOnClickListener(new View.OnClickListener() {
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

                int screenW = ime.getResources().getDisplayMetrics().widthPixels;
                int screenH = ime.getResources().getDisplayMetrics().heightPixels;
                host.measure(
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                int w = isStrip ? Math.max(Math.round(160f * d), screenW - Math.round(74f * d)) : host.getMeasuredWidth();
                int h = Math.max(host.getMeasuredHeight(), Math.round((isCloudStyle ? 40f : 36f) * d));

                PopupWindow popup = new PopupWindow(host, w, h, false);
                popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
                try { popup.setElevation((isTopFloat ? 8f : 4f) * d); } catch (Throwable ignored) {}
                popup.setTouchable(true);
                popup.setOutsideTouchable(false);
                popup.setClippingEnabled(false);
                if (Build.VERSION.SDK_INT >= 29) {
                    try {
                        popup.setIsLaidOutInScreen(true);
                    } catch (Throwable ignored) {}
                }
                try {
                    popup.setWindowLayoutType(WindowManager.LayoutParams.TYPE_APPLICATION_PANEL);
                } catch (Throwable ignored) {}

                int[] anchorLoc = new int[2];
                int topPx;
                int leftPx;
                if (isTopFloat) {
                    int offsetDp = com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.getUndoFloatOffsetDp(ime);
                    int statusH = 0;
                    try {
                        int resId = ime.getResources().getIdentifier("status_bar_height", "dimen", "android");
                        if (resId > 0) statusH = ime.getResources().getDimensionPixelSize(resId);
                    } catch (Throwable ignored) {}
                    if (statusH <= 0) statusH = Math.round(32f * d);
                    topPx = statusH + Math.round(offsetDp * d);
                    leftPx = Math.max(Math.round(12f * d), (screenW - w) / 2);
                } else {
                    View toolbarRef = GboardTrackpadRuntime.getLiveMicView();
                    if (toolbarRef != null && toolbarRef.isAttachedToWindow() && toolbarRef.isShown() && toolbarRef.getHeight() > 0) {
                        toolbarRef.getLocationOnScreen(anchorLoc);
                        topPx = anchorLoc[1] + (toolbarRef.getHeight() - h) / 2;
                    } else {
                        View headerView = findKeyboardHeaderView(decor);
                        if (headerView != null && headerView.isShown() && headerView.getHeight() > 0) {
                            headerView.getLocationOnScreen(anchorLoc);
                            topPx = anchorLoc[1] + (headerView.getHeight() - h) / 2;
                        } else {
                            topPx = screenH - Math.round(310f * d);
                        }
                    }
                    leftPx = isStrip ? Math.round(10f * d) : Math.max(Math.round(12f * d), (screenW - w) / 2);
                }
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

    private static View findKeyboardHeaderView(View root) {
        if (root == null || !root.isShown() || root.getHeight() <= 0) return null;
        int id = root.getId();
        if (id != View.NO_ID) {
            try {
                String name = root.getResources().getResourceEntryName(id);
                if (name != null) {
                    String low = name.toLowerCase();
                    if (low.equals("keyboard_header") || low.equals("header_area")
                            || low.equals("key_pos_header_voice_input")
                            || low.equals("key_pos_header_power_key")) {
                        return root;
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View found = findKeyboardHeaderView(vg.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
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
