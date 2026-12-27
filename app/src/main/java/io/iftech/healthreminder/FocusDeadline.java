package io.iftech.healthreminder;

import android.content.Context;
import android.os.SystemClock;

/** Countdown based on elapsed time, with a wall-clock end for saved records. */
final class FocusDeadline {
    final long endAt;
    private final long elapsedEnd;
    private final int boot;

    private FocusDeadline(long endAt, long elapsedEnd, int boot) {
        this.endAt = endAt;
        this.elapsedEnd = elapsedEnd;
        this.boot = boot;
    }

    static FocusDeadline start(Context context, long start, int minutes) {
        long millis = minutes * 60_000L;
        return new FocusDeadline(start + millis, SystemClock.elapsedRealtime() + millis,
                SleepMode.boot(context));
    }

    long remaining(Context context) {
        return remaining(System.currentTimeMillis(), SystemClock.elapsedRealtime(), SleepMode.boot(context));
    }

    long remaining(long now, long elapsed, int currentBoot) {
        if (boot != currentBoot) return 0;
        return Math.max(0, Math.min(endAt - now, elapsedEnd - elapsed));
    }

    long recordedEnd(long start, long now) {
        return Math.max(start + 1, Math.min(now, endAt));
    }

    String encode() {
        return endAt + ":" + elapsedEnd + ":" + boot;
    }

    static FocusDeadline read(String value) {
        if (value == null || value.isEmpty()) return null;
        String[] parts = value.split(":");
        if (parts.length != 3) return null;
        try {
            return new FocusDeadline(Long.parseLong(parts[0]), Long.parseLong(parts[1]),
                    Integer.parseInt(parts[2]));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
