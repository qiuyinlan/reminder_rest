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
 * 子任务批量删除的批次快照。只保存被删的子任务、单独提醒覆盖和删除前的存储位置；
 * 撤销时只把当前已经不存在的 id 合回去，不写回整库快照，也不覆盖撤销前的新操作。
 */
final class SubtaskDeleteUndo {
    static final long UNDO_WINDOW_MS = 8000L;

    private SubtaskDeleteUndo() { }

    static final class SavedSubtask {
        final ReminderSettings.Rule rule;
        final SingleReminder.SavedSpecs specs;
        final int ruleIndex;

        SavedSubtask(ReminderSettings.Rule rule, SingleReminder.SavedSpecs specs, int ruleIndex) {
            this.rule = rule;
            this.specs = specs;
            this.ruleIndex = ruleIndex;
        }
    }

    static final class Batch {
        final int parentId;
        final List<SavedSubtask> entries;
        final long expiresAt;

        Batch(int parentId, List<SavedSubtask> entries, long expiresAt) {
            this.parentId = parentId;
            this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
            this.expiresAt = expiresAt;
        }

        int count() {
            return entries.size();
        }

        /** 与任务批次快照保持同名，方便调用方统一显示数量。 */
        int taskCount() {
            return entries.size();
        }

        boolean expired(long now) {
            return expiresAt <= now;
        }
    }

    /**
     * 记下这一批子任务要删什么，删完返回快照。只认当前父任务/父习惯下的子任务模块，
     * 不会误删父任务、父习惯或别的父级下面的子任务。
     */
    static Batch deleteSubtasks(Context context, int parentId, List<Integer> ids, long now) {
        if (context == null || ids == null || ids.isEmpty()) return null;
        List<ReminderSettings.Rule> currentRules = ReminderSettings.rules(context);
        Map<Integer, ReminderSettings.Rule> byId = new HashMap<>();
        Map<Integer, Integer> ruleRank = new HashMap<>();
        for (int i = 0; i < currentRules.size(); i++) {
            byId.put(currentRules.get(i).id, currentRules.get(i));
            ruleRank.put(currentRules.get(i).id, i);
        }
        String parentKey = Subtasks.parentKey(parentId);
        List<SavedSubtask> targets = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (Integer id : ids) {
            if (id == null || !seen.add(id)) continue;
            ReminderSettings.Rule rule = byId.get(id);
            if (rule == null || !rule.isSubtaskModule()) continue;
            if (!parentKey.equals(rule.deckId)) continue;
            Integer index = ruleRank.get(rule.id);
            targets.add(new SavedSubtask(rule,
                    SingleReminder.snapshotSpecs(context, rule.id),
                    index == null ? Integer.MAX_VALUE : index));
        }
        if (targets.isEmpty()) return null;

        Batch batch = new Batch(parentId, targets, now + UNDO_WINDOW_MS);
        for (SavedSubtask saved : batch.entries) {
            ReminderSettings.deleteRule(context, saved.rule.id);
        }
        return batch;
    }

    /**
     * 把快照合回当前数据。只添加已经不存在的 id；同 id 已被新操作占用、或应用里
     * 已经存在该子任务时跳过，重复调用也不会改回用户后来的修改。
     *
     * @return 成功恢复的子任务数
     */
    static int restore(Context context, Batch batch) {
        if (context == null || batch == null || batch.entries.isEmpty()) return 0;
        List<ReminderSettings.Rule> current = new ArrayList<>(ReminderSettings.rules(context));
        Set<Integer> existing = new HashSet<>();
        for (ReminderSettings.Rule rule : current) existing.add(rule.id);

        List<SavedSubtask> added = new ArrayList<>();
        for (SavedSubtask saved : batch.entries) {
            if (!existing.add(saved.rule.id)) continue;
            added.add(saved);
        }
        if (added.isEmpty()) return 0;

        // 删除期间可能又加了新子任务并占用了原来的 step；新子任务优先保留自己的位置，
        // 被挤到的旧子任务按原 step 顺序排到当前父级最后面，避免恢复出重复顺序。
        Map<Integer, Integer> assignedSteps = adjustedSteps(current, batch, added);

        // 先按原存储位置插回规则列表，再合并其他字段；新子任务始终留在原处不丢。
        Collections.sort(added, (first, second) -> {
            int byIndex = Integer.compare(first.ruleIndex, second.ruleIndex);
            return byIndex != 0 ? byIndex : Integer.compare(first.rule.id, second.rule.id);
        });
        for (SavedSubtask saved : added) {
            ReminderSettings.Rule rule = withStepIfChanged(saved.rule, assignedSteps.get(saved.rule.id));
            int index = Math.max(0, Math.min(saved.ruleIndex, current.size()));
            current.add(index, rule);
        }

        // saveRules 只对新增 id 重排闹钟，已有规则原样保留。
        ReminderSettings.saveRules(context, current);
        for (SavedSubtask saved : added) {
            SingleReminder.restoreSpecs(context, saved.rule.id, saved.specs);
        }
        return added.size();
    }

    private static ReminderSettings.Rule withStepIfChanged(ReminderSettings.Rule rule, Integer step) {
        if (step == null || step == rule.step) return rule;
        return rule.withStep(step);
    }

    /**
     * 计算因新子任务占用 step 而需要挪位的旧子任务。返回空表示没有冲突。
     */
    private static Map<Integer, Integer> adjustedSteps(List<ReminderSettings.Rule> current,
                                                       Batch batch, List<SavedSubtask> added) {
        Map<Integer, Integer> result = new HashMap<>();
        String parentKey = Subtasks.parentKey(batch.parentId);
        Set<Integer> used = new HashSet<>();
        int maxStep = -1;
        Set<Integer> addedIds = new HashSet<>();
        for (SavedSubtask saved : added) addedIds.add(saved.rule.id);
        for (ReminderSettings.Rule rule : current) {
            if (addedIds.contains(rule.id)) continue;
            if (!rule.isSubtaskModule() || !parentKey.equals(rule.deckId)) continue;
            used.add(rule.step);
            if (rule.step > maxStep) maxStep = rule.step;
        }
        List<SavedSubtask> byStep = new ArrayList<>(added);
        Collections.sort(byStep, (first, second) -> {
            int byStepValue = Integer.compare(first.rule.step, second.rule.step);
            return byStepValue != 0 ? byStepValue : Integer.compare(first.rule.id, second.rule.id);
        });
        int next = maxStep + 1;
        for (SavedSubtask saved : byStep) {
            ReminderSettings.Rule rule = saved.rule;
            if (!rule.isSubtaskModule() || !parentKey.equals(rule.deckId)) continue;
            int step = rule.step;
            if (used.contains(step)) {
                while (used.contains(next)) next++;
                result.put(rule.id, next);
                used.add(next);
                next++;
            } else {
                used.add(step);
            }
        }
        return result;
    }
}
