package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * 事项（module=body）、任务（module=task）和微习惯的「单独提醒」。
 *
 * 事项/任务单独提醒只覆盖原规则的排期，规则 id 不变，所以完成计数、删除和原有提醒都不需要另建一条规则；
 * 未开启或关闭时不用覆盖，原提醒完全照旧。微习惯原本没有排期，开启后才创建一条 module=habit 的规则。
 */
final class SingleReminder {
    /** 微习惯单独提醒规则的 id 区间，避开任务 id 和 Habits.parentId（专注槽位也用那个 id）。 */
    static final int HABIT_RULE_BASE = 800000;
    private static final String PREFS = "single_reminders";
    private SingleReminder() { }

    static final class Spec {
        boolean enabled;
        boolean specificTimeMode;
        final List<Integer> timePointsSeconds = new ArrayList<>();
        int intervalSeconds = 3600;

        void sortAndDedup() {
            TreeSet<Integer> sorted = new TreeSet<>();
            for (int point : timePointsSeconds) {
                if (point >= 0 && point < 24 * 60 * 60) sorted.add(point);
            }
            timePointsSeconds.clear();
            timePointsSeconds.addAll(sorted);
        }
    }

    /** 删除规则会同时清掉 body/task 两份覆盖；撤销时按原样还回去。 */
    static final class SavedSpecs {
        final Spec body;
        final Spec task;

        SavedSpecs(Spec body, Spec task) {
            this.body = copySpec(body);
            this.task = copySpec(task);
        }
    }

    private static Spec copySpec(Spec source) {
        if (source == null) return null;
        Spec copy = new Spec();
        copy.enabled = source.enabled;
        copy.specificTimeMode = source.specificTimeMode;
        copy.timePointsSeconds.addAll(source.timePointsSeconds);
        copy.intervalSeconds = source.intervalSeconds;
        return copy;
    }

    static SavedSpecs snapshotSpecs(Context context, int ruleId) {
        return new SavedSpecs(storedBody(context, ruleId), storedTask(context, ruleId));
    }

    static void restoreSpecs(Context context, int ruleId, SavedSpecs saved) {
        if (saved == null) return;
        if (saved.body != null) saveBody(context, ruleId, copySpec(saved.body));
        if (saved.task != null) saveTask(context, ruleId, copySpec(saved.task));
    }

    static Spec defaults() {
        Spec spec = new Spec();
        spec.enabled = true;
        spec.specificTimeMode = true;
        spec.timePointsSeconds.add(9 * 3600);
        spec.intervalSeconds = 3600;
        spec.sortAndDedup();
        return spec;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static JSONObject toJson(Spec spec) throws JSONException {
        JSONArray points = new JSONArray();
        for (int seconds : spec.timePointsSeconds) points.put(seconds);
        return new JSONObject()
                .put("enabled", spec.enabled)
                .put("mode", spec.specificTimeMode ? "times" : "interval")
                .put("timePointsSeconds", points)
                .put("intervalSeconds", Math.max(1, spec.intervalSeconds));
    }

    private static Spec fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            Spec spec = new Spec();
            spec.enabled = obj.optBoolean("enabled", false);
            spec.specificTimeMode = !"interval".equals(obj.optString("mode", "times"));
            JSONArray points = obj.optJSONArray("timePointsSeconds");
            if (points != null) {
                for (int i = 0; i < points.length(); i++) {
                    int point = points.optInt(i, -1);
                    if (point >= 0 && point < 24 * 60 * 60) spec.timePointsSeconds.add(point);
                }
            }
            spec.intervalSeconds = Math.max(1, obj.optInt("intervalSeconds", 3600));
            spec.sortAndDedup();
            return spec;
        } catch (JSONException ignored) {
            return null;
        }
    }

    private static String bodyKey(int ruleId) {
        return "body_" + ruleId;
    }

    private static String taskKey(int ruleId) {
        return "task_" + ruleId;
    }

    private static Spec storedBody(Context context, int ruleId) {
        String json = prefs(context).getString(bodyKey(ruleId), null);
        return json == null ? null : fromJson(json);
    }

    private static Spec storedTask(Context context, int ruleId) {
        String json = prefs(context).getString(taskKey(ruleId), null);
        return json == null ? null : fromJson(json);
    }

    static boolean bodyEnabled(Context context, int ruleId) {
        Spec spec = storedBody(context, ruleId);
        return spec != null && spec.enabled;
    }

    static Spec loadBodyForDialog(Context context, int ruleId) {
        Spec spec = storedBody(context, ruleId);
        if (spec == null) return defaults();
        normalize(spec);
        return spec;
    }

    private static void normalize(Spec spec) {
        if (spec.timePointsSeconds.isEmpty()) spec.timePointsSeconds.add(9 * 3600);
        if (spec.intervalSeconds <= 0) spec.intervalSeconds = 3600;
        spec.sortAndDedup();
    }

    private static void writeBody(Context context, int ruleId, Spec spec) {
        try {
            prefs(context).edit().putString(bodyKey(ruleId), toJson(spec).toString()).apply();
        } catch (JSONException ignored) { }
    }

    static void saveBody(Context context, int ruleId, Spec spec) {
        normalize(spec);
        writeBody(context, ruleId, spec);
        ReminderScheduler.cancelSnooze(context, ruleId);
        ReminderScheduler.resetNext(context, ruleId);
        ReminderScheduler.update(context);
    }

    /** 只清覆盖配置；规则本身的闹钟由调用方（删除规则）负责取消。 */
    static void removeBody(Context context, int ruleId) {
        prefs(context).edit().remove(bodyKey(ruleId)).apply();
    }

    static boolean taskEnabled(Context context, int ruleId) {
        Spec spec = storedTask(context, ruleId);
        return spec != null && spec.enabled;
    }

    /** 没有保存过覆盖时，用任务当前排期预填一份，但默认开关仍是关的。 */
    static Spec loadTaskForDialog(Context context, ReminderSettings.Rule rule) {
        Spec stored = storedTask(context, rule.id);
        if (stored != null) {
            normalize(stored);
            return stored;
        }
        Spec spec = new Spec();
        spec.enabled = false;
        if (rule.isOnceSchedule()) {
            spec.specificTimeMode = true;
            if (!rule.timePointsSeconds.isEmpty()) {
                spec.timePointsSeconds.addAll(rule.timePointsSeconds);
            } else {
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.setTimeInMillis(rule.onceAt);
                spec.timePointsSeconds.add(cal.get(java.util.Calendar.HOUR_OF_DAY) * 3600
                        + cal.get(java.util.Calendar.MINUTE) * 60);
            }
        } else if (rule.specificTimeMode) {
            spec.specificTimeMode = true;
            spec.timePointsSeconds.addAll(rule.timePointsSeconds);
        } else {
            spec.specificTimeMode = false;
            spec.intervalSeconds = Math.max(1, rule.intervalSeconds);
        }
        normalize(spec);
        return spec;
    }

    private static void writeTask(Context context, int ruleId, Spec spec) {
        try {
            prefs(context).edit().putString(taskKey(ruleId), toJson(spec).toString()).apply();
        } catch (JSONException ignored) { }
    }

    static void saveTask(Context context, int ruleId, Spec spec) {
        normalize(spec);
        writeTask(context, ruleId, spec);
        ReminderScheduler.cancelSnooze(context, ruleId);
        ReminderScheduler.resetNext(context, ruleId);
        ReminderScheduler.update(context);
    }

    /** 只清覆盖配置；规则本身的闹钟由调用方（删除规则/关闭全部）负责取消。 */
    static void removeTask(Context context, int ruleId) {
        prefs(context).edit().remove(taskKey(ruleId)).apply();
    }

    static boolean taskDoneToday(Context context, ReminderSettings.Rule rule) {
        if (rule == null) return false;
        return ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK, rule.title,
                ReminderRecord.dayStart(System.currentTimeMillis()));
    }

    static ReminderSettings.Rule effective(Context context, ReminderSettings.Rule rule) {
        if (rule == null) return null;
        if (rule.isBodyModule()) return effectiveBody(context, rule);
        if (rule.isTaskModule()) return effectiveTask(context, rule);
        return rule;
    }

    private static ReminderSettings.Rule effectiveBody(Context context, ReminderSettings.Rule rule) {
        Spec spec = storedBody(context, rule.id);
        if (spec == null || !spec.enabled) return rule;
        normalize(spec);
        if (spec.specificTimeMode && spec.timePointsSeconds.isEmpty()) return rule;
        ReminderSettings.Rule changed;
        if (spec.specificTimeMode) {
            changed = ReminderSettings.Rule.withSpecificTimes(rule.id, rule.title, 0, 0,
                    86400, spec.timePointsSeconds, rule.dailyTarget, rule.remindAfterTarget, rule.enabled)
                    .withSchedule(true, spec.timePointsSeconds, 0, 0);
        } else {
            changed = ReminderSettings.Rule.withIntervalSeconds(rule.id, rule.title, 0, 0,
                    spec.intervalSeconds, rule.dailyTarget, rule.remindAfterTarget, rule.enabled);
        }
        return changed.withModule(rule.module)
                .withDeck(rule.deckId, rule.quiz)
                .withStep(rule.step)
                .withCategory(rule.categoryId)
                .withIcon(rule.icon)
                .withColor(rule.color)
                .withOverlayArtwork(rule.overlayArtwork)
                .withReminderMessage(rule.reminderMessage);
    }

    /** 任务覆盖排期：保留任务的重复方式（单次日期/每周星期），只换时间点或间隔。 */
    private static ReminderSettings.Rule effectiveTask(Context context, ReminderSettings.Rule rule) {
        Spec spec = storedTask(context, rule.id);
        if (spec == null || !spec.enabled) return rule;
        normalize(spec);
        if (spec.specificTimeMode && spec.timePointsSeconds.isEmpty()) return rule;
        int daysMask = 0;
        long onceAt = 0L;
        if (rule.isOnceSchedule()) onceAt = rule.onceAt;
        else if (rule.isWeeklySchedule()) daysMask = rule.daysMask;
        ReminderSettings.Rule changed;
        if (spec.specificTimeMode) {
            changed = ReminderSettings.Rule.withSpecificTimes(rule.id, rule.title, 0, 0,
                    86400, spec.timePointsSeconds, rule.dailyTarget, rule.remindAfterTarget, true)
                    .withSchedule(true, spec.timePointsSeconds, daysMask, onceAt);
        } else {
            ArrayList<Integer> noPoints = new ArrayList<>();
            changed = ReminderSettings.Rule.withIntervalSeconds(rule.id, rule.title, 0, 0,
                    spec.intervalSeconds, rule.dailyTarget, rule.remindAfterTarget, true)
                    .withSchedule(false, noPoints, daysMask, onceAt);
        }
        return changed.withModule(rule.module)
                .withDeck(rule.deckId, rule.quiz)
                .withStep(rule.step)
                .withCategory(rule.categoryId)
                .withIcon(rule.icon)
                .withColor(rule.color)
                .withOverlayArtwork(rule.overlayArtwork)
                .withReminderMessage(rule.reminderMessage);
    }

    static int habitRuleId(int habitId) {
        return HABIT_RULE_BASE + habitId;
    }

    static int habitIdFromRule(int ruleId) {
        int id = ruleId - HABIT_RULE_BASE;
        return id > 0 && id < 200000 ? id : -1;
    }

    static Habits.Habit habitForRule(Context context, int ruleId) {
        int habitId = habitIdFromRule(ruleId);
        if (habitId < 0) return null;
        for (Habits.Habit habit : Habits.all(context)) {
            if (habit.id == habitId) return habit;
        }
        return null;
    }

    static ReminderSettings.Rule habitRule(Context context, int habitId) {
        ReminderSettings.Rule rule = ReminderSettings.ruleById(context, habitRuleId(habitId));
        return rule != null && rule.isHabitModule() ? rule : null;
    }

    static boolean habitEnabled(Context context, int habitId) {
        ReminderSettings.Rule rule = habitRule(context, habitId);
        return rule != null && rule.enabled;
    }

    static Spec loadHabitForDialog(Context context, int habitId) {
        ReminderSettings.Rule rule = habitRule(context, habitId);
        if (rule == null) return defaults();
        Spec spec = new Spec();
        spec.enabled = rule.enabled;
        spec.specificTimeMode = rule.specificTimeMode;
        spec.timePointsSeconds.addAll(rule.timePointsSeconds);
        spec.intervalSeconds = Math.max(1, rule.intervalSeconds);
        normalize(spec);
        return spec;
    }

    private static ReminderSettings.Rule buildHabitRule(Habits.Habit habit, Spec spec) {
        normalize(spec);
        int id = habitRuleId(habit.id);
        ReminderSettings.Rule rule;
        if (spec.specificTimeMode) {
            rule = ReminderSettings.Rule.withSpecificTimes(id, habit.title, 0, 0, 86400,
                    spec.timePointsSeconds, 1, false, spec.enabled)
                    .withSchedule(true, spec.timePointsSeconds, habit.frequencyMask, 0);
        } else {
            rule = ReminderSettings.Rule.withIntervalSeconds(id, habit.title, 0, 0,
                    spec.intervalSeconds, 1, false, spec.enabled);
        }
        return rule.withModule(ReminderSettings.MODULE_HABIT)
                .withIcon(habit.icon)
                .withColor(habit.color)
                .withOverlayArtwork(habit.overlayArtwork)
                .withReminderMessage(habit.reminderMessage);
    }

    static void saveHabit(Context context, Habits.Habit habit, Spec spec) {
        ReminderSettings.upsertRule(context, buildHabitRule(habit, spec));
    }

    static void removeHabit(Context context, int habitId) {
        ReminderSettings.Rule rule = habitRule(context, habitId);
        if (rule != null) ReminderSettings.deleteRule(context, rule.id);
    }

    /** 习惯改名/换颜色后同步提醒规则显示；没有单独提醒习惯的规则就不动。 */
    static void syncHabit(Context context, Habits.Habit habit) {
        ReminderSettings.Rule rule = habitRule(context, habit.id);
        if (rule == null) return;
        Spec spec = new Spec();
        spec.enabled = rule.enabled;
        spec.specificTimeMode = rule.specificTimeMode;
        spec.timePointsSeconds.addAll(rule.timePointsSeconds);
        spec.intervalSeconds = rule.intervalSeconds;
        ReminderSettings.upsertRule(context, buildHabitRule(habit, spec));
    }

    static boolean isDoneToday(Context context, ReminderSettings.Rule rule) {
        if (rule == null) return false;
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        if (rule.isHabitModule()) {
            Habits.Habit habit = habitForRule(context, rule.id);
            return habit != null && Habits.isCompletedToday(context, habit.id, dayStart);
        }
        if (rule.isBodyModule() && bodyEnabled(context, rule.id)) {
            return ReminderSettings.completedToday(context, rule.id) >= rule.dailyTarget
                    && !rule.remindAfterTarget;
        }
        if (rule.isTaskModule()) {
            return taskEnabled(context, rule.id) && taskDoneToday(context, rule);
        }
        return false;
    }

    /** 微习惯当天勾上/撤销后重置倒计时和闹钟。 */
    static void onHabitCompletion(Context context, int habitId, boolean done) {
        ReminderSettings.Rule rule = habitRule(context, habitId);
        if (rule == null) return;
        ReminderScheduler.cancelSnooze(context, rule.id);
        ReminderScheduler.resetNext(context, rule.id);
        ReminderScheduler.update(context);
    }

    /** 事项/任务完成或撤销完成：只有开了单独提醒的才需要立即重算倒计时。 */
    static void onOwnerCompletion(Context context, int ruleId) {
        ReminderSettings.Rule rule = ReminderSettings.ruleById(context, ruleId);
        if (rule == null) return;
        boolean single = rule.isBodyModule() ? bodyEnabled(context, ruleId)
                : rule.isTaskModule() && taskEnabled(context, ruleId);
        if (!single) return;
        ReminderScheduler.cancelSnooze(context, ruleId);
        ReminderScheduler.resetNext(context, ruleId);
        ReminderScheduler.update(context);
    }

    /** 首页任务栏下需要展示的事项/习惯：只列真的开了单独提醒的。 */
    static List<ReminderSettings.Rule> homeEntries(Context context) {
        ArrayList<ReminderSettings.Rule> result = new ArrayList<>();
        for (ReminderSettings.Rule rule : ReminderSettings.rules(context)) {
            if (rule.isBodyModule()) {
                if (bodyEnabled(context, rule.id)) result.add(rule);
            } else if (rule.isTaskModule()) {
                if (taskEnabled(context, rule.id)) result.add(rule);
            } else if (rule.isHabitModule() && rule.enabled && habitForRule(context, rule.id) != null) {
                result.add(rule);
            }
        }
        return result;
    }

    /** 间隔分钟数校验：必须为正整数；上限 1440 分钟（一天）。非法返回 -1。 */
    static int intervalSecondsFromMinutes(String text) {
        if (text == null) return -1;
        try {
            int minutes = Integer.parseInt(text.trim());
            if (minutes <= 0 || minutes > 1440) return -1;
            return minutes * 60;
        } catch (NumberFormatException error) {
            return -1;
        }
    }
}
