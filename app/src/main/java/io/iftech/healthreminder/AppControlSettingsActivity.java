package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** 应用管控设置：想少用 / 想多用名单、少用应用的次数与时长上限、日志入口。 */
public final class AppControlSettingsActivity extends Activity {
    private boolean pendingEnable;
    private TextView switchView;
    private TextView limitedCount;
    private TextView positiveCount;
    private LinearLayout limitedList;
    private TextView summary;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        AppWatchService.controlScreenVisible(true);
        if (pendingEnable && Settings.canDrawOverlays(this)) {
            pendingEnable = false;
            setOn(true);
        }
        refresh();
    }

    @Override protected void onPause() {
        AppWatchService.controlScreenVisible(false);
        super.onPause();
    }

    private void render() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(12), dp(18), dp(16));
        root.setBackgroundColor(UiPalette.PAGE);
        setContentView(root);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 29, UiPalette.INK, false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(Color.WHITE, 14));
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView title = text("应用管控", 22, UiPalette.INK, true);
        title.setPadding(dp(12), 0, 0, 0);
        header.addView(title);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout toggle = card();
        toggle.setOrientation(LinearLayout.HORIZONTAL);
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        View badge = new View(this);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(0xffe64340);
        badge.setBackground(dot);
        toggle.addView(badge, new LinearLayout.LayoutParams(dp(26), dp(26)));
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(11), 0, 0, 0);
        copy.addView(text("开启应用管控与倒计时", 16, UiPalette.INK, true));
        copy.addView(text("少用应用先定用途与时长 · 超限霸屏锁定", 12, UiPalette.MUTED, false));
        toggle.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        switchView = text("", 13, UiPalette.ACCENT, true);
        switchView.setGravity(Gravity.CENTER);
        switchView.setPadding(dp(12), dp(7), dp(12), dp(7));
        switchView.setBackground(round(UiPalette.PALE, 12));
        toggle.addView(switchView);
        toggle.setOnClickListener(v -> toggleOn());
        body.addView(toggle, cardParams());

        body.addView(sectionLabel("应用名单（点一下打钩）"), sectionParams());
        body.addView(appCard("想少用的应用", "打开先填意图与时长，超限锁上",
                0xff444444, "limited"), cardParams());
        LinearLayout blockCard = card();
        blockCard.setOrientation(LinearLayout.HORIZONTAL);
        blockCard.setGravity(Gravity.CENTER_VERTICAL);
        TextView blockCopy = text("定时屏蔽", 14, UiPalette.INK, true);
        blockCopy.setPadding(0, 0, dp(10), 0);
        blockCard.addView(blockCopy, new LinearLayout.LayoutParams(0, -2, 1f));
        blockCard.addView(text("按时间段拦截 · 规则设置 ›", 11, UiPalette.MUTED, false));
        blockCard.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        body.addView(blockCard, cardParams());

        LinearLayout quotaCard = card();
        quotaCard.setOrientation(LinearLayout.VERTICAL);
        quotaCard.addView(text("少用应用的今日上限", 14, UiPalette.INK, true));
        limitedList = new LinearLayout(this);
        limitedList.setOrientation(LinearLayout.VERTICAL);
        quotaCard.addView(limitedList, inputParams());
        body.addView(quotaCard, cardParams());

        body.addView(appCard("想多用的应用", "不弹门槛、不显示倒计时悬浮窗",
                UiPalette.ACCENT, "positive"), cardParams());

        body.addView(sectionLabel("记录"), sectionParams());
        LinearLayout logCard = card();
        logCard.setGravity(Gravity.CENTER_VERTICAL);
        logCard.addView(text("软件使用日志", 15, UiPalette.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        logCard.addView(text("查看 ›", 13, UiPalette.ACCENT, true));
        logCard.setOnClickListener(v -> startActivity(new Intent(this, AppUsageLogActivity.class)));
        body.addView(logCard, cardParams());

        LinearLayout stats = card();
        stats.setOrientation(LinearLayout.VERTICAL);
        stats.addView(text("今日已用（少用应用）", 14, UiPalette.INK, true));
        summary = text("", 12, UiPalette.MUTED, false);
        summary.setPadding(0, dp(8), 0, 0);
        stats.addView(summary);
        body.addView(stats, cardParams());

        TextView note = text("说明：需要开启「显示在其他应用上层」与无障碍服务「应用休息提醒」，"
                + "才能在切到少用应用时弹出霸屏页与倒计时悬浮窗；电话、系统设置始终放行。",
                12, UiPalette.MUTED, false);
        note.setPadding(dp(6), dp(10), dp(6), 0);
        body.addView(note, cardParams());

        refresh();
    }

    private View appCard(String title, String desc, int accent, String mode) {
        LinearLayout c = card();
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(accent);
        dot.setBackground(shape);
        c.addView(dot, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(11), 0, 0, 0);
        copy.addView(text(title, 14, UiPalette.INK, true));
        copy.addView(text(desc, 11, UiPalette.MUTED, false));
        TextView count = text("已选 0 个", 11, accent, true);
        count.setPadding(0, dp(3), 0, 0);
        copy.addView(count);
        if ("limited".equals(mode)) limitedCount = count;
        else positiveCount = count;
        c.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView choose = text("选择", 13, UiPalette.ACCENT, true);
        choose.setGravity(Gravity.CENTER);
        choose.setPadding(dp(12), dp(7), dp(12), dp(7));
        choose.setBackground(round(UiPalette.PALE, 12));
        choose.setOnClickListener(v ->
                startActivity(new Intent(this, AppPickerActivity.class).putExtra("mode", mode)));
        c.addView(choose);
        return c;
    }

    private void refresh() {
        if (switchView != null) {
            boolean on = AppControlStore.isEnabled(this);
            switchView.setText(on ? "已开启" : "已关闭");
            switchView.setTextColor(on ? Color.WHITE : UiPalette.ACCENT);
            switchView.setBackground(on ? solid(0xff2f8c63, 12) : round(UiPalette.PALE, 12));
        }
        if (limitedCount != null) limitedCount.setText("已选 " + AppControlStore.limited(this).size() + " 个");
        if (positiveCount != null) positiveCount.setText("已选 " + AppControlStore.positive(this).size() + " 个");
        if (summary != null) summary.setText(AppControlStore.todaySummary(this, System.currentTimeMillis()));
        renderQuotas();
    }

    private void renderQuotas() {
        if (limitedList == null) return;
        limitedList.removeAllViews();
        long now = System.currentTimeMillis();
        List<String> pkgs = new ArrayList<>(AppControlStore.limited(this));
        pkgs.sort((a, b) -> AppControlStore.labelFor(this, a)
                .compareTo(AppControlStore.labelFor(this, b)));
        if (pkgs.isEmpty()) {
            limitedList.addView(text("还没有选择想少用的应用", 12, UiPalette.MUTED, false));
            return;
        }
        for (String pkg : pkgs) {
            AppControlStore.Quota quota = AppControlStore.quota(this, pkg);
            int opens = AppControlStore.todayCount(this, pkg, now);
            long used = AppControlStore.todayUsedMillis(this, pkg, now);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(10), dp(10), dp(10));
            row.setBackground(round(UiPalette.PALE, 10));
            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.addView(text(AppControlStore.labelFor(this, pkg), 13, UiPalette.INK, true));
            info.addView(text("今日 " + opens + "/" + quota.opens + " 次 · "
                    + AppControlStore.formatMinutes(used) + "/" + quota.minutes + " min",
                    11, UiPalette.MUTED, false));
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView edit = text("设上限 ›", 12, UiPalette.ACCENT, true);
            row.addView(edit);
            row.setOnClickListener(v -> editQuota(pkg, quota));
            limitedList.addView(row, inputParams());
        }
    }

    private void editQuota(String pkg, AppControlStore.Quota quota) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(10), dp(16), dp(4));
        box.addView(text(AppControlStore.labelFor(this, pkg), 15, UiPalette.INK, true));
        box.addView(text("今日最多打开几次", 12, UiPalette.MUTED, true), labelParams());
        EditText opens = numberInput(String.valueOf(quota.opens));
        box.addView(opens, inputParams());
        box.addView(text("今日最多能用几分钟", 12, UiPalette.MUTED, true), labelParams());
        EditText minutes = numberInput(String.valueOf(quota.minutes));
        box.addView(minutes, inputParams());
        FormKit.showStyled(this, new AlertDialog.Builder(this)
                .setTitle("设置上限")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    boolean unlocked = AppControlStore.setQuota(this, pkg,
                            parseInt(opens, quota.opens), parseInt(minutes, quota.minutes));
                    refresh();
                    AppWatchService.refreshSleep();
                    String name = AppControlStore.labelFor(this, pkg);
                    String message;
                    if (unlocked) {
                        message = "已更新 " + name + " 的上限，并解除超限锁定";
                    } else if (AppControlStore.isLocked(this, pkg, System.currentTimeMillis())
                            && AppControlStore.REASON_LIMIT.equals(
                                    AppControlStore.lockReason(this, pkg, System.currentTimeMillis()))) {
                        message = "已更新上限，但今日用量仍超新上限，继续保持锁定";
                    } else {
                        message = "已更新 " + name + " 的上限";
                    }
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                }).create());
    }

    private void toggleOn() {
        boolean on = !AppControlStore.isEnabled(this);
        if (on && Build.VERSION.SDK_INT >= 26 && !Settings.canDrawOverlays(this)) {
            pendingEnable = true;
            FormKit.showStyled(this, new AlertDialog.Builder(this)
                    .setTitle("先允许悬浮窗")
                    .setMessage("倒计时悬浮窗需要「显示在其他应用上层」权限，开完回来会自动开启。"
                            + "还请在无障碍里启用「应用休息提醒」以识别前台应用。")
                    .setNegativeButton("取消", (d, w) -> pendingEnable = false)
                    .setPositiveButton("去开启", (d, w) -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (RuntimeException error) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())));
                        }
                    }).create());
            return;
        }
        setOn(on);
    }

    private void setOn(boolean on) {
        AppControlStore.setEnabled(this, on);
        if (on) {
            if (AppControlStore.limited(this).isEmpty()) {
                Toast.makeText(this, "先选几个想少用的应用", Toast.LENGTH_LONG).show();
            }
            CountdownBubbleService.sync(this);
            AppWatchService.refreshSleep();
        } else {
            CountdownBubbleService.stop(this);
        }
        refresh();
    }

    private int parseInt(EditText input, int fallback) {
        try { return Integer.parseInt(input.getText().toString().trim()); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    private EditText numberInput(String value) {
        EditText input = FormKit.input(this, InputType.TYPE_CLASS_NUMBER);
        input.setText(value);
        input.setSelection(input.getText().length());
        input.setTextColor(UiPalette.INK);
        input.setPadding(dp(12), dp(9), dp(12), dp(9));
        input.setBackground(UiPalette.inputBackground(this, Color.WHITE, 12));
        return input;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        card.setBackground(round(Color.WHITE, 16));
        card.setElevation(dp(1));
        return card;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        return p;
    }

    private LinearLayout.LayoutParams sectionParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(18);
        p.bottomMargin = dp(2);
        return p;
    }

    private LinearLayout.LayoutParams labelParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
        return p;
    }

    private LinearLayout.LayoutParams inputParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        return p;
    }

    private TextView sectionLabel(String value) {
        TextView view = text(value, 13, UiPalette.MUTED, true);
        view.setPadding(dp(4), 0, 0, 0);
        return view;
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
        shape.setStroke(dp(1), UiPalette.BORDER);
        return shape;
    }

    private GradientDrawable solid(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
