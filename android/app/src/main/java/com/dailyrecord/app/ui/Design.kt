package com.dailyrecord.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailyrecord.app.data.Archive

/**
 * 内置图标库：与设置页统一为 Material 线性图标。
 * key 存入数据库；同时兼容旧 emoji 值的映射。
 */
val CATEGORY_ICONS: List<Pair<String, ImageVector>> = listOf(
    "favorite" to Icons.Outlined.Favorite,
    "home" to Icons.Outlined.Home,
    "work" to Icons.Outlined.Work,
    "celebration" to Icons.Outlined.Celebration,
    "cake" to Icons.Outlined.Cake,
    "gift" to Icons.Outlined.CardGiftcard,
    "diamond" to Icons.Outlined.Diamond,
    "flower" to Icons.Outlined.LocalFlorist,
    "flight" to Icons.Outlined.Flight,
    "school" to Icons.Outlined.School,
    "star" to Icons.Outlined.Star,
    "waves" to Icons.Outlined.Waves,
    "sun" to Icons.Outlined.WbSunny,
    "moon" to Icons.Outlined.NightsStay,
    "pet" to Icons.Outlined.Pets,
    "coffee" to Icons.Outlined.LocalCafe,
    "music" to Icons.Outlined.MusicNote,
    "camera" to Icons.Outlined.PhotoCamera,
    "balloon" to Icons.Outlined.AutoAwesome,
    "book" to Icons.Outlined.MenuBook,
    "fitness" to Icons.Outlined.FitnessCenter,
    "game" to Icons.Outlined.SportsEsports,
    "car" to Icons.Outlined.DirectionsCar,
    "travel" to Icons.Outlined.Luggage,
    "heart" to Icons.Outlined.FavoriteBorder,
    "smile" to Icons.Outlined.SentimentSatisfied,
    "lightning" to Icons.Outlined.Bolt,
    "crown" to Icons.Outlined.WorkspacePremium,
    "candle" to Icons.Outlined.EmojiNature,
    "pin" to Icons.Outlined.Place,
)

/** 预设主题色（倒数日条目/分类可用）+ 自定义 */
val TONE_PRESETS = listOf(
    "#4F6BED" to "冷靛蓝", "#4A9BE8" to "天蓝", "#45B3C9" to "青蓝",
    "#7C8FE8" to "雾蓝紫", "#3FB9A8" to "薄荷青", "#E5A23D" to "暖金",
    "#E8738F" to "玫瑰粉", "#9C7BE8" to "薰衣草", "#E06C5A" to "珊瑚红",
    "#5B9D80" to "苔绿", "#8E9AAF" to "雾灰蓝", "#D8B25A" to "香槟金",
)

/** 旧 emoji 值 → 新 key（兼容已存数据） */
private val EMOJI_TO_KEY = mapOf(
    "❤️" to "favorite", "🏠" to "home", "💼" to "work", "🎉" to "celebration",
    "🎂" to "cake", "🎁" to "gift", "💍" to "diamond", "🌹" to "flower",
    "✈️" to "flight", "🎓" to "school", "🌟" to "star", "🌊" to "waves",
    "☀️" to "sun", "🌙" to "moon", "🐱" to "pet", "🐶" to "pet", "🍰" to "cake",
    "☕" to "coffee", "🎵" to "music", "📷" to "camera", "🎈" to "balloon",
    "💐" to "flower", "🕯️" to "candle", "🏖️" to "travel", "🎬" to "balloon",
    "📚" to "book", "💪" to "fitness", "🎮" to "game", "🚗" to "car", "🏡" to "home",
)

/** 根据存的图标值（key 或旧 emoji）取线性图标 */
fun iconFor(value: String): ImageVector {
    val key = EMOJI_TO_KEY[value] ?: value
    return CATEGORY_ICONS.find { it.first == key }?.second ?: Icons.Outlined.Place
}

/** 内置分类默认图标 key 兜底 */
fun categoryIconKey(name: String, categories: List<com.dailyrecord.app.data.CategoryEntity>): String =
    categories.find { it.name == name }?.icon ?: when (name) {
        Archive.CATEGORY_NAME -> Archive.ICON_KEY
        "生活" -> "🏠"; "工作" -> "💼"; "节日" -> "🎉"; "纪念日" -> "❤️"; else -> "pin"
    }

fun categoryColor(name: String, categories: List<com.dailyrecord.app.data.CategoryEntity>): Color {
    val hex = categories.find { it.name == name }?.color
        ?: when (name) {
            Archive.CATEGORY_NAME -> Archive.COLOR
            "生活" -> "#4A9BE8"; "工作" -> "#7C8FE8"; "节日" -> "#E5A23D"; "纪念日" -> "#4F6BED"; else -> "#8E9AAF"
        }
    return try { Color(("FF" + hex.removePrefix("#").uppercase()).toLong(16)) } catch (e: Exception) { Color(0xFF4F6BED) }
}

/** 解析 tone：支持 #RRGGBB 与旧 key（accent/blue/green） */
fun parseTone(tone: String): Color = when {
    tone.startsWith("#") -> try { Color(("FF" + tone.removePrefix("#").uppercase()).toLong(16)) } catch (e: Exception) { Color(0xFF4F6BED) }
    tone == "blue" -> Color(0xFF4A9BE8)
    tone == "green" -> Color(0xFF3FB9A8)
    else -> Color(0xFF4F6BED)
}

/** Glass 2.0 统一样式的弹窗容器：渐隐渐显 + 缩放过渡 */
@Composable
fun GlassDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalTokens.current
    val coui = isCouiMaterial()
    // 关闭时先置 show=false 播放退出动画，180ms 后再真正回调 onDismiss 移除弹窗。
    var show by remember { mutableStateOf(true) }
    LaunchedEffect(show) {
        if (!show) {
            kotlinx.coroutines.delay(180)
            onDismiss()
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = { show = false }) {
        AnimatedVisibility(
            visible = show,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = tween(180)),
            exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.94f, animationSpec = tween(180)),
        ) {
            // 内容可滚动 + 高度上限：长表单（如逐日经量）不会把底部按钮挤出屏幕
            Column(
                Modifier.fillMaxWidth()
                    .heightIn(max = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * 0.85f)
                    .verticalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(if (coui) Coui.CARD_RADIUS_DP.dp else 24.dp))
                    .background(if (coui) t.Glass else if (LocalDark.current) Color(0xFF1C2433) else Color(0xFFF7F9FF))
                    .padding(if (coui) 24.dp else 20.dp),
            ) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = t.Text)
                Spacer(Modifier.height(14.dp))
                content()
            }
        }
    }
}

/** 弹窗底部操作区：复用页面级按钮组件，只压缩高度以适配弹窗密度。confirmFirst=true 时确认按钮放左侧 */
@Composable
fun DialogActions(onCancel: () -> Unit, cancelText: String = "取消", confirmText: String = "确定", onConfirm: () -> Unit, confirmFirst: Boolean = false) {
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (confirmFirst) {
            Box(Modifier.weight(1f)) { PrimaryButton(confirmText, height = 44.dp, onClick = onConfirm) }
            Box(Modifier.weight(1f)) { SecondaryButton(cancelText, height = 44.dp, onClick = onCancel) }
        } else {
            Box(Modifier.weight(1f)) { SecondaryButton(cancelText, height = 44.dp, onClick = onCancel) }
            Box(Modifier.weight(1f)) { PrimaryButton(confirmText, height = 44.dp, onClick = onConfirm) }
        }
    }
}

/** 图标选择网格（线性图标，返回 key 存库） */
@Composable
fun IconGrid(selected: String, onSelect: (String) -> Unit) {
    val t = LocalTokens.current
    val selectedKey = EMOJI_TO_KEY[selected] ?: selected
    LazyVerticalGrid(columns = GridCells.Fixed(6), modifier = Modifier.height(220.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(CATEGORY_ICONS) { (key, icon) ->
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (selectedKey == key) t.Accent.copy(alpha = 0.2f) else t.Glass.copy(alpha = 0.35f))
                    .clickable { onSelect(key) },
                contentAlignment = Alignment.Center,
            ) { Icon(icon, contentDescription = null, tint = if (selectedKey == key) t.Accent else t.TextSecondary, modifier = Modifier.size(22.dp)) }
        }
    }
}

@Composable
fun ColorGrid(selected: String, onSelect: (String) -> Unit) {
    LazyVerticalGrid(columns = GridCells.Fixed(6), modifier = Modifier.height(160.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(TONE_PRESETS) { (hex, _) ->
            val c = try { Color(("FF" + hex.removePrefix("#").uppercase()).toLong(16)) } catch (e: Exception) { Color.Gray }
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(50)).background(c).clickable { onSelect(hex) }, contentAlignment = Alignment.Center) {
                if (selected.equals(hex, ignoreCase = true)) Text("✓", fontSize = 20.sp, color = Color.White)
            }
        }
    }
}
