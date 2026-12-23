package com.akshaykadam.pixelboard.extension.settings;

import android.content.Context;
import android.content.SharedPreferences;

import com.akshaykadam.pixelboard.extension.govorun.GboardGovorunSettings;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Reiko v2.0.0-alpha.1 hybrid voice & post-processing engine preference model.
 * Uses GboardPatchesSettings.preferences(context) (Device-Protected Storage safe)
 * so InputMethodService and GboardPatchesSettingsActivity always read/write the exact same prefs.
 */
public final class GboardVoiceSelectorSettings {
    public static final String PREFS_NAME = "pixelboard_prefs";
    public static final String PREF_VOICE_ENGINE = "pref_reiko_voice_engine";
    public static final String PREF_VOICE_MODE = "pref_reiko_voice_mode";
    public static final String PREF_ENABLED_ENGINES = "pref_reiko_enabled_engines";
    public static final String PREF_POSTPROC_MODE = "pref_reiko_postproc_mode";
    public static final String LEGACY_PREF_GOVORUN = "pref_govorun_voice_enabled";

    public static final String ENGINE_GIGAAM = "gigaam";
    public static final String ENGINE_GOVORUN = "govorun";
    public static final String ENGINE_RAMBLER = "rambler";
    public static final String ENGINE_STANDARD = "standard";

    public static final String MODE_SINGLE = "single";
    public static final String MODE_MULTI = "multi";

    public static final String POSTPROC_E2E = "e2e";
    public static final String POSTPROC_SAGE = "sage";
    public static final String POSTPROC_QWEN = "qwen";
    public static final String POSTPROC_GEMMA = "gemma";
    public static final String POSTPROC_OPENAI = "openai";

    private GboardVoiceSelectorSettings() {}

    private static SharedPreferences prefs(Context context) {
        if (context == null) return null;
        SharedPreferences shared = GboardPatchesSettings.preferences(context);
        if (shared != null) return shared;
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getActiveEngine(Context context) {
        if (context == null) return ENGINE_RAMBLER;
        SharedPreferences p = prefs(context);
        if (p != null) {
            if (p.contains(PREF_VOICE_ENGINE)) {
                return p.getString(PREF_VOICE_ENGINE, ENGINE_RAMBLER);
            }
            if (p.contains(LEGACY_PREF_GOVORUN)) {
                return p.getBoolean(LEGACY_PREF_GOVORUN, false) ? ENGINE_GOVORUN : ENGINE_RAMBLER;
            }
        }
        try {
            if (GboardGovorunSettings.isEnabled(context)) {
                return ENGINE_GOVORUN;
            }
        } catch (Throwable ignored) {
        }
        return ENGINE_RAMBLER;
    }

    public static void setActiveEngine(Context context, String engine) {
        if (context == null) return;
        String safe = (engine == null || engine.isEmpty()) ? ENGINE_RAMBLER : engine;
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit()
                    .putString(PREF_VOICE_ENGINE, safe)
                    .putBoolean(LEGACY_PREF_GOVORUN, ENGINE_GOVORUN.equals(safe) || ENGINE_GIGAAM.equals(safe))
                    .commit();
        }
    }

    public static String getVoiceMode(Context context) {
        if (context == null) return MODE_MULTI;
        SharedPreferences p = prefs(context);
        return p == null ? MODE_MULTI : p.getString(PREF_VOICE_MODE, MODE_MULTI);
    }

    public static void setVoiceMode(Context context, String mode) {
        if (context == null) return;
        String safe = MODE_SINGLE.equals(mode) ? MODE_SINGLE : MODE_MULTI;
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit().putString(PREF_VOICE_MODE, safe).commit();
        }
    }

    public static Set<String> getEnabledEngines(Context context) {
        Set<String> def = new HashSet<String>(Arrays.asList(ENGINE_GIGAAM, ENGINE_GOVORUN, ENGINE_RAMBLER));
        if (context == null) return def;
        SharedPreferences p = prefs(context);
        Set<String> stored = p == null ? null : p.getStringSet(PREF_ENABLED_ENGINES, null);
        if (stored == null || stored.isEmpty()) return def;
        return new HashSet<String>(stored);
    }

    public static void setEngineEnabled(Context context, String engine, boolean enabled) {
        if (context == null || engine == null || engine.isEmpty()) return;
        Set<String> current = getEnabledEngines(context);
        if (enabled) {
            current.add(engine);
        } else if (current.size() > 1) {
            current.remove(engine);
        }
        SharedPreferences p = prefs(context);
        if (p == null) return;
        SharedPreferences.Editor ed = p.edit();
        ed.putStringSet(PREF_ENABLED_ENGINES, current);
        if (!current.contains(getActiveEngine(context))) {
            String fallback = current.iterator().next();
            ed.putString(PREF_VOICE_ENGINE, fallback);
            ed.putBoolean(LEGACY_PREF_GOVORUN, ENGINE_GOVORUN.equals(fallback) || ENGINE_GIGAAM.equals(fallback));
        }
        ed.commit();
    }

    public static boolean isEngineEnabled(Context context, String engine) {
        return getEnabledEngines(context).contains(engine);
    }

    public static String getPostProcMode(Context context) {
        if (context == null) return POSTPROC_E2E;
        SharedPreferences p = prefs(context);
        return p == null ? POSTPROC_E2E : p.getString(PREF_POSTPROC_MODE, POSTPROC_E2E);
    }

    public static void setPostProcMode(Context context, String mode) {
        if (context == null) return;
        String safe = (mode == null || mode.isEmpty()) ? POSTPROC_E2E : mode;
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit().putString(PREF_POSTPROC_MODE, safe).commit();
        }
    }
}
