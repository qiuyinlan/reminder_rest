package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * 睡眠：每天一个 1–5 分，可选再记一句（睡得好不好、做了什么梦之类）。
 * 首页点月亮记分，统计页月历按分数深浅画月亮。
 */
final class SleepLog {
    private static final String PREFS = "sleep_log";
    static final int MIN = 1;
    static final int MAX = 5;

    private SleepLog() { }

    /** 某天的分数；没记过返回 0。 */
    static int score(Context context, Calendar day) {
        return prefs(context).getInt(dayKey(day), 0);
    }

    static boolean hasOn(Context context, Calendar day) {
        return score(context, day) > 0;
    }

    static void setScore(Context context, Calendar day, int score) {
        int safe = Math.max(MIN, Math.min(MAX, score));
        prefs(context).edit().putInt(dayKey(day), safe).apply();
    }

    /** 那天顺手记的一句；没有就返回空串。 */
    static String note(Context context, Calendar day) {
        return prefs(context).getString(noteKey(day), "");
    }

    static void setNote(Context context, Calendar day, String text) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) prefs(context).edit().remove(noteKey(day)).apply();
        else prefs(context).edit().putString(noteKey(day), value).apply();
    }

    static void clear(Context context, Calendar day) {
        prefs(context).edit().remove(dayKey(day)).remove(noteKey(day)).apply();
    }

    static Calendar today() {
        return Calendar.getInstance();
    }

    private static String dayKey(Calendar day) {
        return "d" + stamp(day);
    }

    private static String noteKey(Calendar day) {
        return "n" + stamp(day);
    }

    private static String stamp(Calendar day) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(day.getTime());
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
