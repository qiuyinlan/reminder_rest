package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** 吃甜的：点小蛋糕时记下今天吃了什么。 */
final class SweetDialogs {
    interface OnSaved { void onSaved(); }

    private SweetDialogs() { }

    static void showToday(final Activity activity, final OnSaved onSaved) {
        final Calendar day = Calendar.getInstance();
        List<SweetLog.Entry> today = SweetLog.entries(activity, day);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(FormKit.dp(activity, 20), FormKit.dp(activity, 6),
                FormKit.dp(activity, 20), 0);

        if (!today.isEmpty()) {
            TextView summary = FormKit.text(activity, "今天已经记了：", 12, UiPalette.MUTED, true);
            box.addView(summary);
            SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.CHINA);
            for (SweetLog.Entry entry : today) {
                String time = entry.at > 0 ? clock.format(new java.util.Date(entry.at)) : "补记";
                TextView line = FormKit.text(activity, time + "  " + entry.text, 14, UiPalette.INK, false);
                line.setPadding(0, FormKit.dp(activity, 5), 0, 0);
                line.setMaxLines(1);
                line.setEllipsize(android.text.TextUtils.TruncateAt.END);
                box.addView(line);
            }
            TextView gap = new TextView(activity);
            gap.setHeight(FormKit.dp(activity, 8));
            box.addView(gap);
        }

        final EditText input = FormKit.textInput(activity, "比如：一块蛋糕、一杯奶茶", "");
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, -2);
        inputParams.topMargin = FormKit.dp(activity, today.isEmpty() ? 4 : 0);
        box.addView(input, inputParams);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(today.isEmpty() ? "今天吃甜的了吗？" : "再记一样甜的")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("记下", null)
                .create();
        dialog.setOnShowListener(ignored ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String value = input.getText() == null ? "" : input.getText().toString().trim();
                    if (value.isEmpty()) {
                        Toast.makeText(activity, "写一句吃了什么", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    SweetLog.add(activity, day, value);
                    dialog.dismiss();
                    if (onSaved != null) onSaved.onSaved();
                }));
        FormKit.showStyled(activity, dialog);
    }

    /** 统计页点某一条：改文字，也可以删掉。 */
    static void edit(final Activity activity, final Calendar day, final SweetLog.Entry entry,
                     final OnSaved onSaved) {
        final EditText input = FormKit.textInput(activity, "吃了什么甜的", entry.text);
        LinearLayout box = new LinearLayout(activity);
        box.setPadding(FormKit.dp(activity, 20), FormKit.dp(activity, 6),
                FormKit.dp(activity, 20), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("改一下这条甜的")
                .setView(box)
                .setNegativeButton("取消", null)
                .setNeutralButton("删除", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String value = input.getText() == null ? "" : input.getText().toString().trim();
                if (value.isEmpty()) {
                    Toast.makeText(activity, "写一句吃了什么", Toast.LENGTH_SHORT).show();
                    return;
                }
                SweetLog.update(activity, day, entry, value);
                dialog.dismiss();
                if (onSaved != null) onSaved.onSaved();
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                SweetLog.remove(activity, day, entry);
                dialog.dismiss();
                if (onSaved != null) onSaved.onSaved();
            });
        });
        FormKit.showStyled(activity, dialog);
    }
}
