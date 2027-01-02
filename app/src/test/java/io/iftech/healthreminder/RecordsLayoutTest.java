package io.iftech.healthreminder;

import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.EditText;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.util.Calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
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

    @Test public void intervalsShowLargeEndAboveSmallStartAndPointsStaySingleLine() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            Calendar day = Calendar.getInstance();
            day.add(Calendar.DAY_OF_MONTH, -1);
            day.set(Calendar.HOUR_OF_DAY, 8);
            day.set(Calendar.MINUTE, 15);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
            long start = day.getTimeInMillis();
            long end = start + 30 * 60_000;
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("interval", "晨读", -1, 0, start, end));
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("next", "早餐", -1, 0,
                    end + 15 * 60_000, end + 35 * 60_000));
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("point", "打卡", -1, 0, end, end));
            controller.start().resume().visible();

            View root = activity.findViewById(android.R.id.content);
            View group = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(day));
            ViewGroup card = (ViewGroup) find(group, "晨读").getParent().getParent();
            ViewGroup row = (ViewGroup) card.getParent();
            assertTimes(row, start, end);

            ViewGroup gap = (ViewGroup) find(group, "未记录 · 15分").getParent().getParent();
            assertTimes(gap, end, end + 15 * 60_000);

            ViewGroup point = (ViewGroup) find(group, "打卡").getParent();
            assertEquals(ReviewStore.clock(end), ((TextView) point.getChildAt(0)).getText().toString());
        }
    }

    @Test public void anOverlappingRecordDoesNotCreateAFalseGap() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            Calendar day = Calendar.getInstance();
            day.add(Calendar.DAY_OF_MONTH, -1);
            day.set(Calendar.HOUR_OF_DAY, 9);
            long start = day.getTimeInMillis();
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("long", "学习", -1, 0,
                    start, start + 120 * 60_000L));
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("short", "查词", -1, 0,
                    start + 20 * 60_000L, start + 30 * 60_000L));
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("late", "整理笔记", -1, 0,
                    start + 90 * 60_000L, start + 100 * 60_000L));

            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            View group = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(day));
            assertNotNull(find(group, "学习"));
            assertNotNull(find(group, "整理笔记"));
            assertNull(find(group, "未记录 · 1小时0分"));
        }
    }

    @Test public void reviewDraftSurvivesLeavingTheTabAndClearsOnSave() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.setup().get();
            View root = activity.findViewById(android.R.id.content);
            assertNotNull(find(root, "这一天还没有记录"));

            find(root, "复盘").performClick();
            findInput(root).setText("半句复盘");
            find(root, "时间轴").performClick();
            find(root, "复盘").performClick();
            assertEquals("半句复盘", findInput(root).getText().toString());

            find(root, "保存").performClick();
            assertNotNull(find(root, "半句复盘"));
            assertEquals("", findInput(root).getText().toString());
        }
    }

    @Test public void statsTabShowsTotalAndPerItemBreakdown() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            Calendar day = Calendar.getInstance();
            day.add(Calendar.DAY_OF_MONTH, -1);
            day.set(Calendar.HOUR_OF_DAY, 8);
            day.set(Calendar.MINUTE, 0);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
            long start = day.getTimeInMillis();
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("a", "主动学习", -1,
                    UiPalette.CAT_WALK, true, start, start + 30 * 60_000));
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("b", "刷视频赚钱", -1,
                    UiPalette.CAT_EYES, true, start + 30 * 60_000, start + 45 * 60_000));
            controller.start().resume().visible();

            View root = activity.findViewById(android.R.id.content);
            find(root, "‹").performClick();
            find(root, "统计").performClick();
            assertNull(root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(day)));
            assertNotNull(find(root, "共 45分"));
            assertNotNull(find(root, "主动学习"));
            assertNotNull(find(root, "刷视频赚钱"));
            assertNotNull(find(root, "30分"));
            assertNotNull(find(root, "15分"));
            assertNotNull(find(root, "66.67%"));
            assertNotNull(find(root, "33.33%"));
        }
    }

    @Test public void entryEditorHasTasksItemPickerAndDescriptionWithoutFineTune() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            assertNotNull(find(root, "时间轴"));
            assertNotNull(find(root, "统计"));
            assertNotNull(find(root, "复盘"));

            find(root, "＋ 补录").performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            View box = dialog.getWindow().getDecorView();
            assertNotNull(box);
            assertNotNull(find(box, "上尾"));
            assertNotNull(find(box, "当前"));
            assertNotNull(find(box, "定起点"));
            assertNotNull(find(box, "定终点"));
            assertNotNull(find(box, "任务"));
            assertNotNull(find(box, "选择事项"));
            assertNotNull(findHint(box, "添加描述"));
            assertNull(find(box, "最近事项"));
            assertNull(findHint(box, "做了什么？"));
            assertNull(find(box, "微调"));
        }
    }

    @Test public void entryEditorDefaultsToTodayEvenWhenYesterdayHasRecords() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            Calendar yesterday = Calendar.getInstance();
            yesterday.add(Calendar.DAY_OF_MONTH, -1);
            yesterday.set(Calendar.HOUR_OF_DAY, 22);
            yesterday.set(Calendar.MINUTE, 0);
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("old", "昨天的事", -1, 0,
                    yesterday.getTimeInMillis(), yesterday.getTimeInMillis() + 30 * 60_000));
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            find(root, "＋ 补录").performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            View box = dialog.getWindow().getDecorView();
            String expected = "今天 · " + new java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
                    .format(new java.util.Date());
            assertNotNull("DIALOG_TEXTS: " + dump(box), find(box, expected));
        }
    }

    @Test public void freeTextRecordsExcludedFromStatsAndShowQuestionMark() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            ActivityCatalog.add(activity, "主动学习", UiPalette.CAT_WALK);
            Calendar day = Calendar.getInstance();
            day.add(Calendar.DAY_OF_MONTH, -1);
            day.set(Calendar.HOUR_OF_DAY, 8);
            day.set(Calendar.MINUTE, 0);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
            long start = day.getTimeInMillis();
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("free", "随便想想", -1, -1,
                    false, start, start + 30 * 60_000));
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("item", "主动学习", -1,
                    UiPalette.CAT_WALK, true, start + 30 * 60_000, start + 60 * 60_000));
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            find(root, "‹").performClick();

            // 时间轴上，没选事项和任务的色块最左边标「?」，默认灰色
            View group = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(day));
            ViewGroup freeCard = (ViewGroup) find(group, "随便想想").getParent();
            assertNotNull(freeCard.findViewWithTag("unknown-mark"));
            assertNull(((View) find(group, "主动学习").getParent()).findViewWithTag("unknown-mark"));

            // 统计只算事项，不算没有事项的事情记录
            find(root, "统计").performClick();
            assertNotNull(find(root, "共 30分"));
            assertNotNull(find(root, "主动学习"));
            assertNull(find(root, "随便想想"));
            assertNull(find(root, "共 60分"));

            find(root, "＋ 补录").performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            View box = dialog.getWindow().getDecorView();
            assertNull(find(box, "最近事项"));
            assertNull(findHint(box, "做了什么？"));
            assertNotNull(findHint(box, "添加描述"));
        }
    }

    @Test public void itemPickerPicksImmediatelyAndSupportsEdit() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            ActivityCatalog.add(activity, "我的事项A", UiPalette.CAT_WATER);
            ActivityCatalog.add(activity, "我的事项B", UiPalette.CAT_NECK);
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            find(root, "＋ 补录").performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            View box = dialog.getWindow().getDecorView();

            find(box, "选择事项").performClick();
            AlertDialog picker = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(picker);
            View listView = picker.getWindow().getDecorView();
            assertNotNull(find(listView, "我的事项A"));
            assertNotNull(find(listView, "我的事项B"));
            assertNull(find(listView, "主动学习"));
            assertNull(find(listView, "刷视频赚钱"));
            assertNull(find(listView, "完成"));
            assertNull(findCheck(listView));

            // 点一下事项即选中并关闭面板，无需再点「完成」
            find(listView, "我的事项A").performClick();
            assertFalse(picker.isShowing());
            assertEquals("我的事项A", find(box, "我的事项A").getText().toString());

            // 点另一个事项会替换选中；再次点已选事项则取消
            find(box, "我的事项A").performClick();
            AlertDialog picker2 = ShadowAlertDialog.getLatestAlertDialog();
            assertNull(findCheck(picker2.getWindow().getDecorView()));
            find(picker2.getWindow().getDecorView(), "我的事项B").performClick();
            assertFalse(picker2.isShowing());
            assertEquals("我的事项B", find(box, "我的事项B").getText().toString());

            // 编辑事项：改名并带出当前颜色
            find(box, "我的事项B").performClick();
            AlertDialog picker3 = ShadowAlertDialog.getLatestAlertDialog();
            View listView3 = picker3.getWindow().getDecorView();
            find(listView3, "编辑").performClick();
            AlertDialog editor = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(find(editor.getWindow().getDecorView(), "编辑事项"));
            assertNotNull(findHint(editor.getWindow().getDecorView(), "事项名称"));
            assertEquals("我的事项A",
                    findHint(editor.getWindow().getDecorView(), "事项名称").getText().toString());
            assertNotNull(find(editor.getWindow().getDecorView(),
                    "颜色 · " + ItemColorPicker.describe(UiPalette.CAT_WATER)));
            findHint(editor.getWindow().getDecorView(), "事项名称").setText("改过的事项A");
            editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertNotNull(find(picker3.getWindow().getDecorView(), "改过的事项A"));
        }
    }

    @Test public void savingDescriptionOnlyKeepsItOutOfTheCatalogAndUsesDefaultColor() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            find(root, "＋ 补录").performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            findHint(dialog.getWindow().getDecorView(), "添加描述").setText("临时想做的事");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();

            long now = System.currentTimeMillis();
            ActivityTimeStore.Span saved = null;
            for (ActivityTimeStore.Span span : ActivityTimeStore.overlapping(activity,
                    now - 60 * 60_000, now + 60_000)) {
                if ("临时想做的事".equals(span.description)) saved = span;
            }
            assertNotNull(saved);
            assertEquals(false, saved.catalog);
            assertEquals(-1, saved.color);
            assertEquals(ActivityCatalog.defaultColor(activity),
                    ActivityCatalog.colorForSpan(activity, saved));
        }
    }

    @Test public void taskItemAndDescriptionAreIndependentAndTimelineShowsDescriptionBelow() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            ActivityCatalog.add(activity, "写代码", UiPalette.CAT_WALK);
            FocusStore.createTaskRule(activity, "整理资料");
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            find(root, "＋ 补录").performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            View box = dialog.getWindow().getDecorView();

            box.findViewWithTag("add-task").performClick();
            AlertDialog taskPicker = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(find(taskPicker.getWindow().getDecorView(), "整理资料"));
            find(taskPicker.getWindow().getDecorView(), "整理资料").performClick();
            taskPicker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            box.findViewWithTag("pick-items").performClick();
            AlertDialog itemPicker = ShadowAlertDialog.getLatestAlertDialog();
            find(itemPicker.getWindow().getDecorView(), "写代码").performClick();
            itemPicker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            findHint(box, "添加描述").setText("写了半小时");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();

            long now = System.currentTimeMillis();
            ActivityTimeStore.Span saved = null;
            for (ActivityTimeStore.Span span : ActivityTimeStore.overlapping(activity,
                    now - 60 * 60_000, now + 60_000)) {
                if ("写了半小时".equals(span.description)) saved = span;
            }
            assertNotNull(saved);
            assertEquals(true, saved.catalog);
            assertEquals(java.util.Collections.singletonList("写代码"), saved.items);
            assertEquals(java.util.Collections.singletonList("整理资料"), saved.tasks);

            View group = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey());
            assertNotNull(find(group, "写代码"));
            assertNotNull(find(group, "默认：整理资料"));
            assertNotNull(find(group, "写了半小时"));
        }
    }

    @Test public void sameMinuteRecordsShowTimeOnceWithoutFolding() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            Calendar day = Calendar.getInstance();
            day.add(Calendar.DAY_OF_MONTH, -1);
            day.set(Calendar.HOUR_OF_DAY, 8);
            day.set(Calendar.MINUTE, 0);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
            long start = day.getTimeInMillis();
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("a", "晨读", -1, 0,
                    start, start + 20 * 60_000));
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("b", "早餐", -1, 0,
                    start, start + 10 * 60_000));
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            find(root, "‹").performClick();
            View group = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(day));
            String clock = ReviewStore.clock(start);
            assertNull(find(group, "2条"));
            assertNotNull(find(group, "晨读"));
            assertNotNull(find(group, "早餐"));
            assertEquals(1, countText(group, clock));
        }
    }

    @Test public void unselectedSpanIsGrayAndTaskFollowsCategoryColor() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            assertEquals(UiPalette.CAT_GRAY, ActivityCatalog.defaultColor(activity));
            ReminderSettings.Rule task = FocusStore.createTaskRule(activity, "整理资料");
            Calendar day = Calendar.getInstance();
            day.add(Calendar.DAY_OF_MONTH, -1);
            day.set(Calendar.HOUR_OF_DAY, 9);
            day.set(Calendar.MINUTE, 0);
            long start = day.getTimeInMillis();
            ActivityTimeStore.Span plain = new ActivityTimeStore.Span("plain", "", -1, -1,
                    false, java.util.Collections.emptyList(), java.util.Collections.emptyList(),
                    "随手记", start, start + 10 * 60_000);
            ActivityTimeStore.Span withTask = new ActivityTimeStore.Span("task", "", -1, -1,
                    false, java.util.Collections.emptyList(),
                    java.util.Collections.singletonList(task.title), "",
                    start + 20 * 60_000, start + 30 * 60_000);
            assertEquals(UiPalette.CAT_GRAY, ActivityCatalog.colorForSpan(activity, plain));
            assertEquals(TaskCategories.colorKind(activity, task.categoryId),
                    ActivityCatalog.colorForSpan(activity, withTask));
            ActivityTimeStore.save(activity, plain);
            ActivityTimeStore.save(activity, withTask);
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            find(root, "‹").performClick();
            View group = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(day));
            assertEquals(UiPalette.INK, find(group, "随手记").getCurrentTextColor());
            assertEquals(UiPalette.INK, find(group, "默认：整理资料").getCurrentTextColor());
        }
    }

    @Test public void completedReviewHasNoCheckMark() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            ReminderSettings.Rule task = FocusStore.createTaskRule(activity, "整理资料");
            ReminderSettings.markCompleted(activity, task.id, 1);
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            assertNotNull(find(root, "整理资料"));
            assertNull(find(root, "✓ 整理资料"));
            assertNull(findCheck(root));
        }
    }

    @Test public void timelineAxisSitsBetweenTimeAndContent() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            Calendar day = Calendar.getInstance();
            day.add(Calendar.DAY_OF_MONTH, -1);
            day.set(Calendar.HOUR_OF_DAY, 8);
            day.set(Calendar.MINUTE, 0);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
            long start = day.getTimeInMillis();
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("a", "晨读", -1,
                    UiPalette.CAT_WATER, start, start + 30 * 60_000));
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("b", "散步", -1,
                    UiPalette.CAT_WALK, start + 60 * 60_000, start + 90 * 60_000));
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            find(root, "‹").performClick();
            View group = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(day));
            assertEquals(3, countTag(group, "timeline-axis"));

            ViewGroup card = (ViewGroup) find(group, "晨读").getParent().getParent();
            ViewGroup row = (ViewGroup) card.getParent();
            assertEquals(3, row.getChildCount());
            assertNotNull(row.getChildAt(0).getContentDescription());
            assertEquals("timeline-axis", row.getChildAt(1).getTag());
            assertTrue(row.getChildAt(2) == card);
        }
    }

    @Test public void consecutiveCheckInsShareOneTopDot() {
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            Calendar day = Calendar.getInstance();
            day.add(Calendar.DAY_OF_MONTH, -1);
            day.set(Calendar.HOUR_OF_DAY, 8);
            day.set(Calendar.MINUTE, 0);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
            long start = day.getTimeInMillis();
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("a", "晨读", -1,
                    UiPalette.CAT_WATER, start, start + 30 * 60_000));
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("b", "学习", -1,
                    UiPalette.CAT_WATER, start + 30 * 60_000, start + 60 * 60_000));
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("c", "散步", -1,
                    UiPalette.CAT_WALK, start + 60 * 60_000, start + 90 * 60_000));
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            find(root, "‹").performClick();
            View group = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(day));
            assertEquals(3, countTag(group, "timeline-axis"));
            assertEquals(1, countDescription(group, "时间轴圆点"));
            ViewGroup topCard = (ViewGroup) find(group, "散步").getParent().getParent();
            assertEquals("时间轴圆点", ((ViewGroup) topCard.getParent()).getChildAt(1)
                    .getContentDescription());
        }
        // 有未记录间隔时，新组最上方再出现一个圆点；间隔行自身没有圆点
        try (ActivityController<RecordsActivity> controller = Robolectric.buildActivity(RecordsActivity.class)) {
            RecordsActivity activity = controller.create().get();
            Calendar day = Calendar.getInstance();
            day.add(Calendar.DAY_OF_MONTH, -1);
            day.set(Calendar.HOUR_OF_DAY, 8);
            day.set(Calendar.MINUTE, 0);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
            long start = day.getTimeInMillis();
            ActivityTimeStore.save(activity, new ActivityTimeStore.Span("d", "午休", -1,
                    UiPalette.CAT_WALK, start + 120 * 60_000, start + 150 * 60_000));
            controller.start().resume().visible();
            View root = activity.findViewById(android.R.id.content);
            find(root, "‹").performClick();
            View group = root.findViewWithTag("timeline-day-" + ReviewStore.dayKey(day));
            assertEquals(5, countTag(group, "timeline-axis"));
            assertEquals(2, countDescription(group, "时间轴圆点"));
            ViewGroup newGroupCard = (ViewGroup) find(group, "午休").getParent().getParent();
            assertEquals("时间轴圆点", ((ViewGroup) newGroupCard.getParent()).getChildAt(1)
                    .getContentDescription());
            ViewGroup gapRow = (ViewGroup) find(group, "未记录 · 30分").getParent().getParent();
            assertEquals("时间轴", gapRow.getChildAt(1).getContentDescription());
        }
    }

    private static int countDescription(View view, String description) {
        int count = description.equals(view.getContentDescription()) ? 1 : 0;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                count += countDescription(group.getChildAt(i), description);
            }
        }
        return count;
    }

    private static int countTag(View view, String tag) {
        int count = tag.equals(view.getTag()) ? 1 : 0;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) count += countTag(group.getChildAt(i), tag);
        }
        return count;
    }

    private static int countText(View view, String text) {
        int count = view instanceof TextView && text.contentEquals(((TextView) view).getText()) ? 1 : 0;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) count += countText(group.getChildAt(i), text);
        }
        return count;
    }

    private static View findCheck(View view) {
        CharSequence desc = view.getContentDescription();
        if (desc != null && "已完成".contentEquals(desc)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findCheck(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static EditText findInput(View view) {
        return findHint(view, "写复盘");
    }

    private static EditText findHint(View view, CharSequence hint) {
        if (view instanceof EditText) {
            CharSequence actual = ((EditText) view).getHint();
            if (actual != null && hint.toString().contentEquals(actual)) return (EditText) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText input = findHint(group.getChildAt(i), hint);
                if (input != null) return input;
            }
        }
        return null;
    }

    private static void assertTimes(ViewGroup row, long start, long end) {
        ViewGroup times = (ViewGroup) row.getChildAt(0);
        TextView endLabel = (TextView) times.getChildAt(0);
        TextView startLabel = (TextView) times.getChildAt(1);
        assertEquals(ReviewStore.clock(end), endLabel.getText().toString());
        assertEquals(ReviewStore.clock(start), startLabel.getText().toString());
        assertTrue(endLabel.getTextSize() > startLabel.getTextSize());
    }

    private static void save(RecordsActivity activity, String id, String title, Calendar date) {
        long start = date.getTimeInMillis();
        ActivityTimeStore.save(activity, new ActivityTimeStore.Span(id, title, -1, 0,
                start, start + 60_000L));
    }

    private static String dump(View view) {
        StringBuilder sb = new StringBuilder();
        if (view instanceof TextView) sb.append(((TextView) view).getText()).append('|');
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) sb.append(dump(group.getChildAt(i)));
        }
        return sb.toString();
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
