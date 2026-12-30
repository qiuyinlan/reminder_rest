package io.iftech.healthreminder;

import android.app.Notification;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNotificationManager;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TaskReminderModeTest {

    @org.junit.Before public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        for (String name : new String[]{"reminder_settings", "health_records",
                "task_progress", "single_reminders", "lock_screen_card"}) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    @Test public void defaultIsLockCardAndSwitchingToNotificationDisablesCard() {
        Context context = RuntimeEnvironment.getApplication();
        assertEquals(TaskReminderMode.LOCK_CARD, TaskReminderMode.get(context));
        assertFalse(TaskReminderMode.isNotification(context));

        LockScreenCardService.setEnabled(context, true);
        LockCardNotification.setEnabled(context, true);
        TaskReminderMode.apply(context, TaskReminderMode.NOTIFICATION);
        assertTrue(TaskReminderMode.isNotification(context));
        assertFalse(LockScreenCardService.isEnabled(context));
        assertFalse(LockCardNotification.isEnabled(context));

        TaskReminderMode.apply(context, TaskReminderMode.LOCK_CARD);
        assertFalse(TaskReminderMode.isNotification(context));
    }

    @Test public void promptOnlyPicksUnfinishedTasksAndFormatsQuestion() {
        Context context = RuntimeEnvironment.getApplication();
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        assertNull(TaskReminderPrompt.randomPending(context, dayStart, new Random(1)));

        ReminderSettings.Rule done = FocusStore.createTaskRule(context, "已经收尾");
        ReminderSettings.Rule pending = FocusStore.createTaskRule(context, "整理资料");
        ReminderRecord.finish(context, "a", done.title, ReminderRecord.KIND_DONE,
                dayStart + 1000, dayStart + 1000, "test", ReminderSettings.MODULE_TASK);
        ReminderSettings.markCompleted(context, done.id, 1);

        for (int seed = 0; seed < 20; seed++) {
            TaskReminderPrompt.Pick picked =
                    TaskReminderPrompt.randomPending(context, dayStart, new Random(seed));
            assertNotNull(picked);
            assertEquals(pending.id, picked.taskId);
            assertEquals("整理资料完成了没有？", TaskReminderPrompt.message(picked.title));
        }

        TaskReminderPrompt.complete(context, pending.id, dayStart);
        assertNull(TaskReminderPrompt.randomPending(context, dayStart, new Random(1)));
        assertTrue(ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK,
                "整理资料", dayStart));
    }

    @Test public void notificationModePostsPlainNotificationWithDoneAction() {
        Context context = RuntimeEnvironment.getApplication();
        org.robolectric.shadows.ShadowApplication.getInstance().grantPermissions(
                android.Manifest.permission.POST_NOTIFICATIONS);
        ReminderSettings.Rule overview = ReminderSettings.Rule.withIntervalSeconds(
                ReminderSettings.nextRuleId(context), "任务总览", 9 * 60, 21 * 60,
                30 * 60, 9999, true, true).withModule(ReminderSettings.MODULE_TASK_ALL);
        ReminderSettings.upsertRule(context, overview);
        ReminderSettings.Rule task = FocusStore.createTaskRule(context, "背单词");
        TaskReminderMode.apply(context, TaskReminderMode.NOTIFICATION);
        android.app.NotificationManager nm =
                (android.app.NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.cancelAll();
        ShadowNotificationManager manager = org.robolectric.Shadows.shadowOf(nm);

        ReminderReceiver.post(context, "任务总览", overview.id);

        Notification posted = manager.getNotification(TaskReminderActionReceiver.NOTIFICATION_ID);
        assertNotNull(posted);
        assertEquals("任务提醒", posted.extras.getString(Notification.EXTRA_TITLE));
        assertEquals("背单词完成了没有？", posted.extras.getString(Notification.EXTRA_TEXT));
        assertNull("通知提醒不挂全屏 Intent", posted.fullScreenIntent);
        assertEquals(1, posted.actions.length);
        assertEquals("完成了", posted.actions[0].title);

        // 点「完成了」后，任务进入完成记录，不再有可追问的任务
        android.content.Intent doneIntent = org.robolectric.Shadows.shadowOf(posted.actions[0].actionIntent)
                .getSavedIntent();
        new TaskReminderActionReceiver().onReceive(context, doneIntent);
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        assertTrue(ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK,
                task.title, dayStart));
        assertNull(TaskReminderPrompt.randomPending(context, dayStart, new Random(1)));
        assertNull(manager.getNotification(TaskReminderActionReceiver.NOTIFICATION_ID));

        // 单个任务的定时提醒在通知模式下也不再弹全屏，同样只发追问通知
        ReminderSettings.Rule second = FocusStore.createTaskRule(context, "背 20 个单词");
        ReminderSettings.upsertRule(context, second.withEnabled(true));
        second = ReminderSettings.ruleById(context, second.id);
        ReminderReceiver.post(context, second.title, second.id);
        Notification single = manager.getNotification(TaskReminderActionReceiver.NOTIFICATION_ID);
        assertNotNull(single);
        assertEquals("背 20 个单词完成了没有？", single.extras.getString(Notification.EXTRA_TEXT));
        assertNull(single.fullScreenIntent);
    }
}
