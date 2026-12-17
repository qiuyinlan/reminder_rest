package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.Map;

/** 微习惯「记一笔」：备注按习惯和日期单独保存，进入复盘时间线，与任务备注互不干扰。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class TaskNotesHabitTest {
    private Application app;
    private long dayStart;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("task_notes", Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences("habit_settings", Context.MODE_PRIVATE).edit().clear().commit();
        dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
    }

    @Test
    public void habitNoteSavesTrimsAndRemoves() {
        int habitId = 7;
        assertEquals("", TaskNotes.getHabit(app, habitId, dayStart));

        TaskNotes.saveHabit(app, habitId, dayStart, "  打完八段锦，肩膀轻松  ");
        assertEquals("打完八段锦，肩膀轻松", TaskNotes.getHabit(app, habitId, dayStart));
        assertEquals("任务备注不受习惯备注影响", "", TaskNotes.get(app, habitId, dayStart));

        TaskNotes.saveHabit(app, habitId, dayStart, "  ");
        assertEquals("空内容等于删除", "", TaskNotes.getHabit(app, habitId, dayStart));

        TaskNotes.saveHabit(app, habitId, dayStart, "再来一次");
        TaskNotes.removeHabit(app, habitId, dayStart);
        assertEquals("", TaskNotes.getHabit(app, habitId, dayStart));
    }

    @Test
    public void completedHabitWithNoteShowsInReviewTimeline() {
        Habits.Habit habit = Habits.add(app, "打八段锦");
        Habits.toggleCompletion(app, habit.id, dayStart, true);
        TaskNotes.saveHabit(app, habit.id, dayStart, "出了一身汗");

        List<Map.Entry<Long, String>> done = ReviewStore.doneToday(app);
        boolean found = false;
        for (Map.Entry<Long, String> item : done) {
            if ("打八段锦：出了一身汗".equals(item.getValue())) found = true;
        }
        assertTrue("复盘完成项应带上微习惯备注", found);
        assertTrue("备注应该进正常时间线", timelineHas(ReviewStore.timeline(app, true), "打八段锦：出了一身汗"));
        assertTrue("没开「完成」时，有备注的微习惯也要出现",
                timelineHas(ReviewStore.timeline(app, false), "打八段锦：出了一身汗"));

        Habits.toggleCompletion(app, habit.id, dayStart, false);
        assertEquals("撤回完成时备注一起撤掉", "", TaskNotes.getHabit(app, habit.id, dayStart));
        assertFalse("撤回后完成项和备注都不再出现",
                timelineHas(ReviewStore.timeline(app, true), "打八段锦：出了一身汗"));
    }

    @Test
    public void habitWithoutNoteStaysOutOfNotedOnlyTimeline() {
        Habits.Habit habit = Habits.add(app, "颈椎训练");
        Habits.toggleCompletion(app, habit.id, dayStart, true);

        assertFalse("没备注的微习惯不进「只看备注」时间线",
                timelineHas(ReviewStore.timeline(app, false), "颈椎训练"));
        assertTrue("完整时间线里仍然有",
                timelineHas(ReviewStore.timeline(app, true), "颈椎训练"));
    }

    private static boolean timelineHas(List<ReviewStore.TimelineItem> items, String text) {
        for (ReviewStore.TimelineItem item : items) {
            if (text.equals(item.text)) return true;
        }
        return false;
    }
}
