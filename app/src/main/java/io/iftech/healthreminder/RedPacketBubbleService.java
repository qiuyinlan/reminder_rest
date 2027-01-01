package io.iftech.healthreminder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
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

import androidx.core.app.NotificationCompat;

import java.util.Random;

/** 红包悬浮窗服务：按前台软件显示红/黑红包，一圈一圈转并撒金币。 */
public final class RedPacketBubbleService extends Service {
    private static final String CHANNEL = "red_packet_bubble";
    private static final int NOTICE_ID = 4309;
    private static final String ACTION_REFRESH = "io.iftech.healthreminder.RED_PACKET_REFRESH";

    private static RedPacketBubbleService running;

    private WindowManager windowManager;
    private WindowManager.LayoutParams params;
    private RedPacketView view;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            String action = intent == null ? "" : intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) RedPacketStore.onScreenOff(c, System.currentTimeMillis());
            else if (Intent.ACTION_SCREEN_ON.equals(action)) RedPacketStore.onScreenOn(c, System.currentTimeMillis());
            refresh();
        }
    };
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            // 无障碍在线时以窗口事件为准；UsageStats 只作无无障碍时的兜底，
            // 否则两套来源会互相覆盖，导致悬浮窗在应用内切换时忽隐忽现。
            String pkg = AppWatchService.connected()
                    ? AppWatchService.foregroundPackage()
                    : RedPacketStore.foregroundViaUsageStats(RedPacketBubbleService.this, now);
            if (pkg != null) RedPacketStore.onForeground(RedPacketBubbleService.this, pkg, now);
            RedPacketStore.Tick tick = RedPacketStore.tick(RedPacketBubbleService.this, now, random);
            if (tick.kind == 0) {
                hideView();
            } else {
                showView();
                view.update(tick.kind, tick.progress, tick.balance);
                if (tick.lapCompleted && view.getVisibility() == View.VISIBLE) {
                    view.celebrate(tick.delta);
                }
            }
            handler.postDelayed(this, 500L);
        }
    };

    static boolean isRunning() { return running != null; }

    static void start(Context context) {
        if (!RedPacketStore.isEnabled(context)) return;
        if (Build.VERSION.SDK_INT >= 26 && !Settings.canDrawOverlays(context)) return;
        Intent intent = new Intent(context, RedPacketBubbleService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
            else context.startService(intent);
        } catch (RuntimeException ignored) { }
    }

    static void stop(Context context) {
        try { context.stopService(new Intent(context, RedPacketBubbleService.class)); }
        catch (RuntimeException ignored) { }
    }

    /** 前台 App 变化或配置变化时立刻刷一次，不等 500ms 轮询。 */
    static void sync(Context context) {
        if (!RedPacketStore.isEnabled(context)) {
            stop(context);
            return;
        }
        if (!isRunning()) {
            start(context);
            return;
        }
        Intent intent = new Intent(context, RedPacketBubbleService.class).setAction(ACTION_REFRESH);
        try { context.startService(intent); } catch (RuntimeException ignored) { }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        running = this;
        createChannel();
        startForeground(NOTICE_ID, notice());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screen, filter);
        handler.post(ticker);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!RedPacketStore.isEnabled(this) || Build.VERSION.SDK_INT >= 26 && !Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_REFRESH.equals(intent.getAction())) refresh();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(ticker);
        destroyView();
        try { unregisterReceiver(screen); } catch (IllegalArgumentException ignored) { }
        running = null;
        super.onDestroy();
    }

    private void refresh() {
        handler.removeCallbacks(ticker);
        ticker.run();
    }

    private void showView() {
        if (view == null && windowManager != null) {
            view = new RedPacketView(this);
            int size = Math.round(getResources().getDisplayMetrics().density * 78);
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
            }
        }
        if (view != null && view.getVisibility() != View.VISIBLE) view.setVisibility(View.VISIBLE);
    }

    private void hideView() {
        // 仅隐藏不移除窗口：频繁 addView/removeView 会在切页时抖动甚至偶发添加失败。
        if (view != null && view.getVisibility() != View.GONE) view.setVisibility(View.GONE);
    }

    private void destroyView() {
        if (view == null) return;
        try {
            if (view.getParent() != null) windowManager.removeView(view);
        } catch (RuntimeException ignored) { }
        view = null;
        params = null;
    }

    private final class DragListener implements View.OnTouchListener {
        private final int slop = ViewConfiguration.get(RedPacketBubbleService.this).getScaledTouchSlop();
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
                    params.x = startX - dx;
                    params.y = Math.max(0, startY + dy);
                    try { windowManager.updateViewLayout(view, params); } catch (RuntimeException ignored) { }
                    return true;
                }
                default:
                    return !moved;
            }
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "红包悬浮窗", NotificationManager.IMPORTANCE_MIN);
        channel.setShowBadge(false);
        channel.setSound(null, null);
        manager.createNotificationChannel(channel);
    }

    private Notification notice() {
        Intent open = new Intent(this, RedPacketSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_bean)
                .setContentTitle("红包悬浮窗已开启")
                .setContentText("正向软件转圈攒经验，负向软件变黑扣余额")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setOngoing(true)
                .setShowWhen(false)
                .setContentIntent(pending)
                .build();
    }
}
