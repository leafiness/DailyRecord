# 「重复项过期自动变成只看已过」根因分析

> 架构师：高见远（Gao） · 仅分析，不改代码、不发版
> 用户现象原话：「现在是重复情况下，日期过了自动变成只看已过了」
> 结论性质：**UI 编辑页方向推断 bug（数据被改写）** —— 不是引擎 bug，不是展示层判据 bug，也不是单纯配置认知问题。

---

## 一、确切根因（一句话）

编辑页 `initialDir` 的 `when` 表达式**遗漏了 `DisplayType.ONE_WAY_COUNTDOWN` 分支**，导致编辑一条「只看还有」的重复项时，方向被 `autoDisplayType(targetDate, today)` 按**首次 targetDate** 重新推断；一旦 targetDate 已过，就被判成 `ONE_WAY_POSITIVE`（只看已过），保存时连带把 `repeatUnit` 强制抹成 `NONE`、`displayType` 落库成 `ONE_WAY_POSITIVE`。于是该项真的变成「只看已过 + 不重复」，展示正数日（已过 X 天）。

---

## 二、逐行代码路径（复现链）

设：重复项 `displayType=ONE_WAY_COUNTDOWN`、`repeatUnit=MONTH`、`targetDate=2026-01-01`，今天 `2026-06-15`（日期已过，引擎仍能算下次日期）。用户进入编辑页改任意字段（如提醒）后保存。

| 步骤 | 代码位置 | 执行结果 |
|------|---------|---------|
| ① 方向初始化 | `CountdownScreens.kt:512-519` `initialDir` | `lit = ONE_WAY_COUNTDOWN` → when **无匹配分支** → 落 `else -> null` ⇒ `initialDir=null` |
| ② 触摸标记 | `:520-522` | `touchedOnEnter = (initialDir != null) = false` ⇒ `displayDirTouched=false`（系统认为"用户没手选过"） |
| ③ 方向取值 | `:521` | `displayDir = null ?: autoDisplayType("2026-01-01", 2026-06-15)` |
| ④ 自动推断 | `:75-78` `autoDisplayType` | `targetDate(01-01) > today(06-15)` 为 false ⇒ 返回 **`"ONE_WAY_POSITIVE"`** ⚠️ 只看 targetDate，**完全不感知重复规则/引擎下次日期** |
| ⑤ 保存抹重复 | `:562-564` | `finalRepeatUnit = if (displayDir=="ONE_WAY_POSITIVE") "NONE" else repeatUnit` ⇒ **`repeatUnit` 被抹成 NONE** |
| ⑥ 方向落库 | `:573-581` | `finalHasPast = finalRepeated(false) \|\| targetDate<=today(true) = true` ⇒ `finalDisplayType="ONE_WAY_POSITIVE"` |
| ⑦ 写库 | `AppViewModel.kt:256-291 saveCountdown` | 原样落库：`displayType=ONE_WAY_POSITIVE, repeatUnit=NONE`，`refreshWidgets()` 同步桌面卡片 |
| ⑧ 展示 | `CountdownScreens.kt:1516-1527 heroViewOf` | `dt==ONE_WAY_POSITIVE` ⇒ 命中正数日分支，tag="正数日"、days=`anchorBigDaysText`=已过天数 ⇒ **用户看到「只看已过」** |

**注意**：全过程用户从未主动改"关注方向"chip（`:714-718` 点击才会置 `displayDirTouched=true`），所以表现为「**自动**变成只看已过」。这正是"自动"二字的来源。

### 触发条件小结
- 条目原本是「只看还有」（ONE_WAY_COUNTDOWN，含重复项）；
- targetDate 已过（<= today）；
- 用户进编辑页并保存（改任意字段，或仅点保存）；
- `initialDir` 因遗漏分支无法锁定原方向 → 被自动推断覆盖。

---

## 三、逐条回应 team-lead 的四个疑点

| 疑点 | 核查结论 |
|------|---------|
| **1. 哪个 UI 位置什么表现？** | 卡片大数字/胶囊 tag 变「正数日 · 已过 X 天」（`heroViewOf:1516-1527`），列表行/详情页同期变成正数日口径。**根因不在展示层，而在编辑页把 displayType 改写成了 ONE_WAY_POSITIVE**。不是"显示类型设置控件被用户改"，是系统自动推断改的。 |
| **2. 引擎 first 取不取未来日期 / positiveDays 是否误用？** | 取得到。重复项过期后 `first=下次日期`、`remainingDays>0`、`positiveDays` 也非 null，但展示层 `primarySide:122-144` 对 ONE_WAY_COUNTDOWN 优先取 `remainingDays`（→COUNTDOWN，positive=false），**不会误选正数侧**。展示层判据本身正确。问题在 displayType 已不是 ONE_WAY_COUNTDOWN。 |
| **3. landing/includeStartDay/农历组合会不会让 first=null 却显示正数日？** | 不会。ONE_WAY_COUNTDOWN 下 `remainingDays==null` 时：`primarySide→NONE`、`dualDays:303-304→ENDED("—")`、`anchorCaption:178-179→"已结束"`，全部是结束态，**没有任何一条路径显示正数日**。只有 `displayType==ONE_WAY_POSITIVE` 才会显示正数日。 |
| **4. displayType 是否在编辑/保存时被改写？** | **是，这就是根因**。`trySave:562-581` + `AppViewModel.saveCountdown:287` 明确改写。见第二节步骤⑤⑥⑦。 |

---

## 四、为什么上一轮「耗尽/已结束」分析没覆盖

上一轮针对的是「displayType 仍为 ONE_WAY_COUNTDOWN 时，终止型重复耗尽 → 已结束」的展示逻辑，那条链路自洽、无 bug。本现象的 displayType **已经被编辑页改写**，属于数据被污染后的展示，是另一条独立链路。两者互不矛盾。

---

## 五、修正方案（精确行号 + 改法）

### 5.1 【P0 主修】修复方向初始化遗漏 —— `CountdownScreens.kt:512-519`

```kotlin
val initialDir = remember(existing) {
    val lit = existing?.displayType?.let { parseDisplayType(it) }
    when (lit) {
        DisplayType.TWO_WAY_POSITIVE, DisplayType.TWO_WAY_COUNTDOWN -> "TWO_WAY_COUNTDOWN"
        DisplayType.ONE_WAY_COUNTDOWN -> "ONE_WAY_COUNTDOWN"   // ← 补上这一分支（根因修复）
        DisplayType.ONE_WAY_POSITIVE -> "ONE_WAY_POSITIVE"
        else -> null // 仅新建/非法值才按日期推断
    }
}
```
效果：编辑任意已存在条目时方向被锁定为原值，`touchedOnEnter=true`、`displayDirTouched=true`，`applyAutoDir`（`:528-530`）不再自动重判。重复项的 repeatUnit 不会被 `:563` 抹掉。

### 5.2 【P1 防御】让方向自动推断感知"重复"

`autoDisplayType(date, today)`（`:75-78`）只看首次日期，对重复项语义错误——重复项只要未耗尽就永远有"还有"。两处需加固：

- `:521` 初始化 & `:525 autoDir`：若 `repeatUnit != NONE`，方向默认应为 `ONE_WAY_COUNTDOWN`（或保留原值），不应按 targetDate 推断。可传一个 `repeated` 参数给 `autoDir`，或新增 `autoDisplayTypeFor(date, today, repeated)`。
- `:653 DateField onDate` / `:644,648,940 applyAutoDir`：改日期时同样受 `displayDirTouched` 控制；修复 5.1 后旧项已锁方向，新建重复项仍建议按"重复优先"推断。

### 5.3 【P1 防呆】保存时不静默抹掉用户配置的重复规则 —— `CountdownScreens.kt:562-564`

现状：只要 `displayDir==ONE_WAY_POSITIVE` 就无条件 `finalRepeatUnit="NONE"`。建议仅当用户**主动选择**「只看已过」（`displayDirTouched==true` 且点选）时才抹；因自动推断落入该方向时保留原 repeatUnit。或至少在抹之前提示。

### 5.4 【P2 存量】已被污染数据的处理（待产品决策）

已经变成 `displayType=ONE_WAY_POSITIVE, repeatUnit=NONE` 的存量条目，原重复规则已被抹、无法自动还原。选项：
- (a) 提示用户手动重新配置；
- (b) 若有备份/历史版本可推断则数据迁移（成本高，不建议）。

---

## 六、不需要改的部分（已验证正确）

- `RecurrenceEngine.kt` 全部（引擎 first/ended 判定自洽，无需改）；
- `heroViewOf` / `primarySide` / `dualDays` / `anchorCaption` / 详情页（展示层判据对 ONE_WAY_COUNTDOWN 正确，问题在于 displayType 被改写）；
- `Notifier.kt` / `HomeScreen.kt`（口径跟随引擎/displayType，修复后自动一致）。

---

## 七、给用户的验证建议（低成本确认）

1. 打开那条已"变成只看已过"的条目 → 编辑页 → 看"关注方向"是否高亮在「只看已过」、且"重复规则"区是否显示"不重复"（若是，即坐实 5.1 路径）。
2. 新建一条 targetDate 设为**过去**、带重复的条目，看方向是否默认落在「只看已过」（若是，坐实 `autoDisplayType` 不看重复）。
3. 无需提供引擎日志；此 bug 可通过 UI 操作 100% 复现。

---

## 八、任务列表（最大 5 个，按依赖顺序）

| 任务 | 名称 | 源文件/动作 | 依赖 | 优先级 |
|------|------|------------|------|--------|
| T01 | 修复 initialDir 遗漏 ONE_WAY_COUNTDOWN 分支 | `CountdownScreens.kt:512-519` | — | P0 |
| T02 | 方向自动推断感知重复 + 保存不静默抹重复 | `CountdownScreens.kt:75-78, 521, 525, 528-530, 562-564, 644,648,653,940` | T01 | P1 |
| T03 | 存量污染数据处理方案（待产品决策并重配置提示） | 产品决策 + 可选 `CountdownScreens.kt` 提示文案 | T01 | P2 |
| T04 | 回归验证：编辑旧「只看还有」重复项不自动变方向 | 编辑页各方向 × targetDate 过去/未来 × 重复/不重复；桌面卡片同步 | T01,T02 | P1 |

> 说明：本需求为存量项目增量修复，不涉及新建基础设施，故不设基础设施任务。
