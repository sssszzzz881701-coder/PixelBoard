package com.akshaykadam.pixelboard.extension.govorun;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;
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
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.Deque;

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
    private static final long UNDO_SHORT_TTL_MS = 4500L;
    private static final long UNDO_LARGE_TTL_MS = 7500L;
    private static final long REDO_TTL_MS = 4500L;
    private static final int MAX_UNDO_DEPTH = 20;
    private static final int CHARS_PER_VISUAL_LINE = 38;

    private static final class UndoEntry {
        final String text;
        final int graphemes;
        final int words;
        final OverlaySlotCoordinator.FieldKey fieldKey;
        final String ctxBefore;
        final String ctxAfter;
        final boolean exactOffsets;

        UndoEntry(String text, OverlaySlotCoordinator.FieldKey fieldKey,
                  String ctxBefore, String ctxAfter, boolean exactOffsets) {
            this.text = text;
            this.graphemes = OverlaySlotCoordinator.countGraphemes(text);
            this.words = OverlaySlotCoordinator.countWords(text);
            this.fieldKey = fieldKey;
            this.ctxBefore = ctxBefore != null ? ctxBefore : "";
            this.ctxAfter = ctxAfter != null ? ctxAfter : "";
            this.exactOffsets = exactOffsets;
        }
    }

    private static final Deque<UndoEntry> UNDO_STACK = new ArrayDeque<UndoEntry>();
    private static final Deque<UndoEntry> REDO_STACK = new ArrayDeque<UndoEntry>();
    private static volatile long activeUndoDeadlineMs = 0L;
    private static volatile boolean showRedoAfterUndo = false;
    private static volatile InputMethodService lastImeRef = null;
    private static volatile View lastDecorRef = null;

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
        clearStacks();
        hideUndoPopup();
    }

    /** 29.69: Called on every onStartInputView / field switch / send reset. */
    public static void onEditorSessionChanged(InputMethodService ime) {
        lastImeRef = ime;
        clearStacks();
        hideUndoPopup();
        OverlaySlotCoordinator.setUndoSubState(OverlaySlotCoordinator.UndoSubState.IDLE);
        OverlaySlotCoordinator.releaseSlot(OverlaySlotCoordinator.SLOT_ACTION_UNDO);
    }

    /** 29.69: Suspend (not evict) Undo chip during spacebar trackpad drag; drop Redo. */
    public static void onTrackpadGestureStart() {
        OverlaySlotCoordinator.suspendForTrackpad();
        REDO_STACK.clear();
        showRedoAfterUndo = false;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                dismissPopupWindowOnly();
            }
        });
    }

    /** 29.69: Resume surviving Undo chip after trackpad drag if TTL remains. */
    public static void onTrackpadGestureEnd() {
        OverlaySlotCoordinator.resumeFromTrackpad();
        final InputMethodService ime = lastImeRef;
        final View decor = lastDecorRef;
        if (ime == null || decor == null || UNDO_STACK.isEmpty()) return;
        final long remainMs = activeUndoDeadlineMs - SystemClock.uptimeMillis();
        final UndoEntry top = UNDO_STACK.peek();
        if (top != null && top.exactOffsets && remainMs > 400L) {
            OverlaySlotCoordinator.setUndoSubState(OverlaySlotCoordinator.UndoSubState.UNDO_ONLY);
            showUndoDock(ime, decor, top, remainMs);
        } else {
            clearStacks();
            hideUndoPopup();
        }
    }

    private static void clearStacks() {
        UNDO_STACK.clear();
        REDO_STACK.clear();
        showRedoAfterUndo = false;
        activeUndoDeadlineMs = 0L;
        pendingUndoText = null;
    }

    public static boolean onTouchEvent(
            InputMethodService ime,
            View decor,
            Window.Callback delegate,
            MotionEvent event) {
        if (ime == null || decor == null || delegate == null || event == null) return false;
        if (!isEnabled(ime) || ReikoVoiceRouter.isGovorunListening()
                || (OverlaySlotCoordinator.isEnabled(ime) && OverlaySlotCoordinator.isSensitiveField())) {
            if (gestureActive) resetGestureState();
            return false;
        }

        final int action = event.getActionMasked();
        final float density = Math.max(1f, ime.getResources().getDisplayMetrics().density);

        if (action == MotionEvent.ACTION_DOWN) {
            lastImeRef = ime;
            lastDecorRef = decor;
            // 29.69: Any new touch outside the chip drops Redo; do not unconditionally kill Undo.
            if (showRedoAfterUndo) {
                REDO_STACK.clear();
                showRedoAfterUndo = false;
                if (!UNDO_STACK.isEmpty()) {
                    OverlaySlotCoordinator.setUndoSubState(OverlaySlotCoordinator.UndoSubState.UNDO_ONLY);
                }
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
                        // 29.69: Capture 24-char context fingerprint and reserve slotGen BEFORE commitText("", 1)
                        String ctxB = "";
                        String ctxA = "";
                        try {
                            ctxB = OverlaySlotCoordinator.fingerprint(ic.getTextBeforeCursor(24, 0));
                            ctxA = OverlaySlotCoordinator.fingerprint(ic.getTextAfterCursor(24, 0));
                        } catch (Throwable ignored) {}
                        OverlaySlotCoordinator.acquireSlot(OverlaySlotCoordinator.SLOT_ACTION_UNDO);
                        ReikoAiFloatingOverlay.onSelectionCleared();
                        boolean batchStarted = false;
                        try {
                            ic.beginBatchEdit();
                            batchStarted = true;
                            ic.setSelection(lastSelStart, anchorPos);
                            ic.commitText("", 1);
                        } catch (Throwable ignored) {
                        } finally {
                            if (batchStarted) {
                                try { ic.endBatchEdit(); } catch (Throwable ignored) {}
                            }
                        }
                        UndoEntry entry = new UndoEntry(deleted, OverlaySlotCoordinator.getCurrentFieldKey(), ctxB, ctxA, true);
                        pushUndoEntry(entry);
                        ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_STOP);
                        showUndoPill(ime, decor, deleted);
                        try {
                            ReikoVoiceLogger.logEvent(ime, "BS2D", "bs2d_delete",
                                    new JSONObject()
                                            .put("len", entry.graphemes)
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
                            OverlaySlotCoordinator.acquireSlot(OverlaySlotCoordinator.SLOT_ACTION_UNDO);
                            ReikoAiFloatingOverlay.onSelectionCleared();
                            ic.commitText("", 1);
                            UndoEntry fbEntry = new UndoEntry(deleted, OverlaySlotCoordinator.getCurrentFieldKey(), "", "", false);
                            pushUndoEntry(fbEntry);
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
        // Skip trailing spaces / punctuation (code-point safe)
        while (cur > 0) {
            int cp = Character.codePointBefore(text, cur);
            if (Character.isLetterOrDigit(cp)) break;
            if (cp == '\n' && cur < pos) break;
            cur -= Character.charCount(cp);
        }
        // Skip word letters/digits (code-point safe)
        while (cur > 0) {
            int cp = Character.codePointBefore(text, cur);
            if (!Character.isLetterOrDigit(cp)) break;
            cur -= Character.charCount(cp);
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

    private static void pushUndoEntry(UndoEntry entry) {
        if (entry == null) return;
        REDO_STACK.clear();
        showRedoAfterUndo = false;
        while (UNDO_STACK.size() >= MAX_UNDO_DEPTH) {
            UNDO_STACK.removeLast();
        }
        UNDO_STACK.push(entry);
        pendingUndoText = entry.text;
        OverlaySlotCoordinator.setUndoSubState(OverlaySlotCoordinator.UndoSubState.UNDO_ONLY);
    }

    private static void showUndoPill(final InputMethodService ime, final View decor, final String deleted) {
        UndoEntry top = UNDO_STACK.peek();
        if (top == null) {
            top = new UndoEntry(deleted, OverlaySlotCoordinator.getCurrentFieldKey(), "", "", true);
            pushUndoEntry(top);
        }
        boolean isLarge = top.graphemes > 25 || top.words >= 3;
        long ttl = isLarge ? UNDO_LARGE_TTL_MS : UNDO_SHORT_TTL_MS;
        activeUndoDeadlineMs = SystemClock.uptimeMillis() + ttl;
        showUndoDock(ime, decor, top, ttl);
    }

    private static void showUndoDock(
            final InputMethodService ime,
            final View decor,
            final UndoEntry entry,
            final long ttlMs) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                dismissPopupWindowOnly();
                if (ime == null || decor == null || !decor.isAttachedToWindow() || decor.getWindowToken() == null) {
                    return;
                }
                if (OverlaySlotCoordinator.isEnabled(ime) && OverlaySlotCoordinator.isSensitiveField()) {
                    return;
                }
                if (OverlaySlotCoordinator.isSuspendedByTrackpad()) {
                    return;
                }
                lastImeRef = ime;
                lastDecorRef = decor;
                pendingUndoText = entry.text;
                if (GboardVoiceSelectorSettings.AI_SEL_UI_VERTICAL_RAIL.equals(
                        GboardVoiceSelectorSettings.getAiSelectionUiMode(ime))) {
                    boolean canRedo = showRedoAfterUndo && !REDO_STACK.isEmpty();
                    ReikoAiFloatingOverlay.showExternalUndoInRail(ime, canRedo, ttlMs);
                    MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                    MAIN.postDelayed(HIDE_UNDO_RUNNABLE, Math.max(500L, ttlMs));
                    return;
                }

                final float d = Math.max(1f, ime.getResources().getDisplayMetrics().density);
                final int chipH = Math.round(34f * d);
                final int gapPx = Math.round(6f * d);
                final boolean isLarge = entry.graphemes > 25 || entry.words >= 3;
                final boolean withRedo = showRedoAfterUndo && !REDO_STACK.isEmpty();

                android.widget.LinearLayout host = new android.widget.LinearLayout(ime);
                host.setOrientation(android.widget.LinearLayout.HORIZONTAL);
                host.setGravity(Gravity.CENTER_VERTICAL);

                // Undo chip: ↩ (34dp) or ↩ N (58–74dp, tabular #C4B5FD, no brackets/"Вернуть")
                TextView undoTv = new TextView(ime);
                String label = (!withRedo && isLarge) ? ("↩ " + entry.graphemes) : "↩";
                undoTv.setText(label);
                undoTv.setTextColor(0xFFC4B5FD);
                undoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                undoTv.setGravity(Gravity.CENTER);
                try { undoTv.setFontFeatureSettings("tnum"); } catch (Throwable ignored) {}
                int undoW = (!withRedo && isLarge)
                        ? Math.round((entry.graphemes >= 100 ? 74f : (entry.graphemes >= 10 ? 64f : 58f)) * d)
                        : chipH;
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xCC120E1C);
                bg.setCornerRadius(17f * d);
                bg.setStroke(Math.max(1, Math.round(1f * d)), 0x66B37EFF);
                undoTv.setBackground(bg);
                undoTv.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        performUndoTap(ime, decor);
                    }
                });
                host.addView(undoTv, new android.widget.LinearLayout.LayoutParams(undoW, chipH));

                int totalW = undoW;
                if (withRedo) {
                    TextView redoTv = new TextView(ime);
                    redoTv.setText("↪");
                    redoTv.setTextColor(0xFFC4B5FD);
                    redoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                    redoTv.setGravity(Gravity.CENTER);
                    GradientDrawable rBg = new GradientDrawable();
                    rBg.setColor(0xCC120E1C);
                    rBg.setCornerRadius(17f * d);
                    rBg.setStroke(Math.max(1, Math.round(1f * d)), 0x66B37EFF);
                    redoTv.setBackground(rBg);
                    redoTv.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            performRedoTap(ime, decor);
                        }
                    });
                    android.widget.LinearLayout.LayoutParams rLp =
                            new android.widget.LinearLayout.LayoutParams(chipH, chipH);
                    rLp.leftMargin = gapPx;
                    host.addView(redoTv, rLp);
                    totalW += gapPx + chipH;
                }

                PopupWindow popup = new PopupWindow(host, totalW, chipH, false);
                popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
                try { popup.setElevation(4f * d); } catch (Throwable ignored) {}
                popup.setTouchable(true);
                popup.setOutsideTouchable(false);
                popup.setClippingEnabled(false);

                boolean inMultiWin = false;
                if (Build.VERSION.SDK_INT >= 24) {
                    try {
                        inMultiWin = ime.getResources().getConfiguration().screenWidthDp < 340;
                    } catch (Throwable ignored) {}
                }
                if (Build.VERSION.SDK_INT >= 29 && !inMultiWin) {
                    try { popup.setIsLaidOutInScreen(true); } catch (Throwable ignored) {}
                }
                try {
                    popup.setWindowLayoutType(WindowManager.LayoutParams.TYPE_APPLICATION_PANEL);
                } catch (Throwable ignored) {}

                int screenW = ime.getResources().getDisplayMetrics().widthPixels;
                int screenH = ime.getResources().getDisplayMetrics().heightPixels;
                int[] anchorLoc = new int[2];
                int topPx;
                int leftPx;
                View micRef = GboardTrackpadRuntime.getLiveMicView();
                if (micRef != null && micRef.isAttachedToWindow() && micRef.isShown() && micRef.getHeight() > 0) {
                    micRef.getLocationOnScreen(anchorLoc);
                    topPx = anchorLoc[1] + (micRef.getHeight() - chipH) / 2;
                    leftPx = anchorLoc[0] - gapPx - totalW;
                } else {
                    View headerView = findKeyboardHeaderView(decor);
                    if (headerView != null && headerView.isShown() && headerView.getHeight() > 0) {
                        headerView.getLocationOnScreen(anchorLoc);
                        topPx = anchorLoc[1] + (headerView.getHeight() - chipH) / 2;
                        leftPx = screenW - Math.round(54f * d) - totalW;
                    } else {
                        topPx = screenH - Math.round(310f * d);
                        leftPx = screenW - Math.round(54f * d) - totalW;
                    }
                }
                int minLeft = Math.round(6f * d);
                int maxLeft = Math.max(minLeft, screenW - totalW - Math.round(6f * d));
                if (leftPx < minLeft) leftPx = minLeft;
                if (leftPx > maxLeft) leftPx = maxLeft;

                try {
                    popup.showAtLocation(decor, Gravity.TOP | Gravity.START, leftPx, topPx);
                    undoPopup = popup;
                    host.setAlpha(0f);
                    host.setScaleX(0.92f);
                    host.setScaleY(0.92f);
                    host.animate()
                            .alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration(130L)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                    MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
                    MAIN.postDelayed(HIDE_UNDO_RUNNABLE, Math.max(500L, ttlMs));
                } catch (Throwable ignored) {
                    pendingUndoText = null;
                }
            }
        });
    }

    static void performUndoFromRail(InputMethodService ime) {
        performUndoTap(ime != null ? ime : lastImeRef, lastDecorRef);
    }

    static void performRedoFromRail(InputMethodService ime) {
        performRedoTap(ime != null ? ime : lastImeRef, lastDecorRef);
    }

    private static void performUndoTap(InputMethodService ime, View decor) {
        UndoEntry entry = UNDO_STACK.poll();
        if (entry == null) {
            hideUndoPopup();
            return;
        }
        if (!entry.fieldKey.matches(OverlaySlotCoordinator.getCurrentFieldKey())) {
            clearStacks();
            hideUndoPopup();
            return;
        }
        InputConnection ic = GboardTrackpadRuntime.getCurrentInputConnection();
        if (ic == null) {
            hideUndoPopup();
            return;
        }
        try {
            ic.commitText(entry.text, 1);
            REDO_STACK.push(entry);
            showRedoAfterUndo = true;
            ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_START);
            ReikoVoiceLogger.logEvent(ime, "BS2D", "bs2d_undo",
                    new JSONObject().put("len", entry.graphemes));
            if (!UNDO_STACK.isEmpty()) {
                OverlaySlotCoordinator.setUndoSubState(OverlaySlotCoordinator.UndoSubState.UNDO_REDO);
                activeUndoDeadlineMs = SystemClock.uptimeMillis() + REDO_TTL_MS;
                showUndoDock(ime, decor, UNDO_STACK.peek(), REDO_TTL_MS);
            } else {
                OverlaySlotCoordinator.setUndoSubState(OverlaySlotCoordinator.UndoSubState.REDO_ONLY);
                activeUndoDeadlineMs = SystemClock.uptimeMillis() + REDO_TTL_MS;
                showUndoDock(ime, decor, entry, REDO_TTL_MS);
            }
        } catch (Throwable ignored) {
            hideUndoPopup();
        }
    }

    private static void performRedoTap(InputMethodService ime, View decor) {
        UndoEntry entry = REDO_STACK.poll();
        if (entry == null) {
            showRedoAfterUndo = false;
            hideUndoPopup();
            return;
        }
        InputConnection ic = GboardTrackpadRuntime.getCurrentInputConnection();
        if (ic == null) {
            hideUndoPopup();
            return;
        }
        try {
            ic.deleteSurroundingText(entry.text.length(), 0);
            UNDO_STACK.push(entry);
            showRedoAfterUndo = false;
            OverlaySlotCoordinator.setUndoSubState(OverlaySlotCoordinator.UndoSubState.UNDO_ONLY);
            ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_STOP);
            long ttl = (entry.graphemes > 25 || entry.words >= 3) ? UNDO_LARGE_TTL_MS : UNDO_SHORT_TTL_MS;
            activeUndoDeadlineMs = SystemClock.uptimeMillis() + ttl;
            showUndoDock(ime, decor, entry, ttl);
        } catch (Throwable ignored) {
            hideUndoPopup();
        }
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

    private static void dismissPopupWindowOnly() {
        if (undoPopup != null) {
            try {
                if (undoPopup.isShowing()) undoPopup.dismiss();
            } catch (Throwable ignored) {}
            undoPopup = null;
        }
    }

    private static void hideUndoPopup() {
        MAIN.removeCallbacks(HIDE_UNDO_RUNNABLE);
        pendingUndoText = null;
        showRedoAfterUndo = false;
        dismissPopupWindowOnly();
        ReikoAiFloatingOverlay.hideExternalUndoInRail();
        OverlaySlotCoordinator.setUndoSubState(OverlaySlotCoordinator.UndoSubState.IDLE);
        OverlaySlotCoordinator.releaseSlot(OverlaySlotCoordinator.SLOT_ACTION_UNDO);
    }
}
