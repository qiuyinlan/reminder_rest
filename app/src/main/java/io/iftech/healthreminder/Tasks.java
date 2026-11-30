package io.iftech.healthreminder;

import android.content.Context;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** 任务（module=task）的日期过滤：设成「之后」的任务今天不显示也不提醒。 */
final class Tasks {
    private Tasks() { }

    static List<ReminderSettings.Rule> all(Context context) {
        return ReminderSettings.moduleRules(context, ReminderSettings.MODULE_TASK);
    }

    /** 今天该出现在清单里的任务。 */
    static List<ReminderSettings.Rule> today(Context context) {
        return forDay(context, System.currentTimeMillis());
    }

    /** 某一天该出现在清单里的任务：单次任务只算当天，每周任务看星期，每天/间隔任务天天有。 */
    static List<ReminderSettings.Rule> forDay(Context context, long dayMillis) {
        long dayStart = ReminderRecord.dayStart(dayMillis);
        long dayEnd = dayStart + 24 * 60 * 60 * 1000L;
        List<ReminderSettings.Rule> result = new ArrayList<>();
        for (ReminderSettings.Rule task : all(context)) {
            if (task.isOnceSchedule()) {
                if (task.onceAt >= dayStart && task.onceAt < dayEnd) result.add(task);
                continue;
            }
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
