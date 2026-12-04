package com.dailyrecord.app.ui.screens
import com.dailyrecord.app.ui.noRippleClickable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.dailyrecord.app.AppViewModel
import com.dailyrecord.app.data.RecordEntity
import com.dailyrecord.app.ui.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields

@Composable
fun StatsScreen(vm: AppViewModel, nav: NavController) {
    val records by vm.records.collectAsState()
    val settings by vm.settings.collectAsState()
    val periods by vm.periods.collectAsState()
    // 顶层按数据类型分：intimate=亲密分析 / period=月经分析（方案二）
    var analysisTab by remember { mutableStateOf("intimate") }
    var period by remember { mutableStateOf("月") }   // 周 / 月 / 年
    var offset by remember { mutableIntStateOf(0) }
    var showPeriodPicker by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    // 当前周期的起止与显示标签
    val (start, end, label) = when (period) {
        "周" -> {
            val wf = WeekFields.of(java.util.Locale.getDefault())
            val base = today.plusWeeks(offset.toLong())
            val s = base.with(wf.dayOfWeek(), 1)
            Triple(s, s.plusDays(6), "${s.year}年${s.monthValue}月${s.dayOfMonth}日 - ${s.plusDays(6).monthValue}月${s.plusDays(6).dayOfMonth}日")
        }
        "年" -> {
            val y = today.year + offset
            Triple(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), "${y}年")
        }
        else -> {
            val base = today.plusMonths(offset.toLong())
            Triple(base.withDayOfMonth(1), base.withDayOfMonth(base.lengthOfMonth()), "${base.year}年${base.monthValue}月")
        }
    }
    fun inPeriod(r: RecordEntity): Boolean {
        val d = try { LocalDate.parse(r.date) } catch (e: Exception) { null } ?: return false
        return (d == start || d.isAfter(start)) && (d == end || d.isBefore(end))
    }
    val periodRecords = remember(records, period, offset) { records.filter { inPeriod(it) } }
    val countThis = periodRecords.size

    // 上一周期数量（用于对比）
    val prevOffset = offset - 1
    val prevRange = when (period) {
        "周" -> { val wf = WeekFields.of(java.util.Locale.getDefault()); val s = today.plusWeeks(prevOffset.toLong()).with(wf.dayOfWeek(), 1); s to s.plusDays(6) }
        "年" -> { val y = today.year + prevOffset; LocalDate.of(y,1,1) to LocalDate.of(y,12,31) }
        else -> { val b = today.plusMonths(prevOffset.toLong()); b.withDayOfMonth(1) to b.withDayOfMonth(b.lengthOfMonth()) }
    }
    val countPrev = records.count { r ->
        val d = try { LocalDate.parse(r.date) } catch (e: Exception) { null }
        d != null && (d == prevRange.first || d.isAfter(prevRange.first)) && (d == prevRange.second || d.isBefore(prevRange.second))
    }
    val delta = countThis - countPrev

    // 趋势桶：周=近7天(周一到周日按天)、月=近6个月、年=12个月
    val trendLabels: List<String>
    val trendCounts: List<Int>
    val trendDur: List<Int>
    when (period) {
        "周" -> {
            trendLabels = (0..6).map { "${start.plusDays(it.toLong()).dayOfMonth}日" }
            trendCounts = trendLabels.indices.map { i -> periodRecords.count { try { LocalDate.parse(it.date) == start.plusDays(i.toLong()) } catch (e: Exception) { false } } }
            trendDur = trendLabels.indices.map { i -> periodRecords.filter { try { LocalDate.parse(it.date) == start.plusDays(i.toLong()) } catch (e: Exception) { false } }.sumOf { it.durationMin } }
        }
        "年" -> {
            trendLabels = (1..12).map { "${it}月" }
            trendCounts = trendLabels.indices.map { i -> periodRecords.count { (it.date.takeIf { d -> d.length >= 7 }?.substring(5, 7)?.toIntOrNull() ?: -1) == i + 1 } }
            trendDur = trendLabels.indices.map { i -> periodRecords.filter { (it.date.takeIf { d -> d.length >= 7 }?.substring(5, 7)?.toIntOrNull() ?: -1) == i + 1 }.sumOf { it.durationMin } }
        }
        else -> {
            val base = today.plusMonths(offset.toLong())
            val months = (5 downTo 0).map { base.minusMonths(it.toLong()) }
            trendLabels = months.map { "${it.monthValue}月" }
            trendCounts = months.map { m -> records.count { it.date.take(7) == String.format("%04d-%02d", m.year, m.monthValue) } }
            trendDur = months.map { m -> records.filter { it.date.take(7) == String.format("%04d-%02d", m.year, m.monthValue) }.sumOf { it.durationMin } }
        }
    }
    val maxC = (trendCounts.maxOrNull() ?: 1).coerceAtLeast(1)
    val maxDur = (trendDur.maxOrNull() ?: 1).coerceAtLeast(1)

    // 亲密方式分布（当前周期，单选字段）
    val methodGroups = periodRecords.filter { it.method.isNotBlank() }.groupingBy { it.method }.eachCount()
    val totalMethod = methodGroups.values.sum().coerceAtLeast(1)
    // 心情分布
    val moodGroups = periodRecords.groupingBy { moodKey(it.mood) }.eachCount()
    val totalMood = moodGroups.values.sum().coerceAtLeast(1)
    val avgDur = if (countThis > 0) periodRecords.sumOf { it.durationMin } / countThis else 0

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Sp.TabSpace)) {
        ScreenTopBar(title = "分析", subtitle = "温柔地看见你们的日常规律", onBack = { nav.popBackStack() })
        Column(Modifier.padding(horizontal = Sp.PagePadding)) {
            Spacer(Modifier.height(Sp.PageTop))
            // 顶层按数据类型分：亲密分析 / 月经分析（方案二）
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassChip("亲密分析", active = analysisTab == "intimate") { analysisTab = "intimate" }
                GlassChip("月经分析", active = analysisTab == "period") { analysisTab = "period" }
            }
            Spacer(Modifier.height(12.dp))
            if (analysisTab == "period") {
                // 月经分析：参考美柚的多个分析维度（数据不足时各组件内部显示空态）
                PeriodDashboardCard(periods = periods, vm = vm, today = today)
                Spacer(Modifier.height(Sp.BlockGap))
                // 周期规律度与趋势（合并了原独立的「周期长度趋势」卡片）
                ACCycleRegularityCard(periods = periods, vm = vm)
                Spacer(Modifier.height(Sp.BlockGap))
                SectionTitle("经期健康", "基于历史记录，仅供参考")
                ACMenstrualLengthCard(periods = periods, vm = vm, today = today)
                Spacer(Modifier.height(Sp.BlockGap))
                ACFlowAnalysisCard(periods = periods, vm = vm)
                Spacer(Modifier.height(Sp.BlockGap))
                ACFertilityCard(periods = periods, vm = vm, today = today)
                Spacer(Modifier.height(12.dp))
            } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("周", "月", "年").forEach { p -> GlassChip(p, active = period == p) { period = p; offset = 0 } }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("‹", fontSize = 26.sp, color = LocalTokens.current.Text, modifier = Modifier.noRippleClickable { offset-- })
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.AccentStrong,
                    modifier = Modifier.noRippleClickable { showPeriodPicker = true })
                Text("›", fontSize = 26.sp, color = LocalTokens.current.Text, modifier = Modifier.noRippleClickable { offset++ })
            }
            Spacer(Modifier.height(12.dp))
            GlassCard(tone = LocalTokens.current.Accent) {
                Text("${period}亲密时光", fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(vm.maskNumber(countThis), fontSize = 44.sp, fontWeight = FontWeight.Bold, color = LocalTokens.current.AccentStrong)
                    Text(" 次", fontSize = 13.sp, color = LocalTokens.current.TextSecondary, modifier = Modifier.padding(bottom = 7.dp))
                    Spacer(Modifier.width(10.dp))
                    val arrow = if (settings.privacyOn) "" else when { delta > 0 -> " ↑"; delta < 0 -> " ↓"; else -> "" }
                    Text((if (delta > 0 && !settings.privacyOn) "+" else "") + vm.maskNumber(delta) + arrow,
                        fontSize = 11.sp, color = if (delta >= 0) LocalTokens.current.Positive else LocalTokens.current.Danger,
                        modifier = Modifier.padding(bottom = 9.dp))
                }
                Text("较上${period} · 平均每次 ${vm.maskNumber(avgDur)} 分钟", fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary)
            }
            Spacer(Modifier.height(Sp.BlockGap))
            SectionTitle("次数趋势", "单位：次")
            GlassCard {
                Row(Modifier.fillMaxWidth().height(150.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceEvenly) {
                    trendLabels.forEachIndexed { idx, lb ->
                        val cnt = trendCounts[idx]
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom, modifier = Modifier.height(150.dp).weight(1f)) {
                            if (cnt > 0) {
                                Text(vm.maskNumber(cnt), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = LocalTokens.current.Accent)
                            }
                            val h = (cnt.toFloat() / maxC * 80f).dp
                            if (cnt > 0) {
                                Box(Modifier.width(if (trendLabels.size > 8) 10.dp else 18.dp).height(h).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)).background(LocalTokens.current.Accent))
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(lb, fontSize = if (trendLabels.size > 8) 8.sp else 9.5.sp, color = LocalTokens.current.TextSecondary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            SectionTitle("时长趋势", "单位：分钟")
            GlassCard {
                Row(Modifier.fillMaxWidth().height(130.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceEvenly) {
                    trendLabels.forEachIndexed { idx, lb ->
                        val dur = trendDur[idx]
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom, modifier = Modifier.height(130.dp).weight(1f)) {
                            if (dur > 0) {
                                Text(vm.maskNumber(dur), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = LocalTokens.current.Positive)
                            }
                            val h = (dur.toFloat() / maxDur * 66f).dp
                            if (dur > 0) {
                                Box(Modifier.width(if (trendLabels.size > 8) 10.dp else 18.dp).height(h).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)).background(LocalTokens.current.Positive))
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(lb, fontSize = if (trendLabels.size > 8) 8.sp else 9.5.sp, color = LocalTokens.current.TextSecondary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            SectionTitle("亲密方式分布", "按次数")
            GlassCard {
                val colors = listOf(LocalTokens.current.Accent, LocalTokens.current.Secondary, LocalTokens.current.Positive, LocalTokens.current.Glow3, LocalTokens.current.Danger)
                if (methodGroups.isEmpty()) Text("暂无数据", fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
                else Column {
                    methodGroups.toList().sortedByDescending { it.second }.forEachIndexed { idx, (m, cnt) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(9.dp).background(colors[idx % colors.size], RoundedCornerShape(50)))
                            Spacer(Modifier.width(8.dp))
                            Text(vm.mask(m), fontSize = 13.sp, color = LocalTokens.current.Text, modifier = Modifier.weight(1f))
                            Text("${vm.maskNumber(cnt)} 次 · ${vm.maskNumber(cnt * 100 / totalMethod)}%", fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            SectionTitle("心情分布", "按次数")
            GlassCard {
                val colors = listOf(LocalTokens.current.Accent, LocalTokens.current.Secondary, LocalTokens.current.Positive, LocalTokens.current.Glow3)
                if (moodGroups.isEmpty()) Text("暂无数据", fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
                else Column {
                    moodGroups.toList().sortedByDescending { it.second }.take(5).forEachIndexed { idx, (m, cnt) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(9.dp).background(colors[idx % colors.size], RoundedCornerShape(50)))
                            Spacer(Modifier.width(8.dp))
                            Text(vm.mask(m), fontSize = 13.sp, color = LocalTokens.current.Text, modifier = Modifier.weight(1f))
                            Text("${vm.maskNumber(cnt * 100 / totalMood)}%", fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(Sp.BlockGap))
            SectionTitle("亲密洞察", "基于当前筛选范围")
            ACTimeOfDayCard(records = periodRecords, vm = vm)
            Spacer(Modifier.height(Sp.BlockGap))
            ACWeekdayCard(records = periodRecords, vm = vm)
            Spacer(Modifier.height(Sp.BlockGap))
            ACFrequencyInsightCard(records = periodRecords, vm = vm)
            Spacer(Modifier.height(Sp.BlockGap))
            ACDurationRangeCard(records = periodRecords, vm = vm)
            Spacer(Modifier.height(12.dp))
            } // 闭合 analysisTab 的 else 分支
        }
    }
    if (showPeriodPicker) {
        StatsPeriodPicker(
            period = period,
            currentStart = start,
            onDismiss = { showPeriodPicker = false },
            onConfirm = { targetStart ->
                offset = when (period) {
                    "年" -> targetStart.year - today.year
                    "周" -> java.time.temporal.ChronoUnit.WEEKS.between(
                        today.with(WeekFields.of(java.util.Locale.getDefault()).dayOfWeek(), 1),
                        targetStart,
                    ).toInt()
                    else -> (targetStart.year - today.year) * 12 + (targetStart.monthValue - today.monthValue)
                }
                showPeriodPicker = false
            },
        )
    }
}

/** 统计页周期时间选择器：年选年份，月选年月，周选年月+第几周；年份文字可点开年份宫格 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StatsPeriodPicker(
    period: String,
    currentStart: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    val wf = WeekFields.of(java.util.Locale.getDefault())
    var pickYear by remember { mutableIntStateOf(currentStart.year) }
    var pickMonth by remember { mutableIntStateOf(currentStart.monthValue) }
    // 年模式：打开弹窗即直接展示年份宫格（无需二级）；月/周模式从步进视图点年份进入二级宫格
    var showYearGrid by remember { mutableStateOf(period == "年") }
    var yearPageStart by remember { mutableIntStateOf((currentStart.year / 12) * 12) }
    val firstMonday = LocalDate.of(pickYear, pickMonth, 1).with(wf.dayOfWeek(), 1)
    val lastDay = LocalDate.of(pickYear, pickMonth, 1).lengthOfMonth()
    val weeksInMonth = java.time.temporal.ChronoUnit.WEEKS.between(
        firstMonday, LocalDate.of(pickYear, pickMonth, lastDay).with(wf.dayOfWeek(), 1),
    ).toInt() + 1
    var pickWeek by remember(pickYear, pickMonth) {
        mutableIntStateOf(
            java.time.temporal.ChronoUnit.WEEKS.between(firstMonday, currentStart).toInt().coerceIn(0, weeksInMonth - 1) + 1
        )
    }
    val t = LocalTokens.current
    val now = LocalDate.now()
    GlassDialog(
        title = if (showYearGrid) "选择年份" else when (period) { "年" -> "选择年份"; "周" -> "选择周"; else -> "选择月份" },
        onDismiss = onDismiss,
    ) {
        if (showYearGrid) {
            // 年份宫格：一屏 12 年，可通过 ‹ › 翻页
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
                                .noRippleClickable {
                                    pickYear = y
                                    // 年模式：仅高亮选中年份，点「确定」才关闭；月/周模式退回主视图继续选月/周
                                    if (period != "年") showYearGrid = false
                                },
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
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("‹", fontSize = 28.sp, color = t.Accent, modifier = Modifier.noRippleClickable { if (pickYear > 1900) pickYear-- }.padding(horizontal = 12.dp))
                Text("${pickYear} 年", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = t.Text,
                    modifier = Modifier.noRippleClickable { yearPageStart = (pickYear / 12) * 12; showYearGrid = true })
                Text("›", fontSize = 28.sp, color = t.Accent, modifier = Modifier.noRippleClickable { if (pickYear < 2100) pickYear++ }.padding(horizontal = 12.dp))
            }
            if (period != "年") {
                Spacer(Modifier.height(Sp.BlockGap))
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
            if (period == "周") {
                Spacer(Modifier.height(6.dp))
                FieldLabel("第几周")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..weeksInMonth).forEach { wk ->
                        val active = wk == pickWeek
                        Box(
                            Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (active) t.Accent else t.Glass.copy(alpha = 0.4f))
                                .noRippleClickable { pickWeek = wk },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${wk}周", fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color.White else t.Text)
                        }
                    }
                }
            }
        }
        DialogActions(onCancel = onDismiss, onConfirm = {
            val result = when (period) {
                "年" -> LocalDate.of(pickYear, 1, 1)
                "周" -> firstMonday.plusWeeks((pickWeek - 1).toLong())
                else -> LocalDate.of(pickYear, pickMonth, 1)
            }
            onConfirm(result)
        })
    }
}

private fun moodKey(mood: String): String = when {
    // 「不开心」包含「开心」，必须先匹配更具体的，否则会被算进开心
    mood.contains("不开心") -> "不开心"; mood.contains("超开心") -> "超开心"; mood.contains("开心") -> "开心"
    mood.contains("一般") -> "一般"
    mood.contains("难过") -> "难过"; mood.contains("烦躁") -> "烦躁"
    mood.contains("焦虑") -> "焦虑"; mood.contains("生气") -> "生气"
    else -> "其他"
}
