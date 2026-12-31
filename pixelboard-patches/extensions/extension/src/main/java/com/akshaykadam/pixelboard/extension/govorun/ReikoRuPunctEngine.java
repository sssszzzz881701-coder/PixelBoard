package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.akshaykadam.pixelboard.extension.settings.GboardVoiceSelectorSettings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * 29.39: Fast local Russian punctuation & capitalization engine powered by
 * ekhodzitsky/rupunct-small-onnx (~29 MB INT8 BERT, ~20-50 ms/utterance on CPU).
 * Pure-Java WordPiece tokenizer + native ORT v17 JNI inference + sliding-window chunking.
 */
public final class ReikoRuPunctEngine {
    private static final Locale RU = new Locale("ru", "RU");
    private static final int MAX_SEQ_TOKENS = 480; // BERT max 512, leave safe margin
    private static final int CHUNK_OVERLAP_WORDS = 24;
    private static final int MAX_INPUT_CHARS_PER_WORD = 100;

    private static final Object LOCK = new Object();
    private static final android.os.HandlerThread IDLE_THREAD;
    private static final Handler IDLE_HANDLER;
    static {
        IDLE_THREAD = new android.os.HandlerThread("ReikoRuPunctIdle");
        IDLE_THREAD.setDaemon(true);
        IDLE_THREAD.start();
        IDLE_HANDLER = new Handler(IDLE_THREAD.getLooper());
    }
    private static final Runnable IDLE_UNLOAD_TASK = ReikoRuPunctEngine::release;

    private static volatile long sSessionHandle = 0L;
    private static volatile HashMap<String, Integer> sVocab = null;
    private static volatile String[] sId2Label = null;
    private static int sClsId = 2;
    private static int sSepId = 3;
    private static int sUnkId = 1;
    private static String sContinuingPrefix = "##";
    private static volatile long sLastLatencyMs = 0L;

    private ReikoRuPunctEngine() {}

    public static boolean isNativeAvailable() {
        return ReikoRuPunctNative.isAvailable();
    }

    public static long getLastLatencyMs() {
        return sLastLatencyMs;
    }

    public static boolean isLoaded() {
        return sSessionHandle != 0L && sVocab != null && sId2Label != null;
    }

    public static void prewarmAsync(final Context ctx) {
        if (ctx == null || isLoaded()) return;
        final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        IDLE_HANDLER.post(new Runnable() {
            @Override
            public void run() {
                synchronized (LOCK) {
                    ensureLoadedLocked(app);
                }
            }
        });
    }

    public static void release() {
        IDLE_HANDLER.removeCallbacks(IDLE_UNLOAD_TASK);
        synchronized (LOCK) {
            if (sSessionHandle != 0L) {
                try {
                    ReikoRuPunctNative.nativeReleaseSession(sSessionHandle);
                } catch (Throwable ignored) {}
                sSessionHandle = 0L;
            }
            sVocab = null;
            sId2Label = null;
        }
    }

    public static void scheduleIdleUnload(Context ctx) {
        IDLE_HANDLER.removeCallbacks(IDLE_UNLOAD_TASK);
        int mins = GboardVoiceSelectorSettings.getModelIdleUnloadMin(ctx);
        if (mins <= 0) mins = 5;
        IDLE_HANDLER.postDelayed(IDLE_UNLOAD_TASK, mins * 60L * 1000L);
    }

    private static boolean ensureLoadedLocked(Context ctx) {
        if (sSessionHandle != 0L && sVocab != null && sId2Label != null) {
            return true;
        }
        if (!ReikoRuPunctNative.isAvailable() || !ReikoRuPunctManager.isModelReady(ctx)) {
            return false;
        }
        try {
            // 1. Parse config.json -> id2label
            String cfgJson = readUtf8File(ReikoRuPunctManager.getConfigFile(ctx));
            JSONObject cfgObj = new JSONObject(cfgJson);
            JSONObject id2labelObj = cfgObj.optJSONObject("id2label");
            if (id2labelObj == null) return false;
            int maxIdx = -1;
            Iterator<String> keys = id2labelObj.keys();
            while (keys.hasNext()) {
                int idx = Integer.parseInt(keys.next());
                if (idx > maxIdx) maxIdx = idx;
            }
            if (maxIdx < 0) return false;
            String[] labels = new String[maxIdx + 1];
            keys = id2labelObj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                labels[Integer.parseInt(k)] = id2labelObj.optString(k, "LOWER_O");
            }

            // 2. Parse tokenizer.json -> model.vocab
            String tokJson = readUtf8File(ReikoRuPunctManager.getTokenizerFile(ctx));
            JSONObject tokObj = new JSONObject(tokJson);
            JSONObject modelObj = tokObj.optJSONObject("model");
            if (modelObj == null) return false;
            String prefix = modelObj.optString("continuing_subword_prefix", "##");
            if (prefix != null && !prefix.isEmpty()) {
                sContinuingPrefix = prefix;
            }
            JSONObject vocabObj = modelObj.optJSONObject("vocab");
            if (vocabObj == null) return false;
            HashMap<String, Integer> vocab = new HashMap<String, Integer>(vocabObj.length() * 4 / 3 + 16);
            Iterator<String> vKeys = vocabObj.keys();
            while (vKeys.hasNext()) {
                String token = vKeys.next();
                vocab.put(token, vocabObj.optInt(token, 0));
            }
            Integer cls = vocab.get("[CLS]");
            Integer sep = vocab.get("[SEP]");
            Integer unk = vocab.get("[UNK]");
            sClsId = cls != null ? cls : 2;
            sSepId = sep != null ? sep : 3;
            sUnkId = unk != null ? unk : 1;

            // 3. Create native ONNX Runtime session (2 threads optimal for tiny BERT)
            long handle = ReikoRuPunctNative.nativeCreateSession(
                    ReikoRuPunctManager.getOnnxFile(ctx).getAbsolutePath(), 2);
            if (handle == 0L) {
                ReikoVoiceLogger.log(ctx, "ERR", "rupunct_init: " + ReikoRuPunctNative.getLoadError());
                return false;
            }
            sId2Label = labels;
            sVocab = vocab;
            sSessionHandle = handle;
            return true;
        } catch (Throwable t) {
            ReikoVoiceLogger.log(ctx, "ERR", "rupunct_load: " + t.getMessage());
            release();
            return false;
        }
    }

    /**
     * Restores Russian punctuation and capitalization on raw ASR text.
     * Safe fallback: returns original text untouched if model is unavailable or on any error.
     */
    public static String restore(Context ctx, String text) {
        if (ctx == null || text == null) return text == null ? "" : text;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return "";
        // Skip single-character or non-letter strings
        if (trimmed.length() < 2) return trimmed;

        long t0 = SystemClock.uptimeMillis();
        synchronized (LOCK) {
            if (!ensureLoadedLocked(ctx)) {
                return trimmed;
            }
            try {
                String[] rawWords = trimmed.split("\\s+");
                if (rawWords.length == 0) return trimmed;

                // Clean edge sentence punctuation while preserving versions (29.39), numbers, acronyms
                String[] cleanWords = new String[rawWords.length];
                boolean[] preserveOriginalCase = new boolean[rawWords.length];
                for (int i = 0; i < rawWords.length; i++) {
                    String w = rawWords[i];
                    cleanWords[i] = stripEdgePunctForInference(w);
                    preserveOriginalCase[i] = hasInternalUppercaseOrAcronym(cleanWords[i]);
                }

                String[] predictedLabels = new String[rawWords.length];
                int startWord = 0;
                while (startWord < rawWords.length) {
                    int endWord = runWindowLocked(cleanWords, startWord, predictedLabels);
                    if (endWord <= startWord) break;
                    if (endWord >= rawWords.length) break;
                    int nextStart = Math.max(startWord + 1, endWord - CHUNK_OVERLAP_WORDS);
                    startWord = nextStart;
                }

                StringBuilder sb = new StringBuilder(trimmed.length() + 32);
                for (int i = 0; i < rawWords.length; i++) {
                    if (i > 0) sb.append(' ');
                    String w = cleanWords[i];
                    if (w.isEmpty()) {
                        sb.append(rawWords[i]);
                        continue;
                    }
                    String lbl = predictedLabels[i];
                    if (lbl == null) lbl = "LOWER_O";
                    sb.append(applyProcessToken(w, lbl, preserveOriginalCase[i]));
                }
                sLastLatencyMs = SystemClock.uptimeMillis() - t0;
                scheduleIdleUnload(ctx);
                return sb.toString().replaceAll("[ \\t]{2,}", " ").trim();
            } catch (Throwable t) {
                ReikoVoiceLogger.log(ctx, "ERR", "rupunct_run: " + t.getMessage());
                return trimmed;
            }
        }
    }

    private static int runWindowLocked(String[] cleanWords, int startWord, String[] outLabels) {
        List<Long> inputIds = new ArrayList<Long>(MAX_SEQ_TOKENS + 8);
        List<Integer> wordFirstTokenIdx = new ArrayList<Integer>();
        inputIds.add((long) sClsId);

        int wordIdx = startWord;
        while (wordIdx < cleanWords.length) {
            String w = cleanWords[wordIdx];
            List<Integer> subIds = tokenizeWordPiece(w);
            if (inputIds.size() + subIds.size() + 1 > MAX_SEQ_TOKENS) {
                if (wordIdx == startWord) {
                    // Single huge word — truncate subtokens to fit
                    int avail = Math.max(1, MAX_SEQ_TOKENS - inputIds.size() - 1);
                    wordFirstTokenIdx.add(inputIds.size());
                    for (int k = 0; k < Math.min(avail, subIds.size()); k++) {
                        inputIds.add((long) subIds.get(k));
                    }
                    wordIdx++;
                }
                break;
            }
            wordFirstTokenIdx.add(inputIds.size());
            for (int id : subIds) {
                inputIds.add((long) id);
            }
            wordIdx++;
        }
        inputIds.add((long) sSepId);

        int seqLen = inputIds.size();
        long[] ids = new long[seqLen];
        long[] mask = new long[seqLen];
        long[] types = new long[seqLen];
        for (int i = 0; i < seqLen; i++) {
            ids[i] = inputIds.get(i);
            mask[i] = 1L;
            types[i] = 0L;
        }

        int[] argmax = ReikoRuPunctNative.nativeRunArgmax(sSessionHandle, ids, mask, types);
        if (argmax == null) {
            return wordIdx;
        }

        int count = wordFirstTokenIdx.size();
        for (int i = 0; i < count; i++) {
            int tokPos = wordFirstTokenIdx.get(i);
            if (tokPos >= 0 && tokPos < argmax.length) {
                int clsIdx = argmax[tokPos];
                if (clsIdx >= 0 && clsIdx < sId2Label.length && sId2Label[clsIdx] != null) {
                    // On overlap windows, prefer newer window for the second half of overlap
                    int absWord = startWord + i;
                    if (outLabels[absWord] == null || i >= CHUNK_OVERLAP_WORDS / 2) {
                        outLabels[absWord] = sId2Label[clsIdx];
                    }
                }
            }
        }
        return wordIdx;
    }

    private static List<Integer> tokenizeWordPiece(String rawWord) {
        List<Integer> out = new ArrayList<Integer>(4);
        if (rawWord == null || rawWord.isEmpty()) {
            out.add(sUnkId);
            return out;
        }
        String word = rawWord.toLowerCase(RU);
        if (word.length() > MAX_INPUT_CHARS_PER_WORD) {
            out.add(sUnkId);
            return out;
        }
        Integer exact = sVocab.get(word);
        if (exact != null) {
            out.add(exact);
            return out;
        }

        int start = 0;
        int len = word.length();
        boolean isBad = false;
        while (start < len) {
            int end = len;
            Integer curSubId = null;
            while (start < end) {
                String sub = word.substring(start, end);
                if (start > 0) sub = sContinuingPrefix + sub;
                Integer id = sVocab.get(sub);
                if (id != null) {
                    curSubId = id;
                    break;
                }
                end--;
            }
            if (curSubId == null) {
                isBad = true;
                break;
            }
            out.add(curSubId);
            start = end;
        }
        if (isBad || out.isEmpty()) {
            out.clear();
            out.add(sUnkId);
        }
        return out;
    }

    private static String stripEdgePunctForInference(String w) {
        if (w == null || w.isEmpty()) return "";
        // Preserve URLs and decimals/versions like 29.39
        if (w.contains("://") || w.matches(".*\\d\\.\\d.*")) {
            return w.replaceAll("[,;!?]+$", "");
        }
        String s = w.replaceAll("^[,.;:!?—\\-]+|[,.;:!?—]+$", "");
        return s.isEmpty() ? w : s;
    }

    private static boolean hasInternalUppercaseOrAcronym(String w) {
        if (w == null || w.length() < 2) return false;
        int upperCount = 0;
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (Character.isUpperCase(c)) {
                upperCount++;
                if (i > 0) return true; // e.g. TinyASR, GigaAM, iPhone, APK
            }
        }
        return upperCount >= 2;
    }

    /**
     * Exact RUPunct process_token decoding: 3 case modes x 11 punctuation classes.
     */
    private static String applyProcessToken(String word, String label, boolean preserveCase) {
        String cased;
        if (label.startsWith("UPPER_TOTAL_")) {
            cased = word.toUpperCase(RU);
        } else if (label.startsWith("UPPER_")) {
            cased = preserveCase ? capitalizeFirstPreserveRest(word) : capitalizeFirst(word);
        } else {
            cased = preserveCase ? word : word.toLowerCase(RU);
        }

        String suffix = "";
        if (label.endsWith("_QUESTIONVOSKL") || label.endsWith("_VOSKLQUESTION")) {
            suffix = "?!";
        } else if (label.endsWith("_PERIODCOMMA")) {
            suffix = ";";
        } else if (label.endsWith("_MNOGOTOCHIE")) {
            suffix = "...";
        } else if (label.endsWith("_DVOETOCHIE")) {
            suffix = ":";
        } else if (label.endsWith("_QUESTION")) {
            suffix = "?";
        } else if (label.endsWith("_PERIOD")) {
            suffix = ".";
        } else if (label.endsWith("_COMMA")) {
            suffix = ",";
        } else if (label.endsWith("_VOSKL")) {
            suffix = "!";
        } else if (label.endsWith("_TIRE")) {
            suffix = " —";
        } else if (label.endsWith("_DEFIS")) {
            suffix = "-";
        }
        return cased + suffix;
    }

    private static String capitalizeFirst(String w) {
        if (w == null || w.isEmpty()) return "";
        String lower = w.toLowerCase(RU);
        if (lower.length() == 1) return lower.toUpperCase(RU);
        return lower.substring(0, 1).toUpperCase(RU) + lower.substring(1);
    }

    private static String capitalizeFirstPreserveRest(String w) {
        if (w == null || w.isEmpty()) return "";
        if (w.length() == 1) return w.toUpperCase(RU);
        return w.substring(0, 1).toUpperCase(RU) + w.substring(1);
    }

    private static String readUtf8File(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(file.length(), 4 * 1024 * 1024))) {
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) != -1) {
                out.write(buf, 0, r);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
