package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** 微习惯、事项和任务共用的「单独提醒」编辑器：具体时间点或每隔 N 分钟。 */
final class SingleReminderDialog {
    private static final int KIND_BODY = 0;
    private static final int KIND_HABIT = 1;
    private static final int KIND_TASK = 2;

    private SingleReminderDialog() { }

    static void showBody(Activity activity, ReminderSettings.Rule rule, Runnable onSaved) {
        show(activity, rule.title, SingleReminder.loadBodyForDialog(activity, rule.id),
                KIND_BODY, rule.id, null, false, onSaved);
    }

    static void showHabit(Activity activity, Habits.Habit habit, Runnable onSaved) {
        show(activity, habit.title, SingleReminder.loadHabitForDialog(activity, habit.id),
                KIND_HABIT, habit.id, habit, false, onSaved);
    }

    static void showTask(Activity activity, ReminderSettings.Rule task, Runnable onSaved) {
        show(activity, task.title, SingleReminder.loadTaskForDialog(activity, task),
                KIND_TASK, task.id, null, task.isOnceSchedule(), onSaved);
    }

    private static void show(final Activity activity, final String ownerTitle,
                             final SingleReminder.Spec spec, final int kind,
                             final int ownerId, final Habits.Habit habit, final boolean oneOff,
                             final Runnable onSaved) {
        final Context ctx = activity;
        final List<Integer> points = spec.timePointsSeconds;
        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(ctx, 18), dp(ctx, 4), dp(ctx, 18), dp(ctx, 10));

        form.addView(FormKit.text(ctx, ownerTitle, 16, UiPalette.INK, true));
        Switch enable = new Switch(ctx);
        enable.setText("开启单独提醒");
        enable.setTextColor(UiPalette.INK);
        enable.setTextSize(15);
        enable.setChecked(spec.enabled);
        LinearLayout.LayoutParams enableParams = new LinearLayout.LayoutParams(-1, dp(ctx, 48));
        enableParams.topMargin = dp(ctx, 4);
        form.addView(enable, enableParams);
        String hintText;
        if (kind == KIND_HABIT) {
            hintText = "开启后按下面的时间提醒打卡；关闭后不再单独提醒。";
        } else if (kind == KIND_TASK) {
            hintText = oneOff
                    ? "开启后只在任务当天按下面的时间提醒，原提醒暂不响；关闭后恢复原提醒时间。"
                    : "开启后按下面的时间提醒，任务原提醒暂不响；关闭后恢复原提醒时间。";
        } else {
            hintText = "开启后按下面的时间提醒，事项原提醒暂不响；关闭后恢复原提醒时间。";
        }
        TextView hint = FormKit.text(ctx, hintText, 12, UiPalette.MUTED, false);
        hint.setLineSpacing(dp(ctx, 2), 1f);
        form.addView(hint);

        LinearLayout modes = FormKit.segmentGroup(ctx);
        TextView timesOption = FormKit.segmentOption(ctx, "指定时间点", spec.specificTimeMode);
        TextView intervalOption = FormKit.segmentOption(ctx, "每隔 N 分钟", !spec.specificTimeMode);
        modes.addView(timesOption, new LinearLayout.LayoutParams(0, dp(ctx, 44), 1));
        modes.addView(intervalOption, new LinearLayout.LayoutParams(0, dp(ctx, 44), 1));
        LinearLayout.LayoutParams modesParams = new LinearLayout.LayoutParams(-1, -2);
        modesParams.topMargin = dp(ctx, 14);
        form.addView(modes, modesParams);

        LinearLayout timesSection = new LinearLayout(ctx);
        timesSection.setOrientation(LinearLayout.VERTICAL);
        timesSection.addView(FormKit.editorLabel(ctx, "提醒时间", false));
        LinearLayout timesList = new LinearLayout(ctx);
        timesList.setOrientation(LinearLayout.VERTICAL);
        timesSection.addView(timesList);
        Button addPoint = FormKit.controlButton(ctx);
        addPoint.setText("＋ 添加时间点");
        timesSection.addView(addPoint);
        form.addView(timesSection);

        final Runnable[] renderTimes = new Runnable[1];
        renderTimes[0] = () -> {
            timesList.removeAllViews();
            for (int i = 0; i < points.size(); i++) {
                final int index = i;
                final int value = points.get(i);
                LinearLayout row = new LinearLayout(ctx);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6));
                row.setBackground(FormKit.round(ctx, UiPalette.SOFT, 10));
                row.addView(FormKit.text(ctx, MainActivity.clock(value / 60), 15, UiPalette.INK, true),
                        new LinearLayout.LayoutParams(0, -2, 1));
                TextView remove = FormKit.text(ctx, "×", 18, UiPalette.MUTED, true);
                remove.setGravity(Gravity.CENTER);
                remove.setContentDescription("删除这个时间点");
                remove.setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4));
                remove.setOnClickListener(v -> {
                    if (index < points.size()) points.remove(index);
                    renderTimes[0].run();
                });
                row.addView(remove);
                row.setOnClickListener(v -> {
                    WheelPicker.time(ctx, "提醒时间", "确定", value, false, picked -> {
                        if (index < points.size()) points.set(index, picked);
                        renderTimes[0].run();
                    }).show();
                });
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, dp(ctx, 44));
                rowParams.bottomMargin = dp(ctx, 6);
                timesList.addView(row, rowParams);
            }
        };
        renderTimes[0].run();
        addPoint.setOnClickListener(v -> WheelPicker.time(ctx, "提醒时间", "确定", 9 * 3600,
                false, picked -> {
                    if (!points.contains(picked)) points.add(picked);
                    renderTimes[0].run();
                }).show());

        LinearLayout intervalSection = new LinearLayout(ctx);
        intervalSection.setOrientation(LinearLayout.VERTICAL);
        intervalSection.addView(FormKit.editorLabel(ctx, "提醒间隔", false));
        LinearLayout intervalRow = new LinearLayout(ctx);
        intervalRow.setGravity(Gravity.CENTER_VERTICAL);
        intervalRow.addView(FormKit.text(ctx, "每隔", 15, UiPalette.INK, false));
        EditText minutesInput = FormKit.input(ctx, InputType.TYPE_CLASS_NUMBER);
        minutesInput.setHint("分钟");
        minutesInput.setSingleLine(true);
        minutesInput.setText(String.valueOf(Math.max(1, spec.intervalSeconds / 60)));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(0, dp(ctx, 48), 1);
        inputParams.leftMargin = dp(ctx, 8);
        inputParams.rightMargin = dp(ctx, 8);
        intervalRow.addView(minutesInput, inputParams);
        intervalRow.addView(FormKit.text(ctx, "分钟", 15, UiPalette.INK, false));
        intervalSection.addView(intervalRow);
        TextView intervalHint = FormKit.text(ctx,
                kind == KIND_TASK && oneOff
                        ? "只在任务当天循环；系统省电可能延迟，不保证精确到分钟。"
                        : "全天循环；系统省电可能延迟，不保证精确到分钟。",
                11, UiPalette.MUTED, false);
        intervalHint.setPadding(0, dp(ctx, 6), 0, 0);
        intervalSection.addView(intervalHint);
        form.addView(intervalSection);

        Runnable updateMode = () -> {
            timesSection.setVisibility(spec.specificTimeMode ? View.VISIBLE : View.GONE);
            intervalSection.setVisibility(spec.specificTimeMode ? View.GONE : View.VISIBLE);
            FormKit.setSegmentSelected(timesOption, spec.specificTimeMode);
            FormKit.setSegmentSelected(intervalOption, !spec.specificTimeMode);
        };
        timesOption.setOnClickListener(v -> {
            spec.specificTimeMode = true;
            updateMode.run();
        });
        intervalOption.setOnClickListener(v -> {
            spec.specificTimeMode = false;
            updateMode.run();
        });
        updateMode.run();

        final int maxHeight = Math.min(dp(ctx, 520),
                ctx.getResources().getDisplayMetrics().heightPixels - dp(ctx, 220));
        ScrollView scroll = new ScrollView(ctx) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int available = Math.max(dp(ctx, 300), maxHeight);
                int size = MeasureSpec.getSize(heightMeasureSpec);
                int constrained = size == 0 ? available : Math.min(size, available);
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(constrained, MeasureSpec.AT_MOST));
            }
        };
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(form, new ScrollView.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle("单独提醒")
                .setView(scroll)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    spec.enabled = enable.isChecked();
                    if (spec.enabled && spec.specificTimeMode && points.isEmpty()) {
                        Toast.makeText(ctx, "请至少添加一个提醒时间", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (!spec.specificTimeMode) {
                        int seconds = SingleReminder.intervalSecondsFromMinutes(minutesInput.getText().toString());
                        if (seconds < 0) {
                            if (spec.enabled) {
                                Toast.makeText(ctx, "间隔需为 1–1440 分钟", Toast.LENGTH_SHORT).show();
                                return;
                            }
                        } else {
                            spec.intervalSeconds = seconds;
                        }
                    }
                    spec.sortAndDedup();
                    if (kind == KIND_HABIT) SingleReminder.saveHabit(ctx, habit, spec);
                    else if (kind == KIND_TASK) SingleReminder.saveTask(ctx, ownerId, spec);
                    else SingleReminder.saveBody(ctx, ownerId, spec);
                    dialog.dismiss();
                    if (onSaved != null) onSaved.run();
                    Toast.makeText(ctx, spec.enabled ? "单独提醒已保存" : "已关闭单独提醒",
                            Toast.LENGTH_SHORT).show();
                }));
        FormKit.showStyled(activity, dialog);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
