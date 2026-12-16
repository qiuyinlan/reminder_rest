package io.iftech.healthreminder;

import android.content.Context;
import java.util.Calendar;

/** 睡眠提醒和确认后的拦截共用截止时间；窗口左闭右开，相同起止时间不霸屏。 */
final class SleepReminderWindow {
    private SleepReminderWindow() { }

    static int endMinute(Context c) {
        int saved = ReminderSettings.prefs(c).getInt("sleep_reminder_end_minute", -1);
        if (saved >= 0 && saved < 1440) return saved;
        // 升级默认沿用起床时间（即使起床提醒关闭），没有有效配置时用 07:00。
        for (ReminderSettings.Rule rule : ReminderSettings.routineRules(c)) {
            if (rule.id == ReminderSettings.ROUTINE_WAKE_ID) {
                for (int point : rule.timePointsSeconds) {
                    if (point >= 0 && point < 86400) return point / 60;
                }
            }
        }
        return 7 * 60;
    }

    static void saveEndMinute(Context c, int minute) {
        ReminderSettings.prefs(c).edit().putInt("sleep_reminder_end_minute", minute).apply();
        AppWatchService.refreshSleep();
    }

    static long endAt(Context c, long now) {
        if (!ReminderSettings.enabled(c)) return 0;
        for (ReminderSettings.Rule rule : ReminderSettings.routineRules(c)) {
            if (rule.id == ReminderSettings.ROUTINE_SLEEP_ID) return endAt(rule, endMinute(c), now);
        }
        return 0;
    }

    static boolean suppress(Context c) {
        return endAt(c, System.currentTimeMillis()) == 0 || SleepMode.active(c);
    }

    static long endAt(ReminderSettings.Rule rule, int endMinute, long now) {
        if (rule == null || !rule.enabled || endMinute < 0 || endMinute >= 1440) return 0;
        if (rule.onceAt > 0) return windowEnd(rule.onceAt, endMinute, now);
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(now);
        for (int offset = 0; offset < 2; offset++, day.add(Calendar.DATE, -1)) {
            int bit = (day.get(Calendar.DAY_OF_WEEK) + 5) % 7;
            if (rule.daysMask != 0 && (rule.daysMask & (1 << bit)) == 0) continue;
            if (!rule.specificTimeMode || rule.timePointsSeconds.isEmpty()) {
                long end = pointEnd(day, rule.start * 60, endMinute, now);
                if (end > 0) return end;
            } else {
                for (int point : rule.timePointsSeconds) {
                    long end = pointEnd(day, point, endMinute, now);
                    if (end > 0) return end;
                }
            }
        }
        return 0;
    }

    private static long pointEnd(Calendar day, int point, int endMinute, long now) {
        if (point < 0 || point >= 86400) return 0;
        Calendar start = (Calendar) day.clone();
        start.set(Calendar.HOUR_OF_DAY, point / 3600);
        start.set(Calendar.MINUTE, point / 60 % 60);
        start.set(Calendar.SECOND, point % 60);
        start.set(Calendar.MILLISECOND, 0);
        return windowEnd(start.getTimeInMillis(), endMinute, now);
    }

    private static long windowEnd(long start, int endMinute, long now) {
        Calendar end = Calendar.getInstance();
        end.setTimeInMillis(start);
        int startSecond = end.get(Calendar.HOUR_OF_DAY) * 3600
                + end.get(Calendar.MINUTE) * 60 + end.get(Calendar.SECOND);
        if (startSecond == endMinute * 60) return 0;
        if (endMinute * 60 < startSecond) end.add(Calendar.DATE, 1);
        end.set(Calendar.HOUR_OF_DAY, endMinute / 60);
        end.set(Calendar.MINUTE, endMinute % 60);
        end.set(Calendar.SECOND, 0);
        end.set(Calendar.MILLISECOND, 0);
        long cutoff = end.getTimeInMillis();
        return now >= start && now < cutoff ? cutoff : 0;
    }

    // 不依赖无障碍授权：普通悬浮窗、通知响铃也必须到点结束。
    private static final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private static Runnable expiry;
    static void watch(Context context) {
        Context c = context.getApplicationContext();
        if (expiry != null) handler.removeCallbacks(expiry);
        expiry = new Runnable() {
            @Override public void run() {
                if (!suppress(c)) { handler.postDelayed(this, 1000); return; }
                ReminderOverlayWindow.dismissSleep(c);
                ReminderScheduler.cancelSnooze(c, ReminderSettings.ROUTINE_SLEEP_ID);
                if (ReminderScheduler.screenOffAlarmSessionActive(c, ReminderSettings.ROUTINE_SLEEP_ID)) {
                    ReminderReceiver.stopAlarmVibration(c, "sleep window ended");
                }
                android.app.NotificationManager manager = (android.app.NotificationManager)
                        c.getSystemService(Context.NOTIFICATION_SERVICE);
                for (android.service.notification.StatusBarNotification n : manager.getActiveNotifications()) {
                    if (n.getId() == 703 && n.getNotification().extras.getInt("reminder_rule_id", -1)
                            == ReminderSettings.ROUTINE_SLEEP_ID) manager.cancel(703);
                }
                expiry = null;
            }
        };
        handler.post(expiry);
    }
}
