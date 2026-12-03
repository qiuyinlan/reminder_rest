package io.iftech.healthreminder;

import android.app.Application;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

public final class ReminderApplication extends Application {
    private static int startedActivities;

    static boolean isInForeground() {
        return startedActivities > 0;
    }

    @Override public void onCreate() {
        super.onCreate();
        UiPalette.load(this);
        CrashLog.install(this);
        // 老版本删掉的模块（如卡片提醒）留下的规则没有界面入口，开机先清一次。
        ReminderSettings.purgeLegacyRules(this);

        // 上次开着悬浮条就恢复它；没权限就顺手把开关关掉，避免状态对不上
        if (FocusBubbleService.isOn(this)) {
            if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)) {
                FocusBubbleService.start(this);
            } else {
                FocusBubbleService.setOn(this, false);
            }
        }
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, android.os.Bundle state) { }
            @Override public void onActivityStarted(Activity activity) { startedActivities++; }
            @Override public void onActivityResumed(Activity activity) { }
            @Override public void onActivityPaused(Activity activity) { }
            @Override public void onActivityStopped(Activity activity) { startedActivities = Math.max(0, startedActivities - 1); }
            @Override public void onActivitySaveInstanceState(Activity activity, android.os.Bundle state) { }
            @Override public void onActivityDestroyed(Activity activity) { }
        });
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    ReminderScheduler.markScreenOff(context);
                    ReminderScheduler.pauseForScreenOff(context);
                } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                    ReminderScheduler.markScreenOn(context);
                    Log.i("HealthReminderAlarm", "screen on; resuming paused reminders");
                    ReminderScheduler.reconcileAfterScreenOn(context);
                }
            }
        };
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }

        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        if (power != null && power.isInteractive()) ReminderScheduler.resumeAfterScreenOn(this);
        else {
            ReminderScheduler.markScreenOff(this);
            ReminderScheduler.pauseForScreenOff(this);
        }
    }
}
