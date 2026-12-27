package io.iftech.healthreminder;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.Calendar;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RecordsLayoutTest {
    @Test public void timelineRowsStayInsideTheirDateGroupsAndReviewHasItsOwnEditor() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            Calendar today = Calendar.getInstance();
            today.set(Calendar.HOUR_OF_DAY, 10);
            Calendar yesterday = (Calendar) today.clone();
            yesterday.add(Calendar.DAY_OF_MONTH, -1);
            save(activity, "today", "今天的时间段", today);
            save(activity, "yesterday", "昨天的时间段", yesterday);

            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            View todayGroup = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(today));
            View yesterdayGroup = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(yesterday));
            assertNotNull(todayGroup);
            assertNotNull(yesterdayGroup);
            assertNotNull(find(todayGroup, "今天的时间段"));
            assertNotNull(find(yesterdayGroup, "昨天的时间段"));
            assertNull(find(todayGroup, "昨天的时间段"));
            assertNull(find(root, "保存"));
            assertNotNull(find(root, "计时"));

            TextView review = find(root, "复盘");
            assertNotNull(review);
            review.performClick();
            assertNull(root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(today)));
            assertNotNull(find(root, "保存"));
        }
    }

    private static void save(RecordsActivity activity, String id, String title, Calendar date) {
        long start = date.getTimeInMillis();
        ActivityTimeStore.save(activity, new ActivityTimeStore.Span(id, title, -1, 0,
                start, start + 60_000L));
    }

    private static TextView find(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = find(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }
}
