package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** A day of time spans, task completions, and review notes. */
public final class RecordsActivity extends Activity {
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
    private boolean reviewOnly;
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
            reviewOnly = state.getBoolean("review");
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
        state.putBoolean("review", reviewOnly);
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
        reviewOnly = false;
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
            reviewOnly = false;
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
        addMode(modes, "时间轴", false);
        addMode(modes, "复盘", true);
        dateControls.addView(modes);
        android.view.View divider = new android.view.View(this);
        divider.setBackgroundColor(UiPalette.hairline());
        dateControls.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));

        List<DayItem> items = dayItems(key);
        if (reviewOnly) {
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
        action.setBackground(FormKit.round(this, UiPalette.PALE, 10));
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

    private void addMode(LinearLayout modes, String label, boolean review) {
        boolean selected = reviewOnly == review;
        LinearLayout tab = column();
        TextView option = button(label, label, () -> {
            if (reviewOnly == review) return;
            reviewOnly = review;
            refreshAtTop();
        });
        option.setTextColor(selected ? UiPalette.ACCENT : UiPalette.MUTED);
        option.setSelected(selected);
        tab.addView(option, new LinearLayout.LayoutParams(-1, -2));
        android.view.View indicator = new android.view.View(this);
        if (selected) indicator.setBackgroundColor(UiPalette.ACCENT);
        LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(dp(24), dp(2));
        mark.gravity = Gravity.CENTER_HORIZONTAL;
        tab.addView(indicator, mark);
        modes.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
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
                !reviewOnly || ReviewStore.includeDoneInCopy(this))) {
            items.add(new DayItem(item));
        }
        if (!reviewOnly) {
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
            title.setPadding(dp(8), dp(8), dp(8), dp(8));
        } else {
            title.setPadding(0, dp(4), 0, dp(4));
        }
        if (interval) {
            LinearLayout card = row();
            int kind = UiPalette.colorKind(item.span.color, item.span.title);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            card.setMinimumHeight(dp(46));
            android.view.View colorMark = new android.view.View(this);
            colorMark.setBackground(FormKit.round(this, UiPalette.categoryStroke(kind), 2));
            LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(dp(3), dp(20));
            mark.leftMargin = dp(2);
            card.addView(colorMark, mark);
            card.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            TextView duration = FormKit.text(this, shortDuration(item.until - item.at),
                    11, UiPalette.MUTED, false);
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
        FormKit.options(this, "复盘", new String[]{"复制当前页", "复制全部复盘",
                showDone ? "复盘隐藏未备注完成项" : "复盘显示全部完成项"}, -1, which -> {
            if (which == 0) copyCurrent();
            else if (which == 1) ReviewDialogs.copyAll(this);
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
        if (today && lastEnd > 0) return new long[]{lastEnd, Math.max(lastEnd, end)};
        if (!today && lastEnd >= selectedDay) return new long[]{lastEnd, end};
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
        long[] times = span == null ? suggested : new long[]{span.start, span.end};
        boolean[] point = {times[0] == times[1]};
        int[] color = {span == null ? -1 : span.color};

        LinearLayout box = dialogBox();
        box.setFocusableInTouchMode(true);
        TextView length = FormKit.text(this, "", 13, UiPalette.MUTED, true);
        LinearLayout modes = FormKit.segmentGroup(this);
        TextView interval = FormKit.segmentOption(this, "时间段", !point[0]);
        TextView instant = FormKit.segmentOption(this, "时间点", point[0]);
        modes.addView(interval, new LinearLayout.LayoutParams(0, -2, 1));
        modes.addView(instant, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(modes);

        TimelineTimeWheel start = new TimelineTimeWheel(this, "开始", times[0]);
        TimelineTimeWheel endWheel = new TimelineTimeWheel(this, "结束", times[1]);
        LinearLayout wheels = row();
        wheels.addView(start, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams endParams = new LinearLayout.LayoutParams(0, -2, 1);
        endParams.leftMargin = dp(8);
        wheels.addView(endWheel, endParams);
        LinearLayout.LayoutParams wheelParams = new LinearLayout.LayoutParams(-1, -2);
        wheelParams.topMargin = dp(12);
        box.addView(wheels, wheelParams);

        LinearLayout adjustmentRow = row();
        adjustmentRow.addView(length, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout fineControls = column();
        boolean[] expanded = {false};
        TextView adjust = button("微调", "展开时长微调", null);
        adjust.setOnClickListener(v -> {
            expanded[0] = !expanded[0];
            fineControls.setVisibility(expanded[0] ? android.view.View.VISIBLE : android.view.View.GONE);
            adjust.setText(expanded[0] ? "收起" : "微调");
            adjust.setContentDescription(expanded[0] ? "收起时长微调" : "展开时长微调");
        });
        adjustmentRow.addView(adjust);
        box.addView(adjustmentRow);
        box.addView(fineControls);

        LinearLayout shortcuts = row();
        TextView tail = button("接上段", "把开始时间接到上一段末尾", () -> {
            long last = latestIntervalEnd(endWheel.value(), span == null ? null : span.id);
            if (last > 0) start.setValue(last);
        });
        shortcuts.addView(tail, new LinearLayout.LayoutParams(0, -2, 1));
        TextView now = button("到现在", "结束时间设为现在",
                () -> endWheel.setValue(System.currentTimeMillis()));
        shortcuts.addView(now, new LinearLayout.LayoutParams(0, -2, 1));
        fineControls.addView(shortcuts);
        android.widget.SeekBar lengthSlider = new android.widget.SeekBar(this);
        lengthSlider.setMax(6 * 60);
        lengthSlider.setContentDescription("调整时间段用时，单位分钟");
        lengthSlider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar, int progress, boolean user) {
                if (user) endWheel.setValue(start.value() + Math.max(1, progress) * 60_000L);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) { }
        });
        fineControls.addView(lengthSlider, new LinearLayout.LayoutParams(-1, dp(44)));

        EditText name = FormKit.textInput(this, "做了什么？", span == null ? "" : span.title);
        TextView swatch = button("颜色 · " + ItemColorPicker.describe(color[0]), "选择颜色", null);
        swatch.setOnClickListener(v -> ItemColorPicker.build(this, color[0], picked -> {
            color[0] = picked;
            swatch.setText("颜色 · " + ItemColorPicker.describe(picked));
        }).show());
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, -2);
        nameParams.topMargin = dp(8);
        box.addView(name, nameParams);
        addRecentActivities(box, name, color,
                () -> swatch.setText("颜色 · " + ItemColorPicker.describe(color[0])));
        box.addView(swatch);
        Runnable updateLength = () -> {
            long elapsed = endWheel.value() - start.value();
            int minutes = (int) Math.min(7 * 24 * 60, Math.max(0, elapsed / 60_000));
            if (minutes > lengthSlider.getMax()) lengthSlider.setMax(minutes);
            if (lengthSlider.getProgress() != minutes) lengthSlider.setProgress(minutes);
            length.setText(point[0] ? ReviewStore.clock(start.value())
                    : elapsed > 0 ? "用时 " + shortDuration(elapsed) : "结束须晚于开始");
            length.setTextColor(!point[0] && elapsed <= 0 ? UiPalette.WARN : UiPalette.MUTED);
            swatch.setText("颜色 · " + ItemColorPicker.describe(color[0]));
        };
        start.onChange(updateLength);
        endWheel.onChange(updateLength);
        Runnable updateMode = () -> {
            FormKit.setSegmentSelected(interval, !point[0]);
            FormKit.setSegmentSelected(instant, point[0]);
            start.setLabel(point[0] ? "时间" : "开始");
            endWheel.setVisibility(point[0] ? android.view.View.GONE : android.view.View.VISIBLE);
            adjust.setVisibility(point[0] ? android.view.View.GONE : android.view.View.VISIBLE);
            fineControls.setVisibility(!point[0] && expanded[0]
                    ? android.view.View.VISIBLE : android.view.View.GONE);
            swatch.setVisibility(point[0] ? android.view.View.GONE : android.view.View.VISIBLE);
            updateLength.run();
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
                    ActivityTimeStore.Span saved = span == null
                            ? new ActivityTimeStore.Span(UUID.randomUUID().toString(), title, -1,
                                    color[0], start.value(), end)
                            : span.edited(title, color[0], start.value(), end);
                    ActivityTimeStore.save(this, saved);
                    dialog.dismiss();
                    long currentDay = ReviewStore.dayStartForKey(ReviewStore.dayKey(date));
                    Calendar nextDay = Calendar.getInstance();
                    nextDay.setTimeInMillis(currentDay);
                    nextDay.add(Calendar.DAY_OF_MONTH, 1);
                    if (saved.end < currentDay || saved.start >= nextDay.getTimeInMillis()) {
                        date.setTimeInMillis(saved.start);
                    }
                    reviewOnly = false;
                    renderDay();
                }));
        dialog.show();
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setGravity(Gravity.BOTTOM);
            window.setBackgroundDrawable(FormKit.round(this, android.graphics.Color.WHITE, 22));
            window.setLayout(-1, -2);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        box.requestFocus();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(UiPalette.ACCENT);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(UiPalette.MUTED);
    }

    private void addRecentActivities(LinearLayout box, EditText title, int[] color, Runnable changed) {
        long now = System.currentTimeMillis();
        List<ActivityTimeStore.Span> recent = ActivityTimeStore.overlapping(this,
                now - 30L * 24 * 60 * 60_000, now);
        recent.sort(Comparator.comparingLong((ActivityTimeStore.Span item) -> item.end).reversed());
        if (recent.isEmpty()) return;
        box.addView(FormKit.editorLabel(this, "最近事项", true));
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = row();
        strip.addView(chips);
        box.addView(strip);
        java.util.Set<String> shown = new java.util.HashSet<>();
        for (ActivityTimeStore.Span item : recent) {
            if (!shown.add(item.title)) continue;
            TextView chip = button(item.title, "使用 " + item.title, () -> {
                title.setText(item.title);
                title.setSelection(title.length());
                color[0] = item.color;
                changed.run();
            });
            chip.setTextSize(12);
            chip.setBackground(FormKit.round(this, UiPalette.PALE, 10));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.rightMargin = dp(6);
            chips.addView(chip, params);
            if (shown.size() == 8) break;
        }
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
