package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 首页固定 3 条：默认 1 微习惯 + 2 任务、勾掉自动补抽、全量完成才出完成标志。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class HomeQuestTest {
    private Application app;
    private long dayStart;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        for (String name : new String[]{"habit_settings", "reminder_settings", "daily_quest",
                "home_pick", "health_records", "task_notes", "game_settings",
                "box_store", "focus_state"}) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
        dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
    }

    private static String key(DrawnItem item) {
        return item.getKind() + ":" + item.getId();
    }

    private static int distinct(List<DrawnItem> items) {
        Set<String> keys = new HashSet<>();
        for (DrawnItem item : items) {
            if (item != null) keys.add(key(item));
        }
        return keys.size();
    }

    private static boolean contains(List<DrawnItem> items, DrawnItem target) {
        for (DrawnItem item : items) {
            if (item != null && key(item).equals(key(target))) return true;
        }
        return false;
    }

    @Test public void fixedThreeSlotsFillFromTasksWhenHabitsRunOut() {
        Habits.Habit habit = Habits.add(app, "八段锦");
        for (int i = 1; i <= 4; i++) FocusStore.createTaskRule(app, "任务" + i);

        List<DrawnItem> draws = HomeDraws.draw(app);
        assertEquals(3, draws.size());
        assertEquals("第 1 槽优先微习惯", 0, draws.get(0).getKind());
        assertEquals(habit.id, draws.get(0).getId());
        assertEquals("后 2 槽优先任务", 1, draws.get(1).getKind());
        assertEquals(1, draws.get(2).getKind());
        assertEquals("3 条互不重复", 3, distinct(draws));

        HomeDraws.toggleMain(app, draws.get(0));
        assertTrue(Habits.isCompletedToday(app, habit.id, dayStart));
        List<DrawnItem> refilled = HomeDraws.draw(app);
        assertEquals(3, refilled.size());
        assertEquals(3, distinct(refilled));
        assertEquals("微习惯做完后第 1 槽直接从任务补齐", 1, refilled.get(0).getKind());
        assertFalse(contains(refilled, draws.get(0)));
    }

    @Test public void completingTaskRefillsImmediatelyAndNeverDrawsCompletedTask() {
        for (int i = 1; i <= 3; i++) FocusStore.createTaskRule(app, "任务" + i);
        List<DrawnItem> draws = HomeDraws.draw(app);
        assertEquals(3, distinct(draws));

        DrawnItem first = draws.get(0);
        HomeDraws.toggleMain(app, first);
        ReminderSettings.Rule done = ReminderSettings.ruleById(app, first.getId());
        assertTrue(ReminderRecord.completedOn(app, ReminderSettings.MODULE_TASK,
                done.title, dayStart));

        List<DrawnItem> next = HomeDraws.draw(app);
        assertEquals(3, next.size());
        assertEquals("勾掉 1 条后只剩 2 条未完成，第 3 槽留空", 2, distinct(next));
        assertFalse("已完成的任务不再出现在槽位里", contains(next, first));
    }

    @Test public void allTodayDoneOnlyWhenEveryHabitAndTaskCompleted() {
        Habits.Habit habit = Habits.add(app, "八段锦");
        ReminderSettings.Rule t1 = FocusStore.createTaskRule(app, "任务1");
        ReminderSettings.Rule t2 = FocusStore.createTaskRule(app, "任务2");

        assertEquals(3, DailyQuest.todayTotal(app));
        assertEquals(0, DailyQuest.todayCompleted(app));
        assertFalse(DailyQuest.allTodayDone(app));
        assertFalse(DailyQuest.bonusAvailable(app));

        Habits.toggleCompletion(app, habit.id, dayStart, true);
        assertEquals(1, DailyQuest.todayCompleted(app));
        assertFalse("只完成 1/3 不出完成标志", DailyQuest.allTodayDone(app));
        assertNull(DailyQuest.claimAllBonus(app));

        TaskInlineToggle.setMainDone(app, t1, dayStart, true);
        assertEquals(2, DailyQuest.todayCompleted(app));
        assertFalse("只完成 2/3 不出完成标志", DailyQuest.allTodayDone(app));

        TaskInlineToggle.setMainDone(app, t2, dayStart, true);
        assertEquals(3, DailyQuest.todayCompleted(app));
        assertTrue("全部完成才出完成标志", DailyQuest.allTodayDone(app));
        assertTrue(DailyQuest.bonusAvailable(app));
        assertNotNull(DailyQuest.claimAllBonus(app));
    }

    @Test public void redrawExcludesOtherSlots() {
        for (int i = 1; i <= 4; i++) FocusStore.createTaskRule(app, "任务" + i);
        List<DrawnItem> before = HomeDraws.draw(app);
        DrawnItem kept1 = before.get(1);
        DrawnItem kept2 = before.get(2);

        HomeDraws.redraw(app, 0);
        List<DrawnItem> after = HomeDraws.draw(app);
        assertEquals(3, distinct(after));
        assertFalse("换一条不会和当前槽重复", after.get(0).equals(before.get(0)));
        assertTrue(contains(after, kept1));
        assertTrue(contains(after, kept2));
    }

    @Test public void subtasksCanBeToggledWithoutCompletingMainTask() {
        ReminderSettings.Rule task = FocusStore.createTaskRule(app, "整理资料");
        Subtasks.add(app, task.id, "第一步", 0);
        Subtasks.add(app, task.id, "第二步", 1);

        List<DrawnItem> draws = HomeDraws.draw(app);
        assertNotNull(draws.get(0));
        assertNull("只有 1 个任务时其余槽位留空", draws.get(1));
        assertNull(draws.get(2));
        assertEquals(2, Subtasks.of(app, task.id).size());

        Subtasks.toggle(app, task.id, "第一步", false, dayStart);
        assertTrue(Subtasks.doneToday(app, task.id, "第一步", dayStart));
        assertFalse("勾小任务不自动算完成大任务",
                ReminderRecord.completedOn(app, ReminderSettings.MODULE_TASK, "整理资料", dayStart));
        assertEquals("主项未完成仍留在首页", task.id, HomeDraws.draw(app).get(0).getId());
    }

    @Test public void boardItemsAreExcludedFromTodayDrawsAndTotals() {
        BoardStore.Item b1 = BoardStore.addText(app, BoardStore.TYPE_TASK, "以后看的文章");
        BoardStore.Item b2 = BoardStore.addText(app, BoardStore.TYPE_TASK, "攒着的书单");
        int ideaRule1 = FocusStore.ruleIdForBoardItem(app, b1.id);
        int ideaRule2 = FocusStore.ruleIdForBoardItem(app, b2.id);
        assertTrue("宝箱任务背后确实生成了任务规则", ideaRule1 > 0 && ideaRule2 > 0);
        assertEquals(ReminderSettings.MODULE_TASK,
                ReminderSettings.ruleById(app, ideaRule1).module);

        ReminderSettings.Rule real = FocusStore.createTaskRule(app, "今天要做的正事");
        assertEquals(1, Tasks.today(app).size());
        assertEquals(real.id, Tasks.today(app).get(0).id);
        assertEquals("宝箱任务不计入今日总项数", 1, DailyQuest.todayTotal(app));

        List<DrawnItem> draws = HomeDraws.draw(app);
        assertEquals(3, draws.size());
        assertEquals("首页只抽到正式任务", real.id, draws.get(0).getId());
        assertNull("宝箱任务不占首页槽位", draws.get(1));
        assertNull("宝箱任务不占首页槽位", draws.get(2));
    }

    @Test public void staleBoardItemSavedInHomePickIsReplacedByRealTask() {
        BoardStore.Item board = BoardStore.addText(app, BoardStore.TYPE_TASK, "以后再看");
        int ideaRuleId = FocusStore.ruleIdForBoardItem(app, board.id);
        ReminderSettings.Rule real = FocusStore.createTaskRule(app, "今日任务");

        app.getSharedPreferences("home_pick", Context.MODE_PRIVATE).edit()
                .putString("goal0", "1|" + ideaRuleId + "|以后再看").commit();

        List<DrawnItem> draws = HomeDraws.draw(app);
        assertEquals("升级前抽到的宝箱任务会被替换掉", real.id, draws.get(0).getId());
        assertFalse(contains(draws, new DrawnItem(1, ideaRuleId, "以后再看")));
    }
}
