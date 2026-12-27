package io.iftech.healthreminder;

import android.content.Context;
import android.view.Gravity;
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
    private final SimpleDateFormat shortDate = new SimpleDateFormat("M/d", Locale.CHINA);
    private long value;
    private Runnable changed;

    TimelineTimeWheel(Context context, String title, long initial) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(4), dp(6), dp(4), dp(4));
        setBackground(FormKit.round(context,
                UiPalette.blend(UiPalette.SURFACE, UiPalette.PALE, 0.42f), 12));
        label = FormKit.text(context, title, 12, UiPalette.MUTED, true);
        label.setGravity(Gravity.CENTER);
        addView(label, new LayoutParams(-1, -2));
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

        NumberPicker.OnValueChangeListener change = (picker, before, after) -> {
            Calendar picked = dayFor(days.getValue());
            picked.set(Calendar.HOUR_OF_DAY, hours.getValue());
            picked.set(Calendar.MINUTE, minutes.getValue());
            picked.set(Calendar.SECOND, 0);
            picked.set(Calendar.MILLISECOND, 0);
            value = picked.getTimeInMillis();
            if (changed != null) changed.run();
        };
        days.setOnValueChangedListener(change);
        hours.setOnValueChangedListener(change);
        minutes.setOnValueChangedListener(change);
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
        // Refresh the selector values even when the middle index stayed the same.
        days.setFormatter(day -> shortDate.format(dayFor(day).getTime()));
        days.setValue(CENTER);
        hours.setValue(anchor.get(Calendar.HOUR_OF_DAY));
        minutes.setValue(anchor.get(Calendar.MINUTE));
        if (changed != null) changed.run();
    }

    long value() { return value; }

    void onChange(Runnable listener) { changed = listener; }

    private Calendar dayFor(int index) {
        Calendar result = (Calendar) anchor.clone();
        result.add(Calendar.DAY_OF_MONTH, index - CENTER);
        return result;
    }

    private int dp(int value) { return FormKit.dp(getContext(), value); }
}
