package io.iftech.healthreminder;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/** 整月日历选择器：点日期栏弹出，直接在一整张月历上选哪天。 */
final class CalendarPicker {
    interface OnDay { void onDay(Calendar day); }

    private CalendarPicker() { }

    static void show(Context context, Calendar initial, final OnDay onDay) {
        final Calendar shown = (Calendar) (initial == null ? Calendar.getInstance() : initial).clone();
        shown.set(Calendar.DAY_OF_MONTH, 1);
        final Calendar selected = (Calendar) (initial == null ? Calendar.getInstance() : initial).clone();

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(context, 18), dp(context, 4), dp(context, 18), dp(context, 8));

        LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView previous = FormKit.text(context, "‹", 26, UiPalette.ACCENT, true);
        previous.setGravity(Gravity.CENTER);
        previous.setPadding(0, 0, 0, dp(context, 2));
        TextView next = FormKit.text(context, "›", 26, UiPalette.ACCENT, true);
        next.setGravity(Gravity.CENTER);
        next.setPadding(0, 0, 0, dp(context, 2));
        final TextView monthLabel = FormKit.text(context, "", 16, UiPalette.INK, true);
        monthLabel.setGravity(Gravity.CENTER);
        head.addView(previous, new LinearLayout.LayoutParams(dp(context, 42), dp(context, 42)));
        head.addView(monthLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(next, new LinearLayout.LayoutParams(dp(context, 42), dp(context, 42)));
        content.addView(head);

        LinearLayout week = new LinearLayout(context);
        String[] names = {"日", "一", "二", "三", "四", "五", "六"};
        for (String name : names) {
            TextView cell = FormKit.text(context, name, 11, UiPalette.MUTED, false);
            cell.setGravity(Gravity.CENTER);
            week.addView(cell, new LinearLayout.LayoutParams(0, dp(context, 28), 1f));
        }
        content.addView(week);

        final LinearLayout grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        content.addView(grid);

        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle("选择日期")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("今天", null)
                .create();

        final Runnable render = () -> {
            grid.removeAllViews();
            monthLabel.setText(new SimpleDateFormat("yyyy年M月", Locale.CHINA).format(shown.getTime()));
            Calendar cursor = (Calendar) shown.clone();
            int offset = cursor.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY;
            cursor.add(Calendar.DAY_OF_MONTH, -offset);
            for (int w = 0; w < 6; w++) {
                LinearLayout row = new LinearLayout(context);
                for (int d = 0; d < 7; d++) {
                    final Calendar date = (Calendar) cursor.clone();
                    boolean inMonth = date.get(Calendar.MONTH) == shown.get(Calendar.MONTH);
                    TextView cell = FormKit.text(context,
                            String.valueOf(date.get(Calendar.DAY_OF_MONTH)), 13,
                            inMonth ? UiPalette.INK : UiPalette.DISABLED, false);
                    cell.setGravity(Gravity.CENTER);
                    if (sameDay(date, selected)) {
                        GradientDrawable fill = FormKit.round(context, UiPalette.ACCENT, 18);
                        cell.setBackground(fill);
                        cell.setTextColor(Color.WHITE);
                        cell.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    } else if (sameDay(date, Calendar.getInstance())) {
                        GradientDrawable ring = FormKit.round(context, Color.TRANSPARENT, 18);
                        ring.setStroke(dp(context, 1), UiPalette.ACCENT);
                        cell.setBackground(ring);
                    }
                    cell.setOnClickListener(v -> {
                        onDay.onDay(date);
                        dialog.dismiss();
                    });
                    row.addView(cell, new LinearLayout.LayoutParams(0, dp(context, 38), 1f));
                    cursor.add(Calendar.DAY_OF_MONTH, 1);
                }
                grid.addView(row);
            }
        };
        previous.setOnClickListener(v -> {
            shown.add(Calendar.MONTH, -1);
            render.run();
        });
        next.setOnClickListener(v -> {
            shown.add(Calendar.MONTH, 1);
            render.run();
        });
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                onDay.onDay(Calendar.getInstance());
                dialog.dismiss();
            });
        });
        render.run();
        FormKit.showStyled(context, dialog);
    }

    private static boolean sameDay(Calendar first, Calendar second) {
        return first.get(Calendar.YEAR) == second.get(Calendar.YEAR)
                && first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR);
    }

    private static int dp(Context context, int value) {
        return FormKit.dp(context, value);
    }
}
