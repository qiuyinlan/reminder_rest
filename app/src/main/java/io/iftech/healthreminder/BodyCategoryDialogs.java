package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Calendar;

final class BodyCategoryDialogs {
    private BodyCategoryDialogs() { }
    static void menu(Activity activity, Runnable changed) {
        new AlertDialog.Builder(activity).setTitle("身体记录")
                .setItems(new String[]{"＋ 添加分类"}, (d, which) -> add(activity, changed))
                .setNegativeButton("取消", null).show();
    }
    static void add(Activity activity, Runnable changed) {
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 20); form.setPadding(pad, pad / 2, pad, 0);
        EditText name = new EditText(activity); name.setHint("分类名称（必填，最多 30 字）"); name.setSingleLine(true);
        EditText prompt = new EditText(activity); prompt.setHint("点击后问什么？（必填，最多 200 字）");
        prompt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        final String[] icon = {""};
        TextView pick = new TextView(activity); pick.setText("选择图标（可选，默认用分类首字）"); pick.setPadding(0, pad, 0, pad);
        ItemIconView preview = new ItemIconView(activity); preview.setGravity(Gravity.CENTER);
        pick.setOnClickListener(v -> ItemIconPicker.build(activity, icon[0], value -> {
            icon[0] = value; preview.bindIcon(value, value.isEmpty() ? "默认" : value.startsWith("img:") ? "图" : value);
        }).show());
        form.addView(name); form.addView(pick); form.addView(preview, new LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 44))); form.addView(prompt);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("添加身体分类").setView(form)
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                BodyCategories.add(activity, name.getText().toString(), icon[0], prompt.getText().toString());
                dialog.dismiss(); changed.run();
            } catch (IllegalArgumentException error) {
                android.widget.Toast.makeText(activity, error.getMessage(), android.widget.Toast.LENGTH_SHORT).show();
            }
        }));
        dialog.show();
    }
    static void answer(Activity activity, BodyCategories.Category category, Calendar day, Runnable changed) {
        Calendar target = (Calendar) day.clone();
        LinearLayout form = new LinearLayout(activity); form.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 20); form.setPadding(pad, pad / 2, pad, 0);
        TextView question = new TextView(activity); question.setText(category.prompt); form.addView(question);
        EditText input = new EditText(activity); input.setMinLines(3);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setHint("填写回答（清空并保存可删除当天记录）"); input.setText(BodyCategories.read(activity, category.id, target));
        form.addView(input);
        new AlertDialog.Builder(activity).setTitle(category.name + " · " + DailyBodyNote.dayKey(target))
                .setView(form).setNegativeButton("取消", null).setPositiveButton("保存", (d, w) -> {
                    BodyCategories.save(activity, category.id, target, input.getText().toString()); changed.run();
                }).show();
    }
    static View chips(Activity activity, Runnable changed) {
        return chips(activity, changed, () -> { });
    }
    static View chips(Activity activity, Runnable changed, Runnable beforeOpen) {
        HorizontalScrollView scroll = new HorizontalScrollView(activity); scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(activity); row.setGravity(Gravity.CENTER_VERTICAL); scroll.addView(row);
        for (BodyCategories.Category category : BodyCategories.all(activity)) {
            LinearLayout chip = new LinearLayout(activity); chip.setGravity(Gravity.CENTER_VERTICAL);
            int pad = dp(activity, 8); chip.setPadding(pad, pad, pad, pad);
            ItemIconView icon = new ItemIconView(activity); icon.setGravity(Gravity.CENTER); icon.bindIcon(category.icon, category.glyph());
            chip.addView(icon, new LinearLayout.LayoutParams(dp(activity, 28), dp(activity, 28)));
            TextView title = new TextView(activity); title.setText(category.name); title.setTextColor(UiPalette.INK); chip.addView(title);
            chip.setContentDescription("记录" + category.name);
            chip.setOnClickListener(v -> {
                beforeOpen.run();
                answer(activity, category, Calendar.getInstance(), changed);
            }); row.addView(chip);
        }
        return scroll;
    }
    private static int dp(Activity a, int value) { return Math.round(value * a.getResources().getDisplayMetrics().density); }
}
