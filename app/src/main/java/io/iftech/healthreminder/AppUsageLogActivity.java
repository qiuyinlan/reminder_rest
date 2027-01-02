package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** App 使用日志：今天何时用了哪些少用应用、打开意图与实际复盘；右上角导出今日报告。 */
public final class AppUsageLogActivity extends Activity {

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        AppWatchService.controlScreenVisible(true);
        render();
    }

    @Override protected void onPause() {
        AppWatchService.controlScreenVisible(false);
        super.onPause();
    }

    private void render() {
        long now = System.currentTimeMillis();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiPalette.PAGE);
        root.setPadding(dp(18), dp(12), dp(18), dp(14));
        setContentView(root);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 29, UiPalette.INK, false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(Color.WHITE, 14));
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView title = text("软件使用日志", 21, UiPalette.INK, true);
        title.setPadding(dp(10), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView export = text("导出今日报告", 12, UiPalette.ACCENT, true);
        export.setGravity(Gravity.CENTER);
        export.setPadding(dp(10), dp(7), dp(10), dp(7));
        export.setBackground(round(UiPalette.PALE, 12));
        export.setContentDescription("导出今日软件使用报告");
        export.setOnClickListener(v -> exportReport(now));
        header.addView(export);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout summary = card();
        summary.setOrientation(LinearLayout.VERTICAL);
        summary.addView(text("今天 · 少用应用用时", 14, UiPalette.INK, true));
        summary.addView(text(AppControlStore.todaySummary(this, now), 13, UiPalette.MUTED, false),
                new LinearLayout.LayoutParams(-1, -2) {
                    { topMargin = dp(8); }
                });
        body.addView(summary, cardParams());

        List<AppControlStore.Session> list = AppControlStore.sessions(this, now);
        body.addView(text("使用明细（" + list.size() + " 次）", 13, UiPalette.MUTED, true),
                new LinearLayout.LayoutParams(-1, -2) {
                    { topMargin = dp(18); bottomMargin = dp(4); leftMargin = dp(4); }
                });
        if (list.isEmpty()) {
            TextView empty = text("今天还没有使用选中的少用应用。", 13, UiPalette.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(28), 0, dp(28));
            body.addView(empty);
            return;
        }
        for (AppControlStore.Session s : list) {
            body.addView(sessionCard(s, now), cardParams());
        }
    }

    private View sessionCard(AppControlStore.Session s, long now) {
        LinearLayout c = card();
        c.setOrientation(LinearLayout.VERTICAL);
        long used = s.endedAt == 0L ? Math.max(0L, now - s.startedAt) : s.usedMillis;
        StringBuilder head = new StringBuilder();
        head.append(DateFormat.format("HH:mm", s.startedAt)).append("  ")
                .append(AppControlStore.labelFor(this, s.pkg));
        if (!s.preset.isEmpty()) head.append(" · ").append(s.preset);
        c.addView(text(head.toString(), 14, UiPalette.INK, true));
        c.addView(text("计划 " + s.plannedMinutes + " 分钟 · 实际 "
                + AppControlStore.formatMinutes(used) + " 分钟",
                12, UiPalette.ACCENT, true), labelParams());
        if (!s.intent.isEmpty()) {
            c.addView(text("打开要做什么：" + s.intent, 12, UiPalette.MUTED, false), labelParams());
        }
        if (!s.actual.isEmpty()) {
            c.addView(text("实际做了什么：" + s.actual, 12, UiPalette.MUTED, false), labelParams());
        }
        return c;
    }

    private void exportReport(long now) {
        String report = AppControlStore.reportText(this, now);
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        boolean copied = false;
        if (clipboard != null) {
            try {
                clipboard.setPrimaryClip(ClipData.newPlainText("今日软件使用报告", report));
                copied = true;
            } catch (RuntimeException ignored) { }
        }
        Toast.makeText(this, copied ? "今日软件使用报告已复制，可以直接粘贴出去"
                : "已生成今日软件使用报告", Toast.LENGTH_LONG).show();
        TextView content = new TextView(this);
        content.setText(report);
        content.setTextSize(13);
        content.setTextColor(UiPalette.INK);
        content.setPadding(dp(18), dp(10), dp(18), dp(10));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        FormKit.showStyled(this, new AlertDialog.Builder(this)
                .setTitle("今日软件使用报告")
                .setView(scroll)
                .setPositiveButton("关闭", null)
                .create());
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setPadding(dp(14), dp(13), dp(14), dp(13));
        c.setBackground(round(Color.WHITE, 16));
        c.setElevation(dp(1));
        return c;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        return p;
    }

    private LinearLayout.LayoutParams labelParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(6);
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

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
