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
 * Reiko v2.0.0-alpha.1 hybrid voice & post-processing engine preference model (0925-20).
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
    public static final String PREF_VOICE_UI_MODE = "pref_reiko_voice_ui_mode";
    public static final String PREF_LIVE_PARTIAL_TEXT = "pref_reiko_live_partial_text";
    private static final String PREF_MIGRATED_2964_LIVE_CLOUD_OFF = "pref_reiko_migrated_2964_live_cloud_off";

    // 0925-20 open test toggles & device tuning
    public static final String PREF_VAD_NS_ENABLED = "pref_reiko_vad_ns_enabled";
    public static final String PREF_HEADSET_LE_ENABLED = "pref_reiko_headset_le_enabled";
    public static final String PREF_AUDIO_FOCUS_MODE = "pref_reiko_audio_focus_mode";
    // 29.59: Govorun 2 cloud preview mode (direct / hybrid TinyASR->Govorun / buffered)
    public static final String PREF_GOVORUN_PREVIEW_MODE = "pref_reiko_govorun_preview_mode";
    public static final String GOVORUN_PREVIEW_DIRECT = "direct";
    public static final String GOVORUN_PREVIEW_HYBRID = "hybrid";
    public static final String GOVORUN_PREVIEW_BUFFERED = "buffered";
    // 29.59: Configurable Hold/Lock engine (gigaam / govorun / hybrid)
    public static final String PREF_HOLD_ENGINE = "pref_reiko_hold_engine";
    public static final String HOLD_ENGINE_GIGAAM = "gigaam";
    public static final String HOLD_ENGINE_GOVORUN = "govorun";
    public static final String HOLD_ENGINE_HYBRID = "hybrid";
    // 29.59: 2D Backspace Undo pill position, style, and floating top offset
    public static final String PREF_UNDO_POSITION = "pref_reiko_undo_position";
    public static final String UNDO_POS_TB_PILL = "tb_pill";
    public static final String UNDO_POS_TB_STRIP = "tb_strip";
    public static final String UNDO_POS_TOP_FLOAT = "top_float";
    public static final String PREF_UNDO_STYLE = "pref_reiko_undo_style";
    public static final String UNDO_STYLE_CLOUD = "cloud";
    public static final String UNDO_STYLE_BORDER = "border";
    public static final String PREF_UNDO_FLOAT_OFFSET_DP = "pref_reiko_undo_float_offset_dp";
    public static final String PREF_BEEP_ENABLED = "pref_reiko_beep_enabled";
    public static final String PREF_GIGAAM_THREADS = "pref_reiko_gigaam_threads";
    public static final String PREF_GIGAAM_DECODE_METHOD = "reiko_gigaam_decode_method";
    public static final String DECODE_MODIFIED_BEAM = "modified_beam_search";
    public static final String DECODE_GREEDY = "greedy_search";
    public static final String PREF_GIGAAM_HOTWORDS = "reiko_gigaam_hotwords";
    public static final String DEFAULT_HOTWORDS = "APK\nStarForge\nРэйко\nГоворун\nсборка\nсборку\nсборки\nлоги\nпромпта\nфичер-реквест\nGigaAM\nGemma\nQwen\nGrok\nRuPunct\nSilero\nTinyASR\nReiPixelBoard\nOnePlus\nPixelBoard\nGboard";
    public static final String PREF_GIGAAM_AUDIO_SOURCE = "reiko_gigaam_audio_source";
    public static final String AUDIO_SOURCE_VOICE_REC = "voice_recognition";
    public static final String AUDIO_SOURCE_MIC = "mic";
    public static final String PREF_GIGAAM_NS_ENABLED = "reiko_gigaam_ns_enabled";
    public static final String PREF_POST_FILTER_ENABLED = "reiko_post_filter_enabled";
    // 29.61: Granular local post-processing & formatting toggles
    public static final String PREF_POST_FILTER_GOVORUN_ENABLED = "reiko_post_filter_govorun_enabled";
    public static final String PREF_AUTO_LISTS_ENABLED = "reiko_auto_lists_enabled";
    public static final String PREF_CAPITALIZE_SENTENCES_ENABLED = "reiko_capitalize_sentences_enabled";
    public static final String PREF_CUSTOM_DICT = "reiko_custom_dict";
    public static final String PREF_CLOUD_SOFTNESS = "pref_reiko_cloud_softness";
    public static final String PREF_CLOUD_VIOLET = "pref_reiko_cloud_violet";
    public static final String PREF_CLOUD_OPACITY = "pref_reiko_cloud_opacity";
    public static final String PREF_CLOUD_WIDTH_PCT = "pref_reiko_cloud_width_pct";
    public static final String PREF_CLOUD_TOP_PCT = "pref_reiko_cloud_top_pct";
    public static final String PREF_CLOUD_ANIM_MODE = "pref_reiko_cloud_anim_mode";
    public static final String CLOUD_ANIM_TELEPROMPTER = "teleprompter";
    public static final String CLOUD_ANIM_MIST = "mist";
    public static final String PREF_CLOUD_LINE_MODE = "pref_reiko_cloud_line_mode";
    public static final String CLOUD_LINE_ONE = "1line";
    public static final String CLOUD_LINE_TWO = "2line";
    public static final String PREF_AUTO_COPY_MISSED_TO_CLIPBOARD = "pref_reiko_auto_copy_missed_to_clipboard";
    public static final String PREF_CLIPBOARD_BACKUP_MODE = "pref_reiko_clipboard_backup_mode";
    public static final String CLIP_BACKUP_FAILED_ONLY = "failed_only";
    public static final String CLIP_BACKUP_ALWAYS_ON_HIDE = "always_on_hide";
    public static final String CLIP_BACKUP_DRAFTS_ONLY = "drafts_only";
    private static final String PREF_FLUID_PILL_MODE = "reiko_fluid_pill_mode";
    public static final String FLUID_PILL_TIMER = "timer";
    public static final String FLUID_PILL_WORDS_MODEL = "words_model";
    private static final String PREF_HOLD_SMART_VIBRATE_WARN = "reiko_hold_smart_vibrate_warn";
    public static final String PREF_CLOUD_STYLE = "pref_reiko_cloud_style";
    public static final String CLOUD_STYLE_GLASS_PILL = "glass_pill";
    public static final String CLOUD_STYLE_FROSTED_BAR = "frosted_bar";
    public static final String CLOUD_STYLE_NEON_PILL = "neon_pill";
    public static final String PREF_SETTINGS_LAYOUT = "pref_reiko_settings_layout";
    public static final String LAYOUT_TABS = "tabs";
    public static final String LAYOUT_HUB = "hub";
    public static final String LAYOUT_ACCORDION = "accordion";
    public static final String PREF_SETTINGS_TAB = "pref_reiko_settings_tab";
    public static final String PREF_CLOUD_WAVE_SCALE = "pref_reiko_cloud_wave_scale";
    public static final String PREF_CLOUD_TEXT_SP = "pref_reiko_cloud_text_sp";
    public static final String PREF_CLOUD_ORGANIC = "pref_reiko_cloud_organic";
    public static final String PREF_CLOUD_LENS_BLUR = "pref_reiko_cloud_lens_blur";
    public static final String PREF_SV_ENABLED = "pref_reiko_sv_enabled";
    public static final String PREF_SV_THRESHOLD = "pref_reiko_sv_threshold";
    public static final float SV_THRESHOLD_DEFAULT = 0.52f;

    // 29.3: Acoustic front-end calibration (15s mic check) + Silero VAD v6.3 + Local LLM self-correction
    public static final String PREF_MIC_GAIN_DB = "pref_reiko_mic_gain_db";
    public static final float MIC_GAIN_DB_DEFAULT = 12.0f;
    public static final String PREF_MIC_CALIB_SUMMARY = "pref_reiko_mic_calib_summary";
    public static final String PREF_VAD_THRESHOLD = "pref_reiko_vad_threshold";
    public static final float VAD_THRESHOLD_DEFAULT = 0.18f;
    public static final String PREF_VAD_MIN_SILENCE_S = "pref_reiko_vad_min_silence_s";
    public static final float VAD_MIN_SILENCE_DEFAULT = 0.85f;
    private static final String PREF_VAD_V21_CTX_MIGRATED = "pref_reiko_vad_v22_ctx_migrated";
    public static final String PREF_LOCAL_LLM_ENABLED = "pref_reiko_local_llm_enabled";
    public static final String PREF_LOCAL_LLM_MODEL = "pref_reiko_local_llm_model";
    public static final String PREF_LOCAL_LLM_ENDPOINT = "pref_reiko_local_llm_endpoint";
    public static final String PREF_LLM_AUTO_SELF_CORRECT = "pref_reiko_llm_auto_self_correct";

    public static final String AUDIO_FOCUS_AUTO = "auto";
    public static final String AUDIO_FOCUS_NONE = "none";
    public static final String AUDIO_FOCUS_DUCK = "duck";
    public static final String AUDIO_FOCUS_PAUSE = "pause";

    public static final String LEGACY_PREF_GOVORUN = "pref_govorun_voice_enabled";
    private static final String ENGINE_MIRROR_FILE = "reiko_voice_engine.txt";

    public static final String ENGINE_TINYASR = "tinyasr";
    public static final String ENGINE_GIGAAM = "gigaam";
    public static final String ENGINE_GOVORUN = "govorun";
    public static final String PREF_CLOUD_TELEGRAM_MODE = "pref_reiko_cloud_telegram_3line";
    public static final String PREF_CLOUD_LIVE_TAIL_ACCENT = "pref_reiko_cloud_live_tail_accent";
    public static final String PREF_CLOUD_ROLLER_LINES = "pref_reiko_cloud_roller_lines";
    public static final String PREF_TINYASR_TWO_PASS_ENABLED = "pref_reiko_tinyasr_two_pass_enabled";
    public static final String PREF_TINYASR_TWO_PASS_MIN_SEC = "pref_reiko_tinyasr_two_pass_min_sec";
    public static final String PREF_MIGRATED_2928 = "pref_reiko_2928_cold_conveyor_migrated";
    public static final String PREF_MIGRATED_2931 = "pref_reiko_2931_min55_migrated";
    public static final boolean DEFAULT_TINYASR_TWO_PASS = true;
    public static final String PREF_RUPUNCT_ENABLED = "pref_reiko_rupunct_enabled";
    public static final String PREF_RUPUNCT_OFF_2951 = "pref_reiko_rupunct_off_2951";
    public static final String PREF_NEURAL_DENOISER_ENABLED = "pref_reiko_neural_denoiser_enabled";
    public static final String PREF_NEURAL_DENOISER_MODEL = "pref_reiko_neural_denoiser_model";
    public static final String DENOISER_GTCRN = "gtcrn";
    public static final String DENOISER_DPDFNET = "dpdfnet";
    public static final String PREF_GIGAAM_PROVIDER = "pref_reiko_gigaam_provider";
    public static final String GIGAAM_PROVIDER_CPU = "cpu";
    public static final String GIGAAM_PROVIDER_XNNPACK = "xnnpack";
    public static final String PREF_DICT_MIGRATED_2939 = "pref_reiko_2939_dict_merged";
    public static final String PREF_DICT_SCHEMA_VER = "pref_reiko_dict_schema_ver";
    private static final int CURRENT_DICT_SCHEMA_VER = 2954;
    public static final String ACCENT_TELEGRAM_BLUE = "blue";
    public static final String ACCENT_NEON_PINK = "pink";
    public static final String ENGINE_RAMBLER = "rambler";
    public static final String ENGINE_STANDARD = "standard";

    public static final String MODE_SINGLE = "single";
    public static final String MODE_MULTI = "multi";

    public static final String POSTPROC_E2E = "e2e";
    public static final String POSTPROC_SAGE = "sage";
    public static final String POSTPROC_QWEN = "qwen";
    public static final String POSTPROC_GEMMA = "gemma";
    public static final String POSTPROC_OPENAI = "openai";

    public static final String UI_MODE_OVAL = "oval";
    public static final String UI_MODE_TOOLBAR = "toolbar";
    public static final String UI_MODE_FIELD = "field";

    private static volatile String cachedMirrorEngine;
    private static volatile long cachedMirrorMtime = -1L;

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

    private static volatile boolean migrated2928Checked = false;
    private static volatile boolean migrated2931Checked = false;

    private static SharedPreferences prefs(Context context) {
        if (context == null) return null;
        SharedPreferences shared = GboardPatchesSettings.preferences(context);
        SharedPreferences p = shared;
        if (p == null) {
            Context de = deviceProtectedContext(context);
            p = de != null ? de.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) : null;
        }
        if (p != null && !migrated2928Checked) {
            migrated2928Checked = true;
            try {
                if (!p.getBoolean(PREF_MIGRATED_2928, false)) {
                    SharedPreferences.Editor ed = p.edit();
                    // 29.28 Cold Conveyor: Local LLM strictly on-demand (never auto-run on dictation paste)
                    ed.putBoolean(PREF_LLM_AUTO_SELF_CORRECT, false);
                    ed.putBoolean(PREF_LLM_AUTO_IMPROVE, false);
                    int oldMin = p.getInt(PREF_TINYASR_TWO_PASS_MIN_SEC, 45);
                    if (oldMin == 6 || oldMin == 10) {
                        ed.putInt(PREF_TINYASR_TWO_PASS_MIN_SEC, 45);
                    }
                    ed.putBoolean(PREF_MIGRATED_2928, true);
                    ed.apply();
                }
            } catch (Throwable ignored) {}
        }
        if (p != null && !migrated2931Checked) {
            migrated2931Checked = true;
            try {
                if (!p.getBoolean(PREF_MIGRATED_2931, false)) {
                    SharedPreferences.Editor ed = p.edit();
                    if (p.getInt(PREF_TINYASR_TWO_PASS_MIN_SEC, 55) == 45) {
                        ed.putInt(PREF_TINYASR_TWO_PASS_MIN_SEC, 55);
                    }
                    ed.putBoolean(PREF_MIGRATED_2931, true);
                    ed.apply();
                }
            } catch (Throwable ignored) {}
        }
        return p;
    }

    private static File mirrorFile(Context context) {
        Context de = deviceProtectedContext(context);
        if (de == null) return null;
        File dir = de.getFilesDir();
        return dir != null ? new File(dir, ENGINE_MIRROR_FILE) : null;
    }

    private static boolean isValidEngine(String value) {
        return ENGINE_TINYASR.equals(value)
                || ENGINE_GOVORUN.equals(value)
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

    public static final String DEFAULT_VOICE_ENGINE = ENGINE_TINYASR;
    public static final boolean DEFAULT_CLOUD_TELEGRAM_3LINE = true;

    public static void ensureSyncedToDeviceStorage(Context context) {
        if (context == null) return;
        String mirror = readMirrorEngine(context);
        if (!ENGINE_GIGAAM.equals(mirror) && !ENGINE_TINYASR.equals(mirror) && !ENGINE_GOVORUN.equals(mirror)) {
            setActiveEngine(context, DEFAULT_VOICE_ENGINE);
        }
    }

    public static boolean isCloudTelegram3LineMode(Context context) {
        if (context == null) return DEFAULT_CLOUD_TELEGRAM_3LINE;
        SharedPreferences p = prefs(context);
        return p == null ? DEFAULT_CLOUD_TELEGRAM_3LINE : p.getBoolean(PREF_CLOUD_TELEGRAM_MODE, DEFAULT_CLOUD_TELEGRAM_3LINE);
    }

    public static void setCloudTelegram3LineMode(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_CLOUD_TELEGRAM_MODE, enabled).apply();
    }

    public static String getCloudLiveTailAccent(Context context) {
        if (context == null) return ACCENT_TELEGRAM_BLUE;
        SharedPreferences p = prefs(context);
        String v = p == null ? ACCENT_TELEGRAM_BLUE : p.getString(PREF_CLOUD_LIVE_TAIL_ACCENT, ACCENT_TELEGRAM_BLUE);
        return ACCENT_NEON_PINK.equals(v) ? ACCENT_NEON_PINK : ACCENT_TELEGRAM_BLUE;
    }

    public static void setCloudLiveTailAccent(Context context, String color) {
        if (context == null) return;
        String safe = ACCENT_NEON_PINK.equals(color) ? ACCENT_NEON_PINK : ACCENT_TELEGRAM_BLUE;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_CLOUD_LIVE_TAIL_ACCENT, safe).apply();
    }

    public static String getActiveEngine(Context context) {
        if (context == null) return DEFAULT_VOICE_ENGINE;
        String mirror = readMirrorEngine(context);
        if (ENGINE_TINYASR.equals(mirror) || ENGINE_GIGAAM.equals(mirror) || ENGINE_GOVORUN.equals(mirror)) {
            return mirror;
        }
        SharedPreferences p = prefs(context);
        String prefVal = p != null ? p.getString(PREF_VOICE_ENGINE, null) : null;
        String resolved = ENGINE_TINYASR.equals(prefVal)
                ? ENGINE_TINYASR
                : (ENGINE_GIGAAM.equals(prefVal)
                        ? ENGINE_GIGAAM
                        : (ENGINE_GOVORUN.equals(prefVal) ? ENGINE_GOVORUN : DEFAULT_VOICE_ENGINE));
        setActiveEngine(context, resolved);
        return resolved;
    }

    public static void setActiveEngine(Context context, String engine) {
        if (context == null) return;
        String safe = ENGINE_TINYASR.equals(engine)
                ? ENGINE_TINYASR
                : (ENGINE_GOVORUN.equals(engine) ? ENGINE_GOVORUN : ENGINE_GIGAAM);
        writeMirrorEngine(context, safe);
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit()
                    .putString(PREF_VOICE_ENGINE, safe)
                    .putBoolean(LEGACY_PREF_GOVORUN, ENGINE_GOVORUN.equals(safe) || ENGINE_GIGAAM.equals(safe) || ENGINE_TINYASR.equals(safe))
                    .apply();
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
            p.edit().putString(PREF_VOICE_MODE, safe).apply();
        }
    }

    public static Set<String> getEnabledEngines(Context context) {
        Set<String> def = new HashSet<String>(Arrays.asList(ENGINE_TINYASR, ENGINE_GIGAAM, ENGINE_GOVORUN, ENGINE_RAMBLER));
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
        ed.apply();
    }

    public static boolean isEngineEnabled(Context context, String engine) {
        return getEnabledEngines(context).contains(engine);
    }

    public static String getPostProcMode(Context context) {
        if (context == null) return POSTPROC_E2E;
        SharedPreferences p = prefs(context);
        return p == null ? POSTPROC_E2E : p.getString(PREF_POSTPROC_MODE, POSTPROC_E2E);
    }

    public static String getVoiceUiMode(Context context) {
        if (context == null) return UI_MODE_OVAL;
        SharedPreferences p = prefs(context);
        String v = p == null ? UI_MODE_OVAL : p.getString(PREF_VOICE_UI_MODE, UI_MODE_OVAL);
        if (UI_MODE_TOOLBAR.equals(v) || UI_MODE_FIELD.equals(v)) return v;
        return UI_MODE_OVAL;
    }

    public static boolean isLivePartialTextEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences p = prefs(context);
        if (p == null) return false;
        // 29.69: One-time migration to turn off legacy live preview cloud overlap (36664.mp4).
        if (!p.getBoolean(PREF_MIGRATED_2964_LIVE_CLOUD_OFF, false)) {
            p.edit()
                    .putBoolean(PREF_LIVE_PARTIAL_TEXT, false)
                    .putBoolean(PREF_MIGRATED_2964_LIVE_CLOUD_OFF, true)
                    .apply();
            return false;
        }
        return p.getBoolean(PREF_LIVE_PARTIAL_TEXT, false);
    }

    public static void setLivePartialTextEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit().putBoolean(PREF_LIVE_PARTIAL_TEXT, enabled).apply();
        }
    }

    public static void setVoiceUiMode(Context context, String mode) {
        if (context == null) return;
        String safe = (UI_MODE_TOOLBAR.equals(mode) || UI_MODE_FIELD.equals(mode)) ? mode : UI_MODE_OVAL;
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit().putString(PREF_VOICE_UI_MODE, safe).apply();
        }
    }

    public static void setPostProcMode(Context context, String mode) {
        if (context == null) return;
        String safe = (mode == null || mode.isEmpty()) ? POSTPROC_E2E : mode;
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit().putString(PREF_POSTPROC_MODE, safe).apply();
        }
    }

    // --- 0925-20 toggles & parameters ---

    public static boolean isVadNsEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_VAD_NS_ENABLED, true);
    }

    public static void setVadNsEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_VAD_NS_ENABLED, enabled).apply();
    }

    public static boolean isHeadsetLeEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_HEADSET_LE_ENABLED, true);
    }

    public static void setHeadsetLeEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_HEADSET_LE_ENABLED, enabled).apply();
    }

    public static String getAudioFocusMode(Context context) {
        if (context == null) return AUDIO_FOCUS_AUTO;
        SharedPreferences p = prefs(context);
        String v = p == null ? AUDIO_FOCUS_AUTO : p.getString(PREF_AUDIO_FOCUS_MODE, AUDIO_FOCUS_AUTO);
        if (AUDIO_FOCUS_NONE.equals(v) || AUDIO_FOCUS_PAUSE.equals(v) || AUDIO_FOCUS_DUCK.equals(v)) return v;
        return AUDIO_FOCUS_AUTO;
    }

    public static void setAudioFocusMode(Context context, String mode) {
        if (context == null) return;
        String safe = (AUDIO_FOCUS_NONE.equals(mode) || AUDIO_FOCUS_PAUSE.equals(mode) || AUDIO_FOCUS_DUCK.equals(mode))
                ? mode : AUDIO_FOCUS_AUTO;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_AUDIO_FOCUS_MODE, safe).apply();
    }

    public static String getGovorunPreviewMode(Context context) {
        if (context == null) return GOVORUN_PREVIEW_HYBRID;
        SharedPreferences p = prefs(context);
        String v = p == null ? GOVORUN_PREVIEW_HYBRID : p.getString(PREF_GOVORUN_PREVIEW_MODE, GOVORUN_PREVIEW_HYBRID);
        if (GOVORUN_PREVIEW_DIRECT.equals(v) || GOVORUN_PREVIEW_BUFFERED.equals(v)) return v;
        return GOVORUN_PREVIEW_HYBRID;
    }

    public static void setGovorunPreviewMode(Context context, String mode) {
        if (context == null) return;
        String safe = (GOVORUN_PREVIEW_DIRECT.equals(mode) || GOVORUN_PREVIEW_BUFFERED.equals(mode))
                ? mode : GOVORUN_PREVIEW_HYBRID;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_GOVORUN_PREVIEW_MODE, safe).apply();
    }

    public static String describeGovorunPreviewMode(String mode) {
        if (GOVORUN_PREVIEW_DIRECT.equals(mode)) return "Прямо в поле + чистая волна";
        if (GOVORUN_PREVIEW_BUFFERED.equals(mode)) return "Буфер Говоруна в облачке";
        return "Гибрид: превью TinyASR → финал Говоруна";
    }

    public static String getHoldEngine(Context context) {
        if (context == null) return HOLD_ENGINE_GIGAAM;
        SharedPreferences p = prefs(context);
        String v = p == null ? HOLD_ENGINE_GIGAAM : p.getString(PREF_HOLD_ENGINE, HOLD_ENGINE_GIGAAM);
        if (HOLD_ENGINE_GOVORUN.equals(v) || HOLD_ENGINE_HYBRID.equals(v)) return v;
        return HOLD_ENGINE_GIGAAM;
    }

    public static void setHoldEngine(Context context, String mode) {
        if (context == null) return;
        String safe = (HOLD_ENGINE_GOVORUN.equals(mode) || HOLD_ENGINE_HYBRID.equals(mode))
                ? mode : HOLD_ENGINE_GIGAAM;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_HOLD_ENGINE, safe).apply();
    }

    public static String describeHoldEngine(String mode) {
        if (HOLD_ENGINE_GOVORUN.equals(mode)) return "Говорун 2 (внешний сервис)";
        if (HOLD_ENGINE_HYBRID.equals(mode)) return "Гибрид: TinyASR → Говорун 2";
        return "GigaAM-v4 (офлайн, до 2 мин)";
    }

    public static String getUndoPosition(Context context) {
        if (context == null) return UNDO_POS_TB_PILL;
        SharedPreferences p = prefs(context);
        String v = p == null ? UNDO_POS_TB_PILL : p.getString(PREF_UNDO_POSITION, UNDO_POS_TB_PILL);
        if (UNDO_POS_TB_STRIP.equals(v) || UNDO_POS_TOP_FLOAT.equals(v)) return v;
        return UNDO_POS_TB_PILL;
    }

    public static void setUndoPosition(Context context, String pos) {
        if (context == null) return;
        String safe = (UNDO_POS_TB_STRIP.equals(pos) || UNDO_POS_TOP_FLOAT.equals(pos))
                ? pos : UNDO_POS_TB_PILL;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_UNDO_POSITION, safe).apply();
    }

    public static String describeUndoPosition(String pos) {
        if (UNDO_POS_TB_STRIP.equals(pos)) return "Тулбар (полоса до микрофона)";
        if (UNDO_POS_TOP_FLOAT.equals(pos)) return "Сверху (плавающая)";
        return "Тулбар (компактная капсула)";
    }

    public static String getUndoStyle(Context context) {
        if (context == null) return UNDO_STYLE_CLOUD;
        SharedPreferences p = prefs(context);
        String v = p == null ? UNDO_STYLE_CLOUD : p.getString(PREF_UNDO_STYLE, UNDO_STYLE_CLOUD);
        return UNDO_STYLE_BORDER.equals(v) ? UNDO_STYLE_BORDER : UNDO_STYLE_CLOUD;
    }

    public static void setUndoStyle(Context context, String style) {
        if (context == null) return;
        String safe = UNDO_STYLE_BORDER.equals(style) ? UNDO_STYLE_BORDER : UNDO_STYLE_CLOUD;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_UNDO_STYLE, safe).apply();
    }

    public static String describeUndoStyle(String style) {
        return UNDO_STYLE_BORDER.equals(style) ? "Чёткая капсула с контуром" : "Мягкое облачко (без контура)";
    }

    public static int getUndoFloatOffsetDp(Context context) {
        if (context == null) return 48;
        SharedPreferences p = prefs(context);
        int v = p == null ? 48 : p.getInt(PREF_UNDO_FLOAT_OFFSET_DP, 48);
        return Math.max(8, Math.min(96, v));
    }

    public static void setUndoFloatOffsetDp(Context context, int dpVal) {
        if (context == null) return;
        int safe = Math.max(8, Math.min(96, dpVal));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_UNDO_FLOAT_OFFSET_DP, safe).apply();
    }

    public static String describeAudioFocusMode(String mode) {
        if (AUDIO_FOCUS_AUTO.equals(mode)) return "Авто (умный)";
        if (AUDIO_FOCUS_NONE.equals(mode)) return "Не трогать";
        if (AUDIO_FOCUS_PAUSE.equals(mode)) return "На паузу";
        return "Приглушать";
    }

    public static boolean isBeepEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_BEEP_ENABLED, true);
    }

    public static void setBeepEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_BEEP_ENABLED, enabled).apply();
    }

    public static int getGigaAmThreads(Context context) {
        if (context == null) return 4;
        SharedPreferences p = prefs(context);
        int t = p == null ? 4 : p.getInt(PREF_GIGAAM_THREADS, 4);
        return (t == 6) ? 6 : 4;
    }

    public static void setGigaAmThreads(Context context, int threads) {
        if (context == null) return;
        int safe = (threads == 6) ? 6 : 4;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_GIGAAM_THREADS, safe).apply();
    }

    // --- 0925-29: GigaAM-v4 P0 upgrade settings ---

    public static String getGigaAmDecodingMethod(Context context) {
        if (context == null) return DECODE_MODIFIED_BEAM;
        SharedPreferences p = prefs(context);
        String v = p == null ? DECODE_MODIFIED_BEAM : p.getString(PREF_GIGAAM_DECODE_METHOD, DECODE_MODIFIED_BEAM);
        return DECODE_GREEDY.equals(v) ? DECODE_GREEDY : DECODE_MODIFIED_BEAM;
    }

    public static void setGigaAmDecodingMethod(Context context, String method) {
        if (context == null) return;
        String safe = DECODE_GREEDY.equals(method) ? DECODE_GREEDY : DECODE_MODIFIED_BEAM;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_GIGAAM_DECODE_METHOD, safe).apply();
    }

    public static String getGigaAmHotwords(Context context) {
        if (context == null) return DEFAULT_HOTWORDS;
        SharedPreferences p = prefs(context);
        if (p == null) return DEFAULT_HOTWORDS;
        return p.getString(PREF_GIGAAM_HOTWORDS, DEFAULT_HOTWORDS);
    }

    public static void setGigaAmHotwords(Context context, String hotwords) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_GIGAAM_HOTWORDS, hotwords == null ? "" : hotwords).apply();
    }

    public static String getGigaAmAudioSource(Context context) {
        if (context == null) return AUDIO_SOURCE_VOICE_REC;
        SharedPreferences p = prefs(context);
        String v = p == null ? AUDIO_SOURCE_VOICE_REC : p.getString(PREF_GIGAAM_AUDIO_SOURCE, AUDIO_SOURCE_VOICE_REC);
        return AUDIO_SOURCE_MIC.equals(v) ? AUDIO_SOURCE_MIC : AUDIO_SOURCE_VOICE_REC;
    }

    public static void setGigaAmAudioSource(Context context, String src) {
        if (context == null) return;
        String safe = AUDIO_SOURCE_MIC.equals(src) ? AUDIO_SOURCE_MIC : AUDIO_SOURCE_VOICE_REC;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_GIGAAM_AUDIO_SOURCE, safe).apply();
    }

    public static boolean isNoiseSuppressorEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_GIGAAM_NS_ENABLED, true);
    }

    public static void setNoiseSuppressorEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_GIGAAM_NS_ENABLED, enabled).apply();
    }

    public static boolean isPostFilterEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_POST_FILTER_ENABLED, true);
    }

    public static void setPostFilterEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_POST_FILTER_ENABLED, enabled).apply();
    }

    public static boolean isPostFilterForGovorunEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_POST_FILTER_GOVORUN_ENABLED, true);
    }

    public static void setPostFilterForGovorunEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_POST_FILTER_GOVORUN_ENABLED, enabled).apply();
    }

    public static boolean isAutoListsEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_AUTO_LISTS_ENABLED, true);
    }

    public static void setAutoListsEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_AUTO_LISTS_ENABLED, enabled).apply();
    }

    public static boolean isCapitalizeSentencesEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_CAPITALIZE_SENTENCES_ENABLED, true);
    }

    public static void setCapitalizeSentencesEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_CAPITALIZE_SENTENCES_ENABLED, enabled).apply();
    }

    public static String getCustomDict(Context context) {
        if (context == null) return com.akshaykadam.pixelboard.extension.govorun.ReikoTextCorrector.DEFAULT_CUSTOM_DICT;
        SharedPreferences p = prefs(context);
        if (p == null) return com.akshaykadam.pixelboard.extension.govorun.ReikoTextCorrector.DEFAULT_CUSTOM_DICT;
        String saved = p.getString(PREF_CUSTOM_DICT, com.akshaykadam.pixelboard.extension.govorun.ReikoTextCorrector.DEFAULT_CUSTOM_DICT);
        if (p.getInt(PREF_DICT_SCHEMA_VER, 0) < CURRENT_DICT_SCHEMA_VER) {
            String merged = mergeMissingDictRules(saved, com.akshaykadam.pixelboard.extension.govorun.ReikoTextCorrector.DEFAULT_CUSTOM_DICT);
            p.edit().putString(PREF_CUSTOM_DICT, merged)
                    .putBoolean(PREF_DICT_MIGRATED_2939, true)
                    .putInt(PREF_DICT_SCHEMA_VER, CURRENT_DICT_SCHEMA_VER)
                    .apply();
            return merged;
        }
        return saved;
    }

    public static void setCustomDict(Context context, String dict) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_CUSTOM_DICT, dict == null ? "" : dict).apply();
    }

    public static int getCloudSoftness(Context context) {
        if (context == null) return 45;
        SharedPreferences p = prefs(context);
        int v = p == null ? 45 : p.getInt(PREF_CLOUD_SOFTNESS, 45);
        return Math.max(30, Math.min(60, v));
    }

    public static void setCloudSoftness(Context context, int softness) {
        if (context == null) return;
        int safe = Math.max(30, Math.min(60, softness));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_SOFTNESS, safe).apply();
    }

    public static int getCloudViolet(Context context) {
        if (context == null) return 63;
        SharedPreferences p = prefs(context);
        int v = p == null ? 63 : p.getInt(PREF_CLOUD_VIOLET, 63);
        return Math.max(0, Math.min(100, v));
    }

    public static void setCloudViolet(Context context, int pct) {
        if (context == null) return;
        int safe = Math.max(0, Math.min(100, pct));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_VIOLET, safe).apply();
    }

    public static int getCloudOpacity(Context context) {
        if (context == null) return 80;
        SharedPreferences p = prefs(context);
        int v = p == null ? 80 : p.getInt(PREF_CLOUD_OPACITY, 80);
        return Math.max(10, Math.min(96, v));
    }

    public static void setCloudOpacity(Context context, int pct) {
        if (context == null) return;
        int safe = Math.max(10, Math.min(96, pct));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_OPACITY, safe).apply();
    }

    public static int getCloudWidthPct(Context context) {
        if (context == null) return 94;
        SharedPreferences p = prefs(context);
        int v = p == null ? 94 : p.getInt(PREF_CLOUD_WIDTH_PCT, 94);
        return Math.max(65, Math.min(96, v));
    }

    public static void setCloudWidthPct(Context context, int pct) {
        if (context == null) return;
        int safe = Math.max(65, Math.min(96, pct));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_WIDTH_PCT, safe).apply();
    }

    public static int getCloudTopPct(Context context) {
        if (context == null) return 14;
        SharedPreferences p = prefs(context);
        int v = p == null ? 14 : p.getInt(PREF_CLOUD_TOP_PCT, 14);
        return Math.max(0, Math.min(40, v));
    }

    public static void setCloudTopPct(Context context, int pct) {
        if (context == null) return;
        int safe = Math.max(0, Math.min(40, pct));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_TOP_PCT, safe).apply();
    }

    public static String getCloudAnimMode(Context context) {
        if (context == null) return CLOUD_ANIM_TELEPROMPTER;
        SharedPreferences p = prefs(context);
        String v = p == null ? CLOUD_ANIM_TELEPROMPTER : p.getString(PREF_CLOUD_ANIM_MODE, CLOUD_ANIM_TELEPROMPTER);
        return CLOUD_ANIM_MIST.equals(v) ? CLOUD_ANIM_MIST : CLOUD_ANIM_TELEPROMPTER;
    }

    public static boolean isCloudTwoLineMode(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        String v = p == null ? CLOUD_LINE_TWO : p.getString(PREF_CLOUD_LINE_MODE, CLOUD_LINE_TWO);
        return CLOUD_LINE_TWO.equals(v);
    }

    public static void setCloudTwoLineMode(Context context, boolean twoLine) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_CLOUD_LINE_MODE, twoLine ? CLOUD_LINE_TWO : CLOUD_LINE_ONE).apply();
    }

    public static boolean isAutoCopyMissedToClipboard(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_AUTO_COPY_MISSED_TO_CLIPBOARD, true);
    }

    public static void setAutoCopyMissedToClipboard(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_AUTO_COPY_MISSED_TO_CLIPBOARD, enabled)
                .putString(PREF_CLIPBOARD_BACKUP_MODE, enabled ? CLIP_BACKUP_FAILED_ONLY : CLIP_BACKUP_DRAFTS_ONLY).apply();
    }

    public static String getClipboardBackupMode(Context context) {
        if (context == null) return CLIP_BACKUP_FAILED_ONLY;
        SharedPreferences p = prefs(context);
        if (p == null) return CLIP_BACKUP_FAILED_ONLY;
        if (!p.contains(PREF_CLIPBOARD_BACKUP_MODE)) {
            return p.getBoolean(PREF_AUTO_COPY_MISSED_TO_CLIPBOARD, true)
                    ? CLIP_BACKUP_FAILED_ONLY : CLIP_BACKUP_DRAFTS_ONLY;
        }
        String v = p.getString(PREF_CLIPBOARD_BACKUP_MODE, CLIP_BACKUP_FAILED_ONLY);
        if (CLIP_BACKUP_ALWAYS_ON_HIDE.equals(v) || CLIP_BACKUP_DRAFTS_ONLY.equals(v)) return v;
        return CLIP_BACKUP_FAILED_ONLY;
    }

    public static void setClipboardBackupMode(Context context, String mode) {
        if (context == null) return;
        String safe = (CLIP_BACKUP_ALWAYS_ON_HIDE.equals(mode) || CLIP_BACKUP_DRAFTS_ONLY.equals(mode))
                ? mode : CLIP_BACKUP_FAILED_ONLY;
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit().putString(PREF_CLIPBOARD_BACKUP_MODE, safe)
                    .putBoolean(PREF_AUTO_COPY_MISSED_TO_CLIPBOARD, !CLIP_BACKUP_DRAFTS_ONLY.equals(safe))
                    .apply();
        }
    }

    public static String getFluidPillMode(Context context) {
        if (context == null) return FLUID_PILL_TIMER;
        SharedPreferences p = prefs(context);
        String v = p == null ? FLUID_PILL_TIMER : p.getString(PREF_FLUID_PILL_MODE, FLUID_PILL_TIMER);
        return FLUID_PILL_WORDS_MODEL.equals(v) ? FLUID_PILL_WORDS_MODEL : FLUID_PILL_TIMER;
    }

    public static void setFluidPillMode(Context context, String mode) {
        if (context == null) return;
        String safe = FLUID_PILL_WORDS_MODEL.equals(mode) ? FLUID_PILL_WORDS_MODEL : FLUID_PILL_TIMER;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_FLUID_PILL_MODE, safe).apply();
    }

    public static String describeFluidPillMode(String mode) {
        return FLUID_PILL_WORDS_MODEL.equals(mode) ? "Слова и модель" : "Таймер записи";
    }

    public static boolean isHoldSmartVibrateWarnEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_HOLD_SMART_VIBRATE_WARN, true);
    }

    public static void setHoldSmartVibrateWarnEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_HOLD_SMART_VIBRATE_WARN, enabled).apply();
    }

    public static void setCloudAnimMode(Context context, String mode) {
        if (context == null) return;
        String safe = CLOUD_ANIM_MIST.equals(mode) ? CLOUD_ANIM_MIST : CLOUD_ANIM_TELEPROMPTER;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_CLOUD_ANIM_MODE, safe).apply();
    }

    public static String getCloudStyle(Context context) {
        if (context == null) return CLOUD_STYLE_GLASS_PILL;
        SharedPreferences p = prefs(context);
        String v = p == null ? CLOUD_STYLE_GLASS_PILL : p.getString(PREF_CLOUD_STYLE, CLOUD_STYLE_GLASS_PILL);
        if (CLOUD_STYLE_FROSTED_BAR.equals(v)) return CLOUD_STYLE_FROSTED_BAR;
        if (CLOUD_STYLE_NEON_PILL.equals(v)) return CLOUD_STYLE_NEON_PILL;
        return CLOUD_STYLE_GLASS_PILL;
    }

    public static void setCloudStyle(Context context, String style) {
        if (context == null) return;
        String safe = CLOUD_STYLE_GLASS_PILL;
        if (CLOUD_STYLE_FROSTED_BAR.equals(style)) safe = CLOUD_STYLE_FROSTED_BAR;
        else if (CLOUD_STYLE_NEON_PILL.equals(style)) safe = CLOUD_STYLE_NEON_PILL;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_CLOUD_STYLE, safe).apply();
    }

    public static String describeCloudStyle(String style) {
        if (CLOUD_STYLE_FROSTED_BAR.equals(style)) return "Плашка";
        if (CLOUD_STYLE_NEON_PILL.equals(style)) return "Неон";
        return "Капсула";
    }

    public static String getSettingsLayout(Context context) {
        if (context == null) return LAYOUT_TABS;
        SharedPreferences p = prefs(context);
        String v = p == null ? LAYOUT_TABS : p.getString(PREF_SETTINGS_LAYOUT, LAYOUT_TABS);
        if (LAYOUT_HUB.equals(v)) return LAYOUT_HUB;
        if (LAYOUT_ACCORDION.equals(v)) return LAYOUT_ACCORDION;
        return LAYOUT_TABS;
    }

    public static void setSettingsLayout(Context context, String layout) {
        if (context == null) return;
        String safe = LAYOUT_TABS;
        if (LAYOUT_HUB.equals(layout)) safe = LAYOUT_HUB;
        else if (LAYOUT_ACCORDION.equals(layout)) safe = LAYOUT_ACCORDION;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_SETTINGS_LAYOUT, safe).apply();
    }

    public static String describeSettingsLayout(String layout) {
        if (LAYOUT_HUB.equals(layout)) return "Хаб 2×2";
        if (LAYOUT_ACCORDION.equals(layout)) return "Аккордеон";
        return "Табы";
    }

    public static String getSettingsTab(Context context) {
        if (context == null) return "general";
        SharedPreferences p = prefs(context);
        String v = p == null ? "general" : p.getString(PREF_SETTINGS_TAB, "general");
        if ("audio".equals(v) || "sv".equals(v)) return "voice";
        if ("cloud".equals(v)) return "appearance";
        if ("system".equals(v)) return "logs";
        if ("trackpad".equals(v)) return "general";
        return v == null || v.isEmpty() ? "general" : v;
    }

    public static void setSettingsTab(Context context, String tab) {
        if (context == null) return;
        String safe = (tab == null || tab.isEmpty()) ? "voice" : tab;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_SETTINGS_TAB, safe).apply();
    }

    public static String getAccordionOpenSection(Context context) {
        if (context == null) return "cloud";
        SharedPreferences p = prefs(context);
        return p == null ? "cloud" : p.getString("pref_reiko_accordion_open", "cloud");
    }

    public static void setAccordionOpenSection(Context context, String key) {
        if (context == null) return;
        String safe = (key == null || key.isEmpty()) ? "none" : key;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString("pref_reiko_accordion_open", safe).apply();
    }

    public static int getCloudWaveScale(Context context) {
        if (context == null) return 144;
        SharedPreferences p = prefs(context);
        int v = p == null ? 144 : p.getInt(PREF_CLOUD_WAVE_SCALE, 144);
        return Math.max(60, Math.min(180, v));
    }

    public static void setCloudWaveScale(Context context, int pct) {
        if (context == null) return;
        int safe = Math.max(60, Math.min(180, pct));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_WAVE_SCALE, safe).apply();
    }

    public static int getCloudTextSp(Context context) {
        if (context == null) return 18;
        SharedPreferences p = prefs(context);
        int v = p == null ? 18 : p.getInt(PREF_CLOUD_TEXT_SP, 18);
        return Math.max(11, Math.min(20, v));
    }

    public static void setCloudTextSp(Context context, int sp) {
        if (context == null) return;
        int safe = Math.max(11, Math.min(20, sp));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_TEXT_SP, safe).apply();
    }

    public static int getCloudOrganic(Context context) {
        if (context == null) return 100;
        SharedPreferences p = prefs(context);
        int v = p == null ? 100 : p.getInt(PREF_CLOUD_ORGANIC, 100);
        return Math.max(0, Math.min(100, v));
    }

    public static void setCloudOrganic(Context context, int pct) {
        if (context == null) return;
        int safe = Math.max(0, Math.min(100, pct));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_ORGANIC, safe).apply();
    }

    public static int getCloudLensBlur(Context context) {
        if (context == null) return 8;
        SharedPreferences p = prefs(context);
        int v = p == null ? 8 : p.getInt(PREF_CLOUD_LENS_BLUR, 8);
        return Math.max(0, Math.min(22, v));
    }

    public static void setCloudLensBlur(Context context, int px) {
        if (context == null) return;
        int safe = Math.max(0, Math.min(22, px));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_LENS_BLUR, safe).apply();
    }

    public static boolean isSpeakerVerifyEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences p = prefs(context);
        return p != null && p.getBoolean(PREF_SV_ENABLED, false);
    }

    public static void setSpeakerVerifyEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_SV_ENABLED, enabled).apply();
    }

    public static float getSpeakerVerifyThreshold(Context context) {
        if (context == null) return SV_THRESHOLD_DEFAULT;
        SharedPreferences p = prefs(context);
        float v = p == null ? SV_THRESHOLD_DEFAULT : p.getFloat(PREF_SV_THRESHOLD, SV_THRESHOLD_DEFAULT);
        return Math.max(0.30f, Math.min(0.80f, v));
    }

    public static void setSpeakerVerifyThreshold(Context context, float threshold) {
        if (context == null) return;
        float safe = Math.max(0.30f, Math.min(0.80f, threshold));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putFloat(PREF_SV_THRESHOLD, safe).apply();
    }

    public static String describeSpeakerThreshold(float t) {
        if (t <= 0.43f) return "Мягкий (" + String.format(java.util.Locale.US, "%.2f", t) + ")";
        if (t >= 0.60f) return "Строгий (" + String.format(java.util.Locale.US, "%.2f", t) + ")";
        return "Средний (" + String.format(java.util.Locale.US, "%.2f", t) + ")";
    }

    public static float getMicGainDb(Context context) {
        if (context == null) return MIC_GAIN_DB_DEFAULT;
        SharedPreferences p = prefs(context);
        float v = p == null ? MIC_GAIN_DB_DEFAULT : p.getFloat(PREF_MIC_GAIN_DB, MIC_GAIN_DB_DEFAULT);
        return Math.max(0.0f, Math.min(24.0f, v));
    }

    public static void setMicGainDb(Context context, float gainDb) {
        if (context == null) return;
        float safe = Math.max(0.0f, Math.min(24.0f, gainDb));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putFloat(PREF_MIC_GAIN_DB, safe).apply();
    }

    public static String getMicCalibrationSummary(Context context) {
        if (context == null) return "по умолчанию (+12 дБ)";
        SharedPreferences p = prefs(context);
        String v = p == null ? null : p.getString(PREF_MIC_CALIB_SUMMARY, null);
        if (v == null || v.trim().isEmpty()) {
            return String.format(java.util.Locale.US, "по умолчанию (+%.0f дБ)", getMicGainDb(context));
        }
        return v;
    }

    public static void setMicCalibrationSummary(Context context, String summary) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_MIC_CALIB_SUMMARY, summary == null ? "" : summary).apply();
    }

    public static float getVadThreshold(Context context) {
        if (context == null) return VAD_THRESHOLD_DEFAULT;
        SharedPreferences p = prefs(context);
        float v = p == null ? VAD_THRESHOLD_DEFAULT : p.getFloat(PREF_VAD_THRESHOLD, VAD_THRESHOLD_DEFAULT);
        if (p != null && !p.getBoolean("pref_reiko_vad_soft_2946", false)) {
            if (v >= 0.28f) {
                v = 0.20f;
                p.edit().putFloat(PREF_VAD_THRESHOLD, v).putBoolean("pref_reiko_vad_soft_2946", true).apply();
            } else {
                p.edit().putBoolean("pref_reiko_vad_soft_2946", true).apply();
            }
        }
        return Math.max(0.14f, Math.min(0.65f, v));
    }

    public static void setVadThreshold(Context context, float threshold) {
        if (context == null) return;
        float safe = Math.max(0.14f, Math.min(0.65f, threshold));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putFloat(PREF_VAD_THRESHOLD, safe).apply();
    }

    public static float getVadMinSilenceSec(Context context) {
        if (context == null) return VAD_MIN_SILENCE_DEFAULT;
        SharedPreferences p = prefs(context);
        if (p != null && !p.getBoolean(PREF_VAD_V21_CTX_MIGRATED, false)) {
            // 29.22: Auto-upgrade legacy aggressive pause cutoffs (< 0.75s) to 0.85s for fuller GigaAM-v4 context.
            float cur = p.getFloat(PREF_VAD_MIN_SILENCE_S, VAD_MIN_SILENCE_DEFAULT);
            if (cur < 0.75f) {
                p.edit().putFloat(PREF_VAD_MIN_SILENCE_S, VAD_MIN_SILENCE_DEFAULT)
                        .putBoolean(PREF_VAD_V21_CTX_MIGRATED, true).apply();
                return VAD_MIN_SILENCE_DEFAULT;
            }
            p.edit().putBoolean(PREF_VAD_V21_CTX_MIGRATED, true).apply();
        }
        float v = p == null ? VAD_MIN_SILENCE_DEFAULT : p.getFloat(PREF_VAD_MIN_SILENCE_S, VAD_MIN_SILENCE_DEFAULT);
        return Math.max(0.35f, Math.min(2.00f, v));
    }

    public static void setVadMinSilenceSec(Context context, float sec) {
        if (context == null) return;
        float safe = Math.max(0.35f, Math.min(2.00f, sec));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putFloat(PREF_VAD_MIN_SILENCE_S, safe).putBoolean(PREF_VAD_V21_CTX_MIGRATED, true).apply();
    }

    public static boolean isLocalLlmEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences p = prefs(context);
        if (p == null) return false;
        // 29.34: One-time safety disable of heavy local LLM (prevents 3.1 GB RAM spike with GigaAM-v4)
        if (!p.getBoolean("pref_llm_auto_disabled_2934", false)) {
            p.edit()
                    .putBoolean(PREF_LOCAL_LLM_ENABLED, false)
                    .putBoolean("pref_llm_auto_disabled_2934", true)
                    .apply();
            return false;
        }
        return p.getBoolean(PREF_LOCAL_LLM_ENABLED, false);
    }

    public static void setLocalLlmEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit()
                .putBoolean(PREF_LOCAL_LLM_ENABLED, enabled)
                .putBoolean("pref_llm_auto_disabled_2934", true)
                .apply();
    }

    // === 29.52: Local LLM Vulkan GPU / CPU backend & crash guard ===
    public static final String PREF_LOCAL_LLM_BACKEND = "pref_reiko_local_llm_backend";
    public static final String LLM_BACKEND_VULKAN = "vulkan";
    public static final String LLM_BACKEND_CPU = "cpu";
    private static final String PREF_LLM_GPU_INIT_GUARD = "pref_reiko_llm_gpu_init_guard";
    private static final String PREF_LLM_GPU_BLACKLISTED = "pref_reiko_llm_gpu_blacklisted";

    public static String getLocalLlmBackend(Context context) {
        if (context == null) return LLM_BACKEND_VULKAN;
        SharedPreferences p = prefs(context);
        String v = p == null ? LLM_BACKEND_VULKAN : p.getString(PREF_LOCAL_LLM_BACKEND, LLM_BACKEND_VULKAN);
        return LLM_BACKEND_CPU.equals(v) ? LLM_BACKEND_CPU : LLM_BACKEND_VULKAN;
    }

    public static void setLocalLlmBackend(Context context, String backend) {
        if (context == null) return;
        String safe = LLM_BACKEND_CPU.equals(backend) ? LLM_BACKEND_CPU : LLM_BACKEND_VULKAN;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_LOCAL_LLM_BACKEND, safe).apply();
    }

    public static boolean isLocalLlmVulkanPreferred(Context context) {
        return LLM_BACKEND_VULKAN.equals(getLocalLlmBackend(context));
    }

    public static boolean isLlmGpuInitGuardSet(Context context) {
        if (context == null) return false;
        SharedPreferences p = prefs(context);
        return p != null && p.getBoolean(PREF_LLM_GPU_INIT_GUARD, false);
    }

    public static void setLlmGpuInitGuard(Context context, boolean inProgress) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_LLM_GPU_INIT_GUARD, inProgress).commit();
    }

    public static boolean isLlmGpuBlacklisted(Context context) {
        if (context == null) return false;
        SharedPreferences p = prefs(context);
        return p != null && p.getBoolean(PREF_LLM_GPU_BLACKLISTED, false);
    }

    public static void setLlmGpuBlacklisted(Context context, boolean blacklisted) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_LLM_GPU_BLACKLISTED, blacklisted).apply();
    }

    public static String getLocalLlmModel(Context context) {
        if (context == null) return "qwen35_08b_unimerge";
        SharedPreferences p = prefs(context);
        String v = p == null ? "qwen35_08b_unimerge" : p.getString(PREF_LOCAL_LLM_MODEL, "qwen35_08b_unimerge");
        return (v == null || v.trim().isEmpty()) ? "qwen35_08b_unimerge" : v;
    }

    public static void setLocalLlmModel(Context context, String modelId) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_LOCAL_LLM_MODEL, modelId == null ? "qwen35_08b_unimerge" : modelId).apply();
    }

    public static String getLocalLlmEndpoint(Context context) {
        if (context == null) return "";
        SharedPreferences p = prefs(context);
        String v = p == null ? "" : p.getString(PREF_LOCAL_LLM_ENDPOINT, "");
        return v == null ? "" : v.trim();
    }

    public static void setLocalLlmEndpoint(Context context, String url) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_LOCAL_LLM_ENDPOINT, url == null ? "" : url.trim()).apply();
    }

    public static boolean isLlmAutoSelfCorrectEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences p = prefs(context);
        return p != null && p.getBoolean(PREF_LLM_AUTO_SELF_CORRECT, false);
    }

    public static void setLlmAutoSelfCorrectEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_LLM_AUTO_SELF_CORRECT, enabled).apply();
    }

    // === 29.17: Govorun-parity & punctuation/RAM/overlay prefs ===
    public static final String PREF_PUNCT_MODE = "reiko_punct_mode";
    public static final String PUNCT_STANDARD = "standard";
    public static final String PUNCT_NO_PERIODS = "no_periods";

    public static final String PREF_MODEL_IDLE_UNLOAD_MIN = "reiko_model_idle_unload_min";
    public static final String PREF_KEEP_LAST_VOICE_IN_RAM = "reiko_keep_last_voice_in_ram";
    public static final String PREF_VOICE_TEXT_MARK_MODE = "reiko_voice_text_mark_mode";
    public static final String VOICE_MARK_NONE = "none";
    public static final String VOICE_MARK_SHORT = "short";
    public static final String VOICE_MARK_DETAILED = "detailed";

    public static final String PREF_KEEP_SCREEN_ON_DICTATION = "reiko_keep_screen_on_dictation";
    public static final String PREF_DICTATION_VIBRATION = "reiko_dictation_vibration";
    public static final String PREF_CLOUD_ACCENT_COLOR = "reiko_cloud_accent_color";
    public static final int DEFAULT_CLOUD_ACCENT_COLOR = 0xFF9B72CB;

    public static final String PREF_LLM_DEFAULT_STYLE = "reiko_llm_default_style";
    public static final String LLM_STYLE_COHERENT = "coherent";
    public static final String LLM_STYLE_LIGHT = "light";
    public static final String LLM_STYLE_SHORTER = "shorter";

    public static final String PREF_LLM_AUTO_IMPROVE = "reiko_llm_auto_improve";
    public static final String PREF_LLM_HOLD_BEHAVIOR = "reiko_llm_hold_behavior";
    public static final String HOLD_BEHAVIOR_AI = "ai_improve";
    public static final String HOLD_BEHAVIOR_DICTATE = "dictate_only";
    // === 29.18: Selection AI UI mode (toolbar overlay vs draggable bird-style button) ===
    public static final String PREF_AI_SELECTION_UI_MODE = "reiko_ai_selection_ui_mode";
    public static final String AI_SEL_UI_VERTICAL_RAIL = "vertical_rail";
    public static final String AI_SEL_UI_TOOLBAR = "toolbar";
    public static final String AI_SEL_UI_BIRD = "bird";
    public static final String PREF_AI_RAIL_MIGRATED_2967 = "reiko_ai_rail_migrated_2967";
    public static final String PREF_AI_RAIL_LOCKED = "reiko_ai_rail_locked";
    public static final String PREF_AI_RAIL_POS_Y_PCT = "reiko_ai_rail_pos_y_pct";
    public static final String PREF_AI_RAIL_POS_X_PCT = "reiko_ai_rail_pos_x_pct";
    private static final String PREF_AI_RAIL_UNLOCKED_2969 = "reiko_ai_rail_unlocked_2969";
    public static final String PREF_AI_BIRD_LOCKED = "reiko_ai_bird_locked";
    public static final String PREF_AI_BIRD_POS_X_PCT = "reiko_ai_bird_pos_x_pct";
    public static final String PREF_AI_BIRD_POS_Y_PCT = "reiko_ai_bird_pos_y_pct";

    public static String getPunctMode(Context context) {
        if (context == null) return PUNCT_STANDARD;
        SharedPreferences p = prefs(context);
        String v = p == null ? PUNCT_STANDARD : p.getString(PREF_PUNCT_MODE, PUNCT_STANDARD);
        return PUNCT_NO_PERIODS.equals(v) ? PUNCT_NO_PERIODS : PUNCT_STANDARD;
    }

    public static void setPunctMode(Context context, String mode) {
        if (context == null) return;
        String safe = PUNCT_NO_PERIODS.equals(mode) ? PUNCT_NO_PERIODS : PUNCT_STANDARD;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_PUNCT_MODE, safe).apply();
    }

    public static boolean isNoPeriodsPunctMode(Context context) {
        return PUNCT_NO_PERIODS.equals(getPunctMode(context));
    }

    public static int getModelIdleUnloadMin(Context context) {
        // 29.33: Default idle unload reduced from 25 to 5 min (safer vs Android LMK; shared by GigaAM-v4 & local LLM)
        if (context == null) return 5;
        SharedPreferences p = prefs(context);
        int v = p == null ? 5 : p.getInt(PREF_MODEL_IDLE_UNLOAD_MIN, 5);
        if (v < 0) return 0;
        if (v > 60) return 60;
        return v;
    }

    public static void setModelIdleUnloadMin(Context context, int minutes) {
        if (context == null) return;
        int safe = Math.max(0, Math.min(60, minutes));
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_MODEL_IDLE_UNLOAD_MIN, safe).apply();
    }

    public static String describeModelIdleUnload(int minutes) {
        if (minutes <= 0) return "Никогда";
        return minutes + " мин";
    }

    public static boolean isKeepLastVoiceInRam(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_KEEP_LAST_VOICE_IN_RAM, true);
    }

    public static void setKeepLastVoiceInRam(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_KEEP_LAST_VOICE_IN_RAM, enabled).apply();
    }

    public static String getVoiceTextMarkMode(Context context) {
        if (context == null) return VOICE_MARK_NONE;
        SharedPreferences p = prefs(context);
        String v = p == null ? VOICE_MARK_NONE : p.getString(PREF_VOICE_TEXT_MARK_MODE, VOICE_MARK_NONE);
        if (VOICE_MARK_SHORT.equals(v) || VOICE_MARK_DETAILED.equals(v)) return v;
        return VOICE_MARK_NONE;
    }

    public static void setVoiceTextMarkMode(Context context, String mode) {
        if (context == null) return;
        String safe = (VOICE_MARK_SHORT.equals(mode) || VOICE_MARK_DETAILED.equals(mode)) ? mode : VOICE_MARK_NONE;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_VOICE_TEXT_MARK_MODE, safe).apply();
    }

    public static String describeVoiceTextMarkMode(String mode) {
        if (VOICE_MARK_SHORT.equals(mode)) return "Краткий (🎙 в начале)";
        if (VOICE_MARK_DETAILED.equals(mode)) return "Подробный (строка в конце)";
        return "Не помечать";
    }

    public static boolean isKeepScreenOnDictation(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_KEEP_SCREEN_ON_DICTATION, true);
    }

    public static void setKeepScreenOnDictation(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_KEEP_SCREEN_ON_DICTATION, enabled).apply();
    }

    public static boolean isDictationVibrationEnabled(Context context) {
        if (context == null) return true;
        SharedPreferences p = prefs(context);
        return p == null || p.getBoolean(PREF_DICTATION_VIBRATION, true);
    }

    public static void setDictationVibrationEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_DICTATION_VIBRATION, enabled).apply();
    }

    public static int getCloudAccentColor(Context context) {
        if (context == null) return DEFAULT_CLOUD_ACCENT_COLOR;
        SharedPreferences p = prefs(context);
        return p == null ? DEFAULT_CLOUD_ACCENT_COLOR : p.getInt(PREF_CLOUD_ACCENT_COLOR, DEFAULT_CLOUD_ACCENT_COLOR);
    }

    public static void setCloudAccentColor(Context context, int argb) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_ACCENT_COLOR, argb).apply();
    }

    public static String getLlmDefaultStyle(Context context) {
        if (context == null) return LLM_STYLE_COHERENT;
        SharedPreferences p = prefs(context);
        String v = p == null ? LLM_STYLE_COHERENT : p.getString(PREF_LLM_DEFAULT_STYLE, LLM_STYLE_COHERENT);
        if (LLM_STYLE_LIGHT.equals(v) || LLM_STYLE_SHORTER.equals(v)) return v;
        return LLM_STYLE_COHERENT;
    }

    public static void setLlmDefaultStyle(Context context, String style) {
        if (context == null) return;
        String safe = (LLM_STYLE_LIGHT.equals(style) || LLM_STYLE_SHORTER.equals(style)) ? style : LLM_STYLE_COHERENT;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_LLM_DEFAULT_STYLE, safe).apply();
    }

    public static String describeLlmDefaultStyle(String style) {
        if (LLM_STYLE_LIGHT.equals(style)) return "Лёгкая правка";
        if (LLM_STYLE_SHORTER.equals(style)) return "Короче";
        return "Связно";
    }

    public static boolean isLlmAutoImproveEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences p = prefs(context);
        return p != null && p.getBoolean(PREF_LLM_AUTO_IMPROVE, false);
    }

    public static void setLlmAutoImproveEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_LLM_AUTO_IMPROVE, enabled).apply();
    }

    public static String getLlmHoldBehavior(Context context) {
        if (context == null) return HOLD_BEHAVIOR_AI;
        SharedPreferences p = prefs(context);
        String v = p == null ? HOLD_BEHAVIOR_AI : p.getString(PREF_LLM_HOLD_BEHAVIOR, HOLD_BEHAVIOR_AI);
        return HOLD_BEHAVIOR_DICTATE.equals(v) ? HOLD_BEHAVIOR_DICTATE : HOLD_BEHAVIOR_AI;
    }

    public static void setLlmHoldBehavior(Context context, String behavior) {
        if (context == null) return;
        String safe = HOLD_BEHAVIOR_DICTATE.equals(behavior) ? HOLD_BEHAVIOR_DICTATE : HOLD_BEHAVIOR_AI;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_LLM_HOLD_BEHAVIOR, safe).apply();
    }

    public static String getAiSelectionUiMode(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p != null && !p.getBoolean(PREF_AI_RAIL_MIGRATED_2967, false)) {
            p.edit()
                    .putBoolean(PREF_AI_RAIL_MIGRATED_2967, true)
                    .putString(PREF_AI_SELECTION_UI_MODE, AI_SEL_UI_VERTICAL_RAIL)
                    .apply();
            return AI_SEL_UI_VERTICAL_RAIL;
        }
        String v = p == null ? AI_SEL_UI_VERTICAL_RAIL : p.getString(PREF_AI_SELECTION_UI_MODE, AI_SEL_UI_VERTICAL_RAIL);
        if (AI_SEL_UI_BIRD.equals(v)) return AI_SEL_UI_BIRD;
        if (AI_SEL_UI_TOOLBAR.equals(v)) return AI_SEL_UI_TOOLBAR;
        return AI_SEL_UI_VERTICAL_RAIL;
    }

    public static void setAiSelectionUiMode(Context ctx, String mode) {
        SharedPreferences p = prefs(ctx);
        String safe;
        if (AI_SEL_UI_BIRD.equals(mode)) safe = AI_SEL_UI_BIRD;
        else if (AI_SEL_UI_TOOLBAR.equals(mode)) safe = AI_SEL_UI_TOOLBAR;
        else safe = AI_SEL_UI_VERTICAL_RAIL;
        if (p != null) p.edit()
                .putBoolean(PREF_AI_RAIL_MIGRATED_2967, true)
                .putString(PREF_AI_SELECTION_UI_MODE, safe)
                .apply();
    }

    public static String describeAiSelectionUiMode(String mode) {
        if (AI_SEL_UI_BIRD.equals(mode)) return "Кнопка «как птичка»";
        if (AI_SEL_UI_TOOLBAR.equals(mode)) return "Оверлей на тулбаре";
        return "Вертикальная капсула справа";
    }

    public static boolean isAiRailLocked(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p == null) return false;
        if (!p.getBoolean(PREF_AI_RAIL_UNLOCKED_2969, false)) {
            p.edit().putBoolean(PREF_AI_RAIL_LOCKED, false).putBoolean(PREF_AI_RAIL_UNLOCKED_2969, true).apply();
            return false;
        }
        return p.getBoolean(PREF_AI_RAIL_LOCKED, false);
    }

    public static float getAiRailPosXPct(Context ctx) {
        SharedPreferences p = prefs(ctx);
        float v = p == null ? -1f : p.getFloat(PREF_AI_RAIL_POS_X_PCT, -1f);
        if (v < 0f) return -1f;
        return Math.max(0.02f, Math.min(0.95f, v));
    }

    public static void setAiRailPosXPct(Context ctx, float xPct) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putFloat(PREF_AI_RAIL_POS_X_PCT, Math.max(0.02f, Math.min(0.95f, xPct))).apply();
    }

    public static void setAiRailLocked(Context ctx, boolean locked) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(PREF_AI_RAIL_LOCKED, locked).apply();
    }

    public static float getAiRailPosYPct(Context ctx) {
        SharedPreferences p = prefs(ctx);
        float v = p == null ? 0.44f : p.getFloat(PREF_AI_RAIL_POS_Y_PCT, 0.44f);
        return Math.max(0.16f, Math.min(0.85f, v));
    }

    public static void setAiRailPosYPct(Context ctx, float yPct) {
        SharedPreferences p = prefs(ctx);
        float clamped = Math.max(0.16f, Math.min(0.85f, yPct));
        if (p != null) p.edit().putFloat(PREF_AI_RAIL_POS_Y_PCT, clamped).apply();
    }

    public static void resetAiRailPosition(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit()
                .putFloat(PREF_AI_RAIL_POS_Y_PCT, 0.44f)
                .putFloat(PREF_AI_RAIL_POS_X_PCT, -1f)
                .putBoolean(PREF_AI_RAIL_LOCKED, false)
                .apply();
    }

    public static boolean isAiBirdLocked(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p != null && p.getBoolean(PREF_AI_BIRD_LOCKED, false);
    }

    public static void setAiBirdLocked(Context ctx, boolean locked) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putBoolean(PREF_AI_BIRD_LOCKED, locked).apply();
    }

    public static float getAiBirdPosXPct(Context ctx) {
        SharedPreferences p = prefs(ctx);
        float v = p == null ? 0.78f : p.getFloat(PREF_AI_BIRD_POS_X_PCT, 0.78f);
        return Math.max(0.08f, Math.min(0.92f, v));
    }

    public static float getAiBirdPosYPct(Context ctx) {
        SharedPreferences p = prefs(ctx);
        float v = p == null ? 0.54f : p.getFloat(PREF_AI_BIRD_POS_Y_PCT, 0.54f);
        return Math.max(0.16f, Math.min(0.62f, v));
    }

    public static void setAiBirdPosPct(Context ctx, float xPct, float yPct) {
        SharedPreferences p = prefs(ctx);
        if (p != null) {
            p.edit()
                    .putFloat(PREF_AI_BIRD_POS_X_PCT, Math.max(0.08f, Math.min(0.92f, xPct)))
                    .putFloat(PREF_AI_BIRD_POS_Y_PCT, Math.max(0.16f, Math.min(0.62f, yPct)))
                    .apply();
        }
    }

    public static void resetAiBirdPosition(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p != null) {
            p.edit()
                    .putFloat(PREF_AI_BIRD_POS_X_PCT, 0.78f)
                    .putFloat(PREF_AI_BIRD_POS_Y_PCT, 0.54f)
                    .putBoolean(PREF_AI_BIRD_LOCKED, false)
                    .apply();
        }
    }

    // --- 29.27: Roller lines (3 / 4) & Smart 2-Pass (TinyASR -> GigaAM-v4) ---

    public static int getCloudRollerLines(Context context) {
        if (context == null) return 3;
        SharedPreferences p = prefs(context);
        int v = p == null ? 3 : p.getInt(PREF_CLOUD_ROLLER_LINES, 3);
        return (v == 4) ? 4 : 3;
    }

    public static void setCloudRollerLines(Context context, int lines) {
        if (context == null) return;
        int safe = (lines == 4) ? 4 : 3;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putInt(PREF_CLOUD_ROLLER_LINES, safe).apply();
    }

    public static boolean isTinyAsrTwoPassEnabled(Context context) {
        if (context == null) return DEFAULT_TINYASR_TWO_PASS;
        SharedPreferences p = prefs(context);
        return p == null ? DEFAULT_TINYASR_TWO_PASS : p.getBoolean(PREF_TINYASR_TWO_PASS_ENABLED, DEFAULT_TINYASR_TWO_PASS);
    }

    public static void setTinyAsrTwoPassEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_TINYASR_TWO_PASS_ENABLED, enabled).apply();
    }

    private static final String PREF_TINYASR_TWO_PASS_MIN_MIGRATED_2950 = "pref_reiko_tinyasr_2pass_min_migrated_2950";

    public static int getTinyAsrTwoPassMinSec(Context context) {
        if (context == null) return 5;
        SharedPreferences p = prefs(context);
        if (p == null) return 5;
        if (!p.getBoolean(PREF_TINYASR_TWO_PASS_MIN_MIGRATED_2950, false)) {
            int oldVal = p.getInt(PREF_TINYASR_TWO_PASS_MIN_SEC, -1);
            SharedPreferences.Editor ed = p.edit().putBoolean(PREF_TINYASR_TWO_PASS_MIN_MIGRATED_2950, true);
            if (oldVal == 35 || oldVal == 40 || oldVal == 45 || oldVal == 55 || oldVal == 60) {
                ed.putInt(PREF_TINYASR_TWO_PASS_MIN_SEC, 5);
            }
            ed.apply();
        }
        int v = p.getInt(PREF_TINYASR_TWO_PASS_MIN_SEC, 5);
        if (v == 0 || v == 5 || v == 10 || v == 35 || v == 40 || v == 45 || v == 55 || v == 60 || v == 120) return v;
        return 5;
    }

    public static void setTinyAsrTwoPassMinSec(Context context, int sec) {
        if (context == null) return;
        int safe = (sec == 0 || sec == 5 || sec == 10 || sec == 35 || sec == 40 || sec == 45 || sec == 55 || sec == 60 || sec == 120) ? sec : 5;
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit()
                    .putInt(PREF_TINYASR_TWO_PASS_MIN_SEC, safe)
                    .putBoolean(PREF_TINYASR_TWO_PASS_MIN_MIGRATED_2950, true)
                    .apply();
        }
    }

    // --- 29.51: RuPunct ONNX OFF by default (TinyASR-RU-IT & GigaAM-v4 punctuate natively) ---
    public static boolean isRuPunctEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences p = prefs(context);
        if (p == null) return false;
        if (!p.getBoolean(PREF_RUPUNCT_OFF_2951, false)) {
            p.edit()
                    .putBoolean(PREF_RUPUNCT_ENABLED, false)
                    .putBoolean(PREF_RUPUNCT_OFF_2951, true)
                    .apply();
            return false;
        }
        return p.getBoolean(PREF_RUPUNCT_ENABLED, false);
    }

    public static void setRuPunctEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit()
                    .putBoolean(PREF_RUPUNCT_ENABLED, enabled)
                    .putBoolean(PREF_RUPUNCT_OFF_2951, true)
                    .apply();
        }
    }

    // --- 29.51: Optional sherpa-onnx neural denoiser (GTCRN 0.5 MB / DPDFNet 8.8 MB), OFF by default ---
    public static boolean isNeuralDenoiserEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences p = prefs(context);
        return p != null && p.getBoolean(PREF_NEURAL_DENOISER_ENABLED, false);
    }

    public static void setNeuralDenoiserEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putBoolean(PREF_NEURAL_DENOISER_ENABLED, enabled).apply();
    }

    public static String getNeuralDenoiserModel(Context context) {
        if (context == null) return DENOISER_GTCRN;
        SharedPreferences p = prefs(context);
        String v = p != null ? p.getString(PREF_NEURAL_DENOISER_MODEL, DENOISER_GTCRN) : DENOISER_GTCRN;
        return DENOISER_DPDFNET.equals(v) ? DENOISER_DPDFNET : DENOISER_GTCRN;
    }

    public static void setNeuralDenoiserModel(Context context, String model) {
        if (context == null) return;
        String safe = DENOISER_DPDFNET.equals(model) ? DENOISER_DPDFNET : DENOISER_GTCRN;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_NEURAL_DENOISER_MODEL, safe).apply();
    }

    // --- 29.51: GigaAM-v4 ONNX execution provider (CPU default / XNNPACK opt-in) ---
    public static String getGigaAmProvider(Context context) {
        if (context == null) return GIGAAM_PROVIDER_CPU;
        SharedPreferences p = prefs(context);
        String v = p != null ? p.getString(PREF_GIGAAM_PROVIDER, GIGAAM_PROVIDER_CPU) : GIGAAM_PROVIDER_CPU;
        return GIGAAM_PROVIDER_XNNPACK.equals(v) ? GIGAAM_PROVIDER_XNNPACK : GIGAAM_PROVIDER_CPU;
    }

    public static void setGigaAmProvider(Context context, String provider) {
        if (context == null) return;
        String safe = GIGAAM_PROVIDER_XNNPACK.equals(provider) ? GIGAAM_PROVIDER_XNNPACK : GIGAAM_PROVIDER_CPU;
        SharedPreferences p = prefs(context);
        if (p != null) p.edit().putString(PREF_GIGAAM_PROVIDER, safe).apply();
    }

    private static String mergeMissingDictRules(String existing, String defaults) {
        if (existing == null || existing.trim().isEmpty()) return defaults;
        if (defaults == null || defaults.trim().isEmpty()) return existing;
        java.util.HashSet<String> keys = new java.util.HashSet<String>();
        for (String line : existing.split("\r?\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) keys.add(line.substring(0, eq).trim().toLowerCase(java.util.Locale.ROOT));
        }
        StringBuilder sb = new StringBuilder(existing.trim());
        for (String line : defaults.split("\r?\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) {
                String k = line.substring(0, eq).trim().toLowerCase(java.util.Locale.ROOT);
                if (!k.isEmpty() && !keys.contains(k)) {
                    sb.append('\n').append(line.trim());
                    keys.add(k);
                }
            }
        }
        return sb.toString();
    }

}
