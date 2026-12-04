# 「日常记录」APP 归档功能 — 增量架构设计与任务分解

> 架构师：高见远（Gao） · 版本：v1.2（最终口径） · 目标：以最小侵入方式交付归档能力
> 配套图：`docs/archive-feature-class.mermaid`、`docs/archive-feature-sequence.mermaid`
> v1.1 变更：新增 A.7 结束态自动归档设计。
> v1.2 收敛（按 team-lead 拍板）：**不加 `autoArchivedAt` 列、DB 保持 v11、无迁移**；防重入改为交互约束——结束态条目移出归档时弹窗提示「请先编辑至非结束状态」，用户选择"再次结束再归档"。全文已按此口径统一。

---

## 0. 代码事实核对（精读结论，非推测）

以下事实均来自逐行精读，**纠正了任务说明中的两处描述偏差**，后续设计以此为准。

| # | 文件:行 | 确认事实 | 对设计的影响 |
|---|---------|----------|--------------|
| F1 | `Entities.kt:83-90` | `CategoryEntity` 仅 `id/name/icon/color/createdAt`，**无 `builtin` 字段**（v10 已删） | 不能用标志位识别归档分类，必须用固定 id 常量 |
| F2 | `AppViewModel.kt:470,492` | `updateCategory`/`removeCategory` 用 `it.category == item.name` 匹配记录 | **关键**：`countdowns.category` 存的是分类 **name**，不是 id。判定归档必须比对 `"归档"` 字符串，比对 id 无效 |
| F3 | `AppViewModel.kt:136-149` | 内置分类 `builtin-0..3` 由 `seeded("categories")` 控制播种；`clearAllData()` 会 `resetSeeded()` 并清空分类 | 归档分类必须独立于 `seeded` 幂等补齐，否则清空数据后消失 |
| F4 | `CountdownScreens.kt:335-345` | 筛选栏 = `listOf("全部") + (fromData + fromCats).distinct()`；`visible` 按 `category == filter`；`canDrag = filter == "全部"` | 只要归档分类在 categories 表中，"归档" chip 自动出现；归档区天然不可拖动 |
| F5 | `CountdownScreens.kt:376-388` | 列表用 `ReorderableColumn`，行是 `Box(高度=CountRowHeight) + GlassCard(onClick=导航详情)` | 滑动手势应包裹此行；点击导航仅在不展开时生效 |
| F6 | `ReorderableColumn.kt:229-277` | 每行 `pointerInput(index, enabled)` 内用 `detectDragGesturesAfterLongPress`；`pointerInput` 在 `graphicsLayer` **之前**；`enabled=false` 直接 return | 新增横向手势需与长按拖动**同一处裁判**，避免跨层 consume 时序不确定（详见 §A.1） |
| F7 | `ReorderableColumn.kt` 全项目搜索 | **仅 `CountdownScreens.kt:376` 一处调用** | 手势改造影响面极小，可安全调整签名 |
| F8 | `CountdownScreens.kt:953,1177-1297` | 分类管理对话框 `CategoryManageDialog` **定义在倒计时表单内**，由 `CountdownFormScreen` 调用；`SettingsScreens.kt` 无分类管理 | ⚠️ 纠正任务说明：分类管理不在 `SettingsScreens.kt`，改动落在 `CountdownScreens.kt` |
| F9 | `AppViewModel.kt:168-174` + `Notifier.kt:38-52` | 提醒取 `countdownDao().all().first()` 全量；`dueItems` 只按 `remindDays/anchor` 过滤 | 归档项**目前仍会提醒**，需在 `dueItems` 一处过滤即可同时修复通知与应用内弹窗 |
| F10 | `HomeScreen.kt:52,76,84-85,168,252-267` | 首页 Hero、即将到来、倒数日统计均直接用 `countdowns` 全量 | 需显式排除归档，否则归档项占据首页与"即将到来" |
| F11 | `CountdownWidget.kt:63,70` / `WidgetConfigActivity.kt:51` | Widget 与配置页均取全量，按 `selectedId` 找条目 | 归档后已绑定的卡片仍显示，需在两处过滤并做选中项回落 |
| F12 | `Design.kt:99-108,40-71` | `categoryIconKey/categoryColor` 按 **name** 在 categories 中查找，找不到才走内置兜底 | 归档分类入库后自动获得图标颜色；建议补一个 key 避免兜底为 `pin` |
| F13 | `AppViewModel.kt:310-323` | `reorderCountdowns` 遍历**全部**记录，不在 `orderedIds` 中的分配递增序号（沉底） | 归档项每次拖动都会被推到末尾；建议改为只写 `orderedIds` 内的项 |
| F14 | `AppViewModel.kt:668-673,750-860` | 导入直接 `insertAll(categories)`，**无同名校验**；导出包含全部分类与倒数日 | 导入含"归档"的备份会生成第二个归档分类，需在 `commitImport` 过滤 |
| F15 | `Database.kt:10-14,204` | DB version = 11，迁移链到 `MIGRATION_10_11` | **最终口径：DB 保持 v11，不做任何迁移**；`Database.kt` 不动 |

### 追加需求的事实核对（两套「结束」口径）

| # | 文件:行 | 确认事实 | 对设计的影响 |
|---|---------|----------|--------------|
| F16 | `RecurrenceEngine.kt:217` | 引擎口径：`ended = first == null && unit != RepeatUnit.NONE`；注释明确「一次性(NONE)过去项本质是正数日，不是已结束」。无效日期项 `anchorFor` 返回 `ended=true, valid=false`（173 行） | 引擎 `ended` **不能**单独作为自动归档依据：会漏掉一次性过期项，且无效日期项会被误归档 |
| F17 | `CountdownScreens.kt:1540,1551,1563,1566` | UI 口径按分支：`isToday` 先返回「就是今天」(1540)；`ONE_WAY_POSITIVE` 提前返回「正数日」，无结束态 (1551)；其后 `isEnded = remaining == null` (1563)，但仅 `ONE_WAY_COUNTDOWN && isEnded` 明确显示「已结束」(1566) | **UI 口径比"remainingDays==null"更精细**：正数日型永不显示结束；双向型结束时不显示「已结束」标签而回落正数侧 |
| F18 | `CountdownScreens.kt:189,195 / 321 / 1430` | `anchorCaption`：ONE_WAY_COUNTDOWN 用 `remainingDays==null`；其它类型用 `a.ended` (195)。`dualDays`：ONE_WAY_COUNTDOWN 时 ENDED「—」(321)。详情页「下次：已结束」用 `detailNext==null` 且仅 `repeatUnit != NONE` 时显示 (1427/1430) | 同一条目在不同 UI 位置的结束文案并不完全一致；需定义统一判定函数，不能只抄某一处 |
| F19 | `AppViewModel.kt:159-165,202-208` | 每分钟循环 `_today.value = LocalDate.now()` + `delay(60_000)`；`onAppToForeground()` 同步刷新 `_today`。冷启动提醒检查在**另一个并发 launch**（168-174） | 跨零点触发点已具备；但自动归档必须排在提醒检查**之前**，现有两个 launch 并发需串行化 |
| F20 | `Database.kt:204` + `Entities.kt:39-65` | 现有迁移全为 `ALTER TABLE ... ADD COLUMN ... NOT NULL DEFAULT`（如 8→9）；实体新增字段均带默认值 | **最终决策：不利用该机制加列**，归档与自动归档全部复用现有 `category` 单字段，DB 版本保持 11 |

---

# Part A：系统设计

## A.1 实现方式（技术难点与选型）

### 难点一：无 `builtin` 字段，如何标识受保护的"归档"分类

**方案：固定 id 常量 + 固定 name 常量，二者绑定，作为单一事实来源。**

```kotlin
// 新增 data/Archive.kt
object Archive {
    const val CATEGORY_ID   = "builtin-archive"   // 分类表主键：用于「保护」判定
    const val CATEGORY_NAME = "归档"               // countdowns.category 落库值：用于「过滤」判定
    const val ICON_KEY      = "book"
    const val COLOR         = "#8E9AAF"
}

fun CountdownEntity.isArchived(): Boolean = category == Archive.CATEGORY_NAME
fun CategoryEntity.isArchiveCategory(): Boolean = id == Archive.CATEGORY_ID
```

为什么"双常量"而不是只用一种：
- 由 F2，`countdowns.category` 存 name，所以**判断条目是否归档只能用 name**；
- 由 F1，分类无内置标记，所以**判断分类是否受保护只能用固定 id**（name 可能被同名校验以外的路径污染，id 是主键更稳）；
- 在 `addCategory`/`commitImport` 禁止第二个 name=="归档" 的分类产生，保证两者一一对应。

**不写迁移**：不新增列、不新增表、不改 schema，`Database.kt` 版本保持 11，迁移链不动。归档分类作为一行普通 category 数据由代码幂等播种（`INSERT OR IGNORE` 语义：先查 id 再 insert）。

### 难点二：横向滑动与长按拖动的手势消歧（最大风险）

**推荐方案：把方向裁判与长按拖动收敛到 `ReorderableColumn` 的同一个 `pointerInput` 中**（而不是给行再叠一层 `pointerInput`）。

理由：
- 由 F6，拖动已经用 `detectDragGesturesAfterLongPress`。若另加子层 `pointerInput` 并靠 `change.consume()` 阻止父层，依赖 Compose 的 `PointerEventPass` 父子分发顺序，不同 foundation 版本行为有差异，容易偶发"滑动时误触发拖动"或"拖动时卡片横移"，是最难复现的 bug；
- 由 F7，只有一处调用点，改造 `ReorderableColumn` 成本可控；
- 一个裁判点可以让三种手势互斥且状态确定：`短按→点击` / `垂直短滑→列表滚动` / `垂直长按→拖动排序` / `水平滑→露出动作按钮`。

实现要点（伪代码，工程师按现有代码风格落地）：

```kotlin
// ReorderableColumn 新增参数（通用化，不带业务语义）
swipeEnabled: Boolean = false,
onSwipeStateChange: (id: String, offsetPx: Float, settled: Boolean) -> Unit,

// 每行 pointerInput 内，用 awaitEachGesture 取代 detectDragGesturesAfterLongPress：
awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    var dir = SwipeDirection.NONE
    var dx = 0f
    // 阶段1：方向裁判（不 consume 垂直，确保 verticalScroll 正常）
    // 用 awaitPointerEvent(PointerEventPass.Main) 逐事件比较 |dx| 与 |dy|
    // |dx| > slop 且 |dx| > |dy|  → HORIZONTAL
    // |dy| > slop 且 |dy| > |dx|  → VERTICAL（直接交还，不做长按）
    // 抬起且无方向            → NONE（保留 GlassCard 的点击）

    when (dir) {
        HORIZONTAL -> {
            // 阶段2：横向跟手。change.consume() 防止父层滚动/拖动
            // offset = (downX + dx).coerceIn(-revealPx, +revealPx) 的增量
            // 松手按「过半阈值」snap 到 0 / +revealPx / -revealPx
            onSwipeStateChange(key, targetOffset, settled = true)
        }
        VERTICAL -> {
            // 阶段3：长按等待。ViewConfiguration.get(context).longPressTimeoutMillis
            // 超时且手指未大幅移动 → 进入「原 onDragStart / onDrag / onDragEnd 逻辑」
            // 超时前抬起或移动超 slop → 退出，事件不 consume（交给 verticalScroll）
        }
        NONE -> Unit // 什么都不做，onClick 生效
    }
}
```

配套约束：
- `swipeEnabled = !isArchive区?` —— 不，归档区**也要**滑动（右滑"移出归档"、左滑"删除"），所以恒为 `true`；仅 `enabled`（拖动）在归档区为 `false`；
- 共享 `expandedRowId: MutableState<String?>` 提升到 `CountdownListScreen`，保证**同时只有一行展开**；某行展开时其它行 `offset` 动画归零；
- 仅当 `offset == 0` 时 `GlassCard(onClick=导航详情)` 才生效；展开态点击内容区先收起（不跳详情）；
- 拖动开始时若该行处于展开态，先 `offset=0` 再进入拖动，避免带着横移拖；
- `graphicsLayer` 顺序不变：`pointerInput` 仍在其之前；`translationX` 由 swipe offset 驱动，`translationY` 仍由拖动逻辑驱动（二者互斥，不会叠加）。

**备选（不推荐）**：独立 `SwipeableRow` 子层 `pointerInput` + 共享 `swipeActive` 锁。实现快但跨层 consume 时序不稳，仅当改造 `ReorderableColumn` 受阻时采用。

### 难点三：过滤口径分散在 6 处

统一调用 `Archive.isArchived()`，每个入口只加一行过滤；不新增 Dao 查询（全部沿用 `all()` 的 Flow，内存过滤即可，数据量小）。这样归档语义只有一处定义，避免漏改。

### 框架选型

| 项目 | 选择 | 理由 |
|------|------|------|
| 手势 | Compose Foundation `pointerInput` + `awaitEachGesture` + `Animatable` | 零新增依赖；与现有 `ReorderableColumn` 风格一致；完全掌控消歧时序 |
| 动画 | `Animatable.animateTo`（snap）、`animateFloatAsState`（现有 shift/lift 保留） | 项目已用同一套动画 API |
| UI | 复用 `GlassCard` / `GlassDialog` / `DialogActions` / `GlassIconChip` | 视觉一致性，不引入新组件库 |
| 存储 | 现有 Room + String category | **全程零迁移、零 schema 变更**：归档与自动归档都只改 `category` 一个字段 |
| 架构 | 现有 MVVM（Compose + StateFlow） | 不引入新架构模式 |

---

## A.2 文件清单（相对路径：`android/app/src/main/java/com/dailyrecord/app/`）

| # | 文件 | 状态 | 具体改动点 |
|---|------|------|-----------|
| 1 | `data/Archive.kt` | **新增** | 固定 id/name/icon/color 常量；`isArchived()`、`isArchiveCategory()`；**新增 `isUiEnded(item, anchor)` 统一 UI 口径判定**（见 A.7.2） |
| 2 | `AppViewModel.kt` | 修改 | ① `init` 与 `clearAllData` 后 `ensureArchiveCategory()` 幂等播种；② `setCountdownCategory(id,name)`（保留 sortOrder 与全部字段，调 `refreshWidgets`）；③ `addCategory` 禁止 name=="归档"；④ `updateCategory`/`removeCategory`/`deleteCategory` 命中归档 id 直接拒绝；⑤ `commitImport` 过滤导入的归档分类；⑥ `reorderCountdowns` 改为只写 `orderedIds` 中的项；⑦ **新增 `autoArchiveEnded(today)` 扫描并串行到提醒检查之前**（见 A.7.3）；⑧ **移出归档时的结束态交互约束提示**（见 A.7.4） |
| 3 | `ui/Design.kt` | 修改 | `CATEGORY_ICONS` 增 `"book" to Icons.Outlined.MenuBook`（若已存在则复用）；`categoryIconKey/categoryColor` 的 when 兜底增 `"归档"` 分支（防归档分类行缺失时图标异常） |
| 4 | `util/Notifier.kt` | 修改 | `dueItems()` 过滤 `!item.isArchived()`；`checkAndNotify` 注释同步。一处改动同时覆盖系统通知与应用内弹窗（自动归档写库后，结束项 category 已是归档，无需在 Notifier 增加结束态判定） |
| 5 | `ui/screens/HomeScreen.kt` | 修改 | `hero` / `upcoming` / `倒数日统计数` 的候选源先过滤归档（3 行改动） |
| 6 | `ui/CountdownWidget.kt` | 修改 | `provideGlance` 过滤归档；若 `selectedId` 命中归档项，回落 `lastSelected` 中的非归档项，否则空态；触发 `refreshWidgets` 后生效 |
| 7 | `ui/WidgetConfigActivity.kt` | 修改 | 候选 `items` 过滤归档 |
| 8 | `ui/ReorderableColumn.kt` | 修改 | 见 §A.1 难点二：新增 `swipeEnabled`、`onSwipeStateChange`；`row` lambda 增加 `offsetPx` 参数；`awaitEachGesture` 统一裁判；保留原拖动/让位/自动滚动全部逻辑 |
| 9 | `ui/SwipeableRow.kt` | **新增** | 纯展示组件：底层左右动作按钮 + 前景 `graphicsLayer(translationX=offsetPx)`；接收 `startAction/endAction`；不持有手势（手势在 8） |
| 10 | `ui/screens/CountdownScreens.kt` | 修改 | ① `categoryNames` 保证"归档" chip 恒在且固定末位；② `visible` 在 `filter=="全部"` 时排除归档；③ `SectionTitle` 计数排除归档 + "长按排序"提示在非归档区显示；④ 行用 `SwipeableRow` 包裹并接动作；⑤ 归档区右滑=移出归档、左滑=删除；⑥ 删除二次确认弹窗；⑦ `CategoryManageDialog` 屏蔽归档行的编辑/删除入口；⑧ 表单分类 chips 可含归档（编辑归档项时显示当前分类）；⑨ 详情页归档项显示"移出归档"；⑩ **归档区移出时统一做结束态检查并弹窗提示「请先编辑至非结束状态」；不区分手动/自动来源（见 A.7.4）** |
| 11 | `ui/screens/ArchiveCategoryPickerDialog.kt` | **新增** | 轻量分类选择弹窗（排除归档自身），供"移出归档"复用；复用 `GlassDialog`/`DialogActions` |
| 12 | `docs/archive-feature-*.md/.mermaid` | 新增 | 本文档与两张图（已产出） |

> `data/Entities.kt`、`data/Dao.kt`、`data/Database.kt`、`util/RecurrenceEngine.kt`、`ui/screens/SettingsScreens.kt`：**全都不需要改动**（最终口径：DB 保持 v11、无迁移、无新字段）。

---

## A.3 数据结构与接口变化

**数据结构变化（最终口径）：零 schema 变更。**

| 变化 | 内容 | 迁移 |
|------|------|------|
| 新增常量/扩展 | `Archive` object + `isArchived()` / `isArchiveCategory()` / `isUiEnded()` | 无 |
| 新增数据行 | `categories` 表多一行 `builtin-archive / 归档` | 无（代码播种） |
| 现有字段新取值 | `countdowns.category` 新增 `"归档"` | 无 |
| 自动归档 | 只把 `category` 由普通分类改为 `"归档"`，**不新增任何列** | 无 |

> `Entities.kt` / `Database.kt` / `Dao.kt` 均不改；DB 版本保持 11。手动归档与自动归档在数据层完全同构，区别只在触发方式。

**接口变化（新增方法）**：

| 方法 | 签名 | 语义 |
|------|------|------|
| `ensureArchiveCategory` | `fun ensureArchiveCategory(): Job` | 幂等：查不到 `builtin-archive` 就插入；`init` 与 `clearAllData` 后调用 |
| `setCountdownCategory` | `fun setCountdownCategory(id: String, name: String): Job` | 只改 `category`，保留 sortOrder/备注/重复规则等全部字段；写库 + `refreshWidgets()` + toast |
| `archiveCountdown` | `fun archiveCountdown(id: String): Job` | 统一等价于 `setCountdownCategory(id, "归档")`；手动滑动与自动扫描走同一入口，数据层不区分 |
| `unarchiveCountdown` | `fun unarchiveCountdown(id: String, targetName: String): Job` | 等价于 `setCountdownCategory(id, targetName)`；调用方保证 `targetName != "归档"`；**移出前由 UI 做结束态检查**（见 A.7.4） |
| `autoArchiveEnded` | `suspend fun autoArchiveEnded(today: LocalDate)` | 扫描所有 `category != "归档" && isUiEnded(...)` 的条目改为归档并写库；IO 线程执行 |
| `isUiEnded` | `fun isUiEnded(e: CountdownEntity, a: Anchor): Boolean` | 统一的 UI 可见结束态判定（见 A.7.2） |
| `ReorderableColumn` | 新增 `swipeEnabled`、`onSwipeStateChange`；`row` 增加 `offsetPx` | 手势与展示解耦，保持通用 |

完整类图见 `docs/archive-feature-class.mermaid`。核心关系摘录：

```mermaid
classDiagram
    class Archive {
        +CATEGORY_ID = "builtin-archive"
        +CATEGORY_NAME = "归档"
        +isArchived(e) Boolean
        +isArchiveCategory(c) Boolean
    }
    AppViewModel ..> Archive : 单一事实来源
    CountdownEntity ..> Archive : isArchived()
    CountdownListScreen --> SwipeableRow : 包裹每一行
    SwipeableRow --> AppViewModel : 归档/删除/移出
    ReorderableColumn --> SwipeableRow : 提供 offsetPx
    Notifier ..> Archive : 排除归档
    HomeScreen ..> Archive : 排除归档
    CountdownWidget ..> Archive : 排除归档
```

---

## A.4 调用流程

完整时序见 `docs/archive-feature-sequence.mermaid`（含 6 个场景：播种 / 右滑归档 / 左滑删除确认 / 归档区移回 / 分类保护 / 全局过滤）。主链路摘录：

```mermaid
sequenceDiagram
    actor U as 用户
    participant S as SwipeableRow/ReorderableColumn
    participant VM as AppViewModel
    participant DB as Room
    participant L as CountdownListScreen
    U->>S: 右滑（|dx|>|dy| 且过 slop）
    S->>S: consume 横向事件，垂直长按被取消
    S->>S: snapTo(+revealWidth)，露出「归档」
    U->>S: 点击「归档」
    S->>VM: archiveCountdown(id)
    VM->>DB: update(category = "归档")，保留 sortOrder
    VM->>VM: refreshWidgets()
    DB-->>L: countdowns Flow 发射
    L->>L: isArchived → 主列表隐藏、归档 chip 可见
```

---

## A.5 关键产品决策与建议（回应 team-lead 的三个提问）

### Q1：归档项从归档区移回其它分类，用什么交互？

**建议：归档区右滑直接露出「移出归档」，点击弹出轻量分类选择弹窗；同时保留详情页编辑路径。**

- 手势语义对齐：**右滑 = 改变归档状态**，**左滑 = 删除**（危险操作），主列表与归档区一致，学习成本最低：
  - 主列表：右滑「归档」/ 左滑「删除」
  - 归档区：右滑「移出归档」/ 左滑「删除」
- 弹窗列出全部普通分类（排除归档自身），选中即 `unarchiveCountdown`，一步到位，无需进表单改一堆字段；
- 详情页对归档项显示「移出归档」按钮，复用同一弹窗，作为可达性兜底（F9/F10 的详情导航仍可用）；
- 不采用"滑动后直接恢复到默认分类"，因为用户有多个分类，猜默认分类会造成二次返工。

### Q2：删除按钮要不要二次确认？

**建议：要，且必须。** 理由：
1. 项目已有惯例：`CountdownDetailScreen:1445-1458` 的删除已有 `GlassDialog` 二次确认，文案"删除后无法恢复"；滑动删除若直接执行会造成同 App 内交互不一致；
2. 滑动是低精度手势，误触概率显著高于点击详情页按钮；
3. 删除不可逆（无回收站、无撤销 Snackbar 基础设施；`toast` 不可交互，无法承载撤销）；
4. 落地方式：复用 `GlassDialog` + `DialogActions(confirmFirst = true)`，文案与详情页完全一致。归档区删除同样确认。

补充：归档操作**不需要**二次确认（可逆、有明确归档区入口），点完直接 toast「已归档，可在「归档」中查看」。

### Q3：归档分类如何不被编辑/删除，同时不破坏普通分类管理？

**双层守卫（UI 隐藏 + VM 拒绝），且只针对 `builtin-archive`：**

| 层 | 位置 | 行为 |
|----|------|------|
| UI | `CategoryManageDialog:1249-1277` | 归档行正常显示（带"系统"标记），但点击不进入 `editingId`，删除图标不渲染；其余分类完全保持现有编辑/删除能力 |
| VM | `updateCategory`/`removeCategory`/`deleteCategory`/`addCategory` | 若 `item.id == Archive.CATEGORY_ID` 或新增 name=="归档" → 不写库，`onResult(false)` / toast「归档为系统内置分类，不可修改」 |
| 自愈 | `ensureArchiveCategory()` | `init` 与 `clearAllData` 后幂等补齐；防止清空数据/导入异常导致归档分类缺失 |
| 导入 | `commitImport` | 过滤 `categories` 中 `name=="归档"` 或 `id==ARCHIVE_CATEGORY_ID` 的项；归档项的 `category=="归档"` 保留（备份可恢复归档状态） |

> 现有 `builtin-0..3` 分类**保持可编辑可删除**（这是既有行为，不属于本次保护范围）。

### 补充决策：排序与统计

- **排序**（F13）：`reorderCountdowns` 改为只写 `orderedIds` 内的 id，不动其它记录。这样归档项保留归档前的 `sortOrder`，"移出归档"后回到原位置，而不是被推到末尾；归档区 `canDrag=false`，不参与排序。
- **统计**：主列表标题「共 N 个」、首页「倒数日 N 个」均排除归档数，口径一致；归档 chip 可显示数量角标（P1，可选）。
- **导出/导入**：导出保持包含归档项与归档分类（备份完整性）；导入仅过滤重复的归档分类行。

---

## A.6 待明确事项（Anything UNCLEAR）

| # | 事项 | 当前假设（按此设计） | 需要谁确认 |
|---|------|---------------------|-----------|
| U1 | 归档 chip 上是否显示归档项数量 | 不显示（与现有 chip 一致） | 产品/team-lead |
| U2 | 归档项编辑时，表单分类 chips 是否展示"归档" | 展示（否则编辑归档项时当前分类无对应 chip，会误改）；新建时默认仍为"纪念日" | 产品 |
| U3 | 新建倒数日时是否允许直接选"归档" | 允许（数据模型一致即可，且编辑归档项必需） | 产品 |
| U4 | 归档项已有桌面卡片绑定时的回落目标 | 优先 `lastSelected` 中非归档项；否则空态卡片（引导重新选择） | 产品 |
| U5 | 左滑动作按钮文案 | 主列表「归档」/「删除」；归档区「移出归档」/「删除」 | 产品文案 |
| U6 | 旧版本中用户自建了名为"归档"的普通分类 | 假设极少；设计上由 `addCategory` 禁止新增、导入过滤收敛。若存量库已存在同名分类，需决定是否将其 id 升级为 `builtin-archive`（本次不做，列为后续） | team-lead/数据 |
| U7 | 归档项是否需要归档时间标记 | **已拍板：不加**。无新字段，归档区不区分手动/自动来源 | team-lead（已定） |
| U8 | 双向展示类型（TWO_WAY_*）一次性过期项是否自动归档 | **已拍板：不归档**。UI 显示正数侧「已过 N 天」，不显示"已结束"；见 A.7.2 判定表 | team-lead（已定） |
| U9 | `ONE_WAY_POSITIVE`（正数日/纪念日累计）是否自动归档 | **已拍板：不归档**。该类型永远无结束态（F17） | team-lead（已定） |
| U10 | 自动归档项移回后永久豁免，还是再次结束再归档 | **已拍板：再次结束再归档**。移回时靠交互约束（结束态先编辑至非结束状态才能移出）避免"点了立刻又消失" | team-lead（已定） |
| U11 | 是否加列迁移 | **已拍板：不加 `autoArchivedAt` 列，DB 保持 v11，无迁移**。防重入改为交互约束（见 A.7.4） | team-lead（已定） |

---

## A.7 结束态自动归档（v1.1 追加需求）

### A.7.1 结论先行

| 问题 | 结论 |
|------|------|
| 用哪套"结束"口径 | **确认 team-lead 判断正确：以 UI 可见结束态为准，不用引擎 `a.ended`**。但需精确化：`ONE_WAY_POSITIVE` 永远无结束态，双向型一次性过期项也不显示"已结束"（F17/F18） |
| 触发方式 A（写库）还是 B（虚拟） | **选 A：写库真实改 category**。B 无法支持"移回其它分类"（改了 category 仍会被虚拟隐藏），与需求 3/6 直接冲突 |
| 是否需要新字段 | **已拍板：不加任何字段，DB 保持 v11、无迁移**。防重入靠交互约束：结束态条目必须先编辑至非结束状态才能移出归档；用户选择"再次结束再归档"（见 A.7.4） |
| 判定时间点 | 复用现有每分钟 `today` 循环 + 回前台 + 冷启动；**必须先归档扫描、后提醒检查**（串行化） |

### A.7.2 判定口径：统一 `isUiEnded(item, anchor)`

先看清三种"结束"在代码里的真实差异（这是 team-lead 提醒的重点，精读后比描述更细）：

| 类型 / 状态 | `a.ended`（引擎） | `remainingDays` | UI 实际显示 | 是否算"用户看到结束" |
|-------------|------------------|-----------------|-------------|---------------------|
| 一次性(NONE)过期，`ONE_WAY_COUNTDOWN`（默认类型） | `false` | `null` | 卡片 tag「已结束」、副标题「已结束」、行大数字「—」（F17/F18） | ✅ **是** |
| 重复耗尽(COUNT/UNTIL_DATE)，`ONE_WAY_COUNTDOWN` | `true` | `null` | 同上 | ✅ **是** |
| 重复耗尽，双向型 | `true` | `null` | 卡片回落正数侧；副标题 `a.ended`→「已结束」；详情页「下次：已结束」 | ✅ **是** |
| 一次性过期，双向型 | `false` | `null` | 卡片正数侧「已过 N 天」；副标题 `—`；详情页不显示重复行 | ❌ 否（显示的是回顾，不是结束） |
| 任意类型，`ONE_WAY_POSITIVE` | 任意 | 任意 | 永远「正数日 · 已 X 第 N 天」，代码 1551 提前返回无结束态 | ❌ 否 |
| 今天发生 | 任意 | `0` | 「就是今天」（1540 提前返回） | ❌ 否 |
| 无效日期 | `true` | `null` | `—`（`a.valid=false`） | ❌ 否（不可误归档） |

统一判定函数（放入 `data/Archive.kt`，与 UI 分支严格对应）：

```kotlin
// 需 import com.dailyrecord.app.util.RepeatUnit
// 注意：parseRepeatUnit 返回 RepeatUnit 枚举（RecurrenceEngine.kt:9/84），不是 String
fun isUiEnded(e: CountdownEntity, a: Anchor): Boolean {
    if (!a.valid || a.isToday || a.remainingDays != null) return false
    return when (parseDisplayType(e.displayType)) {
        DisplayType.ONE_WAY_POSITIVE -> false   // 正数日型：永不结束
        DisplayType.ONE_WAY_COUNTDOWN -> true    // 默认类型：明确显示「已结束」
        DisplayType.TWO_WAY_COUNTDOWN,
        DisplayType.TWO_WAY_POSITIVE ->
            RecurrenceEngine.parseRepeatUnit(e.repeatUnit) != RepeatUnit.NONE  // 仅重复耗尽
    }
}
```

为什么不用 `a.ended` 单独判定：
- 会**漏掉一次性过期项**（F16：`ended=false`），而这类恰恰是默认 `ONE_WAY_COUNTDOWN` 且 UI 明确显示"已结束"的主力场景；
- 无效日期项 `ended=true`（`anchorFor` 173 行）会被误归档。

### A.7.3 触发方式评估：A（写库）vs B（显示层虚拟归档）

| 维度 | A 写库迁移（推荐） | B 显示层虚拟 |
|------|-------------------|-------------|
| 原始数据 | `category` 被改为"归档"，原分类丢失（无字段记录原分类，移回时由用户手选） | 不变 |
| **移回其它分类（需求 3/6）** | ✅ 真正生效：`category` 改回普通分类即从归档区消失 | ❌ **无效**：改了 `category` 后仍被虚拟判定隐藏，按钮点了没效果 |
| 全局过滤口径 | ✅ 现有 6 处基于 `isArchived()` 的过滤自动生效，无需新增逻辑 | ❌ 需在列表/首页/Hero/Widget/WidgetConfig/Notifier 每处再加 anchor 判定，漏一处即口径分裂 |
| 提醒 | ✅ 归档后 `Notifier.dueItems` 自然过滤 | ❌ 需给 Notifier 增加结束态判定（且要传 today） |
| 拖动排序 | ✅ 归档项不在 `visible` 中，不参与排序 | ❌ 仍在全量 `all()` 中，需多处排除 |
| 跨零点 | 需扫描触发（已有 today 循环可复用） | 天然生效（today 变化即重算） |
| 防重入 | 交互约束：结束态必须先编辑至非结束态才能移出（无标记列） | **同样需要交互约束**（否则移回后仍被虚拟隐藏） |
| 区分手动/自动 | 不区分，数据层完全同构 | 不区分 |
| 编辑归档项 | 改内容/改分类均走现有表单 | 改分类无效，需特殊处理 |

**结论：选 A。** B 的唯一优势（自动跟随 today）在 A 中通过复用现有分钟循环即可获得，而 B 的致命缺陷是无法满足"归档区可恢复/可改回分类"这一已经明确的用户需求。

### A.7.4 防重入机制：交互约束（无新字段、无迁移）

**最终决策（team-lead 拍板）**：不加任何标记列，DB 保持 v11，`Entities.kt`/`Database.kt` 不动。防重入靠"移出归档"时的结束态检查交互约束，而不是数据标记。

**交互流程**：
1. 用户在归档区对**结束态**条目点「移出归档」→ 弹窗提示「该倒数日已结束，请先编辑日期或重复规则至非结束状态后再移出」→ **不执行 `category` 变更**；
2. 用户点「编辑」→ 修改日期/重复规则使 `isUiEnded(item, anchor) == false` → 保存；
3. 此时条目已是未结束态，「移出归档」可用 → 选目标分类 → `category` 改回普通分类；
4. 因为条目已非结束态，后续自动归档扫描不再命中它。

**扫描条件（无标记列，只有两个条件）**：
```
category != "归档"  AND  isUiEnded(item, anchor)
```

**状态序列**：

| 场景 | `category` | 交互 | 后续扫描行为 |
|------|-----------|------|-------------|
| 新建普通条目 | 生活 | — | 结束后自动归档 ✅ |
| 自动归档触发 | 归档 | — | 已是归档，跳过 |
| 用户手动右滑归档 | 归档 | — | 已是归档，跳过 |
| **结束态条目点「移出归档」** | 归档 | 弹窗提示先编辑，**不执行移出** | 仍留在归档区 ✅ |
| 编辑至非结束态后移出 | 生活 | 允许 | 未结束，不归档 ✅ |
| 将来再次进入结束态 | 生活 | — | **再次自动归档**（用户明确选择）✅ |
| 导入旧备份 | 备份值 | — | 结束后按新规则自动归档 |

**为什么不"点了立刻又消失"**：结束态条目根本不允许直接移出，必须先编辑；编辑后状态已改变，扫描条件不再成立。用户选择的是"再次结束再归档"，因此不再需要永久豁免标记。

**数据层完全同构**：手动归档与自动归档都只是把 `category` 改成 `"归档"`，不区分来源、不记录归档时间。归档区**不显示来源角标**。

### A.7.5 触发时机与执行顺序

三个触发点（均复用现有设施，无需新增系统广播/alarm）：

| 触发点 | 代码位置 | 处理 |
|--------|---------|------|
| 冷启动 | `AppViewModel.init` | 串行：先 `autoArchiveEnded(today)` → 再 `checkAndNotify` / `dueItems`（F19：目前两个 launch 并发，必须改） |
| 跨零点 | 分钟循环 `159-165` | 仅当 `_today.value != LocalDate.now()` 时扫描，避免每分钟查库 |
| 回到前台 | `onAppToForeground()` `202-208` | 刷新 `_today` 后 `viewModelScope.launch(IO) { autoArchiveEnded(...) }` |

串行化伪代码：

```kotlin
// 冷启动：一个 launch 内严格顺序
viewModelScope.launch(Dispatchers.IO) {
    val today = LocalDate.now()
    // 扫描条件仅两条：category != "归档" && isUiEnded(item, today)，无标记列
    autoArchiveEndedInternal(today)                       // ① 先归档
    val items = db.countdownDao().all().first()
    Notifier.checkAndNotify(getApplication(), items)      // ② 后提醒
    _pendingReminders.value = Notifier.dueItems(items, today).take(3)
}

// 分钟循环：日期变化才扫描
while (true) {
    val now = LocalDate.now()
    if (_today.value != now) {
        _today.value = now
        autoArchiveEnded(now)                              // 跨零点
    }
    delay(60_000L)
}
```

为什么顺序重要：若不先归档，刚跨零点变成"已结束"的条目仍满足 `dueItems` 的提醒条件，会多发一次本不该发的提醒（归档项不提醒是上一轮已确认的口径）。

### A.7.6 归档区展示与移出约束

- **不区分手动/自动来源**：没有标记列，所有归档项在数据层完全同构；沿用现有分类图标与 `CountdownRowContent`，不新增来源角标、不新增状态字段。
- 状态仍由现有 `heroViewOf` / `dualDays` 按 `Anchor` 现算：结束项显示「已结束 / —」，未结束项显示「还有 N 天」。
- 排序沿用 `sortOrder`；归档区不启用拖动。
- **统一移出检查**：无论手动归档还是自动归档，点「移出归档」时都先做一次 `isUiEnded(item, anchorFor(item, today))` 判定：
  - 结束态 → 弹窗提示「该倒数日已结束，请先编辑至非结束状态后再移出」，**不执行移出**；
  - 未结束态 → 弹出分类选择窗，选完即 `category` 改回普通分类。
- 「移出归档」弹窗不预选原分类（无字段记忆），由用户手选（见 A.7.8 风险 R3）。

### A.7.7 为什么交互约束足以防重入（不加列的方案）

用户拍板的口径是「**再次结束再归档**」，因此不需要永久豁免标记，只需要避免"点移出后立刻又消失"的死循环：

1. **入口拦截**：结束态条目无法直接移出归档，必须先进编辑页把日期或重复规则改到非结束态；
2. **状态自洽**：编辑完成后 `isUiEnded == false`，下一次自动归档扫描自然不会命中，条目稳定留在主列表；
3. **符合用户预期**：若将来该条目再次进入结束态，按用户选择会再次自动归档——这是业务规则，不是 bug；
4. **零数据代价**：不需要新列、不需要迁移、不需要内存豁免集合（无重启丢失问题）、不污染 `note` 字段。

代价是"移出前必须编辑"这一步额外操作，由弹窗文案明确告知用户，属于可接受的交互成本。

### A.7.8 影响面与风险

| # | 风险 | 说明 | 缓解 |
|---|------|------|------|
| R1 | 判定口径与 UI 漂移 | 用户改 `displayType` 后，同一条目的结束态判定可能变化 | `isUiEnded` 作为唯一函数，UI 文案分支如需调整须同步此函数；补单测覆盖 4 种 displayType × 3 种状态 |
| R2 | 跨零点重复扫描 | 分钟循环每 60s 触发一次，若不加日期比较会每分钟查库 | 仅在 `_today.value != now` 时扫描 |
| R3 | 原分类丢失 | 归档后 `category` 被覆盖为"归档"，移回时需用户重新选 | 弹窗列出全部普通分类供手选；无字段记忆原分类 |
| R4 | 编辑归档项改了日期 | 用户把结束项日期改到未来，条目仍是归档，需再点「移出归档」 | 表单保存后 toast 提示「已修改，如需移出归档请在归档区操作」；此时已非结束态，移出不会再被拦截 |
| R5 | 导入旧备份触发批量自动归档 | 导入的过期条目会在下次扫描时批量归档 | 这是预期行为；`commitImport` 结束后主动调用一次 `autoArchiveEnded`，让结果即时可见 |

---

# Part B：任务分解

## B.6 所需依赖包

**无新增第三方依赖。** 全部使用项目已有依赖：

```
- androidx.compose.foundation:foundation（pointerInput / awaitEachGesture / Animatable / VerticalScroll）
- androidx.compose.material3（Icons / Surface / Dialog）
- androidx.room:room-runtime + room-ktx（现有版本，DB 保持 v11、无迁移）
- kotlinx-coroutines-android（现有）
- androidx.glance:glance-appwidget（现有）
```

> 说明：`app/build.gradle.kts` 的内容未能读取（含被用户标记为敏感、拒绝分享的信息），因此**未对依赖版本做任何假设**。上述 API 均为 Compose Foundation 长期稳定 API；工程师实施前请自行确认项目当前的 Compose 版本，若 `awaitEachGesture` 在所用版本中需实验标记，按项目既有 `@OptIn` 惯例处理即可。

---

## B.7 有序任务列表（按依赖顺序，共 5 个任务，已达上限）

### T01 — 归档基础设施与数据层保护 【P0】

- **依赖**：无
- **源文件**：
  - `data/Archive.kt`（新增，含 `isUiEnded()`）
  - `AppViewModel.kt`
  - `ui/Design.kt`
- **明确不动**：`data/Entities.kt`、`data/Database.kt`、`data/Dao.kt` —— DB 保持 v11、无迁移、无新字段。
- **交付内容**：
  1. 定义双常量与 `isArchived()` / `isArchiveCategory()` / **`isUiEnded()`**（按 A.7.2 判定表）；
  2. `ensureArchiveCategory()`：`init` 与 `clearAllData()` 后幂等播种；
  3. 新增 `setCountdownCategory`（全字段保留 + `refreshWidgets`）；
  4. `addCategory`/`updateCategory`/`removeCategory`/`deleteCategory` 归档守卫；
  5. `commitImport` 过滤归档分类行；
  6. `reorderCountdowns` 只写 `orderedIds`；
  7. `Design.kt` 归档图标/颜色兜底。
- **验收**：归档分类始终存在；清空数据后重新出现；VM 层拒绝归档分类增删改；普通分类增删改回归通过；DB 版本仍为 11。

### T02 — 全局过滤口径统一（首页 / 提醒 / 桌面卡片）【P0】

- **依赖**：T01
- **源文件**：
  - `util/Notifier.kt`
  - `ui/screens/HomeScreen.kt`
  - `ui/CountdownWidget.kt`
  - `ui/WidgetConfigActivity.kt`
- **交付内容**：4 处统一调用 `isArchived()` 过滤；Widget 选中项失效回落；首页统计数排除归档。
- **验收**：归档项不出现在首页 Hero/即将到来/统计；不产生系统通知与应用内提醒；已绑定卡片不再显示归档项；配置页不列出归档项。

### T03 — 滑动手势组件与拖动消歧【P0，最高风险】

- **依赖**：T01
- **源文件**：
  - `ui/ReorderableColumn.kt`
  - `ui/SwipeableRow.kt`（新增）
  - `ui/Components.kt`（如需抽取动作按钮样式；可不改则由 SwipeableRow 自绘）
- **交付内容**：
  1. `ReorderableColumn` 单一 `pointerInput` 内实现四态裁判（点击/垂直滚动/长按拖动/横向滑动）；
  2. 保留原拖动、让位动画、边缘自动滚动、乐观副本全部逻辑；
  3. `row` lambda 传 `offsetPx`；`SwipeableRow` 只做展示与动作按钮；
  4. `expandedRowId` 单行展开约束、snap 动画、展开态屏蔽点击导航。
- **验收**：手势矩阵全通过（详见 §B.8）；原有长按拖动排序无回归；`ReorderableColumn` 唯一调用点由 T04 接入。

### T04 — 列表页/详情页集成与归档区交互【P0/P1】

- **承接人**：software-engineer-2
- **依赖**：T01（VM 接口）、T03（手势签名）
- **源文件**：
  - `ui/ReorderableColumn.kt`、`ui/SwipeableRow.kt`（T03）
  - `ui/screens/CountdownScreens.kt`
  - `ui/screens/ArchiveCategoryPickerDialog.kt`（新增）
- **明确不改**：`AppViewModel.kt`（归 T05-VM，由 software-engineer 承接）；T04 只调用 T01 已提供的 `setCountdownCategory` / `unarchiveCountdown`。两人文件不重叠。
- **交付内容**：
  1. 筛选栏恒含"归档" chip、固定末位；`visible` 排除归档；计数口径修正；
  2. 行接入 `SwipeableRow`：主列表右滑归档/左滑删除，归档区右滑移出/左滑删除；
  3. 删除二次确认 `GlassDialog`；
  4. `CategoryManageDialog` 屏蔽归档行编辑/删除；
  5. 详情页归档项"移出归档" + 分类选择弹窗；
  6. **「移出归档」统一结束态检查：结束态弹窗提示先编辑、不执行移出（A.7.4）；不区分手动/自动来源、不加来源角标**；
  7. 归档区 `enabled=false`（不拖动）；
  8. toast 文案与空态文案。
- **验收**：六条用户需求逐条可演示；结束态条目无法直接移出并被明确提示；分类管理普通分类功能无回归；导入导出回归通过。

### T05 — 结束态自动归档触发与展示 【P0】

- **承接人**：software-engineer（T05-VM）
- **依赖**：T01（`isUiEnded` 判定函数）；**不依赖 T04**（纯 VM 层，文件与 T04 不重叠）
- **源文件**：`AppViewModel.kt`
- **明确不动**：`Entities.kt`、`Database.kt`（无列、无迁移）；`CountdownScreens.kt`（归 T04）
- **交付内容**：
  1. 实现 `autoArchiveEnded(today)`：IO 线程扫描两条件（`category != "归档" && isUiEnded(...)`），命中则 `copy(category="归档")` 写库 + `refreshWidgets()`；
  2. 冷启动改为一个 launch 内「先归档扫描 → 后提醒检查」，消除 F19 的并发竞态；
  3. 分钟循环仅在日期变化时触发扫描；`onAppToForeground()` 触发扫描；
  4. `commitImport` 后主动扫描一次，使导入的结束项即时归档；
  5. 补单测：4 种 displayType × {当天/未耗尽/一次性过期/重复耗尽/无效日期} 的 `isUiEnded` 断言。
- **验收**：一次性过期项与重复耗尽项自动进入归档区并退出主列表；正数日型与双向型一次性过期项不被归档；无效日期项不被归档；跨零点后 60 秒内生效；归档当天不再发提醒；DB 版本仍为 11。

---

## B.8 共享知识（工程师必读）

1. **归档判定唯一入口**：任何地方判断归档都用 `CountdownEntity.isArchived()`（即 `category == "归档"`），**禁止**用分类 id 比对条目；判断分类是否受保护用 `CategoryEntity.isArchiveCategory()`（id == `"builtin-archive"`）。
2. **双向常量绑定**：`Archive.CATEGORY_ID` 与 `Archive.CATEGORY_NAME` 必须同时存在且一一对应；新增分类时禁止 name=="归档"。
3. **无迁移**：DB 版本保持 11，`Entities.kt`/`Database.kt`/`Dao.kt` 全都不动；归档分类是普通数据行，靠代码播种；自动归档只改 `category` 一列。
4. **改 category 只改一列**：`setCountdownCategory` 必须 `copy(category = name)` 整实体 update，保留 sortOrder/备注/重复规则/加密备注等全部字段；**不要**走 `saveCountdown`（会重算 sortOrder、重写全部字段）。
4b. **结束态判定唯一入口**：任何地方判断"用户看到的已结束"都调用 `Archive.isUiEnded(item, anchor)`，**禁止**直接用 `a.ended`（会漏掉一次性过期项、误收无效日期项），也禁止只写 `remainingDays == null`（会误收正数日型与无效日期）。
4c. **自动归档两条件**：`category != "归档" && isUiEnded(...)`，无标记列。防重入靠交互约束——结束态条目不能直接"移出归档"，必须先编辑至非结束态；用户选择"再次结束再归档"，因此不做永久豁免。
5. **刷新 Widget**：所有改变倒数日集合的操作（`setCountdownCategory`/`deleteCountdown`/`reorderCountdowns`/`clearAllData`）都要调 `refreshWidgets()`；该方法已有 try-catch，不会中断主流程。
6. **手势互斥不变量**：`HORIZONTAL` 与 `VERTICAL` 判定后互斥；`VERTICAL` 分支**绝不 consume** 事件（否则列表无法滚动）；`HORIZONTAL` 分支必须 consume；拖动仅在"垂直 + 长按超时"后启动。
7. **单行展开**：`expandedRowId` 提升到 `CountdownListScreen`；任何时刻最多一行 `offsetX != 0`；切换筛选/删除/归档后立即清空。
8. **点击与滑动**：`GlassCard(onClick)` 只在 `offsetX == 0` 时导航详情；展开态点击内容区先收起。
9. **隐私模式**：所有新增文案（toast / 弹窗标题 / 按钮旁条目名）涉及标题时必须走 `vm.mask()`，数量走 `vm.maskNumber()`，与现有详情页保持一致。
10. **测试建议**：手势矩阵至少覆盖 8 组——(a) 右滑归档 (b) 左滑删除 (c) 垂直短滑滚动 (d) 垂直长按拖动 (e) 先横后竖不误拖动 (f) 长按后横滑不误归档 (g) 快速轻扫不残留展开 (h) 多指触摸不串位。
11. **表现层口径**：归档项在"全部"筛选、Hero、首页、即将到来、Widget、提醒中一律不可见；只在"归档"筛选与导出备份中可见。
12. **归档与提醒顺序**：冷启动必须先 `autoArchiveEnded` 再 `Notifier.checkAndNotify`；分钟循环只在日期变化时扫描，避免每分钟查库。归档区不区分手动/自动来源，移出时统一做结束态检查并弹窗提示。
13. **自动归档测试矩阵**：displayType 4 种 × {今天、未耗尽、一次性过期、重复耗尽、无效日期}；重点断言一次性过期项（默认 ONE_WAY_COUNTDOWN）被归档、ONE_WAY_POSITIVE 不归档、无效日期不归档。

---

## B.9 任务依赖图

```mermaid
graph TD
    T01["T01 归档基础设施与数据层保护<br/>Archive.kt / AppViewModel / Design.kt<br/>P0"]
    T02["T02 全局过滤口径统一<br/>Notifier / HomeScreen / Widget / WidgetConfig<br/>P0"]
    T03["T03 滑动手势与拖动消歧<br/>ReorderableColumn / SwipeableRow / Components<br/>P0 最高风险"]
    T04["T04 列表与详情页集成<br/>ReorderableColumn / SwipeableRow / CountdownScreens<br/>software-engineer-2 · P0/P1"]
    T05["T05 结束态自动归档 VM<br/>AppViewModel · software-engineer<br/>P0"]

    T01 --> T02
    T01 --> T03
    T01 --> T04
    T03 --> T04
    T01 --> T05

    style T01 fill:#e3f2fd,stroke:#1565c0
    style T02 fill:#e8f5e9,stroke:#2e7d32
    style T03 fill:#fff3e0,stroke:#ef6c00
    style T04 fill:#f3e5f5,stroke:#6a1b9a
    style T05 fill:#fce4ec,stroke:#ad1457
```

**并行建议（最终分工）**：T01/T02/T05-VM/7 号扩展由 software-engineer 承接（只动 `AppViewModel.kt`、`Archive.kt`、`Design.kt`）；T03/T04 由 software-engineer-2 承接（只动 UI 层文件）。T05 只依赖 T01 的 `isUiEnded` 判定，**不依赖 T04**，可与 T04 并行；两人文件不重叠。T03 手势与 T05 判定同为高风险，建议各自先做原型/单测验证再接入业务。

---

## 附录：七条用户需求的落地映射

| 用户需求 | 落地任务 | 关键实现 |
|---------|---------|---------|
| 1. 内置"归档"分类，不可编辑/删除 | T01 + T04 | 固定 id 播种 + UI 隐藏入口 + VM 双层守卫 |
| 2. 归档后主列表不展示 | T04 | `filter=="全部"` 时 `visible` 过滤 `isArchived` |
| 3. 归档区可查看、可移回 | T04 | 筛选栏恒含"归档" chip；右滑「移出归档」→ 分类选择弹窗 |
| 4. 右滑露出"归档" | T03 + T04 | 单一 pointerInput 方向裁判 + SwipeableRow 动作按钮 |
| 5. 左滑露出"删除" | T03 + T04 | 同上 + 二次确认弹窗 |
| 6. 归档项仍可编辑 | T01 + T04 | `setCountdownCategory` 全字段保留；详情页编辑可用；表单含归档 chip |
| 7. 已结束项自动归档（追加） | T01 + T05-VM + T04 | `isUiEnded` UI 口径判定 + 只改 `category` 写库（无迁移）+ 冷启动/跨零点/回前台三触发点 + 移出时结束态交互约束（T04） |
