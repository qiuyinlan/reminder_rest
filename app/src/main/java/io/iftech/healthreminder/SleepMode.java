package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.Toast;

/** Bedtime acknowledgment, never a measurement of actual sleep. No wakeup alarms. */
final class SleepMode {
    static final long GRACE = 10 * 60_000L;
    static final long MAX_DURATION = 12 * 60 * 60_000L;
    static final long FALLBACK_DURATION = 8 * 60 * 60_000L;
    /** 测试锁机只拦住 1 分钟，到点自己结束，不写睡眠记录。 */
    static final long TEST_DURATION = 60_000L;
    private SleepMode() { }
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("sleep_mode", Context.MODE_PRIVATE); }
    static boolean optedIn(Context c) { return prefs(c).getBoolean("consent", false); }
    static int boot(Context c) { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }

    /** 1 分钟测试锁机：有效期过了就清掉，不影响真正的睡眠会话。 */
    static long testEndAt(Context c) {
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        long start = p.getLong("test_start", 0), end = p.getLong("test_end", 0);
        if (start <= 0 && end <= 0) return 0;
        if (start <= 0 || now >= end || end - start > TEST_DURATION + 2000L
                || SystemClock.elapsedRealtime() >= p.getLong("test_elapsed_end", 0)) {
            p.edit().remove("test_start").remove("test_end")
                    .remove("test_elapsed_end").apply();
            return 0;
        }
        return end;
    }
    static boolean testActive(Context c) { return testEndAt(c) > 0; }

    /** 真正睡眠会话的结束时间；没有会话或已失效返回 0。 */
    static long sessionEndAt(Context c) {
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        long start = p.getLong("start", 0), end = p.getLong("end", 0);
        if (start <= 0) return 0;
        // 已开始的会话只能缩短，不能因后来修改结束时间而延长。
        long windowEnd = SleepReminderWindow.endAt(c, now);
        if (windowEnd > 0 && windowEnd < end) {
            end = windowEnd;
            p.edit().putLong("end", end).apply();
        }
        if (windowEnd == 0 || now < start || now >= end || end - start > MAX_DURATION
                || SystemClock.elapsedRealtime() >= p.getLong("elapsed_end", 0)
                || p.getInt("boot", -2) != boot(c)) {
            p.edit().remove("start").remove("end").remove("immediate")
                    .putBoolean("blocking", false).apply();
            return 0;
        }
        return end;
    }
    static long endAt(Context c) {
        long test = testEndAt(c);
        return test > 0 ? test : sessionEndAt(c);
    }
    static boolean active(Context c) { return endAt(c) > 0; }
    static boolean blocking(Context c) {
        if (testActive(c)) return true;
        long end = sessionEndAt(c);
        // consent 已经明确表示愿意拦截；本次确认时服务暂时没连上，等无障碍服务恢复后也要继续生效，
        // 不能因为一次 connected=false 就把整晚的拦截永久关掉。
        return end > 0 && optedIn(c)
                && (prefs(c).getBoolean("blocking", false) || AppWatchService.connected())
                && (prefs(c).getBoolean("immediate", false)
                || System.currentTimeMillis() >= prefs(c).getLong("start", 0) + GRACE);
    }

    /** 开始 1 分钟测试锁机；需要无障碍服务已经连接。 */
    static boolean startTest(Activity a) {
        if (!AppWatchService.connected()) {
            Toast.makeText(a, "先开启无障碍里的「应用休息提醒」服务，再测试锁机",
                    Toast.LENGTH_LONG).show();
            return false;
        }
        long now = System.currentTimeMillis();
        long end = now + TEST_DURATION;
        prefs(a).edit().putLong("test_start", now).putLong("test_end", end)
                .putLong("test_elapsed_end", SystemClock.elapsedRealtime() + TEST_DURATION).apply();
        AppWatchService.refreshSleep();
        Toast.makeText(a, "测试锁机开始：1 分钟内切到其他 App 会被遮挡，到点自动结束",
                Toast.LENGTH_LONG).show();
        return true;
    }
    static long cutoff(ReminderSettings.Rule wake, long now) {
        long next = 0;
        if (wake != null && wake.enabled) {
            if (wake.onceAt > now) next = wake.onceAt;
            else if (wake.onceAt == 0 && wake.specificTimeMode) {
                long cursor = now;
                for (int i = 0; i < 8; i++) {
                    long candidate = ReminderScheduleMath.nextTime(wake.timePointsSeconds, cursor, false);
                    if (candidate <= cursor) break;
                    java.util.Calendar day = java.util.Calendar.getInstance();
                    day.setTimeInMillis(candidate);
                    int bit = (day.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7;
                    if (wake.daysMask == 0 || (wake.daysMask & (1 << bit)) != 0) { next = candidate; break; }
                    day.set(java.util.Calendar.HOUR_OF_DAY, 23);
                    day.set(java.util.Calendar.MINUTE, 59);
                    day.set(java.util.Calendar.SECOND, 59);
                    cursor = day.getTimeInMillis();
                }
            }
        }
        return next > now ? Math.min(next, now + MAX_DURATION) : now + FALLBACK_DURATION;
    }
    /**
     * 到点自动进入睡眠拦截：不需要点「准备睡觉」，立即生效（不再等 10 分钟收尾）。
     * 只在已同意睡眠拦截、且当前仍在睡眠窗口内时生效。
     */
    static boolean autoStart(Context c) {
        if (!optedIn(c)) return false;
        long now = System.currentTimeMillis();
        long windowEnd = SleepReminderWindow.endAt(c, now);
        if (windowEnd <= 0) return false;
        if (sessionEndAt(c) > 0) return true;
        long end = Math.min(windowEnd, now + MAX_DURATION);
        prefs(c).edit().putLong("start", now).putLong("end", end)
                .putLong("elapsed_end", SystemClock.elapsedRealtime() + end - now)
                .putInt("boot", boot(c)).putBoolean("blocking", true)
                .putBoolean("immediate", true).apply();
        ReminderRecord.finish(c, "bedtime-" + now, "睡眠", ReminderRecord.KIND_BEDTIME,
                now, now, "到点自动进入睡眠拦截（非实际入睡）");
        ReminderScheduler.cancelSnooze(c, ReminderSettings.ROUTINE_SLEEP_ID);
        SleepReminderWindow.watch(c);
        ReminderReceiver.stopAlarmVibration(c, "auto sleep block started");
        ReminderOverlayWindow.dismiss(c);
        ((android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(703);
        AppWatchService.refreshSleep();
        return true;
    }

    static void acknowledge(Activity activity, String action) {
        if (!optedIn(activity)) {
            FormKit.showStyled(activity, new AlertDialog.Builder(activity)
                    .setTitle("准备睡觉")
                    .setMessage("仅记录准备睡觉，不代表已入睡。可自愿开启睡眠拦截：确认后留 10 分钟收尾，随后遮挡非白名单应用，至设定的睡眠霸屏结束时间自动关闭（最长 12 小时）。\n\n无障碍服务只观察前台应用包名，不读取页面内容、不上传。拦截页没有退出按钮；电话、紧急呼叫、桌面和系统设置始终放行，可在系统设置撤销权限。系统可能停止服务，不能保证强制锁机。")
                    .setPositiveButton("去开启", (d, w) -> {
                        prefs(activity).edit().putBoolean("consent", true).apply();
                        openSettings(activity);
                    })
                    .setNeutralButton("仅记录", (d, w) -> finishAcknowledgment(activity, action))
                    .setNegativeButton("取消", null).create());
            return;
        }
        finishAcknowledgment(activity, action);
    }
    static void finishAcknowledgment(Activity a, String action) {
        long windowEnd = SleepReminderWindow.endAt(a, System.currentTimeMillis());
        if (windowEnd == 0) { a.finish(); return; }
        if (sessionEndAt(a) <= 0) {
            long now = System.currentTimeMillis();
            boolean consented = optedIn(a);
            boolean connected = AppWatchService.connected();
            long end = Math.min(windowEnd, now + MAX_DURATION);
            prefs(a).edit().putLong("start", now).putLong("end", end)
                    .putLong("elapsed_end", android.os.SystemClock.elapsedRealtime() + end - now)
                    .putInt("boot", boot(a)).putBoolean("blocking", consented)
                    .putBoolean("immediate", false).apply();
            ReminderRecord.finish(a, "bedtime-" + now, action, ReminderRecord.KIND_BEDTIME,
                    now, now, "准备睡觉（非实际入睡）");
            String message = consented
                    ? (connected ? "已记录准备睡觉，10 分钟后拦截"
                    : "已记录准备睡觉；无障碍服务未连接，连上后拦截")
                    : "已记录准备睡觉；睡眠拦截未开启";
            Toast.makeText(a, message, Toast.LENGTH_LONG).show();
        }
        ReminderScheduler.cancelSnooze(a, ReminderSettings.ROUTINE_SLEEP_ID);
        ReminderScheduler.resetNext(a, ReminderSettings.ROUTINE_SLEEP_ID);
        ReminderScheduler.update(a);
        ReminderReceiver.stopAlarmVibration(a, "bedtime acknowledged");
        ReminderOverlayWindow.dismiss(a);
        ((android.app.NotificationManager) a.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(703);
        AppWatchService.refreshSleep();
        a.finish();
    }
    static String status(Context c) {
        if (testActive(c)) return "测试锁机中 · 1 分钟内自动结束";
        if (!optedIn(c)) return "未开启";
        if (!AppWatchService.connected()) return "服务未连接 · 未拦截";
        if (!active(c)) return "已授权 · 等待下次睡前确认";
        if (!prefs(c).getBoolean("blocking", false)) return "本次未拦截 · 下次确认时开启";
        return blocking(c) ? "拦截中" : "10 分钟收尾中";
    }
    static void configure(Activity a) {
        if (!optedIn(a)) {
            FormKit.showStyled(a, new AlertDialog.Builder(a).setTitle("睡眠拦截")
                    .setMessage("自愿启用后，每次确认准备睡觉会留 10 分钟收尾，再遮挡非白名单应用，至设定的睡眠霸屏结束时间自动关闭（最多 12 小时）。只观察前台应用包名，不读取页面内容、不上传。\n\n拦截页没有退出按钮；电话、紧急呼叫、桌面和系统设置放行。可在系统设置关闭无障碍服务，重启结束本次拦截。系统可能停止服务，不能保证强制锁机。")
                    .setPositiveButton("同意开启", (d, w) -> {
                        prefs(a).edit().putBoolean("consent", true).apply(); openSettings(a);
                    }).setNegativeButton("取消", null).create());
        } else {
            FormKit.options(a, "睡眠拦截 · " + status(a), new String[]{
                    "测试锁机（1 分钟）", "系统设置", "关闭功能"
            }, 2, which -> {
                if (which == 0) {
                    startTest(a);
                } else if (which == 1) {
                    openSettings(a);
                } else {
                    prefs(a).edit().putBoolean("consent", false)
                            .putBoolean("blocking", false).putBoolean("immediate", false).apply();
                    AppWatchService.refreshSleep();
                    a.recreate();
                }
            });
        }
    }
    private static void openSettings(Activity a) {
        try { a.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
        catch (RuntimeException e) { Toast.makeText(a, "请在系统设置中开启应用休息提醒服务", Toast.LENGTH_LONG).show(); }
    }
}
