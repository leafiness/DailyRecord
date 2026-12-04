package com.dailyrecord.app.util

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** 系统生物识别（指纹 / 面容）解锁封装 */
object BiometricAuth {

    /** 设备是否已录入可用的生物特征 */
    fun available(context: Context): Boolean = try {
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
    } catch (e: Exception) {
        false
    }

    /**
     * 拉起系统指纹验证。
     * onSuccess 验证通过；onFallback 用户点「使用密码」；onError 识别失败或其他错误。
     */
    fun authenticate(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onFallback: () -> Unit,
        onError: (String) -> Unit,
        onSystemCancel: () -> Unit = {},
    ) {
        if (!available(activity)) {
            onError("本机未录入指纹，请先用密码解锁")
            onFallback()
            return
        }
        // BiometricPrompt 要求 Activity 已 RESUMED，否则会静默失败、系统弹窗不出现
        if (!activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            onError("界面尚未就绪，请稍后重试或使用密码")
            onFallback()
            return
        }
        try {
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    ContextCompat.getMainExecutor(activity).execute { onSuccess() }
                }

                override fun onAuthenticationFailed() {
                    // 识别到但未匹配，系统弹窗仍会保留，这里只更新提示文字
                    ContextCompat.getMainExecutor(activity).execute { onError("指纹未识别，请重试") }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    ContextCompat.getMainExecutor(activity).execute {
                        when {
                            // 用户主动点「使用密码」或取消：直接回落
                            errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                                errorCode == BiometricPrompt.ERROR_USER_CANCELED -> onFallback()
                            // ERROR_CANCELED：系统把弹窗收掉了（常见于从后台回来窗口尚未稳定），
                            // 不应直接判为用户放弃，交给调用方决定是否自动重试一次。
                            errorCode == BiometricPrompt.ERROR_CANCELED -> onSystemCancel()
                            errorCode == BiometricPrompt.ERROR_TIMEOUT -> {
                                onError("验证超时，请用密码解锁或点击指纹图标重试")
                                onFallback()
                            }
                            // 锁定/硬件等错误：提示原因并回落密码，避免用户卡在指纹界面
                            else -> {
                                onError(errString.toString())
                                onFallback()
                            }
                        }
                    }
                }
            }
            val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("指纹解锁")
                .setSubtitle("验证指纹以打开「日常记录」")
                .setNegativeButtonText("使用密码")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                .build()
            prompt.authenticate(info)
        } catch (e: Exception) {
            onError("无法调用系统指纹，请改用密码")
            onFallback()
        }
    }
}
