package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.widget.Toast;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.InputConnection;
import android.widget.ImageView;

import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;
import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/**
 * PixelBoard 1.4.2-voice-step4:
 * - Pure native trackpad speed scaler (approved in 24330.mp4 / 24333.jpg).
 *   NO fake overlay card. Leaves Gboard's native lock icon, magnifier lens, selection & inertia 100% intact.
 * - Window-level toolbar mic tap interception BEFORE Gboard's SoftKeyboardView processes the touch:
 *   when Govorun 2 is selected (or actively listening), taps on the header mic button are swallowed
 *   and routed directly to ReikoVoiceRouter.toggleGovorunDictation(ime), preventing stock Google Voice IME.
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
    private static volatile WeakReference<View> LIVE_MIC_VIEW =
            new WeakReference<View>(null);

    private static volatile long lastMicRegLogMs = 0L;
    private static final Handler SEL_HANDLER = new Handler(Looper.getMainLooper());
    private static final long SELECTION_POLL_MS = 260L;
    private static volatile boolean selectionWatcherActive = false;
    private static volatile boolean trackpadGestureActive = false;

    public static boolean isTrackpadActive() {
        return trackpadGestureActive;
    }
    private static String lastObservedSelection = null;

    // 29.41: Eliminated 260ms perpetual Binder IPC polling (SELECTION_WATCHER); use single debounced Runnable
    private static final Runnable SEL_DEBOUNCE_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            InputMethodService ime = CURRENT_IME.get();
            if (ime != null) {
                checkSelectionNow(ime);
            }
        }
    };

    public static void startSelectionWatcher(final InputMethodService ime) {
        if (ime == null) return;
        CURRENT_IME = new WeakReference<InputMethodService>(ime);
        selectionWatcherActive = true;
    }

    public static void stopSelectionWatcher() {
        selectionWatcherActive = false;
        lastObservedSelection = null;
        SEL_HANDLER.removeCallbacks(SEL_DEBOUNCE_RUNNABLE);
    }

    public static void onUpdateSelection(final InputMethodService ime) {
        if (ime == null || ReikoVoiceRouter.isGovorunListening()) return;
        CURRENT_IME = new WeakReference<InputMethodService>(ime);
        SEL_HANDLER.removeCallbacks(SEL_DEBOUNCE_RUNNABLE);
        SEL_HANDLER.postDelayed(SEL_DEBOUNCE_RUNNABLE, 180L);
    }

    private static void checkSelectionNow(InputMethodService ime) {
        if (ime == null || ReikoVoiceRouter.isGovorunListening() || ReikoBackspace2dController.isActive() || trackpadGestureActive) return;
        try {
            InputConnection ic = ime.getCurrentInputConnection();
            CharSequence sel = ic != null ? ic.getSelectedText(0) : null;
            String selStr = (sel != null) ? sel.toString() : null;
            if (selStr != null && !selStr.trim().isEmpty()) {
                Window w = ime.getWindow() != null ? ime.getWindow().getWindow() : null;
                View decor = w != null ? w.peekDecorView() : null;
                if (decor != null && isClipboardPanelVisibleStatic(decor, 0)) {
                    if (lastObservedSelection != null) {
                        lastObservedSelection = null;
                        ReikoAiFloatingOverlay.onSelectionCleared();
                    }
                    return;
                }
                if (!selStr.equals(lastObservedSelection)) {
                    lastObservedSelection = selStr;
                    ReikoAiFloatingOverlay.showSelectionBadge(ime, selStr);
                }
            } else if (lastObservedSelection != null) {
                lastObservedSelection = null;
                ReikoAiFloatingOverlay.onSelectionCleared();
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isClipboardPanelVisibleStatic(View view, int depth) {
        if (view == null || view.getVisibility() != View.VISIBLE || depth > 3) return false;
        String clsName = view.getClass().getName();
        if (clsName != null && (clsName.indexOf("Clipboard") >= 0 || clsName.indexOf("clipboard") >= 0)) return true;
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            int count = Math.min(vg.getChildCount(), 12);
            for (int i = 0; i < count; i++) {
                if (isClipboardPanelVisibleStatic(vg.getChildAt(i), depth + 1)) return true;
            }
        }
        return false;
    }

    public static boolean isWindowHooked() {
        return !HOOKED_WINDOWS.isEmpty();
    }

    public static JSONObject describeLiveMicView() {
        JSONObject o = new JSONObject();
        try {
            View v = LIVE_MIC_VIEW.get();
            if (v == null) {
                o.put("present", false);
                return o;
            }
            o.put("present", true);
            o.put("class", v.getClass().getSimpleName());
            o.put("shown", v.isShown());
            o.put("attached", v.isAttachedToWindow());
            o.put("w", v.getWidth());
            o.put("h", v.getHeight());
            int id = v.getId();
            if (id != View.NO_ID) {
                try { o.put("res", v.getResources().getResourceEntryName(id)); } catch (Throwable ignored) {}
            }
            int[] loc = new int[2];
            v.getLocationOnScreen(loc);
            JSONArray r = new JSONArray();
            r.put(loc[0]).put(loc[1]).put(loc[0] + v.getWidth()).put(loc[1] + v.getHeight());
            o.put("rect_screen", r);
        } catch (Throwable ignored) {}
        return o;
    }

    public static void registerLiveMicView(View micView) {
        if (micView == null) return;
        LIVE_MIC_VIEW = new WeakReference<View>(micView);
        long now = SystemClock.uptimeMillis();
        if (lastMicRegLogMs == 0L || now - lastMicRegLogMs > 60000L) {
            lastMicRegLogMs = now;
            ReikoVoiceLogger.incMicReg();
            ReikoVoiceLogger.logEvent(micView.getContext(), "MIC_REG", "registered", describeLiveMicView());
        }
        InputMethodService existing = CURRENT_IME.get();
        if (existing != null) {
            tryAttachWindowNow(existing);
            return;
        }
        Context c = micView.getContext();
        int guard = 0;
        while (c instanceof ContextWrapper && guard++ < 12) {
            if (c instanceof InputMethodService) {
                attachToService((InputMethodService) c);
                return;
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
    }
    private static final WeakHashMap<Window, ScalingWindowCallback> HOOKED_WINDOWS =
            new WeakHashMap<Window, ScalingWindowCallback>();

    private GboardTrackpadRuntime() {}

    public static InputMethodService getCurrentIme() {
        return CURRENT_IME.get();
    }

    public static View getLiveMicView() {
        return LIVE_MIC_VIEW.get();
    }

    public static InputConnection getCurrentInputConnection() {
        InputMethodService ime = CURRENT_IME.get();
        return ime != null ? ime.getCurrentInputConnection() : null;
    }

    // Compatibility shims for base repo callers (GboardGovorunVoiceSettingsFeature & migration guard).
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
        if (prefs != null) prefs.edit().putBoolean(PREF_NATIVE_SCALE_ENABLED, enabled).apply();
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
            prefs.edit().putString(PREF_NATIVE_SCALE_PRESET, preset == null ? PRESET_65 : preset).apply();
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

    public static void attachToService(final InputMethodService service) {
        if (service == null) return;
        CURRENT_IME = new WeakReference<InputMethodService>(service);
        startSelectionWatcher(service);
        if (!tryAttachWindowNow(service)) {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() { tryAttachWindowNow(service); }
            });
        }
    }

    private static boolean tryAttachWindowNow(InputMethodService service) {
        if (service == null || service.getWindow() == null) return false;
        Window window = service.getWindow().getWindow();
        if (window == null) return false;
        Window.Callback current = window.getCallback();
        if (current instanceof ScalingWindowCallback) return true;
        ScalingWindowCallback wrapped = new ScalingWindowCallback(service, window, current);
        HOOKED_WINDOWS.put(window, wrapped);
        window.setCallback(wrapped);
        ReikoVoiceLogger.incWinHook();
        try {
            ReikoVoiceLogger.logEvent(service, "WIN_HOOK", "attached", new JSONObject().put("ime", service.getClass().getSimpleName()));
            String activeEng = com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.getActiveEngine(service);
            // 29.28 Cold Conveyor: Never cold-preload GigaAM (~740 MB) at keyboard attach when TinyASR is active!
            if (com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings.ENGINE_GIGAAM.equals(activeEng)) {
                ReikoGigaAmEngine.prewarmAsync(service);
            }
        } catch (Throwable ignored) {}
        return true;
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
        private float actRawX;
        private float actRawY;
        private float actScaledX;
        private float actScaledY;
        private long downTimeMs;

        private static final long MIC_LONG_PRESS_MS = 450L;
        private final Handler micHandler = new Handler(Looper.getMainLooper());
        private boolean interceptingMic;
        private boolean micPassThroughLongPress;
        private boolean micLongPressFired;
        private boolean micListeningAtDown;
        private int micGestureMode; // 0 = tap, 1 = swipe-left cancel, 2 = swipe-up improve
        private boolean micGestureArmed;
        private float micDownX;
        private float micDownY;
        private WeakReference<View> lastMicView = new WeakReference<View>(null);
        private final Runnable selectionCheckRunnable = new Runnable() {
            @Override
            public void run() {
                InputMethodService ime = serviceRef.get();
                Window w = windowRef.get();
                if (ime == null || w == null || ReikoVoiceRouter.isGovorunListening()) return;
                try {
                    InputConnection ic = ime.getCurrentInputConnection();
                    CharSequence sel = ic != null ? ic.getSelectedText(0) : null;
                    if (sel != null && sel.toString().trim().length() > 0) {
                        View decor = w.peekDecorView();
                        if (decor != null && isClipboardPanelVisible(decor, 0)) {
                            ReikoAiFloatingOverlay.onSelectionCleared();
                            return;
                        }
                        ReikoAiFloatingOverlay.showSelectionBadge(ime, sel.toString());
                    } else {
                        ReikoAiFloatingOverlay.onSelectionCleared();
                    }
                } catch (Throwable ignored) {}
            }
        };
        private final Runnable micLongPressRunnable = new Runnable() {
            @Override
            public void run() {
                // 29.15: Hold-to-talk smart dictation (И✨): hold mic while speaking, release to stop & AI-improve.
                InputMethodService ime = serviceRef.get();
                if (ime == null || !interceptingMic || micListeningAtDown) return;
                if (ReikoVoiceRouter.isGovorunListening()) return;
                micLongPressFired = true;
                ReikoVoiceRouter.startHoldToTalkSmartDictation(ime);
                ReikoAiFloatingOverlay.updateSwipeUpHoldLock(ime, micDownX, micDownY, 0f, false);
                refreshGovorunBadge(lastMicView.get(), ime);
            }
        };

        ScalingWindowCallback(InputMethodService service, Window window, Window.Callback delegate) {
            this.serviceRef = new WeakReference<InputMethodService>(service);
            this.windowRef = new WeakReference<Window>(window);
            this.delegate = delegate;
        }

        private boolean dispatchWithTelemetry(InputMethodService ime, int action, long startMs, MotionEvent event) {
            boolean res = delegate.dispatchTouchEvent(event);
            ReikoUiTelemetry.recordTouchDispatchTime(ime, action, SystemClock.uptimeMillis() - startMs);
            return res;
        }

        private boolean isClipboardPanelVisible(View view, int depth) {
            if (view == null || view.getVisibility() != View.VISIBLE || depth > 5) {
                return false;
            }
            String cls = view.getClass().getSimpleName();
            if (cls != null && cls.toLowerCase(java.util.Locale.US).contains("clipboard")) {
                return true;
            }
            int id = view.getId();
            if (id != View.NO_ID) {
                try {
                    String entry = view.getResources().getResourceEntryName(id);
                    if (entry != null && entry.toLowerCase(java.util.Locale.US).contains("clipboard")) {
                        return true;
                    }
                } catch (Throwable ignored) {}
            }
            if (view instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) view;
                int count = Math.min(vg.getChildCount(), 20);
                for (int i = 0; i < count; i++) {
                    if (isClipboardPanelVisible(vg.getChildAt(i), depth + 1)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean isInTopRightMicZone(View decor, View searchRoot, int[] dLoc, int areaTop, int areaHeight, float x, float y) {
            if (searchRoot == null || areaHeight <= 0 || searchRoot.getWidth() <= 0) return false;
            int[] sLoc = new int[2];
            searchRoot.getLocationInWindow(sLoc);
            float relX = (x - (sLoc[0] - dLoc[0])) / Math.max(1f, (float) searchRoot.getWidth());
            float relY = (y - areaTop) / Math.max(1f, (float) areaHeight);
            // Strictly the top-right toolbar corner where Gboard/PixelBoard puts the mic button
            return relX >= 0.80f && relX <= 1.00f && relY >= -0.02f && relY <= 0.26f;
        }

        private boolean shouldInterceptGovorunMic(Context ctx) {
            // 29.35: Hard-block Google Voice Input pass-through — always route mic touches to ReiPixelBoard.
            return true;
        }

        private View findToolbarMicView(View root, View inputArea, int[] decorLoc, int areaTop, int areaHeight) {
            if (root == null || !root.isShown()) return null;
            View foundById = findMicByIdRecursive(root, decorLoc, areaTop, areaHeight);
            if (foundById != null) return foundById;
            return findMicByDescRecursive(root, decorLoc, areaTop, areaHeight);
        }

        private boolean isInHeaderStrip(View v, int[] decorLoc, int areaTop, int areaHeight) {
            if (v == null || !v.isShown() || v.getWidth() <= 0 || v.getHeight() <= 0) return false;
            if (areaHeight <= 0) return true;
            int[] loc = new int[2];
            v.getLocationInWindow(loc);
            int relCenterY = (loc[1] - decorLoc[1]) + v.getHeight() / 2 - areaTop;
            // Top toolbar strip only (never hijack keys in the letter grid)
            return relCenterY >= -16 && relCenterY <= (int) (areaHeight * 0.34f);
        }

        private View findMicByIdRecursive(View view, int[] decorLoc, int areaTop, int areaHeight) {
            if (view == null || view.getVisibility() != View.VISIBLE) return null;
            int id = view.getId();
            if (id != View.NO_ID) {
                try {
                    String name = view.getResources().getResourceEntryName(id);
                    if (("key_pos_header_power_key".equals(name)
                            || "key_pos_header_voice_input".equals(name)
                            || "mic_button".equals(name)
                            || "voice_input_button".equals(name))
                            && isInHeaderStrip(view, decorLoc, areaTop, areaHeight)) {
                        return view;
                    }
                } catch (Resources.NotFoundException ignored) {
                } catch (Throwable ignored) {
                }
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = group.getChildCount() - 1; i >= 0; i--) {
                    View hit = findMicByIdRecursive(group.getChildAt(i), decorLoc, areaTop, areaHeight);
                    if (hit != null) return hit;
                }
            }
            return null;
        }

        private View findMicByDescRecursive(View view, int[] decorLoc, int areaTop, int areaHeight) {
            if (view == null || view.getVisibility() != View.VISIBLE) return null;
            CharSequence descCs = view.getContentDescription();
            if (descCs != null && descCs.length() > 0 && isInHeaderStrip(view, decorLoc, areaTop, areaHeight)) {
                String d = descCs.toString().toLowerCase();
                if ((d.contains("голос") || d.contains("микроф") || d.contains("voice")
                        || d.contains("dictat") || d.contains("mic"))
                        && !d.contains("настрой") && !d.contains("settings")
                        && !d.contains("удалить") && !d.contains("закрыть")) {
                    if (view.getWidth() < 320 && view.getHeight() < 320) {
                        return view;
                    }
                }
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = group.getChildCount() - 1; i >= 0; i--) {
                    View hit = findMicByDescRecursive(group.getChildAt(i), decorLoc, areaTop, areaHeight);
                    if (hit != null) return hit;
                }
            }
            return null;
        }

        private boolean isTouchInsideView(View decor, View target, MotionEvent event, float slopPx) {
            if (target == null || !target.isShown() || event == null) return false;
            int[] sLoc = new int[2];
            target.getLocationOnScreen(sLoc);
            float rx = event.getRawX();
            float ry = event.getRawY();
            if (rx >= sLoc[0] - slopPx && rx <= sLoc[0] + target.getWidth() + slopPx
                    && ry >= sLoc[1] - slopPx && ry <= sLoc[1] + target.getHeight() + slopPx) {
                return true;
            }
            if (decor == null) return false;
            int[] dLoc = new int[2];
            int[] tLoc = new int[2];
            decor.getLocationInWindow(dLoc);
            target.getLocationInWindow(tLoc);
            float left = (tLoc[0] - dLoc[0]) - slopPx;
            float top = (tLoc[1] - dLoc[1]) - slopPx;
            float right = left + target.getWidth() + slopPx * 2f;
            float bottom = top + target.getHeight() + slopPx * 2f;
            float x = event.getX();
            float y = event.getY();
            return x >= left && x <= right && y >= top && y <= bottom;
        }

        private android.animation.AnimatorSet micPulseAnim;
        private View micPulseTarget;

        private void updateMicPulseAnimation(ImageView iv, boolean active) {
            if (iv == null) return;
            if (active) {
                if (micPulseAnim != null && micPulseAnim.isRunning() && micPulseTarget == iv) {
                    return;
                }
                stopMicPulseAnimation();
                android.animation.ObjectAnimator sx = android.animation.ObjectAnimator.ofFloat(iv, "scaleX", 0.94f, 1.12f);
                sx.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                sx.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                android.animation.ObjectAnimator sy = android.animation.ObjectAnimator.ofFloat(iv, "scaleY", 0.94f, 1.12f);
                sy.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                sy.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                android.animation.ObjectAnimator al = android.animation.ObjectAnimator.ofFloat(iv, "alpha", 0.72f, 1.0f);
                al.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                al.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                android.animation.AnimatorSet set = new android.animation.AnimatorSet();
                set.playTogether(sx, sy, al);
                set.setDuration(680L);
                set.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
                set.start();
                micPulseAnim = set;
                micPulseTarget = iv;
            } else {
                stopMicPulseAnimation();
                iv.setScaleX(1f);
                iv.setScaleY(1f);
                iv.setAlpha(1f);
            }
        }

        private void stopMicPulseAnimation() {
            if (micPulseAnim != null) {
                try {
                    micPulseAnim.cancel();
                } catch (Throwable ignored) {}
                micPulseAnim = null;
            }
            if (micPulseTarget != null) {
                micPulseTarget.setScaleX(1f);
                micPulseTarget.setScaleY(1f);
                micPulseTarget.setAlpha(1f);
                micPulseTarget = null;
            }
        }

        private void refreshGovorunBadge(View micView, Context ctx) {
            if (micView == null || ctx == null) return;
            try {
                ImageView iv = findFirstImageView(micView);
                if (iv == null) return;
                String engine = GboardVoiceSelectorSettings.getActiveEngine(ctx);
                if (!GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(engine)
                        && !GboardVoiceSelectorSettings.ENGINE_GIGAAM.equals(engine)
                        && !GboardVoiceSelectorSettings.ENGINE_TINYASR.equals(engine)) {
                    stopMicPulseAnimation();
                    ReikoAiFloatingOverlay.setMicPulseOverlayVisible(getCurrentIme(), false);
                    return;
                }
                boolean active = ReikoVoiceRouter.isGovorunListening();
                iv.clearColorFilter();
                iv.setImageTintList(null);
                Drawable cur = iv.getDrawable();
                if (!(ReikoMicBadgeFactory.isCustomBadgeDrawable(cur)
                        && engine.equals(ReikoMicBadgeFactory.getBadgeEngine(cur))
                        && ReikoMicBadgeFactory.isBadgeActive(cur) == active)) {
                    Drawable badge = ReikoMicBadgeFactory.createMicIcon(ctx, engine, active);
                    iv.setImageDrawable(badge);
                }
                boolean tapPulse = ReikoVoiceRouter.isTapToggleListening();
                updateMicPulseAnimation(iv, tapPulse);
                ReikoAiFloatingOverlay.setMicPulseOverlayVisible(getCurrentIme(), tapPulse);
            } catch (Throwable ignored) {
            }
        }

        private ImageView findFirstImageView(View view) {
            ImageView named = findIconImageViewByName(view);
            if (named != null) return named;
            ImageView withDrawable = findVisibleImageView(view, true);
            if (withDrawable != null) return withDrawable;
            return findVisibleImageView(view, false);
        }

        private ImageView findIconImageViewByName(View view) {
            if (view == null || view.getVisibility() != View.VISIBLE) return null;
            if (view instanceof ImageView) {
                int id = view.getId();
                if (id != View.NO_ID) {
                    try {
                        String name = view.getResources().getResourceEntryName(id);
                        if ("icon".equals(name) || (name != null && name.contains("icon"))) {
                            return (ImageView) view;
                        }
                    } catch (Throwable ignored) {}
                }
            }
            if (view instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) view;
                for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                    ImageView iv = findIconImageViewByName(vg.getChildAt(i));
                    if (iv != null) return iv;
                }
            }
            return null;
        }

        private ImageView findVisibleImageView(View view, boolean requireDrawable) {
            if (view == null || view.getVisibility() != View.VISIBLE) return null;
            if (view instanceof ImageView) {
                ImageView iv = (ImageView) view;
                if (!requireDrawable || iv.getDrawable() != null) return iv;
                return null;
            }
            if (view instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) view;
                for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                    ImageView iv = findVisibleImageView(vg.getChildAt(i), requireDrawable);
                    if (iv != null) return iv;
                }
            }
            return null;
        }

        private boolean isTouchOnRealSpacebar(View root, int[] dLoc, float x, float y) {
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
                    if (name != null && (name.contains("space") || name.equals("key_pos_space"))) {
                        return true;
                    }
                } catch (Throwable ignored) {}
            }
            CharSequence desc = root.getContentDescription();
            if (desc != null) {
                String s = desc.toString().toLowerCase();
                if (s.equals("space") || s.equals("пробел") || s.contains("space bar")) {
                    return true;
                }
            }
            if (root instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) root;
                for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                    if (isTouchOnRealSpacebar(vg.getChildAt(i), dLoc, x, y)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean isInsideBottomSpaceStrip(View decor, float x, float y) {
            if (decor == null || decor.getWidth() <= 0 || decor.getHeight() <= 0) return false;
            View inputArea = decor.findViewById(android.R.id.inputArea);
            if (inputArea == null || !inputArea.isShown() || inputArea.getHeight() <= 0) return false;
            int[] dLoc = new int[2];
            decor.getLocationInWindow(dLoc);
            // Strictly match ONLY the actual spacebar key (id contains "space" or contentDescription "space"/"пробел").
            // Never matches Hold-and-drag-to-customize tiles (Theme/Undo/Settings/Resize/etc.).
            return isTouchOnRealSpacebar(inputArea, dLoc, x, y);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            InputMethodService ime = serviceRef.get();
            Window w = windowRef.get();
            if (ime == null || w == null || event == null) {
                return delegate.dispatchTouchEvent(event);
            }

            int action = event.getActionMasked();
            float density = ime.getResources().getDisplayMetrics().density;
            View decor = w.peekDecorView();
            boolean __reikoDiagTouch = ReikoScreenDebugStore.isEnabled(ime);
            long __reikoDispatchStartMs = __reikoDiagTouch ? SystemClock.uptimeMillis() : 0L;
            if (__reikoDiagTouch) {
                if (action == MotionEvent.ACTION_DOWN && event.getPointerCount() == 1) {
                    ReikoUiTelemetry.onWindowTouchDown(ime, decor, event);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    ReikoUiTelemetry.onWindowTouchUp(ime, decor, event, action == MotionEvent.ACTION_CANCEL);
                }
            }

            // 0. Pass touches directly to floating И✨ / ↺ / menu overlays without interfering
            if (!interceptingMic && decor != null && ReikoAiFloatingOverlay.isTouchInsideOverlay(decor, event)) {
                return delegate.dispatchTouchEvent(event);
            }

            // 0.5. 29.55: 2D Backspace swipe-delete (left by words + up by lines)
            if (!interceptingMic && !trackingSpace && decor != null
                    && ReikoBackspace2dController.onTouchEvent(ime, decor, delegate, event)) {
                return true;
            }

            // 1. Window-level Govorun 2 / GigaAM mic intercept (runs BEFORE native trackpad check & BEFORE Gboard SoftKeyboardView)
            if (interceptingMic) {
                if (action == MotionEvent.ACTION_MOVE) {
                    float dxDp = (event.getX() - micDownX) / Math.max(1f, density);
                    float dyDp = (event.getY() - micDownY) / Math.max(1f, density);
                    float moveDp = (float) Math.hypot(dxDp, dyDp);
                    if (moveDp > 18f) {
                        micHandler.removeCallbacks(micLongPressRunnable);
                    }
                    // 29.42: Telegram-style swipe up to lock Hold-to-GigaAM hands-free (2 min)
                    if (micLongPressFired && ReikoVoiceRouter.isHoldSmartActive() && !ReikoVoiceRouter.isHoldSmartLocked()) {
                        float progress = Math.max(0f, Math.min(1f, (-dyDp - 8f) / 44f));
                        boolean armed = dyDp <= -52f;
                        if (armed) {
                            ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_STOP);
                            ReikoVoiceRouter.lockHoldSmartDictation();
                            ReikoAiFloatingOverlay.updateSwipeUpHoldLock(ime, micDownX, micDownY, 1f, true);
                            micHandler.postDelayed(() -> ReikoAiFloatingOverlay.hideGestureOverlays(), 320L);
                        } else {
                            ReikoAiFloatingOverlay.updateSwipeUpHoldLock(ime, micDownX, micDownY, progress, false);
                        }
                        return true;
                    }
                    if (micListeningAtDown && ReikoVoiceRouter.isGovorunListening()) {
                        if (micGestureMode == 0) {
                            if (dxDp < -16f && Math.abs(dxDp) >= Math.abs(dyDp)) {
                                micGestureMode = 1;
                            } else if (dyDp < -16f && Math.abs(dyDp) > Math.abs(dxDp)) {
                                micGestureMode = 2;
                            }
                        }
                        if (micGestureMode == 1) {
                            // 0925-24: ergonomic -78dp swipe-left cancel threshold + HAPTIC_CANCEL
                            float progress = Math.max(0f, Math.min(1f, (-dxDp - 16f) / 62f));
                            boolean armed = dxDp <= -78f;
                            if (armed && !micGestureArmed) {
                                ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_CANCEL);
                            }
                            micGestureArmed = armed;
                            ReikoAiFloatingOverlay.updateSwipeLeftCancel(ime, micDownX, micDownY, progress, armed);
                        } else if (micGestureMode == 2) {
                            float progress = Math.max(0f, Math.min(1f, (-dyDp - 18f) / 34f));
                            boolean armed = dyDp <= -52f;
                            if (armed && !micGestureArmed) {
                                ReikoVoicePillOverlay.haptic(ime, ReikoVoicePillOverlay.HAPTIC_STOP);
                            }
                            micGestureArmed = armed;
                            ReikoAiFloatingOverlay.updateSwipeUpImprove(ime, micDownX, micDownY, progress, armed);
                        }
                    }
                    return true;
                }
                if (action == MotionEvent.ACTION_UP) {
                    micHandler.removeCallbacks(micLongPressRunnable);
                    interceptingMic = false;
                    boolean wasLong = micLongPressFired;
                    micLongPressFired = false;
                    int gMode = micGestureMode;
                    boolean gArmed = micGestureArmed;
                    micGestureMode = 0;
                    micGestureArmed = false;
                    micListeningAtDown = false;
                    ReikoAiFloatingOverlay.hideGestureOverlays();
                    if (gMode == 1 && gArmed) {
                        ReikoVoiceRouter.cancelActiveDictation();
                        refreshGovorunBadge(lastMicView.get(), ime);
                    } else if (gMode == 2 && gArmed) {
                        ReikoVoiceRouter.stopGovorunDictationAndImprove();
                        refreshGovorunBadge(lastMicView.get(), ime);
                    } else if (wasLong && ReikoVoiceRouter.isHoldSmartActive() && !ReikoVoiceRouter.isHoldSmartLocked()) {
                        ReikoVoiceRouter.stopHoldToTalkSmartDictation();
                        refreshGovorunBadge(lastMicView.get(), ime);
                    } else if (gMode == 0 && !wasLong) {
                        float distDp = (float) Math.hypot(event.getX() - micDownX, event.getY() - micDownY)
                                / Math.max(1f, density);
                        try {
                            ReikoVoiceLogger.logEvent(ime, "WIN_UP", "mic_up", new JSONObject().put("dist_dp", Math.round(distDp)));
                        } catch (Throwable ignored) {}
                        if (distDp <= 28f) {
                            ReikoVoiceRouter.toggleGovorunDictation(ime);
                            refreshGovorunBadge(lastMicView.get(), ime);
                        }
                    }
                    return true;
                }
                if (action == MotionEvent.ACTION_CANCEL) {
                    micHandler.removeCallbacks(micLongPressRunnable);
                    boolean wasLong = micLongPressFired;
                    interceptingMic = false;
                    micLongPressFired = false;
                    micGestureMode = 0;
                    micGestureArmed = false;
                    micListeningAtDown = false;
                    ReikoAiFloatingOverlay.hideGestureOverlays();
                    if (wasLong && ReikoVoiceRouter.isHoldSmartActive() && !ReikoVoiceRouter.isHoldSmartLocked()) {
                        ReikoVoiceRouter.stopHoldToTalkSmartDictation();
                        refreshGovorunBadge(lastMicView.get(), ime);
                    }
                    return true;
                }
                return true;
            }

            if (micPassThroughLongPress) {
                if (action == MotionEvent.ACTION_MOVE) {
                    float moveDp = (float) Math.hypot(event.getX() - micDownX, event.getY() - micDownY)
                            / Math.max(1f, density);
                    if (moveDp > 18f) {
                        micPassThroughLongPress = false;
                        micHandler.removeCallbacks(micLongPressRunnable);
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    micPassThroughLongPress = false;
                    micHandler.removeCallbacks(micLongPressRunnable);
                    if (micLongPressFired) {
                        micLongPressFired = false;
                        return true;
                    }
                }
            }

            if (action == MotionEvent.ACTION_DOWN && event.getPointerCount() == 1 && decor != null) {
                View inputArea = decor.findViewById(android.R.id.inputArea);
                View searchRoot = (inputArea != null && inputArea.isShown() && inputArea.getHeight() > 0)
                        ? inputArea : decor;
                int[] dLoc = new int[2];
                int[] aLoc = new int[2];
                decor.getLocationInWindow(dLoc);
                searchRoot.getLocationInWindow(aLoc);
                int areaTop = aLoc[1] - dLoc[1];
                int areaHeight = searchRoot.getHeight();

                boolean clipboardVisible = isClipboardPanelVisible(searchRoot, 0);
                boolean hitMic = false;
                if (!clipboardVisible) {
                    View mic = LIVE_MIC_VIEW.get();
                    if (mic == null || !mic.isAttachedToWindow() || !mic.isShown()) {
                        mic = findToolbarMicView(searchRoot, searchRoot, dLoc, areaTop, areaHeight);
                    }
                    if (mic != null) {
                        lastMicView = new WeakReference<View>(mic);
                        refreshGovorunBadge(mic, ime);
                        hitMic = isTouchInsideView(decor, mic, event, 10f * density);
                    } else if (isInTopRightMicZone(decor, searchRoot, dLoc, areaTop, areaHeight, event.getX(), event.getY())) {
                        hitMic = true;
                    }
                }
                if (hitMic) {
                    micLongPressFired = false;
                    micListeningAtDown = ReikoVoiceRouter.isGovorunListening();
                    micGestureMode = 0;
                    micGestureArmed = false;
                    micDownX = event.getX();
                    micDownY = event.getY();
                    micHandler.removeCallbacks(micLongPressRunnable);
                    micHandler.postDelayed(micLongPressRunnable, MIC_LONG_PRESS_MS);
                    if (shouldInterceptGovorunMic(ime)) {
                        interceptingMic = true;
                        micPassThroughLongPress = false;
                        trackingSpace = false;
                        scalingActive = false;
                        return true;
                    } else {
                        micPassThroughLongPress = true;
                    }
                }
            }

            // 2. Native trackpad speed scaling (untouched approved logic)
            if (!isNativeScaleEnabled(ime)) {
                trackingSpace = false;
                scalingActive = false;
                return dispatchWithTelemetry(ime, action, __reikoDispatchStartMs, event);
            }
            float scale = getScaleMultiplier(ime);
            if (scale >= 0.99f) {
                trackingSpace = false;
                scalingActive = false;
                return dispatchWithTelemetry(ime, action, __reikoDispatchStartMs, event);
            }

            if (action == MotionEvent.ACTION_DOWN) {
                if (isInsideBottomSpaceStrip(decor, event.getX(), event.getY())) {
                    trackingSpace = true;
                    scalingActive = false;
                    trackpadGestureActive = true;
                    activePointerId = event.getPointerId(0);
                    anchorX = event.getX();
                    anchorY = event.getY();
                    actRawX = anchorX;
                    actRawY = anchorY;
                    actScaledX = anchorX;
                    actScaledY = anchorY;
                    downTimeMs = SystemClock.uptimeMillis();
                    try {
                        ReikoVoiceLogger.logEvent(ime, "TRACKPAD", "TRACKPAD_SCALE_START",
                                new JSONObject()
                                        .put("x", Math.round(anchorX))
                                        .put("y", Math.round(anchorY))
                                        .put("scale", Math.round(scale * 100.0) / 100.0));
                    } catch (Throwable ignored) {}
                } else {
                    trackingSpace = false;
                    scalingActive = false;
                    trackpadGestureActive = false;
                }
                return dispatchWithTelemetry(ime, action, __reikoDispatchStartMs, event);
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
                            // 29.56: Zero-jump activation point (accumulate deltas from here, no 15px snapback)
                            actRawX = rawX;
                            actRawY = rawY;
                            actScaledX = rawX;
                            actScaledY = rawY;
                        }
                    }
                    if (scalingActive && (action == MotionEvent.ACTION_MOVE
                            || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                        float relDx = rawX - actRawX;
                        float relDy = rawY - actRawY;
                        // 29.56: Vertical deadzone (7dp) + gentler Y scale (0.55x) for precision single-line gliding
                        float vDeadPx = 7f * Math.max(1f, density);
                        float effDy;
                        if (Math.abs(relDy) <= vDeadPx) {
                            effDy = 0f;
                        } else {
                            effDy = Math.signum(relDy) * (Math.abs(relDy) - vDeadPx);
                        }
                        float scaleY = scale * 0.55f;
                        float scaledX = actScaledX + relDx * scale;
                        float scaledY = actScaledY + effDy * scaleY;
                        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[] { new MotionEvent.PointerProperties() };
                        event.getPointerProperties(idx, props[0]);
                        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[] { new MotionEvent.PointerCoords() };
                        event.getPointerCoords(idx, coords[0]);
                        coords[0].x = scaledX;
                        coords[0].y = scaledY;
                        MotionEvent scaled = MotionEvent.obtain(
                                event.getDownTime(), event.getEventTime(), event.getAction(),
                                1, props, coords, event.getMetaState(), event.getButtonState(),
                                event.getXPrecision(), event.getYPrecision(), event.getDeviceId(),
                                event.getEdgeFlags(), event.getSource(), event.getFlags());
                        try {
                            boolean res = delegate.dispatchTouchEvent(scaled);
                            if (__reikoDiagTouch) {
                                ReikoUiTelemetry.recordTouchDispatchTime(ime, action, SystemClock.uptimeMillis() - __reikoDispatchStartMs);
                            }
                            return res;
                        } finally {
                            scaled.recycle();
                            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                                trackingSpace = false;
                                scalingActive = false;
                                trackpadGestureActive = false;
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
                trackpadGestureActive = false;
                if (action == MotionEvent.ACTION_UP && !ReikoVoiceRouter.isGovorunListening()) {
                    micHandler.removeCallbacks(selectionCheckRunnable);
                    micHandler.postDelayed(selectionCheckRunnable, 140L);
                }
            }
            boolean __reikoRes = delegate.dispatchTouchEvent(event);
            if (__reikoDiagTouch) {
                ReikoUiTelemetry.recordTouchDispatchTime(ime, action, SystemClock.uptimeMillis() - __reikoDispatchStartMs);
            }
            return __reikoRes;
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
        @Override public void onWindowFocusChanged(boolean h) {
            delegate.onWindowFocusChanged(h);
            if (h) {
                InputMethodService ime = serviceRef.get();
                if (ime != null) startSelectionWatcher(ime);
                micHandler.removeCallbacks(selectionCheckRunnable);
                micHandler.postDelayed(selectionCheckRunnable, 180L);
            } else {
                stopSelectionWatcher();
                ReikoAiFloatingOverlay.hideAll();
                ReikoBackspace2dController.onWindowHidden();
            }
        }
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
