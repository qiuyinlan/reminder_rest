package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 每日复盘：一条固定规则（module=review）+ 每天一条一条的小记录。
 * 每条带自己的时间，互不合并；长按某条可以单独改或删。
 * 旧版本存的是「一天一段纯文本」，读到时自动迁移成一条。
 */
final class ReviewStore {
    static final int RULE_ID = 1000010;
    private static final String PREFS = "review_notes";
    /** 默认 21:30。 */
    private static final int DEFAULT_SECONDS = 21 * 3600 + 30 * 60;

    /** 复盘里的一条小记录。at=0 表示从旧版本迁移过来的，没有具体时间。 */
    static final class Entry {
        final long at;
        final String text;

        Entry(long at, String text) {
            this.at = at;
            this.text = text;
        }
    }

    /** 悬浮窗「复制」区的提示词，只用于复制，不参与复盘输入。 */
    private static final String KEY_COPY_PHRASES = "copy_phrases";
    /** 复盘「一键输入」的快捷语句，和提示词复制区完全分开。 */
    private static final String KEY_REVIEW_PHRASES = "review_phrases";
    /** 复制今天的复盘时，是否带上今天完成的任务和微习惯。 */
    private static final String KEY_INCLUDE_DONE = "include_done_in_copy";

    private ReviewStore() { }

    static String dayKey() {
        return dayKey(Calendar.getInstance());
    }

    static String dayKey(Calendar day) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(day.getTime());
    }

    /** 某条记录的时间，显示成 21:30。 */
    static String clock(long at) {
        return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(at));
    }

    /** 某天的全部记录，按时间正序（先写的在上）。 */
    static List<Entry> entries(Context context, String key) {
        List<Entry> result = new ArrayList<>();
        SharedPreferences p = prefs(context);
        String raw = p.getString(key, null);
        if (raw == null || raw.trim().isEmpty()) return result;
        String trimmed = raw.trim();
        if (!trimmed.startsWith("[")) {
            // 旧格式（一天一段纯文本）：迁移成一条，原 key 改存 JSON
            result.add(new Entry(0L, trimmed));
            write(context, key, result);
            return result;
        }
        try {
            JSONArray array = new JSONArray(trimmed);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                String text = item.optString("text", "").trim();
                if (text.isEmpty()) continue;
                result.add(new Entry(item.optLong("at", 0L), text));
            }
        } catch (Exception ignored) {
            return result;
        }
        result.sort((a, b) -> Long.compare(a.at, b.at));
        return result;
    }

    static List<Entry> today(Context context) {
        return entries(context, dayKey());
    }

    static int count(Context context, String key) {
        return entries(context, key).size();
    }

    /** 今天再记一条。 */
    static void add(Context context, String text) {
        add(context, dayKey(), text);
    }

    static void add(Context context, String key, String text) {
        add(context, key, text, System.currentTimeMillis());
    }

    static void add(Context context, String key, String text, long at) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) return;
        List<Entry> list = new ArrayList<>(entries(context, key));
        list.add(new Entry(at, value));
        write(context, key, list);
    }

    /** 改某一条；改成空就等于删掉这条。 */
    static void update(Context context, String key, int index, String text) {
        List<Entry> list = new ArrayList<>(entries(context, key));
        if (index < 0 || index >= list.size()) return;
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) list.remove(index);
        else list.set(index, new Entry(list.get(index).at, value));
        write(context, key, list);
    }

    /** 修改某条复盘的记录时间；日期仍由 key 决定。 */
    static void updateAt(Context context, String key, int index, long at) {
        List<Entry> list = new ArrayList<>(entries(context, key));
        if (index < 0 || index >= list.size()) return;
        list.set(index, new Entry(at, list.get(index).text));
        list.sort((a, b) -> Long.compare(a.at, b.at));
        write(context, key, list);
    }

    static void remove(Context context, String key, int index) {
        List<Entry> list = new ArrayList<>(entries(context, key));
        if (index < 0 || index >= list.size()) return;
        list.remove(index);
        write(context, key, list);
    }

    /** 某天全部记录拼成纯文本，每条前面带 HH:mm。 */
    static String read(Context context, String key) {
        return join(entries(context, key));
    }

    static String read(Context context) {
        return read(context, dayKey());
    }

    static String join(List<Entry> list) {
        StringBuilder sb = new StringBuilder();
        for (Entry entry : list) {
            if (sb.length() > 0) sb.append('\n');
            if (entry.at > 0) sb.append(clock(entry.at)).append(' ');
            sb.append(entry.text);
        }
        return sb.toString();
    }

    /** 所有复盘记录，按日期倒序（dayKey -> 全部内容）。 */
    static List<Map.Entry<String, String>> all(Context context) {
        List<Map.Entry<String, String>> result = new ArrayList<>();
        for (Map.Entry<String, ?> entry : prefs(context).getAll().entrySet()) {
            String key = entry.getKey();
            if (key == null || key.length() != 10) continue;
            if (!(entry.getValue() instanceof String)) continue;
            String note = read(context, key).trim();
            if (note.isEmpty()) continue;
            result.add(new AbstractMap.SimpleEntry<>(key, note));
        }
        result.sort((a, b) -> b.getKey().compareTo(a.getKey()));
        return result;
    }

    /** 全部复盘拼成一段纯文本：日期 + 换行 + 内容，段与段空一行。 */
    static String allAsText(Context context) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : all(context)) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(entry.getKey()).append('\n').append(entry.getValue());
        }
        return sb.toString();
    }

    /** 悬浮窗复制区的提示词。旧版共用 phrases 的数据自动迁移到这里。 */
    static List<String> copyPhrases(Context context) {
        String raw = prefs(context).getString(KEY_COPY_PHRASES, null);
        if (raw == null || raw.trim().isEmpty()) {
            raw = prefs(context).getString("phrases", null);
            if (raw != null && !raw.trim().isEmpty()) {
                prefs(context).edit().putString(KEY_COPY_PHRASES, raw).remove("phrases").apply();
            }
        }
        return parsePhrases(raw);
    }

    /** 复盘「一键输入」的快捷语句，只给复盘页用。 */
    static List<String> reviewPhrases(Context context) {
        return parsePhrases(prefs(context).getString(KEY_REVIEW_PHRASES, null));
    }

    private static List<String> parsePhrases(String raw) {
        List<String> result = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) return result;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                String text = array.optString(i, "").trim();
                if (!text.isEmpty()) result.add(text);
            }
        } catch (Exception ignored) { }
        return result;
    }

    static void addCopyPhrase(Context context, String text) {
        addPhrase(context, KEY_COPY_PHRASES, text);
    }

    static void removeCopyPhrase(Context context, String text) {
        removePhrase(context, KEY_COPY_PHRASES, text);
    }

    static void addReviewPhrase(Context context, String text) {
        addPhrase(context, KEY_REVIEW_PHRASES, text);
    }

    static void removeReviewPhrase(Context context, String text) {
        removePhrase(context, KEY_REVIEW_PHRASES, text);
    }

    private static void addPhrase(Context context, String key, String text) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) return;
        List<String> list = new ArrayList<>(parsePhrases(prefs(context).getString(key, null)));
        if (list.contains(value)) return;
        list.add(value);
        savePhrases(context, key, list);
    }

    private static void removePhrase(Context context, String key, String text) {
        List<String> list = new ArrayList<>(parsePhrases(prefs(context).getString(key, null)));
        if (!list.remove(text)) return;
        savePhrases(context, key, list);
    }

    private static void savePhrases(Context context, String key, List<String> list) {
        JSONArray array = new JSONArray();
        for (String text : list) array.put(text);
        prefs(context).edit().putString(key, array.toString()).apply();
    }

    private static void write(Context context, String key, List<Entry> list) {
        if (list.isEmpty()) {
            prefs(context).edit().remove(key).apply();
            return;
        }
        JSONArray array = new JSONArray();
        for (Entry entry : list) {
            JSONObject item = new JSONObject();
            try {
                item.put("at", entry.at);
                item.put("text", entry.text);
                array.put(item);
            } catch (Exception ignored) { }
        }
        prefs(context).edit().putString(key, array.toString()).apply();
    }

    /** 记完今天这一句：算今天已完成，并把下次提醒推到明天。 */
    static void markDone(Context context, int ruleId) {
        ReminderSettings.markCompleted(context, ruleId, 1);
        ReminderScheduler.update(context);
    }

    static int mood(Context context, String day) {
        return prefs(context).getInt("mood_" + day, -1);
    }

    static void setMood(Context context, String day, int mood) {
        SharedPreferences.Editor editor = prefs(context).edit();
        if (mood < 0) editor.remove("mood_" + day);
        else editor.putInt("mood_" + day, mood);
        editor.apply();
    }

    static boolean includeDoneInCopy(Context context) {
        return prefs(context).getBoolean(KEY_INCLUDE_DONE, false);
    }

    static void setIncludeDoneInCopy(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_INCLUDE_DONE, on).apply();
    }

    /** 时间线上的一项：复盘记录，或今天完成的任务/微习惯。 */
    static final class TimelineItem {
        final long at;
        final String text;
        final boolean completion;
        /** 复盘记录在当天 entries 里的下标；完成项是 -1。 */
        final int entryIndex;

        TimelineItem(long at, String text, boolean completion, int entryIndex) {
            this.at = at;
            this.text = text;
            this.completion = completion;
            this.entryIndex = entryIndex;
        }
    }

    /** 今天完成的任务和微习惯，带完成时间。任务有「记一笔」时把备注并进同一条。 */
    static List<Map.Entry<Long, String>> doneToday(Context context) {
        return doneOnDay(context, ReminderRecord.dayStart(System.currentTimeMillis()), false);
    }

    /** 某一天完成的任务和微习惯，带完成时间。任务有「记一笔」时把备注并进同一条。 */
    static List<Map.Entry<Long, String>> doneOnDay(Context context, long dayStart) {
        return doneOnDay(context, dayStart, false);
    }

    /** 复盘未开启「完成」时，仍展示带「记一笔」的任务和微习惯完成记录。 */
    private static List<Map.Entry<Long, String>> doneOnDay(Context context, long dayStart,
                                                            boolean onlyNotedTasks) {
        Calendar nextDay = Calendar.getInstance();
        nextDay.setTimeInMillis(dayStart);
        nextDay.add(Calendar.DAY_OF_MONTH, 1);
        long dayEnd = nextDay.getTimeInMillis();
        List<Map.Entry<Long, String>> items = new ArrayList<>();
        for (ReminderSettings.Rule task : Tasks.all(context)) {
            long at = ReminderSettings.completedAt(context, task.id, dayStart);
            if (at >= dayStart && at < dayEnd) {
                String note = TaskNotes.get(context, task.id, dayStart);
                if (onlyNotedTasks && note.isEmpty()) continue;
                items.add(new AbstractMap.SimpleEntry<>(at,
                        note.isEmpty() ? task.title : task.title + "：" + note));
            }
        }
        for (Habits.Habit habit : Habits.all(context)) {
            long at = Habits.completedAt(context, habit.id, dayStart);
            if (at >= dayStart && at < dayEnd) {
                String note = TaskNotes.getHabit(context, habit.id, dayStart);
                if (onlyNotedTasks && note.isEmpty()) continue;
                items.add(new AbstractMap.SimpleEntry<>(at,
                        note.isEmpty() ? habit.title : habit.title + "：" + note));
            }
        }
        // 子任务直接从完成记录读取，不依赖父任务当前是否还在列表里。
        // 否则父任务被归档/日期过滤后，已经完成的子任务会从复盘时间线消失。
        // 只展示带「记一笔」的完成项时，子任务没有备注，不参与。
        for (ReminderRecord record : onlyNotedTasks
                ? java.util.Collections.<ReminderRecord>emptyList()
                : ReminderRecord.all(context)) {
            if (!ReminderSettings.MODULE_SUBTASK.equals(record.module)) continue;
            if (!ReminderRecord.KIND_DONE.equals(record.kind)) continue;
            if (record.endedAt < dayStart || record.endedAt >= dayEnd) continue;
            String title = record.action;
            int separator = title.indexOf(':');
            if (separator >= 0 && separator + 1 < title.length()) {
                String parentKey = title.substring(0, separator);
                String subtaskTitle = title.substring(separator + 1).trim();
                String parentTitle = parentTitle(context, parentKey);
                title = parentTitle.isEmpty() ? subtaskTitle : parentTitle + "-" + subtaskTitle;
            }
            if (!title.trim().isEmpty()) {
                items.add(new AbstractMap.SimpleEntry<>(record.endedAt, title.trim()));
            }
        }
        items.sort((a, b) -> Long.compare(a.getKey(), b.getKey()));
        return items;
    }

    private static String parentTitle(Context context, String parentKey) {
        if (parentKey == null || !parentKey.startsWith("p")) return "";
        try {
            int parentId = Integer.parseInt(parentKey.substring(1));
            ReminderSettings.Rule parent = ReminderSettings.ruleById(context, parentId);
            if (parent != null) return parent.title;
            Habits.Habit habit = Habits.byParentId(context, parentId);
            return habit == null ? "" : habit.title;
        } catch (NumberFormatException ignored) {
            return "";
        }
    }

    static boolean hasDoneToday(Context context) {
        return !doneToday(context).isEmpty();
    }

    /** 今天的时间线：复盘记录和完成项按时间穿插在一起。 */
    static List<TimelineItem> timeline(Context context, boolean includeDone) {
        return timelineOnDay(context, dayKey(),
                ReminderRecord.dayStart(System.currentTimeMillis()), includeDone);
    }

    /** 某一天的时间线：复盘记录和完成项按时间穿插在一起。 */
    static List<TimelineItem> timelineOnDay(Context context, String key, long dayStart,
                                            boolean includeDone) {
        List<TimelineItem> result = new ArrayList<>();
        List<Entry> entries = entries(context, key);
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            result.add(new TimelineItem(entry.at, entry.text, false, i));
        }
        for (Map.Entry<Long, String> item : includeDone
                ? doneOnDay(context, dayStart) : doneOnDay(context, dayStart, true)) {
            result.add(new TimelineItem(item.getKey(), item.getValue(), true, -1));
        }
        result.sort((a, b) -> {
            if (a.at == 0 && b.at == 0) return 0;
            if (a.at == 0) return -1;
            if (b.at == 0) return 1;
            return Long.compare(a.at, b.at);
        });
        return result;
    }

    /** dayKey（2026-11-20）对应的当天零点。 */
    static long dayStartForKey(String key) {
        try {
            Date date = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).parse(key);
            return date == null ? 0L : ReminderRecord.dayStart(date.getTime());
        } catch (Exception ignored) {
            return 0L;
        }
    }

    /** 复制用的文本，顺序和页面上看到的时间线一致。 */
    static String timelineAsText(Context context, boolean includeDone) {
        return timelineAsTextForDay(context, dayKey(),
                ReminderRecord.dayStart(System.currentTimeMillis()), includeDone);
    }

    /** 某一天复制用的文本，顺序和页面上看到的时间线一致。 */
    static String timelineAsTextForDay(Context context, String key, long dayStart,
                                       boolean includeDone) {
        StringBuilder sb = new StringBuilder();
        for (TimelineItem item : timelineOnDay(context, key, dayStart, includeDone)) {
            if (sb.length() > 0) sb.append('\n');
            if (item.at > 0) sb.append(clock(item.at)).append(' ');
            if (item.completion) sb.append("✅ ");
            sb.append(item.text);
        }
        return sb.toString();
    }

    /** 复盘提醒是否显示（设置里可关，关了就不出现在提醒事项里）。 */
    static boolean visible(Context context) {
        return prefs(context).getBoolean("review_visible", true);
    }

    static void setVisible(Context context, boolean on) {
        prefs(context).edit().putBoolean("review_visible", on).apply();
        ReminderSettings.Rule rule = rule(context);
        if (rule != null) ReminderSettings.upsertRule(context, rule.withEnabled(on));
    }

    static ReminderSettings.Rule rule(Context context) {
        for (ReminderSettings.Rule rule : ReminderSettings.scheduledRules(context)) {
            if (rule.id != RULE_ID) continue;
            if (!"复盘".equals(rule.title)) {
                ReminderSettings.Rule renamed = rule.withTitle("复盘");
                ReminderSettings.upsertRule(context, renamed);
                return renamed;
            }
            return rule;
        }
        return null;
    }

    static boolean enabled(Context context) {
        ReminderSettings.Rule rule = rule(context);
        return rule != null && rule.enabled;
    }

    /** 拿到复盘规则；还没有就建一条默认的（21:30，先关着）。 */
    static ReminderSettings.Rule ensureRule(Context context) {
        ReminderSettings.Rule rule = rule(context);
        if (rule != null) return rule;
        ReminderSettings.upsertRule(context, build(context, DEFAULT_SECONDS, false));
        return rule(context);
    }

    /** 拿到规则，没有就建（开关用）。 */
    static void setEnabled(Context context, boolean on) {
        ReminderSettings.Rule rule = rule(context);
        rule = rule == null ? build(context, DEFAULT_SECONDS, on) : rule.withEnabled(on);
        ReminderSettings.upsertRule(context, rule);
    }

    private static ReminderSettings.Rule build(Context context, int seconds, boolean enabled) {
        int safe = ((seconds % 86400) + 86400) % 86400;
        ArrayList<Integer> points = new ArrayList<>();
        points.add(safe);
        return ReminderSettings.Rule.withSpecificTimes(RULE_ID, "复盘",
                        safe / 60, safe / 60, 24 * 3600, points, 1, false, enabled)
                .withModule(ReminderSettings.MODULE_REVIEW)
                .withReminderMessage("花一分钟，写下今天的一句");
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
