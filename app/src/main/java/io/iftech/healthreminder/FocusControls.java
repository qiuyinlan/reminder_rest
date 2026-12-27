package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.provider.Settings;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

final class FocusControls {
    static final int DEFAULT_MINUTES = 25;
    static final int MAX_MINUTES = 180;

    interface MinutesPicked { void picked(int minutes); }

    private FocusControls() { }

    static boolean requireAccess(Activity activity) {
        if (AppWatchService.connected()) return true;
        FormKit.showStyled(activity, new AlertDialog.Builder(activity)
                .setTitle("开启专注拦截")
                .setMessage("请在无障碍设置启用「应用休息提醒」，返回后开始专注。专注时会遮挡其他应用，白名单、电话和系统设置照常可用。")
                .setNegativeButton("取消", null)
                .setPositiveButton("去开启", (d, w) -> activity.startActivity(
                        new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                .create());
        return false;
    }

    static void pickMinutes(Activity activity, int initial, String action, MinutesPicked callback) {
        FormKit.options(activity, "专注时长", new String[]{"15 分钟", "25 分钟", "45 分钟",
                "60 分钟", "自定义"}, -1, which -> {
            int[] presets = {15, 25, 45, 60};
            if (which < presets.length) callback.picked(presets[which]);
            else customMinutes(activity, initial, action, callback);
        });
    }

    private static void customMinutes(Activity activity, int initial, String action,
                                      MinutesPicked callback) {
        EditText input = FormKit.input(activity, InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(initial));
        input.setSelectAllOnFocus(true);
        input.setHint("1–180 分钟");
        input.setContentDescription("专注分钟数");
        LinearLayout layout = new LinearLayout(activity);
        layout.setPadding(FormKit.dp(activity, 18), FormKit.dp(activity, 10),
                FormKit.dp(activity, 18), 0);
        layout.addView(input, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("专注分钟数")
                .setView(layout).setNegativeButton("取消", null)
                .setPositiveButton(action, null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    int minutes;
                    try {
                        minutes = Integer.parseInt(input.getText().toString());
                    } catch (NumberFormatException ignored) {
                        minutes = 0;
                    }
                    if (minutes < 1 || minutes > MAX_MINUTES) {
                        input.setError("请输入 1–180 分钟");
                        return;
                    }
                    dialog.dismiss();
                    callback.picked(minutes);
                }));
        FormKit.showStyled(activity, dialog);
    }
}
