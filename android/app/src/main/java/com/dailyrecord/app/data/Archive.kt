package com.dailyrecord.app.data

import com.dailyrecord.app.util.Anchor
import com.dailyrecord.app.util.RecurrenceEngine
import com.dailyrecord.app.util.RepeatUnit

/**
 * 归档分类的全局定义。
 *
 * 归档分类作为一行普通 category 数据由代码幂等播种，不依赖数据库迁移：
 * - 用固定 id 识别归档分类（CategoryEntity 无 builtin 字段）；
 * - 倒数日的 category 列存的是分类 name，因此判断条目是否归档必须比对 name。
 */
object Archive {
    /** 归档分类固定 id，用于保护该行不被编辑/删除 */
    const val CATEGORY_ID = "builtin-archive"
    /** 归档分类固定名称，倒数日条目通过 category == 此值标识归档 */
    const val CATEGORY_NAME = "归档"
    /** 归档分类图标 key（Material Icons Outlined.MenuBook） */
    const val ICON_KEY = "book"
    /** 归档分类颜色（雾灰蓝） */
    const val COLOR = "#8E9AAF"
}

/** 倒数日条目是否已归档：category 存名称字符串，必须比对 name 而非 id */
fun CountdownEntity.isArchived(): Boolean = category == Archive.CATEGORY_NAME

/** 分类行是否为归档分类：只能通过固定 id 判定 */
fun CategoryEntity.isArchiveCategory(): Boolean = id == Archive.CATEGORY_ID

/**
 * 统一的「用户看到的已结束」判定，供自动归档等场景使用。
 *
 * 不能直接用 Anchor.ended：
 * - 一次性过期项 ended=false，但默认 ONE_WAY_COUNTDOWN 的 UI 明确显示「已结束」；
 * - 无效日期项 ended=true，但 UI 显示「—」，不应被归档。
 *
 * 双向展示类型下一次性过期显示的是正数侧回顾，不算结束；
 * 仅重复规则耗尽（repeatUnit != NONE）才算结束。ONE_WAY_POSITIVE 永不结束。
 */
fun isUiEnded(e: CountdownEntity, a: Anchor): Boolean {
    if (!a.valid || a.isToday || a.remainingDays != null) return false
    return when (parseDisplayType(e.displayType)) {
        DisplayType.ONE_WAY_POSITIVE -> false
        DisplayType.ONE_WAY_COUNTDOWN -> true
        DisplayType.TWO_WAY_COUNTDOWN, DisplayType.TWO_WAY_POSITIVE ->
            RecurrenceEngine.parseRepeatUnit(e.repeatUnit) != RepeatUnit.NONE
    }
}
