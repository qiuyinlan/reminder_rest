package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 任务分类管理。
 * 分类存在 SharedPreferences 里，key = "task_categories"。
 * 每个分类：{ "id": 1, "name": "学习", "expanded": true, "color": 3 }
 * color 是 UiPalette 的类目色编号；没存过就按 id 给一个不同的默认色。
 */
final class TaskCategories {
    private static final String KEY = "task_categories";
    private static final String DEFAULT = "默认";

    private static final String KEY_DEFAULT_EXPANDED = "default_expanded";
    private static final String KEY_DEFAULT_COLOR = "default_color";

    /** 默认分类固定用绿色；后面新建的分类按这个顺序轮着给不同颜色。 */
    private static final int DEFAULT_COLOR = UiPalette.CAT_WALK;
    private static final int[] COLOR_ORDER = {
            UiPalette.CAT_WATER, UiPalette.CAT_EYES, UiPalette.CAT_NECK,
            UiPalette.CAT_RELAX, UiPalette.CAT_OTHER, UiPalette.CAT_FOCUS,
            UiPalette.CAT_COMPANION
    };

    private TaskCategories() { }

    static List<Category> all(Context context) {
        List<Category> result = new ArrayList<>();
        // 默认分类不可删除，但可以收起；展开状态和颜色单独存，不写进分类数组
        result.add(new Category(0, DEFAULT, defaultExpanded(context), defaultColor(context)));
        try {
            String json = prefs(context).getString(KEY, "[]");
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                int id = item.getInt("id");
                result.add(new Category(
                        id,
                        item.getString("name"),
                        item.optBoolean("expanded", true),
                        item.optInt("color", defaultKindFor(id))
                ));
            }
        } catch (JSONException ignored) { }
        return result;
    }

    static Category add(Context context, String name) {
        List<Category> existing = all(context);
        int nextId = 1;
        for (Category c : existing) {
            if (c.id >= nextId) nextId = c.id + 1;
        }
        Category cat = new Category(nextId, name, true, defaultKindFor(nextId));
        List<Category> toSave = new ArrayList<>();
        for (Category c : existing) {
            if (c.id > 0) toSave.add(c); // 跳过默认分类
        }
        toSave.add(cat);
        save(context, toSave);
        return cat;
    }

    static void update(Context context, List<Category> cats) {
        List<Category> toSave = new ArrayList<>();
        for (Category c : cats) {
            if (c.id > 0) toSave.add(c); // 跳过默认分类
        }
        save(context, toSave);
    }

    /** 改名（默认分类不允许改）。 */
    static void rename(Context context, int categoryId, String name) {
        if (categoryId <= 0) return;
        List<Category> cats = all(context);
        for (Category c : cats) {
            if (c.id == categoryId) {
                c.name = name;
                break;
            }
        }
        update(context, cats);
    }

    /** 修改某个分类的颜色；默认分类的颜色单独存。 */
    static void setColor(Context context, int categoryId, int colorKind) {
        // -1 = 自动，按 id 取默认色；其余必须是 0..7
        int safe = colorKind >= 0 && colorKind < UiPalette.COLOR_COUNT ? colorKind : -1;
        if (categoryId <= 0) {
            prefs(context).edit().putInt(KEY_DEFAULT_COLOR,
                    safe < 0 ? DEFAULT_COLOR : safe).apply();
            return;
        }
        List<Category> cats = all(context);
        for (Category c : cats) {
            if (c.id == categoryId) {
                c.color = safe;
                break;
            }
        }
        update(context, cats);
    }

    /** 某个分类当前的颜色编号；分类不存在时按 id 退回默认色。 */
    static int colorKind(Context context, int categoryId) {
        for (Category c : all(context)) {
            if (c.id == categoryId) return c.colorKind();
        }
        return defaultKindFor(categoryId);
    }

    /** 没选过颜色时的默认色：默认分类用绿色，新分类按 id 轮换。 */
    static int defaultKindFor(int categoryId) {
        if (categoryId <= 0) return DEFAULT_COLOR;
        return COLOR_ORDER[(categoryId - 1) % COLOR_ORDER.length];
    }

    private static int defaultColor(Context context) {
        return prefs(context).getInt(KEY_DEFAULT_COLOR, DEFAULT_COLOR);
    }

    /** 删除分类，分类下的任务退回默认分类。 */
    static void delete(Context context, int categoryId) {
        if (categoryId <= 0) return;
        List<Category> keep = new ArrayList<>();
        for (Category c : all(context)) {
            if (c.id != categoryId) keep.add(c);
        }
        update(context, keep);
        for (ReminderSettings.Rule rule : ReminderSettings.scheduledRules(context)) {
            if (rule.categoryId == categoryId) {
                ReminderSettings.upsertRule(context, rule.withCategory(0));
            }
        }
    }

    static void toggleExpanded(Context context, int categoryId) {
        if (categoryId <= 0) {
            // 默认分类不在分类数组里，单独存一个开关
            prefs(context).edit().putBoolean(KEY_DEFAULT_EXPANDED, !defaultExpanded(context)).apply();
            return;
        }
        List<Category> cats = all(context);
        for (Category c : cats) {
            if (c.id == categoryId) {
                c.expanded = !c.expanded;
                break;
            }
        }
        update(context, cats);
    }

    private static boolean defaultExpanded(Context context) {
        return prefs(context).getBoolean(KEY_DEFAULT_EXPANDED, true);
    }

    private static void save(Context context, List<Category> cats) {
        JSONArray array = new JSONArray();
        for (Category c : cats) {
            if (c.id <= 0) continue; // 不保存默认分类
            try {
                JSONObject item = new JSONObject();
                item.put("id", c.id);
                item.put("name", c.name);
                item.put("expanded", c.expanded);
                item.put("color", c.color);
                array.put(item);
            } catch (JSONException ignored) { }
        }
        prefs(context).edit().putString(KEY, array.toString()).apply();
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("task_categories", Context.MODE_PRIVATE);
    }

    static final class Category {
        final int id;
        String name;
        boolean expanded;
        /** UiPalette 类目色编号；-1 表示还没选过，按 id 取默认色。 */
        int color;

        Category(int id, String name, boolean expanded) {
            this(id, name, expanded, defaultKindFor(id));
        }

        Category(int id, String name, boolean expanded, int color) {
            this.id = id;
            this.name = name;
            this.expanded = expanded;
            this.color = color;
        }

        int colorKind() {
            return color >= 0 && color < UiPalette.COLOR_COUNT ? color : defaultKindFor(id);
        }
    }
}
