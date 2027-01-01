package io.iftech.healthreminder;

import android.content.Context;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** 任务（module=task）的日期过滤：设成「之后」的任务今天不显示也不提醒。 */
final class Tasks {
    private Tasks() { }

    static List<ReminderSettings.Rule> all(Context context) {
        List<ReminderSettings.Rule> rules = ReminderSettings.moduleRules(context,
                ReminderSettings.MODULE_TASK);
        // 宝箱 /「刚想到的」背后会生成 module=task 的规则用来挂子任务，
        // 但它们是独立的收件箱，不算今日任务，不能进首页抽取或今日完成统计。
        List<Integer> ideaIds = FocusStore.ideaRuleIds(context);
        if (ideaIds.isEmpty()) return rules;
        List<ReminderSettings.Rule> result = new ArrayList<>();
        for (ReminderSettings.Rule rule : rules) {
            if (!ideaIds.contains(rule.id)) result.add(rule);
        }
        return result;
    }

    /** 今天该出现在清单里的任务。 */
    static List<ReminderSettings.Rule> today(Context context) {
        return forDay(context, System.currentTimeMillis());
    }

    /** 某一天该出现在清单里的任务：单次任务只算当天，每周任务看星期，每天/间隔任务天天有。 */
    static List<ReminderSettings.Rule> forDay(Context context, long dayMillis) {
        long dayStart = ReminderRecord.dayStart(dayMillis);
        long dayEnd = dayStart + 24 * 60 * 60 * 1000L;
        long todayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<ReminderSettings.Rule> result = new ArrayList<>();
        for (ReminderSettings.Rule task : all(context)) {
            if (task.isOnceSchedule()) {
                if (task.onceAt >= dayStart && task.onceAt < dayEnd) {
                    result.add(task);
                } else if (dayStart == todayStart && task.onceAt < dayStart
                        && !completedBetween(context, task,
                                ReminderRecord.dayStart(task.onceAt), dayStart)) {
                    // 过了那天还没做：顺延进「今天」的清单。不改原日期，也不会复制到后面每一天，
                    // 做完一次之后就再也不出现了。
                    result.add(task);
                }
                continue;
            }
            // 旧版快速新建留下的「每天 9 点」任务：完成过一次后就当单次任务，别再每天出现
            if (isLegacyQuickTask(task) && completedBefore(context, task, dayStart)) continue;
            if (task.isWeeklySchedule()) {
                Calendar cal = Calendar.getInstance();
                cal.setTimeInMillis(dayStart);
                if (task.matchesWeekday(cal.get(Calendar.DAY_OF_WEEK))) result.add(task);
                continue;
            }
            result.add(task);
        }
        return result;
    }

    /** 旧版 + 快速新建的默认形状：每天 9:00、无星期限制。 */
    static boolean isLegacyQuickTask(ReminderSettings.Rule task) {
        return ReminderSettings.MODULE_TASK.equals(task.module)
                && !task.isOnceSchedule()
                && task.specificTimeMode
                && task.daysMask == 0
                && task.intervalSeconds == 24 * 60 * 60
                && task.start == 9 * 60 && task.end == 9 * 60
                && task.timePointsSeconds.size() == 1
                && task.timePointsSeconds.get(0) == 9 * 3600;
    }

    /** 这条任务在 [fromMillis, toMillis) 之间有没有完成过。 */
    private static boolean completedBetween(Context context, ReminderSettings.Rule task,
                                            long fromMillis, long toMillis) {
        for (ReminderRecord record : ReminderRecord.all(context)) {
            if (!ReminderRecord.KIND_DONE.equals(record.kind)) continue;
            if (!ReminderSettings.MODULE_TASK.equals(record.module)) continue;
            if (!record.action.equals(task.title)) continue;
            if (record.endedAt >= fromMillis && record.endedAt < toMillis) return true;
        }
        return false;
    }

    /** 这条任务在 dayStart 之前有没有完成过。 */
    static boolean completedBefore(Context context, ReminderSettings.Rule task, long dayStart) {
        for (ReminderRecord record : ReminderRecord.all(context)) {
            if (!ReminderRecord.KIND_DONE.equals(record.kind)) continue;
            if (!ReminderSettings.MODULE_TASK.equals(record.module)) continue;
            if (!record.action.equals(task.title)) continue;
            if (record.endedAt < dayStart) return true;
        }
        return false;
    }

    static boolean isForToday(ReminderSettings.Rule task, long now) {
        long dayStart = ReminderRecord.dayStart(now);
        long dayEnd = dayStart + 24 * 60 * 60 * 1000L;
        if (task.isOnceSchedule()) return task.onceAt >= dayStart && task.onceAt < dayEnd;
        if (task.isWeeklySchedule()) {
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(dayStart);
            return task.matchesWeekday(cal.get(Calendar.DAY_OF_WEEK));
        }
        return true;
    }

    static long endOfDay(long now) {
        long dayStart = ReminderRecord.dayStart(now);
        return dayStart + 24 * 60 * 60 * 1000L - 1;
    }
}
