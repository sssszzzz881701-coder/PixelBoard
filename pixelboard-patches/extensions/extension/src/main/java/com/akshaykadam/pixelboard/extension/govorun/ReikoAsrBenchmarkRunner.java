package com.akshaykadam.pixelboard.extension.govorun;

import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 29.33-BENCH: Automated self-benchmark runner comparing TinyASR vs GigaAM-v4.
 * Supports:
 *  - Mode A: Direct PCM16 replay (zero room noise, zero AEC).
 *  - Mode B: Speaker -> Mic replay (measures real device acoustics & AEC).
 *  - Saves separate JSON per run + summary.txt/csv + mic 8kHz WAV + complete ZIP
 *    into Downloads/ReikoBench/<timestamp>/ via MediaStore.Downloads.
 */
public final class ReikoAsrBenchmarkRunner {
    public static final int MODE_A_ONLY = 1;
    public static final int MODE_B_ONLY = 2;
    public static final int MODE_ALL = 3;

    private static final int SAMPLE_RATE = 16000;
    private static final int CHUNK_160MS_BYTES = 5120; // 160 ms @ 16kHz PCM16 mono
    private static final int GIGA_SLICE_BYTES = 22 * SAMPLE_RATE * 2; // 22 s slices like cold conveyor

    private static final String REF_SHORT =
            "По-видимому, в 2026 году локальное транскрибирование речи на смартфоне вышло на новый уровень. "
                    + "Какая модель точнее воспроизведёт сложную фразу: сверхлёгкий TinyASR или тяжёлый GigaAM? "
                    + "Я мог бы продиктовать текст из 157 символов в течение трёх секунд, но вследствие сбоя буфера "
                    + "синхронизирующийся JSON-манифест иногда путает слова: вместо «промок» пишет «мог», а вместо "
                    + "«воспроизведёт» — «вас произведёт». Проверим, как ReiPixelBoard обработает три термина: "
                    + "hotwords, квантование INT8 и экспорт WAV на 8 килогерц — за 436 миллисекунд или дольше? "
                    + "Контрольное слово: маяк.";

    private static final String REF_LONG =
            "По-видимому, в 2026 году локальное транскрибирование речи на смартфоне вышло на новый уровень. "
                    + "Какая модель точнее воспроизведёт сложную фразу: сверхлёгкий TinyASR или тяжёлый GigaAM? "
                    + "Я мог бы продиктовать отрывок из 157 символов в течение трёх секунд, но вследствие сбоя буфера "
                    + "синхронизирующийся JSON-манифест иногда путает омофоны: вместо «промок» пишет «мог», а вместо "
                    + "«воспроизведёт» — «вас произведёт». Кстати, несмотря на объём модели в 248 мегабайт, "
                    + "холодный конвейер должен проснуться ровно к 55-й секунде, так же, как и в предыдущем тесте, "
                    + "чтобы не потерять ни одного нерасшифрованного слога на стыке сегментов. Проверим три термина: "
                    + "hotwords, квантование INT8 и экспорт WAV на 8 килогерц. "
                    + "А теперь — короткий ритмичный стих для проверки слуха на стыке пятидесяти пяти секунд: "
                    + "Сквозь стеклянный шёпот клавиш, где не гаснет синий спектр, взгромоздившись на регистры, "
                    + "мчится тихий телеграф: шифр скользит по крошкам эха, не споткнувшись о предел, чтобы каждый "
                    + "звук упрямый точно в строчку залетел. И финальный вопрос: кто справился точнее — быстрый "
                    + "поток, двухпроходный конвейер или живая диктовка? Контрольное слово: горизонт.";

    public static final class BenchCase {
        public final String id;
        public final String assetPath;
        public final String label;
        public final String refText;

        BenchCase(String id, String assetPath, String label, String refText) {
            this.id = id;
            this.assetPath = assetPath;
            this.label = label;
            this.refText = refText;
        }
    }

    private static final BenchCase[] CASES = new BenchCase[]{
            new BenchCase("short_male", "bench/short_male.wav", "Короткий (М, ~40 с)", REF_SHORT),
            new BenchCase("short_female", "bench/short_female.wav", "Короткий (Ж, ~46 с)", REF_SHORT),
            new BenchCase("long_male", "bench/long_male.wav", "Длинный (М, ~85 с)", REF_LONG),
            new BenchCase("long_female", "bench/long_female.wav", "Длинный (Ж, ~93 с)", REF_LONG),
    };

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

    public static boolean startBenchmark(final Context ctx, final int mode, final ProgressCallback cb) {
        if (!RUNNING.compareAndSet(false, true)) {
            return false;
        }
        cancelRequested = false;
        final Context appCtx = ctx.getApplicationContext();

        new Thread(() -> {
            String ts = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
            String folderName = "29.33_BENCH_" + ts;
            List<JSONObject> entries = new ArrayList<>();
            Map<String, byte[]> outFiles = new LinkedHashMap<>();
            StringBuilder summary = new StringBuilder();
            StringBuilder csv = new StringBuilder();
            csv.append("idx,mode,case_id,engine,dur_ms,decode_ms,rtf,wer_pct,cer_pct,rms_avg,peak_abs,silent_ratio,ram_mb,error\n");

            int stepIdx = 0;
            boolean tinyReady = ReikoTinyAsrEngine.isNativeAvailable() && ReikoTinyAsrManager.isModelReady(appCtx);
            boolean gigaReady = ReikoGigaAmEngine.isRuntimeAvailable() && ReikoGigaAmManager.isModelReady(appCtx);

            postProgress(cb, "Старт авто-бенчмарка 29.33-BENCH…\nTinyASR готов: " + tinyReady + " | GigaAM-v4 готов: " + gigaReady);

            try {
                // Stage A: Direct PCM16 replay (clean signal, no AEC, no room noise)
                if ((mode == MODE_A_ONLY || mode == MODE_ALL) && !cancelRequested) {
                    for (BenchCase bc : CASES) {
                        if (cancelRequested) break;
                        postProgress(cb, "Этап А (прямой PCM16): загрузка " + bc.label + "…");
                        byte[] pcm;
                        try {
                            pcm = loadWavPcm16FromAssets(appCtx, bc.assetPath);
                        } catch (Throwable t) {
                            stepIdx++;
                            recordError(entries, outFiles, csv, stepIdx, "A_direct", bc, "asset", t.getMessage());
                            continue;
                        }
                        int durMs = (int) ((pcm.length / 2L) * 1000L / SAMPLE_RATE);
                        AudioStats st = computeStats(pcm);

                        if (tinyReady && !cancelRequested) {
                            stepIdx++;
                            postProgress(cb, "Этап А [" + stepIdx + "]: " + bc.label + " → TinyASR…");
                            JSONObject obj = runTinyPass(appCtx, stepIdx, "A_direct", bc, pcm, durMs, st);
                            addEntry(entries, outFiles, csv, obj, stepIdx, "A_direct", bc.id, "tinyasr");
                        }
                        if (gigaReady && !cancelRequested) {
                            stepIdx++;
                            postProgress(cb, "Этап А [" + stepIdx + "]: " + bc.label + " → GigaAM-v4…");
                            JSONObject obj = runGigaPass(appCtx, stepIdx, "A_direct", bc, pcm, durMs, st);
                            addEntry(entries, outFiles, csv, obj, stepIdx, "A_direct", bc.id, "gigaam");
                        }
                    }
                }

                // Stage B: Real Speaker -> Mic replay (measures OnePlus 15 speaker, body & AEC)
                if ((mode == MODE_B_ONLY || mode == MODE_ALL) && !cancelRequested) {
                    for (BenchCase bc : CASES) {
                        if (cancelRequested) break;
                        postProgress(cb, "Этап Б (динамик → микрофон): подготовка " + bc.label + "…\nУбери палец с микрофона!");
                        try { Thread.sleep(1000L); } catch (InterruptedException ignored) {}
                        if (cancelRequested) break;

                        byte[] micPcm;
                        try {
                            micPcm = playAndRecordMic(appCtx, bc, cb);
                        } catch (Throwable t) {
                            stepIdx++;
                            recordError(entries, outFiles, csv, stepIdx, "B_mic", bc, "record", t.getMessage());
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
                            JSONObject obj = runTinyPass(appCtx, stepIdx, "B_mic", bc, micPcm, durMs, st);
                            addEntry(entries, outFiles, csv, obj, stepIdx, "B_mic", bc.id, "tinyasr");
                        }
                        if (gigaReady && !cancelRequested) {
                            stepIdx++;
                            postProgress(cb, "Этап Б [" + stepIdx + "]: микрофон " + bc.label + " → GigaAM-v4…");
                            JSONObject obj = runGigaPass(appCtx, stepIdx, "B_mic", bc, micPcm, durMs, st);
                            addEntry(entries, outFiles, csv, obj, stepIdx, "B_mic", bc.id, "gigaam");
                        }
                    }
                }
            } finally {
                RUNNING.set(false);
            }

            summary.append("=== REIPIXELBOARD 29.33-BENCH ===\n");
            summary.append("Папка: Downloads/ReikoBench/").append(folderName).append("/\n");
            summary.append("Устройство: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                    .append(" (Android ").append(Build.VERSION.RELEASE).append(", SDK ").append(Build.VERSION.SDK_INT).append(")\n");
            summary.append("TinyASR: ").append(tinyReady).append(" | GigaAM-v4: ").append(gigaReady).append("\n");
            summary.append("Статус: ").append(cancelRequested ? "ПРЕРВАНО" : "ГОТОВО").append(" | Прогонов: ").append(entries.size()).append("\n\n");
            for (JSONObject o : entries) {
                summary.append(String.format(Locale.US,
                        "#%02d [%s] %s · %s → WER=%.1f%% CER=%.1f%% | %d мс (RTF=%.2f) | RMS=%d Peak=%d | %s\n",
                        o.optInt("idx"), o.optString("mode"), o.optString("case_id"), o.optString("engine"),
                        o.optDouble("wer_pct", -1), o.optDouble("cer_pct", -1),
                        o.optLong("decode_ms", 0), o.optDouble("rtf", 0),
                        o.optInt("rms_avg", 0), o.optInt("peak_abs", 0),
                        o.optString("error", "").isEmpty() ? "OK" : "ERR: " + o.optString("error")));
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

    private static JSONObject runTinyPass(Context ctx, int idx, String mode, BenchCase bc, byte[] pcm, int durMs, AudioStats st) {
        JSONObject obj = baseJson(idx, mode, bc, "tinyasr", durMs, st);
        long t0 = SystemClock.uptimeMillis();
        ReikoTinyAsrEngine.Session session = null;
        try {
            session = ReikoTinyAsrEngine.Session.open(ctx, "ru");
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
            fillMetrics(obj, bc.refText, text, decodeMs, durMs, getProcessPssMb(ctx));
        } catch (Throwable t) {
            try { obj.put("error", String.valueOf(t.getMessage())); } catch (Throwable ignored) {}
        } finally {
            if (session != null) {
                try { session.closeQuietly(); } catch (Throwable ignored) {}
            }
        }
        return obj;
    }

    private static JSONObject runGigaPass(Context ctx, int idx, String mode, BenchCase bc, byte[] pcm, int durMs, AudioStats st) {
        JSONObject obj = baseJson(idx, mode, bc, "gigaam", durMs, st);
        long t0 = SystemClock.uptimeMillis();
        try {
            StringBuilder out = new StringBuilder();
            int offset = 0;
            int segs = 0;
            while (offset < pcm.length && !cancelRequested) {
                int len = Math.min(GIGA_SLICE_BYTES, pcm.length - offset);
                if (len < 3200) break;
                byte[] slice = new byte[len];
                System.arraycopy(pcm, offset, slice, 0, len);
                String part = ReikoGigaAmEngine.decodePcm16(ctx, slice, len);
                if (part != null && !part.trim().isEmpty()) {
                    if (out.length() > 0) out.append(' ');
                    out.append(part.trim());
                }
                segs++;
                offset += len;
            }
            long decodeMs = SystemClock.uptimeMillis() - t0;
            obj.put("segments", segs);
            fillMetrics(obj, bc.refText, out.toString().trim(), decodeMs, durMs, getProcessPssMb(ctx));
        } catch (Throwable t) {
            try { obj.put("error", String.valueOf(t.getMessage())); } catch (Throwable ignored) {}
        }
        return obj;
    }

    private static byte[] playAndRecordMic(Context ctx, BenchCase bc, ProgressCallback cb) throws Exception {
        AssetFileDescriptor afd = ctx.getAssets().openFd(bc.assetPath);
        MediaPlayer mp = null;
        AudioRecord rec = null;
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            mp.prepare();
            final int durMs = Math.max(1000, mp.getDuration());
            final long endAt = SystemClock.uptimeMillis() + durMs + 800L;

            int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufSize = Math.max(minBuf * 4, SAMPLE_RATE * 2); // >= 1s buffer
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
                if (read > 0) {
                    bos.write(buf, 0, read);
                }
                long now = SystemClock.uptimeMillis();
                if (now - lastUi >= 1000L) {
                    lastUi = now;
                    int elapsed = (int) ((durMs + 800L - Math.max(0L, endAt - now)) / 1000L);
                    int total = (durMs + 800) / 1000;
                    postProgress(cb, "Этап Б (динамик → микрофон): " + bc.label + "\nЗапись: " + elapsed + " / " + total + " с");
                }
            }
            return bos.toByteArray();
        } finally {
            try { afd.close(); } catch (Throwable ignored) {}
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

        // Build ZIP bytes in memory (typically 3-6 MB total for 8kHz mic WAVs + JSON/TXT/CSV)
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
            // Save individual files in Downloads/ReikoBench/<folder>/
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
            // Save ZIP in Downloads/ReikoBench/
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
        intent.putExtra(Intent.EXTRA_SUBJECT, "ReikoBench 29.33");
        intent.putExtra(Intent.EXTRA_TEXT, summaryText != null ? summaryText : "ReikoBench 29.33");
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

    private static JSONObject baseJson(int idx, String mode, BenchCase bc, String engine, int durMs, AudioStats st) {
        JSONObject o = new JSONObject();
        try {
            o.put("idx", idx);
            o.put("mode", mode);
            o.put("case_id", bc.id);
            o.put("label", bc.label);
            o.put("engine", engine);
            o.put("dur_ms", durMs);
            o.put("rms_avg", st.rmsAvg);
            o.put("peak_abs", st.peakAbs);
            o.put("silent_ratio", Math.round(st.silentRatio * 1000.0) / 1000.0);
            o.put("ref_text", bc.refText);
        } catch (Throwable ignored) {}
        return o;
    }

    private static void fillMetrics(JSONObject o, String ref, String hyp, long decodeMs, int durMs, double ramMb) {
        try {
            String safeHyp = hyp == null ? "" : hyp.trim();
            double wer = computeWerPct(ref, safeHyp);
            double cer = computeCerPct(ref, safeHyp);
            double rtf = durMs > 0 ? ((double) decodeMs / (double) durMs) : 0.0;
            o.put("hyp_text", safeHyp);
            o.put("decode_ms", decodeMs);
            o.put("rtf", Math.round(rtf * 1000.0) / 1000.0);
            o.put("wer_pct", Math.round(wer * 100.0) / 100.0);
            o.put("cer_pct", Math.round(cer * 100.0) / 100.0);
            o.put("ram_pss_mb", Math.round(ramMb * 10.0) / 10.0);
            o.put("error", "");
        } catch (Throwable ignored) {}
    }

    private static void addEntry(List<JSONObject> entries, Map<String, byte[]> files, StringBuilder csv,
                                 JSONObject o, int idx, String mode, String caseId, String engine) {
        entries.add(o);
        String name = String.format(Locale.US, "runs/%02d_%s_%s_%s.json", idx, mode, caseId, engine);
        files.put(name, o.toString().getBytes(StandardCharsets.UTF_8));
        csv.append(String.format(Locale.US, "%d,%s,%s,%s,%d,%d,%.3f,%.2f,%.2f,%d,%d,%.3f,%.1f,%s\n",
                idx, mode, caseId, engine,
                o.optInt("dur_ms"), o.optLong("decode_ms"), o.optDouble("rtf", 0),
                o.optDouble("wer_pct", -1), o.optDouble("cer_pct", -1),
                o.optInt("rms_avg"), o.optInt("peak_abs"), o.optDouble("silent_ratio", 0),
                o.optDouble("ram_pss_mb", 0),
                o.optString("error", "").replace(',', ';').replace('\n', ' ')));
    }

    private static void recordError(List<JSONObject> entries, Map<String, byte[]> files, StringBuilder csv,
                                    int idx, String mode, BenchCase bc, String engine, String err) {
        JSONObject o = baseJson(idx, mode, bc, engine, 0, new AudioStats(0, 0, 1.0));
        try { o.put("error", String.valueOf(err)); } catch (Throwable ignored) {}
        addEntry(entries, files, csv, o, idx, mode, bc.id, engine);
    }

    private static void postProgress(ProgressCallback cb, String text) {
        if (cb == null) return;
        MAIN.post(() -> cb.onProgress(text));
    }

    private static byte[] loadWavPcm16FromAssets(Context ctx, String assetPath) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (InputStream is = ctx.getAssets().open(assetPath)) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = is.read(buf)) != -1) {
                bos.write(buf, 0, r);
            }
        }
        byte[] wav = bos.toByteArray();
        // Parse RIFF/WAVE chunks cleanly to locate "data" chunk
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

    private static byte[] encodeWav8kMonoFromPcm16k(byte[] pcm16k) {
        int samples16k = pcm16k.length / 2;
        int samples8k = samples16k / 2;
        int dataBytes = samples8k * 2;
        byte[] out = new byte[44 + dataBytes];
        // RIFF header
        out[0] = 'R'; out[1] = 'I'; out[2] = 'F'; out[3] = 'F';
        putLeInt(out, 4, 36 + dataBytes);
        out[8] = 'W'; out[9] = 'A'; out[10] = 'V'; out[11] = 'E';
        out[12] = 'f'; out[13] = 'm'; out[14] = 't'; out[15] = ' ';
        putLeInt(out, 16, 16);
        putLeShort(out, 20, 1); // PCM
        putLeShort(out, 22, 1); // mono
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
