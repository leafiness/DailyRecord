package com.dailyrecord.app.util

import com.dailyrecord.app.data.CountdownEntity
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/** 重复单位：不重复 / 每 N 年 / 每 N 月 / 每 N 天 */
enum class RepeatUnit { NONE, YEAR, MONTH, DAY }

/** 终止方式：长期 / 共 N 次（含首次）/ 截止到某日 */
enum class EndType { FOREVER, COUNT, UNTIL_DATE }

/** 落点策略：无此日顺延至当月最后一天 / 跳过该次 */
enum class Landing { CLAMP, SKIP }

/** 历法种类（落库仍用 "solar" / "lunar" 字符串字面量，见 [parseCalendarKind]） */
enum class CalendarKind { SOLAR, LUNAR }

/**
 * 重复规则（纯值对象，无状态）。
 *
 * @param calendarType "solar" 或 "lunar"，始终由 [parseCalendarKind]/[normalizeCalendarType] 归一化
 * @param originDate 首次发生日（公历），是所有步进的唯一基准
 * @param lunarMonth 农历月样式 1-12；公历规则可为空值 0
 * @param lunarDay 农历日样式 1-30；公历规则可为空值 0
 * @param lunarLeap 首次是否落在闰月
 * @param unit 重复单位
 * @param interval 间隔 N，>=1
 * @param endType 终止方式
 * @param endCount 总次数（含首次），>0 有效；0 视为未设置
 * @param endDate 截止日；[LocalDate.MAX] 表示未设置
 * @param landing 落点策略
 */
data class RepeatRule(
    val calendarType: String,
    val originDate: LocalDate,
    val lunarMonth: Int,
    val lunarDay: Int,
    val lunarLeap: Boolean,
    val unit: RepeatUnit,
    val interval: Int,
    val endType: EndType,
    val endCount: Int,
    val endDate: LocalDate,
    val landing: Landing,
)

/** 序列中的一次有效发生：date 为公历日，index 为从 0 起的「已发生序号」（SKIP 不占号） */
data class Occurrence(val date: LocalDate, val index: Int)

/**
 * 双锚点求值结果。正数与倒数可以同时有值：
 * - 正数 originDate → today（遵循 includeStartDay），today 早于首次时为正数侧为 null
 * - 倒数 today → nextDate；今天正好是发生日时 nextDate==today、remainingDays==0、isToday==true
 */
data class Anchor(
    val valid: Boolean,
    val originDate: LocalDate,
    val nextDate: LocalDate?,
    val nextIndex: Int,
    val positiveDays: Int?,
    val remainingDays: Int?,
    val isToday: Boolean,
    val ended: Boolean,
    val emittedSoFar: Int,
)

/**
 * 倒数日重复规则引擎：无状态单例，所有双锚点 / 下次日 / 提醒的唯一计算入口。
 *
 * 不写库、不缓存发生日：给定 (rule, today, includeStartDay) 输出恒定。
 * 公历与农历共用「序列 → 落点 → 终止 → 双锚点」骨架，历法差异只在 [resolveSolar]/[resolveLunar]。
 */
object RecurrenceEngine {
    private const val LUNAR_MIN_YEAR = 1900
    private const val LUNAR_MAX_YEAR = 2100
    /** 从起点往后找的安全预算（不是从 origin 起的绝对步数上限） */
    private const val MAX_STEPS = 2000
    /** 起点估算后额外向前回退的步数，防止 CLAMP / 向下取整让当前发生日被跳过 */
    private const val ESTIMATE_MARGIN = 4

    /** 把落库字符串安全转为枚举常量：只认字面量，非法值回落，不做反射 / 注解序列化 */
    fun parseRepeatUnit(raw: String): RepeatUnit = when (raw.trim().uppercase(Locale.ROOT)) {
        "YEAR" -> RepeatUnit.YEAR
        "MONTH" -> RepeatUnit.MONTH
        "DAY" -> RepeatUnit.DAY
        else -> RepeatUnit.NONE
    }

    /** 把落库字符串安全转为终止方式，非法值回落 FOREVER */
    fun parseEndType(raw: String): EndType = when (raw.trim().uppercase(Locale.ROOT)) {
        "COUNT" -> EndType.COUNT
        "UNTIL_DATE" -> EndType.UNTIL_DATE
        else -> EndType.FOREVER
    }

    /** 把落库字符串安全转为落点策略，非法值回落 CLAMP */
    fun parseLanding(raw: String): Landing = when (raw.trim().uppercase(Locale.ROOT)) {
        "SKIP" -> Landing.SKIP
        else -> Landing.CLAMP
    }

    /** 历法字符串 → 常量；只认 "lunar"，其余一律公历 */
    fun parseCalendarKind(raw: String): CalendarKind =
        if (raw.trim().equals("lunar", ignoreCase = true)) CalendarKind.LUNAR else CalendarKind.SOLAR

    /** 归一化落库历法字符串，杜绝大写 / 空格造成的不一致 */
    fun normalizeCalendarType(raw: String): String =
        if (parseCalendarKind(raw) == CalendarKind.LUNAR) "lunar" else "solar"

    /** 以下三个函数返回稳定的落库字面量；不使用 enum.name，避免 R8 混淆后落库串变化 */
    fun repeatUnitLiteral(raw: String): String = when (parseRepeatUnit(raw)) {
        RepeatUnit.YEAR -> "YEAR"
        RepeatUnit.MONTH -> "MONTH"
        RepeatUnit.DAY -> "DAY"
        RepeatUnit.NONE -> "NONE"
    }

    fun endTypeLiteral(raw: String): String = when (parseEndType(raw)) {
        EndType.COUNT -> "COUNT"
        EndType.UNTIL_DATE -> "UNTIL_DATE"
        EndType.FOREVER -> "FOREVER"
    }

    fun landingLiteral(raw: String): String = when (parseLanding(raw)) {
        Landing.SKIP -> "SKIP"
        Landing.CLAMP -> "CLAMP"
    }

    /** 宽松解析 ISO 日期（兼容历史非补零格式），失败返回 null */
    private fun parseDate(raw: String): LocalDate? = parseDateLoose(raw)

    /**
     * 实体 → 规则。字段非法一律回落，不抛异常（R8 安全）。
     * 起点统一取 targetDate（与旧 originDate 恒等）；targetDate 非法时用今天占位，
     * 但 [anchorFor] 会先判非法并返回 valid=false 的空锚点，不会展示占位日。
     */
    fun fromEntity(e: CountdownEntity): RepeatRule {
        val origin = parseDate(e.targetDate) ?: LocalDate.now()
        val end = parseDate(e.endDate)
        val rawCount = e.endCount.coerceAtLeast(0)
        val rawEndType = parseEndType(e.endType)
        // COUNT 但未设次数：按长期重复处理，避免一条都不发
        val endType = if (rawEndType == EndType.COUNT && rawCount == 0) EndType.FOREVER else rawEndType
        return RepeatRule(
            calendarType = normalizeCalendarType(e.calendarType),
            originDate = origin,
            lunarMonth = e.lunarMonth,
            lunarDay = e.lunarDay,
            lunarLeap = e.lunarLeap,
            unit = parseRepeatUnit(e.repeatUnit),
            interval = e.repeatInterval.coerceAtLeast(1),
            endType = endType,
            endCount = rawCount,
            endDate = end ?: LocalDate.MAX,
            landing = parseLanding(e.landing),
        )
    }

    /** 实体唯一入口：targetDate 非法时返回 valid=false 的空锚点，UI 显示「—」 */
    fun anchorFor(e: CountdownEntity, today: LocalDate = LocalDate.now()): Anchor {
        val origin = parseDate(e.targetDate)
        if (origin == null) {
            return Anchor(
                valid = false,
                originDate = LocalDate.now(),
                nextDate = null,
                nextIndex = -1,
                positiveDays = null,
                remainingDays = null,
                isToday = false,
                ended = true,
                emittedSoFar = 0,
            )
        }
        return anchor(fromEntity(e), today, e.includeStartDay)
    }

    /**
     * 纯函数双锚点求值。正数侧遵循 includeStartDay；倒数侧取第一个 date >= today 的有效发生，
     * 取等而非取严格大于，保证「今天正好是重复日」显示 0 天而不跳下次。
     */
    fun anchor(rule: RepeatRule, today: LocalDate, includeStartDay: Boolean): Anchor {
        val origin = rule.originDate
        val positiveDays = if (!today.isBefore(origin)) {
            ChronoUnit.DAYS.between(origin, today).toInt() + if (includeStartDay) 1 else 0
        } else {
            null
        }
        // 长跨度时不能从 origin 顺序走完 MAX_STEPS：先按 today 估算起点，再向前回退几步找窗口。
        // 窗口内出现的第一条 date>=today 即下次发生日；emittedSoFar 独立累计，不依赖被截短的序列。
        val skip = estimateStepNear(rule, today)
        val emittedBefore = emittedCountBefore(rule, skip)
        var first: Occurrence? = null
        var emittedSoFar = emittedBefore
        for (occurrence in occurrences(rule, fromStep = skip, maxSteps = MAX_STEPS)) {
            if (first == null && !occurrence.date.isBefore(today)) first = occurrence
            if (occurrence.date.isAfter(today)) break
            // index 是全局已发生序号（窗口起点已加上之前的累计），+1 即本次发生后的累计
            emittedSoFar = occurrence.index + 1
        }
        val nextDate = first?.date
        val isToday = first != null && first.date == today
        val remainingDays = first?.date?.let { ChronoUnit.DAYS.between(today, it).toInt() }
        return Anchor(
            valid = true,
            originDate = origin,
            nextDate = nextDate,
            nextIndex = first?.index ?: -1,
            positiveDays = positiveDays,
            remainingDays = remainingDays,
            isToday = isToday,
            // 一次性（NONE）记录的过去项本质是「正数日」，不是「已结束」；
            // 只有本应循环产生未来发生、却因终止/边界耗尽时才算 ended。
            // 其余调用点（Notifier / 首页）另以 remainingDays != null 过滤，不受影响。
            ended = first == null && rule.unit != RepeatUnit.NONE,
            emittedSoFar = emittedSoFar,
        )
    }

    /**
     * 有效发生序列：step=0 必发；SKIP / 非法落点不产出也不占号；
     * UNTIL_DATE 严格截断；COUNT 按「含首次」计数；农历超过 2100 视为耗尽。
     *
     * [maxSteps] 是「从 [fromStep] 起往后找」的步数预算，不再是从 origin 起的绝对步数上限，
     * 这样 origin 在很久以前时也能算出今天的下一次。index 仍是全局已发生序号。
     */
    fun occurrences(rule: RepeatRule, fromStep: Int = 0, maxSteps: Int = MAX_STEPS): Sequence<Occurrence> = sequence {
        val budget = maxSteps.coerceIn(0, 1_000_000)
        if (budget == 0) return@sequence
        val firstStep = fromStep.coerceAtLeast(0)
        var emit = emittedCountBefore(rule, firstStep)
        val targetCount = rule.endCount.coerceAtLeast(1)
        // 窗口边界沿用前一步的发生日，延续「CLAMP 极端下重复日期」的防御
        var lastEmitted: LocalDate? = null
        for (s in (firstStep - 1) downTo maxOf(0, firstStep - ESTIMATE_MARGIN)) {
            val prev = occurrenceAtStep(rule, s)
            if (prev != null) { lastEmitted = prev; break }
        }
        for (offset in 0 until budget) {
            // COUNT 已在窗口之前用尽：整个窗口都不该再产出
            if (rule.endType == EndType.COUNT && emit >= targetCount) break
            val step = firstStep + offset
            val date = occurrenceAtStep(rule, step) ?: continue
            // 防御 CLAMP 极端情况下算出重复日期，避免同日重复计数 / 重复提醒
            if (lastEmitted != null && !date.isAfter(lastEmitted)) continue
            if (rule.endType == EndType.UNTIL_DATE && date.isAfter(rule.endDate)) break
            if (parseCalendarKind(rule.calendarType) == CalendarKind.LUNAR && date.year > LUNAR_MAX_YEAR) break
            yield(Occurrence(date, emit))
            emit++
            lastEmitted = date
            if (rule.endType == EndType.COUNT && emit >= targetCount) break
        }
    }

    /**
     * 估算 [day] 对应的 step 下界，并向前回退 [ESTIMATE_MARGIN] 步作为安全余量。
     * 农历 MONTH 用「实际月序」之差估算（G1 修正后每月含闰月各记 1），跨年无空洞。
     */
    private fun estimateStepNear(rule: RepeatRule, day: LocalDate): Int {
        val origin = rule.originDate
        val n = rule.interval.coerceAtLeast(1).toLong()
        val raw: Long = when (rule.unit) {
            RepeatUnit.NONE -> 0L
            RepeatUnit.DAY -> ChronoUnit.DAYS.between(origin, day) / n
            RepeatUnit.YEAR -> if (parseCalendarKind(rule.calendarType) == CalendarKind.LUNAR) {
                val first = solarToLunar(origin) ?: return 0
                val current = solarToLunar(day) ?: return 0
                (current.year.toLong() - first.year.toLong()) / n
            } else {
                (day.year.toLong() - origin.year.toLong()) / n
            }
            RepeatUnit.MONTH -> if (parseCalendarKind(rule.calendarType) == CalendarKind.LUNAR) {
                val first = solarToLunar(origin) ?: return 0
                val current = solarToLunar(day) ?: return 0
                val originOrdinal = lunarMonthOrdinal(first.year, rule.lunarMonth, rule.lunarLeap)
                    ?: lunarMonthOrdinal(first.year, first.month, first.leap)
                    ?: return 0
                val currentOrdinal = lunarMonthOrdinal(current.year, current.month, current.leap) ?: return 0
                (currentOrdinal.toLong() - originOrdinal.toLong()) / n
            } else {
                val months = (day.year.toLong() - origin.year.toLong()) * 12L +
                    (day.monthValue.toLong() - origin.monthValue.toLong())
                months / n
            }
        }
        val withMargin = raw - ESTIMATE_MARGIN
        if (withMargin <= 0L) return 0
        return if (withMargin > Int.MAX_VALUE.toLong()) Int.MAX_VALUE else withMargin.toInt()
    }

    /**
     * 窗口起点之前的已发生次数（独立累计，供全局 index 与 emittedSoFar 使用）。
     * CLAMP + 长期重复时每一步都有效，直接闭式返回；COUNT / UNTIL_DATE / SKIP 走有限分段统计。
     */
    private fun emittedCountBefore(rule: RepeatRule, beforeStep: Int): Int {
        if (beforeStep <= 0 || rule.unit == RepeatUnit.NONE) return 0
        if (rule.endType == EndType.FOREVER && rule.landing == Landing.CLAMP) return beforeStep
        return occurrences(rule, fromStep = 0, maxSteps = beforeStep).count()
    }

    /** 第 step 次发生（step=0 为首次）；SKIP / 越界 / 非法日期返回 null */
    fun occurrenceAtStep(rule: RepeatRule, step: Int): LocalDate? {
        if (step < 0) return null
        if (step == 0) return rule.originDate
        if (rule.unit == RepeatUnit.NONE) return null
        return when (parseCalendarKind(rule.calendarType)) {
            CalendarKind.LUNAR -> resolveLunar(rule, step)
            CalendarKind.SOLAR -> resolveSolar(rule, step)
        }
    }

    /** 表单「接下来 N 次」预览：从 after（含）之后取有效发生日 */
    fun previewNextDates(rule: RepeatRule, count: Int, after: LocalDate): List<LocalDate> {
        if (count <= 0) return emptyList()
        // 与 anchor 同样按 after 估算起点，避免首次日久远时预览为空
        val skip = estimateStepNear(rule, after)
        return occurrences(rule, fromStep = skip, maxSteps = MAX_STEPS)
            .map { it.date }
            .filter { !it.isBefore(after) }
            .take(count)
            .toList()
    }

    /** N * step，用 Long 防溢出；返回 null 表示越界 */
    private fun stepCount(interval: Int, step: Int): Long? {
        val n = interval.coerceAtLeast(1).toLong()
        val s = step.coerceAtLeast(0).toLong()
        if (s == 0L) return 0L
        if (n > Long.MAX_VALUE / s) return null
        return n * s
    }

    /**
     * 公历落点：以 origin 为基准一次性加 N*k 个月 / 年，绝不逐月累加（防止 1/31 漂移）。
     * 目标月天数不足时按 CLAMP / SKIP 处理。
     */
    private fun resolveSolar(rule: RepeatRule, step: Int): LocalDate? {
        val base = rule.originDate
        val steps = stepCount(rule.interval, step) ?: return null
        return when (rule.unit) {
            RepeatUnit.NONE -> null
            RepeatUnit.DAY -> runCatching { base.plusDays(steps) }.getOrNull()
            RepeatUnit.YEAR -> {
                val first = runCatching { base.withDayOfMonth(1).plusYears(steps) }.getOrNull() ?: return null
                applyLanding(first, base.dayOfMonth, rule.landing)
            }
            RepeatUnit.MONTH -> {
                val first = runCatching { base.withDayOfMonth(1).plusMonths(steps) }.getOrNull() ?: return null
                applyLanding(first, base.dayOfMonth, rule.landing)
            }
        }
    }

    /** 目标月固定日后按 CLAMP（当月最后一天）/ SKIP（本次跳过）落点 */
    private fun applyLanding(firstOfMonth: LocalDate, wantedDay: Int, landing: Landing): LocalDate? {
        val lastDay = firstOfMonth.lengthOfMonth()
        if (wantedDay <= lastDay) return firstOfMonth.withDayOfMonth(wantedDay)
        return if (landing == Landing.CLAMP) firstOfMonth.withDayOfMonth(lastDay) else null
    }

    /**
     * 农历落点：
     * - YEAR：目标农历年 = 首次农历年 + N*k，月/闰沿用首次样式（无同号闰月则回落平月）
     * - MONTH：按真实农历月序 ordinal 推进 N*k（闰月按真实月序计入），再反解年月闰
     * - DAY：与公历同义，按公历自然日绝对步进，仅文案换农历
     */
    private fun resolveLunar(rule: RepeatRule, step: Int): LocalDate? {
        val base = rule.originDate
        val steps = stepCount(rule.interval, step) ?: return null
        when (rule.unit) {
            RepeatUnit.NONE -> return null
            RepeatUnit.DAY -> return runCatching { base.plusDays(steps) }.getOrNull()
            RepeatUnit.YEAR -> {
                val firstLunar = solarToLunar(base) ?: return null
                val targetYear = firstLunar.year.toLong() + steps
                if (targetYear < LUNAR_MIN_YEAR || targetYear > LUNAR_MAX_YEAR) return null
                val month = if (rule.lunarMonth in 1..12) rule.lunarMonth else firstLunar.month
                return lunarLanding(targetYear.toInt(), month, rule.lunarLeap, rule.lunarDay, rule.landing)
            }
            RepeatUnit.MONTH -> {
                val firstLunar = solarToLunar(base) ?: return null
                val originOrdinal = lunarMonthOrdinal(firstLunar.year, rule.lunarMonth, rule.lunarLeap)
                    ?: lunarMonthOrdinal(firstLunar.year, firstLunar.month, firstLunar.leap)
                    ?: return null
                val target = originOrdinal.toLong() + steps
                if (target < Int.MIN_VALUE || target > Int.MAX_VALUE) return null
                val lm = lunarMonthFromOrdinal(target.toInt()) ?: return null
                if (lm.year < LUNAR_MIN_YEAR || lm.year > LUNAR_MAX_YEAR) return null
                return lunarLanding(lm.year, lm.month, lm.leap, rule.lunarDay, rule.landing)
            }
        }
    }

    /** 农历目标月的日落点：月长以既有 lunarMonthDayCount / lunarLeapMonth 为唯一来源 */
    private fun lunarLanding(year: Int, month: Int, leap: Boolean, wantedDay: Int, landing: Landing): LocalDate? {
        if (month !in 1..12) return null
        val useLeap = leap && lunarLeapMonth(year) == month
        val maxDay = lunarMonthDayCount(year, month, useLeap)
        val day = if (wantedDay in 1..maxDay) {
            wantedDay
        } else {
            when (landing) {
                Landing.CLAMP -> maxDay
                Landing.SKIP -> return null
            }
        }
        return lunarToSolar(year, month, day, useLeap)
    }
}
