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
    private static final String KEY_DEFAULT_COLOR_CUSTOM = "default_color_custom";
    /** 是否自动给每个分类分配不同颜色；关闭后没手动改过的分类统一用绿色。 */
    private static final String KEY_AUTO_COLORS = "auto_colors";
    /** 一次性迁移标记：修 beta226「默认=强置绿色」留下的脏数据。 */
    private static final String KEY_COLOR_FIX = "color_fix_forced_green";
    private static boolean autoColors = true;

    /** 默认分类固定用绿色；后面新建的分类按这个顺序轮着给不同颜色。 */
    private static final int DEFAULT_COLOR = UiPalette.CAT_WALK;
    private static final int[] COLOR_ORDER = {
            UiPalette.CAT_WATER, UiPalette.CAT_EYES, UiPalette.CAT_NECK,
            UiPalette.CAT_RELAX, UiPalette.CAT_OTHER, UiPalette.CAT_FOCUS,
            UiPalette.CAT_COMPANION
    };

    private TaskCategories() { }

    static List<Category> all(Context context) {
        autoColors = prefs(context).getBoolean(KEY_AUTO_COLORS, true);
        migrateForcedGreen(context);
        List<Category> result = new ArrayList<>();
        // 默认分类不可删除，但可以收起；展开状态和颜色单独存，不写进分类数组
        result.add(new Category(0, DEFAULT, defaultExpanded(context), defaultColor(context),
                prefs(context).getBoolean(KEY_DEFAULT_COLOR_CUSTOM,
                        defaultColor(context) != DEFAULT_COLOR)));
        try {
            String json = prefs(context).getString(KEY, "[]");
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                int id = item.getInt("id");
                int fallback = autoKindFor(id);
                int color = item.optInt("color", fallback);
                result.add(new Category(
                        id,
                        item.getString("name"),
                        item.optBoolean("expanded", true),
                        color,
                        item.optBoolean("colorCustom", color != fallback)
                ));
            }
        } catch (JSONException ignored) { }
        return result;
    }

    /**
     * 一次性迁移：beta226 里分类颜色窗那格「默认」会把分类强行写成绿色，
     * 并标记成「手动选过」，导致之后自动配色完全失效、点什么都还是绿的。
     * 升级后把这种「绿色 + 手动标记」还原成「自动」。
     */
    private static void migrateForcedGreen(Context context) {
        SharedPreferences p = prefs(context);
        if (p.getBoolean(KEY_COLOR_FIX, false)) return;
        p.edit().putBoolean(KEY_COLOR_FIX, true).apply();
        if (p.getBoolean(KEY_DEFAULT_COLOR_CUSTOM, false)
                && p.getInt(KEY_DEFAULT_COLOR, DEFAULT_COLOR) == DEFAULT_COLOR) {
            p.edit().putBoolean(KEY_DEFAULT_COLOR_CUSTOM, false).apply();
        }
        try {
            JSONArray array = new JSONArray(p.getString(KEY, "[]"));
            boolean changed = false;
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                if (item.optBoolean("colorCustom", false)
                        && item.optInt("color", -1) == DEFAULT_COLOR) {
                    item.put("colorCustom", false);
                    item.put("color", -1);
                    changed = true;
                }
            }
            if (changed) p.edit().putString(KEY, array.toString()).apply();
        } catch (JSONException ignored) { }
    }

    /** 当前是否自动给每个分类分配不同颜色。 */
    static boolean autoColors(Context context) {
        autoColors = prefs(context).getBoolean(KEY_AUTO_COLORS, true);
        return autoColors;
    }

    /** 开/关分类自动配色；关闭后没手动改过的分类全部回到绿色。 */
    static void setAutoColors(Context context, boolean enabled) {
        autoColors = enabled;
        prefs(context).edit().putBoolean(KEY_AUTO_COLORS, enabled).apply();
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

    /** 按顶部导航拖动后的顺序保存分类；只接受现有的正数分类 ID。 */
    static void reorder(Context context, List<Integer> orderedIds) {
        List<Category> existing = all(context);
        List<Category> ordered = new ArrayList<>();
        for (Integer id : orderedIds) {
            if (id == null || id <= 0) continue;
            for (Category category : existing) {
                if (category.id == id && !ordered.contains(category)) {
                    ordered.add(category);
                    break;
                }
            }
        }
        for (Category category : existing) {
            if (category.id > 0 && !ordered.contains(category)) ordered.add(category);
        }
        save(context, ordered);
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
            prefs(context).edit()
                    .putInt(KEY_DEFAULT_COLOR, safe < 0 ? DEFAULT_COLOR : safe)
                    .putBoolean(KEY_DEFAULT_COLOR_CUSTOM, safe >= 0)
                    .apply();
            return;
        }
        List<Category> cats = all(context);
        for (Category c : cats) {
            if (c.id == categoryId) {
                c.color = safe;
                c.colorCustom = safe >= 0;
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
        return autoColors ? autoKindFor(categoryId) : DEFAULT_COLOR;
    }

    /** 不看开关，按 id 轮换的自动配色；用来判断旧数据到底有没有手动改过颜色。 */
    private static int autoKindFor(int categoryId) {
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
                item.put("colorCustom", c.colorCustom);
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
        /** 是否被用户手动改过颜色；没改过的在关闭自动配色时统一变绿。 */
        boolean colorCustom;

        Category(int id, String name, boolean expanded) {
            this(id, name, expanded, defaultKindFor(id));
        }

        Category(int id, String name, boolean expanded, int color) {
            this(id, name, expanded, color, color != autoKindFor(id));
        }

        Category(int id, String name, boolean expanded, int color, boolean colorCustom) {
            this.id = id;
            this.name = name;
            this.expanded = expanded;
            this.color = color;
            this.colorCustom = colorCustom;
        }

        int colorKind() {
            if (colorCustom) {
                return color >= 0 && color < UiPalette.COLOR_COUNT ? color : DEFAULT_COLOR;
            }
            if (!autoColors) return DEFAULT_COLOR;
            return defaultKindFor(id);
        }

        /**
         * 卡片/整行底色用的类目编号。
         * 关掉自动配色（「分类颜色·不区分」）时返回 -1：卡片回到素白，不再上色。
         */
        int cardKind() {
            return autoColors ? colorKind() : -1;
        }
    }
}
