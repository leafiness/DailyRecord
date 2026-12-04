package com.dailyrecord.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 色块圆角半径：仅内缘（贴卡片一侧）圆角，外缘直角贴屏。 */
private val ActionButtonCorner = 14.dp

/** 动作按钮与卡片之间的可见间隙：按钮宽度 = revealWidth - 本值，锚点仍贴露出区外缘。 */
private val SwipeButtonGap = 8.dp

/**
 * 滑动露出动作按钮的行容器——**纯展示组件，不持有任何手势**。
 *
 * 方向裁判、跟手位移与 snap 全部由 [ReorderableColumn] 在每行唯一的 pointerInput 中完成，
 * 本组件只消费传入的 [offsetPx]：
 * - `offsetPx > 0`（右滑）：**左侧「删除」**按钮（危险色）随整行一起右移滑入；
 * - `offsetPx < 0`（左滑）：**右侧「归档 / 移出归档」**按钮（强调色）随整行一起左移滑入；
 * - `offsetPx == 0`：两侧按钮都不渲染，前景完全覆盖，不会出现透色。
 *
 * ## 整行平移模型（修复「按钮浮在卡片上 / 与卡片重叠 / 透出相邻卡片」）
 *
 * 按钮**不再**用 `align(CenterStart/CenterEnd)` 固定在底层边缘，而是与卡片同处
 * [graphicsLayer] 施加的**唯一平移层**：卡片占满整行宽度保持刚性平移（不因按钮出现而被压缩/重排），
 * 按钮锚在卡片左右外缘外 revealWidth 处（`absoluteOffset(±revealWidth)`）作为行的一部分随之移动。
 * 外层用矩形裁剪切掉越出屏幕边缘的部分：offset==0 时按钮完全落在裁剪区外不透色；
 * snap 到位时按钮宽为 `revealWidth - SwipeButtonGap`，右缘与卡片左缘（或左缘与卡片右缘）
 * 之间留 8dp 可见间隙，与卡片不重叠。
 *
 * 手势裁判、位移方向均保持不变；ReorderableColumn 外层只施加 translationY，
 * 本层是唯一横移层，位移绝不二次叠加。
 * 这里不注册 clickable，点击导航由 content 自己的 GlassCard(onClick) 负责。
 *
 * @param offsetPx 前景横向位移（px），由 ReorderableColumn 的 row lambda 传入
 * @param revealWidth 单侧动作区宽度，应与 ReorderableColumn 的 swipeRevealWidth 一致
 * @param archiveAction 左滑按钮点击：主列表为「归档」，归档区为「移出归档」
 * @param deleteAction 右滑按钮点击：删除（二次确认由调用方负责）
 * @param isArchiveMode 归档区为 true，右按钮文案切换为「移出归档」
 * @param content 行内容（通常是 GlassCard）
 */
@Composable
fun SwipeableRow(
    offsetPx: Float,
    revealWidth: Dp = SwipeRevealWidthDefault,
    archiveAction: () -> Unit,
    deleteAction: () -> Unit,
    isArchiveMode: Boolean = false,
    content: @Composable () -> Unit,
) {
    val tokens = LocalTokens.current

    // 矩形裁剪：跟手/snap 过程中越出屏幕左右边缘的按钮一律切掉，避免红色色块
    // 渗进页面左右留白、透出相邻卡片内容；同时不裁剪卡片自身的圆角观感。
    Box(Modifier.fillMaxWidth().clip(RectangleShape)) {
        // 唯一平移层：卡片 + 按需渲染的动作按钮作为同一刚性整体跟手平移。
        // pointerInput 位于本层上游（ReorderableColumn），这里的 translationX 不污染裁判坐标。
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = offsetPx },
        ) {
            // 卡片占满整行宽度，保持刚性平移；按钮出现时它不会被压缩或重新排版。
            Box(Modifier.fillMaxWidth()) {
                content()
            }

            // 右滑露出的左侧按钮：删除。锚在卡片左缘外 revealWidth 处（相隔 8dp），随整行右移进入视野。
            // 按需渲染而非常驻：offset 归零时立即撤掉按钮，避免深色模式下透出半透明玻璃卡片。
            if (offsetPx > 0f) {
                SwipeActionButton(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .absoluteOffset(x = -revealWidth),
                    // 宽度比露出区窄 8dp：锚点仍为 ±revealWidth，按钮与卡片之间自然留 8dp 间隙。
                    width = revealWidth - SwipeButtonGap,
                    background = tokens.Danger,
                    icon = Icons.Outlined.Delete,
                    label = "删除",
                    alignToEnd = false,
                    onClick = deleteAction,
                )
            }

            // 左滑露出的右侧按钮：主列表「归档」，归档区「移出归档」。锚在卡片右缘外 revealWidth 处（相隔 8dp）。
            if (offsetPx < 0f) {
                SwipeActionButton(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .absoluteOffset(x = revealWidth),
                    // 宽度比露出区窄 8dp：锚点仍为 ±revealWidth，按钮与卡片之间自然留 8dp 间隙。
                    width = revealWidth - SwipeButtonGap,
                    background = tokens.Accent,
                    icon = Icons.Outlined.Archive,
                    label = if (isArchiveMode) "移出归档" else "归档",
                    alignToEnd = true,
                    onClick = archiveAction,
                )
            }
        }
    }
}

/**
 * 单个动作按钮：通高纯色底 + 线性图标 + 文案，外缘直角贴屏、内缘圆角。
 *
 * 宽度 = revealWidth - SwipeButtonGap，snap 到位时按钮右缘与卡片左缘（或左缘与卡片右缘）
 * 之间留 8dp 间隙，既不重叠也不贴死。按钮保持 72dp 窄条，文案 16sp、图标 22dp：
 * 图标置于文案上方，整组内容在按钮内**水平居中**；水平 padding 收紧到 1dp，
 * 让「移出归档」四个字在 16sp 下仍能完整显示。
 * 高度用 fillMaxHeight() 撑满条目，与卡片齐平；[alignToEnd] 只决定色块贴屏幕哪一侧的外缘，
 * 不再影响内容对齐——内容统一居中。
 *
 * 显式使用无涟漪点击，避免 Material 默认矩形 ripple 在圆角动作区露出方角灰块
 * （与 Components.kt 的 noRippleClickable 约定一致）。
 */
@Composable
private fun SwipeActionButton(
    modifier: Modifier,
    width: Dp,
    background: Color,
    icon: ImageVector,
    label: String,
    alignToEnd: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    // 贴屏幕外缘的一侧留直角，与屏幕边缘连成一体；内缘保留小圆角与卡片观感协调。
    // 用 start/end 而非 left/right：布局方向翻转时两侧按钮的外缘依然各自贴屏幕外沿。
    val buttonShape = if (alignToEnd) {
        RoundedCornerShape(
            topStart = ActionButtonCorner,
            topEnd = 0.dp,
            bottomStart = ActionButtonCorner,
            bottomEnd = 0.dp,
        )
    } else {
        RoundedCornerShape(
            topStart = 0.dp,
            topEnd = ActionButtonCorner,
            bottomStart = 0.dp,
            bottomEnd = ActionButtonCorner,
        )
    }
    Box(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .clip(buttonShape)
            .background(background)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = if (alignToEnd) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Column(
            // 必须先 fillMaxWidth 撑满整块按钮，CenterHorizontally 才是「相对按钮居中」；
            // 否则 Column 只有内容宽度，仍会被外层 contentAlignment 靠左/靠右摆放。
            modifier = Modifier.fillMaxWidth().padding(horizontal = 1.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}
