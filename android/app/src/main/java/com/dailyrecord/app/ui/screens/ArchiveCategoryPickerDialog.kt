package com.dailyrecord.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailyrecord.app.AppViewModel
import com.dailyrecord.app.data.Archive
import com.dailyrecord.app.data.CategoryEntity
import com.dailyrecord.app.data.isArchiveCategory
import com.dailyrecord.app.ui.DialogActions
import com.dailyrecord.app.ui.GlassDialog
import com.dailyrecord.app.ui.LocalDark
import com.dailyrecord.app.ui.LocalTokens
import com.dailyrecord.app.ui.iconFor
import com.dailyrecord.app.ui.noRippleClickable
import com.dailyrecord.app.ui.parseTone

/** 分类库为空（异常/旧库）时的内置兜底选项，与 AppViewModel 播种的 builtin-0..3 一致。 */
private data class PickerCategory(val name: String, val icon: String, val color: String)

private val BUILTIN_PICKER_CATEGORIES = listOf(
    PickerCategory("生活", "home", "#4A9BE8"),
    PickerCategory("工作", "work", "#7C8FE8"),
    PickerCategory("节日", "celebration", "#E5A23D"),
    PickerCategory("纪念日", "favorite", "#4F6BED"),
)

/**
 * 「移出归档」的分类选择弹窗。
 *
 * 设计约定（A.7.6）：
 * - 不预选原分类，也不做任何记忆，由用户每次手选，避免自动归档项的来源误判；
 * - 归档分类自身不出现在选项里（否则等于没移出）；
 * - 分类库为空时回落到内置分类，保证任何情况下都能移出；
 * - 额外提供「未分类」选项（落库 category = 空串），与表单的空分类语义一致。
 *
 * 结束态检查不在本弹窗内做，由调用方（列表页 / 详情页）统一拦截后再决定是否弹出本窗。
 *
 * @param vm 仅用于隐私模式下的分类名遮蔽 [AppViewModel.mask]
 * @param categories 全部分类（含归档分类，函数内部过滤）
 * @param onPick 选中分类名；「未分类」返回空串
 */
@Composable
fun ArchiveCategoryPickerDialog(
    vm: AppViewModel,
    categories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val t = LocalTokens.current
    // 双重排除：固定 id 与固定 name 都不允许作为移出目标。
    val fromDb = categories
        .filter { !it.isArchiveCategory() && it.name != Archive.CATEGORY_NAME }
        .map { PickerCategory(it.name, it.icon, it.color) }
    val options = fromDb.ifEmpty { BUILTIN_PICKER_CATEGORIES }

    GlassDialog(title = "移出归档", onDismiss = onDismiss) {
        Text(
            text = "选择移出后所属的分类",
            fontSize = 13.sp,
            color = t.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            options.forEach { option ->
                val color = parseTone(option.color)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(t.Glass.copy(alpha = if (LocalDark.current) 0.08f else 0.6f))
                        .noRippleClickable { onPick(option.name) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(iconFor(option.icon), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = vm.mask(option.name),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = t.Text,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        // 「未分类」与表单的空分类语义一致；VM 的 setCountdownCategory 接受空串。
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(t.Glass.copy(alpha = 0.35f))
                .noRippleClickable { onPick("") }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(t.GlassStroke.copy(alpha = 0.3f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Archive, contentDescription = null, tint = t.TextSecondary, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text("未分类", fontSize = 14.sp, color = t.Text)
        }
        DialogActions(onCancel = onDismiss, cancelText = "取消", confirmText = "关闭", onConfirm = onDismiss)
    }
}
