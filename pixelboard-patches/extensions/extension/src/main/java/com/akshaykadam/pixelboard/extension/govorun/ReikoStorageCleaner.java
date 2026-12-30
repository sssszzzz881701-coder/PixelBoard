package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.os.Build;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import java.io.File;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 29.40: Storage analyzer & one-tap cleaner for ReiPixelBoard.
 * Helps reclaim hundreds of MB from legacy LLM GGUFs, unused GigaAM-v4 / 3D-Speaker weights,
 * orphaned .part/.tmp/.pcm files, debug audio/screen dumps, and Gboard/Reiko caches
 * without touching user settings or custom dictionary.
 */
public final class ReikoStorageCleaner {
    private static final Set<String> KNOWN_MODEL_DIRS = new HashSet<String>();
    static {
        KNOWN_MODEL_DIRS.add("tinyasr");
        KNOWN_MODEL_DIRS.add("rupunct");
        KNOWN_MODEL_DIRS.add("gigaam-v4-rnnt-int8");
        KNOWN_MODEL_DIRS.add("speaker-sv");
        KNOWN_MODEL_DIRS.add("llm");
    }

    public static final class StorageReport {
        public long tinyAsrBytes;
        public long ruPunctBytes;
        public long gigaAmBytes;
        public long speakerSvBytes;
        public long llmBytes;
        public long legacyModelsBytes;
        public long debugLogsBytes;
        public long cacheBytes;
        public long otherFilesBytes;

        public long getTotalTrackedBytes() {
            return tinyAsrBytes + ruPunctBytes + gigaAmBytes + speakerSvBytes
                    + llmBytes + legacyModelsBytes + debugLogsBytes + cacheBytes + otherFilesBytes;
        }

        public long getSafeJunkBytes() {
            return llmBytes + legacyModelsBytes + debugLogsBytes + cacheBytes;
        }

        public long getTinyOnlyReclaimBytes() {
            return getSafeJunkBytes() + gigaAmBytes + speakerSvBytes;
        }
    }

    private ReikoStorageCleaner() {}

    private static Context appCtx(Context ctx) {
        if (ctx == null) return null;
        return ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
    }

    private static Context deCtx(Context ctx) {
        Context app = appCtx(ctx);
        if (app == null) return null;
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                Context de = app.createDeviceProtectedStorageContext();
                if (de != null) return de;
            } catch (Throwable ignored) {}
        }
        return app;
    }

    public static String fmtMb(long bytes) {
        if (bytes <= 0L) return "0 МБ";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb < 0.1) return "<0.1 МБ";
        if (mb < 10.0) return String.format(Locale.US, "%.1f МБ", mb);
        return Math.round(mb) + " МБ";
    }

    public static StorageReport scan(Context ctx) {
        StorageReport r = new StorageReport();
        Context app = appCtx(ctx);
        if (app == null) return r;

        File filesDir = app.getFilesDir();
        if (filesDir != null && filesDir.exists()) {
            File modelsDir = new File(filesDir, "models");
            if (modelsDir.exists() && modelsDir.isDirectory()) {
                File[] children = modelsDir.listFiles();
                if (children != null) {
                    for (File child : children) {
                        long sz = dirSize(child);
                        String name = child.getName();
                        if ("tinyasr".equals(name)) {
                            r.tinyAsrBytes += sz;
                        } else if ("rupunct".equals(name)) {
                            r.ruPunctBytes += sz;
                        } else if ("gigaam-v4-rnnt-int8".equals(name)) {
                            r.gigaAmBytes += sz;
                        } else if ("speaker-sv".equals(name)) {
                            r.speakerSvBytes += sz;
                        } else if ("llm".equals(name)) {
                            r.llmBytes += sz;
                        } else {
                            r.legacyModelsBytes += sz;
                        }
                    }
                }
            }
            // Check stray .part / .tmp / .gguf / .onnx / .pcm in filesDir root
            File[] rootFiles = filesDir.listFiles();
            if (rootFiles != null) {
                for (File f : rootFiles) {
                    String n = f.getName();
                    if ("models".equals(n)) continue;
                    long sz = dirSize(f);
                    if (isDebugOrTempName(n)) {
                        r.debugLogsBytes += sz;
                    } else if (n.endsWith(".gguf") || n.endsWith(".onnx") || n.endsWith(".part") || n.endsWith(".tmp")) {
                        r.legacyModelsBytes += sz;
                    } else {
                        r.otherFilesBytes += sz;
                    }
                }
            }
        }

        // Device-protected storage (where audio/screen debug stores live)
        Context de = deCtx(app);
        if (de != null && de.getFilesDir() != null) {
            File deFiles = de.getFilesDir();
            if (filesDir == null || !deFiles.getAbsolutePath().equals(filesDir.getAbsolutePath())) {
                File[] deChildren = deFiles.listFiles();
                if (deChildren != null) {
                    for (File f : deChildren) {
                        if (isDebugOrTempName(f.getName())) {
                            r.debugLogsBytes += dirSize(f);
                        }
                    }
                }
            }
        }

        // Caches (app cacheDir + codeCacheDir + DE cacheDir)
        r.cacheBytes += dirSize(app.getCacheDir());
        if (Build.VERSION.SDK_INT >= 21) {
            r.cacheBytes += dirSize(app.getCodeCacheDir());
        }
        if (de != null && de.getCacheDir() != null) {
            if (app.getCacheDir() == null || !de.getCacheDir().getAbsolutePath().equals(app.getCacheDir().getAbsolutePath())) {
                r.cacheBytes += dirSize(de.getCacheDir());
            }
        }
        return r;
    }

    /**
     * Safe cleanup: removes legacy/disabled LLM GGUFs, unknown legacy folders inside models/,
     * stray .part/.tmp/.pcm files, debug audio/screen recordings, and app/Gboard caches.
     * Preserves user settings, custom dictionary, TinyASR, RuPunct, and GigaAM-v4.
     */
    public static long cleanSafeJunk(Context ctx) {
        Context app = appCtx(ctx);
        if (app == null) return 0L;
        long freed = 0L;

        File filesDir = app.getFilesDir();
        if (filesDir != null && filesDir.exists()) {
            File modelsDir = new File(filesDir, "models");
            if (modelsDir.exists() && modelsDir.isDirectory()) {
                File[] children = modelsDir.listFiles();
                if (children != null) {
                    for (File child : children) {
                        String name = child.getName();
                        if ("llm".equals(name) || !KNOWN_MODEL_DIRS.contains(name)) {
                            freed += deleteRecursive(child);
                        } else {
                            // Remove leftover .part / .tmp inside active model dirs
                            freed += deleteTempFilesInDir(child);
                        }
                    }
                }
            }
            File[] rootFiles = filesDir.listFiles();
            if (rootFiles != null) {
                for (File f : rootFiles) {
                    String n = f.getName();
                    if ("models".equals(n)) continue;
                    if (isDebugOrTempName(n) || n.endsWith(".gguf") || n.endsWith(".part") || n.endsWith(".tmp")) {
                        freed += deleteRecursive(f);
                    }
                }
            }
        }

        // DE storage debug folders
        Context de = deCtx(app);
        if (de != null && de.getFilesDir() != null) {
            File[] deChildren = de.getFilesDir().listFiles();
            if (deChildren != null) {
                for (File f : deChildren) {
                    if (isDebugOrTempName(f.getName())) {
                        freed += deleteRecursive(f);
                    }
                }
            }
        }

        // Caches
        freed += clearDirectoryContents(app.getCacheDir());
        if (Build.VERSION.SDK_INT >= 21) {
            freed += clearDirectoryContents(app.getCodeCacheDir());
        }
        if (de != null && de.getCacheDir() != null) {
            freed += clearDirectoryContents(de.getCacheDir());
        }

        try {
            ReikoVoiceLogger.log(app, "CLEAN", "safe_junk freed_bytes=" + freed);
        } catch (Throwable ignored) {}
        return freed;
    }

    /**
     * Maximum slimming: cleans all safe junk PLUS deletes heavy GigaAM-v4 (~248 MB)
     * and 3D-Speaker (~25 MB), leaving only TinyASR + RuPunct (~64 MB).
     */
    public static long cleanToTinyOnly(Context ctx) {
        Context app = appCtx(ctx);
        if (app == null) return 0L;
        long freed = cleanSafeJunk(app);
        freed += deleteGigaAm(app);
        freed += deleteSpeakerSv(app);
        if (ReikoTinyAsrManager.isModelReady(app)) {
            GboardVoiceSelectorSettings.setActiveEngine(app, GboardVoiceSelectorSettings.ENGINE_TINYASR);
        }
        GboardVoiceSelectorSettings.setTinyAsrTwoPassEnabled(app, false);
        GboardVoiceSelectorSettings.setSpeakerVerifyEnabled(app, false);
        try {
            ReikoVoiceLogger.log(app, "CLEAN", "tiny_only freed_bytes=" + freed);
        } catch (Throwable ignored) {}
        return freed;
    }

    public static long deleteGigaAm(Context ctx) {
        Context app = appCtx(ctx);
        if (app == null) return 0L;
        try { ReikoGigaAmEngine.unloadNow(app); } catch (Throwable ignored) {}
        File dir = ReikoGigaAmManager.getModelDir(app);
        return deleteRecursive(dir);
    }

    public static long deleteSpeakerSv(Context ctx) {
        Context app = appCtx(ctx);
        if (app == null) return 0L;
        File dir = new File(app.getFilesDir(), "models/speaker-sv");
        GboardVoiceSelectorSettings.setSpeakerVerifyEnabled(app, false);
        return deleteRecursive(dir);
    }

    public static long deleteLlm(Context ctx) {
        Context app = appCtx(ctx);
        if (app == null) return 0L;
        File dir = new File(app.getFilesDir(), "models/llm");
        return deleteRecursive(dir);
    }

    private static boolean isDebugOrTempName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("audio_debug")
                || lower.contains("screen_debug")
                || lower.startsWith("reiko_pcm_")
                || lower.endsWith(".pcm")
                || lower.endsWith(".part")
                || lower.endsWith(".tmp")
                || lower.equals("reiko_voice_log.txt");
    }

    private static long deleteTempFilesInDir(File dir) {
        if (dir == null || !dir.isDirectory()) return 0L;
        long freed = 0L;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (n.endsWith(".part") || n.endsWith(".tmp") || n.endsWith(".gz")) {
                    freed += deleteRecursive(f);
                }
            }
        }
        return freed;
    }

    private static long clearDirectoryContents(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return 0L;
        long freed = 0L;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                freed += deleteRecursive(f);
            }
        }
        return freed;
    }

    private static long deleteRecursive(File f) {
        if (f == null || !f.exists()) return 0L;
        long freed = 0L;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    freed += deleteRecursive(c);
                }
            }
        }
        long len = f.isFile() ? f.length() : 0L;
        try {
            if (f.delete()) freed += len;
        } catch (Throwable ignored) {}
        return freed;
    }

    private static long dirSize(File f) {
        if (f == null || !f.exists()) return 0L;
        if (f.isFile()) return f.length();
        long sum = 0L;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) {
                sum += dirSize(c);
            }
        }
        return sum;
    }
}
