package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 「现在」页：先定下此刻要做的一件，其他念头一律丢进「刚想到的」。
 *
 * 设计的重点不是清单，而是**只留一条主线**：
 * 顶部永远是当前主任务（大字 + 已专注时长），
 * 想跑偏的念头只能占一行位置，排到下面去，做完再回来挑。
 */
public final class FocusActivity extends Activity {
    /** 候选任务最多展示几行，剩下的回任务页看。 */
    private static final int MAX_PICKER_ROWS = 8;

    private LinearLayout headerHost;
    private LinearLayout container;
    private TextView headerMeta;
    private EditText ideaInput;
    private EditText customInput;

    // 三个任务槽位的 UI 引用
    private TextView mainElapsed;
    private TextView sub1Elapsed;
    private TextView sub2Elapsed;

    private boolean pickerOpen;
    /** 「宝箱」那一节的任务列表是否展开。 */
    private boolean boardOpen = true;
    /** 刚从系统设置里授权回来，落地就自动把悬浮条打开。 */
    private boolean pendingBubble;
    private String doneBanner = "";
    private String ideaDraft = "";
    private String customDraft = "";
    /** 每个槽位自己的子任务草稿，互不串（以前共用一份，写支线会跑到主线去）。 */
    private final java.util.Map<String, String> subDrafts = new java.util.HashMap<>();
    /** 人生看板当前停留的页面：lane:0 / lane:1 / goal:<id>。 */
    private String lifePageKey = "";
    /** 总览：把所有页面卡片竖着铺开。 */
    private boolean lifeOverview = false;
    private LifeScrollView lifeScroll;
    private boolean lifeSnapEnabled;
    private boolean lifeVerticalTouching;
    private int lifeVerticalPage;
    private View lifeRowsView;
    private View lifeMainPageView;
    private View lifeSidePageView;
    private int lifePageMinHeight;
    private final Runnable lifeVerticalSettle = this::settleLifeVerticalScroll;
    /** 右上角一键收起/展开。 */
    private boolean lifeCollapsed = false;
    /** 每个目标自己的关联任务折叠状态。 */
    private final java.util.Set<String> lifeTaskCollapsed = new java.util.HashSet<>();

    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refreshLiveTexts();
            ticker.postDelayed(this, 60 * 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        lifePageKey = LifeStore.pageKey(this);
        if (lifePageKey.isEmpty()) {
            List<String> oldPath = LifeStore.loadPath(this);
            if (!oldPath.isEmpty()) lifePageKey = goalPageKey(oldPath.get(oldPath.size() - 1));
        }
        if (lifePageKey.isEmpty()) lifePageKey = lanePageKey(LifeStore.lastLane(this));

        FrameLayout shell = new FrameLayout(this);
        shell.setBackgroundColor(UiPalette.PAGE);
        setContentView(shell);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiPalette.page());
        shell.addView(root, new FrameLayout.LayoutParams(-1, -1));

        headerHost = new LinearLayout(this);
        headerHost.setOrientation(LinearLayout.VERTICAL);
        root.addView(headerHost, new LinearLayout.LayoutParams(-1, -2));

        LifeScrollView scroll = new LifeScrollView(this);
        lifeScroll = scroll;
        lifeVerticalPage = LifeStore.lastLane(this) == LifeStore.SIDE ? 1 : 0;
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setTouchListener(touching -> {
            lifeVerticalTouching = touching;
            if (!lifeSnapEnabled || lifeScroll == null) return;
            lifeScroll.removeCallbacks(lifeVerticalSettle);
            if (!touching) lifeScroll.postDelayed(lifeVerticalSettle, 120);
        });
        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            if (!lifeSnapEnabled || lifeVerticalTouching || lifeScroll == null) return;
            lifeScroll.removeCallbacks(lifeVerticalSettle);
            lifeScroll.postDelayed(lifeVerticalSettle, 160);
        });
        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(container, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingBubble) {
            pendingBubble = false;
            if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)) {
                FocusBubbleService.setOn(this, true);
                FocusBubbleService.start(this);
            }
        }
        pickerOpen = !FocusStore.hasCurrent(this);
        render();
        ticker.removeCallbacks(tick);
        ticker.postDelayed(tick, 60 * 1000L);
    }

    @Override
    protected void onPause() {
        ticker.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (lifeOverview) {
            lifeOverview = false;
            render();
            return;
        }
        if (lifePageKey.startsWith(PAGE_PREFIX_GOAL)) {
            LifeStore.Goal goal = LifeStore.byId(this, lifePageKey.substring(PAGE_PREFIX_GOAL.length()));
            if (goal != null) {
                openLifeParentPage(goal);
                return;
            }
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------ 页面骨架

    private void render() {
        captureDrafts();
        if (headerHost != null) {
            headerHost.removeAllViews();
            headerHost.addView(buildHeader());
        }
        if (container == null) return;
        container.removeAllViews();

        if (!doneBanner.isEmpty()) container.addView(buildDoneBanner());

        // “现在”只承载人生目标看板；任务槽位仍由任务页和悬浮服务管理。
        mainElapsed = null;
        sub1Elapsed = null;
        sub2Elapsed = null;
        container.addView(buildLifeBoard());
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(20), dp(14), dp(20), dp(16));

        GradientDrawable headBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                UiPalette.headGradient());
        float radius = dp(24);
        headBg.setCornerRadii(new float[]{0, 0, 0, 0, radius, radius, radius, radius});
        header.setBackground(headBg);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = text("‹ 返回", 14, UiPalette.MUTED, true);
        back.setPadding(dp(2), dp(6), dp(10), dp(6));
        back.setOnClickListener(v -> handleLifeBack());
        row.addView(back);

        row.addView(text("现在", 24, UiPalette.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        TextView overview = text(lifeOverview ? "返回" : "总览", 13, UiPalette.ACCENT, true);
        overview.setPadding(dp(10), dp(6), dp(2), dp(6));
        overview.setContentDescription(lifeOverview ? "返回卡片" : "查看全部卡片");
        overview.setOnClickListener(v -> {
            lifeOverview = !lifeOverview;
            render();
        });
        row.addView(overview);
        TextView lifeToggle = text(lifeCollapsed ? "展开" : "收起", 13, UiPalette.ACCENT, true);
        lifeToggle.setPadding(dp(10), dp(6), dp(2), dp(6));
        lifeToggle.setContentDescription(lifeCollapsed ? "展开全部" : "收起全部");
        lifeToggle.setOnClickListener(v -> {
            lifeCollapsed = !lifeCollapsed;
            render();
        });
        row.addView(lifeToggle);
        header.addView(row);

        headerMeta = text("", 12, UiPalette.MUTED, false);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
        metaParams.topMargin = dp(4);
        header.addView(headerMeta, metaParams);
        return header;
    }

    /** 每 60 秒只刷这两行文字，不重建整页（否则输入框里的字会丢）。 */
    private void refreshLiveTexts() {
        if (headerMeta != null) headerMeta.setText(metaText());
        // 刷新三个槽位的倒计时显示
        if (mainElapsed != null) {
            FocusStore.TaskSlot main = FocusStore.getMain(this);
            mainElapsed.setText(main.isRunning() ? "已 " + elapsedText(main.startedAt) : "");
        }
        if (sub1Elapsed != null) {
            FocusStore.TaskSlot sub1 = FocusStore.getSub1(this);
            sub1Elapsed.setText(sub1.isRunning() ? "已 " + elapsedText(sub1.startedAt) : "");
        }
        if (sub2Elapsed != null) {
            FocusStore.TaskSlot sub2 = FocusStore.getSub2(this);
            sub2Elapsed.setText(sub2.isRunning() ? "已 " + elapsedText(sub2.startedAt) : "");
        }
    }

    private String metaText() {
        java.text.SimpleDateFormat format =
                new java.text.SimpleDateFormat("M月d日 EEEE", Locale.CHINA);
        String today = format.format(new java.util.Date());
        int[] stats = todayFocus();
        if (stats[0] <= 0) return today + " · 今天还没专注";
        return today + " · 专注 " + stats[0] + " 段 " + stats[1] + " 分钟";
    }

    /** 今天的专注段数与分钟数：只数本页「做完了」写下的记录。 */
    private int[] todayFocus() {
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        int segments = 0;
        long minutes = 0;
        for (ReminderRecord record : ReminderRecord.all(this)) {
            if (!record.isModule(ReminderSettings.MODULE_TASK)) continue;
            if (!ReminderRecord.KIND_DONE.equals(record.kind)) continue;
            if (record.reason == null || !record.reason.startsWith("专注")) continue;
            if (record.endedAt < dayStart) continue;
            segments++;
            long delta = record.endedAt - record.startedAt;
            if (delta > 0) minutes += Math.max(1, delta / 60000);
        }
        return new int[]{segments, (int) minutes};
    }

    // ---------------------------------------------------------- 任务卡片（3 个并行槽位）

    /**
     * 通用任务卡片构建器
     * @param slot 任务槽位数据
     * @param label 槽位标签（主线/支线 1/支线 2）
     * @param onComplete 完成按钮回调
     * @param onClear 清空按钮回调
     */
    private View buildTaskCard(final FocusStore.TaskSlot slot, final String label,
                               final Runnable onComplete, final Runnable onClear) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                UiPalette.heroGradient());
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), UiPalette.BORDER);
        card.setBackground(bg);
        card.setPadding(dp(14), dp(11), dp(14), dp(11));
        card.setElevation(dp(1));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = dp(10);
        card.setLayoutParams(cardParams);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int dotColor = slot.isEmpty() ? UiPalette.MUTED :
                       slot.isRunning() ? UiPalette.ACCENT : UiPalette.SOFT;
        top.addView(dotView(dotColor), new LinearLayout.LayoutParams(dp(7), dp(7)));
        TextView labelView = text(label, 11, dotColor, true);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, -2, 1f);
        labelParams.leftMargin = dp(7);
        top.addView(labelView, labelParams);

        // 根据槽位选择对应的 elapsed TextView
        String elapsed = slot.isRunning() ? "已 " + elapsedText(slot.startedAt) : "";
        TextView elapsedView;
        if (label.equals("主线任务")) {
            elapsedView = mainElapsed = text(elapsed, 11, UiPalette.MUTED, true);
        } else if (label.equals("支线任务 1")) {
            elapsedView = sub1Elapsed = text(elapsed, 11, UiPalette.MUTED, true);
        } else {
            elapsedView = sub2Elapsed = text(elapsed, 11, UiPalette.MUTED, true);
        }
        top.addView(elapsedView);

        // 设时长：只画一个时钟图标
        TextView targetChip = text("⏱", 13,
                slot.targetSeconds > 0 ? UiPalette.ACCENT : UiPalette.MUTED, false);
        targetChip.setGravity(Gravity.CENTER);
        targetChip.setPadding(dp(6), dp(1), dp(6), dp(1));
        targetChip.setContentDescription("设置时长");
        targetChip.setOnClickListener(v -> pickTarget(slot));
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(-2, -2);
        chipParams.leftMargin = dp(4);
        top.addView(targetChip, chipParams);

        if (!slot.isEmpty() && slot.isRunning()) {
            TextView more = text("⋯", 14, UiPalette.MUTED, true);
            more.setGravity(Gravity.CENTER);
            more.setPadding(dp(8), 0, dp(2), 0);
            more.setContentDescription("更多");
            more.setOnClickListener(v -> showSlotMenu(slot.slotKey));
            top.addView(more);
        }
        card.addView(top);

        if (slot.isEmpty()) {
            // 空槽位：一行输入框 + 设定
            LinearLayout inputRow = new LinearLayout(this);
            inputRow.setGravity(Gravity.CENTER_VERTICAL);
            EditText titleInput = FormKit.input(this, InputType.TYPE_CLASS_TEXT);
            titleInput.setSingleLine(true);
            titleInput.setHint("输入任务名称");
            inputRow.addView(titleInput, new LinearLayout.LayoutParams(0, dp(44), 1f));

            TextView setBtn = pill("设定", UiPalette.ACCENT, Color.WHITE);
            setBtn.setTextSize(14);
            setBtn.setOnClickListener(v -> {
                String title = titleInput.getText().toString().trim();
                if (title.isEmpty()) {
                    Toast.makeText(this, "先写任务名称", Toast.LENGTH_SHORT).show();
                    return;
                }
                ReminderSettings.Rule rule = FocusStore.createTaskRule(this, title);
                int ruleId = rule != null ? rule.id : -1;
                int targetSec = 25 * 60;
                if (label.equals("主线任务")) {
                    FocusStore.setMain(this, title, ruleId, targetSec);
                } else if (label.equals("支线任务 1")) {
                    FocusStore.setSub1(this, title, ruleId, targetSec);
                } else {
                    FocusStore.setSub2(this, title, ruleId, targetSec);
                }
                render();
            });
            LinearLayout.LayoutParams setParams = new LinearLayout.LayoutParams(dp(62), dp(44));
            setParams.leftMargin = dp(8);
            inputRow.addView(setBtn, setParams);
            LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, -2);
            inputParams.topMargin = dp(8);
            card.addView(inputRow, inputParams);
        } else {
            // 标题：点一下进拆任务页（跟任务页点行同一个界面）
            LinearLayout titleRow = new LinearLayout(this);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = text(slot.title, 15, UiPalette.INK, true);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            titleRow.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView arrow = text("›", 15, UiPalette.MUTED, true);
            arrow.setPadding(dp(6), 0, 0, 0);
            titleRow.addView(arrow);
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
            titleParams.topMargin = dp(6);
            card.addView(titleRow, titleParams);
            if (slot.ruleId >= 0) {
                titleRow.setOnClickListener(v -> openSubtasks(slot));
            }

            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(-1, -2);
            actionsParams.topMargin = dp(8);
            card.addView(actions, actionsParams);

            TextView primary = pill(slot.isRunning() ? "做完了" : "开始做",
                    UiPalette.ACCENT, Color.WHITE);
            primary.setTextSize(14);
            primary.setOnClickListener(v -> {
                if (slot.isRunning()) {
                    onComplete.run();
                } else {
                    FocusStore.startSlot(this, slot.slotKey);
                    render();
                }
            });
            actions.addView(primary, new LinearLayout.LayoutParams(0, dp(40), 1f));

            TextView clear = text("清空", 12, UiPalette.MUTED, true);
            clear.setGravity(Gravity.CENTER);
            clear.setPadding(dp(10), dp(4), dp(2), dp(4));
            clear.setOnClickListener(v -> onClear.run());
            LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(-2, -2);
            clearParams.leftMargin = dp(6);
            actions.addView(clear, clearParams);
        }
        return card;
    }

    /** 点任务跳到拆任务页（复用任务页的子任务界面）。 */
    private void openSubtasks(FocusStore.TaskSlot slot) {
        startActivity(new Intent(this, SubtaskActivity.class)
                .putExtra(SubtaskActivity.EXTRA_PARENT_ID, slot.ruleId)
                .putExtra(SubtaskActivity.EXTRA_PARENT_TITLE, slot.title));
    }

    /** 槽位下的步骤：直接在这里勾、也能现场加一条。 */
    private View buildSubtaskBlock(final FocusStore.TaskSlot slot) {
        final int ruleId = slot.ruleId;
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blockParams = new LinearLayout.LayoutParams(-1, -2);
        blockParams.topMargin = dp(14);
        block.setLayoutParams(blockParams);

        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<ReminderSettings.Rule> subs = Subtasks.of(this, ruleId);
        int doneCount = 0;
        for (ReminderSettings.Rule sub : subs) {
            if (Subtasks.doneToday(this, ruleId, sub.title, dayStart)) doneCount++;
        }

        if (!subs.isEmpty()) {
            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.addView(text("步骤", 12, UiPalette.MUTED, true),
                    new LinearLayout.LayoutParams(0, -2, 1f));
            head.addView(text(doneCount + " / " + subs.size(), 12,
                    doneCount >= subs.size() ? UiPalette.ACCENT : UiPalette.MUTED, true));
            LinearLayout.LayoutParams headParams = new LinearLayout.LayoutParams(-1, -2);
            headParams.bottomMargin = dp(4);
            block.addView(head, headParams);

            block.addView(buildStepsStrip(ruleId, subs, dayStart, 10));
        }

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText stepInput = FormKit.input(this, InputType.TYPE_CLASS_TEXT);
        stepInput.setSingleLine(true);
        stepInput.setHint("再拆一步（可选）");
        String draft = subDrafts.get(slot.slotKey);
        stepInput.setText(draft == null ? "" : draft);
        stepInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable s) {
                subDrafts.put(slot.slotKey, s == null ? "" : s.toString());
            }
        });
        inputRow.addView(stepInput, new LinearLayout.LayoutParams(0, dp(48), 1f));

        TextView add = text("＋", 18, UiPalette.ACCENT, true);
        add.setGravity(Gravity.CENTER);
        add.setBackground(FormKit.round(this, Color.WHITE, 10));
        add.setOnClickListener(v -> addSubtask(slot, stepInput));
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        addParams.leftMargin = dp(8);
        inputRow.addView(add, addParams);

        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, -2);
        inputParams.topMargin = dp(8);
        block.addView(inputRow, inputParams);
        return block;
    }

    private void addSubtask(FocusStore.TaskSlot slot, EditText input) {
        String title = input == null ? "" : input.getText().toString().trim();
        if (title.isEmpty()) {
            Toast.makeText(this, "先写这一步做什么", Toast.LENGTH_SHORT).show();
            return;
        }
        int ruleId = slot.ruleId;
        List<ReminderSettings.Rule> existing = Subtasks.of(this, ruleId);
        int step = existing.isEmpty() ? 0 : (existing.get(existing.size() - 1).step + 1);
        Subtasks.add(this, ruleId, title, step);
        subDrafts.put(slot.slotKey, "");
        if (input != null) input.setText("");
        render();
    }

    private void showStepMenu(final ReminderSettings.Rule sub) {
        FormKit.options(this, sub.title, new String[]{"改名字", "删掉"}, 1, which -> {
            if (which == 0) renameStep(sub);
            else confirmDeleteSubtask(sub);
        });
    }

    private void renameStep(final ReminderSettings.Rule sub) {
        final EditText input = FormKit.textInput(this, "步骤名字", sub.title);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(10), dp(18), dp(0));
        form.addView(input, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("改名字")
                .setView(form)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String title = input.getText().toString().trim();
                    if (title.isEmpty()) {
                        Toast.makeText(this, "名字不能是空的", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ReminderSettings.upsertRule(this, sub.withTitle(title));
                    dialog.dismiss();
                    render();
                }));
        FormKit.showStyled(this, dialog);
    }

    private void confirmDeleteSubtask(final ReminderSettings.Rule sub) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("删掉这一步？")
                .setMessage(sub.title)
                .setNegativeButton("留着", null)
                .setPositiveButton("删掉", (d, w) -> {
                    Subtasks.delete(this, sub);
                    render();
                })
                .create();
        FormKit.showStyled(this, dialog);
    }

    /** 显示槽位菜单（放回想法/清空） */
    private void showSlotMenu(final String slotKey) {
        FocusStore.TaskSlot slot;
        if (slotKey.equals(FocusStore.KEY_MAIN)) {
            slot = FocusStore.getMain(this);
        } else if (slotKey.equals(FocusStore.KEY_SUB1)) {
            slot = FocusStore.getSub1(this);
        } else {
            slot = FocusStore.getSub2(this);
        }

        if (slot.isEmpty()) return;

        FormKit.options(this, slot.title,
                new String[]{"放回宝箱", "先放下，不记录"}, -1, which -> {
                    if (which == 0 && !slot.title.isEmpty()) {
                        FocusStore.addIdea(this, slot.title, slot.ruleId);
                    }
                    clearSlot(slotKey);
                });
    }

    /** 时长显示：25分 / 1时20分 / 45秒 / 设时长。 */
    private String durationLabel(int seconds) {
        if (seconds <= 0) return "设时长";
        if (seconds < 60) return seconds + "秒";
        int minutes = seconds / 60;
        int rest = seconds % 60;
        if (minutes < 60) return rest == 0 ? minutes + "分" : minutes + "分" + rest + "秒";
        int hours = minutes / 60;
        int m = minutes % 60;
        return m == 0 ? hours + "时" : hours + "时" + m + "分";
    }

    /** 时钟按钮：时/分/秒三个滚轮选时长，随时可改。 */
    private void pickTarget(final FocusStore.TaskSlot slot) {
        int initial = slot.targetSeconds > 0 ? slot.targetSeconds : 25 * 60;
        AlertDialog dialog = WheelPicker.time(this, "设个时长", "好", initial, true, seconds -> {
            if (seconds <= 0) {
                Toast.makeText(this, "时长要大于 0", Toast.LENGTH_SHORT).show();
                return;
            }
            FocusStore.setTarget(this, slot.slotKey, seconds);
            render();
        });
        dialog.show();
    }

    /** 完成指定槽位的任务 */
    private void completeSlot(String slotKey) {
        FocusStore.TaskSlot slot;
        if (slotKey.equals(FocusStore.KEY_MAIN)) {
            slot = FocusStore.getMain(this);
        } else if (slotKey.equals(FocusStore.KEY_SUB1)) {
            slot = FocusStore.getSub1(this);
        } else {
            slot = FocusStore.getSub2(this);
        }

        if (slot.isEmpty()) return;

        final long startedAt = slot.startedAt;
        final long now = System.currentTimeMillis();

        ReminderRecord.finish(this, UUID.randomUUID().toString(), slot.title,
                ReminderRecord.KIND_DONE, startedAt > 0 ? startedAt : now, now,
                "专注完成 (" + slot.slotKey + ")", ReminderSettings.MODULE_TASK);

        if (slot.ruleId >= 0) {
            final long dayStart = ReminderRecord.dayStart(now);
            ReminderSettings.Rule rule = ReminderSettings.ruleById(this, slot.ruleId);
            if (rule != null) {
                for (ReminderSettings.Rule sub : Subtasks.of(this, slot.ruleId)) {
                    if (!Subtasks.doneToday(this, slot.ruleId, sub.title, dayStart)) {
                        Subtasks.toggleQuiet(this, slot.ruleId, sub.title, false, dayStart);
                    }
                }
                ReminderSettings.markCompleted(this, slot.ruleId, Math.max(1, rule.dailyTarget));
            } else {
                Habits.Habit habit = Habits.byParentId(this, slot.ruleId);
                if (habit != null && !Habits.isCompletedToday(this, habit.id, dayStart)) {
                    Habits.toggleCompletion(this, habit.id, dayStart, true);
                }
            }
        }

        long minutes = startedAt > 0 ? Math.max(1, (now - startedAt) / 60000) : 0;
        doneBanner = minutes > 0
                ? "「" + slot.title + "」做完，用了 " + minutes + " 分钟"
                : "「" + slot.title + "」做完了";
        clearSlot(slotKey);
    }

    /** 清空指定槽位 */
    private void clearSlot(String slotKey) {
        FocusStore.clearSlot(this, slotKey);
        render();
    }

    /** 完成主任务：写一条带真实时长的记录，顺带把步骤全勾上。（保留向后兼容） */
    @Deprecated
    private void completeCurrent() {
        completeSlot(FocusStore.KEY_MAIN);
    }

    private View buildDoneBanner() {
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.VERTICAL);
        banner.setBackground(FormKit.round(this, UiPalette.PALE, 14));
        banner.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(12);
        banner.setLayoutParams(params);

        banner.addView(text("✓ " + doneBanner, 13, UiPalette.ACCENT, true));
        TextView next = text("挑下一件吧，或者先歇会儿。", 12, UiPalette.MUTED, false);
        next.setPadding(0, dp(4), 0, 0);
        banner.addView(next);
        banner.setOnClickListener(v -> {
            doneBanner = "";
            render();
        });
        return banner;
    }

    // -------------------------------------------------------------- 挑一件

    private View buildPicker() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(FormKit.round(this, Color.WHITE, 18));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setElevation(dp(2));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = dp(14);
        card.setLayoutParams(cardParams);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text("添加任务到槽位", 14, UiPalette.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        if (pickerOpen) {
            TextView collapse = text("收起", 12, UiPalette.MUTED, true);
            collapse.setPadding(dp(10), dp(4), dp(2), dp(4));
            collapse.setOnClickListener(v -> {
                pickerOpen = false;
                render();
            });
            head.addView(collapse);
        }
        card.addView(head);

        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<Integer> ideaIds = FocusStore.ideaRuleIds(this);
        List<ReminderSettings.Rule> pending = new ArrayList<>();
        for (ReminderSettings.Rule task : Tasks.today(this)) {
            if (ideaIds.contains(task.id)) continue;
            if (!ReminderRecord.completedOn(this, ReminderSettings.MODULE_TASK, task.title, dayStart)) {
                pending.add(task);
            }
        }

        // 微习惯也在候选里：任务页上能看到的，这里都能挑
        List<Habits.Habit> habits = Habits.todayScheduled(this);
        if (!habits.isEmpty()) {
            card.addView(pickerSectionLabel("微习惯"));
            for (int i = 0; i < habits.size(); i++) {
                if (i > 0) card.addView(rowDivider());
                card.addView(buildHabitPickerRow(habits.get(i), dayStart));
            }
        }

        if (pending.isEmpty() && habits.isEmpty()) {
            TextView empty = text("今天清单是空的，直接在下面写一件", 13, UiPalette.MUTED, false);
            empty.setPadding(dp(2), dp(12), dp(2), dp(4));
            card.addView(empty);
        } else if (!pending.isEmpty()) {
            card.addView(pickerSectionLabel("今日任务"));
            int shown = Math.min(pending.size(), MAX_PICKER_ROWS);
            for (int i = 0; i < shown; i++) {
                if (i > 0) card.addView(rowDivider());
                card.addView(buildPickerRow(pending.get(i)));
            }
            if (pending.size() > shown) {
                TextView rest = text("还有 " + (pending.size() - shown) + " 件在任务页", 12,
                        UiPalette.MUTED, false);
                rest.setPadding(dp(2), dp(8), dp(2), 0);
                card.addView(rest);
            }
        }

        LinearLayout customRow = new LinearLayout(this);
        customRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams customParams = new LinearLayout.LayoutParams(-1, -2);
        customParams.topMargin = dp(12);
        customRow.setLayoutParams(customParams);

        customInput = FormKit.input(this, InputType.TYPE_CLASS_TEXT);
        customInput.setSingleLine(true);
        customInput.setHint("或者，自己写一件");
        customInput.setText(customDraft);
        customRow.addView(customInput, new LinearLayout.LayoutParams(0, dp(48), 1f));

        TextView start = pill("开始", UiPalette.ACCENT, Color.WHITE);
        start.setOnClickListener(v -> startCustom());
        LinearLayout.LayoutParams startParams = new LinearLayout.LayoutParams(dp(70), dp(48));
        startParams.leftMargin = dp(8);
        customRow.addView(start, startParams);
        card.addView(customRow);
        return card;
    }

    /** 收起后的选择器：只留一条，点一下再展开。 */
    private View buildCollapsedPicker() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(FormKit.round(this, Color.WHITE, 18));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setElevation(dp(2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(14);
        card.setLayoutParams(params);

        card.addView(text("＋ 添加任务到槽位", 14, UiPalette.ACCENT, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(text("展开", 12, UiPalette.MUTED, true));
        card.setOnClickListener(v -> {
            pickerOpen = true;
            render();
            FormKit.focus(customInput);
        });
        return card;
    }

    private View buildPickerRow(final ReminderSettings.Rule task) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(46));
        row.setPadding(dp(2), dp(10), dp(2), dp(10));

        row.addView(dotView(UiPalette.SOFT), new LinearLayout.LayoutParams(dp(6), dp(6)));

        TextView name = text(task.title.isEmpty() ? "未命名任务" : task.title, 15,
                UiPalette.INK, false);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.leftMargin = dp(10);
        row.addView(name, nameParams);

        TextView act = text("开始", 12, UiPalette.ACCENT, true);
        act.setPadding(dp(8), dp(4), dp(2), dp(4));
        row.addView(act);

        row.setOnClickListener(v -> showSlotPickerDialog(task.title, task.id));
        return row;
    }

    /** 显示槽位选择对话框：让用户选择将任务添加到主线/支线 1/支线 2 */
    private void showSlotPickerDialog(final String title, final int ruleId) {
        final String[] slots = {"主线任务", "支线任务 1", "支线任务 2"};
        FormKit.options(this, "添加到哪个槽位？", slots, -1, which -> {
            int targetSec = 25 * 60; // 默认 25 分钟
            if (which == 0) {
                FocusStore.setMain(this, title, ruleId, targetSec);
            } else if (which == 1) {
                FocusStore.setSub1(this, title, ruleId, targetSec);
            } else {
                FocusStore.setSub2(this, title, ruleId, targetSec);
            }
            pickerOpen = false;
            doneBanner = "";
            render();
        });
    }

    private View pickerSectionLabel(String name) {
        TextView label = text(name, 11, UiPalette.MUTED, true);
        label.setPadding(dp(2), dp(10), dp(2), dp(4));
        return label;
    }

    /** 微习惯那一行：点一下就当成现在这件事。 */
    private View buildHabitPickerRow(final Habits.Habit habit, long dayStart) {
        final boolean done = Habits.isCompletedToday(this, habit.id, dayStart);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(46));
        row.setPadding(dp(2), dp(10), dp(2), dp(10));

        row.addView(dotView(done ? UiPalette.ACCENT : UiPalette.SOFT),
                new LinearLayout.LayoutParams(dp(6), dp(6)));

        TextView name = text(habit.title, 15, done ? UiPalette.MUTED : UiPalette.INK, false);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.leftMargin = dp(10);
        row.addView(name, nameParams);

        TextView act = text(done ? "已打卡" : "开始", 12,
                done ? UiPalette.MUTED : UiPalette.ACCENT, true);
        act.setPadding(dp(8), dp(4), dp(2), dp(4));
        row.addView(act);

        row.setOnClickListener(v -> {
            showSlotPickerDialog(habit.title, Habits.parentId(habit.id));
        });
        return row;
    }

    private void startCustom() {
        String title = customInput == null ? "" : customInput.getText().toString().trim();
        if (title.isEmpty()) {
            Toast.makeText(this, "先写一件要做的事", Toast.LENGTH_SHORT).show();
            return;
        }
        ReminderSettings.Rule rule = FocusStore.createTaskRule(this, title);
        customDraft = "";
        if (customInput != null) customInput.setText("");
        showSlotPickerDialog(title, rule != null ? rule.id : -1);
    }

    // ------------------------------------------------------------ 刚想到的

    private View buildIdeaSection() {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sectionParams = new LinearLayout.LayoutParams(-1, -2);
        sectionParams.topMargin = dp(2);
        section.setLayoutParams(sectionParams);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text("宝箱", 14, UiPalette.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1f));

        final List<FocusStore.Idea> ideas = FocusStore.ideas(this);
        if (!ideas.isEmpty()) {
            TextView count = text(String.valueOf(ideas.size()), 11, UiPalette.ACCENT, true);
            count.setGravity(Gravity.CENTER);
            count.setBackground(FormKit.round(this, UiPalette.PALE, 9));
            LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(dp(20), dp(20));
            countParams.leftMargin = dp(8);
            head.addView(count, countParams);
        }

        TextView toggle = text(boardOpen ? "⌃" : "⌄", 13, UiPalette.MUTED, true);
        toggle.setPadding(dp(8), dp(2), dp(2), dp(2));
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(-2, -2);
        toggleParams.leftMargin = dp(4);
        head.addView(toggle, toggleParams);
        head.setOnClickListener(v -> {
            boardOpen = !boardOpen;
            render();
        });
        section.addView(head);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        ideaInput = FormKit.input(this, InputType.TYPE_CLASS_TEXT);
        ideaInput.setSingleLine(true);
        ideaInput.setHint("突然想做的事…");
        ideaInput.setText(ideaDraft);
        inputRow.addView(ideaInput, new LinearLayout.LayoutParams(0, dp(48), 1f));

        TextView add = pill("记下", UiPalette.ACCENT, Color.WHITE);
        add.setOnClickListener(v -> addIdea());
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(dp(70), dp(48));
        addParams.leftMargin = dp(8);
        inputRow.addView(add, addParams);
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, -2);
        inputParams.topMargin = dp(10);
        section.addView(inputRow, inputParams);

        if (!ideas.isEmpty() && boardOpen) {
            section.addView(buildIdeaCard(ideas));
        }
        return section;
    }

    /** 想法清单和任务页一样：一张白卡装住，行间细线分隔。 */
    private View buildIdeaCard(List<FocusStore.Idea> ideas) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(UiPalette.SURFACE);
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setElevation(dp(2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(10);
        card.setLayoutParams(params);

        for (int i = 0; i < ideas.size(); i++) {
            if (i > 0) card.addView(rowDivider());
            card.addView(buildIdeaRow(ideas.get(i)));
        }
        return card;
    }

    private View buildIdeaRow(final FocusStore.Idea idea) {
        final int ruleId = idea.ruleId >= 0 ? idea.ruleId : FocusStore.ensureIdeaRule(this, idea);
        final long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        final List<ReminderSettings.Rule> subs = ruleId >= 0
                ? Subtasks.of(this, ruleId) : new ArrayList<ReminderSettings.Rule>();
        final String title = ideaTitle(idea);
        final boolean done = FocusStore.isIdeaDone(this, idea, title, dayStart);

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(54));
        row.setPadding(dp(14), dp(11), dp(10), dp(11));

        // 圆形勾选框，和任务页主任务完全一致
        GradientDrawable boxShape = new GradientDrawable();
        boxShape.setShape(GradientDrawable.OVAL);
        boxShape.setColor(done ? UiPalette.ACCENT : Color.TRANSPARENT);
        if (!done) boxShape.setStroke(dp(2), UiPalette.DISABLED);
        TextView box = text(done ? "✓" : "", 12, done ? Color.WHITE : UiPalette.DISABLED, true);
        box.setGravity(Gravity.CENTER);
        box.setBackground(boxShape);
        box.setContentDescription(done ? "取消完成" : "标记完成");
        row.addView(box, new LinearLayout.LayoutParams(dp(24), dp(24)));
        box.setOnClickListener(v -> toggleIdeaDone(idea, ruleId, done, dayStart));

        TextView name = text(title, 15, done ? UiPalette.MUTED : UiPalette.INK, false);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        if (done) {
            name.setPaintFlags(name.getPaintFlags()
                    | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        }
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.leftMargin = dp(12);
        row.addView(name, nameParams);

        if (!subs.isEmpty()) {
            TextView steps = text(subs.size() + " 步", 11, UiPalette.MUTED, false);
            LinearLayout.LayoutParams stepsParams = new LinearLayout.LayoutParams(-2, -2);
            stepsParams.leftMargin = dp(8);
            row.addView(steps, stepsParams);
        }

        if (!done) {
            TextView take = text("设为现在", 12, UiPalette.ACCENT, true);
            take.setPadding(dp(10), dp(6), dp(4), dp(6));
            LinearLayout.LayoutParams takeParams = new LinearLayout.LayoutParams(-2, -2);
            takeParams.leftMargin = dp(6);
            row.addView(take, takeParams);
            take.setOnClickListener(v -> confirmTakeIdea(idea));
        }

        TextView chevron = text("›", 17, UiPalette.DISABLED, true);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(-2, -2);
        chevronParams.leftMargin = dp(4);
        row.addView(chevron, chevronParams);

        row.setOnClickListener(v -> openIdeaDetail(ruleId, title));
        row.setOnLongClickListener(v -> {
            showIdeaMenu(idea);
            return true;
        });
        wrapper.addView(row);

        if (!subs.isEmpty()) {
            wrapper.addView(buildStepsStrip(ruleId, subs, dayStart, 38));
        }
        return wrapper;
    }

    /** 步骤条：和任务页一样，15dp 方框 + 文字 + →，横向滑动，点一下勾。 */
    private View buildStepsStrip(final int ruleId, List<ReminderSettings.Rule> subs,
                                 long dayStart, int leftMarginDp) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(false);
        scroll.setPadding(dp(10), dp(2), dp(6), dp(3));
        scroll.setMinimumHeight(dp(36));

        LinearLayout flow = new LinearLayout(this);
        flow.setOrientation(LinearLayout.HORIZONTAL);
        flow.setGravity(Gravity.CENTER_VERTICAL);

        for (int i = 0; i < subs.size(); i++) {
            final ReminderSettings.Rule sub = subs.get(i);
            final boolean subDone = Subtasks.doneToday(this, ruleId, sub.title, dayStart);

            LinearLayout subBox = new LinearLayout(this);
            subBox.setOrientation(LinearLayout.HORIZONTAL);
            subBox.setGravity(Gravity.CENTER_VERTICAL);
            subBox.setMinimumHeight(dp(32));
            subBox.setPadding(dp(2), dp(2), dp(6), dp(2));

            GradientDrawable cbShape = new GradientDrawable();
            cbShape.setCornerRadius(dp(3));
            cbShape.setColor(subDone ? UiPalette.ACCENT : Color.TRANSPARENT);
            cbShape.setStroke(dp(1), subDone ? Color.TRANSPARENT : UiPalette.DISABLED);
            TextView cb = text(subDone ? "✓" : "", 9, subDone ? Color.WHITE : UiPalette.DISABLED, true);
            cb.setGravity(Gravity.CENTER);
            cb.setBackground(cbShape);
            subBox.addView(cb, new LinearLayout.LayoutParams(dp(15), dp(15)));

            TextView subTitle = text(sub.title, 13, subDone ? UiPalette.MUTED : UiPalette.INK, false);
            if (subDone) {
                subTitle.setPaintFlags(subTitle.getPaintFlags()
                        | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            }
            LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-2, -2);
            subParams.leftMargin = dp(7);
            subBox.addView(subTitle, subParams);

            subBox.setOnClickListener(v -> {
                boolean now = Subtasks.doneToday(this, ruleId, sub.title, dayStart);
                Subtasks.toggle(this, ruleId, sub.title, now, dayStart);
                render();
            });
            subBox.setOnLongClickListener(v -> {
                showStepMenu(sub);
                return true;
            });
            flow.addView(subBox, new LinearLayout.LayoutParams(-2, -2));

            if (i < subs.size() - 1) {
                TextView arrow = text("→", 11, UiPalette.DISABLED, false);
                LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(-2, -2);
                arrowParams.leftMargin = dp(7);
                arrowParams.rightMargin = dp(7);
                flow.addView(arrow, arrowParams);
            }
        }
        scroll.addView(flow, new HorizontalScrollView.LayoutParams(-2, -2));

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable band = new GradientDrawable();
        band.setCornerRadius(dp(12));
        band.setColor(UiPalette.blend(UiPalette.SURFACE, UiPalette.ACCENT, 0.07f));
        wrap.setBackground(band);
        LinearLayout.LayoutParams wrapParams = new LinearLayout.LayoutParams(-1, -2);
        wrapParams.leftMargin = dp(leftMarginDp);
        wrapParams.rightMargin = dp(2);
        wrapParams.topMargin = dp(4);
        wrapParams.bottomMargin = dp(6);
        wrap.setLayoutParams(wrapParams);
        wrap.addView(scroll, new LinearLayout.LayoutParams(0, -2, 1f));
        return wrap;
    }

    /** 勾「刚想到的」条目：跟任务页勾任务同一套记录，勾完顺手把步骤也带上。 */
    private void toggleIdeaDone(final FocusStore.Idea idea, int ruleId, boolean done, long dayStart) {
        String title = ideaTitle(idea);
        FocusStore.setIdeaDone(this, idea, !done);
        if (done) {
            ReminderRecord.deleteCompletion(this, ReminderSettings.MODULE_TASK, title, dayStart);
            if (ruleId >= 0) ReminderSettings.unmarkCompleted(this, ruleId);
        } else {
            if (ruleId >= 0) {
                for (ReminderSettings.Rule sub : Subtasks.of(this, ruleId)) {
                    if (!Subtasks.doneToday(this, ruleId, sub.title, dayStart)) {
                        Subtasks.toggleQuiet(this, ruleId, sub.title, false, dayStart);
                    }
                }
            }
            long now = System.currentTimeMillis();
            ReminderRecord.finish(this, UUID.randomUUID().toString(), title,
                    ReminderRecord.KIND_DONE, now, now, "刚想到的勾选", ReminderSettings.MODULE_TASK);
            if (ruleId >= 0) {
                ReminderSettings.Rule rule = ReminderSettings.ruleById(this, ruleId);
                ReminderSettings.markCompleted(this, ruleId,
                        rule != null ? Math.max(1, rule.dailyTarget) : 1);
            }
        }
        render();
    }

    private String ideaTitle(FocusStore.Idea idea) {
        if (idea.ruleId >= 0) {
            ReminderSettings.Rule rule = ReminderSettings.ruleById(this, idea.ruleId);
            if (rule != null && !rule.title.isEmpty()) return rule.title;
        }
        return idea.title;
    }

    private void openIdeaDetail(int ruleId, String title) {
        if (ruleId < 0) {
            Toast.makeText(this, "这条还没建好，稍后再试", Toast.LENGTH_SHORT).show();
            return;
        }
        startActivity(new Intent(this, SubtaskActivity.class)
                .putExtra(SubtaskActivity.EXTRA_PARENT_ID, ruleId)
                .putExtra(SubtaskActivity.EXTRA_PARENT_TITLE, title));
    }

    /** 将想法设为任务：直接弹出槽位选择 */
    private void confirmTakeIdea(final FocusStore.Idea idea) {
        takeIdea(idea);
    }

    private void addIdea() {
        String title = ideaInput == null ? "" : ideaInput.getText().toString().trim();
        if (title.isEmpty()) {
            Toast.makeText(this, "写一句想做的事", Toast.LENGTH_SHORT).show();
            return;
        }
        ReminderSettings.Rule rule = FocusStore.createTaskRule(this, title);
        FocusStore.addIdea(this, title, rule != null ? rule.id : -1);
        ideaDraft = "";
        // 输入框本身也要清空，否则 render 时 captureDrafts 会把旧文字抓回来
        if (ideaInput != null) ideaInput.setText("");
        render();
    }

    /** 想法升为任务：让用户选择放到哪个槽位 */
    private void takeIdea(final FocusStore.Idea idea) {
        final int ruleId = idea.ruleId >= 0 ? idea.ruleId : FocusStore.ensureIdeaRule(this, idea);
        final String title = ideaTitle(idea);

        final String[] slots = {"主线任务", "支线任务 1", "支线任务 2"};
        FormKit.options(this, "放到哪个槽位？", slots, -1, which -> {
            int targetSec = 25 * 60;
            if (which == 0) {
                FocusStore.setMain(this, title, ruleId, targetSec);
            } else if (which == 1) {
                FocusStore.setSub1(this, title, ruleId, targetSec);
            } else {
                FocusStore.setSub2(this, title, ruleId, targetSec);
            }
            FocusStore.removeIdea(this, idea.id);
            doneBanner = "";
            pickerOpen = false;
            render();
            Toast.makeText(this, "已添加：「" + title + "」", Toast.LENGTH_SHORT).show();
        });
    }

    /** 长按条目：改名字 / 删掉。 */
    private void showIdeaMenu(final FocusStore.Idea idea) {
        FormKit.options(this, ideaTitle(idea), new String[]{"改名字", "删掉"}, 1, which -> {
            if (which == 0) renameIdea(idea);
            else confirmDeleteIdea(idea);
        });
    }

    private void renameIdea(final FocusStore.Idea idea) {
        final int ruleId = idea.ruleId >= 0 ? idea.ruleId : FocusStore.ensureIdeaRule(this, idea);
        final ReminderSettings.Rule rule = ruleId >= 0
                ? ReminderSettings.ruleById(this, ruleId) : null;

        final EditText input = FormKit.textInput(this, "名字",
                rule != null ? rule.title : idea.title);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(10), dp(18), dp(0));
        form.addView(input, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("改名字")
                .setView(form)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String title = input.getText().toString().trim();
                    if (title.isEmpty()) {
                        Toast.makeText(this, "名字不能是空的", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (rule != null) ReminderSettings.upsertRule(this, rule.withTitle(title));
                    FocusStore.renameIdea(this, idea.id, title);
                    dialog.dismiss();
                    render();
                }));
        FormKit.showStyled(this, dialog);
    }

    private void confirmDeleteIdea(final FocusStore.Idea idea) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("删掉这条？")
                .setMessage(idea.title)
                .setNegativeButton("留着", null)
                .setPositiveButton("删掉", (d, w) -> {
                    FocusStore.deleteIdea(this, idea.id);
                    render();
                })
                .create();
        FormKit.showStyled(this, dialog);
    }

    private static final String PAGE_PREFIX_LANE = "lane:";
    private static final String PAGE_PREFIX_GOAL = "goal:";

    private static final class LifePage {
        final String key;
        final int lane;
        final LifeStore.Goal goal;

        LifePage(String key, int lane, LifeStore.Goal goal) {
            this.key = key;
            this.lane = lane;
            this.goal = goal;
        }
    }

    private static String lanePageKey(int lane) {
        return PAGE_PREFIX_LANE + (lane == LifeStore.SIDE ? LifeStore.SIDE : LifeStore.MAIN);
    }

    private static String goalPageKey(String id) {
        return PAGE_PREFIX_GOAL + id;
    }

    private void handleLifeBack() {
        if (lifeOverview) {
            lifeOverview = false;
            render();
            return;
        }
        if (lifePageKey.startsWith(PAGE_PREFIX_GOAL)) {
            LifeStore.Goal goal = LifeStore.byId(this, lifePageKey.substring(PAGE_PREFIX_GOAL.length()));
            if (goal != null) {
                openLifeParentPage(goal);
                return;
            }
        }
        finish();
    }

    private View buildLifeBoard() {
        List<LifePage> pages = buildLifePages();
        LifePage current = resolveLifePage(pages);
        if (lifeOverview) {
            lifeSnapEnabled = false;
            lifeRowsView = null;
            lifeMainPageView = null;
            lifeSidePageView = null;
            return buildLifeOverview(pages);
        }
        lifeSnapEnabled = true;
        return buildLifeLanes(pages, current);
    }

    private View buildLifeLanes(List<LifePage> pages, LifePage current) {
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        final int pageWidth = getResources().getDisplayMetrics().widthPixels - dp(32);
        lifePageMinHeight = Math.max(dp(460),
                getResources().getDisplayMetrics().heightPixels - dp(170));
        for (int lane : new int[]{LifeStore.MAIN, LifeStore.SIDE}) {
            List<LifePage> lanePages = new ArrayList<>();
            for (LifePage page : pages) {
                if (page.lane == lane) lanePages.add(page);
            }
            if (lanePages.isEmpty()) continue;
            int initialIndex = 0;
            if (current != null && current.lane == lane) {
                for (int i = 0; i < lanePages.size(); i++) {
                    if (lanePages.get(i).key.equals(current.key)) {
                        initialIndex = i;
                        break;
                    }
                }
            }
            View row = buildLifeLanePager(lanePages, pageWidth, initialIndex);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            if (lane == LifeStore.SIDE) rowParams.topMargin = dp(18);
            rows.addView(row, rowParams);
            if (lane == LifeStore.MAIN) lifeMainPageView = row;
            else lifeSidePageView = row;
        }
        lifeRowsView = rows;
        final int targetPage = lifeVerticalPage;
        if (lifeScroll != null) {
            lifeScroll.post(() -> scrollLifeToVerticalPage(targetPage));
        }
        return rows;
    }

    private int lifeSectionTop(View section) {
        if (section == null || lifeRowsView == null) return -1;
        return lifeRowsView.getTop() + section.getTop();
    }

    private void scrollLifeToVerticalPage(int page) {
        if (!lifeSnapEnabled || lifeScroll == null || lifeMainPageView == null) return;
        View section = page == 1 && lifeSidePageView != null ? lifeSidePageView : lifeMainPageView;
        int top = lifeSectionTop(section);
        if (top < 0) return;
        int maxY = 0;
        View child = lifeScroll.getChildAt(0);
        if (child != null && lifeScroll.getHeight() > 0) {
            maxY = Math.max(0, child.getHeight() - lifeScroll.getHeight());
        }
        lifeScroll.scrollTo(0, Math.max(0, Math.min(top, maxY)));
    }

    private void settleLifeVerticalScroll() {
        if (!lifeSnapEnabled || lifeVerticalTouching || lifeScroll == null
                || lifeMainPageView == null || lifeSidePageView == null) return;
        int mainTop = lifeSectionTop(lifeMainPageView);
        int sideTop = lifeSectionTop(lifeSidePageView);
        if (mainTop < 0 || sideTop < 0) return;
        int maxY = 0;
        View child = lifeScroll.getChildAt(0);
        if (child != null && lifeScroll.getHeight() > 0) {
            maxY = Math.max(0, child.getHeight() - lifeScroll.getHeight());
        }
        int sideTarget = Math.min(sideTop, maxY);
        int mid = (mainTop + sideTarget) / 2;
        int y = lifeScroll.getScrollY();
        int target;
        if (y >= mid) {
            target = sideTarget;
            lifeVerticalPage = 1;
        } else {
            target = mainTop;
            lifeVerticalPage = 0;
        }
        if (Math.abs(y - target) > dp(2)) lifeScroll.smoothScrollTo(0, target);
    }

    private View buildLifeLanePager(final List<LifePage> lanePages, int pageWidth, int initialIndex) {
        final LifePager pager = new LifePager(this);
        final LinearLayout pagesView = new LinearLayout(this);
        pagesView.setOrientation(LinearLayout.HORIZONTAL);
        pagesView.setGravity(Gravity.TOP);
        for (int i = 0; i < lanePages.size(); i++) {
            LifePage page = lanePages.get(i);
            View view = page.goal == null
                    ? buildLifeRootPage(page.lane, pageWidth, lifePagerHint(lanePages, i), false, i + 1, lanePages.size())
                    : buildLifeGoalPage(page.goal, pageWidth, false, i + 1, lanePages.size());
            pagesView.addView(view);
        }
        pager.addView(pagesView, new HorizontalScrollView.LayoutParams(-2, -2));
        pager.configure(pageWidth, lanePages.size(), initialIndex, index -> rememberLifePage(lanePages.get(index)));
        return pager;
    }

    private List<LifePage> buildLifePages() {
        List<LifeStore.Goal> goals = LifeStore.load(this);
        List<LifePage> pages = new ArrayList<>();
        for (int lane : new int[]{LifeStore.MAIN, LifeStore.SIDE}) {
            pages.add(new LifePage(lanePageKey(lane), lane, null));
            for (LifeStore.Goal goal : childrenOf(goals, "", lane)) {
                pages.add(new LifePage(goalPageKey(goal.id), goal.lane, goal));
            }
        }
        return pages;
    }

    private List<LifeStore.Goal> childrenOf(List<LifeStore.Goal> goals, String parentId, int lane) {
        List<LifeStore.Goal> result = new ArrayList<>();
        for (LifeStore.Goal goal : goals) {
            if (goal.lane == lane && goal.parentId.equals(parentId)) result.add(goal);
        }
        result.sort((a, b) -> Integer.compare(a.order, b.order));
        return result;
    }

    private LifePage resolveLifePage(List<LifePage> pages) {
        for (LifePage page : pages) if (page.key.equals(lifePageKey)) return page;
        // 次级子目标现在不单独占页，旧版本停在这里时回到它的顶层卡片。
        if (lifePageKey.startsWith(PAGE_PREFIX_GOAL)) {
            LifeStore.Goal goal = LifeStore.byId(this, lifePageKey.substring(PAGE_PREFIX_GOAL.length()));
            int guard = 0;
            while (goal != null && !goal.parentId.isEmpty() && guard++ < 128) {
                goal = LifeStore.byId(this, goal.parentId);
            }
            if (goal != null) {
                for (LifePage page : pages) {
                    if (page.key.equals(goalPageKey(goal.id))) return rememberLifePage(page);
                }
            }
        }
        LifePage fallback = null;
        for (LifePage page : pages) {
            if (page.key.equals(lanePageKey(LifeStore.lastLane(this)))) {
                fallback = page;
                break;
            }
        }
        if (fallback == null && !pages.isEmpty()) fallback = pages.get(0);
        return rememberLifePage(fallback);
    }

    private LifePage rememberLifePage(LifePage page) {
        if (page == null) return null;
        lifePageKey = page.key;
        LifeStore.setPageKey(this, page.key);
        LifeStore.setLastLane(this, page.lane);
        return page;
    }

    private void openLifeGoalPage(final LifeStore.Goal goal) {
        openLifePageKey(goalPageKey(goal.id));
    }

    private void openLifeParentPage(final LifeStore.Goal goal) {
        if (goal.parentId == null || goal.parentId.isEmpty()) openLifePageKey(lanePageKey(goal.lane));
        else openLifePageKey(goalPageKey(goal.parentId));
    }

    private void openLifePageKey(final String key) {
        lifePageKey = key;
        lifeOverview = false;
        LifeStore.setPageKey(this, key);
        if (key.startsWith(PAGE_PREFIX_GOAL)) {
            LifeStore.Goal goal = LifeStore.byId(this, key.substring(PAGE_PREFIX_GOAL.length()));
            if (goal != null) LifeStore.setLastLane(this, goal.lane);
        } else if (key.startsWith(PAGE_PREFIX_LANE)) {
            try {
                LifeStore.setLastLane(this, Integer.parseInt(key.substring(PAGE_PREFIX_LANE.length())));
            } catch (NumberFormatException ignored) { }
        }
        render();
    }



    private String lifePagerHint(List<LifePage> pages, int index) {
        if (index + 1 < pages.size()) return "向右滑：「" + lifePageTitle(pages.get(index + 1)) + "」 →";
        if (index > 0) return "← 向左滑：「" + lifePageTitle(pages.get(index - 1)) + "」";
        return "";
    }

    private String lifePageTitle(LifePage page) {
        if (page.goal != null) return page.goal.title;
        return page.lane == LifeStore.MAIN ? "主线" : "支线";
    }

    private View buildLifeOverview(List<LifePage> pages) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView total = text("全部卡片 · " + pages.size() + " 张", 14, UiPalette.MUTED, true);
        total.setPadding(dp(4), dp(4), 0, dp(10));
        box.addView(total);
        for (int i = 0; i < pages.size(); i++) {
            LifePage page = pages.get(i);
            View view = page.goal == null
                    ? buildLifeRootPage(page.lane, -1, "", true, i + 1, pages.size())
                    : buildLifeGoalPage(page.goal, -1, true, i + 1, pages.size());
            box.addView(view);
        }
        return box;
    }

    private void addLifeOpenRow(LinearLayout card, final String key) {
        TextView open = text("打开这张卡片 ›", 14, UiPalette.ACCENT, true);
        open.setGravity(Gravity.CENTER);
        open.setPadding(0, dp(13), 0, dp(13));
        open.setBackground(FormKit.round(this, UiPalette.PALE, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        card.addView(open, params);
        open.setOnClickListener(v -> openLifePageKey(key));
    }

    private View buildLifeRootPage(int lane, int pageWidth, String hint, boolean overview,
                                   int pageNumber, int pageCount) {
        String label = lane == LifeStore.MAIN ? "主线" : "支线";
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(6), 0, dp(6), overview ? dp(12) : 0);
        page.setLayoutParams(new LinearLayout.LayoutParams(pageWidth > 0 ? pageWidth : -1, -2));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setMinimumHeight(overview ? 0 : lifePageMinHeight);
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        card.setBackground(FormKit.round(this, Color.WHITE, 20));
        card.setElevation(dp(2));
        page.addView(card, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(label, 24, lane == LifeStore.MAIN ? UiPalette.ACCENT : UiPalette.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(text("全部 · " + pageNumber + " / " + pageCount, 13, UiPalette.MUTED, true));
        TextView more = text("···", 19, UiPalette.MUTED, true);
        more.setPadding(dp(10), dp(2), 0, dp(2));
        more.setContentDescription(lane == LifeStore.MAIN ? "创建主线" : "创建支线");
        more.setOnClickListener(v -> FormKit.options(this, label,
                new String[]{lane == LifeStore.MAIN ? "创建主线" : "创建支线"}, -1,
                which -> addLifeGoal(lane, "")));
        head.addView(more);
        card.addView(head);

        if (hint != null && !hint.isEmpty()) {
            TextView hintView = text(hint, 12, UiPalette.MUTED, false);
            hintView.setPadding(0, dp(6), 0, dp(16));
            card.addView(hintView);
        }

        List<LifeStore.Goal> laneGoals = new ArrayList<>();
        for (LifeStore.Goal goal : LifeStore.children(this, "")) {
            if (goal.lane == lane) laneGoals.add(goal);
        }
        if (laneGoals.isEmpty()) {
            TextView empty = text("还没有" + label + "\n点右上角 ··· 创建", 15, UiPalette.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setLineSpacing(dp(4), 1f);
            empty.setPadding(0, dp(100), 0, dp(100));
            card.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        } else {
            for (LifeStore.Goal goal : laneGoals) card.addView(buildLifeGoalCard(goal, 0, false));
        }
        if (overview) addLifeOpenRow(card, lanePageKey(lane));

        card.setOnDragListener((view, event) -> {
            if (event.getAction() == DragEvent.ACTION_DROP && event.getLocalState() instanceof String) {
                moveGoalToLane((String) event.getLocalState(), lane);
                render();
            }
            return true;
        });
        return page;
    }

    private View buildLifeGoalCard(final LifeStore.Goal goal) {
        return buildLifeGoalCard(goal, 0, false);
    }

    /** 备注用小字挂在标题右边；没备注时用占位把后面的按钮挤到右侧。 */
    private void addLifeNoteBeside(LinearLayout row, TextView title, String note, int noteSize) {
        row.addView(title, new LinearLayout.LayoutParams(-2, -2));
        if (note != null && !note.isEmpty()) {
            TextView noteView = text(note, noteSize, UiPalette.MUTED, false);
            noteView.setMaxLines(1);
            noteView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(0, -2, 1f);
            noteParams.leftMargin = dp(8);
            row.addView(noteView, noteParams);
        } else {
            row.addView(new View(this), new LinearLayout.LayoutParams(0, -2, 1f));
        }
    }

    /**
     * @param depth 层级缩进；顶层子目标为 1
     * @param expandChildren 是否把下级子目标直接展开在当前卡片里（二级三级不再单独成卡片）
     */
    private View buildLifeGoalCard(final LifeStore.Goal goal, final int depth,
                                   final boolean expandChildren) {
        final List<LifeStore.Goal> children = LifeStore.children(this, goal.id);
        final List<LifeStore.TaskLink> links = LifeStore.tasksForGoal(this, goal.id);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(12), dp(12));
        card.setBackground(FormKit.round(this, UiPalette.PALE, 14));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = dp(12);
        if (depth > 0) cardParams.leftMargin = dp(10);
        card.setLayoutParams(cardParams);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(goal.title, depth > 0 ? 15 : 17, UiPalette.INK, true);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        addLifeNoteBeside(titleRow, title, goal.note, 11);
        head.addView(titleRow, new LinearLayout.LayoutParams(0, -2, 1f));
        if (!expandChildren) {
            View.OnClickListener enter = v -> openLifeGoalPage(goal);
            head.setOnClickListener(enter);
            title.setOnClickListener(enter);
        }
        if (!children.isEmpty()) {
            TextView badge = text(children.size() + (goal.lane == LifeStore.MAIN ? " 条子主线" : " 条子支线"),
                    11, UiPalette.MUTED, false);
            badge.setPadding(dp(7), dp(3), dp(7), dp(3));
            badge.setBackground(FormKit.round(this, Color.WHITE, 8));
            head.addView(badge);
            if (!expandChildren) {
                TextView arrow = text("›", 22, UiPalette.MUTED, true);
                arrow.setPadding(dp(8), 0, dp(2), 0);
                head.addView(arrow);
                View.OnClickListener enter = v -> openLifeGoalPage(goal);
                badge.setOnClickListener(enter);
                arrow.setOnClickListener(enter);
            }
        }
        TextView more = text("···", 19, UiPalette.MUTED, true);
        more.setPadding(dp(10), dp(2), 0, dp(2));
        more.setOnClickListener(v -> showLifeMenu(goal));
        head.addView(more);
        card.addView(head);
        head.setOnLongClickListener(v -> startLifeDrag(head, goal));

        if (expandChildren && !children.isEmpty()) {
            for (LifeStore.Goal child : children) {
                card.addView(buildLifeGoalCard(child, depth + 1, true));
            }
        }

        if (!links.isEmpty() && !lifeCollapsed) {
            final boolean taskCollapsed = lifeTaskCollapsed.contains(goal.id);
            TextView toggle = text("关联任务 " + links.size() + (taskCollapsed ? "  ▸" : "  ▾"),
                    12, UiPalette.MUTED, true);
            toggle.setPadding(dp(2), dp(12), 0, dp(6));
            toggle.setOnClickListener(v -> {
                if (lifeTaskCollapsed.contains(goal.id)) lifeTaskCollapsed.remove(goal.id);
                else lifeTaskCollapsed.add(goal.id);
                render();
            });
            card.addView(toggle);
            if (!taskCollapsed) {
                for (LifeStore.TaskLink link : links) {
                    ReminderSettings.Rule task = ReminderSettings.ruleById(this, link.taskId);
                    if (task != null) card.addView(buildLifeTaskRow(task, link.dayStart));
                }
            }
        }

        card.setOnDragListener((view, event) -> {
            if (event.getAction() == DragEvent.ACTION_DROP && event.getLocalState() instanceof String) {
                reorderGoal((String) event.getLocalState(), goal.id);
                render();
            }
            return true;
        });
        return card;
    }

    private View buildLifeGoalPage(final LifeStore.Goal current, int pageWidth, boolean overview,
                                   int pageNumber, int pageCount) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(6), 0, dp(6), overview ? dp(12) : 0);
        page.setLayoutParams(new LinearLayout.LayoutParams(pageWidth > 0 ? pageWidth : -1, -2));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setMinimumHeight(overview ? 0 : lifePageMinHeight);
        card.setPadding(dp(20), dp(16), dp(20), dp(18));
        card.setBackground(FormKit.round(this, Color.WHITE, 20));
        card.setElevation(dp(2));
        page.addView(card, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text(overview ? "打开这张卡片 ›" : "‹ 返回上级", 14, UiPalette.MUTED, true);
        back.setPadding(dp(2), dp(6), dp(10), dp(6));
        back.setOnClickListener(v -> {
            if (overview) openLifePageKey(goalPageKey(current.id));
            else openLifeParentPage(current);
        });
        top.addView(back, new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(text(pageNumber + " / " + pageCount, 13, UiPalette.MUTED, true));
        TextView more = text("···", 19, UiPalette.MUTED, true);
        more.setPadding(dp(10), dp(2), 0, dp(2));
        more.setOnClickListener(v -> showLifeMenu(current));
        top.addView(more);
        card.addView(top);

        String eyebrowText = current.parentId.isEmpty()
                ? (current.lane == LifeStore.MAIN ? "主线" : "支线")
                : (current.lane == LifeStore.MAIN ? "子主线" : "子支线");
        TextView eyebrow = text(eyebrowText, 12, UiPalette.ACCENT, true);
        eyebrow.setPadding(0, dp(10), 0, 0);
        card.addView(eyebrow);
        TextView heading = text(current.title, 24, UiPalette.INK, true);
        LinearLayout headingRow = new LinearLayout(this);
        headingRow.setOrientation(LinearLayout.HORIZONTAL);
        headingRow.setGravity(Gravity.CENTER_VERTICAL);
        addLifeNoteBeside(headingRow, heading, current.note, 12);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.topMargin = dp(4);
        card.addView(headingRow, headingParams);
        TextView crumb = text(lifeBreadcrumb(current), 12, UiPalette.MUTED, false);
        LinearLayout.LayoutParams crumbParams = new LinearLayout.LayoutParams(-1, -2);
        crumbParams.topMargin = dp(6);
        card.addView(crumb, crumbParams);

        if (lifeCollapsed) {
            String childName = current.lane == LifeStore.MAIN ? "子主线" : "子支线";
            TextView collapsed = text("已收起" + childName + "和任务，点右上角展开", 14, UiPalette.MUTED, false);
            collapsed.setGravity(Gravity.CENTER);
            collapsed.setPadding(0, dp(80), 0, dp(80));
            card.addView(collapsed, new LinearLayout.LayoutParams(-1, -2));
            return page;
        }

        List<LifeStore.Goal> children = LifeStore.children(this, current.id);
        List<LifeStore.TaskLink> links = LifeStore.tasksForGoal(this, current.id);
        if (children.isEmpty() && links.isEmpty()) {
            TextView empty = text("还没有关联任务，点右上角 ··· 添加", 14, UiPalette.MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(80), 0, dp(80));
            card.addView(empty, new LinearLayout.LayoutParams(-1, -2));
            return page;
        }
        if (!children.isEmpty()) {
            TextView label = text(current.lane == LifeStore.MAIN ? "子主线" : "子支线",
                    12, UiPalette.MUTED, true);
            label.setPadding(dp(2), dp(18), 0, dp(8));
            card.addView(label);
            for (LifeStore.Goal child : children) card.addView(buildLifeGoalCard(child, 1, true));
        }
        if (!links.isEmpty()) {
            final boolean taskCollapsed = lifeTaskCollapsed.contains(current.id);
            TextView toggle = text("关联任务 " + links.size() + (taskCollapsed ? "  ▸" : "  ▾"),
                    12, UiPalette.MUTED, true);
            toggle.setPadding(dp(2), dp(18), 0, dp(8));
            toggle.setOnClickListener(v -> {
                if (lifeTaskCollapsed.contains(current.id)) lifeTaskCollapsed.remove(current.id);
                else lifeTaskCollapsed.add(current.id);
                render();
            });
            card.addView(toggle);
            if (!taskCollapsed) {
                for (LifeStore.TaskLink link : links) {
                    ReminderSettings.Rule task = ReminderSettings.ruleById(this, link.taskId);
                    if (task != null) card.addView(buildLifeTaskRow(task, link.dayStart));
                }
            }
        }
        return page;
    }

    private String lifeBreadcrumb(LifeStore.Goal current) {
        List<LifeStore.Goal> goals = LifeStore.load(this);
        List<String> names = new ArrayList<>();
        LifeStore.Goal cursor = current;
        int guard = 0;
        while (cursor != null && guard++ < 128) {
            names.add(0, cursor.title);
            if (cursor.parentId == null || cursor.parentId.isEmpty()) break;
            LifeStore.Goal parent = null;
            for (LifeStore.Goal goal : goals) {
                if (goal.id.equals(cursor.parentId)) {
                    parent = goal;
                    break;
                }
            }
            cursor = parent;
        }
        StringBuilder builder = new StringBuilder(current.lane == LifeStore.MAIN ? "主线" : "支线");
        for (String name : names) builder.append(" / ").append(name);
        return builder.toString();
    }

    private View buildLifeTaskRow(final ReminderSettings.Rule task, long dayStart) {
        boolean done = ReminderRecord.completedOn(this, ReminderSettings.MODULE_TASK, task.title, dayStart);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(9), dp(8), dp(9));
        row.setBackground(FormKit.round(this, Color.WHITE, 10));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(6);
        row.setLayoutParams(params);
        TextView check = text(done ? "✓" : "○", 20, done ? UiPalette.ACCENT : UiPalette.MUTED, true);
        check.setPadding(0, 0, dp(10), 0);
        row.addView(check);
        TextView title = text(task.title, 15, done ? UiPalette.MUTED : UiPalette.INK, done);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(text(lifeTaskDayLabel(dayStart), 12, UiPalette.MUTED, false));
        View.OnClickListener toggle = v -> toggleLifeTask(task, dayStart);
        check.setOnClickListener(toggle);
        title.setOnClickListener(toggle);
        return row;
    }

    private boolean startLifeDrag(View view, LifeStore.Goal goal) {
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            view.startDragAndDrop(ClipData.newPlainText("life-goal", goal.id), new View.DragShadowBuilder(view), goal.id, 0);
            return true;
        }
        showLifeMenu(goal);
        return true;
    }

    private void showLifeDetails(LifeStore.Goal parent) {
        showLifeMenu(parent);
    }

    private String lifeTaskDayLabel(long dayStart) {
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(dayStart);
        return String.format(Locale.CHINA, "%d月%d日", day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH));
    }

    private void toggleLifeTask(ReminderSettings.Rule task, long dayStart) {
        boolean done = ReminderRecord.completedOn(this, ReminderSettings.MODULE_TASK, task.title, dayStart);
        if (done) {
            ReminderRecord.deleteCompletion(this, ReminderSettings.MODULE_TASK, task.title, dayStart);
            if (dayStart == ReminderRecord.dayStart(System.currentTimeMillis())) {
                ReminderSettings.unmarkCompleted(this, task.id);
            }
        } else {
            // 完成记录落在任务所属日期；这样未来日期的看板勾选也会被任务页读到。
            long completedAt = dayStart + 9 * 60 * 60 * 1000L;
            ReminderRecord.finish(this, UUID.randomUUID().toString(), task.title, ReminderRecord.KIND_DONE,
                    completedAt, completedAt, "人生看板勾选", ReminderSettings.MODULE_TASK);
            if (dayStart == ReminderRecord.dayStart(System.currentTimeMillis())) {
                ReminderSettings.markCompleted(this, task.id, Math.max(1, task.dailyTarget));
            }
        }
        render();
    }

    private interface LifeTitleCallback { void onSave(String title); }

    private LinearLayout lifeDialogActions(final AlertDialog dialog, String confirmText, final Runnable onSave) {
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        TextView cancel = text("取消", 15, UiPalette.MUTED, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(13), 0, dp(13));
        cancel.setBackground(FormKit.round(this, UiPalette.PALE, 12));
        cancel.setOnClickListener(v -> dialog.dismiss());
        TextView save = text(confirmText, 15, Color.WHITE, true);
        save.setGravity(Gravity.CENTER);
        save.setPadding(0, dp(13), 0, dp(13));
        save.setBackground(FormKit.round(this, UiPalette.ACCENT, 12));
        save.setOnClickListener(v -> onSave.run());
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(0, -2, 1f);
        cancelParams.rightMargin = dp(10);
        actions.addView(cancel, cancelParams);
        actions.addView(save, new LinearLayout.LayoutParams(0, -2, 1f));
        return actions;
    }

    private LinearLayout lifeDialogShell(String eyebrow, String title, String subtitle) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(20), dp(22), dp(20));
        root.addView(text(eyebrow, 12, UiPalette.ACCENT, true));
        TextView heading = text(title, 22, UiPalette.INK, true);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.topMargin = dp(4);
        root.addView(heading, headingParams);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(subtitle, 13, UiPalette.MUTED, false);
            sub.setLineSpacing(dp(2), 1f);
            LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-1, -2);
            subParams.topMargin = dp(6);
            root.addView(sub, subParams);
        }
        return root;
    }

    private void addLifeTask(final LifeStore.Goal goal) {
        LifeStore.setLastLane(this, goal.lane);
        final Calendar day = Calendar.getInstance();
        LinearLayout root = lifeDialogShell("关联任务", "添加任务", "同步到任务页后，两边的勾选状态保持一致");
        TextView label = text("任务名称", 12, UiPalette.MUTED, true);
        label.setPadding(0, dp(18), 0, dp(6));
        root.addView(label);
        final EditText input = FormKit.textInput(this, "比如：投递三家公司", "");
        input.setTextSize(16);
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        input.setMinHeight(dp(52));
        root.addView(input, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout dateField = FormKit.timeField(this, "同步日期",
                lifeTaskDayLabel(ReminderRecord.dayStart(day.getTimeInMillis())));
        LinearLayout.LayoutParams dateParams = new LinearLayout.LayoutParams(-1, -2);
        dateParams.topMargin = dp(16);
        root.addView(dateField, dateParams);
        dateField.setOnClickListener(v -> CalendarPicker.show(this, day, picked -> {
            day.setTimeInMillis(picked.getTimeInMillis());
            FormKit.updateTimeField(dateField,
                    lifeTaskDayLabel(ReminderRecord.dayStart(day.getTimeInMillis())));
        }));

        final AlertDialog dialog = new AlertDialog.Builder(this).setView(root).create();
        LinearLayout actions = lifeDialogActions(dialog, "保存", () -> {
            String title = input.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(this, "先写个任务名", Toast.LENGTH_SHORT).show();
                return;
            }
            long dayStart = ReminderRecord.dayStart(day.getTimeInMillis());
            ArrayList<Integer> points = new ArrayList<>();
            points.add(9 * 3600);
            Calendar once = (Calendar) day.clone();
            once.set(Calendar.HOUR_OF_DAY, 9);
            once.set(Calendar.MINUTE, 0);
            once.set(Calendar.SECOND, 0);
            once.set(Calendar.MILLISECOND, 0);
            ReminderSettings.Rule task = ReminderSettings.Rule.withSpecificTimes(
                    ReminderSettings.nextRuleId(this), title, 9 * 60, 9 * 60, 24 * 3600,
                    points, 1, true, false).withModule(ReminderSettings.MODULE_TASK)
                    .withSchedule(true, points, 0, once.getTimeInMillis());
            ReminderSettings.upsertRule(this, task);
            LifeStore.addTaskLink(this, goal.id, task.id, dayStart);
            lifeTaskCollapsed.remove(goal.id);
            lifeCollapsed = false;
            dialog.dismiss();
            render();
        });
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(-1, -2);
        actionsParams.topMargin = dp(20);
        root.addView(actions, actionsParams);
        FormKit.showStyled(this, dialog);
    }

    private void showLifeTitleDialog(String eyebrow, String title, String subtitle, String hint,
                                     String initial, String confirmText, final LifeTitleCallback onSave) {
        LinearLayout root = lifeDialogShell(eyebrow, title, subtitle);
        TextView label = text("名称", 12, UiPalette.MUTED, true);
        label.setPadding(0, dp(18), 0, dp(6));
        root.addView(label);
        final EditText input = FormKit.textInput(this, hint, initial);
        input.setTextSize(16);
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        input.setMinHeight(dp(52));
        root.addView(input, new LinearLayout.LayoutParams(-1, -2));
        final AlertDialog dialog = new AlertDialog.Builder(this).setView(root).create();
        LinearLayout actions = lifeDialogActions(dialog, confirmText, () -> {
            String value = input.getText().toString().trim();
            if (value.isEmpty()) {
                Toast.makeText(this, "先写个名字", Toast.LENGTH_SHORT).show();
                return;
            }
            onSave.onSave(value);
            dialog.dismiss();
        });
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(-1, -2);
        actionsParams.topMargin = dp(20);
        root.addView(actions, actionsParams);
        FormKit.showStyled(this, dialog);
    }

    private void addLifeGoal(final int lane, final String parentId) {
        LifeStore.setLastLane(this, lane);
        boolean isChild = !parentId.isEmpty();
        String eyebrow = isChild
                ? (lane == LifeStore.MAIN ? "子主线" : "子支线")
                : (lane == LifeStore.MAIN ? "主线" : "支线");
        String action = isChild
                ? (lane == LifeStore.MAIN ? "创建子主线" : "创建子支线")
                : (lane == LifeStore.MAIN ? "创建主线" : "创建支线");
        String subtitle = isChild
                ? "继续往下拆一层，直到能直接行动"
                : (lane == LifeStore.MAIN ? "给主线定一个明确方向" : "记录想发展的另一条线");
        showLifeTitleDialog(eyebrow, action, subtitle,
                isChild ? "比如：先跑通一个小项目" : "比如：找到一份后端实习", "", "创建", title -> {
                    List<LifeStore.Goal> goals = LifeStore.load(this);
                    int max = -1;
                    for (LifeStore.Goal item : goals) {
                        if (item.lane == lane && item.parentId.equals(parentId)) max = Math.max(max, item.order);
                    }
                    goals.add(LifeStore.goal(LifeStore.newId(), parentId, title, lane, max + 1));
                    LifeStore.save(this, goals);
                    lifeCollapsed = false;
                    render();
                });
    }

    private void showLifeMenu(final LifeStore.Goal goal) {
        String childAction = goal.lane == LifeStore.MAIN ? "创建子主线" : "创建子支线";
        String[] labels = new String[]{childAction, "关联任务", "备注", "编辑", "删除", "移动位置"};
        FormKit.options(this, goal.title, labels, 4, which -> {
            if (which == 0) addLifeGoal(goal.lane, goal.id);
            else if (which == 1) addLifeTask(goal);
            else if (which == 2) editLifeNote(goal);
            else if (which == 3) editLifeGoal(goal);
            else if (which == 4) deleteLifeGoal(goal);
            else if (which == 5) moveLifeGoal(goal);
        });
    }

    /** 把某条子线移到另一条子线下面，或调整同级位置。 */
    private void moveLifeGoal(final LifeStore.Goal goal) {
        List<LifeStore.Goal> goals = LifeStore.load(this);
        final List<String> excluded = new ArrayList<>();
        collectLifeSubtree(goals, goal.id, excluded);
        final List<String> labels = new ArrayList<>();
        final List<String> parentIds = new ArrayList<>();
        final List<Integer> lanes = new ArrayList<>();
        labels.add("主线 · 顶层");
        parentIds.add("");
        lanes.add(LifeStore.MAIN);
        labels.add("支线 · 顶层");
        parentIds.add("");
        lanes.add(LifeStore.SIDE);
        for (int lane : new int[]{LifeStore.MAIN, LifeStore.SIDE}) {
            for (LifeStore.Goal item : childrenOf(goals, "", lane)) {
                appendMoveTargets(goals, item, 0, excluded, labels, parentIds, lanes);
            }
        }
        FormKit.options(this, "移动「" + goal.title + "」", labels.toArray(new String[0]), -1, which -> {
            if (which < 0 || which >= labels.size()) return;
            chooseLifeMovePosition(goal, parentIds.get(which), lanes.get(which), excluded);
        });
    }

    private void appendMoveTargets(List<LifeStore.Goal> goals, LifeStore.Goal goal, int depth,
                                   List<String> excluded, List<String> labels,
                                   List<String> parentIds, List<Integer> lanes) {
        if (excluded.contains(goal.id)) return;
        StringBuilder indent = new StringBuilder();
        for (int i = 0; i < Math.min(depth, 6); i++) indent.append("　");
        String label = depth == 0
                ? (goal.lane == LifeStore.MAIN ? "主线 · " : "支线 · ") + goal.title
                : indent + "↳ " + goal.title;
        labels.add(label);
        parentIds.add(goal.id);
        lanes.add(goal.lane);
        for (LifeStore.Goal child : childrenOf(goals, goal.id, goal.lane)) {
            appendMoveTargets(goals, child, depth + 1, excluded, labels, parentIds, lanes);
        }
    }

    private void chooseLifeMovePosition(final LifeStore.Goal goal, final String targetParentId,
                                        final int targetLane, final List<String> excluded) {
        List<LifeStore.Goal> goals = LifeStore.load(this);
        final List<LifeStore.Goal> siblings = new ArrayList<>();
        for (LifeStore.Goal item : goals) {
            if (item.lane == targetLane && item.parentId.equals(targetParentId)
                    && !excluded.contains(item.id)) {
                siblings.add(item);
            }
        }
        siblings.sort((a, b) -> Integer.compare(a.order, b.order));
        String[] labels = new String[siblings.size() + 1];
        labels[0] = "放在最前面";
        for (int i = 0; i < siblings.size(); i++) {
            labels[i + 1] = "放在「" + siblings.get(i).title + "」后面";
        }
        FormKit.options(this, "选择位置", labels, -1,
                which -> applyLifeMove(goal, targetParentId, targetLane, excluded, siblings, which));
    }

    private void applyLifeMove(LifeStore.Goal goal, String targetParentId, int targetLane,
                               List<String> excluded, List<LifeStore.Goal> oldSiblings,
                               int insertIndex) {
        List<LifeStore.Goal> goals = LifeStore.load(this);
        List<LifeStore.Goal> targetOrder = new ArrayList<>(oldSiblings);
        LifeStore.Goal movedRoot = LifeStore.goal(goal.id, targetParentId, goal.title,
                targetLane, 0, goal.note);
        int index = Math.max(0, Math.min(targetOrder.size(), insertIndex));
        targetOrder.add(index, movedRoot);
        java.util.Map<String, Integer> newOrder = new java.util.HashMap<>();
        for (int i = 0; i < targetOrder.size(); i++) {
            newOrder.put(targetOrder.get(i).id, i);
        }
        List<LifeStore.Goal> updated = new ArrayList<>();
        for (LifeStore.Goal item : goals) {
            if (item.id.equals(goal.id)) {
                updated.add(LifeStore.goal(item.id, targetParentId, item.title, targetLane,
                        newOrder.getOrDefault(item.id, 0), item.note));
            } else if (excluded.contains(item.id)) {
                updated.add(LifeStore.goal(item.id, item.parentId, item.title, targetLane,
                        item.order, item.note));
            } else if (newOrder.containsKey(item.id)) {
                updated.add(LifeStore.goal(item.id, item.parentId, item.title, item.lane,
                        newOrder.get(item.id), item.note));
            } else {
                updated.add(item);
            }
        }
        LifeStore.save(this, updated);
        render();
    }

    private void editLifeNote(final LifeStore.Goal goal) {
        LinearLayout root = lifeDialogShell("备注", "给这条线写备注", "会以小字显示在线名旁边");
        TextView label = text("备注", 12, UiPalette.MUTED, true);
        label.setPadding(0, dp(18), 0, dp(6));
        root.addView(label);
        final EditText input = FormKit.textInput(this, "比如：先跑通一个小项目",
                goal.note == null ? "" : goal.note);
        input.setTextSize(15);
        input.setSingleLine(false);
        input.setMaxLines(4);
        input.setMinHeight(dp(72));
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        root.addView(input, new LinearLayout.LayoutParams(-1, -2));
        final AlertDialog dialog = new AlertDialog.Builder(this).setView(root).create();
        LinearLayout actions = lifeDialogActions(dialog, "保存", () -> {
            String note = input.getText().toString().trim();
            List<LifeStore.Goal> goals = LifeStore.load(this);
            for (int i = 0; i < goals.size(); i++) {
                LifeStore.Goal item = goals.get(i);
                if (item.id.equals(goal.id)) {
                    goals.set(i, LifeStore.goal(item.id, item.parentId, item.title,
                            item.lane, item.order, note));
                }
            }
            LifeStore.save(this, goals);
            dialog.dismiss();
            render();
        });
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(-1, -2);
        actionsParams.topMargin = dp(20);
        root.addView(actions, actionsParams);
        FormKit.showStyled(this, dialog);
    }

    private void editLifeGoal(final LifeStore.Goal goal) {
        showLifeTitleDialog("编辑", "编辑目标", "改完立即生效", "目标名称", goal.title, "保存", title -> {
            List<LifeStore.Goal> goals = LifeStore.load(this);
            for (int i = 0; i < goals.size(); i++) {
                if (goals.get(i).id.equals(goal.id)) {
                    goals.set(i, LifeStore.goal(goal.id, goal.parentId, title,
                            goal.lane, goal.order, goal.note));
                }
            }
            LifeStore.save(this, goals);
            render();
        });
    }

    private void deleteLifeGoal(final LifeStore.Goal goal) {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("删除目标？").setMessage(goal.title)
                .setNegativeButton("取消", null).setPositiveButton("删除", (d, w) -> {
                    List<LifeStore.Goal> goals = LifeStore.load(this);
                    List<String> removedIds = new ArrayList<>();
                    collectLifeSubtree(goals, goal.id, removedIds);
                    if (lifePageKey.startsWith(PAGE_PREFIX_GOAL)
                            && removedIds.contains(lifePageKey.substring(PAGE_PREFIX_GOAL.length()))) {
                        lifePageKey = goal.parentId.isEmpty()
                                ? lanePageKey(goal.lane) : goalPageKey(goal.parentId);
                        LifeStore.setPageKey(this, lifePageKey);
                        lifeOverview = false;
                    }
                    for (String id : removedIds) LifeStore.removeTasksForGoal(this, id);
                    for (int i = goals.size() - 1; i >= 0; i--) {
                        if (removedIds.contains(goals.get(i).id)) goals.remove(i);
                    }
                    LifeStore.save(this, goals);
                    render();
                }).create();
        FormKit.showStyled(this, dialog);
    }

    private void moveGoalToLane(String id, int lane) {
        List<LifeStore.Goal> goals = LifeStore.load(this);
        List<String> subtree = new ArrayList<>();
        collectLifeSubtree(goals, id, subtree);
        int order = 0;
        for (LifeStore.Goal item : goals) {
            if (item.lane == lane && item.parentId.isEmpty()) order = Math.max(order, item.order + 1);
        }
        for (int i = 0; i < goals.size(); i++) {
            LifeStore.Goal old = goals.get(i);
            if (!subtree.contains(old.id)) continue;
            goals.set(i, LifeStore.goal(old.id, old.parentId, old.title, lane,
                    old.id.equals(id) ? order : old.order, old.note));
        }
        LifeStore.save(this, goals);
    }

    private void collectLifeSubtree(List<LifeStore.Goal> goals, String rootId, List<String> out) {
        if (rootId == null || rootId.isEmpty() || out.contains(rootId)) return;
        out.add(rootId);
        for (LifeStore.Goal goal : goals) {
            if (rootId.equals(goal.parentId)) collectLifeSubtree(goals, goal.id, out);
        }
    }

    private void reorderGoal(String draggedId, String targetId) {
        if (draggedId.equals(targetId)) return;
        List<LifeStore.Goal> goals = LifeStore.load(this);
        LifeStore.Goal dragged = null;
        for (LifeStore.Goal goal : goals) if (goal.id.equals(draggedId)) dragged = goal;
        if (dragged == null) return;
        int targetIndex = -1;
        for (int i = 0; i < goals.size(); i++) if (goals.get(i).id.equals(targetId)) targetIndex = i;
        if (targetIndex < 0) return;
        goals.remove(dragged);
        targetIndex = Math.min(targetIndex, goals.size());
        goals.add(targetIndex, dragged);
        int order = 0;
        for (int i = 0; i < goals.size(); i++) {
            LifeStore.Goal goal = goals.get(i);
            if (goal.lane == dragged.lane && goal.parentId.equals(dragged.parentId)) {
                goals.set(i, LifeStore.goal(goal.id, goal.parentId, goal.title,
                        goal.lane, order++, goal.note));
            }
        }
        LifeStore.save(this, goals);
    }

    /** 悬浮条开关已迁移到设置页。 */
    private View buildBubbleCard() {
        final boolean on = FocusBubbleService.isOn(this);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(FormKit.round(this, Color.WHITE, 16));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setElevation(dp(2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(18);
        card.setLayoutParams(params);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text("悬浮条", 14, UiPalette.INK, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(text(on ? "已开" : "已关", 12,
                on ? UiPalette.ACCENT : UiPalette.MUTED, true));
        card.addView(row);

        card.setOnClickListener(v -> toggleBubble());
        return card;
    }

    private void toggleBubble() {
        if (FocusBubbleService.isOn(this)) {
            FocusBubbleService.setOn(this, false);
            FocusBubbleService.stop(this);
            render();
            return;
        }
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "要先允许「显示在其他应用上层」", Toast.LENGTH_SHORT).show();
            pendingBubble = true;
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException e) {
                pendingBubble = false;
            }
            return;
        }
        FocusBubbleService.setOn(this, true);
        FocusBubbleService.start(this);
        render();
    }

    // ------------------------------------------------------------ 小工具

    private void captureDrafts() {
        if (ideaInput != null) ideaDraft = ideaInput.getText().toString();
        if (customInput != null) customDraft = customInput.getText().toString();
    }

    private String elapsedText(long startedAt) {
        if (startedAt <= 0) return "刚开头";
        long minutes = (System.currentTimeMillis() - startedAt) / 60000;
        if (minutes < 1) return "刚开头";
        if (minutes < 60) return minutes + " 分钟";
        long hours = minutes / 60;
        long rest = minutes % 60;
        return rest == 0 ? hours + " 小时" : hours + " 小时 " + rest + " 分钟";
    }

    private String agoText(long createdAt) {
        if (createdAt <= 0) return "";
        long minutes = Math.max(0, (System.currentTimeMillis() - createdAt) / 60000);
        if (minutes < 1) return "刚刚";
        if (minutes < 60) return minutes + " 分钟前";
        long hours = minutes / 60;
        if (hours < 24) return hours + " 小时前";
        return (hours / 24) + " 天前";
    }

    private View dotView(int color) {
        View view = new View(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(color);
        view.setBackground(shape);
        return view;
    }

    private View rowDivider() {
        View line = new View(this);
        line.setBackgroundColor(UiPalette.hairline());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.leftMargin = dp(18);
        line.setLayoutParams(params);
        return line;
    }

    private TextView pill(String label, int fill, int ink) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(15);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setTextColor(ink);
        view.setGravity(Gravity.CENTER);
        view.setMaxLines(1);
        view.setBackground(FormKit.round(this, fill, 12));
        return view;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        return FormKit.text(this, value, size, color, bold);
    }

    private int dp(float value) {
        return FormKit.dp(this, value);
    }
}
