package com.dailyrecord.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Locale

/** 倒数日展示类型的默认落库字面量：大多数倒数日是未来事件，旧数据迁移也填此值 */
const val DEFAULT_DISPLAY_TYPE = "ONE_WAY_COUNTDOWN"

/**
 * 倒数日展示类型：决定大号数字取正数侧还是倒数侧，以及状态小字文案。
 * 仅用于 UI 层选数与文案，不参与 RecurrenceEngine 求值。
 */
enum class DisplayType {
    TWO_WAY_POSITIVE,   // 双向正数：正数为主，小字提示距下次
    TWO_WAY_COUNTDOWN,  // 双向倒数：倒数为主，小字提示已过
    ONE_WAY_POSITIVE,   // 单向正数：只显示正数
    ONE_WAY_COUNTDOWN,  // 单向倒数：只显示倒数
}

/** 落库字符串 → 展示类型；只认字面量，非法值回落默认，不用 enum.valueOf（R8 安全） */
fun parseDisplayType(raw: String): DisplayType = when (raw.trim().uppercase(Locale.ROOT)) {
    "TWO_WAY_POSITIVE" -> DisplayType.TWO_WAY_POSITIVE
    "TWO_WAY_COUNTDOWN" -> DisplayType.TWO_WAY_COUNTDOWN
    "ONE_WAY_POSITIVE" -> DisplayType.ONE_WAY_POSITIVE
    "ONE_WAY_COUNTDOWN" -> DisplayType.ONE_WAY_COUNTDOWN
    else -> DisplayType.ONE_WAY_COUNTDOWN
}

/** 展示类型 → 稳定落库字面量；与枚举名解耦，避免混淆后落库串变化 */
fun displayTypeLiteral(raw: String): String = when (parseDisplayType(raw)) {
    DisplayType.TWO_WAY_POSITIVE -> "TWO_WAY_POSITIVE"
    DisplayType.TWO_WAY_COUNTDOWN -> "TWO_WAY_COUNTDOWN"
    DisplayType.ONE_WAY_POSITIVE -> "ONE_WAY_POSITIVE"
    DisplayType.ONE_WAY_COUNTDOWN -> "ONE_WAY_COUNTDOWN"
}

/** 倒数日 */
@Entity(tableName = "countdowns")
data class CountdownEntity(
    @PrimaryKey val id: String,
    val title: String,
    val targetDate: String,        // yyyy-MM-dd
    val category: String,          // 生活/工作/节日/纪念日/自定义
    val tone: String,              // accent/blue/green
    val sortOrder: Int,            // 手动排序序号（拖动排序写回）
    val includeStartDay: Boolean,  // 正数日是否包含起始日（+1天）
    val remindDays: Int,           // 提前 N 天提醒，0=不提醒
    val calendarType: String = "solar", // solar=公历 / lunar=农历
    val lunarYear: Int = 0,        // 农历年（calendarType=lunar 时有效）
    val lunarMonth: Int = 0,       // 农历月 1-12
    val lunarDay: Int = 0,         // 农历日 1-30
    val lunarLeap: Boolean = false,// 是否闰月
    val note: String,
    // ---- v8：通用重复规则（全部带默认值，保护既有调用点） ----
    // 首次发生日字段已精简：起点统一用 targetDate（与旧 originDate 恒等）
    val repeatUnit: String = "NONE",   // NONE / YEAR / MONTH / DAY
    val repeatInterval: Int = 1,       // N，>=1
    val endType: String = "FOREVER",   // FOREVER / COUNT / UNTIL_DATE
    val endCount: Int = 0,             // COUNT 总次数（含首次），>0 有效；0=未设
    val endDate: String = "",          // UNTIL_DATE 截止日 yyyy-MM-dd
    val landing: String = "CLAMP",     // CLAMP / SKIP
    // ---- v9：展示类型（只影响 UI 选数与文案，不影响重复引擎） ----
    val displayType: String = DEFAULT_DISPLAY_TYPE, // 双向正数 / 双向倒数 / 单向正数 / 单向倒数
)

/** 亲密日记记录 */
@Entity(tableName = "records")
data class RecordEntity(
    @PrimaryKey val id: String,
    val date: String,              // yyyy-MM-dd
    val time: String,              // HH:mm 具体时间点
    val title: String,
    val durationMin: Int,
    val mood: String,              // 心情 key
    val method: String,            // 亲密方式，逗号分隔多选：体内/体外/避孕套/未射/自爱
    val tags: String,              // 逗号分隔
    val note: String,
    val createdAt: Long,           // 用于同日记录稳定排序（Dao ORDER BY date, createdAt）
)

/** 倒数日自定义分类（含内置分类的图标/颜色也落库，便于统一编辑） */
@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val icon: String,              // emoji 图标
    val color: String,             // #RRGGBB
    val createdAt: Long,           // 用于分类稳定排序（Dao ORDER BY createdAt）
)

/** 月经记录：endDate 为空串表示进行中；量取 少/中/多；note 复用 Crypto 加密 */
@Entity(tableName = "periods")
data class PeriodEntity(
    @PrimaryKey val id: String,
    val startDate: String,        // yyyy-MM-dd
    val endDate: String,          // yyyy-MM-dd，"" = 进行中
    val flow: String,             // 少 / 中 / 多（整段默认量）
    val note: String,             // 加密后的备注
    val createdAt: Long,          // 同日起始日稳定排序
    // v13：逐日经量，格式 "yyyy-MM-dd:少;yyyy-MM-dd:中;..."，空串表示未逐日记录
    val dailyFlows: String = "",
)

/** 标签 */
@Entity(tableName = "tags")
data class TagEntity(
    @PrimaryKey val id: String,
    val name: String,
    val color: String,             // #RRGGBB
    val createdAt: Long,           // 用于标签稳定排序（Dao ORDER BY createdAt）
)
