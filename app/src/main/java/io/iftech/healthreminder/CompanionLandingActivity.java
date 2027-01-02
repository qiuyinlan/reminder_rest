package io.iftech.healthreminder;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class CompanionLandingActivity extends Activity {
    private ObjectAnimator breatheX;
    private ObjectAnimator breatheY;
    private boolean focusMode;
    private int minutes = FocusControls.DEFAULT_MINUTES;
    private TextView lightOption;
    private TextView focusOption;
    private LinearLayout duration;
    private TextView detail;
    private TextView subjectButton;
    private CompanionSubject subject = CompanionSubject.EMPTY;
    private TextView start;
    private ImageView mascot;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        if (state != null) {
            focusMode = state.getBoolean("focus");
            minutes = state.getInt("minutes", FocusControls.DEFAULT_MINUTES);
            subject = new CompanionSubject(state.getString("subject"), state.getInt("source", -1),
                    state.getInt("color", -1));
        }

        LinearLayout screen = column();
        screen.setBackground(UiPalette.page());

        TextView title = FormKit.text(this, "专注", 26, UiPalette.INK, true);
        title.setPadding(dp(20), dp(14), dp(20), dp(12));
        FormKit.heading(title);
        screen.addView(title, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = column();
        content.setPadding(dp(16), 0, dp(16), dp(12));
        scroll.addView(content);
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout modes = FormKit.segmentGroup(this);
        lightOption = FormKit.segmentOption(this, "轻松陪伴", true);
        focusOption = FormKit.segmentOption(this,
                MembershipPolicy.PRO_OPEN_TO_ALL ? "专注陪伴" : "专注陪伴  PRO", false);
        modes.addView(lightOption, new LinearLayout.LayoutParams(0, -2, 1));
        modes.addView(focusOption, new LinearLayout.LayoutParams(0, -2, 1));
        lightOption.setOnClickListener(v -> setFocusMode(false));
        focusOption.setOnClickListener(v -> {
            if (!MembershipPolicy.requiresMembershipForFocusMode(true)) setFocusMode(true);
            else MembershipAccess.requirePremium(this, "专注陪伴为会员功能", active -> {
                if (active) setFocusMode(true);
            });
        });
        content.addView(modes);

        LinearLayout illustration = new LinearLayout(this);
        illustration.setGravity(Gravity.CENTER);
        illustration.setBackground(FormKit.round(this,
                UiPalette.blend(UiPalette.PAGE, UiPalette.SOFT, 0.32f), 20));
        mascot = new ImageView(this);
        mascot.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mascot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        illustration.addView(mascot, new LinearLayout.LayoutParams(dp(158), dp(166)));
        LinearLayout.LayoutParams artwork = new LinearLayout.LayoutParams(-1, dp(176));
        artwork.topMargin = dp(18);
        content.addView(illustration, artwork);
        breatheX = breathe(View.SCALE_X);
        breatheY = breathe(View.SCALE_Y);

        duration = FormKit.timeField(this, "专注时长", minutes + " 分钟");
        duration.setBackground(null);
        duration.setMinimumHeight(dp(48));
        duration.setOnClickListener(v -> FocusControls.pickMinutes(this, minutes, "确定", picked -> {
            minutes = picked;
            refresh();
        }));
        LinearLayout options = column();
        options.setBackground(FormKit.round(this, Color.WHITE, 16));
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-1, -2);
        timeParams.topMargin = dp(16);
        content.addView(options, timeParams);
        options.addView(duration, new LinearLayout.LayoutParams(-1, -2));
        View divider = new View(this);
        divider.setBackgroundColor(UiPalette.hairline());
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, dp(1));
        line.setMargins(dp(12), 0, dp(12), 0);
        options.addView(divider, line);
        subjectButton = FormKit.text(this, subject.label(), 14, UiPalette.ACCENT, true);
        subjectButton.setMinHeight(dp(44));
        subjectButton.setGravity(Gravity.CENTER_VERTICAL);
        subjectButton.setPadding(dp(12), 0, dp(12), 0);
        FormKit.pressFeedback(subjectButton, 12);
        subjectButton.setOnClickListener(v -> CompanionSubject.choose(this, subject, picked -> {
            subject = picked;
            refresh();
        }));
        options.addView(subjectButton, new LinearLayout.LayoutParams(-1, -2));

        detail = FormKit.text(this, "", 13, UiPalette.MUTED, false);
        detail.setGravity(Gravity.CENTER);
        detail.setPadding(dp(8), dp(10), dp(8), dp(4));
        content.addView(detail);

        LinearLayout appControl = new LinearLayout(this);
        appControl.setOrientation(LinearLayout.VERTICAL);
        appControl.setPadding(dp(12), dp(2), dp(12), dp(2));
        appControl.setBackground(FormKit.round(this, Color.WHITE, 16));
        LinearLayout.LayoutParams controlParams = new LinearLayout.LayoutParams(-1, -2);
        controlParams.topMargin = dp(16);
        content.addView(appControl, controlParams);
        appControl.addView(controlRow("应用管控设置", "想少用 / 想多用 · 次数与时长 · 倒计时悬浮窗",
                AppControlSettingsActivity.class));
        View controlDivider = new View(this);
        controlDivider.setBackgroundColor(UiPalette.hairline());
        appControl.addView(controlDivider, new LinearLayout.LayoutParams(-1, dp(1)));
        appControl.addView(controlRow("软件使用日志", "今天的打开意图、实际复盘与用时 · 导出报告",
                AppUsageLogActivity.class));

        start = FormKit.text(this, "", 16, Color.WHITE, true);
        start.setGravity(Gravity.CENTER);
        start.setMinHeight(dp(48));
        start.setBackground(FormKit.round(this, UiPalette.ACCENT, 16));
        FormKit.pressFeedback(start, 16);
        start.setOnClickListener(v -> {
            if (!CompanionAudioService.hasActiveSession(this)
                    && MembershipPolicy.requiresMembershipForFocusMode(focusMode)) {
                MembershipAccess.requirePremium(this, "专注陪伴为会员功能", active -> {
                    if (active) startCompanion();
                });
            } else startCompanion();
        });
        LinearLayout.LayoutParams startParams = new LinearLayout.LayoutParams(-1, -2);
        startParams.setMargins(dp(16), dp(8), dp(16), dp(10));
        screen.addView(start, startParams);

        screen.addView(BottomNavigationBar.create(this, BottomNavigationBar.COMPANION,
                () -> open(MainActivity.class), () -> open(TaskActivity.class),
                () -> open(RecordsActivity.class), null, () -> open(StatsActivity.class)),
                BottomNavigationBar.layout(this));
        setContentView(screen);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        if (ValueAnimator.areAnimatorsEnabled()) {
            breatheX.start();
            breatheY.start();
        }
    }

    @Override protected void onPause() {
        breatheX.cancel();
        breatheY.cancel();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("focus", focusMode);
        state.putInt("minutes", minutes);
        state.putString("subject", subject.title);
        state.putInt("source", subject.source);
        state.putInt("color", subject.color);
        super.onSaveInstanceState(state);
    }

    private void refresh() {
        boolean running = CompanionAudioService.hasActiveSession(this);
        boolean focus = running ? CompanionAudioService.isFocusSession(this) : focusMode;
        FormKit.setSegmentSelected(lightOption, !focus);
        FormKit.setSegmentSelected(focusOption, focus);
        lightOption.setEnabled(!running);
        focusOption.setEnabled(!running);
        mascot.setImageResource(focus ? R.drawable.companion_reading : R.drawable.beans_relax);
        duration.setVisibility(focus && !running ? View.VISIBLE : View.GONE);
        subjectButton.setVisibility(focus && !running ? View.VISIBLE : View.GONE);
        subjectButton.setText(subject.label());
        ((View) duration.getParent()).setVisibility(focus && !running ? View.VISIBLE : View.GONE);
        FormKit.updateTimeField(duration, minutes + " 分钟");
        detail.setText(running ? "陪伴进行中"
                : focus ? "切换应用时会显示专注霸屏，到时自动结束。" : "切到后台也会继续陪伴。");
        start.setText(running ? "返回陪伴" : focus ? "开始专注" : "开始陪伴");
    }

    private void setFocusMode(boolean focus) {
        focusMode = focus;
        refresh();
    }

    private void startCompanion() {
        Intent intent = new Intent(this, CompanionActivity.class);
        if (!CompanionAudioService.hasActiveSession(this)) {
            if (focusMode) {
                ActivityTimeStore.Span task = ActivityTimeStore.running(this);
                if (task != null && task.focus != null) {
                    FormKit.showStyled(this, new AlertDialog.Builder(this)
                            .setTitle("任务专注进行中")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("查看", (d, w) -> open(RecordsActivity.class)).create());
                    return;
                }
                if (!FocusControls.requireAccess(this)) return;
            }
            intent.putExtra(CompanionAudioService.EXTRA_FOCUS_MINUTES, focusMode ? minutes : 0);
            if (focusMode) subject.put(intent);
        }
        startActivity(intent);
    }

    private ObjectAnimator breathe(android.util.Property<View, Float> axis) {
        ObjectAnimator animator = ObjectAnimator.ofFloat(mascot, axis, 1f, 1.06f, 1f);
        animator.setDuration(4200);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
        return animator;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout controlRow(String label, String desc, Class<?> destination) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(2), dp(11), dp(2), dp(11));
        row.addView(FormKit.text(this, label, 14, UiPalette.INK, true));
        row.addView(FormKit.text(this, desc, 11, UiPalette.MUTED, false));
        FormKit.pressFeedback(row, 12);
        row.setOnClickListener(v -> startActivity(new Intent(this, destination)));
        return row;
    }

    private void open(Class<?> destination) {
        startActivity(new Intent(this, destination));
        overridePendingTransition(0, 0);
        finish();
    }

    private int dp(int value) {
        return FormKit.dp(this, value);
    }
}
