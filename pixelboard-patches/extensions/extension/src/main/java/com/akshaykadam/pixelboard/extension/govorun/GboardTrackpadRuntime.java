package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ActionMode;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.Toast;

import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/**
 * Smooth 2D Trackpad with Steam Deck-style velocity ballistics (sticky 1:1 slow precision,
 * smooth acceleration on fast flicks), 2-finger text selection (hold or double-tap lock),
 * and 3-finger swipe-left Undo / swipe-right Redo.
 */
public final class GboardTrackpadRuntime {
    public static final String PREF_SMOOTH_TRACKPAD = "pref_smooth_trackpad_enabled";
    public static final String PREF_THREE_FINGER_UNDO = "pref_three_finger_undo_enabled";

    private static final WeakHashMap<Window, TrackpadWindowCallback> HOOKED_WINDOWS =
            new WeakHashMap<Window, TrackpadWindowCallback>();

    private GboardTrackpadRuntime() {
    }

    public static boolean isSmoothTrackpadEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        return prefs == null || prefs.getBoolean(PREF_SMOOTH_TRACKPAD, true);
    }

    public static void setSmoothTrackpadEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) {
            prefs.edit().putBoolean(PREF_SMOOTH_TRACKPAD, enabled).commit();
        }
    }

    public static boolean isThreeFingerUndoEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        return prefs == null || prefs.getBoolean(PREF_THREE_FINGER_UNDO, true);
    }

    public static void setThreeFingerUndoEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) {
            prefs.edit().putBoolean(PREF_THREE_FINGER_UNDO, enabled).commit();
        }
    }

    public static void attachToService(InputMethodService service) {
        if (service == null || service.getWindow() == null) {
            return;
        }
        Window window = service.getWindow().getWindow();
        if (window == null) {
            return;
        }
        Window.Callback current = window.getCallback();
        if (current instanceof TrackpadWindowCallback) {
            return;
        }
        TrackpadWindowCallback wrapped = new TrackpadWindowCallback(service, window, current);
        HOOKED_WINDOWS.put(window, wrapped);
        window.setCallback(wrapped);
    }

    private static final class TrackpadWindowCallback implements Window.Callback {
        private final WeakReference<InputMethodService> serviceRef;
        private final WeakReference<Window> windowRef;
        private final Window.Callback delegate;
        private final Handler handler = new Handler(Looper.getMainLooper());

        private boolean spaceLongPressArmed;
        private boolean trackpadActive;
        private boolean selectingWithSecondFinger;
        private boolean selectionLockedByDoubleTap;
        private int selectAnchor = -1;
        private int selectEnd = -1;
        private float downX;
        private float downY;
        private float lastX;
        private float lastY;
        private long lastMoveTimeMs;
        private float smoothedVelocity;
        private float accumX;
        private float accumY;

        private long lastTwoFingerDownMs;
        private boolean threeFingerTracking;
        private boolean threeFingerTriggered;
        private float threeFingerStartX;

        private final Runnable activateTrackpadRunnable = new Runnable() {
            @Override
            public void run() {
                InputMethodService ime = serviceRef.get();
                Window w = windowRef.get();
                if (!spaceLongPressArmed || ime == null || w == null) {
                    return;
                }
                if (!isSmoothTrackpadEnabled(ime)) {
                    return;
                }
                trackpadActive = true;
                spaceLongPressArmed = false;
                selectingWithSecondFinger = false;
                selectionLockedByDoubleTap = false;
            clearSelectionAnchor();
                smoothedVelocity = 0f;
                accumX = 0f;
                accumY = 0f;
                lastMoveTimeMs = SystemClock.uptimeMillis();

                View decor = w.peekDecorView();
                if (decor != null) {
                    decor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    // Cancel Gboard's internal key press so stock jerky cursor doesn't fight us
                    long now = SystemClock.uptimeMillis();
                    MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, lastX, lastY, 0);
                    delegate.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
            }
        };

        TrackpadWindowCallback(InputMethodService service, Window window, Window.Callback delegate) {
            this.serviceRef = new WeakReference<InputMethodService>(service);
            this.windowRef = new WeakReference<Window>(window);
            this.delegate = delegate;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            InputMethodService ime = serviceRef.get();
            Window w = windowRef.get();
            if (ime == null || w == null || event == null) {
                return delegate.dispatchTouchEvent(event);
            }

            float density = ime.getResources().getDisplayMetrics().density;
            int action = event.getActionMasked();
            int pointers = event.getPointerCount();

            // 1. 3-finger swipe left = Undo (Ctrl+Z), swipe right = Redo (Ctrl+Shift+Z)
            if (isThreeFingerUndoEnabled(ime)) {
                if (action == MotionEvent.ACTION_POINTER_DOWN && pointers == 3) {
                    cancelSpaceLongPress();
                    threeFingerTracking = true;
                    threeFingerTriggered = false;
                    threeFingerStartX = averageX(event);
                } else if (threeFingerTracking && action == MotionEvent.ACTION_MOVE && pointers >= 3) {
                    float dx = averageX(event) - threeFingerStartX;
                    float threshold = 48f * density;
                    if (!threeFingerTriggered && dx < -threshold) {
                        threeFingerTriggered = true;
                        performUndo(ime);
                        View decor = w.peekDecorView();
                        if (decor != null) {
                            decor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        }
                        Toast.makeText(ime.getApplicationContext(), "Отмена (Undo)", Toast.LENGTH_SHORT).show();
                        return true;
                    } else if (!threeFingerTriggered && dx > threshold) {
                        threeFingerTriggered = true;
                        performRedo(ime);
                        View decor = w.peekDecorView();
                        if (decor != null) {
                            decor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        }
                        Toast.makeText(ime.getApplicationContext(), "Повтор (Redo)", Toast.LENGTH_SHORT).show();
                        return true;
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (threeFingerTriggered) {
                        threeFingerTracking = false;
                        threeFingerTriggered = false;
                        return true;
                    }
                    threeFingerTracking = false;
                }
            }

            // 2. Smooth 2D Trackpad + 2-finger selection
            if (isSmoothTrackpadEnabled(ime)) {
                if (action == MotionEvent.ACTION_DOWN) {
                    resetTrackpadState();
                    View decor = w.peekDecorView();
                    if (decor != null && decor.getWidth() > 0 && decor.getHeight() > 0) {
                        float relX = event.getX() / decor.getWidth();
                        float relY = event.getY() / decor.getHeight();
                        // Bottom row center = spacebar zone
                        if (relY >= 0.74f && relX >= 0.22f && relX <= 0.78f) {
                            spaceLongPressArmed = true;
                            downX = event.getX();
                            downY = event.getY();
                            lastX = downX;
                            lastY = downY;
                            handler.postDelayed(activateTrackpadRunnable, 360L);
                        }
                    }
                } else if (spaceLongPressArmed && action == MotionEvent.ACTION_MOVE) {
                    float moved = (float) Math.hypot(event.getX() - downX, event.getY() - downY);
                    if (moved > 14f * density) {
                        cancelSpaceLongPress();
                    }
                } else if (trackpadActive) {
                    handleTrackpadEvent(ime, event, density);
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        resetTrackpadState();
                    }
                    return true;
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    cancelSpaceLongPress();
                }
            }

            return delegate.dispatchTouchEvent(event);
        }

        private void handleTrackpadEvent(InputMethodService ime, MotionEvent event, float density) {
            int action = event.getActionMasked();
            int pointers = event.getPointerCount();

            if (action == MotionEvent.ACTION_POINTER_DOWN && pointers == 2) {
                long now = SystemClock.uptimeMillis();
                if (now - lastTwoFingerDownMs <= 300L) {
                    selectionLockedByDoubleTap = !selectionLockedByDoubleTap;
                    Toast.makeText(
                            ime.getApplicationContext(),
                            selectionLockedByDoubleTap ? "Выделение: ВКЛ" : "Выделение: ВЫКЛ",
                            Toast.LENGTH_SHORT).show();
                }
                lastTwoFingerDownMs = now;
                selectingWithSecondFinger = true;
                captureSelectionAnchor(ime.getCurrentInputConnection());
                return;
            }
            if (action == MotionEvent.ACTION_POINTER_UP && pointers <= 2) {
                selectingWithSecondFinger = false;
                if (!selectionLockedByDoubleTap) {
                    clearSelectionAnchor();
                }
                return;
            }
            if (action != MotionEvent.ACTION_MOVE) {
                return;
            }

            float x = event.getX(0);
            float y = event.getY(0);
            float dx = x - lastX;
            float dy = y - lastY;
            long now = SystemClock.uptimeMillis();
            long dt = Math.max(4L, now - lastMoveTimeMs);
            lastX = x;
            lastY = y;
            lastMoveTimeMs = now;

            // Ignore sub-pixel micro-jitter from high-refresh touchscreens
            float distDp = (float) Math.hypot(dx, dy) / density;
            if (distDp < 0.6f) {
                return;
            }

            // Smooth velocity with EMA so 120Hz frame jitter never triggers sudden cursor jumps
            float instantVelocity = distDp / dt; // dp per ms
            smoothedVelocity = smoothedVelocity * 0.65f + instantVelocity * 0.35f;

            // Steam Deck-inspired ballistics: sticky slow zone -> smooth ramp -> fast flick
            float gain;
            if (smoothedVelocity < 0.35f) {
                gain = 0.36f;
            } else if (smoothedVelocity < 1.10f) {
                float t = (smoothedVelocity - 0.35f) / 0.75f;
                gain = 0.36f + t * 0.82f; // 0.36 -> 1.18
            } else {
                gain = Math.min(2.80f, 1.18f + (smoothedVelocity - 1.10f) * 1.15f);
            }

            // Crisp reversal: damp residual accumulator when reversing horizontal direction
            if (dx * accumX < 0f) {
                accumX *= 0.25f;
            }

            // Line sticky lock: suppress accidental vertical drift during slow horizontal aiming
            float verticalScale = (smoothedVelocity < 0.55f && Math.abs(dx) > Math.abs(dy) * 1.8f) ? 0.25f : 1.0f;

            accumX += dx * gain;
            accumY += dy * gain * verticalScale;

            float stepX = 11f * density;
            float stepY = 25f * density;
            boolean shift = selectingWithSecondFinger || selectionLockedByDoubleTap;

            InputConnection ic = ime.getCurrentInputConnection();
            if (ic == null) {
                return;
            }

            int stepsX = (int) (accumX / stepX);
            if (stepsX != 0) {
                if (!moveHorizontalBySelection(ic, stepsX, shift)) {
                    int key = stepsX > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
                    for (int i = 0; i < Math.abs(stepsX); i++) {
                        sendDpadKey(ic, key, shift);
                    }
                }
                accumX -= stepsX * stepX;
            }
            while (Math.abs(accumY) >= stepY) {
                int key = accumY > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
                sendDpadKey(ic, key, shift);
                clearSelectionAnchor();
                accumY -= Math.signum(accumY) * stepY;
            }
        }

        private void captureSelectionAnchor(InputConnection ic) {
            if (ic == null) {
                return;
            }
            ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
            if (et == null) {
                clearSelectionAnchor();
                return;
            }
            selectAnchor = Math.max(0, et.selectionStart);
            selectEnd = Math.max(0, et.selectionEnd);
        }

        private void clearSelectionAnchor() {
            selectAnchor = -1;
            selectEnd = -1;
        }

        private boolean moveHorizontalBySelection(InputConnection ic, int delta, boolean shift) {
            ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
            if (et == null || et.text == null) {
                return false;
            }
            int maxLen = et.text.length();
            int curStart = Math.max(0, Math.min(maxLen, et.selectionStart));
            int curEnd = Math.max(0, Math.min(maxLen, et.selectionEnd));
            if (shift) {
                if (selectAnchor < 0) {
                    selectAnchor = curStart;
                    selectEnd = curEnd;
                }
                int nextEnd = Math.max(0, Math.min(maxLen, selectEnd + delta));
                selectEnd = nextEnd;
                int from = Math.min(selectAnchor, nextEnd);
                int to = Math.max(selectAnchor, nextEnd);
                return ic.setSelection(from, to);
            } else {
                clearSelectionAnchor();
                int base = (curStart == curEnd) ? curEnd : (delta > 0 ? Math.max(curStart, curEnd) : Math.min(curStart, curEnd));
                int target = Math.max(0, Math.min(maxLen, base + delta));
                return ic.setSelection(target, target);
            }
        }

        private static void sendDpadKey(InputConnection ic, int keyCode, boolean shift) {
            int meta = shift ? (KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON) : 0;
            long now = SystemClock.uptimeMillis();
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta));
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta));
        }

        private static void performUndo(InputMethodService ime) {
            InputConnection ic = ime.getCurrentInputConnection();
            if (ic == null) return;
            long now = SystemClock.uptimeMillis();
            int meta = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON;
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta));
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta));
        }

        private static void performRedo(InputMethodService ime) {
            InputConnection ic = ime.getCurrentInputConnection();
            if (ic == null) return;
            long now = SystemClock.uptimeMillis();
            int meta = KeyEvent.META_CTRL_ON
                    | KeyEvent.META_CTRL_LEFT_ON
                    | KeyEvent.META_SHIFT_ON
                    | KeyEvent.META_SHIFT_LEFT_ON;
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta));
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta));
        }

        private static float averageX(MotionEvent event) {
            int count = event.getPointerCount();
            float sum = 0f;
            for (int i = 0; i < count; i++) {
                sum += event.getX(i);
            }
            return count > 0 ? sum / count : 0f;
        }

        private void cancelSpaceLongPress() {
            spaceLongPressArmed = false;
            handler.removeCallbacks(activateTrackpadRunnable);
        }

        private void resetTrackpadState() {
            cancelSpaceLongPress();
            trackpadActive = false;
            selectingWithSecondFinger = false;
            selectionLockedByDoubleTap = false;
            smoothedVelocity = 0f;
            accumX = 0f;
            accumY = 0f;
        }

        @Override public boolean dispatchKeyEvent(KeyEvent event) { return delegate.dispatchKeyEvent(event); }
        @Override public boolean dispatchKeyShortcutEvent(KeyEvent event) { return delegate.dispatchKeyShortcutEvent(event); }
        @Override public boolean dispatchTrackballEvent(MotionEvent event) { return delegate.dispatchTrackballEvent(event); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent event) { return delegate.dispatchGenericMotionEvent(event); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) { return delegate.dispatchPopulateAccessibilityEvent(event); }
        @Override public View onCreatePanelView(int featureId) { return delegate.onCreatePanelView(featureId); }
        @Override public boolean onCreatePanelMenu(int featureId, Menu menu) { return delegate.onCreatePanelMenu(featureId, menu); }
        @Override public boolean onPreparePanel(int featureId, View view, Menu menu) { return delegate.onPreparePanel(featureId, view, menu); }
        @Override public boolean onMenuOpened(int featureId, Menu menu) { return delegate.onMenuOpened(featureId, menu); }
        @Override public boolean onMenuItemSelected(int featureId, MenuItem item) { return delegate.onMenuItemSelected(featureId, item); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) { delegate.onWindowAttributesChanged(attrs); }
        @Override public void onContentChanged() { delegate.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean hasFocus) { delegate.onWindowFocusChanged(hasFocus); }
        @Override public void onAttachedToWindow() { delegate.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { delegate.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int featureId, Menu menu) { delegate.onPanelClosed(featureId, menu); }
        @Override public boolean onSearchRequested() { return delegate.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent searchEvent) { return delegate.onSearchRequested(searchEvent); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) { return delegate.onWindowStartingActionMode(callback); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) { return delegate.onWindowStartingActionMode(callback, type); }
        @Override public void onActionModeStarted(ActionMode mode) { delegate.onActionModeStarted(mode); }
        @Override public void onActionModeFinished(ActionMode mode) { delegate.onActionModeFinished(mode); }
    }
}
