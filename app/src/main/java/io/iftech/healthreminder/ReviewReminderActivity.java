package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 复盘霸屏页：上面一条一条列出今天记过的（带时间，长按可改），下面接着写新的。
 * 写完点「继续」只新增一条，不退出页面。
 */
public final class ReviewReminderActivity extends Activity {
    private int ruleId = -1;
    private EditText input;
    private TextView continueButton;
    private TextView headerTitle;
    private TextView headerHint;
    private LinearLayout notesBox;
    private LinearLayout phraseRow;
    private List<ReviewStore.Entry> entries = new ArrayList<>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        UiPalette.applyWindow(getWindow());
        getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        ruleId = getIntent().getIntExtra("rule_id", -1);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(UiPalette.PAGE);
        setContentView(page);

        entries = ReviewStore.today(this);
        final boolean hasEntries = !ReviewStore.timeline(this, false).isEmpty();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(22), dp(30), dp(22), dp(18));
        GradientDrawable headBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, UiPalette.headGradient());
        float radius = dp(24);
        headBg.setCornerRadii(new float[]{0, 0, 0, 0, radius, radius, radius, radius});
        head.setBackground(headBg);

        // 第一行：左边「复盘」，右上角「复制」（只复制今天）
        LinearLayout topRow = new LinearLayout(this);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.addView(text("复盘", 12, UiPalette.MUTED, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        // 「完成」小胶囊：打开后，今天勾掉的任务/微习惯按时间插进下面的复盘时间线
        final TextView doneToggle = text("完成", 10,
                ReviewStore.includeDoneInCopy(this) ? UiPalette.ACCENT : UiPalette.MUTED, true);
        doneToggle.setGravity(Gravity.CENTER);
        doneToggle.setPadding(dp(11), dp(3), dp(11), dp(3));
        doneToggle.setContentDescription("在复盘时间线里显示今天完成的任务和微习惯");
        doneToggle.setBackground(donePill(ReviewStore.includeDoneInCopy(this)));
        doneToggle.setOnClickListener(v -> {
            boolean on = !ReviewStore.includeDoneInCopy(this);
            ReviewStore.setIncludeDoneInCopy(this, on);
            doneToggle.setTextColor(on ? UiPalette.ACCENT : UiPalette.MUTED);
            doneToggle.setBackground(donePill(on));
            reloadEntries();
            Toast.makeText(this, on
                    ? "完成的条目会按时间插进复盘里"
                    : "只显示复盘记录", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(-2, -2);
        toggleParams.rightMargin = dp(2);
        topRow.addView(doneToggle, toggleParams);
        TextView copy = text("复制", 12, UiPalette.ACCENT, true);
        copy.setPadding(dp(10), dp(4), dp(2), dp(4));
        copy.setContentDescription("复制今天的复盘");
        copy.setOnClickListener(v -> ReviewDialogs.copyToday(this));
        topRow.addView(copy);
        head.addView(topRow, new LinearLayout.LayoutParams(-1, -2));

        headerTitle = text(hasEntries ? "今天记的这些" : "今天过得怎么样？", 24,
                UiPalette.INK, true);
        FormKit.heading(headerTitle);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(6);
        head.addView(headerTitle, titleParams);
        headerHint = text(hasEntries ? "长按某一条可以改，下面接着写新的。" : "写一句就行，写完接着写。",
                13, UiPalette.MUTED, false);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
        hintParams.topMargin = dp(6);
        head.addView(headerHint, hintParams);
        page.addView(head, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(16), dp(20), dp(20));

        // 今天记过的：一条一条，带时间
        notesBox = new LinearLayout(this);
        notesBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams notesParams = new LinearLayout.LayoutParams(-1, -2);
        notesParams.bottomMargin = dp(6);
        body.addView(notesBox, notesParams);
        renderEntries();

        // 常用的话：点一下就填进输入框，长按删掉
        phraseRow = new LinearLayout(this);
        phraseRow.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.HorizontalScrollView phraseScroll = new android.widget.HorizontalScrollView(this);
        phraseScroll.setHorizontalScrollBarEnabled(false);
        phraseScroll.addView(phraseRow);
        LinearLayout.LayoutParams phraseParams = new LinearLayout.LayoutParams(-1, -2);
        phraseParams.bottomMargin = dp(10);
        LinearLayout phraseAndMood = new LinearLayout(this);
        phraseAndMood.setGravity(Gravity.CENTER_VERTICAL);
        TextView addPhraseButton = FormKit.text(this, "＋ 常用", 13, UiPalette.ACCENT, true);
        addPhraseButton.setGravity(Gravity.CENTER);
        addPhraseButton.setPadding(dp(12), dp(7), dp(12), dp(7));
        addPhraseButton.setBackground(FormKit.round(this, UiPalette.PALE, 12));
        addPhraseButton.setOnClickListener(v -> addPhrase());
        phraseAndMood.addView(addPhraseButton);
        phraseAndMood.addView(new ReviewMoodRow(this, ReviewStore.dayKey()));
        body.addView(phraseAndMood);
        body.addView(phraseScroll, phraseParams);
        renderPhrases();

        input = new EditText(this);
        input.setTextSize(16);
        input.setTextColor(UiPalette.INK);
        input.setHintTextColor(UiPalette.MUTED);
        input.setGravity(Gravity.TOP | Gravity.LEFT);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMinLines(3);
        input.setMaxLines(6);
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        input.setBackground(FormKit.round(this, UiPalette.PALE, 14));
        input.setHint(hasEntries
                ? "接着写点什么…"
                : "今天做了什么、心情、明天想改的一件事…");
        body.addView(input, new LinearLayout.LayoutParams(-1, -2));

        continueButton = text("继续", 16, Color.WHITE, true);
        continueButton.setGravity(Gravity.CENTER);
        continueButton.setPadding(0, dp(14), 0, dp(14));
        continueButton.setContentDescription("保存这一条");
        continueButton.setOnClickListener(v -> submit());
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-1, -2);
        buttonParams.topMargin = dp(18);
        body.addView(continueButton, buttonParams);

        refreshButton();
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { refreshButton(); }
        });

        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        // 进来就能写：光标已经在输入框里
        input.post(() -> FormKit.focus(input));
    }

    /** 把今天的时间线画出来：复盘记录 +（开关打开时）完成项，按时间穿插。 */
    private void renderEntries() {
        if (notesBox == null) return;
        notesBox.removeAllViews();
        List<ReviewStore.TimelineItem> items = ReviewStore.timeline(this,
                ReviewStore.includeDoneInCopy(this));
        notesBox.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        for (ReviewStore.TimelineItem item : items) {
            LinearLayout block = item.completion ? completionRow(item) : entryBlock(item);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = dp(2);
            notesBox.addView(block, params);
        }
    }

    /** 一条复盘记录：时间在左，文字从时间右侧开始，长按可改。 */
    private LinearLayout entryBlock(ReviewStore.TimelineItem item) {
        final int index = item.entryIndex;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        row.setPadding(0, dp(9), 0, dp(9));
        row.setContentDescription("复盘记录，长按编辑");

        if (item.at > 0) {
            TextView time = text(ReviewStore.clock(item.at), 11, UiPalette.MUTED, true);
            LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(dp(44), -2);
            timeParams.rightMargin = dp(10);
            row.addView(time, timeParams);
            time.setContentDescription("长按修改记录时间");
            time.setOnLongClickListener(v -> {
                ReviewDialogs.editTime(this, ReviewStore.dayKey(), index, item.at,
                        this::reloadEntries);
                return true;
            });
        } else {
            // 没时间的旧记录也占住时间列，文字才会和下面几条对齐
            View gap = new View(this);
            LinearLayout.LayoutParams gapParams = new LinearLayout.LayoutParams(dp(44), dp(1));
            gapParams.rightMargin = dp(10);
            row.addView(gap, gapParams);
        }
        TextView line = text(item.text, 15, UiPalette.INK, false);
        line.setLineSpacing(dp(4), 1f);
        row.addView(line, new LinearLayout.LayoutParams(0, -2, 1f));

        row.setOnLongClickListener(v -> {
            ReviewDialogs.editEntry(this, ReviewStore.dayKey(), index, item.text, item.at,
                    this::reloadEntries);
            return true;
        });
        return row;
    }

    /** 一条完成记录：时间列和复盘记录一样宽，勾勾正好落在复盘文字的起始位置。 */
    private LinearLayout completionRow(ReviewStore.TimelineItem item) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        row.setPadding(0, dp(7), 0, dp(7));
        row.setContentDescription("完成记录");

        TextView time = text(ReviewStore.clock(item.at), 11, UiPalette.MUTED, true);
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(dp(44), -2);
        timeParams.rightMargin = dp(10);
        row.addView(time, timeParams);

        TextView mark = text("✓", 12, UiPalette.ACCENT, true);
        mark.setPadding(0, dp(2), dp(6), 0);
        row.addView(mark);
        row.addView(text(item.text, 14, UiPalette.INK, false),
                new LinearLayout.LayoutParams(0, -2, 1f));
        return row;
    }

    /** 「完成」胶囊：开着是淡色实心 + 描边，关着只剩描边。 */
    private GradientDrawable donePill(boolean on) {
        GradientDrawable pill = FormKit.round(this,
                on ? UiPalette.SOFT : Color.TRANSPARENT, 20);
        pill.setStroke(dp(1), on ? UiPalette.ACCENT : UiPalette.BORDER);
        return pill;
    }

    private void reloadEntries() {
        entries = ReviewStore.today(this);
        renderEntries();
        updateHeader();
    }

    private void updateHeader() {
        boolean hasEntries = !ReviewStore.timeline(this, false).isEmpty();
        headerTitle.setText(hasEntries ? "今天记的这些" : "今天过得怎么样？");
        headerHint.setText(hasEntries ? "长按某一条可以改，下面接着写新的。" : "写一句就行，写完接着写。");
        input.setHint(hasEntries
                ? "接着写点什么…"
                : "今天做了什么、心情、明天想改的一件事…");
    }

    /** 没写东西时按钮是灰的，点不动。 */
    private void refreshButton() {
        boolean ready = input != null && input.getText() != null
                && !input.getText().toString().trim().isEmpty();
        continueButton.setAlpha(ready ? 1f : 0.4f);
        continueButton.setEnabled(ready);
        continueButton.setBackground(FormKit.round(this,
                ready ? UiPalette.ACCENT : UiPalette.DISABLED, 14));
    }

    /** 常用的话：点一下就插到光标处，长按删。 */
    private void renderPhrases() {
        if (phraseRow == null) return;
        phraseRow.removeAllViews();
        List<String> phrases = ReviewStore.reviewPhrases(this);
        for (final String phrase : phrases) {
            TextView chip = FormKit.text(this, phrase, 13, UiPalette.INK, false);
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setMaxWidth(dp(220));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setBackground(FormKit.round(this, UiPalette.SOFT, 12));
            chip.setOnClickListener(v -> insertPhrase(phrase));
            chip.setOnLongClickListener(v -> {
                FormKit.options(this, phrase, new String[]{"删掉这句"}, 0, index -> {
                    ReviewStore.removeReviewPhrase(this, phrase);
                    renderPhrases();
                });
                return true;
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.rightMargin = dp(8);
            phraseRow.addView(chip, params);
        }
    }

    private void insertPhrase(String phrase) {
        if (input == null || phrase == null || phrase.isEmpty()) return;
        Editable text = input.getText();
        if (text == null) return;
        int start = input.getSelectionStart();
        int end = input.getSelectionEnd();
        if (start < 0 || end < 0) {
            start = text.length();
            end = start;
        }
        if (start > end) {
            int flip = start;
            start = end;
            end = flip;
        }
        text.replace(start, end, phrase);
        input.setSelection(start + phrase.length());
        // 继续敲键盘接着写
        FormKit.focus(input);
    }

    /** 新增一句常用的话。 */
    private void addPhrase() {
        final EditText field = FormKit.textInput(this, "比如：今天有点累", "");
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(6), dp(20), 0);
        box.addView(field, new LinearLayout.LayoutParams(-1, -2));
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("新增常用")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String text = field.getText() == null ? "" : field.getText().toString().trim();
                    if (text.isEmpty()) {
                        Toast.makeText(this, "写一句再保存", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ReviewStore.addReviewPhrase(this, text);
                    renderPhrases();
                    dialog.dismiss();
                }));
        FormKit.showStyled(this, dialog);
    }

    private void submit() {
        String extra = input.getText() == null ? "" : input.getText().toString().trim();
        if (extra.isEmpty()) {
            Toast.makeText(this, "先写一句再继续", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean firstOfDay = ReviewStore.today(this).isEmpty();
        ReviewStore.add(this, extra);
        // 只有今天第一条才记完成、推明天，避免多写几条把完成次数刷高
        if (firstOfDay) {
            long now = System.currentTimeMillis();
            int id = ruleId >= 0 ? ruleId : ReviewStore.RULE_ID;
            ReminderRecord.finish(this, java.util.UUID.randomUUID().toString(), "复盘",
                    ReminderRecord.KIND_DONE, now, now, ReviewStore.read(this),
                    ReminderSettings.MODULE_REVIEW);
            ReviewStore.markDone(this, id);
        }
        // 不退出页面：上面多一条，下面清空接着写下一条
        reloadEntries();
        input.setText("");
        FormKit.focus(input);
        refreshButton();
        Toast.makeText(this, "已记下", Toast.LENGTH_SHORT).show();
    }

    private TextView text(String value, int size, int color, boolean bold) {
        return FormKit.text(this, value, size, color, bold);
    }

    private int dp(float value) {
        return FormKit.dp(this, value);
    }
}
