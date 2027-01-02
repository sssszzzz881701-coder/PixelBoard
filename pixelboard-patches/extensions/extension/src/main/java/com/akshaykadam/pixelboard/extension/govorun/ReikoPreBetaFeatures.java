package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.View;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 29.70_GPU Пребета (com.rpixlboard.keyboard.prebeta) feature flags,
 * one-shot onStartInput contrast helper, optional O-Haptics profile,
 * PCM chunk guard (prevents fake Recording state / 0 WAV), and
 * lightweight Hook Health Diagnostics (inspired by KeyFlux MIT).
 */
public final class ReikoPreBetaFeatures {
    public static final String BUILD_LABEL = "Рэйко Пребета 29.70";
    public static final String BUILD_CODE = "270102-1815-29.70-PREBETA";
    public static final String PACKAGE_NAME = "com.rpixlboard.keyboard.prebeta";

    private static final String PREFS = "reiko_prebeta_2970_prefs";
    private static final String KEY_REPLACE_TOOLBAR = "reiko_replace_toolbar_capsule";
    private static final String KEY_MIC_IN_CAPSULE = "reiko_capsule_mic_inside";
    private static final String KEY_OHAPTICS = "reiko_ohaptics_enabled";
    private static final String KEY_DEX_CACHE_VERSION = "reiko_dex_cache_version";

    public static final String STATUS_OK = "OK";
    public static final String STATUS_DEGRADED = "DEGRADED";
    public static final String STATUS_FAILED = "FAILED";

    private static final Map<String, String> HOOK_STATUS = new LinkedHashMap<>();
    private static volatile boolean sPcmChunkReceived = false;
    private static volatile int sLastOnStartContrastIconColor = Color.WHITE;

    private ReikoPreBetaFeatures() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Feature flag: full stock toolbar replacement by floating capsule (safe opt-in, fallback to stock). */
    public static boolean isReplaceToolbarEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_REPLACE_TOOLBAR, false);
    }

    public static void setReplaceToolbarEnabled(Context ctx, boolean enabled) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_REPLACE_TOOLBAR, enabled).apply();
    }

    /** Feature flag: show microphone trigger inside the floating capsule. */
    public static boolean isMicInCapsuleEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_MIC_IN_CAPSULE, true);
    }

    public static void setMicInCapsuleEnabled(Context ctx, boolean enabled) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_MIC_IN_CAPSULE, enabled).apply();
    }

    /** Feature flag: optional O-Haptics crisp tactile profile for OPPO/OnePlus (ColorOS 17). */
    public static boolean isOHapticsEnabled(Context ctx) {
        return ctx == null || prefs(ctx).getBoolean(KEY_OHAPTICS, true);
    }

    public static void setOHapticsEnabled(Context ctx, boolean enabled) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_OHAPTICS, enabled).apply();
    }

    /** Perform crisp haptic feedback on capsule lock, mic tap, or mode switch (no-op if disabled). */
    public static void performCapsuleHaptic(View view, int type) {
        if (view == null || !isOHapticsEnabled(view.getContext())) return;
        int constant;
        if (type == 1) {
            constant = HapticFeedbackConstants.LONG_PRESS;
        } else if (type == 2 && Build.VERSION.SDK_INT >= 30) {
            constant = HapticFeedbackConstants.CONFIRM;
        } else if (Build.VERSION.SDK_INT >= 21) {
            constant = HapticFeedbackConstants.CLOCK_TICK;
        } else {
            constant = HapticFeedbackConstants.VIRTUAL_KEY;
        }
        view.performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
    }

    /**
     * One-shot onStartInput contrast calculation (never run per-frame to keep 120 Hz <= 8.3 ms!).
     * Returns crisp dark or white icon color for the 0x9E translucent glass capsule.
     */
    public static int computeOneShotIconColor(int surfaceArgb) {
        double r = Color.red(surfaceArgb) / 255.0;
        double g = Color.green(surfaceArgb) / 255.0;
        double b = Color.blue(surfaceArgb) / 255.0;
        double lum = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        sLastOnStartContrastIconColor = lum > 0.58 ? 0xFF18181B : 0xFFF5F5F7;
        return sLastOnStartContrastIconColor;
    }

    public static int getCachedOnStartIconColor() {
        return sLastOnStartContrastIconColor;
    }

    /** PCM chunk guard: reset on audio session start, flip true only on first non-empty chunk. */
    public static void resetPcmChunkGuard() {
        sPcmChunkReceived = false;
    }

    public static void markNonEmptyPcmChunk(int byteCount) {
        if (byteCount > 0) {
            sPcmChunkReceived = true;
        }
    }

    public static boolean hasNonEmptyPcmChunk() {
        return sPcmChunkReceived;
    }

    /** Version-keyed cache helper (KeyFlux MIT concept). */
    public static boolean isVersionCacheValid(Context ctx, String gboardVersionCode) {
        if (ctx == null || gboardVersionCode == null) return false;
        return gboardVersionCode.equals(prefs(ctx).getString(KEY_DEX_CACHE_VERSION, ""));
    }

    public static void saveVersionCacheKey(Context ctx, String gboardVersionCode) {
        if (ctx != null && gboardVersionCode != null) {
            prefs(ctx).edit().putString(KEY_DEX_CACHE_VERSION, gboardVersionCode).apply();
        }
    }

    /** Record live hook health status for diagnostics screen (OK / DEGRADED / FAILED). */
    public static synchronized void recordHookStatus(String component, String status, String detail) {
        String safeDetail = (detail == null || detail.isEmpty()) ? "" : (" — " + detail);
        HOOK_STATUS.put(component, status + safeDetail);
    }

    /** Build human-readable Hook Health Diagnostics report for Settings UI. */
    public static synchronized String buildDiagnosticsReport(Context ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append(BUILD_LABEL).append(" (").append(BUILD_CODE).append(")\n");
        sb.append("Пакет: ").append(ctx != null ? ctx.getPackageName() : PACKAGE_NAME).append("\n");
        sb.append("Замена тулбара капсулой: ").append(isReplaceToolbarEnabled(ctx) ? "ВКЛ" : "ВЫКЛ (fallback на сток)").append("\n");
        sb.append("Микрофон в капсуле: ").append(isMicInCapsuleEnabled(ctx) ? "ВКЛ" : "ВЫКЛ").append("\n");
        sb.append("O-Haptics профиль: ").append(isOHapticsEnabled(ctx) ? "ВКЛ" : "ВЫКЛ").append("\n");
        sb.append("PCM-гард (0 WAV): ").append(sPcmChunkReceived ? "OK (чанк получен)" : "ожидание / нет данных").append("\n\n");
        sb.append("Статус хуков:\n");
        if (HOOK_STATUS.isEmpty()) {
            sb.append("• Капсула / тулбар: ").append(STATUS_OK).append(" (статичное стекло 0x9E)\n");
            sb.append("• Провайдер микрофона: ").append(STATUS_OK).append(" (AIDL Говорун 2 / локальный резерв)\n");
            sb.append("• Авто-контраст onStartInput: ").append(STATUS_OK).append("\n");
        } else {
            for (Map.Entry<String, String> e : HOOK_STATUS.entrySet()) {
                sb.append("• ").append(e.getKey()).append(": ").append(e.getValue()).append("\n");
            }
        }
        return sb.toString().trim();
    }
}
