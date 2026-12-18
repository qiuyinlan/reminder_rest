package io.iftech.healthreminder;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class TaskBatchCategoryTest {
    @Test
    public void batchMovePreservesAllOtherFieldsAndSubtasks() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        int target = TaskCategories.add(app, "目标分类").id;
        ReminderSettings.Rule first = task(app, "任务一", 0);
        first = first.withReminderMessage("备注").withIcon("★").withColor(2)
                .withDeck("deck", true).withStep(3)
                .withSchedule(true, Arrays.asList(36000, 43200), 31, 0);
        ReminderSettings.upsertRule(app, first);
        ReminderSettings.Rule second = task(app, "任务二", TaskCategories.add(app, "另一分类").id);
        ReminderSettings.Rule untouched = task(app, "未选中", 0);
        ReminderSettings.Rule child = Subtasks.add(app, first.id, "子任务", 2);
        ReminderSettings.Rule body = new ReminderSettings.Rule(
                ReminderSettings.nextRuleId(app), "喝水测试", 0, 1439, 60, false);
        ReminderSettings.upsertRule(app, body);
        ReminderSettings.setAutoReset(app, first.id, true);
        long now = System.currentTimeMillis();
        long dayStart = ReminderRecord.dayStart(now);
        Subtasks.toggleQuiet(app, first.id, child.title, false, dayStart);
        ReminderRecord.finish(app, "batch-done", first.title, ReminderRecord.KIND_DONE,
                now, now, "", ReminderSettings.MODULE_TASK);

        assertEquals(2, ReminderSettings.moveTasksToCategory(app,
                new HashSet<>(Arrays.asList(first.id, second.id, child.id, body.id, -999)), target));
        assertEquals(target, ReminderSettings.ruleById(app, first.id).categoryId);
        assertEquals(target, ReminderSettings.ruleById(app, second.id).categoryId);
        assertFieldsExceptCategory(first, ReminderSettings.ruleById(app, first.id));
        assertFieldsExceptCategory(second, ReminderSettings.ruleById(app, second.id));
        assertEquals(0, ReminderSettings.ruleById(app, untouched.id).categoryId);
        assertEquals(0, ReminderSettings.ruleById(app, body.id).categoryId);
        assertEquals(child.id, Subtasks.of(app, first.id).get(0).id);
        assertFieldsExceptCategory(child, ReminderSettings.ruleById(app, child.id));
        assertEquals(child.categoryId, ReminderSettings.ruleById(app, child.id).categoryId);
        assertTrue(ReminderSettings.autoReset(app, first.id));
        assertTrue(Subtasks.doneToday(app, first.id, child.title, dayStart));
        assertTrue(ReminderRecord.completedOn(app, ReminderSettings.MODULE_TASK, first.title, dayStart));

        // 默认分类也能作为目标；已在目标分类的任务仍计入成功数量。
        assertEquals(2, ReminderSettings.moveTasksToCategory(app,
                new HashSet<>(Arrays.asList(first.id, second.id)), 0));
        assertEquals(0, ReminderSettings.ruleById(app, first.id).categoryId);
        assertEquals(1, ReminderSettings.moveTasksToCategory(app,
                Collections.singleton(first.id), 0));
        assertEquals(0, ReminderSettings.moveTasksToCategory(app, Collections.emptySet(), target));
    }

    @Test
    public void pickerCancelKeepsSelectionAndFilteredMoveRefreshesList() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        UiPalette.load(app);
        int source = TaskCategories.add(app, "原分类").id;
        ReminderSettings.Rule first = task(app, "批量甲", source);
        ReminderSettings.Rule second = task(app, "批量乙", source);
        ReminderSettings.Rule outside = task(app, "别的分类", 0);
        try (ActivityController<TaskActivity> controller =
                     Robolectric.buildActivity(TaskActivity.class).setup()) {
            TaskActivity activity = controller.get();
            field("categoryFilter").setInt(activity, source);
            field("selectMode").setBoolean(activity, true);
            Set<Integer> selected = selected(activity);
            selected.addAll(Arrays.asList(first.id, second.id, outside.id));
            call(activity, "reload");
            assertEquals(new HashSet<>(Arrays.asList(first.id, second.id)), selected);
            assertEquals("2 条", ((TextView) field("selectionCount").get(activity)).getText().toString());

            findText(activity.findViewById(android.R.id.content), "移动分类").performClick();
            AlertDialog picker = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(picker.isShowing());
            picker.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            assertEquals(source, ReminderSettings.ruleById(app, first.id).categoryId);
            assertEquals(2, selected.size());
            assertTrue(field("selectMode").getBoolean(activity));

            findText(activity.findViewById(android.R.id.content), "移动分类").performClick();
            picker = ShadowAlertDialog.getLatestAlertDialog();
            View defaultLabel = findText(picker.getWindow().getDecorView(), "默认");
            ((View) defaultLabel.getParent()).performClick();
            assertEquals(0, ReminderSettings.ruleById(app, first.id).categoryId);
            assertEquals(0, ReminderSettings.ruleById(app, second.id).categoryId);
            assertTrue(selected.isEmpty());
            assertFalse(field("selectMode").getBoolean(activity));
            assertEquals(source, field("categoryFilter").getInt(activity));
            View list = (View) field("listContainer").get(activity);
            assertNull(findText(list, "批量甲"));
            assertNull(findText(list, "批量乙"));
            assertEquals(View.GONE, ((View) field("selectionBar").get(activity)).getVisibility());
        }
    }

    @Test
    public void emptySelectionOnlyShowsHint() throws Exception {
        UiPalette.load(RuntimeEnvironment.getApplication());
        try (ActivityController<TaskActivity> controller =
                     Robolectric.buildActivity(TaskActivity.class).setup()) {
            TaskActivity activity = controller.get();
            field("selectMode").setBoolean(activity, true);
            call(activity, "reload");
            findText(activity.findViewById(android.R.id.content), "移动分类").performClick();
            assertEquals("先选几条", ShadowToast.getTextOfLatestToast());
            assertTrue(field("selectMode").getBoolean(activity));
            AlertDialog latest = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(latest == null || !latest.isShowing());
        }
    }

    private static ReminderSettings.Rule task(Application app, String title, int categoryId) {
        ReminderSettings.Rule rule = ReminderSettings.Rule.withIntervalSeconds(
                ReminderSettings.nextRuleId(app), title, 0, 1439, 3600, 2, true, false)
                .withModule(ReminderSettings.MODULE_TASK).withCategory(categoryId);
        ReminderSettings.upsertRule(app, rule);
        return rule;
    }

    private static void assertFieldsExceptCategory(ReminderSettings.Rule expected,
                                                   ReminderSettings.Rule actual) throws Exception {
        for (Field field : ReminderSettings.Rule.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getName().equals("categoryId")) continue;
            field.setAccessible(true);
            assertEquals(field.getName(), field.get(expected), field.get(actual));
        }
    }

    private static Field field(String name) throws Exception {
        Field field = TaskActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    @SuppressWarnings("unchecked")
    private static Set<Integer> selected(TaskActivity activity) throws Exception {
        return (Set<Integer>) field("selectedIds").get(activity);
    }

    private static void call(TaskActivity activity, String name) throws Exception {
        Method method = TaskActivity.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(activity);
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
