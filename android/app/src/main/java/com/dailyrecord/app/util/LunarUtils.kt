package com.dailyrecord.app.util

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 农历工具：基于公开的 lunarInfo 压缩数据表（1900-2100），纯算法实现，
 * 无外部依赖、无 Android API level 限制。
 *
 * 数据存储约定：倒数日底层 targetDate 始终存换算后的【公历】yyyy-MM-dd，
 * 这样天数计算（calcDays）与通知逻辑完全不用改；农历原始信息另存字段，
 * 仅用于录入与展示。
 */

/** 农历日期结果：year 农历年, month 农历月(1-12), day 农历日(1-30), leap 是否闰月 */
data class LunarDate(val year: Int, val month: Int, val day: Int, val leap: Boolean = false)

/** 农历「实际月」：year 农历年, month 月份(1-12), leap 是否闰月 */
data class LunarMonth(val year: Int, val month: Int, val leap: Boolean)

private const val LUNAR_BASE_YEAR = 1900

/**
 * 每年一个 int，位含义：
 *   bit[15..4] = 12 个月的大小月（1=30天, 0=29天），从正月起
 *   bit[3..0]  = 闰月月份（0=无闰月）
 * 例：0x04bd8 → 闰八月，各月大小见高位。
 */
private val LUNAR_INFO = intArrayOf(
    0x04bd8,0x04ae0,0x0a570,0x054d5,0x0d260,0x0d950,0x16554,0x056a0,0x09ad0,0x055d2, // 1900-1909
    0x04ae0,0x0a5b6,0x0a4d0,0x0d250,0x1d255,0x0b540,0x0d6a0,0x0ada2,0x095b0,0x14977, // 1910-1919
    0x04970,0x0a4b0,0x0b4b5,0x06a50,0x06d40,0x1ab54,0x02b60,0x09570,0x052f2,0x04970, // 1920-1929
    0x06566,0x0d4a0,0x0ea50,0x06e95,0x05ad0,0x02b60,0x186e3,0x092e0,0x1c8d7,0x0c950, // 1930-1939
    0x0d4a0,0x1d8a6,0x0b550,0x056a0,0x1a5b4,0x025d0,0x092d0,0x0d2b2,0x0a950,0x0b557, // 1940-1949
    0x06ca0,0x0b550,0x15355,0x04da0,0x0a5d0,0x14573,0x052d0,0x0a9a8,0x0e950,0x06aa0, // 1950-1959
    0x0aea6,0x0ab50,0x04b60,0x0aae4,0x0a570,0x05260,0x0f263,0x0d950,0x05b57,0x056a0, // 1960-1969
    0x096d0,0x04dd5,0x04ad0,0x0a4d0,0x0d4d4,0x0d250,0x0d558,0x0b540,0x0b5a0,0x195a6, // 1970-1979
    0x095b0,0x049b0,0x0a974,0x0a4b0,0x0b27a,0x06a50,0x06d40,0x0af46,0x0ab60,0x09570, // 1980-1989
    0x04af5,0x04970,0x064b0,0x074a3,0x0ea50,0x06b58,0x05ac0,0x0ab60,0x096d5,0x092e0, // 1990-1999
    0x0c960,0x0d954,0x0d4a0,0x0da50,0x07552,0x056a0,0x0abb7,0x025d0,0x092d0,0x0cab5, // 2000-2009
    0x0a950,0x0b4a0,0x0baa4,0x0ad50,0x055d9,0x04ba0,0x0a5b0,0x15176,0x052b0,0x0a930, // 2010-2019
    0x07954,0x06aa0,0x0ad50,0x05b52,0x04b60,0x0a6e6,0x0a4e0,0x0d260,0x0ea65,0x0d530, // 2020-2029
    0x05aa0,0x076a3,0x096d0,0x04afb,0x04ad0,0x0a4d0,0x1d0b6,0x0d250,0x0d520,0x0dd45, // 2030-2039
    0x0b5a0,0x056d0,0x055b2,0x049b0,0x0a577,0x0a4b0,0x0aa50,0x1b255,0x06d20,0x0ada0, // 2040-2049
    0x14b63,0x09370,0x049f8,0x04970,0x064b0,0x168a6,0x0ea50,0x06b20,0x1a6c4,0x0aae0, // 2050-2059
    0x0a2e0,0x0d2e3,0x0c960,0x0d557,0x0d4a0,0x0da50,0x05d55,0x056a0,0x0a6d0,0x055d4, // 2060-2069
    0x052d0,0x0a9b8,0x0a950,0x0b4a0,0x0b6a6,0x0ad50,0x055a0,0x0aba4,0x0a5b0,0x052b0, // 2070-2079
    0x0b273,0x06930,0x07337,0x06aa0,0x0ad50,0x14b55,0x04b60,0x0a570,0x054e4,0x0d160, // 2080-2089
    0x0e968,0x0d520,0x0daa0,0x16aa6,0x056d0,0x04ae0,0x0a9d4,0x0a2d0,0x0d150,0x0f252, // 2090-2099
    0x0d520, // 2100
)

/** 闰月大小（bit16 = 30 天，否则 29 天） */
private fun leapDayCount(year: Int): Int =
    if ((LUNAR_INFO[year - LUNAR_BASE_YEAR] and 0x10000) != 0) 30 else 29

/** 该年闰月天数；无闰月返回 0 */
private fun leapDays(year: Int): Int = if (leapMonth(year) != 0) leapDayCount(year) else 0

/** 该年闰月月份，0=无闰月 */
private fun leapMonth(year: Int): Int = LUNAR_INFO[year - LUNAR_BASE_YEAR] and 0xf

/** 农历年 total days */
private fun lunarYearDays(year: Int): Int {
    var sum = 348 // 12 * 29
    var i = 0x8000
    while (i > 0x8) {
        if ((LUNAR_INFO[year - LUNAR_BASE_YEAR] and i) != 0) sum += 1
        i = i shr 1
    }
    return sum + leapDays(year)
}

/** 农历 y 年 m 月（平月）天数 */
private fun monthDays(year: Int, month: Int): Int =
    if ((LUNAR_INFO[year - LUNAR_BASE_YEAR] and (0x10000 shr month)) != 0) 30 else 29

/** 该年闰月月份，0=无闰月（供 UI 选择闰月用） */
fun lunarLeapMonth(year: Int): Int = if (year in LUNAR_BASE_YEAR..2100) leapMonth(year) else 0

/** 农历 y 年 m 月天数（供 UI 选择日期用，含闰月） */
fun lunarMonthDayCount(year: Int, month: Int, leap: Boolean): Int {
    if (year !in LUNAR_BASE_YEAR..2100 || month < 1 || month > 12) return 30
    return if (leap && leapMonth(year) == month) leapDays(year) else monthDays(year, month)
}

/**
 * 农历月序：从 1900 年正月起，把每个实际月（含闰月）各记 1 的连续序号。
 * 例：某年闰八月，则「八月平月」与「闰八月」是两个相邻序号。
 * 超出 1900-2100、月份非法、或该年不存在该闰月时返回 null。
 */
fun lunarMonthOrdinal(year: Int, month: Int, leap: Boolean): Int? {
    if (year < LUNAR_BASE_YEAR || year > 2100 || month !in 1..12) return null
    if (leap && leapMonth(year) != month) return null
    var ordinal = 0
    // 每个实际月各记 1：闰月是否存在记 1，不能加闰月的天数（29/30）
    for (y in LUNAR_BASE_YEAR until year) ordinal += 12 + if (leapMonth(y) != 0) 1 else 0
    for (m in 1 until month) {
        ordinal += 1
        if (leapMonth(year) == m) ordinal += 1
    }
    if (leap) ordinal += 1 // 闰月紧跟在同号平月之后
    return ordinal
}

/** 农历月序反解；越界（早于 1900 或晚于 2100 年末）返回 null，绝不兜底到 1900 */
fun lunarMonthFromOrdinal(ordinal: Int): LunarMonth? {
    if (ordinal < 0) return null
    var rest = ordinal
    var year = LUNAR_BASE_YEAR
    while (year <= 2100) {
        // 与 lunarMonthOrdinal 定义严格配对：每月各 1，有闰月则 13
        val monthsInYear = 12 + if (leapMonth(year) != 0) 1 else 0
        if (rest < monthsInYear) break
        rest -= monthsInYear
        year++
    }
    if (year > 2100) return null
    var month = 1
    while (month <= 12) {
        if (rest == 0) return LunarMonth(year, month, false)
        rest--
        if (leapMonth(year) == month) {
            if (rest == 0) return LunarMonth(year, month, true)
            rest--
        }
        month++
    }
    return null
}

/** 公历 date 对应的农历（支持 1900-2100） */
fun solarToLunar(date: LocalDate): LunarDate? {
    val y = date.year
    if (y < LUNAR_BASE_YEAR || y > 2100) return null
    // 基准日之前属于农历 1899 年，超出数据表范围；不兜底否则会算出负的日号
    if (date.isBefore(LocalDate.of(1900, 1, 31))) return null

    // 以 1900-01-31（农历 1900 正月初一）为基准累加天数
    var offset = ChronoUnit.DAYS.between(LocalDate.of(1900, 1, 31), date).toInt()
    var ly = LUNAR_BASE_YEAR
    while (ly < 2101 && offset >= 0) {
        val yearDays = lunarYearDays(ly)
        if (offset < yearDays) break
        offset -= yearDays
        ly++
    }
    if (ly > 2100) return null

    val leap = leapMonth(ly)
    var month = 1
    var isLeap = false
    var dayOfMonth = 0
    loop@ while (month <= 12) {
        // 平月
        val mdays = monthDays(ly, month)
        if (offset < mdays) { dayOfMonth = offset + 1; isLeap = false; break@loop }
        offset -= mdays
        // 闰月（闰月跟在对应平月之后）
        if (leap == month) {
            val ld = leapDays(ly)
            if (offset < ld) { dayOfMonth = offset + 1; isLeap = true; break@loop }
            offset -= ld
        }
        month++
    }
    return LunarDate(ly, month, dayOfMonth, isLeap)
}

/** 农历日期转公历（含闰月）。返回 null 表示日期非法或超出范围 */
fun lunarToSolar(lunarYear: Int, lunarMonth: Int, lunarDay: Int, leap: Boolean): LocalDate? {
    if (lunarYear < LUNAR_BASE_YEAR || lunarYear > 2100) return null
    val leap = if (leap && leapMonth(lunarYear) == lunarMonth) true else false
    if (lunarMonth < 1 || lunarMonth > 12) return null
    val maxDay = if (leap) leapDays(lunarYear) else monthDays(lunarYear, lunarMonth)
    if (lunarDay < 1 || lunarDay > maxDay) return null

    var days = 0
    for (y in LUNAR_BASE_YEAR until lunarYear) days += lunarYearDays(y)
    for (m in 1 until lunarMonth) {
        days += monthDays(lunarYear, m)
        if (leapMonth(lunarYear) == m) days += leapDays(lunarYear)
    }
    if (leap) days += monthDays(lunarYear, lunarMonth)
    days += lunarDay - 1
    return LocalDate.of(1900, 1, 31).plusDays(days.toLong())
}

/**
 * 农历日期在 from（含当天）之后的下一次公历发生日，用于农历倒数日年年重复。
 * 规则：
 * - 闰月生日：该年有对应闰月则用闰月；没有则回落到同月平月（中国常见过法）。
 * - 大小月：如农历三十遇到只有廿九的月份，顺延为当月最后一天。
 */
fun nextLunarSolar(month: Int, day: Int, leap: Boolean, from: LocalDate = LocalDate.now()): LocalDate? {
    if (month !in 1..12 || day !in 1..30) return null
    var y = from.year.coerceAtLeast(LUNAR_BASE_YEAR)
    while (y <= 2100) {
        val useLeap = leap && leapMonth(y) == month
        val maxDay = if (useLeap) leapDayCount(y) else monthDays(y, month)
        val solar = lunarToSolar(y, month, day.coerceAtMost(maxDay), useLeap)
        if (solar != null && !solar.isBefore(from)) return solar
        y++
    }
    return null
}

private val LUNAR_MONTH_CN = arrayOf("正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "十一", "十二")
private val GAN = "甲乙丙丁戊己庚辛壬癸"
private val ZHI = "子丑寅卯辰巳午未申酉戌亥"
private val ZODIAC = "鼠牛虎兔龙蛇马羊猴鸡狗猪"

/** 农历月中文名，如「八」或「十一」 */
fun lunarMonthNameCN(month: Int): String =
    if (month in 1..12) LUNAR_MONTH_CN[month - 1] else month.toString()

/** 农历月日文字，如「八月初十」「闰八月初十」 */
fun lunarMonthDayCN(l: LunarDate): String {
    val monthName = if (l.month in 1..12) LUNAR_MONTH_CN[l.month - 1] else l.month.toString()
    val m = if (l.leap) "闰$monthName" else monthName
    val d = when (l.day) {
        1 -> "初一"; 2 -> "初二"; 3 -> "初三"; 4 -> "初四"; 5 -> "初五"
        6 -> "初六"; 7 -> "初七"; 8 -> "初八"; 9 -> "初九"; 10 -> "初十"
        11 -> "十一"; 12 -> "十二"; 13 -> "十三"; 14 -> "十四"; 15 -> "十五"
        16 -> "十六"; 17 -> "十七"; 18 -> "十八"; 19 -> "十九"; 20 -> "二十"
        21 -> "廿一"; 22 -> "廿二"; 23 -> "廿三"; 24 -> "廿四"; 25 -> "廿五"
        26 -> "廿六"; 27 -> "廿七"; 28 -> "廿八"; 29 -> "廿九"; 30 -> "三十"; else -> l.day.toString()
    }
    return "${m}月${d}"
}

/** 干支生肖文字，如「丙午年 · 马」 */
fun lunarGanzhiCN(lunarYear: Int): String {
    val g = GAN[(lunarYear - 4).floorMod(10)]
    val z = ZHI[(lunarYear - 4).floorMod(12)]
    val zodiac = ZODIAC[(lunarYear - 4).floorMod(12)]
    return "${g}${z}年 · ${zodiac}"
}

private fun Int.floorMod(divisor: Int): Int = ((this % divisor) + divisor) % divisor

/** 完整农历展示文字，如「农历八月初十 · 丙午年 · 马」 */
fun lunarFullCN(l: LunarDate): String {
    // 旧数据 / 外部导入可能丢失农历年，用今天的农历年兜底，避免干支算错
    val y = if (l.year in LUNAR_BASE_YEAR..2100) l.year else solarToLunar(LocalDate.now())?.year ?: LUNAR_BASE_YEAR
    return "农历${y}年 ${lunarMonthDayCN(l)} · ${lunarGanzhiCN(y)}"
}
