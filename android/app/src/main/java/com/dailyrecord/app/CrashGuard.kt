package com.dailyrecord.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Looper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃捕获：任何未捕获异常 →
 * 1. 完整堆栈写入应用外部私有目录 crash-log.txt
 * 2. 主线程崩溃：启动 CrashReportActivity 全屏显示堆栈（保活主线程消息循环），并弹高优通知
 * 3. 处理完交还系统默认处理器
 */
object CrashGuard {

    private const val CHANNEL_ID = "crash_report"
    private const val MAX_STACK_CHARS = 3800

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val text = buildString {
                    append("日常记录 crash ")
                    append(SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date()))
                    append('\n').append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                    append(" · Android ").append(Build.VERSION.RELEASE)
                    append(" (API ").append(Build.VERSION.SDK_INT).append(")\n\n")
                    append(android.util.Log.getStackTraceString(error))
                }
                // 1) 落盘（外部私有目录，无需存储权限）
                runCatching {
                    appContext.getExternalFilesDir(null)?.let { dir ->
                        File(dir, "crash-log.txt").writeText(text)
                    }
                }
                // 2) 通知（可能因未授权被静默丢弃，仅作辅助）
                runCatching { notifyCrash(appContext, text) }
                // 3) 主线程崩溃：拉起全屏报告页并保活消息循环，确保用户看得到、发得出
                if (thread == Looper.getMainLooper().thread) {
                    runCatching { CrashReportActivity.start(appContext, text) }
                    // 保活主线程：不立即交还系统处理（否则进程死亡、报告页闪没），进入新消息循环
                    while (true) {
                        try {
                            Looper.loop()
                        } catch (t: Throwable) {
                            t.printStackTrace()
                        }
                    }
                } else {
                    previous?.uncaughtException(thread, error)
                }
            } catch (_: Throwable) {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    private fun notifyCrash(context: Context, text: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "崩溃报告", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val bigText = if (text.length > MAX_STACK_CHARS) text.take(MAX_STACK_CHARS) + "\n…(完整日志已存 crash-log.txt)" else text
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("App 崩溃报告（截图发给开发者）")
            .setStyle(Notification.BigTextStyle().bigText(bigText))
            .setAutoCancel(true)
            .build()
        nm.notify(90001, notification)
    }
}
