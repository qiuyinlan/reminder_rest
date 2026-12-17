package io.iftech.healthreminder;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** 按分类／月份导出身体 CSV，同时保留独立的全量 JSON 备份。 */
public final class BodyExportActivity extends Activity {
    private static final int REQUEST_EXPORT = 4610;

    private int GREEN = UiPalette.ACCENT;
    private int MINT_LIGHT = UiPalette.SOFT;
    private int MINT_PALE = UiPalette.PALE;
    private int INK = UiPalette.INK;
    private int MUTED = UiPalette.MUTED;
    private int BORDER = UiPalette.BORDER;

    private String pendingFile;
    private String pendingName;
    private java.util.Set<String> selectedCategories;
    private java.util.Set<String> selectedMonths;
    private TextView categoryChoice, monthChoice;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            pendingFile = state.getString("pendingFile");
            pendingName = state.getString("pendingName");
            if (state.containsKey("categories")) selectedCategories = new java.util.HashSet<>(state.getStringArrayList("categories"));
            if (state.containsKey("months")) selectedMonths = new java.util.HashSet<>(state.getStringArrayList("months"));
        }
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        AppUpdateManager.resumePendingInstall(this);
    }

    private void render() {
        UiPalette.applyWindow(getWindow());

        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackground(UiPalette.page());

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(20), dp(8));
        TextView back = text("‹", 29, INK, false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(Color.WHITE, 14));
        back.setContentDescription("返回");
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setPadding(dp(12), 0, 0, 0);
        heading.addView(text("导出记录", 22, INK, true));
        heading.addView(text("选择分类和月份，或备份全部数据", 12, MUTED, false));
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        screen.addView(header, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(8), dp(20), dp(26));
        scroll.addView(page, new ScrollView.LayoutParams(-1, -2));
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(screen);

        page.addView(text("身体记录 CSV", 18, INK, true));
        categoryChoice = text("", 15, GREEN, true);
        monthChoice = text("", 15, GREEN, true);
        categoryChoice.setPadding(0, dp(16), 0, dp(16));
        monthChoice.setPadding(0, dp(16), 0, dp(16));
        categoryChoice.setOnClickListener(v -> chooseCategories());
        monthChoice.setOnClickListener(v -> chooseMonths());
        page.addView(categoryChoice); page.addView(monthChoice); refreshChoices();
        TextView records = text("导出所选记录（CSV）", 16, Color.WHITE, true);
        records.setGravity(Gravity.CENTER); records.setBackground(round(GREEN, 15));
        records.setOnClickListener(v -> exportRecords());
        page.addView(records, new LinearLayout.LayoutParams(-1, dp(50)));
        TextView explanation = text("月份按记录日期筛选；跨月经期按日期区间相交筛选。CSV 用于阅读，不是完整恢复备份。", 12, MUTED, false);
        explanation.setPadding(0, dp(10), 0, dp(22)); page.addView(explanation);
        page.addView(whatCard(), new LinearLayout.LayoutParams(-1, -2));

        TextView export = text("导出备份文件", 16, Color.WHITE, true);
        export.setGravity(Gravity.CENTER);
        export.setBackground(round(GREEN, 15));
        export.setContentDescription("导出全部数据备份文件");
        export.setOnClickListener(v -> export());
        LinearLayout.LayoutParams exportParams = new LinearLayout.LayoutParams(-1, dp(50));
        exportParams.topMargin = dp(18);
        page.addView(export, exportParams);

        TextView note = text("文件存到哪儿由系统的文件选择器决定，不会上传到任何服务器。"
                        + "恢复时用同一份文件，会把本机数据全部换成备份里的内容。",
                12, MUTED, false);
        note.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(12);
        page.addView(note, noteParams);
    }

    private LinearLayout whatCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(15), dp(16), dp(15));
        card.setBackground(round(Color.WHITE, 17));
        card.setElevation(dp(1));

        card.addView(text("备份包含", 16, INK, true));
        String[][] items = {
                {"提醒事项与设置", "含息屏、白名单、提醒开关"},
                {"任务与子任务", "含分类、完成记录"},
                {"复盘", "每天的每一条，带时间"},
                {"喝水", "每天每次喝的量"},
                {"心情与经期", "记录和统计"},
                {"身体记录", "每天那句身体情况"},
                {"白板、想法、专注记录", "现在页和悬浮窗里的内容"}};
        for (String[] item : items) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(8), 0, 0);
            TextView name = text(item[0], 14, INK, true);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView detail = text(item[1], 11, MUTED, false);
            row.addView(detail);
            card.addView(row);
        }

        TextView count = text("共 " + AppBackup.prefCount(this) + " 组数据", 12, MUTED, false);
        count.setPadding(0, dp(12), 0, 0);
        card.addView(count);
        return card;
    }

    private void export() {
        try {
            prepareDocument(AppBackup.exportJson(this), AppBackup.fileName(), "application/json");
        } catch (Exception error) {
            Toast.makeText(this, "打包失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
    }

    private void refreshChoices() {
        categoryChoice.setText(selectedCategories == null ? "记录分类：全部 ▾" : "记录分类：已选 " + selectedCategories.size() + " 类 ▾");
        monthChoice.setText(selectedMonths == null ? "月份：全部 ▾" : "月份：已选 " + selectedMonths.size() + " 个月 ▾");
    }

    private void chooseCategories() {
        java.util.Map<String, String> categories = BodyRecordExport.categories(this);
        choose("选择记录分类", new java.util.ArrayList<>(categories.keySet()),
                new java.util.ArrayList<>(categories.values()), selectedCategories, true);
    }

    private void chooseMonths() {
        java.util.List<String> months = BodyRecordExport.months(BodyRecordExport.collect(this));
        if (months.isEmpty()) {
            Toast.makeText(this, "还没有可导出的记录", Toast.LENGTH_SHORT).show(); return;
        }
        choose("选择月份", months, months, selectedMonths, false);
    }

    private void choose(String title, java.util.List<String> ids, java.util.List<String> labels,
                        java.util.Set<String> selected, boolean categories) {
        boolean[] checked = new boolean[ids.size()];
        for (int i = 0; i < ids.size(); i++) checked[i] = selected == null || selected.contains(ids.get(i));
        new android.app.AlertDialog.Builder(this).setTitle(title)
                .setMultiChoiceItems(labels.toArray(new String[0]), checked, (d, i, on) -> checked[i] = on)
                .setNeutralButton("全部", (d, w) -> {
                    if (categories) selectedCategories = null; else selectedMonths = null;
                    refreshChoices();
                }).setNegativeButton("取消", null).setPositiveButton("确定", (d, w) -> {
                    java.util.Set<String> values = new java.util.HashSet<>();
                    for (int i = 0; i < ids.size(); i++) if (checked[i]) values.add(ids.get(i));
                    if (categories) selectedCategories = values; else selectedMonths = values;
                    refreshChoices();
                }).show();
    }

    private void exportRecords() {
        try {
            java.util.List<BodyRecordExport.Record> records = BodyRecordExport.filter(
                    BodyRecordExport.collect(this), selectedCategories, selectedMonths);
            if (records.isEmpty()) {
                Toast.makeText(this, "所选分类和月份没有记录，请重新选择", Toast.LENGTH_SHORT).show(); return;
            }
            prepareDocument("\uFEFF" + BodyRecordExport.csv(records), "身体记录_" + PeriodLog.todayKey() + ".csv", "text/csv");
        } catch (Exception error) {
            Toast.makeText(this, "导出失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void prepareDocument(String payload, String name, String mime) throws Exception {
        java.io.File file = java.io.File.createTempFile("record-export-", ".tmp", getCacheDir());
        try {
            try (OutputStream out = new java.io.FileOutputStream(file)) {
                out.write(payload.getBytes(StandardCharsets.UTF_8));
            }
            pendingFile = file.getName(); pendingName = name;
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(mime).putExtra(Intent.EXTRA_TITLE, name);
            startActivityForResult(intent, REQUEST_EXPORT);
        } catch (Exception error) {
            file.delete(); pendingFile = null;
            throw error;
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("pendingFile", pendingFile); state.putString("pendingName", pendingName);
        if (selectedCategories != null) state.putStringArrayList("categories", new java.util.ArrayList<>(selectedCategories));
        if (selectedMonths != null) state.putStringArrayList("months", new java.util.ArrayList<>(selectedMonths));
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_EXPORT || pendingFile == null) return;
        java.io.File file = new java.io.File(getCacheDir(), pendingFile);
        try {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
            Uri uri = data.getData();
            try (java.io.InputStream in = new java.io.FileInputStream(file);
                 OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new IllegalStateException("无法写入所选文件");
                byte[] buffer = new byte[8192]; int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                out.flush();
            }
            Toast.makeText(this, "已导出 " + pendingName, Toast.LENGTH_LONG).show();
        } catch (Exception error) {
            Toast.makeText(this, "导出失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
        } finally {
            file.delete(); pendingFile = null;
        }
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
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(UiPalette.surface(color));
        shape.setCornerRadius(dp(radius));
        if (color == Color.WHITE) shape.setStroke(dp(1), BORDER);
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
