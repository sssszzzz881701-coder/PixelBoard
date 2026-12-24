package com.akshaykadam.pixelboard.extension.govorun;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Isolated local draft buffer for voice dictations that could not be committed
 * into the active InputConnection (e.g., keyboard collapsed or switched app).
 * Never pollutes the system Android ClipboardManager.
 */
public final class ReikoVoiceDraftStore {
    private static final String PREFS = "reiko_voice_drafts";
    private static final String KEY_ITEMS = "items_json";
    private static final int MAX_DRAFTS = 20;
    private static final Object LOCK = new Object();

    public static final class DraftEntry {
        public final long ts;
        public final String text;

        public DraftEntry(long ts, String text) {
            this.ts = ts;
            this.text = text;
        }
    }

    private ReikoVoiceDraftStore() {}

    private static Context storageContext(Context context) {
        Context app = context.getApplicationContext();
        Context base = app != null ? app : context;
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            try {
                Context de = base.createDeviceProtectedStorageContext();
                if (de != null) return de;
            } catch (Throwable ignored) {}
        }
        return base;
    }

    public static void addDraft(Context context, String text) {
        if (context == null || text == null) return;
        String clean = text.trim();
        if (clean.isEmpty()) return;
        synchronized (LOCK) {
            try {
                JSONArray arr = readArray(context);
                // Avoid duplicate consecutive identical draft
                if (arr.length() > 0) {
                    JSONObject head = arr.optJSONObject(0);
                    if (head != null && clean.equals(head.optString("text"))) {
                        return;
                    }
                }
                JSONArray next = new JSONArray();
                JSONObject item = new JSONObject();
                item.put("ts", System.currentTimeMillis());
                item.put("text", clean);
                next.put(item);
                for (int i = 0; i < arr.length() && next.length() < MAX_DRAFTS; i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) next.put(o);
                }
                writeArray(context, next);
            } catch (Throwable ignored) {}
        }
    }

    public static List<DraftEntry> listDrafts(Context context) {
        List<DraftEntry> out = new ArrayList<DraftEntry>();
        if (context == null) return out;
        synchronized (LOCK) {
            JSONArray arr = readArray(context);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String t = o.optString("text", "").trim();
                if (!t.isEmpty()) {
                    out.add(new DraftEntry(o.optLong("ts", 0L), t));
                }
            }
        }
        return out;
    }

    public static int getCount(Context context) {
        return listDrafts(context).size();
    }

    public static void removeDraftAt(Context context, int index) {
        if (context == null || index < 0) return;
        synchronized (LOCK) {
            try {
                JSONArray arr = readArray(context);
                if (index >= arr.length()) return;
                JSONArray next = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    if (i == index) continue;
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) next.put(o);
                }
                writeArray(context, next);
            } catch (Throwable ignored) {}
        }
    }

    public static void clearAll(Context context) {
        if (context == null) return;
        synchronized (LOCK) {
            try {
                SharedPreferences sp = storageContext(context).getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                sp.edit().remove(KEY_ITEMS).apply();
            } catch (Throwable ignored) {}
        }
    }

    public static String formatTime(long ts) {
        if (ts <= 0L) return "--:--";
        try {
            return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ts));
        } catch (Throwable ignored) {
            return "--:--";
        }
    }

    private static JSONArray readArray(Context context) {
        try {
            SharedPreferences sp = storageContext(context).getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_ITEMS, "[]");
            return new JSONArray(raw);
        } catch (Throwable ignored) {
            return new JSONArray();
        }
    }

    private static void writeArray(Context context, JSONArray arr) {
        try {
            SharedPreferences sp = storageContext(context).getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            sp.edit().putString(KEY_ITEMS, arr.toString()).apply();
        } catch (Throwable ignored) {}
    }
}
