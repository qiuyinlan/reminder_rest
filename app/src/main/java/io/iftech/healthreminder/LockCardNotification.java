package io.iftech.healthreminder;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Paint;
import android.os.Build;
import android.widget.RemoteViews;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * 锁屏任务卡：用常驻通知承载今天的任务。
 *
 * 为什么不用悬浮窗：系统不允许第三方窗口盖在锁屏上面，但通知本身是允许上锁屏的
 * （酷狗锁屏上那些控件就是媒体通知）。所以把任务放进通知，展开后每一行都能点。
 */
final class LockCardNotification {

    static final String PREF_ENABLED = "lock_screen_card_enabled";
    private static final String CHANNEL_ID = "lock_card";
    private static final int NOTIFICATION_ID = 4817;
    private static final int MAX_ROWS = 4;

    private static final int[] ROW_IDS = {
            R.id.lock_card_row1, R.id.lock_card_row2, R.id.lock_card_row3, R.id.lock_card_row4};
    private static final int[] CIRCLE_IDS = {
            R.id.lock_card_circle1, R.id.lock_card_circle2, R.id.lock_card_circle3, R.id.lock_card_circle4};
    private static final int[] TASK_IDS = {
            R.id.lock_card_task1, R.id.lock_card_task2, R.id.lock_card_task3, R.id.lock_card_task4};

    private LockCardNotification() { }

    static boolean isEnabled(Context context) {
        return ReminderSettings.prefs(context).getBoolean(PREF_ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        ReminderSettings.prefs(context).edit().putBoolean(PREF_ENABLED, enabled).apply();
        if (enabled) refresh(context);
        else cancel(context);
    }

    static void cancel(Context context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
    }

    /** 重新算一遍今天的事项，刷新通知。没开或没有通知权限就直接返回。 */
    static void refresh(Context context) {
        if (!isEnabled(context)) {
            cancel(context);
            return;
        }
        NotificationManagerCompat manager = NotificationManagerCompat.from(context);
        if (!manager.areNotificationsEnabled()) return;
        createChannel(context);

        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<Item> items = collect(context, dayStart);
        int pending = 0;
        for (Item item : items) if (!item.done) pending++;

        List<Item> ordered = new ArrayList<>();
        for (Item item : items) if (!item.done) ordered.add(item);
        for (Item item : items) if (item.done) ordered.add(item);

        String title = pending == 0
                ? (items.isEmpty() ? "今天没有任务" : "今天全部完成")
                : "今天 · 还剩 " + pending + " 件";

        RemoteViews collapsed = new RemoteViews(context.getPackageName(), R.layout.lock_card_notification);
        collapsed.setTextViewText(R.id.lock_card_title, title);
        collapsed.setTextViewText(R.id.lock_card_count,
                items.isEmpty() ? "去任务页加一件吧" : "展开通知可以直接勾选");

        RemoteViews big = new RemoteViews(context.getPackageName(), R.layout.lock_card_notification_big);
        big.setTextViewText(R.id.lock_card_title, title);
        for (int i = 0; i < MAX_ROWS; i++) {
            if (i >= ordered.size()) {
                big.setViewVisibility(ROW_IDS[i], android.view.View.GONE);
                continue;
            }
            Item item = ordered.get(i);
            big.setViewVisibility(ROW_IDS[i], android.view.View.VISIBLE);
            big.setTextViewText(TASK_IDS[i], item.title);
            big.setTextViewText(CIRCLE_IDS[i], item.done ? "✓" : "");
            big.setTextColor(CIRCLE_IDS[i], item.done ? 0xffffffff : UiPalette.DISABLED);
            big.setInt(CIRCLE_IDS[i], "setBackgroundResource",
                    item.done ? R.drawable.lock_card_circle_on : R.drawable.lock_card_circle_off);
            big.setTextColor(TASK_IDS[i], item.done ? UiPalette.MUTED : UiPalette.INK);
            big.setInt(TASK_IDS[i], "setPaintFlags",
                    item.done ? (Paint.STRIKE_THRU_TEXT_FLAG | Paint.ANTI_ALIAS_FLAG) : Paint.ANTI_ALIAS_FLAG);
            big.setOnClickPendingIntent(ROW_IDS[i], toggleIntent(context, item));
        }
        if (ordered.size() > MAX_ROWS) {
            big.setTextViewText(R.id.lock_card_footer, "还有 " + (ordered.size() - MAX_ROWS) + " 件 · 打开任务页看全部");
        } else {
            big.setTextViewText(R.id.lock_card_footer, "打开任务页 · 看全部");
        }

        Intent open = new Intent(context, TaskActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent openIntent = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle(title)
                .setContentText("锁屏上展开可以直接勾选")
                .setCustomContentView(collapsed)
                .setCustomBigContentView(big)
                .setStyle(new NotificationCompat.DecoratedCustomViewStyle())
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(openIntent);

        try {
            manager.notify(NOTIFICATION_ID, builder.build());
        } catch (SecurityException ignored) {
            // 通知权限被收回：下次打开页面会再引导
        }
    }

    private static PendingIntent toggleIntent(Context context, Item item) {
        Intent intent = new Intent(context, LockCardActionReceiver.class)
                .setAction(LockCardActionReceiver.ACTION_TOGGLE)
                .putExtra("kind", item.kind)
                .putExtra("id", item.id);
        int requestCode = item.kind * 100000 + item.id;
        return PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static List<Item> collect(Context context, long dayStart) {
        List<Item> items = new ArrayList<>();
        for (ReminderSettings.Rule task : Tasks.forDay(context, dayStart)) {
            Item item = new Item();
            item.kind = LockCardActions.KIND_TASK;
            item.id = task.id;
            item.title = task.title;
            item.done = ReminderSettings.completedAt(context, task.id, dayStart) > 0L;
            items.add(item);
        }
        for (Habits.Habit habit : Habits.todayScheduled(context)) {
            Item item = new Item();
            item.kind = LockCardActions.KIND_HABIT;
            item.id = habit.id;
            item.title = habit.title;
            item.done = Habits.isCompletedToday(context, habit.id, dayStart);
            items.add(item);
        }
        return items;
    }

    private static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "锁屏任务卡", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("锁屏上显示今天的任务，可以直接勾选");
        channel.setShowBadge(false);
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.setLockscreenVisibility(NotificationCompat.VISIBILITY_PUBLIC);
        manager.createNotificationChannel(channel);
    }

    private static final class Item {
        int kind;
        int id;
        String title;
        boolean done;
    }
}
