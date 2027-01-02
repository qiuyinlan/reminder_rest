package io.iftech.healthreminder;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 少用应用的打开门槛：先确认「你真的要打开吗」并展示今日次数/时长，确认后填用途、选本次时长才放行。 */
public final class AppControlGateActivity extends Activity {
    public static final String EXTRA_PACKAGE = "gate_package";

    private static final int BG = 0xff08110c;
    private static final int CARD = 0xff12221a;
    private static final int LIME = 0xffd4ff7a;
    private static final int GREEN = 0xffb7e894;
    private static final int WHITE = 0xfff5faf5;
    private static final int DIM = 0xff90a99a;
    private static final int LINE = 0xff2b4638;

    private String pkg;
    private String preset = "";
    private boolean confirmed;
    private EditText intentInput;
    private TextView plannedLabel;
    private NumberPicker minutesWheel;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        pkg = getIntent().getStringExtra(EXTRA_PACKAGE);
        if (pkg == null || pkg.isEmpty() || !AppControlStore.limited(this).contains(pkg)) {
            finish();
            return;
        }
        render();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String next = intent.getStringExtra(EXTRA_PACKAGE);
        if (next != null && !next.equals(pkg)) {
            pkg = next;
            preset = "";
            confirmed = false;
            render();
        }
    }

    /** 返回键不能跳过门槛，只能回桌面。 */
    @Override public void onBackPressed() {
        goHome();
    }

    private void render() {
        if (confirmed) renderPlan(); else renderConfirm();
    }

    /** 第一步：先问用户是否真的要打开，附今日次数和时长；「不是」直接回桌面。 */
    private void renderConfirm() {
        AppControlStore.Quota quota = AppControlStore.quota(this, pkg);
        String appName = AppControlStore.labelFor(this, pkg);
        int opens = AppControlStore.todayCount(this, pkg, System.currentTimeMillis());
        long used = AppControlStore.todayUsedMillis(this, pkg, System.currentTimeMillis());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(BG);
        root.setPadding(dp(24), dp(26), dp(24), dp(26));
        setContentView(root);

        TextView title = text("你真的要打开吗？", 26, WHITE, true);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView appLabel = text("「" + appName + "」", 14, DIM, false);
        appLabel.setGravity(Gravity.CENTER);
        appLabel.setPadding(0, dp(10), 0, 0);
        root.addView(appLabel);

        TextView stats = text("今天已经打开 " + opens + "/" + quota.opens + " 次\n今日已使用 "
                + AppControlStore.formatMinutes(used) + "/" + quota.minutes + " min",
                20, GREEN, true);
        stats.setGravity(Gravity.CENTER);
        stats.setLineSpacing(dp(4), 1.15f);
        stats.setPadding(0, dp(22), 0, 0);
        root.addView(stats);

        TextView yes = text("是", 16, BG, true);
        yes.setGravity(Gravity.CENTER);
        yes.setMinHeight(dp(52));
        yes.setContentDescription("是");
        yes.setBackground(darkRound(LIME, 26));
        FormKit.pressFeedback(yes, 14);
        yes.setOnClickListener(v -> {
            confirmed = true;
            render();
        });
        root.addView(yes, new LinearLayout.LayoutParams(-1, -2) {
            { topMargin = dp(30); }
        });

        TextView no = text("不是，我的时间属于我", 14, WHITE, false);
        no.setGravity(Gravity.CENTER);
        no.setMinHeight(dp(52));
        no.setContentDescription("不是，我的时间属于我");
        no.setBackground(darkRound(CARD, 26));
        FormKit.pressFeedback(no, 14);
        no.setOnClickListener(v -> goHome());
        root.addView(no, new LinearLayout.LayoutParams(-1, -2) {
            { topMargin = dp(10); }
        });
    }

    /** 第二步：填用途、选时长，然后「进入应用」。 */
    private void renderPlan() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(22), dp(26), dp(22), dp(22));
        setContentView(root);

        TextView title = text("打开之后，你准备做什么？", 23, WHITE, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(8), 0, dp(4));
        root.addView(title);

        TextView appLabel = text("即将打开「" + AppControlStore.labelFor(this, pkg) + "」", 12, DIM, false);
        appLabel.setGravity(Gravity.CENTER);
        root.addView(appLabel);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout purposeCard = darkCard();
        purposeCard.addView(text("这次打开要干啥？", 14, WHITE, true));
        intentInput = new EditText(this);
        intentInput.setHint("写一句具体用途，比如「查一个快递」");
        intentInput.setTextSize(14);
        intentInput.setTextColor(WHITE);
        intentInput.setHintTextColor(DIM);
        intentInput.setSingleLine(true);
        intentInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        intentInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        intentInput.setBackground(darkRound(0xff0d1a14, 12));
        purposeCard.addView(intentInput, inputParams());

        LinearLayout presets = new LinearLayout(this);
        presets.setPadding(0, dp(10), 0, 0);
        presets.addView(presetChip("逛", LIME, v -> chooseShop()));
        presets.addView(presetChip("学", GREEN, v -> choosePreset("学", 25)));
        presets.addView(presetChip("任务", GREEN, v -> choosePreset("任务", 15)));
        purposeCard.addView(presets, inputParams());
        TextView presetNote = text("点「逛」直接把这个应用锁上 30 分钟，不进入。", 11, DIM, false);
        presetNote.setPadding(0, dp(8), 0, 0);
        purposeCard.addView(presetNote);
        body.addView(purposeCard, cardParams());

        LinearLayout timeCard = darkCard();
        timeCard.addView(text("选一个时间轴，这次打算用多久", 14, WHITE, true));
        plannedLabel = text("10 分钟", 24, LIME, true);
        plannedLabel.setGravity(Gravity.CENTER);
        plannedLabel.setPadding(0, dp(6), 0, dp(2));
        timeCard.addView(plannedLabel);
        minutesWheel = darkWheel(1, AppControlStore.MAX_PLAN_MINUTES, 10);
        minutesWheel.setOnValueChangedListener((picker, oldVal, newVal) -> {
            styleDarkWheel(minutesWheel);
            refreshPlanned();
        });
        timeCard.addView(minutesWheel, new LinearLayout.LayoutParams(-1, dp(130)));

        LinearLayout shortcuts = new LinearLayout(this);
        shortcuts.setGravity(Gravity.CENTER);
        for (int value : new int[]{5, 10, 15, 25, 30}) {
            TextView chip = text(value + " 分", 12, GREEN, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setBackground(darkRound(CARD, 10));
            final int picked = value;
            chip.setOnClickListener(v -> minutesWheel.setValue(Math.min(
                    AppControlStore.MAX_PLAN_MINUTES, picked)));
            shortcuts.addView(chip);
        }
        timeCard.addView(shortcuts, inputParams());
        body.addView(timeCard, cardParams());

        TextView enter = text("进入应用", 16, BG, true);
        enter.setGravity(Gravity.CENTER);
        enter.setMinHeight(dp(52));
        enter.setContentDescription("进入应用");
        enter.setBackground(darkRound(LIME, 26));
        FormKit.pressFeedback(enter, 14);
        enter.setOnClickListener(v -> enterApp());
        root.addView(enter, new LinearLayout.LayoutParams(-1, -2) {
            { topMargin = dp(12); }
        });

        TextView home = text("返回，我的时间属于我", 14, WHITE, true);
        home.setGravity(Gravity.CENTER);
        home.setMinHeight(dp(52));
        home.setContentDescription("返回，我的时间属于我");
        home.setBackground(darkRound(CARD, 26));
        home.setPadding(0, dp(6), 0, dp(6));
        FormKit.pressFeedback(home, 14);
        home.setOnClickListener(v -> goHome());
        root.addView(home, new LinearLayout.LayoutParams(-1, -2) {
            { topMargin = dp(10); }
        });
    }

    /** 深色滚轮：用深色主题创建 NumberPicker，再把选中数字、滚动数字和分隔线全部显式调亮。 */
    private NumberPicker darkWheel(int min, int max, int value) {
        NumberPicker picker = new NumberPicker(new android.view.ContextThemeWrapper(
                this, android.R.style.Theme_Material));
        picker.setMinValue(min);
        picker.setMaxValue(max);
        picker.setWrapSelectorWheel(false);
        picker.setFormatter(number -> String.format(java.util.Locale.ROOT, "%02d", number));
        picker.setValue(Math.max(min, Math.min(max, value)));
        picker.setBackgroundColor(Color.TRANSPARENT);
        picker.setDescendantFocusability(NumberPicker.FOCUS_BLOCK_DESCENDANTS);
        styleDarkWheel(picker);
        picker.post(() -> styleDarkWheel(picker));
        return picker;
    }

    private void styleDarkWheel(NumberPicker picker) {
        for (int i = 0; i < picker.getChildCount(); i++) {
            View child = picker.getChildAt(i);
            if (child instanceof EditText) {
                EditText value = (EditText) child;
                value.setTextColor(WHITE);
                value.setTextSize(20);
                value.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                value.setBackgroundColor(Color.TRANSPARENT);
            }
        }
        try {
            java.lang.reflect.Field field = NumberPicker.class.getDeclaredField("mSelectorWheelPaint");
            field.setAccessible(true);
            Object paint = field.get(picker);
            if (paint instanceof Paint) ((Paint) paint).setColor(GREEN);
            java.lang.reflect.Field dividerField = NumberPicker.class.getDeclaredField("mSelectionDivider");
            dividerField.setAccessible(true);
            if (dividerField.get(picker) instanceof android.graphics.drawable.Drawable) {
                dividerField.set(picker, darkRound(0xff547a62, 1));
            }
        } catch (Exception ignored) { }
        picker.invalidate();
    }

    private TextView presetChip(String label, int color, View.OnClickListener onClick) {
        TextView chip = text(label, 14, color, true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(18), dp(9), dp(18), dp(9));
        chip.setBackground(darkRound(CARD, 12));
        chip.setContentDescription(label);
        FormKit.pressFeedback(chip, 10);
        chip.setOnClickListener(v -> {
            onClick.onClick(v);
            refreshPresetChips();
        });
        chip.setTag(label);
        return chip;
    }

    private void refreshPresetChips() {
        Object parent = intentInput == null ? null : intentInput.getParent();
        if (!(parent instanceof LinearLayout)) return;
        View presets = ((LinearLayout) parent).getChildAt(2);
        if (!(presets instanceof LinearLayout)) return;
        LinearLayout row = (LinearLayout) presets;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof TextView) {
                boolean selected = preset.equals(child.getTag());
                child.setBackground(darkRound(selected ? 0xff244532 : CARD, 12));
            }
        }
    }

    private void choosePreset(String chosen, int minutes) {
        preset = chosen;
        minutesWheel.setValue(Math.min(AppControlStore.MAX_PLAN_MINUTES, minutes));
        refreshPlanned();
    }

    private void chooseShop() {
        preset = AppControlStore.PRESET_SHOP;
        long now = System.currentTimeMillis();
        // 只锁这个应用的入口 30 分钟：回桌面后手机正常使用，再点进该应用才会被霸屏拦下。
        AppControlStore.lockFor(this, pkg, AppControlStore.SHOPPING_LOCK_MS, now);
        Toast.makeText(this, "「" + AppControlStore.labelFor(this, pkg)
                + "」已锁上 30 分钟，想逛的时候先歇一会儿", Toast.LENGTH_LONG).show();
        goHome();
    }

    private void refreshPlanned() {
        if (plannedLabel != null && minutesWheel != null) {
            plannedLabel.setText(minutesWheel.getValue() + " 分钟");
        }
    }

    private void enterApp() {
        String intent = intentInput.getText().toString().trim();
        if (intent.isEmpty()) {
            intentInput.setError("先写下这次打开要干啥");
            Toast.makeText(this, "先写下这次打开要干啥", Toast.LENGTH_SHORT).show();
            return;
        }
        long now = System.currentTimeMillis();
        int minutes = minutesWheel.getValue();
        if (!AppControlStore.startSession(this, pkg, intent, preset, minutes, now)) {
            Toast.makeText(this, "今天已达上限或已锁上，暂时不能打开", Toast.LENGTH_LONG).show();
            goHome();
            return;
        }
        AppWatchService.markSessionLaunched(pkg);
        CountdownBubbleService.sync(this);
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch != null) {
            try {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(launch);
            } catch (RuntimeException ignored) {
                Toast.makeText(this, "无法打开「" + AppControlStore.labelFor(this, pkg) + "」",
                        Toast.LENGTH_SHORT).show();
            }
        } else {
            Toast.makeText(this, "找不到「" + AppControlStore.labelFor(this, pkg) + "」的启动入口",
                    Toast.LENGTH_SHORT).show();
        }
        finish();
    }

    private void goHome() {
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) { }
        finish();
    }

    private LinearLayout darkCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(darkRound(CARD, 18));
        return card;
    }

    private GradientDrawable darkRound(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        shape.setStroke(dp(1), LINE);
        return shape;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(12);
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
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
