package io.iftech.healthreminder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.app.NotificationCompat;

/** 倒计时悬浮窗：仅在少用应用的有效会话中显示剩余时间，点一下回到豆芽结束并复盘。 */
public final class CountdownBubbleService extends Service {
    private static final String CHANNEL = "countdown_bubble";
    private static final int NOTICE_ID = 4310;
    private static final String ACTION_REFRESH = "io.iftech.healthreminder.COUNTDOWN_REFRESH";

    private static CountdownBubbleService running;

    private WindowManager windowManager;
    private WindowManager.LayoutParams params;
    private View view;
    private TextView timeLabel;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            AppControlStore.Session active = AppControlStore.activeSession(CountdownBubbleService.this, now);
            if (active == null) {
                hideView();
            } else if (now >= active.endsAt()) {
                // 选定时长到点：自动结束本次使用，不打断用户当前页面
                AppControlStore.finishActive(CountdownBubbleService.this, "", now);
                hideView();
            } else {
                String fg = AppWatchService.connected()
                        ? AppWatchService.foregroundPackage()
                        : AppControlStore.foregroundViaUsageStats(CountdownBubbleService.this, now);
                // 上滑回桌面、下拉通知栏或系统「始终打开」选择框都不算退出本次使用，
                // 倒计时继续走；在计划时长内回到原应用不必重新填用途和时长。
                if (fg != null && !fg.equals(active.pkg)
                        && !AppControlStore.isSystemSurface(CountdownBubbleService.this, fg)) {
                    hideView();
                } else {
                    showView();
                    timeLabel.setText(AppControlStore.clock(active.endsAt() - now));
                }
            }
            handler.postDelayed(this, 500L);
        }
    };

    static boolean isRunning() { return running != null; }

    static void start(Context context) {
        if (!AppControlStore.isEnabled(context)) return;
        if (Build.VERSION.SDK_INT >= 26 && !Settings.canDrawOverlays(context)) return;
        Intent intent = new Intent(context, CountdownBubbleService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
            else context.startService(intent);
        } catch (RuntimeException ignored) { }
    }

    static void stop(Context context) {
        try { context.stopService(new Intent(context, CountdownBubbleService.class)); }
        catch (RuntimeException ignored) { }
    }

    static void sync(Context context) {
        if (!AppControlStore.isEnabled(context)
                && AppControlStore.activeSession(context) == null) {
            stop(context);
            return;
        }
        if (!isRunning()) {
            start(context);
            return;
        }
        Intent intent = new Intent(context, CountdownBubbleService.class).setAction(ACTION_REFRESH);
        try { context.startService(intent); } catch (RuntimeException ignored) { }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        running = this;
        createChannel();
        startForeground(NOTICE_ID, notice());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        handler.post(ticker);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!AppControlStore.isEnabled(this) && AppControlStore.activeSession(this) == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_REFRESH.equals(intent.getAction())) refresh();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(ticker);
        destroyView();
        running = null;
        super.onDestroy();
    }

    private void refresh() {
        handler.removeCallbacks(ticker);
        ticker.run();
    }

    private void showView() {
        // 系统手势/省电策略可能把悬浮窗从窗口管理器里摘掉：摘掉后重建，避免彻底消失。
        if (view != null && view.getParent() == null) {
            view = null;
            timeLabel = null;
        }
        if (view == null && windowManager != null) {
            LinearLayout bubble = new LinearLayout(this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setGravity(Gravity.CENTER);
            int size = Math.round(getResources().getDisplayMetrics().density * 86);
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(0xEE25323A);
            shape.setStroke(Math.round(getResources().getDisplayMetrics().density * 2), Color.WHITE);
            bubble.setBackground(shape);
            timeLabel = new TextView(this);
            timeLabel.setText("00:00");
            timeLabel.setTextSize(20);
            timeLabel.setTextColor(Color.WHITE);
            timeLabel.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            timeLabel.setGravity(Gravity.CENTER);
            bubble.addView(timeLabel);
            TextView hint = new TextView(this);
            hint.setText("点一下结束");
            hint.setTextSize(9);
            hint.setTextColor(0xFFDCE6EA);
            hint.setGravity(Gravity.CENTER);
            bubble.addView(hint);
            view = bubble;

            params = new WindowManager.LayoutParams(size, size,
                    Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.END;
            params.x = Math.round(getResources().getDisplayMetrics().density * 12);
            params.y = Math.round(getResources().getDisplayMetrics().density * 110);
            view.setOnTouchListener(new DragListener());
            try {
                windowManager.addView(view, params);
            } catch (RuntimeException ignored) {
                view = null;
                timeLabel = null;
            }
        }
        if (view != null && view.getVisibility() != View.VISIBLE) view.setVisibility(View.VISIBLE);
    }

    private void hideView() {
        if (view != null && view.getVisibility() != View.GONE) view.setVisibility(View.GONE);
    }

    private void destroyView() {
        if (view == null) return;
        try {
            if (view.getParent() != null) windowManager.removeView(view);
        } catch (RuntimeException ignored) { }
        view = null;
        timeLabel = null;
        params = null;
    }

    private void openReview() {
        long now = System.currentTimeMillis();
        AppControlStore.Session ended = AppControlStore.finishActive(this, "", now);
        hideView();
        if (ended == null) return;
        Intent intent = new Intent(this, AppControlReviewActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(AppControlReviewActivity.EXTRA_PACKAGE, ended.pkg)
                .putExtra(AppControlReviewActivity.EXTRA_INTENT, ended.intent)
                .putExtra(AppControlReviewActivity.EXTRA_USED_MILLIS, ended.usedMillis)
                .putExtra(AppControlReviewActivity.EXTRA_PLANNED_MINUTES, ended.plannedMinutes);
        try { startActivity(intent); } catch (RuntimeException ignored) { }
    }

    private final class DragListener implements View.OnTouchListener {
        private final int slop = ViewConfiguration.get(CountdownBubbleService.this).getScaledTouchSlop();
        private float downX;
        private float downY;
        private int startX;
        private int startY;
        private boolean moved;

        @Override public boolean onTouch(View v, MotionEvent event) {
            if (params == null || windowManager == null) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = params.x;
                    startY = params.y;
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int dx = (int) (event.getRawX() - downX);
                    int dy = (int) (event.getRawY() - downY);
                    if (!moved && Math.abs(dx) <= slop && Math.abs(dy) <= slop) return true;
                    moved = true;
                    int maxX = Math.max(0, v.getResources().getDisplayMetrics().widthPixels - v.getWidth());
                    int maxY = Math.max(0, v.getResources().getDisplayMetrics().heightPixels - v.getHeight());
                    params.x = Math.max(0, Math.min(maxX, startX - dx));
                    params.y = Math.max(0, Math.min(maxY, startY + dy));
                    try { windowManager.updateViewLayout(view, params); } catch (RuntimeException ignored) { }
                    return true;
                }
                default:
                    if (!moved) openReview();
                    return !moved;
            }
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "倒计时悬浮窗", NotificationManager.IMPORTANCE_MIN);
        channel.setShowBadge(false);
        channel.setSound(null, null);
        manager.createNotificationChannel(channel);
    }

    private Notification notice() {
        Intent open = new Intent(this, AppControlSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_bean)
                .setContentTitle("倒计时悬浮窗已开启")
                .setContentText("少用应用计时中，点一下悬浮窗结束并复盘")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setOngoing(true)
                .setShowWhen(false)
                .setContentIntent(pending)
                .build();
    }
}
