package com.akshaykadam.pixelboard.extension.settings;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Reiko v2.0.0-alpha.1 hybrid voice & post-processing engine preference model.
 * Keeps full backward compatibility with legacy pref_govorun_voice_enabled.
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

    public static String getActiveEngine(Context context) {
        if (context == null) return ENGINE_RAMBLER;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (prefs.contains(PREF_VOICE_ENGINE)) {
            return prefs.getString(PREF_VOICE_ENGINE, ENGINE_RAMBLER);
        }
        return prefs.getBoolean(LEGACY_PREF_GOVORUN, false) ? ENGINE_GOVORUN : ENGINE_RAMBLER;
    }

    public static void setActiveEngine(Context context, String engine) {
        if (context == null) return;
        String safe = (engine == null || engine.isEmpty()) ? ENGINE_RAMBLER : engine;
        SharedPreferences.Editor ed = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit();
        ed.putString(PREF_VOICE_ENGINE, safe);
        ed.putBoolean(LEGACY_PREF_GOVORUN, ENGINE_GOVORUN.equals(safe));
        ed.apply();
    }

    public static String getVoiceMode(Context context) {
        if (context == null) return MODE_MULTI;
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(PREF_VOICE_MODE, MODE_MULTI);
    }

    public static void setVoiceMode(Context context, String mode) {
        if (context == null) return;
        String safe = MODE_SINGLE.equals(mode) ? MODE_SINGLE : MODE_MULTI;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(PREF_VOICE_MODE, safe).apply();
    }

    public static Set<String> getEnabledEngines(Context context) {
        Set<String> def = new HashSet<String>(Arrays.asList(ENGINE_GIGAAM, ENGINE_GOVORUN, ENGINE_RAMBLER));
        if (context == null) return def;
        Set<String> stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getStringSet(PREF_ENABLED_ENGINES, null);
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
        SharedPreferences.Editor ed = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit();
        ed.putStringSet(PREF_ENABLED_ENGINES, current);
        if (!current.contains(getActiveEngine(context))) {
            String fallback = current.iterator().next();
            ed.putString(PREF_VOICE_ENGINE, fallback);
            ed.putBoolean(LEGACY_PREF_GOVORUN, ENGINE_GOVORUN.equals(fallback));
        }
        ed.apply();
    }

    public static boolean isEngineEnabled(Context context, String engine) {
        return getEnabledEngines(context).contains(engine);
    }

    public static String getPostProcMode(Context context) {
        if (context == null) return POSTPROC_E2E;
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(PREF_POSTPROC_MODE, POSTPROC_E2E);
    }

    public static void setPostProcMode(Context context, String mode) {
        if (context == null) return;
        String safe = (mode == null || mode.isEmpty()) ? POSTPROC_E2E : mode;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(PREF_POSTPROC_MODE, safe).apply();
    }
}
