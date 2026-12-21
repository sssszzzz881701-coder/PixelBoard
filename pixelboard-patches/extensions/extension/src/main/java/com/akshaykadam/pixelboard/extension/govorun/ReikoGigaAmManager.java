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
import java.security.MessageDigest;

/**
 * Option A downloader/manager for open-weight GigaAM-v4 RNN-T INT8 ONNX model (MIT license)
 * packaged for sherpa-onnx (v2.0.4+, PR #4344).
 *
 * Files (~247.5 MB total):
 * - encoder.int8.onnx (~240.2 MB)
 * - decoder.onnx (~4.6 MB)
 * - joiner.onnx (~2.7 MB)
 * - tokens.txt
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

    public interface DownloadListener {
        void onProgress(String fileName, int percent, long bytesDone, long bytesTotal);
        void onComplete(File modelDir);
        void onError(String message);
    }

    private ReikoGigaAmManager() {}

    public static File getModelDir(Context context) {
        return new File(context.getFilesDir(), MODEL_DIR_NAME);
    }

    public static boolean isModelReady(Context context) {
        if (context == null) return false;
        File dir = getModelDir(context);
        if (!dir.isDirectory()) return false;
        for (String name : MODEL_FILES) {
            File f = new File(dir, name);
            if (!f.exists() || f.length() <= 0L) return false;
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

    public static void downloadModelAsync(final Context context, final DownloadListener listener) {
        final Handler mainHandler = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                File dir = getModelDir(context);
                if (!dir.exists() && !dir.mkdirs()) {
                    postError(mainHandler, listener, "Не удалось создать папку для модели GigaAM-v4");
                    return;
                }
                for (final String name : MODEL_FILES) {
                    File target = new File(dir, name);
                    if (target.exists() && target.length() > 0L) continue;
                    File part = new File(dir, name + ".part");
                    HttpURLConnection conn = null;
                    InputStream in = null;
                    FileOutputStream out = null;
                    try {
                        URL url = new URL(BASE_URL + name);
                        conn = (HttpURLConnection) url.openConnection();
                        conn.setConnectTimeout(15000);
                        conn.setReadTimeout(30000);
                        conn.setInstanceFollowRedirects(true);
                        int code = conn.getResponseCode();
                        if (code != HttpURLConnection.HTTP_OK) {
                            throw new IllegalStateException("HTTP " + code + " для " + name);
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
                            int pct = total > 0 ? (int) Math.min(100L, (done * 100L) / total) : -1;
                            if (pct != lastPct) {
                                lastPct = pct;
                                final long fDone = done;
                                final int fPct = pct;
                                mainHandler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (listener != null) listener.onProgress(name, fPct, fDone, total);
                                    }
                                });
                            }
                        }
                        out.flush();
                        out.close();
                        out = null;
                        if (!part.renameTo(target)) {
                            throw new IllegalStateException("Не удалось сохранить " + name);
                        }
                    } catch (Throwable t) {
                        if (part.exists()) part.delete();
                        postError(mainHandler, listener, "Ошибка загрузки " + name + ": " + t.getMessage());
                        return;
                    } finally {
                        try { if (in != null) in.close(); } catch (Throwable ignored) {}
                        try { if (out != null) out.close(); } catch (Throwable ignored) {}
                        if (conn != null) conn.disconnect();
                    }
                }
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
