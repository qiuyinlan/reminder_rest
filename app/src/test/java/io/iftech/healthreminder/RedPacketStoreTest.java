package io.iftech.healthreminder;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RedPacketStoreTest {
    private static final long BASE = 1_700_000_000_000L;

    @org.junit.Before public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        for (String name : new String[]{"red_packet", "daily_quest", "health_records"}) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit();
        }
    }

    @Test public void positiveAndNegativeListsAreExclusive() {
        Context context = RuntimeEnvironment.getApplication();
        RedPacketStore.setPositive(context, Collections.singleton("com.good.app"));
        RedPacketStore.setNegative(context, Collections.singleton("com.good.app"));
        assertFalse(RedPacketStore.positive(context).contains("com.good.app"));
        assertTrue(RedPacketStore.negative(context).contains("com.good.app"));
        assertEquals(-1, RedPacketStore.kindOf(context, "com.good.app"));
        assertEquals(0, RedPacketStore.kindOf(context, "com.other.app"));

        RedPacketStore.setPositive(context, Collections.singleton("com.good.app"));
        assertEquals(1, RedPacketStore.kindOf(context, "com.good.app"));
    }

    @Test public void positiveLapGrantsRandomExpAndCoinsBalance() {
        Context context = RuntimeEnvironment.getApplication();
        RedPacketStore.setEnabled(context, true);
        RedPacketStore.setLapMinutes(context, 1);
        RedPacketStore.setRewardRange(context, 3, 8);
        RedPacketStore.setPositive(context, Collections.singleton("com.good.app"));
        RedPacketStore.setEnabled(context, false);
        RedPacketStore.setEnabled(context, true);
        int expBefore = DailyQuest.exp(context);
        int lapsBefore = RedPacketStore.lapsToday(context);

        assertEquals(1, RedPacketStore.onForeground(context, "com.good.app", BASE));
        RedPacketStore.Tick early = RedPacketStore.tick(context, BASE + 20_000L, new Random(1));
        assertFalse(early.lapCompleted);
        assertTrue(early.progress > 0.3f && early.progress < 0.4f);
        assertEquals(expBefore, DailyQuest.exp(context));

        RedPacketStore.Tick done = RedPacketStore.tick(context, BASE + 61_000L, new Random(1));
        assertTrue(done.lapCompleted);
        assertTrue(done.delta >= 3 && done.delta <= 8);
        assertEquals(expBefore + done.delta, DailyQuest.exp(context));
        assertEquals(done.delta, RedPacketStore.balance(context));
        assertEquals(lapsBefore + 1, RedPacketStore.lapsToday(context));
    }

    @Test public void negativeLapTurnsBlackAndNeverDeductsLevelExpOrBelowZero() {
        Context context = RuntimeEnvironment.getApplication();
        RedPacketStore.setEnabled(context, false);
        RedPacketStore.setLapMinutes(context, 1);
        RedPacketStore.setPenalty(context, 4);
        RedPacketStore.setNegative(context, Collections.singleton("com.bad.app"));
        RedPacketStore.setEnabled(context, true);
        RedPacketStore.positive(context);
        context.getSharedPreferences(RedPacketStore.PREFS, Context.MODE_PRIVATE)
                .edit().putInt(RedPacketStore.KEY_BALANCE, 3).apply();
        int expBefore = DailyQuest.exp(context);

        assertEquals(-1, RedPacketStore.onForeground(context, "com.bad.app", BASE));
        RedPacketStore.Tick done = RedPacketStore.tick(context, BASE + 61_000L, new Random(1));
        assertTrue(done.lapCompleted);
        assertEquals(-4, done.delta);
        assertEquals(0, RedPacketStore.balance(context));
        assertEquals(expBefore, DailyQuest.exp(context));
    }

    @Test public void screenOffPausesAndAppSwitchResetsLap() {
        Context context = RuntimeEnvironment.getApplication();
        RedPacketStore.setEnabled(context, false);
        RedPacketStore.setLapMinutes(context, 1);
        RedPacketStore.setPositive(context, Collections.singleton("com.good.app"));
        RedPacketStore.setEnabled(context, true);

        RedPacketStore.onForeground(context, "com.good.app", BASE);
        RedPacketStore.onScreenOff(context, BASE + 20_000L);
        RedPacketStore.Tick paused = RedPacketStore.tick(context, BASE + 300_000L, new Random(1));
        assertEquals(0L, paused.elapsedSeconds);
        RedPacketStore.onScreenOn(context, BASE + 300_000L);
        RedPacketStore.Tick resumed = RedPacketStore.tick(context, BASE + 320_000L, new Random(1));
        assertEquals("息屏的 280 秒不计入", 40L, resumed.elapsedSeconds);

        RedPacketStore.onForeground(context, "com.other.app", BASE + 330_000L);
        assertEquals(0, RedPacketStore.currentKind(context));
    }

    @Test public void lapCanBeSetToSecondsAndLegacyMinutesStillWork() {
        Context context = RuntimeEnvironment.getApplication();
        RedPacketStore.setEnabled(context, false);
        RedPacketStore.setLapSeconds(context, 7);
        RedPacketStore.setPositive(context, Collections.singleton("com.good.app"));
        RedPacketStore.setEnabled(context, true);
        assertEquals(7, RedPacketStore.lapSeconds(context));

        assertEquals(1, RedPacketStore.onForeground(context, "com.good.app", BASE));
        RedPacketStore.Tick early = RedPacketStore.tick(context, BASE + 3_000L, new Random(1));
        assertFalse(early.lapCompleted);
        assertEquals(3L, early.elapsedSeconds);
        RedPacketStore.Tick done = RedPacketStore.tick(context, BASE + 8_000L, new Random(1));
        assertTrue(done.lapCompleted);

        // 旧版本只存了分钟：应自动换算成秒
        context.getSharedPreferences(RedPacketStore.PREFS, Context.MODE_PRIVATE)
                .edit().remove(RedPacketStore.KEY_LAP_SECONDS)
                .putInt(RedPacketStore.KEY_LAP_MINUTES, 2).apply();
        assertEquals(120, RedPacketStore.lapSeconds(context));
    }

    @Test public void sameAppWindowSwitchKeepsLapProgress() {
        Context context = RuntimeEnvironment.getApplication();
        RedPacketStore.setEnabled(context, false);
        RedPacketStore.setLapSeconds(context, 30);
        RedPacketStore.setPositive(context, Collections.singleton("com.good.app"));
        RedPacketStore.setEnabled(context, true);
        assertEquals(1, RedPacketStore.onForeground(context, "com.good.app", BASE));
        // 同一 App 内的页面切换事件不应把计时起点重置
        assertEquals(1, RedPacketStore.onForeground(context, "com.good.app", BASE + 10_000L));
        RedPacketStore.Tick tick = RedPacketStore.tick(context, BASE + 12_000L, new Random(1));
        assertEquals(12L, tick.elapsedSeconds);
        assertEquals(0.4f, tick.progress, 0.001f);
    }
}
