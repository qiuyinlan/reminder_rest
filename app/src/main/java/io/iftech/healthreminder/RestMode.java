package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

/** 休息霸屏：到点开始、按设定的分钟数自动结束，复用睡眠拦截的无障碍遮挡。 */
final class RestMode {
    static final long MAX_DURATION = 180 * 60_000L;
    private static final String PREFS = "rest_mode";
    private RestMode() { }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static int durationMinutes(Context context, int ruleId) {
        int minutes = prefs(context).getInt("duration_" + ruleId, 10);
        return Math.max(1, Math.min(180, minutes));
    }

    static void saveDurationMinutes(Context context, int ruleId, int minutes) {
        prefs(context).edit().putInt("duration_" + ruleId,
                Math.max(1, Math.min(180, minutes))).apply();
    }

    private static int boot(Context context) {
        return Settings.Global.getInt(context.getContentResolver(),
                Settings.Global.BOOT_COUNT, -1);
    }

    static long endAt(Context context) {
        SharedPreferences p = prefs(context);
        long now = System.currentTimeMillis();
        long start = p.getLong("start", 0L), end = p.getLong("end", 0L);
        if (start <= 0L) return 0L;
        if (now < start || now >= end || end - start > MAX_DURATION
                || android.os.SystemClock.elapsedRealtime() >= p.getLong("elapsed_end", 0L)
                || p.getInt("boot", -2) != boot(context)) {
            clear(context);
            return 0L;
        }
        return end;
    }

    static boolean active(Context context) {
        return endAt(context) > 0L;
    }

    static boolean blocking(Context context) {
        return active(context);
    }

    static String title(Context context) {
        String value = prefs(context).getString("title", "");
        return value == null || value.trim().isEmpty() ? "休息一下" : value.trim();
    }

    static boolean start(Context context, String title, int minutes) {
        if (SleepMode.active(context) || active(context)) return false;
        long now = System.currentTimeMillis();
        long duration = Math.max(1, Math.min(180, minutes)) * 60_000L;
        long end = Math.min(now + duration, now + MAX_DURATION);
        prefs(context).edit()
                .putLong("start", now)
                .putLong("end", end)
                .putLong("elapsed_end", android.os.SystemClock.elapsedRealtime() + (end - now))
                .putInt("boot", boot(context))
                .putString("title", title == null || title.trim().isEmpty() ? "休息一下" : title.trim())
                .apply();
        AppWatchService.refreshSleep();
        return true;
    }

    static void clear(Context context) {
        prefs(context).edit().remove("start").remove("end").remove("elapsed_end")
                .remove("boot").remove("title").apply();
    }
}
