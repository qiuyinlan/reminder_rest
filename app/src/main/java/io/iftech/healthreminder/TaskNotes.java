package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 任务完成时顺手记下的一句话，按任务和日期保存，复盘时间线会并到那条完成记录上。 */
final class TaskNotes {
    private static final String PREFS = "task_notes";
    private TaskNotes() { }

    private static String key(int ruleId, long dayStart) {
        String day = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(dayStart));
        return "note_" + day + "_" + ruleId;
    }

    static String get(Context context, int ruleId, long dayStart) {
        String note = prefs(context).getString(key(ruleId, dayStart), "");
        return note == null ? "" : note.trim();
    }

    static void save(Context context, int ruleId, long dayStart, String text) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            remove(context, ruleId, dayStart);
            return;
        }
        prefs(context).edit().putString(key(ruleId, dayStart), value).apply();
    }

    static void remove(Context context, int ruleId, long dayStart) {
        prefs(context).edit().remove(key(ruleId, dayStart)).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
