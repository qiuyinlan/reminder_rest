package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * 睡眠分数：每天记一个 1–5 分。首页点月亮记，统计页月历上按分数深浅画出来。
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

    static void clear(Context context, Calendar day) {
        prefs(context).edit().remove(dayKey(day)).apply();
    }

    static Calendar today() {
        return Calendar.getInstance();
    }

    private static String dayKey(Calendar day) {
        return "d" + new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(day.getTime());
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
