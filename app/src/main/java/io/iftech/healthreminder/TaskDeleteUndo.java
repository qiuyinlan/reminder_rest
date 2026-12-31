package io.iftech.healthreminder;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 任务删除的批次快照。只保存被删的任务、子任务、单独提醒覆盖和删除前的排序位置；
 * 撤销时只把当前已经不存在的 id 合回去，不写回整库快照，也不覆盖撤销前的新操作。
 */
final class TaskDeleteUndo {
    static final long UNDO_WINDOW_MS = 8000L;

    private TaskDeleteUndo() { }

    static final class SavedRule {
        final ReminderSettings.Rule rule;
        final SingleReminder.SavedSpecs specs;
        final int ruleIndex;

        SavedRule(ReminderSettings.Rule rule, SingleReminder.SavedSpecs specs, int ruleIndex) {
            this.rule = rule;
            this.specs = specs;
            this.ruleIndex = ruleIndex;
        }
    }

    static final class Entry {
        final SavedRule task;
        final List<SavedRule> subtasks;
        final int orderIndex;

        Entry(SavedRule task, List<SavedRule> subtasks, int orderIndex) {
            this.task = task;
            this.subtasks = Collections.unmodifiableList(new ArrayList<>(subtasks));
            this.orderIndex = orderIndex;
        }
    }

    static final class Batch {
        final String module;
        final List<Entry> entries;
        final long expiresAt;

        Batch(String module, List<Entry> entries, long expiresAt) {
            this.module = module == null ? ReminderSettings.MODULE_TASK : module;
            this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
            this.expiresAt = expiresAt;
        }

        int taskCount() {
            return entries.size();
        }

        boolean expired(long now) {
            return expiresAt <= now;
        }
    }

    /**
     * 记下这一批任务要删什么，删完返回快照。只认任务模块，不会误删子任务或其它模块。
     * pending 状态由页面自己持有，Activity 销毁时自然释放。
     */
    static Batch deleteTasks(Context context, List<Integer> ids, long now) {
        if (context == null || ids == null || ids.isEmpty()) return null;
        List<ReminderSettings.Rule> currentRules = ReminderSettings.rules(context);
        Map<Integer, ReminderSettings.Rule> byId = new HashMap<>();
        Map<Integer, Integer> ruleRank = new HashMap<>();
        for (int i = 0; i < currentRules.size(); i++) {
            byId.put(currentRules.get(i).id, currentRules.get(i));
            ruleRank.put(currentRules.get(i).id, i);
        }
        List<ReminderSettings.Rule> targets = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (Integer id : ids) {
            if (id == null || !seen.add(id)) continue;
            ReminderSettings.Rule rule = byId.get(id);
            if (rule != null && rule.isTaskModule()) targets.add(rule);
        }
        if (targets.isEmpty()) return null;

        List<Integer> order = TaskOrder.normalize(context, ReminderSettings.MODULE_TASK);
        Map<Integer, Integer> rank = new HashMap<>();
        for (int i = 0; i < order.size(); i++) rank.put(order.get(i), i);

        List<Entry> entries = new ArrayList<>();
        for (ReminderSettings.Rule task : targets) {
            List<SavedRule> subtasks = new ArrayList<>();
            for (ReminderSettings.Rule subtask : Subtasks.of(context, task.id)) {
                Integer subIndex = ruleRank.get(subtask.id);
                subtasks.add(new SavedRule(subtask,
                        SingleReminder.snapshotSpecs(context, subtask.id),
                        subIndex == null ? Integer.MAX_VALUE : subIndex));
            }
            Integer index = rank.get(task.id);
            Integer ruleIndex = ruleRank.get(task.id);
            entries.add(new Entry(
                    new SavedRule(task, SingleReminder.snapshotSpecs(context, task.id),
                            ruleIndex == null ? Integer.MAX_VALUE : ruleIndex),
                    subtasks, index == null ? Integer.MAX_VALUE : index));
        }

        Batch batch = new Batch(ReminderSettings.MODULE_TASK, entries, now + UNDO_WINDOW_MS);
        Set<Integer> toDelete = new HashSet<>();
        for (Entry entry : batch.entries) {
            toDelete.add(entry.task.rule.id);
            for (SavedRule subtask : entry.subtasks) toDelete.add(subtask.rule.id);
        }
        ReminderSettings.deleteRules(context, toDelete);
        return batch;
    }

    /**
     * 把快照合回当前数据。只添加已经不存在的 id；同 id 已被新操作占用、或应用里
     * 已经存在该任务时跳过，重复调用也不会改回用户后来的修改。
     *
     * @return 成功恢复的任务数（不含子任务）
     */
    static int restore(Context context, Batch batch) {
        if (context == null || batch == null || batch.entries.isEmpty()) return 0;
        List<ReminderSettings.Rule> current = new ArrayList<>(ReminderSettings.rules(context));
        Set<Integer> existing = new HashSet<>();
        for (ReminderSettings.Rule rule : current) existing.add(rule.id);

        List<SavedRule> added = new ArrayList<>();
        Map<Integer, Integer> positions = new HashMap<>();
        int restoredTasks = 0;
        for (Entry entry : batch.entries) {
            int taskId = entry.task.rule.id;
            // id 被别的东西占用时，连它的子任务一起跳过，绝不覆盖现有规则。
            if (!existing.add(taskId)) continue;
            added.add(entry.task);
            positions.put(taskId, entry.orderIndex);
            restoredTasks++;
            for (SavedRule subtask : entry.subtasks) {
                if (!existing.add(subtask.rule.id)) continue;
                added.add(subtask);
            }
        }
        if (added.isEmpty()) return 0;

        // 先按原存储位置插回规则列表，再合并其他字段；新任务始终留在原处不丢。
        Collections.sort(added, (first, second) -> {
            int byIndex = Integer.compare(first.ruleIndex, second.ruleIndex);
            return byIndex != 0 ? byIndex : Integer.compare(first.rule.id, second.rule.id);
        });
        for (SavedRule saved : added) {
            int index = Math.max(0, Math.min(saved.ruleIndex, current.size()));
            current.add(index, saved.rule);
        }

        // saveRules 只对新增 id 重排闹钟，已有规则原样保留。
        ReminderSettings.saveRules(context, current);
        for (SavedRule saved : added) {
            SingleReminder.restoreSpecs(context, saved.rule.id, saved.specs);
        }
        if (!positions.isEmpty()) TaskOrder.restore(context, batch.module, positions);
        return restoredTasks;
    }
}
