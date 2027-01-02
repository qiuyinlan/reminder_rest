package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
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

/** 微习惯锁入口、锁定隐藏、应用管控开关卡片布局与加载态回归。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class HabitLockUiTest {
    private android.app.Application app;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        for (String name : new String[]{"habit_settings", "reminder_settings", "app_control",
                "daily_quest", "home_pick", "health_records", "task_notes", "game_settings",
                "box_store", "focus_state", "task_progress", "task_categories"}) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
        UiPalette.load(app);
    }

    @Test public void lockedHabitHiddenFromTaskPageAndLockEntryOpensLockScreen() {
        Habits.Habit open = Habits.add(app, "八段锦");
        Habits.Habit locked = Habits.add(app, "早起冥想");
        Habits.setLocked(app, locked.id, true);

        try (ActivityController<TaskActivity> controller =
                     Robolectric.buildActivity(TaskActivity.class).setup()) {
            TaskActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            assertNotNull("未锁定习惯仍显示", findText(root, "八段锦"));
            assertNull("锁定习惯不展示在任务页", findText(root, "早起冥想"));
            assertNull("任务行不再显示小锁图标", findDesc(root, "待解锁"));
            assertNull("任务行不再显示锁起来图标", findDesc(root, "锁起来"));

            View entry = findDesc(root, "习惯的锁，锁里 1 个");
            assertNotNull("微习惯数字右边有锁入口", entry);
            entry.performClick();
            Intent started = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(started);
            assertEquals(HabitLockActivity.class.getName(), started.getComponent().getClassName());
            assertTrue(open.id > 0);
        }
    }

    @Test public void lockScreenCanLockExistingHabitAndCreateLockedHabit() {
        Habits.Habit existing = Habits.add(app, "颈椎训练");
        try (ActivityController<HabitLockActivity> controller =
                     Robolectric.buildActivity(HabitLockActivity.class).setup()) {
            HabitLockActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            assertNotNull(findText(root, "颈椎训练"));
            assertNotNull(findText(root, "锁起来"));

            findText(root, "锁起来").performClick();
            assertTrue("已在锁里", Habits.isLocked(app, existing.id));
            assertNotNull(findText(activity.findViewById(android.R.id.content), "颈椎训练"));

            findText(activity.findViewById(android.R.id.content), "＋ 新建并锁上").performClick();
            android.app.AlertDialog dialog =
                    org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            assertNotNull(findText(dialog.getWindow().getDecorView(), "新建锁起来的习惯"));
        }
    }

    @Test public void appControlToggleCardIsHorizontal() {
        try (ActivityController<AppControlSettingsActivity> controller =
                     Robolectric.buildActivity(AppControlSettingsActivity.class).setup()) {
            AppControlSettingsActivity activity = controller.get();
            View label = findText(activity.findViewById(android.R.id.content),
                    "开启应用管控与倒计时");
            assertNotNull(label);
            View copy = (View) label.getParent();
            View toggle = (View) copy.getParent();
            assertTrue(toggle instanceof LinearLayout);
            assertEquals("开关卡片必须横向排布，否则文字被挤成巨大空白",
                    LinearLayout.HORIZONTAL, ((LinearLayout) toggle).getOrientation());
        }
    }

    @Test public void appPickerShowsWaitingStateImmediately() {
        try (ActivityController<AppPickerActivity> controller =
                     Robolectric.buildActivity(AppPickerActivity.class).create()) {
            AppPickerActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            assertNotNull("进入页面即渲染标题", findText(root, "白名单应用"));
            assertNotNull("进入页面即显示加载中，不卡在原页面",
                    findText(root, "正在读取应用列表，请稍候…"));
        }
    }

    private static View findText(View root, String value) {
        if (root instanceof TextView
                && value.equals(((TextView) root).getText().toString())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findText(group.getChildAt(i), value);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static View findDesc(View root, String value) {
        if (value.equals(root.getContentDescription())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findDesc(group.getChildAt(i), value);
                if (found != null) return found;
            }
        }
        return null;
    }
}
