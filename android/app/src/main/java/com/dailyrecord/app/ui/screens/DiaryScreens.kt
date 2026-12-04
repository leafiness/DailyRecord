package com.dailyrecord.app.ui.screens
import com.dailyrecord.app.ui.noRippleClickable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.navigation.NavController
import com.dailyrecord.app.AppViewModel
import com.dailyrecord.app.data.RecordEntity
import com.dailyrecord.app.data.PeriodEntity
import com.dailyrecord.app.data.TagEntity
import com.dailyrecord.app.ui.*
import com.dailyrecord.app.util.PeriodEngine
import com.dailyrecord.app.util.parseDateLoose
import com.dailyrecord.app.util.todayISO

/** 心情 8 项（带表情） */
private val MOODS = listOf(
    "超开心" to "🤩", "开心" to "😊", "一般" to "😐", "不开心" to "😞",
    "难过" to "😢", "烦躁" to "😤", "焦虑" to "😰", "生气" to "😠",
)

/** 亲密方式（带图标，单选，含避孕药） */
private val METHODS = listOf(
    "体内" to "💗", "体外" to "💧", "避孕套" to "🛡️", "未射" to "⏸️", "自爱" to "🌙", "避孕药" to "💊",
)

/** 月经量选项 */
private val FLOWS = listOf("少", "中", "多")

/** 时间轴混排条目：亲密记录 / 月经周期 共用一套日期排序 */
private data class DiaryTimelineItem(
    val sortDate: String,
    val sortTime: String,
    val isPeriod: Boolean,
    val record: RecordEntity? = null,
    val period: PeriodEntity? = null,
    val cycleDays: Int? = null,
)

/** 逐日经量序列化：Map<日期,量> → "yyyy-MM-dd:少;..."，按日期升序 */
private fun formatDailyFlows(map: Map<String, String>): String =
    map.filter { it.value.isNotBlank() }.toSortedMap().entries.joinToString(";") { "${it.key}:${it.value}" }

/** 逐日经量反序列化："yyyy-MM-dd:少;..." → Map<日期,量> */
private fun parseDailyFlows(raw: String): Map<String, String> =
    raw.split(";").mapNotNull { part ->
        val kv = part.split(":", limit = 2)
        if (kv.size == 2 && kv[0].isNotBlank() && kv[1].isNotBlank()) kv[0] to kv[1] else null
    }.toMap()

/** 月经色（暖玫红，和主题强调色区分，日历上一眼可辨） */
private val PeriodColor = Color(0xFFD76A84)

/** 无涟漪短按 + 长按：日历日期短按选中、长按记月经，统一禁用 Material 方形灰框 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.noRippleCombinedClickable(onClick: () -> Unit, onLongClick: () -> Unit): Modifier = composed {
    this.combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick,
        onLongClick = onLongClick,
    )
}

@Composable
fun DiaryHomeScreen(vm: AppViewModel, nav: NavController, barVisible: Boolean = true) {
    val records by vm.records.collectAsState()
    val periods by vm.periods.collectAsState()
    // 方案 A：视图是顶层（日历视图 / 时间轴），数据用「图层」筛选
    // 用 rememberSaveable：从记录详情/编辑页返回后，视图、月份、选中日期保持原样
    var view by rememberSaveable { mutableStateOf("calendar") }
    // 图层：all=全部 / intimate=亲密 / period=月经，决定日历圆点与时间轴显示哪些数据
    var layer by rememberSaveable { mutableStateOf("all") }
    val showIntimate = layer == "all" || layer == "intimate"
    val showPeriod = layer == "all" || layer == "period"
    var selectedDate by rememberSaveable { mutableStateOf(todayISO()) }
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    var lastSyncedOffset by rememberSaveable { mutableIntStateOf(0) }
    // 切月跟手位移（px）：拖动时 1:1 跟随手指，松手吸附到最近月份
    var monthDragX by remember { mutableFloatStateOf(0f) }
    val monthAnim = remember { Animatable(0f) }
    var calWidth by remember { mutableFloatStateOf(0f) }
    // 视图切换跟手位移（px）：同样 1:1 跟随，松手吸附到日历/时间轴
    var viewDragX by remember { mutableFloatStateOf(0f) }
    val viewAnim = remember { Animatable(0f) }
    var viewWidth by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    // 快速轻扫速度阈值（px/s）：速度超过它时，即使位移很小也直接切页/切月
    val flingVelocityThreshold = 320f * LocalDensity.current.density
    // 箭头/切换按钮与手势共用「滑出 → 换页 → 滑入」动画；startX 为拖动松手时的当前位移，
    // 让快速轻扫从小位移接着滑完，而不是从 0 重新开始。
    fun settleMonthBack(startX: Float) {
        scope.launch {
            monthAnim.snapTo(startX)
            monthAnim.animateTo(0f, tween(220)) { monthDragX = value }
        }
    }
    fun animateMonthSwitch(delta: Int, startX: Float = 0f) {
        scope.launch {
            val w = calWidth
            if (w <= 0f) {
                monthOffset += delta
                monthDragX = 0f
            } else {
                monthAnim.snapTo(startX)
                monthAnim.animateTo(if (delta > 0) -w else w, tween(160)) { monthDragX = value }
                monthOffset += delta
                monthDragX = if (delta > 0) w else -w
                monthAnim.snapTo(monthDragX)
                monthAnim.animateTo(0f, tween(220)) { monthDragX = value }
            }
        }
    }
    fun settleViewBack(startX: Float) {
        scope.launch {
            viewAnim.snapTo(startX)
            viewAnim.animateTo(0f, tween(220)) { viewDragX = value }
        }
    }
    fun animateViewSwitch(target: String, startX: Float = 0f) {
        if (target == view) return
        scope.launch {
            val w = viewWidth
            if (w <= 0f) {
                view = target
                viewDragX = 0f
            } else {
                val dir = if (target == "timeline") -1f else 1f
                viewAnim.snapTo(startX)
                viewAnim.animateTo(dir * w, tween(160)) { viewDragX = value }
                view = target
                viewDragX = -dir * w
                viewAnim.snapTo(-dir * w)
                viewAnim.animateTo(0f, tween(220)) { viewDragX = value }
            }
        }
    }
    // 日历框内正在切月滑动时置 true，阻止外层视图切换手势重复响应
    var calendarDragging by remember { mutableStateOf(false) }
    var showYearMonthPicker by remember { mutableStateOf(false) }
    // 长按日期弹出的月经录入/编辑面板：showPeriodDialog 独立控制开合，
    // periodEdit 只表示被编辑项（null=新建），避免 null 既表示关闭又表示新建导致新建分支打不开。
    var showPeriodDialog by remember { mutableStateOf(false) }
    var periodEdit by remember { mutableStateOf<PeriodEntity?>(null) }
    var periodStart by remember { mutableStateOf(todayISO()) }
    var periodToDelete by remember { mutableStateOf<PeriodEntity?>(null) }
    val prediction = remember(periods) { PeriodEngine.predict(periods, java.time.LocalDate.now()) }
    val predictedDates = remember(prediction) { PeriodEngine.predictedDates(prediction) }

    val baseToday = java.time.LocalDate.now()
    val today = baseToday.plusMonths(monthOffset.toLong())
    val ym = String.format("%d年%d月", today.year, today.monthValue)
    val recordDates = remember(records) { records.map { it.date }.toSet() }
    // 仅在用户真正切换月份时同步选中日期；从详情页返回时不覆盖已保存的选中日期。
    // 当月默认选今天；切到其他月份不自动选中任何一天，等用户点击后再选。
    LaunchedEffect(monthOffset) {
        if (monthOffset != lastSyncedOffset) {
            lastSyncedOffset = monthOffset
            selectedDate = if (monthOffset == 0) todayISO() else ""
        }
    }
    val dayRecords = records.filter { it.date == selectedDate }
    val monthCount = remember(records, today.year, today.monthValue) {
        records.count { it.date.startsWith(String.format("%04d-%02d", today.year, today.monthValue)) }
    }
    val monthPrefix = String.format("%04d-%02d", today.year, today.monthValue)
    val monthPeriodDays = remember(periods, monthPrefix) {
        periods.sumOf { p ->
            val s = parseDateLoose(p.startDate)
            val e = PeriodEngine.effectiveEnd(p, java.time.LocalDate.now())
            if (s == null) 0 else {
                var d: java.time.LocalDate = s
                var n = 0
                while (!d.isAfter(e)) {
                    if (String.format("%04d-%02d", d.year, d.monthValue) == monthPrefix) n++
                    d = d.plusDays(1)
                    if (n > 62) break
                }
                n
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Sp.TabSpace)) {
            ScreenTopBar(title = "记录", subtitle = "只属于你们的小确幸", actions = {
                Text("分析", fontSize = 15.sp, color = LocalTokens.current.Accent,
                    modifier = Modifier.noRippleClickable { nav.navigate("stats") })
            })
            // 方案 A：顶层是视图切换（日历视图 / 时间轴），数据用「图层」筛选
            Column(Modifier.padding(horizontal = Sp.PagePadding)) {
                Spacer(Modifier.height(Sp.PageTop))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip("日历视图", active = view == "calendar") { animateViewSwitch("calendar") }
                    GlassChip("时间轴", active = view == "timeline") { animateViewSwitch("timeline") }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("图层", fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
                    GlassChip("全部", active = layer == "all") { layer = "all" }
                    GlassChip("亲密", active = layer == "intimate") { layer = "intimate" }
                    GlassChip("月经", active = layer == "period") { layer = "period" }
                }
                Spacer(Modifier.height(12.dp))
            }
            // 日历框外左右滑切换视图：拖动时内容 1:1 跟手，松手吸附到日历/时间轴。
            // 日历框内切月时 calendarDragging=true，父级跳过位移与吸附，避免两套手势打架。
            Column(Modifier.padding(horizontal = Sp.PagePadding).pointerInput(Unit) {
                var velocityTracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { velocityTracker = VelocityTracker() },
                    onHorizontalDrag = { change, dragAmount ->
                        if (calendarDragging) return@detectHorizontalDragGestures
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        // 真跟手：不做阻尼、不设上限，完整跟随手指
                        viewDragX = (viewDragX + dragAmount).coerceIn(-viewWidth, viewWidth)
                    },
                    onDragEnd = {
                        val w = viewWidth
                        if (w <= 0f) {
                            viewDragX = 0f
                        } else {
                            val x = viewDragX
                            val vx = velocityTracker.calculateVelocity().x
                            // 快速轻扫优先：速度超过阈值即按方向切页，不看位移是否满屏
                            val target = when {
                                vx <= -flingVelocityThreshold -> "timeline"
                                vx >= flingVelocityThreshold -> "calendar"
                                x <= -w * 0.35f -> "timeline"
                                x >= w * 0.35f -> "calendar"
                                else -> view
                            }
                            if (target == view) settleViewBack(x) else animateViewSwitch(target, x)
                        }
                    },
                    onDragCancel = { settleViewBack(viewDragX) },
                )
            }) {
                // 视图容器：裁剪防溢出，内容整体跟手平移；松手吸附动画见外层手势
                Column(
                    Modifier.fillMaxWidth().clipToBounds()
                        .onGloballyPositioned { viewWidth = it.size.width.toFloat() }
                        .graphicsLayer { translationX = viewDragX }
                ) {
                    Column(Modifier.fillMaxWidth()) {
                if (view == "calendar") {
                    GlassCard {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("‹", fontSize = 26.sp, color = LocalTokens.current.Text, modifier = Modifier.noRippleClickable { animateMonthSwitch(-1) })
                            Text(ym, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.AccentStrong,
                                modifier = Modifier.noRippleClickable { showYearMonthPicker = true })
                            Text("›", fontSize = 26.sp, color = LocalTokens.current.Text, modifier = Modifier.noRippleClickable { animateMonthSwitch(1) })
                        }
                        Spacer(Modifier.height(10.dp))
                        // 左右滑动切月：手势包住星期标题+日期网格，短按/长按日期仍由格子自身处理。
                        // 拖动时整块网格 1:1 跟手，松手按 30% 宽度阈值吸附到上一月/下一月/回弹。
                        Column(Modifier.fillMaxWidth().pointerInput(Unit) {
                            var velocityTracker = VelocityTracker()
                            detectHorizontalDragGestures(
                                onDragStart = { velocityTracker = VelocityTracker(); calendarDragging = true; monthDragX = 0f },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    // 真跟手：不做阻尼、不设上限，完整跟随手指
                                    monthDragX = (monthDragX + dragAmount).coerceIn(-calWidth, calWidth)
                                },
                                onDragEnd = {
                                    calendarDragging = false
                                    val w = calWidth
                                    val x = monthDragX
                                    if (w <= 0f) {
                                        monthDragX = 0f
                                    } else {
                                        val vx = velocityTracker.calculateVelocity().x
                                        // 快速轻扫优先：速度超过阈值即按方向切月，不看位移是否满屏
                                        val delta = when {
                                            vx <= -flingVelocityThreshold -> 1  // 左滑：下一月
                                            vx >= flingVelocityThreshold -> -1 // 右滑：上一月
                                            x <= -w * 0.3f -> 1
                                            x >= w * 0.3f -> -1
                                            else -> 0
                                        }
                                        if (delta == 0) settleMonthBack(x) else animateMonthSwitch(delta, x)
                                    }
                                },
                                onDragCancel = {
                                    calendarDragging = false
                                    settleMonthBack(monthDragX)
                                },
                            )
                        }) {
                        // 固定 7 列网格：每格等宽，补齐空位，保证最后一行按星期列左对齐（不再居中散开）
                        Row(Modifier.fillMaxWidth()) {
                            listOf("一", "二", "三", "四", "五", "六", "日").forEach { w ->
                                Text(w, fontSize = 11.sp, color = LocalTokens.current.TextSecondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f))
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        // 切月跟手：裁剪容器锁死边界，整块网格 1:1 平移，松手吸附动画在外层手势里完成。
                        // 只渲染当前月份，避免新旧两月同时存在导致网格叠影/溢出。
                        Column(
                            Modifier.fillMaxWidth().clipToBounds()
                                .onGloballyPositioned { calWidth = it.size.width.toFloat() }
                                .graphicsLayer { translationX = monthDragX }
                        ) {
                            val offset = monthOffset
                            val gridMonth = baseToday.plusMonths(offset.toLong())
                            val gridFirstDow = (java.time.LocalDate.of(gridMonth.year, gridMonth.monthValue, 1).dayOfWeek.value - 1) % 7
                            val gridDays = gridMonth.lengthOfMonth()
                            val cells = mutableListOf<Int?>().apply { repeat(gridFirstDow) { add(null) }; for (d in 1..gridDays) add(d) }
                            // 必须用 Column 包裹每周的 Row，保证日期按星期列竖向排列；
                            // 若直接平铺多个 Row 会全部叠放在同一位置。
                            Column {
                                cells.chunked(7).forEach { week ->
                                Row(Modifier.fillMaxWidth()) {
                                    repeat(7) { col ->
                                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                            val day = week.getOrNull(col)
                                            if (day != null) {
                                                val iso = String.format("%04d-%02d-%02d", gridMonth.year, gridMonth.monthValue, day)
                                                val has = showIntimate && iso in recordDates
                                                val sel = iso == selectedDate
                                                val isToday = iso == java.time.LocalDate.now().toString()
                                                val dayDate = java.time.LocalDate.of(gridMonth.year, gridMonth.monthValue, day)
                                                // 图层筛选：亲密图层隐藏经期标记，月经图层隐藏亲密标记，全部都显示
                                                val inPeriod = showPeriod && PeriodEngine.isPeriodDay(periods, dayDate)
                                                val isPredicted = showPeriod && iso in predictedDates && !inPeriod
                                                Column(
                                                    Modifier.size(38.dp).noRippleCombinedClickable(
                                                        onClick = { selectedDate = iso },
                                                        onLongClick = {
                                                            // 命中已有经期则编辑，否则以该日为开始日新建
                                                            val hit = periods.firstOrNull { p ->
                                                                val s = parseDateLoose(p.startDate) ?: return@firstOrNull false
                                                                val e = PeriodEngine.effectiveEnd(p, java.time.LocalDate.now())
                                                                !dayDate.isBefore(s) && !dayDate.isAfter(e)
                                                            }
                                                            periodEdit = hit
                                                            periodStart = iso
                                                            showPeriodDialog = true
                                                        },
                                                    ),
                                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                                                ) {
                                                    Box(
                                                        Modifier.size(32.dp)
                                                            .background(
                                                                when {
                                                                    sel -> LocalTokens.current.Accent
                                                                    inPeriod -> PeriodColor.copy(alpha = 0.28f)
                                                                    else -> Color.Transparent
                                                                },
                                                                RoundedCornerShape(50),
                                                            )
                                                            .then(
                                                                when {
                                                                    !sel && inPeriod -> Modifier.border(1.dp, PeriodColor, RoundedCornerShape(50))
                                                                    !sel && isPredicted -> Modifier.border(1.dp, PeriodColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                                                                    !sel && isToday -> Modifier.border(1.5.dp, LocalTokens.current.Accent, RoundedCornerShape(50))
                                                                    else -> Modifier
                                                                },
                                                            ),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text(day.toString(), fontSize = 14.sp,
                                                            fontWeight = if (sel || isToday || inPeriod) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (sel) Color.White else if (inPeriod) PeriodColor
                                                                   else if (isToday) LocalTokens.current.Accent else LocalTokens.current.Text)
                                                    }
                                                    if (has || inPeriod) {
                                                        Spacer(Modifier.height(1.dp))
                                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                            if (inPeriod) Box(Modifier.size(4.dp).background(PeriodColor, RoundedCornerShape(50)))
                                                            if (has) Box(Modifier.size(4.dp).background(LocalTokens.current.Accent, RoundedCornerShape(50)))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        }
                        } // 结束左右滑动切月手势容器
                    }
                    Spacer(Modifier.height(12.dp))
                    GlassCard {
                        val parts = mutableListOf<String>()
                        if (showIntimate) parts.add("亲密 ${vm.maskNumber(monthCount)} 次")
                        if (showPeriod) parts.add("经期 ${vm.maskNumber(monthPeriodDays)} 天")
                        Text("本月 " + parts.joinToString(" · "), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
                        Text("每一份温柔都值得被好好收藏", fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
                    }
                    Spacer(Modifier.height(12.dp))
                    if (selectedDate.isBlank()) {
                        SectionTitle("这天的记录", "点日历上的日期查看")
                        EmptyState("还没有选中日期", "点日历上的某一天查看当天记录。")
                    } else {
                        val selDate = parseDateLoose(selectedDate)
                        val dayInPeriod = showPeriod && selDate != null && PeriodEngine.isPeriodDay(periods, selDate)
                        val shownDayRecords = if (showIntimate) dayRecords else emptyList()
                        val dayTotal = shownDayRecords.size + if (dayInPeriod) 1 else 0
                        SectionTitle("${selectedDate} · 已记录 ${vm.maskNumber(dayTotal)} 次", "点记录查看")
                        if (dayInPeriod) {
                            val hitPeriod = periods.firstOrNull { p ->
                                val s = parseDateLoose(p.startDate) ?: return@firstOrNull false
                                val e = PeriodEngine.effectiveEnd(p, java.time.LocalDate.now())
                                selDate != null && !selDate.isBefore(s) && !selDate.isAfter(e)
                            }
                            val dayNo = if (hitPeriod != null && selDate != null) {
                                val s = parseDateLoose(hitPeriod.startDate)
                                if (s != null) java.time.temporal.ChronoUnit.DAYS.between(s, selDate).toInt() + 1 else null
                            } else null
                            val flow = if (hitPeriod != null && selDate != null) formatDailyFlows(parseDailyFlows(hitPeriod.dailyFlows).filterKeys { it == selDate.toString() }) else ""
                            GlassCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(8.dp).background(PeriodColor, RoundedCornerShape(50)))
                                    Spacer(Modifier.width(8.dp))
                                    Text("月经 · 经期" + (if (dayNo != null) "第 $dayNo 天" else ""), fontSize = 14.sp, color = LocalTokens.current.Text)
                                }
                                if (flow.isNotBlank()) Text(flow, fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
                            }
                            Spacer(Modifier.height(Sp.ListGap))
                        }
                        if (shownDayRecords.isEmpty() && !dayInPeriod) EmptyState("这天还没有记录", "点右下角 + 记一次温柔时光或记月经。")
                        shownDayRecords.forEach { r ->
                            RecordRow(r, vm, nav)
                            Spacer(Modifier.height(Sp.ListGap))
                        }
                    }
                } else {
                    // 方案 A 时间轴：亲密记录与月经周期按图层混排、按日期倒序
                    val sortedPeriods = periods.sortedByDescending { it.startDate }
                    val items = remember(records, periods, layer) {
                        val list = mutableListOf<DiaryTimelineItem>()
                        if (showIntimate) {
                            records.forEach { r -> list.add(DiaryTimelineItem(r.date, r.time, false, record = r)) }
                        }
                        if (showPeriod) {
                            sortedPeriods.forEachIndexed { i, p ->
                                val cycleDays = if (i + 1 < sortedPeriods.size) {
                                    val cur = parseDateLoose(p.startDate)
                                    val prev = parseDateLoose(sortedPeriods[i + 1].startDate)
                                    if (cur != null && prev != null)
                                        java.time.temporal.ChronoUnit.DAYS.between(prev, cur).toInt()
                                    else null
                                } else null
                                list.add(DiaryTimelineItem(p.startDate, "00:00", true, period = p, cycleDays = cycleDays))
                            }
                        }
                        list.sortedWith(compareByDescending<DiaryTimelineItem> { it.sortDate }.thenByDescending { it.sortTime })
                    }
                    val monthCounts = remember(items) { items.groupingBy { it.sortDate.take(7) }.eachCount() }
                    if (items.isEmpty()) {
                        EmptyState("还没有记录", "点右下角 + 记一次温柔时光或记月经。")
                    } else {
                        var lastMonth = ""
                        items.forEach { item ->
                            val month = item.sortDate.take(7)
                            if (month != lastMonth) {
                                lastMonth = month
                                val c = monthCounts[month] ?: 0
                                Spacer(Modifier.height(4.dp))
                                SectionTitle(formatMonthCN(month), "本月 ${vm.maskNumber(c)} 条")
                            }
                            if (item.isPeriod && item.period != null) {
                                PeriodRow(item.period, vm, item.cycleDays, onClick = { periodEdit = item.period; showPeriodDialog = true })
                            } else if (item.record != null) {
                                TimelineRow(item.record, vm, nav)
                            }
                            Spacer(Modifier.height(Sp.ListGap))
                        }
                    }
                }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        // 悬浮新建按钮（唯一的添加记录入口）：随导航栏上滑/下滑同步隐藏与显示
        Box(Modifier.fillMaxSize().padding(bottom = Sp.TabSpace, end = 18.dp), contentAlignment = Alignment.BottomEnd) {
            AnimatedVisibility(
                visible = barVisible,
                enter = slideInVertically(initialOffsetY = { it }, animationSpec = androidx.compose.animation.core.tween(300)) + fadeIn(animationSpec = androidx.compose.animation.core.tween(300)),
                exit = slideOutVertically(targetOffsetY = { it }, animationSpec = androidx.compose.animation.core.tween(300)) + fadeOut(animationSpec = androidx.compose.animation.core.tween(300)),
            ) {
                Box(Modifier.size(46.dp).background(LocalTokens.current.Accent, RoundedCornerShape(50)).noRippleClickable {
                    // 方案 A：月经图层下 ＋ 直接新建月经，其余（全部/亲密）新建亲密记录
                    if (layer == "period") {
                        periodEdit = null
                        periodStart = todayISO()
                        showPeriodDialog = true
                    } else {
                        nav.navigate("record_new")
                    }
                }, contentAlignment = Alignment.Center) {
                    Text("＋", fontSize = 24.sp, color = Color.White)
                }
            }
        }
        if (showYearMonthPicker) {
            YearMonthPickerDialog(
                year = today.year, month = today.monthValue,
                onDismiss = { showYearMonthPicker = false },
                onConfirm = { y, m ->
                    monthOffset = (y - baseToday.year) * 12 + (m - baseToday.monthValue)
                    // 选到当月默认选今天，其他月份不自动选中
                    selectedDate = if (monthOffset == 0) todayISO() else ""
                    showYearMonthPicker = false
                },
            )
        }
        if (showPeriodDialog) {
            PeriodDialog(
                editing = periodEdit,
                initialStart = periodStart,
                vm = vm,
                onDismiss = { showPeriodDialog = false; periodEdit = null },
                onRequestDelete = { periodToDelete = it },
            )
        }
        if (periodToDelete != null) {
            val deleting = periodToDelete
            GlassDialog("删除月经记录", onDismiss = { periodToDelete = null }) {
                Text("确定删除 ${deleting?.startDate} 开始的这条月经记录吗？删除后无法恢复。",
                    fontSize = 13.sp, color = LocalTokens.current.Text, lineHeight = 19.sp)
                DialogActions(
                    onCancel = { periodToDelete = null },
                    confirmText = "删除",
                    onConfirm = { if (deleting != null) vm.deletePeriod(deleting); periodToDelete = null; periodEdit = null; showPeriodDialog = false },
                    confirmFirst = true,
                )
            }
        }
    }
}

/**
 * 月经录入/编辑弹窗：长按日历日期触发。
 * 开始日必填；结束日留空 = 进行中；量单选；备注复用 Crypto 加密；编辑时可删除。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeriodDialog(
    editing: PeriodEntity?,
    initialStart: String,
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onRequestDelete: (PeriodEntity) -> Unit,
) {
    var startDate by remember(editing?.id) { mutableStateOf(editing?.startDate ?: initialStart) }
    // 新建时结束日默认 = 长按日期（initialStart）；历史补录只记长按那一天，而不是默认今天
    var endDate by remember(editing?.id) {
        mutableStateOf(editing?.endDate?.takeIf { it.isNotBlank() } ?: initialStart)
    }
    var ongoing by remember(editing?.id) { mutableStateOf(editing?.endDate.isNullOrBlank() == true) }
    var flow by remember(editing?.id) { mutableStateOf(editing?.flow ?: "中") }
    var note by remember(editing?.id) { mutableStateOf(if (editing != null) vm.decryptPeriodNote(editing.note) else "") }
    // 逐日经量：日期→量；编辑时从已有记录反序列化
    var daily by remember(editing?.id) { mutableStateOf(parseDailyFlows(editing?.dailyFlows ?: "")) }
    val t = LocalTokens.current

    // 可逐日记量的日期区间：开始日 ~ 结束日。进行中最多 7 天（与日历标记一致），封顶今天。
    val dailyDates = remember(startDate, endDate, ongoing) {
        val s = parseDateLoose(startDate)
        if (s == null) emptyList()
        else {
            val today = java.time.LocalDate.now()
            val rawEnd = if (ongoing || endDate.isBlank()) {
                // 进行中：最多开始日 + 6 天（7 天），且不超过今天
                minOf(s.plusDays(6L), if (today.isBefore(s)) s else today)
            } else (parseDateLoose(endDate) ?: s)
            val e = if (rawEnd.isBefore(s)) s else rawEnd
            val n = minOf(java.time.temporal.ChronoUnit.DAYS.between(s, e).toInt() + 1, 31)
            (0 until n).map { s.plusDays(it.toLong()).toString() }
        }
    }

    fun trySave() {
        if (startDate.isBlank()) { vm.showToast("请选择开始日期"); return }
        // 取消勾选"进行中"但没填结束日时兜底为开始日（长按日期），历史补录只记那一天
        if (!ongoing && endDate.isBlank()) endDate = startDate
        val end = if (ongoing) "" else endDate
        if (end.isNotBlank() && end < startDate) { vm.showToast("结束日期不能早于开始日期"); return }
        vm.savePeriod(editing?.id, startDate, end, flow, note, formatDailyFlows(daily))
        onDismiss()
    }

    GlassDialog(title = if (editing == null) "记月经" else "编辑月经记录", onDismiss = onDismiss) {
        DateField("开始日期", startDate, { startDate = it })
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassChip("进行中（未结束）", active = ongoing) {
                ongoing = !ongoing
                // 取消进行中时补一个合法的默认结束日；重新勾选进行中才清空
                if (ongoing) endDate = ""
                else if (endDate.isBlank() || endDate < startDate) endDate = startDate
            }
        }
        if (!ongoing) {
            Spacer(Modifier.height(10.dp))
            DateField("结束日期", endDate, { endDate = it })
        }
        Spacer(Modifier.height(12.dp))
        FieldLabel("量")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FLOWS.forEach { GlassChip(it, active = flow == it) { flow = it } }
        }
        Spacer(Modifier.height(12.dp))
        // 逐日经量：区间内每一天单独选 少/中/多，再点一次取消；滚动交由弹窗外层统一处理
        FieldLabel("逐日经量（可选）")
        Text("未选则沿用上面的整段量", fontSize = 11.sp, color = t.TextSecondary, modifier = Modifier.padding(bottom = 6.dp, start = 2.dp))
        Column(Modifier.fillMaxWidth()) {
            dailyDates.forEach { date ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(date.substring(5), fontSize = 12.sp, color = t.TextSecondary, modifier = Modifier.width(42.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FLOWS.forEach { f ->
                            val chosen = daily[date] == f
                            GlassChip(f, active = chosen, onClick = {
                                daily = if (chosen) daily - date else daily + (date to f)
                            })
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        FieldLabel("备注")
        GlassTextField(note, { note = it }, "选填，如症状、心情…", singleLine = false, minLines = 3)
        Spacer(Modifier.height(8.dp))
        Text("预测仅为估算，不作为避孕依据", fontSize = 10.5.sp, color = t.TextSecondary)
        DialogActions(onCancel = onDismiss, confirmText = "保存", onConfirm = { trySave() })
        if (editing != null) {
            Spacer(Modifier.height(8.dp))
            Text("删除这条记录", fontSize = 12.sp, color = t.Danger,
                modifier = Modifier.noRippleClickable { onRequestDelete(editing) })
        }
    }
}

/** 时间轴里的月经卡片：时长优先——左侧突出经期天数，卡片显示日期范围 + 周期天数 + 量 */
@Composable
private fun PeriodRow(p: PeriodEntity, vm: AppViewModel, cycleDays: Int?, onClick: () -> Unit) {
    val t = LocalTokens.current
    val today = java.time.LocalDate.now()
    val start = parseDateLoose(p.startDate)
    // 经期天数：已结束用结束日，进行中沿用 PeriodEngine 的有效结束日规则（最多 7 天且不晚于今天）
    val end = PeriodEngine.effectiveEnd(p, today)
    val periodDays = if (start != null) java.time.temporal.ChronoUnit.DAYS.between(start, end).toInt() + 1 else 0
    val running = p.endDate.isBlank()
    val endText = if (running) "进行中" else p.endDate
    // 月日显示，避免完整 ISO 日期占宽
    val startMD = p.startDate.let { if (it.length >= 10) "${it.substring(5, 7)}月${it.substring(8, 10)}日" else it }

    Row(Modifier.fillMaxWidth().noRippleClickable { onClick() }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(42.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(vm.maskNumber(periodDays), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = PeriodColor)
            Text("经期天", fontSize = 10.sp, color = t.TextSecondary)
        }
        Box(Modifier.width(2.dp).height(64.dp).background(PeriodColor.copy(alpha = 0.5f)))
        Spacer(Modifier.width(12.dp))
        GlassCard(modifier = Modifier.weight(1f), onClick = onClick) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    if (running) "$startMD 开始 · 进行中" else "$startMD → $endText",
                    fontSize = 14.sp, fontWeight = FontWeight.Medium, color = t.Text,
                )
                Spacer(Modifier.height(3.dp))
                val cycleText = if (cycleDays == null) "" else " · 周期 ${vm.maskNumber(cycleDays)} 天"
                Text("量 ${p.flow}$cycleText", fontSize = 12.sp, color = t.TextSecondary)
                val plain = vm.decryptPeriodNote(p.note)
                if (plain.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(vm.mask(plain), fontSize = 11.5.sp, color = t.TextSecondary, maxLines = 1)
                }
            }
        }
    }
}

/** 年月选择弹窗：年份 +/- 调整或点年份进二级宫格，月份 12 宫格点选 */
@Composable
private fun YearMonthPickerDialog(year: Int, month: Int, onDismiss: () -> Unit, onConfirm: (Int, Int) -> Unit) {
    var pickYear by remember { mutableIntStateOf(year) }
    var pickMonth by remember { mutableIntStateOf(month) }
    var showYearGrid by remember { mutableStateOf(false) }
    var yearPageStart by remember { mutableIntStateOf((year / 12) * 12) }
    val t = LocalTokens.current
    val now = java.time.LocalDate.now()
    GlassDialog(title = if (showYearGrid) "选择年份" else "选择年份和月份", onDismiss = onDismiss) {
        if (showYearGrid) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("‹", fontSize = 28.sp, color = t.Accent,
                    modifier = Modifier.noRippleClickable { yearPageStart = (yearPageStart - 12).coerceAtLeast(1900) }.padding(horizontal = 12.dp))
                Text("${yearPageStart} - ${yearPageStart + 11}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = t.Text)
                Text("›", fontSize = 28.sp, color = t.Accent,
                    modifier = Modifier.noRippleClickable { yearPageStart = (yearPageStart + 12).coerceAtMost(2088) }.padding(horizontal = 12.dp))
            }
            Spacer(Modifier.height(Sp.BlockGap))
            for (row in 0..2) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (col in 0..3) {
                        val y = yearPageStart + row * 4 + col
                        val active = y == pickYear
                        val isThisYear = y == now.year
                        Box(
                            Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (active) t.Accent else t.Glass.copy(alpha = 0.4f))
                                .then(if (!active && isThisYear) Modifier.border(1.5.dp, t.Accent, RoundedCornerShape(12.dp)) else Modifier)
                                .noRippleClickable { pickYear = y; showYearGrid = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${y}年", fontSize = 14.sp, fontWeight = if (active || isThisYear) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color.White else if (isThisYear) t.Accent else t.Text)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        } else {
        // 年份调节
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("‹", fontSize = 28.sp, color = t.Accent, modifier = Modifier.noRippleClickable { if (pickYear > 1900) pickYear-- }.padding(horizontal = 12.dp))
            Text("${pickYear} 年", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = t.Text,
                modifier = Modifier.noRippleClickable { yearPageStart = (pickYear / 12) * 12; showYearGrid = true })
            Text("›", fontSize = 28.sp, color = t.Accent, modifier = Modifier.noRippleClickable { if (pickYear < 2100) pickYear++ }.padding(horizontal = 12.dp))
        }
        Spacer(Modifier.height(Sp.BlockGap))
        // 月份 12 宫格（3 行 × 4 列）
        for (row in 0..2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (col in 0..3) {
                    val m = row * 4 + col + 1
                    val active = m == pickMonth
                    val isThisMonth = pickYear == now.year && m == now.monthValue
                    Box(
                        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (active) t.Accent else t.Glass.copy(alpha = 0.4f))
                            .then(if (!active && isThisMonth) Modifier.border(1.5.dp, t.Accent, RoundedCornerShape(12.dp)) else Modifier)
                            .noRippleClickable { pickMonth = m },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${m}月", fontSize = 14.sp, fontWeight = if (active || isThisMonth) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) Color.White else if (isThisMonth) t.Accent else t.Text)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        }
        DialogActions(onCancel = onDismiss, onConfirm = { onConfirm(pickYear, pickMonth) })
    }
}

/** 记录卡片：日历页与时间轴共用同一套样式，保证两处完全一致 */
@Composable private fun RecordCard(r: RecordEntity, vm: AppViewModel, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(moodEmoji(r.mood), fontSize = 26.sp)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(vm.mask(r.title), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
                Spacer(Modifier.height(3.dp))
                Text("${r.time} · ${r.durationMin} 分钟 · ${methodEmoji(r.method)} ${vm.mask(r.method.ifBlank { "未记录方式" })}", fontSize = 12.5.sp, color = LocalTokens.current.TextSecondary)
            }
        }
    }
}

@Composable private fun RecordRow(r: RecordEntity, vm: AppViewModel, nav: NavController) {
    RecordCard(r, vm, onClick = { nav.navigate("record_detail/${r.id}") })
}

@Composable private fun TimelineRow(r: RecordEntity, vm: AppViewModel, nav: NavController) {
    Row(Modifier.fillMaxWidth().noRippleClickable { nav.navigate("record_detail/${r.id}") }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(r.date.takeLast(2), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = LocalTokens.current.Accent)
            Text(r.time, fontSize = 10.sp, color = LocalTokens.current.TextSecondary)
        }
        Box(Modifier.width(2.dp).height(64.dp).background(LocalTokens.current.Divider))
        Spacer(Modifier.width(12.dp))
        RecordCard(r, vm, onClick = { nav.navigate("record_detail/${r.id}") }, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordFormScreen(vm: AppViewModel, nav: NavController, id: String?) {
    val all by vm.records.collectAsState()
    val allTags by vm.tags.collectAsState()
    val existing = remember(id, all) { all.find { it.id == id } }
    var date by remember { mutableStateOf(existing?.date ?: todayISO()) }
    var time by remember { mutableStateOf(existing?.time ?: String.format("%02d:%02d", java.time.LocalTime.now().hour, java.time.LocalTime.now().minute)) }
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var duration by remember { mutableIntStateOf(existing?.durationMin ?: 30) }
    var mood by remember { mutableStateOf(existing?.mood ?: "开心") }
    var method by remember { mutableStateOf(existing?.method?.split(",")?.firstOrNull { it.isNotBlank() }?.trim() ?: "") }
    var selectedTags by remember { mutableStateOf(existing?.tags?.split(",")?.filter { it.isNotBlank() }?.toSet() ?: emptySet()) }
    // 标签的增删改统一在管理弹窗处理；亲密方式默认折叠，选中后再收起显示当前值
    var showTagManage by remember { mutableStateOf(false) }
    var showMethodPicker by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf(vm.decryptNote(existing?.note ?: "")) }
    // 保存按钮顶边（两个保存入口都上报），校验失败时 toast 严格显示在按钮上方
    var saveAnchorTop by remember { mutableStateOf<Float?>(null) }

    // 亲密方式为必选：新增与编辑均需选择
    fun trySave() {
        if (method.isBlank()) {
            val top = saveAnchorTop
            if (top != null) vm.showToastAbove("请选择亲密方式", top) else vm.showToast("请选择亲密方式")
            return
        }
        vm.saveRecord(id, date, time, title, duration, mood, method, selectedTags.joinToString(","), note)
        nav.popBackStack()
    }

    SubPage(
        title = if (id == null) "记录一次" else "编辑记录",
        onBack = { nav.popBackStack() },
        actions = {
            Text("保存", fontSize = 16.sp, color = LocalTokens.current.Accent, modifier = Modifier.noRippleClickable { trySave() }.onGloballyPositioned { saveAnchorTop = it.positionInRoot().y })
        },
        onOutsideClick = null,
    ) {
            // 日期 + 时间：同一行并排点选
            FieldLabel("日期与时间")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1.25f)) {
                    DateField("日期", date, { date = it }, showLabel = false, displayText = shortDate(date))
                }
                Box(Modifier.weight(0.75f)) {
                    TimeField("时间", time, { time = it }, showLabel = false)
                }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            FieldLabel("标题")
            GlassTextField(title, { title = it }, "给这次记录起个名字")
            Spacer(Modifier.height(Sp.BlockGap))
            FieldLabel("亲密时长（分钟）")
            GlassCard { DurationField(duration) { duration = it } }
            Spacer(Modifier.height(Sp.BlockGap))
            FieldLabel("此刻心情")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MOODS.forEach { (name, emoji) -> GlassChip("$emoji $name", active = mood == name) { mood = name } }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            FieldLabel("亲密方式（单选）")
            if (showMethodPicker) {
                // 点入口后才展开选项；选中即收起，下面显示当前选择
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    METHODS.forEach { (name, icon) ->
                        GlassChip("$icon $name", active = method == name) {
                            method = name
                            showMethodPicker = false
                        }
                    }
                }
            } else if (method.isNotBlank()) {
                // 编辑已有记录时先展示已选方式，点「更换」才展开选项
                val methodIcon = METHODS.find { it.first == method }?.second ?: "•"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassChip("$methodIcon $method", active = true) { showMethodPicker = true }
                    Spacer(Modifier.width(8.dp))
                    GlassChip("更换") { showMethodPicker = true }
                }
            } else {
                SecondaryButton("＋ 选择亲密方式", height = 44.dp) { showMethodPicker = true }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            // 标签标题：样式排布与倒数日分类管理按钮一致——无下边距纯文字 + 紧凑管理按钮，
            // 让 CenterVertically 真正对齐文字与按钮的视觉中心；与 chips 的间距由独立 Spacer 提供。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "标签",
                    fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                    color = LocalTokens.current.TextSecondary,
                    modifier = Modifier.padding(start = 2.dp),
                )
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(LocalTokens.current.Glass.copy(alpha = if (LocalDark.current) 0.12f else 0.7f))
                        .noRippleClickable { showTagManage = true }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Settings, contentDescription = "管理标签", tint = LocalTokens.current.Accent, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("管理", fontSize = 10.5.sp, color = LocalTokens.current.Accent)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            // 标签 chips：只保留选择，增删改走管理弹窗；历史标签名同样保持可选
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (allTags.map { it.name } + selectedTags).distinct().forEach { tagName ->
                    GlassChip(tagName, active = tagName in selectedTags) {
                        selectedTags = if (tagName in selectedTags) selectedTags - tagName else selectedTags + tagName
                    }
                }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            FieldLabel("想说的话")
            GlassTextField(note, { note = it }, "记录此刻的心情…", singleLine = false, minLines = 4)
            Spacer(Modifier.height(18.dp))
            PrimaryButton("保存记录", modifier = Modifier.onGloballyPositioned { saveAnchorTop = it.positionInRoot().y }) { trySave() }
    }
    if (showTagManage) {
        TagManageDialog(
            tags = allTags,
            vm = vm,
            selectedTags = selectedTags,
            onTagsChanged = { selectedTags = it },
            onDismiss = { showTagManage = false },
        )
    }
}

/** 新建标签弹窗：只保留名称 + 颜色（标签没有图标字段） */
@Composable
private fun TagDialog(onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf("#4F6BED") }
    GlassDialog(title = "新建标签", onDismiss = onDismiss) {
        FieldLabel("标签名称")
        GlassTextField(name, { name = it }, "例如：纪念日")
        Spacer(Modifier.height(12.dp))
        FieldLabel("标签颜色")
        ColorGrid(color) { color = it }
        Spacer(Modifier.height(12.dp))
        DialogActions(onCancel = onDismiss, onConfirm = { if (name.isNotBlank()) onSave(name, color) })
    }
}

/**
 * 标签集中管理弹窗（表单标题右侧齿轮入口），与倒数日分类管理保持同一三态结构：
 * - 列表：颜色方块 + 名称，点行进编辑，右侧删除按钮进确认；
 * - 新建：复用 [TagDialog]；
 * - 编辑：复用 [TagEditPanel]。
 * 改名/删除后同步表单当前选中项，避免选中已不存在的标签名。
 */
@Composable
private fun TagManageDialog(
    tags: List<TagEntity>,
    vm: AppViewModel,
    selectedTags: Set<String>,
    onTagsChanged: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    // null = 列表视图；否则为正在编辑的标签 id
    var editingId by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var tagToDelete by remember { mutableStateOf<TagEntity?>(null) }
    val t = LocalTokens.current
    val editing = tags.firstOrNull { it.id == editingId }
    val deleting = tagToDelete

    val title = when {
        deleting != null -> "删除标签"
        editing != null -> "编辑标签"
        else -> "管理标签"
    }
    GlassDialog(
        title = title,
        // 逐级返回：删除确认 → 编辑 → 关闭整个管理弹窗
        onDismiss = {
            when {
                tagToDelete != null -> tagToDelete = null
                editingId != null -> editingId = null
                else -> onDismiss()
            }
        },
    ) {
        when {
            deleting != null -> {
                Text(
                    "删除「${deleting.name}」后，带这个标签的记录会保留，只移除标签。",
                    fontSize = 13.sp, color = t.Text, lineHeight = 19.sp,
                )
                Spacer(Modifier.height(14.dp))
                DialogActions(
                    onCancel = { tagToDelete = null },
                    cancelText = "取消",
                    confirmText = "删除",
                    onConfirm = {
                        vm.removeTagAndCleanRecords(deleting)
                        if (deleting.name in selectedTags) onTagsChanged(selectedTags - deleting.name)
                        tagToDelete = null
                    },
                    confirmFirst = true,
                )
            }
            editing != null -> {
                TagEditPanel(
                    tag = editing,
                    onCancel = { editingId = null },
                    onSave = { name, color ->
                        // 查重失败时 VM 回调 false：保留编辑态不关弹窗，也不改表单选中项
                        vm.updateTag(editing, name, color) { ok ->
                            if (ok) {
                                // 改名后若表单正选中该项，同步为新名称
                                val newName = name.trim()
                                if (editing.name in selectedTags) onTagsChanged((selectedTags - editing.name) + newName)
                                editingId = null
                            }
                        }
                    },
                )
            }
            else -> {
                val scrollState = rememberScrollState()
                Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(scrollState)) {
                    if (tags.isEmpty()) {
                        Text("暂无标签，点下方按钮新建", fontSize = 13.sp, color = t.TextSecondary)
                    }
                    // 与分类管理一致：改用 ReorderableColumn 支持长按拖动排序（无滑动）。
                    // 间距完全交给 itemHeight，row lambda 内只渲染卡片本身，不再叠 Spacer。
                    ReorderableColumn(
                        items = tags,
                        itemKey = { it.id },
                        // 卡片高 54dp（34dp 图标 + 上下各 10dp padding）+ 8dp 行间距 = 62dp 格高。
                        itemHeight = 62.dp,
                        scrollState = scrollState,
                        onReorder = { from, to ->
                            val reordered = tags.toMutableList().also { it.add(to, it.removeAt(from)) }
                            vm.reorderTags(reordered.map { it.id })
                        },
                    ) { tag, _ ->
                        val tagColor = parseTone(tag.color)
                        Row(
                            Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(12.dp))
                                .background(t.Glass.copy(alpha = if (LocalDark.current) 0.08f else 0.6f))
                                .noRippleClickable { editingId = tag.id }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tagColor.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(tagColor))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                // 显式行高：避免 Text 继承 Typography.bodyLarge 的 24sp 行高
                                // 把两行文字撑破 54dp 卡片高度，进而压盖相邻标签行。
                                Text(tag.name, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = t.Text, maxLines = 1)
                                Text(tag.color, fontSize = 10.5.sp, lineHeight = 14.sp, color = t.TextSecondary)
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier.size(28.dp).clip(RoundedCornerShape(9.dp))
                                    .background(t.Danger.copy(alpha = 0.14f))
                                    .noRippleClickable { tagToDelete = tag },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Delete, contentDescription = "删除标签", tint = t.Danger, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("长按标签可拖动排序", fontSize = 11.sp, color = t.TextSecondary)
                Spacer(Modifier.height(8.dp))
                SecondaryButton("＋ 新建标签", height = 44.dp) { showCreate = true }
            }
        }
    }

    // 新建标签复用现有弹窗；创建后停留在本列表，可继续管理
    if (showCreate) {
        TagDialog(onDismiss = { showCreate = false }) { name, color ->
            // 查重失败时 VM 回调 false：保持弹窗打开，用户可改名重试
            vm.addTag(name, color) { ok ->
                if (ok) showCreate = false
            }
        }
    }
}

/** 标签编辑面板：remember 以 id 为 key，切换编辑对象时临时名称/颜色整体重置 */
@Composable
private fun TagEditPanel(
    tag: TagEntity,
    onCancel: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var name by remember(tag.id) { mutableStateOf(tag.name) }
    var color by remember(tag.id) { mutableStateOf(tag.color) }

    FieldLabel("标签名称")
    GlassTextField(name, { name = it }, "例如：纪念日")
    Spacer(Modifier.height(12.dp))
    FieldLabel("标签颜色")
    ColorGrid(color) { color = it }
    DialogActions(
        onCancel = onCancel,
        confirmText = "保存",
        onConfirm = { if (name.isNotBlank()) onSave(name, color) },
    )
}

@Composable
fun RecordDetailScreen(vm: AppViewModel, nav: NavController, id: String?) {
    val all by vm.records.collectAsState()
    val item = remember(id, all) { all.find { it.id == id } }
    if (item == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("未找到", color = LocalTokens.current.Text) }; return }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    SubPage(title = "记录详情", onBack = { nav.popBackStack() }) {
            GlassCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(moodEmoji(item.mood), fontSize = 44.sp)
                    Text(vm.mask(item.title), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
                    Text(formatCN(item.date) + " " + item.time, fontSize = 12.5.sp, color = LocalTokens.current.TextSecondary)
                }
            }
            Spacer(Modifier.height(12.dp))
            GlassCard {
                Row {
                    Box(Modifier.weight(1f)) { InfoCell("亲密时长", "${vm.maskNumber(item.durationMin)} 分钟") }
                    Box(Modifier.weight(1f)) { InfoCell("此刻心情", "${moodEmoji(item.mood)} ${vm.mask(item.mood)}") }
                }
                Spacer(Modifier.height(8.dp))
                // 亲密方式与标签改为与第一行一致的 InfoCell 双列布局，空值统一兜底为 "—"，保证两列位置稳定
                val methodText = if (item.method.isBlank()) "—" else {
                    val icon = METHODS.find { it.first == item.method }?.second ?: "•"
                    "$icon ${vm.mask(item.method)}"
                }
                val tagsText = item.tags.split(",").filter { it.isNotBlank() }
                    .joinToString("、") { vm.mask(it.trim()) }.ifBlank { "—" }
                Row {
                    Box(Modifier.weight(1f)) { InfoCell("亲密方式", methodText) }
                    Box(Modifier.weight(1f)) { InfoCell("标签", tagsText) }
                }
            }
            val plain = vm.decryptNote(item.note)
            if (plain.isNotBlank()) {
                Spacer(Modifier.height(12.dp)); SectionTitle("想说的话")
                GlassCard { Text(vm.mask(plain), fontSize = 14.sp, color = LocalTokens.current.Text, lineHeight = 24.sp) }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { PrimaryButton("编辑") { nav.navigate("record_edit/${item.id}") } }
                Box(Modifier.weight(1f)) { PrimaryButton("删除", danger = true) { showDeleteConfirm = true } }
            }
    }
    if (showDeleteConfirm) {
        GlassDialog("删除记录", onDismiss = { showDeleteConfirm = false }) {
            Text(
                "确定删除「${vm.mask(item.title)}」吗？删除后无法恢复。",
                fontSize = 13.sp, color = LocalTokens.current.Text, lineHeight = 19.sp,
            )
            DialogActions(
                onCancel = { showDeleteConfirm = false },
                cancelText = "取消",
                confirmText = "删除",
                onConfirm = { showDeleteConfirm = false; vm.deleteRecord(item); nav.popBackStack() },
                confirmFirst = true,
            )
        }
    }
}

private fun formatCN(iso: String): String = try {
    val d = java.time.LocalDate.parse(iso); "${d.year}年${d.monthValue}月${d.dayOfMonth}日"
} catch (e: Exception) { iso }

/** 时间轴月份分段标题：2026-11 → 2026年11月 */
private fun formatMonthCN(ym: String): String = try {
    val p = ym.split("-"); "${p[0]}年${p[1].toInt()}月"
} catch (e: Exception) { ym }

private fun moodEmoji(mood: String): String = MOODS.find { it.first == mood }?.second ?: "😊"

/** 亲密方式对应的图标，逗号分隔时取第一个 */
private fun methodEmoji(method: String): String {
    val first = method.split(",").firstOrNull { it.isNotBlank() }?.trim() ?: return ""
    return METHODS.find { it.first == first }?.second ?: "•"
}

/** 并排日期字段显示：2026年11月21日 */
private fun shortDate(iso: String): String {
    val d = com.dailyrecord.app.util.parseDateLoose(iso) ?: return iso
    return "${d.year}年${d.monthValue}月${d.dayOfMonth}日"
}
