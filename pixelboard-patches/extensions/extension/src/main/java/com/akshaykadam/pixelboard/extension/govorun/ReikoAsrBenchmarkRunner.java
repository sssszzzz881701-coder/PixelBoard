package com.akshaykadam.pixelboard.extension.govorun;

import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 29.40-BENCH: Hybrid automated ASR benchmark & dictionary calibration runner (TinyASR vs GigaAM-v4).
 * - Built-in compact starter pack (5 modern Russian topics + manifest.json inside APK assets/bench/).
 * - External ZIP pack loader from Downloads/ReikoBench/packs/ or Downloads/ReikoBench/ (no APK rebuild needed).
 * - Modes: A (direct PCM16), B (Speaker -> Mic), C (External TV/Cast/BT -> Mic).
 * - Exports rich per-run JSON with ref_text, hyp_text, target_terms, missed_terms, WER/CER/RTF + CSV + ZIP.
 */
public final class ReikoAsrBenchmarkRunner {
    public static final int MODE_A_ONLY = 1;
    public static final int MODE_B_ONLY = 2;
    public static final int MODE_C_ONLY = 4;
    public static final int MODE_AB = 3;
    public static final int MODE_ALL = 7;
    public static final int MODE_AUTO_SWEEP = 8; // 29.38: Automatic A/B (Before vs After + Shift ±) calibration

    private static final int SAMPLE_RATE = 16000;
    private static final int CHUNK_160MS_BYTES = 5120; // 160 ms @ 16kHz PCM16 mono
    private static final int GIGA_SLICE_BYTES = 22 * SAMPLE_RATE * 2; // 22 s slices like cold conveyor
    private static final String BUILTIN_MANIFEST = "bench/manifest.json";

    public static final class PackSource {
        public final boolean isBuiltin;
        public final String displayName;
        public final Uri contentUri;
        public final File localFile;
        public final String builtinManifestAsset;

        public PackSource(boolean isBuiltin, String displayName, Uri contentUri, File localFile) {
            this(isBuiltin, displayName, contentUri, localFile, BUILTIN_MANIFEST);
        }

        public PackSource(boolean isBuiltin, String displayName, Uri contentUri, File localFile, String builtinManifestAsset) {
            this.isBuiltin = isBuiltin;
            this.displayName = displayName;
            this.contentUri = contentUri;
            this.localFile = localFile;
            this.builtinManifestAsset = builtinManifestAsset != null ? builtinManifestAsset : BUILTIN_MANIFEST;
        }
    }

    public static final class BenchCase {
        public final String id;
        public final String assetPath; // non-null if builtin
        public final File externalFile; // non-null if external ZIP
        public final String label;
        public final String category;
        public final String speaker;
        public final String style;
        public final String refText;
        public final List<String> targetTerms;
        public final List<String> negativeControls;

        BenchCase(String id, String assetPath, File externalFile, String label,
                  String category, String speaker, String style, String refText,
                  List<String> targetTerms, List<String> negativeControls) {
            this.id = id;
            this.assetPath = assetPath;
            this.externalFile = externalFile;
            this.label = label;
            this.category = category;
            this.speaker = speaker;
            this.style = style;
            this.refText = refText;
            this.targetTerms = targetTerms != null ? targetTerms : new ArrayList<>();
            this.negativeControls = negativeControls != null ? negativeControls : new ArrayList<>();
        }
    }

    private static final class LoadedPack {
        final String packId;
        final String packName;
        final String sourceKind;
        final List<BenchCase> cases;

        LoadedPack(String packId, String packName, String sourceKind, List<BenchCase> cases) {
            this.packId = packId;
            this.packName = packName;
            this.sourceKind = sourceKind;
            this.cases = cases;
        }
    }

    public interface ProgressCallback {
        void onProgress(String statusText);
        void onFinished(BenchResult result);
    }

    public static final class BenchResult {
        public final boolean cancelled;
        public final String folderLabel;
        public final String summaryText;
        public final String summaryCsv;
        public final Map<String, byte[]> files = new LinkedHashMap<>();
        public final List<JSONObject> entries = new ArrayList<>();
        public Uri savedZipUri;

        BenchResult(boolean cancelled, String folderLabel, String summaryText, String summaryCsv) {
            this.cancelled = cancelled;
            this.folderLabel = folderLabel;
            this.summaryText = summaryText;
            this.summaryCsv = summaryCsv;
        }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static volatile boolean cancelRequested = false;
    private static volatile BenchResult lastResult = null;

    private ReikoAsrBenchmarkRunner() {}

    public static boolean isRunning() {
        return RUNNING.get();
    }

    public static void requestCancel() {
        cancelRequested = true;
    }

    public static BenchResult getLastResult() {
        return lastResult;
    }

    /**
     * Discovers available benchmark packs: always includes built-in 5-topic pack first,
     * followed by any external ZIP packs placed in Downloads/ReikoBench/ or Downloads/ReikoBench/packs/.
     */
    public static List<PackSource> listAvailablePacks(Context ctx) {
        List<PackSource> out = new ArrayList<>();
        out.add(new PackSource(true, "📦 1. Стартовый пак (5 современных тем · встроен)", null, null, "bench/manifest.json"));
        Set<String> seenNames = new LinkedHashSet<>();

        // 1. MediaStore.Downloads scan (works reliably on Android 10–16 without broad storage perms)
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver cr = ctx.getContentResolver();
                String[] proj = new String[]{
                        MediaStore.Downloads._ID,
                        MediaStore.Downloads.DISPLAY_NAME,
                        MediaStore.Downloads.RELATIVE_PATH
                };
                String sel = MediaStore.Downloads.RELATIVE_PATH + " LIKE ? AND "
                        + MediaStore.Downloads.DISPLAY_NAME + " LIKE ?";
                String[] args = new String[]{"%ReikoBench%", "%.zip"};
                try (Cursor c = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, sel, args,
                        MediaStore.Downloads.DATE_MODIFIED + " DESC")) {
                    if (c != null) {
                        int idCol = c.getColumnIndexOrThrow(MediaStore.Downloads._ID);
                        int nameCol = c.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME);
                        while (c.moveToNext()) {
                            String name = c.getString(nameCol);
                            if (name == null) continue;
                            // Skip our own exported result archives
                            if (name.startsWith("ReikoBench_29.")) continue;
                            if (!seenNames.add(name)) continue;
                            long id = c.getLong(idCol);
                            Uri uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id);
                            out.add(new PackSource(false, "🗂 Внешний ZIP: " + name, uri, null));
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 2. Direct filesystem fallback (Downloads/ReikoBench/packs and Downloads/ReikoBench)
        try {
            File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            File[] dirs = new File[]{
                    new File(dl, "ReikoBench/packs"),
                    new File(dl, "ReikoBench"),
                    new File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "ReikoBench/packs")
            };
            for (File d : dirs) {
                if (d == null || !d.isDirectory()) continue;
                File[] list = d.listFiles();
                if (list == null) continue;
                Arrays.sort(list, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                for (File f : list) {
                    if (!f.isFile()) continue;
                    String name = f.getName();
                    if (!name.toLowerCase(Locale.US).endsWith(".zip")) continue;
                    if (name.startsWith("ReikoBench_29.")) continue;
                    if (!seenNames.add(name)) continue;
                    out.add(new PackSource(false, "🗂 Внешний ZIP: " + name, null, f));
                }
            }
        } catch (Throwable ignored) {}

        return out;
    }

    public static boolean startBenchmark(final Context ctx, final int mode, final ProgressCallback cb) {
        return startBenchmark(ctx, mode, new PackSource(true, "builtin", null, null), cb);
    }

    public static boolean startBenchmark(final Context ctx, final int mode, final PackSource packSource, final ProgressCallback cb) {
        if (!RUNNING.compareAndSet(false, true)) {
            return false;
        }
        cancelRequested = false;
        final Context appCtx = ctx.getApplicationContext();
        final PackSource effectivePack = packSource != null
                ? packSource
                : new PackSource(true, "builtin", null, null);

        new Thread(() -> {
            String ts = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
            String folderName = "29.38_BENCH_" + ts;
            List<JSONObject> entries = new ArrayList<>();
            Map<String, byte[]> outFiles = new LinkedHashMap<>();
            StringBuilder summary = new StringBuilder();
            StringBuilder csv = new StringBuilder();
            csv.append("idx,mode,pack_id,case_id,category,engine,dur_ms,decode_ms,rtf,wer_pct,cer_pct,term_recall_pct,missed_terms,rms_avg,peak_abs,silent_ratio,ram_mb,error\n");

            int stepIdx = 0;
            boolean tinyReady = ReikoTinyAsrEngine.isNativeAvailable() && ReikoTinyAsrManager.isModelReady(appCtx);
            boolean gigaReady = ReikoGigaAmEngine.isRuntimeAvailable() && ReikoGigaAmManager.isModelReady(appCtx);
            if (!tinyReady && !gigaReady) {
                RUNNING.set(false);
                String errMsg = "Ни одна модель не скачана! Сначала скачай TinyASR и/или GigaAM-v4 в настройках выше, затем запусти бенчмарк.";
                BenchResult failRes = new BenchResult(true, folderName, errMsg, "");
                MAIN.post(() -> { if (cb != null) cb.onFinished(failRes); });
                return;
            }

            LoadedPack pack;
            try {
                postProgress(cb, "Загрузка аудиопака: " + effectivePack.displayName + "…");
                pack = loadPack(appCtx, effectivePack);
            } catch (Throwable loadErr) {
                RUNNING.set(false);
                String errMsg = "Ошибка загрузки аудиопака: " + loadErr.getMessage();
                BenchResult failRes = new BenchResult(true, folderName, errMsg, "");
                MAIN.post(() -> { if (cb != null) cb.onFinished(failRes); });
                return;
            }

            postProgress(cb, "Старт 29.40-BENCH · Пак: " + pack.packName + " (" + pack.cases.size() + " треков)\n"
                    + "TinyASR: " + tinyReady + " | GigaAM-v4: " + gigaReady);

            try {
                // 29.38 Auto-Calibration Sweep (Baseline + Shift ± on clean PCM16 — no manual sliders needed!)
                if ((mode & MODE_AUTO_SWEEP) != 0 && !cancelRequested) {
                    for (BenchCase bc : pack.cases) {
                        if (cancelRequested) break;
                        postProgress(cb, "Авто-калибровка ± : " + bc.label + "…");
                        byte[] pcm;
                        try {
                            pcm = loadWavPcm16(appCtx, bc);
                        } catch (Throwable t) {
                            stepIdx++;
                            recordError(entries, outFiles, csv, stepIdx, "S_sweep", pack, bc, "audio_load", t.getMessage());
                            continue;
                        }
                        int durMs = (int) ((pcm.length / 2L) * 1000L / SAMPLE_RATE);
                        AudioStats st = computeStats(pcm);
                        if (tinyReady && !cancelRequested) {
                            Object[][] tinyVariants = new Object[][]{
                                    {"tiny_noctx", 0, 0.0f, false},
                                    {"tiny_noagc", 0, 1.8f, false},
                                    {"tiny_base",  0, 1.8f, true},
                                    {"tiny_beam2", 2, 1.8f, true},
                                    {"tiny_ctx24", 0, 2.4f, true}
                            };
                            for (Object[] v : tinyVariants) {
                                if (cancelRequested) break;
                                String vName = (String) v[0];
                                int vBeam = (Integer) v[1];
                                float vCtx = (Float) v[2];
                                boolean vAgc = (Boolean) v[3];
                                stepIdx++;
                                postProgress(cb, "Калибровка [" + stepIdx + "]: " + bc.label + " → " + vName + "…");
                                JSONObject obj = runTinyPassTuned(appCtx, stepIdx, "S_sweep", pack, bc, pcm, durMs, st, vName, vBeam, vCtx, vAgc);
                                addEntry(entries, outFiles, csv, obj, stepIdx, "S_sweep", pack.packId, bc, vName);
                                if ("tiny_noctx".equals(vName)
                                        && !cancelRequested
                                        && ReikoRuPunctManager.isModelReady(appCtx)
                                        && obj.optString("error", "").isEmpty()) {
                                    stepIdx++;
                                    postProgress(cb, "Калибровка [" + stepIdx + "]: " + bc.label + " → tiny_rupunct (~30 мс)…");
                                    JSONObject rpObj = buildTinyRuPunctFromRaw(appCtx, stepIdx, "S_sweep", pack, bc, durMs, st, obj);
                                    addEntry(entries, outFiles, csv, rpObj, stepIdx, "S_sweep", pack.packId, bc, "tiny_rupunct");
                                }
                            }
                        }
                        if (gigaReady && !cancelRequested) {
                            stepIdx++;
                            postProgress(cb, "Калибровка [" + stepIdx + "]: " + bc.label + " → giga_raw…");
                            JSONObject rawObj = runGigaPassTuned(appCtx, stepIdx, "S_sweep", pack, bc, pcm, durMs, st, "giga_raw", false);
                            addEntry(entries, outFiles, csv, rawObj, stepIdx, "S_sweep", pack.packId, bc, "giga_raw");

                            if (!cancelRequested && rawObj.optString("error", "").isEmpty()) {
                                stepIdx++;
                                postProgress(cb, "Калибровка [" + stepIdx + "]: " + bc.label + " → giga_post (0 мс)…");
                                JSONObject postObj = buildGigaPostFromRaw(appCtx, stepIdx, "S_sweep", pack, bc, durMs, st, rawObj);
                                addEntry(entries, outFiles, csv, postObj, stepIdx, "S_sweep", pack.packId, bc, "giga_post");
                            }
                        }
                    }
                }

                // Stage A: Direct PCM16 replay (clean signal, no AEC, no room noise)
                if ((mode & MODE_A_ONLY) != 0 && !cancelRequested) {
                    for (BenchCase bc : pack.cases) {
                        if (cancelRequested) break;
                        postProgress(cb, "Этап А (прямой PCM16): " + bc.label + "…");
                        byte[] pcm;
                        try {
                            pcm = loadWavPcm16(appCtx, bc);
                        } catch (Throwable t) {
                            stepIdx++;
                            recordError(entries, outFiles, csv, stepIdx, "A_direct", pack, bc, "audio_load", t.getMessage());
                            continue;
                        }
                        int durMs = (int) ((pcm.length / 2L) * 1000L / SAMPLE_RATE);
                        AudioStats st = computeStats(pcm);

                        if (tinyReady && !cancelRequested) {
                            stepIdx++;
                            postProgress(cb, "Этап А [" + stepIdx + "]: " + bc.label + " → TinyASR…");
                            JSONObject obj = runTinyPass(appCtx, stepIdx, "A_direct", pack, bc, pcm, durMs, st);
                            addEntry(entries, outFiles, csv, obj, stepIdx, "A_direct", pack.packId, bc, "tinyasr");
                        }
                        if (gigaReady && !cancelRequested) {
                            stepIdx++;
                            postProgress(cb, "Этап А [" + stepIdx + "]: " + bc.label + " → GigaAM-v4…");
                            JSONObject obj = runGigaPass(appCtx, stepIdx, "A_direct", pack, bc, pcm, durMs, st);
                            addEntry(entries, outFiles, csv, obj, stepIdx, "A_direct", pack.packId, bc, "gigaam");
                        }
                    }
                }

                // Stage B: Real Speaker -> Mic replay (measures OnePlus 15 speaker, body & AEC)
                if ((mode & MODE_B_ONLY) != 0 && !cancelRequested) {
                    for (BenchCase bc : pack.cases) {
                        if (cancelRequested) break;
                        postProgress(cb, "Этап Б (динамик → микрофон): " + bc.label + "…\nУбери палец с микрофона!");
                        try { Thread.sleep(1000L); } catch (InterruptedException ignored) {}
                        if (cancelRequested) break;

                        byte[] micPcm;
                        try {
                            micPcm = playAndRecordMic(appCtx, bc, cb, false);
                        } catch (Throwable t) {
                            stepIdx++;
                            recordError(entries, outFiles, csv, stepIdx, "B_mic", pack, bc, "record", t.getMessage());
                            continue;
                        }
                        if (cancelRequested || micPcm == null || micPcm.length < 3200) {
                            continue;
                        }
                        int durMs = (int) ((micPcm.length / 2L) * 1000L / SAMPLE_RATE);
                        AudioStats st = computeStats(micPcm);
                        byte[] wav8k = encodeWav8kMonoFromPcm16k(micPcm);
                        outFiles.put("audio/mic_" + bc.id + ".wav", wav8k);

                        if (tinyReady && !cancelRequested) {
                            stepIdx++;
                            postProgress(cb, "Этап Б [" + stepIdx + "]: микрофон " + bc.label + " → TinyASR…");
                            JSONObject obj = runTinyPass(appCtx, stepIdx, "B_mic", pack, bc, micPcm, durMs, st);
                            addEntry(entries, outFiles, csv, obj, stepIdx, "B_mic", pack.packId, bc, "tinyasr");
                        }
                        if (gigaReady && !cancelRequested) {
                            stepIdx++;
                            postProgress(cb, "Этап Б [" + stepIdx + "]: микрофон " + bc.label + " → GigaAM-v4…");
                            JSONObject obj = runGigaPass(appCtx, stepIdx, "B_mic", pack, bc, micPcm, durMs, st);
                            addEntry(entries, outFiles, csv, obj, stepIdx, "B_mic", pack.packId, bc, "gigaam");
                        }
                    }
                }

                // Stage C: External Speaker / Google Cast / Bluetooth -> Mic replay (auto-sync + 3.0s tail)
                if ((mode & MODE_C_ONLY) != 0 && !cancelRequested) {
                    for (BenchCase bc : pack.cases) {
                        if (cancelRequested) break;
                        postProgress(cb, "Этап В (ТВ / Cast / BT → микрофон): " + bc.label + "…\nТелефон рядом с ТВ!");
                        try { Thread.sleep(1500L); } catch (InterruptedException ignored) {}
                        if (cancelRequested) break;

                        byte[] extPcm;
                        try {
                            extPcm = playAndRecordMic(appCtx, bc, cb, true);
                        } catch (Throwable t) {
                            stepIdx++;
                            recordError(entries, outFiles, csv, stepIdx, "C_ext_tv", pack, bc, "record", t.getMessage());
                            continue;
                        }
                        if (cancelRequested || extPcm == null || extPcm.length < 3200) {
                            continue;
                        }
                        int durMs = (int) ((extPcm.length / 2L) * 1000L / SAMPLE_RATE);
                        AudioStats st = computeStats(extPcm);
                        byte[] wav8k = encodeWav8kMonoFromPcm16k(extPcm);
                        outFiles.put("audio/ext_" + bc.id + ".wav", wav8k);

                        if (tinyReady && !cancelRequested) {
                            stepIdx++;
                            postProgress(cb, "Этап В [" + stepIdx + "]: ТВ/Cast " + bc.label + " → TinyASR…");
                            JSONObject obj = runTinyPass(appCtx, stepIdx, "C_ext_tv", pack, bc, extPcm, durMs, st);
                            addEntry(entries, outFiles, csv, obj, stepIdx, "C_ext_tv", pack.packId, bc, "tinyasr");
                        }
                        if (gigaReady && !cancelRequested) {
                            stepIdx++;
                            postProgress(cb, "Этап В [" + stepIdx + "]: ТВ/Cast " + bc.label + " → GigaAM-v4…");
                            JSONObject obj = runGigaPass(appCtx, stepIdx, "C_ext_tv", pack, bc, extPcm, durMs, st);
                            addEntry(entries, outFiles, csv, obj, stepIdx, "C_ext_tv", pack.packId, bc, "gigaam");
                        }
                    }
                }
            } finally {
                RUNNING.set(false);
            }

            summary.append("=== REIPIXELBOARD 29.40-BENCH (HYBRID) ===\n");
            summary.append("Пак: ").append(pack.packName).append(" [").append(pack.packId).append(" · ").append(pack.sourceKind).append("]\n");
            summary.append("Папка: Downloads/ReikoBench/").append(folderName).append("/\n");
            summary.append("Устройство: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                    .append(" (Android ").append(Build.VERSION.RELEASE).append(", SDK ").append(Build.VERSION.SDK_INT).append(")\n");
            summary.append("TinyASR: ").append(tinyReady).append(" | GigaAM-v4: ").append(gigaReady).append("\n");
            summary.append("Статус: ").append(cancelRequested ? "ПРЕРВАНО" : "ГОТОВО").append(" | Прогонов: ").append(entries.size()).append("\n\n");
            for (JSONObject o : entries) {
                summary.append(String.format(Locale.US,
                        "#%02d [%s] %s · %s → WER=%.1f%% CER=%.1f%% Recall=%.1f%% | %d мс (RTF=%.2f) | Промах: %d | %s\n",
                        o.optInt("idx"), o.optString("mode"), o.optString("case_id"), o.optString("engine"),
                        o.optDouble("wer_pct", -1), o.optDouble("cer_pct", -1), o.optDouble("term_recall_pct", -1),
                        o.optLong("decode_ms", 0), o.optDouble("rtf", 0),
                        o.optInt("missed_terms_count", 0),
                        o.optString("error", "").isEmpty() ? "OK" : "ERR: " + o.optString("error")));
            }
            // 29.38: Compact A/B diff summary by engine (average WER/CER/Recall/RTF + delta vs baseline)
            Map<String, double[]> agg = new LinkedHashMap<>();
            for (JSONObject o : entries) {
                if (!o.optString("error", "").isEmpty()) continue;
                String eng = o.optString("engine", "unknown");
                double[] a = agg.get(eng);
                if (a == null) { a = new double[5]; agg.put(eng, a); }
                a[0] += o.optDouble("wer_pct", 0);
                a[1] += o.optDouble("cer_pct", 0);
                a[2] += o.optDouble("term_recall_pct", 100);
                a[3] += o.optDouble("rtf", 0);
                a[4] += 1.0;
            }
            if (agg.size() >= 2) {
                summary.append("\n=== СВОДКА A/B (среднее по движкам/конфигам) ===\n");
                double[] tinyRef = agg.containsKey("tiny_noctx") ? agg.get("tiny_noctx") : agg.get("tiny_base");
                double[] gigaRef = agg.get("giga_raw");
                for (Map.Entry<String, double[]> e : agg.entrySet()) {
                    String eng = e.getKey();
                    double[] a = e.getValue();
                    double cnt = Math.max(1.0, a[4]);
                    double wer = a[0] / cnt, cer = a[1] / cnt, rec = a[2] / cnt, rtf = a[3] / cnt;
                    double[] ref = eng.startsWith("giga") ? gigaRef : tinyRef;
                    String delta = "";
                    if (ref != null && ref != a && ref[4] > 0) {
                        double dWer = wer - (ref[0] / ref[4]);
                        double dRec = rec - (ref[2] / ref[4]);
                        delta = String.format(Locale.US, " | ΔWER=%+.1f%% ΔRecall=%+.1f%%", dWer, dRec);
                    }
                    summary.append(String.format(Locale.US,
                            "  %-11s (n=%d): WER=%.1f%% CER=%.1f%% Recall=%.1f%% RTF=%.2f%s\n",
                            eng, (int) cnt, wer, cer, rec, rtf, delta));
                }
            }

            outFiles.put("summary.txt", summary.toString().getBytes(StandardCharsets.UTF_8));
            outFiles.put("summary.csv", csv.toString().getBytes(StandardCharsets.UTF_8));

            BenchResult result = new BenchResult(cancelRequested, folderName, summary.toString(), csv.toString());
            result.files.putAll(outFiles);
            result.entries.addAll(entries);
            lastResult = result;

            MAIN.post(() -> {
                if (cb != null) cb.onFinished(result);
            });
        }, "ReikoAsrBench").start();
        return true;
    }

    private static LoadedPack loadPack(Context ctx, PackSource src) throws Exception {
        if (src.isBuiltin) {
            byte[] raw = readAssetBytes(ctx, src.builtinManifestAsset);
            JSONObject manifest = new JSONObject(new String(raw, StandardCharsets.UTF_8));
            return parseManifest(manifest, "builtin", null);
        }

        // Unpack external ZIP into private cache dir
        File cacheRoot = new File(ctx.getCacheDir(), "reiko_bench_ext_pack");
        deleteRecursive(cacheRoot);
        cacheRoot.mkdirs();

        try (InputStream rawIn = openPackStream(ctx, src);
             ZipInputStream zis = new ZipInputStream(rawIn)) {
            ZipEntry ze;
            byte[] buf = new byte[8192];
            while ((ze = zis.getNextEntry()) != null) {
                if (ze.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                String cleanName = new File(ze.getName()).getName();
                if (cleanName.isEmpty()) {
                    zis.closeEntry();
                    continue;
                }
                File outFile = new File(cacheRoot, cleanName);
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    int r;
                    while ((r = zis.read(buf)) != -1) {
                        fos.write(buf, 0, r);
                    }
                }
                zis.closeEntry();
            }
        }

        File manifestFile = new File(cacheRoot, "manifest.json");
        if (manifestFile.isFile()) {
            byte[] raw = readFileBytes(manifestFile);
            JSONObject manifest = new JSONObject(new String(raw, StandardCharsets.UTF_8));
            return parseManifest(manifest, "external_zip", cacheRoot);
        }

        // Fallback if external ZIP contains raw WAV files without manifest.json
        File[] files = cacheRoot.listFiles();
        List<BenchCase> cases = new ArrayList<>();
        if (files != null) {
            Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : files) {
                if (f.isFile() && f.getName().toLowerCase(Locale.US).endsWith(".wav")) {
                    String id = f.getName().substring(0, f.getName().length() - 4);
                    cases.add(new BenchCase(id, null, f, id, "external_raw", "unknown", "raw", "", null, null));
                }
            }
        }
        if (cases.isEmpty()) {
            throw new IOException("В ZIP нет ни manifest.json, ни WAV-файлов");
        }
        return new LoadedPack("ext_raw", src.displayName, "external_zip_no_manifest", cases);
    }

    private static LoadedPack parseManifest(JSONObject manifest, String sourceKind, File externalDir) throws Exception {
        String packId = manifest.optString("pack_id", sourceKind);
        String packName = manifest.optString("pack_name", packId);
        JSONArray arr = manifest.optJSONArray("tracks");
        if (arr == null || arr.length() == 0) {
            throw new IOException("manifest.json не содержит треков");
        }
        List<BenchCase> cases = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject t = arr.getJSONObject(i);
            String id = t.optString("id", "track_" + (i + 1));
            String file = t.optString("file", id + ".wav");
            String label = t.optString("label", id);
            String category = t.optString("category", "general");
            String speaker = t.optString("speaker", "unknown");
            String style = t.optString("style", "normal");
            String refText = t.optString("reference_text", "");
            List<String> terms = jsonArrayToList(t.optJSONArray("target_terms"));
            List<String> negs = jsonArrayToList(t.optJSONArray("negative_controls"));

            if (externalDir == null) {
                cases.add(new BenchCase(id, "bench/" + file, null, label, category, speaker, style, refText, terms, negs));
            } else {
                File f = new File(externalDir, new File(file).getName());
                if (f.isFile()) {
                    cases.add(new BenchCase(id, null, f, label, category, speaker, style, refText, terms, negs));
                }
            }
        }
        if (cases.isEmpty()) {
            throw new IOException("Ни один WAV-файл из manifest.json не найден");
        }
        return new LoadedPack(packId, packName, sourceKind, cases);
    }

    private static List<String> jsonArrayToList(JSONArray arr) {
        List<String> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            String v = arr.optString(i, "").trim();
            if (!v.isEmpty()) out.add(v);
        }
        return out;
    }

    private static InputStream openPackStream(Context ctx, PackSource src) throws IOException {
        if (src.contentUri != null) {
            InputStream is = ctx.getContentResolver().openInputStream(src.contentUri);
            if (is == null) throw new IOException("Не удалось открыть URI внешнего ZIP");
            return is;
        }
        if (src.localFile != null && src.localFile.isFile()) {
            return new FileInputStream(src.localFile);
        }
        throw new IOException("Внешний ZIP не найден");
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) deleteRecursive(k);
            }
        }
        try { f.delete(); } catch (Throwable ignored) {}
    }

    private static JSONObject runTinyPass(Context ctx, int idx, String mode, LoadedPack pack, BenchCase bc, byte[] pcm, int durMs, AudioStats st) {
        return runTinyPassTuned(ctx, idx, mode, pack, bc, pcm, durMs, st, "tinyasr", 0, 1.8f, true);
    }

    private static JSONObject runTinyPassTuned(Context ctx, int idx, String mode, LoadedPack pack, BenchCase bc,
                                               byte[] pcm, int durMs, AudioStats st,
                                               String engineTag, int beam, float ctxScore, boolean agcOn) {
        JSONObject obj = baseJson(idx, mode, pack, bc, engineTag, durMs, st);
        long t0 = SystemClock.uptimeMillis();
        ReikoTinyAsrEngine.Session session = null;
        try {
            session = ReikoTinyAsrEngine.Session.open(ctx, "ru", beam, false, ctxScore, agcOn);
            if (session == null) {
                obj.put("error", "tinyasr_session_null");
                return obj;
            }
            int offset = 0;
            while (offset < pcm.length && !cancelRequested) {
                int len = Math.min(CHUNK_160MS_BYTES, pcm.length - offset);
                byte[] slice = new byte[len];
                System.arraycopy(pcm, offset, slice, 0, len);
                session.pushPcm16(slice, len, null);
                offset += len;
            }
            String text = session.finishAndClose();
            session = null;
            long decodeMs = SystemClock.uptimeMillis() - t0;
            fillMetrics(obj, bc, text, decodeMs, durMs, getProcessPssMb(ctx));
        } catch (Throwable t) {
            try { obj.put("error", String.valueOf(t.getMessage())); } catch (Throwable ignored) {}
        } finally {
            if (session != null) {
                try { session.closeQuietly(); } catch (Throwable ignored) {}
            }
        }
        return obj;
    }

    private static JSONObject runGigaPass(Context ctx, int idx, String mode, LoadedPack pack, BenchCase bc, byte[] pcm, int durMs, AudioStats st) {
        return runGigaPassTuned(ctx, idx, mode, pack, bc, pcm, durMs, st, "gigaam", false);
    }

    private static JSONObject runGigaPassTuned(Context ctx, int idx, String mode, LoadedPack pack, BenchCase bc,
                                               byte[] pcm, int durMs, AudioStats st,
                                               String engineTag, boolean applyPostFilter) {
        JSONObject obj = baseJson(idx, mode, pack, bc, engineTag, durMs, st);
        long t0 = SystemClock.uptimeMillis();
        try {
            StringBuilder out = new StringBuilder();
            int offset = 0;
            int segs = 0;
            while (offset < pcm.length && !cancelRequested) {
                int end = ReikoGigaAmEngine.findQuietSplitOffset(pcm, offset, GIGA_SLICE_BYTES);
                int len = end - offset;
                if (len < 3200) break;
                byte[] slice = new byte[len];
                System.arraycopy(pcm, offset, slice, 0, len);
                String part = ReikoGigaAmEngine.decodePcm16(ctx, slice, len);
                if (part != null && !part.trim().isEmpty()) {
                    if (out.length() > 0) out.append(' ');
                    out.append(part.trim());
                }
                segs++;
                offset = end;
            }
            long decodeMs = SystemClock.uptimeMillis() - t0;
            obj.put("segments", segs);
            String finalHyp = out.toString().trim();
            if (applyPostFilter && !finalHyp.isEmpty()) {
                finalHyp = ReikoTextCorrector.applyPostFilter(ctx, finalHyp, true);
            }
            fillMetrics(obj, bc, finalHyp, decodeMs, durMs, getProcessPssMb(ctx));
        } catch (Throwable t) {
            try { obj.put("error", String.valueOf(t.getMessage())); } catch (Throwable ignored) {}
        }
        return obj;
    }

    private static JSONObject buildTinyRuPunctFromRaw(
            Context ctx, int stepIdx, String stage, BenchPack pack, BenchCase bc,
            int durMs, AudioStats st, JSONObject rawObj) {
        JSONObject obj = new JSONObject();
        try {
            long t0 = SystemClock.uptimeMillis();
            String rawHyp = rawObj.optString("hypothesis", "");
            String punctHyp = rawHyp.isEmpty() ? "" : ReikoRuPunctEngine.restore(ctx, rawHyp);
            String finalHyp = punctHyp.isEmpty() ? "" : ReikoTextCorrector.applyPostFilter(ctx, punctHyp, true);
            long rpMs = SystemClock.uptimeMillis() - t0;
            long totalMs = rawObj.optLong("elapsed_ms", 0L) + rpMs;
            double rtf = durMs > 0 ? (totalMs / (double) durMs) : 0.0;
            Metrics m = computeMetrics(bc.reference, finalHyp, bc.terms);
            obj.put("step", stepIdx);
            obj.put("stage", stage);
            obj.put("pack_id", pack.packId);
            obj.put("case_id", bc.id);
            obj.put("label", bc.label);
            obj.put("engine", "tiny_rupunct");
            obj.put("elapsed_ms", totalMs);
            obj.put("rupunct_ms", rpMs);
            obj.put("rtf", round3(rtf));
            obj.put("wer_pct", round1(m.wer * 100.0));
            obj.put("cer_pct", round1(m.cer * 100.0));
            obj.put("term_recall_pct", round1(m.termRecall * 100.0));
            obj.put("reference", bc.reference);
            obj.put("hypothesis", finalHyp);
            obj.put("error", "");
        } catch (Throwable t) {
            try {
                obj.put("engine", "tiny_rupunct");
                obj.put("error", t.getMessage() != null ? t.getMessage() : "rupunct_err");
                obj.put("wer_pct", 100.0);
                obj.put("cer_pct", 100.0);
                obj.put("term_recall_pct", -1.0);
            } catch (Throwable ignored) {}
        }
        return obj;
    }

    private static JSONObject buildGigaPostFromRaw(Context ctx, int idx, String mode, LoadedPack pack, BenchCase bc,
                                                   int durMs, AudioStats st, JSONObject rawObj) {
        JSONObject obj = baseJson(idx, mode, pack, bc, "giga_post", durMs, st);
        try {
            obj.put("segments", rawObj.optInt("segments", 1));
            String rawHyp = rawObj.optString("hypothesis", "");
            long t0 = SystemClock.uptimeMillis();
            String postHyp = rawHyp.isEmpty() ? "" : ReikoTextCorrector.applyPostFilter(ctx, rawHyp, true);
            long postMs = SystemClock.uptimeMillis() - t0;
            fillMetrics(obj, bc, postHyp, rawObj.optLong("decode_ms", 0) + postMs, durMs, rawObj.optDouble("ram_pss_mb", 0));
        } catch (Throwable t) {
            try { obj.put("error", String.valueOf(t.getMessage())); } catch (Throwable ignored) {}
        }
        return obj;
    }

    private static byte[] playAndRecordMic(Context ctx, BenchCase bc, ProgressCallback cb, boolean isExternalCast) throws Exception {
        AssetFileDescriptor afd = null;
        MediaPlayer mp = null;
        AudioRecord rec = null;
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            if (bc.externalFile != null) {
                mp.setDataSource(bc.externalFile.getAbsolutePath());
            } else {
                afd = ctx.getAssets().openFd(bc.assetPath);
                mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            }
            mp.prepare();
            final int durMs = Math.max(1000, mp.getDuration());
            final long tailMs = isExternalCast ? 3000L : 800L;
            final long maxWaitMs = isExternalCast ? 4500L : 0L;
            final long startWall = SystemClock.uptimeMillis();
            long endAt = startWall + durMs + tailMs + maxWaitMs;
            boolean syncLocked = !isExternalCast;
            int loudHits = 0;

            int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufSize = Math.max(minBuf * 4, SAMPLE_RATE * 2);
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                rec.release();
                rec = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
            }
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("AudioRecord init failed");
            }

            rec.startRecording();
            Thread.sleep(150L);
            mp.start();

            byte[] buf = new byte[CHUNK_160MS_BYTES];
            long lastUi = 0L;
            while (SystemClock.uptimeMillis() < endAt && !cancelRequested) {
                int read = rec.read(buf, 0, buf.length);
                long now = SystemClock.uptimeMillis();
                if (read > 0) {
                    if (!syncLocked) {
                        int chunkRms = computeChunkRms(buf, read);
                        if (chunkRms >= 420) {
                            loudHits++;
                            if (loudHits >= 2) {
                                syncLocked = true;
                                endAt = now + durMs + tailMs;
                                bos.write(buf, 0, read);
                            }
                        } else {
                            loudHits = 0;
                        }
                        if (!syncLocked && (now - startWall) >= maxWaitMs) {
                            syncLocked = true;
                            endAt = now + durMs + tailMs;
                            bos.write(buf, 0, read);
                        }
                    } else {
                        bos.write(buf, 0, read);
                    }
                }
                if (now - lastUi >= 1000L) {
                    lastUi = now;
                    String stageLabel = isExternalCast ? "Этап В (ТВ/Cast → микр.)" : "Этап Б (динамик → микр.)";
                    if (!syncLocked) {
                        int w = (int) ((now - startWall) / 1000L);
                        postProgress(cb, stageLabel + ": " + bc.label + "\nОжидание звука с ТВ… (" + w + " с)");
                    } else {
                        int totalS = (int) ((durMs + tailMs) / 1000L);
                        int remS = (int) Math.max(0L, (endAt - now) / 1000L);
                        postProgress(cb, stageLabel + ": " + bc.label + "\nЗапись: " + (totalS - remS) + " / " + totalS + " с");
                    }
                }
            }
            return bos.toByteArray();
        } finally {
            if (afd != null) {
                try { afd.close(); } catch (Throwable ignored) {}
            }
            if (mp != null) {
                try { if (mp.isPlaying()) mp.stop(); } catch (Throwable ignored) {}
                try { mp.release(); } catch (Throwable ignored) {}
            }
            if (rec != null) {
                try { rec.stop(); } catch (Throwable ignored) {}
                try { rec.release(); } catch (Throwable ignored) {}
            }
        }
    }

    public static Uri saveAndBuildZip(Context ctx, BenchResult result) throws IOException {
        if (result == null) return null;
        String baseRel = Environment.DIRECTORY_DOWNLOADS + "/ReikoBench/" + result.folderLabel;
        String zipRel = Environment.DIRECTORY_DOWNLOADS + "/ReikoBench";
        String zipName = "ReikoBench_" + result.folderLabel + ".zip";

        ByteArrayOutputStream zipBos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipBos)) {
            for (Map.Entry<String, byte[]> e : result.files.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        byte[] zipBytes = zipBos.toByteArray();

        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = ctx.getContentResolver();
            for (Map.Entry<String, byte[]> e : result.files.entrySet()) {
                String relPath = e.getKey();
                int slash = relPath.lastIndexOf('/');
                String subDir = slash >= 0 ? baseRel + "/" + relPath.substring(0, slash) : baseRel;
                String fName = slash >= 0 ? relPath.substring(slash + 1) : relPath;
                String mime = fName.endsWith(".json") ? "application/json"
                        : fName.endsWith(".csv") ? "text/csv"
                        : fName.endsWith(".wav") ? "audio/wav" : "text/plain";
                writeMediaStoreFile(cr, subDir, fName, mime, e.getValue());
            }
            Uri zipUri = writeMediaStoreFile(cr, zipRel, zipName, "application/zip", zipBytes);
            result.savedZipUri = zipUri;
            return zipUri;
        } else {
            File dir = new File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "ReikoBench/" + result.folderLabel);
            for (Map.Entry<String, byte[]> e : result.files.entrySet()) {
                File f = new File(dir, e.getKey());
                File p = f.getParentFile();
                if (p != null) p.mkdirs();
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    fos.write(e.getValue());
                }
            }
            File zipFile = new File(dir.getParentFile(), zipName);
            try (FileOutputStream fos = new FileOutputStream(zipFile)) {
                fos.write(zipBytes);
            }
            Uri uri = Uri.fromFile(zipFile);
            result.savedZipUri = uri;
            return uri;
        }
    }

    public static void shareZip(Context ctx, Uri zipUri, String summaryText) {
        if (zipUri == null) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_STREAM, zipUri);
        intent.putExtra(Intent.EXTRA_SUBJECT, "ReikoBench 29.40-BENCH");
        intent.putExtra(Intent.EXTRA_TEXT, summaryText != null ? summaryText : "ReikoBench 29.40-BENCH");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(Intent.createChooser(intent, "Поделиться отчётом ReikoBench ZIP"));
    }

    private static Uri writeMediaStoreFile(ContentResolver cr, String relDir, String fileName, String mime, byte[] data) throws IOException {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
        cv.put(MediaStore.Downloads.MIME_TYPE, mime);
        cv.put(MediaStore.Downloads.RELATIVE_PATH, relDir);
        Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) {
            throw new IOException("MediaStore insert returned null for " + fileName);
        }
        try (OutputStream os = cr.openOutputStream(uri)) {
            if (os == null) throw new IOException("openOutputStream returned null");
            os.write(data);
        }
        return uri;
    }

    private static JSONObject baseJson(int idx, String mode, LoadedPack pack, BenchCase bc, String engine, int durMs, AudioStats st) {
        JSONObject o = new JSONObject();
        try {
            o.put("idx", idx);
            o.put("mode", mode);
            o.put("pack_id", pack.packId);
            o.put("pack_source", pack.sourceKind);
            o.put("case_id", bc.id);
            o.put("label", bc.label);
            o.put("category", bc.category);
            o.put("speaker", bc.speaker);
            o.put("style", bc.style);
            o.put("engine", engine);
            o.put("dur_ms", durMs);
            o.put("rms_avg", st.rmsAvg);
            o.put("peak_abs", st.peakAbs);
            o.put("silent_ratio", Math.round(st.silentRatio * 1000.0) / 1000.0);
            o.put("ref_text", bc.refText);
            o.put("target_terms", new JSONArray(bc.targetTerms));
            o.put("negative_controls", new JSONArray(bc.negativeControls));
        } catch (Throwable ignored) {}
        return o;
    }

    private static void fillMetrics(JSONObject o, BenchCase bc, String hyp, long decodeMs, int durMs, double ramMb) {
        try {
            String safeHyp = hyp == null ? "" : hyp.trim();
            String ref = bc.refText == null ? "" : bc.refText;
            double wer = ref.isEmpty() ? -1.0 : computeWerPct(ref, safeHyp);
            double cer = ref.isEmpty() ? -1.0 : computeCerPct(ref, safeHyp);
            double rtf = durMs > 0 ? ((double) decodeMs / (double) durMs) : 0.0;

            String normHyp = normalizeText(safeHyp);
            JSONArray missedTerms = new JSONArray();
            for (String term : bc.targetTerms) {
                String nt = normalizeText(term);
                if (!nt.isEmpty() && !normHyp.contains(nt)) {
                    missedTerms.put(term);
                }
            }

            o.put("hyp_text", safeHyp);
            o.put("decode_ms", decodeMs);
            o.put("rtf", Math.round(rtf * 1000.0) / 1000.0);
            o.put("wer_pct", wer < 0 ? -1.0 : Math.round(wer * 100.0) / 100.0);
            o.put("cer_pct", cer < 0 ? -1.0 : Math.round(cer * 100.0) / 100.0);
            int totalTerms = bc.targetTerms != null ? bc.targetTerms.size() : 0;
            double termRecall = totalTerms > 0
                    ? Math.round(((double) (totalTerms - missedTerms.length()) * 1000.0) / totalTerms) / 10.0
                    : 100.0;
            o.put("term_recall_pct", termRecall);
            o.put("missed_terms", missedTerms);
            o.put("missed_terms_count", missedTerms.length());
            o.put("ram_pss_mb", Math.round(ramMb * 10.0) / 10.0);
            o.put("error", "");
        } catch (Throwable ignored) {}
    }

    private static void addEntry(List<JSONObject> entries, Map<String, byte[]> files, StringBuilder csv,
                                 JSONObject o, int idx, String mode, String packId, BenchCase bc, String engine) {
        entries.add(o);
        String name = String.format(Locale.US, "runs/%02d_%s_%s_%s.json", idx, mode, bc.id, engine);
        files.put(name, o.toString().getBytes(StandardCharsets.UTF_8));
        csv.append(String.format(Locale.US, "%d,%s,%s,%s,%s,%s,%d,%d,%.3f,%.2f,%.2f,%.1f,%d,%d,%d,%.3f,%.1f,%s\n",
                idx, mode, packId.replace(',', '_'), bc.id, bc.category.replace(',', '_'), engine,
                o.optInt("dur_ms"), o.optLong("decode_ms"), o.optDouble("rtf", 0),
                o.optDouble("wer_pct", -1), o.optDouble("cer_pct", -1),
                o.optDouble("term_recall_pct", -1.0),
                o.optInt("missed_terms_count", 0),
                o.optInt("rms_avg"), o.optInt("peak_abs"), o.optDouble("silent_ratio", 0),
                o.optDouble("ram_pss_mb", 0),
                o.optString("error", "").replace(',', ';').replace('\n', ' ')));
    }

    private static void recordError(List<JSONObject> entries, Map<String, byte[]> files, StringBuilder csv,
                                    int idx, String mode, LoadedPack pack, BenchCase bc, String engine, String err) {
        JSONObject o = baseJson(idx, mode, pack, bc, engine, 0, new AudioStats(0, 0, 1.0));
        try {
            o.put("error", String.valueOf(err));
            o.put("term_recall_pct", -1.0);
        } catch (Throwable ignored) {}
        addEntry(entries, files, csv, o, idx, mode, pack.packId, bc, engine);
    }

    private static void postProgress(ProgressCallback cb, String text) {
        if (cb == null) return;
        MAIN.post(() -> cb.onProgress(text));
    }

    private static byte[] readAssetBytes(Context ctx, String assetPath) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (InputStream is = ctx.getAssets().open(assetPath)) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = is.read(buf)) != -1) {
                bos.write(buf, 0, r);
            }
        }
        return bos.toByteArray();
    }

    private static byte[] readFileBytes(File f) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = fis.read(buf)) != -1) {
                bos.write(buf, 0, r);
            }
        }
        return bos.toByteArray();
    }

    private static byte[] loadWavPcm16(Context ctx, BenchCase bc) throws IOException {
        byte[] wav = (bc.externalFile != null)
                ? readFileBytes(bc.externalFile)
                : readAssetBytes(ctx, bc.assetPath);
        int pos = 12;
        while (pos + 8 <= wav.length) {
            String chunkId = new String(wav, pos, 4, StandardCharsets.US_ASCII);
            int chunkSize = (wav[pos + 4] & 0xFF)
                    | ((wav[pos + 5] & 0xFF) << 8)
                    | ((wav[pos + 6] & 0xFF) << 16)
                    | ((wav[pos + 7] & 0xFF) << 24);
            pos += 8;
            if ("data".equals(chunkId)) {
                int len = Math.max(0, Math.min(chunkSize, wav.length - pos));
                byte[] pcm = new byte[len];
                System.arraycopy(wav, pos, pcm, 0, len);
                return pcm;
            }
            pos += Math.max(0, chunkSize);
            if ((chunkSize & 1) == 1) pos++;
        }
        if (wav.length > 44) {
            byte[] pcm = new byte[wav.length - 44];
            System.arraycopy(wav, 44, pcm, 0, pcm.length);
            return pcm;
        }
        return new byte[0];
    }

    private static final class AudioStats {
        final int rmsAvg;
        final int peakAbs;
        final double silentRatio;

        AudioStats(int rmsAvg, int peakAbs, double silentRatio) {
            this.rmsAvg = rmsAvg;
            this.peakAbs = peakAbs;
            this.silentRatio = silentRatio;
        }
    }

    private static AudioStats computeStats(byte[] pcm) {
        if (pcm == null || pcm.length < 2) return new AudioStats(0, 0, 1.0);
        int n = pcm.length / 2;
        double sumSq = 0.0;
        int peak = 0;
        int silent = 0;
        for (int i = 0; i < n; i++) {
            int s = (short) ((pcm[i * 2] & 0xFF) | (pcm[i * 2 + 1] << 8));
            int a = Math.abs(s);
            if (a > peak) peak = a;
            if (a < 250) silent++;
            sumSq += (double) s * s;
        }
        return new AudioStats((int) Math.sqrt(sumSq / n), peak, (double) silent / n);
    }

    private static int computeChunkRms(byte[] buf, int len) {
        int n = len / 2;
        if (n <= 0) return 0;
        double sumSq = 0.0;
        for (int i = 0; i < n; i++) {
            int s = (short) ((buf[i * 2] & 0xFF) | (buf[i * 2 + 1] << 8));
            sumSq += (double) s * s;
        }
        return (int) Math.sqrt(sumSq / n);
    }

    private static byte[] encodeWav8kMonoFromPcm16k(byte[] pcm16k) {
        int samples16k = pcm16k.length / 2;
        int samples8k = samples16k / 2;
        int dataBytes = samples8k * 2;
        byte[] out = new byte[44 + dataBytes];
        out[0] = 'R'; out[1] = 'I'; out[2] = 'F'; out[3] = 'F';
        putLeInt(out, 4, 36 + dataBytes);
        out[8] = 'W'; out[9] = 'A'; out[10] = 'V'; out[11] = 'E';
        out[12] = 'f'; out[13] = 'm'; out[14] = 't'; out[15] = ' ';
        putLeInt(out, 16, 16);
        putLeShort(out, 20, 1);
        putLeShort(out, 22, 1);
        putLeInt(out, 24, 8000);
        putLeInt(out, 28, 16000);
        putLeShort(out, 32, 2);
        putLeShort(out, 34, 16);
        out[36] = 'd'; out[37] = 'a'; out[38] = 't'; out[39] = 'a';
        putLeInt(out, 40, dataBytes);
        for (int i = 0; i < samples8k; i++) {
            int idx0 = i * 4;
            int idx1 = idx0 + 2;
            short s0 = (short) ((pcm16k[idx0] & 0xFF) | (pcm16k[idx0 + 1] << 8));
            short s1 = (short) ((pcm16k[idx1] & 0xFF) | (pcm16k[idx1 + 1] << 8));
            short avg = (short) ((s0 + s1) / 2);
            out[44 + i * 2] = (byte) (avg & 0xFF);
            out[44 + i * 2 + 1] = (byte) ((avg >> 8) & 0xFF);
        }
        return out;
    }

    private static void putLeInt(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
        b[off + 2] = (byte) ((v >> 16) & 0xFF);
        b[off + 3] = (byte) ((v >> 24) & 0xFF);
    }

    private static void putLeShort(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
    }

    private static double getProcessPssMb(Context ctx) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return 0.0;
            android.os.Debug.MemoryInfo[] mi = am.getProcessMemoryInfo(new int[]{android.os.Process.myPid()});
            if (mi != null && mi.length > 0) {
                return mi[0].getTotalPss() / 1024.0;
            }
        } catch (Throwable ignored) {}
        return 0.0;
    }

    private static String normalizeText(String s) {
        if (s == null) return "";
        String lower = s.toLowerCase(new Locale("ru", "RU")).replace('ё', 'е');
        StringBuilder sb = new StringBuilder(lower.length());
        boolean lastSpace = true;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
                lastSpace = false;
            } else if (!lastSpace) {
                sb.append(' ');
                lastSpace = true;
            }
        }
        return sb.toString().trim();
    }

    private static double computeWerPct(String ref, String hyp) {
        String nr = normalizeText(ref);
        String nh = normalizeText(hyp);
        String[] rw = nr.isEmpty() ? new String[0] : nr.split(" ");
        String[] hw = nh.isEmpty() ? new String[0] : nh.split(" ");
        if (rw.length == 0) return hw.length == 0 ? 0.0 : 100.0;
        int dist = levenshtein(rw, hw);
        return (100.0 * dist) / rw.length;
    }

    private static double computeCerPct(String ref, String hyp) {
        String nr = normalizeText(ref).replace(" ", "");
        String nh = normalizeText(hyp).replace(" ", "");
        if (nr.isEmpty()) return nh.isEmpty() ? 0.0 : 100.0;
        int n = nr.length(), m = nh.length();
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            char rc = nr.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                int cost = (rc == nh.charAt(j - 1)) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev; prev = cur; cur = tmp;
        }
        return (100.0 * prev[m]) / n;
    }

    private static int levenshtein(String[] a, String[] b) {
        int n = a.length, m = b.length;
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            for (int j = 1; j <= m; j++) {
                int cost = a[i - 1].equals(b[j - 1]) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev; prev = cur; cur = tmp;
        }
        return prev[m];
    }
}
