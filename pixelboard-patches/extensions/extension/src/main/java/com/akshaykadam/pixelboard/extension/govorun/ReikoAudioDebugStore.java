package com.akshaykadam.pixelboard.extension.govorun;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Opt-in audio quality & transcription debug recorder (OFF by default).
 * When enabled in Settings:
 * - Downsamples 16 kHz mono 16-bit PCM -> 8 kHz mono 16-bit WAV (~16 KB/sec).
 * - Keeps a ring buffer of the last 8 recordings in Device-Protected Storage.
 * - Saves manifest.jsonl with RMS avg/peak, silent_ratio, duration_ms, and recognized_text.
 * - Exports everything (WAVs + manifest.jsonl + telemetry log) into Downloads/ as a single .zip
 *   via MediaStore (zero extra storage permissions, zero FileProvider manifest edits).
 */
public final class ReikoAudioDebugStore {
    private static final String FLAG_FILE = "reiko_audio_debug_enabled.txt";
    private static final String DIR_NAME = "reiko_audio_debug";
    private static final String MANIFEST_NAME = "manifest.jsonl";
    private static final int MAX_FILES = 30;
    private static final long DEFAULT_TTL_MS = 48L * 60L * 60L * 1000L;
    private static final Object LOCK = new Object();

    private ReikoAudioDebugStore() {}

    private static Context deCtx(Context ctx) {
        if (ctx == null) return null;
        Context app = ctx.getApplicationContext();
        Context base = app != null ? app : ctx;
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                Context de = base.createDeviceProtectedStorageContext();
                if (de != null) return de;
            } catch (Throwable ignored) {}
        }
        return base;
    }

    private static File flagFile(Context ctx) {
        Context de = deCtx(ctx);
        if (de == null || de.getFilesDir() == null) return null;
        return new File(de.getFilesDir(), FLAG_FILE);
    }

    private static File debugDir(Context ctx) {
        Context de = deCtx(ctx);
        if (de == null || de.getFilesDir() == null) return null;
        File d = new File(de.getFilesDir(), DIR_NAME);
        if (!d.exists()) {
            try { d.mkdirs(); } catch (Throwable ignored) {}
        }
        return d;
    }

    public static boolean isEnabled(Context ctx) {
        try {
            File f = flagFile(ctx);
            if (f == null || !f.exists()) return false;
            byte[] buf = new byte[8];
            FileInputStream fis = new FileInputStream(f);
            try {
                int n = fis.read(buf);
                if (n > 0) {
                    return "1".equals(new String(buf, 0, n, StandardCharsets.UTF_8).trim());
                }
            } finally {
                try { fis.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static void setEnabled(Context ctx, boolean enabled) {
        try {
            File f = flagFile(ctx);
            if (f == null) return;
            FileOutputStream fos = new FileOutputStream(f, false);
            try {
                fos.write((enabled ? "1" : "0").getBytes(StandardCharsets.UTF_8));
                fos.flush();
            } finally {
                try { fos.close(); } catch (Throwable ignored) {}
            }
            if (ctx != null) {
                ReikoVoiceLogger.log(ctx, "AUDIO_DBG", "enabled=" + enabled);
            }
        } catch (Throwable ignored) {}
    }

    private static void pruneExpiredLocked(File dir, long nowMs) {
        if (dir == null || !dir.exists()) return;
        long cutoffMs = nowMs - DEFAULT_TTL_MS;
        java.util.HashSet<String> deleted = new java.util.HashSet<String>();
        File[] wavs = listWavFiles(dir);
        if (wavs != null) {
            for (File w : wavs) {
                if (w.lastModified() < cutoffMs) {
                    if (w.delete()) {
                        deleted.add(w.getName());
                    }
                }
            }
        }
        if (!deleted.isEmpty()) {
            File manifest = new File(dir, MANIFEST_NAME);
            List<String> lines = readLines(manifest);
            List<String> kept = new ArrayList<String>(lines.size());
            for (String line : lines) {
                try {
                    String wav = new JSONObject(line).optString("wav", "");
                    if (!deleted.contains(wav)) kept.add(line);
                } catch (Throwable ignored) {}
            }
            writeLines(manifest, kept);
        }
    }

    public static int getSavedCount(Context ctx) {
        synchronized (LOCK) {
            File d = debugDir(ctx);
            if (d == null || !d.exists()) return 0;
            pruneExpiredLocked(d, System.currentTimeMillis());
            File[] wavs = listWavFiles(d);
            return wavs == null ? 0 : wavs.length;
        }
    }

    public static void clear(Context ctx) {
        synchronized (LOCK) {
            File d = debugDir(ctx);
            if (d == null || !d.exists()) return;
            File[] all = d.listFiles();
            if (all != null) {
                for (File f : all) {
                    try { f.delete(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    public static void saveSample(
            Context ctx,
            byte[] pcm16k,
            int lengthBytes,
            long durMs,
            int rmsAvg,
            String recognizedText,
            boolean cancelled) {
        if (ctx == null || pcm16k == null || lengthBytes < 640 || !isEnabled(ctx)) return;
        synchronized (LOCK) {
            try {
                File dir = debugDir(ctx);
                if (dir == null) return;
                pruneExpiredLocked(dir, System.currentTimeMillis());

                // Compute peak RMS & silent ratio on 16kHz PCM
                int numSamples = lengthBytes / 2;
                int peakAbs = 0;
                int silentSamples = 0;
                for (int i = 0; i < numSamples; i++) {
                    short s = (short) ((pcm16k[i * 2] & 0xff) | (pcm16k[i * 2 + 1] << 8));
                    int abs = s < 0 ? -s : s;
                    if (abs > peakAbs) peakAbs = abs;
                    if (abs < 180) silentSamples++;
                }
                double silentRatio = numSamples > 0 ? (double) silentSamples / (double) numSamples : 1.0;

                // Downsample 2:1 (16kHz -> 8kHz mono 16-bit PCM) with simple pair averaging
                int outSamples = numSamples / 2;
                byte[] pcm8k = new byte[outSamples * 2];
                for (int i = 0; i < outSamples; i++) {
                    short s0 = (short) ((pcm16k[i * 4] & 0xff) | (pcm16k[i * 4 + 1] << 8));
                    short s1 = (short) ((pcm16k[i * 4 + 2] & 0xff) | (pcm16k[i * 4 + 3] << 8));
                    short avg = (short) ((s0 + s1) / 2);
                    pcm8k[i * 2] = (byte) (avg & 0xff);
                    pcm8k[i * 2 + 1] = (byte) ((avg >> 8) & 0xff);
                }

                String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
                String wavName = "reiko_" + stamp + ".wav";
                File wavFile = new File(dir, wavName);
                writeWav8k(wavFile, pcm8k);

                // Append manifest entry
                JSONObject entry = new JSONObject();
                entry.put("bc", ReikoVoiceLogger.getBuildCode());
                entry.put("ts", stamp);
                entry.put("wav", wavName);
                entry.put("dur_ms", durMs);
                entry.put("bytes_16k", lengthBytes);
                entry.put("bytes_wav_8k", wavFile.length());
                entry.put("rms_avg", rmsAvg);
                entry.put("peak_abs", peakAbs);
                entry.put("silent_ratio", Math.round(silentRatio * 1000.0) / 1000.0);
                entry.put("cancelled", cancelled);
                entry.put("text", recognizedText == null ? "" : recognizedText);

                File manifest = new File(dir, MANIFEST_NAME);
                List<String> lines = readLines(manifest);
                lines.add(entry.toString());
                while (lines.size() > MAX_FILES) {
                    lines.remove(0);
                }
                writeLines(manifest, lines);

                // Rotate ring buffer to keep only latest MAX_FILES WAVs
                File[] wavs = listWavFiles(dir);
                if (wavs != null && wavs.length > MAX_FILES) {
                    Arrays.sort(wavs, new Comparator<File>() {
                        @Override
                        public int compare(File a, File b) {
                            return Long.compare(a.lastModified(), b.lastModified());
                        }
                    });
                    int toDelete = wavs.length - MAX_FILES;
                    for (int i = 0; i < toDelete; i++) {
                        try { wavs[i].delete(); } catch (Throwable ignored) {}
                    }
                }
            } catch (Throwable t) {
                try {
                    ReikoVoiceLogger.log(ctx, "ERR", "audio_dbg_save: " + t.getMessage());
                } catch (Throwable ignored) {}
            }
        }
    }

    public static void exportAndShareZip(Context ctx, String buildCode) {
        if (ctx == null) return;
        byte[] zipBytes;
        int wavCount = 0;
        synchronized (LOCK) {
            try {
                File dir = debugDir(ctx);
                pruneExpiredLocked(dir, System.currentTimeMillis());
                ByteArrayOutputStream baos = new ByteArrayOutputStream(64 * 1024);
                ZipOutputStream zos = new ZipOutputStream(baos);
                try {
                    // 1. Always include full ReikoVoiceLogger telemetry & UI freeze log
                    String telemetry = ReikoVoiceLogger.readAll(ctx);
                    zos.putNextEntry(new ZipEntry("reiko_telemetry.txt"));
                    zos.write(telemetry.getBytes(StandardCharsets.UTF_8));
                    zos.closeEntry();

                    // 2. Include manifest.jsonl
                    if (dir != null && dir.exists()) {
                        File manifest = new File(dir, MANIFEST_NAME);
                        if (manifest.exists()) {
                            zos.putNextEntry(new ZipEntry(MANIFEST_NAME));
                            copyFileToStream(manifest, zos);
                            zos.closeEntry();
                        }
                        // 3. Include all saved 8kHz WAV samples
                        File[] wavs = listWavFiles(dir);
                        if (wavs != null) {
                            for (File w : wavs) {
                                zos.putNextEntry(new ZipEntry("audio/" + w.getName()));
                                copyFileToStream(w, zos);
                                zos.closeEntry();
                                wavCount++;
                            }
                        }
                    }
                    // 4. Include optional obvious keyboard debug snapshots (JPEG)
                    File[] shots = ReikoScreenDebugStore.listShots(ctx);
                    if (shots != null) {
                        for (File sh : shots) {
                            zos.putNextEntry(new ZipEntry("shots/" + sh.getName()));
                            copyFileToStream(sh, zos);
                            zos.closeEntry();
                        }
                    }
                    // 5. Unified chronological timeline.jsonl linking telemetry + audio manifest + refs
                    try {
                        StringBuilder tl = new StringBuilder();
                        int uttIdx = 0;
                        boolean uttOpenFromToggle = false;
                        String[] tLines = telemetry.split("\n");
                        for (String line : tLines) {
                            String trimmed = line.trim();
                            if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) continue;
                            try {
                                JSONObject obj = new JSONObject(trimmed);
                                obj.put("stream", "telemetry");
                                String msg = obj.optString("msg", "");
                                if (msg.startsWith("saved=")) {
                                    int sp = msg.indexOf(' ');
                                    String fn = sp > 6 ? msg.substring(6, sp) : msg.substring(6);
                                    obj.put("ref", "shots/" + fn);
                                }
                                String evTag = obj.optString("tag");
                                if ("TOGGLE".equals(evTag) && ("start".equals(msg) || "hold_smart_start".equals(msg))) {
                                    uttIdx++;
                                    uttOpenFromToggle = true;
                                } else if ("AUDIO".equals(evTag) && "started".equals(msg)) {
                                    if (!uttOpenFromToggle) uttIdx++;
                                    uttOpenFromToggle = false;
                                }
                                if (uttIdx > 0) obj.put("utterance_id", "u_" + uttIdx);
                                tl.append(obj.toString()).append("\n");
                            } catch (Throwable ignored) {}
                        }
                        if (dir != null && dir.exists()) {
                            File manifestFile = new File(dir, MANIFEST_NAME);
                            if (manifestFile.exists()) {
                                byte[] mb = new byte[(int) Math.min(manifestFile.length(), 256 * 1024)];
                                FileInputStream fis = new FileInputStream(manifestFile);
                                int read = fis.read(mb);
                                fis.close();
                                if (read > 0) {
                                    String mStr = new String(mb, 0, read, StandardCharsets.UTF_8);
                                    int mIdx = 0;
                                    for (String ml : mStr.split("\n")) {
                                        String mt = ml.trim();
                                        if (!mt.startsWith("{") || !mt.endsWith("}")) continue;
                                        try {
                                            mIdx++;
                                            JSONObject mo = new JSONObject(mt);
                                            mo.put("stream", "audio_manifest");
                                            mo.put("utterance_id", "u_" + mIdx);
                                            String wavName = mo.optString("wav", "");
                                            if (wavName.length() > 0) mo.put("ref", "audio/" + wavName);
                                            tl.append(mo.toString()).append("\n");
                                        } catch (Throwable ignored) {}
                                    }
                                }
                            }
                        }
                        zos.putNextEntry(new ZipEntry("timeline.jsonl"));
                        zos.write(tl.toString().getBytes(StandardCharsets.UTF_8));
                        zos.closeEntry();
                    } catch (Throwable ignored) {}
                } finally {
                    zos.close();
                }
                zipBytes = baos.toByteArray();
            } catch (Throwable t) {
                Toast.makeText(ctx, "Ошибка сборки ZIP: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                return;
            }
        }

        String stamp = new SimpleDateFormat("HHmm", Locale.US).format(new Date());
        String zipName = "Reiko_Diag_" + buildCode + "_" + stamp + ".zip";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver cr = ctx.getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, zipName);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    OutputStream os = cr.openOutputStream(uri);
                    if (os != null) {
                        os.write(zipBytes);
                        os.flush();
                        os.close();
                    }
                    String exportMsg = wavCount == 0
                            ? "Сохранено в Загрузки: " + zipName + " (0 WAV — запись аудио выкл. или пуста)"
                            : "Сохранено в Загрузки: " + zipName + " (" + wavCount + " WAV)";
                    Toast.makeText(ctx, exportMsg, Toast.LENGTH_LONG).show();
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("application/zip");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.putExtra(Intent.EXTRA_SUBJECT, "Reiko Diag (" + buildCode + ")");
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Intent chooser = Intent.createChooser(send, "Отправить диагностику Рэйко (.zip)");
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(chooser);
                    return;
                }
            }
        } catch (Throwable t) {
            Toast.makeText(ctx, "MediaStore ошибка: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
        ReikoVoiceLogger.shareLog(ctx);
    }

    private static File[] listWavFiles(File dir) {
        return dir.listFiles(new java.io.FilenameFilter() {
            @Override
            public boolean accept(File d, String name) {
                return name != null && name.endsWith(".wav");
            }
        });
    }

    private static void writeWav8k(File outFile, byte[] pcmData) throws Exception {
        int sampleRate = 8000;
        int channels = 1;
        int bitsPerSample = 16;
        int byteRate = sampleRate * channels * bitsPerSample / 8;
        int blockAlign = channels * bitsPerSample / 8;
        int dataSize = pcmData.length;
        int chunkSize = 36 + dataSize;

        byte[] header = new byte[44];
        header[0] = 'R'; header[1] = 'I'; header[2] = 'F'; header[3] = 'F';
        writeIntLE(header, 4, chunkSize);
        header[8] = 'W'; header[9] = 'A'; header[10] = 'V'; header[11] = 'E';
        header[12] = 'f'; header[13] = 'm'; header[14] = 't'; header[15] = ' ';
        writeIntLE(header, 16, 16);
        writeShortLE(header, 20, (short) 1); // PCM
        writeShortLE(header, 22, (short) channels);
        writeIntLE(header, 24, sampleRate);
        writeIntLE(header, 28, byteRate);
        writeShortLE(header, 32, (short) blockAlign);
        writeShortLE(header, 34, (short) bitsPerSample);
        header[36] = 'd'; header[37] = 'a'; header[38] = 't'; header[39] = 'a';
        writeIntLE(header, 40, dataSize);

        FileOutputStream fos = new FileOutputStream(outFile, false);
        try {
            fos.write(header);
            fos.write(pcmData);
            fos.flush();
        } finally {
            try { fos.close(); } catch (Throwable ignored) {}
        }
    }

    private static void writeIntLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
        b[off + 2] = (byte) ((v >> 16) & 0xff);
        b[off + 3] = (byte) ((v >> 24) & 0xff);
    }

    private static void writeShortLE(byte[] b, int off, short v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
    }

    private static void copyFileToStream(File f, OutputStream out) throws Exception {
        byte[] buf = new byte[4096];
        FileInputStream fis = new FileInputStream(f);
        try {
            int n;
            while ((n = fis.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        } finally {
            try { fis.close(); } catch (Throwable ignored) {}
        }
    }

    private static List<String> readLines(File f) {
        List<String> out = new ArrayList<String>();
        if (f == null || !f.exists()) return out;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) out.add(line);
        } catch (Throwable ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) {}
        }
        return out;
    }

    private static void writeLines(File f, List<String> lines) {
        FileOutputStream fos = null;
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) sb.append(lines.get(i)).append('\n');
            fos = new FileOutputStream(f, false);
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Throwable ignored) {
        } finally {
            try { if (fos != null) fos.close(); } catch (Throwable ignored) {}
        }
    }
}
