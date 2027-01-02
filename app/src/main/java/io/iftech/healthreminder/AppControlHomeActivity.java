package io.iftech.healthreminder;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** 独立页面：应用管控与软件日志（不放在轻松陪伴 / 专注陪伴里）。 */
public final class AppControlHomeActivity extends Activity {

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        TextView status = findViewById(android.R.id.content).findViewWithTag("control_status");
        if (status instanceof TextView) {
            boolean on = AppControlStore.isEnabled(this);
            status.setText(on ? "已开启 · 少用应用先定用途与时长" : "未开启 · 点进应用管控设置打开开关");
            status.setTextColor(on ? UiPalette.ACCENT : UiPalette.MUTED);
        }
    }

    private void render() {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(UiPalette.PAGE);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18), dp(14), dp(18), dp(10));
        TextView back = text("‹", 29, UiPalette.INK, false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(Color.WHITE, 14));
        back.setContentDescription("返回");
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView title = text("应用管控", 26, UiPalette.INK, true);
        title.setPadding(dp(12), 0, 0, 0);
        FormKit.heading(title);
        header.addView(title);
        screen.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(6), dp(16), dp(12));
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView status = text("", 12, UiPalette.MUTED, false);
        status.setTag("control_status");
        status.setPadding(dp(4), 0, dp(4), dp(14));
        body.addView(status);

        body.addView(entry("应用管控", "想少用 / 想多用 · 次数与时长上限 · 倒计时悬浮窗",
                AppControlSettingsActivity.class, "管控"), new LinearLayout.LayoutParams(-1, -2));
        body.addView(entry("软件日志", "今天什么时候用了哪些少用应用 · 打开要做什么 / 实际做了什么 · 导出报告",
                AppUsageLogActivity.class, "日志"), cardParams());

        TextView note = text("这是独立页面，和「轻松陪伴 / 专注陪伴」分开。需要开启悬浮窗与无障碍服务才能在下一次打开少用应用时生效。",
                12, UiPalette.MUTED, false);
        note.setPadding(dp(6), dp(14), dp(6), 0);
        body.addView(note, cardParams());

        screen.addView(BottomNavigationBar.create(this, BottomNavigationBar.APP_CONTROL,
                () -> open(MainActivity.class), () -> open(TaskActivity.class),
                () -> open(RecordsActivity.class), () -> open(CompanionLandingActivity.class),
                () -> open(StatsActivity.class), null),
                BottomNavigationBar.layout(this));
        setContentView(screen);
    }

    private View entry(String label, String desc, Class<?> destination, String badge) {
        LinearLayout card = card();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark = text(badge, 15, Color.WHITE, true);
        mark.setGravity(Gravity.CENTER);
        mark.setMinHeight(dp(42));
        mark.setPadding(dp(10), 0, dp(10), 0);
        mark.setBackground(round(UiPalette.ACCENT, 12));
        card.addView(mark, new LinearLayout.LayoutParams(dp(52), dp(42)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(12), 0, dp(8), 0);
        copy.addView(text(label, 16, UiPalette.INK, true));
        copy.addView(text(desc, 11, UiPalette.MUTED, false), new LinearLayout.LayoutParams(-1, -2) {
            { topMargin = dp(5); }
        });
        card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(text("›", 24, UiPalette.ACCENT, false));
        card.setContentDescription(label);
        FormKit.pressFeedback(card, 14);
        card.setOnClickListener(v -> startActivity(new Intent(this, destination)));
        return card;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        c.setBackground(round(Color.WHITE, 16));
        c.setElevation(dp(1));
        return c;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
        return p;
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

    private void open(Class<?> destination) {
        startActivity(new Intent(this, destination));
        overridePendingTransition(0, 0);
        finish();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
