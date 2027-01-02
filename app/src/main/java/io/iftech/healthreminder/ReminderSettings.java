package io.iftech.healthreminder;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

final class ReminderSettings {
    static final String[] TYPES = {"喝水", "护眼", "走动", "放松颈椎"};
    static final String MODULE_BODY = "body";
    static final String MODULE_TASK = "task";
    /** 任务总览提醒：一个独立规则，到点弹一页列出全部任务。 */
    static final String MODULE_TASK_ALL = "task_all";
    /** 子任务：挂在某个任务下的小条目，不单独排闹钟。 */
    static final String MODULE_SUBTASK = "subtask";
    /** 白板：只活今天的草稿清单，复用任务页 UI，不入任务表。 */
    static final String MODULE_BOARD = "board";
    /** 每日复盘：一条固定规则 + 每天一句话，不混进事项列表。 */
    static final String MODULE_REVIEW = "review";
    /** 微习惯单独提醒：只有用户显式配置后才存在，默认微习惯不排闹钟。 */
    static final String MODULE_HABIT = "habit";
    /** 休息霸屏：到点自动遮挡手机一段时间，复用睡眠拦截的无障碍遮挡。 */
    static final String MODULE_REST = "rest";
    static final String KEY_ENABLED = "enabled";
    private static final String PREFS = "reminder_settings";
    private static final String RULES_KEY = "reminder_rules_v2";
    private static final String ROUTINE_RULES_KEY = "routine_rules_v1";
    static final int ROUTINE_WAKE_ID = 1000001;
    static final int ROUTINE_SLEEP_ID = 1000002;
    static final int ROUTINE_REST_ID = 1000003;

    /** 一次页面渲染会多次读取同一份规则 JSON，按原始字符串缓存解码结果。 */
    private static final Object RULES_CACHE_LOCK = new Object();
    private static String rulesCacheRaw;
    private static List<Rule> rulesCache;

    static final class Rule {
        final int id;
        final String title;
        /** 自定义图标（单个字符/符号）；为空时显示标题首字。 */
        final String icon;
        final String reminderMessage;
        final String overlayArtwork;
        /** 用户自选颜色（UiPalette 类目色编号 0..7）；-1 表示跟随标题自动配色。 */
        final int color;
        static final int COLOR_AUTO = -1;
        final int start;
        final int end;
        final int interval;
        final int intervalSeconds;
        final int dailyTarget;
        final boolean remindAfterTarget;
        final boolean enabled;
        final boolean specificTimeMode;
        final List<Integer> timePointsSeconds;
        /** 所属模块：body（身体）/ task（任务）/ card（卡片与答题）。 */
        final String module;
        /** 卡片模块引用的卡片集 id；其他模块为空串。 */
        final String deckId;
        /** 卡片模块是否答题模式（弹一题→输入→退出）。 */
        final boolean quiz;
        /** 每周重复的星期掩码（周一=1 … 周日=64）；0 表示每天。 */
        final int daysMask;
        /** 单次提醒的时间戳；0 表示不是单次。 */
        final long onceAt;
        /** 子任务步骤序号（从 0 开始）；非子任务固定为 0。 */
        final int step;
        /** 任务分类 ID；0 表示默认分类。 */
        final int categoryId;

        Rule(int id, String title, int start, int end, int interval, boolean enabled) {
            this(id, title, start, end, interval, 3, false, enabled);
        }
        Rule(int id, String title, int start, int end, int interval, int dailyTarget, boolean enabled) {
            this(id, title, start, end, interval, dailyTarget, false, enabled);
        }
        Rule(int id, String title, int start, int end, int interval, int dailyTarget, boolean remindAfterTarget, boolean enabled) {
            this(id, title, start, end, interval, interval * 60, dailyTarget, remindAfterTarget, enabled);
        }
        private Rule(int id, String title, int start, int end, int interval, int intervalSeconds,
                     int dailyTarget, boolean remindAfterTarget, boolean enabled) {
            this(id, title, start, end, interval, intervalSeconds, dailyTarget, remindAfterTarget,
                    enabled, false, new ArrayList<>());
        }

        private Rule(int id, String title, int start, int end, int interval, int intervalSeconds,
                     int dailyTarget, boolean remindAfterTarget, boolean enabled,
                     boolean specificTimeMode, List<Integer> timePointsSeconds) {
            this(id, title, start, end, interval, intervalSeconds, dailyTarget, remindAfterTarget,
                    enabled, specificTimeMode, timePointsSeconds, "");
        }

        private Rule(int id, String title, int start, int end, int interval, int intervalSeconds,
                     int dailyTarget, boolean remindAfterTarget, boolean enabled,
                     boolean specificTimeMode, List<Integer> timePointsSeconds, String reminderMessage) {
            this(id, title, start, end, interval, intervalSeconds, dailyTarget, remindAfterTarget,
                    enabled, specificTimeMode, timePointsSeconds, reminderMessage, "");
        }

        private Rule(int id, String title, int start, int end, int interval, int intervalSeconds,
                     int dailyTarget, boolean remindAfterTarget, boolean enabled,
                     boolean specificTimeMode, List<Integer> timePointsSeconds,
                     String reminderMessage, String icon) {
            this(id, title, start, end, interval, intervalSeconds, dailyTarget, remindAfterTarget,
                    enabled, specificTimeMode, timePointsSeconds, reminderMessage, icon,
                    ReminderArtworkCatalog.DEFAULT, COLOR_AUTO);
        }

        private Rule(int id, String title, int start, int end, int interval, int intervalSeconds,
                     int dailyTarget, boolean remindAfterTarget, boolean enabled,
                     boolean specificTimeMode, List<Integer> timePointsSeconds,
                     String reminderMessage, String icon, String overlayArtwork, int color) {
            this(id, title, start, end, interval, intervalSeconds, dailyTarget, remindAfterTarget,
                    enabled, specificTimeMode, timePointsSeconds, reminderMessage, icon,
                    overlayArtwork, color, MODULE_BODY, "", false, 0, 0L);
        }

        private Rule(int id, String title, int start, int end, int interval, int intervalSeconds,
                     int dailyTarget, boolean remindAfterTarget, boolean enabled,
                     boolean specificTimeMode, List<Integer> timePointsSeconds,
                     String reminderMessage, String icon, String overlayArtwork, int color,
                     String module, String deckId, boolean quiz, int daysMask, long onceAt) {
            this(id, title, start, end, interval, intervalSeconds, dailyTarget, remindAfterTarget,
                    enabled, specificTimeMode, timePointsSeconds, reminderMessage, icon,
                    overlayArtwork, color, module, deckId, quiz, daysMask, onceAt, 0, 0);
        }

        private Rule(int id, String title, int start, int end, int interval, int intervalSeconds,
                     int dailyTarget, boolean remindAfterTarget, boolean enabled,
                     boolean specificTimeMode, List<Integer> timePointsSeconds,
                     String reminderMessage, String icon, String overlayArtwork, int color,
                     String module, String deckId, boolean quiz, int daysMask, long onceAt, int step, int categoryId) {
            this.id = id;
            this.title = title;
            this.icon = icon == null ? "" : icon.trim();
            this.reminderMessage = reminderMessage == null ? "" : reminderMessage.trim();
            this.overlayArtwork = overlayArtwork == null || ReminderArtworkCatalog.drawable(overlayArtwork) == 0
                    ? ReminderArtworkCatalog.DEFAULT : overlayArtwork;
            this.color = color >= 0 && color < UiPalette.COLOR_COUNT ? color : COLOR_AUTO;
            this.start = start;
            this.end = end;
            this.interval = interval;
            this.intervalSeconds = Math.max(1, intervalSeconds);
            this.dailyTarget = Math.max(1, dailyTarget);
            this.remindAfterTarget = remindAfterTarget;
            this.enabled = enabled;
            this.specificTimeMode = specificTimeMode;
            TreeSet<Integer> sortedTimes = new TreeSet<>();
            if (timePointsSeconds != null) {
                for (int seconds : timePointsSeconds) {
                    if (seconds >= 0 && seconds < 24 * 60 * 60) sortedTimes.add(seconds);
                }
            }
            this.timePointsSeconds = java.util.Collections.unmodifiableList(new ArrayList<>(sortedTimes));
            this.module = module == null || module.trim().isEmpty() ? MODULE_BODY : module.trim();
            this.deckId = deckId == null ? "" : deckId.trim();
            this.quiz = quiz;
            this.daysMask = daysMask & 0x7f;
            this.onceAt = Math.max(0L, onceAt);
            this.step = step;
            this.categoryId = categoryId;
        }

        boolean isBodyModule() { return MODULE_BODY.equals(module); }
        boolean isTaskModule() { return MODULE_TASK.equals(module); }
        boolean isTaskAllModule() { return MODULE_TASK_ALL.equals(module); }
        boolean isSubtaskModule() { return MODULE_SUBTASK.equals(module); }
        boolean isReviewModule() { return MODULE_REVIEW.equals(module); }
        boolean isHabitModule() { return MODULE_HABIT.equals(module); }
        boolean isRestModule() { return MODULE_REST.equals(module); }

        /** 单次提醒（指定日期时间，只响一次）。 */
        boolean isOnceSchedule() { return onceAt > 0L; }

        /** 每周重复（指定星期 + 时间点）。 */
        boolean isWeeklySchedule() { return !isOnceSchedule() && daysMask != 0; }

        /** 该星期几（Calendar.DAY_OF_WEEK 的 1..7）是否触发。 */
        boolean matchesWeekday(int calendarDayOfWeek) {
            if (daysMask == 0) return true;
            int bit = calendarDayOfWeek == Calendar.SUNDAY ? 64 : (1 << (calendarDayOfWeek - Calendar.MONDAY));
            return (daysMask & bit) != 0;
        }

        static Rule withIntervalSeconds(int id, String title, int start, int end, int intervalSeconds,
                                        int dailyTarget, boolean remindAfterTarget, boolean enabled) {
            return new Rule(id, title, start, end, Math.max(1, (intervalSeconds + 59) / 60), intervalSeconds,
                    dailyTarget, remindAfterTarget, enabled);
        }

        static Rule withSpecificTimes(int id, String title, int start, int end, int intervalSeconds,
                                      List<Integer> timePointsSeconds, int dailyTarget,
                                      boolean remindAfterTarget, boolean enabled) {
            return new Rule(id, title, start, end, Math.max(1, (intervalSeconds + 59) / 60), intervalSeconds,
                    dailyTarget, remindAfterTarget, enabled, true, timePointsSeconds);
        }

        Rule withTitle(String value) {
            return new Rule(id, value == null ? "" : value.trim(), start, end, interval, intervalSeconds,
                    dailyTarget, remindAfterTarget, enabled, specificTimeMode, timePointsSeconds,
                    reminderMessage, icon, overlayArtwork, color, module, deckId, quiz, daysMask, onceAt, step, categoryId);
        }

        Rule withReminderMessage(String message) {
            return new Rule(id, title, start, end, interval, intervalSeconds, dailyTarget,
                    remindAfterTarget, enabled, specificTimeMode, timePointsSeconds, message, icon, overlayArtwork, color,
                    module, deckId, quiz, daysMask, onceAt, step, categoryId);
        }

        Rule withIcon(String value) {
            return new Rule(id, title, start, end, interval, intervalSeconds, dailyTarget,
                    remindAfterTarget, enabled, specificTimeMode, timePointsSeconds, reminderMessage, value, overlayArtwork, color,
                    module, deckId, quiz, daysMask, onceAt, step, categoryId);
        }

        Rule withOverlayArtwork(String value) {
            return new Rule(id, title, start, end, interval, intervalSeconds, dailyTarget,
                    remindAfterTarget, enabled, specificTimeMode, timePointsSeconds,
                    reminderMessage, icon, value, color, module, deckId, quiz, daysMask, onceAt, step, categoryId);
        }

        Rule withColor(int value) {
            return new Rule(id, title, start, end, interval, intervalSeconds, dailyTarget,
                    remindAfterTarget, enabled, specificTimeMode, timePointsSeconds,
                    reminderMessage, icon, overlayArtwork, value, module, deckId, quiz, daysMask, onceAt, step, categoryId);
        }

        Rule withEnabled(boolean value) {
            return new Rule(id, title, start, end, interval, intervalSeconds, dailyTarget,
                    remindAfterTarget, value, specificTimeMode, timePointsSeconds,
                    reminderMessage, icon, overlayArtwork, color, module, deckId, quiz, daysMask, onceAt, step, categoryId);
        }

        Rule withModule(String value) {
            return new Rule(id, title, start, end, interval, intervalSeconds, dailyTarget,
                    remindAfterTarget, enabled, specificTimeMode, timePointsSeconds,
                    reminderMessage, icon, overlayArtwork, color, value, deckId, quiz, daysMask, onceAt, step, categoryId);
        }

        Rule withDeck(String value, boolean quizMode) {
            return new Rule(id, title, start, end, interval, intervalSeconds, dailyTarget,
                    remindAfterTarget, enabled, specificTimeMode, timePointsSeconds,
                    reminderMessage, icon, overlayArtwork, color, module, value, quizMode, daysMask, onceAt, step, categoryId);
        }

        Rule withSchedule(boolean specificTimes, List<Integer> points, int weekdays, long onceMillis) {
            return new Rule(id, title, start, end, interval, intervalSeconds, dailyTarget,
                    remindAfterTarget, enabled, specificTimes, points,
                    reminderMessage, icon, overlayArtwork, color, module, deckId, quiz, weekdays, onceMillis, step, categoryId);
        }

        Rule withStep(int value) {
            return new Rule(id, title, start, end, interval, intervalSeconds, dailyTarget,
                    remindAfterTarget, enabled, specificTimeMode, timePointsSeconds,
                    reminderMessage, icon, overlayArtwork, color, module, deckId, quiz, daysMask, onceAt, value, categoryId);
        }

        Rule withCategory(int value) {
            return new Rule(id, title, start, end, interval, intervalSeconds, dailyTarget,
                    remindAfterTarget, enabled, specificTimeMode, timePointsSeconds,
                    reminderMessage, icon, overlayArtwork, color, module, deckId, quiz, daysMask, onceAt, step, value);
        }

        /** 内置图片图标的存储值；没有设置图片图标时返回空串。 */
        String iconImage() {
            return ItemIconCatalog.isImageIcon(icon) ? icon : "";
        }

        /** 卡片徽标文字：图片图标取标题首字，自定义符号优先，否则取标题首字。 */
        String badgeText() {
            if (!icon.isEmpty() && !ItemIconCatalog.isImageIcon(icon)) return icon;
            return title.isEmpty() ? "·" : title.substring(0, 1);
        }

    }

    private ReminderSettings() { }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) { return prefs(context).getBoolean(KEY_ENABLED, false); }
    static boolean usageOnly(Context context) { return prefs(context).getBoolean("usage_only", false); }
    static boolean blockEnabled(Context context) { return prefs(context).getBoolean("block_enabled", false); }
    static boolean screenOffAlarm(Context context) { return prefs(context).getBoolean("screen_off_alarm", false); }
    static boolean screenOffSound(Context context) { return prefs(context).getBoolean("screen_off_sound", true); }
    static boolean screenOffVibrate(Context context) { return prefs(context).getBoolean("screen_off_vibrate", false); }
    static String screenOffRingtone(Context context) { return prefs(context).getString("screen_off_ringtone", null); }

    /** 保活壁纸来源：内置壁纸或相册图片。 */
    static String wallpaperSource(Context context) {
        return prefs(context).getString("wallpaper_source", WallpaperCatalog.SOURCE_BUILTIN);
    }

    static void setWallpaperSource(Context context, String source) {
        prefs(context).edit().putString("wallpaper_source", source).apply();
    }

    static String wallpaperBuiltinId(Context context) {
        return prefs(context).getString("wallpaper_builtin", WallpaperCatalog.DEFAULT);
    }

    static void setWallpaperBuiltinId(Context context, String id) {
        prefs(context).edit().putString("wallpaper_builtin", id).apply();
    }

    static String wallpaperUserUri(Context context) {
        return prefs(context).getString("wallpaper_user_uri", null);
    }

    static void setWallpaperUserUri(Context context, String uri) {
        prefs(context).edit().putString("wallpaper_user_uri", uri).apply();
    }

    static Set<String> whitelist(Context context) {
        return new HashSet<>(prefs(context).getStringSet("whitelist", new HashSet<>()));
    }

    static Set<String> blockPackages(Context context) {
        return new HashSet<>(prefs(context).getStringSet("block_packages", new HashSet<>()));
    }

    static void saveWhitelist(Context context, Set<String> packages) {
        prefs(context).edit().putStringSet("whitelist", new HashSet<>(packages)).apply();
        ReminderScheduler.update(context);
    }

    static List<Rule> rules(Context context) {
        String encoded = prefs(context).getString(RULES_KEY, null);
        if (encoded == null) return migrateRules(context);
        synchronized (RULES_CACHE_LOCK) {
            if (encoded.equals(rulesCacheRaw) && rulesCache != null) {
                return new ArrayList<>(rulesCache);
            }
        }
        List<Rule> decoded = decodeRules(encoded);
        synchronized (RULES_CACHE_LOCK) {
            rulesCacheRaw = encoded;
            rulesCache = decoded;
        }
        return new ArrayList<>(decoded);
    }

    static List<Rule> routineRules(Context context) {
        String encoded = prefs(context).getString(ROUTINE_RULES_KEY, null);
        if (encoded != null) {
            ArrayList<Rule> result = decodeRules(encoded);
            if (findRule(result, ROUTINE_REST_ID) == null) {
                result.add(restRule());
                writeRules(context, ROUTINE_RULES_KEY, result);
            }
            return result;
        }
        ArrayList<Rule> defaults = new ArrayList<>();
        defaults.add(routineRule(ROUTINE_WAKE_ID, "起床", 7 * 3600,
                "morning_scene", "早上好，该起床啦！"));
        defaults.add(routineRule(ROUTINE_SLEEP_ID, "睡眠", 22 * 3600,
                "sleep_scene", "主人，该睡觉啦，再不睡种子就发不了芽了！"));
        defaults.add(restRule());
        writeRules(context, ROUTINE_RULES_KEY, defaults);
        return defaults;
    }

    private static Rule restRule() {
        ArrayList<Integer> times = new ArrayList<>();
        times.add(15 * 3600);
        return Rule.withSpecificTimes(ROUTINE_REST_ID, "休息", 0, 0, 24 * 3600,
                        times, 1, false, false)
                .withModule(MODULE_REST)
                .withReminderMessage("该放下手机休息一下了")
                .withIcon("歇")
                .withOverlayArtwork("sleep_scene");
    }

    static Rule restRule(Context context) {
        for (Rule rule : routineRules(context)) {
            if (rule.isRestModule()) return rule;
        }
        Rule fallback = restRule();
        ArrayList<Rule> all = new ArrayList<>(routineRules(context));
        all.add(fallback);
        saveRoutineRules(context, all);
        return fallback;
    }

    static void saveRestRule(Context context, Rule rule) {
        ArrayList<Rule> all = new ArrayList<>(routineRules(context));
        boolean replaced = false;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).isRestModule()) {
                all.set(i, rule);
                replaced = true;
                break;
            }
        }
        if (!replaced) all.add(rule);
        saveRoutineRules(context, all);
    }

    private static Rule routineRule(int id, String title, int secondOfDay, String artwork, String message) {
        int minute = secondOfDay / 60;
        ArrayList<Integer> times = new ArrayList<>();
        times.add(secondOfDay);
        return Rule.withSpecificTimes(id, title, minute, minute, 24 * 60 * 60,
                        times, 1, false, true)
                .withReminderMessage(message)
                .withIcon(title.equals("起床") ? "☀" : "月")
                .withOverlayArtwork(artwork);
    }

    static List<Rule> scheduledRules(Context context) {
        ArrayList<Rule> all = new ArrayList<>(rules(context));
        all.addAll(routineRules(context));
        return all;
    }

    /** 还有界面入口的模块。老版本删掉的模块（如 card）留下的规则，用户在界面上改不到、也删不掉。 */
    static boolean hasUiModule(String module) {
        return MODULE_BODY.equals(module) || MODULE_TASK.equals(module)
                || MODULE_TASK_ALL.equals(module) || MODULE_SUBTASK.equals(module)
                || MODULE_BOARD.equals(module) || MODULE_REVIEW.equals(module)
                || MODULE_REST.equals(module) || "habit".equals(module);
    }

    /** 规则当前是否在提醒：任务额外看「单独提醒」覆盖是否开启。 */
    static boolean active(Context context, Rule rule) {
        if (rule == null) return false;
        if (rule.enabled) return true;
        return rule.isTaskModule() && SingleReminder.taskEnabled(context, rule.id);
    }

    /** 可排闹钟的模块：微习惯只有用户单独配置的规则才存在，其余遗留模块不响。 */
    static boolean schedulesAlarm(Rule rule) {
        return rule.isBodyModule() || rule.isTaskModule()
                || rule.isTaskAllModule() || rule.isReviewModule() || rule.isHabitModule()
                || rule.isRestModule();
    }

    /** 清掉没有界面入口的遗留规则：典型是卡片模块删除后还挂着的每日 9 点提醒。 */
    static int purgeLegacyRules(Context context) {
        List<Rule> all = new ArrayList<>(rules(context));
        int removed = 0;
        for (int i = all.size() - 1; i >= 0; i--) {
            Rule rule = all.get(i);
            if (hasUiModule(rule.module)) continue;
            ReminderScheduler.cancelRule(context, rule.id);
            ReminderDebug.note(context, "清理遗留提醒 id=" + rule.id + " title=" + rule.title
                    + " module=" + rule.module);
            all.remove(i);
            removed++;
        }
        if (removed > 0) writeRules(context, RULES_KEY, all);
        return removed;
    }

    static void saveRoutineRules(Context context, List<Rule> routines) {
        List<Rule> previous = routineRules(context);
        for (Rule rule : previous) {
            Rule updated = findRule(routines, rule.id);
            if (updated == null || !sameRule(rule, updated)) {
                ReminderScheduler.cancelRule(context, rule.id);
            }
        }
        for (Rule rule : routines) {
            if (findRule(previous, rule.id) == null) ReminderScheduler.resetNext(context, rule.id);
        }
        writeRules(context, ROUTINE_RULES_KEY, routines);
        ReminderScheduler.update(context);
    }

    private static ArrayList<Rule> decodeRules(String encoded) {
        ArrayList<Rule> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(encoded);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                int intervalSeconds = item.has("intervalSeconds")
                        ? item.getInt("intervalSeconds") : item.getInt("interval") * 60;
                Rule rule = Rule.withIntervalSeconds(item.getInt("id"), item.getString("title"), item.getInt("start"),
                        item.getInt("end"), intervalSeconds, item.optInt("dailyTarget", 3),
                        item.optBoolean("remindAfterTarget", false), item.optBoolean("enabled", true));
                boolean specificTimes = "times".equals(item.optString("scheduleMode", "interval"));
                ArrayList<Integer> times = new ArrayList<>();
                JSONArray points = item.optJSONArray("timePointsSeconds");
                if (points != null) {
                    for (int j = 0; j < points.length(); j++) {
                        int seconds = points.optInt(j, -1);
                        if (seconds >= 0 && seconds < 24 * 60 * 60) times.add(seconds);
                    }
                }
                rule = rule.withSchedule(specificTimes, times,
                        item.optInt("daysMask", 0), item.optLong("onceAt", 0L));
                rule = rule.withModule(item.optString("module", MODULE_BODY))
                        .withDeck(item.optString("deckId", ""), item.optBoolean("quiz", false));
                rule = rule.withStep(item.optInt("step", 0));
                rule = rule.withCategory(item.optInt("categoryId", 0));
                result.add(rule.withReminderMessage(item.optString("reminderMessage", ""))
                        .withIcon(item.optString("icon", ""))
                        .withColor(item.optInt("color", Rule.COLOR_AUTO))
                        .withOverlayArtwork(item.optString("overlayArtwork", ReminderArtworkCatalog.DEFAULT)));
            }
        } catch (JSONException ignored) { }
        return result;
    }

    private static List<Rule> migrateRules(Context context) {
        SharedPreferences p = prefs(context);
        // Fresh installs start empty; retain explicitly saved choices from the legacy app.
        Set<String> selected = p.getStringSet("types", new HashSet<>());
        ArrayList<Rule> result = new ArrayList<>();
        int id = 1;
        for (String title : TYPES) {
            if (!selected.contains(title)) continue;
            result.add(new Rule(id++, title, p.getInt("start_minute", 9 * 60),
                    p.getInt("end_minute", 18 * 60), p.getInt("interval", 30), true));
        }
        writeRules(context, RULES_KEY, result);
        return result;
    }

    static void saveRules(Context context, List<Rule> rules) {        List<Rule> previousRules = rules(context);
        for (Rule previous : previousRules) {
            Rule updated = findRule(rules, previous.id);
            if (updated == null || !sameRule(previous, updated)) {
                if (updated == null) SingleReminder.removeBody(context, previous.id);
                if (updated == null || !updated.isTaskModule()) SingleReminder.removeTask(context, previous.id);
                ReminderScheduler.cancelRule(context, previous.id);
            }
        }
        for (Rule updated : rules) {
            if (findRule(previousRules, updated.id) == null) {
                ReminderScheduler.resetNext(context, updated.id);
            }
        }
        writeRules(context, RULES_KEY, rules);
        ReminderScheduler.update(context);
    }

    private static Rule findRule(List<Rule> rules, int id) {
        for (Rule rule : rules) if (rule.id == id) return rule;
        return null;
    }

    /** 按模块取事项。 */
    static List<Rule> moduleRules(Context context, String module) {
        ArrayList<Rule> result = new ArrayList<>();
        for (Rule rule : rules(context)) {
            if (rule.module.equals(module)) result.add(rule);
        }
        return result;
    }

    /** 列表页（首页 / 事项页）展示的条目：每日复盘永远排第一，后面是在事项里建的（module=body）。
     *  任务、白板、子任务、想法、总览提醒都有自己的入口，一律不混进来。 */
    static List<Rule> listedRules(Context context) {
        List<Integer> ideaIds = FocusStore.ideaRuleIds(context);
        ArrayList<Rule> reviews = new ArrayList<>();
        ArrayList<Rule> body = new ArrayList<>();
        for (Rule rule : rules(context)) {
            if (ideaIds.contains(rule.id)) continue;
            if (rule.isReviewModule()) {
                if (ReviewStore.visible(context)) reviews.add(rule);
            }
            else if (MODULE_BODY.equals(rule.module)) body.add(rule);
        }
        ArrayList<Rule> kept = new ArrayList<>(reviews);
        kept.addAll(body);
        return kept;
    }

    static Rule ruleById(Context context, int ruleId) {
        return findRule(rules(context), ruleId);
    }

    /** 新增或替换一条事项（按 id 匹配），并重排闹钟。 */
    static void upsertRule(Context context, Rule rule) {
        List<Rule> all = new ArrayList<>(rules(context));
        boolean replaced = false;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id == rule.id) {
                all.set(i, rule);
                replaced = true;
                break;
            }
        }
        if (!replaced) all.add(rule);
        saveRules(context, all);
        // 保存规则后立即重排闹钟：以前只有回到首页 / 重启才会补排，
        // 卡片提醒设好后如果直接退出，下一个闹钟就一直是「未安排」。
        ReminderScheduler.update(context);
    }

    /** 批量移动任务分类：只改现存任务的分类，一次保存，子任务和其他模块不动。 */
    static int moveTasksToCategory(Context context, Set<Integer> ids, int categoryId) {
        if (ids.isEmpty()) return 0;
        List<Rule> all = new ArrayList<>(rules(context));
        int count = 0;
        boolean changed = false;
        for (int i = 0; i < all.size(); i++) {
            Rule rule = all.get(i);
            if (!ids.contains(rule.id) || !rule.isTaskModule()) continue;
            count++;
            if (rule.categoryId != categoryId) {
                all.set(i, rule.withCategory(categoryId));
                changed = true;
            }
        }
        if (changed) saveRules(context, all);
        return count;
    }

    /** 批量删除：一次读规则、一次写规则、一次重排闹钟，避免逐条删除造成主线程卡顿。 */
    static void deleteRules(Context context, Set<Integer> ids) {
        if (context == null || ids == null || ids.isEmpty()) return;
        List<Rule> all = new ArrayList<>(rules(context));
        boolean changed = false;
        for (int i = all.size() - 1; i >= 0; i--) {
            if (!ids.contains(all.get(i).id)) continue;
            all.remove(i);
            changed = true;
        }
        if (changed) saveRules(context, all);
    }

    static void deleteRule(Context context, int ruleId) {
        SingleReminder.removeBody(context, ruleId);
        SingleReminder.removeTask(context, ruleId);
        List<Rule> all = new ArrayList<>(rules(context));
        String title = "";
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id == ruleId) {
                title = all.get(i).title;
                all.remove(i);
            }
        }
        ReminderScheduler.cancelRule(context, ruleId);
        ReminderDebug.note(context, "删除规则 id=" + ruleId + " title=" + title + "，已取消闹钟");
        saveRules(context, all);
    }

    static void clearModule(Context context, String module) {
        List<Rule> all = new ArrayList<>(rules(context));
        int removed = 0;
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).module.equals(module)) {
                ReminderScheduler.cancelRule(context, all.get(i).id);
                all.remove(i);
                removed++;
            }
        }
        if (removed > 0) {
            ReminderDebug.note(context, "清空模块 " + module + "，删除 " + removed + " 条规则并取消闹钟");
        }
        saveRules(context, all);
    }

    /** 任务完成后是否每日重置，默认不重置。 */
    static boolean autoReset(Context context, int ruleId) {
        return prefs(context).getStringSet("task_auto_reset", new HashSet<>())
                .contains(String.valueOf(ruleId));
    }

    static void setAutoReset(Context context, int ruleId, boolean value) {
        Set<String> ids = new HashSet<>(prefs(context).getStringSet("task_auto_reset", new HashSet<>()));
        if (value) ids.add(String.valueOf(ruleId));
        else ids.remove(String.valueOf(ruleId));
        prefs(context).edit().putStringSet("task_auto_reset", ids).apply();
    }

    /** 只关心会影响排期的字段；颜色只是视觉设置，改动它不该重置下一次提醒。 */
    private static boolean sameRule(Rule first, Rule second) {
        return first.id == second.id && first.title.equals(second.title)
                && first.icon.equals(second.icon)
                && first.overlayArtwork.equals(second.overlayArtwork)
                && first.start == second.start && first.end == second.end
                && first.intervalSeconds == second.intervalSeconds && first.dailyTarget == second.dailyTarget
                && first.remindAfterTarget == second.remindAfterTarget && first.enabled == second.enabled
                && first.specificTimeMode == second.specificTimeMode
                && first.timePointsSeconds.equals(second.timePointsSeconds)
                && first.module.equals(second.module) && first.deckId.equals(second.deckId)
                && first.quiz == second.quiz && first.daysMask == second.daysMask
                && first.onceAt == second.onceAt;
    }

    private static void writeRules(Context context, String key, List<Rule> rules) {
        JSONArray array = new JSONArray();
        for (Rule rule : rules) {
            JSONObject item = new JSONObject();
            try {
                item.put("id", rule.id);
                item.put("title", rule.title);
                item.put("icon", rule.icon);
                item.put("color", rule.color);
                item.put("reminderMessage", rule.reminderMessage);
                item.put("overlayArtwork", rule.overlayArtwork);
                item.put("start", rule.start);
                item.put("end", rule.end);
                item.put("interval", rule.interval);
                item.put("intervalSeconds", rule.intervalSeconds);
                item.put("dailyTarget", rule.dailyTarget);
                item.put("remindAfterTarget", rule.remindAfterTarget);
                item.put("enabled", rule.enabled);
                item.put("scheduleMode", rule.specificTimeMode ? "times" : "interval");
                JSONArray timePoints = new JSONArray();
                for (int seconds : rule.timePointsSeconds) timePoints.put(seconds);
                item.put("timePointsSeconds", timePoints);
                item.put("module", rule.module);
                item.put("deckId", rule.deckId);
                item.put("quiz", rule.quiz);
                item.put("daysMask", rule.daysMask);
                item.put("onceAt", rule.onceAt);
                item.put("step", rule.step);
                item.put("categoryId", rule.categoryId);
                array.put(item);
            } catch (JSONException ignored) { }
        }
        prefs(context).edit().putString(key, array.toString()).apply();
    }

    static String reminderMessage(Context context, int ruleId, String action) {
        Rule rule = findRule(scheduledRules(context), ruleId);
        return rule != null && !rule.reminderMessage.isEmpty()
                ? rule.reminderMessage : ReminderActivity.pleaFor(action);
    }

    static String overlayArtwork(Context context, int ruleId) {
        Rule rule = findRule(scheduledRules(context), ruleId);
        return rule == null ? ReminderArtworkCatalog.DEFAULT : rule.overlayArtwork;
    }

    static int nextRuleId(Context context) {
        int max = 0;
        for (Rule rule : rules(context)) {
            // 微习惯单独提醒规则有自己的保留 id 区间，不能把普通规则的递增序列带进那个区间。
            if (rule.isHabitModule()) continue;
            max = Math.max(max, rule.id);
        }
        // 删除过的 id 不再回收：老闹钟还挂着这个 id，回收后会“变成”新规则，
        // 典型症状是删掉很久的提醒又在旧时间弹出来。
        int last = prefs(context).getInt("last_rule_id", 0);
        int next = Math.max(max, last) + 1;
        prefs(context).edit().putInt("last_rule_id", next).apply();
        return next;
    }

    static boolean isWithinWindow(Context context, long timeMillis) {
        for (Rule rule : rules(context)) if (rule.enabled && isWithinWindow(rule, timeMillis)) return true;
        return false;
    }

    static boolean isWithinWindow(Rule rule, long timeMillis) {
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(timeMillis);
        int minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        if (rule.start == rule.end) return true;
        return rule.start < rule.end ? minute >= rule.start && minute < rule.end : minute >= rule.start || minute < rule.end;
    }

    static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
        ReminderScheduler.update(context);
    }

    /** 单独启用某条提醒时同步打开总开关；返回是否帮忙打开了（用于提示）。 */
    static boolean ensureMasterEnabled(Context context) {
        if (enabled(context)) return false;
        setEnabled(context, true);
        return true;
    }

    static String nextType(Context context) {
        List<Rule> rules = scheduledRules(context);
        for (Rule rule : rules) if (rule.enabled) return rule.title;
        return "歇一歇";
    }

    private static String dayStamp(long timeMillis) {
        return new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                .format(new java.util.Date(timeMillis));
    }

    /** 某个任务/习惯达标的时间存在这里；没有记录返回 0。 */
    private static String doneAtKey(int ruleId, long timeMillis) {
        return "doneat_" + dayStamp(timeMillis) + "_" + ruleId;
    }

    static int completedToday(Context context, int ruleId) {
        String key = "done_" + dayStamp(System.currentTimeMillis()) + "_" + ruleId;
        return prefs(context).getInt(key, 0);
    }

    /** 某规则在 dayStart 当天达标的时间；没完成返回 0。 */
    static long completedAt(Context context, int ruleId, long dayStart) {
        return prefs(context).getLong(doneAtKey(ruleId, dayStart), 0L);
    }

    /** 取消一次完成计数（勾错了要能撤）。 */
    static void unmarkCompleted(Context context, int ruleId) {
        long now = System.currentTimeMillis();
        String key = "done_" + dayStamp(now) + "_" + ruleId;
        int count = Math.max(0, prefs(context).getInt(key, 0) - 1);
        SharedPreferences.Editor editor = prefs(context).edit().putInt(key, count);
        Rule rule = ruleById(context, ruleId);
        int target = Math.max(1, rule == null ? 1 : rule.dailyTarget);
        // 掉回未达标，完成时间也跟着撤掉，不然复盘里会显示一条假的完成
        if (count < target) editor.remove(doneAtKey(ruleId, now));
        editor.apply();
        if (count < target) {
            TaskNotes.remove(context, ruleId, now);
            SingleReminder.onOwnerCompletion(context, ruleId);
        }
    }

    static boolean markCompleted(Context context, int ruleId, int target) {
        long now = System.currentTimeMillis();
        String key = "done_" + dayStamp(now) + "_" + ruleId;
        int count = prefs(context).getInt(key, 0) + 1;
        SharedPreferences.Editor editor = prefs(context).edit().putInt(key, count);
        // 达标那一刻记下时间，复盘复制时用
        if (count >= Math.max(1, target)) editor.putLong(doneAtKey(ruleId, now), now);
        editor.apply();
        if (count >= target) SingleReminder.onOwnerCompletion(context, ruleId);
        // 游戏化：任意一项完成就记一笔「今天有坚持」
        if (GameSettings.isEnabled(context)) {
            GameProgress.markGlobalComplete(context, GameProgress.dayStart(System.currentTimeMillis()));
            DailyQuest.afterAction(context);
        }
        return count >= target;
    }
}
