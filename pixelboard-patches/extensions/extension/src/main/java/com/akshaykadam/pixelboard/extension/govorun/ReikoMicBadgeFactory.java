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
 * Dynamic microphone badge factory for PixelBoard 1.4.2 (voice-step2):
 * - gigaam / govorun: Gemini Live-inspired purple-pink sound-wave bars + 4-point spark crest.
 * - rambler / standard: crisp native-style minimal microphone icon.
 */
public final class ReikoMicBadgeFactory {
    private static final java.util.Map<String, Drawable> CACHE =
            new java.util.HashMap<String, Drawable>();

    private ReikoMicBadgeFactory() {}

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
                        0f, h * 0.15f, w, h * 0.85f,
                        new int[] {
                                Color.parseColor("#FF8B5CF6"), // violet
                                Color.parseColor("#FFD946EF"), // magenta-pink
                                Color.parseColor("#FFF472B6")  // dusty rose-pink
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
                // Soft purple-pink ambient glow halo (stronger when active)
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(active ? Color.parseColor("#4DD946EF") : Color.parseColor("#248B5CF6"));
                canvas.drawCircle(cx, cy, s * 0.45f, paint);

                // Gemini Live-style 3 rounded sound-wave bars with violet-pink gradient
                paint.setShader(ensureGradient(w, h));
                paint.setStyle(Paint.Style.FILL);
                float barW = s * 0.115f;
                float r = barW * 0.5f;
                float gap = s * 0.175f;

                float hLeft = s * (active ? 0.34f : 0.25f);
                float hMid  = s * (active ? 0.52f : 0.44f);
                float hRight = s * (active ? 0.38f : 0.30f);

                // Left bar
                rect.set(cx - gap - barW * 0.5f, cy - hLeft * 0.5f + s * 0.03f,
                        cx - gap + barW * 0.5f, cy + hLeft * 0.5f + s * 0.03f);
                canvas.drawRoundRect(rect, r, r, paint);
                // Center bar
                rect.set(cx - barW * 0.5f, cy - hMid * 0.5f + s * 0.03f,
                        cx + barW * 0.5f, cy + hMid * 0.5f + s * 0.03f);
                canvas.drawRoundRect(rect, r, r, paint);
                // Right bar
                rect.set(cx + gap - barW * 0.5f, cy - hRight * 0.5f + s * 0.03f,
                        cx + gap + barW * 0.5f, cy + hRight * 0.5f + s * 0.03f);
                canvas.drawRoundRect(rect, r, r, paint);

                // Subtle 4-point spark at top-right (Gemini Live signature)
                float bx = cx + s * 0.26f;
                float by = cy - s * 0.24f;
                float sr = s * 0.125f;
                path.reset();
                path.moveTo(bx, by - sr);
                path.lineTo(bx + sr * 0.32f, by - sr * 0.32f);
                path.lineTo(bx + sr, by);
                path.lineTo(bx + sr * 0.32f, by + sr * 0.32f);
                path.lineTo(bx, by + sr);
                path.lineTo(bx - sr * 0.32f, by + sr * 0.32f);
                path.lineTo(bx - sr, by);
                path.lineTo(bx - sr * 0.32f, by - sr * 0.32f);
                path.close();
                paint.setShader(null);
                paint.setColor(GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(engine)
                        ? Color.parseColor("#FF7CC49A") // subtle mint dot for Govorun 2 distinction
                        : Color.parseColor("#FFF9A8D4")); // soft rose spark for GigaAM-v4
                canvas.drawPath(path, paint);
                return;
            }

            // Standard / Rambler: crisp neutral microphone icon
            paint.setShader(null);
            int primaryColor = active ? Color.parseColor("#FF8AB4F8") : Color.parseColor("#FFE8EAED");
            if (active) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.parseColor("#338AB4F8"));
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
            return Math.round(24f * density);
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(24f * density);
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
