package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 任务在清单里的自定义顺序：按模块存一组规则 id。
 * 没拖动过的任务不出现在列表里，按原有先后排在后面。
 */
final class TaskOrder {
    private static final String PREFS = "task_order";

    private TaskOrder() { }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String key(String module) {
        return "order_" + module;
    }

    private static List<Integer> read(Context context, String module) {
        List<Integer> result = new ArrayList<>();
        String raw = prefs(context).getString(key(module), null);
        if (raw == null || raw.trim().isEmpty()) return result;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                int id = array.optInt(i, -1);
                if (id > 0 && !result.contains(id)) result.add(id);
            }
        } catch (Exception ignored) { }
        return result;
    }

    private static void write(Context context, String module, List<Integer> ids) {
        JSONArray array = new JSONArray();
        for (Integer id : ids) array.put(id.intValue());
        prefs(context).edit().putString(key(module), array.toString()).apply();
    }

    /** 把模块里新出现的任务补到末尾，并清掉已经删掉的 id。 */
    static List<Integer> normalize(Context context, String module) {
        List<ReminderSettings.Rule> rules = ReminderSettings.moduleRules(context, module);
        List<Integer> alive = new ArrayList<>();
        for (ReminderSettings.Rule rule : rules) alive.add(rule.id);

        List<Integer> kept = new ArrayList<>();
        for (Integer id : read(context, module)) {
            if (alive.contains(id) && !kept.contains(id)) kept.add(id);
        }
        boolean changed = kept.size() != read(context, module).size();
        for (Integer id : alive) {
            if (!kept.contains(id)) {
                kept.add(id);
                changed = true;
            }
        }
        if (changed) write(context, module, kept);
        return kept;
    }

    /**
     * 撤销删除：把刚恢复的任务插回删除前的位置。其他任务（包括撤销前新建的）
     * 只做相对移动，不会丢；位置超出当前列表时落在末尾。
     */
    static void restore(Context context, String module, Map<Integer, Integer> positions) {
        if (positions == null || positions.isEmpty()) return;
        List<Integer> order = normalize(context, module);
        for (Integer id : positions.keySet()) order.remove(id);
        List<Map.Entry<Integer, Integer>> sorted = new ArrayList<>(positions.entrySet());
        Collections.sort(sorted, (first, second) -> {
            int byPosition = Integer.compare(first.getValue(), second.getValue());
            return byPosition != 0 ? byPosition : Integer.compare(first.getKey(), second.getKey());
        });
        for (Map.Entry<Integer, Integer> entry : sorted) {
            int index = Math.max(0, Math.min(entry.getValue(), order.size()));
            order.add(index, entry.getKey());
        }
        write(context, module, order);
    }

    /** 按保存的顺序排一堆任务（同一分类里的子集）。 */
    static List<ReminderSettings.Rule> sort(Context context, String module,
                                            List<ReminderSettings.Rule> rules) {
        List<Integer> order = normalize(context, module);
        final Map<Integer, Integer> rank = new HashMap<>();
        for (int i = 0; i < order.size(); i++) rank.put(order.get(i), i);
        List<ReminderSettings.Rule> result = new ArrayList<>(rules);
        Collections.sort(result, (a, b) -> {
            Integer ra = rank.get(a.id);
            Integer rb = rank.get(b.id);
            if (ra == null && rb == null) return Integer.compare(a.id, b.id);
            if (ra == null) return 1;
            if (rb == null) return -1;
            return Integer.compare(ra, rb);
        });
        return result;
    }

    /**
     * 在一次拖动里移动任务：相对同分类的可见顺序走 steps 步（负=上移，正=下移）。
     * 只在整模块顺序里交换这两个任务的位置，其它任务和别的分类不受影响。
     */
    static void move(Context context, String module, List<Integer> scopeIds,
                     int draggedId, int steps) {
        if (steps == 0) return;
        int scopeIndex = scopeIds.indexOf(draggedId);
        if (scopeIndex < 0) return;
        List<Integer> order = normalize(context, module);

        int dir = steps > 0 ? 1 : -1;
        int current = scopeIndex;
        for (int i = 0; i < Math.abs(steps); i++) {
            int next = current + dir;
            if (next < 0 || next >= scopeIds.size()) break;
            if (!swap(order, scopeIds.get(current), scopeIds.get(next))) break;
            current = next;
        }
        write(context, module, order);
    }

    private static boolean swap(List<Integer> order, int first, int second) {
        int a = order.indexOf(first);
        int b = order.indexOf(second);
        if (a < 0 || b < 0) return false;
        order.set(a, second);
        order.set(b, first);
        return true;
    }
}
