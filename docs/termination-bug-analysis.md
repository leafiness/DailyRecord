# 终止型重复「已结束」Bug 重新分析（推翻上一版方案）

> 架构师：高见远（Gao）
> 背景：用户拍板 Q1=耗尽后仍显示「已结束」，Q2=实际看到的是终止型（COUNT/UNTIL_DATE）重复项。
> 本文只做分析设计，不改代码、不发版。

---

## 一、结论先行

1. **我上一版方案（收紧 `isEnded = remaining==null && !repeated`，让耗尽重复项显示「—」空态）方向错误，现予撤销。** 用户明确要求耗尽后保持「已结束」，而当前 `heroViewOf` 第 1530/1533 行的 `isEnded = (remaining == null)` 恰好对「耗尽重复项」返回 true、**本来就显示「已结束」**。这一行不需要改。

2. **对用户诉求的正确理解**：`只看还有 + 终止型重复`，在「还没真正耗尽」时，到期后应滚动到下次日期继续倒数（现状已支持）；只有「真的耗尽」（次数用完 / 截止日过）才显示「已结束」（现状也支持）。用户看到的异常，要么是**数据配置使引擎认为已耗尽**，要么是**某个具体边界 case 引擎误判**。

3. **逐函数精读 + 具体日期推演的结论**：标准公历 COUNT / UNTIL_DATE 场景，引擎判定**自洽、无 bug**——未耗尽时 `first != null / remainingDays>0 / ended=false`，耗尽时 `first==null / remainingDays=null / ended=true`。我**未能**用纯静态推演找到一个「明确未耗尽却被判 first==null」的确定性 bug。但有 **3 个高危边界**需要条目真实数据才能确认（见第四节）。

4. **因此我不建议盲目改引擎**。当前信息不足以定位根因，需要 team-lead 向用户提供复现条目的配置字段（第六节清单）。拿到数据后可直接套用本文第五节的「判定表」快速定位是数据问题还是引擎 bug。

---

## 二、四个函数精读（决定 first 是否为 null 的全部逻辑）

`first`（第一个 `date >= today` 的有效发生）是否为 null，是 `remainingDays`/`ended` 的唯一决定因素。链路如下：

### `anchor()`（184–219）
```
skip = estimateStepNear(rule, today)          // 估算窗口起点 step
emittedBefore = emittedCountBefore(rule, skip)
for occurrence in occurrences(fromStep=skip, maxSteps=2000):
    if first==null && occurrence.date >= today: first = occurrence   // 取第一个 >= today
    if occurrence.date > today: break
nextDate      = first?.date
remainingDays = first?.date - today            // first==null → null
ended         = first==null && unit != NONE    // ← UI 的「已结束」本质来源
```

### `occurrences()`（229–255）—— 四条「掐断」出口（任何一条触发都会让 first 变 null）
| 出口 | 代码 | 含义 |
|------|------|------|
| ① COUNT 头断 | `if endType==COUNT && emit>=targetCount break`（循环首） | 窗口起点前次数已用完 |
| ② COUNT 尾断 | `emit++` 后 `if endType==COUNT && emit>=targetCount break` | 本次是第 N 次，之后无 |
| ③ UNTIL_DATE 断 | `if endType==UNTIL_DATE && date.isAfter(endDate) break` | 发生日严格晚于截止日 |
| ④ 农历断 | `if LUNAR && date.year>2100 break` | 超农历上限 |
| ⑤ SKIP 跳过 | `date = occurrenceAtStep(step) ?: continue` | 无此日不产出（不占号） |
| ⑥ 去重跳过 | `if lastEmitted!=null && !date.isAfter(lastEmitted) continue` | CLAMP 极端下重复日期 |

### `emittedCountBefore()`（297–301）
```
if beforeStep<=0 or unit==NONE: return 0
if endType==FOREVER && landing==CLAMP: return beforeStep   // 闭式
else: return occurrences(fromStep=0, maxSteps=beforeStep).count()  // COUNT/UNTIL/SKIP 走这段
```
⚠️ 这是最长跨度、最易出问题的地方：COUNT/UNTIL_DATE 时它会**重新跑一遍 occurrences(0, skip)** 来数已发生次数，而 skip 由 `estimateStepNear` 估算。

### `estimateStepNear()`（261–291）
```
DAY:   DAYS.between(origin, day) / n
YEAR:  (day.year - origin.year) / n           （农历用 lunarYear 差）
MONTH: 公历月差 / n；农历用 lunarMonthOrdinal 差 / n
withMargin = raw - 4 (ESTIMATE_MARGIN)
if withMargin<=0: return 0 else min(withMargin, Int.MAX)
```
⚠️ 整数除法向下取整；农历依赖 `lunarMonthOrdinal`（1900–2100，闰月按真实月序 +1）。

---

## 三、具体日期推演（全部通过，未发现确定性 bug）

### COUNT（共 N 次，含首次）— 公历 MONTH，origin=2026-01-01，N=3，interval=1，CLAMP
有效发生：step0=01-01、step1=02-01、step2=03-01。

| today | skip | emittedBefore | occurrences 产出 | first | remainingDays | ended | 显示 | 是否符合预期 |
|-------|------|---------------|------------------|-------|---------------|-------|------|-------------|
| 2026-01-20 | 0 | 0 | 01/01,02/01,03/01 | 02-01 | 12 | false | 还有 12 天 | ✅ 未耗尽→滚动 |
| 2026-03-01 | 0 | 0 | 同上 | 03-01(等于today) | 0 | false | 就是今天 | ✅ 当天 |
| 2026-03-15 | 0 | 0 | 同上（三次都<today） | null | null | **true** | 已结束 | ✅ 耗尽→结束 |
| 长跨度 2028 + origin=2020,N=100 | 估算skip≈96 | occurrences(0,skip).count() | 窗口内后续发生 | 第一个≥today | >0 | false | 还有 N 天 | ✅ 未耗尽→滚动 |

**COUNT 判定自洽**：`emit` 从 `emittedCountBefore(skip)` 起算，到第 N 次 break；未用完则窗口内必有 `first`。

### UNTIL_DATE（截止日）— 公历 MONTH，origin=2026-01-01，endDate=2026-03-15，interval=1
有效发生：01-01、02-01、03-01（04-01 > 03-15 被出口③截断）。

| today | skip | occurrences 产出 | first | remainingDays | ended | 显示 | 是否符合预期 |
|-------|------|------------------|-------|---------------|-------|------|-------------|
| 2026-01-20 | 0 | 01/01,02/01,03/01 | 02-01 | 12 | false | 还有 12 天 | ✅ |
| 2026-03-15 | 0 | 同上（03-01<today, 04-01被截） | null | null | **true** | 已结束 | ⚠️ 见下 |
| 2026-02-28 | 0 | 同上 | 03-01 | 1 | false | 还有 1 天 | ✅ |

**关键边界澄清（回应 team-lead 第 2 个怀疑点）**：`date.isAfter(endDate)` 用的是**严格大于**，截止日当天的 occurrence **不会被排除**。
- 例：endDate=2026-03-01、发生日恰为每月 01 号，today=2026-03-01 → 03-01 被产出且 `date==today` → `isToday=true` → 显示「就是今天」，**不是已结束**。
- 上表 today=2026-03-15 显示已结束，是因为**下一个发生日 04-01 晚于截止日 03-15**，规则本就该在 03-01 后结束——这是**正确行为**，不是 bug。

### 农历终止型
`lunarMonthOrdinal` 与 `lunarMonthFromOrdinal` 严格配对（LunarUtils.kt 92–130），`estimateStepNear` 减去 margin=4 回退，窗口能覆盖 today 附近。**静态推演未发现可复现的误判**；农历闰月 + SKIP + COUNT 叠加是理论上最复杂的组合，需真实数据验证。

---

## 四、三个高危边界（需真实数据确认，可能是「元凶」）

| # | 边界 | 机制 | 现象 | 可能性 |
|---|------|------|------|--------|
| H1 | **endCount / endDate 值被用户理解为「再重复 N 次」而非「含首次共 N 次」** | 引擎 `targetCount=endCount`（含首次），用户按「额外次数」配置时，实际次数比预期少 1 次就耗尽 | 用户认为「还没用完」但显示已结束 | **高** |
| H2 | **截止日 endDate 落在两次发生日之间** | 如 endDate=03-15、每月 01 号发生，03-01 后下一个 04-01 被截断 → 引擎判耗尽 | 用户设的截止日还没「到感觉上」，却已结束 | **高** |
| H3 | **历史数据 repeatUnit 被存成 NONE / endType 与 endCount 不匹配** | `parseRepeatUnit` 只认字面量；`endType=COUNT && endCount=0` 降级 FOREVER；旧数据大小写/空格会被归一 | 配置界面看着是重复，引擎按 NONE 处理 | 中 |

> 这三类都不是「引擎算错」，而是**配置语义 / 边界认知差异**。若用户数据命中其中一条，则**无需改代码**，只需纠正配置或补产品文案说明。

---

## 五、修正后的设计（保持「耗尽→已结束」不变）

### 5.1 判定语义（锁定，不改）

```
是否「已结束」 = a.remainingDays == null && 该项非当天(a.isToday==false)
                （对重复项，这等价于 a.ended==true）
```

- **不重复项过期** → remainingDays==null → 已结束 ✅（现状）
- **重复项未耗尽** → remainingDays>0 → 继续倒数 + 下次日期 ✅（现状已滚动）
- **重复项耗尽** → remainingDays==null、ended=true → 已结束 ✅（用户 Q1 要求，现状正确）

**结论：heroViewOf / dualDays / anchorCaption / 详情页 1397 行的现有判定全部与上述语义一致，一律不改。** 撤销上一版对这 4 处的修改建议。

### 5.2 引擎是否需要改？

- **当前证据不足以判定引擎有 bug**（三节推演全部自洽）。**不建议在拿到复现数据前改引擎**。
- 若后续数据证实是引擎误判，按「第四节 H1–H3 定位 → 第六节数据验证 → 定点修 `occurrences()` 对应出口」处理，并评估影响（见 5.3）。
- 可考虑的唯一**防御性增强**（非必须，待数据）：`emittedCountBefore` 对 COUNT/UNTIL_DATE 的递归 `occurrences(0, skip).count()` 在极端长跨度下开销较大，可优化为闭式/缓存，但这是性能问题，不解决「已结束」误判。

### 5.3 若改引擎的影响评估（预案）

| 依赖方 | 依赖方式 | 影响 |
|--------|---------|------|
| Notifier.dueItems | `anchor.ended` + `remainingDays` 过滤 | 若修正 first 判定，提醒口径自动跟随，一致；无需改代码 |
| HomeScreen「即将到来」 | `!ended && remainingDays!=null` | 自动跟随，无需改 |
| 桌面卡片 CountdownWidget | 共用 `heroViewOf` | 自动跟随，无需改 |
| AppViewModel.anchorFor | 纯透传 | 无影响 |

→ **引擎单点修复即可全局一致**，风险可控。

---

## 六、需要用户提供的复现数据（定位必需）

请 team-lead 向用户提供**出现「已结束」的那一条**倒数日的以下字段（可从详情页/编辑页/导出 JSON 读取）：

| 字段 | 说明 |
|------|------|
| `targetDate` | 首次/目标日期 |
| `repeatUnit` | NONE / YEAR / MONTH / DAY |
| `repeatInterval` | N |
| `endType` | FOREVER / COUNT / UNTIL_DATE |
| `endCount` | 共几次（含首次） |
| `endDate` | 截止日 |
| `calendarType` | solar / lunar |
| `lunarMonth` / `lunarDay` / `lunarLeap` | 农历规则（lunar 时） |
| `landing` | CLAMP / SKIP |
| **今天日期** | 复现当天 |
| **期望行为** | 用户认为「应该显示还有 N 天」的具体 N 和下次日期 |
| **出现位置** | 卡片 / 列表行 / 桌面卡片 / 详情页哪一处的「已结束」 |

拿到后对照第三节判定表即可 5 分钟内定位：若数据命中 H1/H2 → 配置问题（改配置/文案）；若数据表明「未耗尽却已结束」→ 引擎 bug（定点修 occurrences）。

---

## 七、任务列表（按新方案重出，最多 5 个）

| 任务 | 名称 | 源文件或动作 | 依赖 | 优先级 |
|------|------|-------------|------|--------|
| T01 | 收集复现数据并定位根因 | 向用户索取第六节字段；对照本文第三节判定表 + 第四节 H1–H3 判定是「配置问题」还是「引擎 bug」 | — | P0 |
| T02 | 若配置问题：纠正配置 / 补产品文案 | 无需改代码；或在编辑页对「共 N 次（含首次）」「截止日」补口径说明（CountdownScreens.kt 表单区，可选） | T01 | P1 |
| T03 | 若引擎 bug：定点修复 occurrences 判定出口 | RecurrenceEngine.kt 的 COUNT/UNTIL_DATE 出口；Notifier/HomeScreen/桌面卡片自动跟随（5.3） | T01 | P0 |
| T04 | 锁定三态行为的单元测试 | 新增 RecurrenceEngine 参数化测试：COUNT/UNTIL_DATE × 当天/未耗尽/耗尽 × 公历/农历，断言 remainingDays/ended | T03 或 T02 | P1 |
| T05 | 全端回归验证 | 应用内卡片/列表行/桌面卡片/详情页/提醒/即将到来六端口径一致；耗尽项显示「已结束」、未耗尽项显示「还有 N 天」 | T03/T04 | P1 |

> 注：T02 与 T03 互斥（按 T01 结论二选一）。当前代码**无需任何改动即可满足用户明确后的诉求**；T01 是整个方案的前提。

---

## 八、给工程师 / team-lead 的一句话总结

**代码现状在标准场景下已经正确实现了「未耗尽滚动、耗尽已结束」；上一版把它改成「耗尽显示空态」是错的、已撤销。现在缺的不是改代码，而是那条复现条目的配置数据——拿到后按本文判定表定位，大概率是「共 N 次含首次」或「截止日落在两次发生之间」的配置认知问题，而非引擎 bug。**
