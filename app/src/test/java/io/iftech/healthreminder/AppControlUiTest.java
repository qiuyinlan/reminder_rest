package io.iftech.healthreminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.NumberPicker;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.Collections;

/** 独立应用管控页、门槛页次数上限展示与深色滚轮可读性回归。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public final class AppControlUiTest {
    private static final String LESS = "com.less.app";
    private android.app.Application app;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences(AppControlStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit();
        UiPalette.load(app);
        AppControlStore.setEnabled(app, true);
        AppControlStore.setLimited(app, Collections.singleton(LESS));
        AppControlStore.setQuota(app, LESS, 5, 30);
    }

    @Test public void appControlAndLogAreManagedFromFocusMenuNotBottomNav() {
        try (ActivityController<CompanionLandingActivity> controller =
                     Robolectric.buildActivity(CompanionLandingActivity.class).setup()) {
            CompanionLandingActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            assertNotNull(findText(root, "轻松陪伴"));
            assertNotNull(findText(root, "专注陪伴"));
            assertNull("底部导航不再有管控页", findText(root, "管控"));
            assertNull("应用管控不再内嵌在陪伴页里", findText(root, "应用管控设置"));

            // 右上角「⋯」菜单里管理应用管控和软件日志
            findDesc(root, "更多").performClick();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            android.app.AlertDialog dialog =
                    org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull("点 ⋯ 应弹出管理菜单", dialog);
            findText(dialog.getWindow().getDecorView(), "应用管控").performClick();
            Intent started = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(started);
            assertEquals(AppControlSettingsActivity.class.getName(),
                    started.getComponent().getClassName());

            findDesc(root, "更多").performClick();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(dialog);
            findText(dialog.getWindow().getDecorView(), "软件日志").performClick();
            started = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(started);
            assertEquals(AppUsageLogActivity.class.getName(),
                    started.getComponent().getClassName());
        }
    }

    @Test public void gateShowsQuotaTotalsAndBrightWheelOnDarkBackground() {
        Intent intent = new Intent(app, AppControlGateActivity.class)
                .putExtra(AppControlGateActivity.EXTRA_PACKAGE, LESS);
        try (ActivityController<AppControlGateActivity> controller =
                     Robolectric.buildActivity(AppControlGateActivity.class, intent).setup()) {
            AppControlGateActivity activity = controller.get();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            View root = activity.findViewById(android.R.id.content);

            // 第一步：确认页——「你真的要打开吗？」+ 今日次数/时长 + 两个选项
            assertNotNull("第一步先确认是否真的要打开",
                    findText(root, "你真的要打开吗？"));
            assertNotNull("确认页应带总次数",
                    findText(root, "今天已经打开 0/5 次\n今日已使用 0/30 min"));
            assertNotNull(findDesc(root, "是"));
            assertNotNull(findDesc(root, "不是，我的时间属于我"));
            assertTrue("「不是」才是显眼按钮（亮底深字）",
                    ((TextView) findDesc(root, "不是，我的时间属于我")).getCurrentTextColor() == 0xff08110c);
            assertTrue("「是」应为次要按钮（暗底白字）",
                    ((TextView) findDesc(root, "是")).getCurrentTextColor() == 0xfff5faf5);
            assertNull("填写用途是第二步，确认页不应出现", findText(root, "这次打开要干啥？"));

            // 点「是」进入第二步：填用途、选时长
            findDesc(root, "是").performClick();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            root = activity.findViewById(android.R.id.content);
            assertNotNull("第二步要填写用途", findText(root, "这次打开要干啥？"));
            NumberPicker wheel = findWheel(root);
            assertNotNull(wheel);
            EditText displayed = findEditText(wheel);
            assertNotNull(displayed);
            assertTrue("深色滚轮数字必须是亮色，不能是黑色",
                    displayed.getCurrentTextColor() == Color.WHITE
                            || (displayed.getCurrentTextColor() & 0x00FFFFFF) > 0x808080);
            assertNotNull(findDesc(root, "进入应用"));
            assertTrue("「返回」才是显眼按钮（亮底深字）",
                    ((TextView) findDesc(root, "返回，我的时间属于我")).getCurrentTextColor() == 0xff08110c);
            assertTrue("「进入应用」应为次要按钮（暗底白字）",
                    ((TextView) findDesc(root, "进入应用")).getCurrentTextColor() == 0xfff5faf5);
            assertNull("不再使用「点亮星星」的说法", findText(root, "点亮星星，进入应用"));
            assertNotNull(findDesc(root, "返回，我的时间属于我"));
        }
    }

    private static View findText(View root, String value) {
        if (root instanceof TextView
                && value.equals(((TextView) root).getText().toString())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findText(group.getChildAt(i), value);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static View findDesc(View root, String value) {
        if (value.equals(root.getContentDescription())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findDesc(group.getChildAt(i), value);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static NumberPicker findWheel(View root) {
        if (root instanceof NumberPicker) return (NumberPicker) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                NumberPicker found = findWheel(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static EditText findEditText(View root) {
        if (root instanceof EditText) return (EditText) root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText found = findEditText(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
