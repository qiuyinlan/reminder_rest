package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Calendar;

/** 喝水滚轮：0–1000ml 滑动选，每次从 0 开始。 */
final class WaterDialogs {
    interface OnSaved { void onSaved(); }

    private interface PickerAction { void onPicked(int ml); }

    private WaterDialogs() { }

    static void showAmount(final Activity activity, final OnSaved onSaved) {
        showPicker(activity, "喝了多少水", 0, "上下滑动，一次记 0–1000ml",
                "记下", ml -> WaterLog.add(activity, ml), null, onSaved);
    }

    /** 统计页点某一条：改量，也可以删掉。 */
    static void edit(final Activity activity, Calendar day, final WaterLog.Entry entry,
                     final OnSaved onSaved) {
        showPicker(activity, "改一下喝了多少", entry.ml, "上下滑动，改这一次的量", "保存",
                ml -> WaterLog.update(activity, day, entry, ml),
                () -> WaterLog.remove(activity, day, entry), onSaved);
    }

    private static void showPicker(final Activity activity, String title, int initialMl,
                                   String hintText, String positiveLabel,
                                   final PickerAction action, final Runnable onDelete,
                                   final OnSaved onSaved) {
        int safeInitial = Math.max(WaterLog.MIN_ML,
                Math.min(WaterLog.MAX_ML, initialMl / WaterLog.STEP_ML * WaterLog.STEP_ML));
        final NumberPicker picker = WheelPicker.wheel(activity,
                WaterLog.MIN_ML / WaterLog.STEP_ML, WaterLog.MAX_ML / WaterLog.STEP_ML,
                safeInitial / WaterLog.STEP_ML, false);
        picker.setFormatter(value -> (value * WaterLog.STEP_ML) + " ml");

        final TextView preview = new TextView(activity);
        preview.setGravity(Gravity.CENTER);
        preview.setTextSize(28);
        preview.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        preview.setTextColor(UiPalette.ACCENT);
        preview.setText(safeInitial + " ml");

        LinearLayout wheelRow = new LinearLayout(activity);
        wheelRow.setGravity(Gravity.CENTER);
        wheelRow.addView(picker, new LinearLayout.LayoutParams(dp(activity, 150), dp(activity, 150)));

        picker.setOnValueChangedListener((p, oldValue, newValue) ->
                preview.setText((newValue * WaterLog.STEP_ML) + " ml"));

        TextView hint = new TextView(activity);
        hint.setText(hintText);
        hint.setTextSize(12);
        hint.setTextColor(UiPalette.MUTED);
        hint.setGravity(Gravity.CENTER);

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(activity, 18), dp(activity, 8), dp(activity, 18), dp(activity, 4));
        content.addView(preview, new LinearLayout.LayoutParams(-1, -2));
        content.addView(wheelRow, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
        hintParams.topMargin = dp(activity, 4);
        content.addView(hint, hintParams);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton(positiveLabel, null);
        if (onDelete != null) builder.setNeutralButton("删除", null);
        final AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                int ml = picker.getValue() * WaterLog.STEP_ML;
                if (ml <= 0) {
                    Toast.makeText(activity, "先选一下喝了多少", Toast.LENGTH_SHORT).show();
                    return;
                }
                action.onPicked(ml);
                Toast.makeText(activity, "记下 " + ml + " ml", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                if (onSaved != null) onSaved.onSaved();
            });
            if (onDelete != null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                    onDelete.run();
                    dialog.dismiss();
                    if (onSaved != null) onSaved.onSaved();
                });
            }
            WheelPicker.styleDialog(activity, dialog);
        });
        dialog.show();
    }

    private static int dp(Activity activity, int value) {
        return FormKit.dp(activity, value);
    }
}
