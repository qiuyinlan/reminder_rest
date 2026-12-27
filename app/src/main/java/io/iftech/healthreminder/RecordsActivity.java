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
    private ScrollView scroll;
    private TextView timerText;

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
        header.addView(button("补录", "补录时间段", () -> editSpan(null, suggestedTimes())));
        header.addView(button("⋯", "复盘菜单", this::showReviewMenu));
        page.addView(header);

        timer = row();
        timer.setPadding(dp(8), dp(2), dp(8), dp(2));
        timer.setBackground(FormKit.round(this, UiPalette.PALE, 14));
        LinearLayout.LayoutParams timerSize = new LinearLayout.LayoutParams(-1, -2);
        timerSize.setMargins(dp(16), 0, dp(16), dp(8));
        page.addView(timer, timerSize);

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
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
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
        if (running == null) {
            timer.addView(button("▶ 计时", "开始计时", this::nameTimer));
            return;
        }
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
        content.removeAllViews();
        String key = ReviewStore.dayKey(date);
        LinearLayout dates = row();
        dates.addView(button("‹", "前一天", () -> changeDay(-1)));
        TextView day = button(key.equals(ReviewStore.dayKey()) ? "今天" : ReviewDialogs.friendlyDay(key),
                "选择日期", () -> CalendarPicker.show(this, date, picked -> {
                    date = (Calendar) picked.clone();
                    refreshAtTop();
                }));
        dates.addView(day, new LinearLayout.LayoutParams(0, -2, 1));
        dates.addView(button("›", "后一天", () -> changeDay(1)));
        content.addView(dates);

        LinearLayout modes = FormKit.segmentGroup(this);
        addMode(modes, "时间轴", false);
        addMode(modes, "复盘", true);
        content.addView(modes);

        List<DayItem> items = dayItems(key);
        if (items.isEmpty()) {
            TextView empty = FormKit.text(this, "这一天还没有记录", 12, UiPalette.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(20), 0, dp(16));
            content.addView(empty);
        }
        for (DayItem item : items) addItem(key, item);
        if (!reviewOnly) addContinuation();
        addReviewComposer(key);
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
        TextView option = FormKit.segmentOption(this, label, reviewOnly == review);
        option.setMinimumHeight(dp(42));
        option.setSelected(reviewOnly == review);
        option.setOnClickListener(v -> {
            reviewOnly = review;
            refreshAtTop();
        });
        modes.addView(option, new LinearLayout.LayoutParams(0, -2, 1));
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
            return until > at
                    ? ReviewStore.clock(at) + "–" + (until < span.end
                            || ReminderRecord.dayStart(until) > ReminderRecord.dayStart(at)
                            ? "24:00" : ReviewStore.clock(until))
                    : ReviewStore.clock(at);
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

    private void addContinuation() {
        long[] times = suggestedTimes();
        String range = ReviewStore.clock(times[0]);
        if (times[1] > times[0]) range += "–" + ReviewStore.clock(times[1]);
        TextView add = button(range + "   ＋ 记一段", "接续补录", () -> editSpan(null, suggestedTimes()));
        add.setTextSize(13);
        add.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        add.setBackground(FormKit.round(this, UiPalette.PALE, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        content.addView(add, params);
    }

    private void addItem(String key, DayItem item) {
        boolean interval = item.until > item.at;
        LinearLayout line = row();
        line.setGravity(Gravity.TOP);
        line.setPadding(0, dp(4), 0, dp(4));
        content.addView(line, new LinearLayout.LayoutParams(-1, -2));

        TextView time = FormKit.text(this, interval ? item.time().replace('–', '\n') : item.time(),
                11, UiPalette.MUTED, false);
        time.setPadding(0, dp(4), dp(5), 0);
        line.addView(time, new LinearLayout.LayoutParams(dp(44), -2));
        TextView title = FormKit.text(this, item.text(), 13, UiPalette.INK, false);
        if (interval) {
            int kind = UiPalette.colorKind(item.span.color, item.span.title);
            title.setBackground(FormKit.round(this, UiPalette.categoryCard(kind), 8));
            title.setPadding(dp(8), dp(6), dp(8), dp(6));
        } else {
            title.setPadding(0, dp(4), 0, dp(4));
        }
        line.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (item.span != null) {
            line.setOnClickListener(v -> editSpan(item.span, null));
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
        note.setMinLines(2);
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
            renderDay();
        }));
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
        long start = ReviewStore.dayStartForKey(ReviewStore.dayKey(date));
        Calendar next = Calendar.getInstance();
        next.setTimeInMillis(start);
        next.add(Calendar.DAY_OF_MONTH, 1);
        long nextDay = next.getTimeInMillis();
        Calendar now = Calendar.getInstance();
        now.set(Calendar.SECOND, 0);
        now.set(Calendar.MILLISECOND, 0);
        long current = now.getTimeInMillis();
        long lastEnd = start;
        for (ActivityTimeStore.Span span : ActivityTimeStore.overlapping(this, start, nextDay)) {
            if (span.end <= current && span.end < nextDay && span.end > span.start) {
                lastEnd = Math.max(lastEnd, span.end);
            }
        }
        boolean today = current >= start && current < nextDay;
        if (lastEnd == start) {
            return today ? new long[]{Math.max(start, current - 30 * 60_000), current}
                    : new long[]{start + 9 * 60 * 60_000L, start + 9 * 60 * 60_000L};
        }
        return new long[]{lastEnd, today ? Math.max(lastEnd, current) : lastEnd};
    }

    private void editSpan(ActivityTimeStore.Span span, long[] suggested) {
        long[] times = span == null ? suggested : new long[]{span.start, span.end};
        boolean[] point = {times[0] == times[1]};
        int[] color = {span == null ? -1 : span.color};

        LinearLayout box = dialogBox();
        EditText name = FormKit.textInput(this, "做了什么？", span == null ? "" : span.title);
        box.addView(name);
        LinearLayout modes = FormKit.segmentGroup(this);
        TextView interval = FormKit.segmentOption(this, "时间段", !point[0]);
        TextView instant = FormKit.segmentOption(this, "时间点", point[0]);
        modes.addView(interval, new LinearLayout.LayoutParams(0, -2, 1));
        modes.addView(instant, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(modes);
        LinearLayout startTools = addTimeField(box, "开始", times, 0);
        LinearLayout startField = (LinearLayout) startTools.getChildAt(0);
        LinearLayout endField = addTimeField(box, "结束", times, 1);
        TextView swatch = button("颜色 · " + ItemColorPicker.describe(color[0]), "选择颜色", null);
        swatch.setOnClickListener(v -> ItemColorPicker.build(this, color[0], picked -> {
            color[0] = picked;
            swatch.setText("颜色 · " + ItemColorPicker.describe(picked));
        }).show());
        box.addView(swatch);
        Runnable updateMode = () -> {
            FormKit.setSegmentSelected(interval, !point[0]);
            FormKit.setSegmentSelected(instant, point[0]);
            ((TextView) startField.getChildAt(0)).setText(point[0] ? "时间" : "开始");
            FormKit.updateTimeField(startField, dateAndTime(times[0]));
            endField.setVisibility(point[0] ? android.view.View.GONE : android.view.View.VISIBLE);
            swatch.setVisibility(point[0] ? android.view.View.GONE : android.view.View.VISIBLE);
        };
        interval.setOnClickListener(v -> { point[0] = false; updateMode.run(); });
        instant.setOnClickListener(v -> { point[0] = true; updateMode.run(); });
        updateMode.run();

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(span == null ? "补录时间" : "编辑时间").setView(box)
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
                    if (!point[0] && times[1] <= times[0]) {
                        Toast.makeText(this, "结束时间要晚于开始时间", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    long end = point[0] ? times[0] : times[1];
                    ActivityTimeStore.Span saved = span == null
                            ? new ActivityTimeStore.Span(UUID.randomUUID().toString(), title, -1,
                                    color[0], times[0], end)
                            : span.edited(title, color[0], times[0], end);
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
        FormKit.showStyled(this, dialog);
    }

    private LinearLayout addTimeField(LinearLayout box, String label, long[] times, int index) {
        LinearLayout tools = row();
        LinearLayout field = FormKit.timeField(this, label, dateAndTime(times[index]));
        field.setOnClickListener(v -> {
            Calendar value = Calendar.getInstance();
            value.setTimeInMillis(times[index]);
            int seconds = 3600 * value.get(Calendar.HOUR_OF_DAY) + 60 * value.get(Calendar.MINUTE);
            String fieldLabel = ((TextView) field.getChildAt(0)).getText().toString();
            WheelPicker.time(this, fieldLabel.equals("时间") ? fieldLabel : fieldLabel + "时间",
                    "确定", seconds, false, picked -> {
                value.set(Calendar.HOUR_OF_DAY, picked / 3600);
                value.set(Calendar.MINUTE, picked / 60 % 60);
                value.set(Calendar.SECOND, 0);
                value.set(Calendar.MILLISECOND, 0);
                times[index] = value.getTimeInMillis();
                FormKit.updateTimeField(field, dateAndTime(times[index]));
            }).show();
        });
        tools.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(button("日期", "选择" + label + "日期", () -> {
            Calendar value = Calendar.getInstance();
            value.setTimeInMillis(times[index]);
            CalendarPicker.show(this, value, picked -> {
                value.set(picked.get(Calendar.YEAR), picked.get(Calendar.MONTH),
                        picked.get(Calendar.DAY_OF_MONTH));
                times[index] = value.getTimeInMillis();
                FormKit.updateTimeField(field, dateAndTime(times[index]));
            });
        }));
        box.addView(tools);
        return tools;
    }

    private String dateAndTime(long at) {
        Calendar value = Calendar.getInstance();
        value.setTimeInMillis(at);
        return ReviewStore.dayKey(value) + "  " + ReviewStore.clock(at);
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
