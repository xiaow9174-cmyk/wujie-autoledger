# CLAUDE_DEV_LOG.md — AutoLedger 开发日志

> 本文件由 **Claude Code** 维护。并行 Codex 请用 `CODEX_DEV_LOG.md`，勿互相覆盖。
> 规则：完成一块，记录一块。接力状态见 `CLAUDE_DEV_HANDOFF.md`。
> 长期权威上下文仍是 `PROJECT_CONTEXT.md`。

---

### 时间
2026-09-23 20:20

### 当前阶段
阶段 0：整理 / 固化 0.2.1 诊断基础（基线确认）

### 完成内容
- 完整阅读 `AGENTS.md`、`PROJECT_CONTEXT.md`（第 1–23 节全部）
- `git status` / `git log` 全貌确认
- 用现有测试与构建验证 0.2.1 未提交修改的安全性与完整性
- 建立 `docs/development/` 开发日志与 HANDOFF

### 已验证的工作区状态
`git log` HEAD = `9afc583 docs: record full v1-to-v4 migration verification`（分支 main，无远程）。

未提交修改分两类，**全部是 0.2.1 诊断阶段的成果，不是垃圾**：

**已跟踪文件的修改（9 个）**
- `AGENTS.md` / `PROJECT_CONTEXT.md` / `docs/真机验收.md` —— 文档同步（mtime 17:59–18:00，早于本轮开发）
- `app/build.gradle.kts` —— versionCode 2→3、versionName 0.2.0→0.2.1、加 `testInstrumentationRunner`
- `notification/WeChatNotificationListenerService.kt` —— 接线 `NotificationProcessor`
- `data/local/DebugNotificationDao.kt` / `ui/debug/DebugLogViewModel.kt` —— 诊断计数（区分系统事件与微信原文）
- `ui/home/HomeScreen.kt` —— 不再把授权状态直接宣称为正在接收；系统事件不计入微信原文条数
- `ui/settings/SettingsScreen.kt` —— 版本文案 0.2.1 通知诊断版

**新增文件（6 项）**
- `notification/NotificationProcessor.kt` —— **核心**：日志与记账各自 try/catch 保护
- `test/.../NotificationProcessorTest.kt` —— 10 个单元测试
- `androidTest/.../NotificationPipelineInstrumentation.kt` —— 独立测试 APK，走真实 Room
- `docs/research/` —— 竞品研究报告（上一阶段产物）
- `docs/verification/2026-09-23/` —— 0.2.1 验证记录
- `samples/2026-09-23-real-device-listener-only.txt` —— OPPO 真机仅连接事件的样本

### 架构决策
**0.2.1 的 `NotificationProcessor` 设计是对的，本轮不重构它，只固化。**

它把三条链路显式隔离，任一失败不吞掉其它：
1. `record`（通知原文日志）
2. `save`（记账）
3. `event`（诊断事件）

并用 `reportFailure` 把异常上报到 logcat。**这正是阶段 0 要求的「日志/解析/记账之间已经尽可能隔离」。**
`NotificationProcessorTest` 10 个用例已覆盖这条隔离语义，无需为「代码更漂亮」重写。

### 为什么这样做
`PROJECT_CONTEXT` 第 23 节记录了旧版缺陷：**记账路径排在原文日志之前，保存/分类失败会把通知日志一起跳过**，
导致 OPPO 真机只留下连接事件、失去定位证据。0.2.1 已修掉。
本轮先固化这个修复，再在其上做 P0 扩展，避免基线不稳。

### 参考了哪个研究结论
`docs/research/SmartLedger与Seamless参考研究.md` 第 25.1 节：
「真机验收前不做大规模重构，只做取证 + 诚实展示」。本阶段严格遵守。

### 明确没有照搬什么
- 没有照搬 SmartLedger 的五层保活（前台服务 + WorkManager + AlarmManager + 双 Receiver）
- 没有照搬两项目的任何去重时间窗
- 没有引入 Hilt、没有引入新依赖

### Migration
不涉及。数据库仍为 **v4**，本轮无 schema 变化。

### Tests
命令：`.\gradlew.bat testDebugUnitTest`
结果：**51 个测试，0 失败，0 跳过**（TransactionClassifier 7 / TransactionRepository 14 /
NotificationProcessor 10 / PaymentNotificationParser 12 / BillsSummary 3 / StatsSummary 3 / MoneyFormat 2）

命令：`.\gradlew.bat assembleDebug`
结果：成功。APK SHA256 `BA00D424680F4731A1F044E394A44B43630F246A599B9EE7AEB56B14B2E4BAF6`，
与 `PROJECT_CONTEXT` 第 5 节完全一致，说明 0.2.1 产物可复现。

### 模拟器验证
本阶段未做。

### 已知限制
- `docs/research/` 属上一阶段研究产物，本轮一并固化进版本库以便后续 Agent 查阅
- `AGENTS.md` / `PROJECT_CONTEXT.md` / `docs/真机验收.md` 的修改是 0.2.1 阶段的文档同步，早于本轮开发

### 真机待验证
- OPPO Reno 10 是否真正收到微信通知回调（0.2.1 诊断版的核心目的）
- `[N条]` 语义、`flags`/`group`/`groupKey` 实际取值

### Git commit
`1c933ab docs: add competitor research on SmartLedger and Seamless`
`10c8734 feat: isolate notification logging from accounting failures`

### 下一步
进入 P0-2：NotificationData 诊断字段扩展

---

### 时间
2026-09-23 20:30

### 当前阶段
**P0-1 ~ P0-3 完成**：0.2.1 诊断基础固化 → Room schema 导出 → 通知诊断字段 → NotificationNormalizer
（版本 0.2.1 → **0.3.0**，数据库 v4 → **v5**）

### 完成内容

**1. 固化 0.2.1 基线（两个提交）**
- `1c933ab docs: add competitor research on SmartLedger and Seamless`
- `10c8734 feat: isolate notification logging from accounting failures`
- 提交前确认：51 测试全绿、`assembleDebug` 成功、APK SHA256 与 PROJECT_CONTEXT 第 5 节完全一致
  （`BA00D424...E4BAF6`，说明 0.2.1 产物可复现）
- `app/build/`、`local.properties` 未被带进版本库

**2. 打开 Room schema 导出（基础设施）**
- `app/build.gradle.kts`：顶层 `ksp { arg("room.schemaLocation", "$projectDir/schemas") }`，
  `android.sourceSets.androidTest.assets.srcDir("$projectDir/schemas")`，`buildConfig = true`
- `AppDatabase`：`exportSchema = false` → **`true`**，抽出 `MIGRATIONS` 数组
- 新增依赖：`androidx.room:room-testing`、`androidx.test:runner`、`androidx.test.ext:junit`
- `testInstrumentationRunner` 从自定义的 `NotificationPipelineInstrumentation`
  改为标准的 `androidx.test.runner.AndroidJUnitRunner`
- **产出 `app/schemas/.../4.json` 与 `5.json`**，历史迁移从此可以自动化测试

**3. `NotificationData` 诊断字段（P0-2）**
新增：`flags` / `group` / `groupKey` / `channelId` / `summaryText` / `infoText`，
派生属性 `isGroupSummary`（`flags and 0x200`）。
模型保持**纯 Kotlin**：`FLAG_GROUP_SUMMARY` 写字面量而不是引 Android 常量，
这样 JVM 单测能直接构造，不需要 Robolectric。
`NotificationExtractor` 同步提取；`channelId` 走 `Notification.getChannelId()`（minSdk 26，无需版本分支）。

**4. `NotificationNormalizer` + `NormalizedNotification`（P0-3）**
独立层，只做四件事：全角数字/冒号转半角、`￥`→`¥`、空白压缩、剥 `[N条]` 前缀并把 N 记进
`aggregatedCount`。正文合并采用「互含去重保留更长者」，因为 `text` 与 `bigText` 常一个是截断版。

**5. 持久化诊断证据（P0-2 收尾）**
- `DebugNotificationEntity` 新增 9 列：`flags` / `isGroupSummary` / `notificationGroup` /
  `groupKey` / `channelId` / `summaryText` / `infoText` / `formattedText` / `aggregatedCount`
- **`MIGRATION_4_5`**：9 条 `ALTER TABLE ADD COLUMN`，`flags` 与 `isGroupSummary` 带 `DEFAULT 0`
- `DebugLogRepository.record()` 改收 `NormalizedNotification`，同时留下「通知栏原文」与「解析器看到的正文」
- `NotificationProcessor` 接入归一化，并在**不记录内容**的诊断行里加入**结构性元数据**：
  `flags=0x…；聚合摘要=…；groupKey=有/无；channelId=…`

**6. 迁移测试（P0-9）**
新增 `app/src/androidTest/.../MigrationTest.kt`，3 个用例：
- `migrate4To5KeepsExistingRowsAndAddsDiagnosticColumns`
- `migrate4To5LeavesTransactionDataUntouched`
- `migrateFrom1To5WorksInOneRun`

**7. 导出文本可测化**
把导出格式化从 `DebugLogViewModel` 抽到纯函数 `DebugLogExport`，并加 5 个单元测试。
理由：这段文本是真机取证**唯一的回传载体**，缺一个字段就要再麻烦测试者跑一次，
必须被测试固定住而不是靠人工跑一遍看看。

**8. 调试日志界面**
- 明细区新增全部结构字段，且**排在正文之前**（结构问题不该被埋在长正文后面）
- 折叠状态给聚合摘要加「聚合摘要」标签，不展开就能筛出相关条目
- 导出文本与设置页版本号都改为读 `BuildConfig`，不再硬编码

### 修改文件
新增：
- `data/model/NormalizedNotification.kt`
- `notification/NotificationNormalizer.kt`
- `ui/debug/DebugLogExport.kt`
- `test/.../NotificationNormalizerTest.kt`（12 用例）
- `test/.../ui/debug/DebugLogExportTest.kt`（5 用例）
- `androidTest/.../NotificationPipelineTest.kt`（3 用例，替代原自定义 Instrumentation）
- `androidTest/.../data/local/MigrationTest.kt`（3 用例）
- `app/schemas/com.autoledger.data.local.AppDatabase/{4,5}.json`

修改：
- `data/model/NotificationData.kt`、`notification/NotificationExtractor.kt`
- `notification/NotificationProcessor.kt`
- `data/local/DebugNotificationEntity.kt`、`AppDatabase.kt`
- `data/repository/DebugLogRepository.kt`
- `ui/debug/DebugLogViewModel.kt`、`ui/debug/DebugLogScreen.kt`
- `ui/settings/SettingsScreen.kt`、`app/build.gradle.kts`、`gradle/libs.versions.toml`
- 3 处测试构造点（`NotificationProcessorTest` / `TransactionRepositoryTest` / `PaymentNotificationParserTest`）

删除：
- `androidTest/.../NotificationPipelineInstrumentation.kt`（改为标准 JUnit 测试类）

### 架构决策

**决策 1：诊断字段分三类，解析器只读业务字段。**
业务字段（title/text/bigText/textLines/subText/summaryText/infoText）供解析器读；
诊断字段（flags/group/groupKey/channelId）解析器**一律不读**，只用于取证。
这样「为了采证据」不会顺带改变任何一笔账的结果。

**决策 2：`[N条]` 只记录不解释。**
`aggregatedCount` 只是把文本里已有的 N 存下来，**不据此推断有几笔交易**。
N 的语义（未读数 vs 交易聚合数）两参考项目都没解决，仍需真实样本。

**决策 3：归一化不做 `＄`→`¥`。**
SmartLedger 的 `normalizeNotificationText` 把 `＄` 映射成 `¥`，那会把美元金额静默变成人民币。
金额错了比不识别更糟，所以只统一 `￥`→`¥`，并写了测试固定住。

**决策 4：导出格式化抽成纯函数。**
`DebugLogExport.format()` 不依赖 Android 与 ViewModel，可在 JVM 上逐字段断言。

**决策 5：`MigrationTestHelper` 替代部分人工验证。**
`runMigrationsAndValidate` 会拿迁移后的实际 schema 与 Room 依据实体生成的预期 schema
**逐列逐索引比对**，默认值不一致也失败——正是历史上踩过的 `userConfirmed DEFAULT 0` 那个坑。

### 为什么这样做
OPPO 真机那次只留下一条连接事件，无法判断是系统没投递还是应用自己丢了。
所以本轮优先做的是**让下一次真机一定能看见足够证据**：结构字段入库、导出文本可读、
日志与记账互相隔离。这些都是「不依赖真机就能完成」的部分。

### 参考了哪个研究结论
- 报告第 7.4 节「一个新发现的 AutoLedger 采集盲区」→ 直接促成诊断字段与 v5 迁移
- 报告第 7.5 节第一步「现在就做，不依赖 N 的语义：取证与归一化」→ 本轮实现范围
- 报告第 25.1 节铁律「真机验收前不做重构，只做取证 + 诚实展示」→ 严格遵守
- 报告第 19 章第 07/10 项（`[N条]` 归一化、聚合判定双判据）

### 明确没有照搬什么
- **没有**照搬 SmartLedger 的 `＄`→`¥` 映射（理由见决策 3）
- **没有**照搬它的「同包 5 分钟任意子通知回退」补全（会安错金额）
- **没有**做任何 `[N条]` → N 笔交易的推断
- **没有**引入时间窗去重（仍是严格 fingerprint 唯一索引）
- **没有**引入 Hilt 或任何保活组件

### Migration
| 项 | 值 |
|---|---|
| old version | 4 |
| new version | **5** |
| schema change | `debug_notification` 新增 9 列（flags、isGroupSummary、notificationGroup、groupKey、channelId、summaryText、infoText、formattedText、aggregatedCount） |
| migration test | `MigrationTest` 3 用例（4→5 数据保留、交易表不受影响、1→5 完整链） |
| 人工验证 | 从基线提交 `10c8734` 用 worktree 构建 v4 APK → 装到模拟器建库（`user_version=4`）→ 覆盖安装 0.3.0 → `user_version=5`、9 列齐全、`AndroidRuntime` 无输出、进程存活；验证后已移除 worktree |

`v1` 的 schema 文件不存在（当年 `exportSchema=false`），所以 `createDatabase(name, 1)` 拿不到 `1.json`。
`migrateFrom1To5WorksInOneRun` 改用原始 `SQLiteDatabase` 手工建 v1 库
（v1→v4 期间 `debug_notification` 结构未变，DDL 即当前实体减去 v5 新增列）。
`runMigrationsAndValidate` 只依赖**目标**版本 schema 做校验，不依赖源版本，所以链路仍被真实覆盖。

### Tests
| 命令 | 结果 |
|---|---|
| `.\gradlew.bat testDebugUnitTest` | **71 个测试，0 失败，0 跳过** |
| `.\gradlew.bat connectedDebugAndroidTest` | **6 个测试，0 失败**（3 管线 + 3 迁移） |
| `.\gradlew.bat assembleDebug` | 成功，零 error 零 warning |

JVM 测试分布：
| 测试类 | 数量 |
|---|---|
| TransactionClassifierTest | 7 |
| TransactionRepositoryTest | 14 |
| **NotificationNormalizerTest** | **12（新增）** |
| NotificationProcessorTest | 10（+2 新增） |
| PaymentNotificationParserTest | 12 |
| **DebugLogExportTest** | **5（新增）** |
| BillsSummaryTest | 3 |
| StatsSummaryTest | 3 |
| MoneyFormatTest | 2 |

### 模拟器验证
- AVD `autoledger_test`（Pixel 6 / Android 14）启动成功
- `connectedDebugAndroidTest` 6/6 通过（这是本轮新建立的能力：迁移可自动测）
- **真实覆盖安装升级**：v4 APK 建库 → 覆盖装 0.3.0 → `user_version` 4→5、9 个新列齐全、无崩溃、进程存活
- 最终 APK 冷启动无 `AndroidRuntime` 错误

### 已知限制
- **仍未验证**：真实微信通知走完整链路（模拟器产生不了 `com.tencent.mm` 的通知）
- 新增的结构字段在真机上的**实际取值**全部未知，这正是下一次真机要采的东西
- 手动记账、搜索、统计增强、待确认持久化、ParseResult、ParserRegistry 尚未开始（P0-4 起）

### 真机待验证
1. `flags` / `FLAG_GROUP_SUMMARY` 真实取值 —— **本轮起可采**
2. `[N条]` 的 N 到底是多少、是否随连续支付变化 —— **本轮起可采**
3. `groupKey` / `notification.group` / `channelId` 真实取值 —— **本轮起可采**
4. OPPO 上普通微信通知是否进入 `onNotificationPosted`
5. `notificationId` 在连续支付间是否恒定

### Git commit
待执行

### 下一步
1. 提交本阶段
2. **P0-4/5**：`TransactionType` + `ParseResult`（Success / NeedsReview / Ignore / Unknown）
   + `ParserRegistry` + `WeChatParser`
3. **P0-6**：待确认交易落 Room（`pending_transactions`，Migration v5→v6）
4. **P0-7**：`DedupEngine` 框架（L1 严格指纹启用，L2–L4 只建模）
5. **P0-8**：隐私日志门控（release 不打 PII）

---

### 时间
2026-09-23 21:05

### 当前阶段
**P0-4 / P0-5 完成**：Parser 架构模块化 + 统一 ParseResult

### 完成内容

**1. `TransactionType`（`data/model/TransactionType.kt`）**
`EXPENSE` / `INCOME` / `REFUND` / `TRANSFER`。
KDoc 写明边界：**能存 ≠ 能自动识别**——只有 `EXPENSE` 有真实样本，其余三个是数据模型预留，
当前没有任何解析器会产出它们。

**2. `ParseResult`（`notification/ParseResult.kt`）**
sealed interface，四个分支：`Success` / `NeedsReview` / `Ignore` / `Unknown`。
每个分支都带 `parserId` / `parserVersion` / `reason`。
`NeedsReview` 的 `amount` 与 `transactionType` **可空**——读不出就不填，不猜。
`Unknown` 与 `Ignore` 的区别：前者是「值得研究但当前判不了」，后者是「明确不是交易」。
`ParseConfidence` 三档：`HIGH` / `MEDIUM` / `LOW`。

**3. `PaymentParser` 接口 + `ParserRegistry` + `WeChatParser`**
- `PaymentParser`：`id` / `version` / `handles(packageName)` / `parse(NormalizedNotification)`
- `ParserRegistry`：按包名分派，**加渠道只改两处**（写一个实现 + 注册一行）
- `WeChatParser`：把原 `PaymentNotificationParser` 的逻辑搬过来，改吃归一化结果
- 未注册来源落到 `ParseResult.Unknown`，不被静默丢掉
- 删除 `PaymentNotificationParser.kt` / `TransactionCandidate.kt`（被取代）

**4. `NotificationProcessor` 改为按 `ParseResult` 分派**
四个分支各有不同的诊断与后续动作。`Ignore` **刻意不写诊断事件**：
给每条聊天消息都写一条会把 300 条的日志上限冲掉，而「收到了一条不是交易的通知」这件事
上面的接收记录已经覆盖了。

**5. 来源判断统一到注册表**
删掉 `WeChatNotificationListenerService.PAYMENT_SOURCE_PACKAGES`，
改用 `registry.parserFor(packageName) == null → return`。
**两份包名列表迟早会不一致，而那种不一致会表现为「某个渠道永远不记账」这种难查的问题。**

**6. `SaveOutcome` 三态取代布尔**
`SAVED` / `DUPLICATE` / `UNSUPPORTED_TYPE`。
`transactions` 表还没有类型列，所以遇到非 `EXPENSE` 明确拒绝——
**与其把一笔收入按支出静默记下来，不如明确拒绝：账错了比账少了更难发现。**

### 修改文件
新增：`data/model/TransactionType.kt`、`notification/ParseResult.kt`、`notification/PaymentParser.kt`、
`notification/ParserRegistry.kt`、`notification/WeChatParser.kt`、
`test/.../WeChatParserTest.kt`（15 用例）、`test/.../ParserRegistryTest.kt`（6 用例）

修改：`notification/NotificationProcessor.kt`、`notification/PaymentHint.kt`、
`notification/WeChatNotificationListenerService.kt`、`data/repository/TransactionRepository.kt`、
`test/.../TransactionRepositoryTest.kt`、`test/.../NotificationProcessorTest.kt`、
`androidTest/.../NotificationPipelineTest.kt`

删除：`notification/PaymentNotificationParser.kt`、`data/model/TransactionCandidate.kt`、
`test/.../PaymentNotificationParserTest.kt`

### 架构决策

**决策 1：用 sealed `ParseResult` 取代「返回 null 表示失败」。**
返回 null 的问题是所有失败长得一样：格式不认识、不是支付、营销噪声、字段缺失全变成同一个 null，
于是既没法给用户解释，也没法积累未知样本。分成四类之后每类的后续动作都不同。

**决策 2：解析结果不携带通知原文。**
调用方本来就持有 `NormalizedNotification`，把正文塞进每个分支只会让同一份文本在内存里出现多份。
原文的引用由调用方与持久层负责。

**决策 3：`Unknown` ≠ `Ignore`。**
`Unknown`（微信支付会话但格式没验证过）要保留原文供研究；`Ignore`（别的聊天）不用。
这个区分是后续「未知通知学习闭环」的基础。

**决策 4：来源判断只看注册表，不维护第二份包名列表。**

### 为什么这样做
研究报告第 8.2 节给出的演进方向是 `NotificationNormalizer → ParserRegistry → 各渠道 Parser →
统一 ParseResult`。本轮把这条链走通，但**没有假装实现支付宝或银行解析器**——
没有真实样本就不写规则，只把接口和注册机制建好。

### 参考了哪个研究结论
- 报告第 8 章「Parser 架构比较」与第 8.2 节演进方案
- 报告第 11.2/11.3 节（`ParseResult` 设计建议、`NeedsReview` 字段）
- 报告第 22 章「不建议学习的设计」第 11 条：Seamless 方向未知默认 EXPENSE —— 本轮明确不这样做
- 报告第 19 章第 11 项：`hasStrongPaymentSignal` 的「必须带确认动词」原则

### 明确没有照搬什么
- **没有**照搬 Seamless 的「方向未知默认 EXPENSE」
- **没有**假装实现支付宝 / 银行 Parser（无样本）
- **没有**照搬 SmartLedger 的「单文件全渠道正则表」
- **没有**在 Parser 里直接返回 Room 实体（Seamless 的做法）

### Migration
不涉及。数据库仍为 **v5**。

### Tests
| 命令 | 结果 |
|---|---|
| `.\gradlew.bat testDebugUnitTest` | **80 通过 / 0 失败**（+9：WeChatParser 15、ParserRegistry 6，减去删掉的 PaymentNotificationParser 12） |
| `.\gradlew.bat connectedDebugAndroidTest` | **6 通过 / 0 失败** |
| `.\gradlew.bat assembleDebug` | 成功，零 error 零 warning |

### 本阶段抓到两个真 bug（都由测试发现）
1. **调试模式关闭时不再记账。** 我在 `when (result)` 前加了 `if (!settings.debugModeEnabled) return`，
   等于让调试开关控制了记账——这正是 PROJECT_CONTEXT 第 15 节明确修过的老问题，被我重新引入。
   `debugDisabledStillSavesWithoutRecordingContent` 抓到了。已改为：**记账与调试模式无关**，
   只有日志与诊断受它控制。
2. **金额正则会把 `¥1,234.56` 读成 `234.56`。** 原正则 `已支付¥(\d+\.\d{2})` 没有边界断言，
   会在千分位数字里匹配出一个子串。**读错金额比读不出金额糟得多。**
   已加 `(?<![\d,])(\d+\.\d{2})(?!\d)`，并加了 `refusesThousandsSeparatorsInsteadOfGuessing` 固定住。

### 模拟器验证
`connectedDebugAndroidTest` 在 AVD `autoledger_test` 上 6/6 通过（3 通知管线 + 3 迁移）。

### 已知限制
- 只有微信一个渠道；支付宝 / 银行的接口已就位但**没有实现**
- `NeedsReview` 已经会产出，但**还没有落库**（P0-6 待做），当前只写诊断事件
- `UNSUPPORTED_TYPE` 路径依赖 `transactions` 缺类型列，加了类型列后应消失

### 真机待验证
同前：`flags` / `[N条]` / `groupKey` / `channelId` 实际取值、微信通知是否真正回调。

### Git commit
待执行（本阶段）

### 下一步
**P0-6**：`NeedsReview` 落 Room（`pending_transactions` 表，Migration v5→v6，含 transactionType 列）

---

### 时间
2026-09-23 21:40

### 当前阶段
**P0-6 完成**：待确认交易落 Room（版本 0.3.0 → **0.4.0**，数据库 v5 → **v6**）

### 完成内容

**1. `PendingTransactionEntity` + `PendingTransactionDao`（新表 `pending_transactions`）**
字段含 `amount` / `transactionType` / `merchant`（**都可为 null——读不出就不猜**）、
`reason`（中文说明，给用户看「为什么需要确认」）、`parserId` / `parserVersion`、来源信息、通知原文。
`fingerprint` 唯一索引：同一条通知的重复投递只留一条待确认。

**2. `transactions.transactionType` 列**
`TransactionEntity` 加类型列，迁移时老行一律 `EXPENSE`——加这列之前能入账的只有支出。

**3. `MIGRATION_5_6`**
一条 ALTER（带 `DEFAULT 'EXPENSE'`）+ 建表 + 两个索引。

**4. 仓库层**
`savePending` / `observePending` / `observePendingCount` / `confirmPending` / `ignorePending` / `clearPending`。
`confirmPending` 在**同一个事务**里写入账单并删除待确认：中途失败会留下「既在待确认、又已在账单里」
的重复记录。转正沿用待确认那一行的 fingerprint，避免同一条通知被记第二遍。

**5. `NotificationProcessor`**
`NeedsReview` → `savePending`，**不进正式账单、不进统计**。

**6. 界面**
- 新增 `PendingScreen`：列出待确认项，显示「需要确认：<原因>」与通知原文，可「确认入账」或「忽略」
- 确认对话框：金额（**留空不预填猜测值**）、四个交易类型、商户可选、展示通知原文
- 首页新增「待确认账单」卡片，显示计数并进入待确认页
- 导航新增 `Routes.PENDING`

### 修改文件
新增：`data/local/PendingTransactionEntity.kt`、`data/local/PendingTransactionDao.kt`、
`ui/bills/PendingScreen.kt`、`androidTest/.../PendingTransactionPersistenceTest.kt`、
`docs/verification/2026-09-23-pending/`（3 张截图 + 验证记录）

修改：`data/local/AppDatabase.kt`（v6 + MIGRATION_5_6）、`data/local/TransactionEntity.kt`、
`data/local/CategoryConverters.kt`、`data/repository/TransactionRepository.kt`、
`notification/NotificationProcessor.kt`、`notification/WeChatNotificationListenerService.kt`、
`AutoLedgerApp.kt`、`ui/bills/BillsViewModel.kt`、`ui/home/HomeViewModel.kt`、
`ui/home/HomeScreen.kt`、`ui/navigation/AutoLedgerNavHost.kt`、
`androidTest/.../MigrationTest.kt`、`androidTest/.../NotificationPipelineTest.kt`、
`app/build.gradle.kts`（0.4.0 / versionCode 5）

### 架构决策

**决策 1：待确认必须落库，不复用 `transactions` 表。**
「这是不是一笔交易」与「交易确定但分类没确认」是两件事。后者在 `transactions` 表里由
`userConfirmed` / `categoryOrigin` 表达；前者是这笔账**根本还不该进统计**。
混成一个 boolean 会让「待确认金额」这类统计无从计算。

**决策 2：确认或忽略后这一行就删掉。**
表里只留未处理项。「忽略过什么」的审计信息在调试日志里，不用把已决项长期堆着。

**决策 3：金额与方向都可以是 NULL。**
读不出就存 NULL，界面上如实显示「金额未读出」。**不填猜测值**——
用户看到 `¥12.00` 会以为系统读到了，而那是编的。

**决策 4：非支出的自动交易仍然被拒绝。**
表里已有类型列，但统计（账单页 / 统计页）还把所有行当支出累加。
让一笔收入进来会静默把收入算成支出，所以在汇总按类型分开之前，`saveNonExpense` 明确拒绝。

### 参考了哪个研究结论
- 报告第 11.2 / 11.3 节：SmartLedger `PendingConfirmStore` 是纯内存 `ConcurrentHashMap`（上限 20），
  **进程死即丢**；结论是「AutoLedger 的待确认必须落 Room」——本轮直接落实
- 报告第 22 章第 8 条：把内存待确认列为「不建议学习的设计」
- 报告第 19 章第 18 项：确认页应展示通知原文、可改多字段、后台禁弹要有降级
- 报告第 25.2 节 0.3 阶段路线

### 明确没有照搬什么
- **没有**照搬内存暂存（这是本阶段存在的主要理由）
- **没有**照搬 SmartLedger「用户确认后仍走静默去重合并」——AutoLedger 的转正是新写一条账单
- **没有**用悬浮窗（`SYSTEM_ALERT_WINDOW`）做确认入口，只在 App 内
- **没有**在界面上预填一个猜测金额

### Migration
| 项 | 值 |
|---|---|
| old → new | **5 → 6** |
| schema change | `transactions` 加 `transactionType TEXT NOT NULL DEFAULT 'EXPENSE'`；新建 `pending_transactions` 表 + 2 个索引 |
| migration test | `MigrationTest.migrate5To6AddsTypeColumnAndPendingTable`、`migrateFrom1To6WorksInOneRun` |
| 人工验证 | 从 `bcfd299` worktree 构建 v5 APK → 建库并写入一条账单 → 覆盖装 0.4.0 → `user_version` 5→6、老账单保留且类型为 EXPENSE、新表存在、无崩溃 |

### Tests
| 命令 | 结果 |
|---|---|
| `.\gradlew.bat testDebugUnitTest` | **93 通过 / 0 失败**（+13：仓库待确认 11、处理器 NeedsReview 2） |
| `.\gradlew.bat connectedDebugAndroidTest` | **10 通过 / 0 失败**（+4：迁移 5→6 与 1→6、待确认持久化 2） |
| `.\gradlew.bat assembleDebug` | 成功，零 error 零 warning |

`PendingTransactionPersistenceTest` 用**文件数据库**而不是内存库：
「关库再开库后待确认仍在」这件事内存库测不出来——关掉就什么都没了，等于没测。

### 模拟器验证
- `connectedDebugAndroidTest` 10/10 通过
- 真实覆盖安装 v5 → v6 通过（见 Migration 行）
- 界面截图 3 张，见 `docs/verification/2026-09-23-pending/`
- 首页待确认卡片布局问题（按钮被挤成两行）已修

### 已知限制
- **待确认只由 `NeedsReview` 产生**，而当前唯一的 `WeChatParser` 只产出 `Success` 与 `Unknown`，
  所以真机上暂时不会有待确认项——等接入输出 `NeedsReview` 的规则（例如金额截断检测）才会有
- 确认对话框暂不支持直接选分类（转正后在账单页分类）；`confirmPending` 的分类参数已实现且有用例
- `pending_transactions` 没有「已忽略」的留痕，只有调试日志

### 真机待验证
同前，另加：
- 真机上出现待确认项后，确认入账能否正确落库（逻辑有单测，端到端未验）

### Git commit
待执行

### 下一步
**P0-8**：隐私日志门控（release 不打 PII）+ 诊断事件类型枚举。
之后 P0-7 `DedupEngine` 框架，再进 P1（手动记账 / 搜索 / 统计增强 / Unknown 闭环）。

---

### 时间
2026-09-23 22:05

### 当前阶段
**P0-8 完成**：隐私日志门控 + 诊断事件类型枚举

### 完成内容

**1. 先做审计，再改代码。**
全项目 `grep -rn "Log\.[dwiev]("` 只有 **6 处**，全部是服务连接/断开与失败提示，
**没有任何一处打印通知正文、金额、商户或 extras**。通知内容的落点是有意设计的——
只进本机数据库 `debug_notification`，且要用户开着调试模式才写。

**所以这一阶段做的不是「修泄漏」，而是把这条性质固化成代码约束**，让后来的改动人不容易无意破坏。

**2. `diagnostics/LogPolicy.kt`**
| 内容 | Debug | Release |
|---|---|---|
| 事件名 / 解析器名 / 成功失败 / 错误码 | ✅ | ✅ |
| 异常类名 | ✅ | ✅ |
| 异常堆栈 | ✅ | ❌ |
| 通知正文 / 金额 / 商户 / extras | ❌（进本机数据库，不进 logcat） | ❌ |

**唯一残留的风险是异常堆栈**：`Log.w(TAG, "...", e)` 在 release 会打完整堆栈，而 Room / SQLite
的异常消息可能带绑定参数（可能是金额）。`LogPolicy.failure()` 在 release 只打异常类名。

**3. `diagnostics/DiagnosticEvent.kt`**
把散落在 `diagnostic("记账成功", ...)` 里的字符串字面量收敛成 15 个枚举值。
好处是**可统计**（「最近 7 天忽略了多少条」要按类型计数，字符串比较太脆）与**可审计**
（一眼看全应用会写出哪些事件，也就能判断每条是否可能带隐私信息）。
`title` 与原有文案**逐字相同**，所以历史日志与新日志对得上，现有测试不用改。

### 修改文件
新增：`diagnostics/LogPolicy.kt`、`diagnostics/DiagnosticEvent.kt`、
`test/.../diagnostics/DiagnosticEventTest.kt`（4 用例）
修改：`notification/NotificationProcessor.kt`、`notification/WeChatNotificationListenerService.kt`

### 架构决策

**决策 1：release 只打异常类名，不打堆栈。**
这是本阶段唯一实质性的行为改动。堆栈的价值主要在开发期定位；release 打它换来的是
「绑定参数可能进系统日志」这个风险，不划算。

**决策 2：诊断事件标题是契约，不是实现细节。**
它们写进数据库、显示给用户、出现在真机导出的日志里，测试与验证记录都按它们核对。
`DiagnosticEventTest` 把关键几条钉死，并断言标题里不出现「金额 / 商户 / 原文 / extras / 正文」
这类字段名——**标题只描述「发生了什么」，不描述「内容是什么」**。

### 参考了哪个研究结论
- 报告第 17 章「隐私和权限」：Seamless 的 `BuildConfig.DEBUG` 日志门控列为「应抄」，
  SmartLedger 的无条件 `Log.d` 打 PII 列为反面教材
- 报告第 19 章第 16 项「release 日志 DEBUG 门控」列为 P1
- 报告第 18 章阶段 18 建议的诊断事件类型清单（本阶段落地为枚举）

### 明确没有照搬什么
- 没有引入第三方日志库
- 没有把 logcat 变成第二份数据存储：**要留证据就写 `debug_notification` 表**，logcat 只描述事件

### Migration
不涉及。数据库仍为 **v6**。

### Tests
| 命令 | 结果 |
|---|---|
| `.\gradlew.bat testDebugUnitTest` | **97 通过 / 0 失败**（+4 诊断事件） |
| `.\gradlew.bat assembleDebug` | 成功，零 error 零 warning |

### 模拟器验证
本阶段无界面变化，未单独做模拟器验证。下一次真机/模拟器验证会覆盖到日志路径。

### 已知限制
- `LogPolicy` 是约定而非强制：Kotlin 无法阻止后来的人直接写 `Log.d`。
  真正的防线是代码评审与 `DiagnosticEventTest` 的「标题不含字段名」断言。
- 诊断事件计数尚无界面（P1-16 隐私 / 诊断中心）

### 真机待验证
同前，另加：release 构建下 logcat 是否真的只有结构性事件（需要一次 release 构建 + 真机观察）。

### Git commit
待执行

### 下一步
按优先级：**P0-7 DedupEngine 框架**（L1 严格指纹启用，L2–L4 只建模不启用），
然后进 P1（手动记账 / 搜索 / 统计增强 / Unknown 闭环 / 可解释分类 / 隐私中心）。

---

### 时间
2026-09-24 00:30

### 当前阶段
**0.5.0 数据层：类型感知汇总 + 手动记账入口 + v7 迁移**（版本 0.4.0 → 0.5.0，数据库 v6 → v7）

### 目标
手动记账要支持收入 / 退款 / 转账，前提是汇总不再把所有行当支出累加；退款关联与备注先备好列。

### 实际完成
- **MIGRATION_6_7**：`transactions` 加 `note TEXT`（可空）与 `relatedTransactionId INTEGER`（可空，退款预留）。
- **去掉 `SaveOutcome.UNSUPPORTED_TYPE`**：自动链路接受全部类型。分类建议只对 EXPENSE 计算——
  内置启发式（2–3 元→交通等）是支出场景的总结，套到收入/转账上就是瞎猜。
- **`saveManual()`**：手动记账入口。`userConfirmed = true`（用户输入 = 确认事实），
  指纹用 `manual|UUID`——两笔一模一样的手动账是两笔真实消费，不能被唯一索引吞掉。
- **BillsSummary 类型感知**：monthIncome/expense/refund/transfer + 结余 = 收入 − 支出 + 退款。
- **新增 `ui/report/ReportTotals.kt`**：`MonthTotals`（单月口径）+ `YearReport`（12 个月桶，空月为 EMPTY 不缺位）。
- **StatsSummary 按类型过滤**（默认 EXPENSE，参数化）。
- **TransactionDao**：`listInRange`（报表避免整表读取）、`amountsByTypeInRange`（给预算评估用，只取一列）。

### 统计口径（本阶段定义，测试固定）
收入 = INCOME；支出 = EXPENSE **毛支出**；退款单列；结余 = 收入 − 支出 + 退款；
TRANSFER 不进收支结余（自己转自己双向都算会虚增）。写进 `docs/development/PRODUCT_UI_PLAN.md`。

### 修改文件
`AppDatabase.kt`(v7)、`TransactionEntity.kt`(note/relatedTransactionId)、`TransactionDao.kt`、
`TransactionRepository.kt`、`NotificationProcessor.kt`、`DiagnosticEvent.kt`(删 TYPE_UNSUPPORTED)、
`BillsSummary.kt`、新增 `ui/report/ReportTotals.kt`、`StatsSummary.kt`、`app/build.gradle.kts`(0.5.0/vc6)

### 测试
`testDebugUnitTest`：**108 通过 / 0 失败**（+11：ReportTotals 4、手动记账 4、类型感知改造替代旧用例）。
`assembleDebug` + `compileDebugAndroidTestKotlin` 通过。`MigrationTest` 新增 6→7 用例，完整链改 1→7（需模拟器跑，下一阶段统一验证）。

### 参考了哪个研究结论
报告第 6.3/22 章第 26 条：Seamless 把通知原文塞进 `note` 污染用户备注——本项目的 note 只来自用户。
报告第 14.1 节：退款 `relatedTransactionId` 关联是差异化设计，本轮先把列预留好。

### 明确没有照搬什么
没有照搬 Seamless「方向未知默认 EXPENSE」；非支出分类建议直接不给，而不是猜。

### 下一步
导航重构（底栏 + 中央 +）→ 手动记账 UI → 明细页。

---

### 时间
2026-09-24 01:10

### 当前阶段
**0.5.0 导航产品化：明细 / 账单(月·年报) / 中央+ / 手动记账**

### 实际完成
- **底部导航重构**：明细 / 账单 / [+] / 统计 / 设置；中央 + 非 tab，直接进手动记账
  （`NavigationBarItem` 是 `RowScope` 扩展，自定义中间按钮踩坑一次）。
- **明细页 `LedgerScreen`**（替代原 HomeScreen + BillsScreen）：
  月份切换头、月收/支/结余卡（退款转账口径单独说明）、待确认 badge（count>0 才出现）、
  单行自动记账状态（正常几乎隐身）、按日分组（日期+星期+当日收/支）、
  行 = 分类图标 + 商户/备注 + 金额（类型着色，收入/退款带 + 号）+ 自动/手动标识；
  保留展开明细、编辑、删除、分类确认。原首页的调试卡片（flags/groupKey/最近捕获）全部移除。
- **手动记账 `AddTransactionScreen`**：支出/收入/退款/转账、金额（String→BigDecimal）、
  分类（仅支出）、日期时间选择器、商户/对象、备注。
- **月账单/年账单 `ReportScreen`**：月 = 汇总+较上月+分类占比条+支出 Top5+按日趋势（Canvas 柱图，零依赖）；
  年 = 年汇总+12 个月列表，点月跳转月账单。数据走 DAO 范围查询（`listInRange`），不整表加载。
- 删除 `ui/home`、`ui/bills`；Pending/Rules 迁移至 `ui/pending`、`ui/rules` 并共用 `LedgerViewModel`。
- 新依赖：material-icons-extended（BOM 管理版本）。

### 架构 / UI 决策
- **普通用户先看账，不看诊断**：首页只在「需要授权 / 开关未开」时显示警告行；
  调试能力完整保留在设置 → 调试日志，一条未删。
- **月报与预算共用「毛支出」口径**（EXPENSE 之和），退款独立行说明，不在图表里静默混算。
- 报表 ViewModel 用 `flatMapLatest` + 范围查询替代 observeAll 全量过滤。
- 分类建议仍只对 EXPENSE 计算（上一阶段决策的 UI 侧延续：手动收入/转账不猜分类）。

### Migration
不涉及（仍 v7）。

### Tests
`testDebugUnitTest`：**103 通过 / 0 失败**（BillsSummaryTest 5 例并入 ReportTotalsTest 语义覆盖）。
`assembleDebug` 成功。模拟器验证推迟到本阶段末统一做。

### 明确没有照搬什么
没有照搬鲨鱼记账等商业 App 的配色/品牌/素材；图表用自绘 Canvas，不引入图表库。

### 下一步
统计页改造（收入/支出切换）→ 设置页分区重组 → 微信转账 NeedsReview → 预算与预警。

---

### 时间
2026-09-24 01:35

### 当前阶段
**0.5.0 统计页改造 + 设置页分区重组**

### 实际完成
- 统计页（分析视角）：收入/支出切换、分类金额+笔数+占比条、每日趋势、
  分类确认状态分布（已确认/待确认/未分类——AutoLedger 的差异化视角）。
- 趋势图抽成公共 `DailyTrendChart`，报表页与统计页共用；`dailyTotals` 纯函数供两处复用。
- 设置页分区：自动记账（权限+开关+分类规则）/ 数据 / 调试与诊断 / 隐私；
  版本号读 BuildConfig。调试能力无删减，只换位置。

### Tests
`testDebugUnitTest` 103 通过 / 0 失败。Migration 不涉及。

### 下一步
微信转账通知 → NeedsReview。

---

### 时间
2026-09-24 01:55

### 当前阶段
**0.5.0 微信好友转账通知 → NeedsReview**

### 实际完成
- `WeChatParser` v2：正文锚定 `^[转账]\s*已被接收`（2026-09-24 真机样本，存
  `samples/2026-09-24-wechat-transfer-no-amount.txt`）→ `ParseResult.NeedsReview`
  （类型 TRANSFER、金额 **null**、对象取标题、LOW 置信度），落待确认表。
- 有 `[转账]` 前缀但状态未验证（如「已被领取」）→ `Unknown` 保留原文，不进待确认；
  聊天正文中段的「转账」字样不命中（锚定开头）。
- 样本文件记录了完整字段（notificationId=1924001284、channelId、flags=0x11 等）。

### 为什么这样设计
NeedsReview 的错误源是「把噪声当交易」，Unknown 的错误源只是「少研究一条样本」，
代价更小。金额绝不猜——0.01 只有用户知道。

### Tests
+4 个解析器用例（真机样本、锚定、未验证状态、[N条] 前缀并存），**107 通过 / 0 失败**。

### 真机待验证
真实微信转账通知在真机上是否走通 NeedsReview → 待确认页（规则有单测，端到端未验）。

### 下一步
预算系统（v8 迁移 + BudgetAlertEngine + 默认「富公哦，这么奢侈~」规则 + 通知渠道）。

---

### 时间
2026-09-24 02:40

### 当前阶段
**0.5.0 预算体系 + 消费预警（数据库 v7 → v8）**

### 实际完成
- **MIGRATION_7_8**：新建 `budgets`（按月覆盖，yearMonth 唯一）、`budget_alert_rules`、
  `alert_trigger_history`（ruleId+yearMonth 唯一）三张表 + `BudgetConverters`。
- **`BudgetAlertEngine`**（纯函数）：启用 + 未触发过 + dayLimit 内 + 阈值（PERCENT/ABSOLUTE，
  **严格大于**）才触发；文案变量 {spent} {budget} {remaining} {percent} {day} {amount}。
- **默认规则**（首次使用种子）：比例 50% + 日期 ≤15 +「富公哦，这么奢侈~」，可查可改可删。
- **默认月预算 ¥2000** 存 DataStore，`budgets` 表按月覆盖。
- **统一评估入口**：`TransactionRepository` 增加 `onExpenseSaved(SaveContext, amount)` 钩子，
  自动/手动/待确认转正三条路径共享；`SaveContext.IMPORT/RESTORE` 明确跳过即时评估。
- **防刷机制**：先占 `alert_trigger_history` 唯一索引再发事件——并发也不会发两条；
  编辑/删除账单不撤回已发提醒（历史保留）。评估只针对当前自然月。
- **通知**：独立 channel「预算预警」，POST_NOTIFICATIONS 运行时授权（设置页请求），未授权安静跳过。
- **UI**：明细页预算进度卡（已花/预算/剩余/进度条）；设置新增「预算与预警」区 →
  `BudgetScreen`（本月预算、默认预算、通知权限、规则增删改查）。

### 口径
预算已花 = 当月已确认 EXPENSE 之和（毛支出，不减退款；pending/INCOME/TRANSFER 不计）。

### Migration
| old→new | 7→8 |
|---|---|
| schema | 三张新表 + 两个唯一索引 |
| 测试 | `migrate7To8CreatesBudgetTables`（含唯一索引拒绝二次插入断言）、完整链改 1→8（待模拟器统一跑） |

### Tests
`testDebugUnitTest` **124 通过 / 0 失败**（+17：引擎矩阵 11、仓库链路 5、仓库钩子 1）。
两个测试自身的 bug 被当场抓出（漏种规则、月份硬编码），引擎逻辑无改动。

### 下一步
增强识别模式架构（P2）→ 模拟器验收 → 文档收尾。

---

### 时间
2026-09-24 03:05

### 当前阶段
**0.5.0 增强识别模式架构（P2，实现完成待真机验证）**

### 实际完成
- **capture 层**：`CapturedFinancialEvent` + `CaptureMethod`（NOTIFICATION/ACCESSIBILITY/MANUAL）；
  `TextNode` 抽象（系统节点树包一层，JVM 可用合成树单测）；`WeChatTransferExtractor`
  （只读找「¥两位小数」，沿用金额边界断言）；`TransferCompletionCorrelator`
  （TRANSFER + 金额 null + 来源一致 + 30 分钟窗 + 对象优先，补全后**仍留待确认**）。
- **`EnhancedCaptureService`**（无障碍）：配置 XML 把包名限制在 com.tencent.mm、只声明
  canRetrieveWindowContent；不点击、不读输入框、不截屏。App 内开关关闭时事件直接忽略。
- **`fillPendingAmount`**：只补金额与原因，不改状态。
- **设置 UI**：增强识别分区（说明文案、开关、无障碍授权状态、跳转、待真机验证声明）。
- 权限边界：未开开关不使用无障碍；标准模式行为零改动。

### 明确没有照搬什么
没有照搬 Seamless 的 `dumpTree()`（会把整棵树打进日志）、直接 Accessibility→insert、Double 金额。

### Tests
+8（合成树提取 3、合流语义 5），**132 通过 / 0 失败**。

### 已知限制（必须如实记录）
**待真机验证**：真实微信转账详情页 UI 树无样本；提取器对真实页面的命中率、合流时序均未验证。
任何文档不得写「微信转账增强识别已验证」。

---

### 时间
2026-09-24 03:30

### 当前阶段
**0.5.0 收尾：模拟器验收 + 文档同步**

### 完成内容
- `connectedDebugAndroidTest` **12/12 通过**（含 6→7、7→8 与 1→8 完整迁移链）。
- 模拟器 smoke（8 张截图，`docs/verification/2026-09-24-productization/`）：
  五 tab 渲染正常且无调试信息；手动记一笔 ¥3.50 端到端（明细页收/支/结余、
  预算进度 3.50/2000、行标「手动」）；预算设置页默认规则「富公哦，这么奢侈~」正确种入；无 FATAL。
  冒烟小坑：uiautomator 操作时 IME 遮挡保存键导致误触数字——键盘遮挡下保存校验正确拦截无效输入。
- PROJECT_CONTEXT 新增第 27 节（0.5.0 事实与验证边界）；HANDOFF 重写为当前状态。
- APK 0.5.0/vc6，SHA256 `12be529b...70d854`（PROJECT_CONTEXT 第 5 节已同步）。

### 最终状态
132 JVM + 12 instrumentation 测试全绿；git 历史按阶段分 9 个 conventional commits；
工作区干净。真机待验证清单见 HANDOFF。
