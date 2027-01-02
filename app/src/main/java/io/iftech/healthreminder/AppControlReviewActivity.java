package io.iftech.healthreminder;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 结束本次使用：写一句「实际做了什么」复盘，并展示今天所选少用应用各自用了多久。 */
public final class AppControlReviewActivity extends Activity {
    public static final String EXTRA_PACKAGE = "review_package";
    public static final String EXTRA_INTENT = "review_intent";
    public static final String EXTRA_USED_MILLIS = "review_used_millis";
    public static final String EXTRA_PLANNED_MINUTES = "review_planned_minutes";

    private String pkg;
    private EditText actualInput;
    private TextView summary;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        pkg = getIntent().getStringExtra(EXTRA_PACKAGE);
        String intentText = getIntent().getStringExtra(EXTRA_INTENT);
        long used = getIntent().getLongExtra(EXTRA_USED_MILLIS, 0L);
        int planned = getIntent().getIntExtra(EXTRA_PLANNED_MINUTES, 0);
        render(intentText, used, planned);
    }

    @Override protected void onResume() {
        super.onResume();
        if (summary != null) summary.setText(AppControlStore.todaySummary(this, System.currentTimeMillis()));
    }

    @Override public void onBackPressed() {
        save();
        super.onBackPressed();
    }

    private void render(String intentText, long used, int planned) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiPalette.PAGE);
        root.setPadding(dp(18), dp(14), dp(18), dp(14));
        setContentView(root);

        TextView title = text("这次使用结束", 22, UiPalette.INK, true);
        title.setPadding(dp(4), dp(6), dp(4), dp(10));
        root.addView(title);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout info = card();
        info.setOrientation(LinearLayout.VERTICAL);
        info.addView(text(AppControlStore.labelFor(this, pkg), 17, UiPalette.INK, true));
        info.addView(text("计划 " + planned + " 分钟 · 实际 "
                + AppControlStore.formatMinutes(used) + " 分钟",
                13, UiPalette.ACCENT, true), labelParams());
        if (intentText != null && !intentText.isEmpty()) {
            info.addView(text("打开要干啥：" + intentText, 13, UiPalette.MUTED, false), labelParams());
        }
        body.addView(info, cardParams());

        LinearLayout review = card();
        review.setOrientation(LinearLayout.VERTICAL);
        review.addView(text("实际做了什么？", 14, UiPalette.INK, true));
        actualInput = new EditText(this);
        actualInput.setHint("写一句简短复盘，比如「只看了消息就退出了」");
        actualInput.setTextSize(14);
        actualInput.setTextColor(UiPalette.INK);
        actualInput.setHintTextColor(UiPalette.MUTED);
        actualInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        actualInput.setMinLines(2);
        actualInput.setGravity(Gravity.TOP);
        actualInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        actualInput.setBackground(UiPalette.inputBackground(this, Color.WHITE, 12));
        review.addView(actualInput, inputParams());
        body.addView(review, cardParams());

        LinearLayout today = card();
        today.setOrientation(LinearLayout.VERTICAL);
        today.addView(text("今天所选少用应用用了多久", 14, UiPalette.INK, true));
        summary = text(AppControlStore.todaySummary(this, System.currentTimeMillis()), 13, UiPalette.MUTED, false);
        summary.setPadding(0, dp(8), 0, 0);
        today.addView(summary);
        TextView log = text("查看软件使用日志 ›", 13, UiPalette.ACCENT, true);
        log.setPadding(0, dp(12), 0, 0);
        log.setOnClickListener(v -> {
            save();
            startActivity(new Intent(this, AppUsageLogActivity.class));
            finish();
        });
        today.addView(log);
        body.addView(today, cardParams());

        TextView done = text("保存复盘", 15, Color.WHITE, true);
        done.setGravity(Gravity.CENTER);
        done.setMinHeight(dp(48));
        done.setBackground(FormKit.round(this, UiPalette.ACCENT, 15));
        done.setOnClickListener(v -> {
            save();
            finish();
        });
        root.addView(done, new LinearLayout.LayoutParams(-1, -2) {
            { topMargin = dp(12); }
        });
    }

    private void save() {
        if (actualInput == null || pkg == null) return;
        String actual = actualInput.getText().toString().trim();
        if (actual.isEmpty()) return;
        boolean ok = AppControlStore.setActualForRecent(this, pkg, actual,
                System.currentTimeMillis());
        if (ok) Toast.makeText(this, "复盘已记下", Toast.LENGTH_SHORT).show();
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(round(Color.WHITE, 16));
        card.setElevation(dp(1));
        return card;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
        return p;
    }

    private LinearLayout.LayoutParams labelParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        return p;
    }

    private LinearLayout.LayoutParams inputParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        return p;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return view;
    }

    private android.graphics.drawable.GradientDrawable round(int color, int radius) {
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(UiPalette.surface(color));
        shape.setCornerRadius(dp(radius));
        shape.setStroke(dp(1), UiPalette.BORDER);
        return shape;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
