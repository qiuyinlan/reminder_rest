package io.iftech.healthreminder;

import static org.junit.Assert.*;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import java.util.Arrays;
import java.util.Calendar;
import java.util.TimeZone;
import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class SleepModeTest {
    private Context app;
    private TimeZone original;
    @Before public void setup() {
        original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        app = RuntimeEnvironment.getApplication();
        SleepMode.prefs(app).edit().clear().commit();
        ReminderSettings.prefs(app).edit().clear().commit();
        app.getSharedPreferences("health_records", Context.MODE_PRIVATE).edit().clear().commit();
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 7);
    }
    @After public void restore() { TimeZone.setDefault(original); }
    private long at(int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(); c.clear(); c.set(2026, Calendar.DECEMBER, day, hour, minute); return c.getTimeInMillis();
    }
    private ReminderSettings.Rule wake(int... seconds) {
        java.util.ArrayList<Integer> points = new java.util.ArrayList<>();
        for (int s : seconds) points.add(s);
        return ReminderSettings.Rule.withSpecificTimes(ReminderSettings.ROUTINE_WAKE_ID, "起床", 0, 0,
                86400, points, 1, false, true);
    }
    @Test public void cutoffCrossesMidnightAndUsesNextWakePoint() {
        assertEquals(at(16, 7, 0), SleepMode.cutoff(wake(7 * 3600), at(15, 22, 0)));
        assertEquals(at(16, 7, 0), SleepMode.cutoff(wake(7 * 3600), at(16, 1, 0)));
        assertEquals(at(16, 6, 30), SleepMode.cutoff(wake(8 * 3600, 6 * 3600 + 30 * 60), at(16, 1, 0)));
    }
    @Test public void cutoffFallbackAndCap() {
        long now = at(15, 22, 0);
        assertEquals(now + SleepMode.FALLBACK_DURATION, SleepMode.cutoff(null, now));
        assertEquals(now + SleepMode.FALLBACK_DURATION, SleepMode.cutoff(wake(7 * 3600).withEnabled(false), now));
        assertEquals(now + SleepMode.FALLBACK_DURATION, SleepMode.cutoff(wake(-1, 86400), now));
        assertEquals(now + SleepMode.MAX_DURATION, SleepMode.cutoff(wake(20 * 3600), now));
        // An imminent wake time wins, even if it is before the grace period expires.
        assertEquals(at(16, 7, 0), SleepMode.cutoff(wake(7 * 3600), at(16, 6, 55)));
    }
    private void session(long start, long end, boolean consent, boolean blocking) {
        SleepMode.prefs(app).edit().putLong("start", start).putLong("end", end).putInt("boot", 7)
                .putLong("elapsed_end", android.os.SystemClock.elapsedRealtime() + 3600000)
                .putBoolean("consent", consent).putBoolean("blocking", blocking).commit();
    }
    @Test public void graceConsentExpiryAndBootAreFailOpen() {
        long now = System.currentTimeMillis();
        session(now, now + 3600000, true, true);
        assertTrue(SleepMode.active(app)); assertFalse(SleepMode.blocking(app));
        session(now - SleepMode.GRACE - 1000, now + 3600000, true, true);
        assertTrue(SleepMode.blocking(app));
        SleepMode.prefs(app).edit().putBoolean("consent", false).commit();
        assertFalse(SleepMode.blocking(app));
        session(now - SleepMode.GRACE - 1000, now + 3600000, true, false);
        assertFalse(SleepMode.blocking(app));
        session(now - 3600000, now - 1, true, true);
        assertFalse(SleepMode.active(app));
        session(now + 10000, now + 3600000, true, true);
        assertFalse(SleepMode.active(app));
        session(now - 1000, now + 3600000, true, true);
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, 8);
        assertFalse(SleepMode.active(app));
    }
    @Test public void elapsedDeadlineCannotBeExtendedByClockChanges() {
        long now = System.currentTimeMillis();
        session(now - 1000, now + 3600000, true, true);
        SleepMode.prefs(app).edit().putLong("elapsed_end", android.os.SystemClock.elapsedRealtime()).commit();
        assertFalse(SleepMode.active(app));
        assertEquals(0, SleepMode.prefs(app).getLong("start", 0));
    }
    @Test public void acknowledgmentIsNotDoneOrPendingAndDoesNotExtendOnRepeat() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        ReminderRecord.begin(a, "other", "喝水", System.currentTimeMillis());
        SleepMode.finishAcknowledgment(a, "睡眠");
        assertTrue(a.isFinishing());
        assertEquals("other", ReminderRecord.pending(a).optString("id"));
        assertEquals(1, ReminderRecord.all(a).size());
        assertEquals(ReminderRecord.KIND_BEDTIME, ReminderRecord.all(a).get(0).kind);
        assertFalse(SleepMode.prefs(a).getBoolean("blocking", true));
        long end = SleepMode.endAt(a);
        SleepMode.finishAcknowledgment(a, "睡眠");
        assertEquals(end, SleepMode.endAt(a));
        assertEquals(1, ReminderRecord.all(a).size());
    }
    @Test public void configuredRoutineWakeIsUsedNotBodyLookup() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        ReminderSettings.saveRoutineRules(a, Arrays.asList(wake(3 * 3600)));
        long before = System.currentTimeMillis();
        SleepMode.finishAcknowledgment(a, "睡眠");
        long start = SleepMode.prefs(a).getLong("start", 0);
        assertTrue(start >= before);
        assertEquals(SleepMode.cutoff(wake(3 * 3600), start), SleepMode.endAt(a));
    }
    @Test public void sleepSnoozeDoesNotPostDuringAcknowledgedSession() {
        long now = System.currentTimeMillis();
        session(now, now + 3600000, true, true);
        new ReminderReceiver().onReceive(app, new Intent(app, ReminderReceiver.class)
                .putExtra("rule_id", ReminderSettings.ROUTINE_SLEEP_ID).putExtra("snooze", true));
        assertTrue(SleepMode.active(app));
        assertEquals(0, org.robolectric.Shadows.shadowOf((android.app.NotificationManager)
                app.getSystemService(Context.NOTIFICATION_SERVICE)).getAllNotifications().size());
    }
}
