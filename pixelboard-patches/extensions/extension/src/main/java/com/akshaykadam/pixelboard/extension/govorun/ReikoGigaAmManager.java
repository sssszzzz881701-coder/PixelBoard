package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Option A downloader/manager for open-weight GigaAM-v4 RNN-T INT8 ONNX model (MIT license)
 * packaged for sherpa-onnx (v2.0.4+, PR #4344), plus optional Silero VAD (~629 KB) and hotwords.txt.
 */
public final class ReikoGigaAmManager {
    public static final String MODEL_DIR_NAME = "models/gigaam-v4-rnnt-int8";
    public static final String BASE_URL = "https://huggingface.co/Altushkins/GigaAM-v4-onnx/resolve/main/gigaam-v4-rnnt/";
    public static final String[] MODEL_FILES = new String[] {
            "encoder.int8.onnx",
            "decoder.onnx",
            "joiner.onnx",
            "tokens.txt",
            "bpe.vocab"
    };

    public static final String VAD_DIR_NAME = "models/vad";
    public static final String VAD_FILE_NAME = "silero_vad_v63.onnx";
    public static final String SILERO_VAD_URL = "https://huggingface.co/strangelab/silero-vad-v6.3-16k-onnx-fp16-storage/resolve/main/silero_vad_v6.3.onnx";
    public static final String SILERO_VAD_FALLBACK_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx";
    public static final String HOTWORDS_FILE_NAME = "hotwords.txt";

    private static final AtomicBoolean VAD_DOWNLOADING = new AtomicBoolean(false);

    public interface DownloadListener {
        void onProgress(String fileName, int percent, long bytesDone, long bytesTotal);
        void onComplete(File modelDir);
        void onError(String message);
    }

    private ReikoGigaAmManager() {}

    private static java.util.HashSet<Character> loadTokenAlphabet(File tokensFile) {
        java.util.HashSet<Character> chars = new java.util.HashSet<Character>();
        if (tokensFile == null || !tokensFile.exists()) return chars;
        java.io.BufferedReader br = null;
        try {
            br = new java.io.BufferedReader(new java.io.InputStreamReader(new FileInputStream(tokensFile), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                int sp = line.indexOf(' ');
                String tok = sp > 0 ? line.substring(0, sp) : line.trim();
                if (tok.startsWith("<") && tok.endsWith(">")) continue;
                for (int i = 0; i < tok.length(); i++) {
                    char c = tok.charAt(i);
                    if (c == '▁') continue; // SentencePiece space marker
                    chars.add(Character.toLowerCase(c));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) {}
        }
        return chars;
    }

    private static boolean isHotwordAlphabetValid(String line, java.util.HashSet<Character> allowed) {
        if (allowed == null || allowed.isEmpty()) return true;
        // Strip optional ":score" suffix before checking characters
        String wordPart = line;
        int colon = line.lastIndexOf(':');
        if (colon > 0 && colon < line.length() - 1) {
            wordPart = line.substring(0, colon).trim();
        }
        if (wordPart.isEmpty()) return false;
        for (int i = 0; i < wordPart.length(); i++) {
            char c = Character.toLowerCase(wordPart.charAt(i));
            if (Character.isWhitespace(c) || c == '-') continue;
            if (!allowed.contains(c)) return false;
        }
        return true;
    }

    private static File resolveFilesDir(Context context) {
        Context app = context.getApplicationContext();
        return (app != null ? app : context).getFilesDir();
    }

    public static File getModelDir(Context context) {
        return new File(resolveFilesDir(context), MODEL_DIR_NAME);
    }

    public static File getVadDir(Context context) {
        return new File(resolveFilesDir(context), VAD_DIR_NAME);
    }

    public static File getVadFile(Context context) {
        return new File(getVadDir(context), VAD_FILE_NAME);
    }

    public static File getHotwordsFile(Context context) {
        return new File(getModelDir(context), HOTWORDS_FILE_NAME);
    }

    public static boolean isVadReady(Context context) {
        if (context == null) return false;
        File f = getVadFile(context);
        return f.exists() && f.length() > 100000L;
    }

    public static boolean isModelReady(Context context) {
        if (context == null) return false;
        File dir = getModelDir(context);
        if (!dir.isDirectory()) return false;
        for (String name : MODEL_FILES) {
            File f = new File(dir, name);
            if (!f.exists() || f.length() < 1024L) return false;
        }
        return true;
    }

    public static long getInstalledBytes(Context context) {
        if (context == null) return 0L;
        File dir = getModelDir(context);
        long total = 0L;
        for (String name : MODEL_FILES) {
            File f = new File(dir, name);
            if (f.exists()) total += f.length();
        }
        File vad = getVadFile(context);
        if (vad.exists()) total += vad.length();
        return total;
    }

    public static boolean deleteModel(Context context) {
        if (context == null) return false;
        File dir = getModelDir(context);
        boolean ok = true;
        for (String name : MODEL_FILES) {
            File f = new File(dir, name);
            if (f.exists() && !f.delete()) ok = false;
            File part = new File(dir, name + ".part");
            if (part.exists()) part.delete();
        }
        return ok;
    }

    /**
     * Synchronizes UTF-8 (no BOM) hotwords.txt inside the GigaAM model directory.
     * Returns the File if at least 1 valid hotword line was written, else null.
     */
    public static File syncHotwordsFile(Context context, String rawHotwords) {
        if (context == null) return null;
        File dir = getModelDir(context);
        if (!dir.exists()) dir.mkdirs();
        File hw = new File(dir, HOTWORDS_FILE_NAME);
        if (rawHotwords == null || rawHotwords.trim().isEmpty()) {
            if (hw.exists()) hw.delete();
            return null;
        }
        // 29.3: Validate hotwords against tokens.txt alphabet to prevent sherpa-onnx bug #4582 (OOV truncation boost)
        java.util.HashSet<Character> allowedChars = loadTokenAlphabet(new File(dir, "tokens.txt"));
        StringBuilder sb = new StringBuilder();
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<String>();
        int count = 0;
        String[] lines = rawHotwords.replace("\r", "\n").replace(";", "\n").split("\n");
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (t.charAt(0) == '\uFEFF') t = t.substring(1).trim();
            if (t.isEmpty()) continue;
            int eq = t.indexOf('=');
            if (eq > 0) t = t.substring(eq + 1).trim();
            if (t.isEmpty()) continue;
            if (!isHotwordAlphabetValid(t, allowedChars)) continue;
            if (seen.add(t.toLowerCase(java.util.Locale.ROOT))) {
                sb.append(t).append('\n');
                count++;
            }
        }
        if (count == 0) {
            if (hw.exists()) hw.delete();
            return null;
        }
        byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        File tmp = new File(dir, HOTWORDS_FILE_NAME + ".tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(bytes);
            out.flush();
            out.close();
            out = null;
            if (hw.exists()) hw.delete();
            if (tmp.renameTo(hw)) {
                return hw;
            }
        } catch (Throwable ignored) {
            if (tmp.exists()) tmp.delete();
        } finally {
            try { if (out != null) out.close(); } catch (Throwable ignored) {}
        }
        return hw.exists() && hw.length() > 0L ? hw : null;
    }

    /**
     * Silently triggers background download of Silero VAD (~629 KB) if missing.
     * Non-blocking and non-fatal when offline.
     */
    public static void ensureVadDownloadedAsync(final Context context) {
        if (context == null || isVadReady(context)) return;
        if (!VAD_DOWNLOADING.compareAndSet(false, true)) return;
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File vadDir = getVadDir(app);
                    if (!vadDir.exists()) vadDir.mkdirs();
                    File target = getVadFile(app);
                    if (target.exists() && target.length() > 100000L) return;
                    try {
                        downloadSingleFile(SILERO_VAD_URL, target, VAD_FILE_NAME, null, null);
                    } catch (Throwable primaryErr) {
                        ReikoVoiceLogger.log(app, "VAD", "v63_fallback_v4: " + primaryErr.getMessage());
                        downloadSingleFile(SILERO_VAD_FALLBACK_URL, target, VAD_FILE_NAME, null, null);
                    }
                    try {
                        File legacy = new File(getVadDir(app), "silero_vad.onnx");
                        if (legacy.exists() && !legacy.getName().equals(target.getName())) legacy.delete();
                    } catch (Throwable ignored) {}
                    ReikoVoiceLogger.log(app, "VAD", "silero_vad_downloaded (" + target.length() + " B)");
                } catch (Throwable t) {
                    ReikoVoiceLogger.log(app, "VAD", "silero_vad_dl_skip: " + t.getMessage());
                } finally {
                    VAD_DOWNLOADING.set(false);
                }
            }
        }, "reiko-vad-dl").start();
    }

    public static void downloadVadAsync(final Context context, final DownloadListener listener) {
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        final Context app = context.getApplicationContext();
        if (!VAD_DOWNLOADING.compareAndSet(false, true)) {
            postError(mainHandler, listener, "Загрузка Silero VAD уже идёт");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File vadDir = getVadDir(app);
                    if (!vadDir.exists() && !vadDir.mkdirs()) {
                        postError(mainHandler, listener, "Не удалось создать папку для Silero VAD");
                        return;
                    }
                    final File target = getVadFile(app);
                    try {
                        downloadSingleFile(SILERO_VAD_URL, target, VAD_FILE_NAME, mainHandler, listener);
                    } catch (Throwable primaryErr) {
                        ReikoVoiceLogger.log(app, "VAD", "ui_v63_fallback_v4: " + primaryErr.getMessage());
                        downloadSingleFile(SILERO_VAD_FALLBACK_URL, target, VAD_FILE_NAME, mainHandler, listener);
                    }
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (listener != null) listener.onComplete(target.getParentFile());
                        }
                    });
                } catch (Throwable t) {
                    postError(mainHandler, listener, "Ошибка загрузки Silero VAD: " + t.getMessage());
                } finally {
                    VAD_DOWNLOADING.set(false);
                }
            }
        }, "reiko-vad-dl-ui").start();
    }

    public static void downloadModelAsync(final Context context, final DownloadListener listener) {
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                File dir = getModelDir(app);
                if (!dir.exists() && !dir.mkdirs()) {
                    postError(mainHandler, listener, "Не удалось создать папку для модели GigaAM-v4");
                    return;
                }
                for (final String name : MODEL_FILES) {
                    File target = new File(dir, name);
                    if (target.exists() && target.length() > 0L) continue;
                    try {
                        downloadSingleFile(BASE_URL + name, target, name, mainHandler, listener);
                    } catch (Throwable t) {
                        postError(mainHandler, listener, "Ошибка загрузки " + name + ": " + t.getMessage());
                        return;
                    }
                }
                // Best-effort Silero VAD (~629 KB) alongside GigaAM (non-fatal if GitHub is unreachable)
                try {
                    if (!isVadReady(app)) {
                        File vadDir = getVadDir(app);
                        if (!vadDir.exists()) vadDir.mkdirs();
                        try {
                            downloadSingleFile(SILERO_VAD_URL, getVadFile(app), VAD_FILE_NAME, mainHandler, listener);
                        } catch (Throwable primaryErr) {
                            downloadSingleFile(SILERO_VAD_FALLBACK_URL, getVadFile(app), VAD_FILE_NAME, mainHandler, listener);
                        }
                    }
                } catch (Throwable ignored) {}

                final File fDir = dir;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (listener != null) listener.onComplete(fDir);
                    }
                });
            }
        }, "reiko-gigaam-dl").start();
    }

    private static void downloadSingleFile(
            String urlStr,
            File target,
            final String displayName,
            final Handler mainHandler,
            final DownloadListener listener) throws Exception {
        File part = new File(target.getParentFile(), target.getName() + ".part");
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IllegalStateException("HTTP " + code + " для " + displayName);
            }
            final long total = conn.getContentLength();
            in = new BufferedInputStream(conn.getInputStream());
            out = new FileOutputStream(part);
            byte[] buf = new byte[16384];
            long done = 0L;
            int lastPct = -1;
            int read;
            while ((read = in.read(buf)) != -1) {
                out.write(buf, 0, read);
                done += read;
                if (mainHandler != null && listener != null) {
                    int pct = total > 0 ? (int) Math.min(100L, (done * 100L) / total) : -1;
                    if (pct != lastPct) {
                        lastPct = pct;
                        final long fDone = done;
                        final int fPct = pct;
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                listener.onProgress(displayName, fPct, fDone, total);
                            }
                        });
                    }
                }
            }
            out.flush();
            out.close();
            out = null;
            if (target.exists()) target.delete();
            if (!part.renameTo(target)) {
                throw new IllegalStateException("Не удалось сохранить " + displayName);
            }
        } catch (Exception e) {
            if (part.exists()) part.delete();
            throw e;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (out != null) out.close(); } catch (Throwable ignored) {}
            if (conn != null) conn.disconnect();
        }
    }

    public static String computeSha256(File file) {
        if (file == null || !file.exists()) return "";
        FileInputStream fis = null;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            fis = new FileInputStream(file);
            byte[] buf = new byte[16384];
            int n;
            while ((n = fis.read(buf)) != -1) {
                md.update(buf, 0, n);
            }
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        } finally {
            try { if (fis != null) fis.close(); } catch (Throwable ignored) {}
        }
    }

    private static void postError(Handler h, final DownloadListener l, final String msg) {
        h.post(new Runnable() {
            @Override
            public void run() {
                if (l != null) l.onError(msg);
            }
        });
    }
}
