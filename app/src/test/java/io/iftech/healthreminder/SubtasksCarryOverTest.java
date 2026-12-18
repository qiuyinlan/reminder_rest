package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class SubtasksCarryOverTest {
    private static final long DAY = 24 * 60 * 60 * 1000L;
    private Context app;
    private long today;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        for (String name : new String[]{"reminder_settings", "health_records", "single_reminders",
                "reminder_schedule", "habit_settings", "task_notes"}) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
        today = ReminderRecord.dayStart(System.currentTimeMillis());
    }

    @Test public void overdueOnceTaskKeepsPartialProgressWithoutMovingOriginalDate() {
        ReminderSettings.Rule parent = task(101, today - 3 * DAY, 0);
        Subtasks.add(app, parent.id, "第一步", 0);
        Subtasks.add(app, parent.id, "第二步", 1);
        record("old", parent.id, "第一步", today - 2 * DAY + 1000);

        assertTrue(Tasks.forDay(app, today).stream().anyMatch(rule -> rule.id == parent.id));
        assertEquals(parent.onceAt, ReminderSettings.ruleById(app, parent.id).onceAt);
        assertTrue(Subtasks.doneToday(app, parent.id, "第一步", today));
        assertFalse(Subtasks.doneToday(app, parent.id, "第二步", today));
        assertEquals(1, Subtasks.count(app, parent.id, today));
        assertFalse(Subtasks.allCompleted(app, parent.id, today));
        assertEquals(0L, Subtasks.completedAt(app, parent.id, "第一步", today));
        assertEquals(today - 2 * DAY + 1000,
                Subtasks.completedAt(app, parent.id, "第一步", today - 2 * DAY));
        assertEquals(1, ReminderRecord.all(app).size());
    }

    @Test public void manuallyRescheduledOnceTaskKeepsRecordsBeforeNewOnceAt() {
        ReminderSettings.Rule parent = task(101, today - DAY, 0);
        Subtasks.add(app, parent.id, "第一步", 0);
        record("old", parent.id, "第一步", today - DAY + 1000);
        ReminderSettings.upsertRule(app, parent.withSchedule(true,
                Collections.singletonList(9 * 3600), 0, today + 9 * 3600_000L));

        assertTrue(Subtasks.doneToday(app, parent.id, "第一步", today));
        assertEquals(1, Subtasks.count(app, parent.id, today));
        assertTrue(Subtasks.allCompleted(app, parent.id, today));
        Subtasks.toggle(app, parent.id, "第一步", true, today);
        assertFalse(Subtasks.doneToday(app, parent.id, "第一步", today));
        assertEquals(0, ReminderRecord.all(app).size());
    }

    @Test public void futureCompletionDoesNotChangeEarlierDays() {
        ReminderSettings.Rule parent = task(101, today - DAY, 0);
        Subtasks.add(app, parent.id, "第一步", 0);
        record("future", parent.id, "第一步", today + DAY);

        assertFalse(Subtasks.doneToday(app, parent.id, "第一步", today));
        assertEquals(0, Subtasks.count(app, parent.id, today));
        assertFalse(Subtasks.allCompleted(app, parent.id, today));
        assertEquals(0L, Subtasks.completedAt(app, parent.id, "第一步", today));
        assertTrue(Subtasks.doneToday(app, parent.id, "第一步", today + DAY));
        record("today", parent.id, "第一步", today);
        assertTrue(Subtasks.doneToday(app, parent.id, "第一步", today));
        assertFalse(Subtasks.doneToday(app, parent.id, "第一步", today - DAY));
    }

    @Test public void undoRemovesAllInheritedMatchesButPreservesUnrelatedAndFutureRecords() {
        ReminderSettings.Rule parent = task(101, today - 3 * DAY, 0);
        Subtasks.add(app, parent.id, "第一步", 0);
        record("old1", parent.id, "第一步", today - 2 * DAY);
        record("old2", parent.id, "第一步", today - DAY);
        record("today", parent.id, "第一步", today);
        record("future", parent.id, "第一步", today + DAY);
        record("other-parent", 102, "第一步", today - DAY);
        record("other-subtask", parent.id, "第二步", today - DAY);
        finish("other-module", "p101:第一步", ReminderRecord.KIND_DONE,
                ReminderSettings.MODULE_TASK, today - DAY);
        finish("other-kind", "p101:第一步", ReminderRecord.KIND_MISSED,
                ReminderSettings.MODULE_SUBTASK, today - DAY);

        Subtasks.toggle(app, parent.id, "第一步", true, today);

        assertFalse(Subtasks.doneToday(app, parent.id, "第一步", today));
        assertFalse(Subtasks.doneToday(app, parent.id, "第一步", today - DAY));
        assertEquals(5, ReminderRecord.all(app).size());
        for (String id : new String[]{"future", "other-parent", "other-subtask", "other-module", "other-kind"}) {
            assertTrue(ReminderRecord.all(app).stream().anyMatch(record -> id.equals(record.id)));
        }
    }

    @Test public void dailyAndWeeklyTasksRemainDayIsolated() {
        for (int mask : new int[]{0, 127}) {
            ReminderSettings.Rule parent = task(101 + mask, 0, mask);
            Subtasks.add(app, parent.id, "第一步", 0);
            record("old-" + mask, parent.id, "第一步", today - DAY + 1000);
            assertFalse(Subtasks.doneToday(app, parent.id, "第一步", today));
            assertEquals(0, Subtasks.count(app, parent.id, today));
            assertFalse(Subtasks.allCompleted(app, parent.id, today));
            record("today-" + mask, parent.id, "第一步", today + 1000);
            assertTrue(Subtasks.allCompleted(app, parent.id, today));
            Subtasks.toggle(app, parent.id, "第一步", true, today);
            assertFalse(Subtasks.doneToday(app, parent.id, "第一步", today));
            assertTrue(Subtasks.doneToday(app, parent.id, "第一步", today - DAY));
        }
    }

    @Test public void nonTaskAndMissingParentsDoNotInheritProgress() {
        ReminderSettings.Rule parent = task(101, today - DAY, 0)
                .withModule(ReminderSettings.MODULE_BOARD);
        ReminderSettings.upsertRule(app, parent);
        Subtasks.add(app, parent.id, "第一步", 0);
        record("board", parent.id, "第一步", today - DAY + 1000);
        record("missing", 999, "第一步", today - DAY + 1000);
        assertFalse(Subtasks.doneToday(app, parent.id, "第一步", today));
        assertFalse(Subtasks.doneToday(app, 999, "第一步", today));
        assertFalse(Subtasks.allCompleted(app, 999, today));
    }

    @Test public void finishingRemainingStepCompletesParentOnceAndUndoInheritedStepRevertsIt() {
        ReminderSettings.Rule parent = task(101, today - DAY, 0);
        Subtasks.add(app, parent.id, "第一步", 0);
        Subtasks.add(app, parent.id, "第二步", 1);
        record("old", parent.id, "第一步", today - DAY + 1000);

        Subtasks.toggle(app, parent.id, "第二步", false, today);
        assertTrue(Subtasks.allCompleted(app, parent.id, today));
        assertEquals(2, Subtasks.count(app, parent.id, today));
        assertTrue(ReminderRecord.completedOn(app, ReminderSettings.MODULE_TASK, parent.title, today));
        assertEquals(1, ReminderSettings.completedToday(app, parent.id));
        assertTrue(ReminderSettings.completedAt(app, parent.id, today) > 0);
        // 重复写入子任务也不能重复增加父任务完成计数。
        Subtasks.toggle(app, parent.id, "第二步", false, today);
        assertEquals(1, ReminderSettings.completedToday(app, parent.id));
        assertEquals(1L, ReminderRecord.all(app).stream()
                .filter(record -> ReminderSettings.MODULE_TASK.equals(record.module)).count());

        Subtasks.toggle(app, parent.id, "第一步", true, today);
        assertFalse(Subtasks.allCompleted(app, parent.id, today));
        assertFalse(ReminderRecord.completedOn(app, ReminderSettings.MODULE_TASK, parent.title, today));
        assertEquals(0, ReminderSettings.completedToday(app, parent.id));
        assertEquals(0L, ReminderSettings.completedAt(app, parent.id, today));
        assertTrue(Subtasks.doneToday(app, parent.id, "第二步", today));
    }

    @Test public void batchCompletionSkipsInheritedStepAndBatchRevertRemovesItWithoutSyncingParent() {
        ReminderSettings.Rule parent = task(101, today - DAY, 0);
        Subtasks.add(app, parent.id, "第一步", 0);
        Subtasks.add(app, parent.id, "第二步", 1);
        record("old", parent.id, "第一步", today - DAY + 1000);

        Subtasks.completeAll(app, parent.id, today);
        assertTrue(Subtasks.allCompleted(app, parent.id, today));
        assertEquals(2, ReminderRecord.all(app).size());
        assertEquals(0L, Subtasks.completedAt(app, parent.id, "第一步", today));
        assertFalse(ReminderRecord.completedOn(app, ReminderSettings.MODULE_TASK, parent.title, today));
        assertEquals(0, ReminderSettings.completedToday(app, parent.id));
        Subtasks.revertAll(app, parent.id, today);
        assertEquals(0, Subtasks.count(app, parent.id, today));
        assertEquals(0, ReminderRecord.all(app).size());
    }

    @Test public void dailyDeletionApiAndTimelineStillUseOnlyRequestedDay() {
        ReminderSettings.Rule parent = task(101, today - DAY, 0);
        record("old", parent.id, "第一步", today - DAY + 1000);
        record("late", parent.id, "第一步", today + 2000);
        record("early", parent.id, "第一步", today + 1000);
        record("future", parent.id, "第一步", today + DAY);
        assertEquals(today + 2000, Subtasks.completedAt(app, parent.id, "第一步", today));

        ReminderRecord.deleteCompletion(app, ReminderSettings.MODULE_SUBTASK, "p101:第一步", today);

        assertEquals(2, ReminderRecord.all(app).size());
        assertEquals(0L, Subtasks.completedAt(app, parent.id, "第一步", today));
        assertTrue(Subtasks.doneToday(app, parent.id, "第一步", today));
        assertEquals(today - DAY + 1000,
                Subtasks.completedAt(app, parent.id, "第一步", today - DAY));
        assertEquals(today + DAY, Subtasks.completedAt(app, parent.id, "第一步", today + DAY));
    }

    private ReminderSettings.Rule task(int id, long onceAt, int daysMask) {
        ReminderSettings.Rule rule = ReminderSettings.Rule.withIntervalSeconds(
                id, "任务" + id, 10 * 60, 10 * 60, 24 * 3600, 1, true, false)
                .withModule(ReminderSettings.MODULE_TASK)
                .withSchedule(true, Collections.singletonList(10 * 3600), daysMask, onceAt);
        ReminderSettings.upsertRule(app, rule);
        return rule;
    }

    private void record(String id, int parentId, String title, long at) {
        finish(id, "p" + parentId + ":" + title, ReminderRecord.KIND_DONE,
                ReminderSettings.MODULE_SUBTASK, at);
    }

    private void finish(String id, String action, String kind, String module, long at) {
        ReminderRecord.finish(app, id, action, kind, at, at, "测试", module);
    }
}
