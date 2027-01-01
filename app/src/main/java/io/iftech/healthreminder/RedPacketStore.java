package io.iftech.healthreminder;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/**
 * 红包机制的数据与计时核心。
 *
 * - 正向软件：红色红包，按使用时长一圈一圈积累，每圈结算随机经验值并写入 DailyQuest 经验池。
 * - 负向软件：黑色红包，每圈扣减「红包余额」，余额不低于 0，不倒扣已获得的等级经验。
 * - 一圈默认 5 分钟，正向每圈 +3~+8 经验，负向每圈 -2 余额，每天最多结算 12 圈正向奖励。
 */
final class RedPacketStore {
    static final String PREFS = "red_packet";
    static final String KEY_ENABLED = "enabled";
    static final String KEY_POSITIVE = "positive_packages";
    static final String KEY_NEGATIVE = "negative_packages";
    static final String KEY_LAP_MINUTES = "lap_minutes";
    static final String KEY_LAP_SECONDS = "lap_seconds";
    static final String KEY_REWARD_MIN = "reward_min";
    static final String KEY_REWARD_MAX = "reward_max";
    static final String KEY_PENALTY = "penalty";
    static final String KEY_BALANCE = "balance";
    static final String KEY_DAY = "day";
    static final String KEY_LAPS_TODAY = "laps_today";
    static final String KEY_EXP_TODAY = "exp_today";
    static final String KEY_CUR_PKG = "current_package";
    static final String KEY_CUR_KIND = "current_kind";
    static final String KEY_LAP_START = "lap_start";
    static final String KEY_PAUSED_AT = "paused_at";

    static final int DEFAULT_LAP_MINUTES = 5;
    static final int DEFAULT_LAP_SECONDS = DEFAULT_LAP_MINUTES * 60;
    static final int MIN_LAP_SECONDS = 1;
    static final int MAX_LAP_SECONDS = 3600;
    static final int DEFAULT_REWARD_MIN = 3;
    static final int DEFAULT_REWARD_MAX = 8;
    static final int DEFAULT_PENALTY = 2;
    static final int MAX_POSITIVE_LAPS_PER_DAY = 12;

    private RedPacketStore() { }

    static final class Tick {
        final int kind;              // 1 正向 / -1 负向 / 0 无
        final float progress;        // 0..1 当前圈进度
        final long elapsedSeconds;
        final int delta;             // 本圈结算：正数为获得经验，负数为扣减余额，0 为未结算
        final boolean lapCompleted;
        final int balance;
        final int totalExp;

        Tick(int kind, float progress, long elapsedSeconds, int delta,
             boolean lapCompleted, int balance, int totalExp) {
            this.kind = kind;
            this.progress = progress;
            this.elapsedSeconds = elapsedSeconds;
            this.delta = delta;
            this.lapCompleted = lapCompleted;
            this.balance = balance;
            this.totalExp = totalExp;
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
        if (!enabled) stopSession(context);
    }

    static Set<String> positive(Context context) {
        return new HashSet<>(prefs(context).getStringSet(KEY_POSITIVE, Collections.emptySet()));
    }

    static Set<String> negative(Context context) {
        return new HashSet<>(prefs(context).getStringSet(KEY_NEGATIVE, Collections.emptySet()));
    }

    static void setPositive(Context context, Set<String> packages) {
        Set<String> cleaned = new HashSet<>(packages);
        Set<String> opposite = negative(context);
        opposite.removeAll(cleaned);
        prefs(context).edit()
                .putStringSet(KEY_POSITIVE, cleaned)
                .putStringSet(KEY_NEGATIVE, opposite).apply();
        stopSession(context);
    }

    static void setNegative(Context context, Set<String> packages) {
        Set<String> cleaned = new HashSet<>(packages);
        Set<String> opposite = positive(context);
        opposite.removeAll(cleaned);
        prefs(context).edit()
                .putStringSet(KEY_NEGATIVE, cleaned)
                .putStringSet(KEY_POSITIVE, opposite).apply();
        stopSession(context);
    }

    static int lapMinutes(Context context) {
        return Math.max(1, prefs(context).getInt(KEY_LAP_MINUTES, DEFAULT_LAP_MINUTES));
    }

    static void setLapMinutes(Context context, int minutes) {
        int safe = Math.max(1, Math.min(60, minutes));
        prefs(context).edit()
                .putInt(KEY_LAP_MINUTES, safe)
                .putInt(KEY_LAP_SECONDS, Math.min(MAX_LAP_SECONDS, safe * 60)).apply();
    }

    /** 一圈时长（秒），可以精细到几秒；旧版本只有分钟配置时自动换算。 */
    static int lapSeconds(Context context) {
        SharedPreferences p = prefs(context);
        if (p.contains(KEY_LAP_SECONDS)) {
            return Math.max(MIN_LAP_SECONDS,
                    Math.min(MAX_LAP_SECONDS, p.getInt(KEY_LAP_SECONDS, DEFAULT_LAP_SECONDS)));
        }
        return Math.max(MIN_LAP_SECONDS,
                Math.min(MAX_LAP_SECONDS, lapMinutes(context) * 60));
    }

    static void setLapSeconds(Context context, int seconds) {
        int safe = Math.max(MIN_LAP_SECONDS, Math.min(MAX_LAP_SECONDS, seconds));
        prefs(context).edit()
                .putInt(KEY_LAP_SECONDS, safe)
                .putInt(KEY_LAP_MINUTES, Math.max(1, (safe + 59) / 60)).apply();
    }

    static int rewardMin(Context context) {
        return Math.max(1, prefs(context).getInt(KEY_REWARD_MIN, DEFAULT_REWARD_MIN));
    }

    static int rewardMax(Context context) {
        return Math.max(rewardMin(context), prefs(context).getInt(KEY_REWARD_MAX, DEFAULT_REWARD_MAX));
    }

    static void setRewardRange(Context context, int min, int max) {
        int lo = Math.max(1, Math.min(50, min));
        int hi = Math.max(lo, Math.min(50, max));
        prefs(context).edit().putInt(KEY_REWARD_MIN, lo).putInt(KEY_REWARD_MAX, hi).apply();
    }

    static int penalty(Context context) {
        return Math.max(1, prefs(context).getInt(KEY_PENALTY, DEFAULT_PENALTY));
    }

    static void setPenalty(Context context, int penalty) {
        prefs(context).edit().putInt(KEY_PENALTY, Math.max(1, Math.min(50, penalty))).apply();
    }

    static int balance(Context context) {
        return Math.max(0, prefs(context).getInt(KEY_BALANCE, 0));
    }

    static int lapsToday(Context context) {
        ensureDay(context, System.currentTimeMillis());
        return prefs(context).getInt(KEY_LAPS_TODAY, 0);
    }

    static int expToday(Context context) {
        ensureDay(context, System.currentTimeMillis());
        return prefs(context).getInt(KEY_EXP_TODAY, 0);
    }

    static int currentKind(Context context) {
        return prefs(context).getInt(KEY_CUR_KIND, 0);
    }

    static void stopSession(Context context) {
        prefs(context).edit()
                .remove(KEY_CUR_PKG).remove(KEY_CUR_KIND)
                .remove(KEY_LAP_START).remove(KEY_PAUSED_AT).apply();
    }

    private static void ensureDay(Context context, long now) {
        String today = ReminderRecord.dayStart(now) + "";
        SharedPreferences p = prefs(context);
        if (!today.equals(p.getString(KEY_DAY, ""))) {
            p.edit().putString(KEY_DAY, today)
                    .putInt(KEY_LAPS_TODAY, 0).putInt(KEY_EXP_TODAY, 0).apply();
        }
    }

    /** 前台切到某个 App：返回 1 正向 / -1 负向 / 0 不计时。 */
    static int onForeground(Context context, String pkg, long now) {
        if (!isEnabled(context) || pkg == null || pkg.isEmpty()) {
            stopSession(context);
            return 0;
        }
        int kind = kindOf(context, pkg);
        if (kind == 0) {
            stopSession(context);
            return 0;
        }
        SharedPreferences p = prefs(context);
        if (!pkg.equals(p.getString(KEY_CUR_PKG, ""))
                || kind != p.getInt(KEY_CUR_KIND, 0)
                || p.getLong(KEY_LAP_START, 0L) <= 0L) {
            p.edit().putString(KEY_CUR_PKG, pkg).putInt(KEY_CUR_KIND, kind)
                    .putLong(KEY_LAP_START, now).remove(KEY_PAUSED_AT).apply();
        }
        return kind;
    }

    static int kindOf(Context context, String pkg) {
        if (pkg == null) return 0;
        if (negative(context).contains(pkg)) return -1;
        if (positive(context).contains(pkg)) return 1;
        return 0;
    }

    /** 息屏暂停计时，亮屏时把暂停的时长补回来，睡觉不算使用时长。 */
    static void onScreenOff(Context context, long now) {
        if (prefs(context).getLong(KEY_LAP_START, 0L) > 0L
                && !prefs(context).contains(KEY_PAUSED_AT)) {
            prefs(context).edit().putLong(KEY_PAUSED_AT, now).apply();
        }
    }

    static void onScreenOn(Context context, long now) {
        SharedPreferences p = prefs(context);
        long pausedAt = p.getLong(KEY_PAUSED_AT, 0L);
        if (pausedAt > 0L) {
            long start = p.getLong(KEY_LAP_START, 0L);
            if (start > 0L) {
                p.edit().putLong(KEY_LAP_START, start + Math.max(0L, now - pausedAt))
                        .remove(KEY_PAUSED_AT).apply();
            } else {
                p.edit().remove(KEY_PAUSED_AT).apply();
            }
        }
    }

    /** 调用频率约 500ms；只有转满一圈时才结算一次并写经验。 */
    static Tick tick(Context context, long now, Random random) {
        ensureDay(context, now);
        SharedPreferences p = prefs(context);
        int kind = p.getInt(KEY_CUR_KIND, 0);
        long start = p.getLong(KEY_LAP_START, 0L);
        if (kind == 0 || start <= 0L || p.contains(KEY_PAUSED_AT)) {
            return new Tick(kind, 0f, 0L, 0, false, balance(context), DailyQuest.exp(context));
        }
        long lapMs = lapSeconds(context) * 1000L;
        long elapsed = Math.max(0L, now - start);
        if (elapsed < lapMs) {
            return new Tick(kind, Math.min(1f, elapsed / (float) lapMs),
                    elapsed / 1000L, 0, false, balance(context), DailyQuest.exp(context));
        }
        p.edit().putLong(KEY_LAP_START, now).apply();
        if (kind > 0) {
            if (lapsToday(context) >= MAX_POSITIVE_LAPS_PER_DAY) {
                return new Tick(kind, 0f, 0L, 0, false, balance(context), DailyQuest.exp(context));
            }
            int lo = rewardMin(context);
            int hi = rewardMax(context);
            int gain = lo + random.nextInt(hi - lo + 1);
            int nextBalance = balance(context) + gain;
            p.edit().putInt(KEY_BALANCE, nextBalance)
                    .putInt(KEY_LAPS_TODAY, lapsToday(context) + 1)
                    .putInt(KEY_EXP_TODAY, expToday(context) + gain).apply();
            int exp = DailyQuest.addExternalExp(context, gain);
            return new Tick(kind, 0f, 0L, gain, true, nextBalance, exp);
        }
        int penalty = penalty(context);
        int nextBalance = Math.max(0, balance(context) - penalty);
        p.edit().putInt(KEY_BALANCE, nextBalance).apply();
        return new Tick(kind, 0f, 0L, -penalty, true, nextBalance, DailyQuest.exp(context));
    }

    /** 无障碍服务未开启时的兜底：用使用情况事件读最近前台包名。 */
    static String foregroundViaUsageStats(Context context, long now) {
        if (!UsageAccess.hasAccess(context)) return null;
        UsageStatsManager manager = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
        if (manager == null) return null;
        UsageEvents events = manager.queryEvents(Math.max(0L, now - 10_000L), now);
        if (events == null) return null;
        UsageEvents.Event event = new UsageEvents.Event();
        String last = null;
        while (events.hasNextEvent()) {
            events.getNextEvent(event);
            if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                last = event.getPackageName();
            }
        }
        return last;
    }
}
