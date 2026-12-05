package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * 分类选择器：卡片式弹窗，选中态用主色，禁止原生 setItems。
 * 选完即生效；右上角「＋」新建分类后自动选中新建的那个。
 */
final class CategoryPicker {
    interface OnPick {
        void onPick(TaskCategories.Category category);
    }

    private CategoryPicker() { }

    static void show(final Activity activity, final int selectedId, final OnPick onPick) {
        final List<TaskCategories.Category> cats = TaskCategories.all(activity);

        LinearLayout sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(FormKit.dp(activity, 14), FormKit.dp(activity, 2),
                FormKit.dp(activity, 14), FormKit.dp(activity, 12));

        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);

        final AlertDialog[] holder = new AlertDialog[1];
        final Runnable refresh = () -> {
            if (holder[0] != null) holder[0].dismiss();
            show(activity, selectedId, onPick);
        };
        for (TaskCategories.Category cat : cats) {
            list.addView(row(activity, cat, cat.id == selectedId, v -> {
                if (holder[0] != null) holder[0].dismiss();
                onPick.onPick(cat);
            }, v -> categoryMenu(activity, cat, refresh)));
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1,
                cats.size() > 6 ? FormKit.dp(activity, 320) : -2);
        sheet.addView(scroll, scrollParams);

        // 新建分类
        View hairline = new View(activity);
        hairline.setBackgroundColor(UiPalette.BORDER);
        LinearLayout.LayoutParams hairlineParams = new LinearLayout.LayoutParams(-1,
                FormKit.dp(activity, 1));
        hairlineParams.topMargin = FormKit.dp(activity, 6);
        sheet.addView(hairline, hairlineParams);

        TextView add = FormKit.text(activity, "＋ 新建分类", 14, UiPalette.ACCENT, true);
        add.setGravity(Gravity.CENTER_VERTICAL);
        add.setMinHeight(FormKit.dp(activity, 48));
        add.setPadding(FormKit.dp(activity, 12), 0, 0, 0);
        add.setBackground(ripple(activity));
        add.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            askNewName(activity, onPick);
        });
        sheet.addView(add, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("分类")
                .setView(sheet)
                .setNegativeButton("取消", null)
                .create();
        holder[0] = dialog;
        FormKit.showStyled(activity, dialog);
    }

    private static View row(final Activity activity, final TaskCategories.Category cat,
                           boolean selected, View.OnClickListener onClick,
                           View.OnClickListener onMore) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(FormKit.dp(activity, 48));
        row.setPadding(FormKit.dp(activity, 12), 0, FormKit.dp(activity, 12), 0);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = FormKit.dp(activity, 2);
        row.setLayoutParams(params);

        int kind = cat.colorKind();
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(FormKit.dp(activity, 12));
        if (selected) {
            bg.setColor(UiPalette.categoryFill(kind));
            bg.setStroke(FormKit.dp(activity, 1), UiPalette.categoryStroke(kind));
        } else {
            bg.setColor(Color.TRANSPARENT);
        }
        row.setBackground(bg);

        // 左边一个分类色小圆点，列表里一眼能分清
        View dot = new View(activity);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(UiPalette.categoryInk(kind));
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(
                FormKit.dp(activity, 10), FormKit.dp(activity, 10));
        dotParams.rightMargin = FormKit.dp(activity, 10);
        row.addView(dot, dotParams);

        TextView name = FormKit.text(activity, cat.name, 15,
                selected ? UiPalette.categoryInk(kind) : UiPalette.INK, selected);
        name.setSingleLine(true);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

        if (selected) {
            TextView check = FormKit.text(activity, "✓", 14, UiPalette.categoryInk(kind), true);
            check.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            row.addView(check);
        }

        // 默认分类也保留「⋯」：不能改名，但可以改颜色
        TextView more = FormKit.text(activity, "⋯", 18, UiPalette.MUTED, true);
        more.setGravity(Gravity.CENTER);
        more.setPadding(FormKit.dp(activity, 12), FormKit.dp(activity, 4),
                FormKit.dp(activity, 4), FormKit.dp(activity, 4));
        more.setContentDescription("分类操作");
        more.setOnClickListener(onMore);
        row.addView(more);

        row.setOnClickListener(onClick);
        if (!selected) {
            row.setForeground(ripple(activity));
        }
        return row;
    }

    /** 分类操作菜单：重命名 / 颜色 / 删除（默认分类只能改颜色）。 */
    static void categoryMenu(final Activity activity, final TaskCategories.Category cat,
                             final Runnable onChanged) {
        boolean custom = cat.id > 0;
        String[] labels = custom
                ? new String[]{"重命名", "颜色", "删除"}
                : new String[]{"颜色"};
        FormKit.options(activity, cat.name, labels, custom ? 2 : -1, which -> {
            if (!custom) {
                pickColor(activity, cat, onChanged);
            } else if (which == 0) {
                rename(activity, cat, onChanged);
            } else if (which == 1) {
                pickColor(activity, cat, onChanged);
            } else {
                remove(activity, cat, onChanged);
            }
        });
    }

    private static void pickColor(final Activity activity, final TaskCategories.Category cat,
                                  final Runnable onChanged) {
        AlertDialog dialog = ItemColorPicker.build(activity, cat.colorKind(), true, kind -> {
            if (kind < 0) {
                // 点「默认」：回到绿色，不再跟随自动分配
                TaskCategories.resetToDefault(activity, cat.id);
            } else {
                TaskCategories.setColor(activity, cat.id, kind);
            }
            // 等颜色弹窗关掉再刷新，避免两个弹窗叠在一起
            if (onChanged != null) {
                activity.getWindow().getDecorView().postDelayed(onChanged, 180);
            }
        });
        dialog.show();
    }

    private static void rename(final Activity activity, final TaskCategories.Category cat,
                               final Runnable onChanged) {
        final EditText input = FormKit.textInput(activity, "分类名字", cat.name);
        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("重命名分类")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(activity, "先写个名字", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    TaskCategories.rename(activity, cat.id, name);
                    dialog.dismiss();
                    if (onChanged != null) onChanged.run();
                }));
        FormKit.showStyled(activity, dialog);
    }

    private static void remove(final Activity activity, final TaskCategories.Category cat,
                               final Runnable onChanged) {
        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("删除「" + cat.name + "」？")
                .setMessage("分类里的任务会退回默认分类")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    TaskCategories.delete(activity, cat.id);
                    if (onChanged != null) onChanged.run();
                })
                .create();
        FormKit.showStyled(activity, dialog);
    }

    /** 编辑页里的分类胶囊按钮，点开选择器；底色跟着分类颜色。 */
    static TextView chip(Activity activity, String name, int colorKind) {
        TextView chip = FormKit.text(activity, name + "  ›", 13,
                UiPalette.categoryInk(colorKind), true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(FormKit.dp(activity, 10));
        bg.setColor(UiPalette.categoryFill(colorKind));
        bg.setStroke(FormKit.dp(activity, 1), UiPalette.categoryStroke(colorKind));
        chip.setBackground(bg);
        chip.setGravity(Gravity.CENTER);
        chip.setMinHeight(FormKit.dp(activity, 36));
        chip.setPadding(FormKit.dp(activity, 12), 0, FormKit.dp(activity, 12), 0);
        chip.setClickable(true);
        return chip;
    }

    static TextView chip(Activity activity, String name) {
        return chip(activity, name,
                TaskCategories.defaultKindFor(0));
    }

    /** 选中后刷新胶囊文字和颜色。 */
    static void updateChip(TextView chip, String name, int colorKind) {
        chip.setText(name + "  ›");
        chip.setTextColor(UiPalette.categoryInk(colorKind));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(FormKit.dp(chip.getContext(), 10));
        bg.setColor(UiPalette.categoryFill(colorKind));
        bg.setStroke(FormKit.dp(chip.getContext(), 1), UiPalette.categoryStroke(colorKind));
        chip.setBackground(bg);
    }

    static void updateChip(TextView chip, String name) {
        updateChip(chip, name, TaskCategories.defaultKindFor(0));
    }

    private static void askNewName(final Activity activity, final OnPick onPick) {
        final EditText input = FormKit.textInput(activity, "分类名", "");
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(FormKit.dp(activity, 18), FormKit.dp(activity, 10),
                FormKit.dp(activity, 18), 0);
        form.addView(input, new LinearLayout.LayoutParams(-1, -2));

        // 新分类先按位置给一个不同的颜色，也可以在这里直接换
        int nextId = 1;
        for (TaskCategories.Category category : TaskCategories.all(activity)) {
            if (category.id >= nextId) nextId = category.id + 1;
        }
        final int newCategoryId = nextId;
        final int[] color = {TaskCategories.defaultKindFor(newCategoryId)};
        final boolean[] colorPicked = {false};
        LinearLayout colorRow = new LinearLayout(activity);
        colorRow.setGravity(Gravity.CENTER_VERTICAL);
        colorRow.setPadding(0, FormKit.dp(activity, 12), 0, 0);
        TextView colorLabel = FormKit.text(activity, "颜色", 12, UiPalette.MUTED, false);
        colorRow.addView(colorLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView swatch = new TextView(activity);
        colorRow.addView(swatch, new LinearLayout.LayoutParams(
                FormKit.dp(activity, 30), FormKit.dp(activity, 30)));
        final Runnable refreshSwatch = () -> swatch.setBackground(colorSwatch(activity, color[0]));
        refreshSwatch.run();
        colorRow.setOnClickListener(v -> {
            AlertDialog picker = ItemColorPicker.build(activity, color[0], kind -> {
                color[0] = kind >= 0 ? kind : TaskCategories.defaultKindFor(newCategoryId);
                colorPicked[0] = true;
                refreshSwatch.run();
            });
            picker.show();
        });
        form.addView(colorRow, new LinearLayout.LayoutParams(-1, -2));

        final AlertDialog[] holder = new AlertDialog[1];
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("新建分类")
                .setView(form)
                .setNegativeButton("取消", null)
                .setPositiveButton("创建", null)
                .create();
        holder[0] = dialog;
        dialog.setOnShowListener(ignored ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(activity, "写个名字", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    TaskCategories.Category cat = TaskCategories.add(activity, name);
                    if (colorPicked[0] && color[0] >= 0) {
                        TaskCategories.setColor(activity, cat.id, color[0]);
                        cat.color = color[0];
                        cat.colorCustom = true;
                    }
                    holder[0].dismiss();
                    if (onPick != null) onPick.onPick(cat);
                }));
        FormKit.showStyled(activity, dialog);
    }

    /** 分类颜色圆点：外圈用分类描边色，里面填分类底色。 */
    private static GradientDrawable colorSwatch(Activity activity, int colorKind) {
        int kind = colorKind >= 0 && colorKind < UiPalette.COLOR_COUNT
                ? colorKind : TaskCategories.defaultKindFor(0);
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(UiPalette.categoryFill(kind));
        background.setStroke(FormKit.dp(activity, 2), UiPalette.categoryStroke(kind));
        return background;
    }

    private static android.graphics.drawable.Drawable ripple(Activity activity) {
        TypedValue value = new TypedValue();
        activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
        return activity.getDrawable(value.resourceId);
    }
}
