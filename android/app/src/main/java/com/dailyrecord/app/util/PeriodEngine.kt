package com.dailyrecord.app.util

import com.dailyrecord.app.data.PeriodEntity
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 月经周期预测（纯函数，无副作用）。
 * - 平均周期取最近 6 次「开始日」之间的间隔均值，过滤异常（<15 或 >60 天）后回落到 28 天；
 * - nextStart = 最近一次开始日 + 平均周期；
 * - dayNo = 今天距最近开始日的天数 + 1（若今天在开始日之前则为 1）；
 * - untilNext = 今天到下次预测开始日的天数（负数表示已推迟）。
 *
 * 仅供展示与提醒参考：仅为估算，不作为避孕依据。
 */
data class PeriodPrediction(
    val avgCycle: Int,
    val lastStart: LocalDate?,
    val nextStart: LocalDate?,
    val dayNo: Int,
    val untilNext: Int,
    val phase: String,           // 经期 / 卵泡期 / 易孕期（估算） / 黄体期
)

object PeriodEngine {
    fun predict(periods: List<PeriodEntity>, today: LocalDate): PeriodPrediction {
        if (periods.isEmpty()) {
            return PeriodPrediction(28, null, null, 0, 0, "")
        }
        val starts = periods.mapNotNull { parseDateLoose(it.startDate) }.sorted()
        val last = starts.lastOrNull() ?: return PeriodPrediction(28, null, null, 0, 0, "")

        val recent = starts.takeLast(7) // 7 个点 → 最多 6 段间隔
        val intervals = mutableListOf<Long>()
        for (i in 1 until recent.size) {
            val d = ChronoUnit.DAYS.between(recent[i - 1], recent[i])
            if (d in 15..60) intervals.add(d)
        }
        val avg = if (intervals.isEmpty()) 28
                  else (intervals.sum() / intervals.size).toInt().coerceIn(15, 60)

        val next = last.plusDays(avg.toLong())
        val dayNo = (ChronoUnit.DAYS.between(last, today) + 1).toInt().coerceAtLeast(1)
        val until = ChronoUnit.DAYS.between(today, next).toInt()

        val phase = when {
            periods.any { p ->
                val s = parseDateLoose(p.startDate) ?: return@any false
                val e = effectiveEnd(p, today)
                !today.isBefore(s) && !today.isAfter(e)
            } -> "经期"
            dayNo <= 13 -> "卵泡期"
            dayNo <= 17 -> "易孕期（估算）"
            else -> "黄体期"
        }
        return PeriodPrediction(avg, last, next, dayNo, until, phase)
    }

    /** 预测开始日及其前 3 天（含当天）的日期集合，供日历画虚线框 */
    fun predictedDates(p: PeriodPrediction): Set<String> {
        val next = p.nextStart ?: return emptySet()
        return (0..3).map { next.minusDays(it.toLong()).toString() }.toSet()
    }

    /**
     * 一条经期的有效结束日（含）：
     * - 已填结束日 → 用它；
     * - 进行中（endDate 空）→ 最多标记 7 天（开始日 + 6），且不超过 today。
     *   这样「最近开始、仍在进行中」的周期会自然延展到今天（开始日距今不足 7 天时取 today）；
     *   而历史补录、只记得开始日却忘填结束日的，不会从开始日一直标到今天
     *   （例如 7 月 10 日补录、今天是 12 月 1 日，只会标到 7 月 16 日，共 7 天）。
     */
    fun effectiveEnd(p: PeriodEntity, today: LocalDate): LocalDate {
        val s = parseDateLoose(p.startDate) ?: return today
        if (p.endDate.isNotBlank()) return parseDateLoose(p.endDate) ?: s
        val cap = s.plusDays(6L)
        val effectiveToday = if (today.isBefore(s)) s else today
        return minOf(cap, effectiveToday)
    }

    /** 某天是否落在任一已记录经期内（进行中按有效范围延续到今天） */
    fun isPeriodDay(periods: List<PeriodEntity>, day: LocalDate, today: LocalDate = LocalDate.now()): Boolean = periods.any { p ->
        val s = parseDateLoose(p.startDate) ?: return@any false
        val e = effectiveEnd(p, today)
        !day.isBefore(s) && !day.isAfter(e)
    }
}
