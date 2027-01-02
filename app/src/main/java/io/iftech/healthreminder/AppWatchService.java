package io.iftech.healthreminder;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.widget.Toast;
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
    private String pendingLimitReason;
    private String lockedPkg;
    private String lastGate;
    private long lastGateAt;
    private String foreground;
    private long foregroundGeneration;
    private boolean ownControlVisible;
    private SleepBlockWindow sleepWindow;
    private final Set<String> essential = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateSleep();
            // No wakelock or wakeup alarm: callbacks simply pause when the device sleeps.
            ActivityTimeStore.Span timer = ActivityTimeStore.running(AppWatchService.this);
            boolean appLimit = isAppLimitActive(System.currentTimeMillis());
            if (interactive() && (SleepMode.active(AppWatchService.this)
                    || RestMode.active(AppWatchService.this)
                    || appLimit
                    || (timer != null && timer.focus != null)
                    || CompanionAudioService.blocking(AppWatchService.this))) {
                handler.postDelayed(this, appLimit ? 500L : 1000L);
            }
        }
    };
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                foreground = null;
            } else if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                if (AppControlStore.isEnabled(c)) CountdownBubbleService.sync(c);
            }
            refreshSleep();
        }
    };
    static boolean connected() { return instance != null; }

    /** 无障碍认定的前台包名，红包悬浮窗以此为准，避免与 UsageStats 轮询互相覆盖。 */
    static String foregroundPackage() {
        AppWatchService service = instance;
        return service == null ? null : service.foreground;
    }

    static void focusActivityVisible() {
        AppWatchService service = instance;
        if (service == null) return;
        service.foreground = service.getPackageName();
        service.foregroundGeneration++;
        refreshSleep();
    }
    /** 在霸屏页点「逛」后立刻显示全屏锁定；无障碍未开时仅靠 store 的下次拦截生效。 */
    static void showAppLimitNow(String pkg, String reason) {
        AppWatchService service = instance;
        if (service == null || pkg == null) return;
        service.foreground = pkg;
        service.lockedPkg = pkg;
        service.pendingLimitReason = reason;
        service.updateSleep();
    }

    /** 用户正在豆芽自己的「应用管控 / 软件日志」页调整上限：暂时让出霸屏，离开后立刻恢复。 */
    static void controlScreenVisible(boolean visible) {
        AppWatchService service = instance;
        if (service == null) return;
        service.ownControlVisible = visible;
        refreshSleep();
    }

    /** 门槛页已开启会话并启动目标应用：短时间内不再弹同一个门槛，消除重复填用途。 */
    static void markSessionLaunched(String pkg) {
        AppWatchService service = instance;
        if (service == null || pkg == null) return;
        service.lastGate = pkg;
        service.lastGateAt = System.currentTimeMillis();
    }

    private boolean isAppLimitActive(long now) {
        if (!AppControlStore.isEnabled(this)) return false;
        if (lockedPkg != null && AppControlStore.isLocked(this, lockedPkg, now)) return true;
        if (AppControlStore.activeLockedPackage(this, now) != null) return true;
        return foreground != null
                && AppControlStore.limited(this).contains(foreground)
                && (AppControlStore.isLocked(this, foreground, now)
                    || AppControlStore.isExceeded(this, foreground, now));
    }

    /** 锁定期间即使切到桌面、通知栏或系统弹窗也持续霸屏，不闪回底层应用。 */
    private void showPersistedAppLimit(long now) {
        String pkg = lockedPkg;
        if (pkg != null && !AppControlStore.isLocked(this, pkg, now)) lockedPkg = null;
        if (lockedPkg == null) {
            pkg = AppControlStore.activeLockedPackage(this, now);
            lockedPkg = pkg;
        }
        if (pkg == null || !AppControlStore.isEnabled(this)) {
            sleepWindow.hide();
            return;
        }
        long until = AppControlStore.lockUntil(this, pkg, now);
        sleepWindow.showAppLimit(pkg, "已超出今日上限或点了「逛」，先歇会儿", until, now);
    }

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
        // 被锁期间也必须能进「应用管控」调高上限，否则用户无法自救。
        // 只放行豆芽自身的设置/日志页；离开后由 controlScreenVisible(false) 立刻恢复霸屏。
        if (ownControlVisible && interactive() && foreground != null
                && foreground.equals(getPackageName())) {
            sleepWindow.hide();
            return;
        }
        if (!interactive() || foreground == null || essential.contains(foreground)
                || ReminderSettings.whitelist(this).contains(foreground)) {
            long now = System.currentTimeMillis();
            if (isAppLimitActive(now)) {
                showPersistedAppLimit(now);
                return;
            }
            sleepWindow.hide();
            return;
        }
        if (!foreground.equals(getPackageName())) {
            if (SleepMode.blocking(this)) {
                if (SleepMode.testActive(this)) sleepWindow.showTest(SleepMode.endAt(this));
                else sleepWindow.show(SleepMode.endAt(this));
                return;
            }
            long now = System.currentTimeMillis();
            if (AppControlStore.isEnabled(this)
                    && AppControlStore.limited(this).contains(foreground)
                    && (AppControlStore.isLocked(this, foreground, now)
                        || AppControlStore.isExceeded(this, foreground, now))) {
                String reason = pendingLimitReason;
                pendingLimitReason = null;
                if (reason == null || reason.isEmpty()) reason = "已超出今日上限，先歇会儿";
                lockedPkg = foreground;
                long until = AppControlStore.lockUntil(this, foreground, now);
                if (until <= now) until = AppControlStore.tomorrowStart(now);
                sleepWindow.showAppLimit(foreground, reason, until, now);
                return;
            }
            if (timer != null && timer.focus != null) {
                sleepWindow.showFocus(timer.title, timer.focus.remaining(this), RecordsActivity.class,
                        () -> returnToFocus(RecordsActivity.class));
                return;
            }
            if (companion != null && companion.remaining(this) > 0) {
                String title = CompanionAudioService.subject(this).title;
                sleepWindow.showFocus(title.isEmpty() ? "专注陪伴" : title,
                        companion.remaining(this), CompanionActivity.class,
                        () -> returnToFocus(CompanionActivity.class));
                return;
            }
        }
        if (RestMode.blocking(this)) sleepWindow.showRest(RestMode.endAt(this), RestMode.title(this));
        else if (isAppLimitActive(System.currentTimeMillis())) showPersistedAppLimit(System.currentTimeMillis());
        else sleepWindow.hide();
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        long now = System.currentTimeMillis();
        // 超限锁定期间，任何系统事件都立刻重新确认霸窗存在，避免音量面板/手势把窗口遮掉后闪回底层应用。
        if (isAppLimitActive(now)) {
            if (interactive()) refreshSleep();
        }
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null) return;
        String packageName = event.getPackageName().toString();
        // Our accessibility overlay must not replace the underlying app identity.
        if (packageName.equals(getPackageName()) && (event.getClassName() == null
                || !event.getClassName().toString().startsWith(getPackageName() + "."))) return;
        ActivityTimeStore.Span timer = ActivityTimeStore.running(this);
        boolean focus = (timer != null && timer.focus != null) || CompanionAudioService.blocking(this);
        // Heads-up notifications, popup windows, IME and system overlays are not app switches.
        // 下拉通知栏、系统弹窗等若被当成切 App，会把倒计时悬浮窗误隐藏，切回页面又冒出来。
        boolean realWindow = event.getClassName() == null
                || isActivityWindow(packageName, event.getClassName());
        if (!realWindow && (focus || essential.contains(packageName)
                || packageName.toLowerCase(java.util.Locale.ROOT).contains("inputmethod"))) return;
        foreground = packageName;
        foregroundGeneration++;
        boolean ours = packageName.equals(getPackageName());
        if (!ours) {
            AppControlStore.Decision decision = AppControlStore.onForeground(this, packageName, now);
            if (AppControlStore.isEnabled(this) || AppControlStore.activeSession(this, now) != null) {
                CountdownBubbleService.sync(this);
            }
            if (decision == AppControlStore.Decision.GATE
                    && AppControlStore.activeSession(this, now) == null
                    && !SleepMode.blocking(this) && !RestMode.blocking(this)
                    && !focus && interactive()
                    && (!packageName.equals(lastGate) || now - lastGateAt > 2000L)) {
                lastGate = packageName;
                lastGateAt = now;
                try {
                    startActivity(new Intent(this, AppControlGateActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            .putExtra(AppControlGateActivity.EXTRA_PACKAGE, packageName));
                } catch (RuntimeException ignored) { }
            }
        }
        refreshSleep();
        if (SleepMode.blocking(this) || RestMode.blocking(this) || focus || !interactive()) {
            lastBlocked = null;
            return;
        }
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
    private boolean isActivityWindow(String packageName, CharSequence className) {
        if (className == null) return false;
        try {
            getPackageManager().getActivityInfo(new ComponentName(packageName, className.toString()), 0);
            return true;
        } catch (PackageManager.NameNotFoundException | SecurityException ignored) {
            return false;
        }
    }

    private void returnToFocus(Class<? extends Activity> target) {
        String previous = foreground;
        long attempt = ++foregroundGeneration;
        foreground = null;
        sleepWindow.hide();
        Intent open = new Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        handler.post(() -> {
            try {
                startActivity(open);
            } catch (RuntimeException e) {
                Toast.makeText(this, "请从桌面打开应用，返回专注", Toast.LENGTH_SHORT).show();
            }
        });
        handler.postDelayed(() -> {
            if (foregroundGeneration != attempt || !interactive()) return;
            foreground = previous;
            refreshSleep();
        }, 1500);
    }

    @Override public void onInterrupt() {
        if (sleepWindow != null) sleepWindow.hide();
        if (isAppLimitActive(System.currentTimeMillis())) refreshSleep();
    }
    @Override public boolean onUnbind(Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }
    @Override public void onDestroy() { cleanup(); super.onDestroy(); }
    private void cleanup() {
        if (instance == this) instance = null;
        lockedPkg = null;
        handler.removeCallbacksAndMessages(null);
        if (sleepWindow != null) sleepWindow.hide();
        try { unregisterReceiver(screen); } catch (IllegalArgumentException ignored) { }
    }
}
