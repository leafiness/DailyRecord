plugins {
    // v2.15.0：升级工具链引入 haze 2.2.0 haze-glass（真折射玻璃，替代 Kyant0 backdrop）。
    // haze-glass 底层用 RuntimeShader(AGSL)+RenderEffect，绕开 Kyant0 那套 GraphicsContext
    // 离屏合成（此前设备 native 崩溃点）。版本对齐 haze 官方 sample：
    // AGP 9.5.3 / Kotlin 2.4.21 / Compose compiler 2.4.21 / Compose BOM 2026.12.00。
    // Room 注解处理从 KSP 改为 KAPT（KSP 2.4.x 尚未发布到仓库，KAPT 兼容 Kotlin 2.4.21）。
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.kotlin.kapt") version "2.4.21" apply false
}
