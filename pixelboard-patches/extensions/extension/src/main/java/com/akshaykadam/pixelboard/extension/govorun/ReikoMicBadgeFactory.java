package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

/**
 * Dynamic microphone badge factory (0925-28):
 * - Idle (gigaam / govorun): vivid purple-pink gradient (#C084FC -> #EC4899), immune to Gboard grey tint.
 * - Active recording (gigaam / govorun): bright neon magenta-rose gradient (#E879F9 -> #F43F5E)
 *   with radiant ambient halo, paired with unclipped wide pulse rings in ReikoAiFloatingOverlay.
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
                // 29.28: Vibrant pure pink mic icon (no turquoise tint)
                int cStart = active ? Color.parseColor("#FFFF85C8") : Color.parseColor("#FFFF66B2");
                int cEnd = active ? Color.parseColor("#FFFF1493") : Color.parseColor("#FFEC4899");
                cachedShader = new LinearGradient(
                        0f, h * 0.10f, w, h * 0.90f,
                        new int[] { cStart, cEnd },
                        new float[] { 0f, 1f },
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

            boolean isPurpleEngine = GboardVoiceSelectorSettings.ENGINE_GIGAAM.equals(engine)
                    || GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(engine)
                    || GboardVoiceSelectorSettings.ENGINE_TINYASR.equals(engine);

            if (isPurpleEngine) {
                // 29.28: Subtle warm rose-pink glow only when actively listening (zero turquoise disc)
                if (active) {
                    paint.setShader(null);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.parseColor("#55FF4FA3"));
                    canvas.drawCircle(cx, cy, s * 0.48f, paint);
                }
            } else if (active) {
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.parseColor("#448AB4F8"));
                canvas.drawCircle(cx, cy, s * 0.48f, paint);
            }

            if (isPurpleEngine) {
                paint.setShader(ensureGradient(w, h));
            } else {
                paint.setShader(null);
                paint.setColor(active ? Color.parseColor("#FF8AB4F8") : Color.WHITE);
            }

            // Mic capsule
            paint.setStyle(Paint.Style.FILL);
            float capW = s * 0.26f;
            float capH = s * 0.42f;
            float capTop = cy - s * 0.30f;
            rect.set(cx - capW * 0.5f, capTop, cx + capW * 0.5f, capTop + capH);
            canvas.drawRoundRect(rect, capW * 0.5f, capW * 0.5f, paint);

            // Mic cradle arc + stem + base
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2.0f, s * 0.082f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            rect.set(cx - s * 0.23f, cy - s * 0.14f, cx + s * 0.23f, cy + s * 0.23f);
            canvas.drawArc(rect, 0f, 180f, false, paint);
            canvas.drawLine(cx, cy + s * 0.23f, cx, cy + s * 0.35f, paint);
            canvas.drawLine(cx - s * 0.14f, cy + s * 0.35f, cx + s * 0.14f, cy + s * 0.35f, paint);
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
            // Intentionally ignore Gboard's grey toolbar tint so idle stays vivid purple-pink
            // and active recording stays bright neon magenta-rose.
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
