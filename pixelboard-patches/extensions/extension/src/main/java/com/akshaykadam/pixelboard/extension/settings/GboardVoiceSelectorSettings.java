package com.akshaykadam.pixelboard.extension.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.akshaykadam.pixelboard.extension.govorun.GboardGovorunSettings;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Reiko v2.0.0-alpha.1 hybrid voice & post-processing engine preference model (step4-eva4).
 * Uses Device-Protected Storage file mirror (reiko_voice_engine.txt) + GboardPatchesSettings.preferences(context)
 * so InputMethodService (directBootAware DE context) and GboardPatchesSettingsActivity (CE context)
 * ALWAYS read/write the exact same engine even across process/cache boundaries.
 */
public final class GboardVoiceSelectorSettings {
    public static final String PREFS_NAME = "pixelboard_prefs";
    public static final String PREF_VOICE_ENGINE = "pref_reiko_voice_engine";
    public static final String PREF_VOICE_MODE = "pref_reiko_voice_mode";
    public static final String PREF_ENABLED_ENGINES = "pref_reiko_enabled_engines";
    public static final String PREF_POSTPROC_MODE = "pref_reiko_postproc_mode";
    public static final String PREF_DRAFT_DISPLAY_MODE = "pref_reiko_draft_display_mode";
    public static final String LEGACY_PREF_GOVORUN = "pref_govorun_voice_enabled";
    private static final String ENGINE_MIRROR_FILE = "reiko_voice_engine.txt";
    private static final String DRAFT_MODE_MIRROR_FILE = "reiko_draft_mode.txt";

    public static final String DRAFT_MODE_WAVE = "wave";
    public static final String DRAFT_MODE_BUBBLE = "bubble";
    public static final String DRAFT_MODE_INLINE = "inline";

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

    private static volatile String cachedMirrorEngine;
    private static volatile long cachedMirrorMtime = -1L;
    private static volatile String cachedDraftMode;
    private static volatile long cachedDraftModeMtime = -1L;

    private GboardVoiceSelectorSettings() {}

    private static Context deviceProtectedContext(Context context) {
        if (context == null) return null;
        Context app = context.getApplicationContext();
        Context base = app != null ? app : context;
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                Context de = base.createDeviceProtectedStorageContext();
                if (de != null) return de;
            } catch (Throwable ignored) {
            }
        }
        return base;
    }

    private static SharedPreferences prefs(Context context) {
        if (context == null) return null;
        SharedPreferences shared = GboardPatchesSettings.preferences(context);
        if (shared != null) return shared;
        Context de = deviceProtectedContext(context);
        return de != null ? de.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) : null;
    }

    private static File mirrorFile(Context context) {
        Context de = deviceProtectedContext(context);
        if (de == null) return null;
        File dir = de.getFilesDir();
        return dir != null ? new File(dir, ENGINE_MIRROR_FILE) : null;
    }

    private static boolean isValidEngine(String value) {
        return ENGINE_GOVORUN.equals(value)
                || ENGINE_GIGAAM.equals(value)
                || ENGINE_RAMBLER.equals(value)
                || ENGINE_STANDARD.equals(value);
    }

    private static String readMirrorEngine(Context context) {
        try {
            File f = mirrorFile(context);
            if (f == null || !f.exists() || !f.isFile()) return null;
            long mtime = f.lastModified();
            if (mtime == cachedMirrorMtime && isValidEngine(cachedMirrorEngine)) {
                return cachedMirrorEngine;
            }
            byte[] buf = new byte[64];
            int n;
            FileInputStream fis = new FileInputStream(f);
            try {
                n = fis.read(buf);
            } finally {
                try { fis.close(); } catch (Throwable ignored) {}
            }
            if (n > 0) {
                String raw = new String(buf, 0, n, StandardCharsets.UTF_8).trim();
                if (isValidEngine(raw)) {
                    cachedMirrorEngine = raw;
                    cachedMirrorMtime = mtime;
                    return raw;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void writeMirrorEngine(Context context, String engine) {
        if (!isValidEngine(engine)) return;
        try {
            File f = mirrorFile(context);
            if (f == null) return;
            FileOutputStream fos = new FileOutputStream(f, false);
            try {
                fos.write(engine.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            } finally {
                try { fos.close(); } catch (Throwable ignored) {}
            }
            cachedMirrorEngine = engine;
            cachedMirrorMtime = f.lastModified();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Ensures any legacy CE preference or GboardGovorunSettings flag is mirrored into
     * Device-Protected Storage so the IME process immediately sees the same engine.
     */
    public static void ensureSyncedToDeviceStorage(Context context) {
        if (context == null) return;
        String mirror = readMirrorEngine(context);
        if (isValidEngine(mirror)) return;
        String resolved = getActiveEngine(context);
        if (isValidEngine(resolved)) {
            setActiveEngine(context, resolved);
        }
    }

    public static String getActiveEngine(Context context) {
        if (context == null) return ENGINE_RAMBLER;

        // 1. Primary: DE file mirror (immune to SharedPreferences cross-process & CE/DE drift)
        String mirror = readMirrorEngine(context);
        if (isValidEngine(mirror)) {
            return mirror;
        }

        // 2. SharedPreferences via GboardPatchesSettings (DE)
        SharedPreferences p = prefs(context);
        if (p != null) {
            if (p.contains(PREF_VOICE_ENGINE)) {
                String v = p.getString(PREF_VOICE_ENGINE, ENGINE_RAMBLER);
                if (isValidEngine(v)) {
                    writeMirrorEngine(context, v);
                    return v;
                }
            }
            if (p.contains(LEGACY_PREF_GOVORUN)) {
                String v = p.getBoolean(LEGACY_PREF_GOVORUN, false) ? ENGINE_GOVORUN : ENGINE_RAMBLER;
                writeMirrorEngine(context, v);
                return v;
            }
        }

        // 3. Legacy CE pixelboard_prefs migration (from step4-eva2)
        try {
            SharedPreferences legacyCe = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            if (legacyCe != null && legacyCe.contains(PREF_VOICE_ENGINE)) {
                String v = legacyCe.getString(PREF_VOICE_ENGINE, ENGINE_RAMBLER);
                if (isValidEngine(v)) {
                    setActiveEngine(context, v);
                    return v;
                }
            }
        } catch (Throwable ignored) {
        }

        // 4. Fallback to GboardGovorunSettings flag
        try {
            if (GboardGovorunSettings.isEnabled(context)) {
                setActiveEngine(context, ENGINE_GOVORUN);
                return ENGINE_GOVORUN;
            }
        } catch (Throwable ignored) {
        }
        return ENGINE_RAMBLER;
    }

    public static void setActiveEngine(Context context, String engine) {
        if (context == null) return;
        String safe = isValidEngine(engine) ? engine : ENGINE_RAMBLER;
        writeMirrorEngine(context, safe);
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
            writeMirrorEngine(context, fallback);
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

    private static File draftMirrorFile(Context context) {
        Context de = deviceProtectedContext(context);
        if (de == null) return null;
        File dir = de.getFilesDir();
        return dir != null ? new File(dir, DRAFT_MODE_MIRROR_FILE) : null;
    }

    private static boolean isValidDraftMode(String value) {
        return DRAFT_MODE_WAVE.equals(value)
                || DRAFT_MODE_BUBBLE.equals(value)
                || DRAFT_MODE_INLINE.equals(value);
    }

    private static String readMirrorDraftMode(Context context) {
        try {
            File f = draftMirrorFile(context);
            if (f == null || !f.exists() || !f.isFile()) return null;
            long mtime = f.lastModified();
            if (mtime == cachedDraftModeMtime && isValidDraftMode(cachedDraftMode)) {
                return cachedDraftMode;
            }
            byte[] buf = new byte[32];
            int n;
            FileInputStream fis = new FileInputStream(f);
            try {
                n = fis.read(buf);
            } finally {
                try { fis.close(); } catch (Throwable ignored) {}
            }
            if (n > 0) {
                String raw = new String(buf, 0, n, StandardCharsets.UTF_8).trim();
                if (isValidDraftMode(raw)) {
                    cachedDraftMode = raw;
                    cachedDraftModeMtime = mtime;
                    return raw;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void writeMirrorDraftMode(Context context, String mode) {
        if (!isValidDraftMode(mode)) return;
        try {
            File f = draftMirrorFile(context);
            if (f == null) return;
            FileOutputStream fos = new FileOutputStream(f, false);
            try {
                fos.write(mode.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            } finally {
                try { fos.close(); } catch (Throwable ignored) {}
            }
            cachedDraftMode = mode;
            cachedDraftModeMtime = f.lastModified();
        } catch (Throwable ignored) {}
    }

    public static String getDraftDisplayMode(Context context) {
        if (context == null) return DRAFT_MODE_WAVE;
        String mirror = readMirrorDraftMode(context);
        if (isValidDraftMode(mirror)) {
            return mirror;
        }
        SharedPreferences p = prefs(context);
        if (p != null && p.contains(PREF_DRAFT_DISPLAY_MODE)) {
            String v = p.getString(PREF_DRAFT_DISPLAY_MODE, DRAFT_MODE_WAVE);
            if (isValidDraftMode(v)) {
                writeMirrorDraftMode(context, v);
                return v;
            }
        }
        return DRAFT_MODE_WAVE;
    }

    public static void setDraftDisplayMode(Context context, String mode) {
        if (context == null) return;
        String safe = isValidDraftMode(mode) ? mode : DRAFT_MODE_WAVE;
        writeMirrorDraftMode(context, safe);
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit().putString(PREF_DRAFT_DISPLAY_MODE, safe).commit();
        }
    }

    public static String describeDraftDisplayMode(String mode) {
        if (DRAFT_MODE_BUBBLE.equals(mode)) return "Облачко над тулбаром";
        if (DRAFT_MODE_INLINE.equals(mode)) return "Прямо в тексте (у курсора)";
        return "Поверх волны (магический текст)";
    }
}
