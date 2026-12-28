package io.iftech.healthreminder;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/** Compact date, hour and minute wheels embedded in the entry editor. */
final class TimelineTimeWheel extends LinearLayout {
    private static final int CENTER = 370;
    private final Calendar anchor = Calendar.getInstance();
    private final NumberPicker days;
    private final NumberPicker hours;
    private final NumberPicker minutes;
    private final TextView label;
    private final TextView dateLabel;
    private final LinearLayout shortcuts;
    private final SimpleDateFormat shortDate = new SimpleDateFormat("M/d", Locale.CHINA);
    private final SimpleDateFormat fullDate = new SimpleDateFormat("M月d日", Locale.CHINA);
    private long value;
    private Runnable changed;
    private NumberPicker.OnValueChangeListener valueListener;

    TimelineTimeWheel(Context context, String title, long initial) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(6), dp(6), dp(6), dp(6));
        setBackground(FormKit.round(context,
                UiPalette.blend(UiPalette.SURFACE, UiPalette.PALE, 0.42f), 12));
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        addView(header, new LayoutParams(-1, -2));
        label = FormKit.text(context, title, 12, UiPalette.MUTED, true);
        header.addView(label, new LayoutParams(-2, -2));
        shortcuts = new LinearLayout(context);
        shortcuts.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        header.addView(shortcuts, new LayoutParams(0, -2, 1));

        dateLabel = FormKit.text(context, "", 11, UiPalette.ACCENT, true);
        dateLabel.setGravity(Gravity.CENTER);
        dateLabel.setPadding(0, dp(2), 0, dp(2));
        addView(dateLabel, new LayoutParams(-1, -2));

        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER);
        addView(row, new LayoutParams(-1, -2));
        days = WheelPicker.wheel(context, 0, CENTER * 2, CENTER, false);
        days.setWrapSelectorWheel(false);
        days.setFormatter(day -> shortDate.format(dayFor(day).getTime()));
        hours = WheelPicker.wheel(context, 0, 23, 0, true);
        minutes = WheelPicker.wheel(context, 0, 59, 0, true);
        row.addView(days, new LayoutParams(0, dp(100), 1.45f));
        row.addView(hours, new LayoutParams(0, dp(100), 1));
        row.addView(minutes, new LayoutParams(0, dp(100), 1));
        setValue(initial);
        setLabel(title);

        valueListener = (picker, before, after) -> {
            Calendar picked = dayFor(days.getValue());
            picked.set(Calendar.HOUR_OF_DAY, hours.getValue());
            picked.set(Calendar.MINUTE, minutes.getValue());
            picked.set(Calendar.SECOND, 0);
            picked.set(Calendar.MILLISECOND, 0);
            value = picked.getTimeInMillis();
            if (picker == days) refreshDisplay();
            updateDateLabel();
            if (changed != null) changed.run();
        };
        attachListener();
    }

    /** 快捷设定按钮（例如「上尾」「当前」），直接把时间设成对应值。 */
    void addShortcut(String labelText, Runnable action) {
        TextView chip = FormKit.text(getContext(), labelText, 11, UiPalette.ACCENT, true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(7), dp(3), dp(7), dp(3));
        chip.setBackground(FormKit.round(getContext(), UiPalette.SOFT, 8));
        chip.setContentDescription(labelText);
        FormKit.pressFeedback(chip, 8);
        chip.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams params = new LayoutParams(-2, -2);
        params.leftMargin = dp(4);
        shortcuts.addView(chip, params);
    }

    void setLabel(String title) {
        label.setText(title);
        days.setContentDescription(title + "日期");
        hours.setContentDescription(title + "小时");
        minutes.setContentDescription(title + "分钟");
    }

    void setValue(long time) {
        value = time;
        anchor.setTimeInMillis(time);
        days.setOnValueChangedListener(null);
        hours.setOnValueChangedListener(null);
        minutes.setOnValueChangedListener(null);
        // Refresh the selector values even when the middle index stayed the same.
        days.setFormatter(day -> shortDate.format(dayFor(day).getTime()));
        if (days.getValue() == CENTER) {
            days.setValue(CENTER - 1);
        }
        days.setValue(CENTER);
        refreshDisplay();
        post(this::refreshDisplay);
        hours.setValue(anchor.get(Calendar.HOUR_OF_DAY));
        minutes.setValue(anchor.get(Calendar.MINUTE));
        attachListener();
        updateDateLabel();
        if (changed != null) changed.run();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshDisplay();
    }

    /** 部分机型上 setFormatter 不会重绘中间选中项，这里手动同步日期文本。 */
    void refreshDisplay() {
        String selected = shortDate.format(dayFor(days.getValue()).getTime());
        for (int i = 0; i < days.getChildCount(); i++) {
            View child = days.getChildAt(i);
            if (child instanceof EditText) {
                ((EditText) child).setText(selected);
            }
        }
        days.invalidate();
    }

    private void attachListener() {
        days.setOnValueChangedListener(valueListener);
        hours.setOnValueChangedListener(valueListener);
        minutes.setOnValueChangedListener(valueListener);
    }

    private void updateDateLabel() {
        Calendar today = Calendar.getInstance();
        Calendar picked = Calendar.getInstance();
        picked.setTimeInMillis(value);
        String prefix = "";
        if (isSameDay(picked, today)) prefix = "今天 · ";
        else {
            Calendar yesterday = (Calendar) today.clone();
            yesterday.add(Calendar.DAY_OF_MONTH, -1);
            if (isSameDay(picked, yesterday)) prefix = "昨天 · ";
        }
        dateLabel.setText(prefix + fullDate.format(picked.getTime()));
    }

    private static boolean isSameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    long value() { return value; }

    void onChange(Runnable listener) { changed = listener; }

    private Calendar dayFor(int index) {
        Calendar result = (Calendar) anchor.clone();
        result.add(Calendar.DAY_OF_MONTH, index - CENTER);
        return result;
    }

    private int dp(int size) { return FormKit.dp(getContext(), size); }
}
