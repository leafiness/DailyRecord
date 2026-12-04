package com.dailyrecord.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** 材质档位：classic=经典毛玻璃（v2.9.1 双层渐变），crystal=晶透磨砂（CarOne / COUI 车机风格） */
const val MATERIAL_CLASSIC = "classic"
const val MATERIAL_CRYSTAL = "crystal"

/** 当前材质，由 DailyRecordTheme 从设置下发 */
val LocalUiMaterial = staticCompositionLocalOf { MATERIAL_CLASSIC }

/** 是否处于 CarOne / COUI 还原风格 */
@Composable
fun isCouiMaterial(): Boolean = LocalUiMaterial.current == MATERIAL_CRYSTAL

/**
 * CarOne（taksssss/carone）Ui.kt 中的 COUI 尺寸与色板常量。
 * 只取样式层参数，不引入其的车机业务代码；数值与参考仓库保持一致。
 */
object Coui {
    /** 卡片圆角 28dp（coui_round_corner_xxxl） */
    const val CARD_RADIUS_DP = 28f

    /** 列表行高 56dp */
    const val ROW_HEIGHT_DP = 56

    /** 页面左右边距 18dp */
    const val PAGE_MARGIN_DP = 18

    /** 悬浮底栏高 66dp（与经典毛玻璃底栏持平） */
    const val NAV_HEIGHT_DP = 66

    /** 底栏宽 / 屏宽（加宽，贴近经典底栏左右边距） */
    const val NAV_WIDTH_RATIO = 0.86f

    /** 四个 item 各 ≥68dp + 两侧 12dp */
    const val NAV_MIN_WIDTH_DP = 296

    /** 窄屏兜底留白 */
    const val NAV_MIN_MARGIN_DP = 20

    /** 胶囊底边到导航条上沿 12dp（与经典毛玻璃底栏留白一致） */
    const val NAV_BOTTOM_DP = 12

    /** 全胶囊圆角 */
    const val NAV_RADIUS_DP = NAV_HEIGHT_DP / 2f

    /** 投影高度 8dp；上内边距至少 14dp，避免顶边投影被裁 */
    const val NAV_ELEVATION_DP = 8
    const val NAV_SHADOW_ROOM_DP = 14

    /** COUI 磨砂默认半径 20dp、提饱和 1.6（底栏磨砂参数，界面其余部分为实色） */
    const val FROST_BLUR_DP = 20f
    const val FROST_SATURATION = 1.6f

    /** 品牌红：亮暗同值，不跟随壁纸 */
    val BRAND_RED = Color(0xFFF50514)

    val LIGHT_BG = Color(0xFFF1F2F4)
    val LIGHT_CARD = Color(0xFFFFFFFF)
    val LIGHT_TEXT = Color(0xFF0B0B0C)
    val LIGHT_TEXT_SECONDARY = Color(0xFF797A7D)
    val LIGHT_DIVIDER = Color(0xFFE7E8EA)
    val LIGHT_TRACK_OFF = Color(0xFFD9DADC)

    val DARK_BG = Color(0xFF121212)
    val DARK_CARD = Color(0xFF1A1A1A)
    val DARK_TEXT = Color(0xFFFFFFFF)
    val DARK_TEXT_SECONDARY = Color(0xFF8C8C8C)
    val DARK_DIVIDER = Color(0xFF2A2A2A)
    val DARK_TRACK_OFF = Color(0xFF3A3A3A)
    val DARK_NAV_EDGE = Color(0xFF2E2E2E)
}

/** COUI 下取实色（参考仓库卡片是纯白/深灰实色，不是半透明玻璃）；经典材质保留原透明系数 */
@Composable
fun couiFill(alpha: Float): Color {
    val t = LocalTokens.current
    return if (isCouiMaterial()) t.Glass else t.Glass.copy(alpha = alpha)
}

/** COUI 下取描边实色 */
@Composable
fun couiStroke(alpha: Float): Color {
    val t = LocalTokens.current
    return if (isCouiMaterial()) t.GlassStroke else t.GlassStroke.copy(alpha = alpha)
}
