package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 微习惯：每日重复的小目标（如打八段锦、颈椎训练等）。
 * 每个习惯有独立的频率（周一到周日 7 个圆点），完成情况按天记录。
 */
final class Habits {
    private static final String PREFS = "habit_settings";
    private static final String KEY_HABITS = "habits_v1";
    private static final String KEY_COMPLETIONS = "habit_completions_v1";
    private static final String KEY_COUNTS = "habit_counts_v1";
    /** 当日解锁记录：{"day":"yyyyMMdd","ids":[...]}，跨天自动清空。 */
    private static final String KEY_UNLOCKS = "habit_unlocks_v1";
    /** 完成今日全部必做微习惯后，每天最多可从锁里挑出 1 个。 */
    static final int MAX_UNLOCKS_PER_DAY = 1;

    /** 事项型：每天勾一次即可；次数型：每天累计打卡到目标次数。 */
    static final int TYPE_ITEM = 0;
    static final int TYPE_COUNT = 1;

    private Habits() { }

    static class Habit {
        final int id;
        String title;
        /** 频率掩码：周一=1, 周二=2, ..., 周日=64，全选=127 */
        int frequencyMask;
        final long createdAt;
        /** 和事项共用的外观字段：图标 / 颜色 / 霸屏特效 / 提醒语句。 */
        String icon = "";
        int color = ReminderSettings.Rule.COLOR_AUTO;
        String overlayArtwork = ReminderArtworkCatalog.DEFAULT;
        String reminderMessage = "";
        /** 习惯类型：TYPE_ITEM（事项型）或 TYPE_COUNT（次数型）。 */
        int type = TYPE_ITEM;
        /** 次数型每天的目标次数，至少 1。 */
        int targetCount = 1;
        /** 次数型达标后是否允许继续打卡。 */
        boolean allowOverTarget = false;
        /** 待解锁：true 表示默认锁住，首页不抽、不计入今日完成，完成必做后才可当天挑出。 */
        boolean locked = false;

        Habit(int id, String title, int frequencyMask, long createdAt) {
            this.id = id;
            this.title = title;
            this.frequencyMask = frequencyMask;
            this.createdAt = createdAt;
        }

        boolean isCountType() { return type == TYPE_COUNT; }

        int effectiveTarget() { return Math.max(1, targetCount); }


        boolean isScheduledForToday() {
            Calendar cal = Calendar.getInstance();
            int dow = cal.get(Calendar.DAY_OF_WEEK);
            int bit = dowToBit(dow);
            return (frequencyMask & bit) != 0;
        }

        static int dowToBit(int dayOfWeek) {
            // Calendar.SUNDAY=1, MONDAY=2, ..., SATURDAY=7
            // 我们要：周一=1, 周二=2, ..., 周日=64
            if (dayOfWeek == Calendar.SUNDAY) return 64;
            return 1 << (dayOfWeek - 2);
        }

        static int bitToDow(int bit) {
            if (bit == 64) return Calendar.SUNDAY;
            for (int i = 0; i < 7; i++) {
                if ((bit & (1 << i)) != 0) return Calendar.MONDAY + i;
            }
            return Calendar.MONDAY;
        }
    }

    static List<Habit> all(Context context) {
        List<Habit> result = new ArrayList<>();
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        String json = prefs.getString(KEY_HABITS, "[]");
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                Habit habit = new Habit(
                        obj.getInt("id"),
                        obj.getString("title"),
                        obj.optInt("frequencyMask", 127),
                        obj.optLong("createdAt", System.currentTimeMillis())
                );
                habit.icon = obj.optString("icon", "");
                habit.color = obj.optInt("color", ReminderSettings.Rule.COLOR_AUTO);
                habit.overlayArtwork = obj.optString("overlayArtwork", ReminderArtworkCatalog.DEFAULT);
                habit.reminderMessage = obj.optString("reminderMessage", "");
                habit.type = obj.optInt("type", TYPE_ITEM) == TYPE_COUNT ? TYPE_COUNT : TYPE_ITEM;
                habit.targetCount = Math.max(1, obj.optInt("targetCount", 1));
                habit.allowOverTarget = obj.optBoolean("allowOverTarget", false);
                habit.locked = obj.optBoolean("locked", false);
                result.add(habit);
            }
        } catch (JSONException ignored) { }
        return result;
    }

    /** 子任务挂在习惯下时用的父 id，避开任务 id（任务 id 从 1 连续增长）。 */
    static int parentId(int habitId) {
        return 100000 + habitId;
    }

    /** 反查：从子任务的父 id 找回习惯。 */
    static Habit byParentId(Context context, int parentId) {
        if (parentId < 100000) return null;
        int habitId = parentId - 100000;
        for (Habit h : all(context)) {
            if (h.id == habitId) return h;
        }
        return null;
    }

    static Habit add(Context context, String title) {
        List<Habit> habits = all(context);
        int nextId = 1;
        for (Habit h : habits) {
            if (h.id >= nextId) nextId = h.id + 1;
        }
        Habit habit = new Habit(nextId, title, 127, System.currentTimeMillis());
        habits.add(habit);
        save(context, habits, null);
        return habit;
    }

    static void update(Context context, Habit habit) {
        List<Habit> habits = all(context);
        for (int i = 0; i < habits.size(); i++) {
            if (habits.get(i).id == habit.id) {
                habits.set(i, habit);
                break;
            }
        }
        save(context, habits, null);
        SingleReminder.syncHabit(context, habit);
    }

    static void delete(Context context, int habitId) {
        SingleReminder.removeHabit(context, habitId);
        List<Habit> habits = all(context);
        List<Habit> filtered = new ArrayList<>();
        for (Habit h : habits) {
            if (h.id != habitId) filtered.add(h);
        }
        save(context, filtered, null);
        // 同时删除完成记录
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        SharedPreferences.Editor ed = prefs.edit();
        ed.remove(KEY_COMPLETIONS + "_" + habitId);
        ed.remove(KEY_COUNTS + "_" + habitId);
        ed.apply();
        Set<Integer> unlocked = unlockedToday(context);
        if (unlocked.remove(habitId)) saveUnlockedToday(context, unlocked);
    }

    private static void save(Context context, List<Habit> habits, Habit newOrUpdated) {
        JSONArray arr = new JSONArray();
        for (Habit h : habits) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("id", h.id);
                obj.put("title", h.title);
                obj.put("frequencyMask", h.frequencyMask);
                obj.put("createdAt", h.createdAt);
                obj.put("icon", h.icon);
                obj.put("color", h.color);
                obj.put("overlayArtwork", h.overlayArtwork);
                obj.put("reminderMessage", h.reminderMessage);
                obj.put("type", h.type);
                obj.put("targetCount", h.effectiveTarget());
                obj.put("allowOverTarget", h.allowOverTarget);
                obj.put("locked", h.locked);
                arr.put(obj);
            } catch (JSONException ignored) { }
        }
        if (newOrUpdated != null) {
            // 已经包含在 habits 列表里了
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        prefs.edit().putString(KEY_HABITS, arr.toString()).apply();
    }

    static void toggleCompletion(Context context, int habitId, long dayStart, boolean done) {
        Habit habit = find(context, habitId);
        if (habit != null && habit.isCountType()) {
            checkIn(context, habit, dayStart, done ? 1 : -1);
            return;
        }
        setDoneState(context, habitId, dayStart, done);
    }

    /** 次数型打卡：delta=+1 加一次，-1 撤销一次；返回当天累计次数。 */
    static int checkIn(Context context, int habitId, long dayStart, int delta) {
        Habit habit = find(context, habitId);
        if (habit == null) return 0;
        if (!habit.isCountType()) {
            setDoneState(context, habitId, dayStart, delta > 0);
            return isCompletedToday(context, habitId, dayStart) ? 1 : 0;
        }
        return checkIn(context, habit, dayStart, delta);
    }

    private static int checkIn(Context context, Habit habit, long dayStart, int delta) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        String countKey = KEY_COUNTS + "_" + habit.id;
        String dayKey = String.valueOf(dayStart);
        int before = readCount(prefs, countKey, dayKey);
        int limit = habit.allowOverTarget ? Integer.MAX_VALUE : habit.effectiveTarget();
        int after = Math.max(0, Math.min(limit, before + delta));
        if (after == before) return before;

        boolean wasDone = before >= habit.effectiveTarget();
        boolean nowDone = after >= habit.effectiveTarget();
        if (after == 0) {
            prefs.edit().remove(countKey).apply();
        } else {
            prefs.edit().putString(countKey, writeDayValue(prefs.getString(countKey, "{}"), dayKey, after)).apply();
        }
        if (wasDone != nowDone) setDoneState(context, habit.id, dayStart, nowDone);
        else if (nowDone) SingleReminder.onHabitCompletion(context, habit.id, true);
        return after;
    }

    private static void setDoneState(Context context, int habitId, long dayStart, boolean done) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        String key = KEY_COMPLETIONS + "_" + habitId;
        String json = prefs.getString(key, "{}");
        try {
            JSONObject obj = new JSONObject(json);
            String dayKey = String.valueOf(dayStart);
            if (done) {
                obj.put(dayKey, System.currentTimeMillis());
                TaskProgress.clear(context, parentId(habitId), dayStart);
                // 游戏化：标记完成时更新连胜
                if (GameSettings.isEnabled(context)) {
                    String habitKey = GameProgress.makeHabitKey("habit", habitId);
                    GameProgress.markComplete(context, habitKey, dayStart);
                    GameProgress.markGlobalComplete(context, dayStart);
                    DailyQuest.afterAction(context);
                }
            } else {
                obj.remove(dayKey);
                // 和任务撤回一致：掉回未完成，当天的「记一笔」也一起撤掉
                TaskNotes.removeHabit(context, habitId, dayStart);
                // 游戏化：取消完成时重置连胜
                if (GameSettings.isEnabled(context)) {
                    String habitKey = GameProgress.makeHabitKey("habit", habitId);
                    GameProgress.resetStreak(context, habitKey);
                }
            }
            prefs.edit().putString(key, obj.toString()).apply();
            SingleReminder.onHabitCompletion(context, habitId, done);
        } catch (JSONException ignored) { }
    }

    private static String writeDayValue(String json, String dayKey, int value) {
        try {
            JSONObject obj = new JSONObject(json);
            obj.put(dayKey, value);
            return obj.toString();
        } catch (JSONException e) {
            return new JSONObject().toString();
        }
    }

    private static int readCount(SharedPreferences prefs, String key, String dayKey) {
        try {
            return Math.max(0, new JSONObject(prefs.getString(key, "{}")).optInt(dayKey, 0));
        } catch (JSONException e) {
            return 0;
        }
    }

    private static Habit find(Context context, int habitId) {
        for (Habit habit : all(context)) {
            if (habit.id == habitId) return habit;
        }
        return null;
    }

    /** 某天累计打卡次数；事项型已完成算 1 次，未完成算 0 次。 */
    static int countToday(Context context, int habitId, long dayStart) {
        Habit habit = find(context, habitId);
        if (habit == null) return 0;
        if (!habit.isCountType()) return isCompletedToday(context, habitId, dayStart) ? 1 : 0;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        return readCount(prefs, KEY_COUNTS + "_" + habitId, String.valueOf(dayStart));
    }

    /** 某天勾上的时间；没勾返回 0。 */
    static long completedAt(Context context, int habitId, long dayStart) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        String key = KEY_COMPLETIONS + "_" + habitId;
        String json = prefs.getString(key, "{}");
        try {
            JSONObject obj = new JSONObject(json);
            return obj.optLong(String.valueOf(dayStart), 0L);
        } catch (JSONException e) {
            return 0L;
        }
    }

    static boolean isCompletedToday(Context context, int habitId, long dayStart) {
        Habit habit = find(context, habitId);
        if (habit != null && habit.isCountType()) {
            return countToday(context, habitId, dayStart) >= habit.effectiveTarget();
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        String key = KEY_COMPLETIONS + "_" + habitId;
        String json = prefs.getString(key, "{}");
        try {
            JSONObject obj = new JSONObject(json);
            return obj.has(String.valueOf(dayStart));
        } catch (JSONException e) {
            return false;
        }
    }

    static int countCompletedToday(Context context, long dayStart) {
        int count = 0;
        Set<Integer> unlocked = unlockedToday(context);
        for (Habit habit : all(context)) {
            if (habit.isScheduledForToday()
                    && (!habit.locked || unlocked.contains(habit.id))
                    && isCompletedToday(context, habit.id, dayStart)) {
                count++;
            }
        }
        return count;
    }

    static List<Habit> todayScheduled(Context context) {
        List<Habit> result = new ArrayList<>();
        for (Habit habit : all(context)) {
            if (habit.isScheduledForToday()) {
                result.add(habit);
            }
        }
        return result;
    }

    static String getDayLabel(int bit) {
        String[] labels = {"一", "二", "三", "四", "五", "六", "日"};
        if (bit == 64) return labels[6];
        for (int i = 0; i < 7; i++) {
            if ((bit & (1 << i)) != 0) return labels[i];
        }
        return "";
    }

    // ---------------- 待解锁（锁）与当日开放 ----------------

    private static String todayUnlockKey() {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
    }

    /** 读取当日解锁状态；跨天自动清空，解锁只对当天有效。 */
    private static Set<Integer> unlockedToday(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        try {
            JSONObject obj = new JSONObject(prefs.getString(KEY_UNLOCKS, "{}"));
            if (!todayUnlockKey().equals(obj.optString("day", ""))) return new HashSet<>();
            Set<Integer> ids = new HashSet<>();
            JSONArray arr = obj.optJSONArray("ids");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) ids.add(arr.optInt(i));
            }
            return ids;
        } catch (JSONException e) {
            return new HashSet<>();
        }
    }

    private static void saveUnlockedToday(Context context, Set<Integer> ids) {
        try {
            JSONArray arr = new JSONArray();
            for (int id : ids) arr.put(id);
            JSONObject obj = new JSONObject();
            obj.put("day", todayUnlockKey());
            obj.put("ids", arr);
            context.getSharedPreferences(PREFS, 0).edit()
                    .putString(KEY_UNLOCKS, obj.toString()).apply();
        } catch (JSONException ignored) { }
    }

    static boolean isLocked(Context context, int habitId) {
        Habit habit = find(context, habitId);
        return habit != null && habit.locked;
    }

    /** 把习惯设为待解锁 / 移出待解锁；状态变化时同时清理当日解锁记录。 */
    static void setLocked(Context context, int habitId, boolean locked) {
        Habit habit = find(context, habitId);
        if (habit == null || habit.locked == locked) return;
        habit.locked = locked;
        update(context, habit);
        Set<Integer> ids = unlockedToday(context);
        if (ids.remove(habitId)) saveUnlockedToday(context, ids);
    }

    /** 所有设为待解锁的习惯（供锁内挑选）。 */
    static List<Habit> lockedHabits(Context context) {
        List<Habit> result = new ArrayList<>();
        for (Habit habit : all(context)) {
            if (habit.locked) result.add(habit);
        }
        return result;
    }

    static boolean isUnlockedToday(Context context, int habitId) {
        return unlockedToday(context).contains(habitId);
    }

    /** 今日是否开放：未锁定，或已锁定但今天从锁里挑出来了。 */
    static boolean isAvailableToday(Context context, Habit habit) {
        Habit latest = find(context, habit.id);
        boolean isLocked = latest != null ? latest.locked : habit.locked;
        return !isLocked || unlockedToday(context).contains(habit.id);
    }

    /** 今日开放的微习惯：首页抽取、今日统计与提醒都只看这一组。 */
    static List<Habit> todayAvailable(Context context) {
        List<Habit> scheduled = todayScheduled(context);
        List<Habit> base = scheduled.isEmpty() ? all(context) : scheduled;
        Set<Integer> unlocked = unlockedToday(context);
        List<Habit> result = new ArrayList<>();
        for (Habit habit : base) {
            if (!habit.locked || unlocked.contains(habit.id)) result.add(habit);
        }
        return result;
    }

    /** 今日必做（未锁定的排期习惯）是否全部完成；没有必做时视为已满足。 */
    static boolean allRequiredDoneToday(Context context, long dayStart) {
        for (Habit habit : todayScheduled(context)) {
            if (!habit.locked && !isCompletedToday(context, habit.id, dayStart)) return false;
        }
        return true;
    }

    static int unlockedCountToday(Context context) {
        return unlockedToday(context).size();
    }

    /** 今日是否还能从锁里挑出一条：必做全完成 + 当天名额未用完 + 有锁定习惯。 */
    static boolean canUnlockToday(Context context, long dayStart) {
        return allRequiredDoneToday(context, dayStart)
                && unlockedCountToday(context) < MAX_UNLOCKS_PER_DAY
                && !lockedHabits(context).isEmpty();
    }

    /** 从锁里挑出一条加入今日待完成；必做未全完成或当天名额已用完时返回 false。 */
    static boolean unlockForToday(Context context, int habitId) {
        long dayStart = GameProgress.dayStart(System.currentTimeMillis());
        Habit habit = find(context, habitId);
        if (habit == null || !habit.locked) return false;
        Set<Integer> ids = unlockedToday(context);
        if (ids.contains(habitId)) return true;
        if (!allRequiredDoneToday(context, dayStart)) return false;
        if (ids.size() >= MAX_UNLOCKS_PER_DAY) return false;
        ids.add(habitId);
        saveUnlockedToday(context, ids);
        ReminderScheduler.update(context);
        return true;
    }

    /** 取消当日解锁，重新放回锁里。 */
    static void relockToday(Context context, int habitId) {
        Set<Integer> ids = unlockedToday(context);
        if (ids.remove(habitId)) {
            saveUnlockedToday(context, ids);
            ReminderScheduler.update(context);
        }
    }
}
