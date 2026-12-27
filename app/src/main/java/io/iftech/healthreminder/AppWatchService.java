package io.iftech.healthreminder;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.accessibility.AccessibilityEvent;
import java.util.HashSet;
import java.util.Set;

public final class AppWatchService extends AccessibilityService {
    private static AppWatchService instance;
    private String lastBlocked;
    private String foreground;
    private SleepBlockWindow sleepWindow;
    private final Set<String> essential = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateSleep();
            // No wakelock or wakeup alarm: callbacks simply pause when the device sleeps.
            ActivityTimeStore.Span timer = ActivityTimeStore.running(AppWatchService.this);
            if (interactive() && (SleepMode.active(AppWatchService.this)
                    || RestMode.active(AppWatchService.this)
                    || (timer != null && timer.focus != null)
                    || CompanionAudioService.blocking(AppWatchService.this))) {
                handler.postDelayed(this, 1000);
            }
        }
    };
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) foreground = null;
            refreshSleep();
        }
    };
    static boolean connected() { return instance != null; }
    static void refreshSleep() {
        if (instance != null) {
            instance.handler.removeCallbacks(instance.tick);
            instance.handler.post(instance.tick);
        }
    }
    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        sleepWindow = new SleepBlockWindow(this);
        essential.add("android");
        essential.add("com.android.systemui");
        essential.add("com.android.settings");
        essential.add("com.android.phone");
        essential.add("com.android.server.telecom");
        essential.add("com.android.emergency");
        essential.add("com.android.permissioncontroller");
        essential.add("com.google.android.permissioncontroller");
        essential.add("com.android.packageinstaller");
        essential.add("com.google.android.packageinstaller");
        allowHandlers(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        allowHandlers(new Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:")));
        allowHandlers(new Intent("android.intent.action.EMERGENCY_DIAL"));
        allowHandlers(new Intent(android.provider.Settings.ACTION_SETTINGS));
        allowHandlers(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
        // OEM/default dialers and in-call UIs are safety-critical, regardless of user whitelist.
        android.telecom.TelecomManager telecom = (android.telecom.TelecomManager) getSystemService(TELECOM_SERVICE);
        if (telecom != null && telecom.getDefaultDialerPackage() != null) essential.add(telecom.getDefaultDialerPackage());
        for (ResolveInfo info : getPackageManager().queryIntentServices(new Intent("android.telecom.InCallService"), 0)) {
            if (info.serviceInfo != null) essential.add(info.serviceInfo.packageName);
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(screen, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screen, filter);
        refreshSleep();
    }
    private void allowHandlers(Intent intent) {
        for (ResolveInfo info : getPackageManager().queryIntentActivities(intent, 0)) {
            if (info.activityInfo != null) essential.add(info.activityInfo.packageName);
        }
    }
    private boolean interactive() {
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        return power != null && power.isInteractive() && keyguard != null && !keyguard.isKeyguardLocked();
    }
    private void updateSleep() {
        if (sleepWindow == null) return;
        // 到点补进入拦截：就算闹钟被系统/息屏暂停漏掉，亮屏或切 App 时也会自动开始，
        // 不再出现「错过一次整晚不锁」。
        if (!SleepMode.active(this)
                && SleepReminderWindow.endAt(this, System.currentTimeMillis()) > 0) {
            SleepMode.autoStart(this);
        }
        ActivityTimeStore.Span timer = ActivityTimeStore.running(this);
        FocusDeadline companion = CompanionAudioService.focusDeadline(this);
        if (!interactive() || foreground == null || essential.contains(foreground)
                || ReminderSettings.whitelist(this).contains(foreground)) {
            sleepWindow.hide();
            return;
        }
        if (!foreground.equals(getPackageName())) {
            if (SleepMode.blocking(this)) {
                if (SleepMode.testActive(this)) sleepWindow.showTest(SleepMode.endAt(this));
                else sleepWindow.show(SleepMode.endAt(this));
                return;
            }
            if (timer != null && timer.focus != null) {
                sleepWindow.showFocus(timer.title, timer.focus.remaining(this), RecordsActivity.class);
                return;
            }
            if (companion != null && companion.remaining(this) > 0) {
                sleepWindow.showFocus("专注陪伴", companion.remaining(this), CompanionActivity.class);
                return;
            }
        }
        if (RestMode.blocking(this)) sleepWindow.showRest(RestMode.endAt(this), RestMode.title(this));
        else sleepWindow.hide();
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null) return;
        String packageName = event.getPackageName().toString();
        // Our accessibility overlay must not replace the underlying app identity.
        if (packageName.equals(getPackageName()) && (event.getClassName() == null
                || !event.getClassName().toString().startsWith(getPackageName() + "."))) return;
        foreground = packageName;
        refreshSleep();
        ActivityTimeStore.Span timer = ActivityTimeStore.running(this);
        if (SleepMode.blocking(this) || RestMode.blocking(this)
                || (timer != null && timer.focus != null)
                || CompanionAudioService.blocking(this) || !interactive()) {
            lastBlocked = null;
            return;
        }
        long now = System.currentTimeMillis();
        if (!ReminderSettings.blockEnabled(this)
                || !ReminderSettings.isWithinWindow(this, now)
                || ReminderSettings.prefs(this).getLong("block_bypass_until", 0) > now) return;
        if (packageName.equals(getPackageName())) { lastBlocked = null; return; }
        Set<String> whitelist = ReminderSettings.whitelist(this);
        Set<String> blocked = ReminderSettings.blockPackages(this);
        if (!blocked.contains(packageName) || whitelist.contains(packageName) || essential.contains(packageName)) {
            lastBlocked = null;
            return;
        }
        if (packageName.equals(lastBlocked)) return;
        lastBlocked = packageName;
        Intent overlay = new Intent(this, BlockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("blocked_package", packageName);
        try { startActivity(overlay); } catch (RuntimeException ignored) { lastBlocked = null; }
    }
    @Override public void onInterrupt() { if (sleepWindow != null) sleepWindow.hide(); }
    @Override public boolean onUnbind(Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }
    @Override public void onDestroy() { cleanup(); super.onDestroy(); }
    private void cleanup() {
        if (instance == this) instance = null;
        handler.removeCallbacksAndMessages(null);
        if (sleepWindow != null) sleepWindow.hide();
        try { unregisterReceiver(screen); } catch (IllegalArgumentException ignored) { }
    }
}
