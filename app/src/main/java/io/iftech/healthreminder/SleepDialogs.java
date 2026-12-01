package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.TextView;

import java.util.Calendar;

/** 睡眠打分：滚轮 1–5 分，记完可以顺手补一句（不写也行）。 */
final class SleepDialogs {
    interface OnSaved { void onSaved(); }

    private SleepDialogs() { }

    static void showScore(final Activity activity, final OnSaved onSaved) {
        showScore(activity, Calendar.getInstance(), onSaved);
    }

    static void showScore(final Activity activity, final Calendar day, final OnSaved onSaved) {
        int current = SleepLog.score(activity, day);
        final int initial = current > 0 ? current : 3;

        final NumberPicker picker = WheelPicker.wheel(activity, SleepLog.MIN, SleepLog.MAX,
                initial, false);
        picker.setFormatter(value -> value + " 分");

        final TextView preview = new TextView(activity);
        preview.setGravity(Gravity.CENTER);
        preview.setTextSize(30);
        preview.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        preview.setTextColor(UiPalette.SLEEP_BLUE);
        preview.setText(describe(initial));

        LinearLayout wheelRow = new LinearLayout(activity);
        wheelRow.setGravity(Gravity.CENTER);
        wheelRow.addView(picker, new LinearLayout.LayoutParams(dp(activity, 150), dp(activity, 150)));

        picker.setOnValueChangedListener((p, oldValue, newValue) ->
                preview.setText(describe(newValue)));

        TextView hint = new TextView(activity);
        hint.setText("上下滑动，1 分很差，5 分睡得很好");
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
                .setTitle("睡眠打几分")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("记下", (dialog, which) -> {
                    SleepLog.setScore(activity, day, picker.getValue());
                    if (onSaved != null) onSaved.onSaved();
                    showNote(activity, day, onSaved);
                });
        if (current > 0) {
            builder.setNeutralButton("清除", (dialog, which) -> {
                SleepLog.clear(activity, day);
                if (onSaved != null) onSaved.onSaved();
            });
        }
        FormKit.showStyled(activity, builder.create());
    }

    /** 第二步：想记一句就写，不想记直接跳过。 */
    private static void showNote(final Activity activity, final Calendar day,
                                 final OnSaved onSaved) {
        final EditText input = FormKit.textInput(activity, "睡得好不好，随便写一句", SleepLog.note(activity, day));
        input.setMinLines(2);
        input.setMaxLines(5);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("要记一句吗")
                .setView(input)
                .setNegativeButton("跳过", null)
                .setPositiveButton("保存", (d, which) -> {
                    SleepLog.setNote(activity, day, input.getText().toString());
                    if (onSaved != null) onSaved.onSaved();
                })
                .create();
        FormKit.showStyled(activity, dialog);
        FormKit.focus(input);
    }

    private static String describe(int score) {
        switch (score) {
            case 1: return "1 分 · 很差";
            case 2: return "2 分 · 一般偏差";
            case 3: return "3 分 · 还行";
            case 4: return "4 分 · 不错";
            default: return "5 分 · 很好";
        }
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
