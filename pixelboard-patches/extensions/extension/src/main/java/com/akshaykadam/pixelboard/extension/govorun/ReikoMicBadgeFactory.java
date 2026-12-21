package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

/**
 * Dynamic microphone icon factory for Reiko v2.0.0-alpha.1.
 * Changes the mic emblem depending on the active voice engine:
 * - gigaam (Рэйко Голос): dusty-rose mic with subtle original diamond-star crest.
 * - govorun (Говорун 2 API): original wave-wing mic accent (respecting BRAND_NOTICE.txt).
 * - rambler / standard: classic Google-style minimal microphone icon.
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

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            if (w <= 0 || h <= 0) return;

            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float s = Math.min(w, h);

            int primaryColor;
            int badgeColor;
            if (GboardVoiceSelectorSettings.ENGINE_GIGAAM.equals(engine)) {
                primaryColor = active ? Color.parseColor("#FFF2E9EC") : Color.parseColor("#FFD4A0AB");
                badgeColor = Color.parseColor("#FFC98E9B");
            } else if (GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(engine)) {
                primaryColor = active ? Color.parseColor("#FFF2E9EC") : Color.parseColor("#FF7CC49A");
                badgeColor = Color.parseColor("#FF5FB384");
            } else {
                // Rambler / Standard: crisp Google-style neutral mic
                primaryColor = active ? Color.parseColor("#FF8AB4F8") : Color.parseColor("#FFE8EAED");
                badgeColor = Color.parseColor("#FF8AB4F8");
            }

            // Soft circular glow ring when active
            if (active) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((badgeColor & 0x00FFFFFF) | 0x33000000);
                canvas.drawCircle(cx, cy, s * 0.46f, paint);
            }

            // Microphone capsule
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(primaryColor);
            float capW = s * 0.22f;
            float capH = s * 0.36f;
            float capTop = cy - s * 0.26f;
            rect.set(cx - capW * 0.5f, capTop, cx + capW * 0.5f, capTop + capH);
            canvas.drawRoundRect(rect, capW * 0.5f, capW * 0.5f, paint);

            // U-cradle arc & stem
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, s * 0.065f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            rect.set(cx - s * 0.20f, cy - s * 0.14f, cx + s * 0.20f, cy + s * 0.20f);
            canvas.drawArc(rect, 0f, 180f, false, paint);
            canvas.drawLine(cx, cy + s * 0.20f, cx, cy + s * 0.31f, paint);
            canvas.drawLine(cx - s * 0.12f, cy + s * 0.31f, cx + s * 0.12f, cy + s * 0.31f, paint);

            // Engine-specific emblem mark
            if (GboardVoiceSelectorSettings.ENGINE_GIGAAM.equals(engine)) {
                // Reiko original 4-point diamond-star crest at top-right
                float bx = cx + s * 0.24f;
                float by = cy - s * 0.24f;
                float r = s * 0.11f;
                path.reset();
                path.moveTo(bx, by - r);
                path.lineTo(bx + r * 0.35f, by - r * 0.35f);
                path.lineTo(bx + r, by);
                path.lineTo(bx + r * 0.35f, by + r * 0.35f);
                path.lineTo(bx, by + r);
                path.lineTo(bx - r * 0.35f, by + r * 0.35f);
                path.lineTo(bx - r, by);
                path.lineTo(bx - r * 0.35f, by - r * 0.35f);
                path.close();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(badgeColor);
                canvas.drawPath(path, paint);
            } else if (GboardVoiceSelectorSettings.ENGINE_GOVORUN.equals(engine)) {
                // Original wave-wing accent arcs referencing Govorun (no trademarked bird asset)
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.2f, s * 0.045f));
                paint.setColor(badgeColor);
                rect.set(cx + s * 0.11f, cy - s * 0.26f, cx + s * 0.35f, cy - s * 0.02f);
                canvas.drawArc(rect, -55f, 110f, false, paint);
            }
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
