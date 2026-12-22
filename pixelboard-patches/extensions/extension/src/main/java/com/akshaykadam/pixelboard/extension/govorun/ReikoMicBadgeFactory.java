package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

/**
 * Dynamic full-color microphone icon factory for Reiko (Step 2 - eva).
 * - Immune to Material You monochrome tinting (setColorFilter/setTint* are no-ops).
 * - gigaam / govorun: purple Gemini-Live-style circular badge with soft glow,
 *   white sound-wave bars & 4-point spark accent.
 * - rambler / standard: crisp classic minimal microphone icon.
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

        EngineMicDrawable(String engine, boolean active, float density) {
            this.engine = engine;
            this.active = active;
            this.density = density;
        }

        private boolean isCustomVoiceEngine() {
            return GboardVoiceSelectorSettings.ENGINE_GIGAAM.equals(engine)
                    || GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(engine);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            if (w <= 0 || h <= 0) return;

            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float s = Math.min(w, h);

            if (isCustomVoiceEngine()) {
                // Purple Gemini-Live-style circular badge (full-color, immune to toolbar tint)
                float outerR = s * 0.48f;
                int glowCenter = active ? Color.parseColor("#FF9F6BFF") : Color.parseColor("#FF7C4DFF");
                int glowEdge = active ? Color.parseColor("#555E35B1") : Color.parseColor("#005E35B1");
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(new RadialGradient(
                        cx, cy, outerR,
                        new int[] { glowCenter, Color.parseColor("#CC6A3FE8"), glowEdge },
                        new float[] { 0.0f, 0.72f, 1.0f },
                        Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, outerR, paint);
                paint.setShader(null);

                // Crisp inner circle
                paint.setColor(active ? Color.parseColor("#FF8C52FF") : Color.parseColor("#FF6E3EE0"));
                canvas.drawCircle(cx, cy, s * 0.36f, paint);

                // White sound-wave bars (Gemini-Live vibe)
                paint.setColor(Color.WHITE);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(Math.max(1.6f, s * 0.075f));
                float barSpacing = s * 0.135f;
                canvas.drawLine(cx - barSpacing, cy - s * 0.08f, cx - barSpacing, cy + s * 0.08f, paint);
                canvas.drawLine(cx, cy - s * 0.16f, cx, cy + s * 0.16f, paint);
                canvas.drawLine(cx + barSpacing, cy - s * 0.08f, cx + barSpacing, cy + s * 0.08f, paint);

                // Subtle white 4-point spark at top-right edge
                float bx = cx + s * 0.25f;
                float by = cy - s * 0.25f;
                float r = s * 0.095f;
                path.reset();
                path.moveTo(bx, by - r);
                path.lineTo(bx + r * 0.32f, by - r * 0.32f);
                path.lineTo(bx + r, by);
                path.lineTo(bx + r * 0.32f, by + r * 0.32f);
                path.lineTo(bx, by + r);
                path.lineTo(bx - r * 0.32f, by + r * 0.32f);
                path.lineTo(bx - r, by);
                path.lineTo(bx - r * 0.32f, by - r * 0.32f);
                path.close();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(engine)
                        ? Color.parseColor("#FFB9F6CA")
                        : Color.parseColor("#FFEEDEFF"));
                canvas.drawPath(path, paint);
                return;
            }

            // Rambler / Standard: crisp Google-style neutral mic
            int primaryColor = active ? Color.parseColor("#FF8AB4F8") : Color.parseColor("#FFE8EAED");
            int badgeColor = Color.parseColor("#FF8AB4F8");
            if (active) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((badgeColor & 0x00FFFFFF) | 0x33000000);
                canvas.drawCircle(cx, cy, s * 0.46f, paint);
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

        // No-op tint/filter overrides so Material You never flattens the purple badge
        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            if (!isCustomVoiceEngine()) {
                paint.setColorFilter(colorFilter);
                invalidateSelf();
            }
        }

        @Override
        public void setTint(int tintColor) {
            if (!isCustomVoiceEngine()) {
                super.setTint(tintColor);
            }
        }

        @Override
        public void setTintList(ColorStateList tint) {
            if (!isCustomVoiceEngine()) {
                super.setTintList(tint);
            }
        }

        @Override
        public void setTintMode(PorterDuff.Mode tintMode) {
            if (!isCustomVoiceEngine()) {
                super.setTintMode(tintMode);
            }
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
