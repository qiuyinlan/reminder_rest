package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** 自定义身体分类；旧 DailyBodyNote 原样保留，每分类每天一份可修改回答。 */
final class BodyCategories {
    private static final String PREFS = "body_categories";
    static final class Category {
        final String id, name, icon, prompt;
        Category(String id, String name, String icon, String prompt) {
            this.id = id; this.name = name; this.icon = icon; this.prompt = prompt;
        }
        String glyph() {
            return icon.isEmpty() || icon.startsWith("img:")
                    ? name.substring(0, name.offsetByCodePoints(0, 1)) : icon;
        }
    }
    private BodyCategories() { }
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    static List<Category> all(Context c) {
        List<Category> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs(c).getString("categories", "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null || o.optString("id").isEmpty() || o.optString("name").trim().isEmpty()) continue;
                result.add(new Category(o.getString("id"), o.getString("name"),
                        o.optString("icon"), o.optString("prompt", "今天怎么样？")));
            }
        } catch (org.json.JSONException ignored) { }
        return result;
    }
    static Category find(Context c, String id) {
        for (Category category : all(c)) if (category.id.equals(id)) return category;
        return null;
    }
    static synchronized Category add(Context c, String name, String icon, String prompt) {
        name = name == null ? "" : name.trim();
        prompt = prompt == null ? "" : prompt.trim();
        if (name.isEmpty() || name.length() > 30) throw new IllegalArgumentException("分类名称须为 1–30 字");
        if (prompt.isEmpty() || prompt.length() > 200) throw new IllegalArgumentException("请填写 1–200 字的提问提示语");
        for (String reserved : new String[]{"身体记录", "身体情况", "喝水", "甜食", "甜品", "蛋糕", "睡眠", "经期"}) {
            if (reserved.equals(name)) throw new IllegalArgumentException("请换一个名称，避免与已有类型重复");
        }
        List<Category> categories = all(c);
        for (Category category : categories) if (category.name.equalsIgnoreCase(name))
            throw new IllegalArgumentException("这个分类名称已经存在");
        Category created = new Category("custom_" + UUID.randomUUID(), name, icon == null ? "" : icon, prompt);
        categories.add(created);
        JSONArray array = new JSONArray();
        try {
            for (Category category : categories) {
                JSONObject o = new JSONObject();
                o.put("id", category.id); o.put("name", category.name);
                o.put("icon", category.icon); o.put("prompt", category.prompt); array.put(o);
            }
        } catch (org.json.JSONException e) { throw new IllegalStateException(e); }
        prefs(c).edit().putString("categories", array.toString()).apply();
        return created;
    }
    static String read(Context c, String id, Calendar day) {
        return prefs(c).getString("answer/" + id + "/" + DailyBodyNote.dayKey(day), "");
    }
    static void save(Context c, String id, Calendar day, String answer) {
        if (find(c, id) == null) throw new IllegalArgumentException("分类不存在");
        String key = "answer/" + id + "/" + DailyBodyNote.dayKey(day);
        SharedPreferences.Editor editor = prefs(c).edit();
        String value = answer == null ? "" : answer.trim();
        if (value.isEmpty()) editor.remove(key); else editor.putString(key, value);
        editor.apply();
    }
    static Map<String, String> answers(Context c, String id) {
        Map<String, String> result = new TreeMap<>();
        String prefix = "answer/" + id + "/";
        for (Map.Entry<String, ?> entry : prefs(c).getAll().entrySet()) {
            if (!entry.getKey().startsWith(prefix) || !(entry.getValue() instanceof String)) continue;
            String date = entry.getKey().substring(prefix.length());
            String value = (String) entry.getValue();
            if (date.matches("\\d{4}-\\d{2}-\\d{2}") && !value.trim().isEmpty()) result.put(date, value);
        }
        return result;
    }
}
