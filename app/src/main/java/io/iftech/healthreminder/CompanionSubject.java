package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

final class CompanionSubject {
    static final String TITLE = "subject_title";
    static final String SOURCE = "subject_source";
    static final String COLOR = "subject_color";
    static final CompanionSubject EMPTY = new CompanionSubject("", -1, -1);

    final String title;
    final int source;
    final int color;

    CompanionSubject(String title, int source, int color) {
        this.title = title == null ? "" : title.trim();
        this.source = source;
        this.color = color;
    }

    interface Picked { void onPicked(CompanionSubject value); }

    String label() {
        return title.isEmpty() ? "选择待办或填写事项" : title;
    }

    Intent put(Intent intent) {
        return intent.putExtra(TITLE, title).putExtra(SOURCE, source).putExtra(COLOR, color);
    }

    static CompanionSubject read(Intent intent) {
        return new CompanionSubject(intent.getStringExtra(TITLE),
                intent.getIntExtra(SOURCE, -1), intent.getIntExtra(COLOR, -1));
    }

    static void choose(Activity activity, CompanionSubject initial, Picked picked) {
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4));
        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(panel);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("专注事项")
                .setView(scroll).setNegativeButton("取消", null).create();

        java.util.Set<Integer> todayIds = new java.util.HashSet<>();
        List<CompanionSubject> today = new ArrayList<>();
        List<CompanionSubject> other = new ArrayList<>();
        List<CompanionSubject> habits = new ArrayList<>();
        long day = ReminderRecord.dayStart(System.currentTimeMillis());
        for (ReminderSettings.Rule task : FocusStore.withoutIdeas(activity, Tasks.today(activity))) {
            todayIds.add(task.id);
            if (taskDone(activity, task, day) || task.title.trim().isEmpty()) continue;
            today.add(fromTask(task));
        }
        for (ReminderSettings.Rule task : FocusStore.withoutIdeas(activity, Tasks.all(activity))) {
            if (todayIds.contains(task.id) || task.title.trim().isEmpty()) continue;
            if (task.isOnceSchedule() && taskDone(activity, task, ReminderRecord.dayStart(task.onceAt))) continue;
            if (Tasks.isLegacyQuickTask(task) && Tasks.completedBefore(activity, task, day)) continue;
            if (taskDone(activity, task, day)) continue;
            other.add(fromTask(task));
        }
        for (Habits.Habit habit : Habits.todayScheduled(activity)) {
            if (!Habits.isCompletedToday(activity, habit.id, day) && !habit.title.trim().isEmpty()) {
                habits.add(new CompanionSubject(habit.title, Habits.parentId(habit.id), habit.color));
            }
        }

        if (today.isEmpty() && other.isEmpty() && habits.isEmpty()) {
            panel.addView(section(activity, "当前没有未完成的事项"));
        }
        addGroup(activity, panel, dialog, "今日待办", today, initial, picked);
        addGroup(activity, panel, dialog, "微习惯", habits, initial, picked);
        addGroup(activity, panel, dialog, "其他日期", other, initial, picked);
        panel.addView(section(activity, "手动输入"));
        panel.addView(option(activity, "自己填写", false, () -> {
            dialog.dismiss();
            EditText input = FormKit.textInput(activity, "想专注做什么？", initial.title);
            LinearLayout box = new LinearLayout(activity);
            box.setPadding(dp(activity, 18), dp(activity, 10), dp(activity, 18), 0);
            box.addView(input, new LinearLayout.LayoutParams(-1, -2));
            FormKit.showStyled(activity, new AlertDialog.Builder(activity)
                    .setTitle("填写事项").setView(box).setNegativeButton("取消", null)
                    .setPositiveButton("确定", (d, w) -> picked.onPicked(
                            new CompanionSubject(input.getText().toString(), -1, -1))).create());
        }));
        panel.addView(option(activity, "留空", false, () -> {
            dialog.dismiss();
            picked.onPicked(EMPTY);
        }));
        FormKit.showStyled(activity, dialog);
    }

    private static CompanionSubject fromTask(ReminderSettings.Rule task) {
        return new CompanionSubject(task.title, task.id, task.color);
    }

    private static boolean taskDone(Activity activity, ReminderSettings.Rule task, long day) {
        return ReminderSettings.completedAt(activity, task.id, day) > 0
                || ReminderRecord.completedOn(activity, ReminderSettings.MODULE_TASK, task.title, day);
    }

    private static void addGroup(Activity activity, LinearLayout list, AlertDialog dialog,
                                 String title, List<CompanionSubject> items, CompanionSubject initial,
                                 Picked picked) {
        if (items.isEmpty()) return;
        list.addView(section(activity, title));
        for (CompanionSubject item : items) {
            boolean selected = item.source == initial.source;
            list.addView(option(activity, item.title, selected, () -> {
                dialog.dismiss();
                picked.onPicked(item);
            }));
        }
    }

    private static android.widget.TextView section(Activity activity, String title) {
        android.widget.TextView label = FormKit.text(activity, title, 12, UiPalette.MUTED, true);
        label.setPadding(dp(activity, 12), dp(activity, 10), 0, dp(activity, 5));
        FormKit.heading(label);
        return label;
    }

    private static android.widget.TextView option(Activity activity, String title, boolean selected,
                                                   Runnable click) {
        android.widget.TextView row = FormKit.text(activity, title, 15,
                selected ? UiPalette.ACCENT : UiPalette.INK, selected);
        row.setMinHeight(dp(activity, 48));
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
        row.setSelected(selected);
        FormKit.pressFeedback(row, 10);
        row.setOnClickListener(v -> click.run());
        return row;
    }

    private static int dp(Activity activity, int value) { return FormKit.dp(activity, value); }
}
