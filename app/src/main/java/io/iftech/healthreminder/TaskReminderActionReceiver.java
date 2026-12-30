package io.iftech.healthreminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import androidx.core.app.NotificationManagerCompat;

/** 通知提醒上的「完成了」快捷动作。 */
public final class TaskReminderActionReceiver extends BroadcastReceiver {
    static final String ACTION_DONE = "io.iftech.healthreminder.action.TASK_REMINDER_DONE";
    static final int NOTIFICATION_ID = 708;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_DONE.equals(intent.getAction())) return;
        int taskId = intent.getIntExtra("task_id", -1);
        if (taskId < 0) return;
        ReminderSettings.Rule task = ReminderSettings.ruleById(context, taskId);
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        TaskReminderPrompt.complete(context, taskId, dayStart);
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
        String title = task == null ? "任务" : task.title;
        Toast.makeText(context, "已勾掉「" + title + "」", Toast.LENGTH_SHORT).show();
    }
}
