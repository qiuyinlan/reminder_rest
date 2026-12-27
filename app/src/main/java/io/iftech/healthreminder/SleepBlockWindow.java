package io.iftech.healthreminder;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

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

    void showFocus(String task, long millis, Class<? extends Activity> destination) {
        if (millis <= 0) {
            hide();
            return;
        }
        if (SystemClock.elapsedRealtime() < retryFocusAfter) return;
        long seconds = (millis + 999) / 1000;
        String remaining = String.format(java.util.Locale.getDefault(), "还剩 %02d:%02d",
                seconds / 60, seconds % 60);
        show("专注进行中", task, remaining, destination);
    }

    private void show(String titleText, long end) {
        show(titleText, "", android.text.format.DateFormat.format("HH:mm", end) + " 自动结束", null);
    }

    private void show(String titleText, String detail, String remaining,
                      Class<? extends Activity> destination) {
        if (focusDestination != destination) hide();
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
        if (focus) root.setBackground(UiPalette.page());
        else root.setBackgroundColor(ReminderArtworkCatalog.scenePageColor("sleep_scene"));
        TextView title = new TextView(context);
        titleLabel = title;
        title.setText(titleText);
        title.setTextSize(26);
        title.setTextColor(focus ? UiPalette.INK : ReminderArtworkCatalog.sceneTextColor("sleep_scene"));
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        if (focus) {
            detailLabel = FormKit.text(context, detail, 16, UiPalette.MUTED, false);
            detailLabel.setGravity(Gravity.CENTER);
            detailLabel.setPadding(0, FormKit.dp(context, 10), 0, 0);
            root.addView(detailLabel);
        }
        TextView until = new TextView(context);
        untilLabel = until;
        until.setText(remaining);
        until.setTextSize(focus ? 22 : 14);
        until.setTextColor(focus ? UiPalette.ACCENT : ReminderArtworkCatalog.sceneMutedColor("sleep_scene"));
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
            back.setOnClickListener(v -> {
                try {
                    context.startActivity(new Intent(context, destination)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                } catch (RuntimeException e) {
                    Toast.makeText(context, "请从桌面返回应用", Toast.LENGTH_SHORT).show();
                    Log.w("SleepBlock", "Unable to open focus activity", e);
                }
            });
        }
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.OPAQUE);
        params.setTitle(focus ? "FocusBlock" : "SleepBlock");
        try {
            manager.addView(root, params);
            view = root;
            focusDestination = destination;
        } catch (RuntimeException e) {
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
    }
}
