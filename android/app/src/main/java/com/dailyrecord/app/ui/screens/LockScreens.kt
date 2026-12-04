package com.dailyrecord.app.ui.screens
import com.dailyrecord.app.ui.noRippleClickable

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.coroutineScope
import kotlinx.coroutines.launch
import com.dailyrecord.app.AppViewModel
import com.dailyrecord.app.ui.*
import com.dailyrecord.app.util.BiometricAuth

/**
 * 应用锁遮罩：冷启动 / 从后台返回时全屏覆盖，验证通过才移除。
 * 独立于导航栈，不受 NavHost startDestination 只生效一次的限制。
 * 支持系统指纹（ biometric ）与 4 位密码两种解锁方式，指纹不可用或用户主动切换时回落密码。
 */
@Composable
fun LockOverlay(vm: AppViewModel) {
    val settings by vm.settings.collectAsState()
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var showForgot by remember { mutableStateOf(false) }
    var usePin by remember { mutableStateOf(false) }
    // 本次锁定会话是否已拉起过系统指纹。LockOverlay 每次重新进入（重新上锁）都会重置。
    var biometricLaunched by remember { mutableStateOf(false) }
    // 系统把弹窗取消（ERROR_CANCELED）时，自动重试一次；用户主动放弃则不重试。
    var autoRetryUsed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val t = LocalTokens.current
    val bg = if (LocalDark.current) Color(0xFF0C1120) else Color(0xFFF7F9FF)
    val biometricMode = settings.lockMethod == "biometric" && vm.canUseBiometric()
    val showKeypad = !biometricMode || usePin

    fun submit() {
        if (input == settings.lockPin) {
            error = ""
            input = ""
            vm.unlock()
        } else {
            error = "密码不正确，请重试"
            input = ""
        }
    }

    fun startBiometric(auto: Boolean) {
        val activity = context as? FragmentActivity
        if (activity == null) {
            usePin = true
            error = "当前环境无法调起系统指纹，请使用密码解锁"
            return
        }
        biometricLaunched = true
        if (auto) error = ""
        BiometricAuth.authenticate(
            activity,
            onSuccess = { error = ""; input = ""; vm.unlock() },
            // 回落时保留 onError 已写入的原因提示（如「本机未录入指纹」），让用户知道为何要输密码
            onFallback = { usePin = true; if (error.isBlank()) error = "已切换为密码解锁" },
            onError = { error = it },
            onSystemCancel = {
                if (auto && !autoRetryUsed && !usePin) {
                    autoRetryUsed = true
                    error = ""
                    // 从后台回来窗口还没稳定时系统会把弹窗收掉，等界面稳定后自动重试一次
                    scope.launch {
                        kotlinx.coroutines.delay(700)
                        if (!usePin && lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                            startBiometric(auto = false)
                        }
                    }
                } else {
                    usePin = true
                    error = "指纹验证已取消，请使用密码或点击指纹图标重试"
                }
            },
        )
    }

    // 锁定时屏蔽返回键，避免误退出或操作到被遮挡的页面
    BackHandler(enabled = true) {}

    // 必须在 Activity RESUMED 且窗口稳定后才能调起 BiometricPrompt。
    // 从后台返回时锁屏先于 onResume 组合，立刻调用会被系统直接取消。
    DisposableEffect(lifecycleOwner, biometricMode) {
        val shouldAuto = { biometricMode && !biometricLaunched && !usePin }
        var pending: kotlinx.coroutines.Job? = null
        fun schedule() {
            pending?.cancel()
            pending = lifecycleOwner.lifecycle.coroutineScope.launch {
                kotlinx.coroutines.delay(400)
                if (shouldAuto() && lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                    startBiometric(auto = true)
                }
            }
        }
        val observer = object : androidx.lifecycle.LifecycleEventObserver {
            override fun onStateChanged(source: androidx.lifecycle.LifecycleOwner, event: androidx.lifecycle.Lifecycle.Event) {
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && shouldAuto()) schedule()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && shouldAuto()) schedule()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            pending?.cancel()
        }
    }

    Box(Modifier.fillMaxSize().background(bg), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("欢迎回来", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = t.Text)
            Spacer(Modifier.height(6.dp))
            Text(
                if (showKeypad) "输入 4 位密码，守护你的私密时光" else "验证指纹，守护你的私密时光",
                fontSize = 12.sp, color = t.TextSecondary,
            )
            Spacer(Modifier.height(26.dp))

            if (showKeypad) {
                // 密码点
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    repeat(4) { i ->
                        Box(
                            Modifier.size(13.dp).background(
                                if (i < input.length) t.Accent else t.TextSecondary.copy(alpha = 0.42f),
                                RoundedCornerShape(50),
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    if (error.isNotBlank()) error else " ",
                    fontSize = 11.sp,
                    color = if (error.isNotBlank()) t.Danger else Color.Transparent,
                )
                // 设了指纹但设备不可用：已直接回落密码，给出明确提示
                if (settings.lockMethod == "biometric" && !vm.canUseBiometric()) {
                    Spacer(Modifier.height(4.dp))
                    Text("本机未录入指纹或不支持生物识别，已改用密码解锁",
                        fontSize = 11.sp, color = t.TextSecondary, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(18.dp))

                // 数字键盘
                val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "忘记密码", "0", "删除")
                keys.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.padding(vertical = 7.dp)) {
                        row.forEach { k ->
                            when (k) {
                                "忘记密码" -> Box(Modifier.size(58.dp).noRippleClickable { showForgot = true }, contentAlignment = Alignment.Center) {
                                    Text(k, fontSize = 11.sp, color = t.TextSecondary, textAlign = TextAlign.Center)
                                }
                                "删除" -> Box(
                                    Modifier.size(58.dp).noRippleClickable { if (input.isNotEmpty()) { input = input.dropLast(1); error = "" } },
                                    contentAlignment = Alignment.Center,
                                ) { Text("⌫", fontSize = 21.sp, color = t.TextSecondary) }
                                else -> Box(
                                    Modifier.size(58.dp)
                                        .background(t.Glass.copy(alpha = if (LocalDark.current) 0.09f else 0.75f), RoundedCornerShape(50))
                                        .border(1.dp, t.GlassStroke.copy(alpha = if (LocalDark.current) 0.18f else 0.8f), RoundedCornerShape(50))
                                        .noRippleClickable {
                                            if (input.length < 4) {
                                                input += k
                                                error = ""
                                                if (input.length == 4) submit()
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) { Text(k, fontSize = 21.sp, fontWeight = FontWeight.Medium, color = t.Text) }
                            }
                        }
                    }
                }
                if (biometricMode) {
                    Spacer(Modifier.height(12.dp))
                    Text("改用指纹解锁", fontSize = 12.5.sp, color = t.Accent,
                        modifier = Modifier.noRippleClickable { usePin = false; error = ""; startBiometric(auto = false) })
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier.size(96.dp)
                        .background(t.Accent.copy(alpha = 0.14f), RoundedCornerShape(50))
                        .border(1.dp, t.Accent.copy(alpha = 0.28f), RoundedCornerShape(50))
                        .noRippleClickable { startBiometric(auto = false) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = "指纹解锁", tint = t.Accent, modifier = Modifier.size(46.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text("正在调起系统指纹验证，若未弹出可点击上方图标重试", fontSize = 12.sp, color = t.TextSecondary)
                Spacer(Modifier.height(10.dp))
                Text(
                    if (error.isNotBlank()) error else " ",
                    fontSize = 11.sp,
                    color = if (error.isNotBlank()) t.Danger else Color.Transparent,
                )
                Spacer(Modifier.height(16.dp))
                Text("使用密码解锁", fontSize = 12.5.sp, color = t.Accent,
                    modifier = Modifier.noRippleClickable { usePin = true; error = "" })
            }

        }

        if (showForgot) {
            GlassDialog("忘记密码", onDismiss = { showForgot = false }) {
                Text(
                    "应用锁密码只保存在本机，无法找回。若确实忘记，只能通过系统设置清除应用数据重置（会同时删除本地记录）。",
                    fontSize = 13.sp,
                    color = LocalTokens.current.Text,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(14.dp))
                PrimaryButton("我知道了") { showForgot = false }
            }
        }
    }
}
