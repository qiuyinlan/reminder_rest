package io.iftech.healthreminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Log.i("HealthReminderAlarm", "refreshing schedules after "
                + (intent == null ? "unknown event" : intent.getAction()));
        if (intent != null && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            // Do not silently resume a bedtime restriction after reboot.
            SleepMode.prefs(context).edit().remove("start").remove("end")
                    .remove("immediate").putBoolean("blocking", false).apply();
            RestMode.clear(context);
        }
        AppWatchService.refreshSleep();
        ReminderScheduler.refreshSchedulesForClockChange(context);
        // 开机/更新后把锁屏任务卡恢复起来（用户开过、且没切到通知提醒时才启动）
        if (LockScreenCardService.isEnabled(context) && !TaskReminderMode.isNotification(context)) {
            LockScreenCardService.start(context);
        }
        if (RedPacketStore.isEnabled(context)) {
            RedPacketBubbleService.sync(context);
        }
    }
}
