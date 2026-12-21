package com.akshaykadam.pixelboard.extension.settings;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Reiko v1.5.5 hybrid voice engine preference model.
 * Keeps full backward compatibility with legacy pref_govorun_voice_enabled.
 */
public final class GboardVoiceSelectorSettings {
    public static final String PREFS_NAME = "pixelboard_prefs";
    public static final String PREF_VOICE_ENGINE = "pref_reiko_voice_engine";
    public static final String PREF_VOICE_MODE = "pref_reiko_voice_mode";
    public static final String LEGACY_PREF_GOVORUN = "pref_govorun_voice_enabled";

    public static final String ENGINE_GIGAAM = "gigaam";
    public static final String ENGINE_GOVORUN = "govorun";
    public static final String ENGINE_RAMBLER = "rambler";
    public static final String ENGINE_STANDARD = "standard";

    public static final String MODE_SINGLE = "single";
    public static final String MODE_MULTI = "multi";

    private GboardVoiceSelectorSettings() {}

    public static String getActiveEngine(Context context) {
        if (context == null) return ENGINE_STANDARD;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (prefs.contains(PREF_VOICE_ENGINE)) {
            return prefs.getString(PREF_VOICE_ENGINE, ENGINE_STANDARD);
        }
        return prefs.getBoolean(LEGACY_PREF_GOVORUN, false) ? ENGINE_GOVORUN : ENGINE_STANDARD;
    }

    public static void setActiveEngine(Context context, String engine) {
        if (context == null) return;
        String safe = (engine == null || engine.isEmpty()) ? ENGINE_STANDARD : engine;
        SharedPreferences.Editor ed = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit();
        ed.putString(PREF_VOICE_ENGINE, safe);
        ed.putBoolean(LEGACY_PREF_GOVORUN, ENGINE_GOVORUN.equals(safe));
        ed.apply();
    }

    public static String getVoiceMode(Context context) {
        if (context == null) return MODE_SINGLE;
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(PREF_VOICE_MODE, MODE_SINGLE);
    }

    public static void setVoiceMode(Context context, String mode) {
        if (context == null) return;
        String safe = MODE_MULTI.equals(mode) ? MODE_MULTI : MODE_SINGLE;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(PREF_VOICE_MODE, safe).apply();
    }
}
