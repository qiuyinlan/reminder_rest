package io.iftech.healthreminder;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ApplicationInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class AppPickerActivity extends Activity {
    private int GREEN = UiPalette.ACCENT;
    private int MINT_LIGHT = UiPalette.SOFT;
    private int MINT_PALE = UiPalette.PALE;
    private int INK = UiPalette.INK;
    private int MUTED = UiPalette.MUTED;
    private int LINE = UiPalette.BORDER;

    private static final class AppEntry {
        final String pkg;
        final ResolveInfo info;
        final String label;
        final Drawable.ConstantState icon;
        AppEntry(String pkg, ResolveInfo info, String label, Drawable.ConstantState icon) {
            this.pkg = pkg;
            this.info = info;
            this.label = label;
            this.icon = icon;
        }
    }

    /** 应用名与图标只向系统查一次并跨页面复用，减少重复 IPC。 */
    private static final Map<String, String> LABEL_CACHE = new HashMap<>();
    private static final Map<String, Drawable.ConstantState> ICON_CACHE = new HashMap<>();

    private final Set<String> selected = new HashSet<>();
    private final ArrayList<AppEntry> allApps = new ArrayList<>();
    private LinearLayout list;
    private TextView selectionCount;
    private EditText searchInput;
    private String query = "";
    private boolean loading = true;
    /** 0 白名单 / 1 限制应用 / 2 想多用 / 4 想少用（旧 3 兼容映射到少用）。 */
    private int pickerMode;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiPalette.applyWindow(getWindow());
        String mode = getIntent().getStringExtra("mode");
        pickerMode = "block".equals(mode) ? 1
                : "positive".equals(mode) ? 2
                : ("limited".equals(mode) || "negative".equals(mode)) ? 4 : 0;
        if (pickerMode == 1) selected.addAll(ReminderSettings.blockPackages(this));
        else if (pickerMode == 2) selected.addAll(AppControlStore.positive(this));
        else if (pickerMode == 4) selected.addAll(AppControlStore.limited(this));
        else selected.addAll(ReminderSettings.whitelist(this));
        render();
        loadAppsAsync();
    }

    private void render() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(19), dp(10), dp(19), dp(14));
        root.setBackground(UiPalette.page());
        setContentView(root);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 29, INK, false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(Color.WHITE, 14));
        back.setContentDescription("返回");
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView title = text(title(), 23, INK, true);
        title.setPadding(dp(12), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);

        LinearLayout intro = new LinearLayout(this);
        intro.setGravity(Gravity.CENTER_VERTICAL);
        intro.setPadding(dp(15), dp(14), dp(15), dp(14));
        intro.setBackground(round(MINT_LIGHT, 17));
        intro.setElevation(dp(1));
        LinearLayout.LayoutParams introParams = new LinearLayout.LayoutParams(-1, -2);
        introParams.topMargin = dp(16);
        root.addView(intro, introParams);

        TextView introIcon = text(icon(), 16, pickerMode == 4 ? 0xff444444 : GREEN, true);
        introIcon.setGravity(Gravity.CENTER);
        introIcon.setBackground(round(Color.WHITE, 13));
        LinearLayout.LayoutParams introIconParams = new LinearLayout.LayoutParams(dp(42), dp(42));
        introIconParams.rightMargin = dp(12);
        intro.addView(introIcon, introIconParams);

        LinearLayout introCopy = new LinearLayout(this);
        introCopy.setOrientation(LinearLayout.VERTICAL);
        introCopy.addView(text(headline(), 15, INK, true));
        TextView description = text(description(), 12, MUTED, false);
        description.setPadding(0, dp(4), 0, 0);
        introCopy.addView(description);
        intro.addView(introCopy, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout listHeader = new LinearLayout(this);
        listHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams listHeaderParams = new LinearLayout.LayoutParams(-1, -2);
        listHeaderParams.topMargin = dp(18);
        listHeaderParams.bottomMargin = dp(9);
        root.addView(listHeader, listHeaderParams);
        listHeader.addView(text("应用列表 · 点一下打钩", 14, INK, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView selectAll = text("全选", 11, GREEN, true);
        selectAll.setPadding(dp(8), dp(5), dp(8), dp(5));
        selectAll.setOnClickListener(v -> {
            for (AppEntry app : allApps) selected.add(app.pkg);
            renderList();
        });
        listHeader.addView(selectAll);
        TextView clearAll = text("清空", 11, MUTED, true);
        clearAll.setPadding(dp(8), dp(5), dp(2), dp(5));
        clearAll.setOnClickListener(v -> {
            selected.clear();
            renderList();
        });
        listHeader.addView(clearAll);
        selectionCount = text("已选 0 个", 11, GREEN, true);
        selectionCount.setGravity(Gravity.CENTER);
        selectionCount.setPadding(dp(10), dp(6), dp(10), dp(6));
        selectionCount.setBackground(round(MINT_PALE, 12));
        listHeader.addView(selectionCount);

        LinearLayout searchBox = new LinearLayout(this);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setPadding(dp(12), dp(2), dp(4), dp(2));
        searchBox.setBackground(round(Color.WHITE, 14));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, dp(46));
        searchParams.bottomMargin = dp(10);
        root.addView(searchBox, searchParams);

        TextView searchIcon = text("⌕", 20, MUTED, false);
        searchIcon.setPadding(0, 0, dp(8), 0);
        searchBox.addView(searchIcon);
        searchInput = new EditText(this);
        searchInput.setHint("搜索应用名称");
        searchInput.setHintTextColor(MUTED);
        searchInput.setTextColor(INK);
        searchInput.setTextSize(14);
        searchInput.setSingleLine(true);
        searchInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchInput.setBackgroundColor(Color.TRANSPARENT);
        searchInput.setPadding(0, dp(6), dp(6), dp(6));
        searchBox.addView(searchInput, new LinearLayout.LayoutParams(0, -2, 1));
        TextView clear = text("×", 20, MUTED, false);
        clear.setGravity(Gravity.CENTER);
        clear.setPadding(dp(10), 0, dp(10), 0);
        clear.setContentDescription("清空搜索");
        clear.setOnClickListener(v -> searchInput.setText(""));
        searchBox.addView(clear);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                clear.setVisibility(query.isEmpty() ? View.INVISIBLE : View.VISIBLE);
                renderList();
            }
        });
        clear.setVisibility(View.INVISIBLE);

        ScrollView listScroll = new ScrollView(this);
        listScroll.setClipToPadding(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(8), dp(4), dp(8), dp(4));
        list.setBackground(round(Color.WHITE, 17));
        list.setElevation(dp(1));
        listScroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        root.addView(listScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        renderList();

        TextView done = text("完成", 15, Color.WHITE, true);
        done.setGravity(Gravity.CENTER);
        done.setBackground(solid(GREEN, 16));
        done.setElevation(dp(1));
        done.setOnClickListener(v -> saveAndClose());
        LinearLayout.LayoutParams doneParams = new LinearLayout.LayoutParams(-1, dp(50));
        doneParams.topMargin = dp(12);
        root.addView(done, doneParams);
    }

    /** 先渲染页面显示「加载中」，再后台读应用列表，避免点击后卡在上一页。 */
    private void loadAppsAsync() {
        loading = true;
        renderList();
        new Thread(() -> {
            List<AppEntry> entries = fetchApps();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                allApps.clear();
                allApps.addAll(entries);
                loading = false;
                if (pickerMode == 1 && !hasSavedBlockSelection()) {
                    for (AppEntry app : allApps) selected.add(app.pkg);
                }
                renderList();
            });
        }, "app-picker-loader").start();
    }

    private List<AppEntry> fetchApps() {
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        PackageManager pm = getPackageManager();
        List<ResolveInfo> results = pm.queryIntentActivities(launcher, 0);
        HashSet<String> seen = new HashSet<>();
        ArrayList<ResolveInfo> resolved = new ArrayList<>();
        for (ResolveInfo info : results) {
            String pkg = info.activityInfo.packageName;
            if (!pkg.equals(getPackageName()) && seen.add(pkg)) resolved.add(info);
        }
        // Some Android builds hide launcher activities from queryIntentActivities;
        // use installed user applications as a visible fallback.
        if (resolved.isEmpty()) {
            for (ApplicationInfo info : pm.getInstalledApplications(PackageManager.GET_META_DATA)) {
                if (info.packageName.equals(getPackageName())
                        || (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                Intent launch = pm.getLaunchIntentForPackage(info.packageName);
                if (launch == null || !seen.add(info.packageName)) continue;
                ResolveInfo found = pm.resolveActivity(launch, 0);
                if (found != null) resolved.add(found);
            }
        }
        ArrayList<AppEntry> entries = new ArrayList<>(resolved.size());
        for (ResolveInfo info : resolved) {
            String pkg = info.activityInfo.packageName;
            String label = labelOf(pm, info, pkg);
            Drawable.ConstantState icon = iconOf(pm, info, pkg);
            entries.add(new AppEntry(pkg, info, label, icon));
        }
        Collections.sort(entries, Comparator.comparing(
                entry -> entry.label, String.CASE_INSENSITIVE_ORDER));
        return entries;
    }

    private static String labelOf(PackageManager pm, ResolveInfo info, String pkg) {
        String cached = LABEL_CACHE.get(pkg);
        if (cached != null) return cached;
        String label = pkg;
        try {
            CharSequence value = info.loadLabel(pm);
            if (value != null && value.toString().trim().length() > 0) {
                label = value.toString().trim();
            }
        } catch (RuntimeException ignored) { }
        LABEL_CACHE.put(pkg, label);
        return label;
    }

    private static Drawable.ConstantState iconOf(PackageManager pm, ResolveInfo info, String pkg) {
        Drawable.ConstantState cached = ICON_CACHE.get(pkg);
        if (cached != null) return cached;
        try {
            Drawable drawable = info.loadIcon(pm);
            if (drawable != null && drawable.getConstantState() != null) {
                cached = drawable.getConstantState();
                ICON_CACHE.put(pkg, cached);
                return cached;
            }
        } catch (RuntimeException ignored) { }
        return null;
    }

    private void renderList() {
        if (list == null) return;
        list.removeAllViews();
        if (loading) {
            TextView waiting = text("正在读取应用列表，请稍候…", 14, MUTED, false);
            waiting.setGravity(Gravity.CENTER);
            list.addView(waiting, new LinearLayout.LayoutParams(-1, dp(140)));
            updateSelectionCount();
            return;
        }
        ArrayList<AppEntry> filtered = new ArrayList<>();
        for (AppEntry app : allApps) {
            if (query.isEmpty()) {
                filtered.add(app);
                continue;
            }
            String label = app.label.toLowerCase(Locale.ROOT);
            String pkg = app.pkg.toLowerCase(Locale.ROOT);
            if (label.contains(query) || pkg.contains(query)) filtered.add(app);
        }
        updateSelectionCount();

        if (filtered.isEmpty()) {
            TextView empty = text(query.isEmpty() ? "没有找到可启动的应用" : "没有匹配的应用",
                    14, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            list.addView(empty, new LinearLayout.LayoutParams(-1, dp(120)));
            return;
        }

        for (int index = 0; index < filtered.size(); index++) {
            AppEntry app = filtered.get(index);
            String pkg = app.pkg;
            String appName = app.label;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(60));
            row.setPadding(dp(8), dp(7), dp(8), dp(7));

            ImageView icon = new ImageView(this);
            icon.setImageDrawable(app.icon == null ? null : app.icon.newDrawable());
            row.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));

            TextView name = text(appName, 14, INK, true);
            name.setPadding(dp(10), 0, dp(4), 0);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));

            CheckBox check = new CheckBox(this);
            check.setButtonTintList(new ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{GREEN, UiPalette.DISABLED}));
            check.setChecked(selected.contains(pkg));
            check.setOnCheckedChangeListener((button, value) -> {
                if (value) selected.add(pkg);
                else selected.remove(pkg);
                row.setContentDescription(appName + (value ? "，已选择" : "，未选择"));
                updateSelectionCount();
            });
            row.addView(check);
            row.setContentDescription(appName + (check.isChecked() ? "，已选择" : "，未选择"));
            row.setOnClickListener(v -> check.setChecked(!check.isChecked()));
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));

            if (index < filtered.size() - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(LINE);
                LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(1));
                dividerParams.leftMargin = dp(46);
                list.addView(divider, dividerParams);
            }
        }
    }

    private void updateSelectionCount() {
        if (selectionCount != null) selectionCount.setText("已选 " + selected.size() + " 个");
    }

    private boolean hasSavedBlockSelection() {
        android.content.SharedPreferences prefs = ReminderSettings.prefs(this);
        return prefs.getBoolean("block_selection_configured", false) || prefs.contains("block_packages");
    }

    private String title() {
        if (pickerMode == 1) return "限制应用";
        if (pickerMode == 2) return "想多用的应用";
        if (pickerMode == 4) return "想少用的应用";
        return "白名单应用";
    }

    private String icon() {
        if (pickerMode == 1) return "拦";
        if (pickerMode == 2) return "多";
        if (pickerMode == 4) return "少";
        return "免";
    }

    private String headline() {
        if (pickerMode == 1) return "只在设定时段内拦截";
        if (pickerMode == 2) return "想多用 · 不弹门槛、无倒计时";
        if (pickerMode == 4) return "想少用 · 打开前先定用途与时长";
        return "所选应用始终放行";
    }

    private String description() {
        if (pickerMode == 1) return "白名单中的应用仍会始终放行。";
        if (pickerMode == 2) return "这些应用不会弹霸屏页，也不会显示倒计时悬浮窗。";
        if (pickerMode == 4) return "每次打开会先显示今日次数与用时，填用途、选时长后才放行；超过上限直接霸屏锁上。";
        return "所选应用不计入屏幕使用统计，也不会触发提醒。";
    }

    private void saveAndClose() {
        if (pickerMode == 2) AppControlStore.setPositive(this, selected);
        else if (pickerMode == 4) AppControlStore.setLimited(this, selected);
        else if (pickerMode == 1) {
            ReminderSettings.prefs(this).edit()
                    .putStringSet("block_packages", new HashSet<>(selected))
                    .putBoolean("block_selection_configured", true)
                    .apply();
        } else {
            ReminderSettings.saveWhitelist(this, selected);
        }
        finish();
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(UiPalette.surface(color));
        drawable.setCornerRadius(dp(radius));
        drawable.setStroke(dp(1), UiPalette.BORDER);
        return drawable;
    }

    private GradientDrawable solid(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(UiPalette.surface(color));
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
