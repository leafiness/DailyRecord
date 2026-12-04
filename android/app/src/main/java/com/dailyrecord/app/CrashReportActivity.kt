package com.dailyrecord.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView

/**
 * 崩溃报告页（纯原生 View，不依赖 Compose——Compose 本身可能就是崩溃源）。
 * 全屏展示堆栈 + 一键复制/分享，用户可通过微信等把内容发给开发者，无需 USB/通知权限。
 */
class CrashReportActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trace = intent.getStringExtra(EXTRA_TRACE) ?: "无堆栈信息"

        val title = TextView(this).apply {
            text = "应用崩溃报告\n请点击下方按钮，把内容发送给开发者"
            setPadding(48, 64, 48, 24)
            setTextSize(16f)
            setTextColor(0xFFCC3300.toInt())
        }
        val body = TextView(this).apply {
            text = trace
            setTextSize(11f)
            setTextColor(0xFF333333.toInt())
            setPadding(48, 24, 48, 48)
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(body) }
        val share = Button(this).apply {
            text = "复制 / 分享崩溃日志"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, trace)
                    putExtra(Intent.EXTRA_TITLE, "日常记录崩溃日志")
                }
                startActivity(Intent.createChooser(intent, "分享崩溃日志"))
            }
        }
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(title)
            addView(scroll, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(share, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(48, 8, 48, 48) })
        }
        setContentView(container)
    }

    companion object {
        const val EXTRA_TRACE = "trace"

        fun start(context: android.content.Context, trace: String) {
            context.startActivity(
                Intent(context, CrashReportActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra(EXTRA_TRACE, trace.take(18000))
            )
        }
    }
}
