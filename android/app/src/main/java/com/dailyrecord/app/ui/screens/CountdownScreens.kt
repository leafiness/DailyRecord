package com.dailyrecord.app.ui.screens
import com.dailyrecord.app.ui.ReorderableColumn
import com.dailyrecord.app.ui.noRippleClickable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.dailyrecord.app.AppViewModel
import com.dailyrecord.app.data.Archive
import com.dailyrecord.app.data.CategoryEntity
import com.dailyrecord.app.data.CountdownEntity
import com.dailyrecord.app.data.DisplayType
import com.dailyrecord.app.data.isArchived
import com.dailyrecord.app.data.isArchiveCategory
import com.dailyrecord.app.data.isUiEnded
import com.dailyrecord.app.data.parseDisplayType
import com.dailyrecord.app.ui.*
import com.dailyrecord.app.util.Anchor
import com.dailyrecord.app.util.RecurrenceEngine
import com.dailyrecord.app.util.formatDateCN
import com.dailyrecord.app.util.LunarDate
import com.dailyrecord.app.util.parseDateLoose
import com.dailyrecord.app.util.todayISO
import com.dailyrecord.app.util.weekdayCN
import java.time.LocalDate

/**
 * 拖拽格高不变量：CountdownRow 高度 + 行间距 ≡ ReorderableColumn.itemHeight。
 * 历史 v2.3.12/13 因两处不同步错位回退，这里用同一组常量绑死，改动必须同时生效。
 * 行高恢复到 74dp（+12dp 间距 = 86dp 格高），避免卡片底部空白过大、条目间隔偏大。
 */
private val CountRowHeight = 74.dp
private val CountRowItemHeight = CountRowHeight + Sp.ListGap

/**
 * 分类管理行的高度不变量：卡片 54dp（34dp 图标 + 上下各 10dp padding）+ 8dp 间距 = 62dp 格高。
 * 曾把 8dp Spacer 放进 ReorderableColumn 固定高度的行 Box 内，且 Text 继承
 * Typography.bodyLarge 的 24sp 行高把两行文字撑到约 48dp，实际卡片高达约 68dp > 62dp，
 * 多行累积溢出即表现为互相压盖。这里用显式行高 + 固定卡片高度把两者绑死。
 */
private val CategoryRowHeight = 54.dp
private val CategoryRowItemHeight = CategoryRowHeight + 8.dp

/**
 * 按目标日期推断落库的兼容展示值（字段仅留作旧版本 / 导入导出兼容，不再参与展示）：
 * - 未来：ONE_WAY_COUNTDOWN；今天或更早：ONE_WAY_POSITIVE；解析失败回落 ONE_WAY_COUNTDOWN。
 * internal 便于静态审查；纯函数，不读取任何全局状态。
 */
internal fun autoDisplayType(date: String, today: LocalDate = LocalDate.now()): String {
    val target = parseDateLoose(date) ?: return "ONE_WAY_COUNTDOWN"
    return if (target > today) "ONE_WAY_COUNTDOWN" else "ONE_WAY_POSITIVE"
}

/**
 * 感知重复规则的展示方向推断：重复项未耗尽时永远存在「还有」一侧，
 * 因此即使首次日期已过也应默认 ONE_WAY_COUNTDOWN；仅非重复项才按目标日期判断。
 * 保留两参签名（等价 repeated = false），避免影响其它调用点。
 */
internal fun autoDisplayType(date: String, today: LocalDate, repeated: Boolean): String {
    if (repeated) return "ONE_WAY_COUNTDOWN"
    return autoDisplayType(date, today)
}

/**
 * 当前日期在该重复单位下是否真的会遇到「无此日」，用于决定落点策略区是否显示。
 * 只在真的可能撞上无此日时才给用户选项，其他情况一律不显示、也不占空间。
 * - DAY：逐日步进不存在无此日；
 * - 公历 YEAR：仅 02-29 在平年消失；
 * - 公历 MONTH：仅 29/30/31 在小月消失；
 * - 农历 YEAR / MONTH：仅农历三十可能在只有 29 天的月份消失；
 * - NONE / 解析失败：false。
 *
 * today 为保持与 [autoDisplayType] 一致的调用形态而保留，判定本身只看日期与重复单位。
 */
@Suppress("UNUSED_PARAMETER")
internal fun needsLandingChoice(
    date: String,
    calendarType: String,
    lunarDay: Int,
    repeatUnit: String,
    today: LocalDate = LocalDate.now(),
): Boolean {
    val unit = RecurrenceEngine.repeatUnitLiteral(repeatUnit)
    if (unit == "NONE" || unit == "DAY") return false
    val isLunar = calendarType.equals("lunar", ignoreCase = true)
    if (isLunar) {
        return (unit == "YEAR" || unit == "MONTH") && lunarDay == 30
    }
    val target = parseDateLoose(date) ?: return false
    return if (unit == "YEAR") {
        target.monthValue == 2 && target.dayOfMonth == 29
    } else {
        target.dayOfMonth >= 29
    }
}

/** 大号数字取数的一侧；今天与无效锚点没有主侧 */
private enum class PrimarySide { POSITIVE, COUNTDOWN, NONE }

/**
 * 数据驱动决定大号数字的主侧（不再读 displayType）：
 * - 有「还有」天数优先取倒数侧（Hero / 详情的数字聚焦"下一次"）；
 * - 无下次时回落「已过」侧；都没有则 NONE。
 * 今天固定归 0，「就是今天」由状态小字承载。列表行本身已用双栏并列，不依赖此口径。
 */
private fun primarySide(item: CountdownEntity, a: Anchor): PrimarySide {
    if (!a.valid || a.isToday) return PrimarySide.NONE
    // 单向关注时，Hero/详情的大数字主侧跟随用户所选方向。
    when (parseDisplayType(item.displayType)) {
        DisplayType.ONE_WAY_COUNTDOWN -> {
            // 只看还有：只认倒数侧；日期已过无下次 → NONE（caption 显示「已结束」红字），不回落已过
            return if (a.remainingDays != null) PrimarySide.COUNTDOWN else PrimarySide.NONE
        }
        DisplayType.ONE_WAY_POSITIVE -> {
            // 只看已过：只认正数侧；无已过时回落倒数侧兜底
            if (a.positiveDays != null) return PrimarySide.POSITIVE
            if (a.remainingDays != null) return PrimarySide.COUNTDOWN
            return PrimarySide.NONE
        }
        else -> Unit
    }
    // 双向：优先取「还有」侧，无则回落「已过」（Hero 聚焦下一次）
    return when {
        a.remainingDays != null -> PrimarySide.COUNTDOWN
        a.positiveDays != null -> PrimarySide.POSITIVE
        else -> PrimarySide.NONE
    }
}

/** 胶囊短标签只区分正数日 / 倒数日 / 就是今天，详细小字交给 [anchorCaption] */
internal fun anchorTagText(item: CountdownEntity, a: Anchor): String =
    if (a.isToday) "就是今天" else if (primarySide(item, a) == PrimarySide.POSITIVE) "正数日" else "倒数日"

/** 主数字是否为正数侧：列表颜色、Hero 句式、胶囊 tag 共用同一口径 */
internal fun anchorPrimaryIsPositive(item: CountdownEntity, a: Anchor): Boolean =
    primarySide(item, a) == PrimarySide.POSITIVE

/** 双锚点的大号天数：今天归 0，无效 / 单向无对应侧数据时显示「—」，天数走 maskNumber */
internal fun anchorBigDaysText(item: CountdownEntity, a: Anchor, vm: AppViewModel): String =
    anchorBigDaysText(item, a, maskNum = { vm.maskNumber(it) })

/** 纯函数版本：桌面卡片等无 VM 场景用 maskNum lambda 做遮蔽 */
internal fun anchorBigDaysText(item: CountdownEntity, a: Anchor, maskNum: (Int) -> String): String {
    if (!a.valid) return "—"
    if (a.isToday) return "0"
    val days = when (primarySide(item, a)) {
        PrimarySide.POSITIVE -> a.positiveDays
        PrimarySide.COUNTDOWN -> a.remainingDays
        PrimarySide.NONE -> null
    }
    return days?.let { maskNum(it) } ?: "—"
}

/**
 * 状态小字（数据驱动，不读 displayType）：主数字取「还有」时，用「已过 X 天」补充另一侧；
 * 主数字取「已过」时显示「正数」；无下次且无已过时显示「已结束」。今天单独处理。
 */
internal fun anchorCaption(item: CountdownEntity, a: Anchor, vm: AppViewModel): String {
    if (!a.valid) return "—"
    if (a.isToday) return "就是今天"
    // 只看还有：不显示「已过 X 天」；无下次（日期已过）时显示「已结束」
    if (parseDisplayType(item.displayType) == DisplayType.ONE_WAY_COUNTDOWN) {
        return if (a.remainingDays != null) "" else "已结束"
    }
    return when (primarySide(item, a)) {
        PrimarySide.COUNTDOWN ->
            a.positiveDays?.let { "已过 ${vm.maskNumber(it)} 天" } ?: "倒数"
        PrimarySide.POSITIVE -> "正数"
        PrimarySide.NONE -> if (a.ended) "已结束" else "—"
    }
}

/**
 * 下次发生日小字；「下次：日期」整体走隐私遮蔽，农历项转农历月日。
 * 无下次时返回空串（由 [anchorCaption] 的「已结束 / 正数」表达），避免同屏两种说法。
 */
internal fun nextDateText(item: CountdownEntity, a: Anchor, vm: AppViewModel): String {
    if (!a.valid) return ""
    if (a.isToday) return "就是今天"
    // 不重复的日子没有「下次」概念：引擎对 NONE 只产生一次发生（即目标日），
    // 显示「下次：目标日期」语义重复且误导，统一不输出该行。
    if (RecurrenceEngine.repeatUnitLiteral(item.repeatUnit) == "NONE") return ""
    if (a.nextDate == null || a.ended || a.remainingDays == null) return ""
    return "下次：" + nextDateCN(item, a, vm)
}

/** 重复规则摘要（N 与终止次数全部走 maskNumber，不泄露数字） */
internal fun repeatSummaryText(item: CountdownEntity, vm: AppViewModel): String {
    val landingText = if (RecurrenceEngine.landingLiteral(item.landing) == "SKIP") "无此日跳过" else "无此日顺延"
    return when (RecurrenceEngine.repeatUnitLiteral(item.repeatUnit)) {
        "YEAR" -> "每 ${vm.maskNumber(item.repeatInterval.coerceAtLeast(1))} ${if (item.calendarType == "lunar") "农历年" else "年"} · $landingText"
        "MONTH" -> "每 ${vm.maskNumber(item.repeatInterval.coerceAtLeast(1))} ${if (item.calendarType == "lunar") "农历月" else "月"} · $landingText"
        "DAY" -> "每 ${vm.maskNumber(item.repeatInterval.coerceAtLeast(1))} 天"
        else -> "不重复"
    }
}

/** 终止方式摘要：截止日期整体走 mask */
internal fun endSummaryText(item: CountdownEntity, vm: AppViewModel): String =
    when (RecurrenceEngine.endTypeLiteral(item.endType)) {
        "COUNT" -> "共 ${vm.maskNumber(item.endCount.coerceAtLeast(1))} 次（含首次）"
        "UNTIL_DATE" -> if (parseDateLoose(item.endDate) != null) "截至 ${vm.mask(item.endDate)}" else "长期重复"
        else -> "长期重复"
    }

/** COUNT 规则的「第 X/Y 次」，SKIP 不计入 -> 直接取引擎给出的 index */
internal fun occurrenceText(item: CountdownEntity, a: Anchor, vm: AppViewModel): String? {
    // endCount<1 时引擎会降级为 FOREVER（无限重复），此处也须一致，不给旧数据显示「第1/1次」
    if (RecurrenceEngine.endTypeLiteral(item.endType) != "COUNT" || item.endCount < 1 || !a.valid || a.nextDate == null) return null
    val total = item.endCount
    val current = (if (a.nextIndex >= 0) a.nextIndex + 1 else a.emittedSoFar + 1).coerceAtMost(total)
    return "第 ${vm.maskNumber(current)}/${vm.maskNumber(total)} 次"
}

/** 倒数日日期展示文字：农历显示农历+干支，公历显示年月日 */
private fun countdownDateText(item: com.dailyrecord.app.data.CountdownEntity, a: Anchor? = null, vm: AppViewModel? = null): String {
    // 只看还有且有下次：日期行显示下次发生日（而非首次目标日），与倒数数字口径一致
    if (a != null && vm != null && parseDisplayType(item.displayType) == DisplayType.ONE_WAY_COUNTDOWN && a.nextDate != null && !a.ended) {
        return nextDateCN(item, a, vm)
    }
    return if (item.calendarType == "lunar" && item.lunarMonth > 0 && item.lunarDay > 0) {
        com.dailyrecord.app.util.lunarFullCN(LunarDate(item.lunarYear, item.lunarMonth, item.lunarDay, item.lunarLeap))
    } else {
        formatDateCN(item.targetDate)
    }
}

/** 倒数日日期展示文字（简短版，列表行用）：农历只显示月日 */
private fun countdownDateShort(item: com.dailyrecord.app.data.CountdownEntity): String {
    return if (item.calendarType == "lunar" && item.lunarMonth > 0 && item.lunarDay > 0) {
        "农历" + com.dailyrecord.app.util.lunarMonthDayCN(LunarDate(item.lunarYear, item.lunarMonth, item.lunarDay, item.lunarLeap))
    } else {
        formatDateCN(item.targetDate)
    }
}

/**
 * 列表副标题：
 * - 重复项且有下次发生日：显示「下次：日期」（农历项把公历下次换算成农历月日）；
 *   其中「只看还有」的条目直接显示日期文本、不带「下次：」前缀，当作真实目标日期；
 * - 重复但已终止 / 无下次：回落显示目标日期；
 * - 不重复：显示目标日期。
 * 一律不拼接分类。整体日期文本交给 [AppViewModel.mask] 遮蔽。
 */
internal fun countdownSubtitle(item: CountdownEntity, a: Anchor, vm: AppViewModel): String {
    if (!a.valid) return vm.mask(countdownDateShort(item))
    // 发生日当天引擎取等返回 nextDate=today（含「共N次」的最后一次），此时不能显示「下次：今天」，
    // 与右侧「就是今天」口径统一，回落显示目标日期。
    if (a.isToday) return vm.mask(countdownDateShort(item))
    val repeated = RecurrenceEngine.repeatUnitLiteral(item.repeatUnit) != "NONE"
    if (repeated && a.nextDate != null && !a.ended) {
        // nextDateCN 内部已按整体文本调用 vm.mask，此处直接复用即可保持遮蔽口径一致。
        val dateText = nextDateCN(item, a, vm)
        return if (parseDisplayType(item.displayType) == DisplayType.ONE_WAY_COUNTDOWN) {
            dateText
        } else {
            "下次：$dateText"
        }
    }
    return vm.mask(countdownDateShort(item))
}

/** 下次发生日的中文文本：农历项换算成农历月日，其余用公历；整体走遮蔽 */
internal fun nextDateCN(item: CountdownEntity, a: Anchor, vm: AppViewModel): String {
    val next = a.nextDate ?: return ""
    val dateText = if (item.calendarType == "lunar") {
        val l = com.dailyrecord.app.util.solarToLunar(next)
        if (l != null) "农历" + com.dailyrecord.app.util.lunarMonthDayCN(l) else formatDateCN(next.toString())
    } else {
        formatDateCN(next.toString())
    }
    return vm.mask(dateText)
}

/**
 * 大数字关注方向：由 displayType 决定展示哪些栏。
 * - 双向：已过 + 还有两栏都显示；
 * - 只看还有：仅倒数侧；无值时（过去的一次性日子）防呆回落到已过侧；
 * - 只看已过：仅正数侧；无值时（未来的一次性日子）防呆回落到倒数侧。
 * 今天由调用方单独以「今天」呈现；无值侧返回 null 表示收起该栏。
 * 天数走 [AppViewModel.maskNumber] 遮蔽。
 */
internal data class DualDay(val kind: DualKind, val text: String)
internal enum class DualKind { PAST, REMAIN, ENDED }

internal fun dualDays(item: CountdownEntity, a: Anchor, vm: AppViewModel): Pair<DualDay?, DualDay?> {
    if (!a.valid) return null to null
    if (a.isToday) return null to null
    val past = a.positiveDays?.let { DualDay(DualKind.PAST, vm.maskNumber(it)) }
    val remain = a.remainingDays?.let { DualDay(DualKind.REMAIN, vm.maskNumber(it)) }
    return when (parseDisplayType(item.displayType)) {
        DisplayType.TWO_WAY_POSITIVE, DisplayType.TWO_WAY_COUNTDOWN -> past to remain
        // 只看还有：只认倒数侧；无剩余（日期已过且无下次）→ 结束态「—」，不回落已过天数
        DisplayType.ONE_WAY_COUNTDOWN ->
            if (remain != null) null to remain else null to DualDay(DualKind.ENDED, "—")
        // 只看已过：只认正数侧，一律按累计展示
        DisplayType.ONE_WAY_POSITIVE -> if (past != null) past to null else null to remain
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun CountdownListScreen(vm: AppViewModel, nav: NavController, barVisible: Boolean = true) {
    val all by vm.countdowns.collectAsState()
    val categories by vm.categories.collectAsState()
    // 必须收集 today：vm.anchorFor 读的是普通属性，不订阅就不会在跨零点 / 回前台时重组
    val today by vm.today.collectAsState()
    var filter by rememberSaveable { mutableStateOf("全部") }
    val isArchiveView = filter == Archive.CATEGORY_NAME
    // 归档 chip 恒在且固定末位：即使库里暂时没有归档项（或归档分类行缺失）也能进入归档区。
    val categoryNames = remember(all, categories) {
        val fromData = all.map { it.category }.filter { it.isNotBlank() }.distinct()
        val fromCats = categories.map { it.name }
        // categories 顺序（createdAt，即拖动排序结果）必须主导筛选栏顺序；
        // fromData 只补充「记录里用到、但分类行已不存在」的历史名称，放在后面。
        val regular = (fromCats + fromData).distinct().filter { it != Archive.CATEGORY_NAME }
        listOf("全部") + regular + Archive.CATEGORY_NAME
    }
    // 置顶功能已移除：统一按 sortOrder 单一序列排序，拖动即改这一序列。
    // 归档项在「全部」和各普通分类中一律不可见，只在归档区可见。
    val regularItems = remember(all) { all.filter { !it.isArchived() }.sortedBy { it.sortOrder } }
    val archivedItems = remember(all) { all.filter { it.isArchived() }.sortedBy { it.sortOrder } }
    val visible = when {
        isArchiveView -> archivedItems
        filter == "全部" -> regularItems
        else -> regularItems.filter { it.category == filter }
    }
    // Hero 跟随当前分类筛选，避免筛选后仍显示别的分类
    val hero = visible.firstOrNull()
    // 归档区不参与拖动排序；但滑动（移出归档 / 删除）仍然可用。
    val canDrag = filter == "全部"
    val scrollState = rememberScrollState()

    // 同时最多一行处于滑动展开态；expandedRowId 供点击屏蔽与动作按钮使用。
    // collapseRowId 是「点击展开行内容先收起」的入口，收起回调到达后立即复位。
    var expandedRowId by remember { mutableStateOf<String?>(null) }
    var collapseRowId by remember { mutableStateOf<String?>(null) }
    // 「点击页面其它位置自动收起」用：根容器窗口 Y + 当前展开行的 Y 范围。
    // 行内按钮虽被平移到屏幕边缘，但 Y 仍在行范围内，不会被误判为「外部点击」。
    var rootTopY by remember { mutableFloatStateOf(0f) }
    // 每行的 Y 范围都在布局时登记（滚动中自动刷新），按下时按 id 取当前展开行即可。
    // 不能只在展开时才登记：onGloballyPositioned 只在布局/滚动时回调，单靠展开态重组拿不到首次位置。
    val rowBounds = remember { mutableStateMapOf<String, Pair<Float, Float>>() }
    // 待处理的动作目标：删除二次确认 / 移出归档的结束态拦截 / 分类选择窗。
    var deleteTarget by remember { mutableStateOf<CountdownEntity?>(null) }
    var endedBlockTarget by remember { mutableStateOf<CountdownEntity?>(null) }
    var unarchiveTarget by remember { mutableStateOf<CountdownEntity?>(null) }
    LaunchedEffect(filter) {
        expandedRowId = null
        collapseRowId = null
    }

    /** 统一的移出归档入口：结束态必须先编辑至非结束态（A.7.4，不区分手动/自动来源）。 */
    fun requestUnarchive(item: CountdownEntity) {
        expandedRowId = null
        // 必须通知组件把这一行动画收起：offsetPx 由组件内部 Animatable 驱动，
        // 只清 expandedRowId 不会让行回到原位（点动作按钮后又取消弹窗时会残留展开态）。
        collapseRowId = item.id
        if (isUiEnded(item, vm.anchorFor(item, today))) {
            endedBlockTarget = item
        } else {
            unarchiveTarget = item
        }
    }

    // 置顶已移除：拖动后的顺序即最终顺序，直接整体写回
    fun reorderAll(from: Int, to: Int) {
        val reordered = visible.toMutableList().also { it.add(to, it.removeAt(from)) }
        vm.reorderCountdowns(reordered.map { it.id })
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootTopY = it.positionInWindow().y }
            // Initial pass：比所有子节点（卡片、Hero、筛选栏、悬浮按钮）更早看到按下事件。
            // 只观察不参与手势裁判；仅当「有行处于展开态且按下点在展开行之外」时收起并吞掉这次按下，
            // 避免一次点击同时触发导航/筛选等其它动作。展开行内部的点击仍交给原有逻辑。
            .pointerInput(expandedRowId) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type != PointerEventType.Press) continue
                        val id = expandedRowId ?: continue
                        val bounds = rowBounds[id] ?: continue
                        val change = event.changes.firstOrNull { it.pressed } ?: continue
                        val y = change.position.y
                        if (y < bounds.first || y > bounds.second) {
                            collapseRowId = id
                            expandedRowId = null
                            change.consume()
                        }
                    }
                }
            }
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(scrollState).padding(bottom = Sp.TabSpace)) {
            ScreenTopBar(title = "倒数日", subtitle = "${formatDateCN(today.toString())} · ${weekdayCN(today.toString())}")
            Column(Modifier.padding(horizontal = Sp.PagePadding)) {
                if (hero != null) {
                    val a = vm.anchorFor(hero, today)
                    Spacer(Modifier.height(Sp.PageTop))
                    HeroCard(heroView(hero, a, vm, today), onClick = { nav.navigate("countdown_detail/${hero.id}") })
                }
                SectionTitle(
                    "倒数日",
                    // 计数一律用当前 filtered 后的 visible：归档项在任何普通筛选下都不计入。
                    // 排序提示只在可拖动的「全部」区出现，避免归档区/分类筛选下误导。
                    "共 ${vm.maskNumber(visible.size)} 个" +
                        if (filter == "全部") " · 长按可拖动排序" else "",
                )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categoryNames.forEach { name ->
                        GlassChip(vm.mask(name), active = filter == name, onClick = {
                            filter = name
                            expandedRowId = null
                            collapseRowId = null
                        })
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (visible.isEmpty()) {
                    if (isArchiveView) {
                        EmptyState("归档区还没有倒数日", "在主列表左滑条目即可归档，归档后仍可编辑或移出。")
                    } else {
                        EmptyState("还没有倒数日", "记下第一个重要日子，让期待变得看得见。")
                    }
                } else {
                    ReorderableColumn(
                        items = visible,
                        // 用实体 id 作为 Composable 身份：换序时同一条目跟随自己的动画状态，
                        // 不会被按 index 复用的 Box 串到别的条目上导致闪帧
                        itemKey = { it.id },
                        // 行高 + 行间距 = 格高（CountRowItemHeight 由同一组常量推导），
                        // 拖动组件必须按这个格高计算，否则让位与落点都会错位
                        itemHeight = CountRowItemHeight,
                        enabled = canDrag,
                        scrollState = scrollState,
                        // 归档区也要滑动（右滑删除 / 左滑归档·移出归档），故恒为 true；仅拖动在归档区关闭。
                        swipeEnabled = true,
                        onSwipeStateChange = { id, offset, _ ->
                            // 只看 offset：拖动开始也会回调 (id, 0f, false)，
                            // 若按 settled 判断会把正在拖动的行误标为展开态。
                            // 身份校验不可省：B 抢占展开权后，A 的延迟归零动画回调不能清掉 B 的状态。
                            if (offset == 0f) {
                                if (id == expandedRowId) expandedRowId = null
                                if (id == collapseRowId) collapseRowId = null
                            } else {
                                expandedRowId = id
                            }
                        },
                        collapseRowId = collapseRowId,
                        onReorder = { f, t -> reorderAll(f, t) },
                    ) { item, dragging, offsetPx ->
                        // 包裹一层 74dp 卡片高的 Box：把传给 SwipeableRow 的 maxHeight 从 86dp 整格
                        // 收紧到卡片高度，使按钮 fillMaxHeight() 与 74dp 卡片严格齐平。
                        // Spacer 留在盒外原位，行内仍是「74dp + 12dp = 86dp」，拖动数学不变。
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(CountRowHeight)
                                // 登记本行实时 Y 范围（滚动中 onGloballyPositioned 会跟着更新），
                                // 供根容器判定「按下点是否在展开行之外」；按 id 存，换序也不会串位。
                                .onGloballyPositioned { coords ->
                                    val top = coords.positionInWindow().y - rootTopY
                                    rowBounds[item.id] = top to (top + coords.size.height)
                                }
                        ) {
                            SwipeableRow(
                                offsetPx = offsetPx,
                                isArchiveMode = item.isArchived(),
                                archiveAction = {
                                    if (item.isArchived()) {
                                        requestUnarchive(item)
                                    } else {
                                        // 条目马上从主列表消失，无需再驱动收起动画；按身份清掉残留态。
                                        expandedRowId = null
                                        if (collapseRowId == item.id) collapseRowId = null
                                        vm.archiveCountdown(item.id)
                                    }
                                },
                                deleteAction = {
                                    expandedRowId = null
                                    collapseRowId = item.id
                                    deleteTarget = item
                                },
                            ) {
                                CountdownRow(
                                    item = item,
                                    categories = categories,
                                    vm = vm,
                                    dragging = dragging,
                                    today = today,
                                    onOpen = {
                                        // 任意行处于展开态时，点内容只收起该行（含点到别的行），不跳详情；
                                        // 只有无任何展开行时才导航。用 expandedRowId 而非 offsetPx：
                                        // 后者在 snap 动画中会瞬时经过 0，会误判为「未展开」。
                                        val current = expandedRowId
                                        if (current != null) collapseRowId = current
                                        else nav.navigate("countdown_detail/${item.id}")
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(Sp.ListGap))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        // 悬浮新建按钮：随导航栏上滑/下滑同步隐藏与显示
        Box(Modifier.fillMaxSize().padding(bottom = Sp.TabSpace, end = 18.dp), contentAlignment = Alignment.BottomEnd) {
            AnimatedVisibility(
                visible = barVisible,
                enter = slideInVertically(initialOffsetY = { it }, animationSpec = androidx.compose.animation.core.tween(300)) + fadeIn(animationSpec = androidx.compose.animation.core.tween(300)),
                exit = slideOutVertically(targetOffsetY = { it }, animationSpec = androidx.compose.animation.core.tween(300)) + fadeOut(animationSpec = androidx.compose.animation.core.tween(300)),
            ) {
                Box(Modifier.size(46.dp).background(LocalTokens.current.Accent, RoundedCornerShape(50)).noRippleClickable { nav.navigate("countdown_new") }, contentAlignment = Alignment.Center) {
                    Text("＋", fontSize = 24.sp, color = Color.White)
                }
            }
        }
    }

    // 右滑删除：复用详情页同一套 GlassDialog 二次确认，文案一致。
    val deleting = deleteTarget
    if (deleting != null) {
        GlassDialog("删除倒数日", onDismiss = { deleteTarget = null }) {
            Text(
                "确定删除「${vm.mask(deleting.title)}」吗？删除后无法恢复。",
                fontSize = 13.sp, color = LocalTokens.current.Text, lineHeight = 19.sp,
            )
            DialogActions(
                onCancel = { deleteTarget = null },
                cancelText = "取消",
                confirmText = "删除",
                onConfirm = {
                    deleteTarget = null
                    // 条目即将从列表移除，行内的收起 effect 会被销毁、不会再回调，
                    // 必须在这里按身份清掉残留状态，避免影响后续其它行。
                    if (collapseRowId == deleting.id) collapseRowId = null
                    if (expandedRowId == deleting.id) expandedRowId = null
                    vm.deleteCountdown(deleting)
                },
                confirmFirst = true,
            )
        }
    }

    // 结束态归档项不允许直接移出：提示先编辑至非结束态（A.7.4，不区分手动/自动来源）。
    val endedBlocked = endedBlockTarget
    if (endedBlocked != null) {
        EndedUnarchiveBlockDialog(
            item = endedBlocked,
            vm = vm,
            onDismiss = { endedBlockTarget = null },
            onEdit = {
                endedBlockTarget = null
                nav.navigate("countdown_edit/${endedBlocked.id}")
            },
        )
    }

    // 未结束态的归档项：手选目标分类后移出（不预选原分类）。
    val unarchiving = unarchiveTarget
    if (unarchiving != null) {
        ArchiveCategoryPickerDialog(
            vm = vm,
            categories = categories,
            onDismiss = { unarchiveTarget = null },
            onPick = { name ->
                unarchiveTarget = null
                if (collapseRowId == unarchiving.id) collapseRowId = null
                if (expandedRowId == unarchiving.id) expandedRowId = null
                vm.unarchiveCountdown(unarchiving.id, name)
            },
        )
    }
}

/**
 * 结束态条目「移出归档」的统一拦截弹窗。
 *
 * 文案与 team-lead 拍板的 A.7.4 口径一致：不执行 category 变更，只能先编辑或放弃。
 * 「去编辑」直接进表单，用户把日期/重复规则改到非结束态后再回来移出。
 */
@Composable
private fun EndedUnarchiveBlockDialog(
    item: CountdownEntity,
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
) {
    GlassDialog("暂时无法移出归档", onDismiss = onDismiss) {
        Text(
            "该倒数日已结束，请先编辑修改日期或重复规则至非结束状态后再移出归档，否则移出后会被再次自动归档。",
            fontSize = 13.sp,
            color = LocalTokens.current.Text,
            lineHeight = 19.sp,
        )
        DialogActions(
            onCancel = onDismiss,
            cancelText = "知道了",
            confirmText = "去编辑",
            onConfirm = onEdit,
            confirmFirst = true,
        )
    }
}

/**
 * 倒数日列表行内容：幻彩双栏（已过青绿 / 还有蓝紫并列），单向自动收起一栏，今天橙金。
 * internal 供首页「即将到来」复用，保证两处样式严格一致。
 */
@Composable
internal fun CountdownRowContent(item: CountdownEntity, categories: List<CategoryEntity>, vm: AppViewModel, today: LocalDate) {
    val a = vm.anchorFor(item, today)
    val icon = iconFor(categoryIconKey(item.category, categories))
    val catColor = categoryColor(item.category, categories)
    val t = LocalTokens.current
    val (past, remain) = dualDays(item, a, vm)
    val occurrence = occurrenceText(item, a, vm)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).background(catColor.copy(alpha = 0.14f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = catColor, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(vm.mask(item.title), fontSize = 16.sp, color = t.Text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text(countdownSubtitle(item, a, vm), fontSize = 11.5.sp, color = t.TextSecondary, maxLines = 1)
            if (occurrence != null) {
                Spacer(Modifier.height(2.dp))
                Text(occurrence, fontSize = 10.sp, color = t.TextSecondary)
            }
        }
        Spacer(Modifier.width(6.dp))
        if (a.isToday) {
            Column(horizontalAlignment = Alignment.End) {
                Text("今天", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = t.Warning)
                Text("就是今天", fontSize = 10.sp, color = t.Warning)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (past != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(past.text, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = t.Positive)
                        Text("已过天", fontSize = 9.5.sp, color = t.TextSecondary)
                    }
                }
                if (past != null && remain != null) {
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.size(width = 1.dp, height = 26.dp).background(t.Divider))
                    Spacer(Modifier.width(10.dp))
                }
                if (remain != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        val ended = remain.kind == DualKind.ENDED
                        Text(
                            remain.text, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                            color = if (ended) t.TextSecondary else t.AccentStrong,
                        )
                        Text(
                            if (ended) "已结束" else "还有天", fontSize = 9.5.sp,
                            color = t.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

/** 倒数日列表行：拖拽格高容器 + GlassCard，内容复用 [CountdownRowContent] */
@Composable
private fun CountdownRow(
    item: CountdownEntity,
    categories: List<CategoryEntity>,
    vm: AppViewModel,
    dragging: Boolean,
    today: LocalDate,
    onOpen: () -> Unit,
) {
    // 拖动抬升只加强 GlassCard 自带的圆角阴影。
    // 这里不再叠加 Modifier.shadow 层：clip=true 会新增一层 graphicsLayer，
    // 与 ReorderableColumn 的抬升层、GlassCard 的玻璃层形成多层阴影叠加，
    // 浅色主题下会露出与卡片圆角不匹配的直角白框/灰框。
    // 打开详情统一由 onOpen 决定：展开态先收起滑动，未展开才导航。
    Box(Modifier.fillMaxWidth().height(CountRowHeight)) {
        GlassCard(
            onClick = { if (!dragging) onOpen() },
            contentPadding = 12.dp,
            shadowElevation = if (dragging) 18.dp else 10.dp,
        ) {
            CountdownRowContent(item, categories, vm, today)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CountdownFormScreen(vm: AppViewModel, nav: NavController, id: String?) {
    val all by vm.countdowns.collectAsState()
    val categories by vm.categories.collectAsState()
    val existing = remember(id, all) { all.find { it.id == id } }
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var date by remember { mutableStateOf(existing?.targetDate ?: todayISO()) }
    var calendarType by remember { mutableStateOf(existing?.calendarType ?: "solar") } // solar / lunar
    // 农历初值：编辑时取已存字段，否则用今天公历反算
    val initialLunar = remember(existing) {
        if (existing?.calendarType == "lunar") {
            LunarDate(existing.lunarYear, existing.lunarMonth, existing.lunarDay, existing.lunarLeap)
        } else {
            com.dailyrecord.app.util.solarToLunar(LocalDate.now()) ?: LunarDate(LocalDate.now().year, 1, 1, false)
        }
    }
    var lunarYear by remember { mutableIntStateOf(initialLunar.year) }
    var lunarMonth by remember { mutableIntStateOf(initialLunar.month) }
    var lunarDay by remember { mutableIntStateOf(initialLunar.day) }
    var lunarLeap by remember { mutableStateOf(initialLunar.leap) }
    var category by remember { mutableStateOf(existing?.category ?: "纪念日") }
    var tone by remember { mutableStateOf(existing?.tone ?: "#4F6BED") }
    var includeStart by remember { mutableStateOf(existing?.includeStartDay ?: false) }
    var remind by remember { mutableStateOf(existing?.remindDays ?: 0) }
    var note by remember { mutableStateOf(vm.decryptNote(existing?.note ?: "")) }
    // v8 重复规则：编辑旧记录时回落默认值，保存时统一由引擎归一化
    var repeatUnit by remember { mutableStateOf(existing?.repeatUnit ?: "NONE") }
    var repeatInterval by remember { mutableIntStateOf(existing?.repeatInterval ?: 1) }
    var endType by remember { mutableStateOf(existing?.endType ?: "FOREVER") }
    var endCount by remember { mutableIntStateOf(existing?.endCount ?: 1) }
    var endDate by remember { mutableStateOf(existing?.endDate ?: "") }
    var landing by remember { mutableStateOf(existing?.landing ?: "CLAMP") }
    // 关注方向：双向显示 / 只看还有 / 只看已过，复用 displayType 字段落库。
    // - TWO_WAY_COUNTDOWN → 双向显示；ONE_WAY_COUNTDOWN → 只看还有；ONE_WAY_POSITIVE → 只看已过
    // - 编辑时锁定现有值；新建默认按日期 + 重复规则判断（未来或重复→只看还有，过去且无重复→只看已过）
    // - 用户未手动改过时，日期 / 重复规则变化会跟随自动纠正（防呆：避免选的方向没有数据可显示）
    val today by vm.today.collectAsState()
    val initialDir = remember(existing) {
        val lit = existing?.displayType?.let { parseDisplayType(it) }
        when (lit) {
            DisplayType.TWO_WAY_POSITIVE, DisplayType.TWO_WAY_COUNTDOWN -> "TWO_WAY_COUNTDOWN"
            DisplayType.ONE_WAY_COUNTDOWN -> "ONE_WAY_COUNTDOWN"
            DisplayType.ONE_WAY_POSITIVE -> "ONE_WAY_POSITIVE"
            else -> null // 新建或非法值：交给按日期/重复规则推断
        }
    }
    val touchedOnEnter = initialDir != null
    // 初始化时 repeatUnit 状态尚未声明，直接用 existing 的原始重复规则（新建按不重复处理）
    val initialRepeated = remember(existing) {
        RecurrenceEngine.repeatUnitLiteral(existing?.repeatUnit ?: "NONE") != "NONE"
    }
    var displayDir by remember {
        mutableStateOf(
            initialDir ?: autoDisplayType(existing?.targetDate ?: todayISO(), today, initialRepeated)
        )
    }
    var displayDirTouched by remember { mutableStateOf(touchedOnEnter) }

    /** 按目标日期和当前重复规则推断默认方向：重复→只看还有；非重复未来→只看还有，今天/过去→只看已过 */
    fun autoDir(targetIso: String): String = autoDisplayType(
        targetIso,
        today,
        RecurrenceEngine.repeatUnitLiteral(repeatUnit) != "NONE",
    )

    /** 日期 / 重复规则变化后纠正默认方向（用户未手选时） */
    fun applyAutoDir(targetIso: String) {
        if (!displayDirTouched) displayDir = autoDir(targetIso)
    }

    // 分类集中管理入口（标题右侧齿轮）：编辑/删除/新建已有分类
    var showCategoryManage by remember { mutableStateOf(false) }
    var showToneDialog by remember { mutableStateOf(false) }
    var showLunarDialog by remember { mutableStateOf(false) }
    var showRemindDialog by remember { mutableStateOf(false) }
    // 保存按钮顶边（两个保存入口都上报），校验失败时 toast 严格显示在按钮上方
    var saveAnchorTop by remember { mutableStateOf<Float?>(null) }
    fun saveError(msg: String) {
        val top = saveAnchorTop
        if (top != null) vm.showToastAbove(msg, top) else vm.showToast(msg)
    }

    // 日子名称为必选项，两个保存入口统一校验
    fun trySave() {
        if (title.isBlank()) { saveError("请输入日子名称"); return }
        var finalDate = date
        if (calendarType == "lunar") {
            // 首次农历日换算成公历存 targetDate（重复规则起点也用它）；之后每次发生由引擎现算，不再写库滚动
            val solar = com.dailyrecord.app.util.lunarToSolar(lunarYear, lunarMonth, lunarDay, lunarLeap)
            if (solar == null) { saveError("农历日期无效，请重新选择"); return }
            finalDate = solar.toString()
        }
        if (RecurrenceEngine.endTypeLiteral(endType) == "UNTIL_DATE" && parseDateLoose(endDate) == null) {
            saveError("截止日期无效，请重新选择")
            return
        }
        // 双向显示必须选重复：不重复的日子只有单一方向有数据，双向无意义
        if (displayDir == "TWO_WAY_COUNTDOWN" && RecurrenceEngine.repeatUnitLiteral(repeatUnit) == "NONE") {
            saveError("双向显示需要选择重复规则"); return
        }
        // 仅当用户主动选择「只看已过」时才抹掉重复规则；自动推断出的方向不静默改动用户配置。
        val finalRepeatUnit =
            if (displayDirTouched && displayDir == "ONE_WAY_POSITIVE") "NONE" else repeatUnit
        val finalEndType = if (finalRepeatUnit == "NONE") "FOREVER" else endType
        // 落点策略不显示的信息（每天 / 普通日期）一律按默认顺延落库，
        // 清理历史遗留的 SKIP，避免隐藏选项仍影响后续计算。
        val finalLanding = if (
            RecurrenceEngine.repeatUnitLiteral(finalRepeatUnit) != "NONE" &&
            needsLandingChoice(finalDate, calendarType, if (calendarType == "lunar") lunarDay else 0, finalRepeatUnit, today)
        ) landing else "CLAMP"
        // 关注方向落库前的最终防呆：若手选方向与最终日期不匹配（改了日期后方向没跟着变），
        // 自动回落到该日期唯一有数据的方向，避免保存后出现「选了方向却没数字」。
        val finalDateObj = parseDateLoose(finalDate)
        val finalRepeated = RecurrenceEngine.repeatUnitLiteral(finalRepeatUnit) != "NONE"
        val finalHasPast = finalRepeated || (finalDateObj != null && !finalDateObj.isAfter(today))
        val finalHasRemain = finalRepeated || (finalDateObj != null && !finalDateObj.isBefore(today))
        val finalDisplayType = when (displayDir) {
            "ONE_WAY_COUNTDOWN" -> if (finalHasRemain) "ONE_WAY_COUNTDOWN" else autoDisplayType(finalDate, today)
            "ONE_WAY_POSITIVE" -> if (finalHasPast) "ONE_WAY_POSITIVE" else autoDisplayType(finalDate, today)
            else -> "TWO_WAY_COUNTDOWN"
        }
        vm.saveCountdown(
            id, title, finalDate, category, tone, includeStart, remind, note,
            calendarType,
            if (calendarType == "lunar") lunarYear else 0,
            if (calendarType == "lunar") lunarMonth else 0,
            if (calendarType == "lunar") lunarDay else 0,
            if (calendarType == "lunar") lunarLeap else false,
            repeatUnit = finalRepeatUnit,
            repeatInterval = repeatInterval,
            endType = finalEndType,
            endCount = endCount,
            endDate = endDate,
            landing = finalLanding,
            displayType = finalDisplayType,
        )
        nav.popBackStack()
    }

    // 预览规则用同一个 fromEntity 解析入口，保证表单/保存/展示三处口径完全一致
    val previewRule = remember(calendarType, date, lunarYear, lunarMonth, lunarDay, lunarLeap, repeatUnit, repeatInterval, endType, endCount, endDate, landing) {
        val originIso = if (calendarType == "lunar") {
            com.dailyrecord.app.util.lunarToSolar(lunarYear, lunarMonth, lunarDay, lunarLeap)?.toString() ?: ""
        } else {
            date
        }
        if (originIso.isBlank()) {
            null
        } else {
            RecurrenceEngine.fromEntity(
                CountdownEntity(
                    id = "", title = "", targetDate = originIso, category = "", tone = "",
                    sortOrder = 0, includeStartDay = false, remindDays = 0,
                    calendarType = calendarType, lunarYear = lunarYear, lunarMonth = lunarMonth,
                    lunarDay = lunarDay, lunarLeap = lunarLeap, note = "",
                    repeatUnit = repeatUnit, repeatInterval = repeatInterval,
                    endType = endType, endCount = endCount, endDate = endDate, landing = landing,
                )
            )
        }
    }
    val previewDates = remember(previewRule, today) {
        if (previewRule == null || previewRule.unit == com.dailyrecord.app.util.RepeatUnit.NONE) {
            emptyList()
        } else {
            RecurrenceEngine.previewNextDates(previewRule, 3, today).take(3)
        }
    }

    SubPage(
        title = if (id == null) "新建倒数日" else "编辑倒数日",
        onBack = { nav.popBackStack() },
        actions = {
            Text("保存", fontSize = 16.sp, color = LocalTokens.current.Accent, modifier = Modifier.noRippleClickable { trySave() }.onGloballyPositioned { saveAnchorTop = it.positionInRoot().y })
        },
        onOutsideClick = null,
    ) {
            FieldLabel("日子名称（必填）")
            GlassTextField(title, { title = it }, "例如：我们的纪念日")
            Spacer(Modifier.height(Sp.BlockGap))
            // 历法切换：公历 / 农历
            FieldLabel("日期类型")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip("公历", active = calendarType == "solar") { calendarType = "solar"; applyAutoDir(date) }
                GlassChip("农历", active = calendarType == "lunar") {
                    calendarType = "lunar"
                    val solarIso = com.dailyrecord.app.util.lunarToSolar(lunarYear, lunarMonth, lunarDay, lunarLeap)?.toString() ?: ""
                    applyAutoDir(solarIso)
                }
            }
            Spacer(Modifier.height(10.dp))
            if (calendarType == "solar") {
                DateField("目标日期", date, onDate = { date = it; applyAutoDir(it) })
            } else {
                val solarPreview = com.dailyrecord.app.util.lunarToSolar(lunarYear, lunarMonth, lunarDay, lunarLeap)
                FieldLabel("农历日期")
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(LocalTokens.current.Glass.copy(alpha = if (LocalDark.current) 0.08f else 0.6f))
                        .noRippleClickable { showLunarDialog = true }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("📜", fontSize = 18.sp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                com.dailyrecord.app.util.lunarFullCN(LunarDate(lunarYear, lunarMonth, lunarDay, lunarLeap)),
                                fontSize = 14.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                if (solarPreview != null) "对应公历 ${com.dailyrecord.app.util.formatDateCN(solarPreview.toString())}" else "日期无效，请重新选择",
                                fontSize = 11.5.sp, color = if (solarPreview != null) LocalTokens.current.TextSecondary else LocalTokens.current.Danger,
                            )
                        }
                        Text("›", fontSize = 20.sp, color = LocalTokens.current.TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            // ---- 关注方向（双向 / 只看还有 / 只看已过） ----
            FieldLabel("关注方向")
            // 防呆：不重复的日子只有一个方向有数据。未来→只有「还有」；过去→只有「已过」。
            // 重复日子两个方向都有数据，三项全可用；「双向」始终可用（只显示有值的一栏）。
            val dirTargetIso = if (calendarType == "lunar") {
                com.dailyrecord.app.util.lunarToSolar(lunarYear, lunarMonth, lunarDay, lunarLeap)?.toString() ?: date
            } else date
            val dirTargetDate = parseDateLoose(dirTargetIso)
            val dirIsRepeated = RecurrenceEngine.repeatUnitLiteral(repeatUnit) != "NONE"
            // 只看已过一律不重复、按正数日累计，所以其可用性只看目标日期是否已过，与当前重复规则无关
            val dirHasPast = dirTargetDate != null && !dirTargetDate.isAfter(today)
            // 重复日子确实有「还有」天数（下次发生），故「只看还有」可用性受重复规则影响
            val dirHasRemain = dirIsRepeated || (dirTargetDate != null && !dirTargetDate.isBefore(today))
            val dirChoices = listOf(
                "TWO_WAY_COUNTDOWN" to "双向显示",
                "ONE_WAY_COUNTDOWN" to "只看还有",
                "ONE_WAY_POSITIVE" to "只看已过",
            )
            // 每个方向 chip 的顶边，提示严格显示在被点 chip 上方
            val dirTops = remember { mutableStateMapOf<String, Float>() }
            // 选项直接平铺，不加背景框（与心情等选项区一致）
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dirChoices.forEach { (key, label) ->
                    val available = when (key) {
                        "ONE_WAY_COUNTDOWN" -> dirHasRemain
                        "ONE_WAY_POSITIVE" -> dirHasPast
                        else -> true
                    }
                    GlassChip(
                        label,
                        active = displayDir == key,
                        modifier = Modifier.onGloballyPositioned { dirTops[key] = it.positionInRoot().y },
                        onClick = {
                            if (available) {
                                // 只切换显示方向，不改动重复规则——重复规则以当前值为准，
                                // 避免切到双向时自动改重复导致「只看已过」误变可选。
                                displayDir = key; displayDirTouched = true
                                // 双向必须重复：切到双向但当前不重复时明确提示（不自动改，由用户选）
                                if (key == "TWO_WAY_COUNTDOWN" && RecurrenceEngine.repeatUnitLiteral(repeatUnit) == "NONE") {
                                    val top = dirTops[key]
                                    val msg = "双向显示请选择重复规则"
                                    if (top != null) vm.showToastAbove(msg, top) else vm.showToast(msg)
                                }
                            } else {
                                val msg = if (key == "ONE_WAY_COUNTDOWN") "当前日期没有「还有」天数" else "当前日期没有「已过」天数"
                                val top = dirTops[key]
                                if (top != null) vm.showToastAbove(msg, top) else vm.showToast(msg)
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    dirIsRepeated -> "重复日子可任选。"
                    dirHasPast && !dirHasRemain -> "日期已过，仅「只看已过」有数据。"
                    dirHasRemain && !dirHasPast -> "日期在未来，仅「只看还有」有数据。"
                    else -> "默认按日期自动选择。"
                },
                fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary,
            )
            Spacer(Modifier.height(Sp.BlockGap))
            // ---- 通用重复规则：只看已过时无需重复，整块隐藏 ----
            if (displayDir != "ONE_WAY_POSITIVE") {
            FieldLabel("重复规则")
            val ruleT = LocalTokens.current
            val repeatChoices = listOf(
                "NONE" to "不重复",
                "YEAR" to if (calendarType == "lunar") "每农历年" else "每年",
                "MONTH" to if (calendarType == "lunar") "每农历月" else "每月",
                "DAY" to "每天",
            )
            GlassCard {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeatChoices.forEach { (key, label) ->
                        // 双向显示必须重复：禁用「不重复」选项，点击给出提示
                        val disabled = displayDir == "TWO_WAY_COUNTDOWN" && key == "NONE"
                        GlassChip(
                            label,
                            active = RecurrenceEngine.repeatUnitLiteral(repeatUnit) == key,
                            onClick = {
                                if (disabled) { saveError("双向显示需要选择重复规则"); return@GlassChip }
                                repeatUnit = key
                                if (key == "NONE") endType = "FOREVER"
                                // 从「每天」(上限999) 切到年/月(上限99) 时收敛间隔，避免显示与落库不一致
                                if (key != "DAY" && key != "NONE" && repeatInterval > 99) repeatInterval = 99
                                // 用户未手选方向时，重复规则变化会改变可用方向，按新规则重新推断
                                applyAutoDir(dirTargetIso)
                            },
                        )
                    }
                }
                if (RecurrenceEngine.repeatUnitLiteral(repeatUnit) != "NONE") {
                    Spacer(Modifier.height(14.dp))
                    // 每天重复允许间隔到 999 天；年/月重复沿用 1..99
                    val intervalRange = if (RecurrenceEngine.repeatUnitLiteral(repeatUnit) == "DAY") 1..999 else 1..99
                    NumberStepper(repeatInterval.coerceIn(intervalRange), { repeatInterval = it }, intervalRange, label = "间隔 N")
                    Spacer(Modifier.height(14.dp))
                    Text("终止方式", fontSize = 12.5.sp, color = ruleT.TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassChip("长期重复", active = RecurrenceEngine.endTypeLiteral(endType) == "FOREVER") { endType = "FOREVER" }
                        GlassChip("共 N 次", active = RecurrenceEngine.endTypeLiteral(endType) == "COUNT") { endType = "COUNT" }
                        GlassChip("截止日期", active = RecurrenceEngine.endTypeLiteral(endType) == "UNTIL_DATE") { endType = "UNTIL_DATE" }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (RecurrenceEngine.endTypeLiteral(endType) == "COUNT") {
                        NumberStepper(endCount, { endCount = it }, 1..999, label = "重复次数（含首次）")
                        Spacer(Modifier.height(12.dp))
                    } else if (RecurrenceEngine.endTypeLiteral(endType) == "UNTIL_DATE") {
                        DateField("截止日期", endDate, onDate = { endDate = it })
                        Spacer(Modifier.height(12.dp))
                    }
                    // 只有真会遇到「无此日」的日期才显示落点策略；否则连间距一起省掉
                    val landingCheckIso = if (calendarType == "lunar") {
                        com.dailyrecord.app.util.lunarToSolar(lunarYear, lunarMonth, lunarDay, lunarLeap)?.toString() ?: ""
                    } else date
                    if (needsLandingChoice(
                            landingCheckIso, calendarType,
                            if (calendarType == "lunar") lunarDay else 0,
                            repeatUnit, today,
                        )
                    ) {
                        Text("落点策略", fontSize = 12.5.sp, color = ruleT.TextSecondary)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassChip("无此日顺延到月末", active = RecurrenceEngine.landingLiteral(landing) == "CLAMP") { landing = "CLAMP" }
                            GlassChip("无此日跳过", active = RecurrenceEngine.landingLiteral(landing) == "SKIP") { landing = "SKIP" }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    val previewText = previewDates.joinToString("、") { d -> vm.mask(formatDateCN(d.toString())) }
                    Text(
                        if (previewText.isBlank()) "接下来：暂无后续发生日" else "接下来：$previewText",
                        fontSize = 11.5.sp, color = ruleT.TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("重复次数包含首次；跳过的一次不计入次数。", fontSize = 11.sp, color = LocalTokens.current.TextSecondary, modifier = Modifier.padding(start = 4.dp))
            }
            Spacer(Modifier.height(Sp.BlockGap))
            // 分类标题：左侧说明 + 右侧管理按钮（增删改统一在管理弹窗处理）
            // 标题用无下边距的纯文字（而非 FieldLabel），让 CenterVertically 真正对齐文字与按钮的视觉中心；
            // 与下方 chips 的间距改由独立 Spacer 提供，避免 FieldLabel 的 bottom padding 把文字顶高。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "分类",
                    fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                    color = LocalTokens.current.TextSecondary,
                    modifier = Modifier.padding(start = 2.dp),
                )
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(LocalTokens.current.Glass.copy(alpha = if (LocalDark.current) 0.12f else 0.7f))
                        .noRippleClickable { showCategoryManage = true }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Settings, contentDescription = "管理分类", tint = LocalTokens.current.Accent, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("管理", fontSize = 10.5.sp, color = LocalTokens.current.Accent)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            // 分类 chips：只保留选择，增删改走管理弹窗。
            // 归档 chip 恒在：编辑归档项时若归档分类行意外缺失，当前分类仍要有对应 chip，
            // 否则一进表单就会被默认选中项误改。
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.forEach { cat ->
                    GlassIconChip(
                        icon = iconFor(cat.icon),
                        text = cat.name,
                        active = category == cat.name,
                        onClick = { category = cat.name },
                    )
                }
                if (categories.none { it.name == Archive.CATEGORY_NAME }) {
                    GlassIconChip(
                        icon = iconFor(Archive.ICON_KEY),
                        text = Archive.CATEGORY_NAME,
                        active = category == Archive.CATEGORY_NAME,
                        onClick = { category = Archive.CATEGORY_NAME },
                    )
                }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            FieldLabel("卡片颜色")
            // ① 预设色块两行显示，直接点选（12 色分 2 行、每行 6 个，无需横向滚动）
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TONE_PRESETS.chunked(6).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (hex, _) ->
                            val c = parseTone(hex)
                            val selected = tone.equals(hex, ignoreCase = true)
                            Box(
                                Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(10.dp)).background(c)
                                    .then(if (selected) Modifier.border(2.dp, LocalTokens.current.Text, RoundedCornerShape(10.dp)) else Modifier)
                                    .noRippleClickable { tone = hex },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) Text("✓", fontSize = 16.sp, color = Color.White)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            // ② 卡片颜色示例：用当前主题色预览 Hero 卡片效果
            FieldLabel("卡片颜色示例")
            val previewColor = parseTone(tone)
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(listOf(previewColor, previewColor.copy(alpha = 0.82f), previewColor.copy(red = (previewColor.red + 0.18f).coerceAtMost(1f), green = (previewColor.green + 0.12f).coerceAtMost(1f)))))
                    .padding(16.dp),
            ) {
                Column {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.22f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("倒数日", fontSize = 10.sp, color = Color.White)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("距离 重要日子 还有 30 天", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(2.dp))
                    Text(tone, fontSize = 11.sp, color = Color.White.copy(alpha = 0.88f))
                }
            }
            Spacer(Modifier.height(12.dp))
            // ③ 自定义按钮：点击弹出调色盘二级页（复用次级按钮，保持尺寸与圆角一致）
            SecondaryButton("🎨 自定义颜色（打开调色盘）", height = 46.dp) { showToneDialog = true }
            Spacer(Modifier.height(Sp.BlockGap))
            // 其他设置：正数包含起始日、提前提醒为同一层级设置项
            FieldLabel("其他设置")
            GlassCard {
                SwitchRow("正数包含起始日（+1天）", includeStart) { includeStart = it }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().noRippleClickable { showRemindDialog = true }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("提前提醒", fontSize = 14.sp, color = LocalTokens.current.Text)
                    Text(if (remind > 0) "提前 $remind 天 ›" else "不提醒 ›", fontSize = 13.sp, color = LocalTokens.current.Accent)
                }
            }
            Text("例：2024-02-22 到今天，含起始日会把第 1 天也算入", fontSize = 11.sp, color = LocalTokens.current.TextSecondary, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
            Spacer(Modifier.height(Sp.BlockGap))
            FieldLabel("写给这天")
            GlassTextField(note, { note = it }, "写点什么…", singleLine = false, minLines = 3)
            Spacer(Modifier.height(18.dp))
            PrimaryButton(if (id == null) "保存这个日子" else "保存修改", modifier = Modifier.onGloballyPositioned { saveAnchorTop = it.positionInRoot().y }) { trySave() }
            Spacer(Modifier.height(12.dp))
            Text("倒数日仅保存在你的设备本地", fontSize = 12.sp, color = LocalTokens.current.TextSecondary, modifier = Modifier.align(Alignment.CenterHorizontally))
    }

    if (showCategoryManage) {
        CategoryManageDialog(
            categories = categories,
            vm = vm,
            currentCategory = category,
            onCategoryChanged = { category = it },
            onDismiss = { showCategoryManage = false },
        )
    }
    if (showToneDialog) {
        ToneDialog(current = tone, onDismiss = { showToneDialog = false }) { tone = it; showToneDialog = false }
    }
    if (showLunarDialog) {
        LunarDateDialog(
            year = lunarYear, month = lunarMonth, day = lunarDay, leap = lunarLeap,
            onDismiss = { showLunarDialog = false },
            onConfirm = { y, m, d, lp ->
                // 表单显示必须严格等于用户在弹窗里选的农历日期；
                // 后续发生日由 RecurrenceEngine 现算，不再写库滚动 targetDate。
                lunarYear = y; lunarMonth = m; lunarDay = d; lunarLeap = lp
                showLunarDialog = false
                com.dailyrecord.app.util.lunarToSolar(y, m, d, lp)?.toString()?.let { applyAutoDir(it) }
            },
        )
    }
    if (showRemindDialog) {
        GlassDialog("提前提醒", onDismiss = { showRemindDialog = false }) {
            Text("在目标日期前多少天提醒你（需要 App 被打开时检查）", fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary)
            Spacer(Modifier.height(8.dp))
            listOf(0 to "不提醒", 1 to "提前 1 天", 3 to "提前 3 天", 7 to "提前 7 天", 15 to "提前 15 天", 30 to "提前 30 天").forEach { (days, label) ->
                Text(
                    (if (days == remind) "✓ " else "  ") + label,
                    fontSize = 14.sp, color = LocalTokens.current.Text,
                    modifier = Modifier.fillMaxWidth().noRippleClickable { remind = days; showRemindDialog = false }.padding(vertical = 8.dp),
                )
            }
        }
    }
}

/** 农历日期选择器：年份 +/-、月份 12 宫格、日 宫格、闰月开关 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LunarDateDialog(
    year: Int, month: Int, day: Int, leap: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int, Int, Boolean) -> Unit,
) {
    var pickYear by remember { mutableIntStateOf(year.coerceIn(1900, 2100)) }
    var pickMonth by remember { mutableIntStateOf(month.coerceIn(1, 12)) }
    var pickLeap by remember { mutableStateOf(leap) }
    val leapMonthHere = com.dailyrecord.app.util.lunarLeapMonth(pickYear)
    val dayCount = com.dailyrecord.app.util.lunarMonthDayCount(pickYear, pickMonth, pickLeap)
    var pickDay by remember(pickYear, pickMonth, pickLeap) { mutableIntStateOf(day.coerceIn(1, dayCount)) }
    // 三级选择：day=日网格，month=月份列表（含闰月），year=年份列表
    var level by remember { mutableStateOf("day") }
    var yearPageStart by remember { mutableIntStateOf((pickYear / 12) * 12) }
    val t = LocalTokens.current

    // 切换年份/月份时，若闰月不再存在则复位
    LaunchedEffect(pickYear, pickMonth) {
        if (pickLeap && leapMonthHere != pickMonth) pickLeap = false
        if (pickDay > com.dailyrecord.app.util.lunarMonthDayCount(pickYear, pickMonth, pickLeap)) {
            pickDay = com.dailyrecord.app.util.lunarMonthDayCount(pickYear, pickMonth, pickLeap)
        }
    }

    GlassDialog(
        title = when (level) { "year" -> "选择农历年份"; "month" -> "选择农历月份"; else -> "选择农历日期" },
        onDismiss = onDismiss,
    ) {
        val todayLunar = com.dailyrecord.app.util.solarToLunar(LocalDate.now())
        if (level == "year") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("‹", fontSize = 28.sp, color = t.Accent,
                    modifier = Modifier.noRippleClickable { yearPageStart = (yearPageStart - 12).coerceAtLeast(1900) }.padding(horizontal = 12.dp))
                Text("${yearPageStart} - ${yearPageStart + 11}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = t.Text)
                Text("›", fontSize = 28.sp, color = t.Accent,
                    modifier = Modifier.noRippleClickable { yearPageStart = (yearPageStart + 12).coerceAtMost(2088) }.padding(horizontal = 12.dp))
            }
            Spacer(Modifier.height(12.dp))
            for (row in 0..2) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (col in 0..3) {
                        val y = yearPageStart + row * 4 + col
                        val active = y == pickYear
                        Box(
                            Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (active) t.Accent else t.Glass.copy(alpha = 0.4f))
                                .noRippleClickable { pickYear = y; pickLeap = false; level = "month" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${y}年", fontSize = 14.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color.White else t.Text)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        } else {
            val monthLabel = (if (pickLeap) "闰" else "") + com.dailyrecord.app.util.lunarMonthNameCN(pickMonth) + "月"
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("‹", fontSize = 28.sp, color = t.Accent, modifier = Modifier.noRippleClickable {
                    if (level == "month") {
                        pickYear = (pickYear - 1).coerceAtLeast(1900)
                    } else {
                        var m = pickMonth - 1; var y = pickYear
                        if (m < 1) { m = 12; y-- }
                        pickMonth = m; pickYear = y.coerceAtLeast(1900); pickLeap = false
                    }
                }.padding(horizontal = 12.dp))
                Text(
                    "$pickYear 年  $monthLabel",
                    fontSize = 17.sp, fontWeight = FontWeight.Bold, color = t.AccentStrong,
                    modifier = Modifier.noRippleClickable { level = if (level == "day") "month" else "year" },
                )
                Text("›", fontSize = 28.sp, color = t.Accent, modifier = Modifier.noRippleClickable {
                    if (level == "month") {
                        pickYear = (pickYear + 1).coerceAtMost(2100)
                    } else {
                        var m = pickMonth + 1; var y = pickYear
                        if (m > 12) { m = 1; y++ }
                        pickMonth = m; pickYear = y.coerceAtMost(2100); pickLeap = false
                    }
                }.padding(horizontal = 12.dp))
            }
            Spacer(Modifier.height(12.dp))
            if (level == "month") {
                FieldLabel("农历月")
                val monthOptions = (1..12).flatMap { m ->
                    listOf(m to false) + if (leapMonthHere == m) listOf(m to true) else emptyList()
                }
                // 固定 4 列宽度：有闰月时第 13 格留在最左侧，不会撑满整行看起来居中
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val cellW = (maxWidth - 24.dp) / 4
                    Column {
                    monthOptions.chunked(4).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (m, lp) ->
                                val active = m == pickMonth && lp == pickLeap
                                val isTodayMonth = todayLunar?.let {
                                    it.year == pickYear && it.month == m && it.leap == lp
                                } ?: false
                                val label = (if (lp) "闰" else "") + com.dailyrecord.app.util.lunarMonthNameCN(m) + "月"
                                Box(
                                    Modifier.width(cellW).height(42.dp).clip(RoundedCornerShape(12.dp))
                                        .background(if (active) t.Accent else t.Glass.copy(alpha = 0.4f))
                                        .then(if (!active && isTodayMonth) Modifier.border(1.5.dp, t.Accent, RoundedCornerShape(12.dp)) else Modifier)
                                        .noRippleClickable { pickMonth = m; pickLeap = lp; level = "day" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(label, fontSize = 13.sp, fontWeight = if (active || isTodayMonth) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) Color.White else if (isTodayMonth) t.Accent else t.Text)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    }
                }
            } else {
                FieldLabel("农历日（本月 $dayCount 天）")
                // 固定 6 列等宽铺满，最后一行同样左对齐
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val cellW = (maxWidth - 40.dp) / 6
                    Column {
                    (1..dayCount).chunked(6).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { d ->
                                val active = d == pickDay
                                val isToday = todayLunar?.let {
                                    it.year == pickYear && it.month == pickMonth && it.day == d && it.leap == pickLeap
                                } ?: false
                                Box(
                                    Modifier.width(cellW).height(42.dp).clip(RoundedCornerShape(12.dp))
                                        .background(if (active) t.Accent else t.Glass.copy(alpha = 0.4f))
                                        .then(if (!active && isToday) Modifier.border(1.5.dp, t.Accent, RoundedCornerShape(12.dp)) else Modifier)
                                        .noRippleClickable { pickDay = d },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        com.dailyrecord.app.util.lunarMonthDayCN(com.dailyrecord.app.util.LunarDate(pickYear, pickMonth, d, pickLeap)).substringAfter("月"),
                                        fontSize = 12.sp, fontWeight = if (active || isToday) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) Color.White else if (isToday) t.Accent else t.Text,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        DialogActions(onCancel = onDismiss, onConfirm = { onConfirm(pickYear, pickMonth, pickDay, pickLeap && leapMonthHere == pickMonth) })
    }
}

@Composable
private fun CategoryDialog(onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf("🎂") }
    var color by remember { mutableStateOf("#4F6BED") }
    GlassDialog(title = "新建分类", onDismiss = onDismiss) {
        FieldLabel("分类名称")
        GlassTextField(name, { name = it }, "例如：旅行")
        Spacer(Modifier.height(12.dp))
        FieldLabel("选择图标")
        IconGrid(icon) { icon = it }
        Spacer(Modifier.height(12.dp))
        FieldLabel("图标颜色")
        ColorGrid(color) { color = it }
        Spacer(Modifier.height(12.dp))
        DialogActions(onCancel = onDismiss, onConfirm = { if (name.isNotBlank()) onSave(name, icon, color) })
    }
}

/**
 * 分类集中管理弹窗（标题右侧齿轮入口）：
 * - 列表：逐条展示图标 + 名称 + 颜色，点行进入编辑，右侧删除按钮进确认；
 * - 新建：复用 [CategoryDialog]；
 * - 编辑：复用 [IconGrid]/[ColorGrid]，改名/删除后同步表单当前选中项，避免选中已不存在的分类名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryManageDialog(
    categories: List<CategoryEntity>,
    vm: AppViewModel,
    currentCategory: String,
    onCategoryChanged: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // null = 列表视图；否则为正在编辑的分类 id
    var editingId by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var categoryToDelete by remember { mutableStateOf<CategoryEntity?>(null) }
    val t = LocalTokens.current
    // 归档分类为系统内置：双重防线——这里取不到编辑态，列表里也不渲染编辑/删除入口。
    val editing = categories.firstOrNull { it.id == editingId && !it.isArchiveCategory() }
    val deleting = categoryToDelete?.takeIf { !it.isArchiveCategory() }

    val title = when {
        deleting != null -> "删除分类"
        editing != null -> "编辑分类"
        else -> "管理分类"
    }
    GlassDialog(
        title = title,
        // 逐级返回：删除确认 → 编辑 → 关闭整个管理弹窗
        onDismiss = {
            when {
                categoryToDelete != null -> categoryToDelete = null
                editingId != null -> editingId = null
                else -> onDismiss()
            }
        },
    ) {
        when {
            deleting != null -> {
                Text(
                    "删除「${deleting.name}」后，使用该分类的倒数日记录会保留，分类变为空。",
                    fontSize = 13.sp, color = t.Text, lineHeight = 19.sp,
                )
                Spacer(Modifier.height(14.dp))
                DialogActions(
                    onCancel = { categoryToDelete = null },
                    cancelText = "取消",
                    confirmText = "删除",
                    onConfirm = {
                        // 与表单长按删除保持一致：用 removeCategory 清空引用后再删除分类
                        vm.removeCategory(deleting)
                        if (currentCategory == deleting.name) onCategoryChanged("")
                        categoryToDelete = null
                    },
                    confirmFirst = true,
                )
            }
            editing != null -> {
                CategoryEditPanel(
                    category = editing,
                    onCancel = { editingId = null },
                    onSave = { name, icon, color ->
                        // 查重失败时 VM 回调 false：保留编辑态不关弹窗，也不改表单选中项
                        vm.updateCategory(editing, name, icon, color) { ok ->
                            if (ok) {
                                // 改名后若表单正选中该项，同步为新名称
                                if (currentCategory == editing.name) onCategoryChanged(name.trim())
                                editingId = null
                            }
                        }
                    },
                )
            }
            else -> {
                val scrollState = rememberScrollState()
                // 归档为系统分类：恒在末位、不参与拖动排序；其余分类可长按拖动改变顺序。
                val regularCategories = categories.filterNot { it.isArchiveCategory() }
                val archiveCategory = categories.firstOrNull { it.isArchiveCategory() }
                // 分类行内容复用：拖动区与固定的归档行共用同一套渲染，避免视觉不一致。
                val rowBody: @Composable (CategoryEntity) -> Unit = { cat ->
                    val catColor = parseTone(cat.color)
                    val isSystem = cat.isArchiveCategory()
                    Row(
                        Modifier.fillMaxWidth().height(CategoryRowHeight).clip(RoundedCornerShape(12.dp))
                            .background(t.Glass.copy(alpha = if (LocalDark.current) 0.08f else 0.6f))
                            // 固定卡片高度：显式行高让内容不会撑破 54dp 而压盖相邻行。
                            // 归档行不可进入编辑态；其它分类保持既有编辑能力。
                            .then(if (isSystem) Modifier else Modifier.noRippleClickable { editingId = cat.id })
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(catColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(iconFor(cat.icon), contentDescription = null, tint = catColor, modifier = Modifier.size(19.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(cat.name, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = t.Text, maxLines = 1)
                                if (isSystem) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "系统",
                                        fontSize = 10.sp,
                                        lineHeight = 13.sp,
                                        color = t.TextSecondary,
                                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(t.GlassStroke.copy(alpha = 0.35f)).padding(horizontal = 5.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            Text(cat.color, fontSize = 10.5.sp, lineHeight = 14.sp, color = t.TextSecondary)
                        }
                        Spacer(Modifier.width(8.dp))
                        // 归档分类不渲染删除入口；VM 层另有守卫，避免绕过 UI 的调用。
                        if (!isSystem) {
                            Box(
                                Modifier.size(28.dp).clip(RoundedCornerShape(9.dp))
                                    .background(t.Danger.copy(alpha = 0.14f))
                                    .noRippleClickable { categoryToDelete = cat },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Delete, contentDescription = "删除分类", tint = t.Danger, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(scrollState)) {
                    if (categories.isEmpty()) {
                        Text("暂无分类，点下方按钮新建", fontSize = 13.sp, color = t.TextSecondary)
                    }
                    if (regularCategories.isNotEmpty()) {
                        ReorderableColumn(
                            items = regularCategories,
                            itemKey = { it.id },
                            // 间距完全交给 itemHeight：row lambda 内只渲染卡片，不再叠 Spacer。
                            itemHeight = CategoryRowItemHeight,
                            scrollState = scrollState,
                            onReorder = { from, to ->
                                val reordered = regularCategories.toMutableList().also { it.add(to, it.removeAt(from)) }
                                vm.reorderCategories(reordered.map { it.id })
                            },
                        ) { cat, _ ->
                            rowBody(cat)
                        }
                    }
                    archiveCategory?.let { cat ->
                        // 归档行固定末位、不参与拖动；用同样的 62dp 格高包一层，保证行距一致。
                        Box(Modifier.fillMaxWidth().height(CategoryRowItemHeight)) {
                            rowBody(cat)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("长按分类可拖动排序", fontSize = 11.sp, color = t.TextSecondary)
                Spacer(Modifier.height(8.dp))
                SecondaryButton("＋ 新建分类", height = 44.dp) { showCreate = true }
            }
        }
    }

    // 新建分类复用现有弹窗；创建后停留在本列表，可继续管理
    if (showCreate) {
        CategoryDialog(onDismiss = { showCreate = false }) { name, icon, color ->
            // 查重失败时 VM 回调 false：保持弹窗打开，用户可改名重试
            vm.addCategory(name, icon, color) { ok ->
                if (ok) showCreate = false
            }
        }
    }
}

/** 分类编辑面板：remember 以 id 为 key，切换编辑对象时临时名称/图标/颜色整体重置 */
@Composable
private fun CategoryEditPanel(
    category: CategoryEntity,
    onCancel: () -> Unit,
    onSave: (String, String, String) -> Unit,
) {
    var name by remember(category.id) { mutableStateOf(category.name) }
    var icon by remember(category.id) { mutableStateOf(category.icon) }
    var color by remember(category.id) { mutableStateOf(category.color) }

    FieldLabel("分类名称")
    GlassTextField(name, { name = it }, "例如：旅行")
    Spacer(Modifier.height(12.dp))
    FieldLabel("选择图标")
    IconGrid(icon) { icon = it }
    Spacer(Modifier.height(12.dp))
    FieldLabel("图标颜色")
    ColorGrid(color) { color = it }
    DialogActions(
        onCancel = onCancel,
        confirmText = "保存",
        onConfirm = { if (name.isNotBlank()) onSave(name, icon, color) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToneDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val t = LocalTokens.current
    // 从当前颜色解析 HSV 作为滑条初值
    val initialHsv = FloatArray(3)
    android.graphics.Color.colorToHSV(parseTone(current).toArgb(), initialHsv)
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }
    var hexInput by remember { mutableStateOf(current) }

    // 由 HSV 实时计算当前颜色与 HEX
    val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value))
    val pickedColor = Color(argb)
    val pickedHex = String.format("#%06X", argb and 0xFFFFFF)

    fun hexOf(h: Float, s: Float, v: Float): String =
        String.format("#%06X", android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)) and 0xFFFFFF)

    // 输入合法 HEX 时同步回 HSV，保证输入框、滑条、预览三者一致
    fun syncHexToHsv(s: String) {
        val raw = s.trim().removePrefix("#")
        if (raw.length == 6 && raw.all { it.isDigit() || it.lowercase() in "abcdef" }) {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(android.graphics.Color.parseColor("#$raw"), hsv)
            hue = hsv[0]; saturation = hsv[1]; value = hsv[2]
        }
    }

    GlassDialog(title = "调色盘 · 自定义颜色", onDismiss = onDismiss) {
        // 实时预览条：随滑条/HEX 实时变化
        Box(
            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(pickedColor, pickedColor.copy(alpha = 0.82f)))),
            contentAlignment = Alignment.Center,
        ) {
            Text(pickedHex, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                color = if (saturation > 0.5f && value > 0.5f) Color.White else t.Text)
        }
        Spacer(Modifier.height(Sp.BlockGap))
        // 色相滑条：彩虹渐变直接铺在滑条轨道位置，滑块 riding 在色带上（与其他滑条样式一致，不再分离）
        FieldLabel("色相")
        Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00),
                            Color(0xFF00FFFF), Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
                        )
                    )
                )
            )
            Slider(
                value = hue,
                onValueChange = { hue = it; hexInput = hexOf(it, saturation, value) },
                valueRange = 0f..360f,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = pickedColor,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                ),
            )
        }
        // 饱和度滑条
        FieldLabel("饱和度")
        Slider(value = saturation, onValueChange = { saturation = it; hexInput = hexOf(hue, it, value) }, valueRange = 0f..1f,
            colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = pickedColor, activeTrackColor = pickedColor))
        // 明度滑条
        FieldLabel("明度")
        Slider(value = value, onValueChange = { value = it; hexInput = hexOf(hue, saturation, it) }, valueRange = 0f..1f,
            colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = pickedColor, activeTrackColor = pickedColor))
        Spacer(Modifier.height(6.dp))
        // HEX 直接输入
        FieldLabel("或直接输入 HEX（#RRGGBB）")
        GlassTextField(hexInput, { hexInput = it; syncHexToHsv(it) }, "#4F6BED")
        Text("拖动滑条或输入 HEX，上方示例与色值实时同步", fontSize = 11.sp, color = t.TextSecondary, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
        // 始终以当前 HSV 计算出的颜色为准，避免旧 HEX 值覆盖滑条选择
        DialogActions(onCancel = onDismiss, confirmText = "使用此颜色", onConfirm = { onSave(pickedHex) })
    }
}

@Composable
fun CountdownDetailScreen(vm: AppViewModel, nav: NavController, id: String?) {
    val all by vm.countdowns.collectAsState()
    val categories by vm.categories.collectAsState()
    // 与列表页同样订阅 today，跨零点 / 回前台详情天数才会刷新
    val today by vm.today.collectAsState()
    val item = remember(id, all) { all.find { it.id == id } }
    if (item == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("未找到", color = LocalTokens.current.Text) }; return }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showEndedBlock by remember { mutableStateOf(false) }
    var showUnarchivePicker by remember { mutableStateOf(false) }
    val a = vm.anchorFor(item, today)
    val detailNext = a.nextDate
    SubPage(title = "日子详情", onBack = { nav.popBackStack() }) {
            HeroCard(heroView(item, a, vm, today))
            Spacer(Modifier.height(12.dp))
            SectionTitle("日子信息")
            GlassCard {
            Row { Box(Modifier.weight(1f)) { InfoCell("目标日期", vm.mask(countdownDateText(item, a, vm))) }; Box(Modifier.weight(1f)) { InfoCell("类型", anchorTagText(item, a)) } }
            Row { Box(Modifier.weight(1f)) { InfoCell("分类", if (item.category.isBlank()) "未分类" else vm.mask(item.category)) }; Box(Modifier.weight(1f)) { InfoCell("提醒", if (item.remindDays > 0) "提前 ${vm.maskNumber(item.remindDays)} 天" else "无") } }
            // 不重复的日子与重复规则无关：整行隐藏「重复/终止」「下次/当前次数」，不留空行或占位
            if (RecurrenceEngine.repeatUnitLiteral(item.repeatUnit) != "NONE") {
                Row { Box(Modifier.weight(1f)) { InfoCell("重复", repeatSummaryText(item, vm)) }; Box(Modifier.weight(1f)) { InfoCell("终止", endSummaryText(item, vm)) } }
                Row {
                    Box(Modifier.weight(1f)) { InfoCell("下次", if (detailNext != null) vm.mask(formatDateCN(detailNext.toString())) else if (a.isToday) "就是今天" else "已结束") }
                    Box(Modifier.weight(1f)) { InfoCell("当前次数", occurrenceText(item, a, vm) ?: "—") }
                }
            }
            }
            if (item.note.isNotBlank()) {
                Spacer(Modifier.height(12.dp)); SectionTitle("写给这天")
                GlassCard { Text(vm.mask(vm.decryptNote(item.note)), fontSize = 14.sp, color = LocalTokens.current.Text, lineHeight = 22.sp) }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { PrimaryButton("编辑") { nav.navigate("countdown_edit/${item.id}") } }
                Box(Modifier.weight(1f)) { PrimaryButton("删除", danger = true) { showDeleteConfirm = true } }
            }
            // 归档项在详情页保留可达的移出入口，与列表左滑同一套结束态约束与分类选择窗。
            if (item.isArchived()) {
                Spacer(Modifier.height(10.dp))
                PrimaryButton("移出归档") {
                    if (isUiEnded(item, a)) showEndedBlock = true else showUnarchivePicker = true
                }
            }
    }
    if (showEndedBlock) {
        EndedUnarchiveBlockDialog(
            item = item,
            vm = vm,
            onDismiss = { showEndedBlock = false },
            onEdit = {
                showEndedBlock = false
                nav.navigate("countdown_edit/${item.id}")
            },
        )
    }
    if (showUnarchivePicker) {
        ArchiveCategoryPickerDialog(
            vm = vm,
            categories = categories,
            onDismiss = { showUnarchivePicker = false },
            onPick = { name ->
                showUnarchivePicker = false
                vm.unarchiveCountdown(item.id, name)
            },
        )
    }
    if (showDeleteConfirm) {
        GlassDialog("删除倒数日", onDismiss = { showDeleteConfirm = false }) {
            Text(
                "确定删除「${vm.mask(item.title)}」吗？删除后无法恢复。",
                fontSize = 13.sp, color = LocalTokens.current.Text, lineHeight = 19.sp,
            )
            DialogActions(
                onCancel = { showDeleteConfirm = false },
                cancelText = "取消",
                confirmText = "删除",
                onConfirm = { showDeleteConfirm = false; vm.deleteCountdown(item); nav.popBackStack() },
                confirmFirst = true,
            )
        }
    }
}

/**
 * Hero 文案：
 * 正数日 → 「已 {标题} 第 {天数} 天」
 * 倒数日 → 「距离 {标题} 还有 {天数} 天」
 * 今天   → 「就是今天 {标题}」
 * 标题与天数加大加粗，天数字号比标题更大。
 */
@Composable
private fun HeroPhrase(title: String, days: String, positive: Boolean, isToday: Boolean, color: Color) {
    val titleStyle = SpanStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, color = color)
    val numStyle = SpanStyle(fontSize = 52.sp, fontWeight = FontWeight.Bold, color = color)
    val smallStyle = SpanStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = color.copy(alpha = 0.92f))
    val text = buildAnnotatedString {
        if (isToday) {
            withStyle(smallStyle) { append("就是今天 ") }
            withStyle(titleStyle) { append(title) }
        } else if (positive) {
            withStyle(smallStyle) { append("已 ") }
            withStyle(titleStyle) { append(title) }
            withStyle(smallStyle) { append(" 第 ") }
            withStyle(numStyle) { append(days) }
            withStyle(smallStyle) { append(" 天") }
        } else {
            withStyle(smallStyle) { append("距离 ") }
            withStyle(titleStyle) { append(title) }
            withStyle(smallStyle) { append(" 还有 ") }
            withStyle(numStyle) { append(days) }
            withStyle(smallStyle) { append(" 天") }
        }
    }
    Text(text, lineHeight = 58.sp)
}

/** Hero 卡片视图数据：由倒数日 + 锚点 + 关注方向计算出 11 种场景的统一展示 */
internal data class HeroView(
    val tag: String,
    val meta: String,
    val leadBefore: String,
    val leadTitle: String,
    val leadAfter: String,
    val days: String,
    val leftLabel: String,
    val leftValue: String,
    val rightLabel: String,
    val rightValue: String,
    val tone: HeroTone,
    val tintColor: Color,
)
internal enum class HeroTone { COUNTDOWN, POSITIVE, ENDED, TODAY }

/** 根据数据计算 Hero 展示（场景规则见设计稿 11 场景表） */
/** 应用内调用：带隐私遮蔽的 HeroView */
internal fun heroView(item: CountdownEntity, a: Anchor, vm: AppViewModel, today: LocalDate): HeroView =
    heroViewOf(item, a, vm.settings.value.privacyOn, today)

/**
 * HeroView 纯函数（应用内与桌面卡片共用同一套场景逻辑，保证完全一致）。
 * @param privacyOn 隐私模式开关，true 时对标题/日期/数字遮蔽
 */
internal fun heroViewOf(item: CountdownEntity, a: Anchor, privacyOn: Boolean, today: LocalDate): HeroView {
    val mask: (String) -> String = { if (privacyOn && it.isNotEmpty()) "••••" else it }
    val maskNum: (Int) -> String = { if (privacyOn) "••" else it.toString() }
    val dt = parseDisplayType(item.displayType)
    val repeated = RecurrenceEngine.repeatUnitLiteral(item.repeatUnit) != "NONE"
    val title = mask(item.title)
    val dateText = mask(countdownDateText(item))
    val repeatText = when (RecurrenceEngine.repeatUnitLiteral(item.repeatUnit)) {
        "YEAR" -> if (item.calendarType == "lunar") "每农历年" else "每年"
        "MONTH" -> if (item.calendarType == "lunar") "每农历月" else "每月"
        "DAY" -> "每天"
        else -> "不重复"
    }
    // 卡片背景跟随该倒数日设置的主题色
    val tintColor = parseTone(item.tone)
    val metaPrefix = "$repeatText · 目标"
    val metaYear = parseDateLoose(item.targetDate)?.year?.toString() ?: ""

    // 就是今天：三种方向共有
    if (a.isToday) {
        return HeroView(
            tag = "就是今天", meta = "今天 · ${mask(formatDateCN(today.toString()))}",
            leadBefore = "就是今天 · ", leadTitle = title, leadAfter = "", days = "",
            leftLabel = "目标日期", leftValue = mask(formatDateCN(today.toString())),
            rightLabel = "状态", rightValue = "今天发生", tone = HeroTone.TODAY, tintColor = tintColor,
        )
    }

    // 只看已过：一律正数日累计（历史数据若有重复配置也按此口径），底部「起始日期 + 类型」，
    // 不显示重复信息、不显示下次纪念、无结束态
    if (dt == DisplayType.ONE_WAY_POSITIVE) {
        val past = anchorBigDaysText(item, a, maskNum)
        return HeroView(
            tag = "正数日", meta = "起始 $metaYear",
            leadBefore = "已 ", leadTitle = title, leadAfter = " 第", days = past,
            leftLabel = "起始日期", leftValue = dateText,
            rightLabel = "类型", rightValue = if (item.calendarType == "lunar") "农历 · 累计" else "公历 · 累计",
            tone = HeroTone.POSITIVE, tintColor = tintColor,
        )
    }

    val remaining = a.remainingDays
    val isEnded = remaining == null

    // 只看还有 + 结束态：卡片「— / 已结束」
    if (dt == DisplayType.ONE_WAY_COUNTDOWN && isEnded) {
        return HeroView(
            tag = "已结束", meta = "$metaPrefix $metaYear",
            leadBefore = "距离 ", leadTitle = title, leadAfter = " 还有", days = "—",
            leftLabel = "目标日期", leftValue = dateText,
            rightLabel = "状态", rightValue = "已结束", tone = HeroTone.ENDED, tintColor = tintColor,
        )
    }

    // 其余（双向 / 只看还有未到）：主数字取「还有」侧；无剩余时回落正数侧（双向）
    val positive = anchorPrimaryIsPositive(item, a)
    val days = anchorBigDaysText(item, a, maskNum)
    val isTwoWay = dt == DisplayType.TWO_WAY_COUNTDOWN || dt == DisplayType.TWO_WAY_POSITIVE
    val rightLabel: String
    val rightValue: String
    if (isTwoWay) {
        // 双向卡片右下角：实际目标日期紧跟「已过」同一行，天数单独一行
        // 农历日子写为简洁的「农历X年X月X日」，公历沿用原格式；整体走隐私遮蔽
        val targetDate = if (item.calendarType == "lunar" && item.lunarYear > 0 && item.lunarMonth in 1..12 && item.lunarDay in 1..30) {
            mask("农历${item.lunarYear}年${item.lunarMonth}月${item.lunarDay}日")
        } else {
            mask(countdownDateText(item))
        }
        rightLabel = "已过 ($targetDate)"
        rightValue = a.positiveDays?.let { "${maskNum(it)} 天" } ?: "—"
    } else if (repeated) {
        rightLabel = "重复"
        rightValue = repeatText
    } else {
        rightLabel = "类型"
        rightValue = if (item.calendarType == "lunar") "农历 · 单次" else "公历 · 单次"
    }
    return HeroView(
        tag = if (positive) "正数日" else "倒数日",
        meta = "$metaPrefix $metaYear",
        leadBefore = if (positive) "已 " else "距离 ",
        leadTitle = title,
        leadAfter = if (positive) " 第" else " 还有",
        days = days,
        // 目标日期标签统一，不再标注「已切下次」；值仍取引擎算出的下次日期
        leftLabel = if (isTwoWay && repeated) "下次日期" else "目标日期",
        leftValue = if (repeated && a.nextDate != null) mask(formatDateCN(a.nextDate.toString())) else dateText,
        rightLabel = rightLabel, rightValue = rightValue,
        tone = if (positive) HeroTone.POSITIVE else HeroTone.COUNTDOWN,
        tintColor = tintColor,
    )
}

/** 统一 Hero 卡片：按 HeroView 渲染（首页列表与详情页共用，风格一致） */
@Composable
internal fun HeroCard(view: HeroView, onClick: (() -> Unit)? = null) {
    // 背景跟随该倒数日设置的主题色（结束态用灰，其余用主题色渐变）
    val base = if (view.tone == HeroTone.ENDED) Color(0xFF888780) else view.tintColor
    val gradient = listOf(
        base,
        base.copy(alpha = 0.86f),
        base.copy(red = (base.red + 0.16f).coerceAtMost(1f), green = (base.green + 0.10f).coerceAtMost(1f)),
    )
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(gradient))
            .then(if (onClick != null) Modifier.noRippleClickable { onClick() } else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.22f)).padding(horizontal = 12.dp, vertical = 2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(view.tag, fontSize = 11.5.sp, color = Color.White)
                    }
                }
                Text(view.meta, fontSize = 11.5.sp, color = Color.White.copy(alpha = 0.75f))
            }
            Spacer(Modifier.height(6.dp))
            // 主行固定高度，标题用 AnnotatedString 拼接并限制最多两行（超出省略），
            // 保证标题无论长短/是否换行，卡片高度都恒定。
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                val beforeStyle = SpanStyle(fontSize = if (view.days.isEmpty()) 16.sp else 13.sp, color = Color.White.copy(alpha = 0.9f))
                val titleStyle = SpanStyle(fontSize = if (view.days.isEmpty()) 22.sp else 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                val afterStyle = SpanStyle(fontSize = if (view.days.isEmpty()) 16.sp else 13.sp, color = Color.White.copy(alpha = 0.9f))
                val leadText = buildAnnotatedString {
                    withStyle(beforeStyle) { append(view.leadBefore) }
                    withStyle(titleStyle) { append(view.leadTitle) }
                    withStyle(afterStyle) { append(view.leadAfter) }
                }
                Text(
                    leadText,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 22.sp,
                )
                if (view.days.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(view.days, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = 42.sp, maxLines = 1)
                    Spacer(Modifier.width(5.dp))
                    Text("天", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.92f))
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.25f)))
            Spacer(Modifier.height(6.dp))
            // 底部信息区：最小高度 32dp 但内容多时自适应，避免两行文字被裁切
            Row(Modifier.fillMaxWidth().heightIn(min = 32.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(view.leftLabel, fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text(view.leftValue, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.weight(1f)) {
                    Text(view.rightLabel, fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text(view.rightValue, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
