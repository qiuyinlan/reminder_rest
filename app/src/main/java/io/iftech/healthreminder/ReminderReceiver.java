package io.iftech.healthreminder;

import android.Manifest;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.app.KeyguardManager;
import android.os.PowerManager;
import android.provider.Settings;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

public final class ReminderReceiver extends BroadcastReceiver {
    private static final String CHANNEL_ID = "health_breaks_v3";
    private static final String ACTION_STOP_ALARM_VIBRATION = "io.iftech.healthreminder.STOP_ALARM_VIBRATION";
    private static final String TAG = "HealthReminderAlarm";
    private static final long SLEEP_NAG_INTERVAL_MS = 5 * 60_000L;
    private static final int SLEEP_NAG_INTERVAL_MINUTES = 5;
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && ACTION_STOP_ALARM_VIBRATION.equals(intent.getAction())) {
            Log.i(TAG, "stopAlarm action received");
            stopAlarmVibration(context, "notification dismissed");
            return;
        }
        boolean snooze = intent != null && intent.getBooleanExtra("snooze", false);
        int receivedRuleId = intent == null ? -1 : intent.getIntExtra("rule_id", -1);
        if (receivedRuleId == ReminderSettings.ROUTINE_SLEEP_ID && SleepReminderWindow.suppress(context)) {
            ReminderScheduler.cancelSnooze(context, receivedRuleId);
            scheduleNextSafely(context, receivedRuleId);
            return;
        }
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        KeyguardManager keyguard = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        boolean keyguardLocked = keyguard != null && keyguard.isKeyguardLocked();
        boolean screenWasOff = ReminderScheduler.screenWasOffForAlarm(context);
        ReminderDebug.note(context, "收到闹钟 rule=" + receivedRuleId + " snooze=" + snooze
                + " action=" + (intent == null ? "" : intent.getStringExtra("action"))
                + " enabled=" + ReminderSettings.enabled(context)
                + " screenOffAlarm=" + ReminderSettings.screenOffAlarm(context)
                + " interactive=" + (power == null || power.isInteractive())
                + " keyguard=" + keyguardLocked);
        if (intent != null && intent.getExtras() != null) {
            StringBuilder extras = new StringBuilder();
            for (String key : intent.getExtras().keySet()) {
                if ("rule_id".equals(key) || "action".equals(key) || "snooze".equals(key)) continue;
                Object value = intent.getExtras().get(key);
                if (value == null || value instanceof android.os.Bundle) continue;
                if (extras.length() > 0) extras.append(' ');
                extras.append(key).append('=').append(value);
            }
            if (extras.length() > 0) ReminderDebug.note(context, "  闹钟参数 " + extras);
        }
        Log.i(TAG, "received snooze=" + snooze + " rule=" + receivedRuleId
                + " enabled=" + ReminderSettings.enabled(context)
                + " screenOffAlarm=" + ReminderSettings.screenOffAlarm(context)
                + " interactive=" + (power == null || power.isInteractive())
                + " keyguardLocked=" + keyguardLocked + " screenWasOff=" + screenWasOff);
        if (snooze) {
            if (!ReminderSettings.enabled(context)) return;
            String action = intent.getStringExtra("action");
            int ruleId = receivedRuleId;
            if (!hasEnabledRule(context, ruleId, action)) return;
            if (shouldSkipWhileScreenOff(context)) {
                Log.i(TAG, "snooze skipped while screen is off; pausing schedule");
                ReminderScheduler.pauseForScreenOff(context);
                return;
            }
            ReminderScheduler.consumeSnooze(context, ruleId);
            if (intent.getBooleanExtra("resume_schedule", false) && ruleId >= 0) {
                scheduleNextSafely(context, ruleId);
            }
            postSafely(context, action, ruleId);
            return;
        }
        if (!ReminderSettings.enabled(context)) return;
        int ruleId = receivedRuleId;
        ReminderSettings.Rule rule = null;
        for (ReminderSettings.Rule candidate : ReminderSettings.scheduledRules(context)) {
            if (candidate.id == ruleId && ReminderSettings.active(context, candidate)) { rule = candidate; break; }
        }
        if (rule == null) {
            Log.w(TAG, "ignored alarm with no enabled rule=" + ruleId);
            ReminderDebug.note(context, "忽略闹钟：rule=" + ruleId + " 已删除或已关闭，action="
                    + (intent == null ? "" : intent.getStringExtra("action")));
            return;
        }
        if (!ReminderSettings.schedulesAlarm(rule)) {
            // 遗留规则（如已删掉的卡片提醒）没有界面入口，不能再弹。
            Log.i(TAG, "ignored alarm from legacy module=" + rule.module + " rule=" + ruleId);
            ReminderDebug.note(context, "忽略闹钟：rule=" + ruleId + " title=" + rule.title
                    + " module=" + rule.module + " 没有提醒入口，已取消");
            ReminderSettings.deleteRule(context, ruleId);
            return;
        }
        // 睡眠到点自动进入拦截：即使息屏没开「息屏闹钟」也要生效，
        // 否则 22:00 息屏时闹钟被暂停，亮屏后固定时间规则会直接跳到明天。
        if (rule.id == ReminderSettings.ROUTINE_SLEEP_ID && SleepMode.autoStart(context)) {
            scheduleNextSafely(context, rule.id);
            ReminderDebug.note(context, "睡眠开始时间到，自动进入拦截");
            Log.i(TAG, "auto sleep block started rule=" + rule.id);
            return;
        }
        if (!rule.isRestModule() && shouldSkipWhileScreenOff(context)) {
            Log.i(TAG, "rule skipped while screen is off; pausing schedule rule=" + ruleId);
            ReminderScheduler.pauseForScreenOff(context);
            return;
        }
        boolean fixedWindow = rule.specificTimeMode || rule.isTaskAllModule() || rule.isReviewModule();
        if (ReminderSettings.usageOnly(context) && !fixedWindow && !rule.isRestModule()) {
            long recent = UsageAccess.recentMillis(context, System.currentTimeMillis() - rule.intervalSeconds * 1_000L, System.currentTimeMillis());
            if (recent == 0) {
                scheduleNextSafely(context, rule.id);
                return;
            }
        }
        if (ReminderSettings.screenOffAlarm(context)
                && ((power == null || !power.isInteractive()) || keyguardLocked || screenWasOff)) {
            ReminderScheduler.beginScreenOffAlarmSession(context, rule.id);
            ReminderScheduler.clearScreenOffMarker(context);
            Log.i(TAG, "screen-off alarm session started rule=" + rule.id);
        }
        scheduleNextSafely(context, rule.id);
        if (rule.isTaskAllModule() && allTasksDone(context)) {
            // 今日任务都做完了，不再弹总览页，下一个闹钟照常排。
            ReminderDebug.note(context, "总览提醒跳过：今日任务已全部完成 rule=" + rule.id);
            return;
        }
        postSafely(context, rule.title, rule.id);
    }

    private static void scheduleNextSafely(Context context, int ruleId) {
        try {
            ReminderScheduler.scheduleNext(context, ruleId);
            Log.i(TAG, "next alarm scheduled rule=" + ruleId
                    + " at=" + ReminderScheduler.scheduledAt(context, ruleId));
        } catch (RuntimeException error) {
            Log.e(TAG, "unable to schedule next alarm rule=" + ruleId, error);
        }
    }

    /** 今天任务是否全部完成；总览提醒看任务清单本身，不看任务单独的提醒开关。 */
    private static boolean allTasksDone(Context context) {
        boolean hasTask = false;
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        for (ReminderSettings.Rule task : Tasks.today(context)) {
            hasTask = true;
            if (!ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK, task.title, dayStart)) return false;
        }
        return hasTask;
    }

    private static void postSafely(Context context, String action, int ruleId) {
        try {
            post(context, action, ruleId);
        } catch (RuntimeException error) {
            Log.e(TAG, "unable to post reminder rule=" + ruleId, error);
        }
    }

    /** 睡前提醒没确认就每 5 分钟补响一次；确认进入睡眠会话或超出睡眠窗口后停止。 */
    private static void scheduleSleepNag(Context context, ReminderSettings.Rule rule) {
        long now = System.currentTimeMillis();
        long end = SleepReminderWindow.endAt(context, now);
        if (end <= 0 || SleepMode.active(context)) return;
        if (now + SLEEP_NAG_INTERVAL_MS >= end) return;
        ReminderScheduler.scheduleSnooze(context, SLEEP_NAG_INTERVAL_MINUTES, rule.title, rule.id);
        ReminderDebug.note(context, "睡眠提醒未确认，5 分钟后再补响");
    }

    private static boolean hasEnabledRule(Context context, int ruleId, String action) {
        for (ReminderSettings.Rule rule : ReminderSettings.scheduledRules(context)) {
            if (!ReminderSettings.active(context, rule)) continue;
            if (ruleId >= 0 ? rule.id == ruleId : rule.title.equals(action)) return true;
        }
        return false;
    }

    private static boolean shouldSkipWhileScreenOff(Context context) {
        if (ReminderSettings.screenOffAlarm(context)) return false;
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return power != null && !power.isInteractive();
    }

    static void post(Context context, String action, int ruleId) {
        if (ruleId == ReminderSettings.ROUTINE_SLEEP_ID && SleepReminderWindow.suppress(context)) return;
        // The alarm may already have been delivered while the user deleted the
        // rule. Re-check persistence before opening any notification or overlay.
        ReminderSettings.Rule currentRule = null;
        for (ReminderSettings.Rule candidate : ReminderSettings.scheduledRules(context)) {
            if (candidate.id == ruleId && ReminderSettings.active(context, candidate)) {
                currentRule = candidate;
                break;
            }
        }
        if (currentRule == null) {
            Log.i(TAG, "skip post for removed or disabled rule=" + ruleId);
            ReminderDebug.note(context, "跳过提醒：rule=" + ruleId + " 已删除或已关闭，action=" + action);
            ReminderScheduler.cancelRule(context, ruleId);
            return;
        }
        if (!ReminderSettings.schedulesAlarm(currentRule)) {
            Log.i(TAG, "skip post for legacy module=" + currentRule.module + " rule=" + ruleId);
            ReminderDebug.note(context, "跳过提醒：rule=" + ruleId + " module=" + currentRule.module
                    + " 没有提醒入口，已删除规则");
            ReminderSettings.deleteRule(context, ruleId);
            return;
        }
        if (SingleReminder.isDoneToday(context, currentRule)) {
            ReminderScheduler.cancelSnooze(context, ruleId);
            ReminderScheduler.resetNext(context, ruleId);
            scheduleNextSafely(context, ruleId);
            return;
        }
        if ((currentRule.isTaskAllModule() || currentRule.isTaskModule())
                && TaskReminderMode.isNotification(context)) {
            postTaskPromptNotification(context);
            return;
        }
        // 闹钟里带的标题可能来自很早以前的规则（删除后 id 被回收/单次闹钟残留），
        // 以当前规则为准，避免弹出已经删掉的任务名。
        if (action != null && !action.equals(currentRule.title)) {
            ReminderDebug.note(context, "标题不一致 rule=" + ruleId + " 闹钟里=" + action
                    + " 当前规则=" + currentRule.title + "，以当前规则为准");
            action = currentRule.title;
        }
        if (ruleId == ReminderSettings.ROUTINE_SLEEP_ID) {
            SleepReminderWindow.watch(context);
            scheduleSleepNag(context, currentRule);
        }
        if (currentRule.isRestModule() && AppWatchService.connected()) {
            RestMode.start(context, currentRule.title, RestMode.durationMinutes(context, currentRule.id));
            ReminderOverlayWindow.dismiss(context);
            NotificationManagerCompat.from(context).cancel(703);
            ReminderDebug.note(context, "休息霸屏开始 rule=" + ruleId
                    + " minutes=" + RestMode.durationMinutes(context, currentRule.id));
            return;
        }
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        KeyguardManager keyguard = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        boolean screenOffAlarmEnabled = ReminderSettings.screenOffAlarm(context);
        boolean interactive = power == null || power.isInteractive();
        boolean keyguardLocked = keyguard != null && keyguard.isKeyguardLocked();
        boolean alarmSession = ReminderScheduler.screenOffAlarmSessionActive(context, ruleId);
        boolean alarmMode = screenOffAlarmEnabled && (!interactive || keyguardLocked || alarmSession);
        if (alarmMode) ReminderScheduler.beginScreenOffAlarmSession(context, ruleId);
        boolean soundEnabled = alarmMode && ReminderSettings.screenOffSound(context);
        boolean vibrate = alarmMode && ReminderSettings.screenOffVibrate(context);
        boolean notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
                && (Build.VERSION.SDK_INT < 33
                || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED);
        Log.i(TAG, "post rule=" + ruleId + " screenOffEnabled=" + screenOffAlarmEnabled
                + " alarmSession=" + alarmSession + " interactive=" + interactive
                + " keyguardLocked=" + keyguardLocked + " notificationsEnabled=" + notificationsEnabled);
        Uri alarmSound = alarmSound(context);
        boolean serviceRequestAccepted = alarmMode && (soundEnabled || vibrate)
                && AlarmRingtoneService.start(context, alarmSound, soundEnabled, vibrate, ruleId);
        Log.i(TAG, "alarmMode=" + alarmMode + " serviceRequestAccepted=" + serviceRequestAccepted
                + " sound=" + soundEnabled + " vibrate=" + vibrate);
        if (vibrate && !notificationsEnabled && !serviceRequestAccepted) vibrateForAlarm(context);
        String channelId = createChannel(context, alarmMode,
                soundEnabled && !serviceRequestAccepted, vibrate && !serviceRequestAccepted, alarmSound);
        if (action == null) action = ReminderSettings.nextType(context);
        ReminderSettings.Rule rule = ReminderSettings.ruleById(context, ruleId);
        Class<?> target = ReminderActivity.class;
        // 任务（单个 / 总览）统一进任务整页，和 App 里的任务页一模一样
        if (rule != null && (rule.isTaskAllModule() || rule.isTaskModule())) {
            target = LockScreenTaskActivity.class;
        }
        else if (rule != null && rule.isReviewModule()) target = ReviewReminderActivity.class;
        Intent open = new Intent(context, target).putExtra("action", action).putExtra("rule_id", ruleId)
                .putExtra("reminder_fullscreen", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(context, 702, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent dismissed = new Intent(context, ReminderReceiver.class).setAction(ACTION_STOP_ALARM_VIBRATION);
        PendingIntent delete = PendingIntent.getBroadcast(context, 704, dismissed,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        // 复用原来已经验证过的复盘霸屏链路：由悬浮窗/全屏通知决定如何拉起页面，
        // 页面目标仍按模块选择，任务总览只替换成自己的任务页面。
        // 复盘沿用已验证的链路（悬浮页不接管，直接进整页）。
        // 任务总览同理直接进整页霸屏，但页面用任务霸屏页本身，不先弹提醒卡也不另写页面。
        // 只有身体类提醒（喝水/久坐这类）用悬浮窗；复盘、任务总览、单个任务
        // 全部走同一条已验证的链路：直接拉整页，失败再退全屏通知。
        boolean taskLike = rule != null
                && (rule.isTaskModule() || rule.isTaskAllModule() || rule.isReviewModule());
        boolean covered = taskLike ? false : ReminderOverlayWindow.show(context, action, ruleId);
        ReminderDebug.note(context, "post rule=" + ruleId + " title=" + action
                + " module=" + (rule == null ? "" : rule.module)
                + " target=" + target.getSimpleName()
                + " alarmMode=" + alarmMode + " overlay=" + covered
                + " notify=" + notificationsEnabled + " exact="
                + (Build.VERSION.SDK_INT < 31 || ((AlarmManager) context.getSystemService(Context.ALARM_SERVICE)).canScheduleExactAlarms()));
        Log.i(TAG, "overlayCovered=" + covered);
        if (covered && !screenOffAlarmEnabled) {
            NotificationManagerCompat.from(context).cancel(703);
            return;
        }
        // 屏幕亮着时也尽量把霸屏页拉起来：前台或拿到悬浮窗权限时，
        // 系统允许从后台启动 Activity。任务 / 卡片提醒以前只发通知，
        // 看起来就像「霸屏失效」。
        boolean directAllowed = !covered && interactive
                && (ReminderApplication.isInForeground() || Settings.canDrawOverlays(context));
        if (directAllowed) {
            try {
                context.startActivity(open);
                NotificationManagerCompat.from(context).cancel(703);
                ReminderDebug.note(context, "直接启动霸屏页 rule=" + ruleId + " target=" + target.getSimpleName());
                return;
            } catch (RuntimeException error) {
                Log.w(TAG, "unable to launch reminder page directly target=" + target.getSimpleName(), error);
                ReminderDebug.note(context, "直接拉起失败 rule=" + ruleId + " target="
                        + target.getSimpleName() + " err=" + error.getClass().getSimpleName());
            }
        } else if (!covered) {
            ReminderDebug.note(context, "没有直接拉起 rule=" + ruleId
                    + " interactive=" + interactive
                    + " foreground=" + ReminderApplication.isInForeground()
                    + " overlayPerm=" + Settings.canDrawOverlays(context)
                    + "，改走全屏通知");
        }
        String title = ReminderActivity.titleFor(action);
        String message = ReminderSettings.reminderMessage(context, ruleId, action);
        androidx.core.app.NotificationCompat.Builder builder = new NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setColor(UiPalette.ACCENT)
                .setContentTitle("健康提醒 · " + title)
                .setContentText(message)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(alarmMode ? NotificationCompat.CATEGORY_ALARM : NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(content)
                .setDeleteIntent(delete)
                // 所有提醒都挂全屏通知：锁屏时系统可以直接拉起提醒页，
                // 亮屏未锁时退化成横幅，总比静默躺在通知栏里好。
                .setFullScreenIntent(content, true);
        android.os.Bundle identity = new android.os.Bundle();
        identity.putInt("reminder_rule_id", ruleId);
        builder.addExtras(identity);
        if (ruleId == ReminderSettings.ROUTINE_SLEEP_ID) {
            builder.setTimeoutAfter(Math.max(1L, SleepReminderWindow.endAt(context,
                    System.currentTimeMillis()) - System.currentTimeMillis()));
        }
        if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            NotificationManagerCompat.from(context).notify(703, builder.build());
            Log.i(TAG, "notificationPosted channel=" + channelId + " fullScreen=true");
        } else {
            Log.w(TAG, "notificationSkipped permissionDenied");
        }
    }

    /** 通知提醒模式：随机抽一条当日未完成任务，发普通状态栏通知，不弹锁屏全屏卡。 */
    private static void postTaskPromptNotification(Context context) {
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        TaskReminderPrompt.Pick pick = TaskReminderPrompt.randomPending(
                context, dayStart, new java.util.Random());
        if (pick == null) {
            ReminderDebug.note(context, "通知提醒跳过：今天没有未完成任务");
            Log.i(TAG, "task prompt skipped: no pending tasks");
            return;
        }
        String body = TaskReminderPrompt.message(pick.title);
        String channelId = "task_prompt_v1";
        createNotificationChannel(context, channelId, "任务通知提醒", false, false, false, null);
        Intent open = new Intent(context, TaskActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(context, 7310, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent doneIntent = new Intent(context, TaskReminderActionReceiver.class)
                .setAction(TaskReminderActionReceiver.ACTION_DONE)
                .putExtra("task_id", pick.taskId);
        PendingIntent donePending = PendingIntent.getBroadcast(context, 7311 + Math.max(0, pick.taskId),
                doneIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        androidx.core.app.NotificationCompat.Builder builder =
                new NotificationCompat.Builder(context, channelId)
                        .setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setColor(UiPalette.ACCENT)
                        .setContentTitle("任务提醒")
                        .setContentText(body)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setCategory(NotificationCompat.CATEGORY_REMINDER)
                        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                        .setAutoCancel(true)
                        .setContentIntent(content)
                        .addAction(android.R.drawable.checkbox_on_background, "完成了", donePending);
        if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            NotificationManagerCompat.from(context).notify(
                    TaskReminderActionReceiver.NOTIFICATION_ID, builder.build());
            ReminderDebug.note(context, "通知提醒 rule=task_all 发出：" + body);
            Log.i(TAG, "task prompt posted: " + body);
        } else {
            Log.w(TAG, "task prompt skipped permissionDenied");
        }
    }

    static void stopAlarmVibration(Context context, String reason) {
        Log.i(TAG, "stopping alarm reason=" + reason);
        ReminderScheduler.clearScreenOffAlarmSession(context, reason);
        try {
            Vibrator vibrator = defaultVibrator(context);
            if (vibrator != null) vibrator.cancel();
        } catch (RuntimeException error) {
            Log.w(TAG, "unable to cancel the default vibrator", error);
        }
        AlarmRingtoneService.stop(context);
    }

    private static void vibrateForAlarm(Context context) {
        Vibrator vibrator = defaultVibrator(context);
        if (vibrator == null || !vibrator.hasVibrator()) return;
        VibrationEffect effect = VibrationEffect.createWaveform(new long[]{0, 500, 250, 500}, 0);
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        vibrator.vibrate(effect, attributes);
    }

    private static Vibrator defaultVibrator(Context context) {
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager manager = (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return manager == null ? null : manager.getDefaultVibrator();
        }
        return (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    }

    private static String createChannel(Context context, boolean alarmMode, boolean soundEnabled, boolean vibrate, Uri alarmSound) {
        if (!alarmMode) {
            createNotificationChannel(context, CHANNEL_ID, "健康提醒", false, false, false, null);
            return CHANNEL_ID;
        }
        String channelId = alarmChannelId(alarmSound, soundEnabled, vibrate);
        String name = "息屏闹钟" + (soundEnabled ? "（铃声" : "（静音") + (vibrate ? "、振动）" : "）");
        createNotificationChannel(context, channelId, name, true, soundEnabled, vibrate, alarmSound);
        return channelId;
    }

    private static Uri alarmSound(Context context) {
        String stored = ReminderSettings.screenOffRingtone(context);
        Uri sound = stored == null || stored.isEmpty() ? null : Uri.parse(stored);
        if (sound == null) sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (sound == null) sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        return sound;
    }

    private static String alarmChannelId(Uri sound, boolean soundEnabled, boolean vibrate) {
        String value = (soundEnabled && sound != null ? sound.toString() : "silent") + ":" + vibrate;
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder id = new StringBuilder("health_alarm_v7_");
            for (int i = 0; i < 8; i++) id.append(String.format(java.util.Locale.ROOT, "%02x", digest[i] & 0xff));
            return id.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            return "health_alarm_v7_" + Integer.toHexString(value.hashCode());
        }
    }

    private static void createNotificationChannel(Context context, String channelId, String name,
                                                  boolean alarmMode, boolean soundEnabled, boolean vibrate, Uri alarmSound) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            NotificationChannel channel = new NotificationChannel(channelId, name, NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription(alarmMode ? "息屏时使用闹钟声音提醒" : "定时健康休息提醒");
            channel.enableVibration(alarmMode ? vibrate : true);
            if (alarmMode && vibrate) channel.setVibrationPattern(new long[]{0, 500, 250, 500});
            if (!alarmMode) channel.setVibrationPattern(new long[]{0, 350, 150, 350});
            if (alarmMode) {
                AudioAttributes alarmAttributes = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                channel.setSound(soundEnabled ? alarmSound : null, alarmAttributes);
            } else {
                channel.setVibrationPattern(new long[]{0, 350, 150, 350});
                channel.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                        new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
            }
            manager.createNotificationChannel(channel);
        }
    }
}
