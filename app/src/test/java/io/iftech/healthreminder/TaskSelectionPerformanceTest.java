package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 任务页多选与批量删除的响应性回归：点选只更新单行，批量删除只写一次规则。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class TaskSelectionPerformanceTest {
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
    public void selectingSingleTaskUpdatesOnlyThatRowWithoutRebuildingPage() throws Exception {
        ReminderSettings.Rule first = task("选择甲", -1);
        ReminderSettings.Rule second = task("选择乙", 2);
        task("选择丙", -1);
        try (ActivityController<TaskActivity> controller =
                     Robolectric.buildActivity(TaskActivity.class).setup()) {
            TaskActivity activity = controller.get();
            field("selectMode").setBoolean(activity, true);
            call(activity, "reload");
            LinearLayoutRef ref = snapshot(activity);

            View firstBox = findDesc(ref.list, "选择任务");
            assertNotNull(firstBox);
            firstBox.performClick();

            assertEquals("✓", ((TextView) firstBox).getText().toString());
            assertEquals("取消选择", firstBox.getContentDescription());
            assertEquals("1 条", ((TextView) field("selectionCount").get(activity)).getText().toString());
            assertEquals("全选", ((TextView) field("selectAllView").get(activity)).getText().toString());
            assertSame("单选不能整页重绘", ref.firstChild, ref.list.getChildAt(0));
            assertSame("单选不能替换行视图", ref.firstBox, findDesc(ref.list, "取消选择"));

            View secondBox = findDesc(ref.list, "选择任务");
            assertNotNull(secondBox);
            secondBox.performClick();
            assertEquals("2 条", ((TextView) field("selectionCount").get(activity)).getText().toString());
            assertSame("继续选择也不能整页重绘", ref.firstChild, ref.list.getChildAt(0));

            findText(activity.findViewById(android.R.id.content), "全选").performClick();
            assertEquals("3 条", ((TextView) field("selectionCount").get(activity)).getText().toString());
            assertEquals("全不选", ((TextView) field("selectAllView").get(activity)).getText().toString());
            assertSame("全选也不能整页重绘", ref.firstChild, ref.list.getChildAt(0));

            firstBox.performClick();
            assertEquals("2 条", ((TextView) field("selectionCount").get(activity)).getText().toString());
            assertEquals("", ((TextView) firstBox).getText().toString());
            assertEquals("选择任务", firstBox.getContentDescription());
            assertSame("取消选择也不能整页重绘", ref.firstChild, ref.list.getChildAt(0));
            assertTrue(((Set<?>) field("selectedIds").get(activity)).contains(second.id));
            assertFalse(((Set<?>) field("selectedIds").get(activity)).contains(first.id));
        }
    }

    @Test
    public void batchDeleteRulesRemovesTasksAndSubtasksWithoutTouchingOtherModules() {
        List<Integer> ids = new ArrayList<>();
        List<Integer> subIds = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            ReminderSettings.Rule parent = task("批量任务" + i, -1);
            ids.add(parent.id);
            subIds.add(Subtasks.add(app, parent.id, "步骤", 0).id);
        }
        ReminderSettings.Rule kept = task("保留任务", -1);
        ReminderSettings.Rule body = ReminderSettings.Rule.withIntervalSeconds(
                ReminderSettings.nextRuleId(app), "喝水", 0, 1439, 60, 1, false, true);
        ReminderSettings.upsertRule(app, body);

        Set<Integer> toDelete = new HashSet<>(ids);
        toDelete.addAll(subIds);
        ReminderSettings.deleteRules(app, toDelete);

        for (int id : ids) assertNull(ReminderSettings.ruleById(app, id));
        for (int id : subIds) assertNull(ReminderSettings.ruleById(app, id));
        assertNotNull(ReminderSettings.ruleById(app, kept.id));
        assertNotNull(ReminderSettings.ruleById(app, body.id));

        // 空集合与不存在 id 都不应改变任何数据。
        ReminderSettings.deleteRules(app, new HashSet<>());
        ReminderSettings.deleteRules(app, new HashSet<>(java.util.Collections.singletonList(-999)));
        assertNotNull(ReminderSettings.ruleById(app, kept.id));
    }

    private ReminderSettings.Rule task(String title, int color) {
        ReminderSettings.Rule rule = ReminderSettings.Rule.withIntervalSeconds(
                ReminderSettings.nextRuleId(app), title, 0, 1439, 3600, 2, true, false)
                .withModule(ReminderSettings.MODULE_TASK)
                .withColor(color);
        ReminderSettings.upsertRule(app, rule);
        return rule;
    }

    private static LinearLayoutRef snapshot(TaskActivity activity) throws Exception {
        ViewGroup list = (ViewGroup) field("listContainer").get(activity);
        return new LinearLayoutRef(list, list.getChildAt(0), findDesc(list, "选择任务"));
    }

    private static final class LinearLayoutRef {
        final ViewGroup list;
        final View firstChild;
        final View firstBox;

        LinearLayoutRef(ViewGroup list, View firstChild, View firstBox) {
            this.list = list;
            this.firstChild = firstChild;
            this.firstBox = firstBox;
        }
    }

    private static View findDesc(View view, String desc) {
        if (desc.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findDesc(group.getChildAt(i), desc);
                if (found != null) return found;
            }
        }
        return null;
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
}
