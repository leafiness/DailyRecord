# 倒数日「通用重复规则 + 正倒数双锚点」系统设计（增量 v8）

> 架构师：高见远（Gao） · 语言：简体中文 · 阶段：只做设计与任务分解，不含实现代码
> 基线：现有 Kotlin + Jetpack Compose 工程，`AppDatabase version=7`，PRD 与用户拍板口径见本文 §0.2
> 配套物料：`docs/RECURRENCE-class-diagram.mermaid`、`docs/RECURRENCE-sequence-diagram.mermaid`（本文 §3/§4 的 Mermaid 源）
> 硬约束遵守：不改应用版本号 / build.gradle / version.json / UpdateManager 常量；不执行编译/构建/测试；不写实现代码。

---

## 0. 架构总览

### 0.1 一图读懂

```mermaid
graph TB
    subgraph UI["表现层 · Jetpack Compose"]
        FORM[CountdownFormScreen 规则编辑]
        LIST[CountdownListScreen 双锚点卡片]
        DETAIL[CountdownDetailScreen 双锚点详情]
        HOME[HomeScreen Hero + 即将到来]
    end
    subgraph VM["状态层 · AppViewModel"]
        STATE[StateFlow countdowns / today]
        SAVE[saveCountdown 扩展]
        ANCHOR[anchorFor 对外唯一计算入口]
        IO[导入导出 v8 字段]
    end
    subgraph DOMAIN["领域层 · 新增 util/RecurrenceEngine.kt"]
        RULE[RepeatRule 数据类 + 枚举]
        GEN[occurrenceAtStep / occurrences 序列生成]
        ANCHORFN[anchors 双锚点求值]
        SOLAR[公历 YEAR/MONTH/DAY 落点]
        LUNAR[农历 YEAR/MONTH/DAY 落点]
    end
    subgraph DATA["数据层 · Room v8"]
        ENT[Entities.kt +7 字段]
        DB[Database.kt MIGRATION_7_8]
        DAO[Dao.kt all/sortOrder]
    end
    subgraph UTIL["既有工具"]
        LU[LunarUtils 1900-2100]
        NOT[Notifier 提醒]
        CRY[Crypto 隐私加密]
    end
    FORM --> SAVE --> DAO
    SAVE --> ENT
    LIST --> ANCHOR
    DETAIL --> ANCHOR
    HOME --> ANCHOR
    ANCHOR --> ANCHORFN --> GEN
    GEN --> SOLAR
    GEN --> LUNAR
    LUNAR --> LU
    NOT --> ANCHOR
    STATE --> LIST
    STATE --> HOME
    DB --> DAO
    DB --> ENT
    IO --> ENT
```

### 0.2 需求基线与口径（来自 PM PRD + 用户拍板，直接遵守不再询问）

| 项 | 口径 |
|---|---|
| 重复单位 | `NONE`/`YEAR`/`MONTH`/`DAY`，年/月/天均可自定义 N（N≥1），"每年"=N=1 |
| 双锚点 | 正数=originDate→今天（遵循 includeStartDay）；倒数=今天→下一次重复日；今天=「就是今天」不跳下次 |
| 终止 | `FOREVER`/`COUNT`(N 含首次)/`UNTIL_DATE`；SKIP 跳过的一次不计入 COUNT |
| 落点 | `CLAMP`(默认，落当月/年最后一天)/`SKIP`(跳过该次) |
| 农历 | 同引擎：每N农历年 / 每N农历月 / 每N天（语义见 §1.3） |
| 迁移 | 公历旧记录 originDate=targetDate、repeat=NONE；农历旧记录 repeat=YEAR、N=1（保持年年重复） |
| P2 不做 | 相对日（每月最后周五）、工作日/节假日、复合规则 |
| P1 | 双锚点文案自定义、列表显示下次日期、终止归档（只读标记，不删数据） |
| 其他 | 五 Tab 不变；隐私模式覆盖所有新数字与新日期 |

---

## Part A · 系统设计

## 1. 实现方案与核心抽象

### 1.1 核心难点

1. **双锚点同时呈现**：一条记录要同时给出「已过去多久」和「距下次多久」，现有单字段 `targetDate` + `calcDays()` 只够表达一个方向，必须引入「首次发生日 originDate + 规则」的纯函数求值。
2. **公历/农历共用一套引擎**：两条历法的「步进」不同（公历按自然月/年，农历月长不定且有闰月），但「序列 → 落点 → 终止 → 双锚点」骨架一致，需要把历法差异下沉为引擎内的两个策略分支，对外只暴露一个 `anchorFor()`。
3. **不写库也能实时更新**：现有 `refreshLunarTargets()` 靠冷启动/回前台把过期农历 `targetDate` 滚到下一次（写库），跨零点不刷新且会产生中间态。本次改为**不存缓存、每次现算**（理由见 §1.4）。
4. **拖拽排序格高强耦合**：`CountdownRow` 行高 + Spacer 必须等于 `ReorderableColumn.itemHeight`，历史上 v2.3.12/13 因改错格高导致错位回退（见 §8）。双锚点卡片行高变化时必须同步改两处。
5. **旧数据无损 + 导兼容**：version 7 库里农历记录的 `targetDate` 已被滚动过，真实首次日未落库；迁移只能以现有 targetDate 作为可考锚点。

### 1.2 框架与选型（沿用现状，不新增依赖）

- **Room 2.x + Kotlin Flow/StateFlow**：数据层不动框架，仅加列与迁移。
- **java.time.LocalDate / ChronoUnit**：纯 JDK 日期运算，无新增三方库；与现有 `calcDays`、`LunarUtils` 一致。
- **Jetpack Compose + Material3**：复用 `GlassChip`/`GlassCard`/`FieldLabel`/`DateField`/`PrimaryButton` 等既有组件，不引入新 UI 库。
- **纯 Kotlin object 领域服务**：`RecurrenceEngine` 为无状态单例，易单测、易 R8（不碰反射/序列化注解）。
- **架构模式**：MVVM + 轻量领域层（Entity → Engine → ViewModel → Composable），与现有分层一致，不引入 Repository 抽象。

### 1.3 农历「每 N 月 / 每 N 天 / 每 N 年」语义（用户要求明确，务必按此实现）

公历与农历的**年/月**单位在各自历法内步进，**天**是绝对单位、两种历法同义。设首次发生日为 `origin`（公历），其农历样式为 `(L月, L日, L闰)`，取第 k 次（k=0 即首次）：

- **每 N 农历年（YEAR）**：目标农历年 `Y = lunarYear(origin) + N*k`；月/闰沿用首次样式：若目标年有同号闰月且首次为闰月则用闰月，否则回落同号平月；日 `L日` 若超过目标月天数 → CLAMP 取当月最后一天 / SKIP 跳过该次；再 `lunarToSolar(Y, L月, 日, 闰)`。与现有 `nextLunarSolar` 的闰月回落、三十回落规则一致。
- **每 N 农历月（MONTH）**：定义**农历月序 ordinal** = 从 1900 年正月起，把每个实际月（含闰月）各记 1 的连续序号。首次月序 `o0 = ordinal(origin 的农历月)`，第 k 次目标月序 `o = o0 + N*k`，用 `lunarMonthFromOrdinal(o)` 反解出 `(目标年, 目标月, 是否闰)`；日沿用 `L日`，超过目标月天数则 CLAMP/SKIP；再转公历。**闰月按真实月序计入**：若首次落在闰月，推进 N 月后自然落到后续实际月（可能落在同号平月，属正常推进，不是回落 bug）。
- **每 N 天（DAY）**：`origin.plusDays(N*k)`，按公历天绝对步进（"天"在两历法下都是同一个 24h 单位，农历不重新定义天）；农历模式**仅额外把每次发生日换算成农历文案展示**，不改变步长。理由：农历的"月"是月相周期概念，"日"是自然日，因此 DAY 统一按公历天最可解释、也保证日期序列单调。
- **边界**：`LunarUtils` 表仅覆盖 1900–2100；任何步进结果超出 2100 视为无下一次（终止归档/显示「—」），不得用 1900 兜底算出错误日期。
- 枚举常量字符串见 §8 共享知识。

**公历落点**：
- YEAR：`origin.plusYears(N*k)`；2/29 遇平年 → CLAMP=02-28 / SKIP。
- MONTH：以 origin 为基准一次性加 `N*k` 个月（**不要逐月累加**，否则 1/31 会漂移成 2/28→3/28），日取 origin 的日号，超目标月天数 → CLAMP=当月最后一天 / SKIP。
- DAY：`origin.plusDays(N*k)`，无落点问题。

### 1.4 「不存缓存、每次现算」决策（明确结论与理由）

**结论：不存发生日缓存，不改 `targetDate` 语义，每次由 `originDate + RepeatRule` 现算双锚点。`targetDate` 保留为"首次发生日（公历）"的历史载体与排序/兼容字段，不再被滚动写库。**

理由：
1. 双锚点要求「正数」与「倒数」并存，单个 `targetDate` 表达不了两个方向；存两个字段则要维护同步，反而更易脏。
2. 现有 `refreshLunarTargets()` 写库滚动只在冷启动/回前台触发，跨零点不刷新、且把「规则」和「当前快照」混在一个字段，是 bug 温床。纯函数求值天然无中间态。
3. 计算极轻：一条记录仅生成有限次序列（安全上限见 §3 occurrences 的 `maxSteps`），公历为 O(k) 简单运算，农历复用既有换算；百条级列表在 ViewModel 层随 `today`/`countdowns` 变化算一次即可。
4. 纯函数可单测、可解释：给定 `(rule, today, includeStartDay)` 输出恒定，QA 可静态核对边界（2/29、小月三十、闰月、COUNT+SKIP）。
5. 提醒（Notifier）同样调用引擎，消除「列表显示下次 A、提醒仍按 targetDate B」的分裂。

落地配套：ViewModel 新增 `today: StateFlow<LocalDate>`（初值 `LocalDate.now()`，回前台刷新 + 每分钟 tick），UI 收集它并传入 `anchorFor(rule, today)`，解决「App 常驻跨零点」的刷新问题——**刷新的是内存里的 today，不是写库**。旧 `refreshLunarTargets()` 从 init/onAppToForeground 移除（函数体可删或保留 @Deprecated 空实现，不再调用）。

### 1.5 重复引擎设计

**对外唯一入口**（所有 UI / 提醒 / 导出都走它，禁止各处自行算天数）：

```kotlin
// util/RecurrenceEngine.kt（新增，object 单例，无状态）
fun anchorFor(e: CountdownEntity, today: LocalDate = LocalDate.now()): Anchor
fun anchor(rule: RepeatRule, today: LocalDate, includeStartDay: Boolean): Anchor
fun occurrences(rule: RepeatRule, fromStep: Int = 0, maxSteps: Int = 2000): Sequence<Occurrence>
fun occurrenceAtStep(rule: RepeatRule, step: Int): LocalDate?   // step=0 首次；SKIP/非法返回 null
fun previewNextDates(rule: RepeatRule, count: Int, after: LocalDate): List<LocalDate>  // 表单预览
fun fromEntity(e: CountdownEntity): RepeatRule?   // 字段→规则，非法串回落 NONE/FOREVER/CLAMP
```

**数据结构**（字段/枚举定义见 §3 类图）：

- `RepeatRule(calendarType, originDate, lunarMonth, lunarDay, lunarLeap, unit, interval, endType, endCount, endDate, landing)`
- `Anchor(valid, originDate, nextDate, nextIndex, positiveDays, remainingDays, isToday, ended, emittedSoFar)`

**`anchors` 求值算法**（伪码， engineers 照此实现）：

```
rule = fromEntity(e)
today 由外部传入
posOrigin = rule.originDate
// ① 正数：origin→今天，遵循 includeStartDay
positiveDays = !today.isBefore(posOrigin)
    ? DAYS.between(posOrigin, today).toInt() + (includeStartDay ? 1 : 0)
    : null
// ② 序列：找第一个 date >= today 的有效发生
seq = occurrences(rule)                       // step0=origin(必发)
first = seq.firstOrNull { !it.date.isBefore(today) }
nextDate  = first?.date          // 含今天：今天正好是发生日时 first.date == today → isToday
isToday   = first != null && first.date == today
remaining = first?.date?.let { DAYS.between(today, it).toInt() }   // 0 若今天
// ③ 终止/归档
ended = first == null            // 序列已耗尽（COUNT 满 / 过 endDate / 超 2100）
emittedSoFar = occurrences(rule).takeWhile { !it.date.isAfter(today) }.count()
valid = originDate 合法解析
```

**`occurrences` 生成算法**（SKIP 不计数、终止严格）：

```
emit = 0; lastEmitted = null
for step in fromStep..maxSteps:
    date = occurrenceAtStep(rule, step) ?: continue     // SKIP/非法 → 跳过，emit 不增
    if (date <= lastEmitted) continue                    // 防御：CLAMP 极端下重复日期
    if (endType==UNTIL_DATE && date > endDate) break
    emit Occurrence(date, emit); emit++; lastEmitted = date
    if (endType==COUNT && emit >= endCount) break
    if (calendar==lunar && date.year > 2100) break       // 表边界
    if (date > today + 200y) break                       // 公历安全闸
```

**当天归 0 边界**：`first.date >= today` 取等，故今天恰为发生日时 `nextDate == today`、`remaining=0`、`isToday=true`，UI 显示「就是今天」，**不会**跳过到下一次。正数侧若 `positiveDays==0`（今天=origin 且不含起始日）也以 `isToday` 优先显示「就是今天」。

---

## 2. 文件清单（相对 android 工程根）

> 图例：🆕新建 ✏️修改 ○核验不改

| 文件 | 动作 | 职责 / 改动要点 |
|---|---|---|
| `app/src/main/java/com/dailyrecord/app/util/RecurrenceEngine.kt` | 🆕 | 全部核心抽象：4 枚举 + `RepeatRule`/`Occurrence`/`Anchor` 数据类 + `anchorFor/anchor/occurrences/occurrenceAtStep/previewNextDates/fromEntity`；公历与农历落点分支；SKIP/COUNT/UNTIL 终止；当天归 0。 |
| `app/src/main/java/com/dailyrecord/app/data/Entities.kt` | ✏️ | `CountdownEntity` 末尾追加 7 字段（见 §3.2），全部带默认值以保护既有调用点。 |
| `app/src/main/java/com/dailyrecord/app/data/Database.kt` | ✏️ | `@Database version=7→8`；新增 `MIGRATION_7_8`（7 条 ALTER + 2 条 UPDATE 回填，见 §3.3）；`addMigrations(...)` 注册。**不动应用版本常量**。 |
| `app/src/main/java/com/dailyrecord/app/data/Dao.kt` | ○ | `SELECT *` 自动带出新列，`all()`/`byId`/CRUD/`updateSortOrder` 均无需改；仅核验。 |
| `app/src/main/java/com/dailyrecord/app/util/LunarUtils.kt` | ✏️ | 新增公开 `data class LunarMonth` 与 `lunarMonthOrdinal(year,month,leap)`、`lunarMonthFromOrdinal(ordinal)`（供农历每N月）；复用既有 `lunarLeapMonth/lunarMonthDayCount/lunarToSolar/solarToLunar`；不改 `nextLunarSolar` 既有行为。 |
| `app/src/main/java/com/dailyrecord/app/AppViewModel.kt` | ✏️ | 新增 `today: StateFlow<LocalDate>`（回前台刷新 + 每分钟 tick）；`anchorFor` 代理到引擎；`saveCountdown` 扩 7 参并算 originDate（农历=首次农历日对应公历）；移除 `refreshLunarTargets()` 的 init/前台调用；`buildJson`/`buildExcel` 加 7 列；`parseJsonImport`/`parseImportTables` 按表头关键字兼容新旧列；`calcDays` 保留但仅遗留用途。隐私 `mask/maskNumber` 不变。 |
| `app/src/main/java/com/dailyrecord/app/util/Notifier.kt` | ✏️ | 提醒改用 `anchorFor` 取 `nextDate/remainingDays`；今天=「就是今天」；终止归档项不提醒；隐私不落通知（沿用仅标题+天数，标题可脱敏由调用方决定）。 |
| `app/src/main/java/com/dailyrecord/app/ui/screens/CountdownScreens.kt` | ✏️ | 表单加规则编辑区（单位/N/终止/落点/首次日/下次预览）；`CountdownRow` 改双锚点卡片（正数青绿 `t.Positive`、倒数蓝紫 `t.AccentStrong`、下次小字）；Hero 与详情改双锚点 + 规则/终止信息；`ReorderableColumn.itemHeight` 与行高同步调整（见 §8）。 |
| `app/src/main/java/com/dailyrecord/app/ui/screens/HomeScreen.kt` | ✏️ | `pickHeroCountdown` 改用 `anchorFor`（优先今天/最小剩余、跳过终止）；`upcoming` 用 `nextDate/remainingDays`；Hero 与即将到来项双锚点 + 下次日期 + 隐私遮蔽。 |
| `app/src/main/java/com/dailyrecord/app/ui/Components.kt` | ✏️ | 新增通用 `NumberStepper(value,onChange,range,label)`（N、COUNT 输入复用）；必要时加 `RepeatSummaryText`。 |
| `app/src/main/java/com/dailyrecord/app/ui/Design.kt` | ✏️ | 仅当现有 `t.Positive`（薄荷青 #3FB9A8）/ `t.AccentStrong`（靛蓝紫）不足以区分时补两个 token（如 `AnchorPositive`/`AnchorCountdown`）；优先复用现有 token。 |
| `app/src/main/java/com/dailyrecord/app/ui/AppNavigation.kt` | ○ | 五 Tab 与路由不变，仅核验 `countdown_new/edit/detail` 参数未受影响。 |

---

## 3. 数据结构与接口

### 3.1 类图（Mermaid classDiagram）

```mermaid
classDiagram
    class CountdownEntity {
        +String id
        +String title
        +String targetDate
        +String category
        +String tone
        +Boolean isPinned
        +Int sortOrder
        +Boolean includeStartDay
        +Int remindDays
        +String calendarType
        +Int lunarYear
        +Int lunarMonth
        +Int lunarDay
        +Boolean lunarLeap
        +String originDate
        +String repeatUnit
        +Int repeatInterval
        +String endType
        +Int endCount
        +String endDate
        +String landing
        +String note
        +Long createdAt
        +Long updatedAt
    }
    class RepeatUnit {
        <<enumeration>>
        NONE
        YEAR
        MONTH
        DAY
    }
    class EndType {
        <<enumeration>>
        FOREVER
        COUNT
        UNTIL_DATE
    }
    class Landing {
        <<enumeration>>
        CLAMP
        SKIP
    }
    class RepeatRule {
        +String calendarType
        +LocalDate originDate
        +Int lunarMonth
        +Int lunarDay
        +Boolean lunarLeap
        +RepeatUnit unit
        +Int interval
        +EndType endType
        +Int endCount
        +LocalDate endDate
        +Landing landing
    }
    class Occurrence {
        +LocalDate date
        +Int index
    }
    class Anchor {
        +Boolean valid
        +LocalDate originDate
        +LocalDate nextDate
        +Int nextIndex
        +Int positiveDays
        +Int remainingDays
        +Boolean isToday
        +Boolean ended
        +Int emittedSoFar
    }
    class RecurrenceEngine {
        <<object>>
        +anchorFor(e, today) Anchor
        +anchor(rule, today, includeStartDay) Anchor
        +occurrences(rule, fromStep, maxSteps) Sequence~Occurrence~
        +occurrenceAtStep(rule, step) LocalDate
        +previewNextDates(rule, count, after) List~LocalDate~
        +fromEntity(e) RepeatRule
        -resolveSolar(rule, step) LocalDate
        -resolveLunar(rule, step) LocalDate
    }
    class LunarUtils {
        <<object / top-level>>
        +lunarMonthOrdinal(year, month, leap) Int
        +lunarMonthFromOrdinal(ordinal) LunarMonth
        +lunarToSolar(y,m,d,leap) LocalDate
        +solarToLunar(date) LunarDate
        +lunarMonthDayCount(y,m,leap) Int
        +nextLunarSolar(m,d,leap,from) LocalDate
    }
    class AppViewModel {
        +StateFlow~List~CountdownEntity~~ countdowns
        +StateFlow~LocalDate~ today
        +anchorFor(e) Anchor
        +saveCountdown(...) Unit
        +buildJson() String
        +buildExcel() ByteArray
        +prepareImport(...)
        +mask(text) String
        +maskNumber(n) String
    }
    class CountdownDao {
        <<interface>>
        +all() Flow~List~CountdownEntity~~
        +byId(id) CountdownEntity
        +insert(item)
        +update(item)
        +updateSortOrder(id, order)
    }
    class AppDatabase {
        +Int version = 8
        +MIGRATION_7_8
        +countdownDao() CountdownDao
    }
    class Notifier {
        <<object>>
        +checkAndNotify(context, items)
    }
    class CountdownScreens {
        <<Composable>>
        +CountdownListScreen()
        +CountdownFormScreen()
        +CountdownDetailScreen()
        -CountdownRow() 双锚点
    }
    class HomeScreen {
        <<Composable>>
        +HomeScreen()
        -pickHeroCountdown()
    }

    RepeatRule --> RepeatUnit : unit
    RepeatRule --> EndType : endType
    RepeatRule --> Landing : landing
    RecurrenceEngine ..> RepeatRule : 输入
    RecurrenceEngine ..> Anchor : 输出
    RecurrenceEngine ..> Occurrence : 生成
    RecurrenceEngine ..> LunarUtils : 农历落点复用
    AppViewModel --> RecurrenceEngine : anchorFor 代理
    AppViewModel --> CountdownDao : 读写
    AppViewModel --> AppDatabase : get()
    Notifier --> AppViewModel : anchorFor
    CountdownScreens --> AppViewModel : 收集 today/countdowns
    HomeScreen --> AppViewModel : 收集 today/countdowns
    CountdownEntity <.. CountdownDao : CRUD
    AppDatabase --> CountdownDao : 提供
```

### 3.2 新增字段清单（追加在 `CountdownEntity` 末尾，全部带默认值）

| 字段 | 类型 | 默认值 | 语义 |
|---|---|---|---|
| `originDate` | String | `""` | 首次发生日 yyyy-MM-dd（公历）；空串按 `targetDate` 兜底 |
| `repeatUnit` | String | `"NONE"` | NONE/YEAR/MONTH/DAY |
| `repeatInterval` | Int | `1` | N，保存时 coerceAtLeast(1) |
| `endType` | String | `"FOREVER"` | FOREVER/COUNT/UNTIL_DATE |
| `endCount` | Int | `0` | COUNT 总次数（含首次），>0 有效；0=未设 |
| `endDate` | String | `""` | UNTIL_DATE 截止日 yyyy-MM-dd |
| `landing` | String | `"CLAMP"` | CLAMP/SKIP |

### 3.3 version=8 迁移 SQL（无数据丢失，具体语句）

```kotlin
private val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE countdowns ADD COLUMN originDate TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE countdowns ADD COLUMN repeatUnit TEXT NOT NULL DEFAULT 'NONE'")
        db.execSQL("ALTER TABLE countdowns ADD COLUMN repeatInterval INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE countdowns ADD COLUMN endType TEXT NOT NULL DEFAULT 'FOREVER'")
        db.execSQL("ALTER TABLE countdowns ADD COLUMN endCount INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE countdowns ADD COLUMN endDate TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE countdowns ADD COLUMN landing TEXT NOT NULL DEFAULT 'CLAMP'")
        // 回填首次发生日：以现有 targetDate 为可考最早锚点（农历旧值已被滚动，真实首次日历史未落库）
        db.execSQL("UPDATE countdowns SET originDate = targetDate")
        // 农历旧记录保持既有「年年重复」行为
        db.execSQL("UPDATE countdowns SET repeatUnit = 'YEAR', repeatInterval = 1 WHERE calendarType = 'lunar'")
    }
}
```

- `@Database(version = 8)`；`addMigrations(..., MIGRATION_7_8)` 追加在末尾。
- 无 DOWN 迁移（Room 不提供），7 条 ALTER 全部 `NOT NULL DEFAULT` 兼容旧行；两条 UPDATE 只补新列，不动任何原列 → 无损。
- `exportSchema=false` 保持现状，无需导出 schema 文件。
- **注意**：这里的 version=8 是**数据库 schema 版本**，不是应用版本；应用版本常量一律不动。

### 3.4 关键函数签名汇总

```kotlin
// RecurrenceEngine.kt
object RecurrenceEngine {
    fun fromEntity(e: CountdownEntity): RepeatRule
    fun anchorFor(e: CountdownEntity, today: LocalDate = LocalDate.now()): Anchor
    fun anchor(rule: RepeatRule, today: LocalDate, includeStartDay: Boolean): Anchor
    fun occurrences(rule: RepeatRule, fromStep: Int = 0, maxSteps: Int = 2000): Sequence<Occurrence>
    fun occurrenceAtStep(rule: RepeatRule, step: Int): LocalDate?
    fun previewNextDates(rule: RepeatRule, count: Int, after: LocalDate): List<LocalDate>
    private fun resolveSolar(rule: RepeatRule, step: Int): LocalDate?
    private fun resolveLunar(rule: RepeatRule, step: Int): LocalDate?
}

// LunarUtils.kt 新增（公开）
data class LunarMonth(val year: Int, val month: Int, val leap: Boolean)
fun lunarMonthOrdinal(year: Int, month: Int, leap: Boolean): Int?
fun lunarMonthFromOrdinal(ordinal: Int): LunarMonth?

// AppViewModel.kt
val today: StateFlow<LocalDate>
fun anchorFor(e: CountdownEntity): Anchor = RecurrenceEngine.anchorFor(e, today.value)
fun saveCountdown(
    id: String?, title: String, date: String, category: String, tone: String,
    includeStartDay: Boolean, remindDays: Int, note: String,
    calendarType: String = "solar", lunarYear: Int = 0, lunarMonth: Int = 0, lunarDay: Int = 0, lunarLeap: Boolean = false,
    originDate: String = "", repeatUnit: String = "NONE", repeatInterval: Int = 1,
    endType: String = "FOREVER", endCount: Int = 0, endDate: String = "", landing: String = "CLAMP",
)

// 顶层遗留（保留但新代码不再依赖）
fun calcDays(targetISO: String, includeStartDay: Boolean = false): DayInfo
```

---

## 4. 程序调用时序（Mermaid sequenceDiagram）

```mermaid
sequenceDiagram
    actor U as 用户
    participant F as CountdownFormScreen
    participant VM as AppViewModel
    participant E as RecurrenceEngine
    participant L as LunarUtils
    participant DB as CountdownDao/Room
    participant LS as CountdownListScreen
    participant N as Notifier

    Note over VM,E,DB: 冷启动 / DB 迁移 v7→v8
    VM->>DB: AppDatabase.get() 触发 MIGRATION_7_8 (7 ALTER + 2 UPDATE)
    VM->>VM: 启动 today 每分钟 tick（内存刷新，不写库）

    Note over U,F,DB: 新建/编辑（含农历 + 每N月 + COUNT + SKIP）
    U->>F: 选农历日期/单位=N/终止=COUNT/落点=SKIP
    F->>E: previewNextDates(rule, 3, today) 预览下次
    E->>L: 农历月序/换算
    L-->>E: 公历候选日
    E-->>F: 下次 3 次公历日
    F->>VM: saveCountdown(... originDate, repeatUnit, repeatInterval, endType, endCount, endDate, landing)
    VM->>E: 公历/农历首次日 → originDate
    VM->>DB: insert/update(CountdownEntity 含 7 新字段)
    DB-->>VM: Flow 发射新列表

    Note over LS,E: 列表渲染双锚点
    LS->>VM: collect countdowns / today
    loop 每条记录
        LS->>VM: anchorFor(item)
        VM->>E: anchor(rule, today, includeStartDay)
        E->>L: 农历分支（如需）
        E-->>LS: Anchor(nextDate,positiveDays,remainingDays,isToday,ended)
        LS->>LS: 正数青绿 / 倒数蓝紫 / 下次小字（全走 mask）
    end

    Note over U,LS,DB: 拖动排序（格高同步）
    U->>LS: 拖动
    LS->>VM: reorderCountdowns(orderedIds)
    VM->>DB: withTransaction 仅写 sortOrder

    Note over VM,N: 提醒（冷启动）
    VM->>N: checkAndNotify(items)
    loop 每条 remindDays>0 且未终止
        N->>E: anchorFor(item, today)
        E-->>N: remainingDays / isToday
        N->>N: days∈[0,remindDays] 则通知（今天=「就是今天」）
    end

    Note over U,VM,DB: 导入导出兼容
    U->>VM: buildJson/buildExcel（导出 v8 七新字段）
    U->>VM: prepareImport(旧或新格式)
    VM->>VM: 按表头关键字解析，缺列回落 NONE/CLAMP/originDate=date
    VM->>DB: commitImport 追加写库
```

---

## 5. 尚不明确 / 假设

1. **农历旧记录真实首次日**：v7 库只存了被滚动后的 targetDate，无法还原最初农历年。按迁移口径以现有 targetDate 为 origin；表现为「正数」从当前锚点算起，这是可考范围内最无损的选择（已在 §0.2/§3.3 固化，不再询问）。
2. **P1 文案自定义**：本次做成「来自 rule 的中文摘要文案」+ 双锚点固定模板，不引入完整用户自定义模板编辑器（超出 PRD 增量范围）；「终止归档」做成只读标记（ended=true 显示「已结束」并可筛选），不自动删除/隐藏数据。
3. **提醒隐私**：沿用现状（通知含标题+天数），不因本次改造扩大脱敏范围；如需脱敏由调用方传入已 mask 标题。
4. **列表双锚点行高**：设计采用 92dp 行 + 12dp Spacer → `itemHeight=104.dp`；如工程师选择压缩布局，必须保证「行高+Spacer == itemHeight」，否则重现 v2.3.12 错位（见 §8）。
5. 工作日/节假日、相对日、复合规则明确不做（P2），引擎不为其预留字段，避免过度设计。

---

## Part B · 任务分解

## 6. 需要的依赖包

**无新增三方依赖**。全部基于现有栈：

```
- androidx.room:room-runtime / room-ktx（现有）: Entity/Flow/Migration
- org.jetbrains.kotlinx:kotlinx-coroutines-android（现有）: StateFlow / withContext
- java.time.LocalDate / ChronoUnit（JDK，minSdk 通过 desugaring 现有配置）: 日期运算
- androidx.compose.material3 / foundation（现有）: UI 规则编辑与卡片
```

> 不引入日期库（如 ThreeTenABP）、不引入序列化库（JSON 仍用 `org.json`，导出仍手写 StringBuilder），避免触碰 build.gradle 与 R8 规则。

## 7. 任务列表（按依赖顺序，可直接批量实现）

| ID | 任务名 | 源文件或新建 | 依赖 | 优先级 |
|---|---|---|---|---|
| **T01** | 数据层与重复引擎内核 | `util/RecurrenceEngine.kt`(新)、`data/Entities.kt`、`data/Database.kt`、`util/LunarUtils.kt` | 无 | **P0** |
| **T02** | ViewModel 接入 + 提醒 + 导入导出 | `AppViewModel.kt`、`util/Notifier.kt`、`ui/Components.kt`(NumberStepper) | T01 | **P0** |
| **T03** | 表单 + 列表/详情/Hero 双锚点 UI + 首页 | `ui/screens/CountdownScreens.kt`、`ui/screens/HomeScreen.kt`、`ui/Design.kt` | T01,T02 | **P0** |
| **T04** | 迁移与兼容静态自检 + 全链路联调清单 | `data/Database.kt`(核验)、`AppViewModel.kt`(导入导出边界)、`util/RecurrenceEngine.kt`(边界用例核对) | T01,T02,T03 | **P1** |

> 硬性限制：仅 4 个任务（≤5）；T01 作为基础设施（引擎内核 + 数据模型 + 迁移）统一放一个任务；每任务 ≥3 文件；依赖链短（T02 仅依赖 T01，T03 依赖 T01/T02，T04 收尾核验）。

### T01 · 数据层与重复引擎内核（P0）
交付：
- `RecurrenceEngine.kt`：4 枚举 + 4 数据类 + 全部函数（§3.4）；公历/农历落点、CLAMP/SKIP、COUNT/UNTIL、当天归 0、安全闸。
- `Entities.kt`：追加 7 字段（§3.2），默认值齐全。
- `Database.kt`：version=8 + `MIGRATION_7_8`（§3.3 原样 SQL）+ 注册迁移；不动应用版本常量。
- `LunarUtils.kt`：新增 `LunarMonth` 与月序/反解两函数（§1.3），校验 1900–2100 边界。
验收点：2/29 平年 CLAMP/SKIP、1/31 每月 CLAMP 不漂移、农历闰月回落、农历闰月年无闰、COUNT N 含首次、SKIP 不计数、UNTIL_DATE 截断、今天归 0。

### T02 · ViewModel 接入 + 提醒 + 导入导出（P0）
交付：
- `AppViewModel.kt`：`today` StateFlow（回前台+每分钟 tick）、`anchorFor` 代理、`saveCountdown` 扩 7 参并计算 originDate（农历取首次农历日对应公历）、移除 `refreshLunarTargets()` 调用；`buildJson`/`buildExcel` 增 7 字段列头；`parseJsonImport`/`parseImportTables` 兼容新旧列。
- `Notifier.kt`：改走 `anchorFor`，「就是今天」文案、终止项不提醒。
- `Components.kt`：新增 `NumberStepper` 复用组件。
验收点：新建/编辑后列表双锚点正确；提醒随重复后日期；旧格式备份导入不丢字段、默认回落 NONE/CLAMP；隐私遮蔽所有新数字/日期。

### T03 · 表单 + 双锚点 UI + 首页（P0）
交付：
- `CountdownScreens.kt`：表单加「重复规则」区（单位/N/终止/落点/首次日期/下次预览）；`CountdownRow` 双锚点（正数 `t.Positive`、倒数 `t.AccentStrong`、下次小字）；Hero 与详情双锚点 + 规则/终止信息格；同步 `ReorderableColumn.itemHeight`。
- `HomeScreen.kt`：`pickHeroCountdown`/`upcoming` 改 `anchorFor`；Hero 与即将到来双锚点 + 下次日期 + mask。
- `Design.kt`：必要时补两个锚点色 token（优先复用 `t.Positive`/`t.AccentStrong`）。
验收点：今天显示「就是今天」不跳次；列表下次日期可见；隐私模式全遮蔽；拖动排序不错位；五 Tab 导航不变。

### T04 · 迁移与兼容静态自检（P1）
交付：逐项核对清单（不写实现）：迁移 SQL 无损性、导入导出新旧列头一致（`buildExcel` 表头与 `parseJsonImport.countdownHeader` 现存在「距今天数」错位，须按关键字匹配消除）、1900–2100 边界、R8 无反射依赖、隐私全量遮蔽、空态（ended/无下次→「—」/「已结束」）。
验收点：QA 可照清单逐条静态核对，无需构建。

---

## 8. 共享知识（跨文件约定，工程师必须遵守）

1. **枚举落库字符串**：`repeatUnit ∈ {NONE,YEAR,MONTH,DAY}`；`endType ∈ {FOREVER,COUNT,UNTIL_DATE}`；`landing ∈ {CLAMP,SKIP}`；`calendarType ∈ {solar,lunar}`（既有）。只用字面量，不用 `enum.valueOf` 直接吃外部字符串（必须 try/catch 回落默认）。
2. **字段命名**：DB 列与 Kotlin 字段同名（camelCase）；导出 JSON key 与字段同名；Excel 新列头固定为「首次日期,重复单位,间隔N,终止方式,终止次数,终止日期,落点策略」。
3. **唯一计算入口**：所有双锚点/下次日/提醒一律走 `RecurrenceEngine.anchorFor`/`anchor`；**禁止**再直接对重复项用 `calcDays(targetDate)`。`calcDays` 仅遗留兼容，不得用于新逻辑。
4. **隐私遮蔽**：正数天数、倒数天数、下次日期「下次：yyyy-MM-dd」、已发生次数「第X/Y次」、首次日期全部走 `vm.maskNumber` / `vm.mask`；空值显示「—」，不能泄露 0 之外的真实数字。
5. **空态**：无效日期/解析失败→`Anchor.valid=false`，UI 天数「—」；`ended=true`（序列耗尽）→倒数侧「已结束」、下次日期行隐藏或「无」；无重复且过去项按既有正数日逻辑。
6. **COUNT 语义**：N 含首次（`emit>=endCount` 停），SKIP 不计入 `emit`；保存时 `endCount.coerceAtLeast(1)`。
7. **拖拽格高**：`CountdownRow.height + Spacer ≡ ReorderableColumn.itemHeight`。历史教训：v2.3.12 误设 98dp、v2.3.13 回退 86dp（74+12）。本次若行高改 92dp，则 Spacer 仍 12dp、itemHeight=104dp，两处必须同改。
8. **导入导出列头错位（既有 quirk）**：`buildExcel` 倒数日表头 10 列，`parseJsonImport.countdownHeader` 却含「距今天数」共 11 列；`parseImportTables` 靠 `idx(关键字)` 匹配故未出错。新增 7 列须**同时追加到两处表头**，且解析新列一律用 `idx(ch, default, "关键字")` 而非硬编码索引，旧文件缺列回落 `NONE/FOREVER/CLAMP/interval=1/originDate=date`。
9. **不写库刷新**：跨零点只刷 `today` 内存值，禁止恢复 `refreshLunarTargets()` 式写库滚动；`targetDate` 不再被自动改写。
10. **版本常量**：本改造只 bump Room `version=8`；`LOCAL_VERSION`/`version.json`/`build.gradle`/`UpdateManager` 一律不动。

---

## 9. 任务依赖图（Mermaid）

```mermaid
graph LR
    T01["T01 数据层+重复引擎内核<br/>Entities/Database/LunarUtils/RecurrenceEngine"]
    T02["T02 VM接入+提醒+导入导出<br/>AppViewModel/Notifier/Components"]
    T03["T03 表单+双锚点UI+首页<br/>CountdownScreens/HomeScreen/Design"]
    T04["T04 迁移与兼容静态自检"]
    T01 --> T02
    T01 --> T03
    T02 --> T03
    T02 --> T04
    T03 --> T04
```

---

## 10. 风险与待明确（实现中可能的坑）

| # | 风险 | 缓解 |
|---|---|---|
| R1 | R8（当前开启）下枚举/字符串混淆 | 全部用字符串字面量 + 枚举对象，不反射、不注解序列化；`fromEntity` 对非法串 try/catch 回落。 |
| R2 | 农历边界 1900–2100，`plusMonths/Years` 越界 | 月序/年步进结果超过 2100 视为无下一次（ended）；`lunarMonthFromOrdinal` 越界返回 null；绝不兜底到 1900。 |
| R3 | `plusMonths` 逐月累加导致 1/31 漂移 | 每次用 `origin.plusMonths(N*k)` 从基准一次性加，不链式累加。 |
| R4 | SKIP 与 COUNT 交互误计数 | `occurrences` 中 SKIP 不增 `emit`；单测 2/29+COUNT=3+SKIP 场景。 |
| R5 | 当天归 0 被误跳下次 | `first.date >= today` 取等；`isToday` 优先于 `remaining==0` 文案；禁止调用方再 +1。 |
| R6 | 拖拽格高错位（历史两次回退） | 行高+Spacer == itemHeight 同改（§8.7）；QA 静态核对。 |
| R7 | 导入旧格式缺新列 | 关键字匹配 + 默认值回落（§8.8）；`originDate` 空按 `date` 兜底。 |
| R8 | 数据库迁移不可逆 | 7 ALTER 全带 NOT NULL DEFAULT + 2 UPDATE 只补新列；迁移前旧库副本核对 0 行丢失。 |
| R9 | 隐私遗漏新数字/日期 | §8.4 清单逐项覆盖；「下次：日期」与「第X/Y次」最易漏。 |
| R10 | 跨零点不刷新 | `today` StateFlow 每分钟 tick + 回前台刷新，只刷内存不写库（§1.4）。 |
| R11 | 农历 leap 月 ordinal 反解复杂易错 | 独立函数 + 边界表驱动；以既有 `lunarMonthDayCount`/`lunarLeapMonth` 为唯一月长/闰月来源，不重复实现 lunarInfo。 |

> 待明确（不阻塞实现，按 §5 假设推进）：P1 文案自定义的深度、归档是否提供筛选入口。二项均为增强项，默认按「规则摘要文案 + ended 只读标记」落地。
