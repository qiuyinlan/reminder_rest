package io.iftech.healthreminder;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class BodyHomeChipsTest {
    private Application app;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        UiPalette.load(app);
        CrashLog.clear(app);
        for (String name : new String[]{"body_categories", "body_chips", "welcome_letter"}) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
        app.getSharedPreferences("welcome_letter", Context.MODE_PRIVATE)
                .edit().putBoolean("seen_v1", true).commit();
    }

    @Test public void customCategoryStartsVisibleAndCanBeHiddenFromHome() {
        BodyCategories.Category category = BodyCategories.add(app, "胃口", "", "今天吃得怎么样？");
        try (ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            assertTrue(contains(root, "胃口"));
            assertTrue(hasScroll(root));

            BodyChips.setVisibleCustom(app, category.id, false);
            controller.pause().resume();
            root = activity.findViewById(android.R.id.content);
            assertFalse(contains(root, "胃口"));
            assertTrue(hasScroll(root));

            BodyChips.setVisibleCustom(app, category.id, true);
            controller.pause().resume();
            assertTrue(contains(activity.findViewById(android.R.id.content), "胃口"));
        }
    }

    @Test public void customVisibilityDefaultsOnAndPersists() {
        BodyCategories.Category category = BodyCategories.add(app, "精神", "", "今天精神如何？");
        assertTrue(BodyChips.visibleCustom(app, category.id));
        BodyChips.setVisibleCustom(app, category.id, false);
        assertFalse(BodyChips.visibleCustom(app, category.id));
        BodyChips.setVisibleCustom(app, category.id, true);
        assertTrue(BodyChips.visibleCustom(app, category.id));
    }

    private boolean contains(View view, String text) {
        if (view instanceof TextView && ((TextView) view).getText().toString().contains(text)) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (contains(group.getChildAt(i), text)) return true;
            }
        }
        return false;
    }

    private boolean hasScroll(View view) {
        if (view instanceof HorizontalScrollView) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasScroll(group.getChildAt(i))) return true;
            }
        }
        return false;
    }
}
