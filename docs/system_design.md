# 「只看还有 + 重复」倒数日 增量设计文档

> ⛔ **本文档 v1 方案已作废（2026-11-20 第二轮更新）**：用户拍板 Q1=耗尽后仍显示「已结束」、Q2=实际是终止型重复，推翻了本文「收紧 isEnded 让耗尽项显示空态」的核心方案。
> **请以 `docs/termination-bug-analysis.md` 为准**。结论：现状代码在标准场景下已正确实现「未耗尽滚动、耗尽已结束」，无需盲目改代码；缺的是复现条目的配置数据以定位根因。
> 以下 v1 内容保留作历史记录，不再作为实施依据。

---

## ⚠️ v2 更正摘要（先看这里）

- **撤销**：§1.4 / §1.5 / §2 / §7 中所有「`isEnded = remaining == null && !repeated`」的改动建议 —— 错误。耗尽项应显示「已结束」，而现状 `isEnded = (remaining==null)` 对此返回 true，本就正确，**无需改动**。
- **保留的事实**：§0 引擎三态核查、§0「两套结束口径并存、不可用 a.ended 替换」、§5 的 Q1/Q2 已由用户拍板。
- **新结论**：经逐函数精读 + 具体日期推演，公历 COUNT/UNTIL_DATE 判定自洽，**未发现确定性引擎 bug**；列出 3 个高危配置边界 + 需用户提供的复现字段。详见 `docs/termination-bug-analysis.md`。
- **新任务列表**：T01 先取数据定位 → 二选一（配置问题改配置 / 引擎 bug 定点修）→ 单测锁定三态 → 全端回归。

---

## 【以下为 v1 原始内容，已作废，仅供参考】

> 架构师：高见远（Gao） · 目标：DisplayType.ONE_WAY_COUNTDOWN 且 repeatUnit != NONE 的倒数日，到期当天「就是今天」，次日起显示层滚动到引擎下次日期继续倒数，永不显示「已结束」。
> 硬约束：**仅显示层滚动，不写数据库**（targetDate / endType / endCount 等字段口径不变）。

---

## 0. 先说结论：一处关键前提需要修正

team-lead 的任务描述里假设：

> 「只看还有 + 重复」项过了目标日期（remainingDays==null）时直接落进「已结束」，走不到后面重复项的下次日期处理。

**经精读引擎代码，这个假设对「长期重复（FOREVER）/ 未耗尽重复项」不成立。** 事实是：

`RecurrenceEngine.anchor()`（184–219 行）对重复项采用**动态步进**：`first` 取「第一个 `date >= today` 的有效发生」（198 行），因此过了 targetDate 后，引擎会自动算出下一个未来发生日，`remainingDays` 是**正数**，`nextDate` 是**未来日期**，`ended=false`。

因此当前 `heroViewOf` 中 `isEnded = (remaining == null)` 对**正常重复项**就是 `false`，本来就不会进入「已结束」分支，通用分支（1542–1578 行）已经显示「还有 N 天」+ 下次日期。**长期重复项的滚动能力现状已具备。**

真正会命中「已结束」分支的重复项只有一类：**终止型重复已耗尽**（`endType=COUNT` 次数用完 / `UNTIL_DATE` 截止 / 农历超 2100 / 步数预算耗尽），此时 `first=null → remainingDays=null → ended=true`。

所以本次改动的实际效果与风险边界是：

| 目标 | 真实改动点 | 影响面 |
|------|-----------|--------|
| 重复项「永不显示已结束」 | 收紧 `isEnded` 为「仅不重复项才结束」 | 只改变**终止耗尽型重复项**的展示；长期重复项行为不变（本来就正确） |
| 保护其它显示类型 | `isToday` 分支在最前，先于结束判断 | 双向 / 只看已过 / 当天 全部不受影响 |

> ⚠️ 需要 team-lead / 产品确认的边界见 §5「待明确事项」——核心是「终止型重复耗尽后显示什么」。

---

## Part A · 系统设计

### 1. 实现方案

#### 1.1 核心困难点

1. **两套「结束」口径并存**：引擎 `Anchor.ended = first==null && unit!=NONE`（217 行）与 UI `isEnded = remainingDays==null`（1530 行）是独立判断。不能简单用 `a.ended` 替换，否则不重复项过期（`ended=false`，但应显示「已结束」）会被破坏。
2. **「已结束」文案有多个出口**：Hero 卡片、列表行、详情页、状态小字各有一处判断，必须同步收紧，否则出现「卡片滚动了、列表还说已结束」的分裂。
3. **共用纯函数**：`heroViewOf` 被应用内卡片与 Glance 桌面卡片共用，改动必须对无 VM 场景安全。
4. **零写库**：滚动完全由 `anchorFor(item, today)` 在渲染时计算，不触碰 Room 字段。

#### 1.2 方案选型

| 选择 | 决策 | 理由 |
|------|------|------|
| 修改引擎 `anchor()` / `ended` | ❌ 不改 | 引擎语义正确且被 Notifier、HomeScreen 依赖；改它会波及提醒与「即将到来」过滤 |
| 写库滚动 targetDate | ❌ 禁止 | 硬约束；破坏历史/统计/编辑口径 |
| 改 UI 展示层判定 | ✅ 采用 | 最小改动面，纯函数，天然覆盖应用内 + 桌面卡片 |
| 引入新状态枚举 | ❌ 不引入 | 复用 `HeroTone`/`DualKind` 现有值即可表达空态 |

#### 1.3 架构模式

保持现有 **纯函数视图模型**：`heroViewOf(item, anchor, privacyOn, today) -> HeroView`。所有判定从 `CountdownEntity`（读 `repeatUnit` / `displayType`）+ `Anchor`（读 `remainingDays` / `nextDate` / `isToday` / `ended`）派生，无副作用、无全局状态，桌面卡片可直接复用。

#### 1.4 改动前后逻辑对照（核心）

```kotlin
// ===== heroViewOf() 现状（1530, 1533 行）=====
val remaining = a.remainingDays
val isEnded = remaining == null
if (dt == DisplayType.ONE_WAY_COUNTDOWN && isEnded) { /* 已结束卡片 */ }

// ===== 改为：结束态只对「不重复」项成立 =====
val remaining = a.remainingDays
val isEnded = remaining == null && !repeated   // ← repeated 已在 1492 行算出
if (dt == DisplayType.ONE_WAY_COUNTDOWN && isEnded) { /* 已结束卡片，仅不重复项可进入 */ }
```

`isToday` 分支（1507 行）位于结束判断之前且对所有方向生效，重复项「当天=就是今天」自动保持正确，无需改动。

#### 1.5 展示结果矩阵（ONE_WAY_COUNTDOWN）

| 项类型 | 场景 | remaining | repeated | 新 isEnded | 命中分支 | 卡片展示 |
|--------|------|-----------|----------|-----------|---------|---------|
| 不重复 | 当天 | 0 | false | false | isToday | 就是今天（保持） |
| 不重复 | 未到期 | >0 | false | false | 通用 | 还有 N 天（保持） |
| 不重复 | 已过期 | null | false | **true** | 已结束 | 已结束 ✅ **保持现状** |
| 重复·未耗尽 | 当天 | 0 | true | false | isToday | 就是今天 ✅ |
| 重复·未耗尽 | 次日及以后 | >0 | true | false | 通用 | 还有 N 天 + 下次日期 ✅ **本就正确** |
| 重复·已耗尽 | — | null | true | **false** | 通用 | 「—」+ 目标日期空态，不再显示「已结束」⚠️ |

### 2. 文件清单

| 文件（相对路径） | 改动性质 | 具体改动点 |
|------------------|---------|-----------|
| `android/app/src/main/java/com/dailyrecord/app/ui/screens/CountdownScreens.kt` | **修改（唯一改动文件）** | ① `heroViewOf` 1530 行 `isEnded` 收紧；② `dualDays` 303–304 行列表行结束态；③ `anchorCaption` 178–179 行状态小字（防御性，当前无调用点）；④ 详情页 `InfoCell("下次")` 1397 行文案 |
| `android/app/src/main/java/com/dailyrecord/app/ui/CountdownWidget.kt` | 不改（验证） | 通过 `heroViewOf` 自动继承新逻辑；确认 `view.tone==ENDED` 灰底分支对重复项不再触发 |
| `android/app/src/main/java/com/dailyrecord/app/util/Notifier.kt` | 不改（验证） | `dueItems()` 已按 `anchor.ended` + `remainingDays` 过滤，口径与新卡片一致，无需调整 |
| `android/app/src/main/java/com/dailyrecord/app/util/RecurrenceEngine.kt` | 不改 | 引擎 `ended`/`remainingDays` 语义保持不变 |
| `android/app/src/main/java/com/dailyrecord/app/ui/screens/HomeScreen.kt` | 不改（验证） | 「即将到来」已按 `!ended && remainingDays!=null` 过滤，天然排除耗尽项 |
| `android/app/src/main/java/com/dailyrecord/app/AppViewModel.kt` | 不改 | `anchorFor` 为纯透传 |
| `android/app/src/main/java/com/dailyrecord/app/data/Entities.kt` | 不改 | 无字段变更 |

### 3. 数据结构与接口变化

**无数据结构 / 接口变化。** 不新增字段、不改 `Anchor`、`HeroView`、`DualKind`、`HeroTone` 定义，不新增包。改动全部是展示层纯函数内部的布尔判定与文案选择。

复用的现有接口：

| 接口 | 签名 | 本次用途 |
|------|------|---------|
| `RecurrenceEngine.anchorFor` | `(e: CountdownEntity, today: LocalDate) -> Anchor` | 渲染时取动态锚点（不写库） |
| `RecurrenceEngine.repeatUnitLiteral` | `(raw: String) -> String` | 归一化判断「是否重复」（R8 安全，`!= "NONE"`） |
| `heroViewOf` | `(item, a, privacyOn, today) -> HeroView` | 应用内 + 桌面卡片共用 |
| `dualDays` | `(item, a, vm) -> Pair<DualDay?, DualDay?>` | 列表行双栏数据 |

### 4. 程序调用流程

见 `docs/sequence-diagram.mermaid`（核心：`showCountdown` 渲染时 `anchorFor → heroViewOf → isEnded 收紧 → 分支返回`，以及列表行、桌面卡片、提醒三条旁路的口径一致性）。类关系见 `docs/class-diagram.mermaid`。

**关键流程说明：**

- **应用内 Hero / 详情卡片**：`CountdownListScreen`/`CountdownDetailScreen` → `vm.anchorFor(item, today)` → `heroView()` → `heroViewOf()`。收紧后的 `isEnded` 决定重复项不再落入「已结束」。
- **桌面卡片**：`CountdownWidget.provideGlance()` → `RecurrenceEngine.anchorFor(it, today)` → `heroViewOf(it, a, privacyOn, today)` → `WidgetContent`。**同一纯函数，改动自动生效，无额外代码。**
- **列表行**：`CountdownRowContent` → `dualDays()`。需在 `dualDays` 内同步收紧，否则耗尽项右侧仍显示「已结束」。
- **提醒**：`Notifier.checkAndNotify()` → `dueItems()` 用 `anchor.ended`/`remainingDays` 过滤。长期重复项卡片说「还有 N 天」→ 提醒也说「还有 N 天」；耗尽项卡片为空态 → 提醒不触发。**口径一致，无需修改。**
- **「即将到来」**：`HomeScreen` 用 `!ended && remainingDays!=null` 过滤，耗尽项本就不展示，与新卡片一致。

### 5. 待明确事项（Anything UNCLEAR）

| # | 问题 | 影响 | 建议默认 |
|---|------|------|---------|
| Q1 | **终止型重复（共 N 次 / 截止某日）耗尽后应如何展示？** 引擎此时确实无下次日期（`nextDate=null`）。用户「永不显示已结束」若覆盖此类，则只能显示空态「—」 | 决定 `dualDays`/详情页空态表现 | 按用户字面要求：不显示「已结束」，显示「—」空态（本设计采用） |
| Q2 | 用户观察到的「重复项已结束」具体是哪种配置？若为长期重复（FOREVER），按代码事实不应复现，可能是历史数据 `repeatUnit` 落库异常或被判为 NONE | 决定是否需要额外数据排查 | 请提供复现条目的 `repeatUnit`/`endType`/`targetDate` 实测值 |
| Q3 | 「永不显示已结束」是否也要求详情页「下次」栏、列表副标题同步？ | 决定 T02 范围 | 建议同步（本设计已纳入），保证全端口径统一 |
| Q4 | 重复项当天已显示「就是今天」（`isToday` 分支覆盖所有方向），是否符合预期？ | 无需改动 | 视为符合 |

> 若产品对 Q1 选择「终止项仍应显示已结束」，则只需把 `isEnded` 收紧条件进一步限定为「未耗尽的重复项」，即 `isEnded = remaining==null && !repeated` 改为 `isEnded = a.ended || (remaining==null && !repeated)`——但这将违背用户「永不显示已结束」的字面要求，**需明确后再定**。

---

## Part B · 任务分解

### 6. Required Packages

**无新增第三方依赖。** 本需求为存量 Kotlin + Jetpack Compose + Room + Glance 项目的展示层逻辑调整，复用现有依赖即可。

### 7. 任务列表（按依赖顺序）

> 说明：本需求为**存量项目增量修改**，改动集中于 `CountdownScreens.kt` 一个文件，不涉及新建项目基础设施（配置文件 / 入口 / 依赖声明均已存在），故不设「基础设施」任务。按功能关注点分为 3 个任务，均不超过 5 个任务上限。

#### T01 · 核心卡片逻辑：收紧「已结束」判定 【P0】

- **源文件**：`android/app/src/main/java/com/dailyrecord/app/ui/screens/CountdownScreens.kt`
- **依赖**：无
- **改动**：
  1. `heroViewOf()` 第 1530 行：`val isEnded = remaining == null` → `val isEnded = remaining == null && !repeated`；同步更新第 1532 行注释为「仅不重复项才有结束态」。
  2. 确认 `repeated`（1492 行）在结束判断之前已计算（`repeatUnitLiteral != "NONE"`）。
  3. **不得改动** `isToday` 分支（1507–1514）与「只看已过」分支（1518–1527）的顺序与内容。
- **验收**：不重复过期项仍显示「已结束」；重复·未耗尽项次日仍显示「还有 N 天」+ 下次日期；重复当天仍显示「就是今天」；重复耗尽项不再显示「已结束」。

#### T02 · 全端「已结束」口径同步（列表行 / 详情页 / 状态小字）【P0】

- **源文件**：`android/app/src/main/java/com/dailyrecord/app/ui/screens/CountdownScreens.kt`
- **依赖**：T01
- **改动**：
  1. `dualDays()` 303–304 行：`ONE_WAY_COUNTDOWN` 分支中，`remain==null` 时若为重复项则返回 `null to null`（收起右侧栏，不显示「已结束」），仅不重复项返回 `DualDay(DualKind.ENDED, "—")`。使列表行 `CountdownRowContent`（440–446 行）不再对重复项显示「已结束」。
  2. 详情页 `InfoCell("下次")`（1397 行）：`detailNext==null && 重复项` 时显示「—」而非「已结束」（`isToday` 优先）。
  3. `anchorCaption()` 178–179 行（防御性，当前无调用点）：`ONE_WAY_COUNTDOWN` 且 `remainingDays==null` 时，重复项返回 `""`，仅不重复项返回「已结束」。
- **验收**：列表行、详情页、状态小字与 Hero 卡片对同一条目展示一致，无「卡片滚动 / 列表已结束」分裂。

#### T03 · 三态矩阵回归验证（应用内 + 桌面 + 提醒）【P1】

- **源文件（验证，不改）**：`CountdownScreens.kt`、`CountdownWidget.kt`、`Notifier.kt`、`HomeScreen.kt`
- **依赖**：T01、T02
- **验证矩阵**：显示类型（只看还有 / 双向 / 只看已过）× 重复配置（不重复 / FOREVER / COUNT 耗尽 / UNTIL_DATE 耗尽）× 时间态（当天 / 次日 / 过期），逐格核对以下出口：
  1. 应用内 Hero 卡片（列表首页 + 详情页）
  2. Glance 桌面卡片（确认继承 `heroViewOf`，`tone==ENDED` 灰底不再误触发）
  3. 列表行双栏（`dualDays`）
  4. 提醒 `Notifier.dueItems()`：卡片说「还有 N 天」⇔ 提醒触发；卡片空态 ⇔ 不提醒
  5. 首页「即将到来」过滤
- **验收**：全矩阵无「提醒说已结束 / 卡片说还有 N 天」分裂；无任何代码路径写库（检查 `targetDate` / `endType` / `endCount` 未被修改）。

### 8. Shared Knowledge（给工程师）

- 「是否重复」统一用 `RecurrenceEngine.repeatUnitLiteral(item.repeatUnit) != "NONE"`，**不要**直接用 `item.repeatUnit` 字符串比较（R8 混淆与大小写/空格归一化原因）。
- **不要**用 `a.ended` 替代 `remainingDays == null` 作为「已结束」判据：引擎对不重复项的过期返回 `ended=false`，直接用 `a.ended` 会让不重复过期项不显示「已结束」，破坏现状。
- `isToday` 分支必须保持在所有结束判断之前，否则「当天=就是今天」会被结束态覆盖。
- 桌面卡片与应用内卡片共用 `heroViewOf`；只在 `heroViewOf` 及其调用的纯函数内改动，即可保证两端一致。
- 全部判定为纯函数派生，**禁止任何写库操作**；`targetDate` 字段在整个需求中保持不变。
- 隐私遮蔽：所有日期/数字文案沿用既有 `mask` / `maskNum` / `vm.mask`，不新增明文出口。

### 9. 任务依赖图

```mermaid
graph LR
    T01[T01 核心卡片 isEnded 收紧 P0] --> T02[T02 列表/详情/小字口径同步 P0]
    T02 --> T03[T03 三态矩阵回归验证 P1]
    T01 --> T03
```

### 10. 变更影响面小结

| 关注点 | 结论 |
|--------|------|
| 是否写数据库 | 否（纯展示层计算） |
| 其它显示类型 | 双向 / 只看已过：不进入收紧分支，行为不变 |
| 「就是今天」 | `isToday` 分支前置且未改，行为不变 |
| 桌面卡片 | 共用 `heroViewOf`，自动生效，无需改动 |
| 提醒口径 | 已按引擎锚点过滤，与新卡片一致，无需改动 |
| 需要改动的文件数 | 1（`CountdownScreens.kt`） |
