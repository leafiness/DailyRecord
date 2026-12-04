# 「日常记录」Android 工程 PRD 需求覆盖度审计

> 只读审计，未修改任何代码。所有结论均以**当前源码实际行为**为依据，不采信 PRD 中的"已实现"声明。

## 1. 审计元信息

| 项 | 内容 |
| --- | --- |
| 审计日期 | 2026-11-20 |
| 被测工程 | `groups/daily-record/android/`（纯原生 Kotlin + Jetpack Compose，无 WebView） |
| 工程版本 | `versionName 2.2.0` / `versionCode 16`（`app/build.gradle.kts:16-17`） |
| 源码规模 | `app/src/main/java` 下 20 个 `.kt` 文件，约 2,800 行；另有 1 个 `AndroidManifest.xml` |
| 技术栈实况 | Room(SQLite, version=6, 4 张表) + DataStore + AES-GCM(自派生密钥) + DownloadManager 在线升级 |
| 审计依据文档 | `PRD.md`、`PRD-v2-增量.md`、`PRD-v3-决策固化.md`、`PRD-v4-开发规格.md`、`PRD-v5-界面与统计增量.md`、`ARCHITECTURE.md` |
| 需求总数 | **48 项**（CD 6 / GEN 6 / LD 11 / PS 11 / ST 9 / UP 4 / BUG 1），与任务描述"约 51 项"的量级一致 |
| 状态定义 | ✅已实现 / ⚠️部分实现 / ❌未实现 / ⏸️有意不做（预留或后续迭代）/ 🔄被后续变更覆盖 |

**源码路径缩写**：下表中文件名均指 `app/src/main/java/com/dailyrecord/app/` 下同名文件；`screens/` 表示 `ui/screens/`，`util/`、`data/`、`ui/` 同理。`Manifest` 指 `app/src/main/AndroidManifest.xml`。

---

## 2. 覆盖度汇总

| 状态 | 数量 | 占比 | 含义 |
| --- | --- | --- | --- |
| ✅ 已实现 | **16** | 33.3% | 功能完整，有明确源码证据 |
| ⚠️ 部分实现 | **16** | 33.3% | 有雏形但缺关键子项 |
| ❌ 未实现 | **11** | 22.9% | PRD 有要求但代码无对应 |
| ⏸️ 有意不做 | **4** | 8.3% | PRD 明确标注预留/后续迭代 |
| 🔄 被后续变更覆盖 | **1** | 2.1% | 以用户最新意图为准 |
| **合计** | **48** | 100% | |

**按模块分布**

| 模块 | 总数 | ✅ | ⚠️ | ❌ | ⏸️ | 🔄 |
| --- | --- | --- | --- | --- | --- | --- |
| CD 倒数日 | 6 | 4 | 1 | 0 | 0 | 1 |
| GEN 通用 | 6 | 4 | 1 | 0 | 1 | 0 |
| LD 日记 | 11 | 6 | 2 | 3 | 0 | 0 |
| PS 隐私安全 | 11 | 1 | 4 | 5 | 1 | 0 |
| ST 统计 | 9 | 1 | 3 | 3 | 2 | 0 |
| UP 在线升级 | 4 | 0 | 4 | 0 | 0 | 0 |
| BUG 缺陷 | 1 | 0 | 1 | 0 | 0 | 0 |

**高风险聚集区**：PS 隐私安全（5 项未实现）、ST 统计（3 项未实现）、LD 亲密方式扩展（3 项未实现）。在线升级（UP）整体有完整骨架，但节流、强制更新、未保存编辑保护、首页 banner、离线文案等细节缺失。

---

## 3. 逐项核对表

### 3.1 倒数日 CD-01~06

| 编号 | 需求摘要 | 来源 | 状态 | 实现证据（文件:行号） | 备注 |
| --- | --- | --- | --- | --- | --- |
| CD-01 | 倒数日列表卡片：标题/目标日期/剩余累计天数 | PRD | ✅ | `screens/CountdownScreens.kt:38-128`（Hero + 卡片行）、`:131-163` | 首页 Hero 大数字 + 列表卡片，含置顶突出与分类标签栏 |
| CD-02 | 新建/编辑倒数日（标题/日期/分类/重复） | PRD | ✅ | `screens/CountdownScreens.kt:165-242`；`AppViewModel.kt:103-120` | 日期、分类、主题色、置顶、含起始日、提醒、备注均可编辑；"重复"未单列（v4 未强调） |
| CD-03 | 倒/正数自动判断 + 宽松日期解析 + 目标日期点选 | PRD + 重点核查 | ✅ | `AppViewModel.kt:278-285`（`calcDays`）；`util/Utils.kt:24-34`（`parseDateLoose`）；`ui/Components.kt:172-208`（`DateField`）→`DatePickerDialog`；`CountdownScreens.kt:194` | 正则 `(\d{4})\D+(\d{1,2})\D+(\d{1,2})` 可解析 `2026-6-10`，`LocalDate.of(2026,6,10)` 正确；`d>0` 倒数、`d<0` 正数、`d==0` 今天；`includeStartDay` 对正数日 +1。按 PRD 记录日 2026-11-19 计算恰为 **162 天**，逻辑正确。日期为纯点选 Material DatePicker，无键盘输入 |
| CD-04 | 置顶 + 分类筛选（生活/工作/节日/自定义） | PRD | ✅ | `AppViewModel.kt:107-133`（最多置顶 3 个）、`:136-138`（拖动排序）；`CountdownScreens.kt:42-50,105-118`；`data/Database.kt:36-49`（内置 4 分类） | 分类支持自定义新增/删除（`AppViewModel.kt:169-174`） |
| CD-05 | 自定义主题色/背景图/卡片样式 | PRD | 🔄 | `screens/CountdownScreens.kt:205-212,239-287`（`ToneDialog` + `ColorGrid`）；`ui/Design.kt:63-68` | 主题色（12 预设 + HEX 自定义）已实现；**背景图按 v4 §3.1 决策简化为"玻璃色调"，明确不做自定义背景图**（v4 标记 🔶 等效简化），以最新意图为准 |
| CD-06 | 到期/临近（提前 7 天）提醒 | PRD | ⚠️ | `AppViewModel.kt:86-89`（冷启动延迟 500ms 检查）；`util/Notifier.kt:29-52`；`CountdownScreens.kt:219`（仅"提前 7 天"开关）；`Manifest:6` | 仅**冷启动时**检查一次且 `remindDays` 只能取 0 或 7；无系统定时/精确触发提醒。`Notifier.kt:34,41` 用严格 `LocalDate.parse`，非补零日期（如 2026-6-10）不触发——与 CD-03 的宽松解析不一致。PRD 优先级 P2，v4 标 ⏸️ 后续 |

### 3.2 通用 GEN-01~06

| 编号 | 需求摘要 | 来源 | 状态 | 实现证据（文件:行号） | 备注 |
| --- | --- | --- | --- | --- | --- |
| GEN-01 | 底部 4 Tab 导航 | PRD | ✅ | `ui/AppNavigation.kt:35-41`（倒数日/日记/统计/我的）、`:90-98`（悬浮玻璃底栏）、`:121-148` | 通过 `NavHost` + 悬浮 `FloatingTabBar` 实现 |
| GEN-02 | 全中文界面 | PRD | ✅ | 全部 screens 文案；`res/values/strings.xml:3` | 未见英文 UI 文案残留 |
| GEN-03 | 空状态引导 | PRD | ✅ | `ui/Components.kt:298-308`（`EmptyState`）；`CountdownScreens.kt:113`；`DiaryScreens.kt:94`；`StatsScreen.kt:161,177` | 倒数日、日记、统计分布图均有空状态 |
| GEN-04 | 单人使用 + 多人协作扩展点预留 | v3 | ⏸️ | 无 | PRD 明确"架构预留，v1 仅字段默认值、不出现界面"。源码亦未落 `owner_id`/`participant_ids`/`space_id`/`visibility` 预留字段，与"仅字段"的最低要求有差距，但属有意不做范围，不构成功能遗漏 |
| GEN-05 | 应用名统一「日常记录」 | v4 | ✅ | `res/values/strings.xml:3`；`screens/SettingsScreens.kt:80`；`AppViewModel.kt:190`；`util/UpdateManager.kt:94` | 用户可见处无 `love_diary_app` /「爱爱」残留 |
| GEN-06 | 界面风格：三档主题 + 材质 + 主题色；顶部设置按钮移除；隐私眼睛即时生效；顶部高度一致 | v5 + 重点核查 | ⚠️ | `ui/Theme.kt:78-108`（`follow_system/light/dark` + `isSystemInDarkTheme` + 深/浅色 Scheme + `animateColorAsState` 200ms）；`screens/SettingsScreens.kt:52-57,88-105`；`ui/Components.kt:87-107`（ScreenTopBar 统一 `heightIn(min=46.dp)`，无设置齿轮） | ✅三档主题、主题色（HEX + 预设）、顶部设置按钮已移除、顶部栏高度一致。**缺两项**：①`uiMaterial`（liquid/frosted）仅存取于 DataStore（`data/Settings.kt:21,45,55`）与设置页显示，**无任何渲染代码读取**，切换不产生视觉变化（死设置）；②**无顶栏/首页眼睛快捷按钮**，`togglePrivacy()` 仅在设置页开关调用（`SettingsScreens.kt:65`），隐私模式无法"一键即时切换" |

### 3.3 日记 LD-01~11

| 编号 | 需求摘要 | 来源 | 状态 | 实现证据（文件:行号） | 备注 |
| --- | --- | --- | --- | --- | --- |
| LD-01 | 快速记录（日期/时长/心情/备注，emoji 心情脸） | PRD + v4 | ✅ | `screens/DiaryScreens.kt:27-31`（8 项 emoji 心情）、`:142-221`（表单）、`AppViewModel.kt:143-153` | 心情按 v4 §1.5 恢复 emoji（实际 8 项，v4 规定 5 项，属体验扩展）；日期/时间点选、时长步进、标签多选、备注齐备 |
| LD-02 | 时间轴 / 日历视图切换 | PRD | ✅ | `screens/DiaryScreens.kt:41,57-60,62-96` | 双视图 GlassChip 切换；日历有记录圆点标记 |
| LD-03 | 记录编辑与删除 | PRD | ✅ | `screens/DiaryScreens.kt:258-261`；`AppViewModel.kt:151-157` | 详情页进入编辑，删除有确认入口（销毁式） |
| LD-04 | 自定义标签管理（基础） | PRD | ✅ | `screens/DiaryScreens.kt:194-211`（表单内新建标签）、`AppViewModel.kt:159-166`；`screens/SettingsScreens.kt:183-208`（标签管理页增删） | 基础新增/删除/多选可用；"重命名/选色"属 LD-08 升级项，见下 |
| LD-05 | 记录详情页 | PRD | ✅ | `screens/DiaryScreens.kt:223-264` | 信息网格展示时长/心情/方式/标签/备注 |
| LD-06 | 亲密方式单选 chips | v2 | ⚠️ | `screens/DiaryScreens.kt:33-36`（`METHODS` 6 项）、`:189-192`（单选 chips）、`:242-246`（详情展示） | 单选控件与详情展示已实现；但选项集为 `体内/体外/避孕套/未射/自爱/避孕药`——**第 6 项是"避孕药"而非 PRD 要求的"其他"**，且无自定义输入。与 v5 LD-10 的最新要求不符（见 LD-10） |
| LD-07 | 伴侣/对象字段 + 对象管理页 | v3 | ❌ | **无任何实现**：`data/Entities.kt` 无对象实体；`data/Dao.kt` 无 objectDao；`ui/AppNavigation.kt:63-87` 无对象管理路由；`screens/DiaryScreens.kt:142-221` 表单无对象字段；详情页无对象展示 | P0 需求完全缺失。需新增对象实体/DAO/管理页、记录外键与昵称快照、详情与遮罩联动 |
| LD-08 | 标签管理增强（增删改/选色/多选） | v3 | ⚠️ | `screens/SettingsScreens.kt:183-208`（仅新增 + 删除）；`AppViewModel.kt:160-166`（`addTag`/`deleteTag`，无 update）；`screens/DiaryScreens.kt:195-202`（多选✅） | **缺重命名、缺选色**：`addTag` 颜色恒为 `#4F6BED`（`DiaryScreens.kt:208`、`SettingsScreens.kt:204`）；`TagEntity` 有 color 字段但无修改入口；无 30 个上限约束 |
| LD-09 | 记录时间点（开始时刻）字段 | v3 | ✅ | `data/Entities.kt:28`（`time: HH:mm`）；`ui/Components.kt:212-234`（`TimeField` → Material TimePicker）；`DiaryScreens.kt:149,167-176`（默认当前时刻）；`data/Database.kt:30-34`（v2→v3 迁移加列） | 字段、点选、默认值、详情展示齐备；作为 ST-05 数据源的聚合逻辑未实现（见 ST-05） |
| LD-10 | 亲密方式扩为 6 项（+未射/自爱），"其他"可自定义并保存 | v5 | ❌ | 部分证据：`screens/DiaryScreens.kt:35` 已含"未射/自爱"；但无 `intimacyMethodCustom` 字段（`data/Entities.kt:25-37`）、无自定义输入框（`:189-192`）、无 Room 迁移（`data/Database.kt:25-73` 仅到 v6，无该列）、无 12 汉字截断、无空值回退"其他"、导出无该字段（`AppViewModel.kt:199`） | **P0 需求核心（"其他"+自定义+迁移+导出）完全缺失**；且第 6 项错误地用"避孕药"占位。注意实际 DB 已是 v6，PRD v5 设想的 `v1→v2` 迁移路径与现状不符，需按 v6→v7 实施 |
| LD-11 | 日记页按亲密方式显示不同图标 | v5 | ❌ | 反向证据：`screens/DiaryScreens.kt:113-140`（`RecordRow`/`TimelineRow` 均显示 `moodEmoji(r.mood)` 心情表情）；`:82`（日历圆点恒为单一 `t.Accent`）；`METHODS` 图标（`:33-36`）仅用于表单与详情（`:244`） | 日记页（日历/时间轴）**未按方式区分图标**：时间轴仍显示心情 emoji，日历为单色圆点。PRD 要求的 6 种 Material 语义图标/频次最高主方式判定均未实现 |

### 3.4 隐私安全 PS-01~11

| 编号 | 需求摘要 | 来源 | 状态 | 实现证据（文件:行号） | 备注 |
| --- | --- | --- | --- | --- | --- |
| PS-01 | 应用锁（密码兜底） | PRD + v3 | ⚠️ | `data/Settings.kt:25,36,49`（`lockPin` **明文**存 DataStore）；`screens/LockScreens.kt:21-65`（4 位 PIN 键盘）、`:67-82`（设置密码）；`AppViewModel.kt:82-84,94-95` | 基础锁屏可用；但 PIN 明文存储（源码注释自认"轻量私密 App"），无哈希/加盐，无失败次数与锁定机制 |
| PS-02 | 数据默认本地存储、不上传 | PRD | ✅ | `data/Database.kt:75-81`（Room 本地库）；`data/Settings.kt:17`（DataStore）；`AppViewModel.kt` 无业务数据网络请求 | 网络仅用于 `version.json` 与 APK 下载（`util/UpdateManager.kt:25-26`），不上传业务数据；`Manifest:12` `allowBackup=false` |
| PS-03 | 数据导出/备份（JSON/CSV，含新字段） | PRD + v2/v3/v5 | ⚠️ | `AppViewModel.kt:184-209`（`exportJson`，仅 JSON）；`screens/SettingsScreens.kt:163-181`（仅"导出为 JSON 备份"按钮） | **CSV 格式完全没有**；JSON 含 `method/time/tags`，但缺 `intimacyMethodCustom`、对象字段；导出头版本写死 `"1.6.0"`（`:190`）与实际 2.2.0 不符。v4/v5 要求的"含新字段的 JSON+CSV"未达成 |
| PS-04 | 隐私模式一键遮罩（含退出验证可选、状态持久） | PRD + v3 | ⚠️ | `AppViewModel.kt:97-100`（`togglePrivacy`/`mask`/`maskNumber`）；`data/Settings.kt:23,34,47`；`screens/SettingsScreens.kt:65`（唯一开关） | 状态持久化✅、遮罩即时生效（StateFlow 重组）✅；但①**无顶栏眼睛快捷入口**（见 GEN-06）；②遮罩覆盖不全：`DiaryScreens.kt:120,136` 时长未遮罩，`:116,234` 心情 emoji 未遮罩，`:241` 详情"亲密时长/心情"信息格未遮罩，统计图表图例文字（`StatsScreen.kt:167,183`）未遮罩；③无"退出需验证"选项 |
| PS-05 | 生物识别优先解锁（指纹/面容） | v3 | ❌ | 仅文案提及：`screens/LockScreens.kt:40`"验证指纹或输入密码"、`screens/SettingsScreens.kt:62`副标题"指纹 / 密码解锁"；`Manifest:8-9` 声明 `USE_BIOMETRIC`/`USE_FINGERPRINT` | **无任何 BiometricPrompt / 生物识别代码**（全量 grep 无命中）；权限声明属空声明。P0 核心缺失 |
| PS-06 | 忘记密码找回（恢复码为主 + 安全问题为辅） | v3 | ❌ | `screens/LockScreens.kt:84-96`（`ForgotPasswordScreen` 仅提示"清除应用数据重置，会删除本地记录"） | 无恢复码生成/展示/校验、无安全问题、无 60s 临时锁定、无重置密码不换密钥逻辑。P0 核心缺失 |
| PS-07 | 无生物识别设备降级密码 | v3 | ❌ | 无 | 因 PS-05 根本未实现，`isUserVerifying...Available` 能力检测与降级路径均不存在 |
| PS-08 | 本地优先 + 可选云备份（默认关） | v3 | ❌ | 无 | 设置页无云备份开关、无隐私声明、无"立即同步"入口；v4 允许 mock 占位，但代码连占位都没有 |
| PS-09 | 多设备同步（规则 + 架构预留） | v3 | ⏸️ | 无 | PRD 明确"架构预留 + 后续迭代，v1 不出现同步中界面态"，属有意不做；同步字段亦未落库 |
| PS-10 | 切后台自动加锁 | v3 + 重点核查 | ⚠️ | `AppViewModel.kt:82-84`（**仅冷启动**按 `autoLockEnabled && lockPin.isNotEmpty()` 置锁）；`AppViewModel.kt:94-95,217-220` | **核心"后台→前台必现锁屏"未实现**：无 Lifecycle Observer、`onPause`/`onStop`/`onResume` 监听（全量 grep 无命中）、无宽限时间（0/30s/1min/5min）配置、无未保存编辑/同步中例外、无关屏/锁屏监听 |
| PS-11 | 隐私设置项后移至底部并视觉弱化 | v5 | ❌ | 反向证据：`screens/SettingsScreens.kt:59-67`——"隐私与安全"仍为**第 2 组**（个人卡片→外观→隐私与安全→数据管理→关于），首屏可见 | 分组顺序完全不符 v5 §2.2（应为 偏好设置→数据管理→关于→隐私与安全最底）；无 `subtle` 参数、无 12.sp 次要色小字、无 `tone="neutral"`、无开关中性色（`:143-161` 用强调色 `t.Accent`） |

### 3.5 统计 ST-01~09

| 编号 | 需求摘要 | 来源 | 状态 | 实现证据（文件:行号） | 备注 |
| --- | --- | --- | --- | --- | --- |
| ST-01 | 月频次统计（大数字 + 柱状图） | PRD | ✅ | `screens/StatsScreen.kt:50-68`（区间筛选）、`:118-142`（大数字卡 + 次数趋势柱）；`:144-156`（时长趋势柱） | 已随周/月/年区间重算（`:54`），含较上周期对比 |
| ST-02 | 趋势折线图 / 热力日历 | PRD | ⚠️ | `screens/StatsScreen.kt:130-156` | 有"次数趋势/时长趋势"**柱状图**，但无折线图、无热力日历（v4 标 ✅ 的本轮范围未完全落地） |
| ST-03 | 数据洞察（高频时段/连续天数） | PRD | ⏸️ | 无 | v3/v4/v5 均标"后续迭代，本轮不做"，属有意不做 |
| ST-04 | 方式占比环形图 + 与心情分布 Tab 切换 | v2 | ⚠️ | `screens/StatsScreen.kt:158-188` | 有"亲密方式分布"与"心情分布"横条列表，但**非环形图**、**上下堆叠而非 Tab 切换**；且方式桶受"避孕药"错误选项影响 |
| ST-05 | 时段偏好统计（4 时段 + 按次数/时长切换） | v3 | ❌ | 无 | 全量 grep 无"凌晨/上午/下午/晚上/时段偏好"统计逻辑；`LD-09` 的 `time` 字段未被聚合使用；无空状态 |
| ST-06 | 连续天数 streak（当前 + 历史最长） | v3 | ❌ | 无 | 全量 grep 无 streak/连续天数实现；v5 §7.5 强调 streak 应保持全局不随区间变化——该口径亦无从谈起 |
| ST-07 | 其他洞察指标组 | v3 | ⏸️ | 无 | v5 明确"不变，后续迭代；Tab 占位保留"。源码无占位，但属预期不做范围 |
| ST-08 | 周/月/年维度切换，各图表按区间聚合 | v5 | ⚠️ | `screens/StatsScreen.kt:29`（`period`）、`:34-49`（三种区间起止）、`:50-68`（筛选与环比）、`:74-92`（分桶）、`:108-110`（三档切换） | 三档切换✅，频次/柱状/方式/心情随区间重算✅；但**月维度趋势用"近 6 个月"**（`:86-91`）而非 PRD §7.5 要求的"当月每日 28~31 根"；周起始日用 `WeekFields.of(Locale.getDefault())`（`:36`）未固定周一；无 `computeStats(records, range)` 统一入口 |
| ST-09 | 统计日期选择器（点标题选日期定位区间） | v5 | ❌ | 反向证据：`screens/StatsScreen.kt:112-116`——标题 `Text(label, ...)` **无 `.clickable`**，仅左右 `‹ ›` 翻 offset；无 DatePicker/月份/年份选择器、无"回到今天" | P1 需求完全缺失；`Components.kt` 的 `DateField` 可复用但未接入统计页 |

### 3.6 在线升级 UP-01~04（v4 定义，v5 改为原生 Android 形态）

| 编号 | 需求摘要 | 来源 | 状态 | 实现证据（文件:行号） | 备注 |
| --- | --- | --- | --- | --- | --- |
| UP-01 | 版本检测：读取 version.json + 比较 | v4 | ⚠️ | `util/UpdateManager.kt:21-26`（本地 2.2.0/16 + URL）、`:43-53`（major/minor/patch/buildNumber 比较）、`:56-86`（GET + 解析）；`ui/AppNavigation.kt:58`（冷启动触发）；`AppViewModel.kt:223-233` | 网络检测与比较完整；但**24h 节流未实现**：`lastUpdateCheckAt` 只在有更新时写入（`AppViewModel.kt:229`），`check()` 前从不读取该值判断 |
| UP-02 | 更新提示 + 手动检查入口 + 红点/banner | v4 | ⚠️ | `ui/AppNavigation.kt:99-106,151-192`（`UpdateSheet`）；`screens/SettingsScreens.kt:81`（"当前版本…点此检查更新"） | 有非阻断 sheet 与关于页手动入口；但**无首页细玻璃 banner**、**无红点角标**（v4 §2.4 明确要求） |
| UP-03 | 升级执行 + 强制更新 + 未保存编辑保护 | v4 | ⚠️ | `util/UpdateManager.kt:88-120`（DownloadManager + 下载完成广播）、`:155-169`（FileProvider 安装 + 未知来源检测）；`AppViewModel.kt:238-274`（进度轮询 + 兜底安装 + 未知来源授权跳转）；`Manifest:7,34-42` + `res/xml/file_paths.xml` | 下载/安装/授权/进度完整✅；但 `force`/`minSupported` 仅解析未使用（`:74-75`），**无不可关闭强制更新模态**；**无未保存编辑保护提示** |
| UP-04 | 离线/失败降级 | v4 | ⚠️ | `util/UpdateManager.kt:56-81`（catch→null → `UpdateCheck(false,null)`）；`AppViewModel.kt:224-233` | 自动检测失败静默✅；但**手动检查失败也走 `showToast("已是最新版本")`**（`AppViewModel.kt:230-232`），与 v4 §2.4"手动检查失败 Toast 暂时无法检查更新"不符 |

### 3.7 缺陷 BUG-01

| 编号 | 需求摘要 | 来源 | 状态 | 实现证据（文件:行号） | 备注 |
| --- | --- | --- | --- | --- | --- |
| BUG-01 | 修复设置页 `SettingRow`/`ToggleRow` 文字重叠 | v5 | ⚠️ | `screens/SettingsScreens.kt:124-161`（`SettingRow`/`SettingSwitchRow` 当前实现） | 现状已**移除右侧 `value` 文本**（只留标题/副标题 + 固定箭头），v5 §3.2 指出的"长 sub + value + 箭头"主要触发点已消除；但**未按修复建议加 `maxLines=1`/`TextOverflow.Ellipsis`/`widthIn(max)`/`spacedBy`**（`SettingsScreens.kt:133-137,151-154`），长副标题在窄屏/大字体的换行重叠仍可能发生；无真机复验记录 |

---

## 4. 遗漏清单（❌ 与 ⚠️，按优先级排序）

### P0 级（阻断核心功能，建议立即处理）

| # | 编号 | 状态 | 缺什么 | 建议 |
| --- | --- | --- | --- | --- |
| 1 | **LD-07** | ❌ | 对象/伴侣字段、对象管理页、实体/DAO/路由全部缺失（P0） | 新增 `PartnerObject` 实体+DAO+管理页；记录加 `objectId`+昵称快照；详情/遮罩/导出联动 |
| 2 | **LD-10** | ❌ | P0 核心：无"其他"选项（错用"避孕药"）、无自定义输入框、无 `intimacyMethodCustom` 字段与 Room 迁移、无空值回退、导出无该字段 | 按 v5 §5 实施；注意当前 DB 已是 **v6**，迁移应为 `v6→v7`，不可照抄 PRD 的 v1→v2 |
| 3 | **ST-05** | ❌ | 时段偏好统计（4 时段聚合 + 按次数/时长切换 + 空状态）完全缺失 | 复用 `LD-09.time`，`timePoint ?: createdAt` 分桶，接入统计页 |
| 4 | **ST-06** | ❌ | 连续天数 streak（当前 + 历史最长）完全缺失 | 按 v5 §7.5 口径**全局计算**，不随周/月/年区间变化，卡片标注"全局统计" |
| 5 | **ST-09** | ❌ | 统计日期点选器完全缺失（标题不可点、无回到今天） | 复用 `Components.kt:172-208` 的 `DateField`/Material DatePicker，点击标题弹出 |
| 6 | **PS-05** | ❌ | 生物识别优先解锁完全缺失（P0），Manifest 权限空声明 | 接入 `BiometricPrompt`（`USE_BIOMETRIC` 已声明），失败 3 次/点"用密码"回退 PIN；无硬件时隐藏入口 |
| 7 | **PS-06** | ❌ | 恢复码找回完全缺失（P0），现仅提示"清除数据" | 开启锁时生成高熵恢复码（展示一次+确认保存）+ Argon2id 哈希本地存；找回页输入恢复码重置 PIN；5 次错误锁 60s |
| 8 | **PS-11** | ❌ | 隐私分组仍在设置页第 2 组，首屏可见，无弱化 | 按 v5 §2.2 重排为"偏好→数据→关于→隐私(最底)"，加 `subtle` 样式（12.sp 次要色、中性开关） |

### P1 级（重要功能缺口）

| # | 编号 | 状态 | 缺什么 | 建议 |
| --- | --- | --- | --- | --- |
| 9 | **PS-10** | ⚠️ | 后台切前台自动锁核心缺失（仅冷启动判断） | 加 Lifecycle Observer，`onStop`/息屏即锁；补 0/30s/1min/5min 宽限配置与未保存编辑例外 |
| 10 | **PS-04** | ⚠️ | 无顶栏眼睛快捷入口；遮罩覆盖不全（时长/心情 emoji/详情信息格/图例未遮）；无退出验证 | 在 `ScreenTopBar.actions` 注入眼睛按钮；统一走 `vm.mask()` 覆盖所有敏感字段；补遮罩回归测试 |
| 11 | **LD-11** | ⚠️→❌ | 日记页未按方式区分图标（时间轴仍是心情 emoji、日历单色点） | 按 v5 §6 用 6 种 Material outlined 图标+语义色；日历按频次最高主方式着色；隐私模式用中性占位 |
| 12 | **LD-08** | ⚠️ | 标签无法重命名、无法选色（颜色恒 `#4F6BED`）、无 30 上限 | `TagDao` 加 `@Update`，管理页加重命名/ColorGrid 选色，保存时校验上限 |
| 13 | **PS-03** | ⚠️ | CSV 导出完全没有；JSON 缺 `intimacyMethodCustom`/对象字段；版本号写死 1.6.0 | 增加 CSV 导出与文件共享（FileProvider）；导出结构纳入新字段；版本号改用 `LOCAL_VERSION` |
| 14 | **PS-08** | ❌ | 云备份开关/隐私声明/演示占位完全没有 | 至少按 v4 §3.3 做默认关开关 + "演示环境暂不上传"提示 |
| 15 | **ST-08** | ⚠️ | 月维度趋势用"近 6 个月"而非"当月每日"；周起始日未固定周一 | 月维度按 `start..end` 每日分桶；`WeekFields.of(Locale.CHINA)` 或手动固定周一 |
| 16 | **ST-04** | ⚠️ | 方式是横条列表非环形图，未与心情分布 Tab 切换 | 复用环形图组件（自定义 Canvas 或 Material），两图用 Tab 切换 |
| 17 | **GEN-06** | ⚠️ | "界面材质"设置为死设置（无视觉变化）；缺隐私眼睛快捷入口 | 让 `uiMaterial` 真正影响玻璃填充/模糊参数，或从设置页移除以免误导；眼睛入口同 PS-04 |
| 18 | **UP-01** | ⚠️ | 24h 自动检测节流未实现 | `check(false)` 前读 `lastUpdateCheckAt`，未满 24h 直接返回 |
| 19 | **UP-03** | ⚠️ | 强制更新不可跳过模态、未保存编辑保护缺失 | 用 `force`/`minSupported` 控制不可关闭 sheet；升级前检测编辑页并二次确认 |
| 20 | **UP-02** | ⚠️ | 首页细 banner、红点角标缺失 | 在倒数日首页顶部加可关闭 banner；关于页行加红点状态 |
| 21 | **BUG-01** | ⚠️ | 未按建议加截断/宽度/间距约束，窄屏重叠风险仍在 | 标题/副标题加 `maxLines=1`+`Ellipsis`，`value` 用 `widthIn(max=96.dp)`，Row 加 `spacedBy(8.dp)`，最小行高 56dp |

### P2 级（体验/边缘）

| # | 编号 | 状态 | 缺什么 | 建议 |
| --- | --- | --- | --- | --- |
| 22 | **CD-06** | ⚠️ | 仅冷启动检查；"提前 7 天"固定；`Notifier` 用严格 `LocalDate.parse` 与 CD-03 宽松解析不一致 | 改用 `parseDateLoose`；接入 `WorkManager`/AlarmManager 定时提醒；提醒天数可配置 |
| 23 | **ST-02** | ⚠️ | 无折线图、无热力日历 | 补折线（趋势）与日历点阵（热力） |
| 24 | **PS-01** | ⚠️ | PIN 明文存储、无失败次数/锁定 | 改用 Keystore + 加盐哈希（如 SHA-256+salt 或 Argon2id），失败阈值锁定 |
| 25 | **UP-04** | ⚠️ | 手动检查失败误报"已是最新版本" | 区分 `load()==null`（失败）与"无更新"，手动失败 Toast"暂时无法检查更新" |
| 26 | **LD-06** | ⚠️ | 选项集与最新 PRD 不符（"避孕药"应为"其他"） | 与 LD-10 一并修正为 6 项标准枚举 |

> **阻断项判定**：不存在"应用完全不可用"的编译/运行阻断项；但 **LD-07（P0）、LD-10（P0）、ST-05/06（P1 核心统计）、PS-05/06（P0 隐私）、PS-11（P1 但为 v5 本轮新需求）** 属于 PRD 明确本轮必做却完全缺失的功能，构成**需求交付层面的阻断**，建议优先排期。

---

## 5. 演进说明（🔄 被覆盖 / ⏸️ 有意不做）

| 条目 | 演进关系 | 当前处理 |
| --- | --- | --- |
| **v2 四套视觉风格**（极简高级/莫兰迪/深墨/清新中性） | v4 §0/§1.6 定液态玻璃为**唯一最终风格**，四套为对比稿，明确"本轮不实现主题切换" | 🔄 源码仅液态玻璃 `Tokens`（`ui/Theme.kt:18-56`），符合最新意图 |
| **v2"禁用 emoji 心情脸"** | v4 §1.5 **推翻**，用户明确"可以使用 emoji 心情脸"，仅恢复心情控件 | 🔄 源码心情控件为 emoji（`DiaryScreens.kt:27-31`），符合最新意图 |
| **防截图 / FLAG_SECURE / "阻止截屏/录屏"设置项** | v3/v4 要求 `FLAG_SECURE`，v5 §2.2 仍把"阻止截屏/录屏"列为隐私分组现状项、§4.5 称 `AppNavigation.kt:82-88` FLAG_SECURE 不变；**但当前源码已无任何防截图代码**（全量 grep 无 FLAG_SECURE/screenshot）——按用户后续要求删除 | 🔄 **有意删除**，非遗漏。注意 v5 文档已过时，若按文档施工会重复加入 |
| **CD-05 自定义背景图** | v4 §3.1 将 CD-05 降为 🔶 等效简化："简化为玻璃色调选项，不做自定义背景图" | 🔄 源码实现玻璃色/色调，符合最新意图 |
| **v4 Web 形态 UP（Service Worker + `location.reload()`）** | v5 改为**纯原生 Kotlin**，在线升级实现为 `version.json` + `DownloadManager` + `FileProvider` 安装 | 🔄 源码为原生实现（`util/UpdateManager.kt`），形态演进正确；但节流/强更/banner 等 v4 细则未完整迁移 |
| **GEN-04 多人协作** | v3 定"架构预留，v1 仅字段默认值、不暴露界面" | ⏸️ 有意不做（源码连预留字段也未落，见备注） |
| **PS-09 多设备同步** | v3 定"架构预留 + 后续迭代，v1 不出现同步中界面态" | ⏸️ 有意不做 |
| **ST-03 数据洞察** | PRD/v3/v4/v5 均为"后续迭代，本轮不做" | ⏸️ 有意不做 |
| **ST-07 其他洞察指标组** | v3 定"后续迭代"，v5"不变、Tab 占位保留" | ⏸️ 有意不做（占位未落，影响很小） |
| **PS-07 无生物识别降级** | 本应 v1 必做，但因 PS-05 未实现而连带缺失 | ❌ **不属于有意不做**，已列入遗漏清单 |
| **LD-06 第 6 项"避孕药"** | v2 定为 4 项（体内/体外/避孕套/其他），v5 扩为 6 项（+未射/自爱，其他可自定义） | ❌ 实现偏差，非 PRD 演进；已列入遗漏清单 |

---

## 6. 重点核查区逐条结论

| 核查点 | 结论 |
| --- | --- |
| **CD-03 倒正数自动判断** | ✅ `calcDays` 正确区分未来/过去/今天；`includeStartDay` 对正数日 +1 |
| **CD-03 日期宽松解析（2026-6-10 = 162 天）** | ✅ `parseDateLoose` 正则可解析非补零格式，按 PRD 记录基准日 2026-11-19 计算为 162 天，逻辑正确 |
| **CD-03 目标日期点选** | ✅ `DateField` → Material `DatePickerDialog`，纯点选无键盘 |
| **LD-06 亲密方式 6 项含未射/自爱 + 自定义** | ⚠️ 有未射/自爱，但第 6 项是"避孕药"而非"其他"，且**无自定义** → LD-10 ❌ |
| **LD-07 对象管理** | ❌ 完全缺失 |
| **LD-08 标签管理** | ⚠️ 增删多选可用，缺重命名与选色 |
| **LD-09 时间点** | ✅ 字段/点选/默认值齐备 |
| **LD-10/11 方式图标** | ❌ LD-10 核心缺失；LD-11 日记页未按方式区分图标 |
| **ST-01~06 + ST-08/09 周月年切换与日期点选** | ST-01✅、ST-02⚠️、ST-03⏸️、ST-04⚠️、ST-05❌、ST-06❌、ST-08⚠️、ST-09❌；各图除 streak（本就不随区间变）外均随区间重算，但月维度分桶与周起始日有偏差 |
| **ST-06 streak 保持全局** | ❌ streak 本身未实现，全局口径无从验证 |
| **PS-01/05/06/07 应用锁+生物识别+恢复码+降级** | PS-01⚠️（明文 PIN）、PS-05❌、PS-06❌、PS-07❌ |
| **PS-04 隐私遮罩** | ⚠️ 有开关与持久化，但无眼睛快捷入口、字段覆盖不全 |
| **PS-10 后台自动锁** | ⚠️ 仅冷启动锁，无后台→前台触发 |
| **防截图删除确认** | 🔄 确认**有意删除**（源码无任何 FLAG_SECURE/截屏相关代码），非遗漏 |
| **UP-01~04 在线升级** | 骨架完整（网络检测/DownloadManager/FileProvider/未知来源/离线降级），但节流、强更、banner、未保存编辑保护、手动失败文案缺失，四项均判 ⚠️ |
| **GEN-06 三档主题+材质+主题色** | 三档主题✅、主题色✅、**材质为死设置**⚠️ |
| **顶部设置按钮已移除** | ✅ `ScreenTopBar` 无齿轮入口 |
| **隐私眼睛即时生效** | ❌ 无眼睛按钮（见 PS-04/GEN-06） |
| **顶部高度一致** | ✅ 统一 `ScreenTopBar` 组件，`heightIn(min=46.dp)` |
| **PS-02/03 本地存储与导出** | PS-02✅；PS-03⚠️（无 CSV、缺新字段、版本号写死） |
| **Room v1→v2 迁移** | ⚠️ 实际 DB 已演进到 **version 6**（`data/Database.kt:10-14`），有 `MIGRATION_1_2`~`5_6`；但 v5 要求的 `intimacyMethodCustom` 列**没有任何迁移添加**（无 v6→v7），属 LD-10 缺失的一部分 |

---

*审计结束 · 结论基于 2026-11-20 工作区实际源码 · 未修改任何代码*
