package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** 微习惯事项型 / 次数型：目标次数、达标判定、超出目标是否继续打卡。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class HabitCountTest {
    private Application app;
    private long dayStart;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("habit_settings", Context.MODE_PRIVATE).edit().clear().commit();
        dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
    }

    @Test public void itemHabitKeepsSingleToggle() {
        Habits.Habit habit = Habits.add(app, "八段锦");
        assertEquals(Habits.TYPE_ITEM, habit.type);
        assertFalse(Habits.isCompletedToday(app, habit.id, dayStart));

        Habits.toggleCompletion(app, habit.id, dayStart, true);
        assertTrue(Habits.isCompletedToday(app, habit.id, dayStart));
        assertEquals(1, Habits.countToday(app, habit.id, dayStart));

        Habits.toggleCompletion(app, habit.id, dayStart, false);
        assertFalse(Habits.isCompletedToday(app, habit.id, dayStart));
        assertEquals(0, Habits.countToday(app, habit.id, dayStart));
    }

    @Test public void countHabitTracksTargetAndStopsAtTargetByDefault() {
        Habits.Habit habit = Habits.add(app, "喝水");
        habit.type = Habits.TYPE_COUNT;
        habit.targetCount = 3;
        habit.allowOverTarget = false;
        Habits.update(app, habit);

        assertEquals(1, Habits.checkIn(app, habit.id, dayStart, 1));
        assertFalse(Habits.isCompletedToday(app, habit.id, dayStart));
        assertEquals(2, Habits.checkIn(app, habit.id, dayStart, 1));
        assertFalse(Habits.isCompletedToday(app, habit.id, dayStart));
        assertEquals(3, Habits.checkIn(app, habit.id, dayStart, 1));
        assertTrue(Habits.isCompletedToday(app, habit.id, dayStart));
        assertTrue(Habits.completedAt(app, habit.id, dayStart) > 0);
        assertEquals("达标后默认不再继续加次数", 3, Habits.checkIn(app, habit.id, dayStart, 1));

        assertEquals(2, Habits.checkIn(app, habit.id, dayStart, -1));
        assertFalse(Habits.isCompletedToday(app, habit.id, dayStart));
        assertEquals(0L, Habits.completedAt(app, habit.id, dayStart));
    }

    @Test public void countHabitCanContinueBeyondTargetWhenAllowed() {
        Habits.Habit habit = Habits.add(app, "拉伸");
        habit.type = Habits.TYPE_COUNT;
        habit.targetCount = 2;
        habit.allowOverTarget = true;
        Habits.update(app, habit);

        assertEquals(2, Habits.checkIn(app, habit.id, dayStart, 2));
        assertTrue(Habits.isCompletedToday(app, habit.id, dayStart));
        assertEquals(3, Habits.checkIn(app, habit.id, dayStart, 1));
        assertTrue(Habits.isCompletedToday(app, habit.id, dayStart));
        assertEquals(3, Habits.countToday(app, habit.id, dayStart));
        assertEquals("手动撤销一次后仍达标", 2, Habits.checkIn(app, habit.id, dayStart, -1));
        assertTrue(Habits.isCompletedToday(app, habit.id, dayStart));
    }

    @Test public void countSettingsSurviveReloadAndDeleteClearsCounts() {
        Habits.Habit habit = Habits.add(app, "护眼");
        habit.type = Habits.TYPE_COUNT;
        habit.targetCount = 5;
        habit.allowOverTarget = true;
        Habits.update(app, habit);
        Habits.checkIn(app, habit.id, dayStart, 6);

        Habits.Habit reloaded = Habits.all(app).get(0);
        assertEquals(Habits.TYPE_COUNT, reloaded.type);
        assertEquals(5, reloaded.targetCount);
        assertTrue(reloaded.allowOverTarget);
        assertEquals(6, Habits.countToday(app, habit.id, dayStart));
        assertTrue(Habits.isCompletedToday(app, habit.id, dayStart));

        Habits.delete(app, habit.id);
        assertTrue(Habits.all(app).isEmpty());
    }
}
