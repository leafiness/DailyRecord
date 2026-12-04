# 倒数日 + 爱爱日记 App — 架构落地方案（ARCHITECTURE v1）

> **文档性质**：基于 `docs/PRD.md`、`docs/PRD-v2-增量.md`、`docs/PRD-v3-决策固化.md` 的系统架构设计 + 任务分解。
> **阶段**：设计阶段，本文只产出设计文档，不含业务代码实现。
> **配套物料**：类图 `docs/class-diagram.mermaid`、时序图 `docs/sequence-diagram.mermaid` 为本文第 2 / 第 4 节的 Mermaid 源文件抽取。
> **Language**：简体中文
> **需求基线**：编号体系 CD / LD / ST / PS / GEN 沿用三份 PRD；v1 必做（P0/P1）、架构预留、后续迭代三类范围严格区分（见 §6.2）。

---

## 0. 架构总览（一图读懂）

```mermaid
graph TB
    subgraph UI["表现层 · Flutter Widget 树"]
        NAV[4 Tab 导航 + 路由]
        PAGES[业务页面: 倒数日/日记/统计/我的/管理页]
        LOCKUI[解锁页 / 找回页 / 首次设置页]
        MASK[全局隐私遮罩 PrivacyMask + FLAG_SECURE]
    end

    subgraph STATE["状态层 · Riverpod"]
        S1[记录/倒数日/标签/对象 Provider]
        S2[应用锁 Provider]
        S3[隐私模式 Provider]
    end

    subgraph DOMAIN["领域/服务层"]
        AUTH[AppLockService 应用锁]
        CRYPTO[CryptoService E2EE]
        STATS[StatsService 统计]
        SYNC[SyncService 同步/冲突]
        BACKUP[BackupService 导出/云备份]
    end

    subgraph DATA["数据层"]
        REPO[Repositories]
        DB[(SQLite + SQLCipher 加密库)]
        KS[Keychain / Keystore 安全存储]
    end

    subgraph CLOUD["云端 · 零知识"]
        BAAS[Supabase 兼容 BaaS: Auth/DB/Storage]
        CT[(仅存密文 payload + 同步元数据)]
    end

    NAV --> PAGES
    NAV --> LOCKUI
    PAGES --> MASK
    LOCKUI --> MASK
    PAGES --> S1
    LOCKUI --> S2
    MASK --> S3
    S1 --> REPO
    S1 --> STATS
    S2 --> AUTH
    S3 --> MASK
    AUTH --> KS
    AUTH --> CRYPTO
    REPO --> DB
    REPO --> SYNC
    CRYPTO --> KS
    CRYPTO --> DB
    SYNC --> BACKUP
    SYNC --> CT
    BACKUP --> CT
    BAAS --- CT
```

**一句话架构结论**：以 **Flutter** 为正式 App 主选（AOT + 原生安全插件一致性 + 强类型加密库），**Riverpod** 管理状态，**SQLite + SQLCipher** 做本地加密存储，**Keychain/Keystore** 托管密钥，**AES-256-GCM + Argon2id** 构建端到端加密；云端采用零知识 BaaS，仅存密文与同步元数据；v1 落地 5 个实现任务，多人协作（GEN-04）与多设备同步（PS-09）只留字段与规则、不落界面。

---

## 1. 实现方案与技术选型

### 1.1 核心难点分析

| 难点 | 说明 | 对选型的约束 |
| --- | --- | --- |
| 高度敏感数据 | 亲密日记内容、对象昵称、备注需本地加密 + E2EE 云备份，服务端零知识 | 需成熟加密库（AES-GCM / Argon2id / X25519）、硬件级密钥存储 |
| 生物识别优先 + 找回 | 生物识别/密码/恢复码三条路径，恢复码须能"安全重置"且不丢数据 | 需与系统 Keychain/Keystore 深度集成，密钥不能被 App 逻辑直接读明文 |
| 隐私模式全局遮罩 | 一键隐藏 + 防肩窥 + 防系统快照/截屏 | 需原生层能力（Android FLAG_SECURE、iOS 快照遮罩），纯 JS/Dart overlay 不够 |
| 云同步冲突 | LWW + 冲突副本 + 软删除 tombstone，且 E2EE 下服务端不能解内容 | 需明文同步元数据 + 密文载荷分层；客户端做冲突检测与合并 |
| 预留扩展不破坏 v1 | 多人字段、同步字段引入后 v1 行为完全不变 | 字段默认值设计 + 仓库层统一注入，页面无感 |
| 现有资产 | 已有 Vite+React 单文件 Web 原型（prototype/*.html） | Web 原型栈仅用于效果图；正式 App 独立选型 |

### 1.2 跨平台方案决策矩阵

| 维度（权重） | Flutter（推荐） | React Native + Expo | 原生（Kotlin + Swift） |
| --- | --- | --- | --- |
| 生物识别插件成熟度 | 高 `local_auth` | 高 `expo-local-authentication` | 最高（系统 API） |
| 加密库质量 | **最高** `cryptography`（纯 Dart 审计级，Argon2id/X25519/AES-GCM 齐全） | 中（JS 库参差，需 native 模块） | 高（系统 Crypto） |
| SQLCipher 加密库 | 高 `sqlcipher`/`drift` | 中 `op-sqlite`+SQLCipher | 高 |
| 密钥存储 | 高 `flutter_secure_storage` | 高 `expo-secure-store` | 最高 |
| 全局遮罩 / FLAG_SECURE | 高 `screen_protector` 等 | 中（需自写原生模块） | 最高 |
| 逆向难度（隐私 App 加分） | **高（AOT 编译）** | 低（JS bundle 易反编译） | 高 |
| UI 一致性 / 图表 | 高（单引擎，`fl_chart`） | 中（多端差异） | 低（两套代码） |
| 复用现有 React 原型 | 低 | **高** | 低 |
| 团队上手（若有 React 背景） | 中 | **高** | 低 |

**结论**：
- **正式 App 主选 Flutter** —— 隐私类应用的加密质量、AOT 抗逆向、跨端一致的原生安全能力是关键，`cryptography` + `sqlcipher` + `flutter_secure_storage` + `local_auth` 组合最完整。
- **可接受替代：React Native（Expo Managed）** —— 若团队优先复用 React Web 原型技能，可用 `expo-secure-store` / `expo-local-authentication` / `op-sqlite`+SQLCipher / `react-native-privacy-snapshot` 等价实现；FS 需自写少量原生模块。
- **不推荐纯原生** —— 双端两套代码，成本过高，除非有强原生安全合规要求。
- 说明：无论选 Flutter/RN，**防系统快照/截屏都需一层薄原生实现**，这是隐私模式的硬要求。

### 1.3 选型清单（以 Flutter 主选为准）

| 层 | 选型 | 理由 / 备注 |
| --- | --- | --- |
| 框架 / 语言 | Flutter 3.x + Dart 3.x | AOT、单代码库、强类型 |
| 状态管理 | **Riverpod 2.x**（`flutter_riverpod`） | 编译期安全、易测试、Provider 组合天然适配"隐私态/锁态"全局广播；RN 备选 Zustand |
| 路由 | `go_router` | 声明式、深链、解锁门禁守卫 |
| 本地数据库 | **SQLite + SQLCipher**（`sqlcipher` 或 `drift` + SQLCipher） | 静态加密、成熟稳定 |
| ORM / 迁移 | `drift`（含 codegen + migration） | 类型安全查询、版本迁移框架 |
| 密钥/安全存储 | `flutter_secure_storage`（iOS Keychain / Android Keystore + EncryptedSharedPreferences） | 硬件 backed 存储 |
| 加密 | `cryptography`（AES-GCM、Argon2id、X25519、HKDF） + `pointycastle` 兜底 | 审计级实现 |
| 生物识别 | `local_auth` | 指纹/面容，含"用密码"回退 |
| 应用生命周期 | `WidgetsBindingObserver` + `screen_protector`（FLAG_SECURE / 快照遮罩） | PS-10 后台锁 + 防肩窥 |
| 统计图表 | `fl_chart` | 柱状/环形/折线/堆叠条，覆盖 ST-01/02/04/05/06 |
| 通知（CD-06，P2） | `flutter_local_notifications` | 倒数日提醒（后续迭代） |
| 云服务 | Supabase 兼容 BaaS（Postgres + Auth + Storage + Edge Functions）；亦可用 WorkBuddy 云服务底座 | 零知识：仅存密文；RLS 按 owner_id 隔离 |
| 日志/崩溃 | `sentry_flutter`（关闭敏感字段采集） | 可选，注意隐私合规 |

### 1.4 云服务方案与"无账号 vs 有账号"兼容

| 形态 | 身份来源 | 密钥来源 | v1 支持 | 云备份/同步 |
| --- | --- | --- | --- | --- |
| **无账号（v1 优先，Q4 默认）** | 首装生成稳定 `user_id` + `device_id`，用 BaaS 匿名/设备身份 | 设备端生成 DEK，仅存本机 Keychain/Keystore + 恢复码包装副本 | ✅ 默认 | 云备份开关默认关；开启后密文可按 device/user 隔离存储 |
| **有账号（预留）** | 邮箱/手机/微信登录，绑定 `user_id` | DEK 仍设备端生成（零知识）；账号仅做访问控制与密文归属，不参与密钥派生 | 预留 | 账号用于跨设备定位密文；新增设备须用恢复码/安全短语恢复 DEK |

**关键约束**：服务端永远拿不到 DEK，也不做密钥派生；账号体系若引入，只承担"密文归属 + 访问控制（RLS by owner_id）"，从而同时满足零知识与多端。

### 1.5 主题 / 视觉风格落地

- v2 的 4 套风格（极简高级 / 莫兰迪温柔 / 深墨质感 / 清新中性）实现为 `lib/theme/presets/*.dart` 的 **ThemeData + 设计令牌（颜色/圆角/字重/描边/心情图标集）**。
- 去卡通化硬性约束统一在令牌层强制：禁用 emoji 心情脸、圆角收敛 8–16px、低饱和、中性阴影；心情控件由各 preset 提供线性图标/文字 chips。
- 最终采用哪一套（或做主题切换）见 §9 待明确；架构上支持运行时切换仅需替换 ThemeData，不动业务代码。

---

## 2. 数据模型（类图 / ER 图）

> Mermaid 源文件见 `docs/class-diagram.mermaid`。字段命名统一 camelCase（Dart 风格），数据库列名 snake_case 由 drift 映射。

### 2.1 核心实体类图

```mermaid
classDiagram
    direction LR

    class User {
        +String userId
        +String deviceId
        +DateTime createdAt
        +DateTime updatedAt
    }

    class Device {
        +String deviceId
        +String userId
        +String platform
        +String osVersion
        +DateTime createdAt
    }

    class CountdownEvent {
        +String id
        +String title
        +DateTime targetDate
        +String category
        +String repeatRule
        +bool isPinned
        +String themeColor
        +String bgImage
        +bool isPrivate
        +int sortOrder
        +String ownerId
        +String spaceId
        +String visibility
        +DateTime createdAt
        +DateTime updatedAt
        +String deviceId
        +int syncVersion
        +bool isDeleted
        +String cloudId
    }

    class DiaryRecord {
        +String id
        +DateTime date
        +DateTime timePoint
        +int durationMin
        +String mood
        +String intimacyMethod
        +String noteCiphertext
        +String objectId
        +String objectNameSnapshot
        +List~String~ tagIds
        +List~String~ tagSnapshots
        +String ownerId
        +List~String~ participantIds
        +String spaceId
        +String visibility
        +String payloadCiphertext
        +String nonce
        +DateTime createdAt
        +DateTime updatedAt
        +String deviceId
        +int syncVersion
        +bool isDeleted
        +String cloudId
    }

    class PartnerObject {
        +String id
        +String nickname
        +String ownerId
        +DateTime createdAt
        +DateTime updatedAt
        +bool isDeleted
        +String cloudId
    }

    class Tag {
        +String id
        +String name
        +String color
        +String ownerId
        +DateTime createdAt
        +DateTime updatedAt
        +bool isDeleted
        +String cloudId
    }

    class ShareRelation {
        +String id
        +String spaceId
        +String userId
        +String role
        +String status
        +DateTime invitedAt
        +DateTime joinedAt
    }

    class SyncMeta {
        +String entityType
        +String entityId
        +String cloudId
        +int baseVersion
        +String lastSyncedAt
        +String syncStatus
        +String conflictPayload
        +DateTime deletedAt
    }

    class KeyVault {
        +String keyId
        +String wrappedDek
        +String kdfSalt
        +String kdfParams
        +String recoveryCodeHash
        +String recoverySalt
        +DateTime createdAt
        +int keyVersion
    }

    class AppLockConfig {
        +String passwordHash
        +String passwordSalt
        +String securityQuestionHash
        +String answerHash
        +bool biometricEnabled
        +int failedAttempts
        +DateTime lockedUntil
        +bool autoLockEnabled
        +int graceSeconds
        +bool privacyExitRequiresAuth
    }

    User "1" --> "*" Device : 拥有
    User "1" --> "*" DiaryRecord : owner_id
    User "1" --> "*" CountdownEvent : owner_id
    User "1" --> "*" PartnerObject : owner_id
    User "1" --> "*" Tag : owner_id
    DiaryRecord "*" --> "0..1" PartnerObject : object_id (快照冗余)
    DiaryRecord "*" --> "*" Tag : tag_ids (快照冗余)
    DiaryRecord "1" --> "1" SyncMeta : 同步映射
    CountdownEvent "1" --> "1" SyncMeta : 同步映射
    User "*" --> "*" ShareRelation : user_id
    ShareRelation "*" --> "1" User : space 归属
    User "1" --> "1" KeyVault : 密钥库
    User "1" --> "1" AppLockConfig : 锁配置
```

### 2.2 实体关系 / 基数（ER 摘要）

| 关系 | 基数 | 说明 |
| --- | --- | --- |
| User → Device | 1 : N | 一用户多设备（v1 通常 1 台） |
| User → DiaryRecord / CountdownEvent / PartnerObject / Tag | 1 : N | 通过 `owner_id` 归属 |
| DiaryRecord → PartnerObject | N : 0..1 | 单选对象；记录内冗余 `objectNameSnapshot`，删对象不丢历史 |
| DiaryRecord → Tag | N : M | 多选标签；冗余 `tagSnapshots`，删标签不丢历史 |
| DiaryRecord / CountdownEvent → SyncMeta | 1 : 1 | 同步元数据映射（可内嵌字段，独立表便于冲突管理） |
| User ↔ ShareRelation | N : M | 预留：用户与共享空间的多对多关系（v1 空表） |
| User → KeyVault / AppLockConfig | 1 : 1 | 密钥与应用锁配置 |

### 2.3 字段级设计要点（含预留与加密标注）

| 实体 | 字段 | 类型/取值 | 来源需求 | 加密 | 说明 |
| --- | --- | --- | --- | --- | --- |
| DiaryRecord | `intimacyMethod` | enum `internal/external/condom/other` | LD-06 | ✅ 载荷内 | 选填、无默认值 |
| DiaryRecord | `objectId` + `objectNameSnapshot` | FK + 昵称快照 | LD-07 | ✅ 载荷内 | 单选；删对象显示"已删除对象" |
| DiaryRecord | `tagIds` + `tagSnapshots` | FK[] + 名称快照 | LD-08 | ✅ 载荷内 | 多选；删标签显示"已失效" |
| DiaryRecord | `timePoint` | ISO8601，缺省回退 `created_at` | LD-09 / ST-05 | ✅ 载荷内 | 精确到小时/半小时 |
| DiaryRecord | `noteCiphertext` | AES-GCM 密文 | LD-01 | ✅ 双重 | 载荷内再单独加密备注 |
| DiaryRecord | `ownerId/participantIds/spaceId/visibility` | 本地 user_id / [] / null / `private` | GEN-04 | ❌ 明文元数据 | 预留，v1 默认值保证单人行为不变 |
| DiaryRecord / CountdownEvent | `createdAt/updatedAt/deviceId/syncVersion/isDeleted/cloudId` | 同步字段 | PS-09 | ❌ 明文元数据 | 预留，v1 本地已有值 |
| CountdownEvent | `isPrivate` | bool，默认 false | PS-04/Q5 | ❌ | 是否纳入隐私遮罩，用户可标记 |
| ShareRelation | 全表 | 见类图 | GEN-04 | ❌ 明文元数据 | v1 建表、零数据写入 |
| KeyVault | `wrappedDek` | KEK 包装后的 DEK | E2EE/PS-06 | 密文 | 恢复码与密码各自包装同一 DEK |
| KeyVault | `recoveryCodeHash/recoverySalt` | Argon2id 哈希 + 盐 | PS-06 | 哈希 | 恢复码校验值，不明文存储 |
| AppLockConfig | `passwordHash/passwordSalt` | Argon2id 哈希 + 盐 | PS-01 | 哈希 | 密码兜底校验 |
| AppLockConfig | `securityQuestionHash/answerHash` | 哈希 | PS-06 | 哈希 | 辅助验证 |
| AppLockConfig | `graceSeconds/autoLockEnabled` | 配置 | PS-10 | ❌ | 后台锁宽限配置 |

> **加密边界原则**：所有记录"内容字段"打包为单一 `payloadCiphertext`（AES-256-GCM，随机 nonce，AAD 绑定记录 id+version）；仅同步/路由所需的非内容元数据保持明文，供云端做 LWW 排序与归属隔离。详见 §8.2。

---

## 3. 关键技术方案（逐项方案 + 取舍）

### 3.1 E2EE 与密钥管理

#### 密钥层级（Key Hierarchy）

```mermaid
graph TB
    RNG[安全随机数 CSPRNG] -->|生成| DEK[DEK 数据密钥 AES-256]
    RNG -->|生成| DBKEY[DB Key SQLCipher]
    DBKEY --> KS[(Keychain/Keystore 硬件存储)]
    DEK --> KS
    DEK -->|加密| PAYLOAD[记录 payload AES-GCM]

    PW[用户密码] -->|Argon2id+salt| KEK_P[KEK 密码派生]
    RC[恢复码/恢复短语] -->|Argon2id+salt| KEK_R[KEK 恢复码派生]
    KEK_P -->|wrap| WDEK1[wrappedDEK-by-password]
    KEK_R -->|wrap| WDEK2[wrappedDEK-by-recovery]
    DEK -.被包装.-> WDEK1
    DEK -.被包装.-> WDEK2
    WDEK1 --> VAULT[(KeyVault 本地存储)]
    WDEK2 --> VAULT
    WDEK2 -.云备份时上传.-> CLOUD[(云端零知识密文仓)]

    style DEK fill:#C9A189,color:#fff
    style CLOUD fill:#8FA898,color:#fff
```

| 要点 | 方案 | 取舍理由 |
| --- | --- | --- |
| DEK 生成 | 设备端 CSPRNG 生成 256-bit，永不出设备明文 | 服务端零知识的前提 |
| 本地静态加密 | SQLCipher 用独立 `DBKey`（存 Keystore）；记录内容再以 DEK 做载荷加密 | 双层：防设备被盗 + 云同步复用同一密文 |
| 密钥存储 | Keychain(iOS) / Android Keystore（硬件 backed、不可导出） | 防 root/调试提取 |
| 密码/恢复码包装 | Argon2id（内存硬 KDF）派生 KEK，分别 wrap 同一 DEK | **改密码只换 wrapper、不换 DEK**，历史数据始终可解（关键正确性点） |
| 恢复码 = E2EE 桥梁 | 恢复码既用于解锁页"忘记密码"，又用于新设备恢复 DEK：输入恢复码 → 派生 KEK → unwrap DEK → 解密全部记录 | 与 PRD"恢复码为主"一致，同时解决零知识下的新设备恢复；见下方"恢复码与 E2EE 关系" |
| 服务端零知识 | 云端仅存 `payloadCiphertext` + 明文同步元数据；不存 DEK、不参与 KDF | 满足 PS-08 隐私声明 |

#### 恢复码与 E2EE 密钥关系（重点澄清）

| 场景 | 流程 | 结果 |
| --- | --- | --- |
| 首次开启应用锁 | 设密码 → 生成恢复码（展示一次+确认已保存）→ 生成 DEK → 分别用密码 KEK、恢复码 KEK 包装 DEK → 存 KeyVault | 两条独立恢复路径指向同一 DEK |
| 忘记密码找回 | 输入恢复码（+可选安全问题）→ 校验 `recoveryCodeHash` → 派生 KEK_R → unwrap DEK → 用新密码 KEK_P' 重新 wrap → 更新 KeyVault | 密码重置但 DEK 不变，数据不丢 |
| 新设备云恢复 | 拉取云端 wrappedDEK-by-recovery + 密文 → 输入恢复码 → 派生 KEK_R → unwrap DEK → 解密全部记录 | 无账号也能恢复，服务端全程不可见 |
| 反滥用 | 恢复码/安全问题连续错误达阈值（5 次）→ 临时锁定 60s，指数退避；恢复码仅存 Argon2id 哈希 | 防暴力破解（PS-06） |

> ⚠️ **熵冲突提示**：PRD 描述恢复码为 12–16 位，若纯数字则熵偏低（~40–53 bit），不足以直接包装 E2EE 主密钥。架构建议改为**高熵恢复短语**（如 24 位字母数字分组，或 12 词助记词，≥90 bit）。此项列入 §9 待拍板。

### 3.2 生物识别 + 恢复码找回（PS-05/06/07）

| 环节 | 方案 | 取舍 |
| --- | --- | --- |
| 首次开启 | 强制先设密码 → 生成恢复码 → 启用生物识别（`local_auth`） | 密码为强制前置，保证任何情况有兜底 |
| 解锁主路径 | 冷启/后台唤醒优先弹生物识别；成功即进（生物识别解锁 App，Keystore 门禁放行 DEK 访问） | 无感；生物识别不直接解密数据，避免系统生物信息变更导致数据不可读 |
| 失败回退 | 连续 3 次或点"用密码" → 密码界面 | 阈值可配置 |
| 无硬件降级 | 检测 `local_auth` 不可用 → 仅显密码，隐藏生物图标 + 引导文案 | 功能不阻塞（PS-07） |
| 找回 | 恢复码为主 + 安全问题为辅，纯本地；不采用邮箱（避免账号+联网+泄露面） | 与 PRD §2.3.2 结论一致 |

### 3.3 云同步与冲突解决（PS-08/09）

#### 同步元数据与触发

| 维度 | 方案 |
| --- | --- |
| 触发时机 | 自动：WiFi + 空闲/充电增量同步；进后台前触发一次增量上传；手动：同步设置页"立即同步" |
| 增量基准 | `updated_at` + `sync_version`；`SyncMeta.lastSyncedAt` 记录游标 |
| 上传内容 | 密文 payload + 明文元数据（id/cloud_id/owner_id/space_id/visibility/updated_at/device_id/sync_version/is_deleted） |
| 关闭同步 | 一键停止上传、本地完整保留；可选"同时删除云端副本" |
| E2EE 流程 | 本地改动 → 载荷加密 → 上传密文；拉取 → 存密文 → 本地用 DEK 解密（见 §4 时序图 3） |

#### 冲突处理规则

```mermaid
graph TD
    A[拉取远端记录] --> B{本地有同 id 且 base_version 不同?}
    B -->|否| C[直接应用远端 LWW by updated_at]
    B -->|是| D{本地与远端都基于同一 base 修改?}
    D -->|否| E[取 updated_at 最新者 LWW]
    D -->|是| F[并发冲突: 保留双方副本]
    F --> G[生成 conflict_copy 记录 + 冲突标记]
    G --> H[同步设置页提示用户选择: 用本地/用云端/保留两者]
    I[删除操作] --> J[软删除 tombstone: is_deleted=true + deleted_at]
    J --> K[tombstone 随同步传播, 保留期后清理]
```

| 规则 | 方案 | 取舍 |
| --- | --- | --- |
| 默认策略 | last-write-wins（`updated_at` 最新） | 简单、无感知 |
| 并发冲突 | 基于 `sync_version` 乐观锁识别"同 base 双改"→ 保留冲突副本 + 用户选择，不静默丢弃 | 满足 PRD 硬性要求 |
| 删除 | 软删除 tombstone（`is_deleted` + `deleted_at`），避免"删了又同步回来" | 保留期策略见 §9 |
| 幂等 | `cloud_id` 唯一映射 + nonce 防重放 | 保证多次同步不重复 |

> 隐私权衡：明文 `updated_at` 会向服务端暴露活动时间规律。可选优化为"时间桶模糊化/客户端排序"，但会牺牲 LWW 精度；列入 §9。

### 3.4 隐私模式全局遮罩（PS-04）

| 方案对比 | 说明 | 结论 |
| --- | --- | --- |
| 纯全局 overlay（毛玻璃覆盖） | 实现快，但底层真实值仍在视图树/截图中，可能被抓取 | ❌ 不充分 |
| **数据层遮罩 + 原生防护（推荐）** | `PrivacyMask` 组件在渲染层用 `•••` 替换真实值（真实值不进入视图树）+ 统计图表整体站位遮罩 + Android `FLAG_SECURE` / iOS 快照遮罩 | ✅ 采用 |

- **隐藏范围**：日记时长/心情/备注/亲密方式/对象昵称/标签、统计全部数值图表、被标记 `isPrivate` 的倒数日条目。
- **不隐藏**：底部 Tab、页面标题、设置项框架。
- **恢复**：再次点击眼睛开关；"退出需验证"默认关（Q5），开启后走生物识别/密码。
- **持久化**：`privacyStore` 本地保存，重启保持；与 PS-10 独立可叠加。

### 3.5 隐私模式与后台自动锁协同（PS-10）

| 场景 | 行为 |
| --- | --- |
| App 进入后台 / 息屏 / 锁屏 | 若应用锁开启，按 `graceSeconds`（默认 0）倒计时；到点置 `isLocked=true`；同时启用系统快照遮罩 |
| 例外：同步上传中 / 有未保存编辑 | 延迟加锁 + 轻提示，避免中断/丢数据 |
| 重新前台 | 走 PS-05 生物识别优先解锁；隐私模式若开启仍保持遮罩 |
| 未开启应用锁 | 不产生加锁行为（仅隐私遮罩仍生效） |

### 3.6 多人协作预留（GEN-04，不破坏 v1）

| 预留点 | 设计 | v1 行为保证 |
| --- | --- | --- |
| 字段 | `owner_id/participant_ids/space_id/visibility` + `share_relation` 表 | 默认值 `本地user_id / [] / null / private`，页面无感 |
| 权限模型 | owner/editor/viewer 三角色， housed in `PermissionService`（预留） | v1 仅 owner，不暴露邀请/成员入口 |
| 与同步兼容 | `owner_id` 同时用于云端 RLS 归属隔离；`space_id` 预留路由分片键 | 字段与 PS-09 同步字段无冲突（评审点） |
| 未来加密共享 | 共享密文需密钥分发：以各成员公钥（X25519）wrap DEK 生成成员专属 wrappedDEK | 架构预留 `cryptography` 的 X25519 能力，v1 不启用 |

### 3.7 统计指标计算口径（ST-05/06）

| 指标 | 算法 | 边界/异常 |
| --- | --- | --- |
| ST-05 时段偏好 | 每条记录取 `timePoint ?? createdAt` 的本地小时 h → 桶：`[0,6) 凌晨 / [6,12) 上午 / [12,18) 下午 / [18,24) 晚上`；按次数或按时长求各桶占比 | 边界 6:00 归"上午"（后一段）；无记录空状态；开关"按次数/按时长" |
| ST-06 连续天数 | 记录按**本地日期**去重排序；当前连续：从今天向前逐日累加，遇缺中断；若今天无记录但昨天有 → 计至昨日并标注"截至昨日"；历史最长：扫描全序列最大连续段 | 从未记录显示 0；跨时区以设备本地日界为准 |
| 并存组织 | ST-01 月频次 / ST-02 趋势 / ST-04 方式占比 / ST-05 时段 / ST-06 连续 通过月份切换 + Tab 分区；ST-07 预留 Tab 位 | 避免信息过载 |

---

## 4. 程序调用流程（时序图）

> Mermaid 源文件见 `docs/sequence-diagram.mermaid`。

### 流程 1：生物识别解锁 → 后台自动锁（PS-05 + PS-10）

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant App as AppLifecycle
    participant Lock as AppLockService
    participant Bio as BiometricService(local_auth)
    participant KS as Keychain/Keystore
    participant SP as ScreenProtector

    Note over U,SP: A. 冷启动/唤醒解锁
    U->>App: 打开 App / 从后台唤醒
    App->>Lock: shouldLock()?
    Lock-->>App: true (应用锁已开启)
    App->>Bio: authenticate(优先生物识别)
    alt 生物识别成功
        Bio-->>App: success
        App->>KS: 门禁放行 DEK 访问
        App->>Lock: unlock()
        Lock-->>U: 进入 App
    else 失败3次/点"用密码"
        Bio-->>App: failure
        App->>Lock: showPasswordFallback()
        U->>Lock: 输入密码
        Lock->>Lock: Argon2id 校验 passwordHash
        Lock-->>U: 解锁 / 或进入找回页
    end

    Note over U,SP: B. 切后台自动锁
    U->>App: 切后台/息屏/锁屏
    App->>Lock: 检查 autoLockEnabled 与 graceSeconds
    alt 例外(同步中/未保存编辑)
        Lock-->>App: 延迟加锁 + 轻提示
    else 正常
        App->>SP: enableSnapshotMask() (FLAG_SECURE/iOS遮罩)
        App->>Lock: scheduleLock(graceSeconds)
        Lock->>Lock: isLocked=true
    end
    U->>App: 重新前台
    App->>Lock: isLocked?
    Lock-->>App: true → 重走 A 段解锁
```

### 流程 2：新建记录（LD-06/07/08/09 + LD-01）

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant P as NewRecordScreen
    participant S as RecordProvider(Riverpod)
    participant Repo as DiaryRepository
    participant Crypto as CryptoService
    participant DB as SQLite+SQLCipher

    U->>P: 填写 日期/时长/时间点(LD-09)
    U->>P: 选 亲密方式(LD-06,选填无默认)
    U->>P: 选 对象(LD-07,单选)/标签(LD-08,多选)
    U->>P: 填心情/备注 → 保存
    P->>P: 组装 DiaryRecord(含 owner_id/space_id 默认值)
    P->>S: createRecord(record)
    S->>Crypto: encryptPayload(fields, DEK, AAD=id+version)
    Crypto-->>S: payloadCiphertext + nonce
    S->>Repo: insert(record + ciphertext)
    Repo->>DB: INSERT(SQLCipher 加密库)
    DB-->>Repo: ok
    Repo-->>S: 记录实体
    S-->>P: 更新状态 → 刷新时间轴/日历
    P-->>U: 保存成功(≤3 步轻量)
    Note over S,DB: timePoint 缺省时回退 created_at, 供 ST-05 使用
```

### 流程 3：云同步上传与冲突处理（PS-08/09, E2EE）

```mermaid
sequenceDiagram
    autonumber
    participant Trig as 同步触发器(WiFi/后台/手动)
    participant Sync as SyncService
    participant Crypto as CryptoService
    participant Local as SQLite+SQLCipher
    participant Cloud as BaaS(零知识)
    participant UI as 同步设置页

    Trig->>Sync: sync()
    Sync->>Local: queryChanged(syncVersion游标, is_deleted)
    Local-->>Sync: 变更记录集
    loop 每条变更
        Sync->>Crypto: 确保载荷已加密(本地密文直传)
        Sync->>Cloud: upload({cloud_id, owner_id, updated_at, sync_version, is_deleted, payloadCiphertext, nonce})
        Cloud-->>Sync: ack / 远端版本
    end
    Sync->>Cloud: pullChanges(after=lastSyncedAt)
    Cloud-->>Sync: 远端密文记录集
    loop 每条远端记录
        alt 无本地同 id
            Sync->>Local: insert 密文(待本地 DEK 解密)
        else 同 id 且并发冲突(同base双改)
            Sync->>Local: 写入 conflict_copy + 冲突标记
            Sync->>UI: 提示"本地/云端/保留两者"
            UI-->>Sync: 用户选择 → resolveConflict()
        else LWW
            Sync->>Local: apply 最新 updated_at 者
        end
        opt tombstone(is_deleted=true)
            Sync->>Local: 软删除本地记录
        end
    end
    Sync->>Local: 更新 SyncMeta.lastSyncedAt 游标
    Sync-->>Trig: 完成(密文全程服务端不可解)
```

### 流程 4：恢复码找回 + 新设备 E2EE 恢复（PS-06，补充）

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant Lock as 找回页/AppLockService
    participant Crypto as CryptoService
    participant KS as KeyVault/Keystore
    participant Cloud as BaaS

    U->>Lock: 点"忘记密码" → 输入恢复码(+安全问题)
    Lock->>Crypto: verify(recoveryCodeHash, Argon2id)
    alt 连续错误≥5次
        Lock-->>U: 临时锁定 60s(指数退避)
    else 校验通过
        Crypto->>Crypto: KEK_R = Argon2id(恢复码, salt)
        Crypto->>KS: 读取 wrappedDEK-by-recovery
        Crypto->>Crypto: DEK = unwrap(wrappedDEK, KEK_R)
        opt 新设备场景
            Cloud-->>Lock: 拉取 wrappedDEK + 密文记录
            Crypto->>Crypto: 用 KEK_R unwrap DEK → 解密全部记录
        end
        U->>Lock: 设置新密码
        Crypto->>Crypto: KEK_P' = Argon2id(新密码, 新salt)
        Crypto->>KS: 用 KEK_P' 重新 wrap 同一 DEK(DEK不变)
        Lock-->>U: 密码已重置, 数据完好
    end
```

---

## 5. 文件列表（相对路径）

> 以 Flutter 主选的 `lib/` 约定列出；若改用 React Native，映射为 `src/**/*.tsx` + `src/**/*.ts`，分层与职责不变。

### 5.1 项目基础设施

| 文件 | 职责 |
| --- | --- |
| `pubspec.yaml` | Flutter 依赖声明、资产与字体 |
| `analysis_options.yaml` | 静态分析 / lint 规则 |
| `lib/main.dart` | 程序入口：初始化 DB、Keystore、Riverpod、Zone 错误捕获 |
| `lib/app.dart` | 根 Widget：Theme、go_router、全局生命周期监听 |
| `.env.example` | BaaS URL / 开关等环境配置样例（不含密钥） |

### 5.2 配置与主题

| 文件 | 职责 |
| --- | --- |
| `lib/config/env.dart` | 环境变量读取与配置常量 |
| `lib/theme/tokens.dart` | 设计令牌（颜色/圆角/字重/描边/阴影）与去卡通化约束 |
| `lib/theme/app_theme.dart` | ThemeData 构建，运行时切换主题 |
| `lib/theme/presets/minimal.dart` | 风格一 极简高级 |
| `lib/theme/presets/morandi.dart` | 风格二 莫兰迪温柔 |
| `lib/theme/presets/ink_dark.dart` | 风格三 深墨质感 |
| `lib/theme/presets/fresh_neutral.dart` | 风格四 清新中性 |

### 5.3 数据层（模型 / 数据库 / 仓库）

| 文件 | 职责 |
| --- | --- |
| `lib/data/schema.dart` | drift 表定义（全部实体与字段，含预留字段） |
| `lib/data/database.dart` | SQLCipher 数据库连接、DBKey 注入、迁移 |
| `lib/data/migrations.dart` | 版本迁移脚本 |
| `lib/data/models/diary_record.dart` | 日记记录模型 + 载荷加解密映射 |
| `lib/data/models/countdown_event.dart` | 倒数日模型 |
| `lib/data/models/partner_object.dart` | 对象模型 |
| `lib/data/models/tag.dart` | 标签模型 |
| `lib/data/models/share_relation.dart` | 共享关系模型（预留） |
| `lib/data/models/sync_meta.dart` | 同步元数据模型 |
| `lib/data/models/enums.dart` | 枚举：亲密方式/心情/可见范围/角色/时段 |
| `lib/data/repositories/diary_repository.dart` | 日记 CRUD（本地密文读写） |
| `lib/data/repositories/countdown_repository.dart` | 倒数日 CRUD |
| `lib/data/repositories/object_repository.dart` | 对象管理 CRUD |
| `lib/data/repositories/tag_repository.dart` | 标签管理 CRUD |
| `lib/data/repositories/sync_repository.dart` | 同步元数据 / 冲突副本 / tombstone |

### 5.4 加密与安全模块

| 文件 | 职责 |
| --- | --- |
| `lib/security/crypto_service.dart` | DEK 生成、AES-GCM 载荷加解密、Argon2id KDF、wrap/unwrap DEK |
| `lib/security/secure_storage.dart` | Keychain/Keystore 封装（DBKey、wrappedDEK、user_id、device_id） |
| `lib/security/key_vault.dart` | KeyVault 读写与密钥版本管理 |
| `lib/security/recovery_code.dart` | 恢复码/恢复短语生成、哈希、校验、新设备恢复 |
| `lib/security/biometric_service.dart` | `local_auth` 封装、能力检测、降级判断 |
| `lib/security/app_lock_service.dart` | 密码设置/校验、找回重置、锁定状态机、失败计数/退避 |
| `lib/security/permission_service.dart` | owner/editor/viewer 权限模型（预留，v1 仅 owner） |
| `lib/security/screen_protector.dart` | FLAG_SECURE / iOS 快照遮罩（原生通道） |

### 5.5 状态层（Riverpod）

| 文件 | 职责 |
| --- | --- |
| `lib/state/record_providers.dart` | 日记/倒数日/对象/标签 Provider 与用例 |
| `lib/state/lock_provider.dart` | 应用锁状态与锁定动作 |
| `lib/state/privacy_provider.dart` | 隐私模式全局状态（持久化） |
| `lib/state/sync_provider.dart` | 同步状态、冲突列表、进度 |
| `lib/state/stats_provider.dart` | 统计指标派生状态 |

### 5.6 同步与云备份

| 文件 | 职责 |
| --- | --- |
| `lib/sync/sync_service.dart` | 增量推拉、触发调度、游标管理 |
| `lib/sync/conflict_resolver.dart` | LWW 判定、并发冲突检测、冲突副本、用户解决 |
| `lib/sync/tombstone_manager.dart` | 软删除传播与保留期清理 |
| `lib/cloud/cloud_client.dart` | BaaS 客户端封装（Auth/DB/Storage，零知识调用） |
| `lib/cloud/auth_adapter.dart` | 无账号设备身份 / 有账号双形态适配 |
| `lib/backup/export_service.dart` | 本地导出（JSON/CSV，纳入 LD-07/08/09 新字段） |
| `lib/backup/restore_service.dart` | 导入 + 云恢复（恢复码解 DEK） |

### 5.7 统计模块

| 文件 | 职责 |
| --- | --- |
| `lib/stats/stats_service.dart` | 指标计算门面 |
| `lib/stats/time_preference.dart` | ST-05 时段偏好聚合 |
| `lib/stats/streak_calculator.dart` | ST-06 连续天数算法 |
| `lib/stats/distribution.dart` | 月频次/趋势/方式占比/心情分布（ST-01/02/04/ST-07 预留） |

### 5.8 页面与路由

| 文件 | 职责 |
| --- | --- |
| `lib/navigation/router.dart` | go_router 路由表 + 解锁门禁守卫 |
| `lib/screens/countdown/countdown_list_screen.dart` | P1 倒数日列表（首页） |
| `lib/screens/countdown/countdown_edit_screen.dart` | P2 新建/编辑倒数日 |
| `lib/screens/countdown/countdown_detail_screen.dart` | P8 倒数日详情 |
| `lib/screens/diary/diary_home_screen.dart` | P3 日记首页（时间轴/日历） |
| `lib/screens/diary/new_record_screen.dart` | P4 新建记录（对象/标签/时间点/亲密方式） |
| `lib/screens/diary/record_detail_screen.dart` | P9 记录详情 |
| `lib/screens/stats/stats_screen.dart` | P5 统计总览（ST-01/02/04/05/06 + ST-07 Tab 位） |
| `lib/screens/settings/settings_screen.dart` | P6 设置（隐私/锁/对象/标签/云备份入口） |
| `lib/screens/settings/object_manage_screen.dart` | P11 对象管理 |
| `lib/screens/settings/tag_manage_screen.dart` | P12 标签管理 |
| `lib/screens/settings/privacy_settings_screen.dart` | 隐私模式 / 后台锁配置 |
| `lib/screens/settings/sync_settings_screen.dart` | P15 同步设置（开关/立即同步/冲突/删云端副本） |
| `lib/screens/settings/export_screen.dart` | P8 数据导出/备份 |
| `lib/screens/lock/lock_screen.dart` | P7 解锁页（生物识别优先 + 用密码/忘记密码） |
| `lib/screens/lock/recovery_screen.dart` | P13 找回密码页 |
| `lib/screens/lock/applock_setup_screen.dart` | P14 应用锁首次设置页 |

### 5.9 公共组件与生命周期

| 文件 | 职责 |
| --- | --- |
| `lib/widgets/privacy_mask.dart` | 数据层遮罩组件（真实值不入视图树）、统计遮罩占位 |
| `lib/widgets/private_value.dart` | 单个敏感值 `•••` 封装，响应隐私态 |
| `lib/widgets/chips_group.dart` | 单选/多选 chips（亲密方式/对象/标签/心情复用） |
| `lib/widgets/empty_state.dart` | 空状态引导（GEN-03） |
| `lib/lifecycle/app_lifecycle_observer.dart` | 前后台/息屏监听，驱动 PS-10 后台锁与快照遮罩 |
| `lib/utils/date_utils.dart` | 本地日界、时段分桶、倒数/正数天数计算 |

---

## 6. 任务列表（有序、含依赖）

### 6.1 实现任务（v1 · 最多 5 个，按依赖排序）

| 编号 | 任务 | 涉及文件（§5） | 依赖 | 优先级 | 范围 |
| --- | --- | --- | --- | --- | --- |
| **T01** | **项目基础设施**：依赖声明、入口、配置、主题令牌 | `pubspec.yaml`、`analysis_options.yaml`、`lib/main.dart`、`lib/app.dart`、`.env.example`、`lib/config/env.dart`、`lib/theme/tokens.dart`、`lib/theme/app_theme.dart`、`lib/theme/presets/*.dart` | — | P0 | v1 必做 |
| **T02** | **数据层与加密安全底座**：schema/迁移/仓库 + E2EE/密钥/恢复码 | `lib/data/**`、`lib/security/crypto_service.dart`、`secure_storage.dart`、`key_vault.dart`、`recovery_code.dart` | T01 | P0 | v1 必做 |
| **T03** | **应用锁 + 隐私安全模块**：生物识别优先、找回、后台锁、全局遮罩 | `lib/security/biometric_service.dart`、`app_lock_service.dart`、`screen_protector.dart`、`permission_service.dart`、`lib/state/lock_provider.dart`、`privacy_provider.dart`、`lib/widgets/privacy_mask.dart`、`private_value.dart`、`lib/lifecycle/app_lifecycle_observer.dart`、`lib/screens/lock/**`、`lib/screens/settings/privacy_settings_screen.dart` | T01, T02 | P0 | v1 必做（含 PS-04/05/06/10） |
| **T04** | **核心业务页面 + 状态 + 导航 + 统计**：4 Tab 主页面、对象/标签管理、统计 | `lib/navigation/router.dart`、`lib/state/record_providers.dart`、`stats_provider.dart`、`lib/stats/**`、`lib/screens/countdown/**`、`diary/**`、`stats/**`、`settings/settings_screen.dart`、`object_manage_screen.dart`、`tag_manage_screen.dart`、`lib/widgets/chips_group.dart`、`empty_state.dart`、`lib/utils/date_utils.dart` | T01, T02, T03 | P0/P1 | v1 必做（LD-07/08/09、ST-05/06） |
| **T05** | **同步/云备份/导出 + 集成联调**：冲突处理、云客户端、导出导入、全链路调试 | `lib/sync/**`、`lib/cloud/**`、`lib/backup/**`、`lib/state/sync_provider.dart`、`lib/screens/settings/sync_settings_screen.dart`、`export_screen.dart` | T02, T04 | P1 | v1 必做（PS-08 默认关；PS-09 仅规则/字段） |

> 说明：T03 与 T04 的"非安全相关页面"可在接口（Provider 契约）先行确定后**并行开发**；T05 可用 mock 云客户端提前联调。5 个任务即覆盖全部 v1 必做范围。

### 6.2 预留任务（不纳入本轮 v1 实施，仅列登记）

| 预留编号 | 内容 | 对应需求 | 本轮仅交付 | 触发条件 |
| --- | --- | --- | --- | --- |
| R01 | 多人协作界面 + 成员邀请 + 密钥分发（X25519 wrap DEK） | GEN-04 | 字段默认值 + `share_relation` 空表 + owner 权限模型 + 文档 | 用户确认开启伴侣共享 |
| R02 | 多设备同步功能本体 + 同步中界面态 | PS-09 | 同步字段 + 冲突规则文档（含在 T05） | Q7 拍板进入迭代 |
| R03 | 其他洞察指标组（星期偏好/平均时长/对象分布） | ST-07 | 统计页 Tab 占位 | Q6 拍板指标范围 |
| R04 | 倒数日到期提醒（系统推送） | CD-06 | 无 | 后续迭代 |

### 6.3 任务依赖图

```mermaid
graph LR
    T01[T01 基础设施] --> T02[T02 数据+加密底座]
    T01 --> T03[T03 应用锁+隐私]
    T02 --> T03
    T02 --> T04[T04 业务页面+统计]
    T03 --> T04
    T02 --> T05[T05 同步+云备份]
    T04 --> T05
    T03 -.接口先行可并行.-> T04
    T04 -.mock提前联调.-> T05
    style T01 fill:#B98A93,color:#fff
    style T02 fill:#B08A8E,color:#fff
    style T03 fill:#9C7B7B,color:#fff
    style T04 fill:#8FA898,color:#fff
    style T05 fill:#C9B49C,color:#fff
```

---

## 7. 依赖包列表（Flutter 主选）

```yaml
# 框架 / 状态 / 路由
flutter_riverpod: ^2.5.1          # 状态管理
go_router: ^14.x                  # 声明式路由 + 解锁门禁
freezed / json_annotation: ^2.x   # 不可变模型 + JSON

# 本地数据 / 加密
drift: ^2.x  + drift_flutter       # ORM 与迁移
sqlcipher: ^0.3.x                  # SQLite 静态加密
cryptography: ^2.x                 # AES-GCM / Argon2id / X25519 / HKDF
flutter_secure_storage: ^9.x       # Keychain / Keystore
uuid: ^4.x                         # id 生成

# 安全 / 隐私
local_auth: ^2.x                   # 指纹 / 面容
screen_protector: ^1.x             # FLAG_SECURE / 快照遮罩 (原生)

# 图表 / UI
fl_chart: ^0.68.x                  # 柱状/环形/折线/堆叠
flutter_svg: ^2.x                  # 线性图标 (去 emoji)
google_fonts: ^4.x                 # 衬线/黑体排版 (可选)

# 云 / 同步 / 网络
supabase_flutter: ^2.x             # BaaS (Postgres/Auth/Storage) — 零知识仅存密文
dio: ^5.x                          # HTTP (可选)
connectivity_plus: ^6.x            # WiFi 判断 (同步触发)

# 通知 / 诊断
flutter_local_notifications: ^17.x # CD-06 (P2, 后续)
sentry_flutter: ^8.x               # 崩溃监控 (关闭敏感字段采集, 可选)

# 开发
build_runner / drift_dev / freezed_annotation  # codegen
```

> React Native 替代映射：`zustand` + `@react-navigation` + `op-sqlite`(SQLCipher) + `expo-secure-store` + `expo-local-authentication` + `react-native-crypto`/`argon2` + `victory-native`/`react-native-svg` + `@supabase/supabase-js` + `react-native-privacy-snapshot`。

---

## 8. 共享知识（跨文件约定）

### 8.1 命名与结构约定

- 实体类 PascalCase；字段 camelCase（Dart）；DB 列 snake_case（drift 映射）；枚举小写键（如 `internal`）。
- 页面文件 `*_screen.dart`，组件 `*_mask.dart / *_group.dart`，服务 `* _service.dart`，Provider `*_provider.dart`。
- 需求编号在关键代码注释标注（如 `// LD-07 对象单选`），便于追溯 PRD。
- 时间统一 **ISO 8601 UTC 存储**，展示/日界/时段分桶按设备本地时区计算（§3.7）。

### 8.2 加密边界（强制）

- 记录内容字段（时长/心情/备注/亲密方式/对象/标签/时间点）→ 打包为 `payloadCiphertext`（AES-256-GCM，随机 12B nonce，AAD = `record_id:sync_version`）。
- 明文仅保留同步/路由元数据：`id/cloud_id/owner_id/space_id/visibility/created_at/updated_at/device_id/sync_version/is_deleted/nonce`。
- DEK 与 DBKey 存 Keystore；密码/恢复码只 wrap DEK，改密码不换 DEK。
- 服务端零知识：任何云端接口不得接收明文 DEK、明文记录内容。

### 8.3 错误码（统一枚举）

| 码 | 含义 | 码 | 含义 |
| --- | --- | --- | --- |
| `AUTH_BIOMETRIC_FAIL` | 生物识别失败 | `SYNC_CONFLICT` | 并发冲突（保留副本） |
| `AUTH_PASSWORD_WRONG` | 密码错误 | `SYNC_NETWORK` | 网络失败（重试队列） |
| `AUTH_LOCKED` | 临时锁定中 | `CRYPT_KEY_MISSING` | DEK 缺失（需恢复码） |
| `AUTH_RECOVERY_INVALID` | 恢复码错误 | `CRYPT_DECRYPT_FAIL` | 解密失败（密钥/数据损坏） |
| `AUTH_NO_BIOMETRIC` | 无生物识别硬件 | `DB_MIGRATE_FAIL` | 迁移失败 |

API/服务响应统一 `{code, data, message}`（云接口），本地服务返回 Result 封装。

### 8.4 同步字段约定

- `sync_version` 起始 0，每次本地修改 +1；`updated_at` 为客户端时间（需防时钟漂移，可取 `max(本地, 服务端时间)`）。
- `is_deleted=true` 即 tombstone，禁止物理删除直到保留期清理。
- 冲突副本 id 形如 `<origin_id>::conflict::<device_id>::<timestamp>`。
- `cloud_id` 为云端主键映射，空表示尚未上传。

### 8.5 预留字段默认值（v1 行为不变红线）

| 字段 | v1 默认值 |
| --- | --- |
| `owner_id` | 首装生成并持久化的本地 `user_id` |
| `participant_ids` | `[]` |
| `space_id` | `null` |
| `visibility` | `private` |
| `share_relation` | 建表，零数据写入 |
| `is_deleted` | `false` |

---

## 9. 待明确事项（需产品/用户拍板）

| # | 问题 | 架构当前默认 | 影响 |
| --- | --- | --- | --- |
| A1 | **恢复码形态**：PRD 写 12–16 位，但 E2EE 包装主密钥需高熵；是否改为高熵恢复短语（≥90bit）？ | 建议高熵恢复短语 | 影响 `recovery_code.dart` 与找回/新设备恢复安全强度 |
| A2 | **最终视觉风格**：v2 四套选哪套？是否做运行时主题切换？ | 架构支持切换，默认待定 | 影响 `theme/presets` 落地范围 |
| A3 | Q1 对象单选/多选 | 单选（多人留 GEN-04） | 影响 LD-07 控件与 ST 口径 |
| A4 | Q4 云备份账号形态 | 无账号设备密钥优先 | 影响 `auth_adapter.dart` 与成本 |
| A5 | Q5 隐私模式退出是否二次验证 + 倒数日是否隐藏 | 退出不验证；倒数日 `isPrivate` 可标记 | 影响 PS-04 交互与遮罩范围 |
| A6 | Q6 标签上限（默认 30）+ ST-07 指标范围 | 上限 30；ST-07 首期星期偏好+平均时长 | 影响 LD-08 约束与 R03 排期 |
| A7 | Q7 多设备同步是否确认放后续迭代 | 是，v1 仅字段+规则 | 影响 R02 排期与效果图范围 |
| A8 | **Tombstone 保留期**：软删除记录保留多久后物理清理？ | 建议 30 天（敏感数据可永久保留） | 影响 `tombstone_manager.dart` 与隐私 |
| A9 | **明文时间戳泄露**：`updated_at` 明文使服务端可推断活动规律，是否做时间桶模糊化？ | 当前明文精确（保证 LWW 精度） | 隐私 vs 同步精度取舍 |
| A10 | **正式 App 框架**：Flutter 主选是否确认？若团队坚持复用 React 原型则切 RN | 推荐 Flutter | 影响全部文件路径与包清单 |
| A11 | **云服务商**：Supabase 兼容 BaaS vs 自建 vs WorkBuddy 云服务底座 | Supabase 兼容 BaaS | 影响 `cloud_client.dart` 与部署 |

---

*架构文档结束 · 与 PRD / PRD-v2 / PRD-v3 配套使用 · 供工程师实现与效果图制作参考*
