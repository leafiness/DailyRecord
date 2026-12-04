package com.dailyrecord.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.dailyrecord.app.ui.AppRoot
import com.dailyrecord.app.util.Notifier
import com.dailyrecord.app.util.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 全新原生入口：纯 Kotlin + Compose，无 WebView。继承 FragmentActivity 以支持系统指纹验证 */
class MainActivity : FragmentActivity() {

    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        BootLog.mark("activity.onCreate.start")
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2001)
        }
        // 冷启动时清理已缓存的更新包（安装成功或取消后不再保留）；跳过正在下载的任务
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { UpdateManager(this@MainActivity).cleanupCachedApks() }
        }
        setContent { AppRoot(vm) }
        BootLog.mark("activity.setContent.done")
        // 通知点击冷启动：读取携带的倒数日 id，请求跳转详情页
        handleReminderIntent(intent)
        BootLog.mark("activity.onCreate.end")
    }

    /** 通知点击时把目标 id 交给 VM，由 AppRoot 消费后导航 */
    private fun handleReminderIntent(intent: android.content.Intent?) {
        val id = intent?.getStringExtra(Notifier.EXTRA_COUNTDOWN_ID)
        if (!id.isNullOrBlank()) {
            vm.requestOpenDetail(id)
            intent.removeExtra(Notifier.EXTRA_COUNTDOWN_ID)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // singleTask 下 App 已在前台时点击通知走这里
        setIntent(intent)
        handleReminderIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        BootLog.mark("activity.onStart")
        // 回到前台：取消尚未到期的后台加锁计时
        vm.onAppToForeground()
    }

    override fun onResume() {
        super.onResume()
        // 走到这里说明本次启动健康（界面已就绪），清除「疑似闪退」标记
        BootLog.bootOk()
    }

    /**
     * 退到后台：按用户设置的延时上锁（0=立即）。
     * 页面配置变化（旋转等）由 configChanges 声明接管，不会触发 onStop，因此不会误锁。
     */
    override fun onStop() {
        super.onStop()
        if (!isFinishing) vm.onAppToBackground()
    }
}
