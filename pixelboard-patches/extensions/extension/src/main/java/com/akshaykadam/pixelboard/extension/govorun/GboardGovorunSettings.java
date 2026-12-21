package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

/**
 * Stores optional Govorun Recognition API voice typing preferences.
 * Disabled by default so stock / Rambler voice typing remains untouched.
 */
public final class GboardGovorunSettings {
    public static final String GOVORUN_PACKAGE = "com.govorun.lite";
    public static final String PREF_KEY_ENABLED = "pref_govorun_voice_enabled";
    public static final boolean DEFAULT_ENABLED = false;

    private GboardGovorunSettings() {
    }

    public static SharedPreferences preferences(Context context) {
        return GboardPatchesSettings.preferences(context);
    }

    public static boolean isEnabled(Context context) {
        if (context == null) {
            return DEFAULT_ENABLED;
        }
        SharedPreferences prefs = preferences(context);
        return prefs != null && prefs.getBoolean(PREF_KEY_ENABLED, DEFAULT_ENABLED);
    }

    public static boolean writeEnabled(Context context, boolean enabled) {
        if (context == null) {
            return false;
        }
        SharedPreferences prefs = preferences(context);
        return prefs != null && prefs.edit().putBoolean(PREF_KEY_ENABLED, enabled).commit();
    }

    public static boolean isGovorunInstalled(Context context) {
        if (context == null) {
            return false;
        }
        try {
            context.getPackageManager().getPackageInfo(GOVORUN_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
