package io.iftech.healthreminder;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

final class CompanionSubject {
    static final String TITLE = "subject_title";
    static final String SOURCE = "subject_source";
    static final String COLOR = "subject_color";
    static final CompanionSubject EMPTY = new CompanionSubject("", -1, -1);

    final String title;
    final int source;
    final int color;

    CompanionSubject(String title, int source, int color) {
        this.title = title == null ? "" : title.trim();
        this.source = source;
        this.color = color;
    }

    interface Picked { void onPicked(CompanionSubject value); }

    String label() {
        return title.isEmpty() ? "事项（选填）" : title;
    }

    Intent put(Intent intent) {
        return intent.putExtra(TITLE, title).putExtra(SOURCE, source).putExtra(COLOR, color);
    }

    static CompanionSubject read(Intent intent) {
        return new CompanionSubject(intent.getStringExtra(TITLE),
                intent.getIntExtra(SOURCE, -1), intent.getIntExtra(COLOR, -1));
    }

    static void choose(Activity activity, CompanionSubject initial, Picked picked) {
        FormKit.options(activity, "专注事项", new String[]{"选待办", "自己填写", "留空"}, -1, which -> {
            if (which == 0) {
                List<ReminderSettings.Rule> pending = new ArrayList<>();
                long day = ReminderRecord.dayStart(System.currentTimeMillis());
                for (ReminderSettings.Rule task : Tasks.today(activity)) {
                    if (ReminderSettings.completedAt(activity, task.id, day) == 0) pending.add(task);
                }
                if (pending.isEmpty()) {
                    android.widget.Toast.makeText(activity, "今天没有待办", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                String[] names = new String[pending.size()];
                for (int i = 0; i < names.length; i++) names[i] = pending.get(i).title;
                FormKit.options(activity, "待办事项", names, -1, index -> {
                    ReminderSettings.Rule task = pending.get(index);
                    picked.onPicked(new CompanionSubject(task.title, task.id, task.color));
                });
            } else if (which == 1) {
                EditText input = FormKit.textInput(activity, "想专注做什么？", initial.title);
                LinearLayout box = new LinearLayout(activity);
                box.setPadding(FormKit.dp(activity, 18), FormKit.dp(activity, 10),
                        FormKit.dp(activity, 18), 0);
                box.addView(input, new LinearLayout.LayoutParams(-1, -2));
                FormKit.showStyled(activity, new AlertDialog.Builder(activity)
                        .setTitle("专注事项").setView(box).setNegativeButton("取消", null)
                        .setPositiveButton("确定", (d, w) -> picked.onPicked(
                                new CompanionSubject(input.getText().toString(), -1, -1))).create());
            } else picked.onPicked(EMPTY);
        });
    }
}
