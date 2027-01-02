package io.iftech.healthreminder;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.text.format.DateFormat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 「专注 → 应用管控」数据与状态核心（替代原红包机制）。
 *
 * - limited：想少用的应用。每次打开前需过霸屏门槛（填意图 + 选时长），受今日次数与总时长限制；
 *   超限或点「逛」时锁定该应用，期间霸屏不可进入。有效会话期间显示倒计时悬浮窗。
 * - positive：想多用的应用。不弹门槛、不显示悬浮窗、不受限额影响。
 * - 会话与日志按自然日存储，跨天自动重置当日次数、时长与锁定。
 */
final class AppControlStore {
    static final String PREFS = "app_control";
    static final String KEY_ENABLED = "enabled";
    static final String KEY_LIMITED = "limited_packages";
    static final String KEY_POSITIVE = "positive_packages";
    static final String KEY_QUOTAS = "quotas";
    static final String KEY_LOCKS = "locks";
    static final String KEY_SESSIONS_DAY = "sessions_day";
    static final String KEY_SESSIONS = "sessions";

    static final int DEFAULT_MAX_OPENS = 5;
    static final int DEFAULT_MAX_MINUTES = 30;
    static final int MIN_OPENS = 1;
    static final int MAX_OPENS = 99;
    static final int MIN_MINUTES = 1;
    static final int MAX_MINUTES = 600;
    static final int MAX_PLAN_MINUTES = 180;
    static final long SHOPPING_LOCK_MS = 30 * 60 * 1000L;
    static final String PRESET_SHOP = "逛";
    static final String PRESET_STUDY = "学";
    static final String PRESET_TASK = "任务";

    /** 超限自动锁：调高上限且今日用量已回到限额内时应立即解锁；「逛」的 30 分钟锁不受影响。 */
    static final String REASON_LIMIT = "limit";
    static final String REASON_SHOP = "shop";

    enum Decision { NONE, GATE, LOCK }

    private static final class LockEntry {
        final long until;
        final String reason;

        LockEntry(long until, String reason) {
            this.until = until;
            this.reason = reason;
        }

        JSONObject json() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("until", until);
                obj.put("reason", reason);
            } catch (JSONException ignored) { }
            return obj;
        }

        static LockEntry from(Object raw) {
            if (raw instanceof JSONObject) {
                JSONObject obj = (JSONObject) raw;
                return new LockEntry(obj.optLong("until", 0L),
                        obj.optString("reason", REASON_LIMIT));
            }
            // 兼容旧版本只存时间戳的锁记录
            if (raw instanceof Number) return new LockEntry(((Number) raw).longValue(), REASON_LIMIT);
            return null;
        }
    }

    static final class Quota {
        final int opens;
        final int minutes;

        Quota(int opens, int minutes) {
            this.opens = Math.max(MIN_OPENS, Math.min(MAX_OPENS, opens));
            this.minutes = Math.max(MIN_MINUTES, Math.min(MAX_MINUTES, minutes));
        }

        long millis() { return minutes * 60_000L; }
    }

    static final class Session {
        String pkg;
        String intent = "";
        String preset = "";
        int plannedMinutes = 10;
        long startedAt;
        long endedAt;              // 0 表示进行中
        String actual = "";
        long usedMillis;           // 结束时固化的实际时长

        Session() { }

        Session(String pkg, String intent, String preset, int plannedMinutes, long startedAt) {
            this.pkg = pkg;
            this.intent = intent == null ? "" : intent.trim();
            this.preset = preset == null ? "" : preset.trim();
            this.plannedMinutes = Math.max(1, Math.min(MAX_PLAN_MINUTES, plannedMinutes));
            this.startedAt = startedAt;
        }

        long endsAt() { return startedAt + plannedMinutes * 60_000L; }

        JSONObject json() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("pkg", pkg);
                obj.put("intent", intent);
                obj.put("preset", preset);
                obj.put("plannedMinutes", plannedMinutes);
                obj.put("startedAt", startedAt);
                obj.put("endedAt", endedAt);
                obj.put("actual", actual);
                obj.put("usedMillis", usedMillis);
            } catch (JSONException ignored) { }
            return obj;
        }

        static Session fromJson(JSONObject obj) {
            if (obj == null) return null;
            Session s = new Session();
            s.pkg = obj.optString("pkg", "");
            s.intent = obj.optString("intent", "");
            s.preset = obj.optString("preset", "");
            s.plannedMinutes = obj.optInt("plannedMinutes", 10);
            s.startedAt = obj.optLong("startedAt", 0L);
            s.endedAt = obj.optLong("endedAt", 0L);
            s.actual = obj.optString("actual", "");
            s.usedMillis = obj.optLong("usedMillis", 0L);
            return s.pkg.isEmpty() ? null : s;
        }
    }

    private AppControlStore() { }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
        if (!enabled) {
            finishActive(context, "", System.currentTimeMillis());
            clearLocks(context);
        }
    }

    static Set<String> limited(Context context) {
        return new HashSet<>(prefs(context).getStringSet(KEY_LIMITED, Collections.emptySet()));
    }

    static Set<String> positive(Context context) {
        return new HashSet<>(prefs(context).getStringSet(KEY_POSITIVE, Collections.emptySet()));
    }

    /** 两组互斥：设为少用则自动从多用移除，反之亦然。 */
    static void setLimited(Context context, Set<String> packages) {
        Set<String> cleaned = new HashSet<>(packages);
        Set<String> opposite = positive(context);
        opposite.removeAll(cleaned);
        prefs(context).edit()
                .putStringSet(KEY_LIMITED, cleaned)
                .putStringSet(KEY_POSITIVE, opposite).apply();
        finishActive(context, "", System.currentTimeMillis());
    }

    /** 设为多用：自动从少用移除，并清掉对应限额与锁。 */
    static void setPositive(Context context, Set<String> packages) {
        Set<String> cleaned = new HashSet<>(packages);
        Set<String> opposite = limited(context);
        opposite.removeAll(cleaned);
        prefs(context).edit()
                .putStringSet(KEY_POSITIVE, cleaned)
                .putStringSet(KEY_LIMITED, opposite).apply();
        Map<String, LockEntry> locks = locks(context, System.currentTimeMillis());
        for (String pkg : cleaned) locks.remove(pkg);
        saveLocks(context, locks);
        finishActive(context, "", System.currentTimeMillis());
    }

    static Quota quota(Context context, String pkg) {
        JSONObject map = readObject(context, KEY_QUOTAS);
        JSONObject value = map.optJSONObject(pkg == null ? "" : pkg);
        if (value == null) return new Quota(DEFAULT_MAX_OPENS, DEFAULT_MAX_MINUTES);
        return new Quota(value.optInt("opens", DEFAULT_MAX_OPENS),
                value.optInt("minutes", DEFAULT_MAX_MINUTES));
    }

    /** 更新上限后重新校验该应用的超限锁：新上限下未超限则立即解锁，返回是否解锁成功。 */
    static boolean setQuota(Context context, String pkg, int opens, int minutes) {
        return setQuota(context, pkg, opens, minutes, System.currentTimeMillis());
    }

    static boolean setQuota(Context context, String pkg, int opens, int minutes, long now) {
        if (pkg == null || pkg.isEmpty()) return false;
        JSONObject map = readObject(context, KEY_QUOTAS);
        try {
            map.put(pkg, quotaJson(new Quota(opens, minutes)));
            prefs(context).edit().putString(KEY_QUOTAS, map.toString()).apply();
        } catch (JSONException ignored) { return false; }
        return unlockIfWithinQuota(context, pkg, now);
    }

    private static JSONObject quotaJson(Quota quota) {
        JSONObject obj = new JSONObject();
        try {
            obj.put("opens", quota.opens);
            obj.put("minutes", quota.minutes);
        } catch (JSONException ignored) { }
        return obj;
    }

    private static JSONObject readObject(Context context, String key) {
        try {
            String raw = prefs(context).getString(key, "");
            return raw == null || raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
        } catch (JSONException ignored) {
            return new JSONObject();
        }
    }

    private static void saveObject(Context context, String key, JSONObject value) {
        prefs(context).edit().putString(key, value.toString()).apply();
    }

    /** 跨天清空当日会话、锁与限额计数。 */
    static void ensureDay(Context context, long now) {
        String day = ReminderRecord.dayStart(now) + "";
        SharedPreferences p = prefs(context);
        if (!day.equals(p.getString(KEY_SESSIONS_DAY, ""))) {
            p.edit().putString(KEY_SESSIONS_DAY, day)
                    .putString(KEY_SESSIONS, "[]")
                    .putString(KEY_LOCKS, "{}").apply();
        }
    }

    static List<Session> sessions(Context context) {
        return sessions(context, System.currentTimeMillis());
    }

    static List<Session> sessions(Context context, long now) {
        ensureDay(context, now);
        List<Session> result = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(context).getString(KEY_SESSIONS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                Session s = Session.fromJson(arr.optJSONObject(i));
                if (s != null) result.add(s);
            }
        } catch (JSONException ignored) { }
        return result;
    }

    private static void saveSessions(Context context, List<Session> list) {
        JSONArray arr = new JSONArray();
        for (Session s : list) arr.put(s.json());
        prefs(context).edit().putString(KEY_SESSIONS, arr.toString()).apply();
    }

    static Session activeSession(Context context) {
        return activeSession(context, System.currentTimeMillis());
    }

    static Session activeSession(Context context, long now) {
        for (Session s : sessions(context, now)) {
            if (s.endedAt == 0L) return s;
        }
        return null;
    }

    static long activeRemainingMillis(Context context, long now) {
        Session active = activeSession(context, now);
        return active == null ? 0L : Math.max(0L, active.endsAt() - now);
    }

    static int todayCount(Context context, String pkg, long now) {
        int count = 0;
        for (Session s : sessions(context, now)) {
            if (pkg.equals(s.pkg)) count++;
        }
        return count;
    }

    static long todayUsedMillis(Context context, String pkg, long now) {
        long total = 0L;
        for (Session s : sessions(context, now)) {
            if (!pkg.equals(s.pkg)) continue;
            if (s.endedAt > 0L) total += Math.max(0L, s.usedMillis);
            else {
                long cap = s.plannedMinutes * 60_000L + 60_000L;
                total += Math.max(0L, Math.min(cap, now - s.startedAt));
            }
        }
        return total;
    }

    static boolean isExceeded(Context context, String pkg, long now) {
        Quota quota = quota(context, pkg);
        return todayCount(context, pkg, now) >= quota.opens
                || todayUsedMillis(context, pkg, now) >= quota.millis();
    }

    private static Map<String, LockEntry> locks(Context context, long now) {
        ensureDay(context, now);
        Map<String, LockEntry> result = new HashMap<>();
        JSONObject obj = readObject(context, KEY_LOCKS);
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            LockEntry entry = LockEntry.from(obj.opt(key));
            if (entry != null && entry.until > now) result.put(key, entry);
        }
        return result;
    }

    private static void saveLocks(Context context, Map<String, LockEntry> locks) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, LockEntry> entry : locks.entrySet()) {
            try { obj.put(entry.getKey(), entry.getValue().json()); }
            catch (JSONException ignored) { }
        }
        saveObject(context, KEY_LOCKS, obj);
    }

    static long lockUntil(Context context, String pkg, long now) {
        LockEntry entry = locks(context, now).get(pkg);
        return entry == null ? 0L : entry.until;
    }

    static boolean isLocked(Context context, String pkg, long now) {
        return lockUntil(context, pkg, now) > now;
    }

    static String lockReason(Context context, String pkg, long now) {
        LockEntry entry = locks(context, now).get(pkg);
        return entry == null ? "" : entry.reason;
    }

    /** 当前仍在锁定期内的应用里，剩余时间最长的一个（用于全屏霸屏常驻）。 */
    static String activeLockedPackage(Context context, long now) {
        Map<String, LockEntry> map = locks(context, now);
        String best = null;
        long max = 0L;
        for (Map.Entry<String, LockEntry> entry : map.entrySet()) {
            if (entry.getValue().until > max) {
                max = entry.getValue().until;
                best = entry.getKey();
            }
        }
        return best;
    }

    /** 桌面、系统界面与豆芽自身：上滑回桌面、下拉通知栏、系统「始终打开」选择框等都不算真正切应用。 */
    static boolean isSystemSurface(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if (pkg.equals(context.getPackageName())) return true;
        if ("android".equals(pkg) || "com.android.systemui".equals(pkg)) return true;
        try {
            PackageManager pm = context.getPackageManager();
            ResolveInfo home = pm.resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
            if (home != null && home.activityInfo != null
                    && pkg.equals(home.activityInfo.packageName)) return true;
        } catch (Exception ignored) { }
        return false;
    }

    /** 点「逛」后的定时锁：调高上限不应取消这类主动选择的冷静期。 */
    static void lockFor(Context context, String pkg, long durationMillis, long now) {
        lockFor(context, pkg, durationMillis, now, REASON_SHOP);
    }

    static void lockFor(Context context, String pkg, long durationMillis, long now, String reason) {
        if (pkg == null || pkg.isEmpty() || durationMillis <= 0L) return;
        Map<String, LockEntry> map = locks(context, now);
        map.put(pkg, new LockEntry(now + durationMillis,
                reason == null ? REASON_LIMIT : reason));
        saveLocks(context, map);
    }

    /** 超限自动锁到次日。 */
    static void lockUntilTomorrow(Context context, String pkg, long now) {
        long tomorrow = ReminderRecord.dayStart(now) + 24 * 60 * 60 * 1000L;
        Map<String, LockEntry> map = locks(context, now);
        map.put(pkg, new LockEntry(Math.max(tomorrow, now + 60_000L), REASON_LIMIT));
        saveLocks(context, map);
    }

    static void clearLocks(Context context) {
        saveLocks(context, new HashMap<String, LockEntry>());
    }

    static void unlock(Context context, String pkg, long now) {
        Map<String, LockEntry> map = locks(context, now);
        if (map.remove(pkg) != null) saveLocks(context, map);
    }

    /** 仅解除「超限」锁：新上限下次数与时长都未超限时立刻放行。 */
    static boolean unlockIfWithinQuota(Context context, String pkg, long now) {
        if (pkg == null || pkg.isEmpty()) return false;
        Map<String, LockEntry> map = locks(context, now);
        LockEntry entry = map.get(pkg);
        if (entry == null || !REASON_LIMIT.equals(entry.reason)) return false;
        if (isExceeded(context, pkg, now)) return false;
        map.remove(pkg);
        saveLocks(context, map);
        return true;
    }

    static long tomorrowStart(long now) {
        return ReminderRecord.dayStart(now) + 24 * 60 * 60 * 1000L;
    }

    /** 前台切到某应用时的处置决定。 */
    static Decision onForeground(Context context, String pkg, long now) {
        ensureDay(context, now);
        Session running = activeSession(context, now);
        if (running != null) {
            if (now >= running.endsAt()) {
                finishActive(context, "", now);
            } else if (pkg != null && !pkg.equals(running.pkg)
                    && isEnabled(context) && limited(context).contains(pkg)
                    && !isSystemSurface(context, pkg)) {
                // 只有切到另一个「少用」应用才结束当前会话。
                // 上滑回桌面、下拉通知栏、系统「始终打开」选择框或打开别的应用，
                // 都不结束计划时长内的会话，避免回来后重复填用途与时长。
                finishActive(context, "", now);
            } else {
                return Decision.NONE;
            }
        }
        if (!isEnabled(context) || isSystemSurface(context, pkg)) return Decision.NONE;
        if (!limited(context).contains(pkg)) return Decision.NONE;
        if (isLocked(context, pkg, now)) return Decision.LOCK;
        if (isExceeded(context, pkg, now)) {
            lockUntilTomorrow(context, pkg, now);
            return Decision.LOCK;
        }
        return Decision.GATE;
    }

    /** 通过霸屏门槛后开启一次会话；返回是否成功。 */
    static boolean startSession(Context context, String pkg, String intent, String preset,
                                int plannedMinutes, long now) {
        ensureDay(context, now);
        if (!isEnabled(context) || pkg == null || !limited(context).contains(pkg)) return false;
        if (isLocked(context, pkg, now) || isExceeded(context, pkg, now)) return false;
        if (activeSession(context, now) != null) return false;
        List<Session> list = sessions(context, now);
        list.add(new Session(pkg, intent, preset, plannedMinutes, now));
        saveSessions(context, list);
        return true;
    }

    /** 结束当前会话并写入简短复盘，返回结束的会话。 */
    static Session finishActive(Context context, String actual, long now) {
        List<Session> list = sessions(context, now);
        Session active = null;
        for (Session s : list) {
            if (s.endedAt == 0L) { active = s; break; }
        }
        if (active == null) return null;
        long cap = active.plannedMinutes * 60_000L + 60_000L;
        active.usedMillis = Math.max(0L, Math.min(cap, now - active.startedAt));
        active.endedAt = now;
        active.actual = actual == null ? "" : actual.trim();
        saveSessions(context, list);
        return active;
    }

    /** 结束页补写复盘：更新该应用最近一条尚未填写复盘的记录。 */
    static boolean setActualForRecent(Context context, String pkg, String actual, long now) {
        List<Session> list = sessions(context, now);
        for (int i = list.size() - 1; i >= 0; i--) {
            Session s = list.get(i);
            if (pkg != null && pkg.equals(s.pkg) && s.endedAt > 0L) {
                s.actual = actual == null ? "" : actual.trim();
                saveSessions(context, list);
                return true;
            }
        }
        return false;
    }

    static List<Session> todaySessionsOf(Context context, String pkg, long now) {
        List<Session> result = new ArrayList<>();
        for (Session s : sessions(context, now)) {
            if (pkg != null && pkg.equals(s.pkg)) result.add(s);
        }
        return result;
    }

    /** 包名→应用名缓存：避免排序、汇总时反复向 PackageManager 查询。 */
    private static final Map<String, String> LABEL_CACHE = new HashMap<>();

    static String labelFor(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        String cached = LABEL_CACHE.get(pkg);
        if (cached != null) return cached;
        String label = pkg;
        try {
            PackageManager pm = context.getPackageManager();
            CharSequence value = pm.getApplicationInfo(pkg, 0).loadLabel(pm);
            if (value != null && value.toString().trim().length() > 0) {
                label = value.toString().trim();
            }
        } catch (Exception ignored) { }
        LABEL_CACHE.put(pkg, label);
        return label;
    }

    /** 今日按应用汇总一行文本。 */
    static String todaySummary(Context context, long now) {
        List<Session> all = sessions(context, now);
        Map<String, long[]> byPkg = new HashMap<>();
        for (Session s : all) {
            long[] pair = byPkg.get(s.pkg);
            if (pair == null) { pair = new long[2]; byPkg.put(s.pkg, pair); }
            pair[0] += s.endedAt == 0L ? Math.max(0L, Math.min(s.plannedMinutes * 60_000L + 60_000L, now - s.startedAt)) : s.usedMillis;
            pair[1]++;
        }
        if (byPkg.isEmpty()) return "今天还没有使用少用应用。";
        StringBuilder sb = new StringBuilder();
        List<String> pkgs = new ArrayList<>(byPkg.keySet());
        Collections.sort(pkgs, (a, b) -> labelFor(context, a).compareTo(labelFor(context, b)));
        for (String pkg : pkgs) {
            Quota quota = quota(context, pkg);
            long[] pair = byPkg.get(pkg);
            sb.append(labelFor(context, pkg)).append(" ")
                    .append(pair[1]).append("/").append(quota.opens).append(" 次 · ")
                    .append(formatMinutes(pair[0])).append("/").append(quota.minutes)
                    .append(" min\n");
        }
        return sb.toString().trim();
    }

    /** 右上角「导出今日软件使用报告」的文本内容。 */
    static String reportText(Context context, long now) {
        ensureDay(context, now);
        String date = DateFormat.format("yyyy-MM-dd", now).toString();
        StringBuilder sb = new StringBuilder();
        sb.append("休息豆芽 · 今日软件使用报告（").append(date).append("）\n");
        sb.append("【今日少用应用汇总】\n").append(todaySummary(context, now)).append("\n\n");
        List<Session> list = sessions(context, now);
        if (list.isEmpty()) return sb.toString().trim();
        sb.append("【使用明细】\n");
        for (Session s : list) {
            long used = s.endedAt == 0L ? Math.max(0L, now - s.startedAt) : s.usedMillis;
            sb.append(DateFormat.format("HH:mm", s.startedAt)).append(" ")
                    .append(labelFor(context, s.pkg));
            if (!s.preset.isEmpty()) sb.append("（").append(s.preset).append("）");
            sb.append(" · 计划 ").append(s.plannedMinutes).append(" 分钟 · 实际 ")
                    .append(formatMinutes(used)).append("\n");
            if (!s.intent.isEmpty()) sb.append("  打开要干啥：").append(s.intent).append("\n");
            if (!s.actual.isEmpty()) sb.append("  实际做了什么：").append(s.actual).append("\n");
        }
        return sb.toString().trim();
    }

    /** 无障碍未开启时的兜底：读最近一个前台应用事件。 */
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

    static String formatMinutes(long millis) {
        long seconds = Math.max(0L, (millis + 500L) / 1000L);
        long mins = seconds / 60L;
        long rem = seconds % 60L;
        return rem == 0 ? String.valueOf(mins) : String.format(Locale.ROOT, "%d.%d", mins, rem / 6);
    }

    static String clock(long millis) {
        long total = Math.max(0L, (millis + 999L) / 1000L);
        return String.format(Locale.ROOT, "%02d:%02d", total / 60L, total % 60L);
    }
}
