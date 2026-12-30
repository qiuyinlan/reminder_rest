package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CompanionPresentationTest {
    @Test public void firstFrameShowsNumbersBeforeTheServiceStarts() {
        Intent launch = new Intent().putExtra(CompanionAudioService.EXTRA_FOCUS_MINUTES, 25);
        try (org.robolectric.android.controller.ActivityController<? extends Activity> controller = Robolectric.buildActivity(CompanionActivity.class, launch)) {
            Activity activity = controller.create().get();
            View root = activity.findViewById(android.R.id.content);
            assertNotNull(find(root, value -> value.matches("还剩 \\d{2}:\\d{2}:\\d{2}")));
            assertNull(find(root, value -> value.contains("--:--")));
        }
    }

    @Test public void pendingTaskIsSelectableInTheFirstDialog() {
        try (org.robolectric.android.controller.ActivityController<? extends Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            ReminderSettings.Rule pending = FocusStore.createTaskRule(activity, "整理资料");
            ReminderSettings.Rule finished = FocusStore.createTaskRule(activity, "已经收尾");
            ReminderSettings.markCompleted(activity, finished.id, 1);
            AtomicReference<CompanionSubject> picked = new AtomicReference<>();
            CompanionSubject.choose(activity, CompanionSubject.EMPTY, picked::set);
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            View root = dialog.getWindow().getDecorView();
            TextView choice = find(root, "整理资料"::equals);
            assertNotNull(choice);
            assertNull(find(root, "已经收尾"::equals));
            choice.performClick();
            assertEquals(pending.id, picked.get().source);
        }
    }

    @Test public void settingsGroupsKeepTheMainEntries() {
        try (org.robolectric.android.controller.ActivityController<? extends Activity> controller = Robolectric.buildActivity(SettingsActivity.class)) {
            View root = controller.create().get().findViewById(android.R.id.content);
            // 「今日三件事」自设目标数量入口已废除，首页改为固定 3 条自动抽取
            for (String label : new String[]{"息屏提醒", "提醒权限检查", "任务与记录",
                    "会员与账号", "全部数据备份", "恢复全部数据"}) {
                assertNotNull(label, find(root, label::equals));
            }
        }
    }

    private static TextView find(View view, Predicate<String> match) {
        if (view instanceof TextView && match.test(((TextView) view).getText().toString())) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = find(group.getChildAt(i), match);
                if (found != null) return found;
            }
        }
        return null;
    }
}
