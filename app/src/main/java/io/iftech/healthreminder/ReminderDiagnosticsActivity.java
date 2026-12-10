package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlarmManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.app.NotificationManagerCompat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 排查「到点不提醒」：显示开关、权限、每条规则的下一闹钟，并可手动重排/测试。 */
public final class ReminderDiagnosticsActivity extends Activity {
    private LinearLayout content;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiPalette.page());
        setContentView(root);
        root.addView(header(), new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(8), dp(18), dp(24));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        render();
    }

    private LinearLayout header() {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18), dp(10), dp(18), dp(6));
        TextView back = text("‹", 29, UiPalette.INK, false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(Color.WHITE, 14));
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView title = text("提醒诊断", 22, UiPalette.INK, true);
        title.setPadding(dp(12), 0, 0, 0);
        header.addView(title);
        return header;
    }

    private void render() {
        content.removeAllViews();
        content.addView(card("状态", statusText()), margin());

        TextView previewTop = button("预览锁屏任务卡（8 秒）", true);
        previewTop.setOnClickListener(v -> {
            LockScreenCardService.preview(this);
            Toast.makeText(this, "已打开预览，8 秒后自动收", Toast.LENGTH_SHORT).show();
        });
        content.addView(previewTop, topMargin(12));
        content.addView(rulesCard(), margin());
        content.addView(card("锁屏任务卡", LockScreenCardService.status(this)), margin());
        content.addView(card("最近闹钟记录", debugText()), margin());

        LinearLayout logActions = new LinearLayout(this);
        logActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams logParams = margin();
        content.addView(logActions, logParams);
        TextView copyLog = button("复制全部日志", true);
        copyLog.setOnClickListener(v -> copyLog());
        logActions.addView(copyLog, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView clearLog = button("清空", false);
        clearLog.setOnClickListener(v -> {
            ReminderDebug.clear(this);
            render();
            Toast.makeText(this, "日志已清空", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(0, -2, 1f);
        clearParams.leftMargin = dp(9);
        logActions.addView(clearLog, clearParams);

        TextView overlaySettings = button("打开悬浮窗权限设置", false);
        overlaySettings.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException ignored) { }
        });
        content.addView(overlaySettings, topMargin(9));

        TextView appSettings = button("打开应用信息（找「锁屏显示」）", false);
        appSettings.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException ignored) { }
        });
        content.addView(appSettings, topMargin(9));

        TextView reschedule = button("重新安排全部提醒", true);
        reschedule.setOnClickListener(v -> {
            ReminderScheduler.update(this);
            ReminderDebug.note(this, "手动点击重新安排全部提醒");
            Toast.makeText(this, "已重新安排", Toast.LENGTH_SHORT).show();
            render();
        });
        content.addView(reschedule, topMargin(14));

        TextView purge = button("清理没有入口的遗留提醒", false);
        purge.setOnClickListener(v -> {
            int removed = ReminderSettings.purgeLegacyRules(this);
            ReminderScheduler.update(this);
            ReminderDebug.note(this, "手动清理遗留提醒 " + removed + " 条");
            Toast.makeText(this, removed > 0 ? "已清理 " + removed + " 条" : "没有遗留提醒",
                    Toast.LENGTH_SHORT).show();
            render();
        });
        content.addView(purge, topMargin(9));

        TextView testAlarm = button("测试霸屏页", false);
        testAlarm.setOnClickListener(v -> {
            startActivity(new Intent(this, ReminderActivity.class)
                    .putExtra("action", "测试提醒").putExtra("rule_id", -1));
        });
        content.addView(testAlarm, topMargin(9));

        TextView testTask = button("测试任务霸屏", false);
        testTask.setOnClickListener(v -> {
            ReminderSettings.Rule target = null;
            for (ReminderSettings.Rule rule : Tasks.today(this)) {
                if (rule.enabled) { target = rule; break; }
            }
            if (target == null) {
                Toast.makeText(this, "还没有任务，先加一条", Toast.LENGTH_SHORT).show();
                return;
            }
            ReminderDebug.note(this, "手动点击测试任务霸屏 rule=" + target.id + " title=" + target.title);
            ReminderReceiver.post(this, target.title, target.id);
        });
        content.addView(testTask, topMargin(9));

        TextView testReview = button("测试复盘霸屏", false);
        testReview.setOnClickListener(v -> {
            ReminderSettings.Rule review = ReviewStore.rule(this);
            if (review == null) {
                Toast.makeText(this, "还没有复盘提醒", Toast.LENGTH_SHORT).show();
                return;
            }
            ReminderDebug.note(this, "手动点击测试复盘霸屏 rule=" + review.id);
            ReminderReceiver.post(this, review.title, review.id);
        });
        content.addView(testReview, topMargin(9));

        TextView testNotify = button("测试通知/全屏", false);
        testNotify.setOnClickListener(v -> {
            ReminderDebug.note(this, "手动点击测试通知");
            ReminderReceiver.post(this, "测试提醒", -1);
            Toast.makeText(this, "已发出测试通知", Toast.LENGTH_SHORT).show();
        });
        content.addView(testNotify, topMargin(9));

        TextView openScreen = button("打开息屏提醒设置", false);
        openScreen.setOnClickListener(v -> startActivity(new Intent(this, ScreenOffSettingsActivity.class)));
        content.addView(openScreen, topMargin(9));
    }

    private String statusText() {
        AlarmManager alarms = (AlarmManager) getSystemService(ALARM_SERVICE);
        boolean exact = Build.VERSION.SDK_INT < 31 || (alarms != null && alarms.canScheduleExactAlarms());
        boolean notify = NotificationManagerCompat.from(this).areNotificationsEnabled();
        boolean overlay = Settings.canDrawOverlays(this);
        android.app.NotificationManager notifications =
                (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        boolean fullScreen = Build.VERSION.SDK_INT < 34
                || (notifications != null && notifications.canUseFullScreenIntent());
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        boolean battery = power != null && power.isIgnoringBatteryOptimizations(getPackageName());
        return "总开关：" + yesNo(ReminderSettings.enabled(this))
                + "\n息屏闹钟：" + yesNo(ReminderSettings.screenOffAlarm(this))
                + "\n精确闹钟权限：" + yesNo(exact)
                + "\n通知权限：" + yesNo(notify)
                + "\n悬浮窗权限：" + yesNo(overlay)
                + "\n全屏通知权限：" + (Build.VERSION.SDK_INT < 34 ? "系统无需" : yesNo(fullScreen))
                + "\n电池优化白名单：" + yesNo(battery)
                + "\n当前界面在前台：" + yesNo(ReminderApplication.isInForeground());
    }

    /** 每条规则一行，右侧可直接删除；没有界面入口的遗留规则会标出来。 */
    private View rulesCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(Color.WHITE, 18));
        box.setPadding(dp(16), dp(14), dp(16), dp(10));
        box.addView(text("规则的下一闹钟", 13, UiPalette.MUTED, true));

        List<ReminderSettings.Rule> rules = ReminderSettings.scheduledRules(this);
        if (rules.isEmpty()) {
            TextView empty = text("没有任何规则。", 13, UiPalette.MUTED, false);
            empty.setPadding(0, dp(8), 0, dp(4));
            box.addView(empty);
            return box;
        }
        for (final ReminderSettings.Rule rule : rules) box.addView(ruleRow(rule));
        return box;
    }

    private View ruleRow(final ReminderSettings.Rule rule) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        boolean legacy = !ReminderSettings.hasUiModule(rule.module);
        String label = moduleLabel(rule) + " · " + rule.title
                + (rule.enabled ? "" : "（已关闭）") + (legacy ? "（遗留，无入口）" : "");
        info.addView(text(label, 14, UiPalette.INK, false));
        long next = ReminderScheduler.scheduledAt(this, rule.id);
        TextView meta = text("下一闹钟：" + (next <= 0 ? "未安排" : time(next)),
                12, UiPalette.MUTED, false);
        meta.setPadding(0, dp(3), 0, 0);
        info.addView(meta);
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

        // 起床 / 睡眠是内置常规提醒，不适合在这里删，只给其他规则删除入口。
        if (rule.id < ReminderSettings.ROUTINE_WAKE_ID) {
            TextView delete = text("删除", 13, UiPalette.ACCENT, true);
            delete.setPadding(dp(12), dp(6), dp(4), dp(6));
            delete.setOnClickListener(v -> confirmDeleteRule(rule));
            row.addView(delete);
        }
        return row;
    }

    private void confirmDeleteRule(final ReminderSettings.Rule rule) {
        new android.app.AlertDialog.Builder(this)
                .setTitle("删掉这条提醒？")
                .setMessage(moduleLabel(rule) + " · " + rule.title + "\n下一闹钟会一起取消。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    ReminderSettings.deleteRule(this, rule.id);
                    ReminderDebug.note(this, "手动删除规则 id=" + rule.id + " title=" + rule.title);
                    Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                    render();
                })
                .show();
    }

    private String moduleLabel(ReminderSettings.Rule rule) {
        if (rule.isReviewModule()) return "复盘";
        if (rule.isTaskAllModule()) return "任务总览";
        if (rule.isTaskModule()) return "任务";
        if (rule.isBodyModule()) return "事项";
        if (rule.isSubtaskModule()) return "子任务";
        if (ReminderSettings.MODULE_BOARD.equals(rule.module)) return "宝箱";
        if ("habit".equals(rule.module)) return "微习惯";
        if (rule.id >= ReminderSettings.ROUTINE_WAKE_ID) return "常规";
        return "遗留(" + rule.module + ")";
    }

    private String debugText() {
        String log = ReminderDebug.all(this);
        return log.isEmpty() ? "还没有闹钟触发记录。" : log;
    }

    /** 把日志复制到剪贴板，用户直接粘贴给开发者。 */
    private void copyLog() {
        String log = ReminderDebug.all(this);
        if (log.isEmpty()) {
            Toast.makeText(this, "还没有日志", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            Toast.makeText(this, "剪贴板不可用", Toast.LENGTH_SHORT).show();
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("提醒日志", log));
        Toast.makeText(this, "已复制 " + log.length() + " 个字符", Toast.LENGTH_SHORT).show();
    }

    private LinearLayout card(String title, String body) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(13), dp(15), dp(13));
        card.setBackground(round(Color.WHITE, 16));
        card.setElevation(dp(1));
        card.addView(text(title, 15, UiPalette.INK, true));
        TextView detail = text(body, 12, UiPalette.MUTED, false);
        detail.setLineSpacing(dp(3), 1f);
        detail.setTextIsSelectable(true);
        detail.setPadding(0, dp(7), 0, 0);
        card.addView(detail);
        return card;
    }

    private TextView button(String label, boolean primary) {
        TextView view = text(label, 15, primary ? Color.WHITE : UiPalette.INK, true);
        view.setGravity(Gravity.CENTER);
        view.setBackground(primary ? round(UiPalette.ACCENT, 14) : round(Color.WHITE, 14));
        view.setPadding(0, dp(12), 0, dp(12));
        return view;
    }

    private LinearLayout.LayoutParams margin() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(10);
        return params;
    }

    private LinearLayout.LayoutParams topMargin(int dp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = this.dp(dp);
        return params;
    }

    private String time(long millis) {
        return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date(millis));
    }

    private String yesNo(boolean value) {
        return value ? "正常" : "未开启 / 未授权";
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(UiPalette.surface(color));
        shape.setCornerRadius(dp(radius));
        if (color == Color.WHITE) shape.setStroke(dp(1), UiPalette.BORDER);
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
