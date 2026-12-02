package io.iftech.healthreminder;

import android.content.Context;

/** 锁屏卡片的勾选动作：任务和微习惯各自的完成/撤销，都从这里走。 */
final class LockCardActions {

    static final int KIND_TASK = 1;
    static final int KIND_HABIT = 2;

    private LockCardActions() { }

    static void toggle(Context context, int kind, int id) {
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        if (kind == KIND_TASK) {
            toggleTask(context, id, dayStart);
        } else if (kind == KIND_HABIT) {
            boolean done = Habits.isCompletedToday(context, id, dayStart);
            Habits.toggleCompletion(context, id, dayStart, !done);
        }
    }

    private static void toggleTask(Context context, int id, long dayStart) {
        ReminderSettings.Rule task = ReminderSettings.ruleById(context, id);
        if (task == null) return;
        boolean done = ReminderSettings.completedAt(context, task.id, dayStart) > 0L;
        if (done) {
            for (ReminderSettings.Rule sub : Subtasks.of(context, task.id)) {
                if (Subtasks.doneToday(context, task.id, sub.title, dayStart)) {
                    Subtasks.toggleQuiet(context, task.id, sub.title, true, dayStart);
                }
            }
            ReminderRecord.deleteCompletion(context, task.module, task.title, dayStart);
            ReminderSettings.unmarkCompleted(context, task.id);
        } else {
            for (ReminderSettings.Rule sub : Subtasks.of(context, task.id)) {
                if (!Subtasks.doneToday(context, task.id, sub.title, dayStart)) {
                    Subtasks.toggleQuiet(context, task.id, sub.title, false, dayStart);
                }
            }
            long now = System.currentTimeMillis();
            ReminderRecord.finish(context, java.util.UUID.randomUUID().toString(), task.title,
                    ReminderRecord.KIND_DONE, now, now, "锁屏任务卡勾选", task.module);
            ReminderSettings.markCompleted(context, task.id, Math.max(1, task.dailyTarget));
        }
    }
}
