package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class TaskBatchDeleteUndoTest {
    private Application app;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        for (String name : new String[]{"reminder_settings", "single_reminders", "health_records",
                "task_order", "task_progress", "task_notes", "task_categories", "reminder_schedule"}) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
        UiPalette.load(app);
    }

    @Test
    public void batchUndoRestoresTaskSubtasksReminderAndKeepsHistory() throws Exception {
        int category = TaskCategories.add(app, "学习").id;
        ReminderSettings.Rule first = task(101, "任务甲", category);
        ReminderSettings.Rule second = task(102, "任务乙", category);
        ReminderSettings.Rule third = task(103, "任务丙", category);
        ReminderSettings.Rule sub1 = Subtasks.add(app, first.id, "第一步", 0);
        ReminderSettings.Rule sub2 = Subtasks.add(app, first.id, "第二步", 1);

        SingleReminder.Spec spec = new SingleReminder.Spec();
        spec.enabled = true;
        spec.specificTimeMode = false;
        spec.intervalSeconds = 1800;
        SingleReminder.saveTask(app, first.id, spec);

        long now = System.currentTimeMillis();
        long dayStart = ReminderRecord.dayStart(now);
        ReminderRecord.finish(app, "done-parent", first.title, ReminderRecord.KIND_DONE,
                now, now, "", ReminderSettings.MODULE_TASK);
        ReminderRecord.finish(app, "done-sub", "p" + first.id + ":" + sub1.title,
                ReminderRecord.KIND_DONE, now, now, "", ReminderSettings.MODULE_SUBTASK);
        TaskNotes.save(app, first.id, dayStart, "今天做到第二步");
        TaskProgress.set(app, first.id, dayStart, true);
        ReminderSettings.setAutoReset(app, first.id, true);

        List<ReminderSettings.Rule> subtasksBefore = new ArrayList<>(Subtasks.of(app, first.id));
        List<Integer> orderBefore = new ArrayList<>(TaskOrder.normalize(app, ReminderSettings.MODULE_TASK));
        List<Integer> rulesBefore = ruleIds(app);

        TaskDeleteUndo.Batch batch = TaskDeleteUndo.deleteTasks(app,
                Arrays.asList(first.id, third.id), now);
        assertNotNull(batch);
        assertEquals(2, batch.taskCount());
        assertEquals(now + TaskDeleteUndo.UNDO_WINDOW_MS, batch.expiresAt);
        assertFalse(batch.expired(now + TaskDeleteUndo.UNDO_WINDOW_MS - 1));
        assertTrue(batch.expired(now + TaskDeleteUndo.UNDO_WINDOW_MS));

        assertNull(ReminderSettings.ruleById(app, first.id));
        assertNull(ReminderSettings.ruleById(app, third.id));
        assertEquals(0, Subtasks.of(app, first.id).size());
        assertNotNull(ReminderSettings.ruleById(app, second.id));
        assertFalse(SingleReminder.taskEnabled(app, first.id));
        // 删除不会清完成记录、备注和进行中；同一 id/title 恢复后仍然接得上。
        assertTrue(ReminderRecord.completedOn(app, ReminderSettings.MODULE_TASK,
                first.title, dayStart));
        assertEquals("今天做到第二步", TaskNotes.get(app, first.id, dayStart));
        assertTrue(TaskProgress.isInProgress(app, first.id, dayStart));
        assertTrue(ReminderSettings.autoReset(app, first.id));

        // 实际页面在删除后刷新列表时会清掉被删任务在自定义顺序里的 id。
        TaskOrder.normalize(app, ReminderSettings.MODULE_TASK);
        assertFalse(TaskOrder.normalize(app, ReminderSettings.MODULE_TASK).contains(first.id));

        assertEquals(2, TaskDeleteUndo.restore(app, batch));
        ReminderSettings.Rule restoredFirst = ReminderSettings.ruleById(app, first.id);
        ReminderSettings.Rule restoredThird = ReminderSettings.ruleById(app, third.id);
        assertNotNull(restoredFirst);
        assertNotNull(restoredThird);
        assertFields(first, restoredFirst);
        assertFields(third, restoredThird);
        assertFields(second, ReminderSettings.ruleById(app, second.id));

        List<ReminderSettings.Rule> subtasksAfter = Subtasks.of(app, first.id);
        assertEquals(subtasksBefore.size(), subtasksAfter.size());
        for (int i = 0; i < subtasksBefore.size(); i++) {
            assertFields(subtasksBefore.get(i), subtasksAfter.get(i));
        }
        assertEquals(sub1.id, subtasksAfter.get(0).id);
        assertEquals(sub2.id, subtasksAfter.get(1).id);

        SingleReminder.Spec restoredSpec = SingleReminder.loadTaskForDialog(app, restoredFirst);
        assertTrue(restoredSpec.enabled);
        assertFalse(restoredSpec.specificTimeMode);
        assertEquals(1800, restoredSpec.intervalSeconds);

        assertTrue(ReminderRecord.completedOn(app, ReminderSettings.MODULE_TASK,
                restoredFirst.title, dayStart));
        assertTrue(Subtasks.doneToday(app, first.id, sub1.title, dayStart));
        assertEquals("今天做到第二步", TaskNotes.get(app, first.id, dayStart));
        assertTrue(TaskProgress.isInProgress(app, first.id, dayStart));
        assertTrue(ReminderSettings.autoReset(app, first.id));
        assertEquals(orderBefore, TaskOrder.normalize(app, ReminderSettings.MODULE_TASK));
        assertEquals(rulesBefore, ruleIds(app));

        // 再次按旧快照撤销不能改回撤销后用户的新修改。
        ReminderSettings.upsertRule(app, restoredFirst.withTitle("改过名"));
        assertEquals(0, TaskDeleteUndo.restore(app, batch));
        assertEquals("改过名", ReminderSettings.ruleById(app, first.id).title);
    }

    @Test
    public void undoMergesOnlyMissingIdsWithoutOverwritingNewOrChangedTasks() {
        ReminderSettings.Rule collided = task(201, "被占用的任务", 0);
        ReminderSettings.Rule restorable = task(202, "可恢复任务", 0);
        ReminderSettings.Rule kept = task(203, "只改不删", 0);
        Subtasks.add(app, collided.id, "旧子任务", 0);
        long now = System.currentTimeMillis();

        TaskDeleteUndo.Batch batch = TaskDeleteUndo.deleteTasks(app,
                Arrays.asList(collided.id, restorable.id), now);
        ReminderSettings.upsertRule(app, collided.withTitle("删除后新建的同 id 任务"));
        ReminderSettings.Rule newer = task(ReminderSettings.nextRuleId(app), "撤销前新建", 0);
        ReminderSettings.upsertRule(app, kept.withTitle("撤销前改过名"));

        assertEquals(1, TaskDeleteUndo.restore(app, batch));
        assertEquals("删除后新建的同 id 任务",
                ReminderSettings.ruleById(app, collided.id).title);
        assertEquals(0, Subtasks.of(app, collided.id).size());
        assertEquals("可恢复任务", ReminderSettings.ruleById(app, restorable.id).title);
        assertEquals("撤销前改过名", ReminderSettings.ruleById(app, kept.id).title);
        assertNotNull(ReminderSettings.ruleById(app, newer.id));
        assertEquals(0, TaskDeleteUndo.restore(app, batch));
    }

    @Test
    public void selectedDeleteShowsUndoBarAndUndoRestoresTheBatch() throws Exception {
        ReminderSettings.Rule first = task(301, "批量一", 0);
        ReminderSettings.Rule second = task(302, "批量二", 0);
        Subtasks.add(app, first.id, "步骤", 0);
        try (ActivityController<TaskActivity> controller =
                     Robolectric.buildActivity(TaskActivity.class).setup()) {
            TaskActivity activity = controller.get();
            selectAndDelete(activity, Arrays.asList(first.id, second.id));

            assertNull(ReminderSettings.ruleById(app, first.id));
            assertNull(ReminderSettings.ruleById(app, second.id));
            View bar = (View) field("deleteUndoBar").get(activity);
            assertEquals(View.VISIBLE, bar.getVisibility());
            assertEquals("已删除 2 条任务", ((TextView) field("deleteUndoText").get(activity))
                    .getText().toString());
            View undo = findText(activity.findViewById(android.R.id.content), "撤销");
            assertNotNull(undo);

            undo.performClick();
            assertNotNull(ReminderSettings.ruleById(app, first.id));
            assertNotNull(ReminderSettings.ruleById(app, second.id));
            assertEquals(1, Subtasks.of(app, first.id).size());
            assertEquals(View.GONE, bar.getVisibility());
            assertEquals("已恢复 2 条任务", ShadowToast.getTextOfLatestToast());

            // 同一个撤销按钮重复点不能把之后改过的字段覆盖回去。
            ReminderSettings.upsertRule(app, ReminderSettings.ruleById(app, first.id).withTitle("新名字"));
            undo.performClick();
            assertEquals("新名字", ReminderSettings.ruleById(app, first.id).title);
        }
    }

    @Test
    public void secondBatchReplacesUndoAndTimeoutEndsUndoWindow() throws Exception {
        ReminderSettings.Rule first = task(401, "连续一", 0);
        ReminderSettings.Rule second = task(402, "连续二", 0);
        try (ActivityController<TaskActivity> controller =
                     Robolectric.buildActivity(TaskActivity.class).setup()) {
            TaskActivity activity = controller.get();
            selectAndDelete(activity, Collections.singletonList(first.id));
            View bar = (View) field("deleteUndoBar").get(activity);
            assertEquals(View.VISIBLE, bar.getVisibility());

            // 开始第二批选择会放弃上一批撤销；第二批自己的撤销只能恢复第二批。
            selectAndDelete(activity, Collections.singletonList(second.id));
            assertNull(ReminderSettings.ruleById(app, first.id));
            assertNull(ReminderSettings.ruleById(app, second.id));
            findText(activity.findViewById(android.R.id.content), "撤销").performClick();
            assertNull(ReminderSettings.ruleById(app, first.id));
            assertNotNull(ReminderSettings.ruleById(app, second.id));
            assertEquals(View.GONE, bar.getVisibility());

            // 再删一批，触发提示超时后按钮不可撤销。
            selectAndDelete(activity, Collections.singletonList(second.id));
            assertEquals(View.VISIBLE, bar.getVisibility());
            call(activity, "onDeleteUndoTimeout");
            assertEquals(View.GONE, bar.getVisibility());
            assertNull(ReminderSettings.ruleById(app, second.id));
            findText(activity.findViewById(android.R.id.content), "撤销").performClick();
            assertNull(ReminderSettings.ruleById(app, second.id));
        }
    }

    @Test
    public void pauseAndResumeKeepThePendingUndoAvailable() throws Exception {
        ReminderSettings.Rule task = task(501, "暂停恢复", 0);
        try (ActivityController<TaskActivity> controller =
                     Robolectric.buildActivity(TaskActivity.class).setup()) {
            TaskActivity activity = controller.get();
            selectAndDelete(activity, Collections.singletonList(task.id));
            controller.pause().resume();
            assertEquals(View.VISIBLE, ((View) field("deleteUndoBar").get(activity)).getVisibility());
            findText(activity.findViewById(android.R.id.content), "撤销").performClick();
            assertNotNull(ReminderSettings.ruleById(app, task.id));
        }
    }

    private ReminderSettings.Rule task(int id, String title, int categoryId) {
        ReminderSettings.Rule rule = ReminderSettings.Rule.withIntervalSeconds(
                        id, title, 9 * 60, 18 * 60, 3600, 2, true, true)
                .withSchedule(false, new ArrayList<Integer>(), 0, 0L)
                .withModule(ReminderSettings.MODULE_TASK)
                .withDeck("batch-delete-deck", false)
                .withStep(0)
                .withCategory(categoryId)
                .withReminderMessage("提醒 " + title)
                .withIcon("★")
                .withColor(2)
                .withOverlayArtwork(ReminderArtworkCatalog.DEFAULT);
        ReminderSettings.upsertRule(app, rule);
        return rule;
    }

    private static void selectAndDelete(TaskActivity activity, List<Integer> ids) throws Exception {
        field("selectMode").setBoolean(activity, true);
        @SuppressWarnings("unchecked")
        Set<Integer> selected = (Set<Integer>) field("selectedIds").get(activity);
        selected.clear();
        selected.addAll(ids);
        call(activity, "reload");
        call(activity, "confirmDeleteSelected");
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        // AlertDialog 的按钮点击通过主线程 Handler 派发，需要推进队列才会执行删除回调。
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static void assertFields(ReminderSettings.Rule expected,
                                     ReminderSettings.Rule actual) throws Exception {
        for (Field field : ReminderSettings.Rule.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            assertEquals(field.getName(), field.get(expected), field.get(actual));
        }
    }

    private static Field field(String name) throws Exception {
        Field field = TaskActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void call(TaskActivity activity, String name) throws Exception {
        Method method = TaskActivity.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(activity);
    }

    private static List<Integer> ruleIds(Application app) {
        List<Integer> ids = new ArrayList<>();
        for (ReminderSettings.Rule rule : ReminderSettings.rules(app)) ids.add(rule.id);
        return ids;
    }

    private static View findText(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findText(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }
}
