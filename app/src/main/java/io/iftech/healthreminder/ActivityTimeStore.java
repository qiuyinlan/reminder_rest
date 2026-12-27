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
        final long start;
        final long end;

        Span(String id, String title, int sourceId, int color, long start, long end) {
            this.id = id;
            this.title = title;
            this.sourceId = sourceId;
            this.color = color;
            this.start = start;
            this.end = end;
        }

        Span edited(String title, int color, long start, long end) {
            return new Span(id, title, sourceId, color, start, end);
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
            Span span = read(prefs(context).getString(key, null));
            if (span != null && span.start < until && span.end > from) result.add(span);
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
        return read(prefs(context).getString(RUNNING, null));
    }

    static void start(Context context, String title, int sourceId, int color) {
        if (running(context) != null) return;
        Span span = new Span(UUID.randomUUID().toString(), title, sourceId, color,
                System.currentTimeMillis(), 0);
        prefs(context).edit().putString(RUNNING, encode(span)).apply();
    }

    static Span stop(Context context) {
        Span active = running(context);
        if (active == null) return null;
        Span finished = active.edited(active.title, active.color, active.start,
                Math.max(active.start + 1, System.currentTimeMillis()));
        prefs(context).edit().remove(RUNNING)
                .putString(SPAN + finished.id, encode(finished)).apply();
        return finished;
    }

    private static Span read(String value) {
        if (value == null) return null;
        try {
            JSONObject row = new JSONObject(value);
            return new Span(row.getString("id"), row.getString("title"),
                    row.optInt("source", -1), row.optInt("color", -1),
                    row.getLong("start"), row.optLong("end"));
        } catch (JSONException ignored) {
            return null;
        }
    }

    private static String encode(Span span) {
        try {
            return new JSONObject().put("id", span.id).put("title", span.title)
                    .put("source", span.sourceId).put("color", span.color)
                    .put("start", span.start).put("end", span.end).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
