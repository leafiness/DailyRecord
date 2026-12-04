package com.dailyrecord.app

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 启动里程碑日志：每个启动阶段追加一行时间戳。
 * 用途：当闪退没有 Java 堆栈（原生 abort / 极早期崩溃 / ContentProvider 阶段崩溃）时，
 * 下次启动通过「上次日志未走完」判断异常，直接把里程碑进度展示给用户回传。
 *
 * 时序：attachBaseContext 里先 consumePendingReport()（读走并清掉上次日志），再开始记录本次。
 */
object BootLog {

    private const val FILE = "boot-log.txt"
    private const val PHASE_RESUMED = "activity.onResume"
    private const val DONE_MARK = "BOOT_OK"

    @Volatile
    private var dir: File? = null

    @Volatile
    private var okMarked = false

    @Volatile
    private var pendingReport: String? = null

    /** 尽早调用（Application.attachBaseContext）以确定日志目录 */
    fun init(context: Context) {
        runCatching { dir = context.getExternalFilesDir(null) }
    }

    /**
     * 在开始记录本次启动前调用：若上次日志未走到 activity.onResume（也未 BOOT_OK），
     * 判定为「疑似无堆栈闪退」，返回格式化报告文本并清空日志重新记录。
     */
    fun consumePendingReport(): String? {
        val d = dir ?: return null
        val report = runCatching {
            val f = File(d, FILE)
            if (!f.exists()) return null
            val text = f.readText()
            val reachedResumed = text.contains(PHASE_RESUMED) || text.contains(DONE_MARK)
            f.delete()
            if (reachedResumed || text.isBlank()) null
            else buildString {
                append("疑似闪退诊断（上次启动未完成，且未捕获到 Java 异常）\n")
                append("可能是原生层/极早期崩溃，以下是崩溃前走到的启动里程碑：\n\n")
                append(text)
            }
        }.getOrNull()
        pendingReport = report
        return report
    }

    /** consumePendingReport 的结果（供 onCreate 阶段再次取用） */
    fun pending(): String? = pendingReport

    /** 记录一个启动里程碑（绝不抛异常） */
    fun mark(phase: String) {
        val d = dir ?: return
        runCatching {
            val ts = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.CHINA).format(Date())
            File(d, FILE).appendText("$ts  $phase\n")
        }
    }

    /** 正常启动完成时清理标记（下次不误报），每个进程只记一次 */
    fun bootOk() {
        if (okMarked) return
        okMarked = true
        mark(DONE_MARK)
    }
}
