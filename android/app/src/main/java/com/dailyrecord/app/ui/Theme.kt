package com.dailyrecord.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Glass 2.0 颜色令牌（浅/深），移植自设计稿 daily-record-glass-2.0.html */
data class Tokens(
    val Accent: Color,
    val AccentStrong: Color,
    val AccentSoft: Color,
    val Secondary: Color,
    val Positive: Color,
    val Danger: Color,
    val Warning: Color,
    val Background: Color,
    val Glow1: Color,
    val Glow2: Color,
    val Glow3: Color,
    val Text: Color,
    val TextSecondary: Color,
    val Divider: Color,
    val Glass: Color,
    val GlassStrong: Color,
    val GlassStroke: Color,
    val GlassBar: Color,
)

val LightTokens = Tokens(
    Accent = Color(0xFF4F6BED), AccentStrong = Color(0xFF3B52C4), AccentSoft = Color(0x1F4F6BED),
    Secondary = Color(0xFF6C8BF2), Positive = Color(0xFF2E9C8E), Danger = Color(0xFFD1566E), Warning = Color(0xFFC8871F),
    Background = Color(0xFFEEF2FA),
    Glow1 = Color(0x3D4F6BED), Glow2 = Color(0x2E45B3D6), Glow3 = Color(0x2E7C8FE8),
    Text = Color(0xFF222A3E), TextSecondary = Color(0xFF717D94), Divider = Color(0x1728375A),
    Glass = Color(0x94FFFFFF.toInt()), GlassStrong = Color(0xCCFFFFFF.toInt()),
    GlassStroke = Color(0xE0FFFFFF.toInt()), GlassBar = Color(0xB8F8FAFF.toInt()),
)

val DarkTokens = Tokens(
    Accent = Color(0xFF8FA4FF), AccentStrong = Color(0xFFB9C6FF), AccentSoft = Color(0x298FA4FF),
    Secondary = Color(0xFFA7BCFF), Positive = Color(0xFF6BD8C8), Danger = Color(0xFFE5738C), Warning = Color(0xFFF0BE67),
    Background = Color(0xFF131823),
    Glow1 = Color(0x424F6BED), Glow2 = Color(0x3345B3D6), Glow3 = Color(0x297C8FE8),
    Text = Color(0xFFEDF1FB), TextSecondary = Color(0xFF9BA7C0), Divider = Color(0x1AFFFFFF),
    Glass = Color(0x11FFFFFF.toInt()), GlassStrong = Color(0x1CFFFFFF.toInt()),
    GlassStroke = Color(0x26FFFFFF.toInt()), GlassBar = Color(0xBD131823.toInt()),
)

/**
 * 晶透磨砂色板：只替换背景与卡片材质色，文字/强调色/图标色全部继承经典色板，
 * 保证两套材质除了底板以外，各页面的字、图标大小与颜色完全一致。
 * 用户在设置里显式选过的主题色仍然生效。
 */
val CouiLightTokens = LightTokens.copy(
    Background = Coui.LIGHT_BG,
    Glow1 = Color.Transparent, Glow2 = Color.Transparent, Glow3 = Color.Transparent,
    Divider = Coui.LIGHT_DIVIDER,
    Glass = Coui.LIGHT_CARD, GlassStrong = Coui.LIGHT_CARD,
    GlassStroke = Coui.LIGHT_DIVIDER, GlassBar = Coui.LIGHT_CARD,
)

val CouiDarkTokens = DarkTokens.copy(
    Background = Coui.DARK_BG,
    Glow1 = Color.Transparent, Glow2 = Color.Transparent, Glow3 = Color.Transparent,
    Divider = Coui.DARK_DIVIDER,
    Glass = Coui.DARK_CARD, GlassStrong = Coui.DARK_CARD,
    GlassStroke = Coui.DARK_NAV_EDGE, GlassBar = Coui.DARK_CARD,
)

val LocalTokens = staticCompositionLocalOf { LightTokens }
val LocalDark = staticCompositionLocalOf { false }

/** 静态尺寸令牌 */
object Sp {
    val Card = 22.dp
    val Control = 14.dp
    val TabSpace = 88.dp
    val TopBar = 56.dp
    /** 列表条目之间的统一间距（倒数日列表 / 日记记录列表共用） */
    val ListGap = 12.dp
    /** 二级/三级页面内容区左右内边距 */
    val PagePadding = 16.dp
    /** 顶部栏与首个内容区块之间的间距 */
    val PageTop = 12.dp
    /** 非 Tab 页面内容底部留白 */
    val PageBottom = 24.dp
    /** 页面内区块之间的统一间距 */
    val BlockGap = 14.dp
}

/** 从 #RRGGBB 解析强调色（空串用默认） */
private fun parseAccent(raw: String, dark: Boolean, fallback: Color): Color {
    if (raw.isBlank()) return fallback
    return try {
        val hex = raw.trim().removePrefix("#")
        if (hex.length == 6) Color(("FF" + hex.uppercase()).toLong(16)) else fallback
    } catch (e: Exception) { fallback }
}

@Composable
fun DailyRecordTheme(
    themeMode: String = "dark",
    accentColor: String = "",
    uiMaterial: String = MATERIAL_CLASSIC,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = themeMode == "dark" || (themeMode == "follow_system" && systemDark)
    val coui = uiMaterial == MATERIAL_CRYSTAL
    val base = when {
        coui && dark -> CouiDarkTokens
        coui -> CouiLightTokens
        dark -> DarkTokens
        else -> LightTokens
    }
    // 两种材质共用同一默认强调色；显式选色继续尊重用户选择
    val accent = parseAccent(accentColor, dark, base.Accent)

    val a by animateColorAsState(accent, tween(200), label = "accent")
    val aStrong by animateColorAsState(if (dark) accent.copy(alpha = 1f) else accent, tween(200), label = "aStrong")
    val tokens = base.copy(Accent = a, AccentStrong = aStrong, AccentSoft = accent.copy(alpha = if (dark) 0.20f else 0.12f))

    val colors = if (dark) darkColorScheme(
        primary = tokens.Accent, onPrimary = Color.White,
        background = tokens.Background, onBackground = tokens.Text,
        surface = if (coui) tokens.Glass else Color(0xFF1A2130), onSurface = tokens.Text,
        error = tokens.Danger,
    ) else lightColorScheme(
        primary = tokens.Accent, onPrimary = Color.White,
        background = tokens.Background, onBackground = tokens.Text,
        surface = tokens.Glass, onSurface = tokens.Text,
        error = tokens.Danger,
    )

    CompositionLocalProvider(
        LocalTokens provides tokens,
        LocalDark provides dark,
        LocalUiMaterial provides uiMaterial,
    ) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}
