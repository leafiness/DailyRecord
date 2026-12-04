package com.dailyrecord.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.dailyrecord.app.R
import com.dailyrecord.app.data.CountdownEntity
import com.dailyrecord.app.data.isArchived
import java.time.LocalDate

/** 倒数日提醒通知（冷启动检查：当天距下次发生日 <= 提醒天数时提示） */
object Notifier {
    private const val CHANNEL = "countdown_reminder"
    /** 通知点击携带的倒数日 id，MainActivity 读取后请求跳转详情页 */
    const val EXTRA_COUNTDOWN_ID = "countdown_reminder_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "倒数日提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "重要日子的提前提醒"
                    },
                )
            }
        }
    }

    /**
     * 统一走 [RecurrenceEngine.anchorFor] 取下次发生日，杜绝「列表显示下次 A、提醒仍按 targetDate B」的分裂。
     * 终止归档项（ended）、无效日期项不提醒；今天正好是发生日显示「就是今天」。
     */
    /** 筛出到期的提醒项（距下次发生日 <= 提醒天数），通知与应用内弹窗共用同一口径 */
    fun dueItems(items: List<CountdownEntity>, today: LocalDate): List<CountdownEntity> {
        return items.filter { item ->
            // 归档项不提醒：系统通知与应用内弹窗共用 dueItems，一处过滤覆盖两端
            if (item.isArchived()) return@filter false
            if (item.remindDays <= 0) return@filter false
            val anchor = RecurrenceEngine.anchorFor(item, today)
            if (!anchor.valid || anchor.ended) return@filter false
            val days = anchor.remainingDays ?: return@filter false
            days in 0..item.remindDays
        }
    }

    fun checkAndNotify(context: Context, items: List<CountdownEntity>) {
        ensureChannel(context)
        val today = LocalDate.now()
        val anchors = items.associateWith { RecurrenceEngine.anchorFor(it, today) }
        val due = dueItems(items, today)
        if (due.isEmpty()) return
        val nm = context.getSystemService(NotificationManager::class.java)
        due.take(3).forEachIndexed { idx, item ->
            val anchor = anchors.getValue(item)
            val text = if (anchor.isToday) {
                "${item.title} 就是今天"
            } else {
                "${item.title} 还有 ${anchor.remainingDays ?: 0} 天"
            }
            // 点击通知打开 App 并跳转到该倒数日详情页（MainActivity 为 singleTask，extra 带 id）
            val openIntent = Intent(context, com.dailyrecord.app.MainActivity::class.java).apply {
                putExtra(EXTRA_COUNTDOWN_ID, item.id)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context, 200 + idx, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("倒数日提醒")
                .setContentText(text)
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .build()
            nm.notify(100 + idx, n)
        }
    }
}
