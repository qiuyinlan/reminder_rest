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

    private LifeStore() { }

    static final class Goal {
        final String id;
        final String parentId;
        final String title;
        final int lane;
        final int order;

        Goal(String id, String parentId, String title, int lane, int order) {
            this.id = id;
            this.parentId = parentId;
            this.title = title;
            this.lane = lane;
            this.order = order;
        }
    }

    static List<Goal> load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_INITIALIZED, false)) {
            List<Goal> defaults = defaults();
            save(context, defaults);
            prefs.edit().putBoolean(KEY_INITIALIZED, true).apply();
            return defaults;
        }
        List<Goal> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString(KEY_GOALS, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                result.add(new Goal(item.optString("id", UUID.randomUUID().toString()),
                        item.optString("parentId", ""), item.optString("title", ""),
                        item.optInt("lane", MAIN), item.optInt("order", i)));
            }
        } catch (JSONException ignored) { }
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
                item.put("lane", goal.lane);
                item.put("order", goal.order);
                array.put(item);
            } catch (JSONException ignored) { }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_GOALS, array.toString()).putBoolean(KEY_INITIALIZED, true).apply();
    }

    static Goal goal(String id, String parentId, String title, int lane, int order) {
        return new Goal(id, parentId == null ? "" : parentId, title.trim(), lane, order);
    }

    static String newId() { return UUID.randomUUID().toString(); }

    static List<Goal> defaults() {
        List<Goal> goals = new ArrayList<>();
        add(goals, "职业发展", MAIN, 0);
        add(goals, "经济独立", MAIN, 1);
        add(goals, "身体健康", MAIN, 2);
        add(goals, "AI 副业", SIDE, 0);
        add(goals, "英语学习", SIDE, 1);
        add(goals, "情感关系", SIDE, 2);
        add(goals, "体验生活", SIDE, 3);
        add(goals, "个人成长", SIDE, 4);
        String career = goals.get(0).id;
        addChild(goals, career, "获得实习", 0);
        addChild(goals, career, "积累项目经验", 1);
        addChild(goals, career, "提升专业能力", 2);
        return goals;
    }

    private static void add(List<Goal> goals, String title, int lane, int order) {
        goals.add(goal(newId(), "", title, lane, order));
    }

    private static void addChild(List<Goal> goals, String parent, String title, int order) {
        goals.add(goal(newId(), parent, title, MAIN, order));
    }
}
