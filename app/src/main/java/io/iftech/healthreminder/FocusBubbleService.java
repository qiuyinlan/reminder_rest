package io.iftech.healthreminder;

import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 悬浮条：退出 App 后仍浮在屏幕上的半透明长条。
 *
 * 点一下展开 —— 看「刚想到的」，还能当场 ➕ 记一条；
 * 长按才进 App（原来点一下就跳走，太容易误触）。
 */
public final class FocusBubbleService extends Service {
    private static final String PREFS = "focus_bubble";
    private static final String KEY_ON = "on";
    private static final String CHANNEL = "focus_bubble";
    private static final int NOTICE_ID = 4301;
    /** 长按多久算「进 App」。 */
    private static final long LONG_PRESS_MS = 600; // 已不再用于进 App，保留给手势判定余量
    /** 贴边收起后的半个圆尺寸：宽度就是圆的一半，直接贴着屏幕边。 */
    private static final int PEEK_W = 28;
    private static final int PEEK_H = 56;
    /** 超时提醒色（红）。 */
    private static final int PEEK_OVERTIME = 0xffd9534f;
    /** 贴边状态：0 悬浮、-1 贴左、1 贴右。 */
    private static final String KEY_EDGE = "edge_side";
    private static final String KEY_EDGE_Y = "edge_y";

    /** 悬浮窗专用 Context：把字体放大到比 App 还大一点。 */
    private Context viewContext;

    private WindowManager windowManager;
    private WindowManager.LayoutParams params;
    private LinearLayout card;
    private LinearLayout headerBox;
    private LinearLayout expandBox;
    private LinearLayout ideaContainer;
    private LinearLayout stepBox;
    private TextView modeView;
    private TextView titleView;
    private TextView elapsedView;
    private TextView countView;
    private TextView collapseView;
    private EditText ideaInput;
    /** 想法/步骤输入区：默认收起，只留一个加号。 */
    private LinearLayout composeRow;
    private TextView composeToggle;

    /** 收起态的 3 个任务行（主线 + 支线）。 */
    private LinearLayout miniBox;
    /** 展开态的槽位状态区（跟步骤分开放，以前被步骤覆盖掉了）。 */
    private LinearLayout slotBox;

    /** 展开态整块内容的外层滚动容器，任务/想法多了直接滑。 */
    private ScrollView expandScroll;
    /** 展开态顶部切换：0 任务 / 1 宝箱 / 2 复盘 / 3 复制。 */
    private int boardTab;
    /** 顶部三个菜单（宝箱/复盘/复制）是否已点开：默认藏起来，再点顶部标题才出。 */
    private boolean tabsRevealed;
    private LinearLayout tabBar;
    private View tabDivider;
    /** 「现在」专属区域（音乐/步骤/想法/输入），切到其它分区时整块隐藏。 */
    private LinearLayout nowBox;
    /** 展开态头部「正在做」右边的放大按钮，点了进 App。 */
    private TextView expandAppView;
    /** 展开态头部中间的弹性占位，只在展开时生效（收起时保留 1px，不然会把条子撑到全屏）。 */
    private View headSpacer;
    /** 悬浮窗最底部的已完成区。 */
    private LinearLayout doneBox;
    private boolean doneIdeasOpen;
    /** 设成「现在做」后的撤回条：点别处就收起。 */
    private LinearLayout undoBar;
    private TextView undoText;
    private FocusStore.TaskSlot undoPreviousMain;
    private final Runnable hideUndoRunnable = this::hideUndoBanner;

    /** 展开态的陪伴音乐按钮。 */
    private LinearLayout musicRowView;
    private TextView musicLabel;
    private TextView musicState;

    /** 贴边收起的半个圆。 */
    private LinearLayout peekView;
    private WindowManager.LayoutParams peekParams;
    /** 半圆当前贴在哪边：-1 左、1 右。 */
    private int peekSide;
    /** 0 悬浮、-1 贴左、1 贴右。 */
    private int edgeSide;

    private boolean expanded;
    private boolean attached;
    /** 0 = 记想法，1 = 给当前这件事加步骤。 */
    private int inputMode;
    /** 任务分区的分类筛选：-2 总览，-3 微习惯，>=0 分类 id。 */
    private int bubbleCategoryFilter = -2;

    private static final int REVIEW_TIME_INK = 0xff4859b0;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            // 用户正在输入时先不重绘，不然敲到一半的输入框会重建
            if (!hasFocusedInput()) render();
            handler.postDelayed(this, 30 * 1000L);
        }
    };

    // ------------------------------------------------------------ 开关状态

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isOn(Context context) {
        return prefs(context).getBoolean(KEY_ON, false);
    }

    static void setOn(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply();
    }

    static void start(Context context) {
        Intent intent = new Intent(context, FocusBubbleService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
            else context.startService(intent);
        } catch (RuntimeException ignored) {
            // 后台不允许起前台服务时静默失败，回到 App 再打开
        }
    }

    static void stop(Context context) {
        context.stopService(new Intent(context, FocusBubbleService.class));
    }

    /** 主任务变了就踢一下服务，让条子立刻跟着改。 */
    static void refreshNow(Context context) {
        if (!isOn(context)) return;
        try {
            context.startService(new Intent(context, FocusBubbleService.class));
        } catch (RuntimeException ignored) { }
    }

    // ------------------------------------------------------------ 生命周期

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        UiPalette.load(this);
        Configuration scaled = new Configuration(getResources().getConfiguration());
        scaled.fontScale = 1.35f;
        viewContext = createConfigurationContext(scaled);
        startForeground(NOTICE_ID, buildNotice());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        showBubble();
        handler.post(ticker);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        render();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(ticker);
        detach();
        super.onDestroy();
    }

    // -------------------------------------------------------------- 悬浮条

    private void showBubble() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            setOn(this, false);
            stopSelf();
            return;
        }
        if (windowManager == null) return;

        card = new BubbleCard(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        // 半透明卡片：0xD8 = 85% 不透明，既不挡内容又看得清字
        bg.setColor((0xD8 << 24) | (UiPalette.SURFACE & 0x00FFFFFF));
        bg.setStroke(dp(1), UiPalette.BORDER);
        card.setBackground(bg);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        card.setElevation(dp(8));

        headerBox = new LinearLayout(this);
        headerBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(headerBox, new LinearLayout.LayoutParams(-1, -2));

        undoBar = new LinearLayout(this);
        undoBar.setOrientation(LinearLayout.HORIZONTAL);
        undoBar.setGravity(Gravity.CENTER_VERTICAL);
        undoBar.setPadding(dp(10), dp(7), dp(10), dp(7));
        undoBar.setBackground(FormKit.round(this, 0xff333333, 12));
        undoText = FormKit.text(viewContext, "", 12, Color.WHITE, false);
        undoText.setSingleLine(true);
        undoText.setEllipsize(TextUtils.TruncateAt.END);
        undoBar.addView(undoText, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView undoNow = FormKit.text(viewContext, "撤回", 12, UiPalette.ACCENT, true);
        undoNow.setPadding(dp(10), 0, dp(2), 0);
        undoNow.setOnClickListener(v -> undoSetCurrent());
        undoBar.addView(undoNow);
        LinearLayout.LayoutParams undoParams = new LinearLayout.LayoutParams(-1, -2);
        undoParams.topMargin = dp(6);
        card.addView(undoBar, undoParams);
        undoBar.setVisibility(View.GONE);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        GradientDrawable dotShape = new GradientDrawable();
        dotShape.setShape(GradientDrawable.OVAL);
        dotShape.setColor(UiPalette.ACCENT);
        dot.setBackground(dotShape);
        head.addView(dot, new LinearLayout.LayoutParams(dp(7), dp(7)));

        TextView label = FormKit.text(viewContext, "正在做", 10, UiPalette.MUTED, true);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
        labelParams.leftMargin = dp(6);
        head.addView(label, labelParams);

        // 放大按钮「紧跟在「正在做」右边（收起态不显示）
        expandAppView = FormKit.text(viewContext, "🔍", 13, UiPalette.ACCENT, true);
        expandAppView.setGravity(Gravity.CENTER);
        expandAppView.setContentDescription("打开当前页面");
        expandAppView.setPadding(dp(8), dp(2), dp(8), dp(2));
        LinearLayout.LayoutParams appParams = new LinearLayout.LayoutParams(-2, -2);
        appParams.leftMargin = dp(2);
        head.addView(expandAppView, appParams);
        expandAppView.setOnClickListener(v -> openCurrentTab());

        View spacer = new View(this);
        headSpacer = spacer;
        head.addView(spacer, new LinearLayout.LayoutParams(1, 1, 0f));

        elapsedView = FormKit.text(viewContext, "", 10, UiPalette.MUTED, false);
        head.addView(elapsedView);

        // 展开态的收起按钮（只在展开时出现，避免误触）
        collapseView = FormKit.text(viewContext, "－", 14, UiPalette.ACCENT, true);
        collapseView.setGravity(Gravity.CENTER);
        collapseView.setContentDescription("收起");
        collapseView.setPadding(dp(8), dp(1), dp(2), dp(1));
        LinearLayout.LayoutParams collapseParams = new LinearLayout.LayoutParams(-2, -2);
        collapseParams.leftMargin = dp(4);
        head.addView(collapseView, collapseParams);
        collapseView.setOnClickListener(v -> {
            if (expanded) toggleExpand();
        });
        headerBox.addView(head);
        // 顶部标题 / 空白：收起态点一下展开，展开态再点一下出三个菜单
        headerBox.setContentDescription("展开或切换分区");
        headerBox.setOnClickListener(v -> toggleTabsRevealed());

        titleView = FormKit.text(viewContext, "", 13, UiPalette.INK, true);
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(3);
        headerBox.addView(titleView, titleParams);

        miniBox = new LinearLayout(this);
        miniBox.setOrientation(LinearLayout.VERTICAL);
        headerBox.addView(miniBox, new LinearLayout.LayoutParams(-1, -2));

        expandBox = new LinearLayout(this);
        expandBox.setOrientation(LinearLayout.VERTICAL);

        // 整块内容放进 ScrollView：任务/想法再多也能滑到
        expandScroll = new ScrollView(this);
        expandScroll.setVerticalScrollBarEnabled(false);
        expandScroll.setClipToPadding(false);
        expandScroll.addView(expandBox, new ScrollView.LayoutParams(-1, -2));
        expandScroll.setVisibility(View.GONE);
        card.addView(expandScroll, new LinearLayout.LayoutParams(-1, -2));

        // 顶部细分隔带：做成一条可点的小区域，方便再点一下出菜单
        LinearLayout dividerWrap = new LinearLayout(this);
        dividerWrap.setOrientation(LinearLayout.VERTICAL);
        dividerWrap.setContentDescription("展开或切换分区");
        dividerWrap.setOnClickListener(v -> toggleTabsRevealed());
        tabDivider = dividerWrap;
        View line = new View(this);
        line.setBackgroundColor(UiPalette.hairline());
        LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, dp(1));
        lineParams.bottomMargin = dp(8);
        dividerWrap.addView(line, lineParams);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(22));
        dividerParams.topMargin = dp(4);
        expandBox.addView(dividerWrap, dividerParams);

        // 顶部分区切换：默认隐藏，点一下顶部标题和空白才展开（宝箱 / 复盘 / 复制）
        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams tabParams = new LinearLayout.LayoutParams(-1, -2);
        tabParams.bottomMargin = dp(6);
        expandBox.addView(tabBar, tabParams);

        // slotBox 三个分区共用，其它「现在」专属区域包进 nowBox
        slotBox = new LinearLayout(this);
        slotBox.setOrientation(LinearLayout.VERTICAL);
        expandBox.addView(slotBox, new LinearLayout.LayoutParams(-1, -2));

        nowBox = new LinearLayout(this);
        nowBox.setOrientation(LinearLayout.VERTICAL);
        expandBox.addView(nowBox, new LinearLayout.LayoutParams(-1, -2));

        nowBox.addView(buildMusicRow());

        stepBox = new LinearLayout(this);
        stepBox.setOrientation(LinearLayout.VERTICAL);
        nowBox.addView(stepBox, new LinearLayout.LayoutParams(-1, -2));

        // 宝箱的任务不在这里铺开：顶部「宝箱」分区里有完整的一份
        nowBox.addView(buildInputRow(), new LinearLayout.LayoutParams(-1, -2));

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        // 全屏/沉浸模式下也允许顶到屏幕最上面，不被状态栏压住
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        params.x = dp(16);
        params.y = dp(150);

        try {
            windowManager.addView(card, params);
            attached = true;
        } catch (RuntimeException ignored) {
            attached = false;
        }
        render();

        // 上次是贴边收起的，回到原来的边和高度
        edgeSide = prefs(this).getInt(KEY_EDGE, 0);
        final int savedY = prefs(this).getInt(KEY_EDGE_Y, params.y);
        if (edgeSide != 0) {
            card.post(() -> snapToEdge(edgeSide, savedY));
        }
    }

    /** 展开态里的陪伴音乐：点一下开/关当前选中的声音。 */
    private View buildMusicRow() {
        musicRowView = new LinearLayout(this);
        musicRowView.setGravity(Gravity.CENTER);
        musicRowView.setPadding(dp(5), dp(3), dp(5), dp(3));

        // 只留一个音符：点一下播放 / 再点暂停
        musicLabel = FormKit.text(viewContext, "♫", 14, UiPalette.MUTED, true);
        musicLabel.setGravity(Gravity.CENTER);
        musicRowView.addView(musicLabel, new LinearLayout.LayoutParams(dp(24), dp(24)));
        musicState = null;

        musicRowView.setOnClickListener(v -> toggleMusic());

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-2, -2);
        rowParams.gravity = Gravity.END;
        rowParams.topMargin = dp(2);
        rowParams.bottomMargin = dp(4);
        musicRowView.setLayoutParams(rowParams);
        updateMusicButton();
        return musicRowView;
    }

    private void toggleMusic() {
        boolean play = !CompanionAudioService.isMusicPlaying(this);
        CompanionAudioService.setMusicPlaying(this, play);
        updateMusicButton();
        Intent intent = new Intent(this, CompanionAudioService.class)
                .setAction(CompanionAudioService.ACTION_SET_MUSIC)
                .putExtra(CompanionAudioService.EXTRA_MUSIC_PLAYING, play);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
            else startService(intent);
        } catch (RuntimeException e) {
            Toast.makeText(this, "没开起来，回 App 里点一下", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateMusicButton() {
        if (musicLabel == null || musicRowView == null) return;
        boolean playing = CompanionAudioService.isMusicPlaying(this);
        musicLabel.setText("♫");
        musicLabel.setTextColor(playing ? Color.WHITE : UiPalette.MUTED);
        musicRowView.setBackground(FormKit.round(this,
                playing ? UiPalette.ACCENT : UiPalette.SOFT, 14));
        musicRowView.setContentDescription(playing ? "暂停音乐" : "播放音乐");
    }

    private View buildInputRow() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(-1, -2);
        boxParams.topMargin = dp(6);
        box.setLayoutParams(boxParams);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        // 模式标签：记想法 / 加步骤
        modeView = FormKit.text(viewContext, "想法", 10, UiPalette.MUTED, true);
        modeView.setGravity(Gravity.CENTER);
        modeView.setPadding(dp(6), dp(5), dp(6), dp(5));
        modeView.setBackground(FormKit.round(this, UiPalette.SOFT, 8));
        modeView.setOnClickListener(v -> {
            if (!FocusStore.hasCurrent(this)) {
                Toast.makeText(this, "先挑一件现在做的事", Toast.LENGTH_SHORT).show();
                return;
            }
            inputMode = inputMode == 1 ? 0 : 1;
            applyInputMode();
        });
        LinearLayout.LayoutParams modeParams = new LinearLayout.LayoutParams(-2, -2);
        modeParams.rightMargin = dp(6);
        row.addView(modeView, modeParams);

        ideaDraft = liveText(ideaInput, ideaDraft);
        ideaInput = new EditText(viewContext);
        ideaInput.setHint("记一件，别现在做");
        ideaInput.setTextSize(12);
        ideaInput.setSingleLine(true);
        ideaInput.setMaxLines(1);
        ideaInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        ideaInput.setInputType(InputType.TYPE_CLASS_TEXT);
        ideaInput.setTextColor(UiPalette.INK);
        ideaInput.setHintTextColor(UiPalette.MUTED);
        ideaInput.setPadding(dp(8), dp(6), dp(8), dp(6));
        ideaInput.setBackground(UiPalette.inputBackground(this, UiPalette.PALE, 10));
        ideaInput.setText(ideaDraft);
        if (!ideaDraft.isEmpty()) ideaInput.setSelection(ideaDraft.length());
        ideaInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) grabWindowFocus();
            else onInputBlur();
        });
        ideaInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitInput();
                return true;
            }
            return false;
        });
        row.addView(ideaInput, new LinearLayout.LayoutParams(0, dp(36), 1f));

        TextView plus = FormKit.text(viewContext, "＋", 16, Color.WHITE, true);
        plus.setGravity(Gravity.CENTER);
        plus.setBackground(FormKit.round(this, UiPalette.ACCENT, 10));
        plus.setOnClickListener(v -> submitInput());
        LinearLayout.LayoutParams plusParams = new LinearLayout.LayoutParams(dp(36), dp(36));
        plusParams.leftMargin = dp(6);
        row.addView(plus, plusParams);

        composeRow = row;
        composeRow.setVisibility(View.GONE);
        box.addView(composeRow, new LinearLayout.LayoutParams(-1, -2));

        composeToggle = FormKit.text(viewContext, "＋", 16, Color.WHITE, true);
        composeToggle.setGravity(Gravity.CENTER);
        composeToggle.setContentDescription("记一件或加一步");
        composeToggle.setBackground(FormKit.round(this, UiPalette.ACCENT, 15));
        composeToggle.setOnClickListener(v -> setComposeOpen(composeRow.getVisibility() != View.VISIBLE));
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(dp(30), dp(30));
        toggleParams.gravity = Gravity.END;
        toggleParams.topMargin = dp(2);
        box.addView(composeToggle, toggleParams);

        return box;
    }

    /** 展开/收起底部的想法输入：收起时只占一个加号。 */
    private void setComposeOpen(boolean open) {
        if (composeRow == null || composeToggle == null) return;
        composeRow.setVisibility(open ? View.VISIBLE : View.GONE);
        composeToggle.setVisibility(open ? View.GONE : View.VISIBLE);
        if (open && ideaInput != null) {
            composeRow.post(() -> {
                ideaInput.requestFocus();
                grabWindowFocus();
            });
        }
    }

    /**
     * 整块都能拖：收起态任意方向拖，展开态横向拖窗口、竖向留给列表滚动。
     * 用 onInterceptTouchEvent 才能在按钮/列表上也能拖起来。
     */
    private final class BubbleCard extends LinearLayout {
        private float downX;
        private float downY;
        private int startX;
        private int startY;
        private boolean dragging;
        /** DOWN 是不是落在可滚动内容里（展开态的滚动区）。 */
        private boolean downInScroll;
        private final int slop;

        BubbleCard(Context context) {
            super(context);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        /**
         * 收起态不接受子视图的「别拦我」请求：小窗里几乎每行都能点，
         * 那个可点区域会把拖动手势吞掉，导致只有边角能拖。
         * 展开态保持默认，竖向滑动继续交给 ScrollView。
         */
        @Override
        public void requestDisallowInterceptTouchEvent(boolean disallow) {
            if (expanded) super.requestDisallowInterceptTouchEvent(disallow);
        }

        /** 撤回条显示时，点条以外的任何位置都收起（点「撤回」本身不收起）。 */
        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                hideUndoBanner();
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                    && undoBar != null && undoBar.getVisibility() == View.VISIBLE) {
                Rect rect = new Rect();
                if (!undoBar.getGlobalVisibleRect(rect)
                        || !rect.contains((int) event.getRawX(), (int) event.getRawY())) {
                    hideUndoBanner();
                }
            }
            return super.dispatchTouchEvent(event);
        }

        private void beginGesture(MotionEvent event) {
            downX = event.getRawX();
            downY = event.getRawY();
            startX = params.x;
            startY = params.y;
            dragging = false;
            downInScroll = insideScroll(event.getRawX(), event.getRawY());
        }

        /** 手指落点在不在展开态的滚动区里。 */
        private boolean insideScroll(float rawX, float rawY) {
            if (!expanded || expandScroll == null) return false;
            int[] location = new int[2];
            expandScroll.getLocationOnScreen(location);
            return rawX >= location[0] && rawX <= location[0] + expandScroll.getWidth()
                    && rawY >= location[1] && rawY <= location[1] + expandScroll.getHeight();
        }

        /**
         * 越过阈值就把这次手势判给拖动；已经判过直接 true。
         * 收起态：任一方向都算拖。
         * 展开态：横向优先；竖向只有落点不在滚动区（头部）时才拖，
         * 否则竖向留给 ScrollView 滚内容。
         */
        private boolean grabIfDragged(MotionEvent event) {
            if (dragging) return true;
            float dx = event.getRawX() - downX;
            float dy = event.getRawY() - downY;
            float ax = Math.abs(dx);
            float ay = Math.abs(dy);
            boolean grab = expanded
                    ? (ax > slop * 2 && ax > ay * 1.5f)
                        || (ay > slop * 2 && ax < ay && !downInScroll)
                    : (ax > slop || ay > slop);
            if (grab) dragging = true;
            return dragging;
        }

        private void dragTo(MotionEvent event) {
            params.x = startX + (int) (event.getRawX() - downX);
            params.y = startY + (int) (event.getRawY() - downY);
            // 不让悬浮卡拖出屏幕，避免左边缘被裁成半个圆
            int w = card != null && card.getWidth() > 0 ? card.getWidth() : dp(160);
            int h = card != null && card.getHeight() > 0 ? card.getHeight() : dp(56);
            int sw = screenWidth();
            int sh = screenHeight();
            params.x = Math.max(0, Math.min(params.x, Math.max(0, sw - w)));
            params.y = Math.max(0, Math.min(params.y, Math.max(0, sh - h)));
            updateLayout();
        }

        private void endGesture() {
            if (dragging) {
                dragging = false;
                settleAfterDrag();
            } else if (!expanded) {
                // 收起态点空白：展开
                toggleExpand();
            }
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            if (params == null) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    beginGesture(event);
                    return false;
                case MotionEvent.ACTION_MOVE:
                    return grabIfDragged(event);
                default:
                    return false;
            }
        }

        /**
         * 关键：窗里空白处（没有可点子视图的地方）按下时，DOWN 是被卡片自己吃掉的，
         * 这时 onInterceptTouchEvent 根本不会再被调用，只在拦截里判拖动就永远拖不动。
         * 所以 onTouchEvent 里也要能起拖。
         */
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (params == null) return super.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    beginGesture(event);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (grabIfDragged(event)) dragTo(event);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    endGesture();
                    return true;
                default:
                    return true;
            }
        }
    }

    // ---------------------------------------------------------- 拖拽/贴边

    /** 松手后决定：贴边收起还是留在原地。 */
    private void settleAfterDrag() {
        if (card == null) return;
        int sw = screenWidth();
        int sh = screenHeight();
        int w = card.getWidth() > 0 ? card.getWidth() : dp(160);
        int h = card.getHeight() > 0 ? card.getHeight() : dp(56);

        if (params.x <= dp(8)) {
            if (expanded) toggleExpand();
            snapToEdge(-1, params.y);
            return;
        }
        if (params.x + w >= sw - dp(8)) {
            if (expanded) toggleExpand();
            snapToEdge(1, params.y);
            return;
        }
        params.x = Math.max(0, Math.min(params.x, sw - w));
        params.y = clampY(params.y, h, sh);
        edgeSide = 0;
        updateLayout();
        persistPos();
    }

    /** 藏成贴在屏幕边上的半个圆。 */
    private void snapToEdge(int side, int y) {
        if (card == null || windowManager == null) return;
        int sw = screenWidth();
        int sh = screenHeight();
        int w = dp(PEEK_W);
        int h = dp(PEEK_H);

        card.setVisibility(View.GONE);

        // 换边了要重建：圆角得朝屏幕内侧
        if (peekView != null && peekSide != side) {
            try {
                windowManager.removeView(peekView);
            } catch (RuntimeException ignored) { }
            peekView = null;
        }
        if (peekView == null) {
            peekView = buildPeek(side, w, h);
            peekParams = new WindowManager.LayoutParams(
                    w, h,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            peekParams.gravity = Gravity.TOP | Gravity.START;
            if (Build.VERSION.SDK_INT >= 28) {
                peekParams.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            peekParams.x = side < 0 ? dp(2) : sw - w - dp(2);
            peekParams.y = clampY(y, h, sh);
            try {
                windowManager.addView(peekView, peekParams);
            } catch (RuntimeException ignored) {
                peekView = null;
                card.setVisibility(View.VISIBLE);
                return;
            }
        }
        edgeSide = side;
        peekSide = side;
        // 贴边但留 2dp 间隙，圆点完整可见
        peekParams.x = side < 0 ? dp(2) : sw - w - dp(2);
        peekParams.y = clampY(y, h, sh);
        try {
            windowManager.updateViewLayout(peekView, peekParams);
        } catch (RuntimeException ignored) { }
        updatePeek();
        persistPos();
    }

    /** 点半个圆 → 恢复成卡片，停在原来那条边上。 */
    private void restoreFromEdge() {
        int sw = screenWidth();
        int w = card != null && card.getWidth() > 0 ? card.getWidth() : dp(160);
        int x = edgeSide < 0 ? dp(14) : Math.max(dp(14), sw - w - dp(14));
        restoreFromEdgeAt(x, peekParams != null ? peekParams.y : params.y);
    }

    /** 把半圆还原成小窗，放到指定位置（从边缘拉出来时用）。 */
    private void restoreFromEdgeAt(int x, int y) {
        if (card == null) return;
        if (peekView != null && windowManager != null) {
            try {
                windowManager.removeView(peekView);
            } catch (RuntimeException ignored) { }
        }
        peekView = null;
        peekSide = 0;

        int sw = screenWidth();
        int sh = screenHeight();
        int w = card.getWidth() > 0 ? card.getWidth() : dp(160);
        int h = card.getHeight() > 0 ? card.getHeight() : dp(56);
        params.x = Math.max(0, Math.min(x, sw - w));
        params.y = clampY(y, h, sh);
        edgeSide = 0;
        card.setVisibility(View.VISIBLE);
        updateLayout();
        persistPos();
        render();
    }

    private LinearLayout buildPeek(int side, int w, int h) {
        LinearLayout shape = new LinearLayout(this);
        shape.setOrientation(LinearLayout.VERTICAL);
        shape.setGravity(Gravity.CENTER);
        shape.setBackground(peekBackground(side, h));
        shape.setElevation(dp(6));
        shape.setContentDescription("还原悬浮小窗");

        View dot = new View(this);
        GradientDrawable dotShape = new GradientDrawable();
        dotShape.setShape(GradientDrawable.OVAL);
        dotShape.setColor(0xCCFFFFFF);
        dot.setBackground(dotShape);
        shape.addView(dot, new LinearLayout.LayoutParams(dp(5), dp(5)));

        attachPeekTouch(shape, h);
        return shape;
    }

    /** 只有朝屏幕内侧的两个角是圆的，贴墙那面是直边 —— 这才是个半圆。 */
    private GradientDrawable peekBackground(int side, int h) {
        GradientDrawable bg = new GradientDrawable();
        float r = h / 2f;
        bg.setColor(peekColor());
        if (side < 0) bg.setCornerRadii(new float[]{0, 0, r, r, r, r, 0, 0});
        else bg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        return bg;
    }

    /** 在跑就是绿的，超时变红，没任务淡绿（不给棕色）。 */
    private int peekColor() {
        FocusStore.TaskSlot main = FocusStore.getMain(this);
        boolean running = main != null && main.isRunning();
        if (running && main.targetSeconds > 0
                && (System.currentTimeMillis() - main.startedAt) / 1000 >= main.targetSeconds) {
            return (0xE6 << 24) | (PEEK_OVERTIME & 0x00FFFFFF);
        }
        if (!running) return (0x99 << 24) | (UiPalette.ACCENT & 0x00FFFFFF);
        return (0xE6 << 24) | (UiPalette.ACCENT & 0x00FFFFFF);
    }

    private void attachPeekTouch(final View circle, final int h) {
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        circle.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private int startX;
            private int startY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (peekParams == null) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startX = peekParams.x;
                        startY = peekParams.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        int dx = (int) (event.getRawX() - downX);
                        int dy = (int) (event.getRawY() - downY);
                        if (!moved && Math.abs(dx) <= slop && Math.abs(dy) <= slop) return true;
                        moved = true;
                        // 横竖都能拖，拖离边缘再松手就还原成小窗
                        peekParams.x = startX + dx;
                        peekParams.y = clampY(startY + dy, h, screenHeight());
                        try {
                            windowManager.updateViewLayout(circle, peekParams);
                        } catch (RuntimeException ignored) { }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        if (!moved) {
                            // 贴边点一下：先还原成小窗，再点一下才展开大窗
                            restoreFromEdge();
                            return true;
                        }
                        int sw = screenWidth();
                        int x = peekParams.x;
                        boolean pulledOut = peekSide < 0
                                ? x > dp(40)
                                : x < sw - dp(PEEK_W) - dp(40);
                        if (pulledOut) restoreFromEdgeAt(x, peekParams.y);
                        else snapToEdge(peekSide < 0 ? -1 : 1, peekParams.y);
                        persistPos();
                        return true;
                    }
                    default:
                        return false;
                }
            }
        });
    }

    /** 状态变了就换颜色（在跑 / 超时 / 空闲）。 */
    private void updatePeek() {
        if (peekView == null) return;
        try {
            peekView.setBackground(peekBackground(peekSide, dp(PEEK_H)));
        } catch (RuntimeException ignored) { }
    }

    private void persistPos() {
        SharedPreferences.Editor editor = prefs(this).edit().putInt(KEY_EDGE, edgeSide);
        editor.putInt(KEY_EDGE_Y, edgeSide != 0 && peekParams != null ? peekParams.y : params.y);
        editor.apply();
    }

    private int clampY(int y, int viewHeight, int screenH) {
        int min = 0;
        int max = Math.max(min, screenH - viewHeight);
        return Math.max(min, Math.min(y, max));
    }

    private int screenWidth() {
        if (windowManager != null) {
            if (Build.VERSION.SDK_INT >= 30) {
                return windowManager.getCurrentWindowMetrics().getBounds().width();
            }
            android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
            windowManager.getDefaultDisplay().getRealMetrics(metrics);
            return metrics.widthPixels;
        }
        return getResources().getDisplayMetrics().widthPixels;
    }

    private int screenHeight() {
        if (windowManager != null) {
            if (Build.VERSION.SDK_INT >= 30) {
                return windowManager.getCurrentWindowMetrics().getBounds().height();
            }
            android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
            windowManager.getDefaultDisplay().getRealMetrics(metrics);
            return metrics.heightPixels;
        }
        return getResources().getDisplayMetrics().heightPixels;
    }

    private void updateLayout() {
        if (windowManager == null || !attached || card == null) return;
        try {
            windowManager.updateViewLayout(card, params);
        } catch (RuntimeException ignored) { }
    }

    private void toggleExpand() {
        expanded = !expanded;
        tabsRevealed = false;
        if (expanded) boardTab = 0;
        if (!expanded) dropWindowFocus();
        render();
    }

    /**
     * 展开态点顶部标题/空白：第一次点出「宝箱 / 复盘 / 复制」三个菜单，
     * 再点一下收回菜单、回到任务面板。
     */
    private void toggleTabsRevealed() {
        if (!expanded) {
            toggleExpand();
            return;
        }
        if (tabsRevealed || boardTab != 0) {
            tabsRevealed = false;
            boardTab = 0;
        } else {
            // 第一次点出三个菜单时，直接落到「提示词」（复制）页
            tabsRevealed = true;
            boardTab = 3;
        }
        render();
        if (tabsRevealed && expandScroll != null) expandScroll.scrollTo(0, 0);
    }

    /**
     * 展开区高度：不等布局，直接按内容自己量一遍再设。
     * 以前靠 post 后再读 getMeasuredHeight，第一次展开时还量不到内容高度，
     * 结果只露出「正在做」，要再点一下等下一次 render 才撑开。
     */
    private void applyExpandHeight(int maxHeight) {
        if (expandScroll == null || expandBox == null) return;
        int width = expandScroll.getWidth();
        if (width <= 0) width = dp(260) - card.getPaddingLeft() - card.getPaddingRight();
        if (width <= 0) return;
        expandBox.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int contentHeight = expandBox.getMeasuredHeight();
        if (contentHeight <= 0) return;
        android.view.ViewGroup.LayoutParams lp = expandScroll.getLayoutParams();
        int target = Math.min(contentHeight, maxHeight);
        if (lp.height == target) return;
        lp.height = target;
        expandScroll.setLayoutParams(lp);
        updateLayout();
    }

    private boolean rendering; // 防止 render 重入导致 View 状态不一致

    private void render() {
        if (card == null || rendering) return;
        rendering = true;
        try {

        // 显示 3 个槽位的状态（主线 + 支线 1 + 支线 2）
        FocusStore.TaskSlot main = FocusStore.getMain(this);
        FocusStore.TaskSlot sub1 = FocusStore.getSub1(this);
        FocusStore.TaskSlot sub2 = FocusStore.getSub2(this);

        // 收起态：主线 + 支线都列出来，小屏也能看全
        titleView.setVisibility(View.GONE);
        elapsedView.setText(expanded && main.isRunning() ? elapsedText(main.startedAt) : "");

        miniBox.setVisibility(expanded ? View.GONE : View.VISIBLE);
        if (!expanded) fillMiniBox(main, sub1, sub2);

        expandScroll.setVisibility(expanded ? View.VISIBLE : View.GONE);
        collapseView.setVisibility(expanded ? View.VISIBLE : View.GONE);
        expandAppView.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (expanded) {
            fillTabBar();
            fillSlotStatus(); // 按顶部选中的分区渲染
            if (nowBox != null) {
                nowBox.setVisibility(boardTab == 1 ? View.VISIBLE : View.GONE);
            }
            if (boardTab == 1) {
                fillIdeas();
                applyInputMode();
                updateMusicButton();
            }
            // 高度跟内容走，最长不超过 300dp（跟以前的展开态差不多高）
            final int maxHeight = Math.min(dp(620), (int) (screenHeight() * 0.78f));
            applyExpandHeight(maxHeight);
            // 兜底：字体/图片异步量完后如果高度还不对，再校一次
            expandScroll.postDelayed(() -> applyExpandHeight(maxHeight), 150);
        }

        params.width = expanded ? dp(260) : WindowManager.LayoutParams.WRAP_CONTENT;
        // 贴边后展开，必须把窗口拉回屏幕内，否则右侧/底部会被裁掉
        if (expanded) {
            int sw = screenWidth();
            int sh = screenHeight();
            int w = dp(260);
            if (params.x + w > sw) params.x = Math.max(0, sw - w);
            if (params.x < 0) params.x = 0;
            int visibleH = Math.min(dp(620), (int) (sh * 0.78f));
            int maxY = Math.max(0, sh - visibleH - dp(8));
            if (params.y > maxY) params.y = maxY;
            if (params.y < 0) params.y = 0;
        }
        // 弹性占位只在展开态撑开，收起态必须缩成 1px，否则整条撑满屏幕
        if (headSpacer != null && headSpacer.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams spacerParams =
                    (LinearLayout.LayoutParams) headSpacer.getLayoutParams();
            spacerParams.width = expanded ? 0 : 1;
            spacerParams.weight = expanded ? 1f : 0f;
            headSpacer.setLayoutParams(spacerParams);
        }
        updateLayout();
        updatePeek();
        } finally {
            rendering = false;
        }
    }

    /** 收起态：列正在做的任务名和子任务，点一下展开大窗。 */
    private void fillMiniBox(FocusStore.TaskSlot main, FocusStore.TaskSlot sub1,
                             FocusStore.TaskSlot sub2) {
        if (miniBox == null) return;
        miniBox.clearFocus();
        miniBox.removeAllViewsInLayout();

        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<ReminderSettings.Rule> doing = inProgressTasks(this, dayStart);
        List<ReminderSettings.Rule> standaloneSubs =
                standaloneInProgressSubtasks(this, dayStart);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int total = doing.size() + standaloneSubs.size();
        int shown = 0;
        for (final ReminderSettings.Rule task : doing) {
            if (shown >= 3) break;
            shown++;
            box.addView(miniTaskLine(task), new LinearLayout.LayoutParams(-2, -2));
            appendMiniSubtasks(box, task.id, dayStart);
        }
        for (final ReminderSettings.Rule sub : standaloneSubs) {
            if (shown >= 3) break;
            shown++;
            box.addView(miniSubtaskLine(sub, dayStart), new LinearLayout.LayoutParams(-2, -2));
        }
        if (total > 3) {
            box.addView(FormKit.text(viewContext, "还有 " + (total - 3) + " 件",
                    10, UiPalette.MUTED, false));
        }
        if (total == 0) {
            box.addView(FormKit.text(viewContext, "没有进行中的任务", 11, UiPalette.MUTED, false));
        }
        box.setContentDescription("展开任务列表");
        box.setPadding(0, dp(2), 0, dp(2));
        box.setOnClickListener(v -> toggleExpand());
        miniBox.addView(box, new LinearLayout.LayoutParams(-2, -2));
    }

    /** 正在做的主任务（悬浮窗收起态用）。 */
    static List<ReminderSettings.Rule> inProgressTasks(Context context, long dayStart) {
        List<Integer> doingIds = TaskProgress.ids(context, dayStart);
        List<ReminderSettings.Rule> doing = new ArrayList<>();
        for (ReminderSettings.Rule task : Tasks.today(context)) {
            if (!doingIds.contains(task.id)) continue;
            if (ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK,
                    task.title, dayStart)) continue;
            doing.add(task);
        }
        return doing;
    }

    /** 只标记了「进行中」的子任务：父任务没标记时，在悬浮窗里单独显示它。 */
    static List<ReminderSettings.Rule> standaloneInProgressSubtasks(Context context,
                                                                    long dayStart) {
        List<Integer> doingIds = TaskProgress.ids(context, dayStart);
        Set<Integer> todayTaskIds = new HashSet<>();
        for (ReminderSettings.Rule task : Tasks.today(context)) todayTaskIds.add(task.id);
        List<ReminderSettings.Rule> result = new ArrayList<>();
        for (int id : doingIds) {
            ReminderSettings.Rule sub = ReminderSettings.ruleById(context, id);
            if (sub == null || !sub.isSubtaskModule()) continue;
            int parentId = Subtasks.parentIdOf(sub);
            if (parentId <= 0 || !todayTaskIds.contains(parentId)) continue;
            if (doingIds.contains(parentId)) continue;
            ReminderSettings.Rule parent = ReminderSettings.ruleById(context, parentId);
            if (parent == null || !parent.isTaskModule()) continue;
            if (ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK,
                    parent.title, dayStart)) continue;
            if (Subtasks.doneToday(context, parentId, sub.title, dayStart)) continue;
            result.add(sub);
        }
        return result;
    }

    private LinearLayout miniTaskLine(final ReminderSettings.Rule task) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(buildCheckBox("完成 " + task.title, v -> completeTaskRule(task)),
                new LinearLayout.LayoutParams(dp(14), dp(14)));
        // 收起态和展开态用同一个字号，避免展开后突然变大
        TextView name = FormKit.text(viewContext, task.title, 11, UiPalette.INK, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setMaxWidth(dp(150));
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
        nameParams.leftMargin = dp(6);
        line.addView(name, nameParams);
        line.setOnClickListener(v -> toggleExpand());
        return line;
    }

    private void appendMiniSubtasks(LinearLayout box, int parentId, long dayStart) {
        List<ReminderSettings.Rule> subs = Subtasks.of(this, parentId);
        if (subs.isEmpty()) return;
        for (final ReminderSettings.Rule sub : subs) {
            final boolean done = Subtasks.doneToday(this, parentId, sub.title, dayStart);
            final boolean doing = !done && TaskProgress.isInProgress(this, sub.id, dayStart);
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(dp(20), dp(1), 0, dp(1));
            line.addView(buildCheckBox("完成 " + sub.title, done,
                            v -> completeSubtask(parentId, sub)),
                    new LinearLayout.LayoutParams(dp(12), dp(12)));
            TextView name = FormKit.text(viewContext, sub.title, 10,
                    done ? UiPalette.MUTED : UiPalette.INK, false);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setMaxWidth(dp(140));
            if (done) name.setPaintFlags(name.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
            nameParams.leftMargin = dp(5);
            line.addView(name, nameParams);
            if (doing) {
                TextView tag = FormKit.text(viewContext, "进行中", 8,
                        UiPalette.ACCENT, true);
                tag.setPadding(dp(4), 0, 0, 0);
                line.addView(tag);
            }
            line.setOnClickListener(v -> toggleExpand());
            line.setOnLongClickListener(v -> {
                showSubtaskStatusMenu(parentId, sub, dayStart);
                return true;
            });
            box.addView(line, new LinearLayout.LayoutParams(-2, -2));
        }
    }

    private LinearLayout miniSubtaskLine(final ReminderSettings.Rule sub, long dayStart) {
        final int parentId = Subtasks.parentIdOf(sub);
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(buildCheckBox("完成子任务 " + sub.title,
                        v -> completeSubtask(parentId, sub)),
                new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView name = FormKit.text(viewContext, "↳ " + sub.title, 10,
                UiPalette.INK, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setMaxWidth(dp(150));
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
        nameParams.leftMargin = dp(6);
        line.addView(name, nameParams);
        TextView tag = FormKit.text(viewContext, "进行中", 8, UiPalette.ACCENT, true);
        tag.setPadding(dp(4), 0, 0, 0);
        line.addView(tag);
        line.setOnClickListener(v -> toggleExpand());
        line.setOnLongClickListener(v -> {
            showSubtaskStatusMenu(parentId, sub, dayStart);
            return true;
        });
        return line;
    }

    /** 统一样式的方框，点一下执行 onClick。 */
    private TextView buildCheckBox(String description, View.OnClickListener onClick) {
        return buildCheckBox(description, false, onClick);
    }

    /** 带完成态的方框：打完勾就是实心主色 + 对勾。 */
    private TextView buildCheckBox(String description, boolean done, View.OnClickListener onClick) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(4));
        shape.setColor(done ? UiPalette.ACCENT : Color.TRANSPARENT);
        if (!done) shape.setStroke(dp(1), UiPalette.DISABLED);
        TextView box = FormKit.text(viewContext, done ? "✓" : "", 9,
                done ? Color.WHITE : UiPalette.DISABLED, true);
        box.setGravity(Gravity.CENTER);
        box.setBackground(shape);
        box.setContentDescription(description);
        box.setOnClickListener(onClick);
        return box;
    }

    /** 槽位任务的方框，点一下算完成（实时读槽位，防连点错乱）。 */
    private TextView buildSlotCheckBox(final FocusStore.TaskSlot slot) {
        return buildCheckBox("完成 " + (slot.title.isEmpty() ? "这个任务" : slot.title), v -> {
            FocusStore.TaskSlot currentSlot = slotOf(slot.slotKey);
            if (currentSlot != null && !currentSlot.isEmpty()) {
                completeSlot(slot.slotKey);
            }
        });
    }

    /** 在悬浮窗里直接勾掉一个槽位。 */
    private void completeSlot(String slotKey) {
        FocusStore.TaskSlot slot = slotOf(slotKey);
        if (slot == null || slot.isEmpty()) return;

        long now = System.currentTimeMillis();
        ReminderRecord.finish(this, java.util.UUID.randomUUID().toString(), slot.title,
                ReminderRecord.KIND_DONE, slot.startedAt > 0 ? slot.startedAt : now, now,
                "悬浮窗完成", ReminderSettings.MODULE_TASK);

        if (slot.ruleId >= 0) {
            long dayStart = ReminderRecord.dayStart(now);
            ReminderSettings.Rule rule = ReminderSettings.ruleById(this, slot.ruleId);
            if (rule != null) {
                for (ReminderSettings.Rule sub : Subtasks.of(this, slot.ruleId)) {
                    if (!Subtasks.doneToday(this, slot.ruleId, sub.title, dayStart)) {
                        Subtasks.toggleQuiet(this, slot.ruleId, sub.title, false, dayStart);
                    }
                }
                ReminderSettings.markCompleted(this, slot.ruleId, Math.max(1, rule.dailyTarget));
            }
        }

        FocusStore.clearSlot(this, slotKey);
        Toast.makeText(this, "「" + slot.title + "」做完了", Toast.LENGTH_SHORT).show();
        render();
    }

    private FocusStore.TaskSlot slotOf(String slotKey) {
        if (FocusStore.KEY_MAIN.equals(slotKey)) return FocusStore.getMain(this);
        if (FocusStore.KEY_SUB1.equals(slotKey)) return FocusStore.getSub1(this);
        return FocusStore.getSub2(this);
    }

    /** 展开态任务区：槽位任务 + 今日待办 + 微习惯，可滑动，勾掉即消失。 */
    private void fillSlotStatus() {
        if (slotBox == null) return;
        slotBox.clearFocus();
        slotBox.removeAllViewsInLayout();
        if (boardTab == 0) {
            fillTaskBoard();
            return;
        }
        if (boardTab == 1) {
            fillChest();
            return;
        }
        if (boardTab == 2) {
            fillReview();
            return;
        }
        if (boardTab == 3) {
            fillCopyBoard();
            return;
        }
    }

    /** 顶部分区切换片。 */
    private void fillTabBar() {
        if (tabBar == null) return;
        tabBar.clearFocus();
        tabBar.removeAllViewsInLayout();
        if (!tabsRevealed) {
            tabBar.setVisibility(View.GONE);
            if (tabDivider != null) tabDivider.setVisibility(View.GONE);
            return;
        }
        tabBar.setVisibility(View.VISIBLE);
        if (tabDivider != null) tabDivider.setVisibility(View.VISIBLE);
        String[] names = {"宝箱", "复盘", "复制"};
        final int[] targets = {1, 2, 3};
        for (int i = 0; i < names.length; i++) {
            final int index = targets[i];
            boolean active = boardTab == index;
            TextView chip = FormKit.text(viewContext, names[i], 10,
                    active ? Color.WHITE : UiPalette.MUTED, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(6), dp(4), dp(6), dp(4));
            chip.setBackground(FormKit.round(this,
                    active ? UiPalette.ACCENT : UiPalette.PALE, 9));
            chip.setContentDescription("切换到" + names[i]);
            chip.setOnClickListener(v -> {
                if (boardTab == index) return;
                boardTab = index;
                render();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) params.leftMargin = dp(4);
            tabBar.addView(chip, params);
        }
    }

    /** 任务分区：上面分类标签，下面今日任务 + 微习惯，能直接勾、直接加。 */
    private void fillTaskBoard() {
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<TaskCategories.Category> cats = TaskCategories.all(this);
        java.util.Set<Integer> catIds = new java.util.HashSet<>();
        for (TaskCategories.Category cat : cats) catIds.add(cat.id);
        if (bubbleCategoryFilter >= 0 && !catIds.contains(bubbleCategoryFilter)) {
            bubbleCategoryFilter = -2;
        }
        boolean onlyHabits = bubbleCategoryFilter == -3;
        boolean showHabits = bubbleCategoryFilter == -2 || onlyHabits;

        List<ReminderSettings.Rule> pending = new ArrayList<>();
        List<ReminderSettings.Rule> doing = new ArrayList<>();
        List<Integer> ideaIds = FocusStore.ideaRuleIds(this);
        List<Integer> doingIds = TaskProgress.ids(this, dayStart);
        if (!onlyHabits) {
            for (ReminderSettings.Rule task : Tasks.today(this)) {
                if (ideaIds.contains(task.id)) continue;
                if (ReminderRecord.completedOn(this, ReminderSettings.MODULE_TASK, task.title, dayStart)) continue;
                int catId = catIds.contains(task.categoryId) ? task.categoryId : 0;
                if (bubbleCategoryFilter >= 0 && catId != bubbleCategoryFilter) continue;
                if (doingIds.contains(task.id)) doing.add(task);
                else pending.add(task);
            }
        }
        List<Habits.Habit> habits = new ArrayList<>();
        if (showHabits) {
            for (Habits.Habit habit : Habits.todayScheduled(this)) {
                if (!Habits.isCompletedToday(this, habit.id, dayStart)) habits.add(habit);
            }
        }
        List<ReminderSettings.Rule> standaloneSubs = new ArrayList<>();
        if (!onlyHabits) {
            for (ReminderSettings.Rule sub : standaloneInProgressSubtasks(this, dayStart)) {
                int parentId = Subtasks.parentIdOf(sub);
                ReminderSettings.Rule parent = ReminderSettings.ruleById(this, parentId);
                if (parent == null || ideaIds.contains(parentId)) continue;
                int catId = catIds.contains(parent.categoryId) ? parent.categoryId : 0;
                if (bubbleCategoryFilter >= 0 && catId != bubbleCategoryFilter) continue;
                standaloneSubs.add(sub);
            }
        }

        slotBox.addView(buildTaskCategoryNav(cats), new LinearLayout.LayoutParams(-1, -2));

        if (pending.isEmpty() && habits.isEmpty() && doing.isEmpty() && standaloneSubs.isEmpty()) {
            String emptyText = bubbleCategoryFilter == -3 ? "今天没有微习惯"
                    : bubbleCategoryFilter >= 0 ? "这个分类今天没有任务" : "今天都做完了";
            TextView empty = FormKit.text(viewContext, emptyText, 11, UiPalette.MUTED, false);
            empty.setPadding(0, dp(4), 0, dp(4));
            slotBox.addView(empty);
        }
        if (!doing.isEmpty() || !standaloneSubs.isEmpty()) {
            slotBox.addView(buildBoardSectionLabel("正在做"));
            for (final ReminderSettings.Rule task : doing) {
                View rowView = buildTaskBoardRow(task.title, task.id, true,
                        v -> completeTaskRule(task));
                rowView.setOnLongClickListener(v -> {
                    showTaskStatusMenu(task);
                    return true;
                });
                slotBox.addView(rowView);
                View subs = buildSubtaskBlock(task.id, dayStart);
                if (subs != null) slotBox.addView(subs);
            }
            for (final ReminderSettings.Rule sub : standaloneSubs) {
                final int parentId = Subtasks.parentIdOf(sub);
                View rowView = buildTaskBoardRow("↳ " + sub.title, sub.id, true,
                        v -> completeSubtask(parentId, sub));
                rowView.setContentDescription("子任务 " + sub.title + "，进行中");
                rowView.setOnLongClickListener(v -> {
                    showSubtaskStatusMenu(parentId, sub, dayStart);
                    return true;
                });
                slotBox.addView(rowView);
            }
        }
        if (!pending.isEmpty()) {
            if (!doing.isEmpty() || !standaloneSubs.isEmpty())
                slotBox.addView(buildBoardSectionLabel("其他任务"));
            else slotBox.addView(buildBoardSectionLabel("任务"));
            for (final ReminderSettings.Rule task : pending) {
                View rowView = buildTaskBoardRow(task.title, task.id, v -> completeTaskRule(task));
                rowView.setOnLongClickListener(v -> {
                    showTaskStatusMenu(task);
                    return true;
                });
                slotBox.addView(rowView);
                View subs = buildSubtaskBlock(task.id, dayStart);
                if (subs != null) slotBox.addView(subs);
            }
        }
        if (!habits.isEmpty()) {
            if (!onlyHabits) slotBox.addView(buildBoardSectionLabel("微习惯"));
            for (final Habits.Habit habit : habits) {
                slotBox.addView(buildTaskBoardRow(habit.title, Habits.parentId(habit.id),
                        v -> completeHabit(habit)));
            }
        }

        slotBox.addView(buildTaskInputRow(), new LinearLayout.LayoutParams(-1, -2));
    }

    /** 任务分区顶部的分类标签：总览 / 微习惯 / 各个分类。 */
    private View buildTaskCategoryNav(List<TaskCategories.Category> cats) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(buildTaskCategoryChip("总览", -2, UiPalette.ACCENT, UiPalette.SOFT));
        row.addView(buildTaskCategoryChip("微习惯", -3, 0xffa56bff, UiPalette.habitCard()));
        for (TaskCategories.Category cat : cats) {
            int kind = cat.colorKind();
            row.addView(buildTaskCategoryChip(cat.name, cat.id,
                    UiPalette.categoryInk(kind), UiPalette.categoryTint(kind)));
        }
        scroll.addView(row, new HorizontalScrollView.LayoutParams(-2, -2));
        return scroll;
    }

    private TextView buildTaskCategoryChip(String label, int id, int ink, int fill) {
        boolean selected = bubbleCategoryFilter == id;
        TextView chip = FormKit.text(viewContext, label, 10,
                selected ? ink : UiPalette.MUTED, selected);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(7), dp(4), dp(7), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(9));
        bg.setColor(fill);
        if (selected) bg.setStroke(dp(1), ink);
        chip.setBackground(bg);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.rightMargin = dp(5);
        chip.setLayoutParams(params);
        chip.setOnClickListener(v -> {
            if (bubbleCategoryFilter == id) return;
            bubbleCategoryFilter = id;
            render();
        });
        return chip;
    }

    private View buildBoardSectionLabel(String label) {
        TextView view = FormKit.text(viewContext, label, 10, UiPalette.MUTED, true);
        view.setPadding(dp(2), dp(8), dp(2), dp(3));
        return view;
    }

    private View buildTaskBoardRow(String title, final int ruleId, View.OnClickListener onCheck) {
        return buildTaskBoardRow(title, ruleId, false, onCheck);
    }

    /** 任务行；inProgress=true 时在名字后面带一个「进行中」小标。 */
    private View buildTaskBoardRow(String title, final int ruleId, boolean inProgress,
                                   View.OnClickListener onCheck) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));

        row.addView(buildCheckBox("完成 " + title, onCheck),
                new LinearLayout.LayoutParams(dp(15), dp(15)));

        TextView name = FormKit.text(viewContext, title, 11, UiPalette.INK, false);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.leftMargin = dp(7);
        row.addView(name, nameParams);

        if (inProgress) {
            TextView tag = FormKit.text(viewContext, "进行中", 9,
                    Color.WHITE, true);
            tag.setGravity(Gravity.CENTER);
            tag.setPadding(dp(6), dp(1), dp(6), dp(1));
            tag.setBackground(FormKit.round(this, UiPalette.ACCENT, 7));
            row.addView(tag);
        }
        return row;
    }

    /** 悬浮窗里长按任务行：改状态（进行中 / 已完成）。 */
    private void showTaskStatusMenu(final ReminderSettings.Rule task) {
        final long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        final boolean doing = TaskProgress.isInProgress(this, task.id, dayStart);
        String[] items = {doing ? "取消进行中" : "设为进行中", "标记完成"};
        AlertDialog dialog = new AlertDialog.Builder(this,
                android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(task.title.isEmpty() ? "未命名任务" : task.title)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        TaskProgress.set(this, task.id, dayStart, !doing);
                        Toast.makeText(this, doing ? "已取消进行中" : "已设为进行中",
                                Toast.LENGTH_SHORT).show();
                        render();
                    } else {
                        completeTaskRule(task);
                    }
                })
                .create();
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            // 服务里弹对话框必须改成悬浮窗类型，否则 BadTokenException
            window.setType(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE);
        }
        try {
            dialog.show();
        } catch (RuntimeException ignored) { }
    }

    /** 悬浮窗里长按子任务：标记进行中或完成。 */
    private void showSubtaskStatusMenu(final int parentId,
                                       final ReminderSettings.Rule sub,
                                       final long dayStart) {
        final boolean doing = TaskProgress.isInProgress(this, sub.id, dayStart);
        final boolean done = Subtasks.doneToday(this, parentId, sub.title, dayStart);
        String[] items = {doing ? "取消进行中" : "设为进行中",
                done ? "取消完成" : "标记完成"};
        AlertDialog dialog = new AlertDialog.Builder(this,
                android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(sub.title)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        boolean next = !TaskProgress.isInProgress(this, sub.id, dayStart);
                        TaskProgress.set(this, sub.id, dayStart, next);
                        Toast.makeText(this, next ? "子任务已设为进行中" : "已取消进行中",
                                Toast.LENGTH_SHORT).show();
                        render();
                    } else if (done) {
                        Subtasks.toggle(this, parentId, sub.title, true, dayStart);
                        render();
                    } else {
                        completeSubtask(parentId, sub);
                    }
                })
                .create();
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setType(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE);
        }
        try {
            dialog.show();
        } catch (RuntimeException ignored) { }
    }

    /** 最后完成的任务（用于撤回） */
    private ReminderSettings.Rule lastCompletedRule;
    private long lastCompletedDayStart;

    /** 显示带撤回按钮的 Toast */
    private void showUndoToast(String message, final ReminderSettings.Rule rule) {
        final android.widget.Toast toast = new android.widget.Toast(this);
        android.widget.LinearLayout layout = new android.widget.LinearLayout(this);
        layout.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        layout.setPadding(dp(16), dp(10), dp(16), dp(10));
        layout.setBackground(FormKit.round(this, Color.parseColor("#333333"), 12));

        android.widget.TextView text = new android.widget.TextView(this);
        text.setText(message);
        text.setTextColor(Color.WHITE);
        text.setTextSize(13);
        layout.addView(text, new android.widget.LinearLayout.LayoutParams(-2, -2));

        android.widget.TextView undo = new android.widget.TextView(this);
        undo.setText(" 撤回");
        undo.setTextColor(UiPalette.ACCENT);
        undo.setTextSize(13);
        undo.setPadding(dp(8), 0, 0, 0);
        undo.setOnClickListener(v -> {
            undoTask(rule);
            toast.cancel();
        });
        layout.addView(undo, new android.widget.LinearLayout.LayoutParams(-2, -2));

        toast.setView(layout);
        toast.setDuration(android.widget.Toast.LENGTH_LONG);
        toast.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dp(80));
        toast.show();
    }

    /** 把某条设成「现在做」后，露一条撤回；点别处或超时就收起。 */
    private void showSetCurrentUndo(String title, FocusStore.TaskSlot previous) {
        undoPreviousMain = previous;
        if (undoBar == null || undoText == null) return;
        undoText.setText("已设为现在：" + title);
        undoBar.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideUndoRunnable);
        handler.postDelayed(hideUndoRunnable, 8000L);
    }

    private void hideUndoBanner() {
        handler.removeCallbacks(hideUndoRunnable);
        if (undoBar != null) undoBar.setVisibility(View.GONE);
        undoPreviousMain = null;
    }

    private void undoSetCurrent() {
        FocusStore.TaskSlot previous = undoPreviousMain;
        hideUndoBanner();
        if (previous == null || previous.isEmpty()) {
            FocusStore.clearSlot(this, FocusStore.KEY_MAIN);
        } else {
            FocusStore.setMain(this, previous.title, previous.ruleId, previous.targetSeconds);
            if (previous.isRunning()) FocusStore.startSlot(this, FocusStore.KEY_MAIN);
        }
        Toast.makeText(this, "已撤回", Toast.LENGTH_SHORT).show();
        render();
    }

    /** 撤回完成的任务 */
    private void undoTask(ReminderSettings.Rule rule) {
        if (rule == null) return;
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        ReminderRecord.deleteCompletion(this, ReminderSettings.MODULE_TASK, rule.title, dayStart);
        ReminderSettings.unmarkCompleted(this, rule.id);
        Toast.makeText(this, "已撤回", Toast.LENGTH_SHORT).show();
        render();
    }

    /** 悬浮窗勾掉一条子任务；最后一步会自动完成父任务，顺便清掉进行中标记。 */
    private void completeSubtask(int parentId, ReminderSettings.Rule sub) {
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        if (Subtasks.doneToday(this, parentId, sub.title, dayStart)) return;
        Subtasks.toggle(this, parentId, sub.title, false, dayStart);
        TaskProgress.clear(this, sub.id, dayStart);
        if (Subtasks.allCompleted(this, parentId, dayStart)) {
            TaskProgress.clear(this, parentId, dayStart);
            clearSubtaskProgress(parentId, dayStart);
            clearSlotsForTask(parentId);
        }
        render();
    }

    private void clearSubtaskProgress(int parentId, long dayStart) {
        for (ReminderSettings.Rule sub : Subtasks.of(this, parentId)) {
            TaskProgress.clear(this, sub.id, dayStart);
        }
    }

    private void clearSlotsForTask(int taskId) {
        for (String key : new String[]{FocusStore.KEY_MAIN, FocusStore.KEY_SUB1, FocusStore.KEY_SUB2}) {
            FocusStore.TaskSlot slot = slotOf(key);
            if (!slot.isEmpty() && slot.ruleId == taskId) {
                FocusStore.clearSlot(this, key);
            }
        }
    }

    /** 悬浮窗勾掉一条任务，顺带把子任务和它占的槽位一起处理。 */
    private void completeTaskRule(ReminderSettings.Rule task) {
        long now = System.currentTimeMillis();
        long dayStart = ReminderRecord.dayStart(now);
        if (ReminderRecord.completedOn(this, ReminderSettings.MODULE_TASK, task.title, dayStart)) return;

        for (ReminderSettings.Rule sub : Subtasks.of(this, task.id)) {
            if (!Subtasks.doneToday(this, task.id, sub.title, dayStart)) {
                Subtasks.toggleQuiet(this, task.id, sub.title, false, dayStart);
            }
        }
        ReminderRecord.finish(this, java.util.UUID.randomUUID().toString(), task.title,
                ReminderRecord.KIND_DONE, now, now, "悬浮窗完成", ReminderSettings.MODULE_TASK);
        ReminderSettings.markCompleted(this, task.id, Math.max(1, task.dailyTarget));
        TaskProgress.clear(this, task.id, dayStart);
        clearSubtaskProgress(task.id, dayStart);
        clearSlotsForTask(task.id);

        // 记录最后完成的任务，用于撤回
        lastCompletedRule = task;
        lastCompletedDayStart = dayStart;

        // 显示带撤回按钮的 Toast
        showUndoToast("任务已完成", task);
        render();
    }

    /** 悬浮窗给微习惯打卡。 */
    private void completeHabit(Habits.Habit habit) {
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        if (Habits.isCompletedToday(this, habit.id, dayStart)) return;
        Habits.toggleCompletion(this, habit.id, dayStart, true);
        render();
    }

    /** 任务分区底部的一行输入，直接建一条今日任务。 */
    private View buildTaskInputRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = dp(6);
        row.setLayoutParams(rowParams);

        taskDraft = liveText(taskInput, taskDraft);
        taskInput = new EditText(viewContext);
        taskInput.setHint("加一个任务");
        taskInput.setTextSize(12);
        taskInput.setSingleLine(true);
        taskInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        taskInput.setInputType(InputType.TYPE_CLASS_TEXT);
        taskInput.setTextColor(UiPalette.INK);
        taskInput.setHintTextColor(UiPalette.MUTED);
        taskInput.setPadding(dp(8), dp(6), dp(8), dp(6));
        taskInput.setBackground(UiPalette.inputBackground(this, UiPalette.PALE, 10));
        taskInput.setText(taskDraft);
        if (!taskDraft.isEmpty()) taskInput.setSelection(taskDraft.length());
        taskInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) grabWindowFocus();
            else onInputBlur();
        });
        taskInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitTaskItem();
                return true;
            }
            return false;
        });
        row.addView(taskInput, new LinearLayout.LayoutParams(0, dp(34), 1f));

        TextView plus = FormKit.text(viewContext, "＋", 15, Color.WHITE, true);
        plus.setGravity(Gravity.CENTER);
        plus.setBackground(FormKit.round(this, UiPalette.ACCENT, 9));
        plus.setOnClickListener(v -> submitTaskItem());
        LinearLayout.LayoutParams plusParams = new LinearLayout.LayoutParams(dp(34), dp(34));
        plusParams.leftMargin = dp(6);
        row.addView(plus, plusParams);
        return row;
    }

    private void submitTaskItem() {
        String text = taskInput == null ? "" : taskInput.getText().toString().trim();
        if (text.isEmpty()) {
            dropWindowFocus();
            return;
        }
        ArrayList<Integer> points = new ArrayList<>();
        points.add(9 * 3600);
        ReminderSettings.Rule rule = ReminderSettings.Rule.withSpecificTimes(
                        ReminderSettings.nextRuleId(this), text, 9 * 60, 9 * 60, 24 * 3600,
                        points, 1, true, false)
                .withModule(ReminderSettings.MODULE_TASK);
        ReminderSettings.upsertRule(this, rule);
        taskDraft = "";
        taskInput.setText("");
        dropWindowFocus();
        render();
    }

    /** 宝箱：和宝箱页同一份数据（BoardStore），任务能直接勾，随手记只读。 */
    private void fillChest() {
        List<BoardStore.Item> pending = new ArrayList<>();
        List<BoardStore.Item> finished = new ArrayList<>();
        for (BoardStore.Item item : BoardStore.load(this)) {
            if (item.type == BoardStore.TYPE_TASK && item.done) finished.add(item);
            else pending.add(item);
        }

        if (pending.isEmpty() && finished.isEmpty()) {
            TextView empty = FormKit.text(viewContext, "宝箱是空的", 11, UiPalette.MUTED, false);
            empty.setPadding(0, dp(4), 0, dp(4));
            slotBox.addView(empty);
        } else {
            if (pending.isEmpty()) {
                TextView doneAll = FormKit.text(viewContext, "都做完了", 11, UiPalette.MUTED, false);
                doneAll.setPadding(0, dp(4), 0, dp(4));
                slotBox.addView(doneAll);
            } else {
                LinearLayout head = new LinearLayout(this);
                head.setGravity(Gravity.CENTER_VERTICAL);
                head.setPadding(0, dp(4), 0, dp(2));
                head.addView(FormKit.text(viewContext,
                        (boardPendingOpen ? "待处理 " + pending.size() + " ⌃"
                                : "待处理 " + pending.size() + " ⌄"),
                        10, UiPalette.MUTED, true), new LinearLayout.LayoutParams(0, -2, 1f));
                head.setOnClickListener(v -> {
                    boardPendingOpen = !boardPendingOpen;
                    render();
                });
                slotBox.addView(head);
                if (boardPendingOpen) {
                    for (BoardStore.Item item : pending) {
                        slotBox.addView(buildChestBlock(item));
                    }
                }
            }

            // 已完成收进底部折叠，不占主列表
            if (!finished.isEmpty()) {
                LinearLayout head = new LinearLayout(this);
                head.setGravity(Gravity.CENTER_VERTICAL);
                head.setPadding(0, dp(4), 0, dp(2));
                head.addView(FormKit.text(viewContext,
                        (boardDoneOpen ? "已完成 ⌃" : "已完成 ⌄"),
                        10, UiPalette.MUTED, true), new LinearLayout.LayoutParams(0, -2, 1f));
                head.setOnClickListener(v -> {
                    boardDoneOpen = !boardDoneOpen;
                    render();
                });
                slotBox.addView(head);
                if (boardDoneOpen) {
                    for (BoardStore.Item item : finished) {
                        slotBox.addView(buildChestBlock(item));
                    }
                }
            }
        }

        slotBox.addView(buildBoardInputRow(), new LinearLayout.LayoutParams(-1, -2));
    }

    /** 复盘分区：今天记的一条一条（时间蓝字小字） + 底下接着写。 */
    private void fillReview() {
        final String note = ReviewStore.read(this);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(FormKit.text(viewContext, "今天 · 复盘", 10, UiPalette.MUTED, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        TextView copy = FormKit.text(viewContext, "复制", 10, UiPalette.ACCENT, true);
        copy.setPadding(dp(6), dp(4), dp(2), dp(4));
        copy.setContentDescription("复制今天的复盘");
        copy.setOnClickListener(v -> ReviewDialogs.copyToday(this));
        head.addView(copy);
        slotBox.addView(head, new LinearLayout.LayoutParams(-1, -2));

        List<ReviewStore.Entry> entries = ReviewStore.today(this);
        if (entries.isEmpty()) {
            TextView empty = FormKit.text(viewContext, "今天还没写。", 11, UiPalette.MUTED, false);
            empty.setPadding(0, dp(4), 0, dp(2));
            slotBox.addView(empty);
        } else {
            // 地方小，最多摆最近 5 条，长按进复盘页改
            int from = Math.max(0, entries.size() - 5);
            for (int i = from; i < entries.size(); i++) {
                ReviewStore.Entry entry = entries.get(i);
                LinearLayout line = new LinearLayout(this);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(0, dp(4), 0, 0);
                line.setContentDescription("复盘记录，长按打开复盘页");
                if (entry.at > 0) {
                    TextView time = FormKit.text(viewContext, ReviewStore.clock(entry.at), 9,
                            REVIEW_TIME_INK, true);
                    LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
                    timeParams.rightMargin = dp(6);
                    line.addView(time, timeParams);
                }
                TextView text = FormKit.text(viewContext, entry.text, 11, UiPalette.INK, false);
                text.setMaxLines(2);
                text.setEllipsize(TextUtils.TruncateAt.END);
                line.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
                line.setOnLongClickListener(v -> {
                    openCurrentTab();
                    return true;
                });
                slotBox.addView(line, new LinearLayout.LayoutParams(-1, -2));
            }
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = dp(6);
        row.setLayoutParams(rowParams);

        reviewDraft = liveText(reviewInput, reviewDraft);
        reviewInput = new EditText(viewContext);
        reviewInput.setHint(entries.isEmpty() ? "写一句今天" : "接着写");
        reviewInput.setTextSize(12);
        reviewInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        reviewInput.setTextColor(UiPalette.INK);
        reviewInput.setHintTextColor(UiPalette.MUTED);
        reviewInput.setPadding(dp(8), dp(6), dp(8), dp(6));
        reviewInput.setBackground(UiPalette.inputBackground(this, UiPalette.PALE, 10));
        reviewInput.setText(reviewDraft);
        if (!reviewDraft.isEmpty()) reviewInput.setSelection(reviewDraft.length());
        reviewInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) grabWindowFocus();
            else onInputBlur();
        });
        reviewInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitReview();
                return true;
            }
            return false;
        });
        row.addView(reviewInput, new LinearLayout.LayoutParams(0, dp(36), 1f));

        TextView plus = FormKit.text(viewContext, "＋", 16, Color.WHITE, true);
        plus.setGravity(Gravity.CENTER);
        plus.setBackground(FormKit.round(this, UiPalette.ACCENT, 10));
        plus.setOnClickListener(v -> submitReview());
        LinearLayout.LayoutParams plusParams = new LinearLayout.LayoutParams(dp(36), dp(36));
        plusParams.leftMargin = dp(6);
        row.addView(plus, plusParams);
        slotBox.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    /** 独立的复制板块：常用语句只负责保存和复制，不和复盘输入混在一起。 */
    private void fillCopyBoard() {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(FormKit.text(viewContext, "可复制的语句", 10, UiPalette.MUTED, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        TextView add = FormKit.text(viewContext, "＋", 17, UiPalette.ACCENT, true);
        add.setGravity(Gravity.CENTER);
        add.setContentDescription("添加可复制语句");
        add.setOnClickListener(v -> addCopyPhrase());
        head.addView(add, new LinearLayout.LayoutParams(dp(30), dp(28)));
        slotBox.addView(head, new LinearLayout.LayoutParams(-1, -2));

        List<String> phrases = ReviewStore.copyPhrases(this);
        if (phrases.isEmpty()) {
            TextView empty = FormKit.text(viewContext, "点右侧＋添加语句", 11, UiPalette.MUTED, false);
            empty.setPadding(0, dp(8), 0, dp(4));
            slotBox.addView(empty);
            return;
        }
        for (final String phrase : phrases) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(5), 0, dp(2));
            TextView text = FormKit.text(viewContext, phrase, 11, UiPalette.INK, false);
            text.setMaxLines(2);
            text.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView copy = FormKit.text(viewContext, "复制", 11, UiPalette.ACCENT, true);
            copy.setPadding(dp(8), dp(4), dp(6), dp(4));
            copy.setContentDescription("复制这句");
            copy.setOnClickListener(v -> {
                ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (manager != null) manager.setPrimaryClip(ClipData.newPlainText("可复制语句", phrase));
                Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
            });
            row.addView(copy, new LinearLayout.LayoutParams(-2, -2));
            TextView del = FormKit.text(viewContext, "删除", 11, UiPalette.WARN, true);
            del.setPadding(dp(4), dp(4), 0, dp(4));
            del.setContentDescription("删除这句");
            del.setOnClickListener(v -> confirmRemovePhrase(phrase));
            row.addView(del, new LinearLayout.LayoutParams(-2, -2));
            row.setOnLongClickListener(v -> {
                confirmRemovePhrase(phrase);
                return true;
            });
            slotBox.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    /**
     * Service 里弹 AlertDialog 必须挂到悬浮窗 token 上，
     * 直接用 Service 当 Context 会抛 BadTokenException（表现就是点＋闪退）。
     */
    private void showServiceDialog(AlertDialog dialog) {
        if (dialog.getWindow() != null) {
            dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        }
        FormKit.showStyled(this, dialog);
    }

    /** 删除语句前先问一句，误点也不会丢。 */
    private void confirmRemovePhrase(final String phrase) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("删掉这句？")
                .setMessage(phrase)
                .setNegativeButton("留着", null)
                .setPositiveButton("删除", (d, w) -> {
                    ReviewStore.removeCopyPhrase(this, phrase);
                    render();
                    Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                })
                .create();
        showServiceDialog(dialog);
    }

    private void addCopyPhrase() {
        final EditText field = FormKit.textInput(this, "输入要保存的语句", "");
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(6), dp(20), 0);
        box.addView(field, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("添加语句")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String value = field.getText() == null ? "" : field.getText().toString().trim();
                    if (value.isEmpty()) {
                        Toast.makeText(this, "先写一句", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ReviewStore.addCopyPhrase(this, value);
                    dialog.dismiss();
                    render();
                }));
        showServiceDialog(dialog);
    }

    /** 旧的常用语对话框保留给其他入口，不再挂在复盘标题旁边。 */
    private void showReviewPhrases() {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(4), dp(20), 0);
        renderReviewPhraseRows(list);

        EditText addField = FormKit.textInput(this, "新增一句提示语", "");
        list.addView(addField, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("复盘语句")
                .setView(list)
                .setNegativeButton("关闭", null)
                .setPositiveButton("添加", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String value = addField.getText() == null ? "" : addField.getText().toString().trim();
                    if (value.isEmpty()) {
                        Toast.makeText(this, "先写一句提示语", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ReviewStore.addCopyPhrase(this, value);
                    dialog.dismiss();
                    showReviewPhrases();
                }));
        showServiceDialog(dialog);
    }

    private void renderReviewPhraseRows(LinearLayout list) {
        List<String> phrases = ReviewStore.copyPhrases(this);
        if (phrases.isEmpty()) {
            TextView empty = FormKit.text(viewContext, "还没有常用语句", 12, UiPalette.MUTED, false);
            empty.setPadding(0, dp(4), 0, dp(10));
            list.addView(empty);
            return;
        }
        for (final String phrase : phrases) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));
            TextView text = FormKit.text(viewContext, phrase, 12, UiPalette.INK, false);
            text.setMaxLines(2);
            text.setEllipsize(TextUtils.TruncateAt.END);
            text.setOnClickListener(v -> insertReviewPhrase(phrase));
            row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView copy = FormKit.text(viewContext, "复制", 11, UiPalette.ACCENT, true);
            copy.setPadding(dp(8), dp(4), 0, dp(4));
            copy.setContentDescription("复制提示语");
            copy.setOnClickListener(v -> {
                ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (manager != null) manager.setPrimaryClip(ClipData.newPlainText("复盘提示语", phrase));
                Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
            });
            row.addView(copy, new LinearLayout.LayoutParams(-2, -2));
            row.setOnLongClickListener(v -> {
                ReviewStore.removeCopyPhrase(this, phrase);
                Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                return true;
            });
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void insertReviewPhrase(String phrase) {
        if (reviewInput == null || phrase == null || phrase.isEmpty()) return;
        reviewInput.setText(phrase);
        reviewInput.setSelection(phrase.length());
        grabWindowFocus();
    }

    /** 写一句复盘：拼在今天那句后面，并把下次提醒推到明天。 */
    private void submitReview() {
        String text = reviewInput == null || reviewInput.getText() == null
                ? "" : reviewInput.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "先写一句", Toast.LENGTH_SHORT).show();
            return;
        }
        ReviewStore.add(this, text);
        ReviewStore.markDone(this, ReviewStore.RULE_ID);
        reviewDraft = "";
        reviewInput.setText("");
        dropWindowFocus();
        Toast.makeText(this, "记下了", Toast.LENGTH_SHORT).show();
        render();
    }

    /** 宝箱里的一行：任务是勾选框，随手记是灰点（只读）。 */
    private View buildChestRow(final BoardStore.Item item) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));

        boolean task = item.type == BoardStore.TYPE_TASK;
        if (task) {
            row.addView(buildCheckBox("勾掉 " + item.title, item.done,
                            v -> toggleChestItem(item)),
                    new LinearLayout.LayoutParams(dp(15), dp(15)));
        } else {
            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(UiPalette.DISABLED);
            dot.setBackground(dotBg);
            row.addView(dot, new LinearLayout.LayoutParams(dp(6), dp(6)));
        }

        TextView name = FormKit.text(viewContext, item.title, 11,
                item.done ? UiPalette.MUTED : UiPalette.INK, false);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.leftMargin = task ? dp(7) : dp(8);
        row.addView(name, nameParams);
        return row;
    }

    /** 宝箱条目 + 横着排的子任务（和任务页一样可左右滑）。 */
    private View buildChestBlock(final BoardStore.Item item) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.addView(buildChestRow(item), new LinearLayout.LayoutParams(-1, -2));
        if (item.type == BoardStore.TYPE_TASK && !item.subs.isEmpty()) {
            View flow = buildChestSubtaskFlow(item);
            if (flow != null) block.addView(flow, new LinearLayout.LayoutParams(-1, -2));
        }
        return block;
    }

    /** 宝箱子任务：横向滚动的小勾选框链，点一下切换完成。 */
    private View buildChestSubtaskFlow(final BoardStore.Item item) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(false);
        scroll.setPadding(dp(22), 0, dp(4), dp(2));
        scroll.setMinimumHeight(dp(28));

        LinearLayout flow = new LinearLayout(this);
        flow.setOrientation(LinearLayout.HORIZONTAL);
        flow.setGravity(Gravity.CENTER_VERTICAL);

        for (int i = 0; i < item.subs.size(); i++) {
            final BoardStore.Sub sub = item.subs.get(i);

            LinearLayout subBox = new LinearLayout(this);
            subBox.setOrientation(LinearLayout.HORIZONTAL);
            subBox.setGravity(Gravity.CENTER_VERTICAL);
            subBox.setMinimumHeight(dp(26));
            subBox.setPadding(dp(1), dp(2), dp(3), dp(2));

            GradientDrawable cbShape = new GradientDrawable();
            cbShape.setCornerRadius(dp(3));
            cbShape.setColor(sub.done ? UiPalette.ACCENT : Color.TRANSPARENT);
            cbShape.setStroke(dp(1), sub.done ? Color.TRANSPARENT : UiPalette.ACCENT);
            TextView cb = FormKit.text(viewContext, sub.done ? "✓" : "", 9,
                    sub.done ? Color.WHITE : UiPalette.ACCENT, true);
            cb.setGravity(Gravity.CENTER);
            cb.setBackground(cbShape);
            subBox.addView(cb, new LinearLayout.LayoutParams(dp(13), dp(13)));

            TextView subTitle = FormKit.text(viewContext, sub.title, 10,
                    sub.done ? UiPalette.MUTED : UiPalette.INK, false);
            if (sub.done) {
                subTitle.setPaintFlags(subTitle.getPaintFlags()
                        | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            }
            LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-2, -2);
            subParams.leftMargin = dp(4);
            subBox.addView(subTitle, subParams);

            subBox.setOnClickListener(v -> {
                BoardStore.setSubDone(FocusBubbleService.this, item.id, sub.title, !sub.done);
                render();
            });
            flow.addView(subBox, new LinearLayout.LayoutParams(-2, -2));

            if (i < item.subs.size() - 1) {
                TextView arrow = FormKit.text(viewContext, "→", 9, UiPalette.DISABLED, false);
                LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(-2, -2);
                arrowParams.leftMargin = dp(4);
                arrowParams.rightMargin = dp(4);
                flow.addView(arrow, arrowParams);
            }
        }

        scroll.addView(flow, new HorizontalScrollView.LayoutParams(-2, -2));
        return scroll;
    }

    /** 宝箱分区底部的一行输入，直接往宝箱加一条。 */
    private View buildBoardInputRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = dp(6);
        row.setLayoutParams(rowParams);

        boardDraft = liveText(boardInput, boardDraft);
        boardInput = new EditText(viewContext);
        boardInput.setHint("往宝箱放一条");
        boardInput.setTextSize(12);
        boardInput.setSingleLine(true);
        boardInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        boardInput.setInputType(InputType.TYPE_CLASS_TEXT);
        boardInput.setTextColor(UiPalette.INK);
        boardInput.setHintTextColor(UiPalette.MUTED);
        boardInput.setPadding(dp(8), dp(6), dp(8), dp(6));
        boardInput.setBackground(UiPalette.inputBackground(this, UiPalette.PALE, 10));
        boardInput.setText(boardDraft);
        if (!boardDraft.isEmpty()) boardInput.setSelection(boardDraft.length());
        boardInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) grabWindowFocus();
            else onInputBlur();
        });
        boardInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitBoardItem();
                return true;
            }
            return false;
        });
        row.addView(boardInput, new LinearLayout.LayoutParams(0, dp(34), 1f));

        TextView plus = FormKit.text(viewContext, "＋", 15, Color.WHITE, true);
        plus.setGravity(Gravity.CENTER);
        plus.setBackground(FormKit.round(this, UiPalette.ACCENT, 9));
        plus.setOnClickListener(v -> submitBoardItem());
        LinearLayout.LayoutParams plusParams = new LinearLayout.LayoutParams(dp(34), dp(34));
        plusParams.leftMargin = dp(6);
        row.addView(plus, plusParams);
        return row;
    }

    private void submitBoardItem() {
        String text = boardInput == null ? "" : boardInput.getText().toString().trim();
        if (text.isEmpty()) {
            dropWindowFocus();
            return;
        }
        BoardStore.addText(this, BoardStore.TYPE_TASK, text);
        boardDraft = "";
        boardInput.setText("");
        dropWindowFocus();
        Toast.makeText(this, "放进宝箱了", Toast.LENGTH_SHORT).show();
        render();
    }

    /** 在悬浮窗勾掉/放回一条宝箱任务，和宝箱页同一个 done 状态。 */
    private void toggleChestItem(BoardStore.Item item) {
        if (item.type != BoardStore.TYPE_TASK) return;
        boolean nowDone = !item.done;
        BoardStore.setDone(this, item.id, nowDone);
        Toast.makeText(this, nowDone ? "已完成" : "已放回宝箱", Toast.LENGTH_SHORT).show();
        render();
    }

    /** 任务下面的子任务：和 App 一样横着排、能滑动，点小方框直接勾。 */
    private View buildSubtaskBlock(int ruleId, long dayStart) {
        if (ruleId < 0) return null;
        List<ReminderSettings.Rule> subs = Subtasks.of(this, ruleId);
        if (subs.isEmpty()) return null;

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(false);
        scroll.setPadding(dp(22), dp(1), 0, dp(2));

        LinearLayout flow = new LinearLayout(this);
        flow.setOrientation(LinearLayout.HORIZONTAL);
        flow.setGravity(Gravity.CENTER_VERTICAL);

        for (int i = 0; i < subs.size(); i++) {
            final ReminderSettings.Rule sub = subs.get(i);
            final boolean subDone = Subtasks.doneToday(this, ruleId, sub.title, dayStart);
            final boolean subDoing = !subDone && TaskProgress.isInProgress(this, sub.id, dayStart);

            LinearLayout pill = new LinearLayout(this);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setPadding(dp(4), dp(2), dp(5), dp(2));

            GradientDrawable boxShape = new GradientDrawable();
            boxShape.setCornerRadius(dp(3));
            boxShape.setColor(subDone ? UiPalette.ACCENT : Color.TRANSPARENT);
            boxShape.setStroke(dp(1), subDone ? Color.TRANSPARENT : UiPalette.DISABLED);
            TextView box = FormKit.text(viewContext, subDone ? "✓" : "", 8,
                    subDone ? Color.WHITE : UiPalette.DISABLED, true);
            box.setGravity(Gravity.CENTER);
            box.setBackground(boxShape);
            pill.addView(box, new LinearLayout.LayoutParams(dp(12), dp(12)));

            TextView name = FormKit.text(viewContext, sub.title, 10,
                    subDone ? UiPalette.MUTED : UiPalette.INK, false);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
            nameParams.leftMargin = dp(5);
            pill.addView(name, nameParams);
            if (subDoing) {
                TextView tag = FormKit.text(viewContext, "进行中", 8,
                        UiPalette.ACCENT, true);
                tag.setPadding(dp(4), 0, 0, 0);
                pill.addView(tag);
            }
            pill.setContentDescription((subDone ? "已完成 " : "") + sub.title
                    + (subDoing ? " 进行中" : ""));

            pill.setOnClickListener(v -> {
                if (subDone) {
                    Subtasks.toggle(FocusBubbleService.this, ruleId, sub.title, true, dayStart);
                    render();
                } else {
                    completeSubtask(ruleId, sub);
                }
            });
            pill.setOnLongClickListener(v -> {
                showSubtaskStatusMenu(ruleId, sub, dayStart);
                return true;
            });
            flow.addView(pill, new LinearLayout.LayoutParams(-2, -2));

            if (i < subs.size() - 1) {
                TextView arrow = FormKit.text(viewContext, "→", 9, UiPalette.DISABLED, false);
                LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(-2, -2);
                arrowParams.leftMargin = dp(4);
                arrowParams.rightMargin = dp(4);
                flow.addView(arrow, arrowParams);
            }
        }
        scroll.addView(flow, new HorizontalScrollView.LayoutParams(-2, -2));
        return scroll;
    }

    private View buildSlotStatusRow(String label, final FocusStore.TaskSlot slot) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(3), 0, dp(3));

        row.addView(buildSlotCheckBox(slot), new LinearLayout.LayoutParams(dp(16), dp(16)));

        TextView labelView = FormKit.text(viewContext, label, 10, UiPalette.MUTED, true);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
        labelParams.leftMargin = dp(6);
        row.addView(labelView, labelParams);

        TextView titleView = FormKit.text(viewContext, slot.title, 11,
                slot.isRunning() ? UiPalette.ACCENT : UiPalette.INK, false);
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1f);
        titleParams.leftMargin = dp(4);
        row.addView(titleView, titleParams);

        TextView elapsedView = FormKit.text(viewContext,
                slot.isRunning() ? elapsedText(slot.startedAt) : "",
                9, UiPalette.MUTED, false);
        row.addView(elapsedView);

        row.setOnClickListener(v -> completeSlot(slot.slotKey));
        return row;
    }

    private void fillIdeas() {
        if (ideaContainer == null) return;
        ideaContainer.clearFocus();
        ideaContainer.removeAllViewsInLayout();
        if (doneBox != null) {
            doneBox.clearFocus();
            doneBox.removeAllViewsInLayout();
        }

        List<FocusStore.Idea> ideas = FocusStore.ideas(this);
        long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());

        List<FocusStore.Idea> pending = new ArrayList<>();
        List<FocusStore.Idea> finished = new ArrayList<>();
        for (FocusStore.Idea idea : ideas) {
            if (FocusStore.isIdeaDone(this, idea, ideaTitle(idea), dayStart)) {
                finished.add(idea);
            } else {
                pending.add(idea);
            }
        }
        countView.setText(pending.isEmpty() ? "" : String.valueOf(pending.size()));

        if (ideas.isEmpty()) {
            TextView empty = FormKit.text(viewContext, "还没记东西", 11, UiPalette.MUTED, false);
            empty.setPadding(0, dp(5), 0, dp(3));
            ideaContainer.addView(empty);
        } else if (pending.isEmpty()) {
            TextView empty = FormKit.text(viewContext, "都完成了", 11, UiPalette.MUTED, false);
            empty.setPadding(0, dp(5), 0, dp(3));
            ideaContainer.addView(empty);
        } else {
            for (FocusStore.Idea idea : pending) {
                ideaContainer.addView(buildIdeaRow(idea));
            }
        }

        // 已完成的想法移到底部折叠区
        if (doneBox == null || finished.isEmpty()) return;
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(4), 0, dp(2));
        head.addView(FormKit.text(viewContext,
                (doneIdeasOpen ? "已完成 ⌃" : "已完成 ⌄"),
                10, UiPalette.MUTED, true), new LinearLayout.LayoutParams(0, -2, 1f));
        head.setOnClickListener(v -> {
            doneIdeasOpen = !doneIdeasOpen;
            fillIdeas();
        });
        doneBox.addView(head);
        if (doneIdeasOpen) {
            for (FocusStore.Idea idea : finished) {
                doneBox.addView(buildIdeaRow(idea));
            }
        }
    }

    private View buildIdeaRow(final FocusStore.Idea idea) {
        final int ruleId = idea.ruleId >= 0 ? idea.ruleId : FocusStore.ensureIdeaRule(this, idea);
        final long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        final String title = ideaTitle(idea);
        final boolean done = FocusStore.isIdeaDone(this, idea, title, dayStart);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));

        // 圆形勾选框：在悬浮窗里也能直接勾掉一条
        GradientDrawable boxShape = new GradientDrawable();
        boxShape.setShape(GradientDrawable.OVAL);
        boxShape.setColor(done ? UiPalette.ACCENT : Color.TRANSPARENT);
        if (!done) boxShape.setStroke(dp(1), UiPalette.DISABLED);
        TextView box = FormKit.text(viewContext, done ? "✓" : "", 8,
                done ? Color.WHITE : UiPalette.DISABLED, true);
        box.setGravity(Gravity.CENTER);
        box.setBackground(boxShape);
        box.setContentDescription(done ? "取消完成" : "标记完成");
        row.addView(box, new LinearLayout.LayoutParams(dp(15), dp(15)));
        box.setOnClickListener(v -> toggleIdeaDone(idea, ruleId, title, dayStart));

        TextView name = FormKit.text(viewContext, title, 12,
                done ? UiPalette.MUTED : UiPalette.INK, false);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        if (done) {
            name.setPaintFlags(name.getPaintFlags()
                    | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        }
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
        nameParams.leftMargin = dp(7);
        row.addView(name, nameParams);

        if (!done) {
            TextView take = FormKit.text(viewContext, "↗", 13, UiPalette.ACCENT, true);
            take.setPadding(dp(8), 0, dp(2), 0);
            take.setContentDescription("设为现在");
            take.setOnClickListener(v -> takeIdea(idea));
            row.addView(take);
        }
        return row;
    }

    private String ideaTitle(FocusStore.Idea idea) {
        if (idea.ruleId >= 0) {
            ReminderSettings.Rule rule = ReminderSettings.ruleById(this, idea.ruleId);
            if (rule != null && !rule.title.isEmpty()) return rule.title;
        }
        return idea.title;
    }

    /** 在悬浮窗里勾掉一条想法：写和 App 内同一套完成记录。 */
    private void toggleIdeaDone(FocusStore.Idea idea, int ruleId, String title, long dayStart) {
        boolean done = FocusStore.isIdeaDone(this, idea, title, dayStart);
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
            ReminderRecord.finish(this, java.util.UUID.randomUUID().toString(), title,
                    ReminderRecord.KIND_DONE, now, now, "悬浮条勾选", ReminderSettings.MODULE_TASK);
            if (ruleId >= 0) {
                ReminderSettings.Rule rule = ReminderSettings.ruleById(this, ruleId);
                ReminderSettings.markCompleted(this, ruleId,
                        rule != null ? Math.max(1, rule.dailyTarget) : 1);
            }
        }
        render();
    }

    private void submitInput() {
        String text = ideaInput == null ? "" : ideaInput.getText().toString().trim();
        if (text.isEmpty()) {
            dropWindowFocus();
            return;
        }
        if (inputMode == 1) {
            addStep(text);
        } else {
            ReminderSettings.Rule rule = FocusStore.createTaskRule(this, text);
            FocusStore.addIdea(this, text, rule != null ? rule.id : -1);
            Toast.makeText(this, "记下了", Toast.LENGTH_SHORT).show();
        }
        ideaDraft = "";
        if (ideaInput != null) ideaInput.setText("");
        dropWindowFocus();
        setComposeOpen(false);
        render();
    }

    /** 给「正在做」这件事加一步，和 App 里的步骤是同一份数据。 */
    private void addStep(String text) {
        int ruleId = FocusStore.currentRuleId(this);
        if (ruleId < 0) {
            Toast.makeText(this, "先挑一件现在做的事", Toast.LENGTH_SHORT).show();
            return;
        }
        List<ReminderSettings.Rule> subs = Subtasks.of(this, ruleId);
        int step = subs.isEmpty() ? 0 : subs.get(subs.size() - 1).step + 1;
        Subtasks.add(this, ruleId, text, step);
        Toast.makeText(this, "加了这一步", Toast.LENGTH_SHORT).show();
    }

    private void applyInputMode() {
        if (ideaInput == null || modeView == null) return;
        boolean stepMode = inputMode == 1 && FocusStore.hasCurrent(this);
        if (!FocusStore.hasCurrent(this)) inputMode = 0;
        modeView.setText(stepMode ? "步骤" : "想法");
        modeView.setTextColor(stepMode ? UiPalette.ACCENT : UiPalette.MUTED);
        modeView.setBackground(FormKit.round(this,
                stepMode ? UiPalette.PALE : UiPalette.SOFT, 8));
        ideaInput.setHint(stepMode ? "给现在这件事加一步" : "记一件，别现在做");
    }

    /** 展开时的那一小条步骤：能勾，和主任务是同一份数据。 */
    private void fillSteps() {
        if (stepBox == null) return;
        stepBox.clearFocus();
        stepBox.removeAllViewsInLayout();

        int ruleId = FocusStore.currentRuleId(this);
        boolean has = FocusStore.hasCurrent(this) && ruleId >= 0;
        stepBox.setVisibility(has ? View.VISIBLE : View.GONE);
        if (!has) return;

        final long dayStart = ReminderRecord.dayStart(System.currentTimeMillis());
        List<ReminderSettings.Rule> subs = Subtasks.of(this, ruleId);
        int done = 0;
        for (ReminderSettings.Rule sub : subs) {
            if (Subtasks.doneToday(this, ruleId, sub.title, dayStart)) done++;
        }

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(FormKit.text(viewContext, "步骤", 11, UiPalette.MUTED, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        if (!subs.isEmpty()) {
            head.addView(FormKit.text(viewContext, done + " / " + subs.size(), 11,
                    done >= subs.size() ? UiPalette.ACCENT : UiPalette.MUTED, true));
        }
        LinearLayout.LayoutParams headParams = new LinearLayout.LayoutParams(-1, -2);
        headParams.bottomMargin = dp(3);
        stepBox.addView(head, headParams);

        if (subs.isEmpty()) {
            return;
        }

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(false);
        LinearLayout flow = new LinearLayout(this);
        flow.setOrientation(LinearLayout.HORIZONTAL);
        flow.setGravity(Gravity.CENTER_VERTICAL);

        for (int i = 0; i < subs.size(); i++) {
            final ReminderSettings.Rule sub = subs.get(i);
            final boolean subDone = Subtasks.doneToday(this, ruleId, sub.title, dayStart);

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.setMinimumHeight(dp(28));
            box.setPadding(dp(2), dp(2), dp(4), dp(2));

            GradientDrawable cbShape = new GradientDrawable();
            cbShape.setCornerRadius(dp(3));
            cbShape.setColor(subDone ? UiPalette.ACCENT : Color.TRANSPARENT);
            cbShape.setStroke(dp(1), subDone ? Color.TRANSPARENT : UiPalette.DISABLED);
            TextView cb = FormKit.text(viewContext, subDone ? "✓" : "", 9,
                    subDone ? Color.WHITE : UiPalette.DISABLED, true);
            cb.setGravity(Gravity.CENTER);
            cb.setBackground(cbShape);
            box.addView(cb, new LinearLayout.LayoutParams(dp(14), dp(14)));

            TextView name = FormKit.text(viewContext, sub.title, 12,
                    subDone ? UiPalette.MUTED : UiPalette.INK, false);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
            nameParams.leftMargin = dp(6);
            box.addView(name, nameParams);

            box.setOnClickListener(v -> {
                // 实时取状态，不用渲染时的旧值，避免连点时状态错乱
                boolean now = Subtasks.doneToday(this, ruleId, sub.title, dayStart);
                Subtasks.toggle(this, ruleId, sub.title, now, dayStart);
                render();
            });
            flow.addView(box, new LinearLayout.LayoutParams(-2, -2));

            if (i < subs.size() - 1) {
                TextView arrow = FormKit.text(viewContext, "→", 10, UiPalette.DISABLED, false);
                LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(-2, -2);
                arrowParams.leftMargin = dp(5);
                arrowParams.rightMargin = dp(5);
                flow.addView(arrow, arrowParams);
            }
        }
        scroll.addView(flow, new HorizontalScrollView.LayoutParams(-2, -2));
        stepBox.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
    }

    /** 想法变当前主任务：和 App 里一样，搬过去就不再留在想法表。 */
    private void takeIdea(FocusStore.Idea idea) {
        int ruleId = idea.ruleId >= 0 ? idea.ruleId : FocusStore.ensureIdeaRule(this, idea);
        String title = idea.title;
        if (ruleId >= 0) {
            ReminderSettings.Rule rule = ReminderSettings.ruleById(this, ruleId);
            if (rule != null && !rule.title.isEmpty()) title = rule.title;
        }
        FocusStore.setCurrent(this, title, ruleId);
        FocusStore.removeIdea(this, idea.id);
        render();
        Toast.makeText(this, "现在做：" + title, Toast.LENGTH_SHORT).show();
    }

    /** 输入需要窗口拿到焦点，平时又不能让条子抢焦点。 */
    private void grabWindowFocus() {
        if (params == null || (params.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0) return;
        params.flags = params.flags & ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        params.y = Math.min(params.y, dp(120));
        updateLayout();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        // 当前是哪个输入框就弹哪个（现在/任务/宝箱/复盘各有一个）
        android.view.View focused = card == null ? null : card.findFocus();
        if (focused == null) focused = ideaInput;
        final android.view.View target = focused;
        if (imm != null && target != null) {
            target.post(() -> imm.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT));
            // 窗口刚拿到焦点时第一次请求偶尔被系统丢掉，补一次
            target.postDelayed(() -> imm.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT), 120);
        }
    }

    private void dropWindowFocus() {
        if (params == null || (params.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            for (EditText field : new EditText[]{ideaInput, reviewInput}) {
                if (field == null) continue;
                imm.hideSoftInputFromWindow(field.getWindowToken(), 0);
                field.clearFocus();
            }
        }
        params.flags = params.flags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        updateLayout();
    }

    /** 宝箱输入框的引用。 */
    private EditText boardInput;
    /** 任务分区输入框的引用。 */
    private EditText taskInput;
    /** 复盘分区输入框的引用。 */
    private EditText reviewInput;
    /** 四个输入框里敲到一半的字，重建视图时用来恢复，不能丢。 */
    private String ideaDraft = "";
    private String taskDraft = "";
    private String boardDraft = "";
    private String reviewDraft = "";
    /** 宝箱已完成区是否展开。 */
    private boolean boardDoneOpen;
    /** 宝箱待处理列表是否展开。 */
    private boolean boardPendingOpen = true;

    /** 输入框里现在的字；视图还没建出来就用上次的草稿。 */
    private String liveText(EditText field, String draft) {
        if (field != null && field.getText() != null) return field.getText().toString();
        return draft;
    }

    /** 有输入框正在输入中（键盘弹着）。 */
    private boolean hasFocusedInput() {
        for (EditText field : new EditText[]{ideaInput, taskInput, boardInput, reviewInput}) {
            if (field != null && field.hasFocus()) return true;
        }
        return false;
    }

    /** 输入框失焦：收键盘 + 补一次重绘，把期间攒下的变化补上。 */
    private void onInputBlur() {
        dropWindowFocus();
        render();
    }

    /** 放大键：跟随当前 tab 进对应页面。 */
    private void openCurrentTab() {
        Intent intent;
        if (boardTab == 1) {
            intent = new Intent(this, BoardActivity.class);
        } else if (boardTab == 2) {
            intent = new Intent(this, ReviewReminderActivity.class);
        } else {
            // 「任务」和「复制」都进任务页
            intent = new Intent(this, TaskActivity.class);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            try {
                PendingIntent.getActivity(this, 3, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE).send();
            } catch (Exception ignored) { }
        }
    }

    private void openFocus() {
        Intent intent = new Intent(this, FocusActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            // 部分系统拦后台启动，退到 PendingIntent
            try {
                PendingIntent.getActivity(this, 2, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE).send();
            } catch (Exception ignored) { }
        }
    }

    private void detach() {
        if (peekView != null && windowManager != null) {
            try {
                windowManager.removeView(peekView);
            } catch (RuntimeException ignored) { }
        }
        peekView = null;
        peekSide = 0;
        if (card != null && windowManager != null && attached) {
            try {
                windowManager.removeView(card);
            } catch (RuntimeException ignored) { }
        }
        attached = false;
        card = null;
    }

    // ------------------------------------------------------------ 通知/工具

    private Notification buildNotice() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && manager != null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "悬浮条",
                    NotificationManager.IMPORTANCE_MIN);
            channel.setShowBadge(false);
            channel.setDescription("「现在」悬浮条运行时的常驻通知");
            manager.createNotificationChannel(channel);
        }

        Intent intent = new Intent(this, FocusActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        builder.setContentTitle("现在 · 悬浮条")
                .setContentText("点一下回到「现在」页")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setOngoing(true)
                .setContentIntent(pending);
        return builder.build();
    }

    private String elapsedText(long startedAt) {
        if (startedAt <= 0) return "";
        long minutes = (System.currentTimeMillis() - startedAt) / 60000;
        if (minutes < 1) return "刚开头";
        if (minutes < 60) return minutes + " 分钟";
        long hours = minutes / 60;
        long rest = minutes % 60;
        return rest == 0 ? hours + " 小时" : hours + " 小时 " + rest + " 分";
    }

    private int dp(float value) {
        return FormKit.dp(this, value);
    }
}
