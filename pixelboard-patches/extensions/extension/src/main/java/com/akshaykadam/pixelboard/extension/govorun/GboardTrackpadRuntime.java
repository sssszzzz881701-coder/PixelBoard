package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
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
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Reiko v2.0.0-alpha.3 (Variant 3) Trackpad Runtime:
 * - Strictly scoped spacebar hit-zone so Globe / Comma / Period never trigger trackpad.
 * - Fast, non-linear Apple-style velocity acceleration curve with horizontal line hysteresis.
 * - Crisp per-step ticking haptics (SEGMENT_FREQUENT_TICK on API 34+, CLOCK_TICK fallback) throttled >= 38 ms.
 * - True dual-finger independent selection: left finger moves selectionStart, right finger moves selectionEnd.
 * - Bounded ColorOS 17-safe overlay (<= 55% screen height, never blacks out the whole screen).
 * - 3-finger Undo/Redo disabled by default to avoid ColorOS/typing conflicts.
 */
public final class GboardTrackpadRuntime {
    public static final String PREF_SMOOTH_TRACKPAD = "pref_smooth_trackpad_enabled";
    public static final String PREF_THREE_FINGER_UNDO = "pref_three_finger_undo_enabled";
    public static final String PREF_TRACKPAD_STEP_X_DP = "pref_trackpad_step_x_dp";
    public static final String PREF_TRACKPAD_STEP_Y_DP = "pref_trackpad_step_y_dp";
    private static final float TWO_FINGER_ACTIVATE_SLOP_DP = 12f;

    // Activation gates: strictly spacebar only (bottom row, center band — excludes Globe/Emoji/Comma/Period)
    private static final float SPACE_MIN_REL_X = 0.29f;
    private static final float SPACE_MAX_REL_X = 0.71f;
    private static final float SPACE_MIN_REL_Y = 0.85f;
    private static final float SPACE_MAX_REL_Y = 0.985f;

    private static final long ACTIVATE_HOLD_MS = 260L;
    private static final float SWIPE_ACTIVATE_X_DP = 16f;
    private static final float CANCEL_UP_SLOP_DP = 24f;
    private static final long RAPID_TYPING_COOLDOWN_MS = 120L;

    // Fast, crisp Apple-inspired cursor stepping & velocity curve
    private static final float STEP_X_DP = 7.5f;
    private static final float STEP_Y_DP = 32.0f;
    private static final float MIN_MOVE_DP = 0.35f;
    private static final long HAPTIC_MIN_INTERVAL_MS = 38L;

    private static final WeakHashMap<Window, TrackpadWindowCallback> HOOKED_WINDOWS =
            new WeakHashMap<Window, TrackpadWindowCallback>();

    private GboardTrackpadRuntime() {}

    public static boolean isSmoothTrackpadEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        return prefs != null && prefs.getBoolean(PREF_SMOOTH_TRACKPAD, false);
    }

    public static void setSmoothTrackpadEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) prefs.edit().putBoolean(PREF_SMOOTH_TRACKPAD, enabled).commit();
    }

    public static boolean isThreeFingerUndoEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        return prefs != null && prefs.getBoolean(PREF_THREE_FINGER_UNDO, false);
    }

    public static void setThreeFingerUndoEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) prefs.edit().putBoolean(PREF_THREE_FINGER_UNDO, enabled).commit();
    }

    public static float getStepXDp(Context context) {
        if (context == null) return STEP_X_DP;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        float v = prefs != null ? prefs.getFloat(PREF_TRACKPAD_STEP_X_DP, STEP_X_DP) : STEP_X_DP;
        return Math.max(3.0f, Math.min(24.0f, v));
    }

    public static float getStepYDp(Context context) {
        if (context == null) return STEP_Y_DP;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        float v = prefs != null ? prefs.getFloat(PREF_TRACKPAD_STEP_Y_DP, STEP_Y_DP) : STEP_Y_DP;
        return Math.max(12.0f, Math.min(64.0f, v));
    }

    public static void setStepXDp(Context context, float dp) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) prefs.edit().putFloat(PREF_TRACKPAD_STEP_X_DP, Math.max(3.0f, Math.min(24.0f, dp))).commit();
    }

    public static void setStepYDp(Context context, float dp) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) prefs.edit().putFloat(PREF_TRACKPAD_STEP_Y_DP, Math.max(12.0f, Math.min(64.0f, dp))).commit();
    }

    public static void attachToService(InputMethodService service) {
        if (service == null || service.getWindow() == null) return;
        Window window = service.getWindow().getWindow();
        if (window == null) return;
        Window.Callback current = window.getCallback();
        if (current instanceof TrackpadWindowCallback) return;
        TrackpadWindowCallback wrapped = new TrackpadWindowCallback(service, window, current);
        HOOKED_WINDOWS.put(window, wrapped);
        window.setCallback(wrapped);
    }

    private static final class TrackpadWindowCallback implements Window.Callback {
        private final WeakReference<InputMethodService> serviceRef;
        private final WeakReference<Window> windowRef;
        private final Window.Callback delegate;
        private final Handler handler = new Handler(Looper.getMainLooper());

        private final List<MotionEvent> bufferedEvents = new ArrayList<MotionEvent>();
        private boolean bufferingSpace;
        private boolean trackpadActive;
        private boolean selectionLockedByDoubleTap;
        private boolean selectingDualFinger;

        private int primaryPointerId = MotionEvent.INVALID_POINTER_ID;
        private int secondaryPointerId = MotionEvent.INVALID_POINTER_ID;

        private float downX, downY;
        private float lastPrimaryX, lastPrimaryY;
        private float lastSecondaryX, lastSecondaryY;
        private float accumPrimaryX, accumPrimaryY;
        private float accumSecondaryX;
        private float smoothedVelocity;
        private long lastMoveTimeMs;
        private long lastHapticMs;
        private long lastTwoFingerDownMs;
        private long lastNonSpaceKeyUpMs;

        // Selection range state for dual-edge tracking
        private int selStart = -1;
        private int selEnd = -1;
        private int textLen = -1;
        private int selectionAnchor = -1;

        private View overlayView;
        private LinearLayout actionBarView;
        private boolean stickyAfterLift;
        private float accumSecondaryY;
        private final Runnable stickyAutoHideRunnable = new Runnable() {
            @Override
            public void run() {
                stickyAfterLift = false;
                exitTrackpadSession();
            }
        };
        private boolean threeFingerTracking, threeFingerTriggered;
        private float threeFingerStartX;
        // Direct 2-finger parallel trackpad (no dark overlay box)
        private boolean twoFingerPending;
        private boolean twoFingerActive;
        private int tfId0 = MotionEvent.INVALID_POINTER_ID;
        private int tfId1 = MotionEvent.INVALID_POINTER_ID;
        private float tfStart0X, tfStart0Y, tfStart1X, tfStart1Y;
        private float tfLastCx, tfLastCy;
        private float tfAccumX, tfAccumY;

        private final Runnable activateTrackpadRunnable = new Runnable() {
            @Override
            public void run() {
                InputMethodService ime = serviceRef.get();
                Window w = windowRef.get();
                if (bufferingSpace && ime != null && w != null) {
                    activateTrackpad(ime, w);
                }
            }
        };

        TrackpadWindowCallback(InputMethodService service, Window window, Window.Callback delegate) {
            this.serviceRef = new WeakReference<InputMethodService>(service);
            this.windowRef = new WeakReference<Window>(window);
            this.delegate = delegate;
        }

        private void cancelSpaceLongPress() {
            handler.removeCallbacks(activateTrackpadRunnable);
        }

        private void activateTrackpad(InputMethodService ime, Window w) {
            bufferingSpace = false;
            clearBufferedEvents();
            trackpadActive = true;
            selectingDualFinger = false;
            secondaryPointerId = MotionEvent.INVALID_POINTER_ID;
            handler.removeCallbacks(stickyAutoHideRunnable);
            stickyAfterLift = false;
            accumPrimaryX = 0f;
            accumPrimaryY = 0f;
            accumSecondaryX = 0f;
            accumSecondaryY = 0f;
            smoothedVelocity = 0f;
            lastMoveTimeMs = SystemClock.uptimeMillis();
            View decor = w.peekDecorView();
            if (decor != null) {
                showOverlay(ime, decor);
                int enterHaptic = Build.VERSION.SDK_INT >= 30
                        ? HapticFeedbackConstants.GESTURE_START
                        : HapticFeedbackConstants.KEYBOARD_TAP;
                decor.performHapticFeedback(enterHaptic);
                lastHapticMs = SystemClock.uptimeMillis();
            }
        }

        private void performTickHaptic(Window w) {
            long now = SystemClock.uptimeMillis();
            if (now - lastHapticMs < HAPTIC_MIN_INTERVAL_MS) return;
            lastHapticMs = now;
            if (w == null) return;
            View decor = w.peekDecorView();
            if (decor == null) return;
            int constant = Build.VERSION.SDK_INT >= 34
                    ? HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
                    : HapticFeedbackConstants.CLOCK_TICK;
            decor.performHapticFeedback(constant);
        }

        private static GradientDrawable buildTrackpadCardDrawable(boolean dark, float density) {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(18f * density);
            bg.setColor(dark ? Color.parseColor("#FF202026") : Color.parseColor("#FFE8EAEE"));
            bg.setStroke(Math.max(1, Math.round(1f * density)),
                    dark ? Color.parseColor("#38FFFFFF") : Color.parseColor("#22000000"));
            return bg;
        }

        private void showOverlay(InputMethodService ime, View decor) {
            if (!(decor instanceof ViewGroup)) return;
            ViewGroup root = (ViewGroup) decor;
            int[] bounds = resolveKeyboardOverlayBounds(decor);
            float density = ime.getResources().getDisplayMetrics().density;
            int sideMargin = Math.round(8f * density);
            int topToolbarCut = Math.round(bounds[1] * 0.17f);
            int targetWidth = Math.max(1, bounds[0] - sideMargin * 2);
            int targetHeight = Math.max(1, bounds[1] - topToolbarCut);
            int bottomMargin = bounds[2] + Math.round(4f * density);
            int startMargin = bounds[3] + sideMargin;
            boolean isDarkNow = (ime.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;

            if (overlayView == null || overlayView.getParent() != root) {
                FrameLayout card = new FrameLayout(ime);
                card.setClickable(false);
                card.setFocusable(false);
                card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                card.setBackground(buildTrackpadCardDrawable(isDarkNow, density));
                TextView badge = new TextView(ime);
                badge.setText("Трекпад");
                badge.setTextSize(12f);
                badge.setGravity(Gravity.CENTER);
                badge.setTextColor(isDarkNow ? Color.parseColor("#88FFFFFF") : Color.parseColor("#77000000"));
                FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER);
                card.addView(badge, badgeLp);
                // Zero-jump bottom action bar: always occupies its reserved overlay slot (alpha/INVISIBLE),
                // so the trackpad card NEVER shifts or resizes when Copy/Cut/Paste appear.
                LinearLayout bar = new LinearLayout(ime);
                bar.setOrientation(LinearLayout.HORIZONTAL);
                bar.setGravity(Gravity.CENTER);
                int barPadH = Math.round(6f * density);
                int barPadV = Math.round(4f * density);
                bar.setPadding(barPadH, barPadV, barPadH, barPadV);
                bar.setAlpha(0f);
                bar.setVisibility(View.INVISIBLE);
                bar.setClickable(false);
                addActionPill(ime, bar, "Всё", android.R.id.selectAll, isDarkNow, density);
                addActionPill(ime, bar, "Вырез.", android.R.id.cut, isDarkNow, density);
                addActionPill(ime, bar, "Копир.", android.R.id.copy, isDarkNow, density);
                addActionPill(ime, bar, "Встав.", android.R.id.paste, isDarkNow, density);
                addClosePill(ime, bar, isDarkNow, density);
                FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Math.round(38f * density),
                        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                barLp.bottomMargin = Math.round(6f * density);
                barLp.leftMargin = Math.round(6f * density);
                barLp.rightMargin = Math.round(6f * density);
                card.addView(bar, barLp);
                actionBarView = bar;
                card.setAlpha(0f);
                card.setVisibility(View.GONE);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        targetWidth, targetHeight, Gravity.BOTTOM | Gravity.START);
                lp.leftMargin = startMargin;
                lp.bottomMargin = bottomMargin;
                try {
                    root.addView(card, lp);
                    overlayView = card;
                } catch (Throwable ignored) {
                    return;
                }
            } else {
                ViewGroup.LayoutParams rawLp = overlayView.getLayoutParams();
                if (rawLp instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
                    if (lp.width != targetWidth || lp.height != targetHeight
                            || lp.leftMargin != startMargin || lp.bottomMargin != bottomMargin) {
                        lp.width = targetWidth;
                        lp.height = targetHeight;
                        lp.leftMargin = startMargin;
                        lp.bottomMargin = bottomMargin;
                        overlayView.setLayoutParams(lp);
                    }
                }
                overlayView.setBackground(buildTrackpadCardDrawable(isDarkNow, density));
            }
            overlayView.animate().cancel();
            overlayView.setVisibility(View.VISIBLE);
            overlayView.bringToFront();
            overlayView.animate().alpha(1f).setDuration(80L).start();
        }

        private static int[] resolveKeyboardOverlayBounds(View decor) {
            int decorW = Math.max(1, decor.getWidth());
            int decorH = Math.max(1, decor.getHeight());
            int maxAllowedH = Math.max(1, Math.round(decorH * 0.55f));
            int fallbackH = Math.max(1, Math.round(decorH * 0.32f));

            View best = findBestKeyboardContainer(decor, decorW, decorH, maxAllowedH);
            if (best != null) {
                int[] decorLoc = new int[2];
                int[] bestLoc = new int[2];
                decor.getLocationInWindow(decorLoc);
                best.getLocationInWindow(bestLoc);
                int w = Math.max(1, Math.min(best.getWidth(), decorW));
                int rawH = best.getHeight();
                int h = Math.max(1, Math.min(rawH, maxAllowedH));
                int rawLeft = bestLoc[0] - decorLoc[0];
                int left = Math.max(0, Math.min(rawLeft, Math.max(0, decorW - w)));
                int bottom = Math.max(0, (decorLoc[1] + decorH) - (bestLoc[1] + rawH));
                return new int[] { w, h, bottom, left };
            }
            return new int[] { decorW, Math.min(fallbackH, maxAllowedH), 0, 0 };
        }

        private static View findBestKeyboardContainer(View root, int decorW, int decorH, int maxAllowedH) {
            View inputArea = root.findViewById(android.R.id.inputArea);
            if (inputArea != null && inputArea.isShown()
                    && inputArea.getHeight() > Math.round(decorH * 0.14f)
                    && inputArea.getHeight() <= maxAllowedH
                    && inputArea.getWidth() >= Math.round(decorW * 0.45f)) {
                return inputArea;
            }
            if (!(root instanceof ViewGroup)) return null;
            ViewGroup startGroup = (inputArea instanceof ViewGroup) ? (ViewGroup) inputArea : (ViewGroup) root;
            View best = null;
            int bestScore = 0;
            for (int i = 0; i < startGroup.getChildCount(); i++) {
                View child = startGroup.getChildAt(i);
                if (!child.isShown()) continue;
                int ch = child.getHeight();
                int cw = child.getWidth();
                if (ch <= Math.round(decorH * 0.14f) || cw < Math.round(decorW * 0.40f)) continue;
                if (ch <= maxAllowedH) {
                    int score = cw * ch;
                    if (score > bestScore) { bestScore = score; best = child; }
                } else if (child instanceof ViewGroup) {
                    View nested = findBestKeyboardContainer(child, decorW, decorH, maxAllowedH);
                    if (nested != null) {
                        int nScore = nested.getWidth() * nested.getHeight();
                        if (nScore > bestScore) { bestScore = nScore; best = nested; }
                    }
                }
            }
            return best;
        }

        private void addActionPill(final InputMethodService ime, LinearLayout bar, String label,
                                   final int menuActionId, boolean dark, float density) {
            TextView pill = new TextView(ime);
            pill.setText(label);
            pill.setTextSize(11f);
            pill.setGravity(Gravity.CENTER);
            pill.setTextColor(dark ? Color.parseColor("#FFF2E9EC") : Color.parseColor("#FF1A1618"));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(14f * density);
            bg.setColor(dark ? Color.parseColor("#E632292E") : Color.parseColor("#E6E0D6DA"));
            bg.setStroke(Math.max(1, Math.round(1f * density)),
                    dark ? Color.parseColor("#66C98E9B") : Color.parseColor("#669A6270"));
            pill.setBackground(bg);
            int ph = Math.round(10f * density);
            int pv = Math.round(5f * density);
            pill.setPadding(ph, pv, ph, pv);
            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    InputConnection ic = ime.getCurrentInputConnection();
                    if (ic != null) ic.performContextMenuAction(menuActionId);
                    if (menuActionId != android.R.id.selectAll) {
                        handler.removeCallbacks(stickyAutoHideRunnable);
                        stickyAfterLift = false;
                        exitTrackpadSession();
                    } else {
                        handler.removeCallbacks(stickyAutoHideRunnable);
                        handler.postDelayed(stickyAutoHideRunnable, 6000L);
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Math.round(3f * density);
            lp.rightMargin = Math.round(3f * density);
            bar.addView(pill, lp);
        }

        private void addClosePill(final InputMethodService ime, LinearLayout bar, boolean dark, float density) {
            TextView pill = new TextView(ime);
            pill.setText("✕");
            pill.setTextSize(12f);
            pill.setGravity(Gravity.CENTER);
            pill.setTextColor(dark ? Color.parseColor("#FFC98E9B") : Color.parseColor("#FF7A4452"));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(14f * density);
            bg.setColor(dark ? Color.parseColor("#E63D2A30") : Color.parseColor("#E6E6CED5"));
            bg.setStroke(Math.max(1, Math.round(1f * density)),
                    dark ? Color.parseColor("#88C98E9B") : Color.parseColor("#887A4452"));
            pill.setBackground(bg);
            int pv = Math.round(5f * density);
            pill.setPadding(Math.round(8f * density), pv, Math.round(8f * density), pv);
            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    handler.removeCallbacks(stickyAutoHideRunnable);
                    stickyAfterLift = false;
                    exitTrackpadSession();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = Math.round(3f * density);
            bar.addView(pill, lp);
        }

        private void showActionBar(boolean show) {
            if (actionBarView == null) return;
            actionBarView.animate().cancel();
            if (show) {
                actionBarView.setVisibility(View.VISIBLE);
                actionBarView.setClickable(true);
                actionBarView.animate().alpha(1f).translationY(0f).setDuration(110L).start();
            } else {
                actionBarView.setClickable(false);
                actionBarView.animate().alpha(0f).translationY(10f).setDuration(90L)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                if (actionBarView != null && actionBarView.getAlpha() <= 0.01f) {
                                    actionBarView.setVisibility(View.INVISIBLE);
                                }
                            }
                        }).start();
            }
        }

        private void hideOverlay() {
            showActionBar(false);
            if (overlayView == null) return;
            final View v = overlayView;
            v.animate().cancel();
            v.animate().alpha(0f).setDuration(75L).withEndAction(new Runnable() {
                @Override public void run() {
                    if (v.getAlpha() <= 0.01f) v.setVisibility(View.GONE);
                }
            }).start();
        }

        private boolean isInsideSpacebar(View decor, float x, float y) {
            if (decor == null || decor.getWidth() <= 0 || decor.getHeight() <= 0) return false;
            int[] bounds = resolveKeyboardOverlayBounds(decor);
            int kbLeft = bounds[3];
            int kbBottom = decor.getHeight() - bounds[2];
            int kbHeight = bounds[1];
            int kbWidth = bounds[0];
            if (kbWidth <= 0 || kbHeight <= 0) return false;

            float kbTop = kbBottom - kbHeight;
            float relX = (x - kbLeft) / kbWidth;
            float relY = (y - kbTop) / kbHeight;
            // Strictly the bottom spacebar row inside the resolved keyboard container (never Globe/Comma/Period)
            return relX >= SPACE_MIN_REL_X && relX <= SPACE_MAX_REL_X
                    && relY >= 0.72f && relY <= 1.00f;
        }

        private void bufferEvent(MotionEvent event) { bufferedEvents.add(MotionEvent.obtain(event)); }

        private void clearBufferedEvents() {
            for (int i = 0; i < bufferedEvents.size(); i++) bufferedEvents.get(i).recycle();
            bufferedEvents.clear();
        }

        private void flushBufferedEvents() {
            handler.removeCallbacks(activateTrackpadRunnable);
            bufferingSpace = false;
            try {
                for (int i = 0; i < bufferedEvents.size(); i++) {
                    MotionEvent e = bufferedEvents.get(i);
                    delegate.dispatchTouchEvent(e);
                }
            } finally {
                clearBufferedEvents();
            }
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            InputMethodService ime = serviceRef.get();
            Window w = windowRef.get();
            if (ime == null || w == null || event == null) return delegate.dispatchTouchEvent(event);

            float density = ime.getResources().getDisplayMetrics().density;
            int action = event.getActionMasked();
            int pointers = event.getPointerCount();

            if (isThreeFingerUndoEnabled(ime) && !trackpadActive && !selectingDualFinger) {
                if (action == MotionEvent.ACTION_POINTER_DOWN && pointers == 3) {
                    cancelSpaceLongPress();
                    if (bufferingSpace) { bufferingSpace = false; clearBufferedEvents(); }
                    threeFingerTracking = true;
                    threeFingerTriggered = false;
                    threeFingerStartX = averageX(event);
                } else if (threeFingerTracking && action == MotionEvent.ACTION_MOVE && pointers >= 3) {
                    float dx = averageX(event) - threeFingerStartX;
                    float threshold = 48f * density;
                    if (!threeFingerTriggered && dx < -threshold) {
                        threeFingerTriggered = true;
                        performUndo(ime);
                        performTickHaptic(w);
                        Toast.makeText(ime.getApplicationContext(), "Отмена (Undo)", Toast.LENGTH_SHORT).show();
                        return true;
                    } else if (!threeFingerTriggered && dx > threshold) {
                        threeFingerTriggered = true;
                        performRedo(ime);
                        performTickHaptic(w);
                        Toast.makeText(ime.getApplicationContext(), "Повтор (Redo)", Toast.LENGTH_SHORT).show();
                        return true;
                    }
                } else if (action == MotionEvent.ACTION_POINTER_UP && pointers <= 3) {
                    threeFingerTracking = false;
                    threeFingerTriggered = false;
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (threeFingerTriggered) {
                        threeFingerTracking = false;
                        threeFingerTriggered = false;
                        return true;
                    }
                    threeFingerTracking = false;
                }
            }

            // --- Direct 2-finger parallel trackpad directly over keyboard keys (no separate overlay box) ---
            if (!trackpadActive && !threeFingerTracking) {
                if (action == MotionEvent.ACTION_POINTER_DOWN && pointers == 2) {
                    tfId0 = event.getPointerId(0);
                    tfId1 = event.getPointerId(1);
                    tfStart0X = event.getX(0);
                    tfStart0Y = event.getY(0);
                    tfStart1X = event.getX(1);
                    tfStart1Y = event.getY(1);
                    tfLastCx = (tfStart0X + tfStart1X) * 0.5f;
                    tfLastCy = (tfStart0Y + tfStart1Y) * 0.5f;
                    tfAccumX = 0f;
                    tfAccumY = 0f;
                    twoFingerPending = true;
                    twoFingerActive = false;
                } else if (twoFingerPending && action == MotionEvent.ACTION_MOVE && pointers == 2) {
                    int i0 = event.findPointerIndex(tfId0);
                    int i1 = event.findPointerIndex(tfId1);
                    if (i0 >= 0 && i1 >= 0) {
                        float dx0 = event.getX(i0) - tfStart0X;
                        float dy0 = event.getY(i0) - tfStart0Y;
                        float dx1 = event.getX(i1) - tfStart1X;
                        float dy1 = event.getY(i1) - tfStart1Y;
                        float d0 = (float) Math.hypot(dx0, dy0);
                        float d1 = (float) Math.hypot(dx1, dy1);
                        float slop = TWO_FINGER_ACTIVATE_SLOP_DP * density;
                        float dot = dx0 * dx1 + dy0 * dy1;
                        // Parallel-motion guard: dot > 0 ensures fast alternating 2-thumb typing never triggers trackpad
                        if (d0 >= slop && d1 >= slop && dot > 0f) {
                            cancelSpaceLongPress();
                            if (bufferingSpace) { bufferingSpace = false; clearBufferedEvents(); }
                            twoFingerPending = false;
                            twoFingerActive = true;
                            tfLastCx = (event.getX(i0) + event.getX(i1)) * 0.5f;
                            tfLastCy = (event.getY(i0) + event.getY(i1)) * 0.5f;
                            smoothedVelocity = 0f;
                            lastMoveTimeMs = SystemClock.uptimeMillis();
                            MotionEvent cancel = MotionEvent.obtain(event);
                            cancel.setAction(MotionEvent.ACTION_CANCEL);
                            try { delegate.dispatchTouchEvent(cancel); } finally { cancel.recycle(); }
                            performTickHaptic(w);
                            return true;
                        }
                    }
                } else if (twoFingerActive && action == MotionEvent.ACTION_MOVE && pointers >= 2) {
                    int i0 = event.findPointerIndex(tfId0);
                    int i1 = event.findPointerIndex(tfId1);
                    InputConnection ic = ime.getCurrentInputConnection();
                    if (i0 >= 0 && i1 >= 0 && ic != null) {
                        float cx = (event.getX(i0) + event.getX(i1)) * 0.5f;
                        float cy = (event.getY(i0) + event.getY(i1)) * 0.5f;
                        float dx = cx - tfLastCx;
                        float dy = cy - tfLastCy;
                        tfLastCx = cx;
                        tfLastCy = cy;
                        long now = SystemClock.uptimeMillis();
                        long dt = Math.max(4L, now - lastMoveTimeMs);
                        lastMoveTimeMs = now;
                        float distDp = (float) Math.hypot(dx, dy) / density;
                        if (distDp >= MIN_MOVE_DP) {
                            float instantVel = distDp / dt;
                            smoothedVelocity = smoothedVelocity * 0.50f + instantVel * 0.50f;
                            float gain = computeGain(smoothedVelocity);
                            if (dx * tfAccumX < 0f) tfAccumX = 0f;
                            if (dy * tfAccumY < 0f) tfAccumY = 0f;
                            float vScale = Math.abs(dx) > Math.abs(dy) * 1.8f ? 0.15f : 1.0f;
                            tfAccumX += dx * gain;
                            tfAccumY += dy * gain * vScale;
                            float stepX = getStepXDp(ime) * density;
                            float stepY = getStepYDp(ime) * density;
                            int stepsX = (int) (tfAccumX / stepX);
                            if (stepsX != 0) {
                                int key = stepsX > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
                                for (int i = 0; i < Math.abs(stepsX); i++) sendDpadKey(ic, key, false);
                                tfAccumX -= stepsX * stepX;
                                performTickHaptic(w);
                            }
                            EditorInfo ei = ime.getCurrentInputEditorInfo();
                            boolean isMultiLine = ei != null && (ei.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
                            if (!isMultiLine) {
                                tfAccumY = 0f;
                            } else if (Math.abs(tfAccumY) >= stepY) {
                                while (Math.abs(tfAccumY) >= stepY) {
                                    int vKey = tfAccumY > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
                                    sendDpadKey(ic, vKey, false);
                                    tfAccumY -= Math.signum(tfAccumY) * stepY;
                                    performTickHaptic(w);
                                }
                            }
                        }
                    }
                    return true;
                } else if (action == MotionEvent.ACTION_POINTER_UP && (twoFingerPending || twoFingerActive)) {
                    boolean wasActive = twoFingerActive;
                    twoFingerPending = false;
                    if (pointers <= 2) {
                        if (wasActive) return true;
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    boolean wasActive = twoFingerActive;
                    twoFingerPending = false;
                    twoFingerActive = false;
                    tfId0 = MotionEvent.INVALID_POINTER_ID;
                    tfId1 = MotionEvent.INVALID_POINTER_ID;
                    tfAccumX = 0f;
                    tfAccumY = 0f;
                    if (wasActive) return true;
                }
            }

            if (isSmoothTrackpadEnabled(ime)) {
                if (action == MotionEvent.ACTION_DOWN) {
                    if (stickyAfterLift && actionBarView != null && actionBarView.getVisibility() == View.VISIBLE) {
                        int[] barLoc = new int[2];
                        actionBarView.getLocationOnScreen(barLoc);
                        float rawY = event.getRawY();
                        float rawX = event.getRawX();
                        if (rawX >= barLoc[0] && rawX <= barLoc[0] + actionBarView.getWidth()
                                && rawY >= barLoc[1] && rawY <= barLoc[1] + actionBarView.getHeight()) {
                            // Let touch pass straight to our sticky action pills!
                            return delegate.dispatchTouchEvent(event);
                        }
                        // Tap outside action bar dismisses sticky card cleanly
                        handler.removeCallbacks(stickyAutoHideRunnable);
                        stickyAfterLift = false;
                    }
                    exitTrackpadSession();
                    View decor = w.peekDecorView();
                    if (isInsideSpacebar(decor, event.getX(), event.getY())) {
                        bufferingSpace = true;
                        primaryPointerId = event.getPointerId(0);
                        downX = event.getX();
                        downY = event.getY();
                        lastPrimaryX = downX;
                        lastPrimaryY = downY;
                        bufferEvent(event);
                        handler.postDelayed(activateTrackpadRunnable, ACTIVATE_HOLD_MS);
                        return true;
                    }
                } else if (bufferingSpace) {
                    if (action == MotionEvent.ACTION_MOVE) {
                        int pIdx = event.findPointerIndex(primaryPointerId);
                        if (pIdx < 0) return true;
                        float curX = event.getX(pIdx);
                        float curY = event.getY(pIdx);
                        float dx = curX - downX;
                        float dy = curY - downY;
                        long sinceLastKey = SystemClock.uptimeMillis() - lastNonSpaceKeyUpMs;
                        if (sinceLastKey >= RAPID_TYPING_COOLDOWN_MS
                                && Math.abs(dx) >= SWIPE_ACTIVATE_X_DP * density
                                && Math.abs(dx) >= Math.abs(dy) * 1.15f
                                && (event.getEventTime() - event.getDownTime()) >= 75L) {
                            handler.removeCallbacks(activateTrackpadRunnable);
                            lastPrimaryX = curX;
                            lastPrimaryY = curY;
                            activateTrackpad(ime, w);
                            return true;
                        }
                        // Never leak upward swipe-move back to host app (prevents Gemini chat from collapsing keyboard)
                        if (Math.abs(dy) > CANCEL_UP_SLOP_DP * density && Math.abs(dy) > Math.abs(dx) * 1.25f) {
                            handler.removeCallbacks(activateTrackpadRunnable);
                            clearBufferedEvents();
                            bufferingSpace = false;
                            return true;
                        }
                        bufferEvent(event);
                        return true;
                    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        bufferEvent(event);
                        flushBufferedEvents();
                        return true;
                    } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                        // Reiko v2.0 fix: if a second finger lands while holding spacebar,
                        // enter dual-finger trackpad selection instead of killing trackpad.
                        int newIdx = event.getActionIndex();
                        int newId = event.getPointerId(newIdx);
                        long heldMs = event.getEventTime() - event.getDownTime();
                        if (newId != primaryPointerId && heldMs >= 65L) {
                            handler.removeCallbacks(activateTrackpadRunnable);
                            activateTrackpad(ime, w);
                            secondaryPointerId = newId;
                            lastSecondaryX = event.getX(newIdx);
                            lastSecondaryY = event.getY(newIdx);
                            selectingDualFinger = true;
                            syncSelectionFromEditor(ime.getCurrentInputConnection());
                            performTickHaptic(w);
                            return true;
                        }
                        handler.removeCallbacks(activateTrackpadRunnable);
                        flushBufferedEvents();
                        return delegate.dispatchTouchEvent(event);
                    }
                } else if (trackpadActive) {
                    handleTrackpadEvent(ime, w, event, density);
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        boolean hasSelection = (selEnd > selStart && selStart >= 0);
                        if (hasSelection && action == MotionEvent.ACTION_UP) {
                            // Variant 3 fix: keep card + action pills sticky so user can calmly tap Copy/Cut/Paste!
                            stickyAfterLift = true;
                            trackpadActive = false;
                            selectingDualFinger = false;
                            showActionBar(true);
                            handler.removeCallbacks(stickyAutoHideRunnable);
                            handler.postDelayed(stickyAutoHideRunnable, 6000L);
                        } else {
                            stickyAfterLift = false;
                            exitTrackpadSession();
                        }
                    }
                    return true;
                }
            }

            if (action == MotionEvent.ACTION_UP && !trackpadActive && !bufferingSpace) {
                lastNonSpaceKeyUpMs = SystemClock.uptimeMillis();
            }
            return delegate.dispatchTouchEvent(event);
        }

        private float computeGain(float velocityDpPerMs) {
            // Smooth non-linear Apple-like acceleration:
            // slow drag = 1.0x precision; normal glide = ~1.8–2.4x; fast sweep = up to 3.8x
            if (velocityDpPerMs < 0.35f) {
                return 1.0f;
            } else if (velocityDpPerMs < 1.2f) {
                return 1.0f + ((velocityDpPerMs - 0.35f) / 0.85f) * 1.15f;
            } else {
                return Math.min(3.8f, 2.15f + (velocityDpPerMs - 1.2f) * 0.95f);
            }
        }

        private void handleTrackpadEvent(InputMethodService ime, Window w, MotionEvent event, float density) {
            int action = event.getActionMasked();
            int pointers = event.getPointerCount();
            InputConnection ic = ime.getCurrentInputConnection();

            if (action == MotionEvent.ACTION_POINTER_DOWN && pointers >= 2) {
                int newIdx = event.getActionIndex();
                int newId = event.getPointerId(newIdx);
                if (secondaryPointerId == MotionEvent.INVALID_POINTER_ID && newId != primaryPointerId) {
                    secondaryPointerId = newId;
                    lastSecondaryX = event.getX(newIdx);
                    lastSecondaryY = event.getY(newIdx);
                    accumPrimaryX = 0f;
                    accumPrimaryY = 0f;
                    accumSecondaryX = 0f;
                    selectingDualFinger = true;
                    syncSelectionFromEditor(ic);
                    performTickHaptic(w);
                }
                return;
            }
            if (action == MotionEvent.ACTION_POINTER_UP) {
                int liftedId = event.getPointerId(event.getActionIndex());
                if (liftedId == secondaryPointerId) {
                    secondaryPointerId = MotionEvent.INVALID_POINTER_ID;
                    selectingDualFinger = false;
                    accumSecondaryX = 0f;
                    if (selStart >= 0 && selEnd >= 0 && selEnd > selStart) {
                        selectionAnchor = selStart;
                        showActionBar(true);
                    } else if (!selectionLockedByDoubleTap) {
                        selectionAnchor = -1;
                    }
                } else if (liftedId == primaryPointerId && secondaryPointerId != MotionEvent.INVALID_POINTER_ID) {
                    primaryPointerId = secondaryPointerId;
                    secondaryPointerId = MotionEvent.INVALID_POINTER_ID;
                    selectingDualFinger = false;
                    accumPrimaryX = 0f;
                    accumPrimaryY = 0f;
                    accumSecondaryX = 0f;
                    int idx = event.findPointerIndex(primaryPointerId);
                    if (idx >= 0) { lastPrimaryX = event.getX(idx); lastPrimaryY = event.getY(idx); }
                }
                return;
            }
            if (action != MotionEvent.ACTION_MOVE || ic == null) return;

            long now = SystemClock.uptimeMillis();
            long dt = Math.max(4L, now - lastMoveTimeMs);
            lastMoveTimeMs = now;
            float stepX = getStepXDp(ime) * density;
            float stepY = getStepYDp(ime) * density;

            // --- DUAL-FINGER INDEPENDENT EDGE SELECTION (Left finger = selectionStart, Right finger = selectionEnd) ---
            if (selectingDualFinger && secondaryPointerId != MotionEvent.INVALID_POINTER_ID) {
                int pIdx = event.findPointerIndex(primaryPointerId);
                int sIdx = event.findPointerIndex(secondaryPointerId);
                if (pIdx >= 0 && sIdx >= 0) {
                    float px = event.getX(pIdx);
                    float py = event.getY(pIdx);
                    float sx = event.getX(sIdx);
                    float sy = event.getY(sIdx);
                    float pdx = px - lastPrimaryX;
                    float pdy = py - lastPrimaryY;
                    float sdx = sx - lastSecondaryX;
                    float sdy = sy - lastSecondaryY;
                    lastPrimaryX = px;
                    lastPrimaryY = py;
                    lastSecondaryX = sx;
                    lastSecondaryY = sy;

                    // Vertical 2-finger line-by-line selection expansion (drag down/up!)
                    float pdyDp = Math.abs(pdy) / density;
                    float sdyDp = Math.abs(sdy) / density;
                    if (pdy * accumPrimaryY < 0f) accumPrimaryY = 0f;
                    if (sdy * accumSecondaryY < 0f) accumSecondaryY = 0f;
                    if (pdyDp >= MIN_MOVE_DP && Math.abs(pdy) > Math.abs(pdx) * 1.1f) {
                        accumPrimaryY += pdy;
                    }
                    if (sdyDp >= MIN_MOVE_DP && Math.abs(sdy) > Math.abs(sdx) * 1.1f) {
                        accumSecondaryY += sdy;
                    }
                    int stepsPy = (int) (accumPrimaryY / stepY);
                    int stepsSy = (int) (accumSecondaryY / stepY);
                    int netVertSteps = (stepsSy != 0) ? stepsSy : stepsPy;
                    if (netVertSteps != 0) {
                        int vKey = netVertSteps > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
                        for (int i = 0; i < Math.min(4, Math.abs(netVertSteps)); i++) {
                            sendDpadKey(ic, vKey, true);
                        }
                        syncSelectionFromEditor(ic);
                        showActionBar(true);
                        performTickHaptic(w);
                        if (stepsSy != 0) accumSecondaryY -= stepsSy * stepY;
                        if (stepsPy != 0) accumPrimaryY -= stepsPy * stepY;
                    }

                    boolean primaryIsLeft = px <= sx;
                    float pdxDp = Math.abs(pdx) / density;
                    float sdxDp = Math.abs(sdx) / density;
                    if (pdx * accumPrimaryX < 0f) accumPrimaryX = 0f;
                    if (sdx * accumSecondaryX < 0f) accumSecondaryX = 0f;
                    if (pdxDp >= MIN_MOVE_DP) {
                        float vP = pdxDp / dt;
                        smoothedVelocity = smoothedVelocity * 0.50f + vP * 0.50f;
                        accumPrimaryX += pdx * computeGain(smoothedVelocity);
                    }
                    if (sdxDp >= MIN_MOVE_DP) {
                        float vS = sdxDp / dt;
                        accumSecondaryX += sdx * computeGain(vS);
                    }

                    int stepsP = (int) (accumPrimaryX / stepX);
                    int stepsS = (int) (accumSecondaryX / stepX);
                    if (stepsP != 0 || stepsS != 0) {
                        if (selStart < 0 || selEnd < 0 || textLen < 0) syncSelectionFromEditor(ic);
                        int newLeft = selStart;
                        int newRight = selEnd;
                        if (primaryIsLeft) {
                            newLeft += stepsP;
                            newRight += stepsS;
                        } else {
                            newRight += stepsP;
                            newLeft += stepsS;
                        }
                        if (textLen >= 0) {
                            newLeft = clamp(newLeft, 0, textLen);
                            newRight = clamp(newRight, 0, textLen);
                        } else {
                            newLeft = Math.max(0, newLeft);
                            newRight = Math.max(0, newRight);
                        }
                        if (newLeft > newRight) {
                            int tmp = newLeft; newLeft = newRight; newRight = tmp;
                        }
                        if (newLeft != selStart || newRight != selEnd) {
                            selStart = newLeft;
                            selEnd = newRight;
                            ic.setSelection(selStart, selEnd);
                            showActionBar(selEnd > selStart);
                            performTickHaptic(w);
                        }
                        accumPrimaryX -= stepsP * stepX;
                        accumSecondaryX -= stepsS * stepX;
                    }
                    return;
                }
            }

            // --- SINGLE-FINGER CURSOR / LOCKED SELECTION ---
            int activeIdx = event.findPointerIndex(primaryPointerId);
            if (activeIdx < 0) return;
            float x = event.getX(activeIdx);
            float y = event.getY(activeIdx);
            float dx = x - lastPrimaryX;
            float dy = y - lastPrimaryY;
            lastPrimaryX = x;
            lastPrimaryY = y;

            float distDp = (float) Math.hypot(dx, dy) / density;
            if (distDp < MIN_MOVE_DP) return;

            float instantVelocity = distDp / dt;
            smoothedVelocity = smoothedVelocity * 0.50f + instantVelocity * 0.50f;
            float gain = computeGain(smoothedVelocity);

            if (dx * accumPrimaryX < 0f) accumPrimaryX = 0f;
            if (dy * accumPrimaryY < 0f) accumPrimaryY = 0f;
            // Strong axis hysteresis: prevent accidental vertical line jumps during horizontal scrubbing
            float verticalScale = Math.abs(dx) > Math.abs(dy) * 1.8f ? 0.15f : 1.0f;
            accumPrimaryX += dx * gain;
            accumPrimaryY += dy * gain * verticalScale;

            boolean shift = selectionLockedByDoubleTap;
            int stepsX = (int) (accumPrimaryX / stepX);
            if (stepsX != 0) {
                if (moveHorizontalBySelection(ic, stepsX, shift)) {
                    performTickHaptic(w);
                } else {
                    int key = stepsX > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
                    for (int i = 0; i < Math.abs(stepsX); i++) sendDpadKey(ic, key, shift);
                    performTickHaptic(w);
                }
                accumPrimaryX -= stepsX * stepX;
            }
            EditorInfo ei = ime.getCurrentInputEditorInfo();
            boolean isMultiLine = ei != null && (ei.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
            if (!isMultiLine) {
                accumPrimaryY = 0f;
            } else if (Math.abs(accumPrimaryY) >= stepY) {
                while (Math.abs(accumPrimaryY) >= stepY) {
                    int key = accumPrimaryY > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
                    sendDpadKey(ic, key, shift);
                    accumPrimaryY -= Math.signum(accumPrimaryY) * stepY;
                    performTickHaptic(w);
                }
                if (shift) syncSelectionFromEditor(ic);
            }
        }

        private void syncSelectionFromEditor(InputConnection ic) {
            if (ic == null) return;
            try {
                ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
                if (et != null && et.text != null) {
                    textLen = et.text.length();
                    int a = clamp(et.selectionStart, 0, textLen);
                    int b = clamp(et.selectionEnd, 0, textLen);
                    selStart = Math.min(a, b);
                    selEnd = Math.max(a, b);
                    selectionAnchor = selStart;
                    return;
                }
            } catch (Throwable ignored) {}
            selStart = -1;
            selEnd = -1;
            textLen = -1;
        }

        private boolean moveHorizontalBySelection(InputConnection ic, int delta, boolean shift) {
            try {
                if (selStart < 0 || selEnd < 0 || textLen < 0) syncSelectionFromEditor(ic);
                if (selStart < 0 || selEnd < 0 || textLen < 0) return false;
                if (!shift) {
                    int next = clamp(selEnd + delta, 0, textLen);
                    if (next != selStart || next != selEnd) {
                        selStart = next;
                        selEnd = next;
                        ic.setSelection(next, next);
                    }
                    return true;
                } else {
                    if (selectionAnchor < 0) selectionAnchor = selStart;
                    int moving = clamp((selEnd == selectionAnchor ? selStart : selEnd) + delta, 0, textLen);
                    int a = Math.min(selectionAnchor, moving);
                    int b = Math.max(selectionAnchor, moving);
                    selStart = a;
                    selEnd = b;
                    ic.setSelection(a, b);
                    return true;
                }
            } catch (Throwable ignored) {
                return false;
            }
        }

        private static int clamp(int v, int min, int max) {
            return Math.max(min, Math.min(max, v));
        }

        private static void sendDpadKey(InputConnection ic, int keyCode, boolean shift) {
            int meta = shift ? KeyEvent.META_SHIFT_ON : 0;
            long now = SystemClock.uptimeMillis();
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta));
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta));
        }

        private static void performUndo(InputMethodService ime) {
            InputConnection ic = ime.getCurrentInputConnection();
            if (ic == null) return;
            if (!ic.performContextMenuAction(android.R.id.undo)) {
                long now = SystemClock.uptimeMillis();
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON));
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON));
            }
        }

        private static void performRedo(InputMethodService ime) {
            InputConnection ic = ime.getCurrentInputConnection();
            if (ic == null) return;
            if (!ic.performContextMenuAction(android.R.id.redo)) {
                long now = SystemClock.uptimeMillis();
                int meta = KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON;
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta));
                ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta));
            }
        }

        private static float averageX(MotionEvent event) {
            int n = event.getPointerCount();
            float sum = 0f;
            for (int i = 0; i < n; i++) sum += event.getX(i);
            return n > 0 ? sum / n : 0f;
        }

        private void exitTrackpadSession() {
            cancelSpaceLongPress();
            bufferingSpace = false;
            clearBufferedEvents();
            trackpadActive = false;
            selectingDualFinger = false;
            primaryPointerId = MotionEvent.INVALID_POINTER_ID;
            secondaryPointerId = MotionEvent.INVALID_POINTER_ID;
            accumPrimaryX = 0f;
            accumPrimaryY = 0f;
            accumSecondaryX = 0f;
            selStart = -1;
            selEnd = -1;
            textLen = -1;
            selectionLockedByDoubleTap = false;
            selectionAnchor = -1;
            lastTwoFingerDownMs = 0L;
            smoothedVelocity = 0f;
            twoFingerPending = false;
            twoFingerActive = false;
            tfId0 = MotionEvent.INVALID_POINTER_ID;
            tfId1 = MotionEvent.INVALID_POINTER_ID;
            tfAccumX = 0f;
            tfAccumY = 0f;
            hideOverlay();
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
        @Override public void onWindowFocusChanged(boolean hasFocus) { if (!hasFocus) exitTrackpadSession(); delegate.onWindowFocusChanged(hasFocus); }
        @Override public void onAttachedToWindow() { delegate.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { exitTrackpadSession(); overlayView = null; delegate.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int featureId, Menu menu) { delegate.onPanelClosed(featureId, menu); }
        @Override public boolean onSearchRequested() { return delegate.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent searchEvent) { return delegate.onSearchRequested(searchEvent); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) { return delegate.onWindowStartingActionMode(callback); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) { return delegate.onWindowStartingActionMode(callback, type); }
        @Override public void onActionModeStarted(ActionMode mode) { delegate.onActionModeStarted(mode); }
        @Override public void onActionModeFinished(ActionMode mode) { delegate.onActionModeFinished(mode); }
    }
}
