package io.iftech.healthreminder;

import android.content.Context;

/**
 * 任务定时提醒的呈现方式二选一：
 * - 锁屏任务卡（原行为：全屏任务页 / 锁屏卡片）
 * - 通知提醒（普通状态栏通知，随机抽一条当日未完成任务追问）
 */
final class TaskReminderMode {
    static final String PREF = "task_reminder_mode";
    static final String LOCK_CARD = "lock_card";
    static final String NOTIFICATION = "notification";

    private TaskReminderMode() { }

    static String get(Context context) {
        return ReminderSettings.prefs(context).getString(PREF, LOCK_CARD);
    }

    static boolean isNotification(Context context) {
        return NOTIFICATION.equals(get(context));
    }

    static void set(Context context, String mode) {
        String value = NOTIFICATION.equals(mode) ? NOTIFICATION : LOCK_CARD;
        ReminderSettings.prefs(context).edit().putString(PREF, value).apply();
    }

    /** 切到通知提醒时，把常驻的锁屏任务卡一并收掉，避免两边都弹。 */
    static void apply(Context context, String mode) {
        set(context, mode);
        if (isNotification(context)) {
            LockCardNotification.setEnabled(context, false);
            LockScreenCardService.setEnabled(context, false);
            LockScreenCardService.cancelLaunch(context);
        }
    }

    static String label(Context context) {
        return isNotification(context) ? "通知提醒" : "锁屏任务卡";
    }
}
