package io.iftech.healthreminder;

import android.app.Activity;
import android.app.NotificationManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 锁屏任务卡页面：带 showWhenLocked，可以盖在锁屏上（和霸屏提醒同一套机制）。
 * 亮屏未解锁时由 LockScreenCardService 用全屏通知拉起，点圈直接完成。
 */
public final class LockScreenTaskActivity extends Activity {

    private static final int KIND_TASK = 1;
    private static final int KIND_HABIT = 2;

    private LinearLayout card;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private BroadcastReceiver unlockReceiver;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams attrs = getWindow().getAttributes();
        attrs.dimAmount = 0.35f;
        getWindow().setAttributes(attrs);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

        try {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) manager.cancel(LockScreenCardService.LAUNCH_NOTIFICATION_ID);
        } catch (RuntimeException ignored) { }

        ReminderDebug.note(this, "锁屏卡片页已打开");
        buildLayout();
        registerUnlockReceiver();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        rebuild();
    }

    @Override protected void onDestroy() {
        if (unlockReceiver != null) {
            try { unregisterReceiver(unlockReceiver); } catch (IllegalArgumentException ignored) { }
            unlockReceiver = null;
        }
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void registerUnlockReceiver() {
        unlockReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String action = intent == null ? "" : intent.getAction();
                if (Intent.ACTION_USER_PRESENT.equals(action) || Intent.ACTION_SCREEN_OFF.equals(action)) {
                    finish();
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(unlockReceiver, filter);
        // 没人操作时 45 秒自动收，别一直亮着屏。
        handler.postDelayed(this::finish, 45_000);
    }

    private void buildLayout() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0x00000000);
        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(15), dp(18), dp(13));
        card.setBackground(round(0xF7FFFFFF, 22));
        card.setElevation(dp(8));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.leftMargin = dp(16);
        params.rightMargin = dp(16);
        params.topMargin = dp(96);
        scroll.addView(card, params);
        setContentView(scroll);
        rebuild();
    }

    private void rebuild() {
        if (card == null) return;
        card.removeAllViews();
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<Item> items = collect(dayStart);
        int pending = 0;
        for (Item item : items) if (!item.done) pending++;

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text("●", 10, UiPalette.ACCENT, false));
        String heading = pending == 0
                ? (items.isEmpty() ? "今天没有任务" : "今天全部完成")
                : "今天 · 还剩 " + pending + " 件";
        TextView title = text(heading, 15, UiPalette.INK, true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1f);
        titleParams.leftMargin = dp(7);
        header.addView(title, titleParams);
        TextView close = text("×", 22, UiPalette.MUTED, false);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(12), 0, 0, 0);
        close.setOnClickListener(v -> finish());
        header.addView(close);
        card.addView(header);

        if (items.isEmpty()) {
            TextView empty = text("去任务页加一件吧", 12, UiPalette.MUTED, false);
            LinearLayout.LayoutParams emptyParams = new LinearLayout.LayoutParams(-1, -2);
            emptyParams.topMargin = dp(8);
            card.addView(empty, emptyParams);
            return;
        }

        // 未完成和已完成分开显示，已完成也保留在卡片里，点一下可以撤回。
        List<Item> pendingItems = new ArrayList<>();
        List<Item> doneItems = new ArrayList<>();
        for (Item item : items) {
            if (item.done) doneItems.add(item);
            else pendingItems.add(item);
        }
        int shownPending = Math.min(pendingItems.size(), 8);
        for (int i = 0; i < shownPending; i++) card.addView(row(pendingItems.get(i)));
        if (pendingItems.size() > shownPending) {
            addMoreText(pendingItems.size() - shownPending);
        }
        if (!doneItems.isEmpty()) {
            TextView doneHeader = text("已完成 " + doneItems.size(), 12, UiPalette.MUTED, true);
            LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(-1, -2);
            headerParams.topMargin = dp(10);
            card.addView(doneHeader, headerParams);
            int shownDone = Math.min(doneItems.size(), 8);
            for (int i = 0; i < shownDone; i++) card.addView(row(doneItems.get(i)));
            if (doneItems.size() > shownDone) {
                addMoreText(doneItems.size() - shownDone);
            }
        }
    }

    private List<Item> collect(long dayStart) {
        List<Item> items = new ArrayList<>();
        for (ReminderSettings.Rule task : Tasks.forDay(this, dayStart)) {
            Item item = new Item();
            item.kind = KIND_TASK;
            item.id = task.id;
            item.title = task.title;
            item.done = ReminderSettings.completedAt(this, task.id, dayStart) > 0L;
            items.add(item);
        }
        for (Habits.Habit habit : Habits.todayScheduled(this)) {
            Item item = new Item();
            item.kind = KIND_HABIT;
            item.id = habit.id;
            item.title = habit.title;
            item.done = Habits.isCompletedToday(this, habit.id, dayStart);
            items.add(item);
        }
        return items;
    }

    private void addMoreText(int count) {
        TextView more = text("还有 " + count + " 件", 12, UiPalette.MUTED, false);
        LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(-1, -2);
        moreParams.topMargin = dp(4);
        card.addView(more, moreParams);
    }

    private View row(final Item item) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(46));
        row.setPadding(0, dp(6), 0, dp(6));

        TextView circle = text(item.done ? "✓" : "", 11,
                item.done ? 0xffffffff : UiPalette.DISABLED, true);
        circle.setGravity(Gravity.CENTER);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(item.done ? UiPalette.ACCENT : 0x00000000);
        if (!item.done) shape.setStroke(dp(2), UiPalette.DISABLED);
        circle.setBackground(shape);
        row.addView(circle, new LinearLayout.LayoutParams(dp(23), dp(23)));

        TextView label = text(item.title, 15, item.done ? UiPalette.MUTED : UiPalette.INK, false);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        if (item.done) {
            label.setPaintFlags(label.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        }
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1f);
        labelParams.leftMargin = dp(11);
        row.addView(label, labelParams);

        row.setOnClickListener(v -> {
            if (item.kind == KIND_TASK) LockCardActions.toggle(this, KIND_TASK, item.id);
            else LockCardActions.toggle(this, KIND_HABIT, item.id);
            rebuild();
        });
        return row;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setColor(color);
        return drawable;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class Item {
        int kind;
        int id;
        String title;
        boolean done;
    }
}
