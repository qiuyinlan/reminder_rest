package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * 任务的「进行中」标记：按天存任务 id，第二天自然失效。
 * 只是清单上的状态，不影响提醒和完成记录。
 */
final class TaskProgress {
    private static final String PREFS = "task_progress";

    private TaskProgress() { }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String key(long dayStart) {
        return "inprogress_" + dayStart;
    }

    static List<Integer> ids(Context context, long dayStart) {
        List<Integer> result = new ArrayList<>();
        String raw = prefs(context).getString(key(dayStart), null);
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

    static boolean isInProgress(Context context, int id, long dayStart) {
        return ids(context, dayStart).contains(id);
    }

    static void set(Context context, int id, long dayStart, boolean on) {
        List<Integer> list = ids(context, dayStart);
        if (on) {
            if (!list.contains(id)) list.add(id);
        } else if (!list.remove(Integer.valueOf(id))) {
            return;
        }
        JSONArray array = new JSONArray();
        for (Integer value : list) array.put(value.intValue());
        prefs(context).edit().putString(key(dayStart), array.toString()).apply();
    }

    /** 任务被勾完成时顺手清掉进行中标记。 */
    static void clear(Context context, int id, long dayStart) {
        set(context, id, dayStart, false);
    }
}
