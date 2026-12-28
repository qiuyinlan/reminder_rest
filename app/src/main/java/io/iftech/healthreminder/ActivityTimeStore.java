package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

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
        /** true=从固定/新建事项目录选出来的事项；false=直接填写的事情记录。 */
        final boolean catalog;
        final long start;
        final long end;
        final FocusDeadline focus;

        Span(String id, String title, int sourceId, int color, long start, long end) {
            this(id, title, sourceId, color, false, start, end, null);
        }

        Span(String id, String title, int sourceId, int color, boolean catalog,
             long start, long end) {
            this(id, title, sourceId, color, catalog, start, end, null);
        }

        private Span(String id, String title, int sourceId, int color, boolean catalog,
                     long start, long end, FocusDeadline focus) {
            this.id = id;
            this.title = title;
            this.sourceId = sourceId;
            this.color = color;
            this.catalog = catalog;
            this.start = start;
            this.end = end;
            this.focus = focus;
        }

        Span edited(String title, int color, boolean catalog, long start, long end) {
            return new Span(id, title, sourceId, color, catalog, start, end);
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
                start, 0, focus);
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
            return new Span(row.getString("id"), title, row.optInt("source", -1), color,
                    catalog, row.getLong("start"), row.optLong("end"),
                    FocusDeadline.read(row.optString("focus")));
        } catch (JSONException ignored) {
            return null;
        }
    }

    private static String encode(Span span) {
        try {
            return new JSONObject().put("id", span.id).put("title", span.title)
                    .put("source", span.sourceId).put("color", span.color)
                    .put("catalog", span.catalog)
                    .put("start", span.start).put("end", span.end)
                    .put("focus", span.focus == null ? null : span.focus.encode()).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
