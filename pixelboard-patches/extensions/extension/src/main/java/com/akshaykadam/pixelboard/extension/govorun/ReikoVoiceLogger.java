package com.akshaykadam.pixelboard.extension.govorun;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.inputmethod.EditorInfo;
import android.widget.Toast;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Correlated black-box logger + telemetry bundle in Device-Protected Storage.
 * Every event carries monotonic seq, trace_id, uptime_ms, dt_ms and structured telemetry payload.
 * Privacy: never logs typed characters, passwords, recognized speech text, or clipboard contents.
 */
public final class ReikoVoiceLogger {
    private static final String BUILD_CODE = "261223-0925-12";
    private static final String VERSION_NAME = "1.4.2-voice-step4-eva14-0925-12";
    private static final String LOG_FILE_NAME = "reiko_voice_telemetry.jsonl";
    private static final int MAX_LINES = 260;
    private static final Object LOCK = new Object();

    private static final AtomicInteger SEQ = new AtomicInteger(0);
    private static final AtomicInteger TRACE_SEQ = new AtomicInteger(0);
    private static volatile String CURRENT_TRACE = "t00";
    private static final AtomicLong LAST_TRACE_EVENT_UPTIME = new AtomicLong(0L);

    private static final AtomicInteger CNT_WIN_HOOK = new AtomicInteger(0);
    private static final AtomicInteger CNT_MIC_REG = new AtomicInteger(0);
    private static final AtomicInteger CNT_WIN_DOWN = new AtomicInteger(0);
    private static final AtomicInteger CNT_VIEW_DOWN = new AtomicInteger(0);
    private static final AtomicInteger CNT_TOGGLE = new AtomicInteger(0);
    private static final AtomicInteger CNT_BIND_OK = new AtomicInteger(0);
    private static final AtomicInteger CNT_BIND_FAIL = new AtomicInteger(0);
    private static final AtomicInteger CNT_AUDIO_START = new AtomicInteger(0);
    private static final AtomicInteger CNT_FINAL_RESULT = new AtomicInteger(0);
    private static final AtomicInteger CNT_ERR = new AtomicInteger(0);
    private static final AtomicInteger CNT_UI_TAP = new AtomicInteger(0);
    private static final AtomicInteger CNT_UI_SLOW = new AtomicInteger(0);
    private static final AtomicInteger CNT_UI_FREEZE = new AtomicInteger(0);
    private static final List<String> LAST_ERRORS = new ArrayList<String>();
    private static final List<String> LAST_AUDIO = new ArrayList<String>();
    private static final int MAX_STICKY = 15;

    private ReikoVoiceLogger() {}

    public static String startTrace(String prefix) {
        int id = TRACE_SEQ.incrementAndGet();
        String t = (prefix == null ? "t" : prefix) + "#" + id;
        CURRENT_TRACE = t;
        LAST_TRACE_EVENT_UPTIME.set(SystemClock.uptimeMillis());
        return t;
    }

    public static String currentTrace() {
        return CURRENT_TRACE;
    }

    public static void incWinHook() { CNT_WIN_HOOK.incrementAndGet(); }
    public static void incMicReg() { CNT_MIC_REG.incrementAndGet(); }
    public static void incWinDown() { CNT_WIN_DOWN.incrementAndGet(); }
    public static void incViewDown() { CNT_VIEW_DOWN.incrementAndGet(); }
    public static void incToggle() { CNT_TOGGLE.incrementAndGet(); }
    public static void incBindOk() { CNT_BIND_OK.incrementAndGet(); }
    public static void incBindFail() { CNT_BIND_FAIL.incrementAndGet(); }
    public static void incAudioStart() { CNT_AUDIO_START.incrementAndGet(); }
    public static void incFinalResult() { CNT_FINAL_RESULT.incrementAndGet(); }
    public static void incErr() { CNT_ERR.incrementAndGet(); }
    public static void incUiTap() { CNT_UI_TAP.incrementAndGet(); }
    public static void incUiSlow() { CNT_UI_SLOW.incrementAndGet(); }
    public static void incUiFreeze() { CNT_UI_FREEZE.incrementAndGet(); }
    public static String getBuildCode() { return BUILD_CODE; }

    private static File resolveLogFile(Context context) {
        if (context == null) return null;
        Context app = context.getApplicationContext();
        if (app == null) app = context;
        Context target = app;
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                Context de = app.createDeviceProtectedStorageContext();
                if (de != null) target = de;
            } catch (Throwable ignored) {}
        }
        File dir = target.getFilesDir();
        if (dir == null) return null;
        if (!dir.exists()) {
            try { dir.mkdirs(); } catch (Throwable ignored) {}
        }
        return new File(dir, LOG_FILE_NAME);
    }

    private static String readDeEngineRaw(Context context) {
        if (context == null) return "<null_ctx>";
        try {
            Context app = context.getApplicationContext();
            if (app == null) app = context;
            Context target = app;
            if (Build.VERSION.SDK_INT >= 24) {
                Context de = app.createDeviceProtectedStorageContext();
                if (de != null) target = de;
            }
            File f = new File(target.getFilesDir(), "reiko_voice_engine.txt");
            if (!f.exists()) return "<missing>";
            BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            try {
                String line = br.readLine();
                return line == null ? "<empty>" : line.trim();
            } finally {
                try { br.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            return "<err:" + t.getClass().getSimpleName() + ">";
        }
    }

    public static JSONObject buildSnapshot(Context context) {
        JSONObject root = new JSONObject();
        try {
            root.put("build_code", BUILD_CODE);
            root.put("version", VERSION_NAME);
            root.put("ts", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date()));
            root.put("uptime_ms", SystemClock.uptimeMillis());
            root.put("device", Build.MANUFACTURER + " " + Build.MODEL);
            root.put("sdk", Build.VERSION.SDK_INT);
            root.put("android_release", Build.VERSION.RELEASE);

            if (context != null) {
                Context app = context.getApplicationContext();
                if (app == null) app = context;
                root.put("pkg", app.getPackageName());
                try {
                    DisplayMetrics dm = app.getResources().getDisplayMetrics();
                    root.put("density", Math.round(dm.density * 100f) / 100f);
                    root.put("screen", dm.widthPixels + "x" + dm.heightPixels);
                } catch (Throwable ignored) {}

                boolean recAudio = true;
                if (Build.VERSION.SDK_INT >= 23) {
                    try {
                        recAudio = app.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED;
                    } catch (Throwable ignored) {}
                }
                root.put("record_audio_granted", recAudio);
                root.put("govorun_installed", ReikoGovorunApiContract.isGovorunInstalled(app));

                try {
                    Intent bi = ReikoGovorunApiContract.buildBindIntent();
                    List<ResolveInfo> ris = app.getPackageManager().queryIntentServices(bi, 0);
                    JSONArray svcArr = new JSONArray();
                    if (ris != null) {
                        for (int i = 0; i < ris.size(); i++) {
                            ResolveInfo ri = ris.get(i);
                            if (ri != null && ri.serviceInfo != null) {
                                svcArr.put(ri.serviceInfo.packageName + "/" + ri.serviceInfo.name);
                            }
                        }
                    }
                    root.put("govorun_services_visible", svcArr);
                } catch (Throwable t) {
                    root.put("govorun_services_visible_err", t.getClass().getSimpleName() + ": " + t.getMessage());
                }

                root.put("engine_resolved", GboardVoiceSelectorSettings.getActiveEngine(app));
                root.put("engine_de_file", readDeEngineRaw(app));
                root.put("govorun_pref_enabled", GboardGovorunSettings.isEnabled(app));
                root.put("listening_now", ReikoVoiceRouter.isGovorunListening());
            root.put("audio_debug_on", ReikoAudioDebugStore.isEnabled(app));
            root.put("audio_debug_wavs", ReikoAudioDebugStore.getSavedCount(app));
            root.put("screen_debug_on", ReikoScreenDebugStore.isEnabled(app));
            root.put("screen_debug_shots", ReikoScreenDebugStore.getSavedCount(app));
                root.put("trackpad_scale_on", GboardTrackpadRuntime.isNativeScaleEnabled(app));
                root.put("trackpad_preset", GboardTrackpadRuntime.getScalePreset(app));
            }

            InputMethodService ime = GboardTrackpadRuntime.getCurrentIme();
            root.put("ime_attached", ime != null);
            root.put("window_hooked", GboardTrackpadRuntime.isWindowHooked());
            if (ime != null) {
                root.put("ime_class", ime.getClass().getName());
                root.put("ic_present", ime.getCurrentInputConnection() != null);
                try {
                    EditorInfo ei = ime.getCurrentInputEditorInfo();
                    if (ei != null) {
                        root.put("editor_pkg", ei.packageName);
                        root.put("editor_input_type", ei.inputType);
                    }
                } catch (Throwable ignored) {}
            }
            root.put("live_mic", GboardTrackpadRuntime.describeLiveMicView());

            JSONObject cnt = new JSONObject();
            cnt.put("win_hook", CNT_WIN_HOOK.get());
            cnt.put("mic_reg", CNT_MIC_REG.get());
            cnt.put("win_down", CNT_WIN_DOWN.get());
            cnt.put("view_down", CNT_VIEW_DOWN.get());
            cnt.put("toggle", CNT_TOGGLE.get());
            cnt.put("bind_ok", CNT_BIND_OK.get());
            cnt.put("bind_fail", CNT_BIND_FAIL.get());
            cnt.put("audio_start", CNT_AUDIO_START.get());
            cnt.put("final_result", CNT_FINAL_RESULT.get());
            cnt.put("err", CNT_ERR.get());
            cnt.put("ui_tap", CNT_UI_TAP.get());
            cnt.put("ui_slow", CNT_UI_SLOW.get());
            cnt.put("ui_freeze", CNT_UI_FREEZE.get());
            root.put("counters", cnt);
            synchronized (LOCK) {
                JSONArray errArr = new JSONArray();
                for (int i = 0; i < LAST_ERRORS.size(); i++) errArr.put(LAST_ERRORS.get(i));
                root.put("last_errors", errArr);
                JSONArray audArr = new JSONArray();
                for (int i = 0; i < LAST_AUDIO.size(); i++) audArr.put(LAST_AUDIO.get(i));
                root.put("last_audio", audArr);
            }
        } catch (Throwable ignored) {}
        return root;
    }

    public static void log(Context context, String tag, String msg) {
        logEvent(context, tag, msg, null);
    }

    public static void logEvent(Context context, String tag, String msg, JSONObject data) {
        if (context == null) return;
        long nowUp = SystemClock.uptimeMillis();
        long prevUp = LAST_TRACE_EVENT_UPTIME.getAndSet(nowUp);
        long dt = prevUp > 0L ? Math.max(0L, nowUp - prevUp) : 0L;
        int seq = SEQ.incrementAndGet();
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line;
        try {
            JSONObject obj = new JSONObject();
            obj.put("seq", seq);
            obj.put("trace", CURRENT_TRACE);
            obj.put("ts", ts);
            obj.put("up", nowUp);
            obj.put("dt", dt);
            obj.put("tag", tag == null ? "VOICE" : tag);
            obj.put("msg", msg == null ? "" : msg);
            if (data != null && data.length() > 0) {
                obj.put("data", data);
            }
            line = obj.toString();
        } catch (Throwable t) {
            line = ts + " [" + tag + "] " + msg;
        }
        synchronized (LOCK) {
            if ("ERR".equals(tag)) {
                LAST_ERRORS.add(line);
                if (LAST_ERRORS.size() > MAX_STICKY) LAST_ERRORS.remove(0);
            } else if ("AUDIO".equals(tag) || "AIDL".equals(tag) || "CB".equals(tag)) {
                LAST_AUDIO.add(line);
                if (LAST_AUDIO.size() > MAX_STICKY) LAST_AUDIO.remove(0);
            }
            try {
                File f = resolveLogFile(context);
                if (f == null) return;
                List<String> lines = readLinesUnlocked(f);
                lines.add(line);
                if (lines.size() > MAX_LINES) {
                    lines = new ArrayList<String>(lines.subList(lines.size() - MAX_LINES, lines.size()));
                }
                writeLinesUnlocked(f, lines);
            } catch (Throwable ignored) {}
        }
    }

    public static String getLastLine(Context context) {
        synchronized (LOCK) {
            try {
                File f = resolveLogFile(context);
                if (f == null || !f.exists()) {
                    return "Пока пусто — нажми микрофон на клавиатуре и вернись сюда";
                }
                List<String> lines = readLinesUnlocked(f);
                if (lines.isEmpty()) {
                    return "Пока пусто — нажми микрофон на клавиатуре и вернись сюда";
                }
                String raw = lines.get(lines.size() - 1);
                try {
                    JSONObject o = new JSONObject(raw);
                    return "Событий: " + lines.size() + " | [" + o.optString("tag") + "] " + o.optString("msg");
                } catch (Throwable ignored) {
                    return "Событий: " + lines.size() + " | " + raw;
                }
            } catch (Throwable t) {
                return "Ошибка чтения лога: " + t.getMessage();
            }
        }
    }

    public static String readAll(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== REIKO TELEMETRY SNAPSHOT (").append(BUILD_CODE).append(") ===\n");
        sb.append(buildSnapshot(context).toString()).append("\n");
        sb.append("=== CORRELATED LOG & TELEMETRY (JSONL) ===\n");
        synchronized (LOCK) {
            try {
                File f = resolveLogFile(context);
                if (f == null || !f.exists()) {
                    sb.append("(событий пока нет)\n");
                } else {
                    List<String> lines = readLinesUnlocked(f);
                    if (lines.isEmpty()) {
                        sb.append("(событий пока нет)\n");
                    } else {
                        for (int i = 0; i < lines.size(); i++) {
                            sb.append(lines.get(i)).append('\n');
                        }
                    }
                }
            } catch (Throwable t) {
                sb.append("err: ").append(t.getMessage()).append('\n');
            }
        }
        return sb.toString();
    }

    public static void clear(Context context) {
        SEQ.set(0);
        TRACE_SEQ.set(0);
        CURRENT_TRACE = "t00";
        LAST_TRACE_EVENT_UPTIME.set(0L);
        CNT_WIN_HOOK.set(0);
        CNT_MIC_REG.set(0);
        CNT_WIN_DOWN.set(0);
        CNT_VIEW_DOWN.set(0);
        CNT_TOGGLE.set(0);
        CNT_BIND_OK.set(0);
        CNT_BIND_FAIL.set(0);
        CNT_AUDIO_START.set(0);
        CNT_FINAL_RESULT.set(0);
        CNT_ERR.set(0);
        CNT_UI_TAP.set(0);
        CNT_UI_SLOW.set(0);
        CNT_UI_FREEZE.set(0);
        synchronized (LOCK) {
            LAST_ERRORS.clear();
            LAST_AUDIO.clear();
            try {
                File f = resolveLogFile(context);
                if (f != null && f.exists()) {
                    f.delete();
                }
            } catch (Throwable ignored) {}
        }
    }

    public static void copyToClipboard(Context context) {
        if (context == null) return;
        try {
            String text = readAll(context);
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Reiko Telemetry & Log", text));
                Toast.makeText(context, "Лог и телеметрия скопированы в буфер", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            Toast.makeText(context, "Ошибка копирования: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    public static void shareLog(Context context) {
        if (context == null) return;
        try {
            String text = readAll(context);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "Reiko Telemetry & Log (" + BUILD_CODE + ")");
            send.putExtra(Intent.EXTRA_TEXT, text);
            Intent chooser = Intent.createChooser(send, "Поделиться диагностикой Рэйко");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } catch (Throwable t) {
            Toast.makeText(context, "Не удалось открыть Поделиться: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private static List<String> readLinesUnlocked(File f) {
        List<String> out = new ArrayList<String>();
        if (f == null || !f.exists()) return out;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                out.add(line);
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) {}
        }
        return out;
    }

    private static void writeLinesUnlocked(File f, List<String> lines) {
        FileOutputStream fos = null;
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) {
                sb.append(lines.get(i)).append('\n');
            }
            fos = new FileOutputStream(f, false);
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Throwable ignored) {
        } finally {
            try { if (fos != null) fos.close(); } catch (Throwable ignored) {}
        }
    }
}
