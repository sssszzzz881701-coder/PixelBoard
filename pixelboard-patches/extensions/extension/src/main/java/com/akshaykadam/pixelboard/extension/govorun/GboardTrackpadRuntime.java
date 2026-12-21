package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
import android.text.InputType;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

public final class GboardTrackpadRuntime {
    public static final String PREF_SMOOTH_TRACKPAD = "pref_smooth_trackpad_enabled";
    public static final String PREF_THREE_FINGER_UNDO = "pref_three_finger_undo_enabled";

    private static final long ACTIVATE_HOLD_MS = 220L;
    private static final float SWIPE_ACTIVATE_X_DP = 12f;
    private static final float CANCEL_UP_SLOP_DP = 18f;
    private static final float STEP_X_DP = 14.0f;
    private static final float STEP_Y_DP = 28.0f;

    private static final WeakHashMap<Window, TrackpadWindowCallback> HOOKED_WINDOWS =
            new WeakHashMap<Window, TrackpadWindowCallback>();

    private GboardTrackpadRuntime() {}

    public static boolean isSmoothTrackpadEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        return prefs == null || prefs.getBoolean(PREF_SMOOTH_TRACKPAD, true);
    }

    public static void setSmoothTrackpadEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) prefs.edit().putBoolean(PREF_SMOOTH_TRACKPAD, enabled).commit();
    }

    public static boolean isThreeFingerUndoEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        return prefs != null && prefs.getBoolean(PREF_THREE_FINGER_UNDO, false);
    }

    public static void setThreeFingerUndoEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs != null) prefs.edit().putBoolean(PREF_THREE_FINGER_UNDO, enabled).commit();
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
        private boolean selectingWithSecondFinger;
        private boolean selectionLockedByDoubleTap;
        private int trackpadPointerId = MotionEvent.INVALID_POINTER_ID;
        private int selectionPointerId = MotionEvent.INVALID_POINTER_ID;
        private int selectAnchor = -1;
        private int selectEnd = -1;

        private float downX, downY, lastX, lastY, lastOtherX, lastOtherY;
        private long lastMoveTimeMs, lastTwoFingerDownMs;
        private float smoothedVelocity, accumX, accumY;
        private boolean threeFingerTracking, threeFingerTriggered;
        private float threeFingerStartX;
        private View overlayView;

        private final Runnable activateTrackpadRunnable = new Runnable() {
            @Override
            public void run() {
                InputMethodService ime = serviceRef.get();
                Window w = windowRef.get();
                if (!bufferingSpace || ime == null || w == null) return;
                if (!isSmoothTrackpadEnabled(ime)) {
                    flushBufferedEvents();
                    return;
                }
                activateTrackpad(ime, w);
            }
        };

        TrackpadWindowCallback(InputMethodService service, Window window, Window.Callback delegate) {
            this.serviceRef = new WeakReference<InputMethodService>(service);
            this.windowRef = new WeakReference<Window>(window);
            this.delegate = delegate;
        }

        private void activateTrackpad(InputMethodService ime, Window w) {
            bufferingSpace = false;
            clearBufferedEvents();
            trackpadActive = true;
            selectingWithSecondFinger = false;
            smoothedVelocity = 0f;
            accumX = 0f;
            accumY = 0f;
            lastMoveTimeMs = SystemClock.uptimeMillis();
            if (!selectionLockedByDoubleTap) clearSelectionAnchor();
            View decor = w.peekDecorView();
            if (decor != null) {
                decor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                showOverlay(ime, decor);
            }
        }

        private void showOverlay(InputMethodService ime, View decor) {
            if (!(decor instanceof ViewGroup)) return;
            ViewGroup root = (ViewGroup) decor;
            int[] bounds = resolveKeyboardOverlayBounds(decor);
            int targetWidth = bounds[0];
            int targetHeight = bounds[1];
            int bottomMargin = bounds[2];
            int startMargin = bounds[3];

            if (overlayView == null || overlayView.getParent() != root) {
                View v = new View(ime);
                v.setClickable(false);
                v.setFocusable(false);
                v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                boolean dark = (ime.getResources().getConfiguration().uiMode
                        & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                v.setBackgroundColor(dark ? Color.parseColor("#FF1B1B1F") : Color.parseColor("#FFECEEF2"));
                v.setAlpha(0f);
                v.setVisibility(View.GONE);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        targetWidth,
                        targetHeight,
                        Gravity.BOTTOM | Gravity.START);
                lp.leftMargin = startMargin;
                lp.bottomMargin = bottomMargin;
                try {
                    root.addView(v, lp);
                    overlayView = v;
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
                } else if (rawLp != null && (rawLp.width != targetWidth || rawLp.height != targetHeight)) {
                    rawLp.width = targetWidth;
                    rawLp.height = targetHeight;
                    overlayView.setLayoutParams(rawLp);
                }
            }
            overlayView.animate().cancel();
            overlayView.setVisibility(View.VISIBLE);
            overlayView.bringToFront();
            overlayView.animate().alpha(1f).setDuration(95L).start();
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
                // Leave top toolbar strip (~13%) visible, cover key grid only
                int h = Math.max(1, Math.min(Math.round(rawH * 0.87f), maxAllowedH));
                int left = Math.max(0, bestLoc[0] - decorLoc[0]);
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
                    if (score > bestScore) {
                        bestScore = score;
                        best = child;
                    }
                } else if (child instanceof ViewGroup) {
                    View nested = findBestKeyboardContainer(child, decorW, decorH, maxAllowedH);
                    if (nested != null) {
                        int nScore = nested.getWidth() * nested.getHeight();
                        if (nScore > bestScore) {
                            bestScore = nScore;
                            best = nested;
                        }
                    }
                }
            }
            return best;
        }

        private void hideOverlay() {
            if (overlayView == null) return;
            final View v = overlayView;
            v.animate().cancel();
            v.animate().alpha(0f).setDuration(75L).withEndAction(new Runnable() {
                @Override public void run() {
                    if (v.getAlpha() <= 0.01f) {
                        v.setVisibility(View.GONE);
                    }
                }
            }).start();
        }

        private void bufferEvent(MotionEvent event) { bufferedEvents.add(MotionEvent.obtain(event)); }

        private void clearBufferedEvents() {
            for (int i = 0; i < bufferedEvents.size(); i++) bufferedEvents.get(i).recycle();
            bufferedEvents.clear();
        }

        private void flushBufferedEvents() {
            handler.removeCallbacks(activateTrackpadRunnable);
            bufferingSpace = false;
            for (int i = 0; i < bufferedEvents.size(); i++) {
                MotionEvent e = bufferedEvents.get(i);
                delegate.dispatchTouchEvent(e);
                e.recycle();
            }
            bufferedEvents.clear();
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            InputMethodService ime = serviceRef.get();
            Window w = windowRef.get();
            if (ime == null || w == null || event == null) return delegate.dispatchTouchEvent(event);

            float density = ime.getResources().getDisplayMetrics().density;
            int action = event.getActionMasked();
            int pointers = event.getPointerCount();

            if (isThreeFingerUndoEnabled(ime) && !trackpadActive && !selectingWithSecondFinger) {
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
                        View decor = w.peekDecorView();
                        if (decor != null) decor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        Toast.makeText(ime.getApplicationContext(), "Отмена (Undo)", Toast.LENGTH_SHORT).show();
                        return true;
                    } else if (!threeFingerTriggered && dx > threshold) {
                        threeFingerTriggered = true;
                        performRedo(ime);
                        View decor = w.peekDecorView();
                        if (decor != null) decor.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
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

            if (isSmoothTrackpadEnabled(ime)) {
                if (action == MotionEvent.ACTION_DOWN) {
                    exitTrackpadSession();
                    View decor = w.peekDecorView();
                    if (decor != null && decor.getWidth() > 0 && decor.getHeight() > 0) {
                        float relX = event.getX() / decor.getWidth();
                        float relY = event.getY() / decor.getHeight();
                        if (relY >= 0.68f && relY <= 0.96f && relX >= 0.18f && relX <= 0.82f) {
                            bufferingSpace = true;
                            trackpadPointerId = event.getPointerId(0);
                            downX = event.getX(); downY = event.getY();
                            lastX = downX; lastY = downY;
                            bufferEvent(event);
                            handler.postDelayed(activateTrackpadRunnable, ACTIVATE_HOLD_MS);
                            return true;
                        }
                    }
                } else if (bufferingSpace) {
                    if (action == MotionEvent.ACTION_MOVE) {
                        float dx = event.getX() - downX;
                        float dy = event.getY() - downY;
                        if (Math.abs(dx) >= SWIPE_ACTIVATE_X_DP * density && Math.abs(dx) >= Math.abs(dy)) {
                            handler.removeCallbacks(activateTrackpadRunnable);
                            lastX = event.getX(); lastY = event.getY();
                            activateTrackpad(ime, w);
                            return true;
                        }
                        if (dy < -CANCEL_UP_SLOP_DP * density) {
                            bufferEvent(event);
                            flushBufferedEvents();
                            return true;
                        }
                        bufferEvent(event);
                        return true;
                    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        bufferEvent(event);
                        flushBufferedEvents();
                        return true;
                    } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                        handler.removeCallbacks(activateTrackpadRunnable);
                        activateTrackpad(ime, w);
                        handleTrackpadEvent(ime, event, density);
                        return true;
                    }
                } else if (trackpadActive) {
                    handleTrackpadEvent(ime, event, density);
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        exitTrackpadSession();
                    }
                    return true;
                }
            }

            return delegate.dispatchTouchEvent(event);
        }

        private void handleTrackpadEvent(InputMethodService ime, MotionEvent event, float density) {
            int action = event.getActionMasked();
            int pointers = event.getPointerCount();

            if (action == MotionEvent.ACTION_POINTER_DOWN && pointers >= 2) {
                int newIdx = event.getActionIndex();
                int newId = event.getPointerId(newIdx);
                if (selectionPointerId == MotionEvent.INVALID_POINTER_ID && newId != trackpadPointerId) {
                    long now = SystemClock.uptimeMillis();
                    if (now - lastTwoFingerDownMs <= 320L) {
                        selectionLockedByDoubleTap = !selectionLockedByDoubleTap;
                        if (ime.getWindow() != null && ime.getWindow().getWindow() != null) {
                            View hDecor = ime.getWindow().getWindow().getDecorView();
                            if (hDecor != null) hDecor.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        }
                        Toast.makeText(ime.getApplicationContext(),
                                selectionLockedByDoubleTap ? "Выделение: ВКЛ" : "Выделение: ВЫКЛ",
                                Toast.LENGTH_SHORT).show();
                    }
                    lastTwoFingerDownMs = now;
                    selectionPointerId = newId;
                    lastOtherX = event.getX(newIdx);
                    lastOtherY = event.getY(newIdx);
                    selectingWithSecondFinger = true;
                    captureSelectionAnchor(ime.getCurrentInputConnection());
                }
                return;
            }
            if (action == MotionEvent.ACTION_POINTER_UP) {
                int liftedId = event.getPointerId(event.getActionIndex());
                if (liftedId == selectionPointerId) {
                    selectionPointerId = MotionEvent.INVALID_POINTER_ID;
                    selectingWithSecondFinger = false;
                    if (!selectionLockedByDoubleTap) clearSelectionAnchor();
                } else if (liftedId == trackpadPointerId && selectionPointerId != MotionEvent.INVALID_POINTER_ID) {
                    trackpadPointerId = selectionPointerId;
                    selectionPointerId = MotionEvent.INVALID_POINTER_ID;
                    selectingWithSecondFinger = false;
                    int idx = event.findPointerIndex(trackpadPointerId);
                    if (idx >= 0) { lastX = event.getX(idx); lastY = event.getY(idx); }
                }
                return;
            }
            if (action != MotionEvent.ACTION_MOVE) return;

            int activeIdx = event.findPointerIndex(trackpadPointerId);
            if (activeIdx < 0) return;
            float x = event.getX(activeIdx);
            float y = event.getY(activeIdx);
            float dx = x - lastX;
            float dy = y - lastY;

            if (selectionPointerId != MotionEvent.INVALID_POINTER_ID) {
                int otherIdx = event.findPointerIndex(selectionPointerId);
                if (otherIdx >= 0) {
                    float ox = event.getX(otherIdx);
                    float oy = event.getY(otherIdx);
                    float odx = ox - lastOtherX;
                    float ody = oy - lastOtherY;
                    if (Math.hypot(dx, dy) < 2f * density && Math.hypot(odx, ody) > 5f * density) {
                        int tmp = trackpadPointerId;
                        trackpadPointerId = selectionPointerId;
                        selectionPointerId = tmp;
                        lastX = ox; lastY = oy;
                        lastOtherX = x; lastOtherY = y;
                        dx = odx; dy = ody;
                    } else {
                        lastOtherX = ox; lastOtherY = oy;
                    }
                }
            }

            long now = SystemClock.uptimeMillis();
            long dt = Math.max(4L, now - lastMoveTimeMs);
            lastX = x; lastY = y; lastMoveTimeMs = now;

            float distDp = (float) Math.hypot(dx, dy) / density;
            if (distDp < 0.5f) return;

            float instantVelocity = distDp / dt;
            smoothedVelocity = smoothedVelocity * 0.60f + instantVelocity * 0.40f;

            float gain;
            if (smoothedVelocity < 0.55f) {
                gain = 1.00f;
            } else if (smoothedVelocity < 1.80f) {
                gain = 1.00f + ((smoothedVelocity - 0.55f) / 1.25f) * 0.25f;
            } else {
                gain = Math.min(1.35f, 1.25f + (smoothedVelocity - 1.80f) * 0.15f);
            }

            if (dx * accumX < 0f) accumX *= 0.25f;
            float verticalScale = (smoothedVelocity < 0.45f && Math.abs(dx) > Math.abs(dy) * 2.2f) ? 0.30f : 1.0f;
            accumX += dx * gain;
            accumY += dy * gain * verticalScale;

            float stepX = STEP_X_DP * density;
            float stepY = STEP_Y_DP * density;
            boolean shift = selectingWithSecondFinger || selectionLockedByDoubleTap;

            InputConnection ic = ime.getCurrentInputConnection();
            if (ic == null) return;

            int stepsX = (int) (accumX / stepX);
            if (stepsX != 0) {
                if (!moveHorizontalBySelection(ic, stepsX, shift)) {
                    int key = stepsX > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
                    for (int i = 0; i < Math.abs(stepsX); i++) sendDpadKey(ic, key, shift);
                }
                accumX -= stepsX * stepX;
            }
            EditorInfo ei = ime.getCurrentInputEditorInfo();
            boolean isMultiLine = ei != null && (ei.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
            if (isMultiLine) {
                while (Math.abs(accumY) >= stepY) {
                    int key = accumY > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
                    sendDpadKey(ic, key, shift);
                    accumY -= Math.signum(accumY) * stepY;
                    if (shift) syncMovingEndFromEditor(ic);
                }
            } else {
                accumY = 0f;
            }
        }

        private void captureSelectionAnchor(InputConnection ic) {
            if (ic == null) return;
            ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
            if (et == null) { clearSelectionAnchor(); return; }
            selectAnchor = Math.max(0, et.selectionStart);
            selectEnd = Math.max(0, et.selectionEnd);
        }

        private void syncMovingEndFromEditor(InputConnection ic) {
            if (ic == null || selectAnchor < 0) return;
            ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
            if (et == null) return;
            int s = Math.max(0, et.selectionStart);
            int e = Math.max(0, et.selectionEnd);
            selectEnd = (Math.abs(s - selectAnchor) > Math.abs(e - selectAnchor)) ? s : e;
        }

        private void clearSelectionAnchor() { selectAnchor = -1; selectEnd = -1; }

        private boolean moveHorizontalBySelection(InputConnection ic, int delta, boolean shift) {
            ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
            if (et == null || et.text == null) return false;
            int maxLen = et.text.length();
            int curStart = Math.max(0, Math.min(maxLen, et.selectionStart));
            int curEnd = Math.max(0, Math.min(maxLen, et.selectionEnd));
            if (shift) {
                if (selectAnchor < 0) { selectAnchor = curStart; selectEnd = curEnd; }
                int nextEnd = Math.max(0, Math.min(maxLen, selectEnd + delta));
                selectEnd = nextEnd;
                return ic.setSelection(Math.min(selectAnchor, nextEnd), Math.max(selectAnchor, nextEnd));
            } else {
                clearSelectionAnchor();
                int base = (curStart == curEnd) ? curEnd : (delta > 0 ? Math.max(curStart, curEnd) : Math.min(curStart, curEnd));
                int target = Math.max(0, Math.min(maxLen, base + delta));
                return ic.setSelection(target, target);
            }
        }

        private static void sendDpadKey(InputConnection ic, int keyCode, boolean shift) {
            int meta = shift ? (KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON) : 0;
            int flags = KeyEvent.FLAG_SOFT_KEYBOARD;
            long now = SystemClock.uptimeMillis();
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta, 0, 0, flags));
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta, 0, 0, flags));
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
            int meta = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON | KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON;
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta));
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta));
        }

        private static float averageX(MotionEvent event) {
            int count = event.getPointerCount();
            float sum = 0f;
            for (int i = 0; i < count; i++) sum += event.getX(i);
            return count > 0 ? sum / count : 0f;
        }

        private void cancelSpaceLongPress() { handler.removeCallbacks(activateTrackpadRunnable); }

        private void exitTrackpadSession() {
            cancelSpaceLongPress();
            bufferingSpace = false;
            clearBufferedEvents();
            if (trackpadActive) hideOverlay();
            trackpadActive = false;
            selectingWithSecondFinger = false;
            trackpadPointerId = MotionEvent.INVALID_POINTER_ID;
            selectionPointerId = MotionEvent.INVALID_POINTER_ID;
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
        @Override public void onWindowFocusChanged(boolean hasFocus) {
            if (!hasFocus) exitTrackpadSession();
            delegate.onWindowFocusChanged(hasFocus);
        }
        @Override public void onAttachedToWindow() { delegate.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() {
            exitTrackpadSession();
            delegate.onDetachedFromWindow();
        }
        @Override public void onPanelClosed(int featureId, Menu menu) { delegate.onPanelClosed(featureId, menu); }
        @Override public boolean onSearchRequested() { return delegate.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent searchEvent) { return delegate.onSearchRequested(searchEvent); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) { return delegate.onWindowStartingActionMode(callback); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) { return delegate.onWindowStartingActionMode(callback, type); }
        @Override public void onActionModeStarted(ActionMode mode) { delegate.onActionModeStarted(mode); }
        @Override public void onActionModeFinished(ActionMode mode) { delegate.onActionModeFinished(mode); }
    }
}
