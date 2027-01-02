package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

/** 微习惯「待解锁」锁：首页隐藏、必做全完成后当天挑一个、次日自动回到锁里。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class HabitLockTest {
    private Application app;
    private long dayStart;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        for (String name : new String[]{"habit_settings", "reminder_settings", "daily_quest",
                "home_pick", "health_records", "task_notes", "game_settings",
                "box_store", "focus_state"}) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
        dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
    }

    @Test public void lockedHabitIsHiddenFromHomeDrawsAndTodayTotals() {
        Habits.Habit required = Habits.add(app, "八段锦");
        Habits.Habit locked = Habits.add(app, "早起冥想");
        Habits.setLocked(app, locked.id, true);

        assertEquals("锁定的习惯不计入今日总数", 1, DailyQuest.todayTotal(app));
        assertEquals(1, Habits.todayAvailable(app).size());
        assertTrue(Habits.isLocked(app, locked.id));

        List<DrawnItem> draws = HomeDraws.draw(app);
        assertEquals(required.id, draws.get(0).getId());
        assertNull("锁里的习惯不占首页槽位", draws.get(1));
        assertNull(draws.get(2));
        assertFalse(Habits.canUnlockToday(app, dayStart));
    }

    @Test public void unlockOnlyAfterRequiredDoneAndOnlyForToday() {
        Habits.Habit required = Habits.add(app, "八段锦");
        Habits.Habit locked = Habits.add(app, "早起冥想");
        Habits.setLocked(app, locked.id, true);

        assertFalse("必做未完成不能解锁", Habits.unlockForToday(app, locked.id));
        assertFalse(Habits.isUnlockedToday(app, locked.id));

        Habits.toggleCompletion(app, required.id, dayStart, true);
        assertTrue(Habits.canUnlockToday(app, dayStart));
        assertTrue(Habits.unlockForToday(app, locked.id));
        assertTrue(Habits.isUnlockedToday(app, locked.id));
        assertEquals("解锁后计入今日总数", 2, DailyQuest.todayTotal(app));
        assertEquals(1, DailyQuest.todayCompleted(app));
        assertFalse(DailyQuest.allTodayDone(app));

        // 首页会抽到新开放的习惯
        boolean found = false;
        for (DrawnItem item : HomeDraws.draw(app)) {
            if (item != null && item.getKind() == 0 && item.getId() == locked.id) found = true;
        }
        assertTrue("开放后才可能被首页抽到", found);

        Habits.toggleCompletion(app, locked.id, dayStart, true);
        assertTrue("新解锁的习惯完成后才算全清", DailyQuest.allTodayDone(app));

        // 模拟跨天：解锁记录自动失效，习惯回到锁里
        app.getSharedPreferences("habit_settings", Context.MODE_PRIVATE).edit()
                .putString("habit_unlocks_v1", "{\"day\":\"19700101\",\"ids\":[" + locked.id + "]}")
                .commit();
        assertFalse("次日解锁自动失效", Habits.isUnlockedToday(app, locked.id));
        assertFalse(Habits.isAvailableToday(app, locked));
        assertTrue("次日回到锁里，必做完成后可重新挑", Habits.canUnlockToday(app, dayStart));
        assertTrue(Habits.isLocked(app, locked.id));
        assertEquals(1, DailyQuest.todayTotal(app));
    }

    @Test public void relockAndDeleteClearTodaysUnlock() {
        Habits.Habit required = Habits.add(app, "八段锦");
        Habits.Habit locked = Habits.add(app, "早起冥想");
        Habits.setLocked(app, locked.id, true);
        Habits.toggleCompletion(app, required.id, dayStart, true);

        assertTrue(Habits.unlockForToday(app, locked.id));
        assertEquals(1, Habits.unlockedCountToday(app));
        Habits.relockToday(app, locked.id);
        assertFalse(Habits.isUnlockedToday(app, locked.id));
        assertEquals(0, Habits.unlockedCountToday(app));

        assertTrue(Habits.unlockForToday(app, locked.id));
        Habits.setLocked(app, locked.id, false);
        assertFalse(Habits.isUnlockedToday(app, locked.id));
        assertFalse(Habits.isLocked(app, locked.id));
        assertEquals(2, DailyQuest.todayTotal(app));

        Habits.setLocked(app, locked.id, true);
        Habits.toggleCompletion(app, required.id, dayStart, true);
        assertTrue(Habits.unlockForToday(app, locked.id));
        Habits.delete(app, locked.id);
        assertEquals(0, Habits.unlockedCountToday(app));
        assertNotNull("删除锁定习惯不影响其他习惯",
                Habits.all(app).get(0));
    }

    @Test public void onlyOneUnlockPerDay() {
        Habits.Habit required = Habits.add(app, "八段锦");
        Habits.Habit a = Habits.add(app, "冥想");
        Habits.Habit b = Habits.add(app, "拉伸");
        Habits.setLocked(app, a.id, true);
        Habits.setLocked(app, b.id, true);
        Habits.toggleCompletion(app, required.id, dayStart, true);

        assertTrue(Habits.unlockForToday(app, a.id));
        assertFalse("当天名额已用完", Habits.unlockForToday(app, b.id));
        assertEquals(1, Habits.unlockedCountToday(app));
    }
}
