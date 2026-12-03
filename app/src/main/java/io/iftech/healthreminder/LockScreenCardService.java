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
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

/**
 * 锁屏任务卡的后台服务：亮屏且没解锁时，用「全屏通知」把 LockScreenTaskActivity 拉到锁屏上。
 *
 * 不用悬浮窗：预览能看到，但锁屏上会被系统挡住；全屏 Activity（霸屏同一套机制）才能盖住锁屏。
 */
public final class LockScreenCardService extends Service {

    static final String PREF_ENABLED = "lock_screen_card_enabled";
    static final int LAUNCH_NOTIFICATION_ID = 4819;
    private static final int FOREGROUND_ID = 4817;
    private static final String CHANNEL_IDLE = "lock_screen_card";
    private static final String CHANNEL_LAUNCH = "lock_screen_card_launch";
    private static final String EXTRA_PREVIEW = "preview";

    /** 服务是否在跑，设置页和诊断页都要看。 */
    static volatile boolean RUNNING;
    /** 最近一次显示尝试的结果，诊断页直接显示。 */
    static String lastStatus = "还没试过";
    private static boolean previewRequested;

    private Handler handler;
    private BroadcastReceiver screenReceiver;

    static boolean isEnabled(Context context) {
        return ReminderSettings.prefs(context).getBoolean(PREF_ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        ReminderSettings.prefs(context).edit().putBoolean(PREF_ENABLED, enabled).apply();
        if (enabled) start(context);
        else stop(context);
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
        try {
            context.stopService(new Intent(context, LockScreenCardService.class));
        } catch (RuntimeException ignored) { }
        cancelLaunch(context);
    }

    /** 预览：直接打开卡片页，不依赖锁屏。 */
    static void preview(Context context) {
        previewRequested = true;
        Intent intent = new Intent(context, LockScreenTaskActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            context.startActivity(intent);
            lastStatus = "预览：已打开（解锁状态也能看）";
        } catch (RuntimeException error) {
            lastStatus = "预览打不开：" + error.getClass().getSimpleName();
        }
        try {
            context.startService(new Intent(context, LockScreenCardService.class));
        } catch (RuntimeException ignored) { }
    }

    /** Android 14 起全屏通知要单独授权，没有就退化成普通通知。 */
    static boolean canUseFullScreen(Context context) {
        if (android.os.Build.VERSION.SDK_INT < 34) return true;
        NotificationManager manager = (NotificationManager) context.getSystemService(NOTIFICATION_SERVICE);
        return manager != null && manager.canUseFullScreenIntent();
    }

    static String status(Context context) {
        String running = RUNNING ? "运行中" : "未运行";
        boolean fullScreen = canUseFullScreen(context);
        boolean notify = NotificationManagerCompat.from(context).areNotificationsEnabled();
        return "开关：" + (isEnabled(context) ? "开" : "关")
                + "\n通知权限：" + (notify ? "有" : "没有")
                + "\n服务：" + running
                + "\n全屏通知权限：" + (fullScreen ? "有" : "没有（去系统设置打开）")
                + "\n悬浮窗权限：" + (Settings.canDrawOverlays(context) ? "已授权" : "未授权（不影响卡片）")
                + "\n最近一次：" + lastStatus;
    }

    static void cancelLaunch(Context context) {
        try {
            NotificationManager manager = (NotificationManager) context.getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) manager.cancel(LAUNCH_NOTIFICATION_ID);
        } catch (RuntimeException ignored) { }
    }

    @Override public void onCreate() {
        super.onCreate();
        RUNNING = true;
        handler = new Handler(Looper.getMainLooper());
        createChannels();
        startForeground(FOREGROUND_ID, idleNotification());
        ReminderDebug.note(this, "锁屏任务卡服务启动");
        if (!isEnabled(this) && !previewRequested) {
            stopSelf();
            return;
        }
        screenReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String action = intent == null ? "" : intent.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(action) || Intent.ACTION_USER_PRESENT.equals(action)) {
                    cancelLaunch(LockScreenCardService.this);
                } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                    scheduleCheck();
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screenReceiver, filter);
        scheduleCheck();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        previewRequested = false;
        if (!isEnabled(this)) {
            if (intent == null || !intent.getBooleanExtra(EXTRA_PREVIEW, false)) {
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        scheduleCheck();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        if (screenReceiver != null) {
            try { unregisterReceiver(screenReceiver); } catch (IllegalArgumentException ignored) { }
            screenReceiver = null;
        }
        RUNNING = false;
        cancelLaunch(this);
        if (handler != null) handler.removeCallbacksAndMessages(null);
        ReminderDebug.note(this, "锁屏任务卡服务停止");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    private void scheduleCheck() {
        if (handler == null) return;
        // 亮屏广播到锁屏状态真正可用之间有时会有延迟，不能只检查一次。
        // 尤其是部分厂商系统，700/1800ms 时 Keyguard 仍会暂时返回未锁定。
        handler.postDelayed(this::checkLocked, 700);
        handler.postDelayed(this::checkLocked, 1800);
        handler.postDelayed(this::checkLocked, 3200);
        handler.postDelayed(this::checkLocked, 5000);
    }

    private void checkLocked() {
        if (!isEnabled(this)) return;
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (keyguard == null || !keyguard.isKeyguardLocked()) {
            setStatus("亮屏但没锁屏，不弹卡片");
            cancelLaunch(this);
            return;
        }
        launchCard();
    }

    private void launchCard() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        Intent open = new Intent(this, LockScreenTaskActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("from_lock_card", true);
        PendingIntent pending = PendingIntent.getActivity(this, 7301, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        boolean fullScreen = android.os.Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent();
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_LAUNCH)
                .setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle("今天的任务")
                .setContentText("点开直接勾选")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(pending)
                .setFullScreenIntent(pending, true)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setTimeoutAfter(8000L);
        try {
            manager.notify(LAUNCH_NOTIFICATION_ID, builder.build());
            setStatus(fullScreen ? "锁屏中，已用全屏通知拉起卡片" : "锁屏中，但没有全屏通知权限，只发了一条通知");
        } catch (SecurityException error) {
            setStatus("发通知被拒：" + error.getClass().getSimpleName());
        }
    }

    /** 状态只在变化时写日志，避免每次亮屏都刷一行。 */
    private void setStatus(String value) {
        if (value.equals(lastStatus)) return;
        lastStatus = value;
        ReminderDebug.note(this, value);
    }

    private void createChannels() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel idle = new NotificationChannel(
                CHANNEL_IDLE, "锁屏任务卡", NotificationManager.IMPORTANCE_MIN);
        idle.setDescription("锁屏任务卡在后台运行");
        idle.setShowBadge(false);
        idle.setSound(null, null);
        idle.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        manager.createNotificationChannel(idle);

        NotificationChannel launch = new NotificationChannel(
                CHANNEL_LAUNCH, "锁屏任务卡弹出", NotificationManager.IMPORTANCE_HIGH);
        launch.setDescription("亮屏时把任务卡拉到锁屏上");
        launch.setShowBadge(false);
        launch.setSound(null, null);
        launch.enableVibration(false);
        launch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        manager.createNotificationChannel(launch);
    }

    private Notification idleNotification() {
        Intent open = new Intent(this, TaskActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL_IDLE)
                .setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle("锁屏任务卡已开启")
                .setContentText("锁屏亮起时显示今天的任务")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setOngoing(true)
                .setShowWhen(false)
                .setContentIntent(pending)
                .build();
    }
}
