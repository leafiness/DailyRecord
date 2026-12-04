package com.dailyrecord.app

import android.app.Application
import android.content.Context

/** 全局 Application：安装崩溃捕获 + 启动里程碑日志（保留为长期防护，用户选择材质不再被强制重置） */
class DailyRecordApp : Application() {

    override fun attachBaseContext(base: Context) {
        BootLog.init(base)
        // 先读走并清掉上次的里程碑日志（若上次未走完 = 疑似无堆栈闪退）
        BootLog.consumePendingReport()
        BootLog.mark("app.attachBaseContext")
        super.attachBaseContext(base)
    }

    override fun onCreate() {
        BootLog.mark("app.onCreate.start")
        super.onCreate()
        // v2.16.0：材质统一为毛玻璃，已移除 haze/AGSL 折射链与 LiquidGlassGuard 自愈开关
        CrashGuard.install(this)
        BootLog.mark("crashguard.installed")
        // 上次启动未走完（疑似原生 abort / 极早期崩溃）→ 直接展示里程碑诊断报告
        BootLog.pending()?.let { report ->
            runCatching { CrashReportActivity.start(this, report) }
        }
        BootLog.mark("app.onCreate.end")
    }
}
