package com.dailyrecord.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailyrecord.app.AppViewModel
import com.dailyrecord.app.data.PeriodEntity
import com.dailyrecord.app.data.RecordEntity
import com.dailyrecord.app.ui.*
import com.dailyrecord.app.util.PeriodEngine
import com.dailyrecord.app.util.parseDateLoose
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.round
import kotlin.math.sqrt

/** 分析页扩展卡片：参考美柚的分析维度，全部基于本地已有数据计算 */

private val AC_Period = Color(0xFFD76A84)
private val AC_PeriodMid = Color(0xFFEF9BB1)
private val AC_PeriodSoft = Color(0xFFF9D3DE)
private val AC_Ovulation = Color(0xFFE8B36A)

private fun acParseDailyFlows(raw: String): Map<String, String> =
    raw.split(";").mapNotNull { part ->
        val kv = part.split(":", limit = 2)
        if (kv.size == 2 && kv[0].isNotBlank() && kv[1].isNotBlank()) kv[0] to kv[1] else null
    }.toMap()

/** 通用柱状图：三段式（数值区/柱区/标签区），序号独占底部防遮挡 */
@Composable
private fun ACBarChart(
    labels: List<String>,
    values: List<Int>,
    vm: AppViewModel,
    barColor: Color,
    chartHeight: androidx.compose.ui.unit.Dp = 96.dp,
) {
    val t = LocalTokens.current
    val barZone = 56.dp
    val maxV = (values.maxOrNull() ?: 1).coerceAtLeast(1)
    val narrow = labels.size > 8
    Box(Modifier.fillMaxWidth().height(chartHeight)) {
        Row(Modifier.fillMaxWidth().height(chartHeight), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceEvenly) {
            values.forEachIndexed { i, v ->
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f).height(chartHeight)) {
                    Box(Modifier.height(16.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        if (v > 0) Text(vm.maskNumber(v), fontSize = 9.5.sp,
                            color = if (i == values.lastIndex) barColor else t.TextSecondary)
                    }
                    Box(Modifier.height(barZone).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        if (v > 0) {
                            Box(Modifier.width(if (narrow) 8.dp else 16.dp)
                                .height((v.toFloat() / maxV * 50f).dp.coerceAtLeast(3.dp))
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(if (i == values.lastIndex) barColor else barColor.copy(alpha = 0.38f)))
                        }
                    }
                    Box(Modifier.height(20.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(labels[i], fontSize = if (narrow) 8.sp else 9.5.sp, color = t.TextSecondary)
                    }
                }
            }
        }
    }
}

/* ===================== 月经分析 ===================== */

/** 经期长度趋势：每次经期持续天数 */
@Composable
fun ACMenstrualLengthCard(periods: List<PeriodEntity>, vm: AppViewModel, today: LocalDate = LocalDate.now()) {
    val lengths = periods.mapNotNull { p ->
        val s = parseDateLoose(p.startDate) ?: return@mapNotNull null
        val e = PeriodEngine.effectiveEnd(p, today)
        val d = ChronoUnit.DAYS.between(s, e).toInt() + 1
        if (d in 1..21) d else null
    }.takeLast(8)
    val t = LocalTokens.current
    if (lengths.isEmpty()) {
        GlassCard(tone = AC_Period) {
            Text("经期长度", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
            Spacer(Modifier.height(8.dp))
            Text("记录几次经期后，可查看每次持续天数的变化。", fontSize = 11.5.sp, color = t.TextSecondary)
        }
        return
    }
    val avg = lengths.sum().toFloat() / lengths.size
    GlassCard(tone = AC_Period) {
        Text("经期长度", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
        Text("最近 ${lengths.size} 次 · 平均 ${vm.maskNumber(round(avg).toInt())} 天", fontSize = 10.5.sp, color = t.TextSecondary)
        Spacer(Modifier.height(10.dp))
        ACBarChart(labels = lengths.indices.map { "${it + 1}" }, values = lengths, vm = vm, barColor = AC_Period)
        Spacer(Modifier.height(6.dp))
        val tip = when {
            avg < 3 -> "经期偏短，如长期如此建议关注身体状况。"
            avg > 7 -> "经期偏长，如持续超过 7 天建议咨询医生。"
            else -> "经期长度在正常范围（3-7 天）内。"
        }
        Text(tip, fontSize = 10.5.sp, color = if (avg in 3f..7f) t.Positive else t.Warning)
    }
}

/** 经量分析：每次经量分布 + 逐日经量占比 */
@Composable
fun ACFlowAnalysisCard(periods: List<PeriodEntity>, vm: AppViewModel) {
    val t = LocalTokens.current
    val flowOrder = listOf("少", "中", "多")
    val eachFlow = periods.mapNotNull { p ->
        val f = p.flow.trim()
        if (f in flowOrder) f else null
    }
    val dailyCounter = mutableMapOf<String, Int>()
    periods.forEach { p -> acParseDailyFlows(p.dailyFlows).values.forEach { f -> dailyCounter[f] = (dailyCounter[f] ?: 0) + 1 } }
    val hasDaily = dailyCounter.values.sum() > 0
    val source = if (hasDaily) dailyCounter else eachFlow.groupingBy { it }.eachCount().toMutableMap()
    val total = source.values.sum()
    GlassCard(tone = AC_Period) {
        Text("经量分析", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
        Text(if (hasDaily) "按逐日记录统计" else "按每次记录统计", fontSize = 10.5.sp, color = t.TextSecondary)
        Spacer(Modifier.height(12.dp))
        if (total == 0) {
            Text("暂无经量数据", fontSize = 11.5.sp, color = t.TextSecondary)
        } else {
            flowOrder.forEach { f ->
                val c = source[f] ?: 0
                val pct = c * 100 / total
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f, fontSize = 12.sp, color = t.Text, modifier = Modifier.width(28.dp))
                    Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(50))
                        .background(if (LocalDark.current) Color.White.copy(alpha = 0.08f) else t.GlassStrong)) {
                        if (pct > 0) Box(Modifier.fillMaxWidth(fraction = pct / 100f).fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(when (f) { "少" -> AC_PeriodSoft; "中" -> AC_PeriodMid; else -> AC_Period }))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("${vm.maskNumber(pct)}%", fontSize = 11.sp, color = t.TextSecondary, modifier = Modifier.width(38.dp))
                }
            }
        }
    }
}

/** 排卵日与易孕期推算：基于平均周期，下次月经前 14 天为排卵日 */
@Composable
fun ACFertilityCard(periods: List<PeriodEntity>, vm: AppViewModel, today: LocalDate = LocalDate.now()) {
    val t = LocalTokens.current
    val starts = periods.mapNotNull { parseDateLoose(it.startDate) }.sorted()
    if (starts.size < 2) {
        GlassCard(tone = AC_Ovulation) {
            Text("排卵与易孕期", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
            Spacer(Modifier.height(8.dp))
            Text("至少记录 2 次月经后，可推算排卵日与易孕期。", fontSize = 11.5.sp, color = t.TextSecondary)
        }
        return
    }
    val recent = starts.takeLast(7)
    val intervals = mutableListOf<Long>()
    for (i in 1 until recent.size) {
        val d = ChronoUnit.DAYS.between(recent[i - 1], recent[i])
        if (d in 15..60) intervals.add(d)
    }
    val avg = if (intervals.isEmpty()) 28 else (intervals.sum() / intervals.size).toInt().coerceIn(15, 60)
    val nextStart = recent.last().plusDays(avg.toLong())
    val ovuDay = nextStart.minusDays(14)
    val fertileStart = ovuDay.minusDays(5)
    val fertileEnd = ovuDay.plusDays(4)
    val daysToOvu = ChronoUnit.DAYS.between(today, ovuDay).toInt()
    GlassCard(tone = AC_Ovulation) {
        Text("排卵与易孕期", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
        Text("基于平均周期 ${vm.maskNumber(avg)} 天推算 · 仅供参考", fontSize = 10.5.sp, color = t.TextSecondary)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("预测排卵日", fontSize = 10.5.sp, color = t.TextSecondary)
                Text("${ovuDay.monthValue}月${ovuDay.dayOfMonth}日", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AC_Ovulation)
                Text(if (daysToOvu > 0) "还有 ${vm.maskNumber(daysToOvu)} 天" else if (daysToOvu == 0) "就是今天" else "已过 ${vm.maskNumber(-daysToOvu)} 天",
                    fontSize = 10.5.sp, color = t.TextSecondary)
            }
            Column(Modifier.weight(1f)) {
                Text("易孕期", fontSize = 10.5.sp, color = t.TextSecondary)
                Text("${fertileStart.monthValue}/${fertileStart.dayOfMonth} - ${fertileEnd.monthValue}/${fertileEnd.dayOfMonth}",
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AC_Ovulation)
                Text("排卵日前后共 10 天", fontSize = 10.5.sp, color = t.TextSecondary)
            }
        }
        Spacer(Modifier.height(12.dp))
        // 易孕期相位条：排卵日高亮
        Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))) {
            Box(Modifier.weight(5f).fillMaxHeight().background(AC_PeriodSoft))
            Box(Modifier.weight(1f).fillMaxHeight().background(AC_Ovulation))
            Box(Modifier.weight(4f).fillMaxHeight().background(AC_PeriodMid))
        }
        Spacer(Modifier.height(4.dp))
        Text("易孕期 10 天中，排卵日当天受孕概率最高；仅为估算，不作为避孕依据。",
            fontSize = 10.sp, color = t.Warning)
    }
}

/** 周期规律度与趋势：评级 + 平均/最短/最长 + 周期长度趋势图 + 健康提示（合并原「周期长度趋势」卡片） */
@Composable
fun ACCycleRegularityCard(periods: List<PeriodEntity>, vm: AppViewModel) {
    val t = LocalTokens.current
    val starts = periods.mapNotNull { parseDateLoose(it.startDate) }.sorted()
    val cycles = mutableListOf<Int>()
    for (i in 1 until starts.size) {
        val d = ChronoUnit.DAYS.between(starts[i - 1], starts[i]).toInt()
        if (d in 15..60) cycles.add(d)
    }
    if (cycles.size < 2) {
        GlassCard(tone = AC_Period) {
            Text("周期规律度与趋势", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
            Spacer(Modifier.height(8.dp))
            Text("至少 3 次月经记录后，可生成周期规律度与趋势报告。", fontSize = 11.5.sp, color = t.TextSecondary)
        }
        return
    }
    val recent = cycles.takeLast(6)
    val avg = recent.sum().toDouble() / recent.size
    val sd = sqrt(recent.sumOf { (it - avg) * (it - avg) } / recent.size)
    val min = recent.minOrNull() ?: 0
    val max = recent.maxOrNull() ?: 0
    val (label, color, advice) = when {
        sd <= 2 -> Triple("很规律", t.Positive, "周期稳定，继续保持记录习惯。")
        sd <= 4 -> Triple("较规律", t.Positive, "周期有小幅波动，属正常范围。")
        else -> Triple("波动较大", t.Warning, "周期起伏较明显，如持续不规律建议就医咨询。")
    }
    val sdText = if (vm.settings.value.privacyOn) "••" else String.format("%.1f", sd)
    GlassCard(tone = AC_Period) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("周期规律度与趋势", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
            Box(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 9.dp, vertical = 3.dp)) {
                Text(label, fontSize = 10.5.sp, color = color)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) {
            AccStat("平均周期", "${vm.maskNumber(round(avg).toInt())} 天", Modifier.weight(1f))
            AccStat("最短", "${vm.maskNumber(min)} 天", Modifier.weight(1f))
            AccStat("最长", "${vm.maskNumber(max)} 天", Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Text("周期长度趋势", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = t.TextSecondary)
        Spacer(Modifier.height(4.dp))
        ACBarChart(labels = recent.indices.map { "${it + 1}" }, values = recent, vm = vm, barColor = AC_Period, chartHeight = 96.dp)
        Spacer(Modifier.height(2.dp))
        Text("平均 ${vm.maskNumber(round(avg).toInt())} 天 · 波动 ±$sdText 天", fontSize = 10.5.sp, color = t.TextSecondary)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.10f)).padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(advice, fontSize = 10.5.sp, color = color)
        }
        Spacer(Modifier.height(4.dp))
        Text("仅为估算，不作为避孕依据", fontSize = 10.sp, color = t.TextSecondary)
    }
}

@Composable
private fun AccStat(k: String, v: String, modifier: Modifier = Modifier) {
    val t = LocalTokens.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(k, fontSize = 10.5.sp, color = t.TextSecondary)
        Spacer(Modifier.height(3.dp))
        Text(v, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.Text)
    }
}

/* ===================== 亲密分析 ===================== */

/** 时段分布：按一天中的时段统计亲密记录 */
@Composable
fun ACTimeOfDayCard(records: List<RecordEntity>, vm: AppViewModel) {
    val t = LocalTokens.current
    val buckets = intArrayOf(0, 0, 0, 0) // 凌晨/上午/下午/晚上
    records.forEach { r ->
        val h = r.time.substringBefore(":").toIntOrNull()
        if (h != null) buckets[when (h) { in 0..5 -> 0; in 6..11 -> 1; in 12..17 -> 2; else -> 3 }]++
    }
    val names = listOf("凌晨", "上午", "下午", "晚上")
    val colors = listOf(t.Glow3, t.Accent, t.Secondary, t.Glow2)
    val total = buckets.sum()
    GlassCard {
        Text("时段分布", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
        Text("你们更偏爱一天中的哪个时段", fontSize = 10.5.sp, color = t.TextSecondary)
        Spacer(Modifier.height(12.dp))
        if (total == 0) {
            Text("暂无数据", fontSize = 11.5.sp, color = t.TextSecondary)
        } else {
            names.forEachIndexed { i, name ->
                val pct = buckets[i] * 100 / total
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, fontSize = 12.sp, color = t.Text, modifier = Modifier.width(36.dp))
                    Box(Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(50))
                        .background(if (LocalDark.current) Color.White.copy(alpha = 0.08f) else t.GlassStrong)) {
                        if (pct > 0) Box(Modifier.fillMaxWidth(fraction = pct / 100f).fillMaxHeight()
                            .clip(RoundedCornerShape(50)).background(colors[i]))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("${vm.maskNumber(pct)}%", fontSize = 11.sp, color = t.TextSecondary, modifier = Modifier.width(38.dp))
                }
            }
            val topIdx = buckets.indices.maxByOrNull { buckets[it] } ?: 0
            Spacer(Modifier.height(6.dp))
            Text("最活跃时段：${names[topIdx]}", fontSize = 10.5.sp, color = t.Accent)
        }
    }
}

/** 星期分布：周几最活跃 */
@Composable
fun ACWeekdayCard(records: List<RecordEntity>, vm: AppViewModel) {
    val t = LocalTokens.current
    val counts = IntArray(7) // 0=周一 ... 6=周日
    records.forEach { r ->
        val d = parseDateLoose(r.date)
        if (d != null) counts[d.dayOfWeek.value - 1]++
    }
    val labels = listOf("一", "二", "三", "四", "五", "六", "日")
    val max = (counts.maxOrNull() ?: 1).coerceAtLeast(1)
    val total = counts.sum()
    GlassCard {
        Text("星期分布", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
        Text("一周里哪天最甜蜜", fontSize = 10.5.sp, color = t.TextSecondary)
        Spacer(Modifier.height(12.dp))
        if (total == 0) {
            Text("暂无数据", fontSize = 11.5.sp, color = t.TextSecondary)
        } else {
            ACBarChart(labels = labels, values = counts.toList(), vm = vm, barColor = t.Accent, chartHeight = 88.dp)
            val topIdx = counts.indices.maxByOrNull { counts[it] } ?: 0
            Spacer(Modifier.height(6.dp))
            Text("最活跃：周${labels[topIdx]}", fontSize = 10.5.sp, color = t.Accent)
        }
    }
}

/** 频率洞察：最长连续天数、平均间隔、活跃天数 */
@Composable
fun ACFrequencyInsightCard(records: List<RecordEntity>, vm: AppViewModel) {
    val t = LocalTokens.current
    val days = records.mapNotNull { parseDateLoose(it.date) }.distinct().sorted()
    var longest = 0
    var cur = 0
    var prev: LocalDate? = null
    days.forEach { d ->
        cur = if (prev != null && ChronoUnit.DAYS.between(prev, d) == 1L) cur + 1 else 1
        if (cur > longest) longest = cur
        prev = d
    }
    val totalDays = days.size
    val avgGap = if (days.size >= 2) {
        val gaps = (1 until days.size).map { ChronoUnit.DAYS.between(days[it - 1], days[it]) }
        round(gaps.sum().toDouble() / gaps.size).toInt()
    } else 0
    GlassCard {
        Text("频率洞察", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
        Text("基于当前筛选范围的记录", fontSize = 10.5.sp, color = t.TextSecondary)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) {
            AccStat("活跃天数", "${vm.maskNumber(totalDays)} 天", Modifier.weight(1f))
            AccStat("最长连续", "${vm.maskNumber(longest)} 天", Modifier.weight(1f))
            AccStat("平均间隔", if (totalDays >= 2) "${vm.maskNumber(avgGap)} 天" else "—", Modifier.weight(1f))
        }
    }
}

/** 时长区间统计：短/中/长分布 + 平均时长 */
@Composable
fun ACDurationRangeCard(records: List<RecordEntity>, vm: AppViewModel) {
    val t = LocalTokens.current
    val durs = records.map { it.durationMin }.filter { it > 0 }
    val bins = intArrayOf(0, 0, 0) // <10 / 10-30 / >30
    durs.forEach { m -> bins[if (m < 10) 0 else if (m <= 30) 1 else 2]++ }
    val labels = listOf("短 <10", "中 10-30", "长 >30")
    val colors = listOf(t.Glow3, t.Accent, t.Secondary)
    val total = durs.sum()
    val avgDur = if (durs.isNotEmpty()) durs.sum() / durs.size else 0
    GlassCard {
        Text("时长分布", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = t.Text)
        Text("平均每次 ${vm.maskNumber(avgDur)} 分钟", fontSize = 10.5.sp, color = t.TextSecondary)
        Spacer(Modifier.height(12.dp))
        if (durs.isEmpty()) {
            Text("暂无数据", fontSize = 11.5.sp, color = t.TextSecondary)
        } else {
            labels.forEachIndexed { i, lb ->
                val pct = bins[i] * 100 / durs.size
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(lb, fontSize = 11.5.sp, color = t.Text, modifier = Modifier.width(72.dp))
                    Box(Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(50))
                        .background(if (LocalDark.current) Color.White.copy(alpha = 0.08f) else t.GlassStrong)) {
                        if (pct > 0) Box(Modifier.fillMaxWidth(fraction = pct / 100f).fillMaxHeight()
                            .clip(RoundedCornerShape(50)).background(colors[i]))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("${vm.maskNumber(pct)}%", fontSize = 11.sp, color = t.TextSecondary, modifier = Modifier.width(38.dp))
                }
            }
        }
    }
}
