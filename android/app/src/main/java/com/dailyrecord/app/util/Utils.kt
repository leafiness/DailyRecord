package com.dailyrecord.app.util

import android.content.Context
import android.provider.Settings
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 设备唯一标识（Android ID），作为本地加密密钥派生材料 */
fun deviceId(context: Context): String {
    return try {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown-device"
    } catch (e: Exception) {
        "unknown-device"
    }
}

fun todayISO(): String = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)

/**
 * 宽松解析日期：兼容 yyyy-MM-dd / yyyy-M-d / yyyy/M/d / yyyy年M月d日。
 * 老版本手输或历史数据可能非补零，LocalDate.parse 会失败，这里统一兜底。
 */
fun parseDateLoose(raw: String): LocalDate? {
    val s = raw.trim()
    val nums = Regex("(\\d{4})\\D+(\\d{1,2})\\D+(\\d{1,2})").find(s)?.destructured
    if (nums != null) {
        return try {
            val (y, m, d) = nums
            LocalDate.of(y.toInt(), m.toInt(), d.toInt())
        } catch (e: Exception) { null }
    }
    return try { LocalDate.parse(s) } catch (e: Exception) { null }
}

fun formatDateCN(iso: String): String {
    val d = parseDateLoose(iso) ?: return iso
    return "${d.year}年${d.monthValue}月${d.dayOfMonth}日"
}

fun weekdayCN(iso: String): String {
    val d = parseDateLoose(iso) ?: return ""
    return when (d.dayOfWeek.value) {
        1 -> "星期一"; 2 -> "星期二"; 3 -> "星期三"; 4 -> "星期四"
        5 -> "星期五"; 6 -> "星期六"; else -> "星期日"
    }
}
