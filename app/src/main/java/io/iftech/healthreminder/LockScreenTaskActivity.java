package io.iftech.healthreminder;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 锁屏任务页：带 showWhenLocked，亮屏没解锁时整页盖在锁屏上。
 * 版式跟 App 里的任务页一致：标题 + 日期 + 进度、微习惯、按分类分组的任务、已完成。
 * 这里只做「看 + 勾」，不提供新建/编辑，避免在锁屏上弹出键盘和弹窗。
 */
public final class LockScreenTaskActivity extends Activity {

    /** 页面是否真的显示出来了：服务用它判断直接拉起有没有被系统拦掉。 */
    static volatile boolean SHOWING;

    private static final int KIND_TASK = 1;
    private static final int KIND_HABIT = 2;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private BroadcastReceiver unlockReceiver;

    private LinearLayout headerHost;
    private LinearLayout listContainer;
    private ScrollView scroll;

    private long dayStart;
    private boolean habitExpanded = true;
    private boolean habitDoneExpanded = false;
    private boolean completedExpanded = true;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        dayStart = ReminderRecord.dayStart(System.currentTimeMillis());

        try {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) manager.cancel(LockScreenCardService.LAUNCH_NOTIFICATION_ID);
        } catch (RuntimeException ignored) { }

        ReminderDebug.note(this, "锁屏任务页已打开");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiPalette.page());
        setContentView(root);

        headerHost = new LinearLayout(this);
        headerHost.setOrientation(LinearLayout.VERTICAL);
        root.addView(headerHost, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(dp(20), dp(4), dp(20), dp(28));
        scroll.addView(listContainer, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        render();
        registerUnlockReceiver();
    }

    @Override protected void onResume() {
        super.onResume();
        SHOWING = true;
        LockScreenCardService.cancelLaunch(this);
    }

    @Override protected void onPause() {
        SHOWING = false;
        super.onPause();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        render();
    }

    @Override protected void onDestroy() {
        SHOWING = false;
        if (unlockReceiver != null) {
            try { unregisterReceiver(unlockReceiver); } catch (IllegalArgumentException ignored) { }
            unlockReceiver = null;
        }
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void registerUnlockReceiver() {
        unlockReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String action = intent == null ? "" : intent.getAction();
                if (Intent.ACTION_USER_PRESENT.equals(action) || Intent.ACTION_SCREEN_OFF.equals(action)) {
                    finish();
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(unlockReceiver, filter);
        // 没人操作时自动收，别一直亮着屏。
        handler.postDelayed(this::finish, 60_000);
    }

    // ---------------------------------------------------------------- 页面

    private void render() {
        if (headerHost == null || listContainer == null) return;
        List<ReminderSettings.Rule> tasks = tasksToday();
        int done = 0;
        for (ReminderSettings.Rule task : tasks) {
            if (isTaskDone(task)) done++;
        }
        headerHost.removeAllViews();
        headerHost.addView(buildHeader(done, tasks.size()));

        listContainer.removeAllViews();

        // 微习惯和 App 任务页一样排在最前面
        View habits = buildHabitSection();
        if (habits != null) listContainer.addView(habits);

        // 任务按分类分组，只有多个分类时才显示分组标题
        List<TaskCategories.Category> cats = TaskCategories.all(this);
        Map<Integer, List<ReminderSettings.Rule>> pendingByCat = new HashMap<>();
        List<ReminderSettings.Rule> finished = new ArrayList<>();
        for (TaskCategories.Category cat : cats) {
            pendingByCat.put(cat.id, new ArrayList<>());
        }
        for (ReminderSettings.Rule task : tasks) {
            if (isTaskDone(task)) {
                finished.add(task);
                continue;
            }
            int catId = pendingByCat.containsKey(task.categoryId) ? task.categoryId : 0;
            List<ReminderSettings.Rule> list = pendingByCat.get(catId);
            if (list != null) list.add(task);
        }
        // 和任务页一样按用户拖动过的顺序排
        for (TaskCategories.Category cat : cats) {
            List<ReminderSettings.Rule> pending = pendingByCat.get(cat.id);
            if (pending == null || pending.isEmpty()) continue;
            List<ReminderSettings.Rule> sorted =
                    TaskOrder.sort(this, ReminderSettings.MODULE_TASK, pending);
            pending.clear();
            pending.addAll(sorted);
        }
        finished = TaskOrder.sort(this, ReminderSettings.MODULE_TASK, finished);

        boolean showHeaders = cats.size() > 1;
        boolean anyPending = false;
        for (TaskCategories.Category cat : cats) {
            List<ReminderSettings.Rule> pending = pendingByCat.get(cat.id);
            if (pending == null || pending.isEmpty()) continue;
            anyPending = true;
            if (showHeaders) {
                int totalCount = pending.size();
                for (ReminderSettings.Rule task : finished) {
                    if (task.categoryId == cat.id) totalCount++;
                }
                listContainer.addView(buildSectionHeader(cat.name,
                        String.valueOf(totalCount), null, null));
            }
            LinearLayout card = TaskRowKit.groupCard(this);
            for (int i = 0; i < pending.size(); i++) {
                if (i > 0) card.addView(TaskRowKit.divider(this));
                card.addView(buildTaskRow(pending.get(i)));
            }
            listContainer.addView(card);
        }

        if (!anyPending && finished.isEmpty()) {
            LinearLayout card = TaskRowKit.groupCard(this);
            TextView hint = text("今天没有任务", 13, UiPalette.MUTED, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(dp(16), dp(24), dp(16), dp(24));
            card.addView(hint);
            listContainer.addView(card);
        }

        if (!finished.isEmpty()) {
            View header = buildSectionHeader("已完成", String.valueOf(finished.size()),
                    completedExpanded ? "⌃" : "⌄", v -> {
                        completedExpanded = !completedExpanded;
                        render();
                    });
            listContainer.addView(header);
            if (completedExpanded) {
                LinearLayout card = TaskRowKit.groupCard(this);
                for (int i = 0; i < finished.size(); i++) {
                    if (i > 0) card.addView(TaskRowKit.divider(this));
                    card.addView(buildTaskRow(finished.get(i)));
                }
                listContainer.addView(card);
            }
        }
    }

    private View buildHeader(int done, int total) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(20), dp(14), dp(20), dp(12));

        GradientDrawable headBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                UiPalette.headGradient());
        float radius = dp(24);
        headBg.setCornerRadii(new float[]{0, 0, 0, 0, radius, radius, radius, radius});
        header.setBackground(headBg);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = text("任务", 26, UiPalette.INK, true);
        title.setLetterSpacing(0.01f);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView close = text("×", 24, UiPalette.MUTED, false);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(12), 0, dp(6), dp(2));
        close.setContentDescription("关闭");
        close.setOnClickListener(v -> finish());
        row.addView(close);
        header.addView(row);

        TextView dateChip = text(todayLabel(), 12, UiPalette.ACCENT, true);
        dateChip.setPadding(dp(12), dp(7), dp(12), dp(7));
        dateChip.setBackground(FormKit.round(this, UiPalette.PALE, 12));
        LinearLayout.LayoutParams dateParams = new LinearLayout.LayoutParams(-2, -2);
        dateParams.topMargin = dp(8);
        header.addView(dateChip, dateParams);

        LinearLayout meta = new LinearLayout(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        meta.addView(text(total + " 条", 12, UiPalette.MUTED, false),
                new LinearLayout.LayoutParams(0, -2, 1f));
        if (total > 0) {
            meta.addView(text(done + " / " + total, 12,
                    done >= total ? UiPalette.ACCENT : UiPalette.MUTED, true));
        }
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
        metaParams.topMargin = dp(8);
        header.addView(meta, metaParams);

        if (total > 0) {
            int filled = Math.max(0, Math.min(done, total));
            LinearLayout bar = new LinearLayout(this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            GradientDrawable track = new GradientDrawable();
            track.setCornerRadius(dp(4));
            track.setColor(UiPalette.SOFT);
            bar.setBackground(track);
            if (filled > 0) {
                View fill = new View(this);
                GradientDrawable fillBg = new GradientDrawable();
                fillBg.setCornerRadius(dp(4));
                fillBg.setColor(UiPalette.ACCENT);
                fill.setBackground(fillBg);
                bar.addView(fill, new LinearLayout.LayoutParams(0, -1, filled));
            }
            if (total - filled > 0) {
                View rest = new View(this);
                bar.addView(rest, new LinearLayout.LayoutParams(0, -1, total - filled));
            }
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, dp(8));
            barParams.topMargin = dp(10);
            header.addView(bar, barParams);
        }
        return header;
    }

    private String todayLabel() {
        java.text.SimpleDateFormat format =
                new java.text.SimpleDateFormat("今天 · M月d日 EEEE", Locale.CHINA);
        return format.format(new java.util.Date());
    }

    // -------------------------------------------------------------- 微习惯

    private View buildHabitSection() {
        List<Habits.Habit> todayHabits = Habits.todayScheduled(this);
        if (todayHabits.isEmpty()) return null;

        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, dp(6), 0, dp(6));

        int completed = Habits.countCompletedToday(this, dayStart);
        int total = todayHabits.size();
        View habitHeader = buildSectionHeader("微习惯", completed + "/" + total,
                habitExpanded ? "⌃" : "⌄", v -> {
                    habitExpanded = !habitExpanded;
                    render();
                });
        section.addView(habitHeader);
        if (!habitExpanded) return section;

        List<Habits.Habit> pendingHabits = new ArrayList<>();
        List<Habits.Habit> doneHabits = new ArrayList<>();
        for (Habits.Habit habit : todayHabits) {
            if (Habits.isCompletedToday(this, habit.id, dayStart)) doneHabits.add(habit);
            else pendingHabits.add(habit);
        }

        LinearLayout card = TaskRowKit.groupCard(this);
        if (pendingHabits.isEmpty()) {
            TextView allDone = text("今天的习惯都做完了", 13, UiPalette.INK, true);
            allDone.setGravity(Gravity.CENTER);
            allDone.setPadding(dp(16), dp(18), dp(16), dp(18));
            card.addView(allDone);
        } else {
            for (int i = 0; i < pendingHabits.size(); i++) {
                if (i > 0) card.addView(TaskRowKit.divider(this));
                card.addView(buildHabitRow(pendingHabits.get(i), false));
            }
        }
        section.addView(card);

        if (!doneHabits.isEmpty()) {
            View doneHeader = buildSectionHeader("已完成", String.valueOf(doneHabits.size()),
                    habitDoneExpanded ? "⌃" : "⌄", v -> {
                        habitDoneExpanded = !habitDoneExpanded;
                        render();
                    });
            section.addView(doneHeader);
            if (habitDoneExpanded) {
                LinearLayout doneCard = TaskRowKit.groupCard(this);
                for (int i = 0; i < doneHabits.size(); i++) {
                    if (i > 0) doneCard.addView(TaskRowKit.divider(this));
                    doneCard.addView(buildHabitRow(doneHabits.get(i), true));
                }
                section.addView(doneCard);
            }
        }
        return section;
    }

    // ---------------------------------------------------------------- 行

    private View buildTaskRow(final ReminderSettings.Rule task) {
        final boolean done = isTaskDone(task);
        LinearLayout row = TaskRowKit.mainRow(this);
        TextView box = TaskRowKit.circleCheck(this, done, v -> toggle(KIND_TASK, task.id));
        row.addView(box, TaskRowKit.checkParams(this));

        if (task.color >= 0) {
            int kind = UiPalette.colorKind(task.color, task.title);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(done ? UiPalette.categoryFill(kind) : Color.TRANSPARENT);
            circle.setStroke(dp(2), done ? UiPalette.categoryFill(kind)
                    : UiPalette.categoryStroke(kind));
            box.setBackground(circle);

            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setCornerRadius(dp(12));
            rowBg.setColor(mixWithSurface(UiPalette.categoryFill(kind), 0.16f));
            row.setBackground(rowBg);
        }

        TextView title = TaskRowKit.title(this,
                task.title.isEmpty() ? "未命名任务" : task.title, done);
        row.addView(title, TaskRowKit.titleParams(this));

        List<ReminderSettings.Rule> subtasks = Subtasks.of(this, task.id);
        if (!subtasks.isEmpty()) {
            int subDone = 0;
            for (ReminderSettings.Rule sub : subtasks) {
                if (Subtasks.doneToday(this, task.id, sub.title, dayStart)) subDone++;
            }
            TextView badge = text(subDone + "/" + subtasks.size(), 11,
                    subDone >= subtasks.size() ? UiPalette.ACCENT : UiPalette.MUTED, true);
            badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            badge.setBackground(FormKit.round(this, UiPalette.PALE, 8));
            LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, -2);
            badgeParams.leftMargin = dp(8);
            row.addView(badge, badgeParams);
        }

        row.setOnClickListener(v -> toggle(KIND_TASK, task.id));
        return row;
    }

    private View buildHabitRow(final Habits.Habit habit, boolean done) {
        LinearLayout row = TaskRowKit.mainRow(this);
        TextView box = TaskRowKit.circleCheck(this, done, v -> toggle(KIND_HABIT, habit.id));
        row.addView(box, TaskRowKit.checkParams(this));

        TextView title = TaskRowKit.title(this, habit.title, done);
        row.addView(title, TaskRowKit.titleParams(this));

        // 不是每天都做的习惯，右侧用一排小点标出星期，和任务页一致
        if ((habit.frequencyMask & 127) != 127) {
            int[] bits = {1, 2, 4, 8, 16, 32, 64};
            LinearLayout dotsRow = new LinearLayout(this);
            dotsRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int bit : bits) {
                TextView dot = new TextView(this);
                dot.setText(Habits.getDayLabel(bit));
                dot.setTextSize(10);
                dot.setGravity(Gravity.CENTER);
                boolean selected = (habit.frequencyMask & bit) != 0;
                dot.setTextColor(selected ? UiPalette.ACCENT : UiPalette.DISABLED);
                dot.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
                LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(17), dp(18));
                dotParams.leftMargin = dp(2);
                dotsRow.addView(dot, dotParams);
            }
            row.addView(dotsRow);
        }

        row.setOnClickListener(v -> toggle(KIND_HABIT, habit.id));
        return row;
    }

    private void toggle(int kind, int id) {
        LockCardActions.toggle(this, kind, id);
        render();
    }

    private boolean isTaskDone(ReminderSettings.Rule task) {
        return ReminderSettings.completedAt(this, task.id, dayStart) > 0L;
    }

    private List<ReminderSettings.Rule> tasksToday() {
        List<Integer> ideaIds = FocusStore.ideaRuleIds(this);
        List<ReminderSettings.Rule> result = new ArrayList<>();
        for (ReminderSettings.Rule task : Tasks.forDay(this, dayStart)) {
            if (!ideaIds.contains(task.id)) result.add(task);
        }
        return result;
    }

    private View buildSectionHeader(String name, String count, String action,
                                    View.OnClickListener onAction) {
        return TaskRowKit.sectionHeader(this, name, count, action, onAction);
    }

    /** 把颜色混一点到卡片底色里，作为整行底色（深色主题也能看）。 */
    private int mixWithSurface(int color, float ratio) {
        int surface = UiPalette.SURFACE;
        int r = (int) (Color.red(color) * ratio + Color.red(surface) * (1 - ratio));
        int g = (int) (Color.green(color) * ratio + Color.green(surface) * (1 - ratio));
        int b = (int) (Color.blue(color) * ratio + Color.blue(surface) * (1 - ratio));
        return Color.rgb(r, g, b);
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
