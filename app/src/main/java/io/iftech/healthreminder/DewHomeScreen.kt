package io.iftech.healthreminder

import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 新版首页（Compose）。
 *
 * 页面只有一个主角：今日任务卡。其余模块全部让位。
 * 所有取色/字号/曲线都来自 Dew。
 */
@Composable
fun DewHomeScreen(
    context: Context,
    onOpenTasks: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var tick by remember { mutableIntStateOf(0) }

    val habitDone = remember(tick) { DailyQuest.habitCount(context) }
    val taskDone = remember(tick) { DailyQuest.taskCount(context) }
    val streak = remember(tick) { GameProgress.getGlobalStreak(context) }
    val level = remember(tick) { DailyQuest.level(context) }
    val expProgress = remember(tick) { DailyQuest.levelProgress(context) }
    val bonusReady = remember(tick) { DailyQuest.bonusAvailable(context) }
    val remindersOn = remember(tick) { ReminderSettings.enabled(context) }

    val quests = remember(tick) { DailyQuest.quests(context) }
    val totalDone = habitDone + taskDone
    // 进度条按今天实际要做的事算，不再用「完成 N 个微习惯 + N 项任务」这种字数目标
    val totalTarget = remember(tick) {
        val dayStart = GameProgress.dayStart(System.currentTimeMillis())
        val tasks = Tasks.today(context).count {
            !ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK, it.title, dayStart)
        }
        val habits = Habits.todayScheduled(context)
        (tasks + if (habits.isNotEmpty()) habits.size else Habits.all(context).size)
            .coerceAtLeast(1)
    }

    Box(Modifier.fillMaxSize().background(Dew.Bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(18.dp))
            Header(onOpenSettings)
            Spacer(Modifier.height(14.dp))

            StaggeredIn(0) {
                QuestCard(
                    context = context,
                    quests = quests,
                    habitDone = habitDone,
                    taskDone = taskDone,
                    totalDone = totalDone,
                    totalTarget = totalTarget,
                    streak = streak,
                    level = level,
                    expProgress = expProgress,
                    bonusReady = bonusReady,
                    refreshKey = tick,
                    onRefresh = { tick++ },
                    onOpenTasks = onOpenTasks
                )
            }

            Spacer(Modifier.height(12.dp))
            StaggeredIn(1) { BodyNoteRow(context) }

            Spacer(Modifier.height(12.dp))
            StaggeredIn(2) { ReminderRow(context, remindersOn, taskDone, totalTarget) }

            Spacer(Modifier.height(28.dp))
        }

        // 噪点：极淡一层，制造纸面质感，不拦触摸
        Box(
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    drawContent()
                    drawNoise(Dew.Ink.copy(alpha = 0.05f))
                }
        )
    }
}

@Composable
private fun Header(onOpenSettings: () -> Unit) {
    val dateText = remember {
        SimpleDateFormat("M月d日  E", Locale.CHINA).format(Date())
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(dateText, style = MaterialTheme.typography.bodySmall, color = Dew.InkFaint)
            Spacer(Modifier.height(4.dp))
            Text("今天", style = MaterialTheme.typography.headlineMedium, color = Dew.Ink)
        }
        Pressable(onClick = onOpenSettings) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(Dew.ShapeCard)
                    .background(Dew.GlassFill)
                    .border(1.dp, Dew.GlassBorder, Dew.ShapeCard),
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(16.dp)) {
                    val w = size.width
                    val h = size.height
                    // 三条横线的「设置」图标
                    for (i in 0..2) {
                        val y = h * (0.25f + i * 0.25f)
                        drawLine(Dew.InkSoft, Offset(0f, y), Offset(w, y), 1.6.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestCard(
    context: Context,
    quests: List<DailyQuest.Quest>,
    habitDone: Int,
    taskDone: Int,
    totalDone: Int,
    totalTarget: Int,
    streak: Int,
    level: Int,
    expProgress: Int,
    bonusReady: Boolean,
    refreshKey: Int,
    onRefresh: () -> Unit,
    onOpenTasks: () -> Unit
) {
    GlassCard {
        // 顶部英雄层：旧版同款「渐变绿」底 + 会呼吸摇摆的豆芽
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFFEDF8F1), Color(0xFFDDF0E6))
                    )
                )
                .padding(7.dp)
        ) {
            val mascotRef = remember { arrayOfNulls<HomeMascotView>(1) }
            val dayKey = remember {
                SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
            }
            val fxPrefs = remember { context.getSharedPreferences("game_fx", Context.MODE_PRIVATE) }
            var lastDone by remember {
                mutableIntStateOf(
                    if (dayKey == fxPrefs.getString("last_day", "")) {
                        fxPrefs.getInt("last_completed", -1)
                    } else -1
                )
            }
            LaunchedEffect(totalDone) {
                if (lastDone >= 0 && totalDone > lastDone) mascotRef[0]?.bounce()
                lastDone = totalDone
                fxPrefs.edit().putString("last_day", dayKey)
                    .putInt("last_completed", totalDone).apply()
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 2.dp,
                        shape = RoundedCornerShape(14.dp),
                        ambientColor = Dew.ShadowAmbient,
                        spotColor = Dew.ShadowSpot
                    )
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFFC4ECDA), Color(0xFFF7FDFB))
                        )
                    )
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AndroidView(
                    factory = { ctx -> HomeMascotView(ctx).also { mascotRef[0] = it } },
                    modifier = Modifier.size(82.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "今日进度",
                            style = MaterialTheme.typography.labelLarge,
                            color = Dew.InkSoft
                        )
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier
                                .clip(Dew.ShapeSmall)
                                .background(Dew.PastelCream)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                "Lv.$level · $expProgress/100",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 9.sp),
                                color = Dew.Accent
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            "$totalDone",
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontSize = 32.sp,
                                lineHeight = 34.sp
                            ),
                            color = Dew.Accent
                        )
                        Text(
                            " / $totalTarget",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                            color = Dew.InkSoft,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                        Spacer(Modifier.weight(1f))
                        StreakPill(streak)
                    }
                    Spacer(Modifier.height(5.dp))
                    SegmentBar(
                        total = totalTarget,
                        filled = totalDone.coerceAtMost(totalTarget),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(5.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChestIcon(filled = totalDone >= totalTarget)
                        Spacer(Modifier.width(5.dp))
                        Text(
                            motivationText(totalDone, totalTarget, bonusReady),
                            style = MaterialTheme.typography.bodySmall,
                            color = Dew.InkSoft,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // 今日任务标题：目标设几条就铺几行，每行直接是抽到的那个任务/微习惯
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("今日任务", style = MaterialTheme.typography.labelLarge, color = Dew.InkFaint)
            Spacer(Modifier.weight(1f))
            Text(
                "全清 +40 经验",
                style = MaterialTheme.typography.bodySmall,
                color = Dew.WarnInk
            )
        }

        Spacer(Modifier.height(6.dp))

        var drawTick by remember { mutableIntStateOf(0) }
        val draws = remember(drawTick, refreshKey) { assignDraws(context, quests) }
        quests.forEachIndexed { index, quest ->
            DrawnQuestRow(
                context = context,
                item = draws.getOrNull(index),
                source = quest.source,
                progress = DailyQuest.questProgress(context, quest).coerceAtMost(quest.target),
                target = quest.target,
                onJump = onOpenTasks,
                onRedraw = {
                    redrawSlot(context, quests, index)
                    drawTick++
                    onRefresh()
                },
                onHide = {
                    PickedStore.setHidden(context, quest.key, true)
                    drawTick++
                }
            )
            if (index != quests.lastIndex) Spacer(Modifier.height(12.dp))
        }

        if (bonusReady) {
            Spacer(Modifier.height(12.dp))
            PrimaryButton(text = "领取完成奖励  +40 经验") {
                DailyQuest.claimAllBonus(context)
                DailyQuest.advanceSprint(context)
                onRefresh()
            }
        }
    }
}

@Composable
private fun StreakPill(streak: Int) {
    Box(
        Modifier
            .clip(Dew.ShapePill)
            .background(Dew.PastelCream)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            if (streak > 0) "连续 $streak 天" else "今天开个头",
            style = MaterialTheme.typography.bodySmall,
            color = Dew.WarnInk
        )
    }
}

private fun motivationText(done: Int, target: Int, bonusReady: Boolean): String = when {
    target <= 0 -> "今天没有安排任务"
    done >= target && bonusReady -> "全部完成，去领 +40 经验"
    done >= target -> "今日全清，明天继续"
    done == 0 -> "先做一个，点亮第一格"
    target - done <= 2 -> "还差 ${target - done} 件就全清"
    else -> "今天已完成 $done 件，保持节奏"
}

/**
 * 主页「今日任务」的一行：显示系统分给这一行的任务/微习惯（各行互不重复），
 * 右边「换」重新抽一条，「隐藏」把这条收起来。
 */
@Composable
private fun DrawnQuestRow(
    context: Context,
    item: DrawnItem?,
    source: String,
    progress: Int,
    target: Int,
    onJump: () -> Unit,
    onRedraw: () -> Unit,
    onHide: () -> Unit
) {
    val done = progress >= target
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            JumpDot(active = done, onClick = onJump)
            Spacer(Modifier.width(10.dp))
            Text(
                when {
                    item != null -> item.title
                    else -> if (source == "habit") "今天的微习惯都挑完了" else "今天的任务都挑完了"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (done) Dew.InkFaint else Dew.Ink,
                textDecoration = if (done) TextDecoration.LineThrough else null,
                maxLines = 1,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = item != null) {
                        val shown = item ?: return@clickable
                        val parentId = if (shown.kind == KIND_HABIT) Habits.parentId(shown.id) else shown.id
                        openSubtaskPage(context, parentId, shown.title)
                    }
            )
            Text(
                "$progress/$target",
                style = MaterialTheme.typography.labelLarge,
                color = Dew.Accent
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(Dew.ShapePill)
                    .background(Dew.Accent.copy(alpha = 0.12f))
                    .clickable(onClick = onRedraw)
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text("换", style = MaterialTheme.typography.bodySmall, color = Dew.Accent)
            }
            Spacer(Modifier.width(6.dp))
            HideChip(onHide = onHide)
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.padding(start = 34.dp)) {
            SegmentBar(total = target, filled = progress, modifier = Modifier.fillMaxWidth())
        }
        val shown = item
        if (shown != null && !done) {
            // 只补一行子任务，不再重复一遍任务名
            SubtaskStrip(context = context, item = shown, onChanged = onRedraw)
        }
    }
}

/** 给每一行分配一条互不重复的任务/微习惯；已经抽过且还有效的沿用。 */
private fun assignDraws(context: Context, quests: List<DailyQuest.Quest>): List<DrawnItem?> {
    val used = HashSet<String>()
    val result = ArrayList<DrawnItem?>(quests.size)
    for (quest in quests) {
        val saved = if (PickedStore.isHidden(context, quest.key)) null
            else resolveDrawn(context, quest.source, PickedStore.load(context, quest.key))
        if (saved != null && used.add(keyOf(saved))) {
            result.add(saved)
            continue
        }
        val next = drawOneExcluding(context, quest.source, used)
        if (next == null) {
            result.add(null)
        } else {
            used.add(keyOf(next))
            PickedStore.save(context, quest.key, next)
            PickedStore.setHidden(context, quest.key, false)
            result.add(next)
        }
    }
    return result
}

/** 某一行点「换」：把其他行已占用的排除掉，再抽一条。 */
private fun redrawSlot(context: Context, quests: List<DailyQuest.Quest>, index: Int) {
    val used = HashSet<String>()
    quests.forEachIndexed { i, quest ->
        if (i == index) return@forEachIndexed
        val other = resolveDrawn(context, quest.source, PickedStore.load(context, quest.key)) ?: return@forEachIndexed
        used.add(keyOf(other))
    }
    val quest = quests[index]
    val next = drawOneExcluding(context, quest.source, used) ?: return
    PickedStore.save(context, quest.key, next)
    PickedStore.setHidden(context, quest.key, false)
}

private fun keyOf(item: DrawnItem): String = item.kind.toString() + ":" + item.id

/** 从池子里抽一条没用过的；都抽完了就返回 null，宁可空着也不重复。 */
private fun drawOneExcluding(context: Context, source: String, used: Set<String>): DrawnItem? {
    val pool: List<DrawnItem> = if (source == "habit") {
        val scheduled = Habits.todayScheduled(context)
        val list = if (scheduled.isNotEmpty()) scheduled else Habits.all(context)
        list.map { DrawnItem(KIND_HABIT, it.id, it.title) }
    } else {
        val dayStart = GameProgress.dayStart(System.currentTimeMillis())
        val today = Tasks.today(context).filterNot {
            ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK, it.title, dayStart)
        }
        today.map { DrawnItem(KIND_TASK, it.id, it.title.ifBlank { "未命名任务" }) }
    }
    val free = pool.filter { keyOf(it) !in used }
    if (free.isEmpty()) return null
    return free.random()
}

/** 主任务下面那一条横向子任务：跟任务页一样横着滑，点一下勾掉。 */
@Composable
private fun SubtaskStrip(context: Context, item: DrawnItem, onChanged: () -> Unit) {
    val parentId = if (item.kind == KIND_HABIT) Habits.parentId(item.id) else item.id
    val dayStart = GameProgress.dayStart(System.currentTimeMillis())
    val subs = remember(item.id, item.kind) { Subtasks.of(context, parentId) }
    if (subs.isEmpty()) return
    Box(Modifier.padding(start = 34.dp, top = 6.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Dew.Surface.copy(alpha = 0.55f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            subs.forEachIndexed { index, sub ->
                val subDone = Subtasks.doneToday(context, parentId, sub.title, dayStart)
                Row(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            Subtasks.toggle(context, parentId, sub.title, !subDone, dayStart)
                            onChanged()
                        }
                        .padding(horizontal = 3.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SubCheck(done = subDone)
                    Spacer(Modifier.width(5.dp))
                    Text(
                        sub.title,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        ),
                        color = if (subDone) Dew.InkFaint else Dew.Ink,
                        textDecoration = if (subDone) TextDecoration.LineThrough else null
                    )
                }
                if (index != subs.lastIndex) {
                    Text(
                        "→",
                        style = MaterialTheme.typography.bodySmall,
                        color = Dew.InkFaint,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }
        }
    }
}

/** 把存下来的那条对回最新的数据；删掉了就返回 null。 */
private fun resolveDrawn(context: Context, source: String, picked: DrawnItem?): DrawnItem? {
    val item = picked ?: return null
    return if (source == "habit") {
        val habit = Habits.all(context).firstOrNull { it.id == item.id } ?: return null
        DrawnItem(KIND_HABIT, habit.id, habit.title)
    } else {
        val task = ReminderSettings.ruleById(context, item.id) ?: return null
        // 今天已经勾掉了就换下一条，别让主人盯着一条做完的
        val dayStart = GameProgress.dayStart(System.currentTimeMillis())
        if (ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK, task.title, dayStart)) {
            return null
        }
        DrawnItem(KIND_TASK, task.id, task.title.ifBlank { "未命名任务" })
    }
}

@Composable
private fun QuestRow(
    context: Context,
    storeKey: String,
    title: String,
    source: String,
    progress: Int,
    target: Int,
    done: Boolean,
    onJump: () -> Unit,
    onRefresh: () -> Unit
) {
    var picked by remember(storeKey) { mutableStateOf(PickedStore.load(context, storeKey)) }
    var notice by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            JumpDot(active = done, onClick = onJump)
            Spacer(Modifier.width(10.dp))
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (done) Dew.InkFaint else Dew.Ink,
                textDecoration = if (done) TextDecoration.LineThrough else null,
                modifier = Modifier.weight(1f)
            )
            if (done) {
                Box(
                    Modifier
                        .clip(Dew.ShapePill)
                        .background(
                            Brush.linearGradient(listOf(Dew.AccentBright, Dew.Accent))
                        )
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text("已完成", style = MaterialTheme.typography.bodySmall, color = Color.White)
                }
            } else {
                Text(
                    "$progress/$target",
                    style = MaterialTheme.typography.labelLarge,
                    color = Dew.Accent
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(Dew.ShapePill)
                    .background(Dew.Accent.copy(alpha = 0.12f))
                    .clickable {
                        val next = drawOne(context, source, picked)
                        if (next == null) {
                            notice = if (source == "habit") "今天没有微习惯" else "今天没有任务"
                        } else {
                            picked = next
                            notice = null
                            PickedStore.save(context, storeKey, next)
                        }
                    }
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    "抽一个",
                    style = MaterialTheme.typography.bodySmall,
                    color = Dew.Accent
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.padding(start = 34.dp)) {
            SegmentBar(total = target, filled = progress, modifier = Modifier.fillMaxWidth())
        }
        val shown = picked
        if (shown != null) {
            PickedItemCard(
                context = context,
                item = shown,
                onChanged = onRefresh,
                onHide = {
                    picked = null
                    PickedStore.clear(context, storeKey)
                }
            )
        }
        val hint = notice
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = Dew.InkFaint,
                modifier = Modifier.padding(start = 34.dp, top = 4.dp)
            )
        }
    }
}

private const val KIND_HABIT = 0
private const val KIND_TASK = 1

/** 抽到的那一条：kind 区分微习惯 / 任务，id 用来回查最新数据。 */
private data class DrawnItem(val kind: Int, val id: Int, val title: String)

/** 抽到的条目要在离开首页后还在，所以落进 SharedPreferences，而不是只放 Compose state。 */
private object PickedStore {
    private const val PREFS = "home_pick"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context, key: String): DrawnItem? {
        val raw = prefs(context).getString(key, null) ?: return null
        val parts = raw.split("|", limit = 3)
        if (parts.size < 3) return null
        val kind = parts[0].toIntOrNull() ?: return null
        val id = parts[1].toIntOrNull() ?: return null
        return DrawnItem(kind, id, parts[2])
    }

    fun save(context: Context, key: String, item: DrawnItem) {
        prefs(context).edit()
            .putString(key, "${item.kind}|${item.id}|${item.title}")
            .apply()
    }

    fun clear(context: Context, key: String) {
        prefs(context).edit().remove(key).apply()
    }

    /** 这一行今天被主人「隐藏」了没有。 */
    fun isHidden(context: Context, key: String): Boolean =
        prefs(context).getBoolean("hidden_" + key, false)

    fun setHidden(context: Context, key: String, hidden: Boolean) {
        prefs(context).edit().putBoolean("hidden_" + key, hidden).apply()
    }

    /** 首页「今日任务」抽到的那条任务 id，-1 表示没有。 */
    fun loadTaskId(context: Context): Int =
        prefs(context).getInt(KEY_TASK, -1)

    fun saveTaskId(context: Context, id: Int) {
        prefs(context).edit().putInt(KEY_TASK, id).apply()
    }

    private const val KEY_TASK = "picked_task_id"
}

/** 从今天的微习惯 / 任务里随机抽一个；连点会避开上一次抽到的那个。 */
private fun drawOne(context: Context, source: String, previous: DrawnItem?): DrawnItem? {
    val pool: List<DrawnItem> = if (source == "habit") {
        val scheduled = Habits.todayScheduled(context)
        val list = if (scheduled.isNotEmpty()) scheduled else Habits.all(context)
        list.map { DrawnItem(KIND_HABIT, it.id, it.title) }
    } else {
        val today = Tasks.today(context)
        val list = if (today.isNotEmpty()) today else Tasks.all(context)
        list.map { DrawnItem(KIND_TASK, it.id, it.title.ifBlank { "未命名任务" }) }
    }
    if (pool.isEmpty()) return null
    val choices = if (pool.size > 1 && previous != null) {
        pool.filter { !(it.kind == previous.kind && it.id == previous.id) }
    } else pool
    return choices.random()
}

/** 抽到后直接按任务页的样子铺开：主条目 + 子任务，勾选立即写回同一份进度。 */
@Composable
private fun PickedItemCard(
    context: Context,
    item: DrawnItem,
    onChanged: () -> Unit,
    onHide: () -> Unit
) {
    val dayStart = GameProgress.dayStart(System.currentTimeMillis())
    if (item.kind == KIND_HABIT) {
        val habit = Habits.all(context).firstOrNull { it.id == item.id }
        if (habit != null) {
            val parentId = Habits.parentId(habit.id)
            val subs = Subtasks.of(context, parentId)
            InlineTaskCard(
                title = habit.title,
                done = Habits.isCompletedToday(context, habit.id, dayStart),
                subs = subs.map { it to Subtasks.doneToday(context, parentId, it.title, dayStart) },
                onToggleMain = {
                    Habits.toggleCompletion(context, habit.id, dayStart,
                        !Habits.isCompletedToday(context, habit.id, dayStart))
                    onChanged()
                },
                onToggleSub = { sub, subDone ->
                    Subtasks.toggle(context, parentId, sub.title, subDone, dayStart)
                    onChanged()
                },
                onOpen = { openSubtaskPage(context, parentId, habit.title) },
                onHide = onHide
            )
        } else {
            MissingItem("这个微习惯已经删了", onHide)
        }
    } else {
        val task = ReminderSettings.ruleById(context, item.id)
        if (task != null) {
            val subs = Subtasks.of(context, task.id)
            InlineTaskCard(
                title = task.title.ifBlank { "未命名任务" },
                done = ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK,
                    task.title, dayStart),
                subs = subs.map { it to Subtasks.doneToday(context, task.id, it.title, dayStart) },
                onToggleMain = {
                    TaskInlineToggle.setMainDone(context, task, dayStart,
                        !ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK,
                            task.title, dayStart))
                    onChanged()
                },
                onToggleSub = { sub, subDone ->
                    Subtasks.toggle(context, task.id, sub.title, subDone, dayStart)
                    onChanged()
                },
                onOpen = { openSubtaskPage(context, task.id, task.title) },
                onHide = onHide
            )
        } else {
            MissingItem("这个任务已经删了", onHide)
        }
    }
}

@Composable
private fun MissingItem(message: String, onHide: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 34.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = Dew.InkFaint,
            modifier = Modifier.weight(1f)
        )
        HideChip(onHide)
    }
}

@Composable
private fun InlineTaskCard(
    title: String,
    done: Boolean,
    subs: List<Pair<ReminderSettings.Rule, Boolean>>,
    onToggleMain: () -> Unit,
    onToggleSub: (ReminderSettings.Rule, Boolean) -> Unit,
    onOpen: () -> Unit,
    onHide: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 34.dp, top = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF2FBF6))
            .border(1.dp, Dew.Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TaskCheck(done = done, onClick = onToggleMain)
            Spacer(Modifier.width(10.dp))
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (done) Dew.InkFaint else Dew.Ink,
                textDecoration = if (done) TextDecoration.LineThrough else null,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onOpen)
                    .padding(vertical = 2.dp)
            )
            Text(
                "›",
                style = MaterialTheme.typography.titleMedium,
                color = Dew.InkFaint,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            HideChip(onHide)
        }
        if (subs.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Dew.Surface.copy(alpha = 0.55f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                subs.forEachIndexed { index, pair ->
                    val sub = pair.first
                    val subDone = pair.second
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onToggleSub(sub, subDone) }
                            .padding(horizontal = 3.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SubCheck(done = subDone)
                        Spacer(Modifier.width(5.dp))
                        Text(
                            sub.title,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            ),
                            color = if (subDone) Dew.InkFaint else Dew.Ink,
                            textDecoration = if (subDone) TextDecoration.LineThrough else null
                        )
                    }
                    if (index != subs.lastIndex) {
                        Text(
                            "→",
                            style = MaterialTheme.typography.bodySmall,
                            color = Dew.InkFaint,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskCheck(done: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(if (done) Dew.Accent else Color.Transparent)
            .border(2.dp, if (done) Color.Transparent else Dew.InkFaint, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (done) {
            Canvas(Modifier.size(11.dp)) {
                val w = size.width
                val h = size.height
                drawLine(Color.White, Offset(w * 0.12f, h * 0.55f),
                    Offset(w * 0.42f, h * 0.85f), 1.8.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White, Offset(w * 0.42f, h * 0.85f),
                    Offset(w * 0.9f, h * 0.2f), 1.8.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun HideChip(onHide: () -> Unit) {
    Text(
        "隐藏",
        style = MaterialTheme.typography.bodySmall,
        color = Dew.InkFaint,
        modifier = Modifier
            .clip(Dew.ShapePill)
            .background(Dew.Surface.copy(alpha = 0.7f))
            .clickable(onClick = onHide)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

private fun openSubtaskPage(context: Context, parentId: Int, title: String) {
    val intent = Intent(context, SubtaskActivity::class.java)
        .putExtra(SubtaskActivity.EXTRA_PARENT_ID, parentId)
        .putExtra(SubtaskActivity.EXTRA_PARENT_TITLE, title)
    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

@Composable
private fun SubCheck(done: Boolean) {
    Box(
        Modifier
            .size(15.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(if (done) Dew.Accent else Color.Transparent)
            .border(1.dp, if (done) Color.Transparent else Dew.InkFaint, RoundedCornerShape(3.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (done) {
            Canvas(Modifier.size(7.dp)) {
                val w = size.width
                val h = size.height
                drawLine(Color.White, Offset(0f, h * 0.55f), Offset(w * 0.4f, h * 0.9f),
                    1.4.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White, Offset(w * 0.4f, h * 0.9f), Offset(w, h * 0.15f),
                    1.4.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

/** 行首圆形跳转按钮：浅绿底箭头，完成后实心绿勾。 */
@Composable
private fun JumpDot(active: Boolean, onClick: () -> Unit) {
    Pressable(onClick = onClick) {
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(
                    if (active) Brush.linearGradient(listOf(Dew.AccentBright, Dew.Accent))
                    else Brush.linearGradient(listOf(Color(0xFFEAF7F0), Color(0xFFE0F2E7)))
                )
                .border(
                    1.dp,
                    if (active) Color.Transparent else Dew.Primary.copy(alpha = 0.5f),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(if (active) 11.dp else 8.dp)) {
                val w = size.width
                val h = size.height
                if (active) {
                    // 勾
                    drawLine(Color.White, Offset(w * 0.12f, h * 0.55f), Offset(w * 0.42f, h * 0.85f), 1.8.dp.toPx(), StrokeCap.Round)
                    drawLine(Color.White, Offset(w * 0.42f, h * 0.85f), Offset(w * 0.9f, h * 0.2f), 1.8.dp.toPx(), StrokeCap.Round)
                } else {
                    // 右箭头
                    drawLine(Dew.Accent, Offset(w * 0.25f, 0f), Offset(w * 0.8f, h / 2f), 1.6.dp.toPx(), StrokeCap.Round)
                    drawLine(Dew.Accent, Offset(w * 0.25f, h), Offset(w * 0.8f, h / 2f), 1.6.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

/** 分段进度条：每格圆角 2dp，完成即亮绿。 */
@Composable
private fun SegmentBar(total: Int, filled: Int, modifier: Modifier = Modifier) {
    val segments = total.coerceAtLeast(1)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(segments) { i ->
            Box(
                Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (i < filled) Dew.Accent else Dew.Track)
            )
        }
    }
}



/** 宝箱小图标：自绘，不用 emoji。 */
@Composable
private fun ChestIcon(filled: Boolean) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val body = if (filled) Dew.AccentGold else Dew.InkFaint
        // 箱体
        drawRoundRect(
            color = body.copy(alpha = 0.85f),
            topLeft = Offset(w * 0.1f, h * 0.42f),
            size = Size(w * 0.8f, h * 0.48f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.1f)
        )
        // 箱盖
        drawRoundRect(
            color = body,
            topLeft = Offset(w * 0.06f, h * 0.24f),
            size = Size(w * 0.88f, h * 0.24f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.1f)
        )
        // 锁扣
        drawRect(
            color = Color.White.copy(alpha = 0.9f),
            topLeft = Offset(w * 0.42f, h * 0.42f),
            size = Size(w * 0.16f, h * 0.2f)
        )
    }
}

/** 大圆环：轨道浅绿，进度弧实心主绿，底下垫一层光晕。 */
@Composable
private fun ProgressRing(done: Int, total: Int, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(
        targetValue = if (total > 0) done.toFloat() / total else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "ring"
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val glow = 4.dp.toPx()
            val pad = stroke / 2f + glow
            val diameter = minOf(size.width, size.height) - pad * 2
            val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val arcSize = Size(diameter, diameter)

            drawArc(
                color = Dew.Track,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            if (animated > 0f) {
                drawArc(
                    color = Dew.Accent.copy(alpha = 0.18f),
                    startAngle = -90f,
                    sweepAngle = 360f * animated,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke + glow, cap = StrokeCap.Round)
                )
                drawArc(
                    color = Dew.Accent,
                    startAngle = -90f,
                    sweepAngle = 360f * animated,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (total > 0) "$done/$total" else "0",
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 22.sp, lineHeight = 26.sp),
                color = Dew.Ink
            )
            Text("今日", style = MaterialTheme.typography.bodySmall, color = Dew.InkSoft)
        }
    }
}

/** 玻璃卡：半透明白 + 极淡渐变 + 1dp 白边 + 绿调阴影。 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Column(
        modifier
            .fillMaxWidth()
            .shadow(
                elevation = 4.dp,
                shape = Dew.ShapeCard,
                ambientColor = Dew.ShadowAmbient,
                spotColor = Dew.ShadowSpot
            )
            .clip(Dew.ShapeCard)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFEAF8F1).copy(alpha = 0.96f), Color(0xFFDDF1E7).copy(alpha = 0.94f))
                )
            )
            .border(1.dp, Dew.GlassBorder, Dew.ShapeCard)
            .padding(16.dp),
        content = content
    )
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit) {
    Pressable(onClick = onClick) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(Dew.ShapeCard)
                .background(Brush.linearGradient(listOf(Dew.AccentBright, Dew.Accent)))
                .padding(vertical = 13.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(text, style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
    }
}

/** 按下缩到 0.98，松手弹回。 */
@Composable
private fun Pressable(onClick: () -> Unit, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 240f),
        label = "press"
    )
    Box(
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
    ) { content() }
}

/** 依次入场：淡入 + 上浮 12dp，每项延后 40ms。 */
@Composable
private fun StaggeredIn(index: Int, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(index * 60L)
        shown = true
    }
    val alpha by animateFloatAsState(
        if (shown) 1f else 0f,
        tween(320, easing = Dew.EaseOut),
        label = "fade"
    )
    val dy by animateDpAsState(
        if (shown) 0.dp else 12.dp,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "rise"
    )
    Box(Modifier.graphicsLayer { this.alpha = alpha }.offset(y = dy)) { content() }
}

@Composable
private fun BodyNoteRow(context: Context) {
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("今天身体怎么样", style = MaterialTheme.typography.labelLarge, color = Dew.Ink)
            Spacer(Modifier.weight(1f))
            Text("记一句", style = MaterialTheme.typography.bodySmall, color = Dew.Accent)
        }
    }
}

@Composable
private fun ReminderRow(context: Context, remindersOn: Boolean, done: Int, target: Int) {
    var on by remember { mutableStateOf(remindersOn) }
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (on) Dew.Accent else Dew.Track)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (on) "提醒运行中" else "提醒已暂停",
                    style = MaterialTheme.typography.labelLarge,
                    color = Dew.Ink
                )
                Text(
                    "今日 $done/$target 次",
                    style = MaterialTheme.typography.bodySmall,
                    color = Dew.InkSoft
                )
            }
            Switch(
                checked = on,
                onCheckedChange = {
                    on = it
                    ReminderSettings.setEnabled(context, it)
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = Dew.Accent,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = Dew.Track,
                    uncheckedBorderColor = Color.Transparent
                )
            )
        }
    }
}

/** 极淡噪点：固定种子，避免每帧变化。 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNoise(color: Color) {
    val step = 7.dp.toPx()
    val seed = 20261124
    var y = 0f
    var i = seed
    while (y < size.height) {
        var x = 0f
        while (x < size.width) {
            i = i * 1103515245 + 12345
            val v = ((i ushr 16) and 0xFF) / 255f
            if (v > 0.72f) {
                drawCircle(color, radius = 0.7.dp.toPx(), center = Offset(x, y))
            }
            x += step
        }
        y += step
    }
}


/**
 * 给旧 View 首页嵌入用的任务卡：自带数据读取与刷新，Java 侧直接 addView 即可。
 */
object DewQuestHost {
    @JvmStatic
    fun create(
        activity: android.app.Activity,
        onOpenTasks: Runnable,
        onRefresh: Runnable
    ): android.view.View {
        val cv = androidx.compose.ui.platform.ComposeView(activity)
        cv.setViewCompositionStrategy(
            androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        cv.setContent {
            DewTheme {
                SelfContainedQuest(
                    context = activity,
                    onJump = { onOpenTasks.run() },
                    onRefresh = { onRefresh.run() }
                )
            }
        }
        return cv
    }
}

@Composable
private fun SelfContainedQuest(
    context: Context,
    onJump: () -> Unit,
    onRefresh: () -> Unit
) {
    var tick by remember { mutableIntStateOf(0) }
    DailyQuest.ensureDay(context)

    val habitDone = remember(tick) { DailyQuest.habitCount(context) }
    val taskDone = remember(tick) { DailyQuest.taskCount(context) }
    val streak = remember(tick) { GameProgress.getGlobalStreak(context) }
    val level = remember(tick) { DailyQuest.level(context) }
    val expProgress = remember(tick) { DailyQuest.levelProgress(context) }
    val bonusReady = remember(tick) { DailyQuest.bonusAvailable(context) }
    val totalTarget = remember(tick) {
        val dayStart = GameProgress.dayStart(System.currentTimeMillis())
        val tasks = Tasks.today(context).count {
            !ReminderRecord.completedOn(context, ReminderSettings.MODULE_TASK, it.title, dayStart)
        }
        val habits = Habits.todayScheduled(context)
        (tasks + if (habits.isNotEmpty()) habits.size else Habits.all(context).size)
            .coerceAtLeast(1)
    }

    val quests = remember(tick) { DailyQuest.quests(context) }

    QuestCard(
        context = context,
        quests = quests,
        habitDone = habitDone,
        taskDone = taskDone,
        totalDone = habitDone + taskDone,
        totalTarget = totalTarget,
        streak = streak,
        level = level,
        expProgress = expProgress,
        bonusReady = bonusReady,
        refreshKey = tick,
        onRefresh = {
            tick++
            onRefresh()
        },
        onOpenTasks = onJump
    )
}
