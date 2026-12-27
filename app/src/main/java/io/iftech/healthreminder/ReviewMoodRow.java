package io.iftech.healthreminder;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.TextView;

final class ReviewMoodRow extends LinearLayout {
    private static final String[] FACES = {"🙂", "😐", "🙁"};
    private static final String[] NAMES = {"笑脸", "平静", "不开心"};
    private final Context context;
    private final String day;
    private final TextView[] options = new TextView[FACES.length];

    ReviewMoodRow(Context context, String day) {
        super(context);
        this.context = context;
        this.day = day;
        for (int i = 0; i < FACES.length; i++) {
            final int mood = i;
            TextView option = FormKit.segmentOption(context, FACES[i], false);
            option.setTextSize(17);
            option.setContentDescription(NAMES[i]);
            option.setOnClickListener(v -> {
                int current = ReviewStore.mood(context, day);
                ReviewStore.setMood(context, day, current == mood ? -1 : mood);
                refresh();
            });
            options[i] = option;
            int size = FormKit.dp(context, 44);
            addView(option, new LayoutParams(size, size));
        }
        refresh();
    }

    static String face(Context context, String day) {
        int mood = ReviewStore.mood(context, day);
        return mood >= 0 && mood < FACES.length ? FACES[mood] : "";
    }

    private void refresh() {
        int selected = ReviewStore.mood(context, day);
        for (int i = 0; i < options.length; i++) {
            FormKit.setSegmentSelected(options[i], i == selected);
            options[i].setSelected(i == selected);
        }
    }
}
