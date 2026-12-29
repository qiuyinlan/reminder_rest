package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Locally recorded time spans and the one running timer. */
final class ActivityTimeStore {
    private static final String PREFS = "activity_time";
    private static final String SPAN = "span_";
    private static final String RUNNING = "running";

    static final class Span {
        final String id;
        final String title;
        final int sourceId;
        final int color;
        /** true=从用户创建的事项目录选出来的事项；false=直接填写的事情记录。 */
        final boolean catalog;
        /** 选中的多个事项名，与任务/描述独立；空列表时兼容旧数据看 title。 */
        final List<String> items;
        /** 从今日任务里选中的任务标题，可多选，与事项独立。 */
        final List<String> tasks;
        /** 任务描述，与事项、任务独立。 */
        final String description;
        final long start;
        final long end;
        final FocusDeadline focus;

        Span(String id, String title, int sourceId, int color, long start, long end) {
            this(id, title, sourceId, color, false, new ArrayList<>(), new ArrayList<>(), "",
                    start, end, null);
        }

        Span(String id, String title, int sourceId, int color, boolean catalog,
             long start, long end) {
            this(id, title, sourceId, color, catalog, new ArrayList<>(), new ArrayList<>(), "",
                    start, end, null);
        }

        Span(String id, String title, int sourceId, int color, boolean catalog,
             List<String> items, List<String> tasks, String description, long start, long end) {
            this(id, title, sourceId, color, catalog, items, tasks, description, start, end, null);
        }

        Span(String id, String title, int sourceId, int color, boolean catalog,
             List<String> items, List<String> tasks, String description,
             long start, long end, FocusDeadline focus) {
            this.id = id;
            this.title = title;
            this.sourceId = sourceId;
            this.color = color;
            this.catalog = catalog;
            this.items = items == null ? new ArrayList<>() : new ArrayList<>(items);
            this.tasks = tasks == null ? new ArrayList<>() : new ArrayList<>(tasks);
            this.description = description == null ? "" : description;
            this.start = start;
            this.end = end;
            this.focus = focus;
        }

        Span edited(String title, int color, boolean catalog, long start, long end) {
            return new Span(id, title, sourceId, color, catalog, items, tasks, description,
                    start, end);
        }

        Span edited(String title, int color, boolean catalog, List<String> items,
                    List<String> tasks, String description, long start, long end) {
            return new Span(id, title, sourceId, color, catalog, items, tasks, description,
                    start, end);
        }
    }

    private ActivityTimeStore() { }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static List<Span> overlapping(Context context, long from, long until) {
        List<Span> result = new ArrayList<>();
        for (String key : prefs(context).getAll().keySet()) {
            if (!key.startsWith(SPAN)) continue;
            Span span = read(context, prefs(context).getString(key, null));
            if (span != null && span.start < until
                    && (span.end > from || (span.start == span.end && span.start == from))) {
                result.add(span);
            }
        }
        return result;
    }

    static void save(Context context, Span span) {
        prefs(context).edit().putString(SPAN + span.id, encode(span)).apply();
    }

    static void remove(Context context, Span span) {
        prefs(context).edit().remove(SPAN + span.id).apply();
    }

    static Span running(Context context) {
        Span active = read(context, prefs(context).getString(RUNNING, null));
        if (active != null && active.focus != null && active.focus.remaining(context) == 0) {
            finish(context, active);
            return null;
        }
        return active;
    }

    static boolean start(Context context, String title, int sourceId, int color, int focusMinutes) {
        if (running(context) != null || (focusMinutes > 0
                && (!AppWatchService.connected() || CompanionAudioService.blocking(context)))) return false;
        long start = System.currentTimeMillis();
        FocusDeadline focus = focusMinutes > 0 ? FocusDeadline.start(context, start, focusMinutes) : null;
        Span span = new Span(UUID.randomUUID().toString(), title, sourceId, color, false,
                new ArrayList<>(), new ArrayList<>(), "", start, 0, focus);
        prefs(context).edit().putString(RUNNING, encode(span)).apply();
        if (focus != null) AppWatchService.refreshSleep();
        return true;
    }

    static Span stop(Context context) {
        Span active = read(context, prefs(context).getString(RUNNING, null));
        if (active == null) return null;
        Span finished = finish(context, active);
        if (active.focus != null) AppWatchService.refreshSleep();
        return finished;
    }

    private static Span finish(Context context, Span active) {
        long now = System.currentTimeMillis();
        long end = active.focus == null ? Math.max(active.start + 1, now)
                : active.focus.recordedEnd(active.start, now);
        Span finished = active.edited(active.title, active.color, active.catalog, active.start, end);
        prefs(context).edit().remove(RUNNING)
                .putString(SPAN + finished.id, encode(finished)).apply();
        return finished;
    }

    private static Span read(Context context, String value) {
        if (value == null) return null;
        try {
            JSONObject row = new JSONObject(value);
            int color = row.optInt("color", -1);
            String title = row.getString("title");
            boolean catalog = row.has("catalog")
                    ? row.optBoolean("catalog", false)
                    : ActivityCatalog.isCatalogItem(context, title, color);
            List<String> items = strings(row.optJSONArray("items"));
            List<String> tasks = strings(row.optJSONArray("tasks"));
            return new Span(row.getString("id"), title, row.optInt("source", -1), color,
                    catalog, items, tasks, row.optString("description", ""),
                    row.getLong("start"), row.optLong("end"),
                    FocusDeadline.read(row.optString("focus")));
        } catch (JSONException ignored) {
            return null;
        }
    }

    private static List<String> strings(JSONArray arr) {
        List<String> result = new ArrayList<>();
        if (arr == null) return result;
        for (int i = 0; i < arr.length(); i++) {
            String value = arr.optString(i, "").trim();
            if (!value.isEmpty()) result.add(value);
        }
        return result;
    }

    private static String encode(Span span) {
        try {
            JSONArray items = new JSONArray();
            for (String item : span.items) items.put(item);
            JSONArray tasks = new JSONArray();
            for (String task : span.tasks) tasks.put(task);
            return new JSONObject().put("id", span.id).put("title", span.title)
                    .put("source", span.sourceId).put("color", span.color)
                    .put("catalog", span.catalog)
                    .put("items", items).put("tasks", tasks).put("description", span.description)
                    .put("start", span.start).put("end", span.end)
                    .put("focus", span.focus == null ? null : span.focus.encode()).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
