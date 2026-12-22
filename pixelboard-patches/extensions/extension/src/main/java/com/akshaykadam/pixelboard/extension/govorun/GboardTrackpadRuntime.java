package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.InputConnection;

import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/**
 * PixelBoard 1.4.2-voice-step3:
 * Pure native trackpad speed scaler. NO fake overlay card, NO hijacked taps.
 * Leaves Gboard's native trackpad (lock icon, magnifier lens, selection, inertia) 100% intact
 * and smoothly scales MotionEvent deltas when dragging on the spacebar strip.
 * Also keeps a WeakReference to the active InputMethodService for direct Govorun dictation commits.
 */
public final class GboardTrackpadRuntime {
    public static final String PREF_NATIVE_SCALE_ENABLED = "pref_native_trackpad_scale_enabled";
    public static final String PREF_NATIVE_SCALE_PRESET = "pref_native_trackpad_scale_preset";

    public static final String PRESET_50 = "0.50";
    public static final String PRESET_65 = "0.65";
    public static final String PRESET_80 = "0.80";
    public static final String PRESET_100 = "1.00";

    private static volatile WeakReference<InputMethodService> CURRENT_IME =
            new WeakReference<InputMethodService>(null);
    private static final WeakHashMap<Window, ScalingWindowCallback> HOOKED_WINDOWS =
            new WeakHashMap<Window, ScalingWindowCallback>();

    private GboardTrackpadRuntime() {}

    public static InputMethodService getCurrentIme() {
        return CURRENT_IME.get();
    }

    public static InputConnection getCurrentInputConnection() {
        InputMethodService ime = CURRENT_IME.get();
        return ime != null ? ime.getCurrentInputConnection() : null;
    }

    // Compatibility shims for base repo callers (GboardGovorunVoiceSettingsFeature & migration guard).
    // No fake overlay card is ever shown; smooth flag maps to native trackpad speed scaling.
    public static boolean isSmoothTrackpadEnabled(Context context) {
        return isNativeScaleEnabled(context);
    }

    public static void setSmoothTrackpadEnabled(Context context, boolean enabled) {
        setNativeScaleEnabled(context, enabled);
    }

    public static boolean isThreeFingerUndoEnabled(Context context) {
        return false;
    }

    public static void setThreeFingerUndoEnabled(Context context, boolean enabled) {
        // Removed in step3 (no 3-finger gesture interception).
    }

    public static boolean isNativeScaleEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        return prefs == null || prefs.getBoolean(PREF_NATIVE_SCALE_ENABLED, true);
    }

    public static void setNativeScaleEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) prefs.edit().putBoolean(PREF_NATIVE_SCALE_ENABLED, enabled).commit();
    }

    public static String getScalePreset(Context context) {
        if (context == null) return PRESET_65;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        return prefs == null ? PRESET_65 : prefs.getString(PREF_NATIVE_SCALE_PRESET, PRESET_65);
    }

    public static void setScalePreset(Context context, String preset) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) {
            prefs.edit().putString(PREF_NATIVE_SCALE_PRESET, preset == null ? PRESET_65 : preset).commit();
        }
    }

    public static float getScaleMultiplier(Context context) {
        String p = getScalePreset(context);
        if (PRESET_50.equals(p)) return 0.50f;
        if (PRESET_80.equals(p)) return 0.80f;
        if (PRESET_100.equals(p)) return 1.00f;
        return 0.65f;
    }

    public static String describeScalePreset(String preset) {
        if (PRESET_50.equals(preset)) return "Медленно (0.50×)";
        if (PRESET_80.equals(preset)) return "Средне (0.80×)";
        if (PRESET_100.equals(preset)) return "Сток (1.00×)";
        return "Точный (0.65×)";
    }

    public static void attachToService(InputMethodService service) {
        if (service == null) return;
        CURRENT_IME = new WeakReference<InputMethodService>(service);
        if (service.getWindow() == null) return;
        Window window = service.getWindow().getWindow();
        if (window == null) return;
        Window.Callback current = window.getCallback();
        if (current instanceof ScalingWindowCallback) return;
        ScalingWindowCallback wrapped = new ScalingWindowCallback(service, window, current);
        HOOKED_WINDOWS.put(window, wrapped);
        window.setCallback(wrapped);
    }

    private static final class ScalingWindowCallback implements Window.Callback {
        private final WeakReference<InputMethodService> serviceRef;
        private final WeakReference<Window> windowRef;
        private final Window.Callback delegate;

        private boolean trackingSpace;
        private boolean scalingActive;
        private int activePointerId = MotionEvent.INVALID_POINTER_ID;
        private float anchorX;
        private float anchorY;
        private long downTimeMs;

        ScalingWindowCallback(InputMethodService service, Window window, Window.Callback delegate) {
            this.serviceRef = new WeakReference<InputMethodService>(service);
            this.windowRef = new WeakReference<Window>(window);
            this.delegate = delegate;
        }

        private boolean isInsideBottomSpaceStrip(View decor, float x, float y) {
            if (decor == null || decor.getWidth() <= 0 || decor.getHeight() <= 0) return false;
            View inputArea = decor.findViewById(android.R.id.inputArea);
            View target = (inputArea != null && inputArea.isShown() && inputArea.getHeight() > 0)
                    ? inputArea : decor;
            int[] dLoc = new int[2];
            int[] tLoc = new int[2];
            decor.getLocationInWindow(dLoc);
            target.getLocationInWindow(tLoc);
            float relX = (x - (tLoc[0] - dLoc[0])) / Math.max(1f, target.getWidth());
            float relY = (y - (tLoc[1] - dLoc[1])) / Math.max(1f, target.getHeight());
            return relX >= 0.16f && relX <= 0.84f && relY >= 0.72f && relY <= 1.02f;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            InputMethodService ime = serviceRef.get();
            Window w = windowRef.get();
            if (ime == null || w == null || event == null) {
                return delegate.dispatchTouchEvent(event);
            }
            if (!isNativeScaleEnabled(ime)) {
                trackingSpace = false;
                scalingActive = false;
                return delegate.dispatchTouchEvent(event);
            }
            float scale = getScaleMultiplier(ime);
            if (scale >= 0.99f) {
                trackingSpace = false;
                scalingActive = false;
                return delegate.dispatchTouchEvent(event);
            }

            int action = event.getActionMasked();
            float density = ime.getResources().getDisplayMetrics().density;

            if (action == MotionEvent.ACTION_DOWN) {
                View decor = w.peekDecorView();
                if (isInsideBottomSpaceStrip(decor, event.getX(), event.getY())) {
                    trackingSpace = true;
                    scalingActive = false;
                    activePointerId = event.getPointerId(0);
                    anchorX = event.getX();
                    anchorY = event.getY();
                    downTimeMs = SystemClock.uptimeMillis();
                } else {
                    trackingSpace = false;
                    scalingActive = false;
                }
                return delegate.dispatchTouchEvent(event);
            }

            if (trackingSpace && event.getPointerCount() == 1) {
                int idx = event.findPointerIndex(activePointerId);
                if (idx >= 0) {
                    float rawX = event.getX(idx);
                    float rawY = event.getY(idx);
                    float dx = rawX - anchorX;
                    float dy = rawY - anchorY;
                    if (!scalingActive) {
                        float distDp = (float) Math.hypot(dx, dy) / Math.max(1f, density);
                        long elapsed = SystemClock.uptimeMillis() - downTimeMs;
                        if (distDp >= 10f || elapsed >= 220L) {
                            scalingActive = true;
                        }
                    }
                    if (scalingActive && (action == MotionEvent.ACTION_MOVE
                            || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                        float scaleY = scale * 0.72f;
                        float scaledX = anchorX + dx * scale;
                        float scaledY = anchorY + dy * scaleY;
                        MotionEvent scaled = MotionEvent.obtain(event);
                        scaled.offsetLocation(scaledX - rawX, scaledY - rawY);
                        try {
                            return delegate.dispatchTouchEvent(scaled);
                        } finally {
                            scaled.recycle();
                            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                                trackingSpace = false;
                                scalingActive = false;
                                activePointerId = MotionEvent.INVALID_POINTER_ID;
                            }
                        }
                    }
                }
            }

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                    || event.getPointerCount() > 1) {
                trackingSpace = false;
                scalingActive = false;
            }
            return delegate.dispatchTouchEvent(event);
        }

        @Override public boolean dispatchKeyEvent(KeyEvent e) { return delegate.dispatchKeyEvent(e); }
        @Override public boolean dispatchKeyShortcutEvent(KeyEvent e) { return delegate.dispatchKeyShortcutEvent(e); }
        @Override public boolean dispatchTrackballEvent(MotionEvent e) { return delegate.dispatchTrackballEvent(e); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) { return delegate.dispatchGenericMotionEvent(e); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent e) { return delegate.dispatchPopulateAccessibilityEvent(e); }
        @Override public View onCreatePanelView(int f) { return delegate.onCreatePanelView(f); }
        @Override public boolean onCreatePanelMenu(int f, Menu m) { return delegate.onCreatePanelMenu(f, m); }
        @Override public boolean onPreparePanel(int f, View v, Menu m) { return delegate.onPreparePanel(f, v, m); }
        @Override public boolean onMenuOpened(int f, Menu m) { return delegate.onMenuOpened(f, m); }
        @Override public boolean onMenuItemSelected(int f, MenuItem i) { return delegate.onMenuItemSelected(f, i); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams a) { delegate.onWindowAttributesChanged(a); }
        @Override public void onContentChanged() { delegate.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean h) { delegate.onWindowFocusChanged(h); }
        @Override public void onAttachedToWindow() { delegate.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { delegate.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int f, Menu m) { delegate.onPanelClosed(f, m); }
        @Override public boolean onSearchRequested() { return delegate.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent e) { return delegate.onSearchRequested(e); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback c) { return delegate.onWindowStartingActionMode(c); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback c, int t) { return delegate.onWindowStartingActionMode(c, t); }
        @Override public void onActionModeStarted(ActionMode m) { delegate.onActionModeStarted(m); }
        @Override public void onActionModeFinished(ActionMode m) { delegate.onActionModeFinished(m); }
    }
}
