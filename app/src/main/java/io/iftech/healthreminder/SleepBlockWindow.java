package io.iftech.healthreminder;

import android.content.Context;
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

    private void show(String titleText, long end) {
        if (view != null) {
            if (titleLabel != null) titleLabel.setText(titleText);
            if (untilLabel != null) untilLabel.setText(android.text.format.DateFormat.format("HH:mm", end) + " 自动结束");
            return;
        }
        if (manager == null) return;
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        int padding = Math.round(24 * context.getResources().getDisplayMetrics().density);
        root.setPadding(padding, padding, padding, padding);
        root.setBackgroundColor(ReminderArtworkCatalog.scenePageColor("sleep_scene"));
        TextView title = new TextView(context);
        titleLabel = title;
        title.setText(titleText);
        title.setTextSize(26);
        title.setTextColor(ReminderArtworkCatalog.sceneTextColor("sleep_scene"));
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView until = new TextView(context);
        untilLabel = until;
        until.setText(android.text.format.DateFormat.format("HH:mm", end) + " 自动结束");
        until.setTextSize(14);
        until.setTextColor(ReminderArtworkCatalog.sceneMutedColor("sleep_scene"));
        until.setPadding(0, padding, 0, 0);
        root.addView(until);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(-1, -1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.OPAQUE);
        params.setTitle("SleepBlock");
        try { manager.addView(root, params); view = root; }
        catch (RuntimeException e) {
            SleepMode.prefs(context).edit().putBoolean("blocking", false).apply();
            android.widget.Toast.makeText(context, "睡眠拦截显示失败，本次未拦截", android.widget.Toast.LENGTH_LONG).show();
            android.util.Log.w("SleepBlock", "Unable to display sleep overlay", e);
        }
    }
    void hide() {
        if (view == null) return;
        try { manager.removeView(view); } catch (RuntimeException ignored) { }
        view = null;
        titleLabel = null;
        untilLabel = null;
    }
}
