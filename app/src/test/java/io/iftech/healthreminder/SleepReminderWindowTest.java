package io.iftech.healthreminder;

import static org.junit.Assert.*;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import java.util.Arrays;
import java.util.Calendar;
import java.util.TimeZone;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class SleepReminderWindowTest {
    private TimeZone original;
    private Context app;
    @Before public void setup() {
        original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        app = RuntimeEnvironment.getApplication();
        ReminderSettings.prefs(app).edit().clear().putBoolean(ReminderSettings.KEY_ENABLED, true).commit();
        SleepMode.prefs(app).edit().clear().commit();
    }
    @After public void restore() { TimeZone.setDefault(original); }
    private long at(int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(); c.clear();
        c.set(2026, Calendar.DECEMBER, day, hour, minute);
        return c.getTimeInMillis();
    }
    private ReminderSettings.Rule sleep(int hour, int minute) {
        return ReminderSettings.Rule.withSpecificTimes(ReminderSettings.ROUTINE_SLEEP_ID,
                "改名也按 ID 判断", 0, 0, 86400,
                Arrays.asList(hour * 3600 + minute * 60), 1, false, true);
    }
    @Test public void eveningThroughNextMorningIsHalfOpen() {
        ReminderSettings.Rule rule = sleep(22, 0);
        assertEquals(0, SleepReminderWindow.endAt(rule, 420, at(15, 21, 59)));
        assertEquals(at(16, 7, 0), SleepReminderWindow.endAt(rule, 420, at(15, 22, 0)));
        assertEquals(at(16, 7, 0), SleepReminderWindow.endAt(rule, 420, at(16, 0, 0)));
        assertEquals(at(16, 7, 0), SleepReminderWindow.endAt(rule, 420, at(16, 6, 59)));
        assertEquals(0, SleepReminderWindow.endAt(rule, 420, at(16, 7, 0)));
        assertEquals(0, SleepReminderWindow.endAt(rule, 420, at(16, 12, 0)));
        assertEquals(at(17, 7, 0), SleepReminderWindow.endAt(rule, 420, at(16, 22, 0)));
    }
    @Test public void earlyMorningStartEndsSameMorningNotTomorrow() {
        ReminderSettings.Rule rule = sleep(1, 0);
        assertEquals(0, SleepReminderWindow.endAt(rule, 420, at(16, 0, 59)));
        assertEquals(at(16, 7, 0), SleepReminderWindow.endAt(rule, 420, at(16, 1, 0)));
        assertEquals(0, SleepReminderWindow.endAt(rule, 420, at(16, 7, 0)));
        assertEquals(0, SleepReminderWindow.endAt(rule, 420, at(16, 23, 0)));
        assertEquals(at(16, 7, 0), SleepReminderWindow.endAt(sleep(0, 0), 420, at(16, 0, 0)));
    }
    @Test public void equalTimesDisabledAndMidnightEndAreSafe() {
        assertEquals(0, SleepReminderWindow.endAt(sleep(7, 0), 420, at(16, 7, 0)));
        assertEquals(0, SleepReminderWindow.endAt(sleep(22, 0).withEnabled(false), 420, at(15, 23, 0)));
        assertEquals(at(16, 0, 0), SleepReminderWindow.endAt(sleep(22, 0), 0, at(15, 23, 0)));
        assertEquals(0, SleepReminderWindow.endAt(sleep(22, 0), 0, at(16, 0, 0)));
    }
    @Test public void weekdayBelongsToStartDateAndOnceDoesNotRepeat() {
        // 2026-12-15 is Tuesday; its sleep window continues into Wednesday morning.
        ReminderSettings.Rule weekly = sleep(22, 0).withSchedule(true, Arrays.asList(22 * 3600), 2, 0);
        assertEquals(at(16, 7, 0), SleepReminderWindow.endAt(weekly, 420, at(16, 7, 0) - 1));
        assertEquals(0, SleepReminderWindow.endAt(weekly, 420, at(16, 22, 0)));
        ReminderSettings.Rule once = sleep(22, 0).withSchedule(true, Arrays.asList(22 * 3600), 0, at(15, 22, 0));
        assertEquals(at(16, 7, 0), SleepReminderWindow.endAt(once, 420, at(15, 22, 0)));
        assertEquals(0, SleepReminderWindow.endAt(once, 420, at(16, 22, 0)));
    }
    @Test public void endSettingPersistsSeparatelyFromRoutineStart() {
        assertEquals(420, SleepReminderWindow.endMinute(app));
        SleepReminderWindow.saveEndMinute(app, 390);
        ReminderSettings.saveRoutineRules(app, Arrays.asList(sleep(1, 0)));
        assertEquals(390, SleepReminderWindow.endMinute(app));
        assertEquals(390, ReminderSettings.prefs(app).getInt("sleep_reminder_end_minute", -1));
    }
    @Test public void allReminderEntrancesRejectClosedWindow() {
        // Equal start/end is deliberately closed regardless of the test clock.
        ReminderSettings.saveRoutineRules(app, Arrays.asList(sleep(7, 0)));
        SleepReminderWindow.saveEndMinute(app, 420);
        assertTrue(SleepReminderWindow.suppress(app));
        assertTrue(ReminderOverlayWindow.show(app, "睡眠", ReminderSettings.ROUTINE_SLEEP_ID));
        ReminderReceiver.post(app, "睡眠", ReminderSettings.ROUTINE_SLEEP_ID);
        new ReminderReceiver().onReceive(app, new Intent(app, ReminderReceiver.class)
                .putExtra("rule_id", ReminderSettings.ROUTINE_SLEEP_ID).putExtra("snooze", true));
        Activity a = Robolectric.buildActivity(ReminderActivity.class, new Intent(app, ReminderActivity.class)
                .putExtra("rule_id", ReminderSettings.ROUTINE_SLEEP_ID)).setup().get();
        assertTrue(a.isFinishing());
        assertEquals(0, org.robolectric.Shadows.shadowOf((android.app.NotificationManager)
                app.getSystemService(Context.NOTIFICATION_SERVICE)).getAllNotifications().size());
    }
}
