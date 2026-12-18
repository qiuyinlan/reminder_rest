package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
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
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class SubtaskBatchActionsTest {
    private Application app;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        for (String name : new String[]{"reminder_settings", "single_reminders", "health_records",
                "task_order", "task_progress", "task_notes", "task_categories", "reminder_schedule",
                "box_store", "habit_settings"}) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
        UiPalette.load(app);
    }

    @Test
    public void deleteRestoresFieldsReminderStepAndOnlyThisParentsSubtasks() throws Exception {
        ReminderSettings.Rule parent = task(101, "父任务");
        ReminderSettings.Rule otherParent = task(102, "别的任务");
        ReminderSettings.Rule first = Subtasks.add(app, parent.id, "第一步", 0);
        ReminderSettings.Rule second = Subtasks.add(app, parent.id, "第二步", 1);
        ReminderSettings.Rule otherSub = Subtasks.add(app, otherParent.id, "别的子任务", 0);

        SingleReminder.Spec spec = new SingleReminder.Spec();
        spec.enabled = true;
        spec.specificTimeMode = false;
        spec.intervalSeconds = 1200;
        SingleReminder.saveTask(app, first.id, spec);

        long now = System.currentTimeMillis();
        SubtaskDeleteUndo.Batch batch = SubtaskDeleteUndo.deleteSubtasks(app, parent.id,
                Arrays.asList(first.id, second.id, parent.id, otherSub.id, first.id, -1), now);
        assertNotNull(batch);
        assertEquals(2, batch.count());
        assertEquals(now + SubtaskDeleteUndo.UNDO_WINDOW_MS, batch.expiresAt);
        assertFalse(batch.expired(now + SubtaskDeleteUndo.UNDO_WINDOW_MS - 1));
        assertTrue(batch.expired(now + SubtaskDeleteUndo.UNDO_WINDOW_MS));

        assertNotNull(ReminderSettings.ruleById(app, parent.id));
        assertNotNull(ReminderSettings.ruleById(app, otherSub.id));
        assertNull(ReminderSettings.ruleById(app, first.id));
        assertNull(ReminderSettings.ruleById(app, second.id));
        assertFalse(SingleReminder.taskEnabled(app, first.id));

        assertEquals(2, SubtaskDeleteUndo.restore(app, batch));
        ReminderSettings.Rule restoredFirst = ReminderSettings.ruleById(app, first.id);
        ReminderSettings.Rule restoredSecond = ReminderSettings.ruleById(app, second.id);
        assertNotNull(restoredFirst);
        assertNotNull(restoredSecond);
        assertFields(first, restoredFirst);
        assertFields(second, restoredSecond);
        assertEquals(0, restoredFirst.step);
        assertEquals(1, restoredSecond.step);
        assertEquals(Arrays.asList("第一步", "第二步"), titles(Subtasks.of(app, parent.id)));
        SingleReminder.Spec restoredSpec = SingleReminder.loadTaskForDialog(app, restoredFirst);
        assertTrue(restoredSpec.enabled);
        assertFalse(restoredSpec.specificTimeMode);
        assertEquals(1200, restoredSpec.intervalSeconds);

        // 重复撤销不再改回之后的修改。
        ReminderSettings.upsertRule(app, restoredFirst.withTitle("改过名"));
        assertEquals(0, SubtaskDeleteUndo.restore(app, batch));
        assertEquals("改过名", ReminderSettings.ruleById(app, first.id).title);
    }

    @Test
    public void undoOnlyMergesMissingIdsWithoutOverwritingNewOrChangedItems() {
        ReminderSettings.Rule parent = task(201, "父任务");
        ReminderSettings.Rule old = Subtasks.add(app, parent.id, "旧子任务", 0);
        ReminderSettings.Rule spare = Subtasks.add(app, parent.id, "可恢复子任务", 1);
        long now = System.currentTimeMillis();

        SubtaskDeleteUndo.Batch batch = SubtaskDeleteUndo.deleteSubtasks(app, parent.id,
                Arrays.asList(old.id, spare.id), now);
        // 删除后同 id 被别的规则占用：这个 id 不能再恢复。
        ReminderSettings.Rule occupied = ReminderSettings.Rule.withIntervalSeconds(
                        old.id, "占用这个 id 的新任务", 9 * 60, 18 * 60, 3600, 2, true, true)
                .withModule(ReminderSettings.MODULE_TASK)
                .withDeck("other", false);
        ReminderSettings.upsertRule(app, occupied);
        // 撤销前新建了一条子任务。
        ReminderSettings.Rule newer = Subtasks.add(app, parent.id, "撤销前新建", 2);

        assertEquals(1, SubtaskDeleteUndo.restore(app, batch));
        assertEquals("占用这个 id 的新任务", ReminderSettings.ruleById(app, old.id).title);
        ReminderSettings.Rule restoredSpare = ReminderSettings.ruleById(app, spare.id);
        assertNotNull(restoredSpare);
        assertEquals("可恢复子任务", restoredSpare.title);
        assertEquals("撤销前新建", ReminderSettings.ruleById(app, newer.id).title);
        assertEquals(2, Subtasks.of(app, parent.id).size());
        assertEquals(0, SubtaskDeleteUndo.restore(app, batch));
    }

    @Test
    public void restoredSubtaskDoesNotDuplicateStepOccupiedByNewSubtask() throws Exception {
        ReminderSettings.Rule parent = task(251, "父任务");
        ReminderSettings.Rule first = Subtasks.add(app, parent.id, "旧一", 0);
        ReminderSettings.Rule second = Subtasks.add(app, parent.id, "旧二", 1);
        long now = System.currentTimeMillis();
        SubtaskDeleteUndo.Batch batch = SubtaskDeleteUndo.deleteSubtasks(app, parent.id,
                Arrays.asList(first.id, second.id), now);

        ReminderSettings.Rule newer = Subtasks.add(app, parent.id, "新占位", 0);
        assertEquals(2, SubtaskDeleteUndo.restore(app, batch));

        assertEquals(0, ReminderSettings.ruleById(app, newer.id).step);
        List<ReminderSettings.Rule> after = Subtasks.of(app, parent.id);
        assertEquals(Arrays.asList("新占位", "旧一", "旧二"), titles(after));
        assertEquals(1, ReminderSettings.ruleById(app, first.id).step);
        assertEquals(2, ReminderSettings.ruleById(app, second.id).step);
    }

    @Test
    public void habitParentSubtasksDeleteAndRestoreWithoutTouchingHabit() {
        Habits.Habit habit = Habits.add(app, "打八段锦");
        int parentId = Habits.parentId(habit.id);
        ReminderSettings.Rule first = Subtasks.add(app, parentId, "起势", 0);
        ReminderSettings.Rule second = Subtasks.add(app, parentId, "收势", 1);

        SubtaskDeleteUndo.Batch batch = SubtaskDeleteUndo.deleteSubtasks(app, parentId,
                Arrays.asList(first.id, second.id), System.currentTimeMillis());
        assertNotNull(batch);
        assertEquals(2, batch.count());
        assertNotNull(Habits.byParentId(app, parentId));
        assertEquals(0, Subtasks.of(app, parentId).size());

        assertEquals(2, SubtaskDeleteUndo.restore(app, batch));
        assertEquals(Arrays.asList("起势", "收势"), titles(Subtasks.of(app, parentId)));
        assertEquals("打八段锦", Habits.byParentId(app, parentId).title);
    }

    @Test
    public void selectAllCancelAndEmptySelectionKeepDataIntact() throws Exception {
        ReminderSettings.Rule parent = task(301, "父任务");
        ReminderSettings.Rule first = Subtasks.add(app, parent.id, "步骤一", 0);
        ReminderSettings.Rule second = Subtasks.add(app, parent.id, "步骤二", 1);
        Subtasks.add(app, parent.id, "步骤三", 2);
        try (ActivityController<SubtaskActivity> controller = open(parent.id)) {
            SubtaskActivity activity = controller.get();
            assertEquals(View.VISIBLE, ((View) field("addBar").get(activity)).getVisibility());
            assertEquals(View.GONE, ((View) field("selectionBar").get(activity)).getVisibility());

            clickText(activity, "多选");
            assertTrue(field("selectMode").getBoolean(activity));
            assertEquals(View.VISIBLE, ((View) field("selectionBar").get(activity)).getVisibility());
            assertEquals(View.GONE, ((View) field("addBar").get(activity)).getVisibility());
            assertEquals("0 条", text(activity, "selectionCount"));
            assertEquals("全选", text(activity, "selectAllView"));

            // 没有选择时点操作只提示，不删也不移。
            clickText(activity, "移入宝箱");
            assertEquals("先选几条", ShadowToast.getTextOfLatestToast());
            assertEquals(3, Subtasks.of(app, parent.id).size());
            assertTrue(BoardStore.load(app).isEmpty());
            clickText(activity, "删除");
            assertEquals("先选几条", ShadowToast.getTextOfLatestToast());
            assertEquals(3, Subtasks.of(app, parent.id).size());

            clickRow(activity, "步骤一");
            assertTrue(selectedIds(activity).contains(first.id));
            assertEquals("1 条", text(activity, "selectionCount"));
            assertEquals("全选", text(activity, "selectAllView"));

            clickText(activity, "全选");
            assertEquals(new HashSet<>(Arrays.asList(first.id, second.id,
                    Subtasks.of(app, parent.id).get(2).id)), selectedIds(activity));
            assertEquals("3 条", text(activity, "selectionCount"));
            assertEquals("全不选", text(activity, "selectAllView"));

            clickText(activity, "全不选");
            assertTrue(selectedIds(activity).isEmpty());
            assertEquals("0 条", text(activity, "selectionCount"));
            assertEquals("全选", text(activity, "selectAllView"));

            clickRow(activity, "步骤一");
            clickText(activity, "取消");
            assertFalse(field("selectMode").getBoolean(activity));
            assertTrue(selectedIds(activity).isEmpty());
            assertEquals(View.GONE, ((View) field("selectionBar").get(activity)).getVisibility());
            assertEquals(View.VISIBLE, ((View) field("addBar").get(activity)).getVisibility());
            assertEquals(Arrays.asList("步骤一", "步骤二", "步骤三"),
                    titles(Subtasks.of(app, parent.id)));
        }
    }

    @Test
    public void moveSelectedToBoxCreatesIndependentBoxTasksAndKeepsUnselected() throws Exception {
        ReminderSettings.Rule parent = task(351, "父任务");
        Subtasks.add(app, parent.id, "移走一", 0);
        Subtasks.add(app, parent.id, "移走二", 1);
        Subtasks.add(app, parent.id, "留下", 2);
        try (ActivityController<SubtaskActivity> controller = open(parent.id)) {
            SubtaskActivity activity = controller.get();
            clickText(activity, "多选");
            clickRow(activity, "移走一");
            clickRow(activity, "移走二");
            assertEquals("2 条", text(activity, "selectionCount"));
            clickText(activity, "移入宝箱");

            assertEquals("已移入宝箱 2 条", ShadowToast.getTextOfLatestToast());
            assertFalse(field("selectMode").getBoolean(activity));
            assertTrue(selectedIds(activity).isEmpty());
            assertEquals(View.GONE, ((View) field("selectionBar").get(activity)).getVisibility());
            assertEquals(View.VISIBLE, ((View) field("addBar").get(activity)).getVisibility());
            assertEquals(Collections.singletonList("留下"), titles(Subtasks.of(app, parent.id)));
            assertNotNull(ReminderSettings.ruleById(app, parent.id));

            List<BoardStore.Item> box = BoardStore.load(app);
            assertEquals(2, box.size());
            Set<String> boxTitles = new HashSet<>();
            for (BoardStore.Item item : box) {
                assertEquals(BoardStore.TYPE_TASK, item.type);
                assertTrue(item.subs.isEmpty());
                boxTitles.add(item.title);
            }
            assertEquals(new HashSet<>(Arrays.asList("移走一", "移走二")), boxTitles);
        }
    }

    @Test
    public void batchDeleteShowsUndoBarAndUndoRestoresOnlyThatBatch() throws Exception {
        ReminderSettings.Rule parent = task(401, "父任务");
        Subtasks.add(app, parent.id, "删一", 0);
        Subtasks.add(app, parent.id, "删二", 1);
        Subtasks.add(app, parent.id, "保留", 2);
        try (ActivityController<SubtaskActivity> controller = open(parent.id)) {
            SubtaskActivity activity = controller.get();
            clickText(activity, "多选");
            clickRow(activity, "删一");
            clickRow(activity, "删二");
            clickText(activity, "删除");
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            assertTrue(dialog.isShowing());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertEquals(Collections.singletonList("保留"), titles(Subtasks.of(app, parent.id)));
            View bar = (View) field("deleteUndoBar").get(activity);
            assertEquals(View.VISIBLE, bar.getVisibility());
            assertEquals("已删除 2 条子任务", text(activity, "deleteUndoText"));
            assertEquals("已删除 2 条", ShadowToast.getTextOfLatestToast());
            assertFalse(field("selectMode").getBoolean(activity));

            View undo = findText(activity.findViewById(android.R.id.content), "撤销");
            assertNotNull(undo);
            undo.performClick();
            assertEquals(Arrays.asList("删一", "删二", "保留"),
                    titles(Subtasks.of(app, parent.id)));
            assertEquals(View.GONE, bar.getVisibility());
            assertEquals("已恢复 2 条子任务", ShadowToast.getTextOfLatestToast());

            // 同一个撤销按钮重复点不能把之后改过的字段覆盖回去。
            ReminderSettings.Rule restored = Subtasks.of(app, parent.id).get(0);
            ReminderSettings.upsertRule(app, restored.withTitle("新名字"));
            undo.performClick();
            assertEquals("新名字", Subtasks.of(app, parent.id).get(0).title);
            assertEquals(3, Subtasks.of(app, parent.id).size());
        }
    }

    @Test
    public void secondBatchReplacesUndoTimeoutEndsWindowAndDestroyClearsIt() throws Exception {
        ReminderSettings.Rule parent = task(451, "父任务");
        Subtasks.add(app, parent.id, "第一批", 0);
        Subtasks.add(app, parent.id, "第二批", 1);
        Subtasks.add(app, parent.id, "第三批", 2);
        try (ActivityController<SubtaskActivity> controller = open(parent.id)) {
            SubtaskActivity activity = controller.get();
            deleteThroughUi(activity, "第一批");
            View bar = (View) field("deleteUndoBar").get(activity);
            assertEquals(View.VISIBLE, bar.getVisibility());
            assertEquals("已删除 1 条子任务", text(activity, "deleteUndoText"));

            // 第二批会放弃上一批撤销。
            deleteThroughUi(activity, "第二批");
            assertEquals("已删除 1 条子任务", text(activity, "deleteUndoText"));
            findText(activity.findViewById(android.R.id.content), "撤销").performClick();
            assertEquals(Arrays.asList("第二批", "第三批"), titles(Subtasks.of(app, parent.id)));
            assertEquals(View.GONE, bar.getVisibility());

            // 暂停/恢复期间撤销仍然可用。
            deleteThroughUi(activity, "第三批");
            controller.pause().resume();
            assertEquals(View.VISIBLE, bar.getVisibility());
            findText(activity.findViewById(android.R.id.content), "撤销").performClick();
            assertEquals(Arrays.asList("第二批", "第三批"),
                    titles(Subtasks.of(app, parent.id)));

            // 超时后提示条消失，再点撤销也不能恢复。
            deleteThroughUi(activity, "第二批");
            call(activity, "onDeleteUndoTimeout");
            assertEquals(View.GONE, bar.getVisibility());
            assertNull(field("deleteUndoBatch").get(activity));
            findText(activity.findViewById(android.R.id.content), "撤销").performClick();
            assertEquals(Collections.singletonList("第三批"),
                    titles(Subtasks.of(app, parent.id)));
        }

        // Activity 销毁后不再保留待撤销批次。
        ActivityController<SubtaskActivity> controller2 = open(parent.id);
        SubtaskActivity activity2 = controller2.get();
        clickText(activity2, "多选");
        clickRow(activity2, "第三批");
        clickText(activity2, "删除");
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(field("deleteUndoBatch").get(activity2));
        controller2.pause().stop().destroy();
        assertNull(field("deleteUndoBatch").get(activity2));
    }

    private ActivityController<SubtaskActivity> open(int parentId) {
        Intent intent = new Intent(app, SubtaskActivity.class)
                .putExtra(SubtaskActivity.EXTRA_PARENT_ID, parentId);
        return Robolectric.buildActivity(SubtaskActivity.class, intent).setup();
    }

    private void deleteThroughUi(SubtaskActivity activity, String title) throws Exception {
        clickText(activity, "多选");
        clickRow(activity, title);
        clickText(activity, "删除");
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private ReminderSettings.Rule task(int id, String title) {
        ReminderSettings.Rule rule = ReminderSettings.Rule.withIntervalSeconds(
                        id, title, 9 * 60, 18 * 60, 3600, 2, true, true)
                .withSchedule(false, new ArrayList<Integer>(), 0, 0L)
                .withModule(ReminderSettings.MODULE_TASK)
                .withDeck("subtask-test-deck", false)
                .withStep(0);
        ReminderSettings.upsertRule(app, rule);
        return rule;
    }

    private static List<String> titles(List<ReminderSettings.Rule> rules) {
        List<String> result = new ArrayList<>();
        for (ReminderSettings.Rule rule : rules) result.add(rule.title);
        return result;
    }

    private static void assertFields(ReminderSettings.Rule expected,
                                     ReminderSettings.Rule actual) throws Exception {
        for (Field field : ReminderSettings.Rule.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            assertEquals(field.getName(), field.get(expected), field.get(actual));
        }
    }

    private static String text(SubtaskActivity activity, String fieldName) throws Exception {
        return ((TextView) field(fieldName).get(activity)).getText().toString();
    }

    @SuppressWarnings("unchecked")
    private static Set<Integer> selectedIds(SubtaskActivity activity) throws Exception {
        return (Set<Integer>) field("selectedIds").get(activity);
    }

    private static void clickText(SubtaskActivity activity, String value) {
        View view = findText(activity.findViewById(android.R.id.content), value);
        assertNotNull("找不到文字：" + value, view);
        view.performClick();
    }

    private static void clickRow(SubtaskActivity activity, String title) {
        View label = findText((ViewGroup) activity.findViewById(android.R.id.content), title);
        assertNotNull("找不到子任务：" + title, label);
        View row = (View) label.getParent();
        row.performClick();
    }

    private static View findText(View view, String value) {
        if (view instanceof TextView && value.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findText(group.getChildAt(i), value);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Field field(String name) throws Exception {
        Field field = SubtaskActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void call(SubtaskActivity activity, String name) throws Exception {
        Method method = SubtaskActivity.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(activity);
    }
}
