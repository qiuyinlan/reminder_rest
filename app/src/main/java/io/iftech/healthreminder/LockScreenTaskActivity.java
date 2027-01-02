package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 锁屏任务页：带 showWhenLocked，亮屏没解锁时整页盖在锁屏上。
 * 版式跟 App 里的任务页一致：标题 + 日期 + 进度、身体记录、复盘、微习惯、按分类分组的任务、已完成。
 * 除了看和勾，身体记录 / 喝水 / 甜食 / 睡眠 / 复盘都可以在这一页直接记，不用解锁进 App。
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
    private LinearLayout completionBar;
    private TextView completionUndo;
    private ReminderSettings.Rule completionTask;
    private Habits.Habit completionHabit;

    private final Runnable autoClose = this::finish;

    private long dayStart;
    /** 由闹钟整页提醒拉起来的（不是锁屏卡片预览），解锁后不要自己消失。 */
    private boolean fromReminder;
    private long createdElapsed;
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
        fromReminder = getIntent().getBooleanExtra("reminder_fullscreen", false);
        createdElapsed = android.os.SystemClock.elapsedRealtime();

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

        completionBar = buildCompletionBar();
        LinearLayout.LayoutParams completionParams = new LinearLayout.LayoutParams(-1, -2);
        completionParams.leftMargin = dp(14);
        completionParams.rightMargin = dp(14);
        completionParams.bottomMargin = dp(10);
        root.addView(completionBar, completionParams);

        render();
        registerUnlockReceiver();
    }

    @Override protected void onResume() {
        super.onResume();
        SHOWING = true;
        LockScreenCardService.cancelLaunch(this);
        // 从复盘页回来时刷新一下条目和完成状态
        if (headerHost != null) render();
        scheduleAutoClose();
    }

    @Override protected void onPause() {
        SHOWING = false;
        handler.removeCallbacks(autoClose);
        super.onPause();
    }

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        scheduleAutoClose();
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
                boolean userPresent = Intent.ACTION_USER_PRESENT.equals(action);
                boolean screenOff = Intent.ACTION_SCREEN_OFF.equals(action);
                if (screenOff) {
                    // 刚拉起来时可能收到上一个熄屏广播，别自己把自己关掉
                    if (android.os.SystemClock.elapsedRealtime() - createdElapsed < 2500L) return;
                    finish();
                    return;
                }
                // 闹钟拉起的总览页是「任务页本身」，解锁后继续留着，别一解锁就没了
                if (userPresent && !fromReminder) finish();
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(unlockReceiver, filter);
        // 没人操作时自动收，别一直亮着屏；点一下就重新计时。
        scheduleAutoClose();
    }

    private void scheduleAutoClose() {
        handler.removeCallbacks(autoClose);
        handler.postDelayed(autoClose, 90_000);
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

        // 身体记录和复盘先放最上面：锁屏亮起来就能顺手记一笔
        listContainer.addView(buildBodyCard());
        if (ReviewStore.visible(this)) listContainer.addView(buildReviewCard());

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
                        String.valueOf(totalCount), null, null, cat.colorKind()));
            }
            LinearLayout card = TaskRowKit.groupCard(this, cat.cardKind());
            for (int i = 0; i < pending.size(); i++) {
                if (i > 0) card.addView(TaskRowKit.divider(this));
                card.addView(buildTaskRow(pending.get(i), cat.cardKind()));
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
                    card.addView(buildTaskRow(finished.get(i), -1));
                }
                listContainer.addView(card);
            }
        }
    }

    // ------------------------------------------------------------ 身体 / 复盘

    /** 身体卡：一句身体记录 + 喝水 / 甜食 / 睡眠三个小图标，点开就能记。 */
    private View buildBodyCard() {
        final Calendar day = Calendar.getInstance();
        String note = DailyBodyNote.read(this, day);
        int water = WaterLog.enabled(this) ? WaterLog.todayTotal(this) : 0;
        boolean sweet = SweetLog.hasOn(this, day);
        int sleepScore = SleepLog.score(this, day);

        LinearLayout card = TaskRowKit.groupCard(this);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = dp(10);
        card.setLayoutParams(cardParams);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text("今天身体怎么样", 14, UiPalette.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1f));

        if (WaterLog.enabled(this)) {
            LinearLayout pill = bodyPill(true);
            pill.addView(text(water > 0 ? "\uD83D\uDCA7 " + water + "ml" : "\uD83D\uDCA7",
                    12, UiPalette.INK, false));
            pill.setContentDescription(water > 0 ? "今天喝了 " + water + " 毫升，点一下继续记" : "记一次喝水");
            pill.setOnClickListener(v -> WaterDialogs.showAmount(this, this::render));
            head.addView(pill, bodyPillParams());
        }

        LinearLayout sweetPill = bodyPill(sweet);
        sweetPill.addView(text("\uD83C\uDF70", 14, UiPalette.INK, false));
        sweetPill.setContentDescription(sweet ? "今天记过甜食，点一下继续记" : "记一下今天吃的甜的");
        sweetPill.setOnClickListener(v -> SweetDialogs.showToday(this, this::render));
        head.addView(sweetPill, bodyPillParams());

        LinearLayout sleepPill = bodyPill(sleepScore > 0);
        sleepPill.addView(new MoonView(this), new LinearLayout.LayoutParams(dp(18), dp(18)));
        if (sleepScore > 0) {
            sleepPill.addView(text(" " + sleepScore + "分", 11, UiPalette.MUTED, false));
        }
        sleepPill.setContentDescription(sleepScore > 0
                ? "今天的睡眠 " + sleepScore + " 分，点一下改" : "记一下今天的睡眠");
        sleepPill.setOnClickListener(v -> SleepDialogs.showScore(this, this::render));
        head.addView(sleepPill, bodyPillParams());
        TextView more = text("⋯", 18, UiPalette.INK, true);
        more.setPadding(dp(12), dp(8), dp(12), dp(8));
        more.setContentDescription("添加身体记录分类");
        more.setOnClickListener(v -> {
            handler.removeCallbacks(autoClose);
            new AlertDialog.Builder(this).setItems(new String[]{"＋ 添加分类"},
                    (dialog, which) -> BodyCategoryDialogs.add(this, this::render)).show();
        });
        head.addView(more);

        card.addView(head, new LinearLayout.LayoutParams(-1, -2));
        card.addView(BodyCategoryDialogs.chips(this, this::render,
                () -> handler.removeCallbacks(autoClose)));

        LinearLayout noteRow = new LinearLayout(this);
        noteRow.setGravity(Gravity.CENTER_VERTICAL);
        noteRow.setPadding(0, dp(6), 0, 0);
        noteRow.setContentDescription("记录今天身体怎么样");
        TextView preview = text(note.isEmpty() ? "睡得好不好、精神、酸痛…随便写一句" : note,
                13, note.isEmpty() ? UiPalette.MUTED : UiPalette.INK, false);
        preview.setMaxLines(1);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        noteRow.addView(preview, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView action = text(note.isEmpty() ? "记一句 ›" : "改一下 ›", 12, UiPalette.ACCENT, true);
        action.setPadding(dp(8), dp(2), dp(2), dp(2));
        noteRow.addView(action, new LinearLayout.LayoutParams(-2, -2));
        noteRow.setOnClickListener(v -> editBodyNote());
        action.setOnClickListener(v -> editBodyNote());
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(8);
        card.addView(noteRow, noteParams);

        return card;
    }

    private LinearLayout bodyPill(boolean active) {
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(9), dp(6), dp(9), dp(6));
        pill.setBackground(FormKit.round(this, active ? UiPalette.SOFT : UiPalette.PALE, 12));
        pill.setAlpha(active ? 1f : 0.5f);
        return pill;
    }

    private LinearLayout.LayoutParams bodyPillParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.leftMargin = dp(6);
        return params;
    }

    /** 锁屏上直接写一句身体记录；保存后留在原页，不出锁屏。 */
    private void editBodyNote() {
        handler.removeCallbacks(autoClose);
        final Calendar day = Calendar.getInstance();
        final EditText input = FormKit.textInput(this,
                "睡得好不好、精神、酸痛…随便写一句", DailyBodyNote.read(this, day));
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setGravity(Gravity.TOP | Gravity.LEFT);
        input.setMinLines(3);
        input.setMaxLines(6);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("今天身体怎么样")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, which) -> {
                    DailyBodyNote.save(this, day, input.getText().toString());
                    render();
                })
                .create();
        dialog.setOnDismissListener(d -> scheduleAutoClose());
        FormKit.showStyled(this, dialog);
    }

    /** 复盘卡：显示今天记了几条，点一下进复盘页接着写。 */
    private View buildReviewCard() {
        List<ReviewStore.Entry> entries = ReviewStore.today(this);
        LinearLayout card = TaskRowKit.groupCard(this);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = dp(10);
        card.setLayoutParams(cardParams);
        card.setContentDescription("复盘，点一下记录今天");

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text("复盘", 14, UiPalette.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(text(entries.isEmpty() ? "写一句 ›" : "再记一条 ›",
                12, UiPalette.ACCENT, true));
        card.addView(head, new LinearLayout.LayoutParams(-1, -2));

        String preview;
        if (entries.isEmpty()) {
            preview = "今天还没写，点一下记一句";
        } else {
            ReviewStore.Entry last = entries.get(entries.size() - 1);
            preview = "今天 " + entries.size() + " 条 · "
                    + (last.at > 0 ? ReviewStore.clock(last.at) + " " : "") + last.text;
        }
        TextView line = text(preview, 13, UiPalette.MUTED, false);
        line.setMaxLines(1);
        line.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, -2);
        lineParams.topMargin = dp(6);
        card.addView(line, lineParams);

        card.setOnClickListener(v -> openReview());
        return card;
    }

    private void openReview() {
        handler.removeCallbacks(autoClose);
        startActivity(new Intent(this, ReviewReminderActivity.class)
                .putExtra("rule_id", ReviewStore.RULE_ID));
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
            // 锁屏页同步首页的大号进度动效：环形进度中心直接显示几/几。
            GameHeroView hero = new GameHeroView(this);
            hero.setData(done, total, 0, 0);
            LinearLayout.LayoutParams heroParams = new LinearLayout.LayoutParams(-1, dp(92));
            heroParams.topMargin = dp(8);
            header.addView(hero, 0, heroParams);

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
        List<Habits.Habit> todayHabits = Habits.todayAvailable(this);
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

        LinearLayout card = TaskRowKit.habitCard(this);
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
                LinearLayout doneCard = TaskRowKit.habitCard(this);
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

    private View buildTaskRow(final ReminderSettings.Rule task, int colorKind) {
        final boolean done = isTaskDone(task);

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);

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

        // 过了原定那天还没做的单次任务，显示为「顺延」
        if (task.isOnceSchedule() && ReminderRecord.dayStart(task.onceAt) < dayStart) {
            TextView carry = text("顺延", 10, UiPalette.WARN, true);
            carry.setGravity(Gravity.CENTER);
            carry.setPadding(dp(7), dp(2), dp(7), dp(2));
            carry.setBackground(FormKit.round(this, UiPalette.WARN_SOFT, 8));
            LinearLayout.LayoutParams carryParams = new LinearLayout.LayoutParams(-2, -2);
            carryParams.leftMargin = dp(8);
            row.addView(carry, carryParams);
        }

        List<ReminderSettings.Rule> subtasks = Subtasks.of(this, task.id);
        int subDone = 0;
        for (ReminderSettings.Rule sub : subtasks) {
            if (Subtasks.doneToday(this, task.id, sub.title, dayStart)) subDone++;
        }
        if (!subtasks.isEmpty()) {
            TextView badge = text(subDone + "/" + subtasks.size(), 11,
                    subDone >= subtasks.size() ? UiPalette.ACCENT : UiPalette.MUTED, true);
            badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            badge.setBackground(FormKit.round(this, UiPalette.PALE, 8));
            LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, -2);
            badgeParams.leftMargin = dp(8);
            row.addView(badge, badgeParams);
        }

        row.setOnClickListener(v -> toggle(KIND_TASK, task.id));
        wrapper.addView(row);

        if (!subtasks.isEmpty()) {
            wrapper.addView(buildSubtaskList(task, subtasks, colorKind));
        }
        return wrapper;
    }

    /** 子任务清单：缩进挂在任务下面，点一下就能勾，和任务页的层级一致。 */
    private View buildSubtaskList(final ReminderSettings.Rule task,
                                  List<ReminderSettings.Rule> subtasks, int colorKind) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(50), 0, dp(14), dp(6));
        for (ReminderSettings.Rule sub : subtasks) {
            final boolean subDone = Subtasks.doneToday(this, task.id, sub.title, dayStart);

            LinearLayout subRow = new LinearLayout(this);
            subRow.setOrientation(LinearLayout.HORIZONTAL);
            subRow.setGravity(Gravity.CENTER_VERTICAL);
            subRow.setMinimumHeight(dp(30));
            subRow.setPadding(0, dp(2), 0, dp(2));

            GradientDrawable cbShape = new GradientDrawable();
            cbShape.setCornerRadius(dp(3));
            int subInk = colorKind >= 0 ? UiPalette.categoryInk(colorKind) : UiPalette.ACCENT;
            cbShape.setColor(subDone ? subInk : Color.TRANSPARENT);
            cbShape.setStroke(dp(1), subDone ? Color.TRANSPARENT
                    : (colorKind >= 0 ? UiPalette.categoryStroke(colorKind) : UiPalette.DISABLED));
            TextView cb = text(subDone ? "✓" : "", 9,
                    subDone ? Color.WHITE : UiPalette.DISABLED, true);
            cb.setGravity(Gravity.CENTER);
            cb.setBackground(cbShape);
            subRow.addView(cb, new LinearLayout.LayoutParams(dp(15), dp(15)));

            TextView subTitle = text(sub.title, 13, subDone ? UiPalette.MUTED : UiPalette.INK, false);
            subTitle.setMaxLines(1);
            subTitle.setEllipsize(TextUtils.TruncateAt.END);
            if (subDone) {
                subTitle.setPaintFlags(subTitle.getPaintFlags()
                        | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            }
            LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(0, -2, 1f);
            subParams.leftMargin = dp(8);
            subRow.addView(subTitle, subParams);

            subRow.setOnClickListener(v -> {
                Subtasks.toggle(this, task.id, sub.title, subDone, dayStart);
                render();
            });
            list.addView(subRow);
        }
        return list;
    }

    private View buildHabitRow(final Habits.Habit habit, boolean done) {
        LinearLayout row = TaskRowKit.mainRow(this);
        TextView box = TaskRowKit.circleCheck(this, done, v -> toggle(KIND_HABIT, habit.id));
        row.addView(box, TaskRowKit.checkParams(this));

        TextView title = TaskRowKit.title(this, habit.title, done);
        row.addView(title, TaskRowKit.titleParams(this));

        if (habit.isCountType()) {
            TextView progress = text(Habits.countToday(this, habit.id, dayStart)
                    + "/" + habit.effectiveTarget(), 12, UiPalette.MUTED, true);
            LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(-2, -2);
            progressParams.leftMargin = dp(6);
            row.addView(progress, progressParams);
        }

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

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (completionBar != null && completionBar.getVisibility() == View.VISIBLE
                && event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
            int[] location = new int[2];
            completionBar.getLocationOnScreen(location);
            float x = event.getRawX();
            float y = event.getRawY();
            boolean inside = x >= location[0] && x < location[0] + completionBar.getWidth()
                    && y >= location[1] && y < location[1] + completionBar.getHeight();
            if (!inside) hideCompletionBar();
        }
        return super.dispatchTouchEvent(event);
    }

    private LinearLayout buildCompletionBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(8), dp(10), dp(8));
        bar.setBackground(FormKit.round(this, UiPalette.SURFACE, 16));
        bar.setElevation(dp(6));
        bar.setVisibility(View.GONE);

        TextView note = text("记一笔", 13, UiPalette.ACCENT, true);
        note.setGravity(Gravity.CENTER);
        note.setPadding(dp(14), dp(8), dp(14), dp(8));
        note.setBackground(FormKit.round(this, UiPalette.PALE, 12));
        note.setOnClickListener(v -> openCompletionNote());
        bar.addView(note);

        View spacer = new View(this);
        bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView undo = text("撤回任务", 13, UiPalette.WARN, true);
        completionUndo = undo;
        undo.setGravity(Gravity.CENTER);
        undo.setPadding(dp(14), dp(8), dp(14), dp(8));
        undo.setBackground(FormKit.round(this, UiPalette.WARN_SOFT, 12));
        undo.setOnClickListener(v -> undoLastCompletion());
        bar.addView(undo);
        return bar;
    }

    private void showCompletionBar(ReminderSettings.Rule task) {
        if (completionBar == null || task == null) return;
        completionTask = task;
        completionHabit = null;
        if (completionUndo != null) completionUndo.setText("撤回任务");
        completionBar.setVisibility(View.VISIBLE);
        completionBar.setAlpha(0f);
        completionBar.animate().alpha(1f).setDuration(140).start();
    }

    private void showHabitCompletionBar(Habits.Habit habit) {
        if (completionBar == null || habit == null) return;
        completionTask = null;
        completionHabit = habit;
        if (completionUndo != null) completionUndo.setText("撤回微习惯");
        completionBar.setVisibility(View.VISIBLE);
        completionBar.setAlpha(0f);
        completionBar.animate().alpha(1f).setDuration(140).start();
    }

    private void hideCompletionBar() {
        if (completionBar != null) completionBar.setVisibility(View.GONE);
        completionTask = null;
        completionHabit = null;
    }

    private void openCompletionNote() {
        final ReminderSettings.Rule task = completionTask;
        final Habits.Habit habit = completionHabit;
        if (task == null && habit == null) return;
        final long noteDay = dayStart;
        String title = task != null ? task.title : habit.title;
        String hint = task != null
                ? "比如：做到哪了、卡在哪、下次怎么接上"
                : "比如：今天做了什么、感觉怎么样";
        String existing = task != null
                ? TaskNotes.get(this, task.id, noteDay)
                : TaskNotes.getHabit(this, habit.id, noteDay);
        final EditText input = FormKit.textInput(this, hint, existing);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(6), dp(20), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("记一笔 · " + title)
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        final boolean[] saved = {false};
        dialog.setOnDismissListener(ignored -> {
            if (!saved[0]) hideCompletionBar();
        });
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String note = input.getText() == null ? "" : input.getText().toString().trim();
                    if (note.isEmpty()) {
                        android.widget.Toast.makeText(this, "写一句再保存",
                                android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (task != null) TaskNotes.save(this, task.id, noteDay, note);
                    else TaskNotes.saveHabit(this, habit.id, noteDay, note);
                    saved[0] = true;
                    dialog.dismiss();
                    hideCompletionBar();
                    android.widget.Toast.makeText(this, "已记入复盘",
                            android.widget.Toast.LENGTH_SHORT).show();
                }));
        FormKit.showStyled(this, dialog);
    }

    private void undoLastCompletion() {
        final ReminderSettings.Rule task = completionTask;
        final Habits.Habit habit = completionHabit;
        hideCompletionBar();
        if (task != null) {
            if (isTaskDone(task)) {
                LockCardActions.toggle(this, KIND_TASK, task.id);
            }
        } else if (habit != null && Habits.isCompletedToday(this, habit.id, dayStart)) {
            LockCardActions.toggle(this, KIND_HABIT, habit.id);
        }
        render();
    }

    private void toggle(int kind, int id) {
        ReminderSettings.Rule task = kind == KIND_TASK
                ? ReminderSettings.ruleById(this, id) : null;
        Habits.Habit habit = null;
        if (kind == KIND_HABIT) {
            for (Habits.Habit item : Habits.all(this)) {
                if (item.id == id) { habit = item; break; }
            }
        }
        boolean wasDone = kind == KIND_HABIT
                ? Habits.isCompletedToday(this, id, dayStart)
                : task != null && isTaskDone(task);
        LockCardActions.toggle(this, kind, id);
        render();
        if (kind == KIND_TASK && task != null) {
            if (!wasDone) showCompletionBar(task);
            else hideCompletionBar();
        } else if (kind == KIND_HABIT && habit != null) {
            if (!wasDone) showHabitCompletionBar(habit);
            else hideCompletionBar();
        }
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

    private View buildSectionHeader(String name, String count, String action,
                                    View.OnClickListener onAction, int colorKind) {
        return TaskRowKit.sectionHeader(this, name, count, action, onAction, colorKind);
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
