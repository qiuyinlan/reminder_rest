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
        ReminderScheduler.refreshSchedulesForClockChange(context);
        // 开机/更新后把锁屏任务卡恢复起来（用户开过才会启动）
        if (LockScreenCardService.isEnabled(context)) {
            LockScreenCardService.start(context);
        }
    }
}
