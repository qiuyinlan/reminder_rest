package io.iftech.healthreminder;

import android.content.Context;

import java.util.UUID;

/**
 * 首页「抽一个」里直接勾任务时用的写回逻辑。
 * 只记录主任务本身：子任务要自己勾才记录。
 */
final class TaskInlineToggle {
    private TaskInlineToggle() { }

    static void setMainDone(Context context, ReminderSettings.Rule task, long dayStart,
                            boolean willBeDone) {
        if (!willBeDone) {
            ReminderRecord.deleteCompletion(context, ReminderSettings.MODULE_TASK,
                    task.title, dayStart);
            ReminderSettings.unmarkCompleted(context, task.id);
            return;
        }

        long now = System.currentTimeMillis();
        ReminderRecord.finish(context, UUID.randomUUID().toString(), task.title,
                ReminderRecord.KIND_DONE, now, now, "任务清单勾选", ReminderSettings.MODULE_TASK);
        ReminderSettings.markCompleted(context, task.id, Math.max(1, task.dailyTarget));
    }
}
