package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * 吃甜的：按天存每一条「吃了什么」，用来在首页标一下今天有没有吃甜食，
 * 统计页日历上也会给吃过甜食的日子浮一个小蛋糕。
 */
final class SweetLog {
    private static final String PREFS = "sweet_log";
    private static final int MAX_ENTRIES_PER_DAY = 20;

    /** 一条甜食记录。at<=0 表示补记的，没有具体时间。 */
    static final class Entry {
        final long at;
        final String text;

        Entry(long at, String text) {
            this.at = at;
            this.text = text;
        }
    }

    private SweetLog() { }

    static List<Entry> entries(Context context, Calendar day) {
        List<Entry> result = new ArrayList<>();
        JSONArray list = readArray(prefs(context).getString(dayKey(day), null));
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            String text = item.optString("text", "").trim();
            if (text.isEmpty()) continue;
            result.add(new Entry(item.optLong("at", 0L), text));
        }
        result.sort((a, b) -> Long.compare(b.at, a.at));
        return result;
    }

    static boolean hasOn(Context context, Calendar day) {
        return !entries(context, day).isEmpty();
    }

    static int countOn(Context context, Calendar day) {
        return entries(context, day).size();
    }

    static void add(Context context, String text) {
        add(context, Calendar.getInstance(), text);
    }

    static void add(Context context, Calendar day, String text) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) return;
        String key = dayKey(day);
        boolean today = key.equals(dayKey(Calendar.getInstance()));
        JSONArray list = readArray(prefs(context).getString(key, null));
        try {
            list.put(new JSONObject()
                    .put("at", today ? System.currentTimeMillis() : 0L)
                    .put("text", value));
        } catch (Exception ignored) {
            return;
        }
        JSONArray kept = new JSONArray();
        int from = Math.max(0, list.length() - MAX_ENTRIES_PER_DAY);
        for (int i = from; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item != null) kept.put(item);
        }
        prefs(context).edit().putString(key, kept.toString()).apply();
    }

    /** 改某一条吃了什么。 */
    static void update(Context context, Calendar day, Entry target, String text) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) return;
        String key = dayKey(day);
        JSONArray list = readArray(prefs(context).getString(key, null));
        JSONArray kept = new JSONArray();
        boolean replaced = false;
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            if (!replaced && item.optLong("at", 0L) == target.at
                    && target.text.equals(item.optString("text", ""))) {
                try {
                    item.put("text", value);
                } catch (Exception ignored) { }
                replaced = true;
            }
            kept.put(item);
        }
        prefs(context).edit().putString(key, kept.toString()).apply();
    }

    /** 删掉某一条。 */
    static void remove(Context context, Calendar day, Entry target) {
        String key = dayKey(day);
        JSONArray list = readArray(prefs(context).getString(key, null));
        JSONArray kept = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            if (!removed && item.optLong("at", 0L) == target.at
                    && target.text.equals(item.optString("text", ""))) {
                removed = true;
                continue;
            }
            kept.put(item);
        }
        prefs(context).edit().putString(key, kept.toString()).apply();
    }

    static List<Entry> today(Context context) {
        return entries(context, Calendar.getInstance());
    }

    private static String dayKey(Calendar day) {
        return "d" + new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(day.getTime());
    }

    private static JSONArray readArray(String raw) {
        if (raw == null || raw.trim().isEmpty()) return new JSONArray();
        try {
            return new JSONArray(raw);
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
