package com.dailyrecord.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailyrecord.app.AppViewModel
import com.dailyrecord.app.data.PeriodEntity
import com.dailyrecord.app.ui.*
import com.dailyrecord.app.util.PeriodEngine
import com.dailyrecord.app.util.parseDateLoose
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/** 月经色（与记录页/时间轴一致） */
private val DashPeriod = Color(0xFFD76A84)
private val DashPeriodSoft = Color(0xFFF9D3DE)
private val DashPeriodMid = Color(0xFFEF9BB1)
private val DashOvulation = Color(0xFFEFC48A)

/**
 * 周期仪表盘：环形显示当前周期进度，中心为「第 N 天 + 相位」，
 * 右侧为下次预计/距离下次/平均周期，下方为四相位条。
 * 周期长度趋势为独立卡片。数据不足 3 次开始日时显示空态，不做估算。
 */
@Composable
fun PeriodDashboardCard(periods: List<PeriodEntity>, vm: AppViewModel, today: LocalDate = LocalDate.now()) {
    val starts = periods.mapNotNull { parseDateLoose(it.startDate) }.sorted()
    val cycles = mutableListOf<Int>()
    for (i in 1 until starts.size) {
        val d = ChronoUnit.DAYS.between(starts[i - 1], starts[i]).toInt()
        if (d in 15..60) cycles.add(d)
    }
    if (starts.size < 3 || cycles.size < 2) {
        GlassCard(tone = DashPeriod) {
            Text("周期仪表盘", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
            Spacer(Modifier.height(8.dp))
            Text("至少需要 3 次月经记录，才能估算你的平均周期和下次日期。",
                fontSize = 12.sp, color = LocalTokens.current.TextSecondary)
            Spacer(Modifier.height(3.dp))
            Text("现在记的每一次，都会让预测更准。", fontSize = 11.5.sp, color = LocalTokens.current.TextSecondary)
        }
        return
    }

    val recent = cycles.takeLast(6)
    val avg = recent.sum().toDouble() / recent.size
    val sd = sqrt(recent.sumOf { (it - avg) * (it - avg) } / recent.size)
    val lastStart = starts.last()
    val lastPeriod = periods.firstOrNull { parseDateLoose(it.startDate) == lastStart }
    val periodLenRaw = if (lastPeriod != null) {
        val e = PeriodEngine.effectiveEnd(lastPeriod, today)
        (ChronoUnit.DAYS.between(lastStart, e) + 1).toInt()
    } else 5
    val periodLen = periodLenRaw.coerceIn(1, 14)
    val dayNo = (ChronoUnit.DAYS.between(lastStart, today) + 1).toInt().coerceAtLeast(1)
    val ovu = round(avg).toInt() - 14
    val phase = when {
        dayNo <= periodLen -> "经期"
        dayNo < ovu - 2 -> "卵泡期"
        dayNo <= ovu + 2 -> "排卵期"
        else -> "黄体期"
    }
    val nextStart = lastStart.plusDays(round(avg).toLong())
    val untilNext = ChronoUnit.DAYS.between(today, nextStart).toInt()
    val progress = (dayNo.toFloat() / avg.toFloat()).coerceIn(0f, 1f)
    val badgeColor = if (sd <= 4) LocalTokens.current.Positive else LocalTokens.current.Warning
    val badgeText = when {
        sd <= 2 -> "很规律"
        sd <= 4 -> "良好"
        else -> "波动较大"
    }
    val priv = vm.settings.value.privacyOn
    val avgText = if (priv) "••" else String.format("%.1f", avg)
    val sdText = if (priv) "••" else String.format("%.1f", sd)

    Column {
        GlassCard(tone = DashPeriod) {
            // 标题 + 规律度徽标
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("周期仪表盘", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
                Box(Modifier.clip(RoundedCornerShape(50)).background(badgeColor.copy(alpha = 0.16f))
                    .padding(horizontal = 9.dp, vertical = 4.dp)) {
                    Text("规律度 $badgeText", fontSize = 10.5.sp, color = badgeColor)
                }
            }
            Text("基于最近几次周期估算，仅供参考", fontSize = 10.5.sp, color = LocalTokens.current.TextSecondary)
            Spacer(Modifier.height(12.dp))

            // 环形 + 关键信息
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(168.dp)) {
                    Canvas(Modifier.size(168.dp)) {
                        val stroke = 15.dp.toPx()
                        val radius = (size.minDimension - stroke) / 2
                        val cx = size.width / 2
                        val cy = size.height / 2
                        val tl = Offset(cx - radius, cy - radius)
                        val sz = Size(radius * 2, radius * 2)
                        // 底环
                        drawArc(Color(0xFFFFF3F6), -90f, 360f, false, tl, sz, style = Stroke(stroke))
                        // 经期区间（浅粉渐变）
                        val periodSweep = 360f * (periodLen.toFloat() / avg.toFloat()).coerceIn(0f, 1f)
                        drawArc(
                            Brush.linearGradient(listOf(DashPeriodSoft, DashPeriodMid)),
                            -90f, periodSweep, false, tl, sz,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                        // 已过天数（深粉渐变）
                        drawArc(
                            Brush.linearGradient(listOf(Color(0xFFDD6E8B), Color(0xFFBB4565))),
                            -90f, 360f * progress, false, tl, sz,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                        // 今日白点
                        val ang = Math.toRadians(-90.0 + 360.0 * progress)
                        val dot = Offset(cx + radius * cos(ang).toFloat(), cy + radius * sin(ang).toFloat())
                        drawCircle(Color.White, 5.5.dp.toPx(), dot)
                        drawCircle(DashPeriod, 2.5.dp.toPx(), dot)
                    }
                    Column(Modifier.matchParentSize(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Text(vm.maskNumber(dayNo), fontSize = 46.sp, fontWeight = FontWeight.Bold, color = DashPeriod)
                        Text("周期第 N 天", fontSize = 10.5.sp, color = LocalTokens.current.TextSecondary)
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.clip(RoundedCornerShape(50)).background(DashPeriod.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)) {
                            Text(phase, fontSize = 10.sp, color = DashPeriod)
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    DashInfo("下次预计", "${nextStart.monthValue}-${nextStart.dayOfMonth} ${weekdayCN(nextStart)}",
                        valueColor = DashPeriod, highlight = true)
                    DashDashedDivider()
                    DashInfo("距离下次", if (untilNext >= 0) "还有 ${vm.maskNumber(untilNext)} 天"
                                         else "已推迟 ${vm.maskNumber(-untilNext)} 天")
                    DashDashedDivider()
                    DashInfo("平均周期", "$avgText 天")
                }
            }

            // 四相位条 + 指针（深色竖线 + 顶部圆点）
            Spacer(Modifier.height(16.dp))
            val segs = listOf(
                periodLen.toFloat(),
                (ovu - 2 - periodLen).toFloat().coerceAtLeast(0.5f),
                4f,
                (avg.toFloat() - (ovu + 2)).coerceAtLeast(0.5f),
            )
            val segColors = listOf(DashPeriod, DashPeriodSoft, DashOvulation, DashPeriodMid)
            Box(Modifier.fillMaxWidth().height(20.dp)) {
                Row(Modifier.fillMaxWidth().height(8.dp).align(Alignment.Center)
                    .clip(RoundedCornerShape(50))) {
                    segs.forEachIndexed { i, s ->
                        Box(Modifier.weight(s).fillMaxHeight().background(segColors[i]))
                    }
                }
                Row(Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.fillMaxWidth(fraction = progress))
                    Box(Modifier.width(3.dp).height(17.dp).background(LocalTokens.current.Text)) {
                        Box(Modifier.size(7.dp).clip(RoundedCornerShape(50))
                            .background(LocalTokens.current.Text)
                            .align(Alignment.TopCenter).offset(y = (-4).dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("经期", "卵泡期", "排卵期", "黄体期").forEach { lb ->
                    Text(lb, fontSize = 9.5.sp, color = LocalTokens.current.TextSecondary)
                }
            }

            // 图例说明
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(LocalTokens.current.Warning.copy(alpha = 0.10f))
                .padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text("浅色段为经期区间 · 深色段为已过天数 · 白点为今天；下方指针标出当前相位",
                    fontSize = 10.sp, color = LocalTokens.current.Warning)
            }
        }

        // 周期长度趋势（独立卡片）
        Spacer(Modifier.height(12.dp))
        GlassCard(tone = DashPeriod) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("周期长度趋势", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.Text)
                Text("近 ${recent.size} 次 · 观察是否规律", fontSize = 10.5.sp, color = LocalTokens.current.TextSecondary)
            }
            Spacer(Modifier.height(8.dp))
            val gridColor = LocalTokens.current.TextSecondary.copy(alpha = 0.35f)
            // 三段式固定分区：数值区 16dp / 柱区 60dp / 序号区 18dp。
            // 序号独占底部 18dp，柱子再高也不会挤压或遮挡标签。
            val chartHeight = 94.dp
            val barZoneHeight = 60.dp
            Box(Modifier.fillMaxWidth().height(chartHeight)) {
                // 虚线基准线（位于柱区中部）
                Canvas(Modifier.fillMaxWidth().height(chartHeight)) {
                    val y = 16.dp.toPx() + barZoneHeight.toPx() * 0.45f
                    drawLine(
                        gridColor,
                        Offset(0f, y), Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
                    )
                }
                Row(Modifier.fillMaxWidth().height(chartHeight), verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceEvenly) {
                    val maxC = (recent.maxOrNull() ?: 30) + 3
                    recent.forEachIndexed { i, v ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f).height(chartHeight)) {
                            // 数值区：固定 16dp
                            Box(Modifier.height(16.dp), contentAlignment = Alignment.BottomCenter) {
                                Text(vm.maskNumber(v), fontSize = 10.sp,
                                    color = if (i == recent.lastIndex) DashPeriod else LocalTokens.current.TextSecondary)
                            }
                            // 柱区：固定 60dp，柱子贴底生长，最高 56dp
                            Box(Modifier.height(barZoneHeight), contentAlignment = Alignment.BottomCenter) {
                                Box(
                                    Modifier.width(18.dp).height((v.toFloat() / maxC * 56f).dp)
                                        .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                        .background(
                                            if (i == recent.lastIndex)
                                                Brush.verticalGradient(listOf(Color(0xFFDD6E8B), Color(0xFFBB4565)))
                                            else Brush.verticalGradient(listOf(DashPeriodSoft, DashPeriodSoft))
                                        )
                                )
                            }
                            // 序号区：固定 18dp，居中且对比度更高
                            Box(Modifier.height(18.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("${i + 1}", fontSize = 11.sp, fontWeight = FontWeight.Medium,
                                    color = LocalTokens.current.Text)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("平均 $avgText 天 · 波动 ±$sdText 天", fontSize = 10.5.sp, color = LocalTokens.current.TextSecondary,
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text("仅为估算，不作为避孕依据", fontSize = 10.sp, color = LocalTokens.current.TextSecondary)
        }
    }
}

@Composable
private fun DashDashedDivider() {
    val lineColor = LocalTokens.current.TextSecondary.copy(alpha = 0.25f)
    Canvas(Modifier.fillMaxWidth().height(1.dp)) {
        drawLine(
            lineColor,
            Offset(0f, size.height / 2), Offset(size.width, size.height / 2),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
        )
    }
}

@Composable
private fun DashInfo(k: String, v: String, valueColor: Color = LocalTokens.current.Text, highlight: Boolean = false) {
    Column {
        Text(k, fontSize = 10.5.sp, color = LocalTokens.current.TextSecondary)
        Text(v, fontSize = if (highlight) 15.sp else 14.sp, fontWeight = FontWeight.Medium, color = valueColor)
    }
}

private fun weekdayCN(d: LocalDate): String = when (d.dayOfWeek.value) {
    1 -> "周一"; 2 -> "周二"; 3 -> "周三"; 4 -> "周四"; 5 -> "周五"; 6 -> "周六"; else -> "周日"
}
