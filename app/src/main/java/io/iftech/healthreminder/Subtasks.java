package io.iftech.healthreminder;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 子任务：挂在某个任务下面的小条目（流程式拆解）。
 * 复用 ReminderSettings.Rule 存，module = subtask，deckId 存父任务 id，
 * step 字段存顺序（从 0 开始），不排独立闹钟；
 * 完成情况记在 ReminderRecord，module 也用 subtask。
 */
final class Subtasks {
    private Subtasks() { }

    static List<ReminderSettings.Rule> of(Context context, int parentId) {
        List<ReminderSettings.Rule> result = new ArrayList<>();
        for (ReminderSettings.Rule rule : ReminderSettings.scheduledRules(context)) {
            if (rule.isSubtaskModule() && parentKey(parentId).equals(rule.deckId)) result.add(rule);
        }
        Collections.sort(result, (a, b) -> Integer.compare(a.step, b.step));
        return result;
    }

    static int count(Context context, int parentId, long dayStart) {
        int done = 0;
        for (ReminderSettings.Rule rule : of(context, parentId)) {
            if (doneToday(context, parentId, rule.title, dayStart)) done++;
        }
        return done;
    }

    static ReminderSettings.Rule add(Context context, int parentId, String title, int step) {
        ReminderSettings.Rule rule = ReminderSettings.Rule
                .withIntervalSeconds(ReminderSettings.nextRuleId(context), title, 0, 0, 24 * 3600, 1, true, false)
                .withModule(ReminderSettings.MODULE_SUBTASK)
                .withDeck(parentKey(parentId), false)
                .withStep(step);
        ReminderSettings.upsertRule(context, rule);
        return rule;
    }

    static boolean allCompleted(Context context, int parentId, long dayStart) {
        List<ReminderSettings.Rule> list = of(context, parentId);
        if (list.isEmpty()) return false;
        for (ReminderSettings.Rule rule : list) {
            if (!doneToday(context, parentId, rule.title, dayStart)) return false;
        }
        return true;
    }

    static void delete(Context context, ReminderSettings.Rule subtask) {
        ReminderSettings.deleteRule(context, subtask.id);
    }

    static void deleteForParent(Context context, int parentId) {
        for (ReminderSettings.Rule rule : of(context, parentId)) {
            ReminderSettings.deleteRule(context, rule.id);
        }
    }

    static boolean doneToday(Context context, int parentId, String title, long dayStart) {
        return latestCompletion(context, parentId, title,
                completionStart(context, parentId, dayStart), dayStart + 24 * 60 * 60 * 1000L) > 0;
    }

    /** 单次任务的步骤只做一次；改期也保留进度，不能用可变的 onceAt 作下界。 */
    private static long completionStart(Context context, int parentId, long dayStart) {
        ReminderSettings.Rule parent = ReminderSettings.ruleById(context, parentId);
        return parent != null && ReminderSettings.MODULE_TASK.equals(parent.module)
                && parent.isOnceSchedule() ? Long.MIN_VALUE : dayStart;
    }

    /** 返回子任务当天最后一次完成时间，供复盘时间线使用（不继承旧日期）。 */
    static long completedAt(Context context, int parentId, String title, long dayStart) {
        return latestCompletion(context, parentId, title, dayStart, dayStart + 24 * 60 * 60 * 1000L);
    }

    private static long latestCompletion(Context context, int parentId, String title,
                                         long fromMillis, long toMillis) {
        String key = recordKey(parentId, title);
        long latest = 0L;
        for (ReminderRecord record : ReminderRecord.all(context)) {
            if (!ReminderSettings.MODULE_SUBTASK.equals(record.module)) continue;
            if (!ReminderRecord.KIND_DONE.equals(record.kind)) continue;
            if (!key.equals(record.action)) continue;
            if (record.endedAt >= fromMillis && record.endedAt < toMillis) {
                latest = Math.max(latest, record.endedAt);
            }
        }
        return latest;
    }

    static void toggle(Context context, int parentId, String title, boolean done, long dayStart) {
        toggle(context, parentId, title, done, dayStart, true);
    }

    /** 大任务完成时，把还没勾的子任务一并勾上。 */
    static void completeAll(Context context, int parentId, long dayStart) {
        for (ReminderSettings.Rule sub : of(context, parentId)) {
            if (!doneToday(context, parentId, sub.title, dayStart)) {
                toggleQuiet(context, parentId, sub.title, false, dayStart);
            }
        }
    }

    /** 大任务取消完成时，子任务也跟着撤回去。 */
    static void revertAll(Context context, int parentId, long dayStart) {
        for (ReminderSettings.Rule sub : of(context, parentId)) {
            if (doneToday(context, parentId, sub.title, dayStart)) {
                toggleQuiet(context, parentId, sub.title, true, dayStart);
            }
        }
    }

    /**
     * 批量勾选场景用的安静版：只改子任务，不联动大任务。
     * （大任务自己那边已经在写了，再联动会重复计数）
     */
    static void toggleQuiet(Context context, int parentId, String title, boolean done, long dayStart) {
        toggle(context, parentId, title, done, dayStart, false);
    }

    private static void toggle(Context context, int parentId, String title, boolean done,
                               long dayStart, boolean syncParent) {
        String key = recordKey(parentId, title);
        if (done) {
            // 与勾选状态使用同一范围，连同旧日期的重复完成记录一起撤销。
            ReminderRecord.deleteCompletion(context, ReminderSettings.MODULE_SUBTASK, key,
                    completionStart(context, parentId, dayStart), dayStart + 24 * 60 * 60 * 1000L);
            if (syncParent && !allCompleted(context, parentId, dayStart)) {
                // 撤了一步，大任务就不该还挂着完成
                revertParent(context, parentId, dayStart);
            }
        } else {
            long now = System.currentTimeMillis();
            ReminderRecord.finish(context, java.util.UUID.randomUUID().toString(), key,
                    ReminderRecord.KIND_DONE, now, now, "子任务勾选", ReminderSettings.MODULE_SUBTASK);
            if (syncParent) autoCompleteParent(context, parentId, dayStart);
        }
    }

    /** 最后一步勾完，大任务自动跟着完成，不用再手动打一次勾。 */
    private static void autoCompleteParent(Context context, int parentId, long dayStart) {
        if (!allCompleted(context, parentId, dayStart)) return;
        ReminderSettings.Rule parent = ReminderSettings.ruleById(context, parentId);
        if (parent == null) return;
        // 只有任务模块能这么自动勾；微习惯、卡片有自己的完成逻辑
        if (!ReminderSettings.MODULE_TASK.equals(parent.module)) return;
        if (ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK, parent.title, dayStart)) {
            return;
        }
        long now = System.currentTimeMillis();
        ReminderRecord.finish(context, java.util.UUID.randomUUID().toString(), parent.title,
                ReminderRecord.KIND_DONE, now, now, "子任务全部完成", ReminderSettings.MODULE_TASK);
        ReminderSettings.markCompleted(context, parentId, Math.max(1, parent.dailyTarget));
    }

    /** 子任务又被拆开一条，把大任务的完成撤回去。 */
    private static void revertParent(Context context, int parentId, long dayStart) {
        ReminderSettings.Rule parent = ReminderSettings.ruleById(context, parentId);
        if (parent == null) return;
        if (!ReminderSettings.MODULE_TASK.equals(parent.module)) return;
        if (!ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK, parent.title, dayStart)) {
            return;
        }
        ReminderRecord.deleteCompletion(context, ReminderSettings.MODULE_TASK, parent.title, dayStart);
        ReminderSettings.unmarkCompleted(context, parentId);
    }

    static void swapStep(Context context, int parentId, int step1, int step2) {
        List<ReminderSettings.Rule> list = of(context, parentId);
        for (ReminderSettings.Rule rule : list) {
            if (rule.step == step1) {
                ReminderSettings.upsertRule(context, rule.withStep(step2));
            } else if (rule.step == step2) {
                ReminderSettings.upsertRule(context, rule.withStep(step1));
            }
        }
    }

    static int firstIncompleteScrollOffset(Context context, int parentId, long dayStart) {
        List<ReminderSettings.Rule> list = of(context, parentId);
        float density = context.getResources().getDisplayMetrics().density;
        int itemWidth = (int) (120 * density); // 估算每个子任务宽度 + 间距
        for (ReminderSettings.Rule rule : list) {
            if (!doneToday(context, parentId, rule.title, dayStart)) {
                return rule.step * itemWidth;
            }
        }
        return 0;
    }

    private static String recordKey(int parentId, String title) {
        return parentKey(parentId) + ":" + title;
    }

    static String parentKey(int parentId) {
        return "p" + parentId;
    }

    static int parentIdOf(ReminderSettings.Rule subtask) {
        if (subtask == null || !subtask.isSubtaskModule()
                || subtask.deckId == null || !subtask.deckId.startsWith("p")) return -1;
        try {
            return Integer.parseInt(subtask.deckId.substring(1));
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }
}
