package io.iftech.healthreminder;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AppControlStoreTest {
    private static final long BASE = 1_700_000_000_000L;
    private static final String LESS = "com.less.app";
    private static final String MORE = "com.more.app";

    @Before public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AppControlStore.PREFS, Context.MODE_PRIVATE)
                .edit().clear().commit();
    }

    private void prepare(Context context) {
        AppControlStore.setEnabled(context, true);
        AppControlStore.setLimited(context, Collections.singleton(LESS));
        AppControlStore.setPositive(context, Collections.singleton(MORE));
        AppControlStore.setQuota(context, LESS, 5, 30);
    }

    @Test public void limitedAndPositiveAreExclusiveAndQuotasAreBounded() {
        Context context = RuntimeEnvironment.getApplication();
        prepare(context);
        assertTrue(AppControlStore.limited(context).contains(LESS));
        assertFalse(AppControlStore.positive(context).contains(LESS));
        assertTrue(AppControlStore.positive(context).contains(MORE));

        Set<String> both = new HashSet<>();
        both.add(LESS);
        both.add(MORE);
        AppControlStore.setLimited(context, both);
        assertTrue(AppControlStore.limited(context).contains(MORE));
        assertFalse(AppControlStore.positive(context).contains(MORE));

        AppControlStore.setQuota(context, LESS, 200, 9999);
        assertEquals(99, AppControlStore.quota(context, LESS).opens);
        assertEquals(600, AppControlStore.quota(context, LESS).minutes);
        assertEquals(30 * 60_000L, AppControlStore.quota(context, "com.default.app").millis());
    }

    @Test public void gateThenActiveThenExceedLocksUntilTomorrow() {
        Context context = RuntimeEnvironment.getApplication();
        prepare(context);
        assertEquals(AppControlStore.Decision.GATE,
                AppControlStore.onForeground(context, LESS, BASE));
        assertEquals(AppControlStore.Decision.NONE,
                AppControlStore.onForeground(context, MORE, BASE));

        assertTrue(AppControlStore.startSession(context, LESS, "看教程", "学", 10, BASE + 1000L));
        assertEquals(AppControlStore.Decision.NONE,
                AppControlStore.onForeground(context, LESS, BASE + 10_000L));
        assertNotNull(AppControlStore.activeSession(context, BASE + 10_000L));
        assertEquals(590_000L, AppControlStore.activeRemainingMillis(context, BASE + 11_000L));
        assertEquals(1, AppControlStore.todayCount(context, LESS, BASE + 11_000L));
        assertFalse(AppControlStore.isExceeded(context, LESS, BASE + 11_000L));

        // 到时自动结束会话
        AppControlStore.onForeground(context, LESS, BASE + 11 * 60_000L);
        assertNull(AppControlStore.activeSession(context, BASE + 11 * 60_000L));
        AppControlStore.setQuota(context, LESS, 1, 30, BASE + 11 * 60_000L);
        assertEquals(AppControlStore.Decision.LOCK,
                AppControlStore.onForeground(context, LESS, BASE + 12 * 60_000L));
        assertTrue(AppControlStore.isLocked(context, LESS, BASE + 12 * 60_000L));
        assertTrue(AppControlStore.lockUntil(context, LESS, BASE + 12 * 60_000L) > BASE + 12 * 60_000L);
    }

    @Test public void shoppingPresetLocksForThirtyMinutesAndReviewIsSaved() {
        Context context = RuntimeEnvironment.getApplication();
        prepare(context);
        assertTrue(AppControlStore.startSession(context, LESS, "随便逛逛", "逛", 10, BASE));
        AppControlStore.lockFor(context, LESS, AppControlStore.SHOPPING_LOCK_MS, BASE + 60_000L);
        AppControlStore.Session ended =
                AppControlStore.finishActive(context, "其实只查了一条消息", BASE + 60_000L);
        assertNotNull(ended);
        assertEquals("其实只查了一条消息", ended.actual);
        assertEquals(60_000L, ended.usedMillis);
        assertEquals(AppControlStore.Decision.LOCK,
                AppControlStore.onForeground(context, LESS, BASE + 120_000L));
        assertFalse(AppControlStore.isLocked(context, LESS,
                BASE + 120_000L + AppControlStore.SHOPPING_LOCK_MS));
        assertEquals(AppControlStore.Decision.GATE,
                AppControlStore.onForeground(context, LESS,
                        BASE + 120_000L + AppControlStore.SHOPPING_LOCK_MS + 1000L));
    }

    @Test public void reportContainsSummaryAndIntentAndActual() {
        Context context = RuntimeEnvironment.getApplication();
        prepare(context);
        AppControlStore.startSession(context, LESS, "查单词", "学", 15, BASE);
        AppControlStore.finishActive(context, "背了 10 个词", BASE + 5 * 60_000L);
        String report = AppControlStore.reportText(context, BASE + 6 * 60_000L);
        assertTrue(report.contains("今日软件使用报告"));
        assertTrue(report.contains("今日少用应用汇总"));
        assertTrue(report.contains("使用明细"));
        assertTrue(report.contains("查单词"));
        assertTrue(report.contains("背了 10 个词"));
        assertTrue(report.contains("1/5 次"));
    }

    @Test public void activeSessionSurvivesHomeSystemDialogAndOtherApps() {
        Context context = RuntimeEnvironment.getApplication();
        prepare(context);
        assertTrue(AppControlStore.startSession(context, LESS, "查快递", "任务", 10, BASE));
        assertEquals(AppControlStore.Decision.NONE,
                AppControlStore.onForeground(context, "com.android.systemui", BASE + 1000L));
        assertEquals(AppControlStore.Decision.NONE,
                AppControlStore.onForeground(context, context.getPackageName(), BASE + 2000L));
        assertEquals(AppControlStore.Decision.NONE,
                AppControlStore.onForeground(context, "com.other.chat", BASE + 3000L));
        assertNotNull("上滑回桌面/系统选择框不能结束计划时长内的会话",
                AppControlStore.activeSession(context, BASE + 4000L));
        assertEquals(AppControlStore.Decision.NONE,
                AppControlStore.onForeground(context, LESS, BASE + 5000L));
        assertNotNull("回到原应用不需要重新填用途和时长",
                AppControlStore.activeSession(context, BASE + 5000L));
        assertTrue(AppControlStore.isSystemSurface(context, "com.android.systemui"));
        assertTrue(AppControlStore.isSystemSurface(context, context.getPackageName()));
        assertFalse(AppControlStore.isSystemSurface(context, LESS));
    }

    @Test public void activeLockedPackageIsExposedForPersistentBlock() {
        Context context = RuntimeEnvironment.getApplication();
        prepare(context);
        assertNull(AppControlStore.activeLockedPackage(context, BASE));
        AppControlStore.lockFor(context, LESS, 30 * 60_000L, BASE);
        assertEquals(LESS, AppControlStore.activeLockedPackage(context, BASE + 1000L));
        assertFalse(AppControlStore.isLocked(context, LESS, BASE + 30 * 60_000L + 1000L));
        assertNull(AppControlStore.activeLockedPackage(context, BASE + 30 * 60_000L + 1000L));
    }

    @Test public void raisingQuotaClearsExceedLockButNotShoppingLock() {
        Context context = RuntimeEnvironment.getApplication();
        prepare(context);
        AppControlStore.setQuota(context, LESS, 1, 30, BASE);
        assertTrue(AppControlStore.startSession(context, LESS, "刷一下", "任务", 5, BASE));
        AppControlStore.finishActive(context, "看完了", BASE + 60_000L);
        assertEquals(AppControlStore.Decision.LOCK,
                AppControlStore.onForeground(context, LESS, BASE + 120_000L));
        assertTrue(AppControlStore.isLocked(context, LESS, BASE + 120_000L));
        assertEquals(AppControlStore.REASON_LIMIT,
                AppControlStore.lockReason(context, LESS, BASE + 120_000L));

        // 次数上限调高后，今日 1/5 次、1/30 min 都在新限额内，应立刻解锁
        assertTrue(AppControlStore.setQuota(context, LESS, 5, 30, BASE + 120_000L));
        assertFalse(AppControlStore.isLocked(context, LESS, BASE + 120_000L));
        assertEquals(AppControlStore.Decision.GATE,
                AppControlStore.onForeground(context, LESS, BASE + 120_000L));

        // 点「逛」产生的 30 分钟冷静期不能被改上限清掉
        AppControlStore.lockFor(context, LESS, AppControlStore.SHOPPING_LOCK_MS, BASE + 120_000L);
        assertFalse(AppControlStore.setQuota(context, LESS, 9, 60, BASE + 120_000L));
        assertTrue(AppControlStore.isLocked(context, LESS, BASE + 120_000L));
        assertEquals(AppControlStore.REASON_SHOP,
                AppControlStore.lockReason(context, LESS, BASE + 120_000L));
    }

    @Test public void raisingOpensKeepsLockWhileMinutesStillExceeded() {
        Context context = RuntimeEnvironment.getApplication();
        prepare(context);
        assertTrue(AppControlStore.startSession(context, LESS, "看视频", "逛", 30, BASE));
        AppControlStore.finishActive(context, "看完了", BASE + 31 * 60_000L);
        AppControlStore.setQuota(context, LESS, 1, 30, BASE + 31 * 60_000L);
        assertEquals(AppControlStore.Decision.LOCK,
                AppControlStore.onForeground(context, LESS, BASE + 32 * 60_000L));

        assertFalse("时长仍超上限时不能解锁",
                AppControlStore.setQuota(context, LESS, 10, 30, BASE + 32 * 60_000L));
        assertTrue(AppControlStore.isLocked(context, LESS, BASE + 32 * 60_000L));
        assertTrue("时长上限也调高后应解锁",
                AppControlStore.setQuota(context, LESS, 10, 60, BASE + 32 * 60_000L));
        assertFalse(AppControlStore.isLocked(context, LESS, BASE + 32 * 60_000L));
    }

    @Test public void legacyNumericLockStillWorksWithQuotaUpdates() {
        Context context = RuntimeEnvironment.getApplication();
        prepare(context);
        AppControlStore.ensureDay(context, BASE);
        context.getSharedPreferences(AppControlStore.PREFS, Context.MODE_PRIVATE)
                .edit().putString(AppControlStore.KEY_LOCKS,
                        "{\"" + LESS + "\":" + (BASE + 600_000L) + "}").commit();
        assertTrue(AppControlStore.isLocked(context, LESS, BASE + 120_000L));
        assertEquals(AppControlStore.REASON_LIMIT,
                AppControlStore.lockReason(context, LESS, BASE + 120_000L));
        assertTrue(AppControlStore.setQuota(context, LESS, 9, 60, BASE + 120_000L));
        assertFalse(AppControlStore.isLocked(context, LESS, BASE + 120_000L));
    }

    @Test public void newDayClearsSessionsAndLocks() {
        Context context = RuntimeEnvironment.getApplication();
        prepare(context);
        AppControlStore.startSession(context, LESS, "刷一下", "逛", 5, BASE);
        AppControlStore.finishActive(context, "看完了", BASE + 60_000L);
        AppControlStore.lockUntilTomorrow(context, LESS, BASE + 120_000L);
        assertTrue(AppControlStore.isLocked(context, LESS, BASE + 120_000L));

        long nextDay = BASE + 2 * 24 * 60 * 60 * 1000L;
        assertEquals(0, AppControlStore.sessions(context, nextDay).size());
        assertFalse(AppControlStore.isLocked(context, LESS, nextDay));
        assertEquals(AppControlStore.Decision.GATE,
                AppControlStore.onForeground(context, LESS, nextDay));
    }
}
