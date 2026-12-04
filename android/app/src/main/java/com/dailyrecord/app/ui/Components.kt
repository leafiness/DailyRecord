package com.dailyrecord.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 页面背景：经典材质为三层极光渐变；晶透磨砂按 CarOne/COUI 参考实现，
 * 纯 #F1F2F4 平地（深色 #000000），不加任何光晕或折射层。
 */
@Composable
fun AuroraBackground(content: @Composable () -> Unit) {
    val t = LocalTokens.current
    Box(Modifier.fillMaxSize().background(t.Background)) {
        if (!isCouiMaterial()) {
            Box(Modifier.matchParentSize().background(
                Brush.radialGradient(listOf(t.Glow1, Color.Transparent), center = Offset(0.12f, 0.06f), radius = 900f)))
            Box(Modifier.matchParentSize().background(
                Brush.radialGradient(listOf(t.Glow2, Color.Transparent), center = Offset(0.9f, 0.18f), radius = 820f)))
            Box(Modifier.matchParentSize().background(
                Brush.radialGradient(listOf(t.Glow3, Color.Transparent), center = Offset(0.5f, 1.02f), radius = 900f)))
        }
        content()
    }
}

/**
 * 全局无涟漪点击：禁用 Material 默认 ripple（会露出方形灰框），保留点击功能。
 * 需要按压视觉反馈的组件自行用 interactionSource + 圆角遮罩实现。
 */
fun Modifier.noRippleClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    this.clickable(
        enabled = enabled,
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick,
    )
}

/**
 * 毛玻璃底衬：v2.9.1 原始双层渐变 + 描边。
 * 上亮下暗的雾面渐变模拟玻璃厚度，不做顶部高光（用户明确不要）。
 */
private fun Modifier.frosted(shape: Shape, tint: Color, fill: Float, stroke: Float, elev: Dp): Modifier {
    val top = (fill * 1.45f).coerceAtMost(0.98f)
    val bottom = (fill * 1.3f).coerceAtMost(0.96f)
    return this
        .shadow(elev * 0.6f, shape, clip = false, ambientColor = Color(0x142D4170), spotColor = Color(0x242D4170))
        .background(Brush.verticalGradient(listOf(tint.copy(alpha = top), tint.copy(alpha = bottom))), shape)
        .border(1.dp, tint.copy(alpha = stroke * 0.5f), shape)
}

/**
 * 卡片背景：按材质档位切换。
 * - 经典毛玻璃：v2.9.1 双层渐变（frosted）
 * - 晶透磨砂：CarOne/COUI 的 Ui.card()——纯色 #FFFFFF / #1A1A1A，28dp 圆角，无阴影无描边
 */
@Composable
internal fun Modifier.surfaceGlass(shape: Shape, classicTint: Color, fill: Float, stroke: Float, elev: Dp): Modifier {
    if (isCouiMaterial()) {
        return this.background(LocalTokens.current.Glass, shape)
    }
    return this
        .shadow(elev * 0.6f, shape, clip = false, ambientColor = Color(0x142D4170), spotColor = Color(0x242D4170))
        .frosted(shape, classicTint, fill, stroke, 0.dp)
}

/** 玻璃卡片 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    tone: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 16.dp,
    /** 卡片阴影高度；拖动抬升时由调用方加大，始终与卡片同为圆角 outline */
    shadowElevation: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalTokens.current
    val cardShape = RoundedCornerShape(if (isCouiMaterial()) Coui.CARD_RADIUS_DP.dp else Sp.Card)
    val dark = LocalDark.current
    // v2.9.1 原始参数：深色 0.06 / 浅色 0.8
    val fill = if (dark) 0.06f else 0.8f
    val stroke = if (dark) 0.12f else 0.75f
    val tint = t.GlassStrong

    val bgModifier = Modifier.surfaceGlass(cardShape, tint, fill, stroke, shadowElevation)

    // tone 覆盖与按压反馈必须铺满整张卡片，不能挂在内容 Column 上——
    // Column 宽度由内容决定，短内容会出现只染左半边的硬切口。
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    var contentModifier: Modifier = Modifier.padding(contentPadding)
    if (onClick != null) {
        contentModifier = contentModifier.clickable(
            onClick = onClick, interactionSource = interactionSource, indication = null,
        )
    }

    Box(modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().then(bgModifier))
        if (tone != null) Box(Modifier.matchParentSize().background(tone.copy(alpha = 0.1f), cardShape))
        if (onClick != null && pressed) {
            Box(Modifier.matchParentSize().background(Color.White.copy(alpha = 0.1f), cardShape))
        }
        Column(contentModifier, content = content)
    }
}

/** 顶部栏 */
@Composable
fun ScreenTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val t = LocalTokens.current
    // 设计稿：顶部栏不带背景框，直接置于背景之上。两种材质共用经典尺寸。
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = Coui.PAGE_MARGIN_DP.dp, vertical = 12.dp)
            .heightIn(min = 46.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(Modifier.size(40.dp).noRippleClickable { onBack() }, contentAlignment = Alignment.Center) {
                Text("‹", fontSize = 32.sp, color = t.Text, textAlign = TextAlign.Center)
            }
        }
        Column(Modifier.weight(1f).padding(start = if (onBack != null) 4.dp else 2.dp)) {
            Text(
                title,
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) Text(
                subtitle,
                fontSize = 12.5.sp,
                color = t.TextSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        actions()
    }
}

/**
 * 二级/三级页面统一骨架：ScreenTopBar + 统一横向内边距/起始间距/底部留白 + 可滚动内容。
 * 表单页、详情页、设置子页都使用它，避免各处手写 padding 造成节奏不一致。
 *
 * @param bottomPadding 底部留白；Tab 页传入 [Sp.TabSpace]，普通子页用默认值即可。
 */
@Composable
fun SubPage(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    bottomPadding: Dp = Sp.PageBottom,
    /** 传入后，点击内容区空白处会回调（用于退出长按删除模式） */
    onOutsideClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = bottomPadding)) {
        ScreenTopBar(title = title, subtitle = subtitle, onBack = onBack, actions = actions)
        Column(
            Modifier.padding(horizontal = Sp.PagePadding).padding(top = Sp.PageTop),
        ) {
            if (onOutsideClick == null) {
                content()
            } else {
                // 底层的透明层只接收空白处的点击；子控件仍正常响应自己的点击
                Box(Modifier.fillMaxWidth()) {
                    Box(Modifier.matchParentSize().noRippleClickable { onOutsideClick() })
                    Column(content = content)
                }
            }
        }
    }
}

/**
 * 区块标题：普通页面用标准尺寸；设置页分组等密集列表用 compact 变体，
 * 两者共用同一排版逻辑（左标题 + 右附加说明），只是密度不同。
 */
@Composable
fun SectionTitle(title: String, extra: String? = null, compact: Boolean = false) {
    val t = LocalTokens.current
    // 两种材质共用经典排版，compact 仅用于设置页等密集列表
    val padding = if (compact) {
        Modifier.padding(start = 2.dp, end = 2.dp, top = 12.dp, bottom = 8.dp)
    } else {
        Modifier.padding(start = 2.dp, end = 2.dp, top = 16.dp, bottom = 10.dp)
    }
    Row(padding.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            title,
            fontSize = if (compact) 13.sp else 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (compact) t.TextSecondary else t.Text,
        )
        if (extra != null) Text(extra, fontSize = 12.sp, color = t.TextSecondary)
    }
}

@Composable
fun FieldLabel(text: String) {
    Text(text, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.TextSecondary, modifier = Modifier.padding(bottom = 8.dp, start = 2.dp))
}

/**
 * Glass 2.0 输入框：柔和玻璃底 + 圆角 + 无下划线，替代 Material 默认灰底输入框。
 */
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    readOnly: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val t = LocalTokens.current
    // COUI 用参考仓库的 12dp 圆角 + 纯色输入框 + 极淡描边
    val shape = RoundedCornerShape(if (isCouiMaterial()) 12.dp else 16.dp)
    var m = modifier
        .fillMaxWidth()
        .background(couiFill(if (LocalDark.current) 0.07f else 0.55f), shape)
        .border(1.dp, couiStroke(if (LocalDark.current) 0.16f else 0.7f), shape)
    if (onClick != null) m = m.noRippleClickable { onClick() }
    Row(m.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = minLines,
            readOnly = readOnly,
            enabled = !readOnly,
            textStyle = TextStyle(fontSize = 16.sp, color = t.Text),
            cursorBrush = SolidColor(t.Accent),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(placeholder, fontSize = 15.sp, color = t.TextSecondary.copy(alpha = 0.7f))
                    inner()
                }
            },
        )
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
    }
}

/**
 * 日期点选字段：点击弹出自研日期选择器（纯点选，无键盘、无手动输入）。
 * 默认选中当前日期；顶部年月居中于左右箭头之间，点年份可开二级年份宫格。
 */
@Composable
fun DateField(
    label: String,
    date: String,
    onDate: (String) -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    displayText: String? = null,
) {
    val t = LocalTokens.current
    var show by remember { mutableStateOf(false) }
    val initial = com.dailyrecord.app.util.parseDateLoose(date) ?: LocalDate.now()
    if (showLabel) FieldLabel(label)
    GlassTextField(
        value = displayText ?: "${initial.year}年${initial.monthValue}月${initial.dayOfMonth}日  ${weekday(initial)}",
        onValueChange = {},
        readOnly = true,
        onClick = { show = true },
        trailing = { Text("📅", fontSize = 18.sp) },
        modifier = modifier,
    )
    if (show) {
        DatePickerDialog(
            initial = initial,
            onDismiss = { show = false },
            onConfirm = { d ->
                onDate(d.toString())
                show = false
            },
        )
    }
}

/** 自研日期选择弹窗：年月居中两箭头之间、点年份进二级宫格、单一选中高亮 */
@Composable
private fun DatePickerDialog(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    val t = LocalTokens.current
    var pickDate by remember { mutableStateOf(initial) }
    var viewYear by remember { mutableIntStateOf(initial.year) }
    var viewMonth by remember { mutableIntStateOf(initial.monthValue) }
    // 三级选择：day=日网格，month=月份列表，year=年份列表
    var level by remember { mutableStateOf("day") }
    var yearPageStart by remember { mutableIntStateOf((initial.year / 12) * 12) }

    val firstDow = java.time.LocalDate.of(viewYear, viewMonth, 1).dayOfWeek.value - 1 // 周一=0 个前置空位
    val daysInMonth = java.time.LocalDate.of(viewYear, viewMonth, 1).lengthOfMonth()

    GlassDialog(title = when (level) { "year" -> "选择年份"; "month" -> "选择月份"; else -> "选择日期" }, onDismiss = onDismiss) {
        if (level == "year") {
            // 二级年份宫格：一屏 12 年，‹ › 翻页；在弹窗内切换视图，不叠加、不与月份重叠
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("‹", fontSize = 28.sp, color = t.Accent,
                    modifier = Modifier.noRippleClickable { yearPageStart = (yearPageStart - 12).coerceAtLeast(1900) }.padding(horizontal = 12.dp))
                Text("${yearPageStart} - ${yearPageStart + 11}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = t.Text)
                Text("›", fontSize = 28.sp, color = t.Accent,
                    modifier = Modifier.noRippleClickable { yearPageStart = (yearPageStart + 12).coerceAtMost(2088) }.padding(horizontal = 12.dp))
            }
            Spacer(Modifier.height(12.dp))
            for (row in 0..2) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (col in 0..3) {
                        val y = yearPageStart + row * 4 + col
                        val active = y == viewYear
                        Box(
                            Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (active) t.Accent else t.Glass.copy(alpha = 0.4f))
                                .noRippleClickable { viewYear = y; level = "month" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${y}年", fontSize = 14.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color.White else t.Text)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        } else if (level == "month") {
            // 月份列表：点上方年份进入年份列表；点月份回到日网格
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("‹", fontSize = 28.sp, color = t.Accent,
                    modifier = Modifier.noRippleClickable { viewYear = (viewYear - 1).coerceAtLeast(1900) }.padding(horizontal = 12.dp))
                Text("${viewYear}年", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = t.AccentStrong,
                    modifier = Modifier.noRippleClickable { yearPageStart = (viewYear / 12) * 12; level = "year" })
                Text("›", fontSize = 28.sp, color = t.Accent,
                    modifier = Modifier.noRippleClickable { viewYear = (viewYear + 1).coerceAtMost(2100) }.padding(horizontal = 12.dp))
            }
            Spacer(Modifier.height(14.dp))
            for (row in 0..2) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (col in 0..3) {
                        val m = row * 4 + col + 1
                        val active = m == viewMonth
                        val isThisMonth = viewYear == java.time.LocalDate.now().year && m == java.time.LocalDate.now().monthValue
                        Box(
                            Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (active) t.Accent else t.Glass.copy(alpha = 0.4f))
                                .then(if (!active && isThisMonth) Modifier.border(1.5.dp, t.Accent, RoundedCornerShape(12.dp)) else Modifier)
                                .noRippleClickable { viewMonth = m; level = "day" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${m}月", fontSize = 14.sp, fontWeight = if (active || isThisMonth) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color.White else if (isThisMonth) t.Accent else t.Text)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        } else {
            // 年月居中于两箭头之间：点年月进月份列表
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("‹", fontSize = 26.sp, color = t.Text,
                    modifier = Modifier.noRippleClickable {
                        var m = viewMonth - 1; var y = viewYear
                        if (m < 1) { m = 12; y-- }
                        viewMonth = m; viewYear = y.coerceAtLeast(1900)
                    }.padding(horizontal = 12.dp))
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.noRippleClickable { level = "month" }) {
                    Text("${viewYear}年", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = t.AccentStrong)
                    Spacer(Modifier.width(4.dp))
                    Text("${viewMonth}月", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = t.AccentStrong)
                }
                Text("›", fontSize = 26.sp, color = t.Text,
                    modifier = Modifier.noRippleClickable {
                        var m = viewMonth + 1; var y = viewYear
                        if (m > 12) { m = 1; y++ }
                        viewMonth = m; viewYear = y.coerceAtMost(2100)
                    }.padding(horizontal = 12.dp))
            }
            Spacer(Modifier.height(12.dp))
            // 星期表头：一~日，7 列等宽
            Row(Modifier.fillMaxWidth()) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { w ->
                    Text(w, fontSize = 12.sp, color = t.TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(6.dp))
            // 日期网格：固定 7 列，选中为实心圆；今天即使未选中也用描边+强调色标出
            val realToday = java.time.LocalDate.now()
            val cells = mutableListOf<Int?>().apply { repeat(firstDow) { add(null) }; for (d in 1..daysInMonth) add(d) }
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    repeat(7) { col ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            val day = week.getOrNull(col)
                            if (day != null) {
                                val d = java.time.LocalDate.of(viewYear, viewMonth, day)
                                val sel = d == pickDate
                                val isToday = d == realToday
                                Box(
                                    Modifier.size(40.dp).clip(RoundedCornerShape(50))
                                        .background(if (sel) t.Accent else Color.Transparent)
                                        .then(if (!sel && isToday) Modifier.border(1.5.dp, t.Accent, RoundedCornerShape(50)) else Modifier)
                                        .noRippleClickable {
                                            pickDate = d
                                            viewYear = d.year
                                            viewMonth = d.monthValue
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(day.toString(), fontSize = 14.sp, fontWeight = if (sel || isToday) FontWeight.Bold else FontWeight.Normal,
                                        color = if (sel) Color.White else if (isToday) t.Accent else t.Text)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        DialogActions(onCancel = onDismiss, onConfirm = { onConfirm(pickDate) })
    }
}


private fun weekday(d: LocalDate) = when (d.dayOfWeek.value) { 1->"周一";2->"周二";3->"周三";4->"周四";5->"周五";6->"周六";else->"周日" }

/** 时间点选字段：点击弹出 Material TimePicker，精确到 HH:mm */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(label: String, time: String, onTime: (String) -> Unit, modifier: Modifier = Modifier, showLabel: Boolean = true) {
    val t = LocalTokens.current
    var show by remember { mutableStateOf(false) }
    val parts = time.split(":")
    val state = rememberTimePickerState(
        initialHour = parts.getOrNull(0)?.toIntOrNull() ?: java.time.LocalTime.now().hour,
        initialMinute = parts.getOrNull(1)?.toIntOrNull() ?: java.time.LocalTime.now().minute,
        is24Hour = true,
    )
    if (showLabel) FieldLabel(label)
    GlassTextField(value = time, onValueChange = {}, readOnly = true, onClick = { show = true }, trailing = { Text("🕐", fontSize = 18.sp) }, modifier = modifier)
    if (show) {
        GlassDialog(title = "选择时间", onDismiss = { show = false }) {
            androidx.compose.material3.TimePicker(
                state = state,
                colors = androidx.compose.material3.TimePickerDefaults.colors(
                    containerColor = Color.Transparent,
                    clockDialColor = t.GlassStrong,
                    clockDialSelectedContentColor = Color.White,
                    clockDialUnselectedContentColor = t.TextSecondary,
                    selectorColor = t.Accent,
                    periodSelectorBorderColor = t.Divider,
                    periodSelectorSelectedContainerColor = t.AccentSoft,
                    periodSelectorSelectedContentColor = t.Accent,
                    periodSelectorUnselectedContentColor = t.TextSecondary,
                    timeSelectorSelectedContainerColor = t.AccentSoft,
                    timeSelectorSelectedContentColor = t.Accent,
                    timeSelectorUnselectedContainerColor = t.Glass,
                    timeSelectorUnselectedContentColor = t.TextSecondary,
                ),
            )
            DialogActions(onCancel = { show = false }, onConfirm = {
                onTime(String.format("%02d:%02d", state.hour, state.minute))
                show = false
            })
        }
    }
}

/** 时长输入：步进 1 分钟 + 可手动输入数字 */
@Composable
fun DurationField(minutes: Int, onChange: (Int) -> Unit) {
    val t = LocalTokens.current
    // 与 NumberStepper 等其他页面一致：深浅模式自适应 Glass 透明度，避免深色下出现实心灰块
    val stepBg = t.Glass.copy(alpha = if (LocalDark.current) 0.10f else 0.65f)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(stepBg).noRippleClickable { onChange((minutes - 1).coerceAtLeast(1)) }, contentAlignment = Alignment.Center) { Text("−", fontSize = 22.sp, color = t.Text) }
        BasicTextField(
            value = minutes.toString(),
            onValueChange = { v -> v.filter { it.isDigit() }.toIntOrNull()?.let { if (it in 1..1440) onChange(it) } },
            singleLine = true,
            textStyle = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Medium, color = t.Text, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(t.Accent),
            modifier = Modifier.width(72.dp).background(stepBg, RoundedCornerShape(11.dp)).padding(vertical = 10.dp),
        )
        Text("分钟", fontSize = 14.sp, color = t.TextSecondary)
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(stepBg).noRippleClickable { onChange((minutes + 1).coerceAtMost(1440)) }, contentAlignment = Alignment.Center) { Text("+", fontSize = 22.sp, color = t.Text) }
    }
}

/**
 * 通用数字步进器：供重复间隔 N、终止次数等输入复用。
 * 点击「−/+」按 1 步进；点击中间数字就地切换为输入框并直接弹出软键盘，
 * 仅收数字，完成（失焦 / 键盘完成）时收敛到 [range] 并回到展示态。
 * 编辑中点「−/+」以输入框当前值为基准 ±1，且无论失焦回调先后都只产生一次有效写回。
 * 所有越界操作都在 [range] 内，不会把非法值写回上层状态。
 */
@Composable
fun NumberStepper(
    value: Int,
    onChange: (Int) -> Unit,
    range: IntRange = 1..99,
    label: String = "",
) {
    val t = LocalTokens.current
    // 输入位数上限由 range 推导：1..99→2 位、1..999→3 位（间隔年/月 2 位、间隔天与重复次数 3 位）
    val maxLength = range.last.coerceAtLeast(1).toString().length
    // 展示/输入统一固定宽度，位数变化时控件不跳动
    val numberWidth = 52.dp
    var editing by remember { mutableStateOf(false) }
    var inputText by remember { mutableStateOf("") }
    // 非编辑态的步进基准：随外部 value 同步；避免用陈旧 inputText 或过期的 value 参数做基准
    var currentValue by remember { mutableStateOf(value.coerceIn(range)) }
    // 编辑框是否已真正获焦，用于抑制「完成键 / 失焦 / 按钮点按」多路径重复写回
    var everFocused by remember { mutableStateOf(false) }

    // 非编辑态时让基准与输入框跟随外部 value（例如切换重复单位导致的 clamp）
    LaunchedEffect(value, range) {
        if (!editing) {
            currentValue = value.coerceIn(range)
            inputText = currentValue.toString()
        }
    }

    // 编辑输入的当前基准值：非法/空串回落当前值，并统一钳制到 [range]
    fun editingBase(): Int = inputText.toIntOrNull()?.coerceIn(range) ?: currentValue

    // −/+ 统一入口：编辑中以输入框值为基准，否则以外部 value 快照为基准；只写回一次
    fun step(delta: Int) {
        val base = if (editing) editingBase() else currentValue
        val next = (base + delta).coerceIn(range)
        currentValue = next
        inputText = next.toString()
        everFocused = false // 阻止随后（或先前）的失焦回调再次写回
        editing = false
        onChange(next)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        if (label.isNotBlank()) {
            Text(label, fontSize = 13.sp, color = t.TextSecondary)
            Spacer(Modifier.width(10.dp))
        }
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(t.Glass.copy(alpha = if (LocalDark.current) 0.10f else 0.65f))
                .noRippleClickable { step(-1) },
            contentAlignment = Alignment.Center,
        ) { Text("−", fontSize = 22.sp, color = t.Text) }
        Spacer(Modifier.width(10.dp))
        // 中间数字：展示态 / 输入态共用同一 Glass 底，点击即就地编辑
        val numberBox = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(t.Glass.copy(alpha = if (LocalDark.current) 0.10f else 0.65f))
            .padding(horizontal = 10.dp, vertical = 5.dp)
        if (editing) {
            val focusRequester = remember { FocusRequester() }
            val focusManager = LocalFocusManager.current
            BasicTextField(
                value = inputText,
                onValueChange = { v -> inputText = v.filter { it.isDigit() }.take(maxLength) },
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 17.sp, fontWeight = FontWeight.Bold, color = t.Text,
                    textAlign = TextAlign.Center,
                ),
                cursorBrush = SolidColor(t.Accent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = numberBox
                    .width(numberWidth)
                    .focusRequester(focusRequester)
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            everFocused = true
                        } else if (everFocused) {
                            everFocused = false
                            // 失焦提交：立即同步基准，保证随后可能的 −/+ 点击在同一值上 ±1
                            val base = editingBase()
                            currentValue = base
                            onChange(base)
                            editing = false
                        }
                    },
            )
            // 进入编辑态后立即请求焦点，唤起软键盘
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
        } else {
            Box(
                numberBox.noRippleClickable {
                    val base = value.coerceIn(range)
                    currentValue = base
                    inputText = base.toString()
                    everFocused = false
                    editing = true
                },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    value.coerceIn(range).toString(),
                    fontSize = 17.sp, fontWeight = FontWeight.Bold, color = t.Text,
                    textAlign = TextAlign.Center, modifier = Modifier.width(numberWidth),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(t.Glass.copy(alpha = if (LocalDark.current) 0.10f else 0.65f))
                .noRippleClickable { step(1) },
            contentAlignment = Alignment.Center,
        ) { Text("+", fontSize = 22.sp, color = t.Text) }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun GlassChip(text: String, active: Boolean = false, onLongClick: (() -> Unit)? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTokens.current
    // 设计稿：选中为实心强调色 + 白色文字
    val bg = if (active) t.Accent else t.Glass.copy(alpha = if (LocalDark.current) 0.08f else 0.6f)
    Surface(
        shape = RoundedCornerShape(50), color = bg,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (active) Color.Transparent else t.GlassStroke.copy(alpha = 0.4f)),
        modifier = modifier.then(if (onLongClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick, interactionSource = remember { MutableInteractionSource() }, indication = null) else Modifier.noRippleClickable { onClick() }),
    ) {
        Text(text, color = if (active) Color.White else t.Text, fontSize = 13.5.sp, modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp))
    }
}

/** 带线性图标的 Glass 芯片（分类筛选/表单分类用，与设置页图标统一风格） */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun GlassIconChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    active: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val t = LocalTokens.current
    val bg = if (active) t.Accent else t.Glass.copy(alpha = if (LocalDark.current) 0.08f else 0.6f)
    Surface(
        shape = RoundedCornerShape(50), color = bg,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (active) Color.Transparent else t.GlassStroke.copy(alpha = 0.4f)),
        modifier = if (onLongClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick, interactionSource = remember { MutableInteractionSource() }, indication = null) else Modifier.noRippleClickable { onClick() },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
            Icon(icon, contentDescription = null, tint = if (active) Color.White else t.TextSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, color = if (active) Color.White else t.Text, fontSize = 13.5.sp)
        }
    }
}

@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    height: Dp = 52.dp,
    onClick: () -> Unit,
) {
    val t = LocalTokens.current
    val coui = isCouiMaterial()
    val bg = if (danger) t.Danger.copy(alpha = 0.16f) else t.Accent
    val fg = if (danger) t.Danger else Color.White
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(90), label = "button-press")
    val shape = if (coui) RoundedCornerShape(50) else RoundedCornerShape(Sp.Control)
    Box(
        modifier.fillMaxWidth().height(height).clip(shape).background(bg)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, fontSize = 16.sp, fontWeight = FontWeight.Medium) }
}

/** 长按进入删除模式后，显示在条目右上角的叉号 */
@Composable
fun DeleteBadge(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val t = LocalTokens.current
    Box(
        modifier.size(22.dp).clip(RoundedCornerShape(50)).background(t.Danger)
            .noRippleClickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text("×", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = 16.sp)
    }
}

/** 次级按钮：玻璃底 + 描边，与 PrimaryButton 同高同圆角 */
@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, height: Dp = 52.dp, onClick: () -> Unit) {
    val t = LocalTokens.current
    val coui = isCouiMaterial()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(90), label = "button-press")
    val shape = if (coui) RoundedCornerShape(50) else RoundedCornerShape(Sp.Control)
    val bg = if (coui) t.AccentSoft else couiFill(if (LocalDark.current) 0.10f else 0.7f)
    val stroke = if (coui) t.Accent.copy(alpha = 0.25f) else couiStroke(if (LocalDark.current) 0.2f else 0.85f)
    Box(
        modifier.fillMaxWidth().height(height).clip(shape)
            .background(bg)
            .border(1.dp, stroke, shape)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) { Text(text, color = t.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium) }
}

@Composable
fun EmptyState(title: String, sub: String) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("✦", fontSize = 38.sp, color = t.Accent.copy(alpha = 0.5f))
        Spacer(Modifier.height(10.dp))
        Text(title, fontSize = 15.sp, color = t.Text)
        Spacer(Modifier.height(6.dp))
        Text(sub, fontSize = 13.sp, color = t.TextSecondary)
    }
}

@Composable
fun InfoCell(label: String, value: String) {
    val t = LocalTokens.current
    Column(Modifier.padding(10.dp)) {
        Text(label, fontSize = 12.sp, color = t.TextSecondary)
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = 14.sp, color = t.Text, fontWeight = FontWeight.Medium)
    }
}

/** 开关行 */
@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().noRippleClickable { onChange(!checked) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 14.sp, color = t.Text)
        Box(Modifier.size(44.dp, 24.dp).background(if (checked) t.Accent else t.TextSecondary.copy(alpha = 0.42f), RoundedCornerShape(12.dp)), contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(20.dp).padding(2.dp).background(Color.White, RoundedCornerShape(50)))
        }
    }
}
