package io.iftech.healthreminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import java.util.Calendar;
import java.util.List;

final class ReminderScheduler {
    private static final int REQUEST_BASE = 71000;
    private static final int SNOOZE_REQUEST_BASE = 72000;
    private static final int LEGACY_SNOOZE_REQUEST = 704;
    private static final String SCHEDULE_PREFS = "reminder_schedule";
    private static final String KEY_SCREEN_OFF_PAUSED = "screen_off_paused";
    private static final String KEY_SCREEN_OFF_ALARM_SESSION_RULE = "screen_off_alarm_session_rule";
    private static final String KEY_SCREEN_OFF_MARKED = "screen_off_marked";
    private static final String KEY_SCREEN_ON_AT = "screen_on_at";
    private static final long SCREEN_WAKE_GRACE_MS = 5_000L;
    private ReminderScheduler() { }

    static void update(Context context) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        // 先清掉没有界面入口的遗留规则（如已删掉的卡片提醒），否则它们还会一直排闹钟。
        ReminderSettings.purgeLegacyRules(context);
        if (!ReminderSettings.enabled(context) || !ReminderSettings.screenOffAlarm(context)) {
            ReminderReceiver.stopAlarmVibration(context, "reminders or screen-off alarm disabled");
        }
        if (isInteractive(context) && isPaused(context)) resumeAfterScreenOn(context);
        List<ReminderSettings.Rule> rules = ReminderSettings.scheduledRules(context);
        boolean enabled = ReminderSettings.enabled(context);
        int sessionRuleId = schedulePrefs(context).getInt(KEY_SCREEN_OFF_ALARM_SESSION_RULE, -1);
        if (sessionRuleId >= 0) {
            boolean sessionRuleEnabled = false;
            for (ReminderSettings.Rule rule : rules) {
                if (rule.id == sessionRuleId && ReminderSettings.active(context, rule)) {
                    sessionRuleEnabled = true;
                    break;
                }
            }
            if (!sessionRuleEnabled) {
                ReminderReceiver.stopAlarmVibration(context, "session rule disabled or removed");
            }
        }
        for (ReminderSettings.Rule rule : rules) {
            alarms.cancel(pendingIntent(context, rule.id, null));
            alarms.cancel(pendingIntent(context, rule.id, rule.title));
            if (!enabled || !ReminderSettings.active(context, rule)) cancelSnooze(context, rule.id);
        }
        if (!enabled) {
            cancelSnooze(context, -1);
            alarms.cancel(snoozePendingIntent(context, LEGACY_SNOOZE_REQUEST, null, null));
            clearPauseState(context, rules);
            return;
        }
        if (!ReminderSettings.screenOffAlarm(context) && !isInteractive(context)) {
            pauseForScreenOff(context);
            return;
        }
        for (ReminderSettings.Rule rule : rules) {
            if (ReminderSettings.active(context, rule)) {
                if (!ReminderSettings.schedulesAlarm(rule)) {
                    // 白板 / 子任务 / 未知模块：不排闹钟，顺手把旧闹钟清掉。
                    alarms.cancel(pendingIntent(context, rule.id, null));
                    alarms.cancel(pendingIntent(context, rule.id, rule.title));
                    cancelSnooze(context, rule.id);
                    resetNext(context, rule.id);
                    continue;
                }
                long next = scheduledAt(context, rule.id);
                long now = System.currentTimeMillis();
                if (next <= 0L) {
                    next = calculateNext(context, rule);
                } else if (next <= now) {
                    next = calculateNext(context, rule);
                }
                setScheduledAt(context, rule.id, next);
                setAlarm(context, alarms, next, pendingIntent(context, rule.id, rule.title));
            }
        }
    }

    static void cancelRule(Context context, int id) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms != null) {
            // Older builds used the title in the PendingIntent extras. Cancel both
            // variants so rules deleted after an upgrade cannot fire once more.
            alarms.cancel(pendingIntent(context, id, null));
            alarms.cancel(pendingIntent(context, id, ""));
        }
        cancelSnooze(context, id);
        resetNext(context, id);
        schedulePrefs(context).edit().remove(remainingKey(id)).apply();
        // The notification, overlay, and ringtone are shared UI surfaces. A delete
        // action must close them too; otherwise a currently displayed old reminder
        // can survive after its rule has disappeared from preferences.
        ReminderReceiver.stopAlarmVibration(context, "rule removed");
        ReminderOverlayWindow.dismiss(context);
        androidx.core.app.NotificationManagerCompat.from(context).cancel(703);
    }

    static long scheduledAt(Context context, int ruleId) {
        return context.getSharedPreferences(SCHEDULE_PREFS, Context.MODE_PRIVATE).getLong(scheduleKey(ruleId), 0L);
    }

    static void refreshSchedulesForClockChange(Context context) {
        android.content.SharedPreferences.Editor editor = schedulePrefs(context).edit();
        for (ReminderSettings.Rule rule : ReminderSettings.scheduledRules(context)) {
            if (ReminderSettings.active(context, rule)) {
                editor.putLong(scheduleKey(rule.id), calculateNext(context, rule))
                        .remove(remainingKey(rule.id));
            } else {
                editor.remove(scheduleKey(rule.id)).remove(remainingKey(rule.id));
            }
        }
        editor.apply();
        update(context);
    }

    static boolean screenOffAlarmSessionActive(Context context, int ruleId) {
        return schedulePrefs(context).getInt(KEY_SCREEN_OFF_ALARM_SESSION_RULE, -1) == ruleId;
    }

    static void beginScreenOffAlarmSession(Context context, int ruleId) {
        schedulePrefs(context).edit().putInt(KEY_SCREEN_OFF_ALARM_SESSION_RULE, ruleId).apply();
    }

    static void clearScreenOffAlarmSession(Context context, String reason) {
        int ruleId = schedulePrefs(context).getInt(KEY_SCREEN_OFF_ALARM_SESSION_RULE, -1);
        schedulePrefs(context).edit().remove(KEY_SCREEN_OFF_ALARM_SESSION_RULE)
                .remove(KEY_SCREEN_OFF_MARKED).remove(KEY_SCREEN_ON_AT).apply();
        android.util.Log.i("HealthReminderAlarm", "screen-off alarm session cleared rule="
                + ruleId + " reason=" + reason);
    }

    static void markScreenOff(Context context) {
        schedulePrefs(context).edit().putBoolean(KEY_SCREEN_OFF_MARKED, true)
                .remove(KEY_SCREEN_ON_AT).apply();
    }

    static void markScreenOn(Context context) {
        if (schedulePrefs(context).getBoolean(KEY_SCREEN_OFF_MARKED, false)) {
            schedulePrefs(context).edit().putLong(KEY_SCREEN_ON_AT, System.currentTimeMillis()).apply();
        }
    }

    static void clearScreenOffMarker(Context context) {
        schedulePrefs(context).edit().remove(KEY_SCREEN_OFF_MARKED).remove(KEY_SCREEN_ON_AT).apply();
    }

    static boolean screenWasOffForAlarm(Context context) {
        android.content.SharedPreferences prefs = schedulePrefs(context);
        if (!prefs.getBoolean(KEY_SCREEN_OFF_MARKED, false)) return false;
        long screenOnAt = prefs.getLong(KEY_SCREEN_ON_AT, 0L);
        if (screenOnAt == 0L) return true;
        if (System.currentTimeMillis() - screenOnAt <= SCREEN_WAKE_GRACE_MS) return true;
        clearScreenOffMarker(context);
        return false;
    }

    static void resetNext(Context context, int ruleId) {
        schedulePrefs(context).edit().remove(scheduleKey(ruleId)).remove(remainingKey(ruleId)).apply();
    }

    private static String scheduleKey(int ruleId) { return "next_" + ruleId; }

    private static void setScheduledAt(Context context, int ruleId, long timeMillis) {
        schedulePrefs(context).edit()
                .putLong(scheduleKey(ruleId), timeMillis).apply();
    }

    private static android.content.SharedPreferences schedulePrefs(Context context) {
        return context.getSharedPreferences(SCHEDULE_PREFS, Context.MODE_PRIVATE);
    }

    private static String remainingKey(int ruleId) { return "remaining_" + ruleId; }

    private static boolean isPaused(Context context) {
        return schedulePrefs(context).getBoolean(KEY_SCREEN_OFF_PAUSED, false);
    }

    private static boolean isInteractive(Context context) {
        android.os.PowerManager power = (android.os.PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return power == null || power.isInteractive();
    }

    static void pauseForScreenOff(Context context) {
        if (!ReminderSettings.enabled(context) || ReminderSettings.screenOffAlarm(context)
                || isPaused(context)) return;
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        long now = System.currentTimeMillis();
        android.content.SharedPreferences.Editor editor = schedulePrefs(context).edit()
                .putBoolean(KEY_SCREEN_OFF_PAUSED, true);
        for (ReminderSettings.Rule rule : ReminderSettings.scheduledRules(context)) {
            if (!ReminderSettings.active(context, rule)) {
                editor.remove(remainingKey(rule.id)).remove(snoozeRemainingKey(rule.id));
                continue;
            }
            long next = scheduledAt(context, rule.id);
            if (next > 0L) editor.putLong(remainingKey(rule.id), Math.max(0L, next - now));
            alarms.cancel(pendingIntent(context, rule.id, null));
            alarms.cancel(pendingIntent(context, rule.id, rule.title));
            long snoozeAt = schedulePrefs(context).getLong(snoozeAtKey(rule.id), 0L);
            if (snoozeAt > 0L) {
                editor.putLong(snoozeRemainingKey(rule.id), Math.max(0L, snoozeAt - now));
                alarms.cancel(snoozePendingIntent(context, SNOOZE_REQUEST_BASE + Math.max(0, rule.id), null, null));
            }
        }
        long legacySnoozeAt = schedulePrefs(context).getLong(snoozeAtKey(-1), 0L);
        if (legacySnoozeAt > 0L) {
            editor.putLong(snoozeRemainingKey(-1), Math.max(0L, legacySnoozeAt - now));
            alarms.cancel(snoozePendingIntent(context, SNOOZE_REQUEST_BASE, null, null));
        }
        editor.apply();
    }

    static void resumeAfterScreenOn(Context context) {
        if (!isPaused(context) || !ReminderSettings.enabled(context)) return;
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        long now = System.currentTimeMillis();
        android.content.SharedPreferences prefs = schedulePrefs(context);
        android.content.SharedPreferences.Editor editor = prefs.edit().putBoolean(KEY_SCREEN_OFF_PAUSED, false);
        for (ReminderSettings.Rule rule : ReminderSettings.scheduledRules(context)) {
            if (!ReminderSettings.active(context, rule) || !ReminderSettings.schedulesAlarm(rule)) {
                editor.remove(remainingKey(rule.id)).remove(snoozeRemainingKey(rule.id));
                continue;
            }
            ReminderSettings.Rule effective = SingleReminder.effective(context, rule);
            long remaining = prefs.getLong(remainingKey(rule.id), -1L);
            long scheduled = scheduledAt(context, rule.id);
            if (remaining >= 0L || scheduled > 0L || effective.specificTimeMode) {
                long next = effective.specificTimeMode ? calculateNext(context, rule)
                        : remaining >= 0L ? now + remaining
                        : scheduled > now ? scheduled : calculateNext(context, rule);
                setScheduledAt(context, rule.id, next);
                alarms.cancel(pendingIntent(context, rule.id, null));
                alarms.cancel(pendingIntent(context, rule.id, rule.title));
                setAlarm(context, alarms, next, pendingIntent(context, rule.id, rule.title));
                editor.remove(remainingKey(rule.id));
            }

            long snoozeRemaining = prefs.getLong(snoozeRemainingKey(rule.id), -1L);
            if (snoozeRemaining >= 0L) {
                String action = prefs.getString(snoozeActionKey(rule.id), rule.title);
                boolean resumeSchedule = prefs.getBoolean(snoozeResumeKey(rule.id), false);
                scheduleSnoozeAt(context, rule.id, action, resumeSchedule, now + snoozeRemaining);
                editor.remove(snoozeRemainingKey(rule.id));
            }
        }
        long legacyRemaining = prefs.getLong(snoozeRemainingKey(-1), -1L);
        if (legacyRemaining >= 0L) {
            String action = prefs.getString(snoozeActionKey(-1), "");
            boolean resumeSchedule = prefs.getBoolean(snoozeResumeKey(-1), false);
            scheduleSnoozeAt(context, -1, action, resumeSchedule, now + legacyRemaining);
            editor.remove(snoozeRemainingKey(-1));
        }
        editor.apply();
    }

    static void reconcileAfterScreenOn(Context context) {
        if (!ReminderSettings.enabled(context)) return;
        if (isPaused(context)) resumeAfterScreenOn(context);
        if (!ReminderSettings.enabled(context)
                || (!ReminderSettings.screenOffAlarm(context) && !isInteractive(context))) return;
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        long now = System.currentTimeMillis();
        for (ReminderSettings.Rule rule : ReminderSettings.scheduledRules(context)) {
            if (!ReminderSettings.active(context, rule) || !ReminderSettings.schedulesAlarm(rule)) continue;
            long next = scheduledAt(context, rule.id);
            if (next <= now) next = calculateNext(context, rule);
            setScheduledAt(context, rule.id, next);
            setAlarm(context, alarms, next, pendingIntent(context, rule.id, rule.title));
        }
    }

    private static void clearPauseState(Context context, List<ReminderSettings.Rule> rules) {
        android.content.SharedPreferences.Editor editor = schedulePrefs(context).edit()
                .remove(KEY_SCREEN_OFF_PAUSED);
        for (ReminderSettings.Rule rule : rules) {
            editor.remove(remainingKey(rule.id)).remove(snoozeRemainingKey(rule.id));
        }
        editor.remove(snoozeRemainingKey(-1));
        editor.apply();
    }

    static void scheduleNext(Context context, int ruleId) {
        for (ReminderSettings.Rule rule : ReminderSettings.scheduledRules(context)) {
            if (rule.id == ruleId && ReminderSettings.active(context, rule) && ReminderSettings.enabled(context)
                    && ReminderSettings.schedulesAlarm(rule)) {
                scheduleNext(context, rule);
                return;
            }
        }
    }

    private static void scheduleNext(Context context, ReminderSettings.Rule rule) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        long next = calculateNext(context, rule);
        setScheduledAt(context, rule.id, next);
        setAlarm(context, alarms, next, pendingIntent(context, rule.id, rule.title));
    }

    private static void setAlarm(Context context, AlarmManager alarms, long time, PendingIntent pending) {
        if (time <= 0L) return;
        if (ReminderSettings.screenOffAlarm(context)
                && android.os.Build.VERSION.SDK_INT >= 21
                && (android.os.Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())) {
            Intent showApp = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent show = PendingIntent.getActivity(context, 73000, showApp,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(time, show), pending);
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 31 && alarms.canScheduleExactAlarms()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending);
                return;
            } catch (SecurityException ignored) {
                // Fall back if exact-alarm access was revoked after the permission check.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending);
    }

    private static long calculateNext(Context context, ReminderSettings.Rule rule) {
        rule = SingleReminder.effective(context, rule);
        long now = System.currentTimeMillis();
        if (rule.isTaskModule() && SingleReminder.taskEnabled(context, rule.id)
                && SingleReminder.taskDoneToday(context, rule)) {
            return nextTaskAfterDone(rule, now);
        }
        if (rule.isHabitModule()) {
            Habits.Habit habit = SingleReminder.habitForRule(context, rule.id);
            if (habit == null || !Habits.isAvailableToday(context, habit)) return 0L;
            boolean doneToday = Habits.isCompletedToday(context, habit.id, ReminderRecord.dayStart(now));
            if (doneToday || !habit.isScheduledForToday()) {
                long nextStart = nextHabitDayStart(habit, now);
                if (rule.specificTimeMode && !rule.timePointsSeconds.isEmpty()) {
                    return nextWeekly(rule, nextStart);
                }
                return nextTime(rule, nextStart);
            }
            if (rule.specificTimeMode && !rule.timePointsSeconds.isEmpty()) {
                return nextWeekly(rule, now);
            }
            return nextTime(rule, now);
        }
        if (rule.isOnceSchedule()) {
            if (!rule.specificTimeMode) {
                long next = nextOnceInterval(rule, now);
                if (next > 0L) return next;
                return overdueOnceAt(context, rule, now);
            }
            long next = nextOnceSpecificTime(rule, now);
            if (next > 0L) return next;
            if (rule.timePointsSeconds.isEmpty() && rule.onceAt > now) return rule.onceAt;
            // 单次任务的时间已经过去、又还没做：今天补一次提醒。
            // 以前这里直接返回 0，等于加完任务永远不响，看起来就是「任务不霸屏」。
            return overdueOnceAt(context, rule, now);
        }
        if (rule.isWeeklySchedule()) {
            if (!rule.specificTimeMode) return nextWeeklyInterval(rule, now);
            return nextWeekly(rule, now);
        }
        if (!rule.remindAfterTarget && ReminderSettings.completedToday(context, rule.id) >= rule.dailyTarget) {
            if (rule.specificTimeMode && !rule.timePointsSeconds.isEmpty()) {
                return ReminderScheduleMath.nextTime(rule.timePointsSeconds, now, true);
            }
            Calendar tomorrowStart = Calendar.getInstance();
            tomorrowStart.setTimeInMillis(now);
            tomorrowStart.add(Calendar.DAY_OF_YEAR, 1);
            tomorrowStart.set(Calendar.HOUR_OF_DAY, rule.start / 60);
            tomorrowStart.set(Calendar.MINUTE, rule.start % 60);
            tomorrowStart.set(Calendar.SECOND, 0);
            tomorrowStart.set(Calendar.MILLISECOND, 0);
            return nextTime(rule, tomorrowStart.getTimeInMillis());
        }
        if (rule.specificTimeMode && !rule.timePointsSeconds.isEmpty()) {
            return ReminderScheduleMath.nextTime(rule.timePointsSeconds, now, false);
        }
        return nextTime(rule, now);
    }

    /** 过期未完成的单次任务：当天最多补一次提醒，一分钟后再响。 */
    private static long overdueOnceAt(Context context, ReminderSettings.Rule rule, long now) {
        if (!ReminderSettings.schedulesAlarm(rule)) return 0L;
        if (!Tasks.isForToday(rule, now)) return 0L;
        if (!rule.remindAfterTarget
                && ReminderSettings.completedToday(context, rule.id) >= rule.dailyTarget) {
            return 0L;
        }
        String today = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                .format(new java.util.Date(now));
        String key = "overdue_" + rule.id;
        if (today.equals(schedulePrefs(context).getString(key, ""))) return 0L;
        schedulePrefs(context).edit().putString(key, today).apply();
        ReminderDebug.note(context, "单次任务已过期，补一次提醒 rule=" + rule.id + " title=" + rule.title);
        return now + 60_000L;
    }

    /** 单次任务当天按多个时间点提醒：只在任务日期内找下一个时间点。 */
    private static long nextOnceSpecificTime(ReminderSettings.Rule rule, long now) {
        List<Integer> points = rule.timePointsSeconds;
        if (points.isEmpty()) return 0L;
        long dayStart = ReminderRecord.dayStart(rule.onceAt);
        long dayEnd = dayStart + 24 * 60 * 60 * 1000L;
        if (now < dayStart) {
            int first = Integer.MAX_VALUE;
            for (int point : points) {
                if (point >= 0 && point < 24 * 60 * 60) first = Math.min(first, point);
            }
            return first == Integer.MAX_VALUE ? 0L : dayStart + first * 1000L;
        }
        if (now >= dayEnd) return 0L;
        long next = Long.MAX_VALUE;
        for (int point : points) {
            if (point < 0 || point >= 24 * 60 * 60) continue;
            long candidate = dayStart + point * 1000L;
            if (candidate > now) next = Math.min(next, candidate);
        }
        return next == Long.MAX_VALUE ? 0L : next;
    }

    /** 单次任务的间隔模式：只在任务当天从零点起每隔 N 分钟响，过完当天不再响。 */
    private static long nextOnceInterval(ReminderSettings.Rule rule, long now) {
        long dayStart = ReminderRecord.dayStart(rule.onceAt);
        long dayEnd = dayStart + 24 * 60 * 60 * 1000L;
        long intervalMs = Math.max(1, rule.intervalSeconds) * 1000L;
        long base = Math.max(now, dayStart);
        if (now >= dayEnd) return 0L;
        long next = now < dayStart ? dayStart + intervalMs : base + intervalMs;
        return next < dayEnd ? next : 0L;
    }

    /** 每周任务的间隔模式：只在命中的星期几从零点起循环，过了当天再等下一个命中日。 */
    private static long nextWeeklyInterval(ReminderSettings.Rule rule, long nowMillis) {
        long intervalMs = Math.max(1, rule.intervalSeconds) * 1000L;
        Calendar base = Calendar.getInstance();
        for (int dayOffset = 0; dayOffset <= 7; dayOffset++) {
            base.setTimeInMillis(nowMillis);
            base.add(Calendar.DAY_OF_YEAR, dayOffset);
            if (!rule.matchesWeekday(base.get(Calendar.DAY_OF_WEEK))) continue;
            Calendar start = (Calendar) base.clone();
            start.set(Calendar.HOUR_OF_DAY, 0);
            start.set(Calendar.MINUTE, 0);
            start.set(Calendar.SECOND, 0);
            start.set(Calendar.MILLISECOND, 0);
            long dayStart = start.getTimeInMillis();
            long dayEnd = dayStart + 24 * 60 * 60 * 1000L;
            long from = Math.max(nowMillis, dayStart);
            long next = from + intervalMs;
            if (next < dayEnd) return next;
        }
        return 0L;
    }

    /** 任务开了单独提醒且今天已完成：重复任务跳到下一次，单次任务不再安排。 */
    private static long nextTaskAfterDone(ReminderSettings.Rule rule, long now) {
        if (rule.isOnceSchedule()) return 0L;
        long tomorrow = ReminderRecord.dayStart(now) + 24 * 60 * 60 * 1000L;
        if (rule.isWeeklySchedule()) {
            if (!rule.specificTimeMode) return nextWeeklyInterval(rule, tomorrow);
            return nextWeekly(rule, tomorrow);
        }
        if (rule.specificTimeMode && !rule.timePointsSeconds.isEmpty()) {
            return ReminderScheduleMath.nextTime(rule.timePointsSeconds, now, true);
        }
        return nextTime(rule, tomorrow);
    }

    /** 微习惯今天不提醒或已打卡时，跳到下一个频率命中的日期起点。 */
    private static long nextHabitDayStart(Habits.Habit habit, long now) {
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(now);
        day.add(Calendar.DAY_OF_YEAR, 1);
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        for (int i = 0; i < 8; i++) {
            int bit = day.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
                    ? 64 : 1 << (day.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY);
            if ((habit.frequencyMask & bit) != 0) return day.getTimeInMillis();
            day.add(Calendar.DAY_OF_YEAR, 1);
        }
        return day.getTimeInMillis();
    }

    /** 每周重复：在指定星期 + 指定时间点里找下一个触发时刻；找不到返回 0。 */
    private static long nextWeekly(ReminderSettings.Rule rule, long nowMillis) {
        List<Integer> points = rule.timePointsSeconds;
        if (points.isEmpty()) return 0L;
        Calendar base = Calendar.getInstance();
        for (int dayOffset = 0; dayOffset <= 7; dayOffset++) {
            base.setTimeInMillis(nowMillis);
            base.add(Calendar.DAY_OF_YEAR, dayOffset);
            if (!rule.matchesWeekday(base.get(Calendar.DAY_OF_WEEK))) continue;
            int secondsNow = base.get(Calendar.HOUR_OF_DAY) * 3600
                    + base.get(Calendar.MINUTE) * 60 + base.get(Calendar.SECOND);
            for (int point : points) {
                if (dayOffset == 0 && point <= secondsNow) continue;
                Calendar target = (Calendar) base.clone();
                target.set(Calendar.HOUR_OF_DAY, point / 3600);
                target.set(Calendar.MINUTE, (point % 3600) / 60);
                target.set(Calendar.SECOND, point % 60);
                target.set(Calendar.MILLISECOND, 0);
                return target.getTimeInMillis();
            }
        }
        return 0L;
    }

    static void scheduleSnooze(Context context, int minutes, String action, int ruleId) {
        scheduleSnooze(context, minutes, action, ruleId, false);
    }

    static void scheduleCustomSnooze(Context context, int minutes, String action, int ruleId) {
        if (ruleId >= 0) {
            AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (alarms != null) alarms.cancel(pendingIntent(context, ruleId, null));
            resetNext(context, ruleId);
        }
        scheduleSnooze(context, minutes, action, ruleId, true);
    }

    private static void scheduleSnooze(Context context, int minutes, String action, int ruleId,
                                       boolean resumeSchedule) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        scheduleSnoozeAt(context, ruleId, action, resumeSchedule,
                System.currentTimeMillis() + minutes * 60_000L);
    }

    private static void scheduleSnoozeAt(Context context, int ruleId, String action,
                                         boolean resumeSchedule, long atMillis) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        Intent intent = new Intent(context, ReminderReceiver.class).putExtra("snooze", true).putExtra("action", action)
                .putExtra("rule_id", ruleId).putExtra("resume_schedule", resumeSchedule);
        int requestCode = SNOOZE_REQUEST_BASE + Math.max(0, ruleId);
        PendingIntent pending = PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        schedulePrefs(context).edit().putLong(snoozeAtKey(ruleId), atMillis)
                .putString(snoozeActionKey(ruleId), action)
                .putBoolean(snoozeResumeKey(ruleId), resumeSchedule).apply();
        setAlarm(context, alarms, atMillis, pending);
    }

    static void cancelSnooze(Context context, int ruleId) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms != null) alarms.cancel(snoozePendingIntent(context, SNOOZE_REQUEST_BASE + Math.max(0, ruleId), null, null));
        schedulePrefs(context).edit().remove(snoozeAtKey(ruleId)).remove(snoozeActionKey(ruleId))
                .remove(snoozeResumeKey(ruleId)).remove(snoozeRemainingKey(ruleId)).apply();
    }

    static void consumeSnooze(Context context, int ruleId) {
        schedulePrefs(context).edit().remove(snoozeAtKey(ruleId)).remove(snoozeActionKey(ruleId))
                .remove(snoozeResumeKey(ruleId)).remove(snoozeRemainingKey(ruleId)).apply();
    }

    private static String snoozeAtKey(int id) { return "snooze_at_" + id; }
    private static String snoozeActionKey(int id) { return "snooze_action_" + id; }
    private static String snoozeResumeKey(int id) { return "snooze_resume_" + id; }
    private static String snoozeRemainingKey(int id) { return "snooze_remaining_" + id; }

    private static PendingIntent snoozePendingIntent(Context context, int requestCode, String action, Integer ruleId) {
        Intent intent = new Intent(context, ReminderReceiver.class).putExtra("snooze", true);
        if (action != null) intent.putExtra("action", action);
        if (ruleId != null) intent.putExtra("rule_id", ruleId);
        return PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent pendingIntent(Context context, int id, String title) {
        Intent intent = new Intent(context, ReminderReceiver.class).putExtra("rule_id", id);
        if (title != null) intent.putExtra("action", title);
        return PendingIntent.getBroadcast(context, REQUEST_BASE + id, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static long nextTime(ReminderSettings.Rule rule, long nowMillis) {
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(nowMillis);
        Calendar start = (Calendar) now.clone();
        start.set(Calendar.HOUR_OF_DAY, rule.start / 60);
        start.set(Calendar.MINUTE, rule.start % 60);
        start.set(Calendar.SECOND, 0);
        start.set(Calendar.MILLISECOND, 0);
        Calendar end = (Calendar) now.clone();
        end.set(Calendar.HOUR_OF_DAY, rule.end / 60);
        end.set(Calendar.MINUTE, rule.end % 60);
        end.set(Calendar.SECOND, 0);
        end.set(Calendar.MILLISECOND, 0);

        if (rule.start == rule.end) {
            Calendar next = (Calendar) now.clone();
            next.add(Calendar.SECOND, rule.intervalSeconds);
            return next.getTimeInMillis();
        }

        boolean overnight = rule.end < rule.start;
        if (overnight) end.add(Calendar.DAY_OF_YEAR, 1);

        if (overnight && now.before(start) && now.before(end)) {
            Calendar previousEnd = (Calendar) end.clone();
            previousEnd.add(Calendar.DAY_OF_YEAR, -1);
            if (now.before(previousEnd)) {
                Calendar next = (Calendar) now.clone();
                next.add(Calendar.SECOND, rule.intervalSeconds);
                if (next.before(end)) return next.getTimeInMillis();
            }
        } else if (!now.before(start) && now.before(end)) {
            Calendar next = (Calendar) now.clone();
            next.add(Calendar.SECOND, rule.intervalSeconds);
            if (next.before(end)) return next.getTimeInMillis();
        }

        if (now.before(start)) {
            start.add(Calendar.SECOND, rule.intervalSeconds);
            return start.getTimeInMillis();
        }
        start.add(Calendar.DAY_OF_YEAR, 1);
        start.add(Calendar.SECOND, rule.intervalSeconds);
        return start.getTimeInMillis();
    }
}
