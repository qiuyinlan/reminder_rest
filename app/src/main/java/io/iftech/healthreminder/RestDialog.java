package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** 休息霸屏编辑器：到时间 / 隔多久，以及每次霸屏多少分钟。 */
final class RestDialog {
    private RestDialog() { }

    static void show(final Activity activity, final ReminderSettings.Rule rule, final Runnable onSaved) {
        final Context ctx = activity;
        final List<Integer> points = new ArrayList<>(rule.timePointsSeconds);
        final boolean[] specific = {rule.specificTimeMode};

        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(ctx, 18), dp(ctx, 4), dp(ctx, 18), dp(ctx, 10));
        form.addView(FormKit.text(ctx, "休息霸屏", 16, UiPalette.INK, true));
        TextView hint = FormKit.text(ctx,
                "到点后自动用整屏挡住手机，直到本次霸屏结束。电话、桌面和系统设置始终放行；需开启系统无障碍里的应用休息提醒服务（和睡眠拦截共用）。",
                12, UiPalette.MUTED, false);
        hint.setLineSpacing(dp(ctx, 2), 1f);
        form.addView(hint);

        LinearLayout modes = FormKit.segmentGroup(ctx);
        TextView timesOption = FormKit.segmentOption(ctx, "到时间", specific[0]);
        TextView intervalOption = FormKit.segmentOption(ctx, "隔多久", !specific[0]);
        modes.addView(timesOption, new LinearLayout.LayoutParams(0, dp(ctx, 44), 1));
        modes.addView(intervalOption, new LinearLayout.LayoutParams(0, dp(ctx, 44), 1));
        LinearLayout.LayoutParams modesParams = new LinearLayout.LayoutParams(-1, -2);
        modesParams.topMargin = dp(ctx, 14);
        form.addView(modes, modesParams);

        LinearLayout timesSection = new LinearLayout(ctx);
        timesSection.setOrientation(LinearLayout.VERTICAL);
        timesSection.addView(FormKit.editorLabel(ctx, "什么时候休息", false));
        LinearLayout timesList = new LinearLayout(ctx);
        timesList.setOrientation(LinearLayout.VERTICAL);
        timesSection.addView(timesList);
        Button addPoint = FormKit.controlButton(ctx);
        addPoint.setText("＋ 添加时间");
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
                remove.setContentDescription("删除这个时间");
                remove.setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4));
                remove.setOnClickListener(v -> {
                    if (index < points.size()) points.remove(index);
                    renderTimes[0].run();
                });
                row.addView(remove);
                row.setOnClickListener(v -> WheelPicker.time(ctx, "休息时间", "确定", value, false, picked -> {
                    if (index < points.size()) points.set(index, picked);
                    renderTimes[0].run();
                }).show());
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, dp(ctx, 44));
                rowParams.bottomMargin = dp(ctx, 6);
                timesList.addView(row, rowParams);
            }
        };
        renderTimes[0].run();
        addPoint.setOnClickListener(v -> WheelPicker.time(ctx, "休息时间", "确定", 12 * 3600, false, picked -> {
            if (!points.contains(picked)) points.add(picked);
            renderTimes[0].run();
        }).show());

        LinearLayout intervalSection = new LinearLayout(ctx);
        intervalSection.setOrientation(LinearLayout.VERTICAL);
        intervalSection.addView(FormKit.editorLabel(ctx, "多久休息一次", false));
        LinearLayout intervalRow = new LinearLayout(ctx);
        intervalRow.setGravity(Gravity.CENTER_VERTICAL);
        intervalRow.addView(FormKit.text(ctx, "每隔", 15, UiPalette.INK, false));
        EditText intervalInput = FormKit.input(ctx, InputType.TYPE_CLASS_NUMBER);
        intervalInput.setHint("分钟");
        intervalInput.setSingleLine(true);
        intervalInput.setText(String.valueOf(Math.max(1, rule.intervalSeconds / 60)));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(0, dp(ctx, 48), 1);
        inputParams.leftMargin = dp(ctx, 8);
        inputParams.rightMargin = dp(ctx, 8);
        intervalRow.addView(intervalInput, inputParams);
        intervalRow.addView(FormKit.text(ctx, "分钟", 15, UiPalette.INK, false));
        intervalSection.addView(intervalRow);
        TextView intervalHint = FormKit.text(ctx,
                "全天循环；系统省电可能延迟，不保证精确到分钟。", 11, UiPalette.MUTED, false);
        intervalHint.setPadding(0, dp(ctx, 4), 0, 0);
        intervalSection.addView(intervalHint);
        form.addView(intervalSection);

        LinearLayout durationSection = new LinearLayout(ctx);
        durationSection.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams durationTop = new LinearLayout.LayoutParams(-1, -2);
        durationTop.topMargin = dp(ctx, 14);
        form.addView(durationSection, durationTop);
        durationSection.addView(FormKit.editorLabel(ctx, "每次霸屏多久", false));
        LinearLayout durationRow = new LinearLayout(ctx);
        durationRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText durationInput = FormKit.input(ctx, InputType.TYPE_CLASS_NUMBER);
        durationInput.setHint("分钟");
        durationInput.setSingleLine(true);
        durationInput.setText(String.valueOf(RestMode.durationMinutes(ctx, rule.id)));
        LinearLayout.LayoutParams durationInputParams = new LinearLayout.LayoutParams(0, dp(ctx, 48), 1);
        durationRow.addView(durationInput, durationInputParams);
        LinearLayout.LayoutParams unitParams = new LinearLayout.LayoutParams(-2, -2);
        unitParams.leftMargin = dp(ctx, 8);
        durationRow.addView(FormKit.text(ctx, "分钟", 15, UiPalette.INK, false), unitParams);
        durationSection.addView(durationRow);
        LinearLayout presets = new LinearLayout(ctx);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams presetsParams = new LinearLayout.LayoutParams(-1, -2);
        presetsParams.topMargin = dp(ctx, 8);
        durationSection.addView(presets, presetsParams);
        for (int minutes : new int[]{5, 10, 15, 30, 60}) {
            TextView chip = FormKit.text(ctx, minutes + " 分", 12, UiPalette.ACCENT, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6));
            chip.setBackground(FormKit.round(ctx, UiPalette.PALE, 10));
            chip.setOnClickListener(v -> durationInput.setText(String.valueOf(minutes)));
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(0, dp(ctx, 38), 1);
            chipParams.rightMargin = dp(ctx, 5);
            presets.addView(chip, chipParams);
        }
        TextView durationHint = FormKit.text(ctx,
                "1–180 分钟，到时间自动解除遮挡。", 11, UiPalette.MUTED, false);
        durationHint.setPadding(0, dp(ctx, 6), 0, 0);
        durationSection.addView(durationHint);

        Runnable updateMode = () -> {
            timesSection.setVisibility(specific[0] ? View.VISIBLE : View.GONE);
            intervalSection.setVisibility(specific[0] ? View.GONE : View.VISIBLE);
            FormKit.setSegmentSelected(timesOption, specific[0]);
            FormKit.setSegmentSelected(intervalOption, !specific[0]);
        };
        timesOption.setOnClickListener(v -> {
            specific[0] = true;
            updateMode.run();
        });
        intervalOption.setOnClickListener(v -> {
            specific[0] = false;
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
                .setTitle("休息")
                .setView(scroll)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    int duration = parseMinutes(durationInput.getText().toString());
                    if (duration < 1 || duration > 180) {
                        Toast.makeText(ctx, "每次霸屏需为 1–180 分钟", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ReminderSettings.Rule changed;
                    if (specific[0]) {
                        if (points.isEmpty()) {
                            Toast.makeText(ctx, "请至少添加一个休息时间", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        TreeSet<Integer> sorted = new TreeSet<>(points);
                        points.clear();
                        points.addAll(sorted);
                        changed = ReminderSettings.Rule.withSpecificTimes(
                                        rule.id, rule.title, 0, 0, 86400,
                                        points, 1, false, rule.enabled)
                                .withModule(ReminderSettings.MODULE_REST);
                    } else {
                        int minutes = parseMinutes(intervalInput.getText().toString());
                        if (minutes < 1 || minutes > 1440) {
                            Toast.makeText(ctx, "休息间隔需为 1–1440 分钟", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        changed = ReminderSettings.Rule.withIntervalSeconds(
                                        rule.id, rule.title, 0, 0, minutes * 60,
                                        1, false, rule.enabled)
                                .withModule(ReminderSettings.MODULE_REST);
                    }
                    changed = changed.withReminderMessage(rule.reminderMessage)
                            .withIcon(rule.icon)
                            .withOverlayArtwork(rule.overlayArtwork)
                            .withColor(rule.color);
                    RestMode.saveDurationMinutes(ctx, rule.id, duration);
                    ReminderSettings.saveRestRule(ctx, changed);
                    dialog.dismiss();
                    if (onSaved != null) onSaved.run();
                    Toast.makeText(ctx, "休息设置已保存", Toast.LENGTH_SHORT).show();
                }));
        FormKit.showStyled(activity, dialog);
    }

    private static int parseMinutes(String text) {
        try {
            return Integer.parseInt(text == null ? "" : text.trim());
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
