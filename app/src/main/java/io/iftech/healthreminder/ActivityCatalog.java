package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 记录页的事项目录：只保存用户主动添加的事项，每项自带颜色。
 * 与 ActivityTimeStore 的标题对应，供补录选择器与统计页共用。
 */
final class ActivityCatalog {
    private static final String PREFS = "record_activity_catalog";
    private static final String KEY_CUSTOM = "custom_v1";
    private static final String KEY_DEFAULT_COLOR = "default_color";

    static final class Item {
        final String title;
        final int color;

        Item(String title, int color) {
            this.title = title;
            this.color = color;
        }
    }

    private ActivityCatalog() { }

    /** 全部事项 = 用户创建的事项，没有预置项。 */
    static List<Item> all(Context context) {
        Map<String, Integer> items = new LinkedHashMap<>();
        for (Item item : custom(context)) items.put(item.title, item.color);
        List<Item> result = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : items.entrySet()) {
            result.add(new Item(entry.getKey(), entry.getValue()));
        }
        return result;
    }

    static List<Item> custom(Context context) {
        List<Item> result = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(context).getString(KEY_CUSTOM, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                String title = obj.optString("title", "").trim();
                int color = obj.optInt("color", UiPalette.CAT_WALK);
                if (!title.isEmpty() && color >= 0 && color < UiPalette.COLOR_COUNT) {
                    result.add(new Item(title, color));
                }
            }
        } catch (JSONException ignored) { }
        return result;
    }

    static void add(Context context, String title, int color) {
        String name = title == null ? "" : title.trim();
        if (name.isEmpty()) return;
        int kind = color >= 0 && color < UiPalette.COLOR_COUNT ? color : UiPalette.CAT_WALK;
        List<Item> items = custom(context);
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).title.equals(name)) {
                items.set(i, new Item(name, kind));
                save(context, items);
                return;
            }
        }
        items.add(new Item(name, kind));
        save(context, items);
    }

    /** 编辑事项名字与颜色，并把历史记录里同名的事项同步改名改色。 */
    static void rename(Context context, String oldTitle, String newTitle, int color) {
        String before = oldTitle == null ? "" : oldTitle.trim();
        String after = newTitle == null ? "" : newTitle.trim();
        if (before.isEmpty() || after.isEmpty()) return;
        int kind = color >= 0 && color < UiPalette.COLOR_COUNT ? color : UiPalette.CAT_WALK;
        List<Item> items = custom(context);
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).title.equals(before)) {
                items.set(i, new Item(after, kind));
                break;
            }
        }
        save(context, items);
        if (!before.equals(after)) {
            for (ActivityTimeStore.Span span : ActivityTimeStore.overlapping(context, 0, Long.MAX_VALUE)) {
                if (!span.catalog) continue;
                List<String> spanItems = new ArrayList<>(span.items);
                boolean hit = false;
                for (int i = 0; i < spanItems.size(); i++) {
                    if (before.equals(spanItems.get(i))) {
                        spanItems.set(i, after);
                        hit = true;
                    }
                }
                if (!spanItems.isEmpty() && before.equals(span.title)) hit = true;
                if (hit) {
                    String title = spanItems.isEmpty() ? after : spanItems.get(0);
                    ActivityTimeStore.save(context, span.edited(title, kind, true,
                            spanItems, span.tasks, span.description, span.start, span.end));
                }
            }
        }
    }

    /** 未选择事项和任务的时间段默认用灰色，可在右上角「⋯」里改默认色。 */
    static int defaultColor(Context context) {
        int kind = prefs(context).getInt(KEY_DEFAULT_COLOR, UiPalette.CAT_GRAY);
        return kind >= 0 && kind < UiPalette.COLOR_COUNT ? kind : UiPalette.CAT_GRAY;
    }

    static void setDefaultColor(Context context, int kind) {
        if (kind < 0 || kind >= UiPalette.COLOR_COUNT) return;
        prefs(context).edit().putInt(KEY_DEFAULT_COLOR, kind).apply();
    }

    /** 旧数据迁移：没有 catalog 标记时，按标题+颜色是否命中目录来判定是不是事项。 */
    static boolean isCatalogItem(Context context, String title, int color) {
        if (title == null || title.trim().isEmpty()) return false;
        for (Item item : all(context)) {
            if (item.title.equals(title.trim()) && item.color == color) return true;
        }
        return false;
    }

    /** 记录的最终颜色：显式颜色优先，其次查事项目录，未知名称不按标题自动猜色。 */
    static int colorOf(Context context, String title, int explicit) {
        if (explicit >= 0 && explicit < UiPalette.COLOR_COUNT) return explicit;
        if (title != null) {
            for (Item item : all(context)) {
                if (item.title.equals(title.trim())) return item.color;
            }
        }
        return defaultColor(context);
    }

    /** 时间段的色块颜色：事项用自身目录色，其次按任务分类色，都没选时用默认灰色。 */
    static int colorForSpan(Context context, ActivityTimeStore.Span span) {
        if (span == null) return defaultColor(context);
        if (span.catalog) return colorOf(context, span.title, span.color);
        int taskKind = taskColor(context, span);
        return taskKind >= 0 ? taskKind : defaultColor(context);
    }

    /** 按任务所属分类取与任务页一致的颜色；匹配不到返回 -1。 */
    static int taskColor(Context context, ActivityTimeStore.Span span) {
        if (span == null || span.tasks.isEmpty()) return -1;
        List<ReminderSettings.Rule> rules = Tasks.all(context);
        for (String title : span.tasks) {
            for (ReminderSettings.Rule rule : rules) {
                if (rule.title.equals(title)) {
                    int kind = TaskCategories.colorKind(context, rule.categoryId);
                    if (kind >= 0 && kind < UiPalette.COLOR_COUNT) return kind;
                }
            }
        }
        return -1;
    }

    private static void save(Context context, List<Item> items) {
        JSONArray arr = new JSONArray();
        for (Item item : items) {
            try {
                arr.put(new JSONObject().put("title", item.title).put("color", item.color));
            } catch (JSONException ignored) { }
        }
        prefs(context).edit().putString(KEY_CUSTOM, arr.toString()).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String durationText(long millis) {
        long minutes = Math.max(0, millis / 60_000);
        if (minutes < 60) return minutes + "分";
        return String.format(Locale.CHINA, "%d时%d分", minutes / 60, minutes % 60);
    }
}
