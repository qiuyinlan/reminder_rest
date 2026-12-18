package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 单个任务的子任务清单：在这里加子任务、勾完成，父任务页也会同步显示。 */
public final class SubtaskActivity extends Activity {
    static final String EXTRA_PARENT_ID = "parent_id";
    static final String EXTRA_PARENT_TITLE = "parent_title";

    private int parentId = -1;
    private String fallbackTitle = "";
    private LinearLayout listContainer;
    private EditText input;
    private TextView parentTitle;
    private TextView moreView;
    private TextView selectToggle;
    private LinearLayout addBar;
    /** 子任务页多选：移入宝箱 / 删除。 */
    private boolean selectMode;
    private final Set<Integer> selectedIds = new HashSet<>();
    private LinearLayout selectionBar;
    private TextView selectionCount;
    private TextView selectAllView;
    /** 批量删除后底部临时出现的撤销条；快照由页面持有，销毁即释放。 */
    private LinearLayout deleteUndoBar;
    private TextView deleteUndoText;
    private SubtaskDeleteUndo.Batch deleteUndoBatch;
    private final Runnable deleteUndoTimeout = this::onDeleteUndoTimeout;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        parentId = getIntent().getIntExtra(EXTRA_PARENT_ID, -1);
        String extraTitle = getIntent().getStringExtra(EXTRA_PARENT_TITLE);
        fallbackTitle = extraTitle == null ? "" : extraTitle;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiPalette.PAGE);
        setContentView(root);

        root.addView(buildHeader(), new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(dp(16), dp(4), dp(16), dp(12));
        scroll.addView(listContainer, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        selectionBar = buildSelectionBar();
        root.addView(selectionBar, bottomBarParams());
        deleteUndoBar = buildDeleteUndoBar();
        root.addView(deleteUndoBar, bottomBarParams());

        addBar = buildAddBar();
        root.addView(addBar, new LinearLayout.LayoutParams(-1, -2));

        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN
                && isDeleteUndoVisible() && !touchInside(deleteUndoBar, event)) {
            discardDeleteUndo();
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

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(20), dp(18), dp(20), dp(8));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = FormKit.text(this, "‹ 返回", 14, UiPalette.MUTED, true);
        back.setPadding(dp(2), dp(6), dp(12), dp(6));
        back.setOnClickListener(v -> finish());
        row.addView(back);

        parentTitle = FormKit.text(this, "", 22, UiPalette.INK, true);
        parentTitle.setOnClickListener(v -> {
            if (!selectMode) editTitle();
        });
        row.addView(parentTitle, new LinearLayout.LayoutParams(0, -2, 1f));

        selectToggle = FormKit.text(this, "多选", 13, UiPalette.ACCENT, true);
        selectToggle.setPadding(dp(8), dp(6), dp(8), dp(6));
        selectToggle.setContentDescription("多选子任务");
        selectToggle.setOnClickListener(v -> toggleSelectMode());
        row.addView(selectToggle);

        moreView = FormKit.text(this, "⋯", 18, UiPalette.MUTED, true);
        moreView.setGravity(Gravity.CENTER);
        moreView.setPadding(dp(12), dp(2), dp(4), dp(2));
        moreView.setContentDescription("更多");
        moreView.setOnClickListener(v -> FormKit.options(this, null,
                new String[]{"改名字", "提醒设置"}, -1, which -> {
                    if (which == 0) editTitle();
                    else if (ReminderSettings.ruleById(this, parentId) == null) {
                        Habits.Habit habit = Habits.byParentId(this, parentId);
                        if (habit == null) return;
                        startActivity(new Intent(this, ItemsActivity.class)
                                .putExtra("habit_id", habit.id)
                                .putExtra("dialog_mode", true)
                                .putExtra("finish_after_edit", true));
                    } else {
                        // 任务和事项共用同一个编辑弹窗，但当前页留在后面
                        startActivity(new Intent(this, ItemsActivity.class)
                                .putExtra("edit_id", parentId)
                                .putExtra("dialog_mode", true)
                                .putExtra("finish_after_edit", true));
                    }
                }));
        row.addView(moreView);
        header.addView(row);

        return header;
    }

    private LinearLayout buildAddBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(8), dp(16), dp(14));

        input = FormKit.input(this, InputType.TYPE_CLASS_TEXT);
        input.setTextSize(15);
        input.setSingleLine(true);
        bar.addView(input, new LinearLayout.LayoutParams(0, dp(48), 1f));

        TextView add = FormKit.text(this, "添加", 15, Color.WHITE, true);
        add.setGravity(Gravity.CENTER);
        add.setBackground(FormKit.round(this, UiPalette.ACCENT, 12));
        add.setOnClickListener(v -> addSubtask());
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(dp(72), dp(48));
        addParams.leftMargin = dp(8);
        bar.addView(add, addParams);
        return bar;
    }

    /** 多选操作栏：上面一行全选/数量，下面一行移入宝箱/删除，窄屏也不挤。 */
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

        selectAllView = FormKit.text(this, "全选", 12, UiPalette.ACCENT, true);
        selectAllView.setPadding(dp(8), dp(6), dp(8), dp(6));
        selectAllView.setContentDescription("全选子任务");
        selectAllView.setOnClickListener(v -> toggleSelectAll());
        summary.addView(selectAllView);

        selectionCount = FormKit.text(this, "0 条", 12, UiPalette.MUTED, false);
        selectionCount.setPadding(dp(8), 0, 0, 0);
        summary.addView(selectionCount, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        selectionBar.addView(actions, new LinearLayout.LayoutParams(-1, -2));

        TextView move = FormKit.text(this, "移入宝箱", 12, Color.WHITE, true);
        move.setGravity(Gravity.CENTER);
        move.setPadding(dp(10), dp(6), dp(10), dp(6));
        move.setBackground(FormKit.round(this, UiPalette.ACCENT, 12));
        move.setContentDescription("将选中子任务移入宝箱");
        move.setOnClickListener(v -> moveSelectedToBox());
        LinearLayout.LayoutParams moveParams = new LinearLayout.LayoutParams(0, -2, 1f);
        moveParams.rightMargin = dp(6);
        actions.addView(move, moveParams);

        TextView del = FormKit.text(this, "删除", 12, UiPalette.WARN, true);
        del.setGravity(Gravity.CENTER);
        del.setPadding(dp(10), dp(6), dp(10), dp(6));
        del.setBackground(FormKit.round(this, UiPalette.WARN_SOFT, 12));
        del.setContentDescription("删除选中子任务");
        del.setOnClickListener(v -> confirmDeleteSelected());
        actions.addView(del, new LinearLayout.LayoutParams(0, -2, 1f));

        selectionBar.setVisibility(View.GONE);
        return selectionBar;
    }

    /** 批量删除后的撤销条：一行提示 + 撤销。 */
    private LinearLayout buildDeleteUndoBar() {
        deleteUndoBar = new LinearLayout(this);
        deleteUndoBar.setGravity(Gravity.CENTER_VERTICAL);
        deleteUndoBar.setPadding(dp(14), dp(8), dp(10), dp(8));
        deleteUndoBar.setBackground(FormKit.round(this, UiPalette.SURFACE, 16));
        deleteUndoBar.setElevation(dp(6));
        deleteUndoBar.setVisibility(View.GONE);

        deleteUndoText = FormKit.text(this, "", 13, UiPalette.INK, false);
        deleteUndoText.setMaxLines(1);
        deleteUndoText.setEllipsize(TextUtils.TruncateAt.END);
        deleteUndoBar.addView(deleteUndoText, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView undo = FormKit.text(this, "撤销", 13, UiPalette.WARN, true);
        undo.setGravity(Gravity.CENTER);
        undo.setPadding(dp(14), dp(8), dp(14), dp(8));
        undo.setBackground(FormKit.round(this, UiPalette.WARN_SOFT, 12));
        undo.setContentDescription("撤销删除子任务");
        undo.setOnClickListener(v -> undoBatchDelete());
        deleteUndoBar.addView(undo);
        return deleteUndoBar;
    }

    private LinearLayout.LayoutParams bottomBarParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.leftMargin = dp(14);
        params.rightMargin = dp(14);
        params.bottomMargin = dp(8);
        return params;
    }

    private void toggleSelectMode() {
        if (selectMode) {
            exitSelection();
        } else {
            selectMode = true;
            selectedIds.clear();
            // 开始新一批选择就放弃上一批的撤销，避免之后误恢复更早删的子任务。
            discardDeleteUndo();
            render();
        }
    }

    private void exitSelection() {
        selectMode = false;
        selectedIds.clear();
        render();
    }

    @Override
    public void onBackPressed() {
        if (selectMode) {
            exitSelection();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (deleteUndoBar != null) deleteUndoBar.removeCallbacks(deleteUndoTimeout);
        deleteUndoBatch = null;
        super.onDestroy();
    }

    private void updateModeUi() {
        if (selectionBar != null) {
            selectionBar.setVisibility(selectMode ? View.VISIBLE : View.GONE);
        }
        if (addBar != null) {
            addBar.setVisibility(selectMode ? View.GONE : View.VISIBLE);
        }
        if (selectToggle != null) {
            selectToggle.setText(selectMode ? "取消" : "多选");
            selectToggle.setContentDescription(selectMode ? "取消多选" : "多选子任务");
        }
        if (moreView != null) {
            moreView.setVisibility(selectMode ? View.GONE : View.VISIBLE);
        }
    }

    /** 点标题改名字：任务改名走规则，习惯改名走习惯表。 */
    private void editTitle() {
        final ReminderSettings.Rule parent = ReminderSettings.ruleById(this, parentId);
        final Habits.Habit habit = parent == null ? Habits.byParentId(this, parentId) : null;
        if (parent == null && habit == null) return;
        String current = parent != null ? parent.title : habit.title;
        final EditText input = FormKit.textInput(this, "名字", current);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(10), dp(18), dp(0));
        form.addView(input, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(habit != null ? "改习惯名字" : "改名字")
                .setView(form)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = input.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(this, "名字不能是空的", Toast.LENGTH_SHORT).show();
                return;
            }
            if (parent != null) {
                ReminderSettings.upsertRule(this, parent.withTitle(title));
            } else {
                habit.title = title;
                Habits.update(this, habit);
                fallbackTitle = title;
            }
            dialog.dismiss();
            render();
        }));
        FormKit.showStyled(this, dialog);
    }

    private void addSubtask() {
        String title = input.getText().toString().trim();
        if (title.isEmpty()) return;
        List<ReminderSettings.Rule> existing = Subtasks.of(this, parentId);
        int step = existing.isEmpty() ? 0 : (existing.get(existing.size() - 1).step + 1);
        Subtasks.add(this, parentId, title, step);
        input.setText("");
        render();
    }

    /** 兼容页面原来的刷新入口；选择模式下换批时先放弃上一批撤销。 */
    private void reload() {
        if (selectMode) discardDeleteUndo();
        render();
    }

    private void render() {
        if (selectMode) discardDeleteUndo();
        updateModeUi();

        ReminderSettings.Rule parent = ReminderSettings.ruleById(this, parentId);
        if (parent != null && !parent.title.isEmpty()) {
            parentTitle.setText(parent.title);
        } else {
            Habits.Habit habit = Habits.byParentId(this, parentId);
            if (habit != null) {
                parentTitle.setText(habit.title);
            } else {
                parentTitle.setText(fallbackTitle.isEmpty() ? "任务" : fallbackTitle);
            }
        }

        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<ReminderSettings.Rule> items = Subtasks.of(this, parentId);

        if (selectMode) {
            Set<Integer> visibleIds = new HashSet<>();
            for (ReminderSettings.Rule item : items) visibleIds.add(item.id);
            selectedIds.retainAll(visibleIds);
        }
        listContainer.removeAllViews();
        if (items.isEmpty()) {
            refreshSelectionBar();
            return;
        }
        for (ReminderSettings.Rule item : items) {
            listContainer.addView(subtaskRow(item, dayStart));
        }
        refreshSelectionBar();
    }

    private View subtaskRow(ReminderSettings.Rule item, long dayStart) {
        boolean done = Subtasks.doneToday(this, parentId, item.title, dayStart);
        boolean selected = selectMode && selectedIds.contains(item.id);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(FormKit.round(this, Color.WHITE, 14));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        card.setLayoutParams(params);

        TextView box;
        if (selectMode) {
            box = FormKit.text(this, selected ? "✓" : "", 14, Color.WHITE, true);
            box.setGravity(Gravity.CENTER);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(7));
            shape.setColor(selected ? UiPalette.ACCENT : UiPalette.SOFT);
            if (!selected) shape.setStroke(dp(1), UiPalette.BORDER);
            box.setBackground(shape);
            box.setContentDescription(selected ? "取消选择子任务" : "选择子任务");
        } else {
            box = FormKit.text(this, done ? "✓" : "", 14, Color.WHITE, true);
            box.setGravity(Gravity.CENTER);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(7));
            shape.setColor(done ? UiPalette.ACCENT : UiPalette.SOFT);
            if (!done) shape.setStroke(dp(1), UiPalette.BORDER);
            box.setBackground(shape);
        }
        card.addView(box, new LinearLayout.LayoutParams(dp(24), dp(24)));

        TextView name = FormKit.text(this, item.title, 15, done ? UiPalette.MUTED : UiPalette.INK, false);
        if (done) name.setPaintFlags(name.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.leftMargin = dp(12);
        card.addView(name, nameParams);

        if (selectMode) {
            TextView state = FormKit.text(this, selected ? "已选" : "选择", 11,
                    selected ? UiPalette.ACCENT : UiPalette.MUTED, true);
            state.setPadding(dp(6), dp(2), dp(2), dp(2));
            card.addView(state);
        }

        card.setOnClickListener(v -> {
            if (selectMode) {
                toggleSelected(item.id);
                return;
            }
            // 实时取状态，避免渲染时的旧值让勾选错位
            boolean now = Subtasks.doneToday(this, parentId, item.title, dayStart);
            Subtasks.toggle(this, parentId, item.title, now, dayStart);
            render();
        });
        card.setOnLongClickListener(v -> {
            if (selectMode) return true;
            showItemMenu(item);
            return true;
        });
        return card;
    }

    private void toggleSelected(int id) {
        boolean exists = false;
        for (ReminderSettings.Rule item : Subtasks.of(this, parentId)) {
            if (item.id == id) {
                exists = true;
                break;
            }
        }
        if (!exists) return;
        if (!selectedIds.remove(id)) selectedIds.add(id);
        render();
    }

    private List<ReminderSettings.Rule> selectedSubtaskRules() {
        List<ReminderSettings.Rule> result = new ArrayList<>();
        for (ReminderSettings.Rule item : Subtasks.of(this, parentId)) {
            if (selectedIds.contains(item.id)) result.add(item);
        }
        return result;
    }

    private void toggleSelectAll() {
        List<ReminderSettings.Rule> items = Subtasks.of(this, parentId);
        boolean all = !items.isEmpty();
        for (ReminderSettings.Rule item : items) {
            if (!selectedIds.contains(item.id)) {
                all = false;
                break;
            }
        }
        selectedIds.clear();
        if (!all) {
            for (ReminderSettings.Rule item : items) selectedIds.add(item.id);
        }
        render();
    }

    private void refreshSelectionBar() {
        if (selectionCount == null) return;
        List<ReminderSettings.Rule> items = Subtasks.of(this, parentId);
        int count = 0;
        boolean all = !items.isEmpty();
        for (ReminderSettings.Rule item : items) {
            if (selectedIds.contains(item.id)) count++;
            else all = false;
        }
        selectionCount.setText(count + " 条");
        if (selectAllView != null) selectAllView.setText(all ? "全不选" : "全选");
    }

    private void moveSelectedToBox() {
        final List<ReminderSettings.Rule> targets = selectedSubtaskRules();
        if (targets.isEmpty()) {
            Toast.makeText(this, "先选几条", Toast.LENGTH_SHORT).show();
            return;
        }
        discardDeleteUndo();
        int count = 0;
        for (ReminderSettings.Rule item : targets) {
            // 每个子任务作为一条独立的宝箱任务，不再挂父任务。
            BoardStore.addFromTask(this, item.title, null);
            Subtasks.delete(this, item);
            count++;
        }
        selectedIds.clear();
        selectMode = false;
        render();
        Toast.makeText(this, "已移入宝箱 " + count + " 条", Toast.LENGTH_SHORT).show();
    }

    private void confirmDeleteSelected() {
        final List<ReminderSettings.Rule> targets = selectedSubtaskRules();
        if (targets.isEmpty()) {
            Toast.makeText(this, "先选几条", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<Integer> ids = new ArrayList<>();
        for (ReminderSettings.Rule item : targets) ids.add(item.id);
        final int count = targets.size();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("删除选中子任务")
                .setMessage("删除 " + count + " 条子任务？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    discardDeleteUndo();
                    SubtaskDeleteUndo.Batch batch = SubtaskDeleteUndo.deleteSubtasks(
                            this, parentId, ids, System.currentTimeMillis());
                    selectedIds.clear();
                    selectMode = false;
                    render();
                    if (batch == null) {
                        Toast.makeText(this, "这批子任务已经不在清单里了", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    showDeleteUndoBar(batch);
                    Toast.makeText(this, "已删除 " + batch.count() + " 条",
                            Toast.LENGTH_SHORT).show();
                })
                .create();
        FormKit.showStyled(this, dialog);
    }

    private void showDeleteUndoBar(SubtaskDeleteUndo.Batch batch) {
        if (deleteUndoBar == null || batch == null || batch.count() == 0 || selectMode) {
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
        deleteUndoText.setText("已删除 " + batch.count() + " 条子任务");
        deleteUndoBar.removeCallbacks(deleteUndoTimeout);
        deleteUndoBar.setVisibility(View.VISIBLE);
        deleteUndoBar.setAlpha(0f);
        deleteUndoBar.animate().alpha(1f).setDuration(140).start();
        deleteUndoBar.postDelayed(deleteUndoTimeout, batch.expiresAt - now);
    }

    private boolean isDeleteUndoVisible() {
        return deleteUndoBar != null && deleteUndoBar.getVisibility() == View.VISIBLE;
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
    }

    private void onDeleteUndoTimeout() {
        deleteUndoBatch = null;
        hideDeleteUndoBar();
    }

    private void undoBatchDelete() {
        SubtaskDeleteUndo.Batch batch = deleteUndoBatch;
        deleteUndoBatch = null;
        hideDeleteUndoBar();
        if (batch == null) return;
        if (batch.expired(System.currentTimeMillis())) {
            Toast.makeText(this, "撤销已过期", Toast.LENGTH_SHORT).show();
            return;
        }
        int restored = SubtaskDeleteUndo.restore(this, batch);
        render();
        if (restored > 0) {
            Toast.makeText(this, "已恢复 " + restored + " 条子任务", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "原位置已有新子任务，未覆盖", Toast.LENGTH_SHORT).show();
        }
    }

    private void showItemMenu(final ReminderSettings.Rule item) {
        FormKit.options(this, item.title, new String[]{"改名字", "删掉"}, 1, which -> {
            if (which == 0) renameSubtask(item);
            else confirmDelete(item);
        });
    }

    private void renameSubtask(final ReminderSettings.Rule item) {
        final EditText input = FormKit.textInput(this, "步骤名字", item.title);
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
                    ReminderSettings.upsertRule(this, item.withTitle(title));
                    dialog.dismiss();
                    render();
                }));
        FormKit.showStyled(this, dialog);
    }

    private void confirmDelete(ReminderSettings.Rule item) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("删除子任务")
                .setMessage("删掉「" + item.title + "」？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    discardDeleteUndo();
                    Subtasks.delete(this, item);
                    render();
                })
                .create();
        FormKit.showStyled(this, dialog);
    }

    private int dp(float value) {
        return FormKit.dp(this, value);
    }
}
