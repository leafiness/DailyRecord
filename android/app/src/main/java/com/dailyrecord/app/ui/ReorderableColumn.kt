package com.dailyrecord.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 滑动露出动作按钮的默认宽度。
 *
 * 这是「裁判层」（ReorderableColumn 的 snap 阈值）与「展示层」（SwipeableRow 的按钮宽度）
 * 的唯一共享常量。两边必须用同一个值，否则会出现「松手 snap 到 80px 但按钮只有 64px 宽」的错位。
 */
val SwipeRevealWidthDefault: Dp = 80.dp

/**
 * 单一 pointerInput 内的手势方向状态。
 *
 * NONE      抬起前既没判出横向也没判出纵向（快速轻点），不 consume，保留 GlassCard 点击
 * HORIZONTAL 横向超过 slop 且 |dx| > |dy|，consume 事件并跟手平移内容
 * VERTICAL   纵向超过 slop 且 |dy| > |dx|，绝不 consume，交还 verticalScroll
 */
private enum class SwipeDirection { NONE, HORIZONTAL, VERTICAL }

/**
 * 把 onGloballyPositioned 给出的「当前滚动位置下的列顶部窗口 Y」还原为 scroll = 0 时的稳定基准。
 *
 * 布局回调发生在滚动已经生效之后，所以必须把当前 scroll 值加回去；这个基准不随滚动变化，
 * 后续所有位置推导都以它为原点，避免把滚动位移重复计入手指坐标。
 */
private fun columnTopAtZero(topInWindow: Float, scrollValue: Float): Float = topInWindow + scrollValue

/**
 * 某一行 Box 的布局顶部在窗口中的 Y（不含 graphicsLayer 的位移/缩放）。
 */
private fun rowWindowTopY(
    columnTopAtZero: Float,
    scrollValue: Float,
    index: Int,
    rowHeightPx: Float,
): Float = columnTopAtZero - scrollValue + index * rowHeightPx

/**
 * 由手指窗口坐标推导 hover 目标行。
 *
 * fingerContentY 是手指在列表内容坐标系中的位置；减去抓取偏移后得到的就是
 * 「被拖行顶部跟随手指时应处的内容坐标」，四舍五入到最近一行即为落点。
 * 结果被钳制在 [0, lastIndex]，因此拖出列表上下边界只会锁定首/末行，不会跳到相反端点。
 */
private fun resolveHoverIndex(
    fingerWindowY: Float,
    columnTopAtZero: Float,
    scrollValue: Float,
    grabOffsetY: Float,
    rowHeightPx: Float,
    lastIndex: Int,
): Int? {
    if (lastIndex < 0 || rowHeightPx <= 0f) return null
    val fingerContentY = fingerWindowY - (columnTopAtZero - scrollValue)
    return ((fingerContentY - grabOffsetY) / rowHeightPx)
        .roundToInt()
        .coerceIn(0, lastIndex)
}

/**
 * 长按拖动排序列表（兼容旧签名：row lambda 只接收 item / isDragging）。
 *
 * 保留此重载是为了不动既有调用点；内部 delegating 到带滑动能力的新重载，
 * swipeEnabled 固定为 false，因此旧调用方行为完全不变。
 */
@Composable
fun <T> ReorderableColumn(
    items: List<T>,
    itemKey: (T) -> Any,
    itemHeight: Dp = 82.dp,
    enabled: Boolean = true,
    scrollState: ScrollState? = null,
    onReorder: (from: Int, to: Int) -> Unit,
    row: @Composable (item: T, isDragging: Boolean) -> Unit,
) {
    ReorderableColumn(
        items = items,
        itemKey = itemKey,
        itemHeight = itemHeight,
        enabled = enabled,
        scrollState = scrollState,
        swipeEnabled = false,
        onSwipeStateChange = { _, _, _ -> },
        onReorder = onReorder,
    ) { item, isDragging, _ -> row(item, isDragging) }
}

/**
 * 长按拖动排序 + 横向滑动 reveal 的统一裁判列表。等高行，拖动时其他项让位，松手提交新顺序。
 *
 * ## 手势模型（四态互斥，全部在每行唯一的 pointerInput 内裁决）
 *
 * 1. `awaitFirstDown(requireUnconsumed = false)` 记录起点与 downId；
 * 2. 方向裁判阶段：`awaitPointerEvent(PointerEventPass.Main)` 逐事件比较累计 |dx| / |dy| 与 touchSlop。
 *    - `|dx| > slop && |dx| > |dy|` → HORIZONTAL：锁定横向，**consume 事件**，跟手更新 offset，
 *      松手按过半阈值 snap 到 0 / +reveal / -reveal，并以 settled=true 回调；
 *    - `|dy| > slop && |dy| > |dx|` → VERTICAL：**绝不 consume**，直接退出本手势交还 verticalScroll，
 *      不启动长按拖动；
 *    - 超时仍未判出方向（手指基本没动）→ NONE 分支：启动原长按拖动逻辑；
 *    - 抬起前无任何方向且未超时 → 直接退出，不 consume，GlassCard 的 onClick 照常生效。
 * 3. 拖动只在「纵向静止 + 长按超时」后启动；拖动开始先把 swipe offset 归零并通知上层，
 *    因此「先横后竖」不会误触发拖动、「长按后横滑」也不会误归档。
 *
 * HORIZONTAL 与 VERTICAL 一旦判定即互斥锁定：横向跟手期间忽略纵向分量，拖动期间忽略横向分量。
 * 多指触摸只跟踪第一根手指的 downId，其余指针不参与裁决也不被 consume，避免串位。
 *
 * ## 跟手与落位模型（沿用原实现）
 *
 * pointerInput 放在 graphicsLayer 之前，change.position 处于未施加 translationY / scale 的
 * 布局坐标系；dragAmount 用相邻两帧的 position.y 差值计算，天然跟手无滞后。
 * 被拖行的布局顶在 onDragStart 锁定为常量，不随 index 重算；松手瞬间本地先切成目标顺序并把
 * 动画状态重置，待异步写库后的 items 顺序一致再撤销本地副本，避免「弹回原位再跳新位」的闪帧。
 *
 * 本裁判层只施加拖动的 translationY；横移不在本层施加，而是由 SwipeableRow 前景单独设置
 * translationX。两层各管一个轴，位移不会在同一节点上叠加（这正是按钮与条目重叠的根因）。
 *
 * @param itemKey 数据项的唯一稳定 key；用它作为 Composable 身份，避免按 index 复用导致动画串位
 * @param swipeEnabled 是否启用横向滑动；默认 false 保证旧调用兼容
 * @param swipeRevealWidth 单侧露出的宽度，快照阈值为其一半；应与 SwipeableRow 的 revealWidth 一致
 * @param onSwipeStateChange (id, offsetPx, settled)：跟手期间 settled=false，snap 完成 settled=true
 * @param collapseRowId 传入某行 id 后该行会动画归零（用于上层「展开态点击内容先收起」）；
 *                      上层收到 (id, 0f, true) 回调后应把本参数置回 null，避免重复触发
 * @param onReorder 传入 (fromIndex, toIndex)，由调用方重排数据并写入持久化
 * @param row 行内容；offsetPx 为当前横向位移（px），未展开或拖动中为 0f
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <T> ReorderableColumn(
    items: List<T>,
    itemKey: (T) -> Any,
    itemHeight: Dp = 82.dp,
    enabled: Boolean = true,
    scrollState: ScrollState? = null,
    swipeEnabled: Boolean = false,
    swipeRevealWidth: Dp = SwipeRevealWidthDefault,
    onSwipeStateChange: (id: String, offsetPx: Float, settled: Boolean) -> Unit = { _, _, _ -> },
    collapseRowId: String? = null,
    onReorder: (from: Int, to: Int) -> Unit,
    row: @Composable (item: T, isDragging: Boolean, offsetPx: Float) -> Unit,
) {
    val density = LocalDensity.current
    val hPx = with(density) { itemHeight.toPx() }
    val revealPx = with(density) { swipeRevealWidth.toPx() }
    val edgePx = with(density) { 110.dp.toPx() }
    // 按帧推进的小步长：跟屏幕刷新同步，滑动更连续，也不会一下冲过头
    val maxScrollStep = with(density) { 5.dp.toPx() }
    // 屏幕高度（px），float 避免与 px 计算时类型歧义
    val screenHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }

    // pointerInput / LaunchedEffect 的 lambda 不随普通重组刷新，所有跨回调共享的动态量
    // 必须由 State 承载，读 .value 才能拿到最新快照。
    val draggingState = remember { mutableStateOf<Int?>(null) }
    val fingerWindowYState = remember { mutableFloatStateOf(0f) }
    val grabOffsetYState = remember { mutableFloatStateOf(0f) }
    val draggingOriginalTopYState = remember { mutableFloatStateOf(0f) }
    val columnTopAtZeroState = remember { mutableFloatStateOf(0f) }
    // 松手后本地先切成目标顺序；等真实数据换序后再撤销，消除异步写库带来的中间帧
    val visualItemsState = remember { mutableStateOf<List<T>?>(null) }
    // 每次落位自增，作为 key 的一部分强制重建各行，清掉让位动画的中间值
    val commitGenerationState = remember { mutableIntStateOf(0) }

    // 单行展开约束：任何时刻最多一行持有非零 offset。新行开始滑动时，旧行会自动动画归零。
    // 这是组件层自带的约束；上层 onSwipeStateChange 只用于业务侧（如展开态屏蔽点击），
    // 不需要也不应该再维护一份 offset 状态。
    val activeSwipeIdState = remember { mutableStateOf<String?>(null) }

    val dragging = draggingState.value
    val scrollValue = (scrollState?.value ?: 0).toFloat()
    val visualItems = visualItemsState.value ?: items
    val hover: Int? = if (dragging == null) {
        null
    } else {
        resolveHoverIndex(
            fingerWindowY = fingerWindowYState.value,
            columnTopAtZero = columnTopAtZeroState.value,
            scrollValue = scrollValue,
            grabOffsetY = grabOffsetYState.value,
            rowHeightPx = hPx,
            lastIndex = visualItems.lastIndex,
        )
    }
    // 被拖行相对「拖拽开始时锁定的布局顶」的位移；scroll 变化会由本式自动重算，无需位移补偿。
    // 这里用锁定值而不是 dragging * hPx，避免拖动期间 index 变化导致位移基准漂移。
    val dragOffsetY = if (dragging == null) {
        0f
    } else {
        fingerWindowYState.value -
            (columnTopAtZeroState.value - scrollValue) -
            grabOffsetYState.value -
            draggingOriginalTopYState.value
    }

    // 拖到屏幕上下边缘时持续滚动整个列表，直到页面真实顶/底（或手指离开边缘）。
    // 循环内只读 fingerWindowY 判断方向并推进 scroll，绝不修改 hover / dragOffsetY：
    // 它们是 scrollState.value 的派生值，滚动后自然跟着更新。
    LaunchedEffect(dragging, scrollState) {
        val state = scrollState
        if (draggingState.value == null || state == null) return@LaunchedEffect
        while (true) {
            if (draggingState.value == null) break
            val fingerY = fingerWindowYState.value
            val delta = when {
                fingerY < edgePx -> -(edgePx - fingerY).coerceAtMost(maxScrollStep)
                fingerY > screenHeightPx - edgePx ->
                    (fingerY - (screenHeightPx - edgePx)).coerceAtMost(maxScrollStep)
                else -> 0f
            }
            if (delta != 0f) {
                val before = state.value
                if (delta < 0f && state.canScrollBackward) {
                    state.scrollTo((before + delta.toInt()).coerceAtLeast(0))
                } else if (delta > 0f && state.canScrollForward) {
                    state.scrollTo(before + delta.toInt())
                }
            }
            // 跟随屏幕刷新节奏推进，避免固定 delay 与绘制帧错位造成的顿挫
            withFrameNanos { }
        }
    }

    // 本地目标顺序与真实数据顺序一致时撤销本地副本；内容相同，撤销不会改变视觉。
    LaunchedEffect(items, visualItems) {
        if (visualItemsState.value == null) return@LaunchedEffect
        if (items.map(itemKey) == visualItems.map(itemKey)) {
            visualItemsState.value = null
        }
    }
    // 写库失败/数据未变化时兜底，避免本地副本永久挡住后续拖动
    LaunchedEffect(visualItems) {
        if (visualItemsState.value == null) return@LaunchedEffect
        delay(1500L)
        if (visualItemsState.value != null) {
            visualItemsState.value = null
        }
    }

    Column(
        Modifier.onGloballyPositioned { coordinates ->
            columnTopAtZeroState.value = columnTopAtZero(
                topInWindow = coordinates.positionInWindow().y,
                scrollValue = (scrollState?.value ?: 0).toFloat(),
            )
        }
    ) {
        visualItems.forEachIndexed { index, item ->
            val itemIdentity = itemKey(item)
            val rowId = itemIdentity.toString()
            val isDragging = dragging == index
            val d = dragging
            val h = hover
            val targetShift = when {
                d == null || h == null || isDragging -> 0f
                d < h && index in (d + 1)..h -> -hPx
                d > h && index in h until d -> hPx
                else -> 0f
            }
            // key 同时绑定数据身份与提交代次：拖动中身份稳定（动画连续），
            // 落位瞬间整行重建（shift/lift 从目标值起步，不把旧 index 的中间值套到新条目）。
            key(itemIdentity, commitGenerationState.value) {
                // 每行独立的 offset Animatable：跟手阶段用 snapTo 零延迟，snap 阶段用 animateTo。
                // 身份 key 保证同一条目在列表里始终拿到同一个 Animatable。
                val swipeAnimatable = remember { Animatable(0f) }
                // awaitEachGesture 的 AwaitPointerEventScope 是 RestrictSuspension 作用域，
                // 里面只能调用该作用域的挂起函数；Animatable 的挂起调用必须借外层 scope 发起。
                val gestureScope = rememberCoroutineScope()
                val isSwipeOwner = activeSwipeIdState.value == rowId
                // 被其它行夺走展开权时动画归零；拖动归零由手势内 snapTo 立即完成。
                LaunchedEffect(isSwipeOwner) {
                    if (!isSwipeOwner && swipeAnimatable.value != 0f) {
                        swipeAnimatable.animateTo(0f, tween(160))
                        onSwipeStateChange(rowId, 0f, true)
                    }
                }
                // 上层「展开态点击内容先收起」入口：只响应指向本行的收起请求，
                // 完成后回调 settled=true 让上层把 collapseRowId 复位。
                LaunchedEffect(collapseRowId) {
                    if (collapseRowId == rowId && swipeAnimatable.value != 0f) {
                        swipeAnimatable.animateTo(0f, tween(160))
                        onSwipeStateChange(rowId, 0f, true)
                        // 收起动画期间若有新行抢占了展开权，绝不能清掉新行的 ownership。
                        if (activeSwipeIdState.value == rowId) activeSwipeIdState.value = null
                    }
                }

                val shift by animateFloatAsState(
                    targetValue = targetShift,
                    animationSpec = tween(110),
                    label = "reorder-shift",
                )
                val lift by animateFloatAsState(
                    targetValue = if (isDragging) 1f else 0f,
                    animationSpec = tween(140),
                    label = "reorder-lift",
                )
                // 在组合期读取 Animatable.value（它是 State 支撑的），offset 变化才能触发重组。
                // 拖动态强制 X=0；该值只透传给 SwipeableRow 前景施加 translationX，
                // 本层 graphicsLayer 不再设置 translationX，避免同一位移被施加两次。
                val swipeOffsetPx = if (isDragging) 0f else swipeAnimatable.value

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(itemHeight)
                        .zIndex(if (isDragging) 2f else 0f)
                        // pointerInput 必须在 graphicsLayer 之前：此时指针坐标处于未施加
                        // translationY / scale 的布局空间，change.position 才是真实手指位移，
                        // 不会被自身位移反馈抵消（否则越拖越飘）。SwipeableRow 前景的 translationX
                        // 同样在本节点下游，不会污染裁判坐标。
                        .pointerInput(index, enabled, swipeEnabled, rowId) {
                            if (!enabled && !swipeEnabled) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downId = down.id
                                val downX = down.position.x
                                val downY = down.position.y
                                val startTime = System.currentTimeMillis()
                                val touchSlop = viewConfiguration.touchSlop
                                val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                                var direction = SwipeDirection.NONE
                                var triggerEvent: PointerEvent? = null

                                // ---- 阶段 1：方向裁判 + 长按等待（此阶段不 consume 任何事件）----
                                while (direction == SwipeDirection.NONE) {
                                    val remaining = longPressTimeout - (System.currentTimeMillis() - startTime)
                                    if (remaining <= 0L) break
                                    // 用超时包住 awaitPointerEvent：手指静止到 timeout 即跳出，进入长按拖动。
                                    // Compose 自身的 waitForLongPress 也是同一手法，取消是安全的。
                                    val event = withTimeoutOrNull(remaining) {
                                        awaitPointerEvent(PointerEventPass.Main)
                                    } ?: break
                                    val change = event.changes.firstOrNull { it.id == downId } ?: continue
                                    if (!change.pressed) return@awaitEachGesture
                                    val dx = change.position.x - downX
                                    val dy = change.position.y - downY
                                    if (abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                                        direction = SwipeDirection.HORIZONTAL
                                        triggerEvent = event
                                    } else if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                                        direction = SwipeDirection.VERTICAL
                                        triggerEvent = event
                                    }
                                }

                                when (direction) {
                                    SwipeDirection.NONE -> {
                                        // ---- 阶段 3a：长按超时且未判出方向 → 原长按拖动 ----
                                        // 本地乐观顺序存在期间不响应新长按；判断必须放在这里而不是协程启动处，
                                        // 撤销本地副本时 key 未变、协程不会重启，否则会把若干行永久留在禁拖态。
                                        if (!enabled || visualItemsState.value != null) return@awaitEachGesture
                                        // 拖动开始先把横移归零并通知上层，避免带着横移拖；
                                        // 也保证「长按后横滑」走的是拖动分支，不会误归档。
                                        gestureScope.launch { swipeAnimatable.snapTo(0f) }
                                        onSwipeStateChange(rowId, 0f, false)
                                        activeSwipeIdState.value = null

                                        draggingState.value = index
                                        grabOffsetYState.value = downY
                                        draggingOriginalTopYState.value = index * hPx
                                        fingerWindowYState.value = rowWindowTopY(
                                            columnTopAtZero = columnTopAtZeroState.value,
                                            scrollValue = (scrollState?.value ?: 0).toFloat(),
                                            index = index,
                                            rowHeightPx = hPx,
                                        ) + downY

                                        var lastY = downY
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Main)
                                            val change = event.changes.firstOrNull { it.id == downId } ?: break
                                            if (!change.pressed) {
                                                // Compose 1.7 的 PointerEventType 没有 Cancel 常量；
                                                // 非 Release 的抬起即视为取消（Unknown 等）。
                                                if (event.type != PointerEventType.Release) {
                                                    draggingState.value = null
                                                } else {
                                                    val from = draggingState.value
                                                    val to = resolveHoverIndex(
                                                        fingerWindowY = fingerWindowYState.value,
                                                        columnTopAtZero = columnTopAtZeroState.value,
                                                        scrollValue = (scrollState?.value ?: 0).toFloat(),
                                                        grabOffsetY = grabOffsetYState.value,
                                                        rowHeightPx = hPx,
                                                        lastIndex = visualItems.lastIndex,
                                                    )
                                                    draggingState.value = null
                                                    if (from != null && to != null && from != to) {
                                                        // 一次批量写：本地顺序、动画代次同时切换，视觉直接落到目标位；
                                                        // 提交链路保持不变，真实数据到达后撤销本地副本
                                                        visualItemsState.value = visualItems.toMutableList().also {
                                                            it.add(to, it.removeAt(from))
                                                        }
                                                        commitGenerationState.value++
                                                        onReorder(from, to)
                                                    }
                                                }
                                                break
                                            }
                                            change.consume()
                                            // 指针增量与布局/绘制/滚动变换无关，天然跟手
                                            fingerWindowYState.value += change.position.y - lastY
                                            lastY = change.position.y
                                        }
                                    }

                                    SwipeDirection.HORIZONTAL -> {
                                        // ---- 阶段 2：横向跟手（锁定横向，忽略纵向分量）----
                                        if (!swipeEnabled) {
                                            // 旧调用方不响应滑动：不 consume，交还父层，
                                            // 与原 detectDragGesturesAfterLongPress 遇横向移动即退出的行为一致。
                                            return@awaitEachGesture
                                        }
                                        activeSwipeIdState.value = rowId
                                        // 以当前 offset 为基准继续（支持在已展开行上反向滑回）
                                        val baseOffset = swipeAnimatable.value
                                        var offset = baseOffset
                                        // 触发方向判定的那一帧也要 consume，否则首段位移会漏给父层滚动
                                        var firstEvent: PointerEvent? = triggerEvent
                                        while (true) {
                                            val event = firstEvent ?: awaitPointerEvent(PointerEventPass.Main)
                                            firstEvent = null
                                            val change = event.changes.firstOrNull { it.id == downId } ?: break
                                            if (!change.pressed) {
                                                val cancelled = event.type != PointerEventType.Release
                                                val target = if (cancelled) {
                                                    0f
                                                } else when {
                                                    offset > revealPx / 2f -> revealPx
                                                    offset < -revealPx / 2f -> -revealPx
                                                    else -> 0f
                                                }
                                                gestureScope.launch { swipeAnimatable.animateTo(target, tween(180)) }
                                                onSwipeStateChange(rowId, target, true)
                                                if (target == 0f) activeSwipeIdState.value = null
                                                break
                                            }
                                            change.consume()
                                            offset = (baseOffset + (change.position.x - downX)).coerceIn(-revealPx, revealPx)
                                            gestureScope.launch { swipeAnimatable.snapTo(offset) }
                                            onSwipeStateChange(rowId, offset, false)
                                        }
                                    }

                                    SwipeDirection.VERTICAL -> {
                                        // ---- 阶段 3b：判定为纵向 → 绝不 consume，直接交还 verticalScroll ----
                                        // 这里不做长按等待：纵向位移已经超过 slop，原 detectDragGesturesAfterLongPress
                                        // 在同等情形下也会取消长按，因此交还滚动是唯一正确行为。
                                        Unit
                                    }
                                }
                            }
                        }
                        .graphicsLayer {
                            // 被拖行不做 shift 动画，直接跟手；其余行走 110ms 让位动画
                            translationY = if (isDragging) dragOffsetY else shift
                            // 横移不在本层施加：SwipeableRow 前景已有 translationX = offsetPx。
                            // 若这里再设一次，前景位移翻倍、底层按钮被带离边缘，就会与条目重叠。
                            // 这一层绝不能设置 shadowElevation：
                            // 1) graphicsLayer 未指定 shape，Android 用 RectangleShape 作 outline，
                            //    阴影是直角的；2) 本层高度是「行高 + 行间距」的整格，比真正的
                            //    卡片高 12dp，阴影会向卡片下方多伸出一截。浅色主题下系统黑影
                            //    透过半透明玻璃卡片，就表现为卡片外的灰色矩形底框。
                            // 拖动抬升的阴影统一由卡片自身（GlassCard）的圆角阴影承担。
                            shadowElevation = 0f
                            val s = 1f + 0.03f * lift
                            scaleX = s
                            scaleY = s
                        },
                ) {
                    row(item, isDragging, swipeOffsetPx)
                }
            }
        }
    }
}
