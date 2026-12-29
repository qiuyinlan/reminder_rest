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
 * 记录页的固定事项目录：每项自带类目色，支持新建自定义事项。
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

    private static final String[] PRESET_TITLES = {
            "主动学习", "刷视频赚钱", "运动健身", "洗手间", "英语", "基础",
            "探索", "复盘", "玩手机", "饮食", "喝水", "护眼", "走动", "放松颈椎"
    };
    private static final int[] PRESET_COLORS = {
            UiPalette.CAT_WALK, UiPalette.CAT_EYES, UiPalette.CAT_NECK, UiPalette.CAT_WATER,
            UiPalette.CAT_RELAX, UiPalette.CAT_OTHER, UiPalette.CAT_COMPANION, UiPalette.CAT_FOCUS,
            UiPalette.CAT_EYES, UiPalette.CAT_NECK, UiPalette.CAT_WATER, UiPalette.CAT_EYES,
            UiPalette.CAT_WALK, UiPalette.CAT_RELAX
    };

    private ActivityCatalog() { }

    static List<Item> presets() {
        List<Item> result = new ArrayList<>();
        for (int i = 0; i < PRESET_TITLES.length; i++) {
            result.add(new Item(PRESET_TITLES[i], PRESET_COLORS[i]));
        }
        return result;
    }

    /** 固定事项 + 用户新建事项，按名称去重（自定义优先）。 */
    static List<Item> all(Context context) {
        Map<String, Integer> items = new LinkedHashMap<>();
        for (Item item : presets()) items.put(item.title, item.color);
        for (Item item : custom(context)) items.put(item.title, item.color);
        List<Item> result = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : items.entrySet()) {
            result.add(new Item(entry.getKey(), entry.getValue()));
        }
        return result;
    }

    /** 选择器用：自建事项在前，固定事项在后，按名称去重。 */
    static List<Item> allForPicker(Context context) {
        List<Item> result = new ArrayList<>(custom(context));
        java.util.Set<String> names = new java.util.HashSet<>();
        for (Item item : result) names.add(item.title);
        for (Item item : presets()) {
            if (names.add(item.title)) result.add(item);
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

    /** 未选择事项的时间段默认用绿色，可在右上角「⋯」里改默认色。 */
    static int defaultColor(Context context) {
        int kind = prefs(context).getInt(KEY_DEFAULT_COLOR, UiPalette.CAT_WALK);
        return kind >= 0 && kind < UiPalette.COLOR_COUNT ? kind : UiPalette.CAT_WALK;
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

    /** 时间段的色块颜色：事项用自身目录色，非事项一律用默认色。 */
    static int colorForSpan(Context context, ActivityTimeStore.Span span) {
        if (span == null) return defaultColor(context);
        if (!span.catalog) return defaultColor(context);
        return colorOf(context, span.title, span.color);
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
