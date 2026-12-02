package io.iftech.healthreminder;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.app.NotificationCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * 锁屏任务卡：亮屏且处于锁屏状态时，把今天的任务与微习惯浮在锁屏上，
 * 点圈直接完成。窗口类型是 TYPE_APPLICATION_OVERLAY，需要悬浮窗权限；
 * vivo / iQOO 还需要单独打开「锁屏显示」。
 *
 * 息屏（AOD）那一层系统不给第三方碰，只做亮屏未解锁的锁屏界面。
 */
public final class LockScreenCardService extends Service {

    static final String PREF_ENABLED = "lock_screen_card_enabled";
    private static final String EXTRA_PREVIEW = "preview";
    /** 服务是否在跑，设置页和诊断页都要看。 */
    static volatile boolean RUNNING;
    /** 最近一次显示尝试的结果，诊断页直接显示。 */
    static String lastStatus = "还没试过";
    private static boolean previewRequested;
    private static final String CHANNEL_ID = "lock_screen_card";
    private static final int NOTIFICATION_ID = 4817;
    private static final int MAX_ROWS = 8;
    private static final int KIND_TASK = 1;
    private static final int KIND_HABIT = 2;

    private WindowManager windowManager;
    private LinearLayout card;
    private Handler handler;
    private BroadcastReceiver screenReceiver;
    /** 点过卡片右上角的 × 后，本次锁屏不再弹出；解锁后复位。 */
    private boolean dismissedUntilUnlock;

    static boolean isEnabled(Context context) {
        return ReminderSettings.prefs(context).getBoolean(PREF_ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        ReminderSettings.prefs(context).edit().putBoolean(PREF_ENABLED, enabled).apply();
        if (enabled) start(context);
        else stop(context);
    }

    /** 在解锁状态下立即显示 8 秒，用来确认悬浮窗本身能不能画出来。 */
    static void preview(Context context) {
        previewRequested = true;
        Intent intent = new Intent(context, LockScreenCardService.class).putExtra(EXTRA_PREVIEW, true);
        try {
            context.startForegroundService(intent);
        } catch (RuntimeException ignored) {
            try { context.startService(intent); } catch (RuntimeException ignoredAgain) { }
        }
    }

    static String status(Context context) {
        String applied = Settings.canDrawOverlays(context) ? "已授权" : "未授权";
        String running = RUNNING ? "运行中" : "未运行";
        return "开关：" + (isEnabled(context) ? "开" : "关")
                + "\n服务：" + running
                + "\n悬浮窗权限：" + applied
                + "\n最近一次：" + lastStatus;
    }

    static void start(Context context) {
        Intent intent = new Intent(context, LockScreenCardService.class);
        try {
            context.startForegroundService(intent);
        } catch (RuntimeException ignored) {
            try { context.startService(intent); } catch (RuntimeException ignoredAgain) { }
        }
    }

    static void stop(Context context) {
        try { context.stopService(new Intent(context, LockScreenCardService.class)); }
        catch (RuntimeException ignored) { }
    }

    @Override public void onCreate() {
        super.onCreate();
        RUNNING = true;
        LockCardNotification.cancel(this);
        ReminderDebug.note(this, "锁屏任务卡服务启动");
        handler = new Handler(Looper.getMainLooper());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
        if (!isEnabled(this) && !previewRequested) {
            stopSelf();
            return;
        }
        screenReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String action = intent == null ? "" : intent.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                    hideCard();
                } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                    dismissedUntilUnlock = false;
                    hideCard();
                } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                    scheduleShow();
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screenReceiver, filter);
        scheduleShow();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        boolean preview = intent != null && intent.getBooleanExtra(EXTRA_PREVIEW, false);
        if (preview) {
            previewRequested = false;
            lastStatus = "预览：手动显示 8 秒";
            showCard();
            if (handler != null) handler.postDelayed(() -> {
                hideCard();
                if (!isEnabled(this)) stopSelf();
            }, 8000);
            return isEnabled(this) ? START_STICKY : START_NOT_STICKY;
        }
        if (!isEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        scheduleShow();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        if (screenReceiver != null) {
            try { unregisterReceiver(screenReceiver); } catch (IllegalArgumentException ignored) { }
            screenReceiver = null;
        }
        hideCard();
        RUNNING = false;
        ReminderDebug.note(this, "锁屏任务卡服务停止");
        if (handler != null) handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    // ------------------------------------------------------------ 显示与收起

    private void scheduleShow() {
        if (handler == null) return;
        handler.postDelayed(this::showCardIfLocked, 500);
        handler.postDelayed(this::showCardIfLocked, 1600);
    }

    private void showCardIfLocked() {
        if (dismissedUntilUnlock || !isEnabled(this)) return;
        if (!Settings.canDrawOverlays(this)) {
            setStatus("锁屏时未显示：没有悬浮窗权限");
            return;
        }
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (keyguard == null || !keyguard.isKeyguardLocked()) {
            setStatus("亮屏但没锁屏，不显示");
            hideCard();
            return;
        }
        showCard();
    }

    /** 状态只在变化时写日志，避免每次亮屏都刷一行。 */
    private void setStatus(String value) {
        if (value.equals(lastStatus)) return;
        lastStatus = value;
        ReminderDebug.note(this, value);
    }

    private void showCard() {
        if (windowManager == null) return;
        if (card == null) {
            LinearLayout created = new LinearLayout(this);
            created.setOrientation(LinearLayout.VERTICAL);
            created.setPadding(dp(18), dp(15), dp(18), dp(12));
            created.setBackground(round(0xF7FFFFFF, 22));
            created.setElevation(dp(8));
            int width = getResources().getDisplayMetrics().widthPixels - dp(36);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    Math.max(dp(200), width),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            params.y = dp(96);
            try {
                windowManager.addView(created, params);
            } catch (RuntimeException error) {
                card = null;
                setStatus("添加悬浮窗失败：" + error.getClass().getSimpleName());
                ReminderDebug.note(this, "悬浮窗添加失败 " + error);
                return;
            }
            card = created;
            setStatus("已显示在锁屏上");
        }
        rebuild();
    }

    private void hideCard() {
        if (card == null || windowManager == null) return;
        try { windowManager.removeView(card); } catch (RuntimeException ignored) { }
        card = null;
    }

    // ------------------------------------------------------------ 卡片内容

    private void rebuild() {
        if (card == null) return;
        card.removeAllViews();

        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<Item> items = collect(dayStart);
        int pending = 0;
        for (Item item : items) if (!item.done) pending++;

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text("●", 10, UiPalette.ACCENT, false));
        String heading = pending == 0
                ? (items.isEmpty() ? "今天没有任务" : "今天全部完成")
                : "今天 · 还剩 " + pending + " 件";
        TextView title = text(heading, 14, UiPalette.INK, true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1f);
        titleParams.leftMargin = dp(7);
        header.addView(title, titleParams);
        TextView close = text("×", 20, UiPalette.MUTED, false);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(10), 0, 0, 0);
        close.setContentDescription("收起任务卡");
        close.setOnClickListener(v -> {
            dismissedUntilUnlock = true;
            hideCard();
        });
        header.addView(close);
        card.addView(header);

        if (items.isEmpty()) {
            TextView empty = text("去任务页加一件吧", 12, UiPalette.MUTED, false);
            LinearLayout.LayoutParams emptyParams = new LinearLayout.LayoutParams(-1, -2);
            emptyParams.topMargin = dp(8);
            card.addView(empty, emptyParams);
            return;
        }

        List<Item> ordered = new ArrayList<>();
        for (Item item : items) if (!item.done) ordered.add(item);
        for (Item item : items) if (item.done) ordered.add(item);
        int shown = Math.min(ordered.size(), MAX_ROWS);
        for (int i = 0; i < shown; i++) card.addView(row(ordered.get(i)));
        if (ordered.size() > shown) {
            TextView more = text("还有 " + (ordered.size() - shown) + " 件", 12, UiPalette.MUTED, false);
            LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(-1, -2);
            moreParams.topMargin = dp(4);
            card.addView(more, moreParams);
        }
    }

    private List<Item> collect(long dayStart) {
        List<Item> items = new ArrayList<>();
        for (ReminderSettings.Rule task : Tasks.forDay(this, dayStart)) {
            Item item = new Item();
            item.kind = KIND_TASK;
            item.id = task.id;
            item.title = task.title;
            item.done = ReminderSettings.completedAt(this, task.id, dayStart) > 0L;
            items.add(item);
        }
        for (Habits.Habit habit : Habits.todayScheduled(this)) {
            Item item = new Item();
            item.kind = KIND_HABIT;
            item.id = habit.id;
            item.title = habit.title;
            item.done = Habits.isCompletedToday(this, habit.id, dayStart);
            items.add(item);
        }
        return items;
    }

    private View row(final Item item) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(44));
        row.setPadding(0, dp(5), 0, dp(5));

        TextView circle = text(item.done ? "✓" : "", 11,
                item.done ? 0xffffffff : UiPalette.DISABLED, true);
        circle.setGravity(Gravity.CENTER);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(item.done ? UiPalette.ACCENT : 0x00000000);
        if (!item.done) shape.setStroke(dp(2), UiPalette.DISABLED);
        circle.setBackground(shape);
        row.addView(circle, new LinearLayout.LayoutParams(dp(22), dp(22)));

        TextView label = text(item.title, 15, item.done ? UiPalette.MUTED : UiPalette.INK, false);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        if (item.done) {
            label.setPaintFlags(label.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        }
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1f);
        labelParams.leftMargin = dp(11);
        row.addView(label, labelParams);

        row.setOnClickListener(v -> toggle(item));
        return row;
    }

    // ------------------------------------------------------------ 勾选

    private void toggle(Item item) {
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        if (item.kind == KIND_TASK) {
            ReminderSettings.Rule task = ReminderSettings.ruleById(this, item.id);
            if (task == null) {
                rebuild();
                return;
            }
            if (item.done) {
                for (ReminderSettings.Rule sub : Subtasks.of(this, task.id)) {
                    if (Subtasks.doneToday(this, task.id, sub.title, dayStart)) {
                        Subtasks.toggleQuiet(this, task.id, sub.title, true, dayStart);
                    }
                }
                ReminderRecord.deleteCompletion(this, task.module, task.title, dayStart);
                ReminderSettings.unmarkCompleted(this, task.id);
            } else {
                for (ReminderSettings.Rule sub : Subtasks.of(this, task.id)) {
                    if (!Subtasks.doneToday(this, task.id, sub.title, dayStart)) {
                        Subtasks.toggleQuiet(this, task.id, sub.title, false, dayStart);
                    }
                }
                long now = System.currentTimeMillis();
                ReminderRecord.finish(this, java.util.UUID.randomUUID().toString(), task.title,
                        ReminderRecord.KIND_DONE, now, now, "锁屏任务卡勾选", task.module);
                ReminderSettings.markCompleted(this, task.id, Math.max(1, task.dailyTarget));
            }
        } else {
            Habits.toggleCompletion(this, item.id, dayStart, !item.done);
        }
        rebuild();
    }

    // ------------------------------------------------------------ 通知与工具

    private void createChannel() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "锁屏任务卡", NotificationManager.IMPORTANCE_MIN);
        channel.setDescription("锁屏任务卡在后台运行时使用");
        channel.setShowBadge(false);
        channel.setSound(null, null);
        channel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, TaskActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle("锁屏任务卡已开启")
                .setContentText("锁屏亮起时会显示今天的任务")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setOngoing(true)
                .setShowWhen(false)
                .setContentIntent(pending)
                .build();
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setColor(color);
        return drawable;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class Item {
        int kind;
        int id;
        String title;
        boolean done;
    }
}
