package com.dailyrecord.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dailyrecord.app.AppViewModel
import com.dailyrecord.app.ui.screens.*

private data class TabDef(val route: String, val label: String, val icon: ImageVector, val outlined: ImageVector)
private val TABS = listOf(
    TabDef("home", "首页", Icons.Filled.Home, Icons.Outlined.Home),
    TabDef("countdowns", "倒数日", Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth),
    TabDef("diary", "记录", Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder),
    TabDef("settings", "我的", Icons.Filled.Person, Icons.Outlined.Person),
)

/**
 * 状态栏/导航栏图标颜色跟随 App 的实际明暗主题，而不是系统主题。
 * enableEdgeToEdge() 默认只按系统深浅决定图标色，ColorOS 等 ROM 会直接采用该标志，
 * 导致 App 浅色但系统深色时状态栏字仍为白色。
 */
@Composable
private fun SystemBarAppearance(dark: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
}

@Composable
fun AppRoot(vm: AppViewModel = viewModel()) {
    val settings by vm.settings.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val dark = settings.themeMode == "dark" || (settings.themeMode == "follow_system" && systemDark)
    DailyRecordTheme(themeMode = settings.themeMode, accentColor = settings.accentColor, uiMaterial = settings.uiMaterial) {
        SystemBarAppearance(dark)
        AuroraBackground {
            val bootReady by vm.bootReady.collectAsState()
            // 设置尚未读取完成时不渲染任何内容，避免冷启动先闪出数据再盖上锁屏
            if (!bootReady) return@AuroraBackground
            val nav = rememberNavController()
            val context = LocalContext.current
            val toast by vm.toast.collectAsState()
            val isLocked by vm.isLocked.collectAsState()
            val updateSheet by vm.updateSheet.collectAsState()
            val update by vm.update.collectAsState()
            val updateProgress by vm.updateProgress.collectAsState()
            val pendingOpenDetail by vm.pendingOpenDetail.collectAsState()
            val pendingReminders by vm.pendingReminders.collectAsState()
            val entry by nav.currentBackStackEntryAsState()
            val route = entry?.destination?.route
            val inTabs = route in TABS.map { it.route }

            LaunchedEffect(Unit) { vm.checkUpdate(false) }
            // 通知点击：跳转对应倒数日详情页（一次性消费）
            LaunchedEffect(pendingOpenDetail) {
                val id = pendingOpenDetail
                if (!id.isNullOrBlank()) {
                    nav.navigate("countdown_detail/$id")
                    vm.consumeOpenDetail()
                }
            }

            // 上滑隐藏底部导航：监听内容区滚动方向
            val autoHideNav = settings.autoHideNav
            var barVisible by remember { mutableStateOf(true) }
            LaunchedEffect(autoHideNav) { if (!autoHideNav) barVisible = true }
            val scrollConnection = remember(autoHideNav) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (autoHideNav) {
                            if (available.y < -2f) barVisible = false   // 上滑 → 隐藏
                            else if (available.y > 2f) barVisible = true  // 下滑 → 显示
                        }
                        return Offset.Zero
                    }
                }
            }

            val density = androidx.compose.ui.platform.LocalDensity.current
            // 顶部避开状态栏；底部导航单独用 navigationBarsPadding，避免被手势条/导航栏截断
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().statusBarsPadding().nestedScroll(scrollConnection)) {
                    NavHost(
                        nav,
                        startDestination = "home",
                        enterTransition = { fadeIn(tween(220)) + scaleIn(initialScale = 0.94f, animationSpec = tween(220)) },
                        exitTransition = { fadeOut(tween(160)) + scaleOut(targetScale = 0.96f, animationSpec = tween(160)) },
                        popEnterTransition = { fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(220)) },
                        popExitTransition = { fadeOut(tween(160)) + scaleOut(targetScale = 0.94f, animationSpec = tween(160)) },
                    ) {
                        composable("home") { HomeScreen(vm, nav, barVisible) }
                        composable("countdowns") { CountdownListScreen(vm, nav, barVisible) }
                        composable("countdown_new") { CountdownFormScreen(vm, nav, null) }
                        composable("countdown_edit/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                            CountdownFormScreen(vm, nav, it.arguments?.getString("id"))
                        }
                        composable("countdown_detail/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                            CountdownDetailScreen(vm, nav, it.arguments?.getString("id"))
                        }
                        composable("diary") { DiaryHomeScreen(vm, nav, barVisible) }
                        composable("record_new") { RecordFormScreen(vm, nav, null) }
                        composable("record_edit/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                            RecordFormScreen(vm, nav, it.arguments?.getString("id"))
                        }
                        composable("record_detail/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                            RecordDetailScreen(vm, nav, it.arguments?.getString("id"))
                        }
                        composable("stats") { StatsScreen(vm, nav) }
                        composable("settings") { SettingsScreen(vm, nav) }
                        composable("export") { ExportScreen(vm, nav) }
                    }
                }

                // 悬浮底部导航：贴底 + 明确避让系统导航栏，确保完整显示
                // 开关开启时：上滑隐藏、下滑显示，带滑入滑出动画
                AnimatedVisibility(
                    visible = inTabs && (!autoHideNav || barVisible),
                    enter = slideInVertically(initialOffsetY = { it }, animationSpec = androidx.compose.animation.core.tween(300)) + fadeIn(animationSpec = androidx.compose.animation.core.tween(300)),
                    exit = slideOutVertically(targetOffsetY = { it }, animationSpec = androidx.compose.animation.core.tween(300)) + fadeOut(animationSpec = androidx.compose.animation.core.tween(300)),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Box(
                        Modifier.fillMaxWidth().navigationBarsPadding().then(
                            if (isCouiMaterial()) {
                                // COUI：胶囊离导航条 6dp，顶部留 14dp 放投影（参考 Ui.navigationBar）
                                Modifier.padding(top = Coui.NAV_SHADOW_ROOM_DP.dp, bottom = Coui.NAV_BOTTOM_DP.dp)
                            } else {
                                Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            }
                        ),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        FloatingTabBar(current = route ?: "", onSelect = { target ->
                            if (target != route) {
                                nav.navigate(target) {
                                    // 切 tab 时弹掉中间栈到首页 tab，避免返回键沿历史逐页回退
                                    // 不保存/恢复状态：每次切 tab 页面重新组合，滚动位置归零从顶端显示
                                    popUpTo("home") { saveState = false }
                                    launchSingleTop = true
                                    restoreState = false
                                }
                            }
                        })
                    }
                }
                if (updateSheet && update.info != null) {
                    UpdateSheet(
                        info = update.info!!,
                        progress = updateProgress,
                        onDismiss = { vm.dismissUpdateSheet() },
                        onUpdate = { vm.startUpdate(update.info!!) },
                        onInstall = { vm.installDownloaded(update.info!!) },
                    )
                }
                // 应用内提醒弹窗：基于 HeroCard 样式，逐条查看，可「不再提醒」
                if (pendingReminders.isNotEmpty() && updateSheet.not()) {
                    ReminderSheet(
                        items = pendingReminders,
                        vm = vm,
                        today = vm.today.value,
                        onOpenDetail = { id ->
                            vm.dismissReminders()
                            nav.navigate("countdown_detail/$id")
                        },
                        onDismiss = { vm.dismissReminders() },
                        onDisable = { vm.disableReminder(it) },
                    )
                }
                if (toast != null) {
                    // 有控件顶边锚点：水平居中、toast 底边严格在控件顶边上方（上方空间不足则下方）。
                    // 无锚点（VM 内部/异步提示）：屏幕正中央（水平 + 纵向都居中）。
                    // 用 Alignment 做水平居中、固定估算高度算竖向位置，避免首帧尺寸为 0 导致的闪跳。
                    val anchorTopY = toast!!.anchorTopY
                    val gapPx = with(density) { 10.dp.toPx() }
                    val topSafePx = with(density) { 56.dp.toPx() }
                    val estimatedH = with(density) { 44.dp.toPx() } // toast 单行高度估算(13sp字+上下padding)
                    val yOffsetPx = if (anchorTopY != null) {
                        // toast 顶边 = yOffset；底边 = yOffset + estimatedH <= 控件顶边 - gap
                        val aboveY = anchorTopY - estimatedH - gapPx
                        val placeAbove = aboveY >= topSafePx
                        (if (placeAbove) aboveY else anchorTopY + estimatedH + gapPx).coerceAtLeast(0f)
                    } else 0f
                    val isDarkToast = LocalDark.current
                    // 深色模式：深色实底白字；浅色模式：浅灰底 90% 不透明。两种模式都有灰色描边。
                    val toastBg = if (isDarkToast) Color(0xFF1C1C1E) else Color(0xE6F2F3F5)
                    val toastFg = if (isDarkToast) Color.White else Color(0xFF1C1C1E)
                    val toastBorder = if (isDarkToast) Color(0xFF6B7078) else Color(0xFFD0D4D9)
                    Box(
                        modifier = Modifier
                            .align(if (anchorTopY != null) Alignment.TopCenter else Alignment.Center)
                            .offset { androidx.compose.ui.unit.IntOffset(0, yOffsetPx.toInt()) }
                            .background(toastBg, RoundedCornerShape(20.dp))
                            .border(1.dp, toastBorder, RoundedCornerShape(20.dp))
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Text(toast!!.message, color = toastFg, fontSize = 13.sp)
                    }
                    LaunchedEffect(toast) { kotlinx.coroutines.delay(1800); vm.clearToast() }
                }
                // 锁屏遮罩：冷启动 / 从后台返回时盖住全部内容，验证通过才移除
                if (isLocked) LockOverlay(vm)

                // Tab 首页统一返回处理：
                // 1) 开启「上滑隐藏导航栏」且当前导航栏处于隐藏态时，第一次返回只恢复导航栏与新增按钮；
                // 2) 其余情况直接把任务切到后台（回到桌面），不沿 Tab 历史栈逐页回退；
                // 3) 二级/三级页面 inTabs=false，不在此处理，保持系统默认「回到上一页」。
                // 锁屏遮罩显示时禁用本处理器（由 LockOverlay 的 BackHandler 吞掉返回），避免误退出。
                // 放在 NavHost 之后组合，保证本回调在返回键分发时优先于 NavController 的栈回退回调。
                BackHandler(enabled = inTabs && !isLocked) {
                    // 更新弹窗显示时吞掉返回，避免误退出或误切页；关闭由弹窗自身处理
                    if (updateSheet && update.info != null) return@BackHandler
                    // 隐藏态优先恢复底栏与 FAB，不退出
                    if (autoHideNav && !barVisible) {
                        barVisible = true
                        return@BackHandler
                    }
                    // 首页返回退到后台，保留进程与页面状态
                    val activity = context.findActivity()
                    if (activity != null) {
                        activity.moveTaskToBack(true)
                    } else {
                        // 极少数场景拿不到 Activity 时，退回系统桌面，避免返回键完全无响应
                        context.startActivity(
                            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
        }
    }
}

/** 安装包大小展示：字节 → KB / MB */
private fun formatApkSize(bytes: Long): String = when {
    bytes <= 0 -> "大小未知"
    bytes < 1024L * 1024L -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

/** 从 Compose 的 Context 向上查找承载当前窗口的 Activity。 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 两种材质共用的底栏宽度：保证经典毛玻璃与晶透磨砂左右边距一致。 */
@Composable
private fun tabBarWidth(): Dp {
    val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
    return maxOf(
        Coui.NAV_MIN_WIDTH_DP.dp,
        minOf(screenW * Coui.NAV_WIDTH_RATIO, screenW - Coui.NAV_MIN_MARGIN_DP.dp * 2),
    )
}

/** 两种材质共用的底栏条目：图标、字号、字重、颜色完全一致，切换材质只改变底板外观。 */
@Composable
private fun RowScope.TabBarItem(tab: TabDef, active: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    // 深色模式未选中项用纯白；浅色模式沿用 TextSecondary，保证白色底栏上可读
    val fg = if (active) t.Accent else if (LocalDark.current) Color.White else t.TextSecondary
    Column(
        Modifier.weight(1f).fillMaxHeight().noRippleClickable { if (!active) onClick() },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(tab.icon, contentDescription = tab.label, tint = fg, modifier = Modifier.size(23.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            tab.label,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
        )
    }
}

/**
 * 晶透磨砂底栏：按参考仓库 Ui.navigationBar() 的底板尺寸/颜色/投影还原。
 * 背景为近乎不透明的白色胶囊（暗色为 #1A1A1A + 1dp 描边），叠上亮下暗渐变 tint，
 * 对应参考 Frosted.drawTint()；图标与文字走共用的 TabBarItem，与经典毛玻璃完全一致。
 */
@Composable
private fun CouiTabBar(current: String, onSelect: (String) -> Unit) {
    val dark = LocalDark.current
    val pillW = tabBarWidth()
    val shape = RoundedCornerShape(Coui.NAV_RADIUS_DP.dp)
    val base = if (dark) Color(0xF21A1A1A) else Color(0xF2FFFFFF)
    val tintTop = if (dark) Color(0x22FFFFFF) else Color(0x92FFFFFF)
    val tintBottom = if (dark) Color(0x08FFFFFF) else Color(0x64FFFFFF)
    Box(
        Modifier.width(pillW).height(Coui.NAV_HEIGHT_DP.dp)
            .shadow(
                Coui.NAV_ELEVATION_DP.dp, shape, clip = false,
                ambientColor = Color(0x33000000), spotColor = Color(0x33000000),
            )
            .background(base, shape)
            .then(if (dark) Modifier.border(1.dp, Coui.DARK_NAV_EDGE, shape) else Modifier),
    ) {
        Box(Modifier.matchParentSize().clip(shape).background(Brush.verticalGradient(listOf(tintTop, tintBottom))))
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TABS.forEach { tab ->
                TabBarItem(tab, current == tab.route) { onSelect(tab.route) }
            }
        }
    }
}

@Composable
private fun FloatingTabBar(current: String, onSelect: (String) -> Unit) {
    if (isCouiMaterial()) {
        CouiTabBar(current, onSelect)
        return
    }
    val t = LocalTokens.current
    val dark = LocalDark.current
    // v2.9.1 原始底栏：22.dp 圆角 + GlassBar 色 + 双层渐变雾面
    val barShape = RoundedCornerShape(22.dp)
    val barFill = if (dark) 0.75f else 0.72f
    val barTop = (barFill * 1.45f).coerceAtMost(0.98f)
    val barBottom = (barFill * 1.3f).coerceAtMost(0.96f)
    val barTint = t.GlassBar
    val barBgModifier = Modifier.surfaceGlass(
        shape = barShape,
        classicTint = barTint,
        fill = barFill,
        stroke = 0.18f,
        elev = 12.dp,
    )

    Box(Modifier.width(tabBarWidth()).height(66.dp)) {
        Box(Modifier.matchParentSize().then(barBgModifier))
        Row(
            Modifier.fillMaxWidth().height(66.dp).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TABS.forEach { tab ->
                TabBarItem(tab, current == tab.route) { onSelect(tab.route) }
            }
        }
    }
}

@Composable
private fun UpdateSheet(
    info: com.dailyrecord.app.util.VersionInfo,
    progress: Int,
    onDismiss: () -> Unit,
    onUpdate: () -> Unit,
    onInstall: () -> Unit,
) {
    val t = LocalTokens.current
    val context = LocalContext.current
    // 历史更新日志：点按钮时按需拉取，不阻塞更新弹窗主流程
    var showHistory by remember { mutableStateOf(false) }
    var historyList by remember { mutableStateOf<List<com.dailyrecord.app.util.VersionHistory>>(emptyList()) }
    var historyLoading by remember { mutableStateOf(false) }
    LaunchedEffect(showHistory) {
        if (showHistory && historyList.isEmpty() && !historyLoading) {
            historyLoading = true
            historyList = com.dailyrecord.app.util.UpdateManager(context).loadHistory()
            historyLoading = false
        }
    }
    // 弹窗期间吞掉返回：在二级页面时 AppRoot 的 Tab 返回处理器禁用，避免穿透到底层页面
    BackHandler(enabled = showHistory.not()) { if (showHistory) showHistory = false }
    val downloading = progress in 0..99       // 真正下载中
    val downloadDone = progress == 100         // 下载完成，等待安装
    // 高对比实色背景：深色用冷墨、浅色用白，确保文字清晰
    val cardBg = if (LocalDark.current) Color(0xFF1C2433) else Color(0xFFFFFFFF)
    val cardFg = if (LocalDark.current) Color(0xFFEDF1FB) else Color(0xFF222A3E)
    val cardSub = if (LocalDark.current) Color(0xFF9BA7C0) else Color(0xFF5C6880)
    // 下载完成后允许点遮罩关闭；真正下载中也允许关闭（仅停止显示，不中断系统下载）
    Box(Modifier.fillMaxSize().background(Color(0xAA000000)).noRippleClickable(enabled = !info.force) { onDismiss() }, contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.padding(16.dp).clip(RoundedCornerShape(24.dp)).background(cardBg)
                .border(1.dp, t.Accent.copy(alpha = 0.25f), RoundedCornerShape(24.dp))
                .padding(20.dp).noRippleClickable(enabled = false) {},
        ) {
            Text(
                when {
                    downloading -> "正在下载更新 v${info.version}"
                    downloadDone -> "下载完成 v${info.version}"
                    else -> "发现新版本 v${info.version}"
                },
                fontSize = 19.sp, fontWeight = FontWeight.Bold, color = cardFg,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(
                    if (info.publishedAt.isNotBlank()) "发版 ${info.publishedAt}" else null,
                    "安装包 ${formatApkSize(info.apkSize)}",
                ).joinToString("　·　"),
                fontSize = 11.5.sp, color = cardSub,
            )
            Spacer(Modifier.height(10.dp))
            if (downloading) {
                val pct = progress.coerceIn(0, 99)
                // 进度值本身已按 60ms 平滑爬升，这里只做短插值消除绘制抖动，避免数字明显滞后
                val animatedPct by animateFloatAsState(
                    targetValue = pct.toFloat(),
                    animationSpec = tween(durationMillis = 120),
                    label = "updateProgress",
                )
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { animatedPct / 100f },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
                    color = t.Accent, trackColor = t.Accent.copy(alpha = 0.16f),
                )
                Spacer(Modifier.height(8.dp))
                Text("已下载 ${animatedPct.toInt()}%", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cardFg)
                Spacer(Modifier.height(6.dp))
                Text("下载完成后将自动弹出安装界面；若未安装可再次点击安装。", fontSize = 12.sp, color = cardSub)
            } else if (downloadDone) {
                Text("更新包已下载完成，点击安装即可继续。若刚才未安装，可再次点击安装按钮。", fontSize = 13.sp, color = cardSub)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!info.force) Box(Modifier.weight(1f)) { SecondaryButton("取消", height = 46.dp, onClick = onDismiss) }
                    Box(Modifier.weight(1f)) { PrimaryButton("安装", height = 46.dp, onClick = onInstall) }
                }
            } else {
                info.changelog.take(4).forEachIndexed { i, item ->
                    Text("${i + 1}. $item", fontSize = 13.5.sp, color = cardSub, modifier = Modifier.padding(vertical = 2.dp))
                }
                Spacer(Modifier.height(14.dp))
                PrimaryButton("立即更新", onClick = onUpdate)
                Spacer(Modifier.height(10.dp))
                SecondaryButton("查看全部历史更新日志", height = 42.dp, onClick = { showHistory = true })
                if (!info.force) {
                    Spacer(Modifier.height(10.dp))
                    Text("稍后再说", fontSize = 13.sp, color = cardSub, modifier = Modifier.align(Alignment.CenterHorizontally).noRippleClickable { onDismiss() })
                }
            }
        }
        // 历史更新日志弹层：覆盖遮罩之上，可滚动查看所有版本
        if (showHistory) {
            Box(
                Modifier.fillMaxSize().background(Color(0xEE000000)).noRippleClickable { showHistory = false },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier.fillMaxWidth().fillMaxHeight(0.82f).padding(16.dp)
                        .clip(RoundedCornerShape(24.dp)).background(cardBg)
                        .border(1.dp, t.Accent.copy(alpha = 0.25f), RoundedCornerShape(24.dp))
                        .padding(16.dp).noRippleClickable(enabled = false) {},
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("历史更新日志", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = cardFg, modifier = Modifier.weight(1f))
                        Text("关闭", fontSize = 13.sp, color = t.Accent, modifier = Modifier.noRippleClickable { showHistory = false })
                    }
                    Spacer(Modifier.height(10.dp))
                    when {
                        historyLoading -> Text("正在加载历史日志…", fontSize = 13.sp, color = cardSub, modifier = Modifier.align(Alignment.CenterHorizontally).padding(20.dp))
                        historyList.isEmpty() -> Text("暂无历史日志（网络异常）", fontSize = 13.sp, color = cardSub, modifier = Modifier.align(Alignment.CenterHorizontally).padding(20.dp))
                        else -> LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                            items(historyList, key = { it.version }) { h ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("v${h.version}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = t.Accent)
                                        Spacer(Modifier.width(8.dp))
                                        textMeta(h.publishedAt, h.buildNumber, cardSub)
                                    }
                                    val lines = h.changelog.ifEmpty { listOf(h.title) }
                                    lines.forEachIndexed { i, line ->
                                        Text("${i + 1}. $line", fontSize = 12.5.sp, color = cardSub, modifier = Modifier.padding(top = 3.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 历史日志版本元信息（日期 + build） */
@Composable
private fun textMeta(publishedAt: String, buildNumber: Int, color: Color) {
    val parts = listOfNotNull(
        publishedAt.takeIf { it.isNotBlank() }?.let { "发布 ${it.take(10)}" },
        if (buildNumber > 0) "build $buildNumber" else null,
    )
    Text(parts.joinToString(" · "), fontSize = 10.5.sp, color = color)
}

/** 应用内提醒弹窗：基于 HeroCard 样式展示到期倒数日，支持逐条查看与「不再提醒」 */
@Composable
private fun ReminderSheet(
    items: List<com.dailyrecord.app.data.CountdownEntity>,
    vm: AppViewModel,
    today: java.time.LocalDate,
    onOpenDetail: (String) -> Unit,
    onDismiss: () -> Unit,
    onDisable: (String) -> Unit,
) {
    var index by remember { mutableStateOf(0) }
    val safeIndex = index.coerceIn(0, items.size - 1)
    val current = items[safeIndex]
    GlassDialog(title = "倒数日提醒", onDismiss = onDismiss) {
        HeroCard(view = heroView(current, vm.anchorFor(current, today), vm, today))
        Spacer(Modifier.height(12.dp))
        if (items.size > 1) {
            Text(
                "${safeIndex + 1} / ${items.size}",
                fontSize = 12.sp, color = LocalTokens.current.TextSecondary,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                SecondaryButton("不再提醒", height = 44.dp) {
                    onDisable(current.id)
                    if (items.size == 1) onDismiss() else if (safeIndex >= items.size - 2) index = 0
                }
            }
            Box(Modifier.weight(1f)) {
                PrimaryButton(if (safeIndex < items.size - 1) "下一个" else "查看详情", height = 44.dp) {
                    if (safeIndex < items.size - 1) index++ else onOpenDetail(current.id)
                }
            }
        }
    }
}
