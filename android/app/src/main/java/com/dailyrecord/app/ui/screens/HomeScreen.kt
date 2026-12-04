package com.dailyrecord.app.ui.screens
import com.dailyrecord.app.ui.noRippleClickable

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.dailyrecord.app.AppViewModel
import com.dailyrecord.app.data.CountdownEntity
import com.dailyrecord.app.data.RecordEntity
import com.dailyrecord.app.data.isArchived
import com.dailyrecord.app.ui.*
import com.dailyrecord.app.util.Anchor
import com.dailyrecord.app.util.LunarDate
import com.dailyrecord.app.util.RecurrenceEngine
import com.dailyrecord.app.util.formatDateCN
import com.dailyrecord.app.util.lunarFullCN
import com.dailyrecord.app.util.lunarMonthDayCN
import com.dailyrecord.app.util.solarToLunar
import java.time.LocalDate

/**
 * 首页聚合页：把用户最常用的信息与入口集中在一屏。
 * 包含顶部问候区、最近倒数日大卡片、快捷按钮、统计概览、最近记录与即将到来。
 * 所有敏感数字/文字统一走 [AppViewModel.mask] / [AppViewModel.maskNumber]，尊重隐私模式。
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun HomeScreen(vm: AppViewModel, nav: NavController, barVisible: Boolean = true) {
    val records by vm.records.collectAsState()
    val countdowns by vm.countdowns.collectAsState()
    val categories by vm.categories.collectAsState()
    val settings by vm.settings.collectAsState()
    val clockToday by vm.today.collectAsState()
    val t = LocalTokens.current

    val today = clockToday
    val todayIso = today.toString()
    val lunar = solarToLunar(today)
    val hour = java.time.LocalTime.now().hour
    val greet = when {
        hour < 11 -> "早上好"
        hour < 14 -> "中午好"
        hour < 18 -> "下午好"
        else -> "晚上好"
    }
    // 今天日期：公历 + 农历（月日）；农历算法越界时退回公历 + 星期
    val dateLine = if (lunar != null) {
        "${formatDateCN(todayIso)} · 农历${lunarMonthDayCN(lunar)}"
    } else {
        "${formatDateCN(todayIso)} · ${com.dailyrecord.app.util.weekdayCN(todayIso)}"
    }

    // ---- 派生数据（仅随源数据变化重算，隐私开关切换不重复计算） ----
    // 归档项不参与首页任何曝光：Hero、即将到来、倒数日统计数共用这一份候选源
    val activeCountdowns = remember(countdowns) { countdowns.filterNot { it.isArchived() } }
    val hero = remember(activeCountdowns, clockToday) { pickHeroCountdown(activeCountdowns, clockToday) }
    val ym = String.format("%04d-%02d", today.year, today.monthValue)
    val monthCount = remember(records, ym) { records.count { it.date.startsWith(ym) } }
    val monthMinutes = remember(records, ym) { records.filter { it.date.startsWith(ym) }.sumOf { it.durationMin } }
    val streak = remember(records, today) { computeStreak(records, today) }
    val recentRecords = remember(records) {
        records.sortedWith(compareByDescending<RecordEntity> { it.date }.thenByDescending { it.time }).take(2)
    }
    val upcoming = remember(activeCountdowns, clockToday) {
        activeCountdowns.map { c -> c to RecurrenceEngine.anchorFor(c, clockToday) }
            .filter { (_, a) -> a.valid && !a.ended && a.remainingDays != null }
            .sortedBy { (_, a) -> a.remainingDays ?: Int.MAX_VALUE }
            .take(2)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Sp.TabSpace)) {
        // 顶部问候区：复用全局顶部栏，右侧放隐私切换与设置入口
        ScreenTopBar(
            title = greet,
            subtitle = dateLine,
            actions = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 隐私模式：图标反映当前状态（已隐藏→闭眼，未隐藏→睁眼），点击切换
                    Box(
                        Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                            .background(t.Glass.copy(alpha = if (LocalDark.current) 0.10f else 0.7f))
                            .noRippleClickable { vm.togglePrivacy() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (settings.privacyOn) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (settings.privacyOn) "关闭隐私模式" else "开启隐私模式",
                            tint = if (settings.privacyOn) t.Accent else t.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                            .background(t.Glass.copy(alpha = if (LocalDark.current) 0.10f else 0.7f))
                            .noRippleClickable {
                                // 与底部 tab 切换同源：popUpTo(home) 避免压栈，
                                // 否则 settings 作为 tab 路由压栈后，返回键会走 tab 的「退后台」分支而卡住
                                nav.navigate("settings") {
                                    popUpTo("home") { saveState = false }
                                    launchSingleTop = true
                                    restoreState = false
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "设置",
                            tint = t.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            },
        )

        Column(Modifier.padding(horizontal = Sp.PagePadding)) {
            // ---- 模块 1：最近倒数日大卡片 ----
            SectionTitle("最近倒数日", extra = "最值得期待的日子")
            if (hero != null) {
                HeroCountdownCard(vm, nav, hero.first, hero.second)
            } else {
                GlassCard { EmptyState("还没有倒数日", "记下第一个重要日子，让期待变得看得见。") }
            }

            Spacer(Modifier.height(Sp.BlockGap))

            // ---- 模块 2：快捷按钮 ----
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    SecondaryButton("＋ 记一笔", height = 46.dp) { nav.navigate("record_new") }
                }
                Box(Modifier.weight(1f)) {
                    SecondaryButton("＋ 加倒数日", height = 46.dp) { nav.navigate("countdown_new") }
                }
            }

            // ---- 模块 3：统计概览 ----
            SectionTitle("统计概览", extra = "本月 · 累计")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { StatCard("本月记录", vm.maskNumber(monthCount), "次") }
                Box(Modifier.weight(1f)) { StatCard("本月时长", vm.maskNumber(monthMinutes), "分钟") }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { StatCard("连续记录", vm.maskNumber(streak), "天") }
                Box(Modifier.weight(1f)) { StatCard("倒数日", vm.maskNumber(activeCountdowns.size), "个") }
            }

            // ---- 模块 4：即将到来 ----
            SectionTitle("即将到来", extra = "接下来 2 个")
            if (upcoming.isEmpty()) {
                GlassCard { Text("暂无即将到来的倒数日，点上方「＋ 加倒数日」添加一个吧", fontSize = 13.sp, color = t.TextSecondary) }
            } else {
                upcoming.forEach { (c, _) ->
                    GlassCard(
                        onClick = { nav.navigate("countdown_detail/${c.id}") },
                        contentPadding = 12.dp,
                    ) {
                        // 与倒数日页列表行完全同款双栏样式（已过青绿 / 还有蓝紫）
                        CountdownRowContent(c, categories, vm, today)
                    }
                    Spacer(Modifier.height(Sp.ListGap))
                }
            }

            // ---- 模块 5：最近记录 ----
            SectionTitle("最近记录", extra = "最近 2 条")
            if (recentRecords.isEmpty()) {
                GlassCard { Text("还没有记录，点上方「＋ 记一笔」开始吧", fontSize = 13.sp, color = t.TextSecondary) }
            } else {
                recentRecords.forEach { r ->
                    GlassCard(
                        onClick = { nav.navigate("record_detail/${r.id}") },
                        contentPadding = 14.dp,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(homeMoodEmoji(r.mood), fontSize = 26.sp)
                            Spacer(Modifier.size(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(vm.mask(r.title), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = t.Text, maxLines = 1)
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    "${vm.mask(formatDateCN(r.date))} · ${vm.maskNumber(r.durationMin)} 分钟 · ${vm.mask(r.mood)}",
                                    fontSize = 12.5.sp, color = t.TextSecondary,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(Sp.ListGap))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** 统计概览小卡：标题 + 大号数值 + 单位 */
@Composable
private fun StatCard(label: String, value: String, unit: String) {
    val t = LocalTokens.current
    GlassCard(contentPadding = 14.dp) {
        Text(label, fontSize = 12.sp, color = t.TextSecondary)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = t.AccentStrong, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Text(unit, fontSize = 11.sp, color = t.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
        }
    }
}

/**
 * 最近倒数日大卡片：与倒数日页 Hero 同款实心渐变 + 白色胶囊 tag + 大号天数。
 * 点击进详情；标题、天数、日期均走隐私遮蔽。
 */
@Composable
private fun HeroCountdownCard(vm: AppViewModel, nav: NavController, item: CountdownEntity, info: Anchor) {
    // 与倒数日页 Hero 卡片完全同款（同一套 heroView + HeroCard），保证两处样式一致
    val today = vm.today.value
    HeroCard(heroView(item, info, vm, today), onClick = { nav.navigate("countdown_detail/${item.id}") })
}

/**
 * 选取首页 Hero 倒数日（全部走重复规则引擎）：
 * 1) 今天正好是发生日的项最优先（显示「就是今天」/0 天，不跳下次）；
 * 2) 其后取未终止项中剩余天数最小的；
 * 3) 无未来项时取正数日中距今天最近的；
 * 4) 都不满足时取任意有效项。无效日期一律跳过。
 */
private fun pickHeroCountdown(countdowns: List<CountdownEntity>, today: LocalDate): Pair<CountdownEntity, Anchor>? {
    val valid = countdowns.mapNotNull { c ->
        val a = RecurrenceEngine.anchorFor(c, today)
        if (a.valid) c to a else null
    }
    if (valid.isEmpty()) return null
    val onToday = valid.firstOrNull { it.second.isToday }
    if (onToday != null) return onToday
    val future = valid.filter { !it.second.ended && it.second.remainingDays != null }
        .minByOrNull { it.second.remainingDays ?: Int.MAX_VALUE }
    if (future != null) return future
    val past = valid.filter { !it.second.isToday && it.second.positiveDays != null }
        .minByOrNull { it.second.positiveDays ?: Int.MAX_VALUE }
    if (past != null) return past
    return valid.firstOrNull()
}

/**
 * 连续记录天数：从今天往前逐日检查 date 集合；今天没记录则从昨天算起。
 */
private fun computeStreak(records: List<RecordEntity>, today: LocalDate): Int {
    val dates = records.map { it.date }.toHashSet()
    var cursor = today
    if (!dates.contains(cursor.toString())) cursor = cursor.minusDays(1)
    var streak = 0
    while (dates.contains(cursor.toString())) {
        streak++
        cursor = cursor.minusDays(1)
    }
    return streak
}

/** 心情表情：与日记页 MOODS 映射一致，先匹配更具体的「不开心/超开心」避免被「开心」吞掉 */
private fun homeMoodEmoji(mood: String): String = when {
    mood.contains("超开心") -> "🤩"
    mood.contains("不开心") -> "😞"
    mood.contains("开心") -> "😊"
    mood.contains("一般") -> "😐"
    mood.contains("难过") -> "😢"
    mood.contains("烦躁") -> "😤"
    mood.contains("焦虑") -> "😰"
    mood.contains("生气") -> "😠"
    else -> "😊"
}
