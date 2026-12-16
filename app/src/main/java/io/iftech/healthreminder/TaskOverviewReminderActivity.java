package io.iftech.healthreminder;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * 任务总览提醒页：进来就替主人随机抽一条今天还没做的任务，
 * 直接铺开在页面上勾；「换一个」再抽一条，抽到的那条被删了就自动换下一条。
 */
public final class TaskOverviewReminderActivity extends Activity {
    private int ruleId = -1;
    private LinearLayout listContainer;
    private TextView summary;
    private long dayStart;
    /** 当前抽到的任务 id；-1 表示还没抽 / 没有可抽的。 */
    private int pickedId = -1;
    private LinearLayout completionBar;
    private ReminderSettings.Rule completionTask;
    private final Random random = new Random();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        ruleId = getIntent().getIntExtra("rule_id", -1);
        dayStart = ReminderRecord.dayStart(System.currentTimeMillis());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(26), dp(20), dp(18));
        root.setBackgroundColor(UiPalette.PAGE);
        setContentView(root);

        summary = text("", 12, UiPalette.MUTED, false);
        summary.setGravity(Gravity.END);
        root.addView(summary, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(0, dp(14), 0, dp(6));
        scroll.addView(listContainer, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView close = actionButton("关闭", UiPalette.ACCENT, Color.WHITE);
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(-1, dp(50));
        closeParams.topMargin = dp(8);
        root.addView(close, closeParams);
        close.setOnClickListener(v -> dismissPage());

        TextView snooze = actionButton("稍后", UiPalette.SOFT, UiPalette.INK);
        LinearLayout.LayoutParams snoozeParams = new LinearLayout.LayoutParams(-1, dp(46));
        snoozeParams.topMargin = dp(10);
        root.addView(snooze, snoozeParams);
        snooze.setOnClickListener(v -> {
            ReminderScheduler.scheduleCustomSnooze(this, 10, "任务总览", ruleId);
            finish();
        });

        completionBar = buildCompletionBar();
        LinearLayout.LayoutParams completionParams = new LinearLayout.LayoutParams(-1, -2);
        completionParams.topMargin = dp(10);
        root.addView(completionBar, completionParams);

        renderTasks();
    }

    /** 今天任务是否全部完成；总览提醒看任务清单本身，不看任务的单独提醒开关。 */
    static boolean allTasksDone(android.content.Context context) {
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        for (ReminderSettings.Rule task : Tasks.today(context)) {
            if (!ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK, task.title, dayStart)) return false;
        }
        // 没有任务或全部已完成时，不再重复弹总览页。
        return true;
    }

    private void renderTasks() {
        listContainer.removeAllViews();
        // 只抽今天还没做的任务；总览看任务清单本身，不看任务的单独提醒开关。
        List<ReminderSettings.Rule> pool = pendingTasks();
        int total = Tasks.today(this).size();
        int doneCount = total - pool.size();
        summary.setText(total == 0 ? ""
                : String.format(Locale.getDefault(), "%d/%d", doneCount, total));

        ReminderSettings.Rule picked = null;
        for (ReminderSettings.Rule task : pool) {
            if (task.id == pickedId) { picked = task; break; }
        }
        if (picked == null && !pool.isEmpty()) {
            // 第一次进来，或者抽到的那条已经被删 / 已勾掉：自动换一条。
            picked = pool.get(random.nextInt(pool.size()));
            pickedId = picked.id;
        }
        if (picked == null) {
            pickedId = -1;
            TextView empty = text(total == 0 ? "今天没有任务" : "今天的任务都做完啦",
                    14, UiPalette.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(20), dp(30), dp(20), dp(30));
            listContainer.addView(empty, new LinearLayout.LayoutParams(-1, -2));
            return;
        }

        listContainer.addView(drawButton(pool.size() > 1));
        listContainer.addView(taskCard(picked));
        String hint = picked.title + " · 做完记得勾一下";
        TextView foot = text(hint, 12, UiPalette.MUTED, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(6), 0, 0);
        listContainer.addView(foot, new LinearLayout.LayoutParams(-1, -2));
    }

    /** 今天还没勾掉的任务。 */
    private List<ReminderSettings.Rule> pendingTasks() {
        List<ReminderSettings.Rule> pending = new ArrayList<>();
        for (ReminderSettings.Rule task : Tasks.today(this)) {
            if (!ReminderRecord.completedOn(this, ReminderSettings.MODULE_TASK, task.title, dayStart)) {
                pending.add(task);
            }
        }
        return pending;
    }

    /** 顶部「换一个」：从剩下的里面再抽一条，尽量不重复当前这条。 */
    private LinearLayout drawButton(boolean enabled) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(10);
        row.setLayoutParams(params);

        TextView label = text("今天给你抽到这条", 13, UiPalette.MUTED, false);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView draw = actionButton("换一个", UiPalette.SOFT, UiPalette.INK);
        draw.setEnabled(enabled);
        draw.setAlpha(enabled ? 1f : 0.4f);
        draw.setOnClickListener(v -> {
            List<ReminderSettings.Rule> pool = pendingTasks();
            if (pool.size() <= 1) return;
            ReminderSettings.Rule next;
            do {
                next = pool.get(random.nextInt(pool.size()));
            } while (next.id == pickedId);
            pickedId = next.id;
            renderTasks();
        });
        row.addView(draw, new LinearLayout.LayoutParams(dp(76), dp(32)));
        return row;
    }

    /** 抽到的那条：按任务页的样式铺开，点一下就能勾。 */
    private LinearLayout taskCard(ReminderSettings.Rule task) {
        boolean done = ReminderRecord.completedOn(this, ReminderSettings.MODULE_TASK, task.title, dayStart);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(round(Color.WHITE, 18));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(6);
        card.setLayoutParams(params);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(head);

        TextView box = text(done ? "✓" : "", 15, Color.WHITE, true);
        box.setGravity(Gravity.CENTER);
        box.setBackground(round(done ? UiPalette.ACCENT : 0x00000000, 8));
        head.addView(box, new LinearLayout.LayoutParams(dp(28), dp(28)));

        TextView name = text(task.title, 19, done ? UiPalette.MUTED : UiPalette.INK, true);
        if (done) name.setPaintFlags(name.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.leftMargin = dp(14);
        head.addView(name, nameParams);

        String hint = task.isOnceSchedule() ? "今天一次"
                : task.specificTimeMode ? "固定时间 · " + timeText(task) : "每 " + intervalText(task) + " 一次";
        TextView hintView = text(hint, 12, UiPalette.MUTED, false);
        hintView.setPadding(dp(42), dp(6), 0, 0);
        card.addView(hintView);
        card.setOnClickListener(v -> toggle(task, done));
        return card;
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (completionBar != null && completionBar.getVisibility() == android.view.View.VISIBLE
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
        bar.setBackground(round(UiPalette.SURFACE, 16));
        bar.setElevation(dp(6));
        bar.setVisibility(android.view.View.GONE);

        TextView note = text("记一笔", 13, UiPalette.ACCENT, true);
        note.setGravity(Gravity.CENTER);
        note.setPadding(dp(14), dp(8), dp(14), dp(8));
        note.setBackground(round(UiPalette.PALE, 12));
        note.setOnClickListener(v -> openCompletionNote());
        bar.addView(note);

        android.view.View spacer = new android.view.View(this);
        bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView undo = text("撤回任务", 13, UiPalette.WARN, true);
        undo.setGravity(Gravity.CENTER);
        undo.setPadding(dp(14), dp(8), dp(14), dp(8));
        undo.setBackground(round(UiPalette.WARN_SOFT, 12));
        undo.setOnClickListener(v -> undoLastCompletion());
        bar.addView(undo);
        return bar;
    }

    private void showCompletionBar(ReminderSettings.Rule task) {
        if (completionBar == null || task == null) return;
        completionTask = task;
        completionBar.setVisibility(android.view.View.VISIBLE);
        completionBar.setAlpha(0f);
        completionBar.animate().alpha(1f).setDuration(140).start();
    }

    private void hideCompletionBar() {
        if (completionBar != null) completionBar.setVisibility(android.view.View.GONE);
        completionTask = null;
    }

    private void openCompletionNote() {
        final ReminderSettings.Rule task = completionTask;
        if (task == null) return;
        final long noteDay = dayStart;
        final android.widget.EditText input = FormKit.textInput(this,
                "比如：做到哪了、卡在哪、下次怎么接上", TaskNotes.get(this, task.id, noteDay));
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(6), dp(20), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));
        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("记一笔 · " + task.title)
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        final boolean[] saved = {false};
        dialog.setOnDismissListener(ignored -> {
            if (!saved[0]) hideCompletionBar();
        });
        dialog.setOnShowListener(ignored -> dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String note = input.getText() == null ? "" : input.getText().toString().trim();
                    if (note.isEmpty()) {
                        android.widget.Toast.makeText(this, "写一句再保存",
                                android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    TaskNotes.save(this, task.id, noteDay, note);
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
        hideCompletionBar();
        if (task == null) return;
        toggle(task, true);
    }

    private void toggle(ReminderSettings.Rule task, boolean done) {
        if (done) {
            ReminderRecord.deleteCompletion(this, ReminderSettings.MODULE_TASK, task.title, dayStart);
            ReminderSettings.unmarkCompleted(this, task.id);
            hideCompletionBar();
        } else {
            long now = System.currentTimeMillis();
            ReminderRecord.finish(this, java.util.UUID.randomUUID().toString(), task.title,
                    ReminderRecord.KIND_DONE, now, now, "总览页勾选", ReminderSettings.MODULE_TASK);
            ReminderSettings.markCompleted(this, task.id, Math.max(1, task.dailyTarget));
            showCompletionBar(task);
        }
        renderTasks();
    }

    private void dismissPage() {
        // 只有「今天该做且还开着提醒」的任务会影响是否继续提醒
        if (ruleId >= 0 && !allTasksDone(this)) ReminderScheduler.scheduleNext(this, ruleId);
        finish();
    }

    private String timeText(ReminderSettings.Rule rule) {
        List<Integer> points = rule.timePointsSeconds;
        if (points.isEmpty()) return "--:--";
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < points.size(); i++) {
            if (i > 0) text.append("、");
            int point = points.get(i);
            text.append(String.format(Locale.getDefault(), "%02d:%02d", point / 3600, (point % 3600) / 60));
        }
        return text.toString();
    }

    private String intervalText(ReminderSettings.Rule rule) {
        int minutes = Math.max(1, rule.intervalSeconds / 60);
        if (minutes < 60) return minutes + " 分钟";
        int hours = minutes / 60;
        int rest = minutes % 60;
        return rest == 0 ? hours + " 小时" : hours + " 小时 " + rest + " 分钟";
    }

    private TextView actionButton(String label, int background, int textColor) {
        TextView view = text(label, 16, textColor, true);
        view.setGravity(Gravity.CENTER);
        view.setBackground(round(background, 16));
        return view;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
