package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Calendar;
import java.util.Locale;

/** 复盘记录：一条一条存，长按某条单独改 / 删。 */
final class ReviewDialogs {
    interface OnSaved { void onSaved(); }
    interface OnSeconds { void onPicked(int secondsOfDay); }

    private ReviewDialogs() { }

    /** 改某一条（改成空等于删掉）。 */
    static void editEntry(final Activity activity, final String dayKey, final int index,
                          String text, final OnSaved onSaved) {
        editEntry(activity, dayKey, index, text, 0L, onSaved);
    }

    /** 改某一条：文字和时间都能改。at=0 表示旧记录没有时间。 */
    static void editEntry(final Activity activity, final String dayKey, final int index,
                          String text, long at, final OnSaved onSaved) {
        final EditText input = FormKit.input(activity, InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setGravity(Gravity.TOP | Gravity.LEFT);
        input.setMinLines(3);
        input.setMaxLines(8);
        input.setText(text);
        if (input.getText() != null) input.setSelection(input.getText().length());

        final int[] picked = { at > 0 ? secondsOfDay(at) : secondsOfDay(System.currentTimeMillis()) };

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(FormKit.dp(activity, 20), FormKit.dp(activity, 6),
                FormKit.dp(activity, 20), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));

        final TextView stamp = new TextView(activity);
        stamp.setTextSize(13);
        stamp.setTextColor(UiPalette.MUTED);
        stamp.setGravity(Gravity.CENTER);
        stamp.setPadding(FormKit.dp(activity, 10), FormKit.dp(activity, 8),
                FormKit.dp(activity, 10), FormKit.dp(activity, 8));
        stamp.setText(at > 0 ? "时间 " + ReviewStore.clock(at) : "时间 补记");
        stamp.setOnClickListener(v -> openTimeWheel(activity, dayKey, picked[0], value -> {
            picked[0] = value;
            stamp.setText("时间 " + String.format(Locale.CHINA, "%02d:%02d", value / 3600, value / 60 % 60));
        }));
        LinearLayout.LayoutParams stampParams = new LinearLayout.LayoutParams(-1, -2);
        stampParams.topMargin = FormKit.dp(activity, 8);
        box.addView(stamp, stampParams);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(friendlyDay(dayKey))
                .setView(box)
                .setNegativeButton("取消", null)
                .setNeutralButton("删除", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String value = input.getText() == null ? "" : input.getText().toString().trim();
                if (value.isEmpty()) {
                    Toast.makeText(activity, "写一句再保存", Toast.LENGTH_SHORT).show();
                    return;
                }
                ReviewStore.update(activity, dayKey, index, value);
                long newAt = withSeconds(dayKey, picked[0]);
                if (newAt > 0 && newAt != at) {
                    ReviewStore.updateAt(activity, dayKey, index, newAt);
                }
                dialog.dismiss();
                if (onSaved != null) onSaved.onSaved();
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                ReviewStore.remove(activity, dayKey, index);
                dialog.dismiss();
                if (onSaved != null) onSaved.onSaved();
            });
        });
        FormKit.showStyled(activity, dialog);
    }

    /** 当天第几秒（0-86399）。 */
    private static int secondsOfDay(long at) {
        Calendar value = Calendar.getInstance();
        value.setTimeInMillis(at);
        return value.get(Calendar.HOUR_OF_DAY) * 3600 + value.get(Calendar.MINUTE) * 60
                + value.get(Calendar.SECOND);
    }

    /** 把「dayKey + 当天秒数」拼回毫秒时间戳。 */
    private static long withSeconds(String dayKey, int seconds) {
        try {
            java.util.Date day = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                    .parse(dayKey);
            if (day == null) return 0L;
            Calendar value = Calendar.getInstance();
            value.setTime(day);
            value.set(Calendar.HOUR_OF_DAY, seconds / 3600);
            value.set(Calendar.MINUTE, seconds / 60 % 60);
            value.set(Calendar.SECOND, seconds % 60);
            value.set(Calendar.MILLISECOND, 0);
            return value.getTimeInMillis();
        } catch (Exception ignored) {
            return 0L;
        }
    }

    /** 统一走滚轮选时间；确认后回写到记录。 */
    static void editTime(final Activity activity, final String dayKey, final int index,
                         final long oldAt, final OnSaved onSaved) {
        openTimeWheel(activity, dayKey, secondsOfDay(oldAt), picked -> {
            long newAt = withSeconds(dayKey, picked);
            if (newAt > 0L && newAt != oldAt) ReviewStore.updateAt(activity, dayKey, index, newAt);
            if (onSaved != null) onSaved.onSaved();
        });
    }

    private static void openTimeWheel(final Activity activity, final String dayKey, int seconds,
                                      final OnSeconds onPicked) {
        WheelPicker.time(activity, "记录时间", "确定", seconds, false, value -> {
            String label = String.format(Locale.CHINA, "%02d:%02d", value / 3600, value / 60 % 60);
            Toast.makeText(activity, "记录时间改成 " + label, Toast.LENGTH_SHORT).show();
            onPicked.onPicked(value);
        }).show();
    }

    /** 给某一天补一条新的。 */
    static void addEntry(final Activity activity, final String dayKey, final OnSaved onSaved) {
        final EditText input = FormKit.input(activity, InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setGravity(Gravity.TOP | Gravity.LEFT);
        input.setMinLines(3);
        input.setMaxLines(8);
        input.setHint("这一天做了什么、心情、想改的一件事…");

        LinearLayout box = new LinearLayout(activity);
        box.setPadding(FormKit.dp(activity, 20), FormKit.dp(activity, 6),
                FormKit.dp(activity, 20), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(friendlyDay(dayKey))
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String value = input.getText() == null ? "" : input.getText().toString().trim();
                    if (value.isEmpty()) {
                        Toast.makeText(activity, "写一句再保存", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    ReviewStore.add(activity, dayKey, value);
                    dialog.dismiss();
                    if (onSaved != null) onSaved.onSaved();
                }));
        FormKit.showStyled(activity, dialog);
    }

    /** 复制全部复盘（完整历史，导出去玩的时候用）。 */
    static void copyAll(Context context) {
        String text = ReviewStore.allAsText(context);
        if (text.isEmpty()) {
            Toast.makeText(context, "还没有复盘", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("复盘", text));
        Toast.makeText(context, "已复制 " + ReviewStore.all(context).size() + " 天复盘",
                Toast.LENGTH_SHORT).show();
    }

    /** 只复制今天那几条（复盘页、悬浮窗的「复制」用）。 */
    static void copyToday(Context context) {
        boolean includeDone = ReviewStore.includeDoneInCopy(context);
        String text = includeDone
                ? ReviewStore.timelineAsText(context, true)
                : ReviewStore.read(context).trim();
        if (text.isEmpty()) {
            Toast.makeText(context, "今天还没写", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("复盘", text));
        Toast.makeText(context,
                includeDone && ReviewStore.hasDoneToday(context)
                        ? "已复制今天的复盘（含完成记录）" : "已复制今天的复盘",
                Toast.LENGTH_SHORT).show();
    }

    /** 复制某一天那几条（统计页用）。 */
    static void copyDay(Context context, String dayKey) {
        boolean includeDone = dayKey.equals(ReviewStore.dayKey())
                && ReviewStore.includeDoneInCopy(context);
        String text = includeDone
                ? ReviewStore.timelineAsText(context, true)
                : ReviewStore.read(context, dayKey).trim();
        if (text.isEmpty()) {
            Toast.makeText(context, "这一天还没写", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("复盘", text));
        Toast.makeText(context, "已复制 " + friendlyDay(dayKey) + " 的复盘", Toast.LENGTH_SHORT).show();
    }

    /** 2026-11-20 → 11月20日 周四。 */
    static String friendlyDay(String key) {
        try {
            java.util.Date date = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                    .parse(key);
            return date == null ? key
                    : new java.text.SimpleDateFormat("M月d日 EEE", java.util.Locale.CHINA).format(date);
        } catch (Exception ignored) {
            return key;
        }
    }
}
