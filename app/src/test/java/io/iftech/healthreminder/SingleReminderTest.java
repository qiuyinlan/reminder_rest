package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class SingleReminderTest {
    private Context app;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        for (String name : new String[]{"reminder_settings", "single_reminders",
                "reminder_schedule", "habit_settings", "health_records"}) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    private ReminderSettings.Rule bodyRule() {
        ReminderSettings.Rule rule = ReminderSettings.Rule.withIntervalSeconds(
                11, "喝水", 9 * 60, 18 * 60, 3600, 3, false, true);
        ReminderSettings.upsertRule(app, rule);
        return rule;
    }

    @Test public void bodySingleReminderOverridesOnlyWhenEnabled() {
        ReminderSettings.Rule base = bodyRule();
        assertFalse(SingleReminder.bodyEnabled(app, base.id));
        ReminderSettings.Rule unchanged = SingleReminder.effective(app, base);
        assertFalse(unchanged.specificTimeMode);
        assertEquals(9 * 60, unchanged.start);

        SingleReminder.Spec spec = SingleReminder.defaults();
        spec.timePointsSeconds.clear();
        spec.timePointsSeconds.add(15 * 3600);
        spec.timePointsSeconds.add(10 * 3600);
        SingleReminder.saveBody(app, base.id, spec);
        assertTrue(SingleReminder.bodyEnabled(app, base.id));

        ReminderSettings.Rule effective = SingleReminder.effective(app, base);
        assertEquals(base.id, effective.id);
        assertTrue(effective.specificTimeMode);
        assertEquals(Arrays.asList(10 * 3600, 15 * 3600), effective.timePointsSeconds);
        assertEquals(3, effective.dailyTarget);
        assertTrue(effective.enabled);

        spec.enabled = false;
        SingleReminder.saveBody(app, base.id, spec);
        assertFalse(SingleReminder.bodyEnabled(app, base.id));
        ReminderSettings.Rule restored = SingleReminder.effective(app, base);
        assertFalse(restored.specificTimeMode);
        assertEquals(3600, restored.intervalSeconds);
        assertEquals(9 * 60, restored.start);
    }

    @Test public void habitSingleReminderIsOnePersistentRule() {
        Habits.Habit habit = Habits.add(app, "八段锦");
        assertNull(SingleReminder.habitRule(app, habit.id));
        assertTrue(SingleReminder.homeEntries(app).isEmpty());

        SingleReminder.Spec spec = SingleReminder.defaults();
        spec.timePointsSeconds.clear();
        spec.timePointsSeconds.add(7 * 3600);
        SingleReminder.saveHabit(app, habit, spec);
        ReminderSettings.Rule rule = SingleReminder.habitRule(app, habit.id);
        assertNotNull(rule);
        assertEquals(SingleReminder.habitRuleId(habit.id), rule.id);
        assertTrue(rule.isHabitModule());
        assertTrue(rule.enabled);
        assertTrue(rule.specificTimeMode);
        assertEquals(Arrays.asList(7 * 3600), rule.timePointsSeconds);
        assertEquals(habit.frequencyMask, rule.daysMask);
        assertEquals(1, SingleReminder.homeEntries(app).size());
        assertTrue("普通规则 id 不能跳进微习惯保留区间",
                ReminderSettings.nextRuleId(app) < SingleReminder.HABIT_RULE_BASE);

        SingleReminder.saveHabit(app, habit, spec);
        int count = 0;
        for (ReminderSettings.Rule candidate : ReminderSettings.rules(app)) {
            if (candidate.isHabitModule()) count++;
        }
        assertEquals(1, count);

        habit.title = "站桩";
        Habits.update(app, habit);
        assertEquals("站桩", SingleReminder.habitRule(app, habit.id).title);

        spec.enabled = false;
        SingleReminder.saveHabit(app, habit, spec);
        assertFalse(SingleReminder.habitEnabled(app, habit.id));
        assertTrue(SingleReminder.homeEntries(app).isEmpty());

        SingleReminder.removeHabit(app, habit.id);
        assertNull(SingleReminder.habitRule(app, habit.id));
    }

    @Test public void habitCompletionIsDerivedFromHabitAndClearedOnUndo() {
        Habits.Habit habit = Habits.add(app, "拉伸");
        SingleReminder.saveHabit(app, habit, SingleReminder.defaults());
        ReminderSettings.Rule rule = SingleReminder.habitRule(app, habit.id);
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        assertFalse(SingleReminder.isDoneToday(app, rule));
        Habits.toggleCompletion(app, habit.id, dayStart, true);
        assertTrue(SingleReminder.isDoneToday(app, rule));
        Habits.toggleCompletion(app, habit.id, dayStart, false);
        assertFalse(SingleReminder.isDoneToday(app, rule));
    }

    @Test public void bodyCompletionAndDeletionCleanOwnedReminder() {
        ReminderSettings.Rule base = bodyRule();
        SingleReminder.Spec spec = SingleReminder.defaults();
        SingleReminder.saveBody(app, base.id, spec);
        assertTrue(SingleReminder.isDoneToday(app, SingleReminder.effective(app, base)) == false);
        ReminderSettings.markCompleted(app, base.id, 3);
        ReminderSettings.markCompleted(app, base.id, 3);
        ReminderSettings.markCompleted(app, base.id, 3);
        assertTrue(SingleReminder.isDoneToday(app, SingleReminder.effective(app, base)));
        ReminderSettings.unmarkCompleted(app, base.id);
        assertFalse(SingleReminder.isDoneToday(app, SingleReminder.effective(app, base)));

        ReminderSettings.deleteRule(app, base.id);
        assertNull(ReminderSettings.ruleById(app, base.id));
        assertFalse(SingleReminder.bodyEnabled(app, base.id));
    }

    @Test public void habitDeletionRemovesOwnedReminder() {
        Habits.Habit habit = Habits.add(app, "早睡");
        SingleReminder.saveHabit(app, habit, SingleReminder.defaults());
        assertNotNull(SingleReminder.habitRule(app, habit.id));
        Habits.delete(app, habit.id);
        assertNull(SingleReminder.habitRule(app, habit.id));
        assertTrue(SingleReminder.homeEntries(app).isEmpty());
    }

    @Test public void intervalMinutesMustBePositiveAndBounded() {
        assertEquals(60, SingleReminder.intervalSecondsFromMinutes("1"));
        assertEquals(86400, SingleReminder.intervalSecondsFromMinutes("1440"));
        assertEquals(-1, SingleReminder.intervalSecondsFromMinutes("0"));
        assertEquals(-1, SingleReminder.intervalSecondsFromMinutes("-5"));
        assertEquals(-1, SingleReminder.intervalSecondsFromMinutes(""));
        assertEquals(-1, SingleReminder.intervalSecondsFromMinutes("abc"));
        assertEquals(-1, SingleReminder.intervalSecondsFromMinutes("1441"));
    }

    @Test public void enablingRoutineTurnsOnMasterSwitch() {
        assertFalse(ReminderSettings.enabled(app));
        ReminderSettings.Rule sleep = null;
        for (ReminderSettings.Rule rule : ReminderSettings.routineRules(app)) {
            if (rule.id == ReminderSettings.ROUTINE_SLEEP_ID) sleep = rule;
        }
        assertNotNull(sleep);
        assertTrue(sleep.enabled);

        // 先把睡眠暂停，模拟用户先关后开
        ArrayList<ReminderSettings.Rule> rules =
                new ArrayList<>(ReminderSettings.routineRules(app));
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).id == ReminderSettings.ROUTINE_SLEEP_ID) {
                rules.set(i, rules.get(i).withEnabled(false));
            }
        }
        ReminderSettings.saveRoutineRules(app, rules);
        ReminderSettings.Rule paused = null;
        for (ReminderSettings.Rule rule : ReminderSettings.routineRules(app)) {
            if (rule.id == ReminderSettings.ROUTINE_SLEEP_ID) paused = rule;
        }
        assertNotNull(paused);
        assertFalse(paused.enabled);
        assertFalse(ReminderSettings.active(app, paused));

        // 重新启用：规则开回来，总开关仍关闭时应被自动打开，首页不再显示已暂停
        rules = new ArrayList<>(ReminderSettings.routineRules(app));
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).id == ReminderSettings.ROUTINE_SLEEP_ID) {
                rules.set(i, rules.get(i).withEnabled(true));
            }
        }
        ReminderSettings.saveRoutineRules(app, rules);
        assertTrue(ReminderSettings.ensureMasterEnabled(app));
        assertTrue(ReminderSettings.enabled(app));
        ReminderSettings.Rule reenabled = null;
        for (ReminderSettings.Rule rule : ReminderSettings.routineRules(app)) {
            if (rule.id == ReminderSettings.ROUTINE_SLEEP_ID) reenabled = rule;
        }
        assertNotNull(reenabled);
        assertTrue(reenabled.enabled);
        assertTrue(ReminderSettings.active(app, reenabled));

        // 总开关已开时再启用别的提醒，不重复动作
        assertFalse(ReminderSettings.ensureMasterEnabled(app));
    }
}
