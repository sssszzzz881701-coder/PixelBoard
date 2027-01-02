package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

import java.text.BreakIterator;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 29.66: Zero-overhead, lock-free slot coordinator for ReiPixelBoard's floating overlays.
 *
 * Priority hierarchy:
 *   VOICE_DICTATION (6) > VOICE_GESTURE (5) > TRACKPAD (4) > BS2D_GESTURE (3)
 *   > ACTION_UNDO (2) > AI_SELECTION (1) > NONE (0)
 *
 * Guarantees:
 * - Mutual exclusion between ACTION_UNDO and AI_SELECTION.
 * - Monotonic slotGen reserved synchronously before commitText("", 1) to close 1-frame races.
 * - Per-field FieldKey + 24-char context fingerprint (fail-closed across sessions).
 * - SENSITIVE_BLOCK default in PASSWORD / PIN / OTP fields (TRACKPAD remains allowed).
 * - Feature flag rollback: pref_reiko_slot_coordinator_enabled.
 */
public final class OverlaySlotCoordinator {
    public static final String PREF_SLOT_COORDINATOR_ENABLED = "pref_reiko_slot_coordinator_enabled";

    public static final int SLOT_NONE = 0;
    public static final int SLOT_AI_SELECTION = 1;
    public static final int SLOT_ACTION_UNDO = 2;
    public static final int SLOT_BS2D_GESTURE = 3;
    public static final int SLOT_TRACKPAD = 4;
    public static final int SLOT_VOICE_GESTURE = 5;
    public static final int SLOT_VOICE_DICTATION = 6;

    public enum UndoSubState {
        IDLE,
        UNDO_ONLY,
        UNDO_REDO,
        REDO_ONLY
    }

    public static final class FieldKey {
        public final String pkg;
        public final int fieldId;
        public final int inputType;
        public final long sessionSeq;

        public FieldKey(String pkg, int fieldId, int inputType, long sessionSeq) {
            this.pkg = pkg != null ? pkg : "";
            this.fieldId = fieldId;
            this.inputType = inputType;
            this.sessionSeq = sessionSeq;
        }

        public boolean matches(FieldKey other) {
            if (other == null) return false;
            return this.sessionSeq == other.sessionSeq
                    && this.fieldId == other.fieldId
                    && this.inputType == other.inputType
                    && this.pkg.equals(other.pkg);
        }
    }

    private static final AtomicLong SESSION_SEQ = new AtomicLong(1L);
    private static final AtomicLong SLOT_GEN = new AtomicLong(0L);
    private static final AtomicInteger ACTIVE_SLOT = new AtomicInteger(SLOT_NONE);

    private static volatile FieldKey currentFieldKey = new FieldKey("", 0, 0, 0L);
    private static volatile boolean currentSensitiveField = false;
    private static volatile UndoSubState undoSubState = UndoSubState.IDLE;
    private static volatile boolean suspendedByTrackpad = false;

    private OverlaySlotCoordinator() {}

    public static boolean isEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        return prefs == null || prefs.getBoolean(PREF_SLOT_COORDINATOR_ENABLED, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) {
            prefs.edit().putBoolean(PREF_SLOT_COORDINATOR_ENABLED, enabled).apply();
        }
    }

    /** Called on every InputMethodService.onStartInput / onStartInputView. */
    public static FieldKey onStartInput(Context context, EditorInfo info) {
        long seq = SESSION_SEQ.incrementAndGet();
        String pkg = (info != null && info.packageName != null) ? info.packageName : "";
        int fieldId = info != null ? info.fieldId : 0;
        int inputType = info != null ? info.inputType : 0;
        FieldKey key = new FieldKey(pkg, fieldId, inputType, seq);
        currentFieldKey = key;
        currentSensitiveField = isSensitiveInputType(info);
        suspendedByTrackpad = false;
        undoSubState = UndoSubState.IDLE;
        // Clear lower-priority slots on editor switch
        if (ACTIVE_SLOT.get() < SLOT_VOICE_DICTATION) {
            ACTIVE_SLOT.set(SLOT_NONE);
            SLOT_GEN.incrementAndGet();
        }
        return key;
    }

    /** Called on InputMethodService.onFinishInputView. */
    public static void onFinishInputView() {
        SESSION_SEQ.incrementAndGet();
        suspendedByTrackpad = false;
        undoSubState = UndoSubState.IDLE;
        if (ACTIVE_SLOT.get() < SLOT_VOICE_DICTATION) {
            ACTIVE_SLOT.set(SLOT_NONE);
            SLOT_GEN.incrementAndGet();
        }
    }

    public static FieldKey getCurrentFieldKey() {
        return currentFieldKey;
    }

    public static long getCurrentSessionSeq() {
        return currentFieldKey.sessionSeq;
    }

    public static boolean isSensitiveField() {
        return currentSensitiveField;
    }

    /**
     * SENSITIVE_BLOCK default: PASSWORD / VISIBLE_PASSWORD / WEB_PASSWORD / NUMBER_PASSWORD.
     * Blocks AI_SELECTION, ACTION_UNDO, BS2D_GESTURE, and VOICE_*. TRACKPAD remains allowed.
     */
    public static boolean isSensitiveInputType(EditorInfo info) {
        if (info == null) return false;
        int it = info.inputType;
        int klass = it & InputType.TYPE_MASK_CLASS;
        int variation = it & InputType.TYPE_MASK_VARIATION;
        if (klass == InputType.TYPE_CLASS_TEXT) {
            return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                    || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
        }
        if (klass == InputType.TYPE_CLASS_NUMBER) {
            return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        }
        return false;
    }

    /** Check whether a given slot is allowed in the current editor context. */
    public static boolean isSlotAllowed(int slot) {
        if (slot == SLOT_TRACKPAD || slot == SLOT_NONE) return true;
        return !currentSensitiveField;
    }

    /**
     * Reserve a slot generation synchronously.
     * Returns > 0 if granted, or -1 if blocked by higher priority or SENSITIVE_BLOCK.
     */
    public static long acquireSlot(int slot) {
        if (!isSlotAllowed(slot)) return -1L;
        int cur = ACTIVE_SLOT.get();
        if (slot < cur) {
            return -1L;
        }
        ACTIVE_SLOT.set(slot);
        return SLOT_GEN.incrementAndGet();
    }

    public static void releaseSlot(int slot) {
        ACTIVE_SLOT.compareAndSet(slot, SLOT_NONE);
    }

    public static int getActiveSlot() {
        return ACTIVE_SLOT.get();
    }

    public static long getSlotGen() {
        return SLOT_GEN.get();
    }

    public static void setUndoSubState(UndoSubState state) {
        undoSubState = state != null ? state : UndoSubState.IDLE;
    }

    public static UndoSubState getUndoSubState() {
        return undoSubState;
    }

    public static void suspendForTrackpad() {
        suspendedByTrackpad = true;
        int cur = ACTIVE_SLOT.get();
        if (cur < SLOT_TRACKPAD) {
            ACTIVE_SLOT.set(SLOT_TRACKPAD);
        }
    }

    public static void resumeFromTrackpad() {
        suspendedByTrackpad = false;
        ACTIVE_SLOT.compareAndSet(SLOT_TRACKPAD, SLOT_NONE);
    }

    public static boolean isSuspendedByTrackpad() {
        return suspendedByTrackpad;
    }

    /** Take a 24-char context fingerprint for fail-closed Undo verification. */
    public static String fingerprint(CharSequence cs) {
        if (cs == null || cs.length() == 0) return "";
        int len = cs.length();
        return len <= 24 ? cs.toString() : cs.subSequence(len - 24, len).toString();
    }

    /** Grapheme cluster counter via BreakIterator (e.g., 👨‍👩‍👧‍👦 == 1). */
    public static int countGraphemes(String text) {
        if (text == null || text.isEmpty()) return 0;
        try {
            BreakIterator it = BreakIterator.getCharacterInstance();
            it.setText(text);
            int count = 0;
            int start = it.first();
            for (int end = it.next(); end != BreakIterator.DONE; start = end, end = it.next()) {
                if (end > start) count++;
            }
            return count;
        } catch (Throwable ignored) {
            return text.codePointCount(0, text.length());
        }
    }

    /** Word counter for short (<=25 graphemes & <3 words) vs large Undo pill sizing. */
    public static int countWords(String text) {
        if (text == null || text.trim().isEmpty()) return 0;
        String[] parts = text.trim().split("\\s+");
        return parts.length;
    }
}
