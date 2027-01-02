package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;


import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * 任务清单：增删改、一键清空、重置今日，到点由 ReminderReceiver 弹霸屏页。
 * 编辑弹窗的视觉语言和「添加事项」保持一致（FormKit）。
 */
public final class TaskActivity extends Activity {
    private static final String MODE_DAILY = "daily";
    private static final String MODE_WEEKLY = "weekly";
    private static final String MODE_ONCE = "once";
    private static final String MODE_INTERVAL = "interval";

    private LinearLayout listContainer;
    private LinearLayout headerHost;
    /** 当前页面背的是哪一类数据：任务页是 task，白板是 board（只换数据源，UI 全复用）。 */
    private String module = ReminderSettings.MODULE_TASK;
    /** 任务页当前查看的日期；默认今天，点日期栏可以换。 */
    private Calendar selectedDay = Calendar.getInstance();
    private boolean completedExpanded;
    private boolean habitExpanded = true;
    private boolean habitDoneExpanded;
    /** 任务页多选：移动分类 / 移入宝箱 / 删除。 */
    private boolean selectMode;
    private final java.util.Set<Integer> selectedIds = new java.util.HashSet<>();
    /** 每一行勾选框的局部刷新器：点选/全选只更新行状态，不再整页 reload。 */
    private final java.util.Map<Integer, Runnable> selectionRowUpdaters = new java.util.HashMap<>();
    private int selectableTaskCount;
    private LinearLayout selectionBar;
    private TextView selectionCount;
    private TextView selectAllView;
    private TextView addFabView;
    /** 任务或微习惯打勾后底部临时出现的「记一笔 / 撤回」操作条。 */
    private LinearLayout completionBar;
    private TextView completionNote;
    private TextView completionUndo;
    /** 撤回完成之后，底部的「撤回」条表示恢复完成，而不是撤回任务。 */
    private boolean completionRestore;
    /** 批量删除后底部临时出现的撤销条；快照由页面持有，销毁即释放。 */
    private LinearLayout deleteUndoBar;
    private TextView deleteUndoText;
    private TaskDeleteUndo.Batch deleteUndoBatch;
    private final Runnable deleteUndoTimeout = this::onDeleteUndoTimeout;
    private ReminderSettings.Rule completionTask;
    private Habits.Habit completionHabit;
    private long completionDayStart;
    private boolean futureExpanded;
    /** 分类筛选：-2 = 总览，>=0 = 只看这个分类。 */
    private int categoryFilter = -2;
    /** 顶部分类条的行和正在拖动的胶囊。 */
    private LinearLayout categoryRow;
    private View categoryDragChip;
    private android.util.SparseIntArray subtaskScrollPositions = new android.util.SparseIntArray();
    /** 页面竖向滚动：换页/重画回来后停在上次的位置，不跳回第一个未完成。 */
    private ScrollView scroll;
    private int lastScrollY;
    private static final String PREFS_SCROLL = "task_scroll_memory";
    private static final String PREFS_UI = "task_ui";
    /** 用户从「去开启悬浮窗」离开页面，回来后自动把锁屏任务卡打开。 */
    private boolean pendingLockScreenEnable;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        String extraModule = getIntent().getStringExtra("module");
        if (ReminderSettings.MODULE_BOARD.equals(extraModule)) {
            module = ReminderSettings.MODULE_BOARD;
            purgeStaleBoard();
        }
        android.widget.FrameLayout shell = new android.widget.FrameLayout(this);
        shell.setBackgroundColor(UiPalette.PAGE);
        setContentView(shell);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiPalette.page());
        shell.addView(root, new android.widget.FrameLayout.LayoutParams(-1, -1));

        headerHost = new LinearLayout(this);
        headerHost.setOrientation(LinearLayout.VERTICAL);
        root.addView(headerHost, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(dp(16), dp(14), dp(16), dp(96));
        scroll.addView(listContainer, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        loadScrollMemory();
        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) ->
                lastScrollY = scrollY);


        LinearLayout nav = BottomNavigationBar.create(this, BottomNavigationBar.TASKS,
                () -> { startActivity(new Intent(this, MainActivity.class)); overridePendingTransition(0, 0); finish(); },
                // 白板页也要能一键回到任务页（否则底部「任务」是灰的）
                ReminderSettings.MODULE_BOARD.equals(module)
                        ? () -> {
                            startActivity(new Intent(this, TaskActivity.class));
                            overridePendingTransition(0, 0);
                            finish();
                        }
                        : null,
                () -> { startActivity(new Intent(this, RecordsActivity.class)); overridePendingTransition(0, 0); finish(); },
                () -> { startActivity(new Intent(this, CompanionLandingActivity.class)); overridePendingTransition(0, 0); finish(); },
                () -> { startActivity(new Intent(this, StatsActivity.class)); overridePendingTransition(0, 0); finish(); });
        root.addView(nav, BottomNavigationBar.layout(this));

        addFabView = FormKit.fab(this, this::quickAdd);
        android.widget.FrameLayout.LayoutParams fabParams =
                new android.widget.FrameLayout.LayoutParams(dp(56), dp(56));
        fabParams.gravity = Gravity.BOTTOM | Gravity.END;
        fabParams.rightMargin = dp(20);
        fabParams.bottomMargin = dp(86);
        shell.addView(addFabView, fabParams);
        shell.addView(buildSelectionBar(), selectionBarParams());
        completionBar = buildCompletionBar();
        shell.addView(completionBar, selectionBarParams());
        deleteUndoBar = buildDeleteUndoBar();
        shell.addView(deleteUndoBar, selectionBarParams());
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            if (isCompletionBarVisible() && !touchInside(completionBar, event)) {
                hideCompletionBar();
            }
            if (isDeleteUndoVisible() && !touchInside(deleteUndoBar, event)) {
                discardDeleteUndo();
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private boolean touchInside(View view, MotionEvent event) {
        if (view == null) return false;
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        float x = event.getRawX();
        float y = event.getRawY();
        return x >= location[0] && x < location[0] + view.getWidth()
                && y >= location[1] && y < location[1] + view.getHeight();
    }

    private LinearLayout buildSelectionBar() {
        selectionBar = new LinearLayout(this);
        selectionBar.setOrientation(LinearLayout.VERTICAL);
        selectionBar.setGravity(Gravity.CENTER_VERTICAL);
        selectionBar.setPadding(dp(10), dp(8), dp(10), dp(8));
        selectionBar.setBackground(FormKit.round(this, UiPalette.SURFACE, 16));
        selectionBar.setElevation(dp(6));
        LinearLayout summary = new LinearLayout(this);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        selectionBar.addView(summary, new LinearLayout.LayoutParams(-1, -2));
        selectAllView = text("全选", 12, UiPalette.ACCENT, true);
        selectAllView.setPadding(dp(8), dp(6), dp(8), dp(6));
        selectAllView.setOnClickListener(v -> toggleSelectAll());
        summary.addView(selectAllView);
        selectionCount = text("0 条", 12, UiPalette.MUTED, false);
        selectionCount.setPadding(dp(8), 0, 0, 0);
        summary.addView(selectionCount, new LinearLayout.LayoutParams(0, -2, 1f));
        // 操作另起一行，窄屏和大字体下不挤占选中数量。
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        selectionBar.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        TextView category = text("移动分类", 12, UiPalette.ACCENT, true);
        category.setGravity(Gravity.CENTER);
        category.setPadding(dp(10), dp(6), dp(10), dp(6));
        category.setBackground(FormKit.round(this, UiPalette.PALE, 12));
        category.setContentDescription("将选中任务移动到分类");
        category.setOnClickListener(v -> moveSelectedToCategory());
        LinearLayout.LayoutParams categoryParams = new LinearLayout.LayoutParams(0, -2, 1f);
        categoryParams.rightMargin = dp(6);
        actions.addView(category, categoryParams);
        TextView move = text("移入宝箱", 12, Color.WHITE, true);
        move.setGravity(Gravity.CENTER);
        move.setPadding(dp(10), dp(6), dp(10), dp(6));
        move.setBackground(FormKit.round(this, UiPalette.ACCENT, 12));
        move.setOnClickListener(v -> moveSelectedToBox());
        actions.addView(move, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView del = text("删除", 12, UiPalette.WARN, true);
        del.setGravity(Gravity.CENTER);
        del.setPadding(dp(10), dp(6), dp(10), dp(6));
        del.setBackground(FormKit.round(this, UiPalette.WARN_SOFT, 12));
        LinearLayout.LayoutParams delParams = new LinearLayout.LayoutParams(0, -2, 1f);
        delParams.leftMargin = dp(6);
        actions.addView(del, delParams);
        del.setOnClickListener(v -> confirmDeleteSelected());
        selectionBar.setVisibility(View.GONE);
        return selectionBar;
    }

    /** 底部操作条：左边记一笔，右边撤回刚刚打钩的任务。 */
    private LinearLayout buildCompletionBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(8), dp(10), dp(8));
        bar.setBackground(FormKit.round(this, UiPalette.SURFACE, 16));
        bar.setElevation(dp(6));
        bar.setVisibility(View.GONE);

        TextView note = text("记一笔", 13, UiPalette.ACCENT, true);
        completionNote = note;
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

    /** 批量删除后的撤销条：沿用完成撤回条的位置和样式，只留一行提示 + 撤销。 */
    private LinearLayout buildDeleteUndoBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(8), dp(10), dp(8));
        bar.setBackground(FormKit.round(this, UiPalette.SURFACE, 16));
        bar.setElevation(dp(6));
        bar.setVisibility(View.GONE);

        deleteUndoText = text("", 13, UiPalette.INK, false);
        deleteUndoText.setMaxLines(1);
        deleteUndoText.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(deleteUndoText, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView undo = text("撤销", 13, UiPalette.WARN, true);
        undo.setGravity(Gravity.CENTER);
        undo.setPadding(dp(14), dp(8), dp(14), dp(8));
        undo.setBackground(FormKit.round(this, UiPalette.WARN_SOFT, 12));
        undo.setContentDescription("撤销删除任务");
        undo.setOnClickListener(v -> undoBatchDelete());
        bar.addView(undo);
        return bar;
    }

    private void showCompletionBar(ReminderSettings.Rule task, long dayStart) {
        if (completionBar == null || task == null
                || !ReminderSettings.MODULE_TASK.equals(module)) return;
        completionTask = task;
        completionHabit = null;
        completionRestore = false;
        if (completionNote != null) completionNote.setText("记一笔");
        if (completionUndo != null) completionUndo.setText("撤回任务");
        showCompletionBarFor(dayStart);
    }

    private void showHabitCompletionBar(Habits.Habit habit, long dayStart) {
        if (completionBar == null || habit == null
                || !ReminderSettings.MODULE_TASK.equals(module)) return;
        completionTask = null;
        completionHabit = habit;
        completionRestore = false;
        if (completionNote != null) completionNote.setText("记一笔");
        if (completionUndo != null) completionUndo.setText("撤回微习惯");
        showCompletionBarFor(dayStart);
    }

    /** 刚取消完成时：底部提示已取消，点「撤回」恢复完成。 */
    private void showCompletionRestoreBar(ReminderSettings.Rule task, long dayStart) {
        if (completionBar == null || task == null
                || !ReminderSettings.MODULE_TASK.equals(module)) {
            hideCompletionBar();
            return;
        }
        completionTask = task;
        completionHabit = null;
        completionRestore = true;
        if (completionNote != null) completionNote.setText("已取消完成");
        if (completionUndo != null) completionUndo.setText("撤回");
        showCompletionBarFor(dayStart);
    }

    private void showHabitRestoreBar(Habits.Habit habit, long dayStart) {
        if (completionBar == null || habit == null
                || !ReminderSettings.MODULE_TASK.equals(module)) {
            hideCompletionBar();
            return;
        }
        completionTask = null;
        completionHabit = habit;
        completionRestore = true;
        if (completionNote != null) completionNote.setText("已取消完成");
        if (completionUndo != null) completionUndo.setText("撤回");
        showCompletionBarFor(dayStart);
    }

    private void showCompletionBarFor(long dayStart) {
        discardDeleteUndo();
        completionDayStart = dayStart;
        completionBar.setVisibility(View.VISIBLE);
        completionBar.setAlpha(0f);
        completionBar.animate().alpha(1f).setDuration(140).start();
        updateAddFabVisibility();
    }

    private void hideCompletionBar() {
        if (completionBar != null) completionBar.setVisibility(View.GONE);
        completionTask = null;
        completionHabit = null;
        completionRestore = false;
        completionDayStart = 0L;
        if (addFabView != null) {
            addFabView.post(() -> {
                if (addFabView != null) addFabView.setVisibility(
                        selectMode || isTransientBarVisible() ? View.GONE : View.VISIBLE);
            });
        }
    }

    private boolean isCompletionBarVisible() {
        return completionBar != null && completionBar.getVisibility() == View.VISIBLE;
    }

    private boolean isDeleteUndoVisible() {
        return deleteUndoBar != null && deleteUndoBar.getVisibility() == View.VISIBLE;
    }

    private boolean isTransientBarVisible() {
        return isCompletionBarVisible() || isDeleteUndoVisible();
    }

    private void updateAddFabVisibility() {
        if (addFabView == null) return;
        addFabView.setVisibility(selectMode || isTransientBarVisible()
                ? View.GONE : View.VISIBLE);
    }

    private void showDeleteUndoBar(TaskDeleteUndo.Batch batch) {
        if (deleteUndoBar == null || batch == null || batch.taskCount() == 0
                || selectMode || !ReminderSettings.MODULE_TASK.equals(module)) {
            discardDeleteUndo();
            return;
        }
        long now = System.currentTimeMillis();
        if (batch.expired(now)) {
            discardDeleteUndo();
            Toast.makeText(this, "撤销已过期", Toast.LENGTH_SHORT).show();
            return;
        }
        deleteUndoBatch = batch;
        deleteUndoText.setText("已删除 " + batch.taskCount() + " 条任务");
        deleteUndoBar.removeCallbacks(deleteUndoTimeout);
        deleteUndoBar.setVisibility(View.VISIBLE);
        deleteUndoBar.setAlpha(0f);
        deleteUndoBar.animate().alpha(1f).setDuration(140).start();
        deleteUndoBar.postDelayed(deleteUndoTimeout, batch.expiresAt - now);
        updateAddFabVisibility();
    }

    private void hideDeleteUndoBar() {
        if (deleteUndoBar != null) {
            deleteUndoBar.removeCallbacks(deleteUndoTimeout);
            deleteUndoBar.setVisibility(View.GONE);
        }
    }

    private void discardDeleteUndo() {
        hideDeleteUndoBar();
        deleteUndoBatch = null;
        updateAddFabVisibility();
    }

    private void onDeleteUndoTimeout() {
        deleteUndoBatch = null;
        hideDeleteUndoBar();
        updateAddFabVisibility();
    }

    private void undoBatchDelete() {
        TaskDeleteUndo.Batch batch = deleteUndoBatch;
        deleteUndoBatch = null;
        hideDeleteUndoBar();
        if (batch == null) {
            updateAddFabVisibility();
            return;
        }
        if (batch.expired(System.currentTimeMillis())) {
            updateAddFabVisibility();
            Toast.makeText(this, "撤销已过期", Toast.LENGTH_SHORT).show();
            return;
        }
        int restored = TaskDeleteUndo.restore(this, batch);
        reload();
        updateAddFabVisibility();
        if (restored > 0) {
            Toast.makeText(this, "已恢复 " + restored + " 条任务", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "原位置已有新任务，未覆盖", Toast.LENGTH_SHORT).show();
        }
    }

    private void openCompletionNote() {
        if (completionRestore) return;
        final ReminderSettings.Rule task = completionTask;
        final Habits.Habit habit = completionHabit;
        final long dayStart = completionDayStart;
        if (task == null && habit == null) return;
        String title = task != null ? task.title : habit.title;
        String hint = task != null
                ? "比如：做到哪了、卡在哪、下次怎么接上"
                : "比如：今天做了什么、感觉怎么样";
        String existing = task != null
                ? TaskNotes.get(this, task.id, dayStart)
                : TaskNotes.getHabit(this, habit.id, dayStart);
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
                        Toast.makeText(this, "写一句再保存", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (task != null) TaskNotes.save(this, task.id, dayStart, note);
                    else TaskNotes.saveHabit(this, habit.id, dayStart, note);
                    saved[0] = true;
                    dialog.dismiss();
                    hideCompletionBar();
                    Toast.makeText(this, "已记入复盘", Toast.LENGTH_SHORT).show();
                }));
        FormKit.showStyled(this, dialog);
    }

    private void undoLastCompletion() {
        final ReminderSettings.Rule task = completionTask;
        final Habits.Habit habit = completionHabit;
        final long dayStart = completionDayStart;
        final boolean restore = completionRestore;
        hideCompletionBar();
        if (task != null) {
            toggleDone(task, !restore, dayStart,
                    Subtasks.allCompleted(this, task.id, dayStart), false);
        } else if (habit != null) {
            boolean currentlyDone = Habits.isCompletedToday(this, habit.id, dayStart);
            if (restore) {
                if (!currentlyDone) {
                    Habits.toggleCompletion(this, habit.id, dayStart, true);
                    showHabitCompletionBar(habit, dayStart);
                }
            } else if (currentlyDone) {
                Habits.toggleCompletion(this, habit.id, dayStart, false);
                showHabitRestoreBar(habit, dayStart);
            }
            reload();
        }
    }

    private android.widget.FrameLayout.LayoutParams selectionBarParams() {
        android.widget.FrameLayout.LayoutParams params =
                new android.widget.FrameLayout.LayoutParams(-1, -2);
        params.gravity = Gravity.BOTTOM;
        params.leftMargin = dp(14);
        params.rightMargin = dp(14);
        params.bottomMargin = dp(76);
        return params;
    }

    /** 右下角加号：在分类筛选页自动继承当前分类。 */
    private void quickAdd() {
        quickAdd(categoryFilter >= 0 ? categoryFilter : 0);
    }

    /** 从某个分类的「＋」进来：新建任务默认落到这个分类。 */
    private void quickAdd(final int presetCategoryId) {
        final EditText input = FormKit.textInput(this, "任务名字", "");
        final int[] categoryId = {presetCategoryId};
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(10), dp(18), dp(0));
        form.addView(input, new LinearLayout.LayoutParams(-1, -2));

        // 分类选择行
        final TextView[] catBtnRef = {null};
        LinearLayout catRow = new LinearLayout(this);
        catRow.setOrientation(LinearLayout.HORIZONTAL);
        catRow.setGravity(Gravity.CENTER_VERTICAL);
        catRow.setPadding(0, dp(10), 0, 0);
        TextView catLabel = text("分类", 12, UiPalette.MUTED, false);
        catRow.addView(catLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView catBtn = CategoryPicker.chip(this,
                getCategoryName(presetCategoryId),
                TaskCategories.colorKind(this, presetCategoryId));
        catBtnRef[0] = catBtn;
        catBtn.setOnClickListener(v -> pickCategory(categoryId, catBtn));
        catRow.addView(catBtn);
        form.addView(catRow, new LinearLayout.LayoutParams(-1, -2));

        // 日期：默认当前选中的日期，点开可以换成未来某一天（白板永远是今天）
        final Calendar quickDay = (Calendar) selectedDay.clone();
        final TextView dayChip = text("", 12, UiPalette.ACCENT, true);
        dayChip.setPadding(dp(12), dp(7), dp(12), dp(7));
        dayChip.setBackground(FormKit.round(this, UiPalette.PALE, 12));
        dayChip.setContentDescription("选择这个任务的日期");
        updateQuickDayChip(dayChip, quickDay);
        if (!ReminderSettings.MODULE_BOARD.equals(module)) {
            dayChip.setOnClickListener(v -> CalendarPicker.show(this, quickDay, picked -> {
                quickDay.setTimeInMillis(picked.getTimeInMillis());
                updateQuickDayChip(dayChip, quickDay);
            }));
            LinearLayout.LayoutParams dayParams = new LinearLayout.LayoutParams(-1, -2);
            dayParams.topMargin = dp(8);
            form.addView(dayChip, dayParams);
        }

        // 右下角两个按钮：＋ 存下这一个接着写下一个，✓ 存下并退出
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("新任务")
                .setView(form)
                .setNegativeButton("取消", null)
                .setNeutralButton("＋", null)
                .setPositiveButton("✓", null)
                .create();
        final boolean[] added = {false};
        View.OnClickListener commit = v -> {
            String title = input.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(this, "先写个名字", Toast.LENGTH_SHORT).show();
                return;
            }
            ArrayList<Integer> points = new ArrayList<>();
            points.add(9 * 3600);
            ReminderSettings.Rule rule = ReminderSettings.Rule.withSpecificTimes(
                            ReminderSettings.nextRuleId(this), title, 9 * 60, 9 * 60, 24 * 3600,
                            points, 1, true, false)
                    .withModule(module)
                    .withCategory(categoryId[0]);
            if (ReminderSettings.MODULE_BOARD.equals(module)) {
                rule = rule.withDeck(boardDayKey(), false);
            } else {
                // 任务都落在选中的那一天：今天就是今天的一条，未来就是未来的一条，不再每天往后拖
                Calendar once = (Calendar) quickDay.clone();
                once.set(Calendar.HOUR_OF_DAY, 9);
                once.set(Calendar.MINUTE, 0);
                once.set(Calendar.SECOND, 0);
                once.set(Calendar.MILLISECOND, 0);
                rule = rule.withSchedule(true, points, 0, once.getTimeInMillis());
                // 存完就停在这一天，方便接着添加/查看
                selectedDay = (Calendar) quickDay.clone();
            }
            ReminderSettings.upsertRule(this, rule);
            added[0] = true;
            if (v == dialog.getButton(AlertDialog.BUTTON_NEUTRAL)) {
                // ＋：留在弹窗里，清空名字接着写
                input.setText("");
                FormKit.focus(input);
                Toast.makeText(this, "已添加，接着写下一个", Toast.LENGTH_SHORT).show();
            } else {
                // ✓：存下并退出
                dialog.dismiss();
            }
        };
        dialog.setOnShowListener(d -> {
            Button plus = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            Button check = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (plus != null) plus.setOnClickListener(commit);
            if (check != null) check.setOnClickListener(commit);
        });
        dialog.setOnDismissListener(d -> {
            if (added[0]) reload();
        });
        FormKit.showStyled(this, dialog);
        Button plusButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (plusButton != null) {
            plusButton.setTextSize(24);
            plusButton.setTextColor(UiPalette.ACCENT);
            plusButton.setContentDescription("保存并继续添加下一个");
        }
        Button checkButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (checkButton != null) {
            checkButton.setTextSize(24);
            checkButton.setContentDescription("保存并关闭");
        }
    }

    private void pickCategory(final int[] selectedId, final TextView display) {
        CategoryPicker.show(this, selectedId[0], cat -> {
            selectedId[0] = cat.id;
            CategoryPicker.updateChip(display, cat.name, cat.colorKind());
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingLockScreenEnable && LockScreenCardService.canUseFullScreen(this)
                && Settings.canDrawOverlays(this)) {
            pendingLockScreenEnable = false;
            LockScreenCardService.setEnabled(this, true);
            Toast.makeText(this, "已开启：锁屏亮起时会浮出任务卡", Toast.LENGTH_LONG).show();
        }
        if (LockScreenCardService.isEnabled(this) && !LockScreenCardService.RUNNING) {
            LockScreenCardService.start(this);
        }
        // 白板页每次进入都要清掉昨天的条目，避免隔天还看到旧任务
        if (ReminderSettings.MODULE_BOARD.equals(module)) purgeStaleBoard();
        reload();
        int editId = getIntent().getIntExtra(EXTRA_EDIT_RULE_ID, -1);
        if (editId >= 0) {
            getIntent().removeExtra(EXTRA_EDIT_RULE_ID);
            ReminderSettings.Rule rule = ReminderSettings.ruleById(this, editId);
            if (rule != null) listContainer.post(() -> showEditor(rule));
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveScrollMemory();
    }

    @Override
    protected void onDestroy() {
        discardDeleteUndo();
        super.onDestroy();
        subtaskScrollPositions.clear();
    }

    // ------------------------------------------------------- 滚动位置记忆

    private String pageScrollKey() {
        return "page_" + module;
    }

    private String subtaskScrollKey() {
        return "sub_" + module;
    }

    private void loadScrollMemory() {
        android.content.SharedPreferences prefs =
                getSharedPreferences(PREFS_SCROLL, MODE_PRIVATE);
        lastScrollY = prefs.getInt(pageScrollKey(), 0);
        subtaskScrollPositions.clear();
        String raw = prefs.getString(subtaskScrollKey(), "");
        if (raw == null || raw.isEmpty()) return;
        for (String part : raw.split(";")) {
            int colon = part.indexOf(':');
            if (colon <= 0) continue;
            try {
                subtaskScrollPositions.put(Integer.parseInt(part.substring(0, colon)),
                        Integer.parseInt(part.substring(colon + 1)));
            } catch (NumberFormatException ignored) { }
        }
    }

    private void saveScrollMemory() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < subtaskScrollPositions.size(); i++) {
            if (sb.length() > 0) sb.append(';');
            sb.append(subtaskScrollPositions.keyAt(i)).append(':')
                    .append(subtaskScrollPositions.valueAt(i));
        }
        getSharedPreferences(PREFS_SCROLL, MODE_PRIVATE).edit()
                .putInt(pageScrollKey(), lastScrollY)
                .putString(subtaskScrollKey(), sb.toString())
                .apply();
    }

    static final String EXTRA_EDIT_RULE_ID = "edit_rule_id";

    // ---------------------------------------------------------------- 顶部

    /** 头部跟着完成度重画：标题下面一行日期 + 今日进度条。 */
    private void refreshHeader(int done, int total) {
        if (headerHost == null) return;
        headerHost.removeAllViews();
        headerHost.addView(buildHeader(done, total));
    }

    private View buildHeader(int done, int total) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16), dp(16), dp(16), dp(12));

        // 头部用一层极淡的渐变，把标题从页面背景里托起来
        GradientDrawable headBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                UiPalette.headGradient());
        float r = dp(24);
        headBg.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        header.setBackground(headBg);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = text(ReminderSettings.MODULE_BOARD.equals(module) ? "宝箱" : "任务", 26, UiPalette.INK, true);
        title.setLetterSpacing(0.01f);
        FormKit.heading(title);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        // 宝箱入口：画出来的宝箱图标，代替原来的「宝箱」文字按钮
        FrameLayout board = new FrameLayout(this);
        GradientDrawable boardBg = new GradientDrawable();
        boardBg.setCornerRadius(dp(12));
        boardBg.setColor(UiPalette.PALE);
        board.setBackground(boardBg);
        board.setContentDescription("宝箱：不紧急的先丢进来");
        ChestIconView chest = new ChestIconView(this);
        chest.setUnlocked(true);
        board.addView(chest, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        board.setOnClickListener(v ->
                startActivity(new Intent(this, BoardActivity.class)));
        FormKit.pressFeedback(board, 12);
        LinearLayout.LayoutParams boardParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        boardParams.rightMargin = dp(8);
        row.addView(board, boardParams);

        TextView now = text("现在", 13, UiPalette.ACCENT, true);
        now.setGravity(Gravity.CENTER);
        now.setPadding(dp(13), dp(7), dp(13), dp(7));
        now.setBackground(FormKit.round(this, UiPalette.PALE, 12));
        now.setContentDescription("现在在做的事");
        now.setMinHeight(dp(44));
        FormKit.pressFeedback(now, 12);
        now.setOnClickListener(v -> startActivity(new Intent(this, FocusActivity.class)));
        LinearLayout.LayoutParams nowParams = new LinearLayout.LayoutParams(-2, -2);
        nowParams.rightMargin = dp(4);
        row.addView(now, nowParams);

        if (!ReminderSettings.MODULE_BOARD.equals(module)) {
            // 多选入口：框框里一个勾的图标，进入多选后变成实心
            FrameLayout select = new FrameLayout(this);
            GradientDrawable selectBg = new GradientDrawable();
            selectBg.setCornerRadius(dp(10));
            selectBg.setColor(selectMode ? UiPalette.ACCENT : UiPalette.PALE);
            selectBg.setStroke(dp(1), selectMode ? UiPalette.ACCENT : UiPalette.DISABLED);
            select.setBackground(selectBg);
            select.setContentDescription(selectMode ? "取消选择" : "选择任务");
            TextView tick = text("✓", 14,
                    selectMode ? Color.WHITE : UiPalette.ACCENT, true);
            tick.setGravity(Gravity.CENTER);
            select.addView(tick, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            select.setOnClickListener(v -> {
                selectMode = !selectMode;
                selectedIds.clear();
                reload();
            });
            FormKit.pressFeedback(select, 10);
            LinearLayout.LayoutParams selectParams = new LinearLayout.LayoutParams(dp(44), dp(44));
            selectParams.rightMargin = dp(6);
            row.addView(select, selectParams);
        }

        TextView more = text("⋯", 20, UiPalette.MUTED, true);
        more.setGravity(Gravity.CENTER);
        more.setMinWidth(dp(44));
        more.setMinHeight(dp(44));
        FormKit.pressFeedback(more, 12);
        more.setContentDescription("更多");
        more.setOnClickListener(v -> showMoreMenu());
        row.addView(more);
        header.addView(row);

        ActivityTimeStore.Span timer = ActivityTimeStore.running(this);
        if (timer != null && timer.sourceId >= 0) {
            String mode = timer.focus == null ? "计时中" : "专注中";
            TextView activeTimer = text("▶  " + timer.title + "  ·  " + mode, 13, UiPalette.ACCENT, true);
            activeTimer.setGravity(Gravity.CENTER_VERTICAL);
            activeTimer.setMinHeight(dp(44));
            activeTimer.setMaxLines(2);
            activeTimer.setEllipsize(TextUtils.TruncateAt.END);
            activeTimer.setPadding(dp(12), dp(6), dp(12), dp(6));
            activeTimer.setBackground(FormKit.round(this, Color.WHITE, 12));
            FormKit.pressFeedback(activeTimer, 12);
            activeTimer.setOnClickListener(v -> startActivity(new Intent(this, RecordsActivity.class)));
            LinearLayout.LayoutParams timerParams = new LinearLayout.LayoutParams(-1, -2);
            timerParams.topMargin = dp(8);
            header.addView(activeTimer, timerParams);
        }

        if (!ReminderSettings.MODULE_BOARD.equals(module)) {
            LinearLayout dateRow = new LinearLayout(this);
            dateRow.setGravity(Gravity.CENTER_VERTICAL);
            // 日历图标：点开整月日历，可以左右切月份，点哪天就看哪天的任务
            LinearLayout dateButton = new LinearLayout(this);
            dateButton.setGravity(Gravity.CENTER);
            dateButton.setPadding(dp(9), dp(6), dp(9), dp(6));
            dateButton.setBackground(FormKit.round(this, UiPalette.PALE, 12));
            dateButton.setContentDescription("打开日历选择日期");
            dateButton.addView(new CalendarIconView(this),
                    new LinearLayout.LayoutParams(dp(18), dp(18)));
            dateButton.setOnClickListener(v -> pickSelectedDay());
            dateRow.addView(dateButton);

            TextView dateLabel = text(selectedDayLabel(), 12, UiPalette.MUTED, false);
            LinearLayout.LayoutParams dateLabelParams = new LinearLayout.LayoutParams(-2, -2);
            dateLabelParams.leftMargin = dp(9);
            dateRow.addView(dateLabel, dateLabelParams);
            dateLabel.setOnClickListener(v -> pickSelectedDay());

            if (!selectedIsToday()) {
                View spacer = new View(this);
                dateRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
                TextView back = text("今天", 12, UiPalette.ACCENT, true);
                back.setPadding(dp(12), dp(7), dp(12), dp(7));
                back.setBackground(FormKit.round(this, UiPalette.PALE, 12));
                back.setOnClickListener(v -> {
                    selectedDay = Calendar.getInstance();
                    reload();
                });
                dateRow.addView(back);
            }
            LinearLayout.LayoutParams dateParams = new LinearLayout.LayoutParams(-1, -2);
            dateParams.topMargin = dp(10);
            header.addView(dateRow, dateParams);

            header.addView(buildCategoryNav(), new LinearLayout.LayoutParams(-1, -2));
        }

        LinearLayout meta = new LinearLayout(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        meta.addView(text(ReminderSettings.MODULE_BOARD.equals(module)
                        ? todayLabel() : total + " 条",
                12, UiPalette.MUTED, false), new LinearLayout.LayoutParams(0, -2, 1f));
        if (total > 0) {
            meta.addView(text(done + " / " + total, 12,
                    done >= total ? UiPalette.ACCENT : UiPalette.MUTED, true));
        }
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
        metaParams.topMargin = dp(6);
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
            barParams.topMargin = dp(12);
            header.addView(bar, barParams);
        }
        return header;
    }

    /** 日历下面那一条：总览 + 每个分类，点哪一类就只看哪一类，颜色跟分类走。 */
    private View buildCategoryNav() {
        ChipDragScrollView scroller = new ChipDragScrollView(this,
                new ChipDragScrollView.Callback() {
                    @Override
                    public boolean onLongPressChip(float rawX, float rawY) {
                        View chip = categoryChipAt(rawX, rawY);
                        if (chip == null) return false;
                        categoryDragChip = chip;
                        chip.setAlpha(0.7f);
                        chip.setScaleX(1.06f);
                        chip.setScaleY(1.06f);
                        chip.setElevation(dp(6));
                        return true;
                    }

                    @Override
                    public void onDragChip(float rawX) {
                        View chip = categoryDragChip;
                        LinearLayout row = categoryRow;
                        if (chip == null || row == null || chip.getParent() != row) return;
                        int target = findCategoryDropIndex(row, chip, rawX);
                        int current = row.indexOfChild(chip);
                        if (target >= 2 && target != current) {
                            row.removeView(chip);
                            if (target > current) target--;
                            row.addView(chip, target);
                        }
                    }

                    @Override
                    public void onReleaseChip() {
                        View chip = categoryDragChip;
                        categoryDragChip = null;
                        if (chip != null) {
                            chip.setAlpha(1f);
                            chip.setScaleX(1f);
                            chip.setScaleY(1f);
                            chip.setElevation(0f);
                        }
                        if (categoryRow != null) saveCategoryTabOrder(categoryRow);
                    }
                });
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams scrollerParams = new LinearLayout.LayoutParams(-1, -2);
        scrollerParams.topMargin = dp(10);
        scroller.setLayoutParams(scrollerParams);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        categoryRow = row;
        row.addView(categoryTab("总览", -2, UiPalette.ACCENT, UiPalette.SOFT));
        row.addView(categoryTab("微习惯", -3,
                UiPalette.ACCENT,
                UiPalette.SURFACE));
        List<TaskCategories.Category> categories = TaskCategories.all(this);
        for (TaskCategories.Category cat : categories) {
            int kind = cat.cardKind();
            int inkKind = kind >= 0 ? kind : UiPalette.CAT_WALK;
            row.addView(categoryTab(cat.name, cat.id,
                    UiPalette.categoryInk(inkKind), UiPalette.categoryTint(inkKind)));
        }
        scroller.addView(row, new HorizontalScrollView.LayoutParams(-2, -2));
        return scroller;
    }

    /** 长按命中：返回落点下的分类胶囊（总览和微习惯不参与）。 */
    private View categoryChipAt(float rawX, float rawY) {
        LinearLayout row = categoryRow;
        if (row == null) return null;
        for (int i = 2; i < row.getChildCount(); i++) {
            View chip = row.getChildAt(i);
            int[] location = new int[2];
            chip.getLocationOnScreen(location);
            if (rawX >= location[0] && rawX <= location[0] + chip.getWidth()
                    && rawY >= location[1] && rawY <= location[1] + chip.getHeight()) {
                return chip;
            }
        }
        return null;
    }

    private TextView categoryTab(String label, int id, int ink, int fill) {
        boolean selected = categoryFilter == id;
        TextView tab = text(label, 12, ink, false);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(fill);
        tab.setBackground(bg);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.rightMargin = dp(8);
        tab.setLayoutParams(params);
        tab.setContentDescription("只看" + label + "的任务");
        if (id > 0) tab.setTag(id);
        tab.setOnClickListener(v -> {
            if (categoryFilter == id) return;
            categoryFilter = id;
            lastScrollY = 0;
            if (scroll != null) scroll.scrollTo(0, 0);
            reload();
        });
        return tab;
    }

    private int findCategoryDropIndex(LinearLayout row, View dragged, float rawX) {
        for (int i = 2; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child == dragged) continue;
            int[] location = new int[2];
            child.getLocationOnScreen(location);
            if (rawX < location[0] + child.getWidth() / 2f) return i;
        }
        return row.getChildCount();
    }

    private void saveCategoryTabOrder(LinearLayout row) {
        List<Integer> orderedIds = new ArrayList<>();
        for (int i = 2; i < row.getChildCount(); i++) {
            Object tag = row.getChildAt(i).getTag();
            if (tag instanceof Integer) orderedIds.add((Integer) tag);
        }
        if (!orderedIds.isEmpty()) TaskCategories.reorder(this, orderedIds);
    }

    private String todayLabel() {
        java.text.SimpleDateFormat format =
                new java.text.SimpleDateFormat("M月d日 EEEE", Locale.CHINA);
        return format.format(new java.util.Date());
    }

    private void updateQuickDayChip(TextView chip, Calendar day) {
        String date = new java.text.SimpleDateFormat("M月d日 EEEE", Locale.CHINA)
                .format(day.getTime());
        chip.setText("日期 · " + date + "  ›");
    }

    /** 当前页面真正展示的可选任务，不跨分类、不跨日期。 */
    private List<ReminderSettings.Rule> selectableTasks() {
        List<Integer> ideaIds = FocusStore.ideaRuleIds(this);
        List<ReminderSettings.Rule> result = new ArrayList<>();
        java.util.Set<Integer> categoryIds = new java.util.HashSet<>();
        for (TaskCategories.Category cat : TaskCategories.all(this)) categoryIds.add(cat.id);
        if (categoryFilter == -3) return result;
        for (ReminderSettings.Rule task : tasksForSelectedDay()) {
            if (ideaIds.contains(task.id)) continue;
            int catId = categoryIds.contains(task.categoryId) ? task.categoryId : 0;
            if (categoryFilter >= 0 && catId != categoryFilter) continue;
            result.add(task);
        }
        return result;
    }

    /** 兼容旧方法名；选择模式现在直接在当前页面渲染。 */
    private void renderSelectList() {
        if (addFabView != null) addFabView.setVisibility(View.GONE);
        if (selectionBar != null) selectionBar.setVisibility(View.VISIBLE);
        headerHost.removeAllViews();
        headerHost.addView(buildHeader(0, 0));
        listContainer.removeAllViews();
        List<ReminderSettings.Rule> tasks = selectableTasks();
        listContainer.addView(buildSectionHeader("选择任务", String.valueOf(tasks.size()),
                "", null));
        LinearLayout card = groupCard();
        for (int i = 0; i < tasks.size(); i++) {
            final ReminderSettings.Rule task = tasks.get(i);
            if (i > 0) addDivider(card);
            final boolean checked = selectedIds.contains(task.id);
            LinearLayout row = TaskRowKit.mainRow(this);
            TextView box = TaskRowKit.circleCheck(this, checked, null);
            box.setOnClickListener(v -> toggleSelected(task.id));
            row.addView(box, TaskRowKit.checkParams(this));
            TextView title = TaskRowKit.title(this,
                    task.title.isEmpty() ? "未命名任务" : task.title, false);
            row.addView(title, TaskRowKit.titleParams(this));
            TextView state = text(checked ? "已选" : "选择", 11,
                    checked ? UiPalette.ACCENT : UiPalette.MUTED, true);
            state.setPadding(dp(6), dp(2), dp(2), dp(2));
            row.addView(state);
            row.setOnClickListener(v -> toggleSelected(task.id));
            card.addView(row);
        }
        if (tasks.isEmpty()) {
            TextView empty = text("当前没有可选择的条目", 13, UiPalette.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(24), dp(16), dp(24));
            card.addView(empty);
        }
        listContainer.addView(card);
        selectableTaskCount = tasks.size();
        refreshSelectionBar();
    }

    private void toggleSelected(int id) {
        boolean checked = !selectedIds.contains(id);
        if (checked) selectedIds.add(id);
        else selectedIds.remove(id);
        Runnable updater = selectionRowUpdaters.get(id);
        if (updater != null) updater.run();
        refreshSelectionBar();
    }

    private void toggleSelectAll() {
        List<ReminderSettings.Rule> tasks = selectableTasks();
        boolean all = !tasks.isEmpty() && selectedIds.size() >= tasks.size();
        selectedIds.clear();
        if (!all) {
            for (ReminderSettings.Rule task : tasks) selectedIds.add(task.id);
        }
        selectableTaskCount = tasks.size();
        for (Runnable updater : selectionRowUpdaters.values()) updater.run();
        refreshSelectionBar();
    }

    private void refreshSelectionBar() {
        if (selectionCount == null) return;
        selectionCount.setText(selectedIds.size() + " 条");
        boolean all = selectableTaskCount > 0 && selectedIds.size() >= selectableTaskCount;
        if (selectAllView != null) selectAllView.setText(all ? "全不选" : "全选");
    }

    private void moveSelectedToCategory() {
        // 只处理当前日期/分类下仍然可见的选中任务，不能误移动之前页面的选择。
        final java.util.Set<Integer> ids = new java.util.HashSet<>();
        int commonCategory = -1;
        for (ReminderSettings.Rule task : selectableTasks()) {
            if (!selectedIds.contains(task.id)) continue;
            if (ids.isEmpty()) commonCategory = task.categoryId;
            else if (commonCategory != task.categoryId) commonCategory = -1;
            ids.add(task.id);
        }
        if (ids.isEmpty()) {
            Toast.makeText(this, "先选几条", Toast.LENGTH_SHORT).show();
            return;
        }
        discardDeleteUndo();
        CategoryPicker.show(this, commonCategory, cat -> {
            // 弹窗期间不保存旧 Rule：从存储读取最新字段，只更新分类。
            int count = ReminderSettings.moveTasksToCategory(this, ids, cat.id);
            selectedIds.clear();
            selectMode = false;
            reload();
            Toast.makeText(this, "已移到「" + cat.name + "」 " + count + " 条",
                    Toast.LENGTH_SHORT).show();
        });
    }

    private void moveSelectedToBox() {
        if (selectedIds.isEmpty()) {
            Toast.makeText(this, "先选几条", Toast.LENGTH_SHORT).show();
            return;
        }
        discardDeleteUndo();
        int count = 0;
        for (ReminderSettings.Rule task : selectableTasks()) {
            if (!selectedIds.contains(task.id)) continue;
            BoardStore.addFromTask(this, task.title, Subtasks.of(this, task.id));
            Subtasks.deleteForParent(this, task.id);
            ReminderSettings.deleteRule(this, task.id);
            count++;
        }
        selectedIds.clear();
        selectMode = false;
        reload();
        Toast.makeText(this, "已移入宝箱 " + count + " 条", Toast.LENGTH_SHORT).show();
    }

    private void confirmDeleteSelected() {
        if (selectedIds.isEmpty()) {
            Toast.makeText(this, "先选几条", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<Integer> ids = new ArrayList<>();
        for (ReminderSettings.Rule task : selectableTasks()) {
            if (selectedIds.contains(task.id)) ids.add(task.id);
        }
        if (ids.isEmpty()) {
            Toast.makeText(this, "先选几条", Toast.LENGTH_SHORT).show();
            return;
        }
        final int count = ids.size();
        new AlertDialog.Builder(this)
                .setTitle("删除选中任务")
                .setMessage("删除 " + count + " 条任务？提醒和子任务会一起删除。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    hideCompletionBar();
                    discardDeleteUndo();
                    TaskDeleteUndo.Batch batch = TaskDeleteUndo.deleteTasks(
                            this, ids, System.currentTimeMillis());
                    selectedIds.clear();
                    selectMode = false;
                    reload();
                    if (batch == null) {
                        Toast.makeText(this, "这批任务已经不在清单里了", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    showDeleteUndoBar(batch);
                    Toast.makeText(this, "已删除 " + batch.taskCount() + " 条",
                            Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void showMoreMenu() {
        ReminderSettings.Rule overview = overviewRule();
        final boolean overviewOn = overview != null && overview.enabled;
        final boolean otherOn = showOtherDates();
        final boolean autoColors = TaskCategories.autoColors(this);
        String[] labels = {
                "提醒方式 · " + TaskReminderMode.label(this),
                "预览锁屏任务卡",
                overviewOn ? "总览提醒 · 已开" : "总览提醒 · 已关",
                "总览提醒设置",
                "关闭全部单独提醒",
                otherOn ? "隐藏其他日期任务" : "显示其他日期任务",
                autoColors ? "分类颜色 · 自动分配" : "分类颜色 · 不区分（素白）",
                "重置今日",
                "复制今天任务情况",
                "清空全部任务"};
        FormKit.options(this, null, labels, 9, which -> {
            if (which == 0) showReminderModeDialog();
            else if (which == 1) LockScreenCardService.preview(this);
            else if (which == 2) setOverviewEnabled(!overviewOn);
            else if (which == 3) showOverviewEditor();
            else if (which == 4) confirmDisableAllTaskReminders();
            else if (which == 5) {
                boolean next = !otherOn;
                getSharedPreferences(PREFS_UI, MODE_PRIVATE).edit()
                        .putBoolean("show_other_dates", next).apply();
                if (next) futureExpanded = true;
                reload();
            } else if (which == 6) {
                boolean next = !autoColors;
                TaskCategories.setAutoColors(this, next);
                reload();
                Toast.makeText(this, next ? "分类颜色：自动分配" : "分类颜色：不区分，卡片素白",
                        Toast.LENGTH_SHORT).show();
            } else if (which == 7) confirmResetToday();
            else if (which == 8) copyTodaySummary();
            else confirmClearAll();
        });
    }

    /** 把今天的任务按分类拼成一段文字复制走，带完成状态和进行中标记。 */
    private void copyTodaySummary() {
        if (ReminderSettings.MODULE_BOARD.equals(module)) {
            Toast.makeText(this, "宝箱页没有任务分类", Toast.LENGTH_SHORT).show();
            return;
        }
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<Integer> ideaIds = FocusStore.ideaRuleIds(this);
        List<TaskCategories.Category> cats = TaskCategories.all(this);

        List<ReminderSettings.Rule> tasks = new ArrayList<>();
        for (ReminderSettings.Rule task : Tasks.today(this)) {
            if (ideaIds.contains(task.id)) continue;
            tasks.add(task);
        }

        StringBuilder sb = new StringBuilder();
        sb.append(new java.text.SimpleDateFormat("M月d日", Locale.CHINA)
                .format(new java.util.Date())).append(" 任务情况\n");

        List<Habits.Habit> habits = new ArrayList<>();
        int habitDone = 0;
        for (Habits.Habit habit : Habits.all(this)) {
            if (!habit.isScheduledForToday()) continue;
            habits.add(habit);
            if (Habits.isCompletedToday(this, habit.id, dayStart)) habitDone++;
        }

        int doneCount = 0;
        for (ReminderSettings.Rule task : tasks) {
            if (ReminderRecord.completedOn(this, ReminderSettings.MODULE_TASK,
                    task.title, dayStart)) doneCount++;
        }
        sb.append("完成 ").append(doneCount + habitDone)
                .append(" / ").append(tasks.size() + habits.size()).append('\n');

        boolean wroteAny = false;
        java.util.Set<String> listed = new java.util.HashSet<>();
        for (TaskCategories.Category cat : cats) {
            List<ReminderSettings.Rule> inCat = new ArrayList<>();
            for (ReminderSettings.Rule task : tasks) {
                int catId = task.categoryId;
                boolean known = false;
                for (TaskCategories.Category c : cats) {
                    if (c.id == catId) { known = true; break; }
                }
                if ((known ? catId : 0) == cat.id) inCat.add(task);
            }
            if (inCat.isEmpty()) continue;
            wroteAny = true;
            sb.append('\n').append(cat.name).append('\n');
            for (ReminderSettings.Rule task : inCat) {
                boolean done = ReminderRecord.completedOn(this,
                        ReminderSettings.MODULE_TASK, task.title, dayStart);
                listed.add(task.title);
                sb.append(done ? "✓ " : "□ ").append(
                        task.title.isEmpty() ? "未命名任务" : task.title);
                if (!done && TaskProgress.isInProgress(this, task.id, dayStart)) {
                    sb.append("（进行中）");
                }
                sb.append('\n');
            }
        }

        // 微习惯也算今日任务情况的一部分
        if (!habits.isEmpty()) {
            wroteAny = true;
            sb.append('\n').append("微习惯").append('\n');
            for (Habits.Habit habit : habits) {
                boolean done = Habits.isCompletedToday(this, habit.id, dayStart);
                listed.add(habit.title);
                sb.append(done ? "✓ " : "□ ").append(habit.title).append('\n');
            }
        }

        // 今天完成过、但已经不在清单里的（删了/改名了）：也要留一条记录
        List<String> extras = new ArrayList<>();
        for (ReminderRecord record : ReminderRecord.all(this)) {
            if (!ReminderRecord.KIND_DONE.equals(record.kind)) continue;
            if (!ReminderSettings.MODULE_TASK.equals(record.module)) continue;
            if (record.endedAt < dayStart || record.endedAt >= dayStart + 24 * 60 * 60 * 1000L) continue;
            if (listed.contains(record.action) || extras.contains(record.action)) continue;
            extras.add(record.action);
        }
        if (!extras.isEmpty()) {
            wroteAny = true;
            sb.append('\n').append("其他已完成").append('\n');
            for (String title : extras) sb.append("✓ ").append(title).append('\n');
        }

        if (!wroteAny) sb.append("\n今天没有任务\n");

        android.content.ClipboardManager manager =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (manager != null) {
            manager.setPrimaryClip(android.content.ClipData.newPlainText(
                    "今日任务", sb.toString().trim()));
        }
        Toast.makeText(this, "已复制今天任务情况", Toast.LENGTH_SHORT).show();
    }

    /** 任务定时提醒方式二选一：锁屏任务卡 / 通知提醒（沿用原定时规则，只换呈现形式）。 */
    private void showReminderModeDialog() {
        String[] modes = {"锁屏任务卡 · 到点弹任务页", "通知提醒 · 随机问一条未完成任务"};
        int current = TaskReminderMode.isNotification(this) ? 1 : 0;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("提醒方式")
                .setSingleChoiceItems(modes, current, (d, which) -> {
                    d.dismiss();
                    if (which == 1) {
                        TaskReminderMode.apply(this, TaskReminderMode.NOTIFICATION);
                        Toast.makeText(this, "已改为通知提醒：到点随机抽一条未完成任务问你",
                                Toast.LENGTH_LONG).show();
                    } else {
                        TaskReminderMode.apply(this, TaskReminderMode.LOCK_CARD);
                        Toast.makeText(this, "已改为锁屏任务卡：到点弹任务页",
                                Toast.LENGTH_LONG).show();
                    }
                    reload();
                })
                .setNegativeButton("取消", null)
                .create();
        FormKit.showStyled(this, dialog);
    }

    /** 锁屏任务卡开关：靠全屏通知拉起卡片页。 */
    private void toggleLockScreenCard() {
        if (LockScreenCardService.isEnabled(this)) {
            LockScreenCardService.setEnabled(this, false);
            Toast.makeText(this, "已关闭锁屏任务卡", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            pendingLockScreenEnable = true;
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("先允许悬浮窗")
                    .setMessage("锁屏任务页要像霸屏提醒一样直接盖在锁屏上，需要悬浮窗权限。\n\n开完回来会自动打开。")
                    .setNegativeButton("取消", (d, w) -> pendingLockScreenEnable = false)
                    .setPositiveButton("去开启", (d, w) -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (RuntimeException error) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())));
                        }
                    })
                    .create();
            FormKit.showStyled(this, dialog);
            return;
        }
        if (!LockScreenCardService.canUseFullScreen(this)) {
            pendingLockScreenEnable = true;
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("先允许全屏通知")
                    .setMessage("锁屏任务卡要用「全屏通知」才能盖在锁屏上。\n\n开完回来会自动打开。")
                    .setNegativeButton("取消", (d, w) -> pendingLockScreenEnable = false)
                    .setPositiveButton("去开启", (d, w) -> {
                        Intent intent = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                Uri.parse("package:" + getPackageName()));
                        try {
                            startActivity(intent);
                        } catch (RuntimeException error) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())));
                        }
                    })
                    .create();
            FormKit.showStyled(this, dialog);
            return;
        }
        LockCardNotification.cancel(this);
        LockScreenCardService.setEnabled(this, true);
        Toast.makeText(this, "已开启：锁屏亮起时会浮出任务卡", Toast.LENGTH_LONG).show();
    }

    private boolean showOtherDates() {
        return getSharedPreferences(PREFS_UI, MODE_PRIVATE)
                .getBoolean("show_other_dates", false);
    }

    /** 一键把任务页所有条目的单独提醒关掉（任务本身不删，微习惯不受影响）。 */
    private void confirmDisableAllTaskReminders() {
        int enabledCount = 0;
        for (ReminderSettings.Rule task : tasksAll()) {
            if (ReminderSettings.active(this, task)) enabledCount++;
        }
        if (enabledCount == 0) {
            Toast.makeText(this, "现在没有开着的单独提醒", Toast.LENGTH_SHORT).show();
            return;
        }
        final int total = enabledCount;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("关闭全部单独提醒")
                .setMessage("会把 " + total + " 条任务的单独提醒全部关掉，任务本身不会删。确定吗？")
                .setNegativeButton("取消", null)
                .setPositiveButton("全部关闭", (d, w) -> {
                    for (ReminderSettings.Rule task : tasksAll()) {
                        if (ReminderSettings.active(this, task)) {
                            SingleReminder.removeTask(this, task.id);
                            ReminderSettings.upsertRule(this, task.withEnabled(false));
                        }
                    }
                    reload();
                    Toast.makeText(this, "已关闭 " + total + " 条单独提醒", Toast.LENGTH_SHORT).show();
                })
                .create();
        FormKit.showStyled(this, dialog);
    }

    // ---------------------------------------------------------------- 列表

    /** 顶部「正在做」条：显示当前主任务，点一下回「现在」页。 */
    private View buildFocusBar() {
        String title = FocusStore.currentTitle(this);
        if (title.isEmpty()) return null;

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(11), dp(14), dp(11));
        bar.setBackground(FormKit.round(this, UiPalette.PALE, 14));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        bar.setLayoutParams(params);

        bar.addView(text("●", 11, UiPalette.ACCENT, false));

        TextView label = text("正在做", 11, UiPalette.MUTED, true);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
        labelParams.leftMargin = dp(6);
        bar.addView(label, labelParams);

        TextView name = text(title, 14, UiPalette.ACCENT, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.leftMargin = dp(10);
        bar.addView(name, nameParams);

        bar.addView(text("›", 16, UiPalette.ACCENT, true));
        bar.setOnClickListener(v -> startActivity(new Intent(this, FocusActivity.class)));
        return bar;
    }

    /** 当前选中日期的清单：白板直接取同 module 的规则，不按日期过滤。 */
    private List<ReminderSettings.Rule> tasksForSelectedDay() {
        if (ReminderSettings.MODULE_BOARD.equals(module)) {
            return ReminderSettings.moduleRules(this, module);
        }
        return Tasks.forDay(this, selectedDay.getTimeInMillis());
    }

    private boolean selectedIsToday() {
        return sameCalendarDay(selectedDay, Calendar.getInstance());
    }

    /** 单次任务过了原定日期还没做完：今天清单里顺延显示的那一条。 */
    private boolean isCarriedOver(ReminderSettings.Rule task, long dayStart) {
        return task.isOnceSchedule() && ReminderRecord.dayStart(task.onceAt) < dayStart;
    }

    private long selectedDayStart() {
        return ReminderRecord.dayStart(selectedDay.getTimeInMillis());
    }

    private String selectedDayLabel() {
        String date = new java.text.SimpleDateFormat("M月d日 EEEE", Locale.CHINA)
                .format(selectedDay.getTime());
        return selectedIsToday() ? "今天 · " + date : date;
    }

    private void pickSelectedDay() {
        CalendarPicker.show(this, selectedDay, picked -> {
            selectedDay = (Calendar) picked.clone();
            reload();
        });
    }

    private static boolean sameCalendarDay(Calendar first, Calendar second) {
        return first.get(Calendar.YEAR) == second.get(Calendar.YEAR)
                && first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR);
    }

    /** 「之后的任务」用的全量列表。 */
    private List<ReminderSettings.Rule> tasksAll() {
        if (ReminderSettings.MODULE_BOARD.equals(module)) {
            return ReminderSettings.moduleRules(this, module);
        }
        return Tasks.all(this);
    }

    /** 白板条目的日期戳（yyyy-MM-dd）。 */
    private String boardDayKey() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                .format(new java.util.Date());
    }

    /** 白板条目用 deckId 记创建日期，过期的（昨天的）开机就清掉。 */
    private void purgeStaleBoard() {
        String today = boardDayKey();
        for (ReminderSettings.Rule rule : ReminderSettings.moduleRules(this, module)) {
            if (rule.deckId == null || !today.equals(rule.deckId)) {
                ReminderSettings.deleteRule(this, rule.id);
            }
        }
    }

    private void reload() {
        if (selectMode) {
            hideCompletionBar();
            // 开始新一批选择就放弃上一批的撤销，避免之后误恢复更早删的任务。
            discardDeleteUndo();
        }
        if (selectionBar != null) selectionBar.setVisibility(selectMode ? View.VISIBLE : View.GONE);
        updateAddFabVisibility();
        // 重画前先记住当前滚动位置，画完再滑回去
        final int restoreY = lastScrollY;

        // 「刚想到的」那些念头有自己的页面，不在任务清单里重复出现
        List<Integer> ideaIds = FocusStore.ideaRuleIds(this);
        long dayStart = selectedDayStart();

        // 按分类分组（先建分类表，才能把无效的筛选退回总览、把孤儿任务算进默认分类）
        List<TaskCategories.Category> cats = TaskCategories.all(this);
        java.util.Set<Integer> catIds = new java.util.HashSet<>();
        for (TaskCategories.Category cat : cats) catIds.add(cat.id);
        if (categoryFilter >= 0 && !catIds.contains(categoryFilter)) {
            categoryFilter = -2;
        }
        selectionRowUpdaters.clear();
        if (selectMode) {
            List<ReminderSettings.Rule> selectable = selectableTasks();
            java.util.Set<Integer> visibleIds = new java.util.HashSet<>();
            for (ReminderSettings.Rule task : selectable) visibleIds.add(task.id);
            selectedIds.retainAll(visibleIds);
            selectableTaskCount = selectable.size();
            refreshSelectionBar();
        }
        boolean filtering = categoryFilter >= 0 || categoryFilter == -3;
        boolean habitFilter = categoryFilter == -3;

        List<ReminderSettings.Rule> tasks = new ArrayList<>();
        for (ReminderSettings.Rule task : tasksForSelectedDay()) {
            if (ideaIds.contains(task.id)) continue;
            int catId = catIds.contains(task.categoryId) ? task.categoryId : 0;
            if (categoryFilter >= 0 && catId != categoryFilter) continue;
            if (habitFilter) continue;
            tasks.add(task);
        }

        java.util.Map<Integer, List<ReminderSettings.Rule>> byCat = new java.util.HashMap<>();
        java.util.Map<Integer, List<ReminderSettings.Rule>> doneByCat = new java.util.HashMap<>();
        for (TaskCategories.Category cat : cats) {
            byCat.put(cat.id, new ArrayList<>());
            doneByCat.put(cat.id, new ArrayList<>());
        }
        
        for (ReminderSettings.Rule task : tasks) {
            // 分类被删掉或数据异常时，退回默认分类，不能让任务凭空消失
            int catId = byCat.containsKey(task.categoryId) ? task.categoryId : 0;
            if (ReminderRecord.completedOn(this, module, task.title, dayStart)) {
                List<ReminderSettings.Rule> list = doneByCat.get(catId);
                if (list != null) list.add(task);
            } else {
                List<ReminderSettings.Rule> list = byCat.get(catId);
                if (list != null) list.add(task);
            }
        }

        // 用户拖动过的顺序优先，没拖过的按原来的先后排在后面
        for (TaskCategories.Category cat : cats) {
            List<ReminderSettings.Rule> pendingList = byCat.get(cat.id);
            if (pendingList != null && !pendingList.isEmpty()) {
                List<ReminderSettings.Rule> sorted = TaskOrder.sort(this, module, pendingList);
                pendingList.clear();
                pendingList.addAll(sorted);
            }
            List<ReminderSettings.Rule> doneList = doneByCat.get(cat.id);
            if (doneList != null && !doneList.isEmpty()) {
                List<ReminderSettings.Rule> sorted = TaskOrder.sort(this, module, doneList);
                doneList.clear();
                doneList.addAll(sorted);
            }
        }
        
        int doneToday = 0;
        for (ReminderSettings.Rule task : tasks) {
            if (ReminderRecord.completedOn(this, module, task.title, dayStart)) {
                doneToday++;
            }
        }
        if (habitFilter) {
            doneToday = Habits.countCompletedToday(this, dayStart);
            refreshHeader(doneToday, Habits.todayAvailable(this).size());
        } else {
            refreshHeader(doneToday, tasks.size());
        }

        listContainer.removeAllViews();
        if (habitFilter) {
            listContainer.addView(buildHabitSection(dayStart));
        } else {
        // 「正在做」和微习惯只属于今天，而且不归任何分类，选了分类就看纯任务
        if (!ReminderSettings.MODULE_BOARD.equals(module) && selectedIsToday() && !filtering) {
            View focusBar = buildFocusBar();
            if (focusBar != null) listContainer.addView(focusBar);
            listContainer.addView(buildHabitSection(dayStart));
        }
        
        // 按分类渲染（总览且有多个分类时才显示分组标题；单看一个分类就不再重复标题）
        boolean showHeaders = cats.size() > 1 && !filtering;
        boolean anyPending = false;
        for (TaskCategories.Category cat : cats) {
            List<ReminderSettings.Rule> pending = byCat.get(cat.id);
            List<ReminderSettings.Rule> done = doneByCat.get(cat.id);
            if (pending == null || pending.isEmpty()) continue;
            anyPending = true;
            int totalCount = pending.size() + (done != null ? done.size() : 0);
            if (showHeaders) {
                listContainer.addView(buildCategoryHeader(cat, totalCount));
            }
            if (!showHeaders || cat.expanded) {
                LinearLayout card = groupCard(cat.cardKind());
                for (int i = 0; i < pending.size(); i++) {
                    card.addView(buildRow(pending.get(i), dayStart, categoryIds(pending),
                            i < pending.size() - 1, cat.cardKind()));
                }
                listContainer.addView(card);
            }
        }

        if (!anyPending) {
            int onlyKind = -1;
            if (filtering) {
                for (TaskCategories.Category cat : cats) {
                    if (cat.id == categoryFilter) onlyKind = cat.cardKind();
                }
            }
            LinearLayout card = groupCard(onlyKind);
            String emptyText;
            if (filtering) {
                String catName = "这个分类";
                for (TaskCategories.Category cat : cats) {
                    if (cat.id == categoryFilter) catName = cat.name;
                }
                emptyText = "「" + catName + "」今天没有任务，点右下角 + 新建一个";
            } else {
                emptyText = selectedIsToday()
                        ? "今天没有任务，点右下角 + 新建一个"
                        : "这一天没有任务，点右下角 + 新建一个";
            }
            TextView hint = text(emptyText, 13, UiPalette.MUTED, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(dp(16), dp(20), dp(16), dp(22));
            card.addView(hint);
            listContainer.addView(card);
        }
        
        // 不在选中日期的任务（未来、过期、其它星期）收进「其他日期」，默认折叠
        java.util.Set<Integer> listedIds = new java.util.HashSet<>();
        for (ReminderSettings.Rule task : tasks) listedIds.add(task.id);
        long todayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<ReminderSettings.Rule> other = new ArrayList<>();
        for (ReminderSettings.Rule task : tasksAll()) {
            if (ideaIds.contains(task.id)) continue;
            if (listedIds.contains(task.id)) continue;
            if (categoryFilter >= 0) {
                int catId = catIds.contains(task.categoryId) ? task.categoryId : 0;
                if (catId != categoryFilter) continue;
            }
            // 单次任务过了那天、并且那天已经打完勾，就不再出现在「其他日期」里
            if (ReminderSettings.MODULE_TASK.equals(module) && task.isOnceSchedule()
                    && task.onceAt < todayStart
                    && ReminderRecord.completedOn(this, module, task.title,
                            ReminderRecord.dayStart(task.onceAt))) continue;
            // 旧版快速任务完成过一次就收起来，不再每天冒出来
            if (Tasks.isLegacyQuickTask(task)
                    && Tasks.completedBefore(this, task, todayStart)) continue;
            other.add(task);
        }
        if (showOtherDates() && !other.isEmpty()) {
            listContainer.addView(buildFutureSection(other));
        }
        
        List<ReminderSettings.Rule> allDone = new ArrayList<>();
        for (TaskCategories.Category cat : cats) {
            List<ReminderSettings.Rule> done = doneByCat.get(cat.id);
            if (done != null) allDone.addAll(done);
        }
        if (!allDone.isEmpty()) {
            listContainer.addView(buildCompletedSection(allDone, dayStart));
        }
        }

        // 等布局完成再滑回去（post 有可能比首帧布局早，尺寸还是 0 会被夹成顶部）
        scroll.getViewTreeObserver().addOnGlobalLayoutListener(
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override public void onGlobalLayout() {
                        if (listContainer.getHeight() <= 0 || scroll.getHeight() <= 0) return;
                        scroll.scrollTo(0, restoreY);
                        scroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                    }
                });
    }

    // ------------------------------------------------------------ 卡片与分组

    /** 分组容器：一张大圆角卡片包住整组行，行间靠内凹细线分隔。 */
    private LinearLayout groupCard() {
        return groupCard(-1);
    }

    /** 分类分组容器：卡片底色跟着分类颜色走；colorKind < 0 时用普通卡底色。 */
    private LinearLayout groupCard(int colorKind) {
        return cardWithColor(colorKind >= 0
                ? UiPalette.categoryCard(colorKind) : UiPalette.SURFACE);
    }

    /** 微习惯卡片：复用普通任务的默认卡片颜色。 */
    private LinearLayout habitCard() {
        return cardWithColor(UiPalette.SURFACE);
    }

    /** 不区分配色（全绿）模式：微习惯卡片也用淡绿，而不是紫。 */
    private boolean plainColors() {
        return !TaskCategories.autoColors(this);
    }

    private LinearLayout cardWithColor(int color) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(color);
        bg.setStroke(dp(1), UiPalette.BORDER);
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setElevation(dp(2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(6);
        card.setLayoutParams(params);
        return card;
    }

    /** 行间分隔线：从文字起始位置开始，不顶到卡片边缘。 */
    private void addDivider(LinearLayout card) {
        View line = new View(this);
        line.setBackgroundColor(UiPalette.hairline());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.leftMargin = dp(50);
        card.addView(line, params);
    }

    /** 分组头：小标题 + 计数 + 细线 + 右侧操作。 */
    private View buildSectionHeader(String name, String count, String action,
                                    View.OnClickListener onAction) {
        return TaskRowKit.sectionHeader(this, name, count, action, onAction);
    }

    private View buildSectionHeader(String name, String count, String action,
                                    View.OnClickListener onAction, int colorKind) {
        return TaskRowKit.sectionHeader(this, name, count, action, onAction, colorKind);
    }

    // ------------------------------------------------------------ 微习惯

    private View buildHabitSection(long dayStart) {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, dp(6), 0, dp(6));

        int completed = Habits.countCompletedToday(this, dayStart);
        List<Habits.Habit> todayHabits = Habits.todayScheduled(this);
        int total = Habits.todayAvailable(this).size();

        View habitHeader = buildSectionHeader("微习惯", completed + "/" + total,
                habitExpanded ? "⌃" : "⌄", null);
        habitHeader.setOnClickListener(v -> {
            habitExpanded = !habitExpanded;
            reload();
        });
        // 和其他分类一样，长按这一栏就能改颜色；新建习惯也收进同一个菜单
        habitHeader.setOnLongClickListener(v -> {
            showHabitSectionMenu();
            return true;
        });
        section.addView(habitHeader);

        if (!habitExpanded) return section;

        // 做过的习惯收进「已完成」，不占主列表位置
        List<Habits.Habit> pendingHabits = new ArrayList<>();
        List<Habits.Habit> doneHabits = new ArrayList<>();
        for (Habits.Habit habit : todayHabits) {
            if (Habits.isCompletedToday(this, habit.id, dayStart)) doneHabits.add(habit);
            else pendingHabits.add(habit);
        }

        LinearLayout card = habitCard();
        if (todayHabits.isEmpty()) {
            LinearLayout emptyBox = new LinearLayout(this);
            emptyBox.setOrientation(LinearLayout.VERTICAL);
            emptyBox.setPadding(dp(16), dp(12), dp(16), dp(12));
            emptyBox.addView(text("今天没有要做的习惯", 13, UiPalette.INK, true));
            TextView emptySub = text("点下面「＋ 新习惯」添加，比如八段锦、颈椎训练", 12, UiPalette.MUTED, false);
            LinearLayout.LayoutParams emptySubParams = new LinearLayout.LayoutParams(-1, -2);
            emptySubParams.topMargin = dp(3);
            emptyBox.addView(emptySub, emptySubParams);
            card.addView(emptyBox);
        } else if (pendingHabits.isEmpty()) {
            LinearLayout allDoneBox = new LinearLayout(this);
            allDoneBox.setOrientation(LinearLayout.VERTICAL);
            allDoneBox.setPadding(dp(16), dp(12), dp(16), dp(12));
            allDoneBox.addView(text("今天的习惯都做完了", 13, UiPalette.INK, true));
            TextView allDoneSub = text("想再来一次，点下面的「已完成」展开", 12, UiPalette.MUTED, false);
            LinearLayout.LayoutParams allDoneSubParams = new LinearLayout.LayoutParams(-1, -2);
            allDoneSubParams.topMargin = dp(3);
            allDoneBox.addView(allDoneSub, allDoneSubParams);
            card.addView(allDoneBox);
        } else {
            for (int i = 0; i < pendingHabits.size(); i++) {
                if (i > 0) addDivider(card);
                card.addView(buildHabitRow(pendingHabits.get(i), dayStart));
            }
        }

        TextView addHabitRow = text("＋ 新习惯", 12, UiPalette.ACCENT, true);
        addHabitRow.setGravity(Gravity.CENTER);
        addHabitRow.setPadding(0, dp(11), 0, dp(11));
        addHabitRow.setOnClickListener(v -> addHabit());
        card.addView(addHabitRow);
        section.addView(card);

        if (!doneHabits.isEmpty()) {
            View doneHeader = buildSectionHeader("已完成", String.valueOf(doneHabits.size()),
                    habitDoneExpanded ? "⌃" : "⌄", null);
            doneHeader.setOnClickListener(v -> {
                habitDoneExpanded = !habitDoneExpanded;
                reload();
            });
            section.addView(doneHeader);

            if (habitDoneExpanded) {
                LinearLayout doneCard = habitCard();
                for (int i = 0; i < doneHabits.size(); i++) {
                    if (i > 0) addDivider(doneCard);
                    doneCard.addView(buildHabitRow(doneHabits.get(i), dayStart));
                }
                section.addView(doneCard);
            }
        }
        return section;
    }

    private void addHabit() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(4));

        TextView heading = text("新习惯", 18, UiPalette.INK, true);
        heading.setGravity(Gravity.CENTER);
        box.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        TextView sub = text("默认每天都要做，之后点条目就能改频率", 12, UiPalette.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-1, -2);
        subParams.topMargin = dp(6);
        subParams.bottomMargin = dp(16);
        box.addView(sub, subParams);

        final EditText input = FormKit.textInput(this, "比如：打八段锦、颈椎训练", "");
        input.setGravity(Gravity.CENTER_VERTICAL);
        input.setTextSize(15);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));

        final int[] type = {Habits.TYPE_ITEM};
        LinearLayout types = FormKit.segmentGroup(this);
        TextView itemType = FormKit.segmentOption(this, "事项型", true);
        TextView countType = FormKit.segmentOption(this, "次数型", false);
        types.addView(itemType, new LinearLayout.LayoutParams(0, -2, 1));
        types.addView(countType, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams typeParams = new LinearLayout.LayoutParams(-1, -2);
        typeParams.topMargin = dp(12);
        box.addView(types, typeParams);

        LinearLayout countSettings = new LinearLayout(this);
        countSettings.setOrientation(LinearLayout.HORIZONTAL);
        countSettings.setGravity(Gravity.CENTER_VERTICAL);
        countSettings.setPadding(0, dp(10), 0, dp(6));
        final int[] target = {3};
        final TextView targetValue = text("3 次", 15, UiPalette.INK, true);
        TextView minus = text("−", 18, UiPalette.INK, true);
        minus.setGravity(Gravity.CENTER);
        minus.setBackground(FormKit.round(this, UiPalette.SOFT, 10));
        TextView plus = text("＋", 18, UiPalette.INK, true);
        plus.setGravity(Gravity.CENTER);
        plus.setBackground(FormKit.round(this, UiPalette.SOFT, 10));
        minus.setOnClickListener(v -> {
            target[0] = Math.max(1, target[0] - 1);
            targetValue.setText(target[0] + " 次");
        });
        plus.setOnClickListener(v -> {
            target[0] = Math.min(50, target[0] + 1);
            targetValue.setText(target[0] + " 次");
        });
        countSettings.addView(minus, new LinearLayout.LayoutParams(dp(36), dp(36)));
        countSettings.addView(targetValue, new LinearLayout.LayoutParams(0, -2, 1));
        countSettings.addView(plus, new LinearLayout.LayoutParams(dp(36), dp(36)));
        countSettings.setVisibility(android.view.View.GONE);
        box.addView(countSettings);

        Runnable updateType = () -> {
            FormKit.setSegmentSelected(itemType, type[0] == Habits.TYPE_ITEM);
            FormKit.setSegmentSelected(countType, type[0] == Habits.TYPE_COUNT);
            countSettings.setVisibility(type[0] == Habits.TYPE_COUNT
                    ? android.view.View.VISIBLE : android.view.View.GONE);
        };
        itemType.setOnClickListener(v -> { type[0] = Habits.TYPE_ITEM; updateType.run(); });
        countType.setOnClickListener(v -> { type[0] = Habits.TYPE_COUNT; updateType.run(); });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("添加", null)
                .create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String title = input.getText().toString().trim();
                if (title.isEmpty()) {
                    Toast.makeText(this, "先写个名字", Toast.LENGTH_SHORT).show();
                    return;
                }
                Habits.Habit habit = Habits.add(this, title);
                if (type[0] == Habits.TYPE_COUNT) {
                    habit.type = Habits.TYPE_COUNT;
                    habit.targetCount = target[0];
                    Habits.update(this, habit);
                }
                dialog.dismiss();
                reload();
            });
        });
        FormKit.showStyled(this, dialog);
    }

    private View buildHabitRow(Habits.Habit habit, long dayStart) {
        boolean done = Habits.isCompletedToday(this, habit.id, dayStart);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(14), dp(12), dp(14), dp(12));

        // Checkbox：圆形，勾上变实心；次数型点一下记一次
        final boolean countType = habit.isCountType();
        final int count = countType ? Habits.countToday(this, habit.id, dayStart) : (done ? 1 : 0);
        final int habitKind = habit.color >= 0 ? habit.color : -1;
        final boolean lockedOut = habit.locked && !Habits.isUnlockedToday(this, habit.id);
        GradientDrawable cbShape = new GradientDrawable();
        cbShape.setShape(GradientDrawable.OVAL);
        cbShape.setColor(done
                ? (habitKind >= 0 ? UiPalette.categoryInk(habitKind) : UiPalette.ACCENT)
                : Color.TRANSPARENT);
        if (!done) cbShape.setStroke(dp(2), lockedOut ? UiPalette.DISABLED
                : (habitKind >= 0 ? UiPalette.categoryInk(habitKind) : UiPalette.DISABLED));
        TextView cb = text(done ? "✓" : "", 12, done ? Color.WHITE
                : (habitKind >= 0 ? UiPalette.categoryInk(habitKind) : UiPalette.DISABLED), true);
        cb.setGravity(Gravity.CENTER);
        cb.setBackground(cbShape);
        cb.setContentDescription(lockedOut ? "待解锁，点开锁挑选"
                : (countType ? "打卡一次，当前 " + count + "/" + habit.effectiveTarget()
                : (done ? "取消已完成" : "标记已完成")));
        LinearLayout.LayoutParams cbParams = new LinearLayout.LayoutParams(dp(24), dp(24));
        row.addView(cb, cbParams);
        cb.setOnClickListener(v -> {
            if (lockedOut) {
                onHabitLockClick(habit);
                return;
            }
            if (countType) {
                boolean wasDone = done;
                Habits.checkIn(this, habit.id, dayStart, 1);
                AnimKit.pop(cb, 1.25f);
                if (!wasDone && Habits.isCompletedToday(this, habit.id, dayStart)) {
                    showHabitCompletionBar(habit, dayStart);
                    cb.postDelayed(this::reload, 240);
                } else {
                    reload();
                }
                return;
            }
            boolean willDone = !done;
            if (willDone) AnimKit.pop(cb, 1.35f);
            Habits.toggleCompletion(this, habit.id, dayStart, willDone);
            if (willDone) {
                showHabitCompletionBar(habit, dayStart);
                cb.postDelayed(this::reload, 240);
            } else {
                showHabitRestoreBar(habit, dayStart);
                reload();
            }
        });
        cb.setOnLongClickListener(v -> {
            showHabitActions(habit, dayStart, done);
            return true;
        });

        // 标题
        TextView title = text(habit.title, 15,
                done || lockedOut ? UiPalette.MUTED : UiPalette.INK, false);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        if (done) title.setPaintFlags(title.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1f);
        titleParams.leftMargin = dp(12);
        row.addView(title, titleParams);
        title.setOnClickListener(v -> openHabitSubtasks(habit));
        title.setOnLongClickListener(v -> {
            showHabitActions(habit, dayStart, done);
            return true;
        });
        if (!done && TaskProgress.isInProgress(this, Habits.parentId(habit.id), dayStart)) {
            addInProgressBadge(row);
        }

        // 次数型：显示「已打卡 / 目标次数」，可手动撤回一次
        if (countType) {
            if (count > 0) {
                TextView minus = text("−", 15, UiPalette.MUTED, true);
                minus.setGravity(Gravity.CENTER);
                minus.setPadding(dp(6), dp(2), dp(6), dp(2));
                minus.setContentDescription("撤销一次打卡");
                minus.setOnClickListener(v -> {
                    Habits.checkIn(this, habit.id, dayStart, -1);
                    reload();
                });
                LinearLayout.LayoutParams minusParams = new LinearLayout.LayoutParams(-2, -2);
                minusParams.leftMargin = dp(4);
                row.addView(minus, minusParams);
            }
            TextView progress = text(count + "/" + habit.effectiveTarget(), 12,
                    done ? UiPalette.ACCENT : UiPalette.MUTED, true);
            progress.setGravity(Gravity.CENTER);
            progress.setPadding(dp(6), dp(3), dp(6), dp(3));
            progress.setBackground(FormKit.round(this, UiPalette.PALE, 8));
            LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(-2, -2);
            progressParams.leftMargin = dp(4);
            row.addView(progress, progressParams);
        }

        // 周频率点阵：每天都做的习惯不显示，省得每行拖一串字母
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
            dotsRow.setOnClickListener(v -> openHabitEditor(habit));
            row.addView(dotsRow);
        }

        // 游戏模式开着时，微习惯右边直接露出坚持天数，给一点正反馈
        if (GameSettings.isEnabled(this)) {
            String habitKey = GameProgress.makeHabitKey("habit", habit.id);
            int streak = GameProgress.getStreak(this, habitKey);
            if (streak > 0) {
                TextView badge = text("连续 " + streak + " 天", 10, UiPalette.WARN, true);
                badge.setGravity(Gravity.CENTER);
                badge.setPadding(dp(8), dp(3), dp(8), dp(3));
                badge.setBackground(FormKit.round(this, UiPalette.WARN_SOFT, 10));
                LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, -2);
                badgeParams.leftMargin = dp(6);
                row.addView(badge, badgeParams);
            }
        }

        // 行尾小锁：控制「待解锁 / 开放」，并把锁里的习惯挑进今日待完成
        View lockIcon = buildHabitLockIcon(habit);
        lockIcon.setOnClickListener(v -> onHabitLockClick(habit));
        LinearLayout.LayoutParams lockParams = new LinearLayout.LayoutParams(dp(30), dp(30));
        row.addView(lockIcon, lockParams);

        // 行尾「⋯」：和其他分类头一样，点开就能改颜色 / 编辑 / 删除
        TextView more = text("⋯", 18, UiPalette.MUTED, true);
        more.setGravity(Gravity.CENTER);
        more.setPadding(dp(8), 0, dp(2), 0);
        more.setContentDescription("微习惯菜单：单独提醒、颜色、编辑、删除");
        more.setOnClickListener(v -> showHabitMenu(habit));
        LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(-2, dp(30));
        moreParams.leftMargin = dp(4);
        row.addView(more, moreParams);

        // 和普通任务一致：点一下进子任务
        final int habitParentId = Habits.parentId(habit.id);
        final List<ReminderSettings.Rule> habitSubs = Subtasks.of(this, habitParentId);
        row.setOnClickListener(v -> openHabitSubtasks(habit));
        // 长按编辑名字 / 频率
        row.setOnLongClickListener(v -> {
            showHabitActions(habit, dayStart, done);
            return true;
        });

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.addView(row);
        if (!habitSubs.isEmpty()) {
            int bandKind = habitKind >= 0 ? habitKind : -1;
            wrapper.addView(buildSubtaskFlow(habitParentId, habitSubs, dayStart, bandKind));
        }
        return wrapper;
    }

    /** 行尾小锁：待解锁=闭合，今日已开放=开锁，普通=浅色空心（点一下锁进待解锁）。 */
    private View buildHabitLockIcon(Habits.Habit habit) {
        final boolean unlockedToday = habit.locked && Habits.isUnlockedToday(this, habit.id);
        final boolean locked = habit.locked && !unlockedToday;
        final int color = locked ? UiPalette.WARN
                : (unlockedToday ? UiPalette.ACCENT : UiPalette.DISABLED);
        android.view.View icon = new android.view.View(this) {
            @Override protected void onDraw(Canvas canvas) {
                float w = getWidth();
                float h = getHeight();
                if (w <= 0 || h <= 0) return;
                float cx = w / 2f;
                float bodyW = w * 0.50f;
                float bodyH = h * 0.38f;
                float top = h * 0.48f;
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setColor(color);
                paint.setStyle(locked || unlockedToday ? Paint.Style.FILL : Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.5f));
                float left = cx - bodyW / 2f;
                float r = dp(2);
                canvas.drawRoundRect(left, top, left + bodyW, top + bodyH, r, r, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(locked || unlockedToday ? Color.WHITE : color);
                canvas.drawCircle(cx, top + bodyH * 0.5f, Math.max(1f, dp(1.4f)), paint);
                Paint shackle = new Paint(Paint.ANTI_ALIAS_FLAG);
                shackle.setColor(color);
                shackle.setStyle(Paint.Style.STROKE);
                shackle.setStrokeWidth(dp(1.7f));
                float arcLeft = cx - bodyW * 0.30f;
                float arcRight = cx + bodyW * (unlockedToday ? 0.14f : 0.30f);
                float arcTop = h * 0.20f + (unlockedToday ? -h * 0.06f : 0f);
                canvas.drawArc(arcLeft, arcTop, arcRight, top + h * 0.12f,
                        unlockedToday ? 190f : 180f, unlockedToday ? 150f : 180f,
                        false, shackle);
            }
        };
        icon.setContentDescription(locked ? "待解锁" : (unlockedToday ? "今日已开放" : "锁起来"));
        return icon;
    }

    /** 点小锁：未锁定的放进待解锁；已锁定的打开锁挑选弹窗。 */
    private void onHabitLockClick(Habits.Habit habit) {
        if (!habit.locked) {
            FormKit.showStyled(this, new AlertDialog.Builder(this)
                    .setTitle("放进待解锁？")
                    .setMessage("「" + habit.title + "」会从首页隐藏；完成今天全部必做微习惯后，"
                            + "才能从锁里挑一个出来放到今日待完成。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("锁起来", (d, w) -> {
                        Habits.setLocked(this, habit.id, true);
                        reload();
                    }).create());
            return;
        }
        showHabitUnlockPicker(habit);
    }

    /** 从锁里挑一个微习惯，当日开放到首页与今日待完成；次日自动回到锁里。 */
    private void showHabitUnlockPicker(Habits.Habit clicked) {
        if (Habits.isUnlockedToday(this, clicked.id)) {
            FormKit.showStyled(this, new AlertDialog.Builder(this)
                    .setTitle("「" + clicked.title + "」今日已开放")
                    .setMessage("要取消今天的解锁、重新放回锁里吗？")
                    .setNegativeButton("保留", null)
                    .setPositiveButton("放回锁里", (d, w) -> {
                        Habits.relockToday(this, clicked.id);
                        reload();
                    }).create());
            return;
        }
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        if (!Habits.allRequiredDoneToday(this, dayStart)) {
            Toast.makeText(this, "先完成今天的必做微习惯，才能从锁里挑一个", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Habits.unlockedCountToday(this) >= Habits.MAX_UNLOCKS_PER_DAY) {
            Toast.makeText(this, "今天已经从锁里挑过一次，明天再来", Toast.LENGTH_SHORT).show();
            return;
        }
        List<Habits.Habit> locked = Habits.lockedHabits(this);
        if (locked.isEmpty()) return;
        String[] labels = new String[locked.size()];
        for (int i = 0; i < locked.size(); i++) {
            labels[i] = locked.get(i).title
                    + (Habits.isUnlockedToday(this, locked.get(i).id) ? " · 今日已开放" : "");
        }
        FormKit.options(this, "从锁里挑一个", labels, -1, which -> {
            Habits.Habit picked = locked.get(which);
            if (Habits.isUnlockedToday(this, picked.id)) {
                Habits.relockToday(this, picked.id);
            } else if (Habits.unlockForToday(this, picked.id)) {
                Toast.makeText(this, "「" + picked.title + "」已加入今日待完成",
                        Toast.LENGTH_SHORT).show();
            }
            reload();
        });
    }

    /** 微习惯这一栏的长按菜单：新建习惯 / 统一换颜色（和其他分类一致）。 */
    private void showHabitSectionMenu() {
        FormKit.options(this, "微习惯", new String[]{"新建习惯", "换颜色"}, -1, which -> {
            if (which == 0) {
                addHabit();
            } else {
                pickHabitSectionColor();
            }
        });
    }

    /** 给所有微习惯统一换一个颜色（单个的在行尾「⋯」里改）。 */
    private void pickHabitSectionColor() {
        final List<Habits.Habit> all = Habits.all(this);
        if (all.isEmpty()) {
            Toast.makeText(this, "还没有微习惯", Toast.LENGTH_SHORT).show();
            return;
        }
        int current = all.get(0).color;
        AlertDialog picker = ItemColorPicker.build(this, current, kind -> {
            for (Habits.Habit habit : all) {
                habit.color = kind;
                Habits.update(this, habit);
            }
            reload();
            Toast.makeText(this, "微习惯颜色已更新", Toast.LENGTH_SHORT).show();
        });
        picker.show();
    }

    /** 微习惯长按菜单：单独提醒 / 改颜色 / 编辑 / 删除。 */
    private void chooseTaskTimer(int id, String title, int color) {
        RecordsActivity.chooseTimerMode(this, title, id, color, minutes -> {
            if (minutes > 0) {
                startActivity(new Intent(this, RecordsActivity.class));
            } else {
                reload();
            }
        });
    }

    private void addInProgressBadge(LinearLayout row) {
        TextView doing = text("进行中", 10, Color.WHITE, true);
        doing.setGravity(Gravity.CENTER);
        doing.setPadding(dp(7), dp(2), dp(7), dp(2));
        doing.setBackground(FormKit.round(this, UiPalette.ACCENT, 8));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.leftMargin = dp(6);
        row.addView(doing, params);
    }

    private void showHabitActions(Habits.Habit habit, long dayStart, boolean done) {
        if (habit.locked && !Habits.isUnlockedToday(this, habit.id)) {
            FormKit.options(this, habit.title, new String[]{"从锁里挑一个", "删除微习惯"}, 1, which -> {
                if (which == 0) onHabitLockClick(habit);
                else confirmDeleteHabit(habit);
            });
            return;
        }
        int parentId = Habits.parentId(habit.id);
        boolean doing = TaskProgress.isInProgress(this, parentId, dayStart);
        FormKit.options(this, habit.title, new String[]{"▶ 计时",
                doing ? "取消进行中" : "标记进行中",
                done ? "取消已完成" : "标记已完成", "删除微习惯"}, 3, which -> {
            switch (which) {
                case 0:
                    chooseTaskTimer(parentId, habit.title, habit.color);
                    break;
                case 1:
                    if (done && !doing) Habits.toggleCompletion(this, habit.id, dayStart, false);
                    TaskProgress.set(this, parentId, dayStart, !doing);
                    reload();
                    break;
                case 2:
                    Habits.toggleCompletion(this, habit.id, dayStart, !done);
                    if (done) showHabitRestoreBar(habit, dayStart);
                    else showHabitCompletionBar(habit, dayStart);
                    reload();
                    break;
                case 3: confirmDeleteHabit(habit); break;
            }
        });
    }

    private void confirmDeleteHabit(Habits.Habit habit) {
        FormKit.showStyled(this, new AlertDialog.Builder(this)
                .setTitle("删除微习惯？").setMessage(habit.title)
                .setNegativeButton("留着", null)
                .setPositiveButton("删除", (d, w) -> {
                    TaskProgress.clear(this, Habits.parentId(habit.id),
                            ReminderRecord.dayStart(System.currentTimeMillis()));
                    Habits.delete(this, habit.id);
                    reload();
                }).create());
    }

    private void showHabitMenu(final Habits.Habit habit) {
        String remindLabel = SingleReminder.habitEnabled(this, habit.id)
                ? "单独提醒 · 已开" : "单独提醒";
        FormKit.options(this, habit.title, new String[]{remindLabel, "颜色", "编辑", "删除"}, 3, which -> {
            if (which == 0) {
                SingleReminderDialog.showHabit(this, habit, this::reload);
            } else if (which == 1) {
                AlertDialog picker = ItemColorPicker.build(this, habit.color, kind -> {
                    habit.color = kind;
                    Habits.update(this, habit);
                    reload();
                });
                picker.show();
            } else if (which == 2) {
                openHabitEditor(habit);
            } else {
                confirmDeleteHabit(habit);
            }
        });
    }

    private void openHabitEditor(Habits.Habit habit) {
        // 和事项/任务共用同一套编辑界面（名称、图标、颜色、特效、频率）
        startActivity(new Intent(this, ItemsActivity.class)
                .putExtra("habit_id", habit.id)
                .putExtra("dialog_mode", true)
                .putExtra("finish_after_edit", true));
    }

    private void openHabitSubtasks(Habits.Habit habit) {
        startActivity(new Intent(this, SubtaskActivity.class)
                .putExtra(SubtaskActivity.EXTRA_PARENT_ID, Habits.parentId(habit.id))
                .putExtra(SubtaskActivity.EXTRA_PARENT_TITLE, habit.title));
    }

    private static final int REQUEST_EDIT_HABIT = 5001;

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_EDIT_HABIT && resultCode == RESULT_OK) {
            reload();
        }
    }

    // ------------------------------------------------------------ 分类

    private View buildCategoryHeader(final TaskCategories.Category cat, int totalCount) {
        View header = TaskRowKit.sectionHeader(this, cat.name, String.valueOf(totalCount),
                cat.expanded ? "⌃" : "⌄", null, cat.colorKind(),
                "＋", v -> quickAdd(cat.id));
        header.setOnClickListener(v -> {
            TaskCategories.toggleExpanded(this, cat.id);
            reload();
        });
        // 长按分类头：改名 / 删除
        header.setOnLongClickListener(v -> {
            CategoryPicker.categoryMenu(this, cat, this::reload);
            return true;
        });
        return header;
    }

    /** 不在当前选中日期的任务（未来、过期、其它星期）收在这里，默认收起。 */
    private View buildFutureSection(List<ReminderSettings.Rule> future) {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);

        View header = buildSectionHeader("其他日期", String.valueOf(future.size()),
                futureExpanded ? "⌃" : "⌄", null);
        header.setOnClickListener(v -> {
            futureExpanded = !futureExpanded;
            reload();
        });
        section.addView(header);

        if (futureExpanded) {
            LinearLayout card = groupCard();
            for (int i = 0; i < future.size(); i++) {
                if (i > 0) addDivider(card);
                card.addView(buildFutureRow(future.get(i)));
            }
            section.addView(card);
        }
        return section;
    }

    private View buildFutureRow(ReminderSettings.Rule task) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));

        TextView title = text(task.title.isEmpty() ? "未命名任务" : task.title, 15, UiPalette.INK, false);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        String dateText;
        if (task.isOnceSchedule()) {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.setTimeInMillis(task.onceAt);
            dateText = String.format(Locale.getDefault(), "%d月%d日",
                    cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH));
        } else if (task.isWeeklySchedule()) {
            dateText = "每周";
        } else {
            dateText = "每天";
        }
        row.addView(text(dateText, 12, UiPalette.MUTED, false));

        row.setOnClickListener(v -> openSubtasks(task));
        row.setOnLongClickListener(v -> {
            showTaskMenu(task);
            return true;
        });
        return row;
    }

    /** 已完成：一条细线下方的折叠区，默认收起。 */
    private View buildCompletedSection(List<ReminderSettings.Rule> finished, long dayStart) {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);

        View header = buildSectionHeader("已完成", String.valueOf(finished.size()),
                completedExpanded ? "⌃" : "⌄", null);
        header.setOnClickListener(v -> {
            completedExpanded = !completedExpanded;
            reload();
        });
        section.addView(header);

        if (completedExpanded) {
            LinearLayout card = groupCard();
            for (int i = 0; i < finished.size(); i++) {
                card.addView(buildRow(finished.get(i), dayStart, null,
                        i < finished.size() - 1, -1));
            }
            section.addView(card);
        }
        return section;
    }

    // 总览提醒的开关与设置都收进右上角 ⋯，页面上不再占一张卡
    private ReminderSettings.Rule overviewRule() {
        for (ReminderSettings.Rule rule : ReminderSettings.scheduledRules(this)) {
            if (rule.isTaskAllModule()) return rule;
        }
        return null;
    }

    private void setOverviewEnabled(boolean enabled) {
        ReminderSettings.Rule existing = overviewRule();
        ReminderSettings.Rule rule;
        if (existing == null) {
            if (!enabled) return;
            rule = ReminderSettings.Rule.withIntervalSeconds(ReminderSettings.nextRuleId(this),
                    "任务总览", 9 * 60, 21 * 60, 30 * 60, 9999, true, true)
                    .withModule(ReminderSettings.MODULE_TASK_ALL);
        } else {
            rule = existing.withEnabled(enabled);
        }
        ReminderSettings.upsertRule(this, rule);
        reload();
    }

    private void showOverviewEditor() {
        ReminderSettings.Rule existing = overviewRule();
        final int[] window = {existing == null ? 9 * 60 : existing.start,
                existing == null ? 21 * 60 : existing.end};
        final int[] minutes = {existing == null ? 30 : Math.max(1, existing.intervalSeconds / 60)};

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(10), dp(18), dp(4));

        form.addView(FormKit.editorLabel(this, "提醒方式", true));
        final String[] chosenMode = {TaskReminderMode.get(this)};
        LinearLayout modeRow = FormKit.segmentGroup(this);
        String[] modeLabels = {"锁屏任务卡", "通知提醒"};
        String[] modeValues = {TaskReminderMode.LOCK_CARD, TaskReminderMode.NOTIFICATION};
        final TextView[] modeChips = new TextView[2];
        for (int i = 0; i < 2; i++) {
            final String value = modeValues[i];
            TextView chip = FormKit.segmentOption(this, modeLabels[i], value.equals(chosenMode[0]));
            chip.setOnClickListener(v -> {
                chosenMode[0] = value;
                for (int j = 0; j < 2; j++) {
                    FormKit.setSegmentSelected(modeChips[j], modeValues[j].equals(chosenMode[0]));
                }
            });
            modeChips[i] = chip;
            modeRow.addView(chip, new LinearLayout.LayoutParams(0, dp(40), 1f));
        }
        form.addView(modeRow);

        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout startField = FormKit.timeField(this, "开始", clockText(window[0]));
        final LinearLayout endField = FormKit.timeField(this, "结束", clockText(window[1]));
        LinearLayout.LayoutParams startParams = new LinearLayout.LayoutParams(0, -2, 1f);
        startParams.rightMargin = dp(6);
        timeRow.addView(startField, startParams);
        LinearLayout.LayoutParams endParams = new LinearLayout.LayoutParams(0, -2, 1f);
        endParams.leftMargin = dp(6);
        timeRow.addView(endField, endParams);
        form.addView(timeRow);

        startField.setOnClickListener(v -> pickMinutes(window[0], picked -> {
            window[0] = picked;
            FormKit.updateTimeField(startField, clockText(window[0]));
        }));
        endField.setOnClickListener(v -> pickMinutes(window[1], picked -> {
            window[1] = picked;
            FormKit.updateTimeField(endField, clockText(window[1]));
        }));

        form.addView(FormKit.editorLabel(this, "隔多久弹一次", true));
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        form.addView(chips);
        final int[] presets = {15, 30, 45, 60};
        final List<TextView> chipViews = new ArrayList<>();
        final Runnable refreshChips = () -> {
            for (int i = 0; i < chipViews.size(); i++) {
                boolean selected = minutes[0] == presets[i];
                TextView chip = chipViews.get(i);
                chip.setTextColor(selected ? Color.WHITE : UiPalette.INK);
                chip.setBackground(FormKit.round(this, selected ? UiPalette.ACCENT : UiPalette.PALE, 10));
            }
        };
        for (int preset : presets) {
            TextView chip = text(preset + " 分", 13, UiPalette.INK, false);
            chip.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(0, dp(40), 1f);
            chipParams.rightMargin = dp(6);
            chips.addView(chip, chipParams);
            chipViews.add(chip);
            chip.setOnClickListener(v -> {
                minutes[0] = preset;
                refreshChips.run();
            });
        }
        refreshChips.run();

        final EditText custom = FormKit.input(this, InputType.TYPE_CLASS_NUMBER);
        custom.setHint("自定义分钟数");
        custom.setText(String.valueOf(minutes[0]));
        custom.setSelection(custom.getText().length());
        LinearLayout.LayoutParams customParams = new LinearLayout.LayoutParams(-1, -2);
        customParams.topMargin = dp(10);
        form.addView(custom, customParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("总览提醒")
                .setView(form)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int picked = minutes[0];
            String typed = custom.getText().toString().trim();
            if (!typed.isEmpty()) {
                try {
                    picked = Math.max(1, Math.min(720, Integer.parseInt(typed)));
                } catch (NumberFormatException ignored) { }
            }
            int start = window[0];
            int end = window[1];
            if (end == start) end = (start + 60) % (24 * 60);
            int id = existing == null ? ReminderSettings.nextRuleId(this) : existing.id;
            ReminderSettings.Rule rule = ReminderSettings.Rule.withIntervalSeconds(id, "任务总览",
                    start, end, Math.max(60, picked * 60), 9999, true, true)
                    .withModule(ReminderSettings.MODULE_TASK_ALL);
            ReminderSettings.upsertRule(this, rule);
            TaskReminderMode.apply(this, chosenMode[0]);
            dialog.dismiss();
            reload();
            Toast.makeText(this, "已保存 " + clockText(start) + "-" + clockText(end)
                    + " · 每 " + picked + " 分钟", Toast.LENGTH_SHORT).show();
            warnIfCannotPop();
        }));
        FormKit.showStyled(this, dialog);
    }

    private void warnIfCannotPop() {
        if (TaskReminderMode.isNotification(this)) return;
        if (android.os.Build.VERSION.SDK_INT < 23
                || android.provider.Settings.canDrawOverlays(this)) return;
        new AlertDialog.Builder(this)
                .setTitle("还差一个权限")
                .setMessage("总览页到点要直接弹到屏幕上，需要允许「显示在其他应用上层」。")
                .setNegativeButton("稍后", null)
                .setPositiveButton("去开启", (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (Exception error) {
                        Toast.makeText(this, "无法打开悬浮窗设置", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private interface OnMinutePicked { void onPicked(int minuteOfDay); }

    private void pickMinutes(int current, final OnMinutePicked onPicked) {
        new android.app.TimePickerDialog(this, (view, hour, minute) -> onPicked.onPicked(hour * 60 + minute),
                current / 60, current % 60, true).show();
    }

    private String clockText(int minuteOfDay) {
        return String.format(Locale.getDefault(), "%02d:%02d", (minuteOfDay / 60) % 24, minuteOfDay % 60);
    }

    private String overviewIntervalText(ReminderSettings.Rule rule) {
        int minutes = Math.max(1, rule.intervalSeconds / 60);
        if (minutes < 60) return minutes + " 分钟";
        int hours = minutes / 60;
        int rest = minutes % 60;
        return rest == 0 ? hours + " 小时" : hours + " 小时 " + rest + " 分钟";
    }

    /** 拖动排序需要知道同组任务的先后，所以把可见顺序的 id 一并传进来。 */
    private List<Integer> categoryIds(List<ReminderSettings.Rule> list) {
        List<Integer> ids = new ArrayList<>();
        if (list == null) return ids;
        for (ReminderSettings.Rule rule : list) ids.add(rule.id);
        return ids;
    }

    /** 多选态下只更新单个勾选框外观，不触发整页重绘。 */
    private void applySelectionBox(TextView box, boolean selected, int colorKind) {
        if (colorKind >= 0) {
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(selected ? UiPalette.categoryInk(colorKind) : Color.TRANSPARENT);
            circle.setStroke(dp(2), UiPalette.categoryInk(colorKind));
            box.setBackground(circle);
            box.setText(selected ? "✓" : "");
            box.setTextColor(selected ? Color.WHITE : UiPalette.categoryInk(colorKind));
        } else {
            TaskRowKit.applyCircleCheck(this, box, selected);
        }
        box.setContentDescription(selected ? "取消选择" : "选择任务");
    }

    private View buildRow(ReminderSettings.Rule task, long dayStart, final List<Integer> dragScope,
                          boolean showDivider, int colorKind) {
        boolean done = ReminderRecord.completedOn(this, module, task.title, dayStart);
        List<ReminderSettings.Rule> subtasks = Subtasks.of(this, task.id);
        boolean allSubDone = subtasks.isEmpty() ? false : Subtasks.allCompleted(this, task.id, dayStart);

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);

        // 主任务行：统一外观（TaskRowKit 跟白板、「现在」页共用）
        LinearLayout row = TaskRowKit.mainRow(this);
        TextView box = TaskRowKit.circleCheck(this,
                selectMode ? selectedIds.contains(task.id) : done, null);
        box.setOnClickListener(v -> {
            if (selectMode) {
                toggleSelected(task.id);
                return;
            }
            boolean willDone = !done;
            if (willDone) {
                // 先显示打勾并弹一下，再刷新列表，让用户看到打钩
                TaskRowKit.applyCircleCheck(this, box, true);
                AnimKit.pop(box, 1.35f);
                SoundKit.tick(this);
                toggleDone(task, done, dayStart, allSubDone, true);
            } else {
                toggleDone(task, done, dayStart, allSubDone, false);
            }
        });
        row.addView(box, TaskRowKit.checkParams(this));

        // 选了颜色的任务：勾选框和整行底色都换成那个颜色
        int taskColorKind = task.color >= 0 ? UiPalette.colorKind(task.color, task.title) : -1;
        if (taskColorKind >= 0) {
            boolean ticked = selectMode ? selectedIds.contains(task.id) : done;
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            // 描边用深色类目色，填色也用深色，别跟卡片底色撞成一片
            circle.setColor(ticked ? UiPalette.categoryInk(taskColorKind) : Color.TRANSPARENT);
            circle.setStroke(dp(2), UiPalette.categoryInk(taskColorKind));
            box.setBackground(circle);
            box.setText(ticked ? "✓" : "");
            box.setTextColor(ticked ? Color.WHITE : UiPalette.categoryInk(taskColorKind));

            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setCornerRadius(dp(12));
            rowBg.setColor(mixWithSurface(UiPalette.categoryFill(taskColorKind), 0.16f));
            row.setBackground(rowBg);
        }

        final TextView title = TaskRowKit.title(this,
                task.title.isEmpty() ? "未命名任务" : task.title, done);
        row.addView(title, TaskRowKit.titleParams(this));

        // 进行中：任务名后面跟一个小标记
        if (TaskProgress.isInProgress(this, task.id, dayStart)) addInProgressBadge(row);

        // 过了原来那天还没做、顺延到今天的任务，给个小标记
        if (isCarriedOver(task, dayStart)) {
            TextView carry = text("顺延", 10, UiPalette.WARN, true);
            carry.setGravity(Gravity.CENTER);
            carry.setPadding(dp(7), dp(2), dp(7), dp(2));
            carry.setBackground(FormKit.round(this, UiPalette.WARN_SOFT, 8));
            LinearLayout.LayoutParams carryParams = new LinearLayout.LayoutParams(-2, -2);
            carryParams.leftMargin = dp(8);
            row.addView(carry, carryParams);
        }

        if (!subtasks.isEmpty()) {
            TextView chevron = text("›", 18, UiPalette.DISABLED, true);
            LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(-2, -2);
            chevronParams.leftMargin = dp(8);
            row.addView(chevron, chevronParams);
        }

        // 行尾「⋯」：改名字 / 分类 / 颜色 / 提醒开关 / 删除 都收在这里
        TextView more = text("⋯", 18, UiPalette.MUTED, true);
        more.setGravity(Gravity.CENTER);
        more.setPadding(dp(10), dp(4), dp(4), dp(4));
        more.setContentDescription("任务选项");
        more.setOnClickListener(v -> showTaskMenu(task));
        row.addView(more);

        wrapper.addView(row);

        // 子任务流程视图（横向）
        if (!subtasks.isEmpty()) {
            int subtaskKind = task.color >= 0
                ? UiPalette.colorKind(task.color, task.title) : colorKind;
        wrapper.addView(buildSubtaskFlow(task.id, subtasks, dayStart, subtaskKind));
        }

        // 行间细线放在行内，排序换位时不用管分隔线
        if (showDivider) {
            View line = new View(this);
            line.setBackgroundColor(UiPalette.hairline());
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, dp(1));
            lineParams.leftMargin = dp(50);
            wrapper.addView(line, lineParams);
        }

        if (selectMode) {
            final int boxColorKind = taskColorKind;
            applySelectionBox(box, selectedIds.contains(task.id), boxColorKind);
            selectionRowUpdaters.put(task.id, () ->
                    applySelectionBox(box, selectedIds.contains(task.id), boxColorKind));
            final View.OnClickListener tapRow = v -> toggleSelected(task.id);
            wrapper.setOnClickListener(tapRow);
            // 标题被长按监听变成了可点击 View，会吃掉事件，必须自己也挂单击
            title.setOnClickListener(tapRow);
            wrapper.setOnLongClickListener(v -> {
                toggleSelected(task.id);
                return true;
            });
        } else {
            // 已完成和未完成都一样：点任务本身只看子任务，撤回完成只能点左边的勾。
            final View.OnClickListener tapRow = v -> openSubtasks(task);
            wrapper.setOnClickListener(tapRow);
            // 标题设过长按监听后会变成可点击 View，单击事件不再冒泡到 wrapper，
            // 导致点任务名没反应（只有点空白处才进子任务页）。这里补上同一个单击逻辑。
            title.setOnClickListener(tapRow);
            // 长按出操作面板：上移 / 下移 / 进行中 / 已完成 / 删除
            final View.OnLongClickListener rowMenu = v -> {
                showRowMenu(task, dragScope, dayStart, done);
                return true;
            };
            wrapper.setOnLongClickListener(rowMenu);
            box.setOnLongClickListener(rowMenu);
            title.setOnLongClickListener(rowMenu);
            more.setOnLongClickListener(rowMenu);
        }
        return wrapper;
    }

    /** 递归给主行内的子 View 挂上同一套触摸监听；可滚动容器和按钮跳过。 */
    private void attachDragToChildren(View view, View.OnTouchListener listener) {
        if (!(view instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup group = (android.view.ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.isClickable() || child.isLongClickable()) continue;
            // 横向/竖向滚动容器自己处理滑动，不能接管，否则拖不动
            if (child instanceof android.widget.HorizontalScrollView) continue;
            if (child instanceof android.widget.ScrollView) continue;
            child.setOnTouchListener(listener);
            attachDragToChildren(child, listener);
        }
    }

    /** 把颜色混一点到卡片底色里，作为整行底色（深色主题也能看）。 */
    private int mixWithSurface(int color, float ratio) {
        int surface = UiPalette.SURFACE;
        int r = (int) (Color.red(color) * ratio + Color.red(surface) * (1 - ratio));
        int g = (int) (Color.green(color) * ratio + Color.green(surface) * (1 - ratio));
        int b = (int) (Color.blue(color) * ratio + Color.blue(surface) * (1 - ratio));
        return Color.rgb(r, g, b);
    }

    /** 横向流程式子任务：☐ 步骤 1 → ☐ 步骤 2 → ☐ 步骤 3（可横向滚动） */
    private View buildSubtaskFlow(final int parentId, List<ReminderSettings.Rule> subtasks,
                                  long dayStart, int colorKind) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(false);
        scroll.setPadding(dp(10), dp(2), dp(6), dp(3));
        scroll.setMinimumHeight(dp(36));

        LinearLayout flow = new LinearLayout(this);
        flow.setOrientation(LinearLayout.HORIZONTAL);
        flow.setGravity(Gravity.CENTER_VERTICAL);

        final int[] dragStartStep = {-1};
        final float[] dragStartX = {0};
        final List<View> boxes = new ArrayList<>();
        final List<Boolean> dones = new ArrayList<>();

        for (int i = 0; i < subtasks.size(); i++) {
            ReminderSettings.Rule sub = subtasks.get(i);
            boolean subDone = Subtasks.doneToday(this, parentId, sub.title, dayStart);

            // 子任务：不画底色，只靠缩进 + 左侧引导线表明层级
            LinearLayout subBox = new LinearLayout(this);
            subBox.setOrientation(LinearLayout.HORIZONTAL);
            subBox.setGravity(Gravity.CENTER_VERTICAL);
            subBox.setMinimumHeight(dp(32));
            subBox.setPadding(dp(2), dp(2), dp(6), dp(2));

            // 子任务勾选框：描边用深色类目色，在淡底带上才看得见
            GradientDrawable cbShape = new GradientDrawable();
            cbShape.setCornerRadius(dp(3));
            // -2 = 微习惯（紫），-1/不区分 = 主题绿；不要统一用紫
            int subInk = colorKind >= 0 ? UiPalette.categoryInk(colorKind) : UiPalette.ACCENT;
            cbShape.setColor(subDone ? subInk : Color.TRANSPARENT);
            cbShape.setStroke(dp(1), subDone ? Color.TRANSPARENT : subInk);
            TextView cb = text(subDone ? "✓" : "", 9, subDone ? Color.WHITE : subInk, true);
            cb.setGravity(Gravity.CENTER);
            cb.setBackground(cbShape);
            LinearLayout.LayoutParams cbParams = new LinearLayout.LayoutParams(dp(15), dp(15));
            subBox.addView(cb, cbParams);
            cb.setOnClickListener(v -> toggleSubtask(parentId, sub, !subDone, dayStart));

            TextView subTitle = text(sub.title, 13, subDone ? UiPalette.MUTED : UiPalette.INK, false);
            if (subDone) subTitle.setPaintFlags(subTitle.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-2, -2);
            subParams.leftMargin = dp(7);
            subBox.addView(subTitle, subParams);

            subBox.setOnClickListener(v -> toggleSubtask(parentId, sub, !subDone, dayStart));
            
            // 长按拖动排序
            subBox.setOnLongClickListener(v -> {
                dragStartStep[0] = sub.step;
                dragStartX[0] = 0;
                Toast.makeText(TaskActivity.this, "拖动调整顺序", Toast.LENGTH_SHORT).show();
                return false;
            });
            
            subBox.setOnTouchListener((v, event) -> {
                if (dragStartStep[0] >= 0) {
                    if (event.getAction() == android.view.MotionEvent.ACTION_MOVE) {
                        dragStartX[0] += event.getX();
                    } else if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                        if (dragStartX[0] > dp(80) && sub.step > 0) {
                            // 向右拖，和前一个交换
                            Subtasks.swapStep(TaskActivity.this, parentId, sub.step, sub.step - 1);
                        } else if (dragStartX[0] < -dp(80) && sub.step < subtasks.size() - 1) {
                            // 向左拖，和后一个交换
                            Subtasks.swapStep(TaskActivity.this, parentId, sub.step, sub.step + 1);
                        }
                        dragStartStep[0] = -1;
                        dragStartX[0] = 0;
                        reload();
                    }
                    return true;
                }
                return false;
            });

            LinearLayout.LayoutParams flowParams = new LinearLayout.LayoutParams(-2, -2);
            flow.addView(subBox, flowParams);
            boxes.add(subBox);
            dones.add(subDone);

            // 箭头 →
            if (i < subtasks.size() - 1) {
                TextView arrow = text("→", 11, UiPalette.DISABLED, false);
                LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(-2, -2);
                arrowParams.leftMargin = dp(7);
                arrowParams.rightMargin = dp(7);
                flow.addView(arrow, arrowParams);
            }
        }
        scroll.addView(flow, new HorizontalScrollView.LayoutParams(-2, -2));
        
        // 滚动变化时保存位置
        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            subtaskScrollPositions.put(parentId, scrollX);
        });
        
        // 布局完成后：用户拖过就回到他拖的位置，没拖过才定位到第一个未完成
        scroll.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                if (flow.getWidth() == 0 || scroll.getWidth() == 0) return; // 还没测量，等下一轮
                int saved = subtaskScrollPositions.get(parentId, -1);
                int x;
                if (saved >= 0) {
                    x = saved;
                } else {
                    int targetLeft = -1;
                    for (int i = 0; i < boxes.size(); i++) {
                        if (!dones.get(i)) {
                            targetLeft = boxes.get(i).getLeft();
                            break;
                        }
                    }
                    if (targetLeft < 0) {
                        scroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                        return;
                    }
                    x = Math.max(0, targetLeft - scroll.getPaddingLeft());
                }
                scroll.scrollTo(x, 0);
                subtaskScrollPositions.put(parentId, x);
                scroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
            }
        });
        
        // 子任务区域：用一条淡主题色底带代替竖线，层级更软，同时也把他们主任务分开
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable band = new GradientDrawable();
        band.setCornerRadius(dp(12));
        if (colorKind >= 0) {
            // 比卡片只深一点点，同色相，不要整条带子跳两阶
            band.setColor(UiPalette.categoryBand(colorKind));
        } else if (colorKind == -2) {
            // 兼容旧标记：微习惯使用普通任务默认子任务带
            band.setColor(UiPalette.blend(UiPalette.SURFACE, UiPalette.ACCENT, 0.07f));
        } else {
            band.setColor(UiPalette.blend(UiPalette.SURFACE, UiPalette.ACCENT, 0.07f));
        }
        wrap.setBackground(band);
        LinearLayout.LayoutParams wrapParams = new LinearLayout.LayoutParams(-1, -2);
        wrapParams.leftMargin = dp(38);
        wrapParams.rightMargin = dp(2);
        wrapParams.topMargin = dp(2);
        wrapParams.bottomMargin = dp(6);
        wrap.setLayoutParams(wrapParams);
        wrap.addView(scroll, new LinearLayout.LayoutParams(0, -2, 1f));
        return wrap;
    }

    private void toggleDone(ReminderSettings.Rule task, boolean done, long dayStart, boolean allSubDone) {
        toggleDone(task, done, dayStart, allSubDone, false);
    }

    private void toggleDone(ReminderSettings.Rule task, boolean done, long dayStart,
                            boolean allSubDone, boolean delayReload) {
        boolean selectedOnceDay = task.isOnceSchedule()
                && ReminderRecord.dayStart(task.onceAt) == dayStart;
        if (!selectedIsToday() && !ReminderSettings.MODULE_BOARD.equals(module) && !selectedOnceDay) {
            Toast.makeText(this, "只能给今天的任务打勾，到那天再打", Toast.LENGTH_SHORT).show();
            return;
        }
        if (done) {
            ReminderRecord.deleteCompletion(this, module, task.title, dayStart);
            if (selectedIsToday()) ReminderSettings.unmarkCompleted(this, task.id);
            showCompletionRestoreBar(task, dayStart);
        } else {
            long now = selectedOnceDay && !selectedIsToday()
                    ? dayStart + 9 * 60 * 60 * 1000L : System.currentTimeMillis();
            ReminderRecord.finish(this, java.util.UUID.randomUUID().toString(), task.title,
                    ReminderRecord.KIND_DONE, now, now, "任务清单勾选", module);
            if (selectedIsToday()) {
                ReminderSettings.markCompleted(this, task.id, Math.max(1, task.dailyTarget));
            }
            TaskProgress.clear(this, task.id, dayStart);
        }
        if (!done) showCompletionBar(task, dayStart);
        if (delayReload) {
            box().postDelayed(this::reload, 340);
        } else {
            reload();
        }
    }

    /** 延迟刷新用：随便拿一个已挂到窗口的 View。 */
    private View box() {
        View root = findViewById(android.R.id.content);
        return root != null ? root : new View(this);
    }

    private void toggleSubtask(int parentId, ReminderSettings.Rule sub, boolean done, long dayStart) {
        if (!selectedIsToday() && !ReminderSettings.MODULE_BOARD.equals(module)) {
            Toast.makeText(this, "只能给今天的任务打勾，到那天再打", Toast.LENGTH_SHORT).show();
            return;
        }
        Subtasks.toggle(this, parentId, sub.title, !done, dayStart);
        reload();
    }

    private void showSubtaskMenu(int parentId, ReminderSettings.Rule sub, long dayStart) {
        FormKit.options(this, sub.title, new String[]{"重命名", "删除"}, 0, which -> {
            if (which == 0) {
                final EditText input = FormKit.textInput(this, "子任务名字", sub.title);
                new AlertDialog.Builder(this)
                    .setTitle("重命名子任务")
                    .setView(input)
                    .setNegativeButton("取消", null)
                    .setPositiveButton("保存", (d, w) -> {
                        String newTitle = input.getText().toString().trim();
                        if (!newTitle.isEmpty() && !newTitle.equals(sub.title)) {
                            Subtasks.delete(TaskActivity.this, sub);
                            Subtasks.add(TaskActivity.this, parentId, newTitle, sub.step);
                            reload();
                        }
                    })
                    .show();
            } else confirmDeleteSubtask(parentId, sub);
        });
    }

    private void confirmDeleteSubtask(int parentId, ReminderSettings.Rule sub) {
        new AlertDialog.Builder(this)
                .setTitle("删除子任务")
                .setMessage("确定要删除「" + sub.title + "」吗？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    Subtasks.delete(this, sub);
                    reload();
                })
                .show();
    }

    private void openSubtasks(ReminderSettings.Rule task) {
        startActivity(new Intent(this, SubtaskActivity.class)
                .putExtra(SubtaskActivity.EXTRA_PARENT_ID, task.id));
    }

    /**
     * 长按任务行：上移 / 下移 / 进行中 / 已完成 / 删除。
     * 排序改成按钮式，不再实时拖动。
     */
    private void showRowMenu(final ReminderSettings.Rule task, final List<Integer> dragScope,
                             final long dayStart, final boolean done) {
        final boolean doing = TaskProgress.isInProgress(this, task.id, dayStart);
        final boolean canMove = dragScope != null && dragScope.size() > 1;
        final int position = canMove ? dragScope.indexOf(task.id) : -1;

        List<String> labels = new ArrayList<>();
        final List<Integer> codes = new ArrayList<>();
        if (canMove && position > 0) {
            labels.add("↑ 上移");
            codes.add(1);
        }
        if (canMove && position >= 0 && position < dragScope.size() - 1) {
            labels.add("↓ 下移");
            codes.add(2);
        }
        labels.add("▶ 计时");
        codes.add(6);
        labels.add(doing ? "取消进行中" : "标记进行中");
        codes.add(3);
        labels.add(done ? "取消已完成" : "标记已完成");
        codes.add(4);
        labels.add("删除任务");
        codes.add(5);

        FormKit.options(this, task.title.isEmpty() ? "未命名任务" : task.title,
                labels.toArray(new String[0]), labels.size() - 1, which -> {
                    int code = codes.get(which);
                    if (code == 1) {
                        TaskOrder.move(this, module, dragScope, task.id, -1);
                        reload();
                    } else if (code == 2) {
                        TaskOrder.move(this, module, dragScope, task.id, 1);
                        reload();
                    } else if (code == 3) {
                        TaskProgress.set(this, task.id, dayStart, !doing);
                        reload();
                    } else if (code == 4) {
                        toggleDone(task, done, dayStart,
                                Subtasks.allCompleted(this, task.id, dayStart));
                    } else if (code == 6) {
                        chooseTaskTimer(task.id, task.title, task.color);
                    } else {
                        confirmDelete(task);
                    }
                });
    }

    /** 选一个日期，把任务改到那天去。 */
    private void pickTaskDate(final ReminderSettings.Rule task) {
        CalendarPicker.show(this, Calendar.getInstance(), picked -> {
            Calendar cal = (Calendar) picked.clone();
            int seconds = task.timePointsSeconds.isEmpty()
                    ? 9 * 3600 : task.timePointsSeconds.get(0);
            cal.set(Calendar.HOUR_OF_DAY, Math.max(0, Math.min(23, seconds / 3600)));
            cal.set(Calendar.MINUTE, Math.max(0, Math.min(59, (seconds % 3600) / 60)));
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            List<Integer> points = new ArrayList<>();
            points.add(seconds);
            ReminderSettings.upsertRule(this,
                    task.withSchedule(true, points, 0, cal.getTimeInMillis()));
            ReminderScheduler.update(this);
            reload();
            Toast.makeText(this, "已改到 "
                    + new java.text.SimpleDateFormat("M月d日", Locale.CHINA)
                    .format(cal.getTime()), Toast.LENGTH_SHORT).show();
        });
    }

    private void showTaskMenu(final ReminderSettings.Rule task) {
        String singleLabel = SingleReminder.taskEnabled(this, task.id)
                ? "单独提醒 · 已开" : "单独提醒";
        FormKit.options(this, task.title.isEmpty() ? "未命名任务" : task.title,
                new String[]{"改名字", "分类 · " + getCategoryName(task.categoryId),
                        "颜色 · " + ItemColorPicker.describe(task.color), "更改任务日期",
                        singleLabel, "▶ 计时", "删除任务"},
                6, which -> {
                    if (which == 0) renameTask(task);
                    else if (which == 1) changeCategory(task);
                    else if (which == 2) pickTaskColor(task);
                    else if (which == 3) pickTaskDate(task);
                    else if (which == 4) {
                        SingleReminderDialog.showTask(this, task, this::reload);
                    } else if (which == 5) {
                        chooseTaskTimer(task.id, task.title, task.color);
                    } else confirmDelete(task);
                });
    }

    private void pickTaskColor(final ReminderSettings.Rule task) {
        AlertDialog picker = ItemColorPicker.build(this, task.color, picked -> {
            ReminderSettings.upsertRule(this, task.withColor(picked));
            reload();
        });
        FormKit.showStyled(this, picker);
    }

    /** 长按菜单改名字：只改规则标题，其他属性原样保留。 */
    private void renameTask(final ReminderSettings.Rule task) {
        final EditText input = FormKit.textInput(this, "任务名字", task.title);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(10), dp(18), dp(0));
        form.addView(input, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("改名字")
                .setView(form)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String title = input.getText().toString().trim();
                    if (title.isEmpty()) {
                        Toast.makeText(this, "名字不能是空的", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ReminderSettings.upsertRule(this, task.withTitle(title));
                    dialog.dismiss();
                    reload();
                }));
        FormKit.showStyled(this, dialog);
    }

    private void changeCategory(ReminderSettings.Rule task) {
        CategoryPicker.show(this, task.categoryId, cat -> {
            ReminderSettings.upsertRule(this, task.withCategory(cat.id));
            reload();
            Toast.makeText(this, "已移到「" + cat.name + "」", Toast.LENGTH_SHORT).show();
        });
    }

    private String getCategoryName(int id) {
        for (TaskCategories.Category cat : TaskCategories.all(this)) {
            if (cat.id == id) return cat.name;
        }
        return "默认";
    }


    private void quickAddSubtask(ReminderSettings.Rule task) {
        final EditText input = FormKit.textInput(this, "子任务名字", "");
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(10), dp(18), dp(0));
        form.addView(input, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("添加子任务")
                .setView(form)
                .setNegativeButton("取消", null)
                .setPositiveButton("添加", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = input.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(this, "先写个名字", Toast.LENGTH_SHORT).show();
                return;
            }
            List<ReminderSettings.Rule> existing = Subtasks.of(this, task.id);
            int step = existing.isEmpty() ? 0 : (existing.get(existing.size() - 1).step + 1);
            Subtasks.add(this, task.id, title, step);
            dialog.dismiss();
            reload();
        }));
        FormKit.showStyled(this, dialog);
    }

    private String describe(ReminderSettings.Rule rule) {
        ReminderSettings.Rule display = SingleReminder.effective(this, rule);
        String base = describeBase(display);
        return ReminderSettings.active(this, rule) ? base : "未单独提醒 · 只在任务清单里出现";
    }

    private String describeBase(ReminderSettings.Rule rule) {
        if (rule.isOnceSchedule()) {
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(rule.onceAt);
            return String.format(Locale.getDefault(), "单次 · %d月%d日 %s",
                    cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH), timeText(rule.onceAt / 1000));
        }
        StringBuilder times = new StringBuilder();
        for (int seconds : rule.timePointsSeconds) {
            if (times.length() > 0) times.append("、");
            times.append(timeText(seconds));
        }
        if (rule.isWeeklySchedule()) {
            StringBuilder days = new StringBuilder();
            String[] names = {"一", "二", "三", "四", "五", "六", "日"};
            for (int i = 0; i < 7; i++) {
                if ((rule.daysMask & (1 << i)) != 0) days.append(names[i]);
            }
            return "每周 " + days + " · " + times;
        }
        if (rule.specificTimeMode) return "每天 · " + times;
        return String.format(Locale.getDefault(), "每天 %s-%s · 每 %d 分钟",
                minuteText(rule.start), minuteText(rule.end), Math.max(1, rule.intervalSeconds / 60));
    }

    private static String timeText(long secondsOfDay) {
        return String.format(Locale.getDefault(), "%02d:%02d", (secondsOfDay / 3600) % 24, (secondsOfDay / 60) % 60);
    }

    private static String minuteText(int minuteOfDay) {
        return String.format(Locale.getDefault(), "%02d:%02d", (minuteOfDay / 60) % 24, minuteOfDay % 60);
    }

    // ---------------------------------------------------------------- 删除 / 清空

    private void confirmDelete(ReminderSettings.Rule rule) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("删除任务")
                .setMessage("确定删除「" + rule.title + "」？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    hideCompletionBar();
                    discardDeleteUndo();
                    if (rule.isTaskModule()) {
                        List<Integer> ids = new ArrayList<>();
                        ids.add(rule.id);
                        TaskDeleteUndo.Batch batch = TaskDeleteUndo.deleteTasks(
                                this, ids, System.currentTimeMillis());
                        reload();
                        if (batch != null) {
                            showDeleteUndoBar(batch);
                            Toast.makeText(this, "已删除 1 条", Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        Subtasks.deleteForParent(this, rule.id);
                        ReminderSettings.deleteRule(this, rule.id);
                        reload();
                    }
                })
                .create();
        FormKit.showStyled(this, dialog);
    }

    private void confirmClearAll() {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("清空全部任务")
                .setMessage("会删除所有任务和它们的提醒，微习惯及其子任务保留，历史记录保留。确定吗？")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    hideCompletionBar();
                    discardDeleteUndo();
                    // 只删当前模块任务自己的子任务；微习惯的子任务父 id 是 100000+，不能一起清
                    List<ReminderSettings.Rule> tasks = new ArrayList<>(tasksAll());
                    for (ReminderSettings.Rule task : tasks) {
                        Subtasks.deleteForParent(this, task.id);
                    }
                    ReminderSettings.clearModule(this, module);
                    reload();
                })
                .create();
        FormKit.showStyled(this, dialog);
    }

    private void confirmResetToday() {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("重置今日")
                .setMessage("把今天所有任务的完成状态清掉，重新开始打卡。")
                .setNegativeButton("取消", null)
                .setPositiveButton("重置", (d, w) -> {
                    discardDeleteUndo();
                    ReminderRecord.deleteForDay(this, module,
                            ReminderRecord.dayStart(System.currentTimeMillis()));
                    reload();
                })
                .create();
        FormKit.showStyled(this, dialog);
    }

    // ---------------------------------------------------------------- 编辑

    /** 当前编辑中的调度方式（可被分段选择器改写）。 */
    private String draftMode;

    private void showEditor(ReminderSettings.Rule existing) {
        final boolean creating = existing == null;
        final int id = creating ? ReminderSettings.nextRuleId(this) : existing.id;
        draftMode = creating ? MODE_DAILY : modeOf(existing);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(6), dp(20), dp(6));

        EditText name = FormKit.textInput(this, "例如：背 20 个单词", existing == null ? "" : existing.title);
        name.setSingleLine(true);
        form.addView(name);

        // 分类选择行
        LinearLayout catRow = new LinearLayout(this);
        catRow.setOrientation(LinearLayout.HORIZONTAL);
        catRow.setGravity(Gravity.CENTER_VERTICAL);
        catRow.setPadding(0, dp(10), 0, 0);
        TextView catLabel = text("分类", 12, UiPalette.MUTED, false);
        catRow.addView(catLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        final int[] categoryId = {existing == null ? 0 : existing.categoryId};
        final TextView catBtn = CategoryPicker.chip(this, getCategoryName(categoryId[0]),
                TaskCategories.colorKind(this, categoryId[0]));
        catBtn.setOnClickListener(v -> pickCategory(categoryId, catBtn));
        catRow.addView(catBtn);
        form.addView(catRow, new LinearLayout.LayoutParams(-1, -2));

        EditText note = FormKit.input(this, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        note.setMinLines(2);
        note.setMaxLines(3);
        note.setText(existing == null ? "" : existing.reminderMessage);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(10);
        form.addView(note, noteParams);

        form.addView(FormKit.editorLabel(this, "提醒方式", true));

        final List<Integer> points = new ArrayList<>();
        if (existing != null && !existing.timePointsSeconds.isEmpty()) points.addAll(existing.timePointsSeconds);
        if (points.isEmpty()) points.add(9 * 3600);

        final int[] daysMask = {existing == null ? 0x7f : existing.daysMask};
        final long[] onceAt = {existing == null || existing.onceAt <= 0L
                ? tomorrowMorning() : existing.onceAt};
        final int[] window = {existing == null ? 9 * 60 : existing.start,
                existing == null ? 18 * 60 : existing.end};
        final int[] intervalMinutes = {existing == null ? 60 : Math.max(1, existing.intervalSeconds / 60)};

        // 分段选择器
        LinearLayout modes = FormKit.segmentGroup(this);
        String[] labels = {"每天", "每周", "单次", "间隔"};
        String[] values = {MODE_DAILY, MODE_WEEKLY, MODE_ONCE, MODE_INTERVAL};
        final TextView[] modeOptions = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final String value = values[i];
            final TextView option = FormKit.segmentOption(this, labels[i], value.equals(draftMode));
            option.setOnClickListener(v -> {
                draftMode = value;
                for (int j = 0; j < modeOptions.length; j++) {
                    FormKit.setSegmentSelected(modeOptions[j], values[j].equals(draftMode));
                }
                updateModeSections(this, form);
            });
            modeOptions[i] = option;
            modes.addView(option, new LinearLayout.LayoutParams(0, dp(42), 1));
        }
        form.addView(modes);

        // —— 每天 / 每周：时间点
        LinearLayout pointsSection = new LinearLayout(this);
        pointsSection.setOrientation(LinearLayout.VERTICAL);
        pointsSection.addView(FormKit.editorLabel(this, "提醒时间", false));
        LinearLayout pointRows = new LinearLayout(this);
        pointRows.setOrientation(LinearLayout.VERTICAL);
        pointsSection.addView(pointRows);
        Button addPoint = FormKit.controlButton(this);
        addPoint.setText("＋ 添加时间点");
        addPoint.setOnClickListener(v -> WheelPicker.time(this, "提醒时间", "确定", 9 * 3600, false, picked -> {
            points.add(picked);
            java.util.Collections.sort(points);
            renderPoints(pointRows, points);
        }).show());
        LinearLayout.LayoutParams addPointParams = new LinearLayout.LayoutParams(-1, -2);
        addPointParams.topMargin = dp(6);
        pointsSection.addView(addPoint, addPointParams);
        form.addView(pointsSection);
        renderPoints(pointRows, points);

        // —— 每周：星期
        LinearLayout weekSection = new LinearLayout(this);
        weekSection.setOrientation(LinearLayout.VERTICAL);
        weekSection.addView(FormKit.editorLabel(this, "哪几天", true));
        LinearLayout weekRow = FormKit.segmentGroup(this);
        String[] dayNames = {"一", "二", "三", "四", "五", "六", "日"};
        for (int i = 0; i < 7; i++) {
            final int bit = 1 << i;
            final TextView chip = FormKit.segmentOption(this, dayNames[i], (daysMask[0] & bit) != 0);
            chip.setOnClickListener(v -> {
                daysMask[0] ^= bit;
                FormKit.setSegmentSelected(chip, (daysMask[0] & bit) != 0);
            });
            weekRow.addView(chip, new LinearLayout.LayoutParams(0, dp(40), 1));
        }
        weekSection.addView(weekRow);
        form.addView(weekSection);

        // —— 单次：日期 + 时间
        LinearLayout onceSection = new LinearLayout(this);
        onceSection.setOrientation(LinearLayout.VERTICAL);
        onceSection.addView(FormKit.editorLabel(this, "什么时候", true));
        LinearLayout onceRow = new LinearLayout(this);
        Calendar onceCal = Calendar.getInstance();
        onceCal.setTimeInMillis(onceAt[0]);
        LinearLayout dateField = FormKit.timeField(this, "日期",
                String.format(Locale.getDefault(), "%d月%d日", onceCal.get(Calendar.MONTH) + 1,
                        onceCal.get(Calendar.DAY_OF_MONTH)));
        dateField.setOnClickListener(v -> {
            Calendar base = Calendar.getInstance();
            base.setTimeInMillis(onceAt[0]);
            WheelPicker.date(this, "选择日期", base, picked -> {
                Calendar merged = Calendar.getInstance();
                merged.setTimeInMillis(onceAt[0]);
                merged.set(picked.get(Calendar.YEAR), picked.get(Calendar.MONTH), picked.get(Calendar.DAY_OF_MONTH));
                onceAt[0] = merged.getTimeInMillis();
                FormKit.updateTimeField(dateField, String.format(Locale.getDefault(), "%d月%d日",
                        picked.get(Calendar.MONTH) + 1, picked.get(Calendar.DAY_OF_MONTH)));
            }).show();
        });
        LinearLayout timeField = FormKit.timeField(this, "时间", timeText(onceAt[0] / 1000));
        timeField.setOnClickListener(v -> WheelPicker.time(this, "时间", "确定",
                (int) ((onceAt[0] / 1000) % 86400), false, picked -> {
                    Calendar merged = Calendar.getInstance();
                    merged.setTimeInMillis(onceAt[0]);
                    merged.set(Calendar.HOUR_OF_DAY, picked / 3600);
                    merged.set(Calendar.MINUTE, (picked % 3600) / 60);
                    merged.set(Calendar.SECOND, 0);
                    onceAt[0] = merged.getTimeInMillis();
                    FormKit.updateTimeField(timeField, timeText(picked));
                }).show());
        LinearLayout.LayoutParams dateParams = new LinearLayout.LayoutParams(0, -2, 1f);
        dateParams.rightMargin = dp(6);
        onceRow.addView(dateField, dateParams);
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(0, -2, 1f);
        timeParams.leftMargin = dp(6);
        onceRow.addView(timeField, timeParams);
        onceSection.addView(onceRow);
        form.addView(onceSection);

        // —— 间隔：开始 / 结束 / 间隔
        LinearLayout intervalSection = new LinearLayout(this);
        intervalSection.setOrientation(LinearLayout.VERTICAL);
        intervalSection.addView(FormKit.editorLabel(this, "提醒时段", true));
        LinearLayout windowRow = new LinearLayout(this);
        LinearLayout fromField = FormKit.timeField(this, "开始时间", minuteText(window[0]));
        fromField.setOnClickListener(v -> WheelPicker.time(this, "开始时间", "确定",
                window[0] * 60, false, picked -> {
                    window[0] = picked / 60;
                    FormKit.updateTimeField(fromField, minuteText(window[0]));
                }).show());
        LinearLayout toField = FormKit.timeField(this, "结束时间", minuteText(window[1]));
        toField.setOnClickListener(v -> WheelPicker.time(this, "结束时间", "确定",
                window[1] * 60, false, picked -> {
                    window[1] = picked / 60;
                    FormKit.updateTimeField(toField, minuteText(window[1]));
                }).show());
        LinearLayout.LayoutParams fromParams = new LinearLayout.LayoutParams(0, -2, 1f);
        fromParams.rightMargin = dp(6);
        windowRow.addView(fromField, fromParams);
        LinearLayout.LayoutParams toParams = new LinearLayout.LayoutParams(0, -2, 1f);
        toParams.leftMargin = dp(6);
        windowRow.addView(toField, toParams);
        intervalSection.addView(windowRow);

        Button intervalButton = FormKit.controlButton(this);
        intervalButton.setText("提醒间隔  " + intervalText(intervalMinutes[0]));
        intervalButton.setOnClickListener(v -> chooseInterval(intervalMinutes, intervalButton));
        LinearLayout.LayoutParams intervalParams = new LinearLayout.LayoutParams(-1, -2);
        intervalParams.topMargin = dp(8);
        intervalSection.addView(intervalButton, intervalParams);
        form.addView(intervalSection);

        // 设置块
        LinearLayout settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);
        settings.setPadding(dp(14), dp(10), dp(14), dp(10));
        settings.setBackground(FormKit.round(this, UiPalette.PALE, 12));

        // 单独提醒开关：默认沿用这批任务原来的状态，不再因为一次保存就默默打开 9 点提醒
        LinearLayout notifyRow = new LinearLayout(this);
        notifyRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout notifyTexts = new LinearLayout(this);
        notifyTexts.setOrientation(LinearLayout.VERTICAL);
        notifyTexts.addView(text("单独提醒", 14, UiPalette.INK, true));
        TextView notifySub = text("关掉后不会按设置的时间响，只留在任务清单里", 11, UiPalette.MUTED, false);
        LinearLayout.LayoutParams notifySubParams = new LinearLayout.LayoutParams(-1, -2);
        notifySubParams.topMargin = dp(2);
        notifyTexts.addView(notifySub, notifySubParams);
        notifyRow.addView(notifyTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch notifySwitch = new Switch(this);
        notifySwitch.setThumbTintList(new android.content.res.ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Color.WHITE, Color.WHITE}));
        notifySwitch.setTrackTintList(new android.content.res.ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{UiPalette.ACCENT, UiPalette.DISABLED}));
        notifySwitch.setChecked(existing != null && existing.enabled);
        notifyRow.addView(notifySwitch);
        settings.addView(notifyRow);

        LinearLayout resetRow = new LinearLayout(this);
        resetRow.setGravity(Gravity.CENTER_VERTICAL);
        resetRow.addView(text("每天自动重置完成状态", 14, UiPalette.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        Switch resetSwitch = new Switch(this);
        resetSwitch.setThumbTintList(new android.content.res.ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Color.WHITE, Color.WHITE}));
        resetSwitch.setTrackTintList(new android.content.res.ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{UiPalette.ACCENT, UiPalette.DISABLED}));
        resetSwitch.setChecked(existing != null && ReminderSettings.autoReset(this, existing.id));
        resetRow.addView(resetSwitch);
        settings.addView(resetRow);
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(-1, -2);
        settingsParams.topMargin = dp(16);
        form.addView(settings, settingsParams);

        final int maxContentHeight = Math.min(dp(600), getResources().getDisplayMetrics().heightPixels - dp(240));
        ScrollView formScroll = new ScrollView(this) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int available = Math.max(dp(320), maxContentHeight);
                int size = MeasureSpec.getSize(heightMeasureSpec);
                int constrained = size == 0 ? available : Math.min(size, available);
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(constrained, MeasureSpec.AT_MOST));
            }
        };
        formScroll.setClipToPadding(false);
        formScroll.setVerticalScrollBarEnabled(false);
        formScroll.addView(form);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(creating ? "添加任务" : "编辑任务")
                .setView(formScroll)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(this, "请输入任务名", Toast.LENGTH_SHORT).show();
                return;
            }
            ReminderSettings.Rule rule = buildRule(id, existing, title, note.getText().toString().trim(),
                    draftMode, points, daysMask[0], onceAt[0], window, intervalMinutes[0])
                    .withCategory(categoryId[0])
                    .withEnabled(notifySwitch.isChecked());
            ReminderSettings.upsertRule(this, rule);
            ReminderSettings.setAutoReset(this, id, resetSwitch.isChecked());
            dialog.dismiss();
            reload();
        }));
        FormKit.showStyled(this, dialog);
        updateModeSections(this, form);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    /** 按当前调度方式显隐各段。 */
    private void updateModeSections(Context context, LinearLayout form) {
        for (int i = 1; i < form.getChildCount(); i++) {
            View child = form.getChildAt(i);
            if (!(child instanceof LinearLayout)) continue;
            LinearLayout section = (LinearLayout) child;
            if (section.getChildCount() == 0) continue;
            View first = section.getChildAt(0);
            if (!(first instanceof TextView)) continue;
            String label = ((TextView) first).getText().toString();
            boolean visible;
            if ("提醒时间".equals(label)) {
                visible = MODE_DAILY.equals(draftMode) || MODE_WEEKLY.equals(draftMode);
            } else if ("哪几天".equals(label)) {
                visible = MODE_WEEKLY.equals(draftMode);
            } else if ("什么时候".equals(label)) {
                visible = MODE_ONCE.equals(draftMode);
            } else if ("提醒时段".equals(label)) {
                visible = MODE_INTERVAL.equals(draftMode);
            } else {
                continue;
            }
            section.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private void renderPoints(LinearLayout container, final List<Integer> points) {
        container.removeAllViews();
        for (int i = 0; i < points.size(); i++) {
            final int index = i;
            final int seconds = points.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), 0, dp(8), 0);
            row.setBackground(FormKit.round(this, Color.WHITE, 10));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, dp(48));
            rowParams.bottomMargin = dp(6);
            row.setLayoutParams(rowParams);
            row.addView(text(timeText(seconds), 17, UiPalette.INK, true),
                    new LinearLayout.LayoutParams(0, -2, 1f));
            TextView remove = text("移除", 12, UiPalette.MUTED, false);
            remove.setPadding(dp(10), dp(8), dp(6), dp(8));
            remove.setOnClickListener(v -> {
                if (points.size() <= 1) return;
                points.remove(index);
                renderPoints(container, points);
            });
            row.addView(remove);
            row.setOnClickListener(v -> WheelPicker.time(this, "提醒时间", "确定", seconds, false, picked -> {
                points.set(index, picked);
                java.util.Collections.sort(points);
                renderPoints(container, points);
            }).show());
            container.addView(row);
        }
    }

    private void chooseInterval(final int[] minutes, final Button button) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(4), dp(16), dp(4));

        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setPadding(0, dp(4), 0, dp(8));
        final AlertDialog[] holder = new AlertDialog[1];
        for (final int option : new int[]{5, 10, 15, 30, 60}) {
            TextView chip = text(option + " 分", 13, UiPalette.ACCENT, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, dp(9), 0, dp(9));
            chip.setBackground(FormKit.round(this, UiPalette.SOFT, 10));
            chip.setOnClickListener(v -> {
                minutes[0] = option;
                button.setText("提醒间隔  " + intervalText(minutes[0]));
                if (holder[0] != null) holder[0].dismiss();
            });
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(0, -2, 1f);
            if (option != 5) chipParams.leftMargin = dp(6);
            quickRow.addView(chip, chipParams);
        }
        content.addView(quickRow);

        EditText input = FormKit.input(this, InputType.TYPE_CLASS_NUMBER);
        input.setHint("自定义分钟数");
        input.setText(String.valueOf(minutes[0]));
        content.addView(input);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("提醒间隔")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> {
                    try {
                        minutes[0] = Math.max(1, Integer.parseInt(input.getText().toString().trim()));
                        button.setText("提醒间隔  " + intervalText(minutes[0]));
                    } catch (NumberFormatException ignored) { }
                })
                .create();
        holder[0] = dialog;
        FormKit.showStyled(this, dialog);
    }

    private static String intervalText(int minutes) {
        if (minutes % 60 == 0 && minutes >= 60) return (minutes / 60) + " 小时";
        return minutes + " 分钟";
    }

    private long tomorrowMorning() {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, 1);
        cal.set(Calendar.HOUR_OF_DAY, 9);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    private ReminderSettings.Rule buildRule(int id, ReminderSettings.Rule existing, String title, String note,
                                            String mode, List<Integer> points, int daysMask, long onceAt,
                                            int[] window, int intervalMinutes) {
        int startMinute = window[0];
        int endMinute = window[1];
        int intervalSeconds = Math.max(1, intervalMinutes) * 60;
        boolean specificTimes = !MODE_INTERVAL.equals(mode);
        List<Integer> effectivePoints = new ArrayList<>();
        if (specificTimes) {
            if (MODE_ONCE.equals(mode)) {
                Calendar cal = Calendar.getInstance();
                cal.setTimeInMillis(onceAt);
                effectivePoints.add(cal.get(Calendar.HOUR_OF_DAY) * 3600 + cal.get(Calendar.MINUTE) * 60);
            } else {
                effectivePoints.addAll(points);
            }
            startMinute = effectivePoints.isEmpty() ? 9 * 60 : (effectivePoints.get(0) / 60);
            endMinute = effectivePoints.isEmpty() ? 9 * 60 : (effectivePoints.get(effectivePoints.size() - 1) / 60);
        } else if (startMinute == endMinute) {
            endMinute = (startMinute + 1) % (24 * 60);
        }
        if (!MODE_WEEKLY.equals(mode)) daysMask = 0;
        if (!MODE_ONCE.equals(mode)) onceAt = 0L;

        ReminderSettings.Rule rule = ReminderSettings.Rule.withIntervalSeconds(id, title, startMinute, endMinute,
                        intervalSeconds, 1, true, existing != null && existing.enabled)
                .withSchedule(specificTimes, effectivePoints, daysMask, onceAt)
                .withModule(module)
                .withReminderMessage(note);
        if (ReminderSettings.MODULE_BOARD.equals(module)) {
            rule = rule.withDeck(boardDayKey(), false);
        }
        if (existing != null) {
            rule = rule.withIcon(existing.icon).withColor(existing.color).withOverlayArtwork(existing.overlayArtwork);
        }
        return rule;
    }

    private String modeOf(ReminderSettings.Rule rule) {
        if (rule.isOnceSchedule()) return MODE_ONCE;
        if (rule.isWeeklySchedule()) return MODE_WEEKLY;
        return rule.specificTimeMode ? MODE_DAILY : MODE_INTERVAL;
    }

    // ---------------------------------------------------------------- 小工具

    private TextView text(String value, int size, int color, boolean bold) {
        return FormKit.text(this, value, size, color, bold);
    }

    private int dp(float value) {
        return FormKit.dp(this, value);
    }
}
