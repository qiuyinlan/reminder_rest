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

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class FocusSubtaskProgressTest {
    private Application app;
    private long dayStart;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        for (String name : new String[]{"reminder_settings", "task_progress",
                "health_records", "focus_bubble"}) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
        dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
    }

    @Test public void subtaskOnlyInProgressShowsStandaloneUntilParentAlsoDoes() {
        ReminderSettings.Rule task = task(1101, "父任务");
        ReminderSettings.Rule sub = Subtasks.add(app, task.id, "第一步", 0);
        assertEquals(task.id, Subtasks.parentIdOf(sub));

        TaskProgress.set(app, sub.id, dayStart, true);
        assertTrue(FocusBubbleService.inProgressTasks(app, dayStart).isEmpty());
        List<ReminderSettings.Rule> standalone =
                FocusBubbleService.standaloneInProgressSubtasks(app, dayStart);
        assertEquals(1, standalone.size());
        assertEquals(sub.id, standalone.get(0).id);

        // 父任务也标记进行中后，子任务归到父任务下面，不再单独重复显示。
        TaskProgress.set(app, task.id, dayStart, true);
        assertEquals(1, FocusBubbleService.inProgressTasks(app, dayStart).size());
        assertTrue(FocusBubbleService.standaloneInProgressSubtasks(app, dayStart).isEmpty());

        // 父任务取消进行中，子任务又重新单独出现。
        TaskProgress.set(app, task.id, dayStart, false);
        assertEquals(1, FocusBubbleService.standaloneInProgressSubtasks(app, dayStart).size());
    }

    @Test public void completedOrMissingSubtasksDoNotShowAsDoing() {
        ReminderSettings.Rule task = task(1102, "父任务二");
        ReminderSettings.Rule sub = Subtasks.add(app, task.id, "第一步", 0);
        TaskProgress.set(app, sub.id, dayStart, true);
        Subtasks.toggle(app, task.id, sub.title, false, dayStart);

        assertTrue(FocusBubbleService.standaloneInProgressSubtasks(app, dayStart).isEmpty());

        TaskProgress.set(app, 999999, dayStart, true);
        assertTrue(FocusBubbleService.standaloneInProgressSubtasks(app, dayStart).isEmpty());
    }

    @Test public void parentProgressClearsWhenTaskCompletes() {
        ReminderSettings.Rule task = task(1103, "父任务三");
        ReminderSettings.Rule sub = Subtasks.add(app, task.id, "第一步", 0);
        TaskProgress.set(app, task.id, dayStart, true);
        TaskProgress.set(app, sub.id, dayStart, true);
        assertTrue(TaskProgress.isInProgress(app, task.id, dayStart));
        assertTrue(TaskProgress.isInProgress(app, sub.id, dayStart));

        TaskProgress.clear(app, task.id, dayStart);
        TaskProgress.clear(app, sub.id, dayStart);
        assertFalse(TaskProgress.isInProgress(app, task.id, dayStart));
        assertFalse(TaskProgress.isInProgress(app, sub.id, dayStart));
    }

    private ReminderSettings.Rule task(int id, String title) {
        ReminderSettings.Rule rule = ReminderSettings.Rule.withIntervalSeconds(
                        id, title, 9 * 60, 18 * 60, 3600, 2, true, true)
                .withSchedule(false, new ArrayList<Integer>(), 0, 0L)
                .withModule(ReminderSettings.MODULE_TASK);
        ReminderSettings.upsertRule(app, rule);
        return rule;
    }
}
