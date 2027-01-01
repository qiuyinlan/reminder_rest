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

/** 红/黑红包悬浮窗设置：正向/负向软件名单、一圈时长、随机经验与扣减规则。 */
public final class RedPacketSettingsActivity extends Activity {
    private boolean pendingEnable;
    private TextView switchView;
    private TextView positiveCount;
    private TextView negativeCount;
    private TextView summary;
    private TextView lapLabel;
    private TextView lapValue;
    private TextView rewardLabel;
    private int lapSeconds;
    private EditText minInput;
    private EditText maxInput;
    private EditText penaltyInput;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        if (pendingEnable && Settings.canDrawOverlays(this)) {
            pendingEnable = false;
            setOn(true);
        }
        refreshSummary();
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
        TextView title = text("红包悬浮窗", 22, UiPalette.INK, true);
        title.setPadding(dp(12), 0, 0, 0);
        header.addView(title);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout toggle = card();
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        View packetBadge = new View(this);
        GradientDrawable badgeShape = new GradientDrawable();
        badgeShape.setCornerRadius(dp(8));
        badgeShape.setColors(new int[]{0xffe64340, 0xff2b2b2b},
                new float[]{0f, 0.5f});
        badgeShape.setOrientation(GradientDrawable.Orientation.TL_BR);
        packetBadge.setBackground(badgeShape);
        toggle.addView(packetBadge, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout toggleCopy = new LinearLayout(this);
        toggleCopy.setOrientation(LinearLayout.VERTICAL);
        toggleCopy.setPadding(dp(11), 0, 0, 0);
        toggleCopy.addView(text("开启红包悬浮窗", 16, UiPalette.INK, true));
        toggleCopy.addView(text("正向红红包攒经验 · 负向黑红包扣余额",
                12, UiPalette.MUTED, false));
        toggle.addView(toggleCopy, new LinearLayout.LayoutParams(0, -2, 1f));
        switchView = text("", 13, UiPalette.ACCENT, true);
        switchView.setGravity(Gravity.CENTER);
        switchView.setPadding(dp(12), dp(7), dp(12), dp(7));
        switchView.setBackground(round(UiPalette.PALE, 12));
        toggle.addView(switchView);
        toggle.setOnClickListener(v -> toggleOn());
        body.addView(toggle, cardParams());

        body.addView(sectionLabel("软件名单"), sectionParams());
        body.addView(appCard("正向软件 · 红色红包", "点进去按使用时长正向攒经验",
                0xffe64340, RedPacketStore.positive(this).size(), "positive", true), cardParams());
        body.addView(appCard("负向软件 · 黑色红包", "点进去红包变黑，按使用时长扣减余额",
                0xff444444, RedPacketStore.negative(this).size(), "negative", false), cardParams());

        body.addView(sectionLabel("一圈规则"), sectionParams());
        LinearLayout rules = card();
        rules.setOrientation(LinearLayout.VERTICAL);
        lapLabel = text("一圈时长（可精确到秒）", 13, UiPalette.MUTED, true);
        rules.addView(lapLabel);
        lapSeconds = RedPacketStore.lapSeconds(this);
        LinearLayout lapRow = new LinearLayout(this);
        lapRow.setGravity(Gravity.CENTER_VERTICAL);
        lapRow.setPadding(dp(12), dp(10), dp(12), dp(10));
        lapRow.setBackground(round(UiPalette.PALE, 12));
        lapValue = text("", 16, UiPalette.INK, true);
        lapRow.addView(lapValue, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView lapEdit = text("滚轮设置 ›", 12, UiPalette.ACCENT, true);
        lapRow.addView(lapEdit);
        lapRow.setOnClickListener(v -> WheelPicker.duration(this, "一圈转多久",
                RedPacketStore.MAX_LAP_SECONDS, lapSeconds, picked -> {
                    lapSeconds = picked;
                    refreshLapLabel();
                }).show());
        rules.addView(lapRow, inputParams());
        refreshLapLabel();

        rewardLabel = text("正向每圈随机经验（最小 ~ 最大）", 13, UiPalette.MUTED, true);
        rules.addView(rewardLabel, labelParams());
        LinearLayout rewardRow = new LinearLayout(this);
        minInput = numberInput(String.valueOf(RedPacketStore.rewardMin(this)));
        maxInput = numberInput(String.valueOf(RedPacketStore.rewardMax(this)));
        rewardRow.addView(minInput, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView dash = text("~", 16, UiPalette.MUTED, false);
        dash.setGravity(Gravity.CENTER);
        rewardRow.addView(dash, new LinearLayout.LayoutParams(dp(24), -2));
        rewardRow.addView(maxInput, new LinearLayout.LayoutParams(0, -2, 1f));
        rules.addView(rewardRow, inputParams());

        TextView penaltyLabel = text("负向每圈扣减余额", 13, UiPalette.MUTED, true);
        rules.addView(penaltyLabel, labelParams());
        penaltyInput = numberInput(String.valueOf(RedPacketStore.penalty(this)));
        rules.addView(penaltyInput, inputParams());

        TextView save = text("保存规则", 15, Color.WHITE, true);
        save.setGravity(Gravity.CENTER);
        save.setBackground(round(UiPalette.ACCENT, 14));
        save.setOnClickListener(v -> saveRules());
        rules.addView(save, new LinearLayout.LayoutParams(-1, dp(46)) {
            { topMargin = dp(12); }
        });
        body.addView(rules, cardParams());

        LinearLayout stats = card();
        stats.setOrientation(LinearLayout.VERTICAL);
        stats.addView(text("今日与累计", 14, UiPalette.INK, true));
        summary = text("", 12, UiPalette.MUTED, false);
        summary.setPadding(0, dp(8), 0, 0);
        stats.addView(summary);
        body.addView(stats, cardParams());

        TextView note = text("说明：负向黑红包只扣减红包余额，最低到 0，不会倒扣已获得的等级经验；"
                + "每天最多结算 12 圈正向经验，避免刷分。锁屏期间不计时。",
                12, UiPalette.MUTED, false);
        note.setPadding(dp(6), dp(10), dp(6), 0);
        body.addView(note, cardParams());

        refreshSummary();
    }

    private View appCard(String title, String desc, int accent, int count,
                         String mode, boolean positive) {
        LinearLayout card = card();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        View badge = new View(this);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(accent);
        badge.setBackground(dot);
        card.addView(badge, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(text(title, 14, UiPalette.INK, true));
        copy.addView(text(desc, 11, UiPalette.MUTED, false));
        TextView countView = text("已选 " + count + " 个", 11, accent, true);
        countView.setPadding(0, dp(3), 0, 0);
        copy.addView(countView);
        if (positive) positiveCount = countView;
        else negativeCount = countView;
        card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView choose = text("选择", 13, UiPalette.ACCENT, true);
        choose.setGravity(Gravity.CENTER);
        choose.setPadding(dp(12), dp(7), dp(12), dp(7));
        choose.setBackground(round(UiPalette.PALE, 12));
        choose.setOnClickListener(v ->
                startActivity(new Intent(this, AppPickerActivity.class).putExtra("mode", mode)));
        card.addView(choose);
        return card;
    }

    private void refreshSummary() {
        if (switchView != null) {
            boolean on = RedPacketStore.isEnabled(this);
            switchView.setText(on ? "已开启" : "已关闭");
            switchView.setTextColor(on ? Color.WHITE : UiPalette.ACCENT);
            switchView.setBackground(on ? solid(0xff2f8c63, 12) : round(UiPalette.PALE, 12));
        }
        if (positiveCount != null) positiveCount.setText("已选 " + RedPacketStore.positive(this).size() + " 个");
        if (negativeCount != null) negativeCount.setText("已选 " + RedPacketStore.negative(this).size() + " 个");
        if (summary != null) {
            summary.setText("今日正向完成 " + RedPacketStore.lapsToday(this) + " 圈 · 今日获得 "
                    + RedPacketStore.expToday(this) + " 经验\n红包余额 " + RedPacketStore.balance(this));
        }
    }

    private void toggleOn() {
        boolean on = !RedPacketStore.isEnabled(this);
        if (on && Build.VERSION.SDK_INT >= 26 && !Settings.canDrawOverlays(this)) {
            pendingEnable = true;
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("先允许悬浮窗")
                    .setMessage("红包要浮在其它软件上面转圈，需要「显示在其他应用上层」权限。开完回来会自动开启。")
                    .setNegativeButton("取消", (d, w) -> pendingEnable = false)
                    .setPositiveButton("去开启", (d, w) -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (RuntimeException error) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())));
                        }
                    })
                    .create();
            FormKit.showStyled(this, dialog);
            return;
        }
        setOn(on);
    }

    private void setOn(boolean on) {
        RedPacketStore.setEnabled(this, on);
        if (on) {
            if (RedPacketStore.positive(this).isEmpty() && RedPacketStore.negative(this).isEmpty()) {
                Toast.makeText(this, "先选几个正向/负向软件，红包才会出现", Toast.LENGTH_LONG).show();
            }
            RedPacketBubbleService.sync(this);
        } else {
            RedPacketBubbleService.stop(this);
        }
        refreshSummary();
    }

    private void refreshLapLabel() {
        if (lapValue == null) return;
        int m = lapSeconds / 60;
        int s = lapSeconds % 60;
        lapValue.setText(m > 0
                ? String.format(java.util.Locale.ROOT, "%d 分 %02d 秒 · %d 秒", m, s, lapSeconds)
                : String.format(java.util.Locale.ROOT, "%d 秒", lapSeconds));
    }

    private void saveRules() {
        int min = parseInt(minInput, RedPacketStore.DEFAULT_REWARD_MIN);
        int max = parseInt(maxInput, RedPacketStore.DEFAULT_REWARD_MAX);
        int penalty = parseInt(penaltyInput, RedPacketStore.DEFAULT_PENALTY);
        RedPacketStore.setLapSeconds(this, lapSeconds);
        RedPacketStore.setRewardRange(this, min, max);
        RedPacketStore.setPenalty(this, penalty);
        minInput.setText(String.valueOf(RedPacketStore.rewardMin(this)));
        maxInput.setText(String.valueOf(RedPacketStore.rewardMax(this)));
        penaltyInput.setText(String.valueOf(RedPacketStore.penalty(this)));
        RedPacketBubbleService.sync(this);
        Toast.makeText(this, "已保存：一圈 " + RedPacketStore.lapSeconds(this)
                + " 秒 · 正向 +" + RedPacketStore.rewardMin(this) + "~" + RedPacketStore.rewardMax(this)
                + " · 负向 -" + RedPacketStore.penalty(this), Toast.LENGTH_LONG).show();
    }

    private static int parseInt(EditText input, int fallback) {
        try {
            return Integer.parseInt(input.getText().toString().trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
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
