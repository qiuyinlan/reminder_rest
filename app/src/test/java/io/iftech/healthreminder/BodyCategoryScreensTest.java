package io.iftech.healthreminder;

import static org.junit.Assert.*;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import java.util.Calendar;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class BodyCategoryScreensTest {
    @Test public void selectedCustomCategoryShowsAnswerAndMonthlyCount() {
        Context app = RuntimeEnvironment.getApplication(); UiPalette.load(app); CrashLog.clear(app);
        app.getSharedPreferences("body_categories", Context.MODE_PRIVATE).edit().clear().commit();
        BodyCategories.Category category = BodyCategories.add(app, "胃口", "", "今天吃得怎么样？");
        Calendar day = Calendar.getInstance();
        BodyCategories.save(app, category.id, day, "吃得不错");
        Bundle state = new Bundle(); state.putString("bodyCategoryId", category.id);
        state.putLong("selected", day.getTimeInMillis());
        Calendar month = (Calendar) day.clone(); month.set(Calendar.DAY_OF_MONTH, 1);
        state.putLong("month", month.getTimeInMillis());
        ActivityController<StatsActivity> controller = Robolectric.buildActivity(StatsActivity.class).create(state).start().resume().visible();
        View root = controller.get().findViewById(android.R.id.content);
        assertTrue(CrashLog.last(app), CrashLog.last(app).isEmpty());
        assertTrue(contains(root, "吃得不错")); assertTrue(contains(root, "本月记录 1 天"));
        assertTrue(contains(root, "导出"));
        controller.pause().stop().destroy();
    }
    @Test public void customCategoryChipSitsBesideSweetAndSleepAndOpensItsCalendar() {
        Context app = RuntimeEnvironment.getApplication(); UiPalette.load(app); CrashLog.clear(app);
        app.getSharedPreferences("body_categories", Context.MODE_PRIVATE).edit().clear().commit();
        BodyCategories.Category category = BodyCategories.add(app, "胃口", "", "今天吃得怎么样？");
        Calendar day = Calendar.getInstance();
        BodyCategories.save(app, category.id, day, "吃得不错");
        ActivityController<StatsActivity> controller =
                Robolectric.buildActivity(StatsActivity.class).setup().visible();
        View root = controller.get().findViewById(android.R.id.content);
        assertTrue(contains(root, "甜品"));
        assertTrue(contains(root, "睡眠"));
        View chip = findByDescription(root, "查看胃口记录");
        assertNotNull(chip);
        chip.performClick();
        root = controller.get().findViewById(android.R.id.content);
        assertTrue(contains(root, "本月记录 1 天"));
        controller.pause().stop().destroy();
    }

    @Test public void exportPageKeepsFiltersSeparateFromFullBackup() {
        UiPalette.load(RuntimeEnvironment.getApplication());
        ActivityController<BodyExportActivity> controller = Robolectric.buildActivity(BodyExportActivity.class).setup();
        View root = controller.get().findViewById(android.R.id.content);
        assertTrue(contains(root, "记录分类：全部")); assertTrue(contains(root, "月份：全部"));
        assertTrue(contains(root, "导出所选记录（CSV）")); assertTrue(contains(root, "导出备份文件"));
        controller.pause().stop().destroy();
    }
    private boolean contains(View view, String text) {
        if (view instanceof TextView && ((TextView) view).getText().toString().contains(text)) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) if (contains(group.getChildAt(i), text)) return true;
        }
        return false;
    }

    private View findByDescription(View view, String description) {
        if (description.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findByDescription(group.getChildAt(i), description);
                if (found != null) return found;
            }
        }
        return null;
    }
}
