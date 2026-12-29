package io.iftech.healthreminder;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 表单控件工具箱：把 ItemsActivity 里那套编辑弹窗的视觉语言抽出来，
 * 让任务 / 卡片的新界面跟「添加事项」长得一模一样。
 */
final class FormKit {
    private FormKit() { }

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context context, String value, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    static void pressFeedback(View view, int radius) {
        int color = UiPalette.ACCENT;
        int highlight = Color.argb(36, Color.red(color), Color.green(color), Color.blue(color));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(view.getContext(), radius));
        view.setForeground(new RippleDrawable(ColorStateList.valueOf(highlight), null, mask));
    }

    static void heading(TextView title) {
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
    }

    /** 右下角圆形加号按钮。 */
    static TextView fab(Context context, Runnable onClick) {
        TextView fab = new TextView(context);
        fab.setText("＋");
        fab.setTextSize(26);
        fab.setTextColor(Color.WHITE);
        fab.setGravity(Gravity.CENTER);
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(UiPalette.ACCENT);
        fab.setBackground(shape);
        fab.setElevation(dp(context, 8));
        fab.setContentDescription("新建");
        pressFeedback(fab, 28);
        fab.setOnClickListener(v -> onClick.run());
        return fab;
    }

    /** 弹出选项列表：统一卡片风格，禁止再用原生 setItems 弹窗。 */
    interface OnOptionPicked { void onPicked(int index); }

    static void options(Context context, String title, String[] labels, int destructiveIndex,
                        final OnOptionPicked onPicked) {
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(context, 6), dp(context, 4), dp(context, 6), dp(context, 4));
        final AlertDialog[] holder = new AlertDialog[1];
        for (int i = 0; i < labels.length; i++) {
            TextView row = text(context, labels[i], 15,
                    i == destructiveIndex ? UiPalette.WARN : UiPalette.INK, false);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(context, 14), dp(context, 13), dp(context, 14), dp(context, 13));
            row.setMinHeight(dp(context, 48));
            if (i == destructiveIndex) row.setBackground(round(context, UiPalette.WARN_SOFT, 12));
            pressFeedback(row, 12);
            final int index = i;
            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                onPicked.onPicked(index);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) params.topMargin = dp(context, 2);
            list.addView(row, params);
        }

        android.widget.ScrollView scroll = new android.widget.ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        if (title != null && !title.isEmpty()) builder.setTitle(title);
        AlertDialog dialog = builder.setView(scroll).setNegativeButton("取消", null).create();
        holder[0] = dialog;
        scroll.setLayoutParams(new LinearLayout.LayoutParams(-1,
                labels.length > 8 ? dp(context, 360) : -2));
        showStyled(context, dialog);
    }

    /** 空文字的纯标签收起，避免留一片空白（输入框、按钮不动）。 */
    static void hideEmptyText(android.view.View root) {
        if (root instanceof TextView && !(root instanceof EditText)
                && !(root instanceof android.widget.Button) && !(root instanceof android.widget.Switch)) {
            TextView view = (TextView) root;
            if (view.getText() == null || view.getText().toString().trim().isEmpty()) {
                view.setVisibility(android.view.View.GONE);
            }
            return;
        }
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) hideEmptyText(group.getChildAt(i));
        }
    }

    static GradientDrawable round(Context context, int color, int radius) {        GradientDrawable shape = new GradientDrawable();
        shape.setColor(UiPalette.surface(color));
        shape.setCornerRadius(dp(context, radius));
        if (color == Color.WHITE) shape.setStroke(dp(context, 1), UiPalette.BORDER);
        return shape;
    }

    static EditText input(Context context, int inputType) {
        EditText input = new EditText(context);
        input.setInputType(inputType);
        input.setTextColor(UiPalette.INK);
        input.setHintTextColor(UiPalette.MUTED);
        input.setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10));
        input.setMinHeight(dp(context, 48));
        input.setBackground(UiPalette.inputBackground(context, UiPalette.PALE, 10));
        return input;
    }

    static TextView editorLabel(Context context, String value, boolean separated) {
        TextView label = text(context, value, 13, UiPalette.MUTED, true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = separated ? dp(context, 14) : 0;
        params.bottomMargin = dp(context, 6);
        label.setLayoutParams(params);
        return label;
    }

    /** 分段选择器底槽（浅绿胶囊）。 */
    static LinearLayout segmentGroup(Context context) {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.HORIZONTAL);
        group.setPadding(dp(context, 5), dp(context, 4), dp(context, 5), dp(context, 4));
        group.setBackground(round(context, UiPalette.blend(UiPalette.SURFACE, UiPalette.PALE, 0.65f), 12));
        return group;
    }

    static TextView segmentOption(Context context, String value, boolean selected) {
        TextView option = text(context, value, 13, selected ? UiPalette.INK : UiPalette.MUTED, selected);
        option.setGravity(Gravity.CENTER);
        option.setPadding(dp(context, 8), dp(context, 6), dp(context, 8), dp(context, 6));
        option.setMinHeight(dp(context, 40));
        setSegmentSelected(option, selected);
        pressFeedback(option, 10);
        return option;
    }

    static void setSegmentSelected(TextView option, boolean selected) {
        option.setSelected(selected);
        option.setTextColor(selected ? UiPalette.INK : UiPalette.MUTED);
        option.setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
        option.setBackground(round(option.getContext(), selected ? Color.WHITE : Color.TRANSPARENT, 10));
    }

    static Button controlButton(Context context) {
        Button button = new Button(context);
        button.setAllCaps(false);
        button.setTextColor(UiPalette.ACCENT);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setMinHeight(dp(context, 46));
        button.setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8));
        button.setBackground(round(context, UiPalette.SOFT, 10));
        return button;
    }

    /** 浅底时间字段：上小标题 + 大号时间值。 */
    static LinearLayout timeField(Context context, String title, String value) {
        LinearLayout field = new LinearLayout(context);
        field.setOrientation(LinearLayout.VERTICAL);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
        field.setBackground(round(context, UiPalette.PALE, 10));
        field.addView(text(context, title, 11, UiPalette.MUTED, false));
        TextView valueView = text(context, value, 17, UiPalette.INK, true);
        LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(-1, -2);
        valueParams.topMargin = dp(context, 2);
        field.addView(valueView, valueParams);
        field.setContentDescription(title + " " + value);
        field.setMinimumHeight(dp(context, 48));
        field.setClickable(true);
        pressFeedback(field, 10);
        return field;
    }

    static void updateTimeField(LinearLayout field, String value) {
        if (field.getChildCount() < 2) return;
        ((TextView) field.getChildAt(1)).setText(value);
        field.setContentDescription(((TextView) field.getChildAt(0)).getText() + " " + value);
    }

    static void showStyled(Context context, AlertDialog dialog) {
        showStyled(context, dialog,
                Math.min(context.getResources().getDisplayMetrics().widthPixels - dp(context, 36), dp(context, 480)));
    }

    static void showStyled(Context context, AlertDialog dialog, int width) {
        dialog.show();
        styleDialog(context, dialog, width);
    }

    static void styleDialog(Context context, AlertDialog dialog, int width) {
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(round(context, Color.WHITE, 20));
            window.setDimAmount(0.34f);
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        focusFirstInput(dialog);
        int titleId = context.getResources().getIdentifier("alertTitle", "id", "android");
        TextView title = titleId == 0 ? null : dialog.findViewById(titleId);
        if (title != null) {
            title.setTextColor(UiPalette.INK);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            heading(title);
        }
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) {
            message.setTextColor(UiPalette.MUTED);
            message.setLineSpacing(dp(context, 2), 1f);
        }
        for (int buttonId : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE,
                AlertDialog.BUTTON_NEUTRAL}) {
            Button button = dialog.getButton(buttonId);
            if (button == null) continue;
            button.setAllCaps(false);
            button.setTextSize(14);
            button.setMinHeight(dp(context, 48));
            button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            button.setTextColor(buttonId == AlertDialog.BUTTON_POSITIVE ? UiPalette.ACCENT : UiPalette.MUTED);
        }
        if (dialog.getListView() != null) {
            dialog.getListView().setBackgroundColor(UiPalette.SURFACE);
            dialog.getListView().setDivider(new ColorDrawable(UiPalette.BORDER));
            dialog.getListView().setDividerHeight(dp(context, 1));
            dialog.getListView().setSelector(new ColorDrawable(UiPalette.SOFT));
        }
    }

    /**
     * 弹窗出来就把光标放进第一个输入框并拉起键盘，省掉再点一下。
     * 没有输入框的弹窗（选项列表、滚轮）会自己跳过。
     */
    static void focusFirstInput(final Dialog dialog) {
        if (dialog == null) return;
        final Window window = dialog.getWindow();
        if (window == null) return;
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        window.getDecorView().post(() -> {
            // 有的弹窗在 show 之后又改过一次 softInputMode，这里再兜一次
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            EditText input = firstInput(window.getDecorView());
            if (input != null) focus(input);
        });
    }

    /** 直接给输入框光标并拉起键盘：展开的输入框、清空后接着输入都用它。 */
    static void focus(EditText input) {
        if (input == null) return;
        input.setFocusableInTouchMode(true);
        input.requestFocus();
        Editable text = input.getText();
        if (text != null) input.setSelection(text.length());
        InputMethodManager imm = (InputMethodManager)
                input.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
    }

    private static EditText firstInput(View view) {
        if (view instanceof EditText) {
            return view.getVisibility() == View.VISIBLE ? (EditText) view : null;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText found = firstInput(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    static EditText textInput(Context context, String hint, String value) {
        EditText input = input(context, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setHint(hint);
        input.setText(value == null ? "" : value);
        return input;
    }

    /** 绿色细勾；circle=true 时外加浅绿圆框。 */
    static View check(Context context, boolean circle, int sizeDp) {
        return new CheckView(context, circle, sizeDp);
    }

    static final class CheckView extends View {
        private final boolean circle;
        private final int size;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        CheckView(Context context, boolean circle, int sizeDp) {
            super(context);
            this.circle = circle;
            this.size = dp(context, sizeDp);
            setContentDescription("已完成");
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(size, size);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            float density = getResources().getDisplayMetrics().density;
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(UiPalette.ACCENT);
            paint.setStrokeWidth(1.5f * density);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            if (circle) {
                float radius = Math.min(w, h) / 2f - 1.5f * density;
                canvas.drawCircle(w / 2f, h / 2f, radius, paint);
            }
            float s = Math.min(w, h) * (circle ? 0.20f : 0.26f);
            float cx = w / 2f, cy = h / 2f;
            Path path = new Path();
            path.moveTo(cx - s, cy + s * 0.05f);
            path.lineTo(cx - s * 0.22f, cy + s * 0.78f);
            path.lineTo(cx + s, cy - s * 0.72f);
            canvas.drawPath(path, paint);
        }
    }
}
