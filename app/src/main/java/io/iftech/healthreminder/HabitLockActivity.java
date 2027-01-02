package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * 微习惯的「锁」：集中管理待解锁习惯。
 * 锁起来的习惯不会出现在任务页与首页；从入口进来可新建锁内习惯、把已有习惯锁进来，
 * 今日必做全部完成后可挑一个放到今日待完成（次日自动回到锁里）。
 */
public final class HabitLockActivity extends Activity {
    private LinearLayout lockedList;
    private LinearLayout availableList;
    private LinearLayout availableCard;
    private ScrollView scroll;
    private TextView statusView;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    private void render() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(12), dp(18), dp(16));
        root.setBackgroundColor(UiPalette.PAGE);
        setContentView(root);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 29, UiPalette.INK, false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(Color.WHITE, 14));
        back.setContentDescription("返回");
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView title = text("习惯的锁", 22, UiPalette.INK, true);
        title.setPadding(dp(12), 0, 0, 0);
        header.addView(title);
        root.addView(header);

        scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout intro = card();
        intro.setOrientation(LinearLayout.VERTICAL);
        intro.addView(text("锁起来的习惯不显示在任务页，也不计入今日待办", 14, UiPalette.INK, true));
        statusView = text("", 12, UiPalette.MUTED, false);
        statusView.setPadding(0, dp(6), 0, 0);
        intro.addView(statusView);
        body.addView(intro, cardParams());

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        TextView addLocked = pill("＋ 新建并锁上", UiPalette.ACCENT, Color.WHITE);
        addLocked.setOnClickListener(v -> addLockedHabit());
        TextView moveIn = pill("从已有习惯锁进来", UiPalette.ACCENT, UiPalette.ACCENT);
        moveIn.setOnClickListener(v -> scroll.smoothScrollTo(0, availableCard.getTop()));
        actions.addView(addLocked, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams moveParams = new LinearLayout.LayoutParams(0, -2, 1f);
        moveParams.leftMargin = dp(8);
        actions.addView(moveIn, moveParams);
        body.addView(actions, cardParams());

        body.addView(sectionLabel("锁里的习惯"), sectionParams());
        LinearLayout lockedCard = card();
        lockedCard.setOrientation(LinearLayout.VERTICAL);
        lockedList = new LinearLayout(lockedCard.getContext());
        lockedList.setOrientation(LinearLayout.VERTICAL);
        lockedCard.addView(lockedList);
        body.addView(lockedCard, cardParams());

        body.addView(sectionLabel("从已有微习惯里挑进来锁上"), sectionParams());
        availableCard = card();
        availableCard.setOrientation(LinearLayout.VERTICAL);
        availableList = new LinearLayout(availableCard.getContext());
        availableList.setOrientation(LinearLayout.VERTICAL);
        availableCard.addView(availableList);
        body.addView(availableCard, cardParams());

        refresh();
    }

    private void refresh() {
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        int unlocked = Habits.unlockedCountToday(this);
        if (unlocked > 0) {
            statusView.setText("今天已从锁里挑出 1 个；明天必做完成后可再挑");
        } else if (Habits.allRequiredDoneToday(this, dayStart)) {
            statusView.setText("今日必做已完成，可以点「挑到今天」解锁一个");
        } else {
            statusView.setText("完成今天全部必做微习惯后，才能从锁里挑一个到今日待完成");
        }
        lockedList.removeAllViews();
        List<Habits.Habit> locked = Habits.lockedHabits(this);
        if (locked.isEmpty()) {
            lockedList.addView(emptyRow("锁里还没有习惯，可以新建，或从下面挑进来"));
        }
        for (int i = 0; i < locked.size(); i++) {
            if (i > 0) lockedList.addView(divider());
            lockedList.addView(lockedRow(locked.get(i), dayStart));
        }

        availableList.removeAllViews();
        List<Habits.Habit> candidates = new java.util.ArrayList<>();
        for (Habits.Habit habit : Habits.all(this)) {
            if (!habit.locked) candidates.add(habit);
        }
        if (candidates.isEmpty()) {
            availableList.addView(emptyRow("所有微习惯都在锁里了"));
        }
        for (int i = 0; i < candidates.size(); i++) {
            if (i > 0) availableList.addView(divider());
            availableList.addView(candidateRow(candidates.get(i)));
        }
    }

    private View lockedRow(Habits.Habit habit, long dayStart) {
        LinearLayout row = rowShell();
        TextView name = text(habit.title, 14, UiPalette.INK, true);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

        boolean unlockedToday = Habits.isUnlockedToday(this, habit.id);
        if (unlockedToday) {
            TextView relock = pill("放回锁里", UiPalette.ACCENT, UiPalette.ACCENT);
            relock.setOnClickListener(v -> {
                Habits.relockToday(this, habit.id);
                refresh();
            });
            row.addView(relock);
        } else {
            TextView pick = pill(Habits.allRequiredDoneToday(this, dayStart)
                    ? "挑到今天" : "等必做完", UiPalette.SOFT, UiPalette.ACCENT);
            pick.setOnClickListener(v -> {
                if (Habits.unlockForToday(this, habit.id)) {
                    Toast.makeText(this, "「" + habit.title + "」已加入今日待完成",
                            Toast.LENGTH_SHORT).show();
                    refresh();
                } else if (!Habits.allRequiredDoneToday(this, dayStart)) {
                    Toast.makeText(this, "先完成今天的必做微习惯，才能从锁里挑一个",
                            Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "今天已经挑过一次，明天再来", Toast.LENGTH_SHORT).show();
                }
            });
            row.addView(pick);
        }

        TextView remove = text("移出锁", 12, UiPalette.MUTED, true);
        remove.setPadding(dp(8), dp(4), dp(2), dp(4));
        remove.setContentDescription("把「" + habit.title + "」移出锁，恢复为每日必做");
        remove.setOnClickListener(v -> {
            Habits.setLocked(this, habit.id, false);
            refresh();
        });
        row.addView(remove);
        return row;
    }

    private View candidateRow(Habits.Habit habit) {
        LinearLayout row = rowShell();
        row.addView(text(habit.title, 14, UiPalette.INK, false),
                new LinearLayout.LayoutParams(0, -2, 1f));
        TextView lock = pill("锁起来", UiPalette.SOFT, UiPalette.INK);
        Runnable doLock = () -> {
            Habits.setLocked(this, habit.id, true);
            Toast.makeText(this, "「" + habit.title + "」已锁起来，任务页不再显示",
                    Toast.LENGTH_SHORT).show();
            refresh();
        };
        lock.setOnClickListener(v -> doLock.run());
        row.addView(lock);
        row.setOnClickListener(v -> doLock.run());
        return row;
    }

    private void addLockedHabit() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(4));
        final android.widget.EditText input = FormKit.textInput(this, "比如：早起冥想、睡前拉伸", "");
        input.setTextSize(15);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("新建锁起来的习惯")
                .setMessage("建好后会直接放进锁里，不会出现在任务页")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("创建并锁上", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String title = input.getText().toString().trim();
                    if (title.isEmpty()) {
                        Toast.makeText(this, "先写个名字", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Habits.Habit habit = Habits.add(this, title);
                    Habits.setLocked(this, habit.id, true);
                    dialog.dismiss();
                    refresh();
                    Toast.makeText(this, "「" + title + "」已放进锁里", Toast.LENGTH_SHORT).show();
                }));
        FormKit.showStyled(this, dialog);
    }

    private LinearLayout rowShell() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        return row;
    }

    private TextView emptyRow(String label) {
        TextView view = text(label, 12, UiPalette.MUTED, false);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(12), dp(18), dp(12), dp(18));
        return view;
    }

    private View divider() {
        View line = new View(this);
        line.setBackgroundColor(UiPalette.BORDER);
        return line;
    }

    private TextView pill(String label, int bg, int fg) {
        TextView view = text(label, 12, fg, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(UiPalette.surface(bg));
        shape.setCornerRadius(dp(10));
        shape.setStroke(dp(1), UiPalette.BORDER);
        view.setBackground(shape);
        return view;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        card.setBackground(round(Color.WHITE, 16));
        card.setElevation(dp(1));
        return card;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        return p;
    }

    private LinearLayout.LayoutParams sectionParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(18);
        p.bottomMargin = dp(2);
        return p;
    }

    private TextView sectionLabel(String value) {
        TextView view = text(value, 13, UiPalette.MUTED, true);
        view.setPadding(dp(4), 0, 0, 0);
        return view;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(UiPalette.surface(color));
        shape.setCornerRadius(dp(radius));
        shape.setStroke(dp(1), UiPalette.BORDER);
        return shape;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
