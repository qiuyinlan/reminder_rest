package io.iftech.healthreminder;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Collections;

/** Accessibility overlay, not a lock screen: system bars/navigation remain accessible. */
final class SleepBlockWindow {
    private final Context context;
    private final WindowManager manager;
    private View view;
    private TextView titleLabel;
    private TextView untilLabel;
    private TextView detailLabel;
    private Class<? extends Activity> focusDestination;
    private long retryFocusAfter;
    private boolean appLimit;

    SleepBlockWindow(Context context) {
        this.context = context;
        manager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }
    void show(long end) {
        show("该放下手机了", end);
    }

    /** 1 分钟测试锁机：标题明确是测试，避免误以为真的到了睡觉时间。 */
    void showTest(long end) {
        show("测试锁机中", end);
    }

    /** 休息霸屏：和睡眠拦截共用遮挡层，只换标题。 */
    void showRest(long end, String title) {
        show(title == null || title.trim().isEmpty() ? "该休息一下了" : title.trim(), end);
    }

    void showFocus(String task, long millis, Class<? extends Activity> destination, Runnable reopen) {
        if (millis <= 0) {
            hide();
            return;
        }
        if (SystemClock.elapsedRealtime() < retryFocusAfter) return;
        long seconds = (millis + 999) / 1000;
        String remaining = String.format(java.util.Locale.getDefault(), "还剩 %02d:%02d",
                seconds / 60, seconds % 60);
        show("专注进行中", task, remaining, destination, reopen);
    }

    /** 应用管控超限 /「逛」锁 30 分钟：全屏霸屏，不能进入目标应用。 */
    void showAppLimit(String pkg, String reason, long lockUntil, long now) {
        if (lockUntil <= now) {
            hide();
            return;
        }
        String name = AppControlStore.labelFor(context, pkg);
        String titleText = "「" + name + "」已锁上";
        String detail = (reason == null || reason.isEmpty() ? "" : reason + "\n")
                + AppControlStore.todaySummary(context, now);
        long left = lockUntil - now;
        String remaining = left >= 24 * 60 * 60 * 1000L
                ? "锁到明天"
                : "还剩 " + AppControlStore.clock(left);
        show(titleText, detail, remaining, null, null, true);
    }

    boolean showingAppLimit() { return appLimit && view != null; }

    private void show(String titleText, long end) {
        show(titleText, "", android.text.format.DateFormat.format("HH:mm", end) + " 自动结束",
                null, null, false);
    }

    private void show(String titleText, String detail, String remaining,
                      Class<? extends Activity> destination, Runnable reopen) {
        show(titleText, detail, remaining, destination, reopen, false);
    }

    private void show(String titleText, String detail, String remaining,
                      Class<? extends Activity> destination, Runnable reopen, boolean limit) {
        // 只有切换霸屏类型时才销毁重建；同一次应用锁定只更新文案，避免心跳刷新造成闪屏。
        if (limit) {
            if (!appLimit || view == null || focusDestination != null) {
                hide();
                appLimit = true;
            }
        } else {
            if (appLimit || focusDestination != destination) hide();
            appLimit = false;
        }
        // 系统可能在弹出音量面板/手势导航时把旧视图摘掉，及时补挂，避免闪回底层应用。
        if (view != null && view.getParent() == null) {
            view = null;
            titleLabel = null;
            untilLabel = null;
            detailLabel = null;
        }
        if (view != null) {
            titleLabel.setText(titleText);
            if (detailLabel != null) detailLabel.setText(detail);
            untilLabel.setText(remaining);
            return;
        }
        if (manager == null) return;
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        int padding = Math.round(24 * context.getResources().getDisplayMetrics().density);
        root.setPadding(padding, padding, padding, padding);
        boolean focus = destination != null;
        boolean themed = focus || !detail.isEmpty();
        if (themed) root.setBackground(UiPalette.page());
        else root.setBackgroundColor(ReminderArtworkCatalog.scenePageColor("sleep_scene"));
        TextView title = new TextView(context);
        titleLabel = title;
        title.setText(titleText);
        title.setTextSize(26);
        title.setTextColor(themed ? UiPalette.INK : ReminderArtworkCatalog.sceneTextColor("sleep_scene"));
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        if (!detail.isEmpty()) {
            detailLabel = FormKit.text(context, detail, 15, UiPalette.MUTED, false);
            detailLabel.setGravity(Gravity.CENTER);
            detailLabel.setPadding(0, FormKit.dp(context, 12), 0, 0);
            root.addView(detailLabel);
        }
        TextView until = new TextView(context);
        untilLabel = until;
        until.setText(remaining);
        until.setTextSize(themed ? 22 : 14);
        until.setTextColor(themed ? UiPalette.ACCENT : ReminderArtworkCatalog.sceneMutedColor("sleep_scene"));
        until.setPadding(0, padding, 0, 0);
        root.addView(until);
        if (focus) {
            TextView back = FormKit.text(context, "返回专注", 15, UiPalette.INK, true);
            back.setGravity(Gravity.CENTER);
            back.setMinHeight(FormKit.dp(context, 48));
            back.setPadding(padding, 0, padding, 0);
            back.setBackground(FormKit.round(context, UiPalette.SOFT, 14));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
            size.topMargin = padding;
            root.addView(back, size);
            back.setOnClickListener(v -> reopen.run());
        }
        // 超限霸屏：消费全部触摸，并排除全面屏底部/侧边手势，防止上滑或长按音量键绕过。
        if (limit) {
            root.setOnTouchListener((v, event) -> true);
            root.setFocusable(true);
            root.setFocusableInTouchMode(true);
            root.setOnKeyListener((v, keyCode, event) -> {
                // 锁定期间把返回键 / 侧滑返回手势吃掉，不穿透给底下的应用，
                // 避免被锁应用被一路退回豆芽或桌面；解锁后仍停在原来的页面。
                return keyCode == android.view.KeyEvent.KEYCODE_BACK
                        || keyCode == android.view.KeyEvent.KEYCODE_HOME;
            });
            if (Build.VERSION.SDK_INT >= 29) {
                root.setSystemGestureExclusionRects(
                        Collections.singletonList(new Rect(0, 0, 10000, 10000)));
            }
        }
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (!limit) flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags, PixelFormat.OPAQUE);
        params.setTitle(appLimit ? "AppLimitBlock" : focus ? "FocusBlock" : "SleepBlock");
        try {
            manager.addView(root, params);
            view = root;
            focusDestination = destination;
        } catch (RuntimeException e) {
            if (limit) {
                // 个别系统不接受可聚焦的无障碍霸屏，回退为不可聚焦再挂一次。
                try {
                    params.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                    manager.addView(root, params);
                    view = root;
                    focusDestination = destination;
                    return;
                } catch (RuntimeException ignored) { }
            }
            titleLabel = null;
            detailLabel = null;
            untilLabel = null;
            if (focus) retryFocusAfter = SystemClock.elapsedRealtime() + 10_000L;
            else SleepMode.prefs(context).edit().putBoolean("blocking", false).apply();
            Toast.makeText(context, focus ? "专注拦截暂时无法显示" : "休息拦截显示失败",
                    Toast.LENGTH_LONG).show();
            Log.w("SleepBlock", "Unable to display accessibility overlay", e);
        }
    }
    void hide() {
        if (view == null) return;
        try { manager.removeView(view); } catch (RuntimeException ignored) { }
        view = null;
        titleLabel = null;
        untilLabel = null;
        detailLabel = null;
        focusDestination = null;
        appLimit = false;
    }
}
