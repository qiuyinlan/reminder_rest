package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** A day of time spans, statistics, task completions, and review notes. */
public final class RecordsActivity extends Activity {
    private static final int TAB_TIMELINE = 0;
    private static final int TAB_STATS = 1;
    private static final int TAB_REVIEW = 2;

    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            ActivityTimeStore.Span running = ActivityTimeStore.running(RecordsActivity.this);
            if (running == null) {
                renderTimer();
                renderDay();
                return;
            }
            String time = running.focus == null ? duration(System.currentTimeMillis() - running.start)
                    : "还剩 " + duration(running.focus.remaining(RecordsActivity.this) + 999);
            String summary = running.title + "\n" + time;
            if (!summary.contentEquals(timerText.getText())) timerText.setText(summary);
            clock.postDelayed(this, 1000);
        }
    };

    private Calendar date;
    private int tab = TAB_TIMELINE;
    private LinearLayout page;
    private LinearLayout content;
    private LinearLayout timer;
    private LinearLayout dateControls;
    private TextView timerAction;
    private ScrollView scroll;
    private TextView timerText;
    private EditText reviewInput;
    private String reviewInputDay;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        date = Calendar.getInstance();
        if (state != null) {
            date.setTimeInMillis(state.getLong("day", date.getTimeInMillis()));
            tab = state.getInt("tab", state.getBoolean("review") ? TAB_REVIEW : TAB_TIMELINE);
        }

        page = column();
        page.setBackground(UiPalette.page());
        page.setFocusableInTouchMode(true);
        setContentView(page);

        LinearLayout header = row();
        header.setPadding(dp(20), dp(12), dp(16), dp(6));
        TextView title = FormKit.text(this, "记录", 26, UiPalette.INK, true);
        FormKit.heading(title);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        timerAction = button("计时", "开始计时", this::nameTimer);
        header.addView(timerAction);
        TextView add = button("＋ 补录", "补录时间段", () -> editSpan(null, suggestedTimes()));
        add.setBackground(FormKit.round(this, UiPalette.PALE, 12));
        header.addView(add);
        header.addView(button("⋯", "记录操作", this::showReviewMenu));
        page.addView(header);

        timer = row();
        timer.setPadding(dp(8), dp(2), dp(8), dp(2));
        timer.setBackground(FormKit.round(this, android.graphics.Color.WHITE, 14));
        LinearLayout.LayoutParams timerSize = new LinearLayout.LayoutParams(-1, -2);
        timerSize.setMargins(dp(16), 0, dp(16), dp(8));
        page.addView(timer, timerSize);

        dateControls = column();
        dateControls.setPadding(dp(16), 0, dp(16), 0);
        page.addView(dateControls, new LinearLayout.LayoutParams(-1, -2));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = column();
        content.setPadding(dp(16), dp(4), dp(16), dp(18));
        scroll.addView(content);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout nav = BottomNavigationBar.create(this, BottomNavigationBar.RECORDS,
                () -> open(MainActivity.class), () -> open(TaskActivity.class), null,
                () -> open(CompanionLandingActivity.class), () -> open(StatsActivity.class));
        page.addView(nav, BottomNavigationBar.layout(this));

    }

    @Override protected void onResume() {
        super.onResume();
        renderTimer();
        renderDay();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) AppWatchService.focusActivityVisible();
    }

    @Override protected void onPause() {
        clock.removeCallbacks(tick);
        saveReviewDraft();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        saveReviewDraft();
        state.putLong("day", date.getTimeInMillis());
        state.putInt("tab", tab);
        super.onSaveInstanceState(state);
    }

    private void open(Class<?> destination) {
        Intent intent = new Intent(this, destination);
        if (destination == MainActivity.class || destination == TaskActivity.class) {
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        }
        startActivity(intent);
        overridePendingTransition(0, 0);
        finish();
    }

    static void chooseTimerMode(Activity host, String title, int source, int color,
                                FocusControls.MinutesPicked started) {
        ActivityTimeStore.Span active = ActivityTimeStore.running(host);
        if (active != null && source >= 0 && active.sourceId == source) {
            host.startActivity(new Intent(host, RecordsActivity.class));
            return;
        }
        String label = title == null || title.trim().isEmpty() ? "未命名任务" : title;
        FormKit.options(host, label, new String[]{"默默计时", "专注计时"}, -1, which -> {
            if (which == 0) beginTimer(host, label, source, color, 0, started);
            else if (canStartFocus(host)) {
                FocusControls.pickMinutes(host, FocusControls.DEFAULT_MINUTES, "开始",
                        minutes -> beginTimer(host, label, source, color, minutes, started));
            }
        });
    }

    private static boolean canStartFocus(Activity host) {
        if (CompanionAudioService.blocking(host)) {
            FormKit.showStyled(host, new AlertDialog.Builder(host)
                    .setTitle("专注陪伴进行中")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("查看", (d, w) ->
                            host.startActivity(new Intent(host, CompanionActivity.class))).create());
            return false;
        }
        return FocusControls.requireAccess(host);
    }

    private static void beginTimer(Activity host, String title, int source, int color, int focusMinutes,
                                   FocusControls.MinutesPicked started) {
        if (focusMinutes > 0 && !canStartFocus(host)) return;
        ActivityTimeStore.Span active = ActivityTimeStore.running(host);
        Runnable begin = () -> {
            if (focusMinutes > 0 && !canStartFocus(host)) return;
            ActivityTimeStore.Span current = ActivityTimeStore.running(host);
            if (current != null && (active == null || !current.id.equals(active.id))) {
                beginTimer(host, title, source, color, focusMinutes, started);
                return;
            }
            ActivityTimeStore.stop(host);
            if (ActivityTimeStore.start(host, title, source, color, focusMinutes)) {
                started.picked(focusMinutes);
            }
        };
        if (active == null) {
            begin.run();
            return;
        }
        FormKit.showStyled(host, new AlertDialog.Builder(host)
                .setTitle("切换计时？")
                .setMessage("保存「" + active.title + "」并开始「" + title + "」。")
                .setNegativeButton("取消", null)
                .setPositiveButton("切换", (d, w) -> begin.run())
                .create());
    }

    private void refreshAfterStart() {
        date = Calendar.getInstance();
        tab = TAB_TIMELINE;
        renderTimer();
        renderDay();
    }

    private void renderTimer() {
        clock.removeCallbacks(tick);
        timer.removeAllViews();
        ActivityTimeStore.Span running = ActivityTimeStore.running(this);
        timer.setVisibility(running == null ? android.view.View.GONE : android.view.View.VISIBLE);
        timerAction.setVisibility(running == null ? android.view.View.VISIBLE : android.view.View.GONE);
        if (running == null) return;
        LinearLayout status = column();
        status.setPadding(dp(10), dp(8), 0, dp(8));
        status.addView(FormKit.text(this, running.focus == null ? "默默计时" : "专注计时",
                12, UiPalette.MUTED, true));
        timerText = FormKit.text(this, "", 16, UiPalette.INK, true);
        status.addView(timerText);
        timer.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        timer.addView(button("■ 结束", "结束并保存计时", () -> {
            ActivityTimeStore.Span finished = ActivityTimeStore.stop(this);
            if (finished == null) return;
            date.setTimeInMillis(finished.end - 1);
            tab = TAB_TIMELINE;
            renderTimer();
            renderDay();
        }));
        tick.run();
    }

    private void nameTimer() {
        EditText name = FormKit.textInput(this, "做什么？", "");
        LinearLayout box = dialogBox();
        box.addView(name);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("计时").setView(box)
                .setNegativeButton("取消", null).setPositiveButton("开始", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String title = name.getText().toString().trim();
                    if (title.isEmpty()) {
                        name.setError("请输入名称");
                        return;
                    }
                    dialog.dismiss();
                    chooseTimerMode(this, title, -1, -1, minutes -> refreshAfterStart());
                }));
        FormKit.showStyled(this, dialog);
    }

    private void renderDay() {
        saveReviewDraft();
        reviewInput = null;
        content.removeAllViews();
        dateControls.removeAllViews();
        String key = ReviewStore.dayKey(date);
        LinearLayout dates = row();
        dates.addView(button("‹", "前一天", () -> changeDay(-1)));
        boolean today = key.equals(ReviewStore.dayKey());
        String dayLabel = (today ? "今天 · " : "") + ReviewDialogs.friendlyDay(key);
        TextView day = button(dayLabel, "选择日期，" + dayLabel, () -> CalendarPicker.show(this, date, picked -> {
                    date = (Calendar) picked.clone();
                    refreshAtTop();
                }));
        dates.addView(day, new LinearLayout.LayoutParams(0, -2, 1));
        dates.addView(button("›", "后一天", () -> changeDay(1)));
        dateControls.addView(dates);
        if (!today) {
            dates.addView(button("今天", "回到今天", () -> {
                date = Calendar.getInstance();
                refreshAtTop();
            }));
        }

        LinearLayout modes = row();
        addMode(modes, "时间轴", TAB_TIMELINE);
        addMode(modes, "统计", TAB_STATS);
        addMode(modes, "复盘", TAB_REVIEW);
        dateControls.addView(modes);
        android.view.View divider = new android.view.View(this);
        divider.setBackgroundColor(UiPalette.hairline());
        dateControls.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));

        List<DayItem> items = dayItems(key);
        if (tab == TAB_STATS) {
            renderStats(key);
        } else if (tab == TAB_REVIEW) {
            if (items.isEmpty()) {
                TextView empty = FormKit.text(this, "这一天还没有复盘", 12, UiPalette.MUTED, false);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(0, dp(16), 0, dp(12));
                content.addView(empty);
            }
            for (DayItem item : items) addItem(content, key, item);
            addReviewComposer(key);
        } else {
            renderTimeline(key, items);
        }
    }

    private void renderTimeline(String key, List<DayItem> items) {
        addDayGroup(key, items, true);
        // Keep the selected day as the anchor and show the closest earlier groups below it.
        long cutoff = ReviewStore.dayStartForKey(key);
        java.util.Set<String> earlier = new java.util.TreeSet<>(Comparator.reverseOrder());
        for (ActivityTimeStore.Span span : ActivityTimeStore.overlapping(this,
                cutoff - 60L * 24 * 60 * 60_000, cutoff)) {
            Calendar saved = Calendar.getInstance();
            saved.setTimeInMillis(Math.min(cutoff - 1, Math.max(span.start, span.end - 1)));
            earlier.add(ReviewStore.dayKey(saved));
        }
        int shown = 0;
        for (String day : earlier) {
            if (shown++ >= 5) break;
            addDayGroup(day, dayItems(day), false);
        }
    }

    private void renderStats(String key) {
        long start = ReviewStore.dayStartForKey(key);
        Calendar next = Calendar.getInstance();
        next.setTimeInMillis(start);
        next.add(Calendar.DAY_OF_MONTH, 1);
        long end = next.getTimeInMillis();
        Map<String, Long> totals = new LinkedHashMap<>();
        Map<String, Integer> colors = new LinkedHashMap<>();
        for (ActivityTimeStore.Span span : ActivityTimeStore.overlapping(this, start, end)) {
            // 直接填写的「做了什么」是事情记录，不是事项，不计入统计。
            if (!span.catalog) continue;
            long from = Math.max(start, span.start);
            long until = Math.min(end, span.end);
            if (until <= from) continue;
            long minutes = (until - from) / 60_000;
            if (minutes <= 0) continue;
            String title = span.title.isEmpty() ? "未命名" : span.title;
            long sum = totals.containsKey(title) ? totals.get(title) : 0L;
            totals.put(title, sum + minutes);
            if (!colors.containsKey(title)) {
                colors.put(title, ActivityCatalog.colorForSpan(this, span));
            }
        }
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(totals.entrySet());
        sorted.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        long total = 0;
        for (Map.Entry<String, Long> entry : sorted) total += entry.getValue();

        LinearLayout summary = row();
        summary.setPadding(dp(16), dp(14), dp(16), dp(14));
        summary.setBackground(FormKit.round(this, Color.WHITE, 16));
        LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(-1, -2);
        summaryParams.topMargin = dp(8);
        content.addView(summary, summaryParams);
        LinearLayout labelCol = column();
        labelCol.addView(FormKit.text(this, "事项时间", 12, UiPalette.MUTED, false));
        labelCol.addView(FormKit.text(this, "共 " + ActivityCatalog.durationText(total * 60_000),
                22, UiPalette.ACCENT, true));
        summary.addView(labelCol, new LinearLayout.LayoutParams(0, -2, 1));
        if (total > 0) {
            RingView ring = new RingView(this, sorted, colors, total);
            summary.addView(ring, new LinearLayout.LayoutParams(dp(96), dp(96)));
        }

        if (sorted.isEmpty()) {
            TextView empty = FormKit.text(this, "这一天还没有事项记录", 13, UiPalette.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(24), 0, dp(18));
            content.addView(empty);
            return;
        }

        LinearLayout list = column();
        list.setPadding(dp(2), dp(12), dp(2), dp(4));
        content.addView(list);
        for (Map.Entry<String, Long> entry : sorted) {
            String title = entry.getKey();
            long minutes = entry.getValue();
            int kind = colors.containsKey(title) ? colors.get(title) : UiPalette.CAT_OTHER;
            double percent = total > 0 ? minutes * 100.0 / total : 0;

            LinearLayout item = column();
            item.setPadding(dp(12), dp(10), dp(12), dp(10));
            item.setBackground(FormKit.round(this, Color.WHITE, 12));
            LinearLayout.LayoutParams itemParams = new LinearLayout.LayoutParams(-1, -2);
            itemParams.bottomMargin = dp(8);
            list.addView(item, itemParams);

            {
                LinearLayout head = row();
                android.view.View dot = new android.view.View(this);
                dot.setBackground(FormKit.round(this, UiPalette.categoryInk(kind), 4));
                head.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));
                TextView name = FormKit.text(this, title, 14, UiPalette.INK, true);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1);
                nameParams.leftMargin = dp(8);
                head.addView(name, nameParams);
                TextView rate = FormKit.text(this, String.format(Locale.CHINA, "%.2f%%", percent),
                        12, UiPalette.MUTED, false);
                head.addView(rate);
                TextView duration = FormKit.text(this,
                        ActivityCatalog.durationText(minutes * 60_000), 13, UiPalette.INK, true);
                LinearLayout.LayoutParams durationParams = new LinearLayout.LayoutParams(-2, -2);
                durationParams.leftMargin = dp(10);
                head.addView(duration, durationParams);
                item.addView(head);
            }

            android.widget.ProgressBar bar = new android.widget.ProgressBar(this, null,
                    android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            bar.setProgress((int) Math.round(percent));
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(UiPalette.categoryInk(kind)));
            bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    UiPalette.blend(Color.WHITE, UiPalette.BORDER, 0.5f)));
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, dp(6));
            barParams.topMargin = dp(8);
            item.addView(bar, barParams);
        }
    }

    /** 统计页的环形占比图。 */
    private static final class RingView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private final List<Map.Entry<String, Long>> entries;
        private final Map<String, Integer> colors;
        private final long total;

        RingView(RecordsActivity activity, List<Map.Entry<String, Long>> entries,
                 Map<String, Integer> colors, long total) {
            super(activity);
            this.entries = entries;
            this.colors = colors;
            this.total = total;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(FormKit.dp(activity, 14));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float pad = paint.getStrokeWidth() / 2 + FormKit.dp(getContext(), 2);
            bounds.set(pad, pad, getWidth() - pad, getHeight() - pad);
            if (bounds.width() <= 0 || bounds.height() <= 0) return;
            float startAngle = -90f;
            for (Map.Entry<String, Long> entry : entries) {
                float sweep = 360f * entry.getValue() / total;
                int kind = colors.containsKey(entry.getKey())
                        ? colors.get(entry.getKey()) : UiPalette.CAT_OTHER;
                paint.setColor(UiPalette.categoryInk(kind));
                canvas.drawArc(bounds, startAngle, Math.max(0.6f, sweep - 1f), false, paint);
                startAngle += sweep;
            }
        }
    }

    private void addDayGroup(String key, List<DayItem> items, boolean selected) {
        LinearLayout group = column();
        group.setTag("timeline-day-" + key);
        group.setPadding(dp(4), dp(6), dp(4), dp(8));
        LinearLayout.LayoutParams groupParams = new LinearLayout.LayoutParams(-1, -2);
        groupParams.topMargin = dp(selected ? 6 : 18);
        content.addView(group, groupParams);

        if (!selected) {
            TextView heading = FormKit.text(this, ReviewDialogs.friendlyDay(key), 13, UiPalette.MUTED, true);
            FormKit.heading(heading);
            heading.setPadding(0, 0, 0, dp(9));
            group.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        }

        boolean showTodayGap = selected && key.equals(ReviewStore.dayKey()) && addTodayGap(group, items);
        if (selected && items.isEmpty() && !showTodayGap) {
            TextView empty = FormKit.text(this, "这一天还没有记录", 13, UiPalette.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(22), 0, dp(18));
            group.addView(empty);
        }

        List<long[]> gaps = gapsBetween(items);
        int nextGap = gaps.size() - 1;
        for (int i = items.size() - 1; i >= 0; i--) {
            DayItem item = items.get(i);
            while (nextGap >= 0 && gaps.get(nextGap)[1] > item.at) {
                long[] gap = gaps.get(nextGap--);
                addGap(group, gap[0], gap[1]);
            }
            addItem(group, key, item);
        }
    }

    private boolean addTodayGap(LinearLayout group, List<DayItem> items) {
        long now = System.currentTimeMillis();
        ActivityTimeStore.Span running = ActivityTimeStore.running(this);
        long end = running == null ? now : Math.min(now, running.start);
        if (end < ReminderRecord.dayStart(now)) return false;
        for (DayItem item : items) {
            if (item.at < end && item.until >= end) return false;
        }
        long start = latestIntervalEnd(end);
        if (start <= 0 || end - start < 60_000) return false;
        addGap(group, start, end);
        return true;
    }

    private static List<long[]> gapsBetween(List<DayItem> items) {
        List<long[]> gaps = new ArrayList<>();
        long coveredUntil = 0;
        for (DayItem item : items) {
            if (item.until <= item.at) continue;
            // Merge overlapping intervals before showing time available to backfill.
            if (coveredUntil > 0 && item.at - coveredUntil >= 60_000) {
                gaps.add(new long[]{coveredUntil, item.at});
            }
            coveredUntil = Math.max(coveredUntil, item.until);
        }
        return gaps;
    }

    private void addGap(LinearLayout group, long start, long end) {
        LinearLayout line = row();
        String startStamp = ReviewStore.clock(start);
        if (ReminderRecord.dayStart(start) != ReminderRecord.dayStart(end)) {
            startStamp = android.text.format.DateFormat.format("M/d", start) + "\n" + startStamp;
        }
        addIntervalTimes(line, startStamp, ReviewStore.clock(end));
        LinearLayout action = row();
        action.setMinimumHeight(dp(48));
        action.setPadding(dp(10), dp(2), dp(4), dp(2));
        GradientDrawable outline = new GradientDrawable();
        outline.setColor(Color.TRANSPARENT);
        outline.setStroke(dp(1), UiPalette.BORDER);
        outline.setCornerRadius(dp(10));
        action.setBackground(outline);
        TextView title = FormKit.text(this, "未记录 · " + shortDuration(end - start), 13, UiPalette.MUTED, false);
        action.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView add = FormKit.text(this, "＋ 补录", 13, UiPalette.ACCENT, true);
        add.setGravity(Gravity.CENTER);
        add.setPadding(dp(6), 0, dp(6), 0);
        action.addView(add);
        action.setContentDescription(title.getText() + "，补录");
        action.setOnClickListener(v -> editSpan(null, new long[]{start, end}));
        FormKit.pressFeedback(action, 10);
        line.addView(action, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(4);
        params.bottomMargin = dp(4);
        group.addView(line, params);
    }

    private void addIntervalTimes(LinearLayout row, String start, String end) {
        LinearLayout times = column();
        times.setPadding(0, dp(4), dp(4), 0);
        times.setContentDescription("结束 " + end + "，开始 " + start.replace('\n', ' '));
        TextView endLabel = FormKit.text(this, end, 14, UiPalette.INK, false);
        TextView startLabel = FormKit.text(this, start, 10, UiPalette.MUTED, false);
        endLabel.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        startLabel.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        times.addView(endLabel);
        times.addView(startLabel);
        row.addView(times, new LinearLayout.LayoutParams(dp(48), -2));
    }

    private void changeDay(int offset) {
        date.add(Calendar.DAY_OF_MONTH, offset);
        refreshAtTop();
    }

    private void refreshAtTop() {
        renderDay();
        scroll.scrollTo(0, 0);
    }

    private void addMode(LinearLayout modes, String label, int mode) {
        boolean selected = tab == mode;
        LinearLayout item = column();
        TextView option = button(label, label, () -> {
            if (tab == mode) return;
            tab = mode;
            refreshAtTop();
        });
        option.setTextColor(selected ? UiPalette.ACCENT : UiPalette.MUTED);
        option.setSelected(selected);
        item.addView(option, new LinearLayout.LayoutParams(-1, -2));
        android.view.View indicator = new android.view.View(this);
        if (selected) indicator.setBackgroundColor(UiPalette.ACCENT);
        LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(dp(24), dp(2));
        mark.gravity = Gravity.CENTER_HORIZONTAL;
        item.addView(indicator, mark);
        modes.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private static final class DayItem {
        final long at;
        final long until;
        final ReviewStore.TimelineItem review;
        final ActivityTimeStore.Span span;

        DayItem(ReviewStore.TimelineItem review) {
            this.at = review.at;
            this.until = 0;
            this.review = review;
            this.span = null;
        }

        DayItem(ActivityTimeStore.Span span, long start, long end) {
            this.at = Math.max(start, span.start);
            this.until = Math.min(end, span.end);
            this.review = null;
            this.span = span;
        }

        String time() {
            if (at <= 0) return "";
            return until > at ? ReviewStore.clock(at) + "–" + endTime() : ReviewStore.clock(at);
        }

        String endTime() {
            return until < span.end || ReminderRecord.dayStart(until) > ReminderRecord.dayStart(at)
                    ? "24:00" : ReviewStore.clock(until);
        }

        String text() {
            if (span != null) return span.title;
            return review.completion ? "✓ " + review.text : review.text;
        }
    }

    private List<DayItem> dayItems(String key) {
        long start = ReviewStore.dayStartForKey(key);
        Calendar next = Calendar.getInstance();
        next.setTimeInMillis(start);
        next.add(Calendar.DAY_OF_MONTH, 1);
        long end = next.getTimeInMillis();
        List<DayItem> items = new ArrayList<>();
        for (ReviewStore.TimelineItem item : ReviewStore.timelineOnDay(this, key, start,
                tab != TAB_REVIEW || ReviewStore.includeDoneInCopy(this))) {
            items.add(new DayItem(item));
        }
        if (tab != TAB_REVIEW) {
            for (ActivityTimeStore.Span span : ActivityTimeStore.overlapping(this, start, end)) {
                items.add(new DayItem(span, start, end));
            }
        }
        items.sort(Comparator.comparingLong(item -> item.at));
        return items;
    }

    private void addItem(LinearLayout parent, String key, DayItem item) {
        boolean interval = item.until > item.at;
        LinearLayout line = row();
        line.setGravity(Gravity.TOP);
        line.setPadding(0, dp(interval ? 5 : 3), 0, dp(interval ? 5 : 3));
        parent.addView(line, new LinearLayout.LayoutParams(-1, -2));

        if (interval) {
            addIntervalTimes(line, ReviewStore.clock(item.at), item.endTime());
        } else {
            TextView time = FormKit.text(this, item.time(), 11, UiPalette.MUTED, false);
            time.setPadding(0, dp(4), dp(4), 0);
            line.addView(time, new LinearLayout.LayoutParams(dp(48), -2));
        }
        TextView title = FormKit.text(this, item.text(), 13, UiPalette.INK, false);
        if (interval) {
            title.setPadding(0, 0, dp(6), 0);
        } else {
            title.setPadding(0, dp(4), 0, dp(4));
        }
        if (interval) {
            LinearLayout card = row();
            int kind = ActivityCatalog.colorForSpan(this, item.span);
            title.setTextColor(UiPalette.categoryInk(kind));
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            card.setMinimumHeight(dp(46));
            card.setPadding(dp(10), dp(6), dp(4), dp(6));
            card.setBackground(FormKit.round(this, UiPalette.categoryCard(kind), 10));
            if (!item.span.catalog) {
                // 没有选事项的时间段：色块最左边标一个问号，表示未归类
                TextView unknown = FormKit.text(this, "?", 11, UiPalette.categoryInk(kind), true);
                unknown.setTag("unknown-mark");
                unknown.setGravity(Gravity.CENTER);
                unknown.setBackground(FormKit.round(this, UiPalette.categoryTint(kind), 10));
                LinearLayout.LayoutParams unknownParams = new LinearLayout.LayoutParams(dp(20), dp(20));
                unknownParams.rightMargin = dp(6);
                card.addView(unknown, unknownParams);
            }
            card.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            TextView duration = FormKit.text(this, shortDuration(item.until - item.at),
                    11, UiPalette.categoryInk(kind), false);
            duration.setPadding(0, 0, dp(8), 0);
            card.addView(duration);
            line.addView(card, new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            line.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        }
        if (item.span != null) {
            line.setOnClickListener(v -> editSpan(item.span, null));
            FormKit.pressFeedback(line, 10);
        } else if (!item.review.completion) {
            line.setOnLongClickListener(v -> {
                ReviewDialogs.editEntry(this, key, item.review.entryIndex, item.review.text,
                        item.review.at, this::renderDay);
                return true;
            });
        }
    }

    private void addReviewComposer(String key) {
        LinearLayout toolbar = row();
        LinearLayout.LayoutParams toolbarParams = new LinearLayout.LayoutParams(-1, -2);
        toolbarParams.topMargin = dp(12);
        content.addView(toolbar, toolbarParams);

        EditText note = FormKit.input(this, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        note.setHint("写复盘");
        note.setText(getPreferences(MODE_PRIVATE).getString("review-draft-" + key, ""));
        note.setSelection(note.length());
        note.setMinLines(2);
        reviewInput = note;
        reviewInputDay = key;
        note.setMaxLines(5);

        HorizontalScrollView phrases = new HorizontalScrollView(this);
        phrases.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = row();
        phrases.addView(chips);
        toolbar.addView(button("常用", "新增常用复盘语句", () -> addPhrase(chips, note)));
        toolbar.addView(new ReviewMoodRow(this, key));
        content.addView(phrases);
        renderPhrases(chips, note);

        content.addView(note, new LinearLayout.LayoutParams(-1, -2));
        content.addView(button("保存", "保存复盘", () -> {
            String text = note.getText().toString().trim();
            if (text.isEmpty()) {
                note.setError("写一句再保存");
                return;
            }
            ReviewStore.add(this, key, text, key.equals(ReviewStore.dayKey()) ? System.currentTimeMillis() : 0);
            if (key.equals(ReviewStore.dayKey())) ReviewStore.markDone(this, ReviewStore.RULE_ID);
            reviewInput = null;
            getPreferences(MODE_PRIVATE).edit().remove("review-draft-" + key).apply();
            renderDay();
        }));
    }

    private void saveReviewDraft() {
        if (reviewInput == null) return;
        String key = "review-draft-" + reviewInputDay;
        String draft = reviewInput.getText().toString();
        android.content.SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        if (draft.equals(prefs.getString(key, ""))) return;
        if (draft.isEmpty()) prefs.edit().remove(key).apply();
        else prefs.edit().putString(key, draft).apply();
    }

    private void renderPhrases(LinearLayout chips, EditText note) {
        chips.removeAllViews();
        for (String phrase : ReviewStore.reviewPhrases(this)) {
            TextView chip = button(phrase, phrase, () ->
                    note.getText().insert(Math.max(0, note.getSelectionStart()), phrase));
            chip.setOnLongClickListener(v -> {
                FormKit.options(this, phrase, new String[]{"删除常用"}, 0, which -> {
                    ReviewStore.removeReviewPhrase(this, phrase);
                    renderPhrases(chips, note);
                });
                return true;
            });
            chips.addView(chip);
        }
    }

    private void addPhrase(LinearLayout chips, EditText note) {
        EditText field = FormKit.textInput(this, "新增常用语句", "");
        LinearLayout box = dialogBox();
        box.addView(field);
        FormKit.showStyled(this, new AlertDialog.Builder(this).setTitle("新增常用")
                .setView(box).setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    ReviewStore.addReviewPhrase(this, field.getText().toString());
                    renderPhrases(chips, note);
                }).create());
    }

    private void showReviewMenu() {
        boolean showDone = ReviewStore.includeDoneInCopy(this);
        String defaultLabel = "默认色 · " + ItemColorPicker.describe(ActivityCatalog.defaultColor(this));
        FormKit.options(this, "记录", new String[]{"新建事项", "全部事项", defaultLabel,
                "复制当前页", "复制全部复盘",
                showDone ? "复盘隐藏未备注完成项" : "复盘显示全部完成项"}, -1, which -> {
            if (which == 0) addCatalogItem(null, null, null, null);
            else if (which == 1) pickAllItems(item -> editSpan(null, suggestedTimes(), item));
            else if (which == 2) pickDefaultColor();
            else if (which == 3) copyCurrent();
            else if (which == 4) ReviewDialogs.copyAll(this);
            else {
                ReviewStore.setIncludeDoneInCopy(this, !showDone);
                renderDay();
            }
        });
    }

    private void copyCurrent() {
        String key = ReviewStore.dayKey(date);
        StringBuilder result = new StringBuilder(ReviewMoodRow.face(this, key));
        for (DayItem item : dayItems(key)) {
            if (result.length() > 0) result.append('\n');
            if (!item.time().isEmpty()) result.append(item.time()).append(' ');
            result.append(item.text());
        }
        if (result.length() == 0) {
            Toast.makeText(this, "这一天还没有记录", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("记录", result));
    }

    private long[] suggestedTimes() {
        long selectedDay = ReviewStore.dayStartForKey(ReviewStore.dayKey(date));
        long now = System.currentTimeMillis();
        boolean today = selectedDay == ReminderRecord.dayStart(now);
        Calendar next = Calendar.getInstance();
        next.setTimeInMillis(selectedDay);
        next.add(Calendar.DAY_OF_MONTH, 1);
        long end = today ? now : next.getTimeInMillis();
        long lastEnd = latestIntervalEnd(end);
        // 不跨天接上一段：新的一天补录时默认落在这天，而不是前一天末尾
        if (lastEnd < selectedDay) lastEnd = 0;
        if (today && lastEnd > 0) return new long[]{lastEnd, Math.max(lastEnd, end)};
        if (!today && lastEnd > 0) return new long[]{lastEnd, end};
        long start = today ? Math.max(selectedDay, end - 30 * 60_000) : selectedDay + 9 * 60 * 60_000L;
        return new long[]{start, today ? end : start + 30 * 60_000};
    }

    private long latestIntervalEnd(long by) {
        return latestIntervalEnd(by, null);
    }

    private long latestIntervalEnd(long by, String excludedId) {
        long latest = 0;
        for (ActivityTimeStore.Span span : ActivityTimeStore.overlapping(this,
                by - 60L * 24 * 60 * 60_000, by)) {
            if (!span.id.equals(excludedId) && span.end <= by && span.end > span.start) {
                latest = Math.max(latest, span.end);
            }
        }
        return latest;
    }

    private String shortDuration(long millis) {
        long minutes = millis / 60_000;
        if (minutes == 0) return Math.max(1, millis / 1000) + "秒";
        return minutes >= 60 ? (minutes / 60) + "小时" + (minutes % 60) + "分" : minutes + "分";
    }

    private void editSpan(ActivityTimeStore.Span span, long[] suggested) {
        editSpan(span, suggested, null);
    }

    private void editSpan(ActivityTimeStore.Span span, long[] suggested, ActivityCatalog.Item preset) {
        long[] times = span == null ? suggested : new long[]{span.start, span.end};
        boolean[] point = {times[0] == times[1]};
        int[] color = {span == null || !span.catalog ? -1
                : ActivityCatalog.colorOf(this, span.title, span.color)};
        String[] selectedCatalog = {preset != null ? preset.title
                : span != null && span.catalog ? span.title : null};
        boolean[] updating = {false};

        LinearLayout box = dialogBox();
        box.setFocusableInTouchMode(true);
        String initialTitle = preset != null ? preset.title : span == null ? "" : span.title;
        if (preset != null) color[0] = preset.color;
        EditText name = FormKit.textInput(this, "做了什么？", initialTitle);
        name.setTextSize(14);

        LinearLayout top = row();
        top.setGravity(Gravity.END);
        TextView itemsButton = button("事项", "选择已有的全部事项", null);
        LinearLayout.LayoutParams itemsParams = new LinearLayout.LayoutParams(-2, -2);
        itemsParams.rightMargin = dp(4);
        top.addView(itemsButton, itemsParams);
        TextView more = button("⋯", "新建事项或调整默认色", null);
        top.addView(more);
        box.addView(top);

        LinearLayout modes = FormKit.segmentGroup(this);
        TextView interval = FormKit.segmentOption(this, "时间段", !point[0]);
        TextView instant = FormKit.segmentOption(this, "时间点", point[0]);
        modes.addView(interval, new LinearLayout.LayoutParams(0, -2, 1));
        modes.addView(instant, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(modes);

        TimelineTimeWheel start = new TimelineTimeWheel(this, "开始", times[0]);
        TimelineTimeWheel endWheel = new TimelineTimeWheel(this, "结束", times[1]);
        start.addShortcut("上尾", () -> {
            long last = latestIntervalEnd(endWheel.value(), span == null ? null : span.id);
            if (last >= ReminderRecord.dayStart(start.value())) start.setValue(last);
        });
        start.addShortcut("当前", () -> start.setValue(System.currentTimeMillis()));
        endWheel.addShortcut("当前", () -> endWheel.setValue(System.currentTimeMillis()));
        LinearLayout wheels = row();
        wheels.addView(start, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams endParams = new LinearLayout.LayoutParams(0, -2, 1);
        endParams.leftMargin = dp(8);
        wheels.addView(endWheel, endParams);
        LinearLayout.LayoutParams wheelParams = new LinearLayout.LayoutParams(-1, -2);
        wheelParams.topMargin = dp(10);
        box.addView(wheels, wheelParams);

        // 用时：填开始+用时自动算结束，或填结束+用时倒推开局，也可直接改起止
        LinearLayout durationSection = column();
        durationSection.setPadding(0, dp(10), 0, 0);
        LinearLayout durationRow = row();
        TextView length = FormKit.text(this, "", 13, UiPalette.MUTED, true);
        durationRow.addView(length, new LinearLayout.LayoutParams(0, -2, 1));
        NumberPicker durHours = WheelPicker.wheel(this, 0, 23, 0, false);
        durHours.setWrapSelectorWheel(false);
        NumberPicker durMinutes = WheelPicker.wheel(this, 0, 59, 0, false);
        durMinutes.setWrapSelectorWheel(false);
        durationRow.addView(durHours, new LinearLayout.LayoutParams(dp(46), dp(46)));
        durationRow.addView(FormKit.text(this, "时", 12, UiPalette.MUTED, false));
        durationRow.addView(durMinutes, new LinearLayout.LayoutParams(dp(46), dp(46)));
        durationRow.addView(FormKit.text(this, "分", 12, UiPalette.MUTED, false));
        durationSection.addView(durationRow);

        final int[] anchor = {0}; // 0=定起点（改结束），1=定终点（改开始）
        LinearLayout anchorModes = FormKit.segmentGroup(this);
        TextView byStart = FormKit.segmentOption(this, "定起点", true);
        TextView byEnd = FormKit.segmentOption(this, "定终点", false);
        anchorModes.addView(byStart, new LinearLayout.LayoutParams(0, -2, 1));
        anchorModes.addView(byEnd, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams anchorParams = new LinearLayout.LayoutParams(-1, -2);
        anchorParams.topMargin = dp(6);
        durationSection.addView(anchorModes, anchorParams);
        box.addView(durationSection);

        java.util.function.Consumer<ActivityCatalog.Item> applyItem = item -> {
            name.setText(item.title);
            name.setSelection(item.title.length());
            color[0] = item.color;
            selectedCatalog[0] = item.title;
        };
        LinearLayout chipsHost = column();
        Runnable renderChips = () -> {
            chipsHost.removeAllViews();
            addRecentActivities(chipsHost, name, color, selectedCatalog);
        };
        itemsButton.setOnClickListener(v -> pickAllItems(applyItem));
        more.setOnClickListener(v -> showCatalogMenu(name, color, selectedCatalog,
                renderChips, applyItem));

        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, -2);
        nameParams.topMargin = dp(10);
        box.addView(name, nameParams);
        box.addView(chipsHost);
        renderChips.run();

        Runnable syncLengthFromWheels = () -> {
            long elapsed = endWheel.value() - start.value();
            int minutes = (int) Math.max(0, Math.min(7 * 24 * 60, elapsed / 60_000));
            updating[0] = true;
            durHours.setValue(Math.min(23, minutes / 60));
            durMinutes.setValue(minutes % 60);
            updating[0] = false;
            length.setText(point[0] ? ReviewStore.clock(start.value())
                    : elapsed > 0 ? "用时 " + shortDuration(elapsed) : "结束须晚于开始");
            length.setTextColor(!point[0] && elapsed <= 0 ? UiPalette.WARN : UiPalette.MUTED);
        };
        NumberPicker.OnValueChangeListener durationChange = (picker, before, after) -> {
            if (updating[0] || point[0]) return;
            long duration = (durHours.getValue() * 60L + durMinutes.getValue()) * 60_000L;
            if (duration <= 0) duration = 60_000L;
            updating[0] = true;
            if (anchor[0] == 0) endWheel.setValue(start.value() + duration);
            else start.setValue(endWheel.value() - duration);
            updating[0] = false;
            syncLengthFromWheels.run();
        };
        durHours.setOnValueChangedListener(durationChange);
        durMinutes.setOnValueChangedListener(durationChange);
        start.onChange(() -> { if (!updating[0]) syncLengthFromWheels.run(); });
        endWheel.onChange(() -> { if (!updating[0]) syncLengthFromWheels.run(); });
        byStart.setOnClickListener(v -> {
            anchor[0] = 0;
            FormKit.setSegmentSelected(byStart, true);
            FormKit.setSegmentSelected(byEnd, false);
        });
        byEnd.setOnClickListener(v -> {
            anchor[0] = 1;
            FormKit.setSegmentSelected(byStart, false);
            FormKit.setSegmentSelected(byEnd, true);
        });
        Runnable updateMode = () -> {
            FormKit.setSegmentSelected(interval, !point[0]);
            FormKit.setSegmentSelected(instant, point[0]);
            start.setLabel(point[0] ? "时间" : "开始");
            endWheel.setVisibility(point[0] ? View.GONE : View.VISIBLE);
            durationSection.setVisibility(point[0] ? View.GONE : View.VISIBLE);
            syncLengthFromWheels.run();
        };
        interval.setOnClickListener(v -> { point[0] = false; updateMode.run(); });
        instant.setOnClickListener(v -> { point[0] = true; updateMode.run(); });
        updateMode.run();
        ScrollView editorScroll = new ScrollView(this);
        editorScroll.addView(box);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(span == null ? "补录" : "编辑记录").setView(editorScroll)
                .setNegativeButton("取消", null).setPositiveButton("保存", null);
        if (span != null) builder.setNeutralButton("删除", (d, w) -> confirmDelete(span));
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String title = name.getText().toString().trim();
                    if (title.isEmpty()) {
                        name.setError("请输入名称");
                        return;
                    }
                    if (!point[0] && endWheel.value() <= start.value()) {
                        Toast.makeText(this, "结束时间要晚于开始时间", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    long end = point[0] ? start.value() : endWheel.value();
                    // 只有从目录选出来的才算事项；直接填写的名称一律算事情记录
                    boolean isCatalog = selectedCatalog[0] != null && selectedCatalog[0].equals(title);
                    int finalColor = isCatalog ? ActivityCatalog.colorOf(this, title, color[0]) : -1;
                    ActivityTimeStore.Span saved = span == null
                            ? new ActivityTimeStore.Span(UUID.randomUUID().toString(), title, -1,
                                    finalColor, isCatalog, start.value(), end)
                            : span.edited(title, finalColor, isCatalog, start.value(), end);
                    ActivityTimeStore.save(this, saved);
                    dialog.dismiss();
                    long currentDay = ReviewStore.dayStartForKey(ReviewStore.dayKey(date));
                    Calendar nextDay = Calendar.getInstance();
                    nextDay.setTimeInMillis(currentDay);
                    nextDay.add(Calendar.DAY_OF_MONTH, 1);
                    if (saved.end < currentDay || saved.start >= nextDay.getTimeInMillis()) {
                        date.setTimeInMillis(saved.start);
                    }
                    tab = TAB_TIMELINE;
                    renderDay();
                }));
        dialog.show();
        start.refreshDisplay();
        endWheel.refreshDisplay();
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setGravity(Gravity.BOTTOM);
            window.setBackgroundDrawable(FormKit.round(this, android.graphics.Color.WHITE, 22));
            window.setLayout(-1, -2);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        box.requestFocus();
    }

    /** 右上角「⋯」：新建事项、从全部事项里选，或调整未选事项时的默认色。 */
    private void showCatalogMenu(EditText name, int[] color, String[] selectedCatalog,
                                 Runnable changed, java.util.function.Consumer<ActivityCatalog.Item> applyItem) {
        String defaultLabel = "默认色 · " + ItemColorPicker.describe(ActivityCatalog.defaultColor(this));
        FormKit.options(this, "事项", new String[]{"新建事项", "全部事项", defaultLabel}, -1, which -> {
            if (which == 0) addCatalogItem(name, color, selectedCatalog, changed);
            else if (which == 1) pickAllItems(applyItem);
            else pickDefaultColor();
        });
    }

    private void pickDefaultColor() {
        FormKit.showStyled(this, ItemColorPicker.buildFixed(this,
                ActivityCatalog.defaultColor(this), kind -> {
                    ActivityCatalog.setDefaultColor(this, kind);
                    renderDay();
                }));
    }

    /** 直接列出已有的全部事项：自建事项 + 固定事项，选中即填入名称与颜色。 */
    private void pickAllItems(java.util.function.Consumer<ActivityCatalog.Item> onPicked) {
        List<ActivityCatalog.Item> items = ActivityCatalog.allForPicker(this);
        String[] titles = new String[items.size()];
        for (int i = 0; i < items.size(); i++) titles[i] = items.get(i).title;
        FormKit.options(this, "全部事项", titles, -1, which -> onPicked.accept(items.get(which)));
    }

    private void addCatalogItem(final EditText name, final int[] color,
                                final String[] selectedCatalog, final Runnable changed) {
        EditText field = FormKit.textInput(this, "新事项名称", "");
        final int[] picked = {UiPalette.CAT_WALK};
        TextView swatch = button("颜色 · " + ItemColorPicker.describe(picked[0]), "选择颜色", null);
        swatch.setOnClickListener(v -> FormKit.showStyled(this, ItemColorPicker.buildFixed(
                this, picked[0], kind -> {
                    picked[0] = kind;
                    swatch.setText("颜色 · " + ItemColorPicker.describe(kind));
                })));
        LinearLayout box = dialogBox();
        box.addView(field);
        LinearLayout.LayoutParams swatchParams = new LinearLayout.LayoutParams(-2, -2);
        swatchParams.topMargin = dp(10);
        box.addView(swatch, swatchParams);
        FormKit.showStyled(this, new AlertDialog.Builder(this).setTitle("新建事项")
                .setView(box).setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    String title = field.getText().toString().trim();
                    if (title.isEmpty()) {
                        field.setError("请输入名称");
                        return;
                    }
                    ActivityCatalog.add(this, title, picked[0]);
                    if (name != null) {
                        name.setText(title);
                        name.setSelection(title.length());
                        color[0] = picked[0];
                        if (selectedCatalog != null) selectedCatalog[0] = title;
                    }
                    if (changed != null) changed.run();
                }).create());
    }

    /** 最近事项只列用户自己创建的事项，按最近使用排前；预设固定事项不混进来。 */
    private void addRecentActivities(LinearLayout host, EditText title, int[] color,
                                     String[] selectedCatalog) {
        long now = System.currentTimeMillis();
        java.util.Map<String, Long> lastUsed = new java.util.HashMap<>();
        for (ActivityTimeStore.Span item : ActivityTimeStore.overlapping(this,
                now - 30L * 24 * 60 * 60_000, now)) {
            if (!item.catalog) continue;
            Long prev = lastUsed.get(item.title);
            if (prev == null || item.end > prev) lastUsed.put(item.title, item.end);
        }
        List<ActivityCatalog.Item> ordered = new ArrayList<>(ActivityCatalog.custom(this));
        ordered.sort((a, b) -> {
            Long ta = lastUsed.get(a.title);
            Long tb = lastUsed.get(b.title);
            if (ta == null && tb == null) return 0;
            if (ta == null) return 1;
            if (tb == null) return -1;
            return Long.compare(tb, ta);
        });
        if (ordered.isEmpty()) return;
        boxLabel(host, "最近事项");
        LinearLayout rows = column();
        int columns = 3;
        int rowCount = (Math.min(12, ordered.size()) + columns - 1) / columns;
        for (int r = 0; r < rowCount; r++) {
            LinearLayout line = row();
            for (int c = 0; c < columns; c++) {
                int index = r * columns + c;
                if (index >= ordered.size() || index >= 12) {
                    line.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1f));
                    continue;
                }
                final ActivityCatalog.Item item = ordered.get(index);
                TextView chip = FormKit.text(this, item.title, 12,
                        UiPalette.categoryInk(item.color), true);
                chip.setGravity(Gravity.CENTER);
                chip.setSingleLine(true);
                chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
                chip.setMinimumHeight(dp(36));
                chip.setPadding(dp(6), dp(4), dp(6), dp(4));
                chip.setBackground(FormKit.round(this, UiPalette.categoryTint(item.color), 10));
                chip.setContentDescription("使用 " + item.title);
                FormKit.pressFeedback(chip, 10);
                chip.setOnClickListener(v -> {
                    title.setText(item.title);
                    title.setSelection(item.title.length());
                    color[0] = item.color;
                    selectedCatalog[0] = item.title;
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
                if (c > 0) params.leftMargin = dp(6);
                line.addView(chip, params);
            }
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, -2);
            if (r > 0) lineParams.topMargin = dp(6);
            rows.addView(line, lineParams);
        }
        host.addView(rows);
    }

    private void boxLabel(LinearLayout host, String label) {
        TextView view = FormKit.text(this, label, 13, UiPalette.MUTED, true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        params.bottomMargin = dp(6);
        host.addView(view, params);
    }

    private void confirmDelete(ActivityTimeStore.Span span) {
        FormKit.showStyled(this, new AlertDialog.Builder(this).setTitle("删除时间记录？")
                .setMessage(span.title).setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    ActivityTimeStore.remove(this, span);
                    renderDay();
                }).create());
    }

    private String duration(long millis) {
        long seconds = Math.max(0, millis / 1000);
        return String.format(Locale.getDefault(), "%02d:%02d:%02d",
                seconds / 3600, seconds / 60 % 60, seconds % 60);
    }

    private LinearLayout dialogBox() {
        LinearLayout box = column();
        box.setPadding(dp(20), dp(6), dp(20), 0);
        return box;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout row() {
        LinearLayout view = new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private TextView button(String label, String description, Runnable action) {
        TextView view = FormKit.text(this, label, 14, UiPalette.ACCENT, true);
        view.setGravity(Gravity.CENTER);
        view.setMinimumHeight(dp(44));
        view.setMinWidth(dp(44));
        view.setPadding(dp(8), 0, dp(8), 0);
        view.setContentDescription(description);
        FormKit.pressFeedback(view, 10);
        if (action != null) view.setOnClickListener(v -> action.run());
        return view;
    }

    private int dp(int size) {
        return FormKit.dp(this, size);
    }
}
