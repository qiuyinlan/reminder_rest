package io.iftech.healthreminder;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** 通知提醒的随机抽取与快捷完成：只取当日未完成的任务，不取微习惯。 */
final class TaskReminderPrompt {
    private TaskReminderPrompt() { }

    static final class Pick {
        final int taskId;
        final String title;

        Pick(int taskId, String title) {
            this.taskId = taskId;
            this.title = title;
        }
    }

    /** 从今天所有未完成任务里随机抽一条；没有可抽的返回 null。 */
    static Pick randomPending(Context context, long dayStart, Random random) {
        List<ReminderSettings.Rule> pending = new ArrayList<>();
        for (ReminderSettings.Rule task : Tasks.today(context)) {
            if (!ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK,
                    task.title, dayStart)) {
                pending.add(task);
            }
        }
        if (pending.isEmpty()) return null;
        ReminderSettings.Rule chosen = pending.get(random.nextInt(pending.size()));
        return new Pick(chosen.id, chosen.title);
    }

    /** 通知正文：XX任务完成了没有？ */
    static String message(String title) {
        String name = title == null ? "" : title.trim();
        if (name.isEmpty()) name = "今天的任务";
        return name + "完成了没有？";
    }

    /** 通知上的「完成了」：与任务清单勾选写同一份完成记录。 */
    static void complete(Context context, int ruleId, long dayStart) {
        ReminderSettings.Rule task = ReminderSettings.ruleById(context, ruleId);
        if (task == null) return;
        long now = System.currentTimeMillis();
        ReminderRecord.finish(context, UUID.randomUUID().toString(), task.title,
                ReminderRecord.KIND_DONE, now, now, "通知提醒完成", ReminderSettings.MODULE_TASK);
        ReminderSettings.markCompleted(context, task.id, Math.max(1, task.dailyTarget));
        TaskProgress.clear(context, task.id, dayStart);
        SingleReminder.onOwnerCompletion(context, task.id);
        LockCardNotification.refresh(context);
    }
}
