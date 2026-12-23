package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

/**
 * Dynamic microphone badge factory for PixelBoard 1.4.2-voice-step4-eva15:
 * - Bright, high-contrast luminous violet-magenta Gemini Live icon (never dim).
 * - Pulses smoothly in sync with live RMS audio level during active recording.
 */
public final class ReikoMicBadgeFactory {
    private static final java.util.Map<String, Drawable> CACHE =
            new java.util.HashMap<String, Drawable>();
    private static volatile float liveRmsNorm = 0f;
    private static volatile float livePhase = 0f;

    private ReikoMicBadgeFactory() {}

    public static void updateLivePulse(int rms) {
        float target = Math.min(1f, Math.max(0f, (float) Math.sqrt(Math.max(0, rms) / 2200.0)));
        liveRmsNorm = liveRmsNorm * 0.55f + target * 0.45f;
        livePhase += 0.38f;
        if (livePhase > 628.3f) livePhase -= 628.3f;
    }

    public static void resetLivePulse() {
        liveRmsNorm = 0f;
        livePhase = 0f;
    }

    public static boolean isCustomBadgeDrawable(Drawable d) {
        return d instanceof EngineMicDrawable;
    }

    public static String getBadgeEngine(Drawable d) {
        if (d instanceof EngineMicDrawable) {
            return ((EngineMicDrawable) d).engine;
        }
        return null;
    }

    public static boolean isBadgeActive(Drawable d) {
        return d instanceof EngineMicDrawable && ((EngineMicDrawable) d).active;
    }

    public static Drawable createMicIcon(Context context, String engineId, boolean active) {
        final float density = context != null ? context.getResources().getDisplayMetrics().density : 2.75f;
        final String safeEngine = engineId == null ? GboardVoiceSelectorSettings.ENGINE_RAMBLER : engineId;
        final String key = safeEngine + ":" + (active ? "1" : "0") + ":" + Math.round(density * 100f);
        synchronized (CACHE) {
            Drawable cached = CACHE.get(key);
            if (cached != null) return cached;
            Drawable created = new EngineMicDrawable(safeEngine, active, density);
            CACHE.put(key, created);
            return created;
        }
    }

    private static final class EngineMicDrawable extends Drawable {
        private final String engine;
        private final boolean active;
        private final float density;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path path = new Path();
        private Shader cachedShader;
        private float cachedW = -1f;
        private float cachedH = -1f;

        EngineMicDrawable(String engine, boolean active, float density) {
            this.engine = engine;
            this.active = active;
            this.density = density;
        }

        private Shader ensureGradient(float w, float h) {
            if (cachedShader == null || cachedW != w || cachedH != h) {
                cachedW = w;
                cachedH = h;
                cachedShader = new LinearGradient(
                        0f, h * 0.10f, w, h * 0.90f,
                        active
                                ? new int[] {
                                        Color.parseColor("#FFC084FC"), // luminous lavender
                                        Color.parseColor("#FFF472B6"), // vivid pink
                                        Color.parseColor("#FFFCE7F3")  // bright pearl highlight
                                }
                                : new int[] {
                                        Color.parseColor("#FFA78BFA"), // bright violet
                                        Color.parseColor("#FFE879F9"), // vibrant fuchsia
                                        Color.parseColor("#FFF9A8D4")  // bright rose
                                },
                        new float[] { 0f, 0.55f, 1f },
                        Shader.TileMode.CLAMP);
            }
            return cachedShader;
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            if (w <= 0 || h <= 0) return;

            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float s = Math.min(w, h);

            boolean isGeminiLiveStyle = GboardVoiceSelectorSettings.ENGINE_GIGAAM.equals(engine)
                    || GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(engine);

            if (isGeminiLiveStyle) {
                float rms = active ? liveRmsNorm : 0f;
                float ph = active ? livePhase : 0f;

                // Bright luminous circular backdrop + pulsing outer ring when active
                paint.setShader(null);
                if (active) {
                    float pulseR = s * (0.44f + 0.06f * rms + 0.02f * (float) Math.sin(ph));
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.parseColor("#5CE879F9"));
                    canvas.drawCircle(cx, cy, Math.min(s * 0.49f, pulseR), paint);

                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(1.5f, s * 0.055f));
                    paint.setColor(Color.parseColor("#CCF472B6"));
                    canvas.drawCircle(cx, cy, s * 0.43f, paint);
                } else {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.parseColor("#389333EA"));
                    canvas.drawCircle(cx, cy, s * 0.45f, paint);

                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(1.2f, s * 0.038f));
                    paint.setColor(Color.parseColor("#66C084FC"));
                    canvas.drawCircle(cx, cy, s * 0.44f, paint);
                }

                // Crisp thick 3 rounded sound-wave bars with bright gradient
                paint.setShader(ensureGradient(w, h));
                paint.setStyle(Paint.Style.FILL);
                float barW = s * 0.132f;
                float r = barW * 0.5f;
                float gap = s * 0.185f;

                float hLeft;
                float hMid;
                float hRight;
                if (active) {
                    float w1 = (float) Math.abs(Math.sin(ph * 1.1f));
                    float w2 = (float) Math.abs(Math.sin(ph * 1.3f + 1.1f));
                    float w3 = (float) Math.abs(Math.sin(ph * 0.9f + 2.2f));
                    hLeft = s * (0.28f + 0.24f * (0.35f + 0.65f * rms) * w1);
                    hMid = s * (0.42f + 0.24f * (0.35f + 0.65f * rms) * w2);
                    hRight = s * (0.30f + 0.24f * (0.35f + 0.65f * rms) * w3);
                } else {
                    hLeft = s * 0.29f;
                    hMid = s * 0.48f;
                    hRight = s * 0.34f;
                }

                rect.set(cx - gap - barW * 0.5f, cy - hLeft * 0.5f + s * 0.02f,
                        cx - gap + barW * 0.5f, cy + hLeft * 0.5f + s * 0.02f);
                canvas.drawRoundRect(rect, r, r, paint);

                rect.set(cx - barW * 0.5f, cy - hMid * 0.5f + s * 0.02f,
                        cx + barW * 0.5f, cy + hMid * 0.5f + s * 0.02f);
                canvas.drawRoundRect(rect, r, r, paint);

                rect.set(cx + gap - barW * 0.5f, cy - hRight * 0.5f + s * 0.02f,
                        cx + gap + barW * 0.5f, cy + hRight * 0.5f + s * 0.02f);
                canvas.drawRoundRect(rect, r, r, paint);

                // Crisp bright 4-point spark at top-right
                float bx = cx + s * 0.25f;
                float by = cy - s * 0.23f;
                float sr = s * (active ? 0.145f : 0.132f);
                path.reset();
                path.moveTo(bx, by - sr);
                path.lineTo(bx + sr * 0.30f, by - sr * 0.30f);
                path.lineTo(bx + sr, by);
                path.lineTo(bx + sr * 0.30f, by + sr * 0.30f);
                path.lineTo(bx, by + sr);
                path.lineTo(bx - sr * 0.30f, by + sr * 0.30f);
                path.lineTo(bx - sr, by);
                path.lineTo(bx - sr * 0.30f, by - sr * 0.30f);
                path.close();
                paint.setShader(null);
                paint.setColor(GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(engine)
                        ? Color.parseColor("#FF86EFAC")
                        : Color.parseColor("#FFFDF2F8"));
                canvas.drawPath(path, paint);
                return;
            }

            // Standard / Rambler: crisp neutral microphone icon
            paint.setShader(null);
            int primaryColor = active ? Color.parseColor("#FF93C5FD") : Color.parseColor("#FFF1F5F9");
            if (active) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.parseColor("#408AB4F8"));
                canvas.drawCircle(cx, cy, s * 0.45f, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(primaryColor);
            float capW = s * 0.22f;
            float capH = s * 0.36f;
            float capTop = cy - s * 0.26f;
            rect.set(cx - capW * 0.5f, capTop, cx + capW * 0.5f, capTop + capH);
            canvas.drawRoundRect(rect, capW * 0.5f, capW * 0.5f, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, s * 0.065f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            rect.set(cx - s * 0.20f, cy - s * 0.14f, cx + s * 0.20f, cy + s * 0.20f);
            canvas.drawArc(rect, 0f, 180f, false, paint);
            canvas.drawLine(cx, cy + s * 0.20f, cx, cy + s * 0.31f, paint);
            canvas.drawLine(cx - s * 0.12f, cy + s * 0.31f, cx + s * 0.12f, cy + s * 0.31f, paint);
        }

        @Override
        public int getIntrinsicWidth() {
            return Math.round(26f * density);
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(26f * density);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
