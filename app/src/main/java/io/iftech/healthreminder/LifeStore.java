package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Persistent two-lane life board: goals can contain compact child goals. */
final class LifeStore {
    static final int MAIN = 0;
    static final int SIDE = 1;
    private static final String PREFS = "life_board";
    private static final String KEY_GOALS = "goals";
    private static final String KEY_INITIALIZED = "initialized";
    private static final String KEY_TASKS = "tasks";
    private static final String KEY_LAST_LANE = "last_lane";
    private static final String KEY_PATH = "path";
    private static final String KEY_PAGE = "page_key";
    private static final String KEY_DEFAULTS_CLEANED = "defaults_cleaned_v1";
    private static final String[] LEGACY_DEFAULT_TITLES = {
            "职业发展", "经济独立", "身体健康",
            "AI 副业", "英语学习", "情感关系", "体验生活", "个人成长",
            "获得实习", "积累项目经验", "提升专业能力"
    };

    private LifeStore() { }

    static final class Goal {
        final String id;
        final String parentId;
        final String title;
        final String note;
        final int lane;
        final int order;

        Goal(String id, String parentId, String title, int lane, int order) {
            this(id, parentId, title, lane, order, "");
        }

        Goal(String id, String parentId, String title, int lane, int order, String note) {
            this.id = id;
            this.parentId = parentId;
            this.title = title;
            this.note = note == null ? "" : note;
            this.lane = lane;
            this.order = order;
        }
    }

    static final class TaskLink {
        final String id;
        final String goalId;
        final int taskId;
        final long dayStart;

        TaskLink(String id, String goalId, int taskId, long dayStart) {
            this.id = id;
            this.goalId = goalId;
            this.taskId = taskId;
            this.dayStart = dayStart;
        }
    }

    static List<Goal> load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_INITIALIZED, false)) {
            List<Goal> empty = new ArrayList<>();
            save(context, empty);
            prefs.edit().putBoolean(KEY_INITIALIZED, true)
                    .putBoolean(KEY_DEFAULTS_CLEANED, true).apply();
            return empty;
        }
        List<Goal> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString(KEY_GOALS, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                result.add(new Goal(item.optString("id", UUID.randomUUID().toString()),
                        item.optString("parentId", ""), item.optString("title", ""),
                        item.optInt("lane", MAIN), item.optInt("order", i),
                        item.optString("note", "")));
            }
        } catch (JSONException ignored) { }
        if (!prefs.getBoolean(KEY_DEFAULTS_CLEANED, false)) {
            result = removeLegacyDefaults(context, result);
            save(context, result);
            prefs.edit().putBoolean(KEY_DEFAULTS_CLEANED, true).apply();
        }
        return result;
    }

    private static List<Goal> removeLegacyDefaults(Context context, List<Goal> goals) {
        List<String> removedIds = new ArrayList<>();
        for (Goal goal : goals) {
            if (isLegacyDefaultTitle(goal.title)) removedIds.add(goal.id);
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Goal goal : goals) {
                if (!removedIds.contains(goal.id) && removedIds.contains(goal.parentId)) {
                    removedIds.add(goal.id);
                    changed = true;
                }
            }
        }
        List<Goal> kept = new ArrayList<>();
        for (Goal goal : goals) {
            if (!removedIds.contains(goal.id)) kept.add(goal);
        }
        for (String id : removedIds) removeTasksForGoal(context, id);
        return kept;
    }

    private static boolean isLegacyDefaultTitle(String title) {
        for (String value : LEGACY_DEFAULT_TITLES) if (value.equals(title)) return true;
        return false;
    }

    static int lastLane(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LAST_LANE, MAIN);
    }

    static void setLastLane(Context context, int lane) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY_LAST_LANE, lane == SIDE ? SIDE : MAIN).apply();
    }

    static String pageKey(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PAGE, "");
    }

    static void setPageKey(Context context, String key) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_PAGE, key == null ? "" : key).apply();
    }

    static List<String> loadPath(Context context) {
        List<String> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_PATH, "[]"));
            for (int i = 0; i < array.length(); i++) {
                String id = array.optString(i, "");
                if (!id.isEmpty()) result.add(id);
            }
        } catch (JSONException ignored) { }
        return result;
    }

    static void savePath(Context context, List<String> path) {
        JSONArray array = new JSONArray();
        for (String id : path) array.put(id);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_PATH, array.toString()).apply();
    }

    static Goal byId(Context context, String id) {
        if (id == null || id.isEmpty()) return null;
        for (Goal goal : load(context)) if (goal.id.equals(id)) return goal;
        return null;
    }

    static List<Goal> children(Context context, String parentId) {
        List<Goal> result = new ArrayList<>();
        String target = parentId == null ? "" : parentId;
        for (Goal goal : load(context)) if (target.equals(goal.parentId)) result.add(goal);
        result.sort((a, b) -> Integer.compare(a.order, b.order));
        return result;
    }

    static void save(Context context, List<Goal> goals) {
        JSONArray array = new JSONArray();
        for (Goal goal : goals) {
            JSONObject item = new JSONObject();
            try {
                item.put("id", goal.id);
                item.put("parentId", goal.parentId);
                item.put("title", goal.title);
                item.put("note", goal.note == null ? "" : goal.note);
                item.put("lane", goal.lane);
                item.put("order", goal.order);
                array.put(item);
            } catch (JSONException ignored) { }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_GOALS, array.toString()).putBoolean(KEY_INITIALIZED, true).apply();
    }

    static Goal goal(String id, String parentId, String title, int lane, int order) {
        return goal(id, parentId, title, lane, order, "");
    }

    static Goal goal(String id, String parentId, String title, int lane, int order, String note) {
        return new Goal(id, parentId == null ? "" : parentId, title.trim(), lane, order, note);
    }

    static String newId() { return UUID.randomUUID().toString(); }

    static List<TaskLink> loadTasks(Context context) {
        List<TaskLink> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_TASKS, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                result.add(new TaskLink(item.optString("id", UUID.randomUUID().toString()),
                        item.optString("goalId", ""), item.optInt("taskId", 0),
                        item.optLong("dayStart", 0L)));
            }
        } catch (JSONException ignored) { }
        return result;
    }

    static void saveTasks(Context context, List<TaskLink> tasks) {
        JSONArray array = new JSONArray();
        for (TaskLink task : tasks) {
            JSONObject item = new JSONObject();
            try {
                item.put("id", task.id);
                item.put("goalId", task.goalId);
                item.put("taskId", task.taskId);
                item.put("dayStart", task.dayStart);
                array.put(item);
            } catch (JSONException ignored) { }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_TASKS, array.toString()).apply();
    }

    static List<TaskLink> tasksForGoal(Context context, String goalId) {
        List<TaskLink> result = new ArrayList<>();
        for (TaskLink task : loadTasks(context)) if (goalId.equals(task.goalId)) result.add(task);
        return result;
    }

    static boolean isLinkedTask(Context context, int taskId, long dayStart) {
        for (TaskLink task : loadTasks(context)) {
            if (task.taskId == taskId && task.dayStart == dayStart) return true;
        }
        return false;
    }

    static void addTaskLink(Context context, String goalId, int taskId, long dayStart) {
        List<TaskLink> tasks = loadTasks(context);
        tasks.add(new TaskLink(newId(), goalId, taskId, dayStart));
        saveTasks(context, tasks);
    }

    static void removeTasksForGoal(Context context, String goalId) {
        List<TaskLink> tasks = loadTasks(context);
        for (int i = tasks.size() - 1; i >= 0; i--) if (goalId.equals(tasks.get(i).goalId)) tasks.remove(i);
        saveTasks(context, tasks);
    }

    static List<Goal> defaults() {
        return new ArrayList<>();
    }
}
